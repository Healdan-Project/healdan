// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.app;

import java.io.IOException;
import java.util.Date;
import java.util.Optional;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.logicaldoc.core.security.Session;
import com.logicaldoc.core.security.SessionManager;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.healdan.api.WebSessionRoute;
import com.logicaldoc.healdan.signin.ProviderRecheck;
import com.logicaldoc.healdan.token.ApiTokens;
import com.logicaldoc.healdan.token.Handovers;

import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Serves the built helper pages, which sit in this jar under {@link #ROOT}, at <code>/helper/</code> (the helper's
 * Save page spec, section 6.1), only to a session the Healdan Helper handed over (section 7.1a): the helper opens them
 * in its web view and signs that in first. Every address under it is its <code>index.html</code>, which routes it in
 * the browser, except the build's files.
 * <p>
 * Without such a session, an ordinary web session included, a page is a <code>401</code> with a line of plain text and
 * a file an empty <code>401</code>, both never kept: it never redirects to <code>/signin/</code> and never stores or
 * forgets a return path. If the check itself fails, as when the database doesn't answer, every path is the same
 * <code>no-store</code> <code>503</code>, a line of plain text to try again. Hashed files are <code>private</code>, and
 * the page <code>no-store</code>.
 */
@WebServlet(urlPatterns = "/helper/*", loadOnStartup = 3)
public class HelperPagesServlet extends BuiltAppServlet {

	private static final long serialVersionUID = 1L;

	private static final Logger log = LoggerFactory.getLogger(HelperPagesServlet.class);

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

	/**
	 * The person of the open session a handover code opened, as the API's web-session route asks: if they may still
	 * sign in, and the device token the session came from still works and its provider, when a check is due, keeps it.
	 * A session whose token no longer works is closed, as the API closes it. Tests make it fail.
	 */
	Optional<User> handedOverUser(HttpServletRequest request) {
		Session session = WebSessionRoute.session(request).filter(Handovers::handedOver).orElse(null);
		User user = session != null ? WebSessionRoute.user(session) : null;
		if (user == null)
			return Optional.empty();
		Date now = new Date();
		boolean working = ApiTokens.tokenOf(session).flatMap(id -> ApiTokens.get().usableById(id, now))
				.filter(token -> ProviderRecheck.get().keep(token, false)).isPresent();
		if (!working) {
			SessionManager.get().kill(session.getSid());
			return Optional.empty();
		}
		return Optional.of(user);
	}

	/** Open to a handed-over session's person, asked afresh at every request; a check that fails asks to try again */
	@Override
	Access access(HttpServletRequest request) {
		try {
			return handedOverUser(request).isPresent() ? Access.OPEN : Access.SIGN_IN;
		} catch (RuntimeException e) {
			log.warn("Can't tell whether a request to the helper's pages has a handed-over session, so it is asked to "
					+ "try again", e);
			return Access.UNCHECKED;
		}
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
		answerText(request, response, HttpServletResponse.SC_UNAUTHORIZED, REFUSAL);
	}
}
