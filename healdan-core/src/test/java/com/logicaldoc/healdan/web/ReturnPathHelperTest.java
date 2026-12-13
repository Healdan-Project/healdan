// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.web;

import static org.junit.Assert.assertEquals;

import org.junit.Test;

/**
 * Where a handover lands: a page under <code>/helper/</code>, never anywhere else on the server or off it.
 */
public class ReturnPathHelperTest {

	@Test
	public void testKept() {
		for (String path : new String[] { "/helper/save", "/helper/save?name=A", "/helper/",
				"/helper/save?name=Lease+draft&format=docx", "/helper/save?name=%27x%27" })
			assertEquals(path, ReturnPath.safeHelper(path));
	}

	@Test
	public void testRefused() {
		for (String path : new String[] { "/helper/../admin/", "/helper//x", "//evil.example", "/app/", "/admin/",
				"https://evil.example/helper/", "/helper", "/helperx/", "/Helper/save", "//helper/save",
				"/helper/save?x=..", "/helper/\\evil", "/helper/x'+alert(1)+'", "/helper/x\"",
				"/helper/</script><script>", "/helper/x;y", "/helper/x:y", "/helper/x\ny", "/helper/x y",
				// A browser takes an encoded dot as a dot when it resolves a path, so these would climb out too
				"/helper/%2e%2e/admin/", "/helper/%2E./admin/", "/helper/.%2e/admin/", null, "",
				"/helper/" + "a".repeat(ReturnPath.MAX_LENGTH - "/helper/".length() + 1) })
			assertEquals(String.valueOf(path), "/helper/save", ReturnPath.safeHelper(path));
	}

	@Test
	public void testLongestKept() {
		String path = "/helper/" + "a".repeat(ReturnPath.MAX_LENGTH - "/helper/".length());
		assertEquals(path, ReturnPath.safeHelper(path));
	}
}
