// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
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
import com.logicaldoc.healdan.setting.HealdanSettings;
import com.logicaldoc.healdan.support.HealdanFixtures;
import com.logicaldoc.util.config.ContextProperties;
import com.logicaldoc.util.plugin.PluginException;
import com.logicaldoc.util.spring.Context;

/**
 * Settings > Documents (Admin app Stage 2 spec section 7.5): each field's check and the key it lands in, LogicalDOC's
 * in {@code context.properties} with the default tenant's prefix and Healdan's in {@code hd_setting}.
 */
public class DocumentSettingsServiceTest extends AbstractHealdanTestCase {

	private static final List<String> LD_KEYS = List.of("default.upload.maxsize", "default.upload.disallow",
			"default.gui.preview.maxfilesize");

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

	private static DocumentSettingsService service() {
		return Context.get(DocumentSettingsService.class);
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

	private static DocumentSettings page(int largest, List<String> types, int preview, int copy, int zip,
			long zipBytes, int removed) {
		return new DocumentSettings(largest, types, preview, copy, zip, zipBytes, removed);
	}

	@Test
	public void testReadsTheDefaults() {
		config().remove("default.upload.maxsize");
		config().remove("default.upload.disallow");
		config().remove("default.gui.preview.maxfilesize");
		// CE's own defaults where the file has none, and Healdan's settings' own
		assertEquals(new DocumentSettings(10, List.of(), 0, 50, 1000, 2147483648L, 30), service().read());

		config().setProperty("default.upload.maxsize", "100");
		config().setProperty("default.upload.disallow", "exe, .ISO,,");
		config().setProperty("default.gui.preview.maxfilesize", "20");
		assertEquals(new DocumentSettings(100, List.of("exe", "iso"), 20, 50, 1000, 2147483648L, 30),
				service().read());
	}

	@Test
	public void testSavesEachFieldUnderItsKey() throws Exception {
		config().setProperty("default.upload.maxsize", "100");
		config().setProperty("default.upload.disallow", "exe,iso");
		config().setProperty("default.gui.preview.maxfilesize", "0");

		service().save(page(250, List.of(" .EXE ", "Bat", "", "exe"), 15, 20, 300, 1000000L, 90), admin);

		assertEquals("250", config().getProperty("default.upload.maxsize"));
		assertEquals("exe,bat", config().getProperty("default.upload.disallow"));
		assertEquals("15", config().getProperty("default.gui.preview.maxfilesize"));
		ContextProperties file = new ContextProperties();
		assertEquals("250", file.getProperty("default.upload.maxsize"));
		assertEquals("exe,bat", file.getProperty("default.upload.disallow"));
		assertEquals("15", file.getProperty("default.gui.preview.maxfilesize"));
		assertEquals("20", settings().get("copy.maxDocuments"));
		assertEquals("300", settings().get("zip.maxDocuments"));
		assertEquals("1000000", settings().get("zip.maxBytes"));
		assertEquals("90", settings().get("trash.removedDays"));
		assertEquals(new DocumentSettings(250, List.of("exe", "bat"), 15, 20, 300, 1000000L, 90), service().read());

		assertEquals(List.of("SETTINGS settings.changed settings null Documents "
				+ "{\"copyMaxDocuments\":{\"before\":\"50\",\"after\":\"20\"},"
				+ "\"largestFileMb\":{\"before\":\"100\",\"after\":\"250\"},"
				+ "\"previewLargestMb\":{\"before\":\"0\",\"after\":\"15\"},"
				+ "\"refusedTypes\":{\"before\":\"exe, iso\",\"after\":\"exe, bat\"},"
				+ "\"removedDays\":{\"before\":\"30\",\"after\":\"90\"},"
				+ "\"zipMaxBytes\":{\"before\":\"2147483648\",\"after\":\"1000000\"},"
				+ "\"zipMaxDocuments\":{\"before\":\"1000\",\"after\":\"300\"}}"), events());
	}

	@Test
	public void testOnlyWhatChangedIsRecorded() throws Exception {
		DocumentSettings now = service().read();
		service().save(new DocumentSettings(now.largestFileMb(), now.refusedTypes(), now.previewLargestMb(),
				now.copyMaxDocuments(), now.zipMaxDocuments(), now.zipMaxBytes(), 60), admin);

		assertEquals(List.of("SETTINGS settings.changed settings null Documents "
				+ "{\"removedDays\":{\"before\":\"30\",\"after\":\"60\"}}"), events());

		service().save(service().read(), admin);
		assertEquals(1, events().size());
	}

	@Test
	public void testEveryFieldsRefusalAtOnceWritesNothing() throws Exception {
		config().setProperty("default.upload.maxsize", "100");
		FieldRefusal refused = assertThrows(FieldRefusal.class,
				() -> service().save(page(0, List.of("exe", "my type"), -1, 0, 0, 0L, 366), admin));

		assertEquals(List.of(
				// Review Focus 1: a largest file of 0 would stop all filing
				new FieldRefusal.Field("largestFileMb", FieldRefusal.OUT_OF_RANGE,
						"The largest file must be at least 1 MB."),
				new FieldRefusal.Field("refusedTypes", FieldRefusal.INVALID,
						"'my type' isn't a file type. Write each as its extension, such as exe."),
				new FieldRefusal.Field("previewLargestMb", FieldRefusal.OUT_OF_RANGE,
						"The largest Office file to preview must be 0 MB (no limit) or more."),
				new FieldRefusal.Field("copyMaxDocuments", FieldRefusal.OUT_OF_RANGE,
						"A copy must be allowed at least 1 document."),
				new FieldRefusal.Field("zipMaxDocuments", FieldRefusal.OUT_OF_RANGE,
						"A ZIP must be allowed at least 1 document."),
				new FieldRefusal.Field("zipMaxBytes", FieldRefusal.OUT_OF_RANGE,
						"A ZIP must be allowed at least 1 byte."),
				new FieldRefusal.Field("removedDays", FieldRefusal.OUT_OF_RANGE,
						"Removed items must be kept for between 1 and 365 days.")),
				refused.fields());

		assertEquals("100", config().getProperty("default.upload.maxsize"));
		assertNull(settings().get("copy.maxDocuments"));
		assertNull(settings().get("trash.removedDays"));
		assertEquals(List.of(), events());
	}

	/** Final review I1: a type LogicalDOC's settings file would give back as another is refused, nothing written */
	@Test
	public void testATypeTheSettingsFileCantKeepIsRefused() throws Exception {
		String stored = config().getProperty("default.upload.disallow");
		for (String type : List.of("\u0434\u043e\u043a", "${HOME}", "_b64_ZXhl")) {
			FieldRefusal refused = assertThrows(FieldRefusal.class,
					() -> service().save(page(10, List.of("exe", type), 0, 50, 1000, 2_000_000_000L, 30), admin));
			assertEquals(1, refused.fields().size());
			assertEquals("refusedTypes", refused.fields().get(0).name());
			assertEquals(FieldRefusal.INVALID, refused.fields().get(0).code());
			assertTrue(refused.fields().get(0).message(), refused.fields().get(0).message().startsWith("A file type "));
		}
		assertEquals(stored, config().getProperty("default.upload.disallow"));
		assertEquals(List.of(), events());
	}

	@Test
	public void testRefusedTypesNeedNoList() throws Exception {
		DocumentSettings now = service().read();
		service().save(new DocumentSettings(now.largestFileMb(), null, now.previewLargestMb(), now.copyMaxDocuments(),
				now.zipMaxDocuments(), now.zipMaxBytes(), now.removedDays()), admin);
		assertEquals(List.of(), service().read().refusedTypes());
	}

	/** Review Focus 4: what the Classic tab changes after a page's read is what the next read gives */
	@Test
	public void testAReadGivesWhatIsStoredNow() {
		assertEquals(30, service().read().removedDays());
		settings().set(HealdanSettings.TRASH_REMOVED_DAYS, "12");
		config().setProperty("default.upload.maxsize", "77");
		DocumentSettings read = service().read();
		assertEquals(12, read.removedDays());
		assertEquals(77, read.largestFileMb());
	}
}
