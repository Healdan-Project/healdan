// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api.admin;

import static com.logicaldoc.healdan.api.admin.ListOrder.date;

import java.util.Date;
import java.util.List;

import com.logicaldoc.healdan.admin.signin.CheckResult;
import com.logicaldoc.healdan.admin.signin.LinkedRow;
import com.logicaldoc.healdan.admin.signin.ProviderDetail;
import com.logicaldoc.healdan.admin.signin.ProviderRow;
import com.logicaldoc.healdan.admin.signin.SignInOptions;
import com.logicaldoc.healdan.admin.signin.UnlinkResult;

/**
 * The Sign-In routes' bodies and answers, as {@code openapi-admin.yaml}'s Sign-In schemas give them, made from
 * {@code SignInAdministration}'s read models. A client secret is in no answer, only whether one is stored
 * ({@code hasSecret}), and in no {@code toString()} of a body that carries one ({@link ProviderBody}); a temporary
 * password is only in {@link UnlinkedPerson}, when it wasn't emailed, and not in its {@code toString()}.
 */
public final class SignInView {

	private SignInView() {
	}

	/**
	 * {@code SignInProviderRow}: a provider, as the Sign-In list shows it.
	 */
	public record ProviderRowView(String id, String preset, String label, boolean enabled, boolean hasSecret,
			int linked, Date checked, Boolean checkedOk) {

		static ProviderRowView of(ProviderRow row) {
			return new ProviderRowView(row.id(), row.preset(), row.label(), row.enabled(), row.hasSecret(),
					row.linked(), date(row.checked()), row.checkedOk());
		}
	}

	/**
	 * {@code SignInOptions}: the two small forms below the list.
	 */
	public record OptionsView(String passwordLabel, boolean adminAlert, List<String> recipients) {

		static OptionsView of(SignInOptions options) {
			return new OptionsView(options.passwordLabel(), options.adminAlert(), options.recipients());
		}
	}

	/**
	 * {@code SignInScreen}: the Sign-In screen: the providers in their buttons' order, the options, and whether
	 * outgoing email is set up, for the alert's form.
	 */
	public record Overview(List<ProviderRowView> providers, OptionsView options, boolean outgoingEmail) {
	}

	/**
	 * {@code SignInGroupMapRow}: a row of a provider's group map, as its page shows it.
	 */
	public record MapRowView(String value, long groupId, String groupName, boolean deleted) {

		static MapRowView of(ProviderDetail.MapRow row) {
			return new MapRowView(row.value(), row.groupId(), row.groupName(), row.deleted());
		}
	}

	/**
	 * {@code SignInProvider}: a provider's page, which says whether a client secret is stored, never the secret.
	 */
	public record ProviderView(String id, String preset, String label, boolean enabled, String issuer,
			String clientId, boolean hasSecret, String identityClaim, String usernameClaim, String emailClaim,
			String groupsClaim, boolean linkByEmail, List<MapRowView> groups, int linked, Date checked,
			Boolean checkedOk, String redirect, boolean redirectGuessed, boolean httpAllowed) {

		static ProviderView of(ProviderDetail p) {
			return new ProviderView(p.id(), p.preset(), p.label(), p.enabled(), p.issuer(), p.clientId(),
					p.hasSecret(), p.identityClaim(), p.usernameClaim(), p.emailClaim(), p.groupsClaim(),
					p.linkByEmail(), p.groups().stream().map(MapRowView::of).toList(), p.linked(), date(p.checked()),
					p.checkedOk(), p.redirect(), p.redirectGuessed(), p.httpAllowed());
		}
	}

	/**
	 * {@code SignInCheck}: what Check found.
	 */
	public record CheckView(boolean ok, List<String> problems, Date checked) {

		static CheckView of(CheckResult result) {
			return new CheckView(result.ok(), result.problems(), date(result.checked()));
		}
	}

	/**
	 * {@code LinkedPerson}: a person linked to a provider, as its Linked People tab shows them.
	 */
	public record LinkedView(long userId, String username, String name, String how, Date linked, Date lastSignIn) {

		static LinkedView of(LinkedRow row) {
			return new LinkedView(row.userId(), row.username(), row.name(), row.how(), date(row.linked()),
					date(row.lastSignIn()));
		}
	}

	/**
	 * {@code UnlinkedPerson}: a person unlinked from their provider, with their temporary password when it wasn't
	 * emailed, which is in no {@link #toString()}.
	 */
	public record UnlinkedPerson(long userId, String username, String name, String temporaryPassword) {

		static UnlinkedPerson of(UnlinkResult result) {
			return new UnlinkedPerson(result.userId(), result.username(), result.name(), result.temporaryPassword());
		}

		@Override
		public String toString() {
			// Never the password
			return "UnlinkedPerson[userId=%d, username=%s, name=%s, emailed=%b]".formatted(userId, username, name,
					temporaryPassword == null);
		}
	}

	/**
	 * {@code UnlinkedEveryone}: each person Unlink Everyone unlinked.
	 */
	public record UnlinkedEveryone(List<UnlinkedPerson> unlinked) {
	}

	/**
	 * {@code NewSignInProvider}: Add Provider's kind and id.
	 */
	public record NewProvider(String id, String preset) {
	}

	/**
	 * A row of {@link ProviderBody}'s group map, {@code SignInGroupMapEntry}: each member null when it wasn't sent.
	 */
	public record MapEntry(String value, Long groupId) {
	}

	/**
	 * {@code SignInProviderChange}: a provider's page as Save sends it, each member null when it wasn't sent. The
	 * client secret is write-only: null or blank keeps the one stored, and it's in no {@link #toString()}.
	 */
	public record ProviderBody(String preset, String label, Boolean enabled, String issuer, String clientId,
			String secret, String identityClaim, String usernameClaim, String emailClaim, String groupsClaim,
			Boolean linkByEmail, List<MapEntry> groups, Boolean newKey, Boolean adding) {

		@Override
		public String toString() {
			// Never the secret
			return "ProviderBody[preset=%s, label=%s, enabled=%s, issuer=%s, clientId=%s, secret=%s, identityClaim=%s, "
					+ "usernameClaim=%s, emailClaim=%s, groupsClaim=%s, linkByEmail=%s, groups=%s, newKey=%s, "
					+ "adding=%s]"
					.formatted(preset, label, enabled, issuer, clientId,
							secret == null || secret.isBlank() ? "none" : "given", identityClaim, usernameClaim,
							emailClaim, groupsClaim, linkByEmail, groups, newKey, adding);
		}
	}

	/**
	 * {@code SignInOptionsChange}: the options as their Save sends them, each member null when it wasn't sent.
	 */
	public record OptionsBody(String passwordLabel, Boolean adminAlert, List<String> recipients) {
	}

	/**
	 * {@code SignInOrder}: the providers' ids in their buttons' new order, null when it wasn't sent.
	 */
	public record OrderBody(List<String> ids) {
	}

	/**
	 * {@code SignInProviderEnabled}: Turn On or Turn Off, null when it wasn't sent.
	 */
	public record EnabledBody(Boolean enabled) {
	}
}
