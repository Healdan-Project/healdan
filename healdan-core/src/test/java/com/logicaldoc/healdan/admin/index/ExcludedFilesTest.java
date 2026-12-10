// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.index;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.List;

import org.junit.Test;

import com.logicaldoc.core.document.Document;
import com.logicaldoc.core.document.IndexingStatus;
import com.logicaldoc.core.searchengine.Hit;
import com.logicaldoc.core.searchengine.SearchEngine;
import com.logicaldoc.core.searchengine.indexer.IndexerTask;
import com.logicaldoc.healdan.support.LogCapture;

/**
 * What becomes of a file the exclude patterns name (Settings &gt; Indexing; Phase 4's final review), with the
 * properties-only patterns empty, as shipped. LogicalDOC's save marks it to be indexed by its properties alone, but
 * LogicalDOC's Indexer checks only the include and exclude patterns, so at its next run it sets the document to Skip,
 * with no entry, and every reindex leaves a Skip alone. Only Healdan's reindex and Try Again follow the properties-only
 * patterns: a reindex that reaches the file before the Indexer does, or one of a file indexed before its name was
 * excluded, indexes it by its properties alone, its text never read.
 */
public class ExcludedFilesTest extends AbstractReindexTestCase {

	/** LogicalDOC's Indexer, as one of its runs processes its stretch of documents */
	private static final class LogicalDocIndexer extends IndexerTask {

		void process(long docId) throws Exception {
			prepareCallable(List.of(docId)).call();
		}
	}

	private static Hit hit(Document document) {
		return SearchEngine.get().getHit(document.getId());
	}

	/** Runs the worker until it has nothing to do, a hundred calls at most */
	private void runToTheEnd() {
		for (int i = 0; i < 100; i++)
			if (!worker.runOnce())
				return;
		throw new AssertionError("The worker didn't come to an end");
	}

	@Test
	public void testLogicalDocsIndexerSetsAnExcludedFileToSkip() throws Exception {
		try (TenantSetting excludes = TenantSetting.set("index.excludes", "*.exe, kept-*.txt");
				TenantSetting includes = TenantSetting.set("index.includes.metadata", "");
				TenantSetting excluded = TenantSetting.set("index.excludes.metadata", "")) {
			Document kept = document(pleadings, "kept-notes.txt", "Notes on the kestrel");
			Document other = document(pleadings, "notes.txt", "Notes on the merlin");
			// LogicalDOC's save marks it to be indexed by its properties alone
			assertEquals(IndexingStatus.TO_INDEX_METADATA.ordinal(), indexed(kept));

			try (LogCapture ce = LogCapture.of(IndexerTask.class)) {
				new LogicalDocIndexer().process(kept.getId());
				assertTrue(ce.lines().toString(),
						ce.lines().stream().anyMatch(line -> line.contains("marked as unindexable")));
			}
			// Its Indexer reads only the include and exclude patterns: Skip, with no entry
			assertEquals(IndexingStatus.SKIP.ordinal(), indexed(kept));
			assertNull(hit(kept));

			// And a reindex leaves a Skip alone
			service.start(ReindexScope.folder(pleadings.getId()), admin);
			runToTheEnd();
			assertEquals(IndexingStatus.SKIP.ordinal(), indexed(kept));
			assertNull(hit(kept));
			assertEquals(IndexingStatus.INDEXED.ordinal(), indexed(other));
		}
	}

	@Test
	public void testAReindexThatReachesItFirstIndexesItByItsProperties() throws Exception {
		try (TenantSetting excludes = TenantSetting.set("index.excludes", "*.exe, kept-*.txt");
				TenantSetting includes = TenantSetting.set("index.includes.metadata", "");
				TenantSetting excluded = TenantSetting.set("index.excludes.metadata", "")) {
			Document kept = document(pleadings, "kept-notes.txt", "Notes on the kestrel");

			service.start(ReindexScope.folder(pleadings.getId()), admin);
			runToTheEnd();

			assertEquals(IndexingStatus.INDEXED.ordinal(), indexed(kept));
			assertNotNull(hit(kept));
			String content = hit(kept).getContent();
			assertTrue(content, content == null || !content.contains("kestrel"));
		}
	}

	@Test
	public void testOneIndexedBeforeItsNameWasExcludedIsIndexedByItsPropertiesAtAReindex() throws Exception {
		Document kept = document(pleadings, "kept-notes.txt", "Notes on the kestrel");
		assertEquals(IndexingStatus.TO_INDEX.ordinal(), indexed(kept));
		new LogicalDocIndexer().process(kept.getId());
		assertEquals(IndexingStatus.INDEXED.ordinal(), indexed(kept));
		assertTrue(hit(kept).getContent(), hit(kept).getContent().contains("kestrel"));

		try (TenantSetting excludes = TenantSetting.set("index.excludes", "*.exe, kept-*.txt");
				TenantSetting includes = TenantSetting.set("index.includes.metadata", "");
				TenantSetting excluded = TenantSetting.set("index.excludes.metadata", "")) {
			// LogicalDOC's Indexer takes only documents marked to be indexed, so the entry keeps the text until a
			// reindex
			assertTrue(hit(kept).getContent().contains("kestrel"));

			service.start(ReindexScope.folder(pleadings.getId()), admin);
			runToTheEnd();

			assertEquals(IndexingStatus.INDEXED.ordinal(), indexed(kept));
			assertNotNull(hit(kept));
			String content = hit(kept).getContent();
			assertTrue(content, content == null || !content.contains("kestrel"));
		}
	}
}
