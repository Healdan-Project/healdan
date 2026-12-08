// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.settings;

/**
 * What became of Settings &gt; Email's Send Test Email ({@link EmailSettingsService#test}).
 *
 * @param to the address it was sent to: the administrator's own
 * @param sent true if the mail server took the email
 * @param answer when it didn't, what the mail server or the sending answered, as text with no secret in it; null when
 *        it was sent
 */
public record TestEmailResult(String to, boolean sent, String answer) {
}
