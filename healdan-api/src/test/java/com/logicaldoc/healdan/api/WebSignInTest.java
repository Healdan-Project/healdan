// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.Map;

import org.junit.Test;
import org.springframework.mock.web.MockHttpSession;

import com.fasterxml.jackson.databind.JsonNode;
import com.logicaldoc.core.security.SessionManager;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.core.security.user.UserDAO;
import com.logicaldoc.healdan.support.HealdanFixtures;
import com.logicaldoc.util.config.ContextProperties;
import com.logicaldoc.util.spring.Context;

/**
 * {@code POST /v1/session}: the sign-in page signs a person in with a
 * username and password (sign-in page spec sections 6.1 and 8.1).
 */
public class WebSignInTest extends ApiTestCase {

	private static final String SESSION = "/api/v1/session";

	private static final String WRONG = "The username or password is wrong.";

	private static final String REFUSED = "This account can't sign in now. Contact an administrator.";

	private ApiResponse signIn(MockHttpSession http, String username, String password) {
		return post(SESSION).webSession(http).json(Map.of("username", username, "password", password)).send();
	}

	private void assertProblem(ApiResponse response, int status, String code, String detail) {
		assertEquals(response.toString(), status, response.status());
		assertEquals(response.toString(), code, response.code());
		assertEquals(detail, response.json().path("detail").textValue());
	}

	private static ContextProperties config() {
		return Context.get().getConfig();
	}

	private static void restore(String key, String value) {
		if (value == null)
			config().remove(key);
		else
			config().setProperty(key, value);
	}

	@Test
	public void testSignsInAndAnswersThePath() throws Exception {
		fx.user("clerk");
		MockHttpSession http = new MockHttpSession();

		ApiResponse response = signIn(http, "clerk", HealdanFixtures.PASSWORD);

		assertEquals(response.toString(), 200, response.status());
		assertEquals("/app/", response.json().path("landing").textValue());
		assertEquals(1, response.json().size());
		String sid = sid(http);
		assertNotNull(sid);
		assertTrue(SessionManager.get().isOpen(sid));
		assertEquals("clerk", SessionManager.get().get(sid).getUsername());

		ApiResponse me = get("/api/v1/me").webSession(http).send();
		assertEquals(me.toString(), 200, me.status());
	}

	@Test
	public void testLandsOnTheWaitingReturnPath() throws Exception {
		fx.user("clerk");
		MockHttpSession http = new MockHttpSession();
		http.setAttribute("RequestedUrl", "http://localhost:8080/app/matters/998.1?tab=docs");

		ApiResponse response = signIn(http, "clerk", HealdanFixtures.PASSWORD);

		assertEquals(response.toString(), 200, response.status());
		assertEquals("/app/matters/998.1?tab=docs", response.json().path("landing").textValue());
	}

	@Test
	public void testSameWordsForWrongPasswordUnknownUserProviderAndDisabledWithWrongPassword() throws Exception {
		fx.user("clerk");
		User gone = fx.user("gone");
		jdbc().update("update ld_user set ld_enabled = 0 where ld_id = ?", gone.getId());
		UserDAO.get().evict(User.class, gone.getId());
		// Someone who signs in through a provider has no password of their own
		User provided = fx.user("provided");
		jdbc().update("update ld_user set ld_password = '' where ld_id = ?", provided.getId());
		UserDAO.get().evict(User.class, provided.getId());

		ApiResponse[] responses = {
				signIn(new MockHttpSession(), "clerk", "Not-the-password-1"),
				signIn(new MockHttpSession(), "nobody", HealdanFixtures.PASSWORD),
				signIn(new MockHttpSession(), "provided", HealdanFixtures.PASSWORD),
				signIn(new MockHttpSession(), "gone", "Not-the-password-1") };

		for (ApiResponse response : responses) {
			assertProblem(response, 401, "sign-in-failed", WRONG);
			assertEquals(responses[0].text(), response.text());
		}
	}

	@Test
	public void testAccountRefusedOnlyWithTheRightPassword() throws Exception {
		User clerk = fx.user("clerk");
		jdbc().update("update ld_user set ld_enabled = 0 where ld_id = ?", clerk.getId());
		UserDAO.get().evict(User.class, clerk.getId());
		MockHttpSession http = new MockHttpSession();

		assertProblem(signIn(http, "clerk", HealdanFixtures.PASSWORD), 403, "account-refused", REFUSED);
		assertProblem(signIn(http, "clerk", "Not-the-password-1"), 401, "sign-in-failed", WRONG);
		assertNull(sid(http));
	}

	@Test
	public void testMustChangeForTheFlagAndForAge() throws Exception {
		User clerk = fx.user("clerk");
		String detail = "Your password has to change before you can sign in.";
		MockHttpSession http = new MockHttpSession();

		jdbc().update("update ld_user set ld_passwordexpired = 1 where ld_id = ?", clerk.getId());
		UserDAO.get().evict(User.class, clerk.getId());
		assertProblem(signIn(http, "clerk", HealdanFixtures.PASSWORD), 401, "password-must-change", detail);
		assertNull(sid(http));
		// Not for a wrong password
		assertProblem(signIn(http, "clerk", "Not-the-password-1"), 401, "sign-in-failed", WRONG);

		jdbc().update("update ld_user set ld_passwordexpired = 0, ld_passwordexpires = 1, "
				+ "ld_passwordchanged = now() - interval '100 days' where ld_id = ?", clerk.getId());
		UserDAO.get().evict(User.class, clerk.getId());
		assertProblem(signIn(http, "clerk", HealdanFixtures.PASSWORD), 401, "password-must-change", detail);
		assertNull(sid(http));
	}

	@Test
	public void testAPasswordTheRulesNoLongerAcceptMustChangeWhileSignInChecksIt() throws Exception {
		User clerk = fx.user("clerk");
		String detail = "Your password has to change before you can sign in.";
		String size = config().getProperty("default.password.size");
		String check = config().getProperty("default.password.checklogin");
		try {
			// Longer than the account's password, which the rules took when it was set
			config().setProperty("default.password.size", "" + (HealdanFixtures.PASSWORD.length() + 1));
			config().setProperty("default.password.checklogin", "false");
			assertEquals(200, signIn(new MockHttpSession(), "clerk", HealdanFixtures.PASSWORD).status());

			config().setProperty("default.password.checklogin", "true");
			MockHttpSession http = new MockHttpSession();
			assertProblem(signIn(http, "clerk", "Not-the-password-1"), 401, "sign-in-failed", WRONG);
			// More often than the throttle allows a wrong password
			for (int i = 0; i < 6; i++)
				assertProblem(signIn(http, "clerk", HealdanFixtures.PASSWORD), 401, "password-must-change", detail);
			assertNull(sid(http));

			String next = "Quiet-Harbour-Lamp-27";
			ApiResponse changed = post(SESSION + "/password").webSession(http).json(Map.of("username", "clerk",
					"currentPassword", HealdanFixtures.PASSWORD, "newPassword", next)).send();
			assertEquals(changed.toString(), 200, changed.status());
			assertEquals(200, signIn(new MockHttpSession(), "clerk", next).status());
			assertEquals(0, jdbc().queryForObject("select ld_passwordexpired from ld_user where ld_id = ?",
					Integer.class, clerk.getId()).intValue());
		} finally {
			restore("default.password.size", size);
			restore("default.password.checklogin", check);
		}
	}

	@Test
	public void testActingAsAnotherWithAPasswordThatMustChangeIsRefused() throws Exception {
		// POST /v1/session/password refuses a>b, so the change step it would offer could never succeed
		User clerk = fx.user("clerk");
		fx.user("other");
		jdbc().update("update ld_user set ld_passwordexpired = 1 where ld_id = ?", clerk.getId());
		UserDAO.get().evict(User.class, clerk.getId());
		MockHttpSession http = new MockHttpSession();

		assertProblem(signIn(http, "clerk>other", HealdanFixtures.PASSWORD), 403, "account-refused", REFUSED);
		assertProblem(signIn(http, "clerk>other", "Not-the-password-1"), 401, "sign-in-failed", WRONG);
		assertNull(sid(http));
	}

	@Test
	public void testThrottleCountsAndBlocks() throws Exception {
		fx.user("clerk");
		MockHttpSession http = new MockHttpSession();
		for (int i = 0; i < 5; i++)
			assertEquals("sign-in-failed", signIn(http, "clerk", "Not-the-password-" + i).code());

		assertProblem(signIn(http, "clerk", HealdanFixtures.PASSWORD), 429, "too-many-attempts",
				"Too many failed sign-ins. Try again in 15 minutes.");
		assertNull(sid(http));
	}

	@Test
	public void testRefusesTokensAndOtherSites() throws Exception {
		fx.user("clerk");
		MockHttpSession http = new MockHttpSession();
		Map<String, String> body = Map.of("username", "clerk", "password", HealdanFixtures.PASSWORD);

		ApiResponse bearer = post(SESSION).webSession(http).header("Authorization", "Bearer hd_whatever").json(body)
				.send();
		assertEquals(bearer.toString(), 403, bearer.status());
		assertEquals("web-session-only", bearer.code());

		ApiResponse other = post(SESSION).session(http).header("Sec-Fetch-Site", "cross-site")
				.header("X-Healdan-Client", "web").json(body).send();
		assertEquals(other.toString(), 403, other.status());
		assertEquals("web-session-refused", other.code());
		assertNull(sid(http));
	}

	@Test
	public void testASecondSignInClosesTheFirst() throws Exception {
		fx.user("clerk");
		MockHttpSession http = new MockHttpSession();
		assertEquals(200, signIn(http, "clerk", HealdanFixtures.PASSWORD).status());
		String first = sid(http);

		assertEquals(200, signIn(http, "clerk", HealdanFixtures.PASSWORD).status());

		assertNotEquals(first, sid(http));
		assertFalse(SessionManager.get().isOpen(first));
		assertTrue(SessionManager.get().isOpen(sid(http)));
	}

	@Test
	public void testMissingFields() throws Exception {
		MockHttpSession http = new MockHttpSession();

		ApiResponse response = post(SESSION).webSession(http).json(Map.of("username", " ")).send();

		assertEquals(response.toString(), 422, response.status());
		assertEquals("validation", response.code());
		JsonNode fields = response.json().path("fields");
		assertEquals(2, fields.size());
		for (JsonNode field : fields)
			assertEquals("required", field.path("code").textValue());
	}

	@Test
	public void testAStraySpaceIsTrimmed() throws Exception {
		fx.user("clerk");
		for (String typed : new String[] { "clerk ", " clerk" }) {
			MockHttpSession http = new MockHttpSession();

			ApiResponse response = signIn(http, typed, HealdanFixtures.PASSWORD);

			assertEquals(response.toString(), 200, response.status());
			assertEquals("clerk", SessionManager.get().get(sid(http)).getUsername());
		}
	}

	@Test
	public void testMalformedImpersonationIsSignInFailed() throws Exception {
		fx.user("clerk");
		for (String typed : new String[] { "x>", ">", ">clerk", "a>b>c", "clerk> clerk", "clerk >clerk" }) {
			MockHttpSession http = new MockHttpSession();

			ApiResponse response = signIn(http, typed, HealdanFixtures.PASSWORD);

			assertProblem(response, 401, "sign-in-failed", WRONG);
			assertNull(typed, sid(http));
		}
	}

	@Test
	public void testImpersonatingNobodyIsAnsweredAsImpersonatingSomeoneNotAllowed() throws Exception {
		// clerk1 and clerk2 may impersonate nobody; other is an account neither may act as
		fx.user("clerk1");
		fx.user("clerk2");
		fx.user("other");

		for (int i = 0; i < 5; i++) {
			MockHttpSession missingHttp = new MockHttpSession();
			MockHttpSession thereHttp = new MockHttpSession();
			ApiResponse missing = signIn(missingHttp, "clerk1>nobody", HealdanFixtures.PASSWORD);
			ApiResponse there = signIn(thereHttp, "clerk2>other", HealdanFixtures.PASSWORD);

			assertEquals(there.toString(), there.status(), missing.status());
			assertEquals(there.toString(), there.code(), missing.code());
			assertEquals(there.text(), missing.text());
			assertNull(sid(missingHttp));
			assertNull(sid(thereHttp));
		}
		// Counted, or not, alike
		assertEquals(signIn(new MockHttpSession(), "clerk2", HealdanFixtures.PASSWORD).status(),
				signIn(new MockHttpSession(), "clerk1", HealdanFixtures.PASSWORD).status());
	}

	@Test
	public void testABlockedImpersonatorHearsTheBlockWhoeverItNames() throws Exception {
		fx.user("probe");
		fx.user("clerk");
		for (int i = 0; i < 5; i++)
			assertEquals("sign-in-failed", signIn(new MockHttpSession(), "probe", "Not-the-password-" + i).code());

		for (String typed : new String[] { "probe>clerk", "probe>nobody" }) {
			MockHttpSession http = new MockHttpSession();
			assertProblem(signIn(http, typed, HealdanFixtures.PASSWORD), 429, "too-many-attempts",
					"Too many failed sign-ins. Try again in 15 minutes.");
			assertProblem(signIn(http, typed, "Not-the-password-9"), 429, "too-many-attempts",
					"Too many failed sign-ins. Try again in 15 minutes.");
			assertNull(typed, sid(http));
		}
	}

	@Test
	public void testImpersonatingNobodyCountsAsImpersonatingSomeone() throws Exception {
		fx.user("probe1");
		fx.user("probe2");
		fx.user("clerk");
		for (int i = 0; i < 5; i++) {
			assertProblem(signIn(new MockHttpSession(), "probe1>nobody", "Not-the-password-" + i), 401,
					"sign-in-failed", WRONG);
			assertProblem(signIn(new MockHttpSession(), "probe2>clerk", "Not-the-password-" + i), 401,
					"sign-in-failed", WRONG);
		}

		for (String blocked : new String[] { "probe1", "probe2" })
			assertProblem(signIn(new MockHttpSession(), blocked, HealdanFixtures.PASSWORD), 429, "too-many-attempts",
					"Too many failed sign-ins. Try again in 15 minutes.");
	}
}
