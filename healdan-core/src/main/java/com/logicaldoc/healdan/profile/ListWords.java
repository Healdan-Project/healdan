// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.profile;

import java.time.Duration;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;

import javax.sql.DataSource;

import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import com.logicaldoc.core.metadata.Attribute;
import com.logicaldoc.core.metadata.ExtensibleObject;
import com.logicaldoc.core.metadata.Template;
import com.logicaldoc.healdan.HealdanConstants;
import com.logicaldoc.util.spring.Context;

/**
 * The words the profile's lists offer (Class, Subclass, and a custom property's choices), as a filing writes them
 * while an administrator changes a list (Admin app Stage 2 spec section 7.7, Review Focus 2).
 * <p>
 * A change of a list (the Admin app's {@code admin.properties}) takes one PostgreSQL advisory lock, transaction-level
 * and exclusive ({@link #tryHoldForChange}), before it reads or writes anything; every write of a word (a document's or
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

	/** How long a write waits for a change of a list to end, at most */
	static final Duration SHARE_WAIT = Duration.ofSeconds(30);

	/** Tests: run once a write has the lock shared, on its thread */
	static volatile Runnable afterShare;

	/** Tests: run each time a write found the lock taken by a change, and is about to try again */
	static volatile Runnable onBusyShare;

	/** Tests: run each time a change found the lock taken by a write, and is about to try again */
	static volatile Runnable onBusyChange;

	/** How long a write waits for a change of a list to end before it gives up; a test shortens it */
	static volatile Duration shareWait = SHARE_WAIT;

	/** How long a change of a list tries for the lock before it gives up */
	static final Duration CHANGE_WAIT = Duration.ofSeconds(3);

	/** How long a side waits before it tries the lock again */
	static final Duration RETRY = Duration.ofMillis(50);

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
	 * nothing, as the lock would end with the statement. While a change of a list holds it, it tries again every
	 * {@link #RETRY} for {@link #shareWait} at most, with a try that never waits in PostgreSQL's queue, so no statement
	 * fails and the app's {@code lock_timeout} is never met inside LogicalDOC's save.
	 *
	 * @throws ListsChanging if a change of a list held it throughout; nothing was written
	 */
	public void share() throws ListsChanging {
		if (!TransactionSynchronizationManager.isActualTransactionActive())
			return;
		long deadline = System.nanoTime() + shareWait.toNanos();
		while (!Boolean.TRUE.equals(jdbc.queryForObject("select pg_try_advisory_xact_lock_shared(?)", Boolean.class,
				LOCK_KEY))) {
			if (System.nanoTime() >= deadline || !pause(onBusyShare))
				throw new ListsChanging();
		}
		Runnable seam = afterShare;
		if (seam != null)
			seam.run();
	}

	/**
	 * Takes the lists' lock exclusive until the transaction ends, for a change of a list, if no write of a word holds
	 * it within {@link #CHANGE_WAIT}: it tries every {@link #RETRY}, never waiting in PostgreSQL's queue, where a
	 * waiting exclusive request would hold every later filing in the firm behind it.
	 *
	 * @return true if it holds the lock; false if writes held it throughout, and the change should give up
	 * @throws IllegalStateException outside a transaction
	 */
	public boolean tryHoldForChange() {
		if (!TransactionSynchronizationManager.isActualTransactionActive())
			throw new IllegalStateException("A change of a list holds its lock in a transaction");
		long deadline = System.nanoTime() + CHANGE_WAIT.toNanos();
		while (!Boolean.TRUE.equals(jdbc.queryForObject("select pg_try_advisory_xact_lock(?)", Boolean.class,
				LOCK_KEY))) {
			if (System.nanoTime() >= deadline || !pause(onBusyChange))
				return false;
		}
		return true;
	}

	/**
	 * Says what held the lists' lock when {@link #tryHoldForChange} gave up: another change of a list, which holds it
	 * exclusive, or people filing, who hold it shared. Read in the change's transaction; it can't fail.
	 *
	 * @return true if another session holds it exclusive now
	 */
	public boolean heldByAnotherChange() {
		return Boolean.TRUE.equals(jdbc.queryForObject("""
				select exists (select 1 from pg_locks
				 where locktype = 'advisory' and mode = 'ExclusiveLock' and granted and pid <> pg_backend_pid()
				   and database = (select oid from pg_database where datname = current_database())
				   and ((cast(classid as bigint) << 32) | cast(objid as bigint)) = ?)""", Boolean.class, LOCK_KEY));
	}

	/** @return false if interrupted while it waited to try again */
	private static boolean pause(Runnable seam) {
		if (seam != null)
			seam.run();
		try {
			Thread.sleep(RETRY);
			return true;
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			return false;
		}
	}

	/**
	 * Notes a rename, in the rename's transaction under {@link #tryHoldForChange}, so writes waiting for the lock follow
	 * it. A rename that then rolls back leaves its old word offered, which {@link #follow} keeps.
	 *
	 * @param attribute the list's attribute, such as {@code docclass}
	 * @param category the Class a Subclass belongs to; null for any other list
	 * @param from the old word
	 * @param to the new word
	 */
	public void renamed(String attribute, String category, String from, String to) {
		renamed.put(new Key(attribute, Objects.requireNonNullElse(category, ""), from), to);
		// A Subclass renamed under the old Class is followed under the new one too
		if (HealdanConstants.ATTR_DOCCLASS.equals(attribute))
			for (Map.Entry<Key, String> entry : Map.copyOf(renamed).entrySet())
				if (HealdanConstants.ATTR_DOCSUBCLASS.equals(entry.getKey().attribute())
						&& from.equals(entry.getKey().category()))
					renamed.putIfAbsent(new Key(HealdanConstants.ATTR_DOCSUBCLASS, to, entry.getKey().word()),
							entry.getValue());
	}

	/**
	 * Refuses a Class the store brings that the Class list doesn't offer: one new or changed against what's stored,
	 * not what the object inherits, and held by nothing in the firm ({@link #held}). With no Class list at all, nothing is refused, as before the lists' screen.
	 * Call it under {@link #share}, after {@link #follow}, where a refusal can still veto the store. A Subclass outside
	 * its Class is refused by the profile's own rule ({@code Inheritance}).
	 *
	 * @param obj the document or folder as it will be stored
	 * @param stored its Class as stored now; null for a new object
	 * @param folderId the folder it inherits from
	 * @throws NotOffered ({@code docclass}) if it brings a Class no list offers
	 * @throws com.logicaldoc.core.PersistenceException if what it inherits can't be read
	 */
	public void checkOffered(ExtensibleObject obj, String stored, long folderId)
			throws com.logicaldoc.core.PersistenceException {
		String docClass = text(obj.getValue(HealdanConstants.ATTR_DOCCLASS));
		if (docClass == null || docClass.equals(stored) || classOffered(docClass))
			return;
		if (docClass.equals(text(Inheritance.get().inheritedFrom(folderId).get(HealdanConstants.ATTR_DOCCLASS))))
			return;
		// A word the firm still holds (a template's folder copied into a new matter, a copy) is no new word
		if (held(HealdanConstants.ATTR_DOCCLASS, docClass))
			return;
		throw notOffered(HealdanConstants.ATTR_DOCCLASS, docClass);
	}

	/**
	 * @param attribute {@code docclass} or {@code docsubclass}
	 * @param word a word
	 * @return true if a document or folder holds it, the Trash's included, or a search folder's rule names it: so it
	 *         isn't a word a store brings new to the firm, as a removed word (removal needs no holder) or a renamed one
	 *         (a rename moves every holder) is
	 */
	public boolean held(String attribute, String word) {
		String values = """
				select exists (select 1 from ld_document_ext where ld_name = ? and ld_stringvalue = ?)
				    or exists (select 1 from ld_folder_ext where ld_name = ? and ld_stringvalue = ?)""";
		// Only a Class and a Subclass are named by search folders' rules
		String rule = HealdanConstants.ATTR_DOCSUBCLASS.equals(attribute) ? "hd_docsubclass"
				: HealdanConstants.ATTR_DOCCLASS.equals(attribute) ? "hd_docclass" : null;
		if (rule == null)
			return Boolean.TRUE.equals(jdbc.queryForObject(values, Boolean.class, attribute, word, attribute, word));
		return Boolean.TRUE.equals(jdbc.queryForObject(values + " or exists (select 1 from hd_searchfolder where %s = ?)"
				.formatted(rule), Boolean.class, attribute, word, attribute, word, word));
	}

	/**
	 * @param docClass a Class
	 * @param subclass a Subclass
	 * @return true if a document or folder holds the two together, the Trash's included, or a search folder's rule
	 *         names them: {@link #held} for a Subclass, which is a word of its Class's list only
	 */
	public boolean heldPair(String docClass, String subclass) {
		String c = HealdanConstants.ATTR_DOCCLASS;
		String s = HealdanConstants.ATTR_DOCSUBCLASS;
		return Boolean.TRUE.equals(jdbc.queryForObject("""
				select exists (select 1 from ld_document_ext e join ld_document_ext c on c.ld_docid = e.ld_docid
				                where c.ld_name = ? and c.ld_stringvalue = ? and e.ld_name = ? and e.ld_stringvalue = ?)
				    or exists (select 1 from ld_folder_ext e join ld_folder_ext c on c.ld_folderid = e.ld_folderid
				                where c.ld_name = ? and c.ld_stringvalue = ? and e.ld_name = ? and e.ld_stringvalue = ?)
				    or exists (select 1 from hd_searchfolder where hd_docclass = ? and hd_docsubclass = ?)""",
				Boolean.class, c, docClass, s, subclass, c, docClass, s, subclass, docClass, subclass));
	}

	/**
	 * Refuses a choice of a custom List property (Admin app Stage 2 spec section 7.7) that the store brings and the
	 * property's list doesn't offer, as {@link #checkOffered} refuses a Class: one that differs from what's stored and
	 * from what the object inherits, and that nothing in the firm holds ({@link #held}). Call it where
	 * {@link #checkOffered} is called, under {@link #share}, after {@link #follow}, whether or not the Class changed.
	 * The caller gives the profile's template it holds, which it has just stamped on the object, so a store with no
	 * custom List reads nothing more for it.
	 *
	 * @param obj the document or folder as it will be stored
	 * @param template the profile's template, as the caller read it
	 * @param stored a property's value as stored now, by its name; null for none, as for a new object
	 * @param folderId the folder it inherits from
	 * @throws NotOffered (the property's name) if it brings a choice its list doesn't offer
	 * @throws com.logicaldoc.core.PersistenceException if what it inherits can't be read
	 */
	public void checkChoices(ExtensibleObject obj, Template template, Function<String, String> stored, long folderId)
			throws com.logicaldoc.core.PersistenceException {
		Map<String, Object> inherited = null;
		for (Map.Entry<String, Attribute> definition : template.getTemplateAttributes().entrySet()) {
			String name = definition.getKey();
			Attribute list = definition.getValue();
			if (HealdanConstants.ATTR_DOCCLASS.equals(name) || HealdanConstants.ATTR_DOCSUBCLASS.equals(name)
					|| list.getType() != Attribute.Type.STRING || list.getEditor() != Attribute.EDITOR_LISTBOX
					|| list.getSetId() == null)
				continue;
			String word = text(obj.getValue(name));
			if (word == null || offered(name, null, word) || word.equals(stored.apply(name)))
				continue;
			if (inherited == null)
				inherited = Inheritance.get().inheritedFrom(folderId);
			if (word.equals(text(inherited.get(name))) || held(name, word))
				continue;
			throw new NotOffered(name, "%s isn't in %s's list any more. Choose another.".formatted(word,
					StringUtils.defaultIfBlank(list.getLabel(), name)));
		}
	}

	/**
	 * @param attribute a custom List property
	 * @param word one of its choices
	 * @return the choice it was renamed to, if it was and isn't offered again; else itself
	 */
	public String followChoice(String attribute, String word) {
		return follow(attribute, null, word);
	}

	/**
	 * @param attribute a custom List property
	 * @return the choices its list offers, read now, not from a cache
	 */
	public Set<String> choices(String attribute) {
		return Set.copyOf(jdbc.queryForList(
				"select ld_value from ld_extoption where ld_deleted = 0 and ld_attribute = ?", String.class,
				attribute));
	}

	/**
	 * @param docClass a Class
	 * @return true if the Class list offers it, or there's no Class list at all; read now, not from a cache
	 */
	public boolean classOffered(String docClass) {
		return offered(HealdanConstants.ATTR_DOCCLASS, null, docClass) || jdbc.queryForObject(
				"select count(*) from ld_extoption where ld_deleted = 0 and ld_attribute = ?", Long.class,
				HealdanConstants.ATTR_DOCCLASS) == 0;
	}

	/**
	 * @param docClass a Class
	 * @param subclass a Subclass
	 * @return true if the Class's list offers the Subclass; read now, not from a cache
	 */
	public boolean subclassOffered(String docClass, String subclass) {
		return offered(HealdanConstants.ATTR_DOCSUBCLASS, docClass, subclass);
	}

	/**
	 * @param field the field as the route names it
	 * @param docClass the Class
	 * @return the refusal of a Class no list offers
	 */
	public static NotOffered notOffered(String field, String docClass) {
		return new NotOffered(field, "Class %s isn't in the Class list any more. Choose another.".formatted(docClass));
	}

	/**
	 * @param field the field as the route names it
	 * @param docClass the Class
	 * @param subclass the Subclass
	 * @return the refusal of a Subclass its Class's list doesn't offer
	 */
	public static NotOffered subclassNotOffered(String field, String docClass, String subclass) {
		return new NotOffered(field, "Subclass %s isn't in Class %s's list any more. Choose another."
				.formatted(subclass, docClass));
	}

	/**
	 * Gives the object's Class, Subclass and custom list values the words they were renamed to, if any was renamed
	 * and isn't offered again: the Class first, so a Subclass follows within its renamed Class.
	 *
	 * @param obj a document or folder, before it's written
	 * @return true if it gave any value a new word: the object was read before a rename, so a document's index entry
	 *         may hold the old word
	 */
	public boolean follow(ExtensibleObject obj) {
		if (renamed.isEmpty() || obj == null || obj.getAttributes() == null)
			return false;
		boolean changed = followAttribute(obj, HealdanConstants.ATTR_DOCCLASS, null);
		changed |= followAttribute(obj, HealdanConstants.ATTR_DOCSUBCLASS,
				text(obj.getValue(HealdanConstants.ATTR_DOCCLASS)));
		for (String name : obj.getAttributeNames())
			if (!HealdanConstants.ATTR_DOCCLASS.equals(name) && !HealdanConstants.ATTR_DOCSUBCLASS.equals(name))
				changed |= followAttribute(obj, name, null);
		return changed;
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

	/** @return true if it gave the value a new word */
	private boolean followAttribute(ExtensibleObject obj, String name, String category) {
		Attribute attribute = obj.getAttribute(name);
		if (attribute == null || attribute.getType() != Attribute.Type.STRING)
			return false;
		String value = attribute.getStringValue();
		String followed = follow(name, category, value);
		if (Objects.equals(value, followed))
			return false;
		attribute.setStringValue(followed);
		return true;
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

	/** Tests: forgets every rename, as a restart does */
	void forgetRenames() {
		renamed.clear();
	}
}
