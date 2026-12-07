// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

import org.junit.Before;
import org.junit.Test;
import org.springframework.mock.web.MockHttpSession;

import com.fasterxml.jackson.databind.JsonNode;
import com.logicaldoc.core.document.Document;
import com.logicaldoc.core.document.FolderAccessControlEntry;
import com.logicaldoc.core.folder.Folder;
import com.logicaldoc.core.folder.FolderDAO;
import com.logicaldoc.core.folder.FolderEvent;
import com.logicaldoc.core.folder.FolderHistory;
import com.logicaldoc.core.security.Permission;
import com.logicaldoc.core.security.Tenant;
import com.logicaldoc.core.security.user.Group;
import com.logicaldoc.core.security.user.GroupDAO;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.core.security.user.UserDAO;
import com.logicaldoc.healdan.admin.access.AccessLevel;
import com.logicaldoc.healdan.matter.Matter;
import com.logicaldoc.healdan.matter.MatterLocator;
import com.logicaldoc.healdan.matter.MatterService;
import com.logicaldoc.healdan.security.AccessChecks;
import com.logicaldoc.healdan.security.AclMath;
import com.logicaldoc.healdan.setting.HealdanSettings;
import com.logicaldoc.healdan.util.CacheEvictor;
import com.logicaldoc.util.spring.Context;

/**
 * Who can use a folder or a document, in the User app (User app gaps spec, section 9.4), every answer checked against
 * {@code openapi.yaml}: anyone who reads it sees the list, and anyone with Security on it changes it, by named levels,
 * under the Admin app's rules and the one more that keeps a holder from locking themselves out.
 * <p>
 * The layout: a Store that Owners, Partners and Readers can read, with matter 1001.1, owned by the admin, whose own
 * folder gives the admin and Owners Full Access, Partners Read/Write and Readers Read Only, and whose Drafts follows it,
 * with a document in it. {@code owner}, a non-admin, is in Owners, and {@code reader} in Readers. Outsiders can't read
 * the Store, and {@code outsider}, in Outsiders, can read nothing of the matter.
 */
public class AccessResourceTest extends ApiTestCase {

	private static final String LOCKOUT = "This would take away your own right to change these permissions.";

	private static final Set<Permission> RO = AccessLevel.READ_ONLY.permissions();

	private static final Set<Permission> RW = AccessLevel.READ_WRITE.permissions();

	private static final Set<Permission> FULL = AccessLevel.FULL_ACCESS.permissions();

	/** A row no level names: Read Only's, with Write and Subscription */
	private static final Set<Permission> SEVEN = EnumSet.of(Permission.READ, Permission.PREVIEW, Permission.DOWNLOAD,
			Permission.PRINT, Permission.EMAIL, Permission.WRITE, Permission.SUBSCRIPTION);

	private User admin;

	private User owner;

	private User reader;

	private Group owners;

	private Group partners;

	private Group readers;

	private Group outsiders;

	private long adminsGroup;

	private Folder store;

	private Folder workspace;

	private Folder drafts;

	private Document letter;

	private MockHttpSession ownerWeb;

	private MockHttpSession readerWeb;

	private MockHttpSession outsiderWeb;

	@Before
	public void prepare() throws Exception {
		admin = fx.admin();
		owners = fx.group("Owners");
		partners = fx.group("Partners");
		readers = fx.group("Readers");
		outsiders = fx.group("Outsiders");
		owner = fx.user("owner", owners.getName());
		reader = fx.user("reader", readers.getName());
		User outsider = fx.user("outsider", outsiders.getName());
		adminsGroup = GroupDAO.get().findByName(admin.getUserGroupName(), Tenant.DEFAULT_ID).getId();

		store = fx.store("Client Work");
		fx.grant(store, owners, Permission.READ);
		fx.grant(store, partners, Permission.READ);
		fx.grant(store, readers, Permission.READ);
		Matter matter = fx.matter(fx.client(1001, "Ashcombe"), 1, "Charter Dispute", store, "Drafts");
		workspace = FolderDAO.get().findById(matter.getFolderId());
		setAcl(workspace, Map.of(adminsGroup, FULL, owners.getId(), FULL, partners.getId(), RW, readers.getId(), RO));
		drafts = FolderDAO.get().findByName(workspace, "Drafts", Tenant.DEFAULT_ID, true).get(0);
		letter = fx.upload(drafts, "letter.txt", "Dear Sir", admin);

		ownerWeb = signInWeb(owner);
		readerWeb = signInWeb(reader);
		outsiderWeb = signInWeb(outsider);
	}

	@Test
	public void aReaderSeesTheListAndCantChange() throws Exception {
		ApiResponse response = get(folder(drafts)).webSession(readerWeb).send();

		assertEquals(response.toString(), 200, response.status());
		JsonNode body = response.json();
		assertEquals(drafts.getId(), body.path("folderId").asLong());
		assertEquals(workspace.getId(), body.path("follows").path("id").asLong());
		assertEquals(workspace.getName(), body.path("follows").path("name").textValue());
		assertFalse(body.path("canChange").booleanValue());
		assertEquals(List.of("Owners full-access group", "Partners read-write group", "Readers read-only group",
				adminName() + " full-access owner"), rows(body.path("rows")));

		// The document's too
		response = get(document(letter)).webSession(readerWeb).send();
		assertEquals(response.toString(), 200, response.status());
		assertFalse(response.json().path("canChange").booleanValue());

		// A change is 403, before its fields are judged
		assertProblem(put(folder(drafts)).webSession(readerWeb).json("{}").send(), 403, "forbidden",
				"You need the security permission on this folder to change who can use it.");
		assertProblem(put(folder(drafts)).webSession(readerWeb).json(rowsBody(row("groupId", readers, "read-only")))
				.send(), 403, "forbidden", null);
		assertProblem(put(document(letter)).webSession(readerWeb).json("{\"exceptions\": []}").send(), 403,
				"forbidden", "You need the security permission on this document to change who can use it.");
		assertEquals(Long.valueOf(workspace.getId()), FolderDAO.get().findById(drafts.getId()).getSecurityRef());

		// Who can't read the folder or the document doesn't learn who can: it's 404, as an unknown one is
		assertProblem(get(folder(drafts)).webSession(outsiderWeb).send(), 404, "not-found", null);
		assertProblem(get(document(letter)).webSession(outsiderWeb).send(), 404, "not-found", null);
		assertProblem(put(folder(drafts)).webSession(outsiderWeb).json("{}").send(), 404, "not-found", null);
		assertProblem(put(document(letter)).webSession(outsiderWeb).json("{\"exceptions\": []}").send(), 404,
				"not-found", null);

		// The owners can
		assertTrue(get(folder(drafts)).webSession(ownerWeb).send().json().path("canChange").booleanValue());
		assertTrue(get(document(letter)).webSession(ownerWeb).send().json().path("canChange").booleanValue());
	}

	@Test
	public void outsideAMatterIs404() throws Exception {
		Folder template = fx.storeTemplate(store);
		Folder search = fx.searchFolder(drafts, "Recent");
		MockHttpSession adminWeb = signInWeb(fx.user("boss", "admin"));
		Document shortcut = fx.legacyShortcut(letter, drafts);
		// Healdan files nothing in a template: one there is data from before, or LogicalDOC's own routes
		Document templates = fx.upload(drafts, "standard.txt", "Standard terms", admin);
		jdbc().update("update ld_document set ld_folderid = ? where ld_id = ?", template.getId(), templates.getId());
		Context.get(CacheEvictor.class).evictDocuments(List.of(templates.getId()));
		Folder trashed = fx.folder(drafts, "Trashed");
		FolderDAO.get().delete(trashed.getId(), fx.folderHistory(admin));
		Folder alias = fx.legacyAlias(workspace, "Shortcut to Drafts", drafts);
		List<Long> outside = List.of(store.getId(), template.getId(), search.getId(), trashed.getId(), alias.getId(),
				HealdanSettings.get().templatesStoreId(), FolderDAO.get().findRoot(Tenant.DEFAULT_ID).getId(),
				FolderDAO.get().findDefaultWorkspace(Tenant.DEFAULT_ID).getId(), 999999L);

		for (MockHttpSession web : List.of(ownerWeb, adminWeb)) {
			for (long id : outside) {
				assertProblem(get("/api/v1/folders/" + id + "/access").webSession(web).send(), 404, "not-found",
						null);
				assertProblem(put("/api/v1/folders/" + id + "/access").webSession(web)
						.json(Map.of("followParent", true)).send(), 404, "not-found", null);
			}
			// A shortcut has no address of its own, nor has a template's document, nor a doc # that names nothing
			for (String path : List.of(document(shortcut), document(templates), "/api/v1/documents/999999/access")) {
				assertProblem(get(path).webSession(web).send(), 404, "not-found", null);
				assertProblem(put(path).webSession(web).json("{\"exceptions\": []}").send(), 404, "not-found", null);
			}
		}
	}

	@Test
	public void aNamedLevelSetsExactlyItsPermissions() throws Exception {
		ApiResponse response = put(folder(drafts)).webSession(ownerWeb)
				.json(rowsBody(row("groupId", owners, "full-access"), row("groupId", partners, "read-only"),
						row("groupId", readers, "read-write")))
				.send();
		// Readers can't be given more than the matter's folder gives them
		assertProblem(response, 409, "refused", null);

		response = put(folder(drafts)).webSession(ownerWeb)
				.json(rowsBody(row("groupId", owners, "full-access"), row("groupId", partners, "read-only"),
						row("groupId", readers, "read-only")))
				.send();
		assertEquals(response.toString(), 200, response.status());
		JsonNode body = response.json();
		assertTrue(body.path("follows").isNull());
		assertTrue(body.path("canChange").booleanValue());
		assertEquals(List.of("Owners full-access group", "Partners read-only group", "Readers read-only group"),
				rows(body.path("rows")));
		assertEquals(Map.of(owners.getId(), FULL, partners.getId(), RO, readers.getId(), RO),
				AclMath.rows(drafts.getId()));

		// A person by their id, on the matter's own folder, the owner's row as it is
		response = put(folder(workspace)).webSession(ownerWeb)
				.json(rowsBody(row("groupId", adminsGroup, "full-access"), row("groupId", owners, "full-access"),
						row("groupId", partners, "read-write"), row("userId", reader, "read-only")))
				.send();
		assertEquals(response.toString(), 200, response.status());
		assertEquals(Set.of("Owners full-access group", "Partners read-write group", "reader reader read-only person",
				adminName() + " full-access owner"), Set.copyOf(rows(response.json().path("rows"))));
		assertEquals(Map.of(adminsGroup, FULL, owners.getId(), FULL, partners.getId(), RW, personalGroup(reader), RO),
				AclMath.rows(workspace.getId()));

		// On a document a level holds a document's permissions: Read/Write without Add, Full Access the 21
		response = put(document(letter)).webSession(ownerWeb)
				.json(Map.of("exceptions", List.of(row("groupId", owners, "full-access"),
						row("groupId", partners, "read-write"))))
				.send();
		assertEquals(response.toString(), 200, response.status());
		assertEquals(List.of("Owners full-access group", "Partners read-write group"),
				rows(response.json().path("exceptions")));
		assertEquals(Map.of(owners.getId(), AccessLevel.FULL_ACCESS.documentPermissions(), partners.getId(),
				AccessLevel.READ_WRITE.documentPermissions()), documentRows(letter));
		assertFalse(names(response.json().path("exceptions").get(1).path("permissions")).contains("add"));
	}

	@Test
	public void customKeepsTheRowAsItIs() throws Exception {
		setAcl(workspace,
				Map.of(adminsGroup, FULL, owners.getId(), FULL, partners.getId(), SEVEN, readers.getId(), RO));
		assertEquals("custom", rowNamed(get(folder(drafts)).webSession(ownerWeb).send().json().path("rows"), "Partners")
				.path("level").textValue());

		// Set Own Permissions sends the rows back, the custom one as it is
		ApiResponse response = put(folder(drafts)).webSession(ownerWeb)
				.json(rowsBody(row("groupId", owners, "full-access"), row("groupId", partners, "custom"),
						row("groupId", readers, "read-only")))
				.send();

		assertEquals(response.toString(), 200, response.status());
		assertEquals(Map.of(owners.getId(), FULL, partners.getId(), SEVEN, readers.getId(), RO),
				AclMath.rows(drafts.getId()));
		JsonNode partnersRow = rowNamed(response.json().path("rows"), "Partners");
		assertEquals("custom", partnersRow.path("level").textValue());
		assertEquals(7, partnersRow.path("permissions").size());

		// A document's
		fx.documentRow(letter.getId(), partners.getId(), SEVEN.toArray(new Permission[0]));
		response = put(document(letter)).webSession(ownerWeb)
				.json(Map.of("exceptions",
						List.of(row("groupId", partners, "custom"), row("groupId", readers, "read-write"))))
				.send();
		assertEquals(response.toString(), 200, response.status());
		assertEquals(Map.of(partners.getId(), SEVEN, readers.getId(), AccessLevel.READ_WRITE.documentPermissions()),
				documentRows(letter));
	}

	/**
	 * Set Own Permissions on a folder that follows its parent: the followed rows are sent back, a Custom one as
	 * {@code custom}, and the folder gets its own rows, the Custom one exactly as the parent has it
	 */
	@Test
	public void setOwnPermissionsKeepsAFollowedCustomRowExactly() throws Exception {
		setAcl(workspace,
				Map.of(adminsGroup, FULL, owners.getId(), FULL, partners.getId(), SEVEN, readers.getId(), RO));
		assertEquals(Long.valueOf(workspace.getId()), FolderDAO.get().findById(drafts.getId()).getSecurityRef());
		JsonNode followed = get(folder(drafts)).webSession(ownerWeb).send().json();
		assertEquals(workspace.getId(), followed.path("follows").path("id").asLong());
		assertEquals("custom", rowNamed(followed.path("rows"), "Partners").path("level").textValue());

		// custom for a group the followed rows don't have
		assertFields(put(folder(drafts)).webSession(ownerWeb)
				.json(rowsBody(row("groupId", owners, "full-access"), row("groupId", partners, "custom"),
						row("groupId", outsiders, "custom")))
				.send(), "rows[2].level:invalid");
		assertEquals(Long.valueOf(workspace.getId()), FolderDAO.get().findById(drafts.getId()).getSecurityRef());

		ApiResponse response = put(folder(drafts)).webSession(ownerWeb)
				.json(rowsBody(row("groupId", owners, "full-access"), row("groupId", partners, "custom"),
						row("groupId", readers, "read-only")))
				.send();

		assertEquals(response.toString(), 200, response.status());
		assertTrue(response.json().path("follows").isNull());
		assertNull(jdbc().queryForObject("select ld_securityref from ld_folder where ld_id = ?", Long.class,
				drafts.getId()));
		Map<Long, Set<Permission>> own = AclMath.rows(drafts.getId());
		assertEquals(Set.of(owners.getId(), partners.getId(), readers.getId()), own.keySet());
		assertEquals(AclMath.rows(workspace.getId()).get(partners.getId()), own.get(partners.getId()));
		assertEquals(SEVEN, own.get(partners.getId()));
	}

	/**
	 * A document that's immutable, or checked out to someone else, still has its exceptions changed: LogicalDOC's
	 * store of its permissions doesn't look at either, and neither flag changes
	 */
	@Test
	public void anImmutableOrCheckedOutDocumentsExceptionsChange() throws Exception {
		jdbc().update("update ld_document set ld_immutable = 1 where ld_id = ?", letter.getId());
		Context.get(CacheEvictor.class).evictDocuments(List.of(letter.getId()));

		ApiResponse response = put(document(letter)).webSession(ownerWeb)
				.json(Map.of("exceptions", List.of(row("groupId", owners, "full-access")))).send();

		assertEquals(response.toString(), 200, response.status());
		assertEquals(Map.of(owners.getId(), AccessLevel.FULL_ACCESS.documentPermissions()), documentRows(letter));
		assertEquals(Integer.valueOf(1), jdbc().queryForObject("select ld_immutable from ld_document where ld_id = ?",
				Integer.class, letter.getId()));

		// Checked out to the admin
		jdbc().update("update ld_document set ld_immutable = 0, ld_status = 1, ld_lockuserid = ?, ld_lockuser = ? "
				+ "where ld_id = ?", admin.getId(), admin.getUsername(), letter.getId());
		Context.get(CacheEvictor.class).evictDocuments(List.of(letter.getId()));

		response = put(document(letter)).webSession(ownerWeb)
				.json(Map.of("exceptions", List.of(row("groupId", owners, "full-access"),
						row("groupId", readers, "read-write"))))
				.send();

		assertEquals(response.toString(), 200, response.status());
		assertEquals(Map.of(owners.getId(), AccessLevel.FULL_ACCESS.documentPermissions(), readers.getId(),
				AccessLevel.READ_WRITE.documentPermissions()), documentRows(letter));
		assertEquals(Integer.valueOf(1), jdbc().queryForObject("select ld_status from ld_document where ld_id = ?",
				Integer.class, letter.getId()));
		assertEquals(Long.valueOf(admin.getId()), jdbc().queryForObject(
				"select ld_lockuserid from ld_document where ld_id = ?", Long.class, letter.getId()));
	}

	@Test
	public void customForANewRowIs422() throws Exception {
		assertFields(put(folder(drafts)).webSession(ownerWeb)
				.json(rowsBody(row("groupId", owners, "full-access"), row("groupId", outsiders, "custom"))).send(),
				"rows[1].level:invalid");
		assertFields(put(document(letter)).webSession(ownerWeb)
				.json(Map.of("exceptions", List.of(row("groupId", partners, "custom")))).send(),
				"exceptions[0].level:invalid");

		assertEquals(Long.valueOf(workspace.getId()), FolderDAO.get().findById(drafts.getId()).getSecurityRef());
		assertEquals(Map.of(), documentRows(letter));
	}

	@Test
	public void aRowNamingBothOrNeitherOrTwiceIs422() throws Exception {
		long p = partners.getId();
		long readersOwn = personalGroup(reader);

		assertFields(put(folder(drafts)).webSession(ownerWeb).json("{}").send(), "rows:required");
		assertFields(put(folder(drafts)).webSession(ownerWeb).json("{\"followParent\": false}").send(),
				"rows:required");
		assertFields(put(folder(drafts)).webSession(ownerWeb).json("{\"followParent\": true, \"rows\": []}").send(),
				"rows:invalid");
		assertFields(put(folder(drafts)).webSession(ownerWeb).json("{\"rows\": [{\"level\": \"read-only\"}]}").send(),
				"rows[0]:required");
		assertFields(put(folder(drafts)).webSession(ownerWeb)
				.json("{\"rows\": [{\"groupId\": %d, \"userId\": %d, \"level\": \"read-only\"}]}".formatted(p,
						reader.getId()))
				.send(), "rows[0]:invalid");
		assertFields(put(folder(drafts)).webSession(ownerWeb)
				.json("{\"rows\": [{\"groupId\": %d, \"level\": \"read-only\"}, {\"groupId\": %d, \"level\": \"read-write\"}]}"
						.formatted(p, p))
				.send(), "rows[1]:duplicate");
		// A person named by their id and by their own group is named twice
		assertFields(put(folder(drafts)).webSession(ownerWeb)
				.json("{\"rows\": [{\"userId\": %d, \"level\": \"read-only\"}, {\"groupId\": %d, \"level\": \"read-only\"}]}"
						.formatted(reader.getId(), readersOwn))
				.send(), "rows[1]:duplicate");
		assertFields(put(folder(drafts)).webSession(ownerWeb).json("{\"rows\": [{\"groupId\": %d}]}".formatted(p))
				.send(), "rows[0].level:required");
		// Every field that's wrong, in order
		assertFields(put(folder(drafts)).webSession(ownerWeb)
				.json("{\"rows\": [{\"level\": \"read-only\"}, {\"groupId\": %d}]}".formatted(p)).send(),
				"rows[0]:required", "rows[1].level:required");

		// A document's, named as its body names them
		assertFields(put(document(letter)).webSession(ownerWeb).json("{}").send(), "exceptions:required");
		assertFields(put(document(letter)).webSession(ownerWeb)
				.json("{\"exceptions\": [{\"level\": \"read-only\"}, {\"groupId\": %d, \"userId\": %d, \"level\": \"read-only\"}]}"
						.formatted(p, reader.getId()))
				.send(), "exceptions[0]:required", "exceptions[1]:invalid");
		assertFields(put(document(letter)).webSession(ownerWeb)
				.json("{\"exceptions\": [{\"groupId\": %d, \"level\": \"read-only\"}, {\"groupId\": %d, \"level\": \"read-only\"}]}"
						.formatted(p, p))
				.send(), "exceptions[1]:duplicate");

		// What isn't the JSON expected is 400, never a 500
		for (String bad : List.of("[]", "{\"rows\": {}}", "{\"rows\": [null]}", "{\"rows\": [7]}",
				"{\"followParent\": true, \"id\": 5}", "{\"exceptions\": []}",
				"{\"rows\": [{\"groupId\": %d, \"level\": \"can-see\"}]}".formatted(p),
				"{\"rows\": [{\"groupId\": %d, \"level\": \"Read-Only\"}]}".formatted(p),
				"{\"rows\": [{\"groupId\": %d, \"level\": \"read-only\", \"permissions\": [\"read\"]}]}".formatted(p),
				"{\"rows\": [{\"groupId\": \"many\", \"level\": \"read-only\"}]}",
				"{\"rows\": [{\"groupId\": %d, \"level\": \"re\\u0000ad\"}]}".formatted(p)))
			assertProblem(put(folder(drafts)).webSession(ownerWeb).json(bad).send(), 400, "bad-request", null);
		for (String bad : List.of("[]", "{\"exceptions\": [null]}", "{\"rows\": []}",
				"{\"exceptions\": [{\"groupId\": %d, \"level\": \"can-see\"}]}".formatted(p)))
			assertProblem(put(document(letter)).webSession(ownerWeb).json(bad).send(), 400, "bad-request", null);

		assertEquals(Long.valueOf(workspace.getId()), FolderDAO.get().findById(drafts.getId()).getSecurityRef());
		assertEquals(Map.of(), documentRows(letter));
	}

	@Test
	public void aRuleRefusalIs409WithItsWords() throws Exception {
		// P1: a folder inside a matter grants nobody what its parent doesn't
		ApiResponse response = put(folder(drafts)).webSession(ownerWeb)
				.json(rowsBody(row("groupId", owners, "full-access"), row("groupId", outsiders, "read-only"))).send();
		assertProblem(response, 409, "refused", null);
		assertTrue(response.toString(),
				response.json().path("detail").textValue().startsWith("A folder can't grant more than its parent (group Outsiders"));

		// Taking away their own Security, on a folder and on a document
		assertProblem(put(folder(drafts)).webSession(ownerWeb)
				.json(rowsBody(row("groupId", partners, "read-write"), row("groupId", readers, "read-only"))).send(),
				409, "refused", LOCKOUT);
		assertProblem(put(document(letter)).webSession(ownerWeb)
				.json(Map.of("exceptions", List.of(row("groupId", owners, "read-only")))).send(), 409, "refused",
				LOCKOUT);
		// A matter's own folder can't follow its Store
		assertProblem(put(folder(workspace)).webSession(ownerWeb).json(Map.of("followParent", true)).send(), 409,
				"refused", "A matter's folder can't follow its Store: its owner would lose Full Access.");

		assertEquals(Long.valueOf(workspace.getId()), FolderDAO.get().findById(drafts.getId()).getSecurityRef());
		assertEquals(Map.of(), documentRows(letter));
		assertTrue(AccessChecks.allowed(owner, Permission.SECURITY, FolderDAO.get().findById(drafts.getId())));
	}

	@Test
	public void aDeletedGroupOrDisabledPersonIsRefusedByName() throws Exception {
		Group litigation = fx.group("Litigation");
		fx.user("lena", litigation.getName());
		fx.grant(store, litigation, Permission.READ);
		User dora = fx.user("dora", partners.getName());
		long dorasGroup = personalGroup(dora);
		User pat = fx.user("pat", partners.getName());
		setAcl(workspace, Map.of(adminsGroup, FULL, owners.getId(), FULL, partners.getId(), RW, readers.getId(), RO,
				litigation.getId(), RO, dorasGroup, RW));
		Group tax = fx.group("Tax");
		fx.user("tom", tax.getName());
		// Between the dialog's opening and its save, Litigation and Tax are deleted and dora disabled
		GroupDAO.get().delete(litigation.getId(), 1);
		GroupDAO.get().delete(tax.getId(), 1);
		UserDAO.get().delete(pat.getId(), null);
		jdbc().update("update ld_user set ld_enabled = 0 where ld_id = ?", dora.getId());
		UserDAO.get().evict(User.class, dora.getId());

		// Tax, which the folder doesn't grant anything, can't be added
		assertProblem(put(folder(workspace)).webSession(ownerWeb)
				.json(rowsBody(row("groupId", adminsGroup, "full-access"), row("groupId", owners, "full-access"),
						row("groupId", tax, "read-only")))
				.send(), 409, "refused", "Group Tax no longer exists.");
		assertProblem(put(folder(drafts)).webSession(ownerWeb)
				.json(rowsBody(row("groupId", owners, "full-access"), row("userId", pat, "read-only"))).send(), 409,
				"refused", "pat pat no longer exists.");
		assertProblem(put(folder(drafts)).webSession(ownerWeb)
				.json(rowsBody(row("groupId", owners, "full-access"), row("userId", dora, "full-access"))).send(), 409,
				"refused", "dora dora's account is disabled: they can't be given more access.");
		assertProblem(put(folder(drafts)).webSession(ownerWeb)
				.json(rowsBody(row("groupId", owners, "full-access"), row("groupId", dorasGroup, "full-access"))).send(),
				409, "refused", "dora dora's account is disabled: they can't be given more access.");
		// On a document she's judged by what she can do with it now: Read/Write, from the folder
		assertProblem(put(document(letter)).webSession(ownerWeb)
				.json(Map.of("exceptions", List.of(row("userId", dora, "full-access")))).send(), 409, "refused",
				"dora dora's account is disabled: they can't be given more access.");
		assertProblem(put(document(letter)).webSession(ownerWeb)
				.json(Map.of("exceptions", List.of(row("groupId", litigation, "read-only")))).send(), 409, "refused",
				"Group Litigation no longer exists.");
		assertEquals(Map.of(adminsGroup, FULL, owners.getId(), FULL, partners.getId(), RW, readers.getId(), RO,
				litigation.getId(), RO, dorasGroup, RW), AclMath.rows(workspace.getId()));
		assertEquals(Long.valueOf(workspace.getId()), FolderDAO.get().findById(drafts.getId()).getSecurityRef());
		assertEquals(Map.of(), documentRows(letter));

		// An exception that narrows her below what the folder gives her may be added
		ApiResponse narrowed = put(document(letter)).webSession(ownerWeb)
				.json(Map.of("exceptions", List.of(row("userId", dora, "read-only")))).send();
		assertEquals(narrowed.toString(), 200, narrowed.status());
		assertEquals(Map.of(dorasGroup, RO), documentRows(letter));

		// Their rows kept as they are may stay: dora's Read/Write, and Litigation's
		ApiResponse response = put(folder(drafts)).webSession(ownerWeb)
				.json(rowsBody(row("groupId", owners, "full-access"), row("groupId", litigation, "read-only"),
						row("userId", dora, "read-write")))
				.send();
		assertEquals(response.toString(), 200, response.status());
		assertEquals(Map.of(owners.getId(), FULL, litigation.getId(), RO, dorasGroup, RW),
				AclMath.rows(drafts.getId()));
		// Or be lowered
		response = put(folder(drafts)).webSession(ownerWeb)
				.json(rowsBody(row("groupId", owners, "full-access"), row("groupId", litigation, "read-only"),
						row("userId", dora, "read-only")))
				.send();
		assertEquals(response.toString(), 200, response.status());
		assertEquals(Map.of(owners.getId(), FULL, litigation.getId(), RO, dorasGroup, RO),
				AclMath.rows(drafts.getId()));
	}

	/**
	 * A read-only owner's row on the matter's own folder is stored with what a read-only person can hold, read back as
	 * custom: the User app sends it at Full Access, as the Admin app does, and it passes, the owner disabled too
	 */
	@Test
	public void aReadOnlyOwnersRowOnTheMattersFolderGoesAtFullAccess() throws Exception {
		User viewer = fx.user("viewer");
		viewer.setType(User.Type.READONLY);
		UserDAO.get().store(viewer);
		long viewersGroup = personalGroup(viewer);
		// LogicalDOC keeps a read-only person in their own group and guest alone, so their own group reads the Store
		fx.grant(store, GroupDAO.get().findById(viewersGroup), Permission.READ);
		Matter matter = MatterLocator.get().locate(FolderDAO.get().findById(workspace.getId())).matter();
		MatterService.get().update(matter.getId(), matter.getName(), null, viewer.getId(), admin);
		Set<Permission> ownersRow = AclMath.rows(workspace.getId()).get(viewersGroup);
		jdbc().update("update ld_user set ld_enabled = 0 where ld_id = ?", viewer.getId());
		UserDAO.get().evict(User.class, viewer.getId());

		// The rows as the dialog sends them: the owner's at Full Access, Partners lowered, the rest as they are
		List<Map<String, Object>> rows = new ArrayList<>();
		for (JsonNode one : get(folder(workspace)).webSession(ownerWeb).send().json().path("rows")) {
			long group = one.path("groupId").asLong();
			boolean ownersOne = one.path("owner").booleanValue();
			if (ownersOne)
				assertEquals("custom", one.path("level").textValue());
			rows.add(row("groupId", group, ownersOne ? "full-access"
					: group == partners.getId() ? "read-only" : one.path("level").textValue()));
		}
		ApiResponse response = put(folder(workspace)).webSession(ownerWeb).json(Map.of("rows", rows)).send();

		assertEquals(response.toString(), 200, response.status());
		assertEquals(RO, AclMath.rows(workspace.getId()).get(partners.getId()));
		assertEquals(ownersRow, AclMath.rows(workspace.getId()).get(viewersGroup));
	}

	/** A change from the User app is recorded with the request's address, as the Admin app's are */
	@Test
	public void aChangeIsRecordedWithTheRequestsAddress() throws Exception {
		ApiResponse response = put(document(letter)).webSession(ownerWeb).remote("192.0.2.9")
				.json(Map.of("exceptions", List.of(row("groupId", readers, "read-write")))).send();
		assertEquals(response.toString(), 200, response.status());
		response = put(folder(drafts)).webSession(ownerWeb).remote("192.0.2.10")
				.json(rowsBody(row("groupId", owners, "full-access"), row("groupId", readers, "read-only"))).send();
		assertEquals(response.toString(), 200, response.status());

		assertEquals(List.of("192.0.2.9 document.access-changed", "192.0.2.10 folder.access-changed"),
				jdbc().query("select hd_address, hd_action from hd_admin_event where hd_action like '%.access-changed'"
						+ " order by hd_id", (rs, n) -> rs.getString(1) + " " + rs.getString(2)));
	}

	@Test
	public void guestOrAReadOnlyPersonGetsReadOnlyAtMost() throws Exception {
		Group guest = GroupDAO.get().findByName("guest", Tenant.DEFAULT_ID);
		User viewer = fx.user("viewer");
		viewer.setType(User.Type.READONLY);
		UserDAO.get().store(viewer);

		assertProblem(put(folder(drafts)).webSession(ownerWeb)
				.json(rowsBody(row("groupId", owners, "full-access"), row("groupId", guest, "read-write"))).send(), 409,
				"refused", "Group guest can't be given more than Read Only.");
		assertProblem(put(document(letter)).webSession(ownerWeb)
				.json(Map.of("exceptions", List.of(row("userId", viewer, "read-write")))).send(), 409, "refused",
				"User viewer can't be given more than Read Only.");

		assertEquals(Long.valueOf(workspace.getId()), FolderDAO.get().findById(drafts.getId()).getSecurityRef());
		assertEquals(Map.of(), documentRows(letter));
	}

	@Test
	public void atMost200Rows() throws Exception {
		List<Map<String, Object>> many = new ArrayList<>();
		for (long id = 1; id <= 201; id++)
			many.add(row("groupId", 100000 + id, "read-only"));

		assertFields(put(folder(drafts)).webSession(ownerWeb).json(Map.of("rows", many)).send(), "rows:invalid");
		assertFields(put(document(letter)).webSession(ownerWeb).json(Map.of("exceptions", many)).send(),
				"exceptions:invalid");
		// 200 are judged row by row: here, a group that names nothing is refused
		assertProblem(put(document(letter)).webSession(ownerWeb).json(Map.of("exceptions", many.subList(0, 200)))
				.send(), 409, "refused", "That group no longer exists.");
	}

	@Test
	public void followParentAndSetOwn() throws Exception {
		ApiResponse response = put(folder(drafts)).webSession(ownerWeb)
				.json(rowsBody(row("groupId", owners, "full-access"), row("groupId", readers, "read-only"))).send();
		assertEquals(response.toString(), 200, response.status());
		assertTrue(response.json().path("follows").isNull());
		assertEquals(List.of("Owners full-access group", "Readers read-only group"), rows(response.json().path("rows")));

		response = put(folder(drafts)).webSession(ownerWeb).json(Map.of("followParent", true)).send();

		assertEquals(response.toString(), 200, response.status());
		JsonNode body = response.json();
		assertEquals(workspace.getId(), body.path("follows").path("id").asLong());
		assertEquals(workspace.getName(), body.path("follows").path("name").textValue());
		assertEquals(4, body.path("rows").size());
		assertEquals(Long.valueOf(workspace.getId()), FolderDAO.get().findById(drafts.getId()).getSecurityRef());
		assertEquals(Map.of(), AclMath.rows(drafts.getId()));

		// With rows, false is the same as leaving it out
		response = put(folder(drafts)).webSession(ownerWeb)
				.json(Map.of("followParent", false, "rows", List.of(row("groupId", owners, "full-access")))).send();
		assertEquals(response.toString(), 200, response.status());
		assertTrue(response.json().path("follows").isNull());
	}

	@Test
	public void aDocumentsExceptionsRoundTrip() throws Exception {
		ApiResponse response = get(document(letter)).webSession(ownerWeb).send();

		assertEquals(response.toString(), 200, response.status());
		JsonNode body = response.json();
		assertEquals(drafts.getId(), body.path("folder").path("id").asLong());
		assertEquals("Drafts", body.path("folder").path("name").textValue());
		assertEquals(List.of("Owners full-access group", "Partners read-write group", "Readers read-only group",
				adminName() + " full-access owner"), rows(body.path("rows")));
		assertEquals(0, body.path("exceptions").size());
		assertTrue(body.path("canChange").booleanValue());

		response = put(document(letter)).webSession(ownerWeb)
				.json(Map.of("exceptions", List.of(row("groupId", owners, "full-access"),
						row("userId", reader, "read-write"))))
				.send();

		assertEquals(response.toString(), 200, response.status());
		List<String> exceptions = List.of("Owners full-access group", "reader reader read-write person");
		assertEquals(exceptions, rows(response.json().path("exceptions")));
		JsonNode readersRow = response.json().path("exceptions").get(1);
		assertEquals(reader.getId(), readersRow.path("userId").asLong());
		assertEquals(personalGroup(reader), readersRow.path("groupId").asLong());
		assertEquals(exceptions, rows(get(document(letter)).webSession(readerWeb).send().json().path("exceptions")));
		assertEquals(1, (int) jdbc().queryForObject(
				"select count(*) from ld_history where ld_docid = ? and ld_event = 'event.permission' and ld_userid = ?",
				Integer.class, letter.getId(), owner.getId()));

		// An empty list removes them all
		response = put(document(letter)).webSession(ownerWeb).json(Map.of("exceptions", List.of())).send();
		assertEquals(response.toString(), 200, response.status());
		assertEquals(0, response.json().path("exceptions").size());
		assertEquals(Map.of(), documentRows(letter));
	}

	@Test
	public void parentRowsComeForAFolderInsideAMatter() throws Exception {
		JsonNode body = get(folder(drafts)).webSession(readerWeb).send().json();
		assertEquals(List.of("Owners full-access group", "Partners read-write group", "Readers read-only group",
				adminName() + " full-access owner"), rows(body.path("parentRows")));

		// A matter's own folder has none: its Store's list isn't the matter's
		body = get(folder(workspace)).webSession(readerWeb).send().json();
		assertTrue(body.path("follows").isNull());
		assertEquals(0, body.path("parentRows").size());
		assertEquals(4, body.path("rows").size());

		// A folder below a folder with its own rows gets those
		Folder letters = fx.folder(drafts, "Letters");
		put(folder(drafts)).webSession(ownerWeb)
				.json(rowsBody(row("groupId", owners, "full-access"), row("groupId", readers, "read-only"))).send();
		body = get(folder(letters)).webSession(ownerWeb).send().json();
		assertEquals(List.of("Owners full-access group", "Readers read-only group"), rows(body.path("parentRows")));
		assertEquals(drafts.getId(), body.path("follows").path("id").asLong());
	}

	private static String folder(Folder folder) {
		return "/api/v1/folders/" + folder.getId() + "/access";
	}

	private static String document(Document document) {
		return "/api/v1/documents/" + document.getCustomId() + "/access";
	}

	private static Map<String, Object> row(String key, Object who, String level) {
		long id = who instanceof Group group ? group.getId()
				: who instanceof User user ? user.getId() : ((Number) who).longValue();
		Map<String, Object> row = new LinkedHashMap<>();
		row.put(key, id);
		row.put("level", level);
		return row;
	}

	@SafeVarargs
	private static Map<String, Object> rowsBody(Map<String, Object>... rows) {
		return Map.of("rows", List.of(rows));
	}

	private String adminName() {
		return (admin.getFirstName() + " " + admin.getName()).strip();
	}

	private static long personalGroup(User user) throws Exception {
		return GroupDAO.get().findByName(user.getUserGroupName(), Tenant.DEFAULT_ID).getId();
	}

	/** @return each row as its name, level, and group, person or owner */
	private static List<String> rows(JsonNode rows) {
		List<String> found = new ArrayList<>();
		for (JsonNode row : rows)
			found.add("%s %s %s".formatted(row.path("name").textValue(), row.path("level").textValue(),
					row.path("owner").booleanValue() ? "owner"
							: row.path("person").booleanValue() ? "person" : "group"));
		return found;
	}

	private static JsonNode rowNamed(JsonNode rows, String name) {
		for (JsonNode row : rows)
			if (name.equals(row.path("name").textValue()))
				return row;
		throw new AssertionError("No row " + name + " in " + rows);
	}

	private static List<String> names(JsonNode array) {
		List<String> names = new ArrayList<>();
		array.forEach(item -> names.add(item.textValue()));
		return names;
	}

	/** @return the document's own rows, by group, read with JDBC */
	private Map<Long, Set<Permission>> documentRows(Document document) {
		Map<Long, Set<Permission>> rows = new TreeMap<>();
		jdbc().query("select * from ld_document_acl where ld_docid = ?", rs -> {
			Set<Permission> granted = EnumSet.noneOf(Permission.class);
			for (String column : AccessChecks.PERMISSION_COLUMNS)
				if (rs.getInt(column) == 1)
					granted.add(Permission.valueOf(column.substring(3).toUpperCase(Locale.ROOT)));
			rows.put(rs.getLong("ld_groupid"), granted);
		}, document.getId());
		return new HashMap<>(rows);
	}

	private void setAcl(Folder folder, Map<Long, Set<Permission>> rows) throws Exception {
		Folder current = FolderDAO.get().findById(folder.getId(), true);
		current.setSecurityRef(null);
		current.getAccessControlList().clear();
		rows.forEach((group, granted) -> {
			FolderAccessControlEntry entry = new FolderAccessControlEntry(group);
			entry.grantPermissions(granted);
			current.addAccessControlEntry(entry);
		});
		FolderHistory history = fx.folderHistory(admin);
		history.setEvent(FolderEvent.PERMISSION);
		FolderDAO.get().store(current, history);
	}

	private static void assertProblem(ApiResponse response, int status, String code, String detail) {
		assertEquals(response.toString(), status, response.status());
		assertEquals(response.toString(), code, response.code());
		if (detail != null)
			assertEquals(detail, response.json().path("detail").textValue());
	}

	/** Asserts a 422 whose fields are these, each as {@code field:code}, in order */
	private static void assertFields(ApiResponse response, String... fields) {
		assertProblem(response, 422, "validation", null);
		List<String> found = new ArrayList<>();
		for (JsonNode field : response.json().path("fields"))
			found.add(field.path("field").textValue() + ":" + field.path("code").textValue());
		assertEquals(response.toString(), List.of(fields), found);
	}
}
