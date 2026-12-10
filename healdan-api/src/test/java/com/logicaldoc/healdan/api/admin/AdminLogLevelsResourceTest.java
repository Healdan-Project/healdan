// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api.admin;

import static com.logicaldoc.healdan.api.admin.AdminMattersResourceTest.assertProblem;
import static com.logicaldoc.healdan.api.admin.AdminUsersResourceTest.assertFields;
import static com.logicaldoc.healdan.api.admin.PeopleFixtures.records;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

import org.apache.logging.log4j.LogManager;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.springframework.mock.web.MockHttpSession;

import com.fasterxml.jackson.databind.JsonNode;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.healdan.admin.AdminArea;
import com.logicaldoc.healdan.admin.logs.LogLevels;
import com.logicaldoc.healdan.api.ApiCall;
import com.logicaldoc.healdan.api.ApiResponse;
import com.logicaldoc.healdan.api.ApiTestCase;
import com.logicaldoc.healdan.api.admin.AdminMattersResourceTest.Body;

/**
 * The Server Log's Detail Levels routes, {@code /v1/admin/log/levels} (Admin app Stage 2 spec section 7.13), each
 * answer checked against {@code openapi-admin.yaml}: the tab, a part set and reset by its logger's name in a path
 * segment (an inner class's {@code $} and a name of the longest length included), the checks in the admin API's order,
 * the refusal of a level that would write a secret, and the routes for administrators on the web session only. Each
 * part set is a name of the tests' own, reset after the test, as the levels apply to the tests' live logging.
 */
public class AdminLogLevelsResourceTest extends ApiTestCase {

	private static final String LEVELS = "/api/v1/admin/log/levels";

	private static final String PART = "com.logicaldoc.healdan.api.leveltest";

	private static final String INNER = PART + ".Outer$Inner";

	private User boss;

	private MockHttpSession web;

	@Before
	public void prepare() throws Exception {
		boss = fx.user("boss", "admin");
		web = signInWeb(boss);
	}

	@After
	public void putBack() throws Exception {
		// The levels apply to the tests' own logging, which outlives this test's database
		for (String logger : List.of(PART, INNER, longName(LogLevels.MAX_NAME)))
			LogLevels.get().reset(logger, boss);
	}

	@Test
	public void testTheArea() {
		assertEquals(AdminArea.MONITORING, AdminLogLevelsResource.class.getAnnotation(AdminRoute.class).value());
	}

	@Test
	public void testSetListAndReset() {
		JsonNode tab = ok(get(LEVELS).webSession(web).send()).json();
		assertEquals(0, tab.path("items").size());
		assertEquals(List.of("ERROR", "WARN", "INFO", "DEBUG", "TRACE"), texts(tab.path("levels")));
		assertTrue(texts(tab.path("suggestions")).contains("com.logicaldoc.healdan.signin"));
		assertFalse(LogManager.getLogger(PART + ".Child").isDebugEnabled());

		// Any case, answered as the tab
		tab = ok(put(LEVELS + "/" + PART).webSession(web).json(new Body().with("level", "debug")).send()).json();
		assertEquals(1, tab.path("items").size());
		JsonNode row = tab.path("items").get(0);
		assertEquals(PART, row.path("logger").textValue());
		assertEquals("DEBUG", row.path("level").textValue());
		assertTrue(row.path("shipped").isTextual());
		assertTrue("Applied at once, to the parts under it", LogManager.getLogger(PART + ".Child").isDebugEnabled());
		assertEquals(tab, ok(get(LEVELS).webSession(web).send()).json());
		// The same level again changes nothing
		ok(put(LEVELS + "/" + PART).webSession(web).json(new Body().with("level", "DEBUG")).send());
		assertEquals(List.of("MONITORING log-level.changed " + PART), events());

		tab = ok(delete(LEVELS + "/" + PART).webSession(web).send()).json();
		assertEquals(0, tab.path("items").size());
		assertFalse(LogManager.getLogger(PART + ".Child").isDebugEnabled());
		assertEquals(List.of("MONITORING log-level.changed " + PART, "MONITORING log-level.reset " + PART), events());

		// Nothing left to reset
		assertProblem(delete(LEVELS + "/" + PART).webSession(web).send(), 404, "not-found", null);
		assertEquals(2, events().size());
	}

	/** A logger's name in a path segment: an inner class's $, and the longest name a row keeps */
	@Test
	public void testANameRoundTrips() {
		JsonNode tab = ok(put(LEVELS + "/" + INNER).webSession(web).json(new Body().with("level", "TRACE")).send())
				.json();
		assertEquals(INNER, tab.path("items").get(0).path("logger").textValue());
		// Percent-encoded, as a client that encodes every segment sends it
		ok(delete(LEVELS + "/" + INNER.replace("$", "%24")).webSession(web).send());

		String longest = longName(LogLevels.MAX_NAME);
		tab = ok(put(LEVELS + "/" + longest).webSession(web).json(new Body().with("level", "WARN")).send()).json();
		assertEquals(longest, tab.path("items").get(0).path("logger").textValue());
		ok(delete(LEVELS + "/" + longest).webSession(web).send());

		String tooLong = longName(LogLevels.MAX_NAME + 1);
		assertFields(put(LEVELS + "/" + tooLong).webSession(web).json(new Body().with("level", "WARN")).send(),
				"logger:too-long");
		assertProblem(delete(LEVELS + "/" + tooLong).webSession(web).send(), 404, "not-found", null);
		// Far past the longest
		String thousand = longName(1_000);
		assertEquals(1_000, thousand.length());
		assertFields(put(LEVELS + "/" + thousand).webSession(web).json(new Body().with("level", "WARN")).send(),
				"logger:too-long");
		assertProblem(delete(LEVELS + "/" + thousand).webSession(web).send(), 404, "not-found", null);
	}

	@Test
	public void testChecksInOrder() {
		String path = LEVELS + "/" + PART;
		// The body
		assertProblem(put(path).webSession(web).body("application/json", "[]".getBytes(StandardCharsets.UTF_8))
				.send(), 400, "bad-request", null);
		assertProblem(put(path).webSession(web).json(new Body().with("level", "DEBUG").with("colour", "red")).send(),
				400, "bad-request", null);
		// A segment with matrix parameters, which no logger's name holds
		assertProblem(put(path + ";x=1").webSession(web).json(new Body().with("level", "DEBUG")).send(), 400,
				"bad-request", "A part's name holds no ';'.");
		assertProblem(delete(path + ";x=1").webSession(web).send(), 400, "bad-request", "A part's name holds no ';'.");
		// The name and the level at once, the level missing too
		assertFields(put(path).webSession(web).json(new Body()).send(), "level:required");
		assertFields(put(LEVELS + "/1abc").webSession(web).json(new Body()).send(), "logger:invalid",
				"level:required");
		assertFields(put(LEVELS + "/1abc").webSession(web).json(new Body().with("level", "loud")).send(),
				"logger:invalid", "level:invalid");
		assertFields(put(LEVELS + "/ROOT").webSession(web).json(new Body().with("level", "DEBUG")).send(),
				"logger:invalid");
		ApiResponse off = put(path).webSession(web).json(new Body().with("level", "OFF")).send();
		assertFields(off, "level:invalid");
		assertEquals("Nothing can be set quieter than Error.", off.json().path("fields").get(0).path("detail")
				.textValue());
		// Debug and Trace on a name with no dot (Phase 4's final review); Info is taken
		ApiResponse whole = put(LEVELS + "/org").webSession(web).json(new Body().with("level", "TRACE")).send();
		assertFields(whole, "logger:invalid");
		assertEquals("A name with no dot covers too much of the server for Debug or Trace. Name a narrower part, such "
				+ "as com.logicaldoc.healdan.", whole.json().path("fields").get(0).path("detail").textValue());
		assertFields(put(LEVELS + "/org").webSession(web).json(new Body().with("level", "debug")).send(),
				"logger:invalid");
		// A name that can't be a logger's has no level to reset
		assertProblem(delete(LEVELS + "/1abc").webSession(web).send(), 404, "not-found", null);
		// A level that would write a secret
		ApiResponse secret = put(LEVELS + "/com.logicaldoc.core.communication.EMailSender").webSession(web)
				.json(new Body().with("level", "DEBUG")).send();
		assertProblem(secret, 409, "refused", null);
		assertTrue(secret.json().path("detail").textValue(),
				secret.json().path("detail").textValue().contains("more detailed than Info"));

		assertEquals(0, ok(get(LEVELS).webSession(web).send()).json().path("items").size());
		assertEquals(List.of(), records());

		ok(put(LEVELS + "/org").webSession(web).json(new Body().with("level", "INFO")).send());
		ok(delete(LEVELS + "/org").webSession(web).send());
	}

	@Test
	public void testNonAdministrator403() throws Exception {
		MockHttpSession clerk = signInWeb(fx.user("clerk"));
		String token = signInAdmin();

		for (ApiCall call : everyRoute())
			assertProblem(call.webSession(clerk).send(), 403, "admins-only", null);
		for (ApiCall call : everyRoute())
			assertProblem(call.token(token).send(), 403, "web-session-only", null);
		assertEquals(0, ok(get(LEVELS).webSession(web).send()).json().path("items").size());
		assertEquals(List.of(), records());
	}

	/** Each suggestion is one of Healdan's own packages, in one of its modules */
	@Test
	public void testTheSuggestionsArePackages() {
		for (String suggestion : AdminLogLevelsResource.SUGGESTIONS) {
			String folder = "src/main/java/" + suggestion.replace('.', '/');
			boolean found = false;
			for (String module : List.of("healdan-core", "healdan-api", "healdan-storage", "healdan-web"))
				found |= Files.isDirectory(Path.of("..", module, folder));
			assertTrue(suggestion, found);
		}
	}

	private List<ApiCall> everyRoute() {
		return List.of(get(LEVELS), put(LEVELS + "/" + PART).json(new Body().with("level", "DEBUG")),
				delete(LEVELS + "/" + PART));
	}

	/** @return a logger's name of that length, identifiers joined by dots */
	private static String longName(int length) {
		StringBuilder name = new StringBuilder("com.logicaldoc.healdan.api.long");
		while (name.length() + 10 <= length)
			name.append(".abcdefghi");
		while (name.length() < length)
			name.append('x');
		return name.toString();
	}

	/** @return the Monitoring area's records, as area, action and target name, oldest first */
	private List<String> events() {
		return jdbc().query(
				"select hd_area, hd_action, hd_targetname from hd_admin_event where hd_area = 'MONITORING' order by hd_id",
				(rs, n) -> rs.getString(1) + " " + rs.getString(2) + " " + rs.getString(3));
	}

	private static ApiResponse ok(ApiResponse response) {
		assertEquals(response.toString(), 200, response.status());
		return response;
	}

	private static List<String> texts(JsonNode array) {
		List<String> texts = new ArrayList<>();
		for (JsonNode item : array)
			texts.add(item.textValue());
		return texts;
	}
}
