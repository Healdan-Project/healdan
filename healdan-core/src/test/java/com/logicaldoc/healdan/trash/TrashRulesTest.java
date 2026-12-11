// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.trash;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.List;
import java.util.Set;

import org.junit.Test;

import com.logicaldoc.core.PersistenceException;
import com.logicaldoc.core.document.Document;
import com.logicaldoc.core.document.DocumentAccessControlEntry;
import com.logicaldoc.core.document.DocumentManager;
import com.logicaldoc.core.document.DocumentStatus;
import com.logicaldoc.core.document.FolderAccessControlEntry;
import com.logicaldoc.core.folder.Folder;
import com.logicaldoc.core.folder.FolderEvent;
import com.logicaldoc.core.folder.FolderHistory;
import com.logicaldoc.core.security.Permission;
import com.logicaldoc.core.security.Tenant;
import com.logicaldoc.core.security.user.Group;
import com.logicaldoc.core.security.user.GroupDAO;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.core.security.user.UserDAO;
import com.logicaldoc.healdan.rules.AbstractRulesTestCase;
import com.logicaldoc.healdan.util.CacheEvictor;

/**
 * The server's rules for deleting and moving a folder, on every route (spec
 * 4.2, 4.3, 4.4): no folder is deleted while a document in it is checked out
 * or immutable, admins included; a folder moves only with Move on everything
 * in it and Add on where it goes; and a removed folder is restored by admins
 * only. The DAO is what the Classic Interface's calls end in; WebDAV, CMIS and
 * SOAP go through their own code to it. Each refusal is a fixed text that
 * names nothing inside.
 */
public class TrashRulesTest extends AbstractRulesTestCase {

	private static final String MOVE_TREE = "You need the move permission on everything in this folder to move it.";

	private static final String DELETE_TREE = "You need the delete permission on everything in this folder to delete it.";

	@Test
	public void testCheckedOutInsideRefusesTheDelete() throws Exception {
		Folder cases = fx.folder(correspondence, "Cases");
		Folder inner = fx.folder(cases, "Inner");
		Document held = upload(inner, "held.txt", admin);
		awaitAsyncWork();
		// Bob may only read it, but holds it all the same
		DocumentManager.get().checkout(held.getId(), documentHistory(bob));
		awaitAsyncWork();
		// The fixture's deleted document is an item already
		long items = items();

		// Alice may delete everything in it, and the admin bypasses the permissions: the check-out stops both
		for (User user : List.of(alice, admin))
			assertRefused(TrashRules.CHECKED_OUT, () -> folderDao.deleteTree(cases.getId(), folderHistory(user)));
		// From further up, the admin's delete of the whole top-level folder too
		assertRefused(TrashRules.CHECKED_OUT,
				() -> folderDao.deleteTree(correspondence.getId(), folderHistory(admin)));
		assertEquals(items, items());

		// What the rule reads: every live document checked out in the live tree, by anyone
		TrashRules trashRules = TrashRules.get();
		assertEquals(List.of(held.getId()), trashRules.checkedOutIn(cases.getId()));
		assertEquals(List.of(held.getId()), trashRules.checkedOutIn(correspondence.getId()));
		assertEquals(List.of(), trashRules.checkedOutIn(documents.getId()));
		// A deleted document holds nothing, however its row was left
		jdbc.update("update ld_document set ld_status = ? where ld_id = ?", DocumentStatus.CHECKEDOUT.ordinal(),
				deletedDoc.getId());
		assertEquals(List.of(held.getId()), trashRules.checkedOutIn(correspondence.getId()));

		// Checked in, it goes
		DocumentManager.get().unlock(held.getId(), documentHistory(bob));
		awaitAsyncWork();
		assertEquals(List.of(), trashRules.checkedOutIn(cases.getId()));
		allowed(() -> folderDao.deleteTree(cases.getId(), folderHistory(alice)));
		assertNull(folderDao.findById(cases.getId()));
		assertEquals(items + 1, items());
	}

	@Test
	public void testItemsSheCantDeleteComeBeforeTheirCheckOuts() throws Exception {
		Folder cases = fx.folder(correspondence, "Cases");
		// Bob's group reads it; Alice's has no row, so she can neither see nor delete it
		Folder hidden = fx.folder(cases, "Hidden");
		setAcl(hidden, ace(readers(), Permission.READ));
		Document held = upload(hidden, "held.txt", admin);
		awaitAsyncWork();
		DocumentManager.get().checkout(held.getId(), documentHistory(bob));
		awaitAsyncWork();
		assertEquals(List.of(held.getId()), TrashRules.get().checkedOutIn(cases.getId()));

		// The permissions are checked first, so the refusal says nothing of the check-out she can't see (spec 4.2,
		// 6.1)
		assertRefused(DELETE_TREE, () -> folderDao.deleteTree(cases.getId(), folderHistory(alice)));

		// The admin needs no permission, and meets the check-out
		assertRefused(TrashRules.CHECKED_OUT, () -> folderDao.deleteTree(cases.getId(), folderHistory(admin)));
	}

	@Test
	public void testFolderDeleteChecksEveryUser() throws Exception {
		// Alice may delete Old, but only reads Sealed inside it
		Folder old = fx.folder(correspondence, "Old");
		Folder sealed = fx.folder(old, "Sealed");
		setAcl(sealed, ace(lawyers, Permission.READ));
		awaitAsyncWork();

		assertRefused(DELETE_TREE, () -> folderDao.deleteTree(old.getId(), folderHistory(alice)));

		// The system user is checked as any user: it has no grant here
		User system = UserDAO.get().findByUsername("_system");
		assertRefused(DELETE_TREE, () -> folderDao.deleteTree(old.getId(), folderHistory(system)));

		// Without a user there's nothing to check, and CE refuses the delete itself
		assertRefused("CE's refusal", e -> {
			assertTrue(e.toString(), e instanceof PersistenceException);
			assertNull(e.toString(), ruleIn(e));
		}, () -> folderDao.deleteTree(old.getId(), folderHistory(null)));

		allowed(() -> folderDao.deleteTree(old.getId(), folderHistory(admin)));
		assertNull(folderDao.findById(sealed.getId()));
	}

	@Test
	public void testImmutableInsideRefusesTheDelete() throws Exception {
		Folder sealedCase = fx.folder(correspondence, "Sealed Case");
		Folder inner = fx.folder(sealedCase, "Inner");
		Document fixed = upload(inner, "fixed.txt", admin);
		awaitAsyncWork();
		Document stored = reload(fixed);
		stored.setImmutable(true);
		documentDao.store(stored);
		awaitAsyncWork();
		assertTrue(TrashRules.get().holdsImmutable(sealedCase.getId()));
		assertFalse(TrashRules.get().holdsImmutable(documents.getId()));
		long items = items();

		// CE's deleteTree stopped here silently, having written the folder's history; now it's a refusal, admins' too
		assertRefused(TrashRules.IMMUTABLE, () -> folderDao.deleteTree(sealedCase.getId(), folderHistory(alice)));
		assertRefused(TrashRules.IMMUTABLE, () -> folderDao.deleteTree(sealedCase.getId(), folderHistory(admin)));

		// No DELETED history for the folder, the folder live, and no Trash item
		assertEquals(0L, (long) jdbc.queryForObject(
				"select count(*) from ld_folder_history where ld_folderid = ? and ld_event = ?", Long.class,
				sealedCase.getId(), FolderEvent.DELETED.toString()));
		assertEquals(0, folderDeleted(sealedCase));
		assertNotNull(folderDao.findById(sealedCase.getId()));
		assertEquals(items, items());
		assertFalse(TrashStore.get().itemHolding(new TrashMember('F', sealedCase.getId()), TrashState.DELETED)
				.isPresent());
	}

	@Test
	public void testMoveNeedsMoveOnEverythingInside() throws Exception {
		Folder moving = fx.folder(correspondence, "Moving");
		// Bob's group reads it; Alice's has no row, so she can't see it
		Folder hidden = fx.folder(moving, "Hidden");
		setAcl(hidden, ace(readers(), Permission.READ));
		awaitAsyncWork();

		assertMoveRefused(moving, documents);

		// Admins move it whatever it holds
		allowed(() -> daoMove(moving, documents, admin));
		assertEquals(documents.getId(), reload(moving).getParentId());
		allowed(() -> daoMove(moving, correspondence, admin));

		// Hidden opened to Alice, but a document inside whose own ACL lets her only read it
		setAcl(hidden, ace(lawyers, Permission.values()));
		Document kept = upload(hidden, "kept.txt", admin);
		awaitAsyncWork();
		setDocumentAcl(kept, Permission.READ);
		assertMoveRefused(moving, documents);

		// With Move on it, Alice's move goes through, with everything in it
		setDocumentAcl(kept, Permission.READ, Permission.MOVE);
		allowed(() -> daoMove(moving, documents, alice));
		assertEquals(documents.getId(), reload(moving).getParentId());
		assertEquals(moving.getId(), reload(hidden).getParentId());
		assertEquals(hidden.getId(), reload(kept).getFolder().getId());
	}

	@Test
	public void testMoveNeedsAddOnTheTarget() throws Exception {
		Folder moving = fx.folder(correspondence, "Moving");
		upload(moving, "inside.txt", admin);
		// Alice's group may do everything in Closed but add to it
		Folder closed = fx.folder(documents, "Closed");
		setAcl(closed, ace(lawyers, Permission.READ, Permission.WRITE, Permission.MOVE, Permission.DELETE,
				Permission.RENAME));
		awaitAsyncWork();

		// The DAO asks nothing itself
		assertRefused(MOVE_TREE, () -> daoMove(moving, closed, alice));

		allowed(() -> daoMove(moving, closed, admin));
		assertEquals(closed.getId(), reload(moving).getParentId());
		allowed(() -> daoMove(moving, correspondence, admin));

		setAcl(closed, ace(lawyers, Permission.values()));
		allowed(() -> daoMove(moving, closed, alice));
		assertEquals(closed.getId(), reload(moving).getParentId());
	}

	@Test
	public void testRemovedFolderRestoresOnlyForAnAdmin() throws Exception {
		Folder removed = fx.folder(correspondence, "Removed");
		Document inside = upload(removed, "inside.txt", admin);
		awaitAsyncWork();
		allowed(() -> folderDao.deleteTree(removed.getId(), folderHistory(alice)));
		// As CE's removal from the trash writes it: the folder at 2, its contents left at 1
		jdbc.update("update ld_folder set ld_deleted = 2 where ld_id = ?", removed.getId());
		CacheEvictor.get().evictFolders(List.of(removed.getId()));

		// Alice deleted it, and may delete it, but it's no longer in the Trash
		assertRefused(RESTORE_NOT_IN_TRASH,
				() -> folderDao.restore(removed.getId(), correspondence.getId(), folderHistory(alice)));

		allowed(() -> folderDao.restore(removed.getId(), correspondence.getId(), folderHistory(admin)));
		assertEquals(0, folderDeleted(removed));
		assertNotNull(folderDao.findById(removed.getId()));
		assertNotNull(documentDao.findById(inside.getId()));
	}

	/**
	 * A move of the folder into the target is refused to Alice with
	 * {@code MOVE_TREE}. The refusal is that text exactly, so it names nothing
	 * inside.
	 */
	private void assertMoveRefused(Folder folder, Folder target) throws Exception {
		assertRefused(MOVE_TREE, () -> daoMove(folder, target, alice));
	}

	private void daoMove(Folder folder, Folder target, User as) throws Exception {
		folderDao.move(folderDao.findById(folder.getId()), folderDao.findById(target.getId()), folderHistory(as));
	}

	private Group readers() throws Exception {
		return GroupDAO.get().findByName("readers", Tenant.DEFAULT_ID);
	}

	private long items() {
		return jdbc.queryForObject("select count(*) from hd_trash", Long.class);
	}

	private int folderDeleted(Folder folder) {
		return jdbc.queryForObject("select ld_deleted from ld_folder where ld_id = ?", Integer.class, folder.getId());
	}

	private void setAcl(Folder folder, FolderAccessControlEntry... entries) throws Exception {
		Folder current = reload(folder);
		current.setSecurityRef(null);
		current.getAccessControlList().clear();
		for (FolderAccessControlEntry entry : entries)
			current.addAccessControlEntry(entry);
		FolderHistory history = folderHistory(admin);
		history.setEvent(FolderEvent.PERMISSION);
		folderDao.store(current, history);
	}

	private static FolderAccessControlEntry ace(Group group, Permission... permissions) {
		FolderAccessControlEntry ace = new FolderAccessControlEntry(group.getId());
		ace.grantPermissions(Set.of(permissions));
		return ace;
	}

	/**
	 * Gives the document an ACL of its own, with these permissions for Alice's
	 * group
	 */
	private void setDocumentAcl(Document document, Permission... permissions) throws Exception {
		Document current = reload(document);
		current.getAccessControlList().clear();
		DocumentAccessControlEntry ace = new DocumentAccessControlEntry(lawyers.getId());
		ace.grantPermissions(Set.of(permissions));
		current.addAccessControlEntry(ace);
		documentDao.store(current);
		awaitAsyncWork();
	}
}
