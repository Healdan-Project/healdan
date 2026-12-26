// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.signin;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.util.Map;

import javax.sql.DataSource;

import org.junit.Before;
import org.junit.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import com.logicaldoc.core.security.Client;
import com.logicaldoc.core.security.HealdanKeys;
import com.logicaldoc.core.security.HealdanPasswords;
import com.logicaldoc.core.security.LoginThrottle;
import com.logicaldoc.core.security.SessionManager;
import com.logicaldoc.core.security.Tenant;
import com.logicaldoc.core.security.authentication.AccountDisabledException;
import com.logicaldoc.core.security.authentication.DefaultAuthenticator;
import com.logicaldoc.core.security.authentication.WrongPasswordException;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.core.security.user.UserDAO;
import com.logicaldoc.core.sequence.SequenceDAO;
import com.logicaldoc.healdan.AbstractHealdanTestCase;
import com.logicaldoc.healdan.support.HealdanFixtures;
import com.logicaldoc.healdan.token.ApiTokens;
import com.logicaldoc.util.encryption.PasswordEncoder;
import com.logicaldoc.util.spring.Context;

/**
 * An account whose password was hashed before LogicalDOC 9.3.2 gets a new hash
 * when its person signs in ({@link HealdanPasswords#renew}), and nothing of
 * Healdan's takes that for a change of password.
 */
public class PasswordRenewalTest extends AbstractHealdanTestCase {

	private static final String OLD = HealdanKeys.hash(HealdanFixtures.PASSWORD);

	private final HealdanFixtures fx = new HealdanFixtures();

	private User clerk;

	@Before
	public void createClerk() throws Exception {
		clerk = fx.user("clerk");
		store(OLD);
	}

	private static JdbcTemplate jdbc() {
		return new JdbcTemplate(Context.get(DataSource.class));
	}

	private void store(String hash) {
		jdbc().update("update ld_user set ld_password = ? where ld_id = ?", hash, clerk.getId());
		UserDAO.get().evict(clerk.getId());
	}

	private String stored() {
		return jdbc().queryForObject("select ld_password from ld_user where ld_id = ?", String.class, clerk.getId());
	}

	private static User signIn(String password) {
		return Context.get(DefaultAuthenticator.class).authenticate("clerk", password);
	}

	private void assertRenewed() {
		assertFalse(PasswordEncoder.needsUpgrade(stored()));
		assertTrue(PasswordEncoder.matches(HealdanFixtures.PASSWORD, stored()));
	}

	@Test
	public void testSigningInStoresANewHashOnce() throws Exception {
		assertEquals(OLD, stored());

		User user = signIn(HealdanFixtures.PASSWORD);

		assertRenewed();
		String renewed = stored();
		assertEquals(renewed, user.getPassword());
		assertEquals("the cache", renewed, UserDAO.get().findById(clerk.getId()).getPassword());
		assertEquals(renewed, signIn(HealdanFixtures.PASSWORD).getPassword());
		assertEquals(renewed, stored());
	}

	@Test
	public void testAWrongPasswordOrARefusedAccountKeepsItsHash() {
		assertThrows(WrongPasswordException.class, () -> signIn("Not-the-password-1"));
		assertEquals(OLD, stored());

		jdbc().update("update ld_user set ld_enabled = 0 where ld_id = ?", clerk.getId());
		UserDAO.get().evict(clerk.getId());
		assertThrows(AccountDisabledException.class, () -> signIn(HealdanFixtures.PASSWORD));
		assertEquals(OLD, stored());
	}

	// Everything a change of password does, and this isn't one
	@Test
	public void testItIsntAChangeOfPassword() throws Exception {
		ApiTokens.Issued token = Context.get(ApiTokens.class).issue(UserDAO.get().findById(clerk.getId()), "Laptop",
				null);
		jdbc().update("""
				insert into hd_password_reset (hd_tenantid, hd_userid, hd_hash, hd_created, hd_expires)
				values (1, ?, 'a-link', now(), now() + interval '1 day')
				""", clerk.getId());
		String counter = LoginThrottle.LOGINFAIL_USERNAME + "clerk";
		SequenceDAO.get().next(counter, 0L, Tenant.SYSTEM_ID);
		Map<String, Object> account = account();
		int history = count("ld_password_history");
		int events = count("ld_user_history");

		signIn(HealdanFixtures.PASSWORD);

		assertRenewed();
		assertTrue(Context.get(ApiTokens.class).find(token.token()).isPresent());
		assertEquals(1, (int) jdbc().queryForObject(
				"select count(*) from hd_password_reset where hd_userid = ? and hd_used is null", Integer.class,
				clerk.getId()));
		assertEquals(1L, SequenceDAO.get().findByAlternateKey(counter, 0L, Tenant.SYSTEM_ID).getValue());
		assertEquals(account, account());
		assertEquals(history, count("ld_password_history"));
		assertEquals(events, count("ld_user_history"));
	}

	// An administrator's save, say, of an account read just before its person signed in
	@Test
	public void testASaveOfAnAccountReadBeforeKeepsTheNewHash() throws Exception {
		ApiTokens.Issued token = Context.get(ApiTokens.class).issue(UserDAO.get().findById(clerk.getId()), "Laptop",
				null);
		User readBefore = UserDAO.get().findById(clerk.getId(), true);
		int history = count("ld_password_history");
		signIn(HealdanFixtures.PASSWORD);
		String renewed = stored();

		readBefore.setCity("Leeds");
		UserDAO.get().store(readBefore);

		assertEquals(renewed, stored());
		assertEquals("Leeds", account().get("ld_city"));
		assertTrue(Context.get(ApiTokens.class).find(token.token()).isPresent());
		assertEquals(history, count("ld_password_history"));
	}

	/** Every column of the account but its password */
	private Map<String, Object> account() {
		Map<String, Object> row = jdbc().queryForMap("select * from ld_user where ld_id = ?", clerk.getId());
		row.remove("ld_password");
		return row;
	}

	private int count(String table) {
		return jdbc().queryForObject("select count(*) from " + table + " where ld_userid = ?", Integer.class,
				clerk.getId());
	}

	@Test
	public void testAPasswordChangedMeanwhileStays() throws Exception {
		User signingIn = UserDAO.get().findById(clerk.getId());
		String changed = PasswordEncoder.encode("Another-1-Password");
		store(changed);

		HealdanPasswords.renew(signingIn, HealdanFixtures.PASSWORD);

		assertEquals(changed, stored());
		// So the device token of this sign-in is taken back
		assertNotEquals(changed, signingIn.getPassword());
		assertEquals(1, Context.get(ApiTokens.class).issue(signingIn, "Laptop", null).row().getDeleted());
	}

	@Test
	public void testAnotherSignInWasFirst() throws Exception {
		User signingIn = UserDAO.get().findById(clerk.getId());
		signIn(HealdanFixtures.PASSWORD);
		String renewed = stored();

		HealdanPasswords.renew(signingIn, HealdanFixtures.PASSWORD);

		assertEquals(renewed, stored());
		assertEquals(renewed, signingIn.getPassword());
	}

	@Test
	public void testAFailureToStoreItDoesntFailTheSignIn() throws Exception {
		jdbc().execute("alter table ld_user add constraint hd_test_old check (ld_id <> " + clerk.getId()
				+ " or ld_password not like '{%') not valid");

		String sid = SessionManager.get().newSession("clerk", HealdanFixtures.PASSWORD, (Client) null).getSid();
		try {
			User signedIn = SessionManager.get().get(sid).getUser();
			assertEquals(OLD, stored());
			assertEquals(0, Context.get(ApiTokens.class).issue(signedIn, "Laptop", sid).row().getDeleted());
		} finally {
			SessionManager.get().kill(sid);
		}
	}
}
