// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.web;

import java.io.IOException;

import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.annotation.WebFilter;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Switches off the routes of LogicalDOC's GWT sign-in page that answer anyone, signed in or not: the password recovery
 * and the sign-in page's own RPC (it tells whether a username exists, the security settings and the system's
 * information). Spring Security lets them through unauthenticated, so they are answered <code>404</code>, with no body,
 * before anything runs. Nothing is logged above debug: whoever probes them learns nothing and fills no log.
 * <p>
 * <code>j_spring_security_check</code> stays, as Spring Security answers it before any filter of Healdan's could.
 */
@WebFilter({ "/pswrecovery", "/login/login", "/login/security", "/login/info" })
public class RetiredSignInRoutesFilter implements Filter {

	@Override
	public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
			throws IOException, ServletException {
		if (response instanceof HttpServletResponse reply)
			reply.setStatus(HttpServletResponse.SC_NOT_FOUND);
		else
			chain.doFilter(request, response);
	}
}
