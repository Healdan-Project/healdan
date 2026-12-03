// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.people;

/**
 * The columns the Users list sorts by. Text sorts ignoring case, ties go by username whichever the order, and someone with
 * nothing in the column comes last whichever the order.
 */
public enum PeopleSort {

	/** Their name, as {@code PersonNames} gives it, ignoring case */
	NAME("name"),

	/** Their username, ignoring case */
	USERNAME("username"),

	/** Their groups' names but Everyone's, compared group by group as the list shows them; those in no other group last */
	GROUPS("groups"),

	/** How they sign in: password accounts, then provider accounts by their provider's label */
	SIGNS_IN_WITH("signsInWith"),

	/** Whether they can sign in: active, then blocked, then disabled */
	STATUS("status"),

	/** When they last signed in; those who never have last */
	LAST_SIGN_IN("lastSignIn"),

	/** How many signed-in devices they have */
	DEVICES("devices"),

	/** Their first name; those with none last */
	FIRST_NAME("firstName"),

	/** Their last name; those with none last */
	LAST_NAME("lastName"),

	/** Their email address; those with none last */
	EMAIL("email");

	private final String code;

	PeopleSort(String code) {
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
	public static PeopleSort of(String code) {
		for (PeopleSort sort : values())
			if (sort.code.equals(code))
				return sort;
		return null;
	}
}
