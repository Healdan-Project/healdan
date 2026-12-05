// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.parser;

import java.sql.Timestamp;
import java.util.Objects;

import javax.sql.DataSource;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.DisposableBean;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import com.logicaldoc.healdan.util.Savepoints;
import com.logicaldoc.healdan.util.StorableText;
import com.logicaldoc.healdan.util.StorageUnreachableException;

/**
 * The record of documents whose text couldn't be read (issue #336), in {@code hd_unreadable_text} (V15): a row per
 * document, with the file version a reader failed on, why and when. It's written only once a document's index has
 * taken its text ({@link #indexed}), from what Healdan's readers noted ({@link TextReads}): a failure puts the row, and
 * any other index of that file version takes it out, whatever read the file, or none did, as for a document indexed by
 * its properties alone. The Search Index lists a row only while its document is live, indexed and still at the
 * version that failed, so a new version, a document waiting to be indexed again and one in the Trash drop out of the
 * list by themselves; the Trash's destroy deletes the row.
 * <p>
 * It works through a {@code JdbcTemplate} on the shared {@code DataSource}, so a write on the thread of a transaction,
 * as CE's index's store, joins it, inside a savepoint ({@link Savepoints}), as the record mustn't fail CE's save; with
 * no transaction each statement commits on its own. The put says {@code on conflict (hd_docid)}, so it fails nowhere
 * on a row another put meanwhile.
 * <p>
 * {@link #find()} never asks Spring for the bean: it's the bean once every singleton has been made, and null before,
 * as while Healdan's seeds index documents at a start.
 */
@Component
public class UnreadableTexts implements SmartInitializingSingleton, DisposableBean {

	private static final Logger log = LoggerFactory.getLogger(UnreadableTexts.class);

	/** The longest reason kept */
	public static final int MAX_REASON = 1000;

	private static volatile UnreadableTexts instance;

	private final JdbcTemplate jdbc;

	@Autowired
	public UnreadableTexts(DataSource dataSource) {
		this.jdbc = new JdbcTemplate(dataSource);
	}

	@Override
	public void afterSingletonsInstantiated() {
		instance = this;
	}

	@Override
	public void destroy() {
		if (instance == this)
			instance = null;
	}

	/**
	 * @return the bean once the application context has made every singleton; null before, and without one
	 */
	public static UnreadableTexts find() {
		return instance;
	}

	/**
	 * A document's file version couldn't be read whole: the storage that keeps its file couldn't be reached partway
	 * through, as Healdan's reader noted, which CE's reader thread doesn't pass on. The note is taken.
	 *
	 * @param docId the document
	 * @param fileVersion the file version read
	 * @return the outage; null when the reader noted none
	 */
	public static StorageUnreachableException outage(long docId, String fileVersion) {
		TextReads.Outcome read = TextReads.take(docId, fileVersion);
		return read != null ? read.outage() : null;
	}

	/**
	 * A document's file version wasn't indexed: what its reader noted is dropped, and its row stays as it was.
	 *
	 * @param docId the document
	 * @param fileVersion the file version read
	 */
	public static void notIndexed(long docId, String fileVersion) {
		TextReads.drop(docId, fileVersion);
	}

	/**
	 * A document's file version is indexed with no file read, as by its properties alone: a note left of an earlier
	 * read of it, which no index took, is dropped, so it isn't taken for this index's.
	 *
	 * @param docId the document
	 * @param fileVersion the file version
	 */
	public static void noFileRead(long docId, String fileVersion) {
		TextReads.drop(docId, fileVersion);
	}

	/**
	 * A document's file version was indexed, its text taken by the index: what its reader noted is taken and
	 * recorded. Never throws: a record that can't be written is a warn by the document's id and the exception's class.
	 *
	 * @param docId the document
	 * @param tenantId its tenant
	 * @param fileVersion the file version indexed
	 * @param readFailed whether a reader failed on it, as one of CE's would, which with no note of Healdan's leaves
	 *        the row as it was
	 */
	public static void indexed(long docId, long tenantId, String fileVersion, boolean readFailed) {
		TextReads.Outcome read = TextReads.take(docId, fileVersion);
		// An outage was no read, nor one that hasn't ended, as after CE's timeout; a failure of another reader says
		// nothing new
		if (read != null && (read.outage() != null || read.pending()) || read == null && readFailed)
			return;
		UnreadableTexts texts = find();
		if (texts == null)
			return;
		try {
			if (read != null && read.unreadable())
				texts.failed(docId, tenantId, fileVersion, read.reason(), read.when());
			else
				texts.read(docId, fileVersion);
		} catch (VirtualMachineError e) {
			throw e;
		} catch (Throwable e) {
			log.warn("Couldn't record whether document {}'s text could be read: {}", docId, e.getClass().getName());
		}
	}

	/**
	 * Records that a document's text couldn't be read, in place of any row it had.
	 *
	 * @param docId the document
	 * @param tenantId its tenant
	 * @param fileVersion the file version that couldn't be read
	 * @param reason why, as the reader said; cut to {@value #MAX_REASON} characters
	 * @param when when
	 */
	public void failed(long docId, long tenantId, String fileVersion, String reason, java.time.Instant when) {
		String kept = StorableText.cut(StorableText.clean(reason == null || reason.isBlank() ? "" : reason.strip()),
				MAX_REASON);
		Savepoints.run(jdbc, () -> jdbc.update("""
				insert into hd_unreadable_text (hd_docid, hd_tenantid, hd_fileversion, hd_reason, hd_seen)
				values (?, ?, ?, ?, ?)
				on conflict (hd_docid) do update set hd_tenantid = excluded.hd_tenantid,
				  hd_fileversion = excluded.hd_fileversion, hd_reason = excluded.hd_reason, hd_seen = excluded.hd_seen""",
				docId, tenantId, Objects.toString(fileVersion, ""), kept, Timestamp.from(when)));
	}

	/**
	 * A document's file version was indexed with its text read: its row for that version goes, and a row for another
	 * version stays, as a read that began before a newer version failed mustn't take that failure out
	 *
	 * @param docId the document
	 * @param fileVersion the file version read
	 */
	public void read(long docId, String fileVersion) {
		Savepoints.run(jdbc, () -> jdbc.update("delete from hd_unreadable_text where hd_docid = ? and hd_fileversion = ?",
				docId, Objects.toString(fileVersion, "")));
	}
}
