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
import com.logicaldoc.healdan.security.FolderReads;
import com.logicaldoc.healdan.support.BulkHits;

/**
 * {@link FolderListing#propertyCounts}: how many of a folder's documents, or of a list of them, each option of a
 * property would leave (the property filters design, section 5.4, and the property search filters design, section 5.3).
 * The values are written with JDBC, as they're stored.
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
				fail("Not refused: " + type);
			} catch (IllegalArgumentException expected) {
				// As it should be
			}
			try {
				counts(List.of(), admin, all(), List.of(list, property));
				fail("Not refused over ids: " + type);
			} catch (IllegalArgumentException expected) {
				// As it should be
			}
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

	@Test
	public void testCountsOverIds() throws Exception {
		PropertyColumn colour = property("Colour", PropertyKind.LIST, List.of("Red", "Blue"));
		PropertyColumn paid = property("Paid", PropertyKind.YES_NO, null);
		string(d1, colour, "Red");
		string(d2, colour, "Blue");
		string(d3, colour, "Blue");
		value(d1, paid, "ld_intvalue", 1L);
		value(d2, paid, "ld_intvalue", 1L);
		value(d3, paid, "ld_intvalue", 0L);

		// Those given only, from any folder, once each
		List<Long> ids = List.of(d3, d1, doc.getId(), d1);
		Map<String, PropertyCounts> both = counts(ids, admin, all(), List.of(paid, colour));
		assertEquals(List.of(paid.id(), colour.id()), new ArrayList<>(both.keySet()));
		assertEquals(new PropertyCounts(Map.of(PropertyFilter.YES, 1L, PropertyFilter.NO, 1L), 1, Map.of()),
				both.get(paid.id()));
		assertEquals(new PropertyCounts(Map.of("Red", 1L, "Blue", 1L), 1, Map.of()), both.get(colour.id()));

		// Every filter but the property's own, as in the folder
		ListingQuery query = all().withProperties(List.of(PropertyFilter.values(colour, Set.of("Red"), false),
				PropertyFilter.values(paid, Set.of(PropertyFilter.YES), false)));
		assertEquals(new PropertyCounts(Map.of("Red", 1L, "Blue", 1L), 0, Map.of()),
				counts(List.of(d1, d2, d3, d4), admin, query, List.of(colour)).get(colour.id()));
		assertEquals(FolderListing.get().propertyCounts(invoices, admin, query, List.of(colour, paid)),
				counts(List.of(d1, d2, d3, d4), admin, query, List.of(colour, paid)));

		// No documents, and no properties
		assertEquals(Map.of(colour.id(), new PropertyCounts(Map.of(), 0, Map.of())),
				counts(List.of(), admin, all(), List.of(colour)));
		assertEquals(Map.of(), counts(ids, admin, all(), List.of()));
	}

	@Test
	public void testCountsOverIdsLeaveOutUnreadableDocuments() throws Exception {
		PropertyColumn colour = property("Colour", PropertyKind.LIST, List.of("Red"));
		List<Long> ids = List.of(d1, d2, d3, d4);
		for (long id : ids)
			string(id, colour, "Red");
		// A row of Bob's that grants something, but not READ; one not published; one deleted
		fx.documentRow(d2, bob.getUserGroup().getId(), Permission.WRITE);
		jdbc.update("update ld_document set ld_published = 0 where ld_id = ?", d3);
		jdbc.update("update ld_document set ld_deleted = 1 where ld_id = ?", d4);

		assertEquals(new PropertyCounts(Map.of("Red", 1L), 0, Map.of()),
				counts(ids, bob, all(), List.of(colour)).get(colour.id()));
		assertEquals(new PropertyCounts(Map.of("Red", 3L), 0, Map.of()),
				counts(ids, admin, all(), List.of(colour)).get(colour.id()));
		assertEquals(new PropertyCounts(Map.of(), 0, Map.of()),
				counts(ids, fx.user("outsider"), all(), List.of(colour)).get(colour.id()));
	}

	@Test
	public void testCountsOverMoreIdsThanOneChunk() throws Exception {
		PropertyColumn colour = property("Colour", PropertyKind.LIST, List.of("Red", "Blue"));
		PropertyColumn approver = property("Approver", PropertyKind.PERSON, null);
		User ann = fx.user("ann");
		User ben = fx.user("ben");
		awaitAsyncWork();
		int max = FolderListing.MAX_IDS;
		BulkHits bulk = new BulkHits();
		List<Long> ids = new ArrayList<>(List.of(d1, d2, d3, d4));
		ids.addAll(bulk.copies(d1, invoices, max + 6, i -> "copy-" + i + ".txt"));
		// The first chunk has 5 with no value and the second 5; Blue and ann are in both, ben in the second alone
		bulk.set(ids.subList(5, 700), colour.name(), Attribute.Type.STRING, "Red", null);
		bulk.set(ids.subList(700, max + 5), colour.name(), Attribute.Type.STRING, "Blue", null);
		bulk.set(ids.subList(5, max + 5), approver.name(), Attribute.Type.USER, "ann", ann.getId());
		bulk.set(ids.subList(max + 5, max + 8), approver.name(), Attribute.Type.USER, "ben", ben.getId());

		// Repeats in another chunk count once
		List<Long> repeated = new ArrayList<>(ids);
		repeated.addAll(ids.subList(0, 10));
		Map<String, PropertyCounts> counts = counts(repeated, bob, all(), List.of(colour, approver));
		assertEquals(new PropertyCounts(Map.of("Red", 695L, "Blue", max - 695L), 10, Map.of()),
				counts.get(colour.id()));
		assertEquals(new PropertyCounts(Map.of("ann", (long) max, "ben", 3L), 7,
				Map.of("ann", ann.getId(), "ben", ben.getId())), counts.get(approver.id()));
		assertEquals(FolderListing.get().propertyCounts(invoices, bob, all(), List.of(colour, approver)), counts);
	}

	@Test
	public void testHiddenValuesCountUnderNoneOverIds() throws Exception {
		PropertyColumn colour = property("Colour", PropertyKind.LIST, List.of("Red"));
		PropertyScope.get().set(colour.name(), List.of("Invoice"));
		List<Long> ids = List.of(d1, d2, d3);
		for (long id : ids)
			string(id, colour, "Red");
		docClass(d2, "Letter");

		assertEquals(new PropertyCounts(Map.of("Red", 2L), 1, Map.of()),
				counts(ids, admin, all(), List.of(colour)).get(colour.id()));
		assertEquals(new PropertyCounts(Map.of(), 1, Map.of()),
				counts(ids, admin, all().withClasses(Set.of("Letter")), List.of(colour)).get(colour.id()));
	}

	private static Map<String, PropertyCounts> counts(List<Long> ids, User user, ListingQuery query,
			List<PropertyColumn> properties) throws Exception {
		return FolderListing.get().propertyCounts(ids, new FolderReads(user), query, properties);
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
