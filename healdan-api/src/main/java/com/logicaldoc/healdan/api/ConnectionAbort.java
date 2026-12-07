// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api;

import java.lang.reflect.Field;
import java.lang.reflect.Method;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import jakarta.servlet.ServletResponse;
import jakarta.servlet.ServletResponseWrapper;

/**
 * Ends an answer whose body has begun as a failed transfer: the connection is
 * closed with no end to the body (no terminating chunk), so a browser shows a
 * failed download rather than a complete one. A streamed body that fails
 * partway has no other way: CXF catches what a {@code StreamingOutput}
 * throws, writes the exception mapper's answer after the bytes already sent
 * and closes the body cleanly ({@code JAXRSOutInterceptor} 231 to 235 and
 * {@code handleWriteException}, then {@code MessageSenderEndingInterceptor}),
 * and the Servlet API has no abort.
 * <p>
 * It asks Tomcat for what its {@code ErrorReportValve} does to an answer that
 * failed once committed: {@code ActionCode.CLOSE_NOW} on the connector's
 * response, after which Tomcat writes nothing more ({@code Http11OutputBuffer}
 * sends no last chunk) and closes the connection. Tomcat's classes aren't on
 * Healdan's build path, so it reaches them by name. Anything else, such as a
 * test's mock or another container, is left as it is.
 */
final class ConnectionAbort {

	private static final Logger log = LoggerFactory.getLogger(ConnectionAbort.class);

	/** The field of Tomcat's {@code ResponseFacade} that holds the connector's response */
	private static final String FACADE_FIELD = "response";

	private ConnectionAbort() {
	}

	/**
	 * Closes the answer's connection at once, with what was sent so far, as a
	 * failed transfer.
	 *
	 * @param response the servlet's response, wrapped or not
	 * @return true if Tomcat was asked to close it; false where the response
	 *         isn't Tomcat's, which ends the body as usual
	 */
	static boolean closeNow(ServletResponse response) {
		Object inner = response;
		while (inner instanceof ServletResponseWrapper wrapper)
			inner = wrapper.getResponse();
		try {
			Object connector = field(inner, FACADE_FIELD);
			if (connector == null)
				return false;
			Object coyote = connector.getClass().getMethod("getCoyoteResponse").invoke(connector);
			Method action = action(coyote);
			if (action == null)
				return false;
			@SuppressWarnings({ "unchecked", "rawtypes" })
			Object closeNow = Enum.valueOf((Class<? extends Enum>) action.getParameterTypes()[0], "CLOSE_NOW");
			action.invoke(coyote, closeNow, null);
			return true;
		} catch (ReflectiveOperationException | RuntimeException e) {
			log.debug("Couldn't close the connection of a {}", inner == null ? null : inner.getClass().getName(), e);
			return false;
		}
	}

	/** @return the value of the named field of the object's class or a class above it; null if none has it */
	private static Object field(Object object, String name) throws ReflectiveOperationException {
		if (object == null)
			return null;
		for (Class<?> type = object.getClass(); type != null; type = type.getSuperclass()) {
			try {
				Field field = type.getDeclaredField(name);
				field.setAccessible(true);
				return field.get(object);
			} catch (NoSuchFieldException e) {
				// The class above may have it
			}
		}
		return null;
	}

	/** @return Coyote's {@code action(ActionCode, Object)}; null if the object has none */
	private static Method action(Object coyote) {
		if (coyote == null)
			return null;
		for (Method method : coyote.getClass().getMethods())
			if (method.getName().equals("action") && method.getParameterCount() == 2
					&& method.getParameterTypes()[0].isEnum())
				return method;
		return null;
	}
}
