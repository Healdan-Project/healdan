// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.app;

import java.util.List;

/**
 * The Classic Interface's addresses, as the block sorts them (user app gaps spec 10.2, 10.3), each a URL pattern as
 * <code>@WebFilter</code> takes one: exact, or a path ending in <code>/*</code>. {@link ClassicGateFilter} is mapped to
 * {@link #REDIRECTED} and {@link #CLOSED}, written out again in its annotation, which takes only constants;
 * <code>ClassicAddressesTest</code> checks the two agree, and that every address the WAR maps is in exactly one list.
 */
public final class ClassicAddresses {

	/** The Classic Interface's pages, where a non-admin is sent to the User app */
	public static final List<String> REDIRECTED = List.of("/frontend.jsp", "/mobile.jsp", "/mobile/*");

	/**
	 * What serves the Classic Interface and nothing else, refused to a non-admin: its GWT services, module files and
	 * data, its servlets (D22), its viewer without a ticket ({@link #VIEWER}), and the fragments its pages include,
	 * which a request can still name
	 */
	public static final List<String> CLOSED = List.of("/frontend/*", "/data/*", "/wk-event", "/upload",
			"/uploadresource", "/thumbnail", "/convertpdf/*", "/download-attachment", "/zip-export", "/stat", "/log",
			"/avatar", "/legal", "/dashletcontent", "/webservicechart", "/echo", "/sessions/*", "/prev/legal.jsp",
			"/prev/index.jsp", "/body.jsp", "/header.jsp", "/footer.jsp", "/detectmobile.jsp", "/releasecheck.jsp");

	/**
	 * What stays open to everyone, the gate never sees it: sign-in, the API and the apps, the old links, the downloads
	 * LogicalDOC's emails link to, shared links and the viewer's page they include, the web services, WebDAV and CMIS,
	 * the mobile apps' status pages, the start and error pages. Read only by the tests
	 */
	static final List<String> OPEN = List.of("/signin/*", "/login.jsp", "/j_spring_security_check", "/api/*",
			"/app/*", "/admin/*", "/display", "/display/*", "/download", "/download/*", "/download-ticket",
			"/prev/preview.jsp", "/services/*", "/webdav/*", "/service/cmis/*", "/android/*", "/ios/*",
			"/androidstatus.jsp", "/index.jsp", "/error.jsp");

	/** The Classic Interface's viewer, which a shared link's ticket opens to anyone */
	static final String VIEWER = "/prev/index.jsp";

	/** The parameter that makes {@link #VIEWER} a shared link's page, as the page itself reads it */
	static final String TICKET = "ticketId";

	private ClassicAddresses() {
	}

	/**
	 * @param address a path in the application, with no context path, such as <code>/mobile/index.html</code>
	 * @return whether it is one of {@link #REDIRECTED}
	 */
	static boolean redirected(String address) {
		return REDIRECTED.stream().anyMatch(pattern -> covers(pattern, address));
	}

	/**
	 * @param pattern a URL pattern: exact, or a path ending in <code>/*</code>
	 * @param address a path in the application
	 * @return whether the pattern covers it, as a container matches a path mapping
	 */
	static boolean covers(String pattern, String address) {
		if (pattern.endsWith("/*")) {
			String prefix = pattern.substring(0, pattern.length() - 2);
			return address.equals(prefix) || address.startsWith(prefix + "/");
		}
		return pattern.equals(address);
	}
}
