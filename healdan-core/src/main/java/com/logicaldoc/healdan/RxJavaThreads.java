// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan;

import java.lang.reflect.InvocationTargetException;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.config.BeanDefinition;
import org.springframework.beans.factory.config.BeanFactoryPostProcessor;
import org.springframework.beans.factory.config.ConfigurableListableBeanFactory;
import org.springframework.stereotype.Component;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;

/**
 * Stops RxJava's threads as the web app stops. Infinispan, the second-level cache, brings RxJava in, whose schedulers
 * start their threads as the class loads and never stop them, so Tomcat warned at every shutdown that the web app had
 * failed to stop {@code RxCachedWorkerPoolEvictor-1}. The session factory, whose region factory runs Infinispan,
 * depends on this bean ({@link Order}), so the schedulers start before Infinispan and stop after it. They start again
 * with the next context, as in the tests, where one JVM makes many.
 * <p>
 * Healdan doesn't use RxJava itself and doesn't compile against it, so it's called by name, and nothing happens where
 * it's missing.
 */
@Component(RxJavaThreads.BEAN)
public class RxJavaThreads {

	static final String BEAN = "healdanRxJavaThreads";

	/** The bean whose shutdown stops Infinispan */
	static final String SESSION_FACTORY = "sessionFactory";

	static final String SCHEDULERS = "io.reactivex.rxjava3.schedulers.Schedulers";

	private static final Logger log = LoggerFactory.getLogger(RxJavaThreads.class);

	@PostConstruct
	void start() {
		schedulers("start");
	}

	@PreDestroy
	void stop() {
		schedulers("shutdown");
	}

	private static void schedulers(String method) {
		Class<?> schedulers;
		try {
			schedulers = Class.forName(SCHEDULERS, true, RxJavaThreads.class.getClassLoader());
		} catch (ClassNotFoundException e) {
			return;
		}
		try {
			schedulers.getMethod(method).invoke(null);
		} catch (ReflectiveOperationException | LinkageError e) {
			// A throw from RxJava itself arrives wrapped by the reflective call
			Throwable cause = e instanceof InvocationTargetException ite && ite.getCause() != null ? ite.getCause() : e;
			log.warn("Couldn't {} RxJava's schedulers: {}", method, cause.toString(), cause);
		}
	}

	/**
	 * Makes the session factory depend on {@link RxJavaThreads} and {@link InfinispanThreads}, so both are destroyed
	 * after it. A bean factory post-processor of its own, as Spring makes these before it can call
	 * {@code @PostConstruct} and {@code @PreDestroy}.
	 */
	@Component
	static class Order implements BeanFactoryPostProcessor {

		@Override
		public void postProcessBeanFactory(ConfigurableListableBeanFactory beanFactory) {
			if (!beanFactory.containsBeanDefinition(SESSION_FACTORY))
				return;
			BeanDefinition sessionFactory = beanFactory.getBeanDefinition(SESSION_FACTORY);
			List<String> dependsOn = new ArrayList<>();
			if (sessionFactory.getDependsOn() != null)
				dependsOn.addAll(Arrays.asList(sessionFactory.getDependsOn()));
			for (String bean : List.of(BEAN, InfinispanThreads.BEAN))
				if (beanFactory.containsBeanDefinition(bean) && !dependsOn.contains(bean))
					dependsOn.add(bean);
			sessionFactory.setDependsOn(dependsOn.toArray(String[]::new));
		}
	}
}
