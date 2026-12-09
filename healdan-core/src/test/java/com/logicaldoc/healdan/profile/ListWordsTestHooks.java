// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.profile;

/**
 * Lets a test act once a write of a word holds the lists' lock shared ({@link ListWords#share}), such as hold the
 * filing there while a rename starts. In the test-jar, for other packages' and modules' tests. A test that sets it
 * calls {@link #reset} when it ends.
 */
public final class ListWordsTestHooks {

	private ListWordsTestHooks() {
	}

	/**
	 * @param seam run on the writing thread just after it took the lock shared; null for nothing
	 */
	public static void afterShare(Runnable seam) {
		ListWords.afterShare = seam;
	}

	/**
	 * @return the lock's key, for a test that looks for a wait on it in {@code pg_locks}
	 */
	public static long lockKey() {
		return ListWords.LOCK_KEY;
	}

	/** Runs nothing after the lock is taken */
	public static void reset() {
		ListWords.afterShare = null;
	}
}
