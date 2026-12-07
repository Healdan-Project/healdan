// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.access;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import javax.sql.DataSource;

import org.junit.Before;
import org.junit.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import com.logicaldoc.core.HealdanVetoException;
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
import com.logicaldoc.healdan.security.AclMath;
import com.logicaldoc.healdan.setting.HealdanSettings;
import com.logicaldoc.healdan.support.DbSnapshot;
import com.logicaldoc.healdan.support.HealdanFixtures;
import com.logicaldoc.util.spring.Context;

/**
 * A folder's permissions changed by someone who holds Security on it, as the User app changes them (User app gaps
 * spec, section 9.5): the Admin app's rules, the one difference being who may, and the one rule more that the holder
 * can't take away their own Security.
 * <p>
 * The layout: a Store that Owners, Partners and Readers can read, with matter 1001.1, owned by the admin, whose own
 * folder gives the admin and Owners Full Access, Partners Read/Write and Readers Read Only, and whose Drafts follows
 * it. {@code owner}, a non-admin, is in Owners, and {@code reader} in Readers. Outsiders can't read the Store.
 */
public class FolderAccessByHolderTest extends AbstractHealdanTestCase {

	private static final String P1 = "A folder can't grant more than its parent (%s).";

	private static final String STORE = "%s can read this matter but not its Store. "
			+ "Ask an administrator to let them read the Store first, or take them off this list.";

	private static final String OWNER_ROW = "The matter's owner keeps Full Access to its folder.";

	private static final String OWNER_FOLLOWS = "A matter's folder can't follow its Store: its owner would lose Full Access.";

	private static final String LOCKOUT = "This would take away your own right to change these permissions.";

	private static final String NO_SECURITY = "You need the security permission on this folder to change who can use it.";

	private static final String TEMPLATE = "Only an administrator can change who can use a template's folder.";

	private static final String SEARCH_FOLDER = "Only an administrator can change who can use a search folder.";

	private static final Set<Permission> RO = AccessLevel.READ_ONLY.permissions();

	private static final Set<Permission> RW = AccessLevel.READ_WRITE.permissions();

	private static final Set<Permission> FULL = AccessLevel.FULL_ACCESS.permissions();

	private final HealdanFixtures fx = new HealdanFixtures();

	private JdbcTemplate jdbc;

	private FolderAccessService service;

	private User admin;

	private User owner;

	private User reader;

	private Group owners;

	private Group partners;

	private Group readers;

	private Group outsiders;

	/** The admin's own group, the matter's owner's */
	private long adminsGroup;

	private Folder store;

	private Folder workspace;

	private Folder drafts;

	@Before
	public void prepare() throws Exception {
		jdbc = new JdbcTemplate(Context.get(DataSource.class));
		service = FolderAccessService.get();
		admin = fx.admin();
		owners = fx.group("Owners");
		partners = fx.group("Partners");
		readers = fx.group("Readers");
		outsiders = fx.group("Outsiders");
		owner = fx.user("owner", owners.getName());
		reader = fx.user("reader", readers.getName());
		adminsGroup = GroupDAO.get().findByName(admin.getUserGroupName(), Tenant.DEFAULT_ID).getId();

		store = fx.store("Client Work");
		fx.grant(store, owners, Permission.READ);
		fx.grant(store, partners, Permission.READ);
		fx.grant(store, readers, Permission.READ);
		Matter matter = fx.matter(fx.client(1001, "Ashcombe"), 1, "Charter Dispute", store, "Drafts");
		workspace = FolderDAO.get().findById(matter.getFolderId());
		setAcl(workspace, Map.of(adminsGroup, FULL, owners.getId(), FULL, partners.getId(), RW, readers.getId(), RO));
		drafts = FolderDAO.get().findByName(workspace, "Drafts", Tenant.DEFAULT_ID, true).get(0);
	}

	@Test
	public void aHolderChangesAFolderInsideTheMatter() throws Exception {
		FolderAccess access = service.save(drafts.getId(),
				List.of(group(owners, FULL), group(partners, RO), group(readers, RO)), owner, AccessActor.HOLDER);

		assertTrue(access.ownPermissions());
		assertEquals(List.of("Owners full-access group", "Partners read-only group", "Readers read-only group"),
				rows(access.rows()));
		assertEquals(RO, storedRow(drafts, partners));
		assertEquals(FULL, storedRow(drafts, owners));
		// Recorded as the Admin app's change is, naming who made it
		assertEquals(List.of("%d owner folder.access-changed %d".formatted(owner.getId(), drafts.getId())), events());
	}

	@Test
	public void aHolderChangesTheMattersOwnFolder() throws Exception {
		// Pat reads the Store through Partners, with no row of pat's own on it
		User pat = fx.user("pat", partners.getName());
		long patsGroup = GroupDAO.get().findByName(pat.getUserGroupName(), Tenant.DEFAULT_ID).getId();
		assertFalse(AclMath.effective(store.getId()).containsKey(patsGroup));

		service.save(workspace.getId(), List.of(group(adminsGroup, FULL), group(owners, FULL), group(partners, RW),
				group(readers, RO), person(pat, RO)), owner, AccessActor.HOLDER);

		assertEquals(RO, AclMath.effective(workspace.getId()).get(patsGroup));
		assertEquals(List.of("%d owner folder.access-changed %d".formatted(owner.getId(), workspace.getId())),
				events());
	}

	@Test
	public void aNonHolderIsDenied() throws Exception {
		DbSnapshot db = fx.snapshot();

		assertDenied(NO_SECURITY, () -> service.save(drafts.getId(),
				List.of(group(owners, FULL), group(readers, RW)), reader, AccessActor.HOLDER));
		assertDenied(NO_SECURITY, () -> service.save(workspace.getId(), List.of(group(adminsGroup, FULL),
				group(owners, FULL), group(partners, RW), group(readers, RW)), reader, AccessActor.HOLDER));
		assertDenied(NO_SECURITY, () -> service.followParent(drafts.getId(), reader, AccessActor.HOLDER));

		// Read/Write gives no Security either
		User alice = fx.user("alice", partners.getName());
		assertDenied(NO_SECURITY, () -> service.save(drafts.getId(), List.of(group(partners, RO)), alice,
				AccessActor.HOLDER));

		db.assertUnchanged();
	}

	@Test
	public void theParentsLimitHolds() throws Exception {
		assertRefused(P1.formatted("group Partners: SECURITY"), () -> service.save(drafts.getId(),
				List.of(group(owners, FULL), group(partners, FULL)), owner, AccessActor.HOLDER));

		assertEquals(Long.valueOf(workspace.getId()), securityRef(drafts));
	}

	@Test
	public void theStoreRuleHolds() throws Exception {
		// A group without Read on the Store
		assertRefused(STORE.formatted("Group Outsiders"), () -> service.save(workspace.getId(),
				List.of(group(adminsGroup, FULL), group(owners, FULL), group(partners, RW), group(readers, RO),
						group(outsiders, RO)),
				owner, AccessActor.HOLDER));
		// A person who reads the Store through none of their groups
		User olga = fx.user("olga", outsiders.getName());
		assertRefused(STORE.formatted("User olga"), () -> service.save(workspace.getId(),
				List.of(group(adminsGroup, FULL), group(owners, FULL), group(partners, RW), group(readers, RO),
						person(olga, RO)),
				owner, AccessActor.HOLDER));

		assertEquals(Set.of(adminsGroup, owners.getId(), partners.getId(), readers.getId()),
				AclMath.effective(workspace.getId()).keySet());
	}

	@Test
	public void theOwnersRowStays() throws Exception {
		assertRefused(OWNER_ROW, () -> service.save(workspace.getId(),
				List.of(group(owners, FULL), group(partners, RW), group(readers, RO)), owner, AccessActor.HOLDER));

		assertEquals(FULL, AclMath.effective(workspace.getId()).get(adminsGroup));
	}

	@Test
	public void theReadOnlyCapHolds() throws Exception {
		User viewer = fx.user("viewer");
		viewer.setType(User.Type.READONLY);
		UserDAO.get().store(viewer);

		assertRefused("User viewer can't be given more than Read Only.", () -> service.save(drafts.getId(),
				List.of(group(owners, FULL), person(viewer, RW)), owner, AccessActor.HOLDER));

		assertEquals(Long.valueOf(workspace.getId()), securityRef(drafts));
	}

	/**
	 * The check runs after the store, inside its transaction, so the refusal takes the rows back: read from the
	 * database, and through the DAO, so a folder the rollback left in the cache would show
	 */
	@Test
	public void cantLockThemselvesOut() throws Exception {
		DbSnapshot db = fx.snapshot();

		// Owners is the only group of theirs that gives them Security
		assertRefused(LOCKOUT, () -> service.save(drafts.getId(), List.of(group(adminsGroup, FULL),
				group(owners, RW), group(partners, RW), group(readers, RO)), owner, AccessActor.HOLDER));
		assertRefused(LOCKOUT, () -> service.save(workspace.getId(), List.of(group(adminsGroup, FULL),
				group(owners, RW), group(partners, RW), group(readers, RO)), owner, AccessActor.HOLDER));
		// Or none at all for them
		assertRefused(LOCKOUT, () -> service.save(drafts.getId(), List.of(group(adminsGroup, FULL),
				group(partners, RW)), owner, AccessActor.HOLDER));

		db.assertUnchanged();
		assertEquals(Long.valueOf(workspace.getId()), FolderDAO.get().findById(drafts.getId()).getSecurityRef());
		assertEquals(FULL, daoRows(workspace).get(owners.getId()));
		assertTrue(AccessChecks.allowed(owner, Permission.SECURITY, drafts));
		assertTrue(AccessChecks.allowed(owner, Permission.SECURITY, workspace));
		assertEquals(List.of(), events());
	}

	/**
	 * In the Admin app an administrator may take their own row off a folder: they keep every permission through the
	 * admin group, which the rows don't decide
	 */
	@Test
	public void anAdminMayRemoveTheirOwnRow() throws Exception {
		service.save(drafts.getId(), List.of(group(owners, FULL), group(partners, RO)), admin, AccessActor.ADMIN);

		assertFalse(AclMath.effective(drafts.getId()).containsKey(adminsGroup));
		assertEquals(Map.of(owners.getId(), FULL, partners.getId(), RO), AclMath.effective(drafts.getId()));
	}

	@Test
	public void aTemplatesFolderIsRefusedToAHolder() throws Exception {
		Folder templates = FolderDAO.get().findById(HealdanSettings.get().templatesStoreId());
		Folder standard = fx.folder(templates, "Standard");
		setAcl(standard, Map.of(owners.getId(), FULL));
		Folder correspondence = fx.folder(standard, "Correspondence");
		assertTrue(AccessChecks.allowed(owner, Permission.SECURITY, standard));
		assertTrue(AccessChecks.allowed(owner, Permission.SECURITY, correspondence));
		DbSnapshot db = fx.snapshot();

		assertDenied(TEMPLATE, () -> service.save(standard.getId(), List.of(group(owners, FULL), group(partners, RO)),
				owner, AccessActor.HOLDER));
		assertDenied(TEMPLATE, () -> service.save(correspondence.getId(), List.of(group(owners, FULL)), owner,
				AccessActor.HOLDER));
		assertDenied(TEMPLATE, () -> service.followParent(correspondence.getId(), owner, AccessActor.HOLDER));
		// An administrator too, from the User app
		assertDenied(TEMPLATE, () -> service.save(standard.getId(), List.of(group(owners, FULL)), admin,
				AccessActor.HOLDER));

		db.assertUnchanged();
	}

	@Test
	public void aSearchFolderIsRefusedToAHolder() throws Exception {
		Folder recent = fx.searchFolder(drafts, "Recent");
		assertTrue(AccessChecks.allowed(owner, Permission.SECURITY, recent));
		DbSnapshot db = fx.snapshot();

		assertDenied(SEARCH_FOLDER, () -> service.save(recent.getId(), List.of(group(owners, FULL)), owner,
				AccessActor.HOLDER));
		assertDenied(SEARCH_FOLDER, () -> service.followParent(recent.getId(), owner, AccessActor.HOLDER));
		assertDenied(SEARCH_FOLDER, () -> service.save(recent.getId(), List.of(group(owners, FULL)), admin,
				AccessActor.HOLDER));

		db.assertUnchanged();
		// The Admin app still sets one's own permissions
		service.save(recent.getId(), List.of(group(owners, FULL)), admin);
		assertEquals(Map.of(owners.getId(), FULL), AclMath.effective(recent.getId()));
	}

	@Test
	public void followParentAsAHolder() throws Exception {
		service.save(drafts.getId(), List.of(group(owners, FULL), group(partners, RO)), owner, AccessActor.HOLDER);

		FolderAccess access = service.followParent(drafts.getId(), owner, AccessActor.HOLDER);

		assertFalse(access.ownPermissions());
		assertEquals(Long.valueOf(workspace.getId()), access.followsFolderId());
		assertEquals(Map.of(), AclMath.rows(drafts.getId()));
		assertEquals(2, events().size());

		assertRefused(OWNER_FOLLOWS, () -> service.followParent(workspace.getId(), owner, AccessActor.HOLDER));
		assertEquals(2, events().size());
	}

	@Test
	public void parentRowsAreTheParentsEffectiveRows() throws Exception {
		// The matter's own folder's, the owner's row marked
		List<AccessRow> parent = service.parentRows(drafts.getId());
		assertEquals(List.of("Owners full-access group", "Partners read-write group", "Readers read-only group",
				name(admin) + " full-access owner"), rows(parent));
		assertEquals(service.rows(AclMath.effective(workspace.getId()), adminsGroup), parent);

		// A parent with its own rows, and a parent that follows
		Folder letters = fx.folder(drafts, "Letters");
		Folder sent = fx.folder(letters, "Sent");
		service.save(drafts.getId(), List.of(group(owners, FULL), group(partners, RO)), admin);
		assertEquals(List.of("Owners full-access group", "Partners read-only group"),
				rows(service.parentRows(letters.getId())));
		assertEquals(rows(service.read(letters.getId(), admin).rows()), rows(service.parentRows(sent.getId())));

		// None for a matter's own folder, or a folder outside a matter
		assertEquals(List.of(), service.parentRows(workspace.getId()));
		assertEquals(List.of(), service.parentRows(store.getId()));
		Folder templates = FolderDAO.get().findById(HealdanSettings.get().templatesStoreId());
		Folder standard = fx.folder(templates, "Standard");
		assertEquals(List.of(), service.parentRows(fx.folder(standard, "Correspondence").getId()));
		assertEquals(List.of(), service.parentRows(999999));
	}

	/** @return each record of a folder, oldest first, as who, the action and the folder */
	private List<String> events() {
		return jdbc.query("""
				select hd_userid, hd_username, hd_action, hd_targetid
				  from hd_admin_event where hd_targetkind = 'folder' order by hd_id""",
				(rs, n) -> "%d %s %s %d".formatted(rs.getLong(1), rs.getString(2), rs.getString(3), rs.getLong(4)));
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

	/** @return the folder's own rows as the DAO reads them */
	private static Map<Long, Set<Permission>> daoRows(Folder folder) throws Exception {
		Folder read = FolderDAO.get().findById(folder.getId(), true);
		Map<Long, Set<Permission>> rows = new java.util.TreeMap<>();
		for (FolderAccessControlEntry entry : read.getAccessControlList())
			rows.put(entry.getGroupId(), entry.grantedPermissions());
		return rows;
	}

	/** @return the flags the folder's own row for the group holds, read column by column */
	private Set<Permission> storedRow(Folder folder, Group group) {
		Map<String, Object> row = jdbc.queryForMap(
				"select * from ld_folder_acl where ld_folderid = ? and ld_groupid = ?", folder.getId(), group.getId());
		Set<Permission> flags = EnumSet.noneOf(Permission.class);
		for (Permission flag : Permission.values()) {
			Object value = row.get("ld_" + flag.name().toLowerCase(Locale.ROOT));
			assertNotNull(flag.name(), value);
			if (((Number) value).intValue() == 1)
				flags.add(flag);
		}
		return flags;
	}

	private Long securityRef(Folder folder) {
		return jdbc.queryForObject("select ld_securityref from ld_folder where ld_id = ?", Long.class, folder.getId());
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
