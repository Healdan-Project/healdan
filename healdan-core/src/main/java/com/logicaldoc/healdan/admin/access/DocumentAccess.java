// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.access;

import java.util.List;

/**
 * Who can use a document (User app gaps spec, section 9): its folder's rows, and the document's own rows, which are
 * exceptions to them. A group or person with an exception that grants something gets that, whatever the folder says;
 * everyone else gets what the folder gives.
 *
 * @param docId the document
 * @param folderId its folder
 * @param folderName its folder's name
 * @param folderRows what the folder grants, its own rows or those of the folder it follows, as
 *        {@link FolderAccessService#read} lists them, the matter's owner's row marked
 * @param exceptions the document's own rows, groups first, then people, each by name, each with its level by
 *        {@link AccessLevel#ofDocument}; rows that grant nothing, and rows of groups deleted with no one left in them,
 *        left out, as LogicalDOC reads neither
 * @param canChange whether the person asking may change the exceptions: they hold Security on the document
 */
public record DocumentAccess(long docId, long folderId, String folderName, List<AccessRow> folderRows,
		List<AccessRow> exceptions, boolean canChange) {
}
