// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.StandardCopyOption;
import java.util.Collections;
import java.util.HashMap;
import java.util.Map;

import org.apache.commons.io.FileUtils;
import org.apache.commons.lang.math.NumberUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.logicaldoc.core.PersistenceException;
import com.logicaldoc.core.document.Document;
import com.logicaldoc.core.document.DocumentDAO;
import com.logicaldoc.core.document.DocumentEvent;
import com.logicaldoc.core.document.DocumentHistory;
import com.logicaldoc.core.document.DocumentHistoryDAO;
import com.logicaldoc.core.document.DocumentStatus;
import com.logicaldoc.core.document.IndexingStatus;
import com.logicaldoc.core.folder.Folder;
import com.logicaldoc.core.folder.FolderDAO;
import com.logicaldoc.core.metadata.Attribute;
import com.logicaldoc.core.security.Permission;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.core.store.Store;
import com.logicaldoc.core.store.StoreResource;
import com.logicaldoc.healdan.HealdanConstants;
import com.logicaldoc.healdan.HealdanRuleException;
import com.logicaldoc.healdan.api.model.DocumentCopy;
import com.logicaldoc.healdan.matter.Matter;
import com.logicaldoc.healdan.matter.MatterLocator;
import com.logicaldoc.healdan.rules.FilingRules;
import com.logicaldoc.healdan.security.AccessChecks;

/**
 * Copy To… for one document, {@code POST /v1/documents/{docNumber}/copy}
 * (user app gaps spec section 7.1): a new document in another folder, from
 * the source's current file and its properties, filed as a new document is,
 * so Healdan's rules give it its doc #, Date Filed, and the target's Client,
 * Matter and the values its folders pass down, refuse an email the target
 * matter already holds, and record an email's copy as that message there.
 * <p>
 * The copy carries the file and the properties, and nothing else (D17): no
 * permission rows of its own, no notes, no links but the one asked for, no
 * legacy doc #, no check-out or lock, and it isn't immutable even if its
 * source is. CE's {@code copyToFolder} isn't used: it clones the document
 * with its check-out, its immutable flag and its legacy doc #, and its file
 * would keep the source's {@code Healdan Doc ID}. A clean document is stored
 * through {@link Filer#store} instead, which stamps the file with the copy's
 * own doc ID, and the copy is recorded on the source as CE's
 * {@code event.copyed}, with where it went.
 * <p>
 * A check-out or a lock on the source doesn't stop a copy, which takes the
 * last file saved.
 */
final class DocumentCopies {

	private static final Logger log = LoggerFactory.getLogger(DocumentCopies.class);

	/** The {@code cause} of a {@code 403} without the Download permission on the source */
	static final String NO_DOWNLOAD = "no-download";

	/** The {@code cause} of a {@code 403} without the Write permission on the target */
	static final String NO_WRITE = "no-write";

	/** The {@code cause} of a {@code 403} for a document protected by a password, which a copy can't open */
	static final String PROTECTED = "protected";

	/** The refusal of a document whose file is empty, as CE stores no empty file */
	static final String EMPTY = "The file of document #%d is empty, so it can't be copied.";

	/** The refusal of a shortcut */
	static final String ALIAS = "Copy the document it points to.";

	/** The copies of the source's file in the temporary folder */
	private static final String PREFIX = "healdan-copy-";

	private DocumentCopies() {
	}

	/**
	 * Copies the document into the folder. The checks run in this order, the
	 * first that fails giving the answer, and none leaving anything behind:
	 * <ol>
	 * <li>{@code 400} with no {@code folderId};</li>
	 * <li>{@code 404} for a document or a folder the caller can't read;</li>
	 * <li>the target's ({@link #checkTarget}): {@code 409 filing-rule}, then
	 * {@code 403 forbidden} with {@code cause} {@code no-write};</li>
	 * <li>the document's ({@link #copy}): {@code 403 forbidden} with
	 * {@code cause} {@code no-download}, {@code 403 forbidden} with
	 * {@code cause} {@code protected} for a document protected by a password,
	 * {@code 409 refused} for a shortcut and for an empty file, and
	 * {@code 409 already-filed} for an email the target matter holds.</li>
	 * </ol>
	 * With {@code link}, the copy is then linked to its source (spec section
	 * 7.3), outside any transaction, as {@link DocumentLinks#link} asks. A
	 * link that can't be made leaves the copy, and the answer says so.
	 *
	 * @param docNumber the source's doc #
	 * @param folderId the folder to put the copy in
	 * @param link whether to link the copy to its source
	 * @param caller the signed-in caller
	 * @return the copy, and whether it was linked
	 */
	static DocumentCopy copy(long docNumber, Long folderId, boolean link, Caller caller) {
		if (folderId == null)
			throw ApiProblem.badRequest("Say which folder to copy the document into with folderId.");
		User user = caller.user();
		try {
			Document source = DocumentResource.readable(docNumber, user);
			FolderResource.view(folderId, user);
			Folder target = FolderDAO.get().findById(folderId);
			checkTarget(target, user);
			Document copy = copy(source, target, caller);
			boolean linked = link && link(copy, source, docNumber);
			return new DocumentCopy(ApiViews.document(DocumentDAO.get().findById(copy.getId()), user), linked);
		} catch (PersistenceException e) {
			throw new IllegalStateException("Can't copy document #" + docNumber, e);
		}
	}

	/**
	 * The checks of the folder a document is copied into, which a folder's
	 * copy makes once for its target and not for each document in it
	 *
	 * @param target the folder, which the caller can read
	 * @param user the caller
	 * @throws ApiProblem {@code 409 filing-rule} with the rule's words when
	 *         the folder can't hold documents (a Store, a matter's top level,
	 *         a search folder), then {@code 403 forbidden} with {@code cause}
	 *         {@value #NO_WRITE} without the Write permission on it (D20)
	 * @throws PersistenceException error at data layer
	 */
	static void checkTarget(Folder target, User user) throws PersistenceException {
		// As FormResource.fileable answers the rule: keep the two in step
		try {
			FilingRules.get().checkDocumentTarget(target);
		} catch (HealdanRuleException e) {
			throw ApiProblem.conflict("filing-rule", e.getMessage());
		}
		checkWrite(target, user);
	}

	/**
	 * The Write half of {@link #checkTarget}, which a folder's copy asks of its
	 * target, whose documents go into folders that follow it
	 *
	 * @param target the folder, which the caller can read
	 * @param user the caller
	 * @throws ApiProblem {@code 403 forbidden} with {@code cause}
	 *         {@value #NO_WRITE} without the Write permission on it (D20)
	 * @throws PersistenceException error at data layer
	 */
	static void checkWrite(Folder target, User user) throws PersistenceException {
		if (!AccessChecks.allowed(user, Permission.WRITE, target))
			throw ApiProblem.forbidden("You may not file documents into folder %d.".formatted(target.getId()))
					.with("cause", NO_WRITE);
	}

	/**
	 * Copies one document into a folder whose checks ({@link #checkTarget})
	 * have passed, after the document's own checks, in this order:
	 * {@code 403 forbidden} with {@code cause} {@value #NO_DOWNLOAD} without
	 * the Download permission; {@code 403 forbidden} with {@code cause}
	 * {@value #PROTECTED} for a document protected by a password;
	 * {@code 409 refused} for a shortcut ({@value #ALIAS}), and for a file
	 * that is empty, which CE can't store. The
	 * store then refuses an email the target matter already holds, its own
	 * matter included, {@code 409 already-filed} with the copy the matter
	 * holds as {@code document}; it holds the message's
	 * {@link MessageLocks lock} in the matter while it files, as
	 * {@link Filer} does.
	 * <p>
	 * The copy commits on its own. Nothing is left of one that's refused, but
	 * a gap in the doc #s.
	 *
	 * @param source the document, which the caller can read
	 * @param target the folder to put the copy in
	 * @param caller the signed-in caller
	 * @return the copy, stored, with its version record
	 * @throws ApiProblem a refusal; {@code 500 server-error} when the source's
	 *         file is missing from storage
	 * @throws IllegalStateException when the file can't be read, with the
	 *         storage outage as its cause when it is one, which
	 *         {@link ProblemMapper} answers {@code 503}
	 */
	static Document copy(Document source, Folder target, Caller caller) {
		User user = caller.user();
		// A shortcut from before Healdan may have none
		long docNumber = NumberUtils.toLong(source.getCustomId());
		File file = null;
		try {
			if (!AccessChecks.allowed(user, Permission.DOWNLOAD, source))
				throw ApiProblem.forbidden("You may not download document #%d.".formatted(docNumber)).with("cause",
						NO_DOWNLOAD);
			if (caller.session() != null ? !ApiViews.opens(source, caller.session()) : source.isPasswordProtected())
				throw ApiProblem.forbidden(DocumentResource.PROTECTED.formatted(docNumber)).with("cause", PROTECTED);
			if (source.getDocRef() != null)
				throw ApiProblem.conflict("refused", ALIAS);

			file = File.createTempFile(PREFIX, ".tmp");
			read(source, docNumber, file);
			if (file.length() == 0L)
				throw ApiProblem.conflict("refused", EMPTY.formatted(docNumber));
			Document clean = clean(source, target);
			String messageId = Filer.messageIdOf(file, clean.getFileName());
			Document copy;
			try (MessageLocks.Held held = MessageLocks.lock(messageId != null ? matterOf(target) : null,
					Collections.singletonList(messageId))) {
				copy = Filer.get().store(clean, file, caller, null);
			}
			recordOnSource(source, copy, target, caller);
			return copy;
		} catch (PersistenceException e) {
			throw new IllegalStateException("Can't copy document #" + docNumber, e);
		} catch (IOException e) {
			throw new IllegalStateException("Can't read the file of document #" + docNumber, e);
		} finally {
			FileUtils.deleteQuietly(file);
		}
	}

	/**
	 * @return a new document with the source's name, properties and tags, in
	 *         the target, and nothing else of the source's: no id or doc #,
	 *         no permission rows, no legacy doc #, no hold, no comment, not
	 *         immutable, no digest or revision, no workflow's status, colour
	 *         or filler of its own; CE's create gives it its first version
	 *         and Date Filed
	 */
	static Document clean(Document source, Folder target) {
		Document clean = new Document(source);
		clean.setId(0L);
		clean.setRecordVersion(0L);
		clean.setCustomId(null);
		clean.setFolder(target);
		clean.getAccessControlList().clear();
		// Copies of the values, never the source's own, which its row in the cache still holds
		Map<String, Attribute> attributes = new HashMap<>();
		for (Map.Entry<String, Attribute> entry : clean.getAttributes().entrySet())
			if (!HealdanConstants.ATTR_LEGACYDOCNUM.equals(entry.getKey()))
				attributes.put(entry.getKey(), new Attribute(entry.getValue()));
		clean.setAttributes(attributes);
		clean.setImmutable(false);
		clean.setStatus(DocumentStatus.UNLOCKED);
		clean.setLockUserId(null);
		clean.setLockUser(null);
		clean.setComment(null);
		clean.setLastNote(null);
		clean.setLinks(0);
		// Filed by the caller, now: CE's create fills them from the filing
		clean.setDate(null);
		clean.setCreation(null);
		clean.setLastModified(null);
		clean.setPublisher(null);
		clean.setPublisherId(0L);
		clean.setCreator(null);
		clean.setCreatorId(0L);
		clean.setStamped(false);
		clean.setSigned(false);
		// A new document (D17): no workflow's status, no colour, and the target folder's filler, as CE's store gives
		// a document with none
		clean.setWorkflowStatus(null);
		clean.setWorkflowStatusDisplay(null);
		clean.setColor(null);
		clean.setFillerId(null);
		// Its own: the stamp makes its bytes differ, and CE's digest task fills a missing digest. A revision CE keeps
		// when one is given, and takes the first version's when none is
		clean.setDigest(null);
		clean.setRevision(null);
		clean.setIndexingStatus(IndexingStatus.TO_INDEX);
		return clean;
	}

	/**
	 * Copies the source's current file out of the store
	 *
	 * @throws ApiProblem {@code 500 server-error} when it's missing
	 * @throws IOException when it can't be read, a storage outage included
	 */
	private static void read(Document source, long docNumber, File file) throws IOException {
		StoreResource resource = StoreResource.builder().docId(source.getId()).fileVersion(source.getFileVersion())
				.build();
		if (!Store.get().exists(resource))
			throw new ApiProblem(500, "server-error",
					"The file of document #%d is missing from storage.".formatted(docNumber));
		try (InputStream in = Store.get().getStream(resource)) {
			Files.copy(in, file.toPath(), StandardCopyOption.REPLACE_EXISTING);
		}
	}

	/**
	 * Records the copy on the source, as CE's {@code copyToFolder} does: its
	 * {@code event.copyed}, with the copy's path. The copy is stored, which is
	 * the answer, so a record that fails is logged.
	 */
	private static void recordOnSource(Document source, Document copy, Folder target, Caller caller) {
		try {
			Document read = DocumentDAO.get().findById(source.getId());
			String path = FolderDAO.get().computePathExtended(target.getId());
			DocumentHistory history = CheckoutResource.history(caller.session(), DocumentEvent.COPYED,
					"%s/%s".formatted(path, copy.getFileName()));
			if (caller.session() == null)
				history.setUser(caller.user());
			history.setDocument(read != null ? read : source);
			history.setFolder((read != null ? read : source).getFolder());
			DocumentHistoryDAO.get().store(history);
		} catch (PersistenceException | RuntimeException e) {
			log.warn("The copy of document #{} as #{} wasn't recorded on it: {}", source.getCustomId(),
					copy.getCustomId(), VersionResource.causes(e));
		}
	}

	/**
	 * Links the copy to its source, the copy first (spec section 6.1), outside
	 * any transaction; a folder's copy links each of its documents with it
	 *
	 * @return whether the link was made; a failure is logged, and the copy
	 *         stands
	 */
	static boolean link(Document copy, Document source, long docNumber) {
		try {
			DocumentLinks.link(DocumentDAO.get().findById(copy.getId()), source, DocumentLinks.COPY);
			return true;
		} catch (PersistenceException | RuntimeException e) {
			log.warn("Document #{}, a copy of document #{}, wasn't linked to it: {}", copy.getCustomId(), docNumber,
					VersionResource.causes(e));
			return false;
		}
	}

	/** @return the id of the matter the folder is in; null outside one */
	private static Long matterOf(Folder folder) throws PersistenceException {
		Matter matter = MatterLocator.get().locate(folder).matter();
		return matter != null ? matter.getId() : null;
	}
}
