// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.web;

import static org.junit.Assert.assertEquals;

import java.util.Optional;

import org.junit.Test;
import org.springframework.mock.web.MockHttpServletRequest;

import com.logicaldoc.healdan.web.OldLink.Kind;

/** What the Classic Interface's old links name (issue #345), and what CE is left to answer */
public class OldLinkTest {

	/**
	 * @param servletPath <code>/display</code> or <code>/frontend.jsp</code>
	 * @param pathInfo what follows <code>/display</code>, or null
	 * @param query the query, or null
	 */
	private static MockHttpServletRequest request(String servletPath, String pathInfo, String query) {
		MockHttpServletRequest request = new MockHttpServletRequest("GET",
				servletPath + (pathInfo == null ? "" : pathInfo));
		request.setServletPath(servletPath);
		request.setPathInfo(pathInfo);
		if (query != null) {
			request.setQueryString(query);
			for (String pair : query.split("&")) {
				int equals = pair.indexOf('=');
				request.addParameter(equals < 0 ? pair : pair.substring(0, equals),
						equals < 0 ? "" : pair.substring(equals + 1));
			}
		}
		return request;
	}

	private static Optional<OldLink> of(String servletPath, String pathInfo, String query) {
		return OldLink.of(request(servletPath, pathInfo, query));
	}

	@Test
	public void testTheQuery() {
		OldLink doc = new OldLink(Kind.DOCUMENT, 5);
		OldLink folder = new OldLink(Kind.FOLDER, 7);
		assertEquals(Optional.of(doc), of("/display", null, "docId=5"));
		assertEquals(Optional.of(doc), of("/frontend.jsp", null, "docId=5"));
		assertEquals(Optional.of(folder), of("/display", null, "folderId=7"));
		assertEquals(Optional.of(folder), of("/frontend.jsp", null, "folderId=7&locale=en"));
		// As the Classic Interface reads them: docId first
		assertEquals(Optional.of(doc), of("/frontend.jsp", null, "folderId=7&docId=5"));
		// What a sign-in adds
		assertEquals(Optional.of(doc), of("/frontend.jsp", null, "docId=5&locale=en&tenant=default"));
		assertEquals(Optional.of(new OldLink(Kind.DOCUMENT, 7)), of("/frontend.jsp", null, "docId=007"));
		assertEquals(Optional.of(new OldLink(Kind.DOCUMENT, 999999999999999999L)),
				of("/display", null, "docId=999999999999999999"));
	}

	// CE's path form, with or without the query a sign-in adds; the query's id comes first
	@Test
	public void testThePathForm() {
		assertEquals(Optional.of(new OldLink(Kind.DOCUMENT, 5)), of("/display", "/docId/5", null));
		assertEquals(Optional.of(new OldLink(Kind.FOLDER, 7)), of("/display", "/folderId/7", null));
		assertEquals(Optional.of(new OldLink(Kind.DOCUMENT, 5)), of("/display", "/docId/5", "locale=en"));
		assertEquals(Optional.of(new OldLink(Kind.DOCUMENT, 5)), of("/display", "/docId/5", "docId=5&locale=en"));
		assertEquals(Optional.of(new OldLink(Kind.DOCUMENT, 6)), of("/display", "/folderId/7", "docId=6"));
	}

	// CE answers these as before
	@Test
	public void testLeftToCE() {
		for (String query : new String[] { null, "", "locale=en", "docId=", "docId=abc", "docId=-5", "docId=5x",
				"docId=1234567890123456789", "docId=5&anonymous=login", "anonymous=login&folderId=7",
				"docId=abc&folderId=7", "folderId=x", "docid=5" })
			assertEquals(String.valueOf(query), Optional.empty(), of("/frontend.jsp", null, query));
		for (String pathInfo : new String[] { "/", "/docId", "/docId/", "/docId/x", "/docId/5/6", "/docid/5",
				"/folderId/-7", "/taskId/5", "//docId/5" })
			assertEquals(pathInfo, Optional.empty(), of("/display", pathInfo, null));
		// The query's malformed id isn't passed over for the path's
		assertEquals(Optional.empty(), of("/display", "/docId/5", "docId=abc"));
		assertEquals(Optional.empty(), of("/display", "/docId/5", "anonymous=login"));
		// The path form is only CE's, under /display
		assertEquals(Optional.empty(), of("/frontend.jsp", "/docId/5", null));
		assertEquals(Optional.empty(), of("/display", null, null));
	}

	// login.jsp's query, as CE's QueryStringFilter and OldLinkFilter send it
	@Test
	public void testQueryAlone() {
		assertEquals(Optional.of(new OldLink(Kind.DOCUMENT, 5)), OldLink.query(request("/login.jsp", null, "docId=5")));
		assertEquals(Optional.of(new OldLink(Kind.FOLDER, 7)),
				OldLink.query(request("/login.jsp", null, "folderId=7&locale=en")));
		for (String query : new String[] { null, "locale=en", "docId=x", "docId=", "docId=x&folderId=7" })
			assertEquals(String.valueOf(query), Optional.empty(), OldLink.query(request("/login.jsp", null, query)));
	}

	@Test
	public void testPaths() {
		assertEquals("/display/docId/5", new OldLink(Kind.DOCUMENT, 5).displayPath());
		assertEquals("/display/folderId/7", new OldLink(Kind.FOLDER, 7).displayPath());
		assertEquals("/login.jsp?docId=5", new OldLink(Kind.DOCUMENT, 5).signInPath());
		assertEquals("/login.jsp?folderId=7", new OldLink(Kind.FOLDER, 7).signInPath());
	}
}
