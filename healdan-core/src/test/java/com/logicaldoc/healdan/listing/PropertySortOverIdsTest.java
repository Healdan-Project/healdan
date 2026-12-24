// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.listing;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.fail;

import java.util.ArrayList;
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
import com.logicaldoc.healdan.security.FolderReads;

/**
 * {@link FolderListing} sorts documents given by id, from any folder and of any Class, by a custom property, as it does
 * a folder's (the property columns in mixed lists design, section 5.3). The values are written with JDBC, as they're
 * stored.
 */
public class PropertySortOverIdsTest extends AbstractRulesTestCase {

	/** Three Invoices, then two Letters in another folder, by id */
	private long i1;

	private long i2;

	private long i3;

	private long l1;

	private long l2;

	@Before
	public void createDocuments() throws Exception {
		Folder invoices = fx.folder(documents, "Invoices");
		Folder letters = fx.folder(documents, "Letters");
		i1 = document(invoices, "e.txt", "Invoice");
		i2 = document(invoices, "d.txt", "Invoice");
		i3 = document(invoices, "c.txt", "Invoice");
		l1 = document(letters, "b.txt", "Letters");
		l2 = document(letters, "a.txt", "Letters");
	}

	@Test
	public void testIdsSortByAListProperty() throws Exception {
		PropertyColumn colour = property("Colour", PropertyKind.LIST, List.of("Red", "blue", "Green", "Amber"));
		text(i1, colour.name(), "Red");
		text(i2, colour.name(), "blue");
		text(i3, colour.name(), "Green");
		text(l1, colour.name(), "Amber");
		text(l2, colour.name(), "blue");
		// Ignoring case, and ties by id in the sort's direction
		assertSorted(all().sortedBy(colour, false), l1, i2, l2, i3, i1);
		assertSorted(all().sortedBy(colour, true), i1, i3, l2, i2, l1);
	}

	@Test
	public void testIdsSortPutsOtherClassesHiddenValuesAndNoneLast() throws Exception {
		PropertyColumn reference = property("Reference", PropertyKind.TEXT, null);
		PropertyScope.get().set(reference.name(), List.of("Invoice"));
		text(i1, reference.name(), "b");
		text(i2, reference.name(), " \t");
		text(i3, reference.name(), "a");
		// Hidden, as it's a Letter's; the other Letter has none
		text(l1, reference.name(), "0");
		assertSorted(all().sortedBy(reference, false), i3, i1, i2, l1, l2);
		assertSorted(all().sortedBy(reference, true), i1, i3, l2, l1, i2);
	}

	@Test
	public void testIdsSortWithAPropertyFilterAndAClass() throws Exception {
		PropertyColumn colour = property("Colour", PropertyKind.LIST, List.of("Red", "Blue"));
		PropertyColumn reference = property("Reference", PropertyKind.TEXT, null);
		// Limited to different Classes, each condition has to bind its own
		PropertyScope.get().set(colour.name(), List.of("Invoice"));
		PropertyScope.get().set(reference.name(), List.of("Letters", "Invoice"));
		text(i1, colour.name(), "Red");
		text(i2, colour.name(), "Blue");
		text(i3, colour.name(), "Red");
		text(l1, colour.name(), "Red");
		text(i1, reference.name(), "b");
		text(i2, reference.name(), "0");
		text(i3, reference.name(), "a");
		text(l1, reference.name(), "c");
		text(l2, reference.name(), "d");

		ListingQuery red = all().withProperties(List.of(PropertyFilter.values(colour, Set.of("Red"), false)));
		ListingQuery invoices = red.withClasses(Set.of("Invoice"));
		assertSorted(red.sortedBy(reference, false), i3, i1);
		assertSorted(invoices.sortedBy(reference, false), i3, i1);
		assertSorted(invoices.sortedBy(reference, true), i1, i3);
		assertSorted(all().withClasses(Set.of("Letters")).sortedBy(reference, true), l2, l1);
		// Filtered and sorted by the same property
		assertSorted(red.sortedBy(colour, true), i3, i1);
	}

	@Test
	public void testIdsSortByAYesNoPropertyPutsNoFirst() throws Exception {
		PropertyColumn paid = property("Paid", PropertyKind.YES_NO, null);
		answer(i1, paid, 1L);
		answer(i2, paid, null);
		answer(l1, paid, 0L);
		answer(l2, paid, 1L);
		assertSorted(all().sortedBy(paid, false), l1, i1, l2, i2, i3);
		assertSorted(all().sortedBy(paid, true), l2, i1, l1, i3, i2);
	}

	/** A search folder's documents are known to be readable, and paged from the ids */
	@Test
	public void testIdsPageOfASearchFolderSortsByAProperty() throws Exception {
		PropertyColumn reference = property("Reference", PropertyKind.TEXT, null);
		text(i1, reference.name(), "c");
		text(i3, reference.name(), "b");
		text(l2, reference.name(), "a");
		FolderListing listing = FolderListing.get();
		ListingQuery sorted = all().sortedBy(reference, false);

		List<Long> paged = new ArrayList<>();
		for (int offset = 0; offset < 6; offset += 2) {
			ListedPage page = listing.page(ids(), sorted.page(offset, 2));
			assertEquals(5, page.total());
			paged.addAll(page.docIds());
		}
		assertEquals(List.of(l2, i3, i1, i2, l1), paged);
		// Past the end, and the total alone
		for (ListingQuery query : List.of(sorted.page(10, 2), sorted.page(0, 0)))
			assertEquals(new ListedPage(List.of(), 5), listing.page(ids(), query));
		assertEquals(new ListedPage(List.of(), 0), listing.page(List.of(), sorted));

		// With neither a sort nor a property, the order given stays
		assertEquals(ids(), listing.page(ids(), ListingQuery.of(null, false, 0, 100)).docIds());
		assertEquals(ids().reversed(), listing.page(ids(), ListingQuery.of(null, true, 0, 100)).docIds());
	}

	@Test
	public void testSortedPageStillNeedsASortOrAProperty() throws Exception {
		PropertyColumn reference = property("Reference", PropertyKind.TEXT, null);
		FolderListing listing = FolderListing.get();
		FolderReads reads = new FolderReads(admin);
		assertEquals(5, listing.sortedPage(ids(), reads, all()).total());
		assertEquals(5, listing.sortedPage(ids(), reads, all().sortedBy(reference, false)).total());
		for (List<Long> ids : List.of(ids(), List.<Long>of()))
			try {
				listing.sortedPage(ids, reads, ListingQuery.of(null, false, 0, 100));
				fail("Not refused");
			} catch (IllegalArgumentException expected) {
				// As it should
			}
	}

	/** The order of every form that takes ids: a search folder's, one that applies the read rule, and a search's */
	private void assertSorted(ListingQuery query, Long... expected) throws Exception {
		FolderListing listing = FolderListing.get();
		ListedPage page = new ListedPage(List.of(expected), expected.length);
		assertEquals(page, listing.page(ids(), query));
		assertEquals(page, listing.page(ids(), admin, query));
		assertEquals(page, listing.sortedPage(ids(), new FolderReads(admin), query));
	}

	/** In an order no sort here gives */
	private List<Long> ids() {
		return List.of(i2, l2, i1, l1, i3);
	}

	private static ListingQuery all() {
		return ListingQuery.of(Sort.TITLE, false, 0, 100);
	}

	/** Adds a property of every Class */
	private PropertyColumn property(String label, PropertyKind kind, List<String> choices) throws Exception {
		String name = CustomProperties.get().add(label, kind, choices, null, admin).name();
		return PropertyScope.get().columnsFor("Invoice").stream().filter(c -> c.name().equals(name)).findFirst()
				.orElseThrow();
	}

	private long document(Folder folder, String fileName, String docClass) throws Exception {
		long id = fx.upload(folder, fileName, CONTENT, admin).getId();
		text(id, HealdanConstants.ATTR_DOCCLASS, docClass);
		return id;
	}

	private void text(long docId, String name, String value) {
		row(docId, name, Attribute.Type.STRING, "ld_stringvalue", value);
	}

	private void answer(long docId, PropertyColumn property, Long value) {
		row(docId, property.name(), property.type(), "ld_intvalue", value);
	}

	private void row(long docId, String name, Attribute.Type type, String column, Object value) {
		jdbc.update("""
				insert into ld_document_ext (ld_docid, ld_name, ld_mandatory, ld_type, ld_editor, ld_position,
				                             ld_hidden, ld_readonly, ld_multiple, %1$s)
				values (?, ?, 0, ?, 0, 0, 0, 0, 0, ?)
				on conflict (ld_docid, ld_name) do update set %1$s = excluded.%1$s
				""".formatted(column), docId, name, type.ordinal(), value);
	}
}
