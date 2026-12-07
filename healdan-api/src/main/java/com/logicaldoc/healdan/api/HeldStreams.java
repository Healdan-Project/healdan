// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api;

import java.io.Closeable;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * What a route opened before its answer existed, for a streamed body to use,
 * such as a ZIP's first file: {@link ApiServlet} closes whatever is still held
 * once the request is over, so a body that never ran, or failed before it
 * took what was held, leaves nothing open. The thread's own, as Tomcat's
 * threads serve one request after another.
 */
final class HeldStreams {

	private static final Logger log = LoggerFactory.getLogger(HeldStreams.class);

	private static final ThreadLocal<List<Closeable>> HELD = ThreadLocal.withInitial(ArrayList::new);

	private HeldStreams() {
	}

	/**
	 * @param closeable something open, to close at the end of the request
	 *        unless {@link #release}d first
	 * @return the same
	 */
	static <T extends Closeable> T hold(T closeable) {
		HELD.get().add(closeable);
		return closeable;
	}

	/**
	 * @param closeable something held, which its taker now closes
	 * @return the same
	 */
	static <T extends Closeable> T release(T closeable) {
		HELD.get().remove(closeable);
		return closeable;
	}

	/** Closes what is still held, never throwing */
	static void closeAll() {
		List<Closeable> held = HELD.get();
		for (Closeable closeable : held) {
			try {
				closeable.close();
			} catch (IOException | RuntimeException e) {
				log.debug("Couldn't close a stream left at the end of a request", e);
			}
		}
		HELD.remove();
	}

	/** @return how many are held on this thread, for the tests */
	static int count() {
		return HELD.get().size();
	}
}
