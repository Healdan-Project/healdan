// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.app;

import java.io.IOException;
import java.lang.reflect.Proxy;
import java.util.Collections;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.logicaldoc.core.PersistenceException;
import com.logicaldoc.core.security.Session;
import com.logicaldoc.core.security.SessionManager;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.core.security.user.UserDAO;
import com.logicaldoc.healdan.web.Landing;

import jakarta.servlet.Filter;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;
import jakarta.servlet.annotation.WebFilter;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

/**
 * Closes the Classic Interface to everyone outside the <code>admin</code> group (user app gaps spec 10). A request from
 * a signed-in person who isn't an administrator never reaches it: its pages ({@link ClassicAddresses#REDIRECTED}) send
 * them to the User app with a <code>302</code>, and everything else it serves ({@link ClassicAddresses#CLOSED}) is a
 * <code>403</code>, each <code>no-store</code>, set directly, never through <code>sendError</code>, which could reach
 * LogicalDOC's error page. Always on.
 * <ul>
 * <li>The session is found as LogicalDOC's servlets find it ({@link SessionManager#getSession}): a <code>sid</code>
 * header, the HTTP session, the <code>ldoc-sid</code> cookie and an API key count alike, as a gate that read only the web
 * session would leave the services open to a REST session. Finding it renews nothing and makes no HTTP session.</li>
 * <li>An administrator is a member of <code>admin</code> now: the account and its groups are loaded once at each
 * request ({@link UserDAO#findById(long, boolean)}), never taken from the session, and a session opened as another
 * account is that account's.</li>
 * <li>A request with no open session passes: LogicalDOC's own security has sent it to sign in, or the address is
 * public. Only the first place the lookup finds a sid counts, as for LogicalDOC: a junk sid there passes the gate,
 * whatever comes after it. LogicalDOC's servlets then find no session either, and Spring Security's context comes from
 * the same lookup, so one is reachable only where Spring lets a request in without a session. The one service that
 * takes a sid of its own, <code>SecurityService.getSession(locale, sid)</code>, validates the sid in the RPC body and
 * shows a person only their own session.</li>
 * <li>A shared link's page, {@link ClassicAddresses#VIEWER} with a ticket, passes. That relies on LogicalDOC's page,
 * which shows a document by the ticket alone whenever a <code>ticketId</code> is given: it fails on a ticket it doesn't
 * know and never falls back to the person's session and their own permissions.</li>
 * <li>An old link to a document or a folder at <code>/frontend.jsp</code> is {@link OldLinkFilter}'s, which sends it
 * to the app for everyone: the container gives the two filters no order, so this one leaves exactly the requests
 * {@link OldLinkFilter#answers} to it, and the two never both answer one.</li>
 * </ul>
 * Registered by annotation, as the Docker image rebuilds <code>web.xml</code>, so it runs after the filters
 * <code>web.xml</code> names, Spring Security's among them, and before the container's own web socket filter, which
 * <code>/wk-event</code> needs. Its patterns are {@link ClassicAddresses#REDIRECTED} and {@link ClassicAddresses#CLOSED}
 * (an annotation takes only constants; <code>ClassicAddressesTest</code> checks they agree).
 */
@WebFilter(urlPatterns = { "/frontend.jsp", "/mobile.jsp", "/mobile/*", "/frontend/*", "/data/*", "/wk-event",
		"/upload", "/uploadresource", "/thumbnail", "/convertpdf/*", "/download-attachment", "/zip-export", "/stat",
		"/log", "/avatar", "/legal", "/dashletcontent", "/webservicechart", "/echo", "/sessions/*", "/prev/legal.jsp",
		"/prev/index.jsp", "/body.jsp", "/header.jsp", "/footer.jsp", "/detectmobile.jsp", "/releasecheck.jsp" })
public class ClassicGateFilter implements Filter {

	private static final Logger log = LoggerFactory.getLogger(ClassicGateFilter.class);

	/** What a non-admin reads where the Classic Interface was */
	static final String REFUSED = "The Classic Interface is for administrators.";

	/** The Classic Interface's page, where its old links also arrive */
	private static final String OLD_LINK_PAGE = "/frontend.jsp";

	@Override
	public void doFilter(ServletRequest servletRequest, ServletResponse servletResponse, FilterChain chain)
			throws IOException, ServletException {
		if (!(servletRequest instanceof HttpServletRequest request)
				|| !(servletResponse instanceof HttpServletResponse response) || oldLink(request)
				|| sharedLink(request)) {
			chain.doFilter(servletRequest, servletResponse);
			return;
		}

		boolean refused;
		try {
			refused = refused(request);
		} catch (PersistenceException | RuntimeException e) {
			// Never let a request through that couldn't be judged
			log.warn("Couldn't tell whether a request to the Classic Interface is an administrator's: {}",
					e.getClass().getName());
			response.setHeader("Cache-Control", "no-store");
			response.setStatus(HttpServletResponse.SC_SERVICE_UNAVAILABLE);
			response.setContentType("text/plain;charset=UTF-8");
			response.getWriter().write("Healdan isn't answering. Try again in a moment.");
			return;
		}
		if (!refused) {
			chain.doFilter(servletRequest, servletResponse);
			return;
		}

		response.setHeader("Cache-Control", "no-store");
		if (ClassicAddresses.redirected(address(request))) {
			// The deployed context path, never the request's spelling of it
			response.sendRedirect(request.getServletContext().getContextPath() + Landing.APP);
		} else {
			response.setStatus(HttpServletResponse.SC_FORBIDDEN);
			response.setContentType("text/plain;charset=UTF-8");
			response.getWriter().write(REFUSED);
		}
	}

	/** @return the request's path in the application, with no context path or query */
	private static String address(HttpServletRequest request) {
		String path = request.getServletPath() != null ? request.getServletPath() : "";
		return request.getPathInfo() != null ? path + request.getPathInfo() : path;
	}

	/**
	 * @return whether {@link OldLinkFilter} answers it: an old link at <code>/frontend.jsp</code>, the one address the
	 *         two filters share. Anywhere else a <code>docId</code> is no old link, and the request is judged
	 */
	private static boolean oldLink(HttpServletRequest request) {
		return OLD_LINK_PAGE.equals(address(request)) && OldLinkFilter.answers(request);
	}

	/**
	 * @return whether it is a shared link's page: the viewer with a ticket, which the page then shows by the ticket
	 *         alone, never by the person's own permissions
	 */
	private static boolean sharedLink(HttpServletRequest request) {
		return ClassicAddresses.VIEWER.equals(address(request))
				&& request.getParameter(ClassicAddresses.TICKET) != null;
	}

	/**
	 * @return whether the request has an open session of someone outside the <code>admin</code> group, or of an
	 *         account that no longer exists
	 * @throws PersistenceException if the groups can't be read
	 */
	private static boolean refused(HttpServletRequest request) throws PersistenceException {
		Session session = SessionManager.get().getSession(withoutNewSession(request));
		if (session == null)
			return false;
		// Loaded once with its groups; AccessChecks.isAdmin would load it again outside a transaction, at every file
		User user = UserDAO.get().findById(session.getUserId(), true);
		return user == null || !user.isAdmin();
	}

	/**
	 * @return the request, or, when it has no HTTP session, the request seen with an empty one that it never gets:
	 *         {@link SessionManager#getSession} asks for the HTTP session with <code>getSession(true)</code>, which
	 *         would give every request it reads one
	 */
	static HttpServletRequest withoutNewSession(HttpServletRequest request) {
		if (request.getSession(false) != null)
			return request;
		return new HttpServletRequestWrapper(request) {
			@Override
			public HttpSession getSession(boolean create) {
				HttpSession existing = super.getSession(false);
				return existing != null ? existing : NO_SESSION;
			}

			@Override
			public HttpSession getSession() {
				return getSession(true);
			}
		};
	}

	/** An HTTP session that holds nothing, which only {@link #withoutNewSession}'s request hands out, to be read */
	private static final HttpSession NO_SESSION = (HttpSession) Proxy.newProxyInstance(
			ClassicGateFilter.class.getClassLoader(), new Class<?>[] { HttpSession.class }, (proxy, method, args) -> {
				return switch (method.getName()) {
				case "getAttribute" -> null;
				case "getAttributeNames" -> Collections.emptyEnumeration();
				case "hashCode" -> System.identityHashCode(proxy);
				case "equals" -> proxy == args[0];
				case "toString" -> "no HTTP session";
				default -> throw new IllegalStateException("The request has no HTTP session: " + method.getName());
				};
			});
}
