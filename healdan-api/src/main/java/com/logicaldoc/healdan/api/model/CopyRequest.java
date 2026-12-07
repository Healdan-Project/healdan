// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api.model;

/**
 * The body of {@code POST /v1/documents/{docNumber}/copy}.
 *
 * @param folderId the folder to put the copy in
 * @param link whether to link the copy to the document it was copied from;
 *        false when left out
 */
public record CopyRequest(Long folderId, Boolean link) {
}
