// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.storage.seed;

import java.util.function.Supplier;

import org.springframework.stereotype.Component;

import com.logicaldoc.core.communication.MessageTemplate;
import com.logicaldoc.core.communication.MessageTemplateDAO;
import com.logicaldoc.core.security.Tenant;
import com.logicaldoc.core.store.Store;
import com.logicaldoc.healdan.seed.SeedStep;

/**
 * Points the 24-hour storage alert at the Admin app's Backends page: the body {@link StorageSettingsSeed} wrote sends
 * the administrator to a Storage tab, which went with the Classic Interface (its removal spec). Only the default
 * tenant's English row of {@code storage.alert}, which the alert falls back to for every language, and only while its
 * body is still, byte for byte, the one that step wrote; a body an administrator edited, and a row in another language,
 * are kept. It runs after {@link StorageSettingsSeed}, so a fresh install gets that step's body and then this one's.
 */
@Component
public class StorageAlertBackendsPageSeed implements SeedStep {

	/** The body {@link StorageSettingsSeed} wrote, which this step replaces */
	static final String OLD_BODY = "Files have been waiting more than 24 hours to reach the storage backend of "
			+ "their Store, or a storage backend has been failing for that long.<br/><br/>"
			+ "Open the Storage tab in the settings of $product to see which, and what to do.";

	/** The body now */
	static final String BODY = "Files have been waiting more than 24 hours to reach the storage backend of "
			+ "their Store, or a storage backend has been failing for that long.<br/><br/>"
			+ "Open Backends, under Storage in the Admin app of $product, to see which, and what to do.";

	/** Where the seed learns which store CE runs; tests set it */
	Supplier<Store> store = Store::get;

	@Override
	public String name() {
		return "storage-alert-backends-page";
	}

	/**
	 * Only where {@link StorageSettingsSeed} runs: on CE's file store the step waits, with no marker, so it still
	 * runs after that step once the storage is in use.
	 */
	@Override
	public boolean enabled() {
		return StorageSettingsSeed.enabledFor(store.get());
	}

	@Override
	public void run() throws Exception {
		MessageTemplateDAO dao = MessageTemplateDAO.get();
		MessageTemplate template = dao.findByNameAndLanguage(StorageSettingsSeed.TEMPLATE, "en", Tenant.DEFAULT_ID);
		if (template == null || !OLD_BODY.equals(template.getBody()))
			return;
		dao.initialize(template);
		template.setBody(BODY);
		dao.store(template);
	}
}
