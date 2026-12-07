// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

import org.apache.commons.lang.StringUtils;
import org.springframework.stereotype.Component;

import com.logicaldoc.core.security.Client;
import com.logicaldoc.core.security.HealdanThrottle;
import com.logicaldoc.core.security.LoginThrottle;
import com.logicaldoc.core.security.Session;
import com.logicaldoc.core.security.SessionManager;
import com.logicaldoc.core.security.authentication.AuthenticationException;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.healdan.admin.people.PersonSessions;
import com.logicaldoc.healdan.api.model.FieldError;
import com.logicaldoc.healdan.api.model.ResetCompletion;
import com.logicaldoc.healdan.api.model.ResetFor;
import com.logicaldoc.healdan.api.model.ResetRequest;
import com.logicaldoc.healdan.api.model.ResetToken;
import com.logicaldoc.healdan.api.model.WebSignedIn;
import com.logicaldoc.healdan.signin.PasswordResets;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

/**
 * {@code /v1/password-reset}: Forgot Password on the sign-in page. It asks for
 * a link by email, checks the link's token, and completes it by choosing a new
 * password, which signs the person in (sign-in page spec sections 6.3, 8.1
 * and 9). The routes are public and only ever take the page's own requests.
 */
@Component
@Path("/v1/password-reset")
public class PasswordResetResource {

	static final String TOO_MANY_REQUESTS = "Too many links were asked for from this address. Try again in 15 minutes.";

	static final String LINK_EXPIRED = "A link to choose a new password works once, within 15 minutes of being sent. Ask for another.";

	/**
	 * Asks for a link. The answer is the same whoever the username is, and
	 * comes before the account is even looked up, so it tells nothing about
	 * the accounts. While the throttle blocks the request's address, or once
	 * the address has asked {@link PasswordResets#MAX_PER_ADDRESS} times in
	 * {@link PasswordResets#ADDRESS_WINDOW}, it's {@code 429} and nothing is
	 * sent.
	 *
	 * @param body the username as typed
	 * @param request the HTTP request
	 * @return {@code 202}, with no body
	 */
	@POST
	@Public
	@Consumes(MediaType.APPLICATION_JSON)
	public Response request(ResetRequest body, @Context HttpServletRequest request) {
		BrowserSignIn.checkPageRequest(request);
		if (body == null || StringUtils.isBlank(body.username()))
			throw ApiProblem.validation(List.of(new FieldError("username", "required", "Username is required.")));
		refuseABlockedAddress(request);
		if (!PasswordResets.allowFrom(SessionManager.get().buildClient(request).getAddress()))
			throw new ApiProblem(429, "too-many-attempts", TOO_MANY_REQUESTS);
		PasswordResets.request(body.username());
		return Response.accepted().build();
	}

	/**
	 * Checks a link without using it.
	 *
	 * @param body the token from the link
	 * @param request the HTTP request
	 * @return whose link it is
	 */
	@POST
	@Path("check")
	@Public
	@Consumes(MediaType.APPLICATION_JSON)
	@Produces(MediaType.APPLICATION_JSON)
	public ResetFor check(ResetToken body, @Context HttpServletRequest request) {
		BrowserSignIn.checkPageRequest(request);
		if (body == null || StringUtils.isEmpty(body.token()))
			throw ApiProblem.validation(List.of(new FieldError("token", "required", "Token is required.")));
		return PasswordResets.check(body.token()).map(ResetFor::new)
				.orElseThrow(() -> new ApiProblem(410, "link-expired", LINK_EXPIRED));
	}

	/**
	 * Uses a link once to choose a new password, closes the account's other
	 * sessions and device tokens, and signs the browser in. While the throttle
	 * blocks the request's address it's {@code 429}, and nothing changes.
	 *
	 * @param body the token and the new password
	 * @param request the HTTP request
	 * @param response the HTTP response, for the session's cookie
	 * @return {@code 200} with the path to land on
	 */
	@POST
	@Path("complete")
	@Public
	@Consumes(MediaType.APPLICATION_JSON)
	@Produces(MediaType.APPLICATION_JSON)
	public WebSignedIn complete(ResetCompletion body, @Context HttpServletRequest request,
			@Context HttpServletResponse response) {
		BrowserSignIn.checkPageRequest(request);

		List<FieldError> errors = new ArrayList<>();
		String token = body != null ? body.token() : null;
		String next = body != null ? body.newPassword() : null;
		if (StringUtils.isEmpty(token))
			errors.add(new FieldError("token", "required", "Token is required."));
		if (StringUtils.isEmpty(next))
			errors.add(new FieldError(PasswordChanges.NEW, "required", "New Password is required."));
		if (!errors.isEmpty())
			throw ApiProblem.validation(errors);
		refuseABlockedAddress(request);
		Client client = SessionManager.get().buildClient(request);

		// A refusal inside rolls the use back: the link stays usable for another try
		Optional<User> done = PasswordResets.complete(token, user -> {
			// Refused whatever the install's password history: CE's store would see no change and revoke no device token
			if (HealdanThrottle.isPassword(user.getUsername(), next))
				throw ApiProblem.validation(
						List.of(new FieldError(PasswordChanges.NEW, "used-before", OwnPasswordResource.SAME)));
			PasswordChanges.store(user, next, null, client);
			return user;
		});
		User user = done.orElseThrow(() -> new ApiProblem(410, "link-expired", LINK_EXPIRED));
		PersonSessions.closeAll(user.getId(), user.getUsername());

		Session session = SessionResource.open(user.getUsername(), next, request);
		BrowserSignIn.handOver(session, request, response);
		return new WebSignedIn(BrowserSignIn.landingPath(request, session.getUser()));
	}

	/**
	 * Refuses the request while the throttle blocks its address: before a link is asked for, and before one is used,
	 * as the sign-in that ends a reset would be refused once the new password was stored. Only the address counts here, as the new password
	 * lifts the account's own block; an empty username names no counter, since CE never counts a failure under one.
	 *
	 * @throws ApiProblem {@code 429 too-many-attempts}
	 */
	private static void refuseABlockedAddress(HttpServletRequest request) {
		try {
			LoginThrottle.checkLoginThrottle("", null, SessionManager.get().buildClient(request).getAddress());
		} catch (AuthenticationException e) {
			ApiProblem throttled = AuthResource.throttled(e);
			if (throttled != null)
				throw throttled;
			throw e;
		}
	}
}
