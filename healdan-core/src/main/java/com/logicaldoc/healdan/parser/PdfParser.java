// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.parser;

import java.io.CharArrayWriter;
import java.io.IOException;
import java.io.InputStream;
import java.io.Writer;
import java.util.List;

import org.apache.pdfbox.pdmodel.PDDocument;
import org.apache.pdfbox.pdmodel.PDDocumentCatalog;
import org.apache.pdfbox.pdmodel.interactive.form.PDAcroForm;
import org.apache.pdfbox.pdmodel.interactive.form.PDField;
import org.apache.pdfbox.text.PDFTextStripper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.logicaldoc.core.parser.PDFParser;
import com.logicaldoc.core.parser.ParseParameters;
import com.logicaldoc.core.parser.ParsingException;

/**
 * Reads the text of a PDF as CE's {@link PDFParser} does, page by page and then its form's fields, with the same
 * settings, so a PDF CE reads gives the same text (issue #336). Its page count is CE's. Where it differs is a file it
 * can't read: CE's logs PDFBox's message alone, with no document, and answers no text, so the document is indexed by
 * its properties and nothing says its text is missing; this one logs one error naming the document and records it as
 * one whose text couldn't be read ({@link TextReads}), and still answers what it read, so the document stays findable
 * by its name, doc # and properties. A page it can't read is the file's failure too, the other pages' text kept, so
 * the document is found by their words as well. A file whose storage can't be reached partway through its read is
 * thrown, as the outage it is.
 * <p>
 * It loads the file once. CE's loads an encrypted PDF a second time from the stream it has read to its end, which
 * fails for one that opened with no password, as one with only an owner's password does; this one reads it.
 */
public class PdfParser extends PDFParser {

	private static final Logger logger = LoggerFactory.getLogger(PdfParser.class);

	@Override
	public void internalParse(InputStream input, ParseParameters parameters, StringBuilder content)
			throws ParsingException {
		TextReads.begin(parameters);
		boolean read = false;
		try (PDDocument pdf = PDDocument.load(input)) {
			IOException page = readPages(pdf, content);
			readForm(pdf, content);
			if (page != null)
				throw page;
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

	/**
	 * The text of each page, as CE's {@code parseDocument} reads it
	 *
	 * @return the failure of the first page that couldn't be read, once every page has been tried; null when each was
	 * @throws IOException when the file has no information dictionary, as CE's
	 */
	private static IOException readPages(PDDocument pdf, StringBuilder content) throws IOException {
		if (pdf.getDocumentInformation() == null)
			throw new IOException("Can not get information from pdf document");
		PDFTextStripper stripper = new PDFTextStripper();
		int pages = pdf.getNumberOfPages();
		IOException failed = null;
		for (int i = 1; i <= pages; i++) {
			try (Writer writer = new CharArrayWriter()) {
				stripper.setStartPage(i);
				stripper.setEndPage(i);
				stripper.setPageEnd("\n");
				stripper.setParagraphEnd("\n");
				stripper.setAddMoreFormatting(false);
				stripper.writeText(pdf, writer);
				writer.flush();
				content.append(writer.toString());
			} catch (Exception e) {
				if (failed == null)
					failed = new IOException("Page %d of %d: %s".formatted(i, pages, TextReads.reason(e)), e);
			}
		}
		return failed;
	}

	/**
	 * The form's fields, as CE's {@code parseForm} reads them
	 */
	private static void readForm(PDDocument pdf, StringBuilder content) {
		PDDocumentCatalog catalog = pdf.getDocumentCatalog();
		if (catalog == null)
			return;
		PDAcroForm form = catalog.getAcroForm();
		if (form == null)
			return;
		List<PDField> fields = form.getFields();
		if (fields != null && !fields.isEmpty()) {
			content.append("\n");
			for (PDField field : fields) {
				content.append(field.getPartialName());
				content.append(" = ");
				content.append(field.getValueAsString());
				content.append(" \n ");
			}
		}
	}
}
