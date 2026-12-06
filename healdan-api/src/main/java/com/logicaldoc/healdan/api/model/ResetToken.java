// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api.model;

/**
 * What the new-password page sends to {@code POST /v1/password-reset/check}.
 *
 * @param token the token from the link
 */
public record ResetToken(String token) {

	@Override
	public String toString() {
		// The token is secret
		return "ResetToken[]";
	}
}
