// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.web;

import com.logicaldoc.core.PersistenceException;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.healdan.security.AccessChecks;
import com.logicaldoc.healdan.setting.HealdanSettings;

import jakarta.servlet.http.HttpServletRequest;

/**
 * Where a plain sign-in lands, by the <code>ui.start</code> setting (M6 spec 8.4). The Classic Interface is for
 * administrators only (user app gaps spec 10.4), so where the person is known, anyone else lands in the app whatever the
 * setting says. The Classic Interface's page itself, <code>/frontend.jsp</code>, now sends everyone to the app
 * (<code>GoneServicesFilter</code>).
 */
public final class Landing {

	public static final String APP = "/app/";

	public static final String CLASSIC = "/frontend.jsp";

	private Landing() {
	}

	/** @return {@link #APP} or {@link #CLASSIC}, with no context path */
	public static String page() {
		return "classic".equals(HealdanSettings.get().uiStart()) ? CLASSIC : APP;
	}

	/**
	 * @param user who signed in, or null when that isn't known
	 * @return {@link #APP} for anyone outside the <code>admin</code> group, whatever the setting says; otherwise
	 *         {@link #page()}, with no context path
	 */
	public static String page(User user) {
		String page = page();
		if (user == null || APP.equals(page))
			return page;
		try {
			return AccessChecks.isAdmin(user) ? page : APP;
		} catch (PersistenceException e) {
			throw new IllegalStateException("Can't tell whether a person is an administrator", e);
		}
	}

	/** @return the context path and {@link #page()} */
	public static String start(HttpServletRequest request) {
		return request.getServletContext().getContextPath() + page();
	}
}
