// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.signin;

import java.util.Locale;
import java.util.Map;
import java.util.Set;

import org.apache.commons.lang3.StringUtils;

import com.logicaldoc.core.PersistenceException;
import com.logicaldoc.core.automation.Automation;
import com.logicaldoc.core.automation.AutomationException;
import com.logicaldoc.core.communication.EMail;
import com.logicaldoc.core.communication.EMailSender;
import com.logicaldoc.core.communication.MessageTemplate;
import com.logicaldoc.core.communication.Recipient;
import com.logicaldoc.core.communication.MessageTemplateDAO;
import com.logicaldoc.core.runtime.Aspect;
import com.logicaldoc.core.runtime.RunLevel;
import com.logicaldoc.core.security.Tenant;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.util.config.ContextProperties;
import com.logicaldoc.util.spring.Context;

import jakarta.mail.MessagingException;

/**
 * Whether Healdan can send email, and how provider sign-in's emails go out:
 * the {@code admin} alert (M4 spec section 7.5) and the temporary password of
 * an account that was unlinked (section 7.7).
 * <p>
 * Outgoing email is set up (plan correction 3) when the default tenant's mail
 * server isn't blank or this machine ({@code localhost}, {@code 127.0.0.1},
 * {@code ::1}), and its sender isn't blank or CE's shipped
 * {@code logicaldoc@acme.com}. CE ships {@code localhost} and that sender, and
 * a stack nobody set up keeps them. Nor is it set up while CE drops every
 * email without a word: under {@code smtp.nosend}, or with its sending
 * messages aspect off in the current run level.
 */
public final class OutgoingEmail {

	/** The sender CE ships */
	static final String SHIPPED_SENDER = "logicaldoc@acme.com";

	static final String HOST = "default.smtp.host";

	static final String SENDER = "default.smtp.sender";

	/** Names of this machine, which a container or a stack nobody set up has no mail server on */
	private static final Set<String> THIS_MACHINE = Set.of("localhost", "127.0.0.1", "::1", "[::1]");

	/** CE's switch that keeps every email from the mail server, logging that it wasn't sent */
	static final String NO_SEND = "smtp.nosend";

	/**
	 * Hands an email to the mail server
	 */
	@FunctionalInterface
	interface Sender {

		/**
		 * @param email the email, its subject and text filled in
		 * @throws Exception if the mail server didn't take it
		 */
		void send(EMail email) throws Exception;

		/**
		 * @return false if emails handed to it now would be dropped, as if sent
		 */
		default boolean sends() {
			return true;
		}
	}

	/**
	 * CE's way, as its notify of a new password sends it
	 * ({@code SecurityServiceImpl.notifyAccount}): a sender made for the
	 * email's tenant, which reads the mail server's settings as they are now.
	 * Where CE would drop the email and return as if it had sent it, this
	 * fails, as when they were switched off after {@link #isSetUp} was asked.
	 */
	static final Sender CE = new Sender() {

		@Override
		public void send(EMail email) throws Exception {
			if (!sends())
				throw new MessagingException("LogicalDOC doesn't send email now: " + NO_SEND
						+ " is on, or its sending messages aspect is off");
			new EMailSender(email.getTenantId()).send(email);
		}

		@Override
		public boolean sends() {
			return !Context.get().getConfig().getBoolean(NO_SEND, false)
					&& RunLevel.current().aspectEnabled(Aspect.SENDINGMESSAGES);
		}
	};

	/** How emails go out; {@code SignInTestHooks} puts it back to {@link #CE} after a test replaced it */
	static volatile Sender sender = CE;

	private OutgoingEmail() {
	}

	/**
	 * @return true if outgoing email is set up (plan correction 3), and emails
	 *         aren't dropped
	 */
	public static boolean isSetUp() {
		ContextProperties config = Context.get().getConfig();
		return isSetUp(config.getProperty(HOST), config.getProperty(SENDER)) && sender.sends();
	}

	/**
	 * @param host the mail server's address
	 * @param from the address emails come from
	 * @return true if the server is one other than this machine, and the sender
	 *         is one an admin set
	 */
	static boolean isSetUp(String host, String from) {
		String server = StringUtils.strip(host);
		String address = StringUtils.strip(from);
		return StringUtils.isNotEmpty(server) && !THIS_MACHINE.contains(server.toLowerCase(Locale.ROOT))
				&& StringUtils.isNotEmpty(address) && !SHIPPED_SENDER.equalsIgnoreCase(address);
	}

	/**
	 * Fills an email's subject and text from a message template, in the
	 * email's language or else English, as CE's
	 * {@code EMailSender.send(email, template, dictionary)} does.
	 *
	 * @param email the email, its locale and tenant set
	 * @param templateName the template's name
	 * @param dictionary what the template is given; the locale is added
	 * @throws PersistenceException if the template can't be read
	 * @throws AutomationException if the template can't be formatted
	 * @throws IllegalStateException if there is no such template
	 */
	static void fill(EMail email, String templateName, Map<String, Object> dictionary)
			throws PersistenceException, AutomationException {
		Locale locale = email.getLocale() == null ? Locale.ENGLISH : email.getLocale();
		MessageTemplate template = MessageTemplateDAO.get().findByNameAndLanguage(templateName, locale.toString(),
				Tenant.DEFAULT_ID);
		if (template == null)
			throw new IllegalStateException("There is no message template " + templateName);
		dictionary.put(Automation.LOCALE, locale);
		email.setSubject(template.getFormattedSubject(dictionary));
		email.setMessageText(template.getFormattedBody(dictionary));
	}

	/**
	 * Hands an email to the mail server, on the calling thread
	 *
	 * @param email the email, its subject and text filled in
	 * @throws Exception if the mail server didn't take it
	 */
	static void send(EMail email) throws Exception {
		sender.send(email);
	}

	/**
	 * Builds an HTML email from the system to a user, in the user's language, fills it from a message template and
	 * hands it to the mail server, on the calling thread, for this module's alerts and another's: this sender throws
	 * where CE's {@code EMailSender} would drop an email silently.
	 *
	 * @param user the recipient, who has an email address
	 * @param template the template's name
	 * @param dictionary what the template is given; the locale is added
	 * @throws Exception if the template can't be read or formatted, or the mail server didn't take the email
	 */
	public static void sendTemplate(User user, String template, Map<String, Object> dictionary) throws Exception {
		EMail email = to(user);
		email.setHtml(true);
		fill(email, template, dictionary);
		send(email);
	}

	/**
	 * {@link #sendTemplate}, for an email that carries a password or a link to choose one: no copy of it is kept in
	 * the folder Settings &gt; Email keeps sent email in, where anyone who can open the folder could read it, as
	 * {@code TemporaryPasswords} and LogicalDOC's own password emails keep none.
	 *
	 * @param user the recipient, who has an email address
	 * @param template the template's name
	 * @param dictionary what the template is given; the locale is added
	 * @throws Exception if the template can't be read or formatted, or the mail server didn't take the email
	 */
	public static void sendPrivateTemplate(User user, String template, Map<String, Object> dictionary)
			throws Exception {
		EMail email = to(user);
		email.setHtml(true);
		email.setHistoricyze(false);
		fill(email, template, dictionary);
		send(email);
	}

	/**
	 * Builds a plain-text email from the system to a user and hands it to the mail server, on the calling thread, as
	 * {@link #sendTemplate} does: Settings &gt; Email's Send Test Email uses it, with the settings saved now.
	 *
	 * @param user the recipient, who has an email address
	 * @param subject the subject
	 * @param text the text
	 * @throws Exception if the mail server didn't take the email
	 */
	public static void sendText(User user, String subject, String text) throws Exception {
		EMail email = to(user);
		email.setHtml(false);
		email.setSubject(subject);
		email.setMessageText(text);
		send(email);
	}

	/**
	 * Builds an HTML email from the system to a user, with a subject and a text already written, and hands it to the
	 * mail server on the calling thread: Settings &gt; Email &gt; Messages' Send Me a Test uses it. No copy of it is
	 * kept.
	 *
	 * @param user the recipient, who has an email address
	 * @param subject the subject
	 * @param html the text, as HTML
	 * @throws Exception if the mail server didn't take the email
	 */
	public static void sendHtml(User user, String subject, String html) throws Exception {
		EMail email = to(user);
		email.setHtml(true);
		email.setHistoricyze(false);
		email.setSubject(subject);
		email.setMessageText(html);
		send(email);
	}

	/** @return an email from the system to the user, in the user's language, with no subject or text yet */
	private static EMail to(User user) {
		EMail email = new EMail();
		email.setTenantId(user.getTenantId());
		email.setLocale(user.getLocale());
		email.setAuthor("SYSTEM");
		Recipient recipient = new Recipient();
		recipient.setAddress(user.getEmail());
		recipient.setName(user.getFullName());
		recipient.setMode(Recipient.Mode.TO);
		email.getRecipients().add(recipient);
		return email;
	}
}
