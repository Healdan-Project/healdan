// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockServletContext;

import com.logicaldoc.core.security.Client;
import com.logicaldoc.core.security.Session;
import com.logicaldoc.core.security.SessionManager;
import com.logicaldoc.core.security.user.Group;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.healdan.AbstractHealdanTestCase;
import com.logicaldoc.healdan.setting.HealdanSettings;
import com.logicaldoc.healdan.support.HealdanFixtures;
import com.logicaldoc.healdan.token.ApiTokens;
import com.logicaldoc.healdan.token.Handovers;

/** The sign-in page's servlet with a real person signed in to a real web session */
public class SignInPageServletSessionTest extends AbstractHealdanTestCase {

	private final HealdanFixtures fixtures = new HealdanFixtures();

	private final SignInPageServlet servlet = new SignInPageServlet();

	private MockHttpSession signIn(User user) throws Exception {
		Session session = SessionManager.get().newSession(user.getUsername(), HealdanFixtures.PASSWORD,
				new Client("web", "127.0.0.1", "localhost"));
		MockHttpSession http = new MockHttpSession(new MockServletContext());
		http.setAttribute(SessionManager.PARAM_SID, session.getSid());
		return http;
	}

	/**
	 * @return an HTTP session holding the CE session a handover code of the user's new device token opened, as the
	 *         helper's web view holds it (the helper's Save page spec, section 7.1a)
	 */
	private MockHttpSession handOver(User user) throws Exception {
		Handovers handovers = Handovers.get();
		Session session = handovers.redeem(handovers.issue(ApiTokens.get().issue(user, "Invented Laptop", null).row()),
				new Client("helper", "127.0.0.1", "localhost")).orElseThrow();
		MockHttpSession http = new MockHttpSession(new MockServletContext());
		http.setAttribute(SessionManager.PARAM_SID, session.getSid());
		return http;
	}

	private MockHttpServletRequest page(MockHttpSession http, String pathInfo) {
		MockHttpServletRequest request = new MockHttpServletRequest(new MockServletContext(), "GET",
				"/signin" + pathInfo);
		request.setServletPath("/signin");
		request.setPathInfo(pathInfo);
		request.setSession(http);
		return request;
	}

	@Test
	public void testSignedInGoesToTheLanding() throws Exception {
		MockHttpSession http = signIn(fixtures.user("clerk"));
		MockHttpServletResponse response = new MockHttpServletResponse();
		servlet.service(page(http, "/"), response);
		assertEquals(302, response.getStatus());
		assertEquals("/app/", response.getRedirectedUrl());
	}

	// A session the helper handed over is no web session here: the page is served as to someone signed out (the
	// helper's Save page spec, section 7.1a)
	@Test
	public void testHandedOverSessionGetsThePage() throws Exception {
		MockHttpSession http = handOver(fixtures.user("clerk"));
		MockHttpServletResponse response = new MockHttpServletResponse();
		servlet.service(page(http, "/"), response);
		assertEquals(200, response.getStatus());
		assertEquals(null, response.getRedirectedUrl());
	}

	@Test
	public void testSignedInKeepsTheReturnPathAndGoesThere() throws Exception {
		MockHttpSession http = signIn(fixtures.user("clerk"));
		http.setAttribute("RequestedUrl", "/app/recent");
		MockHttpServletResponse response = new MockHttpServletResponse();
		servlet.service(page(http, "/"), response);
		assertEquals(302, response.getStatus());
		assertEquals("/app/recent", response.getRedirectedUrl());
		assertEquals("/app/recent", http.getAttribute("RequestedUrl"));
	}

	@Test
	public void testSignedInFilesAreStillServed() throws Exception {
		MockHttpSession http = signIn(fixtures.user("clerk"));
		MockHttpServletResponse response = new MockHttpServletResponse();
		servlet.service(page(http, "/assets/index-AbCdEf12.js"), response);
		assertTrue(response.getStatus() == 200);
	}

	@Test
	public void testSignedInResetLinkIsServedNotRedirected() throws Exception {
		MockHttpSession http = signIn(fixtures.user("clerk"));
		MockHttpServletResponse response = new MockHttpServletResponse();
		servlet.service(page(http, "/new-password"), response);
		assertEquals(200, response.getStatus());
		assertEquals(null, response.getRedirectedUrl());
	}

	// Start In went with the Classic Interface (its removal spec section 5.3): a value an install still has is unread,
	// so a signed-in visitor goes to the app, an administrator too
	@Test
	public void testAStoredStartInIsIgnored() throws Exception {
		HealdanSettings.get().set("ui.start", "classic");
		MockHttpServletResponse clerk = new MockHttpServletResponse();
		servlet.service(page(signIn(fixtures.user("clerk")), "/"), clerk);
		assertEquals("/app/", clerk.getRedirectedUrl());

		MockHttpServletResponse boss = new MockHttpServletResponse();
		servlet.service(page(signIn(fixtures.user("boss", Group.GROUP_ADMIN)), "/"), boss);
		assertEquals("/app/", boss.getRedirectedUrl());
	}
}
