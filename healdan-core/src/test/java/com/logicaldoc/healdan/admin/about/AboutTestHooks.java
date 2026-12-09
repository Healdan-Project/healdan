// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.about;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashMap;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Plants environment variables for About to read, beside the process's own, as a test can't change the process's.
 * {@link #reset()} puts the process's back. {@link #rootVersion()} reads the version every part of Healdan's follows.
 */
public final class AboutTestHooks {

	private AboutTestHooks() {
	}

	/**
	 * @param planted variables About reads beside the process's, each replacing one of the same name
	 */
	public static void plantEnvironment(Map<String, String> planted) {
		Map<String, String> variables = new HashMap<>(System.getenv());
		variables.putAll(planted);
		AboutService.get().environment = () -> variables;
	}

	/**
	 * Has reading that provider's client secret fail, as one that can't be opened might, until {@link #reset()}
	 *
	 * @param id the provider's id
	 */
	public static void failSecretOf(String id) {
		AboutService service = AboutService.get();
		java.util.function.Function<String, String> secretOf = service.defaultSecretOf();
		service.secretOf = provider -> {
			if (provider.equals(id))
				throw new IllegalStateException("The test's provider secret can't be read");
			return secretOf.apply(provider);
		};
	}

	public static void reset() {
		AboutService service = AboutService.get();
		service.environment = System::getenv;
		service.secretOf = service.defaultSecretOf();
	}

	/**
	 * @return the root POM's version, which Healdan's modules and their {@code plugin.xml} follow, read from the
	 *         repository, as a module's tests run in its folder
	 * @throws IOException the root POM can't be read
	 */
	public static String rootVersion() throws IOException {
		String pom = Files.readString(Path.of("..", "pom.xml"));
		Matcher matcher = Pattern.compile("<artifactId>logicaldoc</artifactId>\\s*<version>([^<]+)</version>")
				.matcher(pom);
		if (!matcher.find())
			throw new IllegalStateException("No version in the root POM");
		return matcher.group(1);
	}
}
