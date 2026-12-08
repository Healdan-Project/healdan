// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.signin;

import java.time.Instant;

/**
 * A sign-in provider as the Sign-In list shows it (Admin app Stage 2 spec section 7.1), in the order of the buttons on
 * the sign-in page.
 *
 * @param id the provider's id, which is in its redirect address and never changes
 * @param preset its kind, {@code Preset}'s key: {@code entra}, {@code authentik} or {@code other}
 * @param label the words of its button
 * @param enabled whether people can sign in through it
 * @param hasSecret whether a client secret is stored and can be opened; never the secret
 * @param linked how many people are linked to it
 * @param checked when an administrator's Check last ran; null if none has
 * @param checkedOk whether that Check found no problem; null if none has run
 */
public record ProviderRow(String id, String preset, String label, boolean enabled, boolean hasSecret, int linked,
		Instant checked, Boolean checkedOk) {
}
