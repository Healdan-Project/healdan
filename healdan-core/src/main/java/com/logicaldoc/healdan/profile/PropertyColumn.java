// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.profile;

import com.logicaldoc.core.metadata.Attribute;

/**
 * A custom property as a list column (the properties-by-Class design, section 5.5).
 *
 * @param id the column's id, {@link PropertyScope#COLUMN_PREFIX} and the name
 * @param name the property's internal name
 * @param label the name people see
 * @param type its attribute's stored type, so a Number may be {@code INTEGER} or {@code DOUBLE}
 * @param list true for a List, whose value is one of its choices
 */
public record PropertyColumn(String id, String name, String label, Attribute.Type type, boolean list) {
}
