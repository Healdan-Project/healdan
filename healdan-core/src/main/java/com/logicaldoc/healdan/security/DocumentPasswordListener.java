// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.security;

import java.util.Map;
import java.util.Objects;

import org.apache.commons.lang3.StringUtils;

import com.logicaldoc.core.PersistenceException;
import com.logicaldoc.core.document.Document;
import com.logicaldoc.core.document.DocumentHistory;
import com.logicaldoc.core.document.DocumentListener;
import com.logicaldoc.core.folder.Folder;
import com.logicaldoc.healdan.HealdanRuleException;
import com.logicaldoc.healdan.rules.StoredRows;
import com.logicaldoc.healdan.rules.Vetoes;

/**
 * Refuses giving a document a password, on every route (issue #345): Healdan dropped password-protected documents,
 * which the User app, the Healdan Helper and the API already refuse to open. CE gives one only through
 * {@code DocumentDAO.setPassword}, which the Classic Interface's Password Protect and the REST {@code setPassword}
 * call, and which stores the document through the listeners; a store that brings any other password, as a new document
 * carrying one, is refused too. A store whose document keeps the password its row has passes, and taking one off
 * ({@code unsetPassword}, an administrator's without the password) always passes; the {@code clear-document-passwords}
 * seed step took off the ones documents had from before (issue #390), so none has one now. Administrators aren't
 * exempt. CE creates it by reflection, hence the public no-arg constructor.
 */
public class DocumentPasswordListener implements DocumentListener {

	static final String REFUSAL = "Healdan doesn't protect documents with a password.";

	public DocumentPasswordListener() {
		// Instantiated by CE
	}

	@Override
	public void beforeStore(Document document, DocumentHistory transaction, Map<String, Object> dictionary)
			throws PersistenceException {
		String password = document.getPassword();
		if (StringUtils.isEmpty(password))
			return;
		// Read only when the document carries a password, which none but one protected before does
		if (document.getId() != 0L) {
			StoredRows.DocumentRow stored = StoredRows.get().document(document.getId(), dictionary);
			if (stored != null && Objects.equals(stored.password(), password))
				return;
		}

		Folder folder = document.getFolder();
		Vetoes.check(Vetoes.ids(folder != null ? folder.getId() : null), Vetoes.ids(document.getId()), () -> {
			throw new HealdanRuleException(REFUSAL);
		});
	}

	@Override
	public void afterStore(Document document, DocumentHistory transaction, Map<String, Object> dictionary) {
		// Nothing to do
	}

	@Override
	public void afterFileStore(Document document, DocumentHistory transaction, Map<String, Object> dictionary) {
		// Nothing to do
	}

	@Override
	public void beforeCheckin(Document document, DocumentHistory transaction, Map<String, Object> dictionary) {
		// Nothing to check: a check-in stores the document, which beforeStore checks
	}

	@Override
	public void afterCheckin(Document document, DocumentHistory transaction, Map<String, Object> dictionary) {
		// Nothing to do
	}

	@Override
	public void afterSaveHistory(Document document, DocumentHistory event, Map<String, Object> dictionary) {
		// Nothing to do
	}
}
