// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan;

import java.time.Duration;
import java.util.List;
import java.util.regex.Pattern;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import jakarta.annotation.PreDestroy;

/**
 * Waits for Infinispan's threads to end as the web app stops. Infinispan is Hibernate's second-level cache, whose
 * region factory makes the only cache manager there is. The manager's stop tells its pools' threads to end and returns
 * without waiting for them, and Tomcat looks for threads left running milliseconds later. The last thread of the
 * blocking pool, which clears expired entries, loads a class as it ends, which can mean opening its jar again, so
 * Tomcat warned at some shutdowns that the web app had failed to stop {@code blocking-thread--p3-t2}. The session
 * factory depends on this bean ({@link RxJavaThreads.Order}), so the wait starts once Infinispan has stopped.
 * <p>
 * It joins the threads, found by their names, rather than wait for the pools' termination: the pool reports itself
 * terminated before its last thread has ended.
 */
@Component(InfinispanThreads.BEAN)
public class InfinispanThreads {

	static final String BEAN = "healdanInfinispanThreads";

	private static final Logger log = LoggerFactory.getLogger(InfinispanThreads.class);

	/** For all the threads together. They end within milliseconds, unless one hangs */
	private static final Duration LIMIT = Duration.ofSeconds(5);

	/** Infinispan's names: the pool's component, the node, which is empty here, the pool's number and the thread's */
	private static final Pattern NAME = Pattern.compile(".+-thread-.*-p\\d+-t\\d+");

	@PreDestroy
	void stop() {
		List<Thread> left = awaitEnd(LIMIT);
		if (!left.isEmpty())
			log.warn("Infinispan's threads haven't ended: {}", left.stream().map(Thread::getName).toList());
	}

	/**
	 * Waits for every thread of Infinispan's to end
	 *
	 * @param limit how long to wait for all of them
	 * @return those still running at the limit, or when the wait is interrupted
	 */
	static List<Thread> awaitEnd(Duration limit) {
		long end = System.nanoTime() + limit.toNanos();
		List<Thread> threads = running();
		try {
			for (Thread thread : threads)
				thread.join(Duration.ofNanos(end - System.nanoTime()));
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
		}
		return threads.stream().filter(Thread::isAlive).toList();
	}

	/**
	 * @return the live threads of Infinispan's pools
	 */
	static List<Thread> running() {
		return Thread.getAllStackTraces().keySet().stream()
				.filter(t -> t.isAlive() && NAME.matcher(t.getName()).matches()).toList();
	}
}
