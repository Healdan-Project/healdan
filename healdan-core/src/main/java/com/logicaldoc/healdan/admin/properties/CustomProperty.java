// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.properties;

import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

import com.logicaldoc.healdan.profile.PropertyKind;

/**
 * A property the firm added to the profile, as Settings &gt; Properties shows it.
 *
 * @param name its internal name, the attribute's, made once from the first label and never changed
 * @param label the name people see, which can change
 * @param kind what it holds, which never changes
 * @param choices a List's choices, in their order; empty for any other kind
 * @param documentsWithValue how many documents not in the Trash hold a value of it (shortcuts aside), set on the
 *        document or inherited from its folder
 * @param held true if a document or folder holds a value of it, of any type, in the Trash or not, so it can't be
 *        removed ({@link InUse})
 * @param classes the Classes it applies to, none for No Class; null for every Class
 * @param heldByClass how many documents (shortcuts aside) and folders hold a value of it, in the Trash or not, by
 *        their Class, a blank one counting as the Default Class; a Class with none isn't in it
 * @param hiddenClearable how many of those Clear Hidden Values would clear now ({@link CustomProperties#clearHidden})
 */
public record CustomProperty(String name, String label, PropertyKind kind, List<String> choices,
		long documentsWithValue, boolean held, List<String> classes, Map<String, Long> heldByClass,
		long hiddenClearable) {

	public CustomProperty {
		choices = List.copyOf(choices);
		classes = classes == null ? null : List.copyOf(classes);
		heldByClass = Collections.unmodifiableMap(new TreeMap<>(heldByClass));
	}
}
