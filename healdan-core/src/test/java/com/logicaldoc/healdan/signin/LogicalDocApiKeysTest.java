// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.signin;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.sql.DataSource;

import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.config.Configurator;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

import com.logicaldoc.core.security.Client;
import com.logicaldoc.core.security.LoginThrottle;
import com.logicaldoc.core.security.Session;
import com.logicaldoc.core.security.SessionManager;
import com.logicaldoc.core.security.apikey.ApiKey;
import com.logicaldoc.core.security.apikey.ApiKeyDAO;
import com.logicaldoc.core.security.authentication.ApiKeyAuthenticator;
import com.logicaldoc.core.security.authentication.AuthenticationChain;
import com.logicaldoc.core.security.authentication.AuthenticationException;
import com.logicaldoc.core.security.spring.LDAuthenticationDetails;
import com.logicaldoc.core.security.spring.LDAuthenticationProvider;
import com.logicaldoc.core.security.spring.LDAuthenticationToken;
import com.logicaldoc.core.security.spring.SessionFilter;
import com.logicaldoc.core.security.user.Group;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.core.security.user.UserDAO;
import com.logicaldoc.core.security.user.UserSource;
import com.logicaldoc.healdan.AbstractHealdanTestCase;
import com.logicaldoc.healdan.signin.SignInAccounts.Allowed;
import com.logicaldoc.healdan.support.HealdanFixtures;
import com.logicaldoc.healdan.support.LogCapture;
import com.logicaldoc.util.crypt.Encrypter;
import com.logicaldoc.util.spring.Context;

/**
 * LogicalDOC's {@code ld-} API keys, which Healdan doesn't have (issue #390;
 * owner, 2026-12-11). A key signed an account in with no password, past a
 * sign-in provider too. CE's sign-in refuses every one on every route:
 * {@code X-API-KEY} through {@code SessionFilter}, and a Basic or form sign-in
 * carrying a key, whoever's account it was made for. And what linking an
 * account to a provider closes: every session of the account (ruling R31).
 */
public class LogicalDocApiKeysTest extends AbstractHealdanTestCase {

	private static final String ENTRA_ISSUER = "https://login.microsoftonline.com/t1/v2.0";

	private static final String ADDRESS = "10.0.0.8";

	private final HealdanFixtures fx = new HealdanFixtures();

	private SignInProvider entra;

	// LoginThrottle.recordFailure and the throttle's checks need an address; made once the context exists
	private Client client;

	private User jane;

	private User bob;

	@Before
	public void accounts() throws Exception {
		client = new Client("c1", ADDRESS, "host");
		SignInProviders providers = SignInProviders.get();
		SignInProvider preset = SignInProvider.fromPreset("entra", Preset.ENTRA);
		providers.save(new SignInProvider("entra", Preset.ENTRA, preset.label(), true, ENTRA_ISSUER, "client-entra",
				false, preset.identityClaim(), preset.usernameClaim(), preset.emailClaim(), preset.groupsClaim(),
				preset.linkByEmail()), "secret");
		Group litigation = fx.group("Litigation");
		providers.saveGroups("entra", List.of(new GroupMapping("g-lit", litigation.getId())));
		entra = providers.find("entra").orElseThrow();
		assertTrue(entra.linkByEmail());

		// Local accounts with passwords: jane's email links her at her first sign-in through the provider
		jane = fx.user("jane");
		jdbc().update("update ld_user set ld_email = ? where ld_id = ?", "jane@firm.example", jane.getId());
		UserDAO.get().evict(jane.getId());
		bob = fx.user("bob");
	}

	@After
	public void clearSecurityContext() {
		SecurityContextHolder.clearContext();
		RequestContextHolder.resetRequestAttributes();
	}

	private static JdbcTemplate jdbc() {
		return new JdbcTemplate(Context.get(DataSource.class));
	}

	private static IdClaims janeClaims() {
		return new IdClaims("https://issuer.example", "oid-jane", "jane.doe", "jane@firm.example", null, null, null,
				List.of("g-lit"), false);
	}

	/** jane's first sign-in through the provider, which links her account by its email */
	private void link() throws Exception {
		Allowed allowed = (Allowed) SignInAccounts.get().decide(entra, janeClaims());
		assertEquals(jane.getId(), allowed.user().getId());
		assertTrue(allowed.linkedNow());
		assertEquals(UserSource.OIDC, UserDAO.get().findById(jane.getId(), true).getSource());
	}

	/**
	 * A key made for an account as the web page's API Keys screen makes it
	 * ({@code SecurityServiceImpl.createApiKey})
	 *
	 * @return the key, which only its maker ever sees
	 */
	private static String key(User user, String name) throws Exception {
		ApiKey key = new ApiKey(user.getId(), name);
		key.setTenantId(user.getTenantId());
		ApiKeyDAO.get().store(key);
		return key.getDecodedKey();
	}

	private static int keys(User user) {
		return jdbc().queryForObject("select count(*) from ld_apikey where ld_userid = ?", Integer.class, user.getId());
	}

	private static int counters(String like) {
		return jdbc().queryForObject("select count(*) from ld_sequence where ld_name like ?", Integer.class, like);
	}

	/** What a refusal says, never with the key */
	private static final String REFUSAL = "Healdan doesn't sign in with LogicalDOC's API keys";

	private static MockHttpServletRequest request(String apiKey) {
		MockHttpServletRequest request = new MockHttpServletRequest("GET", "/services/rest/document/getDocument");
		request.setRemoteAddr(ADDRESS);
		if (apiKey != null)
			request.addHeader(SessionManager.HEADER_APIKEY, apiKey);
		return request;
	}

	/** A Basic or form sign-in, as Spring Security hands it to CE */
	private static Authentication basic(MockHttpServletRequest request, String username, String password,
			boolean form) {
		RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
		try {
			UsernamePasswordAuthenticationToken token = new UsernamePasswordAuthenticationToken(username, password);
			if (form)
				token.setDetails(new LDAuthenticationDetails(request));
			return new LDAuthenticationProvider().authenticate(token);
		} finally {
			RequestContextHolder.resetRequestAttributes();
		}
	}

	/** The session filter on one request, as Spring Security runs it in front of the GUI */
	private static Authentication sessionFilter(String apiKey) throws Exception {
		SecurityContextHolder.clearContext();
		MockFilterChain chain = new MockFilterChain();
		new SessionFilter().doFilter(request(apiKey), new MockHttpServletResponse(), chain);
		// The request always goes on: what's behind the filter answers one with no authentication
		assertNotNull(chain.getRequest());
		Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
		SecurityContextHolder.clearContext();
		return authentication;
	}

	/**
	 * Ruling R31: linking closes every open session of the account. A password
	 * session would outlive the password, and so would one another account
	 * opened as it ({@code bob>jane}), a way in that skips the provider.
	 */
	@Test
	public void testLinkingClosesTheAccountsOtherSessions() throws Exception {
		User loaded = UserDAO.get().findById(jane.getId(), true);
		loaded.getImpersonators().add("bob");
		UserDAO.get().store(loaded);
		Session password = SessionManager.get().newSession("jane", HealdanFixtures.PASSWORD, client);
		assertEquals("jane", password.getUsername());
		Session asJane = SessionManager.get().newSession("bob>jane", HealdanFixtures.PASSWORD, client);
		assertEquals("jane", asJane.getUsername());
		assertEquals("bob", asJane.getImpersonator());
		// bob's own session is nothing to do with jane
		Session bobsPasswordSession = SessionManager.get().newSession("bob", HealdanFixtures.PASSWORD, client);

		try (LogCapture logs = LogCapture.of(SignInAccounts.class)) {
			link();

			assertTrue(String.join("\n", logs.lines()), logs.lines().stream().anyMatch(
					line -> line.startsWith("INFO ") && line.contains("2 sessions") && line.contains("jane")));
		}

		assertFalse(SessionManager.get().isOpen(password.getSid()));
		assertFalse(SessionManager.get().isOpen(asJane.getSid()));
		assertEquals(0, SessionManager.get().countOpened("jane"));
		assertTrue(SessionManager.get().isOpen(bobsPasswordSession.getSid()));
	}

	/**
	 * Ruling P4-R35: linking closes the sessions the account opened as
	 * another account that lets it, with its password ({@code jane>bob}),
	 * too. The other account's own sessions stay open.
	 */
	@Test
	public void testLinkingClosesTheSessionsTheAccountOpenedAsAnother() throws Exception {
		User loaded = UserDAO.get().findById(bob.getId(), true);
		loaded.getImpersonators().add("jane");
		UserDAO.get().store(loaded);
		Session asBob = SessionManager.get().newSession("jane>bob", HealdanFixtures.PASSWORD, client);
		assertEquals("bob", asBob.getUsername());
		assertEquals("jane", asBob.getImpersonator());
		Session bobsOwn = SessionManager.get().newSession("bob", HealdanFixtures.PASSWORD, client);

		link();

		assertFalse(SessionManager.get().isOpen(asBob.getSid()));
		assertTrue(SessionManager.get().isOpen(bobsOwn.getSid()));
	}

	/**
	 * Ruling R31: a later sign-in or a re-check that makes an account a
	 * provider account again closes its open sessions too
	 */
	@Test
	public void testRepairClosesTheAccountsSessions() throws Exception {
		link();
		Session bobsSession = SessionManager.get().newSession("bob", HealdanFixtures.PASSWORD, client);

		// A local account with a password again behind Healdan's back, as a restore could leave it
		String hash = Encrypter.encodeSHA256(HealdanFixtures.PASSWORD);
		jdbc().update("update ld_user set ld_source = ?, ld_password = ? where ld_id = ?",
				UserSource.DEFAULT.ordinal(), hash, jane.getId());
		UserDAO.get().evict(jane.getId());
		Session session = SessionManager.get().newSession("jane", HealdanFixtures.PASSWORD, client);
		assertEquals("jane", session.getUsername());

		Allowed allowed = (Allowed) SignInAccounts.get().decide(entra, janeClaims());
		assertFalse(allowed.linkedNow());
		assertFalse(SessionManager.get().isOpen(session.getSid()));

		// And so does a helper's re-check with the provider
		jdbc().update("update ld_user set ld_source = ?, ld_password = ? where ld_id = ?",
				UserSource.DEFAULT.ordinal(), hash, jane.getId());
		UserDAO.get().evict(jane.getId());
		Session other = SessionManager.get().newSession("jane", HealdanFixtures.PASSWORD, client);
		assertTrue(SignInAccounts.get().refresh(jane, entra, janeClaims()));
		assertFalse(SessionManager.get().isOpen(other.getSid()));

		// A provider account already, it keeps its sessions: the provider's own sign-in opens one after deciding
		Session provider = SignIns.openSession(UserDAO.get().findById(jane.getId(), true), client);
		assertNotNull(provider);
		assertTrue(SignInAccounts.get().refresh(jane, entra, janeClaims()));
		assertTrue(SessionManager.get().isOpen(provider.getSid()));
		assertTrue(SessionManager.get().isOpen(bobsSession.getSid()));
	}

	// No key signs in: a local account's, admin's, a provider account's, as itself or as another account. Never
	// counted: neither the address's count nor the key's moves, so 25 tries (the address's limit is 20) don't block the
	// address
	@Test
	public void testNoKeySignsIn() throws Exception {
		User loaded = UserDAO.get().findById(bob.getId(), true);
		loaded.getImpersonators().add("jane");
		UserDAO.get().store(loaded);
		link();
		User admin = UserDAO.get().findById(User.USERID_ADMIN, true);
		String bobs = key(bob, "Bob's");
		String janes = key(jane, "Made later");
		List<String> keys = List.of(bobs, key(admin, "Admin's"), janes, janes + ">bob",
				"ld-0123456789abcdef0123456789abcdef");

		for (String key : keys)
			for (int i = 0; i < 25; i++) {
				AuthenticationException e = assertThrows(AuthenticationException.class,
						() -> SessionManager.get().newSession(key, client));
				assertEquals(REFUSAL, e.getMessage());
				assertFalse(e.mustRecordFailure());
			}
		// Nor beside the account's right password
		assertEquals(REFUSAL, assertThrows(AuthenticationException.class,
				() -> SessionManager.get().newSession("bob", HealdanFixtures.PASSWORD, bobs, client)).getMessage());
		assertEquals(0, counters("loginfail-%"));
		for (String username : List.of("bob", "jane", "admin"))
			assertEquals(username, 0, SessionManager.get().countOpened(username));

		// The address isn't blocked: bob's password signs in from it
		assertEquals("bob", SessionManager.get().newSession("bob", HealdanFixtures.PASSWORD, client).getUsername());

		// Refused with the throttle off too: it's no limit
		Context.get().getConfig().setProperty("throttle.enabled", "false");
		try {
			AuthenticationException e = assertThrows(AuthenticationException.class,
					() -> SessionManager.get().newSession(bobs, client));
			assertEquals(REFUSAL, e.getMessage());
		} finally {
			Context.get().getConfig().setProperty("throttle.enabled", "true");
		}

		// Linking and unlinking leave the rows alone: they're nothing a sign-in reads
		assertEquals(1, keys(bob));
		assertEquals(1, keys(jane));
	}

	@Test
	public void testSessionFilterRefused() throws Exception {
		link();

		// X-API-KEY: the filter doesn't try a LogicalDOC key at all, so the request goes on signed out
		for (String key : List.of(key(jane, "Made later"), key(bob, "Bob's"))) {
			assertNull(sessionFilter(key));
			assertNull(SessionManager.get().getSessionId(request(key)));
		}
		assertEquals(0, SessionManager.get().countOpened("jane"));
		assertEquals(0, SessionManager.get().countOpened("bob"));
		assertEquals(0, counters("loginfail-%"));
	}

	@Test
	public void testBasicSignInWithAKeyRefused() throws Exception {
		String key = key(bob, "Bob's");

		// The key of a Basic sign-in, as WebDAV, CMIS and the web services took it: CE's key authenticator signs the
		// key's owner in whatever the username and password, so try both a username and none of an account's
		MockHttpServletRequest withKey = request(null);
		withKey.addParameter("key", key);
		for (String username : List.of("bob", "nobody"))
			assertThrows(username, org.springframework.security.core.AuthenticationException.class,
					() -> basic(withKey, username, "Not-the-password-1", false));

		// And the form's secret key
		MockHttpServletRequest form = request(null);
		form.addParameter("j_secretkey", key);
		assertThrows(org.springframework.security.core.AuthenticationException.class,
				() -> basic(form, "nobody", "Not-the-password-1", true));
		assertEquals(0, SessionManager.get().countOpened("bob"));
		// Not counted against the address, the key or the usernames given
		assertEquals(0, counters("loginfail-%"));

		// bob's password signs him in that way, without a key
		LDAuthenticationToken token = (LDAuthenticationToken) basic(request(null), "bob", HealdanFixtures.PASSWORD,
				false);
		assertEquals("bob", SessionManager.get().get(token.getSid()).getUsername());
	}

	@Test
	public void testRefusalNamesNoKey() throws Exception {
		String before = key(jane, "Script");

		// Every logger on these routes at every level but LDAuthenticationProvider's, which stays at the level CE ships
		// (info): at debug it logs the key it's given, before any of Healdan's code runs
		List<Class<?>> everyLevel = List.of(SignInAccounts.class,
				Class.forName("com.logicaldoc.core.security.HealdanThrottle"), LoginThrottle.class,
				SessionManager.class, Session.class, SessionFilter.class, AuthenticationChain.class,
				ApiKeyAuthenticator.class);
		List<Class<?>> sources = new ArrayList<>(everyLevel);
		sources.add(LDAuthenticationProvider.class);
		Map<String, Level> levels = new HashMap<>();
		for (Class<?> source : everyLevel) {
			levels.put(source.getName(), LogManager.getLogger(source).getLevel());
			Configurator.setLevel(source.getName(), Level.ALL);
		}
		List<LogCapture> captures = sources.stream().map(LogCapture::of).toList();
		List<Throwable> refusals = new ArrayList<>();
		String later;
		try {
			link();
			later = key(jane, "Made later");

			refusals.add(assertThrows(AuthenticationException.class,
					() -> SessionManager.get().newSession(later, client)));
			refusals.add(assertThrows(AuthenticationException.class,
					() -> SessionManager.get().newSession("jane", "Not-the-password-1", later, client)));
			MockHttpServletRequest withKey = request(null);
			withKey.addParameter("key", later);
			refusals.add(assertThrows(org.springframework.security.core.AuthenticationException.class,
					() -> basic(withKey, "nobody", "Not-the-password-1", false)));
			assertNull(sessionFilter(later));
		} finally {
			captures.forEach(LogCapture::close);
			levels.forEach(Configurator::setLevel);
		}

		List<String> lines = new ArrayList<>();
		captures.forEach(capture -> lines.addAll(capture.lines()));
		// The captures saw these routes, and none logged an error, which the Admin app's Errors screen would list: CE's
		// session filter doesn't try a LogicalDOC key at all
		assertFalse(lines.isEmpty());
		assertTrue(String.join("\n", lines), lines.stream().noneMatch(line -> line.startsWith("ERROR ")));
		for (String line : lines)
			for (String key : List.of(before, later))
				assertFalse("A log line holds a key: " + line, line.contains(key));
		for (Throwable refusal : refusals)
			for (Throwable t = refusal; t != null; t = t.getCause())
				for (String key : List.of(before, later)) {
					assertFalse("A refusal holds a key: " + t, String.valueOf(t.getMessage()).contains(key));
					assertFalse("A refusal holds a key: " + t, t.toString().contains(key));
				}
		// Nor does the failed sign-in CE records in the history, with the refusal as its reason
		assertTrue(jdbc().queryForObject("select count(*) from ld_user_history where ld_comment like ?", Integer.class,
				"%sign in with LogicalDOC's API keys%") > 0);
		for (String key : List.of(before, later))
			assertEquals(Integer.valueOf(0), jdbc().queryForObject(
					"select count(*) from ld_user_history where ld_comment like ?", Integer.class, "%" + key + "%"));
	}
}
