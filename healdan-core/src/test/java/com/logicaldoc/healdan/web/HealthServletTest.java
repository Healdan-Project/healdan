// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.web;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.net.InetAddress;
import java.net.ServerSocket;

import org.junit.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import com.logicaldoc.healdan.AbstractHealdanTestCase;
import com.logicaldoc.util.config.ContextProperties;
import com.logicaldoc.util.spring.Context;

public class HealthServletTest extends AbstractHealdanTestCase {

	private static int status(String local, String remote) throws Exception {
		MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/health");
		request.setLocalAddr(local);
		request.setRemoteAddr(remote);
		MockHttpServletResponse response = new MockHttpServletResponse();
		new HealthServlet().service(request, response);
		assertNull("an HTTP session", request.getSession(false));
		return response.getStatus();
	}

	@Test
	public void testTheDatabaseAnswers() throws Exception {
		assertEquals(200, status("127.0.0.1", "127.0.0.1"));
		assertEquals(200, status("0:0:0:0:0:0:0:1", "0:0:0:0:0:0:0:1"));
	}

	@Test
	public void testOnlyTheServerItselfIsAnswered() throws Exception {
		assertEquals(404, status("172.18.0.3", "192.0.2.1"));
		// As X-Forwarded-For can have it
		assertEquals(404, status("172.18.0.3", "127.0.0.1"));
		// As a proxy on the server has it
		assertEquals(404, status("127.0.0.1", "192.0.2.1"));
	}

	// One that takes the connection and never answers, as a server whose disk stalled
	@Test
	public void testTheDatabaseNeverAnswers() throws Exception {
		ContextProperties config = Context.get().getConfig();
		String url = config.getProperty("jdbc.url");
		try (ServerSocket silent = new ServerSocket(0, 50, InetAddress.getLoopbackAddress())) {
			config.setProperty("jdbc.url", "jdbc:postgresql://%s:%d/healdan"
					.formatted(silent.getInetAddress().getHostAddress(), silent.getLocalPort()));
			long start = System.nanoTime();
			assertEquals(503, status("127.0.0.1", "127.0.0.1"));
			assertTrue("gave up within the health check's 10 seconds", System.nanoTime() - start < 8_000_000_000L);
		} finally {
			config.setProperty("jdbc.url", url);
		}
	}

	@Test
	public void testTheDatabaseIsDown() throws Exception {
		ContextProperties config = Context.get().getConfig();
		String url = config.getProperty("jdbc.url");
		int closed;
		try (ServerSocket socket = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
			closed = socket.getLocalPort();
		}
		try {
			config.setProperty("jdbc.url", "jdbc:postgresql://127.0.0.1:%d/healdan".formatted(closed));
			assertEquals(503, status("127.0.0.1", "127.0.0.1"));
		} finally {
			config.setProperty("jdbc.url", url);
		}
	}
}
