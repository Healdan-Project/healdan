// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.web.listener;

import static org.junit.Assert.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;

import org.junit.Test;

import com.logicaldoc.web.LogCapture;
import com.logicaldoc.web.UploadServlet;

import jakarta.servlet.http.HttpSession;
import jakarta.servlet.http.HttpSessionEvent;

/**
 * Healdan: the end of an HTTP session asks {@link UploadServlet} for nothing, as nothing uploads since
 * {@code /upload} went. CE asked it to clear the session's uploads, which warned
 * {@code Empty SID, cannot identify the upload folder to clear} at the end of every session that never signed in,
 * many times a day on a running server, and at debug logged a signed-in session's upload folder, whose name is the
 * session's whole id.
 */
public class ApplicationListenerTest {

	@Test
	public void testSessionWithoutSidEndsQuietly() {
		assertEquals(List.of(), uploadLinesAtTheEndOf(null));
	}

	@Test
	public void testSessionWithBlankSidEndsQuietly() {
		assertEquals(List.of(), uploadLinesAtTheEndOf(" "));
	}

	@Test
	public void testSignedInSessionEndsQuietly() {
		assertEquals(List.of(), uploadLinesAtTheEndOf("5f0c2a9e-1b7d-4c3e-9a8f-2d6e4b1c7a90"));
	}

	/** Every line {@link UploadServlet}'s logger writes, down to debug, as the session ends */
	private static List<String> uploadLinesAtTheEndOf(String sid) {
		HttpSession session = mock(HttpSession.class);
		when(session.getAttribute("sid")).thenReturn(sid);

		try (LogCapture log = new LogCapture(UploadServlet.class)) {
			new ApplicationListener().sessionDestroyed(new HttpSessionEvent(session));
			return log.messages();
		}
	}
}
