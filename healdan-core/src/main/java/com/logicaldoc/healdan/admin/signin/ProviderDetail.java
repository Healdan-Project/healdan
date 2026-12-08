// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.signin;

import java.time.Instant;
import java.util.List;

/**
 * A sign-in provider's page (Admin app Stage 2 spec section 7.1). It says whether a client secret is stored, never
 * the secret, which nothing here holds.
 *
 * @param id the provider's id, which is in its redirect address and never changes
 * @param preset its kind, {@code Preset}'s key
 * @param label the words of its button
 * @param enabled whether people can sign in through it
 * @param issuer the provider's issuer address; null until set
 * @param clientId the client id of Healdan's app registration; null until set
 * @param hasSecret whether a client secret is stored and can be opened
 * @param identityClaim the claim that names the person
 * @param usernameClaim the claim that holds the username
 * @param emailClaim the claim that holds the email address
 * @param groupsClaim the claim that holds the person's groups
 * @param linkByEmail whether a first sign-in is matched to an account by email
 * @param groups the group map, by provider group and then Healdan group, the rows of deleted groups included
 * @param linked how many people are linked to it
 * @param checked when an administrator's Check last ran; null if none has
 * @param checkedOk whether that Check found no problem; null if none has run
 * @param redirect the redirect address to register at the provider, as the sign-in pages send it
 * @param redirectGuessed true if Healdan has no public address the sign-in pages can use, so the redirect address is
 *        only a guess, from the address the page was asked for ({@link RedirectBase#usable()} false)
 * @param httpAllowed whether a plain http:// issuer is taken, as
 *        {@link com.logicaldoc.healdan.signin.SignInProviders#httpAllowed()} says (only a test stack's sign-in
 *        overlay sets it), so the page can say before Save that one would be refused
 */
public record ProviderDetail(String id, String preset, String label, boolean enabled, String issuer, String clientId,
		boolean hasSecret, String identityClaim, String usernameClaim, String emailClaim, String groupsClaim,
		boolean linkByEmail, List<MapRow> groups, int linked, Instant checked, Boolean checkedOk, String redirect,
		boolean redirectGuessed, boolean httpAllowed) {

	public ProviderDetail {
		groups = List.copyOf(groups);
	}

	/**
	 * A row of the group map
	 *
	 * @param value a value of the provider's groups claim
	 * @param groupId the Healdan group a person with it joins
	 * @param groupName the group's name, as it was if it was deleted
	 * @param deleted whether the group was deleted, so the row goes at the next save
	 */
	public record MapRow(String value, long groupId, String groupName, boolean deleted) {
	}
}
