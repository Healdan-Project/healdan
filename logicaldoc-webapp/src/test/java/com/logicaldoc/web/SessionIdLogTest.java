// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.web;

import static org.junit.Assert.assertTrue;

import org.junit.Test;

import com.logicaldoc.core.security.Session;
import com.logicaldoc.web.service.SecurityServiceImpl;

/**
 * The log names a session by the end of its id, as the whole id lets anyone who reads the log act as its user.
 */
public class SessionIdLogTest extends AbstractWPTestCase {

	@Test
	public void testTheClassicInterfacesSignOut() {
		String sid = guiSession.getSid();
		try (LogCapture log = new LogCapture(SecurityServiceImpl.class)) {
			new SecurityServiceImpl().logout();

			assertHas(log, "User admin logged out and closed session " + Session.sidLabel(sid));
			assertLacks(log, sid);
		}
	}

	/** The clean-up of a session's upload folder, which the folder's name is the session's id */
	@Test
	public void testTheUploadFoldersCleanUp() {
		String sid = guiSession.getSid();
		try (LogCapture log = new LogCapture(UploadServlet.class)) {
			new UploadServlet().onSessionClosed(sid);

			assertHas(log, "Delete temprary upload folder of session " + Session.sidLabel(sid) + " closed");
			assertLacks(log, sid);
		}
	}

	private static void assertHas(LogCapture log, String line) {
		assertTrue(line + " in " + log.messages(), log.messages().contains(line));
	}

	private static void assertLacks(LogCapture log, String text) {
		assertTrue(text + " in " + log.messages(), log.messages().stream().noneMatch(l -> l.contains(text)));
	}
}
