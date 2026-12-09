// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.properties;

import com.logicaldoc.healdan.HealdanRuleException;

/**
 * A change found what it needs held by another throughout its short wait, so it changed nothing: the route's
 * {@code 409 busy}, saying which. People filing hold the lists' lock ({@link #MESSAGE}); a save of the matter's label
 * holds the profile's template ({@link #SAVING}). It never waits long, as a change waiting for the lists' lock would
 * hold every filing in the firm behind it.
 */
public class Busy extends HealdanRuleException {

	private static final long serialVersionUID = 1L;

	/** What the administrator reads when people filing held the lists throughout */
	public static final String MESSAGE = "People are filing just now, so nothing was changed. Try again in a moment.";

	/** What the administrator reads when another administrator's change of a list held the lists throughout */
	public static final String CHANGING = "Another change of the properties is being made just now, so nothing was "
			+ "changed. Try again in a moment.";

	/**
	 * What the administrator reads when another save of the profile's template held it throughout: the Classic
	 * Interface's Healdan Settings saving the matter's label
	 */
	public static final String SAVING = "Settings are being saved just now, so the property wasn't changed. Try again "
			+ "in a moment.";

	/** What the administrator reads when another store of the same row committed first, so nothing was kept */
	public static final String CHANGED = "Someone else saved these settings just now, so nothing was changed. Try "
			+ "again.";

	/** People filing held the lists' lock */
	public Busy() {
		super(MESSAGE);
	}

	/**
	 * @param message what held the change, {@link #MESSAGE}, {@link #CHANGING} or {@link #SAVING}
	 */
	public Busy(String message) {
		super(message);
	}
}
