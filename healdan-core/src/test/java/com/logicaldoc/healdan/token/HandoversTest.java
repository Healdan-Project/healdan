// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.token;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.time.Duration;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import javax.sql.DataSource;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import com.logicaldoc.core.security.Client;
import com.logicaldoc.core.security.Session;
import com.logicaldoc.core.security.SessionManager;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.core.security.user.UserDAO;
import com.logicaldoc.core.security.user.UserSource;
import com.logicaldoc.healdan.AbstractHealdanTestCase;
import com.logicaldoc.healdan.support.HealdanFixtures;
import com.logicaldoc.util.crypt.Encrypter;
import com.logicaldoc.util.spring.Context;

/**
 * A device token's one-time code for a limited web session (the helper's Save page spec, section 7.1): issued for
 * the token, redeemed once within 60 seconds, and the session it opens is marked as handed over and as the token's.
 */
public class HandoversTest extends AbstractHealdanTestCase {

	private final HealdanFixtures fx = new HealdanFixtures();

	// LoginThrottle needs an address; made once the context exists
	private Client client;

	private User clerk;

	private ApiTokens.Issued issued;

	@Before
	public void token() throws Exception {
		client = new Client("c1", "10.0.0.8", "host");
		clerk = fx.user("clerk");
		issued = ApiTokens.get().issue(clerk, "Laptop", null);
	}

	@After
	public void resetClock() {
		HandoverTestHooks.reset();
	}

	private static JdbcTemplate jdbc() {
		return new JdbcTemplate(Context.get(DataSource.class));
	}

	private static Handovers handovers() {
		return Handovers.get();
	}

	@Test
	public void testCodeOnce() throws Exception {
		String code = handovers().issue(issued.row());
		assertTrue(code, code.startsWith(Handovers.PREFIX));
		assertEquals(Handovers.PREFIX.length() + 43, code.length());

		Session session = handovers().redeem(code, client).orElseThrow();

		assertEquals(clerk.getId(), session.getUserId());
		assertEquals("clerk", session.getUsername());
		assertTrue(SessionManager.get().isOpen(session.getSid()));
		assertEquals(issued.row().getId(), session.getDictionary().get(ApiTokens.SESSION_TOKEN));
		assertEquals(Boolean.TRUE, session.getDictionary().get(Handovers.HANDED_OVER));
		assertTrue(Handovers.handedOver(session));
		assertEquals(Optional.of(issued.row().getId()), ApiTokens.tokenOf(session));

		// Keyed by a one-time key of its own, never the code nor the token
		String key = session.getDecodedKey();
		assertTrue(key, key.startsWith(Handovers.PREFIX));
		assertEquals(Handovers.PREFIX.length() + 43, key.length());
		assertNotEquals(code, key);
		assertNotEquals(Encrypter.encodeSHA256(code), session.getKey());
		assertNotEquals(Encrypter.encodeSHA256(issued.token()), session.getKey());
		// And the key stood for the redeem alone
		assertThrows(TokenRefusedException.class, () -> SessionManager.get().newSession(key, client));

		// It isn't bound as the token's own session
		assertNull(ApiTokens.get().find(issued.token()).orElseThrow().getSid());

		// The code worked once
		assertTrue(handovers().redeem(code, client).isEmpty());
		assertEquals(1, SessionManager.get().countOpened("clerk"));
	}

	@Test
	public void testNoCodeRedeemsNothing() throws Exception {
		handovers().issue(issued.row());
		for (String code : new String[] { null, "", Handovers.PREFIX, Handovers.PREFIX + ApiTokens.randomPart(),
				issued.token() })
			assertTrue(String.valueOf(code), handovers().redeem(code, client).isEmpty());
		assertEquals(0, SessionManager.get().countOpened("clerk"));
	}

	@Test
	public void testOrdinarySessionsAreNotHandedOver() throws Exception {
		Session api = ApiTokens.get().openSession(issued.token(), issued.row(), client);
		assertFalse(Handovers.handedOver(api));
		assertEquals(Optional.of(issued.row().getId()), ApiTokens.tokenOf(api));
		assertFalse(Handovers.handedOver(null));

		Session web = SessionManager.get().newSession("clerk", HealdanFixtures.PASSWORD, client);
		assertFalse(Handovers.handedOver(web));
		assertTrue(ApiTokens.tokenOf(web).isEmpty());
	}

	@Test
	public void testCodeExpires() throws Exception {
		String late = handovers().issue(issued.row());
		String early = handovers().issue(issued.row());

		HandoverTestHooks.passTime(Duration.ofSeconds(59));
		assertTrue(handovers().redeem(early, client).isPresent());

		HandoverTestHooks.passTime(Duration.ofSeconds(2));
		assertTrue(handovers().redeem(late, client).isEmpty());
	}

	@Test
	public void testRevokedTokenRedeemsNothing() throws Exception {
		String code = handovers().issue(issued.row());
		ApiTokens.get().revoke(issued.row());

		assertTrue(handovers().redeem(code, client).isEmpty());
		assertEquals(0, SessionManager.get().countOpened("clerk"));
	}

	@Test
	public void testDisabledPersonRedeemsNothing() throws Exception {
		String code = handovers().issue(issued.row());
		jdbc().update("update ld_user set ld_enabled = 0 where ld_id = ?", clerk.getId());
		// The update bypassed the DAO, so drop the user it cached
		UserDAO.get().evict(User.class, clerk.getId());

		assertTrue(handovers().redeem(code, client).isEmpty());
		assertEquals(0, SessionManager.get().countOpened("clerk"));
	}

	@Test
	public void testRevokeClosesTheSession() throws Exception {
		Session session = handovers().redeem(handovers().issue(issued.row()), client).orElseThrow();
		assertTrue(SessionManager.get().isOpen(session.getSid()));

		ApiTokens.get().revoke(issued.row());

		assertFalse(SessionManager.get().isOpen(session.getSid()));
	}

	@Test
	public void testRevokeAllClosesTheSession() throws Exception {
		Session session = handovers().redeem(handovers().issue(issued.row()), client).orElseThrow();

		ApiTokens.get().revokeAll(clerk.getId());

		assertFalse(SessionManager.get().isOpen(session.getSid()));
	}

	@Test
	public void testPasswordAndProviderAccounts() throws Exception {
		// A provider account, as SignInAccounts links one: OIDC and no password
		User jane = fx.user("jane");
		User loaded = UserDAO.get().findById(jane.getId(), true);
		loaded.setSource(UserSource.OIDC);
		loaded.setPassword(null);
		UserDAO.get().store(loaded);
		ApiTokens.Issued janes = ApiTokens.get().issue(UserDAO.get().findById(jane.getId(), true), "Desktop", null);

		Session clerks = handovers().redeem(handovers().issue(issued.row()), client).orElseThrow();
		Session provider = handovers().redeem(handovers().issue(janes.row()), client).orElseThrow();

		assertEquals("clerk", clerks.getUsername());
		assertEquals("jane", provider.getUsername());
		assertEquals(janes.row().getId(), provider.getDictionary().get(ApiTokens.SESSION_TOKEN));
		assertTrue(Handovers.handedOver(provider));
	}

	// Review Focus 2: of two redeems of one code at once, exactly one wins
	@Test
	public void testTwoRedeemsAtOnce() throws Exception {
		String code = handovers().issue(issued.row());
		CountDownLatch start = new CountDownLatch(1);
		ExecutorService pool = Executors.newFixedThreadPool(2);
		try {
			List<Future<Optional<Session>>> results = new ArrayList<>();
			for (int i = 0; i < 2; i++)
				results.add(pool.submit(() -> {
					start.await();
					return handovers().redeem(code, client);
				}));
			start.countDown();
			Optional<Session> first = results.get(0).get(30, TimeUnit.SECONDS);
			Optional<Session> second = results.get(1).get(30, TimeUnit.SECONDS);
			// One wins, and the other's result is empty
			assertTrue(first.isPresent() != second.isPresent());
		} finally {
			pool.shutdownNow();
		}
		assertEquals(1, SessionManager.get().countOpened("clerk"));
	}

	@Test
	public void testADeviceNameThatCantBeWrittenLeavesTheSession() throws Exception {
		// The database refuses only the update that names the device, so CE's own writes of the row go through
		jdbc().execute("create function refuse_device_name() returns trigger language plpgsql as "
				+ "$$ begin raise exception 'refused for the test'; end $$");
		jdbc().execute("create trigger refuse_device_name before update on ld_user_history for each row "
				+ "when (new.ld_device = 'Laptop') execute function refuse_device_name()");

		Session session = handovers().redeem(handovers().issue(issued.row()), client).orElseThrow();

		assertTrue(SessionManager.get().isOpen(session.getSid()));
		assertTrue(Handovers.handedOver(session));
		assertNotEquals("Laptop", jdbc().queryForObject(
				"select ld_device from ld_user_history where ld_sessionid = ? and ld_event = 'event.user.login'",
				String.class, session.getSid()));
	}

	@Test
	public void testThrottle() throws Exception {
		long id = issued.row().getId();
		for (int i = 0; i < Handovers.PER_MINUTE; i++)
			assertTrue("request " + (i + 1), handovers().allow(id));
		assertFalse(handovers().allow(id));
		// Another token has its own count
		assertTrue(handovers().allow(id + 1));

		HandoverTestHooks.passTime(Duration.ofSeconds(30));
		assertFalse(handovers().allow(id));

		HandoverTestHooks.passTime(Duration.ofSeconds(30));
		assertTrue(handovers().allow(id));
	}

	@Test
	public void testDeviceListsIt() throws Exception {
		// The helper's own API session stays bound to the token through a redeem
		Session api = ApiTokens.get().openSession(issued.token(), issued.row(), client);
		Session handed = handovers().redeem(handovers().issue(issued.row()), client).orElseThrow();

		assertEquals(api.getSid(), ApiTokens.get().find(issued.token()).orElseThrow().getSid());
		Map<String, ApiToken> found = ApiTokens.get().openedBy(List.of(api, handed));
		assertEquals(issued.row().getId(), found.get(handed.getSid()).getId());
		assertEquals(issued.row().getId(), found.get(api.getSid()).getId());

		// Revoking closes both
		ApiTokens.get().revoke(issued.row());
		assertFalse(SessionManager.get().isOpen(api.getSid()));
		assertFalse(SessionManager.get().isOpen(handed.getSid()));
	}

	@Test
	public void testApiKeyStillRefused() throws Exception {
		for (String key : new String[] { Handovers.PREFIX + "x", Handovers.PREFIX + ApiTokens.randomPart() }) {
			TokenRefusedException e = assertThrows(key, TokenRefusedException.class,
					() -> SessionManager.get().newSession(key, client));
			assertEquals(HandoverAuthenticator.NOT_PENDING, e.getMessage());
			// The token authenticator leaves the key to the handover's
			assertNull(new HealdanTokenAuthenticator().authenticate("", "", key, client));
		}
		assertEquals(0, SessionManager.get().countOpened("clerk"));
		// Refused without counting against the address, nor putting a key in a counter's name
		assertEquals(0, jdbc()
				.queryForObject("select count(*) from ld_sequence where ld_name like 'loginfail-%'", Integer.class)
				.intValue());
	}

	@Test
	public void testUsableById() throws Exception {
		Date now = new Date();
		assertEquals(issued.row().getId(), ApiTokens.get().usableById(issued.row().getId(), now).orElseThrow().getId());
		assertTrue(ApiTokens.get().usableById(issued.row().getId() + 1000, now).isEmpty());
		assertTrue(ApiTokens.get().usableById(issued.row().getId(), issued.row().getExpires()).isEmpty());

		ApiTokens.get().revoke(issued.row());
		assertTrue(ApiTokens.get().usableById(issued.row().getId(), now).isEmpty());
	}

	@Test
	public void testStoreIsBounded() throws Exception {
		String first = handovers().issue(issued.row());
		for (int i = 1; i < Handovers.MAX; i++)
			handovers().issue(issued.row());
		assertEquals(Handovers.MAX, HandoverTestHooks.codesKept());

		String last = handovers().issue(issued.row());
		assertEquals(Handovers.MAX, HandoverTestHooks.codesKept());
		// The oldest went
		assertTrue(handovers().redeem(first, client).isEmpty());
		assertTrue(handovers().redeem(last, client).isPresent());
	}

	@Test
	public void testExpiredCodesAreSwept() throws Exception {
		handovers().issue(issued.row());
		handovers().issue(issued.row());
		HandoverTestHooks.passTime(Handovers.LIFETIME);
		handovers().issue(issued.row());
		assertEquals(1, HandoverTestHooks.codesKept());
	}
}
