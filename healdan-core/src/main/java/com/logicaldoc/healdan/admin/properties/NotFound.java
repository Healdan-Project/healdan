// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.properties;

import com.logicaldoc.healdan.HealdanRuleException;

/**
 * The Class or Subclass a change names isn't in its list (any more): the route's {@code 404}.
 */
public class NotFound extends HealdanRuleException {

	private static final long serialVersionUID = 1L;

	/**
	 * @param message the sentence, which names what's missing
	 */
	public NotFound(String message) {
		super(message);
	}
}
