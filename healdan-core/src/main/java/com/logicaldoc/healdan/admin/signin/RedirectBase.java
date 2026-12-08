// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.signin;

import java.util.Optional;

import org.apache.commons.lang3.StringUtils;

import com.logicaldoc.healdan.web.PublicAddress;

import jakarta.servlet.http.HttpServletRequest;

/**
 * Where a provider's redirect address starts, as the sign-in pages work it out (ruling R2), for a provider's page and
 * its Check: Healdan's public address, or the address a request came to where the sign-in pages would take it
 * ({@link PublicAddress#of}). With no address Healdan can use, the sign-in pages refuse to start, and the page shows
 * the request's address as the best guess (ruling R5). It's the Classic Interface Sign-In tab's
 * {@code HealdanSettingsServiceImpl.redirectBase()}, so the two can't disagree.
 *
 * @param base what the redirect addresses start with, with no slash at the end
 * @param usable true if it's the address the sign-in pages use; false if Healdan has none it can use, and it's only
 *        the address the request came to
 */
public record RedirectBase(String base, boolean usable) {

	/**
	 * @param request the request being answered
	 * @return where the redirect addresses start, for that request
	 */
	public static RedirectBase of(HttpServletRequest request) {
		Optional<PublicAddress.Address> address = PublicAddress.of(request);
		if (address.isPresent())
			return new RedirectBase(address.get().base(), true);
		return new RedirectBase(StringUtils.removeEnd(PublicAddress.requested(request), "/"), false);
	}
}
