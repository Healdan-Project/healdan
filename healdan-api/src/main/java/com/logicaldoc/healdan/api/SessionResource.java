// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api;

import java.util.ArrayList;
import java.util.List;

import org.apache.commons.lang.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.logicaldoc.core.PersistenceException;
import com.logicaldoc.core.security.Client;
import com.logicaldoc.core.security.HealdanThrottle;
import com.logicaldoc.core.security.Session;
import com.logicaldoc.core.security.SessionManager;
import com.logicaldoc.core.security.authentication.AccountNotFoundException;
import com.logicaldoc.core.security.authentication.AuthenticationException;
import com.logicaldoc.core.security.authentication.PasswordExpiredException;
import com.logicaldoc.core.security.authentication.PasswordWeakException;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.core.security.user.UserDAO;
import com.logicaldoc.core.security.user.UserSource;
import com.logicaldoc.healdan.admin.people.PersonSessions;
import com.logicaldoc.healdan.api.model.FieldError;
import com.logicaldoc.healdan.api.model.PasswordAtSignIn;
import com.logicaldoc.healdan.api.model.WebSignIn;
import com.logicaldoc.healdan.api.model.WebSignedIn;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

/**
 * {@code /v1/session}: signing in to the browser's web session with a
 * username and password, for the sign-in page (sign-in page spec sections 6.1
 * and 8.1), and signing out of the browser's web session, for
 * Healdan's own pages (M6 spec section 8.5). A device token signs out with
 * {@code DELETE /v1/auth/tokens/current} instead.
 */
@Component
@Path("/v1/session")
public class SessionResource {

	private static final Logger log = LoggerFactory.getLogger(SessionResource.class);

	static final String SIGN_IN_FAILED = "The username or password is wrong.";

	static final String ACCOUNT_REFUSED = "This account can't sign in now. Contact an administrator.";

	static final String NEEDNT_CHANGE = "Your password doesn't have to change. Sign in with it.";

	static final String MUST_CHANGE = "Your password has to change before you can sign in.";

	/**
	 * Signs in through CE's whole chain, throttle included, and hands the
	 * browser the session. The answers never tell a wrong username from a
	 * wrong password, an account with no password from either; only the right
	 * password hears that the account is refused or has to change.
	 *
	 * @param body the username as typed, and the password
	 * @param request the HTTP request
	 * @param response the HTTP response, for the session's cookie
	 * @return {@code 200} with the path to land on
	 */
	@POST
	@Public
	@Consumes(MediaType.APPLICATION_JSON)
	@Produces(MediaType.APPLICATION_JSON)
	public WebSignedIn signIn(WebSignIn body, @Context HttpServletRequest request,
			@Context HttpServletResponse response) {
		BrowserSignIn.checkPageRequest(request);

		List<FieldError> errors = new ArrayList<>();
		String username = body != null ? body.username() : null;
		String password = body != null ? body.password() : null;
		if (StringUtils.isBlank(username))
			errors.add(new FieldError("username", "required", "Username is required."));
		if (StringUtils.isEmpty(password))
			errors.add(new FieldError("password", "required", "Password is required."));
		if (!errors.isEmpty())
			throw ApiProblem.validation(errors);

		// Trimmed before anything reads it: CE's chain looks the name up as given, and PostgreSQL compares spaces
		username = username.trim();
		if (!impersonationIsWellFormed(username))
			throw new ApiProblem(401, "sign-in-failed", SIGN_IN_FAILED);

		Session session = openAs(username, password, request);

		BrowserSignIn.handOver(session, request, response);
		return new WebSignedIn(BrowserSignIn.landingPath(request));
	}

	/**
	 * CE's chain splits {@code a>b} at the {@code >} without checking it, and
	 * fails with an error on a name that has no second half, so a name not of
	 * that shape, with neither half blank nor padded, never reaches it.
	 */
	private static boolean impersonationIsWellFormed(String username) {
		if (!username.contains(">"))
			return true;
		String[] names = username.split(">", -1);
		if (names.length != 2)
			return false;
		for (String name : names)
			if (name.isBlank() || !name.equals(name.trim()))
				return false;
		return true;
	}

	/**
	 * Signs in as {@link #open} does, and answers an impersonation
	 * ({@code a>b}) whose {@code b} is no account as one whose {@code b} is an
	 * account {@code a} may not act as, so a sign-in never tells which
	 * usernames exist. CE's chain runs the throttle and checks {@code a}'s
	 * password and account first, refusing and counting as for any other name,
	 * whatever {@code b} is; only then does it read {@code b}. For an account
	 * {@code a} may not act as it opens no session and counts nothing. For none
	 * it fails reading the missing account's impersonators
	 * ({@code AuthenticationChain.handleImpersonation}), having written and
	 * counted nothing either, and that failure is answered the same way.
	 */
	private static Session openAs(String username, String password, HttpServletRequest request) {
		try {
			return open(username, password, request);
		} catch (NullPointerException e) {
			// CE's chain throws a NullPointerException when it reads the impersonators of a target that doesn't exist;
			// that, and only that, is answered as any refusal. Any other NullPointerException is a defect and goes on.
			if (!username.contains(">") || exists(StringUtils.substringAfter(username, ">")))
				throw e;
			log.debug("An impersonating sign-in named a target that doesn't exist: CE's chain failed reading it");
			throw new ApiProblem(401, "sign-in-failed", SIGN_IN_FAILED);
		}
	}

	/** Whether the chain finds the account to act as: by its exact username, whatever login.ignorecase says */
	private static boolean exists(String username) {
		try {
			return UserDAO.get().findByUsername(username) != null;
		} catch (PersistenceException e) {
			throw new IllegalStateException("Can't read the account to act as", e);
		}
	}

	/** Signs in through CE's chain as {@code POST /v1/session} does, with its refusals */
	static Session open(String username, String password, HttpServletRequest request) {
		SessionManager sessions = SessionManager.get();
		Session session;
		try {
			session = sessions.newSession(username, password, sessions.buildClient(request));
		} catch (AuthenticationException e) {
			throw problem(e, username, password);
		}
		if (session == null)
			throw new ApiProblem(401, "sign-in-failed", SIGN_IN_FAILED);
		return session;
	}

	/**
	 * Changes a password that has to change, and signs in with the new one,
	 * for the sign-in page's second step. The order of the checks is the
	 * contract's: nothing here tells an account that can't change its password
	 * here from a wrong password.
	 *
	 * @param body the username as typed, the current password and the new one
	 * @param request the HTTP request
	 * @param response the HTTP response, for the session's cookie
	 * @return {@code 200} with the path to land on
	 */
	@POST
	@Path("password")
	@Public
	@Consumes(MediaType.APPLICATION_JSON)
	@Produces(MediaType.APPLICATION_JSON)
	public WebSignedIn changeAndSignIn(PasswordAtSignIn body, @Context HttpServletRequest request,
			@Context HttpServletResponse response) {
		BrowserSignIn.checkPageRequest(request);

		List<FieldError> errors = new ArrayList<>();
		String username = body != null ? body.username() : null;
		String current = body != null ? body.currentPassword() : null;
		String next = body != null ? body.newPassword() : null;
		if (StringUtils.isBlank(username))
			errors.add(new FieldError("username", "required", "Username is required."));
		if (StringUtils.isEmpty(current))
			errors.add(new FieldError(PasswordChanges.CURRENT, "required", "Current Password is required."));
		if (StringUtils.isEmpty(next))
			errors.add(new FieldError(PasswordChanges.NEW, "required", "New Password is required."));
		if (!errors.isEmpty())
			throw ApiProblem.validation(errors);

		username = username.trim();
		// A password here is the account's own, never the one of someone acting as it
		if (username.contains(">"))
			throw new ApiProblem(401, "sign-in-failed", SIGN_IN_FAILED);

		String account = HealdanThrottle.account(username);
		Client client = SessionManager.get().buildClient(request);
		if (!PasswordChanges.currentIsRight(username, current, client))
			throw new ApiProblem(401, "sign-in-failed", SIGN_IN_FAILED);

		User user = load(account);
		// A provider's account has no password here to change; the answer is a wrong password's
		if (user == null || user.getSource() != UserSource.DEFAULT)
			throw new ApiProblem(401, "sign-in-failed", SIGN_IN_FAILED);
		// CE's validateUser checks these before the password's age, so sign-in would refuse the account too
		if (!user.isEnabled() || (user.getType() != User.Type.DEFAULT && user.getType() != User.Type.READONLY))
			throw new ApiProblem(403, "account-refused", ACCOUNT_REFUSED);
		if (!UserDAO.get().isPasswordExpired(user.getUsername()))
			throw ApiProblem.conflict("refused", NEEDNT_CHANGE);

		// Refused whatever the install's password history: CE's store would see no change and revoke no device token
		if (next.equals(current))
			throw ApiProblem.validation(
					List.of(new FieldError(PasswordChanges.NEW, "used-before", OwnPasswordResource.SAME)));
		PasswordChanges.store(user, next, null, client);
		PersonSessions.closeAll(user.getId(), user.getUsername());

		Session session = open(username, next, request);
		BrowserSignIn.handOver(session, request, response);
		return new WebSignedIn(BrowserSignIn.landingPath(request));
	}

	private static User load(String account) {
		try {
			User found = UserDAO.get().getUser(account);
			return found == null ? null : UserDAO.get().findById(found.getId(), true);
		} catch (PersistenceException e) {
			throw new IllegalStateException("Can't read the account " + account, e);
		}
	}

	private static ApiProblem problem(AuthenticationException e, String username, String password) {
		ApiProblem throttled = AuthResource.throttled(e);
		if (throttled != null)
			return throttled;
		// CE found no such name, whatever the password
		if (e instanceof AccountNotFoundException)
			return new ApiProblem(401, "sign-in-failed", SIGN_IN_FAILED);
		// CE's chain reports these whatever the password given, so only the right one hears them
		if (HealdanThrottle.isPassword(username, password)) {
			// Not while acting as another account (a>b): POST /v1/session/password refuses that form, so the password
			// is changed by signing in as the account itself
			if ((e instanceof PasswordExpiredException || e instanceof PasswordWeakException) && !username.contains(">"))
				return new ApiProblem(401, "password-must-change", MUST_CHANGE);
			return new ApiProblem(403, "account-refused", ACCOUNT_REFUSED);
		}
		return new ApiProblem(401, "sign-in-failed", SIGN_IN_FAILED);
	}

	/**
	 * Closes the caller's CE session and ends the HTTP session, as signing out
	 * of the web page does. Nothing signs the person straight back in.
	 *
	 * @param request the HTTP request, for its HTTP session
	 * @return {@code 204}, or {@code 403 web-session-only} with a device
	 *         token
	 */
	@DELETE
	public Response signOut(@Context HttpServletRequest request) {
		Caller caller = Caller.current();
		if (caller.token() != null)
			throw new ApiProblem(403, "web-session-only",
					"Only Healdan's own pages sign out here. A device token signs out with DELETE /v1/auth/tokens/current.");

		SessionManager.get().kill(caller.session().getSid());
		HttpSession http = request.getSession(false);
		if (http != null) {
			try {
				http.invalidate();
			} catch (IllegalStateException e) {
				// Already ended, as by signing out on another tab
			}
		}
		return Response.noContent().build();
	}
}
