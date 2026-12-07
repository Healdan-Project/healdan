// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.access;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.IOException;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import javax.sql.DataSource;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import com.logicaldoc.core.HealdanVetoException;
import com.logicaldoc.core.document.Document;
import com.logicaldoc.core.document.DocumentDAO;
import com.logicaldoc.core.document.DocumentEvent;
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
import com.logicaldoc.healdan.AbstractHealdanTestCase;
import com.logicaldoc.healdan.matter.Matter;
import com.logicaldoc.healdan.security.AccessChecks;
import com.logicaldoc.healdan.setting.HealdanSettings;
import com.logicaldoc.healdan.support.DbSnapshot;
import com.logicaldoc.healdan.support.HealdanFixtures;
import com.logicaldoc.healdan.util.CacheEvictor;
import com.logicaldoc.util.spring.Context;

/**
 * A document's exceptions to its folder's permissions (User app gaps spec, section 9): a row on the document is its
 * group's access to it, whatever the folder says, so it can lower a group, raise one, or let in someone the folder
 * doesn't, but never keep out anyone the folder lets in.
 * <p>
 * The layout: a Store that Owners, Property and Readers can read, with matter 1001.1, owned by the admin, whose own
 * folder gives the admin and Owners Full Access, Property Read/Write and Readers Read Only, and whose Drafts follows it,
 * with a document in Drafts. {@code owner}, a non-admin, is in Owners, {@code member} in Property, {@code reader} in
 * Readers and {@code outsider} in Outsiders, which can't read the Store or the matter.
 */
public class DocumentAccessServiceTest extends AbstractHealdanTestCase {

	private static final String LOCKOUT = "This would take away your own right to change these permissions.";

	private static final String NO_SECURITY = "You need the security permission on this document to change who can use it.";

	private static final Set<Permission> RO = AccessLevel.READ_ONLY.permissions();

	private static final Set<Permission> FOLDER_RW = AccessLevel.READ_WRITE.permissions();

	private static final Set<Permission> FOLDER_FULL = AccessLevel.FULL_ACCESS.permissions();

	private static final Set<Permission> DOC_RW = AccessLevel.READ_WRITE.documentPermissions();

	private static final Set<Permission> DOC_FULL = AccessLevel.FULL_ACCESS.documentPermissions();

	private final HealdanFixtures fx = new HealdanFixtures();

	private JdbcTemplate jdbc;

	private DocumentAccessService service;

	private User admin;

	private User owner;

	private User member;

	private User reader;

	private User outsider;

	private Group owners;

	private Group property;

	private Group readers;

	/** The admin's own group, the matter's owner's */
	private long adminsGroup;

	private Folder workspace;

	private Folder drafts;

	private Document document;

	@Before
	public void prepare() throws Exception {
		jdbc = new JdbcTemplate(Context.get(DataSource.class));
		service = DocumentAccessService.get();
		admin = fx.admin();
		owners = fx.group("Owners");
		property = fx.group("Property");
		readers = fx.group("Readers");
		Group outsiders = fx.group("Outsiders");
		owner = fx.user("owner", owners.getName());
		member = fx.user("member", property.getName());
		reader = fx.user("reader", readers.getName());
		outsider = fx.user("outsider", outsiders.getName());
		adminsGroup = GroupDAO.get().findByName(admin.getUserGroupName(), Tenant.DEFAULT_ID).getId();

		Folder store = fx.store("Client Work");
		fx.grant(store, owners, Permission.READ);
		fx.grant(store, property, Permission.READ);
		fx.grant(store, readers, Permission.READ);
		Matter matter = fx.matter(fx.client(1001, "Ashcombe"), 1, "Charter Dispute", store, "Drafts");
		workspace = FolderDAO.get().findById(matter.getFolderId());
		setAcl(workspace, Map.of(adminsGroup, FOLDER_FULL, owners.getId(), FOLDER_FULL, property.getId(), FOLDER_RW,
				readers.getId(), RO));
		drafts = FolderDAO.get().findByName(workspace, "Drafts", Tenant.DEFAULT_ID, true).get(0);
		document = fx.upload(drafts, "Lease.txt", "The lease", admin);
		HealdanFixtures.awaitVersionSaves();
	}

	@After
	@Override
	public void tearDown() throws IOException {
		try {
			HealdanFixtures.awaitVersionSaves();
		} catch (Exception e) {
			// The database goes anyway
		}
		super.tearDown();
	}

	@Test
	public void readsTheFoldersRowsAndTheDocumentsOwn() throws Exception {
		DocumentAccess none = service.read(document, owner);
		assertEquals(document.getId(), none.docId());
		assertEquals(drafts.getId(), none.folderId());
		assertEquals("Drafts", none.folderName());
		// The folder's rows are those it follows, the matter's own folder's, the owner's row marked
		assertEquals(List.of("Owners full-access group", "Property read-write group", "Readers read-only group",
				name(admin) + " full-access owner"), rows(none.folderRows()));
		assertEquals(List.of(), none.exceptions());
		assertTrue(none.canChange());

		fx.documentRow(document.getId(), readers.getId(), DOC_RW.toArray(Permission[]::new));
		fx.documentRow(document.getId(), outsider.getUserGroup().getId(), Permission.READ);

		DocumentAccess access = service.read(document, reader);
		// Each by the document's levels: Read/Write without Add
		assertEquals(List.of("Readers read-write group", name(outsider) + " custom person"),
				rows(access.exceptions()));
		assertEquals(DOC_RW, access.exceptions().get(0).permissions());
		assertEquals(Long.valueOf(outsider.getId()), access.exceptions().get(1).userId());
		assertEquals(none.folderRows(), access.folderRows());
		// Read/Write gives no Security
		assertFalse(access.canChange());
		assertTrue(service.read(document, admin).canChange());
	}

	@Test
	public void anExceptionLowersAGroup() throws Exception {
		assertTrue(DocumentDAO.get().getAllowedPermissions(document.getId(), member.getId())
				.contains(Permission.WRITE));

		DocumentAccess access = service.save(document, List.of(group(property, RO)), owner);

		assertEquals(List.of("Property read-only group"), rows(access.exceptions()));
		assertEquals(RO, DocumentDAO.get().getAllowedPermissions(document.getId(), member.getId()));
		// The folder is as it was
		assertTrue(FolderDAO.get().getAllowedPermissions(drafts.getId(), member.getId()).contains(Permission.WRITE));
		// Everyone else still gets the folder's: the owner, Full Access
		assertEquals(FOLDER_FULL, DocumentDAO.get().getAllowedPermissions(document.getId(), owner.getId()));
	}

	@Test
	public void anExceptionLetsInSomeoneOffTheFolder() throws Exception {
		assertTrue(AccessChecks.readableDocument(reload(document), outsider).isEmpty());

		service.save(document, List.of(person(outsider, RO)), owner);

		assertTrue(AccessChecks.readableDocument(reload(document), outsider).isPresent());
		assertEquals(RO, DocumentDAO.get().getAllowedPermissions(document.getId(), outsider.getId()));
		// The folder still isn't theirs to read
		assertTrue(AccessChecks.readableFolder(drafts.getId(), outsider).isEmpty());
	}

	@Test
	public void anEmptyListRemovesThemAll() throws Exception {
		service.save(document, List.of(group(property, RO), person(outsider, RO)), owner);
		assertEquals(2, aclRows());

		DocumentAccess access = service.save(document, List.of(), owner);

		assertEquals(List.of(), access.exceptions());
		assertEquals(0, aclRows());
		// Back to what the folder gives
		assertEquals(FolderDAO.get().getAllowedPermissions(drafts.getId(), member.getId()),
				DocumentDAO.get().getAllowedPermissions(document.getId(), member.getId()));
		assertTrue(AccessChecks.readableDocument(reload(document), outsider).isEmpty());
	}

	@Test
	public void levelsFitADocument() throws Exception {
		assertEquals(21, DOC_FULL.size());
		assertEquals(EnumSet.complementOf(EnumSet.of(Permission.ADD, Permission.IMPORT, Permission.EXPORT,
				Permission.STORE)), DOC_FULL);
		assertFalse(DOC_RW.contains(Permission.ADD));
		assertEquals(9, DOC_RW.size());
		assertEquals(RO, AccessLevel.READ_ONLY.documentPermissions());

		service.save(document, List.of(group(property, DOC_FULL), group(readers, DOC_RW)), admin);

		// Each of a document's row's 21 permission columns
		Map<String, Object> stored = jdbc.queryForMap(
				"select * from ld_document_acl where ld_docid = ? and ld_groupid = ?", document.getId(),
				property.getId());
		int granted = 0;
		for (String column : AccessChecks.PERMISSION_COLUMNS)
			granted += ((Number) stored.get(column)).intValue();
		assertEquals(21, granted);
		assertEquals(List.of("Property full-access group", "Readers read-write group"),
				rows(service.read(document, admin).exceptions()));

		// By the document's sets: a folder's Read/Write, with Add, is none of a document's
		assertEquals(AccessLevel.FULL_ACCESS, AccessLevel.ofDocument(DOC_FULL));
		assertEquals(AccessLevel.READ_WRITE, AccessLevel.ofDocument(DOC_RW));
		assertEquals(AccessLevel.READ_ONLY, AccessLevel.ofDocument(RO));
		assertEquals(AccessLevel.CUSTOM, AccessLevel.ofDocument(FOLDER_RW));
		assertEquals(AccessLevel.CUSTOM, AccessLevel.ofDocument(FOLDER_FULL));
		assertEquals(AccessLevel.CUSTOM, AccessLevel.ofDocument(Set.of(Permission.READ)));

		// A permission a document's row can't hold isn't taken
		DbSnapshot db = fx.snapshot();
		assertThrows(IllegalArgumentException.class,
				() -> service.save(document, List.of(group(property, FOLDER_RW)), admin));
		db.assertUnchanged();
	}

	@Test
	public void aRowThatGrantsNothingIsRefused() throws Exception {
		DbSnapshot db = fx.snapshot();

		assertRefused("Nothing is ticked for Property. A row that grants nothing keeps no one out: they'd still have "
				+ "the folder's access. Tick what they may do, or remove the row. To keep someone out of a document, "
				+ "move it to a folder they can't read.",
				() -> service.save(document, List.of(group(readers, RO), group(property, Set.of())), owner));

		db.assertUnchanged();
	}

	@Test
	public void needsSecurity() throws Exception {
		DbSnapshot db = fx.snapshot();

		// Read/Write gives no Security, nor does Read Only
		assertDenied(NO_SECURITY, () -> service.save(document, List.of(group(property, DOC_FULL)), member));
		assertDenied(NO_SECURITY, () -> service.save(document, List.of(), reader));
		assertDenied(NO_SECURITY, () -> service.save(document, List.of(person(outsider, RO)), outsider));

		db.assertUnchanged();

		// An exception with Security gives it, on that document
		service.save(document, List.of(group(property, DOC_FULL)), owner);
		service.save(document, List.of(group(property, DOC_FULL), group(readers, RO)), member);
		assertEquals(RO, readersAllowed());
	}

	/**
	 * A legacy shortcut and a document in a template are refused whoever asks, administrators too, as the folder
	 * service refuses a holder a template's folder; a document directly in a Store's own folder isn't
	 */
	@Test
	public void aShortcutOrATemplatesDocumentIsRefused() throws Exception {
		Document shortcut = fx.legacyShortcut(document, drafts);
		Folder templates = FolderDAO.get().findById(HealdanSettings.get().templatesStoreId());
		Folder standard = fx.folder(templates, "Standard");
		setAcl(standard, Map.of(owners.getId(), FOLDER_FULL));
		// Healdan files documents only inside a matter: these are from before, or past, its rules
		Document inTemplate = legacyIn(standard, "Precedent.txt");
		Document inTemplatesStore = legacyIn(templates, "Loose.txt");
		String shortcutWords = "A shortcut has no permissions of its own: change those of the document it points to.";
		String templateWords = "Only an administrator can change who can use a template's documents.";
		DbSnapshot db = fx.snapshot();

		for (User actor : List.of(owner, admin)) {
			assertDenied(shortcutWords, () -> service.save(shortcut, List.of(group(owners, DOC_FULL)), actor));
			assertDenied(templateWords, () -> service.save(inTemplate, List.of(group(owners, DOC_FULL)), actor));
			assertDenied(templateWords,
					() -> service.save(inTemplatesStore, List.of(group(owners, DOC_FULL)), actor));
		}
		db.assertUnchanged();
		assertFalse(service.read(inTemplate, admin).canChange());
		assertFalse(service.read(shortcut, owner).canChange());

		// A document directly in a Store's own folder may have exceptions
		Folder store = FolderDAO.get().findById(workspace.getParentId());
		Document loose = legacyIn(store, "Loose.txt");
		assertTrue(service.read(loose, admin).canChange());
		service.save(loose, List.of(group(owners, DOC_FULL)), admin);
		assertEquals(DOC_FULL, DocumentDAO.get().getAllowedPermissions(loose.getId(), owner.getId()));
	}

	@Test
	public void cantLockThemselvesOut() throws Exception {
		DbSnapshot db = fx.snapshot();

		// Owners is the only group of theirs that gives them Security
		assertRefused(LOCKOUT, () -> service.save(document, List.of(group(owners, DOC_RW)), owner));
		// A row for themselves alone is their access, whatever Owners has on the folder
		assertRefused(LOCKOUT, () -> service.save(document, List.of(person(owner, RO)), owner));

		db.assertUnchanged();
		assertTrue(AccessChecks.allowed(owner, Permission.SECURITY, reload(document)));
		assertTrue(DocumentDAO.get().findById(document.getId(), true).getAccessControlList().isEmpty());
		assertEquals(List.of(), events());

		// An administrator has no such rule
		service.save(document, List.of(group(adminsGroup, RO), group(owners, RO)), admin);
		assertEquals(RO, DocumentDAO.get().getAllowedPermissions(document.getId(), owner.getId()));
	}

	@Test
	public void theReadOnlyCapHolds() throws Exception {
		User viewer = fx.user("viewer");
		viewer.setType(User.Type.READONLY);
		UserDAO.get().store(viewer);
		DbSnapshot db = fx.snapshot();

		assertRefused("User viewer can't be given more than Read Only.",
				() -> service.save(document, List.of(person(viewer, DOC_RW)), owner));
		db.assertUnchanged();

		service.save(document, List.of(person(viewer, RO)), owner);
		assertEquals(RO, DocumentDAO.get().getAllowedPermissions(document.getId(), viewer.getId()));
	}

	@Test
	public void aPersonOrGroupThatIsGoneIsRefused() throws Exception {
		DbSnapshot db = fx.snapshot();

		assertRefused("That group no longer exists.", () -> service.save(document,
				List.of(new AccessGrant(999999L, null, RO)), owner));
		assertRefused("That person no longer exists.", () -> service.save(document,
				List.of(new AccessGrant(null, 999999L, RO)), owner));
		assertThrows(IllegalArgumentException.class, () -> service.save(document,
				List.of(group(property, RO), group(property, DOC_RW)), owner));

		db.assertUnchanged();
	}

	/** Under LogicalDOC's rule a row without Read would keep its group out of a document the folder lets them read */
	@Test
	public void aRowWithoutReadIsRefused() throws Exception {
		DbSnapshot db = fx.snapshot();

		assertRefused("An exception must let group Property read the document: an exception can't keep out anyone "
				+ "the folder lets in. To keep someone out of a document, move it to a folder they can't read.",
				() -> service.save(document,
						List.of(group(readers, RO), group(property, EnumSet.of(Permission.DOWNLOAD, Permission.PREVIEW))),
						owner));

		db.assertUnchanged();
	}

	/** Like the Read Only cap, the rule binds only what a save adds or changes */
	@Test
	public void aRowWithoutReadAlreadyStoredMayStay() throws Exception {
		// As LogicalDOC or the Classic Interface may have stored it
		fx.documentRow(document.getId(), readers.getId(), Permission.DOWNLOAD, Permission.PREVIEW);
		Set<Permission> readless = EnumSet.of(Permission.DOWNLOAD, Permission.PREVIEW);

		service.save(document, List.of(group(readers, readless), group(property, RO)), owner);

		assertEquals(readless, DocumentDAO.get().getAllowedPermissions(document.getId(), reader.getId()));
		assertEquals(RO, DocumentDAO.get().getAllowedPermissions(document.getId(), member.getId()));

		DbSnapshot db = fx.snapshot();
		String refusal = "An exception must let %s read the document: an exception can't keep out anyone the folder "
				+ "lets in. To keep someone out of a document, move it to a folder they can't read.";
		// Changed to another set without Read
		assertRefused(refusal.formatted("group Readers"), () -> service.save(document,
				List.of(group(readers, EnumSet.of(Permission.DOWNLOAD)), group(property, RO)), owner));
		// A new one without Read
		assertRefused(refusal.formatted("user outsider"), () -> service.save(document, List.of(group(readers,
				readless), group(property, RO), person(outsider, EnumSet.of(Permission.DOWNLOAD))), owner));
		db.assertUnchanged();
	}

	/** A group of theirs that gives them nothing on the folder's side counts too: its exception is their access */
	@Test
	public void cantLockThemselvesOutThroughASecondGroup() throws Exception {
		User both = fx.user("both", owners.getName(), property.getName());
		assertTrue(AccessChecks.allowed(both, Permission.SECURITY, reload(document)));
		DbSnapshot db = fx.snapshot();

		assertRefused(LOCKOUT, () -> service.save(document, List.of(group(property, RO)), both));

		db.assertUnchanged();
		assertEquals(0, aclRows());
		assertTrue(AccessChecks.allowed(both, Permission.SECURITY, reload(document)));
		assertEquals(List.of(), events());

		// The same exception from someone it doesn't touch
		service.save(document, List.of(group(property, RO)), owner);
		assertEquals(RO, DocumentDAO.get().getAllowedPermissions(document.getId(), both.getId()));
	}

	/** Removing the exceptions sends them back to the folder's Read/Write, which has no Security */
	@Test
	public void anEmptyListThatTakesAwayTheirSecurityIsRefused() throws Exception {
		service.save(document, List.of(group(property, DOC_FULL)), owner);
		assertTrue(AccessChecks.allowed(member, Permission.SECURITY, reload(document)));
		DbSnapshot db = fx.snapshot();

		assertRefused(LOCKOUT, () -> service.save(document, List.of(), member));

		db.assertUnchanged();
		assertEquals(List.of("Property full-access group"), rows(service.read(document, member).exceptions()));
		assertTrue(AccessChecks.allowed(member, Permission.SECURITY, reload(document)));
	}

	/**
	 * A read-only person's row that LogicalDOC's copy of a folder's rows left with more than a guest can have: kept as
	 * it is, it passes the cap, and is stored and recorded as LogicalDOC stores it
	 */
	@Test
	public void aGuestsRowIsStoredAsLogicalDocStoresIt() throws Exception {
		User viewer = fx.user("viewer");
		viewer.setType(User.Type.READONLY);
		UserDAO.get().store(viewer);
		long viewersGroup = GroupDAO.get().findByName(viewer.getUserGroupName(), Tenant.DEFAULT_ID).getId();
		fx.documentRow(document.getId(), viewersGroup, Permission.READ, Permission.DOWNLOAD, Permission.WRITE);

		service.save(document, List.of(person(viewer, EnumSet.of(Permission.READ, Permission.DOWNLOAD,
				Permission.WRITE)), group(property, RO)), owner);

		assertEquals(EnumSet.of(Permission.READ, Permission.DOWNLOAD),
				DocumentDAO.get().getAllowedPermissions(document.getId(), viewer.getId()));
		assertEquals(List.of("Property read-only group", name(viewer) + " custom person"),
				rows(service.read(document, owner).exceptions()));
		String event = events().get(0);
		assertEquals("{\"group Property\":{\"before\":null,\"after\":\"read, download, print, email, preview\"},"
				+ "\"user viewer\":{\"before\":\"read, download, write\",\"after\":\"read, download\"}}",
				event.substring(event.indexOf('{')));

		// A row kept as it is with nothing a guest can have is the listener's to refuse
		User visitor = fx.user("visitor");
		visitor.setType(User.Type.READONLY);
		UserDAO.get().store(visitor);
		long visitorsGroup = GroupDAO.get().findByName(visitor.getUserGroupName(), Tenant.DEFAULT_ID).getId();
		fx.documentRow(document.getId(), visitorsGroup, Permission.WRITE);
		DbSnapshot db = fx.snapshot();
		assertRefused("Nothing is ticked for " + name(visitor) + " that a read-only account can have: Write, Delete, "
				+ "Move and the other changes don't count for one. A row that grants nothing keeps no one out: they'd "
				+ "still have the folder's access. Tick what they may do, or remove the row. To keep someone out of a "
				+ "document, move it to a folder they can't read.",
				() -> service.save(document, List.of(person(visitor, EnumSet.of(Permission.WRITE)),
						person(viewer, EnumSet.of(Permission.READ, Permission.DOWNLOAD)), group(property, RO)),
						owner));
		db.assertUnchanged();
	}

	@Test
	public void isRecorded() throws Exception {
		service.save(document, List.of(group(property, RO)), owner);

		List<String> history = jdbc.query("""
				select ld_userid, ld_event from ld_history where ld_docid = ? and ld_event = ? order by ld_id""",
				(rs, n) -> "%d %s".formatted(rs.getLong(1), rs.getString(2)), document.getId(),
				DocumentEvent.PERMISSION.toString());
		assertEquals(List.of("%d %s".formatted(owner.getId(), DocumentEvent.PERMISSION)), history);

		assertEquals(List.of("owner MATTERS document.access-changed document %d # %s Lease.txt %s".formatted(
				document.getId(), reload(document).getCustomId(),
				"{\"group Property\":{\"before\":null,\"after\":\"read, download, print, email, preview\"}}")),
				events());

		// A row changed and one removed, each as stored
		service.save(document, List.of(group(readers, DOC_RW)), owner);
		assertEquals(
				"{\"group Property\":{\"before\":\"read, download, print, email, preview\",\"after\":null},"
						+ "\"group Readers\":{\"before\":null,\"after\":\"read, download, write, delete, rename, print, move, email, preview\"}}",
				events().get(1).substring(events().get(1).indexOf('{')));

		// A save that changes nothing writes and records nothing
		DbSnapshot db = fx.snapshot();
		service.save(document, List.of(group(readers, DOC_RW)), owner);
		db.assertUnchanged();
		assertEquals(2, events().size());
	}

	/** @return what a reader is allowed on the document */
	/** @return a document put in the folder with JDBC, where Healdan's rules don't file one */
	private Document legacyIn(Folder folder, String fileName) throws Exception {
		Document made = fx.upload(drafts, fileName, "Legacy", admin);
		HealdanFixtures.awaitVersionSaves();
		jdbc.update("update ld_document set ld_folderid = ? where ld_id = ?", folder.getId(), made.getId());
		Context.get(CacheEvictor.class).evictDocuments(List.of(made.getId()));
		return DocumentDAO.get().findById(made.getId());
	}

	private Set<Permission> readersAllowed() throws Exception {
		return DocumentDAO.get().getAllowedPermissions(document.getId(), reader.getId());
	}

	private int aclRows() {
		return jdbc.queryForObject("select count(*) from ld_document_acl where ld_docid = ?", Integer.class,
				document.getId());
	}

	private static Document reload(Document document) throws Exception {
		return DocumentDAO.get().findById(document.getId());
	}

	/** @return each record of a document, oldest first */
	private List<String> events() {
		return jdbc.query("""
				select hd_username, hd_area, hd_action, hd_targetkind, hd_targetid, hd_targetname, hd_detail
				  from hd_admin_event where hd_targetkind = 'document' order by hd_id""",
				(rs, n) -> "%s %s %s %s %d %s %s".formatted(rs.getString(1), rs.getString(2), rs.getString(3),
						rs.getString(4), rs.getLong(5), rs.getString(6), rs.getString(7)));
	}

	/** @return each row as its name, level, and group, person or owner */
	private static List<String> rows(List<AccessRow> rows) {
		List<String> named = new ArrayList<>();
		for (AccessRow row : rows)
			named.add("%s %s %s".formatted(row.name(), row.level().name().toLowerCase(Locale.ROOT).replace('_', '-'),
					row.owner() ? "owner" : row.person() ? "person" : "group"));
		return named;
	}

	private static String name(User user) {
		return (user.getFirstName() + " " + user.getName()).strip();
	}

	private void setAcl(Folder folder, Map<Long, Set<Permission>> rows) throws Exception {
		Folder current = FolderDAO.get().findById(folder.getId(), true);
		current.setSecurityRef(null);
		current.getAccessControlList().clear();
		new LinkedHashMap<>(rows).forEach((group, flags) -> {
			FolderAccessControlEntry entry = new FolderAccessControlEntry(group);
			entry.grantPermissions(flags);
			current.addAccessControlEntry(entry);
		});
		FolderHistory history = fx.folderHistory(admin);
		history.setEvent(FolderEvent.PERMISSION);
		FolderDAO.get().store(current, history);
	}

	private static AccessGrant group(Group group, Set<Permission> flags) {
		return group(group.getId(), flags);
	}

	private static AccessGrant group(long groupId, Set<Permission> flags) {
		return new AccessGrant(groupId, null, flags);
	}

	private static AccessGrant person(User user, Set<Permission> flags) {
		return new AccessGrant(null, user.getId(), flags);
	}

	private interface Route {
		void run() throws Exception;
	}

	/** A refusal by who asks: {@link AccessDeniedException}, with its sentence */
	private static void assertDenied(String message, Route route) {
		AccessDeniedException e = assertThrows(AccessDeniedException.class, route::run);
		assertEquals(message, e.getMessage());
	}

	/** A refusal by a rule: a veto that isn't an {@link AccessDeniedException}, with its sentence */
	private static void assertRefused(String message, Route route) throws Exception {
		try {
			route.run();
			fail("Not refused, expected: " + message);
		} catch (HealdanVetoException e) {
			assertFalse(e.getClass().getName(), e instanceof AccessDeniedException);
			assertEquals(message, e.getMessage());
		}
	}
}
