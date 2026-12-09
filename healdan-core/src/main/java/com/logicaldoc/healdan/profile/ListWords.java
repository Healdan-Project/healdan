// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.profile;

import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

import javax.sql.DataSource;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import com.logicaldoc.core.metadata.Attribute;
import com.logicaldoc.core.metadata.ExtensibleObject;
import com.logicaldoc.healdan.HealdanConstants;
import com.logicaldoc.util.spring.Context;

/**
 * The words the profile's lists offer (Class, Subclass, and a custom property's choices), as a filing writes them
 * while an administrator changes a list (Admin app Stage 2 spec section 7.7, Review Focus 2).
 * <p>
 * A change of a list (the Admin app's {@code admin.properties}) takes one PostgreSQL advisory lock, transaction-level
 * and exclusive ({@link #holdForChange}), before it reads or writes anything; every write of a word (a document's or
 * folder's store through the profile's listeners, a search folder's rule) takes it shared ({@link #share}) before it
 * reads or writes the profile's values. So a filing that began first ends before a rename's update by value runs,
 * which then finds its rows; and one that waits behind a rename goes on once it has committed, when
 * {@link #follow} gives a word it still holds from before (sent by the client, or read from a cache) the word it was
 * renamed to. A word renamed and still not offered again follows its rename, so a list that offers it again (a word
 * added back) keeps it.
 */
@Component
public class ListWords {

	/** The advisory lock's key: one for every list, as every filing writes them all */
	static final long LOCK_KEY = 0x4865616C64616E01L;

	/** Tests: run once a write has the lock shared, on its thread */
	static volatile Runnable afterShare;

	/** How many renames a word follows at most */
	private static final int MAX_FOLLOW = 16;

	private final JdbcTemplate jdbc;

	/** Each word renamed since the start, by its attribute, its category and its old word: the new word */
	private final Map<Key, String> renamed = new ConcurrentHashMap<>();

	/** A word of a list */
	private record Key(String attribute, String category, String word) {
	}

	@Autowired
	public ListWords(DataSource dataSource) {
		this.jdbc = new JdbcTemplate(dataSource);
	}

	/**
	 * @return the bean
	 */
	public static ListWords get() {
		return Context.get(ListWords.class);
	}

	/**
	 * Takes the lists' lock shared until the transaction ends, for a write of a word; outside a transaction it does
	 * nothing, as the lock would end with the statement. It waits while a change of a list holds it.
	 */
	public void share() {
		if (!TransactionSynchronizationManager.isActualTransactionActive())
			return;
		jdbc.query("select pg_advisory_xact_lock_shared(?)", rs -> null, LOCK_KEY);
		Runnable seam = afterShare;
		if (seam != null)
			seam.run();
	}

	/**
	 * Takes the lists' lock exclusive until the transaction ends, for a change of a list: it waits for every write of
	 * a word that has it shared to end.
	 *
	 * @throws IllegalStateException outside a transaction
	 */
	public void holdForChange() {
		if (!TransactionSynchronizationManager.isActualTransactionActive())
			throw new IllegalStateException("A change of a list holds its lock in a transaction");
		jdbc.query("select pg_advisory_xact_lock(?)", rs -> null, LOCK_KEY);
	}

	/**
	 * Notes a rename, in the rename's transaction under {@link #holdForChange}, so writes waiting for the lock follow
	 * it. A rename that then rolls back leaves its old word offered, which {@link #follow} keeps.
	 *
	 * @param attribute the list's attribute, such as {@code docclass}
	 * @param category the Class a Subclass belongs to; null for any other list
	 * @param from the old word
	 * @param to the new word
	 */
	public void renamed(String attribute, String category, String from, String to) {
		renamed.put(new Key(attribute, Objects.requireNonNullElse(category, ""), from), to);
	}

	/**
	 * Gives the object's Class, Subclass and custom list values the words they were renamed to, if any was renamed
	 * and isn't offered again: the Class first, so a Subclass follows within its renamed Class.
	 *
	 * @param obj a document or folder, before it's written
	 */
	public void follow(ExtensibleObject obj) {
		if (renamed.isEmpty() || obj == null || obj.getAttributes() == null)
			return;
		followAttribute(obj, HealdanConstants.ATTR_DOCCLASS, null);
		followAttribute(obj, HealdanConstants.ATTR_DOCSUBCLASS, text(obj.getValue(HealdanConstants.ATTR_DOCCLASS)));
		for (String name : obj.getAttributeNames())
			if (!HealdanConstants.ATTR_DOCCLASS.equals(name) && !HealdanConstants.ATTR_DOCSUBCLASS.equals(name))
				followAttribute(obj, name, null);
	}

	/**
	 * @param docClass a Class
	 * @return the Class it was renamed to, if it was and isn't offered again; else itself
	 */
	public String followClass(String docClass) {
		return follow(HealdanConstants.ATTR_DOCCLASS, null, docClass);
	}

	/**
	 * @param docClass the Class the Subclass belongs to, as it is now
	 * @param subclass a Subclass
	 * @return the Subclass it was renamed to, if it was and isn't offered again; else itself
	 */
	public String followSubclass(String docClass, String subclass) {
		return follow(HealdanConstants.ATTR_DOCSUBCLASS, docClass, subclass);
	}

	private void followAttribute(ExtensibleObject obj, String name, String category) {
		Attribute attribute = obj.getAttribute(name);
		if (attribute == null || attribute.getType() != Attribute.Type.STRING)
			return;
		String value = attribute.getStringValue();
		String followed = follow(name, category, value);
		if (!Objects.equals(value, followed))
			attribute.setStringValue(followed);
	}

	private String follow(String attribute, String category, String word) {
		if (word == null || renamed.isEmpty())
			return word;
		String current = word;
		String cat = Objects.requireNonNullElse(category, "");
		for (int i = 0; i < MAX_FOLLOW; i++) {
			String next = renamed.get(new Key(attribute, cat, current));
			if (next == null || offered(attribute, category, current))
				return current;
			current = next;
		}
		return current;
	}

	/** @return true if a list offers the word now */
	private boolean offered(String attribute, String category, String word) {
		Long count = category == null
				? jdbc.queryForObject(
						"select count(*) from ld_extoption where ld_deleted = 0 and ld_attribute = ? and ld_value = ?",
						Long.class, attribute, word)
				: jdbc.queryForObject("""
						select count(*) from ld_extoption
						 where ld_deleted = 0 and ld_attribute = ? and ld_value = ? and ld_category = ?
						""", Long.class, attribute, word, category);
		return count != null && count > 0;
	}

	private static String text(Object value) {
		return value == null || value.toString().isEmpty() ? null : value.toString();
	}
}
