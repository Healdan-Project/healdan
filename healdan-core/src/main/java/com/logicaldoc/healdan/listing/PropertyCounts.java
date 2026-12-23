// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.listing;

import java.util.HashMap;
import java.util.Map;

/**
 * How many documents each option of a custom property's filter would leave (the property filters design, section 5.4),
 * counted over the documents the person can read.
 *
 * @param options each value's count, in no order: a List's word, a Person's username, or {@link PropertyFilter#YES}
 *        and {@link PropertyFilter#NO}; a value with no documents isn't there
 * @param none how many documents have no value, or one hidden from them
 * @param users for each of a Person's usernames, the user its documents name by id, while that user exists, as
 *        {@link Facets#authorUsers}; empty for the other kinds
 */
public record PropertyCounts(Map<String, Long> options, long none, Map<String, Long> users) {

	public PropertyCounts {
		options = Map.copyOf(options);
		users = Map.copyOf(users);
	}

	/**
	 * @param other the same property's counts over other documents
	 * @return the counts over both; of a username's two users, the later one, as one count of them all takes it
	 */
	PropertyCounts plus(PropertyCounts other) {
		Map<String, Long> bothOptions = new HashMap<>(options);
		other.options.forEach((option, count) -> bothOptions.merge(option, count, Long::sum));
		Map<String, Long> bothUsers = new HashMap<>(users);
		other.users.forEach((username, user) -> bothUsers.merge(username, user, Math::max));
		return new PropertyCounts(bothOptions, none + other.none, bothUsers);
	}
}
