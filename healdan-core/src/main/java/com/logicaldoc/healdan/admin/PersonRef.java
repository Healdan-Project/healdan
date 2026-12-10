// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin;

import com.logicaldoc.core.security.user.User;

/**
 * A person named in another of the Admin app's records, as {@code openapi-admin.yaml}'s {@code PersonBrief} names one.
 *
 * @param id their user id
 * @param username their username
 * @param name their first and last name, as {@link PersonNames#of(String, String, String)} gives it
 */
public record PersonRef(long id, String username, String name) {

	/**
	 * @param user an account
	 * @return it, named as {@link PersonNames#of(User)} names it
	 */
	public static PersonRef of(User user) {
		return new PersonRef(user.getId(), user.getUsername(), PersonNames.of(user));
	}
}
