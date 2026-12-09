// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.properties;

import java.util.List;

import com.logicaldoc.healdan.admin.FieldRefusal;

/**
 * A name another word of the list has, compared trimmed and without case (Admin app Stage 2 spec section 7.7): a
 * field refusal of {@code name} with the code {@link FieldRefusal#TAKEN}, the route's {@code 422 name-taken}.
 */
public class NameTaken extends FieldRefusal {

	private static final long serialVersionUID = 1L;

	/**
	 * @param message the sentence, which names the word that has it
	 */
	public NameTaken(String message) {
		this(ClassOptions.NAME_FIELD, message);
	}

	/**
	 * @param field the form's field, such as a custom property's {@code choices}
	 * @param message the sentence, which names the word that has it
	 */
	public NameTaken(String field, String message) {
		super(List.of(new Field(field, TAKEN, message)));
	}
}
