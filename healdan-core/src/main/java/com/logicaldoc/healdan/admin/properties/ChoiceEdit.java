// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.properties;

/**
 * One choice of a List property as an edit leaves it, in the list's new order. A choice the list has now that no edit
 * names as its {@code from} is removed.
 *
 * @param from the choice as it is now; null for a new choice
 * @param to its name after the edit, trimmed by the edit; the same as {@code from} for a choice kept as it is
 */
public record ChoiceEdit(String from, String to) {

	/**
	 * @param name a choice
	 * @return the choice kept as it is
	 */
	public static ChoiceEdit keep(String name) {
		return new ChoiceEdit(name, name);
	}

	/**
	 * @param name a new choice
	 * @return the choice added
	 */
	public static ChoiceEdit add(String name) {
		return new ChoiceEdit(null, name);
	}
}
