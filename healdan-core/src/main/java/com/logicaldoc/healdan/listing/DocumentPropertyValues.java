// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.listing;

import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Date;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import javax.sql.DataSource;

import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import com.logicaldoc.core.metadata.Attribute;
import com.logicaldoc.healdan.HealdanConstants;
import com.logicaldoc.healdan.listing.DocumentAuthors.Author;
import com.logicaldoc.healdan.profile.ProfileSchema;
import com.logicaldoc.healdan.profile.ProfileView;
import com.logicaldoc.healdan.profile.PropertyScope;
import com.logicaldoc.util.spring.Context;

/**
 * The custom properties' values of documents, read for a whole page at once, as {@link DocumentExtras} reads the
 * built-in ones, so a folder's list shows them without a query per row (the properties-by-Class design, section 5.5).
 * <p>
 * A value whose property doesn't apply to its document's own Class ({@link PropertyScope}) is hidden, and is never
 * among them, nor is one of a property LogicalDOC's editor marked hidden. {@link FolderListing}'s sort by a property
 * orders by the same values.
 */
@Component
public class DocumentPropertyValues {

	/** The most ids one query binds */
	private static final int BATCH = 500;

	private final NamedParameterJdbcTemplate jdbc;

	private final ProfileSchema schema;

	private final PropertyScope scope;

	/** A value as stored, with its document's stored Class */
	private record Stored(long docId, String name, String docClass, Object value) {
	}

	@Autowired
	public DocumentPropertyValues(DataSource dataSource, ProfileSchema schema, PropertyScope scope) {
		this.jdbc = new NamedParameterJdbcTemplate(dataSource);
		this.schema = schema;
		this.scope = scope;
	}

	/**
	 * @return the bean
	 */
	public static DocumentPropertyValues get() {
		return Context.get(DocumentPropertyValues.class);
	}

	/**
	 * @param docIds documents' ids
	 * @return by id, for each document that has any, the values of the custom properties that apply to its own Class,
	 *         by the property's internal name: a String (a List's word too), a Double or a Long, a Boolean, a Date, or
	 *         for a person an {@link Author}. A property with no value, or a blank one, isn't in it.
	 */
	public Map<Long, Map<String, Object>> of(Collection<Long> docIds) {
		if (docIds.isEmpty())
			return Map.of();
		Map<String, Attribute.Type> types = new HashMap<>();
		schema.template().getTemplateAttributes().forEach((name, attribute) -> {
			if (!schema.isBuiltIn(name) && !attribute.isHidden())
				types.put(name, attribute.getType());
		});
		if (types.isEmpty())
			return Map.of();

		List<Stored> found = new ArrayList<>();
		List<Long> ids = new ArrayList<>(docIds);
		for (int from = 0; from < ids.size(); from += BATCH) {
			MapSqlParameterSource params = new MapSqlParameterSource()
					.addValue("ids", ids.subList(from, Math.min(from + BATCH, ids.size())))
					.addValue("names", types.keySet()).addValue("docclass", HealdanConstants.ATTR_DOCCLASS);
			jdbc.query("""
					select x.ld_docid, x.ld_name, c.ld_stringvalue as docclass, x.ld_stringvalue, x.ld_intvalue,
					       x.ld_doublevalue, x.ld_datevalue, u.ld_username, u.ld_firstname, u.ld_name as lastname
					 from ld_document_ext x
					 left join ld_document_ext c on c.ld_docid = x.ld_docid and c.ld_name = :docclass
					 left join ld_user u on u.ld_id = x.ld_intvalue and u.ld_deleted = 0
					 where x.ld_name in (:names) and x.ld_docid in (:ids)""", params, rs -> {
				Object value = value(rs, types.get(rs.getString(2)));
				if (value != null)
					found.add(new Stored(rs.getLong(1), rs.getString(2), rs.getString(3), value));
			});
		}
		return shown(found);
	}

	/** Leaves out what's hidden, with one read of the properties' Classes, and one of the Default Class at most */
	private Map<Long, Map<String, Object>> shown(List<Stored> found) {
		Map<Long, Map<String, Object>> values = new HashMap<>();
		if (found.isEmpty())
			return values;
		Map<String, List<String>> limited = scope.all();
		Map<String, String> classes = new HashMap<>();
		for (Stored stored : found) {
			List<String> applies = limited.get(stored.name());
			// A blank Class costs a read of the Default Class, so each stored word is looked up once
			if (applies == null || scope.covers(applies,
					classes.computeIfAbsent(Objects.toString(stored.docClass(), ""), scope::classOf)))
				values.computeIfAbsent(stored.docId(), id -> new HashMap<>()).put(stored.name(), stored.value());
		}
		return values;
	}

	/**
	 * @param type the type the profile gives the property, as {@link ProfileView} reads it: the row's own can be another,
	 *        as LogicalDOC makes a value it clears a yes or no, and a folder's value passed down later leaves it so
	 * @return the row's value, from the column of the type, or null for none; a section, a folder and a document, which
	 *         no property of Healdan's holds, have none
	 */
	private static Object value(ResultSet rs, Attribute.Type type) throws SQLException {
		return switch (type) {
		case STRING -> StringUtils.defaultIfBlank(rs.getString("ld_stringvalue"), null);
		case INTEGER -> integer(rs);
		case DOUBLE -> {
			double number = rs.getDouble("ld_doublevalue");
			yield rs.wasNull() ? null : (Object) number;
		}
		case DATE -> {
			Timestamp date = rs.getTimestamp("ld_datevalue");
			yield date == null ? null : new Date(date.getTime());
		}
		case BOOLEAN -> {
			Long number = integer(rs);
			yield number == null ? null : (Object) (number == 1);
		}
		case USER -> DocumentAuthors.named(rs.getString("ld_stringvalue"), rs.getString("ld_username"),
				rs.getString("ld_firstname"), rs.getString("lastname"));
		default -> null;
		};
	}

	private static Long integer(ResultSet rs) throws SQLException {
		long number = rs.getLong("ld_intvalue");
		return rs.wasNull() ? null : number;
	}
}
