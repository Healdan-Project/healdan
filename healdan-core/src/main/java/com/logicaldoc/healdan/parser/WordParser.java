// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.parser;

import java.io.File;
import java.io.InputStream;

import org.apache.poi.xwpf.extractor.XWPFWordExtractor;
import org.apache.poi.xwpf.usermodel.XWPFDocument;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.logicaldoc.core.parser.AbstractParser;
import com.logicaldoc.core.parser.ParseParameters;
import com.logicaldoc.core.parser.ParsingException;

/**
 * Reads the text of Word 2007+ documents ({@code docx}, {@code docm},
 * {@code dotx}), and their page count as Word saved it. A file it can't read
 * (encrypted, damaged, not Word) yields no text and no exception, and counts
 * 1 page; it logs one error naming the document, which is recorded as one whose
 * text couldn't be read ({@link TextReads}). A file whose storage can't be
 * reached partway through its read is thrown, as the outage it is.
 */
public class WordParser extends AbstractParser {

	private static final Logger logger = LoggerFactory.getLogger(WordParser.class);

	@Override
	protected void internalParse(InputStream is, ParseParameters parameters, StringBuilder output)
			throws ParsingException {
		TextReads.begin(parameters);
		boolean read = false;
		try (XWPFDocument document = new XWPFDocument(is); XWPFWordExtractor extractor = new XWPFWordExtractor(document)) {
			output.append(ParsedText.clean(extractor.getText()));
			read = true;
		} catch (Exception e) {
			// Closing a file read in full that fails is a warn: its text was read
			if (read) {
				TextReads.closeFailed(logger, parameters, e);
				return;
			}
			TextReads.failed(logger, parameters, e);
			return;
		}
		TextReads.read(parameters);
	}

	@Override
	public int countPages(InputStream input, String filename) {
		return Math.max(1, OfficePages.count(input, filename, OfficePages.SAVED_PAGES));
	}

	@Override
	public int countPages(File file, String filename) {
		return Math.max(1, OfficePages.count(file, filename, OfficePages.SAVED_PAGES));
	}
}
