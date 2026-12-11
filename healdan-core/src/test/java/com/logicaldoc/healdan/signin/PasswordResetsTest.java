// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.signin;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.sql.SQLException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import javax.sql.DataSource;

import org.apache.logging.log4j.Level;
import org.junit.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import com.logicaldoc.core.communication.EMail;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.core.security.user.UserDAO;
import com.logicaldoc.core.security.user.UserSource;
import com.logicaldoc.healdan.AbstractHealdanTestCase;
import com.logicaldoc.healdan.support.HealdanFixtures;
import com.logicaldoc.healdan.support.LogCapture;
import com.logicaldoc.healdan.token.ApiTokens;
import com.logicaldoc.util.config.ContextProperties;
import com.logicaldoc.util.spring.Context;

import jakarta.mail.MessagingException;

/**
 * Reset links for the sign-in page's Forgot Password: who gets one, what is kept, how long it works and that it
 * works once.
 */
public class PasswordResetsTest extends AbstractHealdanTestCase {

	private static final String SERVER_URL = "server.url";

	private static final List<String> KEYS = List.of(SERVER_URL, "default.smtp.host", "default.smtp.sender",
			"smtp.nosend", "login.ignorecase", "default.gui.lostpassword.show");

	private final HealdanFixtures fx = new HealdanFixtures();

	private final List<EMail> emails = new CopyOnWriteArrayList<>();

	private final Map<String, String> saved = new HashMap<>();

	private User clerk;

	@Override
	public void setUp() throws IOException, SQLException, com.logicaldoc.util.plugin.PluginException {
		super.setUp();
		for (String key : KEYS)
			saved.put(key, config().getProperty(key));
		config().setProperty("smtp.nosend", "false");
		config().setProperty(SERVER_URL, "https://healdan.example");
		config().setProperty("default.smtp.host", "smtp.healdan.example");
		config().setProperty("default.smtp.sender", "office@healdan.example");
		SignInTestHooks.captureEmails(emails);
		try {
			clerk = fx.user("clerk", "Litigation");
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

	private static JdbcTemplate jdbc() {
		return new JdbcTemplate(Context.get(DataSource.class));
	}

	private List<EMail> request(String username) throws InterruptedException {
		int before = emails.size();
		PasswordResets.request(username);
		PasswordResetTestHooks.settle();
		return new ArrayList<>(emails.subList(before, emails.size()));
	}

	private static int rows() {
		return jdbc().queryForObject("select count(*) from hd_password_reset", Integer.class);
	}

	@Test
	public void testRequestSendsOneLinkToTheAccountsEmail() throws Exception {
		List<EMail> sent = request("clerk");

		assertEquals(1, sent.size());
		EMail email = sent.get(0);
		assertEquals("clerk@example.com", email.getRecipients().iterator().next().getAddress());
		assertTrue(email.getMessageText(), email.getMessageText().contains("https://healdan.example/signin/new-password#"));
		// The link chooses a password while it lasts, so no copy goes to the sent email's folder
		assertFalse(email.isHistoricyze());
		String token = PasswordResetTestHooks.tokenIn(email);
		assertTrue(token, token.matches("[A-Za-z0-9_-]{43}"));
		assertEquals(1, rows());
		assertEquals(ApiTokens.hash(token),
				jdbc().queryForObject("select hd_hash from hd_password_reset", String.class));
		List<String> columns = jdbc().queryForList("select hd_hash || hd_userid || hd_tenantid from hd_password_reset",
				String.class);
		assertFalse(columns.get(0).contains(token));
	}

	@Test
	public void testUsernameIsTrimmedAndFoundAsSignInFindsIt() throws Exception {
		config().setProperty("login.ignorecase", "true");
		assertEquals(1, request("  CLERK ").size());

		config().setProperty("login.ignorecase", "false");
		PasswordResetTestHooks.passTime(Duration.ofMinutes(2));
		assertEquals(0, request("  CLERK ").size());
		assertEquals(1, request(" clerk ").size());
	}

	@Test
	public void testNothingForUnknownProviderDisabledSystemOrEmailless() throws Exception {
		User oidc = fx.user("oidcer");
		jdbc().update("update ld_user set ld_source = ? where ld_id = ?", UserSource.OIDC.ordinal(), oidc.getId());
		UserDAO.get().evict(oidc.getId());
		User disabled = fx.user("disabled");
		disabled.setEnabled(false);
		UserDAO.get().store(disabled);
		User silent = fx.user("silent");
		silent.setEmail(null);
		UserDAO.get().store(silent);
		// CE's own system account, given an email so only its type keeps it out
		jdbc().update("update ld_user set ld_email = 'system@example.com', ld_enabled = 1 where ld_username = '_system'");
		UserDAO.get().evict(UserDAO.get().findByUsername("_system").getId());
		assertEquals(User.Type.SYSTEM, UserDAO.get().findByUsername("_system").getType());

		for (String name : List.of("nobody", "oidcer", "disabled", "silent", "_system", "", " "))
			assertEquals(name, 0, request(name).size());
		assertEquals(0, request(null).size());
		assertEquals(0, rows());
	}

	@Test
	public void testNothingWithoutPublicAddressEmailOrSetting() throws Exception {
		assertTrue(PasswordResets.offered());

		config().remove(SERVER_URL);
		assertFalse(PasswordResets.offered());
		assertEquals(0, request("clerk").size());
		config().setProperty(SERVER_URL, "https://healdan.example");

		config().setProperty("default.smtp.host", "localhost");
		assertFalse(PasswordResets.offered());
		assertEquals(0, request("clerk").size());
		config().setProperty("default.smtp.host", "smtp.healdan.example");

		config().setProperty("default.gui.lostpassword.show", "false");
		assertFalse(PasswordResets.offered());
		assertEquals(0, request("clerk").size());
		assertEquals(0, rows());
	}

	@Test
	public void testNewRequestReplacesTheOldLink() throws Exception {
		String first = PasswordResetTestHooks.tokenIn(request("clerk").get(0));
		PasswordResetTestHooks.passTime(Duration.ofSeconds(61));

		List<EMail> sent = request("clerk");

		assertEquals(1, sent.size());
		assertEquals(Optional.empty(), PasswordResets.check(first));
		assertEquals(Optional.of("clerk"), PasswordResets.check(PasswordResetTestHooks.tokenIn(sent.get(0))));
	}

	@Test
	public void testNoSecondEmailWithinAMinute() throws Exception {
		String first = PasswordResetTestHooks.tokenIn(request("clerk").get(0));
		PasswordResetTestHooks.passTime(Duration.ofSeconds(30));

		assertEquals(0, request("clerk").size());

		assertEquals(Optional.of("clerk"), PasswordResets.check(first));
		assertEquals(1, rows());
	}

	@Test
	public void testALinkForAnAccountNoLongerEligibleIsNoLink() throws Exception {
		List<String> changes = new ArrayList<>();
		for (String update : List.of("ld_enabled = 0", "ld_source = " + UserSource.OIDC.ordinal(),
				"ld_type = " + User.Type.SYSTEM.ordinal())) {
			jdbc().update("update ld_user set ld_enabled = 1, ld_source = 0, ld_type = 0 where ld_id = ?",
					clerk.getId());
			UserDAO.get().evict(User.class, clerk.getId());
			jdbc().update("delete from hd_password_reset");
			PasswordResetTestHooks.passTime(Duration.ofMinutes(2));
			String token = PasswordResetTestHooks.tokenIn(request("clerk").get(0));
			assertTrue(PasswordResets.check(token).isPresent());

			jdbc().update("update ld_user set " + update + " where ld_id = ?", clerk.getId());
			UserDAO.get().evict(User.class, clerk.getId());

			assertFalse(update, PasswordResets.check(token).isPresent());
			assertFalse(update, PasswordResets.complete(token, u -> {
				changes.add(u.getUsername());
				return u.getUsername();
			}).isPresent());
			assertTrue(changes.isEmpty());
			assertEquals(0, (int) jdbc().queryForObject("select count(*) from hd_password_reset where hd_used is not null",
					Integer.class));
		}
	}

	@Test
	public void testAPasswordChangedAnotherWayVoidsTheLink() throws Exception {
		String token = PasswordResetTestHooks.tokenIn(request("clerk").get(0));

		// As the person's own Change Password or an administrator's Reset Password stores one
		User user = UserDAO.get().findById(clerk.getId(), true);
		user.setDecodedPassword("Another-Pw7#Kq-Zm");
		UserDAO.get().store(user);

		assertEquals(Optional.empty(), PasswordResets.check(token));
		assertEquals(Optional.empty(), PasswordResets.complete(token, User::getUsername));
	}

	@Test
	public void testAStoreThatChangesNoPasswordLeavesTheLink() throws Exception {
		String token = PasswordResetTestHooks.tokenIn(request("clerk").get(0));

		User user = UserDAO.get().findById(clerk.getId(), true);
		user.setFirstName("Changed");
		UserDAO.get().store(user);

		assertEquals(Optional.of("clerk"), PasswordResets.check(token));
	}

	@Test
	public void testCheckAndExpiry() throws Exception {
		String token = PasswordResetTestHooks.tokenIn(request("clerk").get(0));
		assertEquals(Optional.of("clerk"), PasswordResets.check(token));
		assertEquals(Optional.empty(), PasswordResets.check("nonsense"));
		assertEquals(Optional.empty(), PasswordResets.check(null));

		PasswordResetTestHooks.passTime(Duration.ofMinutes(16));

		assertEquals(Optional.empty(), PasswordResets.check(token));
		assertEquals(Optional.empty(), PasswordResets.complete(token, User::getUsername));
	}

	@Test
	public void testOldRowsAreDeleted() throws Exception {
		request("clerk");
		PasswordResetTestHooks.passTime(Duration.ofDays(2));

		request("clerk");

		assertEquals(1, rows());
	}

	@Test
	public void testCompleteIsOnceAndRollsBackOnRefusal() throws Exception {
		String token = PasswordResetTestHooks.tokenIn(request("clerk").get(0));

		assertThrows(IllegalArgumentException.class, () -> PasswordResets.complete(token, u -> {
			throw new IllegalArgumentException();
		}));
		assertEquals(Optional.of("clerk"), PasswordResets.check(token));

		assertEquals(Optional.of("clerk"), PasswordResets.complete(token, User::getUsername));
		assertEquals(Optional.empty(), PasswordResets.check(token));
		assertEquals(Optional.empty(), PasswordResets.complete(token, User::getUsername));
	}

	@Test
	public void testTheTokenIsInNoLogLine() throws Exception {
		List<String> lines = new ArrayList<>();
		String token;
		config().setProperty("login.ignorecase", "true");
		try (LogCapture root = LogCapture.root(); LogCapture own = LogCapture.of(PasswordResets.class, Level.DEBUG)) {
			EMail email = request("  Clerk  ").isEmpty() ? null : emails.get(0);
			assertNotNull(email);
			token = PasswordResetTestHooks.tokenIn(email);
			assertTrue(PasswordResets.complete(token, User::getUsername).isPresent());
			lines.addAll(root.lines());
			lines.addAll(own.lines());
		}

		String id = String.valueOf(clerk.getId());
		assertTrue(lines.toString(), lines.stream().anyMatch(l -> l.startsWith("INFO") && l.contains(id)));
		for (String line : lines) {
			assertFalse(line, line.contains(token));
			assertFalse(line, line.toLowerCase().contains("clerk"));
		}
	}

	@Test
	public void testAnEmailThatCantGoIsLoggedWithWhy() throws Exception {
		OutgoingEmail.sender = email -> {
			throw new MessagingException("The mail server refused it in a test");
		};
		List<String> lines;
		try (LogCapture own = LogCapture.of(PasswordResets.class)) {
			PasswordResets.request("clerk");
			PasswordResetTestHooks.settle();
			lines = own.lines();
		}

		String id = String.valueOf(clerk.getId());
		assertTrue(lines.toString(), lines.stream().anyMatch(l -> l.startsWith("ERROR") && l.contains(id)
				&& l.contains("MessagingException: The mail server refused it in a test")));
	}

	@Test
	public void testTwoCompletesAtOnceOneWins() throws Exception {
		String token = PasswordResetTestHooks.tokenIn(request("clerk").get(0));
		CyclicBarrier barrier = new CyclicBarrier(2);
		ExecutorService pool = Executors.newFixedThreadPool(2);
		try {
			List<Future<Optional<String>>> results = new ArrayList<>();
			for (int i = 0; i < 2; i++)
				results.add(pool.submit(() -> PasswordResets.complete(token, u -> {
					try {
						// The row's lock keeps the other out, so the first waits out the timeout alone
						barrier.await(1, TimeUnit.SECONDS);
					} catch (TimeoutException e) {
						// Expected for the one that holds the lock
					} catch (Exception e) {
						throw new IllegalStateException(e);
					}
					return u.getUsername();
				})));
			int present = 0;
			for (Future<Optional<String>> result : results)
				if (result.get(30, TimeUnit.SECONDS).isPresent())
					present++;
			assertEquals(1, present);
		} finally {
			pool.shutdownNow();
		}
	}

	@Test
	public void testTwoRequestsAtOnceSendOneLink() throws Exception {
		CyclicBarrier barrier = new CyclicBarrier(2);
		ExecutorService pool = Executors.newFixedThreadPool(2);
		try {
			List<Future<?>> requests = new ArrayList<>();
			for (int i = 0; i < 2; i++)
				requests.add(pool.submit(() -> {
					barrier.await(10, TimeUnit.SECONDS);
					PasswordResets.request("clerk");
					return null;
				}));
			for (Future<?> request : requests)
				request.get(30, TimeUnit.SECONDS);
		} finally {
			pool.shutdownNow();
		}
		PasswordResetTestHooks.settle();

		assertEquals(1, emails.size());
		assertEquals(1, rows());
		assertEquals(1, jdbc().queryForObject("select count(*) from hd_password_reset where hd_used is null",
				Integer.class).intValue());
	}
}
