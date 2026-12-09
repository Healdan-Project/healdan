// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.settings;

import java.util.List;

/**
 * Settings &gt; Passwords and Sessions' values (Admin app Stage 2 spec section 7.4), as {@link AccessSettingsService}
 * reads and saves them; each field's name is the one a refusal and the record use. LogicalDOC's keys are the default
 * tenant's in {@code context.properties}, Healdan's are {@code hd_setting} rows.
 *
 * @param minLength a password's minimum length, 8 to 64 ({@code default.password.size})
 * @param upper whether a password must include an upper-case letter ({@code default.password.uppercase} above 0)
 * @param lower whether it must include a lower-case letter ({@code default.password.lowercase} above 0)
 * @param digit whether it must include a digit ({@code default.password.digit} above 0)
 * @param symbol whether it must include a symbol ({@code default.password.special} above 0)
 * @param expireDays after how many days a password expires, 0 never ({@code default.password.ttl})
 * @param refuseUsedBefore whether a password used before is refused ({@code default.password.enforcehistory} above
 *        0)
 * @param offerForgot whether the sign-in page offers Forgot Your Password? ({@code default.gui.lostpassword.show})
 * @param checkAtSignIn read-only: whether a person whose stored password no longer meets the rules must choose a new
 *        one at their next sign-in ({@code default.password.checklogin}); a save never writes it
 * @param idleMinutes after how many idle minutes a browser is signed out, at least 5 ({@code default.session.timeout})
 * @param deviceIdleDays after how many unused days a device's sign-in expires ({@code hd_setting}
 *        {@code api.token.idledays})
 * @param deviceMaxDays how many days a device's sign-in lasts at most, not fewer than {@code deviceIdleDays}
 *        ({@code api.token.maxdays})
 * @param recheckMinutes how often a provider sign-in is checked again, at least 1 ({@code signin.recheck.minutes})
 * @param apiOrigins the other sites allowed to call the API, each {@code https://host[:port]} ({@code api.cors.origins},
 *        joined by {@code ", "})
 */
public record AccessSettings(int minLength, boolean upper, boolean lower, boolean digit, boolean symbol,
		int expireDays, boolean refuseUsedBefore, boolean offerForgot, boolean checkAtSignIn, int idleMinutes,
		int deviceIdleDays, int deviceMaxDays, int recheckMinutes, List<String> apiOrigins) {
}
