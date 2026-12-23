// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api;

import static org.junit.Assert.assertEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

import org.junit.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.logicaldoc.healdan.admin.properties.ClassColumns;
import com.logicaldoc.healdan.profile.PropertyScope;

import io.swagger.v3.core.util.Yaml;

/**
 * The built-in column ids the user API, the admin API and the server know are one list (columns-by-Class design call C8).
 */
public class ListColumnContractTest {

	private static List<String> ids(String yaml) throws Exception {
		JsonNode values = Yaml.mapper().readTree(yaml).path("components").path("schemas").path("BuiltInListColumn")
				.path("enum");
		List<String> ids = new ArrayList<>();
		values.forEach(v -> ids.add(v.textValue()));
		return ids;
	}

	@Test
	public void testTheColumnIdsAgree() throws Exception {
		List<String> user = ids(Contract.openApi());

		assertEquals(17, user.size());
		assertEquals(user, ids(Contract.openApiAdmin()));
		assertEquals(user, ClassColumns.IDS);
	}

	/** Both files say whether a property's column is a List, whose type is a Text's */
	@Test
	public void testAPropertysColumnSaysWhetherItIsAList() throws Exception {
		for (String yaml : List.of(Contract.openApi(), Contract.openApiAdmin())) {
			JsonNode column = Yaml.mapper().readTree(yaml).path("components").path("schemas").path("PropertyColumn");
			assertEquals("boolean", column.path("properties").path("list").path("type").textValue());
			assertEquals("[\"id\",\"label\",\"type\",\"list\"]", column.path("required").toString());
			// The Classes it's limited to are there only when it is
			assertEquals("array", column.at("/properties/classes/type").textValue());
		}
	}

	/** A column is a built-in one or a property's, whose pattern takes what the server does */
	@Test
	public void testAColumnIsBuiltInOrAPropertys() throws Exception {
		for (String yaml : List.of(Contract.openApi(), Contract.openApiAdmin())) {
			JsonNode schemas = Yaml.mapper().readTree(yaml).path("components").path("schemas");
			JsonNode either = schemas.path("ListColumn").path("oneOf");
			assertEquals(2, either.size());
			assertEquals("#/components/schemas/BuiltInListColumn", either.get(0).path("$ref").textValue());
			String pattern = either.get(1).path("pattern").textValue();
			assertEquals(pattern, schemas.at("/PropertyColumn/properties/id/pattern").textValue());
			for (String id : List.of("p.invoiceno2", "p.", "title", "p.Invoice", "p.invoice_no", "p.fee "))
				assertEquals(id, PropertyScope.isColumnId(id), Pattern.compile(pattern).matcher(id).find());
		}
	}
}
