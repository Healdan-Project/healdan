// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.about;

/**
 * One row of About's Parts tab: a plugin the server runs, as its {@code plugin.xml} names it.
 *
 * @param id the plugin's id, such as {@code healdan-core}
 * @param version its version, such as {@code 9.3.2}
 */
public record PartRow(String id, String version) {
}
