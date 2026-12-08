// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.settings;

import com.logicaldoc.healdan.HealdanRuleException;

/**
 * Send Test Email refused because outgoing email isn't set up ({@code OutgoingEmail.isSetUp()}), told apart from the
 * other refusals so the route can answer it with a code of its own ({@code 409 email-not-set-up}). Its message is a
 * sentence for the page.
 */
public class EmailNotSetUp extends HealdanRuleException {

	private static final long serialVersionUID = 1L;

	/** The sentence the page shows */
	public static final String MESSAGE = "Outgoing email isn't set up, so Healdan can't send a test email. "
			+ "Save a mail server and a From address first.";

	public EmailNotSetUp() {
		super(MESSAGE);
	}
}
