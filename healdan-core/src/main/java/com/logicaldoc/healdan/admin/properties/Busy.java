// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.properties;

import com.logicaldoc.healdan.HealdanRuleException;

/**
 * A change of a list found people filing throughout its short wait for the lists' lock, so it changed nothing: the
 * route's {@code 409 busy}. It never waits long, as a change waiting for the lock would hold every filing in the firm
 * behind it.
 */
public class Busy extends HealdanRuleException {

	private static final long serialVersionUID = 1L;

	/** What the administrator reads */
	public static final String MESSAGE = "People are filing just now, so the list wasn't changed. Try again in a "
			+ "moment.";

	public Busy() {
		super(MESSAGE);
	}
}
