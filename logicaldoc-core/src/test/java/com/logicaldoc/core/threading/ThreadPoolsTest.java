// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.core.threading;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import com.logicaldoc.util.config.ContextProperties;

/**
 * Once the pools are shut down, as the context closes, no pool is handed out or
 * made (§3 of the shutdown order's design). CE made a new pool for a name it
 * hadn't seen, which nothing then stopped, and walked the pools without the
 * lock under which they're added.
 */
public class ThreadPoolsTest {

	/** How many pools the other thread makes at most */
	private static final int MAKE = 20_000;

	private ThreadPools pools;

	@Before
	public void setUp() throws IOException {
		pools = new ThreadPools();
		pools.config = new ContextProperties(new ByteArrayInputStream(new byte[0]));
	}

	@After
	public void tearDown() {
		pools.shutdown();
	}

	@Test
	public void testNoPoolAfterShutdown() {
		ThreadPoolExecutor before = assertMade("Before");
		pools.shutdown();

		assertTrue(before.isShutdown());
		assertThrows(ThreadPoolNotAvailableException.class, () -> pools.getPool("Before"));
		// Nor for a name it hadn't seen
		assertThrows(ThreadPoolNotAvailableException.class, () -> pools.getPool("After"));
		assertNull(pools.execute(() -> null, "After"));
		assertNull(pools.schedule(() -> null, "After", 1L));
	}

	@Test
	public void testNoPoolOutlivesAShutdownWhilePoolsAreMade() throws Exception {
		List<ThreadPoolExecutor> made = new ArrayList<>();
		CountDownLatch making = new CountDownLatch(100);
		Thread maker = new Thread(() -> {
			try {
				for (int i = 0; i < MAKE; i++) {
					made.add(pools.getPool("Pool" + i));
					making.countDown();
				}
			} catch (ThreadPoolNotAvailableException e) {
				// The pools are shut down
			}
		}, "ThreadPoolsTest-maker");
		maker.start();
		assertTrue("The other thread made no pools", making.await(10, TimeUnit.SECONDS));

		pools.shutdown();
		maker.join(30_000L);

		assertFalse("The other thread still makes pools", maker.isAlive());
		// Read after the join, which shows this thread every pool it made
		for (ThreadPoolExecutor pool : made)
			assertTrue("A pool made during the shutdown still runs", pool.isShutdown());
	}

	private ThreadPoolExecutor assertMade(String name) {
		try {
			return pools.getPool(name);
		} catch (ThreadPoolNotAvailableException e) {
			throw new AssertionError(e);
		}
	}
}
