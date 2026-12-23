// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api.model;

import java.util.Date;
import java.util.List;

import com.fasterxml.jackson.annotation.JsonInclude;

/**
 * A folder inside a Store, as the API shows it (spec section 6.2)
 *
 * @param type always {@code folder}
 * @param id the folder's id
 * @param name the folder's name
 * @param kind {@code store}, {@code matter}, {@code folder} or {@code searchFolder}
 * @param matter the matter the folder is or is in; null for a Store
 * @param store the Store it is in, or is
 * @param path from the Store down to the folder itself
 * @param canFile whether the caller may file documents into it
 * @param canRename whether {@code PATCH /v1/folders/{id}} would rename it for
 *        the caller (folder rename spec section 4.2)
 * @param canMove whether the folder itself lets the caller move it, as
 *        {@code canRename} says for a rename (folders and Trash spec 6.3);
 *        where it goes, and what it holds, aren't counted
 * @param canDelete whether the folder itself lets the caller delete it, on
 *        the same terms; what it holds isn't counted
 * @param canExport whether the caller may download the folder as a ZIP
 *        (user app gaps spec section 8.1): the Export permission on it; never
 *        for a search folder
 * @param lastUsed when the caller last changed a document in it; only in
 *        Recent's list, and left out of every other answer
 * @param listColumns the folder's Class and that Class's list columns; only
 *        in {@code GET /v1/folders/{id}}, and left out of every other answer
 * @param propertyColumns the custom properties the folder's list can show and
 *        sort by, those that apply to its Class; none for a folder with no
 *        Class; only where {@code listColumns} is
 */
public record FolderView(String type, long id, String name, String kind, MatterRef matter, StoreRef store,
		List<FolderRef> path, boolean canFile, boolean canRename, boolean canMove, boolean canDelete,
		boolean canExport, @JsonInclude(JsonInclude.Include.NON_NULL) Date lastUsed,
		@JsonInclude(JsonInclude.Include.NON_NULL) ListColumnsView listColumns,
		@JsonInclude(JsonInclude.Include.NON_NULL) List<PropertyColumnView> propertyColumns) {

	/**
	 * @param used when the caller last used the folder
	 * @return this view with {@code lastUsed} set
	 */
	public FolderView withLastUsed(Date used) {
		return new FolderView(type, id, name, kind, matter, store, path, canFile, canRename, canMove, canDelete, canExport,
				used, listColumns, propertyColumns);
	}

	/**
	 * @param columns the folder's Class and its list columns
	 * @return this view with {@code listColumns} set
	 */
	public FolderView withListColumns(ListColumnsView columns) {
		return new FolderView(type, id, name, kind, matter, store, path, canFile, canRename, canMove, canDelete, canExport,
				lastUsed, columns, propertyColumns);
	}

	/**
	 * @param columns the custom properties the folder's list can show
	 * @return this view with {@code propertyColumns} set
	 */
	public FolderView withPropertyColumns(List<PropertyColumnView> columns) {
		return new FolderView(type, id, name, kind, matter, store, path, canFile, canRename, canMove, canDelete, canExport,
				lastUsed, listColumns, columns);
	}
}
