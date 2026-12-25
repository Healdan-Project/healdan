// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.search;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import javax.sql.DataSource;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;

import com.logicaldoc.core.folder.FolderDAO;
import com.logicaldoc.core.metadata.Attribute;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.healdan.HealdanConstants;
import com.logicaldoc.healdan.listing.FolderListing;
import com.logicaldoc.healdan.listing.ListingSql;
import com.logicaldoc.healdan.profile.OfferedColumns;
import com.logicaldoc.healdan.profile.PropertyScope;
import com.logicaldoc.util.spring.Context;

/**
 * Finds documents by a value someone gave them: their Comments, or a custom property. The full-text index keeps a
 * property only as one exact value, never as words, so the search asks the database. A document matches when one of
 * these holds what was typed:
 * <ul>
 * <li>its Comments, or a Text or List property, holding every word of the query, in any case;</li>
 * <li>a Number property equal to the query, when the whole of it is one number.</li>
 * </ul>
 * A word after {@code -} or {@code NOT} must not be in the value that holds the others, nor all the words of a quoted
 * phrase after one, nor any word or phrase of a bracketed group ({@code AND} ties two into one); a query with no other
 * word finds nothing. Inside quotes, an operator is a word like any other.
 * <p>
 * Only the custom properties offered now are looked at ({@link PropertyScope#allOffered}), each only on the documents
 * whose Class it applies to, so a removed property's values and a hidden one find nothing. A value is read from the
 * column of the type the profile gives its property, as {@code PropertySql} reads it, and from the row that has the
 * property's own name: LogicalDOC keeps a property's further values in rows of other names, which Healdan never shows.
 * <p>
 * It's one statement, which scans {@code ld_document_ext} once, apart from the documents ({@code materialized}): asked
 * of each document with {@code exists}, a table the database has no statistics of yet, as after a restore or a large
 * import, is searched again for every document, which took minutes for 50,000.
 */
public final class ValueMatch {

	/** Words Lucene reads as operators, not as text to find; {@link #NOT} is one more */
	private static final Set<String> OPERATORS = Set.of("AND", "OR");

	/** Leaves out the values that hold the next word */
	private static final String NOT = "NOT";

	/** A number as a person types one: a leading minus, commas between thousands and decimals, each optional */
	private static final Pattern NUMBER = Pattern.compile("-?([0-9]+|[0-9]{1,3}(,[0-9]{3})+)(\\.[0-9]+)?");

	/** Which files a search looks at, as its {@link ExtensionFilteredSearch#accepts} decides */
	enum Kind {

		ALL(""),

		EMAILS(" and lower(d.ld_type) in (:emails)\n"),

		/** A file with no extension too */
		ALL_BUT_EMAILS(" and (d.ld_type is null or lower(d.ld_type) not in (:emails))\n");

		private final String condition;

		Kind(String condition) {
			this.condition = condition;
		}
	}

	/** A quoted phrase, a word or an opening bracket, each after any signs, or a closing bracket */
	private static final Pattern TOKEN = Pattern
			.compile("(?<signs>[+-]*+)(?:\"(?<phrase>[^\"]*+)\"?|(?<open>\\()|(?<word>[^\\s\"()]++))|\\)");

	/**
	 * A query's words, as typed
	 *
	 * @param required those a value must hold
	 * @param excluded the lists of words it must not hold all of
	 */
	private record Words(List<String> required, List<List<String>> excluded) {
	}

	private ValueMatch() {
	}

	/**
	 * @param q the user's query
	 * @param tenantId the tenant whose documents are searched
	 * @param max the most ids to return; 0 for all
	 * @return the live documents and emails with a value that matches {@code q}, newest
	 *         first, each once; none if {@code q} has no word
	 */
	public static List<Long> documentIds(String q, long tenantId, int max) {
		return documentIds(q, tenantId, max, Kind.ALL, null, null, false);
	}

	/**
	 * @param q the user's query
	 * @param tenantId the tenant whose documents are searched
	 * @param max the most ids to return, all of the kind and readable; 0 for all
	 * @param kind the files to look at
	 * @param reader who must be able to read them, with its groups; null for no read check
	 * @param folderId the folder to stay in, or null for anywhere
	 * @param subPath true to include the folder's subfolders, at any depth
	 * @return the live documents of the kind in that place with a value that matches
	 *         {@code q}, newest first, each once; none if {@code q} has no word
	 */
	static List<Long> documentIds(String q, long tenantId, int max, Kind kind, User reader, Long folderId,
			boolean subPath) {
		Double number = number(q);
		// A minus that starts a number leaves nothing out
		Words words = number == null ? words(q) : new Words(List.of(q.trim()), List.of());
		if (words.required().isEmpty())
			return List.of();

		MapSqlParameterSource params = new MapSqlParameterSource("tenant", tenantId).addValue("docclass",
				HealdanConstants.ATTR_DOCCLASS);
		// The document's Class joins by its primary key, so it adds no rows
		StringBuilder sql = new StringBuilder("""
				with found as materialized (
				  select v.ld_docid
				    from ld_document_ext v
				    left join ld_document_ext c on c.ld_docid = v.ld_docid and c.ld_name = :docclass
				   where\s""").append(value(words, number, params)).append("""
				)
				select d.ld_id
				  from ld_document d
				 where d.ld_deleted = 0
				   and d.ld_tenantid = :tenant
				   and d.ld_id in (select ld_docid from found)
				""").append(kind.condition);
		params.addValue("emails", HealdanConstants.EMAIL_EXTENSIONS);
		if (reader != null)
			sql.append(" and ").append(FolderListing.readable(reader, params)).append('\n');
		if (folderId != null) {
			Collection<Long> folders = subPath ? FolderDAO.get().findFolderIdInTree(folderId, false)
					: List.of(folderId);
			if (folders.isEmpty())
				return List.of();
			sql.append(" and d.ld_folderid in (:folders)\n");
			params.addValue("folders", folders);
		}
		sql.append(" order by d.ld_id desc");

		JdbcTemplate template = new JdbcTemplate(Context.get(DataSource.class));
		template.setMaxRows(Math.max(max, 0));
		return new NamedParameterJdbcTemplate(template).queryForList(sql.toString(), params, Long.class);
	}

	/**
	 * @param words the query's words
	 * @param number the query as a number, or null if it isn't one
	 * @param params gets what the condition binds
	 * @return the condition that a row {@code v} of {@code ld_document_ext}, of a document whose Class is the row
	 *         {@code c}'s, matches the query
	 */
	private static String value(Words words, Double number, MapSqlParameterSource params) {
		List<OfferedColumns.Offered> offered = PropertyScope.get().allOffered().columns();
		List<String> any = new ArrayList<>();

		StringBuilder text = new StringBuilder("(v.ld_name = :comments");
		params.addValue("comments", HealdanConstants.ATTR_COMMENTS);
		named(offered, Attribute.Type.STRING, params).forEach(named -> text.append(" or ").append(named));
		text.append(')');
		text.append(" and ").append(holding(words.required(), "with", params));
		for (int i = 0; i < words.excluded().size(); i++)
			text.append(" and not (").append(holding(words.excluded().get(i), "without%dx".formatted(i), params))
					.append(')');
		any.add(text.toString());

		if (number != null) {
			// Bound as a double, which both columns of a number compare with
			params.addValue("number", number);
			for (String named : named(offered, Attribute.Type.INTEGER, params))
				any.add(named + " and v.ld_intvalue = :number");
			for (String named : named(offered, Attribute.Type.DOUBLE, params))
				any.add(named + " and v.ld_doublevalue = :number");
		}
		return String.join("\n or ", any);
	}

	/** @return a condition that the row's text holds every word */
	private static String holding(List<String> words, String param, MapSqlParameterSource params) {
		List<String> all = new ArrayList<>();
		for (int i = 0; i < words.size(); i++) {
			// Both sides in the database's lower case, which needn't be Java's
			all.add("lower(v.ld_stringvalue) like lower(:%s%d) %s".formatted(param, i, ListingSql.LIKE_ESCAPE));
			params.addValue(param + i, ListingSql.containing(words.get(i)));
		}
		return String.join(" and ", all);
	}

	/**
	 * @return for each set of Classes that properties of the type are limited to, and for those of every Class, a
	 *         condition that the row {@code v} is one of these properties and that they apply to its document
	 */
	private static List<String> named(List<OfferedColumns.Offered> offered, Attribute.Type type,
			MapSqlParameterSource params) {
		// A null key holds the properties of every Class
		Map<List<String>, List<String>> byClasses = new LinkedHashMap<>();
		for (OfferedColumns.Offered property : offered)
			if (property.column().type() == type)
				byClasses.computeIfAbsent(property.classes(), classes -> new ArrayList<>())
						.add(property.column().name());

		List<String> conditions = new ArrayList<>();
		byClasses.forEach((classes, names) -> {
			String param = type.name().toLowerCase(Locale.ROOT) + conditions.size();
			params.addValue(param, names);
			String condition = "v.ld_name in (:%s)".formatted(param);
			if (classes != null)
				condition += " and " + PropertyScope.get().condition(classes, "c.ld_stringvalue", params,
						param + "classes");
			conditions.add("(" + condition + ")");
		});
		return conditions;
	}

	/** @return the whole query as a number, or null if it isn't one */
	private static Double number(String q) {
		if (q == null)
			return null;
		String typed = q.trim();
		return NUMBER.matcher(typed).matches() ? Double.valueOf(typed.replace(",", "")) : null;
	}

	/**
	 * @return the words of the query, without Lucene's operators, quotes, parentheses and wildcards: a word with some
	 *         inside it, as {@code INV-2041(b)}, is the parts between them
	 */
	private static Words words(String q) {
		Words words = new Words(new ArrayList<>(), new ArrayList<>());
		if (q == null)
			return words;
		boolean not = false;
		// What comes next goes with what was left out last, as AND in a group left out ties them
		boolean tied = false;
		int depth = 0;
		// The depth of the group being left out, 0 for none
		int outDepth = 0;
		// Where what was left out last ended: what follows with no space is part of it, as (b) of -INV-2041(b)
		int outEnd = -1;
		Matcher token = TOKEN.matcher(q);
		while (token.find()) {
			String raw = token.group();
			if (")".equals(raw)) {
				if (depth == outDepth && depth > 0) {
					outDepth = 0;
					outEnd = token.end();
				}
				depth = Math.max(depth - 1, 0);
				continue;
			}
			if (NOT.equals(raw)) {
				not = true;
				continue;
			}
			if (OPERATORS.contains(raw)) {
				tied = "AND".equals(raw) && outDepth > 0;
				continue;
			}

			boolean attached = token.start() == outEnd;
			boolean out = not || attached || outDepth > 0 || token.group("signs").startsWith("-");
			not = false;
			tied |= attached;
			if (token.group("open") != null) {
				depth++;
				if (out && outDepth == 0)
					outDepth = depth;
				continue;
			}
			String typed = token.group("phrase") != null ? token.group("phrase") : token.group("word");
			// A lone sign is no word
			List<String> parts = Stream.of(typed.split("[\\s*()]+")).filter(part -> !part.matches("[+-]*")).toList();
			if (!out)
				words.required().addAll(parts);
			else if (!parts.isEmpty()) {
				if (!tied || words.excluded().isEmpty())
					words.excluded().add(new ArrayList<>());
				words.excluded().getLast().addAll(parts);
			}
			outEnd = out ? token.end() : -1;
			tied = false;
		}
		return words;
	}
}
