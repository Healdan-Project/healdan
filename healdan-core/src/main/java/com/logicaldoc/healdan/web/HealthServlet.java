// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.web;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Properties;
import java.util.Set;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.logicaldoc.util.config.ContextProperties;
import com.logicaldoc.util.spring.Context;

import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * What the image's health check asks: {@code 200} while the database answers, {@code 503} while it doesn't, with no
 * HTTP session and nothing logged above debug. It asks on a connection of its own, which gives up after a few seconds:
 * the pool's may be dead since the database restarted, and a wait for a free one has no end. As each request opens a
 * connection, only the server itself is answered, and anyone else gets {@code 404}.
 * <p>
 * It's under {@code /api/}, past ApiServlet, as CE's security chain, which leaves {@code /api/} alone, starts a session
 * on other addresses.
 */
@WebServlet("/api/health")
public class HealthServlet extends HttpServlet {

	private static final long serialVersionUID = 1L;

	private static final Logger log = LoggerFactory.getLogger(HealthServlet.class);

	private static final Set<String> LOOPBACK = Set.of("127.0.0.1", "::1", "0:0:0:0:0:0:0:1");

	/** Seconds for the connection, and for each answer on it: under the health check's 10 together */
	private static final String SECONDS = "3";

	@Override
	protected void doGet(HttpServletRequest request, HttpServletResponse response) {
		// The local address too, as X-Forwarded-For from a trusted proxy's network can name any remote one. Only the
		// status is set: sendError would draw the error page, which starts a session
		if (!LOOPBACK.contains(request.getLocalAddr()) || !LOOPBACK.contains(request.getRemoteAddr()))
			response.setStatus(HttpServletResponse.SC_NOT_FOUND);
		else
			response.setStatus(
					databaseAnswers() ? HttpServletResponse.SC_OK : HttpServletResponse.SC_SERVICE_UNAVAILABLE);
	}

	private static boolean databaseAnswers() {
		ContextProperties config = Context.get().getConfig();
		Properties connection = new Properties();
		connection.setProperty("user", config.getProperty("jdbc.username"));
		connection.setProperty("password", config.getProperty("jdbc.password"));
		connection.setProperty("loginTimeout", SECONDS);
		connection.setProperty("socketTimeout", SECONDS);
		try (Connection con = DriverManager.getConnection(config.getProperty("jdbc.url"), connection);
				Statement statement = con.createStatement()) {
			statement.execute("select 1");
			return true;
		} catch (SQLException e) {
			log.debug("The database doesn't answer the health check", e);
			return false;
		}
	}
}
