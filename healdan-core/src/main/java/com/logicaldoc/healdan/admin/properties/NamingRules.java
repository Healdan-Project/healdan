// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.properties;

import java.util.List;
import java.util.stream.Collectors;

/**
 * The search folders whose rules name what a change would take away: a custom property, one of its Classes or one of
 * its choices (the search folder property rules design, section 5).
 *
 * @param live how many aren't in the Trash
 * @param inTrash how many are in the Trash, or among removed items
 * @param first the first of them, {@link #MAX_NAMED} at most, those not in the Trash first
 */
public record NamingRules(long live, long inTrash, List<Named> first) {

	/** The most search folders a refusal names */
	public static final int MAX_NAMED = 5;

	/** No rule names it */
	public static final NamingRules NONE = new NamingRules(0, 0, List.of());

	/**
	 * A search folder a refusal names
	 *
	 * @param id the search folder
	 * @param name its name
	 * @param in the name of the matter's own folder, or of the template, it's in; null if a folder between them is gone
	 * @param inTrash whether it's in the Trash, or among removed items
	 */
	public record Named(long id, String name, String in, boolean inTrash) {

		@Override
		public String toString() {
			String where = in == null ? "" : in;
			if (inTrash)
				where += (where.isEmpty() ? "" : ", ") + "in the Trash";
			return where.isEmpty() ? name : "%s (%s)".formatted(name, where);
		}
	}

	public NamingRules {
		first = List.copyOf(first);
	}

	/**
	 * @return how many search folders there are, those in the Trash included
	 */
	public long count() {
		return live + inTrash;
	}

	/** @return the sentence that names them, starting with a space; empty for none */
	String sentence() {
		if (first.isEmpty())
			return "";
		String names = first.stream().map(Named::toString).collect(Collectors.joining(", "));
		long more = count() - first.size();
		return " Search folders whose rules name it: %s%s.".formatted(names,
				more > 0 ? " and %d more".formatted(more) : "");
	}
}
