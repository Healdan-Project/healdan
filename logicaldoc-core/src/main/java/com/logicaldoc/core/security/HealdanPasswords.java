// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.core.security;

import java.io.IOException;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.logicaldoc.core.PersistenceException;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.core.security.user.UserDAO;
import com.logicaldoc.util.config.ContextProperties;
import com.logicaldoc.util.encryption.PasswordEncoder;
import com.logicaldoc.util.spring.Context;

/**
 * Checks an account's password at the cost of one slow hash whatever the
 * account, and outside the lock every sign-in takes, and gives an account
 * whose password was hashed before 9.3.2 a new hash when its person signs in.
 * <p>
 * {@code PasswordEncoder}'s hash is slow by design. An account that doesn't
 * exist, one with no password and one with an old hash would be refused at
 * once, so the time a refusal took would tell someone guessing which usernames
 * exist. Here each of them costs a slow hash too. A route that asks about one
 * password twice would cost two for some accounts only, so a sign-in keeps
 * what it found while it runs, and its refusal carries the answer to whoever
 * asks next ({@link HealdanThrottle#wasPassword}).
 * <p>
 * {@link SessionManager#newSession} hashes before it takes its lock
 * ({@link #begin}), and the sign-in under the lock reads the account again
 * and takes that answer only while the stored hash is still the one it was
 * compared with.
 */
public final class HealdanPasswords {

    private static final Logger log = LoggerFactory.getLogger(HealdanPasswords.class);

    /**
     * The sign-in the thread is running, from {@link #begin} to {@link #end}.
     * One left behind would hold a password on a thread of Tomcat's, which
     * warns of it, with its {@code toString}, as the web app stops.
     */
    static final ThreadLocal<SignIn> CURRENT = new ThreadLocal<>();

    private HealdanPasswords() {
    }

    /** Not a record, whose {@code toString} would show what it holds */
    static final class SignIn {

        private final String password;

        /** The stored hash the password was compared with, null for none */
        private String stored;

        /** Whether it's the account's, null until it's checked */
        private Boolean right;

        /** The new hash of a right password whose stored hash is an old one */
        private String renewed;

        private SignIn(String password) {
            this.password = password;
        }
    }

    /** Made at the first check: the hash of a password nobody has */
    private static final class Nobody {

        static final String HASH = PasswordEncoder.encode(UUID.randomUUID().toString());

        /** How a hash that costs as much as this one starts */
        static final String KIND = HASH.substring(0, HASH.indexOf('$') + 1);

        private Nobody() {
        }
    }

    /**
     * Whether the password is the account's. It costs one slow hash, whoever
     * the user is and whatever the answer. An empty password costs none: it's
     * no account's, and a sign-in with a key, such as each session of a device
     * token, has one.
     *
     * @param user the account, null for a username no account has
     * @param password the password given, possibly null
     *
     * @return true when the password is the account's
     */
    static boolean matches(User user, String password) {
        return matches(user, password, null);
    }

    /**
     * An old hash's own check costs next to nothing, so a slow one is made
     * too. For the right password in a sign-in it's the account's new hash,
     * which {@link #renew} stores.
     */
    private static boolean matches(User user, String password, SignIn signIn) {
        if (StringUtils.isEmpty(password))
            return false;
        String stored = stored(user);
        boolean right = PasswordEncoder.matches(password, stored);
        if (stored == null || !stored.startsWith(Nobody.KIND)) {
            if (right && signIn != null)
                signIn.renewed = PasswordEncoder.encode(password);
            else
                PasswordEncoder.matches(password, Nobody.HASH);
        }
        return right;
    }

    /**
     * Begins a sign-in, which {@link #end} ends, and makes its slow hash
     * before {@link SessionManager}'s lock, for {@link #check(User, String)}
     * to find under it. It decides nothing.
     *
     * @param username the username given to the sign-in
     * @param password the password given, possibly null
     */
    static void begin(String username, String password) {
        if (StringUtils.isEmpty(password))
            return;
        CURRENT.set(new SignIn(password));
        // The account whose password the chain checks, named as the chain names it
        String account = StringUtils.contains(username, '>') ? StringUtils.substringBefore(username, ">").trim()
                : username;
        try {
            check(UserDAO.get().getUser(account), password);
        } catch (PersistenceException e) {
            // The sign-in reads the account itself, and says so
            log.debug("Can't read the account ahead of its sign-in", e);
        }
    }

    /** Forgets the thread's sign-in, however it ended */
    static void end() {
        CURRENT.remove();
    }

    /**
     * {@link #matches(User, String)} for a sign-in, which takes the answer
     * found ahead while the account's stored hash is the same.
     *
     * @param user the account as it is now, null for a username no account has
     * @param password the password given, possibly null
     *
     * @return true when the password is the account's
     */
    public static boolean check(User user, String password) {
        SignIn signIn = of(password);
        if (signIn != null && signIn.right != null && Objects.equals(signIn.stored, stored(user)))
            return signIn.right;
        boolean right = matches(user, password, signIn);
        if (signIn != null) {
            signIn.stored = stored(user);
            signIn.right = right;
        }
        return right;
    }

    /**
     * What the thread's sign-in has found about its password.
     *
     * @param password the password the sign-in was given, the same object
     *
     * @return whether it's the account's, or null when no sign-in on this
     *         thread has checked it
     */
    static Boolean found(String password) {
        SignIn signIn = of(password);
        return signIn != null ? signIn.right : null;
    }

    /**
     * Gives an account whose stored hash is an old SHA-256 a new one, now that
     * its person has signed in. It's the same password, so this isn't a change
     * of password: it updates the one column, past {@code UserDAO.store} and
     * the listeners, which would revoke the account's device tokens, clear its
     * failed sign-ins and void its reset links.
     * <p>
     * The user gets the hash that's stored, as whoever signs in is compared
     * with it later on ({@code healdan-core}'s {@code ApiTokens.issue}). When
     * the password was changed meanwhile, the change stays and the user keeps
     * the old hash, which that comparison then refuses. A failure is logged,
     * and the next sign-in tries again.
     * <p>
     * This runs under {@link SessionManager}'s lock, so it takes the hash the
     * sign-in made ahead.
     *
     * @param user the account signing in, whose password is the one given
     * @param password the password given, the same object
     */
    public static void renew(User user, String password) {
        String old = user.getPassword();
        if (!PasswordEncoder.needsUpgrade(old))
            return;
        try {
            UserDAO dao = UserDAO.get();
            SignIn signIn = of(password);
            String renewed = signIn != null && signIn.renewed != null ? signIn.renewed
                    : PasswordEncoder.encode(password);
            boolean stored = dao.jdbcUpdate(
                    "update ld_user set ld_password = :renewed where ld_id = :id and ld_password = :old",
                    Map.of("renewed", renewed, "id", user.getId(), "old", old)) == 1;
            if (stored) {
                user.setPassword(renewed);
                log.info("The password of user {} has a new hash", user.getId());
            } else {
                // Another sign-in may have been first, with a hash of its own
                String now = dao.queryForString("select ld_password from ld_user where ld_id = " + user.getId());
                if (PasswordEncoder.matches(password, now))
                    user.setPassword(now);
            }
            dao.evict(user.getId());
            if (stored)
                keepAdminSetting(user);
        } catch (PersistenceException | RuntimeException e) {
            log.warn("Couldn't store a new hash of the password of user {}", user.getId(), e);
        }
    }

    /**
     * Gives a user about to be saved the hash {@link #renew} stored since the
     * user was read, so the save neither takes the two for a change of password
     * nor puts the old hash back. A password is only ever set with a new hash,
     * so a user with an old one whose row holds a new one was read before.
     * <p>
     * The row stays locked until the save's transaction ends, so a renewal
     * comes before this or after the save, never in between.
     *
     * @param user the user about to be saved
     *
     * @throws PersistenceException if the stored hash can't be read
     */
    public static void keepRenewed(User user) throws PersistenceException {
        if (user.getId() == 0L || !PasswordEncoder.needsUpgrade(user.getPassword()))
            return;
        String stored = UserDAO.get()
                .queryForString("select ld_password from ld_user where ld_id = " + user.getId() + " for update");
        if (stored != null && !PasswordEncoder.needsUpgrade(stored))
            user.setPassword(stored);
    }

    /**
     * The {@code adminpasswd} setting holds {@code admin}'s hash, for signing
     * in while the database is away. {@code HibernateUserDAO} writes it at each
     * store of {@code admin}.
     */
    private static void keepAdminSetting(User user) {
        if (!"admin".equals(user.getUsername()) || user.getTenantId() != Tenant.DEFAULT_ID)
            return;
        ContextProperties config = Context.get().getConfig();
        config.setProperty("adminpasswd", user.getPassword());
        try {
            config.write();
        } catch (IOException e) {
            log.warn("Couldn't write the new hash of admin's password to the settings file", e);
        }
    }

    private static SignIn of(String password) {
        SignIn signIn = CURRENT.get();
        return signIn != null && signIn.password == password ? signIn : null;
    }

    private static String stored(User user) {
        return user != null ? user.getPassword() : null;
    }
}
