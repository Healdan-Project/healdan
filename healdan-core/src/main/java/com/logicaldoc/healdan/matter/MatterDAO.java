// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.matter;

import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Set;

import com.logicaldoc.core.PersistenceException;
import com.logicaldoc.core.PersistentObjectDAO;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.util.spring.Context;

/**
 * DAO of the matters. Lookups go to the database, never to Solr.
 */
public interface MatterDAO extends PersistentObjectDAO<Matter> {

	/**
	 * @return the DAO in the application context
	 */
	public static MatterDAO get() {
		return Context.get(MatterDAO.class);
	}

	/**
	 * @param folderId the id of the workspace folder
	 * @return the matter, or null if that folder is not a matter's workspace
	 * @throws PersistenceException error at data layer
	 */
	public Matter findByFolderId(long folderId) throws PersistenceException;

	/**
	 * {@link #findByFolderId(long)} for many folders, in a few queries
	 *
	 * @param folderIds the ids of workspace folders
	 * @return the live matter of each folder that is a matter's workspace, by
	 *         the folder's id; of two matters of one folder, the lower id
	 * @throws PersistenceException error at data layer
	 */
	public Map<Long, Matter> findByFolderIds(Collection<Long> folderIds) throws PersistenceException;

	/**
	 * @param clientId the id of the client
	 * @param number the matter number
	 * @return the matter, or null if there is none
	 * @throws PersistenceException error at data layer
	 */
	public Matter findByClientAndNumber(long clientId, long number) throws PersistenceException;

	/**
	 * @param number the matter number
	 * @return the matters of every client that have this number
	 * @throws PersistenceException error at data layer
	 */
	public List<Matter> findByNumber(long number) throws PersistenceException;

	/**
	 * @param clientId the id of the client, or null for the whole install
	 * @return the highest matter number, deleted matters included, or 0 when
	 *         there are none
	 * @throws PersistenceException error at data layer
	 */
	public long maxNumber(Long clientId) throws PersistenceException;

	/**
	 * @return the matters that are not deleted and whose workspace folder
	 *         exists and is not deleted
	 * @throws PersistenceException error at data layer
	 */
	public List<Matter> findLive() throws PersistenceException;

	/**
	 * @param clientIds clients' ids
	 * @param numbers matter numbers
	 * @return the matters of those clients that have one of those numbers and
	 *         whose own folders aren't deleted, in no particular order
	 * @throws PersistenceException error at data layer
	 */
	public List<Matter> findLiveByClientsAndNumbers(Collection<Long> clientIds, Collection<Long> numbers)
			throws PersistenceException;

	/**
	 * @param clientIds clients' ids
	 * @param user who reads, with its groups
	 * @return those of the clients with a matter whose own folder isn't deleted
	 *         and the user may read, as {@code FolderDAO.isReadAllowed} decides
	 * @throws PersistenceException error at data layer
	 */
	public Set<Long> findClientsWithReadableMatter(Collection<Long> clientIds, User user)
			throws PersistenceException;

	/**
	 * @param clientId the id of a client
	 * @param user who reads, with its groups and its tenant
	 * @param offset how many matters to skip
	 * @param limit the most matters to return
	 * @return the client's live matters (matter, client and workspace folder
	 *         not deleted) in the user's tenant whose workspace the user may
	 *         read, as {@code FolderDAO.isReadAllowed} decides, by matter number
	 * @throws PersistenceException error at data layer
	 */
	public List<Matter> findReadableByClient(long clientId, User user, int offset, int limit)
			throws PersistenceException;

	/**
	 * @param clientId the id of a client
	 * @param user who reads, with its groups and its tenant
	 * @return how many matters {@link #findReadableByClient} finds in all
	 * @throws PersistenceException error at data layer
	 */
	public long countReadableByClient(long clientId, User user) throws PersistenceException;

	/**
	 * @param storeId the id of a Store
	 * @param offset how many matters to skip
	 * @param limit the most matters to return
	 * @return the live matters (matter and workspace folder not deleted) whose
	 *         workspace is directly in the Store, by client number, then matter
	 *         number
	 * @throws PersistenceException error at data layer
	 */
	public List<Matter> findByStore(long storeId, int offset, int limit) throws PersistenceException;

	/**
	 * @param storeId the id of a Store
	 * @return how many matters {@link #findByStore} finds in all
	 * @throws PersistenceException error at data layer
	 */
	public long countByStore(long storeId) throws PersistenceException;
}
