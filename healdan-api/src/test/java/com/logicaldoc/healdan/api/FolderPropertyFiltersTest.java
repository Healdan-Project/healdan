// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.apache.commons.io.FileUtils;
import org.junit.Before;
import org.junit.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.logicaldoc.core.document.Document;
import com.logicaldoc.core.folder.Folder;
import com.logicaldoc.core.folder.FolderDAO;
import com.logicaldoc.core.folder.FolderEvent;
import com.logicaldoc.core.folder.FolderHistory;
import com.logicaldoc.core.metadata.Attribute;
import com.logicaldoc.core.security.Permission;
import com.logicaldoc.core.security.Tenant;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.core.security.user.UserDAO;
import com.logicaldoc.core.store.FSStore;
import com.logicaldoc.core.store.Store;
import com.logicaldoc.healdan.HealdanConstants;
import com.logicaldoc.healdan.admin.properties.ClassOptions;
import com.logicaldoc.healdan.admin.properties.CustomProperties;
import com.logicaldoc.healdan.profile.PropertyKind;
import com.logicaldoc.healdan.searchfolder.SearchFolderRule;
import com.logicaldoc.healdan.searchfolder.SearchFolderRuleDAO;

/**
 * Filtering a folder's list by its Class's custom properties, and counting their options (the property filters design,
 * section 5).
 * <p>
 * Documents has the Class Invoices, whose properties are Ref (a Text), Supplier (a List), Amount, Due, Paid and
 * Approver, and holds a.docx, b.docx, c.docx, none.docx, which has no value of any, and the subfolder Sub.
 */
public class FolderPropertyFiltersTest extends ApiTestCase {

	private User boss;

	private Folder workspace;

	private Folder documents;

	private String token;

	@Before
	public void createLayout() throws Exception {
		FileUtils.deleteDirectory(((FSStore) Store.get()).getRoot());

		User clerk = fx.user("clerk");
		boss = fx.user("boss", "admin");
		Folder store = fx.store("Client Work");
		fx.grant(store, clerk.getUserGroup(), Permission.READ, Permission.WRITE, Permission.ADD, Permission.DOWNLOAD);
		workspace = FolderDAO.get()
				.findById(fx.matter(fx.client(998, "Healdan"), 1, "Demo", store, "Documents").getFolderId());
		documents = FolderDAO.get().findByName(workspace, "Documents", Tenant.DEFAULT_ID, true).get(0);
		fx.folder(documents, "Sub");

		ClassOptions.get().addClass("Invoices", boss);
		ClassOptions.get().addClass("Letters", boss);
		Folder current = FolderDAO.get().findById(documents.getId(), true);
		current.setValue(HealdanConstants.ATTR_DOCCLASS, "Invoices");
		FolderHistory transaction = fx.folderHistory(boss);
		transaction.setEvent(FolderEvent.CHANGED);
		FolderDAO.get().store(current, transaction);

		property("Ref", PropertyKind.TEXT);
		CustomProperties.get().add("Supplier", PropertyKind.LIST, List.of("A", "B", "C"), List.of("Invoices"), boss);
		property("Amount", PropertyKind.NUMBER);
		property("Due", PropertyKind.DATE);
		property("Paid", PropertyKind.YES_NO);
		property("Approver", PropertyKind.PERSON);
		CustomProperties.get().add("Recipient", PropertyKind.TEXT, null, List.of("Letters"), boss);

		Document a = file("a.docx");
		Document b = file("b.docx");
		Document c = file("c.docx");
		file("none.docx");
		fill(a, "INV-100", "A", 9.5, "2026-03-01T00:00:00Z", 1L, clerk);
		fill(b, "INV-200", "B", 100, "2026-03-02T00:00:00Z", 0L, boss);
		fill(c, "CRN-100", "B", 500, "2026-04-01T00:00:00Z", 1L, clerk);
		token = signIn(clerk);
	}

	private void property(String label, PropertyKind kind) throws Exception {
		CustomProperties.get().add(label, kind, null, List.of("Invoices"), boss);
	}

	private Document file(String name) throws Exception {
		Document document = fx.upload(documents, name, name, boss);
		awaitAsyncWork();
		value(document, HealdanConstants.ATTR_DOCCLASS, Attribute.Type.STRING, "ld_stringvalue", "Invoices");
		return document;
	}

	private void fill(Document document, String ref, String supplier, double amount, String due, long paid,
			User approver) {
		value(document, "ref", Attribute.Type.STRING, "ld_stringvalue", ref);
		value(document, "supplier", Attribute.Type.STRING, "ld_stringvalue", supplier);
		value(document, "amount", Attribute.Type.DOUBLE, "ld_doublevalue", amount);
		value(document, "due", Attribute.Type.DATE, "ld_datevalue", Timestamp.from(Instant.parse(due)));
		value(document, "paid", Attribute.Type.BOOLEAN, "ld_intvalue", paid);
		value(document, "approver", Attribute.Type.USER, "ld_stringvalue", approver.getUsername());
		value(document, "approver", Attribute.Type.USER, "ld_intvalue", approver.getId());
	}

	/** Sets one column of a property's row as it is stored, adding the row if the document has none */
	private void value(Document document, String name, Attribute.Type type, String column, Object value) {
		jdbc().update("""
				insert into ld_document_ext (ld_docid, ld_name, ld_mandatory, ld_type, ld_editor, ld_position,
				                             ld_hidden, ld_readonly, ld_multiple)
				values (?, ?, 0, ?, 0, 0, 0, 0, 0) on conflict (ld_docid, ld_name) do nothing
				""", document.getId(), name, type.ordinal());
		assertEquals(1, jdbc().update("update ld_document_ext set %s = ? where ld_docid = ? and ld_name = ?"
				.formatted(column), value, document.getId(), name));
	}

	private ApiResponse children(Folder folder, String query) {
		return get("/api/v1/folders/" + folder.getId() + "/children?" + query).token(token).send();
	}

	private JsonNode page(Folder folder, String query) throws Exception {
		ApiResponse response = children(folder, query);
		assertEquals(query + ": " + response, 200, response.status());
		return response.json();
	}

	/** The names the folder lists, after checking that its counts say as many */
	private List<String> names(String query) throws Exception {
		JsonNode page = page(documents, query);
		List<String> names = new ArrayList<>();
		int listed = 0;
		for (JsonNode item : page.path("items")) {
			names.add(item.path("name").textValue());
			if ("document".equals(item.path("type").textValue()))
				listed++;
		}
		assertEquals(query, listed, page.path("documents").asInt());
		assertEquals(query, names.size(), page.path("total").asInt());
		return names;
	}

	@Test
	public void testEachFormNarrowsTheList() throws Exception {
		Map<String, List<String>> cases = new LinkedHashMap<>();
		cases.put("p.supplier=A", List.of("a.docx"));
		cases.put("p.supplier=A&p.supplier=B", List.of("a.docx", "b.docx", "c.docx"));
		cases.put("p.supplier=%20A%20", List.of("a.docx"));
		cases.put("p.supplier.none=true", List.of("none.docx"));
		cases.put("p.supplier=A&p.supplier.none=true", List.of("a.docx", "none.docx"));
		cases.put("p.approver=clerk", List.of("a.docx", "c.docx"));
		cases.put("p.approver=boss&p.approver.none=true", List.of("b.docx", "none.docx"));
		cases.put("p.paid=yes", List.of("a.docx", "c.docx"));
		cases.put("p.paid=no", List.of("b.docx"));
		cases.put("p.paid=yes&p.paid=no", List.of("a.docx", "b.docx", "c.docx"));
		cases.put("p.paid.none=true", List.of("none.docx"));
		cases.put("p.ref=inv", List.of("a.docx", "b.docx"));
		cases.put("p.ref=%25", List.of());
		cases.put("p.ref=" + "x".repeat(200), List.of());
		cases.put("p.amount.min=9.5", List.of("a.docx", "b.docx", "c.docx"));
		cases.put("p.amount.min=9.6&p.amount.max=100", List.of("b.docx"));
		cases.put("p.amount.max=.5", List.of());
		cases.put("p.amount.min=-5.&p.amount.max=10", List.of("a.docx"));
		cases.put("p.amount.max=" + "9".repeat(30), List.of("a.docx", "b.docx", "c.docx"));
		cases.put("p.due.from=2026-03-02", List.of("b.docx", "c.docx"));
		cases.put("p.due.to=2026-03-02", List.of("a.docx", "b.docx"));
		cases.put("p.due.from=2026-03-02&p.due.to=2026-03-02", List.of("b.docx"));
		// The first and the last day a date can be
		cases.put("p.due.from=0001-01-01&p.due.to=9999-12-31", List.of("a.docx", "b.docx", "c.docx"));
		// They all apply together, with the built-in filters and a sort
		cases.put("p.paid=yes&p.supplier=B", List.of("c.docx"));
		cases.put("p.ref=100&type=word&sort=p.amount&order=desc", List.of("c.docx", "a.docx"));
		cases.put("p.ref=100&type=pdf", List.of());
		// Not one of the List's options, and a username nobody has
		cases.put("p.supplier=Z", List.of());
		cases.put("p.approver=nobody", List.of());

		for (Map.Entry<String, List<String>> entry : cases.entrySet())
			assertEquals(entry.getKey(), entry.getValue(), names(entry.getKey()));
	}

	@Test
	public void testEachRefusalNamesItsParameter() throws Exception {
		Map<String, String> cases = new LinkedHashMap<>();
		cases.put("p.amount.min=abc", "p.amount.min");
		cases.put("p.amount.min=1e5", "p.amount.min");
		cases.put("p.amount.min=NaN", "p.amount.min");
		cases.put("p.amount.min=1,5", "p.amount.min");
		cases.put("p.amount.min=.", "p.amount.min");
		cases.put("p.amount.min=", "p.amount.min");
		cases.put("p.amount.max=" + "9".repeat(31), "p.amount.max");
		cases.put("p.amount.min=1&p.amount.min=2", "p.amount.min");
		cases.put("p.amount.min=5&p.amount.max=4", "p.amount.max");
		cases.put("p.amount=5", "p.amount");
		cases.put("p.amount.none=true", "p.amount.none");
		cases.put("p.due.from=2026-13-01", "p.due.from");
		cases.put("p.due.from=2026-02-30", "p.due.from");
		cases.put("p.due.from=%2B999999999-01-01", "p.due.from");
		cases.put("p.due.to=10000-01-01", "p.due.to");
		cases.put("p.due.to=%2B10000-01-01", "p.due.to");
		cases.put("p.due.from=0000-12-31", "p.due.from");
		cases.put("p.due.from=-0001-12-31", "p.due.from");
		cases.put("p.due.from=2026-03-02&p.due.to=2026-03-01", "p.due.to");
		cases.put("p.due.max=5", "p.due.max");
		cases.put("p.paid=maybe", "p.paid");
		cases.put("p.paid=Yes", "p.paid");
		cases.put("p.paid=", "p.paid");
		cases.put("p.supplier.none=1", "p.supplier.none");
		cases.put("p.supplier.none=false", "p.supplier.none");
		cases.put("p.supplier.min=1", "p.supplier.min");
		cases.put("p.supplier.colour=1", "p.supplier.colour");
		cases.put("p.supplier.=1", "p.supplier.");
		cases.put("p.supplier=A&p.supplier=", "p.supplier");
		cases.put("p.approver.from=2026-01-01", "p.approver.from");
		cases.put("p.ref.none=true", "p.ref.none");
		cases.put("p.ref=a&p.ref=b", "p.ref");
		cases.put("p.ref=" + "x".repeat(201), "p.ref");
		cases.put("p.ref=", "p.ref");
		// Blank, though it's more than spaces: an em space
		cases.put("p.ref=%E2%80%83", "p.ref");

		for (Map.Entry<String, String> entry : cases.entrySet()) {
			String detail = refused(entry.getKey());
			assertTrue(entry.getKey() + ": " + detail, detail.contains(entry.getValue()));
		}

		// Text Healdan can't keep, which TextFilter refuses in any parameter
		refused("p.ref=a%00b");
	}

	private String refused(String query) throws Exception {
		ApiResponse response = children(documents, query);
		assertEquals(query + ": " + response, 400, response.status());
		assertEquals(query, "bad-request", response.code());
		return response.json().path("detail").textValue();
	}

	@Test
	public void testTenPropertiesAtMost() throws Exception {
		StringBuilder query = new StringBuilder("p.gone=x&p.recipient=x");
		for (int i = 1; i <= 10; i++) {
			property("Extra" + i, PropertyKind.TEXT);
			query.append("&p.extra").append(i).append("=x");
		}

		// The two the folder doesn't offer aren't counted
		assertEquals(List.of(), names(query.toString()));

		assertTrue(refused(query + "&p.ref=x").contains("10"));
		// Two parameters of one property are one filter
		refused(query + "&p.amount.min=1&p.amount.max=2");
		assertEquals(List.of(), names(query.toString().replace("&p.extra10=x", "&p.amount.min=1&p.amount.max=2")));
	}

	@Test
	public void testWhatIsIgnored() throws Exception {
		JsonNode usual = page(documents, "limit=50");
		assertEquals(5, usual.path("total").asInt());

		// Never one, another Class's, and ids no property has, whatever they hold
		for (String query : List.of("p.gone=x", "p.gone.min=abc", "p.recipient=x", "p.recipient.none=1", "p.=x", "p.Ref=x",
				"p.a_b.none=1", "facets=p.gone", "facets=p.ref", "facets=p.recipient,p.amount,p.due"))
			assertEquals(query, usual, page(documents, "limit=50&" + query));
	}

	@Test
	public void testASearchFolderIgnoresThemAll() throws Exception {
		Folder search = fx.searchFolder(workspace, "Recent");
		SearchFolderRuleDAO.get()
				.save(new SearchFolderRule(search.getId(), 7, false, SearchFolderRule.Kind.ALL, null, null));
		JsonNode usual = page(search, "limit=50");
		assertEquals(4, usual.path("total").asInt());

		for (String query : List.of("p.supplier=A", "p.supplier.none=1", "p.amount.min=abc", "facets=p.supplier"))
			assertEquals(query, usual, page(search, "limit=50&" + query));
		JsonNode facets = page(search, "p.supplier=A&facets=type,p.supplier").path("facets");
		assertEquals(4, facets.path("type").get(0).path("count").asInt());
		assertFalse(facets.has("properties"));
	}

	@Test
	public void testOnlyDocumentsAreFiltered() throws Exception {
		assertEquals(List.of("Sub", "a.docx", "b.docx", "c.docx", "none.docx"), names("p.gone=x"));
		assertEquals(List.of("a.docx"), names("p.supplier=A"));

		// The subfolders alone take no filters and no counts; ones that are ignored don't matter
		assertEquals(1, page(documents, "type=folder&p.gone=x&facets=p.gone,p.ref").path("total").asInt());
		refused("type=folder&p.supplier=A");
		refused("type=folder&facets=p.supplier");
	}

	@Test
	public void testCounts() throws Exception {
		User named = UserDAO.get().findById(boss.getId());
		named.setFirstName("Bella");
		named.setName("Boss");
		UserDAO.get().store(named);

		JsonNode facets = page(documents, "facets=type,p.supplier").path("facets");
		assertEquals(4, facets.path("type").get(0).path("count").asInt());
		assertEquals("{\"p.supplier\":{\"options\":[{\"value\":\"B\",\"count\":2},{\"value\":\"A\",\"count\":1}],"
				+ "\"none\":1}}", facets.path("properties").toString());

		// Alone, in the profile's order; a Person's options are named, and nobody else's
		facets = page(documents, "facets=p.approver,p.paid").path("facets");
		assertFalse(facets.has("type"));
		assertEquals("{\"p.paid\":{\"options\":[{\"value\":\"yes\",\"count\":2},{\"value\":\"no\",\"count\":1}],"
				+ "\"none\":1},\"p.approver\":{\"options\":["
				+ "{\"value\":\"clerk\",\"displayName\":\"clerk clerk\",\"count\":2},"
				+ "{\"value\":\"boss\",\"displayName\":\"Bella Boss\",\"count\":1}],\"none\":1}}",
				facets.path("properties").toString());

		// Every filter but its own, the built-in ones' counts included; none is left out at 0, and ties go by value
		facets = page(documents, "p.supplier=B&p.ref=100&facets=type,p.supplier,p.paid,p.ref").path("facets");
		assertEquals(1, facets.path("type").get(0).path("count").asInt());
		assertEquals("{\"p.supplier\":{\"options\":[{\"value\":\"A\",\"count\":1},{\"value\":\"B\",\"count\":1}]},"
				+ "\"p.paid\":{\"options\":[{\"value\":\"yes\",\"count\":1}]}}", facets.path("properties").toString());

		// No documents, no options
		facets = page(documents, "p.ref=nosuch&facets=p.supplier").path("facets");
		assertEquals("{\"p.supplier\":{\"options\":[]}}", facets.path("properties").toString());
	}

	@Test
	public void testAFormerUserIsCountedByUsername() throws Exception {
		User gone = fx.user("gone");
		Document left = file("left.docx");
		value(left, "approver", Attribute.Type.USER, "ld_stringvalue", "gone");
		value(left, "approver", Attribute.Type.USER, "ld_intvalue", gone.getId());
		UserDAO.get().delete(gone.getId(), null);

		JsonNode options = page(documents, "facets=p.approver").path("facets")
				.path("properties").path("p.approver").path("options");

		assertEquals("{\"value\":\"gone\",\"displayName\":\"gone\",\"count\":1}", options.get(2).toString());
	}

	@Test
	public void testUnknownFacetsAreStillRefused() throws Exception {
		refused("facets=nosuch");
		refused("facets=type,p.");
		refused("facets=p.Supplier");
		// Search counts no property
		ApiResponse search = get("/api/v1/search?q=docx&facets=p.supplier").token(token).send();
		assertEquals(search.toString(), 400, search.status());
	}

	@Test
	public void testAFolderSaysWhichPropertiesAreLists() throws Exception {
		Map<String, Boolean> lists = new LinkedHashMap<>();
		for (JsonNode column : get("/api/v1/folders/" + documents.getId()).token(token).send().json()
				.path("propertyColumns")) {
			assertTrue(column.toString(), column.path("list").isBoolean());
			lists.put(column.path("id").textValue(), column.path("list").booleanValue());
		}
		assertEquals(Map.of("p.ref", false, "p.supplier", true, "p.amount", false, "p.due", false, "p.paid", false,
				"p.approver", false), lists);
	}
}
