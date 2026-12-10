// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.support;

import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

import com.logicaldoc.util.config.ContextProperties;
import com.logicaldoc.util.spring.Context;

/**
 * The shared {@code context.properties} as it was, to put back after a test that changes it. The test's copy carries
 * on to the next test of the run, so a test that makes a real start ({@code HealdanStartup.prepare()}, which fixes
 * the settings {@code FixedSettings} keeps) puts it back: the channel tests drive CE's web services, which
 * {@code webservice.enabled} switches off.
 */
public final class ConfigSnapshot {

	private final Map<Object, Object> values;

	private ConfigSnapshot(Map<Object, Object> values) {
		this.values = values;
	}

	/** @return the shared config's values now, as stored */
	public static ConfigSnapshot take() {
		ContextProperties config = Context.get().getConfig();
		synchronized (config) {
			return new ConfigSnapshot(new HashMap<>(config));
		}
	}

	/**
	 * Puts the values back and writes the file, only if any differs
	 *
	 * @throws IOException if the file can't be written
	 */
	public void restore() throws IOException {
		ContextProperties config = Context.get().getConfig();
		synchronized (config) {
			if (values.equals(new HashMap<>(config)))
				return;
			config.keySet().retainAll(values.keySet());
			config.putAll(values);
			config.write();
		}
	}
}
