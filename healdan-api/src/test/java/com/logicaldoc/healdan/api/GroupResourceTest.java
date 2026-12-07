// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.Test;
import org.springframework.mock.web.MockHttpSession;

import com.fasterxml.jackson.databind.JsonNode;
import com.logicaldoc.core.security.user.Group;
import com.logicaldoc.core.security.user.GroupDAO;

/**
 * {@code GET /v1/groups?q=}: groups to pick in Add Person or Group, for anyone signed in (User app gaps spec, section
 * 9.4, D14), as {@code GET /v1/users} finds people.
 */
public class GroupResourceTest extends ApiTestCase {

	private static final String GROUPS = "/api/v1/groups";

	private static List<String> names(ApiResponse response) {
		assertEquals(response.toString(), 200, response.status());
		assertTrue(response.toString(), response.json().isArray());
		List<String> names = new ArrayList<>();
		for (JsonNode hit : response.json())
			names.add(hit.path("name").textValue());
		return names;
	}

	@Test
	public void testANameMatchForAnyoneSignedIn() throws Exception {
		Group team = fx.group("Litigation Team");
		fx.group("litigation support");
		fx.group("Property");
		MockHttpSession clerk = signInWeb(fx.user("clerk"));

		ApiResponse response = get(GROUPS + "?q=LITIGATION").webSession(clerk).send();

		assertEquals(List.of("litigation support", "Litigation Team"), names(response));
		JsonNode hit = response.json().get(1);
		assertEquals(team.getId(), hit.path("id").asLong());
		// With a device token too
		assertEquals(List.of("Property"), names(get(GROUPS + "?q=prop").token(signIn(fx.user("paralegal"))).send()));
		// A wildcard is a plain character
		assertEquals(List.of(), names(get(GROUPS + "?q=%25").webSession(clerk).send()));
	}

	@Test
	public void testNeverAPersonsOwnGroupOrADeletedOne() throws Exception {
		fx.group("Archive");
		Group old = fx.group("Archive Old");
		GroupDAO.get().delete(old.getId(), 1);
		fx.user("archivist");
		MockHttpSession clerk = signInWeb(fx.user("clerk"));

		assertEquals(List.of("Archive"), names(get(GROUPS + "?q=archive").webSession(clerk).send()));
		// A person's own group is _user_<id>, of the person's type
		assertEquals(List.of(), names(get(GROUPS + "?q=_user_").webSession(clerk).send()));
		// LogicalDOC's own groups are listed, as the Admin app's lookup lists them
		assertEquals(List.of("poweruser"), names(get(GROUPS + "?q=user").webSession(clerk).send()));
		assertEquals(List.of("guest"), names(get(GROUPS + "?q=guest").webSession(clerk).send()));
	}

	@Test
	public void testAtMost20ByName() throws Exception {
		for (int i = 25; i >= 1; i--)
			fx.group("Team %02d".formatted(i));
		MockHttpSession clerk = signInWeb(fx.user("clerk"));

		List<String> names = names(get(GROUPS + "?q=team").webSession(clerk).send());

		assertEquals(20, names.size());
		assertEquals("Team 01", names.get(0));
		assertEquals("Team 20", names.get(19));
	}

	@Test
	public void testQIsTrimmed() throws Exception {
		fx.group("Conveyancing");
		MockHttpSession clerk = signInWeb(fx.user("clerk"));

		assertEquals(List.of("Conveyancing"), names(get(GROUPS + "?q=%20%20convey%20").webSession(clerk).send()));

		for (String path : List.of(GROUPS, GROUPS + "?q=", GROUPS + "?q=%20%20")) {
			ApiResponse response = get(path).webSession(clerk).send();
			assertEquals(path + ": " + response, 400, response.status());
			assertEquals("bad-request", response.code());
		}
	}

	@Test
	public void testSignedOutIs401() throws Exception {
		fx.group("Conveyancing");

		ApiResponse response = get(GROUPS + "?q=convey").send();

		assertEquals(response.toString(), 401, response.status());
		assertEquals("unauthenticated", response.code());
	}
}
