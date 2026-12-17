// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.security;

import java.util.Map;

import com.logicaldoc.core.PersistenceException;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.core.security.user.UserDAO;
import com.logicaldoc.core.security.user.UserHistory;
import com.logicaldoc.core.security.user.UserListener;

/**
 * A new account may sign in as nobody (issue #391). LogicalDOC keeps who may sign in as someone by username, and a
 * deleted account's username is free at once while the lists that name it stay, so a new account given it would
 * otherwise get the old one's leave. Whatever makes the account, its username is taken off every list first, in the
 * transaction that makes it. CE creates this by reflection, hence the public no-arg constructor.
 */
public class ImpersonatorUserListener implements UserListener {

	public ImpersonatorUserListener() {
		// Instantiated by CE
	}

	@Override
	public void afterLoad(User user, Map<String, Object> dictionary) throws PersistenceException {
		// Nothing to do
	}

	@Override
	public void beforeSave(User user, UserHistory transaction, Map<String, Object> dictionary)
			throws PersistenceException {
		if (user.getId() == 0)
			UserDAO.get().jdbcUpdate("delete from ld_impersonator where ld_username = :username",
					Map.of("username", user.getUsername()));
	}

	@Override
	public void afterSave(User user, UserHistory transaction, Map<String, Object> dictionary)
			throws PersistenceException {
		// Nothing to do
	}
}
