// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.signin;

import java.time.Instant;
import java.util.List;

/**
 * What an administrator's Check of a sign-in provider found (Admin app Stage 2 spec section 7.1)
 *
 * @param ok true if it found no problem
 * @param problems what's wrong, each in a sentence for the administrator
 * @param checked when it ran, as the provider's list shows it
 */
public record CheckResult(boolean ok, List<String> problems, Instant checked) {

	public CheckResult {
		problems = List.copyOf(problems);
	}
}
