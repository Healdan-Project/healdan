// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.seed;

import javax.sql.DataSource;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import com.logicaldoc.util.spring.Context;

/**
 * Deletes every LogicalDOC API key (issue #390; owner, 2026-12-11). Healdan has none: CE's {@code HealdanThrottle}
 * refuses one at sign-in on every route, so a stored key is only the SHA-256 of a secret nothing takes any more. Every
 * row goes, the ones CE keeps marked deleted included.
 * <p>
 * The Classic Interface's API Keys screen can still store a row while administrators can open it. Such a key never
 * signs in either, and this step doesn't run again for it.
 */
@Component
public class RemoveApiKeysSeed implements SeedStep {

	private static final Logger log = LoggerFactory.getLogger(RemoveApiKeysSeed.class);

	@Override
	public String name() {
		return "remove-apikeys";
	}

	@Override
	public void run() throws Exception {
		int deleted = new JdbcTemplate(Context.get(DataSource.class)).update("delete from ld_apikey");
		if (deleted > 0)
			log.info("Deleted {} LogicalDOC API {}, which no longer sign in", deleted, deleted == 1 ? "key" : "keys");
	}
}
