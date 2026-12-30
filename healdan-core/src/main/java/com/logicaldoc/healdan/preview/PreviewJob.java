// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.preview;

import java.time.LocalDateTime;
import java.util.OptionalInt;

/**
 * A file version waiting to be converted to PDF ahead of time (spec section 7.1).
 *
 * @param docId the document
 * @param fileVersion the file version, as in {@code ld_version.ld_fileversion}
 * @param attempts how many tries have failed so far
 * @param lastError the message of the last failure, null if none
 * @param created when it was queued, exactly as the database holds it; queueing a replaced file again changes it
 */
public record PreviewJob(long docId, String fileVersion, int attempts, String lastError,
		LocalDateTime created) {

	/**
	 * A try that timed out would most likely time out again, unless the
	 * timeout has been raised since.
	 *
	 * @param timeout the timeout now in force, in seconds
	 * @return true if the last try timed out under a timeout at least as long;
	 *         also when its message says no timeout
	 */
	public boolean timesOutAt(int timeout) {
		if (attempts < 1 || lastError == null || !lastError.contains("timed out"))
			return false;
		OptionalInt after = LibreOfficeRunner.timedOutAfter(lastError);
		return after.isEmpty() || after.getAsInt() >= timeout;
	}
}
