// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.nio.file.Path;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.xml.parsers.DocumentBuilderFactory;

import org.apache.logging.log4j.Level;
import org.junit.Test;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import com.logicaldoc.core.searchengine.SearchEngine;
import com.logicaldoc.core.searchengine.StandardSearchEngine;
import com.logicaldoc.core.security.Client;
import com.logicaldoc.core.security.Session;
import com.logicaldoc.core.security.SessionManager;
import com.logicaldoc.core.security.authentication.AuthenticationChain;
import com.logicaldoc.healdan.support.HealdanFixtures;
import com.logicaldoc.healdan.support.LogCapture;

/**
 * A normal event, such as a sign-in, is logged as information: a warning means something unusual happened. CE logged
 * these as warnings.
 */
public class NormalEventsLogTest extends AbstractHealdanTestCase {

	private final HealdanFixtures fx = new HealdanFixtures();

	@Test
	public void testASignInAndASignOut() throws Exception {
		String user = fx.user("normal").getUsername();
		try (LogCapture log = LogCapture.of(SessionManager.class, Level.INFO)) {
			String sid = signIn(user).getSid();
			SessionManager.get().kill(sid);

			assertLogged(log, "INFO Created new session " + sid + " for user " + user);
			assertLogged(log, "INFO Killed session " + sid + " of user " + user);
		}
	}

	@Test
	public void testASessionThatExpires() throws Exception {
		Session session = signIn(fx.user("normal").getUsername());
		session.setLastRenew(new Date(0));
		try (LogCapture log = LogCapture.of(Session.class, Level.INFO)) {
			SessionManager.get().getStatus(session.getSid());

			assertLogged(log, "INFO Session " + session.getSid() + " expired");
		}
	}

	@Test
	public void testTheSignInChainsSetUp() {
		try (LogCapture log = LogCapture.of(AuthenticationChain.class, Level.INFO)) {
			new AuthenticationChain().init();

			assertLogged(log, "INFO Added authenticator ");
			assertLogged(log, "INFO Authentication chain initialized");
		}
	}

	@Test
	public void testTheIndexsUpkeep() {
		try (LogCapture log = LogCapture.of(StandardSearchEngine.class, Level.INFO)) {
			SearchEngine.get().optimize();
			SearchEngine.get().check();

			assertLogged(log, "INFO Started optimization of the index");
			assertLogged(log, "INFO Finished optimization of the index");
			assertLogged(log, "INFO Checking index");
			assertLogged(log, "INFO Finished checking index");
		}
	}

	/** The server's log.xml keeps the security package to warnings, so the loggers of these events need their own level */
	@Test
	public void testTheServersLogKeepsTheSignInLines() throws Exception {
		NodeList loggers = DocumentBuilderFactory.newInstance().newDocumentBuilder()
				.parse(Path.of("..", "logicaldoc-webapp", "src", "main", "resources", "log.xml").toFile())
				.getElementsByTagName("Logger");
		Map<String, String> levels = new HashMap<>();
		for (int i = 0; i < loggers.getLength(); i++) {
			Element logger = (Element) loggers.item(i);
			levels.put(logger.getAttribute("name"),
					logger.getAttribute("level") + " " + logger.getAttribute("additivity"));
		}

		// docker/entrypoint.sh adds these to a log.xml an earlier image made, where the package is still at warn
		assertEquals("warn true", levels.get("com.logicaldoc.core.security"));
		for (Class<?> source : List.of(SessionManager.class, Session.class, AuthenticationChain.class))
			assertEquals(source.getName(), "info true", levels.get(source.getName()));
	}

	private static Session signIn(String username) throws Exception {
		return SessionManager.get().newSession(username, HealdanFixtures.PASSWORD, (Client) null);
	}

	private static void assertLogged(LogCapture log, String start) {
		assertTrue(start + " in " + log.lines(), log.lines().stream().anyMatch(line -> line.startsWith(start)));
	}
}
