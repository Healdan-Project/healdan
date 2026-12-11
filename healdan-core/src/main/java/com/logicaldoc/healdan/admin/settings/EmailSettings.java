// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.settings;

/**
 * Settings &gt; Email's values (Admin app Stage 2 spec section 7.6), as {@link EmailSettingsService} reads and saves
 * them; each field's name is the one a refusal and the record use. Every key is the default tenant's in
 * {@code context.properties}. It holds no secret: the mail server's password and Microsoft 365's client secret are
 * only said to be set ({@code hasPassword}, {@code hasClientSecret}), and a save takes them apart.
 *
 * @param kind {@code smtp} or {@code microsoft365} ({@code default.smtp.protocol}, {@code smtp} or
 *        {@code smtpmicrosoft365})
 * @param host the mail server ({@code default.smtp.host})
 * @param port its port, 1 to 65535 ({@code default.smtp.port})
 * @param security {@code none}, {@code starttls}, {@code tls} or {@code ssl} ({@code default.smtp.connectionSecurity},
 *        0 to 3)
 * @param username the mail server's username, empty for none ({@code default.smtp.username})
 * @param hasPassword whether a password is stored ({@code default.smtp.password}); a save ignores it
 * @param sender the From address ({@code default.smtp.sender})
 * @param clientId Microsoft 365's client ID ({@code default.smtp.clientId})
 * @param hasClientSecret whether Microsoft 365's client secret is stored ({@code default.smtp.clientSecret}); a save
 *        ignores it
 * @param clientTenant Microsoft 365's tenant ({@code default.smtp.clientTenant})
 * @param setUp whether outgoing email is set up, in {@code OutgoingEmail.isSetUp()}'s terms; a save ignores it
 * @param sentFolderId the folder a copy of each email sent is kept in ({@code default.smtp.save.folderId}); null for
 *        none (issue #373)
 * @param sentFolder that folder as it is now, through {@link SentEmailCopies}; null for none; a save ignores it
 * @param sentFoldering the subfolders copies are filed into, {@code none}, {@code year}, {@code month} or {@code day}
 *        ({@code default.smtp.save.foldering}, 0 to 3); a save's null or blank keeps the stored one
 */
public record EmailSettings(String kind, String host, int port, String security, String username,
		boolean hasPassword, String sender, String clientId, boolean hasClientSecret, String clientTenant,
		boolean setUp, Long sentFolderId, SentEmailFolder sentFolder, String sentFoldering) {

	/**
	 * The page's mail server and From address alone: a save of it keeps no copy of sent email and leaves the
	 * subfolders as stored
	 */
	public EmailSettings(String kind, String host, int port, String security, String username, boolean hasPassword,
			String sender, String clientId, boolean hasClientSecret, String clientTenant, boolean setUp) {
		this(kind, host, port, security, username, hasPassword, sender, clientId, hasClientSecret, clientTenant, setUp,
				null, null, null);
	}
}
