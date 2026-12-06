// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api;

import java.io.File;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ExecutionException;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

import org.apache.commons.io.FileUtils;
import org.apache.commons.lang.StringUtils;
import org.apache.commons.lang3.exception.ExceptionUtils;
import org.apache.cxf.jaxrs.ext.multipart.Attachment;
import org.apache.cxf.jaxrs.ext.multipart.Multipart;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import com.logicaldoc.core.PersistenceException;
import com.logicaldoc.core.PersistentObject;
import com.logicaldoc.core.document.Document;
import com.logicaldoc.core.document.DocumentDAO;
import com.logicaldoc.core.document.DocumentEvent;
import com.logicaldoc.core.document.DocumentFuture;
import com.logicaldoc.core.document.DocumentHistory;
import com.logicaldoc.core.document.DocumentManager;
import com.logicaldoc.core.document.Version;
import com.logicaldoc.core.document.VersionDAO;
import com.logicaldoc.core.security.Permission;
import com.logicaldoc.core.security.Session;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.core.store.Store;
import com.logicaldoc.core.store.StoreResource;
import com.logicaldoc.healdan.api.model.DocumentView;
import com.logicaldoc.healdan.api.model.FieldError;
import com.logicaldoc.healdan.api.model.HoldView;
import com.logicaldoc.healdan.api.model.NewVersion;
import com.logicaldoc.healdan.api.model.Page;
import com.logicaldoc.healdan.api.model.VersionView;
import com.logicaldoc.healdan.security.AccessChecks;
import com.logicaldoc.healdan.stamp.DocIdStamper;
import com.logicaldoc.healdan.token.DeviceHolds;
import com.logicaldoc.healdan.token.HoldDevice;
import com.logicaldoc.util.html.HTMLSanitizer;

import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.POST;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

/**
 * A document's timeline, {@code GET /v1/documents/{docNumber}/versions}
 * (spec section 6.4), saving new content to it with {@code POST} (section
 * 6.6), and restoring an earlier version's file ({@link VersionRestore}).
 */
@Component
@Path("/v1/documents/{docNumber: [0-9]+}/versions")
@Produces(MediaType.APPLICATION_JSON)
public class VersionResource {

	private static final Logger log = LoggerFactory.getLogger(VersionResource.class);

	/** The kinds of save: an ordinary one, and "Save as new version" */
	private static final String SNAPSHOT = "snapshot";

	private static final String VERSION = "version";

	/** The request fields the new content, its name and the comment come in */
	private static final String FILE = "file";

	private static final String NAME = "name";

	private static final String COMMENT = "comment";

	private static final String EXTENSION = "extension";

	private static final String SAVE_ID = "saveId";

	/** The codes of a save whose precondition failed (M3 spec section 9.5) */
	static final String NOT_HELD = "not-held";

	static final String VERSION_MOVED = "version-moved";

	/** What a check-in stores, which an answer that says what's left of it names */
	enum Storing {
		/** New content, from a save */
		SAVE,
		/** An earlier version's file ({@link VersionRestore}), whose check-out is released after a failure */
		RESTORE
	}

	/** The longest comment CE stores ({@code ld_version.ld_comment}) */
	private static final int MAX_COMMENT_LENGTH = 1000;

	/** A save's id, in any case; {@code hd_hold_device.hd_lastsaveid} holds 64 characters */
	private static final Pattern UUID = Pattern
			.compile("[0-9a-fA-F]{8}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{4}-[0-9a-fA-F]{12}");

	private final DocumentLocks locks;

	@Autowired
	public VersionResource(DocumentLocks locks) {
		this.locks = locks;
	}

	/**
	 * @param docNumber the doc #
	 * @param offset how many versions to skip
	 * @param limit the most versions to return
	 * @return the versions, newest first
	 */
	@GET
	public Page<VersionView> list(@PathParam("docNumber") long docNumber, @QueryParam("offset") Integer offset,
			@QueryParam("limit") Integer limit) {
		Paging paging = Paging.of(offset, limit);
		try {
			Document document = DocumentResource.readable(docNumber, Caller.current().user());
			// CE's findByDocId orders by date alone, and a version's date may tie with another's
			List<VersionView> all = VersionDAO.get()
					.findByWhere("_entity.docId = :docId", Map.of("docId", document.getId()),
							"_entity.versionDate desc nulls last, _entity.id desc", null)
					.stream().map(VersionResource::view).toList();
			return paging.slice(all);
		} catch (PersistenceException e) {
			throw new IllegalStateException("Can't read the versions of document #" + docNumber, e);
		}
	}

	/**
	 * Saves new content to the document (spec section 6.6), through CE's
	 * check-in as the old UI does. It runs under the document's
	 * {@link DocumentLocks lock}, so two saves of one document are applied one
	 * after the other. The checks run in this order, and the first that fails
	 * gives the answer:
	 * <ol>
	 * <li>{@code 400} for a {@code version} part that's missing or isn't the
	 * JSON expected, or a missing {@code file} part;</li>
	 * <li>{@code 404} for a document the caller can't read;</li>
	 * <li>a {@code saveId} that's the last one stored for the document is a
	 * save sent again after its answer was lost, which stores nothing:
	 * {@code 201} with the document as it is while its file is still the one
	 * that save stored, whatever else happened to it since; {@code 409
	 * version-moved}, with the document, once newer content was stored, by
	 * any route, the save's version was deleted, or the save was kept before
	 * its version was;</li>
	 * <li>{@code 403} without the Write permission, or for a document
	 * protected by a password, which the API never opens;</li>
	 * <li>{@code 409 checked-out} for someone else's check-out, administrators
	 * included, and {@code 409 locked} for any lock, the caller's own too;
	 * {@code 409 held-elsewhere} for the caller's own check-out on another of
	 * their devices;</li>
	 * <li>the preconditions ({@link #refusePreconditions}): {@code 409
	 * not-held}, then {@code 409 version-moved};</li>
	 * <li>{@code 409 refused} for an immutable or archived document;</li>
	 * <li>the name ({@code 422}): it must keep the document's extension;</li>
	 * <li>the file: {@code 413 too-large} over the upload limit, {@code 422}
	 * when it's empty;</li>
	 * <li>the comment ({@code 422}), cleaned of markup as the old UI's
	 * check-in cleans it, over 1000 characters; the {@code saveId}
	 * ({@code 422}) when it isn't a UUID.</li>
	 * </ol>
	 * None of these leaves anything behind. A free document is then checked
	 * out to the caller, checked in with the file, and with
	 * {@code keepCheckedOut} checked out again, held on the caller's device;
	 * the check-in on closing ends the device's hold. A Word or LibreOffice
	 * file that carries the {@code Healdan Doc ID} property is stamped, after
	 * every check, with the doc # and the version it's stored as (M3 spec
	 * section 9.7). Once the save is
	 * stored, its {@code saveId} is kept with the version its check-in made,
	 * in the same write as the device. A
	 * rule that refuses the check-in ({@code 409 refused}) leaves the
	 * document as it was, but checked out to the caller: CE writes nothing
	 * when a rule refuses it. A check-in another write overtook is asked for
	 * again ({@link #checkIn}). A
	 * save CE didn't store, whether CE returned or failed, is a {@code 500}
	 * ({@link #confirmStored}) that says
	 * what's left: the document as it was, or its content the file sent as a
	 * version missing from its timeline; either way the previous version and
	 * its file can still be read. Any other failure ({@code 500}) may come
	 * before CE stores the file, which CE then puts back, or after, when the
	 * document's content is the file sent: the client reads the document and
	 * its versions before it sends the save again.
	 *
	 * @param docNumber the doc #
	 * @param version the {@code version} part, as JSON ({@link NewVersion})
	 * @param file the {@code file} part
	 * @return {@code 201} with the document
	 */
	@POST
	@Consumes(MediaType.MULTIPART_FORM_DATA)
	public Response save(@PathParam("docNumber") long docNumber,
			@Multipart(value = "version", required = false) String version,
			@Multipart(value = "file", required = false) Attachment file) {
		NewVersion request = parse(version);
		if (file == null)
			throw ApiProblem.badRequest("Send the file in a part named file.");
		Caller caller = Caller.current();
		String failure = "Can't save document #" + docNumber;
		try {
			long id = DocumentResource.readable(docNumber, caller.user()).getId();
			DocumentView saved = locks.withLock(id, failure, () -> save(docNumber, request, file, caller));
			return Response.status(Response.Status.CREATED).entity(saved).build();
		} catch (PersistenceException e) {
			throw new IllegalStateException(failure, e);
		}
	}

	/**
	 * Restores an earlier version's file as the document's new version
	 * ({@link VersionRestore#restore})
	 *
	 * @param docNumber the doc #
	 * @param version a row's {@code version}, as the timeline lists it
	 * @return the document, at its new version
	 */
	@POST
	@Path("{version}/restore")
	public DocumentView restore(@PathParam("docNumber") long docNumber, @PathParam("version") String version) {
		return VersionRestore.restore(docNumber, version, Caller.current());
	}

	/**
	 * The save itself, under the document's lock
	 */
	private static DocumentView save(long docNumber, NewVersion request, Attachment file, Caller caller)
			throws Exception {
		User user = caller.user();
		Session session = caller.session();
		// Read again: another request may have changed it while this one waited
		Document document = DocumentResource.readable(docNumber, user);
		DeviceHolds devices = DeviceHolds.get();
		// Sent again after its answer was lost (Review Focus 1): told it's stored while its file is the document's
		DeviceHolds.Repeat repeat = devices.repeat(document, request.saveId());
		if (repeat == DeviceHolds.Repeat.STORED)
			return ApiViews.document(document, user);
		if (repeat != DeviceHolds.Repeat.NO)
			throw ApiProblem.conflict(VERSION_MOVED, repeat == DeviceHolds.Repeat.SUPERSEDED
					? "Document #%d changed after this save was stored: its file is at version %s now."
							.formatted(docNumber, document.getFileVersion())
					: ("This save was stored, but Healdan can't tell whether document #%d's file, at version %s, is "
							+ "still the one it stored.").formatted(docNumber, document.getFileVersion()))
					.with("document", ApiViews.document(document, user));
		if (!AccessChecks.allowed(user, Permission.WRITE, document))
			throw ApiProblem.forbidden("You may not save to document #%d.".formatted(docNumber));
		DocumentResource.refuseProtected(document, session, docNumber);
		// Never over someone else's hold, administrators included (spec section 6.6), nor the caller's elsewhere
		CheckoutResource.refuseHolds(document, user, docNumber);
		CheckoutResource.refuseElsewhere(document, caller, docNumber);
		refusePreconditions(document, request, caller, docNumber);
		CheckoutResource.refuseImmutable(document, user, false, docNumber);
		CheckoutResource.refuseArchived(document, docNumber);

		List<FieldError> errors = new ArrayList<>();
		String name = name(request, file, document.getFileName(), errors);
		File upload = null;
		try {
			upload = Uploads.toTempFile(file);
			if (errors.isEmpty() && upload.length() > Uploads.maxBytes())
				throw Uploads.tooLarge();
			FieldError empty = Uploads.emptyError(upload, FILE);
			if (empty != null)
				errors.add(empty);
			// As the old UI's check-in cleans it; CE can't store a longer one, and would fail after the check-out
			String comment = HTMLSanitizer.sanitizeSimpleText(request.comment());
			if (comment != null && comment.length() > MAX_COMMENT_LENGTH)
				errors.add(new FieldError(COMMENT, Uploads.TOO_LONG,
						"The comment can't be longer than %d characters.".formatted(MAX_COMMENT_LENGTH)));
			// Stored after the save, so it must fit
			if (request.saveId() != null && !UUID.matcher(request.saveId()).matches())
				errors.add(new FieldError(SAVE_ID, "invalid", "The save's id must be a UUID."));
			if (!errors.isEmpty())
				throw ApiProblem.validation(errors);

			// The file carries the number it's stored as (M3 spec section 9.7), after every check
			boolean major = VERSION.equals(request.kind());
			String stamped = stamp(document, docNumber, upload, name, major);

			// The checks above leave it free or checked out to the caller, held here if on any device
			String app = devices.current(document).map(HoldDevice::getApp).orElse(null);
			if (!ApiViews.checkedOutBy(document, user)) {
				CheckoutResource.checkOut(document.getId(), session);
				// So that if the check-in is refused, the check-out it leaves is this device's
				devices.record(DocumentDAO.get().findById(document.getId()), caller.token(), app);
			}
			DocumentFuture checkedIn = checkIn(document.getId(), docNumber, upload, name, major, comment, session,
					Storing.SAVE);
			// The check-in's own version, as the web page can store newer content before the document is read again
			Version stored = VersionDAO.get().findByVersion(document.getId(), checkedIn.getObject().getVersion());

			if (Boolean.TRUE.equals(request.keepCheckedOut()))
				checkOutAgain(document.getId(), session, docNumber);
			Document saved = DocumentDAO.get().findById(document.getId());
			checkStamp(stamped, docNumber, saved);
			/*
			 * The first save through the API records the device, and the check-in on closing ends its hold. The same
			 * write keeps the save's id and version, now that the save is stored: under the document's lock, so a
			 * request repeating it that waited for the lock finds it.
			 */
			DeviceHolds.Save save = request.saveId() != null
					? new DeviceHolds.Save(request.saveId(), stored != null ? stored.getId() : null)
					: null;
			if (ApiViews.checkedOutBy(saved, user))
				devices.record(saved, caller.token(), app, save);
			else
				devices.clear(saved, save);
			return ApiViews.document(saved, user);
		} finally {
			FileUtils.deleteQuietly(upload);
		}
	}

	/**
	 * Stamps the file with the doc # and the version it will be stored as (M3
	 * spec section 9.7), when it's a Word or LibreOffice file that carries the
	 * {@code Healdan Doc ID} property
	 *
	 * @param document the document, as read under its lock
	 * @param docNumber its doc #
	 * @param file the file to check in
	 * @param name the name it's checked in under, whose extension says its kind
	 * @param major whether the check-in takes the next major number
	 * @return the value stamped; null when the file wasn't stamped
	 */
	static String stamp(Document document, long docNumber, File file, String name, boolean major) {
		String next = nextVersion(document, major);
		String docId = next != null ? DocIdStamper.value(docNumber, next) : null;
		return docId != null && DocIdStamper.stamp(file.toPath(), Uploads.extension(name), docId) ? docId : null;
	}

	/**
	 * Logs a stamp the check-in's version doesn't match: the web page can
	 * change the properties in the moment before the check-in, which moves
	 * version on
	 *
	 * @param stamped what {@link #stamp} stamped, or null
	 * @param docNumber the doc #
	 * @param saved the document, read after the check-in
	 */
	static void checkStamp(String stamped, long docNumber, Document saved) {
		if (stamped != null && !stamped.equals(DocIdStamper.value(docNumber, saved.getFileVersion())))
			log.warn("Document #{} v{} was stamped {}", docNumber, saved.getFileVersion(), stamped);
	}

	/**
	 * Checks the file in through CE's check-in, which reads the document and
	 * writes it, and then writes its version record. Another write after that
	 * read, such as the Office preview saving the document when a conversion
	 * ends, makes CE's write of the new version fail before the file is
	 * stored. When that write commits at the flush instead, CE's write is lost
	 * unseen ({@link CheckoutResource#checkOut}) and CE goes on: it stores the
	 * file and keeps a version record the document never reached, whose
	 * number a save sent again can't take. So the document is read back, and
	 * while it's at the version read, the record CE kept goes, as CE deletes
	 * a version, which also deletes the file stored for it. Either way, while
	 * the document is also held as it was, CE is asked again, with the same
	 * file under the same number. A check-in CE lost otherwise, keeping no
	 * record, isn't. CE's check-in never looks at the hold, so once someone
	 * else holds the document, as when an administrator broke the caller's
	 * check-out in the web page, it isn't asked again either: the answer says
	 * what's left ({@link #confirmStored}). So it does when CE's check-in
	 * fails otherwise, as on PostgreSQL once a failed write has ended CE's
	 * transaction ({@link #confirmStoredAfter}).
	 *
	 * @param storing what the check-in stores, which the answer that says
	 *        what's left names
	 * @return CE's check-in, once its version record is written
	 * @throws ApiProblem {@code 500 server-error} ({@link #confirmStored})
	 *         when the save still wasn't stored
	 * @throws PersistenceException CE's refusal, or its last failure
	 * @throws ExecutionException CE's refusal, or its last failure, when it
	 *         comes out of the future CE's check-in returns, which writes the
	 *         version record
	 */
	static DocumentFuture checkIn(long docId, long docNumber, File upload, String name, boolean major,
			String comment, Session session, Storing storing) throws Exception {
		User user = session.getUser();
		Document read = DocumentDAO.get().findById(docId);
		String before = read.getVersion();
		HoldView hold = ApiViews.hold(read);
		DocumentFuture checkedIn;
		for (int tries = 1;; tries++) {
			DocumentHistory checkin = CheckoutResource.history(session, DocumentEvent.CHECKEDIN);
			checkin.setComment(comment);
			try {
				// Waits for CE's version record, so the timeline shows the save at once
				checkedIn = DocumentManager.get().checkin(docId, upload, name, major, null, checkin);
				checkedIn.get();
			} catch (PersistenceException | RuntimeException | ExecutionException e) {
				if (!CheckoutResource.overtaken(e)) {
					// Such as CE's next statement, once a failed write ended its transaction on PostgreSQL
					confirmStoredAfter(e, docId, docNumber, before, user, storing);
					throw e;
				}
				if (tries < CheckoutResource.TRIES && asRead(docId, before, hold)) {
					log.info("Checking in document {} again, as another write came first: {}", docId, e.getMessage());
					continue;
				}
				// Says what's left
				confirmStored(docId, docNumber, before, user, storing);
				throw e;
			}
			Document after = DocumentDAO.get().findById(docId);
			if (after == null || !Objects.equals(before, after.getVersion()))
				break;
			// CE's check-in gave the document its new version number; it kept no record when it failed otherwise
			if (!dropLostVersion(docId, nextVersion(read, major), DocumentEvent.CHECKEDIN, user)
					|| tries >= CheckoutResource.TRIES || !Objects.equals(hold, ApiViews.hold(after)))
				break;
			log.info("Checking in document {} again, as another write overtook the check-in in its flush", docId);
		}
		confirmStored(docId, docNumber, before, user, storing);
		return checkedIn;
	}

	/**
	 * @return true if the document is at the version read, held as it was
	 */
	private static boolean asRead(long docId, String version, HoldView hold) throws PersistenceException {
		Document document = DocumentDAO.get().findById(docId);
		return document != null && Objects.equals(version, document.getVersion())
				&& Objects.equals(hold, ApiViews.hold(document));
	}

	/**
	 * Deletes the version CE kept of the user's write whose write of the
	 * document was lost ({@link CheckoutResource#checkOut}), as CE deletes a
	 * version: that frees its number for the write made again, and deletes
	 * the file stored for it unless another version has that file
	 *
	 * @param docId the document's id
	 * @param number the version number CE gave the write; null when it can't
	 *        be told, when nothing is deleted
	 * @param event the write's event
	 * @param user the caller, whose version alone is deleted
	 * @return true if CE kept the version, which is deleted
	 * @throws PersistenceException error at data layer
	 */
	static boolean dropLostVersion(long docId, String number, DocumentEvent event, User user)
			throws PersistenceException {
		if (number == null)
			return false;
		VersionDAO versions = VersionDAO.get();
		Version kept = versions.findByVersion(docId, number);
		if (kept == null || !event.toKey().equals(kept.getEvent()) || kept.getUserId() != user.getId())
			return false;
		versions.delete(kept.getId(), PersistentObject.DELETED_CODE_DEFAULT);
		return true;
	}

	/**
	 * @return the version the save will store the file as, as CE's check-in
	 *         counts it: from {@code version}, not {@code fileVersion} (spec
	 *         section 6.6), a snapshot adding 1 to the minor number and a
	 *         version taking the next major number with minor 0; null if
	 *         CE's version can't be read, when the file isn't stamped
	 */
	static String nextVersion(Document document, boolean major) {
		if (StringUtils.isEmpty(document.getVersion()))
			return Filer.firstVersion();
		try {
			return Version.calculateNewVersion(document.getVersion(), major);
		} catch (RuntimeException e) {
			log.warn("Cannot tell the next version of document {} from {}", document.getId(), document.getVersion());
			return null;
		}
	}

	/**
	 * The save's preconditions (M3 spec section 9.5). They come after the
	 * holds, so another person's hold stays {@code 409 checked-out}, and the
	 * caller's on another device {@code 409 held-elsewhere}.
	 *
	 * @throws ApiProblem with {@code ifHeld}, {@code 409 not-held} for a
	 *         document not checked out to the caller, such as one released or
	 *         checked in from the web page, and, from a device, for one no
	 *         device holds: its own check-out ended, as when it was released
	 *         from elsewhere, and the document was checked out again where no
	 *         device holds it, as from the web page; then {@code 409
	 *         version-moved}, with the {@code document} as it is, when its
	 *         {@code version} isn't {@code ifVersion}
	 */
	private static void refusePreconditions(Document document, NewVersion request, Caller caller, long docNumber)
			throws PersistenceException {
		User user = caller.user();
		if (Boolean.TRUE.equals(request.ifHeld()) && !ApiViews.checkedOutBy(document, user))
			throw ApiProblem.conflict(NOT_HELD, "Document #%d isn't checked out to you.".formatted(docNumber));
		// The holds came first, so another device doesn't hold it: this one does, or none
		boolean device = caller.token() != null && caller.token().getDevice() != null;
		if (Boolean.TRUE.equals(request.ifHeld()) && device && DeviceHolds.get().current(document).isEmpty())
			throw ApiProblem.conflict(NOT_HELD,
					"Document #%d isn't checked out to you on this device any more.".formatted(docNumber));
		if (request.ifVersion() != null && !request.ifVersion().equals(document.getVersion()))
			throw ApiProblem.conflict(VERSION_MOVED,
					"Document #%d changed since the version this save started from: it's at version %s now."
							.formatted(docNumber, document.getVersion()))
					.with("document", ApiViews.document(document, user));
	}

	/**
	 * Makes sure CE stored a save or a filing before the API says it did. CE
	 * writes the version record after the check-in or the creation returns,
	 * and when that write fails it logs the failure and returns the document
	 * all the same. After a save, its own record may then have moved to the
	 * new version or not, so the answer says which (spec sections 6.5 and
	 * 6.6, PR C review concern 4).
	 *
	 * @param docId the document's id
	 * @param docNumber its doc #
	 * @param before its version before the save, or null for a document just
	 *        filed
	 * @param user the caller
	 * @throws ApiProblem {@code 500 server-error} unless the document moved to
	 *         a new version, or has one at all when just filed, and that
	 *         version has its record
	 * @throws PersistenceException error at data layer
	 */
	static void confirmStored(long docId, long docNumber, String before, User user) throws PersistenceException {
		confirmStored(docId, docNumber, before, user, Storing.SAVE);
	}

	/**
	 * As {@link #confirmStored(long, long, String, User)}, in the words of
	 * what the check-in stored. A restore's answer says nothing of the hold,
	 * as the restore releases its check-out after it, and asks for the
	 * restore again.
	 *
	 * @param storing what the check-in stored; ignored for a filing
	 */
	static void confirmStored(long docId, long docNumber, String before, User user, Storing storing)
			throws PersistenceException {
		Document after = DocumentDAO.get().findById(docId);
		boolean moved = after != null && !Objects.equals(before, after.getVersion());
		if (moved && VersionDAO.get().findByVersion(docId, after.getVersion()) != null)
			return;

		boolean filed = before == null;
		boolean restore = !filed && storing == Storing.RESTORE;
		String what = filed ? "filing" : restore ? "restore" : "save";
		// CE stores the new version before its file, and puts the document back only when the store throws an
		// IOException: so the file is looked for before the answer says the content is the file sent
		boolean fileMissing = moved && !Store.get()
				.exists(StoreResource.builder().docId(docId).fileVersion(after.getFileVersion()).build());
		log.error("The {} of document #{} (id {}) wasn't stored: the document is at version {}, which {}", what,
				docNumber, docId, after != null ? after.getVersion() : null,
				fileMissing ? "has neither its file nor a version record"
						: moved ? "has no version record" : "is the version before the " + what);
		String stored;
		if (filed && fileMissing)
			stored = "Document #%d was filed, but neither its file nor its version %s was stored."
					.formatted(docNumber, after.getVersion());
		else if (filed)
			stored = "Document #%d was filed, but its version %s isn't in its timeline. Its content is the file sent."
					.formatted(docNumber, after != null ? after.getVersion() : null);
		else if (fileMissing)
			stored = ("Document #%d's %s wasn't stored: the document is at version %s, but that version's file "
					+ "wasn't stored, and it isn't in its timeline.").formatted(docNumber, what, after.getVersion());
		else if (restore && moved)
			stored = ("Document #%d's restore wasn't stored completely: its content is the version restored, as "
					+ "version %s, but that version isn't in its timeline.").formatted(docNumber, after.getVersion());
		else if (restore)
			stored = "Document #%d's restore wasn't stored: it's as it was.".formatted(docNumber);
		else if (moved)
			stored = ("Document #%d's save wasn't stored completely: its content is the file sent, as version %s, but "
					+ "that version isn't in its timeline.").formatted(docNumber, after.getVersion());
		else
			stored = "Document #%d's save wasn't stored: its content is as it was.".formatted(docNumber);
		// Filing checks the document out only after this, and a restore releases its check-out after it
		String hold = restore ? ""
				: after != null && ApiViews.checkedOutBy(after, user) ? " It's still checked out to you."
						: " It isn't checked out to you.";
		String next = restore ? " Try the restore again."
				: !filed ? " Send the save again."
				: fileMissing ? " Delete it, then file the document again." : " Don't file it again.";
		throw new ApiProblem(500, "server-error", stored + hold + next);
	}

	/**
	 * Says what's left of a save or a filing that CE failed part-way, as
	 * {@link #confirmStored} does when CE returns, for a failure the API would
	 * answer as unexpected ({@link ProblemMapper#unexpected}). On PostgreSQL a
	 * write that fails ends its transaction, so CE's next statement fails too,
	 * and the failure CE swallows on MariaDB escapes (spec section 7.3). A
	 * refusal, such as a veto or a storage outage, is left as it is, and so
	 * is an error ({@link #readsBack}).
	 *
	 * @param failure what CE threw
	 * @param docId the document's id
	 * @param docNumber its doc #
	 * @param before its version before the save, or null for a document just
	 *        filed
	 * @param user the caller
	 * @throws ApiProblem {@code 500 server-error} that says what's left. It
	 *         returns when the save is whole after all, and when the document
	 *         can't be read back, whose failure is added to the failure: the
	 *         caller then throws the failure, as before.
	 */
	static void confirmStoredAfter(Throwable failure, long docId, long docNumber, String before, User user) {
		confirmStoredAfter(failure, docId, docNumber, before, user, Storing.SAVE);
	}

	/**
	 * As {@link #confirmStoredAfter(Throwable, long, long, String, User)}, in
	 * the words of what the check-in stored
	 * ({@link #confirmStored(long, long, String, User, Storing)})
	 */
	static void confirmStoredAfter(Throwable failure, long docId, long docNumber, String before, User user,
			Storing storing) {
		if (!readsBack(failure))
			return;
		try {
			confirmStored(docId, docNumber, before, user, storing);
		} catch (ApiProblem whatsLeft) {
			/*
			 * It answers in the failure's place, which nothing else then logs. PostgreSQL's message can quote the
			 * row, with the file's name, which may be an email's subject or an attachment's name, so the error line
			 * names only the causes' classes and codes, and the stack, with the messages, is at debug
			 */
			String what = before == null ? "filing" : storing == Storing.RESTORE ? "restore" : "save";
			log.error("The {} of document #{} failed: {}", what, docNumber, causes(failure));
			log.debug("The {} of document #{} failed", what, docNumber, failure);
			throw whatsLeft;
		} catch (PersistenceException | RuntimeException readBack) {
			failure.addSuppressed(readBack);
		}
	}

	/**
	 * @return the failure and its causes for the log, each one's class joined
	 *         by {@code " <- "}, with a database failure's SQL state and vendor
	 *         code, such as {@code [SQL state 22001, code 1406]}; never a
	 *         message, which can quote the row's values. CE's
	 *         {@code PersistenceException} is an {@code SQLException} with
	 *         neither, which is left out.
	 */
	static String causes(Throwable failure) {
		// Safe from a loop of causes
		return ExceptionUtils.getThrowableList(failure).stream()
				.map(t -> t instanceof SQLException sql && (sql.getSQLState() != null || sql.getErrorCode() != 0)
						? "%s [SQL state %s, code %d]".formatted(t.getClass().getName(), sql.getSQLState(),
								sql.getErrorCode())
						: t.getClass().getName())
				.collect(Collectors.joining(" <- "));
	}

	/**
	 * @return whether {@link #confirmStoredAfter} reads the document back
	 *         after this failure: an exception the API would answer as
	 *         unexpected, never an error, such as running out of memory,
	 *         which goes on as it is
	 */
	static boolean readsBack(Throwable failure) {
		return failure instanceof Exception && ProblemMapper.unexpected(failure);
	}

	/**
	 * CE's check-in always releases the check-out, so a save while editing
	 * checks the document out again, past the Office preview saving the
	 * document as its conversion of the file ends ({@link
	 * CheckoutResource#checkOut}). The old web page can take it in the moment
	 * between (spec section 6.6): the save stands, and the answer's
	 * {@code hold} shows who has the document.
	 */
	private static void checkOutAgain(long docId, Session session, long docNumber) {
		try {
			CheckoutResource.checkOut(docId, session);
		} catch (PersistenceException e) {
			log.warn("Saved document #{} but couldn't check it out again: {}", docNumber, e.getMessage());
		}
	}

	/**
	 * @param request the {@code version} part
	 * @param file the {@code file} part
	 * @param current the document's name
	 * @param errors where to add what's wrong with the name, as for a new
	 *        document's, but for its extension: it must be the document's. The
	 *        field is {@code name} for the version part's name, {@code file}
	 *        for the file part's.
	 * @return the name to save under: the version part's, or else the file
	 *         part's, or the document's when neither gives one; an extension
	 *         that differs only in case keeps the document's spelling, as Word
	 *         may send {@code Lease.DOCX} for {@code Lease.docx}
	 */
	private static String name(NewVersion request, Attachment file, String current, List<FieldError> errors) {
		// A browser names a file part it has no name for "blob", so a browser-based client names it here
		boolean named = StringUtils.isNotBlank(request.name());
		String field = named ? NAME : FILE;
		String sent = StringUtils.strip(named ? request.name() : Uploads.fileName(file));
		String name = StringUtils.isBlank(sent) ? current : sent;
		Uploads.checkName(name, field, errors);
		errors.removeIf(error -> EXTENSION.equals(error.code()));

		String extension = Uploads.extension(current);
		String sentExtension = Uploads.extension(name);
		if (!sentExtension.equalsIgnoreCase(extension)) {
			errors.add(new FieldError(field, EXTENSION,
					extension.isEmpty() ? "The file's name can't have an extension, as the document's has none."
							: "The file's name must end in .%s, as the document's does.".formatted(extension)));
			return name;
		}
		return name.substring(0, name.length() - sentExtension.length()) + extension;
	}

	/**
	 * @return the {@code version} part
	 * @throws ApiProblem {@code 400} if it's missing, isn't the JSON expected
	 *         or doesn't say which kind of save it is
	 */
	private static NewVersion parse(String version) {
		NewVersion request = ApiJson.part(version, NewVersion.class, "version", "the save's details");
		if (!SNAPSHOT.equals(request.kind()) && !VERSION.equals(request.kind()))
			throw ApiProblem.badRequest("Say what to save with kind: snapshot or version.");
		return request;
	}

	private static VersionView view(Version v) {
		// CE's data can lack a version date; the version's own date stands in
		Date date = v.getVersionDate() != null ? v.getVersionDate() : v.getDate();
		return new VersionView(v.getVersion(), v.getFileVersion(), kind(v.getVersion()), date,
				v.getUserId() == 0L ? null : ApiViews.userRef(v.getUserId(), v.getUsername()), v.getComment(),
				v.getEvent());
	}

	/**
	 * @return {@code version} when the minor number is 0 (such as {@code 2.0}),
	 *         else {@code snapshot}
	 */
	static String kind(String version) {
		int dot = version.lastIndexOf('.');
		return dot < 0 || "0".equals(version.substring(dot + 1)) ? "version" : "snapshot";
	}
}
