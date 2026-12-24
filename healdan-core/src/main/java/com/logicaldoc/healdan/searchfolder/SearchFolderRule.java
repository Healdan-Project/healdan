// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.searchfolder;

import java.util.List;
import java.util.Objects;

/**
 * The rule of a search folder (spec 5.4), a row of {@code hd_searchfolder} with its
 * conditions' rows of {@code hd_searchfolder_property}.
 *
 * @param folderId the search folder
 * @param days the window: documents changed in the last so many days;
 *        null for no window
 * @param onlyMine true if only the viewer's own changes count
 * @param kind which documents: all, documents only or emails only
 * @param docClass the Class the documents must have, null for any
 * @param docSubclass the Subclass the documents must have, null for any; only
 *        with a Class
 * @param conditions what the documents' custom properties must have, all to be
 *        met, in the order they were given; never null
 */
public record SearchFolderRule(long folderId, Integer days, boolean onlyMine, Kind kind, String docClass,
		String docSubclass, List<RuleCondition> conditions) {

	/** Which documents a search folder lists */
	public enum Kind {
		/** Every document */
		ALL,
		/** Every document that isn't an email */
		DOCUMENTS,
		/** Emails only: the {@code .eml} and {@code .msg} files */
		EMAILS
	}

	public SearchFolderRule {
		Objects.requireNonNull(kind, "kind");
		conditions = List.copyOf(conditions);
	}

	/**
	 * @param id a search folder
	 * @return this rule for that search folder
	 */
	public SearchFolderRule withFolderId(long id) {
		return new SearchFolderRule(id, days, onlyMine, kind, docClass, docSubclass, conditions);
	}
}
