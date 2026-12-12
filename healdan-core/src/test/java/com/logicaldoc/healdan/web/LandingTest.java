// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.web;

import static org.junit.Assert.assertEquals;

import org.junit.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockServletContext;

import com.logicaldoc.healdan.AbstractHealdanTestCase;
import com.logicaldoc.healdan.setting.HealdanSettings;

public class LandingTest extends AbstractHealdanTestCase {

	private static MockHttpServletRequest request() {
		MockServletContext context = new MockServletContext();
		context.setContextPath("/healdan");
		MockHttpServletRequest request = new MockHttpServletRequest(context);
		request.setContextPath("/healdan");
		return request;
	}

	@Test
	public void testStartsInTheApp() throws Exception {
		assertEquals("/app/", Landing.APP);
		assertEquals("/healdan/app/", Landing.start(request()));
	}

	// Start In went with the Classic Interface (its removal spec section 5.3): a value an install still has is unread
	@Test
	public void testAStoredStartInIsIgnored() throws Exception {
		for (String value : new String[] { "classic", "app", "Classic", "other", "" }) {
			HealdanSettings.get().set("ui.start", value);
			assertEquals(value, "/healdan/app/", Landing.start(request()));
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
}
