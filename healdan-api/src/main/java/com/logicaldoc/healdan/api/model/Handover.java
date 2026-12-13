// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api.model;

/**
 * A handover code (the helper's Save page spec, section 7.1), for the helper's web view to redeem.
 *
 * @param code the one-time code
 * @param expiresIn how many seconds it works for
 */
public record Handover(String code, long expiresIn) {

	@Override
	public String toString() {
		return "Handover[expiresIn=" + expiresIn + "]";
	}
}
