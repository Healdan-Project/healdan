// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.web;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import org.junit.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

import jakarta.servlet.annotation.WebFilter;

public class RetiredSignInRoutesFilterTest {

	private static final String[] PATHS = { "/pswrecovery", "/login/login", "/login/security", "/login/info" };

	@Test
	public void testAnswersNotFound() throws Exception {
		for (String path : PATHS) {
			MockHttpServletRequest request = new MockHttpServletRequest("POST", path);
			MockHttpServletResponse response = new MockHttpServletResponse();
			MockFilterChain chain = new MockFilterChain();
			new RetiredSignInRoutesFilter().doFilter(request, response, chain);
			assertEquals(path, 404, response.getStatus());
			assertEquals(path, "", response.getContentAsString());
			assertNull(path, chain.getRequest());
		}
	}

	@Test
	public void testCoversTheFourPaths() {
		assertEquals(java.util.Set.of(PATHS),
				java.util.Set.of(RetiredSignInRoutesFilter.class.getAnnotation(WebFilter.class).value()));
	}
}
