// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import java.lang.reflect.Field;

import org.apache.cxf.BusFactory;
import org.junit.Test;

/**
 * Starting the API's servlet leaves no CXF bus in a {@code ThreadLocal} of the thread that starts it, which on a server
 * is Tomcat's start-up thread, living until the shutdown: Tomcat's check for leaks then reported it as SEVERE at every
 * shutdown. Nor does a request leave one on the thread that serves it.
 */
public class ApiThreadBusTest extends ApiTestCase {

	@Test
	public void testTheServletsStartLeavesNoThreadBus() throws Exception {
		// setUp started the servlet on this thread
		assertNull(threadBus());
	}

	@Test
	public void testARequestLeavesNoThreadBus() throws Exception {
		assertEquals(200, get("/api/v1/server").send().status());
		assertNull(threadBus());
	}

	/** @return what CXF keeps in this thread's {@code ThreadLocal}, which nothing public reads */
	private static Object threadBus() throws ReflectiveOperationException {
		Field threadBus = BusFactory.class.getDeclaredField("THREAD_BUS");
		threadBus.setAccessible(true);
		return ((ThreadLocal<?>) threadBus.get(null)).get();
	}
}
