// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.app;

import static org.junit.Assert.assertEquals;

import java.util.Set;

import org.junit.Test;

import jakarta.websocket.Endpoint;
import jakarta.websocket.EndpointConfig;
import jakarta.websocket.Session;
import jakarta.websocket.server.ServerApplicationConfig;
import jakarta.websocket.server.ServerEndpoint;

/**
 * Tomcat deploys only the endpoints the web app's {@link ServerApplicationConfig} returns, so {@link NoWebSockets}
 * returns none, whatever the scan found (the Classic Interface's removal spec, section 6.2).
 */
public class NoWebSocketsTest {

	/** Stands for an endpoint a class extends, as the scan would find one */
	public static class AnEndpoint extends Endpoint {
		@Override
		public void onOpen(Session session, EndpointConfig config) {
			// Never opened
		}
	}

	/** Stands for upstream's annotated endpoint, <code>EventEndpoint</code> at <code>/wk-event</code> */
	@ServerEndpoint("/wk-event")
	public static class AnAnnotatedEndpoint {
	}

	@Test
	public void testDeploysNoEndpointConfig() {
		ServerApplicationConfig config = new NoWebSockets();
		assertEquals(Set.of(), config.getEndpointConfigs(Set.of(AnEndpoint.class)));
	}

	@Test
	public void testDeploysNoAnnotatedEndpoint() {
		ServerApplicationConfig config = new NoWebSockets();
		assertEquals(Set.of(), config.getAnnotatedEndpointClasses(Set.of(AnAnnotatedEndpoint.class)));
	}
}
