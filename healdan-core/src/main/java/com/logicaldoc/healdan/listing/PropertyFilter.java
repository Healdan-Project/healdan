// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.listing;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Set;

import org.apache.commons.lang3.StringUtils;

import com.logicaldoc.core.metadata.Attribute;
import com.logicaldoc.healdan.profile.PropertyColumn;

/**
 * A filter on one property (the property filters design, section 4), in the one form its kind takes: ticks for a
 * List, a Person and a Yes or No, a text for a Text, a range for a Number and for a Date; or no value, alone, for these
 * three, which only a search folder's rule asks for. A value hidden from a document counts as none.
 *
 * @param property the property
 * @param values the ticked values, any of which matches: a List's options, usernames, or {@link #YES} and {@link #NO};
 *        never null
 * @param none whether a document with no value matches too; for a Text, a Number and a Date, whether only that does
 * @param text the text a value contains, ignoring case, without whitespace around it; null for none
 * @param min the least number, or null for no least
 * @param max the greatest number, or null for no greatest
 * @param from the first day, in UTC, as a list shows a date, or in the server's time zone for an email's Sent and
 *        Received ({@link PropertySql}); null for no start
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
		// None alone, which a Text, a Number and a Date take too
		boolean noneAlone = none && values.isEmpty();
		boolean numbers = min != null || max != null;
		boolean days = from != null || to != null;
		if (!ticks && text == null && !numbers && !days)
			throw new IllegalArgumentException("The filter on %s holds nothing".formatted(property.id()));
		boolean fits = switch (property.type()) {
		case STRING -> !numbers && !days && (property.list() ? text == null : !ticks || noneAlone && text == null);
		case USER -> text == null && !numbers && !days;
		case BOOLEAN -> text == null && !numbers && !days && Set.of(YES, NO).containsAll(values);
		case INTEGER, DOUBLE -> text == null && !days && (!ticks || noneAlone && !numbers);
		case DATE -> text == null && !numbers && (!ticks || noneAlone && !days);
		default -> false;
		};
		if (!fits)
			throw misfit(property);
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
		boolean ticks = switch (property.type()) {
		case STRING -> property.list();
		case USER, BOOLEAN -> true;
		default -> false;
		};
		if (!ticks)
			throw misfit(property);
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

	/**
	 * For a search folder's rule: the filter rows of a folder and a search don't offer it. {@code SearchFolderService}
	 * makes the same filter through the constructor, with everything its condition holds, so that None beside a text or
	 * a range is refused, not dropped. This and the two below are for code that wants None alone, as the tests of its
	 * SQL do.
	 *
	 * @param property a Text
	 * @return the filter that keeps the documents with no value, a blank one among them
	 */
	public static PropertyFilter noText(PropertyColumn property) {
		return none(property, property.type() == Attribute.Type.STRING && !property.list());
	}

	/**
	 * For a search folder's rule, as {@link #noText} is.
	 *
	 * @param property a Number
	 * @return the filter that keeps the documents with no value
	 */
	public static PropertyFilter noNumber(PropertyColumn property) {
		return none(property, property.type() == Attribute.Type.DOUBLE || property.type() == Attribute.Type.INTEGER);
	}

	/**
	 * For a search folder's rule, as {@link #noText} is.
	 *
	 * @param property a Date
	 * @return the filter that keeps the documents with no value
	 */
	public static PropertyFilter noDay(PropertyColumn property) {
		return none(property, property.type() == Attribute.Type.DATE);
	}

	private static PropertyFilter none(PropertyColumn property, boolean fits) {
		if (!fits)
			throw misfit(property);
		return new PropertyFilter(property, null, true, null, null, null, null, null);
	}

	private static IllegalArgumentException misfit(PropertyColumn property) {
		return new IllegalArgumentException("%s doesn't filter that way".formatted(property.id()));
	}
}
