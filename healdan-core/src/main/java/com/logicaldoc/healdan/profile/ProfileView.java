// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.profile;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import com.logicaldoc.core.PersistenceException;
import com.logicaldoc.core.document.Document;
import com.logicaldoc.core.folder.Folder;
import com.logicaldoc.core.folder.FolderDAO;
import com.logicaldoc.core.metadata.Attribute;
import com.logicaldoc.core.metadata.AttributeOption;
import com.logicaldoc.core.metadata.AttributeOptionDAO;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.healdan.HealdanConstants;
import com.logicaldoc.healdan.matter.FolderPosition;
import com.logicaldoc.healdan.matter.MatterLocator;
import com.logicaldoc.healdan.setting.HealdanSettings;
import com.logicaldoc.util.spring.Context;

/**
 * The Healdan profile as a form: each field with its value and where the value
 * comes from (M2 spec section 6.7). A value is local when it was set on the
 * document itself; otherwise it is inherited from the nearest folder, up to
 * the matter's workspace, that set it; the install's default Class, and
 * Author and Typist on a new document, are defaults. Read only: it changes
 * nothing.
 * <p>
 * A custom property that doesn't apply to the object's Class ({@link PropertyScope}; the properties-by-Class design,
 * section 5.4) is answered empty here, so that no caller can show the value the object keeps for it. So is an email's
 * property on a document that isn't an email ({@link ProfileSchema#isEmailOnly}; the built-in property conditions
 * design, section 4).
 */
@Component
public class ProfileView {

	/** Where a value comes from */
	public enum Source {
		/** From a folder above, or the workspace for client and matter */
		INHERITED,
		/** Set on the document itself */
		LOCAL,
		/** The install's default Class, or the creator as Author and Typist of a new document */
		DEFAULT
	}

	/**
	 * One value of a field picked from a list.
	 *
	 * @param value the value
	 * @param label what to show, the value when the option has no label
	 * @param docClass for a Subclass, the Class it belongs to (the option's
	 *        category); otherwise null
	 */
	public record Option(String value, String label, String docClass) {
	}

	/**
	 * One field of the profile.
	 *
	 * @param name the attribute's name
	 * @param label its label, the name when it has none
	 * @param type CE's attribute type
	 * @param required whether it must have a value
	 * @param editable false for client, matter, the email fields and read-only
	 *        attributes
	 * @param value the value: a String, Long, Double, Date or Boolean, the id
	 *        (a Long) of a user, folder or document; null when there is none
	 * @param source where the value comes from; null when there is no value
	 * @param inheritedFromId the folder an inherited value comes from, or null
	 * @param inheritedFromName that folder's name, or null
	 * @param overridesId for a local value, the folder whose value it takes the
	 *        place of (the nearest that sets the property); null when no
	 *        folder would supply one, for every other source, and in the form
	 *        for a new document
	 * @param overridesName that folder's name, or null
	 * @param options the values to pick from, in order; null for a field that
	 *        isn't picked from a list
	 * @param classes the Classes a custom property applies to, empty for none;
	 *        null for a built-in property and for one that applies to every
	 *        Class
	 * @param hidden true for a custom property that doesn't apply to the
	 *        object's Class, and for an email's property on a document that
	 *        isn't an email: its value, source, inheritedFrom and overrides
	 *        are null, whatever the object keeps, and the rest is as if it
	 *        applied. For the server alone: no answer carries it
	 */
	public record ProfileField(String name, String label, Attribute.Type type, boolean required, boolean editable,
			Object value, Source source, Long inheritedFromId, String inheritedFromName, Long overridesId,
			String overridesName, List<Option> options, List<String> classes, boolean hidden) {

		/** @return this field as the Classes given have it: emptied when it doesn't apply to the object's */
		private ProfileField limitedTo(List<String> classes, boolean applies) {
			return applies
					? new ProfileField(name, label, type, required, editable, value, source, inheritedFromId,
							inheritedFromName, overridesId, overridesName, options, classes, false)
					: new ProfileField(name, label, type, required, editable, null, null, null, null, null, null,
							options, classes, true);
		}
	}

	/** A folder on the way from a folder up to its matter's workspace, with its local attributes */
	private record Step(long id, String name, Set<String> locals) {
	}

	private final ProfileSchema schema;

	private final Inheritance inheritance;

	private final LocalValueDAO localValues;

	private final MatterLocator locator;

	private final HealdanSettings settings;

	private final PropertyScope scope;

	@Autowired
	public ProfileView(ProfileSchema schema, Inheritance inheritance, LocalValueDAO localValues, MatterLocator locator,
			HealdanSettings settings, PropertyScope scope) {
		this.schema = schema;
		this.inheritance = inheritance;
		this.localValues = localValues;
		this.locator = locator;
		this.settings = settings;
		this.scope = scope;
	}

	public static ProfileView get() {
		return Context.get(ProfileView.class);
	}

	/**
	 * @param folderId the folder a new document goes into
	 * @param user who files it
	 * @return the form for the new document: the inheritable values it would
	 *         get, and the user as Author and Typist
	 * @throws PersistenceException error at data layer
	 */
	public List<ProfileField> forNewDocument(long folderId, User user) throws PersistenceException {
		Map<String, Object> inherited = inheritance.inheritedFrom(folderId);
		Set<String> inheritable = schema.inheritable();
		List<Step> steps = walk(folderId);

		List<ProfileField> fields = new ArrayList<>();
		for (Map.Entry<String, Attribute> definition : definitions()) {
			String name = definition.getKey();
			if (HealdanConstants.ATTR_AUTHOR.equals(name) || HealdanConstants.ATTR_TYPIST.equals(name))
				fields.add(field(name, definition.getValue(), user.getId(), Source.DEFAULT, null));
			else if (inheritable.contains(name))
				fields.add(inheritedField(name, definition.getValue(), blankToNull(inherited.get(name)), steps));
			else
				fields.add(field(name, definition.getValue(), null, null, null));
		}
		return scoped(fields);
	}

	/**
	 * @param document a document, with its attributes
	 * @return its properties
	 * @throws PersistenceException error at data layer
	 */
	public List<ProfileField> forDocument(Document document) throws PersistenceException {
		Set<String> local = document.getId() != 0L ? localValues.locals(LocalValueDAO.DOCUMENT, document.getId())
				: Set.of();
		Set<String> inheritable = schema.inheritable();
		List<Step> steps = document.getFolder() != null ? walk(document.getFolder().getId()) : List.of();

		List<ProfileField> fields = new ArrayList<>();
		for (Map.Entry<String, Attribute> definition : definitions()) {
			String name = definition.getKey();
			Object value = valueOf(document.getAttribute(name), definition.getValue().getType());
			if (value != null && (local.contains(name) || !inheritable.contains(name)))
			{
				// An override, or a document-only value: both belong to the document. An override takes the place of
				// the nearest folder that sets the property, the one the value would be inherited from without it
				Step overridden = inheritable.contains(name) ? supplier(name, steps) : null;
				fields.add(field(name, definition.getValue(), value, Source.LOCAL, null, overridden));
			}
			else
				fields.add(inheritedField(name, definition.getValue(), value, steps));
		}
		return scoped(ProfileSchema.isEmail(document.getType()) ? fields
				: fields.stream()
						.map(field -> ProfileSchema.isEmailOnly(field.name()) ? field.limitedTo(null, false) : field)
						.toList());
	}

	/**
	 * The values a folder sets for what's filed below it, as the Admin app's
	 * Workspace Editor shows them (Admin app spec section 8.4): each property
	 * that passes down from folders, in the profile's order, client and
	 * matter included (never editable). A value is local when the folder set
	 * it; otherwise it's inherited from the nearest folder above, up to the
	 * workspace's top folder, that set it, or it's the install's default
	 * Class. None is required: a folder needn't set anything.
	 *
	 * @param folder a folder of a workspace, with its attributes
	 * @param topFolderId the workspace's top folder, a matter's own or a
	 *        template's, which ends the walk up
	 * @return its properties
	 * @throws PersistenceException error at data layer
	 */
	public List<ProfileField> forFolder(Folder folder, long topFolderId) throws PersistenceException {
		Set<String> local = localValues.locals(LocalValueDAO.FOLDER, folder.getId());
		Set<String> inheritable = schema.inheritable();
		List<Step> steps = folder.getId() != topFolderId ? walk(folder.getParentId(), topFolderId) : List.of();

		List<ProfileField> fields = new ArrayList<>();
		for (Map.Entry<String, Attribute> definition : definitions()) {
			String name = definition.getKey();
			if (!inheritable.contains(name))
				continue;
			Object value = valueOf(folder.getAttribute(name), definition.getValue().getType());
			ProfileField field = value != null && local.contains(name) && !schema.fixed().contains(name)
					? field(name, definition.getValue(), value, Source.LOCAL, null)
					: inheritedField(name, definition.getValue(), value, steps);
			fields.add(new ProfileField(field.name(), field.label(), field.type(), false, field.editable(),
					field.value(), field.source(), field.inheritedFromId(), field.inheritedFromName(), null, null,
					field.options(), null, false));
		}
		return scoped(fields);
	}

	/**
	 * @param document a document
	 * @return the Class it has while its own is blank or follows its folder:
	 *         the folder's, or else the Default Class
	 * @throws PersistenceException error at data layer
	 */
	public String classWhenBlank(Document document) throws PersistenceException {
		return document.getFolder() != null ? classWhenBlank(document.getFolder().getId()) : scope.classOf(null);
	}

	/**
	 * @param folderId a folder
	 * @return the Class a document in it has while its own is blank or follows
	 *         the folder: the folder's, or else the Default Class
	 * @throws PersistenceException error at data layer
	 */
	public String classWhenBlank(long folderId) throws PersistenceException {
		return scope.classOf((String) inheritance.inheritedFrom(folderId).get(HealdanConstants.ATTR_DOCCLASS));
	}

	/**
	 * Gives each custom property its Classes, and empties those that don't
	 * apply to the Class the fields hold, the object's own or inherited one
	 */
	private List<ProfileField> scoped(List<ProfileField> fields) {
		Map<String, List<String>> limited = scope.all();
		if (limited.isEmpty())
			return fields;
		String docClass = scope.classOf(fields.stream()
				.filter(field -> HealdanConstants.ATTR_DOCCLASS.equals(field.name()))
				.map(field -> (String) field.value()).filter(Objects::nonNull).findFirst().orElse(null));
		return fields.stream().map(field -> {
			List<String> classes = limited.get(field.name());
			return classes == null ? field : field.limitedTo(classes, scope.covers(classes, docClass));
		}).toList();
	}

	/**
	 * @return the profile's attributes that are fields, in position order:
	 *         not sections, not hidden
	 */
	private List<Map.Entry<String, Attribute>> definitions() {
		return schema.template().getTemplateAttributes().entrySet().stream()
				.filter(e -> e.getValue().getType() != Attribute.Type.SECTION && !e.getValue().isHidden())
				.sorted(Comparator.comparingInt((Map.Entry<String, Attribute> e) -> e.getValue().getPosition())
						.thenComparing(Map.Entry::getKey))
				.toList();
	}

	/**
	 * A value that isn't local: client and matter come from the workspace; any
	 * other from the nearest folder that set it; the install's default Class
	 * that nothing set is a default
	 */
	private ProfileField inheritedField(String name, Attribute definition, Object value, List<Step> steps)
			throws PersistenceException {
		if (value == null)
			return field(name, definition, null, null, null);
		if (schema.fixed().contains(name))
			return field(name, definition, value, Source.INHERITED, steps.isEmpty() ? null : steps.getLast());
		for (Step step : steps)
			if (step.locals().contains(name))
				return field(name, definition, value, Source.INHERITED, step);
		if (HealdanConstants.ATTR_DOCCLASS.equals(name) && Objects.equals(value, settings.defaultClass()))
			return field(name, definition, value, Source.DEFAULT, null);
		// Stamped, but no folder above says it set it
		return field(name, definition, value, Source.INHERITED, null);
	}

	/** @return the nearest folder that sets the property, or null when none does */
	private static Step supplier(String name, List<Step> steps) {
		for (Step step : steps)
			if (step.locals().contains(name))
				return step;
		return null;
	}

	private ProfileField field(String name, Attribute definition, Object value, Source source, Step from)
			throws PersistenceException {
		return field(name, definition, value, source, from, null);
	}

	private ProfileField field(String name, Attribute definition, Object value, Source source, Step from,
			Step overridden) throws PersistenceException {
		boolean editable = !schema.fixed().contains(name) && !ProfileSchema.isEmailOnly(name) && !definition.isReadonly();
		return new ProfileField(name, StringUtils.defaultIfBlank(definition.getLabel(), name), definition.getType(),
				definition.isMandatory(), editable, value, source, from != null ? from.id() : null,
				from != null ? from.name() : null, overridden != null ? overridden.id() : null,
				overridden != null ? overridden.name() : null, options(name, definition), null, false);
	}

	private static List<Option> options(String name, Attribute definition) throws PersistenceException {
		if (definition.getEditor() != Attribute.EDITOR_LISTBOX || definition.getSetId() == null)
			return null;
		List<Option> options = new ArrayList<>();
		for (AttributeOption option : AttributeOptionDAO.get().findByAttribute(definition.getSetId(), name))
			options.add(new Option(option.getValue(), StringUtils.defaultIfBlank(option.getLabel(), option.getValue()),
					StringUtils.defaultIfBlank(option.getCategory(), null)));
		return options;
	}

	/**
	 * @return the folders from this one up to its matter's workspace, nearest
	 *         first, with their local attributes; empty outside a matter
	 */
	private List<Step> walk(long folderId) throws PersistenceException {
		FolderPosition position = locator.locate(folderId);
		if (!position.isInsideMatter() || position.workspaceId() == null)
			return List.of();
		return walk(folderId, position.workspaceId());
	}

	/**
	 * @return the folders from this one up to the top folder given, nearest
	 *         first, with their local attributes; up to the root if the top
	 *         isn't above it
	 */
	private List<Step> walk(long folderId, long topFolderId) throws PersistenceException {
		FolderDAO folders = FolderDAO.get();
		List<Folder> chain = new ArrayList<>();
		Folder folder = folders.findById(folderId);
		while (folder != null) {
			chain.add(folder);
			if (folder.getId() == topFolderId || folder.getParentId() == folder.getId())
				break;
			folder = folders.findById(folder.getParentId());
		}

		Map<Long, Set<String>> marks = localValues.locals(LocalValueDAO.FOLDER, chain.stream().map(Folder::getId).toList());
		return chain.stream().map(f -> new Step(f.getId(), f.getName(), marks.getOrDefault(f.getId(), Set.of())))
				.toList();
	}

	/**
	 * @return the attribute's value as the field's type has it; null when it
	 *         is blank or there is no attribute
	 */
	private static Object valueOf(Attribute own, Attribute.Type type) {
		if (own == null)
			return null;
		Object value = switch (type) {
		case Attribute.Type.INTEGER, Attribute.Type.USER, Attribute.Type.FOLDER, Attribute.Type.DOCUMENT ->
			own.getIntValue();
		case Attribute.Type.DOUBLE -> own.getDoubleValue();
		case Attribute.Type.DATE -> own.getDateValue();
		case Attribute.Type.BOOLEAN -> own.getIntValue() == null ? null : own.getIntValue().longValue() == 1L;
		default -> own.getStringValue();
		};
		return blankToNull(value);
	}

	private static Object blankToNull(Object value) {
		return Inheritance.isBlank(value) ? null : value;
	}
}
