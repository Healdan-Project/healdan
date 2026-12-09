// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.profile;

import java.time.Duration;

/**
 * Lets a test see a writer of the profile's template find its row taken ({@link ProfileTemplateLock}), and shorten how
 * long it tries. In the test-jar, for other packages' and modules' tests. A test that sets it calls {@link #reset} when it
 * ends.
 */
public final class ProfileTemplateLockTestHooks {

	private ProfileTemplateLockTestHooks() {
	}

	/**
	 * @param seam run on a writing thread each time it found the template's row taken; null for nothing
	 */
	public static void onBusy(Runnable seam) {
		ProfileTemplateLock.onBusy = seam;
	}

	/**
	 * @param wait how long a writer tries for the row before it gives up
	 */
	public static void waitFor(Duration wait) {
		ProfileTemplateLock.wait = wait;
	}

	/** Runs nothing when the row is taken, and tries as long as a change does */
	public static void reset() {
		ProfileTemplateLock.onBusy = null;
		ProfileTemplateLock.wait = ProfileTemplateLock.WAIT;
	}
}
