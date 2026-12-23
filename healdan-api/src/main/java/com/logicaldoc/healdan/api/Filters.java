// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import org.apache.commons.lang.StringUtils;

import com.logicaldoc.core.metadata.Attribute;
import com.logicaldoc.healdan.listing.Facets;
import com.logicaldoc.healdan.listing.FileKinds;
import com.logicaldoc.healdan.listing.ListingQuery;
import com.logicaldoc.healdan.listing.ListingQuery.Edited;
import com.logicaldoc.healdan.listing.ListingQuery.Sort;
import com.logicaldoc.healdan.listing.PropertyFilter;
import com.logicaldoc.healdan.profile.OfferedColumns;
import com.logicaldoc.healdan.profile.PropertyColumn;
import com.logicaldoc.healdan.profile.PropertyScope;

import jakarta.ws.rs.core.MultivaluedMap;

/**
 * A list's {@code sort}, {@code order}, filters and {@code facets} query
 * parameters (M6 spec sections 6.2 and 9.1), as a {@link ListingQuery}.
 * Repeating a filter's parameter gives it several values, any of which
 * passes: {@code type=pdf&type=word}.
 *
 * @param query the order and the filters, offset 0 and limit 0: the caller
 *        sets the page
 * @param foldersOnly whether {@code type=folder} asked for subfolders alone
 * @param facets the facets asked for, in {@link Facets#NAMES}' order
 * @param propertySort the id of the property column asked to sort by, such as
 *        {@code p.invoiceno}, or null. {@code query} then has the list's own
 *        order, neither sorted nor descending, as the list answers when it
 *        doesn't offer the property
 * @param descending whether {@code order} is {@code desc}
 * @param propertyFacets the ids of the property columns whose counts are asked
 *        for, whether or not the folder or the search offers them
 */
record Filters(ListingQuery query, boolean foldersOnly, Set<String> facets, String propertySort,
		boolean descending, Set<String> propertyFacets) {

	/**
	 * What a request asks of the custom properties its folder, or a search,
	 * offers
	 *
	 * @param filters the filters, in the profile's order
	 * @param facets the properties to count, in the profile's order, each of a
	 *        kind with a tick list
	 */
	record OfProperties(List<PropertyFilter> filters, List<PropertyColumn> facets) {
	}

	/** The {@code sort} parameter's values, in the order a refusal lists them */
	static final Map<String, Sort> SORTS = sorts();

	/** The {@code edited} parameter's values */
	static final List<String> EDITED = List.of("today", "7d", "30d", "year");

	/** A client number, as the Client property holds it */
	private static final Pattern CLIENT = Pattern.compile("[0-9]{1,18}");

	/** A client's number and a matter's, as the Matter filter takes them */
	private static final Pattern MATTER = Pattern.compile("[0-9]{1,18}\\.[0-9]{1,18}");

	/** The most properties one request filters by, counting those offered */
	static final int MAX_PROPERTIES = 10;

	/** The longest text a Text is filtered by, in characters */
	static final int MAX_TEXT = 200;

	/** The longest a Number's least or greatest may be as written, so nothing unbounded reaches the database */
	static final int MAX_NUMBER = 30;

	/** A property filter's parameter: the column's id, then the suffix, with its dot, if it has one */
	private static final Pattern PROPERTY = Pattern.compile("(p\\.[a-z0-9]+)(\\..*)?", Pattern.DOTALL);

	/** A decimal number as people type one, with no exponent */
	private static final Pattern NUMBER = Pattern.compile("-?(?:[0-9]+(?:\\.[0-9]*)?|\\.[0-9]+)");

	/** A day of the years 0001 to 9999, which PostgreSQL's timestamps hold */
	private static final Pattern DAY = Pattern.compile("(?!0000)[0-9]{4}-[0-9]{2}-[0-9]{2}");

	/**
	 * @param type {@code folder} for the subfolders alone, or the file kinds to
	 *        keep
	 * @param sort one of {@link #SORTS}, such as {@code title} or
	 *        {@code matter}, or a property column's id
	 *        ({@link PropertyScope#isColumnId}), as {@code facets} may name;
	 *        whether the list offers it is judged by {@link #sortedAmong} and
	 *        {@link #sortedByAny}. None for the list's own order
	 * @param order {@code asc} (the default) or {@code desc}
	 * @param author the Authors' usernames
	 * @param docClass the classes
	 * @param client the client numbers
	 * @param matter the matters, such as {@code 998.1}
	 * @param edited {@code today}, {@code 7d}, {@code 30d} or {@code year}
	 * @param from the first day of an edit-date range, such as
	 *        {@code 2026-06-01}
	 * @param to the last day of the range
	 * @param facets the counts to take, as a comma list of {@code type},
	 *        {@code author}, {@code class}, {@code client} and {@code matter},
	 *        and of property columns' ids
	 * @param zone the time zone the edit dates' days are in, as an IANA id
	 *        such as {@code Europe/London} (M6 R90: the app sends the
	 *        person's); none for the server's
	 * @param clock what now is, for {@code edited}; its zone is the server's,
	 *        which {@code zone} replaces
	 * @return the filters
	 * @throws ApiProblem {@code 400 bad-request} for a value it doesn't take
	 */
	static Filters of(List<String> type, String sort, String order, List<String> author, List<String> docClass,
			List<String> client, List<String> matter, String edited, String from, String to, String facets,
			String zone, Clock clock) {
		Set<String> types = values(type, "type");
		boolean foldersOnly = types.remove("folder");
		for (String kind : types)
			if (!FileKinds.isKind(kind))
				throw ApiProblem.badRequest("The type can be folder, or one of %s, not %s."
						.formatted(String.join(", ", FileKinds.KINDS), kind));

		Sort sorting = null;
		String propertySort = PropertyScope.isColumnId(sort) ? sort : null;
		if (StringUtils.isNotEmpty(sort) && propertySort == null) {
			sorting = SORTS.get(sort);
			if (sorting == null)
				throw ApiProblem.badRequest("The sort can be %s, or a property column's id such as p.invoiceno, not %s."
						.formatted(String.join(", ", SORTS.keySet()), sort));
		}
		if (order != null && !"asc".equals(order) && !"desc".equals(order))
			throw ApiProblem.badRequest("The order can be asc or desc, not %s.".formatted(order));

		Set<String> clients = values(client, "client");
		for (String number : clients)
			if (!CLIENT.matcher(number).matches())
				throw ApiProblem.badRequest("A client is its number, such as 998, not %s.".formatted(number));
		Set<String> matters = values(matter, "matter");
		for (String number : matters)
			if (!MATTER.matcher(number).matches())
				throw ApiProblem.badRequest(
						"A matter is its client's number and its own, such as 998.1, not %s.".formatted(number));

		ZoneId days = zone(zone);
		boolean descending = "desc".equals(order);
		ListingQuery query = new ListingQuery(sorting, descending && propertySort == null, types, values(author, "author"),
				values(docClass, "class"), clients, matters,
				edited(edited, from, to, days == null ? clock : clock.withZone(days), days), 0, 0, null, null);

		Set<String> propertyCounts = new LinkedHashSet<>();
		Set<String> counts = facets(facets, propertyCounts);
		if (foldersOnly && (!types.isEmpty() || query.filtered() || !counts.isEmpty()))
			throw foldersTakeNone();
		return new Filters(query, foldersOnly, counts, propertySort, descending,
				Collections.unmodifiableSet(propertyCounts));
	}

	private static ApiProblem foldersTakeNone() {
		return ApiProblem.badRequest("type=folder lists the subfolders alone, which take no filters or facets.");
	}

	/**
	 * @param query the request's query parameters
	 * @return whether the request filters by or counts a custom property,
	 *         offered or not
	 */
	boolean narrowsByAProperty(MultivaluedMap<String, String> query) {
		return !propertyFacets.isEmpty()
				|| query.keySet().stream().anyMatch(name -> name.startsWith(PropertyScope.COLUMN_PREFIX));
	}

	/**
	 * @param offered the columns the list offers
	 * @return the query, sorted by the property asked for if it's among them.
	 *         One that isn't, as from a bookmark made before its Class was
	 *         unticked, sorts as if no sort and no order were given.
	 */
	ListingQuery sortedAmong(List<PropertyColumn> offered) {
		return offered.stream().filter(column -> column.id().equals(propertySort)).findFirst()
				.map(column -> query.sortedBy(column, descending)).orElse(query);
	}

	/**
	 * As {@link #sortedAmong}, for a list whose documents come from anywhere,
	 * which offers every property ({@link PropertyScope#allOffered}, asked
	 * only when the sort is by one)
	 */
	ListingQuery sortedByAny() {
		return propertySort == null ? query : sortedAmong(columns(PropertyScope.get().allOffered()));
	}

	/** @return the columns alone, without the Classes each is limited to */
	static List<PropertyColumn> columns(OfferedColumns offered) {
		return offered.columns().stream().map(OfferedColumns.Offered::column).toList();
	}

	/**
	 * Reads the property filters, each a parameter named by its column's id,
	 * alone or with a suffix: {@code p.supplier=A}, {@code p.amount.min=500}
	 * (the property filters design, sections 5.1 to 5.4). A parameter or a
	 * facet of a property that isn't offered is ignored, whatever it holds,
	 * and so is a facet of a kind with no tick list.
	 *
	 * @param query the request's query parameters
	 * @param offered the columns the folder offers, or a search for the
	 *        Classes it filters by
	 * @return the filters and the counts asked for
	 * @throws ApiProblem {@code 400 bad-request}, naming the parameter, for a
	 *         value or a suffix the property's kind doesn't take, a range that
	 *         ends before it starts, and more than {@link #MAX_PROPERTIES}
	 *         properties; and for any filter or count of
	 *         {@code type=folder}
	 */
	OfProperties properties(MultivaluedMap<String, String> query, List<PropertyColumn> offered) {
		Map<String, Map<String, List<String>>> given = new LinkedHashMap<>();
		query.forEach((name, values) -> {
			Matcher parameter = PROPERTY.matcher(name);
			if (parameter.matches())
				given.computeIfAbsent(parameter.group(1), id -> new LinkedHashMap<>())
						.put(StringUtils.defaultString(parameter.group(2)), values);
		});

		List<PropertyFilter> filters = new ArrayList<>();
		List<PropertyColumn> counted = new ArrayList<>();
		for (PropertyColumn column : offered) {
			Map<String, List<String>> forms = given.get(column.id());
			if (forms != null) {
				if (filters.size() == MAX_PROPERTIES)
					throw ApiProblem.badRequest("A list filters by %d properties at most, and %s is one more."
							.formatted(MAX_PROPERTIES, column.id()));
				filters.add(filter(column, forms));
			}
			if (propertyFacets.contains(column.id()) && ticks(column))
				counted.add(column);
		}
		if (foldersOnly && (!filters.isEmpty() || !counted.isEmpty()))
			throw foldersTakeNone();
		return new OfProperties(filters, counted);
	}

	/**
	 * @return whether the property's filter is a list of its values to tick,
	 *         which can be counted: a List's, a Person's and a Yes or No's
	 */
	private static boolean ticks(PropertyColumn column) {
		return switch (column.type()) {
		case STRING -> column.list();
		case USER, BOOLEAN -> true;
		default -> false;
		};
	}

	/**
	 * @param forms the property's parameters, by suffix, such as {@code .min};
	 *        empty for the one that is its id alone
	 */
	private static PropertyFilter filter(PropertyColumn column, Map<String, List<String>> forms) {
		String id = column.id();
		if (ticks(column)) {
			check(id, forms, Set.of("", ".none"));
			Set<String> values = new LinkedHashSet<>();
			for (String value : forms.getOrDefault("", List.of()))
				values.add(filled(id, value));
			if (column.type() == Attribute.Type.BOOLEAN)
				for (String value : values)
					if (!PropertyFilter.YES.equals(value) && !PropertyFilter.NO.equals(value))
						throw ApiProblem.badRequest("%s can be yes or no, not %s.".formatted(id, value));
			String none = once(id, forms, ".none");
			if (none != null && !"true".equals(none))
				throw ApiProblem.badRequest("%s.none can only be true, not %s.".formatted(id, none));
			return PropertyFilter.values(column, values, none != null);
		}
		return switch (column.type()) {
		case INTEGER, DOUBLE -> {
			check(id, forms, Set.of(".min", ".max"));
			BigDecimal min = number(id, forms, ".min");
			BigDecimal max = number(id, forms, ".max");
			if (min != null && max != null && min.compareTo(max) > 0)
				throw ApiProblem.badRequest("%1$s.max can't be less than %1$s.min.".formatted(id));
			yield PropertyFilter.numbers(column, min, max);
		}
		case DATE -> {
			check(id, forms, Set.of(".from", ".to"));
			LocalDate from = propertyDay(id, forms, ".from");
			LocalDate to = propertyDay(id, forms, ".to");
			if (from != null && to != null && from.isAfter(to))
				throw ApiProblem.badRequest("%1$s.to can't be before %1$s.from.".formatted(id));
			yield PropertyFilter.days(column, from, to);
		}
		default -> {
			check(id, forms, Set.of(""));
			String text = once(id, forms, "");
			if (text.codePointCount(0, text.length()) > MAX_TEXT)
				throw ApiProblem.badRequest("%s can't be longer than %d characters.".formatted(id, MAX_TEXT));
			yield PropertyFilter.text(column, text);
		}
		};
	}

	/**
	 * @throws ApiProblem {@code 400} for a suffix the property's kind doesn't
	 *         take, its id alone among them
	 */
	private static void check(String id, Map<String, List<String>> forms, Set<String> taken) {
		for (String suffix : forms.keySet())
			if (!taken.contains(suffix))
				throw ApiProblem.badRequest("%s%s isn't a filter this property takes.".formatted(id, suffix));
	}

	/**
	 * @return the parameter's one value, without whitespace around it, or null
	 *         if it wasn't given
	 * @throws ApiProblem {@code 400} for a blank one, or more than one
	 */
	private static String once(String id, Map<String, List<String>> forms, String suffix) {
		List<String> values = forms.get(suffix);
		if (values == null)
			return null;
		if (values.size() != 1)
			throw ApiProblem.badRequest("Give %s%s once.".formatted(id, suffix));
		return filled(id + suffix, values.get(0));
	}

	/** As {@link PropertyFilter} strips a text, so that what isn't blank here isn't there */
	private static String filled(String name, String value) {
		String stripped = StringUtils.stripToEmpty(value);
		if (stripped.isEmpty())
			throw ApiProblem.badRequest("%s can't be empty.".formatted(name));
		return stripped;
	}

	private static BigDecimal number(String id, Map<String, List<String>> forms, String suffix) {
		String value = once(id, forms, suffix);
		if (value == null)
			return null;
		if (value.length() > MAX_NUMBER || !NUMBER.matcher(value).matches())
			throw ApiProblem.badRequest("%s%s is a decimal number of at most %d characters, such as 1250.5, not %s."
					.formatted(id, suffix, MAX_NUMBER, value));
		return new BigDecimal(value);
	}

	private static LocalDate propertyDay(String id, Map<String, List<String>> forms, String suffix) {
		String value = once(id, forms, suffix);
		if (value == null)
			return null;
		try {
			if (DAY.matcher(value).matches())
				return LocalDate.parse(value);
		} catch (DateTimeParseException e) {
			// A day no month has, refused as any other text is
		}
		throw ApiProblem.badRequest("%s%s is a day, such as 2026-03-01, not %s.".formatted(id, suffix, value));
	}

	private static Map<String, Sort> sorts() {
		Map<String, Sort> sorts = new LinkedHashMap<>();
		sorts.put("title", Sort.TITLE);
		sorts.put("docNumber", Sort.DOC_NUMBER);
		sorts.put("version", Sort.VERSION);
		sorts.put("author", Sort.AUTHOR);
		sorts.put("edited", Sort.EDITED);
		sorts.put("matter", Sort.MATTER);
		sorts.put("client", Sort.CLIENT);
		sorts.put("location", Sort.LOCATION);
		sorts.put("filed", Sort.FILED);
		sorts.put("size", Sort.SIZE);
		sorts.put("type", Sort.TYPE);
		sorts.put("class", Sort.CLASS);
		sorts.put("subclass", Sort.SUBCLASS);
		sorts.put("typist", Sort.TYPIST);
		sorts.put("from", Sort.FROM);
		sorts.put("to", Sort.TO);
		sorts.put("sent", Sort.SENT);
		return Collections.unmodifiableMap(sorts);
	}

	/**
	 * @return the parameter's values, trimmed, without repeats
	 * @throws ApiProblem {@code 400} for an empty one
	 */
	static Set<String> values(List<String> given, String name) {
		Set<String> values = new LinkedHashSet<>();
		if (given == null)
			return values;
		for (String value : given) {
			String trimmed = StringUtils.trimToEmpty(value);
			if (trimmed.isEmpty())
				throw ApiProblem.badRequest("The %s can't be empty.".formatted(name));
			values.add(trimmed);
		}
		return values;
	}

	/**
	 * @return the zone, or null for none
	 * @throws ApiProblem {@code 400} for one {@link ZoneId#of} refuses
	 */
	private static ZoneId zone(String zone) {
		return Zones.parse(zone);
	}

	private static Edited edited(String preset, String from, String to, Clock clock, ZoneId zone) {
		boolean range = StringUtils.isNotEmpty(from) || StringUtils.isNotEmpty(to);
		if (StringUtils.isNotEmpty(preset)) {
			if (range)
				throw ApiProblem.badRequest("Give edited, or from and to, not both.");
			if (!EDITED.contains(preset))
				throw ApiProblem.badRequest(
						"The edited filter can be today, 7d, 30d or year, not %s; or give from and to.".formatted(preset));
			return Edited.preset(preset, clock);
		}
		if (!range)
			return null;
		LocalDate first = day(from, "from");
		LocalDate last = day(to, "to");
		if (first != null && last != null && first.isAfter(last))
			throw ApiProblem.badRequest("The edit dates can't end before they start.");
		return new Edited(first, last, zone);
	}

	private static LocalDate day(String value, String name) {
		if (StringUtils.isEmpty(value))
			return null;
		try {
			return LocalDate.parse(value);
		} catch (DateTimeParseException e) {
			throw ApiProblem.badRequest("The %s date is a day, such as 2026-06-01, not %s.".formatted(name, value));
		}
	}

	/**
	 * @param properties gets the property columns' ids among them
	 * @return the others, in {@link Facets#NAMES}' order
	 */
	private static Set<String> facets(String facets, Set<String> properties) {
		Set<String> asked = new LinkedHashSet<>();
		if (StringUtils.isBlank(facets))
			return asked;
		for (String name : facets.split(",", -1)) {
			String trimmed = name.trim();
			if (trimmed.isEmpty())
				continue;
			if (PropertyScope.isColumnId(trimmed)) {
				properties.add(trimmed);
				continue;
			}
			if (!Facets.NAMES.contains(trimmed))
				throw ApiProblem.badRequest("The facets can be %s, or a property column's id such as p.supplier, not %s."
						.formatted(String.join(", ", Facets.NAMES), trimmed));
			asked.add(trimmed);
		}
		Set<String> ordered = new LinkedHashSet<>();
		for (String name : Facets.NAMES)
			if (asked.contains(name))
				ordered.add(name);
		return Collections.unmodifiableSet(ordered);
	}
}
