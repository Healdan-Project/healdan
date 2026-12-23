// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.properties;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;

import javax.sql.DataSource;

import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.logicaldoc.core.PersistenceException;
import com.logicaldoc.core.PersistentObject;
import com.logicaldoc.core.metadata.Attribute;
import com.logicaldoc.core.metadata.AttributeOption;
import com.logicaldoc.core.metadata.AttributeOptionDAO;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.healdan.HealdanConstants;
import com.logicaldoc.healdan.HealdanRuleException;
import com.logicaldoc.healdan.admin.AdminArea;
import com.logicaldoc.healdan.admin.AdminEvent;
import com.logicaldoc.healdan.admin.AdminEvent.Change;
import com.logicaldoc.healdan.admin.AdminEvents;
import com.logicaldoc.healdan.admin.FieldRefusal;
import com.logicaldoc.healdan.admin.settings.FirmSettingsService;
import com.logicaldoc.healdan.admin.settings.SettingsSave;
import com.logicaldoc.healdan.profile.ListWords;
import com.logicaldoc.healdan.profile.ProfileSchema;
import com.logicaldoc.healdan.profile.PropertyScope;
import com.logicaldoc.healdan.searchfolder.SearchFolderRuleDAO;
import com.logicaldoc.healdan.util.StorableText;
import com.logicaldoc.healdan.util.Transactions;
import com.logicaldoc.util.spring.Context;

/**
 * Settings &gt; Properties' Class and Subclass lists (Admin app Stage 2 spec section 7.7): the options of the
 * {@code Healdan profile} attribute set's {@code docclass} and {@code docsubclass}, a Subclass's category being its
 * Class, as {@link ProfileSchema} reads them.
 * <p>
 * Each change is one transaction under the lists' lock ({@link ListWords#tryHoldForChange}), taken first, so its checks
 * read the lists as no filing changes them meanwhile; one that finds people filing throughout its short wait gives up
 * ({@link Busy}), as a waiting change would hold every filing behind it. It writes one row of the administration
 * record in it ({@link AdminEvents#record}, area {@code SETTINGS}). A rename gives every holder of the old word the
 * new one by value: documents' and folders' values (the Trash's and removed items', and workspace templates'
 * folders, included; the documents not in the Trash marked to be indexed again), search folders' rules ({@link SearchFolderRuleDAO}), the
 * Default Class ({@link FirmSettingsService#renameDefaultClass}) and, for a Class, its list columns
 * ({@link ClassColumns}), the properties limited to it ({@link PropertyScope}) and its Subclasses' category, then the
 * option itself; earlier versions keep the word they were filed under. A Class's rename and removal also run under
 * {@link SettingsSave#alone}, so a Firm save naming the Class waits and checks again. Nothing a document, folder or
 * search folder holds, in the Trash or not, can be removed ({@link InUse}), nor the Default Class ({@link IsDefault}).
 * <p>
 * Names are trimmed, pass {@link StorableText#holds}, are at most {@link #MAX_LENGTH} characters, and are unique among
 * the Classes and among one Class's Subclasses, compared without case ({@link NameTaken}); a Subclass's is also unique
 * in the whole list, case kept, as LogicalDOC's options are unique by value in an attribute. It checks nobody's rights:
 * that's the route's.
 */
@Service
public class ClassOptions {

	/** The form's field a name refusal names */
	static final String NAME_FIELD = "name";

	/**
	 * The longest name, in characters as PostgreSQL counts them: the option column's length
	 * ({@code ld_extoption.ld_value}, 255) less room for the {@code .<id>} (up to 20 characters) LogicalDOC adds to a
	 * removed option's value, so a word of any length the page takes can be removed
	 */
	static final int MAX_LENGTH = 235;

	static final String CLASS_ADDED = "class.added";

	static final String CLASS_RENAMED = "class.renamed";

	static final String CLASS_REMOVED = "class.removed";

	static final String CLASS_REORDERED = "class.reordered";

	static final String SUBCLASS_ADDED = "subclass.added";

	static final String SUBCLASS_RENAMED = "subclass.renamed";

	static final String SUBCLASS_REMOVED = "subclass.removed";

	static final String SUBCLASS_REORDERED = "subclass.reordered";

	/** The record's target kinds */
	static final String CLASS_KIND = "class";

	static final String SUBCLASS_KIND = "subclass";

	private static final String CLASS = HealdanConstants.ATTR_DOCCLASS;

	private static final String SUBCLASS = HealdanConstants.ATTR_DOCSUBCLASS;

	/** Tests: run at the end of a change's transaction, before it commits */
	static volatile Runnable beforeCommit;

	private final ListWords words;

	private final WordRows rows;

	private final SearchFolderRuleDAO searchFolders;

	private final FirmSettingsService firm;

	private final ClassColumns columns;

	private final PropertyScope scope;

	private final SettingsSave settingsSave;

	private final AdminEvents events;

	private final TransactionTemplate transactions;

	private final JdbcTemplate jdbc;

	@Autowired
	public ClassOptions(ListWords words, WordRows rows, SearchFolderRuleDAO searchFolders, FirmSettingsService firm,
			ClassColumns columns, SettingsSave settingsSave, AdminEvents events, PlatformTransactionManager transactionManager,
			DataSource dataSource, PropertyScope scope) {
		this.words = words;
		this.rows = rows;
		this.searchFolders = searchFolders;
		this.firm = firm;
		this.columns = columns;
		this.scope = scope;
		this.settingsSave = settingsSave;
		this.events = events;
		this.transactions = new TransactionTemplate(transactionManager);
		this.jdbc = new JdbcTemplate(dataSource);
	}

	/**
	 * @return the bean in the application context
	 */
	public static ClassOptions get() {
		return Context.get(ClassOptions.class);
	}

	/**
	 * @return the Classes in their order, each with how many Subclasses it has, how many documents hold it, whether
	 *         it's the Default Class and whether anything holds it: a statement for the counts and one for the holders,
	 *         whatever the list's length
	 * @throws PersistenceException if the lists can't be read
	 */
	public List<ClassRow> classes() throws PersistenceException {
		long setId = setId();
		List<AttributeOption> subclasses = options().findByAttribute(setId, SUBCLASS);
		Map<String, Long> documents = rows.documentsByWord(CLASS, null);
		Set<String> held = rows.heldWords(CLASS);
		String defaultClass = firm.defaultClass();
		List<ClassRow> list = new ArrayList<>();
		for (AttributeOption option : options().findByAttribute(setId, CLASS)) {
			String name = option.getValue();
			int count = (int) subclasses.stream().filter(s -> name.equals(s.getCategory())).count();
			list.add(new ClassRow(name, option.getPosition(), count, documents.getOrDefault(name, 0L),
					name.equals(defaultClass), held.contains(name)));
		}
		return list;
	}

	/**
	 * @param className a Class
	 * @return its Subclasses in their order, each with how many documents hold it with the Class and whether anything
	 *         holds it with the Class
	 * @throws NotFound if there's no such Class
	 * @throws PersistenceException if the lists can't be read
	 */
	public List<SubclassRow> subclasses(String className) throws PersistenceException {
		long setId = setId();
		String docClass = classOption(setId, className).getValue();
		Map<String, Long> documents = rows.documentsByWord(SUBCLASS, docClass);
		Set<List<String>> held = rows.heldPairs();
		return options().findByAttributeAndCategory(setId, SUBCLASS, docClass).stream()
				.map(o -> new SubclassRow(o.getValue(), o.getPosition(), documents.getOrDefault(o.getValue(), 0L),
						held.contains(List.of(docClass, o.getValue()))))
				.toList();
	}

	/**
	 * Every Class's Subclasses, as {@link #subclasses} gives one Class's, read with a statement for the counts and one
	 * for the holders, whatever the lists' length, for Settings &gt; Properties' page, which shows them all.
	 *
	 * @return each Class's Subclasses in their order, by the Class's name; a Class with none isn't in it
	 * @throws PersistenceException if the lists can't be read
	 */
	public Map<String, List<SubclassRow>> subclassesByClass() throws PersistenceException {
		Map<List<String>, Long> documents = rows.documentsByPair();
		Set<List<String>> held = rows.heldPairs();
		Map<String, List<SubclassRow>> byClass = new LinkedHashMap<>();
		for (AttributeOption option : options().findByAttribute(setId(), SUBCLASS)) {
			if (option.getCategory() == null)
				continue;
			List<String> pair = List.of(option.getCategory(), option.getValue());
			byClass.computeIfAbsent(option.getCategory(), c -> new ArrayList<>()).add(new SubclassRow(
					option.getValue(), option.getPosition(), documents.getOrDefault(pair, 0L), held.contains(pair)));
		}
		return byClass;
	}

	/**
	 * Adds a Class at the end of the list.
	 *
	 * @param name its name, trimmed here
	 * @param actor who adds it
	 * @throws Busy if people filed throughout its short wait for the lists' lock; nothing changed
	 * @throws FieldRefusal ({@code name}) for a name that's blank, too long or holds what Healdan can't keep
	 * @throws NameTaken if another Class has the name, compared without case
	 * @throws PersistenceException if it can't be stored
	 */
	public void addClass(String name, User actor) throws PersistenceException {
		Objects.requireNonNull(actor, "actor");
		String clean = name(name);
		change(() -> {
			long setId = setId();
			List<AttributeOption> classes = options().findByAttribute(setId, CLASS);
			taken(classes, null, clean, () -> "There's a Class named %s already.".formatted(clean));
			takenExactly(setId, CLASS, clean, null);
			AttributeOption option = new AttributeOption(setId, CLASS, clean);
			option.setPosition(next(classes));
			options().store(option);
			record(CLASS_ADDED, CLASS_KIND, clean, Map.of("name", new Change(null, clean)), actor);
		});
	}

	/**
	 * Adds a Subclass at the end of a Class's list.
	 *
	 * @param className the Class
	 * @param name its name, trimmed here
	 * @param actor who adds it
	 * @throws Busy if people filed throughout its short wait for the lists' lock; nothing changed
	 * @throws NotFound if there's no such Class
	 * @throws FieldRefusal ({@code name}) for a name that's blank, too long or holds what Healdan can't keep
	 * @throws NameTaken if another Subclass of the Class has the name, compared without case, or another Class's has
	 *         it exactly
	 * @throws PersistenceException if it can't be stored
	 */
	public void addSubclass(String className, String name, User actor) throws PersistenceException {
		Objects.requireNonNull(actor, "actor");
		checkFirst(className, null, true, name);
		change(() -> {
			long setId = setId();
			AttributeOption docClass = classOption(setId, className);
			String clean = name(name);
			List<AttributeOption> siblings = options().findByAttributeAndCategory(setId, SUBCLASS,
					docClass.getValue());
			subclassTaken(setId, docClass.getValue(), null, clean);
			takenExactly(setId, SUBCLASS, clean, null);
			AttributeOption option = new AttributeOption(setId, SUBCLASS, clean, docClass.getValue());
			option.setPosition(next(siblings));
			options().store(option);
			Map<String, Change> changes = new LinkedHashMap<>();
			changes.put("name", new Change(null, clean));
			changes.put("class", new Change(null, docClass.getValue()));
			record(SUBCLASS_ADDED, SUBCLASS_KIND, clean, changes, actor);
		});
	}

	/**
	 * Renames a Class, and every holder of its old name with it, in one transaction: documents and folders (the
	 * Trash's and workspace templates' too), search folders' rules, the Default Class and its Subclasses' category.
	 * The documents are marked to be indexed again; earlier versions keep the old name. A name that only changes case
	 * is a rename; the same name changes nothing and isn't recorded.
	 *
	 * @param from the Class's name now
	 * @param to its new name, trimmed here
	 * @param actor who renames it
	 * @throws Busy if people filed throughout its short wait for the lists' lock; nothing changed
	 * @throws NotFound if there's no such Class
	 * @throws FieldRefusal ({@code name}) for a name that's blank, too long or holds what Healdan can't keep
	 * @throws NameTaken if another Class has the name, compared without case
	 * @throws PersistenceException if it can't be stored; nothing changed
	 */
	public void renameClass(String from, String to, User actor) throws PersistenceException {
		Objects.requireNonNull(actor, "actor");
		checkFirst(from, null, true, to);
		settingsSave.alone(() -> {
			change(() -> {
				long setId = setId();
				List<AttributeOption> classes = options().findByAttribute(setId, CLASS);
				AttributeOption option = find(classes, from).orElseThrow(() -> noClass(from));
				String clean = name(to);
				if (clean.equals(option.getValue()))
					return;
				taken(classes, option, clean, () -> "There's a Class named %s already.".formatted(clean));
				takenExactly(setId, CLASS, clean, option.getId());

				String old = option.getValue();
				long[] named = searchFolders.countNaming(old, null);
				WordRows.Renamed renamed = rows.rename(CLASS, null, old, clean);
				searchFolders.renameClass(old, clean);
				columns.renamed(old, clean);
				scope.renamed(old, clean);
				boolean wasDefault = firm.renameDefaultClass(old, clean);
				for (AttributeOption subclass : options().findByAttributeAndCategory(setId, SUBCLASS, old)) {
					subclass.setCategory(clean);
					options().store(subclass);
				}
				option.setValue(clean);
				options().store(option);
				words.renamed(CLASS, null, old, clean);

				Map<String, Change> changes = counts(renamed, named);
				changes.put("name", new Change(old, clean));
				if (wasDefault)
					changes.put("defaultClass", new Change(old, clean));
				record(CLASS_RENAMED, CLASS_KIND, clean, changes, actor);
			});
			return null;
		});
	}

	/**
	 * Renames a Class's Subclass, and every holder of the pair with it, in one transaction, as
	 * {@link #renameClass} does.
	 *
	 * @param className the Class
	 * @param from the Subclass's name now
	 * @param to its new name, trimmed here
	 * @param actor who renames it
	 * @throws Busy if people filed throughout its short wait for the lists' lock; nothing changed
	 * @throws NotFound if there's no such Class, or it has no such Subclass
	 * @throws FieldRefusal ({@code name}) for a name that's blank, too long or holds what Healdan can't keep
	 * @throws NameTaken if another Subclass of the Class has the name, compared without case, or another Class's has
	 *         it exactly
	 * @throws PersistenceException if it can't be stored; nothing changed
	 */
	public void renameSubclass(String className, String from, String to, User actor) throws PersistenceException {
		Objects.requireNonNull(actor, "actor");
		checkFirst(className, from, true, to);
		change(() -> {
			long setId = setId();
			String docClass = classOption(setId, className).getValue();
			List<AttributeOption> siblings = options().findByAttributeAndCategory(setId, SUBCLASS, docClass);
			AttributeOption option = find(siblings, from).orElseThrow(() -> noSubclass(docClass, from));
			String clean = name(to);
			if (clean.equals(option.getValue()))
				return;
			subclassTaken(setId, docClass, option, clean);
			takenExactly(setId, SUBCLASS, clean, option.getId());

			String old = option.getValue();
			long[] named = searchFolders.countNaming(docClass, old);
			WordRows.Renamed renamed = rows.rename(SUBCLASS, docClass, old, clean);
			searchFolders.renameSubclass(docClass, old, clean);
			option.setValue(clean);
			options().store(option);
			words.renamed(SUBCLASS, docClass, old, clean);

			Map<String, Change> changes = counts(renamed, named);
			changes.put("name", new Change(old, clean));
			changes.put("class", new Change(null, docClass));
			record(SUBCLASS_RENAMED, SUBCLASS_KIND, clean, changes, actor);
		});
	}

	/**
	 * Removes a Class nothing holds, with its Subclasses, which then nothing holds either.
	 *
	 * @param name the Class
	 * @param actor who removes it
	 * @throws Busy if people filed throughout its short wait for the lists' lock; nothing changed
	 * @throws NotFound if there's no such Class
	 * @throws IsDefault if it's the Default Class
	 * @throws InUse if a document, folder or search folder holds it, in the Trash or not
	 * @throws PersistenceException if it can't be stored
	 */
	public void removeClass(String name, User actor) throws PersistenceException {
		Objects.requireNonNull(actor, "actor");
		checkFirst(name, null, false, null);
		settingsSave.alone(() -> {
			change(() -> {
				long setId = setId();
				AttributeOption option = classOption(setId, name);
				String docClass = option.getValue();
				if (firm.isDefaultClass(docClass))
					throw new IsDefault(docClass);
				WordUse use = use(CLASS, docClass, null);
				if (use.held())
					throw new InUse("Class " + docClass, use);
				List<String> removed = new ArrayList<>();
				for (AttributeOption subclass : options().findByAttributeAndCategory(setId, SUBCLASS, docClass)) {
					removed.add(subclass.getValue());
					options().delete(subclass.getId(), PersistentObject.DELETED_CODE_DEFAULT);
				}
				options().delete(option.getId(), PersistentObject.DELETED_CODE_DEFAULT);
				columns.removed(docClass);
				scope.removedClass(docClass);
				Map<String, Change> changes = new LinkedHashMap<>();
				changes.put("name", new Change(docClass, null));
				if (!removed.isEmpty())
					changes.put("subclasses", new Change(String.join(", ", removed), null));
				record(CLASS_REMOVED, CLASS_KIND, docClass, changes, actor);
			});
			return null;
		});
	}

	/**
	 * Removes a Class's Subclass nothing holds with the Class.
	 *
	 * @param className the Class
	 * @param name the Subclass
	 * @param actor who removes it
	 * @throws Busy if people filed throughout its short wait for the lists' lock; nothing changed
	 * @throws NotFound if there's no such Class, or it has no such Subclass
	 * @throws InUse if a document, folder or search folder holds it with the Class, in the Trash or not
	 * @throws PersistenceException if it can't be stored
	 */
	public void removeSubclass(String className, String name, User actor) throws PersistenceException {
		Objects.requireNonNull(actor, "actor");
		checkFirst(className, name, false, null);
		change(() -> {
			long setId = setId();
			String docClass = classOption(setId, className).getValue();
			AttributeOption option = find(options().findByAttributeAndCategory(setId, SUBCLASS, docClass), name)
					.orElseThrow(() -> noSubclass(docClass, name));
			WordUse use = use(SUBCLASS, option.getValue(), docClass);
			if (use.held())
				throw new InUse("Subclass %s of Class %s".formatted(option.getValue(), docClass), use);
			options().delete(option.getId(), PersistentObject.DELETED_CODE_DEFAULT);
			Map<String, Change> changes = new LinkedHashMap<>();
			changes.put("name", new Change(option.getValue(), null));
			changes.put("class", new Change(null, docClass));
			record(SUBCLASS_REMOVED, SUBCLASS_KIND, option.getValue(), changes, actor);
		});
	}

	/**
	 * Puts the Classes in a new order.
	 *
	 * @param names every Class, once each, in the new order
	 * @param actor who orders them
	 * @throws Busy if people filed throughout its short wait for the lists' lock; nothing changed
	 * @throws HealdanRuleException if the names aren't the list as it is now, which someone may have changed
	 * @throws PersistenceException if it can't be stored
	 */
	public void orderClasses(List<String> names, User actor) throws PersistenceException {
		Objects.requireNonNull(actor, "actor");
		change(() -> {
			List<AttributeOption> classes = options().findByAttribute(setId(), CLASS);
			Map<String, Change> changes = orderChange(classes, names);
			order(classes, names, "The Class list");
			if (!changes.isEmpty())
				record(CLASS_REORDERED, CLASS_KIND, null, changes, actor);
		});
	}

	/**
	 * Puts a Class's Subclasses in a new order.
	 *
	 * @param className the Class
	 * @param names every Subclass of it, once each, in the new order
	 * @param actor who orders them
	 * @throws Busy if people filed throughout its short wait for the lists' lock; nothing changed
	 * @throws NotFound if there's no such Class
	 * @throws HealdanRuleException if the names aren't the list as it is now
	 * @throws PersistenceException if it can't be stored
	 */
	public void orderSubclasses(String className, List<String> names, User actor) throws PersistenceException {
		Objects.requireNonNull(actor, "actor");
		checkFirst(className, null, false, null);
		change(() -> {
			long setId = setId();
			String docClass = classOption(setId, className).getValue();
			List<AttributeOption> subclasses = options().findByAttributeAndCategory(setId, SUBCLASS, docClass);
			Map<String, Change> changes = orderChange(subclasses, names);
			order(subclasses, names, "Class %s's Subclass list".formatted(docClass));
			if (!changes.isEmpty())
				record(SUBCLASS_REORDERED, SUBCLASS_KIND, docClass, changes, actor);
		});
	}

	/**
	 * @param attribute a list's attribute: {@code docclass}, {@code docsubclass} or a custom property's
	 * @param value one of its words
	 * @param category for a Subclass, its Class; else null
	 * @return what holds the word: documents and folders by value, search folders' rules for a Class or a Subclass,
	 *         the Trash's and removed items apart
	 */
	WordUse use(String attribute, String value, String category) {
		String docClass = SUBCLASS.equals(attribute) ? category : null;
		long[] held = rows.held(attribute, value, docClass);
		long[] named = { 0, 0 };
		if (CLASS.equals(attribute))
			named = searchFolders.countNaming(value, null);
		else if (SUBCLASS.equals(attribute) && category != null)
			named = searchFolders.countNaming(category, value);
		return new WordUse(held[0], held[1], named[0], held[2] + named[1]);
	}

	/**
	 * Checks what a change names, and a name it gives, before it waits for the lists' lock, in the admin API's order
	 * ({@code 404}, then {@code 422}, then a {@code 409} such as {@link Busy}); the change checks them again under the
	 * lock, as another change may come between
	 *
	 * @param className the Class it acts on
	 * @param subclass the Subclass it acts on, or null
	 * @param naming whether it gives a name
	 * @param name the name it gives, as sent
	 */
	private void checkFirst(String className, String subclass, boolean naming, String name)
			throws PersistenceException {
		long setId = setId();
		String docClass = classOption(setId, className).getValue();
		if (subclass != null)
			find(options().findByAttributeAndCategory(setId, SUBCLASS, docClass), subclass)
					.orElseThrow(() -> noSubclass(docClass, subclass));
		if (naming)
			name(name);
	}

	/** A change: one transaction, under the lists' lock, taken first */
	@FunctionalInterface
	private interface Work {
		void run() throws PersistenceException;
	}

	private void change(Work work) throws PersistenceException {
		Transactions.run(transactions, () -> {
			if (!words.tryHoldForChange())
				throw new Busy(words.heldByAnotherChange() ? Busy.CHANGING : Busy.MESSAGE);
			work.run();
			Runnable seam = beforeCommit;
			if (seam != null)
				seam.run();
			return null;
		});
	}

	private void record(String action, String kind, String name, Map<String, Change> changes, User actor) {
		events.record(new AdminEvent(AdminArea.SETTINGS, action, kind, null, name, changes), actor);
	}

	/** @return the counts a rename records, documents and folders as it changed them, search folders as they were */
	private static Map<String, Change> counts(WordRows.Renamed renamed, long[] named) {
		Map<String, Change> changes = new LinkedHashMap<>();
		changes.put("documents", new Change(null, Long.toString(renamed.documents())));
		changes.put("folders", new Change(null, Long.toString(renamed.folders())));
		changes.put("searchFolders", new Change(null, Long.toString(named[0])));
		changes.put("inTrash", new Change(null, Long.toString(renamed.inTrash() + named[1])));
		return changes;
	}

	/** Gives the options the positions of the names, which must be all of them, once each */
	private void order(List<AttributeOption> list, List<String> names, String what) throws PersistenceException {
		Objects.requireNonNull(names, "names");
		List<String> now = list.stream().map(AttributeOption::getValue).toList();
		if (names.size() != now.size() || !new HashSet<>(names).equals(new HashSet<>(now)))
			throw new HealdanRuleException(
					"%s has changed since the page was loaded. Reload it and try again.".formatted(what));
		for (AttributeOption option : list) {
			int position = names.indexOf(option.getValue());
			if (option.getPosition() != position) {
				option.setPosition(position);
				options().store(option);
			}
		}
	}

	/** @return the order's change, or none when it's the order already */
	private static Map<String, Change> orderChange(List<AttributeOption> list, List<String> names) {
		String before = String.join(", ", list.stream().map(AttributeOption::getValue).toList());
		String after = String.join(", ", names);
		return before.equals(after) ? Map.of() : Map.of("order", new Change(before, after));
	}

	/**
	 * @return the name trimmed
	 * @throws FieldRefusal if it's blank, too long or holds what Healdan can't keep
	 */
	private static String name(String name) throws FieldRefusal {
		String clean = StringUtils.strip(name);
		if (StringUtils.isEmpty(clean))
			throw refusal(FieldRefusal.REQUIRED, "Enter a name.");
		if (!StorableText.holds(clean))
			throw refusal(FieldRefusal.INVALID, "A name cannot contain %s.".formatted(StorableText.CANT_KEEP));
		if (clean.codePointCount(0, clean.length()) > MAX_LENGTH)
			throw refusal(FieldRefusal.TOO_LONG,
					"A name cannot be longer than %d characters.".formatted(MAX_LENGTH));
		return clean;
	}

	private static FieldRefusal refusal(String code, String message) {
		return new FieldRefusal(List.of(new FieldRefusal.Field(NAME_FIELD, code, message)));
	}

	/** Refuses a name another option of the list has, trimmed and without case, but the one renamed */
	private static void taken(List<AttributeOption> list, AttributeOption renamed, String name,
			Supplier<String> message) throws NameTaken {
		String key = fold(name);
		for (AttributeOption option : list)
			if (option != renamed && fold(StringUtils.strip(option.getValue())).equals(key))
				throw new NameTaken(message.get());
	}

	/**
	 * Refuses a Subclass's name any Class's Subclass has, the one renamed aside, trimmed and without case: within its
	 * Class as the spec has it, and across Classes as LogicalDOC's options are unique by value in the attribute, so a
	 * name can be in one Class only, whatever its case
	 */
	private static void subclassTaken(long setId, String docClass, AttributeOption renamed, String name)
			throws PersistenceException {
		String key = fold(name);
		for (AttributeOption option : options().findByAttribute(setId, SUBCLASS))
			if ((renamed == null || option.getId() != renamed.getId())
					&& fold(StringUtils.strip(option.getValue())).equals(key))
				throw new NameTaken(docClass.equals(option.getCategory())
						? "Class %s has a Subclass named %s already.".formatted(docClass, option.getValue())
						: "Class %s has a Subclass named %s already, and a Subclass's name can be in one Class only."
								.formatted(option.getCategory(), option.getValue()));
	}

	/**
	 * Refuses a name LogicalDOC's options of the attribute have exactly, as they're unique by value in it (its index
	 * {@code AK_EXTOPTION}): another Class's Subclass, or a removed option's kept value
	 */
	private void takenExactly(long setId, String attribute, String name, Long renamedId) throws NameTaken {
		List<Map<String, Object>> found = jdbc.queryForList("""
				select ld_id, ld_deleted, ld_category from ld_extoption
				 where ld_setid = ? and ld_attribute = ? and ld_value = ?
				""", setId, attribute, name);
		for (Map<String, Object> row : found) {
			if (renamedId != null && renamedId.equals(((Number) row.get("ld_id")).longValue()))
				continue;
			Object category = row.get("ld_category");
			if (((Number) row.get("ld_deleted")).intValue() == 0 && SUBCLASS.equals(attribute) && category != null)
				throw new NameTaken(("Class %s has a Subclass named %s already, and a Subclass's name can be in one "
						+ "Class only.").formatted(category, name));
			throw new NameTaken("The name %s can't be used. Choose another.".formatted(name));
		}
	}

	private static String fold(String name) {
		return name == null ? "" : name.toLowerCase(Locale.ROOT);
	}

	private static Optional<AttributeOption> find(List<AttributeOption> list, String name) {
		return list.stream().filter(o -> Objects.equals(o.getValue(), name)).findFirst();
	}

	private AttributeOption classOption(long setId, String name) throws PersistenceException {
		return find(options().findByAttribute(setId, CLASS), name).orElseThrow(() -> noClass(name));
	}

	private static NotFound noClass(String name) {
		return new NotFound("There's no Class named %s. Someone may have renamed or removed it meanwhile."
				.formatted(name));
	}

	private static NotFound noSubclass(String docClass, String name) {
		return new NotFound("Class %s has no Subclass named %s. Someone may have renamed or removed it meanwhile."
				.formatted(docClass, name));
	}

	private static int next(List<AttributeOption> list) {
		return list.stream().mapToInt(AttributeOption::getPosition).max().orElse(-1) + 1;
	}

	/** @return the profile's attribute set, which holds both lists */
	private static long setId() {
		Attribute attribute = ProfileSchema.get().template().getAttribute(CLASS);
		if (attribute == null || attribute.getSetId() == null)
			throw new IllegalStateException("The profile's Class has no list");
		return attribute.getSetId();
	}

	private static AttributeOptionDAO options() {
		return AttributeOptionDAO.get();
	}
}
