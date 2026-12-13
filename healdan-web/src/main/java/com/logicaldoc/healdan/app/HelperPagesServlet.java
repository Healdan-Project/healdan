// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.app;

import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;

import com.logicaldoc.healdan.api.WebSessionRoute;
import com.logicaldoc.healdan.token.Handovers;

import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Serves the built helper pages, which sit in this jar under {@link #ROOT}, at <code>/helper/</code> (the helper's Save
 * page spec, section 6.1), only to a session the Healdan Helper handed over (section 7.1a): the helper opens them in its
 * web view and signs that in first. Every address under it is its <code>index.html</code>, which routes it in the
 * browser, except the build's files.
 * <p>
 * Without such a session, an ordinary web session included, a page is a <code>401</code> with a line of plain text and
 * a file an empty <code>401</code>, both never kept: it never redirects to <code>/signin/</code> and never stores or
 * forgets a return path. Hashed files are <code>private</code>, and the page <code>no-store</code>.
 */
@WebServlet(urlPatterns = "/helper/*", loadOnStartup = 3)
public class HelperPagesServlet extends BuiltAppServlet {

	private static final long serialVersionUID = 1L;

	public static final String ROOT = "healdan/app/helper/";

	/** The User app's {@link AppServlet#POLICY}, with no worker and no frame, as the sign-in page's */
	public static final String POLICY = "default-src 'self'; script-src 'self'; style-src 'self'; "
			+ "img-src 'self' data: blob:; font-src 'self' data:; worker-src 'none'; connect-src 'self'; "
			+ "frame-src 'none'; object-src 'none'; frame-ancestors 'none'; base-uri 'none'; form-action 'self'";

	/** What a page answers someone without a handed-over session */
	static final String REFUSAL = "Open this page from Healdan Helper.";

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
		return "The helper's pages weren't built into this server.";
	}

	/** Open to a session a handover code opened whose person may still sign in, as the API's web-session route asks */
	@Override
	Access access(HttpServletRequest request) {
		return WebSessionRoute.session(request).filter(Handovers::handedOver).map(WebSessionRoute::user).isPresent()
				? Access.OPEN
				: Access.SIGN_IN;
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

	/** A line of plain text, with no redirect and no return path: only the helper opens these pages */
	@Override
	protected void answerSignIn(HttpServletRequest request, HttpServletResponse response) throws IOException {
		byte[] text = REFUSAL.getBytes(StandardCharsets.UTF_8);
		response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
		response.setHeader("Cache-Control", "no-store");
		response.setContentType(TYPES.get("txt"));
		response.setContentLength(text.length);
		if ("GET".equals(request.getMethod())) {
			try (OutputStream out = response.getOutputStream()) {
				out.write(text);
			}
		}
	}
}
