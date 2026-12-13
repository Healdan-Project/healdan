// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api;

import com.logicaldoc.core.security.Session;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.healdan.token.ApiToken;
import com.logicaldoc.healdan.token.Handovers;

/**
 * Who is making the current API request, as {@link TokenFilter} signed it in
 * (spec section 5.3), with a device token or on the web-session route (M6 spec
 * section 8.1). Resources take the user from here, never from a cookie or a
 * {@code sid}.
 *
 * @param user the caller, with its groups
 * @param session the CE session the token is bound to, or the browser's web
 *        session
 * @param token the token's row; null on the web-session route, which is no
 *        device, but for a session a handover code opened, whose caller is the
 *        token it came from
 */
public record Caller(User user, Session session, ApiToken token) {

	private static final ThreadLocal<Caller> CURRENT = new ThreadLocal<>();

	/**
	 * @return the caller of the request this thread is serving
	 * @throws IllegalStateException outside a request that was signed in,
	 *         such as in a {@link Public} one
	 */
	public static Caller current() {
		Caller caller = CURRENT.get();
		if (caller == null)
			throw new IllegalStateException("No signed-in API request is running on this thread");
		return caller;
	}

	/**
	 * @return true if a handover code opened the caller's session (the helper's
	 *         Save page spec, section 7.1a): it may do only what its device
	 *         token may
	 */
	public boolean handedOver() {
		return Handovers.handedOver(session);
	}

	static void set(Caller caller) {
		CURRENT.set(caller);
	}

	static void clear() {
		CURRENT.remove();
	}
}
