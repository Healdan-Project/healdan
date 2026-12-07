// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api;

import java.util.HashSet;
import java.util.Set;

import com.logicaldoc.healdan.admin.access.FolderAccessService;
import com.logicaldoc.healdan.api.model.FieldError;

/**
 * The checks of a change of permissions' fields that the Admin app's route ({@code AdminFolderAccessResource}) and
 * the User app's ({@link FolderAccessResource}, {@link DocumentAccessResource}) share, with the same words: whether a
 * folder's change sends its rows or follows its parent, and whom each row names.
 */
public final class AccessRowChecks {

	private AccessRowChecks() {
	}

	/**
	 * @param rowsSent whether the body sends {@code rows}
	 * @param followParent whether it sends {@code followParent: true}
	 * @return what's wrong with {@code rows}: missing without {@code followParent: true} ({@code required}), or sent
	 *         with it ({@code invalid}); null when it's right
	 */
	public static FieldError rowsOrFollowParent(boolean rowsSent, boolean followParent) {
		if (!rowsSent && !followParent)
			return new FieldError("rows", "required", "Give the folder's rows, or make it follow its parent.");
		if (rowsSent && followParent)
			return new FieldError("rows", "invalid", "Give the folder's rows or make it follow its parent, not both.");
		return null;
	}

	/**
	 * @return a check of whom the rows of one body name, row by row
	 */
	public static Rows rows() {
		return new Rows();
	}

	/**
	 * Whom the rows of one body name: each a group or a person, not both, and none named twice, a person and their own
	 * group being the same.
	 */
	public static final class Rows {

		private final Set<String> named = new HashSet<>();

		private final FolderAccessService service = FolderAccessService.get();

		private Rows() {
		}

		/**
		 * @param field the row's field, such as {@code rows[2]}
		 * @param groupId the group it names, or a person's own group; null when it wasn't sent
		 * @param userId the person it names; null when it wasn't sent
		 * @return what's wrong with it: it names neither a group nor a person ({@code required}), both
		 *         ({@code invalid}), or one an earlier row of the body named ({@code duplicate}); null when it's right
		 */
		public FieldError check(String field, Long groupId, Long userId) {
			if (groupId == null && userId == null)
				return new FieldError(field, "required", "Name a group or a person.");
			if (groupId != null && userId != null)
				return new FieldError(field, "invalid", "Name a group or a person, not both.");
			if (!named.add(who(groupId, userId)))
				return new FieldError(field, "duplicate", "Give each group or person one row.");
			return null;
		}

		/**
		 * @return whom a row names: its group, a person's own group for a person who has one
		 */
		private String who(Long groupId, Long userId) {
			if (groupId != null)
				return "group " + groupId;
			Long own = service.personalGroupId(userId);
			return own != null ? "group " + own : "user " + userId;
		}
	}
}
