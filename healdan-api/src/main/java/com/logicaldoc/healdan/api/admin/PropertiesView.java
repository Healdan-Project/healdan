// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api.admin;

import java.util.List;
import java.util.Map;

import com.fasterxml.jackson.databind.JsonNode;
import com.logicaldoc.healdan.admin.properties.BuiltInProperty;
import com.logicaldoc.healdan.admin.properties.ChoiceRow;
import com.logicaldoc.healdan.admin.properties.ClassRow;
import com.logicaldoc.healdan.admin.properties.CustomProperty;
import com.logicaldoc.healdan.admin.properties.NamingRules;
import com.logicaldoc.healdan.admin.properties.SubclassRow;
import com.logicaldoc.healdan.api.ApiViews;
import com.logicaldoc.healdan.api.model.PropertyColumnView;
import com.logicaldoc.healdan.profile.PropertyColumn;

/**
 * The Properties routes' bodies and answers, as {@code openapi-admin.yaml}'s Properties schemas give them. Every change
 * answers the page as it is now ({@link PropertiesPage}). A body's members are each null when they weren't sent.
 */
public final class PropertiesView {

	private PropertiesView() {
	}

	/**
	 * {@code PropertiesPage}: Settings &gt; Properties' four tabs. The lists are a firm's option lists, which people
	 * choose from as they file, so they're short (tens of words, a few hundred at most) and answered whole.
	 *
	 * @param classes the Class list in its order, each with its Subclasses
	 * @param custom the custom properties in their order
	 * @param builtIn the profile's own properties, which can't be changed here
	 */
	public record PropertiesPage(List<ClassView> classes, List<CustomView> custom, List<BuiltInView> builtIn) {
	}

	/**
	 * {@code PropertyClass}: a Class
	 *
	 * @param name the Class, as documents hold it
	 * @param documents how many documents not in the Trash hold it
	 * @param isDefault whether it's the Default Class, which Settings &gt; Firm sets
	 * @param held whether anything holds it, the Trash and search folders' rules included, so Remove isn't offered
	 * @param subclasses its Subclasses, in their order
	 * @param columns the list columns its folders show, in order, or null for none of its own
	 * @param propertyColumns the custom properties that apply to it, which its columns may be too
	 */
	public record ClassView(String name, long documents, boolean isDefault, boolean held,
			List<WordView> subclasses, List<String> columns, List<PropertyColumnView> propertyColumns) {

		static ClassView of(ClassRow row, List<SubclassRow> subclasses, List<String> columns,
				List<PropertyColumn> propertyColumns) {
			return new ClassView(row.name(), row.documents(), row.isDefault(), row.held(),
					subclasses.stream().map(s -> new WordView(s.name(), s.documents(), s.held())).toList(), columns,
					ApiViews.propertyColumns(propertyColumns));
		}
	}

	/**
	 * {@code PropertyWord}: a Subclass
	 *
	 * @param name the word, as documents hold it
	 * @param documents how many documents not in the Trash hold it
	 * @param held whether anything holds it, the Trash included, so it can't be removed
	 */
	public record WordView(String name, long documents, boolean held) {
	}

	/**
	 * {@code PropertyChoice}: a List's choice
	 *
	 * @param name the choice, as documents hold it
	 * @param documents how many documents not in the Trash hold it
	 * @param held whether anything holds it, the Trash included, so it can't be removed
	 * @param hidden how many documents and folders hold it where the property doesn't apply, the Trash included
	 * @param hiddenClearable how many of those Clear Hidden Values would clear now for this choice
	 */
	public record ChoiceView(String name, long documents, boolean held, long hidden, long hiddenClearable) {

		static ChoiceView of(ChoiceRow row) {
			return new ChoiceView(row.name(), row.documents(), row.held(), row.hidden(), row.hiddenClearable());
		}
	}

	/**
	 * {@code CustomProperty}: a property the firm added
	 *
	 * @param name its internal name, which never changes, and which the routes name it by
	 * @param label the name people see
	 * @param kind what it holds, which never changes
	 * @param documents how many documents not in the Trash hold a value of it
	 * @param held whether anything holds a value of it, the Trash included, so Remove isn't offered
	 * @param choices a List's choices in their order; empty for another kind
	 * @param classes the Classes it applies to, empty for No Class; null, which is answered, for every Class
	 * @param heldByClass each Class and how many documents and folders of it hold a value, the Trash included
	 * @param hiddenClearable how many values Clear Hidden Values would clear now
	 */
	public record CustomView(String name, String label, String kind, long documents, boolean held,
			List<ChoiceView> choices, List<String> classes, Map<String, Long> heldByClass, long hiddenClearable) {

		static CustomView of(CustomProperty property, List<ChoiceRow> choices) {
			return new CustomView(property.name(), property.label(), property.kind().name(),
					property.documentsWithValue(), property.held(), choices.stream().map(ChoiceView::of).toList(),
					property.classes(), property.heldByClass(), property.hiddenClearable());
		}
	}

	/**
	 * {@code NamedSearchFolder}: a search folder an {@code in-use} refusal names, whose rule names what would go
	 *
	 * @param id the search folder
	 * @param name its name
	 * @param in the name of the matter's own folder, or of the template, it's in; null when a folder between them is gone
	 * @param trash whether it's in the Trash, or among removed items
	 */
	public record NamedSearchFolder(long id, String name, String in, boolean trash) {

		static NamedSearchFolder of(NamingRules.Named folder) {
			return new NamedSearchFolder(folder.id(), folder.name(), folder.in(), folder.inTrash());
		}
	}

	/**
	 * {@code BuiltInProperty}: one of the profile's own properties
	 *
	 * @param name its internal name
	 * @param label the name people see
	 * @param source where its value comes from: {@code matter}, {@code class}, {@code subclass}, {@code filer},
	 *        {@code typed}, {@code legacy} or {@code email}
	 * @param emailsOnly whether only emails have it
	 */
	public record BuiltInView(String name, String label, String source, boolean emailsOnly) {

		static BuiltInView of(BuiltInProperty property) {
			String key = property.source();
			return new BuiltInView(property.name(), property.label(),
					key == null ? null : key.substring(key.lastIndexOf('.') + 1), property.emailsOnly());
		}
	}

	/**
	 * {@code PropertyName}: a Class's or a Subclass's name, new or renamed
	 */
	public record NameBody(String name) {
	}

	/**
	 * {@code PropertyColumns}: a Class's list columns, in order
	 */
	public record ColumnsBody(List<String> columns) {
	}

	/**
	 * {@code PropertyOrder}: a list's words, or custom properties' internal names, in a new order
	 */
	public record OrderBody(List<String> names) {
	}

	/**
	 * {@code NewCustomProperty}: Add Property
	 *
	 * @param label the name people see
	 * @param kind {@code TEXT}, {@code NUMBER}, {@code DATE}, {@code YES_NO}, {@code LIST} or {@code PERSON}
	 * @param choices a List's choices, in their order
	 * @param classes the Classes it applies to; null or left out for every Class
	 */
	public record NewPropertyBody(String label, String kind, List<String> choices, List<String> classes) {
	}

	/**
	 * {@code CustomPropertyChange}: a custom property's Edit
	 *
	 * @param label the name people see
	 * @param choices a List's choices as the edit leaves them, in their order; null to leave them as they are
	 * @param classes the Classes it applies to, as sent, as a tree tells the two apart: null when left out, which
	 *        leaves them as they are, and a JSON null for every Class
	 */
	public record PropertyChangeBody(String label, List<ChoiceChange> choices, JsonNode classes) {
	}

	/**
	 * {@code ChoiceChange}: one choice of a List as an edit leaves it
	 *
	 * @param from the choice as it is now; null for a new one
	 * @param to its name after the edit
	 */
	public record ChoiceChange(String from, String to) {
	}
}
