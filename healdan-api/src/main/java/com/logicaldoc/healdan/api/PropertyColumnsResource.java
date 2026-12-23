// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api;

import java.util.List;

import org.springframework.stereotype.Component;

import com.logicaldoc.healdan.api.model.PropertyColumnsView;
import com.logicaldoc.healdan.profile.PropertyScope;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;

/**
 * The custom properties a search filters by and counts (the property search filters design, section 5.1), so that an app
 * can draw its filters and check an address before it searches. Any signed-in caller may ask.
 */
@Component
@Path("/v1/properties/columns")
@Produces(MediaType.APPLICATION_JSON)
public class PropertyColumnsResource {

	/**
	 * @param docClass the Classes ticked, as {@code GET /v1/search} takes them; none for the properties of every Class
	 *        alone
	 * @return the properties the search offers with that Class filter
	 */
	@GET
	public PropertyColumnsView columns(@QueryParam("class") List<String> docClass) {
		return ApiViews.offeredColumns(PropertyScope.get().offeredFor(Filters.values(docClass, "class")));
	}
}
