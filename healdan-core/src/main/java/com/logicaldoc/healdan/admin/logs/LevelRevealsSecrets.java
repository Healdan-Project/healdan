// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.logs;

import com.logicaldoc.healdan.HealdanRuleException;

/**
 * A detail level refused because the part, at that level, writes a secret to the log or the server's output: a
 * password, a session's id, a reset or download link's ticket, a request's headers or the values bound to SQL. Its
 * message is a sentence for the page; nothing was changed.
 */
public class LevelRevealsSecrets extends HealdanRuleException {

	private static final long serialVersionUID = 1L;

	private final String logger;

	private final String most;

	LevelRevealsSecrets(String logger, SecretLoggers.Secret part) {
		super((logger.equals(part.logger()) ? "%1$s can't be set more detailed than %2$s: beyond %2$s it writes %4$s "
				+ "to the server's log or output."
				: "%1$s can't be set more detailed than %2$s: beyond %2$s, %3$s, which it belongs to, writes %4$s to "
						+ "the server's log or output.").formatted(logger, LogLevels.word(part.most()),
								part.logger(), part.why()));
		this.logger = logger;
		this.most = part.most().name();
	}

	/**
	 * @return the logger refused, as asked
	 */
	public String logger() {
		return logger;
	}

	/**
	 * @return the most detailed level it may have, one of {@link LogLevels#LEVELS}
	 */
	public String most() {
		return most;
	}
}
