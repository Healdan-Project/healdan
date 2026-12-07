// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;

import javax.sql.DataSource;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.PessimisticLockingFailureException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.logicaldoc.core.PersistenceException;
import com.logicaldoc.core.document.Document;
import com.logicaldoc.core.document.DocumentDAO;
import com.logicaldoc.core.document.DocumentLink;
import com.logicaldoc.core.document.DocumentLinkDAO;
import com.logicaldoc.healdan.util.CacheEvictor;
import com.logicaldoc.util.spring.Context;

/**
 * Makes and removes CE's links between two documents ({@code ld_link}; spec
 * section 6.1): a first document, a second and a type. Healdan makes two
 * types, {@value #ATTACHMENT} and {@value #COPY}; any other is shown as a
 * plain link.
 */
public final class DocumentLinks {

	private static final Logger log = LoggerFactory.getLogger(DocumentLinks.class);

	/** An email and an attachment filed with it ({@link EmailFiling}): the email first */
	public static final String ATTACHMENT = "attachment";

	/** A copy and the document it was copied from: the copy first */
	public static final String COPY = "copy";

	/** How many times {@link #remove} is tried when the database ends it for a lock */
	static final int REMOVE_TRIES = 2;

	/**
	 * For tests only: run inside {@link #remove}'s transaction, after the
	 * link's row is deleted and before the documents are recounted, so a
	 * test can end a try there as the database would; null otherwise
	 */
	static volatile Runnable afterLinkDeleted;

	/**
	 * For tests only: run in {@link #link} before CE's DAO is asked to store
	 * the link, so a test can make the link fail as CE would; null otherwise
	 */
	static volatile Runnable beforeLinkStored;

	/**
	 * For tests only: run in {@link #remove} after its commit, before the
	 * caches are emptied, so a test can make the eviction fail; null
	 * otherwise
	 */
	static volatile Runnable beforeEvicted;

	private DocumentLinks() {
	}

	/**
	 * Links two documents through CE's link DAO, which stores the link and
	 * then, in the same transaction, reads each of the two documents, counts
	 * its links and writes it. A write of either document by another thread
	 * in that moment, such as the Indexer saving a document it has just
	 * indexed, leaves CE's copy a record version behind: CE's DAO swallows
	 * the failure of its flush, and the transaction rolls back at the commit,
	 * the link with it, unseen and unlogged (CI, 2026-11-21, as
	 * {@link CheckoutResource#checkOut}). So the link is read back from the
	 * database, and while it isn't there CE is asked again, with a link of
	 * its own each time.
	 * <p>
	 * It is called outside any transaction: inside one, the read-back would
	 * count a row that isn't committed yet, in a transaction that may already
	 * be lost.
	 *
	 * @param first the first document, such as the email of an attachment
	 * @param second the second document, such as the attachment's
	 * @param type the link's type, such as {@value #ATTACHMENT}
	 * @return the link, stored
	 * @throws PersistenceException CE's failure; also when the link still
	 *         isn't stored after the last try
	 * @throws IllegalStateException inside a transaction
	 */
	public static DocumentLink link(Document first, Document second, String type) throws PersistenceException {
		if (TransactionSynchronizationManager.isActualTransactionActive())
			throw new IllegalStateException("A link is stored outside any transaction, so that it can be read back");
		for (int tries = 1;; tries++) {
			DocumentLink link = new DocumentLink();
			link.setType(type);
			link.setDocument1(first);
			link.setDocument2(DocumentDAO.get().findById(second.getId()));
			link.setTenantId(first.getTenantId());
			Runnable hook = beforeLinkStored;
			if (hook != null)
				hook.run();
			// A failure CE throws stands: the write it loses here, it loses in a flush, saying nothing
			DocumentLinkDAO.get().store(link);
			if (stored(link.getId()))
				return link;
			if (tries >= CheckoutResource.TRIES)
				throw new PersistenceException(
						"The %s link of document %d to document %d wasn't stored: other writes kept overtaking it"
								.formatted(type, second.getId(), first.getId()));
			log.info("Linking document {} to document {} again, as another write overtook the link in its flush",
					second.getId(), first.getId());
		}
	}

	/**
	 * Removes a link for good, and recounts both documents' links (spec
	 * section 6.2). CE's own delete ({@link #unlink}) only marks the row, and
	 * CE's unique key on the two documents and the type ({@code ak_link})
	 * still counts a marked row, so the same two documents could never be
	 * linked again with that type. So the row is deleted with JDBC, and each
	 * document's {@code ld_links} set to CE's own count of its links, in one
	 * transaction of its own, which a failure rolls back whole. Neither
	 * statement can break a key. Each document then leaves Hibernate's cache,
	 * as {@code ConversionPages} does after its JDBC write, and the link too.
	 * <p>
	 * Like the count CE's DAO writes, it can be undone by a save of a
	 * document loaded before it, such as the Indexer's: CE's count of links
	 * isn't kept exact, and nothing Healdan shows reads it.
	 * <p>
	 * It updates the two documents in id order, but CE's link DAO updates
	 * the first document and then the second, so a removal and a link of the
	 * same two documents made at once can each wait for the other's row.
	 * PostgreSQL then ends one of the two transactions, rolling it back whole
	 * ({@link PessimisticLockingFailureException}). When it ends this one, the
	 * removal is tried once more, from the start: the delete is idempotent, so
	 * a second try that finds the link already gone, as another caller removed
	 * it meanwhile, recounts nothing and returns false, as for a link already
	 * gone, so only the caller that removed it records it.
	 * A second failure is thrown. The database's lock timeout (55P03) is
	 * thrown at once: a lock held that long would most likely still be held,
	 * and a second wait would double the request's. As Spring translates
	 * PostgreSQL's errors here, by SQL state, it isn't a
	 * {@link PessimisticLockingFailureException} at all but an
	 * {@code UncategorizedSQLException}, which nothing here catches; it would
	 * be a {@link CannotAcquireLockException} only with Spring's translation
	 * by error codes, which a {@code sql-error-codes.xml} on the classpath
	 * turns on, so that is refused a second try too.
	 * <p>
	 * It is called outside any transaction, so the caches are emptied after
	 * the commit; a failure there is logged, as the removal stands and is
	 * still recorded. It records nothing: {@link LinkResource} records the
	 * removal in both documents' history once this returns true.
	 *
	 * @param linkId the link's id; one already gone is left so
	 * @return true if this call deleted the link's row while it was live;
	 *         false if it was already gone, or marked deleted by CE's delete
	 * @throws IllegalStateException inside a transaction
	 * @throws PessimisticLockingFailureException when PostgreSQL ended both
	 *         tries for a deadlock
	 * @throws org.springframework.dao.DataAccessException when it ended one
	 *         for its lock timeout, or for anything else
	 */
	public static boolean remove(long linkId) {
		if (TransactionSynchronizationManager.isActualTransactionActive())
			throw new IllegalStateException("A link is removed outside any transaction, so that it is committed");
		JdbcTemplate jdbc = new JdbcTemplate(Context.get(DataSource.class));
		TransactionTemplate transaction = new TransactionTemplate(Context.get(PlatformTransactionManager.class));
		Removed removed;
		for (int tries = 1;; tries++) {
			try {
				removed = transaction.execute(status -> removeRow(jdbc, linkId));
				break;
			} catch (PessimisticLockingFailureException e) {
				if (tries >= REMOVE_TRIES || e instanceof CannotAcquireLockException)
					throw e;
				log.info("Removing link {} again, as the database ended the first try for a deadlock: {}", linkId,
						e.getMessage());
			}
		}
		// The removal has committed: a cache that keeps an old copy is logged, and the removal still answered and
		// recorded
		List<Long> ends = removed.documents();
		try {
			Runnable hook = beforeEvicted;
			if (hook != null)
				hook.run();
			CacheEvictor.get().evictDocuments(ends);
			DocumentLinkDAO.get().evict(linkId);
		} catch (RuntimeException e) {
			log.warn("Link {} was removed, but documents {} or the link stayed in Hibernate's cache: {}", linkId,
					ends, e.getMessage(), e);
		}
		return removed.live();
	}

	/**
	 * What {@link #removeRow} deleted: the link's documents, in id order, none when the row was already gone; and
	 * whether the row was live, not one CE's delete ({@link #unlink}) had marked deleted
	 */
	private record Removed(List<Long> documents, boolean live) {
	}

	/**
	 * Deletes the link's row and recounts its two documents' links, inside
	 * the caller's transaction
	 *
	 * @return the ids of the link's documents, in id order, none when the
	 *         link was already gone, and whether its row was live
	 */
	private static Removed removeRow(JdbcTemplate jdbc, long linkId) {
		List<Long> documents = new ArrayList<>();
		boolean live = false;
		// A row CE's delete marked is deleted too, as ak_link still counts it, but it was gone already
		for (Map<String, Object> row : jdbc.queryForList(
				"delete from ld_link where ld_id = ? returning ld_docid1, ld_docid2, ld_deleted", linkId)) {
			live |= ((Number) row.get("ld_deleted")).intValue() == 0;
			for (String column : List.of("ld_docid1", "ld_docid2")) {
				Object docId = row.get(column);
				if (docId != null && !documents.contains(((Number) docId).longValue()))
					documents.add(((Number) docId).longValue());
			}
		}
		Collections.sort(documents);
		Runnable hook = afterLinkDeleted;
		if (hook != null)
			hook.run();
		for (long docId : documents)
			jdbc.update("update ld_document set ld_links = (select count(*) from ld_link where ld_deleted = 0 "
					+ "and (ld_docid1 = ? or ld_docid2 = ?)) where ld_id = ?", docId, docId, docId);
		return new Removed(documents, live);
	}

	/**
	 * Deletes a link through CE's link DAO, which only marks the row, then
	 * writes both documents' count of links in the delete's transaction, so
	 * the delete can be lost unseen as a link's store can ({@link #link}). A
	 * document deleted next takes its links with it, but nothing counts the
	 * other document's again, which would keep the count of a link it no
	 * longer has. So the row is read back, and while it's still there CE is
	 * asked again.
	 *
	 * @throws PersistenceException CE's failure; also when the link is still
	 *         there after the last try
	 */
	static void unlink(long linkId) throws PersistenceException {
		for (int tries = 1; tries <= CheckoutResource.TRIES; tries++) {
			DocumentLinkDAO.get().delete(linkId);
			if (!stored(linkId))
				return;
		}
		throw new PersistenceException("Link %d wasn't deleted: other writes kept overtaking it".formatted(linkId));
	}

	/**
	 * @return whether the link's row is in the database: asked of the table, in
	 *         a transaction of its own, since the entity CE's DAO was handed
	 *         has an id whether or not its transaction was kept
	 */
	private static boolean stored(long linkId) throws PersistenceException {
		return linkId != 0L && DocumentLinkDAO.get()
				.queryForLong("select count(*) from ld_link where ld_deleted = 0 and ld_id = " + linkId) > 0L;
	}
}
