// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.about;

/**
 * One row of About's Environment tab, in the scopes the Classic Interface's Environment tab lists, its value as
 * {@link EnvironmentMask#shown} gives it.
 *
 * @param scope {@code system} for an environment variable, {@code java} for a Java system property, {@code database}
 *        for what the database's driver says of it
 * @param name the variable's, property's or fact's name
 * @param value what About shows of its value: {@link EnvironmentMask#MASK} for a secret, empty for an empty value
 */
public record EnvironmentRow(String scope, String name, String value) {

	/** An environment variable's scope */
	public static final String SYSTEM = "system";

	/** A Java system property's scope */
	public static final String JAVA = "java";

	/** The database driver's facts' scope */
	public static final String DATABASE = "database";
}
