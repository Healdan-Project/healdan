// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.profile;

import java.util.List;

/**
 * A property a search folder's rule can hold a condition on (the built-in property conditions design, section 8), as
 * {@link PropertyScope#forRule} and {@link PropertyScope#forAnyRule} list them. A built-in one is only ever this: it's
 * never a property column, nor a filter of a list or a search.
 *
 * @param column the property, in the form a column has: a condition is a {@code PropertyFilter} on it
 * @param classes the Classes a custom property applies to; null for every Class, as for every built-in one
 * @param builtIn true for one of the profile's own properties
 * @param emailsOnly true for a property of emails only, which no other document meets a condition on
 */
public record RuleProperty(PropertyColumn column, List<String> classes, boolean builtIn, boolean emailsOnly) {
}
