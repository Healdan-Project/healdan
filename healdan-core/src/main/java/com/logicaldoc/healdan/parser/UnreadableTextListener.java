// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.parser;

import java.util.Map;

import com.logicaldoc.core.document.Document;
import com.logicaldoc.core.document.DocumentEvent;
import com.logicaldoc.core.document.DocumentHistory;
import com.logicaldoc.core.document.DocumentListener;
import com.logicaldoc.core.document.IndexingStatus;

/**
 * Records whether a document's text could be read once CE's own index has taken it (issue #336): CE's index, given a
 * history as its Indexer gives one, stores the document {@code INDEXED} with the {@code event.indexed} event only after
 * the index took the text, so this store is when {@link UnreadableTexts#indexed} records what Healdan's reader noted,
 * or takes the row out for a file version read by another reader or by none. An index given no history, as
 * {@code DocumentIndexing}'s, records for itself. It never refuses a save: {@link UnreadableTexts#indexed} never
 * throws. CE creates it by reflection, hence the public no-arg constructor.
 */
public class UnreadableTextListener implements DocumentListener {

	public UnreadableTextListener() {
		// Instantiated by CE
	}

	@Override
	public void afterStore(Document document, DocumentHistory transaction, Map<String, Object> dictionary) {
		if (document == null || transaction == null || document.getId() == 0
				|| !DocumentEvent.INDEXED.toKey().equals(transaction.getEvent())
				|| document.getIndexed() != IndexingStatus.INDEXED)
			return;
		// CE's index keeps the status before as the reason: one indexed by its properties alone had no file read
		if (Integer.toString(IndexingStatus.TO_INDEX_METADATA.ordinal()).equals(transaction.getReason()))
			UnreadableTexts.noFileRead(document.getId(), document.getFileVersion());
		UnreadableTexts.indexed(document.getId(), document.getTenantId(), document.getFileVersion(), false);
	}

	@Override
	public void beforeStore(Document document, DocumentHistory transaction, Map<String, Object> dictionary) {
		// Nothing before
	}

	@Override
	public void afterFileStore(Document document, DocumentHistory transaction, Map<String, Object> dictionary) {
		// Nothing for a new file: its index reads it
	}

	@Override
	public void beforeCheckin(Document document, DocumentHistory transaction, Map<String, Object> dictionary) {
		// Nothing before
	}

	@Override
	public void afterCheckin(Document document, DocumentHistory transaction, Map<String, Object> dictionary) {
		// Nothing for a new file: its index reads it
	}

	@Override
	public void afterSaveHistory(Document document, DocumentHistory event, Map<String, Object> dictionary) {
		// The store is enough
	}
}
