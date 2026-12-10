// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.logs;

/**
 * A part of the server whose detail level an administrator changed (Admin app Stage 2 spec section 7.13).
 *
 * @param logger the logger's name, a Java package's or class's, such as {@code com.logicaldoc.healdan.signin}
 * @param level its level, one of {@link LogLevels#LEVELS}
 * @param shipped the level the logging configuration's file ({@code log.xml}) gives it, its own or inherited from
 *        the nearest package above it, as Log4j names it ({@code INFO}; it may be {@code FATAL} or {@code OFF}),
 *        which {@link LogLevels#reset} returns it to; null when that file can't be read
 * @param skipped why the level isn't applied, null when it is: a row the checks now refuse (Debug on a name with no
 *        dot, or a level that would have the part write a secret), which {@link LogLevels#applyAll()} skips and
 *        Reset removes
 */
public record LogLevel(String logger, String level, String shipped, String skipped) {

	/**
	 * A level that is applied
	 *
	 * @param logger the logger's name
	 * @param level its level
	 * @param shipped what it shipped as
	 */
	public LogLevel(String logger, String level, String shipped) {
		this(logger, level, shipped, null);
	}
}
