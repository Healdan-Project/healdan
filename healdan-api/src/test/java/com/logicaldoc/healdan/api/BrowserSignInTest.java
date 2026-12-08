// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import org.junit.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;

import com.logicaldoc.core.security.Session;
import com.logicaldoc.core.security.SessionManager;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.healdan.setting.HealdanSettings;
import com.logicaldoc.healdan.web.PublicAddress.Address;
import com.logicaldoc.util.spring.Context;

import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpSession;

/**
 * What the sign-in page's routes and M4's callback share (sign-in page spec
 * sections 7.3 and 8.2): where a sign-in lands, handing the browser its
 * session, and refusing a request that can't use the web session.
 */
public class BrowserSignInTest extends ApiTestCase {

	private static final String SERVER_URL = "server.url";

	private MockHttpServletRequest request(String requested) {
		MockHttpServletRequest request = new MockHttpServletRequest();
		request.setSession(new MockHttpSession());
		if (requested != null)
			request.getSession().setAttribute("RequestedUrl", requested);
		return request;
	}

	@Test
	public void testLandingPathFollowsAWaitingReturnPath() {
		assertEquals("/app/doc/12.1?tab=versions",
				BrowserSignIn.landingPath(request("/app/doc/12.1?tab=versions"), null));
		assertEquals("/display/docId/5", BrowserSignIn.landingPath(request("/display/docId/5"), null));
		assertEquals("/frontend.jsp?docId=5", BrowserSignIn.landingPath(request("/frontend.jsp?docId=5"), null));
		// The apps' own addresses may hold what login.jsp's checks looked for, and a query URI can't read is left off
		assertEquals("/app/search?q=a/info+b/sc/", BrowserSignIn.landingPath(request("/app/search?q=a/info+b/sc/"), null));
		assertEquals("/admin/audit?q=/ace/", BrowserSignIn.landingPath(request("/admin/audit?q=/ace/"), null));
		assertEquals("/app/search", BrowserSignIn.landingPath(request("/app/search?q=100%zz"), null));

		// What login.jsp ignores, and anything not on this server, goes to the start page
		for (String requested : new String[] { "/frontend.jsp/sc/skin.css", "/app/frontend", "/ace/edit", "/info",
				"//evil.example/x", "https://evil.example/", "/\\evil.example", "/frontend.jsp\r\nSet-Cookie: x=y",
				"javascript:alert(1)", "frontend.jsp", "", " /frontend.jsp" })
			assertEquals(requested, "/app/", BrowserSignIn.landingPath(request(requested), null));
	}

	@Test
	public void testLandingPathIsAPathEvenWithAPublicAddress() {
		String saved = Context.get().getConfig().getProperty(SERVER_URL);
		try {
			Context.get().getConfig().setProperty(SERVER_URL, "https://healdan.example");
			MockHttpServletRequest own = request("https://healdan.example/app/recent");
			own.setScheme("https");
			own.setServerName("10.0.0.5");
			own.setServerPort(443);
			assertEquals("/app/recent", BrowserSignIn.landingPath(own, null));

			// The request's own origin counts too
			MockHttpServletRequest same = request("https://10.0.0.5/app/recent");
			same.setScheme("https");
			same.setServerName("10.0.0.5");
			same.setServerPort(443);
			assertEquals("/app/recent", BrowserSignIn.landingPath(same, null));

			// Another host's address doesn't
			MockHttpServletRequest other = request("https://evil.example/app/recent");
			other.setScheme("https");
			other.setServerName("10.0.0.5");
			other.setServerPort(443);
			assertEquals("/app/", BrowserSignIn.landingPath(other, null));
		} finally {
			if (saved == null)
				Context.get().getConfig().remove(SERVER_URL);
			else
				Context.get().getConfig().setProperty(SERVER_URL, saved);
		}
	}

	@Test
	public void testLandingPathFallsBackToStartIn() {
		assertEquals("/app/", BrowserSignIn.landingPath(request(null), null));
		assertEquals("/app/", BrowserSignIn.landingPath(new MockHttpServletRequest(), null));
		HealdanSettings.get().set(HealdanSettings.UI_START, "classic");
		assertEquals("/frontend.jsp", BrowserSignIn.landingPath(request(null), null));
		MockHttpServletRequest inContext = request(null);
		inContext.setContextPath("/dms");
		assertEquals("/dms/frontend.jsp", BrowserSignIn.landingPath(inContext, null));
	}

	// The Classic Interface is for administrators only (user app gaps spec 10.4)
	@Test
	public void testStartInClassicLandsANonAdminInTheApp() throws Exception {
		User clerk = fx.user("clerk");
		User boss = fx.user("boss", "admin");
		HealdanSettings.get().set(HealdanSettings.UI_START, "classic");
		assertEquals("/app/", BrowserSignIn.landingPath(request(null), clerk));
		assertEquals("/frontend.jsp", BrowserSignIn.landingPath(request(null), boss));
		Address address = new Address("https://healdan.example", "https://healdan.example");
		assertEquals("https://healdan.example/app/", BrowserSignIn.landingAddress(request(null), address, clerk));
		assertEquals("https://healdan.example/frontend.jsp", BrowserSignIn.landingAddress(request(null), address, boss));
		// A page that waits is followed as before: the gate answers a Classic address itself
		assertEquals("/app/doc/12.1", BrowserSignIn.landingPath(request("/app/doc/12.1"), clerk));

		HealdanSettings.get().set(HealdanSettings.UI_START, "app");
		assertEquals("/app/", BrowserSignIn.landingPath(request(null), boss));
	}

	@Test
	public void testAnHttpSessionEndedMeanwhileLandsOnTheStartPage() {
		// Signed out on another tab between the request's look at its session and the read of the page it waits with
		MockHttpSession ended = new MockHttpSession();
		ended.setAttribute("RequestedUrl", "/app/doc/12.1");
		MockHttpServletRequest request = new MockHttpServletRequest() {
			@Override
			public HttpSession getSession(boolean create) {
				return ended;
			}
		};
		ended.invalidate();

		assertEquals("/app/", BrowserSignIn.landingPath(request, null));
		assertEquals("https://healdan.example/app/",
				BrowserSignIn.landingAddress(request, new Address("https://healdan.example", "https://healdan.example"), null));
	}

	@Test
	public void testHandOverGivesANewHttpSessionIdAndClosesAnEarlierSession() throws Exception {
		User jane = fx.user("jane");
		MockHttpSession http = signInWeb(jane);
		String first = sid(http);
		assertTrue(SessionManager.get().isOpen(first));
		String httpId = http.getId();

		Session second = SessionManager.get().newSession("jane", com.logicaldoc.healdan.support.HealdanFixtures.PASSWORD,
				new com.logicaldoc.core.security.Client("web", "127.0.0.1", "localhost"));
		MockHttpServletRequest request = new MockHttpServletRequest();
		request.setSession(http);
		MockHttpServletResponse response = new MockHttpServletResponse();
		BrowserSignIn.handOver(second, request, response);

		assertNotEquals(httpId, request.getSession().getId());
		assertEquals(second.getSid(), request.getSession().getAttribute(SessionManager.PARAM_SID));
		Cookie cookie = response.getCookie(SessionManager.COOKIE_SID);
		assertNotNull(cookie);
		assertEquals(second.getSid(), cookie.getValue());
		assertTrue(cookie.isHttpOnly());
		assertEquals("/", cookie.getPath());
		assertFalse(SessionManager.get().isOpen(first));
		assertTrue(SessionManager.get().isOpen(second.getSid()));

		// The same session again closes nothing
		BrowserSignIn.handOver(second, request, new MockHttpServletResponse());
		assertTrue(SessionManager.get().isOpen(second.getSid()));
	}

	// The landing is worked out before the browser is given the session, so a failure there leaves no session open
	@Test
	public void testSignInClosesTheSessionWhenTheLandingFails() throws Exception {
		fx.user("jane");
		Session session = SessionManager.get().newSession("jane", com.logicaldoc.healdan.support.HealdanFixtures.PASSWORD,
				new com.logicaldoc.core.security.Client("web", "127.0.0.1", "localhost"));
		MockHttpServletRequest broken = new MockHttpServletRequest() {
			@Override
			public HttpSession getSession(boolean create) {
				throw new IllegalStateException("The landing can't be read");
			}
		};
		MockHttpServletResponse response = new MockHttpServletResponse();
		try {
			BrowserSignIn.signIn(session, broken, response);
			fail("The landing failed");
		} catch (IllegalStateException expected) {
			// As thrown
		}
		assertFalse(SessionManager.get().isOpen(session.getSid()));
		assertNull(response.getCookie(SessionManager.COOKIE_SID));

		// Otherwise the landing, with the session handed over
		Session next = SessionManager.get().newSession("jane", com.logicaldoc.healdan.support.HealdanFixtures.PASSWORD,
				new com.logicaldoc.core.security.Client("web", "127.0.0.1", "localhost"));
		MockHttpServletRequest request = request("/app/doc/12.1");
		MockHttpServletResponse handed = new MockHttpServletResponse();
		assertEquals("/app/doc/12.1", BrowserSignIn.signIn(next, request, handed));
		assertEquals(next.getSid(), handed.getCookie(SessionManager.COOKIE_SID).getValue());
		assertTrue(SessionManager.get().isOpen(next.getSid()));
	}

	@Test
	public void testCheckPageRequestRefusesTokensAndOtherSites() {
		MockHttpServletRequest bearer = same("POST");
		bearer.addHeader("Authorization", "Bearer abc");
		assertProblem("web-session-only", bearer);

		MockHttpServletRequest cross = same("GET");
		cross.removeHeader("Sec-Fetch-Site");
		cross.addHeader("Sec-Fetch-Site", "cross-site");
		assertProblem(WebSessionRoute.REFUSED, cross);

		MockHttpServletRequest noClient = same("POST");
		noClient.removeHeader("X-Healdan-Client");
		assertProblem(WebSessionRoute.REFUSED, noClient);

		BrowserSignIn.checkPageRequest(same("POST"));
		BrowserSignIn.checkPageRequest(same("GET"));
	}

	private static MockHttpServletRequest same(String method) {
		MockHttpServletRequest request = new MockHttpServletRequest(method, "/api/v1/session/password");
		request.addHeader("Sec-Fetch-Site", "same-origin");
		request.addHeader("X-Healdan-Client", "web");
		return request;
	}

	private static void assertProblem(String code, MockHttpServletRequest request) {
		try {
			BrowserSignIn.checkPageRequest(request);
			fail("Expected " + code);
		} catch (ApiProblem e) {
			assertEquals(403, e.status());
			assertEquals(code, e.code());
		}
	}
}
