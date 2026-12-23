// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api.model;

import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * The columns a folder's list shows (the columns-by-Class design, section 5.2)
 *
 * @param docClass the folder's Class, with the Default Class where its own is
 *        blank; null for a Store and a search folder
 * @param columns that Class's column ids, in order; null when it has no layout
 *        of its own, and the app shows the firm's default
 */
@JsonInclude(JsonInclude.Include.ALWAYS)
public record ListColumnsView(String docClass, List<String> columns) {
}
