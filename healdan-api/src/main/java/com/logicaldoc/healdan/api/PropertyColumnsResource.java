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
 * can draw its filters and check an address before it searches; or, with {@code all}, every one a list whose documents
 * come from anywhere shows as a column and sorts by (the property columns in mixed lists design, section 5.1). Any
 * signed-in caller may ask.
 */
@Component
@Path("/v1/properties/columns")
@Produces(MediaType.APPLICATION_JSON)
public class PropertyColumnsResource {

	/**
	 * @param docClass the Classes ticked, as {@code GET /v1/search} takes them; none for the properties of every Class
	 *        alone
	 * @param all {@code true} for the properties of every Class together, which takes no {@code docClass};
	 *        {@code false} is as leaving it out. A list, so that one given twice is refused
	 * @return the properties the search offers with that Class filter, or every one
	 * @throws ApiProblem {@code 400 bad-request}, for any other {@code all}, one with a Class, and a blank Class
	 */
	@GET
	public PropertyColumnsView columns(@QueryParam("class") List<String> docClass,
			@QueryParam("all") List<String> all) {
		if (all != null && !all.isEmpty()) {
			if (all.size() > 1 || !List.of("true", "false").contains(all.get(0)))
				throw ApiProblem.badRequest("Give all once, as true or false, not %s.".formatted(String.join(", ", all)));
			if ("true".equals(all.get(0))) {
				if (docClass != null && !docClass.isEmpty())
					throw ApiProblem.badRequest("Give all=true, or class, not both.");
				return ApiViews.offeredColumns(PropertyScope.get().allOffered());
			}
		}
		return ApiViews.offeredColumns(PropertyScope.get().offeredFor(Filters.values(docClass, "class")));
	}
}
