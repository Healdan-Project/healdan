// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.listing;

import static org.junit.Assert.assertEquals;

import java.util.HashSet;
import java.util.List;
import java.util.Map;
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
import com.logicaldoc.healdan.setting.HealdanSettings;

/**
 * {@link FolderListing}'s Class filter and Class counts take a document with no Class stored as one of the Default
 * Class, as {@link PropertyScope} does (the property search filters design, section 4.1), in a folder and in a list of
 * ids.
 */
public class ClassFilterBlankTest extends AbstractRulesTestCase {

	private Folder folder;

	private long invoice;

	private long letter;

	/** A row with no value */
	private long none;

	/** Whitespace alone, more than a plain trim takes off */
	private long blank;

	/** No row at all */
	private long missing;

	@Before
	public void createDocuments() throws Exception {
		folder = fx.folder(documents, "Blank Classes");
		invoice = document("a.txt", "Invoice");
		letter = document("b.txt", "Letters");
		none = document("c.txt", null);
		blank = document("d.txt", " \t\n\u2003");
		missing = document("e.txt", null);
		jdbc.update("delete from ld_document_ext where ld_docid = ? and ld_name = ?", missing,
				HealdanConstants.ATTR_DOCCLASS);
	}

	@Test
	public void testABlankClassIsFilteredAsTheDefaultClass() throws Exception {
		HealdanSettings.get().set(HealdanSettings.CLASS_DEFAULT, "Invoice");
		assertKept(Set.of(invoice, none, blank, missing), "Invoice");
		assertKept(Set.of(letter), "Letters");
		assertKept(Set.of(invoice, letter, none, blank, missing), "Invoice", "Letters");

		// Read at the time of asking
		HealdanSettings.get().set(HealdanSettings.CLASS_DEFAULT, "Letters");
		assertKept(Set.of(invoice), "Invoice");
		assertKept(Set.of(letter, none, blank, missing), "Letters");
	}

	@Test
	public void testABlankClassIsCountedAsTheDefaultClass() throws Exception {
		HealdanSettings.get().set(HealdanSettings.CLASS_DEFAULT, "Invoice");
		assertCounted(Map.of("Invoice", 4L, "Letters", 1L), all(), Facets.CLASS);
		// Its own filter is left out
		assertCounted(Map.of("Invoice", 4L, "Letters", 1L), all().withClasses(Set.of("Letters")), Facets.CLASS);
		// Another facet applies the Class filter
		assertCounted(Map.of("other", 4L), all().withClasses(Set.of("Invoice")), Facets.TYPE);
		assertCounted(Map.of("other", 1L), all().withClasses(Set.of("Letters")), Facets.TYPE);

		// A Default Class no document has stored is counted by the blank ones alone
		HealdanSettings.get().set(HealdanSettings.CLASS_DEFAULT, "Memos");
		assertCounted(Map.of("Invoice", 1L, "Letters", 1L, "Memos", 3L), all(), Facets.CLASS);
	}

	@Test
	public void testWithTheDefaultClassUnsetABlankClassIsDocs() throws Exception {
		HealdanSettings.get().set(HealdanSettings.CLASS_DEFAULT, "");
		assertKept(Set.of(none, blank, missing), HealdanSettings.DEFAULT_CLASS);
		assertKept(Set.of(invoice), "Invoice");
		assertCounted(Map.of("Invoice", 1L, "Letters", 1L, HealdanSettings.DEFAULT_CLASS, 3L), all(), Facets.CLASS);
	}

	/** The Class filter beside a limited property's, whose condition reads the same row and binds the same blank */
	@Test
	public void testTheClassFilterAgreesWithALimitedProperty() throws Exception {
		HealdanSettings.get().set(HealdanSettings.CLASS_DEFAULT, "Invoice");
		String name = CustomProperties.get().add("Colour", PropertyKind.LIST, List.of("Red"), null, admin).name();
		PropertyScope.get().set(name, List.of("Invoice"));
		PropertyColumn colour = PropertyScope.get().columnsFor("Invoice").stream().filter(c -> c.name().equals(name))
				.findFirst().orElseThrow();
		for (long id : List.of(invoice, letter, blank, missing))
			text(id, name, "Red");

		ListingQuery ticked = all().withClasses(Set.of("Invoice"));
		assertEquals(Set.of(invoice, blank, missing), new HashSet<>(FolderListing.get().page(folder, admin,
				ticked.withProperties(List.of(PropertyFilter.values(colour, Set.of("Red"), false)))).docIds()));
		assertEquals(Map.of(colour.id(), new PropertyCounts(Map.of("Red", 3L), 1, Map.of())),
				FolderListing.get().propertyCounts(folder, admin, ticked, List.of(colour)));
	}

	/** The documents ticking the Classes keeps, in the folder and in each list of ids */
	private void assertKept(Set<Long> expected, String... classes) throws Exception {
		ListingQuery query = all().withClasses(Set.of(classes));
		FolderListing listing = FolderListing.get();
		for (ListedPage page : List.of(listing.page(folder, admin, query), listing.page(ids(), query),
				listing.page(ids(), admin, query), listing.sortedPage(ids(), new FolderReads(admin), query))) {
			assertEquals(expected, new HashSet<>(page.docIds()));
			assertEquals(expected.size(), page.total());
		}
	}

	private void assertCounted(Map<String, Long> expected, ListingQuery query, String facet) throws Exception {
		FolderListing listing = FolderListing.get();
		for (Facets facets : List.of(listing.facets(folder, admin, query, Set.of(facet)),
				listing.facets(ids(), query, Set.of(facet)), listing.facets(ids(), admin, query, Set.of(facet))))
			assertEquals(expected, facets.counts().get(facet));
	}

	private List<Long> ids() {
		return List.of(invoice, letter, none, blank, missing);
	}

	private static ListingQuery all() {
		return ListingQuery.of(Sort.TITLE, false, 0, 100);
	}

	private long document(String fileName, String docClass) throws Exception {
		long id = fx.upload(folder, fileName, CONTENT, admin).getId();
		text(id, HealdanConstants.ATTR_DOCCLASS, docClass);
		return id;
	}

	private void text(long docId, String name, String value) {
		jdbc.update("""
				insert into ld_document_ext (ld_docid, ld_name, ld_mandatory, ld_type, ld_editor, ld_position,
				                             ld_hidden, ld_readonly, ld_multiple, ld_stringvalue)
				values (?, ?, 0, ?, 0, 0, 0, 0, 0, ?)
				on conflict (ld_docid, ld_name) do update set ld_stringvalue = excluded.ld_stringvalue
				""", docId, name, Attribute.Type.STRING.ordinal(), value);
	}
}
