// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.properties;

/**
 * Lets a test act at the end of a Settings &gt; Properties change's transaction, before it commits, such as fail it
 * there. In the test-jar, for other modules' tests. A test that sets it calls {@link #reset} when it ends.
 */
public final class PropertiesTestHooks {

	private PropertiesTestHooks() {
	}

	/**
	 * @param seam run at the end of a Class or Subclass change's transaction; null for nothing
	 */
	public static void beforeClassCommit(Runnable seam) {
		ClassOptions.beforeCommit = seam;
	}

	/**
	 * @param seam run at the end of a custom property change's transaction; null for nothing
	 */
	public static void beforePropertyCommit(Runnable seam) {
		CustomProperties.beforeCommit = seam;
	}

	/** Runs nothing at either commit */
	public static void reset() {
		ClassOptions.beforeCommit = null;
		CustomProperties.beforeCommit = null;
	}
}
