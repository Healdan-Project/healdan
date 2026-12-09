// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.properties;

import com.logicaldoc.core.metadata.Attribute;

/**
 * What a custom property holds (Admin app Stage 2 spec section 7.7), each one of LogicalDOC's attribute types and
 * editors. A property's kind is chosen once, when it's added, and never changes.
 */
public enum PropertyKind {

	/** Text, typed in: {@code STRING} with the plain editor */
	TEXT(Attribute.Type.STRING, Attribute.EDITOR_DEFAULT),

	/** A number, which may have decimals: {@code DOUBLE}, the API's {@code decimal} */
	NUMBER(Attribute.Type.DOUBLE, Attribute.EDITOR_DEFAULT),

	/** A date and time: {@code DATE} */
	DATE(Attribute.Type.DATE, Attribute.EDITOR_DEFAULT),

	/** Yes or no: {@code BOOLEAN} */
	YES_NO(Attribute.Type.BOOLEAN, Attribute.EDITOR_DEFAULT),

	/** One of the property's choices: {@code STRING} with the list editor, its choices the profile set's options */
	LIST(Attribute.Type.STRING, Attribute.EDITOR_LISTBOX),

	/** A person: {@code USER}, which holds the user's id */
	PERSON(Attribute.Type.USER, Attribute.EDITOR_DEFAULT);

	private final Attribute.Type type;

	private final int editor;

	PropertyKind(Attribute.Type type, int editor) {
		this.type = type;
		this.editor = editor;
	}

	/**
	 * @return the attribute type a new property of this kind gets
	 */
	public Attribute.Type type() {
		return type;
	}

	/**
	 * @return the editor a new property of this kind gets
	 */
	public int editor() {
		return editor;
	}

	/**
	 * @param attribute an attribute of the profile
	 * @return its kind: a {@code STRING} with the list editor and a set holding its options is a List, an
	 *         {@code INTEGER} (which only LogicalDOC's own editor makes) a Number; null for one of no kind here (a
	 *         section, a folder or a document)
	 */
	public static PropertyKind of(Attribute attribute) {
		if (attribute == null || attribute.getType() == null)
			return null;
		return switch (attribute.getType()) {
		case STRING -> attribute.getEditor() == Attribute.EDITOR_LISTBOX && attribute.getSetId() != null ? LIST : TEXT;
		case INTEGER, DOUBLE -> NUMBER;
		case DATE -> DATE;
		case BOOLEAN -> YES_NO;
		case USER -> PERSON;
		default -> null;
		};
	}
}
