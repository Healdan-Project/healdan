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
 * Answers every address under WebDAV ({@code /webdav}), CMIS ({@code /service/cmis}) and LogicalDOC's web services
 * ({@code /services}) {@code 404}, with no body, signed in or not, whatever {@code context.properties} says (Admin app
 * Stage 2 spec section 9.1). There's no setting to bring them back. The build leaves their plugins out of the WAR
 * (Healdan-Project/healdan#385), so nothing is there to serve them; this keeps the answer {@code 404} for everyone,
 * where the User app would answer a signed-in person with its page and Spring Security a signed-out one
 * {@code 401}.
 * <p>
 * It runs before every other filter in the image, as the image's build puts it first in {@code web.xml}
 * ({@code docker/tools}' {@code GoneServicesWebXml}, checked by {@code WarGoneServicesTest}). Spring Security, one of
 * {@code web.xml}'s filters, would otherwise answer a signed-out request {@code 401} and ask for a password. Outside
 * the image, its annotation registers it after {@code web.xml}'s filters: still {@code 404} to anyone Spring Security
 * lets through.
 * <p>
 * An address counts by every spelling that could reach those servlets, and nothing else: the path as sent, decoded
 * once, and the container's own (servlet path and path info), which the container has decoded once already and which
 * isn't decoded again, each without {@code ;} parameters, its {@code //} collapsed, its {@code .} and {@code ..}
 * resolved and in lower case, must be one of {@link #GONE} or under one. So {@code /servicesX} and {@code /webdavx}
 * pass, and so does {@code /%2577ebdav/x}, which the container decodes to {@code /%77ebdav/x}, a path no service
 * has. Nothing is logged above debug, and that line gives the path as normalised, never the address sent, which can
 * carry a session id, with any control character as a {@code ?}, so a decoded {@code %0a} forges no line: whoever
 * probes them learns nothing and fills no log.
 */
@WebFilter(urlPatterns = "/*", dispatcherTypes = { DispatcherType.REQUEST,
		DispatcherType.FORWARD }, asyncSupported = true)
public class GoneServicesFilter implements Filter {

	/** The addresses that are gone, each with everything under it */
	static final List<String> GONE = List.of("/webdav", "/service/cmis", "/services");

	private static final Logger log = LoggerFactory.getLogger(GoneServicesFilter.class);

	@Override
	public void doFilter(ServletRequest request, ServletResponse response, FilterChain chain)
			throws IOException, ServletException {
		if (request instanceof HttpServletRequest http && response instanceof HttpServletResponse reply) {
			String refused = refused(http);
			if (refused != null) {
				if (log.isDebugEnabled())
					log.debug("Answered 404 to {} {}: the service is gone", http.getMethod(), printable(refused));
				reply.setStatus(HttpServletResponse.SC_NOT_FOUND);
				return;
			}
		}
		chain.doFilter(request, response);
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
	 * @return the address as sent or as the container maps it, normalised, when it is gone; {@code null} when neither
	 *         is
	 */
	private static String refused(HttpServletRequest request) {
		String uri = request.getRequestURI();
		String context = request.getContextPath();
		if (uri != null && context != null && !context.isEmpty() && uri.startsWith(context))
			uri = uri.substring(context.length());
		if (uri != null && !uri.isEmpty()) {
			String sent = normalised(uri);
			if (under(sent))
				return sent;
		}

		String servletPath = request.getServletPath();
		String pathInfo = request.getPathInfo();
		String mapped = (servletPath == null ? "" : servletPath) + (pathInfo == null ? "" : pathInfo);
		if (!mapped.isEmpty()) {
			String normalised = normalised(mapped, false);
			if (under(normalised))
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
		return pathWithinContext != null && !pathWithinContext.isEmpty() && under(normalised(pathWithinContext));
	}

	/**
	 * @param normalised a path as {@link #normalised(String, boolean)} gives it
	 * @return whether it is one of {@link #GONE}, or under one
	 */
	private static boolean under(String normalised) {
		for (String gone : GONE)
			if (normalised.equals(gone) || normalised.startsWith(gone + "/"))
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
