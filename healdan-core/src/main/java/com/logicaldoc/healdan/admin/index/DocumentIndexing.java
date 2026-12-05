// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.index;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.logicaldoc.core.PersistenceException;
import com.logicaldoc.core.document.Document;
import com.logicaldoc.core.document.DocumentDAO;
import com.logicaldoc.core.document.DocumentManager;
import com.logicaldoc.core.document.IndexingStatus;
import com.logicaldoc.core.parser.ParsingException;
import com.logicaldoc.healdan.parser.UnreadableTexts;
import com.logicaldoc.healdan.util.StorageUnreachableException;

/**
 * How the reindex worker and Try Again index a document when no test changes it: through CE's own
 * {@code DocumentManager.index}, given no history, with the document's text read first, through CE's
 * {@code parseDocument}, so that a file whose storage can't be reached is always an outage (review of #312, finding
 * 2). CE's index, with the tenant's {@code index.ignorecontenterror} on, takes any failure to read the file for an
 * empty text, and would replace the document's entry with an empty one while its storage is away.
 * <p>
 * A document set to be indexed by its properties alone ({@code TO_INDEX_METADATA}) is given to CE's index as it is,
 * which reads no file. Otherwise the text read is given to it, so the file is read once: CE's index reads it again
 * whenever it's given no text, which for a file with none (a scanned PDF with no text layer, or any file CE's
 * catch-all reader converts to PDF first) would read and convert it twice. A text that comes back empty, and a damaged
 * file's that the setting lets by, is given as {@value #NO_TEXT}, a body with no word in it, which CE's index takes
 * as it is: the entry has no text, as CE's own would, and CE writes no history row, as it's given none. A failure to
 * read the file but the outage is thrown as CE's index throws it, unless the setting lets it by, when it's logged at
 * debug by the document's id, as CE's own warning names the file.
 * <p>
 * Only once CE's index has taken the text is the record of text that couldn't be read changed
 * ({@link UnreadableTexts#indexed}, issue #336): what Healdan's reader noted is recorded, and a file version indexed
 * by its properties, or read by another reader, takes its row out, so an index that fails changes no record. A
 * file whose storage Healdan's reader couldn't reach partway through, which CE's reader thread passes on only as a
 * message, is thrown as the outage it is.
 */
final class DocumentIndexing {

	/** The body a document with no text is indexed with: not empty, so CE's index doesn't read its file again */
	static final String NO_TEXT = " ";

	private static final Logger log = LoggerFactory.getLogger(DocumentIndexing.class);

	/** Runs just before CE's index is asked, once any text is read; a seam for tests, which fail the index there */
	static volatile Step beforeIndex = docId -> {
	};

	/** A step on a document */
	@FunctionalInterface
	interface Step {
		void run(long docId) throws ParsingException;
	}

	private DocumentIndexing() {
	}

	/**
	 * @param docId the document
	 * @throws PersistenceException error at data layer
	 * @throws ParsingException if it couldn't be indexed; one with a {@link StorageUnreachableException} among its
	 *         causes when its file's storage can't be reached, whatever the settings say
	 */
	static void index(long docId) throws PersistenceException, ParsingException {
		DocumentManager manager = DocumentManager.get();
		Document document = DocumentDAO.get().findById(docId);
		if (document == null || document.getIndexed() == IndexingStatus.TO_INDEX_METADATA) {
			// CE's own answer for a document gone, and a metadata-only one's index, which reads no file
			beforeIndex.run(docId);
			manager.index(docId, null, null);
			if (document != null) {
				UnreadableTexts.noFileRead(docId, document.getFileVersion());
				UnreadableTexts.indexed(docId, document.getTenantId(), document.getFileVersion(), false);
			}
			return;
		}
		String version = document.getFileVersion();
		String content;
		boolean readFailed = false;
		try {
			content = manager.parseDocument(document, null);
		} catch (ParsingException e) {
			// CE's reader thread passes on only the message of an outage Healdan's reader met partway through
			StorageUnreachableException noted = UnreadableTexts.outage(docId, version);
			if (noted != null && StorageUnreachableException.in(e) == null)
				throw new ParsingException(noted.getMessage(), noted);
			if (StorageUnreachableException.in(e) != null || !IndexSettings.ignoreContentError(document.getTenantId()))
				throw e;
			// Indexed without its text, as the setting says
			log.debug("Document {} is indexed without its text, which couldn't be read: {}", docId,
					e.getClass().getName());
			content = "";
			readFailed = true;
		}
		try {
			beforeIndex.run(docId);
			manager.index(docId, content == null || content.isEmpty() ? NO_TEXT : content, null);
		} catch (PersistenceException | ParsingException | RuntimeException e) {
			// Not indexed: whatever the reader found changes no record
			UnreadableTexts.notIndexed(docId, version);
			throw e;
		}
		UnreadableTexts.indexed(docId, document.getTenantId(), version, readFailed);
	}
}
