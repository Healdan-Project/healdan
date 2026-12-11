// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.settings;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.sql.SQLException;
import java.text.SimpleDateFormat;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CountDownLatch;

import javax.sql.DataSource;

import org.apache.logging.log4j.Level;
import org.junit.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import com.logicaldoc.core.communication.EMail;
import com.logicaldoc.core.communication.EMailSender;
import com.logicaldoc.core.communication.Recipient;
import com.logicaldoc.core.folder.Folder;
import com.logicaldoc.core.folder.FolderDAO;
import com.logicaldoc.core.security.Permission;
import com.logicaldoc.core.security.Tenant;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.healdan.AbstractHealdanTestCase;
import com.logicaldoc.healdan.HealdanRuleException;
import com.logicaldoc.healdan.admin.FieldRefusal;
import com.logicaldoc.healdan.matter.Client;
import com.logicaldoc.healdan.matter.Matter;
import com.logicaldoc.healdan.signin.SignInTestHooks;
import com.logicaldoc.healdan.support.HealdanFixtures;
import com.logicaldoc.healdan.support.LogCapture;
import com.logicaldoc.healdan.util.CacheEvictor;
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
			"default.smtp.authEncrypted", "default.smtp.save.folderId", "default.smtp.save.foldering", "smtp.nosend");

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
		// As the shipped file has them: no copy of sent email, and a day's subfolders if one were kept
		config().setProperty("default.smtp.save.folderId", "");
		config().setProperty("default.smtp.save.foldering", "3");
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
		EmailSettingsService.testWait = EmailSettingsService.TEST_WAIT;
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

	/** @return the read with no copy of sent email, as the 11 values' constructor makes it */
	private static EmailSettings mailOf(EmailSettings read) {
		assertNull(read.sentFolderId());
		assertNull(read.sentFolder());
		assertEquals("day", read.sentFoldering());
		return new EmailSettings(read.kind(), read.host(), read.port(), read.security(), read.username(),
				read.hasPassword(), read.sender(), read.clientId(), read.hasClientSecret(), read.clientTenant(),
				read.setUp());
	}

	@Test
	public void testReadsWhatIsStored() throws Exception {
		assertEquals(new EmailSettings("smtp", "localhost", 25, "none", "", false, "logicaldoc@acme.com", "", false,
				"", false), mailOf(service().read()));

		setUpEmail();
		config().setProperty("default.smtp.port", "587");
		config().setProperty("default.smtp.connectionSecurity", "1");
		config().setProperty("default.smtp.username", "healdan");
		config().setProperty("default.smtp.password", PASSWORD);
		assertEquals(new EmailSettings("smtp", "smtp.firm.example", 587, "starttls", "healdan", true,
				"office@firm.example", "", false, "", true), mailOf(service().read()));

		config().setProperty("default.smtp.protocol", "smtpmicrosoft365");
		config().setProperty("default.smtp.connectionSecurity", "3");
		config().setProperty("default.smtp.clientId", "client-1");
		config().setProperty("default.smtp.clientSecret", CLIENT_SECRET);
		config().setProperty("default.smtp.clientTenant", "tenant-1");
		EmailSettings read = service().read();
		assertEquals(new EmailSettings("microsoft365", "smtp.firm.example", 587, "ssl", "healdan", true,
				"office@firm.example", "client-1", true, "tenant-1", true), mailOf(read));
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
				"office@firm.example", "", false, "", true), mailOf(service().read()));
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

	/**
	 * Final review I1: text LogicalDOC's settings file would give back as something else is refused before anything is
	 * written, never quoting a secret: a character it writes as another, a leading space it drops, and the ${ and
	 * _b64_ its reads expand and decode
	 */
	@Test
	public void testTextTheSettingsFileCantKeepIsRefused() throws Exception {
		EmailSettings page = smtp("smtp.firm.example", 25, "none", "healdan", "office@firm.example");
		String euro = "Pw-\u20ac9f3kQz";
		assertEquals(List.of(new FieldRefusal.Field("password", FieldRefusal.INVALID,
				"The password cannot contain characters LogicalDOC's settings file can't keep, such as \u20ac or "
						+ "letters outside Western European languages.")),
				refusedFields(page, euro, null));
		assertEquals(List.of(new FieldRefusal.Field("password", FieldRefusal.INVALID,
				"The password cannot start with a space or a tab.")), refusedFields(page, " " + PASSWORD, null));
		assertEquals(List.of(new FieldRefusal.Field("username", FieldRefusal.INVALID,
				"The username cannot contain ${, which LogicalDOC reads as the start of a variable.")),
				refusedFields(smtp("smtp.firm.example", 25, "none", "${DB_PASSWORD}", "office@firm.example"), null,
						null));
		assertEquals(List.of(new FieldRefusal.Field("host", FieldRefusal.INVALID,
				"The mail server's address cannot contain characters LogicalDOC's settings file can't keep, such as "
						+ "\u20ac or letters outside Western European languages.")),
				refusedFields(smtp("smtp.\u0444\u0438\u0440\u043c\u0430.example", 25, "none", "", "office@firm.example"),
						null, null));
		assertEquals(List.of(new FieldRefusal.Field("clientSecret", FieldRefusal.INVALID,
				"The client secret cannot start with _b64_, which LogicalDOC reads as encoded text.")),
				refusedFields(new EmailSettings("microsoft365", "smtp.office365.com", 587, "starttls",
						"office@firm.example", false, "office@firm.example", "client-1", false, "tenant-1", false),
						null, "_b64_" + CLIENT_SECRET));
		assertEquals("localhost", config().getProperty("default.smtp.host"));
		assertEquals("", config().getProperty("default.smtp.password"));
		assertEquals("", config().getProperty("default.smtp.username"));
		assertEquals("localhost", new ContextProperties().getProperty("default.smtp.host"));
		assertEquals(List.of(), events());

		// Latin-1's own letters are kept as they are, and a space inside
		String latin = "Pw-\u00e9\u00df 9f3kQz";
		service().save(page, latin, null, admin);
		assertEquals(latin, config().getProperty("default.smtp.password"));
		assertEquals(latin, new ContextProperties().getProperty("default.smtp.password"));
	}

	/** Each field refused when the page is saved; never a secret in the message */
	private List<FieldRefusal.Field> refusedFields(EmailSettings page, String password, String clientSecret) {
		FieldRefusal refused = assertThrows(FieldRefusal.class,
				() -> service().save(page, password, clientSecret, admin));
		for (String secret : new String[] { password, clientSecret })
			if (secret != null)
				assertFalse(refused.getMessage().contains(secret.strip()));
		return refused.fields();
	}

	/** Final review I11: the tenant goes into Microsoft's token address as it is, so only an ID's or a domain's text */
	@Test
	public void testATenantIsAnIdOrADomain() throws Exception {
		EmailSettings page = new EmailSettings("microsoft365", "smtp.office365.com", 587, "starttls",
				"office@firm.example", false, "office@firm.example", "client-1", false, "contoso/../common", false);
		assertEquals(List.of(new FieldRefusal.Field("clientTenant", FieldRefusal.INVALID,
				"'contoso/../common' isn't a tenant. Write its ID or its domain, such as contoso.onmicrosoft.com, "
						+ "with only letters, digits, dots and hyphens.")),
				assertThrows(FieldRefusal.class, () -> service().save(page, null, CLIENT_SECRET, admin)).fields());
		assertEquals("", config().getProperty("default.smtp.clientTenant"));

		service().save(new EmailSettings("microsoft365", "smtp.office365.com", 587, "starttls", "office@firm.example",
				false, "office@firm.example", "client-1", false, "contoso.onmicrosoft.com", false), null, CLIENT_SECRET,
				admin);
		assertEquals("contoso.onmicrosoft.com", config().getProperty("default.smtp.clientTenant"));
		service().save(new EmailSettings("microsoft365", "smtp.office365.com", 587, "starttls", "office@firm.example",
				false, "office@firm.example", "client-1", false, "8e3c5c2a-1f0b-4c0e-9d1a-2b3c4d5e6f70", false), null,
				null, admin);
		assertEquals("8e3c5c2a-1f0b-4c0e-9d1a-2b3c4d5e6f70", config().getProperty("default.smtp.clientTenant"));
	}

	/**
	 * The re-review: the tenant's rule is Microsoft 365's alone, so a tenant stored by LogicalDOC's own screen or by hand,
	 * which an SMTP page sends back as stored, doesn't block an SMTP save; a Microsoft 365 save still refuses it
	 */
	@Test
	public void testAStoredTenantOnlyMicrosoft365UsesDoesntBlockAnSmtpSave() throws Exception {
		config().setProperty("default.smtp.clientTenant", "contoso/x");

		service().save(new EmailSettings("smtp", "smtp.firm.example", 587, "starttls", "healdan", false,
				"office@firm.example", "", false, "contoso/x", false), null, null, admin);
		assertEquals("smtp.firm.example", config().getProperty("default.smtp.host"));
		assertEquals("contoso/x", config().getProperty("default.smtp.clientTenant"));

		FieldRefusal refused = assertThrows(FieldRefusal.class, () -> service().save(new EmailSettings("microsoft365",
				"smtp.office365.com", 587, "starttls", "office@firm.example", false, "office@firm.example", "client-1",
				false, "contoso/x", false), null, CLIENT_SECRET, admin));
		assertEquals(List.of("clientTenant"), refused.fields().stream().map(FieldRefusal.Field::name).toList());
		assertEquals(FieldRefusal.INVALID, refused.fields().get(0).code());
		assertEquals("smtp", config().getProperty("default.smtp.protocol"));
	}

	/**
	 * Final review I2: a mail server that never answers is given up on after the wait, which the test shortens, and the
	 * sending's end, later, logs no secret at any level
	 */
	@Test(timeout = 30_000)
	public void testATestTheMailServerNeverAnswersIsGivenUpOn() throws Exception {
		setUpEmail();
		config().setProperty("default.smtp.password", PASSWORD);
		admin.setEmail("admin@firm.example");
		EmailSettingsService.testWait = Duration.ofMillis(300);
		CountDownLatch release = new CountDownLatch(1);
		SignInTestHooks.holdEmails(release, "535 5.7.8 Authentication failed for " + PASSWORD);

		// The sending is released whatever fails first, so no held thread outlives the test
		try (LogCapture log = LogCapture.root();
				LogCapture debug = LogCapture.of(EmailSettingsService.class, Level.DEBUG);
				AutoCloseable released = release::countDown) {
			long started = System.nanoTime();
			TestEmailResult result = service().test(admin);
			assertTrue(Duration.ofNanos(System.nanoTime() - started).toSeconds() < 10);

			assertEquals(new TestEmailResult("admin@firm.example", false, EmailSettingsService.TIMED_OUT), result);
			assertEquals("The mail server didn't answer within 30 seconds. Check the server, port and security.",
					EmailSettingsService.TIMED_OUT);

			// The sending ends later, refused, and only the log hears of it
			release.countDown();
			long deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
			while (debug.lines().stream().noneMatch(line -> line.contains("given up on"))
					&& System.nanoTime() < deadline)
				Thread.sleep(20);
			assertTrue(debug.lines().toString(), debug.lines().stream().anyMatch(line -> line.contains("given up on")));
			List<String> logged = new ArrayList<>(log.texts());
			logged.addAll(debug.texts());
			for (String line : logged)
				assertFalse(line, line.contains(PASSWORD));
		}
		assertEquals(List.of(), events());
	}

	/**
	 * #371's review: one test email at a time. While a test given up on still waits, another press sends nothing and
	 * says so; once that sending ends, the next press sends.
	 */
	@Test(timeout = 30_000)
	public void testOneTestEmailAtATime() throws Exception {
		setUpEmail();
		admin.setEmail("admin@firm.example");
		EmailSettingsService.testWait = Duration.ofMillis(300);
		CountDownLatch release = new CountDownLatch(1);
		// Held where an interrupt doesn't reach, so it waits until released
		SignInTestHooks.holdEmailsThroughInterrupts(release, "451 4.3.0 Try again later");

		try (LogCapture log = LogCapture.of(EmailSettingsService.class, Level.DEBUG);
				AutoCloseable released = release::countDown) {
			assertEquals(new TestEmailResult("admin@firm.example", false, EmailSettingsService.TIMED_OUT),
					service().test(admin));

			// A second press, while the first still waits, sends nothing: a send now would reach the capture
			SignInTestHooks.captureEmails(emails);
			assertEquals(new TestEmailResult("admin@firm.example", false, EmailSettingsService.STILL_WAITING),
					service().test(admin));
			assertEquals(List.of(), emails);

			release.countDown();
			awaitGivenUpOnsEnd(log);

			assertEquals(new TestEmailResult("admin@firm.example", true, null), service().test(admin));
			assertEquals(1, emails.size());
		}
	}

	/**
	 * A test given up on whose mail server accepted the connection and never answers, so JavaMail waits in a blocking
	 * socket read: its thread is interrupted once the wait is given up, which ends the sending, so the next press
	 * sends instead of answering that the last one still waits until a restart
	 */
	@Test(timeout = 30_000)
	public void testATestGivenUpOnIsInterruptedSoTheNextPressSends() throws Exception {
		setUpEmail();
		admin.setEmail("admin@firm.example");
		EmailSettingsService.testWait = Duration.ofMillis(300);
		try (ServerSocket silent = new ServerSocket(0, 5, InetAddress.getLoopbackAddress());
				LogCapture log = LogCapture.of(EmailSettingsService.class, Level.DEBUG);
				LogCapture root = LogCapture.root()) {
			List<Socket> accepted = new ArrayList<>();
			Thread acceptor = Thread.ofVirtual().start(() -> {
				try {
					// Accepts and never answers: no greeting, so the client's read blocks
					while (true)
						accepted.add(silent.accept());
				} catch (IOException e) {
					// Closed at the end of the test
				}
			});
			try {
				SignInTestHooks.sendThroughSmtp(InetAddress.getLoopbackAddress().getHostAddress(),
						silent.getLocalPort());
				assertEquals(new TestEmailResult("admin@firm.example", false, EmailSettingsService.TIMED_OUT),
						service().test(admin));

				awaitGivenUpOnsEnd(log);

				SignInTestHooks.captureEmails(emails);
				assertEquals(new TestEmailResult("admin@firm.example", true, null), service().test(admin));
				assertEquals(1, emails.size());
				// The interrupted sending logged no exception, only its classes
				for (String text : root.texts())
					assertFalse(text, text.contains("\n"));
			} finally {
				silent.close();
				acceptor.join(5_000);
				for (Socket socket : accepted)
					socket.close();
			}
		}
	}

	/** Waits for the info line the sending given up on logs as it ends, which comes once it has ended */
	private static void awaitGivenUpOnsEnd(LogCapture log) throws InterruptedException {
		long deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
		while (log.lines().stream().noneMatch(line -> line.contains("given up on"))
				&& System.nanoTime() < deadline)
			Thread.sleep(20);
		assertTrue(log.lines().toString(), log.lines().stream().anyMatch(line -> line.contains("given up on")));
	}

	@Test
	public void testATestIsRefusedWhileOutgoingEmailIsntSetUp() {
		admin.setEmail("admin@firm.example");

		EmailNotSetUp refused = assertThrows(EmailNotSetUp.class, () -> service().test(admin));

		assertEquals(EmailNotSetUp.MESSAGE, refused.getMessage());
		assertEquals(List.of(), emails);
		assertNull(refused.getCause());
	}

	// Copies of sent email (issue #373)

	/** "1001.1 Firm Administration", with Partners given Read on its workspace */
	private Matter matter;

	/** The matter's Administration \u203a Sent Email, which inherits the workspace's security */
	private Folder sent;

	/** Its Store */
	private Folder store;

	private void sentFolder() throws Exception {
		HealdanFixtures fixtures = new HealdanFixtures();
		store = fixtures.store("Firm");
		Client client = fixtures.client(1001, "Ashcombe Reeve");
		matter = fixtures.matter(client, 1, "Firm Administration", store, "Administration");
		Folder workspace = FolderDAO.get().findById(matter.getFolderId());
		fixtures.grant(workspace, fixtures.group("Partners"), Permission.READ);
		Folder administration = FolderDAO.get().findByName(workspace, "Administration", Tenant.DEFAULT_ID, true)
				.get(0);
		sent = fixtures.folder(administration, "Sent Email");
	}

	private EmailSettings keeping(Long folderId, String foldering) {
		return new EmailSettings("smtp", "smtp.firm.example", 25, "none", "", false, "office@firm.example", "", false,
				"", false, folderId, null, foldering);
	}

	@Test
	public void testKeepsNoCopyOfSentEmailAsShipped() throws Exception {
		EmailSettings read = service().read();

		assertNull(read.sentFolderId());
		assertNull(read.sentFolder());
		assertEquals("day", read.sentFoldering());
		// A blank foldering is a day's, as LogicalDOC's sender reads it, and a number it doesn't know none
		config().setProperty("default.smtp.save.foldering", "");
		assertEquals("day", service().read().sentFoldering());
		config().setProperty("default.smtp.save.foldering", "7");
		assertEquals("none", service().read().sentFoldering());
		config().setProperty("default.smtp.save.foldering", "1");
		assertEquals("year", service().read().sentFoldering());
	}

	@Test
	public void testSavesTheSentEmailsFolderAndItsSubfolders() throws Exception {
		sentFolder();

		service().save(keeping(sent.getId(), " month "), null, null, admin);

		ContextProperties file = new ContextProperties();
		for (ContextProperties config : List.of(config(), file)) {
			assertEquals(Long.toString(sent.getId()), config.getProperty("default.smtp.save.folderId"));
			assertEquals("2", config.getProperty("default.smtp.save.foldering"));
		}
		// LogicalDOC's own sender follows, as its new-device and throttle emails are kept too
		assertEquals(Long.valueOf(sent.getId()), EMailSender.get().getFolderId());
		assertEquals(EMailSender.FOLDERING_MONTH, EMailSender.get().getFoldering());
		EmailSettings read = service().read();
		assertEquals(Long.valueOf(sent.getId()), read.sentFolderId());
		assertEquals("month", read.sentFoldering());
		SentEmailFolder folder = read.sentFolder();
		assertEquals(SentEmailCopies.READY, folder.state());
		assertEquals("Sent Email", folder.name());
		assertEquals("Administration \u203a Sent Email", folder.path());
		assertEquals(new SentEmailFolder.Matter(matter.getId(), "1001.1", "Firm Administration", "Ashcombe Reeve",
				matter.getFolderId()), folder.matter());
		assertTrue(folder.readers().toString(), folder.readers().contains(new SentEmailFolder.Reader("Partners", false)));
		// Groups first
		assertFalse(folder.readers().toString(), folder.readers().stream()
				.dropWhile(r -> !r.person()).anyMatch(r -> !r.person()));

		// Kept no more: an empty id, the subfolders left as they were when none is sent
		service().save(keeping(null, null), null, null, admin);
		assertEquals("", config().getProperty("default.smtp.save.folderId"));
		assertEquals("2", config().getProperty("default.smtp.save.foldering"));
		assertNull(service().read().sentFolder());

		List<String> recorded = events();
		assertEquals(recorded.toString(), 2, recorded.size());
		assertTrue(recorded.get(0), recorded.get(0).contains("\"sentFolder\":{\"before\":\"\",\"after\":"
				+ "\"1001.1 Firm Administration \u203a Administration \u203a Sent Email\"}"));
		assertTrue(recorded.get(0), recorded.get(0).contains("\"sentFoldering\":{\"before\":\"day\",\"after\":\"month\"}"));
		assertTrue(recorded.get(1), recorded.get(1).contains("\"sentFolder\":{\"before\":"
				+ "\"1001.1 Firm Administration \u203a Administration \u203a Sent Email\",\"after\":\"\"}"));
		assertFalse(recorded.get(1), recorded.get(1).contains("sentFoldering"));
	}

	@Test
	public void testRefusesAFolderThatCantHoldCopies() throws Exception {
		sentFolder();

		// The matter's own folder, the Store and a folder that doesn't exist, each as the first copy would be refused,
		// with the rule's sentence (the admin API's 409 refused), not a field's
		assertEquals("Documents can't be saved at the top level of a matter. Choose one of its folders.",
				folderRefusal(matter.getFolderId()));
		assertEquals("Documents must be filed in a folder inside a matter.", folderRefusal(store.getId()));
		assertEquals("That folder no longer exists, or is in the Trash. Choose another.", folderRefusal(987_654_321L));
		// Every field is checked first: a refused field is said alone, whatever the folder
		assertEquals(List.of(new FieldRefusal.Field("sentFoldering", FieldRefusal.INVALID,
				"Choose None, Year, Month or Day for the subfolders copies are filed into.")),
				refusedFields(keeping(sent.getId(), "week"), null, null));
		assertEquals(List.of(new FieldRefusal.Field("sentFoldering", FieldRefusal.INVALID,
				"Choose None, Year, Month or Day for the subfolders copies are filed into.")),
				refusedFields(keeping(store.getId(), "week"), null, null));

		assertEquals("", config().getProperty("default.smtp.save.folderId"));
		assertEquals(List.of(), events());
	}

	/** The rule's sentence a save naming this folder for copies of sent email is refused with */
	private String folderRefusal(long folderId) {
		return assertThrows(HealdanRuleException.class, () -> service().save(keeping(folderId, "day"), null, null, admin))
				.getMessage();
	}

	@Test
	public void testSaysWhenTheFolderIsInTheTrashOrGone() throws Exception {
		sentFolder();
		service().save(keeping(sent.getId(), "day"), null, null, admin);

		FolderDAO.get().delete(sent.getId(), new HealdanFixtures().folderHistory(admin));

		SentEmailFolder deleted = service().read().sentFolder();
		assertEquals(new SentEmailFolder(sent.getId(), "Sent Email", SentEmailCopies.DELETED, "Sent Email", null,
				List.of()), deleted);
		// The page saves as it is, its folder taken unchecked, while the folder waits in the Trash
		service().save(keeping(sent.getId(), "year"), null, null, admin);
		assertEquals("1", config().getProperty("default.smtp.save.foldering"));
		// But it can't be chosen anew there
		config().setProperty("default.smtp.save.folderId", "");
		assertEquals("That folder no longer exists, or is in the Trash. Choose another.", folderRefusal(sent.getId()));

		// Removed from the Trash, its row stays, marked 2: it no longer exists
		JdbcTemplate jdbc = new JdbcTemplate(Context.get(DataSource.class));
		jdbc.update("update ld_folder set ld_deleted = 2 where ld_id = ?", sent.getId());
		config().setProperty("default.smtp.save.folderId", Long.toString(sent.getId()));
		assertEquals(new SentEmailFolder(sent.getId(), "", SentEmailCopies.MISSING, "", null, List.of()),
				service().read().sentFolder());

		config().setProperty("default.smtp.save.folderId", "987654321");
		assertEquals(new SentEmailFolder(987_654_321L, "", SentEmailCopies.MISSING, "", null, List.of()),
				service().read().sentFolder());
		// Text that isn't an id is no folder, as the page can't name one
		config().setProperty("default.smtp.save.folderId", "Sent");
		assertNull(service().read().sentFolderId());
	}

	@Test
	public void testAFolderMovedInItsMatterIsFollowed() throws Exception {
		sentFolder();
		service().save(keeping(sent.getId(), "day"), null, null, admin);

		// An administrator makes it one of the workspace's top-level folders, which can still hold documents
		Folder workspace = FolderDAO.get().findById(matter.getFolderId());
		FolderDAO.get().move(FolderDAO.get().findById(sent.getId()), workspace,
				new HealdanFixtures().folderHistory(admin));

		SentEmailFolder moved = service().read().sentFolder();
		assertEquals(SentEmailCopies.READY, moved.state());
		assertEquals("Sent Email", moved.path());
	}

	@Test
	public void testAFolderStoredElsewhereIsMisplaced() throws Exception {
		sentFolder();

		// As LogicalDOC's own screen could store them: the matter's own folder, and a Store
		config().setProperty("default.smtp.save.folderId", Long.toString(matter.getFolderId()));
		SentEmailFolder top = service().read().sentFolder();
		assertEquals(SentEmailCopies.MISPLACED, top.state());
		assertEquals(List.of(), top.readers());

		config().setProperty("default.smtp.save.folderId", Long.toString(store.getId()));
		assertEquals(new SentEmailFolder(store.getId(), "Firm", SentEmailCopies.MISPLACED, "Firm", null, List.of()),
				service().read().sentFolder());
	}

	// A matter's workspace in a Store with no matter record, as data from before Healdan may hold: copies are kept in
	// its folders, and the page reads one without who can open it, as Who Can Use This Folder takes no such folder,
	// rather than fail to load
	@Test
	public void testAFolderInAWorkspaceWithNoMatterRecordIsReadWithoutItsReaders() throws Exception {
		sentFolder();
		new JdbcTemplate(Context.get(DataSource.class)).update("delete from hd_matter where ld_id = ?", matter.getId());
		config().setProperty("default.smtp.save.folderId", Long.toString(sent.getId()));

		assertEquals(new SentEmailFolder(sent.getId(), "Sent Email", SentEmailCopies.READY, "Sent Email", null,
				List.of()), service().read().sentFolder());
	}

	// LogicalDOC's sender follows an alias to the folder it points to, so the page does too, while the folder is live
	// and once it isn't: an alias left live (LogicalDOC trashes the aliases with their folder, but older data may hold
	// one) reads as its folder in the Trash, under the folder's name, and as missing once it's removed from the Trash
	@Test
	public void testAnAliasIsReadAsTheFolderItPointsTo() throws Exception {
		sentFolder();
		Folder administration = FolderDAO.get().findById(sent.getParentId());
		Folder alias = new HealdanFixtures().legacyAlias(administration, "Sent Mail", sent);
		config().setProperty("default.smtp.save.folderId", Long.toString(alias.getId()));

		SentEmailFolder followed = service().read().sentFolder();
		assertEquals(alias.getId(), followed.id());
		assertEquals("Sent Email", followed.name());
		assertEquals(SentEmailCopies.READY, followed.state());
		assertEquals("Administration" + SentEmailCopies.PATH_JOIN + "Sent Email", followed.path());
		assertTrue(followed.readers().toString(),
				followed.readers().contains(new SentEmailFolder.Reader("Partners", false)));

		JdbcTemplate jdbc = new JdbcTemplate(Context.get(DataSource.class));
		jdbc.update("update ld_folder set ld_deleted = 1 where ld_id = ?", sent.getId());
		Context.get(CacheEvictor.class).evictFolders(List.of(sent.getId()));
		assertEquals(new SentEmailFolder(alias.getId(), "Sent Email", SentEmailCopies.DELETED, "Sent Email", null,
				List.of()), service().read().sentFolder());

		jdbc.update("update ld_folder set ld_deleted = 2 where ld_id = ?", sent.getId());
		Context.get(CacheEvictor.class).evictFolders(List.of(sent.getId()));
		assertEquals(new SentEmailFolder(alias.getId(), "", SentEmailCopies.MISSING, "", null, List.of()),
				service().read().sentFolder());
	}

	@Test
	public void testLogicalDocsSenderKeepsACopyOfEachEmailInTheSubfolders() throws Exception {
		sentFolder();
		service().save(keeping(sent.getId(), "month"), null, null, admin);
		// Nothing goes to a mail server, but the copy is kept as when one took it
		config().setProperty("smtp.nosend", "true");

		// The month taken before and after the sending, so a run across a month's end still names one of them
		Date before = new Date();
		new EMailSender(Tenant.DEFAULT_ID).send(email("Quarterly reminder", true));
		new EMailSender(Tenant.DEFAULT_ID).send(email("Your new password", false));
		Date after = new Date();

		JdbcTemplate jdbc = new JdbcTemplate(Context.get(DataSource.class));
		List<Long> folders = jdbc.queryForList(
				"select ld_folderid from ld_document where ld_deleted = 0 and ld_filename = 'Quarterly reminder.eml'",
				Long.class);
		assertEquals(1, folders.size());
		String path = FolderDAO.get().computePathExtended(folders.get(0));
		String sentPath = "/Firm/" + FolderDAO.get().findById(matter.getFolderId()).getName()
				+ "/Administration/Sent Email/";
		SimpleDateFormat month = new SimpleDateFormat("yyyy/MM");
		assertTrue(path, path.endsWith(sentPath + month.format(before)) || path.endsWith(sentPath + month.format(after)));
		// An email marked not to be kept, as the password emails are, leaves none
		assertEquals(Integer.valueOf(0), jdbc.queryForObject(
				"select count(*) from ld_document where ld_filename like 'Your new password%'", Integer.class));
	}

	private static EMail email(String subject, boolean kept) {
		EMail email = new EMail();
		email.setTenantId(Tenant.DEFAULT_ID);
		email.setAuthor("SYSTEM");
		email.setSubject(subject);
		email.setMessageText("Hello");
		email.setHistoricyze(kept);
		Recipient recipient = new Recipient();
		recipient.setAddress("clerk@firm.example");
		recipient.setMode(Recipient.Mode.TO);
		email.getRecipients().add(recipient);
		return email;
	}
}
