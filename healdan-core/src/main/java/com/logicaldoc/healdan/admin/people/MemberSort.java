// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.people;

/**
 * The columns a group's members sort by. Text sorts ignoring case and the whitespace at either end, and ties go by name,
 * then username, whichever the order.
 */
public enum MemberSort {

	/** Their name, as {@code PersonNames} gives it */
	NAME("name"),

	/** Their username */
	USERNAME("username"),

	/** Whether they can sign in: active, then blocked, then disabled */
	STATUS("status");

	private final String code;

	MemberSort(String code) {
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
	public static MemberSort of(String code) {
		for (MemberSort sort : values())
			if (sort.code.equals(code))
				return sort;
		return null;
	}
}
