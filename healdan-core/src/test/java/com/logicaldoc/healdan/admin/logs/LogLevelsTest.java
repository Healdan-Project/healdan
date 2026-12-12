// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.logs;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotSame;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.List;
import java.util.function.Supplier;

import javax.sql.DataSource;

import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.config.Configuration;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.springframework.dao.DataAccessResourceFailureException;
import org.springframework.jdbc.core.JdbcTemplate;

import com.logicaldoc.core.security.user.User;
import com.logicaldoc.healdan.AbstractHealdanTestCase;
import com.logicaldoc.healdan.admin.FieldRefusal;
import com.logicaldoc.healdan.admin.errors.CapturedError;
import com.logicaldoc.healdan.admin.errors.ErrorCapture;
import com.logicaldoc.healdan.admin.errors.ErrorCaptureTestHooks;
import com.logicaldoc.healdan.setting.HealdanSettings;
import com.logicaldoc.healdan.support.HealdanFixtures;
import com.logicaldoc.healdan.support.LogCapture;
import com.logicaldoc.util.spring.Context;

import jakarta.annotation.PreDestroy;

/**
 * Server Log &gt; Detail Levels (Admin app Stage 2 spec section 7.13), on a Log4j context of the test's own made from
 * a file as {@code log.xml} would be: a level set applies to the live logger at once and is kept in
 * {@code hd_setting}, a reset returns the logger to what the file gives it, the levels come back on a configuration
 * that replaced the live one, and no level makes a part write a secret.
 */
public class LogLevelsTest extends AbstractHealdanTestCase {

	private static final String EMAIL = "com.logicaldoc.core.communication.EMailSender";

	private LoggerContext context;

	private LogLevels levels;

	private Supplier<LoggerContext> server;

	private User admin;

	@Before
	public void prepare() throws Exception {
		context = newContext("LogLevelsTest");
		levels = LogLevels.get();
		server = levels.logging;
		levels.logging = () -> context;
		admin = new HealdanFixtures().admin();
	}

	@After
	public void putBack() {
		levels.detach();
		levels.logging = server;
		context.stop();
	}

	private static LoggerContext newContext(String name) throws Exception {
		URI config = LogLevelsTest.class.getResource("/healdan/admin/logs/levels-log4j.xml").toURI();
		LoggerContext context = new LoggerContext(name, null, config);
		context.start();
		return context;
	}

	private Level level(String logger) {
		return context.getLogger(logger).getLevel();
	}

	private static HealdanSettings settings() {
		return HealdanSettings.get();
	}

	private static List<String> events() {
		return new JdbcTemplate(Context.get(DataSource.class)).query(
				"select hd_area, hd_action, hd_targetkind, hd_targetid, hd_targetname, hd_detail from hd_admin_event"
						+ " order by hd_id",
				(rs, n) -> "%s %s %s %s %s %s".formatted(rs.getString(1), rs.getString(2), rs.getString(3),
						rs.getString(4), rs.getString(5), rs.getString(6)));
	}

	@Test
	public void testTheLevels() {
		assertEquals(List.of("ERROR", "WARN", "INFO", "DEBUG", "TRACE"), LogLevels.LEVELS);
		assertEquals("Warning", LogLevels.word(Level.WARN));
		assertEquals("Debug", LogLevels.word(Level.DEBUG));
	}

	@Test
	public void testSetChangesTheLiveLoggerAndKeepsIt() throws Exception {
		assertEquals(Level.WARN, level("test.shipped.Child"));

		levels.set(" test.shipped ", "debug", admin);

		assertEquals(Level.DEBUG, level("test.shipped"));
		// A level set on a package reaches every logger under it with no level of its own
		assertEquals(Level.DEBUG, level("test.shipped.Child"));
		assertEquals(Level.ERROR, level("test.shipped.Quiet"));
		assertEquals("DEBUG", settings().get("log.level.test.shipped"));
		assertEquals(List.of(new LogLevel("test.shipped", "DEBUG", "WARN")), levels.changed());
		assertEquals(List.of("MONITORING log-level.changed logger null test.shipped "
				+ "{\"level\":{\"before\":null,\"after\":\"DEBUG\"}}"), events());

		// The same level again changes and records nothing
		levels.set("test.shipped", "DEBUG", admin);
		assertEquals(1, events().size());

		levels.set("test.shipped", "TRACE", admin);
		assertEquals(Level.TRACE, level("test.shipped.Child"));
		assertEquals("MONITORING log-level.changed logger null test.shipped "
				+ "{\"level\":{\"before\":\"DEBUG\",\"after\":\"TRACE\"}}", events().get(1));
	}

	@Test
	public void testResetReturnsTheLoggerToWhatTheFileGivesIt() throws Exception {
		// One the file gives a level of its own
		levels.set("test.shipped", "ERROR", admin);
		assertEquals(Level.ERROR, level("test.shipped.Child"));
		assertTrue(levels.reset("test.shipped", admin));
		assertEquals(Level.WARN, level("test.shipped"));
		assertEquals(Level.WARN, level("test.shipped.Child"));
		assertNull(settings().get("log.level.test.shipped"));
		assertEquals("MONITORING log-level.reset logger null test.shipped "
				+ "{\"level\":{\"before\":\"ERROR\",\"after\":null}}", events().get(1));

		// One the file doesn't name: no configuration of its own is left, so it inherits again
		levels.set("test.fresh.Thing", "TRACE", admin);
		assertEquals(Level.TRACE, level("test.fresh.Thing"));
		assertEquals(List.of(new LogLevel("test.fresh.Thing", "TRACE", "INFO")), levels.changed());
		assertTrue(levels.reset("test.fresh.Thing", admin));
		assertNull(context.getConfiguration().getLoggers().get("test.fresh.Thing"));
		assertEquals(Level.INFO, level("test.fresh.Thing"));

		// One the file names with no level: it keeps its configuration, and inherits
		levels.set("test.bare", "DEBUG", admin);
		assertEquals(Level.DEBUG, level("test.bare.Child"));
		levels.reset("test.bare", admin);
		assertEquals(Level.INFO, level("test.bare.Child"));
		assertTrue(context.getConfiguration().getLoggers().containsKey("test.bare"));

		// Nothing to reset changes and records nothing
		int recorded = events().size();
		assertFalse(levels.reset("test.fresh.Thing", admin));
		assertEquals(recorded, events().size());
		assertEquals(List.of(), levels.changed());
	}

	@Test
	public void testApplyAllPutsTheLevelsOnAClearedConfiguration() throws Exception {
		levels.set("test.shipped", "DEBUG", admin);
		levels.set("test.fresh", "TRACE", admin);

		// The live configuration as the file alone gives it, as after a restart
		LoggerContext fresh = newContext("LogLevelsTest-fresh");
		try {
			assertEquals(Level.WARN, fresh.getLogger("test.shipped").getLevel());
			levels.logging = () -> fresh;
			levels.applyAll();
			assertEquals(Level.DEBUG, fresh.getLogger("test.shipped").getLevel());
			assertEquals(Level.TRACE, fresh.getLogger("test.fresh.Child").getLevel());
			assertEquals(Level.INFO, fresh.getLogger("test.other").getLevel());
		} finally {
			levels.detach();
			fresh.stop();
		}
	}

	/** Spec section 14.1: a level that survives a restart of the logging configuration */
	@Test
	public void testAReloadOfTheConfigurationKeepsTheLevels() throws Exception {
		levels.set("test.shipped", "DEBUG", admin);
		levels.set(EMAIL.substring(0, EMAIL.lastIndexOf('.')), "DEBUG", admin);
		Configuration before = context.getConfiguration();

		context.reconfigure();

		assertNotSame(before, context.getConfiguration());
		assertEquals(Level.DEBUG, level("test.shipped"));
		assertEquals(Level.DEBUG, level("test.shipped.Child"));
		assertEquals(Level.INFO, level(EMAIL));

		// And a reset after it returns the logger to the file's level on the new configuration
		levels.reset("test.shipped", admin);
		assertEquals(Level.WARN, level("test.shipped.Child"));
	}

	/**
	 * The server's own logging read again into a new configuration, whatever reads it (the Classic Interface's log
	 * settings call {@code Configurator.initialize}, which reloads a running context only while it has no
	 * configuration location of its own): the levels are put back on it, each time, so the test reloads twice and
	 * doesn't depend on what reloaded the context before it (Phase 4's final review)
	 */
	@Test
	public void testAReloadOfTheServersLoggingLeavesTheLevels() throws Exception {
		levels.logging = server;
		LoggerContext live = server.get();
		try {
			levels.set("test.initialize", "TRACE", admin);
			for (int reload = 0; reload < 2; reload++) {
				Configuration before = live.getConfiguration();

				live.reconfigure();

				assertNotSame(before, live.getConfiguration());
				assertEquals(Level.TRACE, live.getLogger("test.initialize").getLevel());
			}
		} finally {
			levels.reset("test.initialize", admin);
		}
		assertNull(live.getConfiguration().getLoggers().get("test.initialize"));
	}

	/**
	 * Review of Task 14: a change that read the configuration just before the Classic Interface's reload replaced it
	 * applies to the old one; Log4j then tells the listener of the old one as new, which applied it again, without
	 * end. Neither the change nor the listener touches a configuration that isn't the context's own, and the levels
	 * stay on the one that is.
	 */
	@Test
	public void testAChangeRacingAReloadNeitherRecursesNorMovesTheLoggers() throws Exception {
		levels.set("test.shipped", "DEBUG", admin);
		Configuration stale = context.getConfiguration();
		context.reconfigure();
		Configuration current = context.getConfiguration();
		assertNotSame(stale, current);

		levels.applyTo(stale);

		assertSame(current, context.getConfiguration());
		assertSame(current.getLoggerConfig("test.shipped"), context.getLogger("test.shipped").get());
		assertEquals(Level.DEBUG, level("test.shipped"));

		// Log4j told of the old configuration by someone else: the listener leaves it alone
		context.updateLoggers(stale);
		context.updateLoggers(current);
		assertEquals(Level.DEBUG, level("test.shipped"));
		assertEquals(Level.DEBUG, level("test.shipped.Child"));
	}

	/**
	 * Review of Task 14: each part that would write a secret is refused the level that reveals it, and a package above
	 * it set to Trace leaves it at what it shipped as
	 */
	@Test
	public void testEveryPartThatWouldWriteASecretIsHeld() throws Exception {
		List<String> parts = SecretLoggers.ALL.stream().map(SecretLoggers.Secret::logger).toList();
		for (String part : List.of("com.logicaldoc.core.security.SessionManager", "org.springframework.security",
				"org.hibernate.orm.jdbc.extract", "com.logicaldoc.cmis.ServiceFactory",
				"com.logicaldoc.webservice.rest.endpoint.RestAuthService", "org.apache.cxf.transport.http.Headers",
				// Phase 4's final review: cookies with their values, entities with every property, signed requests
				"org.apache.http.client.protocol", "org.apache.hc.client5.http.protocol", "org.hibernate.orm.core",
				"software.amazon.awssdk.http.auth", "software.amazon.awssdk.auth.signer"))
			assertTrue(part, parts.contains(part));

		ShippedLevels shipped = ShippedLevels.of(context.getConfiguration());
		for (SecretLoggers.Secret secret : SecretLoggers.ALL) {
			String part = secret.logger();
			Level reveals = secret.most() == Level.INFO ? Level.DEBUG : Level.TRACE;
			assertThrows(part, LevelRevealsSecrets.class, () -> levels.set(part, reveals.name(), admin));
			assertThrows(part, LevelRevealsSecrets.class, () -> levels.set(part + ".Inner", "TRACE", admin));
			levels.set(part, secret.most().name(), admin);
			levels.reset(part, admin);

			String above = part.substring(0, part.lastIndexOf('.'));
			levels.set(above, "TRACE", admin);
			assertEquals(part, Level.TRACE, level(above + ".Other"));
			assertEquals(part, shipped.level(part), level(part));
			assertEquals(part, shipped.level(part), level(part + ".Inner"));
			levels.reset(above, admin);
			assertNull(part, context.getConfiguration().getLoggers().get(part));
		}
		assertEquals(List.of(), levels.changed());
	}

	@Test
	public void testEachFieldsRefusal() throws Exception {
		for (String level : List.of("OFF", "fatal")) {
			FieldRefusal refused = assertThrows(FieldRefusal.class, () -> levels.set("test.shipped", level, admin));
			assertEquals(List.of(new FieldRefusal.Field("level", FieldRefusal.INVALID,
					"Nothing can be set quieter than Error.")), refused.fields());
		}
		for (String level : List.of("loud", "WARNING", ""))
			assertEquals("Choose Error, Warning, Info, Debug or Trace.", assertThrows(FieldRefusal.class,
					() -> levels.set("test.shipped", level, admin)).fields().get(0).message());

		for (String root : List.of("root", "ROOT", "", " "))
			assertEquals(List.of(new FieldRefusal.Field("logger", FieldRefusal.INVALID,
					"The root logger can't be changed here. Name a part of the server, such as "
							+ "com.logicaldoc.healdan.")),
					assertThrows(FieldRefusal.class, () -> levels.set(root, "DEBUG", admin)).fields());
		for (String name : List.of("a..b", "1abc", "com.x y", "com.x.", ".com", "com/x", "com.x;y", "\u00e9t\u00e9"))
			assertEquals(name, List.of(new FieldRefusal.Field("logger", FieldRefusal.INVALID,
					"Name a part as a Java package or class, such as com.logicaldoc.healdan.")),
					assertThrows(FieldRefusal.class, () -> levels.set(name, "DEBUG", admin)).fields());
		assertEquals(FieldRefusal.TOO_LONG, assertThrows(FieldRefusal.class,
				() -> levels.set("a".repeat(LogLevels.MAX_NAME + 1), "DEBUG", admin)).fields().get(0).code());
		levels.set("a".repeat(LogLevels.MAX_NAME), "WARN", admin);
		levels.reset("a".repeat(LogLevels.MAX_NAME), admin);

		// Both at once, and a reset of a name that isn't one
		assertEquals(List.of("logger", "level"), assertThrows(FieldRefusal.class,
				() -> levels.set("root", "OFF", admin)).fields().stream().map(FieldRefusal.Field::name).toList());
		assertThrows(FieldRefusal.class, () -> levels.reset("root", admin));

		// Debug and Trace on a name with no dot, which covers too much of the server (Phase 4's final review); the
		// quieter levels are taken
		for (String whole : List.of("org", "com", "software", "Test"))
			for (String level : List.of("DEBUG", "trace"))
				assertEquals(whole + " " + level, List.of(new FieldRefusal.Field("logger", FieldRefusal.INVALID,
						"A name with no dot covers too much of the server for Debug or Trace. Name a narrower part, "
								+ "such as com.logicaldoc.healdan.")),
						assertThrows(FieldRefusal.class, () -> levels.set(whole, level, admin)).fields());
		// A level that isn't one is said alone
		assertEquals(List.of("level"), assertThrows(FieldRefusal.class, () -> levels.set("org", "loud", admin))
				.fields().stream().map(FieldRefusal.Field::name).toList());
		levels.set("org", "WARN", admin);
		assertEquals(Level.WARN, level("org.example.Thing"));
		levels.set("org", "INFO", admin);
		levels.reset("org", admin);

		// An inner class's name is one
		levels.set("com.example.Outer$Inner", "debug", admin);
		assertEquals(Level.DEBUG, level("com.example.Outer$Inner"));

		assertEquals(Level.WARN, level("test.shipped"));
		assertEquals(List.of("log.level.com.example.Outer$Inner"), settings().names("log.level."));
	}

	/**
	 * Phase 2's review: LogicalDOC's EMailSender at Debug has JavaMail print the SMTP exchange, the password in
	 * base64 included, to standard output. No level makes a part write a secret.
	 */
	@Test
	public void testNoLevelMakesAPartWriteASecret() throws Exception {
		LevelRevealsSecrets refused = assertThrows(LevelRevealsSecrets.class,
				() -> levels.set(EMAIL, "debug", admin));
		assertEquals(EMAIL, refused.logger());
		assertEquals("INFO", refused.most());
		assertEquals(EMAIL + " can't be set more detailed than Info: beyond Info it writes the mail server's "
				+ "password to the server's log or output.", refused.getMessage());
		assertThrows(LevelRevealsSecrets.class, () -> levels.set(EMAIL, "TRACE", admin));
		// A logger under a part is the part's too
		String filter = "com.logicaldoc.core.security.spring.SessionFilter";
		assertEquals(filter + " can't be set more detailed than Info: beyond Info, "
				+ "com.logicaldoc.core.security.spring, which it belongs to, writes session ids to the server's log or "
				+ "output.", assertThrows(LevelRevealsSecrets.class, () -> levels.set(filter, "DEBUG", admin))
						.getMessage());
		// Bound values come only at Trace
		levels.set("org.hibernate.orm.jdbc.bind", "DEBUG", admin);
		assertThrows(LevelRevealsSecrets.class, () -> levels.set("org.hibernate.orm.jdbc.bind", "TRACE", admin));
		assertEquals(List.of("log.level.org.hibernate.orm.jdbc.bind"), settings().names("log.level."));
		levels.set(EMAIL, "INFO", admin);
		levels.set(EMAIL, "ERROR", admin);
		assertEquals(Level.ERROR, level(EMAIL));
		levels.reset(EMAIL, admin);

		// A package above a part may be set: the part keeps what it shipped as, everything else takes the level
		levels.set("com.logicaldoc", "TRACE", admin);
		assertEquals(Level.TRACE, level("com.logicaldoc.healdan.signin.ProviderClient"));
		assertEquals(Level.INFO, level("com.logicaldoc.core.document.DocumentManager"));
		levels.set("com.logicaldoc.core", "DEBUG", admin);
		assertEquals(Level.DEBUG, level("com.logicaldoc.core.document.DocumentManager"));
		assertEquals(Level.INFO, level(EMAIL));
		assertEquals(Level.INFO, level(EMAIL + ".Inner"));
		assertEquals(Level.INFO, level("com.logicaldoc.web.PswRecovery"));
		assertEquals(Level.TRACE, level("com.logicaldoc.web.DisplayServlet"));
		assertEquals(Level.INFO, level("com.logicaldoc.web.UploadServlet"));
		// The file's own level below the package stands, so that part needs nothing of its own
		assertEquals(Level.WARN, level("com.logicaldoc.core.security.spring.SessionFilter"));
		assertNull(context.getConfiguration().getLoggers().get("com.logicaldoc.core.security.spring"));

		// Reset takes the parts' own levels away with the package's
		levels.reset("com.logicaldoc", admin);
		levels.reset("com.logicaldoc.core", admin);
		assertNull(context.getConfiguration().getLoggers().get(EMAIL));
		assertNull(context.getConfiguration().getLoggers().get("com.logicaldoc.web.PswRecovery"));
		assertEquals(Level.INFO, level(EMAIL));
		assertEquals(Level.INFO, level("com.logicaldoc.web.DisplayServlet"));
	}

	/**
	 * A row a later release no longer takes is skipped at start, with one warn line; one with a part's name and a level
	 * is listed with why, so Reset can remove it, and one with neither is listed nowhere
	 */
	@Test
	public void testAStaleRowIsSkippedAtStart() throws Exception {
		settings().set("log.level.not a name", "DEBUG");
		settings().set("log.level.test.off", "OFF");
		settings().set("log.level." + EMAIL, "DEBUG");
		settings().set("log.level.test.shipped", "DEBUG");
		settings().set("log.level.org", "TRACE");

		try (LogCapture warnings = LogCapture.of(LogLevels.class)) {
			levels.applyAll();
			assertEquals(4, warnings.lines().size());
			assertTrue(warnings.lines().toString(), warnings.lines().stream().allMatch(l -> l.startsWith("WARN ")));
			assertTrue(warnings.lines().get(0), warnings.lines().stream()
					.anyMatch(l -> l.contains(EMAIL) && l.contains("the mail server's password")));
			assertTrue(warnings.lines().toString(), warnings.lines().stream()
					.anyMatch(l -> l.contains("log.level.org") && l.contains("covers too much of the server")));
		}
		assertEquals(Level.INFO, level("org.example.Thing"));
		assertEquals(Level.DEBUG, level("test.shipped"));
		assertEquals(Level.INFO, level("test.off"));
		assertEquals(Level.INFO, level(EMAIL));
		List<LogLevel> listed = levels.changed();
		assertEquals(List.of(EMAIL, "org", "test.shipped"), listed.stream().map(LogLevel::logger).toList());
		assertTrue(listed.get(0).skipped(), listed.get(0).skipped().contains("the mail server's password"));
		assertTrue(listed.get(1).skipped(), listed.get(1).skipped().contains("covers too much of the server"));
		assertEquals(new LogLevel("test.shipped", "DEBUG", "WARN"), listed.get(2));
		// The rows stay; a reload puts back what was applied, with no warn again
		try (LogCapture warnings = LogCapture.of(LogLevels.class)) {
			context.reconfigure();
			assertEquals(List.of(), warnings.lines());
		}
		assertEquals(Level.DEBUG, level("test.shipped"));
		assertEquals("OFF", settings().get("log.level.test.off"));

		// A listed one is reset as any other, its row gone
		assertTrue(levels.reset(EMAIL, admin));
		assertNull(settings().get("log.level." + EMAIL));
		assertEquals(Level.INFO, level(EMAIL));
	}

	/**
	 * Phase 4's final review: the row and its record commit before the levels are read again, so a failure to read
	 * them then is a warn line, not an error to the caller, and the next change or start applies them
	 */
	@Test
	public void testAFailedReloadAfterTheCommitKeepsTheChange() throws Exception {
		levels.reloading = () -> {
			throw new DataAccessResourceFailureException("The database didn't answer");
		};
		try (LogCapture warnings = LogCapture.of(LogLevels.class)) {
			levels.set("test.shipped", "DEBUG", admin);
			levels.set("test.fresh", "TRACE", admin);
			assertTrue(levels.reset("test.fresh", admin));
			assertEquals(3, warnings.lines().size());
			assertTrue(warnings.lines().get(0), warnings.lines().get(0).contains("DataAccessResourceFailureException"));
		} finally {
			levels.reloading = () -> {
			};
		}
		assertEquals("DEBUG", settings().get("log.level.test.shipped"));
		assertNull(settings().get("log.level.test.fresh"));
		assertEquals(3, events().size());

		levels.applyAll();
		assertEquals(Level.DEBUG, level("test.shipped"));
		assertEquals(Level.INFO, level("test.fresh"));
	}

	/** A level set again as stored records nothing, but is applied again, so a second try mends a failed apply */
	@Test
	public void testSettingTheStoredLevelAgainAppliesIt() throws Exception {
		levels.reloading = () -> {
			throw new DataAccessResourceFailureException("The database didn't answer");
		};
		try {
			levels.set("test.shipped", "DEBUG", admin);
		} finally {
			levels.reloading = () -> {
			};
		}
		assertEquals(Level.WARN, level("test.shipped"));

		levels.set("test.shipped", "DEBUG", admin);

		assertEquals(Level.DEBUG, level("test.shipped"));
		assertEquals(1, events().size());
	}

	/** Phase 4's final review: the bean's end takes its listener off the logging, so a reload no longer applies it */
	@Test
	public void testTheBeansEndTakesItsListenerOff() throws Exception {
		levels.set("test.shipped", "DEBUG", admin);
		assertEquals(Level.DEBUG, level("test.shipped"));
		assertTrue(LogLevels.class.getDeclaredMethod("detach").isAnnotationPresent(PreDestroy.class));

		levels.detach();
		context.reconfigure();

		assertEquals(Level.WARN, level("test.shipped"));
	}

	/**
	 * Phase 4's final review: a reset while the logging configuration's file can't be read puts back the level the
	 * logger had before Healdan changed it, not none
	 */
	@Test
	public void testAResetWithTheFileUnreadableKeepsTheLevelTheLoggerHad() throws Exception {
		Path file = Files.createTempFile("levels-log4j", ".xml");
		Files.copy(Path.of(LogLevelsTest.class.getResource("/healdan/admin/logs/levels-log4j.xml").toURI()), file,
				StandardCopyOption.REPLACE_EXISTING);
		LoggerContext unread = new LoggerContext("LogLevelsTest-unread", null, file.toUri());
		unread.start();
		try {
			levels.logging = () -> unread;
			levels.set("test.shipped", "DEBUG", admin);
			levels.set("test.shipped.Quiet", "TRACE", admin);
			levels.set("test.alone", "DEBUG", admin);
			levels.set("test.fresh", "DEBUG", admin);
			Files.delete(file);

			levels.reset("test.shipped", admin);
			levels.reset("test.shipped.Quiet", admin);
			levels.reset("test.alone", admin);
			levels.reset("test.fresh", admin);

			assertEquals(Level.WARN, unread.getLogger("test.shipped").getLevel());
			assertEquals(Level.ERROR, unread.getLogger("test.shipped.Quiet").getLevel());
			assertEquals(Level.INFO, unread.getLogger("test.alone").getLevel());
			assertFalse(unread.getConfiguration().getLoggers().get("test.alone").isAdditive());
			assertNull(unread.getConfiguration().getLoggers().get("test.fresh"));
		} finally {
			levels.detach();
			unread.stop();
			Files.deleteIfExists(file);
		}
	}

	/** An error still reaches the Errors screen from a logger set to Error, its own configuration made or not */
	@Test
	public void testTheErrorCaptureStillReceivesErrors() throws Exception {
		ErrorCapture capture = ErrorCaptureTestHooks.attachedTo(context);
		try {
			levels.set("test.alone", "ERROR", admin);
			levels.set("test.fresh", "ERROR", admin);
			levels.set("test.shipped", "TRACE", admin);

			context.getLogger("test.alone").error("Alone");
			context.getLogger("test.alone").warn("Not at Error");
			context.getLogger("test.fresh.Child").error("Fresh");
			context.getLogger("test.shipped.Child").error("Shipped");

			List<CapturedError> errors = ErrorCaptureTestHooks.drain(capture);
			assertEquals(List.of("test.alone Alone", "test.fresh.Child Fresh", "test.shipped.Child Shipped"),
					errors.stream().map(e -> e.logger() + " " + e.message()).toList());

			// After a reload too
			context.reconfigure();
			context.getLogger("test.fresh.Child").error("Again");
			assertEquals(1, ErrorCaptureTestHooks.drain(capture).size());
			assertEquals(Level.ERROR, level("test.fresh.Child"));
		} finally {
			capture.detach();
		}
	}
}
