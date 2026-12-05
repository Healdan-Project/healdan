// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.index;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.List;

import javax.sql.DataSource;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import com.logicaldoc.core.document.Document;
import com.logicaldoc.core.document.DocumentDAO;
import com.logicaldoc.core.document.DocumentEvent;
import com.logicaldoc.core.document.DocumentManager;
import com.logicaldoc.core.document.IndexingStatus;
import com.logicaldoc.core.folder.Folder;
import com.logicaldoc.core.folder.FolderDAO;
import com.logicaldoc.core.parser.ParserFactory;
import com.logicaldoc.core.searchengine.SearchEngine;
import com.logicaldoc.core.security.Tenant;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.core.store.Store;
import com.logicaldoc.core.store.StoreResource;
import com.logicaldoc.healdan.AbstractHealdanTestCase;
import com.logicaldoc.healdan.HealdanRuleException;
import com.logicaldoc.healdan.admin.Page;
import com.logicaldoc.healdan.admin.errors.ErrorFingerprint;
import com.logicaldoc.healdan.matter.Matter;
import com.logicaldoc.healdan.parser.PdfParser;
import com.logicaldoc.healdan.parser.WordParser;
import com.logicaldoc.healdan.support.AdminRecord;
import com.logicaldoc.healdan.support.HealdanFixtures;
import com.logicaldoc.healdan.support.LogCapture;
import com.logicaldoc.healdan.support.OfficeFiles;
import com.logicaldoc.util.spring.Context;

/**
 * Documents whose text couldn't be read (issue #336): a reader's failure on a stored document is one error naming it
 * and a row in {@code hd_unreadable_text}, the document still indexed by its properties; a file with no text in it is
 * neither; a read that succeeds, a new version, a mark to index again and a delete each take it off the Search Index's
 * list; and Try Again reads it again.
 */
public class UnreadableTextTest extends AbstractHealdanTestCase {

	/** Bytes named as a PDF that aren't one, as the owner's walkthrough filed */
	private static final byte[] NOT_A_PDF = "Just some words, in a file named as a PDF.\n".getBytes(StandardCharsets.UTF_8);

	private final HealdanFixtures fx = new HealdanFixtures();

	private JdbcTemplate jdbc;

	private Folder folder;

	private Matter matter;

	private User boss;

	private int recorded;

	@Before
	public void prepare() throws Exception {
		// The factory may have been filled before this test's plugins were loaded
		ParserFactory.init();
		jdbc = new JdbcTemplate(Context.get(DataSource.class));
		SearchEngine.get().unlock();
		SearchEngine.get().dropIndex();
		matter = fx.matter(fx.client(1001, "Ashcombe"), 1, "Charter Dispute", fx.store("Client Work"), "Documents");
		folder = FolderDAO.get().findByName(FolderDAO.get().findById(matter.getFolderId()), "Documents",
				Tenant.DEFAULT_ID, true).get(0);
		boss = fx.user("boss", "admin");
		recorded = AdminRecord.events().size();
	}

	@After
	public void putBack() {
		IndexTestHooks.reset();
	}

	@Override
	public void tearDown() throws IOException {
		SearchEngine.get().unlock();
		SearchEngine.get().close();
		super.tearDown();
	}

	/** A document filed with these bytes, then indexed as CE's Indexer indexes it */
	private Document indexed(String name, byte[] content) throws Exception {
		Document document = fx.upload(folder, name, content, fx.admin());
		HealdanFixtures.awaitVersionSaves();
		DocumentManager.get().index(document.getId(), null, null);
		return DocumentDAO.get().findById(document.getId());
	}

	/** Puts other bytes in place of the document's current file, as a repaired store would */
	private static void replaceFile(Document document, byte[] content) throws IOException {
		Store.get().store(new ByteArrayInputStream(content), StoreResource.builder().docId(document.getId())
				.fileVersion(document.getFileVersion()).build());
	}

	private int rows() {
		return jdbc.queryForObject("select count(*) from hd_unreadable_text", Integer.class);
	}

	private int indexedStatus(Document document) {
		return jdbc.queryForObject("select ld_indexed from ld_document where ld_id = ?", Integer.class,
				document.getId());
	}

	@Test
	public void testAPdfThatCantBeReadIsLoggedNamingItAndListed() throws Exception {
		Document document;
		try (LogCapture log = LogCapture.of(PdfParser.class)) {
			document = indexed("Broken Test File.pdf", NOT_A_PDF);
			List<String> lines = log.lines();
			assertEquals(lines.toString(), 1, lines.size());
			String line = lines.get(0);
			assertTrue(line, line.startsWith("ERROR Couldn't read the text of document " + document.getId()
					+ " \"Broken Test File.pdf\": "));
			// The Errors screen names the document
			assertEquals(List.of(document.getId()), ErrorFingerprint.documents(line.substring("ERROR ".length())));
		}

		// Still indexed, by its properties, so it's found by its name
		assertEquals(IndexingStatus.INDEXED.ordinal(), indexedStatus(document));
		assertNotNull(SearchEngine.get().getHit(document.getId()));
		assertNull(IndexCounts.get().failure(document.getId(), Tenant.DEFAULT_ID));

		assertEquals(1, IndexCounts.get().unreadableCount());
		Page<FailedDocument> page = IndexOverview.get().unreadable(0, 50, boss);
		assertEquals(1, page.total());
		FailedDocument listed = page.items().get(0);
		assertEquals(document.getId(), listed.id());
		assertEquals(document.getCustomId(), listed.docNumber());
		assertEquals("Broken Test File.pdf", listed.name());
		assertEquals("1001.1", listed.matter().number());
		assertNotNull(listed.reason());
		assertTrue(listed.reason(), !listed.reason().isBlank());
		assertNotNull(listed.when());
		assertEquals(1, IndexOverview.get().summary(boss).unreadable());
		assertEquals(listed, IndexCounts.get().unreadable(document.getId(), Tenant.DEFAULT_ID));
	}

	@Test
	public void testAPdfWithNoTextInItIsNoFailure() throws Exception {
		try (LogCapture log = LogCapture.of(PdfParser.class)) {
			Document document = indexed("Scan.pdf", OfficeFiles.pdf(2));
			assertEquals(List.of(), log.lines());
			assertEquals(IndexingStatus.INDEXED.ordinal(), indexedStatus(document));
		}
		assertEquals(0, rows());
		assertEquals(0, IndexCounts.get().unreadableCount());
	}

	@Test
	public void testAWordFileThatCantBeReadIsLoggedAtErrorAndListed() throws Exception {
		try (LogCapture log = LogCapture.of(WordParser.class)) {
			Document document = indexed("Damaged.docx", NOT_A_PDF);
			assertEquals(1, log.lines().size());
			assertTrue(log.lines().get(0), log.lines().get(0).startsWith("ERROR Couldn't read the text of document "
					+ document.getId() + " \"Damaged.docx\": "));
		}
		assertEquals(1, IndexCounts.get().unreadableCount());
	}

	@Test
	public void testAReadThatSucceedsTakesTheRowOut() throws Exception {
		Document document = indexed("Witness Statement.pdf", NOT_A_PDF);
		assertEquals(1, rows());

		replaceFile(document, OfficeFiles.textPdf("zqxwitness statement"));
		DocumentManager.get().index(document.getId(), null, null);

		assertEquals(0, rows());
		assertEquals(0, IndexCounts.get().unreadableCount());
	}

	@Test
	public void testAFailureAgainKeepsOneRowWithTheNewReason() throws Exception {
		Document document = indexed("Witness Statement.pdf", NOT_A_PDF);
		replaceFile(document, OfficeFiles.protectedPdf("owner", "secret", "zqxwitness"));
		DocumentManager.get().index(document.getId(), null, null);

		assertEquals(1, rows());
		assertEquals("The file needs a password to open.",
				IndexCounts.get().unreadable(document.getId(), Tenant.DEFAULT_ID).reason());
	}

	@Test
	public void testANewVersionWaitingOrDeletedLeavesTheList() throws Exception {
		Document document = indexed("Witness Statement.pdf", NOT_A_PDF);
		assertEquals(1, IndexCounts.get().unreadableCount());

		// Waiting to be indexed again: it's read afresh then
		jdbc.update("update ld_document set ld_indexed = ? where ld_id = ?", IndexingStatus.TO_INDEX.ordinal(),
				document.getId());
		assertEquals(0, IndexCounts.get().unreadableCount());
		jdbc.update("update ld_document set ld_indexed = ? where ld_id = ?", IndexingStatus.INDEXED.ordinal(),
				document.getId());
		assertEquals(1, IndexCounts.get().unreadableCount());

		// A new version is another file
		jdbc.update("update ld_document set ld_fileversion = '1.1' where ld_id = ?", document.getId());
		assertEquals(0, IndexCounts.get().unreadableCount());
		jdbc.update("update ld_document set ld_fileversion = ? where ld_id = ?", document.getFileVersion(),
				document.getId());
		assertEquals(1, IndexCounts.get().unreadableCount());

		// In the Trash
		jdbc.update("update ld_document set ld_deleted = 1 where ld_id = ?", document.getId());
		assertEquals(0, IndexCounts.get().unreadableCount());
		assertEquals(0, IndexOverview.get().unreadable(0, 50, boss).total());

	}

	@Test
	public void testAnOlderVersionsFailureIsntTheDocuments() throws Exception {
		Document document = indexed("Witness Statement.pdf", OfficeFiles.textPdf("zqxwitness"));
		// Its current version is 1.1, as the document is read
		Document now = DocumentDAO.get().findById(document.getId());
		now.setFileVersion("1.1");
		// The older version, 1.0, can't be read now
		replaceFile(document, NOT_A_PDF);
		try (LogCapture log = LogCapture.of(PdfParser.class)) {
			DocumentManager.get().parseDocument(now, "1.0");
			assertEquals(1, log.lines().size());
		}
		assertEquals(0, rows());
	}

	@Test
	public void testTryAgainReadsTheFileAgain() throws Exception {
		Document document = indexed("Witness Statement.pdf", NOT_A_PDF);

		IndexReview.Reread still = IndexReview.get().reread(document.getId(), boss, null);
		assertEquals(IndexReview.UNREADABLE, still.outcome());
		assertEquals(IndexCounts.get().unreadable(document.getId(), Tenant.DEFAULT_ID).reason(), still.reason());

		replaceFile(document, OfficeFiles.textPdf("zqxwitness statement"));
		long changes = IndexCounts.get().changes();
		IndexReview.Reread read = IndexReview.get().reread(document.getId(), boss, null);
		assertEquals(IndexReview.READ, read.outcome());
		assertNull(read.reason());
		assertEquals(0, rows());
		assertEquals(changes + 1, IndexCounts.get().changes());
		assertEquals(IndexingStatus.INDEXED.ordinal(), indexedStatus(document));
		// Its index event, as the actor's
		assertEquals(boss.getId(), (long) jdbc.queryForObject("select ld_userid from ld_history where ld_docid = ?"
				+ " and ld_event = ? order by ld_id desc limit 1", Long.class, document.getId(),
				DocumentEvent.INDEXED.toKey()));

		String name = " # " + document.getCustomId() + " Witness Statement.pdf ";
		assertEquals(List.of(
				boss.getId() + " boss null SEARCH_INDEX index.reread document " + document.getId() + name
						+ "{\"outcome\":{\"before\":null,\"after\":\"unreadable\"}}",
				boss.getId() + " boss null SEARCH_INDEX index.reread document " + document.getId() + name
						+ "{\"outcome\":{\"before\":null,\"after\":\"read\"}}"),
				AdminRecord.eventsSince(recorded));
	}

	@Test
	public void testTryAgainRefusesAnyoneButAnAdministratorAndADocumentNotListed() throws Exception {
		Document document = indexed("Witness Statement.pdf", OfficeFiles.textPdf("zqxwitness"));
		User clerk = fx.user("clerk");

		HealdanRuleException refused = assertThrows(HealdanRuleException.class,
				() -> IndexReview.get().reread(document.getId(), clerk, null));
		assertEquals(IndexReview.ONLY_ADMINS, refused.getMessage());
		assertThrows(HealdanRuleException.class, () -> IndexOverview.get().unreadable(0, 50, clerk));

		refused = assertThrows(HealdanRuleException.class,
				() -> IndexReview.get().reread(document.getId(), boss, null));
		assertEquals(IndexReview.NOT_UNREADABLE, refused.getMessage());
		assertEquals(List.of(), AdminRecord.eventsSince(recorded));
	}
}
