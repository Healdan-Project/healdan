// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.util.List;

import org.apache.logging.log4j.Level;
import org.junit.Test;
import org.springframework.context.support.AbstractApplicationContext;

import com.logicaldoc.core.runtime.Aspect;
import com.logicaldoc.core.runtime.RunLevel;
import com.logicaldoc.core.security.Client;
import com.logicaldoc.core.security.Session;
import com.logicaldoc.core.security.SessionManager;
import com.logicaldoc.core.threading.ThreadPools;
import com.logicaldoc.healdan.support.HealdanFixtures;
import com.logicaldoc.healdan.support.LogCapture;

/**
 * At shutdown, the sessions still open end before LogicalDOC's thread pools stop. Each session's end records a
 * sign-out, whose event goes to the EventCollector pool: CE stopped the pools first, and logged "EventCollector pool
 * was shutdown or not is not available" for each session.
 */
public class ShutdownOrderTest extends AbstractHealdanTestCase {

	private final HealdanFixtures fx = new HealdanFixtures();

	@Test
	public void testOpenSessionsEndBeforeThePoolsStop() throws Exception {
		String user = fx.user("normal").getUsername();
		// As on a server, where it's on: the sign-in's own event starts the EventCollector pool
		RunLevel.current().setAspect(Aspect.EVENTSGATHERING, true);
		String sid = SessionManager.get().newSession(user, HealdanFixtures.PASSWORD, (Client) null).getSid();

		try (LogCapture pools = LogCapture.of(ThreadPools.class, Level.INFO);
				LogCapture sessions = LogCapture.of(SessionManager.class, Level.INFO)) {
			((AbstractApplicationContext) context).close();

			// This session's end, which names it by its id's end
			String killed = "Killed session " + Session.sidLabel(sid) + " of user " + user + " ";
			assertTrue(sessions.lines().toString(), sessions.lines().stream().anyMatch(l -> l.contains(killed)));
			// The pool its sign-out went to was running when the pools stopped: none starts after
			assertTrue(pools.lines().toString(),
					pools.lines().contains("INFO Killing all the threads of pool EventCollector"));
			assertEquals(List.of(), pools.lines().stream().filter(l -> l.startsWith("ERROR")).toList());
		}
	}
}
