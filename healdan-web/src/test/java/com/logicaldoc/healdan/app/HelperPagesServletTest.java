// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.nio.charset.StandardCharsets;
import java.util.Date;
import java.util.Optional;

import javax.sql.DataSource;

import org.junit.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockServletContext;

import com.logicaldoc.core.security.Client;
import com.logicaldoc.core.security.Session;
import com.logicaldoc.core.security.SessionManager;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.core.security.user.UserDAO;
import com.logicaldoc.healdan.AbstractHealdanTestCase;
import com.logicaldoc.healdan.support.HealdanFixtures;
import com.logicaldoc.healdan.token.ApiTokens;
import com.logicaldoc.util.spring.Context;

import jakarta.servlet.http.HttpServletRequest;

/**
 * The helper's pages at <code>/helper/</code> (the helper's Save page spec, section 6.1), served only to a session the
 * helper handed over (section 7.1a), with real people signed in to real CE sessions on the test database: an ordinary
 * web session is the same <code>401</code> as none, which never goes to the sign-in page and never keeps a return path.
 */
public class HelperPagesServletTest extends AbstractHealdanTestCase {

	/**
	 * The policy of spec 6.1, as its text, not as the constant the servlet builds it from, so a looser one fails: the
	 * User app's, with no worker, no frame and no frame ancestor
	 */
	private static final String POLICY = "default-src 'self'; script-src 'self'; style-src 'self'; img-src 'self' data: blob:; "
			+ "font-src 'self' data:; worker-src 'none'; connect-src 'self'; frame-src 'none'; object-src 'none'; "
			+ "frame-ancestors 'none'; base-uri 'none'; form-action 'self'";

	/** What the fixture's index.html says */
	private static final String PAGE = "helper page fixture";

	private static final String ASSET = "/assets/app-abc12345.js";

	private static final String REFUSAL = "Open this page from Healdan Helper.";

	private final HealdanFixtures fixtures = new HealdanFixtures();

	private static final String UNCHECKED = "Healdan couldn't check your access just now. Try again in a moment.";

	private final HelperPagesServlet servlet = new HelperPagesServlet();

	private final MockServletContext servletContext = new MockServletContext();

	private static JdbcTemplate jdbc() {
		return new JdbcTemplate(Context.get(DataSource.class));
	}

	private MockHttpSession handedOver() throws Exception {
		return fixtures.handOver(fixtures.user("clerk"), servletContext);
	}

	/** @return an HTTP session holding the user's new CE web session, as signing in at the sign-in page leaves it */
	private MockHttpSession signedIn() throws Exception {
		Session session = SessionManager.get().newSession(fixtures.user("partner").getUsername(),
				HealdanFixtures.PASSWORD, new Client("web", "127.0.0.1", "localhost"));
		MockHttpSession http = new MockHttpSession(servletContext);
		http.setAttribute(SessionManager.PARAM_SID, session.getSid());
		return http;
	}

	private MockHttpServletRequest request(String method, String pathInfo, MockHttpSession session) {
		MockHttpServletRequest request = new MockHttpServletRequest(servletContext, method,
				"/helper" + (pathInfo == null ? "" : pathInfo));
		request.setContextPath("");
		request.setServletPath("/helper");
		request.setPathInfo(pathInfo);
		if (session != null)
			request.setSession(session);
		return request;
	}

	private MockHttpServletResponse call(HelperPagesServlet servlet, MockHttpServletRequest request) throws Exception {
		MockHttpServletResponse response = new MockHttpServletResponse();
		servlet.service(request, response);
		return response;
	}

	private MockHttpServletResponse call(MockHttpServletRequest request) throws Exception {
		return call(servlet, request);
	}

	private MockHttpServletResponse call(String method, String pathInfo, MockHttpSession session) throws Exception {
		return call(request(method, pathInfo, session));
	}

	private static void assertHeaders(MockHttpServletResponse response) {
		assertEquals(POLICY, response.getHeader("Content-Security-Policy"));
		assertEquals("nosniff", response.getHeader("X-Content-Type-Options"));
		assertEquals("same-origin", response.getHeader("Referrer-Policy"));
	}

	/** A status set, not sent as an error, which Tomcat would answer with its own page */
	private static void assertPlainStatus(MockHttpServletResponse response, int status) {
		assertEquals(status, response.getStatus());
		assertNull("sent with sendError", response.getErrorMessage());
	}

	/** The refusal of a page: a line of plain text, never kept, never a redirect */
	private static void assertRefusedPage(String path, MockHttpServletResponse response) throws Exception {
		assertPlainStatus(response, 401);
		assertTrue(path, response.getContentType().startsWith("text/plain"));
		assertEquals(path, "no-store", response.getHeader("Cache-Control"));
		assertNull(path, response.getHeader("Location"));
		assertNull(path, response.getRedirectedUrl());
		assertEquals(path, REFUSAL.getBytes(StandardCharsets.UTF_8).length, response.getContentLength());
		assertHeaders(response);
	}

	@Test
	public void testHandedOverGetsThePage() throws Exception {
		MockHttpSession http = handedOver();
		for (String path : new String[] { "/save", "/" }) {
			MockHttpServletResponse response = call("GET", path, http);
			assertEquals(path, 200, response.getStatus());
			assertTrue(path, response.getContentType().startsWith("text/html"));
			assertTrue(path, response.getContentAsString().contains(PAGE));
			assertEquals(path, "no-store", response.getHeader("Cache-Control"));
			assertHeaders(response);
		}
	}

	@Test
	public void testHandedOverGetsTheOpenAndPropertiesPagesAsItGetsSave() throws Exception {
		MockHttpSession http = handedOver();
		for (String path : new String[] { "/open", "/open/", "/properties", "/properties/" }) {
			MockHttpServletResponse response = call("GET", path, http);
			assertEquals(path, 200, response.getStatus());
			assertTrue(path, response.getContentType().startsWith("text/html"));
			assertTrue(path, response.getContentAsString().contains(PAGE));
			assertEquals(path, "no-store", response.getHeader("Cache-Control"));
			assertHeaders(response);
			// With no session, each is the same refusal as /save, never a redirect
			assertRefusedPage(path, call("GET", path, null));
		}
	}

	@Test
	public void testHandedOverGetsTheHashedFileKeptForGood() throws Exception {
		MockHttpSession http = handedOver();
		MockHttpServletResponse asset = call("GET", ASSET, http);
		assertEquals(200, asset.getStatus());
		assertTrue(asset.getContentType().startsWith("text/javascript"));
		assertEquals("private, max-age=31536000, immutable", asset.getHeader("Cache-Control"));
		assertTrue(asset.getContentAsString().contains("helper asset fixture"));
		assertHeaders(asset);

		MockHttpServletResponse missing = call("GET", "/assets/missing-87654321.js", http);
		assertPlainStatus(missing, 404);
		assertEquals(0, missing.getContentAsByteArray().length);
		assertEquals("no-store", missing.getHeader("Cache-Control"));
	}

	@Test
	public void testNoSessionIsRefusedWithoutAReturnPath() throws Exception {
		for (String path : new String[] { "/save", "/" }) {
			MockHttpServletRequest request = request("GET", path, null);
			MockHttpServletResponse response = call(request);
			assertRefusedPage(path, response);
			assertEquals(path, REFUSAL, response.getContentAsString());
			// Nothing remembered: no HTTP session was even made
			assertNull(path, request.getSession(false));
		}

		MockHttpServletRequest request = request("GET", ASSET, null);
		MockHttpServletResponse asset = call(request);
		assertPlainStatus(asset, 401);
		assertEquals(0, asset.getContentAsByteArray().length);
		assertEquals("no-store", asset.getHeader("Cache-Control"));
		assertHeaders(asset);
		assertNull(request.getSession(false));
	}

	// Only the helper opens these pages, and it signs them in first: an ordinary web session is no session here
	@Test
	public void testOrdinaryWebSessionIsRefusedWithoutAReturnPath() throws Exception {
		MockHttpSession http = signedIn();
		for (String path : new String[] { "/save", "/" }) {
			MockHttpServletResponse response = call("GET", path, http);
			assertRefusedPage(path, response);
			assertEquals(path, REFUSAL, response.getContentAsString());
			assertNull(path, http.getAttribute("RequestedUrl"));
		}

		MockHttpServletResponse asset = call("GET", ASSET, http);
		assertPlainStatus(asset, 401);
		assertEquals(0, asset.getContentAsByteArray().length);
		assertEquals("no-store", asset.getHeader("Cache-Control"));

		// A return path waiting from elsewhere is left as it was, neither replaced nor forgotten
		http.setAttribute("RequestedUrl", "/app/recent");
		assertRefusedPage("/save", call("GET", "/save", http));
		assertEquals("/app/recent", http.getAttribute("RequestedUrl"));
	}

	// Asked afresh at every request: a person who may no longer sign in loses the pages at their next load
	@Test
	public void testHandedOverPersonWhoCanNoLongerSignInIsRefused() throws Exception {
		MockHttpSession http = handedOver();
		assertEquals(200, call("GET", "/save", http).getStatus());

		User clerk = UserDAO.get().findByUsername("clerk", true);
		clerk.setEnabled(false);
		UserDAO.get().store(clerk);

		MockHttpServletResponse page = call("GET", "/save", http);
		assertRefusedPage("/save", page);
		assertEquals(REFUSAL, page.getContentAsString());
		MockHttpServletResponse asset = call("GET", ASSET, http);
		assertPlainStatus(asset, 401);
		assertEquals(0, asset.getContentAsByteArray().length);
	}

	@Test
	public void testKilledHandedOverSessionIsRefused() throws Exception {
		MockHttpSession http = handedOver();
		assertEquals(200, call("GET", "/save", http).getStatus());

		SessionManager.get().kill((String) http.getAttribute(SessionManager.PARAM_SID));

		MockHttpServletResponse page = call("GET", "/save", http);
		assertRefusedPage("/save", page);
		assertEquals(REFUSAL, page.getContentAsString());
		MockHttpServletResponse asset = call("GET", ASSET, http);
		assertPlainStatus(asset, 401);
		assertEquals(0, asset.getContentAsByteArray().length);
	}

	// As the API's web-session route: a token that stops working without a revocation, as by its idle limit, loses the
	// pages, and its session is closed
	@Test
	public void testIdleTokenIsRefusedAndItsSessionClosed() throws Exception {
		MockHttpSession http = handedOver();
		String sid = (String) http.getAttribute(SessionManager.PARAM_SID);
		assertEquals(200, call("GET", "/save", http).getStatus());

		long token = ApiTokens.tokenOf(SessionManager.get().get(sid)).orElseThrow();
		jdbc().update("update hd_api_token set hd_lastused = ? where ld_id = ?",
				new Date(System.currentTimeMillis() - 400L * 24 * 60 * 60 * 1000), token);
		assertTrue(SessionManager.get().isOpen(sid));

		MockHttpServletResponse page = call("GET", "/save", http);
		assertRefusedPage("/save", page);
		assertEquals(REFUSAL, page.getContentAsString());
		assertFalse(SessionManager.get().isOpen(sid));
	}

	/**
	 * A check that fails, as when the database doesn't answer, tells nobody they've lost access: a 503 to try again,
	 * with none of the app's bytes, the same for every path, and the return path left as it was
	 */
	@Test
	public void testFailedCheckAsksToTryAgain() throws Exception {
		HelperPagesServlet failing = new HelperPagesServlet() {
			private static final long serialVersionUID = 1L;

			@Override
			Optional<User> handedOverUser(HttpServletRequest request) {
				throw new IllegalStateException("The database is down");
			}
		};
		MockHttpSession http = handedOver();
		http.setAttribute("RequestedUrl", "/app/recent");
		MockHttpServletResponse first = call(failing, request("GET", "/save", http));
		for (String path : new String[] { "/save", "/", ASSET, "/assets/missing-87654321.js", "/pressable.css",
				"/index.html" }) {
			MockHttpServletResponse response = call(failing, request("GET", path, http));
			assertPlainStatus(response, 503);
			assertTrue(path, response.getContentType().startsWith("text/plain"));
			assertEquals(path, "no-store", response.getHeader("Cache-Control"));
			assertEquals(path, UNCHECKED, response.getContentAsString());
			assertFalse(path, response.getContentAsString().contains(PAGE));
			assertNull(path, response.getRedirectedUrl());
			assertEquals(path, first.getContentLength(), response.getContentLength());
			assertHeaders(response);
		}
		assertEquals("/app/recent", http.getAttribute("RequestedUrl"));

		// HEAD learns as much, with no body
		MockHttpServletResponse head = call(failing, request("HEAD", ASSET, http));
		assertPlainStatus(head, 503);
		assertEquals(0, head.getContentAsByteArray().length);
		assertEquals("no-store", head.getHeader("Cache-Control"));
	}

	@Test
	public void testHeadIsGetWithoutTheBody() throws Exception {
		MockHttpSession http = handedOver();
		MockHttpServletResponse get = call("GET", "/save", http);
		MockHttpServletResponse head = call("HEAD", "/save", http);
		assertEquals(200, head.getStatus());
		assertEquals(get.getContentType(), head.getContentType());
		assertEquals("no-store", head.getHeader("Cache-Control"));
		assertEquals(0, head.getContentAsByteArray().length);
		assertHeaders(head);

		MockHttpServletResponse asset = call("HEAD", ASSET, http);
		assertEquals(200, asset.getStatus());
		assertEquals("private, max-age=31536000, immutable", asset.getHeader("Cache-Control"));
		assertEquals(0, asset.getContentAsByteArray().length);

		for (MockHttpSession session : new MockHttpSession[] { null, signedIn() }) {
			MockHttpServletResponse refused = call("HEAD", "/save", session);
			assertRefusedPage("/save", refused);
			assertEquals(0, refused.getContentAsByteArray().length);

			MockHttpServletResponse file = call("HEAD", ASSET, session);
			assertPlainStatus(file, 401);
			assertEquals(0, file.getContentAsByteArray().length);
		}
	}

	@Test
	public void testPostIs405() throws Exception {
		for (MockHttpSession session : new MockHttpSession[] { handedOver(), null }) {
			MockHttpServletResponse response = call("POST", "/save", session);
			assertPlainStatus(response, 405);
			assertEquals("GET, HEAD", response.getHeader("Allow"));
			assertEquals("no-store", response.getHeader("Cache-Control"));
			assertEquals(0, response.getContentAsByteArray().length);
		}
	}

	@Test
	public void testPolicyText() throws Exception {
		assertEquals(POLICY, HelperPagesServlet.POLICY);
		// The User app's, with no worker, no frame and no frame ancestor: the sign-in page's
		assertEquals(AppServlet.POLICY.replace("worker-src 'self'", "worker-src 'none'").replace("frame-src 'self'",
				"frame-src 'none'"), HelperPagesServlet.POLICY);
	}
}
