// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.apache.commons.io.FileUtils;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.logicaldoc.core.HealdanVetoException;
import com.logicaldoc.core.document.Document;
import com.logicaldoc.core.document.DocumentDAO;
import com.logicaldoc.core.folder.Folder;
import com.logicaldoc.core.folder.FolderDAO;
import com.logicaldoc.core.folder.FolderEvent;
import com.logicaldoc.core.folder.FolderHistory;
import com.logicaldoc.core.metadata.AttributeOption;
import com.logicaldoc.core.metadata.AttributeOptionDAO;
import com.logicaldoc.core.metadata.AttributeSet;
import com.logicaldoc.core.metadata.AttributeSetDAO;
import com.logicaldoc.core.security.Permission;
import com.logicaldoc.core.security.Tenant;
import com.logicaldoc.core.security.user.Group;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.core.store.FSStore;
import com.logicaldoc.core.store.Store;
import com.logicaldoc.core.store.StoreResource;
import com.logicaldoc.healdan.HealdanConstants;
import com.logicaldoc.healdan.profile.LocalValueDAO;
import com.logicaldoc.healdan.setting.HealdanSettings;
import com.logicaldoc.healdan.stamp.StampFixtures;
import com.logicaldoc.healdan.support.DbSnapshot;
import com.logicaldoc.healdan.support.HealdanFixtures;
import com.logicaldoc.healdan.util.CacheEvictor;
import com.logicaldoc.util.spring.Context;

/**
 * {@code POST /v1/folders/{id}/copy}: a copy of a folder and what the person
 * can use inside it (user app gaps spec section 7.2).
 * <p>
 * Matter 998.1's Documents holds {@code Old Drafts/{a.docx, Sub/{b.pdf},
 * Hidden/{c.docx}}} and an empty {@code Filed}, the usual target. Clerk
 * reads, writes, adds and downloads in the Store, but can't read
 * {@code Hidden} (its own permissions grant only Partners) and has no
 * Download on {@code b.pdf} (a row of its own). No Add can do all of that but
 * add, and No Write all of it but write. Boss is an admin.
 */
public class FolderCopiesTest extends ApiTestCase {

	private User clerk;

	private User noAdd;

	private User noWrite;

	private User boss;

	private Folder store;

	private Folder workspace;

	private Folder documents;

	private Folder oldDrafts;

	private Folder sub;

	private Folder hidden;

	private Folder filed;

	private Document a;

	private Document b;

	private String token;

	@Before
	public void createLayout() throws Exception {
		// Ids restart with each test's database, so files of earlier tests would be read unseen
		FileUtils.deleteDirectory(((FSStore) Store.get()).getRoot());
		clerk = fx.user("clerk");
		noAdd = fx.user("noadd");
		noWrite = fx.user("nowrite");
		boss = fx.user("boss", "admin");
		Group partners = fx.group("partners");
		store = fx.store("Client Work");
		fx.grant(store, clerk.getUserGroup(), Permission.READ, Permission.WRITE, Permission.ADD,
				Permission.DOWNLOAD, Permission.PREVIEW);
		fx.grant(store, noAdd.getUserGroup(), Permission.READ, Permission.WRITE, Permission.DOWNLOAD);
		fx.grant(store, noWrite.getUserGroup(), Permission.READ, Permission.ADD, Permission.DOWNLOAD);
		fx.grant(store, partners, Permission.READ, Permission.WRITE, Permission.ADD, Permission.DOWNLOAD);
		workspace = FolderDAO.get()
				.findById(fx.matter(fx.client(998, "Healdan"), 1, "Demo", store, "Documents").getFolderId(), true);
		// The test context keeps two versions of a document, and its clean-up can take a saved file; these keep all
		for (Folder quota : new Folder[] { FolderDAO.get().findById(store.getId(), true), workspace }) {
			quota.setVersionsQuota(100L);
			FolderDAO.get().store(quota, fx.folderHistory(fx.admin()));
		}
		documents = FolderDAO.get().findByName(workspace, "Documents", Tenant.DEFAULT_ID, true).get(0);
		oldDrafts = fx.folder(documents, "Old Drafts");
		sub = fx.folder(oldDrafts, "Sub");
		hidden = fx.folder(oldDrafts, "Hidden");
		Folder own = FolderDAO.get().findById(hidden.getId(), true);
		own.setSecurityRef(null);
		own.getAccessControlList().clear();
		FolderDAO.get().store(own, fx.folderHistory(fx.admin()));
		fx.grant(hidden, partners, Permission.READ, Permission.WRITE, Permission.DOWNLOAD);
		filed = fx.folder(documents, "Filed");

		a = upload(oldDrafts, "a.docx", StampFixtures.docx("#1 v1.0"));
		b = upload(sub, "b.pdf", "the b file".getBytes(StandardCharsets.UTF_8));
		fx.documentRow(b.getId(), clerk.getUserGroup().getId(), Permission.READ, Permission.WRITE);
		upload(hidden, "c.docx", StampFixtures.docx("#3 v1.0"));
		Context.get(CacheEvictor.class).evictDocuments(List.of(b.getId()));
		token = signIn(clerk);
	}

	@After
	public void putBackTheSeam() {
		FolderCopies.beforeEachDocument = null;
		FolderCopies.beforeEachFolder = null;
		FolderCopies.maxFolders = FolderCopies.MAX_FOLDERS;
		DocumentLinks.beforeLinkStored = null;
	}

	@Test
	public void copiesWhatTheCallerCanUse() throws Exception {
		ApiResponse response = copy(oldDrafts, filed.getId(), null, token);

		assertEquals(response.toString(), 201, response.status());
		JsonNode answer = response.json();
		assertEquals(2, answer.path("folders").asInt());
		assertEquals(1, answer.path("documents").asInt());
		assertEquals(2, answer.path("leftOut").asInt());
		assertEquals(0, answer.path("failed").size());
		long copyId = answer.path("folder").path("id").asLong();
		assertNotEquals(oldDrafts.getId(), copyId);
		assertEquals("Old Drafts", answer.path("folder").path("name").textValue());
		assertEquals("/api/v1/folders/" + copyId, response.header("Location"));

		Folder copy = FolderDAO.get().findById(copyId);
		assertEquals(filed.getId(), copy.getParentId());
		assertEquals(List.of("Sub"), children(copyId));
		long subCopy = child(copyId, "Sub").getId();
		assertEquals(List.of(), children(subCopy));
		assertEquals(List.of("a.docx"), documentNames(copyId));
		assertEquals(List.of(), documentNames(subCopy));
		// The copy is a new document with its own doc #, and its source stays
		Document aCopy = DocumentDAO.get().findByFolder(copyId, null).get(0);
		assertNotEquals(a.getCustomId(), aCopy.getCustomId());
		assertEquals(oldDrafts.getId(), DocumentDAO.get().findById(a.getId()).getFolder().getId());
		// The source tree is as it was
		assertEquals(List.of("Hidden", "Sub"), children(oldDrafts.getId()));
	}

	@Test
	public void saysNothingOfWhatItLeftOut() throws Exception {
		ApiResponse response = copy(oldDrafts, filed.getId(), null, token);

		assertEquals(response.toString(), 201, response.status());
		String text = response.text();
		for (String name : List.of("Hidden", "c.docx", "b.pdf"))
			assertFalse(name, text.contains(name));
	}

	@Test
	public void newFoldersFollowTheTarget() throws Exception {
		Folder target = FolderDAO.get().findById(filed.getId());
		long effective = target.getSecurityRef() != null ? target.getSecurityRef() : target.getId();

		ApiResponse response = copy(oldDrafts, filed.getId(), null, token);

		assertEquals(response.toString(), 201, response.status());
		long copyId = response.json().path("folder").path("id").asLong();
		for (long id : List.of(copyId, child(copyId, "Sub").getId())) {
			assertEquals(Long.valueOf(effective), jdbc()
					.queryForObject("select ld_securityref from ld_folder where ld_id = ?", Long.class, id));
			assertEquals(0, count("select count(*) from ld_folder_acl where ld_folderid = ?", id));
		}
	}

	@Test
	public void copiedDocumentsHaveNoRowsOfTheirOwn() throws Exception {
		fx.documentRow(a.getId(), clerk.getUserGroup().getId(), Permission.READ, Permission.WRITE,
				Permission.DOWNLOAD);
		Context.get(CacheEvictor.class).evictDocuments(List.of(a.getId()));

		ApiResponse response = copy(oldDrafts, filed.getId(), null, token);

		assertEquals(response.toString(), 201, response.status());
		long copyId = response.json().path("folder").path("id").asLong();
		Document aCopy = DocumentDAO.get().findByFolder(copyId, null).get(0);
		assertEquals(0, count("select count(*) from ld_document_acl where ld_docid = ?", aCopy.getId()));
		assertEquals(1, count("select count(*) from ld_document_acl where ld_docid = ?", a.getId()));
	}

	@Test
	public void needsAddOnTheTarget() throws Exception {
		String as = signIn(noAdd);
		DbSnapshot before = fx.snapshot();

		ApiResponse refused = copy(oldDrafts, filed.getId(), null, as);

		assertEquals(refused.toString(), 403, refused.status());
		assertEquals("forbidden", refused.code());
		assertEquals("no-add", refused.json().path("cause").textValue());
		before.assertUnchanged();
	}

	@Test
	public void needsWriteOnTheTargetForDocuments() throws Exception {
		Folder empty = fx.folder(documents, "Empty");
		fx.folder(empty, "Inside");
		String as = signIn(noWrite);
		DbSnapshot before = fx.snapshot();

		ApiResponse refused = copy(oldDrafts, filed.getId(), null, as);

		assertEquals(refused.toString(), 403, refused.status());
		assertEquals("forbidden", refused.code());
		assertEquals("no-write", refused.json().path("cause").textValue());
		before.assertUnchanged();
		// Folders alone need only Add, as New Folder does
		ApiResponse folders = copy(empty, filed.getId(), null, as);
		assertEquals(folders.toString(), 201, folders.status());
		assertEquals(2, folders.json().path("folders").asInt());
	}

	@Test
	public void refusesAMattersOwnFolderAStoreASearchFolder() throws Exception {
		Folder search = fx.searchFolder(documents, "Recent");
		String admin = signIn(boss);
		DbSnapshot before = fx.snapshot();

		for (Folder source : List.of(workspace, store, search))
			for (String as : List.of(token, admin)) {
				ApiResponse refused = copy(source, filed.getId(), null, as);
				assertEquals(source.getName() + ": " + refused, 409, refused.status());
				assertEquals("not-copyable", refused.code());
			}
		before.assertUnchanged();
	}

	@Test
	public void refusesIntoItself() throws Exception {
		DbSnapshot before = fx.snapshot();

		for (Folder target : List.of(oldDrafts, sub)) {
			ApiResponse refused = copy(oldDrafts, target.getId(), null, token);
			assertEquals(refused.toString(), 409, refused.status());
			assertEquals("not-copyable", refused.code());
		}
		before.assertUnchanged();
	}

	@Test
	public void refusesATargetThatHoldsNoFolders() throws Exception {
		Folder search = fx.searchFolder(documents, "Recent");
		DbSnapshot before = fx.snapshot();

		for (Folder target : List.of(store, search)) {
			ApiResponse refused = copy(oldDrafts, target.getId(), null, token);
			assertEquals(refused.toString(), 409, refused.status());
			assertEquals("filing-rule", refused.code());
		}
		ApiResponse topLevel = copy(oldDrafts, workspace.getId(), null, token);
		assertEquals(topLevel.toString(), 403, topLevel.status());
		assertEquals("admins-only", topLevel.code());
		assertEquals("into-top-level", topLevel.json().path("cause").textValue());
		// What the caller can't read, and nothing at all
		assertEquals(404, copy(oldDrafts, hidden.getId(), null, token).status());
		assertEquals(404, copy(hidden, filed.getId(), null, token).status());
		assertEquals(404, copy(oldDrafts, 987654321L, null, token).status());
		ApiResponse none = post("/api/v1/folders/" + oldDrafts.getId() + "/copy").token(token).json(Map.of())
				.send();
		assertEquals(none.toString(), 400, none.status());
		before.assertUnchanged();
	}

	@Test
	public void anAdministratorCopiesIntoATopLevel() throws Exception {
		ApiResponse response = copy(oldDrafts, workspace.getId(), null, signIn(boss));

		assertEquals(response.toString(), 201, response.status());
		// Boss reads everything, and Download is no administrator's to lack
		assertEquals(3, response.json().path("folders").asInt());
		assertEquals(3, response.json().path("documents").asInt());
		assertEquals(0, response.json().path("leftOut").asInt());
	}

	@Test
	public void refusesATakenName() throws Exception {
		fx.folder(filed, "old drafts");
		DbSnapshot before = fx.snapshot();

		ApiResponse refused = copy(oldDrafts, filed.getId(), null, token);
		assertEquals(refused.toString(), 409, refused.status());
		assertEquals("name-taken", refused.code());
		// Its own parent has its name
		assertEquals("name-taken", copy(oldDrafts, documents.getId(), null, token).code());
		before.assertUnchanged();
	}

	@Test
	public void refusesOverTheLimit() throws Exception {
		upload(sub, "d.txt", "the d file".getBytes(StandardCharsets.UTF_8));
		HealdanSettings.get().set(HealdanSettings.COPY_MAX_DOCUMENTS, "1");
		DbSnapshot before = fx.snapshot();

		ApiResponse refused = copy(oldDrafts, filed.getId(), null, token);

		assertEquals(refused.toString(), 413, refused.status());
		assertEquals("too-large", refused.code());
		before.assertUnchanged();
		// What it leaves out doesn't count: two copyable documents fit a limit of two
		HealdanSettings.get().set(HealdanSettings.COPY_MAX_DOCUMENTS, "2");
		assertEquals(201, copy(oldDrafts, filed.getId(), null, token).status());
	}

	@Test
	public void refusesOverTheFolderCap() throws Exception {
		fx.folder(oldDrafts, "Third");
		FolderCopies.maxFolders = 2;
		DbSnapshot before = fx.snapshot();

		// Old Drafts, Sub and Third: one more than the cap
		ApiResponse refused = copy(oldDrafts, filed.getId(), null, token);

		assertEquals(refused.toString(), 413, refused.status());
		assertEquals("too-large", refused.code());
		assertTrue(refused.toString(), refused.json().path("detail").textValue().contains("2 folders"));
		before.assertUnchanged();
		// What it leaves out doesn't count: Hidden, which Clerk can't read, isn't a fourth
		FolderCopies.maxFolders = 3;
		ApiResponse copied = copy(oldDrafts, filed.getId(), null, token);
		assertEquals(copied.toString(), 201, copied.status());
		assertEquals(3, copied.json().path("folders").asInt());
	}

	@Test
	public void aTopFolderDeletedMeanwhileStillAnswersWhatWasMade() throws Exception {
		FolderCopies.beforeEachFolder = source -> {
			if ("Sub".equals(source.getName())) {
				// The new top folder, deleted after a.docx was copied into it
				jdbc().update("update ld_folder set ld_deleted = 1 where ld_parentid = ? and ld_name = 'Old Drafts'",
						filed.getId());
				Context.get(CacheEvictor.class).evictFolders(List.of(filed.getId()));
				Context.get(CacheEvictor.class).evictFolders(jdbc().queryForList(
						"select ld_id from ld_folder where ld_parentid = ?", Long.class, filed.getId()));
			}
		};

		ApiResponse response = copy(oldDrafts, filed.getId(), null, token);

		assertEquals(response.toString(), 201, response.status());
		JsonNode answer = response.json();
		long copyId = answer.path("folder").path("id").asLong();
		assertEquals(1, jdbc().queryForObject("select ld_deleted from ld_folder where ld_id = ?", Integer.class,
				copyId).intValue());
		assertEquals("Old Drafts", answer.path("folder").path("name").textValue());
		assertEquals(1, answer.path("documents").asInt());
		assertEquals("/api/v1/folders/" + copyId, response.header("Location"));
		// Sub had nowhere to go
		assertEquals(1, answer.path("folders").asInt());
		assertEquals("Sub", answer.path("failed").get(0).path("name").textValue());
		assertEquals(FolderCopies.PARENT_GONE, answer.path("failed").get(0).path("detail").textValue());
	}

	@Test
	public void aHiddenEmailNeverRefuses() throws Exception {
		// Hidden's email is in this very matter, so a copy of it here would be refused
		upload(hidden, "message.eml", fixture("parts-attached.eml"));

		ApiResponse response = copy(oldDrafts, filed.getId(), null, token);

		assertEquals(response.toString(), 201, response.status());
		assertEquals(2, response.json().path("leftOut").asInt());
	}

	@Test
	public void aVisibleDuplicateEmailRefusesBeforeAnythingIsMade() throws Exception {
		Document email = upload(sub, "message.eml", fixture("parts-attached.eml"));
		DbSnapshot before = fx.snapshot();

		ApiResponse refused = copy(oldDrafts, filed.getId(), null, token);

		assertEquals(refused.toString(), 409, refused.status());
		assertEquals("already-filed", refused.code());
		assertEquals(Long.parseLong(email.getCustomId()), refused.json().path("document").path("docNumber").asLong());
		assertEquals(List.of(), children(filed.getId()));
		before.assertUnchanged();
	}

	@Test
	public void aFailingDocumentIsReportedAndTheRestCopied() throws Exception {
		upload(oldDrafts, "e.txt", "the e file".getBytes(StandardCharsets.UTF_8));
		FolderCopies.beforeEachDocument = source -> {
			if ("e.txt".equals(source.getFileName()))
				throw new IllegalStateException("Can't copy", new HealdanVetoException("Refused by the test."));
		};

		ApiResponse response = copy(oldDrafts, filed.getId(), null, token);

		assertEquals(response.toString(), 201, response.status());
		JsonNode answer = response.json();
		assertEquals(1, answer.path("documents").asInt());
		assertEquals(1, answer.path("failed").size());
		assertEquals("e.txt", answer.path("failed").get(0).path("name").textValue());
		assertEquals("Refused by the test.", answer.path("failed").get(0).path("detail").textValue());
		long copyId = answer.path("folder").path("id").asLong();
		assertEquals(List.of("a.docx"), documentNames(copyId));
	}

	@Test
	public void leavesOutADocumentProtectedByAPassword() throws Exception {
		HealdanFixtures.protectFromBefore(a, "S3cret-pw!");
		HealdanFixtures.protectFromBefore(b, "S3cret-pw!");
		Context.get(CacheEvictor.class).evictDocuments(List.of(a.getId(), b.getId()));
		String asNoWrite = signIn(noWrite);

		// Nothing left that a copy can open, so the folders alone need only Add
		ApiResponse response = copy(oldDrafts, filed.getId(), null, asNoWrite);

		assertEquals(response.toString(), 201, response.status());
		JsonNode answer = response.json();
		assertEquals(0, answer.path("documents").asInt());
		assertEquals(2, answer.path("folders").asInt());
		assertTrue(answer.toString(), answer.path("failed").isEmpty());
		// a.docx and b.pdf, beside the folder No Write can't read
		assertEquals(3, answer.path("leftOut").asInt());
	}

	@Test
	public void aFileMissingFromStorageIsReported() throws Exception {
		Store.get().delete(a.getId());
		Document stored = DocumentDAO.get().findById(a.getId());
		assertFalse(Store.get().exists(
				StoreResource.builder().docId(a.getId()).fileVersion(stored.getFileVersion()).build()));

		ApiResponse response = copy(oldDrafts, filed.getId(), null, token);

		assertEquals(response.toString(), 201, response.status());
		JsonNode answer = response.json();
		assertEquals(0, answer.path("documents").asInt());
		assertEquals(2, answer.path("folders").asInt());
		assertEquals("a.docx", answer.path("failed").get(0).path("name").textValue());
		assertEquals("The file of document #%s is missing from storage.".formatted(a.getCustomId()),
				answer.path("failed").get(0).path("detail").textValue());
	}

	@Test
	public void aSubfolderDeletedMeanwhileIsReported() throws Exception {
		upload(sub, "d.txt", "the d file".getBytes(StandardCharsets.UTF_8));
		FolderCopies.beforeEachFolder = source -> {
			if ("Sub".equals(source.getName())) {
				jdbc().update("update ld_folder set ld_deleted = 1 where ld_id = ?", source.getId());
				Context.get(CacheEvictor.class).evictFolders(List.of(source.getId()));
			}
		};

		ApiResponse response = copy(oldDrafts, filed.getId(), null, token);

		assertEquals(response.toString(), 201, response.status());
		JsonNode answer = response.json();
		assertEquals(1, answer.path("folders").asInt());
		assertEquals(1, answer.path("documents").asInt());
		assertEquals(1, answer.path("failed").size());
		assertEquals("Sub", answer.path("failed").get(0).path("name").textValue());
		assertEquals(FolderCopies.FOLDER_GONE, answer.path("failed").get(0).path("detail").textValue());
		long copyId = answer.path("folder").path("id").asLong();
		assertEquals(List.of(), children(copyId));
		assertEquals(List.of("a.docx"), documentNames(copyId));
	}

	@Test
	public void aSubfolderThatCantBeMadeIsReportedWithNothingInside() throws Exception {
		upload(sub, "d.txt", "the d file".getBytes(StandardCharsets.UTF_8));
		fx.folder(sub, "Deeper");
		FolderCopies.beforeEachFolder = source -> {
			if ("Sub".equals(source.getName()))
				throw new IllegalStateException("Can't create", new HealdanVetoException("Refused by the test."));
		};

		ApiResponse response = copy(oldDrafts, filed.getId(), null, token);

		assertEquals(response.toString(), 201, response.status());
		JsonNode answer = response.json();
		assertEquals(1, answer.path("folders").asInt());
		assertEquals(1, answer.path("documents").asInt());
		assertEquals(1, answer.path("failed").size());
		assertEquals("Sub", answer.path("failed").get(0).path("name").textValue());
		assertEquals("Refused by the test.", answer.path("failed").get(0).path("detail").textValue());
		long copyId = answer.path("folder").path("id").asLong();
		assertEquals(List.of(), children(copyId));
		// Neither d.txt nor Deeper was made anywhere
		assertEquals(1, count("select count(*) from ld_document where ld_filename = 'd.txt' and ld_deleted = 0"));
		assertEquals(1, count("select count(*) from ld_folder where ld_name = 'Deeper' and ld_deleted = 0"));
	}

	@Test
	public void aHiddenFolderIsLeftOut() throws Exception {
		Folder secret = fx.folder(oldDrafts, "Secret");
		jdbc().update("update ld_folder set ld_hidden = 1 where ld_id = ?", secret.getId());
		Context.get(CacheEvictor.class).evictFolders(List.of(secret.getId()));

		ApiResponse response = copy(oldDrafts, filed.getId(), null, token);

		assertEquals(response.toString(), 201, response.status());
		assertEquals(3, response.json().path("leftOut").asInt());
		long copyId = response.json().path("folder").path("id").asLong();
		assertEquals(List.of("Sub"), children(copyId));
		assertFalse(response.text().contains("Secret"));
	}

	@Test
	public void leavesOutShortcutsAliasesAndSearchFolders() throws Exception {
		fx.legacyShortcut(a, oldDrafts);
		fx.legacyAlias(oldDrafts, "Elsewhere", filed);
		fx.searchFolder(oldDrafts, "Recent");
		awaitAsyncWork();

		ApiResponse response = copy(oldDrafts, filed.getId(), null, token);

		assertEquals(response.toString(), 201, response.status());
		assertEquals(5, response.json().path("leftOut").asInt());
		assertEquals(1, response.json().path("documents").asInt());
		long copyId = response.json().path("folder").path("id").asLong();
		assertEquals(List.of("Sub"), children(copyId));
	}

	@Test
	public void keepsEachFoldersOwnValues() throws Exception {
		AttributeSet set = AttributeSetDAO.get().findByName(HealdanConstants.PROFILE_TEMPLATE, Tenant.DEFAULT_ID, true);
		AttributeOptionDAO.get().store(new AttributeOption(set.getId(), "docclass", "Letters"));
		AttributeOptionDAO.get().store(new AttributeOption(set.getId(), "docclass", "Memos"));
		Folder second = fx.store("Second Store");
		fx.grant(second, clerk.getUserGroup(), Permission.READ, Permission.WRITE, Permission.ADD,
				Permission.DOWNLOAD);
		Folder otherWorkspace = FolderDAO.get()
				.findById(fx.matter(fx.client(999, "Other"), 7, "Elsewhere", second, "Documents").getFolderId());
		Folder otherDocuments = FolderDAO.get().findByName(otherWorkspace, "Documents", Tenant.DEFAULT_ID, true)
				.get(0);
		setValue(otherDocuments, "docclass", "Memos");
		setValue(sub, "docclass", "Letters");

		ApiResponse response = copy(oldDrafts, otherDocuments.getId(), null, token);

		assertEquals(response.toString(), 201, response.status());
		long copyId = response.json().path("folder").path("id").asLong();
		Folder top = FolderDAO.get().findById(copyId, true);
		Folder subCopy = FolderDAO.get().findById(child(copyId, "Sub").getId(), true);
		// The top takes what its new parent passes down; Sub keeps its own Class
		assertEquals("Memos", top.getValue("docclass"));
		assertEquals("Letters", subCopy.getValue("docclass"));
		assertTrue(LocalValueDAO.get().locals(LocalValueDAO.FOLDER, subCopy.getId()).contains("docclass"));
		assertFalse(LocalValueDAO.get().locals(LocalValueDAO.FOLDER, copyId).contains("docclass"));
		assertEquals("999", String.valueOf(subCopy.getValue(HealdanConstants.ATTR_CLIENT)));
		Document aCopy = DocumentDAO.get().findByFolder(copyId, null).get(0);
		assertEquals("999", String.valueOf(DocumentDAO.get().findById(aCopy.getId(), true)
				.getValue(HealdanConstants.ATTR_CLIENT)));
	}

	@Test
	public void linksEachToItsSource() throws Exception {
		upload(sub, "d.txt", "the d file".getBytes(StandardCharsets.UTF_8));

		ApiResponse response = copy(oldDrafts, filed.getId(), true, token);

		assertEquals(response.toString(), 201, response.status());
		assertEquals(2, response.json().path("documents").asInt());
		long copyId = response.json().path("folder").path("id").asLong();
		List<Document> copies = new java.util.ArrayList<>(DocumentDAO.get().findByFolder(copyId, null));
		copies.addAll(DocumentDAO.get().findByFolder(child(copyId, "Sub").getId(), null));
		assertEquals(2, copies.size());
		for (Document copy : copies) {
			JsonNode links = get("/api/v1/documents/" + copy.getCustomId() + "/links").token(token).send().json()
					.path("items");
			assertEquals(1, links.size());
			assertEquals("copied-from", links.get(0).path("kind").textValue());
			assertEquals(copy.getFileName(), links.get(0).path("document").path("name").textValue());
			assertNotEquals(Long.parseLong(copy.getCustomId()),
					links.get(0).path("document").path("docNumber").asLong());
		}

		// Not asked: no links
		ApiResponse unlinked = copy(oldDrafts, newFolder(filed, "Again"), null, token);
		long again = unlinked.json().path("folder").path("id").asLong();
		Document plain = DocumentDAO.get().findByFolder(again, null).get(0);
		assertEquals(0, count("select count(*) from ld_link where ld_docid1 = ? or ld_docid2 = ?", plain.getId(),
				plain.getId()));
	}

	@Test
	public void aLinkThatFailsLeavesTheCopyAndSaysSo() throws Exception {
		DocumentLinks.beforeLinkStored = () -> {
			throw new IllegalStateException("The link can't be stored");
		};

		ApiResponse response = copy(oldDrafts, filed.getId(), true, token);

		assertEquals(response.toString(), 201, response.status());
		JsonNode answer = response.json();
		assertEquals(1, answer.path("documents").asInt());
		assertEquals(1, answer.path("failed").size());
		assertEquals("a.docx", answer.path("failed").get(0).path("name").textValue());
		assertEquals(FolderCopies.NOT_LINKED, answer.path("failed").get(0).path("detail").textValue());
		long copyId = answer.path("folder").path("id").asLong();
		assertEquals(List.of("a.docx"), documentNames(copyId));
	}

	@Test
	public void worksOnTheWebSession() throws Exception {
		ApiResponse response = post("/api/v1/folders/" + oldDrafts.getId() + "/copy")
				.webSession(signInWeb(clerk)).json(Map.of("folderId", filed.getId())).send();

		assertEquals(response.toString(), 201, response.status());
	}

	/** A new folder in the folder, for a second copy */
	private long newFolder(Folder parent, String name) throws Exception {
		return fx.folder(parent, name).getId();
	}

	private ApiResponse copy(Folder source, long folderId, Boolean link, String as) {
		Map<String, Object> body = new LinkedHashMap<>();
		body.put("folderId", folderId);
		if (link != null)
			body.put("link", link);
		return post("/api/v1/folders/" + source.getId() + "/copy").token(as).json(body).send();
	}

	private Document upload(Folder folder, String name, byte[] content) throws Exception {
		Document d = fx.upload(folder, name, content, boss);
		awaitAsyncWork();
		return DocumentDAO.get().findById(d.getId(), true);
	}

	private void setValue(Folder folder, String name, String value) throws Exception {
		Folder stored = FolderDAO.get().findById(folder.getId(), true);
		stored.setValue(name, value);
		FolderHistory change = fx.folderHistory(fx.admin());
		change.setEvent(FolderEvent.CHANGED);
		FolderDAO.get().store(stored, change);
	}

	/** The live subfolders' names, sorted */
	private List<String> children(long folderId) {
		return jdbc().queryForList("select ld_name from ld_folder where ld_parentid = ? and ld_id <> ? "
				+ "and ld_deleted = 0 order by ld_name", String.class, folderId, folderId);
	}

	private Folder child(long folderId, String name) throws Exception {
		Long id = jdbc().queryForObject("select ld_id from ld_folder where ld_parentid = ? and ld_name = ? "
				+ "and ld_deleted = 0", Long.class, folderId, name);
		return FolderDAO.get().findById(id);
	}

	/** The live documents' names, sorted */
	private List<String> documentNames(long folderId) {
		return jdbc().queryForList("select ld_filename from ld_document where ld_folderid = ? and ld_deleted = 0 "
				+ "order by ld_filename", String.class, folderId);
	}

	private int count(String sql, Object... arguments) {
		return jdbc().queryForObject(sql, Integer.class, arguments).intValue();
	}

	private static byte[] fixture(String name) throws IOException {
		try (var in = FolderCopiesTest.class.getResourceAsStream("/email/" + name)) {
			if (in == null)
				throw new IOException("No fixture " + name);
			return in.readAllBytes();
		}
	}
}
