// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.app;

import java.io.IOException;
import java.util.Optional;

import com.logicaldoc.core.PersistenceException;
import com.logicaldoc.core.document.Document;
import com.logicaldoc.core.document.DocumentDAO;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.healdan.api.ApiViews;
import com.logicaldoc.healdan.api.WebSessionRoute;
import com.logicaldoc.healdan.security.AccessChecks;
import com.logicaldoc.healdan.web.OldLink;

import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.annotation.WebFilter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Opens the Classic Interface's old links ({@link OldLink}: <code>/display?docId=N</code>,
 * <code>/display/docId/N</code>, <code>/frontend.jsp?docId=N</code>, and the same with <code>folderId</code>) in the
 * User app, for everyone, administrators too (issue #345), in front of CE's <code>DisplayServlet</code> and
 * <code>frontend.jsp</code>, which it never changes. Anything else passes to CE as it was, as does any method but
 * <code>GET</code> and <code>HEAD</code>.
 * <ul>
 * <li>A document the person may read, in a Store, with a doc # and no shortcut (what the API shows): <code>302</code>
 * to <code>/app/doc/&lt;doc #&gt;</code>.</li>
 * <li>Any other document (missing, deleted, unreadable, outside the Stores, without a doc #, or a shortcut, which the
 * app doesn't show): <code>302</code> to {@link #NOT_FOUND}, an address the app doesn't know, so it says only "Not
 * found, or you can't see it.", never which.</li>
 * <li>A folder: <code>302</code> to <code>/app/folders/&lt;id&gt;</code>, where the app checks the folder itself and
 * says the same for one the person can't see.</li>
 * <li>No web session the API would accept ({@link WebSessionRoute}, as <code>AppServlet</code> asks): <code>302</code>
 * to the sign-in page with the link's id, as CE's <code>QueryStringFilter</code> sends one with a query, so that
 * <code>LoginLandingFilter</code> brings the sign-in back to the link.</li>
 * </ul>
 * Registered by annotation, as the Docker image rebuilds <code>web.xml</code>, so it runs after the filters
 * <code>web.xml</code> names, Spring Security's among them: a signed-out link with a query is sent to the sign-in page
 * there, and the path form, which <code>/display/*</code> lets anyone reach, here. Its patterns are literals, which
 * <code>ClassicAddressesTest</code> reads ({@link OldLink#DISPLAY} is <code>/display</code>).
 */
@WebFilter(urlPatterns = { "/display", "/display/*", "/frontend.jsp" })
public class OldLinkFilter implements Filter {

	/** An address of the User app that names nothing, where the app says what it says of anything it can't show */
	static final String NOT_FOUND = "/app/not-found";

	/** The User app's address of a document, by its doc # */
	static final String DOCUMENT = "/app/doc/";

	/** The User app's address of a folder, by its id */
	static final String FOLDER = "/app/folders/";

	@Override
	public void doFilter(ServletRequest servletRequest, ServletResponse servletResponse, FilterChain chain)
			throws IOException, ServletException {
		if (!(servletRequest instanceof HttpServletRequest request)
				|| !(servletResponse instanceof HttpServletResponse response)) {
			chain.doFilter(servletRequest, servletResponse);
			return;
		}
		Optional<OldLink> link = followed(request);
		if (link.isEmpty()) {
			chain.doFilter(servletRequest, servletResponse);
			return;
		}

		// Where it leads depends on who asks
		response.setHeader("Cache-Control", "no-store");
		// The deployed context path, never the request's spelling of it
		String context = request.getServletContext().getContextPath();
		User user = WebSessionRoute.session(request).map(WebSessionRoute::user).orElse(null);
		response.sendRedirect(context + (user == null ? link.get().signInPath() : destination(link.get(), user)));
	}

	/**
	 * Whether this filter answers the request, whoever asks: a <code>GET</code> or a <code>HEAD</code> that is an
	 * {@link OldLink}. {@link ClassicGateFilter}, also on <code>/frontend.jsp</code>, leaves exactly these to it, so the
	 * two never both answer one, in either order.
	 *
	 * @param request a request to one of this filter's addresses
	 * @return whether it is an old link this filter sends on
	 */
	static boolean answers(HttpServletRequest request) {
		return followed(request).isPresent();
	}

	/** @return the old link a <code>GET</code> or a <code>HEAD</code> follows; empty for anything else */
	private static Optional<OldLink> followed(HttpServletRequest request) {
		return "GET".equals(request.getMethod()) || "HEAD".equals(request.getMethod()) ? OldLink.of(request)
				: Optional.empty();
	}

	/**
	 * @param link an old link
	 * @param user who follows it, with its groups
	 * @return the User app's address it leads to, with no context path
	 */
	static String destination(OldLink link, User user) {
		if (link.kind() == OldLink.Kind.FOLDER)
			return FOLDER + link.id();
		try {
			Document document = DocumentDAO.get().findById(link.id());
			if (document == null || document.getTenantId() != user.getTenantId())
				return NOT_FOUND;
			Optional<Document> readable = AccessChecks.readableDocument(document, user);
			return readable.isPresent() && ApiViews.shows(readable.get()) ? DOCUMENT + Long.parseLong(readable.get().getCustomId())
					: NOT_FOUND;
		} catch (PersistenceException e) {
			throw new IllegalStateException("Can't find where the old link to document " + link.id() + " leads", e);
		}
	}
}
