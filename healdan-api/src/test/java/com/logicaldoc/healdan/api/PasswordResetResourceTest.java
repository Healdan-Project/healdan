// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.Test;
import org.springframework.mock.web.MockHttpSession;

import com.logicaldoc.core.communication.EMail;
import com.logicaldoc.core.security.HealdanThrottle;
import com.logicaldoc.core.security.SessionManager;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.core.security.user.UserDAO;
import com.logicaldoc.core.security.user.UserSource;
import com.logicaldoc.healdan.signin.PasswordResetTestHooks;
import com.logicaldoc.healdan.signin.PasswordResets;
import com.logicaldoc.healdan.signin.SignInTestHooks;
import com.logicaldoc.healdan.support.HealdanFixtures;
import com.logicaldoc.util.config.ContextProperties;
import com.logicaldoc.util.plugin.PluginException;
import com.logicaldoc.util.spring.Context;

/**
 * {@code /v1/password-reset}: asking for a link, checking it and choosing a
 * new password with it (sign-in page spec sections 6.3, 8.1 and 9).
 */
public class PasswordResetResourceTest extends ApiTestCase {

	private static final String BASE = "/api/v1/password-reset";

	private static final String EXPIRED = "A link to choose a new password works once, within 15 minutes of being sent. Ask for another.";

	/** A password the install's default rules take, and the fixtures' isn't */
	private static final String NEW = "Pw9#Hlt-Qd4zR";

	private static final List<String> KEYS = List.of("server.url", "default.smtp.host", "default.smtp.sender",
			"smtp.nosend", "default.gui.lostpassword.show");

	private final List<EMail> emails = new CopyOnWriteArrayList<>();

	private final Map<String, String> saved = new HashMap<>();

	private User clerk;

	@Override
	public void setUp() throws IOException, SQLException, PluginException {
		super.setUp();
		for (String key : KEYS)
			saved.put(key, config().getProperty(key));
		config().setProperty("smtp.nosend", "false");
		config().setProperty("server.url", "https://healdan.example");
		config().setProperty("default.smtp.host", "smtp.healdan.example");
		config().setProperty("default.smtp.sender", "office@healdan.example");
		SignInTestHooks.captureEmails(emails);
		try {
			clerk = fx.user("clerk");
		} catch (Exception e) {
			throw new IllegalStateException(e);
		}
	}

	@Override
	public void tearDown() throws IOException {
		// The worker first, so a request still on it sends through the captured sender
		PasswordResetTestHooks.reset();
		SignInTestHooks.reset();
		for (Map.Entry<String, String> entry : saved.entrySet())
			if (entry.getValue() == null)
				config().remove(entry.getKey());
			else
				config().setProperty(entry.getKey(), entry.getValue());
		config().write();
		super.tearDown();
	}

	private static ContextProperties config() {
		return Context.get().getConfig();
	}

	private ApiResponse ask(MockHttpSession http, String username) {
		return post(BASE).webSession(http).json(Map.of("username", username)).send();
	}

	private ApiResponse check(MockHttpSession http, String token) {
		return post(BASE + "/check").webSession(http).json(Map.of("token", token)).send();
	}

	private ApiResponse complete(MockHttpSession http, String token, String password) {
		return post(BASE + "/complete").webSession(http).json(Map.of("token", token, "newPassword", password)).send();
	}

	private String linkFor(String username) throws Exception {
		int before = emails.size();
		assertEquals(202, ask(new MockHttpSession(), username).status());
		PasswordResetTestHooks.settle();
		assertEquals(before + 1, emails.size());
		return PasswordResetTestHooks.tokenIn(emails.get(before));
	}

	@Test
	public void testSameAnswerForEveryUsername() throws Exception {
		fx.user("oidc");
		jdbc().update("update ld_user set ld_source = ? where ld_username = 'oidc'", UserSource.OIDC.ordinal());
		fx.user("off");
		jdbc().update("update ld_user set ld_enabled = 0 where ld_username = 'off'");
		MockHttpSession http = new MockHttpSession();

		for (String name : List.of("clerk", "nobody", "oidc", "off")) {
			ApiResponse response = ask(http, name);
			assertEquals(response.toString(), 202, response.status());
			assertEquals(0, response.body().length);
		}
		PasswordResetTestHooks.settle();

		assertEquals(1, emails.size());
		assertEquals("clerk@example.com", emails.get(0).getRecipients().iterator().next().getAddress());
		assertNull(sid(http));
	}

	@Test
	public void testCheckNamesTheAccount() throws Exception {
		String token = linkFor("clerk");

		ApiResponse response = check(new MockHttpSession(), token);

		assertEquals(response.toString(), 200, response.status());
		assertEquals("clerk", response.json().path("username").textValue());
		assertEquals(1, response.json().size());
		// Checking uses nothing
		assertEquals(200, check(new MockHttpSession(), token).status());

		ApiResponse unknown = check(new MockHttpSession(), "A".repeat(43));
		assertEquals(unknown.toString(), 410, unknown.status());
		assertEquals("link-expired", unknown.code());
		assertEquals(EXPIRED, unknown.json().path("detail").textValue());
	}

	@Test
	public void testCompleteSignsInFromAnotherBrowser() throws Exception {
		String token = linkFor("clerk");
		MockHttpSession elsewhere = new MockHttpSession();

		ApiResponse response = complete(elsewhere, token, NEW);

		assertEquals(response.toString(), 200, response.status());
		assertEquals("/app/", response.json().path("landing").textValue());
		assertEquals(1, response.json().size());
		assertTrue(HealdanThrottle.isPassword("clerk", NEW));
		String sid = sid(elsewhere);
		assertNotNull(sid);
		assertTrue(SessionManager.get().isOpen(sid));
		assertEquals(200, get("/api/v1/me").webSession(elsewhere).send().status());

		ApiResponse again = complete(new MockHttpSession(), token, "Another-Pw7#Kq-Zm");
		assertEquals(again.toString(), 410, again.status());
		assertEquals("link-expired", again.code());
		assertEquals(EXPIRED, again.json().path("detail").textValue());
		assertEquals(410, check(new MockHttpSession(), token).status());
	}

	@Test
	public void testAWeakPasswordLeavesTheLinkUsable() throws Exception {
		String token = linkFor("clerk");
		MockHttpSession http = new MockHttpSession();

		ApiResponse weak = complete(http, token, "abc");
		assertEquals(weak.toString(), 422, weak.status());
		assertFalse(weak.json().path("fields").isEmpty());
		for (var field : weak.json().path("fields")) {
			assertEquals("newPassword", field.path("field").textValue());
			assertEquals("weak", field.path("code").textValue());
		}
		ApiResponse same = complete(http, token, HealdanFixtures.PASSWORD);
		assertEquals(same.toString(), 422, same.status());
		assertEquals("used-before", same.json().path("fields").path(0).path("code").textValue());
		assertNull(sid(http));
		assertTrue(HealdanThrottle.isPassword("clerk", HealdanFixtures.PASSWORD));
		assertEquals(200, check(http, token).status());

		ApiResponse good = complete(http, token, NEW);
		assertEquals(good.toString(), 200, good.status());
		assertNotNull(sid(http));
	}

	@Test
	public void testADisabledAccountsLinkIsExpiredAndChangesNothing() throws Exception {
		expireAfter("ld_enabled = 0", false);
	}

	@Test
	public void testAProviderAccountsLinkIsExpiredAndChangesNothing() throws Exception {
		expireAfter("ld_source = " + UserSource.OIDC.ordinal(), true);
	}

	private void expireAfter(String update, boolean tokenStillWorks) throws Exception {
		String device = signIn(clerk);
		String token = linkFor("clerk");
		jdbc().update("update ld_user set " + update + " where ld_id = ?", clerk.getId());
		UserDAO.get().evict(User.class, clerk.getId());
		MockHttpSession http = new MockHttpSession();

		ApiResponse checked = check(http, token);
		assertEquals(checked.toString(), 410, checked.status());
		assertEquals("link-expired", checked.code());
		ApiResponse completed = complete(http, token, NEW);
		assertEquals(completed.toString(), 410, completed.status());
		assertEquals("link-expired", completed.code());
		assertEquals(EXPIRED, completed.json().path("detail").textValue());

		assertNull(sid(http));
		assertTrue(HealdanThrottle.isPassword("clerk", HealdanFixtures.PASSWORD));
		assertFalse(HealdanThrottle.isPassword("clerk", NEW));
		// A disabled account's token is refused anyway; the other keeps working, as nothing was changed
		if (tokenStillWorks)
			assertEquals(200, get("/api/v1/me").token(device).send().status());
	}

	@Test
	public void testOneAddressAsksTenTimesIn15Minutes() throws Exception {
		for (int i = 0; i < PasswordResets.MAX_PER_ADDRESS; i++)
			assertEquals(202, post(BASE).webSession(new MockHttpSession()).remote("10.1.2.3")
					.json(Map.of("username", "nobody" + i)).send().status());

		ApiResponse more = post(BASE).webSession(new MockHttpSession()).remote("10.1.2.3")
				.json(Map.of("username", "clerk")).send();
		assertEquals(more.toString(), 429, more.status());
		assertEquals("too-many-attempts", more.code());
		PasswordResetTestHooks.settle();
		assertTrue(emails.isEmpty());

		// Another address asks on, and the window passes
		assertEquals(202, post(BASE).webSession(new MockHttpSession()).remote("10.1.2.4")
				.json(Map.of("username", "nobody")).send().status());
		PasswordResetTestHooks.passTime(PasswordResets.ADDRESS_WINDOW.plusSeconds(1));
		assertEquals(202, post(BASE).webSession(new MockHttpSession()).remote("10.1.2.3")
				.json(Map.of("username", "nobody")).send().status());
	}

	@Test
	public void testTheChangeIsRecordedWithTheRequestsAddress() throws Exception {
		String token = linkFor("clerk");

		assertEquals(200, post(BASE + "/complete").webSession(new MockHttpSession()).remote("10.9.8.7")
				.json(Map.of("token", token, "newPassword", NEW)).send().status());

		assertEquals("10.9.8.7", jdbc().queryForObject("select ld_ip from ld_user_history where ld_userid = ? "
				+ "and ld_event = 'event.user.passwordchanged' order by ld_id desc limit 1", String.class,
				clerk.getId()));
	}

	@Test
	public void testRequiredMembers() {
		MockHttpSession http = new MockHttpSession();

		ApiResponse response = post(BASE + "/complete").webSession(http).json(Map.of("token", "")).send();

		assertEquals(response.toString(), 422, response.status());
		assertEquals("validation", response.code());
		assertEquals(2, response.json().path("fields").size());
		assertEquals(422, post(BASE).webSession(http).json(Map.of("username", " ")).send().status());
		assertEquals(422, post(BASE + "/check").webSession(http).json(Map.of("token", "")).send().status());
	}

	@Test
	public void testCompleteLiftsABlockAndRevokesTokens() throws Exception {
		String device = signIn(clerk);
		assertEquals(200, get("/api/v1/me").token(device).send().status());
		String token = linkFor("clerk");
		MockHttpSession http = new MockHttpSession();
		for (int i = 0; i < 5; i++)
			assertEquals(401, post("/api/v1/session").webSession(http)
					.json(Map.of("username", "clerk", "password", "Not-the-password-" + i)).send().status());
		assertEquals(429, post("/api/v1/session").webSession(http)
				.json(Map.of("username", "clerk", "password", HealdanFixtures.PASSWORD)).send().status());

		ApiResponse response = complete(http, token, NEW);

		assertEquals(response.toString(), 200, response.status());
		assertNotNull(sid(http));
		assertEquals(401, get("/api/v1/me").token(device).send().status());
	}

	@Test
	public void testABlockedAddressIsRefusedBeforeAnythingChanges() throws Exception {
		String token = linkFor("clerk");
		// Failed sign-ins from one address block it, whichever accounts they named
		int max = config().getInt("throttle.ip.max", 0);
		assertTrue(max > 0);
		for (int i = 0; i < max; i++)
			assertEquals(401, post("/api/v1/session").webSession(new MockHttpSession())
					.json(Map.of("username", "nobody" + i, "password", "Not-the-password-1")).send().status());
		MockHttpSession http = new MockHttpSession();

		ApiResponse response = complete(http, token, NEW);

		assertEquals(response.toString(), 429, response.status());
		assertEquals("too-many-attempts", response.code());
		assertEquals("Too many failed sign-ins. Try again in 15 minutes.", response.json().path("detail").textValue());
		assertNull(sid(http));
		assertTrue(HealdanThrottle.isPassword("clerk", HealdanFixtures.PASSWORD));
		assertFalse(HealdanThrottle.isPassword("clerk", NEW));
		// The link wasn't used
		assertEquals(200, check(new MockHttpSession(), token).status());
	}

	@Test
	public void testForgotPasswordOffered() {
		assertTrue(get("/api/v1/server").send().json().path("forgotPassword").booleanValue());

		config().setProperty("default.gui.lostpassword.show", "false");
		assertFalse(get("/api/v1/server").send().json().path("forgotPassword").booleanValue());
		config().setProperty("default.gui.lostpassword.show", "true");
		assertTrue(get("/api/v1/server").send().json().path("forgotPassword").booleanValue());

		config().remove("server.url");
		assertFalse(get("/api/v1/server").send().json().path("forgotPassword").booleanValue());
	}

	@Test
	public void testRefusesTokensAndOtherSites() throws Exception {
		Map<String, Map<String, String>> routes = Map.of(BASE, Map.of("username", "clerk"), BASE + "/check",
				Map.of("token", "A".repeat(43)), BASE + "/complete",
				Map.of("token", "A".repeat(43), "newPassword", NEW));
		for (Map.Entry<String, Map<String, String>> route : routes.entrySet()) {
			MockHttpSession http = new MockHttpSession();

			ApiResponse bearer = post(route.getKey()).webSession(http).header("Authorization", "Bearer hd_whatever")
					.json(route.getValue()).send();
			assertEquals(route.getKey() + " " + bearer, 403, bearer.status());
			assertEquals("web-session-only", bearer.code());

			ApiResponse other = post(route.getKey()).session(http).header("Sec-Fetch-Site", "cross-site")
					.header("X-Healdan-Client", "web").json(route.getValue()).send();
			assertEquals(route.getKey() + " " + other, 403, other.status());
			assertEquals("web-session-refused", other.code());
			assertNull(sid(http));
		}
		PasswordResetTestHooks.settle();
		assertTrue(emails.isEmpty());
	}
}
