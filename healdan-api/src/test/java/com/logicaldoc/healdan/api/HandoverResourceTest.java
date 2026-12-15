// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.List;
import java.util.Map;

import org.junit.After;
import org.junit.Test;
import org.springframework.mock.web.MockHttpSession;

import com.logicaldoc.core.security.SessionManager;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.core.security.user.UserEvent;
import com.logicaldoc.healdan.support.HealdanFixtures;
import com.logicaldoc.healdan.token.HandoverTestHooks;
import com.logicaldoc.healdan.token.Handovers;

/**
 * {@code POST /v1/auth/handover} and its redeem: the helper's device token asks for a one-time code, and the web view
 * redeems it for a web session of its own, landing on a page under {@code /helper/} (the helper's Save page spec,
 * section 7.1).
 */
public class HandoverResourceTest extends ApiTestCase {

	private static final String HANDOVER = "/api/v1/auth/handover";

	private static final String EXPIRED = "This link has expired.";

	@After
	public void resetClock() {
		HandoverTestHooks.reset();
	}

	private String code(String token) {
		ApiResponse issued = post(HANDOVER).token(token).send();
		assertEquals(issued.toString(), 201, issued.status());
		return issued.json().path("code").textValue();
	}

	private ApiResponse redeem(String code, String to, MockHttpSession http) {
		return get(HANDOVER + "/" + code + (to != null ? "?to=" + to : "")).session(http).send();
	}

	private static void assertExpired(ApiResponse response) {
		assertEquals(response.toString(), 410, response.status());
		assertTrue(response.header("Content-Type"), response.header("Content-Type").startsWith("text/plain"));
		assertEquals("no-store", response.header("Cache-Control"));
		assertEquals(EXPIRED, response.text());
	}

	@Test
	public void testHandsOver() throws Exception {
		User clerk = fx.user("clerk");
		String token = signIn(clerk);

		ApiResponse issued = post(HANDOVER).token(token).send();
		assertEquals(issued.toString(), 201, issued.status());
		String code = issued.json().path("code").textValue();
		assertTrue(code, code.startsWith(Handovers.PREFIX));
		assertEquals(60, issued.json().path("expiresIn").intValue());
		// The pages the helper may open here (the helper pages spec, section 6.5): none, as healdan-api's tests have no
		// helper pages' build (testNamesPagesOnlyWithTheirBuild)
		assertEquals("[]", issued.json().path("pages").toString());
		assertEquals("no-store", issued.header("Cache-Control"));
		assertFalse(issued.text().contains(token));

		MockHttpSession http = new MockHttpSession();
		ApiResponse redeemed = redeem(code, "/helper/save", http);
		assertEquals(redeemed.toString(), 302, redeemed.status());
		assertEquals("/helper/save", redeemed.header("Location"));
		assertEquals("no-store", redeemed.header("Cache-Control"));
		assertEquals("no-referrer", redeemed.header("Referrer-Policy"));
		assertFalse(redeemed.toString().contains(token));
		assertFalse(redeemed.text().contains(token));

		ApiResponse me = get("/api/v1/me").webSession(http).send();
		assertEquals(me.toString(), 200, me.status());
		assertEquals("clerk", me.json().path("username").textValue());
	}

	@Test
	public void testCodeOnceAndExpired() throws Exception {
		String token = signIn(fx.user("clerk"));

		String code = code(token);
		assertEquals(302, redeem(code, "/helper/save", new MockHttpSession()).status());
		assertExpired(redeem(code, "/helper/save", new MockHttpSession()));

		String late = code(token);
		HandoverTestHooks.passTime(Duration.ofSeconds(61));
		assertExpired(redeem(late, "/helper/save", new MockHttpSession()));

		assertExpired(redeem(Handovers.PREFIX + "nonsense", "/helper/save", new MockHttpSession()));
	}

	@Test
	public void testToOutsideHelper() throws Exception {
		String token = signIn(fx.user("clerk"));

		for (String to : new String[] { "/admin/", "/helper/../admin/" }) {
			ApiResponse redeemed = redeem(code(token), to, new MockHttpSession());
			assertEquals(redeemed.toString(), 302, redeemed.status());
			assertEquals(to, "/helper/save", redeemed.header("Location"));
		}
		ApiResponse none = redeem(code(token), null, new MockHttpSession());
		assertEquals("/helper/save", none.header("Location"));
	}

	@Test
	public void testCrossSiteNeitherSignsInNorUsesTheCode() throws Exception {
		String token = signIn(fx.user("clerk"));
		String code = code(token);
		int open = SessionManager.get().countOpened("clerk");

		MockHttpSession http = new MockHttpSession();
		for (String site : new String[] { "cross-site", "same-site" })
			assertExpired(get(HANDOVER + "/" + code + "?to=/helper/save").session(http)
					.header("Sec-Fetch-Site", site).send());
		assertNull(sid(http));
		assertEquals(open, SessionManager.get().countOpened("clerk"));

		// The other values go on, and the code still works
		for (String site : new String[] { "none", "same-origin" }) {
			ApiResponse redeemed = get(HANDOVER + "/" + code(token) + "?to=/helper/save")
					.session(new MockHttpSession()).header("Sec-Fetch-Site", site).send();
			assertEquals(site, 302, redeemed.status());
		}
		ApiResponse redeemed = redeem(code, "/helper/save", http);
		assertEquals(redeemed.toString(), 302, redeemed.status());
		assertNotNull(sid(http));
	}

	// A link opened in a browser someone is signed in to leaves their session alone, and the code unused
	@Test
	public void testSignedInBrowserKeepsItsSession() throws Exception {
		User colleague = fx.user("colleague");
		MockHttpSession http = signInWeb(colleague);
		String sid = sid(http);
		String code = code(signIn(fx.user("clerk")));

		assertExpired(redeem(code, "/helper/save", http));
		assertEquals(sid, sid(http));
		assertTrue(SessionManager.get().isOpen(sid));

		assertEquals(302, redeem(code, "/helper/save", new MockHttpSession()).status());
	}

	@Test
	public void testNoCodeFromACookie() throws Exception {
		User clerk = fx.user("clerk");

		ApiResponse web = post(HANDOVER).webSession(signInWeb(clerk)).send();
		assertEquals(web.toString(), 403, web.status());
		assertEquals("token-only", web.code());
		assertEquals("no-store", web.header("Cache-Control"));

		MockHttpSession handedOver = new MockHttpSession();
		assertEquals(302, redeem(code(signIn(clerk)), "/helper/save", handedOver).status());
		ApiResponse again = post(HANDOVER).webSession(handedOver).send();
		assertEquals(again.toString(), 403, again.status());
		assertEquals("token-only", again.code());
		assertEquals("no-store", again.header("Cache-Control"));
	}

	@Test
	public void testThrottled() throws Exception {
		String token = signIn(fx.user("clerk"));
		for (int i = 0; i < HandoverTestHooks.perMinute(); i++)
			code(token);

		ApiResponse throttled = post(HANDOVER).token(token).send();
		assertEquals(throttled.toString(), 429, throttled.status());
		assertEquals("too-many-attempts", throttled.code());
		assertEquals("This device has asked for too many handover codes. Try again in a minute.",
				throttled.json().path("detail").textValue());
		assertEquals("no-store", throttled.header("Cache-Control"));

		// Another token of the same person has its own count
		assertNotNull(code(signIn(fx.user("other"))));
	}

	@Test
	public void testHistoryNamesTheDevice() throws Exception {
		fx.user("clerk");
		ApiResponse signedIn = post("/api/v1/auth/tokens")
				.json(Map.of("username", "clerk", "password", HealdanFixtures.PASSWORD, "name", "Invented Laptop"))
				.send();
		assertEquals(signedIn.toString(), 201, signedIn.status());

		MockHttpSession http = new MockHttpSession();
		assertEquals(302, redeem(code(signedIn.json().path("token").textValue()), "/helper/save", http).status());

		assertEquals("Invented Laptop",
				jdbc().queryForObject("select ld_device from ld_user_history where ld_sessionid = ? and ld_event = ?",
						String.class, sid(http), UserEvent.LOGIN.toString()));
	}

	@Test
	public void testNamesPagesOnlyWithTheirBuild() throws Exception {
		// A server built with -Dhealdan.web.skip=true has no helper pages' build, and answers each page 503: it names none
		Path root = Files.createTempDirectory("helper-build");
		try (URLClassLoader without = new URLClassLoader(new URL[] { root.toUri().toURL() }, null)) {
			assertEquals(List.of(), HandoverResource.served(without));
		}
		Path index = root.resolve(HandoverResource.HELPER_BUILD);
		Files.createDirectories(index.getParent());
		Files.writeString(index, "<!doctype html>");
		try (URLClassLoader with = new URLClassLoader(new URL[] { root.toUri().toURL() }, null)) {
			assertEquals(HandoverResource.PAGES, HandoverResource.served(with));
		}
	}
}
