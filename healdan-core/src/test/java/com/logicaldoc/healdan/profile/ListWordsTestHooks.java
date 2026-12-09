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

	/**
	 * @param seam run on a writing thread each time it found the lock taken by a change; null for nothing
	 */
	public static void onBusyShare(Runnable seam) {
		ListWords.onBusyShare = seam;
	}

	/**
	 * @param seam run on a changing thread each time it found the lock taken by a write; null for nothing
	 */
	public static void onBusyChange(Runnable seam) {
		ListWords.onBusyChange = seam;
	}

	/**
	 * @param wait how long a write waits for a change of a list before it gives up
	 */
	public static void shareWait(java.time.Duration wait) {
		ListWords.shareWait = wait;
	}

	/** Forgets every rename noted, as a restart does */
	public static void forgetRenames() {
		ListWords.get().forgetRenames();
	}

	/** Runs nothing around the lock, and waits as long as a start does */
	public static void reset() {
		ListWords.afterShare = null;
		ListWords.onBusyShare = null;
		ListWords.onBusyChange = null;
		ListWords.shareWait = ListWords.SHARE_WAIT;
	}
}
