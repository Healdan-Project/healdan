// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.signin;

import java.time.Clock;
import java.time.Duration;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import com.logicaldoc.core.communication.EMail;

/**
 * Lets a test move the clock {@link PasswordResets} times its links by, wait for the emails it sends on their own
 * thread, and read a token from an email. It lives in the test sources, so it ships in the test-jar, which
 * healdan-api's tests use. Call {@link #reset} when the test ends.
 */
public final class PasswordResetTestHooks {

	private static final Pattern LINK = Pattern.compile(Pattern.quote(PasswordResets.LINK_PATH) + "([A-Za-z0-9_-]+)");

	private PasswordResetTestHooks() {
	}

	/**
	 * Moves the clock as if that much time had passed, until {@link #reset}. Each call moves it further.
	 *
	 * @param by how far to move it
	 */
	public static void passTime(Duration by) {
		PasswordResets.clock = Clock.offset(PasswordResets.clock, by);
	}

	/**
	 * Waits for the emails {@link PasswordResets#request} has started to be handed on, or to fail.
	 *
	 * @throws InterruptedException if the wait is interrupted
	 */
	public static void settle() throws InterruptedException {
		for (Thread thread : PasswordResets.SENDING.toArray(new Thread[0]))
			thread.join(10_000);
	}

	/** Puts the system clock back */
	public static void reset() {
		PasswordResets.clock = Clock.systemUTC();
	}

	/**
	 * @param email a reset email
	 * @return the token in its link
	 */
	public static String tokenIn(EMail email) {
		Matcher matcher = LINK.matcher(email.getMessageText());
		if (!matcher.find())
			throw new IllegalArgumentException("No reset link in the email");
		return matcher.group(1);
	}
}
