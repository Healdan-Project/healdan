// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.messages;

import java.util.List;

/**
 * An email message as Settings &gt; Email &gt; Messages shows it ({@link EmailMessages}).
 *
 * @param key the message's name in an address
 * @param title its name on the page
 * @param sentWhen a sentence that says when it is sent, and to whom
 * @param subject the subject's text as stored, empty for none
 * @param body the body's text as stored, HTML, with {@code \n} line ends, empty for none
 * @param edited whether the stored text differs from what the message shipped with
 * @param values the values its text can use
 * @param preview the stored text with sample values in place; null when the stored text is one Healdan wouldn't keep
 *        or couldn't make a message from
 * @param subjectProblems why Healdan wouldn't keep the stored subject, as sentences; empty when it would
 * @param bodyProblems the same for the stored body
 * @param otherLanguages the languages, other than English, the template also has text in, written in the Classic
 *        Interface: a person whose language is one of them gets that text, not this one; empty for none
 */
public record EmailMessage(String key, String title, String sentWhen, String subject, String body, boolean edited,
		List<Value> values, Preview preview, List<String> subjectProblems, List<String> bodyProblems,
		List<String> otherLanguages) {

	/**
	 * A value a message's text can use.
	 *
	 * @param insert what to put into the text for it, such as {@code $user.fullName}
	 * @param description what it is
	 */
	public record Value(String insert, String description) {
	}

	/**
	 * A message made from its text with sample values.
	 *
	 * @param subject the subject, plain text
	 * @param html the body, HTML as the email would carry it: whatever the text holds, scripts included, so a page
	 *        shows it only where nothing in it can run
	 */
	public record Preview(String subject, String html) {
	}

	/**
	 * A message in the page's list.
	 *
	 * @param key the message's name in an address
	 * @param title its name on the page
	 * @param sentWhen a sentence that says when it is sent, and to whom
	 * @param edited whether the stored text differs from what the message shipped with
	 */
	public record Summary(String key, String title, String sentWhen, boolean edited) {
	}
}
