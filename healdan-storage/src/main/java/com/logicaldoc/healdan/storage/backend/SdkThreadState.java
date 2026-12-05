// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.storage.backend;

import java.lang.reflect.Field;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import software.amazon.awssdk.core.interceptor.Context;
import software.amazon.awssdk.core.interceptor.ExecutionAttributes;
import software.amazon.awssdk.core.interceptor.ExecutionInterceptor;

/**
 * Leaves nothing of the AWS SDK's on the thread that called it. The SDK's XML parser, which reads S3's error answers
 * and listings, keeps a factory in a {@code ThreadLocal} of each thread that parsed one, never cleared: on Tomcat's
 * request threads, which live until the shutdown, Tomcat's check for leaks reported it as SEVERE at every shutdown
 * after a call to S3 that had parsed XML. This interceptor clears it as each call ends, on the thread that made it, so
 * a parse makes its factory afresh.
 * <p>
 * The {@code ThreadLocal} is private to the SDK, so it's found by name; where a version of the SDK has it no longer,
 * nothing is cleared, which {@code S3BackendTest} catches.
 */
final class SdkThreadState implements ExecutionInterceptor {

	static final SdkThreadState INSTANCE = new SdkThreadState();

	static final String XML_PARSER = "software.amazon.awssdk.protocols.query.unmarshall.XmlDomParser";

	private static final Logger log = LoggerFactory.getLogger(SdkThreadState.class);

	/** The parser's {@code ThreadLocal}, or null if it can't be found */
	private static final ThreadLocal<?> XML_FACTORY = xmlFactory();

	private SdkThreadState() {
	}

	@Override
	public void afterExecution(Context.AfterExecution context, ExecutionAttributes executionAttributes) {
		clear();
	}

	@Override
	public void onExecutionFailure(Context.FailedExecution context, ExecutionAttributes executionAttributes) {
		clear();
	}

	static void clear() {
		if (XML_FACTORY != null)
			XML_FACTORY.remove();
	}

	/** @return the parser's {@code ThreadLocal}, or null if it can't be found */
	static ThreadLocal<?> xmlFactory() {
		try {
			Field field = Class.forName(XML_PARSER, true, SdkThreadState.class.getClassLoader())
					.getDeclaredField("FACTORY");
			field.setAccessible(true);
			return (ThreadLocal<?>) field.get(null);
		} catch (ReflectiveOperationException | RuntimeException | LinkageError e) {
			log.warn("The AWS SDK's XML parser keeps its factory where Healdan can't clear it: {}", e.toString());
			return null;
		}
	}
}
