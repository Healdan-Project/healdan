// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.storage.seed;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import javax.sql.DataSource;

import org.junit.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import com.logicaldoc.core.communication.MessageTemplate;
import com.logicaldoc.core.communication.MessageTemplateDAO;
import com.logicaldoc.core.security.Tenant;
import com.logicaldoc.core.store.FSStore;
import com.logicaldoc.healdan.seed.SeedRunner;
import com.logicaldoc.healdan.setting.HealdanSettings;
import com.logicaldoc.healdan.storage.AbstractStorageTestCase;
import com.logicaldoc.healdan.storage.HealdanStorage;
import com.logicaldoc.util.spring.Context;

public class StorageAlertBackendsPageSeedTest extends AbstractStorageTestCase {

	private static final String MARKER = "seed.storage-alert-backends-page";

	private static JdbcTemplate jdbc() {
		return new JdbcTemplate(Context.get(DataSource.class));
	}

	private static MessageTemplate template(String language) throws Exception {
		return MessageTemplateDAO.get().findByNameAndLanguage("storage.alert", language, Tenant.DEFAULT_ID);
	}

	private static void setBody(MessageTemplate template, String body) throws Exception {
		MessageTemplateDAO.get().initialize(template);
		template.setBody(body);
		MessageTemplateDAO.get().store(template);
	}

	// A fresh database: storage-settings wrote the old body, and this step then put the new one in its place
	@Test
	public void testAFreshDatabaseNamesTheBackendsPage() throws Exception {
		assertNotNull(HealdanSettings.get().get(MARKER));
		String body = template("en").getBody();
		assertEquals(StorageAlertBackendsPageSeed.BODY, body);
		assertTrue(body, body.contains("Backends, under Storage in the Admin app"));
		assertFalse(body, body.contains("Storage tab"));
	}

	// The body storage-settings writes, read from that step itself, is the one this step replaces, byte for byte
	@Test
	public void testReplacesTheBodyStorageSettingsWrote() throws Exception {
		jdbc().update("delete from ld_messagetemplate where ld_name = 'storage.alert'");
		jdbc().update("delete from hd_setting where name in ('seed.storage-settings', ?)", MARKER);

		Context.get(SeedRunner.class).runPending();

		MessageTemplate template = template("en");
		assertEquals(StorageAlertBackendsPageSeed.BODY, template.getBody());
		assertEquals("$product - storage needs attention", template.getSubject());
		assertNotNull(HealdanSettings.get().get(MARKER));
	}

	@Test
	public void testReplacesTheOldBody() throws Exception {
		setBody(template("en"), StorageAlertBackendsPageSeed.OLD_BODY);
		jdbc().update("delete from hd_setting where name = ?", MARKER);

		Context.get(SeedRunner.class).runPending();

		assertEquals(StorageAlertBackendsPageSeed.BODY, template("en").getBody());
		assertNotNull(HealdanSettings.get().get(MARKER));
	}

	// An administrator's own words stay, even when they still name the Storage tab
	@Test
	public void testLeavesAnEditedBody() throws Exception {
		String edited = StorageAlertBackendsPageSeed.OLD_BODY + "<br/>Call the office.";
		setBody(template("en"), edited);
		jdbc().update("delete from hd_setting where name = ?", MARKER);

		Context.get(SeedRunner.class).runPending();

		assertEquals(edited, template("en").getBody());
		assertNotNull(HealdanSettings.get().get(MARKER));
	}

	// Only the default tenant's English row, which the alert falls back to, is the step's
	@Test
	public void testLeavesAnotherLanguage() throws Exception {
		MessageTemplate german = new MessageTemplate();
		german.setTenantId(Tenant.DEFAULT_ID);
		german.setName("storage.alert");
		german.setLanguage("de");
		german.setType(MessageTemplate.Type.SYSTEM);
		german.setSubject("$product - Speicher");
		german.setBody(StorageAlertBackendsPageSeed.OLD_BODY);
		MessageTemplateDAO.get().store(german);
		setBody(template("en"), StorageAlertBackendsPageSeed.OLD_BODY);

		Context.get(StorageAlertBackendsPageSeed.class).run();

		assertEquals(StorageAlertBackendsPageSeed.OLD_BODY, template("de").getBody());
		assertEquals(StorageAlertBackendsPageSeed.BODY, template("en").getBody());
	}

	@Test
	public void testRunningAgainChangesNothing() throws Exception {
		StorageAlertBackendsPageSeed seed = Context.get(StorageAlertBackendsPageSeed.class);
		MessageTemplate before = template("en");

		seed.run();
		seed.run();

		MessageTemplate after = template("en");
		assertEquals(StorageAlertBackendsPageSeed.BODY, after.getBody());
		assertEquals(before.getRecordVersion(), after.getRecordVersion());
		assertEquals(1, MessageTemplateDAO.get().findByName("storage.alert", Tenant.DEFAULT_ID).size());
	}

	// With no template, as when storage-settings never ran, there's nothing to replace
	@Test
	public void testNoTemplateIsNoFailure() throws Exception {
		jdbc().update("delete from ld_messagetemplate where ld_name = 'storage.alert'");

		Context.get(StorageAlertBackendsPageSeed.class).run();

		assertEquals(null, template("en"));
	}

	@Test
	public void testDisabledWithoutHealdanStorage() {
		StorageAlertBackendsPageSeed seed = Context.get(StorageAlertBackendsPageSeed.class);
		try {
			assertTrue(seed.enabled());
			seed.store = FSStore::new;
			assertFalse(seed.enabled());
			seed.store = HealdanStorage::new;
			assertTrue(seed.enabled());
		} finally {
			seed.store = com.logicaldoc.core.store.Store::get;
		}
	}
}
