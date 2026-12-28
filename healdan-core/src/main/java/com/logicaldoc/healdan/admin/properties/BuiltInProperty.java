// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.properties;

/**
 * One of the profile's own properties, as Settings &gt; Properties' Built In tab shows it, read-only.
 *
 * @param name the attribute's name, such as {@code docclass}
 * @param label the name people see (Matter's follows the firm's word for a matter)
 * @param source the key of the sentence that says where its value comes from: one of this record's {@code SOURCE_}
 *        constants, which the Admin app's strings hold
 * @param emailsOnly true for a property of emails only, which other documents never show
 */
public record BuiltInProperty(String name, String label, String source, boolean emailsOnly) {

	/** Client and Matter: from the matter the document is filed in */
	public static final String SOURCE_MATTER = "admin.properties.builtIn.source.matter";

	/** Class: the Class list, set on a folder for what's filed in it, else the Default Class */
	public static final String SOURCE_CLASS = "admin.properties.builtIn.source.class";

	/** Subclass: the chosen Class's Subclasses, set on a folder or the document */
	public static final String SOURCE_SUBCLASS = "admin.properties.builtIn.source.subclass";

	/** Author and Typist: the person who files the document, until someone changes it */
	public static final String SOURCE_FILER = "admin.properties.builtIn.source.filer";

	/** Comments: typed on the document */
	public static final String SOURCE_TYPED = "admin.properties.builtIn.source.typed";

	/** The old document number: brought in from the firm's earlier system */
	public static final String SOURCE_LEGACY = "admin.properties.builtIn.source.legacy";

	/** The email fields: read from the email when it's filed */
	public static final String SOURCE_EMAIL = "admin.properties.builtIn.source.email";
}
