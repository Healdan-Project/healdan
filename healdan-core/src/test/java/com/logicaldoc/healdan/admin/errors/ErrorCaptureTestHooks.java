// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.errors;

import java.util.List;

import org.apache.logging.log4j.core.LoggerContext;

/**
 * What other packages' tests use of {@link ErrorCapture}: a capture attached to a logging context of the test's own,
 * and the errors it caught.
 */
public final class ErrorCaptureTestHooks {

	private ErrorCaptureTestHooks() {
	}

	/**
	 * @param logging a context of the test's own
	 * @return a new capture attached to it; {@link ErrorCapture#detach()} takes it off
	 */
	public static ErrorCapture attachedTo(LoggerContext logging) {
		ErrorCapture capture = new ErrorCapture();
		capture.attach(logging);
		return capture;
	}

	/**
	 * @param capture a capture
	 * @return the errors it caught since the last call, oldest first
	 */
	public static List<CapturedError> drain(ErrorCapture capture) {
		return capture.drain(Integer.MAX_VALUE);
	}
}
