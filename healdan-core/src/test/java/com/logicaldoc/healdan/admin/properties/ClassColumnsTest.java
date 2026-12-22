// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.properties;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import javax.sql.DataSource;

import org.apache.logging.log4j.Level;
import org.junit.Before;
import org.junit.Test;
import org.springframework.transaction.PlatformTransactionManager;

import com.logicaldoc.healdan.admin.AdminEvents;
import com.logicaldoc.healdan.admin.FieldRefusal;
import com.logicaldoc.healdan.admin.settings.SettingsSave;
import com.logicaldoc.healdan.listing.CountingDataSource;
import com.logicaldoc.healdan.profile.ProfileSchema;
import com.logicaldoc.healdan.profile.PropertyKind;
import com.logicaldoc.healdan.profile.PropertyScope;
import com.logicaldoc.healdan.rules.AbstractRulesTestCase;
import com.logicaldoc.healdan.support.LogCapture;
import com.logicaldoc.util.spring.Context;

/**
 * A Class's column layout (the columns-by-Class design, section 5): kept by the Class's word, with the title first
 * and only ids the app knows, whatever a stored row holds.
 */
public class ClassColumnsTest extends AbstractRulesTestCase {

	private ClassColumns columns;

	@Before
	public void createColumns() throws Exception {
		columns = Context.get(ClassColumns.class);
		ClassOptions.get().addClass("Email", admin);
		ClassOptions.get().addClass("Letters", admin);
	}

	@Test
	public void testSetThenRead() throws Exception {
		columns.set("Email", List.of("title", "from", "to", "sent"), admin);

		assertEquals(Optional.of(List.of("title", "from", "to", "sent")), columns.of("Email"));
		assertEquals(Map.of("Email", List.of("title", "from", "to", "sent")), columns.all());
		assertEquals(Optional.empty(), columns.of("Letters"));
		assertEquals(Optional.empty(), columns.of(null));
	}

	@Test
	public void testTitleIsPutFirst() throws Exception {
		columns.set("Email", List.of("from", "title"), admin);
		assertEquals(Optional.of(List.of("title", "from")), columns.of("Email"));

		columns.set("Email", List.of("from"), admin);
		assertEquals(Optional.of(List.of("title", "from")), columns.of("Email"));
	}

	@Test
	public void testRefusals() {
		assertColumns(FieldRefusal.REQUIRED, null);
		assertColumns(FieldRefusal.REQUIRED, List.of());
		assertColumns(FieldRefusal.INVALID, List.of("title", "nope"));
		assertColumns(FieldRefusal.INVALID, List.of("title", "from", "from"));
		assertColumns(FieldRefusal.INVALID, Arrays.asList("title", null));

		// What is named is checked before what is given
		assertThrows(NotFound.class, () -> columns.set("No such Class", List.of("nope"), admin));
		assertThrows(NotFound.class, () -> columns.set("No such Class", null, admin));
		assertThrows(NotFound.class, () -> columns.clear("No such Class", admin));
		assertEquals(List.of(), events());
	}

	@Test
	public void testTheClassIsFoundByItsExactWord() throws Exception {
		assertThrows(NotFound.class, () -> columns.set(" Email ", List.of("title", "from"), admin));
		assertThrows(NotFound.class, () -> columns.set("email", List.of("title", "from"), admin));

		columns.set("Email", List.of("title", "from"), admin);

		assertEquals(List.of("Email"), jdbc.queryForList("select hd_docclass from hd_class_columns", String.class));
	}

	@Test
	public void testClear() throws Exception {
		columns.set("Email", List.of("title", "from"), admin);
		columns.set("Letters", List.of("title", "sent"), admin);
		assertEquals(2, events().size());

		columns.clear("Email", admin);

		assertEquals(Optional.empty(), columns.of("Email"));
		assertEquals(Map.of("Letters", List.of("title", "sent")), columns.all());
		assertEquals(3, events().size());

		columns.clear("Email", admin);
		assertEquals(3, events().size());
	}

	@Test
	public void testEvents() throws Exception {
		columns.set("Email", List.of("title", "from"), admin);
		columns.set("Email", List.of("from", "to"), admin);
		columns.set("Email", List.of("title", "from", "to"), admin);
		columns.clear("Email", admin);

		assertEquals(List.of(
				"class.columns-set class Email {\"columns\":{\"before\":null,\"after\":\"title, from\"}}",
				"class.columns-set class Email {\"columns\":{\"before\":\"title, from\",\"after\":\"title, from, to\"}}",
				"class.columns-cleared class Email {\"columns\":{\"before\":\"title, from, to\",\"after\":null}}"),
				events());
	}

	@Test
	public void testABadRowIsNoLayout() throws Exception {
		columns.set("Email", List.of("title", "from"), admin);

		for (String bad : List.of("not json", "{\"a\":1}", "[\"gone\"]", "[]", "[1, null]")) {
			store(bad);
			assertEquals(bad, Optional.empty(), columns.of("Email"));
			assertEquals(bad, Map.of(), columns.all());
		}

		store("[\"title\",\"gone\",\"from\"]");
		assertEquals(Optional.of(List.of("title", "from")), columns.of("Email"));
		assertEquals(Map.of("Email", List.of("title", "from")), columns.all());

		// A row with no title, or a repeated id, still reads as a layout
		store("[\"from\",\"from\",\"to\"]");
		assertEquals(Optional.of(List.of("title", "from", "to")), columns.of("Email"));
	}

	/** A bad row is read at every folder open, so it's warned of once for what it holds, not at each read */
	@Test
	public void testABadRowIsWarnedOfOnce() throws Exception {
		columns.set("Email", List.of("title", "from"), admin);
		store("[\"gone\"]");

		try (LogCapture log = LogCapture.of(ClassColumns.class, Level.WARN)) {
			columns.of("Email");
			columns.all();
			columns.of("Email");
			assertEquals(1, log.lines().size());
			assertTrue(log.lines().get(0), log.lines().get(0).startsWith("WARN ") && log.lines().get(0).contains("Email"));

			// Something else in the row is warned of again, once
			store("not json");
			columns.of("Email");
			columns.all();
			assertEquals(2, log.lines().size());
		}
	}

	@Test
	public void testARenameAndARemovalFollow() throws Exception {
		columns.set("Email", List.of("title", "from"), admin);

		columns.renamed("Email", "Mail");
		assertEquals(Optional.empty(), columns.of("Email"));
		assertEquals(Optional.of(List.of("title", "from")), columns.of("Mail"));

		columns.removed("Mail");
		assertEquals(Map.of(), columns.all());
	}

	@Test
	public void testAPropertyColumnIsTaken() throws Exception {
		String fee = fee(List.of("Email"));

		columns.set("Email", List.of("p." + fee, "from"), admin);

		assertEquals(Optional.of(List.of("title", "p." + fee, "from")), columns.of("Email"));
		assertEquals(Map.of("Email", List.of("title", "p." + fee, "from")), columns.all());
	}

	@Test
	public void testAPropertyOfAnotherClassIsRefused() throws Exception {
		String fee = fee(List.of("Letters"));

		assertColumns(FieldRefusal.INVALID, List.of("title", "p." + fee));
		assertEquals(Optional.empty(), columns.of("Email"));
	}

	@Test
	public void testAnUnknownPropertyIsRefused() {
		assertColumns(FieldRefusal.INVALID, List.of("title", "p.nothing"));
		assertColumns(FieldRefusal.INVALID, List.of("title", "p."));
	}

	@Test
	public void testAnUntickedPropertyIsDroppedOnRead() throws Exception {
		String fee = fee(null);
		columns.set("Email", List.of("title", "p." + fee, "from"), admin);

		PropertyScope.get().set(fee, List.of("Letters"));

		assertEquals(Optional.of(List.of("title", "from")), columns.of("Email"));
		assertEquals(Map.of("Email", List.of("title", "from")), columns.all());
		assertEquals("[\"title\",\"p." + fee + "\",\"from\"]", stored());
	}

	@Test
	public void testItReturnsWhenTickedAgain() throws Exception {
		String fee = fee(null);
		columns.set("Email", List.of("title", "p." + fee, "from"), admin);
		PropertyScope.get().set(fee, List.of("Letters"));

		PropertyScope.get().set(fee, List.of("Letters", "Email"));

		assertEquals(Optional.of(List.of("title", "p." + fee, "from")), columns.of("Email"));
	}

	/** A save stores what was drawn, though that's what was shown already; nothing shown changes, so no record */
	@Test
	public void testASaveStoresWhatWasDrawn() throws Exception {
		String fee = fee(null);
		columns.set("Email", List.of("title", "p." + fee, "from"), admin);
		PropertyScope.get().set(fee, List.of("Letters"));

		columns.set("Email", List.of("title", "from"), admin);

		assertEquals("[\"title\",\"from\"]", stored());
		assertEquals(1, events().size());
	}

	@Test
	public void testARemovedPropertyIsDroppedOnRead() throws Exception {
		String fee = fee(null);
		columns.set("Email", List.of("title", "p." + fee), admin);

		CustomProperties.get().remove(fee, admin);

		assertEquals(Optional.of(List.of("title")), columns.of("Email"));
		assertEquals("[\"title\",\"p." + fee + "\"]", stored());
	}

	/**
	 * A folder's open reads a layout: the properties' Classes are read once, for any number of layouts, and only after
	 * the layouts' own query has given its connection back, so a read never holds two of the pool's
	 */
	@Test
	public void testAReadHoldsOneConnectionAndReadsTheClassesOnce() throws Exception {
		String fee = fee(null);
		columns.set("Email", List.of("title", "p." + fee), admin);
		columns.set("Letters", List.of("title", "p." + fee, "sent"), admin);
		CountingDataSource counting = new CountingDataSource(Context.get(DataSource.class));
		ClassColumns counted = new ClassColumns(Context.get(SettingsSave.class), Context.get(AdminEvents.class),
				new PropertyScope(ProfileSchema.get(), counting.dataSource()),
				Context.get(PlatformTransactionManager.class), counting.dataSource());

		assertEquals(Map.of("Email", List.of("title", "p." + fee), "Letters", List.of("title", "p." + fee, "sent")),
				counted.all());
		assertEquals(1, scopeReads(counting));
		assertEquals(1, counting.mostOpen());

		counting.reset();
		assertEquals(Optional.of(List.of("title", "p." + fee)), counted.of("Email"));
		assertEquals(1, scopeReads(counting));
		assertEquals(1, counting.mostOpen());

		// Layouts with no property's column don't ask
		columns.set("Email", List.of("title", "from"), admin);
		columns.set("Letters", List.of("title", "sent"), admin);
		counting.reset();
		assertEquals(2, counted.all().size());
		assertEquals(0, scopeReads(counting));
	}

	private static long scopeReads(CountingDataSource counting) {
		return counting.queries().stream().filter(query -> query.sql.contains("hd_property_classes")).count();
	}

	@Test
	public void testTheIdsAreTheSeventeen() {
		assertEquals(List.of("title", "docNumber", "version", "author", "edited", "matter", "client", "location",
				"filed", "size", "type", "class", "subclass", "typist", "from", "to", "sent"), ClassColumns.IDS);
	}

	private String fee(List<String> classes) throws Exception {
		return CustomProperties.get().add("Fee", PropertyKind.NUMBER, null, classes, admin).name();
	}

	private String stored() {
		return jdbc.queryForObject("select hd_columns from hd_class_columns where hd_docclass = 'Email'",
				String.class);
	}

	private void store(String json) {
		jdbc.update("update hd_class_columns set hd_columns = ? where hd_docclass = 'Email'", json);
	}

	private void assertColumns(String code, List<String> given) {
		FieldRefusal refused = assertThrows(FieldRefusal.class, () -> columns.set("Email", given, admin));
		assertEquals(1, refused.fields().size());
		assertEquals("columns", refused.fields().get(0).name());
		assertEquals(code, refused.fields().get(0).code());
	}

	/** The columns' records, the Classes' own aside */
	private List<String> events() {
		return jdbc.query("""
				select hd_action, hd_targetkind, hd_targetname, hd_detail from hd_admin_event
				 where hd_area = 'SETTINGS' and hd_action like 'class.columns-%' order by hd_id
				""", (rs, n) -> "%s %s %s %s".formatted(rs.getString(1), rs.getString(2), rs.getString(3),
				rs.getString(4)));
	}
}
