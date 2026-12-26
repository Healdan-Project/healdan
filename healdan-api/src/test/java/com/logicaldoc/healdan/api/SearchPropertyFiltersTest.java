// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.apache.commons.io.FileUtils;
import org.junit.Before;
import org.junit.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.logicaldoc.core.document.Document;
import com.logicaldoc.core.document.DocumentDAO;
import com.logicaldoc.core.folder.Folder;
import com.logicaldoc.core.folder.FolderDAO;
import com.logicaldoc.core.metadata.Attribute;
import com.logicaldoc.core.metadata.Template;
import com.logicaldoc.core.metadata.TemplateDAO;
import com.logicaldoc.core.searchengine.SearchEngine;
import com.logicaldoc.core.security.Permission;
import com.logicaldoc.core.security.Tenant;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.core.store.FSStore;
import com.logicaldoc.core.store.Store;
import com.logicaldoc.healdan.HealdanConstants;
import com.logicaldoc.healdan.admin.properties.ClassOptions;
import com.logicaldoc.healdan.admin.properties.CustomProperties;
import com.logicaldoc.healdan.profile.ProfileSchema;
import com.logicaldoc.healdan.profile.PropertyKind;
import com.logicaldoc.healdan.profile.PropertyScope;

/**
 * Filtering a search's hits by custom properties, and counting their options (the property search filters design,
 * sections 5.2 and 5.3); and the hits' values and their sort by one (the property columns in mixed lists design,
 * sections 5.2 and 5.3); and the documents their values find (the search box property values design), whose cases are in
 * healdan-core's ValueSearchTest. {@link FolderPropertyFiltersTest} has every case of the parser the two routes share, and
 * {@link SearchResourceTest} the counts over more hits than the window.
 * <p>
 * The word heronapi is in a.docx, b.docx, c.docx and none.docx, of the Class Invoices, whose properties are Ref (a
 * Text), Supplier (a List), Amount, Due, Paid and Approver; and in letter.docx, of the Class Letters, whose property is
 * Recipient. Region, a List, is every Class's.
 */
public class SearchPropertyFiltersTest extends ApiTestCase {

	private static final List<String> ALL = List.of("a.docx", "b.docx", "c.docx", "letter.docx", "none.docx");

	private User boss;

	private Folder documents;

	private String token;

	@Before
	public void createLayout() throws Exception {
		// Ids restart with each test's database, so files and hits of earlier tests would be read unseen
		FileUtils.deleteDirectory(((FSStore) Store.get()).getRoot());
		SearchEngine.get().unlock();
		SearchEngine.get().dropIndex();

		User clerk = fx.user("clerk");
		boss = fx.user("boss", "admin");
		Folder store = fx.store("Client Work");
		fx.grant(store, clerk.getUserGroup(), Permission.READ, Permission.WRITE, Permission.ADD, Permission.DOWNLOAD);
		Folder workspace = FolderDAO.get()
				.findById(fx.matter(fx.client(998, "Healdan"), 1, "Demo", store, "Documents").getFolderId());
		documents = FolderDAO.get().findByName(workspace, "Documents", Tenant.DEFAULT_ID, true).get(0);

		ClassOptions.get().addClass("Invoices", boss);
		ClassOptions.get().addClass("Letters", boss);
		CustomProperties.get().add("Region", PropertyKind.LIST, List.of("North", "South"), null, boss);
		property("Ref", PropertyKind.TEXT);
		CustomProperties.get().add("Supplier", PropertyKind.LIST, List.of("A", "B", "C"), List.of("Invoices"), boss);
		property("Amount", PropertyKind.NUMBER);
		property("Due", PropertyKind.DATE);
		property("Paid", PropertyKind.YES_NO);
		property("Approver", PropertyKind.PERSON);
		CustomProperties.get().add("Recipient", PropertyKind.TEXT, null, List.of("Letters"), boss);

		Document a = file("a.docx", "Invoices");
		Document b = file("b.docx", "Invoices");
		Document c = file("c.docx", "Invoices");
		file("none.docx", "Invoices");
		Document letter = file("letter.docx", "Letters");
		fill(a, "INV-100", "A", 9.5, "2026-03-01T00:00:00Z", 1L, clerk);
		fill(b, "INV-200", "B", 100, "2026-03-02T00:00:00Z", 0L, boss);
		fill(c, "CRN-100", "B", 500, "2026-04-01T00:00:00Z", 1L, clerk);
		text(a, "region", "North");
		text(letter, "region", "North");
		text(letter, "recipient", "Calder Freight");
		// Hidden, as Supplier isn't one of Letters' properties
		text(letter, "supplier", "A");
		token = signIn(clerk);
	}

	@Override
	public void tearDown() throws IOException {
		try {
			awaitAsyncWork();
		} catch (Exception e) {
			// The database goes anyway
		}
		SearchEngine.get().unlock();
		SearchEngine.get().close();
		super.tearDown();
	}

	private void property(String label, PropertyKind kind) throws Exception {
		CustomProperties.get().add(label, kind, null, List.of("Invoices"), boss);
	}

	private Document file(String name, String docClass) throws Exception {
		return file(name, docClass, "Notes on the heronapi");
	}

	/** @param words the words the index has of it, beside its name */
	private Document file(String name, String docClass, String words) throws Exception {
		Document document = fx.upload(documents, name, name, boss);
		awaitAsyncWork();
		text(document, HealdanConstants.ATTR_DOCCLASS, docClass);
		// CE's searches compare the start of publishing with the database's clock, which the test time zone skews
		jdbc().update("update ld_document set ld_startpublishing = ? where ld_id = ?",
				new Timestamp(System.currentTimeMillis() - 24L * 60 * 60 * 1000), document.getId());
		SearchEngine.get().addHit(DocumentDAO.get().findById(document.getId(), true), words);
		return document;
	}

	private Document found(String name) throws Exception {
		return DocumentDAO.get().findByFileNameAndParentFolderId(documents.getId(), name, null, Tenant.DEFAULT_ID, null)
				.get(0);
	}

	private void text(Document document, String name, String value) {
		value(document, name, Attribute.Type.STRING, "ld_stringvalue", value);
	}

	private void fill(Document document, String ref, String supplier, double amount, String due, long paid,
			User approver) {
		text(document, "ref", ref);
		text(document, "supplier", supplier);
		value(document, "amount", Attribute.Type.DOUBLE, "ld_doublevalue", amount);
		value(document, "due", Attribute.Type.DATE, "ld_datevalue", Timestamp.from(Instant.parse(due)));
		value(document, "paid", Attribute.Type.BOOLEAN, "ld_intvalue", paid);
		value(document, "approver", Attribute.Type.USER, "ld_stringvalue", approver.getUsername());
		value(document, "approver", Attribute.Type.USER, "ld_intvalue", approver.getId());
	}

	private JsonNode page(String query) {
		return page("heronapi", query);
	}

	private JsonNode page(String q, String query) {
		ApiResponse response = get("/api/v1/search?q=" + q + "&" + query).token(token).send();
		assertEquals(query + ": " + response, 200, response.status());
		return response.json();
	}

	/** The names of the hits, in their order, after checking that the total says as many */
	private List<String> names(String query) {
		return names("heronapi", query);
	}

	private List<String> names(String q, String query) {
		JsonNode page = page(q, query);
		List<String> names = new ArrayList<>();
		page.path("items").forEach(item -> names.add(item.path("name").textValue()));
		assertEquals(query, names.size(), page.path("total").asInt());
		return names;
	}

	private String refused(String query) {
		ApiResponse response = get("/api/v1/search?" + query).token(token).send();
		assertEquals(query + ": " + response, 400, response.status());
		assertEquals(query, "bad-request", response.code());
		return response.json().path("detail").textValue();
	}

	@Test
	public void testEachFormNarrowsTheHits() {
		Map<String, List<String>> cases = new LinkedHashMap<>();
		cases.put("p.supplier=A", List.of("a.docx"));
		cases.put("p.supplier=A&p.supplier=B", List.of("a.docx", "b.docx", "c.docx"));
		cases.put("p.supplier.none=true", List.of("none.docx"));
		cases.put("p.approver=clerk", List.of("a.docx", "c.docx"));
		cases.put("p.paid=no", List.of("b.docx"));
		cases.put("p.ref=inv", List.of("a.docx", "b.docx"));
		cases.put("p.amount.min=9.6&p.amount.max=100", List.of("b.docx"));
		cases.put("p.due.from=2026-03-02", List.of("b.docx", "c.docx"));
		cases.put("p.due.to=2026-03-02", List.of("a.docx", "b.docx"));
		cases.put("p.ref=100&p.supplier=B&type=word", List.of("c.docx"));
		cases.put("p.supplier=Z", List.of());

		// Best first, the database's order, and both scopes that hold documents: the same hits
		cases.forEach((query, expected) -> {
			assertEquals(query, expected, names("class=Invoices&" + query).stream().sorted().toList());
			assertEquals(query, expected, names("class=Invoices&sort=title&" + query));
			assertEquals(query, expected, names("scope=all&class=Invoices&sort=title&" + query));
			assertEquals(query, List.of(), names("scope=emails&class=Invoices&" + query));
		});
		assertEquals(List.of("c.docx", "b.docx"), names("class=Invoices&sort=title&order=desc&p.supplier=B"));

		// The page is cut from what passes
		JsonNode second = page("class=Invoices&sort=title&p.paid=yes&offset=1&limit=1");
		assertEquals("c.docx", second.path("items").get(0).path("name").textValue());
		assertEquals(2, second.path("total").asInt());
	}

	@Test
	public void testTheClassesTickedDecideWhatFilters() {
		assertEquals(ALL, names("sort=title"));
		// Every Class's needs none ticked
		assertEquals(List.of("a.docx", "letter.docx"), names("sort=title&p.region=North"));
		assertEquals(List.of("letter.docx"), names("sort=title&class=Letters&p.region=North"));

		// Without its Class ticked it's ignored, whatever it holds; so is one never made, alone or beside others
		for (String query : List.of("p.supplier=A", "p.amount.min=abc", "p.gone=x", "p.gone.none=1", "p.=x", "p.Ref=x"))
			assertEquals(query, ALL, names("sort=title&" + query));
		assertEquals(List.of("letter.docx"), names("class=Letters&p.supplier=B&p.ref.none=1"));
		assertEquals(List.of("a.docx"), names("class=Invoices&p.supplier=A&p.gone=x&p.recipient=x"));

		// With both ticked, one Class's property keeps that Class's: the letter's Supplier is hidden
		assertEquals(List.of("a.docx"), names("class=Invoices&class=Letters&p.supplier=A"));
		assertEquals(List.of("letter.docx"), names("class=Invoices&class=Letters&p.recipient=calder"));
	}

	@Test
	public void testRefusalsNameTheirParameter() {
		Map<String, String> cases = new LinkedHashMap<>();
		cases.put("p.supplier.none=1", "p.supplier.none");
		cases.put("p.supplier.min=1", "p.supplier.min");
		cases.put("p.approver=", "p.approver");
		cases.put("p.paid=maybe", "p.paid");
		cases.put("p.amount.min=abc", "p.amount.min");
		cases.put("p.amount.min=5&p.amount.max=4", "p.amount.max");
		cases.put("p.due.from=2026-02-30", "p.due.from");
		cases.put("p.ref=a&p.ref=b", "p.ref");
		cases.put("p.ref=" + "x".repeat(201), "p.ref");
		cases.forEach((query, parameter) -> {
			String detail = refused("q=heronapi&class=Invoices&" + query);
			assertTrue(query + ": " + detail, detail.contains(parameter));
		});
	}

	@Test
	public void testTenPropertiesAtMost() throws Exception {
		StringBuilder ten = new StringBuilder("class=Invoices");
		for (int i = 1; i <= 10; i++) {
			property("Extra" + i, PropertyKind.TEXT);
			ten.append("&p.extra").append(i).append("=x");
		}

		// Those the search doesn't offer aren't counted
		assertEquals(List.of(), names(ten + "&p.gone=x&p.recipient=x"));
		assertTrue(refused("q=heronapi&" + ten + "&p.ref=x").contains("10"));
	}

	@Test
	public void testTheOtherScopesRefuseThem() {
		for (String scope : List.of("folders", "matters", "clients"))
			for (String query : List.of("p.region=North", "p.gone=x", "p.region.none=true", "facets=p.region",
					"facets=p.gone"))
				refused("q=demo&scope=" + scope + "&" + query);
	}

	/** @return the hits, by name */
	private Map<String, JsonNode> rows(String query) {
		Map<String, JsonNode> rows = new HashMap<>();
		page(query).path("items").forEach(item -> rows.put(item.path("name").textValue(), item));
		return rows;
	}

	@Test
	public void testHitsCarryTheirProperties() {
		// By relevance and by a column's order, whatever Classes are ticked
		for (String query : List.of("", "sort=title", "sort=p.amount")) {
			Map<String, JsonNode> rows = rows(query);
			assertEquals(5, rows.size());
			assertEquals(query, "{\"amount\":9.5,\"approver\":{\"username\":\"clerk\",\"displayName\":\"clerk clerk\"},"
					+ "\"due\":\"2026-03-01T00:00:00Z\",\"paid\":true,\"ref\":\"INV-100\",\"region\":\"North\","
					+ "\"supplier\":\"A\"}", rows.get("a.docx").path("properties").toString());
			// Its Supplier is hidden
			assertEquals(query, "{\"recipient\":\"Calder Freight\",\"region\":\"North\"}",
					rows.get("letter.docx").path("properties").toString());
			assertEquals(query, "{}", rows.get("none.docx").path("properties").toString());
		}
	}

	@Test
	public void testEmailsAndAllScopesCarryProperties() throws Exception {
		Document mail = file("note.eml", "Invoices");
		text(mail, "ref", "INV-150");
		file("bare.eml", "Letters");

		Map<String, JsonNode> emails = rows("scope=emails");
		assertEquals(Set.of("note.eml", "bare.eml"), emails.keySet());
		assertEquals("{\"ref\":\"INV-150\"}", emails.get("note.eml").path("properties").toString());
		assertEquals("{}", emails.get("bare.eml").path("properties").toString());
		assertEquals(List.of("note.eml", "bare.eml"), names("scope=emails&sort=p.ref"));

		Map<String, JsonNode> all = rows("scope=all");
		assertEquals("{\"ref\":\"INV-150\"}", all.get("note.eml").path("properties").toString());
		assertEquals("INV-200", all.get("b.docx").path("properties").path("ref").textValue());
		assertEquals(List.of("c.docx", "a.docx", "note.eml", "b.docx"), names("scope=all&sort=p.ref").subList(0, 4));
	}

	@Test
	public void testSortByAProperty() {
		// No Class needs ticking. None and a hidden value come last either way
		assertEquals(List.of("c.docx", "a.docx", "b.docx", "none.docx", "letter.docx"), names("sort=p.ref"));
		assertEquals(List.of("b.docx", "a.docx", "c.docx", "letter.docx", "none.docx"), names("sort=p.ref&order=desc"));
		assertEquals(List.of("a.docx", "b.docx", "c.docx"), names("sort=p.supplier&order=asc").subList(0, 3));
		assertEquals(List.of("c.docx", "b.docx", "a.docx"), names("sort=p.amount&order=desc").subList(0, 3));
		assertEquals("letter.docx", names("sort=p.recipient").get(0));

		// As a search sorted by a built-in column answers, a page at a time
		JsonNode page = page("sort=p.ref&offset=1&limit=2");
		assertEquals("a.docx", page.path("items").get(0).path("name").textValue());
		assertEquals("b.docx", page.path("items").get(1).path("name").textValue());
		assertEquals(5, page.path("total").asInt());
		assertFalse(page.has("totalAtLeast"));
	}

	@Test
	public void testSortByAPropertyWithAFilterAndAClass() {
		assertEquals(List.of("c.docx", "b.docx"), names("class=Invoices&p.supplier=B&sort=p.ref"));
		assertEquals(List.of("a.docx", "b.docx"), names("class=Invoices&p.ref=inv&sort=p.amount"));
		// Each row carries its values, those neither filtered nor sorted by too
		Map<String, JsonNode> rows = rows("class=Invoices&p.supplier=B&sort=p.ref");
		assertEquals(Set.of("b.docx", "c.docx"), rows.keySet());
		assertEquals("{\"amount\":100.0,\"approver\":{\"username\":\"boss\",\"displayName\":\"boss boss\"},"
				+ "\"due\":\"2026-03-02T00:00:00Z\",\"paid\":false,\"ref\":\"INV-200\",\"supplier\":\"B\"}",
				rows.get("b.docx").path("properties").toString());
		assertEquals("{\"amount\":500.0,\"approver\":{\"username\":\"clerk\",\"displayName\":\"clerk clerk\"},"
				+ "\"due\":\"2026-04-01T00:00:00Z\",\"paid\":true,\"ref\":\"CRN-100\",\"supplier\":\"B\"}",
				rows.get("c.docx").path("properties").toString());
		// The sort goes by every property, the filters by the Classes ticked: Letters' own sorts and doesn't filter
		assertEquals(List.of("a.docx"), names("class=Invoices&p.recipient=x&p.supplier=A&sort=p.recipient"));
		assertEquals(List.of("letter.docx"), names("class=Letters&p.supplier=B&sort=p.ref"));

		// The counts are as without the sort
		String counted = "class=Invoices&p.supplier=A&facets=class,p.supplier,p.paid";
		assertEquals(page(counted).path("facets"), page(counted + "&sort=p.ref&order=desc").path("facets"));
	}

	@Test
	public void testSortByAnUnofferedPropertyIsByRelevance() throws Exception {
		property("Unused", PropertyKind.NUMBER);
		PropertyScope.get().set("unused", List.of());
		// As LogicalDOC's editor could make them: hidden, and of a kind Healdan doesn't offer
		Template template = ProfileSchema.get().template();
		for (String name : List.of("secret", "place")) {
			Attribute attribute = new Attribute();
			attribute.setType("secret".equals(name) ? Attribute.Type.STRING : Attribute.Type.FOLDER);
			attribute.setLabel(name);
			attribute.setHidden("secret".equals(name));
			attribute.setPosition(1000);
			template.setAttribute(name, attribute);
		}
		TemplateDAO.get().store(template);
		// a.docx, before c.docx by relevance, has the greater value of each: ascending, a leak puts c.docx first
		Document a = found("a.docx");
		Document c = found("c.docx");
		text(a, "secret", "B");
		text(c, "secret", "A");
		for (Map.Entry<String, Attribute.Type> number : Map.of("unused", Attribute.Type.DOUBLE, "place",
				Attribute.Type.FOLDER).entrySet()) {
			String column = number.getValue() == Attribute.Type.DOUBLE ? "ld_doublevalue" : "ld_intvalue";
			value(a, number.getKey(), number.getValue(), column, 2);
			value(c, number.getKey(), number.getValue(), column, 1);
		}

		// Each is in the profile, with values, and only what keeps it from being offered does so
		Map<String, Attribute> profile = ProfileSchema.get().template().getTemplateAttributes();
		assertTrue(profile.keySet().toString(), profile.keySet().containsAll(List.of("unused", "secret", "place")));
		assertTrue(profile.get("secret").isHidden());
		assertEquals(PropertyKind.TEXT, PropertyKind.of(profile.get("secret")));
		assertEquals(null, PropertyScope.get().classesOf("secret"));
		assertFalse(profile.get("unused").isHidden());
		assertEquals(PropertyKind.NUMBER, PropertyKind.of(profile.get("unused")));
		assertEquals(List.of(), PropertyScope.get().classesOf("unused"));
		assertFalse(profile.get("place").isHidden());
		assertEquals(null, PropertyKind.of(profile.get("place")));
		assertEquals(null, PropertyScope.get().classesOf("place"));
		for (String name : List.of("unused", "secret", "place"))
			assertEquals(name, List.of("c.docx", "a.docx"), jdbc().queryForList("""
					select d.ld_filename from ld_document_ext e join ld_document d on d.ld_id = e.ld_docid
					where e.ld_name = ? and coalesce(e.ld_stringvalue, cast(e.ld_doublevalue as text),
						cast(e.ld_intvalue as text)) is not null
					order by e.ld_stringvalue, e.ld_doublevalue, e.ld_intvalue
					""", String.class, name));
		assertEquals(List.of("a.docx", "c.docx"), names("class=Invoices&p.paid=yes"));

		for (String base : List.of("", "class=Invoices&p.paid=yes&", "scope=all&")) {
			JsonNode usual = page(base);
			for (String sort : List.of("p.gone", "p.unused", "p.secret", "p.place"))
				for (String order : List.of("", "&order=asc", "&order=desc"))
					assertEquals(base + sort + order, usual, page(base + "sort=" + sort + order));
		}
		assertEquals(ALL, names("sort=p.gone&order=desc"));
	}

	@Test
	public void testASortThatIsNoColumnIsRefused() {
		for (String sort : List.of("p.", "p.Supplier", "p.a.b", "nosuch"))
			assertTrue(sort, refused("q=heronapi&sort=" + sort).contains("p.invoiceno"));
		refused("q=heronapi&sort=p.ref&order=up");
	}

	@Test
	public void testOtherScopesRefuseAPropertySort() {
		for (String scope : List.of("folders", "matters", "clients"))
			for (String sort : List.of("p.region", "p.gone"))
				assertTrue(refused("q=demo&scope=" + scope + "&sort=" + sort).contains(sort));
	}

	@Test
	public void testCounts() {
		JsonNode facets = page("class=Invoices&facets=class,p.supplier").path("facets");
		assertEquals("[{\"value\":\"Invoices\",\"count\":4},{\"value\":\"Letters\",\"count\":1}]",
				facets.path("class").toString());
		String suppliers = "{\"p.supplier\":{\"options\":[{\"value\":\"B\",\"count\":2},{\"value\":\"A\",\"count\":1}],"
				+ "\"none\":1}}";
		assertEquals(suppliers, facets.path("properties").toString());
		assertFalse(facets.has("partial"));

		// Every filter but its own, sorted or not; the built-in counts apply it
		for (String sort : List.of("", "&sort=title")) {
			facets = page("class=Invoices&p.supplier=A&facets=class,p.supplier,p.paid" + sort).path("facets");
			assertEquals("[{\"value\":\"Invoices\",\"count\":1}]", facets.path("class").toString());
			assertEquals(suppliers.substring(0, suppliers.length() - 1)
					+ ",\"p.paid\":{\"options\":[{\"value\":\"yes\",\"count\":1}]}}", facets.path("properties").toString());
		}

		// Alone, in the profile's order, a person named
		facets = page("class=Invoices&p.ref=200&facets=p.approver,p.region").path("facets");
		assertEquals("{\"properties\":{\"p.region\":{\"options\":[],\"none\":1},\"p.approver\":{\"options\":["
				+ "{\"value\":\"boss\",\"displayName\":\"boss boss\",\"count\":1}]}}}", facets.toString());

		// No hits, no options
		assertEquals("{\"properties\":{\"p.supplier\":{\"options\":[]}}}",
				page("class=Invoices&p.ref=nosuch&facets=p.supplier").path("facets").toString());

		// A value hidden from its document counts as none
		assertEquals("{\"p.supplier\":{\"options\":[{\"value\":\"B\",\"count\":2},{\"value\":\"A\",\"count\":1}],"
				+ "\"none\":2}}",
				page("class=Invoices&class=Letters&facets=p.supplier").path("facets").path("properties").toString());
	}

	@Test
	public void testFacetsWithNoCountsAreIgnored() {
		// A Text, a Number, a Date, another Class's and one never made
		for (String facets : List.of("p.ref", "p.amount,p.due", "p.recipient", "p.gone"))
			assertFalse(facets, page("class=Invoices&facets=" + facets).has("facets"));
		assertFalse(page("facets=p.supplier").has("facets"));
		assertFalse(page("class=Invoices&facets=type,p.ref,p.gone").path("facets").has("properties"));
		refused("q=heronapi&facets=nosuch");
		refused("q=heronapi&facets=p.Supplier");
	}

	@Test
	public void testAValueFindsItsDocument() throws Exception {
		Document mail = file("note.eml", "Invoices");
		text(mail, "ref", "INV-150");
		text(found("none.docx"), HealdanConstants.ATTR_COMMENTS, "Waiting for remittance");

		// A Text's part, a List's option, a Number and the Comments
		Map<String, String> cases = new LinkedHashMap<>();
		cases.put("inv-200", "b.docx");
		cases.put("freight%20CALDER", "letter.docx");
		cases.put("9.50", "a.docx");
		cases.put("remittance", "none.docx");
		cases.forEach((q, name) -> {
			assertEquals(q, List.of(name), names(q, "scope=documents"));
			assertEquals(q, List.of(name), names(q, "scope=all"));
			assertEquals(q, List.of(), names(q, "scope=emails"));
		});
		assertEquals(List.of("a.docx", "letter.docx"), names("north", "sort=title"));

		// An email's
		assertEquals(List.of(), names("INV-150", "scope=documents"));
		assertEquals(List.of("note.eml"), names("INV-150", "scope=emails"));
		assertEquals(List.of("note.eml"), names("INV-150", "scope=all"));
	}

	@Test
	public void testAValueWithOneSlash() throws Exception {
		text(found("none.docx"), "ref", "2026/041");
		for (String scope : List.of("documents", "all"))
			for (String q : List.of("2026/041", "2026%2F041", "%222026/041%22"))
				assertEquals(scope + " " + q, List.of("none.docx"), names(q, "scope=" + scope));
		assertEquals(List.of(), names("2026/041", "scope=emails"));
	}

	@Test
	public void testAHiddenValueFindsNothing() throws Exception {
		// Ref isn't one of Letters' properties
		text(found("letter.docx"), "ref", "ZEPHYR-7");
		for (String scope : List.of("documents", "emails", "all"))
			assertEquals(scope, List.of(), names("zephyr-7", "scope=" + scope));

		text(found("none.docx"), "ref", "ZEPHYR-7");
		assertEquals(List.of("none.docx"), names("zephyr-7", "scope=documents"));
	}

	@Test
	public void testFiltersAndCountsTakeTheHitsAValueFinds() {
		// Newest first: c.docx and a.docx by their Ref, b.docx by its Amount
		assertEquals(List.of("c.docx", "b.docx", "a.docx"), names("100", ""));

		assertEquals(List.of("c.docx", "b.docx"), names("100", "class=Invoices&p.supplier=B"));
		assertEquals(List.of("a.docx"), names("100", "class=Invoices&p.supplier=A"));
		for (String sort : List.of("", "&sort=title")) {
			JsonNode facets = page("100", "class=Invoices&p.supplier=A&facets=class,p.supplier,p.paid" + sort)
					.path("facets");
			assertEquals("[{\"value\":\"Invoices\",\"count\":1}]", facets.path("class").toString());
			assertEquals("{\"p.supplier\":{\"options\":[{\"value\":\"B\",\"count\":2},{\"value\":\"A\",\"count\":1}]},"
					+ "\"p.paid\":{\"options\":[{\"value\":\"yes\",\"count\":1}]}}",
					facets.path("properties").toString());
			assertFalse(facets.has("partial"));
		}
	}

	@Test
	public void testAPropertySortOrdersTheHitsAValueFindsWithTheRest() throws Exception {
		Document bill = file("bill.docx", "Invoices", "Quarterly note");
		text(bill, "ref", "HERONAPI-7");
		value(bill, "amount", Attribute.Type.DOUBLE, "ld_doublevalue", 50);

		// After the index's own, unless sorted
		List<String> usual = names("");
		assertEquals(6, usual.size());
		assertEquals("bill.docx", usual.get(5));
		assertEquals(List.of("a.docx", "bill.docx", "b.docx", "c.docx"), names("sort=p.amount").subList(0, 4));
		assertEquals(List.of("c.docx", "b.docx", "bill.docx", "a.docx"),
				names("sort=p.amount&order=desc").subList(0, 4));
	}

	@Test
	public void testTheOtherScopesFindNothingByAValue() throws Exception {
		Map<String, JsonNode> before = new LinkedHashMap<>();
		for (String scope : List.of("folders", "matters", "clients")) {
			String q = "folders".equals(scope) ? "documents" : "matters".equals(scope) ? "demo" : "healdan";
			before.put("q=" + q + "&scope=" + scope, page(q, "scope=" + scope));
			assertFalse(scope, before.get("q=" + q + "&scope=" + scope).path("items").isEmpty());
			assertTrue(scope, page("inv-200", "scope=" + scope).path("items").isEmpty());
		}

		text(found("letter.docx"), "recipient", "Demo Healdan Documents");
		assertEquals(List.of("letter.docx"), names("demo%20healdan%20documents", ""));
		before.forEach((query, page) -> assertEquals(query, page, get("/api/v1/search?" + query).token(token).send()
				.json()));
	}
}
