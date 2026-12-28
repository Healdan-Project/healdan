// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.properties;

import java.text.Normalizer;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

import javax.sql.DataSource;

import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.logicaldoc.core.PersistenceException;
import com.logicaldoc.core.PersistentObject;
import com.logicaldoc.core.folder.Folder;
import com.logicaldoc.core.metadata.Attribute;
import com.logicaldoc.core.metadata.AttributeOption;
import com.logicaldoc.core.metadata.AttributeOptionDAO;
import com.logicaldoc.core.metadata.AttributeSet;
import com.logicaldoc.core.metadata.AttributeSetDAO;
import com.logicaldoc.core.metadata.Template;
import com.logicaldoc.core.metadata.TemplateDAO;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.healdan.HealdanConstants;
import com.logicaldoc.healdan.HealdanRuleException;
import com.logicaldoc.healdan.admin.AdminArea;
import com.logicaldoc.healdan.admin.AdminEvent;
import com.logicaldoc.healdan.admin.AdminEvent.Change;
import com.logicaldoc.healdan.admin.AdminEvents;
import com.logicaldoc.healdan.admin.FieldRefusal;
import com.logicaldoc.healdan.admin.FieldRefusal.Field;
import com.logicaldoc.healdan.admin.settings.SettingsSave;
import com.logicaldoc.healdan.profile.ListWords;
import com.logicaldoc.healdan.profile.ProfileSchema;
import com.logicaldoc.healdan.profile.ProfileTemplateLock;
import com.logicaldoc.healdan.profile.PropertyKind;
import com.logicaldoc.healdan.profile.PropertyScope;
import com.logicaldoc.healdan.rules.StoredRows;
import com.logicaldoc.healdan.rules.StoredRows.FolderRow;
import com.logicaldoc.healdan.searchfolder.SearchFolderRuleDAO;
import com.logicaldoc.healdan.searchfolder.SearchFolderRuleDAO.Naming;
import com.logicaldoc.healdan.util.CacheEvictor;
import com.logicaldoc.healdan.util.StorableText;
import com.logicaldoc.healdan.util.Transactions;
import com.logicaldoc.util.spring.Context;

/**
 * Settings &gt; Properties' custom properties (Admin app Stage 2 spec section 7.7): the attributes of the
 * {@code Healdan profile} template that aren't the profile's own ({@link ProfileSchema#builtIn}).
 * <p>
 * A property is always optional, and inherited from folders as every attribute but the document-only ones is
 * ({@link ProfileSchema#inheritable}), after the built-in ones in the profile's order. Its internal name, the
 * attribute's, is made once from its first label ({@link #slug}) and never changes; its label can. Its kind
 * ({@link PropertyKind}) never changes. A List's choices are options of the profile's attribute set, which holds the
 * attribute too, so LogicalDOC keeps them when it stores the set; they follow the Class list's rules
 * ({@link ClassOptions}): a renamed choice carries every document and folder that holds it (the Trash's, removed
 * items' and workspace templates' folders included, the documents marked to be indexed again, versions keeping the old
 * word), and one that anything holds can't be removed. A property that anything holds a value of can't be removed.
 * Search folders' rules, the Trash's included, count too ({@link SearchFolderRuleDAO#naming}): a renamed choice is
 * renamed in their conditions, and nothing here takes away what one names, as a rule never goes stale.
 * <p>
 * A property applies to every Class or to the Classes it's given, which {@link PropertyScope} keeps and alone judges.
 * <p>
 * Each change is one transaction under the lists' lock ({@link ListWords#tryHoldForChange}), taken first, giving up
 * with {@link Busy} while people file throughout its short wait, and writes one row of the administration record
 * ({@link AdminEvents#record}, area {@code SETTINGS}). Every field is checked before anything is written. No method
 * takes a built-in property's name ({@link BuiltIn}), so nothing here changes, retypes, moves or removes one (Review
 * Focus 1 and 2). It checks nobody's rights: that's the route's.
 */
@Service
public class CustomProperties {

	/** The form's field of the label, which people know as the property's name */
	static final String NAME_FIELD = ClassOptions.NAME_FIELD;

	static final String KIND_FIELD = "kind";

	static final String CHOICES_FIELD = "choices";

	public static final String CLASSES_FIELD = "classes";

	/** The longest internal name made from a label, before a number that keeps it unique */
	static final int MAX_SLUG = 40;

	/** The internal name of a label with no letter or digit a name keeps */
	static final String NO_SLUG = "property";

	static final String ADDED = "property.added";

	static final String CHANGED = "property.changed";

	static final String REMOVED = "property.removed";

	static final String REORDERED = "property.reordered";

	public static final String HIDDEN_CLEARED = "property.hidden-cleared";

	/** The record's target kind */
	static final String TARGET = "property";

	/** The record's words for a property with no list of Classes, and for one with an empty list */
	private static final String EVERY_CLASS = "Every Class";

	private static final String NO_CLASS = "No Class";

	/** Where each built-in property's value comes from */
	private static final Map<String, String> SOURCES = Map.ofEntries(
			Map.entry(HealdanConstants.ATTR_CLIENT, BuiltInProperty.SOURCE_MATTER),
			Map.entry(HealdanConstants.ATTR_MATTER, BuiltInProperty.SOURCE_MATTER),
			Map.entry(HealdanConstants.ATTR_AUTHOR, BuiltInProperty.SOURCE_FILER),
			Map.entry(HealdanConstants.ATTR_TYPIST, BuiltInProperty.SOURCE_FILER),
			Map.entry(HealdanConstants.ATTR_DOCCLASS, BuiltInProperty.SOURCE_CLASS),
			Map.entry(HealdanConstants.ATTR_DOCSUBCLASS, BuiltInProperty.SOURCE_SUBCLASS),
			Map.entry(HealdanConstants.ATTR_COMMENTS, BuiltInProperty.SOURCE_TYPED),
			Map.entry(HealdanConstants.ATTR_LEGACYDOCNUM, BuiltInProperty.SOURCE_LEGACY),
			Map.entry(HealdanConstants.ATTR_EMAILFROM, BuiltInProperty.SOURCE_EMAIL),
			Map.entry(HealdanConstants.ATTR_EMAILTO, BuiltInProperty.SOURCE_EMAIL),
			Map.entry(HealdanConstants.ATTR_EMAILCC, BuiltInProperty.SOURCE_EMAIL),
			Map.entry(HealdanConstants.ATTR_EMAILSUBJECT, BuiltInProperty.SOURCE_EMAIL),
			Map.entry(HealdanConstants.ATTR_EMAILSENT, BuiltInProperty.SOURCE_EMAIL),
			Map.entry(HealdanConstants.ATTR_EMAILRECEIVED, BuiltInProperty.SOURCE_EMAIL),
			Map.entry(HealdanConstants.ATTR_EMAILMESSAGEID, BuiltInProperty.SOURCE_EMAIL));

	/** Tests: run at the end of a change's transaction, before it commits */
	static volatile Runnable beforeCommit;

	private final ProfileSchema schema;

	private final ListWords words;

	private final WordRows rows;

	private final AdminEvents events;

	private final SettingsSave settingsSave;

	private final ProfileTemplateLock templateLock;

	private final TransactionTemplate transactions;

	private final JdbcTemplate jdbc;

	private final CacheEvictor evictor;

	private final PropertyScope scope;

	private final SearchFolderRuleDAO searchFolders;

	private final StoredRows folders;

	@Autowired
	public CustomProperties(ProfileSchema schema, ListWords words, WordRows rows, AdminEvents events,
			SettingsSave settingsSave, ProfileTemplateLock templateLock, PlatformTransactionManager transactionManager,
			DataSource dataSource, CacheEvictor evictor, PropertyScope scope, SearchFolderRuleDAO searchFolders,
			StoredRows folders) {
		this.schema = schema;
		this.words = words;
		this.rows = rows;
		this.events = events;
		this.settingsSave = settingsSave;
		this.templateLock = templateLock;
		this.transactions = new TransactionTemplate(transactionManager);
		this.jdbc = new JdbcTemplate(dataSource);
		this.evictor = evictor;
		this.scope = scope;
		this.searchFolders = searchFolders;
		this.folders = folders;
	}

	/**
	 * @return the bean in the application context
	 */
	public static CustomProperties get() {
		return Context.get(CustomProperties.class);
	}

	/**
	 * @return the custom properties in the profile's order, each with its choices, how many documents hold a value
	 *         of it, whether anything does and how many of each Class, read with a statement for each whatever
	 *         the list's length; an attribute of a kind Healdan doesn't offer (a section, a folder, a document), which only
	 *         LogicalDOC's own editor makes, isn't among them
	 * @throws PersistenceException if the choices can't be read
	 */
	public List<CustomProperty> list() throws PersistenceException {
		List<Map.Entry<String, Attribute>> custom = custom(schema.template());
		List<String> names = custom.stream().map(Map.Entry::getKey).toList();
		Map<String, Long> documents = rows.documentsWithValue(names);
		Set<String> held = rows.valuesHeld(names);
		Map<String, Map<String, Long>> heldByClass = heldByClass(names);
		Map<String, List<String>> classes = scope.all();
		Map<String, Long> clearable = clearable(names, classes);
		// Every List's choices in a statement per attribute set (one, the profile's, but for a List LogicalDOC's editor
		// made on another), never one per property
		Map<Long, List<AttributeOption>> bySet = new HashMap<>();
		List<CustomProperty> list = new ArrayList<>();
		for (Map.Entry<String, Attribute> entry : custom) {
			Attribute attribute = entry.getValue();
			List<String> choices = List.of();
			if (PropertyKind.of(attribute) == PropertyKind.LIST) {
				Long setId = attribute.getSetId();
				if (!bySet.containsKey(setId))
					bySet.put(setId, optionDao().findByAttribute(setId, null));
				choices = bySet.get(setId).stream().filter(o -> entry.getKey().equals(o.getAttribute()))
						.map(AttributeOption::getValue).toList();
			}
			list.add(new CustomProperty(entry.getKey(), label(entry.getKey(), attribute), PropertyKind.of(attribute),
					choices, documents.getOrDefault(entry.getKey(), 0L), held.contains(entry.getKey()),
					classes.get(entry.getKey()), heldByClass.getOrDefault(entry.getKey(), Map.of()),
					clearable.getOrDefault(entry.getKey(), 0L)));
		}
		return list;
	}

	/**
	 * @param name a custom property's internal name
	 * @return a List's choices in their order, each with how many documents not in the Trash hold it, whether
	 *         anything holds it and how many hold it hidden; none for another kind
	 * @throws BuiltIn if it names a built-in property
	 * @throws NotFound if there's no such custom property
	 * @throws PersistenceException if the choices can't be read
	 */
	public List<ChoiceRow> choices(String name) throws PersistenceException {
		return choices(name, true, true);
	}

	/**
	 * {@link #choices(String)} for a caller that has read {@link #list()}: a List with no hidden value, or none a clear
	 * would take, isn't asked how many each choice has, as those queries read every holder.
	 *
	 * @param property the property, as the list answered it
	 * @return as {@link #choices(String)}
	 * @throws NotFound if it was removed since
	 * @throws PersistenceException if the choices can't be read
	 */
	public List<ChoiceRow> choices(CustomProperty property) throws PersistenceException {
		boolean hidden = property.heldByClass().keySet().stream()
				.anyMatch(docClass -> !scope.covers(property.classes(), docClass));
		return choices(property.name(), hidden, hidden && property.hiddenClearable() > 0);
	}

	private List<ChoiceRow> choices(String name, boolean countHidden, boolean countClearable)
			throws PersistenceException {
		Attribute attribute = find(schema.template(), name);
		if (PropertyKind.of(attribute) != PropertyKind.LIST)
			return List.of();
		Map<String, Long> documents = rows.documentsByWord(name, null);
		Set<String> held = rows.heldWords(name);
		List<String> classes = scope.classesOf(name);
		String defaultClass = scope.classOf(null);
		Map<String, Long> hidden = countHidden ? rows.hiddenByWord(name, classes, defaultClass) : Map.of();
		Map<String, Long> clearable = countClearable ? rows.clearableByWord(name, classes, defaultClass) : Map.of();
		return options(attribute, name).stream().map(o -> new ChoiceRow(o.getValue(), o.getPosition(),
				documents.getOrDefault(o.getValue(), 0L), held.contains(o.getValue()),
				hidden.getOrDefault(o.getValue(), 0L), clearable.getOrDefault(o.getValue(), 0L))).toList();
	}

	/**
	 * @return the profile's own properties that the template has, in the seeds' order, each with where its value
	 *         comes from
	 */
	public List<BuiltInProperty> builtIn() {
		Template template = schema.template();
		List<BuiltInProperty> list = new ArrayList<>();
		for (String name : schema.builtIn()) {
			Attribute attribute = template.getAttribute(name);
			if (attribute != null)
				list.add(new BuiltInProperty(name, label(name, attribute), SOURCES.get(name),
						ProfileSchema.isEmailOnly(name)));
		}
		return list;
	}

	/**
	 * Adds a property after every other, optional and inherited from folders.
	 *
	 * @param label the name people see, trimmed here
	 * @param kind what it holds
	 * @param choices a List's choices in their order, each trimmed here; null or empty for another kind
	 * @param classes the Classes it applies to, each a word of the Class list; null for every Class
	 * @param actor who adds it
	 * @return the property, with the internal name made from the label
	 * @throws FieldRefusal ({@code name}, {@code kind}, {@code choices}, {@code classes}) for an empty list of Classes,
	 *         a Class the list doesn't offer or one given twice, a label that's blank, too long or holds
	 *         what Healdan can't keep, no kind, a List with no choice, a choice that's blank, too long, can't be kept
	 *         or is named twice, or choices for another kind; every field refused at once
	 * @throws NameTaken ({@code name}) if another property, built-in ones included, has the label, compared trimmed
	 *         and without case
	 * @throws Busy if people filed throughout its short wait for the lists' lock; nothing changed
	 * @throws PersistenceException if it can't be stored
	 */
	public CustomProperty add(String label, PropertyKind kind, List<String> choices, List<String> classes, User actor)
			throws PersistenceException {
		Objects.requireNonNull(actor, "actor");
		List<Field> refused = new ArrayList<>();
		String clean = text(label, NAME_FIELD, "A name", refused);
		if (kind == null)
			refused.add(new Field(KIND_FIELD, FieldRefusal.REQUIRED, "Choose a kind."));
		List<String> list = kind == null ? List.of() : choices(kind, choices, refused);
		classes(classes, refused);
		if (!refused.isEmpty())
			throw new FieldRefusal(refused);

		// Made outside the lock, as it reads every document's and folder's values; checked again inside
		String[] name = { freeName(clean) };
		List<String> limited = new ArrayList<>();
		change(() -> {
			Template template = schema.template();
			labelTaken(template, null, clean);
			if (template.getAttribute(name[0]) != null || nameTaken(name[0]))
				name[0] = freeName(clean);
			// Again under the lock, as a Class may have been renamed or removed since
			if (classes != null)
				limited.addAll(checked(classes));

			Attribute attribute = new Attribute();
			attribute.setLabel(clean);
			attribute.setType(kind.type());
			attribute.setEditor(kind.editor());
			attribute.setMandatory(false);
			attribute.setPosition(template.getTemplateAttributes().values().stream().mapToInt(Attribute::getPosition)
					.max().orElse(-1) + 1);
			if (kind == PropertyKind.LIST) {
				AttributeSet set = profileSet();
				attribute.setSetId(set.getId());
				// The set holds the attribute, or LogicalDOC drops its options when it stores the set
				set.getTemplateAttributes().put(name[0], new Attribute(attribute));
				AttributeSetDAO.get().store(set);
			}
			template.getTemplateAttributes().put(name[0], attribute);
			TemplateDAO.get().store(template);
			for (int i = 0; i < list.size(); i++) {
				AttributeOption option = new AttributeOption(attribute.getSetId(), name[0], list.get(i));
				option.setPosition(i);
				optionDao().store(option);
			}
			// Null for every Class too, which takes away any row left under the name
			scope.set(name[0], classes == null ? null : limited);

			Map<String, Change> changes = new LinkedHashMap<>();
			changes.put("name", new Change(null, name[0]));
			changes.put("label", new Change(null, clean));
			changes.put("kind", new Change(null, kind.name()));
			if (kind == PropertyKind.LIST)
				changes.put("choices", new Change(null, String.join(", ", list)));
			if (classes != null)
				changes.put(CLASSES_FIELD, new Change(null, words(limited)));
			record(ADDED, clean, changes, actor);
			return null;
		});
		return new CustomProperty(name[0], clean, kind, list, 0, false, classes == null ? null : limited, Map.of(), 0);
	}

	/**
	 * Changes a property's label and, for a List, its choices: each choice the edits name is kept, renamed or added,
	 * in their order, and each they don't name is removed. A renamed choice carries every document and folder that
	 * holds it, as a Class's rename does. The internal name and the kind never change. An edit that changes nothing
	 * isn't recorded.
	 *
	 * @param name the property's internal name
	 * @param label its label, trimmed here
	 * @param choices a List's choices as the edit leaves them; null to leave them as they are, and null or empty for
	 *        another kind
	 * @param classes null to leave the Classes it applies to as they are; empty for every Class; else the Classes, as
	 *        {@link #add} takes them
	 * @param actor who edits it
	 * @return the property as it is now
	 * @throws BuiltIn if it names a built-in property
	 * @throws NotFound if there's no such custom property, or a choice an edit names isn't in its list
	 * @throws FieldRefusal ({@code name}, {@code choices}, {@code classes}) as {@link #add} refuses them, and a choice named
	 *         twice
	 * @throws NameTaken ({@code name}) for a label another property has; ({@code choices}) for a new name that another
	 *         choice of the list has now, compared trimmed and without case (so two choices are never merged, nor
	 *         swapped in one edit), or that LogicalDOC keeps for a removed choice
	 * @throws InUse if a document or folder holds a choice the edit removes, or a search folder's condition does, or a
	 *         search folder's rule names the property and its Class would lose it, in the Trash or not
	 * @throws Busy if people filed throughout its short wait for the lists' lock; nothing changed
	 * @throws PersistenceException if it can't be stored; nothing changed
	 */
	public CustomProperty edit(String name, String label, List<ChoiceEdit> choices, Optional<List<String>> classes,
			User actor) throws PersistenceException {
		Objects.requireNonNull(actor, "actor");
		PropertyKind kind = PropertyKind.of(find(schema.template(), name));
		List<Field> refused = new ArrayList<>();
		String clean = text(label, NAME_FIELD, "A name", refused);
		List<ChoiceEdit> edits = choices == null ? null : choiceEdits(kind, choices, refused);
		if (classes != null)
			classes(classes.orElse(null), refused);
		if (!refused.isEmpty())
			throw new FieldRefusal(refused);

		change(() -> {
			Template template = schema.template();
			Attribute attribute = find(template, name);
			String before = label(name, attribute);
			labelTaken(template, name, clean);
			Map<String, Change> changes = new LinkedHashMap<>();
			if (classes != null)
				editClasses(name, before, classes.orElse(null), changes);

			if (edits != null && kind == PropertyKind.LIST)
				editChoices(name, before, attribute, edits, changes);

			if (!clean.equals(attribute.getLabel())) {
				attribute.setLabel(clean);
				TemplateDAO.get().store(template);
				AttributeSet set = profileSet();
				Attribute inSet = set.getTemplateAttribute(name);
				if (inSet != null && Objects.equals(attribute.getSetId(), set.getId())) {
					inSet.setLabel(clean);
					AttributeSetDAO.get().store(set);
				}
				changes.put("label", new Change(before, clean));
			}
			if (!changes.isEmpty())
				record(CHANGED, clean, changes, actor);
			return null;
		});
		Attribute attribute = find(schema.template(), name);
		return view(name, attribute, rows.documentsWithValue(List.of(name)).getOrDefault(name, 0L),
				rows.valuesHeld(List.of(name)).contains(name));
	}

	/**
	 * Removes a property no document or folder holds a value of and no search folder's rule names, in the Trash or not,
	 * with its choices. Earlier versions keep their values, and its internal name is never made again.
	 *
	 * @param name the property's internal name
	 * @param actor who removes it
	 * @throws BuiltIn if it names a built-in property
	 * @throws NotFound if there's no such custom property
	 * @throws InUse if a document or folder holds a value of it or a search folder's rule names it, in the Trash or not
	 * @throws Busy if people filed throughout its short wait for the lists' lock; nothing changed
	 * @throws PersistenceException if it can't be stored
	 */
	public void remove(String name, User actor) throws PersistenceException {
		Objects.requireNonNull(actor, "actor");
		find(schema.template(), name);
		change(() -> {
			Template template = schema.template();
			Attribute attribute = find(template, name);
			String label = label(name, attribute);
			long[] held = rows.valueHeld(name);
			NamingRules rules = rules(searchFolders.naming(name));
			WordUse use = new WordUse(held[0], held[1], rules.live(), held[2] + rules.inTrash());
			if (use.held())
				throw new InUse("Property " + label, use, rules);
			PropertyKind kind = PropertyKind.of(attribute);
			List<String> choices = kind == PropertyKind.LIST
					? options(attribute, name).stream().map(AttributeOption::getValue).toList()
					: List.of();

			template.getTemplateAttributes().remove(name);
			TemplateDAO.get().store(template);
			AttributeSet set = profileSet();
			if (Objects.equals(attribute.getSetId(), set.getId())) {
				/*
				 * Its choices deleted for good (nothing holds them): LogicalDOC's delete only renames an option to
				 * value.<id>, and its every later store of the set renames again each one of an attribute the set
				 * lacks (deleteOrphaned reads deleted options too), until the value overflows its column and every
				 * store of the set fails. The name stays taken through this removal's record (nameTaken).
				 */
				jdbc.update("delete from ld_extoption where ld_setid = ? and ld_attribute = ?", set.getId(), name);
				evictor.evictAttributeOptions();
				if (set.getTemplateAttributes().remove(name) != null)
					AttributeSetDAO.get().store(set);
			}
			jdbc.update("delete from hd_local_value where hd_attribute = ?", name);
			List<String> classes = scope.classesOf(name);
			scope.removedProperty(name);

			Map<String, Change> changes = new LinkedHashMap<>();
			changes.put("name", new Change(name, null));
			changes.put("label", new Change(label, null));
			changes.put("kind", new Change(kind.name(), null));
			if (kind == PropertyKind.LIST)
				changes.put("choices", new Change(String.join(", ", choices), null));
			if (classes != null)
				changes.put(CLASSES_FIELD, new Change(words(classes), null));
			record(REMOVED, label, changes, actor);
			return null;
		});
	}

	/**
	 * Clear Hidden Values: takes a property's own values, and their local marks, off every document and folder whose Class
	 * it doesn't apply to, the Trash's included, but a folder's that still shows below it, so nobody loses a value they
	 * can see ({@link WordRows#clearHidden}). What inherited a cleared value follows at once. It can't be undone.
	 * Shortcuts and versions keep theirs, and the documents not in the Trash are marked to be indexed again. Which values
	 * are hidden is judged now, by the Default Class of this moment for an object with none of its own. With nothing to
	 * clear it changes and records nothing.
	 *
	 * @param name the property's internal name
	 * @param choice for a List, one choice, to clear only the values that are it; null for every value
	 * @param actor who clears them
	 * @return how many documents' and folders' own values it cleared
	 * @throws BuiltIn if it names a built-in property
	 * @throws NotFound if there's no such custom property, or it has no such choice
	 * @throws Busy if people filed throughout its short wait for the lists' lock; nothing changed
	 * @throws PersistenceException if it can't be stored; nothing changed
	 */
	public long clearHidden(String name, String choice, User actor) throws PersistenceException {
		Objects.requireNonNull(actor, "actor");
		checkChoice(name, find(schema.template(), name), choice);
		long[] cleared = new long[1];
		change(() -> {
			Attribute attribute = find(schema.template(), name);
			checkChoice(name, attribute, choice);
			cleared[0] = rows.clearHidden(name, choice, scope.classesOf(name), scope.classOf(null)).total();
			if (cleared[0] == 0)
				return null;
			Map<String, Change> changes = new LinkedHashMap<>();
			if (choice != null)
				changes.put("choice", new Change(null, choice));
			changes.put("values", new Change(Long.toString(cleared[0]), "0"));
			record(HIDDEN_CLEARED, label(name, attribute), changes, actor);
			return null;
		});
		return cleared[0];
	}

	/** Refuses a choice the property's list doesn't have, exactly; null is none asked for */
	private static void checkChoice(String name, Attribute attribute, String choice) throws PersistenceException {
		if (choice != null && (PropertyKind.of(attribute) != PropertyKind.LIST
				|| options(attribute, name).stream().noneMatch(o -> choice.equals(o.getValue()))))
			throw noChoice(label(name, attribute), choice);
	}

	private static NotFound noChoice(String label, String choice) {
		return new NotFound("%s has no choice %s. Someone may have changed it meanwhile.".formatted(label, choice));
	}

	/**
	 * Puts the custom properties in a new order, after the built-in ones, which never move.
	 *
	 * @param names every custom property's internal name, once each, in the new order
	 * @param actor who orders them
	 * @throws BuiltIn if it names a built-in property
	 * @throws HealdanRuleException if the names aren't the list as it is now, which someone may have changed
	 * @throws Busy if people filed throughout its short wait for the lists' lock; nothing changed
	 * @throws PersistenceException if it can't be stored
	 */
	public void order(List<String> names, User actor) throws PersistenceException {
		Objects.requireNonNull(actor, "actor");
		Objects.requireNonNull(names, "names");
		Template now = schema.template();
		for (String name : names)
			if (schema.isBuiltIn(name))
				throw new BuiltIn(label(name, now.getAttribute(name)));
		change(() -> {
			Template template = schema.template();
			List<Map.Entry<String, Attribute>> custom = custom(template);
			List<String> current = custom.stream().map(Map.Entry::getKey).toList();
			if (names.size() != current.size() || !new HashSet<>(names).equals(new HashSet<>(current)))
				throw new HealdanRuleException(
						"The custom properties have changed since the page was loaded. Reload it and try again.");
			if (names.equals(current))
				return null;

			int position = template.getTemplateAttributes().entrySet().stream()
					.filter(e -> schema.isBuiltIn(e.getKey())).mapToInt(e -> e.getValue().getPosition()).max()
					.orElse(-1) + 1;
			for (String name : names)
				template.getAttribute(name).setPosition(position++);
			// The firm's attributes of no kind here keep their order, after them
			for (Map.Entry<String, Attribute> other : sorted(template))
				if (!schema.isBuiltIn(other.getKey()) && !names.contains(other.getKey()))
					other.getValue().setPosition(position++);
			TemplateDAO.get().store(template);

			Map<String, Change> changes = Map.of("order",
					new Change(labels(template, current), labels(template, names)));
			record(REORDERED, null, changes, actor);
			return null;
		});
	}

	/**
	 * The internal name a label makes: its letters and digits, lower case, accents taken off, at most
	 * {@link #MAX_SLUG} of them; {@link #NO_SLUG} for a label with none (one in a script with no Latin letters, or
	 * only symbols). {@code Review Date} makes {@code reviewdate}, and an
	 * accented e makes e.
	 *
	 * @param label a label
	 * @return its slug, before any number that makes it unique
	 */
	static String slug(String label) {
		String plain = Normalizer.normalize(label, Normalizer.Form.NFKD).replaceAll("\\p{M}+", "");
		String slug = plain.toLowerCase(Locale.ROOT).replaceAll("[^a-z0-9]+", "");
		if (slug.length() > MAX_SLUG)
			slug = slug.substring(0, MAX_SLUG);
		return slug.isEmpty() ? NO_SLUG : slug;
	}

	/**
	 * @return the label's slug, or the slug with the first number from 2 that makes it a name nothing uses
	 */
	private String freeName(String label) {
		String slug = slug(label);
		if (!nameTaken(slug))
			return slug;
		for (int n = 2;; n++)
			if (!nameTaken(slug + n))
				return slug + n;
	}

	/**
	 * @return true if the name is a built-in property's, or anything holds or held it: any template's or attribute
	 *         set's attribute, an option, a document's, folder's or version's value (empty or not), a local mark, or a
	 *         removed property's record (whose choices {@link #remove} deletes), so a property never takes over the
	 *         values of one removed
	 */
	private boolean nameTaken(String name) {
		if (schema.isBuiltIn(name))
			return true;
		return Boolean.TRUE.equals(jdbc.queryForObject("""
				select exists (select 1 from ld_template_ext where ld_name = ?)
				    or exists (select 1 from ld_attributeset_ext where ld_name = ?)
				    or exists (select 1 from ld_extoption where ld_attribute = ?)
				    or exists (select 1 from hd_local_value where hd_attribute = ?)
				    or exists (select 1 from ld_document_ext where ld_name = ?)
				    or exists (select 1 from ld_folder_ext where ld_name = ?)
				    or exists (select 1 from ld_version_ext where ld_name = ?)
				    or exists (select 1 from hd_admin_event
				                where hd_action = ? and hd_targetkind = ? and hd_detail like ?)
				""", Boolean.class, name, name, name, name, name, name, name, REMOVED, TARGET,
				// A name is [a-z0-9] only, so it needs no escaping in JSON or in a like pattern
				"%\"name\":{\"before\":\"" + name + "\"%"));
	}

	/**
	 * Gives a property the Classes an edit names, in the change's transaction, recording them if they differ. Refused
	 * while a search folder's rule names the property and its Class isn't among them, or it has no Class, as such a rule
	 * is offered the properties of every Class alone ({@link PropertyScope#offeredFor}).
	 */
	private void editClasses(String name, String label, List<String> classes, Map<String, Change> changes)
			throws HealdanRuleException {
		List<String> after = classes == null ? null : checked(classes);
		List<String> before = scope.classesOf(name);
		// The same Classes in another order, as after the Class list is reordered, are no change
		if (before == null ? after == null : after != null && new HashSet<>(before).equals(new HashSet<>(after)))
			return;
		if (after != null) {
			List<Naming> cut = searchFolders.naming(name).stream()
					.filter(rule -> rule.docClass() == null || !scope.covers(after, rule.docClass())).toList();
			if (!cut.isEmpty())
				throw InUse.classes(label, cut.stream().anyMatch(rule -> rule.docClass() == null) ? List.of()
						: cut.stream().map(Naming::docClass).distinct().toList(), rules(cut));
		}
		scope.set(name, after);
		changes.put(CLASSES_FIELD, new Change(words(before), words(after)));
	}

	/** @return these rules' search folders counted, and the first of them named, for a refusal */
	private NamingRules rules(List<Naming> naming) {
		List<Naming> trashLast = naming.stream().sorted(Comparator.comparing(Naming::inTrash)).toList();
		long inTrash = naming.stream().filter(Naming::inTrash).count();
		return new NamingRules(naming.size() - inTrash, inTrash,
				trashLast.stream().limit(NamingRules.MAX_NAMED).map(this::named)
						.filter(Objects::nonNull).toList());
	}

	/**
	 * Names a search folder and the matter or template it's in, walking up by id, as the Trash keeps the parents; null
	 * for one the Trash's job destroyed just now
	 */
	private NamingRules.Named named(Naming naming) {
		List<FolderRow> chain = new ArrayList<>();
		Set<Long> seen = new HashSet<>();
		FolderRow row = folders.folder(naming.folderId());
		while (row != null && row.id() != Folder.ROOTID && seen.add(row.id())) {
			chain.add(row);
			row = folders.folder(row.parentId());
		}
		if (chain.isEmpty())
			return null;
		// Up to a Store or the Templates Store, directly under the root; a matter's own folder or a template is in it
		String in = row != null && row.id() == Folder.ROOTID && chain.size() > 1 ? chain.get(chain.size() - 2).name()
				: null;
		return new NamingRules.Named(naming.folderId(), chain.get(0).name(), in, naming.inTrash());
	}

	/** Refuses, on {@link #CLASSES_FIELD}, a list of Classes that's empty, or names one not offered or one twice */
	private void classes(List<String> classes, List<Field> refused) {
		if (classes == null)
			return;
		if (classes.isEmpty()) {
			refused.add(new Field(CLASSES_FIELD, FieldRefusal.REQUIRED, "Choose at least one Class."));
			return;
		}
		List<String> offered = schema.classOptions();
		Set<String> seen = new HashSet<>();
		for (String word : classes)
			if (word == null || !offered.contains(word) || !seen.add(word)) {
				refused.add(new Field(CLASSES_FIELD, FieldRefusal.INVALID,
						"Choose each Class once, from the Class list. Reload the page and try again."));
				return;
			}
	}

	/** @return the Classes, checked as {@link #classes} does, in the Class list's order */
	private List<String> checked(List<String> classes) throws FieldRefusal {
		List<Field> refused = new ArrayList<>();
		classes(classes, refused);
		if (!refused.isEmpty())
			throw new FieldRefusal(refused);
		return schema.classOptions().stream().filter(classes::contains).toList();
	}

	/** @return a property's Classes as the record says them */
	private static String words(List<String> classes) {
		if (classes == null)
			return EVERY_CLASS;
		return classes.isEmpty() ? NO_CLASS : String.join(", ", classes);
	}

	/**
	 * Keeps, renames, adds and removes a List's choices, in the change's transaction, under the lock: every check
	 * first, then the writes
	 */
	private void editChoices(String name, String label, Attribute attribute, List<ChoiceEdit> edits,
			Map<String, Change> changes) throws PersistenceException {
		List<AttributeOption> current = options(attribute, name);
		Map<String, AttributeOption> byValue = new HashMap<>();
		current.forEach(o -> byValue.put(o.getValue(), o));

		for (ChoiceEdit edit : edits) {
			if (edit.from() != null && !byValue.containsKey(edit.from()))
				throw noChoice(label, edit.from());
			for (AttributeOption option : current)
				if (!option.getValue().equals(edit.from()) && fold(option.getValue()).equals(fold(edit.to())))
					throw new NameTaken(CHOICES_FIELD,
							"%s has a choice named %s already.".formatted(label, option.getValue()));
			AttributeOption own = edit.from() != null ? byValue.get(edit.from()) : null;
			if (!edit.to().equals(edit.from()))
				takenExactly(attribute.getSetId(), name, edit.to(), own);
		}
		Set<String> kept = new HashSet<>();
		edits.stream().map(ChoiceEdit::from).filter(Objects::nonNull).forEach(kept::add);
		List<AttributeOption> removed = current.stream().filter(o -> !kept.contains(o.getValue())).toList();
		List<Naming> naming = searchFolders.naming(name);
		for (AttributeOption option : removed) {
			long[] held = rows.held(name, option.getValue(), null);
			NamingRules rules = rules(naming.stream().filter(rule -> rule.values().contains(option.getValue())).toList());
			WordUse use = new WordUse(held[0], held[1], rules.live(), held[2] + rules.inTrash());
			if (use.held())
				throw new InUse("Choice %s of %s".formatted(option.getValue(), label), use, rules);
		}

		String before = String.join(", ", current.stream().map(AttributeOption::getValue).toList());
		for (AttributeOption option : removed)
			optionDao().delete(option.getId(), PersistentObject.DELETED_CODE_DEFAULT);
		long[] counts = new long[3];
		List<String> from = new ArrayList<>();
		List<String> to = new ArrayList<>();
		for (int i = 0; i < edits.size(); i++) {
			ChoiceEdit edit = edits.get(i);
			AttributeOption option;
			if (edit.from() == null) {
				option = new AttributeOption(attribute.getSetId(), name, edit.to());
			} else {
				option = byValue.get(edit.from());
				if (!edit.to().equals(edit.from())) {
					WordRows.Renamed renamed = rows.rename(name, null, edit.from(), edit.to());
					counts[0] += renamed.documents();
					counts[1] += renamed.folders();
					counts[2] += renamed.inTrash();
					searchFolders.renameValue(name, edit.from(), edit.to());
					from.add(edit.from());
					to.add(edit.to());
					option.setValue(edit.to());
				} else if (option.getPosition() == i) {
					continue;
				}
			}
			option.setPosition(i);
			optionDao().store(option);
		}
		for (int i = 0; i < from.size(); i++)
			words.renamed(name, null, from.get(i), to.get(i));

		String after = String.join(", ", edits.stream().map(ChoiceEdit::to).toList());
		if (!before.equals(after))
			changes.put("choices", new Change(before, after));
		if (!from.isEmpty()) {
			// A rule that holds two of the renamed choices is one search folder
			List<Naming> followed = naming.stream().filter(rule -> !Collections.disjoint(rule.values(), from)).toList();
			long trashed = followed.stream().filter(Naming::inTrash).count();
			changes.put("documents", new Change(null, Long.toString(counts[0])));
			changes.put("folders", new Change(null, Long.toString(counts[1])));
			changes.put("searchFolders", new Change(null, Long.toString(followed.size() - trashed)));
			changes.put("inTrash", new Change(null, Long.toString(counts[2] + trashed)));
			changes.put("renamed", new Change(String.join(", ", from), String.join(", ", to)));
		}
	}

	/**
	 * Refuses a choice LogicalDOC's options of the attribute have exactly but the one renamed, as they're unique by
	 * value in it (its index {@code AK_EXTOPTION}): a removed choice's kept value
	 */
	private void takenExactly(Long setId, String attribute, String choice, AttributeOption own) throws NameTaken {
		for (Long id : jdbc.queryForList(
				"select ld_id from ld_extoption where ld_setid = ? and ld_attribute = ? and ld_value = ?", Long.class,
				setId, attribute, choice))
			if (own == null || own.getId() != id)
				throw new NameTaken(CHOICES_FIELD, "The choice %s can't be used. Choose another.".formatted(choice));
	}

	/**
	 * A change: under Settings' lock, which a Settings &gt; Firm save takes to store the matter's label in the same
	 * template; one transaction, under the lists' lock, taken first; then the template's row ({@link ProfileTemplateLock},
	 * tried, never waited for), which every Healdan writer of the template takes before it reads it, as two stores of one
	 * read would lose the first's change (review finding M7). Either lock held by another throughout its short wait is
	 * {@link Busy}, nothing changed, saying which: people filing ({@link Busy#MESSAGE}), another administrator's change of a list
	 * ({@link Busy#CHANGING}), or a save of the template
	 * ({@link Busy#SAVING}).
	 */
	private void change(Transactions.Work<Void> work) throws PersistenceException {
		settingsSave.alone(() -> Transactions.run(transactions, () -> {
			if (!words.tryHoldForChange())
				throw new Busy(words.heldByAnotherChange() ? Busy.CHANGING : Busy.MESSAGE);
			if (!templateLock.tryHold())
				throw new Busy(Busy.SAVING);
			work.run();
			Runnable seam = beforeCommit;
			if (seam != null)
				seam.run();
			return null;
		}));
	}

	private void record(String action, String label, Map<String, Change> changes, User actor) {
		events.record(new AdminEvent(AdminArea.SETTINGS, action, TARGET, null, label, changes), actor);
	}

	/**
	 * @return the custom property of the name
	 * @throws BuiltIn if it names a built-in property
	 * @throws NotFound if the template has no custom property of the name, or one of no kind here
	 */
	private Attribute find(Template template, String name) throws HealdanRuleException {
		if (schema.isBuiltIn(name))
			throw new BuiltIn(label(name, template.getAttribute(name)));
		Attribute attribute = name == null ? null : template.getAttribute(name);
		if (attribute == null || PropertyKind.of(attribute) == null)
			throw new NotFound("There's no custom property %s. Someone may have removed it meanwhile.".formatted(name));
		return attribute;
	}

	/** @return the custom properties of a kind here, in the profile's order */
	private List<Map.Entry<String, Attribute>> custom(Template template) {
		return sorted(template).stream()
				.filter(e -> !schema.isBuiltIn(e.getKey()) && PropertyKind.of(e.getValue()) != null).toList();
	}

	private static List<Map.Entry<String, Attribute>> sorted(Template template) {
		return template.getTemplateAttributes().entrySet().stream()
				.sorted(Comparator.comparingInt((Map.Entry<String, Attribute> e) -> e.getValue().getPosition())
						.thenComparing(Map.Entry::getKey))
				.toList();
	}

	private CustomProperty view(String name, Attribute attribute, long documents, boolean held)
			throws PersistenceException {
		PropertyKind kind = PropertyKind.of(attribute);
		List<String> choices = kind == PropertyKind.LIST
				? options(attribute, name).stream().map(AttributeOption::getValue).toList()
				: List.of();
		return new CustomProperty(name, label(name, attribute), kind, choices, documents, held,
				scope.classesOf(name), heldByClass(List.of(name)).getOrDefault(name, Map.of()),
				clearable(List.of(name), scope.all()).getOrDefault(name, 0L));
	}

	/** @return how many values {@link #clearHidden} would clear now of each property named that's limited to Classes */
	private Map<String, Long> clearable(List<String> names, Map<String, List<String>> classes) {
		Map<String, List<String>> limited = new LinkedHashMap<>(classes);
		limited.keySet().retainAll(names);
		return rows.clearable(limited, scope.classOf(null));
	}

	/** @return each property's holders by their Class, by the Default Class as it is now */
	private Map<String, Map<String, Long>> heldByClass(List<String> names) {
		return rows.heldByClass(names, scope.classOf(null));
	}

	private static List<AttributeOption> options(Attribute attribute, String name) throws PersistenceException {
		return attribute.getSetId() == null ? List.of() : optionDao().findByAttribute(attribute.getSetId(), name);
	}

	/**
	 * Refuses a label another attribute has, built-in or not, compared trimmed and without case
	 */
	private static void labelTaken(Template template, String own, String label) throws NameTaken {
		for (Map.Entry<String, Attribute> other : template.getTemplateAttributes().entrySet())
			if (!other.getKey().equals(own) && fold(label(other.getKey(), other.getValue())).equals(fold(label)))
				throw new NameTaken("There's a property named %s already.".formatted(label(other.getKey(),
						other.getValue())));
	}

	private static String labels(Template template, List<String> names) {
		return String.join(", ", names.stream().map(n -> label(n, template.getAttribute(n))).toList());
	}

	private static String label(String name, Attribute attribute) {
		return attribute == null ? name : StringUtils.defaultIfBlank(attribute.getLabel(), name);
	}

	/** @return a List's choices trimmed, checked, refusals added; another kind's none, refused if it has any */
	private static List<String> choices(PropertyKind kind, List<String> choices, List<Field> refused) {
		if (kind != PropertyKind.LIST) {
			if (choices != null && !choices.isEmpty())
				refused.add(new Field(CHOICES_FIELD, FieldRefusal.INVALID, "Only a List has choices."));
			return List.of();
		}
		if (choices == null || choices.isEmpty()) {
			refused.add(new Field(CHOICES_FIELD, FieldRefusal.REQUIRED, "Add at least one choice."));
			return List.of();
		}
		List<String> clean = new ArrayList<>();
		for (String choice : choices) {
			String text = text(choice, CHOICES_FIELD, "A choice", refused);
			if (text == null)
				return List.of();
			clean.add(text);
		}
		return unique(clean, refused) ? clean : List.of();
	}

	/**
	 * @return a List's edits with their new names trimmed and checked, refusals added: an edit that's no choice, and a
	 *         choice two edits name as theirs, are refusals of the field, never a fault
	 */
	private static List<ChoiceEdit> choiceEdits(PropertyKind kind, List<ChoiceEdit> edits, List<Field> refused) {
		if (kind != PropertyKind.LIST) {
			if (!edits.isEmpty())
				refused.add(new Field(CHOICES_FIELD, FieldRefusal.INVALID, "Only a List has choices."));
			return List.of();
		}
		Set<String> froms = new HashSet<>();
		for (ChoiceEdit edit : edits) {
			if (edit == null) {
				refused.add(new Field(CHOICES_FIELD, FieldRefusal.INVALID, "Each choice needs a name."));
				return List.of();
			}
			if (edit.from() != null && !froms.add(edit.from())) {
				refused.add(new Field(CHOICES_FIELD, FieldRefusal.INVALID,
						"The choice %s is named twice. Reload the page and try again.".formatted(edit.from())));
				return List.of();
			}
		}
		List<String> names = choices(kind, edits.stream().map(ChoiceEdit::to).toList(), refused);
		if (names.isEmpty())
			return List.of();
		List<ChoiceEdit> clean = new ArrayList<>();
		for (int i = 0; i < edits.size(); i++)
			clean.add(new ChoiceEdit(edits.get(i).from(), names.get(i)));
		return clean;
	}

	/** @return false, with a refusal added, if two choices have one name, trimmed and without case */
	private static boolean unique(List<String> choices, List<Field> refused) {
		Set<String> seen = new HashSet<>();
		for (String choice : choices)
			if (!seen.add(fold(choice))) {
				refused.add(new Field(CHOICES_FIELD, FieldRefusal.TAKEN,
						"There are two choices named %s.".formatted(choice)));
				return false;
			}
		return true;
	}

	/**
	 * @return the text trimmed; null, with a refusal added, if it's blank, too long or holds what Healdan can't keep
	 */
	private static String text(String text, String field, String what, List<Field> refused) {
		String clean = StringUtils.strip(text);
		if (StringUtils.isEmpty(clean))
			refused.add(new Field(field, FieldRefusal.REQUIRED, "%s can't be empty.".formatted(what)));
		else if (!StorableText.holds(clean))
			refused.add(new Field(field, FieldRefusal.INVALID,
					"%s cannot contain %s.".formatted(what, StorableText.CANT_KEEP)));
		else if (clean.codePointCount(0, clean.length()) > ClassOptions.MAX_LENGTH)
			refused.add(new Field(field, FieldRefusal.TOO_LONG,
					"%s cannot be longer than %d characters.".formatted(what, ClassOptions.MAX_LENGTH)));
		else
			return clean;
		return null;
	}

	private static String fold(String text) {
		return text == null ? "" : StringUtils.strip(text).toLowerCase(Locale.ROOT);
	}

	/** @return the profile's attribute set, which holds the Class and Subclass lists and every custom List */
	private AttributeSet profileSet() throws PersistenceException {
		Attribute docClass = schema.template().getAttribute(HealdanConstants.ATTR_DOCCLASS);
		if (docClass == null || docClass.getSetId() == null)
			throw new IllegalStateException("The profile's Class has no list");
		return AttributeSetDAO.get().initialize(AttributeSetDAO.get().findById(docClass.getSetId()));
	}

	private static AttributeOptionDAO optionDao() {
		return AttributeOptionDAO.get();
	}
}
