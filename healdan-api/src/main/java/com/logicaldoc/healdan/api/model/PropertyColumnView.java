// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api.model;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * A custom property a folder's list can show as a column (the properties-by-Class design, section 5.5), or a search can
 * filter by (the property search filters design, section 5.1)
 *
 * @param id the column's id, {@code p.} and the property's internal name
 * @param label the name people see
 * @param type {@code string} (a List's too), {@code integer}, {@code decimal}, {@code date}, {@code boolean} or
 *        {@code user}, as {@link ProfileFieldView#type}
 * @param list whether it's a List, whose {@code type} is a Text's
 * @param classes the Classes it's limited to; null, which leaves it out, when it applies to every Class, and always in
 *        a folder's answer and the admin API's
 */
public record PropertyColumnView(String id, String label, String type, boolean list,
		@JsonInclude(JsonInclude.Include.NON_NULL) List<String> classes) {
}
