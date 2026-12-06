// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.web;

import java.util.Optional;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import jakarta.servlet.http.HttpServletRequest;

/**
 * An old link of the Classic Interface to a document or a folder, one of its Permalinks, which people have sent:
 * <code>/display?docId=N</code>, CE's path form <code>/display/docId/N</code>, or <code>/frontend.jsp?docId=N</code>,
 * each with <code>folderId</code> in place of <code>docId</code> too. <code>N</code> is LogicalDOC's own id, not a doc
 * #. Healdan opens them in the User app (issue #345): <code>healdan-web</code>'s <code>OldLinkFilter</code> sends one
 * there, and {@link LoginLandingFilter} brings a signed-out one back to it after the sign-in.
 *
 * @param kind what it links to
 * @param id the document's or folder's id
 */
public record OldLink(Kind kind, long id) {

	/** What an old link names */
	public enum Kind {
		DOCUMENT("docId"), FOLDER("folderId");

		private final String parameter;

		Kind(String parameter) {
			this.parameter = parameter;
		}

		/** @return the query parameter, and the path form's first segment, that names it */
		public String parameter() {
			return parameter;
		}
	}

	/** Where CE answers its Permalinks, by redirecting them to the Classic Interface */
	public static final String DISPLAY = "/display";

	/** CE's own parameter for a sign-in as its anonymous user, which an old link with it is left to */
	static final String ANONYMOUS = "anonymous";

	/** An id as CE writes one: digits, no more than a <code>long</code> always holds */
	private static final Pattern ID = Pattern.compile("[0-9]{1,18}");

	/** CE's path form under {@link #DISPLAY} */
	private static final Pattern PATH = Pattern.compile("/(docId|folderId)/([0-9]{1,18})");

	/**
	 * @param request a request to <code>/display</code>, <code>/display/*</code> or <code>/frontend.jsp</code>
	 * @return the old link it is: <code>docId</code>, else <code>folderId</code>, in its query, as the Classic Interface
	 *         reads them; with neither, the path form under {@link #DISPLAY}. Empty for anything else, which CE answers
	 *         as before: no id, an id that isn't one (the query's is never passed over for the path's), or CE's
	 *         <code>anonymous</code> sign-in
	 */
	public static Optional<OldLink> of(HttpServletRequest request) {
		if (request.getParameter(ANONYMOUS) != null)
			return Optional.empty();
		if (request.getParameter(Kind.DOCUMENT.parameter) != null
				|| request.getParameter(Kind.FOLDER.parameter) != null)
			return query(request);
		if (!DISPLAY.equals(request.getServletPath()) || request.getPathInfo() == null)
			return Optional.empty();
		Matcher path = PATH.matcher(request.getPathInfo());
		if (!path.matches())
			return Optional.empty();
		Kind kind = Kind.DOCUMENT.parameter.equals(path.group(1)) ? Kind.DOCUMENT : Kind.FOLDER;
		return Optional.of(new OldLink(kind, Long.parseLong(path.group(2))));
	}

	/**
	 * @param request a request, such as one to <code>login.jsp</code>, where CE's <code>QueryStringFilter</code> and
	 *        <code>OldLinkFilter</code> send a signed-out old link with its id in the query
	 * @return the old link its query names: <code>docId</code>, else <code>folderId</code>; empty for neither, or for
	 *         one that isn't an id
	 */
	public static Optional<OldLink> query(HttpServletRequest request) {
		for (Kind kind : Kind.values()) {
			String value = request.getParameter(kind.parameter);
			if (value != null)
				return ID.matcher(value).matches() ? Optional.of(new OldLink(kind, Long.parseLong(value)))
						: Optional.empty();
		}
		return Optional.empty();
	}

	/**
	 * @return the link in CE's path form, such as <code>/display/docId/5</code>, with no context path: where a sign-in
	 *         comes back to, as the password form adds <code>login.jsp</code>'s own query to it, which another
	 *         <code>?</code> would break
	 */
	public String displayPath() {
		return DISPLAY + "/" + kind.parameter + "/" + id;
	}

	/**
	 * @return the sign-in page with the link's id, such as <code>/login.jsp?docId=5</code>, with no context path, as
	 *         CE's <code>QueryStringFilter</code> sends a signed-out one there
	 */
	public String signInPath() {
		return "/login.jsp?" + kind.parameter + "=" + id;
	}
}
