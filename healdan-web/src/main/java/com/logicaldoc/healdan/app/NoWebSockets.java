// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.app;

import java.util.Set;

import jakarta.websocket.Endpoint;
import jakarta.websocket.server.ServerApplicationConfig;
import jakarta.websocket.server.ServerEndpointConfig;

/**
 * Keeps Tomcat from deploying any WebSocket endpoint (the Classic Interface's removal spec, section 6.2). When a web
 * app holds a {@link ServerApplicationConfig}, the container deploys only the endpoints its configs return, so this one
 * returns none, whatever the scan found. Upstream's <code>@ServerEndpoint("/wk-event")</code> on
 * <code>EventEndpoint</code> sent the Classic Interface its events, and its methods name GUI classes, which the WAR no
 * longer has. Healdan's apps use no WebSocket, so a new endpoint needs this class changed first.
 */
public class NoWebSockets implements ServerApplicationConfig {

	@Override
	public Set<ServerEndpointConfig> getEndpointConfigs(Set<Class<? extends Endpoint>> endpointClasses) {
		return Set.of();
	}

	@Override
	public Set<Class<?>> getAnnotatedEndpointClasses(Set<Class<?>> scanned) {
		return Set.of();
	}
}
