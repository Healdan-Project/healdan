// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan;

import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.List;

import org.junit.Test;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.context.support.AbstractApplicationContext;

/**
 * RxJava's threads, which Infinispan brings in, stop as the context closes, after the session factory has stopped
 * Infinispan; Tomcat warned at every shutdown that {@code RxCachedWorkerPoolEvictor-1} was still running.
 */
public class RxJavaThreadsTest extends AbstractHealdanTestCase {

	private static final String EVICTOR = "RxCachedWorkerPoolEvictor";

	@Test
	public void testTheSessionFactoryDependsOnIt() {
		ConfigurableListableBeanFactory factory = ((AbstractApplicationContext) context).getBeanFactory();
		String[] dependsOn = factory.getBeanDefinition(RxJavaThreads.SESSION_FACTORY).getDependsOn();
		assertTrue(Arrays.toString(dependsOn),
				dependsOn != null && Arrays.asList(dependsOn).contains(RxJavaThreads.BEAN));
	}

	@Test
	public void testItsThreadsStopWithTheContext() throws Exception {
		assertTrue("RxJava's evictor isn't running", !evictors().isEmpty());

		((AbstractApplicationContext) context).close();

		for (Thread evictor : evictors())
			evictor.join(10_000L);
		assertTrue(evictors().toString(), evictors().isEmpty());
	}

	private static List<Thread> evictors() {
		return Thread.getAllStackTraces().keySet().stream()
				.filter(t -> t.isAlive() && t.getName().startsWith(EVICTOR)).toList();
	}
}
