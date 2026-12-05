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
import java.io.UncheckedIOException;
import java.time.Instant;
import java.util.Map;

import javax.sql.DataSource;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import com.logicaldoc.core.document.Document;
import com.logicaldoc.core.document.DocumentDAO;
import com.logicaldoc.core.document.DocumentEvent;
import com.logicaldoc.core.document.DocumentHistory;
import com.logicaldoc.core.document.DocumentManager;
import com.logicaldoc.core.document.IndexingStatus;
import com.logicaldoc.core.folder.Folder;
import com.logicaldoc.core.folder.FolderDAO;
import com.logicaldoc.core.parser.ParserFactory;
import com.logicaldoc.core.parser.ParsingException;
import com.logicaldoc.core.searchengine.IndexException;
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
import com.logicaldoc.healdan.parser.UnreadableTexts;
import com.logicaldoc.healdan.parser.WordParser;
import com.logicaldoc.healdan.support.AdminRecord;
import com.logicaldoc.healdan.support.HealdanFixtures;
import com.logicaldoc.healdan.support.LogCapture;
import com.logicaldoc.healdan.support.OfficeFiles;
import com.logicaldoc.healdan.util.CacheEvictor;
import com.logicaldoc.healdan.util.StorageUnreachableException;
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
		indexAsTheIndexer(document);
		return DocumentDAO.get().findById(document.getId());
	}

	/** Indexes the document as CE's Indexer does, with a history of the index */
	private void indexAsTheIndexer(Document document) throws Exception {
		DocumentHistory transaction = new DocumentHistory();
		transaction.setUser(fx.admin());
		DocumentManager.get().index(document.getId(), null, transaction);
	}

	private String reason(Document document) {
		return jdbc.queryForObject("select hd_reason from hd_unreadable_text where hd_docid = ?", String.class,
				document.getId());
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
		indexAsTheIndexer(document);

		assertEquals(0, rows());
		assertEquals(0, IndexCounts.get().unreadableCount());
	}

	@Test
	public void testAFailureAgainKeepsOneRowWithTheNewReason() throws Exception {
		Document document = indexed("Witness Statement.pdf", NOT_A_PDF);
		replaceFile(document, OfficeFiles.protectedPdf("owner", "secret", "zqxwitness"));
		indexAsTheIndexer(document);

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

	// Review of #339, finding 1: a read whose index then fails changes no record
	@Test
	public void testAReadWhoseIndexFailsLeavesTheRow() throws Exception {
		Document document = indexed("Witness Statement.pdf", NOT_A_PDF);
		String before = reason(document);
		replaceFile(document, OfficeFiles.textPdf("zqxwitness statement"));
		IndexTestHooks.failAfterRead(new IllegalStateException("Solr went away for a moment"));

		IndexReview.Reread failed = IndexReview.get().reread(document.getId(), boss, null);

		assertEquals(IndexReview.FAILED, failed.outcome());
		assertTrue(failed.reason(), failed.reason().contains("Solr went away for a moment"));
		assertEquals(1, rows());
		assertEquals(before, reason(document));
		assertEquals(1, IndexCounts.get().unreadableCount());
		assertEquals(IndexingStatus.INDEXED.ordinal(), indexedStatus(document));
		assertTrue(AdminRecord.eventsSince(recorded).get(0),
				AdminRecord.eventsSince(recorded).get(0).endsWith("{\"outcome\":{\"before\":null,\"after\":\"failed\"}}"));

		// The next read the index takes takes the row out
		IndexTestHooks.reset();
		assertEquals(IndexReview.READ, IndexReview.get().reread(document.getId(), boss, null).outcome());
		assertEquals(0, rows());
	}

	@Test
	public void testAReadWhileTheIndexCantBeWrittenLeavesTheRowAndRecordsNothing() throws Exception {
		Document document = indexed("Witness Statement.pdf", NOT_A_PDF);
		replaceFile(document, OfficeFiles.textPdf("zqxwitness statement"));
		IndexTestHooks.failAfterRead(new IndexException("The index is locked"));
		IndexTestHooks.indexDown();

		HealdanRuleException refused = assertThrows(HealdanRuleException.class,
				() -> IndexReview.get().reread(document.getId(), boss, null));

		assertEquals(IndexReview.INDEX_UNWRITABLE, refused.getMessage());
		assertEquals(1, rows());
		assertEquals(List.of(), AdminRecord.eventsSince(recorded));
	}

	// Finding 3: storage gone partway through a read is an outage, not text that couldn't be read
	@Test
	public void testStorageGonePartwayThroughIsAnOutage() throws Exception {
		Document document = indexed("Witness Statement.pdf", NOT_A_PDF);
		String before = reason(document);
		IndexFilesFail.when(Map.of());
		try (LogCapture log = LogCapture.of(PdfParser.class)) {
			IndexFilesFail.failsPartway(document.getId(), new StorageUnreachableException("Cloud", true, null));

			UncheckedIOException outage = assertThrows(UncheckedIOException.class,
					() -> IndexReview.get().reread(document.getId(), boss, null));

			assertTrue(outage.getCause() instanceof StorageUnreachableException);
			assertEquals(List.of(), log.lines());
		} finally {
			IndexFilesFail.reset();
		}
		assertEquals(before, reason(document));
		assertEquals(List.of(), AdminRecord.eventsSince(recorded));
	}

	@Test
	public void testStorageGonePartwayThroughIsNeverIndexedEmpty() throws Exception {
		Document document = indexed("Witness Statement.pdf", OfficeFiles.textPdf("zqxwitness statement"));
		IndexFilesFail.when(Map.of());
		try {
			IndexFilesFail.failsPartway(document.getId(), new StorageUnreachableException("Cloud", true, null));
			ParsingException outage = assertThrows(ParsingException.class, () -> DocumentIndexing.index(document.getId()));
			assertNotNull(StorageUnreachableException.in(outage));
		} finally {
			IndexFilesFail.reset();
		}
		assertEquals(0, rows());
	}

	// Second review of #339, finding 7: as on a server, where CE's timeout runs the reader on a thread of its own and
	// passes on only a failure's message
	@Test
	public void testOnCEsParseThreadAnOutageIsStillAnOutage() throws Exception {
		Document document = indexed("Witness Statement.pdf", NOT_A_PDF);
		String before = reason(document);
		IndexFilesFail.when(Map.of());
		try (TenantSetting timeout = TenantSetting.set("parser.timeout", "30")) {
			IndexFilesFail.failsPartway(document.getId(), new StorageUnreachableException("Cloud", true, null));

			UncheckedIOException outage = assertThrows(UncheckedIOException.class,
					() -> IndexReview.get().reread(document.getId(), boss, null));

			assertTrue(outage.getCause() instanceof StorageUnreachableException);
		} finally {
			IndexFilesFail.reset();
		}
		assertEquals(before, reason(document));
		assertEquals(List.of(), AdminRecord.eventsSince(recorded));
	}

	@Test
	public void testOnCEsParseThreadAFailureIsListedAndAReadTakesItOut() throws Exception {
		try (TenantSetting timeout = TenantSetting.set("parser.timeout", "30")) {
			Document document = indexed("Witness Statement.pdf", NOT_A_PDF);
			assertEquals(1, IndexCounts.get().unreadableCount());
			assertEquals(IndexReview.UNREADABLE, IndexReview.get().reread(document.getId(), boss, null).outcome());

			replaceFile(document, OfficeFiles.textPdf("zqxwitness statement"));
			assertEquals(IndexReview.READ, IndexReview.get().reread(document.getId(), boss, null).outcome());
			assertEquals(0, rows());
		}
	}

	// Finding 2: a note no index took isn't taken for a later index that reads no file
	@Test
	public void testALeftoverNoteIsntAnIndexByPropertiesAlones() throws Exception {
		Document document = indexed("Witness Statement.pdf", NOT_A_PDF);
		// Read outside indexing, as CE's index of a shortcut reads its target: the failure is noted, and no index takes it
		DocumentManager.get().parseDocument(DocumentDAO.get().findById(document.getId()), null);
		jdbc.update("update ld_document set ld_indexed = ? where ld_id = ?",
				IndexingStatus.TO_INDEX_METADATA.ordinal(), document.getId());
		CacheEvictor.get().evictDocuments(List.of(document.getId()));

		indexAsTheIndexer(document);

		assertEquals(0, rows());
	}

	// Finding 4: an index of the file version by another reader, or by its properties, takes the row out
	@Test
	public void testAFileReadByAnotherReaderLeavesTheList() throws Exception {
		Document document = indexed("Heads of Terms.docx", NOT_A_PDF);
		assertEquals(1, rows());
		// Named again as what it is, so CE's text reader reads it
		jdbc.update("update ld_document set ld_filename = 'Heads of Terms.txt' where ld_id = ?", document.getId());
		CacheEvictor.get().evictDocuments(List.of(document.getId()));

		assertEquals(IndexReview.READ, IndexReview.get().reread(document.getId(), boss, null).outcome());
		assertEquals(0, rows());
	}

	@Test
	public void testADocumentIndexedByItsPropertiesLeavesTheList() throws Exception {
		Document document = indexed("Witness Statement.pdf", NOT_A_PDF);
		jdbc.update("update ld_document set ld_indexed = ? where ld_id = ?",
				IndexingStatus.TO_INDEX_METADATA.ordinal(), document.getId());
		CacheEvictor.get().evictDocuments(List.of(document.getId()));

		indexAsTheIndexer(document);

		assertEquals(IndexingStatus.INDEXED.ordinal(), indexedStatus(document));
		assertEquals(0, rows());
	}

	// Finding 5: Try Again follows the tenant's file-pattern rules
	@Test
	public void testTryAgainFollowsTheTenantsFileRules() throws Exception {
		Document metadata = indexed("Witness Statement.pdf", NOT_A_PDF);
		Document out = indexed("Damaged.docx", NOT_A_PDF);
		IndexFilesFail.when(Map.of());
		try (TenantSetting excludes = TenantSetting.set("index.excludes", "*.pdf,*.docx");
				TenantSetting metadataOnly = TenantSetting.set("index.includes.metadata", "*.pdf")) {
			// Indexed by its properties, its file never read
			IndexReview.Reread read = IndexReview.get().reread(metadata.getId(), boss, null);
			assertEquals(IndexReview.READ, read.outcome());
			assertEquals(0, IndexFilesFail.reads(metadata.getId()));
			assertEquals(IndexingStatus.INDEXED.ordinal(), indexedStatus(metadata));

			HealdanRuleException refused = assertThrows(HealdanRuleException.class,
					() -> IndexReview.get().reread(out.getId(), boss, null));
			assertEquals(IndexReview.LEFT_OUT_NOW, refused.getMessage());
			assertEquals(0, IndexFilesFail.reads(out.getId()));
		} finally {
			IndexFilesFail.reset();
		}
		assertEquals(1, rows());
		assertEquals(1, AdminRecord.eventsSince(recorded).size());
	}

	@Test
	public void testAMetadataOnlyTryAgainThatFailsIsPutBack() throws Exception {
		Document document = indexed("Witness Statement.pdf", NOT_A_PDF);
		IndexTestHooks.failAfterRead(new IllegalStateException("Solr went away for a moment"));
		try (TenantSetting excludes = TenantSetting.set("index.excludes", "*.pdf");
				TenantSetting metadataOnly = TenantSetting.set("index.includes.metadata", "*.pdf")) {
			assertEquals(IndexReview.FAILED, IndexReview.get().reread(document.getId(), boss, null).outcome());
		}
		assertEquals(IndexingStatus.INDEXED.ordinal(), indexedStatus(document));
		assertEquals(1, rows());
	}

	// Finding 1: a parse outside indexing, as CE's filler's, changes no record
	@Test
	public void testAParseOutsideIndexingChangesNoRecord() throws Exception {
		Document document = indexed("Witness Statement.pdf", NOT_A_PDF);
		replaceFile(document, OfficeFiles.textPdf("zqxwitness statement"));

		DocumentManager.get().parseDocument(DocumentDAO.get().findById(document.getId()), null);

		assertEquals(1, rows());
	}

	// Finding 7: a read of one file version takes out no other version's row
	@Test
	public void testAReadOfOneVersionLeavesAnothersRow() throws Exception {
		Document document = indexed("Witness Statement.pdf", OfficeFiles.textPdf("zqxwitness"));
		UnreadableTexts texts = UnreadableTexts.find();
		texts.failed(document.getId(), Tenant.DEFAULT_ID, "1.1", "The file is damaged", Instant.now());

		texts.read(document.getId(), "1.0");
		assertEquals(1, rows());
		texts.read(document.getId(), "1.1");
		assertEquals(0, rows());
	}
}
