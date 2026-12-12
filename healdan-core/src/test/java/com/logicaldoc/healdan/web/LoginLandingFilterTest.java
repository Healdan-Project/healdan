// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.web;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import java.util.Set;

import org.junit.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockServletContext;

import com.logicaldoc.healdan.AbstractHealdanTestCase;
import com.logicaldoc.healdan.setting.HealdanSettings;

import jakarta.servlet.annotation.WebFilter;

public class LoginLandingFilterTest extends AbstractHealdanTestCase {

	private final LoginLandingFilter filter = new LoginLandingFilter();

	private MockHttpServletRequest run(MockHttpSession session, String parameter) throws Exception {
		return run(session, parameter, "1");
	}

	private MockHttpServletRequest run(MockHttpSession session, String parameter, String value) throws Exception {
		MockHttpServletRequest request = new MockHttpServletRequest("GET", "/login.jsp");
		request.setContextPath("");
		if (session != null)
			request.setSession(session);
		if (parameter != null)
			request.setParameter(parameter, value);
		MockFilterChain chain = new MockFilterChain();
		MockHttpServletResponse response = new MockHttpServletResponse();
		filter.doFilter(request, response, chain);
		assertNull("the chain is never called", chain.getRequest());
		assertEquals(302, response.getStatus());
		assertEquals("/signin/", response.getRedirectedUrl());
		return request;
	}

	@Test
	public void testPassesOnAProviderRefusal() throws Exception {
		for (String code : new String[] { "no-group", "a.b_c-1", "x".repeat(64) }) {
			MockHttpServletRequest request = new MockHttpServletRequest("GET", "/login.jsp");
			request.setContextPath("");
			request.setParameter("signin", code);
			MockFilterChain chain = new MockFilterChain();
			MockHttpServletResponse response = new MockHttpServletResponse();
			filter.doFilter(request, response, chain);
			assertEquals(302, response.getStatus());
			assertEquals("/signin/?signin=" + code, response.getRedirectedUrl());
			assertNull(chain.getRequest());
		}
		for (String code : new String[] { "<script>", "", "x".repeat(65), "a b", "a&b=c" }) {
			MockHttpServletRequest request = new MockHttpServletRequest("GET", "/login.jsp");
			request.setContextPath("");
			request.setParameter("signin", code);
			MockHttpServletResponse response = new MockHttpServletResponse();
			filter.doFilter(request, response, new MockFilterChain());
			assertEquals(code, "/signin/", response.getRedirectedUrl());
		}
	}

	@Test
	public void testRedirectsUnderTheContextPath() throws Exception {
		MockServletContext context = new MockServletContext();
		context.setContextPath("/healdan");
		MockHttpServletRequest request = new MockHttpServletRequest(context, "GET", "/login.jsp");
		request.setContextPath("/heal%64an");
		MockHttpServletResponse response = new MockHttpServletResponse();
		filter.doFilter(request, response, new MockFilterChain());
		assertEquals("/healdan/signin/", response.getRedirectedUrl());
	}

	@Test
	public void testSetsLanding() throws Exception {
		assertEquals("/app/", run(null, null).getSession().getAttribute(ReturnPath.ATTRIBUTE));

		// Start In went with the Classic Interface: a value an install still has is unread
		HealdanSettings.get().set("ui.start", "classic");
		assertEquals("/app/", run(new MockHttpSession(), null).getSession().getAttribute(ReturnPath.ATTRIBUTE));
	}

	@Test
	public void testKeepsReturnPath() throws Exception {
		MockHttpSession session = new MockHttpSession();
		session.setAttribute(ReturnPath.ATTRIBUTE, "/app/doc/1");
		run(session, null);
		assertEquals("/app/doc/1", session.getAttribute(ReturnPath.ATTRIBUTE));
	}

	// Nothing clears an earlier landing after its sign-in, so it's set again: the next sign-in lands in the app, even
	// after one an old Start In sent to the Classic Interface
	@Test
	public void testReplacesAnEarlierLanding() throws Exception {
		MockHttpSession session = new MockHttpSession();
		session.setAttribute(ReturnPath.ATTRIBUTE, "/frontend.jsp");
		run(session, null);
		assertEquals("/app/", session.getAttribute(ReturnPath.ATTRIBUTE));

		HealdanSettings.get().set("ui.start", "classic");
		session.setAttribute(ReturnPath.ATTRIBUTE, "/elsewhere");
		run(session, null);
		assertEquals("/app/", session.getAttribute(ReturnPath.ATTRIBUTE));
	}

	@Test
	public void testSwitchSetsNothing() throws Exception {
		MockHttpSession session = new MockHttpSession();
		run(session, "switch");
		assertNull(session.getAttribute(ReturnPath.ATTRIBUTE));

		MockHttpServletRequest request = run(null, "switch");
		assertNull(request.getSession(false));
	}

	@Test
	public void testNoSessionMadeWhenThereIsOne() throws Exception {
		MockHttpSession session = new MockHttpSession();
		session.setAttribute(ReturnPath.ATTRIBUTE, "/app/");
		MockHttpServletRequest request = run(session, null);
		assertEquals(session, request.getSession(false));
	}

	// A signed-out old link, sent here with its id, comes back to the link in CE's path form, over anything waiting
	// (issue #345)
	@Test
	public void testComesBackToAnOldLink() throws Exception {
		MockHttpSession session = new MockHttpSession();
		session.setAttribute(ReturnPath.ATTRIBUTE, "/app/doc/1");
		run(session, "docId", "5");
		assertEquals("/display/docId/5", session.getAttribute(ReturnPath.ATTRIBUTE));

		assertEquals("/display/folderId/7",
				run(null, "folderId", "7").getSession().getAttribute(ReturnPath.ATTRIBUTE));

		// It waits for a later sign-in page without the id, as a return path into the app does
		run(session, null);
		assertEquals("/display/docId/5", session.getAttribute(ReturnPath.ATTRIBUTE));

		// An id that isn't one is no old link
		MockHttpSession other = new MockHttpSession();
		run(other, "docId", "5'+alert(1)+'");
		assertEquals("/app/", other.getAttribute(ReturnPath.ATTRIBUTE));

		// CE's anonymous sign-in is left to CE
		MockServletContext plain = new MockServletContext();
		MockHttpServletRequest anonymous = new MockHttpServletRequest(plain, "GET", "/login.jsp");
		anonymous.setContextPath("");
		anonymous.setParameter("anonymous", "login");
		anonymous.setParameter("docId", "5");
		filter.doFilter(anonymous, new MockHttpServletResponse(), new MockFilterChain());
		assertEquals("/app/", anonymous.getSession().getAttribute(ReturnPath.ATTRIBUTE));

		// With ?switch, which only the retired GWT page's other layout sent, the HTTP session is left as it is
		MockHttpServletRequest request = new MockHttpServletRequest("GET", "/login.jsp");
		request.setContextPath("");
		request.setParameter("switch", "1");
		request.setParameter("docId", "5");
		filter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());
		assertNull(request.getSession(false));

		// Under the deployed context path
		MockServletContext context = new MockServletContext();
		context.setContextPath("/healdan");
		MockHttpServletRequest nested = new MockHttpServletRequest(context, "GET", "/login.jsp");
		nested.setContextPath("/healdan;'x'");
		nested.setParameter("docId", "5");
		filter.doFilter(nested, new MockHttpServletResponse(), new MockFilterChain());
		assertEquals("/healdan/display/docId/5", nested.getSession().getAttribute(ReturnPath.ATTRIBUTE));
	}

	// The context root and index.jsp, whose page no longer ships, are answered as login.jsp is, query and all
	@Test
	public void testTheRootAndIndexEndWhereLoginDoes() throws Exception {
		for (String query : new String[] { null, "docId=3", "folderId=7", "signin=no-group", "switch=1" }) {
			MockHttpServletRequest login = landing("/login.jsp", query);
			for (String path : new String[] { "/", "/index.jsp" }) {
				String what = path + (query == null ? "" : "?" + query);
				MockHttpServletRequest request = landing(path, query);
				assertEquals(what, redirect(login), redirect(request));
				assertEquals(what, returnPath(login), returnPath(request));
			}
		}
	}

	// "" is the context root alone, which Tomcat 11 honours under a context path too (checked 2026-12-12)
	@Test
	public void testTheAddresses() {
		assertEquals(Set.of("", "/login.jsp", "/index.jsp"),
				Set.of(LoginLandingFilter.class.getAnnotation(WebFilter.class).value()));
	}

	/** @return a request to the path with the query, after the filter, with its answer as the attribute {@code answer} */
	private MockHttpServletRequest landing(String path, String query) throws Exception {
		MockHttpServletRequest request = new MockHttpServletRequest("GET", path);
		request.setContextPath("");
		if (query != null) {
			request.setQueryString(query);
			String[] pair = query.split("=", 2);
			request.setParameter(pair[0], pair[1]);
		}
		MockHttpServletResponse response = new MockHttpServletResponse();
		MockFilterChain chain = new MockFilterChain();
		filter.doFilter(request, response, chain);
		assertNull(path + " reached the chain", chain.getRequest());
		assertEquals(path, 302, response.getStatus());
		request.setAttribute("answer", response);
		return request;
	}

	private static String redirect(MockHttpServletRequest request) {
		return ((MockHttpServletResponse) request.getAttribute("answer")).getRedirectedUrl();
	}

	private static Object returnPath(MockHttpServletRequest request) {
		return request.getSession(false) == null ? null : request.getSession(false).getAttribute(ReturnPath.ATTRIBUTE);
	}

	@Test
	public void testContextPathComesFromServer() throws Exception {
		MockServletContext context = new MockServletContext();
		context.setContextPath("/healdan");
		for (String raw : new String[] { "/healdan;'x'", "/heal%64an" }) {
			MockHttpServletRequest request = new MockHttpServletRequest(context, "GET", "/login.jsp");
			request.setContextPath(raw);
			filter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());
			assertEquals(raw, "/healdan/app/", request.getSession().getAttribute(ReturnPath.ATTRIBUTE));
		}
	}
}
