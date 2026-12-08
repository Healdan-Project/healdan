// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockServletContext;

import jakarta.servlet.http.HttpServletRequest;

import com.logicaldoc.core.security.Client;
import com.logicaldoc.core.security.Session;
import com.logicaldoc.core.security.SessionManager;
import com.logicaldoc.core.security.user.Group;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.healdan.AbstractHealdanTestCase;
import com.logicaldoc.healdan.setting.HealdanSettings;
import com.logicaldoc.healdan.support.HealdanFixtures;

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

	// The Classic Interface is for administrators only (user app gaps spec 10.4): Start In is theirs alone
	@Test
	public void testStartInClassicIsForAdministratorsOnly() throws Exception {
		HealdanSettings.get().set(HealdanSettings.UI_START, "classic");
		MockHttpServletResponse clerk = new MockHttpServletResponse();
		servlet.service(page(signIn(fixtures.user("clerk")), "/"), clerk);
		assertEquals("/app/", clerk.getRedirectedUrl());

		MockHttpServletResponse boss = new MockHttpServletResponse();
		servlet.service(page(signIn(fixtures.user("boss", Group.GROUP_ADMIN)), "/"), boss);
		assertEquals("/frontend.jsp", boss.getRedirectedUrl());
	}

	// A start page that can't be worked out for the person is the setting's, which ClassicGateFilter judges
	@Test
	public void testALandingThatFailsFallsBackToTheSetting() throws Exception {
		HealdanSettings.get().set(HealdanSettings.UI_START, "classic");
		List<User> asked = new ArrayList<>();
		SignInPageServlet failing = new SignInPageServlet() {
			private static final long serialVersionUID = 1L;

			@Override
			String landing(HttpServletRequest request, User user) {
				asked.add(user);
				if (user != null)
					throw new IllegalStateException("Can't tell whether a person is an administrator");
				return super.landing(request, null);
			}
		};
		User clerk = fixtures.user("clerk");
		MockHttpServletResponse response = new MockHttpServletResponse();
		failing.service(page(signIn(clerk), "/"), response);
		assertEquals(302, response.getStatus());
		assertEquals("/frontend.jsp", response.getRedirectedUrl());
		assertEquals(2, asked.size());
		assertEquals(clerk.getId(), asked.get(0).getId());
		assertEquals(null, asked.get(1));
	}

	// So does one whose person can't be read
	@Test
	public void testAPersonThatCantBeReadFallsBackToTheSetting() throws Exception {
		HealdanSettings.get().set(HealdanSettings.UI_START, "classic");
		SignInPageServlet signedIn = new SignInPageServlet() {
			private static final long serialVersionUID = 1L;

			@Override
			boolean signedIn(HttpServletRequest request) {
				return true;
			}
		};
		MockHttpSession unreadable = new MockHttpSession(new MockServletContext()) {
			@Override
			public Object getAttribute(String name) {
				if (SessionManager.PARAM_SID.equals(name))
					throw new UnsupportedOperationException("The session can't be read");
				return super.getAttribute(name);
			}
		};
		MockHttpServletResponse response = new MockHttpServletResponse();
		signedIn.service(page(unreadable, "/"), response);
		assertEquals(302, response.getStatus());
		assertEquals("/frontend.jsp", response.getRedirectedUrl());
	}
}
