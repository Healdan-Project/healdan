// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.app;

import java.io.IOException;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.logicaldoc.core.security.user.User;
import com.logicaldoc.healdan.api.BrowserSignIn;
import com.logicaldoc.healdan.api.WebSessionRoute;

import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Serves the built sign-in page, which sits in this jar under {@link #ROOT}, at <code>/signin/</code> (sign-in page
 * spec 7.2). Open to anyone: it is the page people sign in on. Every address under it is its <code>index.html</code>,
 * which routes it in the browser, except the build's files. Someone who already has a web session and loads a page
 * goes to where they were headed, or the start page ({@link BrowserSignIn#landingPath}); the return path is never
 * forgotten here, as the sign-in is about to follow it. Nothing is kept by a proxy but the hashed files, which are
 * <code>private</code>.
 */
@WebServlet(urlPatterns = "/signin/*", loadOnStartup = 3)
public class SignInPageServlet extends BuiltAppServlet {

	private static final long serialVersionUID = 1L;

	private static final Logger log = LoggerFactory.getLogger(SignInPageServlet.class);

	public static final String ROOT = "healdan/app/signin/";

	/** The User app's {@link AppServlet#POLICY}, with no worker and no frame: the page draws and posts, nothing more */
	public static final String POLICY = "default-src 'self'; script-src 'self'; style-src 'self'; "
			+ "img-src 'self' data: blob:; font-src 'self' data:; worker-src 'none'; connect-src 'self'; "
			+ "frame-src 'none'; object-src 'none'; frame-ancestors 'none'; base-uri 'none'; form-action 'self'";

	/** Whether the request has a web session the API would take; tests replace it */
	boolean signedIn(HttpServletRequest request) {
		return AppServlet.hasWebSession(request);
	}

	@Override
	String root() {
		return ROOT;
	}

	@Override
	String policy() {
		return POLICY;
	}

	@Override
	String assetCacheControl() {
		return "private, max-age=31536000, immutable";
	}

	@Override
	String notBuilt() {
		return "The sign-in page wasn't built into this server.";
	}

	@Override
	Access access(HttpServletRequest request) {
		return Access.OPEN;
	}

	@Override
	boolean keepsReturnPath() {
		return true;
	}

	/** Files by the same rule as the Admin app's: under {@link #ASSETS}, or an extension the build has */
	@Override
	String file(String pathInfo) {
		String path = relative(pathInfo).orElse(null);
		if (path == null)
			return null;
		String last = lastSegment(pathInfo);
		if (path.startsWith(ASSETS) && !last.isEmpty())
			return path;
		int dot = last.lastIndexOf('.');
		return dot >= 0 && TYPES.containsKey(last.substring(dot + 1)) ? path : null;
	}

	@Override
	protected void doGet(HttpServletRequest request, HttpServletResponse response) throws IOException {
		if (request.getPathInfo() == null) {
			response.setHeader("Cache-Control", "no-store");
			// The query goes too: it's what the page says (?signin=<code>, ?signed-out), read only through its catalogue
			String query = request.getQueryString();
			response.sendRedirect(request.getContextPath() + "/signin/" + (query != null ? "?" + query : ""));
			return;
		}
		// The reset link's page is never redirected: a redirect carries the link's fragment (its token) to the landing
		if (file(request.getPathInfo()) == null && !isResetLink(request.getPathInfo()) && signedInOrNot(request)) {
			response.setHeader("Cache-Control", "no-store");
			response.sendRedirect(landingOrSetting(request));
			return;
		}
		super.doGet(request, response);
	}

	/**
	 * {@link #signedIn}, or false when that can't be told, as when the database doesn't answer: the page is then
	 * served as to anyone signed out, and says itself when Healdan isn't answering
	 */
	private boolean signedInOrNot(HttpServletRequest request) {
		try {
			return signedIn(request);
		} catch (RuntimeException e) {
			log.warn("Couldn't tell whether a visitor to the sign-in page is signed in: {}", e.getClass().getName());
			return false;
		}
	}

	/**
	 * Where a signed-in visitor goes: {@link #landing} for the web session's person, or, when that fails (as when the
	 * database doesn't answer while it reads their groups), for nobody known, the setting's start page, which
	 * <code>ClassicGateFilter</code> then judges, with a warn
	 */
	private String landingOrSetting(HttpServletRequest request) {
		User user = person(request);
		try {
			return landing(request, user);
		} catch (RuntimeException e) {
			if (user == null)
				throw e;
			log.warn("Couldn't work out the start page of who is signed in: {}", e.getClass().getName());
			return landing(request, null);
		}
	}

	/** {@link BrowserSignIn#landingPath}; tests replace it */
	String landing(HttpServletRequest request, User user) {
		return BrowserSignIn.landingPath(request, user);
	}

	/**
	 * The web session's person, for the start page, or null when that can't be told: the start page is then the
	 * setting's, and <code>ClassicGateFilter</code> sends anyone outside the <code>admin</code> group on from the
	 * Classic Interface
	 */
	private static User person(HttpServletRequest request) {
		try {
			return WebSessionRoute.session(request).map(WebSessionRoute::user).orElse(null);
		} catch (RuntimeException e) {
			log.warn("Couldn't read who is signed in for the start page: {}", e.getClass().getName());
			return null;
		}
	}

	/** The path the email's link opens: its page is served to a signed-in visitor too */
	private static boolean isResetLink(String pathInfo) {
		return pathInfo.replaceAll("/+$", "").equals("/new-password");
	}
}
