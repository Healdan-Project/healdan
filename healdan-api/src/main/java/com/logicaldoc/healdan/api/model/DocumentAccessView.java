// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api.model;

import java.util.List;

import com.logicaldoc.healdan.admin.access.DocumentAccess;
import com.logicaldoc.healdan.api.model.FolderAccessView.NamedFolder;

/**
 * {@code openapi.yaml}'s {@code DocumentAccessView}: who can use a document (User app gaps spec, sections 9.1 and
 * 9.4), its folder's rows and its own, which are exceptions to them.
 *
 * @param folder its folder
 * @param rows what the folder grants
 * @param exceptions the document's own rows, each with its level among a document's
 * @param canChange whether the caller may change the exceptions: they hold Security on the document
 */
public record DocumentAccessView(NamedFolder folder, List<AccessRowView> rows, List<AccessRowView> exceptions,
		boolean canChange) {

	/**
	 * @param access who can use a document
	 * @return it, as the contract gives it
	 */
	public static DocumentAccessView of(DocumentAccess access) {
		return new DocumentAccessView(new NamedFolder(access.folderId(), access.folderName()),
				AccessRowView.of(access.folderRows()), AccessRowView.of(access.exceptions()), access.canChange());
	}
}
