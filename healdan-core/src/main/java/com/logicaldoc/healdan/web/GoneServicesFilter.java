// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.web;

import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.List;
import java.util.Locale;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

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
 * Answers every address that is gone {@code 404}, with no body and {@code no-store}, signed in or not, whatever
 * {@code context.properties} says, and sends the Classic Interface's pages to the User app. There's no setting to bring
 * any of them back.
 * <ul>
 * <li>WebDAV ({@code /webdav}), CMIS ({@code /service/cmis}) and LogicalDOC's web services ({@code /services}), whose
 * plugins the build leaves out of the WAR (Admin app Stage 2 spec section 9.1, Healdan-Project/healdan#385).</li>
 * <li>Everything the Classic Interface served, which no longer ships: its services, data, servlets, module files,
 * skins, JSP fragments, viewer, setup wizard, GWT sign-in page and Spring Security's form sign-in (the Classic
 * Interface's removal spec section 5.1). All of {@link #GONE}.</li>
 * <li>Its pages, {@link #MOVED}: a {@code GET} or {@code HEAD} there is a {@code no-store} {@code 302} to the User
 * app, which sends a signed-out person to sign in; any other method is {@code 404}. An old link to a document or a
 * folder at {@code /frontend.jsp} ({@link OldLink}, by {@code GET} or {@code HEAD}, the container's path spelt exactly
 * so, as {@code OldLinkFilter}'s mapping minds case) passes untouched, so Spring Security sends a signed-out one to
 * sign in, and {@code healdan-web}'s {@code OldLinkFilter} a signed-in one to the app.</li>
 * </ul>
 * Without it, the User app would answer a signed-in person with its page, and Spring Security would answer a
 * signed-out one {@code 401}, or send them to sign in, or let them through to {@code j_spring_security_check}.
 * <p>
 * It runs before every other filter in the image, as the image's build puts it first in {@code web.xml}
 * ({@code docker/tools}' {@code GoneServicesWebXml}, checked by {@code WarGoneServicesTest}). Outside the image, its
 * annotation registers it after {@code web.xml}'s filters: still {@code 404} to anyone Spring Security lets through.
 * <p>
 * An address counts by every spelling that could reach a servlet, and nothing else: the path as sent, decoded once, and
 * the container's own (servlet path and path info), which the container has decoded once already and which isn't
 * decoded again, each without {@code ;} parameters, its {@code //} collapsed, its {@code .} and {@code ..} resolved
 * and in lower case, must be one of {@link #GONE} or under one. So {@code /servicesX} and {@code /webdavx} pass, and
 * so does {@code /%2577ebdav/x}, which the container decodes to {@code /%77ebdav/x}, a path no service has.
 * {@link #MOVED} counts the same way. Each answer is set directly, never through {@code sendError}, which could reach
 * LogicalDOC's error page. Nothing is logged above debug, and that line gives the path as normalised, never the
 * address sent, which can carry a session id, with any control character as a {@code ?}, so a decoded {@code %0a}
 * forges no line: whoever probes them learns nothing and fills no log.
 */
@WebFilter(urlPatterns = "/*", dispatcherTypes = { DispatcherType.REQUEST,
		DispatcherType.FORWARD }, asyncSupported = true)
public class GoneServicesFilter implements Filter {

	/** The addresses that are gone, each with everything under it, in lower case */
	static final List<String> GONE = List.of("/webdav", "/service/cmis", "/services", "/frontend", "/data",
			"/wk-event", "/upload", "/uploadresource", "/thumbnail", "/convertpdf", "/download-attachment",
			"/download-ticket", "/zip-export", "/stat", "/log", "/avatar", "/legal", "/dashletcontent", "/echo",
			"/sessions", "/setup", "/setup.jsp", "/prev", "/body.jsp", "/header.jsp", "/footer.jsp", "/detectmobile.jsp",
			"/releasecheck.jsp", "/login", "/pswrecovery", "/j_spring_security_check", "/skin", "/skin-tahoe",
			"/skin-shiva", "/fontawesome", "/js", "/sc", "/license", "/webform", "/view");

	/** The Classic Interface's pages, each with everything under it, in lower case, which send a person to the app */
	static final List<String> MOVED = List.of("/frontend.jsp", "/mobile.jsp", "/mobile");

	/** The page of {@link #MOVED} where an old link ({@link OldLink}) arrives */
	private static final String OLD_LINK_PAGE = "/frontend.jsp";

	private static final Logger log = LoggerFactory.getLogger(GoneServicesFilter.class);

	@Override
	public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
			throws IOException, ServletException {
		if (request instanceof HttpServletRequest http && response instanceof HttpServletResponse reply) {
			String refused = matched(http, GONE);
			if (refused != null) {
				if (log.isDebugEnabled())
					log.debug("Answered 404 to {} {}: the address is gone", http.getMethod(), printable(refused));
				notFound(reply);
				return;
			}
			String moved = matched(http, MOVED);
			if (moved != null && !oldLink(http, moved)) {
				reply.setHeader("Cache-Control", "no-store");
				if (readOnly(http)) {
					// The deployed context path, never the request's spelling of it
					reply.sendRedirect(http.getServletContext().getContextPath() + Landing.APP);
				} else {
					if (log.isDebugEnabled())
						log.debug("Answered 404 to {} {}: the page moved", http.getMethod(), printable(moved));
					notFound(reply);
				}
				return;
			}
		}
		chain.doFilter(request, response);
	}

	/** A {@code 404} with no body that nothing caches, set directly */
	private static void notFound(HttpServletResponse reply) {
		reply.setHeader("Cache-Control", "no-store");
		reply.setStatus(HttpServletResponse.SC_NOT_FOUND);
	}

	/** @return whether it's a {@code GET} or a {@code HEAD} */
	private static boolean readOnly(HttpServletRequest request) {
		return "GET".equals(request.getMethod()) || "HEAD".equals(request.getMethod());
	}

	/**
	 * @param moved the request's path in {@link #MOVED}, normalised
	 * @return whether it is an old link at {@code /frontend.jsp} that {@code healdan-web}'s {@code OldLinkFilter}
	 *         follows: a {@code GET} or a {@code HEAD} that is an {@link OldLink}, whose path the container maps (servlet
	 *         path and path info) is exactly {@code /frontend.jsp}, as that filter's mapping, which minds case, needs.
	 *         Any other spelling, such as {@code /Frontend.jsp}, would reach no filter and get the container's
	 *         {@code 404}, so it goes to the app like the rest of {@link #MOVED}.
	 */
	private static boolean oldLink(HttpServletRequest request, String moved) {
		return OLD_LINK_PAGE.equals(moved) && OLD_LINK_PAGE.equals(mappedPath(request)) && readOnly(request)
				&& OldLink.of(request).isPresent();
	}

	/** @return the path the container maps, its servlet path and path info, as it gives them */
	private static String mappedPath(HttpServletRequest request) {
		String servletPath = request.getServletPath();
		String pathInfo = request.getPathInfo();
		return (servletPath == null ? "" : servletPath) + (pathInfo == null ? "" : pathInfo);
	}

	/**
	 * @return the path with each control character (C0, U+007F and C1, such as NEL) and each Unicode line or paragraph
	 *         separator (U+2028, U+2029) as a {@code ?}, so a decoded {@code %0a} or {@code %C2%85} can't start a line
	 *         of its own in the log
	 */
	static String printable(String path) {
		StringBuilder printable = new StringBuilder(path.length());
		for (int i = 0; i < path.length(); i++) {
			char c = path.charAt(i);
			printable.append(Character.isISOControl(c) || c == '\u2028' || c == '\u2029' ? '?' : c);
		}
		return printable.toString();
	}

	/**
	 * @param addresses {@link #GONE} or {@link #MOVED}
	 * @return the address as sent or as the container maps it, normalised, when it is one of the addresses or under
	 *         one; {@code null} when neither is
	 */
	private static String matched(HttpServletRequest request, List<String> addresses) {
		String uri = request.getRequestURI();
		String context = request.getContextPath();
		if (uri != null && context != null && !context.isEmpty() && uri.startsWith(context))
			uri = uri.substring(context.length());
		if (uri != null && !uri.isEmpty()) {
			String sent = normalised(uri);
			if (under(sent, addresses))
				return sent;
		}

		String mapped = mappedPath(request);
		if (!mapped.isEmpty()) {
			String normalised = normalised(mapped, false);
			if (under(normalised, addresses))
				return normalised;
		}
		return null;
	}

	/**
	 * @param pathWithinContext a path in the application, from its first {@code /}, as sent; anything after a
	 *        {@code ?} or {@code #} is left out
	 * @return whether it is one of {@link #GONE}, or under one, once normalised
	 */
	static boolean gone(String pathWithinContext) {
		return pathWithinContext != null && !pathWithinContext.isEmpty()
				&& under(normalised(pathWithinContext), GONE);
	}

	/**
	 * @param normalised a path as {@link #normalised(String, boolean)} gives it
	 * @param addresses {@link #GONE} or {@link #MOVED}
	 * @return whether it is one of the addresses, or under one
	 */
	private static boolean under(String normalised, List<String> addresses) {
		for (String address : addresses)
			if (normalised.equals(address) || normalised.startsWith(address + "/"))
				return true;
		return false;
	}

	/**
	 * @return the path as sent, normalised: {@link #normalised(String, boolean)} with {@code sent}
	 */
	static String normalised(String path) {
		return normalised(path, true);
	}

	/**
	 * @param path a path in the application, from its first {@code /}
	 * @param sent whether it is the address as sent, which is cut at a {@code ?} or {@code #} and decoded once; the
	 *        container's own path has no query and is decoded already, so it is neither cut nor decoded again
	 * @return the path, its {@code ;} parameters dropped, its empty and {@code .} segments left out and its {@code ..}
	 *         resolved (never above the root), in lower case, from a {@code /}; a trailing {@code /} kept
	 */
	static String normalised(String path, boolean sent) {
		String decoded = path;
		if (sent) {
			int end = path.length();
			for (char stop : new char[] { '?', '#' }) {
				int at = path.indexOf(stop);
				if (at >= 0 && at < end)
					end = at;
			}
			decoded = decoded(path.substring(0, end));
		}

		Deque<String> segments = new ArrayDeque<>();
		String[] parts = decoded.split("/", -1);
		for (String part : parts) {
			int parameters = part.indexOf(';');
			String segment = parameters < 0 ? part : part.substring(0, parameters);
			if (segment.isEmpty() || segment.equals("."))
				continue;
			if (segment.equals("..")) {
				segments.pollLast();
				continue;
			}
			segments.addLast(segment);
		}
		StringBuilder normalised = new StringBuilder();
		for (String segment : segments)
			normalised.append('/').append(segment);
		if (normalised.isEmpty() || decoded.endsWith("/"))
			normalised.append('/');
		return normalised.toString().toLowerCase(Locale.ROOT);
	}

	/**
	 * @return the path with each {@code %XX} decoded once, as UTF-8; a {@code %} not followed by two hex digits stays
	 *         as it is, and a {@code +} is a plus, as in a path
	 */
	private static String decoded(String path) {
		if (path.indexOf('%') < 0)
			return path;
		ByteArrayOutputStream bytes = new ByteArrayOutputStream(path.length());
		byte[] raw = path.getBytes(StandardCharsets.UTF_8);
		for (int i = 0; i < raw.length; i++) {
			if (raw[i] == '%' && i + 2 < raw.length) {
				int high = Character.digit(raw[i + 1], 16);
				int low = Character.digit(raw[i + 2], 16);
				if (high >= 0 && low >= 0) {
					bytes.write(high * 16 + low);
					i += 2;
					continue;
				}
			}
			bytes.write(raw[i]);
		}
		return bytes.toString(StandardCharsets.UTF_8);
	}
}
