// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.time.Duration;
import java.util.List;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import org.hibernate.SessionFactory;
import org.hibernate.engine.spi.SessionFactoryImplementor;
import org.infinispan.hibernate.cache.v62.InfinispanRegionFactory;
import org.infinispan.manager.EmbeddedCacheManager;
import org.junit.Test;
import org.springframework.context.support.AbstractApplicationContext;

import com.logicaldoc.util.spring.Context;

/**
 * The context's close waits for the threads of the second-level cache's pools to end; Tomcat warned at some shutdowns
 * that {@code blocking-thread--p3-t2} was still running.
 */
public class InfinispanThreadsTest extends AbstractHealdanTestCase {

	@Test
	public void testTheCloseWaitsForAThreadSlowToEnd() throws Exception {
		CompletableFuture<Thread> started = new CompletableFuture<>();
		cacheManager().executor().submit(() -> {
			started.complete(Thread.currentThread());
			endASecondAfterTheInterrupt();
		});
		Thread thread = started.get(10, TimeUnit.SECONDS);
		assertTrue(thread.getName(), thread.getName().startsWith("blocking-thread-"));

		((AbstractApplicationContext) context).close();

		assertEquals(List.of(), InfinispanThreads.running());
	}

	@Test
	public void testTheWaitHasALimit() throws Exception {
		// The context's own pools would be running still
		((AbstractApplicationContext) context).close();
		CountDownLatch end = new CountDownLatch(1);
		Thread thread = Thread.ofPlatform().daemon().name("blocking-thread--p0-t1").start(() -> {
			try {
				end.await();
			} catch (InterruptedException e) {
				// Ends
			}
		});
		try {
			assertEquals(List.of(thread), InfinispanThreads.awaitEnd(Duration.ofMillis(100)));
		} finally {
			end.countDown();
			thread.join();
		}
		assertEquals(List.of(), InfinispanThreads.awaitEnd(Duration.ZERO));
	}

	/** Hibernate's region factory's, the only one there is */
	private static EmbeddedCacheManager cacheManager() {
		SessionFactoryImplementor factory = Context.get(SessionFactory.class).unwrap(SessionFactoryImplementor.class);
		return ((InfinispanRegionFactory) factory.getCache().getRegionFactory()).getCacheManager();
	}

	/**
	 * Stands in for the pool's last thread, which loads a class as it ends: the pool's stop interrupts it, and it ends
	 * later all the same.
	 */
	private static void endASecondAfterTheInterrupt() {
		try {
			Thread.sleep(Duration.ofMinutes(1));
		} catch (InterruptedException e) {
			long end = System.nanoTime() + Duration.ofSeconds(1).toNanos();
			while (System.nanoTime() < end)
				Thread.onSpinWait();
		}
	}
}
