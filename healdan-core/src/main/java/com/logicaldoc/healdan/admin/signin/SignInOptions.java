// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.signin;

import java.util.List;

/**
 * The sign-in options that aren't a provider's (Admin app Stage 2 spec section 7.1): the two small forms below the
 * Sign-In list.
 *
 * @param passwordLabel the words of the link to sign in with a password
 * @param adminAlert whether the recipients are emailed when {@code admin} signs in with its password
 * @param recipients the usernames to email
 */
public record SignInOptions(String passwordLabel, boolean adminAlert, List<String> recipients) {

	public SignInOptions {
		recipients = recipients == null ? null : List.copyOf(recipients);
	}
}
