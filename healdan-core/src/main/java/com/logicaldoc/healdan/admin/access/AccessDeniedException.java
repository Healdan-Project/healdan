// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.access;

import com.logicaldoc.core.HealdanVetoException;

/**
 * Refuses a change of permissions because of who asks, not what they ask for: they don't hold Security on the item,
 * or it's a template's folder, which only the Admin app changes. The API answers it {@code 403 forbidden}, where a
 * rule's refusal is {@code 409 refused}, so it isn't a {@code HealdanRuleException}. The message is written for the
 * person, who sees it as it is.
 */
public class AccessDeniedException extends HealdanVetoException {

	private static final long serialVersionUID = 1L;

	public AccessDeniedException(String message) {
		super(message);
	}
}
