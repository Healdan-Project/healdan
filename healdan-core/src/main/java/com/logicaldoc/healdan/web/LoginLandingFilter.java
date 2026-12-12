// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.web;

import java.io.IOException;
import java.util.Optional;
import java.util.regex.Pattern;

import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.annotation.WebFilter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

/**
 * Sends <code>login.jsp</code>, and with it the context root and <code>index.jsp</code>, whose pages no longer ship (the
 * Classic Interface's removal spec section 5.1), to Healdan's own sign-in page, <code>/signin/</code>, after giving it
 * a <code>RequestedUrl</code> when the HTTP session has none waiting, so a plain sign-in lands in the User app
 * ({@link Landing}). Only a return path into the User app or the Admin app, or to an old link, waits
 * ({@link ReturnPath#waiting}); an earlier landing, which nothing clears after its sign-in, is replaced. With
 * <code>?switch</code>, which only the retired GWT page's link to its other layout sent, it leaves the HTTP session as it
 * is and only redirects (M6 spec 8.4, admin spec 6.2).
 * <p>
 * A sign-in page with an old link's id (<code>?docId=N</code> or <code>?folderId=N</code>), where CE's
 * <code>QueryStringFilter</code> and <code>OldLinkFilter</code> send a signed-out {@link OldLink}, comes back to that
 * link in CE's path form, whatever else waits, so the sign-in ends where the link leads (issue #345): the sign-in page's
 * and a provider's sign-in land on it as it is.
 * <p>
 * The page is never <code>login.jsp</code>'s own: the request is always answered with a redirect, and the chain is never
 * called. Its pattern <code>""</code> is the context root alone, under any context path. The <code>signin</code>
 * parameter M4 sends with a refused provider sign-in is passed on when it is a short code ({@link #CODE}).
 */
@WebFilter({ "", "/login.jsp", "/index.jsp" })
public class LoginLandingFilter implements Filter {

	/** What a refusal's code may be to be passed on to the sign-in page */
	static final Pattern CODE = Pattern.compile("[A-Za-z0-9_.-]{1,64}");

	@Override
	public void doFilter(ServletRequest servletRequest, ServletResponse response, FilterChain chain)
			throws IOException, ServletException {
		if (servletRequest instanceof HttpServletRequest request && request.getParameter("switch") == null) {
			// CE's anonymous sign-in is left to CE, as OldLink.of leaves its links
			Optional<OldLink> link = request.getParameter(OldLink.ANONYMOUS) == null ? OldLink.query(request)
					: Optional.empty();
			HttpSession session = request.getSession(false);
			if (link.isPresent())
				// Only the link's digits go in, so the landing is a path on this server whatever else the query holds
				ReturnPath.rememberOldLink(request, link.get());
			else if (session == null || !ReturnPath.waiting(session.getAttribute(ReturnPath.ATTRIBUTE), request))
				request.getSession(true).setAttribute(ReturnPath.ATTRIBUTE, Landing.start(request));
		}
		if (servletRequest instanceof HttpServletRequest request && response instanceof HttpServletResponse reply) {
			String path = request.getServletContext().getContextPath() + "/signin/";
			String code = request.getParameter("signin");
			if (code != null && CODE.matcher(code).matches())
				path += "?signin=" + code;
			reply.sendRedirect(path);
		} else
			chain.doFilter(servletRequest, response);
	}
}
