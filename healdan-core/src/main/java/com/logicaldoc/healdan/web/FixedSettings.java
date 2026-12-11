// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.web;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.TreeSet;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.logicaldoc.core.PersistenceException;
import com.logicaldoc.core.security.Tenant;
import com.logicaldoc.core.security.TenantDAO;
import com.logicaldoc.healdan.HealdanStartupException;
import com.logicaldoc.util.config.ContextProperties;
import com.logicaldoc.util.spring.Context;

/**
 * LogicalDOC's settings Healdan fixes at every start, whatever {@code context.properties} holds (Admin app Stage 2
 * spec section 9.3): anonymous sign-in off, geolocation off, every event recorded, and WebDAV, CMIS and the web
 * services off. {@code HealdanStartup.prepare()} applies them at a real start, before the workers and before any
 * request. The image's default {@code context.properties} has the three services on, so the first start after a fresh install
 * changes those.
 * <p>
 * A key set otherwise, or missing, is set and the file written once, through CE's {@link ContextProperties}, the bean
 * every reader shares, so the file stays ISO-8859-1 with CE's own escapes. One info line names what changed; a start
 * with nothing to change writes and logs nothing. Another tenant's {@code <tenant>.anonymous.enabled} goes off too: CE's
 * anonymous sign-in takes a tenant from the link. So does the bare {@code anonymous.enabled}, which CE reads for a
 * tenant with no key of its own. The database's tenants' keys and the bare one are looked for in
 * {@code context-override.properties} too, which {@code stringPropertyNames()} doesn't read. A key {@code context-override.properties} sets otherwise,
 * which CE reads over this file, can't be changed here: it's a warning, naming the key and that file.
 * <p>
 * The services' own switches don't decide whether they answer: {@link GoneServicesFilter} answers them {@code 404}
 * whatever these hold. Turning them off keeps the Classic Interface's settings, and CE's code that reads them, telling
 * the truth.
 */
public final class FixedSettings {

	/** Each key, whole, and the value it always holds */
	static final Map<String, String> VALUES;

	static {
		Map<String, String> values = new LinkedHashMap<>();
		values.put(Tenant.DEFAULT_NAME + ".anonymous.enabled", "false");
		values.put("security.geolocation.enabled", "false");
		values.put(Tenant.DEFAULT_NAME + ".history.events", "all");
		values.put("webservice.enabled", "false");
		values.put("webdav.enabled", "false");
		values.put("cmis.enabled", "false");
		VALUES = Collections.unmodifiableMap(values);
	}

	/** The end of any tenant's anonymous sign-in switch */
	private static final String ANONYMOUS_ENABLED = ".anonymous.enabled";

	/** The switch CE reads for a tenant that has none of its own ({@code getTenantProperty}'s fallback) */
	private static final String BARE_ANONYMOUS_ENABLED = "anonymous.enabled";

	private static final Logger log = LoggerFactory.getLogger(FixedSettings.class);

	private FixedSettings() {
	}

	/**
	 * Fixes the settings in the shared {@code context.properties}
	 *
	 * @return the keys it changed, in {@link #VALUES}' order, then any other tenant's anonymous sign-in; empty when
	 *         all held their values
	 *
	 * @throws HealdanStartupException if the file can't be written
	 */
	public static List<String> apply() {
		return apply(Context.get().getConfig());
	}

	/**
	 * @param config the settings to fix, written to their file when any changes
	 *
	 * @return the keys it changed
	 *
	 * @throws HealdanStartupException if the file can't be written, or the tenants can't be read
	 */
	static List<String> apply(ContextProperties config) {
		synchronized (config) {
			Map<String, String> wanted = new LinkedHashMap<>(VALUES);
			TreeSet<String> anonymous = new TreeSet<>();
			for (String key : config.stringPropertyNames())
				if (key.endsWith(ANONYMOUS_ENABLED))
					anonymous.add(key);
			// Those set only in context-override.properties, which stringPropertyNames() doesn't see
			for (String tenant : tenants())
				if (config.getProperty(tenant + ANONYMOUS_ENABLED) != null)
					anonymous.add(tenant + ANONYMOUS_ENABLED);
			if (config.getProperty(BARE_ANONYMOUS_ENABLED) != null)
				anonymous.add(BARE_ANONYMOUS_ENABLED);
			for (String key : anonymous)
				wanted.putIfAbsent(key, "false");

			List<String> changed = new ArrayList<>();
			for (Map.Entry<String, String> entry : wanted.entrySet()) {
				String key = entry.getKey();
				Object own = config.get(key);
				if (!(own instanceof String text) || !entry.getValue().equals(text.strip())) {
					config.setProperty(key, entry.getValue());
					changed.add(key);
				}
			}
			if (!changed.isEmpty()) {
				try {
					config.write();
				} catch (IOException | RuntimeException e) {
					throw new HealdanStartupException(
							"Healdan couldn't write the settings it fixes to context.properties: " + e.getMessage(), e);
				}
				log.info("Set the settings Healdan fixes: {}", String.join(", ",
						changed.stream().map(key -> key + "=" + wanted.get(key)).toList()));
			}

			List<String> overridden = wanted.entrySet().stream()
					.filter(entry -> !Objects.equals(entry.getValue(), stripped(config.getProperty(entry.getKey()))))
					.map(Map.Entry::getKey).toList();
			if (!overridden.isEmpty())
				log.warn("context-override.properties sets {} otherwise, which Healdan can't change: remove {} there",
						String.join(", ", overridden), overridden.size() == 1 ? "it" : "them");
			return changed;
		}
	}

	/** @return the names of the tenants in the database */
	private static Iterable<String> tenants() {
		try {
			return TenantDAO.get().findAllNames();
		} catch (PersistenceException e) {
			throw new HealdanStartupException("Healdan couldn't read the tenants to fix their anonymous sign-in: "
					+ e.getMessage(), e);
		}
	}

	private static String stripped(String value) {
		return value == null ? null : value.strip();
	}
}
