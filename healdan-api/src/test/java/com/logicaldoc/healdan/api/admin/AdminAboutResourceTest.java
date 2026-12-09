// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api.admin;

import static com.logicaldoc.healdan.api.admin.AdminMattersResourceTest.assertProblem;
import static com.logicaldoc.healdan.api.admin.PeopleFixtures.records;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.springframework.mock.web.MockHttpSession;

import com.fasterxml.jackson.databind.JsonNode;
import com.logicaldoc.healdan.admin.AdminArea;
import com.logicaldoc.healdan.admin.about.AboutTestHooks;
import com.logicaldoc.healdan.api.ApiCall;
import com.logicaldoc.healdan.api.ApiJson;
import com.logicaldoc.healdan.api.ApiResponse;
import com.logicaldoc.healdan.api.ApiTestCase;
import com.logicaldoc.healdan.signin.Preset;
import com.logicaldoc.healdan.signin.SignInProvider;
import com.logicaldoc.healdan.signin.SignInProviders;
import com.logicaldoc.util.config.ContextProperties;
import com.logicaldoc.util.spring.Context;

/**
 * Settings &gt; About's routes, {@code /v1/admin/about} and its report (Admin app Stage 2 spec section 7.9), each
 * answer checked against {@code openapi-admin.yaml}: the page, the report as a download, the routes for administrators
 * on the web session only, and Review Focus 3, no secret in either: a planted variable and property, the database's
 * password, the mail server's password and a provider's client secret, under names that say so and names that don't.
 */
public class AdminAboutResourceTest extends ApiTestCase {

	private static final String ABOUT = "/api/v1/admin/about";

	private static final String REPORT = ABOUT + "/report";

	private static final String SMTP_PASSWORD = "Smtp-Pw-0b5d-Planted";

	private static final String CLIENT_SECRET = "Client.Secret-Planted-8e1";

	private static final String PROPERTY_SECRET = "Prop-Pw-91ce";

	private static final List<String> PROPERTIES = List.of("healdan.test.password", "healdan.test.note");

	private String savedSmtpPassword;

	private MockHttpSession web;

	@Before
	public void prepare() throws Exception {
		savedSmtpPassword = config().getProperty("default.smtp.password");
		web = signInWeb(fx.user("boss", "admin"));
	}

	@After
	public void putBack() {
		AboutTestHooks.reset();
		for (String property : PROPERTIES)
			System.clearProperty(property);
		if (savedSmtpPassword == null)
			config().remove("default.smtp.password");
		else
			config().setProperty("default.smtp.password", savedSmtpPassword);
	}

	@Test
	public void testTheArea() {
		assertEquals(AdminArea.SETTINGS, AdminAboutResource.class.getAnnotation(AdminRoute.class).value());
	}

	@Test
	public void testAbout() throws Exception {
		AboutTestHooks.plantEnvironment(Map.of("HEALDAN_PLAIN", "visible-value"));

		ApiResponse answer = ok(get(ABOUT).webSession(web).send());
		JsonNode about = answer.json();

		// Never kept by a browser or a proxy, as the report isn't (Phase 4's final review)
		assertEquals("no-store", answer.header("Cache-Control"));
		assertEquals("LogicalDOC Community Edition", about.path("basedOn").textValue());
		assertEquals(config().getProperty("product.release"), about.path("version").textValue());
		assertTrue(about.path("build").isNull());
		assertEquals("LGPL-3.0-only", about.path("licence").path("id").textValue());
		assertEquals("https://docs.healdan.com", about.path("docs").textValue());
		assertEquals("PostgreSQL", about.path("database").path("product").textValue());
		boolean found = false;
		for (JsonNode part : about.path("parts"))
			found |= "healdan-core".equals(part.path("id").textValue())
					&& AboutTestHooks.rootVersion().equals(part.path("version").textValue());
		assertTrue(about.path("parts").toString(), found);
		assertEquals("visible-value", value(about, "system", "HEALDAN_PLAIN"));
		// Reading isn't recorded
		assertEquals(List.of(), records());
	}

	@Test
	public void testTheReport() {
		Instant before = Instant.now().minusSeconds(1);
		ApiResponse report = ok(get(REPORT).webSession(web).send());

		assertTrue(report.header("Content-Type"), report.header("Content-Type").startsWith("text/plain"));
		assertEquals("no-store", report.header("Cache-Control"));
		String disposition = report.header("Content-Disposition");
		assertTrue(disposition, disposition.matches("attachment; filename=\"healdan-about-\\d{8}-\\d{6}\\.txt\""));
		String text = report.text();
		assertTrue(text, text.startsWith("Healdan\nVersion: "));
		assertTrue(text, text.contains("Based on: LogicalDOC Community Edition\n"));
		Instant made = Instant.parse(text.substring(text.lastIndexOf("Made ") + 5).strip());
		assertFalse(made.isBefore(before.truncatedTo(java.time.temporal.ChronoUnit.SECONDS)));
		assertEquals("healdan-about-20261209-104107.txt",
				AdminAboutResource.fileName(Instant.parse("2026-12-09T10:41:07Z")));
		assertEquals(List.of(), records());
	}

	@Test
	public void testNonAdministrator403() throws Exception {
		MockHttpSession clerk = signInWeb(fx.user("clerk"));
		String token = signInAdmin();

		for (ApiCall call : List.of(get(ABOUT), get(REPORT)))
			assertProblem(call.webSession(clerk).send(), 403, "admins-only", null);
		for (ApiCall call : List.of(get(ABOUT), get(REPORT)))
			assertProblem(call.token(token).send(), 403, "web-session-only", null);
	}

	/** Review Focus 3: no secret in the page or the report, whatever its name and wherever it stands */
	@Test
	public void testNoSecretInThePageOrTheReport() throws Exception {
		String jdbcPassword = config().getProperty("jdbc.password");
		config().setProperty("default.smtp.password", SMTP_PASSWORD);
		SignInProvider p = SignInProvider.fromPreset("entra", Preset.ENTRA);
		SignInProviders.get().save(new SignInProvider("entra", Preset.ENTRA, "Entra", false,
				"https://login.entra.example/v2.0", "client-entra", false, p.identityClaim(), p.usernameClaim(),
				p.emailClaim(), p.groupsClaim(), p.linkByEmail()), CLIENT_SECRET);

		Map<String, String> planted = new HashMap<>();
		planted.put("HEALDAN_TEST_SECRET", "hunter2");
		planted.put("CATALINA_OPTS", "-Xmx2g -Ddb.password=catalina-pw-42 -Dfile.encoding=UTF-8");
		planted.put("HTTPS_PROXY", "http://bob:proxy-url-pw@proxy.example:3128");
		planted.put("NOTE_ONE", "jdbc " + jdbcPassword + ", smtp " + SMTP_PASSWORD);
		planted.put("NOTE_TWO", "client " + CLIENT_SECRET + " and hunter2");
		AboutTestHooks.plantEnvironment(planted);
		System.setProperty("healdan.test.password", PROPERTY_SECRET);
		System.setProperty("healdan.test.note", "the property is " + PROPERTY_SECRET);

		List<ApiResponse> answers = new ArrayList<>();
		answers.add(ok(get(ABOUT).webSession(web).send()));
		answers.add(ok(get(REPORT).webSession(web).send()));

		for (String secret : List.of("hunter2", "catalina-pw-42", "proxy-url-pw", jdbcPassword, SMTP_PASSWORD,
				CLIENT_SECRET, PROPERTY_SECRET))
			for (ApiResponse answer : answers)
				assertNoSecret(answer.text(), secret);
		JsonNode about = answers.get(0).json();
		assertEquals("********", value(about, "system", "HEALDAN_TEST_SECRET"));
		assertEquals("-Xmx2g -Ddb.password=******** -Dfile.encoding=UTF-8", value(about, "system", "CATALINA_OPTS"));
		assertEquals("********", value(about, "java", "healdan.test.password"));
		assertTrue(answers.get(1).text().contains("system HEALDAN_TEST_SECRET=********\n"));
	}

	private static String value(JsonNode about, String scope, String name) {
		for (JsonNode row : about.path("environment"))
			if (scope.equals(row.path("scope").textValue()) && name.equals(row.path("name").textValue()))
				return row.path("value").textValue();
		throw new AssertionError("No " + scope + " " + name);
	}

	private static ApiResponse ok(ApiResponse response) {
		assertEquals(response.toString(), 200, response.status());
		return response;
	}

	/** Asserts the text holds the secret neither as it is nor as JSON writes it */
	private static void assertNoSecret(String text, String secret) throws Exception {
		String json = ApiJson.mapper().writeValueAsString(secret);
		assertFalse(secret, text.contains(secret) || text.contains(json.substring(1, json.length() - 1)));
	}

	private static ContextProperties config() {
		return Context.get().getConfig();
	}
}
