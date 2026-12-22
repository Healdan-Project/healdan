// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.listing;

import static org.junit.Assert.assertEquals;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;

import javax.sql.DataSource;

import org.junit.Test;

import com.logicaldoc.core.metadata.Attribute;
import com.logicaldoc.core.metadata.Template;
import com.logicaldoc.core.metadata.TemplateDAO;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.healdan.HealdanConstants;
import com.logicaldoc.healdan.admin.properties.CustomProperties;
import com.logicaldoc.healdan.listing.DocumentAuthors.Author;
import com.logicaldoc.healdan.profile.ProfileSchema;
import com.logicaldoc.healdan.profile.PropertyKind;
import com.logicaldoc.healdan.profile.PropertyScope;
import com.logicaldoc.healdan.rules.AbstractRulesTestCase;
import com.logicaldoc.healdan.setting.HealdanSettings;
import com.logicaldoc.util.spring.Context;

/**
 * {@link DocumentPropertyValues}: a page's custom properties, each document's own, less those that don't apply to its
 * Class (the properties-by-Class design, section 5.5). The values are written with JDBC, as they're stored.
 */
public class DocumentPropertyValuesTest extends AbstractRulesTestCase {

	@Test
	public void testAText() throws Exception {
		String name = property("Reference", PropertyKind.TEXT, null);
		value(doc.getId(), name, Attribute.Type.STRING, "ld_stringvalue", "Ref 7");
		assertEquals(Map.of(name, "Ref 7"), values());

		// A blank one is none
		value(doc.getId(), name, Attribute.Type.STRING, "ld_stringvalue", " \t");
		assertEquals(Map.of(), values());
	}

	@Test
	public void testANumberKeptAsADouble() throws Exception {
		String name = property("Amount", PropertyKind.NUMBER, null);
		value(doc.getId(), name, Attribute.Type.DOUBLE, "ld_doublevalue", 1250.5);
		assertEquals(Map.of(name, 1250.5), values());

		value(doc.getId(), name, Attribute.Type.DOUBLE, "ld_doublevalue", 0d);
		assertEquals(Map.of(name, 0d), values());

		value(doc.getId(), name, Attribute.Type.DOUBLE, "ld_doublevalue", null);
		assertEquals(Map.of(), values());
	}

	@Test
	public void testANumberKeptAsAnInteger() throws Exception {
		// Only LogicalDOC's own editor made one
		attribute("copies", Attribute.Type.INTEGER, false);
		value(doc.getId(), "copies", Attribute.Type.INTEGER, "ld_intvalue", 12L);
		assertEquals(Map.of("copies", 12L), values());

		value(doc.getId(), "copies", Attribute.Type.INTEGER, "ld_intvalue", null);
		assertEquals(Map.of(), values());
	}

	@Test
	public void testADate() throws Exception {
		String name = property("Due", PropertyKind.DATE, null);
		Instant due = Instant.parse("2026-03-01T10:30:00Z");
		value(doc.getId(), name, Attribute.Type.DATE, "ld_datevalue", Timestamp.from(due));
		assertEquals(Map.of(name, Date.from(due)), values());
	}

	@Test
	public void testAYesOrNo() throws Exception {
		String name = property("Paid", PropertyKind.YES_NO, null);
		value(doc.getId(), name, Attribute.Type.BOOLEAN, "ld_intvalue", 1L);
		assertEquals(Map.of(name, true), values());

		// No is a value
		value(doc.getId(), name, Attribute.Type.BOOLEAN, "ld_intvalue", 0L);
		assertEquals(Map.of(name, false), values());

		value(doc.getId(), name, Attribute.Type.BOOLEAN, "ld_intvalue", null);
		assertEquals(Map.of(), values());
	}

	@Test
	public void testAList() throws Exception {
		String name = property("Colour", PropertyKind.LIST, List.of("Red", "Blue"));
		value(doc.getId(), name, Attribute.Type.STRING, "ld_stringvalue", "Blue");
		assertEquals(Map.of(name, "Blue"), values());
	}

	@Test
	public void testAPerson() throws Exception {
		String name = property("Approver", PropertyKind.PERSON, null);
		person(name);
		assertEquals(Map.of(name, new Author("ann", "Ann Smith")), values());
	}

	@Test
	public void testAPersonRemoved() throws Exception {
		String name = property("Approver", PropertyKind.PERSON, null);
		User ann = person(name);
		jdbc.update("update ld_user set ld_deleted = 1 where ld_id = ?", ann.getId());
		assertEquals(Map.of(name, new Author("ann", "ann")), values());
	}

	@Test
	public void testAHiddenValueIsLeftOut() throws Exception {
		String limited = property("Invoice No", PropertyKind.TEXT, null);
		String everywhere = property("Reference", PropertyKind.TEXT, null);
		PropertyScope.get().set(limited, List.of("Invoice"));
		long invoice = fx.upload(correspondence, "invoice.txt", CONTENT, admin).getId();
		docClass(invoice, "Invoice");
		docClass(doc.getId(), "Letters");
		for (long id : List.of(invoice, doc.getId())) {
			value(id, limited, Attribute.Type.STRING, "ld_stringvalue", "No " + id);
			value(id, everywhere, Attribute.Type.STRING, "ld_stringvalue", "Ref " + id);
		}
		// Each by its own Class
		assertEquals(
				Map.of(invoice, Map.of(limited, "No " + invoice, everywhere, "Ref " + invoice), doc.getId(),
						Map.of(everywhere, "Ref " + doc.getId())),
				DocumentPropertyValues.get().of(List.of(invoice, doc.getId())));

		// The Class's word exactly
		docClass(doc.getId(), "invoice");
		assertEquals(Map.of(everywhere, "Ref " + doc.getId()), values());

		// No Class hides it everywhere
		PropertyScope.get().set(limited, List.of());
		assertEquals(Map.of(everywhere, "Ref " + invoice),
				DocumentPropertyValues.get().of(List.of(invoice)).get(invoice));
	}

	/** One LogicalDOC's editor marked hidden is in no form, and no list */
	@Test
	public void testAHiddenAttributeIsLeftOut() throws Exception {
		attribute("secret", Attribute.Type.STRING, true);
		value(doc.getId(), "secret", Attribute.Type.STRING, "ld_stringvalue", "Not shown");
		assertEquals(Map.of(), values());

		String name = property("Reference", PropertyKind.TEXT, null);
		value(doc.getId(), name, Attribute.Type.STRING, "ld_stringvalue", "Ref 7");
		assertEquals(Map.of(name, "Ref 7"), values());
	}

	/** LogicalDOC makes a value it clears a yes or no, and a folder's value passed down later leaves it so */
	@Test
	public void testAValueIsReadByItsPropertysType() throws Exception {
		String amount = property("Amount", PropertyKind.NUMBER, null);
		String reference = property("Reference", PropertyKind.TEXT, null);
		String approver = property("Approver", PropertyKind.PERSON, null);
		value(doc.getId(), amount, Attribute.Type.BOOLEAN, "ld_doublevalue", 1250.5);
		value(doc.getId(), reference, Attribute.Type.BOOLEAN, "ld_stringvalue", "Ref 7");
		person(approver);
		jdbc.update("update ld_document_ext set ld_type = ? where ld_docid = ? and ld_name = ?",
				Attribute.Type.BOOLEAN.ordinal(), doc.getId(), approver);
		assertEquals(Map.of(amount, 1250.5, reference, "Ref 7", approver, new Author("ann", "Ann Smith")), values());
	}

	@Test
	public void testABlankClassCountsAsTheDefault() throws Exception {
		String name = property("Invoice No", PropertyKind.TEXT, null);
		PropertyScope.get().set(name, List.of("Invoice"));
		value(doc.getId(), name, Attribute.Type.STRING, "ld_stringvalue", "7");

		for (String blank : new String[] { null, "", " \t", "no row" }) {
			if ("no row".equals(blank))
				jdbc.update("delete from ld_document_ext where ld_docid = ? and ld_name = ?", doc.getId(),
						HealdanConstants.ATTR_DOCCLASS);
			else
				docClass(doc.getId(), blank);

			HealdanSettings.get().set(HealdanSettings.CLASS_DEFAULT, "Invoice");
			assertEquals(blank, Map.of(name, "7"), values());
			HealdanSettings.get().set(HealdanSettings.CLASS_DEFAULT, "Letters");
			assertEquals(blank, Map.of(), values());
		}
	}

	@Test
	public void testOneQueryForAPage() throws Exception {
		String name = property("Invoice No", PropertyKind.TEXT, null);
		String other = property("Approver", PropertyKind.PERSON, null);
		PropertyScope.get().set(name, List.of("Invoice"));
		docClass(doc.getId(), "Invoice");
		value(doc.getId(), name, Attribute.Type.STRING, "ld_stringvalue", "7");
		person(other);
		List<Long> ids = new ArrayList<>(List.of(doc.getId()));
		for (long i = 1; i < 500; i++)
			ids.add(1_000_000 + i);

		// The scope's one read of its table is counted too
		CountingDataSource counting = new CountingDataSource(Context.get(DataSource.class));
		DocumentPropertyValues reader = new DocumentPropertyValues(counting.dataSource(), ProfileSchema.get(),
				new PropertyScope(ProfileSchema.get(), counting.dataSource()));
		Map<Long, Map<String, Object>> page = Map.of(doc.getId(),
				Map.of(name, "7", other, new Author("ann", "Ann Smith")));
		assertEquals(page, reader.of(ids));
		assertEquals(counting.queries().toString(), 2, counting.queries().size());

		// 501 are two batches
		ids.add(0, 2_000_000L);
		counting.reset();
		assertEquals(page, reader.of(ids));
		assertEquals(counting.queries().toString(), 3, counting.queries().size());

		// None asked, none read
		counting.reset();
		assertEquals(Map.of(), reader.of(List.of()));
		assertEquals(0, counting.queries().size());
	}

	@Test
	public void testBuiltInsAreNotInTheMap() throws Exception {
		docClass(doc.getId(), "Letters");
		value(doc.getId(), HealdanConstants.ATTR_COMMENTS, Attribute.Type.STRING, "ld_stringvalue", "Read this");
		// With no custom property, and with one that has no value
		assertEquals(Map.of(), DocumentPropertyValues.get().of(List.of(doc.getId())));
		String name = property("Reference", PropertyKind.TEXT, null);
		assertEquals(Map.of(), DocumentPropertyValues.get().of(List.of(doc.getId())));

		value(doc.getId(), name, Attribute.Type.STRING, "ld_stringvalue", "Ref 7");
		assertEquals(Map.of(name, "Ref 7"), values());
	}

	/** The document's values, none when it has no entry */
	private Map<String, Object> values() {
		return DocumentPropertyValues.get().of(List.of(doc.getId())).getOrDefault(doc.getId(), Map.of());
	}

	private String property(String label, PropertyKind kind, List<String> choices) throws Exception {
		return CustomProperties.get().add(label, kind, choices, null, admin).name();
	}

	/** Adds an attribute to the profile as LogicalDOC's own editor could */
	private void attribute(String name, Attribute.Type type, boolean hidden) throws Exception {
		Template template = ProfileSchema.get().template();
		Attribute attribute = new Attribute();
		attribute.setType(type);
		attribute.setLabel(name);
		attribute.setHidden(hidden);
		attribute.setPosition(1000);
		template.setAttribute(name, attribute);
		TemplateDAO.get().store(template);
	}

	/** Gives the document's property a new user, Ann Smith */
	private User person(String name) throws Exception {
		User ann = fx.user("ann");
		jdbc.update("update ld_user set ld_firstname = 'Ann', ld_name = 'Smith' where ld_id = ?", ann.getId());
		value(doc.getId(), name, Attribute.Type.USER, "ld_stringvalue", "ann");
		value(doc.getId(), name, Attribute.Type.USER, "ld_intvalue", ann.getId());
		return ann;
	}

	private void docClass(long docId, String docClass) {
		value(docId, HealdanConstants.ATTR_DOCCLASS, Attribute.Type.STRING, "ld_stringvalue", docClass);
	}

	/** Sets one column of a property's row, adding the row if the document has none */
	private void value(long docId, String name, Attribute.Type type, String column, Object value) {
		jdbc.update("""
				insert into ld_document_ext (ld_docid, ld_name, ld_mandatory, ld_type, ld_editor, ld_position,
				                             ld_hidden, ld_readonly, ld_multiple)
				values (?, ?, 0, ?, 0, 0, 0, 0, 0) on conflict (ld_docid, ld_name) do nothing
				""", docId, name, type.ordinal());
		jdbc.update("update ld_document_ext set %s = ? where ld_docid = ? and ld_name = ?".formatted(column), value,
				docId, name);
	}
}
