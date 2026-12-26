// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.core.security;

import java.lang.ref.WeakReference;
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
 * what it found for whoever asks next ({@link #found(String)}).
 * <p>
 * {@link SessionManager#newSession} hashes before it takes its lock
 * ({@link #checkAhead}), and the sign-in under the lock reads the account again
 * and takes that answer only while the stored hash is still the one it was
 * compared with.
 */
public final class HealdanPasswords {

    private static final Logger log = LoggerFactory.getLogger(HealdanPasswords.class);

    /**
     * What the thread's last sign-in found. The password is kept only as long
     * as the request that brought it does.
     */
    private static final ThreadLocal<Found> FOUND = new ThreadLocal<>();

    private HealdanPasswords() {
    }

    /** The password, the stored hash it was compared with, null for none, and the answer */
    private record Found(WeakReference<String> password, String stored, boolean right) {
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
     * Makes a sign-in's slow hash before {@link SessionManager}'s lock, for
     * {@link #check(User, String)} to find under it. It decides nothing.
     *
     * @param username the username given to the sign-in
     * @param password the password given, possibly null
     */
    static void checkAhead(String username, String password) {
        // What the thread's sign-in before this one found
        FOUND.remove();
        if (StringUtils.isEmpty(password))
            return;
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

    /**
     * {@link #matches(User, String)} for a sign-in, which takes the answer
     * found ahead while the account's stored hash is the same, and keeps it for
     * {@link #found(String)}.
     *
     * @param user the account as it is now, null for a username no account has
     * @param password the password given, possibly null
     *
     * @return true when the password is the account's
     */
    public static boolean check(User user, String password) {
        Found found = of(password);
        if (found != null && Objects.equals(found.stored(), stored(user)))
            return found.right();
        boolean right = matches(user, password);
        if (password != null)
            FOUND.set(new Found(new WeakReference<>(password), stored(user), right));
        return right;
    }

    /**
     * What the sign-in this thread ran last found about the password.
     *
     * @param password the password the sign-in was given, the same object
     *
     * @return whether it's the account's, or null when that sign-in checked
     *         another password, or none
     */
    static Boolean found(String password) {
        Found found = of(password);
        return found != null ? found.right() : null;
    }

    private static Found of(String password) {
        Found found = FOUND.get();
        // The same object, as an equal one may be another request's
        return found != null && password != null && found.password().get() == password ? found : null;
    }

    private static String stored(User user) {
        return user != null ? user.getPassword() : null;
    }
}
