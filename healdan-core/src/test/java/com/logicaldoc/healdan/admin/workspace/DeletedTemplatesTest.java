// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.workspace;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Map;
import java.util.Set;

import org.junit.Before;
import org.junit.Test;

import com.logicaldoc.core.document.FolderAccessControlEntry;
import com.logicaldoc.core.folder.Folder;
import com.logicaldoc.core.folder.FolderEvent;
import com.logicaldoc.core.folder.FolderHistory;
import com.logicaldoc.core.security.Permission;
import com.logicaldoc.core.security.Tenant;
import com.logicaldoc.core.security.user.Group;
import com.logicaldoc.core.security.user.GroupDAO;
import com.logicaldoc.healdan.HealdanRuleException;
import com.logicaldoc.healdan.admin.PersonRef;
import com.logicaldoc.healdan.admin.workspace.DeletedTemplates.DeletedTemplate;
import com.logicaldoc.healdan.rules.AbstractRulesTestCase;
import com.logicaldoc.healdan.security.AclMath;
import com.logicaldoc.healdan.setting.HealdanSettings;
import com.logicaldoc.healdan.trash.TrashMember;
import com.logicaldoc.healdan.trash.TrashDestroyer;
import com.logicaldoc.healdan.trash.TrashRemoval;
import com.logicaldoc.healdan.trash.TrashState;
import com.logicaldoc.healdan.trash.TrashStore;
import com.logicaldoc.healdan.trash.TrashTestHooks;

/**
 * Workspace Templates' Deleted tab (Stage 2 spec section 7.12): the templates in the Trash, with their folder count,
 * who deleted them and when, and their restore back into the Templates Store with their folders and those folders'
 * permissions, recorded in its transaction. A name taken meanwhile is refused, as a Store's restore refuses one, and
 * an item removed longer ago than Removed Items Kept, or one that isn't a template, isn't one.
 * <p>
 * The layout is {@link AbstractRulesTestCase}'s. Standard lets lawyers write and readers read, and holds Letters,
 * which follows it, and Privileged, which only lawyers can read.
 */
public class DeletedTemplatesTest extends AbstractRulesTestCase {

	private DeletedTemplates service;

	private Group readers;

	private Folder letters;

	private Folder privileged;

	@Before
	public void prepare() throws Exception {
		service = DeletedTemplates.get();
		readers = GroupDAO.get().findByName("readers", Tenant.DEFAULT_ID);
		setAcl(template, ace(lawyers, Permission.READ, Permission.WRITE), ace(readers, Permission.READ));
		letters = fx.folder(reload(template), "Letters");
		privileged = fx.folder(reload(template), "Privileged");
		setAcl(privileged, ace(lawyers, Permission.READ));
	}

	@Test
	public void testTheList() throws Exception {
		assertEquals(List.of(), service.list(admin));
		// Neither a template's folder nor a matter's folder is a template
		Folder other = fx.folder(templates, "Other");
		Folder inside = fx.folder(reload(other), "Inside");
		folderDao.deleteTree(inside.getId(), folderHistory(admin));
		folderDao.deleteTree(correspondence.getId(), folderHistory(admin));

		Instant before = Instant.now().minusSeconds(1);
		long item = delete(template);

		List<DeletedTemplate> list = service.list(admin);
		assertEquals(1, list.size());
		DeletedTemplate deleted = list.get(0);
		assertEquals(item, deleted.trashItemId());
		assertEquals(template.getId(), deleted.id());
		assertEquals("Standard", deleted.name());
		assertEquals(TrashState.DELETED, deleted.state());
		assertEquals(2, deleted.folders());
		assertEquals(PersonRef.of(admin), deleted.deletedBy());
		assertTrue(deleted.deletedAt().isAfter(before));
		assertNull(deleted.removedAt());

		// The most recently deleted first
		Thread.sleep(5);
		long second = delete(other);
		assertEquals(List.of(second, item), service.list(admin).stream().map(DeletedTemplate::trashItemId).toList());
	}

	@Test
	public void testRemovedItemsAreListedUntilDestroyed() throws Exception {
		long item = delete(template);
		TrashRemoval.get().removeItem(item, admin);

		DeletedTemplate removed = service.list(admin).get(0);
		assertEquals(TrashState.REMOVED, removed.state());
		assertNotNull(removed.removedAt());

		// Past Removed Items Kept it's still listed, as a removed Store is, until the nightly job destroys it
		int days = HealdanSettings.get().trashRemovedDays();
		jdbc.update("update hd_trash_member set hd_removedat = ? where hd_trashid = ?",
				Timestamp.from(Instant.now().minus(days, ChronoUnit.DAYS).minusSeconds(60)), item);
		assertEquals(List.of(item), service.list(admin).stream().map(DeletedTemplate::trashItemId).toList());

		TrashDestroyer.get().runOnce(Instant.now());
		assertEquals(List.of(), service.list(admin));
		assertNull(service.restore(item, admin, null));
	}

	@Test
	public void testARestoreDuringTheNightlyJobWaitsAndFindsNothingToRestore() throws Exception {
		long item = delete(template);
		TrashRemoval.get().removeItem(item, admin);
		int days = HealdanSettings.get().trashRemovedDays();
		jdbc.update("update hd_trash_member set hd_removedat = ? where hd_trashid = ?",
				Timestamp.from(Instant.now().minus(days, ChronoUnit.DAYS).minusSeconds(60)), item);
		// While the job holds the template's folders, a restore of it starts, and waits for the job
		Object[] answer = { "not answered" };
		boolean[] restoredFirst = { false };
		Thread[] restore = { null };
		TrashTestHooks.beforeDestroy(member -> {
			if (restore[0] != null)
				return;
			restore[0] = new Thread(() -> {
				try {
					answer[0] = service.restore(item, admin, null);
				} catch (Throwable e) {
					answer[0] = e;
				}
			});
			restore[0].start();
			try {
				restore[0].join(3_000);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
			restoredFirst[0] = !restore[0].isAlive();
		});
		try {
			TrashDestroyer.get().runOnce(Instant.now());
			restore[0].join(60_000);
		} finally {
			TrashTestHooks.reset();
		}

		assertFalse("the restore went ahead while the job held the folders", restoredFirst[0]);
		// Nothing to restore: the route's 404
		assertNull(String.valueOf(answer[0]), answer[0]);
		assertEquals(0, jdbc.queryForObject("select count(*) from ld_folder where ld_id = ?", Integer.class,
				template.getId()).intValue());
		assertEquals(List.of(), service.list(admin));
	}

	@Test
	public void testATemplateRestoredBeforeTheJobRunsIsLeftWhole() throws Exception {
		long item = delete(template);
		TrashRemoval.get().removeItem(item, admin);
		int days = HealdanSettings.get().trashRemovedDays();
		jdbc.update("update hd_trash_member set hd_removedat = ? where hd_trashid = ?",
				Timestamp.from(Instant.now().minus(days, ChronoUnit.DAYS).minusSeconds(60)), item);
		Map<Long, Set<Permission>> privilegedAcl = AclMath.effective(privileged.getId());
		assertEquals(Long.valueOf(template.getId()), service.restore(item, admin, null));

		assertEquals(0, TrashDestroyer.get().runOnce(Instant.now()));
		assertEquals(0, reload(template).getDeleted());
		assertEquals(0, deleted(letters));
		assertEquals(0, deleted(privileged));
		assertEquals(privilegedAcl, AclMath.effective(privileged.getId()));
	}

	@Test
	public void testARemovedItemPastRemovedItemsKeptIsRestoredBeforeTheJobRuns() throws Exception {
		long item = delete(template);
		TrashRemoval.get().removeItem(item, admin);
		int days = HealdanSettings.get().trashRemovedDays();
		jdbc.update("update hd_trash_member set hd_removedat = ? where hd_trashid = ?",
				Timestamp.from(Instant.now().minus(days, ChronoUnit.DAYS).minusSeconds(60)), item);

		assertEquals(Long.valueOf(template.getId()), service.restore(item, admin, null));
		assertEquals(0, reload(template).getDeleted());
		assertEquals(0, deleted(letters));
	}

	@Test
	public void testRestore() throws Exception {
		Map<Long, Set<Permission>> standardAcl = AclMath.effective(template.getId());
		long item = delete(template);
		int events = events();

		Long restored = service.restore(item, admin, null);

		assertEquals(Long.valueOf(template.getId()), restored);
		Folder back = reload(template);
		assertEquals(0, back.getDeleted());
		assertEquals(templates.getId(), back.getParentId());
		assertEquals(0, deleted(letters));
		assertEquals(0, deleted(privileged));
		// With their permissions
		assertEquals(standardAcl, AclMath.effective(template.getId()));
		assertEquals(standardAcl, AclMath.effective(letters.getId()));
		assertEquals(Map.of(lawyers.getId(), Set.of(Permission.READ)), AclMath.effective(privileged.getId()));
		assertTrue(TemplateAdmin.get().list().stream().anyMatch(info -> info.id() == template.getId()));
		assertEquals(List.of(), service.list(admin));
		assertEquals(events + 1, events());
		assertEquals("MATTERS template.restored template %d Standard".formatted(template.getId()),
				jdbc.queryForObject("""
						select hd_area || ' ' || hd_action || ' ' || hd_targetkind || ' ' || cast(hd_targetid as text)
						       || ' ' || hd_targetname from hd_admin_event order by hd_id desc limit 1""",
						String.class));

		// Nothing to restore now
		assertNull(service.restore(item, admin, null));
		// A removed one comes back too
		long again = delete(template);
		TrashRemoval.get().removeItem(again, admin);
		assertEquals(Long.valueOf(template.getId()), service.restore(again, admin, null));
		assertEquals(0, deleted(privileged));
	}

	@Test
	public void testRefusals() throws Exception {
		long item = delete(template);
		fx.folder(templates, "STANDARD");
		int events = events();

		// A name another template has now, in any case
		HealdanRuleException taken = assertThrows(HealdanRuleException.class,
				() -> service.restore(item, admin, null));
		assertEquals("Another template is called Standard.", taken.getMessage());
		assertEquals(1, deleted(template));
		assertEquals(1, service.list(admin).size());

		// Someone who isn't an administrator
		HealdanRuleException notAdmin = assertThrows(HealdanRuleException.class,
				() -> service.restore(item, alice, null));
		assertEquals(WorkspaceAdmin.ONLY_ADMINS, notAdmin.getMessage());

		// A Trash item that isn't a template's
		folderDao.deleteTree(correspondence.getId(), folderHistory(admin));
		long matterFolder = TrashStore.get().itemHolding(new TrashMember('F', correspondence.getId()),
				TrashState.DELETED).orElseThrow();
		assertNull(service.restore(matterFolder, admin, null));
		assertEquals(1, deleted(correspondence));
		assertNull(service.restore(999_999L, admin, null));
		assertEquals(events, events());
	}

	/** Deletes a template as its route does, and answers its Trash item */
	private long delete(Folder folder) throws Exception {
		folderDao.deleteTree(folder.getId(), folderHistory(admin));
		return TrashStore.get().itemHolding(new TrashMember('F', folder.getId()), TrashState.DELETED).orElseThrow();
	}

	/** The folder's deletion code as stored: 0 live, 1 deleted, 2 removed */
	private int deleted(Folder folder) {
		return jdbc.queryForObject("select ld_deleted from ld_folder where ld_id = ?", Integer.class, folder.getId());
	}

	private int events() {
		return jdbc.queryForObject("select count(*) from hd_admin_event", Integer.class);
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
		FolderAccessControlEntry entry = new FolderAccessControlEntry(group.getId());
		entry.grantPermissions(Set.of(permissions));
		return entry;
	}
}
