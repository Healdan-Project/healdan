// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.seed;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.Arrays;
import java.util.List;

import org.junit.Test;

import com.logicaldoc.core.document.FolderAccessControlEntry;
import com.logicaldoc.core.folder.FolderDAO;
import com.logicaldoc.core.folder.FolderEvent;
import com.logicaldoc.core.folder.FolderHistoryDAO;
import com.logicaldoc.core.security.Permission;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.core.security.user.UserDAO;
import com.logicaldoc.healdan.AbstractHealdanTestCase;
import com.logicaldoc.healdan.matter.ClientDAO;
import com.logicaldoc.healdan.matter.Matter;
import com.logicaldoc.healdan.matter.MatterDAO;
import com.logicaldoc.healdan.setting.HealdanSettings;
import com.logicaldoc.healdan.support.HealdanFixtures;
import com.logicaldoc.util.spring.Context;

public class SmokeMatterOwnerSeedTest extends AbstractHealdanTestCase {

	private static final String MARKER = "seed.smoke-matter-owner";

	private static SeedRunner runner() {
		return Context.get(SeedRunner.class);
	}

	private static SmokeMatterOwnerSeed seed(String flag) {
		return new SmokeMatterOwnerSeed(() -> flag);
	}

	/** The smoke fixture's steps before this one, as a stack with the overlay runs them */
	private static void fixture() throws Exception {
		runner().runPending(List.of(new SmokeFixtureSeed(() -> "true")));
		runner().runPending(List.of(new SmokeOrganisingSeed(() -> "true")));
		new HealdanFixtures().user(SmokeSignInSeed.USERNAME);
		new HealdanFixtures().user(SmokeApiUserSeed.USERNAME);
		runner().runPending(List.of(new SmokeWebUserSeed(() -> "true")));
		runner().runPending(List.of(new SmokeSecondMatterSeed(() -> "true")));
	}

	private static Matter secondMatter() throws Exception {
		return MatterDAO.get().findByClientAndNumber(ClientDAO.get().findByNumber(1).getId(), 4);
	}

	private static int permissionChanges(long folderId) throws Exception {
		return (int) FolderHistoryDAO.get().findByFolderId(folderId).stream()
				.filter(h -> FolderEvent.PERMISSION.toString().equals(h.getEvent())).count();
	}

	@Test
	public void testGivesWebuserFullAccessOnTheSecondMatter() throws Exception {
		fixture();
		Matter matter = secondMatter();
		assertNotNull(matter);
		User webuser = UserDAO.get().findByUsername(SmokeWebUserSeed.USERNAME, true);
		assertNotNull(webuser);
		FolderDAO dao = FolderDAO.get();
		assertFalse(dao.isPermissionAllowed(Permission.SECURITY, matter.getFolderId(), webuser.getId()));

		SmokeMatterOwnerSeed seed = seed("true");
		assertEquals("smoke-matter-owner", seed.name());
		assertTrue(seed.enabled());
		runner().runPending(List.of(seed));
		assertEquals("done", HealdanSettings.get().get(MARKER));

		// Its own group's row is Full Access, all 25 permissions, so webuser holds Security there
		FolderAccessControlEntry ace = dao.findById(matter.getFolderId(), true)
				.getAccessControlEntry(webuser.getUserGroup().getId());
		assertNotNull(ace);
		assertEquals(Permission.all(), ace.grantedPermissions());
		assertTrue(dao.isPermissionAllowed(Permission.SECURITY, matter.getFolderId(), webuser.getId()));
		int changes = permissionChanges(matter.getFolderId());

		// Once applied: the marker stops a second run, and with the marker gone the row is left as it is
		runner().runPending(List.of(seed("true")));
		HealdanSettings.get().delete(MARKER);
		runner().runPending(List.of(seed("true")));
		assertEquals("done", HealdanSettings.get().get(MARKER));
		assertEquals(changes, permissionChanges(matter.getFolderId()));
		assertTrue(dao.isPermissionAllowed(Permission.SECURITY, matter.getFolderId(), webuser.getId()));
	}

	@Test
	public void testWithoutTheMatterOrWebuserItDoesNothing() throws Exception {
		// No fixture at all
		runner().runPending(List.of(seed("true")));
		assertEquals("done", HealdanSettings.get().get(MARKER));
		assertNull(ClientDAO.get().findByNumber(1));

		// The matter, but no webuser
		HealdanSettings.get().delete(MARKER);
		runner().runPending(List.of(new SmokeFixtureSeed(() -> "true")));
		runner().runPending(List.of(new SmokeSecondMatterSeed(() -> "true")));
		Matter matter = secondMatter();
		assertNotNull(matter);
		int changes = permissionChanges(matter.getFolderId());
		runner().runPending(List.of(seed("true")));
		assertEquals("done", HealdanSettings.get().get(MARKER));
		assertEquals(changes, permissionChanges(matter.getFolderId()));
	}

	@Test
	public void testNothingWithoutTheFlag() throws Exception {
		for (String flag : Arrays.asList(null, "", "false", "TRUE")) {
			SmokeMatterOwnerSeed seed = seed(flag);
			assertFalse(String.valueOf(flag), seed.enabled());
			runner().runPending(List.of(seed));
		}
		// No marker, so a later start with the flag runs it
		assertNull(HealdanSettings.get().get(MARKER));
	}

	@Test
	public void testRunsAfterTheSecondMatterAndWebuser() {
		assertTrue(SeedRunner.ORDER.indexOf("smoke-matter-owner") > SeedRunner.ORDER.indexOf("smoke-second-matter"));
		assertTrue(SeedRunner.ORDER.indexOf("smoke-matter-owner") > SeedRunner.ORDER.indexOf("smoke-web-user"));
	}
}
