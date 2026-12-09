// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.searchfolder;

import java.util.Objects;
import java.util.Optional;

import javax.sql.DataSource;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import com.logicaldoc.core.PersistenceException;
import com.logicaldoc.healdan.HealdanConstants;
import com.logicaldoc.healdan.profile.ListWords;
import com.logicaldoc.healdan.searchfolder.SearchFolderRule.Kind;
import com.logicaldoc.util.spring.Context;

/**
 * Reads and writes the rules of the search folders, {@code hd_searchfolder}.
 * JDBC on CE's data source, so it joins the caller's transaction.
 */
@Component
public class SearchFolderRuleDAO {

	/** The rule's fields as the routes name them, which a refusal of a word no list offers names */
	static final String CLASS_FIELD = "rule.docClass";

	static final String SUBCLASS_FIELD = "rule.docSubclass";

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
		return jdbc.query(
				"select hd_days, hd_onlymine, hd_kind, hd_docclass, hd_docsubclass from hd_searchfolder where hd_folderid = ?",
				(rs, i) -> new SearchFolderRule(folderId, rs.getInt(1), rs.getInt(2) == 1, Kind.valueOf(rs.getString(3)),
						rs.getString(4), rs.getString(5)),
				folderId).stream().findFirst();
	}

	/**
	 * Saves a rule, replacing the search folder's rule if it has one, in the caller's transaction, under the lists'
	 * lock shared: a word renamed meanwhile is saved renamed, and a Class or Subclass the rule brings that no list
	 * offers is refused
	 *
	 * @param rule the rule
	 * @throws com.logicaldoc.healdan.profile.NotOffered ({@code rule.docClass} or {@code rule.docSubclass}) for a word
	 *         no list offers that the stored rule doesn't hold
	 * @throws com.logicaldoc.healdan.profile.ListsChanging if a change of a list held the lock throughout
	 */
	public void save(SearchFolderRule rule) throws PersistenceException {
		// A Class or Subclass renamed while the caller held it is written as renamed (ListWords)
		ListWords words = ListWords.get();
		words.share();
		String docClass = words.followClass(rule.docClass());
		String docSubclass = words.followSubclass(docClass, rule.docSubclass());
		if (!Objects.equals(docClass, rule.docClass()) || !Objects.equals(docSubclass, rule.docSubclass()))
			rule = new SearchFolderRule(rule.folderId(), rule.days(), rule.onlyMine(), rule.kind(), docClass,
					docSubclass);
		// Only words the lists offer, where the rule brings them: one kept as it was, or that the firm holds, is never
		// refused (ListWords.held)
		SearchFolderRule stored = find(rule.folderId()).orElse(null);
		boolean sameClass = stored != null && Objects.equals(stored.docClass(), docClass);
		if (docClass != null && !sameClass && !words.classOffered(docClass)
				&& !words.held(HealdanConstants.ATTR_DOCCLASS, docClass))
			throw ListWords.notOffered(CLASS_FIELD, docClass);
		if (docSubclass != null && !(sameClass && Objects.equals(stored.docSubclass(), docSubclass))
				&& !words.subclassOffered(docClass, docSubclass)
				&& !words.held(HealdanConstants.ATTR_DOCSUBCLASS, docSubclass))
			throw ListWords.subclassNotOffered(SUBCLASS_FIELD, docClass, docSubclass);
		int updated = jdbc.update(
				"update hd_searchfolder set hd_days = ?, hd_onlymine = ?, hd_kind = ?, hd_docclass = ?, hd_docsubclass = ? where hd_folderid = ?",
				rule.days(), rule.onlyMine() ? 1 : 0, rule.kind().name(), rule.docClass(), rule.docSubclass(),
				rule.folderId());
		if (updated == 0)
			jdbc.update(
					"insert into hd_searchfolder (hd_folderid, hd_days, hd_onlymine, hd_kind, hd_docclass, hd_docsubclass) values (?, ?, ?, ?, ?, ?)",
					rule.folderId(), rule.days(), rule.onlyMine() ? 1 : 0, rule.kind().name(), rule.docClass(),
					rule.docSubclass());
	}

	/**
	 * Gives a search folder the rule of another, replacing its own; none if the
	 * other has none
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
}
