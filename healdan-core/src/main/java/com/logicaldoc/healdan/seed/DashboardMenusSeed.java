// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.seed;

import javax.sql.DataSource;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import com.logicaldoc.util.spring.Context;

/**
 * Keeps the User and Tags tabs of the Classic Interface's Dashboard. Since
 * the upstream sync of 2026-12-10, CE shows them only where menus
 * {@value #USER_MENU} ({@code Menu.DASHBOARD_USER}) and {@value #TAGS_MENU}
 * ({@code Menu.DASHBOARD_TAGS}) exist, which CE's script adds under Dashboard
 * ({@value #DASHBOARD_MENU}) and which existing databases, and those moved
 * from MariaDB, never get, so the tabs would be gone for admins too.
 * <p>
 * The step adds the menus where they're missing, and grants them to
 * LogicalDOC's own groups, as CE's script does on a new database. Rows, not a
 * change of structure.
 */
@Component
public class DashboardMenusSeed implements SeedStep {

	static final long USER_MENU = 1627L;

	static final long TAGS_MENU = 1628L;

	static final long DASHBOARD_MENU = 1520L;

	@Override
	public String name() {
		return "dashboard-menus";
	}

	@Override
	public void run() throws Exception {
		JdbcTemplate jdbc = new JdbcTemplate(Context.get(DataSource.class));
		// As logicaldoc-core.sql adds them
		jdbc.update("""
				insert into ld_menu (ld_id, ld_lastmodified, ld_creation, ld_deleted, ld_name, ld_parentid, ld_icon,
				                     ld_type, ld_tenantid, ld_recordversion, ld_position, ld_enabled)
				values (?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0, 'user', ?, 'menu.png', 1, 1, 1, 40, 1),
				       (?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0, 'tags', ?, 'menu.png', 1, 1, 1, 40, 1)
				on conflict (ld_id) do nothing""", USER_MENU, DASHBOARD_MENU, TAGS_MENU, DASHBOARD_MENU);
		// author, guest, poweruser and publisher: the groups the script's select finds on a new database
		jdbc.update("""
				insert into ld_menu_acl (ld_menuid, ld_groupid, ld_read, ld_write)
				select m.ld_id, g.ld_id, 1, 0 from ld_menu m, ld_group g
				where m.ld_id in (?, ?) and g.ld_id in (2, 3, 4, -10000)
				on conflict (ld_menuid, ld_groupid) do nothing""", USER_MENU, TAGS_MENU);
	}
}
