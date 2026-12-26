// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.ToIntFunction;

import org.junit.Before;
import org.junit.Test;
import org.springframework.mock.web.MockHttpSession;

import com.logicaldoc.core.security.HealdanKeys;
import com.logicaldoc.core.security.HealdanThrottle;
import com.logicaldoc.core.security.SessionManager;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.core.security.user.UserDAO;
import com.logicaldoc.core.security.user.UserSource;
import com.logicaldoc.healdan.support.HealdanFixtures;
import com.logicaldoc.healdan.support.SlowHashes;
import com.logicaldoc.util.config.ContextProperties;
import com.logicaldoc.util.encryption.PasswordEncoder;
import com.logicaldoc.util.spring.Context;

/**
 * Refusing a password costs one slow hash on every route that checks one,
 * whoever it's for, so the time a refusal takes doesn't tell which usernames
 * exist, nor what state an account is in.
 */
public class RefusalCostTest extends ApiTestCase {

	private static final String WRONG = "Not-the-password-1";

	private static final String CHECK_LOGIN = "default.password.checklogin";

	/** What each username is */
	private static final Map<String, String> ACCOUNTS = new LinkedHashMap<>();

	static {
		String old = "ld_password = '" + HealdanKeys.hash(HealdanFixtures.PASSWORD) + "'";
		ACCOUNTS.put("nobody", null);
		ACCOUNTS.put("current", "ld_enabled = 1");
		ACCOUNTS.put("old", old);
		ACCOUNTS.put("provider", "ld_password = null, ld_source = " + UserSource.OIDC.ordinal());
		ACCOUNTS.put("expired", "ld_passwordexpired = 1");
		ACCOUNTS.put("oldexpired", "ld_passwordexpired = 1, " + old);
		ACCOUNTS.put("disabled", "ld_enabled = 0");
		ACCOUNTS.put("olddisabled", "ld_enabled = 0, " + old);
	}

	@Before
	public void makeAccounts() throws Exception {
		for (Map.Entry<String, String> account : ACCOUNTS.entrySet())
			if (account.getValue() != null) {
				User user = fx.user(account.getKey());
				jdbc().update("update ld_user set " + account.getValue() + " where ld_id = ?", user.getId());
				UserDAO.get().evict(User.class, user.getId());
			}
	}

	/** Each account's hashes, as a map, so that a failure shows them all */
	private static void assertOneEach(ToIntFunction<String> hashes) {
		Map<String, Integer> made = new LinkedHashMap<>();
		Map<String, Integer> one = new LinkedHashMap<>();
		// The first check of all hashes a password nobody has, once for the life of the server
		HealdanThrottle.isPassword("nobody", WRONG);
		for (String username : ACCOUNTS.keySet()) {
			made.put(username, hashes.applyAsInt(username));
			one.put(username, 1);
		}
		assertEquals(one, made);
	}

	private static void assertRefused(ApiResponse response) {
		assertEquals(response.toString(), 401, response.status());
		assertEquals("sign-in-failed", response.code());
	}

	@Test
	public void testTheSignInPage() {
		try (SlowHashes hashes = new SlowHashes()) {
			assertOneEach(username -> hashes.of(() -> assertRefused(post("/api/v1/session")
					.webSession(new MockHttpSession()).json(Map.of("username", username, "password", WRONG)).send())));
		}
	}

	@Test
	public void testADeviceTokensSignIn() {
		try (SlowHashes hashes = new SlowHashes()) {
			assertOneEach(username -> hashes.of(() -> assertRefused(post("/api/v1/auth/tokens")
					.json(Map.of("username", username, "password", WRONG, "name", "Laptop")).send())));
		}
	}

	@Test
	public void testTheForcedChange() {
		try (SlowHashes hashes = new SlowHashes()) {
			assertOneEach(username -> hashes.of(() -> assertRefused(post("/api/v1/session/password")
					.webSession(new MockHttpSession()).json(Map.of("username", username, "currentPassword", WRONG,
							"newPassword", "Pw9#Hlt-Qd4zR"))
					.send())));
		}
	}

	// The reset link's route and Change Password ask this one
	@Test
	public void testTheThrottlesOwnCheck() {
		try (SlowHashes hashes = new SlowHashes()) {
			assertOneEach(username -> hashes.of(() -> HealdanThrottle.isPassword(username, WRONG)));
		}
	}

	// A device token's sign-in answers the right password of a disabled account as it does a wrong one
	@Test
	public void testARightPasswordOfADisabledAccountCostsNoLess() {
		try (SlowHashes hashes = new SlowHashes()) {
			HealdanThrottle.isPassword("nobody", WRONG);
			for (String username : new String[] { "disabled", "olddisabled" })
				assertEquals(username, 1, hashes.of(() -> assertRefused(post("/api/v1/auth/tokens")
						.json(Map.of("username", username, "password", HealdanFixtures.PASSWORD, "name", "Laptop"))
						.send())));
		}
	}

	// The new hash an old one gets takes the place of the hash of nobody's
	@Test
	public void testANewHashForAnOldOneCostsNoMore() {
		try (SlowHashes hashes = new SlowHashes()) {
			HealdanThrottle.isPassword("nobody", WRONG);
			for (String username : new String[] { "current", "old" })
				assertEquals(username, 1, hashes.of(() -> assertEquals(200, post("/api/v1/session")
						.webSession(new MockHttpSession())
						.json(Map.of("username", username, "password", HealdanFixtures.PASSWORD)).send().status())));
		}
		String stored = jdbc().queryForObject("select ld_password from ld_user where ld_username = 'old'", String.class);
		assertTrue(PasswordEncoder.matches(HealdanFixtures.PASSWORD, stored));
		assertFalse(PasswordEncoder.needsUpgrade(stored));
	}

	// Every sign-in takes this lock, a device token's too, so a slow hash under it holds everyone else up
	@Test
	public void testNoSlowHashIsMadeUnderTheSignInLock() {
		ContextProperties config = Context.get().getConfig();
		String check = config.getProperty(CHECK_LOGIN);
		try (SlowHashes hashes = new SlowHashes()) {
			config.setProperty(CHECK_LOGIN, "true");
			for (String password : new String[] { WRONG, HealdanFixtures.PASSWORD })
				for (String username : ACCOUNTS.keySet())
					assertEquals(username, 0,
							hashes.holding(SessionManager.get(), () -> post("/api/v1/session")
									.webSession(new MockHttpSession())
									.json(Map.of("username", username, "password", password)).send()));
		} finally {
			if (check == null)
				config.remove(CHECK_LOGIN);
			else
				config.setProperty(CHECK_LOGIN, check);
		}
	}

	// It goes through the same sign-in, with an empty password, which is nobody's
	@Test
	public void testADeviceTokenCostsNoSlowHash() throws Exception {
		String token = signIn(fx.user("clerk"));
		SessionManager.get().getSessions().forEach(session -> SessionManager.get().kill(session.getSid()));
		try (SlowHashes hashes = new SlowHashes()) {
			assertEquals(0, hashes
					.of(() -> assertEquals(200, get("/api/v1/me").token(token).send().status())));
		}
	}

	// What a sign-in found is for the password it was given, on that sign-in alone
	@Test
	public void testARightPasswordAfterAWrongOneIsRight() {
		assertRefused(post("/api/v1/auth/tokens")
				.json(Map.of("username", "expired", "password", WRONG, "name", "Laptop")).send());
		ApiResponse right = post("/api/v1/auth/tokens")
				.json(Map.of("username", "expired", "password", HealdanFixtures.PASSWORD, "name", "Laptop")).send();
		assertEquals(right.toString(), "password-expired", right.code());
	}
}
