// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api.model;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * How many documents each option of a custom property's filter would leave
 * (the property filters design, section 5.4).
 *
 * @param options its values with documents, most first, then by value
 * @param none how many documents have no value, or one hidden from them; null,
 *        which leaves it out, for none
 */
public record PropertyFacetView(List<Option> options, @JsonInclude(JsonInclude.Include.NON_NULL) Long none) {

	/**
	 * One value to filter by
	 *
	 * @param value what the property's parameter takes: a List's option, a
	 *        username, {@code yes} or {@code no}
	 * @param displayName a person's name, to show; the username when the
	 *        person is no longer a user. Left out for another kind
	 * @param count how many documents it would leave
	 */
	public record Option(String value, @JsonInclude(JsonInclude.Include.NON_NULL) String displayName, long count) {
	}
}
