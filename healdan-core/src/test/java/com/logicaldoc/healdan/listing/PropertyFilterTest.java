// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.listing;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;

import org.junit.Before;
import org.junit.Test;

import com.logicaldoc.core.folder.Folder;
import com.logicaldoc.core.metadata.Attribute;
import com.logicaldoc.healdan.HealdanConstants;
import com.logicaldoc.healdan.admin.properties.CustomProperties;
import com.logicaldoc.healdan.listing.ListingQuery.Sort;
import com.logicaldoc.healdan.profile.PropertyColumn;
import com.logicaldoc.healdan.profile.PropertyKind;
import com.logicaldoc.healdan.profile.PropertyScope;
import com.logicaldoc.healdan.rules.AbstractRulesTestCase;

/**
 * {@link PropertyFilter}: a folder's documents filtered by their custom properties (the property filters design,
 * sections 4 and 7). The values are written with JDBC, as they're stored.
 */
public class PropertyFilterTest extends AbstractRulesTestCase {

	private Folder invoices;

	/** The folder's documents, of the Class Invoice, in the order of their titles */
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
	public void testAListKeepsAnyTickedOption() throws Exception {
		PropertyColumn colour = property("Colour", PropertyKind.LIST, List.of("Red", "Blue", "Green"));
		string(d1, colour, "Red");
		string(d2, colour, "Blue");
		string(d3, colour, "Green");
		assertKept(List.of(d1), ticked(colour, "Red"));
		assertKept(List.of(d1, d3), ticked(colour, "Red", "Green"));
		// Exactly, and an option nobody has keeps nothing
		assertKept(List.of(), ticked(colour, "red"));
		assertKept(List.of(), ticked(colour, "Yellow"));
	}

	@Test
	public void testAPersonKeepsAnyTickedUsername() throws Exception {
		PropertyColumn approver = property("Approver", PropertyKind.PERSON, null);
		person(d1, approver, "ann", fx.user("ann").getId());
		person(d2, approver, "ben", fx.user("ben").getId());
		person(d3, approver, "cat", fx.user("cat").getId());
		assertKept(List.of(d2), ticked(approver, "ben"));
		assertKept(List.of(d1, d3), ticked(approver, "ann", "cat"));

		// One who is no longer a user is still found by the username kept
		jdbc.update("update ld_user set ld_deleted = 1 where ld_username = 'ann'");
		assertKept(List.of(d1), ticked(approver, "ann"));
	}

	@Test
	public void testAYesOrNoKeepsItsAnswer() throws Exception {
		PropertyColumn paid = property("Paid", PropertyKind.YES_NO, null);
		value(d1, paid, "ld_intvalue", 1L);
		value(d2, paid, "ld_intvalue", 0L);
		assertKept(List.of(d1), ticked(paid, PropertyFilter.YES));
		assertKept(List.of(d2), ticked(paid, PropertyFilter.NO));
		assertKept(List.of(d1, d2), ticked(paid, PropertyFilter.YES, PropertyFilter.NO));
	}

	@Test
	public void testNoneKeepsDocumentsWithNoValue() throws Exception {
		PropertyColumn colour = property("Colour", PropertyKind.LIST, List.of("Red"));
		string(d1, colour, "Red");
		string(d2, colour, null);
		string(d3, colour, " \t");
		assertKept(List.of(d2, d3, d4), PropertyFilter.values(colour, Set.of(), true));

		PropertyColumn paid = property("Paid", PropertyKind.YES_NO, null);
		value(d1, paid, "ld_intvalue", 1L);
		value(d2, paid, "ld_intvalue", 0L);
		value(d3, paid, "ld_intvalue", null);
		assertKept(List.of(d3, d4), PropertyFilter.values(paid, Set.of(), true));

		PropertyColumn approver = property("Approver", PropertyKind.PERSON, null);
		person(d1, approver, "ann", fx.user("ann").getId());
		person(d2, approver, null, null);
		assertKept(List.of(d2, d3, d4), PropertyFilter.values(approver, Set.of(), true));
	}

	@Test
	public void testNoneGoesWithTicks() throws Exception {
		PropertyColumn colour = property("Colour", PropertyKind.LIST, List.of("Red", "Blue"));
		string(d1, colour, "Red");
		string(d2, colour, "Blue");
		assertKept(List.of(d1, d3, d4), PropertyFilter.values(colour, Set.of("Red"), true));

		PropertyColumn paid = property("Paid", PropertyKind.YES_NO, null);
		value(d1, paid, "ld_intvalue", 1L);
		value(d2, paid, "ld_intvalue", 0L);
		assertKept(List.of(d2, d3, d4), PropertyFilter.values(paid, Set.of(PropertyFilter.NO), true));
	}

	@Test
	public void testTextIsContainedIgnoringCase() throws Exception {
		PropertyColumn reference = property("Reference", PropertyKind.TEXT, null);
		// A capital E with an acute accent
		String accented = "CAF" + (char) 0xC9;
		string(d1, reference, "Northgate Paper");
		string(d2, reference, "SOUTHGATE");
		string(d3, reference, accented);
		assertKept(List.of(d1, d2), PropertyFilter.text(reference, "GATE"));
		assertKept(List.of(d1), PropertyFilter.text(reference, "  gate paper "));
		assertKept(List.of(d3), PropertyFilter.text(reference, accented));
		assertKept(List.of(), PropertyFilter.text(reference, "westgate"));
	}

	@Test
	public void testTextTakesPatternCharactersAsThemselves() throws Exception {
		PropertyColumn reference = property("Reference", PropertyKind.TEXT, null);
		string(d1, reference, "50% off");
		string(d2, reference, "50 off");
		string(d3, reference, "a_b");
		string(d4, reference, "axb");
		assertKept(List.of(d1), PropertyFilter.text(reference, "50%"));
		assertKept(List.of(d3), PropertyFilter.text(reference, "a_b"));

		string(d1, reference, "in\\out");
		assertKept(List.of(d1), PropertyFilter.text(reference, "n\\o"));
		assertKept(List.of(d1), PropertyFilter.text(reference, "\\"));
	}

	@Test
	public void testANumberRange() throws Exception {
		PropertyColumn amount = property("Amount", PropertyKind.NUMBER, null);
		value(d1, amount, "ld_doublevalue", 0.1);
		value(d2, amount, "ld_doublevalue", 500d);
		value(d3, amount, "ld_doublevalue", 1250.5);
		assertKept(List.of(d2, d3), numbers(amount, "500", "1250.5"));
		assertKept(List.of(d1), numbers(amount, "0.1", "0.1"));
		assertKept(List.of(d2, d3), numbers(amount, "0.11", null));
		assertKept(List.of(d1, d2), numbers(amount, null, "1250.4"));
		// Past what a double holds
		assertKept(List.of(d1, d2, d3), numbers(amount, "-1e999", "1e999"));

		// Only LogicalDOC's own editor made one
		PropertyColumn copies = new PropertyColumn(amount.id(), amount.name(), amount.label(), Attribute.Type.INTEGER,
				false);
		value(d1, copies, "ld_intvalue", 2L);
		value(d2, copies, "ld_intvalue", 3L);
		value(d3, copies, "ld_intvalue", 4L);
		assertKept(List.of(d1, d2), numbers(copies, "2", "3"));
		assertKept(List.of(d2, d3), numbers(copies, "2.5", null));
		assertKept(List.of(d1), numbers(copies, null, "2.5"));
	}

	@Test
	public void testADayRange() throws Exception {
		PropertyColumn due = property("Due", PropertyKind.DATE, null);
		date(d1, due, "2026-02-28T23:59:59.999Z");
		date(d2, due, "2026-03-01T00:00:00Z");
		date(d3, due, "2026-03-31T23:59:59.999Z");
		date(d4, due, "2026-04-01T00:00:00Z");
		LocalDate first = LocalDate.of(2026, 3, 1);
		LocalDate last = LocalDate.of(2026, 3, 31);
		assertKept(List.of(d2, d3), PropertyFilter.days(due, first, last));
		assertKept(List.of(d2), PropertyFilter.days(due, first, first));
		assertKept(List.of(d2, d3, d4), PropertyFilter.days(due, first, null));
		assertKept(List.of(d1, d2, d3), PropertyFilter.days(due, null, last));
	}

	@Test
	public void testAHiddenValueNeverMatches() throws Exception {
		PropertyColumn colour = property("Colour", PropertyKind.LIST, List.of("Red"));
		PropertyScope.get().set(colour.name(), List.of("Invoice"));
		string(d1, colour, "Red");
		string(d2, colour, "Red");
		docClass(d2, "Letter");
		assertKept(List.of(d1), ticked(colour, "Red"));
		assertKept(List.of(d2, d3, d4), PropertyFilter.values(colour, Set.of(), true));

		// With the Class's own filter, which reads the same row
		ListingQuery query = query(ticked(colour, "Red")).withClasses(Set.of("Invoice", "Letter"));
		assertEquals(List.of(d1), page(query).docIds());

		// No Class hides it everywhere
		PropertyScope.get().set(colour.name(), List.of());
		assertKept(List.of(), ticked(colour, "Red"));
	}

	/** The three kinds that a text or a range filters, over the listing's one join of the Class */
	@Test
	public void testAHiddenTextNumberOrDateNeverMatches() throws Exception {
		PropertyColumn reference = property("Reference", PropertyKind.TEXT, null);
		PropertyColumn amount = property("Amount", PropertyKind.NUMBER, null);
		PropertyColumn due = property("Due", PropertyKind.DATE, null);
		for (PropertyColumn property : List.of(reference, amount, due))
			PropertyScope.get().set(property.name(), List.of("Invoice"));
		docClass(d2, "Letter");
		for (long id : List.of(d1, d2)) {
			string(id, reference, "Northgate");
			value(id, amount, "ld_doublevalue", 5d);
			date(id, due, "2026-03-01T00:00:00Z");
		}
		PropertyFilter text = PropertyFilter.text(reference, "north");
		PropertyFilter number = numbers(amount, "1", null);
		PropertyFilter days = PropertyFilter.days(due, LocalDate.of(2026, 3, 1), null);

		assertKept(List.of(d1), text);
		assertKept(List.of(d1), number);
		assertKept(List.of(d1), days);
		assertKept(List.of(d1), text, number, days);
		// With the Class's own filter, which reads the same row
		assertEquals(List.of(d1),
				page(query(text, number, days).withClasses(Set.of("Invoice", "Letter"))).docIds());
		// Shown again once it's the letter's too
		PropertyScope.get().set(amount.name(), List.of("Invoice", "Letter"));
		assertKept(List.of(d1, d2), number);
		assertKept(List.of(d1), number, text);
	}

	@Test
	public void testTwoLimitedPropertiesKeepTheirOwnClasses() throws Exception {
		PropertyColumn supplier = property("Supplier", PropertyKind.LIST, List.of("Red"));
		PropertyColumn sender = property("Sender", PropertyKind.LIST, List.of("Blue", "Green"));
		PropertyScope.get().set(supplier.name(), List.of("Invoice"));
		PropertyScope.get().set(sender.name(), List.of("Letter"));
		docClass(d3, "Letter");
		docClass(d4, "Letter");
		// Each holds both, one of them hidden
		for (long id : List.of(d1, d2, d3, d4)) {
			string(id, supplier, "Red");
			string(id, sender, id == d4 ? "Blue" : "Green");
		}
		string(d2, supplier, null);

		PropertyFilter noSender = PropertyFilter.values(sender, Set.of(), true);
		PropertyFilter noSupplier = PropertyFilter.values(supplier, Set.of(), true);
		assertKept(List.of(d1), ticked(supplier, "Red"), noSender);
		assertKept(List.of(d1), noSender, ticked(supplier, "Red"));
		assertKept(List.of(d3), noSupplier, ticked(sender, "Green"));

		// The letters have a sender to sort by, and the invoice, whose sender is hidden, comes last
		PropertyFilter any = PropertyFilter.values(supplier, Set.of("Red"), true);
		assertEquals(List.of(d4, d3, d1, d2), page(query(any).sortedBy(sender, false)).docIds());
		assertEquals(List.of(d4, d3, d2), page(query(noSupplier).sortedBy(sender, false)).docIds());
		// Filtered and sorted by the same one
		assertEquals(List.of(d4, d3),
				page(query(ticked(sender, "Blue", "Green")).sortedBy(sender, false)).docIds());
	}

	/** LogicalDOC makes a value it clears a yes or no, and a folder's value passed down later leaves it so */
	@Test
	public void testAValueIsReadByItsPropertysType() throws Exception {
		PropertyColumn amount = property("Amount", PropertyKind.NUMBER, null);
		PropertyColumn colour = property("Colour", PropertyKind.LIST, List.of("Red"));
		value(d1, amount, "ld_doublevalue", 1250.5);
		string(d1, colour, "Red");
		jdbc.update("update ld_document_ext set ld_type = ? where ld_docid = ? and ld_name in (?, ?)",
				Attribute.Type.BOOLEAN.ordinal(), d1, amount.name(), colour.name());
		assertKept(List.of(d1), numbers(amount, "1000", null));
		assertKept(List.of(d1), ticked(colour, "Red"));
		assertKept(List.of(d2, d3, d4), PropertyFilter.values(colour, Set.of(), true));
	}

	@Test
	public void testFiltersAllHaveToHold() throws Exception {
		PropertyColumn colour = property("Colour", PropertyKind.LIST, List.of("Red"));
		PropertyColumn amount = property("Amount", PropertyKind.NUMBER, null);
		for (long id : List.of(d1, d2, d3))
			string(id, colour, "Red");
		value(d2, amount, "ld_doublevalue", 5d);
		value(d3, amount, "ld_doublevalue", 6d);
		value(d4, amount, "ld_doublevalue", 7d);
		assertKept(List.of(d2, d3), ticked(colour, "Red"), numbers(amount, "5", null));

		for (long id : List.of(d1, d2, d4))
			row(id, HealdanConstants.ATTR_AUTHOR, Attribute.Type.USER, "ld_stringvalue", "abe");
		row(d3, HealdanConstants.ATTR_AUTHOR, Attribute.Type.USER, "ld_stringvalue", "bea");
		ListingQuery query = query(ticked(colour, "Red")).withAuthors(Set.of("abe"));
		assertEquals(List.of(d1, d2), page(query).docIds());
		// The total too, when the page doesn't say it
		assertEquals(2, page(query.page(0, 1)).total());
	}

	@Test
	public void testRefusals() {
		PropertyColumn text = column(Attribute.Type.STRING, false);
		PropertyColumn list = column(Attribute.Type.STRING, true);
		PropertyColumn person = column(Attribute.Type.USER, false);
		PropertyColumn yesNo = column(Attribute.Type.BOOLEAN, false);
		PropertyColumn number = column(Attribute.Type.DOUBLE, false);
		PropertyColumn date = column(Attribute.Type.DATE, false);
		LocalDate day = LocalDate.of(2026, 3, 1);

		// A form the kind doesn't take
		for (PropertyColumn property : List.of(text, number, date))
			refused(() -> ticked(property, "a"));
		for (PropertyColumn property : List.of(list, person, yesNo, number, date))
			refused(() -> PropertyFilter.text(property, "a"));
		for (PropertyColumn property : List.of(text, list, person, yesNo, date))
			refused(() -> numbers(property, "1", null));
		for (PropertyColumn property : List.of(text, list, person, yesNo, number))
			refused(() -> PropertyFilter.days(property, day, null));
		refused(() -> ticked(yesNo, "true"));
		// Two forms at once
		refused(() -> new PropertyFilter(list, Set.of("a"), false, "a", null, null, null, null));

		// Nothing to filter by
		refused(() -> PropertyFilter.values(list, Set.of(), false));
		refused(() -> PropertyFilter.values(list, null, false));
		refused(() -> PropertyFilter.text(text, " \t"));
		refused(() -> PropertyFilter.text(text, null));
		refused(() -> numbers(number, null, null));
		refused(() -> PropertyFilter.days(date, null, null));

		// A range that ends before it starts
		refused(() -> numbers(number, "2", "1"));
		refused(() -> PropertyFilter.days(date, day, day.minusDays(1)));
	}

	private static void refused(Runnable action) {
		try {
			action.run();
		} catch (IllegalArgumentException expected) {
			return;
		}
		fail("Not refused");
	}

	private void assertKept(List<Long> expected, PropertyFilter... filters) throws Exception {
		ListedPage page = page(query(filters));
		assertEquals(expected, page.docIds());
		assertEquals(expected.size(), page.total());
	}

	private ListedPage page(ListingQuery query) throws Exception {
		return FolderListing.get().page(invoices, admin, query);
	}

	private static ListingQuery query(PropertyFilter... filters) {
		return ListingQuery.of(Sort.TITLE, false, 0, 100).withProperties(List.of(filters));
	}

	private static PropertyFilter ticked(PropertyColumn property, String... values) {
		return PropertyFilter.values(property, Set.of(values), false);
	}

	private static PropertyFilter numbers(PropertyColumn property, String min, String max) {
		return PropertyFilter.numbers(property, min == null ? null : new BigDecimal(min),
				max == null ? null : new BigDecimal(max));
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

	private void string(long docId, PropertyColumn property, String value) {
		value(docId, property, "ld_stringvalue", value);
	}

	private void date(long docId, PropertyColumn property, String instant) {
		value(docId, property, "ld_datevalue", Timestamp.from(Instant.parse(instant)));
	}

	private void person(long docId, PropertyColumn property, String username, Long userId) {
		value(docId, property, "ld_stringvalue", username);
		value(docId, property, "ld_intvalue", userId);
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
