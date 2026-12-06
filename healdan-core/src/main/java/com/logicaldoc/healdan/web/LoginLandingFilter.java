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
 * Sends <code>login.jsp</code> to Healdan's own sign-in page, <code>/signin/</code>, after giving it a
 * <code>RequestedUrl</code> when the HTTP session has none waiting, so a plain sign-in
 * lands where <code>ui.start</code> says. Only a return path into the User app or the Admin app, or to an old link,
 * waits ({@link ReturnPath#waiting}); an earlier landing, which nothing clears after its sign-in, is replaced. With
 * <code>?switch</code> it does nothing, so <code>login.jsp</code>'s own clearing of the value still works (M6 spec 8.4,
 * admin spec 6.2).
 * <p>
 * A sign-in page with an old link's id (<code>?docId=N</code> or <code>?folderId=N</code>), where CE's
 * <code>QueryStringFilter</code> and <code>OldLinkFilter</code> send a signed-out {@link OldLink}, comes back to that
 * link in CE's path form, whatever else waits, so the sign-in ends where the link leads (issue #345). The password form
 * adds the page's own query to it; a provider's sign-in lands on it as it is.
 * <p>
 * The page is never <code>login.jsp</code>'s own: the request is always answered with a redirect, and the chain is never
 * called. The <code>signin</code> parameter M4 sends with a refused provider sign-in is passed on when it is a short
 * code ({@link #CODE}).
 */
@WebFilter("/login.jsp")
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
				// Only digits from the link: login.jsp writes the value into a script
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
