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

import com.logicaldoc.core.security.Tenant;
import com.logicaldoc.core.security.menu.MenuDAO;
import com.logicaldoc.core.security.user.Group;
import com.logicaldoc.core.security.user.GroupDAO;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.core.security.user.UserDAO;
import com.logicaldoc.core.security.user.UserHistory;
import com.logicaldoc.healdan.AbstractHealdanTestCase;
import com.logicaldoc.healdan.HealdanOperation;
import com.logicaldoc.healdan.HealdanOperation.Kind;
import com.logicaldoc.util.spring.Context;

public class DetailsMenuSeedTest extends AbstractHealdanTestCase {

	private static JdbcTemplate jdbc() {
		return new JdbcTemplate(Context.get(DataSource.class));
	}

	private static void runSeed() throws Exception {
		HealdanOperation.run(Kind.SEED, new DetailsMenuSeed()::run);
	}

	private static boolean sees(String username) throws Exception {
		long userId = UserDAO.get().findByUsername(username).getId();
		return MenuDAO.get().findMenuIdByUserId(userId, true).contains(DetailsMenuSeed.DETAILS_MENU);
	}

	private static List<Map<String, Object>> grants(long menuId) {
		return jdbc().queryForList("select ld_groupid, ld_read, ld_write from ld_menu_acl where ld_menuid = ? "
				+ "order by ld_groupid", menuId);
	}

	/** A member of author, one of the groups CE grants Documents */
	private static void addAuthor() throws Exception {
		User user = new User();
		user.setTenantId(Tenant.DEFAULT_ID);
		user.setUsername("reader");
		user.setFirstName("Robin");
		user.setName("Reader");
		user.setEmail("reader@demo.example");
		user.setDecodedPassword("Demo-Firm-2026");
		user.addGroup(GroupDAO.get().findByName("author", Tenant.DEFAULT_ID));
		UserHistory history = new UserHistory();
		history.setAuthor("System");
		UserDAO.get().store(user, history);
	}

	@Test
	public void testAddsTheMenuAnExistingDatabaseLacks() throws Exception {
		addAuthor();
		jdbc().update("delete from ld_menu_acl where ld_menuid = ?", DetailsMenuSeed.DETAILS_MENU);
		jdbc().update("delete from ld_menu where ld_id = ?", DetailsMenuSeed.DETAILS_MENU);
		assertFalse(sees("reader"));
		assertFalse(sees("admin"));

		runSeed();

		Map<String, Object> menu = jdbc().queryForMap(
				"select ld_name, ld_parentid, ld_deleted, ld_enabled, ld_tenantid from ld_menu where ld_id = ?",
				DetailsMenuSeed.DETAILS_MENU);
		assertEquals("details", menu.get("ld_name"));
		assertEquals(DetailsMenuSeed.DOCUMENTS_MENU, ((Number) menu.get("ld_parentid")).longValue());
		assertEquals(0, ((Number) menu.get("ld_deleted")).intValue());
		assertEquals(1, ((Number) menu.get("ld_enabled")).intValue());
		assertEquals(Tenant.DEFAULT_ID, ((Number) menu.get("ld_tenantid")).longValue());
		assertTrue(sees("reader"));
		assertTrue(sees("admin"));
	}

	@Test
	public void testGrantsTheMenuCeAddsWithNoGrant() throws Exception {
		addAuthor();
		jdbc().update("delete from ld_menu_acl where ld_menuid = ?", DetailsMenuSeed.DETAILS_MENU);
		assertFalse(sees("reader"));

		runSeed();

		assertTrue(sees("reader"));
		assertFalse(grants(DetailsMenuSeed.DOCUMENTS_MENU).isEmpty());
		assertEquals(grants(DetailsMenuSeed.DOCUMENTS_MENU), grants(DetailsMenuSeed.DETAILS_MENU));
	}

	@Test
	public void testLeavesOutAGroupThatCannotSeeDocuments() throws Exception {
		addAuthor();
		Group author = GroupDAO.get().findByName("author", Tenant.DEFAULT_ID);
		jdbc().update("delete from ld_menu_acl where ld_menuid = ?", DetailsMenuSeed.DETAILS_MENU);
		jdbc().update("delete from ld_menu_acl where ld_menuid = ? and ld_groupid = ?",
				DetailsMenuSeed.DOCUMENTS_MENU, author.getId());

		runSeed();

		assertFalse(sees("reader"));
		assertTrue(sees("admin"));
	}

	@Test
	public void testKeepsAGrantAlreadyThere() throws Exception {
		Group author = GroupDAO.get().findByName("author", Tenant.DEFAULT_ID);
		jdbc().update("update ld_menu_acl set ld_write = 1 where ld_menuid = ? and ld_groupid = ?",
				DetailsMenuSeed.DETAILS_MENU, author.getId());
		List<Map<String, Object>> before = grants(DetailsMenuSeed.DETAILS_MENU);

		runSeed();
		runSeed();

		assertEquals(before, grants(DetailsMenuSeed.DETAILS_MENU));
		assertEquals(1, jdbc().queryForObject("select count(*) from ld_menu where ld_id = ?", Integer.class,
				DetailsMenuSeed.DETAILS_MENU).intValue());
	}
}
