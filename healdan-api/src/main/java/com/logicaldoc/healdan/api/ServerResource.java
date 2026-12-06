// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

import org.springframework.stereotype.Component;

import com.logicaldoc.core.SystemInfo;
import com.logicaldoc.healdan.api.model.ProviderInfo;
import com.logicaldoc.healdan.api.model.ServerInfo;
import com.logicaldoc.healdan.setting.HealdanSettings;
import com.logicaldoc.healdan.signin.PasswordResets;
import com.logicaldoc.healdan.signin.SignInProviders;
import com.logicaldoc.healdan.web.PublicAddress;
import com.logicaldoc.util.plugin.PluginRegistry;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.Context;
import jakarta.ws.rs.core.MediaType;

/**
 * {@code GET /v1/server}: what a client checks first, before it signs in
 * (spec section 6.1), with the ways to sign in: a password, and the sign-in
 * providers that are on, which the sign-in page and the helper show as buttons
 * (M4 spec section 11).
 */
@Component
@Path("/v1/server")
@Produces(MediaType.APPLICATION_JSON)
public class ServerResource {

	/** Signing in with a username and password */
	static final String PASSWORD = "password";

	/** Signing in through a sign-in provider, at {@code /api/signin/<id>} */
	static final String PROVIDER = "provider";

	/**
	 * Whether a plugin was installed that needs a restart; a seam for tests,
	 * as {@code PluginRegistry.setRestartRequired()} can't be undone.
	 */
	static volatile BooleanSupplier restartNeeded = () -> PluginRegistry.getInstance() != null
			&& PluginRegistry.getInstance().isRestartRequired();

	/**
	 * @param request the request, whose address stands in for the public
	 *        address when none is set
	 * @return what this server is
	 */
	@GET
	@Public
	public ServerInfo get(@Context HttpServletRequest request) {
		HealdanSettings settings = HealdanSettings.get();
		Map<String, String> labels = new LinkedHashMap<>();
		labels.put("matter", settings.matterLabel());
		labels.put("matters", settings.matterLabelPlural());

		SignInProviders signIn = SignInProviders.get();
		// Only those people can sign in through: on, and with an issuer, a client id and a secret that opens
		List<ProviderInfo> providers = signIn.enabled().stream().map(p -> new ProviderInfo(p.id(), p.label()))
				.toList();
		List<String> ways = providers.isEmpty() ? List.of(PASSWORD) : List.of(PASSWORD, PROVIDER);
		return new ServerInfo("Healdan", SystemInfo.get().getRelease(), "v1", labels, ways, providers,
				signIn.passwordLabel(), secureAddress(request), PasswordResets.offered(), restartNeeded.getAsBoolean());
	}

	/**
	 * Where Healdan's web pages work, for the apps' page at an address that
	 * isn't secure (issue #345): the public address, or the address this
	 * request was made to, when it starts with {@code https://}.
	 *
	 * @param request the request
	 * @return the address with the install's path and no slash at the end, or
	 *         null when there's none over {@code https://}
	 */
	static String secureAddress(HttpServletRequest request) {
		// PublicAddress takes plain HTTP on this machine, or anywhere under the sign-in overlay: not secure here
		return PublicAddress.of(request).map(PublicAddress.Address::base).filter(a -> a.startsWith("https://"))
				.orElse(null);
	}
}
