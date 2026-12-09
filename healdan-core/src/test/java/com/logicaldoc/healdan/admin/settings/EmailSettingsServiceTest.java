// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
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

import org.apache.logging.log4j.Level;
import org.junit.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import com.logicaldoc.core.communication.EMail;
import com.logicaldoc.core.communication.EMailSender;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.healdan.HealdanRuleException;
import com.logicaldoc.healdan.AbstractHealdanTestCase;
import com.logicaldoc.healdan.admin.FieldRefusal;
import com.logicaldoc.healdan.signin.SignInTestHooks;
import com.logicaldoc.healdan.support.HealdanFixtures;
import com.logicaldoc.healdan.support.LogCapture;
import com.logicaldoc.util.config.ContextProperties;
import com.logicaldoc.util.plugin.PluginException;
import com.logicaldoc.util.spring.Context;

/**
 * Settings &gt; Email (Admin app Stage 2 spec section 7.6): each field's key, the secrets kept write-only (Review Focus
 * 3), Microsoft 365's needs, and Send Test Email through {@code OutgoingEmail}.
 */
public class EmailSettingsServiceTest extends AbstractHealdanTestCase {

	private static final List<String> LD_KEYS = List.of("default.smtp.protocol", "default.smtp.host",
			"default.smtp.port", "default.smtp.connectionSecurity", "default.smtp.username", "default.smtp.password",
			"default.smtp.sender", "default.smtp.clientId", "default.smtp.clientSecret", "default.smtp.clientTenant",
			"default.smtp.authEncrypted");

	private static final String PASSWORD = "Pw-9f3kQz-Secret";

	private static final String NEW_PASSWORD = "Pw-77xLm-Newer";

	private static final String CLIENT_SECRET = "Cs~8hT2.qWvXy_Secret";

	private final Map<String, String> savedConfig = new HashMap<>();

	private final List<EMail> emails = new ArrayList<>();

	private User admin;

	@Override
	public void setUp() throws IOException, SQLException, PluginException {
		super.setUp();
		for (String name : LD_KEYS)
			savedConfig.put(name, config().getProperty(name));
		// As the shipped file has it: not set up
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
		config().setProperty("default.smtp.authEncrypted", "false");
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

	private static EmailSettingsService service() {
		return Context.get(EmailSettingsService.class);
	}

	private static List<String> events() {
		return new JdbcTemplate(Context.get(DataSource.class)).query(
				"select hd_area, hd_action, hd_targetkind, hd_targetid, hd_targetname, hd_detail from hd_admin_event"
						+ " where hd_area = 'SETTINGS' order by hd_id",
				(rs, n) -> "%s %s %s %s %s %s".formatted(rs.getString(1), rs.getString(2), rs.getString(3),
						rs.getString(4), rs.getString(5), rs.getString(6)));
	}

	private static EmailSettings smtp(String host, int port, String security, String username, String sender) {
		return new EmailSettings("smtp", host, port, security, username, false, sender, "", false, "", false);
	}

	private void setUpEmail() {
		config().setProperty("default.smtp.host", "smtp.firm.example");
		config().setProperty("default.smtp.sender", "office@firm.example");
	}

	@Test
	public void testReadsWhatIsStored() {
		assertEquals(new EmailSettings("smtp", "localhost", 25, "none", "", false, "logicaldoc@acme.com", "", false,
				"", false), service().read());

		setUpEmail();
		config().setProperty("default.smtp.port", "587");
		config().setProperty("default.smtp.connectionSecurity", "1");
		config().setProperty("default.smtp.username", "healdan");
		config().setProperty("default.smtp.password", PASSWORD);
		assertEquals(new EmailSettings("smtp", "smtp.firm.example", 587, "starttls", "healdan", true,
				"office@firm.example", "", false, "", true), service().read());

		config().setProperty("default.smtp.protocol", "smtpmicrosoft365");
		config().setProperty("default.smtp.connectionSecurity", "3");
		config().setProperty("default.smtp.clientId", "client-1");
		config().setProperty("default.smtp.clientSecret", CLIENT_SECRET);
		config().setProperty("default.smtp.clientTenant", "tenant-1");
		EmailSettings read = service().read();
		assertEquals(new EmailSettings("microsoft365", "smtp.firm.example", 587, "ssl", "healdan", true,
				"office@firm.example", "client-1", true, "tenant-1", true), read);
		assertFalse(read.toString().contains(PASSWORD));
		assertFalse(read.toString().contains(CLIENT_SECRET));
	}

	@Test
	public void testSavesEachFieldUnderItsKey() throws Exception {
		service().save(smtp(" smtp.firm.example ", 587, "starttls", " healdan ", " office@firm.example "), PASSWORD,
				null, admin);

		ContextProperties file = new ContextProperties();
		for (ContextProperties config : List.of(config(), file)) {
			assertEquals("smtp", config.getProperty("default.smtp.protocol"));
			assertEquals("smtp.firm.example", config.getProperty("default.smtp.host"));
			assertEquals("587", config.getProperty("default.smtp.port"));
			assertEquals("1", config.getProperty("default.smtp.connectionSecurity"));
			assertEquals("healdan", config.getProperty("default.smtp.username"));
			assertEquals(PASSWORD, config.getProperty("default.smtp.password"));
			assertEquals("office@firm.example", config.getProperty("default.smtp.sender"));
			assertEquals("false", config.getProperty("default.smtp.authEncrypted"));
		}
		assertEquals(new EmailSettings("smtp", "smtp.firm.example", 587, "starttls", "healdan", true,
				"office@firm.example", "", false, "", true), service().read());
		// LogicalDOC's own sender, which its new-device and throttle emails use, follows
		assertEquals("smtp.firm.example", EMailSender.get().getHost());
		assertEquals(587, EMailSender.get().getPort());
		assertEquals("office@firm.example", EMailSender.get().getSender());

		assertEquals(List.of("SETTINGS settings.changed settings null Email "
				+ "{\"host\":{\"before\":\"localhost\",\"after\":\"smtp.firm.example\"},"
				+ "\"password\":{\"secret\":true},"
				+ "\"port\":{\"before\":\"25\",\"after\":\"587\"},"
				+ "\"security\":{\"before\":\"none\",\"after\":\"starttls\"},"
				+ "\"sender\":{\"before\":\"logicaldoc@acme.com\",\"after\":\"office@firm.example\"},"
				+ "\"username\":{\"before\":\"\",\"after\":\"healdan\"}}"), events());
	}

	@Test
	public void testANullOrEmptyPasswordKeepsTheStoredOne() throws Exception {
		setUpEmail();
		config().setProperty("default.smtp.password", PASSWORD);

		service().save(smtp("smtp.firm.example", 465, "ssl", "", "office@firm.example"), null, null, admin);
		assertEquals(PASSWORD, config().getProperty("default.smtp.password"));
		service().save(smtp("smtp.firm.example", 465, "ssl", "", "office@firm.example"), "", "", admin);
		assertEquals(PASSWORD, config().getProperty("default.smtp.password"));
		assertEquals(PASSWORD, new ContextProperties().getProperty("default.smtp.password"));
		assertTrue(service().read().hasPassword());

		// The same password again changes nothing; a new one is recorded only as changed
		service().save(smtp("smtp.firm.example", 465, "ssl", "", "office@firm.example"), PASSWORD, null, admin);
		service().save(smtp("smtp.firm.example", 465, "ssl", "", "office@firm.example"), NEW_PASSWORD, null, admin);
		assertEquals(NEW_PASSWORD, config().getProperty("default.smtp.password"));
		assertEquals(List.of(
				"SETTINGS settings.changed settings null Email {\"port\":{\"before\":\"25\",\"after\":\"465\"},"
						+ "\"security\":{\"before\":\"none\",\"after\":\"ssl\"}}",
				"SETTINGS settings.changed settings null Email {\"password\":{\"secret\":true}}"), events());
	}

	@Test
	public void testMicrosoft365NeedsAClientIdATenantAndASecret() throws Exception {
		EmailSettings page = new EmailSettings("microsoft365", "smtp.office365.com", 587, "starttls",
				"office@firm.example", false, "office@firm.example", " ", false, "", false);
		FieldRefusal refused = assertThrows(FieldRefusal.class, () -> service().save(page, null, null, admin));
		assertEquals(List.of(
				new FieldRefusal.Field("clientId", FieldRefusal.REQUIRED,
						"Microsoft 365 needs the client ID of the app registered for Healdan."),
				new FieldRefusal.Field("clientSecret", FieldRefusal.REQUIRED,
						"Microsoft 365 needs the client secret of the app registered for Healdan."),
				new FieldRefusal.Field("clientTenant", FieldRefusal.REQUIRED,
						"Microsoft 365 needs the tenant the app is registered in.")),
				refused.fields());
		assertEquals("smtp", config().getProperty("default.smtp.protocol"));

		EmailSettings complete = new EmailSettings("microsoft365", "smtp.office365.com", 587, "starttls",
				"office@firm.example", false, "office@firm.example", "client-1", false, "tenant-1", false);
		service().save(complete, null, CLIENT_SECRET, admin);
		assertEquals("smtpmicrosoft365", config().getProperty("default.smtp.protocol"));
		assertEquals("client-1", config().getProperty("default.smtp.clientId"));
		assertEquals(CLIENT_SECRET, config().getProperty("default.smtp.clientSecret"));
		assertEquals("tenant-1", config().getProperty("default.smtp.clientTenant"));
		assertTrue(service().read().hasClientSecret());

		// A stored secret is enough
		service().save(new EmailSettings("microsoft365", "smtp.office365.com", 587, "starttls",
				"office@firm.example", false, "office@firm.example", "client-2", false, "tenant-1", false), null,
				null, admin);
		assertEquals(CLIENT_SECRET, config().getProperty("default.smtp.clientSecret"));
		assertEquals("client-2", config().getProperty("default.smtp.clientId"));

		String recorded = String.join("\n", events());
		assertTrue(recorded.contains("\"clientSecret\":{\"secret\":true}"));
		assertFalse(recorded.contains(CLIENT_SECRET));
	}

	@Test
	public void testEveryFieldsRefusalAtOnceWritesNothing() {
		FieldRefusal refused = assertThrows(FieldRefusal.class,
				() -> service().save(new EmailSettings("pop3", " ", 0, "tls1.3", "a\nb", false, "not an address",
						"", false, "", false), "x\u0000" + PASSWORD, null, admin));
		assertEquals(List.of(
				new FieldRefusal.Field("kind", FieldRefusal.INVALID, "Choose SMTP or Microsoft 365."),
				new FieldRefusal.Field("host", FieldRefusal.REQUIRED, "Enter the mail server's address."),
				new FieldRefusal.Field("port", FieldRefusal.OUT_OF_RANGE, "The port must be between 1 and 65535."),
				new FieldRefusal.Field("security", FieldRefusal.INVALID,
						"Choose None, STARTTLS, TLS or SSL for the security."),
				new FieldRefusal.Field("username", FieldRefusal.INVALID,
						"The username cannot contain line breaks or other control characters."),
				new FieldRefusal.Field("password", FieldRefusal.INVALID,
						"The password cannot contain control characters or characters Healdan can't keep."),
				new FieldRefusal.Field("sender", FieldRefusal.INVALID,
						"'not an address' isn't an email address. Write it as name@example.com.")),
				refused.fields());
		// Review Focus 3: the refusal never echoes the password
		assertFalse(refused.getMessage().contains(PASSWORD));
		assertEquals("localhost", config().getProperty("default.smtp.host"));
		assertEquals("", config().getProperty("default.smtp.password"));
		assertEquals(List.of(), events());
	}

	/** A page whose text is null, as a caller may pass it: each needed field refused as required, never a fault */
	@Test
	public void testNullTextIsRefusedAsRequired() {
		FieldRefusal refused = assertThrows(FieldRefusal.class, () -> service().save(
				new EmailSettings(null, null, 25, null, null, false, null, null, false, null, false), null, null,
				admin));
		assertEquals(List.of(
				new FieldRefusal.Field("kind", FieldRefusal.REQUIRED, "Choose SMTP or Microsoft 365."),
				new FieldRefusal.Field("host", FieldRefusal.REQUIRED, "Enter the mail server's address."),
				new FieldRefusal.Field("security", FieldRefusal.REQUIRED,
						"Choose None, STARTTLS, TLS or SSL for the security."),
				new FieldRefusal.Field("sender", FieldRefusal.REQUIRED, "Enter the From address.")),
				refused.fields());

		// Each of kind and security alone, in an otherwise good page
		assertEquals(List.of(new FieldRefusal.Field("security", FieldRefusal.REQUIRED,
				"Choose None, STARTTLS, TLS or SSL for the security.")),
				assertThrows(FieldRefusal.class, () -> service().save(smtp("smtp.firm.example", 25, null, "",
						"office@firm.example"), null, null, admin)).fields());
		assertEquals(List.of(new FieldRefusal.Field("kind", FieldRefusal.REQUIRED, "Choose SMTP or Microsoft 365.")),
				assertThrows(FieldRefusal.class, () -> service().save(new EmailSettings(null, "smtp.firm.example", 25,
						"none", "", false, "office@firm.example", "", false, "", false), null, null, admin)).fields());
		assertEquals("localhost", config().getProperty("default.smtp.host"));
		assertEquals(List.of(), events());
	}

	@Test
	public void testAHostNameHasNoSpacesAndTheFromAddressIsNeeded() {
		FieldRefusal refused = assertThrows(FieldRefusal.class,
				() -> service().save(smtp("smtp firm.example", 25, "none", "", " "), null, null, admin));
		assertEquals(List.of(
				new FieldRefusal.Field("host", FieldRefusal.INVALID,
						"'smtp firm.example' isn't a server's address. Write it as smtp.example.com, with no spaces."),
				new FieldRefusal.Field("sender", FieldRefusal.REQUIRED, "Enter the From address.")),
				refused.fields());
	}

	/** Review Focus 3: no record row and no log line holds either secret */
	@Test
	public void testNoSecretInTheRecordOrTheLog() throws Exception {
		// The root's lines at the configured levels, and this service's at debug, as Detail Levels can set it
		try (LogCapture log = LogCapture.root();
				LogCapture debug = LogCapture.of(EmailSettingsService.class, Level.DEBUG)) {
			service().save(smtp("smtp.firm.example", 587, "starttls", "healdan", "office@firm.example"), PASSWORD,
					null, admin);
			service().save(new EmailSettings("microsoft365", "smtp.office365.com", 587, "starttls",
					"office@firm.example", false, "office@firm.example", "client-1", false, "tenant-1", false),
					NEW_PASSWORD, CLIENT_SECRET, admin);
			admin.setEmail("admin@firm.example");
			SignInTestHooks.refuseEmails("535 5.7.8 Authentication failed for " + NEW_PASSWORD);
			TestEmailResult result = service().test(admin);
			assertFalse(result.sent());
			assertFalse(result.answer().contains(NEW_PASSWORD));

			List<String> logged = new ArrayList<>(log.texts());
			logged.addAll(debug.texts());
			assertTrue(debug.texts().stream().anyMatch(line -> line.startsWith("DEBUG ")));
			for (String line : logged) {
				assertFalse(line, line.contains(PASSWORD));
				assertFalse(line, line.contains(NEW_PASSWORD));
				assertFalse(line, line.contains(CLIENT_SECRET));
			}
		}
		List<String> recorded = new JdbcTemplate(Context.get(DataSource.class))
				.queryForList("select coalesce(hd_detail, '') || ' ' || coalesce(hd_targetname, '') from hd_admin_event",
						String.class);
		assertEquals(2, events().size());
		for (String row : recorded) {
			assertFalse(row, row.contains(PASSWORD));
			assertFalse(row, row.contains(NEW_PASSWORD));
			assertFalse(row, row.contains(CLIENT_SECRET));
		}
	}

	@Test
	public void testSendsATestEmailToTheAdministratorsOwnAddress() throws Exception {
		setUpEmail();
		admin.setEmail("admin@firm.example");

		TestEmailResult result = service().test(admin);

		assertEquals(new TestEmailResult("admin@firm.example", true, null), result);
		assertEquals(1, emails.size());
		EMail email = emails.get(0);
		assertEquals("admin@firm.example", email.getRecipients().iterator().next().getAddress());
		assertEquals("Healdan's test email", email.getSubject());
		assertTrue(email.getMessageText().contains("admin"));
		assertEquals(List.of(), events());
	}

	@Test
	public void testATestTheMailServerRefusesSaysWhatItAnswered() throws Exception {
		setUpEmail();
		admin.setEmail("admin@firm.example");
		SignInTestHooks.refuseEmails("535 5.7.8 Authentication credentials invalid");

		TestEmailResult result = service().test(admin);

		assertEquals(new TestEmailResult("admin@firm.example", false, "535 5.7.8 Authentication credentials invalid"),
				result);
	}

	@Test
	public void testAnAdministratorWithNoAddressIsRefusedBeforeSending() {
		setUpEmail();
		admin.setEmail(" ");

		HealdanRuleException refused = assertThrows(HealdanRuleException.class, () -> service().test(admin));

		assertFalse(refused instanceof EmailNotSetUp);
		assertEquals("Your account has no email address, so the test email has nowhere to go. "
				+ "Give your account one first.", refused.getMessage());
		assertEquals(List.of(), emails);
	}

	@Test
	public void testATestIsRefusedWhileOutgoingEmailIsntSetUp() {
		admin.setEmail("admin@firm.example");

		EmailNotSetUp refused = assertThrows(EmailNotSetUp.class, () -> service().test(admin));

		assertEquals(EmailNotSetUp.MESSAGE, refused.getMessage());
		assertEquals(List.of(), emails);
		assertNull(refused.getCause());
	}
}
