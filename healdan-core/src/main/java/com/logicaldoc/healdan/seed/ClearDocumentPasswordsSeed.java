// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.seed;

import java.util.ArrayList;
import java.util.List;

import javax.sql.DataSource;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.logicaldoc.core.PersistenceException;
import com.logicaldoc.core.document.Document;
import com.logicaldoc.core.document.DocumentDAO;
import com.logicaldoc.core.document.DocumentEvent;
import com.logicaldoc.core.document.DocumentHistory;
import com.logicaldoc.core.document.DocumentHistoryDAO;
import com.logicaldoc.core.folder.FolderDAO;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.healdan.util.CacheEvictor;
import com.logicaldoc.util.spring.Context;

/**
 * Takes the password off every document that has one (issue #390). Healdan has refused new document passwords on every
 * route since {@code DocumentPasswordListener}, and the User app, the Healdan Helper and the API never open a protected
 * document, so one protected before could only be opened, or have its password taken off, in the Classic Interface,
 * which is leaving. After this step no document has a password.
 * <p>
 * The passwords go with JDBC, the documents' and their versions', so that nothing a listener or a hook checks (a
 * check-out, a record, a matter that is closed) can fail the start, and so that a document in the Trash comes back
 * without one too. Each live document gets an entry in its history, the event CE's own Unset password stores
 * ({@code event.password.unprotected}) under the system user, which the Audit Trail shows. The entry isn't activity:
 * it's stored without notifying, and it isn't one of the events the change feeds read.
 */
@Component
public class ClearDocumentPasswordsSeed implements SeedStep {

	/** The history entry's comment */
	static final String COMMENT = "Healdan no longer protects documents with a password";

	private static final String HAS_PASSWORD = "ld_password is not null and ld_password <> ''";

	@Override
	public String name() {
		return "clear-document-passwords";
	}

	@Override
	public void run() throws Exception {
		JdbcTemplate jdbc = new JdbcTemplate(Context.get(DataSource.class));
		CacheEvictor evictor = CacheEvictor.get();
		List<Long> documents = new ArrayList<>();
		List<Long> versions = new ArrayList<>();
		try {
			new TransactionTemplate(Context.get(PlatformTransactionManager.class)).executeWithoutResult(status -> {
				documents.addAll(jdbc.queryForList(
						"select ld_id from ld_document where " + HAS_PASSWORD + " order by ld_id", Long.class));
				versions.addAll(
						jdbc.queryForList("select ld_id from ld_version where " + HAS_PASSWORD, Long.class));

				// An empty password protects nothing, and goes too, with no history entry
				jdbc.update("update ld_document set ld_password = null where ld_password is not null");
				jdbc.update("update ld_version set ld_password = null where ld_password is not null");
				// Now, so that the history entries below read the documents as they are now
				evictor.evictDocuments(documents);
				evictor.evictVersions(versions);

				try {
					for (long id : documents)
						record(id);
				} catch (PersistenceException e) {
					throw new IllegalStateException(e.getMessage(), e);
				}
			});
		} finally {
			/*
			 * And once the transaction has ended, however it ended: the cache isn't transactional, so a row another
			 * thread loaded before the commit would keep its password there, and a store of it would put it back
			 */
			evictor.evictDocuments(documents);
			evictor.evictVersions(versions);
		}
	}

	private static void record(long docId) throws PersistenceException {
		// Null for a deleted document, which has no history to show
		Document document = DocumentDAO.get().findById(docId);
		if (document == null)
			return;
		DocumentHistory history = new DocumentHistory();
		history.setDocument(document);
		history.setPath(FolderDAO.get().computePathExtended(document.getFolder().getId()));
		history.setTenantId(document.getTenantId());
		history.setUserId(User.USERID_SYSTEM);
		history.setUserLogin("_system");
		history.setUsername("System");
		history.setEvent(DocumentEvent.PASSWORD_UNPROTECTED);
		history.setComment(COMMENT);
		history.setNotifyEvent(false);
		DocumentHistoryDAO.get().store(history);
	}
}
