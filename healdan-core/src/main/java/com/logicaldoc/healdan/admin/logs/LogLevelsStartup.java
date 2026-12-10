// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.logs;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import com.logicaldoc.healdan.HealdanStartListener;

/**
 * Applies the detail levels kept in {@code hd_setting} at a real start ({@link LogLevels#applyAll()}), once Spring
 * has made every bean; until then the server logs as {@code log.xml} says.
 */
@Component
public class LogLevelsStartup implements HealdanStartListener {

	private final LogLevels levels;

	@Autowired
	public LogLevelsStartup(LogLevels levels) {
		this.levels = levels;
	}

	@Override
	public void started() {
		levels.applyAll();
	}
}
