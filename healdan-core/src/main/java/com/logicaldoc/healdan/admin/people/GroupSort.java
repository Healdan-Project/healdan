// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.people;

/**
 * The columns the Groups list sorts by. Text sorts ignoring case, and ties go by name whichever the order.
 */
public enum GroupSort {

	/** The group's name */
	NAME("name"),

	/** Its description; those with none last, whichever the order */
	DESCRIPTION("description"),

	/** How many people are in it */
	MEMBERS("members");

	private final String code;

	GroupSort(String code) {
		this.code = code;
	}

	/**
	 * @return the column as the {@code sort} parameter names it
	 */
	public String code() {
		return code;
	}

	/**
	 * @param code a column as {@link #code()} names it, exactly
	 * @return the column, or null for anything else, a null included
	 */
	public static GroupSort of(String code) {
		for (GroupSort sort : values())
			if (sort.code.equals(code))
				return sort;
		return null;
	}
}
