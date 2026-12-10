// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api.admin;

import static com.logicaldoc.healdan.api.admin.AdminMattersResourceTest.assertProblem;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.Before;
import org.junit.Test;
import org.springframework.mock.web.MockHttpSession;

import com.fasterxml.jackson.databind.JsonNode;
import com.logicaldoc.core.security.Session;
import com.logicaldoc.core.security.SessionManager;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.healdan.api.ApiCall;
import com.logicaldoc.healdan.api.ApiResponse;
import com.logicaldoc.healdan.api.ApiTestCase;
import com.logicaldoc.healdan.token.ApiTokens;

/**
 * Monitoring's Signed In's routes, {@code GET /v1/admin/sessions} and {@code DELETE /v1/admin/sessions/{key}} (Stage 2
 * spec section 7.11), every answer checked against {@code openapi-admin.yaml}: the sessions open now, the browser's
 * and the devices', each by a key that isn't LogicalDOC's session id; Sign Out, after which that browser or device is
 * {@code 401} at its next call; the administrator's own session refused; and each sign-out recorded.
 * <p>
 * Boss, an administrator, reads from the browser; Carol is signed in on the browser, and Dave on a device.
 */
public class AdminSessionsResourceTest extends ApiTestCase {

	private static final String SESSIONS = "/api/v1/admin/sessions";

	private MockHttpSession web;

	private MockHttpSession carolWeb;

	private String daveToken;

	private User carol;

	private User dave;

	@Before
	public void prepare() throws Exception {
		User boss = fx.user("boss", "admin");
		web = signInWeb(boss);
		carol = fx.user("carol");
		dave = fx.user("dave");
		carolWeb = signInWeb(carol);
		daveToken = signIn(dave);
		assertEquals(200, get("/api/v1/me").token(daveToken).send().status());
	}

	@Test
	public void testTheList() throws Exception {
		ApiResponse response = get(SESSIONS).webSession(web).send();

		assertEquals(response.toString(), 200, response.status());
		JsonNode body = response.json();
		assertEquals(List.of("boss", "carol", "dave"), usernames(body));
		assertEquals(3, body.path("total").asLong());
		JsonNode own = body.path("items").get(0);
		assertTrue(own.path("own").booleanValue());
		assertEquals("browser", own.path("through").textValue());
		JsonNode browser = body.path("items").get(1);
		assertFalse(browser.path("own").booleanValue());
		assertEquals(carol.getId(), browser.path("person").path("id").asLong());
		assertEquals("carol carol", browser.path("person").path("name").textValue());
		assertEquals("browser", browser.path("through").textValue());
		assertTrue(browser.path("device").isNull());
		assertEquals("127.0.0.1", browser.path("address").textValue());
		assertTrue(browser.path("signedIn").isTextual());
		assertTrue(browser.path("lastActive").isTextual());
		JsonNode device = body.path("items").get(2);
		assertEquals("device", device.path("through").textValue());
		assertEquals("Test device", device.path("device").textValue());
		assertEquals(43, device.path("key").textValue().length());

		// No LogicalDOC session id, nor a token, in the answer
		for (Session session : SessionManager.get().getSessions())
			assertFalse(response.text().contains(session.getSid()));
		assertFalse(response.text().contains(daveToken));

		// The filters, sorted and paged
		assertEquals(List.of("dave"), usernames(list("?user=" + dave.getId())));
		assertEquals(List.of("boss", "carol"), usernames(list("?through=browser")));
		assertEquals(List.of("dave"), usernames(list("?through=device")));
		assertEquals(List.of(), usernames(list("?user=999999")));
		assertEquals(List.of("dave", "carol", "boss"), usernames(list("?order=desc")));
		assertEquals(List.of("dave", "carol", "boss"), usernames(list("?sort=signedIn&order=desc")));
		for (String sort : List.of("person", "through", "signedIn", "lastActive", "address"))
			assertEquals(sort, 3, usernames(list("?sort=" + sort)).size());
		JsonNode page = list("?offset=1&limit=1");
		assertEquals(List.of("carol"), usernames(page));
		assertEquals(3, page.path("total").asLong());

		for (String query : List.of("?through=Browser", "?through=api", "?sort=sid", "?order=up", "?user=-1",
				"?user=x", "?offset=-1", "?limit=0", "?limit=201"))
			assertProblem(get(SESSIONS + query).webSession(web).send(), 400, "bad-request", null);
	}

	@Test
	public void testSignOutABrowser() throws Exception {
		ApiResponse response = delete(SESSIONS + "/" + key("carol")).webSession(web).remote("10.1.2.3").send();

		assertEquals(response.toString(), 204, response.status());
		assertProblem(get("/api/v1/me").webSession(carolWeb).send(), 401, "unauthenticated", null);
		assertEquals(200, get("/api/v1/me").token(daveToken).send().status());
		assertEquals(List.of("boss", "dave"), usernames(list("")));
		assertEquals(List.of("10.1.2.3 MONITORING session.signed-out user %d carol carol (carol) %s".formatted(
				carol.getId(), "{\"through\":{\"before\":\"browser\",\"after\":null}}")), events());
	}

	@Test
	public void testSignOutADevice() throws Exception {
		ApiResponse response = delete(SESSIONS + "/" + key("dave")).webSession(web).send();

		assertEquals(response.toString(), 204, response.status());
		// Its token is revoked, so the device can't sign in again with it
		assertProblem(get("/api/v1/me").token(daveToken).send(), 401, "unauthenticated", null);
		assertTrue(ApiTokens.get().find(daveToken).isEmpty());
		assertEquals(200, get("/api/v1/me").webSession(carolWeb).send().status());
		List<String> events = events();
		assertEquals(1, events.size());
		assertTrue(events.get(0), events.get(0).contains("{\"device\":{\"before\":\"Test device\",\"after\":null},"
				+ "\"through\":{\"before\":\"device\",\"after\":null}}"));
		assertFalse(events.get(0).contains(daveToken));
	}

	@Test
	public void testRefusals() throws Exception {
		assertProblem(delete(SESSIONS + "/" + key("boss")).webSession(web).send(), 409, "own-session",
				"This is the session you're using now. Sign out from your person menu instead.");
		assertEquals(200, get(SESSIONS).webSession(web).send().status());
		assertProblem(delete(SESSIONS + "/nothing").webSession(web).send(), 404, "not-found", null);
		// The session's id itself names nothing here
		assertProblem(delete(SESSIONS + "/" + sid(carolWeb)).webSession(web).send(), 404, "not-found", null);
		assertEquals(200, get("/api/v1/me").webSession(carolWeb).send().status());
		assertEquals(List.of(), events());
	}

	@Test
	public void testNonAdministrator403() throws Exception {
		String key = key("carol");
		MockHttpSession clerk = signInWeb(fx.user("clerk"));
		for (ApiCall call : List.of(get(SESSIONS), delete(SESSIONS + "/" + key)))
			assertProblem(call.webSession(clerk).send(), 403, "admins-only", null);
		for (ApiCall call : List.of(get(SESSIONS), delete(SESSIONS + "/" + key)))
			assertProblem(call.token(daveToken).send(), 403, "web-session-only", null);
		assertEquals(200, get("/api/v1/me").webSession(carolWeb).send().status());
		assertEquals(List.of(), events());
	}

	private JsonNode list(String query) {
		ApiResponse response = get(SESSIONS + query).webSession(web).send();
		assertEquals(response.toString(), 200, response.status());
		return response.json();
	}

	/** The key of the first session of the person the list gives */
	private String key(String username) {
		for (JsonNode item : list("").path("items"))
			if (username.equals(item.path("person").path("username").textValue()))
				return item.path("key").textValue();
		throw new AssertionError("No session of " + username);
	}

	private static List<String> usernames(JsonNode page) {
		List<String> usernames = new ArrayList<>();
		page.path("items").forEach(item -> usernames.add(item.path("person").path("username").textValue()));
		return usernames;
	}

	/** The administration record's rows aimed at a person, oldest first */
	private List<String> events() {
		return jdbc().query("""
				select hd_address, hd_area, hd_action, hd_targetkind, hd_targetid, hd_targetname, hd_detail
				  from hd_admin_event where hd_targetkind = 'user' order by hd_id""",
				(rs, n) -> "%s %s %s %s %d %s %s".formatted(rs.getString(1), rs.getString(2), rs.getString(3),
						rs.getString(4), rs.getLong(5), rs.getString(6), rs.getString(7)));
	}
}
