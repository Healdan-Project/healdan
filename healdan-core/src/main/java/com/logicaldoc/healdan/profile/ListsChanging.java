// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.profile;

import com.logicaldoc.healdan.HealdanRuleException;

/**
 * A store gave up waiting for a change of the profile's lists to end ({@link ListWords#share}), so nothing was filed:
 * a refusal with a sentence, never a lock timeout inside LogicalDOC's save.
 */
public class ListsChanging extends HealdanRuleException {

	private static final long serialVersionUID = 1L;

	/** What the person filing reads */
	public static final String MESSAGE = "The Class and property lists are being changed just now, so this wasn't "
			+ "saved. Try again in a moment.";

	public ListsChanging() {
		super(MESSAGE);
	}
}
