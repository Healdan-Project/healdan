// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.matter;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

import javax.sql.DataSource;

import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import com.logicaldoc.core.PersistenceException;
import com.logicaldoc.core.folder.Folder;
import com.logicaldoc.core.folder.FolderDAO;
import com.logicaldoc.healdan.HealdanConstants;
import com.logicaldoc.healdan.matter.FolderPosition.Kind;
import com.logicaldoc.healdan.setting.HealdanSettings;
import com.logicaldoc.util.spring.Context;

/**
 * Tells where a folder sits: in a Store, in a matter, in the templates, or
 * elsewhere.
 * <p>
 * It looks at the structure alone. A live folder directly under a Store is a
 * matter's workspace whether or not its {@code hd_matter} row exists, because
 * a matter's workspace and its folders are created before the row is inserted
 * and listeners must still classify them. The parents are walked by id, never
 * through {@code ld_path}.
 * <p>
 * The listeners of one store each ask where the same folders sit. Inside
 * {@link #remember(Map)} the answers are kept in the store's dictionary and
 * reused: nothing moves a folder while the listeners check a store.
 */
@Component
public class MatterLocator {

	/** Key in a listener dictionary of the positions found for that store */
	private static final String POSITIONS = MatterLocator.class.getName() + ".positions";

	/** The positions kept for the store whose listener is running, null outside one */
	private static final ThreadLocal<Map<String, FolderPosition>> REMEMBERED = new ThreadLocal<>();

	/**
	 * Ends what {@link MatterLocator#remember(Map)} started
	 */
	public interface Remembering extends AutoCloseable {
		@Override
		void close();
	}

	/**
	 * @return the locator bean
	 */
	public static MatterLocator get() {
		return Context.get(MatterLocator.class);
	}

	/**
	 * Until the result is closed, keeps the positions found in the dictionary of
	 * the store being checked, and reuses those that the store's earlier
	 * listeners found. For a listener's {@code beforeStore} only: once the
	 * store is saved, folders may sit elsewhere.
	 *
	 * @param dictionary the dictionary CE passes the listeners of one store
	 * @return closes it, restoring what an enclosing listener call kept
	 */
	public static Remembering remember(Map<String, Object> dictionary) {
		@SuppressWarnings("unchecked")
		Map<String, FolderPosition> positions = (Map<String, FolderPosition>) dictionary.computeIfAbsent(POSITIONS,
				key -> new HashMap<String, FolderPosition>());
		Map<String, FolderPosition> enclosing = REMEMBERED.get();
		REMEMBERED.set(positions);
		return () -> {
			if (enclosing != null)
				REMEMBERED.set(enclosing);
			else
				REMEMBERED.remove();
		};
	}

	/**
	 * @param folderId the id of the folder
	 * @return where the folder sits; OUTSIDE if it doesn't exist or is deleted
	 * @throws PersistenceException error at data layer
	 */
	public FolderPosition locate(long folderId) throws PersistenceException {
		return locate(FolderDAO.get().findById(folderId));
	}

	/**
	 * @param folder the folder
	 * @return where the folder sits; OUTSIDE if it is null
	 * @throws PersistenceException error at data layer
	 */
	public FolderPosition locate(Folder folder) throws PersistenceException {
		if (folder == null)
			return position(Kind.OUTSIDE, null, null, null, -1, false);

		boolean search = folder.getType() == HealdanConstants.FOLDER_TYPE_SEARCH;
		if (folder.getId() == Folder.ROOTID || folder.getId() == folder.getParentId())
			return position(Kind.ROOT, null, null, null, -1, search);

		// A top-level folder's own type tells a Store, so it is part of the key
		Map<String, FolderPosition> remembered = folder.getId() != 0L ? REMEMBERED.get() : null;
		String key = folder.getId() + ":" + folder.getType();
		FolderPosition known = remembered != null ? remembered.get(key) : null;
		if (known != null)
			return known;

		FolderPosition position = walk(folder, search);
		if (remembered != null)
			remembered.put(key, position);
		return position;
	}

	private FolderPosition walk(Folder folder, boolean search) throws PersistenceException {
		// Root first; the folder itself last
		List<Link> chain = new ArrayList<>();
		for (Folder parent : FolderDAO.get().findParents(folder.getId()))
			chain.add(new Link(parent.getId(), parent.getType()));
		chain.add(new Link(folder.getId(), folder.getType()));
		return classify(chain, search, HealdanSettings.get().templatesStoreId(),
				workspaceId -> MatterDAO.get().findByFolderId(workspaceId));
	}

	/** A folder of a chain: its id and its type */
	private record Link(long id, int type) {
	}

	/** The matter of a workspace folder, or null */
	@FunctionalInterface
	private interface Matters {
		Matter of(long workspaceId) throws PersistenceException;
	}

	/**
	 * @param chain the folder's live parents, root first, then the folder
	 * @param templatesStoreId the Templates Store's id, or null; read once by
	 *        the caller, as it is a query of its own
	 * @return where the folder sits, by the chain's ids and types
	 */
	private static FolderPosition classify(List<Link> chain, boolean search, Long templatesStoreId,
			Matters matters) throws PersistenceException {
		if (chain.size() < 2 || chain.get(0).id() != Folder.ROOTID)
			return position(Kind.OUTSIDE, null, null, null, -1, search);

		Link top = chain.get(1);
		if (top.id() == Folder.DEFAULTWORKSPACEID)
			return position(chain.size() == 2 ? Kind.DEFAULT_WORKSPACE : Kind.OUTSIDE, null, null, null, -1, search);

		if (Long.valueOf(top.id()).equals(templatesStoreId))
			return position(chain.size() == 2 ? Kind.TEMPLATES_STORE : Kind.IN_TEMPLATES, null, null, null, -1,
					search);

		// Only a workspace directly under the root is a Store
		if (top.type() != Folder.TYPE_WORKSPACE)
			return position(Kind.OUTSIDE, null, null, null, -1, search);

		if (chain.size() == 2)
			return position(Kind.STORE, top.id(), null, null, -1, search);

		long workspaceId = chain.get(2).id();
		Matter matter = matters.of(workspaceId);
		return position(chain.size() == 3 ? Kind.MATTER_WORKSPACE : Kind.IN_MATTER, top.id(), matter, workspaceId,
				chain.size() - 3, search);
	}

	/**
	 * Where a folder sits, as {@link MatterLocator#locateAll} finds it
	 *
	 * @param position where the folder sits
	 * @param parentIds the ids of its live parents, root first, as CE's
	 *        {@code FolderDAO.findParents} gives them; empty for the root
	 */
	public record Located(FolderPosition position, List<Long> parentIds) {

		/**
		 * @param folderId a folder's id
		 * @return whether that folder is one of the parents, as CE's
		 *         {@code FolderDAO.isInPath} answers
		 */
		public boolean isInside(long folderId) {
			return parentIds.contains(folderId);
		}
	}

	/** Ids per query, to stay under the databases' limits on a list */
	private static final int CHUNK = 500;

	/**
	 * The live folders of a chunk of ids and all their live parents, walked up
	 * by id in one query. The walk stops at the root, at a folder that is its
	 * own parent and at a parent that is deleted or missing, as CE's
	 * {@code findParents} does.
	 */
	private static final String UP = """
			with recursive up (ld_id, ld_parentid, ld_type) as (
			    select ld_id, ld_parentid, ld_type
			      from ld_folder
			     where ld_id in (:ids)
			       and ld_deleted = 0
			  union
			    select f.ld_id, f.ld_parentid, f.ld_type
			      from up
			      join ld_folder f on f.ld_id = up.ld_parentid
			     where up.ld_id <> up.ld_parentid
			       and up.ld_id <> :root
			       and f.ld_deleted = 0
			)
			select ld_id, ld_parentid, ld_type from up
			""";

	/**
	 * {@link #locate(long)} for many folders, such as a search's hits, in a
	 * query per {@value #CHUNK} ids and their matters in a few more. Nothing is
	 * kept between calls, nor taken from {@link #remember(Map)}.
	 *
	 * @param folderIds the folders' ids
	 * @return where each live folder sits, by its id, with its parents; a
	 *         folder that doesn't exist or is deleted has no entry
	 * @throws PersistenceException error at data layer
	 */
	public Map<Long, Located> locateAll(Collection<Long> folderIds) throws PersistenceException {
		List<Long> ids = new ArrayList<>(new LinkedHashSet<>(folderIds));
		// Each row's parent and type, by id
		Map<Long, long[]> rows = new HashMap<>();
		NamedParameterJdbcTemplate jdbc = new NamedParameterJdbcTemplate(Context.get(DataSource.class));
		for (int from = 0; from < ids.size(); from += CHUNK)
			jdbc.query(UP, Map.of("ids", ids.subList(from, Math.min(from + CHUNK, ids.size())), "root",
					Folder.ROOTID), rs -> {
						rows.put(rs.getLong(1), new long[] { rs.getLong(2), rs.getInt(3) });
					});

		Map<Long, List<Link>> chains = new LinkedHashMap<>();
		Set<Long> workspaceIds = new HashSet<>();
		for (long id : ids) {
			long[] row = rows.get(id);
			if (row == null)
				continue;
			List<Link> chain = new ArrayList<>();
			chain.add(new Link(id, (int) row[1]));
			// As findParents: up to the root, or a folder that is its own parent; at most every row, if they loop
			long current = id;
			for (int step = 0; step <= rows.size(); step++) {
				long parentId = rows.get(current)[0];
				long[] parent = rows.get(parentId);
				if (current == Folder.ROOTID || current == parentId || parent == null)
					break;
				chain.add(0, new Link(parentId, (int) parent[1]));
				current = parentId;
			}
			chains.put(id, chain);
			if (chain.size() > 2)
				workspaceIds.add(chain.get(2).id());
		}

		Map<Long, Matter> matters = MatterDAO.get().findByFolderIds(workspaceIds);
		// Once for every folder, not once each
		Long templatesStoreId = HealdanSettings.get().templatesStoreId();
		Map<Long, Located> located = new HashMap<>();
		for (Map.Entry<Long, List<Link>> entry : chains.entrySet()) {
			List<Link> chain = entry.getValue();
			Link folder = chain.get(chain.size() - 1);
			boolean search = folder.type() == HealdanConstants.FOLDER_TYPE_SEARCH;
			long parentId = rows.get(folder.id())[0];
			FolderPosition position = folder.id() == Folder.ROOTID || folder.id() == parentId
					? position(Kind.ROOT, null, null, null, -1, search)
					: classify(chain, search, templatesStoreId, matters::get);
			located.put(folder.id(),
					new Located(position, chain.subList(0, chain.size() - 1).stream().map(Link::id).toList()));
		}
		return located;
	}

	private static FolderPosition position(Kind kind, Long storeId, Matter matter, Long workspaceId, int depth,
			boolean search) {
		return new FolderPosition(kind, storeId, matter, workspaceId, depth, search);
	}
}
