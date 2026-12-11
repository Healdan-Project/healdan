// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.settings;

import java.util.List;

/**
 * The folder Settings &gt; Email keeps a copy of each email sent in (issue #373), as it is now: the contract's
 * {@code SentEmailFolder}.
 *
 * @param id the folder's id, as stored in {@code smtp.save.folderId}
 * @param name its name; empty when it no longer exists
 * @param state {@link SentEmailCopies#READY}, {@link SentEmailCopies#DELETED}, {@link SentEmailCopies#MISSING} or
 *        {@link SentEmailCopies#MISPLACED}
 * @param path the folders it's in below its matter's own folder, then its own name, joined by
 *        {@link SentEmailCopies#PATH_JOIN}; its name alone outside a matter, and empty when it no longer exists
 * @param matter the matter it's in; null outside a matter, in the Trash or gone
 * @param readers the groups and people with Read on it, groups first, each by name; empty unless it's ready in a
 *        matter that has its row
 */
public record SentEmailFolder(long id, String name, String state, String path, Matter matter,
		List<Reader> readers) {

	public SentEmailFolder {
		readers = List.copyOf(readers);
	}

	/**
	 * The matter the folder is in: the contract's {@code SentEmailMatter}
	 *
	 * @param id the matter's id, not its folder's
	 * @param number its number with its client's, as {@code 1001.1}
	 * @param name its own name
	 * @param client its client's name
	 * @param folderId its own folder, the top of its workspace
	 */
	public record Matter(long id, String number, String name, String client, long folderId) {
	}

	/**
	 * A group or a person who can open the copies: the contract's {@code SentEmailReader}
	 *
	 * @param name the group's name, or the person's full name
	 * @param person whether it's a person rather than a group
	 */
	public record Reader(String name, boolean person) {
	}
}
