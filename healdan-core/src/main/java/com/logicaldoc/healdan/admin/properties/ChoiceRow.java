// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.properties;

/**
 * A List property's choice, as its Edit dialog shows it.
 *
 * @param name the choice, as documents hold it
 * @param position where it is in the list, from 0
 * @param documents how many documents not in the Trash hold it (shortcuts aside)
 */
public record ChoiceRow(String name, int position, long documents) {
}
