// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.core.security;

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
import com.logicaldoc.core.security.user.UserDAO;
import com.logicaldoc.core.sequence.Sequence;
import com.logicaldoc.core.sequence.SequenceDAO;
import com.logicaldoc.util.config.ContextProperties;
import com.logicaldoc.util.spring.Context;

/**
 * How {@link SessionManager#newSession} runs CE's {@link LoginThrottle} on
 * every sign-in route (M2 spec section 5.7), and refuses there every
 * LogicalDOC API key (issue #390). A right
 * password that has to change, or whose account has legals to confirm, isn't
 * counted, and a new password clears its username's count (the spec of
 * 2026-11-13 on passwords that have to change).
 * <p>
 * Healdan addition: lives in its own file so upstream merges don't touch it.
 * It's public for {@link #account(String)}, {@link #passwordSet(String)},
 * {@link #isPassword(String, String)}, {@link #wasPassword} and
 * {@link #isApiKey(String)} only.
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
     * Runs the login throttle, then refuses a LogicalDOC API key
     * ({@link #refuseApiKey(String)}). A blocked attempt or a refused key is
     * logged as a failed login, which the old login page reads to say why, but
     * is not counted: {@code newSession} calls this before CE's failure
     * recording.
     *
     * @param account the account, as {@link #account(String)} gives it
     * @param key the key presented, possibly null
     * @param client the client, possibly null
     *
     * @throws AuthenticationException if the throttle blocks the sign-in, or
     *         the key is a LogicalDOC API key
     */
    static void check(String account, String key, Client client) throws AuthenticationException {
        try {
            LoginThrottle.checkLoginThrottle(account, key, client != null ? client.getAddress() : null);
            refuseApiKey(key);
        } catch (AuthenticationException e) {
            LoginThrottle.recordFailedLogin(account, client, e.getMessage());
            throw e;
        }
    }

    /**
     * Refuses every LogicalDOC API key (issue #390; owner, 2026-12-11).
     * Healdan has none: the keys opened LogicalDOC's REST and SOAP services,
     * which are gone, and a session on CE's other routes through the
     * {@code X-API-KEY} header or a sign-in that carried one. A key signs its
     * account in with no password, past a sign-in provider too, and outlasts a
     * password change. Each key sign-in ends in {@code newSession}, so this
     * refuses one on every route, whether the throttle is on or not, and
     * whether the key is one the Classic Interface's API Keys screen made or
     * not: nothing is looked up.
     * <p>
     * The key is read as CE's chain reads it: the part before an
     * impersonation's {@code >}, which would sign the key's owner in as
     * another account. Any other key is left to the chain: Healdan's own
     * one-time keys, which its authenticators take, and anything else, which
     * it refuses.
     *
     * @param key the key presented, possibly null
     *
     * @throws AuthenticationException if the key is a LogicalDOC API key
     */
    private static void refuseApiKey(String key) throws AuthenticationException {
        if (isApiKey(key))
            throw new ApiKeyRefusedException();
    }

    /**
     * Whether a key is a LogicalDOC API key, read as CE's chain reads it: the
     * part before an impersonation's {@code >}. CE's {@code SessionFilter}
     * asks it before it tries a key from the {@code X-API-KEY} header, so a
     * script still sending one doesn't log an error and record a failed
     * sign-in at every request (issue #390).
     *
     * @param key the key presented, possibly null
     *
     * @return true for a LogicalDOC API key, which never signs in
     */
    public static boolean isApiKey(String key) {
        String apiKey = StringUtils.defaultString(key);
        if (apiKey.contains(IMPERSONATION_SEPARATOR))
            apiKey = StringUtils.substringBefore(apiKey, IMPERSONATION_SEPARATOR).trim();
        return apiKey.startsWith(API_KEY_PREFIX);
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
        // The refusal outlives the sign-in, so it carries the answer to the API's own question
        refusal.setPasswordRight(HealdanPasswords.found(password));
        if (finishable(refusal) && StringUtils.isEmpty(key) && wasPassword(refusal, account, password)) {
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
     * such as one that signs in through a provider, never matches. It costs
     * one slow hash, whether the account exists or not
     * ({@link HealdanPasswords#matches}).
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
            return HealdanPasswords.matches(UserDAO.get().getUser(account), password);
        } catch (PersistenceException e) {
            // Counted, rather than let a sign-in off unchecked
            log.warn("{}", e.getMessage(), e);
            return false;
        }
    }

    /**
     * Whether the password a sign-in was just refused with is the account's,
     * as {@link #isPassword} says, but from what that sign-in found, without a
     * slow hash of its own: one more for some refusals only would tell them
     * from the others by their time. The API's sign-ins ask it too, so that
     * what they answer and the throttle agree.
     *
     * @param refusal the sign-in's refusal, which carries what it found
     * @param username the username as given to the sign-in
     * @param password the password given to it
     *
     * @return true when the password is the account's
     */
    public static boolean wasPassword(AuthenticationException refusal, String username, String password) {
        Boolean found = refusal.getPasswordRight();
        return found != null ? found : isPassword(username, password);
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
        return LoginThrottle.LOGINFAIL_APIKEY + HealdanKeys.hash(key);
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
        } catch (PersistenceException e) {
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
     * A LogicalDOC API key, refused as Healdan has none. Its message never
     * holds the key. It isn't counted against the address or the key, as M2's
     * refused device tokens aren't: no such key can sign in, so there's
     * nothing to guess, and a script still using one mustn't block the address
     * it shares with others.
     */
    static final class ApiKeyRefusedException extends AuthenticationException {

        private static final long serialVersionUID = 1L;

        /** What the refusal says */
        static final String MESSAGE = "Healdan doesn't sign in with LogicalDOC's API keys";

        ApiKeyRefusedException() {
            super(MESSAGE);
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
