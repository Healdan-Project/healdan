// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api;

import java.util.ArrayList;
import java.util.Date;
import java.util.List;

import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Component;

import com.logicaldoc.core.PersistenceException;
import com.logicaldoc.core.security.SessionManager;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.core.security.user.UserDAO;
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

	private static final String CURRENT = PasswordChanges.CURRENT;

	private static final String NEW = PasswordChanges.NEW;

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

		if (!PasswordChanges.currentIsRight(user.getUsername(), body.currentPassword(),
				SessionManager.get().buildClient(request)))
			throw ApiProblem.validation(List.of(new FieldError(CURRENT, "wrong", WRONG)));
		// Refused whatever the install's password history: CE's store checks only that, and takes the same password as a
		// new one
		if (body.newPassword().equals(body.currentPassword()))
			throw ApiProblem.validation(List.of(new FieldError(NEW, "used-before", SAME)));
		PasswordChanges.store(user, body.newPassword(), caller.session(), null);

		PersonSessions.closeAllBut(user.getId(), user.getUsername(), caller.session().getSid());
		return Response.noContent().build();
	}

	/** The used-before refusal's sentence; {@link PasswordChanges}' */
	static String usedBefore(Date when) {
		return PasswordChanges.usedBefore(when);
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
