// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.List;
import java.util.Locale;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.logicaldoc.core.PersistenceException;
import com.logicaldoc.core.security.Client;
import com.logicaldoc.core.security.HealdanThrottle;
import com.logicaldoc.core.security.LoginThrottle;
import com.logicaldoc.core.security.Session;
import com.logicaldoc.core.security.authentication.AuthenticationException;
import com.logicaldoc.core.security.authentication.PasswordAlreadyUsedException;
import com.logicaldoc.core.security.authentication.PasswordWeakException;
import com.logicaldoc.core.security.authentication.WrongPasswordException;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.core.security.user.UserDAO;
import com.logicaldoc.core.security.user.UserEvent;
import com.logicaldoc.core.security.user.UserHistory;
import com.logicaldoc.healdan.api.model.FieldError;

/**
 * The checks and the store of a password change, shared by every route that
 * changes one: Change Password ({@code POST /v1/me/password}) and the sign-in
 * page's forced change and reset link.
 */
final class PasswordChanges {

	private static final Logger log = LoggerFactory.getLogger(PasswordChanges.class);

	/** The member with the account's password now, and the field a refusal names */
	static final String CURRENT = "currentPassword";

	/** The member with the new password, and the field a refusal names */
	static final String NEW = "newPassword";

	private PasswordChanges() {
	}

	/**
	 * Checks the current password, after the throttle, and counts a wrong one
	 * as a failed sign-in of the account and from the address: once the
	 * throttle's limit is reached, the account can't sign in anywhere for the
	 * throttle's wait. A right one clears the username's count, as a sign-in
	 * with it would, even if the new password is then refused.
	 *
	 * @return whether the password is the account's current one
	 * @throws ApiProblem {@code 429 too-many-attempts} while the throttle
	 *         blocks the account or the address
	 */
	static boolean currentIsRight(String username, String current, Client client) {
		String account = HealdanThrottle.account(username);
		try {
			LoginThrottle.checkLoginThrottle(account, null, client.getAddress());
		} catch (AuthenticationException e) {
			ApiProblem throttled = AuthResource.throttled(e);
			if (throttled != null)
				throw throttled;
			throw e;
		}
		if (!HealdanThrottle.isPassword(account, current)) {
			LoginThrottle.recordFailure(account, null, client, new WrongPasswordException());
			return false;
		}
		// Only the username's count: the address may be shared, as HealdanThrottle.passwordSet says
		HealdanThrottle.passwordSet(username);
		return true;
	}

	/**
	 * Stores the new password as the Classic Interface's own change does: no
	 * longer expired, changed now, with a {@code PASSWORDCHANGED} event in the
	 * account's history.
	 *
	 * @param sessionOrNull the session that made the change, or null when none has
	 * @param client where the change came from, recorded when no session made it (the sign-in page's forced change
	 *        and reset link), so the history still says from which address and device; null for none
	 * @throws ApiProblem {@code 422} with the field {@code newPassword}: an
	 *         entry with the code {@code weak} for each of the install's
	 *         password rules it breaks, or {@code used-before}
	 */
	static void store(User user, String newPassword, Session sessionOrNull, Client client) {
		try {
			user.setDecodedPassword(newPassword);
		} catch (IllegalArgumentException e) {
			// The callers refuse an empty one, so it's longer than PasswordEncoder hashes
			throw ApiProblem.validation(
					List.of(new FieldError(NEW, "weak", "Give a password of 4096 characters at most.")));
		}
		user.setPasswordChanged(new Date());
		user.setPasswordExpired(false);
		user.setRepass("");

		try {
			// Before the store, which checks the history first and the rules second: the rules are the likelier fix
			UserDAO.get().checkPasswordCompliance(user);
		} catch (PasswordWeakException e) {
			throw ApiProblem.validation(e.getMessages().stream().map(m -> new FieldError(NEW, "weak", m)).toList());
		} catch (PersistenceException e) {
			throw new IllegalStateException("Can't check the password against the rules", e);
		}

		UserHistory history = new UserHistory();
		history.setUser(user);
		history.setEvent(UserEvent.PASSWORDCHANGED);
		history.setComment("");
		history.setSession(sessionOrNull);
		if (sessionOrNull == null && client != null)
			history.setClient(client);
		try {
			UserDAO.get().store(user, history);
		} catch (PasswordAlreadyUsedException e) {
			throw ApiProblem.validation(List.of(new FieldError(NEW, "used-before", usedBefore(e.getDate()))));
		} catch (PasswordWeakException e) {
			throw ApiProblem.validation(e.getMessages().stream().map(m -> new FieldError(NEW, "weak", m)).toList());
		} catch (PersistenceException e) {
			throw new IllegalStateException("Can't store the new password of user " + user.getId(), e);
		}
		log.info("User {} changed their own password", user.getId());
	}

	/** The used-before refusal's sentence, with the day the password was set before, when the history says it */
	static String usedBefore(Date when) {
		if (when == null)
			return "You've used this password before. Choose one you haven't used.";
		return "You used this password before, on %s. Choose one you haven't used."
				.formatted(new SimpleDateFormat("d MMM yyyy", Locale.UK).format(when));
	}
}
