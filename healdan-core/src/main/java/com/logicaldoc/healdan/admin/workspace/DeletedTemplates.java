// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.workspace;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import javax.sql.DataSource;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.logicaldoc.core.PersistenceException;
import com.logicaldoc.core.PersistentObject;
import com.logicaldoc.core.folder.Folder;
import com.logicaldoc.core.folder.FolderDAO;
import com.logicaldoc.core.security.Session;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.healdan.admin.AdminArea;
import com.logicaldoc.healdan.admin.AdminEvent;
import com.logicaldoc.healdan.admin.AdminEvents;
import com.logicaldoc.healdan.admin.PersonNames;
import com.logicaldoc.healdan.admin.PersonRef;
import com.logicaldoc.healdan.setting.HealdanSettings;
import com.logicaldoc.healdan.trash.TrashRestore;
import com.logicaldoc.healdan.trash.TrashState;
import com.logicaldoc.healdan.util.CacheEvictor;
import com.logicaldoc.util.spring.Context;

/**
 * Workspace Templates' Deleted tab (Stage 2 spec section 7.12): the templates in the Trash, and their restore back into
 * the Templates Store with their folders, through the Trash's restore ({@link TrashRestore#restore}) with the
 * Templates Store as the place, as a deleted Store is restored under the root.
 * <p>
 * A deleted template is a Trash item whose delete took a folder directly in the Templates Store, as
 * {@code DELETE /v1/admin/templates/{id}} makes one: deleted, in a Trash, or removed from it and not destroyed yet, as
 * a deleted Store is listed ({@code StoreService.deleted}). One removed for longer than Removed Items Kept
 * ({@code trash.removedDays}) is listed and restored until the nightly job destroys it, as a Store's contents are. A
 * restore and the job's destroy of one template take turns on its folder's row, which each locks first: a restore that
 * commits first takes the template's folders out of that night's run (a document in it that the job destroyed before
 * then stays destroyed), and one that comes after the job has destroyed it finds nothing to restore.
 * Its name must be free in the Templates Store, ignoring case, as a new template's is ({@link TemplateAdmin#TAKEN});
 * the caller holds the Templates Store's lock meanwhile, as a create and a rename do. Administrators only.
 */
@Service
public class DeletedTemplates {

	/** What the administration record calls a template */
	private static final String TEMPLATE = "template";

	/**
	 * A template in the Trash.
	 *
	 * @param trashItemId the Trash item its delete made, which {@link DeletedTemplates#restore} takes
	 * @param id the template, its folder's id
	 * @param name its name, as it was deleted
	 * @param state {@link TrashState#DELETED}, in a Trash, or {@link TrashState#REMOVED}, removed from it
	 * @param folders how many folders and search folders below it come back with it, aliases left out, as the
	 *        Templates tab counts a template's ({@link TemplateInfo#folders})
	 * @param deletedAt when it was deleted
	 * @param deletedBy who deleted it; null when that isn't recorded, or their account is deleted
	 * @param removedAt when it was removed from the Trash; null unless removed
	 */
	public record DeletedTemplate(long trashItemId, long id, String name, TrashState state, int folders,
			Instant deletedAt, PersonRef deletedBy, Instant removedAt) {
	}

	private final JdbcTemplate jdbc;

	private final HealdanSettings settings;

	private final AdminEvents events;

	private final CacheEvictor evictor;

	@Autowired
	public DeletedTemplates(DataSource dataSource, HealdanSettings settings, AdminEvents events,
			CacheEvictor evictor) {
		this.jdbc = new JdbcTemplate(dataSource);
		this.settings = settings;
		this.events = events;
		this.evictor = evictor;
	}

	/**
	 * @return the bean in the application context
	 */
	public static DeletedTemplates get() {
		return Context.get(DeletedTemplates.class);
	}

	/**
	 * @param reader who reads it, whose tenant's templates it lists
	 * @return the templates in the Trash, whoever deleted them, the most recently deleted first
	 */
	public List<DeletedTemplate> list(User reader) {
		return find(reader.getTenantId(), null);
	}

	/**
	 * Restores a deleted template into the Templates Store, with what its delete took and nothing else, and records
	 * it, in one transaction. The caller holds the Templates Store's lock.
	 *
	 * @param trashItemId a deleted template's Trash item, as {@link #list} gives it
	 * @param actor who restores it
	 * @param session the caller's session, for the history; null for none
	 * @return the template's id; null if the item isn't one {@link #list} lists now, which changes nothing
	 * @throws PersistenceException a refusal, a {@link com.logicaldoc.healdan.HealdanRuleException} with its
	 *         sentence: the actor isn't an administrator; there's no Templates Store; another folder in it has the
	 *         template's name, ignoring case ({@link TemplateAdmin#TAKEN}); or what Healdan's rules refuse. Or an
	 *         error at data layer
	 */
	@Transactional(rollbackFor = Exception.class)
	public Long restore(long trashItemId, User actor, Session session) throws PersistenceException {
		TemplateAdmin templates = TemplateAdmin.get();
		templates.requireAdmin(actor);
		// Its folder's row locked first, as the Trash's restore and the nightly job lock it (TrashRestore,
		// TrashDestroyer): one the job has destroyed meanwhile is no longer here to restore, which the route answers
		// 404, and the job, if it comes second, waits and finds it live
		List<Long> folder = jdbc.queryForList("select f.ld_id from ld_folder f join hd_trash t on t.hd_objectid = f.ld_id"
				+ " where t.hd_id = ? and t.hd_kind = 'folder' for update of f", Long.class, trashItemId);
		if (folder.isEmpty())
			return null;
		List<DeletedTemplate> found = find(actor.getTenantId(), trashItemId);
		if (found.isEmpty())
			return null;
		DeletedTemplate template = found.get(0);
		Folder store = templates.templatesStore();
		templates.refuseTaken(store, template.id(), template.name());

		evictor.evictFoldersOnRollback(List.of(template.id()));
		TrashRestore.get().restore(trashItemId, store.getId(), actor, session);
		Folder restored = FolderDAO.get().findById(template.id());
		if (restored == null || restored.getDeleted() != 0 || restored.getParentId() != store.getId()
				|| !restored.getName().equals(template.name()))
			throw new IllegalStateException(
					"Template %d wasn't restored into the Templates Store as it was".formatted(template.id()));
		events.record(new AdminEvent(AdminArea.MATTERS, "template.restored", TEMPLATE, template.id(),
				template.name(), null), actor);
		return template.id();
	}

	/**
	 * @param itemId one item; null for all
	 * @return the tenant's templates in the Trash, deleted or removed and not destroyed yet, the most recently
	 *         deleted first
	 */
	private List<DeletedTemplate> find(long tenantId, Long itemId) {
		Long store = settings.templatesStoreId();
		if (store == null)
			return List.of();
		// The folder count's states and alias type first, then the list's filters
		List<Object> args = new ArrayList<>(List.of(TrashState.DELETED.code(), TrashState.REMOVED.code(),
				Folder.TYPE_ALIAS, tenantId, store, TrashState.DELETED.code(), PersistentObject.DELETED_CODE_DEFAULT,
				TrashState.REMOVED.code(), PersistentObject.DELETED_CODE_STRONG));
		if (itemId != null)
			args.add(itemId);
		return jdbc.query("""
				select t.hd_id, t.hd_objectid, t.hd_name, m.hd_state,
				       (select count(*) from hd_trash_member b join ld_folder bf on bf.ld_id = b.hd_objectid
				         where b.hd_trashid = t.hd_id and b.hd_objecttype = 'F' and b.hd_objectid <> t.hd_objectid
				           and b.hd_state in (?, ?) and bf.ld_foldref is null
				           and bf.ld_type <> ?),
				       t.hd_deletedat, m.hd_removedat, u.ld_id, u.ld_username, u.ld_firstname, u.ld_name
				  from hd_trash t
				  join hd_trash_member m on m.hd_trashid = t.hd_id and m.hd_objecttype = 'F'
				   and m.hd_objectid = t.hd_objectid
				  join ld_folder f on f.ld_id = t.hd_objectid
				  left join ld_user u on u.ld_id = t.hd_deletedby and u.ld_deleted = 0
				 where t.hd_tenantid = ? and t.hd_kind = 'folder' and f.ld_parentid = ?
				   and ((m.hd_state = ? and f.ld_deleted = ?)
				        or (m.hd_state = ? and f.ld_deleted = ?))"""
				+ (itemId != null ? " and t.hd_id = ?" : "") + """

				 order by t.hd_deletedat desc, t.hd_id desc""", this::row, args.toArray());
	}

	private DeletedTemplate row(ResultSet rs, int n) throws SQLException {
		long userId = rs.getLong(8);
		PersonRef by = rs.wasNull() ? null
				: new PersonRef(userId, rs.getString(9), PersonNames.of(rs.getString(10), rs.getString(11),
						rs.getString(9)));
		Timestamp removed = rs.getTimestamp(7);
		return new DeletedTemplate(rs.getLong(1), rs.getLong(2), rs.getString(3), TrashState.of(rs.getString(4)),
				rs.getInt(5), rs.getTimestamp(6).toInstant(), by, removed != null ? removed.toInstant() : null);
	}
}
