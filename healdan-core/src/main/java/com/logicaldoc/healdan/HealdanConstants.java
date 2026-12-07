// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan;

import java.time.Duration;
import java.util.List;
import java.util.Set;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;

import com.logicaldoc.core.document.DocumentEvent;

/**
 * Names and codes shared by all the Healdan classes.
 */
public final class HealdanConstants {

	/** Folder type of a search folder */
	public static final int FOLDER_TYPE_SEARCH = 1001;

	/** Name of the CE template that carries the Healdan profile */
	public static final String PROFILE_TEMPLATE = "Healdan profile";

	/** Name of the store holding the templates */
	public static final String TEMPLATES_STORE_NAME = "Templates";

	/** Name of the group that contains all the users */
	public static final String EVERYONE_GROUP = "Everyone";

	/** Extensions of the files that are considered emails */
	public static final Set<String> EMAIL_EXTENSIONS = Set.of("eml", "msg");

	/**
	 * The document history events that count as a change (spec 5.4): created,
	 * new version or snapshot, properties edited, renamed and moved in. CE's
	 * last modified date isn't used, because check-outs and locks change it
	 * too.
	 */
	public static final Set<DocumentEvent> CHANGE_EVENTS = Set.of(DocumentEvent.STORED, DocumentEvent.CHECKEDIN,
			DocumentEvent.CHANGED, DocumentEvent.RENAMED, DocumentEvent.MOVED);

	/**
	 * The {@link #CHANGE_EVENTS} as CE stores them in the history, sorted. A
	 * feed that reads them leaves out a removed link's entry, an
	 * {@code event.changed} too, with {@link #NOT_LINK_REMOVED}.
	 */
	public static final List<String> CHANGE_EVENT_KEYS = CHANGE_EVENTS.stream().map(DocumentEvent::toKey).sorted()
			.toList();

	/**
	 * How the comment of a removed link's history entry starts, before the
	 * other document's doc # and name, as in {@code Removed the link to # 13,
	 * Contract.pdf}. CE's {@code DocumentEvent} has no link event, so the
	 * entry is {@code event.changed} with this comment, which the Audit Trail
	 * reads to show it as a link removed, and which the change feeds
	 * ({@link #NOT_LINK_REMOVED}) leave out, as a removal isn't a change to
	 * the document.
	 * <p>
	 * It is stored data: never reword it. Rows already stored carry it, and
	 * the Audit Trail and the change feeds recognise them by it alone.
	 */
	public static final String LINK_REMOVED = "Removed the link to ";

	/**
	 * The {@code like} pattern of a removed link's comment
	 * ({@link #LINK_REMOVED}), bound as {@code :linkRemoved} with
	 * {@link #NOT_LINK_REMOVED}
	 */
	public static final String LINK_REMOVED_LIKE = LINK_REMOVED + "%";

	/**
	 * The condition that leaves a removed link's history entry out of a feed
	 * of changes ({@link #CHANGE_EVENT_KEYS}): an {@code event.changed} entry
	 * whose comment starts with {@link #LINK_REMOVED}. Any other event keeps
	 * its comment, which a person may have typed, such as a check-in's. Its
	 * {@code %s} is the history's alias and its dot ({@code h.}, or nothing);
	 * {@link #bindNotLinkRemoved} binds its two parameters.
	 */
	public static final String NOT_LINK_REMOVED = "(%1$sld_event <> :changedEvent or %1$sld_comment is null"
			+ " or %1$sld_comment not like :linkRemoved)";

	/**
	 * Binds the parameters of {@link #NOT_LINK_REMOVED}: {@code :changedEvent}
	 * to {@code event.changed} and {@code :linkRemoved} to
	 * {@link #LINK_REMOVED_LIKE}
	 *
	 * @param params a query's parameters
	 * @return the same parameters
	 */
	public static MapSqlParameterSource bindNotLinkRemoved(MapSqlParameterSource params) {
		return params.addValue("changedEvent", DocumentEvent.CHANGED.toKey()).addValue("linkRemoved",
				LINK_REMOVED_LIKE);
	}

	/** A day in milliseconds */
	public static final long DAY = Duration.ofDays(1).toMillis();

	public static final String ATTR_CLIENT = "client";

	public static final String ATTR_MATTER = "matter";

	public static final String ATTR_AUTHOR = "author";

	public static final String ATTR_TYPIST = "typist";

	public static final String ATTR_DOCCLASS = "docclass";

	public static final String ATTR_DOCSUBCLASS = "docsubclass";

	public static final String ATTR_COMMENTS = "comments";

	public static final String ATTR_LEGACYDOCNUM = "legacydocnum";

	public static final String ATTR_EMAILFROM = "emailfrom";

	public static final String ATTR_EMAILTO = "emailto";

	public static final String ATTR_EMAILCC = "emailcc";

	public static final String ATTR_EMAILSUBJECT = "emailsubject";

	public static final String ATTR_EMAILSENT = "emailsent";

	public static final String ATTR_EMAILRECEIVED = "emailreceived";

	public static final String ATTR_EMAILMESSAGEID = "emailmessageid";

	public static final int SEARCH_DOC_NUMBER = 101;

	public static final int SEARCH_MATTERS = 102;

	public static final int SEARCH_CLIENTS = 103;

	public static final int SEARCH_DOCUMENTS_ONLY = 104;

	public static final int SEARCH_EMAILS_ONLY = 105;

	/** The API's {@code all} scope: every file, as CE's full-text search, with Healdan's filters and window */
	public static final int SEARCH_ALL_FILES = 106;

	private HealdanConstants() {
	}
}
