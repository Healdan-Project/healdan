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
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.w3c.dom.Element;
import org.w3c.dom.NodeList;

import com.logicaldoc.core.searchengine.SearchEngine;
import com.logicaldoc.core.searchengine.StandardSearchEngine;
import com.logicaldoc.core.security.Client;
import com.logicaldoc.core.security.Session;
import com.logicaldoc.core.security.SessionManager;
import com.logicaldoc.core.security.SessionStatus;
import com.logicaldoc.core.security.authentication.AuthenticationChain;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.core.security.user.UserEvent;
import com.logicaldoc.core.security.user.UserHistoryDAO;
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

			assertLogged(log, "INFO Created new session " + Session.sidLabel(sid) + " for user " + user);
			assertLogged(log, "INFO Killed session " + Session.sidLabel(sid) + " of user " + user);
			assertNoSid(log, sid);
		}
	}

	@Test
	public void testASessionThatExpires() throws Exception {
		Session session = signIn(fx.user("normal").getUsername());
		// The capture first, so the session timeout watchdog can't expire it unseen
		try (LogCapture log = LogCapture.of(Session.class, Level.INFO)) {
			session.setLastRenew(new Date(0));
			SessionManager.get().getStatus(session.getSid());

			assertLogged(log, "INFO Session " + Session.sidLabel(session.getSid()) + " expired");
			assertNoSid(log, session.getSid());
		}
	}

	/** Killing a session that already ended, as evicting one from memory does, signs nobody out again */
	@Test
	public void testKillingASessionThatEnded() throws Exception {
		User user = fx.user("normal");
		Session session = signIn(user.getUsername());
		session.setLastRenew(new Date(0));
		SessionManager.get().getStatus(session.getSid());
		assertEquals(SessionStatus.EXPIRED, session.getStatus());

		try (LogCapture managerLog = LogCapture.of(SessionManager.class, Level.INFO);
				LogCapture sessionLog = LogCapture.of(Session.class, Level.INFO)) {
			SessionManager.get().kill(session.getSid());

			assertEquals(List.of(), managerLog.lines());
			assertEquals(List.of(), sessionLog.lines());
		}
		assertEquals(SessionStatus.EXPIRED, session.getStatus());
		assertEquals(List.of(),
				UserHistoryDAO.get().findByUserIdAndEvent(user.getId(), UserEvent.LOGOUT.toString(), null));
	}

	/** The docs say to set SessionManager's logger to debug to look into a sign-in, so its debug lines keep the id too */
	@Test
	public void testSessionManagersDebugLines() throws Exception {
		String sid = signIn(fx.user("normal").getUsername()).getSid();
		MockHttpServletRequest request = new MockHttpServletRequest();
		try (LogCapture log = LogCapture.of(SessionManager.class, Level.DEBUG)) {
			SessionManager.get().saveSid(request, new MockHttpServletResponse(), sid);
			SessionManager.get().removeSid(request);

			assertLogged(log, "DEBUG Saved sid " + Session.sidLabel(sid));
			assertLogged(log, "DEBUG remove sid " + Session.sidLabel(sid));
			assertNoSid(log, sid);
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

	/** A session's whole id lets anyone who reads the log act as its user */
	private static void assertNoSid(LogCapture log, String sid) {
		assertTrue(sid + " in " + log.lines(), log.lines().stream().noneMatch(line -> line.contains(sid)));
	}
}
