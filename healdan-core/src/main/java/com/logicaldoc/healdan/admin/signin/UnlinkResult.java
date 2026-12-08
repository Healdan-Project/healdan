// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.signin;

/**
 * A person unlinked from their sign-in provider (Admin app Stage 2 spec section 7.2), who signs in with a temporary
 * password from now on. The password is in this answer once, for the administrator to pass on, unless it was emailed;
 * it's in no other answer, record, log line or {@link #toString()}.
 *
 * @param userId their user id
 * @param username their username
 * @param name their first and last name, as {@code PersonNames} gives it: the username when both are blank
 * @param temporaryPassword their temporary password; null when it was emailed
 */
public record UnlinkResult(long userId, String username, String name, String temporaryPassword) {

	@Override
	public String toString() {
		// Never the password
		return "UnlinkResult[userId=%d, username=%s, name=%s, emailed=%b]".formatted(userId, username, name,
				temporaryPassword == null);
	}
}
