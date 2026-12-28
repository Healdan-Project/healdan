// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.List;

import org.junit.Before;
import org.junit.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.healdan.admin.properties.ClassOptions;
import com.logicaldoc.healdan.admin.properties.CustomProperties;
import com.logicaldoc.healdan.profile.ProfileSchema;
import com.logicaldoc.healdan.profile.PropertyKind;
import com.logicaldoc.healdan.profile.PropertyScope;

/**
 * {@code GET /v1/properties/columns}: the custom properties a search offers for the Classes ticked (the property search
 * filters design, section 5.1).
 */
public class PropertyColumnsResourceTest extends ApiTestCase {

	private User boss;

	private String token;

	@Before
	public void createUsers() throws Exception {
		boss = fx.user("boss", "admin");
		token = signIn(fx.user("clerk"));
		ClassOptions.get().addClass("Invoices", boss);
		ClassOptions.get().addClass("Letters", boss);
	}

	private void property(String label, PropertyKind kind, List<String> classes) throws Exception {
		CustomProperties.get().add(label, kind, kind == PropertyKind.LIST ? List.of("A", "B") : null, classes, boss);
	}

	private void properties() throws Exception {
		property("Region", PropertyKind.LIST, null);
		property("Amount", PropertyKind.NUMBER, List.of("Invoices"));
		property("Recipient", PropertyKind.TEXT, List.of("Letters"));
		property("Sent To", PropertyKind.PERSON, List.of("Letters", "Invoices"));
	}

	private JsonNode columns(String query) {
		ApiResponse response = get("/api/v1/properties/columns" + query).token(token).send();
		assertEquals(query + ": " + response, 200, response.status());
		return response.json();
	}

	private static List<String> ids(JsonNode answer) {
		List<String> ids = new ArrayList<>();
		answer.path("columns").forEach(column -> ids.add(column.path("id").textValue()));
		return ids;
	}

	@Test
	public void testTheClassesDecideWhatIsOffered() throws Exception {
		properties();

		assertEquals("{\"columns\":[{\"id\":\"p.region\",\"label\":\"Region\",\"type\":\"string\",\"list\":true}],"
				+ "\"limited\":true}", columns("").toString());
		assertEquals("{\"columns\":[{\"id\":\"p.region\",\"label\":\"Region\",\"type\":\"string\",\"list\":true},"
				+ "{\"id\":\"p.amount\",\"label\":\"Amount\",\"type\":\"decimal\",\"list\":false,"
				+ "\"classes\":[\"Invoices\"]},"
				+ "{\"id\":\"p.sentto\",\"label\":\"Sent To\",\"type\":\"user\",\"list\":false,"
				+ "\"classes\":[\"Invoices\",\"Letters\"]}],\"limited\":true}", columns("?class=Invoices").toString());
		assertEquals(List.of("p.region", "p.amount", "p.recipient", "p.sentto"),
				ids(columns("?class=Letters&class=Invoices")));
		// Trimmed, as the Class filter's values are; one that doesn't exist offers nothing of its own
		assertEquals(List.of("p.region", "p.recipient", "p.sentto"), ids(columns("?class=%20Letters%20&class=Gone")));
	}

	@Test
	public void testLimitedSaysWhetherAClassCouldAddAny() throws Exception {
		assertEquals("{\"columns\":[],\"limited\":false}", columns("").toString());

		property("Region", PropertyKind.LIST, null);
		assertFalse(columns("").path("limited").booleanValue());
		assertFalse(columns("?class=Invoices").path("limited").booleanValue());

		property("Amount", PropertyKind.NUMBER, List.of("Invoices"));
		// Whatever was given, even a Class it doesn't apply to
		for (String query : List.of("", "?class=Letters", "?class=Invoices"))
			assertTrue(query, columns(query).path("limited").booleanValue());
	}

	/** Only a search folder's rule names one, from an admin route of its own */
	@Test
	public void testNoBuiltInPropertyIsAColumn() throws Exception {
		properties();
		for (String query : List.of("", "?all=true", "?class=Letters"))
			for (String id : ids(columns(query)))
				assertFalse(id, ProfileSchema.get().isBuiltIn(id.substring(2)));
	}

	@Test
	public void testAFoldersAnswerHasNoClasses() throws Exception {
		properties();
		long folder = fx.matter(fx.client(998, "Healdan"), 1, "Demo", fx.store("Client Work"), "Documents")
				.getFolderId();

		JsonNode columns = get("/api/v1/folders/" + folder).token(signIn(boss)).send().json().path("propertyColumns");

		assertEquals("[{\"id\":\"p.region\",\"label\":\"Region\",\"type\":\"string\",\"list\":true}]",
				columns.toString());
	}

	@Test
	public void testAllListsEveryProperty() throws Exception {
		assertEquals("{\"columns\":[],\"limited\":false}", columns("?all=true").toString());

		properties();
		// Of No Class, so no document shows it
		property("Unused", PropertyKind.TEXT, List.of("Letters"));
		PropertyScope.get().set("unused", List.of());

		assertEquals("{\"columns\":[{\"id\":\"p.region\",\"label\":\"Region\",\"type\":\"string\",\"list\":true},"
				+ "{\"id\":\"p.amount\",\"label\":\"Amount\",\"type\":\"decimal\",\"list\":false,"
				+ "\"classes\":[\"Invoices\"]},"
				+ "{\"id\":\"p.recipient\",\"label\":\"Recipient\",\"type\":\"string\",\"list\":false,"
				+ "\"classes\":[\"Letters\"]},"
				+ "{\"id\":\"p.sentto\",\"label\":\"Sent To\",\"type\":\"user\",\"list\":false,"
				+ "\"classes\":[\"Invoices\",\"Letters\"]}],\"limited\":false}", columns("?all=true").toString());
	}

	private void refusedNamingAll(String query) {
		ApiResponse response = get("/api/v1/properties/columns" + query).token(token).send();
		assertEquals(query + ": " + response, 400, response.status());
		assertEquals("bad-request", response.code());
		String detail = response.json().path("detail").textValue();
		assertTrue(query + ": " + detail, detail.matches("(?s).*\\ball\\b.*"));
	}

	@Test
	public void testAllWithAClassIsRefused() {
		for (String query : List.of("?all=true&class=Invoices", "?class=Gone&all=true", "?all=true&class="))
			refusedNamingAll(query);
	}

	@Test
	public void testAllMustBeTrueOrFalse() {
		for (String query : List.of("?all=", "?all=1", "?all=yes", "?all=TRUE", "?all=%20true", "?all=1&class=Invoices",
				"?all=false&all=true"))
			refusedNamingAll(query);
	}

	@Test
	public void testAllFalseIsAsWithout() throws Exception {
		properties();

		assertEquals(columns(""), columns("?all=false"));
		assertEquals(columns("?class=Invoices"), columns("?all=false&class=Invoices"));
		assertEquals(400, get("/api/v1/properties/columns?all=false&class=").token(token).send().status());
	}

	@Test
	public void testWhatIsRefused() {
		assertEquals(401, get("/api/v1/properties/columns").send().status());
		for (String query : List.of("?class=", "?class=%20", "?class=Invoices&class=")) {
			ApiResponse response = get("/api/v1/properties/columns" + query).token(token).send();
			assertEquals(query + ": " + response, 400, response.status());
			assertEquals("bad-request", response.code());
			assertTrue(response.json().path("detail").textValue().contains("class"));
		}
	}
}
