// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.profile;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import javax.sql.DataSource;

import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.logicaldoc.core.metadata.Attribute;
import com.logicaldoc.healdan.setting.HealdanSettings;
import com.logicaldoc.util.spring.Context;

/**
 * Which Classes a property applies to (the properties-by-Class design, sections 5.1 and 5.2). This is the only code
 * that reads or writes {@code hd_property_classes}, and the only place that decides whether a property applies.
 * <p>
 * A built-in property applies to every Class, and so does a custom one with no row. A row holds the Classes' words, a
 * JSON array compared exactly, and applies to those only; an empty one applies to none. An object with a blank Class
 * has the Default Class, read at the time of asking.
 * <p>
 * Nothing is cached: {@link #all()} and {@link #classesOf} each read the table once, so a caller with many rows to
 * judge uses the first once ({@link #covers} judges what it gave), and a query asks it in SQL ({@link #condition}).
 * Statements join the caller's transaction. Reading never throws because of what a row holds: a row that isn't a JSON
 * array of text counts as no row, is left as it is, and is logged once for each property and content. It checks neither
 * rights nor words: that's the caller's.
 * <p>
 * It also says which of a Class's properties can be a list column ({@link #columnsFor}),
 * and which a list that mixes Classes offers ({@link #offeredFor}, {@link #allOffered}); and which properties, built-in
 * ones too, a search folder's rule can name ({@link #forRule}, {@link #forAnyRule}).
 */
@Component
public class PropertyScope {

	/** What a property's column id starts with, before its internal name; no built-in column id holds a dot */
	public static final String COLUMN_PREFIX = "p.";

	/**
	 * A name a column id can carry. {@code CustomProperties} makes no other, but LogicalDOC's editor could once take
	 * capitals and underscores, and such a property is never a column.
	 */
	private static final Pattern COLUMN_NAME = Pattern.compile("[a-z0-9]+");

	/** Every character {@code StringUtils.isBlank} takes for blank, all of them in Unicode's first plane */
	public static final String BLANK = IntStream.rangeClosed(Character.MIN_VALUE, Character.MAX_VALUE)
			.filter(Character::isWhitespace).mapToObj(Character::toString).collect(Collectors.joining());

	/** The parameter {@link #isBlank} reads {@link #BLANK} from */
	public static final String BLANK_PARAM = "scopeblank";

	private static final Logger log = LoggerFactory.getLogger(PropertyScope.class);

	private static final ObjectMapper JSON = new ObjectMapper();

	private final ProfileSchema schema;

	private final NamedParameterJdbcTemplate jdbc;

	/** The unusable rows already warned of, each as its property and its content: a handful at most */
	private final Set<List<String>> warned = ConcurrentHashMap.newKeySet();

	@Autowired
	public PropertyScope(ProfileSchema schema, DataSource dataSource) {
		this.schema = schema;
		this.jdbc = new NamedParameterJdbcTemplate(dataSource);
	}

	/**
	 * @return the bean in the application context
	 */
	public static PropertyScope get() {
		return Context.get(PropertyScope.class);
	}

	/**
	 * @param property a property's internal name
	 * @param docClass an object's stored Class; blank means the Default Class
	 * @return true for a built-in property, a custom one with no row, and one whose row lists the Class
	 */
	public boolean applies(String property, String docClass) {
		return covers(classesOf(property), docClass);
	}

	/**
	 * The question {@link #applies} answers, for a caller that has read {@link #all()}.
	 *
	 * @param classes the Classes a property applies to, as {@link #all()} gives them; null for every Class
	 * @param docClass an object's stored Class; blank means the Default Class
	 * @return true if the property applies to it
	 */
	public boolean covers(List<String> classes, String docClass) {
		return classes == null || classes.contains(classOf(docClass));
	}

	/**
	 * The question {@link #covers} answers, asked in SQL of each row, for a query that can't read them all first.
	 *
	 * @param classes the Classes a property applies to, as {@link #classesOf} gives them; not null, as a property of
	 *        every Class needs no condition
	 * @param docClass the SQL expression of an object's stored Class
	 * @param params gets what the condition binds
	 * @param name the parameter the Classes are bound as, which no other condition of the query has
	 * @return a condition, never null in SQL, that holds where the property applies
	 */
	public String condition(List<String> classes, String docClass, MapSqlParameterSource params, String name) {
		return condition(classes, docClass, params, name, BLANK_PARAM);
	}

	/**
	 * As {@link #condition(List, String, MapSqlParameterSource, String)}, for a query whose parameters' names are all
	 * the caller's.
	 *
	 * @param blankName the parameter {@link #BLANK} is bound as
	 */
	public String condition(List<String> classes, String docClass, MapSqlParameterSource params, String name,
			String blankName) {
		if (classes.isEmpty())
			return "false";
		params.addValue(blankName, BLANK).addValue(name, classes);
		return "case when %3$s then %2$s else %1$s in (:%4$s) end".formatted(docClass, covers(classes, null),
				isBlank(docClass, blankName), name);
	}

	/**
	 * {@code StringUtils.isBlank} in SQL, for a query that gives a blank Class the Default Class itself. The caller
	 * binds {@link #BLANK} as {@link #BLANK_PARAM}.
	 *
	 * @param docClass the SQL expression of an object's stored Class
	 * @return a condition, never null in SQL, that holds where it's missing or blank
	 */
	public static String isBlank(String docClass) {
		return isBlank(docClass, BLANK_PARAM);
	}

	private static String isBlank(String docClass, String blankName) {
		return "btrim(coalesce(%s, ''), :%s) = ''".formatted(docClass, blankName);
	}

	/**
	 * @param property a property's internal name
	 * @return the Classes it applies to, empty for No Class; null for every Class
	 */
	public List<String> classesOf(String property) {
		return all().get(property);
	}

	/**
	 * @return the custom properties that have a row, by name, each with its Classes
	 */
	public Map<String, List<String>> all() {
		Map<String, List<String>> all = new LinkedHashMap<>();
		jdbc.query("select hd_property, hd_classes from hd_property_classes order by hd_property", rs -> {
			String property = rs.getString(1);
			List<String> classes = schema.isBuiltIn(property) ? null : read(property, rs.getString(2));
			if (classes != null)
				all.put(property, classes);
		});
		return all;
	}

	/**
	 * @param id a column id
	 * @return true if it has a property column's form, {@code ^p\.[a-z0-9]+$}, whether or not there's such a property
	 */
	public static boolean isColumnId(String id) {
		return id != null && id.startsWith(COLUMN_PREFIX)
				&& COLUMN_NAME.matcher(id.substring(COLUMN_PREFIX.length())).matches();
	}

	/**
	 * @param docClass a Class's word; blank means the Default Class
	 * @return the columns a list of that Class can show for its properties, in the profile's order: each custom
	 *         property of a kind Healdan offers ({@link PropertyKind}) that applies to the Class, that LogicalDOC's
	 *         editor didn't mark hidden, as {@link ProfileView} shows none, and whose name a column id can carry
	 */
	public List<PropertyColumn> columnsFor(String docClass) {
		return columnsForEach(Collections.singletonList(docClass)).get(docClass);
	}

	/**
	 * {@link #columnsFor} of many Classes, with one read of the profile and one of the properties' Classes.
	 *
	 * @param docClasses Classes' words
	 * @return each one's columns, by the word given
	 */
	public Map<String, List<PropertyColumn>> columnsForEach(Collection<String> docClasses) {
		Map<String, List<String>> limited = all();
		List<PropertyColumn> offered = columns();
		Map<String, List<PropertyColumn>> columns = new LinkedHashMap<>();
		for (String docClass : docClasses)
			columns.put(docClass,
					offered.stream().filter(column -> covers(limited.get(column.name()), docClass)).toList());
		return columns;
	}

	/**
	 * The columns offered for some Classes together, where a list mixes them (the property search filters design,
	 * section 4): each property that applies to every Class, and each limited to Classes with one of these among them.
	 * One read of the profile and one of the properties' Classes.
	 *
	 * @param classes Classes' words, none for the properties of every Class alone; a blank one means the Default Class,
	 *        and one that doesn't exist offers nothing of its own
	 * @return the columns, by the rules of {@link #columnsFor} and in its order, each with its Classes
	 */
	public OfferedColumns offeredFor(Collection<String> classes) {
		return offeredFor(classes, columns());
	}

	private OfferedColumns offeredFor(Collection<String> classes, List<PropertyColumn> columns) {
		Map<String, List<String>> limits = all();
		List<OfferedColumns.Offered> offered = new ArrayList<>();
		boolean limited = false;
		for (PropertyColumn column : columns) {
			List<String> only = limits.get(column.name());
			// One of No Class can't be offered, whatever Class is named
			limited |= only != null && !only.isEmpty();
			if (only == null || classes.stream().anyMatch(docClass -> covers(only, docClass)))
				offered.add(new OfferedColumns.Offered(column, only));
		}
		return new OfferedColumns(offered, limited);
	}

	/**
	 * The columns offered for at least one Class, where a list takes documents of any (the property columns in mixed
	 * lists design, section 4): every property but those of No Class. One read of the profile and one of the
	 * properties' Classes.
	 *
	 * @return the columns, by the rules of {@link #columnsFor} and in its order, each with its Classes; never
	 *         {@code limited}, as naming a Class could add none
	 */
	public OfferedColumns allOffered() {
		return allOffered(columns());
	}

	private OfferedColumns allOffered(List<PropertyColumn> columns) {
		Map<String, List<String>> limits = all();
		return new OfferedColumns(
				columns.stream().map(column -> new OfferedColumns.Offered(column, limits.get(column.name())))
						.filter(offered -> offered.classes() == null || !offered.classes().isEmpty()).toList(),
				false);
	}

	/**
	 * The properties a search folder's rule can hold a condition on (the built-in property conditions design, section 8).
	 * They're a list of their own, as no column, filter or search takes a built-in one. One read of the profile and one
	 * of the properties' Classes.
	 *
	 * @param docClass the rule's Class; null for none, which offers the custom properties of every Class alone
	 * @param emails whether the rule can list emails; false leaves out the properties only emails have
	 * @return the built-in properties, then those of emails only, then the custom ones as {@link #offeredFor} gives
	 *         them, each in the profile's order; a built-in one the profile hides or lacks is left out
	 */
	public List<RuleProperty> forRule(String docClass, boolean emails) {
		List<PropertyColumn> columns = ruleColumns();
		return withBuiltIn(emails, columns,
				offeredFor(docClass == null ? List.of() : List.of(docClass), custom(columns)));
	}

	/**
	 * @return the properties a rule of some Class and Kind can hold a condition on, in the order of {@link #forRule},
	 *         the custom ones as {@link #allOffered} gives them
	 */
	public List<RuleProperty> forAnyRule() {
		List<PropertyColumn> columns = ruleColumns();
		return withBuiltIn(true, columns, allOffered(custom(columns)));
	}

	/** @return the built-in properties a rule can name and the custom ones, from one read of the profile, in its order */
	private List<PropertyColumn> ruleColumns() {
		return columns(name -> !schema.isBuiltIn(name) || ProfileSchema.isInRules(name));
	}

	private List<PropertyColumn> custom(List<PropertyColumn> columns) {
		return columns.stream().filter(column -> !schema.isBuiltIn(column.name())).toList();
	}

	private List<RuleProperty> withBuiltIn(boolean emails, List<PropertyColumn> columns, OfferedColumns custom) {
		List<RuleProperty> properties = new ArrayList<>();
		List<PropertyColumn> builtIn = columns.stream().filter(column -> ProfileSchema.isInRules(column.name())).toList();
		for (boolean emailsOnly : emails ? new boolean[] { false, true } : new boolean[] { false })
			for (PropertyColumn column : builtIn)
				if (ProfileSchema.isEmailOnly(column.name()) == emailsOnly)
					properties.add(new RuleProperty(column, null, true, emailsOnly));
		for (OfferedColumns.Offered offered : custom.columns())
			properties.add(new RuleProperty(offered.column(), offered.classes(), false, false));
		return properties;
	}

	/** @return every custom property that can be a list column, whatever its Classes, in the profile's order */
	private List<PropertyColumn> columns() {
		return columns(name -> !schema.isBuiltIn(name));
	}

	/** @return the profile's properties with these names, of a kind Healdan offers, that aren't hidden, in its order */
	private List<PropertyColumn> columns(Predicate<String> named) {
		return schema.template().getTemplateAttributes().entrySet().stream()
				.filter(e -> named.test(e.getKey()) && !e.getValue().isHidden()
						&& COLUMN_NAME.matcher(e.getKey()).matches() && PropertyKind.of(e.getValue()) != null)
				.sorted(Comparator.comparingInt((Map.Entry<String, Attribute> e) -> e.getValue().getPosition())
						.thenComparing(Map.Entry::getKey))
				.map(e -> column(e.getKey(), e.getValue())).toList();
	}

	private static PropertyColumn column(String name, Attribute attribute) {
		return new PropertyColumn(COLUMN_PREFIX + name, name, StringUtils.defaultIfBlank(attribute.getLabel(), name),
				attribute.getType(), PropertyKind.of(attribute) == PropertyKind.LIST);
	}

	/**
	 * @param stored an object's stored Class
	 * @return it, or the Default Class if it's blank
	 */
	public String classOf(String stored) {
		return StringUtils.isBlank(stored) ? HealdanSettings.get().defaultClass() : stored;
	}

	/**
	 * Gives a property its Classes. Called only by {@code CustomProperties}, inside its lock and transaction.
	 *
	 * @param property the property's internal name
	 * @param classes the Classes' words, none for No Class; null for every Class, which deletes the row
	 */
	public void set(String property, List<String> classes) {
		if (classes == null) {
			removedProperty(property);
			return;
		}
		jdbc.update("""
				insert into hd_property_classes (hd_property, hd_classes) values (:property, :classes)
				on conflict (hd_property) do update set hd_classes = excluded.hd_classes
				""", new MapSqlParameterSource("property", property).addValue("classes", write(classes)));
	}

	/**
	 * A Class was renamed: every row that lists it lists the new word instead. Called only by {@code ClassOptions},
	 * inside its transaction.
	 *
	 * @param from the Class's old word
	 * @param to its new one
	 */
	public void renamed(String from, String to) {
		change(from, word -> to);
	}

	/**
	 * A Class was removed: every row that lists it stops doing so, and one left with no word applies to no Class.
	 * Called only by {@code ClassOptions}, inside its transaction.
	 *
	 * @param docClass the Class's word
	 */
	public void removedClass(String docClass) {
		change(docClass, word -> null);
	}

	/**
	 * A property was removed: its row goes. Called only by {@code CustomProperties}, inside its transaction.
	 *
	 * @param property the property's internal name
	 */
	public void removedProperty(String property) {
		jdbc.update("delete from hd_property_classes where hd_property = :property",
				new MapSqlParameterSource("property", property));
	}

	/** Rewrites each row that lists the word, with the word's replacement, or without it where that is null */
	private void change(String from, UnaryOperator<String> replacement) {
		all().forEach((property, classes) -> {
			if (!classes.contains(from))
				return;
			Set<String> changed = new LinkedHashSet<>();
			for (String word : classes) {
				String now = word.equals(from) ? replacement.apply(word) : word;
				if (now != null)
					changed.add(now);
			}
			set(property, new ArrayList<>(changed));
		});
	}

	/** @return the row's words, or null, with a warning the first time, if it isn't a JSON array of text */
	private List<String> read(String property, String json) {
		try {
			JsonNode node = JSON.readTree(json);
			if (node != null && node.isArray()) {
				List<String> words = new ArrayList<>();
				for (JsonNode element : node)
					if (element.isTextual())
						words.add(element.asText());
				if (words.size() == node.size())
					return words;
			}
		} catch (JsonProcessingException e) {
			// Handled with the other unusable rows below
		}
		if (warned.add(Arrays.asList(property, json)))
			log.warn("The Classes stored for the property {} aren't a list of text; it applies to every Class.",
					property);
		return null;
	}

	private static String write(List<String> classes) {
		try {
			return JSON.writeValueAsString(classes);
		} catch (JsonProcessingException e) {
			throw new IllegalStateException(e);
		}
	}
}
