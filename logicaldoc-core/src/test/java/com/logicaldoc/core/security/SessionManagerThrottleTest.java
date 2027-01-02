// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.core.security;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.io.IOException;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.springframework.security.authentication.CredentialsExpiredException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import com.logicaldoc.core.AbstractCoreTestCase;
import com.logicaldoc.core.FakeMailServer;
import com.logicaldoc.core.LogCapture;
import com.logicaldoc.core.PersistenceException;
import com.logicaldoc.core.communication.EMailSender;
import com.logicaldoc.core.communication.MessageTemplate;
import com.logicaldoc.core.communication.MessageTemplateDAO;
import com.logicaldoc.core.security.apikey.ApiKey;
import com.logicaldoc.core.security.apikey.ApiKeyDAO;
import com.logicaldoc.core.security.authentication.ApiKeyBlockedException;
import com.logicaldoc.core.security.authentication.IPBlockedException;
import com.logicaldoc.core.security.authentication.PasswordExpiredException;
import com.logicaldoc.core.security.authentication.UsernameBlockedException;
import com.logicaldoc.core.security.authentication.WrongPasswordException;
import com.logicaldoc.core.security.spring.LDAuthenticationDetails;
import com.logicaldoc.core.security.spring.LDAuthenticationProvider;
import com.logicaldoc.core.security.spring.SessionFilter;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.core.security.user.UserDAO;
import com.logicaldoc.core.security.user.UserEvent;
import com.logicaldoc.core.security.user.UserHistory;
import com.logicaldoc.util.config.ContextProperties;
import com.logicaldoc.util.plugin.PluginException;
import com.logicaldoc.util.spring.Context;

import jakarta.servlet.FilterChain;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.HttpSession;

/**
 * Sign-in goes through the login throttle on every route
 * ({@link SessionManager#newSession}).
 */
public class SessionManagerThrottleTest extends AbstractCoreTestCase {

	private static final String PASSWORD = "Thr0ttle-Test!";

	private static final String[] KEYS = { "throttle.enabled", "throttle.username.max", "throttle.username.wait",
			"throttle.ip.max", "throttle.ip.wait", "throttle.apikey.max", "throttle.apikey.wait",
			"throttle.username.disableuser", "throttle.alert.recipients", "login.ignorecase" };

	// How long an alert takes at most: CE sends it from a task scheduled 500 ms ahead
	private static final long ALERT_WAIT_MS = 10000L;

	// How long to wait for an alert that mustn't come
	private static final long SETTLE_MS = 1500L;

	private final Map<String, String> saved = new HashMap<>();

	private Client outside;

	private Client server;

	@Before
	@Override
	public void setUp() throws IOException, SQLException, PluginException {
		super.setUp();
		ContextProperties config = Context.get().getConfig();
		for (String key : KEYS)
			saved.put(key, config.getProperty(key));
		config.setProperty("throttle.enabled", "true");
		config.setProperty("throttle.username.max", "5");
		config.setProperty("throttle.username.wait", "15");
		config.setProperty("throttle.ip.max", "20");
		config.setProperty("throttle.ip.wait", "15");
		config.setProperty("throttle.username.disableuser", "false");
		config.setProperty("throttle.alert.recipients", "admin");

		// CE ships no alert template; this one names what it's about
		MessageTemplate template = new MessageTemplate();
		template.setName("bfa.alert");
		template.setLanguage("en");
		template.setSubject("alert:$!suspectedUsername:$!suspectedIp:$!suspectedApiKey");
		template.setBody("$!suspectedUsername");
		try {
			MessageTemplateDAO.get().store(template);
		} catch (PersistenceException e) {
			throw new IllegalStateException(e);
		}

		outside = new Client("c1", "10.0.0.9", "host");
		server = new Client("c2", "127.0.0.1", "localhost");

		try (Connection con = getConnection(); Statement st = con.createStatement()) {
			st.executeUpdate("update ld_user set ld_password = '%s' where ld_id = 4"
					.formatted(HealdanKeys.hash(PASSWORD)));
		} catch (Exception e) {
			throw new IllegalStateException(e);
		}
	}

	@After
	@Override
	public void tearDown() throws IOException {
		ContextProperties config = Context.get().getConfig();
		for (String key : KEYS) {
			// A key the test configuration lacks goes again, rather than keeping this test's value
			if (saved.get(key) != null)
				config.setProperty(key, saved.get(key));
			else
				config.remove(key);
		}
		RequestContextHolder.resetRequestAttributes();
		super.tearDown();
	}

	private void fail(String username, Client client) {
		assertThrows(WrongPasswordException.class,
				() -> SessionManager.get().newSession(username, "wrong", client));
	}

	private Session signIn(String username, String password, Client client) {
		return SessionManager.get().newSession(username, password, client);
	}

	// The test context stores timestamps in Europe/Rome (hibernate.jdbc.time_zone)
	private void age(String counter, int minutes) throws SQLException {
		try (Connection con = getConnection();
				PreparedStatement ps = con
						.prepareStatement("update ld_sequence set ld_lastmodified = ? where ld_name = ?")) {
			ps.setTimestamp(1, Timestamp.valueOf(LocalDateTime.now(ZoneId.of("Europe/Rome")).minusMinutes(minutes)));
			ps.setString(2, counter);
			ps.executeUpdate();
		}
	}

	private long count(String counter) throws SQLException {
		try (Connection con = getConnection();
				PreparedStatement ps = con.prepareStatement("select ld_value from ld_sequence where ld_name = ?")) {
			ps.setString(1, counter);
			try (ResultSet rs = ps.executeQuery()) {
				return rs.next() ? rs.getLong(1) : -1L;
			}
		}
	}

	private Timestamp modified(String counter) throws SQLException {
		try (Connection con = getConnection();
				PreparedStatement ps = con
						.prepareStatement("select ld_lastmodified from ld_sequence where ld_name = ?")) {
			ps.setString(1, counter);
			try (ResultSet rs = ps.executeQuery()) {
				assertTrue(rs.next());
				return rs.getTimestamp(1);
			}
		}
	}

	// The comments of a user's LOGIN_FAILED history, oldest first
	private List<String> failures(long userId) throws SQLException {
		List<String> comments = new ArrayList<>();
		try (Connection con = getConnection();
				PreparedStatement ps = con.prepareStatement(
						"select ld_comment from ld_user_history where ld_userid = ? and ld_event = ? order by ld_id")) {
			ps.setLong(1, userId);
			ps.setString(2, UserEvent.LOGIN_FAILED.toString());
			try (ResultSet rs = ps.executeQuery()) {
				while (rs.next())
					comments.add(rs.getString(1));
			}
		}
		return comments;
	}

	private String lastFailure(long userId) throws SQLException {
		List<String> comments = failures(userId);
		return comments.isEmpty() ? null : comments.get(comments.size() - 1);
	}

	// The subjects of the alerts sent so far, oldest first
	private List<String> alerts() throws SQLException {
		List<String> subjects = new ArrayList<>();
		try (Connection con = getConnection();
				PreparedStatement ps = con.prepareStatement(
						"select ld_subject from ld_systemmessage where ld_subject like 'alert:%' order by ld_id")) {
			try (ResultSet rs = ps.executeQuery()) {
				while (rs.next())
					subjects.add(rs.getString(1));
			}
		}
		return subjects;
	}

	// The alerts once there are at least that many, or after the alert wait
	private List<String> awaitAlerts(int expected) throws SQLException, InterruptedException {
		long deadline = System.currentTimeMillis() + ALERT_WAIT_MS;
		while (alerts().size() < expected && System.currentTimeMillis() < deadline)
			Thread.sleep(100);
		Thread.sleep(SETTLE_MS);
		return alerts();
	}

	private String body(String subject) throws SQLException {
		try (Connection con = getConnection();
				PreparedStatement ps = con
						.prepareStatement("select ld_messagetext from ld_systemmessage where ld_subject = ?")) {
			ps.setString(1, subject);
			try (ResultSet rs = ps.executeQuery()) {
				assertTrue(rs.next());
				return rs.getString(1);
			}
		}
	}

	// A failed sign-in of any kind, such as for an unknown username
	private void failAny(String username, Client client) {
		assertThrows(com.logicaldoc.core.security.authentication.AuthenticationException.class,
				() -> SessionManager.get().newSession(username, "wrong", client));
	}

	// Failures for that many different usernames, so that none of them gets blocked
	private void failFrom(Client client, int times) {
		for (int i = 0; i < times; i++)
			failAny("u" + i, client);
	}

	@Test
	public void testFiveWrongPasswordsBlockTheUsername() {
		for (int i = 0; i < 5; i++)
			fail("author", outside);
		assertThrows(UsernameBlockedException.class, () -> signIn("author", PASSWORD, outside));
	}

	@Test
	public void testBlockedAttemptIsNotCounted() throws SQLException {
		for (int i = 0; i < 5; i++)
			fail("author", outside);
		String counter = LoginThrottle.LOGINFAIL_USERNAME + "author";
		age(counter, 14);
		Timestamp before = modified(counter);

		assertThrows(UsernameBlockedException.class, () -> signIn("author", PASSWORD, outside));
		assertThrows(UsernameBlockedException.class, () -> signIn("author", "wrong", outside));

		assertEquals(5L, count(counter));
		assertEquals(before, modified(counter));
	}

	// The old login page tells a blocked user why from the last LOGIN_FAILED comment
	@Test
	public void testBlockedAttemptIsLogged() throws SQLException {
		for (int i = 0; i < 5; i++)
			fail("author", outside);
		String counter = LoginThrottle.LOGINFAIL_USERNAME + "author";
		age(counter, 14);
		Timestamp before = modified(counter);
		int logged = failures(4L).size();

		assertThrows(UsernameBlockedException.class, () -> signIn("author", PASSWORD, outside));

		assertEquals(logged + 1, failures(4L).size());
		assertEquals("usernameblocked", lastFailure(4L));
		assertEquals(5L, count(counter));
		assertEquals(before, modified(counter));
	}

	@Test
	public void testBlockLiftsAfterTheWait() throws SQLException {
		for (int i = 0; i < 5; i++)
			fail("author", outside);
		String counter = LoginThrottle.LOGINFAIL_USERNAME + "author";
		age(counter, 16);

		assertNotNull(signIn("author", PASSWORD, outside));
		assertEquals(-1L, count(counter));
	}

	@Test
	public void testSuccessClearsTheCount() {
		for (int i = 0; i < 4; i++)
			fail("author", outside);
		assertNotNull(signIn("author", PASSWORD, outside));
		for (int i = 0; i < 4; i++)
			fail("author", outside);
		assertNotNull(signIn("author", PASSWORD, outside));
	}

	// The chain checks the password of the name before an impersonation's '>', so every way of writing a name
	// counts against that account
	@Test
	public void testNameVariantsShareTheCount() {
		for (String variant : new String[] { "author>admin", "author>boss", " author", "author >x", "author\t" })
			failAny(variant, outside);
		assertThrows(UsernameBlockedException.class, () -> signIn("author", PASSWORD, outside));
	}

	@Test
	public void testCaseVariantsShareTheCountWhenSignInIgnoresCase() {
		Context.get().getConfig().setProperty("login.ignorecase", "true");
		for (String variant : new String[] { "Author", "AUTHOR", "aUthor", "auThor", "autHor" })
			fail(variant, outside);
		assertThrows(UsernameBlockedException.class, () -> signIn("author", PASSWORD, outside));
	}

	// One account's success mustn't reset an attack on other accounts from the same address
	@Test
	public void testSuccessKeepsARecentAddressCount() {
		failFrom(outside, 19);
		assertNotNull(signIn("author", PASSWORD, outside));
		failAny("u19", outside);

		assertThrows(IPBlockedException.class, () -> signIn("author", PASSWORD, outside));
	}

	@Test
	public void testSuccessClearsAQuietAddressCount() throws SQLException {
		failFrom(outside, 19);
		String counter = LoginThrottle.LOGINFAIL_IP + outside.getAddress();
		age(counter, 16);

		assertNotNull(signIn("author", PASSWORD, outside));
		assertEquals(-1L, count(counter));
	}

	@Test
	public void testTwentyFailuresBlockTheAddress() throws SQLException {
		String[] names = { "u1", "u2", "u3", "u4", "u5" };
		for (String name : names)
			for (int i = 0; i < 4; i++)
				assertThrows(com.logicaldoc.core.security.authentication.AuthenticationException.class,
						() -> signIn(name, "wrong", outside));

		assertThrows(IPBlockedException.class, () -> signIn("author", PASSWORD, outside));
		assertEquals("ipblocked", lastFailure(4L));
		Client other = new Client("c3", "10.0.0.10", "host");
		assertNotNull(signIn("author", PASSWORD, other));
	}

	@Test
	public void testAdminFromTheServerIsNeverBlocked() {
		for (int i = 0; i < 6; i++)
			fail("admin", server);
		assertNotNull(signIn("admin", "admin", server));
	}

	// Healdan has no API keys (issue #390): one LogicalDOC's API Keys screen made never signs in, alone, beside the
	// right password or as another account, and nor does anything else in a key's form. It isn't counted
	@Test
	public void testApiKeyNeverSignsIn() throws Exception {
		ApiKey key = new ApiKey(4L, "AuthorKey");
		ApiKeyDAO.get().store(key);
		String made = key.getDecodedKey();
		String refusal = HealdanThrottle.ApiKeyRefusedException.MESSAGE;

		for (int i = 0; i < 25; i++) {
			com.logicaldoc.core.security.authentication.AuthenticationException e = assertThrows(
					com.logicaldoc.core.security.authentication.AuthenticationException.class,
					() -> SessionManager.get().newSession(made, outside));
			assertEquals(refusal, e.getMessage());
			assertFalse(e.mustRecordFailure());
		}
		assertEquals(refusal, assertThrows(com.logicaldoc.core.security.authentication.AuthenticationException.class,
				() -> SessionManager.get().newSession("author", PASSWORD, made, outside)).getMessage());
		assertEquals(refusal, assertThrows(com.logicaldoc.core.security.authentication.AuthenticationException.class,
				() -> SessionManager.get().newSession(made + ">admin", outside)).getMessage());
		assertEquals(refusal, assertThrows(com.logicaldoc.core.security.authentication.AuthenticationException.class,
				() -> SessionManager.get().newSession("ld-0123456789abcdef0123456789abcdef", outside)).getMessage());

		assertEquals(-1L, count(LoginThrottle.LOGINFAIL_IP + outside.getAddress()));
		assertEquals(-1L, count(LoginThrottle.LOGINFAIL_USERNAME + "author"));
		assertEquals(-1L, count(LoginThrottle.LOGINFAIL_APIKEY + HealdanKeys.hash(made)));
		assertEquals(0, SessionManager.get().countOpened("author"));
		// The address isn't blocked, and the password signs in as before
		assertNotNull(signIn("author", PASSWORD, outside));

		// Refused with the throttle off too: it's no limit
		Context.get().getConfig().setProperty("throttle.enabled", "false");
		assertEquals(refusal, assertThrows(com.logicaldoc.core.security.authentication.AuthenticationException.class,
				() -> SessionManager.get().newSession(made, outside)).getMessage());
	}

	// CE's session filter doesn't try an API key from X-API-KEY (issue #390): a script still sending one at every
	// request goes on signed out, with no error logged (the Admin app's Errors screen lists each), no failed sign-in
	// recorded and nothing counted
	@Test
	public void testSessionFilterLeavesAnApiKeyAlone() throws Exception {
		ApiKey key = new ApiKey(4L, "AuthorKey");
		ApiKeyDAO.get().store(key);
		HttpServletRequest request = mock(HttpServletRequest.class);
		when(request.getHeader(SessionManager.HEADER_APIKEY)).thenReturn(key.getDecodedKey());
		when(request.getSession(true)).thenReturn(mock(HttpSession.class));
		HttpServletResponse response = mock(HttpServletResponse.class);
		FilterChain chain = mock(FilterChain.class);
		long failedBefore = failedSignIns();

		SecurityContextHolder.clearContext();
		try (LogCapture log = new LogCapture(SessionFilter.class)) {
			new SessionFilter().doFilter(request, response, chain);
			assertEquals(List.of(), log.getLines());
		}

		verify(chain).doFilter(request, response);
		assertNull(SecurityContextHolder.getContext().getAuthentication());
		assertEquals(0, SessionManager.get().countOpened("author"));
		assertEquals(failedBefore, failedSignIns());
		assertEquals(-1L, count(LoginThrottle.LOGINFAIL_APIKEY + HealdanKeys.hash(key.getDecodedKey())));
	}

	// Every failed sign-in recorded, whoever's
	private long failedSignIns() throws SQLException {
		try (Connection con = getConnection();
				PreparedStatement ps = con
						.prepareStatement("select count(*) from ld_user_history where ld_event = ?")) {
			ps.setString(1, UserEvent.LOGIN_FAILED.toString());
			try (ResultSet rs = ps.executeQuery()) {
				rs.next();
				return rs.getLong(1);
			}
		}
	}

	@Test
	public void testFormLoginIsBlocked() throws SQLException {
		for (int i = 0; i < 5; i++)
			fail("author", outside);

		HttpServletRequest request = mock(HttpServletRequest.class);
		when(request.getRemoteAddr()).thenReturn("10.0.0.9");
		when(request.getRemoteHost()).thenReturn("host");
		when(request.getSession(true)).thenReturn(mock(jakarta.servlet.http.HttpSession.class));
		RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));

		UsernamePasswordAuthenticationToken token = new UsernamePasswordAuthenticationToken("author", PASSWORD);
		token.setDetails(new LDAuthenticationDetails(request));
		assertThrows(CredentialsExpiredException.class, () -> new LDAuthenticationProvider().authenticate(token));
		assertEquals("usernameblocked", lastFailure(4L));
	}

	@Test
	public void testBlockedKeySignInIsLogged() throws Exception {
		ApiKey key = new ApiKey(4L, "AuthorKey");
		ApiKeyDAO.get().store(key);
		String[] names = { "u1", "u2", "u3", "u4", "u5" };
		for (String name : names)
			for (int i = 0; i < 4; i++)
				assertThrows(com.logicaldoc.core.security.authentication.AuthenticationException.class,
						() -> signIn(name, "wrong", outside));
		String counter = LoginThrottle.LOGINFAIL_IP + outside.getAddress();
		age(counter, 14);
		Timestamp before = modified(counter);

		assertThrows(IPBlockedException.class, () -> SessionManager.get().newSession(key.getDecodedKey(), outside));

		try (Connection con = getConnection();
				PreparedStatement ps = con.prepareStatement(
						"select count(*) from ld_user_history where ld_event = ? and ld_comment = 'ipblocked'")) {
			ps.setString(1, UserEvent.LOGIN_FAILED.toString());
			try (ResultSet rs = ps.executeQuery()) {
				assertTrue(rs.next());
				assertEquals(1L, rs.getLong(1));
			}
		}
		assertEquals(20L, count(counter));
		assertEquals(before, modified(counter));
	}

	@Test
	public void testFormLoginWithExistingSessionDoesNotClear() {
		for (int i = 0; i < 4; i++)
			fail("author", outside);
		Session admin = signIn("admin", "admin", server);

		HttpServletRequest request = mock(HttpServletRequest.class);
		when(request.getRemoteAddr()).thenReturn("10.0.0.9");
		when(request.getRemoteHost()).thenReturn("host");
		when(request.getHeader(SessionManager.PARAM_SID)).thenReturn(admin.getSid());
		when(request.getSession(true)).thenReturn(mock(jakarta.servlet.http.HttpSession.class));
		RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));

		// No password is checked here: the request just carries someone's valid session
		UsernamePasswordAuthenticationToken token = new UsernamePasswordAuthenticationToken("author", "anything");
		token.setDetails(new LDAuthenticationDetails(request));
		new LDAuthenticationProvider().authenticate(token);

		fail("author", outside);
		assertThrows(UsernameBlockedException.class, () -> signIn("author", PASSWORD, outside));
	}

	// One alert when the block starts, not one per blocked attempt
	@Test
	public void testOneAlertWhenAUsernameBlockStarts() throws Exception {
		for (int i = 0; i < 4; i++)
			fail("author", outside);
		assertEquals(List.of(), awaitAlerts(0));

		fail("author", outside);
		for (int i = 0; i < 3; i++)
			assertThrows(UsernameBlockedException.class, () -> signIn("author", PASSWORD, outside));

		assertEquals(List.of("alert:author::"), awaitAlerts(1));
	}

	@Test
	public void testOneAlertWhenAnAddressBlockStarts() throws Exception {
		failFrom(outside, 19);
		assertEquals(List.of(), awaitAlerts(0));

		failAny("u19", outside);
		for (int i = 0; i < 3; i++)
			assertThrows(IPBlockedException.class, () -> signIn("author", PASSWORD, outside));

		assertEquals(List.of("alert::10.0.0.9:"), awaitAlerts(1));
	}

	// A block that lifted and started again is a new block
	@Test
	public void testAnotherAlertWhenABlockStartsAgain() throws Exception {
		for (int i = 0; i < 5; i++)
			fail("author", outside);
		assertEquals(1, awaitAlerts(1).size());
		age(LoginThrottle.LOGINFAIL_USERNAME + "author", 16);

		for (int i = 0; i < 5; i++)
			fail("author", outside);

		assertEquals(List.of("alert:author::", "alert:author::"), awaitAlerts(2));
	}

	// boss has no address, and comes first: admin is still emailed
	@Test
	public void testAlertSkipsARecipientWithNoAddress() throws Exception {
		try (Connection con = getConnection(); Statement st = con.createStatement()) {
			st.executeUpdate("update ld_user set ld_email = '' where ld_username = 'boss'");
			st.executeUpdate("update ld_user set ld_email = 'admin@acme.com' where ld_username = 'admin'");
		}
		Context.get().getConfig().setProperty("throttle.alert.recipients", "boss,admin");

		try (FakeMailServer server = new FakeMailServer();
				LogCapture sender = new LogCapture(EMailSender.class);
				LogCapture throttle = new LogCapture(LoginThrottle.class)) {
			for (int i = 0; i < 5; i++)
				fail("author", outside);
			assertEquals(2, awaitAlerts(2).size());

			assertEquals(List.of("admin@acme.com"), server.getRecipients());
			assertEquals(List.of(), sender.getLines().stream().filter(line -> line.startsWith("ERROR")).toList());
			assertTrue(throttle.getLines().contains(
					"WARN The brute force alert's recipient boss has no email address, or still the admin@admin.net it came with, so no email was sent to them"));
		}
	}

	// admin@admin.net is the address LogicalDOC ships admin with: nobody at the firm reads it
	@Test
	public void testAlertSkipsTheShippedAddress() throws Exception {
		try (Connection con = getConnection(); Statement st = con.createStatement()) {
			st.executeUpdate("update ld_user set ld_email = 'admin@admin.net' where ld_username = 'admin'");
			st.executeUpdate("update ld_user set ld_email = 'boss@acme.com' where ld_username = 'boss'");
		}
		Context.get().getConfig().setProperty("throttle.alert.recipients", "admin,boss");

		try (FakeMailServer server = new FakeMailServer();
				LogCapture sender = new LogCapture(EMailSender.class);
				LogCapture throttle = new LogCapture(LoginThrottle.class)) {
			for (int i = 0; i < 5; i++)
				fail("author", outside);
			assertEquals(2, awaitAlerts(2).size());

			assertEquals(List.of("boss@acme.com"), server.getRecipients());
			assertEquals(List.of(), sender.getLines().stream().filter(line -> line.startsWith("ERROR")).toList());
			assertTrue(throttle.getLines().contains(
					"WARN The brute force alert's recipient admin has no email address, or still the admin@admin.net it came with, so no email was sent to them"));
		}
	}

	// The username is whatever the client typed, and the alert is HTML. (No '>': the chain would read the name
	// before it as an impersonation's account.)
	@Test
	public void testAlertEscapesTheUsername() throws Exception {
		for (int i = 0; i < 5; i++)
			failAny("<img src=x onerror=alert(1) &", outside);

		List<String> alerts = awaitAlerts(1);
		assertEquals(List.of("alert:&lt;img src=x onerror=alert(1) &amp;::"), alerts);
		assertEquals("&lt;img src=x onerror=alert(1) &amp;", body(alerts.get(0)));
	}

	// ld_sequence never holds a key a sign-in carried: its counter is named after the key's SHA-256
	@Test
	public void testKeyCounterIsNamedByTheKeysDigest() throws Exception {
		String key = "0123456789abcdef0123456789abcdef";
		assertThrows(com.logicaldoc.core.security.authentication.AuthenticationException.class,
				() -> SessionManager.get().newSession("author", "wrong", key, outside));

		assertEquals(-1L, count(LoginThrottle.LOGINFAIL_APIKEY + key));
		assertEquals(1L, count(LoginThrottle.LOGINFAIL_APIKEY + HealdanKeys.hash(key)));
	}

	@Test
	public void testRepeatedWrongKeyIsBlocked() throws Exception {
		Context.get().getConfig().setProperty("throttle.apikey.max", "3");
		Context.get().getConfig().setProperty("throttle.apikey.wait", "15");
		String key = "0123456789abcdef0123456789abcdef";
		for (int i = 0; i < 3; i++)
			assertThrows(com.logicaldoc.core.security.authentication.AuthenticationException.class,
					() -> SessionManager.get().newSession("author", "wrong", key, outside));

		assertThrows(ApiKeyBlockedException.class,
				() -> SessionManager.get().newSession("author", "wrong", key, outside));
		// A key's block alerts nobody: Healdan has no API keys for an alert to name (issue #390)
		assertEquals(List.of(), awaitAlerts(0));
	}

	// The API Keys screen's label for a key of this install, so an admin can tell which one
	@Test
	public void testKeyLabel() throws Exception {
		ApiKey key = new ApiKey(4L, "AuthorKey");
		ApiKeyDAO.get().store(key);

		assertEquals(key.getLabel(), HealdanThrottle.keyLabel(key.getDecodedKey()));
		assertEquals("unknown", HealdanThrottle.keyLabel("ld-0123456789abcdef0123456789abcdef"));
	}

	/**
	 * A database's message is logged as text, never read as a format: one
	 * holding {} would otherwise take the exception into the message and log it
	 * without its stack trace
	 */
	@Test
	public void testDataErrorsAreLoggedAsText() throws Exception {
		ApiKeyDAO failing = mock(ApiKeyDAO.class);
		when(failing.findByKey(org.mockito.ArgumentMatchers.anyString()))
				.thenThrow(new PersistenceException("Can't read the row {} of ld_apikey"));
		List<org.apache.logging.log4j.core.LogEvent> events = new java.util.concurrent.CopyOnWriteArrayList<>();
		org.apache.logging.log4j.core.Logger logger = (org.apache.logging.log4j.core.Logger) org.apache.logging.log4j.LogManager
				.getLogger(HealdanThrottle.class);
		org.apache.logging.log4j.core.appender.AbstractAppender appender = new org.apache.logging.log4j.core.appender.AbstractAppender(
				"throttle-capture", null, null, true, org.apache.logging.log4j.core.config.Property.EMPTY_ARRAY) {
			@Override
			public void append(org.apache.logging.log4j.core.LogEvent event) {
				events.add(event.toImmutable());
			}
		};
		appender.start();
		logger.addAppender(appender);
		try (org.mockito.MockedStatic<Context> context = org.mockito.Mockito.mockStatic(Context.class,
				org.mockito.Mockito.CALLS_REAL_METHODS)) {
			context.when(() -> Context.get(ApiKeyDAO.class)).thenReturn(failing);

			assertEquals("unknown", HealdanThrottle.keyLabel("ld-0123456789abcdef0123456789abcdef"));
		} finally {
			logger.removeAppender(appender);
			appender.stop();
		}

		assertEquals(1, events.size());
		assertEquals("Can't read the row {} of ld_apikey", events.get(0).getMessage().getFormattedMessage());
		assertTrue(events.get(0).getThrown() instanceof PersistenceException);
	}

	// Marks author's password as one that has to change, as an administrator's reset does
	private void mustChange() throws SQLException {
		try (Connection con = getConnection(); Statement st = con.createStatement()) {
			st.executeUpdate("update ld_user set ld_passwordexpired = 1 where ld_id = 4");
		}
		// The edit went round Hibernate, so a copy of author it already holds would say otherwise
		UserDAO.get().evict(User.class, 4L);
	}

	// Gives author a password the way the password screens do, through the user DAO
	private void setPassword(String password, boolean mustChange) throws Exception {
		User user = UserDAO.get().findById(4L, true);
		user.setDecodedPassword(password);
		user.setPasswordChanged(new Date());
		user.setPasswordExpired(mustChange);
		UserHistory history = new UserHistory();
		history.setUser(user);
		history.setEvent(UserEvent.PASSWORDCHANGED);
		UserDAO.get().store(user, history);
	}

	// The owner's walkthrough of 2026-11-13: four mistakes, an administrator's reset, then the reset password, which
	// has to change. It was counted as the fifth failure, so the password the person then chose was refused.
	@Test
	public void testResetPasswordAfterMistakesSignsIn() throws Exception {
		for (int i = 0; i < 4; i++)
			fail("author", outside);
		setPassword("Res3t-By-Admin!", true);

		assertThrows(PasswordExpiredException.class, () -> signIn("author", "Res3t-By-Admin!", outside));
		// The old login page reads why from the last LOGIN_FAILED comment
		assertEquals("passwordexpired", lastFailure(4L));

		setPassword("Ch0sen-By-Them!", false);
		assertNotNull(signIn("author", "Ch0sen-By-Them!", outside));
	}

	// The right password, which has to change, clears the count as a sign-in does
	@Test
	public void testRightPasswordThatMustChangeClearsTheCount() throws SQLException {
		mustChange();
		for (int i = 0; i < 4; i++)
			assertThrows(PasswordExpiredException.class, () -> signIn("author", "wrong", outside));
		String counter = LoginThrottle.LOGINFAIL_USERNAME + "author";
		assertEquals(4L, count(counter));

		assertThrows(PasswordExpiredException.class, () -> signIn("author", PASSWORD, outside));

		assertEquals(-1L, count(counter));
	}

	// CE's chain reports a password that has to change whatever password was given, so a wrong one still counts
	@Test
	public void testWrongPasswordThatMustChangeIsCounted() throws SQLException {
		mustChange();
		for (int i = 0; i < 5; i++)
			assertThrows(PasswordExpiredException.class, () -> signIn("author", "wrong", outside));

		assertThrows(UsernameBlockedException.class, () -> signIn("author", PASSWORD, outside));
	}

	// A password that expired by age, which nothing marks, is treated as one an administrator marked
	@Test
	public void testRightPasswordThatExpiredByAgeClearsTheCount() throws SQLException {
		try (Connection con = getConnection();
				PreparedStatement ps = con.prepareStatement(
						"update ld_user set ld_passwordexpires = 1, ld_passwordchanged = ? where ld_id = 4")) {
			ps.setTimestamp(1, Timestamp.valueOf(LocalDateTime.now(ZoneId.of("Europe/Rome")).minusDays(100)));
			ps.executeUpdate();
		}
		UserDAO.get().evict(User.class, 4L);
		for (int i = 0; i < 4; i++)
			assertThrows(PasswordExpiredException.class, () -> signIn("author", "wrong", outside));

		assertThrows(PasswordExpiredException.class, () -> signIn("author", PASSWORD, outside));

		assertEquals(-1L, count(LoginThrottle.LOGINFAIL_USERNAME + "author"));
	}

	// It isn't the failure that starts a block, so nobody is alerted
	@Test
	public void testRightPasswordThatMustChangeSendsNoAlert() throws Exception {
		mustChange();
		for (int i = 0; i < 4; i++)
			assertThrows(PasswordExpiredException.class, () -> signIn("author", "wrong", outside));

		assertThrows(PasswordExpiredException.class, () -> signIn("author", PASSWORD, outside));

		assertEquals(List.of(), awaitAlerts(0));
	}

	// Signing in first loads author into Hibernate's cache, which mustChange's edit then has to reach
	@Test
	public void testPasswordMarkedAfterASignInMustChange() throws SQLException {
		assertNotNull(signIn("author", PASSWORD, outside));
		mustChange();

		assertThrows(PasswordExpiredException.class, () -> signIn("author", PASSWORD, outside));
	}

	// The right password is neither counted against the address nor clears a count the address added recently, as
	// one account's sign-in mustn't reset an attack on others from the same address
	@Test
	public void testRightPasswordThatMustChangeKeepsARecentAddressCount() throws SQLException {
		failFrom(outside, 4);
		String counter = LoginThrottle.LOGINFAIL_IP + outside.getAddress();
		assertEquals(4L, count(counter));
		mustChange();

		assertThrows(PasswordExpiredException.class, () -> signIn("author", PASSWORD, outside));

		assertEquals(4L, count(counter));
	}

	// The chain checks the password of the name before an impersonation's '>', so that's the account cleared
	@Test
	public void testImpersonationFormClearsItsAccountsCount() throws SQLException {
		mustChange();
		for (int i = 0; i < 4; i++)
			assertThrows(PasswordExpiredException.class, () -> signIn("author>admin", "wrong", outside));
		String counter = LoginThrottle.LOGINFAIL_USERNAME + "author";
		assertEquals(4L, count(counter));

		assertThrows(PasswordExpiredException.class, () -> signIn("author>admin", PASSWORD, outside));

		assertEquals(-1L, count(counter));
	}

	// With no client the refusal is still counted, rather than failing on the missing address
	@Test
	public void testRefusalWithNoClientIsCounted() throws SQLException {
		assertThrows(WrongPasswordException.class,
				() -> SessionManager.get().newSession("author", "wrong", (Client) null));

		assertEquals(1L, count(LoginThrottle.LOGINFAIL_USERNAME + "author"));
	}

	// With a key the chain's refusal may stand for the key, which the password can't vouch for: counted as before
	@Test
	public void testPasswordThatMustChangeWithAKeyIsCounted() throws SQLException {
		mustChange();
		for (int i = 0; i < 5; i++)
			assertThrows(PasswordExpiredException.class,
					() -> SessionManager.get().newSession("author", PASSWORD, "123456", outside));

		assertThrows(UsernameBlockedException.class, () -> signIn("author", PASSWORD, outside));
	}

	@Test
	public void testOffWhenDisabled() {
		Context.get().getConfig().setProperty("throttle.enabled", "false");
		for (int i = 0; i < 10; i++)
			fail("author", outside);
		assertNotNull(signIn("author", PASSWORD, outside));
	}
}
