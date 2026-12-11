// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.seed;

import org.springframework.stereotype.Component;

import com.logicaldoc.core.communication.MessageTemplate;
import com.logicaldoc.core.communication.MessageTemplateDAO;
import com.logicaldoc.core.security.Tenant;

/**
 * Takes the API key's line out of the sign-in throttle's alert, which {@link ThrottleAlertSeed} added with one (issue
 * #390): Healdan has no API keys, so the alert names a username or an address. Only a body still as that step wrote it
 * changes; one an administrator edited on Settings &gt; Email &gt; Messages, or anywhere else, is kept.
 */
@Component
public class ThrottleAlertKeyLineSeed implements SeedStep {

	/** The template's body now, which Settings > Email > Messages restores */
	public static final String BODY = """
			$I18N.format('bfaalert', $product)<br/><br/>
			#if($suspectedUsername)$I18N.get('username'): <b>$suspectedUsername</b><br/>#end
			#if($suspectedIp)$I18N.get('ipaddress'): <b>$suspectedIp</b><br/>#end
			$I18N.get('dateandtime'): $DateTool.formatDate($date)
			""";

	@Override
	public String name() {
		return "throttle-alert-no-apikey";
	}

	@Override
	public void run() throws Exception {
		MessageTemplateDAO dao = MessageTemplateDAO.get();
		MessageTemplate template = dao.findByNameAndLanguage(ThrottleAlertSeed.TEMPLATE, "en", Tenant.DEFAULT_ID);
		if (template == null || template.getBody() == null
				|| !template.getBody().strip().equals(ThrottleAlertSeed.BODY.strip()))
			return;
		dao.initialize(template);
		template.setBody(BODY);
		dao.store(template);
	}
}
