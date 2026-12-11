// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.seed;

import static org.junit.Assert.assertEquals;

import javax.sql.DataSource;

import org.junit.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import com.logicaldoc.core.security.apikey.ApiKey;
import com.logicaldoc.core.security.apikey.ApiKeyDAO;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.healdan.AbstractHealdanTestCase;
import com.logicaldoc.util.spring.Context;

/** The one-time step that deletes every LogicalDOC API key (issue #390) */
public class RemoveApiKeysSeedTest extends AbstractHealdanTestCase {

	private static JdbcTemplate jdbc() {
		return new JdbcTemplate(Context.get(DataSource.class));
	}

	private static int keys() {
		return jdbc().queryForObject("select count(*) from ld_apikey", Integer.class);
	}

	@Test
	public void testDeletesEveryKey() throws Exception {
		// As the Classic Interface's API Keys screen makes them; one it deleted stays as a row marked deleted
		ApiKey script = new ApiKey(User.USERID_ADMIN, "Script");
		ApiKeyDAO.get().store(script);
		ApiKey old = new ApiKey(User.USERID_ADMIN, "Old");
		ApiKeyDAO.get().store(old);
		jdbc().update("update ld_apikey set ld_deleted = 1 where ld_id = ?", old.getId());
		assertEquals(2, keys());
		jdbc().update("delete from hd_setting where name = 'seed.remove-apikeys'");

		Context.get(SeedRunner.class).runPending();

		assertEquals(0, keys());
	}

	@Test
	public void testNothingToDoWithoutKeys() {
		jdbc().update("delete from ld_apikey");
		jdbc().update("delete from hd_setting where name = 'seed.remove-apikeys'");

		Context.get(SeedRunner.class).runPending();

		assertEquals(0, keys());
	}
}
