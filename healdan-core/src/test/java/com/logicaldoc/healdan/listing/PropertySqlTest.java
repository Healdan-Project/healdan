// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.listing;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.Before;
import org.junit.Test;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import com.logicaldoc.core.folder.Folder;
import com.logicaldoc.core.metadata.Attribute;
import com.logicaldoc.healdan.HealdanConstants;
import com.logicaldoc.healdan.admin.properties.CustomProperties;
import com.logicaldoc.healdan.profile.PropertyColumn;
import com.logicaldoc.healdan.profile.PropertyKind;
import com.logicaldoc.healdan.profile.PropertyScope;
import com.logicaldoc.healdan.rules.AbstractRulesTestCase;
import com.logicaldoc.healdan.setting.HealdanSettings;

/**
 * {@link PropertySql} in a query that isn't {@link FolderListing}'s, as a search folder's is (the search folder
 * property rules design, sections 4.2 and 8). The values are written with JDBC, as they're stored.
 */
public class PropertySqlTest extends AbstractRulesTestCase {

	private Folder invoices;

	/** The folder's documents, of the Class Invoice */
	private long d1;

	private long d2;

	private long d3;

	private long d4;

	@Before
	public void createInvoices() throws Exception {
		invoices = fx.folder(documents, "Invoices");
		d1 = invoice("a.txt");
		d2 = invoice("b.txt");
		d3 = invoice("c.txt");
		d4 = invoice("d.txt");
	}

	@Test
	public void testEachKindsCondition() throws Exception {
		PropertyColumn colour = property("Colour", PropertyKind.LIST, List.of("Red", "Blue"));
		value(d1, colour, "ld_stringvalue", "Red");
		value(d2, colour, "ld_stringvalue", "Blue");
		assertKept(List.of(d1), PropertyFilter.values(colour, Set.of("Red"), false));
		assertKept(List.of(d1, d3, d4), PropertyFilter.values(colour, Set.of("Red"), true));

		PropertyColumn approver = property("Approver", PropertyKind.PERSON, null);
		value(d2, approver, "ld_stringvalue", "ann");
		value(d3, approver, "ld_stringvalue", "ben");
		assertKept(List.of(d2), PropertyFilter.values(approver, Set.of("ann"), false));
		assertKept(List.of(d1, d4), PropertyFilter.values(approver, Set.of(), true));

		PropertyColumn paid = property("Paid", PropertyKind.YES_NO, null);
		value(d1, paid, "ld_intvalue", 1L);
		value(d2, paid, "ld_intvalue", 0L);
		assertKept(List.of(d1), PropertyFilter.values(paid, Set.of(PropertyFilter.YES), false));
		assertKept(List.of(d2, d3, d4), PropertyFilter.values(paid, Set.of(PropertyFilter.NO), true));

		PropertyColumn reference = property("Reference", PropertyKind.TEXT, null);
		value(d1, reference, "ld_stringvalue", "50% OFF");
		value(d2, reference, "ld_stringvalue", "50 off");
		assertKept(List.of(d1), PropertyFilter.text(reference, "0% off"));

		PropertyColumn amount = property("Amount", PropertyKind.NUMBER, null);
		value(d1, amount, "ld_doublevalue", 4.5);
		value(d2, amount, "ld_doublevalue", 5d);
		value(d3, amount, "ld_doublevalue", 6d);
		assertKept(List.of(d2), PropertyFilter.numbers(amount, new BigDecimal("4.6"), new BigDecimal("5")));

		PropertyColumn due = property("Due", PropertyKind.DATE, null);
		date(d1, due, "2026-02-28T23:59:59.999Z");
		date(d2, due, "2026-03-01T00:00:00Z");
		date(d3, due, "2026-03-01T23:59:59.999Z");
		date(d4, due, "2026-03-02T00:00:00Z");
		LocalDate day = LocalDate.of(2026, 3, 1);
		assertKept(List.of(d2, d3), PropertyFilter.days(due, day, day));

		// Several, each with parameters of its own
		assertKept(List.of(d1), PropertyFilter.values(colour, Set.of("Red", "Blue"), false),
				PropertyFilter.values(paid, Set.of(PropertyFilter.YES), false), PropertyFilter.text(reference, "off"),
				PropertyFilter.numbers(amount, null, new BigDecimal("5")), PropertyFilter.days(due, null, day));
	}

	@Test
	public void testNoneOnAText() throws Exception {
		PropertyColumn reference = property("Reference", PropertyKind.TEXT, null);
		value(d1, reference, "ld_stringvalue", "Northgate");
		value(d2, reference, "ld_stringvalue", null);
		value(d3, reference, "ld_stringvalue", " \t\u2003");
		assertKept(List.of(d2, d3, d4), PropertyFilter.noText(reference));
	}

	@Test
	public void testNoneOnANumber() throws Exception {
		PropertyColumn amount = property("Amount", PropertyKind.NUMBER, null);
		value(d1, amount, "ld_doublevalue", 0d);
		value(d2, amount, "ld_doublevalue", null);
		// The value is where the property's kind keeps it, whatever else the row holds
		value(d3, amount, "ld_intvalue", 5L);
		assertKept(List.of(d2, d3, d4), PropertyFilter.noNumber(amount));

		// Only LogicalDOC's own editor made one
		PropertyColumn copies = new PropertyColumn(amount.id(), amount.name(), amount.label(), Attribute.Type.INTEGER,
				false);
		assertKept(List.of(d1, d2, d4), PropertyFilter.noNumber(copies));
	}

	@Test
	public void testNoneOnADate() throws Exception {
		PropertyColumn due = property("Due", PropertyKind.DATE, null);
		date(d1, due, "2026-03-01T00:00:00Z");
		value(d2, due, "ld_datevalue", null);
		// Stored as another type, as LogicalDOC can leave it
		date(d3, due, "2026-03-02T00:00:00Z");
		jdbc.update("update ld_document_ext set ld_type = ? where ld_docid = ? and ld_name = ?",
				Attribute.Type.BOOLEAN.ordinal(), d3, due.name());
		assertKept(List.of(d2, d4), PropertyFilter.noDay(due));
	}

	@Test
	public void testAHiddenValueMeetsNoConditionAndCountsAsNone() throws Exception {
		PropertyColumn reference = property("Reference", PropertyKind.TEXT, null);
		PropertyColumn amount = property("Amount", PropertyKind.NUMBER, null);
		PropertyColumn due = property("Due", PropertyKind.DATE, null);
		PropertyScope.get().set(reference.name(), List.of("Invoice"));
		PropertyScope.get().set(amount.name(), List.of("Letter"));
		PropertyScope.get().set(due.name(), List.of());
		docClass(d2, "Letter");
		docClass(d3, " \t");
		HealdanSettings.get().set(HealdanSettings.CLASS_DEFAULT, "Invoice");
		for (long id : List.of(d1, d2, d3)) {
			value(id, reference, "ld_stringvalue", "Northgate");
			value(id, amount, "ld_doublevalue", 5d);
			date(id, due, "2026-03-01T00:00:00Z");
		}

		PropertyFilter text = PropertyFilter.text(reference, "north");
		PropertyFilter number = PropertyFilter.numbers(amount, BigDecimal.ONE, null);
		// A document with no Class is of the Default Class
		assertKept(List.of(d1, d3), text);
		assertKept(List.of(d2, d4), PropertyFilter.noText(reference));
		assertKept(List.of(d2), number);
		assertKept(List.of(d1, d3, d4), PropertyFilter.noNumber(amount));
		// No Class hides it everywhere
		assertKept(List.of(), PropertyFilter.days(due, LocalDate.of(2026, 1, 1), null));
		assertKept(List.of(d1, d2, d3, d4), PropertyFilter.noDay(due));

		// Each keeps its own Classes
		assertKept(List.of(), text, number);
		assertKept(List.of(d1, d3), text, PropertyFilter.noNumber(amount));
		assertKept(List.of(d2), PropertyFilter.noText(reference), number);
	}

	/** Emails by the file's type (the built-in property conditions design, sections 4 and 5) */
	@Test
	public void testAnEmailPropertysConditionTakesEmailsOnly() throws Exception {
		PropertyColumn subject = builtIn(HealdanConstants.ATTR_EMAILSUBJECT, Attribute.Type.STRING);
		type(d1, "eml");
		type(d2, "MSG");
		type(d3, "pdf");
		value(d1, subject, "ld_stringvalue", "Matter Intake: 100% new_client");
		value(d2, subject, "ld_stringvalue", " \t");
		value(d3, subject, "ld_stringvalue", "Matter Intake: old");
		assertKept(List.of(d1), PropertyFilter.text(subject, "matter intake:"));
		// A blank subject is none, and a document that isn't an email is never listed
		assertKept(List.of(d2), PropertyFilter.noText(subject));
		assertKept(List.of(d1), PropertyFilter.text(subject, "100% new_"));
		assertKept(List.of(), PropertyFilter.text(subject, "100_ new%"));
		// By its type, whatever its name
		jdbc.update("update ld_document set ld_filename = 'Intake' where ld_id = ?", d1);
		assertKept(List.of(d1), PropertyFilter.text(subject, "matter intake:"));
	}

	@Test
	public void testTheDaysOfSentAreTheZonesOwn() throws Exception {
		PropertyColumn sent = builtIn(HealdanConstants.ATTR_EMAILSENT, Attribute.Type.DATE);
		for (long id : List.of(d1, d2, d3, d4))
			type(id, "eml");
		// The clocks go forward in New York on March 8, 2026, so the day has 23 hours
		date(d1, sent, "2026-03-08T04:59:59Z");
		date(d2, sent, "2026-03-08T05:00:00Z");
		date(d3, sent, "2026-03-09T03:59:59Z");
		date(d4, sent, "2026-03-09T04:00:00Z");
		LocalDate day = LocalDate.of(2026, 3, 8);
		assertEquals(List.of(d2, d3), keptIn(ZoneId.of("America/New_York"), PropertyFilter.days(sent, day, day)));
		assertEquals(List.of(d1, d2), keptIn(ZoneOffset.UTC, PropertyFilter.days(sent, day, day)));
		// Tokyo's March 9 starts at 15:00 UTC on the 8th
		assertEquals(List.of(d3, d4), keptIn(ZoneId.of("Asia/Tokyo"), PropertyFilter.days(sent, day.plusDays(1), null)));
	}

	@Test
	public void testACustomDatesDaysStayUtcs() throws Exception {
		PropertyColumn due = property("Due", PropertyKind.DATE, null);
		date(d1, due, "2026-02-28T23:59:59.999Z");
		date(d2, due, "2026-03-01T00:00:00Z");
		date(d3, due, "2026-03-01T23:59:59.999Z");
		date(d4, due, "2026-03-02T00:00:00Z");
		LocalDate day = LocalDate.of(2026, 3, 1);
		assertEquals(List.of(d2, d3), keptIn(ZoneId.of("America/New_York"), PropertyFilter.days(due, day, day)));
	}

	@Test
	public void testAnAuthorsCondition() throws Exception {
		PropertyColumn author = builtIn(HealdanConstants.ATTR_AUTHOR, Attribute.Type.USER);
		type(d2, "eml");
		value(d1, author, "ld_stringvalue", "ann");
		value(d2, author, "ld_stringvalue", "ann");
		value(d3, author, "ld_stringvalue", "ben");
		value(d4, author, "ld_stringvalue", null);
		assertKept(List.of(d1, d2), PropertyFilter.values(author, Set.of("ann"), false));
		assertKept(List.of(d3, d4), PropertyFilter.values(author, Set.of("ben"), true));
	}

	@Test
	public void testAnEmailsParametersAreNamedAfterTheJoin() throws Exception {
		MapSqlParameterSource params = new MapSqlParameterSource();
		PropertySql.condition(PropertyFilter.text(builtIn(HealdanConstants.ATTR_EMAILCC, Attribute.Type.STRING), "a"),
				"d", "p0", params);
		assertEquals(Set.of("p0name", "p0text", "p0emails"), params.getValues().keySet());
	}

	@Test
	public void testEveryParameterIsNamedAfterTheJoin() throws Exception {
		PropertyColumn reference = property("Reference", PropertyKind.TEXT, null);
		PropertyScope.get().set(reference.name(), List.of("Invoice"));
		MapSqlParameterSource params = new MapSqlParameterSource();
		PropertySql.condition(PropertyFilter.text(reference, "a"), "d", "p0", params);
		assertFalse(params.getValues().isEmpty());
		for (String name : params.getValues().keySet())
			assertTrue(name, name.startsWith("p0"));
	}

	@Test
	public void testNoneIsRefusedForAnotherKind() {
		PropertyColumn text = column(Attribute.Type.STRING, false);
		PropertyColumn list = column(Attribute.Type.STRING, true);
		PropertyColumn person = column(Attribute.Type.USER, false);
		PropertyColumn yesNo = column(Attribute.Type.BOOLEAN, false);
		PropertyColumn number = column(Attribute.Type.DOUBLE, false);
		PropertyColumn date = column(Attribute.Type.DATE, false);
		for (PropertyColumn property : List.of(list, person, yesNo, number, date))
			refused(() -> PropertyFilter.noText(property));
		for (PropertyColumn property : List.of(text, list, person, yesNo, date))
			refused(() -> PropertyFilter.noNumber(property));
		for (PropertyColumn property : List.of(text, list, person, yesNo, number))
			refused(() -> PropertyFilter.noDay(property));
		// Ticks are still a List's, a Person's and a Yes or No's
		for (PropertyColumn property : List.of(text, number, date))
			refused(() -> PropertyFilter.values(property, Set.of(), true));
		// None alone, never with a text or a range
		refused(() -> new PropertyFilter(text, null, true, "a", null, null, null, null));
		refused(() -> new PropertyFilter(number, null, true, null, BigDecimal.ONE, null, null, null));
		refused(() -> new PropertyFilter(date, null, true, null, null, null, LocalDate.of(2026, 3, 1), null));
	}

	private static void refused(Runnable action) {
		try {
			action.run();
		} catch (IllegalArgumentException expected) {
			return;
		}
		fail("Not refused");
	}

	/** Asks a query of its own, both ways a caller can */
	private void assertKept(List<Long> expected, PropertyFilter... filters) {
		assertEquals(expected, kept(null, filters));
		assertEquals(expected, kept(PropertyScope.get().all(), filters));
	}

	/**
	 * @param limited the limited properties' Classes, read once for every condition; null for each to read them
	 */
	private List<Long> kept(Map<String, List<String>> limited, PropertyFilter... filters) {
		return kept(limited, null, filters);
	}

	private List<Long> keptIn(ZoneId zone, PropertyFilter... filters) {
		return kept(PropertyScope.get().all(), zone, filters);
	}

	/** @param zone the zone an email's days are counted in; null for the server's */
	private List<Long> kept(Map<String, List<String>> limited, ZoneId zone, PropertyFilter... filters) {
		MapSqlParameterSource params = new MapSqlParameterSource("folder", invoices.getId());
		StringBuilder joins = new StringBuilder();
		StringBuilder where = new StringBuilder();
		for (int i = 0; i < filters.length; i++) {
			PropertySql.Condition condition = limited == null
					? PropertySql.condition(filters[i], "doc", "p" + i, params)
					: zone == null ? PropertySql.condition(filters[i], "doc", "p" + i, params, limited)
							: PropertySql.condition(filters[i], "doc", "p" + i, params, limited, zone);
			joins.append(condition.join());
			where.append(" and ").append(condition.where());
		}
		return new NamedParameterJdbcTemplate(jdbc).queryForList("select doc.ld_id from ld_document doc" + joins
				+ " where doc.ld_folderid = :folder" + where + " order by doc.ld_id", params, Long.class);
	}

	private void type(long docId, String type) {
		assertEquals(1, jdbc.update("update ld_document set ld_type = ? where ld_id = ?", type, docId));
	}

	/** One of the profile's own properties */
	private static PropertyColumn builtIn(String name, Attribute.Type type) {
		return new PropertyColumn("p." + name, name, name, type, false);
	}

	private static PropertyColumn column(Attribute.Type type, boolean list) {
		return new PropertyColumn("p.any", "any", "Any", type, list);
	}

	private long invoice(String fileName) throws Exception {
		long id = fx.upload(invoices, fileName, CONTENT, admin).getId();
		docClass(id, "Invoice");
		return id;
	}

	/** Adds a property of every Class */
	private PropertyColumn property(String label, PropertyKind kind, List<String> choices) throws Exception {
		String name = CustomProperties.get().add(label, kind, choices, null, admin).name();
		return PropertyScope.get().columnsFor("Invoice").stream().filter(c -> c.name().equals(name)).findFirst()
				.orElseThrow();
	}

	private void docClass(long docId, String docClass) {
		row(docId, HealdanConstants.ATTR_DOCCLASS, Attribute.Type.STRING, "ld_stringvalue", docClass);
	}

	private void date(long docId, PropertyColumn property, String instant) {
		value(docId, property, "ld_datevalue", Timestamp.from(Instant.parse(instant)));
	}

	private void value(long docId, PropertyColumn property, String column, Object value) {
		row(docId, property.name(), property.type(), column, value);
	}

	/** Sets one column of a property's row, adding the row if the document has none */
	private void row(long docId, String name, Attribute.Type type, String column, Object value) {
		jdbc.update("""
				insert into ld_document_ext (ld_docid, ld_name, ld_mandatory, ld_type, ld_editor, ld_position,
				                             ld_hidden, ld_readonly, ld_multiple)
				values (?, ?, 0, ?, 0, 0, 0, 0, 0) on conflict (ld_docid, ld_name) do nothing
				""", docId, name, type.ordinal());
		jdbc.update("update ld_document_ext set %s = ? where ld_docid = ? and ld_name = ?".formatted(column), value,
				docId, name);
	}
}
