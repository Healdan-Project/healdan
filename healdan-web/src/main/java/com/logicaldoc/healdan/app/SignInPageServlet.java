// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.app;

import java.io.IOException;

import com.logicaldoc.healdan.api.BrowserSignIn;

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
			response.sendRedirect(request.getContextPath() + "/signin/");
			return;
		}
		// The reset link's page is never redirected: a redirect carries the link's fragment (its token) to the landing
		if (file(request.getPathInfo()) == null && !isResetLink(request.getPathInfo()) && signedIn(request)) {
			response.setHeader("Cache-Control", "no-store");
			response.sendRedirect(BrowserSignIn.landingPath(request));
			return;
		}
		super.doGet(request, response);
	}

	/** The path the email's link opens: its page is served to a signed-in visitor too */
	private static boolean isResetLink(String pathInfo) {
		return pathInfo.replaceAll("/+$", "").equals("/new-password");
	}
}
