// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.properties;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import javax.sql.DataSource;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import com.logicaldoc.core.PersistenceException;
import com.logicaldoc.core.document.IndexingStatus;
import com.logicaldoc.healdan.HealdanConstants;
import com.logicaldoc.healdan.profile.LocalValueDAO;
import com.logicaldoc.healdan.profile.Propagation;
import com.logicaldoc.healdan.util.CacheEvictor;

/**
 * The documents' and folders' values of a list's word, by value, with JDBC on CE's data source, so it joins the
 * caller's transaction: how many hold one ({@link #held}), a rename of every one ({@link #rename}), and a property's
 * values where it doesn't apply ({@link #hiddenByWord}, {@link #clearHidden}). The Trash's and removed items' rows are
 * among them (spec section 7.7), and versions' ({@code ld_version_ext}) never are.
 * <p>
 * A word of the Subclass list is a pair: rows of {@code docsubclass} whose object holds the Class too
 * ({@code docClass}). Any other list's word is its value alone.
 */
@Component
class WordRows {

	/** The holders' rows: a document's or a folder's */
	private enum Table {
		DOCUMENT("ld_document_ext", "ld_docid", "ld_document", "and o.ld_docref is null", LocalValueDAO.DOCUMENT),
		FOLDER("ld_folder_ext", "ld_folderid", "ld_folder", "", LocalValueDAO.FOLDER);

		final String ext;

		final String id;

		final String objects;

		/** What a count leaves out: a shortcut holds its document's values */
		final String counted;

		/** Its rows' type in {@code hd_local_value} */
		final String local;

		Table(String ext, String id, String objects, String counted, char local) {
			this.ext = ext;
			this.id = id;
			this.objects = objects;
			this.counted = counted;
			this.local = String.valueOf(local);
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

	private final Propagation propagation;

	@Autowired
	WordRows(DataSource dataSource, CacheEvictor evictor, Propagation propagation) {
		this.jdbc = new NamedParameterJdbcTemplate(dataSource);
		this.evictor = evictor;
		this.propagation = propagation;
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
	 * What a list's Remove needs to know of every word at once (spec section 7.7: Remove is offered only when nothing
	 * holds a word), in one statement, as {@link #held} counts one word's holders.
	 *
	 * @param attribute a list's attribute but the Subclass's: the Class's or a custom List property's
	 * @return the words anything holds: a document (shortcuts aside) or a folder, in the Trash or not, and for the Class
	 *         a search folder's rule, its folder in the Trash or not
	 */
	Set<String> heldWords(String attribute) {
		String rules = HealdanConstants.ATTR_DOCCLASS.equals(attribute) ? """
				union
				select s.hd_docclass from hd_searchfolder s join ld_folder f on f.ld_id = s.hd_folderid
				 where s.hd_docclass is not null""" : "";
		Set<String> words = new HashSet<>();
		jdbc.query("""
				select e.ld_stringvalue from ld_document_ext e join ld_document o on o.ld_id = e.ld_docid
				 where e.ld_name = :attribute and o.ld_docref is null and e.ld_stringvalue is not null
				union
				select e.ld_stringvalue from ld_folder_ext e join ld_folder o on o.ld_id = e.ld_folderid
				 where e.ld_name = :attribute and e.ld_stringvalue is not null
				%s""".formatted(rules), params(attribute, null, null), rs -> {
			words.add(rs.getString(1));
		});
		return words;
	}

	/**
	 * {@link #heldWords} for the Subclass list, whose words are pairs, in one statement.
	 *
	 * @return each Class and Subclass that anything holds together, as a list of the two: a document (shortcuts aside)
	 *         or a folder, in the Trash or not, or a search folder's rule
	 */
	Set<List<String>> heldPairs() {
		Set<List<String>> pairs = new HashSet<>();
		jdbc.query("""
				select c.ld_stringvalue, e.ld_stringvalue from ld_document_ext e
				  join ld_document_ext c on c.ld_docid = e.ld_docid and c.ld_name = :docClass
				  join ld_document o on o.ld_id = e.ld_docid
				 where e.ld_name = :attribute and o.ld_docref is null
				   and e.ld_stringvalue is not null and c.ld_stringvalue is not null
				union
				select c.ld_stringvalue, e.ld_stringvalue from ld_folder_ext e
				  join ld_folder_ext c on c.ld_folderid = e.ld_folderid and c.ld_name = :docClass
				  join ld_folder o on o.ld_id = e.ld_folderid
				 where e.ld_name = :attribute and e.ld_stringvalue is not null and c.ld_stringvalue is not null
				union
				select s.hd_docclass, s.hd_docsubclass from hd_searchfolder s join ld_folder f on f.ld_id = s.hd_folderid
				 where s.hd_docclass is not null and s.hd_docsubclass is not null
				""", pairParams(), rs -> {
			pairs.add(List.of(rs.getString(1), rs.getString(2)));
		});
		return pairs;
	}

	/**
	 * @return how many documents not in the Trash hold each Class and Subclass together, shortcuts aside, as a list of
	 *         the two, in one statement
	 */
	Map<List<String>, Long> documentsByPair() {
		Map<List<String>, Long> counts = new HashMap<>();
		jdbc.query("""
				select c.ld_stringvalue, e.ld_stringvalue, count(*) from ld_document_ext e
				  join ld_document_ext c on c.ld_docid = e.ld_docid and c.ld_name = :docClass
				  join ld_document o on o.ld_id = e.ld_docid
				 where e.ld_name = :attribute and o.ld_deleted = 0 and o.ld_docref is null
				   and e.ld_stringvalue is not null and c.ld_stringvalue is not null
				 group by c.ld_stringvalue, e.ld_stringvalue
				""", pairParams(), rs -> {
			counts.put(List.of(rs.getString(1), rs.getString(2)), rs.getLong(3));
		});
		return counts;
	}

	/**
	 * {@link #valueHeld} for every property at once, in one statement.
	 *
	 * @param attributes properties
	 * @return those a document (shortcuts aside) or a folder holds a value of, of any type, in the Trash or not
	 */
	Set<String> valuesHeld(List<String> attributes) {
		Set<String> held = new HashSet<>();
		if (attributes.isEmpty())
			return held;
		jdbc.query("""
				select e.ld_name from ld_document_ext e join ld_document o on o.ld_id = e.ld_docid
				 where e.ld_name in (:attributes) and o.ld_docref is null and %s
				union
				select e.ld_name from ld_folder_ext e join ld_folder o on o.ld_id = e.ld_folderid
				 where e.ld_name in (:attributes) and %s
				""".formatted(A_VALUE, A_VALUE), new MapSqlParameterSource("attributes", attributes), rs -> {
			held.add(rs.getString(1));
		});
		return held;
	}

	private static MapSqlParameterSource pairParams() {
		return new MapSqlParameterSource("attribute", HealdanConstants.ATTR_DOCSUBCLASS).addValue("docClass",
				HealdanConstants.ATTR_DOCCLASS);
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
			evict(table, ids);
		}
		return new Renamed(counts[0], counts[1], counts[2]);
	}

	/**
	 * What {@link #clearHidden} cleared
	 *
	 * @param documents documents not in the Trash
	 * @param folders folders not in the Trash
	 * @param inTrash documents and folders in the Trash or removed
	 */
	record Cleared(long documents, long folders, long inTrash) {

		long total() {
			return documents + folders + inTrash;
		}
	}

	/** Every character {@code StringUtils.isBlank} takes for blank, all of them in Unicode's first plane */
	private static final String BLANK = IntStream.rangeClosed(Character.MIN_VALUE, Character.MAX_VALUE)
			.filter(Character::isWhitespace).mapToObj(Character::toString).collect(Collectors.joining());

	/**
	 * The holders of properties' values, shortcuts aside, the Trash's among them: {@code id}, {@code name} (the
	 * property), {@code word} (its text), {@code deleted} and {@code docclass}, the object's Class.
	 * <p>
	 * {@code PropertyScope} says whether a property applies to a Class; this asks its question ({@code covers}) of every
	 * row at once, in the same terms: a Class is the stored word exactly, never trimmed, and one that's missing or
	 * {@code StringUtils.isBlank} is the Default Class ({@code :defaultClass}, which the caller reads now).
	 */
	private static String holders(Table table) {
		return """
				select e.%2$s as id, e.ld_name as name, e.ld_stringvalue as word, o.ld_deleted as deleted,
				       case when btrim(coalesce(c.ld_stringvalue, ''), :blank) = '' then :defaultClass
				            else c.ld_stringvalue end as docclass
				  from %1$s e join %3$s o on o.ld_id = e.%2$s
				  left join %1$s c on c.%2$s = e.%2$s and c.ld_name = '%4$s'
				 where e.ld_name in (:attributes) and %5$s %6$s""".formatted(table.ext, table.id, table.objects,
				HealdanConstants.ATTR_DOCCLASS, A_VALUE, table.counted);
	}

	/**
	 * @param limited properties limited to some Classes, each with them, empty for No Class; at least one
	 * @param params gets the names and Classes the condition binds
	 * @return the condition on {@link #holders}' row {@code h} that its property doesn't apply to its Class
	 */
	private static String hidden(Map<String, List<String>> limited, MapSqlParameterSource params) {
		List<String> conditions = new ArrayList<>();
		limited.forEach((name, classes) -> {
			int i = conditions.size();
			params.addValue("name" + i, name).addValue("classes" + i, classes);
			// No Class: every row, as SQL takes no empty list
			conditions.add("h.name = :name" + i + (classes.isEmpty() ? "" : " and h.docclass not in (:classes" + i + ")"));
		});
		return "(" + String.join(" or ", conditions) + ")";
	}

	/**
	 * What Clear Hidden Values clears, as {@code with recursive}'s queries, the last of them {@code clearable}
	 * ({@code type}, {@code id}, {@code name}, {@code word}, {@code deleted}). The counts and the clearing share it.
	 * <p>
	 * A hidden value is clearable where it's the object's own (a local mark, and a value), never an inherited copy; but
	 * a folder's isn't while it still shows below ({@code shown}): on a document or folder the property applies to, which
	 * inherits it with no own value on the way ({@code below}). The Trash's count there too, as they'd come back without
	 * it. {@code below} stops at a folder with an own value, as {@code Propagation} does, so it meets each folder once.
	 *
	 * @param hidden {@link #hidden}'s condition
	 */
	private static String clearable(String hidden) {
		String rows = """
				 as materialized (
				  select h.*, %3$s as hidden,
				         exists (select 1 from hd_local_value l where l.hd_objecttype = '%2$s' and l.hd_objectid = h.id
				                    and l.hd_attribute = h.name) as own
				    from (
				%1$s) h)""";
		return """
				with recursive fv%s,
				dv%s,
				below as (
				  select s.name, s.id as source, s.id from fv s where s.own and s.hidden
				  union
				  select b.name, b.source, f.ld_id from below b join ld_folder f on f.ld_parentid = b.id
				   where f.ld_id <> b.id and f.ld_foldref is null
				     and not exists (select 1 from fv v where v.own and v.id = f.ld_id and v.name = b.name)),
				shown as (
				  select b.name, b.source from below b join fv v on v.id = b.id and v.name = b.name where not v.hidden
				  union
				  select b.name, b.source from below b join ld_document d on d.ld_folderid = b.id
				    join dv v on v.id = d.ld_id and v.name = b.name where not v.hidden and not v.own),
				clearable as (
				  select 'D' as type, v.id, v.name, v.word, v.deleted from dv v where v.own and v.hidden
				  union all
				  select 'F', v.id, v.name, v.word, v.deleted from fv v where v.own and v.hidden
				     and not exists (select 1 from shown s where s.source = v.id and s.name = v.name))
				""".formatted(rows.formatted(holders(Table.FOLDER), Table.FOLDER.local, hidden),
				rows.formatted(holders(Table.DOCUMENT), Table.DOCUMENT.local, hidden));
	}

	/**
	 * How many values Clear Hidden Values would clear of each property now ({@link #clearable}), in one statement.
	 *
	 * @param limited the properties limited to some Classes, each with them, empty for No Class
	 * @param defaultClass the Default Class now
	 * @return each property with any and how many
	 */
	Map<String, Long> clearable(Map<String, List<String>> limited, String defaultClass) {
		return clearableBy("name", limited, defaultClass);
	}

	/** {@link #clearable(Map, String)} for one property by its text, a List's choices */
	Map<String, Long> clearableByWord(String attribute, List<String> classes, String defaultClass) {
		return clearableBy("word", classes == null ? Map.of() : Map.of(attribute, classes), defaultClass);
	}

	private Map<String, Long> clearableBy(String column, Map<String, List<String>> limited, String defaultClass) {
		Map<String, Long> counts = new HashMap<>();
		if (limited.isEmpty())
			return counts;
		MapSqlParameterSource params = holdersParams(List.copyOf(limited.keySet()), defaultClass);
		jdbc.query("%s select c.%s, count(*) from clearable c group by 1".formatted(clearable(hidden(limited, params)),
				column), params, rs -> {
					counts.put(rs.getString(1), rs.getLong(2));
				});
		return counts;
	}

	private static MapSqlParameterSource holdersParams(List<String> attributes, String defaultClass) {
		return new MapSqlParameterSource("attributes", attributes).addValue("defaultClass", defaultClass)
				.addValue("blank", BLANK);
	}

	/**
	 * How many documents (shortcuts aside) and folders hold a value of each property, of any type, in the Trash or not,
	 * by their Class, in one statement.
	 *
	 * @param attributes properties
	 * @param defaultClass the Default Class now, which an object with a blank one has
	 * @return for each property anything holds, each Class and its holders
	 */
	Map<String, Map<String, Long>> heldByClass(List<String> attributes, String defaultClass) {
		Map<String, Map<String, Long>> counts = new HashMap<>();
		if (attributes.isEmpty())
			return counts;
		jdbc.query("""
				select h.name, h.docclass, count(*) from (
				%s
				union all
				%s) h
				 group by h.name, h.docclass
				""".formatted(holders(Table.DOCUMENT), holders(Table.FOLDER)), holdersParams(attributes, defaultClass),
				rs -> {
					counts.computeIfAbsent(rs.getString(1), name -> new TreeMap<>()).put(rs.getString(2), rs.getLong(3));
				});
		return counts;
	}

	/**
	 * How many documents (shortcuts aside) and folders hold each of a List's choices where the property doesn't apply to
	 * their Class, in the Trash or not, in one statement.
	 *
	 * @param attribute the List property
	 * @param classes the Classes it applies to, empty for No Class; null for every Class
	 * @param defaultClass the Default Class now
	 * @return each choice so held and its holders
	 */
	Map<String, Long> hiddenByWord(String attribute, List<String> classes, String defaultClass) {
		Map<String, Long> counts = new HashMap<>();
		if (classes == null)
			return counts;
		MapSqlParameterSource params = holdersParams(List.of(attribute), defaultClass);
		jdbc.query("""
				select h.word, count(*) from (
				%s
				union all
				%s) h
				 where %s
				 group by h.word
				""".formatted(holders(Table.DOCUMENT), holders(Table.FOLDER),
				hidden(Map.of(attribute, classes), params)), params, rs -> {
					counts.put(rs.getString(1), rs.getLong(2));
				});
		return counts;
	}

	/**
	 * Deletes a property's hidden values that are an object's own and show nowhere below it ({@link #clearable}), with
	 * their local marks, the Trash's too, in the caller's transaction. Shortcuts, versions, and inherited copies whose
	 * source stays keep theirs. The copies inherited from a cleared folder go in the same statement, the Trash's too, as
	 * the caller holds the lists' lock, which every filing waits for. Only below a folder that still has a value are what
	 * was cleared, and the copies under it, then given that one, row by row ({@link Propagation#inheritAgain}); the
	 * Trash's aren't, as a restore gives them their folder's. The documents not in the Trash that changed are marked to
	 * be indexed again and every row evicted, as {@link #rename} does.
	 *
	 * @param attribute the property
	 * @param word only the values that are this choice; null for every value
	 * @param classes the Classes it applies to, empty for No Class; null for every Class, which hides nothing
	 * @param defaultClass the Default Class now
	 * @return the own values it cleared, not the copies that followed
	 * @throws PersistenceException if a folder's place can't be read
	 */
	Cleared clearHidden(String attribute, String word, List<String> classes, String defaultClass)
			throws PersistenceException {
		long[] counts = new long[3];
		if (classes == null)
			return new Cleared(0, 0, 0);
		MapSqlParameterSource params = holdersParams(List.of(attribute), defaultClass)
				.addValue("attribute", attribute).addValue("word", word)
				.addValue("toIndex", IndexingStatus.TO_INDEX.ordinal())
				.addValue("indexed", IndexingStatus.INDEXED.ordinal());
		Map<Table, List<Long>> inherit = Map.of(Table.DOCUMENT, new ArrayList<>(), Table.FOLDER, new ArrayList<>());
		Map<Table, List<Long>> changed = Map.of(Table.DOCUMENT, new ArrayList<>(), Table.FOLDER, new ArrayList<>());
		/*
		 * One statement, whose parts all read the values as they were. "still" is the folders left with a value: what was
		 * cleared directly in one inherits it again. Of cleared folders one in the other only the topmost is, as the copies
		 * between them are gone too; its walk reaches the rest. One whose own value stays between them parts them, and the
		 * folder below it takes that value.
		 */
		jdbc.query("""
				%s,
				cleared as (
				  select c.type, c.id, c.deleted, true as own from clearable c where %s),
				gone as (
				  select * from cleared
				  union all
				  select 'F', v.id, v.deleted, false from below b join fv v on v.id = b.id
				   where not v.own and exists (select 1 from cleared c where c.type = 'F' and c.id = b.source)
				  union all
				  select 'D', v.id, v.deleted, false from below b join ld_document d on d.ld_folderid = b.id
				    join dv v on v.id = d.ld_id
				   where not v.own and exists (select 1 from cleared c where c.type = 'F' and c.id = b.source)),
				still as (
				  select v.id from fv v where not exists (select 1 from gone g where g.type = 'F' and g.id = v.id)),
				marked as (
				  update ld_document o set ld_indexed = :toIndex from gone g
				   where g.type = 'D' and g.id = o.ld_id and o.ld_deleted = 0 and o.ld_indexed = :indexed),
				marks as (
				  delete from hd_local_value l using gone g
				   where l.hd_objecttype = g.type and l.hd_objectid = g.id and l.hd_attribute = :attribute),
				documents as (
				  delete from ld_document_ext e using gone g
				   where g.type = 'D' and e.ld_docid = g.id and e.ld_name = :attribute),
				folders as (
				  delete from ld_folder_ext e using gone g
				   where g.type = 'F' and e.ld_folderid = g.id and e.ld_name = :attribute)
				select g.type, g.id, g.deleted, g.own, g.own and g.deleted = 0 and s.id is not null as inherits
				  from gone g
				  left join ld_folder f on g.type = 'F' and f.ld_id = g.id
				  left join ld_document d on g.type = 'D' and d.ld_id = g.id
				  left join still s on s.id = coalesce(f.ld_parentid, d.ld_folderid)
				""".formatted(clearable(hidden(Map.of(attribute, classes), params)),
				word == null ? "true" : "c.word = :word"), params, rs -> {
					Table table = Table.DOCUMENT.local.equals(rs.getString(1)) ? Table.DOCUMENT : Table.FOLDER;
					changed.get(table).add(rs.getLong(2));
					if (rs.getBoolean(5))
						inherit.get(table).add(rs.getLong(2));
					if (rs.getBoolean(4))
						counts[rs.getInt(3) != 0 ? 2 : table == Table.DOCUMENT ? 0 : 1]++;
				});
		changed.forEach(this::evict);
		if (!inherit.get(Table.FOLDER).isEmpty() || !inherit.get(Table.DOCUMENT).isEmpty())
			propagation.inheritAgain(inherit.get(Table.FOLDER), inherit.get(Table.DOCUMENT), attribute);
		return new Cleared(counts[0], counts[1], counts[2]);
	}

	/** Evicts the changed objects from Hibernate's cache, now and when the transaction ends */
	private void evict(Table table, List<Long> ids) {
		if (table == Table.DOCUMENT) {
			evictor.evictDocuments(ids);
			evictor.evictDocumentsAfterCompletion(ids);
		} else {
			evictor.evictFolders(ids);
			evictor.evictFoldersAfterCompletion(ids);
		}
	}

	private static MapSqlParameterSource params(String attribute, String word, String docClass) {
		return new MapSqlParameterSource("attribute", attribute).addValue("word", word).addValue("docClass", docClass);
	}
}
