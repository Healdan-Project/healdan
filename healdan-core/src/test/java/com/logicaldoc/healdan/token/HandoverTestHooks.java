// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.token;

import java.time.Clock;
import java.time.Duration;

/**
 * Moves the clock {@link Handovers} times its codes and its throttle by. It lives in the test sources, so it ships in
 * the test-jar, which healdan-api's tests use.
 * <p>
 * The clock is static, so a test that moves it must call {@link #reset} when it ends (an {@code @After} method), or
 * it leaks into the next test class.
 */
public final class HandoverTestHooks {

	private HandoverTestHooks() {
	}

	/**
	 * Moves the clock handover codes and the throttle are timed by, as if that much time had passed, until
	 * {@link #reset}. Each call moves it further.
	 *
	 * @param by how far to move it
	 */
	public static void passTime(Duration by) {
		Handovers.clock = Clock.offset(Handovers.clock, by);
	}

	/**
	 * @return how many handover codes are kept, expired ones included until the next is issued
	 */
	public static int codesKept() {
		return Handovers.get().size();
	}

	/**
	 * @return how many codes one token may ask for in a minute
	 */
	public static int perMinute() {
		return Handovers.PER_MINUTE;
	}

	/** Goes back to the system's clock */
	public static void reset() {
		Handovers.clock = Clock.systemUTC();
	}
}
