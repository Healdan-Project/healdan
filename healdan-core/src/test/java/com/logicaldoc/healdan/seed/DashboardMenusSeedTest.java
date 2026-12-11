// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.seed;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.List;
import java.util.Map;

import javax.sql.DataSource;

import org.junit.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import com.logicaldoc.core.security.menu.MenuDAO;
import com.logicaldoc.core.security.user.UserDAO;
import com.logicaldoc.healdan.AbstractHealdanTestCase;
import com.logicaldoc.healdan.HealdanOperation;
import com.logicaldoc.healdan.HealdanOperation.Kind;
import com.logicaldoc.util.spring.Context;

public class DashboardMenusSeedTest extends AbstractHealdanTestCase {

	private static final String MENUS = "select ld_id, ld_name, ld_parentid, ld_icon, ld_type, ld_tenantid, "
			+ "ld_deleted, ld_position, ld_enabled from ld_menu where ld_id in (?, ?) order by ld_id";

	private static final String GRANTS = "select ld_menuid, ld_groupid, ld_read, ld_write from ld_menu_acl "
			+ "where ld_menuid in (?, ?) order by ld_menuid, ld_groupid";

	private static JdbcTemplate jdbc() {
		return new JdbcTemplate(Context.get(DataSource.class));
	}

	private static void runSeed() throws Exception {
		HealdanOperation.run(Kind.SEED, new DashboardMenusSeed()::run);
	}

	private static List<Map<String, Object>> rows(String sql) {
		return jdbc().queryForList(sql, DashboardMenusSeed.USER_MENU, DashboardMenusSeed.TAGS_MENU);
	}

	private static List<Long> adminMenus() throws Exception {
		return MenuDAO.get().findMenuIdByUserId(UserDAO.get().findByUsername("admin").getId(), true);
	}

	@Test
	public void testAddsTheMenusAnExistingDatabaseLacksAsANewOneHasThem() throws Exception {
		List<Map<String, Object>> menus = rows(MENUS);
		List<Map<String, Object>> grants = rows(GRANTS);
		assertEquals(2, menus.size());
		assertEquals(8, grants.size());
		// The foreign key takes the grants with the menus
		jdbc().update("delete from ld_menu where ld_id in (?, ?)", DashboardMenusSeed.USER_MENU,
				DashboardMenusSeed.TAGS_MENU);
		assertTrue(rows(GRANTS).isEmpty());
		assertFalse(adminMenus().contains(DashboardMenusSeed.USER_MENU));

		runSeed();

		assertEquals(menus, rows(MENUS));
		assertEquals(grants, rows(GRANTS));
		assertTrue(adminMenus().contains(DashboardMenusSeed.USER_MENU));
		assertTrue(adminMenus().contains(DashboardMenusSeed.TAGS_MENU));
	}

	@Test
	public void testLeavesWhatIsThere() throws Exception {
		jdbc().update("delete from ld_menu_acl where ld_menuid = ? and ld_groupid = 3", DashboardMenusSeed.TAGS_MENU);
		jdbc().update("update ld_menu_acl set ld_write = 1 where ld_menuid = ? and ld_groupid = 2",
				DashboardMenusSeed.USER_MENU);
		jdbc().update("update ld_menu set ld_position = 5 where ld_id = ?", DashboardMenusSeed.USER_MENU);

		runSeed();
		runSeed();

		assertEquals(2, rows(MENUS).size());
		assertEquals(5, ((Number) rows(MENUS).get(0).get("ld_position")).intValue());
		List<Map<String, Object>> grants = rows(GRANTS);
		// The grant taken away comes back, as the step can't tell it from one never made; a changed one stays
		assertEquals(8, grants.size());
		assertEquals(1, ((Number) grants.stream().filter(g -> ((Number) g.get("ld_menuid"))
				.longValue() == DashboardMenusSeed.USER_MENU && ((Number) g.get("ld_groupid")).longValue() == 2)
				.findFirst().orElseThrow().get("ld_write")).intValue());
	}
}
