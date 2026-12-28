// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.profile;

import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import org.apache.commons.lang3.StringUtils;
import org.springframework.stereotype.Component;

import com.logicaldoc.core.PersistenceException;
import com.logicaldoc.core.metadata.Attribute;
import com.logicaldoc.core.metadata.AttributeOption;
import com.logicaldoc.core.metadata.AttributeOptionDAO;
import com.logicaldoc.core.metadata.Template;
import com.logicaldoc.core.metadata.TemplateDAO;
import com.logicaldoc.healdan.HealdanConstants;
import com.logicaldoc.healdan.setting.HealdanSettings;
import com.logicaldoc.util.spring.Context;

/**
 * What the rules need to know about the Healdan profile template. Nothing is
 * cached, so attributes an admin adds to the template later are seen at once.
 */
@Component
public class ProfileSchema {

	/** Attributes that belong to a document alone and never pass down */
	private static final Set<String> DOCUMENT_ONLY = Set.of(HealdanConstants.ATTR_AUTHOR,
			HealdanConstants.ATTR_TYPIST, HealdanConstants.ATTR_COMMENTS, HealdanConstants.ATTR_LEGACYDOCNUM,
			HealdanConstants.ATTR_EMAILFROM, HealdanConstants.ATTR_EMAILTO, HealdanConstants.ATTR_EMAILCC,
			HealdanConstants.ATTR_EMAILSUBJECT, HealdanConstants.ATTR_EMAILSENT, HealdanConstants.ATTR_EMAILRECEIVED,
			HealdanConstants.ATTR_EMAILMESSAGEID);

	private static final Set<String> FIXED = Set.of(HealdanConstants.ATTR_CLIENT, HealdanConstants.ATTR_MATTER);

	/**
	 * The profile's own attributes, which Healdan's seeds make and its rules read, in the seeds' order: the fixed ones,
	 * the lists and the document-only ones. Any other attribute of the template is one the firm added.
	 */
	// The web apps' read view copies these names (packages/shell/src/details/DocumentProperties.tsx); healdan-web's
	// scripts/built-in-properties.test.mjs fails when the two differ
	private static final List<String> BUILT_IN = List.of(HealdanConstants.ATTR_CLIENT, HealdanConstants.ATTR_MATTER,
			HealdanConstants.ATTR_AUTHOR, HealdanConstants.ATTR_TYPIST, HealdanConstants.ATTR_DOCCLASS,
			HealdanConstants.ATTR_DOCSUBCLASS, HealdanConstants.ATTR_COMMENTS, HealdanConstants.ATTR_LEGACYDOCNUM,
			HealdanConstants.ATTR_EMAILFROM, HealdanConstants.ATTR_EMAILTO, HealdanConstants.ATTR_EMAILCC,
			HealdanConstants.ATTR_EMAILSUBJECT, HealdanConstants.ATTR_EMAILSENT, HealdanConstants.ATTR_EMAILRECEIVED,
			HealdanConstants.ATTR_EMAILMESSAGEID);

	/** Read from an email when it's filed, never typed in, and properties of emails only */
	private static final Set<String> EMAIL_ONLY = Set.of(HealdanConstants.ATTR_EMAILFROM, HealdanConstants.ATTR_EMAILTO,
			HealdanConstants.ATTR_EMAILCC, HealdanConstants.ATTR_EMAILSUBJECT, HealdanConstants.ATTR_EMAILSENT,
			HealdanConstants.ATTR_EMAILRECEIVED, HealdanConstants.ATTR_EMAILMESSAGEID);

	/**
	 * The profile's own attributes a search folder's rule can hold a condition on. The rest are left out: a rule names
	 * its Class and Subclass itself, a search folder is inside one matter of one client, and nobody types a message's ID.
	 */
	private static final Set<String> IN_RULES = Set.of(HealdanConstants.ATTR_AUTHOR, HealdanConstants.ATTR_TYPIST,
			HealdanConstants.ATTR_COMMENTS, HealdanConstants.ATTR_LEGACYDOCNUM, HealdanConstants.ATTR_EMAILFROM,
			HealdanConstants.ATTR_EMAILTO, HealdanConstants.ATTR_EMAILCC, HealdanConstants.ATTR_EMAILSUBJECT,
			HealdanConstants.ATTR_EMAILSENT, HealdanConstants.ATTR_EMAILRECEIVED);

	/** The dates that hold a moment, not a day */
	private static final Set<String> MOMENTS = Set.of(HealdanConstants.ATTR_EMAILSENT,
			HealdanConstants.ATTR_EMAILRECEIVED);

	public static ProfileSchema get() {
		return Context.get(ProfileSchema.class);
	}

	/**
	 * @return the Healdan profile template, with its attributes
	 * @throws IllegalStateException if there is no such template
	 */
	public Template template() {
		Long id = HealdanSettings.get().profileTemplateId();
		try {
			Template template = id != null ? TemplateDAO.get().findById(id, true) : null;
			if (template == null)
				throw new IllegalStateException("The template '%s' doesn't exist".formatted(HealdanConstants.PROFILE_TEMPLATE));
			return template;
		} catch (PersistenceException e) {
			throw new IllegalStateException("Cannot read the template '%s'".formatted(HealdanConstants.PROFILE_TEMPLATE), e);
		}
	}

	/**
	 * @return the attributes that pass down: all but the document-only ones,
	 *         including those added to the template later
	 */
	public Set<String> inheritable() {
		Set<String> names = new HashSet<>(template().getAttributeNames());
		names.removeAll(DOCUMENT_ONLY);
		return names;
	}

	/**
	 * @param setId an attribute set
	 * @return true if the set holds the profile's Class or Subclass list; false
	 *         while there is no profile template
	 */
	public boolean holdsTheLists(long setId) {
		return !listsIn(setId).isEmpty();
	}

	/**
	 * @param setId an attribute set
	 * @return the profile's lists, Class and Subclass, that the template takes
	 *         from the set; none while there is no profile template
	 */
	public Set<String> listsIn(long setId) {
		Template template;
		try {
			template = template();
		} catch (IllegalStateException e) {
			return Set.of();
		}
		Set<String> lists = new HashSet<>();
		for (String name : List.of(HealdanConstants.ATTR_DOCCLASS, HealdanConstants.ATTR_DOCSUBCLASS)) {
			Attribute attribute = template.getAttribute(name);
			if (attribute != null && Long.valueOf(setId).equals(attribute.getSetId()))
				lists.add(name);
		}
		return lists;
	}

	/**
	 * @return the profile's own attributes, in the seeds' order, whether the template has them all or not
	 */
	public List<String> builtIn() {
		return BUILT_IN;
	}

	/**
	 * @param name an attribute's name
	 * @return true if it's one of the profile's own, which only Healdan's seeds make and nothing on Settings &gt;
	 *         Properties changes
	 */
	public boolean isBuiltIn(String name) {
		return name != null && BUILT_IN.contains(name);
	}

	/**
	 * @param name an attribute's name
	 * @return true if it's a property of emails only (the built-in property conditions design, section 4): a value
	 *         another document holds is kept but never shown, and meets no condition
	 */
	public static boolean isEmailOnly(String name) {
		return name != null && EMAIL_ONLY.contains(name);
	}

	/**
	 * @param name an attribute's name
	 * @return true if it's one of the profile's own that a search folder's rule can hold a condition on (the built-in
	 *         property conditions design, section 5)
	 */
	public static boolean isInRules(String name) {
		return name != null && IN_RULES.contains(name);
	}

	/**
	 * @param name a date attribute's name
	 * @return true if it holds a moment, an email's Sent or Received, whose day depends on the time zone; false for a
	 *         date that is a day, kept as its midnight in UTC
	 */
	public static boolean isMoment(String name) {
		return name != null && MOMENTS.contains(name);
	}

	/**
	 * @param fileType a document's file type ({@code ld_type}), in any case; may be null
	 * @return true if a document of it is an email, whatever its name or its Class
	 */
	public static boolean isEmail(String fileType) {
		return fileType != null && HealdanConstants.EMAIL_EXTENSIONS.contains(fileType.toLowerCase(Locale.ROOT));
	}

	/**
	 * @return the attributes that always come from the workspace
	 */
	public Set<String> fixed() {
		return FIXED;
	}

	/**
	 * @return the Class options admins maintain, in their order; empty when
	 *         the Class attribute has none
	 */
	public List<String> classOptions() {
		Attribute attribute = template().getAttribute(HealdanConstants.ATTR_DOCCLASS);
		if (attribute == null || attribute.getSetId() == null)
			return List.of();
		try {
			return AttributeOptionDAO.get().findByAttribute(attribute.getSetId(), HealdanConstants.ATTR_DOCCLASS)
					.stream().map(AttributeOption::getValue).toList();
		} catch (PersistenceException e) {
			throw new IllegalStateException("Cannot read the Class options", e);
		}
	}

	/**
	 * @param subclass a Subclass value
	 * @param docClass a Class value
	 * @return true if the Subclass has an option whose category is that Class
	 */
	public boolean subclassBelongs(String subclass, String docClass) {
		if (StringUtils.isEmpty(subclass) || StringUtils.isEmpty(docClass))
			return false;
		Attribute attribute = template().getAttribute(HealdanConstants.ATTR_DOCSUBCLASS);
		if (attribute == null || attribute.getSetId() == null)
			return false;
		try {
			return AttributeOptionDAO.get()
					.findByAttributeAndCategory(attribute.getSetId(), HealdanConstants.ATTR_DOCSUBCLASS, docClass)
					.stream().map(AttributeOption::getValue).anyMatch(subclass::equals);
		} catch (PersistenceException e) {
			throw new IllegalStateException("Cannot read the Subclass options", e);
		}
	}
}
