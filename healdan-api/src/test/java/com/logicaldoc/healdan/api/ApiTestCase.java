// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.IOException;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.ThreadPoolExecutor;

import javax.sql.DataSource;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.mock.web.MockServletConfig;
import org.springframework.mock.web.MockServletContext;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.logicaldoc.core.document.Document;
import com.logicaldoc.core.metadata.Attribute;
import com.logicaldoc.core.security.Client;
import com.logicaldoc.core.security.Session;
import com.logicaldoc.core.security.SessionManager;
import com.logicaldoc.core.security.authentication.AuthenticationException;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.core.threading.ThreadPools;
import com.logicaldoc.healdan.AbstractHealdanTestCase;
import com.logicaldoc.healdan.support.HealdanFixtures;
import com.logicaldoc.util.plugin.PluginException;
import com.logicaldoc.util.spring.Context;

import jakarta.servlet.ServletException;
import jakarta.servlet.annotation.WebInitParam;
import jakarta.servlet.annotation.WebServlet;

/**
 * Base class of the API tests: Healdan's test database and context, and a
 * real {@link ApiServlet} driven through Spring's servlet mocks. Every
 * response a test receives is checked against {@code openapi.yaml}
 * ({@link Contract}).
 */
public abstract class ApiTestCase extends AbstractHealdanTestCase {

	/** How the names of {@link Uploads#toTempFile}'s copies start */
	private static final String UPLOAD_PREFIX = "healdan-upload";

	protected final HealdanFixtures fx = new HealdanFixtures();

	private MockServletContext servletContext;

	private ApiServlet servlet;

	/**
	 * @return objects to serve as resources besides the Spring beans, such as
	 *         test-only resources; none by default
	 */
	protected List<Object> extraBeans() {
		return List.of();
	}

	@Override
	public void setUp() throws IOException, SQLException, PluginException {
		super.setUp();
		servletContext = new MockServletContext();
		MockServletConfig config = new MockServletConfig(servletContext, "api");
		// The init parameters Tomcat passes
		for (WebInitParam param : ApiServlet.class.getAnnotation(WebServlet.class).initParams())
			config.addInitParameter(param.name(), param.value());
		servlet = new ApiServlet(extraBeans());
		try {
			servlet.init(config);
		} catch (ServletException e) {
			throw new IllegalStateException("The API servlet didn't start", e);
		}
	}

	@Override
	public void tearDown() throws IOException {
		if (servlet != null)
			servlet.destroy();
		super.tearDown();
	}

	/**
	 * @param path the request path from the context root, with any query
	 *        string, e.g. {@code /api/v1/server}
	 * @return the call, to send
	 */
	protected ApiCall get(String path) {
		return call("GET", path);
	}

	protected ApiCall head(String path) {
		return call("HEAD", path);
	}

	protected ApiCall post(String path) {
		return call("POST", path);
	}

	protected ApiCall patch(String path) {
		return call("PATCH", path);
	}

	protected ApiCall put(String path) {
		return call("PUT", path);
	}

	protected ApiCall delete(String path) {
		return call("DELETE", path);
	}

	protected ApiCall options(String path) {
		return call("OPTIONS", path);
	}

	protected ApiCall call(String method, String path) {
		return new ApiCall(servlet, servletContext, method, path);
	}

	/**
	 * Signs a user {@link HealdanFixtures#user} made in, with
	 * {@code POST /v1/auth/tokens}.
	 *
	 * @param user the user
	 * @return the device token
	 */
	protected String signIn(User user) {
		return signIn(user.getUsername(), HealdanFixtures.PASSWORD);
	}

	/**
	 * @return a device token for {@code admin}
	 */
	protected String signInAdmin() {
		return signIn("admin", "admin");
	}

	/**
	 * Signs a user {@link HealdanFixtures#user} made in as CE's sign-in page
	 * does: opens a CE session through CE's sign-in chain and keeps its id in
	 * the HTTP session's {@code sid} attribute, for the web-session route
	 * ({@link ApiCall#webSession}).
	 *
	 * @param user the user
	 * @return the HTTP session, whose {@code sid} attribute is the CE
	 *         session's id
	 */
	protected MockHttpSession signInWeb(User user) {
		Session session;
		try {
			session = SessionManager.get().newSession(user.getUsername(), HealdanFixtures.PASSWORD,
					new Client("web", "127.0.0.1", "localhost"));
		} catch (AuthenticationException e) {
			throw new AssertionError("Couldn't sign " + user.getUsername() + " in to the web page", e);
		}
		if (session == null)
			throw new AssertionError("Couldn't sign " + user.getUsername() + " in to the web page");
		MockHttpSession http = new MockHttpSession(servletContext);
		http.setAttribute(SessionManager.PARAM_SID, session.getSid());
		return http;
	}

	/**
	 * @param http an HTTP session {@link #signInWeb} made
	 * @return the id of the CE session it holds
	 */
	protected static String sid(MockHttpSession http) {
		return (String) http.getAttribute(SessionManager.PARAM_SID);
	}

	private String signIn(String username, String password) {
		ApiResponse response = post("/api/v1/auth/tokens")
				.json(Map.of("username", username, "password", password, "name", "Test device")).send();
		if (response.status() != 201)
			throw new AssertionError("Couldn't sign " + username + " in: " + response);
		return response.json().path("token").textValue();
	}

	/**
	 * Waits for CE's background version saves, which every new document and
	 * check-in starts.
	 */
	protected static void awaitAsyncWork() throws Exception {
		ThreadPoolExecutor pool = ThreadPools.get().getPool("VersionSave");
		long deadline = System.currentTimeMillis() + 20000L;
		while (!pool.getQueue().isEmpty() || pool.getActiveCount() > 0) {
			if (System.currentTimeMillis() > deadline)
				throw new AssertionError("Background version saves didn't finish");
			Thread.sleep(50L);
		}
	}

	/**
	 * Checks an already-filed answer's copy: it is the document as {@code GET /v1/documents/{docNumber}} shows it, but
	 * for {@code properties}, which that answer has and a copy never does (the property columns in mixed lists design,
	 * section 5.2).
	 */
	protected void assertFiledCopy(String token, long docNumber, JsonNode copy) {
		ApiResponse response = get("/api/v1/documents/" + docNumber).token(token).send();
		assertEquals(response.toString(), 200, response.status());
		ObjectNode shown = (ObjectNode) response.json();
		assertTrue(shown.toString(), shown.path("properties").isObject());
		assertFalse(copy.toString(), copy.has("properties"));
		shown.remove("properties");
		assertEquals(shown, copy);
	}

	/**
	 * @return a template on the test database
	 */
	protected JdbcTemplate jdbc() {
		return new JdbcTemplate(Context.get(DataSource.class));
	}

	/**
	 * @return the copies of uploads in the temporary folder: the API's
	 *         ({@code healdan-upload-}) and CXF's of parts over
	 *         {@link ApiServer#MEMORY_THRESHOLD} ({@code cos…tmp}). Nothing
	 *         else, as other code writes there too.
	 */
	protected static Set<String> temporaryFiles() {
		String[] names = new File(System.getProperty("java.io.tmpdir")).list();
		Set<String> files = new TreeSet<>();
		for (String name : names == null ? new String[0] : names)
			if (name.startsWith(UPLOAD_PREFIX) || name.startsWith("cos") && name.endsWith("tmp"))
				files.add(name);
		return files;
	}

	/** Sets one column of a property's row as it is stored, adding the row if the document has none */
	protected void value(Document document, String name, Attribute.Type type, String column, Object value) {
		jdbc().update("""
				insert into ld_document_ext (ld_docid, ld_name, ld_mandatory, ld_type, ld_editor, ld_position,
				                             ld_hidden, ld_readonly, ld_multiple)
				values (?, ?, 0, ?, 0, 0, 0, 0, 0) on conflict (ld_docid, ld_name) do nothing
				""", document.getId(), name, type.ordinal());
		assertEquals(1, jdbc().update("update ld_document_ext set %s = ? where ld_docid = ? and ld_name = ?"
				.formatted(column), value, document.getId(), name));
	}

	/**
	 * @return the API's copies of uploads in the temporary folder
	 */
	protected static List<String> uploadFiles() {
		return temporaryFiles().stream().filter(name -> name.startsWith(UPLOAD_PREFIX)).toList();
	}

	/**
	 * @param size how many
	 * @return that many bytes, each an {@code x}
	 */
	protected static byte[] bytes(int size) {
		byte[] bytes = new byte[size];
		Arrays.fill(bytes, (byte) 'x');
		return bytes;
	}
}
