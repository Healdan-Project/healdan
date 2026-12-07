// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api.model;

import java.util.List;

/**
 * The answer to {@code POST /v1/folders/{id}/copy}.
 *
 * @param folder the new folder, at the top of the copy
 * @param folders how many folders were made, the new folder included
 * @param documents how many documents were copied
 * @param leftOut how many things the copy left out: folders the caller
 *        can't read, documents the caller can't read or download or that
 *        are protected by a password, search
 *        folders, folder aliases and shortcuts; what was inside a folder left
 *        out isn't counted
 * @param failed the documents, and any folder, that couldn't be copied, each
 *        by name with the reason
 */
public record FolderCopy(FolderView folder, int folders, int documents, int leftOut, List<Failure> failed) {

	/**
	 * Something the copy couldn't make
	 *
	 * @param name its name, as the caller sees it
	 * @param detail why, as a sentence a client can show
	 */
	public record Failure(String name, String detail) {
	}
}
