// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.access;

import java.util.EnumSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.function.LongFunction;

import com.logicaldoc.core.PersistenceException;
import com.logicaldoc.core.security.Permission;
import com.logicaldoc.core.security.user.Group;
import com.logicaldoc.core.security.user.GroupDAO;
import com.logicaldoc.core.security.user.UserDAO;
import com.logicaldoc.healdan.HealdanRuleException;
import com.logicaldoc.healdan.security.AclMath;

/**
 * The rules a change of permissions meets whether it's a folder's or a document's (User app gaps spec, section 9.5,
 * rules 1 and 2): whom the rows name, and the Read Only cap on {@code guest} and read-only people. Each service checks
 * its own rules besides.
 */
final class AccessRules {

	private AccessRules() {
	}

	/**
	 * Rule 1: each row names a group or person that still exists, once. Groups and people are looked up by id with no
	 * tenant, as LogicalDOC runs one tenant here (the route's refusals by name read the caller's).
	 *
	 * @param grants the new rows
	 * @param current what the folder or document grants now, by group
	 * @param personalGroup a person's own group, null if they or it are deleted
	 *        ({@link FolderAccessService#personalGroupId})
	 * @param keepEmpty whether a row that grants nothing stays, for a rule of the caller's to refuse it; otherwise it
	 *        makes no row
	 * @return the groups the grants name, each with its flags
	 * @throws HealdanRuleException {@link FolderAccessService#NO_PERSON} or {@link FolderAccessService#NO_GROUP} for a
	 *         person or group that no longer exists; a deleted group already granted something may stay, so a save
	 *         needn't take away what's there
	 * @throws IllegalArgumentException for a grant that names neither a group nor a person, or both, or a group or
	 *         person an earlier grant named
	 */
	static Map<Long, Set<Permission>> resolve(List<AccessGrant> grants, Map<Long, Set<Permission>> current,
			LongFunction<Long> personalGroup, boolean keepEmpty) throws PersistenceException {
		Map<Long, Set<Permission>> rows = new TreeMap<>();
		Set<Long> named = new TreeSet<>();
		for (AccessGrant grant : grants) {
			if ((grant.groupId() == null) == (grant.userId() == null))
				throw new IllegalArgumentException("A grant names a group or a person, one of the two");
			long group;
			if (grant.userId() != null) {
				Long own = UserDAO.get().findById(grant.userId()) != null ? personalGroup.apply(grant.userId()) : null;
				if (own == null)
					throw new HealdanRuleException(FolderAccessService.NO_PERSON);
				group = own;
			} else {
				group = grant.groupId();
				if (GroupDAO.get().findById(group) == null && !current.containsKey(group))
					throw new HealdanRuleException(FolderAccessService.NO_GROUP);
			}
			if (!named.add(group))
				throw new IllegalArgumentException("Group " + group + " is named twice");
			if (!grant.permissions().isEmpty())
				rows.put(group, EnumSet.copyOf(grant.permissions()));
			else if (keepEmpty)
				rows.put(group, EnumSet.noneOf(Permission.class));
		}
		return rows;
	}

	/**
	 * @param flags what a row is to grant
	 * @param granted what the folder or document grants that group now, null for nothing
	 * @return the flags it doesn't grant now
	 */
	static Set<Permission> added(Set<Permission> flags, Set<Permission> granted) {
		Set<Permission> added = EnumSet.noneOf(Permission.class);
		added.addAll(flags);
		if (granted != null)
			added.removeAll(granted);
		return added;
	}

	/**
	 * Rule 2: {@code guest}, or a read-only person's own group, can't be given anything beyond Read Only's five
	 * permissions
	 *
	 * @param groupId the row's group
	 * @param added what the row is to grant that it doesn't grant now ({@link #added})
	 * @throws HealdanRuleException {@link FolderAccessService#READ_ONLY_CAP}
	 */
	static void checkReadOnlyCap(long groupId, Set<Permission> added) throws PersistenceException {
		if (AccessLevel.READ_ONLY.permissions().containsAll(added))
			return;
		Group group = GroupDAO.get().findById(groupId);
		if (group != null && group.isGuest())
			throw new HealdanRuleException(
					FolderAccessService.READ_ONLY_CAP.formatted(capitalize(AclMath.describe(groupId))));
	}

	/**
	 * @return the text with its first letter a capital, for a group or person named at a sentence's start
	 */
	static String capitalize(String text) {
		return text.isEmpty() ? text : Character.toUpperCase(text.charAt(0)) + text.substring(1);
	}
}
