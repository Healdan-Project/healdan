// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.web;

import static java.nio.charset.StandardCharsets.ISO_8859_1;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import javax.sql.DataSource;

import org.apache.logging.log4j.Level;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.AuthenticationManager;
import org.springframework.security.core.context.SecurityContextHolder;

import com.logicaldoc.core.security.spring.AnonymousLoginFilter;
import com.logicaldoc.healdan.AbstractHealdanTestCase;
import com.logicaldoc.healdan.HealdanStartupException;
import com.logicaldoc.healdan.support.ConfigSnapshot;
import com.logicaldoc.healdan.support.LogCapture;
import com.logicaldoc.util.config.ContextProperties;
import com.logicaldoc.util.spring.Context;

/**
 * The settings Healdan fixes at every start (Admin app Stage 2 spec section 9.3): each one set otherwise is put right
 * and named, in the file too; a second start changes nothing and logs nothing; and an old anonymous link signs no one
 * in.
 */
public class FixedSettingsTest extends AbstractHealdanTestCase {

	/** The shared config as it was, which testAnAnonymousLinkSignsNoOneIn changes */
	private ConfigSnapshot saved;

	private File folder;

	@Before
	public void save() {
		saved = ConfigSnapshot.take();
	}

	@After
	public void putBack() throws Exception {
		SecurityContextHolder.clearContext();
		saved.restore();
		if (folder != null) {
			for (File file : folder.listFiles())
				Files.delete(file.toPath());
			Files.delete(folder.toPath());
		}
	}

	@Test
	public void testTheValues() {
		Map<String, String> expected = new LinkedHashMap<>();
		expected.put("default.anonymous.enabled", "false");
		expected.put("security.geolocation.enabled", "false");
		expected.put("default.history.events", "all");
		expected.put("webservice.enabled", "false");
		expected.put("webdav.enabled", "false");
		expected.put("cmis.enabled", "false");
		assertEquals(expected, FixedSettings.VALUES);
		assertEquals(new ArrayList<>(expected.keySet()), new ArrayList<>(FixedSettings.VALUES.keySet()));
	}

	/**
	 * Each key set otherwise, or missing, is put right in memory and in the file, and named in the result and in one
	 * info line; another tenant's anonymous sign-in goes off too; a key already right isn't named
	 */
	@Test
	public void testPutsEachRight() throws Exception {
		File file = file("""
				default.anonymous.enabled=true
				security.geolocation.enabled = true
				default.history.events=event.stored,event.checkedin
				webservice.enabled = true
				webdav.enabled=TRUE
				other.anonymous.enabled=true
				other.anonymous.user=admin
				kept=as it was
				""");
		ContextProperties config = new ContextProperties(file);

		List<String> changed;
		try (LogCapture log = LogCapture.of(FixedSettings.class, Level.DEBUG)) {
			changed = FixedSettings.apply(config);

			assertEquals(1, log.lines().size());
			String line = log.lines().get(0);
			assertTrue(line, line.startsWith("INFO "));
			for (String key : changed)
				assertTrue(line, line.contains(key));
		}

		assertEquals(List.of("default.anonymous.enabled", "security.geolocation.enabled", "default.history.events",
				"webservice.enabled", "webdav.enabled", "cmis.enabled", "other.anonymous.enabled"), changed);
		ContextProperties written = new ContextProperties(file);
		for (ContextProperties read : List.of(config, written)) {
			FixedSettings.VALUES.forEach((key, value) -> assertEquals(key, value, read.getProperty(key)));
			assertEquals("false", read.getProperty("other.anonymous.enabled"));
			assertEquals("admin", read.getProperty("other.anonymous.user"));
			assertEquals("as it was", read.getProperty("kept"));
		}
	}

	@Test
	public void testASecondApplyChangesNothingAndLogsNothing() throws Exception {
		File file = file("""
				default.anonymous.enabled=true
				webdav.enabled=true
				""");
		ContextProperties config = new ContextProperties(file);
		assertEquals(6, FixedSettings.apply(config).size());
		// The file as written, with its date line, to the second: a write a second later would differ
		byte[] text = Files.readAllBytes(file.toPath());
		Thread.sleep(1100);

		try (LogCapture log = LogCapture.of(FixedSettings.class, Level.TRACE)) {
			assertEquals(List.of(), FixedSettings.apply(config));
			assertEquals(List.of(), FixedSettings.apply(new ContextProperties(file)));
			assertEquals(List.of(), log.lines());
		}
		assertEquals(new String(text, ISO_8859_1), Files.readString(file.toPath(), ISO_8859_1));
	}

	/**
	 * context-override.properties is read over context.properties, so a key it sets otherwise is still wrong after
	 * the file is put right: a warning names the key and the file to change, and the result names it only once it's
	 * changed
	 */
	@Test
	public void testAnOverrideIsNamed() throws Exception {
		File file = file("webdav.enabled=true\n");
		Files.writeString(new File(folder, "context-override.properties").toPath(), "cmis.enabled=true\n", ISO_8859_1);
		ContextProperties config = new ContextProperties(file);

		try (LogCapture log = LogCapture.of(FixedSettings.class, Level.DEBUG)) {
			List<String> changed = FixedSettings.apply(config);

			assertTrue(changed.toString(), changed.contains("webdav.enabled"));
			List<String> warnings = log.lines().stream().filter(l -> l.startsWith("WARN ")).toList();
			assertEquals(log.lines().toString(), 1, warnings.size());
			assertTrue(warnings.get(0), warnings.get(0).contains("cmis.enabled"));
			assertTrue(warnings.get(0), warnings.get(0).contains("context-override.properties"));
		}
	}

	/**
	 * A tenant's switch set only in context-override.properties, which stringPropertyNames() doesn't see, and the bare
	 * anonymous.enabled CE falls back to, go off in the file too, and the override is named
	 */
	@Test
	public void testAnOverriddenTenantAndTheBareSwitchAreFixed() throws Exception {
		// A second tenant, as CE's own test data has it
		new JdbcTemplate(Context.get(DataSource.class)).update("insert into ld_tenant (ld_id, ld_lastmodified, ld_deleted,"
				+ " ld_tenantid, ld_name, ld_displayname, ld_type, ld_enabled, ld_recordversion)"
				+ " values (2, current_timestamp, 0, 2, 'tenant2', 'Tenant 2', 0, 1, 1)");
		File file = file("anonymous.enabled=true\n");
		Files.writeString(new File(folder, "context-override.properties").toPath(), "tenant2.anonymous.enabled=true\n",
				ISO_8859_1);
		ContextProperties config = new ContextProperties(file);

		try (LogCapture log = LogCapture.of(FixedSettings.class, Level.DEBUG)) {
			List<String> changed = FixedSettings.apply(config);

			assertTrue(changed.toString(), changed.contains("anonymous.enabled"));
			assertTrue(changed.toString(), changed.contains("tenant2.anonymous.enabled"));
			List<String> warnings = log.lines().stream().filter(l -> l.startsWith("WARN ")).toList();
			assertEquals(log.lines().toString(), 1, warnings.size());
			assertTrue(warnings.get(0), warnings.get(0).contains("tenant2.anonymous.enabled"));
		}
		ContextProperties written = new ContextProperties(file);
		assertEquals("false", written.get("anonymous.enabled"));
		assertEquals("false", written.get("tenant2.anonymous.enabled"));
	}

	/** A file that can't be written stops the start, rather than leaving the services' and anonymous switches on */
	@Test
	public void testAFailedWriteStopsTheStart() throws Exception {
		ContextProperties unwritable = new ContextProperties(
				new ByteArrayInputStream("webdav.enabled=true\n".getBytes(ISO_8859_1)));

		HealdanStartupException e = assertThrows(HealdanStartupException.class, () -> FixedSettings.apply(unwritable));
		assertTrue(e.getMessage(), e.getMessage().contains("context.properties"));
	}

	/**
	 * An old link with ?anonymous=login signed anyone in as the anonymous user while it was on: once the settings are
	 * fixed, CE's AnonymousLoginFilter asks nothing of the authentication and lets the request on unauthenticated,
	 * so CE's security sends it to sign in as any other (LoginLandingFilter, to /signin/)
	 */
	@Test
	public void testAnAnonymousLinkSignsNoOneIn() throws Exception {
		ContextProperties config = Context.get().getConfig();
		config.setProperty("default.anonymous.enabled", "true");
		config.setProperty("default.anonymous.user", "admin");
		List<Object> asked = new ArrayList<>();
		DefaultListableBeanFactory beans = ((GenericApplicationContext) context).getDefaultListableBeanFactory();
		beans.registerSingleton("fixedSettingsTestAuthentication", (AuthenticationManager) token -> {
			asked.add(token);
			return token;
		});

		// While it's on, the link asks for the anonymous user's sign-in
		anonymousLink();
		assertEquals(1, asked.size());

		assertTrue(FixedSettings.apply().contains("default.anonymous.enabled"));

		asked.clear();
		MockHttpServletResponse response = new MockHttpServletResponse();
		MockFilterChain chain = anonymousLink(response);
		assertEquals(List.of(), asked);
		assertNull(SecurityContextHolder.getContext().getAuthentication());
		assertNull(response.getCookie("ldoc-sid"));
		assertNotNull("the request goes on, to CE's security", chain.getRequest());
		assertEquals("false", new ContextProperties(new File("target/test-classes/pg-context.properties"))
				.getProperty("default.anonymous.enabled"));
	}

	private MockFilterChain anonymousLink() throws Exception {
		return anonymousLink(new MockHttpServletResponse());
	}

	private static MockFilterChain anonymousLink(MockHttpServletResponse response) throws Exception {
		SecurityContextHolder.clearContext();
		MockHttpServletRequest request = new MockHttpServletRequest("GET", "/frontend.jsp");
		request.setParameter("anonymous", "login");
		request.setQueryString("anonymous=login");
		MockFilterChain chain = new MockFilterChain();
		new AnonymousLoginFilter().doFilter(request, response, chain);
		return chain;
	}

	/** A context.properties of the text, alone in a folder of its own */
	private File file(String text) throws Exception {
		folder = Files.createTempDirectory(new File("target").toPath(), "fixed-settings").toFile();
		File file = new File(folder, "context.properties");
		Files.writeString(file.toPath(), text, ISO_8859_1);
		return file;
	}
}
