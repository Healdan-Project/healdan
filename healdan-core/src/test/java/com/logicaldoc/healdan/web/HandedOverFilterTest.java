// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.web;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

import org.junit.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockServletContext;

import com.logicaldoc.core.security.Client;
import com.logicaldoc.core.security.Session;
import com.logicaldoc.core.security.SessionManager;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.healdan.AbstractHealdanTestCase;
import com.logicaldoc.healdan.support.HealdanFixtures;
import com.logicaldoc.healdan.token.ApiTokens;
import com.logicaldoc.healdan.token.Handovers;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.annotation.WebFilter;
import jakarta.servlet.http.Cookie;

/**
 * A session a handover code opened may do only what its device token may (the helper's Save page spec, section
 * 7.1a), and a token can't reach CE's {@code /download}, so the session is refused there however CE would find it;
 * any other session, and none, pass to CE.
 */
public class HandedOverFilterTest extends AbstractHealdanTestCase {

	private final HealdanFixtures fx = new HealdanFixtures();

	private final HandedOverFilter filter = new HandedOverFilter();

	private final MockServletContext servletContext = new MockServletContext();

	/** @return the CE session a handover code of the user's new device token opened */
	private static Session handOver(User user) throws Exception {
		Handovers handovers = Handovers.get();
		return handovers.redeem(handovers.issue(ApiTokens.get().issue(user, "Invented Laptop", null).row()),
				new Client("helper", "127.0.0.1", "localhost")).orElseThrow();
	}

	/** @return the user's new CE web session, as signing in leaves it */
	private static Session signIn(User user) throws Exception {
		return SessionManager.get().newSession(user.getUsername(), HealdanFixtures.PASSWORD,
				new Client("web", "127.0.0.1", "localhost"));
	}

	/** @return a request for a document at {@code /download} in an HTTP session holding the CE session, if any */
	private MockHttpServletRequest download(Session session) {
		MockHttpServletRequest request = new MockHttpServletRequest(servletContext, "GET", "/download");
		request.setServletPath("/download");
		request.setQueryString("docId=1");
		request.addParameter("docId", "1");
		if (session != null) {
			MockHttpSession http = new MockHttpSession(servletContext);
			http.setAttribute(SessionManager.PARAM_SID, session.getSid());
			request.setSession(http);
		}
		return request;
	}

	/** @return the filter's answer, after asserting whether it passed the request to CE */
	private MockHttpServletResponse filter(MockHttpServletRequest request, boolean passes) throws Exception {
		MockHttpServletResponse response = new MockHttpServletResponse();
		MockFilterChain chain = new MockFilterChain();
		filter.doFilter(request, response, chain);
		if (passes)
			assertSame(request, chain.getRequest());
		else
			assertNull(chain.getRequest());
		return response;
	}

	private static void assertRefused(MockHttpServletResponse response) throws Exception {
		assertEquals(401, response.getStatus());
		assertNull("sent with sendError", response.getErrorMessage());
		assertEquals("no-store", response.getHeader("Cache-Control"));
		assertEquals(0, response.getContentAsByteArray().length);
	}

	@Test
	public void testHandedOverSessionIsRefused() throws Exception {
		Session handedOver = handOver(fx.user("clerk"));

		assertRefused(filter(download(handedOver), false));

		// By the cookie alone, as CE's servlet would find it too
		MockHttpServletRequest byCookie = download(null);
		byCookie.setCookies(new Cookie(SessionManager.COOKIE_SID, handedOver.getSid()));
		assertRefused(filter(byCookie, false));
	}

	@Test
	public void testOtherRequestsPass() throws Exception {
		filter(download(signIn(fx.user("clerk"))), true);
		filter(download(null), true);

		// A handed-over session that's closed is no session to CE either, which refuses it itself
		Session closed = handOver(fx.user("other"));
		SessionManager.get().kill(closed.getSid());
		filter(download(closed), true);
	}

	@Test
	public void testCoversTheDownloadServlet() {
		WebFilter annotation = HandedOverFilter.class.getAnnotation(WebFilter.class);
		assertArrayEquals(new String[] { "/download", "/download/*" }, annotation.urlPatterns());
		assertArrayEquals(new DispatcherType[] { DispatcherType.REQUEST, DispatcherType.FORWARD },
				annotation.dispatcherTypes());
	}
}
