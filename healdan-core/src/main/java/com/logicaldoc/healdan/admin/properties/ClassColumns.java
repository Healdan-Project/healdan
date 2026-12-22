// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.properties;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Predicate;
import java.util.stream.Collectors;

import javax.sql.DataSource;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.logicaldoc.core.PersistenceException;
import com.logicaldoc.core.metadata.Attribute;
import com.logicaldoc.core.metadata.AttributeOption;
import com.logicaldoc.core.metadata.AttributeOptionDAO;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.healdan.HealdanConstants;
import com.logicaldoc.healdan.admin.AdminArea;
import com.logicaldoc.healdan.admin.AdminEvent;
import com.logicaldoc.healdan.admin.AdminEvent.Change;
import com.logicaldoc.healdan.admin.AdminEvents;
import com.logicaldoc.healdan.admin.FieldRefusal;
import com.logicaldoc.healdan.admin.settings.SettingsSave;
import com.logicaldoc.healdan.profile.ProfileSchema;
import com.logicaldoc.healdan.profile.PropertyColumn;
import com.logicaldoc.healdan.profile.PropertyScope;
import com.logicaldoc.healdan.util.Transactions;
import com.logicaldoc.util.spring.Context;

/**
 * The columns a folder of a Class shows (the columns-by-Class design, section 5): for a Class, an ordered list of
 * the column ids the app knows ({@link #IDS}) and those of the Class's properties
 * ({@link PropertyScope#columnsFor}), kept in {@code hd_class_columns} by the Class's word. {@code title} is
 * always shown and always first, so it's put first when a list leaves it out. A Class with no row has no layout of
 * its own. It checks nobody's rights: that's the route's.
 * <p>
 * A change runs under {@link SettingsSave#alone}, as a Class's rename and removal do, so neither races it, and is
 * one transaction: the Class found, the write, the record (area {@code SETTINGS}, target kind {@code class}).
 * Reading never throws because of what a row holds: an id the app doesn't know is ignored, as is a property's whose
 * property is gone or no longer applies to the Class (the row keeps it until the next save), a row that isn't a list
 * of text or has no known id is no layout, and such a row is logged once for each Class and content, naming the Class,
 * as it's read at every open of a folder of that Class.
 */
@Component
public class ClassColumns {

	/** The column ids, in the order the app lists them */
	public static final List<String> IDS = List.of("title", "docNumber", "version", "author", "edited", "matter",
			"client", "location", "filed", "size", "type", "class", "subclass", "typist", "from", "to", "sent");

	/** The id every layout starts with */
	static final String TITLE = "title";

	/** The form's field a refusal names */
	static final String FIELD = "columns";

	static final String SET = "class.columns-set";

	static final String CLEARED = "class.columns-cleared";

	private static final Logger log = LoggerFactory.getLogger(ClassColumns.class);

	private static final ObjectMapper JSON = new ObjectMapper();

	private final SettingsSave settingsSave;

	private final AdminEvents events;

	private final PropertyScope scope;

	private final TransactionTemplate transactions;

	private final JdbcTemplate jdbc;

	/** The unusable rows already warned of, each as its Class and its content: a handful at most */
	private final Set<List<String>> warned = ConcurrentHashMap.newKeySet();

	@Autowired
	public ClassColumns(SettingsSave settingsSave, AdminEvents events, PropertyScope scope,
			PlatformTransactionManager transactionManager, DataSource dataSource) {
		this.settingsSave = settingsSave;
		this.events = events;
		this.scope = scope;
		this.transactions = new TransactionTemplate(transactionManager);
		this.jdbc = new JdbcTemplate(dataSource);
	}

	/**
	 * @return the bean in the application context
	 */
	public static ClassColumns get() {
		return Context.get(ClassColumns.class);
	}

	/**
	 * @return every Class with a layout, by its word, each with its known ids in order; a Class whose row is unusable
	 *         isn't in it
	 */
	public Map<String, List<String>> all() {
		Map<String, List<String>> all = new LinkedHashMap<>();
		jdbc.query("select hd_docclass, hd_columns from hd_class_columns order by hd_docclass", rs -> {
			String docClass = rs.getString(1);
			read(docClass, rs.getString(2)).ifPresent(list -> all.put(docClass, list));
		});
		return all;
	}

	/**
	 * @param docClass a Class's word, exactly as the list holds it
	 * @return its layout, or empty for none, for no Class and for a row that holds no known id
	 */
	public Optional<List<String>> of(String docClass) {
		if (docClass == null)
			return Optional.empty();
		return jdbc.query("select hd_columns from hd_class_columns where hd_docclass = ?",
				rs -> rs.next() ? read(docClass, rs.getString(1)) : Optional.<List<String>>empty(), docClass);
	}

	/**
	 * Gives a Class a layout, in the order given, with the title first. What's stored is what's given, so a property id
	 * the row held but no read showed goes.
	 *
	 * @param docClass the Class's word, exactly as the list holds it
	 * @param columns the ids, each one of {@link #IDS} or of a column of the Class's properties, none twice
	 * @param actor who sets it
	 * @throws NotFound if there's no such Class
	 * @throws FieldRefusal ({@code columns}) for no ids, an unknown id, an id twice or a null
	 * @throws PersistenceException if it can't be stored
	 */
	public void set(String docClass, List<String> columns, User actor) throws PersistenceException {
		Objects.requireNonNull(actor, "actor");
		settingsSave.alone(() -> {
			Transactions.run(transactions, () -> {
				String word = classWord(docClass);
				List<String> clean = check(word, columns);
				List<String> before = of(word).orElse(null);
				// Written even if it's what a read shows, as the row may hold an id that read dropped
				jdbc.update("""
						insert into hd_class_columns (hd_docclass, hd_columns) values (?, ?)
						on conflict (hd_docclass) do update set hd_columns = excluded.hd_columns
						""", word, write(clean));
				if (!clean.equals(before))
					record(SET, word, before, clean, actor);
				return null;
			});
			return null;
		});
	}

	/**
	 * Takes a Class's layout away, so its folders show the firm's default; a Class with none changes nothing.
	 *
	 * @param docClass the Class's word, exactly as the list holds it
	 * @param actor who clears it
	 * @throws NotFound if there's no such Class
	 * @throws PersistenceException if it can't be stored
	 */
	public void clear(String docClass, User actor) throws PersistenceException {
		Objects.requireNonNull(actor, "actor");
		settingsSave.alone(() -> {
			Transactions.run(transactions, () -> {
				String word = classWord(docClass);
				List<String> before = of(word).orElse(null);
				int removed = jdbc.update("delete from hd_class_columns where hd_docclass = ?", word);
				if (removed > 0)
					record(CLEARED, word, before, null, actor);
				return null;
			});
			return null;
		});
	}

	/**
	 * A Class was renamed: its layout goes with it, over any row left under the new word, so the update never meets a
	 * taken key and fails the rename's transaction. For the rename's transaction; nothing is recorded here.
	 */
	void renamed(String from, String to) {
		if (Objects.equals(from, to))
			return;
		jdbc.update("delete from hd_class_columns where hd_docclass = ?", to);
		jdbc.update("update hd_class_columns set hd_docclass = ? where hd_docclass = ?", to, from);
	}

	/** A Class was removed: its layout goes with it. For the removal's transaction; nothing is recorded here. */
	void removed(String docClass) {
		jdbc.update("delete from hd_class_columns where hd_docclass = ?", docClass);
	}

	/** @return the word of the Class the list holds under exactly this word */
	private static String classWord(String docClass) throws PersistenceException {
		Attribute attribute = ProfileSchema.get().template().getAttribute(HealdanConstants.ATTR_DOCCLASS);
		if (attribute == null || attribute.getSetId() == null)
			throw new IllegalStateException("The profile's Class has no list");
		return AttributeOptionDAO.get()
				.findByAttribute(attribute.getSetId(), HealdanConstants.ATTR_DOCCLASS).stream()
				.map(AttributeOption::getValue).filter(v -> Objects.equals(v, docClass)).findFirst()
				.orElseThrow(() -> new NotFound(
						"There's no Class named %s. Someone may have renamed or removed it meanwhile."
								.formatted(docClass)));
	}

	/**
	 * @return the ids as stored: the title first, then the rest in the order given
	 * @throws FieldRefusal if there are none, one's null or unknown, or one's given twice
	 */
	private List<String> check(String docClass, List<String> columns) throws FieldRefusal {
		if (columns == null || columns.isEmpty())
			throw refusal(FieldRefusal.REQUIRED, "Choose at least one column.");
		Set<String> seen = new LinkedHashSet<>();
		Predicate<String> offered = offered(docClass, columns);
		for (String id : columns) {
			if (id == null || !offered.test(id))
				throw refusal(FieldRefusal.INVALID, "A column must be one of the columns Healdan offers.");
			if (!seen.add(id))
				throw refusal(FieldRefusal.INVALID, "A column can be listed once only.");
		}
		List<String> clean = new ArrayList<>();
		clean.add(TITLE);
		seen.stream().filter(id -> !TITLE.equals(id)).forEach(clean::add);
		return clean;
	}

	/**
	 * @return whether an id is a column of the Class: one of {@link #IDS}, or of one of its properties. The properties
	 *         are read only if the ids given hold one.
	 */
	private Predicate<String> offered(String docClass, List<String> ids) {
		Set<String> properties = ids.stream().anyMatch(PropertyScope::isColumnId)
				? scope.columnsFor(docClass).stream().map(PropertyColumn::id).collect(Collectors.toSet())
				: Set.of();
		return id -> IDS.contains(id) || properties.contains(id);
	}

	private static FieldRefusal refusal(String code, String message) {
		return new FieldRefusal(List.of(new FieldRefusal.Field(FIELD, code, message)));
	}

	/**
	 * @return the row's known ids, once each, the title first; empty, with a warning the first time, if there's no
	 *         layout in it
	 */
	private Optional<List<String>> read(String docClass, String json) {
		try {
			JsonNode node = JSON.readTree(json);
			if (node != null && node.isArray()) {
				List<String> stored = new ArrayList<>();
				for (JsonNode element : node)
					if (element.isTextual())
						stored.add(element.asText());
				Set<String> known = stored.stream().filter(offered(docClass, stored))
						.filter(id -> !TITLE.equals(id)).collect(Collectors.toCollection(LinkedHashSet::new));
				if (!known.isEmpty() || hasTitle(node)) {
					List<String> list = new ArrayList<>();
					list.add(TITLE);
					list.addAll(known);
					return Optional.of(list);
				}
			}
		} catch (JsonProcessingException e) {
			// Handled with the other unusable rows below
		}
		if (warned.add(Arrays.asList(docClass, json)))
			log.warn("The column layout stored for the Class {} holds no column Healdan knows; it's ignored.",
					docClass);
		return Optional.empty();
	}

	private static boolean hasTitle(JsonNode array) {
		for (JsonNode element : array)
			if (element.isTextual() && TITLE.equals(element.asText()))
				return true;
		return false;
	}

	private static String write(List<String> columns) {
		try {
			return JSON.writeValueAsString(columns);
		} catch (JsonProcessingException e) {
			throw new IllegalStateException(e);
		}
	}

	private void record(String action, String docClass, List<String> before, List<String> after, User actor) {
		Map<String, Change> changes = new LinkedHashMap<>();
		changes.put(FIELD, new Change(before == null ? null : String.join(", ", before),
				after == null ? null : String.join(", ", after)));
		events.record(new AdminEvent(AdminArea.SETTINGS, action, ClassOptions.CLASS_KIND, null, docClass, changes),
				actor);
	}
}
