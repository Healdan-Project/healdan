// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.properties;

/**
 * A Subclass of a Class, as Settings &gt; Properties shows it.
 *
 * @param name the Subclass, as documents hold it
 * @param position where it is in its Class's list, from 0
 * @param documents how many documents not in the Trash hold it with its Class (shortcuts aside)
 */
public record SubclassRow(String name, int position, long documents) {
}
