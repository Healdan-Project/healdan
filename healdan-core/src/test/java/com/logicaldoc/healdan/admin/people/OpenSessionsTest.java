// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.people;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.util.List;

import javax.sql.DataSource;

import org.junit.Before;
import org.junit.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import com.logicaldoc.core.security.Client;
import com.logicaldoc.core.security.Session;
import com.logicaldoc.core.security.SessionManager;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.core.security.user.UserDAO;
import com.logicaldoc.healdan.AbstractHealdanTestCase;
import com.logicaldoc.healdan.HealdanRuleException;
import com.logicaldoc.healdan.admin.Page;
import com.logicaldoc.healdan.admin.PersonRef;
import com.logicaldoc.healdan.admin.people.SessionRow.Through;
import com.logicaldoc.healdan.support.HealdanFixtures;
import com.logicaldoc.healdan.token.ApiTokens;
import com.logicaldoc.util.spring.Context;

/**
 * Monitoring's Signed In (Stage 2 spec section 7.11): the sessions open now, a browser's and a device's, each by a key
 * that isn't its id; and Sign Out, which closes a browser's session and revokes a device's token, refuses the
 * administrator's own session, and is recorded with neither the session's id nor a token.
 * <p>
 * Boss, an administrator, reads from the browser. Carol is signed in on the browser; Dave on two devices, one bound
 * to the session its sign-in opened, the other through a session the API opened for its token.
 */
public class OpenSessionsTest extends AbstractHealdanTestCase {

	private final HealdanFixtures fx = new HealdanFixtures();

	private JdbcTemplate jdbc;

	private OpenSessions service;

	private User boss;

	private User carol;

	private User dave;

	private Session bossSession;

	private Session carolSession;

	private Session imacSession;

	private Session phoneSession;

	private ApiTokens.Issued imac;

	private ApiTokens.Issued phone;

	@Before
	public void prepare() throws Exception {
		jdbc = new JdbcTemplate(Context.get(DataSource.class));
		service = OpenSessions.get();
		boss = fx.user("boss", "admin");
		carol = fx.user("carol");
		jdbc.update("update ld_user set ld_firstname = 'Carol', ld_name = 'Ng' where ld_id = ?", carol.getId());
		UserDAO.get().evict(carol.getId());
		dave = fx.user("dave");
		bossSession = signIn(boss, "10.0.0.1");
		carolSession = signIn(carol, "10.0.0.2");
		imacSession = signIn(dave, "10.0.0.3");
		imac = ApiTokens.get().issue(dave, "Healdan Helper on iMac", "mac-1", imacSession.getSid(), null, null);
		phone = ApiTokens.get().issue(dave, "Outlook on Surface", null);
		phoneSession = ApiTokens.get().openSession(phone.token(), phone.row(), new Client("api", "10.0.0.4", "x"));
		// A session that has ended isn't listed
		SessionManager.get().kill(signIn(carol, "10.0.0.9").getSid());
	}

	@Test
	public void testTheList() throws Exception {
		Page<SessionRow> page = list(null, null, OpenSessions.PERSON, false, 0, 50);

		// By name, then by when each signed in
		assertEquals(List.of(bossSession, carolSession, imacSession, phoneSession).stream()
				.map(session -> OpenSessions.keyOf(session.getSid())).toList(), keys(page));
		assertEquals(4, page.total());
		SessionRow own = page.items().get(0);
		assertTrue(own.own());
		assertEquals(Through.BROWSER, own.through());
		SessionRow browser = page.items().get(1);
		assertFalse(browser.own());
		assertEquals(new PersonRef(carol.getId(), "carol", "Carol Ng"), browser.person());
		assertEquals(Through.BROWSER, browser.through());
		assertNull(browser.device());
		assertEquals("10.0.0.2", browser.address());
		assertEquals(carolSession.getCreation().toInstant(), browser.signedIn());
		assertEquals(carolSession.getLastRenew().toInstant(), browser.lastActive());
		SessionRow bound = page.items().get(2);
		assertEquals(Through.DEVICE, bound.through());
		assertEquals("Healdan Helper on iMac", bound.device());
		SessionRow opened = page.items().get(3);
		assertEquals(Through.DEVICE, opened.through());
		assertEquals("Outlook on Surface", opened.device());
		assertEquals("10.0.0.4", opened.address());

		// The key is its own: not the session's id, nor anything holding it
		for (Session session : List.of(bossSession, carolSession, imacSession, phoneSession)) {
			String key = OpenSessions.keyOf(session.getSid());
			assertEquals(43, key.length());
			assertFalse(key.contains(session.getSid()));
			assertNotEquals(key, OpenSessions.keyOf(session.getSid() + "x"));
			assertEquals(key, OpenSessions.keyOf(session.getSid()));
		}

		// The filters, together
		assertEquals(2, list(dave.getId(), null, OpenSessions.PERSON, false, 0, 50).total());
		assertEquals(List.of(key(bossSession), key(carolSession)),
				keys(list(null, Through.BROWSER, OpenSessions.PERSON, false, 0, 50)));
		assertEquals(List.of(key(imacSession), key(phoneSession)),
				keys(list(null, Through.DEVICE, OpenSessions.PERSON, false, 0, 50)));
		assertEquals(List.of(), keys(list(carol.getId(), Through.DEVICE, OpenSessions.PERSON, false, 0, 50)));

		// Sorted and paged
		assertEquals(List.of(key(phoneSession), key(imacSession), key(carolSession), key(bossSession)),
				keys(list(null, null, "signedIn", true, 0, 50)));
		assertEquals(List.of(key(bossSession), key(carolSession), key(imacSession), key(phoneSession)),
				keys(list(null, null, "address", false, 0, 50)));
		// The browser, then devices by name
		assertEquals(List.of(key(bossSession), key(carolSession), key(imacSession), key(phoneSession)),
				keys(list(null, null, "through", false, 0, 50)));
		assertEquals(4, keys(list(null, null, "lastActive", false, 0, 50)).size());
		Page<SessionRow> second = list(null, null, OpenSessions.PERSON, false, 1, 2);
		assertEquals(List.of(key(carolSession), key(imacSession)), keys(second));
		assertEquals(4, second.total());
		assertThrows(IllegalArgumentException.class, () -> list(null, null, "sid", false, 0, 50));
	}

	@Test
	public void testAMissingValueComesLastWhicheverTheOrder() throws Exception {
		Session unknown = signIn(carol, null);

		assertEquals(List.of(key(bossSession), key(carolSession), key(imacSession), key(phoneSession), key(unknown)),
				keys(list(null, null, "address", false, 0, 50)));
		assertEquals(List.of(key(phoneSession), key(imacSession), key(carolSession), key(bossSession), key(unknown)),
				keys(list(null, null, "address", true, 0, 50)));
	}

	@Test
	public void testSignOutABrowsersSession() throws Exception {
		assertTrue(service.signOut(key(carolSession), boss, bossSession.getSid()));

		assertFalse(SessionManager.get().isOpen(carolSession.getSid()));
		assertTrue(SessionManager.get().isOpen(imacSession.getSid()));
		assertEquals(3, list(null, null, OpenSessions.PERSON, false, 0, 50).total());
		assertEquals(List.of("MONITORING session.signed-out user %d Carol Ng (carol) %s".formatted(carol.getId(),
				"{\"through\":{\"before\":\"browser\",\"after\":null}}")), events());
		// Gone, it's nothing to sign out
		assertFalse(service.signOut(key(carolSession), boss, bossSession.getSid()));
		assertEquals(1, events().size());
	}

	@Test
	public void testSignOutADevicesSession() throws Exception {
		assertTrue(service.signOut(key(phoneSession), boss, bossSession.getSid()));

		// Its token is revoked, so it can't open another session
		assertTrue(ApiTokens.get().find(phone.token()).isEmpty());
		assertFalse(SessionManager.get().isOpen(phoneSession.getSid()));
		assertTrue(ApiTokens.get().find(imac.token()).isPresent());
		assertTrue(SessionManager.get().isOpen(imacSession.getSid()));

		// A device bound to the session its sign-in opened
		assertTrue(service.signOut(key(imacSession), boss, bossSession.getSid()));
		assertTrue(ApiTokens.get().find(imac.token()).isEmpty());
		assertFalse(SessionManager.get().isOpen(imacSession.getSid()));

		List<String> events = events();
		assertEquals(2, events.size());
		assertEquals("MONITORING session.signed-out user %d dave dave (dave) %s".formatted(dave.getId(),
				"{\"device\":{\"before\":\"Outlook on Surface\",\"after\":null},"
						+ "\"through\":{\"before\":\"device\",\"after\":null}}"),
				events.get(0));
		for (String event : events)
			for (String secret : List.of(phoneSession.getSid(), imacSession.getSid(), phone.token(), imac.token(),
					key(phoneSession), key(imacSession)))
				assertFalse(event, event.contains(secret));
	}

	@Test
	public void testRefusals() throws Exception {
		// Your own session
		HealdanRuleException own = assertThrows(OpenSessions.OwnSession.class,
				() -> service.signOut(key(bossSession), boss, bossSession.getSid()));
		assertEquals(OpenSessions.OWN_SESSION, own.getMessage());
		assertTrue(SessionManager.get().isOpen(bossSession.getSid()));
		// Another of your own sessions is a session like any other
		Session other = signIn(boss, "10.0.0.5");
		assertTrue(service.signOut(key(other), boss, bossSession.getSid()));

		// A key that names no open session, or the session's id itself
		assertFalse(service.signOut("nothing", boss, bossSession.getSid()));
		assertFalse(service.signOut(carolSession.getSid(), boss, bossSession.getSid()));
		assertTrue(SessionManager.get().isOpen(carolSession.getSid()));

		// Someone who isn't an administrator, before anything else
		HealdanRuleException refused = assertThrows(HealdanRuleException.class,
				() -> service.signOut(key(bossSession), carol, carolSession.getSid()));
		assertEquals(UserAdministration.ONLY_ADMINS, refused.getMessage());
		assertTrue(SessionManager.get().isOpen(bossSession.getSid()));
		assertEquals(1, events().size());
	}

	private Page<SessionRow> list(Long userId, Through through, String sort, boolean descending, int offset,
			int limit) {
		return service.list(userId, through, sort, descending, offset, limit, boss, bossSession.getSid());
	}

	private static String key(Session session) {
		return OpenSessions.keyOf(session.getSid());
	}

	private static List<String> keys(Page<SessionRow> page) {
		return page.items().stream().map(SessionRow::key).toList();
	}

	private static Session signIn(User user, String address) throws Exception {
		Thread.sleep(5);
		return SessionManager.get().newSession(user.getUsername(), HealdanFixtures.PASSWORD,
				new Client("web", address, "host"));
	}

	/** The administration record's rows aimed at a person, oldest first */
	private List<String> events() {
		return jdbc.query("""
				select hd_area, hd_action, hd_targetkind, hd_targetid, hd_targetname, hd_detail
				  from hd_admin_event where hd_targetkind = 'user' order by hd_id""",
				(rs, n) -> "%s %s %s %d %s %s".formatted(rs.getString(1), rs.getString(2), rs.getString(3),
						rs.getLong(4), rs.getString(5), rs.getString(6)));
	}
}
