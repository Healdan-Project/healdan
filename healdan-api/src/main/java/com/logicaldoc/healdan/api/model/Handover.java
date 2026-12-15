// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api.model;

import java.util.List;

/**
 * A handover code (the helper's Save page spec, section 7.1), for the helper's web view to redeem, with the helper
 * pages this server serves (the helper pages spec, section 6.5).
 *
 * @param code the one-time code
 * @param expiresIn how many seconds it works for
 * @param pages the paths of the helper pages this server serves, so a helper opens only a page the server has
 */
public record Handover(String code, long expiresIn, List<String> pages) {

	@Override
	public String toString() {
		return "Handover[expiresIn=" + expiresIn + ", pages=" + pages + "]";
	}
}
