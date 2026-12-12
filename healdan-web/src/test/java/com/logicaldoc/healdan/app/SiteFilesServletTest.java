// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.app;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;

import org.junit.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import jakarta.servlet.annotation.WebServlet;

/**
 * The favicon and robots.txt, which the Classic Interface's folder served until it left the WAR (the Classic
 * Interface's removal spec section 5.1)
 */
public class SiteFilesServletTest {

	private static final Path SITE = Path.of("src/main/resources/com/logicaldoc/healdan/app/site");

	private final SiteFilesServlet servlet = new SiteFilesServlet();

	private MockHttpServletResponse call(String method, String path) throws Exception {
		MockHttpServletRequest request = new MockHttpServletRequest(method, path);
		request.setServletPath(path);
		MockHttpServletResponse response = new MockHttpServletResponse();
		servlet.service(request, response);
		return response;
	}

	@Test
	public void testTheFavicon() throws Exception {
		MockHttpServletResponse response = call("GET", "/favicon.ico");
		assertEquals(200, response.getStatus());
		assertEquals("image/x-icon", response.getContentType());
		assertEquals("image/x-icon", response.getHeader("Content-Type"));
		assertEquals("max-age=86400", response.getHeader("Cache-Control"));
		byte[] icon = Files.readAllBytes(SITE.resolve("favicon.ico"));
		assertArrayEquals(icon, response.getContentAsByteArray());
		assertEquals(icon.length, response.getContentLength());
		// An icon file: reserved 0, type 1
		assertArrayEquals(new byte[] { 0, 0, 1, 0 }, Arrays.copyOf(icon, 4));
	}

	/** CE's CharsetFilter sets UTF-8 on every answer before the servlet runs: the icon's type still carries none */
	@Test
	public void testTheFaviconHasNoCharsetAfterCharsetFilter() throws Exception {
		MockHttpServletRequest request = new MockHttpServletRequest("GET", "/favicon.ico");
		request.setServletPath("/favicon.ico");
		MockHttpServletResponse response = new MockHttpServletResponse();
		response.setCharacterEncoding("UTF-8");
		servlet.service(request, response);
		assertEquals("image/x-icon", response.getHeader("Content-Type"));
	}

	@Test
	public void testRobots() throws Exception {
		MockHttpServletResponse response = call("GET", "/robots.txt");
		assertEquals(200, response.getStatus());
		assertTrue(response.getContentType(), response.getContentType().startsWith("text/plain"));
		assertEquals("UTF-8", response.getCharacterEncoding());
		assertEquals("text/plain;charset=UTF-8", response.getHeader("Content-Type"));
		assertEquals("max-age=86400", response.getHeader("Cache-Control"));
		assertEquals("User-agent: *\nDisallow: /\n", response.getContentAsString(StandardCharsets.UTF_8));
		assertArrayEquals(Files.readAllBytes(SITE.resolve("robots.txt")), response.getContentAsByteArray());
	}

	@Test
	public void testHeadSendsNoBody() throws Exception {
		for (String path : List.of("/favicon.ico", "/robots.txt")) {
			MockHttpServletResponse response = call("HEAD", path);
			assertEquals(path, 200, response.getStatus());
			assertEquals(path, "max-age=86400", response.getHeader("Cache-Control"));
			assertEquals(path, Files.size(SITE.resolve(path.substring(1))), response.getContentLength());
			assertEquals(path, 0, response.getContentAsByteArray().length);
		}
	}

	@Test
	public void testOtherMethodsAre405() throws Exception {
		for (String method : List.of("POST", "PUT", "DELETE", "OPTIONS", "PATCH", "TRACE"))
			for (String path : List.of("/favicon.ico", "/robots.txt")) {
				MockHttpServletResponse response = call(method, path);
				assertEquals(method + " " + path, 405, response.getStatus());
				assertEquals(method + " " + path, "GET, HEAD", response.getHeader("Allow"));
				assertEquals(method + " " + path, "no-store", response.getHeader("Cache-Control"));
				assertEquals(method + " " + path, 0, response.getContentAsByteArray().length);
				assertEquals(method + " " + path, null, response.getErrorMessage());
			}
	}

	/** Anything else, which its mapping never sends, is 404 */
	@Test
	public void testAnythingElseIs404() throws Exception {
		MockHttpServletResponse response = call("GET", "/other.txt");
		assertEquals(404, response.getStatus());
		assertEquals("no-store", response.getHeader("Cache-Control"));
		assertEquals(0, response.getContentAsByteArray().length);
	}

	@Test
	public void testTheMapping() {
		assertEquals(List.of("/favicon.ico", "/robots.txt"),
				List.of(SiteFilesServlet.class.getAnnotation(WebServlet.class).value()));
	}
}
