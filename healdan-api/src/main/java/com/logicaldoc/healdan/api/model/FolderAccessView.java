// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api.model;

import java.util.List;

/**
 * {@code openapi.yaml}'s {@code FolderAccessView}: who can use a matter's folder, in the User app (User app gaps
 * spec, section 9.4).
 *
 * @param folderId the folder
 * @param follows the folder whose permissions it takes; null when it has its own
 * @param rows what it grants, groups first, then people, each by name
 * @param parentRows what its parent grants, for a folder inside a matter, which can't grant more; empty for a
 *        matter's own folder
 * @param canChange whether the caller may change them: they hold Security on the folder
 */
public record FolderAccessView(long folderId, NamedFolder follows, List<AccessRowView> rows,
		List<AccessRowView> parentRows, boolean canChange) {

	/**
	 * {@code openapi.yaml}'s {@code NamedFolder}: a folder by its id and name.
	 *
	 * @param id the folder
	 * @param name its name
	 */
	public record NamedFolder(long id, String name) {
	}
}
