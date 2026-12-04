// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.core.util;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.sql.Connection;
import java.util.List;

import org.apache.commons.dbcp2.BasicDataSource;
import org.junit.Test;

/**
 * Closing the pool closes DBCP's data source, which is AutoCloseable but not Closeable: CE closed only a Closeable one,
 * so a server on DBCP, the default, kept its connections at shutdown, and Commons Pool's evictor thread ran on after
 * the web app stopped, which Tomcat warned of at every shutdown.
 */
public class ConnectionPoolTest {

	private static final String EVICTOR = "commons-pool-evictor";

	@Test
	public void testCloseClosesDbcp() throws Exception {
		DbcpConfiguration config = new DbcpConfiguration();
		config.setUrl("jdbc:hsqldb:mem:connectionpooltest");
		config.setUsername("sa");
		config.setPassword("");
		config.setMaxTotal(2);
		config.setMaxIdle(2);
		config.setInitialSize(1);
		// An evictor, as context.properties gives one
		config.setTimeBetweenEvictionRunsMillis(60_000L);
		config.setNumTestsPerEvictionRun(1);

		ConnectionPool pool = new ConnectionPool();
		pool.setImplementation("dbcp");
		pool.setDbcpConfig(config);
		pool.init();
		try (Connection connection = pool.getConnection()) {
			assertTrue(connection.isValid(1));
		}
		BasicDataSource dbcp = (BasicDataSource) pool.getWrappedDataSource();
		assertFalse(dbcp.isClosed());
		assertFalse("Commons Pool's evictor isn't running", evictors().isEmpty());

		pool.close();

		assertTrue(dbcp.isClosed());
		for (Thread evictor : evictors())
			evictor.join(10_000L);
		assertTrue(evictors().toString(), evictors().isEmpty());
	}

	private static List<Thread> evictors() {
		return Thread.getAllStackTraces().keySet().stream()
				.filter(t -> t.isAlive() && t.getName().startsWith(EVICTOR)).toList();
	}
}
