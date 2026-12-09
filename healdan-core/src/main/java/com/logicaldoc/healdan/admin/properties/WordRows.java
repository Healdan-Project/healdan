// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.properties;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import javax.sql.DataSource;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import com.logicaldoc.core.document.IndexingStatus;
import com.logicaldoc.healdan.HealdanConstants;
import com.logicaldoc.healdan.util.CacheEvictor;

/**
 * The documents' and folders' values of a list's word, by value, with JDBC on CE's data source, so it joins the
 * caller's transaction: how many hold one ({@link #held}), and a rename of every one ({@link #rename}). The Trash's
 * and removed items' rows are among them (spec section 7.7), and versions' ({@code ld_version_ext}) never are.
 * <p>
 * A word of the Subclass list is a pair: rows of {@code docsubclass} whose object holds the Class too
 * ({@code docClass}). Any other list's word is its value alone.
 */
@Component
class WordRows {

	/** The holders' rows: a document's or a folder's */
	private enum Table {
		DOCUMENT("ld_document_ext", "ld_docid", "ld_document", "and o.ld_docref is null"),
		FOLDER("ld_folder_ext", "ld_folderid", "ld_folder", "");

		final String ext;

		final String id;

		final String objects;

		/** What a count leaves out: a shortcut holds its document's values */
		final String counted;

		Table(String ext, String id, String objects, String counted) {
			this.ext = ext;
			this.id = id;
			this.objects = objects;
			this.counted = counted;
		}

		/** @return the condition on {@code e}, the holder's row, for the word */
		String word(boolean pair) {
			String sql = "e.ld_name = :attribute and e.ld_stringvalue = :word";
			if (pair)
				sql += " and exists (select 1 from %s c where c.%s = e.%s and c.ld_name = '%s' and c.ld_stringvalue = :docClass)"
						.formatted(ext, id, id, HealdanConstants.ATTR_DOCCLASS);
			return sql;
		}
	}

	/**
	 * What a rename changed
	 *
	 * @param documents documents not in the Trash
	 * @param folders folders not in the Trash
	 * @param inTrash documents and folders in the Trash or removed
	 */
	record Renamed(long documents, long folders, long inTrash) {
	}

	private final NamedParameterJdbcTemplate jdbc;

	private final CacheEvictor evictor;

	@Autowired
	WordRows(DataSource dataSource, CacheEvictor evictor) {
		this.jdbc = new NamedParameterJdbcTemplate(dataSource);
		this.evictor = evictor;
	}

	/**
	 * @param attribute the list's attribute
	 * @param word the word
	 * @param docClass for a Subclass, its Class; else null
	 * @return how many documents and folders hold it: those not in the Trash, documents then folders, then those in
	 *         the Trash or removed
	 */
	long[] held(String attribute, String word, String docClass) {
		long[] counts = new long[3];
		for (Table table : Table.values()) {
			String sql = """
					select count(*) filter (where o.ld_deleted = 0), count(*) filter (where o.ld_deleted <> 0)
					  from %s e join %s o on o.ld_id = e.%s
					 where %s %s
					""".formatted(table.ext, table.objects, table.id, table.word(docClass != null), table.counted);
			long[] found = jdbc.queryForObject(sql, params(attribute, word, docClass),
					(rs, i) -> new long[] { rs.getLong(1), rs.getLong(2) });
			counts[table == Table.DOCUMENT ? 0 : 1] = found[0];
			counts[2] += found[1];
		}
		return counts;
	}

	/** A value of any type: text that isn't empty, a number, a date, a person or yes or no */
	private static final String A_VALUE = "(coalesce(e.ld_stringvalue, '') <> '' or e.ld_intvalue is not null "
			+ "or e.ld_doublevalue is not null or e.ld_datevalue is not null)";

	/**
	 * @param attribute a property
	 * @return how many documents and folders hold a value of it, of any type: those not in the Trash, documents then
	 *         folders, then those in the Trash or removed
	 */
	long[] valueHeld(String attribute) {
		long[] counts = new long[3];
		for (Table table : Table.values()) {
			String sql = """
					select count(*) filter (where o.ld_deleted = 0), count(*) filter (where o.ld_deleted <> 0)
					  from %s e join %s o on o.ld_id = e.%s
					 where e.ld_name = :attribute and %s %s
					""".formatted(table.ext, table.objects, table.id, A_VALUE, table.counted);
			long[] found = jdbc.queryForObject(sql, params(attribute, null, null),
					(rs, i) -> new long[] { rs.getLong(1), rs.getLong(2) });
			counts[table == Table.DOCUMENT ? 0 : 1] = found[0];
			counts[2] += found[1];
		}
		return counts;
	}

	/**
	 * @param attributes properties
	 * @return how many documents not in the Trash hold a value of each, of any type, shortcuts aside; a property none
	 *         holds isn't in it
	 */
	Map<String, Long> documentsWithValue(List<String> attributes) {
		Map<String, Long> counts = new HashMap<>();
		if (attributes.isEmpty())
			return counts;
		jdbc.query("""
				select e.ld_name, count(*) from ld_document_ext e join ld_document o on o.ld_id = e.ld_docid
				 where e.ld_name in (:attributes) and o.ld_deleted = 0 and o.ld_docref is null and %s
				 group by e.ld_name
				""".formatted(A_VALUE), new MapSqlParameterSource("attributes", attributes),
				rs -> {
					counts.put(rs.getString(1), rs.getLong(2));
				});
		return counts;
	}

	/**
	 * @param attribute the list's attribute
	 * @param docClass for the Subclass list, the Class whose Subclasses are counted; else null
	 * @return how many documents not in the Trash hold each word, shortcuts aside
	 */
	Map<String, Long> documentsByWord(String attribute, String docClass) {
		String sql = """
				select e.ld_stringvalue, count(*) from ld_document_ext e join ld_document o on o.ld_id = e.ld_docid
				 where e.ld_name = :attribute and o.ld_deleted = 0 and o.ld_docref is null %s
				 group by e.ld_stringvalue
				""".formatted(docClass == null ? "" : """
				and exists (select 1 from ld_document_ext c where c.ld_docid = e.ld_docid and c.ld_name = '%s'
				               and c.ld_stringvalue = :docClass)""".formatted(HealdanConstants.ATTR_DOCCLASS));
		Map<String, Long> counts = new HashMap<>();
		jdbc.query(sql, params(attribute, null, docClass),
				rs -> {
					counts.put(rs.getString(1), rs.getLong(2));
				});
		return counts;
	}

	/**
	 * Gives every document and folder that holds the word the new one, in the caller's transaction, with the
	 * documents not in the Trash marked to be indexed again, as a move into another matter marks them
	 * ({@code Propagation}), and the rows evicted from Hibernate's cache now and when the transaction ends.
	 *
	 * @param attribute the list's attribute
	 * @param docClass for a Subclass, its Class; else null
	 * @param from the old word
	 * @param to the new word
	 * @return what it changed
	 */
	Renamed rename(String attribute, String docClass, String from, String to) {
		MapSqlParameterSource params = params(attribute, from, docClass).addValue("to", to)
				.addValue("toIndex", IndexingStatus.TO_INDEX.ordinal())
				.addValue("indexed", IndexingStatus.INDEXED.ordinal());
		// Before the values change, so the holders are found by the old word
		jdbc.update("""
				update ld_document o set ld_indexed = :toIndex
				 where o.ld_indexed = :indexed and o.ld_deleted = 0
				   and exists (select 1 from ld_document_ext e where e.ld_docid = o.ld_id and %s)
				""".formatted(Table.DOCUMENT.word(docClass != null)), params);

		long[] counts = new long[3];
		for (Table table : Table.values()) {
			List<Long> ids = new ArrayList<>();
			String sql = """
					with changed as (
					  update %s e set ld_stringvalue = :to where %s returning e.%s as id)
					select c.id, o.ld_deleted, %s from changed c join %s o on o.ld_id = c.id
					""".formatted(table.ext, table.word(docClass != null), table.id,
					table == Table.DOCUMENT ? "o.ld_docref is null" : "true", table.objects);
			jdbc.query(sql, params, rs -> {
				ids.add(rs.getLong(1));
				if (rs.getBoolean(3)) {
					if (rs.getInt(2) == 0)
						counts[table == Table.DOCUMENT ? 0 : 1]++;
					else
						counts[2]++;
				}
			});
			if (table == Table.DOCUMENT) {
				evictor.evictDocuments(ids);
				evictor.evictDocumentsAfterCompletion(ids);
			} else {
				evictor.evictFolders(ids);
				evictor.evictFoldersAfterCompletion(ids);
			}
		}
		return new Renamed(counts[0], counts[1], counts[2]);
	}

	private static MapSqlParameterSource params(String attribute, String word, String docClass) {
		return new MapSqlParameterSource("attribute", attribute).addValue("word", word).addValue("docClass", docClass);
	}
}
