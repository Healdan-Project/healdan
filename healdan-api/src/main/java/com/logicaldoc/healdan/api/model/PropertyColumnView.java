// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api.model;

/**
 * A custom property a folder's list can show as a column (the properties-by-Class design, section 5.5)
 *
 * @param id the column's id, {@code p.} and the property's internal name
 * @param label the name people see
 * @param type {@code string} (a List's too), {@code integer}, {@code decimal}, {@code date}, {@code boolean} or
 *        {@code user}, as {@link ProfileFieldView#type}
 * @param list whether it's a List, whose {@code type} is a Text's
 */
public record PropertyColumnView(String id, String label, String type, boolean list) {
}
