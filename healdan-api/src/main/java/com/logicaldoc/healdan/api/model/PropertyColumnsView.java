// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api.model;

import java.util.List;

/**
 * The custom properties a search offers for some Classes (the property search filters design, section 5.1)
 *
 * @param columns the properties, in the profile's order
 * @param limited whether any property that could be offered is limited to Classes, whichever were asked for, so that
 *        ticking one could add to the columns
 */
public record PropertyColumnsView(List<PropertyColumnView> columns, boolean limited) {
}
