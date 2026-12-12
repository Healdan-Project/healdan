// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.web;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import java.net.URLDecoder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayDeque;
import java.util.Arrays;
import java.util.Base64;
import java.util.Deque;
import java.util.List;
import java.util.Map;

import org.apache.logging.log4j.Level;
import org.junit.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.mock.web.MockServletContext;

import com.logicaldoc.healdan.support.LogCapture;

import jakarta.servlet.DispatcherType;
import jakarta.servlet.annotation.WebFilter;
import jakarta.servlet.http.Cookie;

/**
 * WebDAV, CMIS, LogicalDOC's web services and the Classic Interface's addresses answer 404 by every spelling, signed in
 * or not, its pages redirect to the User app, and nothing else is touched (Admin app Stage 2 spec section 9.1, the
 * Classic Interface's removal spec section 5.1). The filter's place before every other filter, which a signed-out
 * request needs to get 404 and not Spring Security's 401 or its sign-in page, is the image's web.xml's: docker/tools'
 * WarGoneServicesTest checks it.
 */
public class GoneServicesFilterTest {

	/** Each answered 404, as sent: the query after a '?' */
	private static final List<String> GONE = List.of("/webdav", "/webdav/", "/webdav/x/y", "/WebDAV/x",
			"/webdav;x=1", "/service/cmis/atom", "/services", "/services/rest/auth/login", "/services/Auth?wsdl",
			"/app/../webdav/x", "//webdav/x", "/%77ebdav/x", "/SERVICES/rest/auth/login",
			"/service/cmis;jsessionid=1/atom", "/app/%2e%2e/service/cmis/atom", "/./webdav/x", "/webdav/../webdav/x",
			"/download-ticket", "/thumbnail", "/convertpdf", "/data/x.xml", "/frontend/x");

	/** Each passed through untouched */
	private static final List<String> KEPT = List.of("/servicesX", "/service/other", "/webdavx", "/api/v1/server",
			"/api/signin/authentik/callback", "/app/", "/admin/", "/signin/", "/", "/app/webdav", "/api/v1/services",
			"/service", "/service/cmisx", "/webdav/../app/", "/%2577ebdav/x", "/download", "/download/x", "/display",
			"/display/docId/7", "/error.jsp", "/login.jsp", "/index.jsp", "/favicon.ico", "/robots.txt", "/datax",
			"/frontendx", "/logs");

	/**
	 * The servlet path Tomcat gives a row of {@link #KEPT} whose address it decodes into something else, under its
	 * default servlet ({@code /}), which takes the whole path: the container decodes once, and the filter must not
	 * decode that again
	 */
	private static final Map<String, String> CONTAINER_PATHS = Map.of("/%2577ebdav/x", "/%77ebdav/x");

	@Test
	public void testTheServicesAre404SignedOut() throws Exception {
		for (String path : GONE)
			assertGone(path, request(path));
	}

	/** A session, a Basic header and a token change nothing: there's no service left to sign in to */
	@Test
	public void testTheServicesAre404SignedIn() throws Exception {
		for (String path : GONE) {
			MockHttpServletRequest withCookie = request(path);
			withCookie.setCookies(new Cookie("ldoc-sid", "1b0e5c8e-0a6b-4d5e-9a64-0c1d2e3f4a5b"),
					new Cookie("JSESSIONID", "0123456789ABCDEF"));
			assertGone(path, withCookie);

			MockHttpServletRequest withBasic = request(path);
			withBasic.addHeader("Authorization", "Basic "
					+ Base64.getEncoder().encodeToString("admin:admin".getBytes(StandardCharsets.UTF_8)));
			assertGone(path, withBasic);

			MockHttpServletRequest withToken = request(path);
			withToken.addHeader("Authorization", "Bearer hd_" + "a".repeat(43));
			withToken.addHeader("X-API-KEY", "ld_key");
			assertGone(path, withToken);
		}
	}

	@Test
	public void testEverythingElsePasses() throws Exception {
		for (String path : KEPT) {
			MockHttpServletRequest request = request(path);
			if (CONTAINER_PATHS.containsKey(path))
				request.setServletPath(CONTAINER_PATHS.get(path));
			MockHttpServletResponse response = new MockHttpServletResponse();
			MockFilterChain chain = new MockFilterChain();

			new GoneServicesFilter().doFilter(request, response, chain);

			assertSame(path, request, chain.getRequest());
			assertEquals(path, 200, response.getStatus());
		}
	}

	/** Whatever method: WebDAV's own included */
	@Test
	public void testEveryMethod() throws Exception {
		for (String method : List.of("GET", "HEAD", "POST", "PUT", "DELETE", "OPTIONS", "PROPFIND", "MKCOL", "LOCK")) {
			MockHttpServletRequest request = request("/webdav/Default/x.docx");
			request.setMethod(method);
			assertGone(method, request);
		}
	}

	/** A forward to one of them is refused too: its path is the target's */
	@Test
	public void testAForwardIsRefused() throws Exception {
		MockHttpServletRequest request = request("/services/rest/document/list");
		request.setDispatcherType(DispatcherType.FORWARD);
		assertGone("forward", request);
	}

	/** The container's own path, normalised, counts as much as the address sent */
	@Test
	public void testTheServletPathCounts() throws Exception {
		MockHttpServletRequest request = request("/whatever");
		request.setServletPath("/webdav");
		request.setPathInfo("/x");
		assertGone("servlet path", request);
	}

	/** The container has decoded its own path already: decoding it again would refuse a path no service has */
	@Test
	public void testTheServletPathIsNotDecodedAgain() {
		assertEquals("/%77ebdav/x", GoneServicesFilter.normalised("/%77ebdav/x", false));
		assertEquals("/webdav/x", GoneServicesFilter.normalised("/%77ebdav/x", true));
		assertEquals("/webdav/x", GoneServicesFilter.normalised("//a/../WebDAV;x=1/./x", false));
		assertEquals("/webdav?x", GoneServicesFilter.normalised("/webdav?x", false));
	}

	/** The debug line names the path as normalised, never the address sent, which can carry a session id */
	@Test
	public void testTheDebugLineHasNoSessionId() throws Exception {
		try (LogCapture log = LogCapture.of(GoneServicesFilter.class, Level.DEBUG)) {
			assertGone("jsessionid", request("/WebDAV;jsessionid=0123456789ABCDEF/x"));

			assertEquals(List.of("DEBUG Answered 404 to GET /webdav/x: the address is gone"), log.lines());
		}
	}

	/** A control character decoded from the address can't start a line of its own in the log */
	@Test
	public void testTheDebugLineHasNoControlCharacter() throws Exception {
		try (LogCapture log = LogCapture.of(GoneServicesFilter.class, Level.DEBUG)) {
			assertGone("%0a", request("/webdav/x%0a2026.12.10%2012:00:00,000%20ERROR%20forged%09%7f%0d"));

			assertEquals(List.of("DEBUG Answered 404 to GET /webdav/x?2026.12.10 12:00:00,000 error forged???: the address"
					+ " is gone"), log.lines());
		}
		assertEquals("/webdav/a?b?c?d", GoneServicesFilter.printable("/webdav/a\u0000b\u001fc\u007fd"));
		assertEquals("/webdav/\u00e9 x", GoneServicesFilter.printable("/webdav/\u00e9 x"));
		// C1's NEL and CSI, and Unicode's line and paragraph separators, which some log readers break lines at
		assertEquals("/webdav/a?b?c?d?e", GoneServicesFilter.printable("/webdav/a\u0085b\u009bc\u2028d\u2029e"));
	}

	@Test
	public void testGone() {
		assertTrue(GoneServicesFilter.gone("/webdav"));
		assertTrue(GoneServicesFilter.gone("/services/Auth?wsdl"));
		assertTrue(GoneServicesFilter.gone("/a/b/../../webdav/x"));
		assertTrue(GoneServicesFilter.gone("/../webdav"));
		assertTrue(GoneServicesFilter.gone("/%2E%2E/webdav"));
		assertTrue(GoneServicesFilter.gone("/web%64av/x"));
		assertTrue(GoneServicesFilter.gone("/webdav%2fx"));
		assertTrue(GoneServicesFilter.gone("///services///rest"));
		assertTrue(GoneServicesFilter.gone("/webdav#x"));
		assertFalse(GoneServicesFilter.gone("/webdav%zz"));
		assertFalse(GoneServicesFilter.gone(""));
		assertFalse(GoneServicesFilter.gone(null));
		assertFalse(GoneServicesFilter.gone("/servicesX"));
		assertFalse(GoneServicesFilter.gone("/%"));
	}

	/** Every path, every dispatch a path can reach a servlet by, a filter that can't hold up an async request */
	@Test
	public void testTheAnnotation() {
		WebFilter annotation = GoneServicesFilter.class.getAnnotation(WebFilter.class);
		assertEquals(List.of("/*"), Arrays.asList(annotation.urlPatterns()));
		assertEquals(List.of(DispatcherType.REQUEST, DispatcherType.FORWARD),
				Arrays.asList(annotation.dispatcherTypes()));
		assertTrue(annotation.asyncSupported());
	}

	/** The Classic Interface's removal spec section 5.1, address by address */
	@Test
	public void testTheLists() {
		assertEquals(List.of("/webdav", "/service/cmis", "/services", "/frontend", "/data", "/wk-event", "/upload",
				"/uploadresource", "/thumbnail", "/convertpdf", "/download-attachment", "/download-ticket",
				"/zip-export", "/stat", "/log", "/avatar", "/legal", "/dashletcontent", "/echo", "/sessions", "/setup",
				"/setup.jsp", "/prev", "/body.jsp", "/header.jsp", "/footer.jsp", "/detectmobile.jsp",
				"/releasecheck.jsp", "/login", "/pswrecovery", "/j_spring_security_check", "/skin", "/skin-tahoe",
				"/skin-shiva", "/fontawesome", "/js", "/sc", "/license", "/webform", "/view"), GoneServicesFilter.GONE);
		assertEquals(List.of("/frontend.jsp", "/mobile.jsp", "/mobile"), GoneServicesFilter.MOVED);
	}

	/** Each of GONE, and anything under it, whoever asks and however */
	@Test
	public void testEveryGoneAddress() throws Exception {
		for (String gone : GoneServicesFilter.GONE)
			assertGone(gone, gone + "/", gone + "/x/y.js");
	}

	@Test
	public void testTheClassicInterfaceIsGone() throws Exception {
		// Every gone address, signed out, with a web session, with Basic and with a token, on GET and POST
		assertGone("/frontend/document", "/data/folders.xml", "/wk-event", "/setup", "/setup.jsp", "/setup/setup",
				"/sessions/info", "/login/login", "/j_spring_security_check", "/prev/index.jsp", "/download-ticket",
				"/sc/skins/Tahoe/skin_styles.css", "/skin/style-login.css", "/fontawesome/css/all.css");
		// Spellings that mean the same address
		assertGone("/Frontend/document", "//frontend/document", "/data/..;/data/folders.xml",
				"/frontend/document;jsessionid=1", "/x/../frontend/document");
		// The pages that moved
		assertRedirects("GET", "/frontend.jsp", "/app/");
		assertRedirects("HEAD", "/mobile.jsp", "/app/");
		assertRedirects("GET", "/mobile/index.html", "/app/");
		assertStatus("POST", "/frontend.jsp", 404);
		// An old link is left to the filters after this one
		assertPasses("GET", "/frontend.jsp?docId=12");
		assertPasses("GET", "/frontend.jsp?folderId=5");
		assertRedirects("GET", "/frontend.jsp?docId=abc", "/app/");
	}

	/** The pages that moved, by other spellings and methods */
	@Test
	public void testThePagesThatMoved() throws Exception {
		assertRedirects("HEAD", "/frontend.jsp", "/app/");
		assertRedirects("GET", "/Frontend.JSP;jsessionid=1", "/app/");
		assertRedirects("GET", "/mobile", "/app/");
		assertRedirects("GET", "/mobile/", "/app/");
		assertRedirects("GET", "/x/../mobile.jsp", "/app/");
		// CE's anonymous sign-in is no old link: it goes to the app, which sends a signed-out person to sign in
		assertRedirects("GET", "/frontend.jsp?anonymous=login&docId=12", "/app/");
		// Only /frontend.jsp had old links
		assertRedirects("GET", "/mobile.jsp?docId=12", "/app/");
		for (String method : List.of("POST", "PUT", "DELETE", "OPTIONS"))
			assertStatus(method, "/mobile/index.html", 404);
		// An old link is followed by GET and HEAD alone, as OldLinkFilter follows it
		assertPasses("HEAD", "/frontend.jsp?docId=12");
		assertStatus("POST", "/frontend.jsp?docId=12", 404);
		// Spelt as OldLinkFilter's mapping matches it, which ignores ';' parameters and resolves '..' as the container
		// does, but not case: any other spelling would fall to the container's 404, so it goes to the app
		assertPasses("GET", "/frontend.jsp;jsessionid=1?docId=12");
		assertPasses("GET", "/x/../frontend.jsp?folderId=5");
		assertRedirects("GET", "/Frontend.jsp?docId=12", "/app/");
		assertRedirects("HEAD", "/FRONTEND.JSP?folderId=5", "/app/");
		// Neither /mobile.jspx nor /frontend.jspx is one of them
		assertPasses("GET", "/frontend.jspx");
		assertPasses("GET", "/mobilex");
	}

	/** The redirect goes to the deployed context path, never the request's spelling of it */
	@Test
	public void testRedirectsUnderTheContextPath() throws Exception {
		MockServletContext context = new MockServletContext();
		context.setContextPath("/healdan");
		MockHttpServletRequest request = new MockHttpServletRequest(context, "GET", "/healdan/frontend.jsp");
		request.setContextPath("/heal%64an");
		request.setServletPath("/frontend.jsp");
		MockHttpServletResponse response = new MockHttpServletResponse();
		MockFilterChain chain = new MockFilterChain();

		new GoneServicesFilter().doFilter(request, response, chain);

		assertNull(chain.getRequest());
		assertEquals(302, response.getStatus());
		assertEquals("/healdan/app/", response.getRedirectedUrl());
		assertEquals("no-store", response.getHeader("Cache-Control"));
	}

	private static MockHttpServletRequest request(String sent) {
		return request("GET", sent);
	}

	/**
	 * @return a request to the address as sent, its query's parameters and its servlet path set as the container would
	 *         ({@link #containerPath(String)})
	 */
	private static MockHttpServletRequest request(String method, String sent) {
		int query = sent.indexOf('?');
		MockHttpServletRequest request = new MockHttpServletRequest(method,
				query < 0 ? sent : sent.substring(0, query));
		request.setServletPath(containerPath(query < 0 ? sent : sent.substring(0, query)));
		if (query >= 0) {
			request.setQueryString(sent.substring(query + 1));
			for (String pair : sent.substring(query + 1).split("&")) {
				int equals = pair.indexOf('=');
				request.addParameter(equals < 0 ? pair : pair.substring(0, equals),
						equals < 0 ? "" : pair.substring(equals + 1));
			}
		}
		return request;
	}

	/**
	 * @return the servlet path Tomcat gives the address under its default servlet ({@code /}) or its JSP servlet
	 *         ({@code *.jsp}), each of which takes the whole path: decoded once, without {@code ;} parameters, its
	 *         empty and {@code .} segments left out and its {@code ..} resolved, in the case it was sent
	 */
	private static String containerPath(String path) {
		String decoded;
		try {
			decoded = URLDecoder.decode(path.replace("+", "%2B"), StandardCharsets.UTF_8);
		} catch (IllegalArgumentException e) {
			// Tomcat refuses such an address with a 400 before any filter; none of the tests sends one
			decoded = path;
		}
		Deque<String> segments = new ArrayDeque<>();
		for (String part : decoded.split("/", -1)) {
			int parameters = part.indexOf(';');
			String segment = parameters < 0 ? part : part.substring(0, parameters);
			if (segment.equals(".."))
				segments.pollLast();
			else if (!segment.isEmpty() && !segment.equals("."))
				segments.addLast(segment);
		}
		String joined = "/" + String.join("/", segments);
		return decoded.endsWith("/") && !joined.endsWith("/") ? joined + "/" : joined;
	}

	/** Each answered 404, signed out, with a web session, with Basic and with a token, on GET and POST */
	private static void assertGone(String... paths) throws Exception {
		for (String path : paths)
			for (String method : List.of("GET", "POST")) {
				String what = method + " " + path;
				assertGone(what, request(method, path));

				MockHttpServletRequest withCookie = request(method, path);
				withCookie.setCookies(new Cookie("ldoc-sid", "1b0e5c8e-0a6b-4d5e-9a64-0c1d2e3f4a5b"),
						new Cookie("JSESSIONID", "0123456789ABCDEF"));
				assertGone(what + " with a web session", withCookie);

				MockHttpServletRequest withBasic = request(method, path);
				withBasic.addHeader("Authorization", "Basic "
						+ Base64.getEncoder().encodeToString("admin:admin".getBytes(StandardCharsets.UTF_8)));
				assertGone(what + " with Basic", withBasic);

				MockHttpServletRequest withToken = request(method, path);
				withToken.addHeader("Authorization", "Bearer hd_" + "a".repeat(43));
				assertGone(what + " with a token", withToken);
			}
	}

	/** A no-store redirect to the context path and the target, never the chain */
	private static void assertRedirects(String method, String sent, String target) throws Exception {
		MockHttpServletResponse response = new MockHttpServletResponse();
		MockFilterChain chain = new MockFilterChain();

		new GoneServicesFilter().doFilter(request(method, sent), response, chain);

		String what = method + " " + sent;
		assertNull(what + " reached the chain", chain.getRequest());
		assertEquals(what, 302, response.getStatus());
		assertEquals(what, target, response.getRedirectedUrl());
		assertEquals(what, "no-store", response.getHeader("Cache-Control"));
		assertEquals(what, 0, response.getContentAsByteArray().length);
	}

	/** The status, never the chain; a 404 with no body */
	private static void assertStatus(String method, String sent, int status) throws Exception {
		MockHttpServletResponse response = new MockHttpServletResponse();
		MockFilterChain chain = new MockFilterChain();

		new GoneServicesFilter().doFilter(request(method, sent), response, chain);

		String what = method + " " + sent;
		assertNull(what + " reached the chain", chain.getRequest());
		assertEquals(what, status, response.getStatus());
		assertEquals(what, "no-store", response.getHeader("Cache-Control"));
		if (status == 404) {
			assertEquals(what, 0, response.getContentAsByteArray().length);
			assertNull(what, response.getErrorMessage());
		}
	}

	/** The request goes down the chain as it came, with nothing set on the answer */
	private static void assertPasses(String method, String sent) throws Exception {
		MockHttpServletRequest request = request(method, sent);
		MockHttpServletResponse response = new MockHttpServletResponse();
		MockFilterChain chain = new MockFilterChain();

		new GoneServicesFilter().doFilter(request, response, chain);

		String what = method + " " + sent;
		assertSame(what, request, chain.getRequest());
		assertEquals(what, 200, response.getStatus());
		assertNull(what, response.getHeader("Cache-Control"));
	}

	private static void assertGone(String what, MockHttpServletRequest request) throws Exception {
		MockHttpServletResponse response = new MockHttpServletResponse();
		MockFilterChain chain = new MockFilterChain();

		new GoneServicesFilter().doFilter(request, response, chain);

		assertNull(what + " reached the chain", chain.getRequest());
		assertEquals(what, 404, response.getStatus());
		assertEquals(what, "no-store", response.getHeader("Cache-Control"));
		assertNull(what, response.getHeader("WWW-Authenticate"));
		assertEquals(what, 0, response.getContentAsByteArray().length);
		assertNull(what, response.getErrorMessage());
	}
}
