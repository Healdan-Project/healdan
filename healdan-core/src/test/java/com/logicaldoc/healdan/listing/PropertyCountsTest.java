// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.listing;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.Before;
import org.junit.Test;

import com.logicaldoc.core.folder.Folder;
import com.logicaldoc.core.metadata.Attribute;
import com.logicaldoc.core.security.Permission;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.healdan.HealdanConstants;
import com.logicaldoc.healdan.admin.properties.CustomProperties;
import com.logicaldoc.healdan.listing.ListingQuery.Sort;
import com.logicaldoc.healdan.profile.PropertyColumn;
import com.logicaldoc.healdan.profile.PropertyKind;
import com.logicaldoc.healdan.profile.PropertyScope;
import com.logicaldoc.healdan.rules.AbstractRulesTestCase;

/**
 * {@link FolderListing#propertyCounts}: how many of a folder's documents each option of a property would leave (the
 * property filters design, section 5.4). The values are written with JDBC, as they're stored.
 */
public class PropertyCountsTest extends AbstractRulesTestCase {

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
	public void testAListsOptionsAreCounted() throws Exception {
		PropertyColumn colour = property("Colour", PropertyKind.LIST, List.of("Red", "Blue", "Green"));
		PropertyColumn size = property("Size", PropertyKind.LIST, List.of("Large"));
		string(d1, colour, "Red");
		string(d2, colour, "Red");
		string(d3, colour, "Blue");
		string(d4, colour, "Blue");
		string(d4, size, "Large");
		// An option nobody has isn't there
		assertEquals(new PropertyCounts(Map.of("Red", 2L, "Blue", 2L), 0, Map.of()), counts(all(), colour));

		// Many at once, in the order given
		Map<String, PropertyCounts> both = FolderListing.get().propertyCounts(invoices, admin, all(),
				List.of(size, colour));
		assertEquals(List.of(size.id(), colour.id()), new ArrayList<>(both.keySet()));
		assertEquals(new PropertyCounts(Map.of("Large", 1L), 3, Map.of()), both.get(size.id()));
		assertEquals(Map.of(), FolderListing.get().propertyCounts(invoices, admin, all(), List.of()));
	}

	@Test
	public void testNoneCountsDocumentsWithNoValueAndHiddenOnes() throws Exception {
		PropertyColumn colour = property("Colour", PropertyKind.LIST, List.of("Red"));
		PropertyScope.get().set(colour.name(), List.of("Invoice"));
		string(d1, colour, "Red");
		string(d2, colour, "Red");
		docClass(d2, "Letter");
		string(d3, colour, " \t");
		assertEquals(new PropertyCounts(Map.of("Red", 1L), 3, Map.of()), counts(all(), colour));

		// Each count is what its tick leaves
		assertEquals(1, left(PropertyFilter.values(colour, Set.of("Red"), false)));
		assertEquals(3, left(PropertyFilter.values(colour, Set.of(), true)));

		// With the Class's own filter, which reads the same row
		assertEquals(new PropertyCounts(Map.of(), 1, Map.of()), counts(all().withClasses(Set.of("Letter")), colour));

		// No Class hides it everywhere
		PropertyScope.get().set(colour.name(), List.of());
		assertEquals(new PropertyCounts(Map.of(), 4, Map.of()), counts(all(), colour));
	}

	@Test
	public void testAPropertysOwnFilterIsLeftOut() throws Exception {
		PropertyColumn colour = property("Colour", PropertyKind.LIST, List.of("Red", "Blue"));
		PropertyColumn sender = property("Sender", PropertyKind.LIST, List.of("North", "South"));
		// Limited to different Classes, so each join has to keep its own
		PropertyScope.get().set(colour.name(), List.of("Invoice"));
		PropertyScope.get().set(sender.name(), List.of("Invoice", "Letter"));
		docClass(d4, "Letter");
		string(d1, colour, "Red");
		string(d2, colour, "Blue");
		string(d3, colour, "Blue");
		string(d4, colour, "Blue");
		string(d1, sender, "North");
		string(d2, sender, "North");
		string(d3, sender, "South");
		string(d4, sender, "North");

		ListingQuery query = all().withProperties(List.of(PropertyFilter.values(colour, Set.of("Red"), false),
				PropertyFilter.values(sender, Set.of("North"), false)));
		assertEquals(new PropertyCounts(Map.of("Red", 1L, "Blue", 1L), 1, Map.of()), counts(query, colour));
		assertEquals(new PropertyCounts(Map.of("North", 1L), 0, Map.of()), counts(query, sender));

		for (long id : List.of(d1, d3))
			author(id, "abe");
		for (long id : List.of(d2, d4))
			author(id, "bea");
		assertEquals(new PropertyCounts(Map.of("Red", 1L), 0, Map.of()),
				counts(query.withAuthors(Set.of("abe")), colour));
	}

	@Test
	public void testAPersonCarriesTheUser() throws Exception {
		PropertyColumn approver = property("Approver", PropertyKind.PERSON, null);
		User ann = fx.user("ann");
		User ben = fx.user("ben");
		person(d1, approver, "ann", ann.getId());
		person(d2, approver, "ann", ann.getId());
		person(d3, approver, "ben", ben.getId());
		assertEquals(new PropertyCounts(Map.of("ann", 2L, "ben", 1L), 1, Map.of("ann", ann.getId(), "ben", ben.getId())),
				counts(all(), approver));

		// One who is no longer a user is still counted, by the username kept
		jdbc.update("update ld_user set ld_deleted = 1 where ld_username = 'ben'");
		assertEquals(new PropertyCounts(Map.of("ann", 2L, "ben", 1L), 1, Map.of("ann", ann.getId())),
				counts(all(), approver));
	}

	@Test
	public void testAYesOrNoCountsYesAndNo() throws Exception {
		PropertyColumn paid = property("Paid", PropertyKind.YES_NO, null);
		value(d1, paid, "ld_intvalue", 1L);
		value(d2, paid, "ld_intvalue", 0L);
		value(d3, paid, "ld_intvalue", 0L);
		value(d4, paid, "ld_intvalue", null);
		assertEquals(new PropertyCounts(Map.of(PropertyFilter.YES, 1L, PropertyFilter.NO, 2L), 1, Map.of()),
				counts(all(), paid));
	}

	@Test
	public void testOnlyReadableDocumentsCount() throws Exception {
		PropertyColumn colour = property("Colour", PropertyKind.LIST, List.of("Red"));
		for (long id : List.of(d1, d2))
			string(id, colour, "Red");
		assertEquals(new PropertyCounts(Map.of("Red", 2L), 2, Map.of()), counts(bob, all(), colour));

		// A row of Bob's that grants something, but not READ, hides the document from him
		for (long id : List.of(d2, d3))
			fx.documentRow(id, bob.getUserGroup().getId(), Permission.WRITE);
		assertEquals(new PropertyCounts(Map.of("Red", 1L), 1, Map.of()), counts(bob, all(), colour));
		assertEquals(new PropertyCounts(Map.of("Red", 2L), 2, Map.of()), counts(all(), colour));

		// A folder he can't read
		assertEquals(new PropertyCounts(Map.of(), 0, Map.of()), counts(fx.user("outsider"), all(), colour));
	}

	@Test
	public void testATextPropertyIsRefused() throws Exception {
		PropertyColumn list = new PropertyColumn("p.list", "list", "List", Attribute.Type.STRING, true);
		for (Attribute.Type type : List.of(Attribute.Type.STRING, Attribute.Type.DOUBLE, Attribute.Type.INTEGER,
				Attribute.Type.DATE)) {
			PropertyColumn property = new PropertyColumn("p.any", "any", "Any", type, false);
			try {
				FolderListing.get().propertyCounts(invoices, admin, all(), List.of(list, property));
			} catch (IllegalArgumentException expected) {
				continue;
			}
			fail("Not refused: " + type);
		}
	}

	/** A value left in another type's column, or stored with another type, counts by the profile's type */
	@Test
	public void testAValueIsReadByItsPropertysType() throws Exception {
		PropertyColumn colour = property("Colour", PropertyKind.LIST, List.of("Red"));
		string(d1, colour, "Red");
		jdbc.update("update ld_document_ext set ld_type = ? where ld_docid = ? and ld_name = ?",
				Attribute.Type.BOOLEAN.ordinal(), d1, colour.name());
		value(d2, colour, "ld_intvalue", 1L);
		value(d3, colour, "ld_doublevalue", new BigDecimal("2.5"));
		assertEquals(new PropertyCounts(Map.of("Red", 1L), 3, Map.of()), counts(all(), colour));
	}

	private PropertyCounts counts(ListingQuery query, PropertyColumn property) throws Exception {
		return counts(admin, query, property);
	}

	private PropertyCounts counts(User user, ListingQuery query, PropertyColumn property) throws Exception {
		return FolderListing.get().propertyCounts(invoices, user, query, List.of(property)).get(property.id());
	}

	private long left(PropertyFilter filter) throws Exception {
		return FolderListing.get().page(invoices, admin, all().withProperties(List.of(filter))).total();
	}

	private static ListingQuery all() {
		return ListingQuery.of(Sort.TITLE, false, 0, 100);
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

	private void author(long docId, String username) {
		row(docId, HealdanConstants.ATTR_AUTHOR, Attribute.Type.USER, "ld_stringvalue", username);
	}

	private void string(long docId, PropertyColumn property, String value) {
		value(docId, property, "ld_stringvalue", value);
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
