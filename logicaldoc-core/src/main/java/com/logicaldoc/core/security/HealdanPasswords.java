// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.core.security;

import java.util.Objects;
import java.util.UUID;

import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.logicaldoc.core.PersistenceException;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.core.security.user.UserDAO;
import com.logicaldoc.util.encryption.PasswordEncoder;

/**
 * Checks an account's password at the cost of one slow hash whatever the
 * account, and outside the lock every sign-in takes.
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
        if (StringUtils.isEmpty(password))
            return false;
        String stored = stored(user);
        boolean right = PasswordEncoder.matches(password, stored);
        if (stored == null || !stored.startsWith(Nobody.KIND))
            PasswordEncoder.matches(password, Nobody.HASH);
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
        boolean right = matches(user, password);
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

    private static SignIn of(String password) {
        SignIn signIn = CURRENT.get();
        return signIn != null && signIn.password == password ? signIn : null;
    }

    private static String stored(User user) {
        return user != null ? user.getPassword() : null;
    }
}
