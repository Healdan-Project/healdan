// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api.admin;

import java.util.ArrayList;
import java.util.List;

import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Component;

import com.logicaldoc.core.PersistenceException;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.core.security.user.UserDAO;
import com.logicaldoc.healdan.admin.AdminArea;
import com.logicaldoc.healdan.admin.FieldRefusal;
import com.logicaldoc.healdan.admin.settings.AccessSettings;
import com.logicaldoc.healdan.admin.settings.AccessSettingsService;
import com.logicaldoc.healdan.admin.settings.DocumentSettings;
import com.logicaldoc.healdan.admin.settings.DocumentSettingsService;
import com.logicaldoc.healdan.admin.settings.EmailNotSetUp;
import com.logicaldoc.healdan.admin.settings.EmailSettings;
import com.logicaldoc.healdan.admin.settings.EmailSettingsService;
import com.logicaldoc.healdan.admin.settings.FirmSettings;
import com.logicaldoc.healdan.admin.settings.FirmSettingsService;
import com.logicaldoc.healdan.admin.settings.IndexingSettings;
import com.logicaldoc.healdan.admin.settings.IndexingSettingsService;
import com.logicaldoc.healdan.admin.settings.SettingsSave;
import com.logicaldoc.healdan.admin.settings.TestEmailResult;
import com.logicaldoc.healdan.api.ApiProblem;
import com.logicaldoc.healdan.api.Caller;
import com.logicaldoc.healdan.api.admin.SettingsView.AccessBody;
import com.logicaldoc.healdan.api.admin.SettingsView.DocumentBody;
import com.logicaldoc.healdan.api.admin.SettingsView.EmailBody;
import com.logicaldoc.healdan.api.admin.SettingsView.FirmBody;
import com.logicaldoc.healdan.api.admin.SettingsView.FirmView;
import com.logicaldoc.healdan.api.admin.SettingsView.IndexingBody;
import com.logicaldoc.healdan.api.admin.SettingsView.NextDocumentNumber;
import com.logicaldoc.healdan.api.admin.SettingsView.RaiseBody;
import com.logicaldoc.healdan.api.model.FieldError;

import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;

/**
 * {@code /v1/admin/settings}: the Settings pages Firm, Passwords and Sessions, Documents, Email and Indexing (Admin app
 * Stage 2 spec sections 6.2, 7.3 to 7.6, 7.8 and 8.1), each read and saved through its service in {@code healdan-core}
 * ({@link FirmSettingsService}, {@link AccessSettingsService}, {@link DocumentSettingsService},
 * {@link EmailSettingsService}, {@link IndexingSettingsService}), which checks every field before it writes any, writes
 * and records the save through {@link SettingsSave}, and keeps the Classic Interface's rules and words. The routes
 * record nothing and open no transaction: {@code SettingsSave} commits Healdan's rows before it writes
 * {@code context.properties}, and joining a transaction of the route's would let the file change while the rows roll
 * back.
 * <p>
 * The checks come in the contract's order: the body ({@code 400}: not the JSON object expected, a member the route
 * doesn't take, a wrong type, a null in a list), a number, a switch or a list missing ({@code 422 required}, each one
 * missing at once), then the service's checks ({@code 422 validation} naming every field refused at once, by the
 * member's name), then its rules ({@code 409 refused}). A save whose {@code context.properties} couldn't be written is
 * {@code 500 settings-not-saved}, with the service's sentence: nothing was changed, and nothing the administrator typed
 * is refused. Send Test Email while outgoing email isn't set up is {@code 409 email-not-set-up}.
 * <p>
 * The mail server's password and Microsoft 365's client secret are write-only: no answer holds them, only whether each
 * is stored, no refusal quotes one, and {@link EmailBody#toString()} leaves them out.
 */
@Component
@Path("/v1/admin/settings")
@AdminRoute(AdminArea.SETTINGS)
@Produces(MediaType.APPLICATION_JSON)
public class AdminSettingsResource {

	private static final String REQUIRED = FieldRefusal.REQUIRED;

	/** Raise...'s field in the service's refusal, which the route's body names {@code to} */
	private static final String NEXT_DOCUMENT_NUMBER = "nextDocumentNumber";

	// Firm

	/**
	 * @return Settings &gt; Firm as stored, with the Class options and the matter numbers two clients share
	 */
	@GET
	@Path("firm")
	public FirmView firm() {
		FirmSettingsService service = FirmSettingsService.get();
		return FirmView.of(service.read(), service.classOptions(), service.numberingClashes());
	}

	/**
	 * Saves Settings &gt; Firm, all or none. The next doc # isn't in it: Raise... changes it.
	 *
	 * @param body the page
	 * @return the page, as saved
	 */
	@PUT
	@Path("firm")
	@Consumes(MediaType.APPLICATION_JSON)
	public FirmView saveFirm(FirmBody body) {
		if (body == null)
			throw ApiProblem.badRequest("Send the page as a JSON object.");
		List<FieldError> fields = new ArrayList<>();
		required(fields, "recentDays", body.recentDays(), "Give how many days the Recent lists look back.");
		refuse(fields);

		User actor = caller();
		run("Can't save the Firm settings", () -> {
			// The text left out is blank, which the service refuses in its own words, beside the other fields
			FirmSettingsService.get().save(new FirmSettings(blank(body.matterLabel()), blank(body.matterLabelPlural()),
					blank(body.numbering()), blank(body.defaultClass()), 0, body.recentDays()), actor);
			return null;
		});
		return firm();
	}

	/**
	 * Raise...: the next doc # goes up to the number given, never down.
	 *
	 * @param body the number the next document gets
	 * @return the number the next document gets now
	 */
	@POST
	@Path("firm/next-document-number")
	@Consumes(MediaType.APPLICATION_JSON)
	public NextDocumentNumber raiseNextDocumentNumber(RaiseBody body) {
		if (body == null)
			throw ApiProblem.badRequest("Send the number as a JSON object.");
		if (body.to() == null)
			refuse(List.of(new FieldError("to", REQUIRED, "Give the number the next document gets.")));

		User actor = caller();
		try {
			return new NextDocumentNumber(FirmSettingsService.get().raiseNextDocumentNumber(body.to(), actor));
		} catch (FieldRefusal e) {
			// The dialog's one field is the body's to
			throw ApiProblem.validation(e.fields().stream()
					.map(field -> new FieldError(NEXT_DOCUMENT_NUMBER.equals(field.name()) ? "to" : field.name(),
							field.code(), field.message()))
					.toList());
		}
	}

	// Passwords and Sessions

	/**
	 * @return Settings &gt; Passwords and Sessions as stored, each setting the file lacks as LogicalDOC applies it
	 */
	@GET
	@Path("access")
	public AccessSettings access() {
		return AccessSettingsService.get().read();
	}

	/**
	 * Saves Settings &gt; Passwords and Sessions, all or none, then shortens the device sign-ins that would outlast the
	 * maximum saved. {@code checkAtSignIn} isn't taken: the page only shows it.
	 *
	 * @param body the page
	 * @return the page, as saved
	 */
	@PUT
	@Path("access")
	@Consumes(MediaType.APPLICATION_JSON)
	public AccessSettings saveAccess(AccessBody body) {
		if (body == null)
			throw ApiProblem.badRequest("Send the page as a JSON object.");
		noNulls(body.apiOrigins(), "Give each origin as text.");
		List<FieldError> fields = new ArrayList<>();
		required(fields, "minLength", body.minLength(), "Give a password's minimum length.");
		required(fields, "upper", body.upper(), "Say whether a password must include an upper-case letter.");
		required(fields, "lower", body.lower(), "Say whether a password must include a lower-case letter.");
		required(fields, "digit", body.digit(), "Say whether a password must include a digit.");
		required(fields, "symbol", body.symbol(), "Say whether a password must include a symbol.");
		required(fields, "expireDays", body.expireDays(),
				"Give after how many days a password expires, or 0 for never.");
		required(fields, "refuseUsedBefore", body.refuseUsedBefore(), "Say whether a password used before is refused.");
		required(fields, "offerForgot", body.offerForgot(),
				"Say whether the sign-in page offers Forgot Your Password?");
		required(fields, "idleMinutes", body.idleMinutes(),
				"Give after how many idle minutes a browser is signed out.");
		required(fields, "deviceIdleDays", body.deviceIdleDays(),
				"Give after how many unused days a device's sign-in expires.");
		required(fields, "deviceMaxDays", body.deviceMaxDays(), "Give how many days a device's sign-in lasts at most.");
		required(fields, "recheckMinutes", body.recheckMinutes(),
				"Give how often a provider sign-in is checked again.");
		required(fields, "apiOrigins", body.apiOrigins(), "Give the other sites allowed to call the API, or none.");
		refuse(fields);

		User actor = caller();
		run("Can't save the Passwords and Sessions settings", () -> {
			AccessSettingsService.get().save(new AccessSettings(body.minLength(), body.upper(), body.lower(),
					body.digit(), body.symbol(), body.expireDays(), body.refuseUsedBefore(), body.offerForgot(),
					false, body.idleMinutes(), body.deviceIdleDays(), body.deviceMaxDays(), body.recheckMinutes(),
					body.apiOrigins()), actor);
			return null;
		});
		return access();
	}

	// Documents

	/**
	 * @return Settings &gt; Documents as stored
	 */
	@GET
	@Path("documents")
	public DocumentSettings documents() {
		return DocumentSettingsService.get().read();
	}

	/**
	 * Saves Settings &gt; Documents, all or none.
	 *
	 * @param body the page
	 * @return the page, as saved
	 */
	@PUT
	@Path("documents")
	@Consumes(MediaType.APPLICATION_JSON)
	public DocumentSettings saveDocuments(DocumentBody body) {
		if (body == null)
			throw ApiProblem.badRequest("Send the page as a JSON object.");
		noNulls(body.refusedTypes(), "Give each file type as text.");
		List<FieldError> fields = new ArrayList<>();
		required(fields, "largestFileMb", body.largestFileMb(), "Give the largest file an upload takes.");
		required(fields, "refusedTypes", body.refusedTypes(), "Give the file types refused, or none.");
		required(fields, "previewLargestMb", body.previewLargestMb(),
				"Give the largest Office file to preview, or 0 for no limit.");
		required(fields, "copyMaxDocuments", body.copyMaxDocuments(), "Give how many documents a copy may hold.");
		required(fields, "zipMaxDocuments", body.zipMaxDocuments(), "Give how many documents a ZIP may hold.");
		required(fields, "zipMaxBytes", body.zipMaxBytes(), "Give how many bytes of files a ZIP may hold.");
		required(fields, "removedDays", body.removedDays(), "Give how many days removed items are kept.");
		refuse(fields);

		User actor = caller();
		run("Can't save the Documents settings", () -> {
			DocumentSettingsService.get().save(new DocumentSettings(body.largestFileMb(), body.refusedTypes(),
					body.previewLargestMb(), body.copyMaxDocuments(), body.zipMaxDocuments(), body.zipMaxBytes(),
					body.removedDays()), actor);
			return null;
		});
		return documents();
	}

	// Email

	/**
	 * @return Settings &gt; Email as stored, with whether each secret is stored, never a secret, whether outgoing
	 *         email is set up, and the folder copies of sent email are kept in as it is now
	 */
	@GET
	@Path("email")
	public EmailSettings email() {
		return run("Can't read the Email settings", () -> EmailSettingsService.get().read());
	}

	/**
	 * Saves Settings &gt; Email, all or none. A password or client secret left out, null or empty keeps the one stored.
	 *
	 * @param body the page, with the secrets typed
	 * @return the page, as saved, with no secret
	 */
	@PUT
	@Path("email")
	@Consumes(MediaType.APPLICATION_JSON)
	public EmailSettings saveEmail(EmailBody body) {
		if (body == null)
			throw ApiProblem.badRequest("Send the page as a JSON object.");
		List<FieldError> fields = new ArrayList<>();
		required(fields, "port", body.port(), "Give the mail server's port.");
		// Needed, so a client that doesn't know of it can't turn copies off: 0 keeps none
		required(fields, "sentFolderId", body.sentFolderId(),
				"Give the folder for copies of sent email, or 0 to keep none.");
		refuse(fields);

		User actor = caller();
		run("Can't save the Email settings", () -> {
			// The text left out is empty, which the service refuses in its own words where a field needs one
			EmailSettingsService.get().save(new EmailSettings(blank(body.kind()), blank(body.host()), body.port(),
					blank(body.security()), blank(body.username()), false, blank(body.sender()),
					blank(body.clientId()), false, blank(body.clientTenant()), false, body.sentFolderId(), null,
					body.sentFoldering()), body.password(), body.clientSecret(), actor);
			return null;
		});
		return email();
	}

	/**
	 * Send Test Email: to the signed-in administrator's own address as stored now, with the settings saved. A mail
	 * server that doesn't take it is an answer, not a refusal.
	 *
	 * @return where it went, and what the mail server answered when it didn't take it
	 */
	@POST
	@Path("email/test")
	public TestEmailResult testEmail() {
		return run("Can't send a test email", () -> {
			// Read again, not the session's copy, which holds the address as it was at sign-in
			User caller = caller();
			User actor = UserDAO.get().findById(caller.getId());
			return EmailSettingsService.get().test(actor != null ? actor : caller);
		});
	}

	// Indexing

	/**
	 * @return Settings &gt; Indexing as stored, each setting the file lacks as LogicalDOC applies it
	 */
	@GET
	@Path("indexing")
	public IndexingSettings indexing() {
		return IndexingSettingsService.get().read();
	}

	/**
	 * Saves Settings &gt; Indexing, all or none. Every member is needed, the patterns too: left out isn't taken as
	 * none, which would index every file. {@code threadsNeedRestart} isn't taken: the page only shows it.
	 *
	 * @param body the page
	 * @return the page, as saved
	 */
	@PUT
	@Path("indexing")
	@Consumes(MediaType.APPLICATION_JSON)
	public IndexingSettings saveIndexing(IndexingBody body) {
		if (body == null)
			throw ApiProblem.badRequest("Send the page as a JSON object.");
		List<FieldError> fields = new ArrayList<>();
		required(fields, "includes", body.includes(), "Give the files to index, or none for all.");
		required(fields, "excludes", body.excludes(), "Give the files whose text is never read, or none.");
		required(fields, "unreadable", body.unreadable(), "Choose what happens when a file's text can't be read.");
		required(fields, "timeoutSeconds", body.timeoutSeconds(), "Give after how many seconds a file is given up.");
		required(fields, "maxTextCharacters", body.maxTextCharacters(),
				"Give how much of a file's text is kept, or 0 for all of it.");
		required(fields, "threads", body.threads(), "Give how many files are read at once.");
		refuse(fields);

		User actor = caller();
		run("Can't save the Indexing settings", () -> {
			IndexingSettingsService.get().save(new IndexingSettings(body.includes(), body.excludes(),
					body.unreadable(), body.timeoutSeconds(), body.maxTextCharacters(), body.threads(), false), actor);
			return null;
		});
		return indexing();
	}

	/**
	 * A call to a Settings service, its refusals answered as the contract has them: the fields it refused
	 * {@code 422 validation}, in the page's order; a configuration file that couldn't be written
	 * {@code 500 settings-not-saved}; outgoing email not set up {@code 409 email-not-set-up}. Its other rules' refusals
	 * go to the {@code ProblemMapper}, as {@code 409 refused}.
	 *
	 * @param failure what couldn't be done, for the log, when the call fails at the data layer
	 * @param call the service's call
	 * @return what it returned
	 */
	static <T> T run(String failure, PeopleRequests.Call<T> call) {
		try {
			return call.run();
		} catch (FieldRefusal e) {
			throw PeopleRequests.validation(e);
		} catch (EmailNotSetUp e) {
			throw ApiProblem.conflict("email-not-set-up", e.getMessage());
		} catch (SettingsSave.NotSaved e) {
			// Logged where it happened, by the page and the keys, never a value
			throw new ApiProblem(500, "settings-not-saved", e.getMessage());
		} catch (PersistenceException e) {
			// A rule's refusal is a veto, which the ProblemMapper answers 409 refused, wrapped or not
			throw new IllegalStateException(failure, e);
		}
	}

	/**
	 * Adds a {@code required} field error for a member that wasn't sent
	 */
	private static void required(List<FieldError> fields, String field, Object value, String detail) {
		if (value == null)
			fields.add(new FieldError(field, REQUIRED, detail));
	}

	/**
	 * @return the text, or empty for text left out or sent as null, which the page's service takes as blank: it
	 *         refuses blank as {@code required} where the page needs the field, never as a fault
	 */
	private static String blank(String text) {
		return StringUtils.defaultString(text);
	}

	/**
	 * @throws ApiProblem {@code 400 bad-request} for a null in the list: the contract's items are text
	 */
	private static void noNulls(List<String> values, String detail) {
		if (values != null && values.contains(null))
			throw ApiProblem.badRequest(detail);
	}

	/**
	 * @throws ApiProblem {@code 422 validation} for the fields, if there are any
	 */
	private static void refuse(List<FieldError> fields) {
		if (!fields.isEmpty())
			throw ApiProblem.validation(fields);
	}

	private static User caller() {
		return Caller.current().user();
	}
}
