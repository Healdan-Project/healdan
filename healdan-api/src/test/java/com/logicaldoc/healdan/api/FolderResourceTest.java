// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import org.apache.commons.io.FileUtils;
import org.junit.Before;
import org.junit.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.logicaldoc.core.document.Document;
import com.logicaldoc.core.document.DocumentAccessControlEntry;
import com.logicaldoc.core.document.DocumentDAO;
import com.logicaldoc.core.document.DocumentEvent;
import com.logicaldoc.core.document.DocumentHistory;
import com.logicaldoc.core.folder.Folder;
import com.logicaldoc.core.folder.FolderDAO;
import com.logicaldoc.core.folder.FolderEvent;
import com.logicaldoc.core.folder.FolderHistory;
import com.logicaldoc.core.metadata.Attribute;
import com.logicaldoc.core.metadata.AttributeOption;
import com.logicaldoc.core.metadata.AttributeOptionDAO;
import com.logicaldoc.core.metadata.AttributeSetDAO;
import com.logicaldoc.core.security.Permission;
import com.logicaldoc.core.security.Tenant;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.core.security.user.UserDAO;
import com.logicaldoc.core.store.FSStore;
import com.logicaldoc.core.store.Store;
import com.logicaldoc.healdan.HealdanConstants;
import com.logicaldoc.healdan.admin.properties.ClassColumns;
import com.logicaldoc.healdan.admin.properties.ClassOptions;
import com.logicaldoc.healdan.admin.properties.CustomProperties;
import com.logicaldoc.healdan.profile.PropertyKind;
import com.logicaldoc.healdan.profile.PropertyScope;
import com.logicaldoc.healdan.searchfolder.SearchFolderRule;
import com.logicaldoc.healdan.searchfolder.SearchFolderRuleDAO;
import com.logicaldoc.healdan.setting.HealdanSettings;

/**
 * Folders and their children (spec sections 4.2 and 6.2).
 * <p>
 * Clerk reads and writes in matter 998.1; Reader may read only; Outsider has
 * no grant. Boss is an admin.
 */
public class FolderResourceTest extends ApiTestCase {

	private User clerk;

	private User reader;

	private User outsider;

	private User boss;

	private Folder store;

	private Folder workspace;

	private Folder documents;

	@Before
	public void createLayout() throws Exception {
		FileUtils.deleteDirectory(((FSStore) Store.get()).getRoot());

		clerk = fx.user("clerk");
		reader = fx.user("reader");
		outsider = fx.user("outsider");
		boss = fx.user("boss", "admin");
		store = fx.store("Client Work");
		fx.grant(store, clerk.getUserGroup(), Permission.READ, Permission.WRITE, Permission.ADD, Permission.DOWNLOAD);
		fx.grant(store, reader.getUserGroup(), Permission.READ);
		workspace = FolderDAO.get()
				.findById(fx.matter(fx.client(998, "Healdan"), 1, "Demo", store, "Documents").getFolderId());
		documents = FolderDAO.get().findByName(workspace, "Documents", Tenant.DEFAULT_ID, true).get(0);
	}

	private JsonNode folder(Folder f, User as) throws Exception {
		ApiResponse response = get("/api/v1/folders/" + f.getId()).token(signIn(as)).send();
		assertEquals(response.toString(), 200, response.status());
		return response.json();
	}

	/** Gives the folder an ACL of its own that grants Boss alone */
	private void hideFromOthers(Folder f) throws Exception {
		Folder own = FolderDAO.get().findById(f.getId(), true);
		own.setSecurityRef(null);
		FolderDAO.get().store(own, fx.folderHistory(boss));
		fx.grant(f, boss.getUserGroup(), Permission.READ, Permission.WRITE, Permission.DOWNLOAD);
	}

	@Test
	public void testKindsAndPath() throws Exception {
		Folder sub = fx.folder(documents, "Sub");
		Folder search = fx.searchFolder(workspace, "Recent");

		JsonNode s = folder(store, clerk);
		assertEquals("folder", s.path("type").textValue());
		assertEquals("store", s.path("kind").textValue());
		assertTrue(s.path("matter").isNull());
		assertEquals(store.getId(), s.path("store").path("id").asLong());
		assertEquals("Client Work", s.path("store").path("name").textValue());
		assertEquals(1, s.path("path").size());

		JsonNode w = folder(workspace, clerk);
		assertEquals("matter", w.path("kind").textValue());
		assertEquals("998.1 \u2013 Demo", w.path("matter").path("display").textValue());
		assertEquals("Healdan", w.path("matter").path("client").path("name").textValue());
		assertEquals(998, w.path("matter").path("client").path("number").asLong());

		JsonNode d = folder(documents, clerk);
		assertEquals("folder", d.path("kind").textValue());
		assertEquals(w.path("matter").path("id").asLong(), d.path("matter").path("id").asLong());
		assertEquals("Client Work", d.path("store").path("name").textValue());

		JsonNode r = folder(search, clerk);
		assertEquals("searchFolder", r.path("kind").textValue());
		assertEquals("998.1 \u2013 Demo", r.path("matter").path("display").textValue());

		JsonNode p = folder(sub, clerk).path("path");
		assertEquals(4, p.size());
		assertEquals("Client Work", p.get(0).path("name").textValue());
		assertEquals("store", p.get(0).path("kind").textValue());
		assertEquals(store.getId(), p.get(0).path("id").asLong());
		assertEquals("998.1 \u2013 Demo", p.get(1).path("name").textValue());
		assertEquals("matter", p.get(1).path("kind").textValue());
		assertEquals("Documents", p.get(2).path("name").textValue());
		assertEquals("Sub", p.get(3).path("name").textValue());
		assertEquals("folder", p.get(3).path("kind").textValue());
		assertEquals(sub.getId(), p.get(3).path("id").asLong());
	}

	@Test
	public void testCanFile() throws Exception {
		Folder search = fx.searchFolder(workspace, "Recent");

		assertTrue(folder(documents, clerk).path("canFile").booleanValue());
		assertFalse(folder(workspace, clerk).path("canFile").booleanValue());
		assertFalse(folder(search, clerk).path("canFile").booleanValue());
		assertFalse(folder(store, clerk).path("canFile").booleanValue());
		assertFalse(folder(documents, reader).path("canFile").booleanValue());
	}

	@Test
	public void testOutsideStoresIsNotFound() throws Exception {
		String token = signIn(boss);
		Folder templates = FolderDAO.get().findById(HealdanSettings.get().templatesStoreId());
		Folder inTemplates = fx.folder(templates, "Sample");

		for (long id : new long[] { Folder.DEFAULTWORKSPACEID, templates.getId(), inTemplates.getId(),
				FolderDAO.get().findRoot(Tenant.DEFAULT_ID).getId() }) {
			ApiResponse response = get("/api/v1/folders/" + id).token(token).send();
			assertEquals(response.toString(), 404, response.status());
			assertEquals("not-found", response.code());
			assertEquals(404, get("/api/v1/folders/" + id + "/children").token(token).send().status());
		}
	}

	@Test
	public void testUnreadableIsNotFound() throws Exception {
		Folder secret = fx.folder(documents, "Secret");
		hideFromOthers(secret);
		String token = signIn(clerk);

		ApiResponse unreadable = get("/api/v1/folders/" + secret.getId()).token(token).send();
		ApiResponse unknown = get("/api/v1/folders/" + (secret.getId() + 1000)).token(token).send();

		assertEquals(unreadable.toString(), 404, unreadable.status());
		assertEquals("not-found", unreadable.code());
		assertEquals(404, unknown.status());
		assertEquals(unknown.text().replace(Long.toString(secret.getId() + 1000), "N"),
				unreadable.text().replace(Long.toString(secret.getId()), "N"));
		assertEquals(404, get("/api/v1/folders/" + secret.getId() + "/children").token(token).send().status());
		// Outsider has no grant at all
		assertEquals(404, get("/api/v1/folders/" + documents.getId()).token(signIn(outsider)).send().status());
	}

	private ApiResponse create(User as, Folder parent, String name) {
		return post("/api/v1/folders").token(signIn(as)).json(Map.of("parentId", parent.getId(), "name", name))
				.send();
	}

	@Test
	public void testCreateSubfolder() throws Exception {
		Folder current = FolderDAO.get().findById(documents.getId(), true);
		// A Class a folder is given is one the list offers
		AttributeOptionDAO.get().store(new AttributeOption(AttributeSetDAO.get()
				.findByName(HealdanConstants.PROFILE_TEMPLATE, Tenant.DEFAULT_ID, true).getId(), "docclass", "Letters"));
		current.setValue("docclass", "Letters");
		FolderHistory transaction = fx.folderHistory(boss);
		transaction.setEvent(FolderEvent.CHANGED);
		FolderDAO.get().store(current, transaction);
		ApiResponse response = create(clerk, documents, "Board packs");

		assertEquals(response.toString(), 201, response.status());
		JsonNode created = response.json();
		assertEquals("folder", created.path("type").textValue());
		assertEquals("Board packs", created.path("name").textValue());
		assertEquals("folder", created.path("kind").textValue());
		assertEquals("/api/v1/folders/" + created.path("id").asLong(), response.header("Location"));
		assertEquals(documents.getId(), created.path("path").get(created.path("path").size() - 2).path("id").asLong());

		Folder stored = FolderDAO.get().findById(created.path("id").asLong());
		assertEquals(documents.getId(), stored.getParentId());
		// Documents shares the workspace's permissions, so the new folder shares them too
		assertEquals(FolderDAO.get().findById(documents.getId()).getSecurityRef(), stored.getSecurityRef());
		JsonNode docclass = null;
		for (JsonNode field : get("/api/v1/folders/" + stored.getId() + "/form").token(signIn(clerk)).send().json()
				.path("items"))
			if ("docclass".equals(field.path("name").textValue()))
				docclass = field;
		assertEquals("Letters", docclass.path("value").textValue());
		assertEquals("inherited", docclass.path("source").textValue());
		assertEquals(1, jdbc().queryForObject(
				"select count(*) from ld_folder_history where ld_event = 'event.folder.created' and ld_folderid = ?",
				Integer.class, stored.getId()).intValue());
	}

	@Test
	public void testTopLevelRefusedForNonAdmin() throws Exception {
		ApiResponse refused = create(clerk, workspace, "Extras");

		assertEquals(refused.toString(), 409, refused.status());
		assertEquals("refused", refused.code());
		assertTrue(FolderDAO.get().findByName(workspace, "Extras", Tenant.DEFAULT_ID, true).isEmpty());
		assertEquals(201, create(boss, workspace, "Extras").status());
	}

	@Test
	public void testSearchFolderRefused() throws Exception {
		Folder search = fx.searchFolder(workspace, "Recent");
		ApiResponse response = create(clerk, search, "Nope");

		assertEquals(response.toString(), 409, response.status());
		assertEquals("filing-rule", response.code());
	}

	@Test
	public void testStoreRefused() throws Exception {
		ApiResponse response = create(clerk, store, "Nope");

		assertEquals(response.toString(), 409, response.status());
		assertEquals("not-browsable", response.code());
	}

	@Test
	public void testWithoutAdd403() throws Exception {
		ApiResponse response = create(reader, documents, "Nope");

		assertEquals(response.toString(), 403, response.status());
		assertEquals("forbidden", response.code());
		assertTrue(FolderDAO.get().findByName(documents, "Nope", Tenant.DEFAULT_ID, true).isEmpty());
		// Unreadable is not found, whatever the permission
		assertEquals(404, create(outsider, documents, "Nope").status());
	}

	@Test
	public void testBadBodies() throws Exception {
		String token = signIn(clerk);

		assertEquals(400, post("/api/v1/folders").token(token).json(Map.of("name", "x")).send().status());
		assertEquals(400, post("/api/v1/folders").token(token).json(Map.of("parentId", documents.getId(), "other", 1))
				.send().status());
		ApiResponse blank = create(clerk, documents, " ");
		assertEquals(blank.toString(), 422, blank.status());
		assertEquals("required", blank.json().path("fields").path(0).path("code").textValue());
	}

	@Test
	public void testNameRules() throws Exception {
		ApiResponse tooLong = create(clerk, documents, "x".repeat(256));
		assertEquals(tooLong.toString(), 422, tooLong.status());
		assertEquals("name", tooLong.json().path("fields").path(0).path("field").textValue());
		assertEquals("too-long", tooLong.json().path("fields").path(0).path("code").textValue());
		assertEquals(201, create(clerk, documents, "x".repeat(255)).status());

		ApiResponse markup = create(clerk, documents, "<b>x</b>");
		assertEquals(markup.toString(), 201, markup.status());
		String name = markup.json().path("name").textValue();
		// As the old page: the slash goes, and the DAO cleans the rest
		assertFalse(name, name.contains("/"));
		assertEquals(name, FolderDAO.get().findById(markup.json().path("id").asLong()).getName());

		assertEquals("ab", create(clerk, documents, "a/b").json().path("name").textValue());
	}

	@Test
	public void testChildren() throws Exception {
		fx.folder(documents, "b");
		fx.folder(documents, "A");
		Folder secret = fx.folder(documents, "Secret");
		hideFromOthers(secret);
		fx.upload(documents, "y.docx", "why", boss);
		fx.upload(documents, "x.docx", "ex", boss);
		Document hidden = fx.upload(documents, "hidden.docx", "no", boss);
		awaitAsyncWork();
		hideDocument(hidden);

		ApiResponse response = get("/api/v1/folders/" + documents.getId() + "/children").token(signIn(clerk)).send();

		assertEquals(response.toString(), 200, response.status());
		JsonNode page = response.json();
		assertEquals(4, page.path("total").asInt());
		// The documents alone, for the view's count
		assertEquals(2, page.path("documents").asInt());
		assertEquals(0, page.path("offset").asInt());
		assertEquals(50, page.path("limit").asInt());
		List<String> names = new ArrayList<>();
		List<String> types = new ArrayList<>();
		for (JsonNode item : page.path("items")) {
			names.add(item.path("name").textValue());
			types.add(item.path("type").textValue());
		}
		assertEquals(List.of("A", "b", "x.docx", "y.docx"), names);
		assertEquals(List.of("folder", "folder", "document", "document"), types);

		JsonNode folders = get("/api/v1/folders/" + documents.getId() + "/children?type=folder").token(signIn(clerk))
				.send().json();
		assertEquals(2, folders.path("items").size());
		assertEquals(2, folders.path("total").asInt());
		assertEquals(0, folders.path("documents").asInt());

		// Boss sees all
		assertEquals(6, get("/api/v1/folders/" + documents.getId() + "/children").token(signIn(boss)).send().json()
				.path("total").asInt());

		ApiResponse other = get("/api/v1/folders/" + documents.getId() + "/children?type=document")
				.token(signIn(clerk)).send();
		assertEquals(other.toString(), 400, other.status());
		assertEquals("bad-request", other.code());
	}

	@Test
	public void testChildrenAnswerAsTheirOwnViews() throws Exception {
		fx.folder(documents, "Sub");
		fx.searchFolder(workspace, "Recent");
		fx.upload(documents, "a.docx", "aa", boss);
		awaitAsyncWork();
		String token = signIn(clerk);

		for (Folder parent : new Folder[] { workspace, documents }) {
			JsonNode items = get("/api/v1/folders/" + parent.getId() + "/children").token(token).send().json()
					.path("items");
			assertEquals(2, items.size());
			for (JsonNode item : items) {
				String own = "folder".equals(item.path("type").textValue())
						? "/api/v1/folders/" + item.path("id").asLong()
						: "/api/v1/documents/" + item.path("docNumber").asLong();
				// Only the folder's own answer carries its list columns
				JsonNode alone = get(own).token(token).send().json();
				((ObjectNode) alone).remove(List.of("listColumns", "propertyColumns"));
				assertEquals(alone, item);
			}
		}
	}

	/** Gives the folder the Class word, as an administrator would */
	private void giveClass(Folder f, String docClass) throws Exception {
		Folder current = FolderDAO.get().findById(f.getId(), true);
		current.setValue(HealdanConstants.ATTR_DOCCLASS, docClass);
		FolderHistory transaction = fx.folderHistory(boss);
		transaction.setEvent(FolderEvent.CHANGED);
		FolderDAO.get().store(current, transaction);
	}

	/** Writes the folder's Class as it is stored, whatever the list offers: a blank, or a word taken off the list */
	private void storeClass(Folder f, String docClass) {
		assertEquals(1, jdbc().update(
				"update ld_folder_ext set ld_stringvalue = ? where ld_folderid = ? and ld_name = ?", docClass,
				f.getId(), HealdanConstants.ATTR_DOCCLASS));
	}

	private JsonNode columnsOf(Folder f) throws Exception {
		JsonNode columns = folder(f, clerk).path("listColumns");
		assertTrue(columns.has("docClass"));
		assertTrue(columns.has("columns"));
		return columns;
	}

	@Test
	public void testAFolderAnswersItsClassesColumns() throws Exception {
		ClassOptions.get().addClass("Email", boss);
		ClassColumns.get().set("Email", List.of("title", "from", "to", "sent"), boss);
		giveClass(documents, "Email");

		JsonNode columns = columnsOf(documents);

		assertEquals("Email", columns.path("docClass").textValue());
		assertEquals("[\"title\",\"from\",\"to\",\"sent\"]", columns.path("columns").toString());
	}

	@Test
	public void testAFolderOfAClassWithoutColumns() throws Exception {
		ClassOptions.get().addClass("Letters", boss);
		giveClass(documents, "Letters");

		JsonNode columns = columnsOf(documents);

		assertEquals("Letters", columns.path("docClass").textValue());
		assertTrue(columns.path("columns").isNull());
	}

	@Test
	public void testABlankClassCountsAsTheDefaultClass() throws Exception {
		ClassOptions.get().addClass("Letters", boss);
		ClassColumns.get().set("Letters", List.of("title", "author", "edited"), boss);
		HealdanSettings.get().set(HealdanSettings.CLASS_DEFAULT, "Letters");
		storeClass(documents, "");

		JsonNode columns = columnsOf(documents);

		assertEquals("Letters", columns.path("docClass").textValue());
		assertEquals("[\"title\",\"author\",\"edited\"]", columns.path("columns").toString());
	}

	@Test
	public void testAStoreAndASearchFolderAnswerNoClass() throws Exception {
		ClassOptions.get().addClass("Letters", boss);
		ClassColumns.get().set("Letters", List.of("title", "author"), boss);
		HealdanSettings.get().set(HealdanSettings.CLASS_DEFAULT, "Letters");

		for (Folder f : new Folder[] { store, fx.searchFolder(workspace, "Recent") }) {
			JsonNode columns = columnsOf(f);
			assertTrue(columns.path("docClass").isNull());
			assertTrue(columns.path("columns").isNull());
		}
	}

	@Test
	public void testAMattersOwnFolder() throws Exception {
		ClassOptions.get().addClass("Letters", boss);
		ClassColumns.get().set("Letters", List.of("title", "author"), boss);
		HealdanSettings.get().set(HealdanSettings.CLASS_DEFAULT, "Letters");
		storeClass(workspace, "");

		JsonNode view = folder(workspace, clerk);

		assertEquals("matter", view.path("kind").textValue());
		assertEquals("Letters", view.path("listColumns").path("docClass").textValue());
		assertEquals("[\"title\",\"author\"]", view.path("listColumns").path("columns").toString());
	}

	@Test
	public void testAClassNoListOffers() throws Exception {
		storeClass(documents, "Old Word");

		JsonNode columns = columnsOf(documents);

		assertEquals("Old Word", columns.path("docClass").textValue());
		assertTrue(columns.path("columns").isNull());
	}

	@Test
	public void testABadRowAnswersNoColumns() throws Exception {
		storeClass(documents, "Email");
		jdbc().update("insert into hd_class_columns (hd_docclass, hd_columns) values (?, ?)", "Email", "not json");

		JsonNode columns = columnsOf(documents);

		assertEquals("Email", columns.path("docClass").textValue());
		assertTrue(columns.path("columns").isNull());
	}

	@Test
	public void testOtherAnswersLeaveItOut() throws Exception {
		fx.folder(documents, "Sub");

		JsonNode items = get("/api/v1/folders/" + documents.getId() + "/children").token(signIn(clerk)).send().json()
				.path("items");

		assertEquals(1, items.size());
		assertFalse(items.get(0).has("listColumns"));
		assertFalse(items.get(0).has("propertyColumns"));
	}

	/** Adds a custom property that applies to the Classes given, or to every Class for null */
	private String property(String label, PropertyKind kind, List<String> choices, List<String> classes)
			throws Exception {
		return CustomProperties.get().add(label, kind, choices, classes, boss).name();
	}

	/** Makes the Invoices Class, whose own folder Documents then is, and its property Invoice No */
	private String invoices() throws Exception {
		ClassOptions.get().addClass("Invoices", boss);
		ClassOptions.get().addClass("Letters", boss);
		giveClass(documents, "Invoices");
		return property("Invoice No", PropertyKind.TEXT, null, List.of("Invoices"));
	}

	private Document file(String name, String docClass) throws Exception {
		Document document = fx.upload(documents, name, name, boss);
		awaitAsyncWork();
		value(document, HealdanConstants.ATTR_DOCCLASS, Attribute.Type.STRING, "ld_stringvalue", docClass);
		return document;
	}

	private void text(Document document, String name, String value) {
		value(document, name, Attribute.Type.STRING, "ld_stringvalue", value);
	}

	/** @return the folder's documents as its list answers them, by file name */
	private Map<String, JsonNode> rows(Folder f) throws Exception {
		ApiResponse response = get("/api/v1/folders/" + f.getId() + "/children").token(signIn(clerk)).send();
		assertEquals(response.toString(), 200, response.status());
		Map<String, JsonNode> rows = new HashMap<>();
		for (JsonNode item : response.json().path("items"))
			if ("document".equals(item.path("type").textValue()))
				rows.put(item.path("name").textValue(), item);
		return rows;
	}

	@Test
	public void testAFolderAnswersItsClassesPropertyColumns() throws Exception {
		invoices();
		property("Amount", PropertyKind.NUMBER, null, List.of("Invoices"));
		property("Due", PropertyKind.DATE, null, List.of("Invoices"));
		property("Paid", PropertyKind.YES_NO, null, List.of("Invoices"));
		property("Currency", PropertyKind.LIST, List.of("EUR", "GBP"), List.of("Invoices"));
		property("Approver", PropertyKind.PERSON, null, null);
		property("Recipient", PropertyKind.TEXT, null, List.of("Letters"));
		ClassColumns.get().set("Invoices", List.of("title", "p.invoiceno", "edited"), boss);

		JsonNode view = folder(documents, clerk);

		assertEquals("[\"title\",\"p.invoiceno\",\"edited\"]", view.path("listColumns").path("columns").toString());
		List<String> columns = new ArrayList<>();
		for (JsonNode column : view.path("propertyColumns")) {
			assertEquals(4, column.size());
			columns.add(column.path("id").textValue() + " " + column.path("label").textValue() + " "
					+ column.path("type").textValue() + (column.path("list").booleanValue() ? " list" : ""));
		}
		assertEquals(List.of("p.invoiceno Invoice No string", "p.amount Amount decimal", "p.due Due date",
				"p.paid Paid boolean", "p.currency Currency string list", "p.approver Approver user"), columns);
	}

	@Test
	public void testAFolderOutsideAMatterAnswersNone() throws Exception {
		property("Reference", PropertyKind.TEXT, null, null);

		for (Folder f : new Folder[] { store, fx.searchFolder(workspace, "Recent") }) {
			JsonNode view = folder(f, clerk);
			assertTrue(view.has("propertyColumns"));
			assertEquals("[]", view.path("propertyColumns").toString());
		}
		// A matter's own folder has a Class
		assertEquals("p.reference",
				folder(workspace, clerk).path("propertyColumns").path(0).path("id").textValue());
	}

	@Test
	public void testPropertyColumnsWithoutALayout() throws Exception {
		JsonNode before = folder(documents, clerk);
		assertTrue(before.has("propertyColumns"));
		assertEquals("[]", before.path("propertyColumns").toString());

		invoices();

		JsonNode view = folder(documents, clerk);
		assertTrue(view.path("listColumns").path("columns").isNull());
		assertEquals(1, view.path("propertyColumns").size());
		assertEquals("p.invoiceno", view.path("propertyColumns").path(0).path("id").textValue());
	}

	@Test
	public void testRowsCarryTheirOwnClassesValues() throws Exception {
		String number = invoices();
		String recipient = property("Recipient", PropertyKind.TEXT, null, List.of("Letters"));
		Document invoice = file("invoice.docx", "Invoices");
		Document letter = file("letter.docx", "Letters");
		file("bare.docx", "Invoices");
		for (Document document : List.of(invoice, letter)) {
			text(document, number, "INV-0042");
			text(document, recipient, "Example Ltd");
		}

		Map<String, JsonNode> rows = rows(documents);

		assertEquals("{\"invoiceno\":\"INV-0042\"}", rows.get("invoice.docx").path("properties").toString());
		assertEquals("{\"recipient\":\"Example Ltd\"}", rows.get("letter.docx").path("properties").toString());
		// None is an empty map, not left out
		assertEquals("{}", rows.get("bare.docx").path("properties").toString());
	}

	@Test
	public void testAHiddenValueIsInNoRow() throws Exception {
		String number = invoices();
		Document invoice = file("invoice.docx", "Invoices");
		text(invoice, number, "INV-0042");
		assertEquals("INV-0042", rows(documents).get("invoice.docx").path("properties").path(number).textValue());

		CustomProperties.get().edit(number, "Invoice No", null, Optional.of(List.of("Letters")), boss);

		assertEquals("{}", rows(documents).get("invoice.docx").path("properties").toString());
	}

	@Test
	public void testAValueOfEachKind() throws Exception {
		invoices();
		Document invoice = file("invoice.docx", "Invoices");
		text(invoice, "invoiceno", "INV-0042");
		value(invoice, property("Amount", PropertyKind.NUMBER, null, null), Attribute.Type.DOUBLE, "ld_doublevalue",
				1250.5);
		value(invoice, property("Due", PropertyKind.DATE, null, null), Attribute.Type.DATE, "ld_datevalue",
				Timestamp.from(Instant.parse("2026-03-01T10:30:00Z")));
		value(invoice, property("Paid", PropertyKind.YES_NO, null, null), Attribute.Type.BOOLEAN, "ld_intvalue", 0L);
		text(invoice, property("Currency", PropertyKind.LIST, List.of("EUR", "GBP"), null), "GBP");
		String approver = property("Approver", PropertyKind.PERSON, null, null);
		value(invoice, approver, Attribute.Type.USER, "ld_stringvalue", "clerk");
		value(invoice, approver, Attribute.Type.USER, "ld_intvalue", clerk.getId());

		JsonNode values = rows(documents).get("invoice.docx").path("properties");

		assertEquals(6, values.size());
		assertEquals("INV-0042", values.path("invoiceno").textValue());
		assertTrue(values.path("amount").isNumber());
		assertEquals(1250.5, values.path("amount").doubleValue(), 0);
		assertEquals("2026-03-01T10:30:00Z", values.path("due").textValue());
		assertTrue(values.path("paid").isBoolean());
		assertFalse(values.path("paid").booleanValue());
		assertEquals("GBP", values.path("currency").textValue());
		assertEquals(2, values.path("approver").size());
		assertEquals("clerk", values.path("approver").path("username").textValue());
		assertEquals(clerk.getFullName(), values.path("approver").path("displayName").textValue());
	}

	@Test
	public void testSortByAProperty() throws Exception {
		String number = invoices();
		String amount = property("Amount", PropertyKind.NUMBER, null, List.of("Invoices"));
		fx.folder(documents, "Zebra");
		fx.folder(documents, "Apple");
		String[] files = { "c.docx", "a.docx", "b.docx" };
		String[] numbers = { "INV-1", "inv-2", "INV-3" };
		double[] amounts = { 9, 100, 10 };
		for (int i = 0; i < files.length; i++) {
			Document invoice = file(files[i], "Invoices");
			text(invoice, number, numbers[i]);
			value(invoice, amount, Attribute.Type.DOUBLE, "ld_doublevalue", amounts[i]);
		}
		file("none.docx", "Invoices");
		// Hidden, so it sorts as none
		text(file("other.docx", "Letters"), number, "INV-0");
		String token = signIn(clerk);
		String base = "/api/v1/folders/" + documents.getId() + "/children?sort=p.";

		// The subfolders stay first, by name, either way, and a document with no value to show last, either way
		assertEquals(List.of("Apple", "Zebra", "c.docx", "a.docx", "b.docx", "none.docx", "other.docx"),
				names(base + number, token));
		assertEquals(List.of("Apple", "Zebra", "b.docx", "a.docx", "c.docx", "other.docx", "none.docx"),
				names(base + number + "&order=desc", token));
		// A number as a number
		assertEquals(List.of("Apple", "Zebra", "c.docx", "b.docx", "a.docx", "none.docx", "other.docx"),
				names(base + amount + "&order=asc", token));

		// Across pages, and with a filter, which leaves the subfolders out
		List<String> paged = new ArrayList<>();
		for (int offset = 0; offset < 7; offset += 3)
			paged.addAll(names(base + number + "&order=desc&limit=3&offset=" + offset, token));
		assertEquals(List.of("Apple", "Zebra", "b.docx", "a.docx", "c.docx", "other.docx", "none.docx"), paged);
		assertEquals(List.of("b.docx", "a.docx", "c.docx", "none.docx"),
				names(base + number + "&order=desc&class=Invoices", token));
	}

	@Test
	public void testAStalePropertySortGivesTheUsualOrder() throws Exception {
		String number = invoices();
		String recipient = property("Recipient", PropertyKind.TEXT, null, List.of("Letters"));
		fx.folder(documents, "Sub");
		Document b = file("b.docx", "Invoices");
		Document a = file("a.docx", "Invoices");
		file("c.docx", "Invoices");
		text(b, number, "INV-1");
		text(a, number, "INV-2");
		text(a, recipient, "Example Ltd");
		String token = signIn(clerk);
		String base = "/api/v1/folders/" + documents.getId() + "/children";
		JsonNode usual = get(base).token(token).send().json();
		assertEquals(List.of("Sub", "a.docx", "b.docx", "c.docx"), names(base, token));

		// One there isn't, and another Class's
		for (String stale : new String[] { "p.nosuch", "p." + recipient })
			for (String order : new String[] { "", "&order=asc", "&order=desc" }) {
				ApiResponse response = get(base + "?sort=" + stale + order).token(token).send();
				assertEquals(response.toString(), 200, response.status());
				assertEquals(stale + order, usual, response.json());
			}

		// One the folder offered until its Class was unticked
		assertEquals(List.of("Sub", "b.docx", "a.docx", "c.docx"), names(base + "?sort=p." + number, token));
		CustomProperties.get().edit(number, "Invoice No", null, Optional.of(List.of("Letters")), boss);
		assertEquals(names(base, token), names(base + "?sort=p." + number + "&order=desc", token));
	}

	/** A search folder of every document of the last week */
	private Folder searchFolder() throws Exception {
		return searchFolder(7);
	}

	/** A search folder of every document, changed within the days if there are any */
	private Folder searchFolder(Integer days) throws Exception {
		Folder search = fx.searchFolder(workspace, "Recent");
		SearchFolderRuleDAO.get().save(
				new SearchFolderRule(search.getId(), days, false, SearchFolderRule.Kind.ALL, null, null, List.of()));
		return search;
	}

	@Test
	public void testASearchFoldersRowsCarryProperties() throws Exception {
		String number = invoices();
		String recipient = property("Recipient", PropertyKind.TEXT, null, List.of("Letters"));
		for (Document document : List.of(file("invoice.docx", "Invoices"), file("letter.docx", "Letters"))) {
			text(document, number, "INV-0042");
			text(document, recipient, "Example Ltd");
		}
		file("bare.docx", "Invoices");

		Map<String, JsonNode> rows = rows(searchFolder());

		assertEquals(3, rows.size());
		assertEquals("{\"invoiceno\":\"INV-0042\"}", rows.get("invoice.docx").path("properties").toString());
		assertEquals("{\"recipient\":\"Example Ltd\"}", rows.get("letter.docx").path("properties").toString());
		assertEquals("{}", rows.get("bare.docx").path("properties").toString());
	}

	@Test
	public void testASearchFolderSortsByAProperty() throws Exception {
		String number = invoices();
		PropertyScope.get().set(property("Unused", PropertyKind.TEXT, null, List.of("Letters")), List.of());
		text(file("a.docx", "Invoices"), number, "INV-2");
		text(file("b.docx", "Invoices"), number, "inv-1");
		text(file("c.docx", "Invoices"), number, "INV-3");
		file("none.docx", "Invoices");
		// Hidden, so it sorts as none
		text(file("letter.docx", "Letters"), number, "INV-0");
		String token = signIn(clerk);
		String base = "/api/v1/folders/" + searchFolder().getId() + "/children";
		String sorted = base + "?sort=p." + number;

		assertEquals(List.of("b.docx", "a.docx", "c.docx", "none.docx", "letter.docx"), names(sorted, token));
		assertEquals(List.of("c.docx", "a.docx", "b.docx", "letter.docx", "none.docx"),
				names(sorted + "&order=desc", token));
		assertEquals(List.of("a.docx", "c.docx"), names(sorted + "&class=Invoices&offset=1&limit=2", token));
		// It still ignores the property filters and counts
		assertEquals(names(sorted, token), names(sorted + "&p." + number + "=inv-1", token));
		assertFalse(get(sorted + "&facets=p." + number).token(token).send().json().has("facets"));

		// One no list offers: as with no sort and no order
		List<String> usual = names(base, token);
		for (String stale : new String[] { "p.nosuch", "p.unused" })
			for (String order : new String[] { "", "&order=desc" })
				assertEquals(stale + order, usual, names(base + "?sort=" + stale + order, token));
	}

	/** Gives the document ACL rows of its own: Boss may read it, Clerk's group has a row without READ */
	private void hideDocument(Document d) throws Exception {
		Document current = DocumentDAO.get().findById(d.getId(), true);
		DocumentAccessControlEntry ace = new DocumentAccessControlEntry(boss.getUserGroup().getId());
		ace.grantPermissions(EnumSet.of(Permission.READ, Permission.WRITE, Permission.DOWNLOAD));
		current.addAccessControlEntry(ace);
		DocumentAccessControlEntry noRead = new DocumentAccessControlEntry(clerk.getUserGroup().getId());
		noRead.grantPermissions(EnumSet.of(Permission.DOWNLOAD));
		current.addAccessControlEntry(noRead);
		DocumentHistory history = fx.documentHistory(boss);
		history.setEvent(DocumentEvent.PERMISSION);
		DocumentDAO.get().store(current, history);
		awaitAsyncWork();
	}

	@Test
	public void testAliasIsNotFound() throws Exception {
		Folder target = fx.folder(documents, "Target");
		fx.folder(target, "Inside");
		Folder inMatter = fx.legacyAlias(documents, "Shortcut", target);
		Folder templates = FolderDAO.get().findById(HealdanSettings.get().templatesStoreId());
		Folder outside = fx.legacyAlias(documents, "Elsewhere", templates);
		String token = signIn(boss);

		ApiResponse unknown = get("/api/v1/folders/" + (inMatter.getId() + 1000)).token(token).send();
		for (Folder alias : new Folder[] { inMatter, outside }) {
			ApiResponse view = get("/api/v1/folders/" + alias.getId()).token(token).send();
			assertEquals(view.toString(), 404, view.status());
			assertEquals(unknown.text().replace(Long.toString(inMatter.getId() + 1000), "N"),
					view.text().replace(Long.toString(alias.getId()), "N"));
			ApiResponse children = get("/api/v1/folders/" + alias.getId() + "/children").token(token).send();
			assertEquals(children.toString(), 404, children.status());
		}

		// And the listing of the parent leaves the aliases out
		assertEquals(1, get("/api/v1/folders/" + documents.getId() + "/children").token(token).send().json()
				.path("total").asInt());
	}

	/** A legacy shortcut is no document the API shows, so a list neither lists, counts nor facets it (R43). */
	@Test
	public void testShortcutIsLeftOutOfLists() throws Exception {
		Document target = fx.upload(documents, "memo.docx", "mm", boss);
		Document shortcut = fx.legacyShortcut(DocumentDAO.get().findById(target.getId()), documents);
		awaitAsyncWork();
		String token = signIn(boss);

		JsonNode page = get("/api/v1/folders/" + documents.getId() + "/children?facets=type,author").token(token).send().json();

		assertEquals(page.toString(), 1, page.path("total").asInt());
		assertEquals(1, page.path("documents").asInt());
		assertEquals(1, page.path("items").size());
		assertEquals(Long.parseLong(target.getCustomId()), page.path("items").get(0).path("docNumber").asLong());
		assertEquals(1, page.path("facets").path("type").get(0).path("count").asInt());
		assertEquals(1, page.path("facets").path("author").get(0).path("count").asInt());
		assertEquals(404, get("/api/v1/documents/" + shortcut.getCustomId()).token(token).send().status());
	}

	@Test
	public void testMatterWorkspaceChildren() throws Exception {
		fx.searchFolder(workspace, "Recent");

		JsonNode page = get("/api/v1/folders/" + workspace.getId() + "/children").token(signIn(clerk)).send().json();

		assertEquals(2, page.path("total").asInt());
		assertEquals("Documents", page.path("items").get(0).path("name").textValue());
		assertEquals("Recent", page.path("items").get(1).path("name").textValue());
		assertEquals("searchFolder", page.path("items").get(1).path("kind").textValue());
	}

	@Test
	public void testStoreNotBrowsable() throws Exception {
		ApiResponse response = get("/api/v1/folders/" + store.getId() + "/children").token(signIn(clerk)).send();

		assertEquals(response.toString(), 409, response.status());
		assertEquals("not-browsable", response.code());
		assertEquals("A Store's matters aren't listed here. Search, or use My Matters or Recent Matters.",
				response.json().path("detail").textValue());
		assertFalse(response.text().contains("Demo"));
	}

	@Test
	public void testSearchFolderChildren() throws Exception {
		Folder search = fx.searchFolder(workspace, "Recent");
		SearchFolderRuleDAO.get().save(
				new SearchFolderRule(search.getId(), 7, false, SearchFolderRule.Kind.ALL, null, null, List.of()));
		fx.upload(documents, "a.docx", "aa", boss);
		Document hidden = fx.upload(documents, "b.docx", "bb", boss);
		awaitAsyncWork();

		// Unpublished: the search folder lists it for admins and publishers only
		Document current = DocumentDAO.get().findById(hidden.getId(), true);
		current.setPublished(false);
		DocumentDAO.get().store(current, fx.documentHistory(boss));
		ApiResponse bossSees = get("/api/v1/folders/" + search.getId() + "/children").token(signIn(boss)).send();
		assertEquals(bossSees.toString(), 200, bossSees.status());
		assertEquals(bossSees.text(), 2, bossSees.json().path("total").asInt());

		JsonNode only = get("/api/v1/folders/" + search.getId() + "/children").token(signIn(clerk)).send().json();
		assertEquals(1, only.path("total").asInt());
		assertEquals("a.docx", only.path("items").get(0).path("name").textValue());

		current = DocumentDAO.get().findById(hidden.getId(), true);
		current.setPublished(true);
		DocumentDAO.get().store(current, fx.documentHistory(boss));
		JsonNode page = get("/api/v1/folders/" + search.getId() + "/children").token(signIn(clerk)).send().json();

		assertEquals(2, page.path("total").asInt());
		assertEquals(2, page.path("documents").asInt());
		List<String> names = new ArrayList<>();
		for (JsonNode item : page.path("items")) {
			assertEquals("document", item.path("type").textValue());
			names.add(item.path("name").textValue());
		}
		assertTrue(names.toString(), names.containsAll(List.of("a.docx", "b.docx")));

		// Only folders asked for: none
		assertEquals(0, get("/api/v1/folders/" + search.getId() + "/children?type=folder").token(signIn(clerk)).send()
				.json().path("total").asInt());

		// Sorted, filtered and counted among its own documents
		String base = "/api/v1/folders/" + search.getId() + "/children";
		JsonNode sorted = get(base + "?sort=title&order=desc&facets=type").token(signIn(clerk)).send().json();
		assertEquals("b.docx", sorted.path("items").get(0).path("name").textValue());
		assertEquals("a.docx", sorted.path("items").get(1).path("name").textValue());
		assertEquals("word", sorted.path("facets").path("type").get(0).path("value").textValue());
		assertEquals(2, sorted.path("facets").path("type").get(0).path("count").asInt());
		assertEquals(0, get(base + "?type=pdf").token(signIn(clerk)).send().json().path("total").asInt());
	}

	/** The flag is the rule's, whatever the panel's filters and the page leave of the list */
	@Test
	public void testASearchFolderOverTheLimitSaysMore() throws Exception {
		copies(fx.upload(documents, "first.docx", "aa", boss), 1000);
		String base = "/api/v1/folders/" + searchFolder(null).getId() + "/children";
		String token = signIn(clerk);

		JsonNode page = children(base + "?limit=2&facets=type", token);
		assertEquals(1000, page.path("total").asInt());
		assertEquals(1000, page.path("documents").asInt());
		assertEquals(2, page.path("items").size());
		assertTrue(page.path("more").isBoolean() && page.path("more").booleanValue());
		assertEquals(1000, page.path("facets").path("type").get(0).path("count").asInt());

		for (String narrowed : List.of("?type=pdf", "?offset=999", "?sort=title&order=desc&limit=1")) {
			page = children(base + narrowed, token);
			assertTrue(narrowed, page.path("more").booleanValue());
		}
		assertEquals(0, children(base + "?type=pdf", token).path("total").asInt());
		// The subfolders alone: a search folder has none, and its rule isn't run
		assertFalse(children(base + "?type=folder", token).has("more"));
		// Another folder lists all it has
		JsonNode plain = children("/api/v1/folders/" + documents.getId() + "/children?limit=1", token);
		assertEquals(1001, plain.path("total").asInt());
		assertFalse(plain.has("more"));
	}

	@Test
	public void testASearchFolderUnderTheLimitDoesNot() throws Exception {
		copies(fx.upload(documents, "first.docx", "aa", boss), 999);
		String base = "/api/v1/folders/" + searchFolder(null).getId() + "/children";

		JsonNode page = children(base + "?limit=1", signIn(clerk));

		assertEquals(1000, page.path("total").asInt());
		assertFalse(page.has("more"));
	}

	private JsonNode children(String uri, String token) throws Exception {
		ApiResponse response = get(uri).token(token).send();
		assertEquals(response.toString(), 200, response.status());
		return response.json();
	}

	/** Makes so many copies of the document's row beside it, without its properties */
	private void copies(Document document, int count) throws Exception {
		awaitAsyncWork();
		jdbc().update("""
				insert into ld_document
				select (jsonb_populate_record(d, jsonb_build_object('ld_id', n, 'ld_customid', cast(n as text),
				        'ld_filename', 'copy' || n || '.docx'))).*
				  from ld_document d cross join generate_series(50000001, 50000000 + ?) n
				 where d.ld_id = ?""", count, document.getId());
	}

	@Test
	public void testDocumentWithoutNumberIsLeftOutOfLists() throws Exception {
		Document odd = fx.upload(documents, "odd.docx", "oo", boss);
		fx.upload(documents, "fine.docx", "ff", boss);
		awaitAsyncWork();
		jdbc().update("update ld_document set ld_customid = 'ABC' where ld_id = ?", odd.getId());
		DocumentDAO.get().evict(Document.class, odd.getId());

		ApiResponse response = get("/api/v1/folders/" + documents.getId() + "/children").token(signIn(clerk)).send();

		assertEquals(response.toString(), 200, response.status());
		assertEquals(1, response.json().path("total").asInt());
		assertEquals("fine.docx", response.json().path("items").get(0).path("name").textValue());
	}

	@Test
	public void testChildrenSortedFilteredAndCounted() throws Exception {
		fx.folder(documents, "Sub");
		Document first = fx.upload(documents, "one.pdf", "1", boss);
		Document second = fx.upload(documents, "two.pdf", "2", clerk);
		fx.upload(documents, "three.docx", "3", boss);
		Document hidden = fx.upload(documents, "four.pdf", "4", boss);
		awaitAsyncWork();
		hideDocument(hidden);
		User named = UserDAO.get().findById(clerk.getId());
		named.setFirstName("Clara");
		named.setName("Clerk");
		UserDAO.get().store(named);
		String token = signIn(clerk);
		String base = "/api/v1/folders/" + documents.getId() + "/children";

		ApiResponse response = get(base + "?sort=docNumber&order=desc&type=pdf&facets=type,author").token(token)
				.send();

		assertEquals(response.toString(), 200, response.status());
		JsonNode page = response.json();
		// The PDFs Clerk can read, the newest doc # first; a filter leaves the subfolder out
		assertEquals(2, page.path("total").asInt());
		assertEquals(2, page.path("documents").asInt());
		assertEquals(2, page.path("items").size());
		assertEquals(Long.parseLong(second.getCustomId()), page.path("items").get(0).path("docNumber").asLong());
		assertEquals(Long.parseLong(first.getCustomId()), page.path("items").get(1).path("docNumber").asLong());
		// File Type ignores its own filter, and never counts the PDF Clerk can't read
		JsonNode types = page.path("facets").path("type");
		assertEquals(2, types.size());
		assertEquals("pdf", types.get(0).path("value").textValue());
		assertEquals(2, types.get(0).path("count").asInt());
		assertEquals("word", types.get(1).path("value").textValue());
		assertEquals(1, types.get(1).path("count").asInt());
		// Author applies the type filter, and names each Author
		JsonNode authors = page.path("facets").path("author");
		assertEquals(2, authors.size());
		assertEquals("boss", authors.get(0).path("value").textValue());
		assertEquals("boss boss", authors.get(0).path("displayName").textValue());
		assertEquals("clerk", authors.get(1).path("value").textValue());
		assertEquals("Clara Clerk", authors.get(1).path("displayName").textValue());
		assertEquals(1, authors.get(1).path("count").asInt());
		assertFalse(page.path("facets").has("class"));

		// Client and Matter are named as people read them
		JsonNode labelled = get(base + "?facets=client,matter").token(token).send().json().path("facets");
		assertEquals("998", labelled.path("client").get(0).path("value").textValue());
		assertEquals("998 \u2013 Healdan", labelled.path("client").get(0).path("displayName").textValue());
		assertEquals("998.1", labelled.path("matter").get(0).path("value").textValue());
		assertEquals("998.1 \u2013 Demo", labelled.path("matter").get(0).path("displayName").textValue());

		// Without facets= the answer has none
		JsonNode plain = get(base).token(token).send().json();
		assertFalse(plain.has("facets"));
		assertEquals(4, plain.path("total").asInt());
		assertEquals(3, plain.path("documents").asInt());
		assertEquals("Sub", plain.path("items").get(0).path("name").textValue());

		// Repeated values are alternatives
		assertEquals(3, get(base + "?type=pdf&type=word").token(token).send().json().path("total").asInt());
		assertEquals(1, get(base + "?author=clerk").token(token).send().json().path("total").asInt());
		assertEquals(3, get(base + "?edited=today").token(token).send().json().path("total").asInt());
		assertEquals(0, get(base + "?to=2000-01-01").token(token).send().json().path("total").asInt());

		// The sort is the documents'; the subfolders still come first
		JsonNode byTitle = get(base + "?sort=title&order=desc").token(token).send().json();
		List<String> names = new ArrayList<>();
		for (JsonNode item : byTitle.path("items"))
			names.add(item.path("name").textValue());
		assertEquals(List.of("Sub", "two.pdf", "three.docx", "one.pdf"), names);
	}

	@Test
	public void testChildrenNameTheirAuthors() throws Exception {
		User named = UserDAO.get().findById(clerk.getId());
		named.setFirstName("Clara");
		named.setName("Clerk");
		UserDAO.get().store(named);
		User gone = fx.user("gone");
		User before = UserDAO.get().findById(gone.getId());
		before.setFirstName("Aaron");
		before.setName("Able");
		UserDAO.get().store(before);
		Document byClerk = fx.upload(documents, "a.docx", "a", clerk);
		Document byGone = fx.upload(documents, "b.docx", "b", gone);
		Document byNobody = fx.upload(documents, "c.docx", "c", boss);
		awaitAsyncWork();
		UserDAO.get().delete(gone.getId(), null);
		jdbc().update("delete from ld_document_ext where ld_docid = ? and ld_name = 'author'", byNobody.getId());
		DocumentDAO.get().evict(Document.class, byNobody.getId());
		String token = signIn(clerk);
		String base = "/api/v1/folders/" + documents.getId() + "/children";

		JsonNode items = get(base + "?sort=author").token(token).send().json().path("items");

		// The Author's name; the username kept with the property once the user is gone; null with no Author. The
		// sort goes by what shows, so a former user sorts by the username, and no Author comes last.
		assertEquals(3, items.size());
		assertEquals(Long.parseLong(byClerk.getCustomId()), items.get(0).path("docNumber").asLong());
		assertEquals("clerk", items.get(0).path("author").path("username").textValue());
		assertEquals("Clara Clerk", items.get(0).path("author").path("displayName").textValue());
		assertEquals(Long.parseLong(byGone.getCustomId()), items.get(1).path("docNumber").asLong());
		assertEquals("gone", items.get(1).path("author").path("username").textValue());
		assertEquals("gone", items.get(1).path("author").path("displayName").textValue());
		assertEquals(Long.parseLong(byNobody.getCustomId()), items.get(2).path("docNumber").asLong());
		assertTrue(items.get(2).toString(), items.get(2).has("author"));
		assertTrue(items.get(2).path("author").isNull());

		// A document's own answer says the same
		assertEquals(items.get(0).path("author"),
				get("/api/v1/documents/" + byClerk.getCustomId()).token(token).send().json().path("author"));
	}

	@Test
	public void testVersionSortFollowsTheFileVersion() throws Exception {
		// A was saved up to 1.3; B was filed at 1.0 and its properties edited five times since, which moves CE's
		// version to 1.5 but leaves the file, and the list's Version column, at 1.0
		Document a = fx.upload(documents, "a.docx", "a", clerk);
		Document b = fx.upload(documents, "b.docx", "b", clerk);
		awaitAsyncWork();
		jdbc().update("update ld_document set ld_version = '1.3', ld_fileversion = '1.3' where ld_id = ?", a.getId());
		jdbc().update("update ld_document set ld_version = '1.5', ld_fileversion = '1.0' where ld_id = ?", b.getId());
		DocumentDAO.get().evict(Document.class, a.getId());
		DocumentDAO.get().evict(Document.class, b.getId());
		String token = signIn(clerk);
		String base = "/api/v1/folders/" + documents.getId() + "/children?sort=version&order=";

		List<String> ascending = new ArrayList<>();
		for (JsonNode item : get(base + "asc").token(token).send().json().path("items"))
			ascending.add(item.path("name").textValue() + " " + item.path("fileVersion").textValue());
		assertEquals(List.of("b.docx 1.0", "a.docx 1.3"), ascending);
		List<String> descending = new ArrayList<>();
		for (JsonNode item : get(base + "desc").token(token).send().json().path("items"))
			descending.add(item.path("name").textValue());
		assertEquals(List.of("a.docx", "b.docx"), descending);
	}

	@Test
	public void testEditDateIsWhenTheFileChanged() throws Exception {
		// A was filed in January and the Indexer touched it last; B was filed in February and nothing touched it since
		Document a = fx.upload(documents, "a.docx", "a", clerk);
		Document b = fx.upload(documents, "b.docx", "b", clerk);
		awaitAsyncWork();
		jdbc().update("update ld_document set ld_date = '2026-01-10 09:00:00', ld_lastmodified = '2026-03-01 10:00:00' where ld_id = ?",
				a.getId());
		jdbc().update("update ld_document set ld_date = '2026-02-10 09:00:00', ld_lastmodified = '2026-02-10 09:00:00' where ld_id = ?",
				b.getId());
		DocumentDAO.get().evict(Document.class, a.getId());
		DocumentDAO.get().evict(Document.class, b.getId());
		String token = signIn(clerk);
		String base = "/api/v1/folders/" + documents.getId() + "/children?";

		assertEquals(get(base).token(token).send().toString(), 2, get(base).token(token).send().json().path("total").asInt());
		List<String> ascending = new ArrayList<>();
		ApiResponse sorted = get(base + "sort=edited&order=asc").token(token).send();
		for (JsonNode item : sorted.json().path("items"))
			ascending.add(item.path("name").textValue());
		assertEquals(sorted.toString() + " by the file's date, not the last touch", List.of("a.docx", "b.docx"), ascending);
		List<String> inFebruary = new ArrayList<>();
		for (JsonNode item : get(base + "from=2026-02-01&to=2026-02-28").token(token).send().json().path("items"))
			inFebruary.add(item.path("name").textValue());
		assertEquals("the filter reads it too", List.of("b.docx"), inFebruary);
		assertEquals(0, get(base + "edited=today").token(token).send().json().path("total").asInt());
	}

	@Test
	public void testEditDateFiltersFollowTheZoneGiven() throws Exception {
		// M6 R90: the days are the person's, whose zone the app sends; without one, the server's
		ZoneId server = ZoneId.systemDefault();
		ZoneId far = ZoneMoments.far();
		Instant between = ZoneMoments.onDifferentDays(server, far);
		Instant today = ZoneMoments.todayInOneOnly(server, far);
		Document late = fx.upload(documents, "late.docx", "late", clerk);
		Document recent = fx.upload(documents, "recent.docx", "recent", clerk);
		awaitAsyncWork();
		jdbc().update("update ld_document set ld_date = ? where ld_id = ?", Timestamp.from(between), late.getId());
		jdbc().update("update ld_document set ld_date = ? where ld_id = ?", Timestamp.from(today), recent.getId());
		DocumentDAO.get().evict(Document.class, late.getId());
		DocumentDAO.get().evict(Document.class, recent.getId());
		String token = signIn(clerk);
		String base = "/api/v1/folders/" + documents.getId() + "/children?";
		String here = ZoneMoments.day(between, server);
		String there = ZoneMoments.day(between, far);
		assertNotEquals(here, there);

		// Between: the day it falls on in each zone
		assertEquals(List.of("late.docx"), names(base + "from=" + here + "&to=" + here, token));
		assertEquals(List.of(), names(base + "from=" + here + "&to=" + here + ZoneMoments.param(far), token));
		assertEquals(List.of("late.docx"), names(base + "from=" + there + "&to=" + there + ZoneMoments.param(far), token));
		assertEquals(List.of("late.docx"), names(base + "from=" + here + "&to=" + here + ZoneMoments.param(server), token));

		// Today: what is today in one zone is yesterday in the other
		boolean todayHere = ZoneMoments.today(today, server);
		assertNotEquals(todayHere, ZoneMoments.today(today, far));
		assertEquals(todayHere ? List.of("recent.docx") : List.of(), names(base + "edited=today", token));
		assertEquals(todayHere ? List.of() : List.of("recent.docx"), names(base + "edited=today" + ZoneMoments.param(far), token));
	}

	/** The names in the first page of a folder's children */
	private List<String> names(String query, String token) {
		ApiResponse response = get(query).token(token).send();
		assertEquals(query + ": " + response, 200, response.status());
		List<String> names = new ArrayList<>();
		for (JsonNode item : response.json().path("items"))
			names.add(item.path("name").textValue());
		return names;
	}

	@Test
	public void testAMatterFilterTypedWithSpaces() throws Exception {
		fx.upload(documents, "one.pdf", "1", boss);
		fx.upload(documents, "two.pdf", "2", boss);
		awaitAsyncWork();
		String token = signIn(clerk);
		String base = "/api/v1/folders/" + documents.getId() + "/children?matter=";

		List<Long> plain = docNumbers(get(base + "998.1").token(token).send());
		assertEquals(2, plain.size());
		assertEquals(List.of(), docNumbers(get(base + "998.2").token(token).send()));

		// The API strips a value's spaces before anything compares it, on both databases
		assertEquals(plain, docNumbers(get(base + "%20998.1%20").token(token).send()));
		// and its pattern check refuses a matter with one inside, on either database
		ApiResponse inside = get(base + "998%20.1").token(token).send();
		assertEquals(inside.toString(), 400, inside.status());
		assertEquals("bad-request", inside.code());
	}

	private static List<Long> docNumbers(ApiResponse response) {
		assertEquals(response.toString(), 200, response.status());
		List<Long> numbers = new ArrayList<>();
		for (JsonNode item : response.json().path("items"))
			numbers.add(item.path("docNumber").asLong());
		return numbers;
	}

	@Test
	public void testChildrenRefusals() throws Exception {
		String token = signIn(clerk);
		String base = "/api/v1/folders/" + documents.getId() + "/children";

		for (String query : new String[] { "sort=colour", "sort=docnumber", "sort=p.", "sort=p.Invoice_No",
				"sort=invoiceno", "sort=p.invoiceno&order=up", "order=up", "type=folder&type=pdf",
				"type=folder&author=clerk", "type=folder&facets=type", "type=docx", "edited=week",
				"edited=7d&from=2026-01-01", "from=2026-13-01", "from=2026-06-02&to=2026-06-01", "facets=size",
				"matter=1", "client=x", "author=", "zone=Mars/Olympus", "edited=today&zone=%2B99:00" }) {
			ApiResponse response = get(base + "?" + query).token(token).send();
			assertEquals(query + ": " + response, 400, response.status());
			assertEquals(query, "bad-request", response.code());
		}
	}

	@Test
	public void testChildrenPageAcrossFoldersAndDocuments() throws Exception {
		fx.folder(documents, "b");
		fx.folder(documents, "a");
		for (String name : new String[] { "z.docx", "x.docx", "y.docx" })
			fx.upload(documents, name, name, boss);
		awaitAsyncWork();
		String token = signIn(clerk);
		String base = "/api/v1/folders/" + documents.getId() + "/children?limit=2&offset=";

		List<String> names = new ArrayList<>();
		for (int offset = 0; offset < 6; offset += 2) {
			JsonNode page = get(base + offset).token(token).send().json();
			assertEquals(5, page.path("total").asInt());
			for (JsonNode item : page.path("items"))
				names.add(item.path("name").textValue());
		}
		assertEquals(List.of("a", "b", "x.docx", "y.docx", "z.docx"), names);
		// A page that starts among the folders and ends among the documents
		JsonNode middle = get(base + "1").token(token).send().json();
		assertEquals("b", middle.path("items").get(0).path("name").textValue());
		assertEquals("x.docx", middle.path("items").get(1).path("name").textValue());
	}

	@Test
	public void testPagingEdges() throws Exception {
		for (String name : new String[] { "a", "b", "c", "d" })
			fx.folder(documents, name);
		String token = signIn(clerk);
		String base = "/api/v1/folders/" + documents.getId() + "/children";

		JsonNode beyond = get(base + "?offset=10&limit=2").token(token).send().json();
		assertEquals(0, beyond.path("items").size());
		assertEquals(4, beyond.path("total").asInt());
		assertEquals(0, beyond.path("documents").asInt());

		JsonNode second = get(base + "?offset=1&limit=2").token(token).send().json();
		assertEquals(List.of("b", "c"),
				List.of(second.path("items").get(0).path("name").textValue(),
						second.path("items").get(1).path("name").textValue()));

		ApiResponse big = get(base + "?limit=200").token(token).send();
		assertEquals(big.toString(), 200, big.status());
		assertEquals(4, big.json().path("items").size());

		assertEquals(400, get(base + "?limit=201").token(token).send().status());
		assertEquals(400, get(base + "?limit=0").token(token).send().status());
		assertEquals(400, get(base + "?offset=-1").token(token).send().status());
	}
}
