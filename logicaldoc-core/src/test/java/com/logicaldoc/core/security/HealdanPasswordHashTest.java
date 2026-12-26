// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.core.security;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.IOException;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadInfo;
import java.sql.SQLException;
import java.util.List;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.FutureTask;
import java.util.concurrent.TimeUnit;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.springframework.security.authentication.BadCredentialsException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;

import com.logicaldoc.core.AbstractCoreTestCase;
import com.logicaldoc.core.document.DocumentDAO;
import com.logicaldoc.core.document.DocumentHistory;
import com.logicaldoc.core.document.DocumentManager;
import com.logicaldoc.core.security.apikey.ApiKey;
import com.logicaldoc.core.security.apikey.ApiKeyDAO;
import com.logicaldoc.core.security.authentication.AuthenticationException;
import com.logicaldoc.core.security.authentication.DefaultAuthenticator;
import com.logicaldoc.core.security.authentication.PasswordAlreadyUsedException;
import com.logicaldoc.core.security.authentication.PasswordExpiredException;
import com.logicaldoc.core.security.authentication.PasswordWeakException;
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
 * {@link PasswordEncoder}): a password from before keeps working and gets a new
 * hash at the next sign-in ({@link HealdanPasswords}), the password history is
 * checked as far back as its setting says, a key keeps its fast hash ({@link HealdanKeys}), and a password the rules no
 * longer accept is refused at sign-in while {@code password.checklogin} is on
 */
public class HealdanPasswordHashTest extends AbstractCoreTestCase {

	private static final String ADMIN_SETTING = "adminpasswd";

	private static final String HISTORY = "default.password.enforcehistory";

	private static final String CHECK_LOGIN = "default.password.checklogin";

	private static final String WEAK = "weak";

	private static final String[] PASSWORDS = { "QZrm7!kdwp", "TXhv4?ybns", "LWgj9#tcme", "VKfu2+rzod" };

	private String history;

	private String checkLogin;

	@Before
	@Override
	public void setUp() throws IOException, SQLException, PluginException {
		super.setUp();
		history = config().getProperty(HISTORY);
		checkLogin = config().getProperty(CHECK_LOGIN);
	}

	@After
	@Override
	public void tearDown() throws IOException {
		restore(HISTORY, history);
		restore(CHECK_LOGIN, checkLogin);
		super.tearDown();
	}

	private static void restore(String key, String value) {
		if (value == null)
			config().remove(key);
		else
			config().setProperty(key, value);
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
	public void testAPasswordFromBeforeGetsANewHashAsItSignsIn() throws Exception {
		fromBefore("author", PASSWORDS[0]);

		assertThrows(WrongPasswordException.class, () -> signIn("author", PASSWORDS[1]));
		assertEquals(HealdanKeys.hash(PASSWORDS[0]), stored("author"));
		User user = signIn("author", PASSWORDS[0]);

		assertTrue(stored("author"), stored("author").startsWith("{PBKDF2-SHA256}$"));
		assertEquals(stored("author"), user.getPassword());
		assertEquals(stored("author"), signIn("author", PASSWORDS[0]).getPassword());
	}

	// The setting is what admin signs in with while the database is away
	@Test
	public void testAdminsNewHashReachesTheSetting() throws Exception {
		String setting = config().getProperty(ADMIN_SETTING);
		try {
			fromBefore("author", PASSWORDS[0]);
			signIn("author", PASSWORDS[0]);
			assertEquals(setting, config().getProperty(ADMIN_SETTING));

			fromBefore("admin", PASSWORDS[0]);
			signIn("admin", PASSWORDS[0]);

			assertTrue(PasswordEncoder.matches(PASSWORDS[0], stored("admin")));
			assertEquals(stored("admin"), config().getProperty(ADMIN_SETTING));
			assertEquals(stored("admin"), new ContextProperties().getProperty(ADMIN_SETTING));
		} finally {
			restore(ADMIN_SETTING, setting);
			config().write();
		}
	}

	@Test
	public void testAWeakPasswordSignsInWhileSignInDoesNotCheckIt() throws Exception {
		fromBefore("author", WEAK);
		config().setProperty(CHECK_LOGIN, "false");

		signIn("author", WEAK);

		assertEquals(0, markedExpired("author"));
	}

	// Upstream's check reads the typed password from a user its own reload replaced, so it never ran
	@Test
	public void testAWeakPasswordIsRefusedAndExpiresWhileSignInChecksIt() throws Exception {
		fromBefore("author", WEAK);
		config().setProperty(CHECK_LOGIN, "true");

		assertThrows(WrongPasswordException.class, () -> signIn("author", PASSWORDS[0]));
		assertEquals(0, markedExpired("author"));

		assertThrows(PasswordWeakException.class, () -> signIn("author", WEAK));
		assertEquals(1, markedExpired("author"));
		assertEquals(HealdanKeys.hash(WEAK), stored("author"));
		assertThrows(PasswordExpiredException.class, () -> signIn("author", WEAK));
	}

	@Test
	public void testAStrongPasswordSignsInWhileSignInChecksIt() throws Exception {
		fromBefore("author", PASSWORDS[0]);
		config().setProperty(CHECK_LOGIN, "true");

		assertEquals(signIn("author", PASSWORDS[0]).getPassword(), stored("author"));
		assertEquals(0, markedExpired("author"));
	}

	private static int markedExpired(String username) throws Exception {
		return UserDAO.get()
				.queryForInt("select ld_passwordexpired from ld_user where ld_username = '%s'".formatted(username));
	}

	// The slow hash runs before SessionManager's lock, but what it's compared with is read under it: healdan-core takes
	// the lock to close the sessions of a password just changed, so none may open with the old one after that
	@Test
	public void testASignInWaitingAsThePasswordChangesIsRefused() throws Exception {
		fromBefore("author", PASSWORDS[0]);
		SessionManager sessions = SessionManager.get();
		FutureTask<Session> signIn = new FutureTask<>(
				() -> sessions.newSession("author", PASSWORDS[0], (Client) null));
		Thread waiting = new Thread(signIn, "waiting-sign-in");
		synchronized (sessions) {
			waiting.start();
			awaitBlocked(waiting, sessions);
			change(PASSWORDS[1]);
		}

		Throwable refusal = assertThrows(ExecutionException.class, () -> signIn.get(30, TimeUnit.SECONDS)).getCause();
		assertTrue(String.valueOf(refusal), refusal instanceof WrongPasswordException);
		assertEquals(0, sessions.countOpened("author"));
	}

	// Tomcat warns of what the web app leaves on a thread as it stops, and prints it: here that was the stored hash
	@Test
	public void testASignInLeavesNothingOnItsThread() throws Exception {
		fromBefore("author", PASSWORDS[0]);
		SessionManager sessions = SessionManager.get();

		AuthenticationException refusal = assertThrows(WrongPasswordException.class,
				() -> sessions.newSession("author", PASSWORDS[1], (Client) null));
		assertEquals(Boolean.FALSE, refusal.getPasswordRight());
		assertNull(HealdanPasswords.CURRENT.get());

		assertThrows(AuthenticationException.class,
				() -> sessions.newSession("nobody", PASSWORDS[1], (Client) null));
		assertNull(HealdanPasswords.CURRENT.get());

		sessions.newSession("author", PASSWORDS[0], (Client) null);
		assertNull(HealdanPasswords.CURRENT.get());

		UserDAO.get().jdbcUpdate("update ld_user set ld_passwordexpired = 1 where ld_username = 'author'");
		UserDAO.get().evict(User.class, UserDAO.get().getUser("author").getId());
		refusal = assertThrows(PasswordExpiredException.class,
				() -> sessions.newSession("author", PASSWORDS[0], (Client) null));
		assertEquals(Boolean.TRUE, refusal.getPasswordRight());
		assertNull(HealdanPasswords.CURRENT.get());
	}

	@Test
	public void testARunningSignInsTextTellsNothing() throws Exception {
		fromBefore("author", PASSWORDS[0]);
		try {
			HealdanPasswords.begin("author", PASSWORDS[0]);
			String text = HealdanPasswords.CURRENT.get().toString();
			assertFalse(text, text.contains(PASSWORDS[0]) || text.contains(HealdanKeys.hash(PASSWORDS[0])));
		} finally {
			HealdanPasswords.end();
		}
	}

	private static void awaitBlocked(Thread thread, Object lock) throws InterruptedException {
		long deadline = System.currentTimeMillis() + 30000L;
		while (System.currentTimeMillis() < deadline) {
			ThreadInfo info = ManagementFactory.getThreadMXBean().getThreadInfo(thread.threadId());
			if (info != null && info.getThreadState() == Thread.State.BLOCKED && info.getLockInfo() != null
					&& info.getLockInfo().getIdentityHashCode() == System.identityHashCode(lock))
				return;
			Thread.sleep(10L);
		}
		fail("The sign-in never waited for the lock");
	}

	// The 9.3.2 sync dropped upstream's own guard: whatever was typed was kept as the document's password for the session
	@Test
	public void testUnprotectRemembersNoDocumentWithoutAPassword() throws Exception {
		String sid = SessionManager.get().newSession("admin", "admin", (Client) null).getSid();
		DocumentManager documents = DocumentManager.get();
		assertTrue(documents.unprotect(sid, 3L, "anything"));
		assertTrue(documents.unprotect(sid, 3L, null));

		DocumentHistory history = new DocumentHistory();
		history.setUserId(1L);
		history.setUsername("admin");
		DocumentDAO.get().setPassword(3L, PASSWORDS[0], history);

		assertFalse(documents.unprotect(sid, 3L, "anything"));
		assertTrue(documents.unprotect(sid, 3L, PASSWORDS[0]));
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
