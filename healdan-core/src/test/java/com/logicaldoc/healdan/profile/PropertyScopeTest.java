// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.profile;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.Before;
import org.junit.Test;

import com.logicaldoc.healdan.rules.AbstractRulesTestCase;
import com.logicaldoc.healdan.setting.HealdanSettings;
import com.logicaldoc.healdan.support.LogCapture;

/** Which Classes a property applies to (the properties-by-Class design, sections 5.1 and 5.2) */
public class PropertyScopeTest extends AbstractRulesTestCase {

	private PropertyScope scope;

	@Before
	public void findScope() {
		scope = PropertyScope.get();
	}

	@Test
	public void testAPropertyWithNoRowAppliesEverywhere() {
		assertTrue(scope.applies("invoiceno", "Letters"));
		assertNull(scope.classesOf("invoiceno"));
		assertEquals(Map.of(), scope.all());
		assertEquals(Set.of(), scope.hiddenFor("Letters"));
	}

	@Test
	public void testALimitedPropertyAppliesToItsClassesOnly() {
		scope.set("invoiceno", List.of("Invoice"));

		assertTrue(scope.applies("invoiceno", "Invoice"));
		assertFalse(scope.applies("invoiceno", "Letters"));
		assertFalse(scope.applies("invoiceno", "invoice"));
		assertEquals(List.of("Invoice"), scope.classesOf("invoiceno"));
		assertEquals(Map.of("invoiceno", List.of("Invoice")), scope.all());
	}

	@Test
	public void testASecondSetReplacesTheFirst() {
		scope.set("invoiceno", List.of("Invoice"));
		scope.set("invoiceno", List.of("Letters", "Email"));

		assertEquals(List.of("Letters", "Email"), scope.classesOf("invoiceno"));
	}

	@Test
	public void testABuiltInPropertyAlwaysApplies() {
		row("author", "[]");

		assertTrue(scope.applies("author", "Anything"));
		assertNull(scope.classesOf("author"));
		assertEquals(Map.of(), scope.all());
		assertEquals(Set.of(), scope.hiddenFor("Anything"));
	}

	@Test
	public void testABlankClassIsTheDefaultClass() throws Exception {
		HealdanSettings.get().set(HealdanSettings.CLASS_DEFAULT, "Invoice");
		scope.set("invoiceno", List.of("Invoice"));

		assertEquals("Invoice", scope.classOf(null));
		assertEquals("Invoice", scope.classOf("  "));
		assertEquals("Letters", scope.classOf("Letters"));
		assertTrue(scope.applies("invoiceno", null));
		assertTrue(scope.applies("invoiceno", ""));
		assertTrue(scope.applies("invoiceno", "  "));
		assertEquals(Set.of(), scope.hiddenFor(null));

		HealdanSettings.get().set(HealdanSettings.CLASS_DEFAULT, "Letters");

		assertFalse(scope.applies("invoiceno", null));
		assertFalse(scope.applies("invoiceno", ""));
		assertFalse(scope.applies("invoiceno", "  "));
		assertEquals(Set.of("invoiceno"), scope.hiddenFor(null));
		assertEquals(List.of("Invoice"), scope.classesOf("invoiceno"));
	}

	@Test
	public void testARenameCarriesOver() {
		scope.set("invoiceno", List.of("Invoice", "Letters"));
		scope.set("fee", List.of("Letters"));

		scope.renamed("Invoice", "Bill");

		assertEquals(List.of("Bill", "Letters"), scope.classesOf("invoiceno"));
		assertEquals(List.of("Letters"), scope.classesOf("fee"));
		assertTrue(scope.applies("invoiceno", "Bill"));
		assertFalse(scope.applies("invoiceno", "Invoice"));
	}

	@Test
	public void testARenameInCaseOnly() {
		scope.set("invoiceno", List.of("Invoice"));

		scope.renamed("Invoice", "INVOICE");

		assertEquals(List.of("INVOICE"), scope.classesOf("invoiceno"));
	}

	@Test
	public void testARenameOntoAListedWordListsItOnce() {
		scope.set("invoiceno", List.of("Invoice", "Bill"));

		scope.renamed("Invoice", "Bill");

		assertEquals(List.of("Bill"), scope.classesOf("invoiceno"));
	}

	@Test
	public void testARemovedClassLeavesTheOthers() {
		scope.set("invoiceno", List.of("Invoice", "Letters"));
		scope.set("fee", List.of("Email"));

		scope.removedClass("Invoice");

		assertEquals(List.of("Letters"), scope.classesOf("invoiceno"));
		assertEquals(List.of("Email"), scope.classesOf("fee"));
	}

	@Test
	public void testARemovedClassCanLeaveNoClass() {
		scope.set("invoiceno", List.of("Invoice"));

		scope.removedClass("Invoice");

		assertEquals(List.of(), scope.classesOf("invoiceno"));
		assertFalse(scope.applies("invoiceno", "Invoice"));
		assertFalse(scope.applies("invoiceno", "Letters"));
		assertFalse(scope.applies("invoiceno", null));
		assertEquals(Set.of("invoiceno"), scope.hiddenFor("Letters"));
	}

	@Test
	public void testAwkwardClassWords() {
		for (String word : List.of("Rock & \"Roll\", 2", "Invoice \uD83D\uDCC1", "x".repeat(235))) {
			scope.set("invoiceno", List.of(word));
			assertEquals(List.of(word), scope.classesOf("invoiceno"));
			assertTrue(scope.applies("invoiceno", word));

			scope.renamed(word, word + "!");
			assertEquals(List.of(word + "!"), scope.classesOf("invoiceno"));

			scope.renamed(word + "!", word);
			assertEquals(List.of(word), scope.classesOf("invoiceno"));
		}
	}

	@Test
	public void testSetWithNullForgetsTheRow() {
		scope.set("invoiceno", List.of("Invoice"));

		scope.set("invoiceno", null);

		assertNull(scope.classesOf("invoiceno"));
		assertEquals(0, rows());
	}

	@Test
	public void testRemovedPropertyForgetsTheRow() {
		scope.set("invoiceno", List.of("Invoice"));
		scope.set("fee", List.of("Invoice"));

		scope.removedProperty("invoiceno");

		assertNull(scope.classesOf("invoiceno"));
		assertEquals(Map.of("fee", List.of("Invoice")), scope.all());
		assertEquals(1, rows());
	}

	@Test
	public void testABadRowIsNoRow() {
		try (LogCapture log = LogCapture.of(PropertyScope.class)) {
			for (String bad : List.of("nonsense", "", "{\"a\":1}", "\"Invoice\"", "[\"Invoice\",2]", "[null]")) {
				jdbc.update("delete from hd_property_classes");
				row("invoiceno", bad);

				assertTrue(bad, scope.applies("invoiceno", "Letters"));
				assertNull(bad, scope.classesOf("invoiceno"));
				assertEquals(bad, Map.of(), scope.all());
				assertEquals(bad, Set.of(), scope.hiddenFor("Letters"));
				// Neither throws, nor rewrites a row it can't read
				scope.renamed("Invoice", "Bill");
				scope.removedClass("Invoice");
				assertEquals(bad, bad,
						jdbc.queryForObject("select hd_classes from hd_property_classes", String.class));
			}
			// One warning for each content, however often it's read
			assertEquals(log.lines().toString(), 6,
					log.lines().stream().filter(line -> line.startsWith("WARN ")).count());
		}
	}

	@Test
	public void testHiddenForNamesOnlyCustomPropertiesThatDoNotApply() {
		scope.set("invoiceno", List.of("Invoice"));
		scope.set("fee", List.of("Invoice", "Letters"));
		scope.set("memo", List.of());
		row("author", "[\"Invoice\"]");

		assertEquals(Set.of("invoiceno", "memo"), scope.hiddenFor("Letters"));
		assertEquals(Set.of("memo"), scope.hiddenFor("Invoice"));
		assertEquals(Set.of("invoiceno", "fee", "memo"), scope.hiddenFor("Email"));
	}

	private void row(String property, String classes) {
		jdbc.update("insert into hd_property_classes (hd_property, hd_classes) values (?, ?)", property, classes);
	}

	private int rows() {
		return jdbc.queryForObject("select count(*) from hd_property_classes", Integer.class);
	}
}
