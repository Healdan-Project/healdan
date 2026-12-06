// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api.model;

/**
 * What the sign-in page sends to {@code POST /v1/session}.
 *
 * @param username the username as typed
 * @param password the password
 */
public record WebSignIn(String username, String password) {

	@Override
	public String toString() {
		// The password is secret
		return "WebSignIn[username=" + username + "]";
	}
}
