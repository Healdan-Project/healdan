// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.app;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

import org.apache.commons.io.FileUtils;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockServletContext;
import org.springframework.security.core.context.SecurityContextHolder;

import com.logicaldoc.core.document.Document;
import com.logicaldoc.core.folder.Folder;
import com.logicaldoc.core.folder.FolderDAO;
import com.logicaldoc.core.security.Client;
import com.logicaldoc.core.security.Permission;
import com.logicaldoc.core.security.Session;
import com.logicaldoc.core.security.SessionManager;
import com.logicaldoc.core.security.Tenant;
import com.logicaldoc.core.security.apikey.ApiKey;
import com.logicaldoc.core.security.apikey.ApiKeyDAO;
import com.logicaldoc.core.security.authentication.AuthenticationException;
import com.logicaldoc.core.security.spring.SessionFilter;
import com.logicaldoc.core.security.user.Group;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.core.security.user.UserDAO;
import com.logicaldoc.core.store.FSStore;
import com.logicaldoc.core.store.Store;
import com.logicaldoc.healdan.AbstractHealdanTestCase;
import com.logicaldoc.healdan.support.HealdanFixtures;

import jakarta.servlet.Filter;
import jakarta.servlet.http.Cookie;
import jakarta.servlet.http.HttpServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * The gate (user app gaps spec 10): a signed-in person outside the <code>admin</code> group never reaches the Classic
 * Interface, however LogicalDOC's servlets would find their session, and an administrator, or a request with no
 * session, passes as before. Real people signed in to real CE sessions on the test database.
 */
public class ClassicGateFilterTest extends AbstractHealdanTestCase {

	/** How a request carries its session, as LogicalDOC's servlets read one ({@code SessionManager}) */
	private enum Carrier {
		WEB_SESSION, SID_HEADER, COOKIE
	}

	/** What a request passed to LogicalDOC is answered here, by the chain's end */
	private static final int PASSED = 299;

	private final HealdanFixtures fx = new HealdanFixtures();

	private final ClassicGateFilter gate = new ClassicGateFilter();

	private final MockServletContext servletContext = new MockServletContext();

	private User clerk;

	private User boss;

	@Before
	public void createPeople() throws Exception {
		clerk = fx.user("clerk");
		boss = fx.user("boss", Group.GROUP_ADMIN);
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

	/** @return a new CE session of the account, as signing in leaves one */
	private static Session open(String username) throws Exception {
		return SessionManager.get().newSession(username, HealdanFixtures.PASSWORD,
				new Client("web", "127.0.0.1", "localhost"));
	}

	/**
	 * @param path the path after the context path, with its query, such as <code>/prev/index.jsp?ticketId=x</code>
	 * @param sid the CE session's id, or null for none
	 * @param carrier how the request carries it
	 */
	private MockHttpServletRequest request(String method, String path, String sid, Carrier carrier) {
		int question = path.indexOf('?');
		String plain = question < 0 ? path : path.substring(0, question);
		MockHttpServletRequest request = new MockHttpServletRequest(servletContext, method, plain);
		request.setServletPath(plain);
		if (question >= 0) {
			String query = path.substring(question + 1);
			request.setQueryString(query);
			for (String pair : query.split("&")) {
				int equals = pair.indexOf('=');
				request.addParameter(equals < 0 ? pair : pair.substring(0, equals),
						equals < 0 ? "" : pair.substring(equals + 1));
			}
		}
		if (sid != null) {
			switch (carrier) {
			case WEB_SESSION -> {
				MockHttpSession http = new MockHttpSession(servletContext);
				http.setAttribute(SessionManager.PARAM_SID, sid);
				request.setSession(http);
			}
			case SID_HEADER -> request.addHeader(SessionManager.PARAM_SID, sid);
			case COOKIE -> request.setCookies(new Cookie(SessionManager.COOKIE_SID, sid));
			}
		}
		return request;
	}

	/** The end of the chain: what LogicalDOC would answer, here a status of its own */
	private static final class Classic extends HttpServlet {
		private static final long serialVersionUID = 1L;

		@Override
		protected void service(HttpServletRequest request, HttpServletResponse response) {
			response.setStatus(PASSED);
		}
	}

	private MockHttpServletResponse through(MockHttpServletRequest request, Filter... filters) throws Exception {
		MockHttpServletResponse response = new MockHttpServletResponse();
		new MockFilterChain(new Classic(), filters).doFilter(request, response);
		return response;
	}

	private MockHttpServletResponse follow(String path, String sid, Carrier carrier) throws Exception {
		return through(request("GET", path, sid, carrier), gate);
	}

	/** @return an address under each of the gate's patterns: <code>/frontend/*</code> as <code>/frontend/x</code> */
	private static List<String> concrete(List<String> patterns) {
		List<String> addresses = new ArrayList<>();
		for (String pattern : patterns)
			addresses.add(pattern.endsWith("/*") ? pattern.substring(0, pattern.length() - 1) + "document" : pattern);
		return addresses;
	}

	private static void assertRefused(String what, MockHttpServletResponse response) {
		assertEquals(what, 403, response.getStatus());
		assertEquals(what, "no-store", response.getHeader("Cache-Control"));
		assertNull(what, response.getRedirectedUrl());
	}

	private static void assertPassed(String what, MockHttpServletResponse response) {
		assertEquals(what, PASSED, response.getStatus());
		assertNull(what, response.getRedirectedUrl());
	}

	@Test
	public void aNonAdminIsRedirectedFromThePage() throws Exception {
		String sid = open("clerk").getSid();
		for (Carrier carrier : Carrier.values())
			for (String path : new String[] { "/frontend.jsp", "/frontend.jsp?locale=en", "/mobile.jsp", "/mobile",
					"/mobile/index.html" }) {
				MockHttpServletResponse response = follow(path, sid, carrier);
				assertEquals(path, 302, response.getStatus());
				assertEquals(path, "/app/", response.getRedirectedUrl());
				assertEquals(path, "no-store", response.getHeader("Cache-Control"));
			}

		// The deployed context path, never the request's spelling of it
		MockServletContext deployed = new MockServletContext();
		deployed.setContextPath("/healdan");
		MockHttpServletRequest request = new MockHttpServletRequest(deployed, "GET", "/healdan/frontend.jsp");
		request.setContextPath("/healdan;'x'");
		request.setServletPath("/frontend.jsp");
		request.addHeader(SessionManager.PARAM_SID, sid);
		assertEquals("/healdan/app/", through(request, gate).getRedirectedUrl());
	}

	@Test
	public void aNonAdminIsRefusedEachClosedAddress() throws Exception {
		String sid = open("clerk").getSid();
		List<String> addresses = concrete(ClassicAddresses.CLOSED);
		assertTrue(addresses.contains("/frontend/document"));
		assertTrue(addresses.contains("/data/document"));
		assertTrue(addresses.contains("/prev/index.jsp"));
		for (Carrier carrier : Carrier.values())
			for (String address : addresses) {
				assertRefused(carrier + " " + address, follow(address, sid, carrier));
				assertRefused(carrier + " POST " + address, through(request("POST", address, sid, carrier), gate));
			}
		// Healdan's own GWT services too
		assertRefused("healdanmatter", follow("/frontend/healdanmatter", sid, Carrier.COOKIE));
		// An id in the query is an old link only at /frontend.jsp, which OldLinkFilter answers
		for (String path : new String[] { "/frontend/document?docId=5", "/prev/index.jsp?docId=5",
				"/convertpdf/x?docId=5", "/thumbnail?folderId=7" })
			assertRefused(path, follow(path, sid, Carrier.WEB_SESSION));
	}

	// The sid CE's SessionFilter leaves in the request's attribute counts. A LogicalDOC API key opens no session (issue
	// #390): behind CE's session filter, as Spring Security runs it, a request that carries one, an administrator's
	// too, reaches the gate signed out, which passes it on as it does one with no session, and LogicalDOC answers it
	// signed out. A key that signed in again would have clerk's refused or sent to /app/, and boss's authenticated
	@Test
	public void aSessionFoundByTheRequestsAttributeCountsAndAnApiKeyOpensNone() throws Exception {
		List<ApiKey> keys = new ArrayList<>();
		for (User owner : List.of(clerk, boss)) {
			ApiKey key = new ApiKey(owner.getId(), "Script");
			key.setTenantId(owner.getTenantId());
			ApiKeyDAO.get().store(key);
			assertThrows(AuthenticationException.class, () -> SessionManager.get().newSession(key.getDecodedKey(),
					new Client("web", "127.0.0.1", "localhost")));
			keys.add(key);
		}

		for (String address : new String[] { "/frontend/document", "/data/documents.xml", "/upload", "/frontend.jsp" })
			for (ApiKey key : keys) {
				String what = "key of " + key.getUserId() + " " + address;
				MockHttpServletRequest keyed = request("GET", address, null, null);
				keyed.addHeader(SessionManager.HEADER_APIKEY, key.getDecodedKey());
				SecurityContextHolder.clearContext();
				try {
					assertPassed(what, through(keyed, new SessionFilter(), gate));
					assertNull(what, SecurityContextHolder.getContext().getAuthentication());
				} finally {
					SecurityContextHolder.clearContext();
				}
				assertNull(what, keyed.getAttribute(SessionManager.PARAM_SID));
				assertNull(what, SessionManager.get().getSessionId(keyed));
			}

		for (String address : new String[] { "/frontend/document", "/data/documents.xml", "/upload" }) {
			MockHttpServletRequest attribute = request("GET", address, null, null);
			attribute.setAttribute(SessionManager.PARAM_SID, open("clerk").getSid());
			assertRefused("attribute " + address, through(attribute, gate));
		}
	}

	// CE's CacheControlFilter has set its own header by the time the gate runs: the gate's replaces it
	@Test
	public void theRefusalIsNoStoreAlone() throws Exception {
		String sid = open("clerk").getSid();
		for (String path : new String[] { "/frontend/document", "/frontend.jsp" }) {
			MockHttpServletResponse response = new MockHttpServletResponse();
			response.addHeader("Cache-Control", "no-cache,no-store,must-revalidate");
			new MockFilterChain(new Classic(), gate).doFilter(request("GET", path, sid, Carrier.COOKIE), response);
			assertEquals(path, List.of("no-store"), response.getHeaders("Cache-Control"));
		}
	}

	@Test
	public void anAdministratorPasses() throws Exception {
		String sid = open("boss").getSid();
		List<String> addresses = concrete(ClassicAddresses.CLOSED);
		addresses.addAll(concrete(ClassicAddresses.REDIRECTED));
		for (Carrier carrier : Carrier.values())
			for (String address : addresses)
				assertPassed(carrier + " " + address, follow(address, sid, carrier));
	}

	@Test
	public void noSessionPasses() throws Exception {
		Session closed = open("clerk");
		SessionManager.get().kill(closed.getSid());
		List<String> addresses = concrete(ClassicAddresses.CLOSED);
		addresses.addAll(concrete(ClassicAddresses.REDIRECTED));
		for (String address : addresses) {
			MockHttpServletRequest request = request("GET", address, null, null);
			assertPassed(address, through(request, gate));
			// None was made to look
			assertNull(address, request.getSession(false));

			// A session that isn't open is none, as LogicalDOC reads it
			for (Carrier carrier : Carrier.values())
				assertPassed(carrier + " closed " + address, follow(address, closed.getSid(), carrier));
			MockHttpServletRequest unknown = request("GET", address, "no-such-session", Carrier.SID_HEADER);
			assertPassed("unknown " + address, through(unknown, gate));
			assertNull(address, unknown.getSession(false));
		}
		// An HTTP session that names no CE session
		MockHttpServletRequest empty = request("GET", "/frontend/document", null, null);
		empty.setSession(new MockHttpSession(servletContext));
		assertPassed("empty HTTP session", through(empty, gate));
	}

	@Test
	public void anOldLinkStillGoesToItsDocument() throws Exception {
		FileUtils.deleteDirectory(((FSStore) Store.get()).getRoot());
		Folder store = fx.store("Client Work");
		fx.grant(store, clerk.getUserGroup(), Permission.READ);
		Folder workspace = FolderDAO.get()
				.findById(fx.matter(fx.client(998, "Healdan"), 1, "Demo", store, "Documents").getFolderId());
		Folder documents = FolderDAO.get().findByName(workspace, "Documents", Tenant.DEFAULT_ID, true).get(0);
		Document doc = fx.upload(documents, "will.txt", "the will", fx.admin());
		HealdanFixtures.awaitVersionSaves();

		String sid = open("clerk").getSid();
		String link = "/frontend.jsp?docId=" + doc.getId();
		OldLinkFilter oldLinks = new OldLinkFilter();
		// The two filters' order isn't given: either way the link is answered once, by OldLinkFilter
		for (Filter[] order : new Filter[][] { { gate, oldLinks }, { oldLinks, gate } }) {
			MockHttpServletResponse response = through(request("GET", link, sid, Carrier.WEB_SESSION), order);
			assertEquals(302, response.getStatus());
			assertEquals("/app/doc/" + doc.getCustomId(), response.getRedirectedUrl());

			MockHttpServletResponse folder = through(
					request("HEAD", "/frontend.jsp?folderId=" + documents.getId(), sid, Carrier.WEB_SESSION), order);
			assertEquals("/app/folders/" + documents.getId(), folder.getRedirectedUrl());

			// Anything OldLinkFilter leaves alone is the gate's
			assertEquals("/app/", through(request("GET", "/frontend.jsp?docId=abc", sid, Carrier.WEB_SESSION), order)
					.getRedirectedUrl());
			assertEquals("/app/", through(request("POST", link, sid, Carrier.WEB_SESSION), order).getRedirectedUrl());
			assertEquals("/app/",
					through(request("GET", link + "&anonymous=login", sid, Carrier.WEB_SESSION), order)
							.getRedirectedUrl());

			// An administrator's link opens in the app too, and the page itself is theirs
			String bossSid = open("boss").getSid();
			assertEquals("/app/doc/" + doc.getCustomId(),
					through(request("GET", link, bossSid, Carrier.WEB_SESSION), order).getRedirectedUrl());
			assertPassed("admin's page",
					through(request("GET", "/frontend.jsp", bossSid, Carrier.WEB_SESSION), order));
		}
	}

	@Test
	public void theViewerWithATicketPasses() throws Exception {
		String sid = open("clerk").getSid();
		for (Carrier carrier : Carrier.values()) {
			assertPassed(carrier + " ticket", follow("/prev/index.jsp?ticketId=x", sid, carrier));
			assertPassed(carrier + " empty ticket", follow("/prev/index.jsp?ticketId=&docId=5", sid, carrier));
			assertRefused(carrier + " no ticket", follow("/prev/index.jsp?docId=5", sid, carrier));
			// The ticket opens only the shared link's page, not the viewer's other pages
			assertRefused(carrier + " legal", follow("/prev/legal.jsp?ticketId=x", sid, carrier));
			assertRefused(carrier + " service", follow("/frontend/document?ticketId=x", sid, carrier));
		}
	}

	@Test
	public void groupsAreReadFresh() throws Exception {
		Session session = open("boss");
		assertPassed("admin", follow("/frontend/document", session.getSid(), Carrier.WEB_SESSION));

		User demoted = UserDAO.get().findById(boss.getId(), true);
		demoted.removeGroup(demoted.getGroups().stream().filter(g -> Group.GROUP_ADMIN.equals(g.getName()))
				.findFirst().orElseThrow().getId());
		UserDAO.get().store(demoted);
		assertFalse(UserDAO.get().findById(boss.getId(), true).isAdmin());

		// The same session, still open, with its user as it was when it opened
		assertTrue(SessionManager.get().isOpen(session.getSid()));
		assertTrue(session.getUser().isAdmin());
		assertRefused("demoted", follow("/frontend/document", session.getSid(), Carrier.WEB_SESSION));
		assertEquals("/app/", follow("/frontend.jsp", session.getSid(), Carrier.COOKIE).getRedirectedUrl());
	}

	@Test
	public void aSessionOpenedAsAnotherAccountIsJudgedAsThatAccount() throws Exception {
		// An administrator acting as a clerk is a clerk here
		User asClerk = UserDAO.get().findById(clerk.getId(), true);
		asClerk.getImpersonators().add("boss");
		UserDAO.get().store(asClerk);
		Session bossAsClerk = open("boss>clerk");
		assertEquals("clerk", bossAsClerk.getUsername());
		assertEquals("boss", bossAsClerk.getImpersonator());
		assertRefused("boss>clerk", follow("/frontend/document", bossAsClerk.getSid(), Carrier.SID_HEADER));

		// And a clerk acting as an administrator is one
		User asBoss = UserDAO.get().findById(boss.getId(), true);
		asBoss.getImpersonators().add("clerk");
		UserDAO.get().store(asBoss);
		Session clerkAsBoss = open("clerk>boss");
		assertEquals("boss", clerkAsBoss.getUsername());
		assertPassed("clerk>boss", follow("/frontend/document", clerkAsBoss.getSid(), Carrier.SID_HEADER));
	}

	@Test
	public void theSessionIsNotRenewed() throws Exception {
		// Within the test sessions' timeout, a minute, so the session stays open
		Date earlier = new Date(System.currentTimeMillis() - 10_000L);
		Session refused = open("clerk");
		refused.setLastRenew(earlier);
		Session passed = open("boss");
		passed.setLastRenew(earlier);
		for (Carrier carrier : Carrier.values()) {
			assertRefused(carrier.name(), follow("/frontend/document", refused.getSid(), carrier));
			assertPassed(carrier.name(), follow("/frontend/document", passed.getSid(), carrier));
		}
		assertEquals(earlier, SessionManager.get().get(refused.getSid()).getLastRenew());
		assertEquals(earlier, SessionManager.get().get(passed.getSid()).getLastRenew());
	}
}
