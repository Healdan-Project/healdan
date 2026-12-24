// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.profile;

import java.util.List;

/**
 * The custom properties a list that mixes Classes offers, for some of them (the property search filters design, section
 * 4), as {@link PropertyScope#offeredFor} finds them, or for any ({@link PropertyScope#allOffered}).
 *
 * @param columns the properties, in the profile's order
 * @param limited true if any property that could be offered is limited to Classes, whichever Classes were asked for, so
 *        that naming one could add to the columns; false when they're offered for any Class
 */
public record OfferedColumns(List<Offered> columns, boolean limited) {

	public OfferedColumns {
		columns = List.copyOf(columns);
	}

	/**
	 * @param column the property
	 * @param classes the Classes it's limited to, in the order stored; null when it applies to every Class
	 */
	public record Offered(PropertyColumn column, List<String> classes) {
	}
}
