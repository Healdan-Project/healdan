// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.preview;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.time.Instant;

import javax.sql.DataSource;

import org.junit.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import com.logicaldoc.core.document.Document;
import com.logicaldoc.core.document.DocumentDAO;
import com.logicaldoc.core.document.DocumentEvent;
import com.logicaldoc.core.document.DocumentManager;
import com.logicaldoc.core.document.DocumentHistory;
import com.logicaldoc.core.folder.Folder;
import com.logicaldoc.core.folder.FolderDAO;
import com.logicaldoc.core.security.Tenant;
import com.logicaldoc.healdan.AbstractHealdanTestCase;
import com.logicaldoc.healdan.matter.Matter;
import com.logicaldoc.healdan.support.HealdanFixtures;
import com.logicaldoc.healdan.support.LogCapture;
import com.logicaldoc.util.spring.Context;

public class PreviewDocumentListenerTest extends AbstractHealdanTestCase {

	private HealdanFixtures fx;

	private Folder folder;

	@Override
	public void setUp() throws java.io.IOException, java.sql.SQLException, com.logicaldoc.util.plugin.PluginException {
		super.setUp();
		try {
			fx = new HealdanFixtures();
			Matter matter = fx.matter(fx.client(997, "Healdan"), 1, "Previews", fx.store("Main"), "Documents");
			folder = FolderDAO.get()
					.findByName(FolderDAO.get().findById(matter.getFolderId()), "Documents", Tenant.DEFAULT_ID, true)
					.get(0);
		} catch (Exception e) {
			throw new IllegalStateException(e);
		}
	}

	private static JdbcTemplate jdbc() {
		return new JdbcTemplate(Context.get(DataSource.class));
	}

	private static boolean queued(long id, String version) {
		return PreviewJobs.get().find(id, version).isPresent();
	}

	@Test
	public void testUploadQueuesPdfsAndPictures() throws Exception {
		for (String name : new String[] { "a.pdf", "B.PDF", "c.png", "d.jpeg", "e.tif" })
			assertTrue(name, queued(fx.upload(folder, name, "x", fx.admin()).getId(), "1.0"));
		for (String name : new String[] { "f.heic", "g.zip", "h.eml", "i.mp4" })
			assertFalse(name, queued(fx.upload(folder, name, "x", fx.admin()).getId(), "1.0"));
	}

	@Test
	public void testReplacingAPdfQueuesItsThumbnailAgain() throws Exception {
		Document a = fx.upload(folder, "a.pdf", "a", fx.admin());
		PreviewJobs.get().done(a.getId(), "1.0");

		replace(a, "1.0");

		assertTrue(queued(a.getId(), "1.0"));
	}

	@Test
	public void testUploadQueuesOffice() throws Exception {
		Document a = fx.upload(folder, "a.docx", "a", fx.admin());
		Document b = fx.upload(folder, "B.XLSX", "b", fx.admin());
		Document c = fx.upload(folder, "c.txt", "c", fx.admin());
		assertTrue(queued(a.getId(), "1.0"));
		assertTrue(queued(b.getId(), "1.0"));
		assertFalse(queued(c.getId(), "1.0"));
		assertEquals(2, jdbc().queryForObject("select count(*) from hd_preview_job", Integer.class).intValue());
	}

	@Test
	public void testUploadQueuesDrawings() throws Exception {
		Document a = fx.upload(folder, "a.odg", "a", fx.admin());
		Document b = fx.upload(folder, "b.vsdx", "b", fx.admin());
		Document c = fx.upload(folder, "c.otg", "c", fx.admin());
		assertTrue(queued(a.getId(), "1.0"));
		assertFalse(queued(b.getId(), "1.0"));
		assertFalse(queued(c.getId(), "1.0"));
	}

	@Test
	public void testCheckinQueuesNewVersion() throws Exception {
		Document a = fx.upload(folder, "a.docx", "a", fx.admin());
		DocumentManager.get().checkout(a.getId(), fx.documentHistory(fx.admin()));
		DocumentManager.get().checkin(a.getId(), new ByteArrayInputStream("v2".getBytes(StandardCharsets.UTF_8)),
				"a.docx", false, null, fx.documentHistory(fx.admin()));
		String version = DocumentDAO.get().findById(a.getId()).getFileVersion();
		assertEquals("1.1", version);
		assertTrue(queued(a.getId(), "1.0"));
		assertTrue(queued(a.getId(), version));
	}

	@Test
	public void testCopyQueuesTheCopy() throws Exception {
		Document a = fx.upload(folder, "a.docx", "a", fx.admin());
		Folder target = fx.folder(folder, "Copies");
		Document copy = DocumentManager.get()
				.copyToFolder(a, target, fx.documentHistory(fx.admin()), false, false, false).getDocument();
		assertTrue(copy.getId() != a.getId());
		assertTrue(queued(copy.getId(), copy.getFileVersion()));
	}

	@Test
	public void testReplaceFileQueuesCurrentVersion() throws Exception {
		Document a = fx.upload(folder, "a.docx", "a", fx.admin());
		// The upload queued it already; take it off so that the replace has to do it again
		PreviewJobs.get().done(a.getId(), "1.0");
		assertFalse(queued(a.getId(), "1.0"));

		File file = Files.createTempFile("replace", ".docx").toFile();
		try {
			Files.writeString(file.toPath(), "new");
			DocumentHistory transaction = fx.documentHistory(fx.admin());
			DocumentManager.get().replaceFile(a.getId(), "1.0", file, transaction);
		} finally {
			file.delete();
		}
		assertTrue(queued(a.getId(), "1.0"));
		assertEquals(1, PreviewJobs.get().due(Instant.now().plusSeconds(1), 10).size());
	}

	private void replace(Document doc, String fileVersion) throws Exception {
		File file = Files.createTempFile("replace", ".docx").toFile();
		try {
			Files.writeString(file.toPath(), "new");
			DocumentManager.get().replaceFile(doc.getId(), fileVersion, file, fx.documentHistory(fx.admin()));
		} finally {
			file.delete();
		}
	}

	@Test
	public void testReplacingAnOlderFileQueuesThatVersion() throws Exception {
		Document a = fx.upload(folder, "a.docx", "a", fx.admin());
		DocumentManager.get().checkout(a.getId(), fx.documentHistory(fx.admin()));
		DocumentManager.get().checkin(a.getId(), new ByteArrayInputStream("v2".getBytes(StandardCharsets.UTF_8)),
				"a.docx", false, null, fx.documentHistory(fx.admin()));
		PreviewJobs.get().done(a.getId(), "1.0");
		PreviewJobs.get().done(a.getId(), "1.1");

		replace(a, "1.0");

		// CE deleted 1.0's conversion, and 1.1's file didn't change
		assertTrue(queued(a.getId(), "1.0"));
		assertFalse(queued(a.getId(), "1.1"));
	}

	@Test
	public void testReplacingStartsAGivenUpJobOver() throws Exception {
		Document a = fx.upload(folder, "a.docx", "a", fx.admin());
		for (int i = 0; i < PreviewJobs.MAX_ATTEMPTS; i++)
			PreviewJobs.get().failed(a.getId(), "1.0", LibreOfficeRunner.timedOut(120, "a.docx"), Instant.now());

		replace(a, "1.0");

		PreviewJob job = PreviewJobs.get().find(a.getId(), "1.0").orElseThrow();
		assertEquals(0, job.attempts());
		assertEquals(null, job.lastError());
		assertEquals(1, PreviewJobs.get().due(Instant.now().plusSeconds(1), 10).size());
	}

	@Test
	public void testReplacedFileVersionReadFromTheComment() {
		Document doc = new Document();
		doc.setFileVersion("1.4");
		DocumentHistory transaction = new DocumentHistory();
		transaction.setComment("file version 1.2 - null");
		assertEquals("1.2", PreviewDocumentListener.replacedFileVersion(doc, transaction));
		// A comment that names no file version: the current one
		transaction.setComment("something else");
		assertEquals("1.4", PreviewDocumentListener.replacedFileVersion(doc, transaction));
		transaction.setComment(null);
		assertEquals("1.4", PreviewDocumentListener.replacedFileVersion(doc, transaction));
	}

	/**
	 * The listener's queueing runs inside the replace's own save, so its failure is swallowed in a savepoint and the
	 * save commits (spec section 7.3), on PostgreSQL as on MariaDB
	 */
	@Test
	public void testAReplacedFilesQueueFailureKeepsTheSave() throws Exception {
		Document a = fx.upload(folder, "a.docx", "a", fx.admin());
		byte[] replacement = "the replacement".getBytes(StandardCharsets.UTF_8);
		File file = Files.createTempFile("replace", ".docx").toFile();
		jdbc().execute("alter table hd_preview_job rename to hd_preview_job_away");
		try (LogCapture log = LogCapture.of(PreviewDocumentListener.class)) {
			Files.write(file.toPath(), replacement);
			DocumentManager.get().replaceFile(a.getId(), "1.0", file, fx.documentHistory(fx.admin()));

			assertTrue(log.lines().toString(), log.lines().stream()
					.anyMatch(l -> l.startsWith("WARN Cannot queue the preview of a replaced file: ")));
		} finally {
			jdbc().execute("alter table hd_preview_job_away rename to hd_preview_job");
			file.delete();
		}

		// The save committed: the record is the new file's, and the replace is in the history
		assertEquals(Long.valueOf(replacement.length), jdbc()
				.queryForObject("select ld_filesize from ld_document where ld_id = ?", Long.class, a.getId()));
		assertEquals(Integer.valueOf(1),
				jdbc().queryForObject("select count(*) from ld_history where ld_docid = ? and ld_event = ?",
						Integer.class, a.getId(), DocumentEvent.VERSION_REPLACED.toKey()));
	}

	@Test
	public void testListenerNeverBlocksTheSave() throws Exception {
		jdbc().execute("drop table hd_preview_job");
		try {
			Document e = fx.upload(folder, "e.docx", "e", fx.admin());
			assertTrue(e.getId() != 0L);
		} finally {
			jdbc().execute(
					"create table hd_preview_job (hd_docid bigint not null, hd_fileversion varchar(10) not null, hd_attempts int not null, hd_nexttry timestamp not null, hd_lasterror varchar(4000), hd_created timestamp not null, primary key (hd_docid, hd_fileversion))");
		}
	}
}
