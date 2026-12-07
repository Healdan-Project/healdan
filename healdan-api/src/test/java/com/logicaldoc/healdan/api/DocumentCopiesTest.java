// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api;

import static com.logicaldoc.healdan.stamp.StampFixtures.PROPERTY;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.apache.commons.io.FileUtils;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.logicaldoc.core.document.Document;
import com.logicaldoc.core.document.DocumentDAO;
import com.logicaldoc.core.document.DocumentEvent;
import com.logicaldoc.core.document.DocumentHistory;
import com.logicaldoc.core.document.DocumentManager;
import com.logicaldoc.core.document.DocumentNote;
import com.logicaldoc.core.document.DocumentNoteDAO;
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
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.core.store.FSStore;
import com.logicaldoc.core.store.Store;
import com.logicaldoc.core.store.StoreResource;
import com.logicaldoc.healdan.HealdanConstants;
import com.logicaldoc.healdan.stamp.StampFixtures;
import com.logicaldoc.healdan.support.DbSnapshot;
import com.logicaldoc.healdan.util.CacheEvictor;
import com.logicaldoc.util.spring.Context;

/**
 * {@code POST /v1/documents/{docNumber}/copy}: a copy of a document in another
 * folder (user app gaps spec section 7.1).
 * <p>
 * Clerk reads, writes and downloads in matters 998.1 and 999.7, in two
 * Stores; No Download reads and writes in 998.1 but can't download; Read Only
 * reads and downloads there but can't write. Boss is an admin.
 */
public class DocumentCopiesTest extends ApiTestCase {

	private User clerk;

	private User noDownload;

	private User readOnly;

	private User boss;

	private Folder workspace;

	private Folder documents;

	private Folder drafts;

	private Folder otherDocuments;

	private String token;

	@Before
	public void createLayout() throws Exception {
		// Ids restart with each test's database, so files of earlier tests would be read unseen
		FileUtils.deleteDirectory(((FSStore) Store.get()).getRoot());
		clerk = fx.user("clerk");
		noDownload = fx.user("nodownload");
		readOnly = fx.user("readonly");
		boss = fx.user("boss", "admin");
		Folder store = fx.store("Client Work");
		fx.grant(store, clerk.getUserGroup(), Permission.READ, Permission.WRITE, Permission.DOWNLOAD,
				Permission.PREVIEW);
		fx.grant(store, noDownload.getUserGroup(), Permission.READ, Permission.WRITE);
		fx.grant(store, readOnly.getUserGroup(), Permission.READ, Permission.DOWNLOAD);
		workspace = FolderDAO.get()
				.findById(fx.matter(fx.client(998, "Healdan"), 1, "Demo", store, "Documents").getFolderId(), true);
		// The test context keeps two versions of a document, and its clean-up can take a saved file; these keep all
		for (Folder quota : new Folder[] { FolderDAO.get().findById(store.getId(), true), workspace }) {
			quota.setVersionsQuota(100L);
			FolderDAO.get().store(quota, fx.folderHistory(fx.admin()));
		}
		documents = FolderDAO.get().findByName(workspace, "Documents", Tenant.DEFAULT_ID, true).get(0);
		drafts = fx.folder(documents, "Drafts");

		Folder second = fx.store("Second Store");
		fx.grant(second, clerk.getUserGroup(), Permission.READ, Permission.WRITE, Permission.DOWNLOAD);
		Folder otherWorkspace = FolderDAO.get()
				.findById(fx.matter(fx.client(999, "Other"), 7, "Elsewhere", second, "Documents").getFolderId());
		otherDocuments = FolderDAO.get().findByName(otherWorkspace, "Documents", Tenant.DEFAULT_ID, true).get(0);
		token = signIn(clerk);
	}

	@Test
	public void theCopyIsANewDocument() throws Exception {
		Document source = upload(documents, "Lease.txt", "the lease");
		// Saved again, so the source is past its first version and its file isn't the first one
		saved(number(source), "the lease, signed");
		// A tag and a property of its own, as a person's edit gives them
		Document edited = DocumentDAO.get().findById(source.getId(), true);
		edited.addTag("lease");
		edited.setValue(HealdanConstants.ATTR_COMMENTS, "The signed lease");
		DocumentHistory change = fx.documentHistory(boss);
		change.setEvent(DocumentEvent.CHANGED);
		DocumentDAO.get().store(edited, change);
		awaitAsyncWork();
		Instant before = Instant.now().minusSeconds(1);

		ApiResponse response = copy(source, drafts.getId(), null, token);

		assertEquals(response.toString(), 201, response.status());
		JsonNode document = response.json().path("document");
		long copyNumber = document.path("docNumber").asLong();
		assertNotEquals(number(source), copyNumber);
		assertEquals("/api/v1/documents/" + copyNumber, response.header("Location"));
		assertEquals("Lease.txt", document.path("name").textValue());
		assertEquals(drafts.getId(), document.path("folder").path("id").asLong());
		assertEquals(Filer.firstVersion(), document.path("version").textValue());
		assertEquals(Filer.firstVersion(), document.path("fileVersion").textValue());
		assertFalse(response.json().path("linked").booleanValue());
		Instant filed = Instant.parse(document.path("dateFiled").textValue());
		assertFalse(filed.toString(), filed.isBefore(before));
		assertFalse(filed.toString(), filed.isAfter(Instant.now().plusSeconds(1)));

		Document copy = byNumber(copyNumber);
		// Its version record is there when the answer is
		assertEquals(List.of(Filer.firstVersion() + " event.stored"), versions(copy));
		assertArrayEquals("the lease, signed".getBytes(StandardCharsets.UTF_8), content(copyNumber));
		// What it carries: the tags, the properties and their template
		Document read = DocumentDAO.get().findById(copy.getId(), true);
		assertEquals(java.util.Set.of("lease"), read.getTagsAsWords());
		assertEquals("The signed lease", value(copy, HealdanConstants.ATTR_COMMENTS));
		assertEquals(jdbc().queryForObject("select ld_templateid from ld_document where ld_id = ?", Long.class,
				source.getId()), jdbc().queryForObject("select ld_templateid from ld_document where ld_id = ?",
						Long.class, copy.getId()));
		// The source is as it was
		assertEquals("2.0", DocumentDAO.get().findById(source.getId()).getVersion());
		assertEquals(documents.getId(), DocumentDAO.get().findById(source.getId()).getFolder().getId());
	}

	@Test
	public void stampsTheCopyWithItsOwnDocId() throws Exception {
		Document source = upload(documents, "Lease.docx", StampFixtures.docx("#999 v9.9"));
		// Its digest, as CE's digest task writes it, and a revision past the first, as an older document may have
		DocumentDAO.get().updateDigest(DocumentDAO.get().findById(source.getId(), true));
		jdbc().update("update ld_document set ld_revision = '7.3' where ld_id = ?", source.getId());
		Context.get(CacheEvictor.class).evictDocuments(List.of(source.getId()));
		String sourceDigest = jdbc().queryForObject("select ld_digest from ld_document where ld_id = ?", String.class,
				source.getId());
		assertNotNull(sourceDigest);

		ApiResponse response = copy(source, drafts.getId(), null, token);

		assertEquals(response.toString(), 201, response.status());
		long copyNumber = response.json().path("document").path("docNumber").asLong();
		assertEquals("#%d v%s".formatted(copyNumber, Filer.firstVersion()),
				StampFixtures.docxProperty(content(copyNumber), PROPERTY));
		// The source's file is as it was
		assertEquals("#999 v9.9", StampFixtures.docxProperty(content(number(source)), PROPERTY));
		// Its bytes are its own, so the source's digest isn't its; CE's digest task fills a missing one
		long copyId = byNumber(copyNumber).getId();
		for (String table : List.of("ld_document where ld_id = ?", "ld_version where ld_documentid = ?")) {
			Map<String, Object> row = jdbc().queryForMap("select ld_digest, ld_revision from " + table, copyId);
			assertNotEquals(table, sourceDigest, row.get("ld_digest"));
			assertEquals(table, Filer.firstVersion(), row.get("ld_revision"));
		}
	}

	@Test
	public void takesTheTargetMattersClientAndMatter() throws Exception {
		AttributeSet set = AttributeSetDAO.get().findByName(HealdanConstants.PROFILE_TEMPLATE, Tenant.DEFAULT_ID, true);
		AttributeOptionDAO.get().store(new AttributeOption(set.getId(), "docclass", "Letters"));
		AttributeOptionDAO.get().store(new AttributeOption(set.getId(), "docclass", "Memos"));
		Folder other = FolderDAO.get().findById(otherDocuments.getId(), true);
		other.setValue("docclass", "Letters");
		FolderHistory change = fx.folderHistory(fx.admin());
		change.setEvent(FolderEvent.CHANGED);
		FolderDAO.get().store(other, change);
		long sourceNumber = filed(documents, "Memo.txt", "a memo", Map.of("docclass", "Memos"));
		Document reference = upload(otherDocuments, "Reference.txt", "filed there");

		ApiResponse response = copy(byNumber(sourceNumber), otherDocuments.getId(), null, token);

		assertEquals(response.toString(), 201, response.status());
		Document copy = byNumber(response.json().path("document").path("docNumber").asLong());
		assertEquals("999", value(copy, HealdanConstants.ATTR_CLIENT));
		assertEquals(value(reference, HealdanConstants.ATTR_MATTER), value(copy, HealdanConstants.ATTR_MATTER));
		assertNotEquals(value(byNumber(sourceNumber), HealdanConstants.ATTR_MATTER),
				value(copy, HealdanConstants.ATTR_MATTER));
		// The document's own Class, not the folder's
		assertEquals("Memos", value(copy, "docclass"));
		assertEquals("998", value(byNumber(sourceNumber), HealdanConstants.ATTR_CLIENT));
	}

	@Test
	public void carriesNothingElse() throws Exception {
		Document source = upload(documents, "Lease.txt", "the lease");
		Document other = upload(documents, "Other.txt", "other");
		DocumentLinks.link(source, other, "default");
		DocumentNote note = new DocumentNote();
		note.setDocId(source.getId());
		note.setTenantId(Tenant.DEFAULT_ID);
		note.setUserId(boss.getId());
		note.setUsername(boss.getUsername());
		note.setMessage("A note");
		note.setFileVersion(source.getFileVersion());
		DocumentNoteDAO.get().store(note);
		Document stored = DocumentDAO.get().findById(source.getId(), true);
		stored.setValue(HealdanConstants.ATTR_LEGACYDOCNUM, "OLD-42");
		DocumentDAO.get().store(stored);
		stored = DocumentDAO.get().findById(source.getId(), true);
		stored.setImmutable(true);
		DocumentDAO.get().store(stored);
		// Last, as a store of the document writes its rows as Hibernate holds them
		fx.documentRow(source.getId(), clerk.getUserGroup().getId(), Permission.READ, Permission.WRITE,
				Permission.DOWNLOAD);
		// A workflow's status, a filler and a colour, as LogicalDOC's own screens can give them
		jdbc().update("update ld_document set ld_workflowstatus = 'Approved', ld_workflowstatusdisp = '<b>Approved</b>',"
				+ " ld_fillerid = 9999, ld_color = 'red' where ld_id = ?", source.getId());
		// The row was written past Hibernate: the source as the route reads it has it
		Context.get(CacheEvictor.class).evictDocuments(List.of(source.getId()));
		Document read = DocumentDAO.get().findById(source.getId(), true);
		assertTrue(read.isImmutable());
		assertEquals("OLD-42", read.getValue(HealdanConstants.ATTR_LEGACYDOCNUM));
		assertEquals(1, count("select count(*) from ld_document_acl where ld_docid = ?", source.getId()));
		assertEquals(1, count("select count(*) from ld_note where ld_docid = ? and ld_deleted = 0", source.getId()));

		ApiResponse response = copy(source, drafts.getId(), null, token);

		assertEquals(response.toString(), 201, response.status());
		assertTrue(response.json().path("document").path("hold").isNull());
		long copyId = byNumber(response.json().path("document").path("docNumber").asLong()).getId();
		assertEquals(0, count("select count(*) from ld_document_acl where ld_docid = ?", copyId));
		assertEquals(0, count("select count(*) from ld_note where ld_docid = ?", copyId));
		assertEquals(0, count("select count(*) from ld_link where ld_docid1 = ? or ld_docid2 = ?", copyId, copyId));
		assertEquals(0, count("select count(*) from ld_document_ext where ld_docid = ? and ld_name = ? "
				+ "and ld_stringvalue is not null", copyId, HealdanConstants.ATTR_LEGACYDOCNUM));
		Map<String, Object> row = jdbc().queryForMap(
				"select ld_immutable, ld_status, ld_lockuserid, ld_links, ld_comment, ld_password from ld_document"
						+ " where ld_id = ?",
				copyId);
		assertEquals(0, ((Number) row.get("ld_immutable")).intValue());
		assertEquals(0, ((Number) row.get("ld_status")).intValue());
		assertNull(row.get("ld_lockuserid"));
		assertEquals(0, ((Number) row.get("ld_links")).intValue());
		assertNull(row.get("ld_comment"));
		assertNull(row.get("ld_password"));
		// A new document: no workflow's status, no filler but the folder's, no colour
		Map<String, Object> marks = jdbc().queryForMap("select ld_workflowstatus, ld_workflowstatusdisp, ld_fillerid,"
				+ " ld_color from ld_document where ld_id = ?", copyId);
		assertNull(marks.get("ld_workflowstatus"));
		assertNull(marks.get("ld_workflowstatusdisp"));
		assertNull(marks.get("ld_fillerid"));
		assertNull(marks.get("ld_color"));
		// The source keeps all of it
		assertEquals("red", jdbc().queryForObject("select ld_color from ld_document where ld_id = ?", String.class,
				source.getId()));
		assertEquals(1, count("select count(*) from ld_document_acl where ld_docid = ?", source.getId()));
		assertTrue(DocumentDAO.get().findById(source.getId()).isImmutable());
	}

	@Test
	public void aHeldSourceStillCopies() throws Exception {
		Document source = upload(documents, "Lease.txt", "the lease");
		saved(number(source), "the lease, as last saved");
		DocumentHistory checkout = fx.documentHistory(boss);
		checkout.setEvent(DocumentEvent.CHECKEDOUT);
		DocumentManager.get().checkout(source.getId(), checkout);

		ApiResponse response = copy(source, drafts.getId(), null, token);

		assertEquals(response.toString(), 201, response.status());
		JsonNode document = response.json().path("document");
		assertTrue(document.path("hold").isNull());
		assertArrayEquals("the lease, as last saved".getBytes(StandardCharsets.UTF_8),
				content(document.path("docNumber").asLong()));
		assertNull(jdbc().queryForObject("select ld_lockuserid from ld_document where ld_id = ?", Long.class,
				byNumber(document.path("docNumber").asLong()).getId()));
		// Still the other person's
		assertEquals(boss.getId(), DocumentDAO.get().findById(source.getId()).getLockUserId().longValue());
	}

	@Test
	public void needsDownloadOnTheSource() throws Exception {
		Document source = upload(documents, "Lease.txt", "the lease");
		String as = signIn(noDownload);
		DbSnapshot before = fx.snapshot();

		ApiResponse refused = copy(source, drafts.getId(), null, as);

		assertEquals(refused.toString(), 403, refused.status());
		assertEquals("forbidden", refused.code());
		assertEquals("no-download", refused.json().path("cause").textValue());
		before.assertUnchanged();
	}

	@Test
	public void needsWriteOnTheTarget() throws Exception {
		Document source = upload(documents, "Lease.txt", "the lease");
		String as = signIn(readOnly);
		DbSnapshot before = fx.snapshot();

		ApiResponse refused = copy(source, drafts.getId(), null, as);

		assertEquals(refused.toString(), 403, refused.status());
		assertEquals("forbidden", refused.code());
		assertEquals("no-write", refused.json().path("cause").textValue());
		before.assertUnchanged();
	}

	@Test
	public void refusesTheFilingRules() throws Exception {
		Document source = upload(documents, "Lease.txt", "the lease");
		String readOnlyToken = signIn(readOnly);
		DbSnapshot before = fx.snapshot();

		ApiResponse topLevel = copy(source, workspace.getId(), null, token);
		assertEquals(topLevel.toString(), 409, topLevel.status());
		assertEquals("filing-rule", topLevel.code());
		// Before the permissions: a person who couldn't write there is told the rule
		assertEquals("filing-rule", copy(source, workspace.getId(), null, readOnlyToken).code());
		before.assertUnchanged();
	}

	@Test
	public void refusesWhatCantBeRead() throws Exception {
		Document source = upload(documents, "Lease.txt", "the lease");
		Folder hidden = fx.store("Private");
		DbSnapshot before = fx.snapshot();

		assertEquals(404, copy(source, hidden.getId(), null, token).status());
		assertEquals(404, copy(source, 987654321L, null, token).status());
		assertEquals(404, post("/api/v1/documents/987654321/copy").token(token)
				.json(Map.of("folderId", drafts.getId())).send().status());
		ApiResponse none = post(path(source) + "/copy").token(token).json(Map.of()).send();
		assertEquals(none.toString(), 400, none.status());
		before.assertUnchanged();
	}

	@Test
	public void refusesAnAlias() throws Exception {
		Document source = upload(documents, "Lease.txt", "the lease");
		Document shortcut = fx.legacyShortcut(source, drafts);
		awaitAsyncWork();

		// A shortcut has no address of its own in the API
		assertEquals(404, copy(shortcut, drafts.getId(), null, token).status());
		// A folder's copy (task 6) hands its documents straight to the copy
		try {
			DocumentCopies.copy(DocumentDAO.get().findById(shortcut.getId()), drafts, new Caller(clerk, null, null));
			fail("A shortcut was copied");
		} catch (ApiProblem refused) {
			assertEquals(409, refused.status());
			assertEquals("refused", refused.code());
			assertEquals("Copy the document it points to.", refused.detail());
		}
	}

	@Test
	public void refusesAProtectedSource() throws Exception {
		Document source = upload(documents, "Lease.txt", "the lease");
		com.logicaldoc.healdan.support.HealdanFixtures.protectFromBefore(source, "S3cret-pw!");
		DbSnapshot before = fx.snapshot();

		ApiResponse refused = copy(source, drafts.getId(), null, token);

		assertEquals(refused.toString(), 403, refused.status());
		assertTrue(refused.json().path("detail").textValue().contains("protected by a password"));
		// Its own cause, so a client can say why rather than speak of permissions
		assertEquals("protected", refused.json().path("cause").textValue());
		before.assertUnchanged();
	}

	@Test
	public void refusesAnEmptyFile() throws Exception {
		Document source = upload(documents, "Lease.txt", "the lease");
		Document stored = DocumentDAO.get().findById(source.getId());
		// Emptied in storage, as CE stores no empty file of its own
		Store.get().store(new ByteArrayInputStream(new byte[0]),
				StoreResource.builder().docId(source.getId()).fileVersion(stored.getFileVersion()).build());
		DbSnapshot before = fx.snapshot();

		ApiResponse refused = copy(source, drafts.getId(), null, token);

		assertEquals(refused.toString(), 409, refused.status());
		assertEquals("refused", refused.code());
		assertEquals(DocumentCopies.EMPTY.formatted(number(source)), refused.json().path("detail").textValue());
		before.assertUnchanged();
	}

	@Test
	public void refusesAnEmailTheMatterHolds() throws Exception {
		Document email = upload(documents, "parts-attached.eml", fixture("parts-attached.eml"));

		ApiResponse refused = copy(email, drafts.getId(), null, token);
		assertEquals(refused.toString(), 409, refused.status());
		assertEquals("already-filed", refused.code());
		assertEquals(number(email), refused.json().path("document").path("docNumber").asLong());

		ApiResponse copied = copy(email, otherDocuments.getId(), null, token);
		assertEquals(copied.toString(), 201, copied.status());
		Document copy = byNumber(copied.json().path("document").path("docNumber").asLong());
		assertEquals(1, count("select count(*) from hd_email where hd_docid = ?", copy.getId()));
		// And now that matter holds it too
		assertEquals("already-filed", copy(email, otherDocuments.getId(), null, token).code());
	}

	@Test
	public void linksWhenAsked() throws Exception {
		Document source = upload(documents, "Lease.txt", "the lease");

		ApiResponse response = copy(source, drafts.getId(), true, token);

		assertEquals(response.toString(), 201, response.status());
		assertTrue(response.json().path("linked").booleanValue());
		long copyNumber = response.json().path("document").path("docNumber").asLong();
		JsonNode links = get("/api/v1/documents/" + copyNumber + "/links").token(token).send().json().path("items");
		assertEquals(1, links.size());
		assertEquals("copied-from", links.get(0).path("kind").textValue());
		assertEquals(number(source), links.get(0).path("document").path("docNumber").asLong());

		// Not asked: no link
		ApiResponse unlinked = copy(source, drafts.getId(), false, token);
		assertFalse(unlinked.json().path("linked").booleanValue());
		long other = unlinked.json().path("document").path("docNumber").asLong();
		assertEquals(0, get("/api/v1/documents/" + other + "/links").token(token).send().json().path("total").asInt());
	}

	@Test
	public void aLinkThatFailsLeavesTheCopy() throws Exception {
		Document source = upload(documents, "Lease.txt", "the lease");
		DocumentLinks.beforeLinkStored = () -> {
			throw new IllegalStateException("The link can't be stored");
		};

		ApiResponse response = copy(source, drafts.getId(), true, token);

		assertEquals(response.toString(), 201, response.status());
		assertFalse(response.json().path("linked").booleanValue());
		Document copy = byNumber(response.json().path("document").path("docNumber").asLong());
		assertEquals(0, copy.getDeleted());
		assertEquals(drafts.getId(), copy.getFolder().getId());
		assertEquals(0, count("select count(*) from ld_link where ld_docid1 = ? or ld_docid2 = ?", copy.getId(),
				copy.getId()));
	}

	@Test
	public void recordsTheCopyOnTheSource() throws Exception {
		Document source = upload(documents, "Lease.txt", "the lease");

		ApiResponse response = copy(source, drafts.getId(), null, token);

		assertEquals(response.toString(), 201, response.status());
		List<Map<String, Object>> rows = jdbc().queryForList(
				"select ld_comment, ld_userid from ld_history where ld_docid = ? and ld_event = ?", source.getId(),
				DocumentEvent.COPYED.toString());
		assertEquals(1, rows.size());
		assertTrue(String.valueOf(rows.get(0).get("ld_comment")),
				String.valueOf(rows.get(0).get("ld_comment")).endsWith("/Drafts/Lease.txt"));
		assertEquals(clerk.getId(), ((Number) rows.get(0).get("ld_userid")).longValue());
		// The copy's own history starts with its filing
		long copyId = byNumber(response.json().path("document").path("docNumber").asLong()).getId();
		// Filed by the person who copied it, not the source's uploader
		Map<String, Object> filer = jdbc().queryForMap(
				"select ld_creatorid, ld_publisherid from ld_document where ld_id = ?", copyId);
		assertEquals(clerk.getId(), ((Number) filer.get("ld_creatorid")).longValue());
		assertEquals(clerk.getId(), ((Number) filer.get("ld_publisherid")).longValue());
		assertEquals(boss.getId(), DocumentDAO.get().findById(source.getId()).getPublisherId());
		assertEquals(List.of(DocumentEvent.STORED.toString()), jdbc().queryForList(
				"select ld_event from ld_history where ld_docid = ? order by ld_id", String.class, copyId));
	}

	@Test
	public void worksOnTheWebSession() throws Exception {
		Document source = upload(documents, "Lease.txt", "the lease");

		ApiResponse response = post(path(source) + "/copy").webSession(signInWeb(clerk))
				.json(Map.of("folderId", drafts.getId())).send();

		assertEquals(response.toString(), 201, response.status());
	}

	@After
	public void putBackTheSeam() {
		DocumentLinks.beforeLinkStored = null;
	}

	private ApiResponse copy(Document source, long folderId, Boolean link, String as) {
		Map<String, Object> body = new LinkedHashMap<>();
		body.put("folderId", folderId);
		if (link != null)
			body.put("link", link);
		return post(path(source) + "/copy").token(as).json(body).send();
	}

	private Document upload(Folder folder, String name, String text) throws Exception {
		return upload(folder, name, text.getBytes(StandardCharsets.UTF_8));
	}

	private Document upload(Folder folder, String name, byte[] content) throws Exception {
		Document d = fx.upload(folder, name, content, boss);
		awaitAsyncWork();
		return DocumentDAO.get().findById(d.getId(), true);
	}

	/** Files a document through the API, with properties, as the clerk */
	private long filed(Folder folder, String name, String text, Map<String, Object> properties) throws Exception {
		Map<String, Object> body = new LinkedHashMap<>();
		body.put("folderId", folder.getId());
		body.put("properties", properties);
		ApiResponse response = post("/api/v1/documents").token(token)
				.part("document", ApiJson.mapper().writeValueAsString(body))
				.file("file", name, text.getBytes(StandardCharsets.UTF_8)).send();
		assertEquals(response.toString(), 201, response.status());
		awaitAsyncWork();
		return response.json().path("docNumber").asLong();
	}

	/** Saves a new version of the document through the API, as the clerk */
	private void saved(long docNumber, String text) throws Exception {
		ApiResponse response = post("/api/v1/documents/" + docNumber + "/versions").token(token)
				.part("version", ApiJson.mapper().writeValueAsString(Map.of("kind", "version")))
				.file("file", "Lease.txt", text.getBytes(StandardCharsets.UTF_8)).send();
		assertEquals(response.toString(), 201, response.status());
		awaitAsyncWork();
	}

	private byte[] content(long docNumber) {
		ApiResponse response = get("/api/v1/documents/" + docNumber + "/content").token(signInAdmin()).send();
		assertEquals(response.toString(), 200, response.status());
		return response.body();
	}

	private static Document byNumber(long docNumber) throws Exception {
		return DocumentDAO.get().findByCustomId(Long.toString(docNumber), Tenant.DEFAULT_ID);
	}

	private static String value(Document d, String attribute) throws Exception {
		Object value = DocumentDAO.get().findById(d.getId(), true).getValue(attribute);
		return value != null ? value.toString() : null;
	}

	/** The document's version records that aren't deleted, oldest first: number and event */
	private List<String> versions(Document d) {
		return jdbc().queryForList("select ld_version, ld_event from ld_version where ld_documentid = ? "
				+ "and ld_deleted = 0 order by ld_id", d.getId()).stream()
				.map(r -> "%s %s".formatted(r.get("ld_version"), r.get("ld_event"))).toList();
	}

	private int count(String sql, Object... arguments) {
		return jdbc().queryForObject(sql, Integer.class, arguments).intValue();
	}

	private static long number(Document d) {
		return Long.parseLong(d.getCustomId());
	}

	private static String path(Document d) {
		return "/api/v1/documents/" + number(d);
	}

	private static byte[] fixture(String name) throws IOException {
		try (var in = DocumentCopiesTest.class.getResourceAsStream("/email/" + name)) {
			if (in == null)
				throw new IOException("No fixture " + name);
			return in.readAllBytes();
		}
	}
}
