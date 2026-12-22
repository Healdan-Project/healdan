// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api.model;

import java.util.List;

/**
 * The properties of a document, or of the form for filing a new one, in one page, with the Class a form uses while its
 * own Class field is blank (the properties-by-Class design, section 5.4).
 *
 * @param items the properties, in order
 * @param offset how many come before them
 * @param limit the most a page holds
 * @param total how many there are
 * @param classWhenBlank the Class the document has while its Class is blank or follows its folder: the folder's, or
 *        else the Default Class
 */
public record ProfileFieldPage(List<ProfileFieldView> items, int offset, int limit, Long total,
		String classWhenBlank) {

	/**
	 * @param items every property
	 * @param classWhenBlank the Class the document has while its own is blank
	 * @return them all, as one page
	 */
	public static ProfileFieldPage whole(List<ProfileFieldView> items, String classWhenBlank) {
		return new ProfileFieldPage(items, 0, items.size(), (long) items.size(), classWhenBlank);
	}
}
