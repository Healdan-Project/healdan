// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.properties;

/**
 * What holds a word of one of the profile's lists (Admin app Stage 2 spec section 7.7): a Class, a Class's Subclass or
 * a custom property's choice. A shortcut isn't counted, as it holds its document's values.
 *
 * @param documents documents not in the Trash, whose value is the word
 * @param folders folders not in the Trash, workspace templates' folders included, whose value is the word
 * @param searchFolders search folders not in the Trash whose rule names it: a Class or a Subclass, a custom
 *        property or its choice
 * @param inTrash documents, folders and search folders in the Trash or among removed items that hold it, which a
 *        restore would bring back
 */
public record WordUse(long documents, long folders, long searchFolders, long inTrash) {

	/** Nothing holds it */
	public static final WordUse NONE = new WordUse(0, 0, 0, 0);

	/**
	 * @return true if anything holds the word, the Trash included, so it can't be removed
	 */
	public boolean held() {
		return documents + folders + searchFolders + inTrash > 0;
	}
}
