// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.profile;

import java.util.Objects;

import com.logicaldoc.healdan.HealdanRuleException;

/**
 * A store would file a Class, or a Class's Subclass, that no list offers (Admin app Stage 2 spec section 7.7, Review
 * Focus 2): one the store brings, new or changed, never one inherited or left as it was. It names the field, which
 * the API answers as {@code 422 validation} with the code {@code not-an-option}, as its own check of a list's value
 * does.
 */
public class NotOffered extends HealdanRuleException {

	private static final long serialVersionUID = 1L;

	/** The code the API answers with on the field */
	public static final String CODE = "not-an-option";

	private final String field;

	/**
	 * @param field the field as the route names it, such as {@code docclass} or {@code rule.docClass}
	 * @param message the sentence for the person filing
	 */
	public NotOffered(String field, String message) {
		super(message);
		this.field = Objects.requireNonNull(field, "field");
	}

	/**
	 * @return the field as the route names it
	 */
	public String field() {
		return field;
	}
}
