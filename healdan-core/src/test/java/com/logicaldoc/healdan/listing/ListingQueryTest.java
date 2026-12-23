// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.listing;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;

import org.junit.Test;

import com.logicaldoc.core.metadata.Attribute;
import com.logicaldoc.healdan.listing.ListingQuery.Edited;
import com.logicaldoc.healdan.listing.ListingQuery.Sort;
import com.logicaldoc.healdan.profile.PropertyColumn;

/**
 * {@link ListingQuery}: the edit-date presets, the sort by a property and
 * what a query refuses.
 */
public class ListingQueryTest {

	private static final LocalDate TODAY = LocalDate.of(2026, 6, 15);

	private static final Clock CLOCK = Clock.fixed(TODAY.atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant(),
			ZoneId.systemDefault());

	@Test
	public void testEditedPresets() {
		ZoneId zone = CLOCK.getZone();
		assertEquals(new Edited(TODAY, TODAY, zone), Edited.preset("today", CLOCK));
		assertEquals(new Edited(TODAY.minusDays(6), TODAY, zone), Edited.preset("7d", CLOCK));
		assertEquals(new Edited(TODAY.minusDays(29), TODAY, zone), Edited.preset("30d", CLOCK));
		assertEquals(new Edited(LocalDate.of(2026, 1, 1), TODAY, zone), Edited.preset("year", CLOCK));
		// The days are the clock's, so they are cut in its zone: at noon UTC it is already the 16th on Kiritimati
		Clock far = Clock.fixed(Instant.parse("2026-06-15T12:00:00Z"), ZoneId.of("Pacific/Kiritimati"));
		assertEquals(new Edited(TODAY.plusDays(1), TODAY.plusDays(1), far.getZone()), Edited.preset("today", far));
		// Without a zone, the server's
		assertEquals(ZoneId.systemDefault(), new Edited(TODAY, TODAY).zoneOrServers());
		for (String name : new String[] { "week", "", null })
			try {
				Edited.preset(name, CLOCK);
				fail(name + " isn't a preset");
			} catch (IllegalArgumentException expected) {
				// As it should
			}
	}

	@Test
	public void testRefusals() {
		refused(() -> new Edited(TODAY, TODAY.minusDays(1)));
		refused(() -> ListingQuery.of(Sort.TITLE, false, -1, 10));
		refused(() -> ListingQuery.of(Sort.TITLE, false, 0, -1));
		refused(() -> ListingQuery.of(Sort.TITLE, false, 0, 10).withKinds(Set.of("folder")));
	}

	@Test
	public void testFiltered() {
		ListingQuery plain = ListingQuery.of(Sort.TITLE, false, 0, 10);
		assertFalse(plain.filtered());
		assertFalse(plain.withEdited(new Edited(null, null)).filtered());
		assertTrue(plain.withKinds(Set.of("pdf")).filtered());
		assertTrue(plain.withMatters(Set.of("998.1")).filtered());
		assertTrue(plain.withEdited(new Edited(TODAY, null)).filtered());
		assertFalse(plain.withAuthors(Set.of("abe")).without(Facets.AUTHOR).filtered());
		assertEquals(Set.of("pdf"), plain.withKinds(Set.of("pdf")).page(5, 7).kinds());
		assertEquals(5, plain.page(5, 7).offset());
	}

	@Test
	public void testSortedByAProperty() {
		PropertyColumn amount = new PropertyColumn("p.amount", "amount", "Amount", Attribute.Type.DOUBLE, false);
		ListingQuery sorted = ListingQuery.of(Sort.TITLE, false, 5, 7).withKinds(Set.of("pdf")).sortedBy(amount,
				true);
		assertNull(sorted.sort());
		assertEquals(amount, sorted.property());
		assertTrue(sorted.descending());
		assertEquals(Set.of("pdf"), sorted.kinds());
		assertEquals(5, sorted.offset());
		assertEquals(7, sorted.limit());

		// Every other change keeps it
		ListingQuery changed = sorted.withKinds(null).withAuthors(Set.of("abe")).withClasses(Set.of("Letters"))
				.withClients(Set.of("998")).withMatters(Set.of("998.1")).withEdited(new Edited(TODAY, null))
				.page(0, 1);
		assertEquals(amount, changed.property());
		assertTrue(changed.descending());

		// It's an order, not a filter
		assertFalse(ListingQuery.of(null, false, 0, 10).sortedBy(amount, false).filtered());
		assertNull(ListingQuery.of(Sort.TITLE, false, 0, 10).property());
		// One order at a time
		refused(() -> new ListingQuery(Sort.TITLE, false, null, null, null, null, null, null, 0, 10, amount, null));
	}

	@Test
	public void testPropertyFilters() {
		PropertyColumn amount = new PropertyColumn("p.amount", "amount", "Amount", Attribute.Type.DOUBLE, false);
		PropertyColumn reference = new PropertyColumn("p.reference", "reference", "Reference", Attribute.Type.STRING,
				false);
		PropertyFilter atLeast = PropertyFilter.numbers(amount, BigDecimal.TEN, null);
		PropertyFilter contains = PropertyFilter.text(reference, "ref");
		ListingQuery plain = ListingQuery.of(Sort.TITLE, false, 0, 10);
		assertEquals(List.of(), plain.properties());
		assertEquals(List.of(), plain.withProperties(null).properties());

		ListingQuery filtered = plain.withProperties(List.of(atLeast, contains));
		assertTrue(filtered.filtered());
		assertEquals(List.of(contains), filtered.withoutProperty("p.amount").properties());
		assertEquals(filtered, filtered.withoutProperty("p.other"));
		assertFalse(filtered.withoutProperty("p.amount").withoutProperty("p.reference").filtered());

		// Every other change keeps them
		assertEquals(List.of(atLeast, contains),
				filtered.withKinds(null).withAuthors(Set.of("abe")).withClasses(Set.of("Letters"))
						.withClients(Set.of("998")).withMatters(Set.of("998.1")).withEdited(new Edited(TODAY, null))
						.page(0, 1).sortedBy(amount, false).properties());
	}

	private static void refused(Runnable action) {
		try {
			action.run();
			fail("Not refused");
		} catch (IllegalArgumentException expected) {
			// As it should
		}
	}
}
