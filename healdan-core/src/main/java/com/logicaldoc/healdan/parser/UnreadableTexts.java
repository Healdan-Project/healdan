// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.parser;

import java.sql.Timestamp;
import java.time.Instant;

import javax.sql.DataSource;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import com.logicaldoc.healdan.util.Savepoints;
import com.logicaldoc.healdan.util.StorableText;
import com.logicaldoc.util.spring.Context;

/**
 * The record of documents whose text couldn't be read (issue #336), in {@code hd_unreadable_text} (V15): a row per
 * document, with the file version a reader failed on, why and when. Healdan's readers write it ({@link TextReads}): a
 * failure on a document's current file version puts its row, and a read of that version that succeeds takes it out.
 * The Search Index lists a row only while its document is live, indexed and still at the version that failed, so a
 * new version, a document waiting to be indexed again and one in the Trash drop out of the list by themselves; the
 * Trash's destroy deletes the row.
 * <p>
 * It works through a {@code JdbcTemplate} on the shared {@code DataSource}, so a read on the thread of a transaction
 * joins it, inside a savepoint ({@link Savepoints}), as a reader's failure mustn't fail CE's save; a reader on CE's
 * own parsing thread, as with the default {@code parser.timeout}, commits each statement on its own. Each statement
 * fails nowhere on a row another put meanwhile: the put says {@code on conflict (hd_docid)}.
 */
@Component
public class UnreadableTexts {

	/** The longest reason kept */
	public static final int MAX_REASON = 1000;

	private final JdbcTemplate jdbc;

	@Autowired
	public UnreadableTexts(DataSource dataSource) {
		this.jdbc = new JdbcTemplate(dataSource);
	}

	/**
	 * @return the bean; null while there is no application context, as for a reader used on its own
	 */
	public static UnreadableTexts find() {
		Context context = Context.get();
		if (context == null || !context.isInitialized())
			return null;
		return Context.get(UnreadableTexts.class);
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
	public void failed(long docId, long tenantId, String fileVersion, String reason, Instant when) {
		String kept = StorableText.cut(StorableText.clean(reason == null || reason.isBlank() ? "" : reason.strip()),
				MAX_REASON);
		Savepoints.run(jdbc, () -> jdbc.update("""
				insert into hd_unreadable_text (hd_docid, hd_tenantid, hd_fileversion, hd_reason, hd_seen)
				values (?, ?, ?, ?, ?)
				on conflict (hd_docid) do update set hd_tenantid = excluded.hd_tenantid,
				  hd_fileversion = excluded.hd_fileversion, hd_reason = excluded.hd_reason, hd_seen = excluded.hd_seen""",
				docId, tenantId, fileVersion == null ? "" : fileVersion, kept, Timestamp.from(when)));
	}

	/**
	 * A document's current file version was read: its row goes, whatever version it was of
	 *
	 * @param docId the document
	 */
	public void read(long docId) {
		Savepoints.run(jdbc, () -> jdbc.update("delete from hd_unreadable_text where hd_docid = ?", docId));
	}
}
