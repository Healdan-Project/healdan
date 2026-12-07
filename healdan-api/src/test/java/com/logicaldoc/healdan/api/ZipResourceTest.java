// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.ByteArrayInputStream;
import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.attribute.FileTime;
import java.util.Date;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipFile;
import java.util.zip.ZipInputStream;

import org.apache.commons.io.FileUtils;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.springframework.beans.factory.support.DefaultListableBeanFactory;
import org.springframework.context.support.GenericApplicationContext;
import org.springframework.mock.web.MockHttpSession;

import com.fasterxml.jackson.databind.JsonNode;
import com.logicaldoc.core.document.Document;
import com.logicaldoc.core.document.DocumentDAO;
import com.logicaldoc.core.folder.Folder;
import com.logicaldoc.core.folder.FolderDAO;
import com.logicaldoc.core.security.Permission;
import com.logicaldoc.core.security.Tenant;
import com.logicaldoc.core.security.user.Group;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.core.store.FSStore;
import com.logicaldoc.core.store.Store;
import com.logicaldoc.core.store.StoreResource;
import com.logicaldoc.healdan.setting.HealdanSettings;
import com.logicaldoc.healdan.stamp.StampFixtures;
import com.logicaldoc.healdan.support.HealdanFixtures;
import com.logicaldoc.healdan.support.LogCapture;
import com.logicaldoc.healdan.util.CacheEvictor;
import com.logicaldoc.healdan.util.StorageUnreachableException;
import com.logicaldoc.util.spring.Context;

/**
 * {@code GET /v1/zip/plan} and {@code GET /v1/zip}: several documents, or a
 * folder's tree, as one archive (user app gaps spec section 8).
 * <p>
 * Matter 998.1's Documents holds {@code one.txt}, {@code two.txt},
 * {@code three.txt} and {@code Old Drafts/{a.docx, Sub/{b.pdf}, Hidden/{c.docx}}}.
 * Clerk reads, downloads and exports in the Store, but can't read
 * {@code Hidden} (its own permissions grant only Partners) and has no Download
 * on {@code three.txt} (a row of its own). Read Only has the Read Only level
 * in the Store: no Export.
 */
public class ZipResourceTest extends ApiTestCase {

	private User clerk;

	private User readOnly;

	private Folder store;

	private Folder workspace;

	private Folder documents;

	private Folder oldDrafts;

	private Document one;

	private Document two;

	private Document three;

	private Document a;

	private Document b;

	private Document c;

	private String token;

	@Before
	public void createLayout() throws Exception {
		// Ids restart with each test's database, so files of earlier tests would be read unseen
		FileUtils.deleteDirectory(((FSStore) Store.get()).getRoot());
		clerk = fx.user("clerk");
		readOnly = fx.user("readonly");
		User boss = fx.user("boss", "admin");
		Group partners = fx.group("partners");
		store = fx.store("Client Work");
		fx.grant(store, clerk.getUserGroup(), Permission.READ, Permission.DOWNLOAD, Permission.PREVIEW,
				Permission.EXPORT);
		fx.grant(store, readOnly.getUserGroup(), Permission.READ, Permission.PREVIEW, Permission.DOWNLOAD,
				Permission.PRINT, Permission.EMAIL);
		fx.grant(store, partners, Permission.READ, Permission.DOWNLOAD, Permission.EXPORT);
		workspace = FolderDAO.get()
				.findById(fx.matter(fx.client(998, "Healdan"), 1, "Demo", store, "Documents").getFolderId(), true);
		documents = FolderDAO.get().findByName(workspace, "Documents", Tenant.DEFAULT_ID, true).get(0);
		oldDrafts = fx.folder(documents, "Old Drafts");
		Folder sub = fx.folder(oldDrafts, "Sub");
		Folder hidden = fx.folder(oldDrafts, "Hidden");
		Folder own = FolderDAO.get().findById(hidden.getId(), true);
		own.setSecurityRef(null);
		own.getAccessControlList().clear();
		FolderDAO.get().store(own, fx.folderHistory(fx.admin()));
		fx.grant(hidden, partners, Permission.READ, Permission.DOWNLOAD);

		one = fx.upload(documents, "one.txt", "the one file", boss);
		two = fx.upload(documents, "two.txt", "the two file", boss);
		three = fx.upload(documents, "three.txt", "the three file", boss);
		a = fx.upload(oldDrafts, "a.docx", StampFixtures.docx("#4 v1.0"), boss);
		b = fx.upload(sub, "b.pdf", "the b file".getBytes(StandardCharsets.UTF_8), boss);
		c = fx.upload(hidden, "c.docx", StampFixtures.docx("#6 v1.0"), boss);
		awaitAsyncWork();
		fx.documentRow(three.getId(), clerk.getUserGroup().getId(), Permission.READ);
		Context.get(CacheEvictor.class).evictDocuments(List.of(three.getId()));
		token = signIn(clerk);
	}

	@After
	public void putBackTheSeams() {
		ZipPlan.maxFolders = FolderCopies.MAX_FOLDERS;
		ZipResource.storeOf = STORE_OF;
	}

	/** The way a folder's Store is found, as the class has it */
	private static final ZipResource.StoreOf STORE_OF = ZipResource.storeOf;

	@Test
	public void documentsNeedOnlyDownload() throws Exception {
		String as = signIn(readOnly);
		String query = query(List.of(one, two), List.of());

		ApiResponse plan = get("/api/v1/zip/plan" + query).token(as).send();
		assertEquals(plan.toString(), 200, plan.status());
		assertEquals("Documents.zip", plan.json().path("name").textValue());
		assertEquals(2, plan.json().path("documents").asInt());
		assertEquals(0, plan.json().path("leftOut").asInt());
		assertEquals(size(one) + size(two), plan.json().path("bytes").asLong());

		ApiResponse zip = get("/api/v1/zip" + query).token(as).send();
		assertEquals(zip.toString(), 200, zip.status());
		assertTrue(zip.header("Content-Type"), zip.header("Content-Type").startsWith("application/zip"));
		Map<String, String> entries = entries(zip);
		assertEquals(List.of("one.txt", "two.txt"), List.copyOf(entries.keySet()));
		assertEquals("the one file", entries.get("one.txt"));
		assertEquals("the two file", entries.get("two.txt"));
	}

	@Test
	public void leavesOutWhatCantBeDownloaded() throws Exception {
		String query = query(List.of(one, two, three), List.of());

		JsonNode plan = get("/api/v1/zip/plan" + query).token(token).send().json();
		assertEquals(2, plan.path("documents").asInt());
		assertEquals(1, plan.path("leftOut").asInt());

		ApiResponse zip = get("/api/v1/zip" + query).token(token).send();
		assertEquals(zip.toString(), 200, zip.status());
		assertEquals(List.of("one.txt", "two.txt"), List.copyOf(entries(zip).keySet()));
	}

	@Test
	public void aProtectedDocumentIsLeftOut() throws Exception {
		HealdanFixtures.protectFromBefore(two, "secret");
		String query = query(List.of(one, two), List.of());

		JsonNode plan = get("/api/v1/zip/plan" + query).token(token).send().json();
		assertEquals(1, plan.path("documents").asInt());
		assertEquals(1, plan.path("leftOut").asInt());
		assertEquals(List.of("one.txt"), List.copyOf(entries(get("/api/v1/zip" + query).token(token).send()).keySet()));
	}

	@Test
	public void noneLeftIsForbidden() {
		String query = query(List.of(three), List.of());

		for (String route : List.of("/api/v1/zip/plan", "/api/v1/zip")) {
			ApiResponse refused = get(route + query).token(token).send();
			assertEquals(refused.toString(), 403, refused.status());
			assertEquals("forbidden", refused.code());
		}
	}

	@Test
	public void anUnreadableItemIsNotFound() {
		String as = signIn(readOnly);
		Folder hidden = folder(oldDrafts, "Hidden");

		assertEquals(404, get("/api/v1/zip/plan" + query(List.of(c), List.of())).token(token).send().status());
		assertEquals(404, get("/api/v1/zip/plan?folder=" + hidden.getId()).token(as).send().status());
		assertEquals(404, get("/api/v1/zip?doc=999999").token(token).send().status());
	}

	@Test
	public void aFolderNeedsExport() {
		String as = signIn(readOnly);

		for (String query : List.of("?folder=" + oldDrafts.getId(),
				query(List.of(one), List.of(oldDrafts)))) {
			for (String route : List.of("/api/v1/zip/plan", "/api/v1/zip")) {
				ApiResponse refused = get(route + query).token(as).send();
				assertEquals(refused.toString(), 403, refused.status());
				assertEquals("forbidden", refused.code());
				assertEquals("no-export", refused.json().path("cause").textValue());
			}
		}
		// Documents alone need only Download
		assertEquals(200, get("/api/v1/zip" + query(List.of(one), List.of())).token(as).send().status());
	}

	@Test
	public void aFoldersTreeGoesUnderItsName() throws Exception {
		String query = "?folder=" + oldDrafts.getId();

		JsonNode plan = get("/api/v1/zip/plan" + query).token(token).send().json();
		assertEquals(2, plan.path("documents").asInt());
		// Hidden; what is inside it isn't counted
		assertEquals(1, plan.path("leftOut").asInt());
		assertEquals(size(a) + size(b), plan.path("bytes").asLong());

		ApiResponse zip = get("/api/v1/zip" + query).token(token).send();
		assertEquals(zip.toString(), 200, zip.status());
		Map<String, String> entries = entries(zip);
		assertEquals(List.of("Old Drafts/", "Old Drafts/a.docx", "Old Drafts/Sub/", "Old Drafts/Sub/b.pdf"),
				List.copyOf(entries.keySet()));
		assertEquals("the b file", entries.get("Old Drafts/Sub/b.pdf"));
		for (String name : entries.keySet())
			assertFalse(name, name.contains("Hidden") || name.contains("c.docx"));
	}

	@Test
	public void foldersAndDocumentsTogether() throws Exception {
		String query = query(List.of(one, three), List.of(oldDrafts));

		JsonNode plan = get("/api/v1/zip/plan" + query).token(token).send().json();
		assertEquals(3, plan.path("documents").asInt());
		assertEquals(2, plan.path("leftOut").asInt());

		ApiResponse zip = get("/api/v1/zip" + query).token(token).send();
		assertEquals(List.of("one.txt", "Old Drafts/", "Old Drafts/a.docx", "Old Drafts/Sub/", "Old Drafts/Sub/b.pdf"),
				List.copyOf(entries(zip).keySet()));
	}

	@Test
	public void aSearchFolderIsLeftOut() throws Exception {
		Folder search = fx.searchFolder(documents, "Leases");
		fx.searchFolder(oldDrafts, "Inner Search");
		String query = query(List.of(one), List.of(search));

		JsonNode plan = get("/api/v1/zip/plan" + query).token(token).send().json();
		assertEquals(1, plan.path("documents").asInt());
		assertEquals(1, plan.path("leftOut").asInt());
		// Inside a folder too
		JsonNode tree = get("/api/v1/zip/plan?folder=" + oldDrafts.getId()).token(token).send().json();
		assertEquals(2, tree.path("leftOut").asInt());
	}

	@Test
	public void twoOfOneNameAreKeptApart() throws Exception {
		Document again = fx.upload(oldDrafts, "One.txt", "another one", fx.admin());
		awaitAsyncWork();

		ApiResponse zip = get("/api/v1/zip" + query(List.of(one, again), List.of())).token(token).send();

		assertEquals(zip.toString(), 200, zip.status());
		Map<String, String> entries = entries(zip);
		assertEquals(List.of("one.txt", "One (2).txt"), List.copyOf(entries.keySet()));
		assertEquals("another one", entries.get("One (2).txt"));
	}

	@Test
	public void namesTheArchive() throws Exception {
		ApiResponse folder = get("/api/v1/zip?folder=" + oldDrafts.getId()).token(token).send();
		assertEquals("Old Drafts.zip",
				get("/api/v1/zip/plan?folder=" + oldDrafts.getId()).token(token).send().json().path("name").textValue());
		assertEquals(DocumentResource.disposition("Old Drafts.zip"), folder.header("Content-Disposition"));

		String query = query(List.of(one), List.of(oldDrafts));
		assertEquals("Documents.zip", get("/api/v1/zip/plan" + query).token(token).send().json().path("name").textValue());
		assertEquals(DocumentResource.disposition("Documents.zip"),
				get("/api/v1/zip" + query).token(token).send().header("Content-Disposition"));
		assertEquals("Documents.zip", get("/api/v1/zip/plan" + query(List.of(one), List.of())).token(token).send()
				.json().path("name").textValue());
	}

	@Test
	public void refusesOverEitherLimit() {
		String query = query(List.of(one, two), List.of());
		HealdanSettings.get().set(HealdanSettings.ZIP_MAX_DOCUMENTS, "1");
		assertTooLarge(query);
		assertTooLarge("?folder=" + oldDrafts.getId());

		HealdanSettings.get().delete(HealdanSettings.ZIP_MAX_DOCUMENTS);
		HealdanSettings.get().set(HealdanSettings.ZIP_MAX_BYTES, "1");
		assertTooLarge(query);
		assertTooLarge("?folder=" + oldDrafts.getId());

		// What is left out doesn't count
		HealdanSettings.get().delete(HealdanSettings.ZIP_MAX_BYTES);
		HealdanSettings.get().set(HealdanSettings.ZIP_MAX_DOCUMENTS, "2");
		assertEquals(200, get("/api/v1/zip/plan" + query(List.of(one, two, three), List.of())).token(token).send()
				.status());
	}

	@Test
	public void theBytesRefusalSaysTheLimitAndMore() {
		HealdanSettings.get().set(HealdanSettings.ZIP_MAX_BYTES, "1");

		ApiResponse refused = get("/api/v1/zip/plan" + query(List.of(one), List.of())).token(token).send();

		assertEquals(413, refused.status());
		assertEquals("A ZIP can take at most 1 byte of files, and this selection holds more than that.",
				refused.json().path("detail").textValue());
	}

	@Test
	public void sizesReadAsPeopleReadThem() {
		assertEquals("1 byte", ZipPlan.size(1));
		assertEquals("1.5 MB", ZipPlan.size(1_572_864));
		assertEquals("2 GB", ZipPlan.size(2_147_483_648L));
		// Just past a limit is the limit, said as "more than that" by the refusal, and never 1024.0 of a unit
		assertEquals("2 GB", ZipPlan.size(2_147_483_649L));
		assertEquals("1 MB", ZipPlan.size(1_048_535));
		assertEquals("1023.9 KB", ZipPlan.size(1_048_473));
	}

	@Test
	public void aDocumentNamedInsideAFolderNamedGoesInOnce() throws Exception {
		String query = query(List.of(a), List.of(oldDrafts));

		JsonNode plan = get("/api/v1/zip/plan" + query).token(token).send().json();
		assertEquals(2, plan.path("documents").asInt());
		assertEquals(size(a) + size(b), plan.path("bytes").asLong());
		// Hidden alone
		assertEquals(1, plan.path("leftOut").asInt());

		ApiResponse zip = get("/api/v1/zip" + query).token(token).send();
		// At the archive's top, where it's met first, and not again in its folder
		assertEquals(List.of("a.docx", "Old Drafts/", "Old Drafts/Sub/", "Old Drafts/Sub/b.pdf"),
				List.copyOf(entries(zip).keySet()));
		assertEquals(1, downloads(a));
	}

	@Test
	public void aFolderNamedInsideAFolderNamedGoesInOnce() throws Exception {
		Folder sub = folder(oldDrafts, "Sub");

		// The outer one first: Sub goes in inside it, and isn't read again
		ApiResponse zip = get("/api/v1/zip" + query(List.of(), List.of(oldDrafts, sub))).token(token).send();
		assertEquals(List.of("Old Drafts/", "Old Drafts/a.docx", "Old Drafts/Sub/", "Old Drafts/Sub/b.pdf"),
				List.copyOf(entries(zip).keySet()));
		assertEquals(1, exports(oldDrafts));
		assertEquals(0, exports(sub));
		assertEquals(1, downloads(b));

		// The inner one first: it goes in at the top, and its outer folder goes in without it
		JsonNode plan = get("/api/v1/zip/plan" + query(List.of(), List.of(sub, oldDrafts))).token(token).send()
				.json();
		assertEquals(2, plan.path("documents").asInt());
		ApiResponse reversed = get("/api/v1/zip" + query(List.of(), List.of(sub, oldDrafts))).token(token).send();
		assertEquals(List.of("Sub/", "Sub/b.pdf", "Old Drafts/", "Old Drafts/a.docx"),
				List.copyOf(entries(reversed).keySet()));
	}

	@Test
	public void aDocumentWhoseDocNumberIsntANumberIsntReadFromAFolder() throws Exception {
		jdbc().update("update ld_document set ld_customid = 'INV-2024' where ld_id = ?", a.getId());
		Context.get(CacheEvictor.class).evictDocuments(List.of(a.getId()));

		JsonNode plan = get("/api/v1/zip/plan?folder=" + oldDrafts.getId()).token(token).send().json();
		assertEquals(1, plan.path("documents").asInt());
		// Hidden alone: the API shows no such document, so it isn't counted either
		assertEquals(1, plan.path("leftOut").asInt());
		ApiResponse zip = get("/api/v1/zip?folder=" + oldDrafts.getId()).token(token).send();
		assertEquals(List.of("Old Drafts/", "Old Drafts/Sub/", "Old Drafts/Sub/b.pdf"),
				List.copyOf(entries(zip).keySet()));
		assertEquals(0, downloads(a));
	}

	@Test
	public void eachFileIsDatedInUtc() throws Exception {
		Date dated = DocumentDAO.get().findById(one.getId()).getDate();

		ApiResponse zip = get("/api/v1/zip" + query(List.of(one), List.of())).token(token).send();

		try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(zip.body()))) {
			ZipEntry entry = in.getNextEntry();
			assertEquals("one.txt", entry.getName());
			// The extended timestamp (0x5455), in UTC seconds, which extractors read whatever their zone
			byte[] extra = entry.getExtra();
			assertTrue("an extended timestamp", extra != null && extra.length >= 2 && extra[0] == 0x55 && extra[1] == 0x54);
			assertEquals(FileTime.fromMillis(dated.getTime() / 1000 * 1000), entry.getLastModifiedTime());
		}
	}

	@Test
	public void refusesMoreThan200Items() {
		StringBuilder many = new StringBuilder("?folder=" + oldDrafts.getId());
		for (int i = 0; i < 200; i++)
			many.append("&doc=").append(number(one));
		for (String route : List.of("/api/v1/zip/plan", "/api/v1/zip")) {
			ApiResponse refused = get(route + many).token(token).send();
			assertEquals(refused.toString(), 400, refused.status());
			assertEquals("bad-request", refused.code());
			// Nothing asked for, and a number that isn't one
			assertEquals(400, get(route).token(token).send().status());
			assertEquals(400, get(route + "?doc=x").token(token).send().status());
			assertEquals(400, get(route + "?folder=-1").token(token).send().status());
		}
		// 200 is allowed
		assertEquals(200, get("/api/v1/zip/plan" + many.substring(0, many.length() - ("&doc=" + number(one)).length()))
				.token(token).send().status());
	}

	@Test
	public void recordsEachDocumentAndEachFolder() throws Exception {
		String query = query(List.of(one, three), List.of(oldDrafts));

		// The plan and a HEAD record nothing
		assertEquals(200, get("/api/v1/zip/plan" + query).token(token).send().status());
		assertEquals(200, head("/api/v1/zip" + query).token(token).send().status());
		for (Document d : List.of(one, a, b))
			assertEquals(0, downloads(d));
		assertEquals(0, exports(oldDrafts));

		assertEquals(200, get("/api/v1/zip" + query).token(token).send().status());

		for (Document d : List.of(one, a, b))
			assertEquals(d.getFileName(), 1, downloads(d));
		for (Document d : List.of(three, c, two))
			assertEquals(d.getFileName(), 0, downloads(d));
		assertEquals(1, exports(oldDrafts));
		assertEquals(Long.valueOf(clerk.getId()), jdbc().queryForObject(
				"select ld_userid from ld_folder_history where ld_event = 'event.folder.exported' and ld_folderid = ?",
				Long.class, oldDrafts.getId()));
	}

	@Test
	public void anUnreachableStoreAnswersBeforeTheFirstByte() throws Exception {
		unreachable();

		ApiResponse refused = get("/api/v1/zip" + query(List.of(one, two), List.of(oldDrafts))).token(token).send();

		assertEquals(refused.toString(), 503, refused.status());
		assertEquals("storage-unreachable", refused.code());
		assertTrue(refused.text(), refused.text().contains("Smoke's cloud storage"));
		for (Document d : List.of(one, two, a, b))
			assertEquals(0, downloads(d));
		assertEquals(0, exports(oldDrafts));
	}

	@Test
	public void worksAsAPlainNavigation() throws Exception {
		MockHttpSession web = signInWeb(clerk);

		// A browser's navigation: same-origin, no X-Healdan-Client
		ApiResponse zip = get("/api/v1/zip" + query(List.of(one), List.of(oldDrafts))).webSession(web).send();

		assertEquals(zip.toString(), 200, zip.status());
		assertEquals(5, entries(zip).size());
	}

	@Test
	public void folderViewSaysCanExport() throws Exception {
		String as = signIn(readOnly);
		Folder search = fx.searchFolder(documents, "Leases");

		assertTrue(get("/api/v1/folders/" + oldDrafts.getId()).token(token).send().json().path("canExport")
				.booleanValue());
		assertTrue(get("/api/v1/folders/" + documents.getId()).token(token).send().json().path("canExport")
				.booleanValue());
		assertFalse(get("/api/v1/folders/" + oldDrafts.getId()).token(as).send().json().path("canExport")
				.booleanValue());
		// A search folder can't be exported
		assertFalse(get("/api/v1/folders/" + search.getId()).token(token).send().json().path("canExport")
				.booleanValue());
		// In a folder's list too
		JsonNode children = get("/api/v1/folders/" + documents.getId() + "/children").token(token).send().json();
		for (JsonNode item : children.path("items"))
			if ("Old Drafts".equals(item.path("name").textValue()))
				assertTrue(item.path("canExport").booleanValue());
	}

	@Test
	public void refusesOverTheFolderCap() {
		// Old Drafts and Sub; Hidden, which Clerk can't read, doesn't count
		ZipPlan.maxFolders = 2;
		assertEquals(200, get("/api/v1/zip/plan?folder=" + oldDrafts.getId()).token(token).send().status());

		ZipPlan.maxFolders = 1;
		assertTooLarge("?folder=" + oldDrafts.getId());
		// Documents alone make no folder
		assertEquals(200, get("/api/v1/zip/plan" + query(List.of(one, two), List.of())).token(token).send().status());
	}

	@Test
	public void aFileThatCantBeOpenedCutsTheArchiveShort() throws Exception {
		failing(two, false);

		ApiResponse zip;
		try (LogCapture log = LogCapture.of(ZipResource.class)) {
			zip = get("/api/v1/zip" + query(List.of(one, two, three), List.of(oldDrafts))).token(token).send();
			assertTrue(log.lines().toString(), log.lines().stream()
					.anyMatch(l -> l.startsWith("WARN") && l.contains("cut short") && l.contains("" + two.getId())));
		}

		// The answer had begun: what was sent stays, unfinished
		assertEquals(200, zip.status());
		assertUnfinished(zip);
		assertEquals(1, downloads(one));
		for (Document d : List.of(two, a, b))
			assertEquals(0, downloads(d));
		assertEquals(0, HeldStreams.count());
	}

	@Test
	public void aFileThatBreaksPartwayCutsTheArchiveShort() throws Exception {
		failing(two, true);

		ApiResponse zip;
		try (LogCapture log = LogCapture.of(ZipResource.class)) {
			zip = get("/api/v1/zip" + query(List.of(one, two), List.of(oldDrafts))).token(token).send();
			assertTrue(log.lines().toString(),
					log.lines().stream().anyMatch(l -> l.startsWith("WARN") && l.contains("cut short")));
		}

		assertEquals(200, zip.status());
		assertUnfinished(zip);
		assertEquals(1, downloads(one));
		assertEquals(0, downloads(two));
	}

	@Test
	public void eachStoresStorageIsTriedBeforeTheFirstByte() throws Exception {
		Folder second = fx.store("Second Store");
		fx.grant(second, clerk.getUserGroup(), Permission.READ, Permission.DOWNLOAD);
		Folder otherWorkspace = FolderDAO.get()
				.findById(fx.matter(fx.client(999, "Other"), 7, "Elsewhere", second, "Documents").getFolderId());
		Folder otherDocuments = FolderDAO.get().findByName(otherWorkspace, "Documents", Tenant.DEFAULT_ID, true)
				.get(0);
		Document elsewhere = fx.upload(otherDocuments, "elsewhere.txt", "in the second Store", fx.admin());
		awaitAsyncWork();
		List<Tracked> opened = new ArrayList<>();
		swapStore((resource, real) -> {
			if (resource.getDocId() == elsewhere.getId())
				throw new StorageUnreachableException("Smoke", true, new IOException("down"));
			return null;
		}, opened);

		ApiResponse refused = get("/api/v1/zip" + query(List.of(one, two, elsewhere), List.of())).token(token)
				.send();

		assertEquals(refused.toString(), 503, refused.status());
		assertEquals("storage-unreachable", refused.code());
		for (Document d : List.of(one, two, elsewhere))
			assertEquals(0, downloads(d));
		// The other Store is tried before the first file is opened, so nothing was opened or left held
		assertEquals(0, opened.size());
		assertEquals(0, HeldStreams.count());
	}

	@Test
	public void aCloseThatFailsAfterAFullReadKeepsTheFile() throws Exception {
		failingClose(two, new IOException("The close went wrong"));

		ApiResponse zip;
		try (LogCapture log = LogCapture.of(ZipResource.class)) {
			zip = get("/api/v1/zip" + query(List.of(one, two), List.of(oldDrafts))).token(token).send();
			assertTrue(log.lines().toString(), log.lines().stream().anyMatch(
					l -> l.startsWith("WARN") && l.contains("read in full") && l.contains("" + two.getId())));
		}

		// The file is in, and the archive whole
		assertEquals(200, zip.status());
		Map<String, String> entries = entries(zip);
		assertEquals("the two file", entries.get("two.txt"));
		assertEquals(6, entries.size());
		assertWhole(zip, 6);
		assertEquals(1, downloads(two));
	}

	@Test
	public void anyOtherFailureAfterBytesHaveGoneCutsTheArchiveShort() throws Exception {
		failingClose(two, new IllegalStateException("Something else went wrong"));

		ApiResponse zip;
		try (LogCapture log = LogCapture.of(ZipResource.class)) {
			zip = get("/api/v1/zip" + query(List.of(one, two), List.of(oldDrafts))).token(token).send();
			assertTrue(log.lines().toString(),
					log.lines().stream().anyMatch(l -> l.startsWith("ERROR") && l.contains("cut short")));
		}

		// No problem after the archive's bytes, and no end
		assertEquals(200, zip.status());
		assertUnfinished(zip);
		assertFalse(new String(zip.body(), StandardCharsets.ISO_8859_1).contains("server-error"));
		assertEquals(1, downloads(one));
		assertEquals(0, downloads(two));
	}

	@Test
	public void eachStoreIsLookedForOncePerThingNamed() throws Exception {
		List<Long> looked = new ArrayList<>();
		ZipResource.storeOf = folderId -> {
			looked.add(folderId);
			return STORE_OF.of(folderId);
		};
		List<Tracked> opened = new ArrayList<>();
		swapStore((resource, real) -> null, opened);

		// Two documents in Documents, and Old Drafts' tree of two folders with a file each
		ApiResponse zip = get("/api/v1/zip" + query(List.of(one, two), List.of(oldDrafts))).token(token).send();

		assertEquals(200, zip.status());
		assertEquals(List.of(documents.getId(), oldDrafts.getId()), looked);
		// One Store: no file is tried beside the first, so each is opened once
		assertEquals(4, opened.size());
	}

	@Test
	public void storesThatAnswerAreTriedAndTheArchiveIsWhole() throws Exception {
		List<Tracked> opened = new ArrayList<>();
		swapStore((resource, real) -> null, opened);

		ApiResponse zip = get("/api/v1/zip" + query(List.of(one, two), List.of(oldDrafts))).token(token).send();

		assertEquals(200, zip.status());
		assertEquals(6, entries(zip).size());
		// One Store: the first file alone was opened before the answer, then each file once
		assertEquals(4, opened.size());
		for (Tracked stream : opened)
			assertTrue(stream.closed);
	}

	@Test
	public void storeAndMatterFolderSayCanExport() throws Exception {
		String as = signIn(readOnly);
		for (Folder folder : List.of(store, workspace)) {
			JsonNode mine = get("/api/v1/folders/" + folder.getId()).token(token).send().json();
			JsonNode theirs = get("/api/v1/folders/" + folder.getId()).token(as).send().json();
			assertTrue(folder.getName(), mine.path("canExport").booleanValue());
			assertFalse(folder.getName(), theirs.path("canExport").booleanValue());
			// Neither is renamed, moved or deleted here, as before
			for (JsonNode view : List.of(mine, theirs))
				for (String flag : List.of("canRename", "canMove", "canDelete", "canFile"))
					assertFalse(folder.getName() + " " + flag, view.path(flag).booleanValue());
		}
		// An administrator's flags on them are as before too
		JsonNode admin = get("/api/v1/folders/" + workspace.getId()).token(signInAdmin()).send().json();
		assertTrue(admin.path("canExport").booleanValue());
		for (String flag : List.of("canRename", "canMove", "canDelete", "canFile"))
			assertFalse(flag, admin.path(flag).booleanValue());
	}

	private void assertTooLarge(String query) {
		for (String route : List.of("/api/v1/zip/plan", "/api/v1/zip")) {
			ApiResponse refused = get(route + query).token(token).send();
			assertEquals(refused.toString(), 413, refused.status());
			assertEquals("too-large", refused.code());
		}
	}

	/** A stream the swapped Store gave, and whether it was closed */
	private static final class Tracked extends FilterInputStream {

		boolean closed;

		Tracked(InputStream in) {
			super(in);
		}

		@Override
		public void close() throws IOException {
			closed = true;
			super.close();
		}
	}

	/**
	 * What the swapped Store does with a resource: a stream to give, which may
	 * wrap the real Store's, or null to read it as the real Store does
	 */
	@FunctionalInterface
	private interface Fault {
		InputStream apply(StoreResource resource, Store real) throws IOException;
	}

	/**
	 * Puts a Store in place of the test's that reads as it does, but for what
	 * the fault gives, and keeps each stream it gives
	 */
	private void swapStore(Fault fault, List<Tracked> opened) {
		DefaultListableBeanFactory beans = ((GenericApplicationContext) context).getDefaultListableBeanFactory();
		String name = beans.getBeanNamesForType(Store.class)[0];
		FSStore real = (FSStore) beans.getBean(name);
		FSStore swapped = new FSStore() {
			@Override
			public InputStream getStream(StoreResource resource) throws IOException {
				InputStream given = fault.apply(resource, real);
				Tracked stream = new Tracked(given != null ? given : real.getStream(resource));
				opened.add(stream);
				return stream;
			}
		};
		swapped.setId(real.getId());
		beans.destroySingleton(name);
		beans.registerSingleton(name, swapped);
	}

	/**
	 * Makes a document's file fail: to open, or partway, after its first
	 * bytes
	 */
	private void failing(Document document, boolean partway) {
		swapStore((resource, real) -> {
			if (resource.getDocId() != document.getId())
				return null;
			if (!partway)
				throw new IOException("The file isn't there");
			return new InputStream() {
				private int given;

				@Override
				public int read() throws IOException {
					if (given++ < 4)
						return 'x';
					throw new IOException("The read broke off");
				}
			};
		}, new ArrayList<>());
	}

	/** Makes a document's file fail as it's closed, once read in full */
	private void failingClose(Document document, Exception failure) {
		swapStore((resource, real) -> {
			if (resource.getDocId() != document.getId())
				return null;
			return new FilterInputStream(real.getStream(resource)) {
				@Override
				public void close() throws IOException {
					super.close();
					if (failure instanceof IOException io)
						throw io;
					throw (RuntimeException) failure;
				}
			};
		}, new ArrayList<>());
	}

	/** The answer is no whole ZIP: no central directory, which only a finished archive has */
	private static void assertUnfinished(ApiResponse zip) throws IOException {
		byte[] body = zip.body();
		assertTrue("Nothing was sent", body.length > 0);
		assertFalse("A central directory was written", contains(body, new byte[] { 'P', 'K', 1, 2 }));
		assertFalse("The archive was ended", contains(body, new byte[] { 'P', 'K', 5, 6 }));
		Path file = Files.createTempFile(Path.of("target"), "cut", ".zip");
		try {
			Files.write(file, body);
			try (ZipFile whole = new ZipFile(file.toFile())) {
				fail("It opened as a whole ZIP, of " + whole.size() + " entries");
			} catch (ZipException e) {
				// No end of central directory: not a whole archive
			}
		} finally {
			Files.deleteIfExists(file);
		}
	}

	/** The answer is a whole ZIP of so many entries, as a reader of its central directory finds it */
	private static void assertWhole(ApiResponse zip, int size) throws IOException {
		Path file = Files.createTempFile(Path.of("target"), "whole", ".zip");
		try {
			Files.write(file, zip.body());
			try (ZipFile whole = new ZipFile(file.toFile())) {
				assertEquals(size, whole.size());
			}
		} finally {
			Files.deleteIfExists(file);
		}
	}

	private static boolean contains(byte[] body, byte[] signature) {
		outer: for (int i = 0; i + signature.length <= body.length; i++) {
			for (int j = 0; j < signature.length; j++)
				if (body[i + j] != signature[j])
					continue outer;
			return true;
		}
		return false;
	}

	/**
	 * Makes the Store answer as cloud storage does while it can't be reached
	 */
	private void unreachable() {
		DefaultListableBeanFactory beans = ((GenericApplicationContext) context).getDefaultListableBeanFactory();
		String name = beans.getBeanNamesForType(Store.class)[0];
		FSStore real = (FSStore) beans.getBean(name);
		FSStore down = new FSStore() {
			@Override
			public InputStream getStream(StoreResource resource) throws IOException {
				throw new StorageUnreachableException("Smoke", true, new IOException("down"));
			}
		};
		down.setId(real.getId());
		beans.destroySingleton(name);
		beans.registerSingleton(name, down);
	}

	private static String query(List<Document> docs, List<Folder> folders) {
		List<String> parts = new ArrayList<>();
		for (Document d : docs)
			parts.add("doc=" + number(d));
		for (Folder f : folders)
			parts.add("folder=" + f.getId());
		return "?" + String.join("&", parts);
	}

	private static long number(Document d) {
		return Long.parseLong(d.getCustomId());
	}

	private static long size(Document d) throws Exception {
		return DocumentDAO.get().findById(d.getId()).getFileSize();
	}

	private Folder folder(Folder parent, String name) {
		try {
			return FolderDAO.get().findByName(parent, name, Tenant.DEFAULT_ID, true).get(0);
		} catch (Exception e) {
			throw new AssertionError(e);
		}
	}

	private int downloads(Document d) {
		return jdbc().queryForObject(
				"select count(*) from ld_history where ld_event = 'event.downloaded' and ld_docid = ?", Integer.class,
				d.getId()).intValue();
	}

	private int exports(Folder f) {
		return jdbc().queryForObject(
				"select count(*) from ld_folder_history where ld_event = 'event.folder.exported' and ld_folderid = ?",
				Integer.class, f.getId()).intValue();
	}

	/** The archive's entries in order, each with its content as text */
	private static Map<String, String> entries(ApiResponse zip) throws IOException {
		Map<String, String> entries = new LinkedHashMap<>();
		try (ZipInputStream in = new ZipInputStream(new ByteArrayInputStream(zip.body()))) {
			ZipEntry entry;
			while ((entry = in.getNextEntry()) != null)
				entries.put(entry.getName(), new String(in.readAllBytes(), StandardCharsets.UTF_8));
		}
		return entries;
	}
}
