// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.preview;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import javax.sql.DataSource;

import org.junit.Test;

import com.logicaldoc.core.document.Document;
import com.logicaldoc.core.document.DocumentDAO;
import com.logicaldoc.core.document.DocumentManager;
import com.logicaldoc.core.document.Version;
import com.logicaldoc.core.document.VersionDAO;
import com.logicaldoc.core.document.thumbnail.ThumbnailManager;
import com.logicaldoc.core.folder.Folder;
import com.logicaldoc.core.folder.FolderDAO;
import com.logicaldoc.core.security.Tenant;
import com.logicaldoc.core.store.Store;
import com.logicaldoc.core.store.StoreResource;
import com.logicaldoc.healdan.AbstractHealdanTestCase;
import com.logicaldoc.healdan.admin.jobs.JobView;
import com.logicaldoc.healdan.admin.jobs.Jobs;
import com.logicaldoc.healdan.matter.Matter;
import com.logicaldoc.healdan.support.HealdanFixtures;
import com.logicaldoc.healdan.support.LogCapture;
import com.logicaldoc.util.plugin.PluginException;
import com.logicaldoc.util.spring.Context;

public class PreviewWorkerTest extends AbstractHealdanTestCase {

	private static final String PATH = "converter.OfficeConverter.path";

	private static final String TIMEOUT = "converter.OfficeConverter.timeout";

	private static final String MAX_SIZE = "default.gui.preview.maxfilesize";

	/** After the jobs the uploads queue, which are due at the real time */
	private static final Instant T = Instant.now().plus(java.time.Duration.ofDays(1));

	private HealdanFixtures fx;

	private Folder folder;

	private final PreviewWorker worker = new PreviewWorker();

	@Override
	public void setUp() throws IOException, SQLException, PluginException {
		super.setUp();
		PreviewTests.clearStore();
		Context.get().getConfig().setProperty(TIMEOUT, "30");
		try {
			Context.get().getConfig().setProperty(PATH, FakeSoffice.ok().getPath());
			fx = new HealdanFixtures();
			Matter matter = fx.matter(fx.client(997, "Healdan"), 1, "Previews", fx.store("Main"), "Documents");
			folder = FolderDAO.get()
					.findByName(FolderDAO.get().findById(matter.getFolderId()), "Documents", Tenant.DEFAULT_ID, true)
					.get(0);
		} catch (Exception e) {
			throw new IllegalStateException(e);
		}
	}

	private static StoreResource pdfOf(Document doc, String fileVersion) throws Exception {
		return StoreResource.builder().document(doc).fileVersion(fileVersion).suffixPdfConversion().build();
	}

	private static boolean queued(Document doc, String version) {
		return PreviewJobs.get().find(doc.getId(), version).isPresent();
	}

	@Test
	public void testConvertsAndFinishes() throws Exception {
		Document a = fx.upload(folder, "a.docx", "a", fx.admin());
		assertTrue(queued(a, "1.0"));

		assertEquals(1, worker.runOnce(T));

		assertTrue(Store.get().exists(pdfOf(a, "1.0")));
		assertFalse(queued(a, "1.0"));
	}

	@Test
	public void testOlderVersionOfAnotherTypeConverts() throws Exception {
		Document a = fx.upload(folder, "a.docx", "a", fx.admin());
		DocumentManager.get().checkout(a.getId(), fx.documentHistory(fx.admin()));
		Document current = DocumentManager.get()
				.checkin(a.getId(), new ByteArrayInputStream("%PDF-1.4".getBytes(StandardCharsets.US_ASCII)), "a.pdf",
						false, null, fx.documentHistory(fx.admin()))
				.getDocument();
		assertEquals("a.pdf", current.getFileName());
		assertTrue(queued(a, "1.0"));
		// The PDF's own job, for its thumbnail
		PreviewJobs.get().done(a.getId(), "1.1");

		assertEquals(1, worker.runOnce(T));

		assertFalse(queued(a, "1.0"));
		byte[] converted = Store.get().getBytes(pdfOf(a, "1.0"));
		assertEquals("%PDF", new String(converted, 0, 4, StandardCharsets.US_ASCII));
	}

	/** What a file's thumbnail is made with instead of Poppler and ImageMagick, which the tests' machine may lack */
	private interface Render {
		void render(File src, File dest) throws IOException;
	}

	/** Has the thumbnails of an extension made by {@code render}; each test has a ThumbnailManager of its own */
	private static void thumbnailsBy(String extension, Render render) {
		ThumbnailManager.get().getBuilders().put(extension,
				(sid, document, fileVersion, src, dest, size, quality) -> render.render(src, dest));
	}

	/** A thumbnail that names its extension and holds the file it was made from */
	private static void echoThumbnailsOf(String extension) {
		thumbnailsBy(extension, (src, dest) -> Files.writeString(dest.toPath(),
				extension + " " + Files.readString(new File(src.getPath().replace("[0]", "")).toPath())));
	}

	private static StoreResource thumbnailOf(Document doc, String fileVersion) {
		return StoreResource.builder().docId(doc.getId()).fileVersion(fileVersion).suffixThumbnail().build();
	}

	private static String thumbnail(Document doc, String fileVersion) throws IOException {
		return new String(Store.get().getBytes(thumbnailOf(doc, fileVersion)), StandardCharsets.UTF_8);
	}

	@Test
	public void testPdfsAndPicturesGetThumbnailsWithoutLibreOffice() throws Exception {
		Context.get().getConfig().setProperty(PATH, "/nonexistent/soffice");
		echoThumbnailsOf("pdf");
		echoThumbnailsOf("png");
		Document pdf = fx.upload(folder, "A.PDF", "lease", fx.admin());
		Document png = fx.upload(folder, "b.png", "plan", fx.admin());

		assertEquals(2, worker.runOnce(T));

		assertEquals("pdf lease", thumbnail(pdf, "1.0"));
		assertEquals("png plan", thumbnail(png, "1.0"));
		assertFalse(queued(pdf, "1.0"));
		assertFalse(queued(png, "1.0"));
		assertFalse("no PDF is made of a picture", Store.get().exists(pdfOf(png, "1.0")));
	}

	/** A scan of 200 pages would otherwise be drawn whole for its first page */
	@Test
	public void testOnlyThePicturesFirstPageIsDrawn() throws Exception {
		List<String> drawn = new ArrayList<>();
		thumbnailsBy("tiff", (src, dest) -> {
			drawn.add(src.getName());
			Files.writeString(dest.toPath(), "x");
		});
		fx.upload(folder, "scan.tiff", "II", fx.admin());

		assertEquals(1, worker.runOnce(T));

		assertEquals(1, drawn.size());
		assertTrue(drawn.get(0), drawn.get(0).endsWith(".tiff[0]"));
	}

	@Test
	public void testOlderPdfOfAWordFileGetsAPdfsThumbnail() throws Exception {
		echoThumbnailsOf("pdf");
		Document a = fx.upload(folder, "a.pdf", "old", fx.admin());
		DocumentManager.get().checkout(a.getId(), fx.documentHistory(fx.admin()));
		DocumentManager.get().checkin(a.getId(), new ByteArrayInputStream("new".getBytes(StandardCharsets.UTF_8)),
				"a.docx", false, null, fx.documentHistory(fx.admin()));
		awaitVersion(a, "1.0");
		PreviewJobs.get().done(a.getId(), "1.1");

		assertEquals(1, worker.runOnce(T));

		assertEquals("pdf old", thumbnail(a, "1.0"));
	}

	/** CE saves a version's row in the background, a second or more after the document's */
	private static void awaitVersion(Document doc, String fileVersion) throws Exception {
		long deadline = System.currentTimeMillis() + 20000;
		while (VersionDAO.get().findByFileVersion(doc.getId(), fileVersion) == null
				&& System.currentTimeMillis() < deadline)
			Thread.sleep(100);
	}

	@Test
	public void testThumbnailWaitsOutAStorageOutage() throws Exception {
		thumbnailsBy("pdf", (src, dest) -> {
			throw new IOException(new com.logicaldoc.healdan.util.StorageUnreachableException("Main", true,
					new IOException("down")));
		});
		Document a = fx.upload(folder, "a.pdf", "a", fx.admin());

		assertEquals(1, worker.runOnce(T));

		assertEquals("no try is spent", 0, PreviewJobs.get().find(a.getId(), "1.0").orElseThrow().attempts());
		assertFalse(nextTry(a).isBefore(T.plus(java.time.Duration.ofMinutes(10))));
	}

	/** An Office file that is the newest job stops the round, and is due again as the pause ends */
	@Test
	public void testThumbnailsAreMadeWhileLibreOfficeIsUnavailable() throws Exception {
		Context.get().getConfig().setProperty(PATH, "/nonexistent/soffice");
		echoThumbnailsOf("pdf");
		Document pdf = fx.upload(folder, "a.pdf", "lease", fx.admin());
		Document older = fx.upload(folder, "b.docx", "b", fx.admin());
		Document newest = fx.upload(folder, "c.docx", "c", fx.admin());

		assertEquals("the newest pauses the Office files", 1, worker.runOnce(T));
		assertTrue(queued(pdf, "1.0"));
		assertEquals("the PDF alone", 1, worker.runOnce(T.plusSeconds(1)));

		assertEquals("pdf lease", thumbnail(pdf, "1.0"));
		assertFalse(queued(pdf, "1.0"));
		assertTrue(queued(older, "1.0"));
		assertTrue(queued(newest, "1.0"));
		assertEquals(0, worker.runOnce(T.plusSeconds(2)));
	}

	/** The type is the queued version's, not the current file's */
	@Test
	public void testDueJobsOfAKindGoByTheVersionsFile() throws Exception {
		Document a = fx.upload(folder, "a.pdf", "old", fx.admin());
		DocumentManager.get().checkout(a.getId(), fx.documentHistory(fx.admin()));
		DocumentManager.get().checkin(a.getId(), new ByteArrayInputStream("new".getBytes(StandardCharsets.UTF_8)),
				"a.docx", false, null, fx.documentHistory(fx.admin()));
		awaitVersion(a, "1.0");
		PreviewJobs.get().add(999999, "1.0", T);

		assertEquals(List.of("1.0"),
				PreviewJobs.get().due(T, 10, true).stream().map(PreviewJob::fileVersion).toList());
		assertEquals(Set.of("999999 1.0", a.getId() + " 1.1"), new HashSet<>(PreviewJobs.get().due(T, 10, false)
				.stream().map(j -> j.docId() + " " + j.fileVersion()).toList()));
	}

	/** The worker has read the old file when it is replaced: the thumbnail it then stores is the old one's */
	@Test
	public void testFileReplacedWhileItsThumbnailIsDrawnIsDrawnAgain() throws Exception {
		Document a = fx.upload(folder, "a.pdf", "old", fx.admin());
		thumbnailsBy("pdf", (src, dest) -> {
			PreviewJobs.get().requeue(a.getId(), "1.0", Instant.now());
			Files.writeString(dest.toPath(), "old");
		});

		assertEquals(1, worker.runOnce(T));

		assertTrue("the replaced file's job is kept", queued(a, "1.0"));
		echoThumbnailsOf("pdf");
		assertEquals(1, worker.runOnce(T));
		assertEquals("pdf old", thumbnail(a, "1.0"));
		assertFalse(queued(a, "1.0"));
	}

	@Test
	public void testAMissingProgramPausesTheThumbnailsAndCostsNoTry() throws Exception {
		String pdftoppm = "converter.PopplerConverter.pdftoppm";
		String before = Context.get().getConfig().getProperty(pdftoppm, "pdftoppm");
		Context.get().getConfig().setProperty(pdftoppm, "/nonexistent/pdftoppm");
		try (LogCapture capture = LogCapture.of(PreviewWorker.class)) {
			ThumbnailManager.get().getBuilders().put("pdf",
					new com.logicaldoc.core.document.thumbnail.PdfThumbnailBuilder());
			Document word = fx.upload(folder, "a.docx", "a", fx.admin());
			Document b = fx.upload(folder, "b.pdf", "b", fx.admin());
			Document c = fx.upload(folder, "c.pdf", "c", fx.admin());

			assertEquals("one probe", 1, worker.runOnce(T));
			assertEquals("the Office file alone", 1, worker.runOnce(T.plusSeconds(1)));
			assertEquals(0, worker.runOnce(T.plusSeconds(2)));

			assertFalse(queued(word, "1.0"));
			for (Document pdf : List.of(b, c))
				assertEquals(0, PreviewJobs.get().find(pdf.getId(), "1.0").orElseThrow().attempts());
			List<String> warnings = capture.lines().stream().filter(l -> l.startsWith("WARN ")).toList();
			assertEquals(warnings.toString(), 1, warnings.size());
			assertTrue(warnings.get(0), warnings.get(0).contains("/nonexistent/pdftoppm"));

			// The probe is due after the others, so they have their turn first
			echoThumbnailsOf("pdf");
			assertEquals(1, worker.runOnce(T.plus(java.time.Duration.ofMinutes(11))));
			assertEquals(1, worker.runOnce(T.plus(java.time.Duration.ofMinutes(21))));
			assertEquals("pdf b", thumbnail(b, "1.0"));
			assertEquals("pdf c", thumbnail(c, "1.0"));
		} finally {
			Context.get().getConfig().setProperty(pdftoppm, before);
		}
	}

	@Test
	public void testServersFaultsAreToldFromTheFiles() {
		for (String message : List.of("No space left on device",
				"Command pdftoppm -png is not allowed. Add it to allowed-commands.txt.",
				"Cannot run program \"convert\": error=2, No such file or directory"))
			assertTrue(message, FileThumbnails.isServersFault(new IOException("Thumbnail", new IOException(message))));
		assertFalse(FileThumbnails.isServersFault(new IOException("Empty thumbnail image")));
		assertFalse(FileThumbnails.isServersFault(new IOException((String) null)));
	}

	/** As a revoked key does: the file isn't at fault, and files elsewhere are read */
	@Test
	public void testThumbnailWaitsWhileItsStorageRefuses() throws Exception {
		echoThumbnailsOf("png");
		thumbnailsBy("pdf", (src, dest) -> {
			throw new com.logicaldoc.healdan.util.StorageFailingException("access denied");
		});
		Document png = fx.upload(folder, "a.png", "a", fx.admin());
		Document pdf = fx.upload(folder, "b.pdf", "b", fx.admin());

		assertEquals(2, worker.runOnce(T));

		assertEquals(0, PreviewJobs.get().find(pdf.getId(), "1.0").orElseThrow().attempts());
		assertFalse(nextTry(pdf).isBefore(T.plus(java.time.Duration.ofMinutes(10))));
		assertFalse(queued(png, "1.0"));
	}

	/** A PDF with a password, say: its preview works, so no administrator is told of a preview given up on */
	@Test
	public void testThumbnailThatCannotBeMadeIsDroppedAfterItsTries() throws Exception {
		thumbnailsBy("pdf", (src, dest) -> {
			throw new IOException("Incorrect password");
		});
		Document a = fx.upload(folder, "a.pdf", "a", fx.admin());

		try (LogCapture capture = LogCapture.of(PreviewWorker.class)) {
			for (int i = 1; i < PreviewJobs.MAX_ATTEMPTS; i++) {
				assertEquals(1, worker.runOnce(T.plus(java.time.Duration.ofHours(2L * i))));
				assertEquals(i, PreviewJobs.get().find(a.getId(), "1.0").orElseThrow().attempts());
			}
			assertEquals(1, worker.runOnce(T.plus(java.time.Duration.ofDays(1))));

			List<String> warnings = capture.lines().stream().filter(l -> l.startsWith("WARN ")).toList();
			assertEquals(warnings.toString(), 1, warnings.size());
			assertTrue(warnings.get(0), warnings.get(0).contains("Incorrect password"));
		}
		assertFalse(queued(a, "1.0"));
		assertEquals(0, PreviewJobs.get().countGivenUp());
		assertFalse(Store.get().exists(thumbnailOf(a, "1.0")));
	}

	@Test
	public void testConvertsInTheBackground() throws Exception {
		Document a = fx.upload(folder, "a.docx", "a", fx.admin());
		File log = new File("target/fake-soffice/worker-background.log");
		Files.deleteIfExists(log.toPath());
		Files.createFile(log.toPath());
		Context.get().getConfig().setProperty(PATH, FakeSoffice.slow(2, log).getPath());
		File held = Files.createTempFile(new File("target").toPath(), "held", ".docx").toFile();
		Files.writeString(held.toPath(), "x");
		LibreOfficeRunner runner = LibreOfficeRunner.get();
		ExecutorService pool = Executors.newSingleThreadExecutor();
		try {
			// Another background conversion holds the single background permit
			Future<?> other = pool.submit(() -> runner.inBackground((Callable<Void>) () -> {
				runner.toPdf(held, OfficeFormats.Kind.TEXT, new File(held.getPath() + ".pdf"));
				return null;
			}));
			long deadline = System.currentTimeMillis() + 10000;
			while (Files.readAllLines(log.toPath()).isEmpty() && System.currentTimeMillis() < deadline)
				Thread.sleep(50);

			assertEquals(1, worker.runOnce(T));
			other.get(30, TimeUnit.SECONDS);
		} finally {
			pool.shutdownNow();
		}

		// The worker's conversion waited for the permit, though a slot was free
		List<String> kinds = Files.readAllLines(log.toPath()).stream().map(l -> l.split(" ")[0]).toList();
		assertEquals(List.of("start", "end", "start", "end"), kinds);
		assertTrue(Store.get().exists(pdfOf(a, "1.0")));
	}

	@Test
	public void testDeletedDocumentDropped() throws Exception {
		Document a = fx.upload(folder, "a.docx", "a", fx.admin());
		DocumentDAO.get().delete(a.getId());

		assertEquals(1, worker.runOnce(T));

		assertFalse(queued(a, "1.0"));
		assertFalse(Store.get().exists(pdfOf(a, "1.0")));
	}

	@Test
	public void testOversizeDropped() throws Exception {
		Context.get().getConfig().setProperty(MAX_SIZE, "1");
		try {
			Document big = fx.upload(folder, "big.docx", "x".repeat(1_100_000), fx.admin());

			assertEquals(1, worker.runOnce(T));

			assertFalse(queued(big, "1.0"));
			assertFalse(Store.get().exists(pdfOf(big, "1.0")));
		} finally {
			Context.get().getConfig().setProperty(MAX_SIZE, "0");
		}
	}

	@Test
	public void testPlaceholdersCleared() throws Exception {
		byte[] placeholder;
		try (InputStream in = getClass().getResourceAsStream("/pdf/notavailable.pdf")) {
			placeholder = in.readAllBytes();
		}
		Document a = fx.upload(folder, "a.docx", "a", fx.admin());
		DocumentManager.get().checkout(a.getId(), fx.documentHistory(fx.admin()));
		DocumentManager.get().checkin(a.getId(), new ByteArrayInputStream("v2".getBytes(StandardCharsets.UTF_8)),
				"a.docx", false, null, fx.documentHistory(fx.admin()));
		PreviewJobs.get().done(a.getId(), "1.0");
		assertTrue(queued(a, "1.1"));
		for (String v : new String[] { "1.0", "1.1" })
			Store.get().store(new ByteArrayInputStream(placeholder), pdfOf(a, v));

		assertEquals(1, worker.runOnce(T));

		byte[] converted = Store.get().getBytes(pdfOf(a, "1.1"));
		assertEquals("%PDF", new String(converted, 0, 4, StandardCharsets.US_ASCII));
		assertFalse(PreviewWorker.isPlaceholder(converted));
		assertTrue(PreviewWorker.isPlaceholder(placeholder));
		assertFalse(Store.get().exists(pdfOf(a, "1.0")));
		assertFalse(queued(a, "1.1"));
	}

	@Test
	public void testFailureRetriesAndMovesOn() throws Exception {
		Context.get().getConfig().setProperty(PATH, FakeSoffice.hangIfContains("HANGME").getPath());
		Context.get().getConfig().setProperty(TIMEOUT, "2");
		Document a = fx.upload(folder, "a.docx", "HANGME", fx.admin());
		Document b = fx.upload(folder, "b.docx", "fine", fx.admin());

		assertEquals(2, worker.runOnce(Instant.now().plusSeconds(1)));

		PreviewJob job = PreviewJobs.get().find(a.getId(), "1.0").orElseThrow();
		assertEquals(1, job.attempts());
		assertTrue(job.lastError(), job.lastError().contains("timed out"));
		assertTrue(Store.get().exists(pdfOf(b, "1.0")));
		assertFalse(queued(b, "1.0"));
	}

	@Test
	public void testTimedOutJobStillRetried() throws Exception {
		Document a = fx.upload(folder, "a.docx", "a", fx.admin());
		PreviewJobs.get().failed(a.getId(), "1.0", "LibreOffice timed out after 120 s converting a.docx",
				Instant.now());

		assertEquals(1, worker.runOnce(T));

		assertTrue(Store.get().exists(pdfOf(a, "1.0")));
		assertFalse(queued(a, "1.0"));
	}

	private static java.time.Instant nextTry(Document doc) {
		return new org.springframework.jdbc.core.JdbcTemplate(Context.get(javax.sql.DataSource.class))
				.queryForObject("select hd_nexttry from hd_preview_job where hd_docid = ?", java.sql.Timestamp.class,
						doc.getId())
				.toInstant();
	}

	@Test
	public void testUnavailableLibreOfficePausesTheWorker() throws Exception {
		Document a = fx.upload(folder, "a.docx", "a", fx.admin());
		Document b = fx.upload(folder, "b.docx", "b", fx.admin());
		Context.get().getConfig().setProperty(PATH, "/nonexistent/soffice");
		java.time.Duration tenMinutes = java.time.Duration.ofMinutes(10);
		Instant aBefore = nextTry(a);
		Instant bBefore = nextTry(b);

		try (LogCapture capture = LogCapture.of(PreviewWorker.class)) {
			// One probe: the first job is postponed and the round stops
			assertEquals(1, worker.runOnce(T));
			assertEquals(1, capture.lines().stream()
					.filter(l -> l.startsWith("WARN LibreOffice isn't available, Office previews are paused")).count());
			// While paused, no job is touched and nothing is logged
			assertEquals(0, worker.runOnce(T.plus(java.time.Duration.ofMinutes(1))));
			assertEquals(1, capture.lines().stream()
					.filter(l -> l.startsWith("WARN LibreOffice isn't available, Office previews are paused")).count());
		}

		// The probe takes the newest due job; the other keeps its try and its next try
		Document probed = nextTry(b).isAfter(bBefore) ? b : a;
		Document other = probed == b ? a : b;
		Instant otherBefore = probed == b ? aBefore : bBefore;
		assertEquals(0, PreviewJobs.get().find(probed.getId(), "1.0").orElseThrow().attempts());
		assertEquals(0, PreviewJobs.get().find(other.getId(), "1.0").orElseThrow().attempts());
		assertEquals(otherBefore, nextTry(other));
		Instant next = nextTry(probed);
		assertTrue(next + " vs " + T, !next.isBefore(T.plus(tenMinutes)));
		assertTrue(next + " vs " + T, next.isBefore(T.plus(java.time.Duration.ofMinutes(11))));

		// Once LibreOffice is there, a round after the pause converts them
		Context.get().getConfig().setProperty(PATH, FakeSoffice.ok().getPath());
		assertEquals(2, worker.runOnce(T.plus(java.time.Duration.ofMinutes(11))));
		assertTrue(Store.get().exists(pdfOf(a, "1.0")));
		assertTrue(Store.get().exists(pdfOf(b, "1.0")));
		assertFalse(queued(a, "1.0"));
		assertFalse(queued(b, "1.0"));
	}

	@Test
	public void testStorageUnreachablePostpones() throws Exception {
		Document a = fx.upload(folder, "a.docx", "a", fx.admin());
		Document b = fx.upload(folder, "b.docx", "b", fx.admin());
		Set<Long> tried = new HashSet<>();
		PreviewWorker unreachable = new PreviewWorker() {
			@Override
			void convert(Document doc, Version version, String fileVersion) throws Exception {
				tried.add(doc.getId());
				if (doc.getId() == a.getId())
					throw new IllegalStateException("Cannot convert", new com.logicaldoc.healdan.util.StorageUnreachableException("Main", true, new IOException("down")));
				super.convert(doc, version, fileVersion);
			}
		};
		Instant aBefore = nextTry(a);

		try (LogCapture capture = LogCapture.of(PreviewWorker.class)) {
			assertEquals("the other job still runs", 2, unreachable.runOnce(T));
			assertTrue(capture.lines().toString(), capture.lines().stream().noneMatch(l -> l.contains("Giving up")));
		}

		assertEquals(Set.of(a.getId(), b.getId()), tried);
		assertEquals("no try is spent", 0, PreviewJobs.get().find(a.getId(), "1.0").orElseThrow().attempts());
		Instant next = nextTry(a);
		assertTrue(next + " vs " + T, !next.isBefore(T.plus(java.time.Duration.ofMinutes(10))));
		assertTrue(next + " vs " + T, next.isBefore(T.plus(java.time.Duration.ofMinutes(11))));
		assertTrue(aBefore.isBefore(next));
		assertFalse(queued(b, "1.0"));
		assertTrue(Store.get().exists(pdfOf(b, "1.0")));
		// Only the file in the cloud waits: the others' round isn't paused
		assertEquals(0, unreachable.runOnce(T.plus(java.time.Duration.ofMinutes(5))));
	}

	@Test
	public void testStillUnavailableAfterThePausePausesAgain() throws Exception {
		fx.upload(folder, "a.docx", "a", fx.admin());
		fx.upload(folder, "b.docx", "b", fx.admin());
		Context.get().getConfig().setProperty(PATH, "/nonexistent/soffice");

		try (LogCapture capture = LogCapture.of(PreviewWorker.class)) {
			assertEquals(1, worker.runOnce(T));
			assertEquals(0, worker.runOnce(T.plus(java.time.Duration.ofMinutes(9))));
			// One probe and one warning per pause
			assertEquals(1, worker.runOnce(T.plus(java.time.Duration.ofMinutes(11))));
			assertEquals(0, worker.runOnce(T.plus(java.time.Duration.ofMinutes(12))));
			assertEquals(2, capture.lines().stream()
					.filter(l -> l.startsWith("WARN LibreOffice isn't available, Office previews are paused")).count());
		}
	}

	@Test
	public void testMissingDocumentRetried() {
		PreviewJobs.get().add(999999, "1.0", T);

		assertEquals(1, worker.runOnce(T));

		PreviewJob job = PreviewJobs.get().find(999999, "1.0").orElseThrow();
		assertEquals(1, job.attempts());
		assertEquals("document not found", job.lastError());
	}

	@Test
	public void testGivingUpIsLogged() {
		PreviewJobs jobs = PreviewJobs.get();
		jobs.add(999999, "1.0", T);
		for (int i = 1; i < PreviewJobs.MAX_ATTEMPTS; i++)
			jobs.failed(999999, "1.0", "document not found", T);

		try (LogCapture capture = LogCapture.of(PreviewWorker.class)) {
			assertEquals(1, worker.runOnce(T.plus(java.time.Duration.ofHours(2))));

			List<String> warnings = capture.lines().stream().filter(l -> l.startsWith("WARN Giving up")).toList();
			assertEquals(1, warnings.size());
			assertTrue(warnings.get(0), warnings.get(0).contains("999999"));
			assertTrue(warnings.get(0), warnings.get(0).contains("document not found"));
		}
		assertEquals(PreviewJobs.MAX_ATTEMPTS, jobs.find(999999, "1.0").orElseThrow().attempts());
	}

	@Test
	public void testFailureToRecordAFailureMovesOn() {
		PreviewJobs.get().add(999998, "1.0", T);
		PreviewJobs.get().add(999999, "1.0", T);
		Set<Long> tried = new HashSet<>();
		PreviewJobs broken = new PreviewJobs(Context.get(DataSource.class)) {
			@Override
			public void failed(long docId, String fileVersion, String error, Instant now) {
				tried.add(docId);
				throw new IllegalStateException("cannot write");
			}
		};
		PreviewWorker worker = new PreviewWorker() {
			@Override
			PreviewJobs jobs() {
				return broken;
			}
		};

		assertEquals(2, worker.runOnce(T));

		assertEquals(Set.of(999998L, 999999L), tried);
	}

	@Test
	public void testJobsSurviveRestart() throws Exception {
		Document a = fx.upload(folder, "a.docx", "a", fx.admin());

		PreviewWorker restarted = new PreviewWorker();
		assertEquals(1, restarted.runOnce(Instant.now().plusSeconds(1)));

		assertTrue(Store.get().exists(pdfOf(a, "1.0")));
	}

	@Test
	public void testErrorFailsTheJobAndTheQueueMovesOn() throws Exception {
		Document a = fx.upload(folder, "a.docx", "a", fx.admin());
		Document b = fx.upload(folder, "b.docx", "b", fx.admin());
		PreviewWorker erroring = new PreviewWorker() {
			@Override
			void convert(Document doc, Version version, String fileVersion) throws Exception {
				if (doc.getId() == a.getId())
					throw new LinkageError("broken");
				super.convert(doc, version, fileVersion);
			}
		};

		assertEquals(2, erroring.runOnce(T));

		PreviewJob job = PreviewJobs.get().find(a.getId(), "1.0").orElseThrow();
		assertEquals(1, job.attempts());
		assertEquals("broken", job.lastError());
		assertFalse(queued(b, "1.0"));
		assertTrue(Store.get().exists(pdfOf(b, "1.0")));
	}

	@Test
	public void testRetryDelayCountsFromTheFailure() throws Exception {
		Context.get().getConfig().setProperty(PATH, FakeSoffice.hang().getPath());
		Context.get().getConfig().setProperty(TIMEOUT, "2");
		Document a = fx.upload(folder, "a.docx", "a", fx.admin());

		assertEquals(1, worker.runOnce(T));

		java.sql.Timestamp next = new org.springframework.jdbc.core.JdbcTemplate(
				Context.get(javax.sql.DataSource.class)).queryForObject(
						"select hd_nexttry from hd_preview_job where hd_docid = ?", java.sql.Timestamp.class, a.getId());
		// The conversion took the 2 s timeout, so the retry is more than a minute after the round's time
		assertTrue(next.toInstant() + " vs " + T, next.toInstant().isAfter(T.plusSeconds(61)));
	}

	private static void giveUp(Document doc, String error) {
		for (int i = 0; i < PreviewJobs.MAX_ATTEMPTS; i++)
			PreviewJobs.get().failed(doc.getId(), "1.0", error, Instant.now());
	}

	@Test
	public void testGivenUpTimeoutRetriedOnceTheTimeoutIsRaised() throws Exception {
		Document a = fx.upload(folder, "a.docx", "a", fx.admin());
		giveUp(a, LibreOfficeRunner.timedOut(20, "a.docx"));

		// The timeout is 30 s now
		try (LogCapture capture = LogCapture.of(PreviewWorker.class)) {
			assertEquals(1, worker.runOnce(T));
			assertEquals(1, capture.lines().stream().filter(l -> l.startsWith("INFO Trying 1 given-up previews again"))
					.count());
		}

		assertTrue(Store.get().exists(pdfOf(a, "1.0")));
		assertFalse(queued(a, "1.0"));
	}

	@Test
	public void testGivenUpTimeoutRetriedOnlyOnce() throws Exception {
		Context.get().getConfig().setProperty(PATH, FakeSoffice.hang().getPath());
		Context.get().getConfig().setProperty(TIMEOUT, "2");
		Document a = fx.upload(folder, "a.docx", "a", fx.admin());
		giveUp(a, LibreOfficeRunner.timedOut(1, "a.docx"));

		// One more try, which times out under the new timeout
		assertEquals(1, worker.runOnce(T));
		PreviewJob job = PreviewJobs.get().find(a.getId(), "1.0").orElseThrow();
		assertEquals(PreviewJobs.MAX_ATTEMPTS, job.attempts());
		assertTrue(job.lastError(), job.lastError().contains("timed out after 2 s"));

		// Given up again: neither this worker nor a restarted one tries it
		assertEquals(0, worker.runOnce(T.plus(java.time.Duration.ofDays(1))));
		assertEquals(0, new PreviewWorker().runOnce(T.plus(java.time.Duration.ofDays(1))));
	}

	@Test
	public void testGivenUpTimeoutNotRetriedAtTheSameTimeout() throws Exception {
		Document a = fx.upload(folder, "a.docx", "a", fx.admin());
		giveUp(a, LibreOfficeRunner.timedOut(30, "a.docx"));

		assertEquals(0, worker.runOnce(T));

		assertEquals(PreviewJobs.MAX_ATTEMPTS, PreviewJobs.get().find(a.getId(), "1.0").orElseThrow().attempts());
		assertFalse(Store.get().exists(pdfOf(a, "1.0")));
	}

	@Test
	public void testStopMidConversionKeepsTheJob() throws Exception {
		File log = new File("target/fake-soffice/worker-stop.log");
		Files.deleteIfExists(log.toPath());
		Files.createFile(log.toPath());
		Context.get().getConfig().setProperty(PATH, FakeSoffice.slow(20, log).getPath());
		Document a = fx.upload(folder, "a.docx", "a", fx.admin());

		Thread round = new Thread(() -> worker.runOnce(T));
		round.start();
		long deadline = System.currentTimeMillis() + 10000;
		while (Files.readAllLines(log.toPath()).isEmpty() && System.currentTimeMillis() < deadline)
			Thread.sleep(50);
		assertEquals(1, Files.readAllLines(log.toPath()).size());
		round.interrupt();
		round.join(10000);
		assertFalse(round.isAlive());

		// Stopping says nothing about the file: no try is counted
		PreviewJob job = PreviewJobs.get().find(a.getId(), "1.0").orElseThrow();
		assertEquals(0, job.attempts());
		assertEquals(null, job.lastError());
		assertFalse(Store.get().exists(pdfOf(a, "1.0")));
	}

	/** Each round reports to the background jobs' status (Admin app spec section 9.5), as the loop's do */
	@Test
	public void testARoundReportsToTheJobList() throws Exception {
		Jobs jobs = Context.get(Jobs.class);
		Instant before = Instant.now();
		assertEquals(0, worker.runOnce(T));

		JobView idle = jobs.one(PreviewWorker.JOB);
		assertFalse(idle.lastStart().isBefore(before));
		assertFalse(idle.lastEnd().isBefore(idle.lastStart()));
		assertEquals(JobView.SUCCEEDED, idle.result());
		assertFalse(idle.running());
		// Nothing was due, so the loop sleeps 5 seconds: worked out after the round began and before its end
		assertWithin(idle.lastStart().plusSeconds(5), idle.nextRun(), idle.lastEnd().plusSeconds(5));

		Document a = fx.upload(folder, "a.docx", "a", fx.admin());
		assertEquals(1, worker.runOnce(T));
		JobView worked = jobs.one(PreviewWorker.JOB);
		// A round that worked is followed at once
		assertWithin(worked.lastStart(), worked.nextRun(), worked.lastEnd());
		assertTrue(Store.get().exists(pdfOf(a, "1.0")));

		PreviewJobs unreadable = new PreviewJobs(Context.get(DataSource.class)) {
			@Override
			public List<PreviewJob> due(Instant now, int limit) {
				throw new IllegalStateException("The queue can't be read");
			}
		};
		PreviewWorker failing = new PreviewWorker() {
			@Override
			PreviewJobs jobs() {
				return unreadable;
			}
		};
		try {
			failing.runOnce(T);
			org.junit.Assert.fail("the round's failure goes on to the loop, which logs it");
		} catch (IllegalStateException expected) {
			// As before
		}
		JobView failed = jobs.one(PreviewWorker.JOB);
		assertEquals(JobView.FAILED, failed.result());
		assertEquals("IllegalStateException: The queue can't be read", failed.error());
		assertFalse(failed.running());
		assertWithin(failed.lastStart().plusSeconds(5), failed.nextRun(), failed.lastEnd().plusSeconds(5));
	}

	/** Asserts a time is at or after one and at or before another, which no pause on a busy machine changes */
	private static void assertWithin(Instant low, Instant value, Instant high) {
		assertFalse(value + " before " + low, value.isBefore(low));
		assertFalse(value + " after " + high, value.isAfter(high));
	}
}
