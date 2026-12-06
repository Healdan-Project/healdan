// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.signin;

import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.logicaldoc.core.PersistenceException;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.core.security.user.UserHistory;
import com.logicaldoc.core.security.user.UserListener;
import com.logicaldoc.healdan.security.StoredPassword;

/**
 * Voids an account's live password reset links when its password changes, whatever changes it: an administrator's
 * Reset Password, the person's own Change Password, the forced change at sign-in or a link itself. A link asked for
 * before the change then can't undo it. The links are voided in the save's transaction, so a save that rolls back
 * voids nothing. A failure here is logged and never stops the save. CE creates it by reflection, hence the public
 * no-arg constructor.
 */
public class PasswordResetUserListener implements UserListener {

	static final String PASSWORD_CHANGED = "healdan.passwordResets.passwordChanged";

	private static final Logger log = LoggerFactory.getLogger(PasswordResetUserListener.class);

	public PasswordResetUserListener() {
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
			return;
		try {
			String stored = StoredPassword.before(user, dictionary);
			if (stored != null && !stored.equals(user.getPassword()))
				dictionary.put(PASSWORD_CHANGED, Boolean.TRUE);
		} catch (RuntimeException | PersistenceException e) {
			log.warn("Couldn't check whether the password of user {} changed", user.getId(), e);
		}
	}

	@Override
	public void afterSave(User user, UserHistory transaction, Map<String, Object> dictionary)
			throws PersistenceException {
		if (!Boolean.TRUE.equals(dictionary.get(PASSWORD_CHANGED)))
			return;
		try {
			PasswordResets.voidLinks(user.getId());
		} catch (RuntimeException e) {
			log.warn("Couldn't void the password reset links of user {}", user.getId(), e);
		}
	}
}
