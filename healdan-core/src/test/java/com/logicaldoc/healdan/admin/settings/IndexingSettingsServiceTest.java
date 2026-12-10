// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.sql.SQLException;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.sql.DataSource;

import org.junit.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import com.logicaldoc.core.security.user.User;
import com.logicaldoc.healdan.AbstractHealdanTestCase;
import com.logicaldoc.healdan.admin.FieldRefusal;
import com.logicaldoc.healdan.support.HealdanFixtures;
import com.logicaldoc.healdan.util.StorableText;
import com.logicaldoc.util.config.ContextProperties;
import com.logicaldoc.util.plugin.PluginException;
import com.logicaldoc.util.spring.Context;

/**
 * Settings > Indexing (Admin app Stage 2 spec section 7.8): each field's check and the key it lands in, the patterns,
 * the choice and the time limit with the default tenant's prefix, the text limit and the threads global.
 */
public class IndexingSettingsServiceTest extends AbstractHealdanTestCase {

	private static final List<String> LD_KEYS = List.of("default.index.includes", "default.index.excludes",
			"default.index.ignorecontenterror", "default.index.skiponerror", "default.parser.timeout",
			"index.maxtext", "threadpool.IndexerTask.max");

	private final Map<String, String> savedConfig = new HashMap<>();

	private User admin;

	@Override
	public void setUp() throws IOException, SQLException, PluginException {
		super.setUp();
		for (String name : LD_KEYS)
			savedConfig.put(name, config().getProperty(name));
		try {
			admin = new HealdanFixtures().admin();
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

	private static IndexingSettingsService service() {
		return Context.get(IndexingSettingsService.class);
	}

	private static List<String> events() {
		return new JdbcTemplate(Context.get(DataSource.class)).query(
				"select hd_area, hd_action, hd_targetkind, hd_targetid, hd_targetname, hd_detail from hd_admin_event"
						+ " order by hd_id",
				(rs, n) -> "%s %s %s %s %s %s".formatted(rs.getString(1), rs.getString(2), rs.getString(3),
						rs.getString(4), rs.getString(5), rs.getString(6)));
	}

	private static IndexingSettings page(String includes, String excludes, String unreadable, int timeout,
			int maxText, int threads) {
		return new IndexingSettings(includes, excludes, unreadable, timeout, maxText, threads, false);
	}

	private static void set(Map<String, String> values) {
		values.forEach((key, value) -> config().setProperty(key, value));
	}

	@Test
	public void testReadsTheDefaults() {
		for (String key : LD_KEYS)
			config().remove(key);
		// As LogicalDOC's code that reads each key takes a missing one: its Indexer runs on 1 thread then
		assertEquals(page("", "", IndexingSettingsService.RETRY, 120, 0, 1), service().read());

		set(Map.of("default.index.includes", "*.pdf, ,*.docx,*.pdf", "default.index.excludes", "*.exe,*.bin",
				"default.index.skiponerror", "true", "default.parser.timeout", "45", "index.maxtext", "-1",
				"threadpool.IndexerTask.max", "4"));
		assertEquals(page("*.pdf, *.docx", "*.exe, *.bin", IndexingSettingsService.SKIP, 45, 0, 4), service().read());

		// Ignoring a file that can't be read wins, as in CE's index; no limit reads as 0, which a save refuses
		set(Map.of("default.index.ignorecontenterror", "true", "default.parser.timeout", "0", "index.maxtext",
				"50000"));
		IndexingSettings read = service().read();
		assertEquals(IndexingSettingsService.PROPERTIES, read.unreadable());
		assertEquals(0, read.timeoutSeconds());
		assertEquals(50000, read.maxTextCharacters());
		assertEquals(false, read.threadsNeedRestart());

		// What CE takes for a value it can't read
		set(Map.of("default.parser.timeout", "soon", "index.maxtext", "lots", "threadpool.IndexerTask.max", "x"));
		read = service().read();
		assertEquals(120, read.timeoutSeconds());
		assertEquals(0, read.maxTextCharacters());
		assertEquals(1, read.threads());

		// A number outside what a save takes, as LogicalDOC's own screen writes any, reads as stored, for the page to
		// say so beside it (Phase 4's final review)
		set(Map.of("threadpool.IndexerTask.max", "12"));
		assertEquals(12, service().read().threads());
	}

	@Test
	public void testSavesEachFieldUnderItsKey() throws Exception {
		set(Map.of("default.index.includes", "", "default.index.excludes", "*.exe,*.bin,*.iso",
				"default.index.ignorecontenterror", "false", "default.index.skiponerror", "false",
				"default.parser.timeout", "120", "index.maxtext", "-1", "threadpool.IndexerTask.max", "2"));

		service().save(page(" *.pdf , *.DOCX,,*.pdf", "*.exe", IndexingSettingsService.SKIP, 30, 100000, 6), admin);

		ContextProperties file = new ContextProperties();
		for (ContextProperties config : List.of(config(), file)) {
			assertEquals("*.pdf,*.DOCX", config.getProperty("default.index.includes"));
			assertEquals("*.exe", config.getProperty("default.index.excludes"));
			assertEquals("false", config.getProperty("default.index.ignorecontenterror"));
			assertEquals("true", config.getProperty("default.index.skiponerror"));
			assertEquals("30", config.getProperty("default.parser.timeout"));
			assertEquals("100000", config.getProperty("index.maxtext"));
			assertEquals("6", config.getProperty("threadpool.IndexerTask.max"));
		}
		assertEquals(page("*.pdf, *.DOCX", "*.exe", IndexingSettingsService.SKIP, 30, 100000, 6), service().read());

		assertEquals(List.of("SETTINGS settings.changed settings null Indexing "
				+ "{\"excludes\":{\"before\":\"*.exe, *.bin, *.iso\",\"after\":\"*.exe\"},"
				+ "\"includes\":{\"before\":\"\",\"after\":\"*.pdf, *.DOCX\"},"
				+ "\"maxTextCharacters\":{\"before\":\"0\",\"after\":\"100000\"},"
				+ "\"threads\":{\"before\":\"2\",\"after\":\"6\"},"
				+ "\"timeoutSeconds\":{\"before\":\"120\",\"after\":\"30\"},"
				+ "\"unreadable\":{\"before\":\"retry\",\"after\":\"skip\"}}"), events());
	}

	/** The page's 0 for the text kept is the key's -1, and any negative reads as 0 */
	@Test
	public void testAllOfTheTextIsMinusOne() throws Exception {
		config().setProperty("index.maxtext", "5000");
		IndexingSettings now = service().read();
		service().save(page(now.includes(), now.excludes(), now.unreadable(), 60, 0, 2), admin);
		assertEquals("-1", config().getProperty("index.maxtext"));
		assertEquals("-1", new ContextProperties().getProperty("index.maxtext"));
		assertEquals(0, service().read().maxTextCharacters());

		config().setProperty("index.maxtext", "-7");
		assertEquals(0, service().read().maxTextCharacters());
	}

	@Test
	public void testEachChoiceWritesBothKeys() throws Exception {
		IndexingSettings now = service().read();
		service().save(page(now.includes(), now.excludes(), IndexingSettingsService.SKIP, 60, 0, 2), admin);
		assertEquals("false", config().getProperty("default.index.ignorecontenterror"));
		assertEquals("true", config().getProperty("default.index.skiponerror"));

		// The properties alone leave skip on error as it is: it then applies only to the index's own failures
		service().save(page(now.includes(), now.excludes(), IndexingSettingsService.PROPERTIES, 60, 0, 2), admin);
		assertEquals("true", config().getProperty("default.index.ignorecontenterror"));
		assertEquals("true", config().getProperty("default.index.skiponerror"));
		assertEquals(IndexingSettingsService.PROPERTIES, service().read().unreadable());

		service().save(page(now.includes(), now.excludes(), IndexingSettingsService.RETRY, 60, 0, 2), admin);
		assertEquals("false", config().getProperty("default.index.ignorecontenterror"));
		assertEquals("false", config().getProperty("default.index.skiponerror"));
	}

	@Test
	public void testOnlyWhatChangedIsRecordedAndAListLeftAsItWasKeepsItsText() throws Exception {
		config().setProperty("default.index.excludes", "*.exe, *.bin");
		config().setProperty("default.parser.timeout", "60");
		IndexingSettings now = service().read();
		service().save(page(now.includes(), now.excludes(), now.unreadable(), now.timeoutSeconds() + 1,
				now.maxTextCharacters(), now.threads()), admin);

		assertEquals("*.exe, *.bin", config().getProperty("default.index.excludes"));
		assertEquals(1, events().size());
		assertTrue(events().get(0), events().get(0).endsWith("Indexing {\"timeoutSeconds\":{\"before\":\""
				+ now.timeoutSeconds() + "\",\"after\":\"" + (now.timeoutSeconds() + 1) + "\"}}"));

		service().save(service().read(), admin);
		assertEquals(1, events().size());
	}

	@Test
	public void testEveryFieldsRefusalAtOnceWritesNothing() throws Exception {
		config().setProperty("default.parser.timeout", "120");
		config().setProperty("threadpool.IndexerTask.max", "2");
		FieldRefusal refused = assertThrows(FieldRefusal.class,
				() -> service().save(page("*.pdf,${HOME}", "_b64_ZXhl", "ignore", 9, -1, 9), admin));

		assertEquals(List.of(
				new FieldRefusal.Field("includes", FieldRefusal.INVALID,
						"A file pattern cannot contain ${, which LogicalDOC reads as the start of a variable."),
				new FieldRefusal.Field("excludes", FieldRefusal.INVALID,
						"A file pattern cannot start with _b64_, which LogicalDOC reads as encoded text."),
				new FieldRefusal.Field("unreadable", FieldRefusal.INVALID,
						"Choose what happens to a file whose text can't be read."),
				new FieldRefusal.Field("timeoutSeconds", FieldRefusal.OUT_OF_RANGE,
						"The time to read one file must be between 10 and 86,400 seconds."),
				new FieldRefusal.Field("maxTextCharacters", FieldRefusal.OUT_OF_RANGE,
						"The text kept from one file must be 0 characters (all of it) or more."),
				new FieldRefusal.Field("threads", FieldRefusal.OUT_OF_RANGE,
						"The files read at once must be between 1 and 8.")),
				refused.fields());

		assertEquals("120", config().getProperty("default.parser.timeout"));
		assertEquals("2", config().getProperty("threadpool.IndexerTask.max"));
		assertEquals(List.of(), events());
	}

	@Test
	public void testTheLimitsEnds() throws Exception {
		IndexingSettings now = service().read();
		for (int[] bad : new int[][] { { 0, 2 }, { 86_401, 2 }, { 10, 0 } })
			assertThrows(FieldRefusal.class, () -> service()
					.save(page(now.includes(), now.excludes(), now.unreadable(), bad[0], 0, bad[1]), admin));
		service().save(page(now.includes(), now.excludes(), now.unreadable(), 10, 0, 1), admin);
		assertEquals("10", config().getProperty("default.parser.timeout"));
		service().save(page(now.includes(), now.excludes(), now.unreadable(), 86_400, 0, 8), admin);
		assertEquals("86400", config().getProperty("default.parser.timeout"));
		assertEquals("8", config().getProperty("threadpool.IndexerTask.max"));
	}

	/** A pattern a person types passes {@link StorableText#holds}, and the file's own rules */
	@Test
	public void testAPatternHealdanCantKeepIsRefused() throws Exception {
		String stored = config().getProperty("default.index.includes");
		for (String pattern : List.of("*.p\u0000df", "\ud800.pdf", "*.\u0434\u043e\u043a", "*.pdf\nx")) {
			FieldRefusal refused = assertThrows(FieldRefusal.class,
					() -> service().save(page("*.pdf, " + pattern, "", IndexingSettingsService.RETRY, 60, 0, 2),
							admin));
			assertEquals(1, refused.fields().size());
			assertEquals("includes", refused.fields().get(0).name());
			assertEquals(FieldRefusal.INVALID, refused.fields().get(0).code());
			assertTrue(refused.fields().get(0).message(),
					refused.fields().get(0).message().startsWith("A file pattern cannot "));
		}
		FieldRefusal refused = assertThrows(FieldRefusal.class, () -> service()
				.save(page("\ud800", "", IndexingSettingsService.RETRY, 60, 0, 2), admin));
		assertEquals("A file pattern cannot contain " + StorableText.CANT_KEEP + ".",
				refused.fields().get(0).message());
		assertEquals(stored, config().getProperty("default.index.includes"));
		assertEquals(List.of(), events());
	}

	@Test
	public void testNullPatternsMeanNone() throws Exception {
		config().setProperty("default.index.excludes", "*.exe");
		service().save(new IndexingSettings(null, null, IndexingSettingsService.RETRY, 60, 0, 2, true), admin);
		assertEquals("", service().read().includes());
		assertEquals("", service().read().excludes());
		assertEquals("", config().getProperty("default.index.excludes"));
	}
}
