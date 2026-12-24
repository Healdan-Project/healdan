// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.regex.Pattern;

/**
 * The ends of a range as people type them, a number's and a day's, read alike in a list's property filters
 * ({@link Filters}) and in the conditions of a search folder's rule.
 */
public final class RangeEnds {

	/** The longest a number may be as written, so nothing unbounded reaches the database */
	public static final int MAX_NUMBER = 30;

	/** A decimal number as people type one, with no exponent */
	private static final Pattern NUMBER = Pattern.compile("-?(?:[0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)");

	/** A day of the years 0001 to 9999, which PostgreSQL's timestamps hold */
	private static final Pattern DAY = Pattern.compile("(?!0000)[0-9]{4}-[0-9]{2}-[0-9]{2}");

	private RangeEnds() {
	}

	/**
	 * @param text a number, without whitespace around it
	 * @return it; null if it isn't a decimal number of at most {@link #MAX_NUMBER} characters with no exponent
	 */
	public static BigDecimal number(String text) {
		return text.length() > MAX_NUMBER || !NUMBER.matcher(text).matches() ? null : new BigDecimal(text);
	}

	/**
	 * @param text a day, without whitespace around it
	 * @return it; null if it isn't a day of the years 0001 to 9999, such as {@code 2026-03-01}
	 */
	public static LocalDate day(String text) {
		try {
			return DAY.matcher(text).matches() ? LocalDate.parse(text) : null;
		} catch (DateTimeParseException e) {
			// A day no month has
			return null;
		}
	}
}
