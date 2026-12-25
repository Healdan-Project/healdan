// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.core.security;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.sql.SQLException;
import java.util.List;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;

import com.logicaldoc.core.AbstractCoreTestCase;
import com.logicaldoc.core.security.apikey.ApiKey;
import com.logicaldoc.core.security.apikey.ApiKeyDAO;
import com.logicaldoc.core.security.authentication.DefaultAuthenticator;
import com.logicaldoc.core.security.authentication.PasswordAlreadyUsedException;
import com.logicaldoc.core.security.authentication.WrongPasswordException;
import com.logicaldoc.core.security.spring.AdminAuthenticationProvider;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.core.security.user.UserDAO;
import com.logicaldoc.util.config.ContextProperties;
import com.logicaldoc.util.encryption.PasswordEncoder;
import com.logicaldoc.util.plugin.PluginException;
import com.logicaldoc.util.spring.Context;

/**
 * Healdan's edits to upstream's password hashing (9.3.2's
 * {@link PasswordEncoder}): a password from before keeps working and keeps its
 * stored hash, the password history is checked as far back as its setting says,
 * and a key keeps its fast hash ({@link HealdanKeys})
 */
public class HealdanPasswordHashTest extends AbstractCoreTestCase {

	private static final String HISTORY = "default.password.enforcehistory";

	private static final String[] PASSWORDS = { "QZrm7!kdwp", "TXhv4?ybns", "LWgj9#tcme", "VKfu2+rzod" };

	private String history;

	@Before
	@Override
	public void setUp() throws IOException, SQLException, PluginException {
		super.setUp();
		history = config().getProperty(HISTORY);
	}

	@After
	@Override
	public void tearDown() throws IOException {
		if (history == null)
			config().remove(HISTORY);
		else
			config().setProperty(HISTORY, history);
		super.tearDown();
	}

	private static ContextProperties config() {
		return Context.get().getConfig();
	}

	private static String stored(String username) throws Exception {
		return UserDAO.get()
				.queryForString("select ld_password from ld_user where ld_username = '%s'".formatted(username));
	}

	/** Gives the account a password hashed as it was before 9.3.2 */
	private static void fromBefore(String username, String password) throws Exception {
		UserDAO.get().jdbcUpdate("update ld_user set ld_password = '%s' where ld_username = '%s'"
				.formatted(HealdanKeys.hash(password), username));
	}

	private static User signIn(String username, String password) {
		return Context.get(DefaultAuthenticator.class).authenticate(username, password);
	}

	// Whoever signs in is compared with the stored hash later on (Healdan's device tokens), so the two stay the same
	@Test
	public void testAPasswordFromBeforeSignsInAndKeepsItsHash() throws Exception {
		fromBefore("author", PASSWORDS[0]);

		assertThrows(WrongPasswordException.class, () -> signIn("author", PASSWORDS[1]));
		User user = signIn("author", PASSWORDS[0]);

		assertEquals(HealdanKeys.hash(PASSWORDS[0]), user.getPassword());
		assertEquals(HealdanKeys.hash(PASSWORDS[0]), stored("author"));
	}

	@Test
	public void testANewPasswordHasTheNewHash() throws Exception {
		User user = UserDAO.get().findByUsername("author");
		UserDAO.get().initialize(user);
		user.setDecodedPassword(PASSWORDS[0]);
		UserDAO.get().store(user);

		assertTrue(stored("author"), stored("author").startsWith("{PBKDF2-SHA256}$"));
		assertEquals(stored("author"), signIn("author", PASSWORDS[0]).getPassword());
	}

	// With 2, the store keeps 4 old passwords and refuses the last 2 alone
	@Test
	public void testOnlyTheLastPasswordsAreRefused() throws Exception {
		config().setProperty(HISTORY, "2");
		for (String password : PASSWORDS)
			change(password);

		assertThrows(PasswordAlreadyUsedException.class, () -> change(PASSWORDS[2]));
		change(PASSWORDS[0]);
		assertTrue(PasswordEncoder.matches(PASSWORDS[0], stored("author")));
	}

	private static void change(String password) throws Exception {
		User user = UserDAO.get().findByUsername("author");
		UserDAO.get().initialize(user);
		user.setDecodedPassword(password);
		UserDAO.get().store(user);
		// The history is read newest first, by its date
		Thread.sleep(20L);
	}

	@Test
	public void testTheFallbackAdminSignIn() throws Exception {
		AdminAuthenticationProvider provider = new AdminAuthenticationProvider();
		for (String hash : List.of(HealdanKeys.hash("admin"), PasswordEncoder.encode("admin"))) {
			UserDAO.get().jdbcUpdate("update ld_user set ld_password = '%s' where ld_id = 1".formatted(hash));
			assertTrue(provider.authenticate(new UsernamePasswordAuthenticationToken("admin", "admin"))
					.isAuthenticated());
			assertThrows(BadCredentialsException.class,
					() -> provider.authenticate(new UsernamePasswordAuthenticationToken("admin", "other")));
		}
	}

	@Test
	public void testAKeyKeepsItsFastHash() throws Exception {
		assertEquals("BA7816BF8F01CFEA414140DE5DAE2223B00361A396177A9CB410FF61F20015AD", HealdanKeys.hash("abc"));

		ApiKey key = new ApiKey(4L, "AuthorKey");
		ApiKeyDAO.get().store(key);
		assertEquals(HealdanKeys.hash(key.getDecodedKey()), key.getKey());
		assertEquals(key.getId(), ApiKeyDAO.get().findByKey(key.getDecodedKey()).getId());
		assertNull(ApiKeyDAO.get().findByKey("ld-another"));
		assertNotEquals(key.getDecodedKey(), key.getKey());
		assertFalse(PasswordEncoder.encode("abc").equals(PasswordEncoder.encode("abc")));
	}
}
