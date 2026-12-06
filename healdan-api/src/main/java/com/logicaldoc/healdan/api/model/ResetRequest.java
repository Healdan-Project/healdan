// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api.model;

/**
 * What the sign-in page sends to {@code POST /v1/password-reset}.
 *
 * @param username the username as typed
 */
public record ResetRequest(String username) {
}
