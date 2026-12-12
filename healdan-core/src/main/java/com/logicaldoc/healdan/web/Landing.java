// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.web;

import jakarta.servlet.http.HttpServletRequest;

/**
 * Where a plain sign-in lands: the User app, for everyone. Start In (<code>ui.start</code>), which could send an
 * administrator to the Classic Interface, went with it (the Classic Interface's removal spec section 5.3); an install
 * that has the setting keeps it, unread.
 */
public final class Landing {

	public static final String APP = "/app/";

	private Landing() {
	}

	/** @return the context path, as the server has it, and {@link #APP} */
	public static String start(HttpServletRequest request) {
		return request.getServletContext().getContextPath() + APP;
	}
}
