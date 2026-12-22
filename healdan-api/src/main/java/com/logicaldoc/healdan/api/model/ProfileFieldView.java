// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api.model;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * One property of a document, or of the form for filing a new one (spec
 * section 6.7).
 *
 * @param name the attribute's name, as {@code PATCH} names it
 * @param label what to show
 * @param type {@code string}, {@code integer}, {@code decimal}, {@code date},
 *        {@code boolean}, {@code user}, {@code folder} or {@code document}
 * @param required whether it must have a value
 * @param editable false for client, matter, the email fields and read-only
 *        properties; for a document's, false for every property when the
 *        caller may not change them
 * @param value a string, number or boolean; a {@link UserRef} for a user; an
 *        ISO 8601 timestamp for a date; a folder's id; a document's doc #;
 *        null when there is none
 * @param source {@code inherited}, {@code local} or {@code default}; null
 *        when there is no value
 * @param inheritedFrom the folder an inherited value comes from, or null
 * @param overrides for a {@code local} value, the folder whose value it takes
 *        the place of, which the property would inherit if the document's
 *        own value went; null when no folder would supply one, for every
 *        other source, and in the filing form
 * @param options the values to pick from, or null when the property isn't
 *        picked from a list
 * @param classes the Classes a custom property applies to, empty for none;
 *        null for a built-in property and for one that applies to every
 *        Class. One that doesn't apply to the document's Class has no value
 *        here, whatever the document keeps
 */
public record ProfileFieldView(String name, String label, String type, boolean required, boolean editable,
		Object value, String source, FolderRef inheritedFrom, FolderRef overrides, List<OptionView> options,
		@JsonInclude(JsonInclude.Include.ALWAYS) List<String> classes) {
}
