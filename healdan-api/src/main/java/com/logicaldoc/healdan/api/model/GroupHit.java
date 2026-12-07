// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api.model;

/**
 * A group {@code GET /v1/groups} found (User app gaps spec, section 9.4).
 *
 * @param id the group's id
 * @param name its name
 */
public record GroupHit(long id, String name) {
}
