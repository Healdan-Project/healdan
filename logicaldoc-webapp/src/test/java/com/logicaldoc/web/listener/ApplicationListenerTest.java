// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.web.listener;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.List;

import org.apache.logging.log4j.Level;
import org.junit.Test;

import com.logicaldoc.util.io.FileUtil;
import com.logicaldoc.web.AbstractWPTestCase;
import com.logicaldoc.web.LogCapture;
import com.logicaldoc.web.UploadServlet;

import jakarta.servlet.http.HttpSession;
import jakarta.servlet.http.HttpSessionEvent;

/**
 * Healdan: the end of an HTTP session that never signed in, which has no
 * {@code sid} and so no upload folder, logs nothing. CE asked
 * {@link UploadServlet} to clear its uploads anyway, which warned
 * {@code Empty SID, cannot identify the upload folder to clear} at the end of
 * every such session, many times a day on a running server. A signed-in
 * session's upload folder is still cleared.
 */
public class ApplicationListenerTest extends AbstractWPTestCase {

	@Test
	public void testSessionWithoutSidEndsQuietly() {
		assertEquals(List.of(), warningsAtTheEndOf(null));
	}

	@Test
	public void testSessionWithBlankSidEndsQuietly() {
		assertEquals(List.of(), warningsAtTheEndOf(" "));
	}

	@Test
	public void testSignedInSessionsUploadsAreCleared() throws IOException {
		String sid = guiSession.getSid();
		File uploads = new File(new File(FileUtil.tempDir(), "upload"), sid);
		uploads.mkdirs();
		Files.writeString(new File(uploads, "uploaded.txt").toPath(), "uploaded");
		assertTrue(uploads.exists());

		assertEquals(List.of(), warningsAtTheEndOf(sid));
		assertFalse(uploads.exists());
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
