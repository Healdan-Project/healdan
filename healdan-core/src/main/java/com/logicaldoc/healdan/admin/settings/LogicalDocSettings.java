// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.settings;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.logicaldoc.core.security.Tenant;
import com.logicaldoc.healdan.util.Texts;
import com.logicaldoc.util.config.AdvancedProperties;
import com.logicaldoc.util.config.ContextProperties;
import com.logicaldoc.util.spring.Context;

/**
 * The one reader and writer of LogicalDOC's {@code context.properties} for the Admin app's Settings pages (Admin app
 * Stage 2 spec section 8), through CE's {@link ContextProperties}, the bean every reader of the file shares, so a
 * value saved here is the one CE and Healdan read from then on, and the file stays ISO-8859-1 with CE's own escapes.
 * Keys are whole, the default tenant's with its prefix ({@code default.upload.maxsize}).
 */
public final class LogicalDocSettings {

	/** The largest file an upload takes, in MB: CE's upload and the User app's ({@code Uploads}) */
	public static final String UPLOAD_MAX_SIZE = Tenant.DEFAULT_NAME + ".upload.maxsize";

	/** The extensions an upload refuses, comma-separated, in any case */
	public static final String UPLOAD_DISALLOW = Tenant.DEFAULT_NAME + ".upload.disallow";

	/** The largest Office file {@code PreviewWorker} converts for a preview, in MB; 0 for no limit */
	public static final String PREVIEW_MAX_FILE_SIZE = Tenant.DEFAULT_NAME + ".gui.preview.maxfilesize";

	private static final Logger log = LoggerFactory.getLogger(LogicalDocSettings.class);

	private LogicalDocSettings() {
	}

	private static ContextProperties config() {
		return Context.get().getConfig();
	}

	/**
	 * @param key the whole key, with any tenant's prefix
	 * @return its value as CE reads it, or null for none
	 */
	public static String get(String key) {
		return config().getProperty(key);
	}

	/**
	 * @param key the whole key, with any tenant's prefix
	 * @return true if {@code context-override.properties} gives the key a value other than {@code context.properties}'
	 *         own, so CE reads the override's whatever this file holds
	 */
	static boolean overridden(String key) {
		ContextProperties config = config();
		String own = config.get(key) instanceof String value ? AdvancedProperties.replaceVariables(value) : null;
		return !Objects.equals(config.getProperty(key), own);
	}

	/**
	 * @param key the whole key, with any tenant's prefix
	 * @param fallback what a missing, blank or non-numeric value reads as
	 * @return the value as a whole number
	 */
	public static int getInt(String key, int fallback) {
		String value = get(key);
		if (StringUtils.isBlank(value))
			return fallback;
		try {
			return Integer.parseInt(value.strip());
		} catch (NumberFormatException e) {
			return fallback;
		}
	}

	/**
	 * Sets the values and writes the file once, then reads it back, as CE's write can fail without saying so (its last
	 * step, the move of the new file over the old, only logs a failure). If any of it fails, the values CE holds in
	 * memory are put back as they were, and the file is written again from them, best effort, so that a file that took
	 * the new values but gave back others (a character it can't keep, which {@code SettingRules.fileText} refuses
	 * before) holds the old ones again, and what Healdan reads is what the file holds. Under the bean's own lock,
	 * which CE's {@code write} and {@code setProperty} take too.
	 *
	 * @param changes each key and its new value; null to remove a key
	 * @throws IOException if the file can't be written, or doesn't hold the values afterwards
	 */
	public static void write(Map<String, String> changes) throws IOException {
		if (changes.isEmpty())
			return;
		ContextProperties config = config();
		synchronized (config) {
			// As stored, so that a value CE encoded goes back as it was
			Map<String, Object> before = new LinkedHashMap<>();
			for (String key : changes.keySet())
				before.put(key, config.get(key));
			try {
				changes.forEach((key, value) -> {
					if (value == null)
						config.remove(key);
					else
						config.setProperty(key, value);
				});
				config.write();
				ContextProperties written = new ContextProperties();
				for (String key : changes.keySet())
					if (!Objects.equals(written.get(key), config.get(key)))
						throw new IOException("context.properties doesn't hold %s after it was written".formatted(key));
			} catch (IOException | RuntimeException e) {
				before.forEach((key, value) -> {
					if (value == null)
						config.remove(key);
					else
						config.put(key, value);
				});
				// The file may hold the new values, if only the read-back failed: it's written again as memory is
				try {
					config.write();
				} catch (IOException | RuntimeException again) {
					e.addSuppressed(again);
					log.warn("context.properties may hold settings a failed save wrote, until it's written again: {}",
							Texts.causes(again));
				}
				throw e;
			}
		}
	}
}
