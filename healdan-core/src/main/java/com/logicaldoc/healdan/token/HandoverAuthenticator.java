// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.token;

import org.springframework.stereotype.Component;

import com.logicaldoc.core.security.Client;
import com.logicaldoc.core.security.authentication.AbstractAuthenticator;
import com.logicaldoc.core.security.authentication.AuthenticationException;
import com.logicaldoc.core.security.authentication.DefaultAuthenticator;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.util.spring.Context;

/**
 * Signs a person in from a handover code (the helper's Save page spec, section 7.1). A redeem opens its CE session
 * through {@link Handovers#redeem}, which hands CE's sign-in chain a one-time key that stands for the token's person,
 * on this thread only. This authenticator accepts that key and no other in its form: any other key starting
 * {@link Handovers#PREFIX} is refused, so nobody can sign in by making up a key. A key not in its form is left to the
 * authenticators after this one.
 */
@Component("handoverAuthenticator")
public class HandoverAuthenticator extends AbstractAuthenticator {

	/** Why a key in a handover's form was refused: it isn't the pending one */
	static final String NOT_PENDING = "handovernotpending";

	@Override
	public User authenticate(String username, String password) throws AuthenticationException {
		return null;
	}

	@Override
	public User pickUser(String username) {
		return null;
	}

	@Override
	public User authenticate(String username, String password, String key, Client client)
			throws AuthenticationException {
		if (key == null || !key.startsWith(Handovers.PREFIX))
			return null;
		// Refused as a stale device token is: it doesn't count against the address, nor put the key in a counter's name
		Handovers.Pending pending = Handovers.PENDING.get();
		if (pending == null || !pending.key().equals(key))
			throw new TokenRefusedException(this, NOT_PENDING);

		// The chain's own refusals (disabled, expired, outside working hours, legals) count as a key sign-in's do
		User user = pending.user();
		Context.get(DefaultAuthenticator.class).validateUser(user);
		return user;
	}
}
