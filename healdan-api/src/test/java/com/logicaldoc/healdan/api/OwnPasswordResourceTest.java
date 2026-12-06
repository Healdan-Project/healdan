// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.junit.Before;
import org.junit.Test;
import org.springframework.mock.web.MockHttpSession;

import com.fasterxml.jackson.databind.JsonNode;
import com.logicaldoc.core.security.Client;
import com.logicaldoc.core.security.HealdanThrottle;
import com.logicaldoc.core.security.SessionManager;
import com.logicaldoc.core.security.authentication.AuthenticationException;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.core.security.user.UserDAO;
import com.logicaldoc.core.security.user.UserEvent;
import com.logicaldoc.core.security.user.UserSource;
import com.logicaldoc.healdan.support.HealdanFixtures;

/**
 * {@code POST /v1/me/password}: the person's own Change Password (issue
 * #345), and {@code GET /v1/me}'s {@code hasPassword}.
 */
public class OwnPasswordResourceTest extends ApiTestCase {

	private static final String PASSWORD = "/api/v1/me/password";

	/** A password the install's default rules take, and the fixtures' isn't */
	private static final String NEW = "Pw9#Hlt-Qd4zR";

	private User clerk;

	@Before
	public void createClerk() throws Exception {
		clerk = fx.user("clerk");
	}

	@Test
	public void testChangesThePassword() {
		MockHttpSession web = signInWeb(clerk);

		ApiResponse changed = post(PASSWORD).webSession(web).json(body(HealdanFixtures.PASSWORD, NEW)).send();

		assertEquals(changed.toString(), 204, changed.status());
		assertTrue(HealdanThrottle.isPassword("clerk", NEW));
		assertFalse(HealdanThrottle.isPassword("clerk", HealdanFixtures.PASSWORD));
		assertEquals(1, (int) jdbc().queryForObject(
				"select count(*) from ld_user_history where ld_userid = ? and ld_event = ? and ld_deleted = 0",
				Integer.class, clerk.getId(), UserEvent.PASSWORDCHANGED.toString()));
		assertEquals(0, (int) jdbc().queryForObject("select ld_passwordexpired from ld_user where ld_id = ?",
				Integer.class, clerk.getId()));
		// The page that changed it stays signed in
		assertEquals(200, get("/api/v1/me").webSession(web).send().status());
	}

	@Test
	public void testSignsOutTheOtherDevicesAndSessions() {
		MockHttpSession web = signInWeb(clerk);
		MockHttpSession other = signInWeb(clerk);
		String otherSid = sid(other);
		String token = signIn(clerk);
		assertEquals(200, get("/api/v1/me").token(token).send().status());

		ApiResponse changed = post(PASSWORD).webSession(web).json(body(HealdanFixtures.PASSWORD, NEW)).send();

		assertEquals(changed.toString(), 204, changed.status());
		assertEquals(401, get("/api/v1/me").token(token).send().status());
		assertFalse(SessionManager.get().isOpen(otherSid));
		assertTrue(SessionManager.get().isOpen(sid(web)));
	}

	@Test
	public void testNotWithAToken() {
		String token = signIn(clerk);

		ApiResponse refused = post(PASSWORD).token(token).json(body(HealdanFixtures.PASSWORD, NEW)).send();

		assertEquals(refused.toString(), 403, refused.status());
		assertEquals("web-session-only", refused.code());
		assertTrue(HealdanThrottle.isPassword("clerk", HealdanFixtures.PASSWORD));
	}

	@Test
	public void testBothRequired() {
		MockHttpSession web = signInWeb(clerk);

		ApiResponse refused = post(PASSWORD).webSession(web).json(body("", null)).send();

		assertEquals(refused.toString(), 422, refused.status());
		assertEquals("validation", refused.code());
		assertEquals(List.of("currentPassword:required", "newPassword:required"), fields(refused));
	}

	@Test
	public void testABodyThatIsntThePasswordsIsABadRequest() {
		MockHttpSession web = signInWeb(clerk);

		ApiResponse refused = post(PASSWORD).webSession(web)
				.json(Map.of("currentPassword", HealdanFixtures.PASSWORD, "password", NEW)).send();

		assertEquals(refused.toString(), 400, refused.status());
		assertTrue(HealdanThrottle.isPassword("clerk", HealdanFixtures.PASSWORD));
	}

	@Test
	public void testAWrongCurrentPasswordCountsAsAFailedSignIn() {
		MockHttpSession web = signInWeb(clerk);

		// The sign-in throttle's limit is five in a row (the throttle-signin seed)
		for (int i = 0; i < 5; i++) {
			ApiResponse wrong = post(PASSWORD).webSession(web).json(body("Not-My-Pass1!x", NEW)).send();
			assertEquals(wrong.toString(), 422, wrong.status());
			assertEquals(List.of("currentPassword:wrong"), fields(wrong));
			assertEquals(OwnPasswordResource.WRONG, wrong.json().path("fields").path(0).path("detail").textValue());
		}

		// Blocked now, the right password too, here and at sign-in; the page stays signed in
		ApiResponse blocked = post(PASSWORD).webSession(web).json(body(HealdanFixtures.PASSWORD, NEW)).send();
		assertEquals(blocked.toString(), 429, blocked.status());
		assertEquals("too-many-attempts", blocked.code());
		assertFalse(signsIn("clerk", HealdanFixtures.PASSWORD));
		assertTrue(HealdanThrottle.isPassword("clerk", HealdanFixtures.PASSWORD));
		assertEquals(200, get("/api/v1/me").webSession(web).send().status());
	}

	@Test
	public void testAWeakPasswordNamesEachRuleItBreaks() {
		MockHttpSession web = signInWeb(clerk);

		ApiResponse weak = post(PASSWORD).webSession(web).json(body(HealdanFixtures.PASSWORD, "abc")).send();

		assertEquals(weak.toString(), 422, weak.status());
		List<String> fields = fields(weak);
		assertFalse(fields.isEmpty());
		for (String field : fields)
			assertEquals("newPassword:weak", field);
		for (JsonNode field : weak.json().path("fields"))
			assertFalse(field.path("detail").textValue().isBlank());
		assertTrue(HealdanThrottle.isPassword("clerk", HealdanFixtures.PASSWORD));
	}

	@Test
	public void testAPasswordUsedBefore() {
		MockHttpSession web = signInWeb(clerk);
		assertEquals(204, post(PASSWORD).webSession(web).json(body(HealdanFixtures.PASSWORD, NEW)).send().status());

		ApiResponse again = post(PASSWORD).webSession(web).json(body(NEW, HealdanFixtures.PASSWORD)).send();

		assertEquals(again.toString(), 422, again.status());
		assertEquals(List.of("newPassword:used-before"), fields(again));
		String detail = again.json().path("fields").path(0).path("detail").textValue();
		assertTrue(detail, detail.startsWith("You used this password before, on "));
		assertTrue(HealdanThrottle.isPassword("clerk", NEW));
	}

	@Test
	public void testAProviderAccountChangesItsPasswordAtTheProvider() {
		MockHttpSession web = signInWeb(clerk);
		jdbc().update("update ld_user set ld_source = ? where ld_id = ?", UserSource.OIDC.ordinal(), clerk.getId());
		UserDAO.get().evict(clerk.getId());

		ApiResponse refused = post(PASSWORD).webSession(web).json(body(HealdanFixtures.PASSWORD, NEW)).send();

		assertEquals(refused.toString(), 409, refused.status());
		assertEquals("refused", refused.code());
		assertEquals(OwnPasswordResource.PROVIDER_ACCOUNT, refused.json().path("detail").textValue());
		assertFalse(get("/api/v1/me").webSession(web).send().json().path("hasPassword").booleanValue());
	}

	@Test
	public void testMeSaysWhetherTheAccountHasAPassword() {
		JsonNode me = get("/api/v1/me").webSession(signInWeb(clerk)).send().json();

		assertNotNull(me.get("hasPassword"));
		assertTrue(me.path("hasPassword").booleanValue());
	}

	@Test
	public void testTheUsedBeforeSentence() {
		assertEquals("You've used this password before. Choose one you haven't used.",
				OwnPasswordResource.usedBefore(null));
	}

	/** Whether CE's sign-in chain lets the account in, from another address */
	private static boolean signsIn(String username, String password) {
		try {
			return SessionManager.get().newSession(username, password, new Client("web", "10.9.8.7", "elsewhere")) != null;
		} catch (AuthenticationException e) {
			return false;
		}
	}

	private static Map<String, Object> body(String current, String next) {
		Map<String, Object> body = new LinkedHashMap<>();
		body.put("currentPassword", current);
		body.put("newPassword", next);
		return body;
	}

	/** Each field refusal as {@code field:code}, in the answer's order */
	private static List<String> fields(ApiResponse response) {
		List<String> fields = new ArrayList<>();
		for (JsonNode field : response.json().path("fields"))
			fields.add(field.path("field").textValue() + ":" + field.path("code").textValue());
		return fields;
	}
}
