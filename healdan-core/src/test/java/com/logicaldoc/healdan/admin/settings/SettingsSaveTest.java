// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.IOException;
import java.lang.reflect.Field;
import java.net.URISyntaxException;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import javax.sql.DataSource;

import org.springframework.jdbc.core.JdbcTemplate;
import org.junit.Test;

import com.logicaldoc.core.security.user.User;
import com.logicaldoc.healdan.AbstractHealdanTestCase;
import com.logicaldoc.healdan.HealdanRuleException;
import com.logicaldoc.healdan.admin.AdminEvent.Change;
import com.logicaldoc.healdan.admin.FieldRefusal;
import com.logicaldoc.healdan.setting.HealdanSettings;
import com.logicaldoc.healdan.support.HealdanFixtures;
import com.logicaldoc.util.config.ContextProperties;
import com.logicaldoc.util.plugin.PluginException;
import com.logicaldoc.util.spring.Context;

/**
 * The settings pages' save (Admin app Stage 2 spec sections 6.2 and 8): Healdan's settings in a transaction, then
 * LogicalDOC's file once; a file that can't be written puts Healdan's back and records nothing (Review Focus 4).
 */
public class SettingsSaveTest extends AbstractHealdanTestCase {

	private static final String HD_A = HealdanSettings.COPY_MAX_DOCUMENTS;

	private static final String HD_B = HealdanSettings.ZIP_MAX_DOCUMENTS;

	private static final String LD = LogicalDocSettings.UPLOAD_MAX_SIZE;

	private final HealdanFixtures fx = new HealdanFixtures();

	private final Map<String, String> savedConfig = new HashMap<>();

	private User admin;

	@Override
	public void setUp() throws IOException, SQLException, PluginException {
		super.setUp();
		for (String name : List.of(LD, LogicalDocSettings.UPLOAD_DISALLOW))
			savedConfig.put(name, config().getProperty(name));
		try {
			admin = fx.admin();
		} catch (Exception e) {
			throw new IllegalStateException(e);
		}
	}

	@Override
	public void tearDown() throws IOException {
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

	private static SettingsSave save() {
		return Context.get(SettingsSave.class);
	}

	private static HealdanSettings settings() {
		return HealdanSettings.get();
	}

	private static JdbcTemplate jdbc() {
		return new JdbcTemplate(Context.get(DataSource.class));
	}

	private static List<String> events() {
		return jdbc().query(
				"select hd_area, hd_action, hd_targetkind, hd_targetid, hd_targetname, hd_detail from hd_admin_event"
						+ " order by hd_id",
				(rs, n) -> "%s %s %s %s %s %s".formatted(rs.getString(1), rs.getString(2), rs.getString(3),
						rs.getString(4), rs.getString(5), rs.getString(6)));
	}

	private static Map<String, String> map(String... keysAndValues) {
		Map<String, String> map = new LinkedHashMap<>();
		for (int i = 0; i < keysAndValues.length; i += 2)
			map.put(keysAndValues[i], keysAndValues[i + 1]);
		return map;
	}

	/** The file the configuration was read from, as CE finds it */
	private static File configFile() throws URISyntaxException {
		URL url = ContextProperties.class.getClassLoader().getResource(System.getProperty(ContextProperties.LD_CONFIG));
		return new File(url.toURI());
	}

	@Test
	public void testWritesBothAndRecordsOnce() throws Exception {
		save().save("Documents", map(HD_A, "7"), map(LD, "33"),
				() -> Map.of("copyMaxDocuments", new Change("50", "7"), "largestFileMb", new Change("10", "33")),
				admin);

		assertEquals("7", settings().get(HD_A));
		assertEquals("33", config().getProperty(LD));
		// In the file too, as a restart reads it
		assertEquals("33", new ContextProperties().getProperty(LD));
		assertEquals(List.of("SETTINGS settings.changed settings null Documents "
				+ "{\"copyMaxDocuments\":{\"before\":\"50\",\"after\":\"7\"},"
				+ "\"largestFileMb\":{\"before\":\"10\",\"after\":\"33\"}}"), events());
	}

	@Test
	public void testHealdansOnlyRecordsInItsTransaction() throws Exception {
		save().save("Firm", map(HD_A, "8"), Map.of(), () -> Map.of("copyMaxDocuments", new Change("50", "8")),
				admin);

		assertEquals("8", settings().get(HD_A));
		assertEquals(1, events().size());
	}

	@Test
	public void testNothingChangedWritesNothing() throws Exception {
		settings().set(HD_A, "9");
		save().save("Documents", map(HD_A, "9", HD_B, "12"), map(LD, "44"), Map::of, admin);

		assertNull(settings().get(HD_B));
		assertFalse("44".equals(config().getProperty(LD)));
		assertEquals(List.of(), events());
	}

	@Test
	public void testAFailedStepWritesNothing() throws Exception {
		HealdanRuleException refused = assertThrows(HealdanRuleException.class,
				() -> save().save("Firm", map(HD_A, "8"), Map.of(),
						() -> Map.of("copyMaxDocuments", new Change("50", "8")), admin, () -> {
							throw new HealdanRuleException("No.");
						}));

		assertEquals("No.", refused.getMessage());
		assertNull(settings().get(HD_A));
		assertEquals(List.of(), events());
	}

	@Test
	public void testAStepGoesWithHealdansSettingsOnly() {
		assertThrows(IllegalArgumentException.class, () -> save().save("Firm", map(HD_A, "8"), map(LD, "5"),
				() -> Map.of("copyMaxDocuments", new Change("50", "8")), admin, () -> {
				}));
	}

	/**
	 * #371's review: only the keys whose value differs from what LogicalDOC reads are written, so a key stored as a
	 * ${...} reference keeps its stored text when another field of the page is saved
	 */
	@Test
	public void testAKeyLeftAsItWasKeepsItsStoredText() throws Exception {
		System.setProperty("healdan.test.refused", "exe");
		try {
			config().setProperty(LogicalDocSettings.UPLOAD_DISALLOW, "${healdan.test.refused}");
			config().write();
			// The page read the expanded value, and sends it back unchanged with another field changed
			assertEquals("exe", LogicalDocSettings.get(LogicalDocSettings.UPLOAD_DISALLOW));

			save().save("Documents", Map.of(), map(LD, "33", LogicalDocSettings.UPLOAD_DISALLOW, "exe"),
					() -> Map.of("largestFileMb", new Change("10", "33")), admin);

			assertEquals("33", config().getProperty(LD));
			assertEquals("${healdan.test.refused}", config().get(LogicalDocSettings.UPLOAD_DISALLOW));
			ContextProperties file = new ContextProperties();
			assertEquals("33", file.getProperty(LD));
			assertEquals("${healdan.test.refused}", file.get(LogicalDocSettings.UPLOAD_DISALLOW));
		} finally {
			System.clearProperty("healdan.test.refused");
		}
	}

	/**
	 * #371's review: a changed key that context-override.properties sets refuses the save, naming the key, as
	 * LogicalDOC would go on reading the override's value; nothing is written or recorded
	 */
	@Test
	public void testAChangedKeyTheOverrideSetsRefusesTheSave() throws Exception {
		config().setProperty(LD, "10");
		config().write();
		try (AutoCloseable override = override(LD, "77")) {
			HealdanRuleException refused = assertThrows(HealdanRuleException.class,
					() -> save().save("Documents", map(HD_A, "7"), map(LD, "33"),
							() -> Map.of("copyMaxDocuments", new Change("50", "7"),
									"largestFileMb", new Change("77", "33")),
							admin));
			assertTrue(refused.getMessage(), refused.getMessage().contains(LD));
			assertFalse(refused instanceof FieldRefusal);
		}

		assertNull(settings().get(HD_A));
		assertEquals("10", config().getProperty(LD));
		assertEquals("10", new ContextProperties().getProperty(LD));
		assertEquals(List.of(), events());
	}

	/** An overridden key the page leaves as LogicalDOC reads it doesn't refuse the save, and isn't written */
	@Test
	public void testAnUnchangedOverriddenKeyDoesntRefuse() throws Exception {
		config().setProperty(LD, "10");
		config().write();
		try (AutoCloseable override = override(LD, "77")) {
			save().save("Documents", map(HD_A, "7"), map(LD, "77"),
					() -> Map.of("copyMaxDocuments", new Change("50", "7")), admin);
		}

		assertEquals("7", settings().get(HD_A));
		assertEquals("10", config().get(LD));
		assertEquals("10", new ContextProperties().get(LD));
		assertEquals(1, events().size());
	}

	/**
	 * Gives the shared configuration an override of the key, as context-override.properties would, until closed
	 */
	private static AutoCloseable override(String key, String value) throws ReflectiveOperationException {
		Field field = ContextProperties.class.getDeclaredField("overrideProperties");
		field.setAccessible(true);
		Properties overrides = (Properties) field.get(config());
		overrides.setProperty(key, value);
		assertEquals(value, config().getProperty(key));
		return () -> overrides.remove(key);
	}

	/** Review Focus 4: context.properties can't be written once hd_setting has committed */
	@Test
	public void testAFileThatCantBeWrittenPutsHealdansSettingsBack() throws Exception {
		settings().set(HD_B, "5");
		String before = config().getProperty(LD);
		File file = configFile();
		Path aside = file.toPath().resolveSibling(file.getName() + ".aside");
		Files.move(file.toPath(), aside, StandardCopyOption.REPLACE_EXISTING);
		// A folder where the file was, which neither a copy nor a move can replace, even for root
		Files.createDirectory(file.toPath());
		Files.writeString(file.toPath().resolve("keep"), "x");
		try {
			SettingsSave.NotSaved failed = assertThrows(SettingsSave.NotSaved.class,
					() -> save().save("Documents", map(HD_A, "7", HD_B, "6"), map(LD, "33"),
							() -> Map.of("copyMaxDocuments", new Change("50", "7"),
									"zipMaxDocuments", new Change("5", "6"),
									"largestFileMb", new Change("10", "33")),
							admin));
			assertTrue(failed.getMessage(), failed.getMessage().contains("Nothing was changed"));
		} finally {
			Files.delete(file.toPath().resolve("keep"));
			Files.delete(file.toPath());
			Files.move(aside, file.toPath());
		}

		assertNull(settings().get(HD_A));
		assertEquals("5", settings().get(HD_B));
		assertEquals(before, config().getProperty(LD));
		assertEquals(List.of(), events());
	}

	/**
	 * Final review I1: a file written whole that gives back another value, as a character above U+00FF comes back,
	 * is written again as it was, so the next start doesn't read the new values; memory and Healdan's rows are put
	 * back, and nothing is recorded
	 */
	@Test
	public void testAFileThatGivesBackAnotherValueIsWrittenAgainAsItWas() throws Exception {
		config().setProperty(LogicalDocSettings.UPLOAD_DISALLOW, "exe");
		config().setProperty(LD, "10");
		config().write();

		SettingsSave.NotSaved failed = assertThrows(SettingsSave.NotSaved.class,
				() -> save().save("Documents", map(HD_A, "7"),
						map(LD, "33", LogicalDocSettings.UPLOAD_DISALLOW, "exe,\u0434\u043e\u043a"),
						() -> Map.of("copyMaxDocuments", new Change("50", "7"), "largestFileMb", new Change("10", "33"),
								"refusedTypes", new Change("exe", "exe, \u0434\u043e\u043a")),
						admin));
		assertTrue(failed.getMessage(), failed.getMessage().contains("Nothing was changed"));

		assertEquals("10", config().getProperty(LD));
		assertEquals("exe", config().getProperty(LogicalDocSettings.UPLOAD_DISALLOW));
		// The file too, as the next start reads it
		ContextProperties file = new ContextProperties();
		assertEquals("10", file.getProperty(LD));
		assertEquals("exe", file.getProperty(LogicalDocSettings.UPLOAD_DISALLOW));
		assertNull(settings().get(HD_A));
		assertEquals(List.of(), events());
	}

	/** Review Focus 4: two administrators saving one page at once leave one of their pages, whole */
	@Test
	public void testTwoSavesAtOnceLeaveOnePageWhole() throws Exception {
		ExecutorService pool = Executors.newFixedThreadPool(2);
		try {
			for (int round = 0; round < 5; round++) {
				CyclicBarrier start = new CyclicBarrier(2);
				List<Future<?>> saves = new ArrayList<>();
				for (String page : List.of("1" + round, "2" + round))
					saves.add(pool.submit(() -> {
						start.await(10, TimeUnit.SECONDS);
						save().save("Documents", map(HD_A, page, HD_B, page), map(LD, page),
								() -> Map.of("copyMaxDocuments", new Change(settings().get(HD_A), page)), admin);
						return null;
					}));
				for (Future<?> f : saves)
					f.get(60, TimeUnit.SECONDS);

				String a = settings().get(HD_A);
				assertEquals(a, settings().get(HD_B));
				assertEquals(a, config().getProperty(LD));
				assertEquals(a, new ContextProperties().getProperty(LD));
			}
		} finally {
			pool.shutdownNow();
		}
		assertEquals(10, events().size());
	}
}
