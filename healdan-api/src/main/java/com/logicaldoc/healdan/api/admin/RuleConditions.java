// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api.admin;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;

import org.apache.commons.lang3.StringUtils;

import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.databind.JsonNode;
import com.logicaldoc.core.PersistenceException;
import com.logicaldoc.core.metadata.Attribute;
import com.logicaldoc.core.metadata.Template;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.core.security.user.UserDAO;
import com.logicaldoc.healdan.admin.FieldRefusal;
import com.logicaldoc.healdan.admin.PersonNames;
import com.logicaldoc.healdan.api.ApiProblem;
import com.logicaldoc.healdan.api.PropertyValues;
import com.logicaldoc.healdan.api.RangeEnds;
import com.logicaldoc.healdan.api.model.AuthorRef;
import com.logicaldoc.healdan.api.model.FieldError;
import com.logicaldoc.healdan.profile.ProfileSchema;
import com.logicaldoc.healdan.profile.PropertyKind;
import com.logicaldoc.healdan.profile.PropertyScope;
import com.logicaldoc.healdan.searchfolder.RuleCondition;
import com.logicaldoc.healdan.searchfolder.SearchFolderService;

/**
 * The conditions of a search folder's rule on properties, built-in ones too, between JSON and {@code healdan-core} (the search
 * folder property rules design, section 8). A request's members are checked here for their form alone; whether the
 * rule's Class and Kind offer the property, and the property takes the values, is {@code SearchFolderService}'s to say.
 */
final class RuleConditions {

	private RuleConditions() {
	}

	/**
	 * A condition as a body sends it, {@code openapi-admin.yaml}'s {@code SearchFolderConditionChange}, each member null
	 * when it's left out. One null in the body is as one left out.
	 */
	record ConditionBody(JsonNode property, JsonNode values, JsonNode none, JsonNode text, JsonNode min, JsonNode max,
			JsonNode from, JsonNode to) {
	}

	/**
	 * {@code openapi-admin.yaml}'s {@code SearchFolderCondition}: a condition, with what draws it. What it doesn't hold
	 * is left out.
	 *
	 * @param property the property's column id, {@code p.} and its internal name
	 * @param label the name people see
	 * @param type the type of its values, as a property column's
	 * @param list whether it's a List, whose {@code type} is a Text's
	 * @param values the values chosen, any of which meets it; null for none
	 * @param none true if a document with no value meets it; null if not
	 * @param text the text a value contains, or null
	 * @param min the least number, written plainly, or null
	 * @param max the greatest number, or null
	 * @param from the first day, such as {@code 2026-03-01}, or null
	 * @param to the last day, or null
	 * @param people for a Person, the people {@code values} names, in its order, one since removed by the username; null
	 *        for any other kind, and for no values
	 */
	@JsonInclude(JsonInclude.Include.NON_NULL)
	record Condition(String property, String label, String type, boolean list, List<String> values, Boolean none,
			String text, String min, String max, String from, String to, List<AuthorRef> people) {
	}

	/**
	 * @param conditions a body's conditions; null for none
	 * @throws ApiProblem {@code 400 bad-request} for a member of the wrong type
	 */
	static void checkTypes(List<ConditionBody> conditions) {
		if (conditions == null)
			return;
		for (ConditionBody condition : conditions) {
			if (condition == null)
				throw ApiProblem.badRequest("Give each condition as a JSON object.");
			WorkspaceRequests.text(condition.property(), "Give a condition's property as text, its column id.");
			if (WorkspaceRequests.present(condition.values())) {
				String detail = "Give a condition's values as a list of text.";
				if (!condition.values().isArray())
					throw ApiProblem.badRequest(detail);
				for (JsonNode value : condition.values())
					if (!value.isTextual())
						throw ApiProblem.badRequest(detail);
			}
			if (WorkspaceRequests.present(condition.none()) && !condition.none().isBoolean())
				throw ApiProblem.badRequest("Give a condition's none as true or false.");
			WorkspaceRequests.text(condition.text(), "Give a condition's text as text.");
			WorkspaceRequests.text(condition.min(), "Give a condition's min as text, such as \"1250.5\".");
			WorkspaceRequests.text(condition.max(), "Give a condition's max as text, such as \"1250.5\".");
			WorkspaceRequests.text(condition.from(), "Give a condition's from as text, such as \"2026-03-01\".");
			WorkspaceRequests.text(condition.to(), "Give a condition's to as text, such as \"2026-03-01\".");
		}
	}

	/**
	 * @param conditions conditions whose types {@link #checkTypes} has checked; null for none
	 * @param errors where to add each {@code property} that isn't a column id, number that isn't one and day that isn't
	 *        one, as {@code rule.conditions[i].<field>}
	 * @return the conditions; of no use when an error was added
	 */
	static List<RuleCondition> read(List<ConditionBody> conditions, List<FieldError> errors) {
		List<RuleCondition> read = new ArrayList<>();
		if (conditions == null)
			return read;
		for (int i = 0; i < conditions.size(); i++) {
			ConditionBody body = conditions.get(i);
			String field = "rule.conditions[%d].".formatted(i);
			String id = text(body.property());
			if (id == null)
				errors.add(new FieldError(field + "property", FieldRefusal.REQUIRED,
						"Say which property the condition is on."));
			else if (!PropertyScope.isColumnId(id))
				errors.add(new FieldError(field + "property", FieldRefusal.INVALID,
						"Name the property by its column id, such as p.invoiceno."));
			Set<String> values = new LinkedHashSet<>();
			if (WorkspaceRequests.present(body.values()))
				body.values().forEach(value -> values.add(value.textValue()));
			String number = "A number is a plain decimal of at most %d characters, such as 1250.5."
					.formatted(RangeEnds.MAX_NUMBER);
			String day = "A day is a date of the years 0001 to 9999, such as 2026-03-01.";
			BigDecimal min = end(body.min(), RangeEnds::number, field + "min", number, errors);
			BigDecimal max = end(body.max(), RangeEnds::number, field + "max", number, errors);
			read.add(new RuleCondition(id == null ? "" : StringUtils.removeStart(id, PropertyScope.COLUMN_PREFIX), values,
					body.none() != null && body.none().booleanValue(), text(body.text()), min, max,
					end(body.from(), RangeEnds::day, field + "from", day, errors),
					end(body.to(), RangeEnds::day, field + "to", day, errors)));
		}
		return read;
	}

	/** @return one end of a range; null for none, or with an error added when it isn't one */
	private static <T> T end(JsonNode node, Function<String, T> reader, String field, String detail,
			List<FieldError> errors) {
		String text = text(node);
		if (text == null)
			return null;
		T end = reader.apply(StringUtils.strip(text));
		if (end == null)
			errors.add(new FieldError(field, FieldRefusal.INVALID, detail));
		return end;
	}

	private static String text(JsonNode node) {
		return node == null ? null : node.textValue();
	}

	/**
	 * @param conditions a rule's conditions
	 * @return them as an answer gives them, by the properties as they are now
	 */
	static List<Condition> views(List<RuleCondition> conditions) throws PersistenceException {
		if (conditions.isEmpty())
			return List.of();
		Template template = ProfileSchema.get().template();
		Set<String> usernames = new HashSet<>();
		for (RuleCondition condition : conditions)
			if (isPerson(template.getAttribute(condition.property())))
				usernames.addAll(condition.values());
		Map<String, String> names = names(usernames);
		return conditions.stream().map(condition -> view(condition, template.getAttribute(condition.property()), names))
				.toList();
	}

	/**
	 * @param property the property; null for one that's gone, which Settings &gt; Properties refuses to remove while a
	 *        rule names it: it's then shown as a Text by its internal name, so that the rule can still be read and mended
	 */
	private static Condition view(RuleCondition condition, Attribute property, Map<String, String> names) {
		List<String> values = condition.values().isEmpty() ? null : List.copyOf(condition.values());
		return new Condition(PropertyScope.COLUMN_PREFIX + condition.property(),
				property == null ? condition.property()
						: StringUtils.defaultIfBlank(property.getLabel(), condition.property()),
				PropertyValues.typeName(property == null ? Attribute.Type.STRING : property.getType()),
				property != null && PropertyKind.of(property) == PropertyKind.LIST, values,
				condition.none() ? Boolean.TRUE : null, condition.text(), plain(condition.min()), plain(condition.max()),
				condition.from() == null ? null : condition.from().toString(),
				condition.to() == null ? null : condition.to().toString(),
				values == null || !isPerson(property) ? null
						: values.stream().map(username -> new AuthorRef(username, names.getOrDefault(username, username)))
								.toList());
	}

	private static boolean isPerson(Attribute property) {
		return property != null && property.getType() == Attribute.Type.USER;
	}

	/** @return the number written plainly, without the zero before its point where that would make it too long to send */
	private static String plain(BigDecimal number) {
		if (number == null)
			return null;
		String plain = number.toPlainString();
		return plain.length() <= RangeEnds.MAX_NUMBER ? plain : SearchFolderService.shortest(number);
	}

	/** @return the name of each of the people who hasn't been removed, by username */
	private static Map<String, String> names(Set<String> usernames) throws PersistenceException {
		Map<String, String> names = new HashMap<>();
		if (!usernames.isEmpty())
			for (User user : UserDAO.get().findByWhere("_entity.username in (:names)", Map.of("names", usernames), null,
					null))
				names.put(user.getUsername(), PersonNames.of(user));
		return names;
	}
}
