// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api;

import java.util.List;
import java.util.Optional;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.logicaldoc.core.security.Client;
import com.logicaldoc.core.security.Session;
import com.logicaldoc.core.security.SessionManager;
import com.logicaldoc.healdan.api.model.Handover;
import com.logicaldoc.healdan.token.ApiToken;
import com.logicaldoc.healdan.token.Handovers;
import com.logicaldoc.healdan.web.ReturnPath;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

/**
 * {@code /v1/auth/handover}: hands a device token's person over to the helper's web view (the helper's Save page
 * spec, section 7.1). The helper asks for a one-time code with its token, and the web view redeems the code, as a
 * page load, for a web session of its own, so the page never sees the token. Every answer is {@code no-store}, and
 * nothing here logs a code.
 */
@Component
@Path("/v1/auth/handover")
public class HandoverResource {

	/** What the web view is told for any code that doesn't work, and nothing more */
	static final String EXPIRED = "This link has expired.";

	/** The id of the web view's client, in CE's session */
	static final String CLIENT_ID = "helper";

	/** A token past {@code Handovers}' limit of codes a minute */
	static final String TOO_MANY = "This device has asked for too many handover codes. Try again in a minute.";

	/**
	 * The helper pages this server serves, the paths {@code apps/helper}'s {@code App.tsx} draws (the helper pages spec,
	 * section 6.5). The helper opens a page's window only when the handover's answer names its path, so a helper newer
	 * than the server opens its native window at once for a page the server lacks. A new page joins this list.
	 */
	static final List<String> PAGES = List.of("/helper/save", "/helper/open", "/helper/properties");

	/**
	 * The helper pages' build, which {@code healdan-web}'s jar holds (its {@code HelperPagesServlet.ROOT}): a server built
	 * without it ({@code -Dhealdan.web.skip=true}) answers every page {@code 503}, so it names none
	 */
	static final String HELPER_BUILD = "healdan/app/helper/index.html";

	/** The pages this server names, looked at once */
	private static final List<String> SERVED = served(HandoverResource.class.getClassLoader());

	/** @return {@link #PAGES} when the loader has the helper pages' build, else none */
	static List<String> served(ClassLoader loader) {
		return loader.getResource(HELPER_BUILD) != null ? PAGES : List.of();
	}

	/** The {@code Sec-Fetch-Site} values of a request a page on another site, or another host of it, started */
	private static final Set<String> OTHER_SITES = Set.of("cross-site", "same-site");

	private static final String NO_STORE = "no-store";

	private static final Logger log = LoggerFactory.getLogger(HandoverResource.class);

	/**
	 * Issues a one-time code for the device token making the request.
	 *
	 * @return {@code 201} with the code and {@link #PAGES}, or none without the pages' build; {@code 403 token-only} for a browser's session, a handed-over one included,
	 *         and {@code 429 too-many-attempts} past {@code Handovers}' limit for the token
	 */
	@POST
	public Response handOver() {
		Caller caller = Caller.current();
		ApiToken token = caller.token();
		if (token == null || caller.handedOver())
			return refuse(new ApiProblem(403, "token-only", "Only a device token asks for a handover code."));
		Handovers handovers = Handovers.get();
		if (!handovers.allow(token.getId()))
			return refuse(new ApiProblem(429, "too-many-attempts", TOO_MANY));
		Handover handover = new Handover(handovers.issue(token), Handovers.LIFETIME.toSeconds(), SERVED);
		return Response.status(Response.Status.CREATED).type(MediaType.APPLICATION_JSON).entity(handover)
				.header(HttpHeaders.CACHE_CONTROL, NO_STORE).build();
	}

	/**
	 * Redeems a code: gives the browser a web session for the token's person and sends it to a page under
	 * {@code /helper/}. A request another site, or another host of this one, started ({@code Sec-Fetch-Site:
	 * cross-site} or {@code same-site}), and one from a browser that already holds a web session that wasn't handed
	 * over, are refused as an expired code is, before the code is looked at, so it stays unused and the browser's own
	 * session stays open.
	 *
	 * @param code the code
	 * @param to where to land: a path under {@code /helper/}, else {@code /helper/save}
	 * @param request the request
	 * @param response the response, for the session's cookie
	 * @return {@code 302} to the page, or {@code 410} in plain text for a code that doesn't work, whatever the reason
	 */
	@GET
	@Path("{code}")
	@Public
	public Response redeem(@PathParam("code") String code, @QueryParam("to") String to,
			@Context HttpServletRequest request, @Context HttpServletResponse response) {
		// Before the code is looked at: a link from another site neither plants a session nor uses the code up, and a
		// link opened in a browser someone is signed in to never replaces their session with another's
		if (otherSite(request.getHeader(WebSessionRoute.FETCH_SITE))
				|| WebSessionRoute.pageSession(request).isPresent())
			return expired();
		Client client = SessionManager.get().buildClient(request);
		client.setId(CLIENT_ID);
		Optional<Session> session;
		try {
			session = Handovers.get().redeem(code, client);
		} catch (RuntimeException e) {
			// Only the class, as its message could name the session
			log.warn("A handover couldn't be redeemed ({})", e.getClass().getName());
			return expired();
		}
		if (session.isEmpty())
			return expired();
		try {
			BrowserSignIn.handOver(session.get(), request, response);
		} catch (RuntimeException e) {
			// handOver closed the session; only the class, as its message could name the session
			log.warn("A handed-over session couldn't be given to the web view ({})", e.getClass().getName());
			return expired();
		}
		return Response.status(Response.Status.FOUND)
				.header(HttpHeaders.LOCATION, request.getServletContext().getContextPath() + ReturnPath.safeHelper(to))
				.header(HttpHeaders.CACHE_CONTROL, NO_STORE).header("Referrer-Policy", "no-referrer").build();
	}

	/** Set.of's contains refuses a null, as for a request without the header */
	private static boolean otherSite(String fetchSite) {
		return fetchSite != null && OTHER_SITES.contains(fetchSite);
	}

	private static Response refuse(ApiProblem problem) {
		return Response.fromResponse(ProblemMapper.problem(problem)).header(HttpHeaders.CACHE_CONTROL, NO_STORE)
				.build();
	}

	private static Response expired() {
		return Response.status(Response.Status.GONE).type(MediaType.TEXT_PLAIN_TYPE.withCharset("utf-8"))
				.entity(EXPIRED).header(HttpHeaders.CACHE_CONTROL, NO_STORE).build();
	}
}
