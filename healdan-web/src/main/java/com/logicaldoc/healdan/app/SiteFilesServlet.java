// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.app;

import java.io.IOException;
import java.io.InputStream;
import java.io.UncheckedIOException;
import java.util.Map;

import jakarta.servlet.ServletException;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Serves the site's own files at the root, the favicon and <code>robots.txt</code>, which the Classic Interface's folder
 * served until it left the WAR (the Classic Interface's removal spec section 5.1). Both come from this jar
 * (<code>com/logicaldoc/healdan/app/site/</code>), are kept a day, and answer <code>GET</code> and <code>HEAD</code>
 * only: any other method is a <code>no-store</code> <code>405</code> with no body, set directly, never through
 * <code>sendError</code>. The favicon's type carries no charset, which CE's <code>CharsetFilter</code> would otherwise
 * add to it.
 */
@WebServlet({ "/favicon.ico", "/robots.txt" })
public class SiteFilesServlet extends HttpServlet {

	private static final long serialVersionUID = 1L;

	/** Each file by its address, with its content type */
	private static final Map<String, SiteFile> FILES = Map.of(
			"/favicon.ico", new SiteFile("favicon.ico", "image/x-icon", null),
			"/robots.txt", new SiteFile("robots.txt", "text/plain", "UTF-8"));

	@Override
	protected void service(HttpServletRequest request, HttpServletResponse response)
			throws ServletException, IOException {
		boolean head = "HEAD".equals(request.getMethod());
		if (!head && !"GET".equals(request.getMethod())) {
			response.setHeader("Allow", "GET, HEAD");
			response.setHeader("Cache-Control", "no-store");
			response.setStatus(HttpServletResponse.SC_METHOD_NOT_ALLOWED);
			return;
		}
		SiteFile file = FILES.get(request.getServletPath());
		if (file == null) {
			response.setHeader("Cache-Control", "no-store");
			response.setStatus(HttpServletResponse.SC_NOT_FOUND);
			return;
		}
		byte[] content = file.content();
		response.setStatus(HttpServletResponse.SC_OK);
		// Set before the type, so a binary file's type carries none
		response.setCharacterEncoding(file.charset());
		response.setContentType(file.type());
		response.setHeader("Cache-Control", "max-age=86400");
		response.setContentLength(content.length);
		if (!head)
			response.getOutputStream().write(content);
	}

	/**
	 * @param name the file's name in this jar's <code>site/</code> folder
	 * @param type its content type, with no charset
	 * @param charset its text's charset, or null for a binary file
	 */
	private record SiteFile(String name, String type, String charset) {

		/** @return the file's bytes, read from the jar */
		byte[] content() {
			try (InputStream in = SiteFilesServlet.class.getResourceAsStream("site/" + name)) {
				if (in == null)
					throw new IllegalStateException("The jar has no site/" + name);
				return in.readAllBytes();
			} catch (IOException e) {
				throw new UncheckedIOException(e);
			}
		}
	}
}
