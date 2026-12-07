// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import javax.sql.DataSource;

import org.springframework.jdbc.core.JdbcTemplate;

import com.logicaldoc.core.PersistenceException;
import com.logicaldoc.core.document.DocumentDAO;
import com.logicaldoc.core.security.Permission;
import com.logicaldoc.core.security.user.Group;
import com.logicaldoc.healdan.HealdanRuleException;
import com.logicaldoc.healdan.admin.GroupNames;
import com.logicaldoc.healdan.admin.PersonNames;
import com.logicaldoc.healdan.admin.access.AccessGrant;
import com.logicaldoc.healdan.admin.access.AccessLevel;
import com.logicaldoc.healdan.admin.access.AccessRow;
import com.logicaldoc.healdan.admin.access.FolderAccessService;
import com.logicaldoc.healdan.api.model.AccessChange.Grant;
import com.logicaldoc.healdan.api.model.FieldError;
import com.logicaldoc.util.spring.Context;

/**
 * What the User app's access routes share (User app gaps spec, section 9.4): a row comes as a group or a person at a
 * named level, or {@code custom}, which keeps the row's permissions as they are, and goes to the services as exact
 * flags. The checks run in the routes' order: the body ({@code 400}), then, once the item is found and the caller
 * holds Security on it, the fields ({@code 422}), then a group deleted or a person disabled since the caller read the
 * list, refused by name ({@code 409 refused}), before the services' own rules.
 */
final class AccessRequests {

	/** The levels a row may be set to */
	static final List<String> LEVELS = List.of("read-only", "read-write", "full-access", "custom");

	/** A row given a level for a person whose account is disabled since the list was read */
	static final String DISABLED = "%s's account is disabled: they can't be given more access.";

	/** A row for a group deleted since the list was read */
	static final String GROUP_GONE = "Group %s no longer exists.";

	/** A row for a person deleted since the list was read */
	static final String PERSON_GONE = "%s no longer exists.";

	/** A person the refusal can't name, in the services' words ({@code FolderAccessService.NO_PERSON}) */
	static final String NO_PERSON = "That person no longer exists.";

	/** The most rows a change may send, as the contract says */
	static final int MAX_ROWS = 200;

	private AccessRequests() {
	}

	/**
	 * @param rows the rows sent, null for none
	 * @throws ApiProblem {@code 400 bad-request} for a row that isn't an object, or a level that isn't one of the
	 *         contract's
	 */
	static void checkBody(List<Grant> rows) {
		if (rows == null)
			return;
		for (Grant row : rows) {
			if (row == null)
				throw ApiProblem.badRequest("Send each row as a JSON object.");
			if (row.level() != null && !LEVELS.contains(row.level()))
				throw ApiProblem.badRequest("Give each row's level as the contract names it, such as read-only.");
		}
	}

	/**
	 * @param list the body's member, {@code rows} or {@code exceptions}, which names the fields
	 * @param rows the rows sent
	 * @param current what the item grants now, as the services read it
	 * @return what's wrong with the rows, in order: more than {@link #MAX_ROWS}, alone; else a row naming neither a
	 *         group nor a person, or both, or one an earlier row named, a person and their own group being the same
	 *         ({@link AccessRowChecks}, the Admin app's check); a row's level missing, or {@code custom} for a row the
	 *         item hasn't
	 */
	static List<FieldError> fields(String list, List<Grant> rows, List<AccessRow> current) {
		List<FieldError> fields = new ArrayList<>();
		if (rows.size() > MAX_ROWS) {
			fields.add(new FieldError(list, "invalid", "Give at most %d rows.".formatted(MAX_ROWS)));
			return fields;
		}
		AccessRowChecks.Rows named = AccessRowChecks.rows();
		for (int i = 0; i < rows.size(); i++) {
			Grant row = rows.get(i);
			String field = "%s[%d]".formatted(list, i);
			FieldError who = named.check(field, row.groupId(), row.userId());
			if (who != null)
				fields.add(who);
			if (row.level() == null)
				fields.add(new FieldError(field + ".level", "required", "Give it a level."));
			else if ("custom".equals(row.level()) && stored(row, current) == null)
				fields.add(new FieldError(field + ".level", "invalid",
						"Custom keeps a row as it is: give a new row Read Only, Read/Write or Full Access."));
		}
		return fields;
	}

	/**
	 * @param rows the rows sent, each checked by {@link #fields}
	 * @param current what the item grants now
	 * @param document true for a document's row, which holds a document's permissions
	 *        ({@link AccessLevel#documentPermissions()})
	 * @return the rows as exact flags: a named level its permissions, {@code custom} the stored row's
	 */
	static List<AccessGrant> grants(List<Grant> rows, List<AccessRow> current, boolean document) {
		List<AccessGrant> grants = new ArrayList<>();
		for (Grant row : rows) {
			Set<Permission> flags;
			if ("custom".equals(row.level())) {
				flags = stored(row, current).permissions();
			} else {
				AccessLevel level = AccessLevel.valueOf(row.level().toUpperCase(Locale.ROOT).replace('-', '_'));
				flags = document ? level.documentPermissions() : level.permissions();
			}
			grants.add(new AccessGrant(row.groupId(), row.userId(), flags));
		}
		return grants;
	}

	/**
	 * Refuses by name a row for a group or a person that went since the caller read the list, which the services
	 * refuse without one, and a row that gives a person whose account is disabled anything they haven't now, which
	 * the services don't refuse (User app gaps plan, Review Focus 4). A deleted group the item already grants
	 * something may stay, as the services let it, and so may a disabled person's row kept as it is, or lowered. On a
	 * folder a disabled person's row is judged against their row there; on a document against what they can do with it
	 * now, their exceptions or, with none, the folder's list, as LogicalDOC decides, so an exception that narrows them
	 * below what the folder gives may be added. The owner's row on a matter's own folder, which keeps Full Access
	 * whoever owns it (P2-R20), always passes.
	 *
	 * A group or person of another tenant is read as none, so it's refused as an unknown id is.
	 *
	 * @param grants the rows, as {@link #grants} made them
	 * @param current what the item grants now
	 * @param tenantId the caller's tenant
	 * @param documentId the document whose exceptions the rows are; null for a folder's rows
	 * @param ownersFolder whether the rows are a matter's own folder's
	 * @throws HealdanRuleException with the words that name them
	 * @throws PersistenceException error at data layer
	 */
	static void refuseGone(List<AccessGrant> grants, List<AccessRow> current, long tenantId, Long documentId,
			boolean ownersFolder) throws PersistenceException {
		JdbcTemplate jdbc = new JdbcTemplate(Context.get(DataSource.class));
		for (AccessGrant grant : grants) {
			Long userId = grant.userId();
			Long groupId = grant.groupId();
			if (groupId != null) {
				List<Map<String, Object>> found = jdbc.queryForList(
						"select ld_name, ld_type, ld_deleted from ld_group where ld_id = ? and ld_tenantid = ?", groupId,
						tenantId);
				if (found.isEmpty())
					continue;
				String name = undeleted((String) found.get(0).get("ld_name"), groupId);
				int type = ((Number) found.get(0).get("ld_type")).intValue();
				boolean deleted = ((Number) found.get(0).get("ld_deleted")).intValue() != 0;
				if (type == Group.Type.USER.ordinal()) {
					userId = GroupNames.personOf(name, type);
					if (userId == null)
						continue;
				} else {
					if (deleted && row(groupId, current) == null)
						throw new HealdanRuleException(GROUP_GONE.formatted(name));
					continue;
				}
				if (deleted && row(groupId, current) == null)
					refusePerson(jdbc, userId, tenantId, PERSON_GONE);
			}
			List<Map<String, Object>> people = jdbc.queryForList(
					"select ld_deleted, ld_enabled from ld_user where ld_id = ? and ld_tenantid = ?", userId, tenantId);
			if (people.isEmpty())
				continue;
			Map<String, Object> person = people.get(0);
			if (((Number) person.get("ld_deleted")).intValue() != 0) {
				if (grant.userId() != null)
					refusePerson(jdbc, userId, tenantId, PERSON_GONE);
				continue;
			}
			if (((Number) person.get("ld_enabled")).intValue() == 0) {
				Long own = groupId != null ? groupId : FolderAccessService.get().personalGroupId(userId);
				AccessRow now = own != null ? row(own, current) : null;
				if (ownersFolder && now != null && now.owner())
					continue;
				Set<Permission> has = documentId != null
						? DocumentDAO.get().getAllowedPermissions(documentId, userId)
						: now != null ? now.permissions() : Set.of();
				if (!has.containsAll(grant.permissions()))
					refusePerson(jdbc, userId, tenantId, DISABLED);
			}
		}
	}

	/**
	 * @throws HealdanRuleException the words, with the person's name; {@link #NO_PERSON} if their row is gone
	 */
	private static void refusePerson(JdbcTemplate jdbc, long userId, long tenantId, String words)
			throws HealdanRuleException {
		List<Map<String, Object>> found = jdbc.queryForList(
				"select ld_firstname, ld_name, ld_username from ld_user where ld_id = ? and ld_tenantid = ?", userId,
				tenantId);
		if (found.isEmpty())
			throw new HealdanRuleException(NO_PERSON);
		Map<String, Object> person = found.get(0);
		String username = undeleted((String) person.get("ld_username"), userId);
		throw new HealdanRuleException(
				words.formatted(PersonNames.of((String) person.get("ld_firstname"), (String) person.get("ld_name"),
						username)));
	}

	/**
	 * @return the name as it was before LogicalDOC's delete added {@code .<id>} to it
	 */
	private static String undeleted(String name, long id) {
		String suffix = "." + id;
		return name != null && name.endsWith(suffix) ? name.substring(0, name.length() - suffix.length()) : name;
	}

	/**
	 * @return the item's row the grant names: its group's, or its person's own group's; null for none
	 */
	static AccessRow stored(Grant row, List<AccessRow> current) {
		for (AccessRow stored : current)
			if ((row.groupId() != null && row.groupId() == stored.groupId())
					|| (row.userId() != null && row.userId().equals(stored.userId())))
				return stored;
		return null;
	}

	private static AccessRow row(long groupId, List<AccessRow> current) {
		for (AccessRow stored : current)
			if (stored.groupId() == groupId)
				return stored;
		return null;
	}
}
