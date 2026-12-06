// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api.model;

/**
 * One of a document's links, as the document it's listed for sees it (spec
 * section 6.2).
 *
 * @param id the link's id
 * @param kind what the other document is to this one: {@code attachment},
 *        {@code attached-to}, {@code copied-from}, {@code copy} or
 *        {@code linked}
 * @param document the other document, as a list shows it
 */
public record LinkView(long id, String kind, DocumentView document) {
}
