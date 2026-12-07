// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.util;

import javax.sql.DataSource;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.logicaldoc.core.PersistenceException;
import com.logicaldoc.core.document.DocumentHistory;
import com.logicaldoc.core.document.DocumentHistoryDAO;
import com.logicaldoc.healdan.HealdanConstants;
import com.logicaldoc.util.spring.Context;

/**
 * Stores the history entries that record a removed link, and marks them as such in {@code hd_link_removal}. CE has no
 * link event, so the entry is {@code event.changed} with a comment ({@link HealdanConstants#LINK_REMOVED}); but CE's
 * routes (its REST {@code update}, the Classic Interface's save) store {@code event.changed} with a comment a person
 * types, so the comment alone can't say what the entry is. The mark can: only this class writes it. The Audit Trail
 * reads it, and the change feeds leave the marked entries out ({@link HealdanConstants#NOT_LINK_REMOVED}).
 */
public final class LinkRemovals {

	private LinkRemovals() {
	}

	/**
	 * Stores the entry and its mark in one transaction of their own. CE stores no entry while the history, or its
	 * event, is turned off; nothing is marked then.
	 *
	 * @param history the entry, {@code event.changed}, with its comment
	 * @throws IllegalStateException inside a transaction; or wrapping CE's failure to store it
	 */
	public static void record(DocumentHistory history) {
		if (TransactionSynchronizationManager.isActualTransactionActive())
			throw new IllegalStateException("A removed link is recorded outside any transaction, after the removal");
		JdbcTemplate jdbc = new JdbcTemplate(Context.get(DataSource.class));
		new TransactionTemplate(Context.get(PlatformTransactionManager.class)).executeWithoutResult(status -> {
			try {
				DocumentHistoryDAO.get().store(history);
			} catch (PersistenceException e) {
				throw new IllegalStateException(e.getMessage(), e);
			}
			if (history.getId() != 0L)
				jdbc.update("insert into hd_link_removal (hd_historyid) values (?)", history.getId());
		});
	}
}
