// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.searchfolder;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

import javax.sql.DataSource;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.logicaldoc.core.PersistenceException;
import com.logicaldoc.healdan.HealdanConstants;
import com.logicaldoc.healdan.profile.ListWords;
import com.logicaldoc.healdan.searchfolder.SearchFolderRule.Kind;
import com.logicaldoc.util.spring.Context;

/**
 * Reads and writes the rules of the search folders, {@code hd_searchfolder},
 * with their conditions, {@code hd_searchfolder_property}. JDBC on CE's data
 * source, so it joins the caller's transaction.
 */
@Component
public class SearchFolderRuleDAO {

	/** The rule's fields as the routes name them, which a refusal of a word no list offers names */
	static final String CLASS_FIELD = "rule.docClass";

	static final String SUBCLASS_FIELD = "rule.docSubclass";

	private static final ObjectMapper JSON = new ObjectMapper();

	private static final TypeReference<LinkedHashSet<String>> VALUES = new TypeReference<>() {
	};

	private final JdbcTemplate jdbc;

	@Autowired
	public SearchFolderRuleDAO(DataSource dataSource) {
		this.jdbc = new JdbcTemplate(dataSource);
	}

	/**
	 * @return the bean
	 */
	public static SearchFolderRuleDAO get() {
		return Context.get(SearchFolderRuleDAO.class);
	}

	/**
	 * @param folderId a search folder
	 * @return its rule; none if it has no rule
	 */
	public Optional<SearchFolderRule> find(long folderId) {
		// One statement, so a rule read while it's saved never has another's conditions
		return jdbc.query("""
				select s.hd_days, s.hd_onlymine, s.hd_kind, s.hd_docclass, s.hd_docsubclass,
				       p.hd_property, p.hd_values, p.hd_none, p.hd_text, p.hd_min, p.hd_max, p.hd_from, p.hd_to
				  from hd_searchfolder s left join hd_searchfolder_property p on p.hd_folderid = s.hd_folderid
				 where s.hd_folderid = ?
				 order by p.hd_position
				""", rs -> {
			if (!rs.next())
				return Optional.empty();
			Integer days = rs.getObject("hd_days", Integer.class);
			boolean onlyMine = rs.getInt("hd_onlymine") == 1;
			Kind kind = Kind.valueOf(rs.getString("hd_kind"));
			String docClass = rs.getString("hd_docclass");
			String docSubclass = rs.getString("hd_docsubclass");
			List<RuleCondition> conditions = new ArrayList<>();
			do {
				if (rs.getString("hd_property") != null)
					conditions.add(condition(rs));
			} while (rs.next());
			return Optional.of(new SearchFolderRule(folderId, days, onlyMine, kind, docClass, docSubclass, conditions));
		}, folderId);
	}

	private static RuleCondition condition(ResultSet rs) throws SQLException {
		return new RuleCondition(rs.getString("hd_property"), read(rs.getString("hd_values")),
				rs.getInt("hd_none") == 1, rs.getString("hd_text"), rs.getBigDecimal("hd_min"),
				rs.getBigDecimal("hd_max"), rs.getObject("hd_from", LocalDate.class),
				rs.getObject("hd_to", LocalDate.class));
	}

	/**
	 * Saves a rule, replacing the search folder's rule if it has one, its conditions whole, in the caller's
	 * transaction, under the lists' lock shared: a Class or Subclass renamed meanwhile is saved renamed, and one the
	 * rule brings that no list offers is refused ({@link #follow}). A List's option renamed meanwhile is saved renamed
	 * too; else the conditions are saved as given, as {@link SearchFolderService} checks them.
	 *
	 * @param given the rule
	 * @throws com.logicaldoc.healdan.profile.NotOffered ({@code rule.docClass} or {@code rule.docSubclass}) for a word
	 *         no list offers that the stored rule doesn't hold
	 * @throws com.logicaldoc.healdan.profile.ListsChanging if a change of a list held the lock throughout
	 */
	public void save(SearchFolderRule given) throws PersistenceException {
		SearchFolderRule rule = follow(given);
		int updated = jdbc.update(
				"update hd_searchfolder set hd_days = ?, hd_onlymine = ?, hd_kind = ?, hd_docclass = ?, hd_docsubclass = ? where hd_folderid = ?",
				rule.days(), rule.onlyMine() ? 1 : 0, rule.kind().name(), rule.docClass(), rule.docSubclass(),
				rule.folderId());
		if (updated == 0)
			jdbc.update(
					"insert into hd_searchfolder (hd_folderid, hd_days, hd_onlymine, hd_kind, hd_docclass, hd_docsubclass) values (?, ?, ?, ?, ?, ?)",
					rule.folderId(), rule.days(), rule.onlyMine() ? 1 : 0, rule.kind().name(), rule.docClass(),
					rule.docSubclass());
		saveConditions(rule);
	}

	/**
	 * Takes the lists' lock shared until the caller's transaction ends, gives the rule the words renamed while the
	 * caller held it, and checks its Class and Subclass, as {@link #save} does: for a caller that checks the rest of the
	 * rule before it saves it, against properties and lists that then can't change.
	 *
	 * @param rule the rule, with its search folder's id; 0 for a new one
	 * @return the rule in the words of now
	 * @throws com.logicaldoc.healdan.profile.NotOffered as {@link #save} throws it
	 * @throws com.logicaldoc.healdan.profile.ListsChanging if a change of a list held the lock throughout
	 */
	SearchFolderRule follow(SearchFolderRule rule) throws PersistenceException {
		// A Class or Subclass renamed while the caller held it is written as renamed (ListWords)
		ListWords words = ListWords.get();
		words.share();
		String docClass = words.followClass(rule.docClass());
		String docSubclass = words.followSubclass(docClass, rule.docSubclass());
		SearchFolderRule followed = new SearchFolderRule(rule.folderId(), rule.days(), rule.onlyMine(), rule.kind(),
				docClass, docSubclass, rule.conditions().stream().map(condition -> follow(words, condition)).toList());
		// Only words the lists offer, where the rule brings them: one kept as it was, or that the firm holds, is never
		// refused (ListWords.held)
		SearchFolderRule stored = find(rule.folderId()).orElse(null);
		boolean sameClass = stored != null && Objects.equals(stored.docClass(), docClass);
		if (docClass != null && !sameClass && !words.classOffered(docClass)
				&& !words.held(HealdanConstants.ATTR_DOCCLASS, docClass))
			throw ListWords.notOffered(CLASS_FIELD, docClass);
		if (docSubclass != null && !(sameClass && Objects.equals(stored.docSubclass(), docSubclass))
				&& !words.subclassOffered(docClass, docSubclass)
				&& !words.heldPair(docClass, docSubclass))
			throw ListWords.subclassNotOffered(SUBCLASS_FIELD, docClass, docSubclass);
		return followed;
	}

	/** @return the condition with each value a List's option was renamed from as the option is now, held once */
	private static RuleCondition follow(ListWords words, RuleCondition condition) {
		Set<String> values = new LinkedHashSet<>();
		for (String value : condition.values())
			values.add(words.followChoice(condition.property(), value));
		return new RuleCondition(condition.property(), values, condition.none(), condition.text(), condition.min(),
				condition.max(), condition.from(), condition.to());
	}

	/** Replaces a rule's conditions, after its own row, whose lock keeps two saves of one rule from mixing theirs */
	private void saveConditions(SearchFolderRule rule) {
		jdbc.update("delete from hd_searchfolder_property where hd_folderid = ?", rule.folderId());
		int position = 0;
		for (RuleCondition condition : rule.conditions())
			jdbc.update("""
					insert into hd_searchfolder_property (hd_folderid, hd_property, hd_position, hd_none, hd_values,
					                                      hd_text, hd_min, hd_max, hd_from, hd_to)
					values (?, ?, ?, ?, ?, ?, ?, ?, ?, ?)
					""", rule.folderId(), condition.property(), position++, condition.none() ? 1 : 0,
					condition.values().isEmpty() ? null : write(condition.values()), condition.text(), condition.min(),
					condition.max(), condition.from(), condition.to());
	}

	/**
	 * Gives a search folder the rule of another with its conditions, replacing
	 * its own, in the caller's transaction; none if the other has none
	 *
	 * @param fromFolderId the search folder to copy from
	 * @param toFolderId the search folder to copy to
	 * @throws com.logicaldoc.healdan.profile.ListsChanging if a change of a list held the lock throughout
	 */
	public void copy(long fromFolderId, long toFolderId) throws PersistenceException {
		ListWords.get().share();
		jdbc.update("delete from hd_searchfolder where hd_folderid = ?", toFolderId);
		jdbc.update("""
				insert into hd_searchfolder (hd_folderid, hd_days, hd_onlymine, hd_kind, hd_docclass, hd_docsubclass)
				select ?, hd_days, hd_onlymine, hd_kind, hd_docclass, hd_docsubclass from hd_searchfolder where hd_folderid = ?
				""", toFolderId, fromFolderId);
		jdbc.update("delete from hd_searchfolder_property where hd_folderid = ?", toFolderId);
		jdbc.update("""
				insert into hd_searchfolder_property (hd_folderid, hd_property, hd_position, hd_none, hd_values,
				                                      hd_text, hd_min, hd_max, hd_from, hd_to)
				select ?, hd_property, hd_position, hd_none, hd_values, hd_text, hd_min, hd_max, hd_from, hd_to
				  from hd_searchfolder_property where hd_folderid = ?
				""", toFolderId, fromFolderId);
	}

	/**
	 * Renames a Class in every rule that names it, in the caller's transaction (Settings &gt; Properties' rename)
	 *
	 * @param from the old Class
	 * @param to the new Class
	 * @return how many rules it changed
	 */
	public int renameClass(String from, String to) {
		return jdbc.update("update hd_searchfolder set hd_docclass = ? where hd_docclass = ?", to, from);
	}

	/**
	 * Renames a Class's Subclass in every rule that names both, in the caller's transaction
	 *
	 * @param docClass the Class
	 * @param from the old Subclass
	 * @param to the new Subclass
	 * @return how many rules it changed
	 */
	public int renameSubclass(String docClass, String from, String to) {
		return jdbc.update("update hd_searchfolder set hd_docsubclass = ? where hd_docclass = ? and hd_docsubclass = ?",
				to, docClass, from);
	}

	/**
	 * Renames a value in every condition on a property that holds it, in the caller's transaction (Settings &gt;
	 * Properties' rename of a List's option). A condition that holds the new value too then holds it once. It reads the
	 * conditions, then writes them, so the caller holds the lists' lock exclusive ({@link ListWords#tryHoldForChange}),
	 * which no save of a rule shares meanwhile.
	 *
	 * @param property the property's internal name
	 * @param from the old value
	 * @param to the new value
	 * @return how many rules it changed
	 */
	public int renameValue(String property, String from, String to) {
		record Held(long folderId, Set<String> values) {
		}
		List<Held> held = jdbc.query("""
				select hd_folderid, hd_values from hd_searchfolder_property
				 where hd_property = ? and hd_values is not null
				 order by hd_folderid
				""", (rs, i) -> new Held(rs.getLong(1), read(rs.getString(2))), property);
		int changed = 0;
		for (Held condition : held)
			if (condition.values().contains(from)) {
				Set<String> values = new LinkedHashSet<>();
				for (String value : condition.values())
					values.add(value.equals(from) ? to : value);
				changed += jdbc.update(
						"update hd_searchfolder_property set hd_values = ? where hd_folderid = ? and hd_property = ?",
						write(values), condition.folderId(), property);
			}
		return changed;
	}

	/**
	 * A search folder whose rule has a condition on a property
	 *
	 * @param folderId the search folder
	 * @param docClass its rule's Class; null for any
	 * @param values the values the condition holds
	 * @param inTrash whether it's in the Trash, or removed and not yet destroyed
	 */
	public record Naming(long folderId, String docClass, Set<String> values, boolean inTrash) {
	}

	/**
	 * @param property a property's internal name
	 * @return the search folders whose rule has a condition on it, by id: those not in the Trash, and those in the
	 *         Trash or removed, as {@link #countNaming} counts for a Class
	 */
	public List<Naming> naming(String property) {
		return jdbc.query("""
				select p.hd_folderid, s.hd_docclass, p.hd_values, f.ld_deleted
				  from hd_searchfolder_property p
				  join hd_searchfolder s on s.hd_folderid = p.hd_folderid
				  join ld_folder f on f.ld_id = p.hd_folderid
				 where p.hd_property = ?
				 order by p.hd_folderid
				""", (rs, i) -> new Naming(rs.getLong(1), rs.getString(2), read(rs.getString(3)), rs.getInt(4) != 0),
				property);
	}

	/**
	 * @param docClass a Class
	 * @param docSubclass one of its Subclasses, or null for the Class alone, whatever Subclass a rule names
	 * @return how many search folders' rules name it: those not in the Trash, then those in the Trash or removed
	 */
	public long[] countNaming(String docClass, String docSubclass) {
		String sql = """
				select count(*) filter (where f.ld_deleted = 0), count(*) filter (where f.ld_deleted <> 0)
				  from hd_searchfolder s join ld_folder f on f.ld_id = s.hd_folderid
				 where s.hd_docclass = ?""" + (docSubclass != null ? " and s.hd_docsubclass = ?" : "");
		Object[] args = docSubclass != null ? new Object[] { docClass, docSubclass } : new Object[] { docClass };
		return jdbc.queryForObject(sql, (rs, i) -> new long[] { rs.getLong(1), rs.getLong(2) }, args);
	}

	/**
	 * @param json a condition's {@code hd_values}; null for none
	 * @return the values, in their order. {@link #write} makes nothing but an array of text; in a row changed by hand, a
	 *         number, true or false in the array is taken as its text and a null in it as null, and JSON's own
	 *         {@code null} in place of the array gives null
	 * @throws IllegalStateException if it isn't JSON, or is neither an array nor {@code null}, or the array holds an
	 *         array or an object: read as no values, the rule would say something else
	 */
	private static Set<String> read(String json) {
		if (json == null)
			return Set.of();
		try {
			return JSON.readValue(json, VALUES);
		} catch (JsonProcessingException e) {
			throw new IllegalStateException("A search folder's condition holds values that aren't a list of text", e);
		}
	}

	private static String write(Collection<String> values) {
		try {
			return JSON.writeValueAsString(values);
		} catch (JsonProcessingException e) {
			throw new IllegalStateException(e);
		}
	}
}
