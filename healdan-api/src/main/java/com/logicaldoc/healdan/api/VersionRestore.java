// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.List;

import javax.sql.DataSource;

import org.apache.commons.io.FileUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;

import com.logicaldoc.core.PersistenceException;
import com.logicaldoc.core.document.Document;
import com.logicaldoc.core.document.DocumentDAO;
import com.logicaldoc.core.document.DocumentManager;
import com.logicaldoc.core.security.Permission;
import com.logicaldoc.core.security.Session;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.core.store.Store;
import com.logicaldoc.core.store.StoreResource;
import com.logicaldoc.healdan.api.DocumentResource.FileOfVersion;
import com.logicaldoc.healdan.api.model.DocumentView;
import com.logicaldoc.healdan.security.AccessChecks;
import com.logicaldoc.healdan.util.CacheEvictor;
import com.logicaldoc.util.spring.Context;

/**
 * Restore This Version, {@code POST
 * /v1/documents/{docNumber}/versions/{version}/restore} (user app gaps spec
 * section 5): an earlier version's file checked in as the document's new
 * version, through the save's own check-in ({@link VersionResource#checkIn}),
 * so its retry, the doc ID stamp and the once-per-matter check apply. The
 * document's properties and folder stay as they are; its name takes the old
 * file's extension when that differs. CE's {@code promoteVersion} isn't used:
 * it brings back the old properties, does nothing on a held or immutable
 * document without saying so, and can leave the document checked out.
 */
final class VersionRestore {

	private static final Logger log = LoggerFactory.getLogger(VersionRestore.class);

	/** The new version's comment, with the version restored as the Versions tab shows it ({@link #shown}) */
	static final String COMMENT = "Restored from Version %s";

	static final String ALREADY_CURRENT = "already-current";

	/** The copies of old files in the temporary folder */
	private static final String PREFIX = "healdan-restore-";

	/** Where the copies go; null for the system's temporary folder. A seam for tests, which look in a folder of their own */
	static volatile File tempFolder;

	private VersionRestore() {
	}

	/**
	 * Restores the file of the version's row: its {@code fileVersion}, so a
	 * row that kept its file (a change of properties, a move, a rename)
	 * restores the file it shows. It runs under the document's
	 * {@link DocumentLocks lock}, and the checks run in this order, the first
	 * that fails giving the answer, and none leaving anything behind:
	 * <ol>
	 * <li>{@code 404} for a document the caller can't read, or a version it
	 * doesn't have;</li>
	 * <li>{@code 403} without the Write permission, or for a document
	 * protected by a password;</li>
	 * <li>{@code 409 checked-out}, {@code locked} or {@code held-elsewhere}
	 * for any hold, the caller's own check-out included;</li>
	 * <li>{@code 409 refused} for an immutable or archived document, as the
	 * save answers them;</li>
	 * <li>{@code 409 already-current} when that file is the current one.</li>
	 * </ol>
	 * The old file is then read from the store ({@code 503
	 * storage-unreachable} when it can't be), and the document checked out to
	 * the caller and checked in with it as a new version, the next major
	 * number, as Upload New Version makes one: the Versions tab names a
	 * version by its major number, so the file restored is a new Version at
	 * the top (spec section 5.1). A rule that
	 * refuses the check-in ({@code 409 refused}, or {@code 409 already-filed}
	 * for an email the matter holds elsewhere) or any other failure after the
	 * check-out releases it, so the document is never left held, and a
	 * {@code 500} that says what's left says it of the restore.
	 *
	 * @param docNumber the doc #
	 * @param version a row's {@code version}, as the timeline lists it
	 * @param caller the signed-in caller
	 * @return the document, at its new version
	 */
	static DocumentView restore(long docNumber, String version, Caller caller) {
		String failure = "Can't restore a version of document #" + docNumber;
		try {
			long id = DocumentResource.readable(docNumber, caller.user()).getId();
			return Context.get(DocumentLocks.class).withLock(id, failure,
					() -> restoreLocked(docNumber, version.strip(), caller));
		} catch (PersistenceException e) {
			throw new IllegalStateException(failure, e);
		}
	}

	private static DocumentView restoreLocked(long docNumber, String version, Caller caller) throws Exception {
		User user = caller.user();
		Session session = caller.session();
		// Read again: another request may have changed it while this one waited
		Document document = DocumentResource.readable(docNumber, user);
		// fileOf takes a blank version for the current file, as content and preview do; no row's version is blank
		if (version.isEmpty())
			throw ApiProblem.notFound("Document #%d has no such version".formatted(docNumber));
		FileOfVersion old = DocumentResource.fileOf(document, version, docNumber);
		if (!AccessChecks.allowed(user, Permission.WRITE, document))
			throw ApiProblem.forbidden("You may not restore a version of document #%d.".formatted(docNumber));
		DocumentResource.refuseProtected(document, session, docNumber);
		refuseHolds(document, caller, docNumber);
		CheckoutResource.refuseImmutable(document, user, false, docNumber);
		CheckoutResource.refuseArchived(document, docNumber);
		if (old.fileVersion().equals(document.getFileVersion()))
			throw ApiProblem.conflict(ALREADY_CURRENT,
					"Version %s's file is document #%d's current one.".formatted(shown(version), docNumber));

		String name = name(document.getFileName(), old.fileName());
		File file = File.createTempFile(PREFIX, ".tmp", tempFolder);
		try {
			// Before the check-out, so storage that can't be reached leaves nothing to release
			copy(document.getId(), old.fileVersion(), file);
			// A new version, as Upload New Version makes (spec section 5.1)
			String stamped = VersionResource.stamp(document, docNumber, file, name, true);
			boolean checkedIn = false;
			try {
				// Inside, so a check-out stored before its read-back failed is released too
				CheckoutResource.checkOut(document.getId(), session);
				VersionResource.checkIn(document.getId(), docNumber, file, name, true,
						COMMENT.formatted(shown(version)), session, VersionResource.Storing.RESTORE);
				checkedIn = true;
			} finally {
				if (!checkedIn)
					release(document.getId(), caller, docNumber);
			}
			Document saved = DocumentDAO.get().findById(document.getId());
			if (!Uploads.extension(name).equalsIgnoreCase(Uploads.extension(document.getFileName())))
				saved = recountPages(saved, docNumber);
			VersionResource.checkStamp(stamped, docNumber, saved);
			return ApiViews.document(saved, user);
		} finally {
			FileUtils.deleteQuietly(file);
		}
	}

	/**
	 * @throws ApiProblem {@code 409 checked-out} or {@code locked} for someone
	 *         else's hold or any lock, {@code 409 held-elsewhere} for the
	 *         caller's check-out on another device, and {@code 409
	 *         checked-out} for the caller's own here, which they check in or
	 *         release first
	 */
	private static void refuseHolds(Document document, Caller caller, long docNumber) throws PersistenceException {
		User user = caller.user();
		CheckoutResource.refuseHolds(document, user, docNumber);
		CheckoutResource.refuseElsewhere(document, caller, docNumber);
		if (ApiViews.checkedOutBy(document, user))
			throw ApiProblem
					.conflict("checked-out",
							"Document #%d is checked out to you. Check it in or release it first.".formatted(docNumber))
					.with("hold", ApiViews.heldOn(ApiViews.hold(document), document, user));
	}

	/**
	 * @param version a version, such as {@code 2.0} or {@code 2.1}
	 * @return it as the Versions tab shows it: a whole number without its
	 *         {@code .0} ({@code 2}), any other as it is
	 */
	static String shown(String version) {
		return version.endsWith(".0") ? version.substring(0, version.length() - 2) : version;
	}

	/**
	 * @param current the document's name
	 * @param old the old file's name
	 * @return the document's name, with the old file's extension when it
	 *         differs other than in case, as the content is that kind again
	 */
	static String name(String current, String old) {
		String extension = Uploads.extension(current);
		String oldExtension = Uploads.extension(old);
		if (oldExtension.equalsIgnoreCase(extension))
			return current;
		String base = extension.isEmpty() ? current : current.substring(0, current.length() - extension.length() - 1);
		return oldExtension.isEmpty() ? base : base + "." + oldExtension;
	}

	/**
	 * Copies a version's file out of the store
	 *
	 * @throws IOException when it can't be read, a storage outage included
	 */
	private static void copy(long docId, String fileVersion, File file) throws IOException {
		StoreResource resource = StoreResource.builder().docId(docId).fileVersion(fileVersion).build();
		if (!Store.get().exists(resource))
			throw new ApiProblem(500, "server-error", "The version's file is missing from storage.");
		try (InputStream in = Store.get().getStream(resource)) {
			Files.copy(in, file.toPath(), StandardCopyOption.REPLACE_EXISTING);
		}
	}

	/**
	 * Counts the restored file's pages again under its own name. CE's
	 * check-in counts them before it gives the document the old file's name,
	 * so with the current kind's parser; the count is written on the
	 * document and on the versions that hold the file, as
	 * {@code ConversionPages} writes one.
	 *
	 * @param saved the document, read after the check-in
	 * @param docNumber its doc #
	 * @return the document, read again when its count changed
	 */
	private static Document recountPages(Document saved, long docNumber) {
		try {
			int pages = DocumentManager.get().countPages(saved);
			JdbcTemplate jdbc = new JdbcTemplate(Context.get(DataSource.class));
			List<Long> versions = jdbc.queryForList(
					"select ld_id from ld_version where ld_documentid = ? and ld_fileversion = ? and ld_pages <> ?",
					Long.class, saved.getId(), saved.getFileVersion(), pages);
			jdbc.update("update ld_version set ld_pages = ? where ld_documentid = ? and ld_fileversion = ?", pages,
					saved.getId(), saved.getFileVersion());
			int documents = jdbc.update(
					"update ld_document set ld_pages = ? where ld_id = ? and ld_fileversion = ? and ld_pages <> ?",
					pages, saved.getId(), saved.getFileVersion(), pages);
			CacheEvictor evictor = CacheEvictor.get();
			evictor.evictVersions(versions);
			if (documents == 0)
				return saved;
			evictor.evictDocuments(List.of(saved.getId()));
			return DocumentDAO.get().findById(saved.getId());
		} catch (PersistenceException | RuntimeException e) {
			// The restore is stored: a count left as CE made it fails nothing
			log.warn("Cannot count the pages of document #{} after its restore: {}", docNumber,
					e.getClass().getName());
			return saved;
		}
	}

	/**
	 * Releases the check-out the restore made, after a check-in that didn't
	 * complete; CE's check-in that stored its file released it already
	 */
	private static void release(long docId, Caller caller, long docNumber) {
		try {
			Document held = DocumentDAO.get().findById(docId);
			if (held != null && ApiViews.checkedOutBy(held, caller.user()))
				CheckoutResource.unlock(held, caller.session(), null);
		} catch (PersistenceException | RuntimeException e) {
			log.error("Document #{} stays checked out after a restore that failed: {}", docNumber,
					VersionResource.causes(e));
		}
	}
}
