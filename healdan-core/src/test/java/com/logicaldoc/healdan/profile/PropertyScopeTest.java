// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.profile;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.List;
import java.util.Map;

import org.junit.Before;
import org.junit.Test;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import com.logicaldoc.core.metadata.Attribute;
import com.logicaldoc.core.metadata.Template;
import com.logicaldoc.core.metadata.TemplateDAO;
import com.logicaldoc.healdan.admin.properties.CustomProperties;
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

		HealdanSettings.get().set(HealdanSettings.CLASS_DEFAULT, "Letters");

		assertFalse(scope.applies("invoiceno", null));
		assertFalse(scope.applies("invoiceno", ""));
		assertFalse(scope.applies("invoiceno", "  "));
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

	/** The SQL condition says what {@link PropertyScope#covers} does, for every stored Class */
	@Test
	public void testTheConditionAgreesWithCovers() {
		String awkward = "Rock & 'Roll', :2? \uD83D\uDCC1";
		NamedParameterJdbcTemplate named = new NamedParameterJdbcTemplate(jdbc);
		for (String defaultClass : List.of("Invoice", "Letters")) {
			HealdanSettings.get().set(HealdanSettings.CLASS_DEFAULT, defaultClass);
			for (List<String> classes : List.of(List.<String>of(), List.of("Invoice"), List.of(awkward, "Letters")))
				for (String stored : Arrays.asList(null, "", "  ", " \t\n", "\u2003", "Invoice", "invoice", " Invoice",
						"Letters", awkward)) {
					MapSqlParameterSource params = new MapSqlParameterSource("stored", stored);
					String condition = scope.condition(classes, "cast(:stored as text)", params,
							"classes");
					assertEquals("%s in %s, %s by default".formatted(stored, classes, defaultClass),
							scope.covers(classes, stored),
							named.queryForObject("select " + condition, params, Boolean.class));
				}
		}
	}

	/** As two filters do, or a filter and the sort, in one query */
	@Test
	public void testTwoConditionsBindTheirOwnClasses() {
		NamedParameterJdbcTemplate named = new NamedParameterJdbcTemplate(jdbc);
		for (String stored : List.of("Invoice", "Letters", "Email")) {
			MapSqlParameterSource params = new MapSqlParameterSource("stored", stored);
			String first = scope.condition(List.of("Invoice"), "cast(:stored as text)", params, "first");
			String second = scope.condition(List.of("Letters"), "cast(:stored as text)", params, "second");
			assertEquals(stored, List.of("Invoice".equals(stored), "Letters".equals(stored)),
					named.queryForObject("select %s, %s".formatted(first, second), params,
							(rs, row) -> List.of(rs.getBoolean(1), rs.getBoolean(2))));
		}
	}

	@Test
	public void testColumnIds() {
		assertTrue(PropertyScope.isColumnId("p.invoiceno2"));
		for (String id : Arrays.asList(null, "", "p.", "title", "p.Invoice", "p.invoice_no", "P.fee", "p.fee "))
			assertFalse(String.valueOf(id), PropertyScope.isColumnId(id));
	}

	@Test
	public void testColumnsForListsTheClassesPropertiesInOrder() throws Exception {
		String number = property("Invoice No", PropertyKind.NUMBER, null);
		String paid = property("Paid", PropertyKind.YES_NO, null);
		String colour = property("Colour", PropertyKind.LIST, List.of("Red"));
		scope.set(paid, List.of("Invoice"));

		assertEquals(List.of(
				new PropertyColumn("p." + number, number, "Invoice No", Attribute.Type.DOUBLE, false),
				new PropertyColumn("p." + paid, paid, "Paid", Attribute.Type.BOOLEAN, false),
				new PropertyColumn("p." + colour, colour, "Colour", Attribute.Type.STRING, true)),
				scope.columnsFor("Invoice"));
		assertEquals(List.of(number, colour),
				scope.columnsFor("Letters").stream().map(PropertyColumn::name).toList());

		CustomProperties.get().order(List.of(colour, number, paid), admin);

		assertEquals(List.of(colour, number, paid),
				scope.columnsFor("Invoice").stream().map(PropertyColumn::name).toList());
	}

	@Test
	public void testColumnsForEachAgreesWithColumnsFor() throws Exception {
		scope.set(property("Paid", PropertyKind.YES_NO, null), List.of("Invoice"));
		scope.set(property("Fee", PropertyKind.NUMBER, null), List.of());
		property("Reference", PropertyKind.TEXT, null);

		Map<String, List<PropertyColumn>> each = scope.columnsForEach(List.of("Letters", "Invoice", ""));

		assertEquals(List.of("Letters", "Invoice", ""), List.copyOf(each.keySet()));
		each.forEach((docClass, columns) -> assertEquals(docClass, scope.columnsFor(docClass), columns));
		assertEquals(2, each.get("Invoice").size());
		assertEquals(1, each.get("Letters").size());
	}

	@Test
	public void testAnOldStyleNameIsNoColumn() throws Exception {
		Template template = ProfileSchema.get().template();
		Attribute attribute = new Attribute();
		attribute.setType(Attribute.Type.STRING);
		attribute.setLabel("Old Invoice No");
		attribute.setPosition(1000);
		template.setAttribute("Invoice_No", attribute);
		TemplateDAO.get().store(template);

		scope.set("Invoice_No", List.of("Invoice"));

		assertTrue(scope.applies("Invoice_No", "Invoice"));
		assertEquals(List.of(), scope.columnsFor("Invoice"));
	}

	/** One LogicalDOC's editor marked hidden is in no form, and no list */
	@Test
	public void testAHiddenAttributeIsNoColumn() throws Exception {
		Template template = ProfileSchema.get().template();
		Attribute attribute = new Attribute();
		attribute.setType(Attribute.Type.STRING);
		attribute.setLabel("Secret");
		attribute.setHidden(true);
		attribute.setPosition(1000);
		template.setAttribute("secret", attribute);
		TemplateDAO.get().store(template);

		assertEquals(List.of(), scope.columnsFor("Invoice"));
	}

	@Test
	public void testANoClassPropertyIsNoColumn() throws Exception {
		String fee = property("Fee", PropertyKind.NUMBER, null);
		scope.set(fee, List.of());

		assertEquals(List.of(), scope.columnsFor("Invoice"));
		assertEquals(List.of(), scope.columnsFor(null));
	}

	private String property(String label, PropertyKind kind, List<String> choices) throws Exception {
		return CustomProperties.get().add(label, kind, choices, null, admin).name();
	}

	private void row(String property, String classes) {
		jdbc.update("insert into hd_property_classes (hd_property, hd_classes) values (?, ?)", property, classes);
	}

	private int rows() {
		return jdbc.queryForObject("select count(*) from hd_property_classes", Integer.class);
	}
}
