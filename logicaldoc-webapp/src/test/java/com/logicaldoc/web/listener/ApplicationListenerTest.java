// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.web.listener;

import static org.junit.Assert.assertEquals;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.util.List;

import org.apache.logging.log4j.Level;
import org.junit.Test;

import com.logicaldoc.web.LogCapture;
import com.logicaldoc.web.UploadServlet;

import jakarta.servlet.http.HttpSession;
import jakarta.servlet.http.HttpSessionEvent;

/**
 * Healdan: the end of an HTTP session that never signed in, which has no
 * {@code sid} and so no upload folder, logs nothing. CE asked
 * {@link UploadServlet} to clear its uploads anyway, which warned
 * {@code Empty SID, cannot identify the upload folder to clear} at the end of
 * every such session, many times a day on a running server.
 */
public class ApplicationListenerTest {

	@Test
	public void testSessionWithoutSidEndsQuietly() {
		assertEquals(List.of(), warningsAtTheEndOf(null));
	}

	@Test
	public void testSessionWithBlankSidEndsQuietly() {
		assertEquals(List.of(), warningsAtTheEndOf(" "));
	}

	private static List<String> warningsAtTheEndOf(String sid) {
		HttpSession session = mock(HttpSession.class);
		when(session.getAttribute("sid")).thenReturn(sid);

		try (LogCapture log = new LogCapture(UploadServlet.class)) {
			new ApplicationListener().sessionDestroyed(new HttpSessionEvent(session));
			return log.messages(Level.WARN);
		}
	}
}
