// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.searchfolder;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.Objects;
import java.util.Set;

/**
 * A condition of a search folder's rule on one custom property (the search folder property rules design, section 4.2),
 * a row of {@code hd_searchfolder_property}. It holds what was chosen as it was given: which forms a property's kind
 * takes is checked where a rule is saved.
 *
 * @param property the property's internal name, without a column id's {@code p.}
 * @param values the chosen values, any of which meets it, in the order they were given: a List's options, usernames,
 *        or a Yes or No's {@code yes} and {@code no}; never null
 * @param none whether a document with no value of the property meets it
 * @param text the text a value contains; null for none
 * @param min the least number; null for no least
 * @param max the greatest number; null for no greatest
 * @param from the first day; null for no start
 * @param to the last day, included; null for no end
 */
public record RuleCondition(String property, Set<String> values, boolean none, String text, BigDecimal min,
		BigDecimal max, LocalDate from, LocalDate to) {

	public RuleCondition {
		Objects.requireNonNull(property, "property");
		values = values == null ? Set.of() : Collections.unmodifiableSet(new LinkedHashSet<>(values));
	}
}
