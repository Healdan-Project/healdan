// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.settings;

import java.time.Duration;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.concurrent.atomic.AtomicReference;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.logicaldoc.core.PersistenceException;
import com.logicaldoc.core.communication.EMailSender;
import com.logicaldoc.core.security.Tenant;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.healdan.HealdanRuleException;
import com.logicaldoc.healdan.admin.AdminEvent.Change;
import com.logicaldoc.healdan.admin.FieldRefusal;
import com.logicaldoc.healdan.admin.UrlCredentials;
import com.logicaldoc.healdan.setting.SettingRules;
import com.logicaldoc.healdan.setting.SettingRules.Problem;
import com.logicaldoc.healdan.signin.OutgoingEmail;
import com.logicaldoc.healdan.util.StorableText;
import com.logicaldoc.healdan.util.Texts;
import com.logicaldoc.util.spring.Context;

import jakarta.mail.internet.AddressException;
import jakarta.mail.internet.InternetAddress;

/**
 * Settings &gt; Email (Admin app Stage 2 spec section 7.6): LogicalDOC's outgoing mail server, the default tenant's
 * {@code smtp.*} keys in {@code context.properties} (through {@link LogicalDocSettings}), which LogicalDOC's
 * {@code EMailSender} and Healdan's {@link OutgoingEmail} read, and Send Test Email, through {@link OutgoingEmail}.
 * Whether outgoing email is set up is {@link OutgoingEmail#isSetUp()}'s.
 * <p>
 * The mail server's password and Microsoft 365's client secret are write-only (spec section 6.2, Review Focus 3): no
 * read gives them, a save takes them apart from the page's values and keeps the stored one for null or empty, the
 * record says only that one changed ({@link Change#secret()}), and no refusal, log line or test answer holds one. A
 * save collects every field's refusal before it throws. The folder a copy of each email sent is kept in and its
 * subfolders ({@code smtp.save.folderId}, {@code smtp.save.foldering}; issue #373) are read and checked through
 * {@link SentEmailCopies}. LogicalDOC's keys the page doesn't show ({@code smtp.authEncrypted}, and
 * {@code smtp.userasfrom}, which the owner chose not to offer, as only the Classic Interface sends as a person) keep
 * their values.
 */
@Service
public class EmailSettingsService {

	/** The page's name, the record's target name */
	public static final String PAGE = "Email";

	/** {@code smtp} or {@code smtpmicrosoft365} */
	public static final String PROTOCOL = Tenant.DEFAULT_NAME + ".smtp.protocol";

	public static final String HOST = Tenant.DEFAULT_NAME + ".smtp.host";

	public static final String PORT = Tenant.DEFAULT_NAME + ".smtp.port";

	/** 0 none, 1 STARTTLS, 2 TLS (STARTTLS required), 3 SSL */
	public static final String SECURITY = Tenant.DEFAULT_NAME + ".smtp.connectionSecurity";

	public static final String USERNAME = Tenant.DEFAULT_NAME + ".smtp.username";

	/** A secret */
	public static final String PASSWORD = Tenant.DEFAULT_NAME + ".smtp.password";

	/** The From address */
	public static final String SENDER = Tenant.DEFAULT_NAME + ".smtp.sender";

	public static final String CLIENT_ID = Tenant.DEFAULT_NAME + ".smtp.clientId";

	/** A secret */
	public static final String CLIENT_SECRET = Tenant.DEFAULT_NAME + ".smtp.clientSecret";

	public static final String CLIENT_TENANT = Tenant.DEFAULT_NAME + ".smtp.clientTenant";

	/** The page's kinds */
	public static final String SMTP = "smtp";

	public static final String MICROSOFT_365 = "microsoft365";

	/** The page's securities, in LogicalDOC's numbering (its {@code EMailSender.SECURITY_*}) */
	public static final List<String> SECURITIES = List.of("none", "starttls", "tls", "ssl");

	/** The test email's subject */
	static final String TEST_SUBJECT = "Healdan's test email";

	/** How long Send Test Email waits for the mail server */
	static final Duration TEST_WAIT = Duration.ofSeconds(30);

	/** What Send Test Email says when the mail server didn't answer in {@link #TEST_WAIT} */
	static final String TIMED_OUT = "The mail server didn't answer within %d seconds. Check the server, port and "
			.formatted(TEST_WAIT.toSeconds()) + "security.";

	/** What Send Test Email says while the last test given up on is still waiting for the mail server */
	static final String STILL_WAITING = "The last test email is still waiting for the mail server, so no other was "
			+ "sent. Check the server, port and security, and try again once it has ended.";

	/** The sending thread's name */
	static final String TEST_THREAD = "healdan-test-email";

	/** A secret this short is hidden only where it stands alone, as within words it can't be told from them */
	static final int SHORT_SECRET = 4;

	/** How long a test email is waited for: {@link #TEST_WAIT}, which a test shortens */
	static volatile Duration testWait = TEST_WAIT;

	/** The longest mail server address */
	static final int MAX_HOST_LENGTH = 255;

	/** The longest answer a test gives back */
	static final int MAX_ANSWER_LENGTH = 1000;

	/**
	 * A tenant as Microsoft names one, its ID or a domain: it goes into the path of Microsoft's token address as it is,
	 * so nothing else is taken for Microsoft 365. An SMTP save leaves the stored one as it is, whatever it holds
	 */
	static final Pattern TENANT = Pattern.compile("[A-Za-z0-9.-]+");

	/** What stands for a secret found in a mail server's answer */
	static final String HIDDEN = "[hidden]";

	private static final Logger log = LoggerFactory.getLogger(EmailSettingsService.class);

	private final SettingsSave saver;

	private final SentEmailCopies copies;

	/** The last test's sending: one at a time, as a sending given up on may never end (LogicalDOC sets no time limit) */
	private final AtomicReference<CompletableFuture<Void>> lastTest = new AtomicReference<>();

	@Autowired
	public EmailSettingsService(SettingsSave saver, SentEmailCopies copies) {
		this.saver = saver;
		this.copies = copies;
	}

	/**
	 * @return the bean in the application context
	 */
	public static EmailSettingsService get() {
		return Context.get(EmailSettingsService.class);
	}

	/**
	 * @return the settings as stored now, with no secret, only whether each is set, and the folder copies of sent email
	 *         are kept in as it is now
	 * @throws PersistenceException error at data layer, reading that folder
	 */
	public EmailSettings read() throws PersistenceException {
		EmailSettings mail = mail();
		Long folderId = SentEmailCopies.storedFolderId();
		return new EmailSettings(mail.kind(), mail.host(), mail.port(), mail.security(), mail.username(),
				mail.hasPassword(), mail.sender(), mail.clientId(), mail.hasClientSecret(), mail.clientTenant(),
				mail.setUp(), folderId, folderId == null ? null : copies.folder(folderId),
				SentEmailCopies.storedFoldering());
	}

	/** @return the mail server's settings and the From address as stored now, with no secret */
	private static EmailSettings mail() {
		int security = LogicalDocSettings.getInt(SECURITY, EMailSender.SECURITY_NONE);
		return new EmailSettings(
				EMailSender.PROTOCOL_SMTP_MICROSOFT365.equalsIgnoreCase(text(PROTOCOL)) ? MICROSOFT_365 : SMTP,
				text(HOST), LogicalDocSettings.getInt(PORT, 25),
				security >= 0 && security < SECURITIES.size() ? SECURITIES.get(security) : SECURITIES.get(0),
				text(USERNAME), StringUtils.isNotEmpty(LogicalDocSettings.get(PASSWORD)), text(SENDER),
				text(CLIENT_ID), StringUtils.isNotEmpty(LogicalDocSettings.get(CLIENT_SECRET)), text(CLIENT_TENANT),
				OutgoingEmail.isSetUp());
	}

	/**
	 * Saves the page, all or none, and has LogicalDOC's own sender ({@code EMailSender}'s bean, which its new-device
	 * and sign-in throttle emails use) read the settings again, as LogicalDOC's own save does. The page's
	 * {@code hasPassword}, {@code hasClientSecret}, {@code setUp} and {@code sentFolder} are ignored; text fields are
	 * stripped. A {@code sentFolderId} null or below 1 keeps no copy of sent email; one other than the stored one must
	 * be a folder that can hold copies ({@link SentEmailCopies#refusal}), checked once every field has passed, and the
	 * stored one is taken unchecked, so the page saves while its folder is in the Trash. A {@code sentFoldering} null or
	 * blank keeps the stored one. A save that changes nothing isn't recorded.
	 *
	 * @param page the page's values
	 * @param password the mail server's new password; null or empty keeps the stored one
	 * @param clientSecret Microsoft 365's new client secret; null or empty keeps the stored one
	 * @param actor who saves
	 * @throws FieldRefusal naming every field refused, never quoting a secret; nothing is written
	 * @throws HealdanRuleException with {@link SentEmailCopies#refusal}'s sentence, for a new {@code sentFolderId} that
	 *         names no folder, or one that can't hold copies; nothing is written
	 * @throws SettingsSave.NotSaved if {@code context.properties} couldn't be written; nothing is changed
	 * @throws PersistenceException error at data layer
	 */
	public void save(EmailSettings page, String password, String clientSecret, User actor)
			throws PersistenceException {
		Objects.requireNonNull(page, "page");
		Objects.requireNonNull(actor, "actor");
		String kind = StringUtils.strip(page.kind());
		boolean microsoft = MICROSOFT_365.equals(kind);
		String host = StringUtils.strip(StringUtils.defaultString(page.host()));
		String security = StringUtils.strip(page.security());
		String username = StringUtils.strip(StringUtils.defaultString(page.username()));
		String sender = StringUtils.strip(StringUtils.defaultString(page.sender()));
		String clientId = StringUtils.strip(StringUtils.defaultString(page.clientId()));
		String clientTenant = StringUtils.strip(StringUtils.defaultString(page.clientTenant()));
		boolean newPassword = StringUtils.isNotEmpty(password);
		boolean newSecret = StringUtils.isNotEmpty(clientSecret);
		Long storedFolderId = SentEmailCopies.storedFolderId();
		Long folderId = page.sentFolderId() == null || page.sentFolderId() < 1 ? null : page.sentFolderId();
		String foldering = StringUtils.isBlank(page.sentFoldering()) ? SentEmailCopies.storedFoldering()
				: StringUtils.strip(page.sentFoldering());

		List<FieldRefusal.Field> refused = new ArrayList<>();
		if (!SMTP.equals(kind) && !microsoft)
			refused.add(new FieldRefusal.Field("kind",
					StringUtils.isEmpty(kind) ? FieldRefusal.REQUIRED : FieldRefusal.INVALID,
					"Choose SMTP or Microsoft 365."));
		host(refused, host);
		if (page.port() < 1 || page.port() > 65535)
			refused.add(new FieldRefusal.Field("port", FieldRefusal.OUT_OF_RANGE,
					"The port must be between 1 and 65535."));
		// A null is refused as left out: List.of's contains throws on one
		if (security == null || !SECURITIES.contains(security))
			refused.add(new FieldRefusal.Field("security",
					StringUtils.isEmpty(security) ? FieldRefusal.REQUIRED : FieldRefusal.INVALID,
					"Choose None, STARTTLS, TLS or SSL for the security."));
		if (!plain(username))
			refused.add(new FieldRefusal.Field("username", FieldRefusal.INVALID,
					"The username cannot contain line breaks or other control characters."));
		else if (microsoft && username.isEmpty())
			refused.add(new FieldRefusal.Field("username", FieldRefusal.REQUIRED,
					"Microsoft 365 needs the username of the mailbox Healdan sends from."));
		if (newPassword && !plain(password))
			refused.add(new FieldRefusal.Field("password", FieldRefusal.INVALID,
					"The password cannot contain control characters or %s.".formatted(StorableText.CANT_KEEP)));
		sender(refused, sender);
		if (!plain(clientId))
			refused.add(new FieldRefusal.Field("clientId", FieldRefusal.INVALID,
					"The client ID cannot contain line breaks or other control characters."));
		else if (microsoft && clientId.isEmpty())
			refused.add(new FieldRefusal.Field("clientId", FieldRefusal.REQUIRED,
					"Microsoft 365 needs the client ID of the app registered for Healdan."));
		if (newSecret && !plain(clientSecret))
			refused.add(new FieldRefusal.Field("clientSecret", FieldRefusal.INVALID,
					"The client secret cannot contain control characters or %s.".formatted(StorableText.CANT_KEEP)));
		else if (microsoft && !newSecret && StringUtils.isEmpty(LogicalDocSettings.get(CLIENT_SECRET)))
			refused.add(new FieldRefusal.Field("clientSecret", FieldRefusal.REQUIRED,
					"Microsoft 365 needs the client secret of the app registered for Healdan."));
		if (!plain(clientTenant))
			refused.add(new FieldRefusal.Field("clientTenant", FieldRefusal.INVALID,
					"The tenant cannot contain line breaks or other control characters."));
		else if (microsoft && clientTenant.isEmpty())
			refused.add(new FieldRefusal.Field("clientTenant", FieldRefusal.REQUIRED,
					"Microsoft 365 needs the tenant the app is registered in."));
		// Microsoft 365's alone: SMTP sends back the tenant stored, which LogicalDOC's own screen may have written
		else if (microsoft && !TENANT.matcher(clientTenant).matches())
			refused.add(new FieldRefusal.Field("clientTenant", FieldRefusal.INVALID,
					("'%s' isn't a tenant. Write its ID or its domain, such as contoso.onmicrosoft.com, with only "
							+ "letters, digits, dots and hyphens.").formatted(clientTenant)));
		// What LogicalDOC's settings file would give back as something else, for a field with no refusal yet
		fileText(refused, "host", HOST, host, "The mail server's address");
		fileText(refused, "username", USERNAME, username, "The username");
		if (newPassword)
			fileText(refused, "password", PASSWORD, password, "The password");
		fileText(refused, "sender", SENDER, sender, "The From address");
		fileText(refused, "clientId", CLIENT_ID, clientId, "The client ID");
		if (newSecret)
			fileText(refused, "clientSecret", CLIENT_SECRET, clientSecret, "The client secret");
		fileText(refused, "clientTenant", CLIENT_TENANT, clientTenant, "The tenant");
		if (!SentEmailCopies.FOLDERINGS.contains(foldering))
			refused.add(new FieldRefusal.Field("sentFoldering", FieldRefusal.INVALID,
					"Choose None, Year, Month or Day for the subfolders copies are filed into."));
		if (!refused.isEmpty())
			throw new FieldRefusal(refused);
		/*
		 * The filing rule's refusal, and a folder that's gone, after every field's, as the admin API answers a rule and
		 * an id that names nothing. The stored folder is taken as it is: the page saves while it's in the Trash, which
		 * it says
		 */
		if (folderId != null && !folderId.equals(storedFolderId)) {
			String why = copies.refusal(folderId);
			if (why != null)
				throw new HealdanRuleException(why);
		}

		EmailSettings wanted = new EmailSettings(kind, host, page.port(), security, username, false, sender,
				clientId, false, clientTenant, false);
		Map<String, String> ld = new LinkedHashMap<>();
		ld.put(PROTOCOL, microsoft ? EMailSender.PROTOCOL_SMTP_MICROSOFT365 : EMailSender.PROTOCOL_SMTP);
		ld.put(HOST, host);
		ld.put(PORT, Integer.toString(page.port()));
		ld.put(SECURITY, Integer.toString(SECURITIES.indexOf(security)));
		ld.put(USERNAME, username);
		if (newPassword)
			ld.put(PASSWORD, password);
		ld.put(SENDER, sender);
		ld.put(CLIENT_ID, clientId);
		if (newSecret)
			ld.put(CLIENT_SECRET, clientSecret);
		ld.put(CLIENT_TENANT, clientTenant);
		ld.put(SentEmailCopies.FOLDER, folderId == null ? "" : Long.toString(folderId));
		ld.put(SentEmailCopies.FOLDERING, Integer.toString(SentEmailCopies.FOLDERINGS.indexOf(foldering)));
		saver.save(PAGE, Map.of(), ld, () -> {
			Map<String, Change> changes = changes(mail(), wanted);
			Long before = SentEmailCopies.storedFolderId();
			if (!Objects.equals(before, folderId))
				changes.put("sentFolder", new Change(place(before), place(folderId)));
			changed(changes, "sentFoldering", SentEmailCopies.storedFoldering(), foldering);
			if (newPassword && !password.equals(LogicalDocSettings.get(PASSWORD)))
				changes.put("password", Change.secret());
			if (newSecret && !clientSecret.equals(LogicalDocSettings.get(CLIENT_SECRET)))
				changes.put("clientSecret", Change.secret());
			return changes;
		}, actor);
		SentEmailCopies.changed();
		refreshSender();
	}

	/**
	 * Send Test Email: sends a plain email to the administrator's own address through {@link OutgoingEmail}, with the
	 * settings saved now, and says what became of it. It isn't recorded. The sending is waited for
	 * {@link #TEST_WAIT} at most, as LogicalDOC gives the mail server no time limit; after that the page is told so
	 * ({@link #TIMED_OUT}), and the sending's thread is interrupted, which ends a sending blocked on the mail server's
	 * socket; one that goes on all the same ends alone, and only the log hears of it. Until it ends, no other test is
	 * sent ({@link #STILL_WAITING}).
	 *
	 * @param actor the administrator, with the email address as stored now
	 * @return where it went, and the mail server's refusal as text if it didn't take it, or {@link #TIMED_OUT}, or
	 *         {@link #STILL_WAITING}
	 * @throws EmailNotSetUp if outgoing email isn't set up ({@link OutgoingEmail#isSetUp()}); nothing is sent
	 * @throws HealdanRuleException if the administrator has no email address; nothing is sent
	 */
	public TestEmailResult test(User actor) throws HealdanRuleException {
		Objects.requireNonNull(actor, "actor");
		String text = "This is a test email from Healdan, sent from Settings > Email by " + actor.getUsername()
				+ ". It reached you, so Healdan can send email.";
		return test(actor, () -> OutgoingEmail.sendText(actor, TEST_SUBJECT, text));
	}

	/** The sending of a test email, on the thread {@link #test(User, TestSending)} gives it */
	@FunctionalInterface
	public interface TestSending {
		void send() throws Exception;
	}

	/**
	 * {@link #test(User)} with another email: Settings &gt; Email &gt; Messages' Send Me a Test sends a message's
	 * preview through it, so both wait, give up and answer alike, and one test at a time is in flight between them.
	 *
	 * @param actor the administrator, with the email address as stored now
	 * @param work sends the email to the administrator through {@link OutgoingEmail}
	 * @return as {@link #test(User)}
	 * @throws EmailNotSetUp if outgoing email isn't set up; nothing is sent
	 * @throws HealdanRuleException if the administrator has no email address; nothing is sent
	 */
	public TestEmailResult test(User actor, TestSending work) throws HealdanRuleException {
		Objects.requireNonNull(actor, "actor");
		Objects.requireNonNull(work, "work");
		if (!OutgoingEmail.isSetUp())
			throw new EmailNotSetUp();
		String to = StringUtils.strip(actor.getEmail());
		if (StringUtils.isEmpty(to))
			throw new HealdanRuleException("Your account has no email address, so the test email has nowhere to go. "
					+ "Give your account one first.");
		long account = actor.getId();
		/*
		 * On a thread of its own, waited for a while: LogicalDOC sets JavaMail no time limit, so a server that never
		 * answers (the wrong security for the port, or a firewall that drops the connection) would hold the request
		 * for good. The thread opens no transaction of its own while it waits, and one given up on is interrupted, then
		 * ends alone, logging as a refused test does. One at a time: while the last one given up on still waits, no other
		 * starts, so presses against a server that never answers don't pile up threads and connections.
		 */
		CompletableFuture<Void> sending = new CompletableFuture<>();
		CompletableFuture<Void> last = lastTest.get();
		if ((last != null && !last.isDone()) || !lastTest.compareAndSet(last, sending))
			return new TestEmailResult(to, false, STILL_WAITING);
		Thread worker = Thread.ofVirtual().name(TEST_THREAD).start(() -> {
			try {
				work.send();
				sending.complete(null);
			} catch (Throwable e) {
				sending.completeExceptionally(e);
			}
		});
		Duration wait = testWait;
		try {
			sending.get(wait.toMillis(), TimeUnit.MILLISECONDS);
			return new TestEmailResult(to, true, null);
		} catch (TimeoutException e) {
			log.info("A test email the account {} asked for had no answer from the mail server within {} ms", account,
					wait.toMillis());
			/*
			 * Interrupted, so a sending blocked reading from a mail server that accepted the connection and never
			 * answers ends: on a virtual thread, an interrupt closes the socket a blocking read waits on. One stuck
			 * where an interrupt doesn't reach goes on alone, and holds the next test until it ends.
			 */
			if (!sending.isDone())
				worker.interrupt();
			sending.whenComplete((sent, failure) -> {
				if (failure != null)
					log.info("A test email the account {} asked for, given up on, wasn't taken: {}", account,
							Texts.causes(failure));
			});
			return new TestEmailResult(to, false, TIMED_OUT);
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			return new TestEmailResult(to, false, TIMED_OUT);
		} catch (ExecutionException e) {
			Throwable failure = e.getCause() == null ? e : e.getCause();
			/*
			 * Never the exception itself, at any level: a mail server's answer can quote a secret, which only the
			 * scrubbed answer leaves out
			 */
			String answer = answer(failure);
			log.info("A test email the account {} asked for wasn't taken: {}", account, Texts.causes(failure));
			log.debug("The mail server's answer to the test email: {}", answer);
			return new TestEmailResult(to, false, answer);
		}
	}

	/** @return what the sending's failure says, every cause's message once, with no stored secret in it */
	static String answer(Throwable failure) {
		Set<String> messages = new LinkedHashSet<>();
		for (Throwable cause = failure; cause != null && messages.size() < 10; cause = cause.getCause()) {
			String message = StringUtils.strip(cause.getMessage());
			if (StringUtils.isNotEmpty(message))
				messages.add(message);
			if (cause.getCause() == cause)
				break;
		}
		String answer = String.join("; ", messages);
		for (String secret : List.of(StringUtils.defaultString(LogicalDocSettings.get(PASSWORD)),
				StringUtils.defaultString(LogicalDocSettings.get(CLIENT_SECRET))))
			if (secret.length() >= SHORT_SECRET)
				answer = answer.replace(secret, HIDDEN);
			else if (!secret.isEmpty())
				// Only where it stands alone: a letter or two inside words would hide the words
				answer = answer.replaceAll("(?<![\\p{L}\\p{N}])" + Pattern.quote(secret) + "(?![\\p{L}\\p{N}])",
						Matcher.quoteReplacement(HIDDEN));
		answer = StorableText.cut(StorableText.clean(UrlCredentials.cut(answer)), MAX_ANSWER_LENGTH);
		if (answer.isBlank())
			return "The mail server didn't take the email, and gave no reason (%s)."
					.formatted(failure.getClass().getSimpleName());
		return answer;
	}

	/** Has the bean LogicalDOC sends its own emails with read the settings again, as its own save does */
	private static void refreshSender() {
		try {
			EMailSender.get().setTenant(Tenant.DEFAULT_ID);
		} catch (RuntimeException e) {
			log.warn("LogicalDOC's own sender didn't take the new email settings until a restart: {}",
					Texts.causes(e));
		}
	}

	/**
	 * @return a folder for the record, where it is now: its matter's number and name, then the folders below the
	 *         matter's own; its name alone elsewhere; its id where it can't be read; empty for none
	 */
	private String place(Long folderId) {
		if (folderId == null)
			return "";
		try {
			// Without who can open it, which the record doesn't hold
			SentEmailFolder folder = copies.folder(folderId, false);
			if (folder.matter() != null)
				return "%s %s%s%s".formatted(folder.matter().number(), folder.matter().name(), SentEmailCopies.PATH_JOIN,
						folder.path());
			return StringUtils.isNotEmpty(folder.path()) ? folder.path() : "Folder " + folderId;
		} catch (PersistenceException e) {
			log.warn("The record of an Email save names folder {} by its id, as it couldn't be read: {}", folderId,
					Texts.causes(e));
			return "Folder " + folderId;
		}
	}

	private static void host(List<FieldRefusal.Field> refused, String host) {
		if (host.isEmpty())
			refused.add(new FieldRefusal.Field("host", FieldRefusal.REQUIRED, "Enter the mail server's address."));
		else if (!StorableText.holds(host))
			refused.add(new FieldRefusal.Field("host", FieldRefusal.INVALID,
					"The mail server's address cannot contain %s.".formatted(StorableText.CANT_KEEP)));
		else if (host.length() > MAX_HOST_LENGTH)
			refused.add(new FieldRefusal.Field("host", FieldRefusal.TOO_LONG,
					"The mail server's address cannot be longer than %d characters.".formatted(MAX_HOST_LENGTH)));
		else if (host.chars().anyMatch(c -> Character.isWhitespace(c) || Character.isISOControl(c)))
			refused.add(new FieldRefusal.Field("host", FieldRefusal.INVALID,
					"'%s' isn't a server's address. Write it as smtp.example.com, with no spaces."
							.formatted(printable(host))));
	}

	private static void sender(List<FieldRefusal.Field> refused, String sender) {
		if (sender.isEmpty()) {
			refused.add(new FieldRefusal.Field("sender", FieldRefusal.REQUIRED, "Enter the From address."));
			return;
		}
		if (!plain(sender)) {
			refused.add(new FieldRefusal.Field("sender", FieldRefusal.INVALID,
					"The From address isn't an email address. Write it as name@example.com."));
			return;
		}
		if (!address(sender))
			refused.add(new FieldRefusal.Field("sender", FieldRefusal.INVALID,
					"'%s' isn't an email address. Write it as name@example.com.".formatted(sender)));
	}

	/**
	 * Refuses text LogicalDOC's settings file would give back as something else ({@link SettingRules#fileText}),
	 * unless the field is refused already, or holds what's stored, which the save leaves as it is in the file
	 */
	private static void fileText(List<FieldRefusal.Field> refused, String field, String key, String text,
			String what) {
		if (refused.stream().anyMatch(f -> f.name().equals(field)) || text.equals(text(key))
				|| text.equals(LogicalDocSettings.get(key)))
			return;
		Problem problem = SettingRules.fileText(text, what);
		if (problem != null)
			refused.add(new FieldRefusal.Field(field, problem.code(), problem.message()));
	}

	/** @return true if the text is one plain email address, with no name around it */
	private static boolean address(String text) {
		try {
			InternetAddress address = new InternetAddress(text, true);
			address.validate();
			return text.equals(address.getAddress()) && address.getPersonal() == null;
		} catch (AddressException e) {
			return false;
		}
	}

	/** @return true if the text Healdan can keep has no line break or other control character */
	private static boolean plain(String text) {
		return StorableText.holds(text) && text.chars().noneMatch(Character::isISOControl);
	}

	/** @return the text with each control character as a space, to quote it */
	private static String printable(String text) {
		StringBuilder printable = new StringBuilder();
		text.codePoints().forEach(c -> printable.appendCodePoint(Character.isISOControl(c) ? ' ' : c));
		return printable.toString();
	}

	/** @return a value as stored, stripped, empty for none */
	private static String text(String key) {
		return StringUtils.strip(StringUtils.defaultString(LogicalDocSettings.get(key)));
	}

	/** @return the fields that differ, by the page's names, but the secrets, which the save adds */
	private static Map<String, Change> changes(EmailSettings before, EmailSettings after) {
		Map<String, Change> changes = new LinkedHashMap<>();
		changed(changes, "kind", before.kind(), after.kind());
		changed(changes, "host", before.host(), after.host());
		changed(changes, "port", Integer.toString(before.port()), Integer.toString(after.port()));
		changed(changes, "security", before.security(), after.security());
		changed(changes, "username", before.username(), after.username());
		changed(changes, "sender", before.sender(), after.sender());
		changed(changes, "clientId", before.clientId(), after.clientId());
		changed(changes, "clientTenant", before.clientTenant(), after.clientTenant());
		return changes;
	}

	private static void changed(Map<String, Change> changes, String field, String before, String after) {
		if (!Objects.equals(before, after))
			changes.put(field, new Change(before, after));
	}
}
