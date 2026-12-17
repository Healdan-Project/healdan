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
 * @param edited whether the stored English text differs from what the message shipped with, so Restore Default has
 *        something to do; false for another language's, which ships with none
 * @param values the values its text can use
 * @param preview the stored text with sample values in place; null when the stored text is one Healdan wouldn't keep
 *        or couldn't make a message from
 * @param subjectProblems why Healdan wouldn't keep the stored subject, as sentences; empty when it would
 * @param bodyProblems the same for the stored body
 * @param language the code of the language this text is for, {@code en} for the English text, which everyone whose
 *        language has none of its own is sent
 * @param stored whether the message has text in that language; when it hasn't, {@code subject} and {@code body} are
 *        the English text, which its people are sent, to start from
 * @param languages the languages the message can have text in, English first, then by name
 */
public record EmailMessage(String key, String title, String sentWhen, String subject, String body, boolean edited,
		List<Value> values, Preview preview, List<String> subjectProblems, List<String> bodyProblems,
		String language, boolean stored, List<Language> languages) {

	/**
	 * A language a message can have text in: one the server offers people, or one it has text in already.
	 *
	 * @param code its code, such as {@code it}
	 * @param name its name in English
	 * @param stored whether the message has text in it
	 */
	public record Language(String code, String name, boolean stored) {
	}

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
	 * @param edited whether the stored text differs from what the message shipped with, in English or by having text in
	 *        another language
	 */
	public record Summary(String key, String title, String sentWhen, boolean edited) {
	}
}
