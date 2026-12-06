// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api.model;

/**
 * What the new-password page sends to {@code POST /v1/password-reset/complete}.
 *
 * @param token the token from the link
 * @param newPassword the password to choose
 */
public record ResetCompletion(String token, String newPassword) {

	@Override
	public String toString() {
		// Both are secret
		return "ResetCompletion[]";
	}
}
