// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.messages;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.sql.DataSource;

import org.apache.commons.lang3.StringUtils;
import org.junit.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import com.logicaldoc.core.PersistenceException;
import com.logicaldoc.core.communication.EMail;
import com.logicaldoc.core.communication.MessageTemplate;
import com.logicaldoc.core.communication.MessageTemplateDAO;
import com.logicaldoc.core.security.Tenant;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.healdan.AbstractHealdanTestCase;
import com.logicaldoc.healdan.admin.FieldRefusal;
import com.logicaldoc.healdan.admin.messages.EmailMessage.Preview;
import com.logicaldoc.healdan.admin.settings.EmailNotSetUp;
import com.logicaldoc.healdan.admin.settings.TestEmailResult;
import com.logicaldoc.healdan.signin.SignInTestHooks;
import com.logicaldoc.healdan.support.HealdanFixtures;
import com.logicaldoc.util.config.ContextProperties;
import com.logicaldoc.util.plugin.PluginException;
import com.logicaldoc.util.spring.Context;

/**
 * Settings &gt; Email &gt; Messages' service ({@link EmailMessages}, issue #373): what a fresh database holds, a
 * save, a restore, a preview and a test, and what each refuses.
 */
public class EmailMessagesTest extends AbstractHealdanTestCase {

	private static final List<String> LD_KEYS = List.of("default.smtp.host", "default.smtp.sender");

	private final Map<String, String> savedConfig = new HashMap<>();

	private final List<EMail> emails = new ArrayList<>();

	private User admin;

	@Override
	public void setUp() throws IOException, SQLException, PluginException {
		super.setUp();
		for (String name : LD_KEYS)
			savedConfig.put(name, config().getProperty(name));
		config().setProperty("default.smtp.host", "mail.example.com");
		config().setProperty("default.smtp.sender", "dms@example.com");
		SignInTestHooks.captureEmails(emails);
		try {
			admin = new HealdanFixtures().admin();
		} catch (Exception e) {
			throw new IllegalStateException(e);
		}
	}

	@Override
	public void tearDown() throws IOException {
		SignInTestHooks.reset();
		for (Map.Entry<String, String> saved : savedConfig.entrySet())
			if (saved.getValue() == null)
				config().remove(saved.getKey());
			else
				config().setProperty(saved.getKey(), saved.getValue());
		config().write();
		super.tearDown();
	}

	private static ContextProperties config() {
		return Context.get().getConfig();
	}

	private static EmailMessages service() {
		return EmailMessages.get();
	}

	private static List<String> events() {
		return new JdbcTemplate(Context.get(DataSource.class)).query(
				"select hd_area, hd_action, hd_targetkind, hd_targetid, hd_targetname, hd_detail from hd_admin_event"
						+ " where hd_targetkind = 'email-message' order by hd_id",
				(rs, row) -> String.join("|", rs.getString(1), rs.getString(2), rs.getString(3),
						String.valueOf(rs.getObject(4)), rs.getString(5), rs.getString(6)));
	}

	private static MessageTemplate row(EmailMessageKind kind) throws PersistenceException {
		return MessageTemplateDAO.get().findByName(kind.template(), Tenant.DEFAULT_ID).stream()
				.filter(row -> "en".equals(row.getLanguage())).findFirst().orElse(null);
	}

	private static FieldRefusal.Field refused(FieldRefusal refusal, String field) {
		return refusal.fields().stream().filter(one -> one.name().equals(field)).findFirst().orElse(null);
	}

	@Test
	public void testAFreshDatabaseHoldsEveryMessageAsShipped() throws Exception {
		List<EmailMessage.Summary> list = service().list();
		assertEquals(List.of("temporary-password", "reset-link", "emergency-sign-in", "sign-ins-blocked", "new-device",
				"job-report"), list.stream().map(EmailMessage.Summary::key).toList());
		for (EmailMessageKind kind : EmailMessageKind.values()) {
			// Each has a row, so LogicalDOC's scripts and Healdan's seeds still make the templates the page names
			assertNotNull(kind.template(), row(kind));
			EmailMessage message = service().read(kind);
			assertFalse(kind + " reads as edited", message.edited());
			assertEquals(kind.defaultSubject(), message.subject());
			assertEquals(kind.toString(), List.of(), message.subjectProblems());
			assertEquals(kind.toString(), List.of(), message.bodyProblems());
			assertNotNull(kind.toString(), message.preview());
			assertFalse(kind + ": " + message.preview().html(), message.preview().html().contains("$"));
			assertFalse(kind + ": " + message.preview().subject(), message.preview().subject().contains("$"));
			assertFalse(message.body().contains("\r"));
			assertEquals(kind.toString(), EmailMessageKind.ofKey(kind.key()), kind);
		}
		assertTrue(list.stream().noneMatch(EmailMessage.Summary::edited));
		assertNull(EmailMessageKind.ofKey("newdoc"));
	}

	@Test
	public void testEveryValueWithAPropertyIsOneItsClassHas() throws Exception {
		for (EmailMessageKind kind : EmailMessageKind.values())
			for (EmailMessageKind.Value value : kind.allowed()) {
				int dot = value.path().indexOf('.');
				assertEquals(value.path(), dot >= 0, value.owner() != null);
				assertTrue(value.insert(), value.insert().contains("$" + value.path()));
				assertEquals(value.insert(), List.of(), MessageText.problems(value.insert(), kind.paths()));
				if (dot >= 0)
					assertNotNull(value.owner()
							.getMethod("get" + StringUtils.capitalize(value.path().substring(dot + 1))));
			}
	}

	@Test
	public void testThePreviewPutsSampleValuesInPlace() throws Exception {
		Preview preview = service().read(EmailMessageKind.TEMPORARY_PASSWORD).preview();
		assertTrue(preview.subject(), preview.subject().startsWith("Healdan - "));
		assertTrue(preview.html(), preview.html().contains("<b>amorgan</b>"));
		assertTrue(preview.html(), preview.html().contains("Alex Morgan"));
		assertTrue(preview.html(), preview.html().contains("<a href=\"https://dms.example.com\">"));

		preview = service().preview(EmailMessageKind.RESET_LINK, " Hello $user.firstName ",
				"#if($user.email)Mail: $user.email#end\r\n<i>$I18N.get('clickhere')</i> $url");
		assertEquals("Hello Alex", preview.subject());
		assertTrue(preview.html(), preview.html().startsWith("Mail: alex.morgan@example.com<i>Click here</i>"));
		assertTrue(preview.html(), preview.html().contains("reset?token="));
		assertEquals(List.of(), events());

		// A value that is often missing has no sample, so an #if on it shows the message without it
		preview = service().read(EmailMessageKind.JOB_REPORT).preview();
		assertTrue(preview.html(), preview.html().contains("Optimized the index"));
		assertTrue(preview.subject(), preview.subject().endsWith("Index Optimizer"));
	}

	@Test
	public void testASaveKeepsTheTextAndRecordsIt() throws Exception {
		EmailMessageKind kind = EmailMessageKind.RESET_LINK;
		EmailMessage saved = service().save(kind, "  Choose a new password for $product ",
				"Hello $user.fullName,\r\n<a href=\"$url\">Choose a password</a>", admin);
		assertEquals("Choose a new password for $product", saved.subject());
		assertEquals("Hello $user.fullName,\n<a href=\"$url\">Choose a password</a>", saved.body());
		assertTrue(saved.edited());
		assertEquals("Choose a new password for Healdan", saved.preview().subject());
		assertEquals("Choose a new password for $product", row(kind).getSubject());
		assertEquals(saved.body(), row(kind).getBody());
		assertTrue(service().list().stream().filter(one -> one.key().equals("reset-link")).findFirst().orElseThrow()
				.edited());

		List<String> events = events();
		assertEquals(1, events.size());
		assertTrue(events.get(0), events.get(0).startsWith("SETTINGS|email-message.changed|email-message|null|"
				+ "Reset link|{\"body\":{\"before\":\"$product - "));
		assertTrue(events.get(0), events.get(0).contains("\"subject\":{\"before\":\"$product - $I18N.get("
				+ "'passwordrequest')\",\"after\":\"Choose a new password for $product\"}"));

		// The same text again changes and records nothing; the subject alone records the subject alone
		service().save(kind, "Choose a new password for $product", saved.body(), admin);
		assertEquals(1, events().size());
		service().save(kind, "Another", saved.body(), admin);
		assertEquals(2, events().size());
		assertFalse(events().get(1), events().get(1).contains("\"body\""));

		// What the sender reads at its next email
		MessageTemplate sent = MessageTemplateDAO.get().findByNameAndLanguage(kind.template(), "it", Tenant.DEFAULT_ID);
		assertEquals("Another", sent.getSubject());
	}

	@Test
	public void testRestoreDefaultPutsTheShippedTextBack() throws Exception {
		EmailMessageKind kind = EmailMessageKind.SIGN_INS_BLOCKED;
		long id = row(kind).getId();
		service().save(kind, "Blocked", "Someone is blocked.", admin);
		EmailMessage restored = service().restore(kind, admin);
		assertFalse(restored.edited());
		assertEquals(kind.defaultSubject(), restored.subject());
		assertEquals(kind.defaultBody(), restored.body());
		assertEquals(id, row(kind).getId());
		assertEquals(2, events().size());
		assertTrue(events().get(1), events().get(1).startsWith("SETTINGS|email-message.restored|email-message|null|"
				+ "Sign-ins blocked|{\"body\":{\"before\":\"Someone is blocked.\""));

		// Already as shipped: nothing changes, nothing is recorded
		service().restore(kind, admin);
		assertEquals(2, events().size());
	}

	@Test
	public void testASaveRefusesEveryFieldAtOnceAndChangesNothing() throws Exception {
		EmailMessageKind kind = EmailMessageKind.RESET_LINK;
		FieldRefusal refusal = assertThrows(FieldRefusal.class, () -> service().save(kind, " ", "\n ", admin));
		assertEquals(FieldRefusal.REQUIRED, refused(refusal, "subject").code());
		assertEquals(FieldRefusal.REQUIRED, refused(refusal, "body").code());

		refusal = assertThrows(FieldRefusal.class,
				() -> service().save(kind, "a".repeat(1001), "b".repeat(4001), admin));
		assertEquals(FieldRefusal.TOO_LONG, refused(refusal, "subject").code());
		assertEquals(FieldRefusal.TOO_LONG, refused(refusal, "body").code());
		service().save(kind, "a".repeat(1000), "b".repeat(4000), admin);
		service().restore(kind, admin);

		refusal = assertThrows(FieldRefusal.class, () -> service().save(kind, "One\nTwo",
				"$ClassTool.newInstance('java.io.File') and $password", admin));
		assertEquals(FieldRefusal.INVALID, refused(refusal, "subject").code());
		assertEquals("A subject is one line.", refused(refusal, "subject").message());
		assertEquals(FieldRefusal.INVALID, refused(refusal, "body").code());
		assertTrue(refused(refusal, "body").message(), refused(refusal, "body").message().contains("$ClassTool"));
		assertTrue(refused(refusal, "body").message(), refused(refusal, "body").message().contains("$password"));

		// A value of another message is none of this one's
		refusal = assertThrows(FieldRefusal.class, () -> service().save(kind, "Fine", "$device.browser", admin));
		assertNull(refused(refusal, "subject"));
		assertNotNull(refused(refusal, "body"));
		assertThrows(FieldRefusal.class, () -> service().preview(kind, "Fine", "$device.browser"));
		assertThrows(FieldRefusal.class, () -> service().test(kind, "Fine", "$device.browser", admin));

		assertFalse(service().read(kind).edited());
		assertEquals(2, events().size());
		assertEquals(List.of(), emails);
	}

	@Test
	public void testTextWrittenElsewhereThatWouldntBeKeptIsShownWithWhyAndNoPreview() throws Exception {
		EmailMessageKind kind = EmailMessageKind.NEW_DEVICE;
		MessageTemplate row = row(kind);
		row.setSubject("New device");
		row.setBody("$UserTool.getAvatarImg($user.id, 16)\r\n$SystemTool.getenv()");
		MessageTemplateDAO.get().store(row);

		EmailMessage message = service().read(kind);
		assertEquals("$UserTool.getAvatarImg($user.id, 16)\n$SystemTool.getenv()", message.body());
		assertTrue(message.edited());
		assertNull(message.preview());
		assertEquals(List.of(), message.subjectProblems());
		assertEquals(message.bodyProblems().toString(), 2, message.bodyProblems().size());
		assertTrue(message.bodyProblems().toString(), message.bodyProblems().get(0).contains("$UserTool"));

		// It can't be saved as it is, and Restore Default mends it
		assertThrows(FieldRefusal.class, () -> service().save(kind, message.subject(), message.body(), admin));
		assertNotNull(service().restore(kind, admin).preview());
	}

	private static MessageTemplate inLanguage(EmailMessageKind kind, String language) throws PersistenceException {
		return MessageTemplateDAO.get().findByNameAndLanguage(kind.template(), language, Tenant.DEFAULT_ID);
	}

	/** Each language's text is the one a sender finds for its people: Java calls LogicalDOC's `iw` `he` */
	@Test
	public void testASenderFindsTheTextOfEachLanguage() throws Exception {
		EmailMessageKind kind = EmailMessageKind.RESET_LINK;
		String offered = config().getProperty("default.lang.iw.gui");
		config().setProperty("default.lang.iw.gui", "enabled");
		try {
			for (EmailMessage.Language language : service().read(kind).languages()) {
				service().save(kind, language.code(), "Text in " + language.code(), "<b>$url</b>", admin);
				User person = new User();
				person.setLanguage(language.code());
				assertEquals("Text in " + language.code(), inLanguage(kind, person.getLocale().toString()).getSubject());
				assertEquals("Text in " + language.code(), inLanguage(kind, person.getLanguage()).getSubject());
			}
			assertTrue(storedLanguages(service().read(kind)).contains("iw"));
		} finally {
			if (offered == null)
				config().remove("default.lang.iw.gui");
			else
				config().setProperty("default.lang.iw.gui", offered);
		}
	}

	private static List<String> storedLanguages(EmailMessage message) {
		return message.languages().stream().filter(EmailMessage.Language::stored).map(EmailMessage.Language::code)
				.toList();
	}

	/** Issue #404: text in another language, the old screens' included, is read, changed and removed here */
	@Test
	public void testTextInAnotherLanguageIsReadChangedAndRemoved() throws Exception {
		EmailMessageKind kind = EmailMessageKind.RESET_LINK;
		assertEquals(List.of("en"), storedLanguages(service().read(kind)));
		assertEquals("en", service().read(kind).languages().get(0).code());
		MessageTemplate old = new MessageTemplate();
		old.setTenantId(Tenant.DEFAULT_ID);
		old.setName(kind.template());
		old.setLanguage("it");
		old.setType(MessageTemplate.Type.SYSTEM);
		old.setSubject("Vecchio");
		old.setBody("$SystemTool.getenv()");
		MessageTemplateDAO.get().store(old);

		// The English text reads as before, and the list marks the message
		EmailMessage english = service().read(kind);
		assertEquals(List.of("en", "it"), storedLanguages(english));
		assertFalse(english.edited());
		assertTrue(service().list().stream().filter(one -> one.key().equals("reset-link")).findFirst().orElseThrow()
				.edited());
		// The old text is shown with what's wrong with it
		EmailMessage italian = service().read(kind, "it");
		assertTrue(italian.stored());
		assertEquals("Vecchio", italian.subject());
		assertEquals(1, italian.bodyProblems().size());
		assertNull(italian.preview());

		italian = service().save(kind, "it", "Nuova password", "$I18N.get('clickhere') $url", admin);
		assertEquals("Nuova password", italian.preview().subject());
		// LogicalDOC's phrases come out in the language
		assertFalse(italian.preview().html(), italian.preview().html().startsWith("Click here"));
		assertEquals("Nuova password", inLanguage(kind, "it").getSubject());
		assertEquals(english.subject(), service().read(kind).subject());

		italian = service().remove(kind, "it", admin);
		assertFalse(italian.stored());
		// Its people get the English text again, which a new one starts from
		assertEquals(english.subject(), italian.subject());
		assertEquals(english.subject(), inLanguage(kind, "it").getSubject());
		service().remove(kind, "it", admin);
		List<String> events = events();
		assertEquals(2, events.size());
		assertTrue(events.get(0), events.get(0).startsWith("SETTINGS|email-message.changed|email-message|null|"
				+ "Reset link (Italian)|"));
		assertTrue(events.get(1), events.get(1).startsWith("SETTINGS|email-message.language-removed|email-message|null|"
				+ "Reset link (Italian)|"));

		// Added again after the removal, even as the English text is
		assertTrue(service().save(kind, "it", english.subject(), english.body(), admin).stored());
		assertEquals(3, events().size());
		assertThrows(IllegalArgumentException.class, () -> service().remove(kind, "en", admin));
		assertTrue(service().hasLanguage(kind, "it"));
		assertFalse(service().hasLanguage(kind, "xx"));
	}

	@Test
	public void testASaveNamesEveryFieldNoMessageCouldBeMadeFrom() throws Exception {
		EmailMessageKind kind = EmailMessageKind.JOB_REPORT;
		// Both pass the check, and Velocity fails on both: a date tool given what is no date
		String failing = "$DateTool.printDuration($task)";
		assertEquals(List.of(), MessageText.problems(failing, kind.paths()));
		FieldRefusal refusal = assertThrows(FieldRefusal.class, () -> service().save(kind, failing, failing, admin));
		assertEquals(EmailMessages.NOT_MADE, refused(refusal, "subject").message());
		assertEquals(EmailMessages.NOT_MADE, refused(refusal, "body").message());
		assertFalse(service().read(kind).edited());
	}

	@Test
	public void testAMessageWithNoRowReadsEmptyAndASaveMakesTheRow() throws Exception {
		EmailMessageKind kind = EmailMessageKind.JOB_REPORT;
		MessageTemplateDAO.get().delete(row(kind).getId());
		assertNull(row(kind));
		EmailMessage message = service().read(kind);
		assertEquals("", message.subject());
		assertEquals("", message.body());
		assertTrue(message.edited());

		service().restore(kind, admin);
		MessageTemplate row = row(kind);
		assertEquals(kind.defaultSubject(), row.getSubject());
		assertEquals(MessageTemplate.Type.SYSTEM, row.getType());
		assertEquals(Tenant.DEFAULT_ID, row.getTenantId());
		assertFalse(service().read(kind).edited());
	}

	@Test
	public void testSendMeATestSendsThePreviewToTheAdministratorAndKeepsNoCopy() throws Exception {
		TestEmailResult result = service().test(EmailMessageKind.RESET_LINK, "Test for $user.firstName",
				"<b>$url</b>", admin);
		assertTrue(result.answer(), result.sent());
		assertEquals(admin.getEmail(), result.to());
		assertEquals(1, emails.size());
		EMail email = emails.get(0);
		assertEquals("Test for Alex", email.getSubject());
		assertEquals("<b>https://dms.example.com/signin/reset?token=3fJx0aQm</b>", email.getMessageText());
		assertTrue(email.isHtml());
		assertFalse(email.isHistoricyze());
		assertEquals(admin.getEmail(), email.getRecipients().iterator().next().getAddress());
		// Nothing is stored or recorded
		assertFalse(service().read(EmailMessageKind.RESET_LINK).edited());
		assertEquals(List.of(), events());

		config().setProperty("default.smtp.host", "localhost");
		assertThrows(EmailNotSetUp.class,
				() -> service().test(EmailMessageKind.RESET_LINK, "Test", "<b>$url</b>", admin));
		assertEquals(1, emails.size());
	}
}
