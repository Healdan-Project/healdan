// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.signin;

import java.util.List;

import com.logicaldoc.healdan.signin.GroupMapping;

/**
 * A sign-in provider's page as an administrator saves it (Admin app Stage 2 spec section 7.1). The client secret is
 * write-only: it's in no {@link #toString()}, and null or blank keeps the one stored.
 *
 * @param label the words of its button
 * @param enabled whether people can sign in through it
 * @param issuer the provider's issuer address
 * @param clientId the client id of Healdan's app registration
 * @param secret a new client secret; null or blank keeps the one stored
 * @param identityClaim the claim that names the person
 * @param usernameClaim the claim that holds the username
 * @param emailClaim the claim that holds the email address
 * @param groupsClaim the claim that holds the person's groups
 * @param linkByEmail whether a first sign-in is matched to an account by email
 * @param groups the group map; a stored row whose Healdan group was deleted is dropped
 * @param preset the kind, {@code Preset}'s key, which only a save that adds the provider takes: it's what
 *        {@link SignInAdministration#create} filled the page from; null for Other
 */
public record ProviderDraft(String label, boolean enabled, String issuer, String clientId, String secret,
		String identityClaim, String usernameClaim, String emailClaim, String groupsClaim, boolean linkByEmail,
		List<GroupMapping> groups, String preset) {

	@Override
	public String toString() {
		// Never the secret
		return "ProviderDraft[label=%s, enabled=%b, issuer=%s, clientId=%s, secret=%s, identityClaim=%s, "
				+ "usernameClaim=%s, emailClaim=%s, groupsClaim=%s, linkByEmail=%b, groups=%s, preset=%s]"
				.formatted(label, enabled, issuer, clientId, secret == null || secret.isBlank() ? "none" : "given",
						identityClaim, usernameClaim, emailClaim, groupsClaim, linkByEmail, groups, preset);
	}
}
