// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api;

import java.net.URI;
import java.net.URISyntaxException;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

import com.logicaldoc.core.security.Session;
import com.logicaldoc.core.security.SessionManager;
import com.logicaldoc.core.security.spring.LDDeferredSecurityContext;
import com.logicaldoc.healdan.token.Handovers;
import com.logicaldoc.healdan.web.Landing;
import com.logicaldoc.healdan.web.PublicAddress;
import com.logicaldoc.healdan.web.PublicAddress.Address;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;
import jakarta.ws.rs.core.HttpHeaders;

/**
 * What a sign-in that ends in the browser shares, whether it came back from a
 * provider (M4's callback) or from the sign-in page's own routes: refusing a
 * request that can't use the web session, handing the browser its CE session,
 * and where it lands (sign-in page spec sections 7.3 and 8.2).
 */
public final class BrowserSignIn {

	/** The sign-in page, under the context path */
	static final String PAGE = "/signin/";

	/** The HTTP session attribute CE's {@code AppServlet} keeps the page asked for in */
	private static final String REQUESTED_URL = "RequestedUrl";

	/** Spring Security's {@code HttpSessionSecurityContextRepository.SPRING_SECURITY_CONTEXT_KEY} */
	private static final String SECURITY_CONTEXT = "SPRING_SECURITY_CONTEXT";

	private static final String WEB_SESSION_ONLY = "Only Healdan's own pages sign in, never a device token.";

	private BrowserSignIn() {
	}

	/**
	 * Refuses a request the sign-in page's routes can't serve: one with a
	 * Bearer token, one that isn't a same-origin request of the page's own
	 * (the rules of {@link WebSessionRoute#refusal}), and one from a session a
	 * handover code opened, which may do only what its device token may (the
	 * helper's Save page spec, section 7.1a).
	 *
	 * @param request the request
	 * @throws ApiProblem {@code 403 web-session-only} or
	 *         {@code 403 web-session-refused}
	 */
	static void checkPageRequest(HttpServletRequest request) {
		if (TokenFilter.bearerScheme(request.getHeader(HttpHeaders.AUTHORIZATION)))
			throw new ApiProblem(403, "web-session-only", WEB_SESSION_ONLY);
		Optional<String> refusal = WebSessionRoute.refusal(request);
		if (refusal.isPresent())
			throw new ApiProblem(403, WebSessionRoute.REFUSED,
					"This request can't use the browser's session: %s.".formatted(refusal.get()));
		if (WebSessionRoute.session(request).filter(Handovers::handedOver).isPresent())
			throw new ApiProblem(403, "web-session-only", WEB_SESSION_ONLY);
	}

	/**
	 * Gives the browser the CE session as the password form does
	 * ({@code LDAuthenticationSuccessHandler}): a new HTTP session id against
	 * fixation, the HttpOnly {@code ldoc-sid} cookie on {@code /}, Secure when
	 * {@code cookies.secure} is on, and the session's id in the HTTP session,
	 * bound to it as {@code LDSecurityContextRepository} binds a password
	 * sign-in's, so killing the session in Sessions ends the HTTP session too.
	 * A CE session already in the HTTP session, if it isn't this one, is
	 * closed, and the password sign-in someone else left there is dropped, so
	 * neither can stand in for this one.
	 *
	 * @param session the CE session to give
	 * @param request the request
	 * @param response the response
	 * @throws RuntimeException after closing {@code session}, if the browser
	 *         couldn't be given it
	 */
	static void handOver(Session session, HttpServletRequest request, HttpServletResponse response) {
		try {
			WebSessionRoute.session(request).filter(earlier -> !earlier.getSid().equals(session.getSid()))
					.ifPresent(earlier -> SessionManager.get().kill(earlier.getSid()));
			request.getSession(true);
			request.changeSessionId();
			HttpSession httpSession = request.getSession(true);
			httpSession.removeAttribute(SECURITY_CONTEXT);

			Cookie cookie = new Cookie(SessionManager.COOKIE_SID, session.getSid());
			cookie.setHttpOnly(true);
			cookie.setSecure(
					com.logicaldoc.util.spring.Context.get().getConfig().getBoolean("cookies.secure", false));
			cookie.setPath("/");
			response.addCookie(cookie);
			SessionManager.get().saveSid(request, response, session.getSid());
			LDDeferredSecurityContext.bindServletSession(session.getSid(), httpSession);
		} catch (RuntimeException e) {
			SessionManager.get().kill(session.getSid());
			throw e;
		}
	}

	/**
	 * Ends a sign-in on the web page: works out where it lands ({@link #landingPath}), then hands the browser the
	 * session ({@link #handOver}). The landing comes first, so a failure to work it out closes the session before the
	 * browser holds it, as a failed handover does.
	 *
	 * @param session the CE session the sign-in opened
	 * @param request the request
	 * @param response the response, for the session's cookie
	 * @return the landing, as a path
	 * @throws RuntimeException after closing {@code session}, if either failed
	 */
	static String signIn(Session session, HttpServletRequest request, HttpServletResponse response) {
		String landing;
		try {
			landing = landingPath(request);
		} catch (RuntimeException e) {
			SessionManager.get().kill(session.getSid());
			throw e;
		}
		handOver(session, request, response);
		return landing;
	}

	/**
	 * Where a sign-in lands, as a path: the context path and the page the
	 * HTTP session's {@code RequestedUrl} waits with, with its query, if that
	 * is a page on this server under {@code login.jsp}'s conditions; otherwise
	 * the context path and {@link Landing#APP}, the app, for everyone. A path,
	 * so a person stays on the host name they used.
	 *
	 * @param request the request
	 * @return a path that starts with one {@code /}, never {@code //} and
	 *         never a scheme
	 */
	public static String landingPath(HttpServletRequest request) {
		String context = request.getContextPath() == null ? "" : request.getContextPath();
		String page = onThisServer(requested(request), context, origins(request));
		return page != null ? page : context + Landing.APP;
	}

	/**
	 * Where M4's callback lands, at the public address.
	 *
	 * @param request the callback's request
	 * @param address the server's public address
	 * @return an absolute address: the waiting page if it's on this server,
	 *         else the app ({@link Landing#APP})
	 */
	static String landingAddress(HttpServletRequest request, Address address) {
		String root = address.base().substring(address.origin().length());
		String page = onThisServer(requested(request), root, List.of(address.origin()));
		return page != null ? address.origin() + page : address.base() + Landing.APP;
	}

	/** The page the HTTP session waits with, or null for none, as for an HTTP session that has ended */
	private static String requested(HttpServletRequest request) {
		HttpSession httpSession = request.getSession(false);
		if (httpSession == null)
			return null;
		Object requested;
		try {
			requested = httpSession.getAttribute(REQUESTED_URL);
		} catch (IllegalStateException e) {
			// Invalidated meanwhile, as by signing out on another tab: nothing waits, as WebSessionRoute.session reads it
			return null;
		}
		return requested != null ? requested.toString() : null;
	}

	/** The public address's origin, if there is one, and the one the request came to, in lower case */
	private static List<String> origins(HttpServletRequest request) {
		int port = request.getServerPort();
		boolean plain = port <= 0 || ("http".equalsIgnoreCase(request.getScheme()) && port == 80)
				|| ("https".equalsIgnoreCase(request.getScheme()) && port == 443);
		String own = (request.getScheme() + "://" + request.getServerName() + (plain ? "" : ":" + port))
				.toLowerCase(Locale.ROOT);
		return PublicAddress.configured().map(a -> List.of(a.origin().toLowerCase(Locale.ROOT), own))
				.orElse(List.of(own));
	}

	/**
	 * @param requested a page asked for, as a path or an address; may be null
	 * @param context the install's path ({@code ""} or {@code /dms}), which the
	 *        page must be under
	 * @param origins the origins an address may name
	 * @return the page as a path and query, or null if it's anywhere else:
	 *         another host, port or scheme, a path that starts {@code //},
	 *         outside the install's path, or a path {@link URI} can't parse,
	 *         such as one with a backslash or a line break; a query it can't
	 *         parse, such as a {@code %} not followed by two hex digits, is
	 *         left off. Also null where {@code login.jsp} ignored it, as the
	 *         GWT modules' own addresses: ending in {@code /frontend}, or,
	 *         outside the User app and the Admin app, anything with
	 *         {@code /ace/}, {@code /sc/} or {@code /info}
	 */
	static String onThisServer(String requested, String context, List<String> origins) {
		if (requested == null)
			return null;

		URI uri = parse(requested);
		if (uri == null && requested.indexOf('?') >= 0)
			uri = parse(requested.substring(0, requested.indexOf('?')));
		if (uri == null)
			return null;
		if (uri.isOpaque())
			return null;
		if (uri.getScheme() != null || uri.getRawAuthority() != null) {
			if (uri.getScheme() == null || uri.getRawAuthority() == null)
				return null;
			String origin = (uri.getScheme() + "://" + uri.getRawAuthority()).toLowerCase(Locale.ROOT);
			if (!origins.contains(origin))
				return null;
		}

		String path = uri.getRawPath();
		if (path == null || !path.startsWith(context + "/") || path.startsWith("//"))
			return null;
		// login.jsp's own conditions, which kept the GWT modules' addresses out; the substrings never for the apps,
		// whose paths and queries (a search for "/info") may hold them
		boolean app = path.startsWith(context + "/app/") || path.startsWith(context + "/admin/");
		if (requested.endsWith("/frontend") || !app
				&& (requested.contains("/ace/") || requested.contains("/sc/") || requested.contains("/info")))
			return null;
		return path + (uri.getRawQuery() != null ? "?" + uri.getRawQuery() : "");
	}

	/** The address as a {@link URI}, or null if it isn't one */
	private static URI parse(String requested) {
		try {
			return new URI(requested);
		} catch (URISyntaxException e) {
			return null;
		}
	}
}
