// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.web;

import static org.junit.Assert.assertTrue;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Configurator;
import org.apache.logging.log4j.core.config.Property;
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
		try (Capture log = new Capture(SecurityServiceImpl.class)) {
			new SecurityServiceImpl().logout();

			log.assertHas("User admin logged out and closed session " + Session.sidLabel(sid));
			log.assertLacks(sid);
		}
	}

	/** The clean-up of a session's upload folder, which the folder's name is the session's id */
	@Test
	public void testTheUploadFoldersCleanUp() {
		String sid = guiSession.getSid();
		try (Capture log = new Capture(UploadServlet.class)) {
			new UploadServlet().onSessionClosed(sid);

			log.assertHas("Delete temprary upload folder of session " + Session.sidLabel(sid) + " closed");
			log.assertLacks(sid);
		}
	}

	/** Every line a class's logger writes while it's open, at debug and above */
	private static final class Capture extends AbstractAppender implements AutoCloseable {

		private final List<String> lines = new CopyOnWriteArrayList<>();

		private final Logger logger;

		private final Level level;

		Capture(Class<?> source) {
			super("capture-" + source.getName(), null, null, true, Property.EMPTY_ARRAY);
			logger = (Logger) LogManager.getLogger(source);
			level = logger.getLevel();
			Configurator.setLevel(logger.getName(), Level.DEBUG);
			start();
			logger.addAppender(this);
		}

		@Override
		public void append(LogEvent event) {
			lines.add(event.getMessage().getFormattedMessage());
		}

		void assertHas(String line) {
			assertTrue(line + " in " + lines, lines.contains(line));
		}

		void assertLacks(String text) {
			assertTrue(text + " in " + lines, lines.stream().noneMatch(l -> l.contains(text)));
		}

		@Override
		public void close() {
			logger.removeAppender(this);
			Configurator.setLevel(logger.getName(), level);
			stop();
		}
	}
}
