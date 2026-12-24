// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertThrows;

import java.nio.charset.StandardCharsets;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import org.junit.Test;

/**
 * The contract check itself refuses a response {@code openapi.yaml} doesn't
 * allow, so a passing API test means something.
 */
public class ContractTest {

	private static final String GOOD = """
			{"product": "Healdan", "version": "9.3.1", "apiVersion": "v1",
			 "labels": {"matter": "Matter", "matters": "Matters"}, "signIn": ["password"],
			 "providers": [], "passwordLabel": "Sign In with a Password", "secureAddress": null,
			 "forgotPassword": false, "restartNeeded": false}""";

	private static ApiResponse json(int status, String body) {
		return new ApiResponse(status, Map.of("Content-Type", List.of("application/json")),
				body.getBytes(StandardCharsets.UTF_8));
	}

	@Test
	public void testGoodResponsePasses() {
		Contract.check("GET", "/api/v1/server", json(200, GOOD));
	}

	@Test
	public void testBadResponsesFail() {
		assertThrows(AssertionError.class, () -> Contract.check("GET", "/api/v1/server",
				json(200, GOOD.replace("\"signIn\"", "\"colour\": \"red\", \"signIn\""))));
		assertThrows(AssertionError.class, () -> Contract.check("GET", "/api/v1/server",
				json(200, GOOD.replace("\"Healdan\"", "\"LogicalDOC\""))));
		assertThrows(AssertionError.class, () -> Contract.check("GET", "/api/v1/server",
				json(200, GOOD.replace("\"version\": \"9.3.1\", ", ""))));
	}

	@Test
	public void testPagesAreClosed() {
		String hit = "{\"id\": 4, \"username\": \"clerk\", \"name\": \"Carla Lerner\"}";
		String page = "{\"items\": [%s], \"offset\": 0, \"limit\": 1, \"total\": 1%s}";

		Contract.check("GET", "/api/v1/users", json(200, page.formatted(hit, "")));
		assertThrows(AssertionError.class,
				() -> Contract.check("GET", "/api/v1/users", json(200, page.formatted(hit, ", \"more\": true"))));
		assertThrows(AssertionError.class, () -> Contract.check("GET", "/api/v1/users",
				json(200, page.formatted(hit.replace("}", ", \"email\": null}"), ""))));
		assertThrows(AssertionError.class, () -> Contract.check("GET", "/api/v1/users",
				json(200, page.formatted(hit, "").replace(", \"total\": 1", ""))));
	}

	/** A property's Classes are left out when it applies to every Class, never null or empty */
	@Test
	public void testTheColumnsASearchOffers() {
		String path = "/api/v1/properties/columns";
		String answer = """
				{"columns": [{"id": "p.supplier", "label": "Supplier", "type": "string", "list": true%s}],
				 "limited": true}""";

		Contract.check("GET", path, json(200, answer.formatted("")));
		Contract.check("GET", path, json(200, answer.formatted(", \"classes\": [\"Invoices\"]")));
		assertThrows(AssertionError.class,
				() -> Contract.check("GET", path, json(200, answer.formatted(", \"classes\": null"))));
		assertThrows(AssertionError.class,
				() -> Contract.check("GET", path, json(200, answer.formatted(", \"classes\": []"))));
		assertThrows(AssertionError.class, () -> Contract.check("GET", path, json(200, "{\"columns\": []}")));
		assertThrows(AssertionError.class, () -> Contract.check("GET", path, json(200, "{\"limited\": false}")));
	}

	/** A search folder's list says there are more, or says nothing */
	@Test
	public void testMoreIsTrueOrLeftOut() {
		String path = "/api/v1/folders/5/children";
		String page = "{\"items\": [], \"offset\": 0, \"limit\": 1, \"total\": 0, \"documents\": 0%s}";

		Contract.check("GET", path, json(200, page.formatted("")));
		Contract.check("GET", path, json(200, page.formatted(", \"more\": true")));
		for (String wrong : List.of("false", "null", "1"))
			assertThrows(AssertionError.class,
					() -> Contract.check("GET", path, json(200, page.formatted(", \"more\": " + wrong))));
	}

	/** An answer's rule has all its members, and each condition what draws it */
	@Test
	public void testASearchFoldersRule() {
		String path = "/api/v1/admin/search-folders/5";
		String answer = """
				{"id": 5, "name": "Unpaid", "rule": {"days": null, "onlyMine": false, "kind": "all", "docClass": null,
				 "docSubclass": null, "conditions": [%s]}}""";
		String condition = """
				{"property": "p.approver", "label": "Approver", "type": "user", "list": false, "values": ["alee"],
				 "people": [{"username": "alee", "displayName": "Ann Lee"}]}""";

		Contract.check("GET", path, json(200, answer.formatted("")));
		Contract.check("GET", path, json(200, answer.formatted(condition)));
		for (String wrong : List.of(answer.formatted("").replace(", \"conditions\": []", ""),
				answer.formatted("").replace("\"days\": null, ", ""), answer.formatted("").replace("\"days\": null", "\"days\": 0"),
				answer.formatted(condition.replace("\"label\": \"Approver\", ", "")),
				answer.formatted(condition.replace("p.approver", "approver")),
				answer.formatted(String.join(",", Collections.nCopies(11, condition)))))
			assertThrows(wrong, AssertionError.class, () -> Contract.check("GET", path, json(200, wrong)));
	}

	@Test
	public void testProblemsOnDescribedRoutesMustAgreeWithTheirStatusAndCode() {
		String problem = """
				{"type": "https://healdan.com/problems/not-found", "title": "Not found",
				 "status": %d, "detail": "No such document", "code": "not-found"}""";
		ApiResponse good = new ApiResponse(404, Map.of("Content-Type", List.of("application/problem+json")),
				problem.formatted(404).getBytes(StandardCharsets.UTF_8));
		Contract.check("GET", "/api/v1/documents/1/versions", good);

		ApiResponse wrongStatus = new ApiResponse(404, Map.of("Content-Type", List.of("application/problem+json")),
				problem.formatted(400).getBytes(StandardCharsets.UTF_8));
		assertThrows(AssertionError.class, () -> Contract.check("GET", "/api/v1/documents/1/versions", wrongStatus));

		ApiResponse wrongType = new ApiResponse(404, Map.of("Content-Type", List.of("application/problem+json")),
				problem.formatted(404).replace("problems/not-found", "problems/gone").getBytes(StandardCharsets.UTF_8));
		assertThrows(AssertionError.class, () -> Contract.check("GET", "/api/v1/documents/1/versions", wrongType));
	}

	@Test
	public void testUndescribedRoutesMustRefuse() {
		assertThrows(AssertionError.class, () -> Contract.check("GET", "/api/v1/nowhere", json(200, "{}")));
		assertThrows(AssertionError.class, () -> Contract.check("GET", "/api/v1/admin/nowhere", json(200, "{}")));
	}

	// The admin API's paths are checked against its own file (Admin app spec section 9.2)
	@Test
	public void testTheAdminFileForTheAdminPaths() {
		assertEquals(Contract.OPENAPI_ADMIN, Contract.file("/api/v1/admin/dashboard"));
		assertEquals(Contract.OPENAPI_ADMIN, Contract.file("/api/v1/admin/test/ping"));
		assertEquals(Contract.OPENAPI_ADMIN, Contract.file("/api/v1/admin"));
		assertEquals(Contract.OPENAPI, Contract.file("/api/v1/administrators"));
		assertEquals(Contract.OPENAPI, Contract.file("/api/v1/server"));

		// openapi.yaml's routes aren't the admin file's
		Contract.check("GET", "/api/v1/server", json(200, GOOD));
		assertThrows(AssertionError.class, () -> Contract.check("GET", "/api/v1/admin/server", json(200, GOOD)));
	}
}
