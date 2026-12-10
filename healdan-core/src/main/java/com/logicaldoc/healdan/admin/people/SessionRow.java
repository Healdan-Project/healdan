// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.people;

import java.time.Instant;
import java.util.Locale;

import com.logicaldoc.healdan.admin.PersonRef;

/**
 * A session open now, as Monitoring's Signed In lists it. Never LogicalDOC's session id, nor a token.
 *
 * @param key the session's own key for the Admin app, which {@link OpenSessions#signOut} takes: opaque, and not the
 *        session's id, from which a reader of it can't work the id out
 * @param person who it signed in as
 * @param through what they're signed in through
 * @param device for a device's session, the name its device token was given, such as
 *        {@code Healdan Helper on MacBook}; null for the browser's
 * @param signedIn when the session began
 * @param lastActive when it was last used
 * @param address the address it signed in from; null when that isn't known
 * @param own whether it's the reader's own session, which Sign Out refuses
 */
public record SessionRow(String key, PersonRef person, Through through, String device, Instant signedIn,
		Instant lastActive, String address, boolean own) {

	/** What a session is signed in through */
	public enum Through {
		/** Any session no device token opened or is bound to: a web page's above all */
		BROWSER,
		/** A device token: the Healdan Helper, an add-in or another program */
		DEVICE;

		/**
		 * @return its name in the API, {@code browser} or {@code device}
		 */
		public String code() {
			return name().toLowerCase(Locale.ROOT);
		}

		/**
		 * @param code a name in the API
		 * @return what it names; null for anything else
		 */
		public static Through of(String code) {
			for (Through through : values())
				if (through.code().equals(code))
					return through;
			return null;
		}
	}
}
