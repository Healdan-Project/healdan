// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.messages;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.logicaldoc.core.PersistenceException;
import com.logicaldoc.core.automation.Automation;
import com.logicaldoc.core.automation.AutomationException;
import com.logicaldoc.core.communication.MessageTemplate;
import com.logicaldoc.core.communication.MessageTemplateDAO;
import com.logicaldoc.core.security.Tenant;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.healdan.HealdanRuleException;
import com.logicaldoc.healdan.admin.AdminArea;
import com.logicaldoc.healdan.admin.AdminEvent;
import com.logicaldoc.healdan.admin.AdminEvent.Change;
import com.logicaldoc.healdan.admin.AdminEvents;
import com.logicaldoc.healdan.admin.FieldRefusal;
import com.logicaldoc.healdan.admin.messages.EmailMessage.Preview;
import com.logicaldoc.healdan.admin.messages.EmailMessage.Summary;
import com.logicaldoc.healdan.admin.people.UserForm;
import com.logicaldoc.healdan.admin.settings.EmailSettingsService;
import com.logicaldoc.healdan.admin.settings.TestEmailResult;
import com.logicaldoc.healdan.signin.OutgoingEmail;
import com.logicaldoc.healdan.util.Transactions;
import com.logicaldoc.util.LocaleUtil;
import com.logicaldoc.util.spring.Context;

/**
 * Settings &gt; Email &gt; Messages (issue #373): the subject and body of each email Healdan still sends from one of
 * LogicalDOC's message templates ({@link EmailMessageKind}), kept in the template's English row of the default tenant
 * ({@code ld_messagetemplate}), where every sender reads it at each email. A change needs no restart.
 * <p>
 * Text is kept, previewed or sent only once {@link MessageText} has passed it and a message was made from it with the
 * message's sample values, so nothing typed here reaches LogicalDOC's automation tools. A row whose text was written
 * elsewhere (the Classic Interface) and doesn't pass is shown as it is, with why and no preview; LogicalDOC still
 * sends from it until it is saved or restored here.
 * <p>
 * A message can also have text in other languages (issue #404), each in a row of its own, which a sender takes first
 * for a person of that language: each is read, saved, previewed and tested as the English one, and removed where the
 * English one is restored, as no message ships with any.
 * <p>
 * A save and a restore are recorded in the Settings area ({@link #CHANGED}, {@link #RESTORED}), aimed at the message
 * by its title, with the subject and the body before and after. A preview and a test aren't recorded.
 */
@Service
public class EmailMessages {

	/** The record's actions */
	static final String CHANGED = "email-message.changed";

	static final String RESTORED = "email-message.restored";

	static final String LANGUAGE_REMOVED = "email-message.language-removed";

	/** The record's target kind; the target's name is the message's title */
	static final String TARGET_KIND = "email-message";

	/** The fields a refusal names */
	static final String SUBJECT = "subject";

	static final String BODY = "body";

	static final String NOT_MADE = "Healdan couldn't make a message from this text.";

	/** The language of the row the page keeps, which every sender falls back to */
	public static final String LANGUAGE = "en";

	private static final Logger log = LoggerFactory.getLogger(EmailMessages.class);

	private final AdminEvents events;

	private final TransactionTemplate transactions;

	/** One change at a time */
	private final Object lock = new Object();

	@Autowired
	public EmailMessages(AdminEvents events, PlatformTransactionManager transactionManager) {
		this.events = events;
		this.transactions = new TransactionTemplate(transactionManager);
	}

	/**
	 * @return the bean in the application context
	 */
	public static EmailMessages get() {
		return Context.get(EmailMessages.class);
	}

	/** A subject and a body, as stored or as checked */
	private record Text(String subject, String body) {

		boolean same(Text other) {
			return subject.equals(other.subject) && body.equals(other.body);
		}
	}

	/**
	 * @return every message, in the page's order
	 * @throws PersistenceException error at data layer
	 */
	public List<Summary> list() throws PersistenceException {
		List<Summary> messages = new ArrayList<>();
		for (EmailMessageKind kind : EmailMessageKind.values())
			messages.add(new Summary(kind.key(), kind.title(), kind.sentWhen(),
					!stored(kind, LANGUAGE).same(shipped(kind)) || rows(kind).size() > 1));
		return messages;
	}

	/**
	 * @param kind the message
	 * @return the message's English text as stored
	 * @throws PersistenceException error at data layer
	 */
	public EmailMessage read(EmailMessageKind kind) throws PersistenceException {
		return read(kind, LANGUAGE);
	}

	/**
	 * @param kind the message
	 * @param language one of the message's languages ({@link #hasLanguage})
	 * @return the message's text in it as stored, with its preview, or with why Healdan wouldn't keep its text; the
	 *         English text when it has none in that language
	 * @throws PersistenceException error at data layer
	 */
	public EmailMessage read(EmailMessageKind kind, String language) throws PersistenceException {
		Objects.requireNonNull(kind, "kind");
		List<EmailMessage.Language> languages = languages(kind);
		boolean english = LANGUAGE.equals(language);
		boolean stored = row(kind, language) != null;
		Text text = stored(kind, stored ? language : LANGUAGE);
		List<String> subjectProblems = new ArrayList<>(subjectProblems(kind, text.subject()));
		List<String> bodyProblems = new ArrayList<>(MessageText.problems(text.body(), kind.paths()));
		Preview preview = null;
		if (subjectProblems.isEmpty() && bodyProblems.isEmpty())
			try {
				preview = make(kind, language, text);
			} catch (FieldRefusal e) {
				for (FieldRefusal.Field field : e.fields())
					(SUBJECT.equals(field.name()) ? subjectProblems : bodyProblems).add(field.message());
			}
		return new EmailMessage(kind.key(), kind.title(), kind.sentWhen(), text.subject(), text.body(),
				english && !text.same(shipped(kind)),
				kind.allowed().stream().map(value -> new EmailMessage.Value(value.insert(), value.description()))
						.toList(),
				preview, List.copyOf(subjectProblems), List.copyOf(bodyProblems), language, stored, languages);
	}

	/**
	 * @param kind a message
	 * @param language a language's code
	 * @return whether the message can have text in it: English, a language the server offers people, or one the message
	 *         has text in already, though it's offered no more
	 * @throws PersistenceException error at data layer
	 */
	public boolean hasLanguage(EmailMessageKind kind, String language) throws PersistenceException {
		return languages(kind).stream().anyMatch(one -> one.code().equals(language));
	}

	private static List<EmailMessage.Language> languages(EmailMessageKind kind) throws PersistenceException {
		Set<String> stored = new HashSet<>();
		for (MessageTemplate row : rows(kind))
			stored.add(row.getLanguage());
		Set<String> codes = new HashSet<>(stored);
		UserForm.languages(Tenant.DEFAULT_ID).forEach(one -> codes.add(one.code()));
		codes.add(LANGUAGE);
		return codes.stream()
				.map(code -> new EmailMessage.Language(code, UserForm.language(code).name(), stored.contains(code)))
				.sorted(Comparator.comparing((EmailMessage.Language one) -> !LANGUAGE.equals(one.code()))
						.thenComparing(EmailMessage.Language::name).thenComparing(EmailMessage.Language::code))
				.toList();
	}

	/**
	 * Makes a message from text that isn't stored, with the message's sample values.
	 *
	 * @param kind the message
	 * @param language the language LogicalDOC's phrases and dates come out in
	 * @param subject the subject's text
	 * @param body the body's text
	 * @return the message made
	 * @throws FieldRefusal for text Healdan wouldn't keep ({@code subject}, {@code body}), as {@link #save} refuses it
	 */
	public Preview preview(EmailMessageKind kind, String language, String subject, String body)
			throws FieldRefusal {
		Objects.requireNonNull(kind, "kind");
		return make(kind, language, checked(kind, subject, body));
	}

	/** {@link #preview(EmailMessageKind, String, String, String)} of the English text */
	public Preview preview(EmailMessageKind kind, String subject, String body) throws FieldRefusal {
		return preview(kind, LANGUAGE, subject, body);
	}

	/**
	 * Keeps a message's text in a language, which is the first it has there when it had none. Text equal to the stored
	 * one changes and records nothing.
	 *
	 * @param kind the message
	 * @param language one of the message's languages ({@link #hasLanguage})
	 * @param subject the subject's text, stripped first: one line, {@link EmailMessageKind#MAX_SUBJECT} characters
	 *        at most
	 * @param body the body's text, HTML, its line ends made {@code \n}: {@link EmailMessageKind#MAX_BODY} characters
	 *        at most
	 * @param actor who saves
	 * @return the message as stored now
	 * @throws FieldRefusal for a subject or a body that is missing ({@code required}), too long ({@code too-long}),
	 *         holds what a message can't, or that no message could be made from ({@code invalid}), every field at once;
	 *         nothing is changed
	 * @throws PersistenceException error at data layer
	 */
	public EmailMessage save(EmailMessageKind kind, String language, String subject, String body, User actor)
			throws PersistenceException {
		Objects.requireNonNull(kind, "kind");
		Objects.requireNonNull(actor, "actor");
		Text wanted = checked(kind, subject, body);
		make(kind, language, wanted);
		keep(kind, language, wanted, CHANGED, actor);
		return read(kind, language);
	}

	/** {@link #save(EmailMessageKind, String, String, String, User)} of the English text */
	public EmailMessage save(EmailMessageKind kind, String subject, String body, User actor)
			throws PersistenceException {
		return save(kind, LANGUAGE, subject, body, actor);
	}

	/**
	 * Removes a message's text in a language other than English, so its people are sent the English text. A message
	 * with none in it changes and records nothing.
	 *
	 * @param kind the message
	 * @param language the language
	 * @param actor who removes it
	 * @return the message in that language, as it would be started again: the English text
	 * @throws IllegalArgumentException for English, which every other language falls back to
	 * @throws PersistenceException error at data layer
	 */
	public EmailMessage remove(EmailMessageKind kind, String language, User actor) throws PersistenceException {
		Objects.requireNonNull(kind, "kind");
		Objects.requireNonNull(actor, "actor");
		if (LANGUAGE.equals(language))
			throw new IllegalArgumentException("The English text can't be removed");
		synchronized (lock) {
			MessageTemplate row = row(kind, language);
			if (row != null) {
				Text before = stored(kind, language);
				Map<String, Change> changes = new LinkedHashMap<>();
				changes.put(SUBJECT, new Change(before.subject(), null));
				changes.put(BODY, new Change(before.body(), null));
				AdminEvent event = new AdminEvent(AdminArea.SETTINGS, LANGUAGE_REMOVED, TARGET_KIND, null,
						name(kind, language), changes);
				Transactions.run(transactions, () -> {
					MessageTemplateDAO.get().delete(row.getId());
					events.record(event, actor);
					return null;
				});
				if (row(kind, language) != null)
					throw new PersistenceException("The text wasn't removed. Try again.");
			}
		}
		return read(kind, language);
	}

	/**
	 * Restore Default: puts back the subject and the body the message shipped with. A message that has them already
	 * changes and records nothing.
	 *
	 * @param kind the message
	 * @param actor who restores
	 * @return the message as stored now
	 * @throws PersistenceException error at data layer
	 */
	public EmailMessage restore(EmailMessageKind kind, User actor) throws PersistenceException {
		Objects.requireNonNull(kind, "kind");
		Objects.requireNonNull(actor, "actor");
		keep(kind, LANGUAGE, shipped(kind), RESTORED, actor);
		return read(kind);
	}

	/**
	 * Send Me a Test: makes a message from text that isn't stored, with the message's sample values, and sends it to
	 * the administrator's own address, as Settings &gt; Email's Send Test Email sends its own
	 * ({@link EmailSettingsService#test(User, EmailSettingsService.TestSending)}). No copy of it is kept, and it isn't
	 * recorded.
	 *
	 * @param kind the message
	 * @param language the language LogicalDOC's phrases and dates come out in
	 * @param subject the subject's text
	 * @param body the body's text
	 * @param actor the administrator, with the email address as stored now
	 * @return where it went, and what the mail server answered if it didn't take it
	 * @throws FieldRefusal as {@link #preview}; nothing is sent
	 * @throws HealdanRuleException if outgoing email isn't set up
	 *         ({@link com.logicaldoc.healdan.admin.settings.EmailNotSetUp}) or the administrator has no email address;
	 *         nothing is sent
	 */
	public TestEmailResult test(EmailMessageKind kind, String language, String subject, String body, User actor)
			throws HealdanRuleException {
		Objects.requireNonNull(kind, "kind");
		Objects.requireNonNull(actor, "actor");
		Preview made = make(kind, language, checked(kind, subject, body));
		return EmailSettingsService.get().test(actor,
				() -> OutgoingEmail.sendHtml(actor, made.subject(), made.html()));
	}

	/** {@link #test(EmailMessageKind, String, String, String, User)} of the English text */
	public TestEmailResult test(EmailMessageKind kind, String subject, String body, User actor)
			throws HealdanRuleException {
		return test(kind, LANGUAGE, subject, body, actor);
	}

	/** Stores the text unless it is the stored one, and records it, in one transaction */
	private void keep(EmailMessageKind kind, String language, Text wanted, String action, User actor)
			throws PersistenceException {
		synchronized (lock) {
			boolean added = !LANGUAGE.equals(language) && row(kind, language) == null;
			Text before = stored(kind, language);
			if (!added && before.same(wanted))
				return;
			Map<String, Change> changes = new LinkedHashMap<>();
			if (!before.subject().equals(wanted.subject()))
				changes.put(SUBJECT, new Change(added ? null : before.subject(), wanted.subject()));
			if (!before.body().equals(wanted.body()))
				changes.put(BODY, new Change(added ? null : before.body(), wanted.body()));
			AdminEvent event = new AdminEvent(AdminArea.SETTINGS, action, TARGET_KIND, null,
					name(kind, language), changes);
			Transactions.run(transactions, () -> {
				MessageTemplateDAO dao = MessageTemplateDAO.get();
				MessageTemplate row = row(kind, language);
				if (row == null) {
					row = new MessageTemplate();
					row.setTenantId(Tenant.DEFAULT_ID);
					row.setName(kind.template());
					row.setLanguage(language);
					row.setType(MessageTemplate.Type.SYSTEM);
				}
				row.setSubject(wanted.subject());
				row.setBody(wanted.body());
				dao.store(row);
				events.record(event, actor);
				return null;
			});
			// LogicalDOC's DAO swallows a failed flush, and the transaction then rolls back at its commit, unseen
			if (!stored(kind, language).same(wanted)) {
				log.warn("The email message {} wasn't stored", kind.key());
				throw new PersistenceException("The message wasn't saved. Try again.");
			}
		}
	}

	/**
	 * @return the text, ready to keep
	 * @throws FieldRefusal for each field Healdan wouldn't keep
	 */
	private static Text checked(EmailMessageKind kind, String subject, String body) throws FieldRefusal {
		String wantedSubject = StringUtils.strip(StringUtils.defaultString(subject));
		String wantedBody = lines(StringUtils.defaultString(body));
		List<FieldRefusal.Field> refused = new ArrayList<>();
		if (wantedSubject.isEmpty())
			refused.add(new FieldRefusal.Field(SUBJECT, FieldRefusal.REQUIRED, "Give the message a subject."));
		else if (wantedSubject.length() > EmailMessageKind.MAX_SUBJECT)
			refused.add(new FieldRefusal.Field(SUBJECT, FieldRefusal.TOO_LONG,
					"A subject is %,d characters at most.".formatted(EmailMessageKind.MAX_SUBJECT)));
		else {
			List<String> problems = subjectProblems(kind, wantedSubject);
			if (!problems.isEmpty())
				refused.add(new FieldRefusal.Field(SUBJECT, FieldRefusal.INVALID, String.join(" ", problems)));
		}
		if (wantedBody.isBlank())
			refused.add(new FieldRefusal.Field(BODY, FieldRefusal.REQUIRED, "Give the message a body."));
		else if (wantedBody.length() > EmailMessageKind.MAX_BODY)
			refused.add(new FieldRefusal.Field(BODY, FieldRefusal.TOO_LONG,
					"A body is %,d characters at most.".formatted(EmailMessageKind.MAX_BODY)));
		else {
			List<String> problems = MessageText.problems(wantedBody, kind.paths());
			if (!problems.isEmpty())
				refused.add(new FieldRefusal.Field(BODY, FieldRefusal.INVALID, String.join(" ", problems)));
		}
		if (!refused.isEmpty())
			throw new FieldRefusal(refused);
		return new Text(wantedSubject, wantedBody);
	}

	private static List<String> subjectProblems(EmailMessageKind kind, String subject) {
		if (subject.indexOf('\n') >= 0 || subject.indexOf('\r') >= 0)
			return List.of("A subject is one line.");
		return MessageText.problems(subject, kind.paths());
	}

	/**
	 * @return the message made from text {@link MessageText} has passed, with the message's sample values
	 * @throws FieldRefusal for the field no message could be made from ({@code invalid})
	 */
	private static Preview make(EmailMessageKind kind, String language, Text text) throws FieldRefusal {
		// Both, so a refusal names every field no message could be made from
		List<FieldRefusal.Field> refused = new ArrayList<>();
		String subject = null;
		String body = null;
		try {
			subject = evaluate(kind, language, SUBJECT, text.subject());
		} catch (FieldRefusal e) {
			refused.addAll(e.fields());
		}
		try {
			body = evaluate(kind, language, BODY, text.body());
		} catch (FieldRefusal e) {
			refused.addAll(e.fields());
		}
		if (!refused.isEmpty())
			throw new FieldRefusal(refused);
		return new Preview(subject, body);
	}

	private static String evaluate(EmailMessageKind kind, String language, String field, String text)
			throws FieldRefusal {
		try {
			Locale locale = LocaleUtil.toLocale(language);
			return new Automation(kind.template(), locale, Tenant.DEFAULT_ID).evaluate(text, kind.samples(locale));
		} catch (AutomationException | RuntimeException e) {
			// The class only: the exception quotes the text
			log.info("No message could be made from the {} of the email message {} ({})", field, kind.key(),
					e.getClass().getSimpleName());
			throw new FieldRefusal(List.of(new FieldRefusal.Field(field, FieldRefusal.INVALID, NOT_MADE)));
		}
	}

	private static Text shipped(EmailMessageKind kind) {
		return new Text(kind.defaultSubject(), lines(kind.defaultBody()));
	}

	private static Text stored(EmailMessageKind kind, String language) throws PersistenceException {
		MessageTemplate row = row(kind, language);
		return row == null ? new Text("", "")
				: new Text(StringUtils.defaultString(row.getSubject()), lines(StringUtils.defaultString(row.getBody())));
	}

	/** @return the message's name in a record: its title, with the language when it isn't English */
	private static String name(EmailMessageKind kind, String language) {
		return LANGUAGE.equals(language) ? kind.title()
				: "%s (%s)".formatted(kind.title(), UserForm.language(language).name());
	}

	/** @return the default tenant's row of the message's template in the language, null for none */
	private static MessageTemplate row(EmailMessageKind kind, String language) throws PersistenceException {
		for (MessageTemplate row : rows(kind))
			if (row.getLanguage().equals(language))
				return row;
		return null;
	}

	/** @return the default tenant's rows of the message's template, one a language */
	private static List<MessageTemplate> rows(EmailMessageKind kind) throws PersistenceException {
		return MessageTemplateDAO.get().findByName(kind.template(), Tenant.DEFAULT_ID).stream()
				.filter(row -> StringUtils.isNotBlank(row.getLanguage())).toList();
	}

	/** @return the text with every line end a {@code \n}: LogicalDOC's script stores its own with {@code \r\n} */
	private static String lines(String text) {
		return text.replace("\r\n", "\n").replace('\r', '\n');
	}
}
