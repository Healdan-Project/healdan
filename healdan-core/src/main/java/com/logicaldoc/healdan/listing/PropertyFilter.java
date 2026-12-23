// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.listing;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Set;

import org.apache.commons.lang3.StringUtils;

import com.logicaldoc.healdan.profile.PropertyColumn;

/**
 * A filter on one custom property (the property filters design, section 4), in the one form its kind takes: ticks for a
 * List, a Person and a Yes or No, a text for a Text, a range for a Number and for a Date. A value hidden from a
 * document counts as none.
 *
 * @param property the property
 * @param values the ticked values, any of which matches: a List's options, usernames, or {@link #YES} and {@link #NO};
 *        never null
 * @param none whether a document with no value matches too
 * @param text the text a value contains, ignoring case, without whitespace around it; null for none
 * @param min the least number, or null for no least
 * @param max the greatest number, or null for no greatest
 * @param from the first day, in UTC, as a list shows a date; null for no start
 * @param to the last day, included; null for no end
 */
public record PropertyFilter(PropertyColumn property, Set<String> values, boolean none, String text, BigDecimal min,
		BigDecimal max, LocalDate from, LocalDate to) {

	/** A Yes or No's value for Yes */
	public static final String YES = "yes";

	/** A Yes or No's value for No */
	public static final String NO = "no";

	/**
	 * @throws IllegalArgumentException for a form the property's kind doesn't take, a filter that holds nothing, and a
	 *         range that ends before it starts
	 */
	public PropertyFilter {
		values = values == null ? Set.of() : Set.copyOf(values);
		text = StringUtils.stripToNull(text);
		boolean ticks = !values.isEmpty() || none;
		boolean numbers = min != null || max != null;
		boolean days = from != null || to != null;
		if (!ticks && text == null && !numbers && !days)
			throw new IllegalArgumentException("The filter on %s holds nothing".formatted(property.id()));
		boolean fits = switch (property.type()) {
		case STRING -> !numbers && !days && (property.list() ? text == null : !ticks);
		case USER -> text == null && !numbers && !days;
		case BOOLEAN -> text == null && !numbers && !days && Set.of(YES, NO).containsAll(values);
		case INTEGER, DOUBLE -> !ticks && text == null && !days;
		case DATE -> !ticks && text == null && !numbers;
		default -> false;
		};
		if (!fits)
			throw new IllegalArgumentException("%s doesn't filter that way".formatted(property.id()));
		if (min != null && max != null && min.compareTo(max) > 0 || from != null && to != null && from.isAfter(to))
			throw new IllegalArgumentException("The range of %s ends before it starts".formatted(property.id()));
	}

	/**
	 * @param property a List, a Person or a Yes or No
	 * @param values the ticked values; null for none
	 * @param none whether a document with no value matches too
	 * @return the filter
	 */
	public static PropertyFilter values(PropertyColumn property, Set<String> values, boolean none) {
		return new PropertyFilter(property, values, none, null, null, null, null, null);
	}

	/**
	 * @param property a Text
	 * @param text the text its value contains
	 * @return the filter
	 */
	public static PropertyFilter text(PropertyColumn property, String text) {
		return new PropertyFilter(property, null, false, text, null, null, null, null);
	}

	/**
	 * @param property a Number
	 * @param min the least, or null
	 * @param max the greatest, or null
	 * @return the filter
	 */
	public static PropertyFilter numbers(PropertyColumn property, BigDecimal min, BigDecimal max) {
		return new PropertyFilter(property, null, false, null, min, max, null, null);
	}

	/**
	 * @param property a Date
	 * @param from the first day, or null
	 * @param to the last day, or null
	 * @return the filter
	 */
	public static PropertyFilter days(PropertyColumn property, LocalDate from, LocalDate to) {
		return new PropertyFilter(property, null, false, null, null, null, from, to);
	}
}
