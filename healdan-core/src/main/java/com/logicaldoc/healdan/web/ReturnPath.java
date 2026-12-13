// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.web;

import java.util.Locale;
import java.util.regex.Pattern;

import jakarta.servlet.http.HttpServletRequest;

/**
 * The page a signed-out visit to the User app or the Admin app comes back to after signing in. The sign-in's landing
 * (<code>healdan-api</code>'s <code>BrowserSignIn</code>) reads the HTTP session's <code>RequestedUrl</code>, so
 * nothing goes in that this class hasn't checked, which keeps a return path on this server: a path under
 * <code>/app/</code> or <code>/admin/</code> of letters, digits and <code>/ . _ ~ % - ? &amp; = + *</code> only
 * (<code>+</code> is a space in the apps' own queries, and <code>*</code> a search's wildcard, which the apps'
 * addresses leave as it is), with no <code>//</code> (M6 spec 8.3, admin spec 6.2), or an old link in CE's path form,
 * <code>/display/docId/N</code> or <code>/display/folderId/N</code> ({@link #rememberOldLink}, issue #345). A refused
 * path, or a bare one, under <code>/admin</code> falls back to the Admin app's {@link #ADMIN_FALLBACK}, and any other
 * to the User app's {@link #FALLBACK}. <code>AppServlet</code> and <code>AdminAppServlet</code> forget it once a
 * signed-in page loads.
 */
public final class ReturnPath {

	/** The HTTP session attribute a sign-in's landing reads, as CE's <code>login.jsp</code> did */
	public static final String ATTRIBUTE = "RequestedUrl";

	public static final String FALLBACK = "/app/";

	/** Where a refused or bare path under <code>/admin</code> comes back to */
	public static final String ADMIN_FALLBACK = "/admin/";

	public static final int MAX_LENGTH = 2000;

	private static final Pattern ALLOWED = Pattern.compile("/(?:app|admin)/[A-Za-z0-9/._~%?&=+*-]*");

	/** <code>/admin</code> itself, or anything under it: not <code>/administrator/</code> */
	private static final Pattern ADMIN = Pattern.compile("/admin(?:[/?;].*)?", Pattern.DOTALL);

	/** Where a handover lands when its <code>to</code> is refused: the helper's Save page */
	public static final String HELPER_FALLBACK = "/helper/save";

	private static final Pattern HELPER = Pattern.compile("/helper/[A-Za-z0-9/._~%?&=+*-]*");

	/** An old link in CE's path form, as {@link OldLink#displayPath()} writes one: digits only */
	private static final Pattern OLD_LINK = Pattern.compile("/display/(?:docId|folderId)/[0-9]{1,18}");

	private ReturnPath() {
	}

	/**
	 * @param pathAndQuery an address relative to the context path
	 * @return it if it passes the rule, else {@link #ADMIN_FALLBACK} for one under <code>/admin</code> and
	 *         {@link #FALLBACK} for any other; never a value with a quote, an angle bracket or a backslash
	 */
	public static String safe(String pathAndQuery) {
		if (pathAndQuery == null)
			return FALLBACK;
		if (pathAndQuery.length() <= MAX_LENGTH && !pathAndQuery.contains("//")
				&& ALLOWED.matcher(pathAndQuery).matches())
			return pathAndQuery;
		return ADMIN.matcher(pathAndQuery).matches() ? ADMIN_FALLBACK : FALLBACK;
	}

	/**
	 * Where a handover may land (the helper's Save page spec, section 7.1): a page under <code>/helper/</code>, of the
	 * characters {@link #safe} allows, at most {@link #MAX_LENGTH} long, with no <code>//</code>, no <code>..</code>
	 * and no encoded dot (<code>%2e</code> in either case), which a browser takes as a dot when it resolves a path.
	 *
	 * @param pathAndQuery an address relative to the context path, possibly null
	 * @return it if it passes the rule, else {@link #HELPER_FALLBACK}
	 */
	public static String safeHelper(String pathAndQuery) {
		if (pathAndQuery != null && pathAndQuery.length() <= MAX_LENGTH && !pathAndQuery.contains("//")
				&& !pathAndQuery.contains("..") && !pathAndQuery.toLowerCase(Locale.ROOT).contains("%2e")
				&& HELPER.matcher(pathAndQuery).matches())
			return pathAndQuery;
		return HELPER_FALLBACK;
	}

	/**
	 * Stores the deployed context path (the server's, never the request's spelling of it, which a client controls) and
	 * {@link #safe(String)} as {@link #ATTRIBUTE} in the HTTP session, creating it.
	 */
	public static void remember(HttpServletRequest request, String pathAndQuery) {
		request.getSession(true).setAttribute(ATTRIBUTE,
				request.getServletContext().getContextPath() + safe(pathAndQuery));
	}

	/**
	 * Stores the deployed context path and the old link in CE's path form as {@link #ATTRIBUTE} in the HTTP session,
	 * creating it, so the sign-in ends where the link leads
	 *
	 * @param request the request to the sign-in page
	 * @param link the old link its query names
	 */
	public static void rememberOldLink(HttpServletRequest request, OldLink link) {
		String path = link.displayPath();
		if (!OLD_LINK.matcher(path).matches())
			throw new IllegalArgumentException("Not an old link's path: " + path);
		request.getSession(true).setAttribute(ATTRIBUTE, request.getServletContext().getContextPath() + path);
	}

	/**
	 * @param stored the HTTP session's {@link #ATTRIBUTE}, or null
	 * @return true if it's a return path into the User app or the Admin app still waiting for a sign-in, which only
	 *         {@link #remember} stores, or to an old link, which only {@link #rememberOldLink} stores; false for
	 *         none, or for an earlier landing such as <code>frontend.jsp</code>
	 */
	public static boolean waiting(Object stored, HttpServletRequest request) {
		String context = request.getServletContext().getContextPath();
		return stored instanceof String path
				&& (path.startsWith(context + FALLBACK) || path.startsWith(context + ADMIN_FALLBACK)
						|| path.startsWith(context) && OLD_LINK.matcher(path.substring(context.length())).matches());
	}
}
