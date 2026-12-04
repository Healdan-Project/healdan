// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan;

import static org.junit.Assert.assertEquals;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CyclicBarrier;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.junit.Test;

import com.logicaldoc.core.searchengine.SearchEngine;

/**
 * CE's Indexer and Index Optimizer start at the same moment, 30 minutes after a start, and each first asks whether the
 * index is locked. The check takes the lock for an instant, so two at once used to find each other's: the task that
 * did skipped its run and logged "Index locked".
 */
public class SearchEngineLockTest extends AbstractHealdanTestCase {

	private static final int TASKS = 4;

	private static final int ROUNDS = 500;

	@Test
	public void testChecksAtOnceFindNoLock() throws Exception {
		SearchEngine engine = SearchEngine.get();
		CyclicBarrier together = new CyclicBarrier(TASKS);
		ExecutorService pool = Executors.newFixedThreadPool(TASKS);
		try {
			List<Future<Integer>> tasks = new ArrayList<>();
			for (int t = 0; t < TASKS; t++) {
				boolean unlocks = t == 0;
				tasks.add(pool.submit(() -> {
					int locked = 0;
					for (int i = 0; i < ROUNDS; i++) {
						together.await(10, TimeUnit.SECONDS);
						if (engine.isLocked())
							locked++;
						// As a task does when it ends
						if (unlocks)
							engine.unlock();
					}
					return locked;
				}));
			}
			int locked = 0;
			for (Future<Integer> task : tasks)
				locked += task.get(60, TimeUnit.SECONDS);
			assertEquals("checks that found the index locked", 0, locked);
		} finally {
			pool.shutdownNow();
		}
	}
}
