// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.properties;

/**
 * A List property's choice, as its Edit dialog shows it.
 *
 * @param name the choice, as documents hold it
 * @param position where it is in the list, from 0
 * @param documents how many documents not in the Trash hold it (shortcuts aside)
 * @param held true if a document or folder holds it, in the Trash or not, so the edit can't remove it ({@link InUse})
 */
public record ChoiceRow(String name, int position, long documents, boolean held) {
}
