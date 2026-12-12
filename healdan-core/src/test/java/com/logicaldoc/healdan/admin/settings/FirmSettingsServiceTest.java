// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;

import javax.sql.DataSource;

import org.junit.Before;
import org.junit.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import com.logicaldoc.core.folder.Folder;
import com.logicaldoc.core.metadata.Template;
import com.logicaldoc.core.metadata.TemplateDAO;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.healdan.AbstractHealdanTestCase;
import com.logicaldoc.healdan.HealdanConstants;
import com.logicaldoc.healdan.HealdanRuleException;
import com.logicaldoc.healdan.admin.AdminEvents;
import com.logicaldoc.healdan.admin.FieldRefusal;
import com.logicaldoc.healdan.docnumber.DocNumberCounter;
import com.logicaldoc.healdan.matter.MatterNumbering;
import com.logicaldoc.healdan.matter.NumberingMode;
import com.logicaldoc.healdan.setting.HealdanSettings;
import com.logicaldoc.healdan.support.HealdanFixtures;
import com.logicaldoc.util.spring.Context;

/**
 * Settings > Firm (Admin app Stage 2 spec section 7.3): the Classic Interface's checks, through the classes that own
 * them, every field's refusal at once, and one record a save.
 */
public class FirmSettingsServiceTest extends AbstractHealdanTestCase {

	private final HealdanFixtures fx = new HealdanFixtures();

	private User admin;

	@Before
	public void prepare() throws Exception {
		admin = fx.admin();
	}

	private static FirmSettingsService service() {
		return Context.get(FirmSettingsService.class);
	}

	private static JdbcTemplate jdbc() {
		return new JdbcTemplate(Context.get(DataSource.class));
	}

	/** The settings pages' rows of the administration record; the fixtures' matters make rows of their own */
	private static List<String> events() {
		return jdbc().query(
				"select hd_area, hd_action, hd_targetkind, hd_targetid, hd_targetname, hd_detail from hd_admin_event"
						+ " where hd_area = 'SETTINGS' order by hd_id",
				(rs, n) -> "%s %s %s %s %s %s".formatted(rs.getString(1), rs.getString(2), rs.getString(3),
						rs.getString(4), rs.getString(5), rs.getString(6)));
	}

	private static String profileMatterLabel() throws Exception {
		Template template = TemplateDAO.get().findById(HealdanSettings.get().profileTemplateId(), true);
		return template.getAttribute(HealdanConstants.ATTR_MATTER).getLabel();
	}

	private static FirmSettings defaults() {
		return service().read();
	}

	private static FirmSettings with(String label, String plural, String numbering, String docClass, int days) {
		return new FirmSettings(label, plural, numbering, docClass, 0, days);
	}

	private static void assertUnchanged() throws Exception {
		FirmSettings now = service().read();
		assertEquals("Matter", now.matterLabel());
		assertEquals("Matters", now.matterLabelPlural());
		assertEquals(NumberingMode.PER_CLIENT.name(), now.numbering());
		assertEquals("Docs", now.defaultClass());
		assertEquals(30, now.recentDays());
		assertEquals("Matter", profileMatterLabel());
		assertEquals(List.of(), events());
	}

	@Test
	public void testReadsTheSettings() {
		FirmSettings read = service().read();
		assertEquals(new FirmSettings("Matter", "Matters", NumberingMode.PER_CLIENT.name(), "Docs",
				DocNumberCounter.get().peekNext(), 30), read);
		assertTrue(service().classOptions().contains("Docs"));
		assertEquals(List.of(), service().numberingClashes());
	}

	@Test
	public void testSavesAndRecordsOnlyWhatChanged() throws Exception {
		service().save(with("  Project ", "Projects", NumberingMode.SYSTEM_WIDE.name(), "Docs", 14), admin);

		HealdanSettings stored = HealdanSettings.get();
		assertEquals("Project", stored.matterLabel());
		assertEquals("Projects", stored.matterLabelPlural());
		assertEquals(NumberingMode.SYSTEM_WIDE, stored.numberingMode());
		assertEquals(14, stored.recentMattersDays());
		// As the Classic Interface's save does
		assertEquals("Project", profileMatterLabel());
		assertEquals(List.of("SETTINGS settings.changed settings null Firm "
				+ "{\"matterLabel\":{\"before\":\"Matter\",\"after\":\"Project\"},"
				+ "\"matterLabelPlural\":{\"before\":\"Matters\",\"after\":\"Projects\"},"
				+ "\"numbering\":{\"before\":\"PER_CLIENT\",\"after\":\"SYSTEM_WIDE\"},"
				+ "\"recentDays\":{\"before\":\"30\",\"after\":\"14\"}}"), events());

		// The same again changes nothing, and records nothing
		service().save(service().read(), admin);
		assertEquals(1, events().size());
	}

	@Test
	public void testTheNextDocumentNumberIsntSavedWithThePage() throws Exception {
		long next = DocNumberCounter.get().peekNext();
		service().save(new FirmSettings("Matter", "Matters", NumberingMode.PER_CLIENT.name(), "Docs", next + 100,
				30), admin);
		assertEquals(next, DocNumberCounter.get().peekNext());
		assertEquals(List.of(), events());
	}

	@Test
	public void testEveryFieldsRefusalAtOnceWritesNothing() throws Exception {
		FieldRefusal refused = assertThrows(FieldRefusal.class,
				() -> service().save(with("  ", "x".repeat(51), "SOMETIMES", "Nonsense", 0), admin));

		assertEquals(List.of(
				new FieldRefusal.Field("matterLabel", FieldRefusal.REQUIRED, "The singular label cannot be empty."),
				new FieldRefusal.Field("matterLabelPlural", FieldRefusal.TOO_LONG,
						"The plural label cannot be longer than 50 characters."),
				new FieldRefusal.Field("numbering", FieldRefusal.INVALID, "Unknown numbering mode: SOMETIMES"),
				// Review Focus 1: a Default Class no list offers
				new FieldRefusal.Field("defaultClass", FieldRefusal.INVALID,
						"The default Class must be one of the Class options."),
				// A refused plural label isn't used: the stored one is
				new FieldRefusal.Field("recentDays", FieldRefusal.OUT_OF_RANGE,
						"The Recent Matters window must be between 1 and 3650 days.")),
				refused.fields());
		assertUnchanged();
	}

	@Test
	public void testEachRefusal() throws Exception {
		assertRefused("matterLabelPlural", FieldRefusal.INVALID,
				"The plural label cannot contain characters Healdan can't keep.",
				with("Matter", "Mat\u0000ters", "PER_CLIENT", "Docs", 30));
		// A lone surrogate isn't a character (PostgreSQL spec section 7.5)
		assertRefused("matterLabel", FieldRefusal.INVALID,
				"The singular label cannot contain characters Healdan can't keep.",
				with("Matter \uD83C", "Matters", "PER_CLIENT", "Docs", 30));
		assertRefused("numbering", FieldRefusal.REQUIRED, "Choose a numbering mode.",
				with("Matter", "Matters", " ", "Docs", 30));
		assertRefused("defaultClass", FieldRefusal.REQUIRED, "The default Class cannot be empty.",
				with("Matter", "Matters", "PER_CLIENT", null, 30));
		assertRefused("recentDays", FieldRefusal.OUT_OF_RANGE,
				"The Recent Matters window must be between 1 and 3650 days.",
				with("Matter", "Matters", "PER_CLIENT", "Docs", 3651));
	}

	@Test
	public void testAnEmojiIsKept() throws Exception {
		service().save(with("Matter", "Matters \ud83c\udf89", "PER_CLIENT", "Docs", 30), admin);
		assertEquals("Matters \ud83c\udf89", service().read().matterLabelPlural());
		assertEquals("Matters \ud83c\udf89", HealdanSettings.get().matterLabelPlural());
	}

	private static void assertRefused(String field, String code, String message, FirmSettings page)
			throws Exception {
		FieldRefusal refused = assertThrows(FieldRefusal.class, () -> service().save(page, fxAdmin()));
		assertEquals(List.of(new FieldRefusal.Field(field, code, message)), refused.fields());
		assertUnchanged();
	}

	private static User fxAdmin() throws Exception {
		return new HealdanFixtures().admin();
	}

	@Test
	public void testFirmWideIsRefusedWhileNumbersClash() throws Exception {
		Folder store = fx.store("Client Work");
		fx.matter(fx.client(998, "Healdan"), 1, "Demo", store);
		fx.matter(fx.client(999, "Personal"), 1, "Admin", store);
		assertEquals(List.of("1: 998.1, 999.1"), service().numberingClashes());

		FieldRefusal refused = assertThrows(FieldRefusal.class, () -> service()
				.save(with("Project", "Projects", NumberingMode.SYSTEM_WIDE.name(), "Docs", 30), admin));

		assertEquals(1, refused.fields().size());
		assertEquals("numbering", refused.fields().get(0).name());
		assertTrue(refused.getMessage(), refused.getMessage().contains("1: 998.1, 999.1"));
		assertUnchanged();
	}

	/**
	 * Final review I12: a clash that came after the page's check, which the save's step finds, is found before the
	 * profile's matter attribute takes the new label, so the template is never changed for a save that's refused
	 */
	@Test
	public void testAClashFoundInTheSaveIsFoundBeforeTheLabelChanges() throws Exception {
		List<String> labelAtSetMode = new ArrayList<>();
		MatterNumbering clashing = new MatterNumbering(HealdanSettings.get(), Context.get(DataSource.class)) {
			@Override
			public void checkMode(NumberingMode mode) {
				// The page's check passes
			}

			@Override
			public void setMode(NumberingMode mode) throws HealdanRuleException {
				try {
					labelAtSetMode.add(profileMatterLabel());
				} catch (Exception e) {
					throw new IllegalStateException(e);
				}
				throw new HealdanRuleException("Matter numbers clash now.");
			}
		};
		FirmSettingsService service = new FirmSettingsService(HealdanSettings.get(), clashing, DocNumberCounter.get(),
				Context.get(SettingsSave.class), Context.get(AdminEvents.class));

		FieldRefusal refused = assertThrows(FieldRefusal.class, () -> service
				.save(with("Project", "Projects", NumberingMode.SYSTEM_WIDE.name(), "Docs", 30), admin));

		assertEquals(List.of(new FieldRefusal.Field("numbering", FieldRefusal.INVALID, "Matter numbers clash now.")),
				refused.fields());
		assertEquals(List.of("Matter"), labelAtSetMode);
		assertUnchanged();
	}

	@Test
	public void testRaisesTheNextDocumentNumberOnly() throws Exception {
		long next = DocNumberCounter.get().peekNext();

		FieldRefusal same = assertThrows(FieldRefusal.class, () -> service().raiseNextDocumentNumber(next, admin));
		assertEquals(List.of(new FieldRefusal.Field("nextDocumentNumber", FieldRefusal.OUT_OF_RANGE,
				"The next doc # can only be raised. The next document gets #%d.".formatted(next))), same.fields());
		assertThrows(FieldRefusal.class, () -> service().raiseNextDocumentNumber(next - 1, admin));
		FieldRefusal high = assertThrows(FieldRefusal.class,
				() -> service().raiseNextDocumentNumber(1_000_000_000_000L, admin));
		assertEquals("The next doc # can't be higher than 999999999999.", high.getMessage());
		assertEquals(next, DocNumberCounter.get().peekNext());
		assertEquals(List.of(), events());

		assertEquals(next + 10, service().raiseNextDocumentNumber(next + 10, admin));
		assertEquals(next + 10, DocNumberCounter.get().peekNext());
		assertEquals(next + 10, service().read().nextDocumentNumber());
		assertEquals(List.of("SETTINGS settings.next-document-number-raised settings null Firm "
				+ "{\"nextDocumentNumber\":{\"before\":\"%d\",\"after\":\"%d\"}}".formatted(next, next + 10)),
				events());

		assertEquals(999_999_999_999L, service().raiseNextDocumentNumber(999_999_999_999L, admin));
	}

	/** Review Focus 4: what the Classic tab changes after a page's read is what the next read gives */
	@Test
	public void testAReadGivesWhatIsStoredNow() {
		assertEquals(30, service().read().recentDays());
		HealdanSettings.get().set(HealdanSettings.RECENT_MATTERS_DAYS, "45");
		assertEquals(45, service().read().recentDays());
	}
}
