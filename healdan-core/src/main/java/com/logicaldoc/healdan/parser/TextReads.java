// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.parser;

import java.time.Instant;
import java.util.Objects;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.logicaldoc.core.document.Document;
import com.logicaldoc.core.parser.ParseParameters;

/**
 * What Healdan's readers do once they have read a file, or failed to (issue #336). A failure is one error line
 * naming the document by its id, which the Admin app's Errors screen finds as a document the error names, and the
 * file name in double quotes, which an error's fingerprint leaves out, so the same failure on many documents is one
 * fault; then, for a document's current file version, a row in {@link UnreadableTexts}. A read that succeeds takes the
 * row out. A file that reads cleanly with no text in it, as a scanned PDF does, is a read that succeeded.
 * <p>
 * An interruption, the timeout CE puts on a reader, isn't the file's failure: it's put back on the thread and
 * logged at warn, and nothing is recorded. Neither ever throws: a record that can't be written is a warn by the
 * document's id and the exception's class.
 */
final class TextReads {

	private static final Logger log = LoggerFactory.getLogger(TextReads.class);

	/** The reason given for a file that needs a password */
	static final String NEEDS_PASSWORD = "The file needs a password to open.";

	/**
	 * The reason given for an Office file that's an OLE2 container where a 2007 or later one was expected: a
	 * password-protected one, or one saved in the older format and named as a newer one
	 */
	static final String OLE2_CONTAINER = "The file is password-protected, or saved in an older Office format than"
			+ " its name says.";

	private TextReads() {
	}

	/**
	 * A reader read the file: a document's current file version that was recorded as unreadable no longer is.
	 *
	 * @param parameters what the reader was given
	 */
	static void read(ParseParameters parameters) {
		Document document = current(parameters);
		if (document == null)
			return;
		try {
			UnreadableTexts texts = UnreadableTexts.find();
			if (texts != null)
				texts.read(document.getId());
		} catch (VirtualMachineError e) {
			throw e;
		} catch (Throwable e) {
			log.warn("Couldn't clear the record of document {}'s unreadable text: {}", document.getId(),
					e.getClass().getName());
		}
	}

	/**
	 * A reader couldn't read the file: one error line naming the document and why, with the failure's stack, then
	 * the record, for a document's current file version.
	 *
	 * @param logger the reader's logger, so the error is the reader's
	 * @param parameters what the reader was given
	 * @param failure what the reader caught
	 */
	static void failed(Logger logger, ParseParameters parameters, Throwable failure) {
		String name = Objects.toString(parameters.getFileName(), "");
		if (Interrupts.keep(failure)) {
			logger.warn("Stopped reading the text of \"{}\": {}", name, failure.toString());
			return;
		}
		String reason = reason(failure);
		Document document = parameters.getDocument();
		if (document == null || document.getId() == 0) {
			logger.error("Couldn't read the text of \"{}\": {}", name, reason, failure);
			return;
		}
		logger.error("Couldn't read the text of document {} \"{}\": {}", document.getId(), name, reason, failure);
		if (current(parameters) == null)
			return;
		try {
			UnreadableTexts texts = UnreadableTexts.find();
			if (texts != null)
				texts.failed(document.getId(), document.getTenantId(), document.getFileVersion(), reason,
						Instant.now());
		} catch (VirtualMachineError e) {
			throw e;
		} catch (Throwable e) {
			log.warn("Couldn't record that document {}'s text couldn't be read: {}", document.getId(),
					e.getClass().getName());
		}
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
	 * @return the document whose current file version the reader was given; null when it was given no stored
	 *         document, or an older version of one
	 */
	private static Document current(ParseParameters parameters) {
		Document document = parameters.getDocument();
		if (document == null || document.getId() == 0)
			return null;
		String version = parameters.getFileVersion();
		return version == null || version.equals(document.getFileVersion()) ? document : null;
	}
}
