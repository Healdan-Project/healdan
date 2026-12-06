// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api;

import static com.logicaldoc.healdan.stamp.StampFixtures.PROPERTY;
import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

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
import com.logicaldoc.core.document.DocumentEvent;
import com.logicaldoc.core.document.DocumentHistory;
import com.logicaldoc.core.document.DocumentManager;
import com.logicaldoc.core.document.DocumentStatus;
import com.logicaldoc.core.folder.Folder;
import com.logicaldoc.core.folder.FolderDAO;
import com.logicaldoc.core.security.Permission;
import com.logicaldoc.core.security.Tenant;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.core.store.FSStore;
import com.logicaldoc.core.store.Store;
import com.logicaldoc.core.store.StoreResource;
import com.logicaldoc.healdan.stamp.StampFixtures;
import com.logicaldoc.healdan.support.DbSnapshot;
import com.logicaldoc.healdan.support.HealdanFixtures;
import com.logicaldoc.healdan.support.OfficeFiles;
import com.logicaldoc.healdan.util.StorageUnreachableException;

/**
 * {@code POST /v1/documents/{docNumber}/versions/{version}/restore}: an
 * earlier version's file as a new version (spec section 5).
 * <p>
 * Clerk reads, writes and downloads in matter 998.1; Reader may read and
 * download only; Outsider has no grant. Boss is an admin.
 */
public class VersionRestoreTest extends ApiTestCase {

	/** Where the restore's copies go in these tests ({@link VersionRestore#tempFolder}) */
	private static final File TEMP = new File("target/restore-temp");

	private User clerk;

	private User reader;

	private User outsider;

	private User boss;

	private Folder documents;

	@Before
	public void createLayout() throws Exception {
		// Ids restart with each test's database, so files of earlier tests would be read unseen
		FileUtils.deleteDirectory(((FSStore) Store.get()).getRoot());
		// The restore's copies go to a folder of the test's own, which no other run shares
		FileUtils.deleteDirectory(TEMP);
		TEMP.mkdirs();
		VersionRestore.tempFolder = TEMP;
		clerk = fx.user("clerk");
		reader = fx.user("reader");
		outsider = fx.user("outsider");
		boss = fx.user("boss", "admin");
		Folder store = fx.store("Client Work");
		fx.grant(store, clerk.getUserGroup(), Permission.READ, Permission.WRITE, Permission.DOWNLOAD);
		fx.grant(store, reader.getUserGroup(), Permission.READ, Permission.DOWNLOAD);
		Folder workspace = FolderDAO.get()
				.findById(fx.matter(fx.client(998, "Healdan"), 1, "Demo", store, "Documents").getFolderId(), true);
		// The test context keeps two versions of a document; the Store and the matter keep all of them
		for (Folder quota : new Folder[] { FolderDAO.get().findById(store.getId(), true), workspace }) {
			quota.setVersionsQuota(100L);
			FolderDAO.get().store(quota, fx.folderHistory(fx.admin()));
		}
		documents = FolderDAO.get().findByName(workspace, "Documents", Tenant.DEFAULT_ID, true).get(0);
	}

	@Test
	public void restoresTheFileAsANewVersion() throws Exception {
		Document d = savedThreeTimes();
		String token = signIn(clerk);
		int rows = versions(token, d).size();

		ApiResponse restored = restore(token, d, "1.1");

		// A new Version at the top, as Upload New Version makes
		assertEquals(restored.toString(), 200, restored.status());
		assertEquals("2.0", restored.json().path("version").textValue());
		assertEquals("2.0", restored.json().path("fileVersion").textValue());
		assertTrue(restored.json().path("hold").isNull());
		JsonNode versions = versions(token, d);
		assertEquals(rows + 1, versions.size());
		JsonNode top = versions.get(0);
		assertEquals("2.0", top.path("version").textValue());
		assertEquals("2.0", top.path("fileVersion").textValue());
		assertEquals("version", top.path("kind").textValue());
		assertEquals("Restored from Version 1.1", top.path("comment").textValue());
		assertEquals(clerk.getId(), top.path("by").path("id").asLong());
		// Nothing between is lost
		assertArrayEquals(bytes("four"), content(token, d, "1.4"));
		assertArrayEquals(bytes("two"), content(token, d, null));
		Document after = DocumentDAO.get().findById(d.getId());
		assertEquals(DocumentStatus.UNLOCKED, after.getStatus());
		assertNull(after.getLockUserId());
	}

	@Test
	public void keepsPropertiesNameAndFolder() throws Exception {
		Document d = savedThreeTimes();
		MockHttpSession web = signInWeb(clerk);
		JsonNode before = get(properties(d)).webSession(web).send().json();

		// The web session's route, as the app calls it
		ApiResponse restored = post(path(d, "1.1")).webSession(web).send();

		assertEquals(restored.toString(), 200, restored.status());
		assertEquals("a.txt", restored.json().path("name").textValue());
		assertEquals(documents.getId(), restored.json().path("folder").path("id").asLong());
		JsonNode after = get(properties(d)).webSession(web).send().json();
		assertEquals("OLD-1", value(after, "legacydocnum"));
		assertEquals(before, after);
	}

	@Test
	public void stampsTheNewVersion() throws Exception {
		Document d = file("Lease.docx", StampFixtures.docx("#999 v9.9"));
		long n = number(d);
		String token = signIn(clerk);
		assertEquals(201, save(token, d, "Lease.docx", StampFixtures.docx("#%d v1.0".formatted(n))).status());
		assertEquals(201, save(token, d, "Lease.docx", StampFixtures.docx("#%d v1.1".formatted(n))).status());
		assertEquals("#%d v1.1".formatted(n), StampFixtures.docxProperty(content(token, d, "1.1"), PROPERTY));

		ApiResponse restored = restore(token, d, "1.1");

		assertEquals(restored.toString(), 200, restored.status());
		assertEquals("2.0", restored.json().path("fileVersion").textValue());
		byte[] stored = content(token, d, null);
		assertEquals("#%d v2.0".formatted(n), StampFixtures.docxProperty(stored, PROPERTY));
		assertEquals(List.of("#%d v2.0".formatted(n), "#%d v2.0".formatted(n)),
				StampFixtures.docxFieldTexts(stored, PROPERTY));
		// The version restored keeps its own stamp
		assertEquals("#%d v1.1".formatted(n), StampFixtures.docxProperty(content(token, d, "1.1"), PROPERTY));
	}

	@Test
	public void takesTheOldExtension() throws Exception {
		// As a .doc that later became a .docx, in files that aren't Office files
		Document d = file("a.txt", bytes("one"));
		// The API keeps a document's extension, so the Classic Interface's rename stands in
		DocumentHistory renamed = fx.documentHistory(boss);
		renamed.setEvent(DocumentEvent.RENAMED);
		DocumentManager.get().rename(d.getId(), "a.csv", renamed).get();
		String token = signIn(clerk);
		assertEquals(201, save(token, d, "a.csv", bytes("two")).status());

		ApiResponse restored = restore(token, d, "1.0");

		assertEquals(restored.toString(), 200, restored.status());
		assertEquals("a.txt", restored.json().path("name").textValue());
		assertEquals("a.txt", DocumentDAO.get().findById(d.getId()).getFileName());
		assertArrayEquals(bytes("one"), content(token, d, null));
		// Named as the Versions tab names a whole version
		assertEquals("Restored from Version 1", versions(token, d).get(0).path("comment").textValue());
	}

	@Test
	public void countsTheRestoredFilesPagesAsItsOwnKind() throws Exception {
		// A 3-page PDF, later a text file: CE's check-in counts with the name the document had before the restore
		Document d = file("b.pdf", OfficeFiles.pdf(3));
		DocumentHistory renamed = fx.documentHistory(boss);
		renamed.setEvent(DocumentEvent.RENAMED);
		DocumentManager.get().rename(d.getId(), "b.txt", renamed).get();
		String token = signIn(clerk);
		assertEquals(201, save(token, d, "b.txt", bytes("two")).status());
		assertEquals(1, DocumentDAO.get().findById(d.getId()).getPages());

		ApiResponse restored = restore(token, d, "1.0");

		assertEquals(restored.toString(), 200, restored.status());
		Document after = DocumentDAO.get().findById(d.getId());
		assertEquals("b.pdf", after.getFileName());
		assertEquals(3, after.getPages());
	}

	@Test
	public void aRowThatKeptItsFileRestoresThatFile() throws Exception {
		Document d = savedThreeTimes();
		String token = signIn(clerk);
		// 1.3 is the change of properties, which kept 1.2's file
		JsonNode row = versions(token, d).get(1);
		assertEquals("1.3", row.path("version").textValue());
		assertEquals("1.2", row.path("fileVersion").textValue());

		ApiResponse restored = restore(token, d, "1.3");

		assertEquals(restored.toString(), 200, restored.status());
		assertArrayEquals(bytes("three"), content(token, d, null));
		assertEquals("Restored from Version 1.3", versions(token, d).get(0).path("comment").textValue());
	}

	@Test
	public void refusesWithoutWrite() throws Exception {
		Document d = savedThreeTimes();
		String token = signIn(reader);
		DbSnapshot before = fx.snapshot();

		ApiResponse refused = restore(token, d, "1.1");

		assertEquals(refused.toString(), 403, refused.status());
		assertEquals("forbidden", refused.code());
		before.assertUnchanged();
	}

	@Test
	public void refusesAProtectedDocument() throws Exception {
		Document d = savedThreeTimes();
		// Healdan refuses giving one a password now: a document protected before it
		HealdanFixtures.protectFromBefore(d, "S3cret-pw!");
		String token = signIn(clerk);
		DbSnapshot before = fx.snapshot();

		ApiResponse refused = restore(token, d, "1.1");

		assertEquals(refused.toString(), 403, refused.status());
		assertEquals("forbidden", refused.code());
		assertEquals(DocumentResource.PROTECTED.formatted(number(d)), refused.json().path("detail").textValue());
		before.assertUnchanged();
	}

	@Test
	public void refusesTheCallersCheckOutOnAnotherDevice() throws Exception {
		Document d = savedThreeTimes();
		String mac = signIn("mac-1");
		String linux = signIn("linux-2");
		ApiResponse out = post("/api/v1/documents/" + number(d) + "/checkout").token(mac).send();
		assertEquals(out.toString(), 200, out.status());
		DbSnapshot before = fx.snapshot();

		ApiResponse refused = restore(linux, d, "1.1");

		assertEquals(refused.toString(), 409, refused.status());
		assertEquals("held-elsewhere", refused.code());
		assertEquals("mac-1", refused.json().path("hold").path("device").path("id").textValue());
		before.assertUnchanged();
	}

	@Test
	public void refusesAnArchivedDocumentAsTheSaveDoes() throws Exception {
		Document d = savedThreeTimes();
		Document stored = DocumentDAO.get().findById(d.getId(), true);
		stored.setStatus(DocumentStatus.ARCHIVED);
		DocumentDAO.get().store(stored);
		String token = signIn(clerk);
		DbSnapshot before = fx.snapshot();

		ApiResponse refused = restore(token, d, "1.1");

		assertEquals(refused.toString(), 409, refused.status());
		assertEquals("refused", refused.code());
		assertEquals("Document #%d is archived and can't be changed.".formatted(number(d)),
				refused.json().path("detail").textValue());
		before.assertUnchanged();
	}

	@Test
	public void refusesAnyHold() throws Exception {
		Document d = savedThreeTimes();
		String token = signIn(clerk);

		// The caller's own check-out: check in or release first
		DocumentHistory checkout = fx.documentHistory(clerk);
		checkout.setEvent(DocumentEvent.CHECKEDOUT);
		DocumentManager.get().checkout(d.getId(), checkout);
		DbSnapshot own = fx.snapshot();
		ApiResponse checkedOut = restore(token, d, "1.1");
		assertEquals(checkedOut.toString(), 409, checkedOut.status());
		assertEquals("checked-out", checkedOut.code());
		assertEquals("Document #%d is checked out to you. Check it in or release it first.".formatted(number(d)),
				checkedOut.json().path("detail").textValue());
		assertEquals(clerk.getId(), checkedOut.json().path("hold").path("by").path("id").asLong());
		own.assertUnchanged();

		// Someone else's lock
		DocumentHistory unlock = fx.documentHistory(clerk);
		unlock.setEvent(DocumentEvent.UNLOCKED);
		DocumentManager.get().unlock(d.getId(), unlock);
		DocumentHistory lock = fx.documentHistory(boss);
		lock.setEvent(DocumentEvent.LOCKED);
		DocumentManager.get().lock(d.getId(), DocumentStatus.LOCKED, lock);
		DbSnapshot locked = fx.snapshot();
		ApiResponse refused = restore(token, d, "1.1");
		assertEquals(refused.toString(), 409, refused.status());
		assertEquals("locked", refused.code());
		assertEquals(boss.getId(), refused.json().path("hold").path("by").path("id").asLong());
		locked.assertUnchanged();
	}

	@Test
	public void refusesImmutableAsTheSaveDoes() throws Exception {
		Document d = savedThreeTimes();
		DocumentManager.get().makeImmutable(d.getId(), fx.documentHistory(boss));
		List<String> tokens = List.of(signIn(clerk), signIn(boss));
		DbSnapshot before = fx.snapshot();

		// CE checks in an immutable document for nobody, administrators included
		for (String token : tokens) {
			ApiResponse refused = restore(token, d, "1.1");
			assertEquals(refused.toString(), 409, refused.status());
			assertEquals("refused", refused.code());
			assertEquals("Document #%d is immutable and can't be changed.".formatted(number(d)),
					refused.json().path("detail").textValue());
		}
		before.assertUnchanged();
	}

	@Test
	public void refusesTheCurrentFile() throws Exception {
		Document d = savedThreeTimes();
		String token = signIn(clerk);
		DbSnapshot before = fx.snapshot();

		ApiResponse refused = restore(token, d, "1.4");

		assertEquals(refused.toString(), 409, refused.status());
		assertEquals("already-current", refused.code());
		assertEquals("Version 1.4's file is document #%d's current one.".formatted(number(d)),
				refused.json().path("detail").textValue());
		before.assertUnchanged();

		// A whole version is named as the Versions tab names it, beside the app's "Restore Version 2?"
		assertEquals(200, restore(token, d, "1.1").status());
		DbSnapshot restored = fx.snapshot();
		ApiResponse whole = restore(token, d, "2.0");
		assertEquals(whole.toString(), 409, whole.status());
		assertEquals("already-current", whole.code());
		assertEquals("Version 2's file is document #%d's current one.".formatted(number(d)),
				whole.json().path("detail").textValue());
		restored.assertUnchanged();
	}

	@Test
	public void unknownVersionIs404() throws Exception {
		Document d = savedThreeTimes();
		String token = signIn(clerk);
		String outsiderToken = signIn(outsider);
		DbSnapshot before = fx.snapshot();

		ApiResponse unknown = restore(token, d, "9.9");
		assertEquals(unknown.toString(), 404, unknown.status());
		assertEquals("not-found", unknown.code());

		// A blank version names no row, not the current file
		ApiResponse blank = restore(token, d, "%20");
		assertEquals(blank.toString(), 404, blank.status());
		assertEquals("not-found", blank.code());

		ApiResponse noDocument = post("/api/v1/documents/" + (number(d) + 1000) + "/versions/1.1/restore")
				.token(token).send();
		assertEquals(noDocument.toString(), 404, noDocument.status());

		// Unreadable is answered as missing, before anything else
		ApiResponse unreadable = restore(outsiderToken, d, "1.1");
		assertEquals(unreadable.toString(), 404, unreadable.status());
		assertEquals("not-found", unreadable.code());
		before.assertUnchanged();
	}

	@Test
	public void aFailedCheckInLeavesNoCheckOut() throws Exception {
		Document d = file("x.eml", eml("first@example.com").getBytes(StandardCharsets.UTF_8));
		String token = signIn(clerk);
		assertEquals(201, save(token, d, "x.eml", eml("second@example.com").getBytes(StandardCharsets.UTF_8))
				.status());
		// The first message is free again, and filed once more in the matter
		Document copy = file("y.eml", eml("first@example.com").getBytes(StandardCharsets.UTF_8));
		List<String> versions = versionNumbers(token, d);

		ApiResponse refused = restore(token, d, "1.0");

		assertEquals(refused.toString(), 409, refused.status());
		assertEquals("already-filed", refused.code());
		assertEquals(number(copy), refused.json().path("document").path("docNumber").asLong());
		Document after = DocumentDAO.get().findById(d.getId());
		assertEquals(DocumentStatus.UNLOCKED, after.getStatus());
		assertNull(after.getLockUserId());
		assertTrue(get("/api/v1/documents/" + number(d)).token(token).send().json().path("hold").isNull());
		assertEquals("1.1", after.getFileVersion());
		assertEquals(versions, versionNumbers(token, d));
		assertEquals(List.of(), restoreFiles());
	}

	@Test
	public void aFailedCheckInSaysWhatsLeftOfTheRestore() throws Exception {
		Document d = savedThreeTimes();
		String token = signIn(clerk);
		List<String> versions = versionNumbers(token, d);

		// Neither the document nor its version record can be written, so CE's check-in fails part-way
		ApiResponse failed = restoreFailing(token, d, "1.1", List.of("ld_version", "ld_document"));

		assertEquals(failed.toString(), 500, failed.status());
		assertEquals("server-error", failed.code());
		assertEquals("Document #%d's restore wasn't stored: it's as it was. Try the restore again.".formatted(number(d)),
				failed.json().path("detail").textValue());
		Document after = DocumentDAO.get().findById(d.getId());
		assertEquals(DocumentStatus.UNLOCKED, after.getStatus());
		assertNull(after.getLockUserId());
		assertEquals("1.4", after.getFileVersion());
		assertArrayEquals(bytes("four"), content(token, d, null));
		assertEquals(versions, versionNumbers(token, d));

		// Tried again, it's stored
		ApiResponse again = restore(token, d, "1.1");
		assertEquals(again.toString(), 200, again.status());
		assertEquals("2.0", again.json().path("fileVersion").textValue());
	}

	@Test
	public void aRestoreWithoutItsVersionRecordSaysSo() throws Exception {
		Document d = savedThreeTimes();
		String token = signIn(clerk);

		// CE checks the file in, but can't write its version record
		ApiResponse failed = restoreFailing(token, d, "1.1", List.of("ld_version"));

		assertEquals(failed.toString(), 500, failed.status());
		assertEquals("server-error", failed.code());
		assertEquals(("Document #%d's restore wasn't stored completely: its content is the version restored, as "
				+ "version 2.0, but that version isn't in its timeline. Try the restore again.").formatted(number(d)),
				failed.json().path("detail").textValue());
		Document after = DocumentDAO.get().findById(d.getId());
		assertEquals(DocumentStatus.UNLOCKED, after.getStatus());
		assertNull(after.getLockUserId());
		assertArrayEquals(bytes("two"), content(token, d, null));
	}

	@Test
	public void anUnreachableStoreLeavesNoCheckOut() throws Exception {
		Document d = savedThreeTimes();
		String token = signIn(clerk);
		List<String> versions = versionNumbers(token, d);
		unreachable();

		ApiResponse refused = restore(token, d, "1.1");

		assertEquals(refused.toString(), 503, refused.status());
		assertEquals("storage-unreachable", refused.code());
		Document after = DocumentDAO.get().findById(d.getId());
		assertEquals(DocumentStatus.UNLOCKED, after.getStatus());
		assertNull(after.getLockUserId());
		assertEquals("1.4", after.getFileVersion());
		assertEquals(versions, versionNumbers(token, d));
		assertEquals(List.of(), restoreFiles());
	}

	@After
	public void systemTempFolder() {
		VersionRestore.tempFolder = null;
	}

	/**
	 * @return a document filed as 1.0 ("one"), saved as 1.1 ("two") and 1.2
	 *         ("three"), its properties changed (1.3, keeping 1.2's file),
	 *         then saved as 1.4 ("four")
	 */
	private Document savedThreeTimes() throws Exception {
		Document d = file("a.txt", bytes("one"));
		String token = signIn(clerk);
		assertEquals(201, save(token, d, "a.txt", bytes("two")).status());
		assertEquals(201, save(token, d, "a.txt", bytes("three")).status());
		ApiResponse patched = patch(properties(d)).token(token)
				.json(Map.of("values", Map.of("legacydocnum", "OLD-1"))).send();
		assertEquals(patched.toString(), 200, patched.status());
		assertEquals(201, save(token, d, "a.txt", bytes("four")).status());
		return d;
	}

	private Document file(String name, byte[] content) throws Exception {
		Document d = fx.upload(documents, name, content, boss);
		awaitAsyncWork();
		return d;
	}

	private ApiResponse save(String token, Document d, String fileName, byte[] content) throws Exception {
		Map<String, Object> version = new LinkedHashMap<>();
		version.put("kind", "snapshot");
		return post("/api/v1/documents/" + number(d) + "/versions").token(token)
				.part("version", ApiJson.mapper().writeValueAsString(version)).file("file", fileName, content).send();
	}

	/**
	 * @return a device token for clerk, signed in on the device
	 */
	private String signIn(String device) {
		Map<String, Object> body = new LinkedHashMap<>();
		body.put("username", clerk.getUsername());
		body.put("password", HealdanFixtures.PASSWORD);
		body.put("name", "Test device");
		body.put("device", Map.of("id", device));
		ApiResponse response = post("/api/v1/auth/tokens").json(body).send();
		assertEquals(response.toString(), 201, response.status());
		return response.json().path("token").textValue();
	}

	private ApiResponse restore(String token, Document d, String version) {
		return post(path(d, version)).token(token).send();
	}

	/**
	 * Restores while the tables refuse a row with a restore's comment. A
	 * check, not a narrower column as SaveTest's, as changing a column's type
	 * breaks the plans the pool's connections have cached for reading it.
	 */
	private ApiResponse restoreFailing(String token, Document d, String version, List<String> tables) {
		for (String table : tables)
			jdbc().execute("alter table " + table
					+ " add constraint no_restore check (ld_comment not like 'Restored from%') not valid");
		try {
			return restore(token, d, version);
		} finally {
			for (String table : tables)
				jdbc().execute("alter table " + table + " drop constraint no_restore");
		}
	}

	private static String path(Document d, String version) {
		return "/api/v1/documents/" + number(d) + "/versions/" + version + "/restore";
	}

	private static String properties(Document d) {
		return "/api/v1/documents/" + number(d) + "/properties";
	}

	private static long number(Document d) {
		return Long.parseLong(d.getCustomId());
	}

	private static byte[] bytes(String text) {
		return text.getBytes(StandardCharsets.UTF_8);
	}

	private JsonNode versions(String token, Document d) {
		ApiResponse response = get("/api/v1/documents/" + number(d) + "/versions").token(token).send();
		assertEquals(response.toString(), 200, response.status());
		return response.json().path("items");
	}

	private List<String> versionNumbers(String token, Document d) {
		List<String> numbers = new ArrayList<>();
		for (JsonNode row : versions(token, d))
			numbers.add(row.path("version").textValue());
		return numbers;
	}

	private byte[] content(String token, Document d, String version) {
		ApiResponse response = get("/api/v1/documents/" + number(d) + "/content"
				+ (version != null ? "?version=" + version : "")).token(token).send();
		assertEquals(response.toString(), 200, response.status());
		return response.body();
	}

	/** A property's value, from a document's properties */
	private static String value(JsonNode properties, String name) {
		for (JsonNode field : properties.path("items"))
			if (name.equals(field.path("name").textValue()))
				return field.path("value").asText(null);
		return null;
	}

	/** A plain-text email whose subject is its Message-ID */
	private static String eml(String messageId) {
		return ("From: ann@example.com\nTo: bob@example.com\nSubject: " + messageId + "\nMessage-ID: <" + messageId
				+ ">\nMIME-Version: 1.0\nContent-Type: text/plain\n\nHello.\n").replace("\n", "\r\n");
	}

	/** The restore's copies of old files left in the test's temporary folder */
	private static List<String> restoreFiles() {
		String[] names = TEMP.list();
		return Arrays.stream(names == null ? new String[0] : names).filter(n -> n.startsWith("healdan-restore-"))
				.toList();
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
}
