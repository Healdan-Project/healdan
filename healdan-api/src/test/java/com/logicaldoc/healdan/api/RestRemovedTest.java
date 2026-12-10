// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.apache.cxf.Bus;
import org.apache.cxf.endpoint.ServerRegistry;
import org.apache.cxf.jaxrs.JAXRSServerFactoryBean;
import org.junit.Test;

import com.logicaldoc.util.spring.Context;

/**
 * With LogicalDOC's REST service removed (healdan-core's RestRemover, Admin app Stage 2 spec section 9.1), the API,
 * which runs its own JAX-RS server on its own bus and no Spring bean of a REST server's type, still answers.
 */
public class RestRemovedTest extends ApiTestCase {

	@Test
	public void testTheApiStillAnswers() {
		assertEquals(0, Context.get().getBeansOfType(JAXRSServerFactoryBean.class).size());
		assertTrue(Context.get(Bus.class).getExtension(ServerRegistry.class).getServers().isEmpty());

		ApiResponse response = get("/api/v1/server").send();

		assertEquals(response.toString(), 200, response.status());
		assertEquals("Healdan", response.json().path("product").textValue());
	}
}
