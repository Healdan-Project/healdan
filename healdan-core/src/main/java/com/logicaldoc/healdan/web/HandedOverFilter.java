// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.web;

import java.io.IOException;

import com.logicaldoc.core.security.Session;
import com.logicaldoc.core.security.SessionManager;
import com.logicaldoc.healdan.token.Handovers;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.annotation.WebFilter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Keeps a session a handover code opened out of LogicalDOC's own addresses that the WAR keeps and that sign a request
 * in by its CE session (the helper's Save page spec, section 7.1a): CE's {@code /download}, which reads documents and
 * plugin files with whatever session {@link SessionManager#getSessionId} finds, the cookies included. Such a session
 * may do only what its device token may, and a token can't reach these addresses at all, so the request is
 * {@code 401}, {@code no-store}, with no body, set directly. Any other session passes, as does a request with none,
 * which CE answers as before. {@code /display} and {@code /error.jsp}, the other addresses kept, sign nothing in.
 */
@WebFilter(urlPatterns = { "/download", "/download/*" }, dispatcherTypes = { DispatcherType.REQUEST,
		DispatcherType.FORWARD })
public class HandedOverFilter implements Filter {

	@Override
	public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
			throws IOException, ServletException {
		if (request instanceof HttpServletRequest http && response instanceof HttpServletResponse reply
				&& handedOver(http)) {
			reply.setHeader("Cache-Control", "no-store");
			reply.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
			return;
		}
		chain.doFilter(request, response);
	}

	/** @return whether the open CE session LogicalDOC's servlets would find for the request was handed over */
	private static boolean handedOver(HttpServletRequest request) {
		Session session = SessionManager.get().getSession(request);
		return Handovers.handedOver(session);
	}
}
