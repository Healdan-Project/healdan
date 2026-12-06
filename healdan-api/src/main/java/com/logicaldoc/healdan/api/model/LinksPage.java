// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api.model;

import java.util.List;

/**
 * A page of a document's links, as {@link Page} lists it (spec section 6.2).
 *
 * @param items the links on this page
 * @param offset how many links come before them
 * @param limit the most links a page holds
 * @param total how many links the caller sees
 * @param canRemove whether the caller may remove the document's links: it
 *        has Write on the document
 */
public record LinksPage(List<LinkView> items, int offset, int limit, Long total, boolean canRemove) {
}
