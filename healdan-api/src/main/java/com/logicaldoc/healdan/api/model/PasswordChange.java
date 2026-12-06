// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api.model;

/**
 * The body of {@code POST /v1/me/password} (issue #345): the caller's own
 * password change.
 *
 * @param currentPassword the account's password now
 * @param newPassword the password it's to have from now on
 */
public record PasswordChange(String currentPassword, String newPassword) {

	/** Never the passwords, which a log line or an exception could otherwise carry */
	@Override
	public String toString() {
		return "PasswordChange[hidden]";
	}
}
