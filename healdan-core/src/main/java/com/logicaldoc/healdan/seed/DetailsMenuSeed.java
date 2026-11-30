// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.seed;

import javax.sql.DataSource;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import com.logicaldoc.util.spring.Context;

/**
 * Keeps the Classic Interface's document and folder details panels for
 * everyone who has them. Since the upstream sync of 2026-11-30, CE shows them
 * only to users who can see menu {@value #DETAILS_MENU} ({@code Menu.DETAILS}),
 * which CE's script adds under Documents ({@value #DOCUMENTS_MENU}) with no
 * grant, so only admins would see it, and which existing databases never get.
 * <p>
 * The step adds the menu where it's missing, and grants it to every group that
 * can see Documents, as Documents is granted. Admins can then take it away
 * from a group in Security &gt; Menus, as upstream meant.
 */
@Component
public class DetailsMenuSeed implements SeedStep {

	static final long DETAILS_MENU = 1685L;

	static final long DOCUMENTS_MENU = 1500L;

	@Override
	public String name() {
		return "details-menu";
	}

	@Override
	public void run() throws Exception {
		JdbcTemplate jdbc = new JdbcTemplate(Context.get(DataSource.class));
		// As logicaldoc-core.sql adds it
		jdbc.update("""
				insert into ld_menu (ld_id, ld_lastmodified, ld_creation, ld_deleted, ld_name, ld_parentid, ld_icon,
				                     ld_type, ld_tenantid, ld_recordversion, ld_position, ld_enabled)
				values (?, CURRENT_TIMESTAMP, CURRENT_TIMESTAMP, 0, 'details', ?, 'menu.png', 1, 1, 1, 10, 1)
				on conflict (ld_id) do nothing""", DETAILS_MENU, DOCUMENTS_MENU);
		jdbc.update("""
				insert into ld_menu_acl (ld_menuid, ld_groupid, ld_read, ld_write)
				select ?, ld_groupid, ld_read, ld_write from ld_menu_acl where ld_menuid = ? and ld_read = 1
				on conflict (ld_menuid, ld_groupid) do nothing""", DETAILS_MENU, DOCUMENTS_MENU);
	}
}
