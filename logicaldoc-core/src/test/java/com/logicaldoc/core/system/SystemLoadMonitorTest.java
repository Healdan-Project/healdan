// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.core.system;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.apache.commons.lang3.reflect.FieldUtils;
import org.junit.Test;

import com.logicaldoc.core.AbstractCoreTestCase;
import com.logicaldoc.util.spring.Context;

/**
 * The load monitor's thread has ended once the monitor is stopped, as the context closes. CE only told it to stop,
 * and it noticed at its next check, a second later: after Tomcat's check for threads the web app had left running,
 * which warned of it at every shutdown.
 */
public class SystemLoadMonitorTest extends AbstractCoreTestCase {

	@Test
	public void testStopEndsTheThread() throws Exception {
		SystemLoadMonitor monitor = Context.get(SystemLoadMonitor.class);
		Thread tracker = (Thread) FieldUtils.readField(monitor, "tracker", true);
		assertTrue(tracker.isAlive());

		monitor.stop();

		assertFalse(tracker.isAlive());
	}
}
