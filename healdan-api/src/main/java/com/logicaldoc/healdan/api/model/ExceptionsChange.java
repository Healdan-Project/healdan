// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api.model;

import java.util.List;

import com.logicaldoc.healdan.api.model.AccessChange.Grant;

/**
 * {@code openapi.yaml}'s {@code ExceptionsChange}: a document's new exceptions to its folder's permissions, all of
 * them; an empty list removes them all (User app gaps spec, section 9.4).
 *
 * @param exceptions the rows; null when they weren't sent
 */
public record ExceptionsChange(List<Grant> exceptions) {
}
