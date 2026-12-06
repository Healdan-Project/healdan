// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api.model;

/**
 * What {@code POST /v1/session} answers: where the page goes next.
 *
 * @param landing a path under the install's context path, never an absolute
 *        address
 */
public record WebSignedIn(String landing) {
}
