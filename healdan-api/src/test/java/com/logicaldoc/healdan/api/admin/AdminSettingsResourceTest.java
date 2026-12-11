// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api.admin;

import static com.logicaldoc.healdan.api.admin.AdminMattersResourceTest.assertProblem;
import static com.logicaldoc.healdan.api.admin.AdminUsersResourceTest.assertFields;
import static com.logicaldoc.healdan.api.admin.PeopleFixtures.records;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.net.URL;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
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
import com.logicaldoc.core.folder.Folder;
import com.logicaldoc.core.folder.FolderDAO;
import com.logicaldoc.core.security.Tenant;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.core.security.user.UserDAO;
import com.logicaldoc.healdan.admin.AdminArea;
import com.logicaldoc.healdan.admin.settings.EmailNotSetUp;
import com.logicaldoc.healdan.api.ApiCall;
import com.logicaldoc.healdan.api.ApiJson;
import com.logicaldoc.healdan.api.ApiResponse;
import com.logicaldoc.healdan.api.ApiTestCase;
import com.logicaldoc.healdan.api.admin.AdminMattersResourceTest.Body;
import com.logicaldoc.healdan.api.admin.SettingsView.EmailBody;
import com.logicaldoc.healdan.docnumber.DocNumberCounter;
import com.logicaldoc.healdan.matter.Matter;
import com.logicaldoc.healdan.signin.SignInTestHooks;
import com.logicaldoc.healdan.support.HealdanFixtures;
import com.logicaldoc.healdan.support.LogCapture;
import com.logicaldoc.util.config.ContextProperties;
import com.logicaldoc.util.spring.Context;

/**
 * The Settings routes, {@code /v1/admin/settings} (Admin app Stage 2 spec sections 6.2, 7.3 to 7.6 and 8.1), every
 * answer checked against {@code openapi-admin.yaml}: Firm and its Raise..., Passwords and Sessions, Documents, and
 * Email with its Send Test Email. The checks come in the contract's order, a {@code 422} names every field refused at
 * once, by the member's name, a save that couldn't write the configuration file is {@code 500 settings-not-saved}, and
 * neither the mail server's password nor Microsoft 365's client secret is in any answer, problem, record or log line.
 */
public class AdminSettingsResourceTest extends ApiTestCase {

	private static final String SETTINGS = "/api/v1/admin/settings";

	private static final String FIRM = SETTINGS + "/firm";

	private static final String RAISE = FIRM + "/next-document-number";

	private static final String ACCESS = SETTINGS + "/access";

	private static final String DOCUMENTS = SETTINGS + "/documents";

	private static final String EMAIL = SETTINGS + "/email";

	private static final String TEST_EMAIL = EMAIL + "/test";

	private static final String INDEXING = SETTINGS + "/indexing";

	private static final String PASSWORD = "Mail-Pw-6c1e-Secret";

	private static final String CLIENT_SECRET = "Cs~4kQ.9wPz_Secret";

	/** The LogicalDOC settings these pages write, put back after each test, as later tests read the file */
	private static final List<String> LD_KEYS = List.of("default.upload.maxsize", "default.upload.disallow",
			"default.gui.preview.maxfilesize", "default.password.size", "default.password.uppercase",
			"default.password.lowercase", "default.password.digit", "default.password.special", "default.password.ttl",
			"default.password.enforcehistory", "default.gui.lostpassword.show", "default.session.timeout",
			"default.password.checklogin", "default.smtp.protocol", "default.smtp.host", "default.smtp.port",
			"default.smtp.connectionSecurity", "default.smtp.username", "default.smtp.password",
			"default.smtp.sender", "default.smtp.clientId", "default.smtp.clientSecret", "default.smtp.clientTenant",
			"default.smtp.save.folderId", "default.smtp.save.foldering", "default.index.includes", "default.index.excludes", "default.index.ignorecontenterror",
			"default.index.skiponerror", "default.parser.timeout", "index.maxtext", "threadpool.IndexerTask.max");

	private final Map<String, String> savedConfig = new HashMap<>();

	private final List<EMail> emails = new CopyOnWriteArrayList<>();

	private User boss;

	private MockHttpSession web;

	@Before
	public void prepare() throws Exception {
		for (String name : LD_KEYS)
			savedConfig.put(name, config().getProperty(name));
		// As the shipped file has them: outgoing email not set up, and an idle sign-out
		config().setProperty("default.smtp.protocol", "smtp");
		config().setProperty("default.smtp.host", "localhost");
		config().setProperty("default.smtp.port", "25");
		config().setProperty("default.smtp.connectionSecurity", "0");
		config().setProperty("default.smtp.username", "");
		config().setProperty("default.smtp.password", "");
		config().setProperty("default.smtp.sender", "logicaldoc@acme.com");
		config().setProperty("default.smtp.clientId", "");
		config().setProperty("default.smtp.clientSecret", "");
		config().setProperty("default.smtp.clientTenant", "");
		config().setProperty("default.session.timeout", "30");
		// No copy of sent email, as shipped
		config().setProperty("default.smtp.save.folderId", "");
		config().setProperty("default.smtp.save.foldering", "3");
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
		assertEquals(AdminArea.SETTINGS, AdminSettingsResource.class.getAnnotation(AdminRoute.class).value());
	}

	// Firm

	@Test
	public void testFirm() throws Exception {
		JsonNode firm = ok(get(FIRM).webSession(web).send()).json();
		assertEquals("Matter", firm.path("matterLabel").textValue());
		assertEquals("Matters", firm.path("matterLabelPlural").textValue());
		assertEquals("PER_CLIENT", firm.path("numbering").textValue());
		assertEquals(30, firm.path("recentDays").asInt());
		assertEquals(DocNumberCounter.get().peekNext(), firm.path("nextDocumentNumber").asLong());
		List<String> options = texts(firm.path("classOptions"));
		assertFalse(options.isEmpty());
		assertTrue(options.contains(firm.path("defaultClass").textValue()));
		assertEquals(0, firm.path("numberingClashes").size());

		String docClass = options.get(options.size() - 1);
		JsonNode saved = ok(put(FIRM).webSession(web).json(firm("Case", "Cases", "SYSTEM_WIDE", docClass, 90)).send())
				.json();

		assertEquals("Case", saved.path("matterLabel").textValue());
		assertEquals("Cases", saved.path("matterLabelPlural").textValue());
		assertEquals("SYSTEM_WIDE", saved.path("numbering").textValue());
		assertEquals(docClass, saved.path("defaultClass").textValue());
		assertEquals(90, saved.path("recentDays").asInt());
		assertEquals(saved, ok(get(FIRM).webSession(web).send()).json());
		assertEquals(List.of("settings.changed"), actions());
		String detail = PeopleFixtures.detail("settings.changed");
		assertTrue(detail, detail.contains("\"matterLabel\":{\"before\":\"Matter\",\"after\":\"Case\"}"));

		// The same page again changes nothing, and isn't recorded
		ok(put(FIRM).webSession(web).json(firm("Case", "Cases", "SYSTEM_WIDE", docClass, 90)).send());
		assertEquals(1, actions().size());
	}

	@Test
	public void testFirmsChecksInOrder() throws Exception {
		JsonNode before = ok(get(FIRM).webSession(web).send()).json();
		String docClass = before.path("defaultClass").textValue();

		// The body: not an object, a member it doesn't take (the next doc #, which Raise... changes), a wrong type
		assertProblem(put(FIRM).webSession(web).json("[]").send(), 400, "bad-request", null);
		assertProblem(put(FIRM).webSession(web).json(firm("Case", "Cases", "PER_CLIENT", docClass, 30)
				.with("nextDocumentNumber", 500)).send(), 400, "bad-request", null);
		assertProblem(put(FIRM).webSession(web).json(firm("Case", "Cases", "PER_CLIENT", docClass, 30)
				.with("recentDays", "thirty")).send(), 400, "bad-request", null);

		// A number missing
		assertFields(put(FIRM).webSession(web).json(firm("Case", "Cases", "PER_CLIENT", docClass, 30)
				.with("recentDays", null)).send(), "recentDays:required");

		// Every field refused at once, each by its member's name, in the page's order, in the Classic tab's words
		ApiResponse refused = put(FIRM).webSession(web).json(firm(" ", "x".repeat(51), "BY_MOON", "No Such Class", 0))
				.send();
		assertFields(refused, "matterLabel:required", "matterLabelPlural:too-long", "numbering:invalid",
				"defaultClass:invalid", "recentDays:out-of-range");
		assertEquals("The singular label cannot be empty.", field(refused, "matterLabel"));
		assertEquals("The default Class must be one of the Class options.", field(refused, "defaultClass"));
		// Text left out is refused as blank, beside the rest
		assertFields(put(FIRM).webSession(web).json(new Body().with("recentDays", 30)).send(), "matterLabel:required",
				"matterLabelPlural:required", "numbering:required", "defaultClass:required");

		assertEquals(before, ok(get(FIRM).webSession(web).send()).json());
		assertEquals(List.of(), records());
	}

	@Test
	public void testRaiseTheNextDocumentNumber() throws Exception {
		long next = DocNumberCounter.get().peekNext();

		JsonNode raised = ok(post(RAISE).webSession(web).json(new Body().with("to", next + 100)).send()).json();

		assertEquals(next + 100, raised.path("nextDocumentNumber").asLong());
		assertEquals(next + 100, DocNumberCounter.get().peekNext());
		assertEquals(next + 100, ok(get(FIRM).webSession(web).send()).json().path("nextDocumentNumber").asLong());
		assertEquals(List.of("settings.next-document-number-raised"), actions());

		// The body, then the number, by the body's member, to
		assertProblem(post(RAISE).webSession(web).json("[]").send(), 400, "bad-request", null);
		assertProblem(post(RAISE).webSession(web).json(new Body().with("to", "many")).send(), 400, "bad-request",
				null);
		assertFields(post(RAISE).webSession(web).json(new Body()).send(), "to:required");
		ApiResponse same = post(RAISE).webSession(web).json(new Body().with("to", next + 100)).send();
		assertFields(same, "to:out-of-range");
		assertEquals("The next doc # can only be raised. The next document gets #%d.".formatted(next + 100),
				field(same, "to"));
		assertFields(post(RAISE).webSession(web).json(new Body().with("to", 1_000_000_000_000L)).send(),
				"to:out-of-range");
		assertEquals(next + 100, DocNumberCounter.get().peekNext());
		assertEquals(1, actions().size());
	}

	// Passwords and Sessions

	@Test
	public void testPasswordsAndSessions() throws Exception {
		config().setProperty("default.password.checklogin", "true");
		JsonNode access = ok(get(ACCESS).webSession(web).send()).json();
		assertEquals(30, access.path("idleMinutes").asInt());
		assertTrue(access.path("checkAtSignIn").booleanValue());

		JsonNode saved = ok(put(ACCESS).webSession(web).json(access(12, 45).with("symbol", false)
				.with("apiOrigins", List.of("https://intranet.firm.example", " "))).send()).json();

		assertEquals(12, saved.path("minLength").asInt());
		assertFalse(saved.path("symbol").booleanValue());
		assertEquals(45, saved.path("idleMinutes").asInt());
		assertEquals(List.of("https://intranet.firm.example"), texts(saved.path("apiOrigins")));
		// Only shown: a save never writes it
		assertTrue(saved.path("checkAtSignIn").booleanValue());
		assertEquals("true", config().getProperty("default.password.checklogin"));
		assertEquals("12", config().getProperty("default.password.size"));
		assertEquals("0", config().getProperty("default.password.special"));
		assertEquals(saved, ok(get(ACCESS).webSession(web).send()).json());
		assertEquals(List.of("settings.changed"), actions());

		// The body: checkAtSignIn isn't taken, nor a null origin
		assertProblem(put(ACCESS).webSession(web).json(access(12, 45).with("checkAtSignIn", false)).send(), 400,
				"bad-request", null);
		assertProblem(put(ACCESS).webSession(web).json(access(12, 45).with("apiOrigins", list("https://a.example",
				null))).send(), 400, "bad-request", null);
		// Each member missing
		assertFields(put(ACCESS).webSession(web).json(new Body()).send(), "minLength:required", "upper:required",
				"lower:required", "digit:required", "symbol:required", "expireDays:required",
				"refuseUsedBefore:required", "offerForgot:required", "idleMinutes:required",
				"deviceIdleDays:required", "deviceMaxDays:required", "recheckMinutes:required",
				"apiOrigins:required");
		// Review Focus 1: an idle sign-out of 0, with every other field refused at once
		assertFields(put(ACCESS).webSession(web).json(access(7, 0).with("expireDays", 4000)
				.with("deviceIdleDays", 60).with("deviceMaxDays", 30).with("recheckMinutes", 0)
				.with("apiOrigins", List.of("ftp://files.example"))).send(), "minLength:out-of-range",
				"expireDays:out-of-range", "idleMinutes:out-of-range", "deviceMaxDays:out-of-range",
				"recheckMinutes:out-of-range", "apiOrigins:invalid");
		assertEquals(saved, ok(get(ACCESS).webSession(web).send()).json());
		assertEquals(1, actions().size());
	}

	// Documents

	@Test
	public void testDocuments() throws Exception {
		JsonNode documents = ok(get(DOCUMENTS).webSession(web).send()).json();
		assertTrue(documents.path("largestFileMb").asInt() >= 1);

		JsonNode saved = ok(put(DOCUMENTS).webSession(web).json(documents(25).with("refusedTypes",
				List.of(".EXE", "bat", "exe"))).send()).json();

		assertEquals(25, saved.path("largestFileMb").asInt());
		assertEquals(List.of("exe", "bat"), texts(saved.path("refusedTypes")));
		assertEquals(3_000_000_000L, saved.path("zipMaxBytes").asLong());
		assertEquals("25", config().getProperty("default.upload.maxsize"));
		assertEquals("exe,bat", config().getProperty("default.upload.disallow"));
		assertEquals(saved, ok(get(DOCUMENTS).webSession(web).send()).json());
		assertEquals(List.of("settings.changed"), actions());

		// The body, then the members missing, then every field refused at once
		assertProblem(put(DOCUMENTS).webSession(web).json(documents(25).with("refusedTypes", list("exe", null)))
				.send(), 400, "bad-request", null);
		assertProblem(put(DOCUMENTS).webSession(web).json(documents(25).with("colour", "red")).send(), 400,
				"bad-request", null);
		assertFields(put(DOCUMENTS).webSession(web).json(new Body()).send(), "largestFileMb:required",
				"refusedTypes:required", "previewLargestMb:required", "copyMaxDocuments:required",
				"zipMaxDocuments:required", "zipMaxBytes:required", "removedDays:required");
		ApiResponse refused = put(DOCUMENTS).webSession(web).json(new Body().with("largestFileMb", 0)
				.with("refusedTypes", List.of("e x e")).with("previewLargestMb", -1).with("copyMaxDocuments", 0)
				.with("zipMaxDocuments", 0).with("zipMaxBytes", 0).with("removedDays", 366)).send();
		assertFields(refused, "largestFileMb:out-of-range", "refusedTypes:invalid", "previewLargestMb:out-of-range",
				"copyMaxDocuments:out-of-range", "zipMaxDocuments:out-of-range", "zipMaxBytes:out-of-range",
				"removedDays:out-of-range");
		assertEquals("The largest file must be at least 1 MB.", field(refused, "largestFileMb"));
		assertEquals(saved, ok(get(DOCUMENTS).webSession(web).send()).json());
		assertEquals(1, actions().size());
	}

	/**
	 * Review Focus 4: context.properties can't be written once hd_setting has committed. Nothing is changed, and the
	 * page is told so with a code of its own, not as a refusal of what was typed
	 */
	@Test
	public void testASaveThatCantWriteTheFileIsNotSaved() throws Exception {
		JsonNode before = ok(get(DOCUMENTS).webSession(web).send()).json();
		File file = configFile();
		Path aside = file.toPath().resolveSibling(file.getName() + ".aside");
		Files.move(file.toPath(), aside, StandardCopyOption.REPLACE_EXISTING);
		// A folder where the file was, which neither a copy nor a move can replace, even for root
		Files.createDirectory(file.toPath());
		Files.writeString(file.toPath().resolve("keep"), "x");
		ApiResponse failed;
		try {
			failed = put(DOCUMENTS).webSession(web).json(documents(33)).send();
		} finally {
			Files.delete(file.toPath().resolve("keep"));
			Files.delete(file.toPath());
			Files.move(aside, file.toPath());
		}

		assertProblem(failed, 500, "settings-not-saved", null);
		String detail = failed.json().path("detail").textValue();
		assertTrue(detail, detail.contains("Nothing was changed"));
		assertEquals(before, ok(get(DOCUMENTS).webSession(web).send()).json());
		assertEquals(List.of(), records());
	}

	// Email

	@Test
	public void testEmail() throws Exception {
		JsonNode email = ok(get(EMAIL).webSession(web).send()).json();
		assertEquals("smtp", email.path("kind").textValue());
		assertEquals("localhost", email.path("host").textValue());
		assertFalse(email.path("hasPassword").booleanValue());
		assertFalse(email.path("setUp").booleanValue());

		ApiResponse response = put(EMAIL).webSession(web).json(smtp().with("password", PASSWORD)).send();

		JsonNode saved = ok(response).json();
		assertEquals("smtp.firm.example", saved.path("host").textValue());
		assertEquals(587, saved.path("port").asInt());
		assertEquals("starttls", saved.path("security").textValue());
		assertTrue(saved.path("hasPassword").booleanValue());
		assertTrue(saved.path("setUp").booleanValue());
		assertFalse(response.text(), response.text().contains(PASSWORD));
		assertEquals(PASSWORD, config().getProperty("default.smtp.password"));
		assertEquals(saved, ok(get(EMAIL).webSession(web).send()).json());
		assertEquals(List.of("settings.changed"), actions());
		assertTrue(PeopleFixtures.detail("settings.changed").contains("\"password\":{\"secret\":true}"));

		// No password, null or empty keeps the stored one
		for (Body body : List.of(smtp().with("username", "office"), smtp().with("username", "office2")
				.with("password", null), smtp().with("username", "office3").with("password", "")))
			assertTrue(ok(put(EMAIL).webSession(web).json(body).send()).json().path("hasPassword").booleanValue());
		assertEquals(PASSWORD, config().getProperty("default.smtp.password"));

		// Microsoft 365 needs a client ID, a tenant and a client secret, each named at once
		assertFields(put(EMAIL).webSession(web).json(smtp().with("kind", "microsoft365")).send(),
				"clientId:required", "clientSecret:required", "clientTenant:required");
		JsonNode microsoft = ok(put(EMAIL).webSession(web).json(smtp().with("kind", "microsoft365")
				.with("clientId", "client-1").with("clientTenant", "tenant-1").with("clientSecret", CLIENT_SECRET))
				.send()).json();
		assertEquals("microsoft365", microsoft.path("kind").textValue());
		assertTrue(microsoft.path("hasClientSecret").booleanValue());
		assertEquals("smtpmicrosoft365", config().getProperty("default.smtp.protocol"));
	}

	@Test
	public void testSentEmailFolder() throws Exception {
		HealdanFixtures fixtures = new HealdanFixtures();
		Folder store = fixtures.store("Firm");
		Matter matter = fixtures.matter(fixtures.client(1001, "Ashcombe Reeve"), 1, "Firm Administration", store,
				"Administration");
		Folder administration = FolderDAO.get().findByName(FolderDAO.get().findById(matter.getFolderId()),
				"Administration", Tenant.DEFAULT_ID, true).get(0);
		Folder sent = fixtures.folder(administration, "Sent Email");

		JsonNode none = ok(get(EMAIL).webSession(web).send()).json();
		assertTrue(none.toString(), none.path("sentFolderId").isNull());
		assertTrue(none.toString(), none.path("sentFolder").isNull());
		assertEquals("day", none.path("sentFoldering").textValue());

		JsonNode saved = ok(put(EMAIL).webSession(web)
				.json(smtp().with("sentFolderId", sent.getId()).with("sentFoldering", "month")).send()).json();
		assertEquals(sent.getId(), saved.path("sentFolderId").asLong());
		assertEquals("month", saved.path("sentFoldering").textValue());
		JsonNode folder = saved.path("sentFolder");
		assertEquals("ready", folder.path("state").textValue());
		assertEquals("Sent Email", folder.path("name").textValue());
		assertEquals("Administration \u203A Sent Email", folder.path("path").textValue());
		assertEquals("1001.1", folder.path("matter").path("number").textValue());
		assertEquals("Ashcombe Reeve", folder.path("matter").path("client").textValue());
		assertEquals(matter.getFolderId(), folder.path("matter").path("folderId").asLong());
		assertTrue(folder.toString(), folder.path("readers").isArray());
		assertEquals(Long.toString(sent.getId()), config().getProperty("default.smtp.save.folderId"));
		assertEquals("2", config().getProperty("default.smtp.save.foldering"));
		assertTrue(PeopleFixtures.detail("settings.changed").contains("\"sentFoldering\":{\"before\":\"day\","
				+ "\"after\":\"month\"}"));

		// Other subfolders aren't offered, a field's refusal, said before the folder is judged
		assertFields(put(EMAIL).webSession(web).json(smtp().with("sentFolderId", matter.getFolderId())
				.with("sentFoldering", "week")).send(), "sentFoldering:invalid");
		// The matter's own folder can't hold one, nor can a folder that doesn't exist: the rule's sentence
		assertProblem(put(EMAIL).webSession(web).json(smtp().with("sentFolderId", matter.getFolderId())).send(), 409,
				"refused", "Documents can't be saved at the top level of a matter. Choose one of its folders.");
		assertProblem(put(EMAIL).webSession(web).json(smtp().with("sentFolderId", 987_654_321L)).send(), 409,
				"refused", "That folder no longer exists, or is in the Trash. Choose another.");
		assertEquals(Long.toString(sent.getId()), config().getProperty("default.smtp.save.folderId"));

		// Left out or null, it's needed, so a client that doesn't know of it can't turn copies off
		Body left = smtp();
		left.remove("sentFolderId");
		for (Body body : List.of(left, smtp().with("sentFolderId", null)))
			assertFields(put(EMAIL).webSession(web).json(body).send(), "sentFolderId:required");
		assertEquals(Long.toString(sent.getId()), config().getProperty("default.smtp.save.folderId"));

		// 0: none kept, the subfolders as stored
		JsonNode stopped = ok(put(EMAIL).webSession(web).json(smtp().with("sentFolderId", 0)).send()).json();
		assertTrue(stopped.toString(), stopped.path("sentFolderId").isNull());
		assertTrue(stopped.toString(), stopped.path("sentFolder").isNull());
		assertEquals("month", stopped.path("sentFoldering").textValue());
		assertEquals("", config().getProperty("default.smtp.save.folderId"));
	}

	@Test
	public void testEmailsChecksInOrder() throws Exception {
		JsonNode before = ok(get(EMAIL).webSession(web).send()).json();

		// The body: a member it doesn't take (only shown, as hasPassword), a wrong type
		assertProblem(put(EMAIL).webSession(web).json(smtp().with("hasPassword", true)).send(), 400, "bad-request",
				null);
		assertProblem(put(EMAIL).webSession(web).json(smtp().with("port", "smtp")).send(), 400, "bad-request", null);
		// The port missing, and the folder for copies of sent email, both at once
		assertFields(put(EMAIL).webSession(web).json(smtp().with("port", null)).send(), "port:required");
		assertFields(put(EMAIL).webSession(web).json(smtp().with("port", null).with("sentFolderId", null)).send(),
				"port:required", "sentFolderId:required");
		// Every field refused at once, the password among them, never quoted
		ApiResponse refused = put(EMAIL).webSession(web).json(new Body().with("kind", "pop3").with("host", " ")
				.with("port", 0).with("security", "tls1.3").with("username", "a\nb")
				.with("password", "x\u0001" + PASSWORD).with("sender", "not an address").with("sentFolderId", 0))
				.send();
		assertFields(refused, "kind:invalid", "host:required", "port:out-of-range", "security:invalid",
				"username:invalid", "password:invalid", "sender:invalid");
		assertFalse(refused.text(), refused.text().contains(PASSWORD));

		assertEquals(before, ok(get(EMAIL).webSession(web).send()).json());
		assertEquals(List.of(), records());
	}

	/**
	 * Every text member of every page's Save, left out or sent as null, is taken as blank: refused as required where
	 * the page needs it, beside the other fields, and never a fault. A list sent as null is required too
	 */
	@Test
	public void testTextLeftOutOrNullIsRefusedNotAFault() throws Exception {
		List<String> logged;
		try (LogCapture log = LogCapture.root()) {
			// Firm: each label, the numbering and the default Class
			List<String> firmText = List.of("matterLabel", "matterLabelPlural", "numbering", "defaultClass");
			Body firmNulls = new Body().with("recentDays", 30);
			for (String member : firmText)
				firmNulls.with(member, null);
			for (Body body : List.of(new Body().with("recentDays", 30), firmNulls))
				assertFields(put(FIRM).webSession(web).json(body).send(), "matterLabel:required",
						"matterLabelPlural:required", "numbering:required", "defaultClass:required");

			// Passwords and Sessions and Documents: their lists, which hold their only text
			assertFields(put(ACCESS).webSession(web).json(access(12, 45).with("apiOrigins", null)).send(),
					"apiOrigins:required");
			assertFields(put(DOCUMENTS).webSession(web).json(documents(25).with("refusedTypes", null)).send(),
					"refusedTypes:required");

			// Email: every text member, the secrets among them, left out, then each sent as null
			List<String> emailText = List.of("kind", "host", "security", "username", "password", "sender", "clientId",
					"clientSecret", "clientTenant");
			Body emailNulls = new Body().with("port", 25).with("sentFolderId", 0);
			for (String member : emailText)
				emailNulls.with(member, null);
			for (Body body : List.of(new Body().with("port", 25).with("sentFolderId", 0), emailNulls))
				assertFields(put(EMAIL).webSession(web).json(body).send(), "kind:required", "host:required",
						"security:required", "sender:required");
			// Each alone, in an otherwise good page: security and kind were the ones that reached a fault
			for (String member : emailText) {
				Body left = smtp();
				left.remove(member);
				Body nulled = smtp().with(member, null);
				for (Body body : List.of(left, nulled)) {
					ApiResponse response = put(EMAIL).webSession(web).json(body).send();
					switch (member) {
					case "kind", "host", "security", "sender" -> assertFields(response, member + ":required");
					default -> ok(response);
					}
				}
			}
			// The review's example
			assertFields(put(EMAIL).webSession(web).json(new Body().with("kind", "smtp").with("host", "h")
					.with("port", 25).with("sender", "a@b.example").with("sentFolderId", 0)).send(), "security:required");

			logged = log.lines();
		}

		// No fault: nothing the Errors screen would show
		for (String line : logged)
			assertFalse(line, line.startsWith("ERROR "));
		assertEquals(List.of(), records().stream().filter(row -> !row.contains("settings.changed")).toList());
	}

	@Test
	public void testSendTestEmail() throws Exception {
		// Not set up: its own code, before anything else
		ApiResponse notSetUp = post(TEST_EMAIL).webSession(web).send();
		assertProblem(notSetUp, 409, "email-not-set-up", EmailNotSetUp.MESSAGE);
		assertEquals(List.of(), emails);

		ok(put(EMAIL).webSession(web).json(smtp()).send());
		// The address as stored now, not as the session read it at sign-in
		jdbc().update("update ld_user set ld_email = ? where ld_id = ?", "boss@firm.example", boss.getId());
		UserDAO.get().evict(boss.getId());

		JsonNode sent = ok(post(TEST_EMAIL).webSession(web).send()).json();

		assertEquals("boss@firm.example", sent.path("to").textValue());
		assertTrue(sent.path("sent").booleanValue());
		assertTrue(sent.path("answer").isNull());
		assertEquals(1, emails.size());
		assertEquals("boss@firm.example", emails.get(0).getRecipients().iterator().next().getAddress());

		// The mail server's refusal, as it answered
		SignInTestHooks.refuseEmails("550 5.7.1 Relaying denied");
		JsonNode refused = ok(post(TEST_EMAIL).webSession(web).send()).json();
		assertFalse(refused.path("sent").booleanValue());
		assertEquals("550 5.7.1 Relaying denied", refused.path("answer").textValue());

		// No address to send to: refused, with its sentence
		jdbc().update("update ld_user set ld_email = ? where ld_id = ?", "", boss.getId());
		UserDAO.get().evict(boss.getId());
		assertProblem(post(TEST_EMAIL).webSession(web).send(), 409, "refused",
				"Your account has no email address, so the test email has nowhere to go. Give your account one first.");
		// Not recorded
		assertEquals(1, actions().size());
	}

	// Indexing

	@Test
	public void testIndexing() throws Exception {
		config().setProperty("default.parser.timeout", "120");
		JsonNode indexing = ok(get(INDEXING).webSession(web).send()).json();
		assertEquals(120, indexing.path("timeoutSeconds").asInt());
		assertFalse(indexing.path("threadsNeedRestart").booleanValue());

		JsonNode saved = ok(put(INDEXING).webSession(web).json(indexing().with("includes", " *.pdf,,*.DOCX , *.pdf"))
				.send()).json();

		assertEquals("*.pdf, *.DOCX", saved.path("includes").textValue());
		assertEquals("*.zip", saved.path("excludes").textValue());
		assertEquals("skip", saved.path("unreadable").textValue());
		assertEquals(300, saved.path("timeoutSeconds").asInt());
		assertEquals(0, saved.path("maxTextCharacters").asInt());
		assertEquals(4, saved.path("threads").asInt());
		assertEquals("-1", config().getProperty("index.maxtext"));
		assertEquals("4", config().getProperty("threadpool.IndexerTask.max"));
		assertEquals("300", config().getProperty("default.parser.timeout"));
		assertEquals(saved, ok(get(INDEXING).webSession(web).send()).json());
		assertEquals(List.of("settings.changed"), actions());

		// No patterns at all is every file
		saved = ok(put(INDEXING).webSession(web).json(indexing().with("includes", "").with("maxTextCharacters", 5000))
				.send()).json();
		assertEquals("", saved.path("includes").textValue());
		assertEquals("5000", config().getProperty("index.maxtext"));
	}

	@Test
	public void testIndexingsChecksInOrder() throws Exception {
		JsonNode before = ok(get(INDEXING).webSession(web).send()).json();

		// The body: a member the page only shows, an unknown one, a wrong type
		assertProblem(put(INDEXING).webSession(web).json(indexing().with("threadsNeedRestart", false)).send(), 400,
				"bad-request", null);
		assertProblem(put(INDEXING).webSession(web).json(indexing().with("colour", "red")).send(), 400, "bad-request",
				null);
		assertProblem(put(INDEXING).webSession(web).json(indexing().with("threads", "many")).send(), 400,
				"bad-request", null);
		// Every member missing, the patterns too, as left out isn't none
		assertFields(put(INDEXING).webSession(web).json(new Body()).send(), "includes:required", "excludes:required",
				"unreadable:required", "timeoutSeconds:required", "maxTextCharacters:required", "threads:required");
		// Every field refused at once
		ApiResponse refused = put(INDEXING).webSession(web).json(new Body().with("includes", "*.pdf\u0007")
				.with("excludes", "${DB_PASSWORD}").with("unreadable", "ignore").with("timeoutSeconds", 9)
				.with("maxTextCharacters", -1).with("threads", 9)).send();
		assertFields(refused, "includes:invalid", "excludes:invalid", "unreadable:invalid",
				"timeoutSeconds:out-of-range", "maxTextCharacters:out-of-range", "threads:out-of-range");
		assertEquals("The files read at once must be between 1 and 8.", field(refused, "threads"));

		assertEquals(before, ok(get(INDEXING).webSession(web).send()).json());
		assertEquals(List.of(), actions());
	}

	/** A changed key the server's override file sets refuses the save, as LogicalDOC would go on reading it */
	@Test
	public void testIndexingRefusesAKeyTheOverrideSets() throws Exception {
		config().setProperty("threadpool.IndexerTask.max", "2");
		config().write();
		java.lang.reflect.Field field = ContextProperties.class.getDeclaredField("overrideProperties");
		field.setAccessible(true);
		java.util.Properties overrides = (java.util.Properties) field.get(config());
		overrides.setProperty("threadpool.IndexerTask.max", "3");
		ApiResponse refused;
		try {
			refused = put(INDEXING).webSession(web).json(indexing().with("threads", 6)).send();
		} finally {
			overrides.remove("threadpool.IndexerTask.max");
		}

		assertProblem(refused, 409, "refused", null);
		String detail = refused.json().path("detail").textValue();
		assertTrue(detail, detail.contains("threadpool.IndexerTask.max"));
		assertEquals("2", config().getProperty("threadpool.IndexerTask.max"));
		assertEquals(List.of(), actions());
	}

	// Who gets in

	@Test
	public void testNonAdministrator403() throws Exception {
		MockHttpSession clerk = signInWeb(fx.user("clerk"));
		String token = signInAdmin();
		Map<String, String> before = new HashMap<>();
		for (String route : List.of(FIRM, ACCESS, DOCUMENTS, EMAIL, INDEXING))
			before.put(route, ok(get(route).webSession(web).send()).text());
		long next = DocNumberCounter.get().peekNext();

		for (ApiCall call : everyRoute(next))
			assertProblem(call.webSession(clerk).send(), 403, "admins-only", null);
		for (ApiCall call : everyRoute(next))
			assertProblem(call.token(token).send(), 403, "web-session-only", null);

		assertEquals(List.of(), records());
		assertEquals(List.of(), emails);
		assertEquals(next, DocNumberCounter.get().peekNext());
		for (Map.Entry<String, String> page : before.entrySet())
			assertEquals(page.getValue(), ok(get(page.getKey()).webSession(web).send()).text());
	}

	// Review Focus 3: the mail server's password and the client secret are in no answer, problem, record or log line

	@Test
	public void testNoAnswerRecordOrLogHoldsASecret() throws Exception {
		List<String> secrets = List.of(PASSWORD, CLIENT_SECRET, "Refused-Pw-3a9d");
		List<ApiResponse> answers = new ArrayList<>();
		List<String> logged;
		try (LogCapture log = LogCapture.root()) {
			answers.add(put(EMAIL).webSession(web).json(smtp().with("password", PASSWORD)).send());
			answers.add(put(EMAIL).webSession(web).json(smtp().with("kind", "microsoft365").with("clientId", "c-1")
					.with("clientTenant", "t-1").with("clientSecret", CLIENT_SECRET)).send());
			// Refused, at each step of the order, with a secret sent
			answers.add(put(EMAIL).webSession(web).json(smtp().with("password", secrets.get(2)).with("colour", "red"))
					.send());
			answers.add(put(EMAIL).webSession(web).json(smtp().with("password", secrets.get(2)).with("port", null))
					.send());
			answers.add(put(EMAIL).webSession(web).json(smtp().with("password", secrets.get(2)).with("host", ""))
					.send());
			answers.add(put(EMAIL).webSession(web).json(smtp().with("clientSecret", "\u0002" + secrets.get(2)))
					.send());
			// A test the mail server refuses, quoting the stored password
			SignInTestHooks.refuseEmails("535 Authentication failed for " + PASSWORD);
			answers.add(post(TEST_EMAIL).webSession(web).send());
			// And every route
			for (ApiCall call : everyRoute(DocNumberCounter.get().peekNext()))
				answers.add(call.webSession(web).send());
			logged = log.lines();
		}

		assertEquals(PASSWORD, config().getProperty("default.smtp.password"));
		assertEquals(CLIENT_SECRET, config().getProperty("default.smtp.clientSecret"));
		assertTrue(answers.get(answers.size() - 1).text(),
				answers.stream().anyMatch(a -> a.text().contains("[hidden]")));
		List<String> records = records();
		assertFalse(records.isEmpty());
		for (String secret : secrets) {
			for (ApiResponse answer : answers)
				assertNoSecret(answer.text(), secret);
			for (String line : logged)
				assertNoSecret(line, secret);
			for (String row : records)
				assertNoSecret(row, secret);
		}
		// Nor the body's own text, which a log line could hold
		String body = new EmailBody("smtp", "h", 25, "none", "u", PASSWORD, "s@x.example", "c", CLIENT_SECRET, "t",
				null, null)
				.toString();
		assertNoSecret(body, PASSWORD);
		assertNoSecret(body, CLIENT_SECRET);
	}

	// Helpers

	/** Every Settings route, each with a body it takes */
	private List<ApiCall> everyRoute(long next) {
		return List.of(get(FIRM), put(FIRM).json(firm("Case", "Cases", "PER_CLIENT", "", 30)),
				post(RAISE).json(new Body().with("to", next + 10)), get(ACCESS), put(ACCESS).json(access(10, 20)),
				get(DOCUMENTS), put(DOCUMENTS).json(documents(5)), get(EMAIL), put(EMAIL).json(smtp()),
				post(TEST_EMAIL), get(INDEXING), put(INDEXING).json(indexing()));
	}

	private static Body firm(String label, String plural, String numbering, String docClass, Object recentDays) {
		return new Body().with("matterLabel", label).with("matterLabelPlural", plural).with("numbering", numbering)
				.with("defaultClass", docClass).with("recentDays", recentDays);
	}

	private static Body access(int minLength, int idleMinutes) {
		return new Body().with("minLength", minLength).with("upper", true).with("lower", true).with("digit", true)
				.with("symbol", true).with("expireDays", 90).with("refuseUsedBefore", true).with("offerForgot", true)
				.with("idleMinutes", idleMinutes).with("deviceIdleDays", 30).with("deviceMaxDays", 365)
				.with("recheckMinutes", 15).with("apiOrigins", List.of());
	}

	private static Body documents(int largestFileMb) {
		return new Body().with("largestFileMb", largestFileMb).with("refusedTypes", List.of("exe"))
				.with("previewLargestMb", 0).with("copyMaxDocuments", 60).with("zipMaxDocuments", 500)
				.with("zipMaxBytes", 3_000_000_000L).with("removedDays", 30);
	}

	/** Settings &gt; Indexing as a page sends it */
	private static Body indexing() {
		return new Body().with("includes", "*.pdf, *.docx").with("excludes", "*.zip").with("unreadable", "skip")
				.with("timeoutSeconds", 300).with("maxTextCharacters", 0).with("threads", 4);
	}

	/** An SMTP server that's set up, without a password, keeping no copy of sent email */
	private static Body smtp() {
		return new Body().with("kind", "smtp").with("host", "smtp.firm.example").with("port", 587)
				.with("security", "starttls").with("username", "healdan").with("sender", "office@firm.example")
				.with("clientId", "").with("clientTenant", "").with("sentFolderId", 0);
	}

	/** A list that may hold a null, which List.of refuses */
	private static List<String> list(String... values) {
		return java.util.Arrays.asList(values);
	}

	/** @return the Settings area's records' actions, oldest first */
	private List<String> actions() {
		return jdbc().queryForList("select hd_action from hd_admin_event where hd_area = 'SETTINGS' order by hd_id",
				String.class);
	}

	/** @return the detail a 422 gives the field */
	private static String field(ApiResponse response, String name) {
		for (JsonNode field : response.json().path("fields"))
			if (name.equals(field.path("field").textValue()))
				return field.path("detail").textValue();
		throw new AssertionError("No field " + name + " in " + response);
	}

	private static ContextProperties config() {
		return Context.get().getConfig();
	}

	private static File configFile() throws Exception {
		URL url = ContextProperties.class.getClassLoader().getResource(System.getProperty(ContextProperties.LD_CONFIG));
		return new File(url.toURI());
	}

	private static ApiResponse ok(ApiResponse response) {
		assertEquals(response.toString(), 200, response.status());
		return response;
	}

	private static List<String> texts(JsonNode array) {
		List<String> texts = new ArrayList<>();
		for (JsonNode item : array)
			texts.add(item.textValue());
		return texts;
	}

	/** Asserts the text holds the secret neither as it is nor as JSON writes it */
	private static void assertNoSecret(String text, String secret) throws Exception {
		String json = ApiJson.mapper().writeValueAsString(secret);
		assertFalse(text, text.contains(secret) || text.contains(json.substring(1, json.length() - 1)));
	}
}
