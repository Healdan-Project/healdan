// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.core.security;

import java.security.NoSuchAlgorithmException;
import java.util.Date;
import java.util.Locale;

import org.apache.commons.lang3.StringUtils;
import org.apache.commons.lang3.time.DateUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.logicaldoc.core.PersistenceException;
import com.logicaldoc.core.security.apikey.ApiKey;
import com.logicaldoc.core.security.apikey.ApiKeyDAO;
import com.logicaldoc.core.security.authentication.AuthenticationException;
import com.logicaldoc.core.security.authentication.PasswordExpiredException;
import com.logicaldoc.core.security.authentication.UnconfirmedLegalsException;
import com.logicaldoc.core.security.user.HibernateUserDAO;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.core.security.user.UserDAO;
import com.logicaldoc.core.security.user.UserSource;
import com.logicaldoc.core.sequence.Sequence;
import com.logicaldoc.core.sequence.SequenceDAO;
import com.logicaldoc.util.config.ContextProperties;
import com.logicaldoc.util.crypt.Encrypter;
import com.logicaldoc.util.spring.Context;

/**
 * How {@link SessionManager#newSession} runs CE's {@link LoginThrottle} on
 * every sign-in route (M2 spec section 5.7), and refuses there the API keys of
 * accounts that sign in through a provider (M4 spec section 7.3). A right
 * password that has to change, or whose account has legals to confirm, isn't
 * counted, and a new password clears its username's count (the spec of
 * 2026-11-13 on passwords that have to change).
 * <p>
 * Healdan addition: lives in its own file so upstream merges don't touch it.
 * It's public for {@link #account(String)}, {@link #passwordSet(String)} and
 * {@link #isPassword(String, String)} only.
 */
public final class HealdanThrottle {

    private static final Logger log = LoggerFactory.getLogger(HealdanThrottle.class);

    /** What starts a LogicalDOC API key, as {@code ApiKeyAuthenticator} reads it */
    private static final String API_KEY_PREFIX = "ld-";

    /** CE's impersonation separator, in a username or a key */
    private static final String IMPERSONATION_SEPARATOR = ">";

    private HealdanThrottle() {
    }

    /**
     * The account a sign-in checks the password of, as the throttle counts it:
     * the name before an impersonation's {@code >}, trimmed, and in lower case
     * when sign-in ignores case. Every way of writing a name then shares its
     * account's count.
     *
     * @param username the username as given, possibly null
     *
     * @return the account, empty if there is none: no failure is ever counted
     *         under an empty name
     */
    public static String account(String username) {
        String account = StringUtils.substringBefore(StringUtils.defaultString(username), ">").trim();
        return HibernateUserDAO.ignoreCaseLogin() ? account.toLowerCase(Locale.ROOT) : account;
    }

    /**
     * Runs the login throttle, then refuses an API key of an account that signs
     * in through a provider ({@link #refuseProviderKey(String)}). A blocked
     * attempt or a refused key is logged as a failed login, which the old login
     * page reads to say why, but is not counted: {@code newSession} calls this
     * before CE's failure recording.
     *
     * @param account the account, as {@link #account(String)} gives it
     * @param key the key presented, possibly null
     * @param client the client, possibly null
     *
     * @throws AuthenticationException if the throttle blocks the sign-in, or
     *         the key is a provider account's
     */
    static void check(String account, String key, Client client) throws AuthenticationException {
        try {
            LoginThrottle.checkLoginThrottle(account, key, client != null ? client.getAddress() : null);
            refuseProviderKey(key);
        } catch (AuthenticationException e) {
            LoginThrottle.recordFailedLogin(account, client, e.getMessage());
            throw e;
        }
    }

    /**
     * Refuses a LogicalDOC API key that belongs to an account that signs in
     * through a provider ({@code UserSource.OIDC}; owner, 2026-11-01). A key
     * signs its account in with no password, so it would be a way into a
     * provider account that skips the provider. Linking deletes an account's
     * keys, but the web page can still make one for a provider account: this
     * keeps that key from working, on every route, as each key sign-in ends
     * in {@code newSession}. It runs whether the throttle is on or not.
     * <p>
     * The key is read as CE's chain reads it: the part before an
     * impersonation's {@code >}, which would sign the key's owner in as
     * another account. A key that isn't one of this install's is left to the
     * chain, which refuses it.
     *
     * @param key the key presented, possibly null
     *
     * @throws AuthenticationException if the key is a provider account's, or
     *         its account can't be read
     */
    private static void refuseProviderKey(String key) throws AuthenticationException {
        String apiKey = StringUtils.defaultString(key);
        if (apiKey.contains(IMPERSONATION_SEPARATOR))
            apiKey = StringUtils.substringBefore(apiKey, IMPERSONATION_SEPARATOR).trim();
        if (!apiKey.startsWith(API_KEY_PREFIX))
            return;

        ApiKey found;
        User owner;
        try {
            found = ApiKeyDAO.get().findByKey(apiKey);
            if (found == null)
                return;
            owner = UserDAO.get().findById(found.getUserId());
        } catch (PersistenceException | NoSuchAlgorithmException e) {
            // Refused rather than let through unchecked; the message is the database's, which never holds the key
            log.warn("{}", e.getMessage(), e);
            throw new AuthenticationException("dataerror", e);
        }
        if (owner != null && owner.getSource() == UserSource.OIDC)
            throw new ProviderKeyException(found.getLabel());
    }

    /**
     * Clears the counts after a sign-in succeeded. Only a password clears them:
     * with a key, an API key or a device token may have signed in instead. The
     * address's count is cleared only once its last failure is older than the
     * wait, so that one account's success can't reset an attack on others from
     * the same address.
     *
     * @param account the account, as {@link #account(String)} gives it
     * @param key the key presented, possibly null
     * @param client the client, possibly null
     */
    static void succeeded(String account, String key, Client client) {
        if (StringUtils.isNotEmpty(key))
            return;
        String address = client != null ? client.getAddress() : null;
        LoginThrottle.clearFailures(account, failedRecently(address) ? null : address);
    }

    /**
     * Counts a refused sign-in, as CE's {@code recordFailure} does, unless the
     * sign-in page can finish it ({@link #finishable}) and the password given
     * is the account's. CE's chain checks the account again after its
     * authenticators, and that check's refusal replaces theirs, so a
     * {@link PasswordExpiredException} comes for a wrong password too. A right
     * one is a sign-in the person finishes by changing the password, or by
     * confirming the legals: it isn't counted, and clears the counts as
     * {@link #succeeded} does. It's still logged as a failed login, which the
     * old login page reads to say why.
     * <p>
     * With a key the refusal may stand for the key, which the password can't
     * vouch for, so it's counted as before. So is a right password refused for
     * anything else, such as a disabled account: the person can't finish that
     * sign-in, and clearing the count would tell someone guessing that the
     * password was right.
     *
     * @param account the account, as {@link #account(String)} gives it
     * @param password the password given, possibly null
     * @param key the key presented, possibly null
     * @param client the client, possibly null
     * @param refusal why the chain refused the sign-in
     */
    static void failed(String account, String password, String key, Client client, AuthenticationException refusal) {
        if (finishable(refusal) && StringUtils.isEmpty(key) && isPassword(account, password)) {
            LoginThrottle.recordFailedLogin(account, client, refusal.getMessage());
            succeeded(account, key, client);
            return;
        }
        // CE's recordFailure reads the client's address unchecked; an empty client is logged as null would be
        LoginThrottle.recordFailure(account, key, client != null ? client : new Client(), refusal);
    }

    /**
     * Whether the sign-in page finishes a sign-in the chain refused this way,
     * once the password is right: it asks for a new password, or for the
     * legals to be confirmed, then signs in again. The legals' refusal comes
     * only once the password needn't change, so it can follow a change.
     */
    private static boolean finishable(AuthenticationException refusal) {
        return refusal instanceof PasswordExpiredException || refusal instanceof UnconfirmedLegalsException;
    }

    /**
     * Clears the failure count of an account given a new password, whoever
     * gave it: the failures were guesses at a password it no longer has. Only
     * the username's: the address may be shared, and its count may be of
     * attempts on other accounts.
     *
     * @param username the account's username, as stored
     */
    public static void passwordSet(String username) {
        String account = account(username);
        if (StringUtils.isNotEmpty(account))
            LoginThrottle.clearFailures(account, null);
    }

    /**
     * Whether the password is the account's, checked as
     * {@code DefaultAuthenticator} checks it. An account with no password,
     * such as one that signs in through a provider, never matches. The API's
     * sign-in asks it too, so that its {@code password-expired} answer and
     * the throttle agree.
     *
     * @param username the username as given, which names its account as
     *        {@link #account(String)} does
     * @param password the password given, possibly null
     *
     * @return true when the password is the account's
     */
    public static boolean isPassword(String username, String password) {
        String account = account(username);
        if (StringUtils.isEmpty(account) || StringUtils.isEmpty(password))
            return false;
        try {
            User user = UserDAO.get().getUser(account);
            return user != null && user.getPassword() != null
                    && user.getPassword().equals(Encrypter.encodeSHA256(password));
        } catch (PersistenceException | NoSuchAlgorithmException e) {
            // Counted, rather than let a sign-in off unchecked
            log.warn("{}", e.getMessage(), e);
            return false;
        }
    }

    /**
     * The failure counter of an API key. It's named after the key's SHA-256,
     * which is also what {@code ld_apikey} stores, so that {@code ld_sequence}
     * never holds a key.
     *
     * @param key the key presented
     *
     * @return the counter's name
     */
    static String keyCounter(String key) {
        try {
            return LoginThrottle.LOGINFAIL_APIKEY + Encrypter.encodeSHA256(key);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /**
     * How an alert or the log names an API key, never with the key itself: the
     * label the API Keys screen shows when it's a key of this install.
     *
     * @param key the key presented
     *
     * @return the key's label, or {@code unknown}
     */
    static String keyLabel(String key) {
        try {
            ApiKey apiKey = ApiKeyDAO.get().findByKey(key);
            if (apiKey != null)
                return apiKey.getLabel();
        } catch (PersistenceException | NoSuchAlgorithmException e) {
            log.warn("{}", e.getMessage(), e);
        }
        return "unknown";
    }

    /**
     * Whether a failure just counted starts a block, which the checks then
     * enforce: it's the limit's own count, and the limit is on. CE alerted on
     * every blocked attempt; Healdan alerts once, when a block starts.
     *
     * @param limit {@code username}, {@code ip} or {@code apikey}, as in the
     *        {@code throttle.<limit>.max} setting
     * @param count the counter's value after this failure
     *
     * @return true when the alert is due
     */
    static boolean startsBlock(String limit, long count) {
        ContextProperties config = Context.get().getConfig();
        int max = config.getInt("throttle." + limit + ".max", 0);
        return max > 0 && config.getInt("throttle." + limit + ".wait", 0) > 0 && count == max;
    }

    /**
     * An API key refused because its account signs in through a provider. Its
     * message names the key by its label, as {@link #keyLabel(String)} does,
     * never the key. It isn't counted against the address or the key, as M2's
     * refused device tokens aren't: it's a key the account's own web page
     * made, not someone guessing, and a script still using one mustn't block
     * the address it shares with others.
     */
    static final class ProviderKeyException extends AuthenticationException {

        private static final long serialVersionUID = 1L;

        ProviderKeyException(String label) {
            super("The API key %s belongs to an account that signs in through a provider".formatted(label));
        }

        @Override
        public boolean mustRecordFailure() {
            return false;
        }
    }

    private static boolean failedRecently(String address) {
        ContextProperties config = Context.get().getConfig();
        if (StringUtils.isEmpty(address) || !config.getBoolean("throttle.enabled"))
            return false;
        try {
            Sequence counter = SequenceDAO.get().findByAlternateKey(LoginThrottle.LOGINFAIL_IP + address, 0L,
                    Tenant.SYSTEM_ID);
            Date waitStart = DateUtils.addMinutes(new Date(), -config.getInt("throttle.ip.wait", 0));
            return counter != null && waitStart.before(counter.getLastModified());
        } catch (PersistenceException e) {
            log.warn("{}", e.getMessage(), e);
            return true;
        }
    }
}
