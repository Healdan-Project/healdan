// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.parser;

import java.time.Instant;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

import org.slf4j.Logger;

import com.logicaldoc.core.document.Document;
import com.logicaldoc.core.parser.ParseParameters;
import com.logicaldoc.core.parser.ParsingException;
import com.logicaldoc.healdan.util.StorageUnreachableException;

/**
 * What Healdan's readers do once they have read a file, or failed to (issue #336). A failure is one error line
 * naming the document by its id, which the Admin app's Errors screen finds as a document the error names, and the
 * file name in double quotes, which an error's fingerprint leaves out, so the same failure on many documents is one
 * fault. A file that reads cleanly with no text in it, as a scanned PDF does, is a read that succeeded.
 * <p>
 * A reader touches no database and no bean: for a document's current file version it notes what it found here, in
 * memory, and whoever indexes the document takes the note once the index has taken the text, and only then writes or
 * clears the document's row ({@link UnreadableTexts#indexed}): {@code DocumentIndexing}, and
 * {@link UnreadableTextListener} for CE's own index. So a read whose index then fails changes no row, and a parse
 * outside indexing, as CE's filler's, changes none.
 * <p>
 * An interruption, the timeout CE puts on a reader, isn't the file's failure: it's put back on the thread and
 * logged at warn, and nothing is noted. Nor is a file whose storage can't be reached partway through its read: it's
 * noted as an outage and thrown, wrapped in a {@link ParsingException}, so the index never takes an empty text for
 * it; CE's reader thread keeps only the message, so {@code DocumentIndexing} finds the outage in the note.
 */
final class TextReads {

	/** The reason given for a file that needs a password */
	static final String NEEDS_PASSWORD = "The file needs a password to open.";

	/**
	 * The reason given for an Office file that's an OLE2 container where a 2007 or later one was expected: a
	 * password-protected one, or one saved in the older format and named as a newer one
	 */
	static final String OLE2_CONTAINER = "The file is password-protected, or saved in an older Office format than"
			+ " its name says.";

	/** The most notes kept; past it they're all dropped, as one no index took is only left over */
	static final int MAX_NOTES = 10_000;

	/** A document's file version */
	private record Key(long docId, String fileVersion) {
	}

	/**
	 * What a reader found in a document's file version.
	 *
	 * @param reason why the text couldn't be read; null when it was read, or for an outage
	 * @param when when it couldn't be
	 * @param outage the storage that couldn't be reached partway through the read; null otherwise
	 */
	record Outcome(String reason, Instant when, StorageUnreachableException outage) {

		/** @return whether the text couldn't be read */
		boolean unreadable() {
			return reason != null;
		}
	}

	private static final Outcome READ = new Outcome(null, null, null);

	private static final Map<Key, Outcome> NOTES = new ConcurrentHashMap<>();

	private TextReads() {
	}

	/**
	 * A reader read the file.
	 *
	 * @param parameters what the reader was given
	 */
	static void read(ParseParameters parameters) {
		note(parameters, READ);
	}

	/**
	 * A reader read the file in full, then couldn't close it: a warn, and still a read.
	 *
	 * @param logger the reader's logger
	 * @param parameters what the reader was given
	 * @param failure what closing it threw
	 */
	static void closeFailed(Logger logger, ParseParameters parameters, Throwable failure) {
		logger.warn("Couldn't close \"{}\" once read: {}", name(parameters), failure.toString());
		read(parameters);
	}

	/**
	 * A reader couldn't read the file: one error line naming the document and why, with the failure's stack only when
	 * it isn't one a person expects (a password the file needs, an older Office format), then a note for a document's
	 * current file version.
	 *
	 * @param logger the reader's logger, so the error is the reader's
	 * @param parameters what the reader was given
	 * @param failure what the reader caught
	 * @throws ParsingException with the {@link StorageUnreachableException} when the file's storage couldn't be
	 *         reached partway through the read, which isn't logged here, as the storage warns of it
	 */
	static void failed(Logger logger, ParseParameters parameters, Throwable failure) throws ParsingException {
		String name = name(parameters);
		if (Interrupts.keep(failure)) {
			logger.warn("Stopped reading the text of \"{}\": {}", name, failure.toString());
			return;
		}
		StorageUnreachableException outage = StorageUnreachableException.in(failure);
		if (outage != null) {
			note(parameters, new Outcome(null, null, outage));
			throw new ParsingException(outage.getMessage(), outage);
		}
		String reason = reason(failure);
		boolean expected = NEEDS_PASSWORD.equals(reason) || OLE2_CONTAINER.equals(reason);
		Document document = parameters.getDocument();
		if (document == null || document.getId() == 0) {
			if (expected)
				logger.error("Couldn't read the text of \"{}\": {}", name, reason);
			else
				logger.error("Couldn't read the text of \"{}\": {}", name, reason, failure);
			return;
		}
		if (expected)
			logger.error("Couldn't read the text of document {} \"{}\": {}", document.getId(), name, reason);
		else
			logger.error("Couldn't read the text of document {} \"{}\": {}", document.getId(), name, reason, failure);
		note(parameters, new Outcome(reason, Instant.now(), null));
	}

	/**
	 * Takes what a reader noted of a document's file version, and drops it: for whoever indexed the document.
	 *
	 * @param docId the document
	 * @param fileVersion the file version indexed
	 * @return what the reader found; null when no reader of Healdan's noted anything
	 */
	static Outcome take(long docId, String fileVersion) {
		return NOTES.remove(new Key(docId, Objects.toString(fileVersion, "")));
	}

	/**
	 * @param failure what a reader caught
	 * @return why, as a person reads it: a password the file needs said so, else the failure's message, or its
	 *         class's simple name when it has none
	 */
	static String reason(Throwable failure) {
		for (Throwable cause = failure; cause != null; cause = cause.getCause() == cause ? null : cause.getCause()) {
			String type = cause.getClass().getName();
			if (type.equals("org.apache.pdfbox.pdmodel.encryption.InvalidPasswordException")
					|| type.equals("org.apache.poi.EncryptedDocumentException"))
				return NEEDS_PASSWORD;
			if (type.equals("org.apache.poi.openxml4j.exceptions.OLE2NotOfficeXmlFileException"))
				return OLE2_CONTAINER;
		}
		String message = failure.getMessage();
		return message != null && !message.isBlank() ? message.strip() : failure.getClass().getSimpleName();
	}

	/**
	 * @return the file's name as a log line quotes it: a double quote in it becomes a single one, so the quotes
	 *         around it are the only ones and an error's fingerprint leaves the whole name out
	 */
	private static String name(ParseParameters parameters) {
		return Objects.toString(parameters.getFileName(), "").replace('"', '\'');
	}

	/** Notes what a reader found, for a document's current file version only */
	private static void note(ParseParameters parameters, Outcome outcome) {
		Document document = parameters.getDocument();
		if (document == null || document.getId() == 0)
			return;
		String version = parameters.getFileVersion();
		if (version != null && !version.equals(document.getFileVersion()))
			return;
		if (NOTES.size() >= MAX_NOTES)
			NOTES.clear();
		NOTES.put(new Key(document.getId(), Objects.toString(document.getFileVersion(), "")), outcome);
	}
}
