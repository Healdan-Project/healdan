// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.parser;

import java.time.Duration;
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
 * A reader touches no database and no bean: for a document's current file version it notes here, in memory, that it
 * began ({@link #begin}) and then what it found, and whoever indexes the document takes the note once the index has
 * taken the text, and only then writes or clears the document's row ({@link UnreadableTexts#indexed}):
 * {@code DocumentIndexing}, and {@link UnreadableTextListener} for CE's own index. So a read whose index then fails
 * changes no row, and a parse outside indexing, as CE's filler's, changes none. A note taken while its reader still
 * reads, as after CE's timeout, is one that found nothing yet ({@link Outcome#pending}), and what that reader finds
 * later is dropped. Two reads of one file version at once share a note, which stays for the second index to take.
 * A note no index took is left over: it's dropped {@link #MAX_AGE} after its reader last touched it, and before an
 * index that reads no file. Only a file read under the document's own name is noted, so not an archive's one entry,
 * which CE's archive readers hand over under a temporary name.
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

	/** How long a note is kept after its reader began or ended: longer than a read's index takes */
	static final Duration MAX_AGE = Duration.ofHours(1);

	/** A document's file version */
	private record Key(long docId, String fileVersion) {
	}

	/**
	 * What a reader found in a document's file version.
	 *
	 * @param reason why the text couldn't be read; null when it was read, or for an outage
	 * @param when when it couldn't be
	 * @param outage the storage that couldn't be reached partway through the read; null otherwise
	 * @param ended whether the reader ended; false while it still reads, or after it was interrupted
	 */
	record Outcome(String reason, Instant when, StorageUnreachableException outage, boolean ended) {

		/** @return whether the text couldn't be read */
		boolean unreadable() {
			return reason != null;
		}

		/** @return whether the reader hasn't said what it found: it still reads, or was stopped */
		boolean pending() {
			return !ended;
		}
	}

	private static final Outcome READ = new Outcome(null, null, null, true);

	private static final Outcome PENDING = new Outcome(null, null, null, false);

	/**
	 * A file version's note.
	 *
	 * @param readers how many reads began that no index has taken yet
	 * @param outcome what the last reader to end found; pending until one does
	 * @param at when a reader last began or ended
	 */
	private record Note(int readers, Outcome outcome, Instant at) {

		boolean stale(Instant now) {
			return at.plus(MAX_AGE).isBefore(now);
		}
	}

	private static final Map<Key, Note> NOTES = new ConcurrentHashMap<>();

	private TextReads() {
	}

	/**
	 * A reader begins to read the file: until it ends, the note says it found nothing yet.
	 *
	 * @param parameters what the reader was given
	 */
	static void begin(ParseParameters parameters) {
		Key key = key(parameters);
		if (key == null)
			return;
		if (NOTES.size() >= MAX_NOTES)
			NOTES.clear();
		Instant now = Instant.now();
		NOTES.compute(key, (k, note) -> note == null || note.stale(now) ? new Note(1, PENDING, now)
				: new Note(note.readers() + 1, note.outcome(), now));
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
			note(parameters, new Outcome(null, null, outage, true));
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
		note(parameters, new Outcome(reason, Instant.now(), null, true));
	}

	/**
	 * Takes what a reader noted of a document's file version, for whoever indexed the document, and drops it, unless
	 * another read of it began meanwhile, whose index takes it too.
	 *
	 * @param docId the document
	 * @param fileVersion the file version indexed
	 * @return what the reader found, pending when it hasn't ended; null when no reader of Healdan's began, or its
	 *         note is older than {@link #MAX_AGE}
	 */
	static Outcome take(long docId, String fileVersion) {
		Instant now = Instant.now();
		Outcome[] taken = new Outcome[1];
		NOTES.computeIfPresent(new Key(docId, Objects.toString(fileVersion, "")), (k, note) -> {
			if (note.stale(now))
				return null;
			taken[0] = note.outcome();
			return note.readers() > 1 ? new Note(note.readers() - 1, note.outcome(), note.at()) : null;
		});
		return taken[0];
	}

	/**
	 * Drops whatever was noted of a document's file version: before an index that reads no file, and after one that
	 * failed.
	 *
	 * @param docId the document
	 * @param fileVersion the file version
	 */
	static void drop(long docId, String fileVersion) {
		NOTES.remove(new Key(docId, Objects.toString(fileVersion, "")));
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
	 * @return the file's name as a log line quotes it, the document's own when there is one, as CE's archive readers
	 *         give their one entry's reader a temporary file's: a double quote in it becomes a single one, so the
	 *         quotes around it are the only ones and an error's fingerprint leaves the whole name out
	 */
	private static String name(ParseParameters parameters) {
		Document document = parameters.getDocument();
		String name = document != null && document.getId() != 0 && document.getFileName() != null
				? document.getFileName()
				: parameters.getFileName();
		return Objects.toString(name, "").replace('"', '\'');
	}

	/**
	 * @return the note's key: a document's current file version, read under the document's own file name; null for
	 *         anything else, which is never noted
	 */
	private static Key key(ParseParameters parameters) {
		Document document = parameters.getDocument();
		if (document == null || document.getId() == 0)
			return null;
		String version = parameters.getFileVersion();
		if (version != null && !version.equals(document.getFileVersion()))
			return null;
		if (!Objects.equals(parameters.getFileName(), document.getFileName()))
			return null;
		return new Key(document.getId(), Objects.toString(document.getFileVersion(), ""));
	}

	/** Notes what a reader found, while the note it began is still there: one an index took meanwhile is dropped */
	private static void note(ParseParameters parameters, Outcome outcome) {
		Key key = key(parameters);
		if (key == null)
			return;
		Instant now = Instant.now();
		NOTES.computeIfPresent(key, (k, note) -> new Note(note.readers(), outcome, now));
	}
}
