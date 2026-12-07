// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api.model;

import java.util.List;

/**
 * {@code openapi.yaml}'s {@code AccessChange}: a folder's new permissions, its own rows or its parent's (User app gaps
 * spec, section 9.4).
 *
 * @param followParent true to follow its parent; null when it wasn't sent
 * @param rows its own rows; null when they weren't sent
 */
public record AccessChange(Boolean followParent, List<Grant> rows) {

	/**
	 * {@code openapi.yaml}'s {@code Grant}: one row, by group or by person, at a level.
	 *
	 * @param groupId a group, or a person's own group; null when it wasn't sent
	 * @param userId a person; null when it wasn't sent
	 * @param level {@code read-only}, {@code read-write}, {@code full-access}, or {@code custom} to keep the row's
	 *        permissions as they are; null when it wasn't sent
	 */
	public record Grant(Long groupId, Long userId, String level) {
	}
}
