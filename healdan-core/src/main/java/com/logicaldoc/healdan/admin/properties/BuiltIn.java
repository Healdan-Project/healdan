// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.properties;

import com.logicaldoc.healdan.HealdanRuleException;

/**
 * A change of custom properties named one of the profile's own (Admin app Stage 2 spec section 7.7, Review Focus 1
 * and 2): nothing on Settings &gt; Properties changes, retypes, moves or removes a built-in property. The route's
 * {@code 409 built-in}.
 */
public class BuiltIn extends HealdanRuleException {

	private static final long serialVersionUID = 1L;

	/**
	 * @param label the built-in property, as people see it
	 */
	public BuiltIn(String label) {
		super("%s is built in, so it can't be changed, moved or removed here.".formatted(label));
	}
}
