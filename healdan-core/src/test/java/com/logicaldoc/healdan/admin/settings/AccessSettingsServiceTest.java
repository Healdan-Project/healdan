// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.sql.SQLException;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

import javax.sql.DataSource;

import org.junit.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import com.logicaldoc.core.security.Tenant;
import com.logicaldoc.core.security.authentication.PasswordWeakException;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.core.security.user.UserDAO;
import com.logicaldoc.healdan.AbstractHealdanTestCase;
import com.logicaldoc.healdan.admin.FieldRefusal;
import com.logicaldoc.healdan.setting.HealdanSettings;
import com.logicaldoc.healdan.signin.SignInTestHooks;
import com.logicaldoc.healdan.signin.TemporaryPasswords;
import com.logicaldoc.healdan.support.HealdanFixtures;
import com.logicaldoc.healdan.token.ApiToken;
import com.logicaldoc.healdan.token.ApiTokenDAO;
import com.logicaldoc.healdan.token.ApiTokens;
import com.logicaldoc.util.config.ContextProperties;
import com.logicaldoc.util.plugin.PluginException;
import com.logicaldoc.util.spring.Context;

/**
 * Settings &gt; Passwords and Sessions (Admin app Stage 2 spec section 7.4): each field's check, the key it lands in,
 * the switches over LogicalDOC's counts, the keys never written, and Review Focus 1.
 */
public class AccessSettingsServiceTest extends AbstractHealdanTestCase {

	private static final List<String> LD_KEYS = List.of("default.password.size", "default.password.uppercase",
			"default.password.lowercase", "default.password.digit", "default.password.special",
			"default.password.ttl", "default.password.enforcehistory", "default.gui.lostpassword.show",
			"default.session.timeout", "default.password.sequence", "default.password.occurrence",
			"default.password.checklogin", "default.security.user.maxinactivity");

	private final Map<String, String> savedConfig = new HashMap<>();

	private User admin;

	@Override
	public void setUp() throws IOException, SQLException, PluginException {
		super.setUp();
		for (String name : LD_KEYS)
			savedConfig.put(name, config().getProperty(name));
		// A known start, as the shipped file has it
		config().setProperty("default.password.size", "8");
		config().setProperty("default.password.uppercase", "2");
		config().setProperty("default.password.lowercase", "2");
		config().setProperty("default.password.digit", "1");
		config().setProperty("default.password.special", "1");
		config().setProperty("default.password.ttl", "90");
		config().setProperty("default.password.enforcehistory", "3");
		config().setProperty("default.gui.lostpassword.show", "true");
		config().setProperty("default.session.timeout", "30");
		config().setProperty("default.password.sequence", "4");
		config().setProperty("default.password.occurrence", "3");
		config().setProperty("default.password.checklogin", "false");
		config().remove("default.security.user.maxinactivity");
		try {
			admin = new HealdanFixtures().admin();
		} catch (Exception e) {
			throw new IllegalStateException(e);
		}
	}

	@Override
	public void tearDown() throws IOException {
		SignInTestHooks.reset();
		for (Map.Entry<String, String> saved : savedConfig.entrySet())
			if (saved.getValue() == null)
				config().remove(saved.getKey());
			else
				config().setProperty(saved.getKey(), saved.getValue());
		config().write();
		super.tearDown();
	}

	private static ContextProperties config() {
		return Context.get().getConfig();
	}

	private static AccessSettingsService service() {
		return Context.get(AccessSettingsService.class);
	}

	private static HealdanSettings settings() {
		return HealdanSettings.get();
	}

	private static List<String> events() {
		return new JdbcTemplate(Context.get(DataSource.class)).query(
				"select hd_area, hd_action, hd_targetkind, hd_targetid, hd_targetname, hd_detail from hd_admin_event"
						+ " where hd_area = 'SETTINGS' order by hd_id",
				(rs, n) -> "%s %s %s %s %s %s".formatted(rs.getString(1), rs.getString(2), rs.getString(3),
						rs.getString(4), rs.getString(5), rs.getString(6)));
	}

	/** The start's values, as {@link #setUp} and the seeds leave them */
	private static AccessSettings start() {
		return new AccessSettings(8, true, true, true, true, 90, true, true, false, 30, 30, 365, 480, List.of());
	}

	@Test
	public void testReadsTheStart() {
		assertEquals(start(), service().read());
	}

	@Test
	public void testReadsWhatIsStored() {
		config().setProperty("default.password.size", "10");
		config().setProperty("default.password.uppercase", "2");
		config().setProperty("default.password.lowercase", "0");
		config().setProperty("default.password.digit", "1");
		config().setProperty("default.password.special", "0");
		config().setProperty("default.password.ttl", "0");
		config().setProperty("default.password.enforcehistory", "0");
		config().setProperty("default.gui.lostpassword.show", "false");
		config().setProperty("default.password.checklogin", "true");
		config().setProperty("default.session.timeout", "45");
		settings().set(HealdanSettings.API_TOKEN_IDLE_DAYS, "10");
		settings().set(HealdanSettings.API_TOKEN_MAX_DAYS, "100");
		settings().set("signin.recheck.minutes", "15");
		settings().set(HealdanSettings.API_CORS_ORIGINS, "https://a.test, http://b.test:8080");

		// Review Focus 1: the page learns that check-at-sign-in is on, to warn before Save
		assertEquals(new AccessSettings(10, true, false, true, false, 0, false, false, true, 45, 10, 100, 15,
				List.of("https://a.test", "http://b.test:8080")), service().read());
	}

	@Test
	public void testReadsLogicalDocsDefaultsWhereTheFileHasNone() {
		for (String key : LD_KEYS)
			config().remove(key);
		// LogicalDOC's own defaults: size 8, two upper, two lower, a digit and a symbol, 90 days, 10 remembered,
		// Forgot offered, no re-check at sign-in, and no idle sign-out (read as 0)
		assertEquals(new AccessSettings(8, true, true, true, true, 90, true, true, false, 0, 30, 365, 480,
				List.of()), service().read());
	}

	@Test
	public void testSavesEachFieldUnderItsKey() throws Exception {
		service().save(new AccessSettings(12, true, false, true, false, 180, true, false, false, 20, 14, 60, 30,
				List.of(" https://a.test ", "", "https://a.test", "http://b.test:8080")), admin);

		ContextProperties file = new ContextProperties();
		for (ContextProperties config : List.of(config(), file)) {
			assertEquals("12", config.getProperty("default.password.size"));
			assertEquals("2", config.getProperty("default.password.uppercase"));
			assertEquals("0", config.getProperty("default.password.lowercase"));
			assertEquals("1", config.getProperty("default.password.digit"));
			assertEquals("0", config.getProperty("default.password.special"));
			assertEquals("180", config.getProperty("default.password.ttl"));
			assertEquals("3", config.getProperty("default.password.enforcehistory"));
			assertEquals("false", config.getProperty("default.gui.lostpassword.show"));
			assertEquals("20", config.getProperty("default.session.timeout"));
		}
		assertEquals("14", settings().get(HealdanSettings.API_TOKEN_IDLE_DAYS));
		assertEquals("60", settings().get(HealdanSettings.API_TOKEN_MAX_DAYS));
		assertEquals("30", settings().get("signin.recheck.minutes"));
		assertEquals("https://a.test, http://b.test:8080", settings().get(HealdanSettings.API_CORS_ORIGINS));
		assertEquals(new AccessSettings(12, true, false, true, false, 180, true, false, false, 20, 14, 60, 30,
				List.of("https://a.test", "http://b.test:8080")), service().read());

		assertEquals(List.of("SETTINGS settings.changed settings null Passwords and Sessions "
				+ "{\"apiOrigins\":{\"before\":\"\",\"after\":\"https://a.test, http://b.test:8080\"},"
				+ "\"deviceIdleDays\":{\"before\":\"30\",\"after\":\"14\"},"
				+ "\"deviceMaxDays\":{\"before\":\"365\",\"after\":\"60\"},"
				+ "\"expireDays\":{\"before\":\"90\",\"after\":\"180\"},"
				+ "\"idleMinutes\":{\"before\":\"30\",\"after\":\"20\"},"
				+ "\"lower\":{\"before\":\"true\",\"after\":\"false\"},"
				+ "\"minLength\":{\"before\":\"8\",\"after\":\"12\"},"
				+ "\"offerForgot\":{\"before\":\"true\",\"after\":\"false\"},"
				+ "\"recheckMinutes\":{\"before\":\"480\",\"after\":\"30\"},"
				+ "\"symbol\":{\"before\":\"true\",\"after\":\"false\"}}"), events());
	}

	@Test
	public void testASwitchTurnedOnWritesOneAndAStoredCountSurvives() throws Exception {
		config().setProperty("default.password.uppercase", "3");
		config().setProperty("default.password.lowercase", "0");
		config().setProperty("default.password.digit", "0");
		config().setProperty("default.password.special", "2");
		config().setProperty("default.password.enforcehistory", "0");

		service().save(new AccessSettings(8, true, true, true, true, 90, true, true, false, 30, 30, 365, 480,
				List.of()), admin);

		// On and above one: kept; turned on from 0: one
		assertEquals("3", config().getProperty("default.password.uppercase"));
		assertEquals("1", config().getProperty("default.password.lowercase"));
		assertEquals("1", config().getProperty("default.password.digit"));
		assertEquals("2", config().getProperty("default.password.special"));
		// Refusing a password used before remembers LogicalDOC's shipped three
		assertEquals("3", config().getProperty("default.password.enforcehistory"));
		assertEquals(List.of("SETTINGS settings.changed settings null Passwords and Sessions "
				+ "{\"digit\":{\"before\":\"false\",\"after\":\"true\"},"
				+ "\"lower\":{\"before\":\"false\",\"after\":\"true\"},"
				+ "\"refuseUsedBefore\":{\"before\":\"false\",\"after\":\"true\"}}"), events());

		config().setProperty("default.password.enforcehistory", "7");
		service().save(new AccessSettings(8, false, true, true, true, 90, true, true, false, 30, 30, 365, 480,
				List.of()), admin);
		assertEquals("0", config().getProperty("default.password.uppercase"));
		assertEquals("2", config().getProperty("default.password.special"));
		assertEquals("7", config().getProperty("default.password.enforcehistory"));
	}

	@Test
	public void testNeverWritesTheKeysItDoesntShow() throws Exception {
		config().setProperty("default.password.checklogin", "true");
		config().setProperty("default.password.sequence", "7");
		config().setProperty("default.password.occurrence", "5");
		config().setProperty("default.security.user.maxinactivity", "90");
		config().write();

		// The page's checkAtSignIn is read-only: false here changes nothing
		service().save(new AccessSettings(9, true, true, true, true, 90, true, true, false, 30, 30, 365, 480,
				List.of()), admin);

		ContextProperties file = new ContextProperties();
		for (ContextProperties config : List.of(config(), file)) {
			assertEquals("9", config.getProperty("default.password.size"));
			assertEquals("true", config.getProperty("default.password.checklogin"));
			assertEquals("7", config.getProperty("default.password.sequence"));
			assertEquals("5", config.getProperty("default.password.occurrence"));
			assertEquals("90", config.getProperty("default.security.user.maxinactivity"));
		}
		assertTrue(service().read().checkAtSignIn());
		assertEquals(List.of("SETTINGS settings.changed settings null Passwords and Sessions "
				+ "{\"minLength\":{\"before\":\"8\",\"after\":\"9\"}}"), events());
	}

	@Test
	public void testOnlyWhatChangedIsRecorded() throws Exception {
		service().save(start(), admin);
		assertEquals(List.of(), events());

		service().save(new AccessSettings(8, true, true, true, true, 90, true, true, false, 30, 30, 365, 60,
				List.of()), admin);
		assertEquals(List.of("SETTINGS settings.changed settings null Passwords and Sessions "
				+ "{\"recheckMinutes\":{\"before\":\"480\",\"after\":\"60\"}}"), events());
	}

	@Test
	public void testEveryFieldsRefusalAtOnceWritesNothing() throws Exception {
		FieldRefusal refused = assertThrows(FieldRefusal.class,
				() -> service().save(new AccessSettings(7, true, true, true, true, -1, true, true, false, 0, 0,
						3651, 0, List.of("https://ok.test", "ftp://a.test")), admin));

		assertEquals(List.of(
				new FieldRefusal.Field("minLength", FieldRefusal.OUT_OF_RANGE,
						"A password's minimum length must be between 8 and 64 characters."),
				new FieldRefusal.Field("expireDays", FieldRefusal.OUT_OF_RANGE,
						"Passwords must expire after between 1 and 3650 days, or 0 for never."),
				// Review Focus 1: an idle sign-out of 0 would never sign a browser out
				new FieldRefusal.Field("idleMinutes", FieldRefusal.OUT_OF_RANGE,
						"A browser must be signed out after at least 5 idle minutes."),
				new FieldRefusal.Field("deviceIdleDays", FieldRefusal.OUT_OF_RANGE,
						"A device sign-in must expire after between 1 and 3650 unused days."),
				new FieldRefusal.Field("deviceMaxDays", FieldRefusal.OUT_OF_RANGE,
						"A device sign-in must last between 1 and 3650 days."),
				new FieldRefusal.Field("recheckMinutes", FieldRefusal.OUT_OF_RANGE,
						"A provider sign-in must be checked again after at least 1 minute."),
				new FieldRefusal.Field("apiOrigins", FieldRefusal.INVALID,
						"'ftp://a.test' isn't an origin. Write it as https://host or https://host:port, with no path.")),
				refused.fields());

		assertEquals("8", config().getProperty("default.password.size"));
		assertEquals("30", config().getProperty("default.session.timeout"));
		assertEquals("30", settings().get(HealdanSettings.API_TOKEN_IDLE_DAYS));
		assertEquals("480", settings().get("signin.recheck.minutes"));
		assertEquals(List.of(), events());

		FieldRefusal longest = assertThrows(FieldRefusal.class,
				() -> service().save(new AccessSettings(65, true, true, true, true, 3651, true, true, false, 5, 1,
						1, 1, List.of()), admin));
		assertEquals(List.of("minLength", "expireDays"),
				longest.fields().stream().map(FieldRefusal.Field::name).toList());
	}

	/** Review Focus 1, on its own: an idle sign-out of 0 is refused */
	@Test
	public void testAnIdleSignOutOfZeroIsRefused() {
		FieldRefusal refused = assertThrows(FieldRefusal.class,
				() -> service().save(new AccessSettings(8, true, true, true, true, 90, true, true, false, 0, 30, 365,
						480, List.of()), admin));
		assertEquals(List.of(new FieldRefusal.Field("idleMinutes", FieldRefusal.OUT_OF_RANGE,
				"A browser must be signed out after at least 5 idle minutes.")), refused.fields());
		assertEquals("30", config().getProperty("default.session.timeout"));
	}

	@Test
	public void testADeviceCantLastFewerDaysThanItMayGoUnused() {
		FieldRefusal refused = assertThrows(FieldRefusal.class,
				() -> service().save(new AccessSettings(8, true, true, true, true, 90, true, true, false, 30, 10, 5,
						480, List.of()), admin));
		assertEquals(List.of(new FieldRefusal.Field("deviceMaxDays", FieldRefusal.OUT_OF_RANGE,
				"A device sign-in can't last fewer days than it may go unused.")), refused.fields());
	}

	@Test
	public void testALowerMaximumShortensDeviceSignIns() throws Exception {
		User clerk = new HealdanFixtures().user("clerk");
		ApiToken token = ApiTokens.get().issue(clerk, "Laptop", null).row();

		service().save(new AccessSettings(8, true, true, true, true, 90, true, true, false, 30, 7, 7, 480,
				List.of()), admin);

		Date expires = ApiTokenDAO.get().findById(token.getId()).getExpires();
		assertEquals(token.getCreation().getTime() + TimeUnit.DAYS.toMillis(7), expires.getTime(), 1000);
	}

	/** Review Focus 1: a temporary password made after a save meets the saved rules */
	@Test
	public void testATemporaryPasswordMadeAfterASaveMeetsTheSavedRules() throws Exception {
		service().save(new AccessSettings(20, true, true, true, true, 90, true, true, false, 30, 30, 365, 480,
				List.of()), admin);

		String password = TemporaryPasswords.make(Tenant.DEFAULT_ID);
		assertTrue(password.length() >= 20);

		User someone = new User();
		someone.setId(-1);
		someone.setUsername("someone");
		someone.setTenantId(Tenant.DEFAULT_ID);
		someone.setDecodedPassword("Qx7!mZ2#vB9$");
		assertThrows(PasswordWeakException.class, () -> UserDAO.get().checkPasswordCompliance(someone));
		someone.setDecodedPassword("Qx7!mZ2#vB9$kL4@tR8wN");
		UserDAO.get().checkPasswordCompliance(someone);
	}

	@Test
	public void testNoOriginsIsEmpty() throws Exception {
		settings().set(HealdanSettings.API_CORS_ORIGINS, "https://a.test");
		service().save(new AccessSettings(8, true, true, true, true, 90, true, true, false, 30, 30, 365, 480, null),
				admin);
		assertEquals("", settings().get(HealdanSettings.API_CORS_ORIGINS));
		assertEquals(List.of(), service().read().apiOrigins());
	}
}
