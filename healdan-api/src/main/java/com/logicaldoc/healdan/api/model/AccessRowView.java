// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api.model;

import java.util.List;

import com.logicaldoc.healdan.admin.access.AccessRow;
import com.logicaldoc.healdan.api.admin.AccessView;

/**
 * {@code openapi.yaml}'s {@code AccessRow}, which repeats {@code openapi-admin.yaml}'s: what a folder or a document
 * grants a group or a person (User app gaps spec, section 9.4).
 *
 * @param groupId the group, or the person's own group
 * @param name the group's name, or the person's
 * @param person true for a person's own group
 * @param userId the person; null for a group
 * @param level the permissions as a level, such as {@code read-only}
 * @param permissions what it grants, in {@code Permission}'s order
 * @param owner true for the matter's owner's own group, on a folder of the matter
 */
public record AccessRowView(long groupId, String name, boolean person, Long userId, String level,
		List<String> permissions, boolean owner) {

	/**
	 * @param row a row
	 * @return it, as the contract gives it
	 */
	public static AccessRowView of(AccessRow row) {
		return new AccessRowView(row.groupId(), row.name(), row.person(), row.userId(), AccessView.level(row.level()),
				AccessView.permissions(row.permissions()), row.owner());
	}

	/**
	 * @param rows rows
	 * @return them, as the contract gives them, in their order
	 */
	public static List<AccessRowView> of(List<AccessRow> rows) {
		return rows.stream().map(AccessRowView::of).toList();
	}
}
