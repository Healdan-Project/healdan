// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api.model;

/**
 * What the sign-in page sends to {@code POST /v1/session/password}.
 *
 * @param username the username as typed
 * @param currentPassword the password that has to change
 * @param newPassword the one to change it to
 */
public record PasswordAtSignIn(String username, String currentPassword, String newPassword) {

	@Override
	public String toString() {
		// The passwords are secret
		return "PasswordAtSignIn[username=" + username + "]";
	}
}
