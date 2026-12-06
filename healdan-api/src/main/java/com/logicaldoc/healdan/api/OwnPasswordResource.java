// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api;

import java.security.NoSuchAlgorithmException;
import java.text.SimpleDateFormat;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Locale;

import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.logicaldoc.core.PersistenceException;
import com.logicaldoc.core.security.Client;
import com.logicaldoc.core.security.HealdanThrottle;
import com.logicaldoc.core.security.LoginThrottle;
import com.logicaldoc.core.security.Session;
import com.logicaldoc.core.security.SessionManager;
import com.logicaldoc.core.security.authentication.AuthenticationException;
import com.logicaldoc.core.security.authentication.PasswordAlreadyUsedException;
import com.logicaldoc.core.security.authentication.PasswordWeakException;
import com.logicaldoc.core.security.authentication.WrongPasswordException;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.core.security.user.UserDAO;
import com.logicaldoc.core.security.user.UserEvent;
import com.logicaldoc.core.security.user.UserHistory;
import com.logicaldoc.core.security.user.UserSource;
import com.logicaldoc.healdan.admin.people.PersonSessions;
import com.logicaldoc.healdan.api.model.FieldError;
import com.logicaldoc.healdan.api.model.PasswordChange;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

/**
 * {@code POST /v1/me/password}: the caller changes their own password, from
 * Healdan's own pages (issue #345: what the Classic Interface's Account,
 * Security did, before it closes to everyone but administrators). The checks
 * are the Classic Interface's: the current password, the install's password
 * rules and its password history, all CE's; Healdan adds the sign-in throttle,
 * so a session someone else has open can't be used to guess the password.
 * <p>
 * The change is stored through CE's {@code UserDAO}, so its listeners run as
 * on every route: {@code TokenUserListener} revokes the account's device tokens
 * and {@code ThrottleUserListener} clears the username's failure count. Then
 * every other open session of the account on this node is closed, as the
 * Admin app's Reset Password closes them all, but the one that made the change
 * stays open.
 */
@Component
@Path("/v1/me/password")
@Produces(MediaType.APPLICATION_JSON)
public class OwnPasswordResource {

	private static final Logger log = LoggerFactory.getLogger(OwnPasswordResource.class);

	/** The member with the account's password now, and the field a refusal names */
	static final String CURRENT = "currentPassword";

	/** The member with the new password, and the field a refusal names */
	static final String NEW = "newPassword";

	static final String WEB_SESSION_ONLY = "Only Healdan's own pages change a password, never a device token.";

	static final String PROVIDER_ACCOUNT = "Your account signs in through a sign-in provider, so its password is changed there.";

	static final String ACTING_AS_ANOTHER = "You're signed in as another account. Sign in as yourself to change your password.";

	static final String WRONG = "That isn't your current password.";

	static final String SAME = "That's your current password. Choose a new one.";

	/**
	 * Changes the caller's password, in the order the contract gives.
	 *
	 * @param body the current password and the new one
	 * @param request the request, for its address, which the throttle counts
	 * @return {@code 204}
	 */
	@POST
	@Consumes(MediaType.APPLICATION_JSON)
	public Response change(PasswordChange body, @Context HttpServletRequest request) {
		if (body == null)
			throw ApiProblem.badRequest("Send currentPassword and newPassword.");
		Caller caller = Caller.current();
		if (caller.token() != null)
			throw new ApiProblem(403, "web-session-only", WEB_SESSION_ONLY);

		User user = load(caller.user().getId());
		if (user.getSource() != UserSource.DEFAULT)
			throw ApiProblem.conflict("refused", PROVIDER_ACCOUNT);
		// carol>bob acts as bob: carol could set bob's password knowing it, but it isn't hers to change
		if (StringUtils.isNotEmpty(caller.session().getImpersonator()))
			throw ApiProblem.conflict("refused", ACTING_AS_ANOTHER);

		List<FieldError> missing = new ArrayList<>();
		if (StringUtils.isEmpty(body.currentPassword()))
			missing.add(new FieldError(CURRENT, "required", "Current Password is required."));
		if (StringUtils.isEmpty(body.newPassword()))
			missing.add(new FieldError(NEW, "required", "New Password is required."));
		if (!missing.isEmpty())
			throw ApiProblem.validation(missing);

		checkCurrent(user, body.currentPassword(), SessionManager.get().buildClient(request));
		// Refused whatever the install's password history: CE's store would see no change and revoke no device token
		if (body.newPassword().equals(body.currentPassword()))
			throw ApiProblem.validation(List.of(new FieldError(NEW, "used-before", SAME)));
		store(user, body.newPassword(), caller.session());

		PersonSessions.closeAllBut(user.getId(), user.getUsername(), caller.session().getSid());
		return Response.noContent().build();
	}

	/**
	 * Checks the current password, after the throttle, and counts a wrong one
	 * as a failed sign-in of the account and from the address: once the
	 * throttle's limit is reached, the account can't sign in anywhere for the
	 * throttle's wait. A right one clears the username's count, as a sign-in
	 * with it would, even if the new password is then refused.
	 *
	 * @throws ApiProblem {@code 429 too-many-attempts} while the throttle
	 *         blocks the account or the address, and {@code 422} with the code
	 *         {@code wrong} for a wrong password
	 */
	private static void checkCurrent(User user, String current, Client client) {
		String account = HealdanThrottle.account(user.getUsername());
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
			throw ApiProblem.validation(List.of(new FieldError(CURRENT, "wrong", WRONG)));
		}
		// Only the username's count: the address may be shared, as HealdanThrottle.passwordSet says
		HealdanThrottle.passwordSet(user.getUsername());
	}

	/**
	 * Stores the new password as the Classic Interface's own change does: no
	 * longer expired, changed now, with a {@code PASSWORDCHANGED} event in the
	 * account's history.
	 *
	 * @throws ApiProblem {@code 422} with the field {@code newPassword}: an
	 *         entry with the code {@code weak} for each of the install's
	 *         password rules it breaks, or {@code used-before}
	 */
	private static void store(User user, String newPassword, Session session) {
		try {
			user.setDecodedPassword(newPassword);
		} catch (NoSuchAlgorithmException e) {
			throw new IllegalStateException("Can't encode the password", e);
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
		history.setSession(session);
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

	/** The account as stored, with its groups, rather than the copy the session holds */
	private static User load(long id) {
		try {
			User user = UserDAO.get().findById(id, true);
			if (user == null)
				throw new IllegalStateException("The signed-in user " + id + " can't be read");
			return user;
		} catch (PersistenceException e) {
			throw new IllegalStateException("Can't read the signed-in user " + id, e);
		}
	}
}
