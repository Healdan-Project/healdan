// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api.admin;

import java.util.List;

import org.springframework.stereotype.Component;

import com.logicaldoc.core.security.user.User;
import com.logicaldoc.core.security.user.UserDAO;
import com.logicaldoc.healdan.admin.AdminArea;
import com.logicaldoc.healdan.admin.messages.EmailMessage;
import com.logicaldoc.healdan.admin.messages.EmailMessageKind;
import com.logicaldoc.healdan.admin.messages.EmailMessages;
import com.logicaldoc.healdan.admin.settings.TestEmailResult;
import com.logicaldoc.healdan.api.ApiProblem;
import com.logicaldoc.healdan.api.Caller;

import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;

/**
 * {@code /v1/admin/settings/email/messages}: Settings &gt; Email &gt; Messages (issue #373), the subject and body of
 * each email Healdan sends from a message template, through {@code healdan-core}'s {@link EmailMessages}, which checks
 * the text, keeps it and records a save and a restore. The routes record nothing and open no transaction. Rooted
 * beside {@link AdminSettingsResource}, at the same path, so CXF looks in both.
 * <p>
 * The checks come in the admin API's order: the body ({@code 400}); the message's key ({@code 404}, not echoed); the
 * {@code language} ({@code 400}); the service's {@code 422 validation} for {@code subject} and
 * {@code body}, both at once; then {@code 409 email-not-set-up} and {@code 409 refused} for a
 * test.
 */
@Component
@Path("/v1/admin/settings")
@AdminRoute(AdminArea.SETTINGS)
@Produces(MediaType.APPLICATION_JSON)
public class AdminEmailMessagesResource {

	private static final String NO_MESSAGE = "There's no such email message.";

	/**
	 * The page's list
	 *
	 * @param items every message, in the page's order
	 */
	public record MessageList(List<EmailMessage.Summary> items) {
	}

	/**
	 * A message's text, to save, preview or test
	 *
	 * @param subject the subject's text; left out is blank
	 * @param body the body's text; left out is blank
	 */
	public record MessageBody(String subject, String body) {
	}

	/**
	 * @return every message, with whether its text differs from what it shipped with
	 */
	@GET
	@Path("email/messages")
	public MessageList list() {
		return AdminSettingsResource.run("Can't list the email messages",
				() -> new MessageList(EmailMessages.get().list()));
	}

	/**
	 * @param key the message's key
	 * @param language the text's language, English when it isn't sent
	 * @return the message as stored, with the values its text can use and its preview
	 */
	@GET
	@Path("email/messages/{key}")
	public EmailMessage read(@PathParam("key") String key, @QueryParam("language") String language) {
		EmailMessageKind kind = kind(key);
		String in = language(kind, language);
		return AdminSettingsResource.run("Can't read an email message", () -> EmailMessages.get().read(kind, in));
	}

	/**
	 * Saves a message's subject and body.
	 *
	 * @param key the message's key
	 * @param language the text's language, English when it isn't sent
	 * @param body the text
	 * @return the message as stored now
	 */
	@PUT
	@Path("email/messages/{key}")
	@Consumes(MediaType.APPLICATION_JSON)
	public EmailMessage save(@PathParam("key") String key, @QueryParam("language") String language,
			MessageBody body) {
		MessageBody text = sent(body);
		EmailMessageKind kind = kind(key);
		String in = language(kind, language);
		return AdminSettingsResource.run("Can't save an email message",
				() -> EmailMessages.get().save(kind, in, text.subject(), text.body(), Caller.current().user()));
	}

	/**
	 * Makes a message from text that isn't stored, with sample values, and stores nothing.
	 *
	 * @param key the message's key
	 * @param language the text's language, English when it isn't sent
	 * @param body the text
	 * @return the message made
	 */
	@POST
	@Path("email/messages/{key}/preview")
	@Consumes(MediaType.APPLICATION_JSON)
	public EmailMessage.Preview preview(@PathParam("key") String key, @QueryParam("language") String language,
			MessageBody body) {
		MessageBody text = sent(body);
		EmailMessageKind kind = kind(key);
		String in = language(kind, language);
		return AdminSettingsResource.run("Can't preview an email message",
				() -> EmailMessages.get().preview(kind, in, text.subject(), text.body()));
	}

	/**
	 * Restore Default: puts back the text the message shipped with.
	 *
	 * @param key the message's key
	 * @return the message as stored now
	 */
	@POST
	@Path("email/messages/{key}/restore")
	public EmailMessage restore(@PathParam("key") String key) {
		EmailMessageKind kind = kind(key);
		return AdminSettingsResource.run("Can't restore an email message",
				() -> EmailMessages.get().restore(kind, Caller.current().user()));
	}

	/**
	 * Send Me a Test: sends the message made from the text, with sample values, to the administrator's own address
	 * as stored now. A mail server that doesn't take it is an answer, not a refusal.
	 *
	 * @param key the message's key
	 * @param language the text's language, English when it isn't sent
	 * @param body the text
	 * @return where it went, and what the mail server answered when it didn't take it
	 */
	@POST
	@Path("email/messages/{key}/test")
	@Consumes(MediaType.APPLICATION_JSON)
	public TestEmailResult test(@PathParam("key") String key, @QueryParam("language") String language,
			MessageBody body) {
		MessageBody text = sent(body);
		EmailMessageKind kind = kind(key);
		String in = language(kind, language);
		return AdminSettingsResource.run("Can't send a test of an email message", () -> {
			// Read again, not the session's copy, which holds the address as it was at sign-in
			User caller = Caller.current().user();
			User actor = UserDAO.get().findById(caller.getId());
			return EmailMessages.get().test(kind, in, text.subject(), text.body(), actor != null ? actor : caller);
		});
	}

	/**
	 * Removes the message's text in a language other than English, so its people are sent the English text.
	 *
	 * @param key the message's key
	 * @param language the language
	 * @return the message in that language, as it would be started again: the English text
	 */
	@DELETE
	@Path("email/messages/{key}")
	public EmailMessage remove(@PathParam("key") String key, @QueryParam("language") String language) {
		EmailMessageKind kind = kind(key);
		String in = language(kind, language);
		if (EmailMessages.LANGUAGE.equals(in))
			throw ApiProblem.badRequest("Give a language other than English, whose text can only be restored.");
		return AdminSettingsResource.run("Can't remove an email message's text in a language",
				() -> EmailMessages.get().remove(kind, in, Caller.current().user()));
	}

	/** @return the language asked for, English for none; {@code 400} for one the message can't have text in */
	private static String language(EmailMessageKind kind, String language) {
		if (language == null)
			return EmailMessages.LANGUAGE;
		if (!AdminSettingsResource.run("Can't read an email message's languages",
				() -> EmailMessages.get().hasLanguage(kind, language)))
			throw ApiProblem.badRequest("Give the language as one of the message's languages.");
		return language;
	}

	private static MessageBody sent(MessageBody body) {
		if (body == null)
			throw ApiProblem.badRequest("Send the subject and the body as a JSON object.");
		return body;
	}

	private static EmailMessageKind kind(String key) {
		EmailMessageKind kind = EmailMessageKind.ofKey(key);
		if (kind == null)
			throw ApiProblem.notFound(NO_MESSAGE);
		return kind;
	}
}
