// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;

import java.io.IOException;
import java.util.List;

import javax.sql.DataSource;

import org.apache.commons.io.FileUtils;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockServletContext;

import com.logicaldoc.core.document.Document;
import com.logicaldoc.core.folder.Folder;
import com.logicaldoc.core.folder.FolderDAO;
import com.logicaldoc.core.security.Client;
import com.logicaldoc.core.security.Permission;
import com.logicaldoc.core.security.Session;
import com.logicaldoc.core.security.SessionManager;
import com.logicaldoc.core.security.Tenant;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.core.store.FSStore;
import com.logicaldoc.core.store.Store;
import com.logicaldoc.healdan.AbstractHealdanTestCase;
import com.logicaldoc.healdan.support.HealdanFixtures;
import com.logicaldoc.healdan.token.ApiTokens;
import com.logicaldoc.healdan.token.Handovers;
import com.logicaldoc.healdan.util.CacheEvictor;
import com.logicaldoc.healdan.web.OldLink;
import com.logicaldoc.util.spring.Context;

import jakarta.servlet.annotation.WebFilter;

/**
 * The Classic Interface's old links land in the User app (issue #345), with real people signed in to real CE web
 * sessions on the test database: a document by its doc # when the person may read it and the app shows it, the app's
 * not-found page for any other, a folder by its id, and a signed-out link at the sign-in page with its id. Anything
 * else passes to CE as it was.
 */
public class OldLinkFilterTest extends AbstractHealdanTestCase {

	private final HealdanFixtures fx = new HealdanFixtures();

	private final OldLinkFilter filter = new OldLinkFilter();

	private final MockServletContext servletContext = new MockServletContext();

	private User clerk;

	private User outsider;

	private User boss;

	private Folder store;

	private Folder documents;

	private Document doc;

	@Before
	public void createLayout() throws Exception {
		// Ids restart with each test's database, so files of earlier tests would be read unseen
		FileUtils.deleteDirectory(((FSStore) Store.get()).getRoot());

		clerk = fx.user("clerk");
		outsider = fx.user("outsider");
		boss = fx.user("boss", "admin");
		store = fx.store("Client Work");
		fx.grant(store, clerk.getUserGroup(), Permission.READ);
		Folder workspace = FolderDAO.get()
				.findById(fx.matter(fx.client(998, "Healdan"), 1, "Demo", store, "Documents").getFolderId());
		documents = FolderDAO.get().findByName(workspace, "Documents", Tenant.DEFAULT_ID, true).get(0);
		doc = fx.upload(documents, "will.txt", "the will", fx.admin());
		HealdanFixtures.awaitVersionSaves();
	}

	@After
	@Override
	public void tearDown() throws IOException {
		try {
			HealdanFixtures.awaitVersionSaves();
		} catch (Exception e) {
			// The database goes anyway
		}
		super.tearDown();
	}

	/** @return an HTTP session holding the user's new CE web session, as signing in at login.jsp leaves it */
	private MockHttpSession signIn(User user) throws Exception {
		Session session = SessionManager.get().newSession(user.getUsername(), HealdanFixtures.PASSWORD,
				new Client("web", "127.0.0.1", "localhost"));
		MockHttpSession http = new MockHttpSession(servletContext);
		http.setAttribute(SessionManager.PARAM_SID, session.getSid());
		return http;
	}

	/**
	 * @return an HTTP session holding the CE session a handover code of the user's new device token opened, as the
	 *         helper's web view holds it (the helper's Save page spec, section 7.1a)
	 */
	private MockHttpSession handOver(User user) throws Exception {
		Handovers handovers = Handovers.get();
		Session session = handovers.redeem(handovers.issue(ApiTokens.get().issue(user, "Invented Laptop", null).row()),
				new Client("helper", "127.0.0.1", "localhost")).orElseThrow();
		MockHttpSession http = new MockHttpSession(servletContext);
		http.setAttribute(SessionManager.PARAM_SID, session.getSid());
		return http;
	}

	/**
	 * @param path the path after the context path, with its query, such as <code>/display?docId=5</code>
	 * @param session the HTTP session, or null for none
	 */
	private MockHttpServletRequest request(String method, MockServletContext context, String path,
			MockHttpSession session) {
		int question = path.indexOf('?');
		String plain = question < 0 ? path : path.substring(0, question);
		MockHttpServletRequest request = new MockHttpServletRequest(context, method,
				context.getContextPath() + plain);
		request.setContextPath(context.getContextPath());
		if (plain.startsWith("/display")) {
			request.setServletPath("/display");
			request.setPathInfo(plain.length() > "/display".length() ? plain.substring("/display".length()) : null);
		} else {
			request.setServletPath(plain);
		}
		if (question >= 0) {
			String query = path.substring(question + 1);
			request.setQueryString(query);
			for (String pair : query.split("&")) {
				int equals = pair.indexOf('=');
				request.addParameter(equals < 0 ? pair : pair.substring(0, equals),
						equals < 0 ? "" : pair.substring(equals + 1));
			}
		}
		if (session != null)
			request.setSession(session);
		return request;
	}

	/** The filter's answer; a request it passes to CE is answered 200 here, by the chain's end */
	private MockHttpServletResponse follow(String method, MockServletContext context, String path,
			MockHttpSession session) throws Exception {
		MockHttpServletRequest request = request(method, context, path, session);
		MockHttpServletResponse response = new MockHttpServletResponse();
		MockFilterChain chain = new MockFilterChain();
		filter.doFilter(request, response, chain);
		if (chain.getRequest() != null) {
			assertSame(path, request, chain.getRequest());
			assertNull(path, response.getRedirectedUrl());
		} else {
			assertEquals(path, 302, response.getStatus());
			assertEquals(path, "no-store", response.getHeader("Cache-Control"));
		}
		return response;
	}

	/** @return where the link sends the person, or null when it is passed to CE */
	private String follow(String path, MockHttpSession session) throws Exception {
		return follow("GET", servletContext, path, session).getRedirectedUrl();
	}

	private String number(Document document) {
		return document.getCustomId();
	}

	private JdbcTemplate jdbc() {
		return new JdbcTemplate(Context.get(DataSource.class));
	}

	private void evict(Document document) {
		Context.get(CacheEvictor.class).evictDocuments(List.of(document.getId()));
	}

	@Test
	public void testReadableDocumentOpensByItsDocNumber() throws Exception {
		MockHttpSession session = signIn(clerk);
		String app = "/app/doc/" + number(doc);
		assertEquals(app, follow("/display?docId=" + doc.getId(), session));
		assertEquals(app, follow("/frontend.jsp?docId=" + doc.getId(), session));
		assertEquals(app, follow("/display/docId/" + doc.getId(), session));
		// As a sign-in brings the browser back, with login.jsp's query on it
		assertEquals(app, follow("/display/docId/" + doc.getId() + "?docId=" + doc.getId() + "&locale=en", session));
		assertEquals(app, follow("/display/docId/" + doc.getId() + "?locale=en", session));
		assertEquals(app, follow("/frontend.jsp?docId=" + doc.getId() + "&locale=en&tenant=default", session));
		// docId first, as the Classic Interface reads them
		assertEquals(app, follow("/frontend.jsp?folderId=" + documents.getId() + "&docId=" + doc.getId(), session));
		// HEAD too
		assertEquals(app, follow("HEAD", servletContext, "/display?docId=" + doc.getId(), session).getRedirectedUrl());

		// Administrators too
		assertEquals(app, follow("/frontend.jsp?docId=" + doc.getId(), signIn(boss)));
	}

	// Unreadable and missing read the same, as everywhere in the app
	@Test
	public void testAnyOtherDocumentIsNotFound() throws Exception {
		String notFound = "/app/not-found";
		assertEquals(notFound, follow("/display?docId=" + doc.getId(), signIn(outsider)));
		assertEquals(notFound, follow("/display/docId/" + doc.getId(), signIn(outsider)));

		MockHttpSession clerkSession = signIn(clerk);
		assertEquals(notFound, follow("/display?docId=999999", clerkSession));
		assertEquals(notFound, follow("/frontend.jsp?docId=0", clerkSession));

		// A shortcut, which the app doesn't show
		Document shortcut = fx.legacyShortcut(doc, documents);
		assertEquals(notFound, follow("/display?docId=" + shortcut.getId(), clerkSession));

		// Without a doc #
		Document unnumbered = fx.upload(documents, "memo.txt", "a memo", fx.admin());
		jdbc().update("update ld_document set ld_customid = 'legacy-memo' where ld_id = ?", unnumbered.getId());
		evict(unnumbered);
		assertEquals(notFound, follow("/display?docId=" + unnumbered.getId(), clerkSession));

		// Outside the Stores: in a template's folders, where the app shows nothing
		Document templated = fx.upload(documents, "letter.txt", "a letter", fx.admin());
		Folder template = fx.storeTemplate(store);
		jdbc().update("update ld_document set ld_folderid = ? where ld_id = ?", template.getId(), templated.getId());
		evict(templated);
		assertEquals(notFound, follow("/display?docId=" + templated.getId(), signIn(boss)));

		// Deleted
		jdbc().update("update ld_document set ld_deleted = 1 where ld_id = ?", doc.getId());
		evict(doc);
		assertEquals(notFound, follow("/display?docId=" + doc.getId(), clerkSession));
		assertEquals(notFound, follow("/display?docId=" + doc.getId(), signIn(boss)));
	}

	// The app checks a folder itself, and says the same of one the person can't see
	@Test
	public void testFolderOpensByItsId() throws Exception {
		String app = "/app/folders/" + documents.getId();
		assertEquals(app, follow("/display?folderId=" + documents.getId(), signIn(clerk)));
		assertEquals(app, follow("/frontend.jsp?folderId=" + documents.getId(), signIn(clerk)));
		assertEquals(app, follow("/display/folderId/" + documents.getId(), signIn(clerk)));
		assertEquals(app, follow("/display?folderId=" + documents.getId(), signIn(outsider)));
		assertEquals("/app/folders/999999", follow("/frontend.jsp?folderId=999999", signIn(clerk)));
	}

	@Test
	public void testSignedOutGoesToSignInWithTheId() throws Exception {
		MockHttpSession closed = signIn(clerk);
		SessionManager.get().kill((String) closed.getAttribute(SessionManager.PARAM_SID));
		for (MockHttpSession session : new MockHttpSession[] { null, new MockHttpSession(servletContext), closed }) {
			assertEquals("/login.jsp?docId=" + doc.getId(), follow("/display/docId/" + doc.getId(), session));
			assertEquals("/login.jsp?docId=" + doc.getId(), follow("/display?docId=" + doc.getId(), session));
			assertEquals("/login.jsp?docId=999999", follow("/frontend.jsp?docId=999999", session));
			assertEquals("/login.jsp?folderId=7", follow("/display/folderId/7", session));
			assertEquals("/login.jsp?folderId=7", follow("/frontend.jsp?folderId=7", session));
		}
	}

	// A session the helper handed over is no web session here: the link goes to sign in, as when signed out (the
	// helper's Save page spec, section 7.1a)
	@Test
	public void testHandedOverSessionGoesToSignIn() throws Exception {
		MockHttpSession http = handOver(clerk);
		assertEquals("/login.jsp?docId=" + doc.getId(), follow("/display/docId/" + doc.getId(), http));
		assertEquals("/login.jsp?folderId=" + documents.getId(),
				follow("/display?folderId=" + documents.getId(), http));
	}

	// CE answers these as before
	@Test
	public void testAnythingElsePassesToCE() throws Exception {
		MockHttpSession session = signIn(clerk);
		for (MockHttpSession who : new MockHttpSession[] { null, session }) {
			for (String path : new String[] { "/frontend.jsp", "/frontend.jsp?locale=en", "/frontend.jsp?docId=abc",
					"/frontend.jsp?docId=", "/frontend.jsp?docId=" + doc.getId() + "&anonymous=login",
					"/frontend.jsp?anonymous=login&tenant=default&key=x", "/display", "/display/docId/x",
					"/display/taskId/5", "/display?docId=-1", "/frontend.jsp?taskId=5" })
				assertNull(path, follow(path, who));
			// Only a GET or a HEAD is a link followed
			assertNull(follow("POST", servletContext, "/frontend.jsp?docId=" + doc.getId(), who).getRedirectedUrl());
		}
	}

	// The deployed context path, never the request's spelling of it
	@Test
	public void testKeepsTheContextPath() throws Exception {
		MockServletContext deployed = new MockServletContext();
		deployed.setContextPath("/healdan");
		MockHttpSession session = new MockHttpSession(deployed);
		session.setAttribute(SessionManager.PARAM_SID, signIn(clerk).getAttribute(SessionManager.PARAM_SID));
		assertEquals("/healdan/app/doc/" + number(doc),
				follow("GET", deployed, "/display?docId=" + doc.getId(), session).getRedirectedUrl());
		assertEquals("/healdan/app/not-found",
				follow("GET", deployed, "/display?docId=999999", session).getRedirectedUrl());
		assertEquals("/healdan/app/folders/7",
				follow("GET", deployed, "/frontend.jsp?folderId=7", session).getRedirectedUrl());
		assertEquals("/healdan/login.jsp?docId=5",
				follow("GET", deployed, "/display/docId/5", null).getRedirectedUrl());

		MockHttpServletRequest raw = request("GET", deployed, "/display?docId=" + doc.getId(), session);
		raw.setContextPath("/healdan;'x'");
		MockHttpServletResponse response = new MockHttpServletResponse();
		filter.doFilter(raw, response, new MockFilterChain());
		assertEquals("/healdan/app/doc/" + number(doc), response.getRedirectedUrl());
	}

	// The old links' addresses
	@Test
	public void testPatternsAreTheOldLinksAddresses() {
		assertEquals(List.of(OldLink.DISPLAY, OldLink.DISPLAY + "/*", "/frontend.jsp"),
				List.of(OldLinkFilter.class.getAnnotation(WebFilter.class).urlPatterns()));
	}
}
