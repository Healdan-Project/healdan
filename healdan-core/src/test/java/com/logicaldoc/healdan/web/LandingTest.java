// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.web;

import static org.junit.Assert.assertEquals;

import org.junit.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockServletContext;

import com.logicaldoc.core.security.user.Group;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.core.security.user.UserDAO;
import com.logicaldoc.healdan.AbstractHealdanTestCase;
import com.logicaldoc.healdan.setting.HealdanSettings;
import com.logicaldoc.healdan.support.HealdanFixtures;

public class LandingTest extends AbstractHealdanTestCase {

	private static MockHttpServletRequest request() {
		MockServletContext context = new MockServletContext();
		context.setContextPath("/healdan");
		MockHttpServletRequest request = new MockHttpServletRequest(context);
		request.setContextPath("/healdan");
		return request;
	}

	@Test
	public void testDefaults() throws Exception {
		assertEquals("/healdan/app/", Landing.start(request()));
		assertEquals("/app/", Landing.page());
		HealdanSettings.get().set(HealdanSettings.UI_START, "app");
		assertEquals("/app/", Landing.page());
	}

	@Test
	public void testClassic() throws Exception {
		HealdanSettings.get().set(HealdanSettings.UI_START, "classic");
		assertEquals("/healdan/frontend.jsp", Landing.start(request()));
		assertEquals("/frontend.jsp", Landing.page());
	}

	@Test
	public void testUnknownIsApp() throws Exception {
		for (String value : new String[] { "Classic", "other", "", " classic" }) {
			HealdanSettings.get().set(HealdanSettings.UI_START, value);
			assertEquals(value, "/app/", Landing.page());
		}
	}

	@Test
	public void testContextPathComesFromServer() throws Exception {
		for (String raw : new String[] { "/healdan;'x'", "/heal%64an" }) {
			MockHttpServletRequest request = request();
			request.setContextPath(raw);
			assertEquals(raw, "/healdan/app/", Landing.start(request));
		}
	}

	// The Classic Interface is for administrators only (user app gaps spec 10.4)
	@Test
	public void testClassicIsForAdministratorsOnly() throws Exception {
		HealdanFixtures fx = new HealdanFixtures();
		User clerk = fx.user("clerk");
		User boss = fx.user("boss", Group.GROUP_ADMIN);

		HealdanSettings.get().set(HealdanSettings.UI_START, "classic");
		assertEquals("/app/", Landing.page(clerk));
		assertEquals("/frontend.jsp", Landing.page(boss));
		// Not known: the setting, as before, and the gate sends a non-admin on
		assertEquals("/frontend.jsp", Landing.page(null));

		// Groups are read afresh, not from the object handed in
		User stale = UserDAO.get().findById(boss.getId(), true);
		User demoted = UserDAO.get().findById(boss.getId(), true);
		demoted.removeGroup(demoted.getGroups().stream().filter(g -> Group.GROUP_ADMIN.equals(g.getName()))
				.findFirst().orElseThrow().getId());
		UserDAO.get().store(demoted);
		assertEquals("/app/", Landing.page(stale));

		HealdanSettings.get().set(HealdanSettings.UI_START, "app");
		assertEquals("/app/", Landing.page(clerk));
		assertEquals("/app/", Landing.page(boss));
		assertEquals("/app/", Landing.page(null));
	}
}
