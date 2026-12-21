// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api;

import static org.junit.Assert.assertEquals;

import java.util.ArrayList;
import java.util.List;

import org.junit.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.logicaldoc.healdan.admin.properties.ClassColumns;

import io.swagger.v3.core.util.Yaml;

/**
 * The column ids the user API, the admin API and the server know are one list (columns-by-Class design call C8).
 */
public class ListColumnContractTest {

	private static List<String> ids(String yaml) throws Exception {
		JsonNode values = Yaml.mapper().readTree(yaml).path("components").path("schemas").path("ListColumn")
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
}
