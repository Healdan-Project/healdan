// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api.admin;

import java.util.List;

import com.logicaldoc.healdan.admin.settings.FirmSettings;

/**
 * The Settings routes' bodies and answers, as {@code openapi-admin.yaml}'s Settings schemas give them. Passwords and
 * Sessions, Documents, Email and Indexing answer {@code healdan-core}'s own records ({@code AccessSettings},
 * {@code DocumentSettings}, {@code EmailSettings}, {@code TestEmailResult}, {@code IndexingSettings}), whose members
 * are the contract's; Firm adds what its menu and its warning need. A body's members are each null when they weren't
 * sent, so a route can say which are missing. The mail server's password and Microsoft 365's client secret are in no
 * answer, and in no {@code toString()} of {@link EmailBody}, the one body that carries them.
 */
public final class SettingsView {

	private SettingsView() {
	}

	/**
	 * {@code FirmSettings}: Settings &gt; Firm as stored, with the Class options the default Class is one of, and the
	 * matter numbers two clients share, which refuse firm-wide numbering, for the page to say before Save.
	 */
	public record FirmView(String matterLabel, String matterLabelPlural, String numbering, String defaultClass,
			long nextDocumentNumber, int recentDays, List<String> classOptions, List<String> numberingClashes) {

		static FirmView of(FirmSettings firm, List<String> classOptions, List<String> numberingClashes) {
			return new FirmView(firm.matterLabel(), firm.matterLabelPlural(), firm.numbering(), firm.defaultClass(),
					firm.nextDocumentNumber(), firm.recentDays(), classOptions, numberingClashes);
		}
	}

	/**
	 * {@code FirmSettingsChange}: Firm's Save. The next doc # isn't in it: Raise... changes it.
	 */
	public record FirmBody(String matterLabel, String matterLabelPlural, String numbering, String defaultClass,
			Integer recentDays) {
	}

	/**
	 * {@code NextDocumentNumberRaise}: Raise...'s number, the one the next document gets.
	 */
	public record RaiseBody(Long to) {
	}

	/**
	 * {@code NextDocumentNumber}: the number the next document gets.
	 */
	public record NextDocumentNumber(long nextDocumentNumber) {
	}

	/**
	 * {@code AccessSettingsChange}: Passwords and Sessions' Save, without {@code checkAtSignIn}, which the page only
	 * shows.
	 */
	public record AccessBody(Integer minLength, Boolean upper, Boolean lower, Boolean digit, Boolean symbol,
			Integer expireDays, Boolean refuseUsedBefore, Boolean offerForgot, Integer idleMinutes,
			Integer deviceIdleDays, Integer deviceMaxDays, Integer recheckMinutes, List<String> apiOrigins) {
	}

	/**
	 * {@code DocumentSettings}: Documents' Save, the page's every member.
	 */
	public record DocumentBody(Integer largestFileMb, List<String> refusedTypes, Integer previewLargestMb,
			Integer copyMaxDocuments, Integer zipMaxDocuments, Long zipMaxBytes, Integer removedDays) {
	}

	/**
	 * {@code IndexingSettingsChange}: Indexing's Save, without {@code threadsNeedRestart}, which the page only shows.
	 * Every member is needed: the patterns left out aren't none.
	 */
	public record IndexingBody(String includes, String excludes, String unreadable, Integer timeoutSeconds,
			Integer maxTextCharacters, Integer threads) {
	}

	/**
	 * {@code EmailSettingsChange}: Email's Save, with the mail server's password and Microsoft 365's client secret
	 * beside the page's members, each write-only: left out, null or empty keeps the one stored, and neither is in
	 * {@link #toString()}. The text members left out are empty; {@code sentFolderId} is needed, as any number is, 0
	 * keeping no copy of sent email, and {@code sentFoldering} left out keeps the stored one.
	 */
	public record EmailBody(String kind, String host, Integer port, String security, String username,
			String password, String sender, String clientId, String clientSecret, String clientTenant,
			Long sentFolderId, String sentFoldering) {

		@Override
		public String toString() {
			// Never a secret: only whether one was sent
			return ("EmailBody[kind=%s, host=%s, port=%s, security=%s, username=%s, password=%s, sender=%s, "
					+ "clientId=%s, clientSecret=%s, clientTenant=%s, sentFolderId=%s, sentFoldering=%s]").formatted(
							kind, host, port, security, username, given(password), sender, clientId,
							given(clientSecret), clientTenant, sentFolderId, sentFoldering);
		}

		private static String given(String secret) {
			return secret == null || secret.isEmpty() ? "none" : "given";
		}
	}
}
