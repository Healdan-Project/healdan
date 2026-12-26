// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.token;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.TimeUnit;

import javax.sql.DataSource;

import org.junit.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import com.logicaldoc.core.security.Client;
import com.logicaldoc.core.security.HealdanKeys;
import com.logicaldoc.core.security.SessionManager;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.core.security.user.UserDAO;
import com.logicaldoc.healdan.AbstractHealdanTestCase;
import com.logicaldoc.healdan.HealdanRuleException;
import com.logicaldoc.healdan.setting.HealdanSettings;
import com.logicaldoc.healdan.support.HealdanFixtures;
import com.logicaldoc.util.spring.Context;

public class ApiTokensTest extends AbstractHealdanTestCase {

	private static final long DAY = TimeUnit.DAYS.toMillis(1);

	private final HealdanFixtures fx = new HealdanFixtures();

	private ApiTokens tokens() {
		return ApiTokens.get();
	}

	private JdbcTemplate jdbc() {
		return new JdbcTemplate(Context.get(DataSource.class));
	}

	private void setLastUsed(ApiToken token, Date when) throws Exception {
		token.setLastUsed(when);
		ApiTokenDAO.get().store(token);
	}

	@Test
	public void testIssueStoresOnlyTheHash() throws Exception {
		User clerk = fx.user("clerk");
		long before = System.currentTimeMillis();
		ApiTokens.Issued issued = tokens().issue(clerk, "Laptop", null);
		long after = System.currentTimeMillis();

		assertTrue(issued.token(), issued.token().matches("^hd_[A-Za-z0-9_-]{43}$"));
		assertEquals(ApiTokens.hash(issued.token()), issued.row().getHash());
		assertTrue(issued.row().getHash().matches("^[0-9a-f]{64}$"));

		Map<String, Object> row = jdbc().queryForMap("select * from hd_api_token where ld_id = ?",
				issued.row().getId());
		for (Object value : row.values())
			assertFalse(String.valueOf(value).contains(issued.token()));

		// Read the dates back through Hibernate, as the application does, rather than from the raw row above
		ApiToken stored = ApiTokenDAO.get().findById(issued.row().getId());
		Date expires = stored.getExpires();
		// The expiry is 365 days after the moment the token was issued, which falls between the two clock reads
		// around the call. It isn't measured against the stored creation date: the DAO stamps that when it saves,
		// after issue() fixed the expiry, so on a slow runner the two differ by however long that took. The
		// column keeps whole milliseconds at best, and the slack covers a database that rounds to the second
		assertTrue(expires + " is before " + new Date(before + 365 * DAY),
				expires.getTime() >= before + 365 * DAY - 1000);
		assertTrue(expires + " is after " + new Date(after + 365 * DAY), expires.getTime() <= after + 365 * DAY + 1000);
		// and the token was created no earlier than the call, so the expiry can't have been taken from a later clock
		assertTrue(stored.getCreation().getTime() >= before - 1000);
	}

	@Test
	public void testIssueKeepsTheProviderAndItsRefreshToken() throws Exception {
		User jane = fx.user("jane");
		long before = System.currentTimeMillis();
		ApiTokens.Issued issued = tokens().issue(jane, "Helper on Mac", "mac-1", null, "fake", "v1:c2VhbGVk");
		long after = System.currentTimeMillis();

		// Read back through Hibernate, as the re-check will (spec section 9)
		ApiToken stored = ApiTokenDAO.get().findById(issued.row().getId());
		assertEquals("fake", stored.getProvider());
		assertEquals("v1:c2VhbGVk", stored.getRefresh());
		assertEquals("mac-1", stored.getDevice());
		// The sign-in itself was the provider's say-so, so the first re-check is due an interval later
		assertTrue(String.valueOf(stored.getChecked()), stored.getChecked().getTime() >= before - 1000
				&& stored.getChecked().getTime() <= after + 1000);
		assertTrue(tokens().find(issued.token()).isPresent());

		// A provider that gave no refresh token
		ApiToken noRefresh = ApiTokenDAO.get().findById(tokens().issue(jane, "Helper", null, null, "fake", null).row()
				.getId());
		assertEquals("fake", noRefresh.getProvider());
		assertEquals(null, noRefresh.getRefresh());

		// A password sign-in's token has neither, and no check
		ApiToken password = ApiTokenDAO.get().findById(tokens().issue(jane, "Laptop", null).row().getId());
		assertEquals(null, password.getProvider());
		assertEquals(null, password.getRefresh());
		assertEquals(null, password.getChecked());
	}

	@Test
	public void testFind() throws Exception {
		User clerk = fx.user("clerk");
		ApiTokens.Issued issued = tokens().issue(clerk, "Laptop", null);
		ApiTokens.Issued other = tokens().issue(clerk, "Phone", null);

		assertTrue(tokens().find(issued.token()).isPresent());
		assertEquals(issued.row().getId(), tokens().find(issued.token()).get().getId());
		assertEquals(Optional.empty(), tokens().find("hd_" + "A".repeat(43)));
		assertEquals(Optional.empty(), tokens().find("ld-abc"));
		assertEquals(Optional.empty(), tokens().find(""));
		assertEquals(Optional.empty(), tokens().find(null));

		tokens().revoke(issued.row());
		assertEquals(Optional.empty(), tokens().find(issued.token()));
		assertTrue(tokens().find(other.token()).isPresent());
	}

	@Test
	public void testIdleExpiry() throws Exception {
		ApiToken token = tokens().issue(fx.user("clerk"), "Laptop", null).row();
		Date now = new Date();

		setLastUsed(token, new Date(now.getTime() - 31 * DAY));
		assertFalse(tokens().usable(token, now));

		setLastUsed(token, new Date(now.getTime() - 29 * DAY));
		assertTrue(tokens().usable(token, now));
	}

	@Test
	public void testAbsoluteExpiry() throws Exception {
		ApiToken token = tokens().issue(fx.user("clerk"), "Laptop", null).row();
		Date lastDay = new Date(token.getExpires().getTime() - 1000);
		setLastUsed(token, lastDay);

		assertTrue(tokens().usable(token, lastDay));
		assertFalse(tokens().usable(token, new Date(token.getExpires().getTime() + 1000)));
	}

	@Test
	public void testSettingsDriveExpiry() throws Exception {
		User clerk = fx.user("clerk");
		HealdanSettings settings = HealdanSettings.get();

		settings.set(HealdanSettings.API_TOKEN_IDLE_DAYS, "1");
		ApiToken idle = tokens().issue(clerk, "Idle", null).row();
		setLastUsed(idle, new Date(System.currentTimeMillis() - 2 * DAY));
		assertFalse(tokens().usable(idle, new Date()));

		settings.set(HealdanSettings.API_TOKEN_MAX_DAYS, "10");
		ApiToken shortLived = tokens().issue(clerk, "Short", null).row();
		assertEquals(10 * DAY, shortLived.getExpires().getTime() - shortLived.getLastUsed().getTime(), 1000);
	}

	@Test
	public void testCapLifetime() throws Exception {
		ApiToken token = tokens().issue(fx.user("clerk"), "Laptop", null).row();

		assertEquals(0, tokens().capLifetime(400));
		assertEquals(1, tokens().capLifetime(7));
		assertEquals(0, tokens().capLifetime(7));

		// Read the row again: capLifetime changed it in the database, not the token in hand
		Date expires = ApiTokenDAO.get().findById(token.getId()).getExpires();
		assertEquals(token.getCreation().getTime() + 7 * DAY, expires.getTime(), 1000);
	}

	// A password change that ran while the sign-in did: the token issued afterwards is revoked at once
	@Test
	public void testIssueAfterAPasswordChangeRevokes() throws Exception {
		User clerk = fx.user("clerk");
		String sid = SessionManager.get().newSession(clerk.getUsername(), HealdanFixtures.PASSWORD, (Client) null)
				.getSid();
		try {
			jdbc().update("update ld_user set ld_password = ? where ld_id = ?", "changed", clerk.getId());

			ApiTokens.Issued issued = tokens().issue(clerk, "Laptop", sid);

			assertEquals(1, issued.row().getDeleted());
			assertEquals(Optional.empty(), tokens().find(issued.token()));
			assertFalse(SessionManager.get().isOpen(sid));
		} finally {
			SessionManager.get().kill(sid);
		}
	}

	// A password hashed before LogicalDOC 9.3.2 gets a new hash at the sign-in, stored and on the user alike: if the two
	// differed, it would read as a password changed meanwhile, and take the device token back at once
	@Test
	public void testIssueForAPasswordHashedBefore() throws Exception {
		User clerk = fx.user("clerk");
		jdbc().update("update ld_user set ld_password = ? where ld_id = ?", HealdanKeys.hash(HealdanFixtures.PASSWORD),
				clerk.getId());
		UserDAO.get().evict(clerk.getId());
		String sid = SessionManager.get().newSession(clerk.getUsername(), HealdanFixtures.PASSWORD, (Client) null)
				.getSid();
		try {
			User signedIn = SessionManager.get().get(sid).getUser();
			ApiTokens.Issued issued = tokens().issue(signedIn, "Laptop", sid);

			assertEquals(0, issued.row().getDeleted());
			assertTrue(tokens().find(issued.token()).isPresent());
			assertTrue(SessionManager.get().isOpen(sid));
		} finally {
			SessionManager.get().kill(sid);
		}
	}

	@Test
	public void testTouchAtMostEveryFiveMinutes() throws Exception {
		ApiToken token = tokens().issue(fx.user("clerk"), "Laptop", null).row();
		Date now = new Date();

		Date oneMinute = new Date(now.getTime() - 60_000);
		setLastUsed(token, oneMinute);
		tokens().touch(token, now);
		assertEquals(oneMinute, token.getLastUsed());
		assertEquals(oneMinute.getTime(), storedLastUsed(token), 1000);

		Date sixMinutes = new Date(now.getTime() - 6 * 60_000);
		setLastUsed(token, sixMinutes);
		tokens().touch(token, now);
		assertEquals(now, token.getLastUsed());
		assertEquals(now.getTime(), storedLastUsed(token), 1000);
	}

	private long storedLastUsed(ApiToken token) throws Exception {
		return ApiTokenDAO.get().findById(token.getId()).getLastUsed().getTime();
	}

	@Test
	public void testRevokeClosesTheSession() throws Exception {
		User clerk = fx.user("clerk");
		String sid = SessionManager.get().newSession(clerk.getUsername(), HealdanFixtures.PASSWORD, (Client) null)
				.getSid();
		try {
			ApiToken token = tokens().issue(clerk, "x", sid).row();
			assertTrue(SessionManager.get().isOpen(sid));

			tokens().revoke(token);

			assertEquals(1, (int) jdbc().queryForObject("select ld_deleted from hd_api_token where ld_id = ?",
					Integer.class, token.getId()));
			assertFalse(SessionManager.get().isOpen(sid));
		} finally {
			SessionManager.get().kill(sid);
		}
	}

	@Test
	public void testRevokeAll() throws Exception {
		User clerk = fx.user("clerk");
		User boss = fx.user("boss", "admin");
		tokens().issue(clerk, "a", null);
		tokens().issue(clerk, "b", null);
		ApiTokens.Issued bosses = tokens().issue(boss, "c", null);

		assertEquals(2, tokens().revokeAll(clerk.getId()));

		assertEquals(0, tokens().list(clerk.getId()).size());
		assertTrue(tokens().find(bosses.token()).isPresent());
	}

	@Test
	public void testListShowsOnlyUsable() throws Exception {
		User clerk = fx.user("clerk");
		ApiToken revoked = tokens().issue(clerk, "revoked", null).row();
		ApiToken expired = tokens().issue(clerk, "expired", null).row();
		ApiToken live = tokens().issue(clerk, "live", null).row();
		tokens().revoke(revoked);
		setLastUsed(expired, new Date(System.currentTimeMillis() - 40 * DAY));

		List<ApiToken> listed = tokens().list(clerk.getId());

		assertEquals(1, listed.size());
		assertEquals(live.getId(), listed.get(0).getId());
	}

	@Test
	public void testNames() throws Exception {
		User clerk = fx.user("clerk");

		assertEquals("Unnamed device", tokens().issue(clerk, "   ", null).row().getName());
		assertEquals("Unnamed device", tokens().issue(clerk, null, null).row().getName());
		assertEquals("Laptop", tokens().issue(clerk, " Laptop ", null).row().getName());
		assertEquals("a".repeat(100), tokens().issue(clerk, "a".repeat(100), null).row().getName());

		HealdanRuleException tooLong = assertThrows(HealdanRuleException.class,
				() -> tokens().issue(clerk, "a".repeat(101), null));
		assertEquals("A device name can't be longer than 100 characters.", tooLong.getMessage());
		// Which refusal it is, for the API's too-long
		assertTrue(ApiTokens.nameTooLong("a".repeat(101)));
		assertFalse(ApiTokens.nameTooLong(" " + "a".repeat(100) + " "));
		assertFalse(ApiTokens.nameTooLong(null));

		// PostgreSQL stores no NUL, and a lone surrogate isn't a character (PostgreSQL spec section 7.5)
		HealdanRuleException unkept = assertThrows(HealdanRuleException.class,
				() -> tokens().issue(clerk, "Pho\u0000ne", null));
		assertEquals("A device name can't contain characters Healdan can't keep.", unkept.getMessage());
		unkept = assertThrows(HealdanRuleException.class, () -> tokens().issue(clerk, "Phone \uD83D", null));
		assertEquals("A device name can't contain characters Healdan can't keep.", unkept.getMessage());
		assertFalse(ApiTokens.nameTooLong("Pho\u0000ne"));

		// An emoji is kept
		long phone = tokens().issue(clerk, "Phone \uD83D\uDE00", null).row().getId();
		assertEquals("Phone \uD83D\uDE00", tokens().list(clerk.getId()).stream().filter(t -> t.getId() == phone)
				.findFirst().orElseThrow().getName());
	}

	@Test
	public void testSettingDefaults() {
		HealdanSettings settings = HealdanSettings.get();
		assertEquals("30", settings.get(HealdanSettings.API_TOKEN_IDLE_DAYS));
		assertEquals("365", settings.get(HealdanSettings.API_TOKEN_MAX_DAYS));
		assertEquals("", settings.get(HealdanSettings.API_CORS_ORIGINS));
		assertEquals(30, settings.apiTokenIdleDays());
		assertEquals(365, settings.apiTokenMaxDays());
		assertEquals(List.of(), settings.apiCorsOrigins());

		settings.set(HealdanSettings.API_CORS_ORIGINS, " https://a.test , ,http://b.test:3000 ");
		assertEquals(List.of("https://a.test", "http://b.test:3000"), settings.apiCorsOrigins());
	}

	@Test
	public void testConcurrentTouchesDoNotFail() throws Exception {
		ApiTokens.Issued issued = tokens().issue(fx.user("clerk"), "Laptop", null);
		ApiToken first = tokens().find(issued.token()).get();
		ApiToken second = tokens().find(issued.token()).get();
		Date old = new Date(System.currentTimeMillis() - 6 * 60_000);
		setLastUsed(issued.row(), old);
		first.setLastUsed(old);
		second.setLastUsed(old);
		Date now = new Date();

		tokens().touch(first, now);
		tokens().touch(second, new Date(now.getTime() + 1000));

		assertEquals(now, first.getLastUsed());
		assertEquals(old, second.getLastUsed());
		assertEquals(now.getTime(), storedLastUsed(first), 1000);
	}

	@Test
	public void testRevokeAfterConcurrentTouch() throws Exception {
		User clerk = fx.user("clerk");
		String sid = SessionManager.get().newSession(clerk.getUsername(), HealdanFixtures.PASSWORD, (Client) null)
				.getSid();
		try {
			ApiTokens.Issued issued = tokens().issue(clerk, "x", sid);
			ApiToken stale = tokens().find(issued.token()).get();
			ApiToken other = tokens().find(issued.token()).get();
			Date old = new Date(System.currentTimeMillis() - 6 * 60_000);
			setLastUsed(other, old);
			tokens().touch(other, new Date());

			tokens().revoke(stale);

			assertEquals(Optional.empty(), tokens().find(issued.token()));
			assertFalse(SessionManager.get().isOpen(sid));
		} finally {
			SessionManager.get().kill(sid);
		}
	}

	@Test
	public void testRevokeAllKillsSessions() throws Exception {
		User clerk = fx.user("clerk");
		String one = SessionManager.get().newSession(clerk.getUsername(), HealdanFixtures.PASSWORD, (Client) null)
				.getSid();
		String two = SessionManager.get().newSession(clerk.getUsername(), HealdanFixtures.PASSWORD, (Client) null)
				.getSid();
		try {
			tokens().issue(clerk, "a", one);
			tokens().issue(clerk, "b", two);

			assertEquals(2, tokens().revokeAll(clerk.getId()));

			assertFalse(SessionManager.get().isOpen(one));
			assertFalse(SessionManager.get().isOpen(two));
		} finally {
			SessionManager.get().kill(one);
			SessionManager.get().kill(two);
		}
	}

	// A session the API opened for the token once its first one closed
	private String apiSession(ApiTokens.Issued issued) {
		return tokens().openSession(issued.token(), issued.row(), new Client()).getSid();
	}

	@Test
	public void testRevokeClosesEverySessionTheApiOpened() throws Exception {
		User clerk = fx.user("clerk");
		ApiTokens.Issued issued = tokens().issue(clerk, "Laptop", null);
		ApiTokens.Issued other = tokens().issue(clerk, "Phone", null);
		// Two requests that both found the bound session closed each open one; the second is bound
		String lost = apiSession(issued);
		String sid = apiSession(issued);
		String otherSid = apiSession(other);
		// The web page's session isn't the token's
		String browser = SessionManager.get().newSession(clerk.getUsername(), HealdanFixtures.PASSWORD, (Client) null)
				.getSid();
		// CE's loginApiKey routes can't open one: a token signs in only at /api
		assertThrows(TokenRefusedException.class, () -> SessionManager.get().newSession(issued.token(), new Client()));
		try {
			assertEquals(sid, tokens().find(issued.token()).get().getSid());
			assertTrue(SessionManager.get().isOpen(lost));
			assertTrue(SessionManager.get().isOpen(sid));

			tokens().revoke(issued.row());

			assertFalse(SessionManager.get().isOpen(lost));
			assertFalse(SessionManager.get().isOpen(sid));
			assertTrue(SessionManager.get().isOpen(otherSid));
			assertTrue(SessionManager.get().isOpen(browser));
		} finally {
			SessionManager.get().kill(lost);
			SessionManager.get().kill(sid);
			SessionManager.get().kill(otherSid);
			SessionManager.get().kill(browser);
		}
	}

	@Test
	public void testRevokeAllClosesEverySessionTheApiOpened() throws Exception {
		User clerk = fx.user("clerk");
		User boss = fx.user("boss", "admin");
		String one = apiSession(tokens().issue(clerk, "a", null));
		String two = apiSession(tokens().issue(clerk, "b", null));
		String bosses = apiSession(tokens().issue(boss, "c", null));
		try {
			assertEquals(2, tokens().revokeAll(clerk.getId()));

			assertFalse(SessionManager.get().isOpen(one));
			assertFalse(SessionManager.get().isOpen(two));
			assertTrue(SessionManager.get().isOpen(bosses));
		} finally {
			SessionManager.get().kill(one);
			SessionManager.get().kill(two);
			SessionManager.get().kill(bosses);
		}
	}

	/**
	 * A revoked token keeps no refresh token, so a copy of the database and
	 * the secret key together hold no live one
	 */
	@Test
	public void testRevokingClearsTheRefreshToken() throws Exception {
		User jane = fx.user("jane");
		User boss = fx.user("boss");
		ApiToken one = tokens().issue(jane, "Helper", null, null, "fake", "v1:b25l").row();
		ApiToken two = tokens().issue(jane, "Helper 2", null, null, "fake", "v1:dHdv").row();
		ApiToken three = tokens().issue(jane, "Helper 3", null, null, "fake", "v1:dGhyZWU=").row();
		ApiToken bosses = tokens().issue(boss, "Helper", null, null, "fake", "v1:Ym9zcw==").row();

		tokens().revoke(one);
		assertEquals(null, refresh(one));
		assertEquals("v1:dHdv", refresh(two));

		assertEquals(2, tokens().revokeAll(jane.getId()));
		assertEquals(null, refresh(two));
		assertEquals(null, refresh(three));
		// Another account's is its own
		assertEquals("v1:Ym9zcw==", refresh(bosses));
		assertEquals(Optional.empty(), tokens().recheckState(two.getId()));
	}

	/**
	 * Ruling R35: the column holds a sealed refresh token of up to 65,535
	 * characters, where V6's held 4,000; V7 widened it
	 */
	@Test
	public void testLongRefreshTokensRoundTrip() throws Exception {
		assertEquals(65_535, ApiTokens.MAX_REFRESH);
		User jane = fx.user("jane");
		String sealed = "v1:" + "A".repeat(ApiTokens.MAX_REFRESH - 3);
		ApiToken token = tokens().issue(jane, "Helper", null, null, "fake", sealed).row();
		assertEquals(sealed, refresh(token));
		assertEquals(sealed, ApiTokenDAO.get().findById(token.getId()).getRefresh());
		assertEquals(sealed, tokens().recheckState(token.getId()).orElseThrow().refresh());

		String next = "v1:" + "B".repeat(10_000);
		tokens().recordRecheck(token, null, next);
		assertEquals(next, tokens().recheckState(token.getId()).orElseThrow().refresh());

		// What fits, by the sealed length
		assertTrue(ApiTokens.refreshFits(null));
		assertTrue(ApiTokens.refreshFits(sealed));
		assertFalse(ApiTokens.refreshFits(sealed + "A"));
	}

	private String refresh(ApiToken token) {
		return jdbc().queryForObject("select hd_refresh from hd_api_token where ld_id = ?", String.class,
				token.getId());
	}

	@Test
	public void testRevokeIsIdempotent() throws Exception {
		ApiToken token = tokens().issue(fx.user("clerk"), "x", null).row();
		tokens().revoke(token);
		tokens().revoke(token);
		assertEquals(Optional.empty(), tokens().find("hd_" + "A".repeat(43)));
	}
}
