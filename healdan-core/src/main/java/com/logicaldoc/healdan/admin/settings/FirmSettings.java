// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.settings;

/**
 * Settings &gt; Firm's values (Admin app Stage 2 spec section 7.3), as {@link FirmSettingsService} reads and saves
 * them; each field's name is the one a refusal and the record use.
 *
 * @param matterLabel what one matter is called ({@code hd_setting} {@code matter.label}), up to 50 characters
 * @param matterLabelPlural what several are called ({@code matter.label.plural})
 * @param numbering {@code PER_CLIENT} or {@code SYSTEM_WIDE} ({@code matter.numbering}, through
 *        {@code MatterNumbering})
 * @param defaultClass one of the Class options ({@code class.default})
 * @param nextDocumentNumber the number the next document gets ({@code hd_counter}'s {@code docnumber}); read only,
 *        as a save leaves it alone: Raise... changes it
 * @param recentDays how many days the Recent lists look back, 1 to 3,650 ({@code recentmatters.days})
 */
public record FirmSettings(String matterLabel, String matterLabelPlural, String numbering, String defaultClass,
		long nextDocumentNumber, int recentDays) {
}
