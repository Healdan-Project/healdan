// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.people;

import com.logicaldoc.healdan.admin.PersonRef;

/**
 * A check-out as Monitoring's Checked Out lists it: the document, as a person's page lists it, and who has it checked
 * out.
 *
 * @param checkout the document and what holds it
 * @param holder who has it checked out
 */
public record CheckoutRow(CheckedOut checkout, PersonRef holder) {
}
