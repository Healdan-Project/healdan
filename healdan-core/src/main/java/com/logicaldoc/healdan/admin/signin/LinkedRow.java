// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.signin;

import java.time.Instant;

/**
 * A person linked to a sign-in provider, as its Linked People tab shows them (Admin app Stage 2 spec section 7.1)
 *
 * @param userId their user id
 * @param username their username
 * @param name their first and last name, as {@code PersonNames} gives it: the username when both are blank
 * @param how how they were linked: {@code email} or {@code new}
 * @param linked when they were linked
 * @param lastSignIn when they last signed in through the provider; null if they haven't
 */
public record LinkedRow(long userId, String username, String name, String how, Instant linked, Instant lastSignIn) {
}
