// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.settings;

/**
 * Settings &gt; Indexing's values (Admin app Stage 2 spec section 7.8), as {@link IndexingSettingsService} reads and
 * saves them; each field's name is the one a refusal and the record use. Every key is LogicalDOC's, in
 * {@code context.properties}, and every reader of it reads it again at each use, so a save applies from the next file
 * indexed, with no restart.
 *
 * @param includes the file names indexed, as patterns ({@code *.pdf}, matched ignoring case), {@code , }-joined;
 *        empty for every file ({@code default.index.includes}, stored comma-joined)
 * @param excludes the file names never indexed, as patterns, {@code , }-joined; they win over {@code includes}
 *        ({@code default.index.excludes})
 * @param unreadable what happens to a document whose file's text can't be read: one of
 *        {@link IndexingSettingsService#RETRY}, {@link IndexingSettingsService#SKIP} or
 *        {@link IndexingSettingsService#PROPERTIES} ({@code default.index.ignorecontenterror} and
 *        {@code default.index.skiponerror})
 * @param timeoutSeconds how long the text of one file is read before LogicalDOC gives up, in seconds, at least 10;
 *        a read gives 0 where LogicalDOC is set to wait without limit, which a save refuses
 *        ({@code default.parser.timeout}, 120 when missing)
 * @param maxTextCharacters the most characters of one file's text the index keeps, 0 for all of it
 *        ({@code index.maxtext}, where the page's 0 is the key's -1)
 * @param threads how many files LogicalDOC's Indexer and Healdan's reindex read at once, 1 to 8
 *        ({@code threadpool.IndexerTask.max}; 1, the Indexer's, when missing)
 * @param threadsNeedRestart whether a change of {@code threads} waits for a restart: never, as both read it at each
 *        run; a save ignores it
 */
public record IndexingSettings(String includes, String excludes, String unreadable, int timeoutSeconds,
		int maxTextCharacters, int threads, boolean threadsNeedRestart) {
}
