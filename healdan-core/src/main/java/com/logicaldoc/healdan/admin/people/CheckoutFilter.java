// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.people;

/**
 * Which check-outs Monitoring's Checked Out keeps; the filters apply together.
 *
 * @param userId only those of this person; null for everyone's
 * @param matterId only the documents in this matter; null for any
 * @param olderThanDays only the check-outs made more than this many days ago, 24 hours each, a check-out whose time
 *        isn't recorded left out; null for any age
 */
public record CheckoutFilter(Long userId, Long matterId, Integer olderThanDays) {
}
