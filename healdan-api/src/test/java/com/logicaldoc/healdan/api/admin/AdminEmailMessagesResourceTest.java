// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api.admin;

import static com.logicaldoc.healdan.api.admin.AdminMattersResourceTest.assertProblem;
import static com.logicaldoc.healdan.api.admin.AdminUsersResourceTest.assertFields;
import static com.logicaldoc.healdan.api.admin.PeopleFixtures.records;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CopyOnWriteArrayList;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.springframework.mock.web.MockHttpSession;

import com.fasterxml.jackson.databind.JsonNode;
import com.logicaldoc.core.communication.EMail;
import com.logicaldoc.core.communication.MessageTemplate;
import com.logicaldoc.core.communication.MessageTemplateDAO;
import com.logicaldoc.core.security.Tenant;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.core.security.user.UserDAO;
import com.logicaldoc.healdan.admin.AdminArea;
import com.logicaldoc.healdan.admin.messages.EmailMessageKind;
import com.logicaldoc.healdan.admin.settings.EmailNotSetUp;
import com.logicaldoc.healdan.api.ApiCall;
import com.logicaldoc.healdan.api.ApiResponse;
import com.logicaldoc.healdan.api.ApiTestCase;
import com.logicaldoc.healdan.api.admin.AdminMattersResourceTest.Body;
import com.logicaldoc.healdan.signin.SignInTestHooks;
import com.logicaldoc.util.config.ContextProperties;
import com.logicaldoc.util.spring.Context;

/**
 * Settings &gt; Email &gt; Messages' routes ({@link AdminEmailMessagesResource}, issue #373): the list, a message, its
 * save, preview, restore and test, the order of their checks, and who gets in.
 */
public class AdminEmailMessagesResourceTest extends ApiTestCase {

	private static final String MESSAGES = "/api/v1/admin/settings/email/messages";

	private static final String RESET = MESSAGES + "/reset-link";

	private static final List<String> LD_KEYS = List.of("default.smtp.host", "default.smtp.sender");

	private final Map<String, String> savedConfig = new HashMap<>();

	private final List<EMail> emails = new CopyOnWriteArrayList<>();

	private User boss;

	private MockHttpSession web;

	@Before
	public void prepare() throws Exception {
		for (String name : LD_KEYS)
			savedConfig.put(name, config().getProperty(name));
		// Outgoing email set up
		config().setProperty("default.smtp.host", "smtp.firm.example");
		config().setProperty("default.smtp.sender", "office@firm.example");
		SignInTestHooks.captureEmails(emails);
		boss = fx.user("boss", "admin");
		web = signInWeb(boss);
	}

	@After
	public void finish() throws Exception {
		SignInTestHooks.reset();
		for (Map.Entry<String, String> saved : savedConfig.entrySet())
			if (saved.getValue() == null)
				config().remove(saved.getKey());
			else
				config().setProperty(saved.getKey(), saved.getValue());
		config().write();
	}

	@Test
	public void testTheArea() {
		assertEquals(AdminArea.SETTINGS,
				AdminEmailMessagesResource.class.getAnnotation(AdminRoute.class).value());
	}

	@Test
	public void testTextInAnotherLanguage() throws Exception {
		// Text an older screen wrote, in a language the server offers nobody
		MessageTemplate old = new MessageTemplate();
		old.setTenantId(Tenant.DEFAULT_ID);
		old.setName(EmailMessageKind.RESET_LINK.template());
		old.setLanguage("de");
		old.setType(MessageTemplate.Type.SYSTEM);
		old.setSubject("Alt");
		old.setBody("$url");
		MessageTemplateDAO.get().store(old);

		JsonNode german = ok(get(RESET + "?language=de").webSession(web).send()).json();
		assertEquals("Alt", german.path("subject").textValue());
		assertTrue(german.path("stored").booleanValue());
		german = ok(put(RESET + "?language=de").webSession(web).json(Map.of("subject", "Neu", "body", "$url"))
				.send()).json();
		assertEquals("Neu", german.path("subject").textValue());
		// The English text is untouched
		assertEquals("$product - $I18N.get('passwordrequest')",
				ok(get(RESET).webSession(web).send()).json().path("subject").textValue());

		assertProblem(get(RESET + "?language=xx").webSession(web).send(), 400, "bad-request", null);
		assertProblem(delete(RESET).webSession(web).send(), 400, "bad-request", null);
		german = ok(delete(RESET + "?language=de").webSession(web).send()).json();
		assertFalse(german.path("stored").booleanValue());
		assertEquals("$product - $I18N.get('passwordrequest')", german.path("subject").textValue());
	}

	@Test
	public void testTheListAndAMessage() throws Exception {
		JsonNode list = ok(get(MESSAGES).webSession(web).send()).json().path("items");
		List<String> keys = new ArrayList<>();
		for (JsonNode item : list) {
			keys.add(item.path("key").textValue());
			assertFalse(item.toString(), item.path("edited").booleanValue());
			// Each one the list names is a message
			JsonNode message = ok(get(MESSAGES + "/" + item.path("key").textValue()).webSession(web).send()).json();
			assertEquals(item.path("title").textValue(), message.path("title").textValue());
			assertFalse(message.toString(), message.path("preview").isNull());
			assertEquals(0, message.path("bodyProblems").size());
			assertEquals("en", message.path("language").textValue());
			assertTrue(message.path("stored").booleanValue());
			assertEquals("en", message.path("languages").get(0).path("code").textValue());
			assertTrue(message.path("values").size() > 1);
		}
		assertEquals(List.of("temporary-password", "reset-link", "emergency-sign-in", "sign-ins-blocked", "new-device",
				"job-report"), keys);

		JsonNode reset = ok(get(RESET).webSession(web).send()).json();
		assertEquals("Reset link", reset.path("title").textValue());
		assertEquals("$product - $I18N.get('passwordrequest')", reset.path("subject").textValue());
		assertEquals("$url", reset.path("values").get(0).path("insert").textValue());
		assertTrue(reset.path("preview").path("html").textValue().contains("reset?token="));

		// The settings routes beside it still answer
		ok(get("/api/v1/admin/settings/email").webSession(web).send());
		assertEquals(List.of(), records());
	}

	@Test
	public void testSavePreviewAndRestore() throws Exception {
		Body text = text("Choose a password for $product", "Hello $user.firstName,\r\n<a href=\"$url\">Go</a>");

		JsonNode preview = ok(post(RESET + "/preview").webSession(web).json(text).send()).json();
		assertEquals("Choose a password for Healdan", preview.path("subject").textValue());
		assertTrue(preview.path("html").textValue().startsWith("Hello Alex,\n<a href=\"https://"));
		assertFalse(ok(get(RESET).webSession(web).send()).json().path("edited").booleanValue());
		assertEquals(List.of(), records());

		JsonNode saved = ok(put(RESET).webSession(web).json(text).send()).json();
		assertTrue(saved.path("edited").booleanValue());
		assertEquals("Hello $user.firstName,\n<a href=\"$url\">Go</a>", saved.path("body").textValue());
		assertEquals("Choose a password for Healdan", saved.path("preview").path("subject").textValue());
		assertEquals(saved, ok(get(RESET).webSession(web).send()).json());
		assertEquals(1, records().size());
		assertTrue(records().get(0), records().get(0).contains("email-message.changed"));
		assertTrue(records().get(0), records().get(0).contains("Reset link"));

		JsonNode restored = ok(post(RESET + "/restore").webSession(web).send()).json();
		assertFalse(restored.path("edited").booleanValue());
		assertEquals("$product - $I18N.get('passwordrequest')", restored.path("subject").textValue());
		assertEquals(2, records().size());
		assertTrue(records().get(1), records().get(1).contains("email-message.restored"));
	}

	@Test
	public void testTheChecksInOrder() throws Exception {
		// 400 for the body, before the key's 404
		for (String route : List.of("", "/preview", "/test")) {
			ApiCall call = route.isEmpty() ? put(MESSAGES + "/nothing") : post(MESSAGES + "/nothing" + route);
			assertProblem(call.webSession(web).json(new Body().with("subject", 5).with("body", List.of())).send(), 400,
					"bad-request", null);
			call = route.isEmpty() ? put(MESSAGES + "/nothing") : post(MESSAGES + "/nothing" + route);
			assertProblem(call.webSession(web).json(text("a", "b").with("edited", true)).send(), 400, "bad-request",
					null);
		}
		// 404 for a key no message has, a template only the Classic Interface sends from included
		for (String key : List.of("nothing", "newdoc", "psw.rec2", "RESET-LINK")) {
			assertProblem(get(MESSAGES + "/" + key).webSession(web).send(), 404, "not-found", null);
			assertProblem(put(MESSAGES + "/" + key).webSession(web).json(text("", "")).send(), 404, "not-found", null);
			assertProblem(post(MESSAGES + "/" + key + "/preview").webSession(web).json(text("", "")).send(), 404,
					"not-found", null);
			assertProblem(post(MESSAGES + "/" + key + "/restore").webSession(web).send(), 404, "not-found", null);
			assertProblem(post(MESSAGES + "/" + key + "/test").webSession(web).json(text("", "")).send(), 404,
					"not-found", null);
		}
		// 422 for both fields at once, text left out being blank
		assertFields(put(RESET).webSession(web).json(new Body()).send(), "subject:required", "body:required");
		assertFields(post(RESET + "/preview").webSession(web).json(text(" ", null)).send(), "subject:required",
				"body:required");
		assertFields(put(RESET).webSession(web).json(text("s".repeat(1001), "b".repeat(4001))).send(),
				"subject:too-long", "body:too-long");
		ApiResponse refused = put(RESET).webSession(web)
				.json(text("$password", "$ClassTool.newInstance('java.lang.ProcessBuilder')")).send();
		assertFields(refused, "subject:invalid", "body:invalid");
		assertTrue(refused.toString(), refused.text().contains("$ClassTool"));
		assertFields(post(RESET + "/test").webSession(web).json(text("Fine", "#set($x = 1)")).send(), "body:invalid");

		// Nothing changed, sent or recorded
		assertFalse(ok(get(RESET).webSession(web).send()).json().path("edited").booleanValue());
		assertEquals(List.of(), emails);
		assertEquals(List.of(), records());
	}

	@Test
	public void testSendMeATest() throws Exception {
		// The address as stored now, not as the session read it at sign-in
		jdbc().update("update ld_user set ld_email = ? where ld_id = ?", "boss@firm.example", boss.getId());
		UserDAO.get().evict(boss.getId());
		Body text = text("Test for $user.firstName", "<b>$url</b>");

		JsonNode sent = ok(post(RESET + "/test").webSession(web).json(text).send()).json();
		assertEquals("boss@firm.example", sent.path("to").textValue());
		assertTrue(sent.path("sent").booleanValue());
		assertEquals(1, emails.size());
		assertEquals("Test for Alex", emails.get(0).getSubject());
		assertEquals("boss@firm.example", emails.get(0).getRecipients().iterator().next().getAddress());

		SignInTestHooks.refuseEmails("550 5.7.1 Relaying denied");
		JsonNode refused = ok(post(RESET + "/test").webSession(web).json(text).send()).json();
		assertFalse(refused.path("sent").booleanValue());
		assertEquals("550 5.7.1 Relaying denied", refused.path("answer").textValue());

		// Not set up: its own code, after the fields' 422
		config().setProperty("default.smtp.host", "localhost");
		assertFields(post(RESET + "/test").webSession(web).json(text("", "")).send(), "subject:required",
				"body:required");
		assertProblem(post(RESET + "/test").webSession(web).json(text).send(), 409, "email-not-set-up",
				EmailNotSetUp.MESSAGE);
		// Not stored, not recorded
		assertFalse(ok(get(RESET).webSession(web).send()).json().path("edited").booleanValue());
		assertEquals(List.of(), records());
	}

	@Test
	public void testNonAdministrator403() throws Exception {
		MockHttpSession clerk = signInWeb(fx.user("clerk"));
		String token = signInAdmin();
		String before = ok(get(RESET).webSession(web).send()).text();

		for (ApiCall call : everyRoute())
			assertProblem(call.webSession(clerk).send(), 403, "admins-only", null);
		for (ApiCall call : everyRoute())
			assertProblem(call.token(token).send(), 403, "web-session-only", null);

		assertEquals(List.of(), records());
		assertEquals(List.of(), emails);
		assertEquals(before, ok(get(RESET).webSession(web).send()).text());
	}

	/** Every Messages route, each with a body it takes */
	private List<ApiCall> everyRoute() {
		Body text = text("Changed", "Changed <b>$url</b>");
		return List.of(get(MESSAGES), get(RESET), put(RESET).json(text), post(RESET + "/preview").json(text),
				post(RESET + "/restore"), post(RESET + "/test").json(text));
	}

	private static Body text(String subject, String body) {
		return new Body().with("subject", subject).with("body", body);
	}

	private static ContextProperties config() {
		return Context.get().getConfig();
	}

	private static ApiResponse ok(ApiResponse response) {
		assertEquals(response.toString(), 200, response.status());
		return response;
	}
}
