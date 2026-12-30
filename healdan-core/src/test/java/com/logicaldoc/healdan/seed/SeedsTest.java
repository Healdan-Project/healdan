// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.seed;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ThreadPoolExecutor;

import javax.sql.DataSource;

import org.apache.commons.io.FileUtils;
import org.junit.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import com.logicaldoc.core.document.Document;
import com.logicaldoc.core.document.DocumentDAO;
import com.logicaldoc.core.document.DocumentHistory;
import com.logicaldoc.core.document.DocumentManager;
import com.logicaldoc.core.document.IndexingStatus;
import com.logicaldoc.core.document.VersionDAO;
import com.logicaldoc.core.folder.Folder;
import com.logicaldoc.core.folder.FolderDAO;
import com.logicaldoc.core.folder.FolderHistory;
import com.logicaldoc.core.security.Permission;
import com.logicaldoc.core.security.Tenant;
import com.logicaldoc.core.security.user.Group;
import com.logicaldoc.core.security.user.GroupDAO;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.core.security.user.UserDAO;
import com.logicaldoc.core.store.Store;
import com.logicaldoc.core.store.StoreResource;
import com.logicaldoc.core.threading.ThreadPools;
import com.logicaldoc.healdan.AbstractHealdanTestCase;
import com.logicaldoc.healdan.HealdanConstants;
import com.logicaldoc.healdan.HealdanStartup;
import com.logicaldoc.healdan.HealdanStartupException;
import com.logicaldoc.healdan.matter.Matter;
import com.logicaldoc.healdan.setting.HealdanSettings;
import com.logicaldoc.healdan.support.HealdanFixtures;
import com.logicaldoc.healdan.support.OfficeFiles;
import com.logicaldoc.healdan.util.CacheEvictor;
import com.logicaldoc.util.config.ContextProperties;
import com.logicaldoc.util.spring.Context;

public class SeedsTest extends AbstractHealdanTestCase {

	private JdbcTemplate jdbc() {
		return new JdbcTemplate(Context.get(DataSource.class));
	}

	private User newUser(String username) throws Exception {
		User user = new User();
		user.setUsername(username);
		user.setName(username);
		user.setFirstName(username);
		user.setEmail(username + "@example.com");
		user.setPassword("Secret-1234");
		user.setTenantId(Tenant.DEFAULT_ID);
		UserDAO.get().store(user);
		return UserDAO.get().findByUsername(username, true);
	}

	private void forget(String seed) {
		jdbc().update("delete from hd_setting where name = ?", "seed." + seed);
	}

	@Test
	public void testEveryoneHoldsAllUsersAndKeepsTheirGroups() throws Exception {
		Group everyone = GroupDAO.get().findByName(HealdanConstants.EVERYONE_GROUP, Tenant.DEFAULT_ID);
		assertNotNull(everyone);
		User admin = UserDAO.get().findByUsername("admin", true);
		assertTrue(admin.isMemberOf(HealdanConstants.EVERYONE_GROUP));

		// A read-only user, whom CE keeps in its own group and guest only
		User reader = newUser("reader");
		reader.setType(User.Type.READONLY);
		UserDAO.get().store(reader);

		// Back to the state before the seed: no membership, no marker
		jdbc().update("delete from ld_usergroup where ld_groupid = ?", everyone.getId());
		forget("everyone");
		assertFalse(UserDAO.get().findByUsername("admin", true).isMemberOf(HealdanConstants.EVERYONE_GROUP));

		Context.get(HealdanStartup.class).run();

		admin = UserDAO.get().findByUsername("admin", true);
		assertTrue(admin.isMemberOf(Group.GROUP_ADMIN));
		assertTrue(admin.isMemberOf("_user_1"));
		assertTrue(admin.isMemberOf(HealdanConstants.EVERYONE_GROUP));

		User system = UserDAO.get().findById(User.USERID_SYSTEM, true);
		assertFalse(system.isMemberOf(HealdanConstants.EVERYONE_GROUP));
		reader = UserDAO.get().findByUsername("reader", true);
		assertFalse(reader.isMemberOf(HealdanConstants.EVERYONE_GROUP));
		assertTrue(reader.isMemberOf("guest"));
		assertEquals(1, jdbc().queryForObject("select count(*) from ld_group where ld_name = ?", Integer.class,
				HealdanConstants.EVERYONE_GROUP).intValue());
	}

	@Test
	public void testTemplatesStoreIsAdminOnly() throws Exception {
		Long id = HealdanSettings.get().templatesStoreId();
		assertNotNull(id);
		Folder store = FolderDAO.get().findById(id);
		assertEquals(HealdanConstants.TEMPLATES_STORE_NAME, store.getName());
		assertEquals(Folder.TYPE_WORKSPACE, store.getType());

		User alice = newUser("alice");
		assertFalse(FolderDAO.get().isPermissionAllowed(Permission.READ, id, alice.getId()));
		assertTrue(FolderDAO.get().isPermissionAllowed(Permission.READ, id, 1L));
	}

	@Test
	public void testColumnsDefault() {
		assertEquals("filename,fileVersion,customId,lastModified,size,ext_author,ext_docclass",
				Context.get().getConfig().getProperty("default.gui.document.columns"));
	}

	@Test
	public void testColumnsReplaceCeDefault() throws Exception {
		Context.get().getConfig().setProperty(ColumnsSeed.PROPERTY, ColumnsSeed.CE_DEFAULT);
		new ColumnsSeed().run();
		assertEquals(ColumnsSeed.COLUMNS, Context.get().getConfig().getProperty(ColumnsSeed.PROPERTY));
	}

	@Test
	public void testColumnsKeepAdminChoice() throws Exception {
		Context.get().getConfig().setProperty(ColumnsSeed.PROPERTY, "filename,size");
		try {
			new ColumnsSeed().run();
			assertEquals("filename,size", Context.get().getConfig().getProperty(ColumnsSeed.PROPERTY));
		} finally {
			Context.get().getConfig().setProperty(ColumnsSeed.PROPERTY, ColumnsSeed.COLUMNS);
		}
	}

	@Test
	public void testSearchAttributesDefault() {
		// The default columns' Author and Class need the grids to ask for these attributes
		// (and the Client column's, which the next seed adds)
		assertEquals("author,docclass,clientname", Context.get().getConfig().getProperty("default.search.extattr"));
		assertEquals("done", HealdanSettings.get().get("seed.search-attributes"));
	}

	@Test
	public void testSearchAttributesKeepAdminChoice() throws Exception {
		Context.get().getConfig().setProperty(SearchAttributesSeed.PROPERTY, "source");
		try {
			new SearchAttributesSeed().run();
			assertEquals("source", Context.get().getConfig().getProperty(SearchAttributesSeed.PROPERTY));
		} finally {
			Context.get().getConfig().setProperty(SearchAttributesSeed.PROPERTY, SearchAttributesSeed.ATTRIBUTES);
		}
	}

	@Test
	public void testSearchAttributesFillBlank() throws Exception {
		Context.get().getConfig().setProperty(SearchAttributesSeed.PROPERTY, " ");
		new SearchAttributesSeed().run();
		assertEquals(SearchAttributesSeed.ATTRIBUTES, Context.get().getConfig().getProperty(SearchAttributesSeed.PROPERTY));
	}

	@Test
	public void testSearchClientColumnDefault() {
		// The Search tab's Client column for Matters and Clients results
		assertEquals("author,docclass,clientname", Context.get().getConfig().getProperty(SearchClientColumnSeed.EXTATTR));
		assertEquals("done", HealdanSettings.get().get("seed.search-client-column"));
		assertTrue(Context.get().getConfig().getProperty(SearchClientColumnSeed.COLUMNS).contains("ext_clientname"));
	}

	@Test
	public void testSearchClientColumnKeepsAdminLists() throws Exception {
		ContextProperties config = Context.get().getConfig();
		String attributes = config.getProperty(SearchClientColumnSeed.EXTATTR);
		String columns = config.getProperty(SearchClientColumnSeed.COLUMNS);
		try {
			config.setProperty(SearchClientColumnSeed.EXTATTR, "source");
			config.setProperty(SearchClientColumnSeed.COLUMNS, "filename,size");
			new SearchClientColumnSeed().run();
			assertEquals("source,clientname", config.getProperty(SearchClientColumnSeed.EXTATTR));
			assertEquals("filename,ext_clientname,size", config.getProperty(SearchClientColumnSeed.COLUMNS));
			// Right after filename wherever it is; at the end when filename isn't listed
			config.setProperty(SearchClientColumnSeed.COLUMNS, "size,filename,score");
			config.setProperty(SearchClientColumnSeed.EXTATTR, "source");
			new SearchClientColumnSeed().run();
			assertEquals("size,filename,ext_clientname,score", config.getProperty(SearchClientColumnSeed.COLUMNS));
			config.setProperty(SearchClientColumnSeed.COLUMNS, "size,score");
			config.setProperty(SearchClientColumnSeed.EXTATTR, "source");
			new SearchClientColumnSeed().run();
			assertEquals("size,score,ext_clientname", config.getProperty(SearchClientColumnSeed.COLUMNS));

			// Each already there: nothing changes
			config.setProperty(SearchClientColumnSeed.EXTATTR, "clientname,source");
			config.setProperty(SearchClientColumnSeed.COLUMNS, "ext_clientname");
			new SearchClientColumnSeed().run();
			assertEquals("clientname,source", config.getProperty(SearchClientColumnSeed.EXTATTR));
			assertEquals("ext_clientname", config.getProperty(SearchClientColumnSeed.COLUMNS));

			// A blank attribute list gets just the one; blank columns get CE's, then the one
			config.setProperty(SearchClientColumnSeed.EXTATTR, " ");
			config.setProperty(SearchClientColumnSeed.COLUMNS, "");
			new SearchClientColumnSeed().run();
			assertEquals("clientname", config.getProperty(SearchClientColumnSeed.EXTATTR));
			assertEquals("filename,ext_clientname,size,score,fileVersion,published,publisher",
					config.getProperty(SearchClientColumnSeed.COLUMNS));
		} finally {
			config.setProperty(SearchClientColumnSeed.EXTATTR, attributes);
			config.setProperty(SearchClientColumnSeed.COLUMNS, columns);
			// The seed wrote the file, which the next test's startup reads
			config.write();
		}
	}

	@Test
	public void testSearchDocNumberColumnDefault() {
		// Doc # in the Search tab, right after the file name; it runs after the Client column's step
		assertEquals("done", HealdanSettings.get().get("seed.search-docnumber-column"));
		assertEquals("filename,customId,ext_clientname,size,score,fileVersion,published,publisher",
				Context.get().getConfig().getProperty(SearchDocNumberColumnSeed.COLUMNS));
	}

	@Test
	public void testSearchDocNumberColumnKeepsAdminLists() throws Exception {
		ContextProperties config = Context.get().getConfig();
		String columns = config.getProperty(SearchDocNumberColumnSeed.COLUMNS);
		try {
			// Right after filename wherever it is; at the end when filename isn't listed
			config.setProperty(SearchDocNumberColumnSeed.COLUMNS, "size,filename,score");
			new SearchDocNumberColumnSeed().run();
			assertEquals("size,filename,customId,score", config.getProperty(SearchDocNumberColumnSeed.COLUMNS));
			config.setProperty(SearchDocNumberColumnSeed.COLUMNS, "size,score");
			new SearchDocNumberColumnSeed().run();
			assertEquals("size,score,customId", config.getProperty(SearchDocNumberColumnSeed.COLUMNS));

			// Already there, wherever an admin put it: nothing changes
			config.setProperty(SearchDocNumberColumnSeed.COLUMNS, "customId,filename");
			new SearchDocNumberColumnSeed().run();
			assertEquals("customId,filename", config.getProperty(SearchDocNumberColumnSeed.COLUMNS));

			// Blank columns get CE's, then the one
			config.setProperty(SearchDocNumberColumnSeed.COLUMNS, "");
			new SearchDocNumberColumnSeed().run();
			assertEquals("filename,customId,size,score,fileVersion,published,publisher",
					config.getProperty(SearchDocNumberColumnSeed.COLUMNS));
		} finally {
			config.setProperty(SearchDocNumberColumnSeed.COLUMNS, columns);
			// The seed wrote the file, which the next test's startup reads
			config.write();
		}
	}

	@Test
	public void testReindexIsABeanAndDoneAfterStartup() {
		// The parsers exist, so the step runs once, on the first start
		assertFalse(Context.get().getBeansOfType(ReindexOfficeSeed.class).isEmpty());
		assertEquals("done", HealdanSettings.get().get("seed.reindex-office"));
	}

	@Test
	public void testReindexFlagsOnlyOfficeAndEmail() throws Exception {
		// Documents can only be filed inside a matter
		HealdanFixtures fx = new HealdanFixtures();
		Matter matter = fx.matter(fx.client(998, "Healdan"), 1, "Reindex", fx.store("Main"), "Documents");
		Folder folder = FolderDAO.get()
				.findByName(FolderDAO.get().findById(matter.getFolderId()), "Documents", Tenant.DEFAULT_ID, true).get(0);
		List<String> names = List.of("a.docx", "b.XLSX", "c.pptx", "d.eml", "e.msg", "f.txt", "g.pdf", "h.docx");
		for (String name : names)
			createDocument(folder, name);

		// Everything looks indexed, as it would after a normal life; an admin set h.docx to skip indexing
		jdbc().update("update ld_document set ld_indexed = ?", IndexingStatus.INDEXED.ordinal());
		jdbc().update("update ld_document set ld_indexed = ? where ld_filename = 'h.docx'",
				IndexingStatus.SKIP.ordinal());
		Context.get(CacheEvictor.class).evictDocuments(jdbc().queryForList("select ld_id from ld_document", Long.class));

		new ReindexOfficeSeed(Context.get(DataSource.class), Context.get(CacheEvictor.class)).run();

		Set<String> flagged = Set.copyOf(jdbc().queryForList(
				"select lower(ld_filename) from ld_document where ld_indexed = ?", String.class,
				IndexingStatus.TO_INDEX.ordinal()));
		assertEquals(Set.of("a.docx", "b.xlsx", "c.pptx", "d.eml", "e.msg"), flagged);

		// The DAO sees it too
		assertEquals(IndexingStatus.TO_INDEX, DocumentDAO.get().findById(idOf("a.docx")).getIndexingStatus());
		assertEquals(IndexingStatus.INDEXED, DocumentDAO.get().findById(idOf("f.txt")).getIndexingStatus());
		assertEquals(IndexingStatus.SKIP, DocumentDAO.get().findById(idOf("h.docx")).getIndexingStatus());
	}

	@Test
	public void testSettingsSeedKeepsExistingValues() {
		HealdanSettings settings = HealdanSettings.get();
		settings.set(HealdanSettings.MATTER_LABEL, "Case");
		forget("settings");

		Context.get(HealdanStartup.class).run();

		assertEquals("Case", settings.matterLabel());
		assertEquals("Matters", settings.matterLabelPlural());
	}

	@Test
	public void testSeedsRunOnce() throws Exception {
		Long id = HealdanSettings.get().templatesStoreId();
		FolderHistory history = new FolderHistory();
		history.setUser(UserDAO.get().findByUsername("admin"));
		FolderDAO.get().delete(id, history);
		assertNull(FolderDAO.get().findById(id));

		Context.get(HealdanStartup.class).run();

		Folder root = FolderDAO.get().findRoot(Tenant.DEFAULT_ID);
		assertTrue(FolderDAO.get().findByName(root, HealdanConstants.TEMPLATES_STORE_NAME, Tenant.DEFAULT_ID, false)
				.isEmpty());
		assertEquals("done", HealdanSettings.get().get("seed.templates-store"));
	}

	@Test
	public void testFailingSeedFailsStartup() {
		SeedStep failing = new SeedStep() {
			@Override
			public String name() {
				return "smoke-fixture";
			}

			@Override
			public void run() throws Exception {
				throw new IllegalStateException("boom");
			}
		};
		forget("smoke-fixture");

		HealdanStartupException e = assertThrows(HealdanStartupException.class,
				() -> Context.get(SeedRunner.class).runPending(List.of(failing)));

		assertTrue(e.getMessage().contains("smoke-fixture"));
		// The message says how to skip the step
		assertTrue(e.getMessage(), e.getMessage().contains("insert into hd_setting"));
		assertTrue(e.getMessage(), e.getMessage().contains("'seed.smoke-fixture'"));
		assertNull(HealdanSettings.get().get("seed.smoke-fixture"));
	}

	@Test
	public void testUnknownSeedNameFailsStartup() {
		SeedStep unknown = new SeedStep() {
			@Override
			public String name() {
				return "nope";
			}

			@Override
			public void run() {
				// never reached
			}
		};
		assertThrows(HealdanStartupException.class, () -> Context.get(SeedRunner.class).runPending(List.of(unknown)));
	}

	private long idOf(String fileName) {
		return jdbc().queryForObject("select ld_id from ld_document where ld_filename = ?", Long.class, fileName);
	}

	private Document createDocument(Folder folder, String fileName) throws Exception {
		Document vo = new Document();
		vo.setFileName(fileName);
		vo.setFolder(folder);
		vo.setTenantId(Tenant.DEFAULT_ID);
		vo.setLanguage("en");
		DocumentHistory transaction = new DocumentHistory();
		transaction.setSessionId("seed-test");
		transaction.setUser(UserDAO.get().findByUsername("admin"));
		return DocumentManager.get()
				.create(new ByteArrayInputStream("content".getBytes(StandardCharsets.UTF_8)), vo, transaction)
				.getDocument();
	}

	@Test
	public void testQueueOfficePreviewsIsABeanAndDoneAfterStartup() {
		assertTrue(Context.get().getBeansOfType(SeedStep.class).stream()
				.anyMatch(step -> step instanceof QueueOfficePreviewsSeed));
		assertEquals("done", Context.get(HealdanSettings.class).get("seed.queue-office-previews"));
	}

	@Test
	public void testQueueOfficePreviewsQueuesCurrentOfficeVersions() throws Exception {
		HealdanFixtures fx = new HealdanFixtures();
		Matter matter = fx.matter(fx.client(997, "Healdan"), 1, "Previews", fx.store("Main"), "Documents");
		Folder folder = FolderDAO.get()
				.findByName(FolderDAO.get().findById(matter.getFolderId()), "Documents", Tenant.DEFAULT_ID, true).get(0);

		Document a = fx.upload(folder, "a.docx", "a", fx.admin());
		DocumentManager.get().checkout(a.getId(), fx.documentHistory(fx.admin()));
		DocumentManager.get().checkin(a.getId(), new ByteArrayInputStream("v2".getBytes(StandardCharsets.UTF_8)),
				"a.docx", false, null, fx.documentHistory(fx.admin()));
		String current = DocumentDAO.get().findById(a.getId()).getFileVersion();
		assertEquals("1.1", current);
		for (String name : List.of("b.XLSX", "c.pptx", "d.odt", "e.txt", "f.pdf", "g.eml"))
			fx.upload(folder, name, "x", fx.admin());
		Document h = fx.upload(folder, "h.docx", "h", fx.admin());
		jdbc().update("update ld_document set ld_deleted = 1 where ld_id = ?", h.getId());
		fx.legacyShortcut(DocumentDAO.get().findById(a.getId()), folder);

		jdbc().update("delete from hd_preview_job");
		new QueueOfficePreviewsSeed(Context.get(DataSource.class)).run();
		// A second run adds nothing
		new QueueOfficePreviewsSeed(Context.get(DataSource.class)).run();

		List<String> queued = jdbc().queryForList(
				"select d.ld_filename || ' ' || j.hd_fileversion from hd_preview_job j join ld_document d on d.ld_id = j.hd_docid order by 1",
				String.class);
		assertEquals(List.of("a.docx " + current, "b.XLSX 1.0", "c.pptx 1.0", "d.odt 1.0"), queued);
	}

	@Test
	public void testQueueOfficePreviewsSkipsDocumentsWithoutFileVersion() throws Exception {
		HealdanFixtures fx = new HealdanFixtures();
		Matter matter = fx.matter(fx.client(997, "Healdan"), 1, "Previews", fx.store("Main"), "Documents");
		Folder folder = FolderDAO.get()
				.findByName(FolderDAO.get().findById(matter.getFolderId()), "Documents", Tenant.DEFAULT_ID, true).get(0);
		Document a = fx.upload(folder, "a.docx", "a", fx.admin());
		jdbc().update("update ld_document set ld_fileversion = null where ld_id = ?", a.getId());
		jdbc().update("delete from hd_preview_job");

		// A job needs a file version, so a row without one would fail the whole insert, and the startup with it
		new QueueOfficePreviewsSeed(Context.get(DataSource.class)).run();

		assertEquals(0, jdbc().queryForObject("select count(*) from hd_preview_job", Integer.class).intValue());
	}

	@Test
	public void testQueueDrawingPreviewsIsABeanAndDoneAfterStartup() {
		assertTrue(Context.get().getBeansOfType(SeedStep.class).stream()
				.anyMatch(step -> step instanceof QueueDrawingPreviewsSeed));
		assertEquals("done", Context.get(HealdanSettings.class).get("seed.queue-drawing-previews"));
	}

	@Test
	public void testQueueDrawingPreviewsQueuesCurrentDrawingsOnly() throws Exception {
		HealdanFixtures fx = new HealdanFixtures();
		Matter matter = fx.matter(fx.client(997, "Healdan"), 1, "Previews", fx.store("Main"), "Documents");
		Folder folder = FolderDAO.get()
				.findByName(FolderDAO.get().findById(matter.getFolderId()), "Documents", Tenant.DEFAULT_ID, true).get(0);

		Document a = fx.upload(folder, "a.odg", "a", fx.admin());
		DocumentManager.get().checkout(a.getId(), fx.documentHistory(fx.admin()));
		DocumentManager.get().checkin(a.getId(), new ByteArrayInputStream("v2".getBytes(StandardCharsets.UTF_8)),
				"a.odg", false, null, fx.documentHistory(fx.admin()));
		String current = DocumentDAO.get().findById(a.getId()).getFileVersion();
		assertEquals("1.1", current);
		for (String name : List.of("b.ODG", "c.docx", "d.otg", "e.vsdx"))
			fx.upload(folder, name, "x", fx.admin());
		Document f = fx.upload(folder, "f.odg", "f", fx.admin());
		jdbc().update("update ld_document set ld_deleted = 1 where ld_id = ?", f.getId());
		fx.legacyShortcut(DocumentDAO.get().findById(a.getId()), folder);

		// As on a stack upgraded from before drawings previewed: none is queued
		jdbc().update("delete from hd_preview_job");
		new QueueDrawingPreviewsSeed(Context.get(DataSource.class)).run();
		// A second run adds nothing
		new QueueDrawingPreviewsSeed(Context.get(DataSource.class)).run();

		List<String> queued = jdbc().queryForList(
				"select d.ld_filename || ' ' || j.hd_fileversion from hd_preview_job j join ld_document d on d.ld_id = j.hd_docid order by 1",
				String.class);
		assertEquals(List.of("a.odg " + current, "b.ODG 1.0"), queued);
	}

	@Test
	public void testQueueThumbnailsIsABeanAndDoneAfterStartup() {
		assertTrue(Context.get().getBeansOfType(SeedStep.class).stream()
				.anyMatch(step -> step instanceof QueueThumbnailsSeed));
		assertEquals("done", Context.get(HealdanSettings.class).get("seed.queue-thumbnails"));
	}

	@Test
	public void testQueueThumbnailsQueuesCurrentPdfsAndPicturesOnly() throws Exception {
		HealdanFixtures fx = new HealdanFixtures();
		Matter matter = fx.matter(fx.client(997, "Healdan"), 1, "Previews", fx.store("Main"), "Documents");
		Folder folder = FolderDAO.get()
				.findByName(FolderDAO.get().findById(matter.getFolderId()), "Documents", Tenant.DEFAULT_ID, true).get(0);
		for (String name : List.of("a.pdf", "b.PNG", "c.docx", "d.tiff", "e.eml", "f.zip"))
			fx.upload(folder, name, "x", fx.admin());
		Document g = fx.upload(folder, "g.pdf", "g", fx.admin());
		jdbc().update("update ld_document set ld_deleted = 1 where ld_id = ?", g.getId());

		// It has a thumbnail, from before the Classic Interface went
		Document h = fx.upload(folder, "h.pdf", "h", fx.admin());
		jdbc().update("insert into hd_storage_file (hd_docid, hd_resource, hd_backendid, hd_size, hd_write, hd_stored, "
				+ "hd_attempts, hd_stuck) values (?, '1.0-thumb.png', 1, 1, 1, current_timestamp, 0, 0)", h.getId());

		// As on a stack upgraded from before Healdan made them: none is queued
		jdbc().update("delete from hd_preview_job");
		new QueueThumbnailsSeed(Context.get(DataSource.class)).run();
		// A second run adds nothing
		new QueueThumbnailsSeed(Context.get(DataSource.class)).run();

		List<String> queued = jdbc().queryForList(
				"select d.ld_filename || ' ' || j.hd_fileversion from hd_preview_job j join ld_document d on d.ld_id = j.hd_docid order by 1",
				String.class);
		assertEquals(List.of("a.pdf 1.0", "b.PNG 1.0", "d.tiff 1.0"), queued);
	}

	@Test
	public void testCountOfficePagesIsABeanAndDoneAfterStartup() {
		assertTrue(Context.get().getBeansOfType(SeedStep.class).stream()
				.anyMatch(step -> step instanceof CountOfficePagesSeed));
		assertEquals("done", Context.get(HealdanSettings.class).get("seed.count-office-pages"));
	}

	@Test
	public void testCountOfficePagesCountsStoredFiles() throws Exception {
		// Document ids repeat between runs, so an earlier run's conversions would look like this one's
		File storeDir = new File(Context.get().getConfig().getProperty("store.1.dir"));
		if (storeDir.isDirectory())
			FileUtils.cleanDirectory(storeDir);
		HealdanFixtures fx = new HealdanFixtures();
		Matter matter = fx.matter(fx.client(995, "Healdan"), 1, "Pages", fx.store("Main"), "Documents");
		Folder folder = FolderDAO.get()
				.findByName(FolderDAO.get().findById(matter.getFolderId()), "Documents", Tenant.DEFAULT_ID, true).get(0);

		Document a = fx.upload(folder, "a.docx", OfficeFiles.docx(12), fx.admin());
		DocumentManager.get().checkout(a.getId(), fx.documentHistory(fx.admin()));
		DocumentManager.get().checkin(a.getId(), new ByteArrayInputStream(OfficeFiles.docx(15)), "a.docx", false,
				null, fx.documentHistory(fx.admin()));
		Document b = fx.upload(folder, "b.PPTX", OfficeFiles.pptx(3, 0), fx.admin());
		Document c = fx.upload(folder, "c.xlsx", OfficeFiles.xlsx(2, 1, 0), fx.admin());
		Document d = fx.upload(folder, "d.docx", OfficeFiles.docx(null), fx.admin());
		Document e = fx.upload(folder, "e.docx", "not a zip", fx.admin());
		Document f = fx.upload(folder, "f.txt", "text", fx.admin());
		Document g = fx.upload(folder, "g.docx", OfficeFiles.docx(9), fx.admin());
		Document h = fx.upload(folder, "h.xlsx", OfficeFiles.xlsx(4, 0, 0), fx.admin());
		awaitAsyncWork();
		jdbc().update("update ld_document set ld_deleted = 1 where ld_id = ?", g.getId());
		// A shortcut, as data from before Healdan may hold, with a file of its own
		jdbc().update("update ld_document set ld_docref = ? where ld_id = ?", c.getId(), h.getId());

		// The previews made so far: Word's saved count beats its PDF's, a file without one takes it
		Store.get().store(new ByteArrayInputStream(OfficeFiles.pdf(99)), conversionOf(a, "1.1"));
		Store.get().store(new ByteArrayInputStream(OfficeFiles.pdf(6)), conversionOf(d, "1.0"));

		// Every count as CE stored it before Healdan counted, but one an admin typed in
		jdbc().update("update ld_document set ld_pages = 1");
		jdbc().update("update ld_version set ld_pages = 1");
		jdbc().update("update ld_document set ld_pages = 7 where ld_id = ?", e.getId());
		CacheEvictor evictor = Context.get(CacheEvictor.class);
		evictor.evictDocuments(jdbc().queryForList("select ld_id from ld_document", Long.class));
		evictor.evictVersions(jdbc().queryForList("select ld_id from ld_version", Long.class));
		// Cached now, so that the DAOs only see the new counts if the step evicts them
		assertEquals(1, DocumentDAO.get().findById(a.getId()).getPages());
		assertEquals(1, VersionDAO.get().findByFileVersion(a.getId(), "1.0").getPages());

		new CountOfficePagesSeed(Context.get(DataSource.class), evictor).run();

		assertEquals(15, DocumentDAO.get().findById(a.getId()).getPages());
		assertEquals(12, VersionDAO.get().findByFileVersion(a.getId(), "1.0").getPages());
		assertEquals(List.of("1.0 12", "1.1 15"), jdbc().queryForList(
				"select distinct ld_fileversion || ' ' || cast(ld_pages as varchar(10)) from ld_version "
						+ "where ld_documentid = ? order by 1",
				String.class, a.getId()));
		assertEquals(3, DocumentDAO.get().findById(b.getId()).getPages());
		assertEquals(2, DocumentDAO.get().findById(c.getId()).getPages());
		assertEquals(6, DocumentDAO.get().findById(d.getId()).getPages());
		assertEquals(6, VersionDAO.get().findByFileVersion(d.getId(), "1.0").getPages());
		// An unreadable file without a preview, another format: unchanged
		assertEquals(7, DocumentDAO.get().findById(e.getId()).getPages());
		assertEquals(1, DocumentDAO.get().findById(f.getId()).getPages());
		// Deleted documents and shortcuts are left out, with their versions
		assertEquals(List.of(1), jdbc().queryForList(
				"select ld_pages from ld_version where ld_documentid in (?, ?) union "
						+ "select ld_pages from ld_document where ld_id in (?, ?)",
				Integer.class, g.getId(), h.getId(), g.getId(), h.getId()));
	}

	private static StoreResource conversionOf(Document doc, String fileVersion) {
		return StoreResource.builder().docId(doc.getId()).fileVersion(fileVersion).suffixPdfConversion().build();
	}

	private static void awaitAsyncWork() throws Exception {
		ThreadPoolExecutor pool = ThreadPools.get().getPool("VersionSave");
		long deadline = System.currentTimeMillis() + 20000L;
		while (!pool.getQueue().isEmpty() || pool.getActiveCount() > 0) {
			if (System.currentTimeMillis() > deadline)
				fail("Background version saves didn't finish");
			Thread.sleep(50L);
		}
	}
}
