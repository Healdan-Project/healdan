// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

/** The sign-in page's servlet (sign-in page spec 7.2), with no one signed in and no database */
public class SignInPageServletTest {

	private final SignInPageServlet servlet = new SignInPageServlet() {
		private static final long serialVersionUID = 1L;

		@Override
		boolean signedIn(jakarta.servlet.http.HttpServletRequest request) {
			return false;
		}
	};

	private MockHttpServletResponse call(MockHttpServletRequest request) throws Exception {
		MockHttpServletResponse response = new MockHttpServletResponse();
		servlet.service(request, response);
		return response;
	}

	private MockHttpServletRequest request(String pathInfo) {
		MockHttpServletRequest request = new MockHttpServletRequest("GET", "/signin" + (pathInfo == null ? "" : pathInfo));
		request.setServletPath("/signin");
		request.setPathInfo(pathInfo);
		return request;
	}

	@Test
	public void testAnyPathIsTheIndexAndNoStore() throws Exception {
		for (String path : new String[] { "/", "/forgot", "/new-password" }) {
			MockHttpServletResponse response = call(request(path));
			assertEquals(path, 200, response.getStatus());
			assertTrue(path, response.getContentAsString().contains("signin page fixture"));
			assertTrue(path, response.getContentType().startsWith("text/html"));
			assertEquals(path, "no-store", response.getHeader("Cache-Control"));
		}
	}

	@Test
	public void testPolicy() throws Exception {
		String policy = call(request("/")).getHeader("Content-Security-Policy");
		assertEquals(SignInPageServlet.POLICY, policy);
		assertTrue(policy.contains("worker-src 'none'"));
		assertTrue(policy.contains("frame-src 'none'"));
		assertTrue(policy.contains("frame-ancestors 'none'"));
		assertEquals("nosniff", call(request("/")).getHeader("X-Content-Type-Options"));
	}

	@Test
	public void testHashedAssetIsImmutable() throws Exception {
		MockHttpServletResponse response = call(request("/assets/index-AbCdEf12.js"));
		assertEquals(200, response.getStatus());
		assertEquals("private, max-age=31536000, immutable", response.getHeader("Cache-Control"));
		assertTrue(response.getContentAsString().contains("signin fixture"));
	}

	@Test
	public void testKeepsTheReturnPath() throws Exception {
		MockHttpServletRequest request = request("/");
		request.getSession().setAttribute("RequestedUrl", "/app/recent");
		assertEquals(200, call(request).getStatus());
		assertEquals("/app/recent", request.getSession().getAttribute("RequestedUrl"));
	}

	@Test
	public void testNoSlashRedirects() throws Exception {
		MockHttpServletResponse response = call(request(null));
		assertEquals(302, response.getStatus());
		assertEquals("/signin/", response.getRedirectedUrl());

		// What the page says comes along
		MockHttpServletRequest refused = request(null);
		refused.setQueryString("signin=no-group");
		assertEquals("/signin/?signin=no-group", call(refused).getRedirectedUrl());
	}

	@Test
	public void testASessionThatCantBeCheckedServesThePage() throws Exception {
		SignInPageServlet failing = new SignInPageServlet() {
			private static final long serialVersionUID = 1L;

			@Override
			boolean signedIn(jakarta.servlet.http.HttpServletRequest request) {
				throw new IllegalStateException("Can't read the user of a web session");
			}
		};
		MockHttpServletResponse response = new MockHttpServletResponse();
		failing.service(request("/"), response);
		assertEquals(200, response.getStatus());
		assertTrue(response.getContentAsString().contains("signin page fixture"));
	}

	@Test
	public void testNotBuiltIs503() throws Exception {
		SignInPageServlet unbuilt = new SignInPageServlet() {
			private static final long serialVersionUID = 1L;

			@Override
			String root() {
				return "healdan/app/nowhere/";
			}

			@Override
			boolean signedIn(jakarta.servlet.http.HttpServletRequest request) {
				return false;
			}
		};
		MockHttpServletResponse response = new MockHttpServletResponse();
		unbuilt.service(request("/"), response);
		assertEquals(503, response.getStatus());
		assertEquals("The sign-in page wasn't built into this server.", response.getContentAsString());
	}
}
