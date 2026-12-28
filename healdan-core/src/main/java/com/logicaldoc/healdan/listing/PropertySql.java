// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.listing;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;

import com.logicaldoc.healdan.HealdanConstants;
import com.logicaldoc.healdan.profile.ProfileSchema;
import com.logicaldoc.healdan.profile.PropertyColumn;
import com.logicaldoc.healdan.profile.PropertyScope;

/**
 * A {@link PropertyFilter} in SQL, for any query that reads {@code ld_document}: a folder's list and a search's
 * ({@link FolderListing}), and a search folder's.
 * <p>
 * The property's value is joined only where the property applies to the document's own Class ({@link PropertyScope}),
 * so a hidden value meets no condition and counts as none. It's read from the column of the type the profile gives the
 * property, never the row's own, which LogicalDOC can leave as another.
 * <p>
 * An email's own property ({@link ProfileSchema#isEmailOnly}; the built-in property conditions design, section 5) is met
 * only by an email, None included.
 * <p>
 * Nothing here checks that the property is offered, or that it still exists. One with no row in
 * {@code hd_property_classes} counts as one of every Class, and so does a property that was removed, whose None would
 * then keep every document. So a caller checks first that its list or its rule's Class offers the property
 * ({@link PropertyScope#offeredFor}, {@link PropertyScope#columnsFor}, {@link PropertyScope#forRule}).
 */
public final class PropertySql {

	/**
	 * Every character Java counts as whitespace ({@link Character#isWhitespace}), as SQL text: what
	 * {@code StringUtils.isBlank} looks for, where a plain {@code btrim} takes off spaces alone
	 */
	private static final String WHITESPACE = "concat(%s)".formatted(IntStream.rangeClosed(1, Character.MAX_VALUE)
			.filter(Character::isWhitespace).mapToObj(c -> "chr(" + c + ")").collect(Collectors.joining(", ")));

	/**
	 * What a filter adds to a query
	 *
	 * @param join the left joins, starting with a space, to follow the query's own; they add no rows
	 * @param where the condition, to go with the query's others by {@code and}; it may itself be two joined by
	 *        {@code and}, so under {@code or} or {@code not} it needs brackets around it
	 */
	public record Condition(String join, String where) {
	}

	private PropertySql() {
	}

	/**
	 * As {@link #condition(PropertyFilter, String, String, MapSqlParameterSource, Map)}, reading the limited
	 * properties' Classes itself: one query.
	 *
	 * @param filter the filter, on a property the caller knows is offered
	 * @param docAlias the query's alias of {@code ld_document}: a constant in the code, as it goes into the SQL as it is
	 * @param joinAlias what the value joins as, which no other join of the query starts with; a constant in the code too
	 * @param params gets what the condition binds, each under a name that starts with {@code joinAlias}, which would
	 *        replace a parameter of the caller's own by that name: none of those may start with it
	 * @return what the filter adds to the query
	 */
	public static Condition condition(PropertyFilter filter, String docAlias, String joinAlias,
			MapSqlParameterSource params) {
		return condition(filter, docAlias, joinAlias, params, PropertyScope.get().all());
	}

	/**
	 * @param filter the filter, on a property the caller knows is offered
	 * @param docAlias the query's alias of {@code ld_document}: a constant in the code, as it goes into the SQL as it is
	 * @param joinAlias what the value joins as, which no other join of the query starts with; a constant in the code
	 *        too. The document's Class joins, where the property is limited, as this and {@code class}
	 * @param params gets what the condition binds, each under a name that starts with {@code joinAlias}, which would
	 *        replace a parameter of the caller's own by that name: none of those may start with it
	 * @param limited the limited properties' Classes, as {@link PropertyScope#all()} gives them, for a caller with
	 *        several filters to read once
	 * @return what the filter adds to the query
	 */
	public static Condition condition(PropertyFilter filter, String docAlias, String joinAlias,
			MapSqlParameterSource params, Map<String, List<String>> limited) {
		return condition(filter, docAlias, joinAlias, params, limited, ZoneId.systemDefault());
	}

	/**
	 * As {@link #condition(PropertyFilter, String, String, MapSqlParameterSource, Map)}, which counts an email's days in
	 * the server's own time zone.
	 *
	 * @param zone the time zone the days of an email's Sent and Received are counted in ({@link ProfileSchema#isMoment});
	 *        any other date's are UTC's
	 */
	public static Condition condition(PropertyFilter filter, String docAlias, String joinAlias,
			MapSqlParameterSource params, Map<String, List<String>> limited, ZoneId zone) {
		List<String> classes = limited.get(filter.property().name());
		if (classes == null)
			return condition(filter, docAlias, joinAlias, params, (String) null, zone);
		String classAlias = joinAlias + "class";
		String classJoin = join(docAlias, classAlias, HealdanConstants.ATTR_DOCCLASS, null, params);
		String applies = PropertyScope.get().condition(classes, classAlias + ".ld_stringvalue", params,
				joinAlias + "classes", joinAlias + "blank");
		Condition condition = condition(filter, docAlias, joinAlias, params, applies, zone);
		return new Condition(classJoin + condition.join(), condition.where());
	}

	/**
	 * For a query that has joined the document's Class already, on a custom property, whose days are UTC's.
	 *
	 * @param applies the condition that the property applies to the document's Class, on what is joined already; null
	 *        for a property of every Class
	 */
	static Condition condition(PropertyFilter filter, String docAlias, String joinAlias, MapSqlParameterSource params,
			String applies) {
		return condition(filter, docAlias, joinAlias, params, applies, ZoneOffset.UTC);
	}

	private static Condition condition(PropertyFilter filter, String docAlias, String joinAlias,
			MapSqlParameterSource params, String applies, ZoneId zone) {
		String name = filter.property().name();
		String where = where(filter, joinAlias, params, ProfileSchema.isMoment(name) ? zone : ZoneOffset.UTC);
		if (ProfileSchema.isEmailOnly(name)) {
			params.addValue(joinAlias + "emails", HealdanConstants.EMAIL_EXTENSIONS);
			where = "(lower(%s.ld_type) in (:%semails) and %s)".formatted(docAlias, joinAlias, where);
		}
		return new Condition(join(docAlias, joinAlias, name, applies, params), where);
	}

	/**
	 * @param condition a condition on what is joined already; null for none
	 * @return the join of the document's property, of which it has one row by name
	 */
	static String join(String docAlias, String alias, String attribute, String condition,
			MapSqlParameterSource params) {
		params.addValue(alias + "name", attribute);
		return " left join ld_document_ext %1$s on %1$s.ld_docid = %3$s.ld_id and %1$s.ld_name = :%1$sname%2$s"
				.formatted(alias, condition == null ? "" : " and " + condition, docAlias);
	}

	/**
	 * @return the value, or null when it's blank, as a row shows it ({@code StringUtils.isBlank}): empty, or
	 *         whitespace alone
	 */
	static String unlessBlank(String value) {
		return "case when btrim(%1$s, %2$s) <> '' then %1$s end".formatted(value, WHITESPACE);
	}

	private static String where(PropertyFilter filter, String alias, MapSqlParameterSource params, ZoneId zone) {
		PropertyColumn property = filter.property();
		return switch (property.type()) {
		case STRING, USER -> {
			String value = alias + ".ld_stringvalue";
			if (filter.text() == null)
				yield ticks(alias, value, new TreeSet<>(filter.values()), filter.none() ? unlessBlank(value) : null,
						params);
			// Both sides in the database's lower case, which needn't be Java's
			params.addValue(alias + "text", "%" + filter.text().replaceAll("[\\\\%_]", "\\\\$0") + "%");
			yield "lower(%1$s) like lower(:%2$stext) escape '\\'".formatted(value, alias);
		}
		case BOOLEAN -> {
			String value = alias + ".ld_intvalue";
			yield ticks(alias, value,
					filter.values().stream().map(answer -> PropertyFilter.YES.equals(answer) ? 1L : 0L).toList(),
					filter.none() ? value : null, params);
		}
		case INTEGER -> numbers(filter, alias, alias + ".ld_intvalue", params);
		case DOUBLE -> numbers(filter, alias, alias + ".ld_doublevalue", params);
		// The days a list shows a date as, which are UTC's but for an email's Sent and Received
		case DATE -> range(filter, alias, alias + ".ld_datevalue",
				filter.from() == null ? null : startOf(filter.from(), zone), "<",
				filter.to() == null ? null : startOf(filter.to().plusDays(1), zone), params);
		default -> throw new IllegalArgumentException("No list filters by a " + property.type());
		};
	}

	/**
	 * @param none the value, null in SQL where the document has none, to keep those documents too; null not to
	 */
	private static String ticks(String alias, String value, Collection<?> ticked, String none,
			MapSqlParameterSource params) {
		List<String> any = new ArrayList<>();
		if (!ticked.isEmpty()) {
			any.add("%s in (:%svalues)".formatted(value, alias));
			params.addValue(alias + "values", ticked);
		}
		if (none != null)
			any.add(none + " is null");
		return "(" + String.join(" or ", any) + ")";
	}

	/** Bound as a double, which takes a number of any size, and which both columns of a number compare with */
	private static String numbers(PropertyFilter filter, String alias, String value, MapSqlParameterSource params) {
		return range(filter, alias, value, number(filter.min()), "<=", number(filter.max()), params);
	}

	/**
	 * @param least the least value kept, or null
	 * @param upTo how a value compares with the end: {@code <=} or {@code <}
	 * @param end the end, or null
	 */
	private static String range(PropertyFilter filter, String alias, String value, Object least, String upTo,
			Object end, MapSqlParameterSource params) {
		if (filter.none())
			return value + " is null";
		List<String> all = new ArrayList<>();
		if (least != null) {
			all.add("%s >= :%sleast".formatted(value, alias));
			params.addValue(alias + "least", least);
		}
		if (end != null) {
			all.add("%s %s :%send".formatted(value, upTo, alias));
			params.addValue(alias + "end", end);
		}
		return String.join(" and ", all);
	}

	private static Double number(BigDecimal value) {
		return value == null ? null : value.doubleValue();
	}

	private static Timestamp startOf(LocalDate day, ZoneId zone) {
		return Timestamp.from(day.atStartOfDay(zone).toInstant());
	}
}
