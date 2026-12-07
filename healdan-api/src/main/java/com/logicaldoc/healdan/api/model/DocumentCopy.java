// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api.model;

/**
 * The answer to {@code POST /v1/documents/{docNumber}/copy}.
 *
 * @param document the copy
 * @param linked whether the copy was linked to the document it was copied
 *        from: false when no link was asked for, and when the link asked for
 *        couldn't be made, though the copy was
 */
public record DocumentCopy(DocumentView document, boolean linked) {
}
