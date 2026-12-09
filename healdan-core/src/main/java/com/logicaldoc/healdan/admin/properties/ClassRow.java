// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.properties;

/**
 * A Class in the list, as Settings &gt; Properties shows it.
 *
 * @param name the Class, as documents hold it
 * @param position where it is in the list, from 0
 * @param subclasses how many Subclasses it has
 * @param documents how many documents not in the Trash hold it (shortcuts aside)
 * @param isDefault true if it's the Default Class, which a document gets when nothing gives it one
 * @param held true if anything holds it: a document or folder, in the Trash or not, or a search folder's rule, so it
 *        can't be removed ({@link InUse})
 */
public record ClassRow(String name, int position, int subclasses, long documents, boolean isDefault, boolean held) {
}
