// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.properties;

import com.logicaldoc.healdan.HealdanRuleException;

/**
 * The Default Class can't be removed (Admin app Stage 2 spec section 7.7): every document nothing gives a Class gets
 * it. The route's {@code 409 is-default}.
 */
public class IsDefault extends HealdanRuleException {

	private static final long serialVersionUID = 1L;

	/**
	 * @param docClass the Class
	 */
	public IsDefault(String docClass) {
		super("Class %s is the Default Class, so it can't be removed. Choose another Default Class on Settings > Firm first."
				.formatted(docClass));
	}
}
