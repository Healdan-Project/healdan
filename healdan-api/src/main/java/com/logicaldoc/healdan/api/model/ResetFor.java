// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api.model;

/**
 * What {@code POST /v1/password-reset/check} answers: whose link it is.
 *
 * @param username the account's username
 */
public record ResetFor(String username) {
}
