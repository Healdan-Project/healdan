// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.Map;

import org.junit.Before;
import org.junit.Test;
import org.springframework.mock.web.MockHttpSession;

import com.logicaldoc.core.security.HealdanThrottle;
import com.logicaldoc.core.security.SessionManager;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.core.security.user.UserDAO;
import com.logicaldoc.core.security.user.UserEvent;
import com.logicaldoc.core.security.user.UserSource;
import com.logicaldoc.healdan.support.HealdanFixtures;

/**
 * {@code POST /v1/session/password}: the forced change of a password that
 * has to change, which signs the person in (sign-in page spec sections 6.2
 * and 8.1).
 */
public class PasswordAtSignInTest extends ApiTestCase {

	private static final String PATH = "/api/v1/session/password";

	/** A password the install's default rules take, and the fixtures' isn't */
	private static final String NEW = "Pw9#Hlt-Qd4zR";

	private static final String WRONG = "The username or password is wrong.";

	private User clerk;

	@Before
	public void createClerk() throws Exception {
		clerk = fx.user("clerk");
		expire(clerk);
	}

	private void expire(User user) {
		jdbc().update("update ld_user set ld_passwordexpired = 1 where ld_id = ?", user.getId());
		UserDAO.get().evict(User.class, user.getId());
	}

	private ApiResponse change(MockHttpSession http, String username, String current, String next) {
		return post(PATH).webSession(http)
				.json(Map.of("username", username, "currentPassword", current, "newPassword", next)).send();
	}

	@Test
	public void testChangesAndSignsIn() {
		MockHttpSession http = new MockHttpSession();

		ApiResponse response = change(http, "clerk", HealdanFixtures.PASSWORD, NEW);

		assertEquals(response.toString(), 200, response.status());
		assertEquals("/app/", response.json().path("landing").textValue());
		assertEquals(1, response.json().size());
		assertTrue(HealdanThrottle.isPassword("clerk", NEW));
		assertEquals(0, (int) jdbc().queryForObject("select ld_passwordexpired from ld_user where ld_id = ?",
				Integer.class, clerk.getId()));
		assertEquals(1, (int) jdbc().queryForObject(
				"select count(*) from ld_user_history where ld_userid = ? and ld_event = ? and ld_deleted = 0",
				Integer.class, clerk.getId(), UserEvent.PASSWORDCHANGED.toString()));
		String sid = sid(http);
		assertNotNull(sid);
		assertTrue(SessionManager.get().isOpen(sid));
		assertEquals(200, get("/api/v1/me").webSession(http).send().status());
	}

	@Test
	public void testWrongCurrentIsCountedAndBlocks() {
		MockHttpSession http = new MockHttpSession();
		for (int i = 0; i < 5; i++) {
			ApiResponse wrong = change(http, "clerk", "Not-the-password-" + i, NEW);
			assertEquals(wrong.toString(), 401, wrong.status());
			assertEquals("sign-in-failed", wrong.code());
			assertEquals(WRONG, wrong.json().path("detail").textValue());
		}

		ApiResponse blocked = change(http, "clerk", HealdanFixtures.PASSWORD, NEW);

		assertEquals(blocked.toString(), 429, blocked.status());
		assertEquals("too-many-attempts", blocked.code());
		assertNull(sid(http));
		assertTrue(HealdanThrottle.isPassword("clerk", HealdanFixtures.PASSWORD));
	}

	@Test
	public void testRefusesAPasswordThatNeedntChange() {
		User other = null;
		try {
			other = fx.user("other");
		} catch (Exception e) {
			throw new IllegalStateException(e);
		}
		MockHttpSession http = new MockHttpSession();

		ApiResponse response = change(http, other.getUsername(), HealdanFixtures.PASSWORD, NEW);

		assertEquals(response.toString(), 409, response.status());
		assertEquals("refused", response.code());
		assertEquals("Your password doesn't have to change. Sign in with it.",
				response.json().path("detail").textValue());
		assertTrue(HealdanThrottle.isPassword("other", HealdanFixtures.PASSWORD));
		assertNull(sid(http));
	}

	@Test
	public void testRulesAndHistoryRefusals() {
		MockHttpSession http = new MockHttpSession();

		ApiResponse weak = change(http, "clerk", HealdanFixtures.PASSWORD, "abc");
		assertEquals(weak.toString(), 422, weak.status());
		assertFalse(weak.json().path("fields").isEmpty());
		for (var field : weak.json().path("fields")) {
			assertEquals("newPassword", field.path("field").textValue());
			assertEquals("weak", field.path("code").textValue());
		}

		ApiResponse again = change(http, "clerk", HealdanFixtures.PASSWORD, HealdanFixtures.PASSWORD);
		assertEquals(again.toString(), 422, again.status());
		assertEquals("used-before", again.json().path("fields").path(0).path("code").textValue());

		assertNull(sid(http));
		assertTrue(HealdanThrottle.isPassword("clerk", HealdanFixtures.PASSWORD));
	}

	@Test
	public void testRequiredMembers() {
		MockHttpSession http = new MockHttpSession();

		ApiResponse response = post(PATH).webSession(http).json(Map.of("username", " ")).send();

		assertEquals(response.toString(), 422, response.status());
		assertEquals("validation", response.code());
		assertEquals(3, response.json().path("fields").size());
	}

	@Test
	public void testRefusesImpersonationAndProviderAccounts() throws Exception {
		fx.user("admin2");
		MockHttpSession http = new MockHttpSession();
		ApiResponse impersonation = change(http, "admin2>clerk", HealdanFixtures.PASSWORD, NEW);
		assertEquals(impersonation.toString(), 401, impersonation.status());
		assertEquals("sign-in-failed", impersonation.code());

		jdbc().update("update ld_user set ld_source = ? where ld_id = ?", UserSource.OIDC.ordinal(), clerk.getId());
		UserDAO.get().evict(User.class, clerk.getId());
		ApiResponse provider = change(http, "clerk", HealdanFixtures.PASSWORD, NEW);
		assertEquals(provider.toString(), 401, provider.status());
		assertEquals("sign-in-failed", provider.code());
		assertEquals(WRONG, provider.json().path("detail").textValue());
		assertNull(sid(http));
	}

	@Test
	public void testRevokesDeviceTokens() {
		jdbc().update("update ld_user set ld_passwordexpired = 0 where ld_id = ?", clerk.getId());
		UserDAO.get().evict(User.class, clerk.getId());
		String token = signIn(clerk);
		assertEquals(200, get("/api/v1/me").token(token).send().status());
		expire(clerk);

		ApiResponse response = change(new MockHttpSession(), "clerk", HealdanFixtures.PASSWORD, NEW);

		assertEquals(response.toString(), 200, response.status());
		assertEquals(401, get("/api/v1/me").token(token).send().status());
	}

	@Test
	public void testAPaddedUsernameIsTrimmed() throws Exception {
		expire(clerk);
		MockHttpSession http = new MockHttpSession();

		ApiResponse response = change(http, " clerk", HealdanFixtures.PASSWORD, NEW);

		assertEquals(response.toString(), 200, response.status());
		assertEquals("clerk", SessionManager.get().get(sid(http)).getUsername());
	}

	@Test
	public void testADisabledAccountIsRefusedBeforeItsPasswordChanges() {
		jdbc().update("update ld_user set ld_enabled = 0 where ld_id = ?", clerk.getId());
		UserDAO.get().evict(User.class, clerk.getId());
		MockHttpSession http = new MockHttpSession();

		ApiResponse response = change(http, "clerk", HealdanFixtures.PASSWORD, NEW);

		assertEquals(response.toString(), 403, response.status());
		assertEquals("account-refused", response.code());
		assertEquals(SessionResource.ACCOUNT_REFUSED, response.json().path("detail").textValue());
		assertTrue(HealdanThrottle.isPassword("clerk", HealdanFixtures.PASSWORD));
		assertEquals(0, (int) jdbc().queryForObject(
				"select count(*) from ld_user_history where ld_userid = ? and ld_event = ? and ld_deleted = 0",
				Integer.class, clerk.getId(), UserEvent.PASSWORDCHANGED.toString()));
		assertNull(sid(http));
	}
}
