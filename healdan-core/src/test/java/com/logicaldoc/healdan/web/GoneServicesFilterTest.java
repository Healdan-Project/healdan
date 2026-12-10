// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.web;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;
import java.util.List;

import org.junit.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.annotation.WebFilter;
import jakarta.servlet.http.Cookie;

/**
 * WebDAV, CMIS and LogicalDOC's web services answer 404 by every spelling, signed in or not, and nothing else is
 * touched (Admin app Stage 2 spec section 9.1, the plan's Review Focus 5). The filter's place before every other
 * filter, which a signed-out request needs to get 404 and not Spring Security's 401, is the image's web.xml's:
 * docker/tools' WarGoneServicesTest checks it.
 */
public class GoneServicesFilterTest {

	/** Each answered 404, as sent: the query after a '?' */
	private static final List<String> GONE = List.of("/webdav", "/webdav/", "/webdav/x/y", "/WebDAV/x",
			"/webdav;x=1", "/service/cmis/atom", "/services", "/services/rest/auth/login", "/services/Auth?wsdl",
			"/app/../webdav/x", "//webdav/x", "/%77ebdav/x", "/SERVICES/rest/auth/login",
			"/service/cmis;jsessionid=1/atom", "/app/%2e%2e/service/cmis/atom", "/./webdav/x", "/webdav/../webdav/x");

	/** Each passed through untouched */
	private static final List<String> KEPT = List.of("/servicesX", "/service/other", "/webdavx", "/api/v1/server",
			"/api/signin/authentik/callback", "/app/", "/admin/", "/signin/", "/download-ticket", "/",
			"/app/webdav", "/api/v1/services", "/service", "/service/cmisx", "/webdav/../app/", "/%2577ebdav/x",
			"/thumbnail", "/convertpdf", "/download", "/data/x.xml", "/frontend/x");

	@Test
	public void testTheServicesAre404SignedOut() throws Exception {
		for (String path : GONE)
			assertGone(path, request(path));
	}

	/** A session, a Basic header and a token change nothing: there's no service left to sign in to */
	@Test
	public void testTheServicesAre404SignedIn() throws Exception {
		for (String path : GONE) {
			MockHttpServletRequest withCookie = request(path);
			withCookie.setCookies(new Cookie("ldoc-sid", "1b0e5c8e-0a6b-4d5e-9a64-0c1d2e3f4a5b"),
					new Cookie("JSESSIONID", "0123456789ABCDEF"));
			assertGone(path, withCookie);

			MockHttpServletRequest withBasic = request(path);
			withBasic.addHeader("Authorization", "Basic "
					+ Base64.getEncoder().encodeToString("admin:admin".getBytes(StandardCharsets.UTF_8)));
			assertGone(path, withBasic);

			MockHttpServletRequest withToken = request(path);
			withToken.addHeader("Authorization", "Bearer hd_" + "a".repeat(43));
			withToken.addHeader("X-API-KEY", "ld_key");
			assertGone(path, withToken);
		}
	}

	@Test
	public void testEverythingElsePasses() throws Exception {
		for (String path : KEPT) {
			MockHttpServletRequest request = request(path);
			MockHttpServletResponse response = new MockHttpServletResponse();
			MockFilterChain chain = new MockFilterChain();

			new GoneServicesFilter().doFilter(request, response, chain);

			assertSame(path, request, chain.getRequest());
			assertEquals(path, 200, response.getStatus());
		}
	}

	/** Whatever method: WebDAV's own included */
	@Test
	public void testEveryMethod() throws Exception {
		for (String method : List.of("GET", "HEAD", "POST", "PUT", "DELETE", "OPTIONS", "PROPFIND", "MKCOL", "LOCK")) {
			MockHttpServletRequest request = request("/webdav/Default/x.docx");
			request.setMethod(method);
			assertGone(method, request);
		}
	}

	/** A forward to one of them is refused too: its path is the target's */
	@Test
	public void testAForwardIsRefused() throws Exception {
		MockHttpServletRequest request = request("/services/rest/document/list");
		request.setDispatcherType(DispatcherType.FORWARD);
		assertGone("forward", request);
	}

	/** The container's own path, decoded and normalised, counts as much as the address sent */
	@Test
	public void testTheServletPathCounts() throws Exception {
		MockHttpServletRequest request = request("/whatever");
		request.setServletPath("/webdav");
		request.setPathInfo("/x");
		assertGone("servlet path", request);
	}

	@Test
	public void testGone() {
		assertTrue(GoneServicesFilter.gone("/webdav"));
		assertTrue(GoneServicesFilter.gone("/services/Auth?wsdl"));
		assertTrue(GoneServicesFilter.gone("/a/b/../../webdav/x"));
		assertTrue(GoneServicesFilter.gone("/../webdav"));
		assertTrue(GoneServicesFilter.gone("/%2E%2E/webdav"));
		assertTrue(GoneServicesFilter.gone("/web%64av/x"));
		assertTrue(GoneServicesFilter.gone("/webdav%2fx"));
		assertTrue(GoneServicesFilter.gone("///services///rest"));
		assertTrue(GoneServicesFilter.gone("/webdav#x"));
		assertFalse(GoneServicesFilter.gone("/webdav%zz"));
		assertFalse(GoneServicesFilter.gone(""));
		assertFalse(GoneServicesFilter.gone(null));
		assertFalse(GoneServicesFilter.gone("/servicesX"));
		assertFalse(GoneServicesFilter.gone("/%"));
	}

	/** Every path, every dispatch a path can reach a servlet by, a filter that can't hold up an async request */
	@Test
	public void testTheAnnotation() {
		WebFilter annotation = GoneServicesFilter.class.getAnnotation(WebFilter.class);
		assertEquals(List.of("/*"), Arrays.asList(annotation.urlPatterns()));
		assertEquals(List.of(DispatcherType.REQUEST, DispatcherType.FORWARD),
				Arrays.asList(annotation.dispatcherTypes()));
		assertTrue(annotation.asyncSupported());
		assertEquals(List.of("/webdav", "/service/cmis", "/services"), GoneServicesFilter.GONE);
	}

	private static MockHttpServletRequest request(String sent) {
		int query = sent.indexOf('?');
		MockHttpServletRequest request = new MockHttpServletRequest("GET",
				query < 0 ? sent : sent.substring(0, query));
		if (query >= 0)
			request.setQueryString(sent.substring(query + 1));
		return request;
	}

	private static void assertGone(String what, MockHttpServletRequest request) throws Exception {
		MockHttpServletResponse response = new MockHttpServletResponse();
		MockFilterChain chain = new MockFilterChain();

		new GoneServicesFilter().doFilter(request, response, chain);

		assertNull(what + " reached the chain", chain.getRequest());
		assertEquals(what, 404, response.getStatus());
		assertNull(what, response.getHeader("WWW-Authenticate"));
		assertEquals(what, 0, response.getContentAsByteArray().length);
		assertFalse(what, response.isCommitted() && response.getErrorMessage() != null);
	}
}
