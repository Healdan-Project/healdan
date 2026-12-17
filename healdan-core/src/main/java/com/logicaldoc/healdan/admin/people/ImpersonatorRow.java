// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.people;

/**
 * Someone who may sign in as a person (issue #391), with their own password and the username {@code bob>jane}.
 *
 * @param id their account
 * @param username their username
 * @param name their name, or the username when both names are blank
 * @param signInAs the username they type to sign in as the person, such as {@code bob>jane}
 * @param cannot why they can't sign in that way now, though they're on the list: their account is disabled, has
 *        expired, must change its password or has none here as it signs in through a provider, or the person's own
 *        account is disabled, has expired or must change its password; null for none of these
 */
public record ImpersonatorRow(long id, String username, String name, String signInAs, String cannot) {
}
