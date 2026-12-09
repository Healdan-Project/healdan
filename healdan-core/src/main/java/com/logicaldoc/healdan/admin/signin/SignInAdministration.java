// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.signin;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.stream.Collectors;

import javax.sql.DataSource;

import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.logicaldoc.core.PersistenceException;
import com.logicaldoc.core.security.user.GroupDAO;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.core.security.user.UserDAO;
import com.logicaldoc.healdan.HealdanRuleException;
import com.logicaldoc.healdan.admin.AdminArea;
import com.logicaldoc.healdan.admin.AdminEvent;
import com.logicaldoc.healdan.admin.AdminEvent.Change;
import com.logicaldoc.healdan.admin.AdminEvents;
import com.logicaldoc.healdan.admin.GroupNames;
import com.logicaldoc.healdan.admin.Page;
import com.logicaldoc.healdan.admin.PersonNames;
import com.logicaldoc.healdan.listing.ListingSql;
import com.logicaldoc.healdan.setting.HealdanSettings;
import com.logicaldoc.healdan.signin.GroupMapping;
import com.logicaldoc.healdan.signin.Preset;
import com.logicaldoc.healdan.signin.ProviderClient;
import com.logicaldoc.healdan.signin.SignInAdmin;
import com.logicaldoc.healdan.signin.SignInAdmin.UnlinkedAccount;
import com.logicaldoc.healdan.signin.SignInIdentityDAO;
import com.logicaldoc.healdan.signin.SignInProvider;
import com.logicaldoc.healdan.signin.SignInProviders;
import com.logicaldoc.healdan.util.StorableText;
import com.logicaldoc.healdan.util.Transactions;
import com.logicaldoc.healdan.util.Transactions.Work;
import com.logicaldoc.util.spring.Context;

/**
 * The Admin app's Sign-In screens (Admin app Stage 2 spec sections 7.1, 7.2 and 8): the providers, their pages, the
 * options below the list, Check, and unlinking people.
 * <p>
 * It adds no rule. Every change is made by the class that already owns it, as the Classic Interface's Sign-In tab
 * makes it ({@code HealdanSettingsServiceImpl}): {@link SignInProviders} for the providers, their group maps and the
 * options, {@link SignInAdmin} for unlinking, {@link ProviderClient#check} for Check. Their refusals and messages are
 * this class's, so the two screens can't disagree while both exist. Who may call it is the route's to check.
 * <p>
 * Each change writes one row of the administration record ({@link AdminEvents}) in area {@link AdminArea#SIGN_IN}: in
 * the change's transaction, which a change of the providers' settings runs under {@link SignInProviders}' lock; or,
 * for an unlink, which {@link SignInAdmin} commits itself, straight after it ({@link AdminEvents#recordAfter}). A
 * provider's rows name it by its id ({@link #TARGET_KIND}, the id as the target's name), as the Activity tab finds
 * them, and an unlink's carry the person's user id as the target's id, as the person's Activity tab finds them; the
 * options and the order are {@link #OPTIONS_KIND}'s. A client secret is recorded only as changed
 * ({@link Change#secret()}), and is in no answer: a provider's page says whether one is stored.
 * <p>
 * The last Check is kept per provider in {@code hd_setting}, as {@code signin.<id>.checked} (its time, ISO-8601) and
 * {@code signin.<id>.checked.ok} ({@link SignInProviders#checkedKey}); only Check writes them. A save that changes the
 * issuer, the client id or the secret deletes them, as they were for other values: {@link SignInProviders#save} does,
 * so that a save on the Classic Interface's Sign-In tab does too. Removing the provider removes them with its other
 * settings.
 * <p>
 * A provider's page and its Check take a {@link RedirectBase}, the route's from its request, so the redirect address
 * they show and send is the sign-in pages', or a guess that says it is one, as on the Sign-In tab.
 */
@Service
public class SignInAdministration {

	/** The administration record's target kind of a provider's rows, whose target name is the provider's id */
	public static final String TARGET_KIND = "sign-in-provider";

	/** The administration record's target kind of the options' and the order's rows, which have no target name */
	public static final String OPTIONS_KIND = "sign-in";

	/** Check's first problem when Healdan has no public address the sign-in pages can use (ruling R5) */
	public static final String NO_PUBLIC_ADDRESS = "Healdan doesn't know its own address, so nobody can sign in "
			+ "through a provider yet. Set LOGICALDOC_PUBLIC_URL to the server's https:// address, such as "
			+ "https://healdan.example/, and restart Healdan. Until then, the redirect address is only a guess, from "
			+ "the address you're using.";

	static final String NO_PROVIDER = "That provider doesn't exist.";

	static final String MISSING = "The provider is missing.";

	/** A stored provider's page saved after the provider was removed, in the Sign-In tab's words */
	static final String REMOVED = "That provider doesn't exist. Someone may have removed it meanwhile.";

	/**
	 * The people linked to a provider, as {@code SignInIdentityDAO.findLinked} and {@code countLinked} find them: the
	 * links in use, of accounts that aren't deleted
	 */
	private static final String LINKED_FROM = " from hd_signin_identity i join ld_user u on u.ld_id = i.hd_userid"
			+ " where i.hd_provider = :provider and i.hd_unlinked is null and i.ld_deleted = 0 and u.ld_deleted = 0";

	/** A person's name as CE's {@code User.getFullName()} gives it, but empty where it gives the username */
	private static final String FULL_NAME = "concat_ws(' ', u.ld_firstname, u.ld_name)";

	/**
	 * Add Provider's id, refused as {@link SignInProviders#checkNewId} refuses it, in its words, with why: so that the
	 * route can say which, as {@code SignInProviders} gives a reserved and a taken id one message.
	 */
	public static final class IdRefused extends HealdanRuleException {

		private static final long serialVersionUID = 1L;

		/** Why an id was refused */
		public enum Reason {
			/** Not an id: {@link SignInProviders#ID} doesn't match it */
			INVALID,
			/** One of {@link SignInProviders#RESERVED_IDS} */
			RESERVED,
			/** A provider has it, or settings are under it */
			TAKEN
		}

		private final Reason reason;

		IdRefused(Reason reason, HealdanRuleException refusal) {
			super(refusal.getMessage(), refusal);
			this.reason = reason;
		}

		/**
		 * @return why the id was refused
		 */
		public Reason reason() {
			return reason;
		}
	}

	/**
	 * A change refused because people are linked to the provider: removing it, or changing its identity claim or its
	 * issuer, as {@link SignInProviders#remove} and {@link SignInProviders#save} refuse them (the latter's
	 * {@link SignInProviders.LinkedChange}), in their words.
	 */
	public static final class ProviderLinked extends HealdanRuleException {

		private static final long serialVersionUID = 1L;

		ProviderLinked(HealdanRuleException refusal) {
			super(refusal.getMessage(), refusal);
		}
	}

	/**
	 * An unlink refused because the account isn't linked to a provider, as {@link SignInAdmin#unlink} refuses it, in
	 * its words.
	 */
	public static final class NotLinked extends HealdanRuleException {

		private static final long serialVersionUID = 1L;

		NotLinked(HealdanRuleException refusal) {
			super(refusal.getMessage(), refusal);
		}
	}

	private final SignInProviders providers;

	private final SignInAdmin admin;

	private final ProviderClient client;

	private final SignInIdentityDAO identities;

	private final AdminEvents events;

	private final HealdanSettings settings;

	private final TransactionTemplate transactions;

	@Autowired
	public SignInAdministration(SignInProviders providers, SignInAdmin admin, ProviderClient client,
			SignInIdentityDAO identities, AdminEvents events, HealdanSettings settings,
			PlatformTransactionManager transactionManager) {
		this.providers = providers;
		this.admin = admin;
		this.client = client;
		this.identities = identities;
		this.events = events;
		this.settings = settings;
		this.transactions = new TransactionTemplate(transactionManager);
	}

	/**
	 * @return the bean in the application context
	 */
	public static SignInAdministration get() {
		return Context.get(SignInAdministration.class);
	}

	/**
	 * @return every provider, in the order of their buttons, with how many people each links and its last Check
	 * @throws PersistenceException error at data layer
	 */
	public List<ProviderRow> providers() throws PersistenceException {
		List<ProviderRow> rows = new ArrayList<>();
		for (SignInProvider p : providers.all()) {
			LastCheck last = lastCheck(p.id());
			rows.add(new ProviderRow(p.id(), p.preset().key(), p.label(), p.enabled(), p.hasSecret(),
					identities.countLinked(p.id()), last.checked(), last.ok()));
		}
		return rows;
	}

	/**
	 * @return the options below the providers
	 */
	public SignInOptions options() {
		return new SignInOptions(providers.passwordLabel(), providers.adminAlert(), providers.adminAlertRecipients());
	}

	/**
	 * Saves the options below the providers, all or none, as {@link SignInProviders#saveOptions} does. An edit that
	 * changes nothing isn't recorded.
	 *
	 * @param options the options
	 * @param actor who saves them
	 * @throws PersistenceException error at data layer
	 * @throws HealdanRuleException as {@link SignInProviders#saveOptions} refuses, or a recipient holds characters
	 *         Healdan can't keep
	 */
	public void saveOptions(SignInOptions options, User actor) throws PersistenceException {
		Objects.requireNonNull(actor, "actor");
		if (options == null)
			throw new HealdanRuleException("The options are missing.");
		for (String recipient : options.recipients() == null ? List.<String>of() : options.recipients())
			if (recipient != null && !StorableText.holds(recipient))
				throw new HealdanRuleException("A recipient can't contain %s.".formatted(StorableText.CANT_KEEP));
		synchronized (providers) {
			inTransaction(() -> {
				SignInOptions before = options();
				providers.saveOptions(options.passwordLabel(), options.adminAlert(), options.recipients());
				SignInOptions after = options();
				Map<String, Change> changes = new LinkedHashMap<>();
				changed(changes, "passwordLabel", before.passwordLabel(), after.passwordLabel());
				changed(changes, "adminAlert", String.valueOf(before.adminAlert()), String.valueOf(after.adminAlert()));
				changed(changes, "recipients", String.join(", ", before.recipients()),
						String.join(", ", after.recipients()));
				if (!changes.isEmpty())
					events.record(new AdminEvent(AdminArea.SIGN_IN, "sign-in.options-changed", OPTIONS_KIND, null, null,
							changes), actor);
				return null;
			});
		}
	}

	/**
	 * Puts the providers' buttons in a new order, as {@link SignInProviders#reorder} does. An order that changes
	 * nothing isn't recorded.
	 *
	 * @param ids the providers' ids in the new order
	 * @param actor who reorders them
	 * @throws PersistenceException error at data layer
	 * @throws HealdanRuleException as {@link SignInProviders#reorder} refuses: an unknown or repeated id
	 */
	public void reorder(List<String> ids, User actor) throws PersistenceException {
		Objects.requireNonNull(actor, "actor");
		synchronized (providers) {
			inTransaction(() -> {
				String before = order();
				providers.reorder(ids);
				String after = order();
				if (!before.equals(after))
					events.record(new AdminEvent(AdminArea.SIGN_IN, "sign-in.order-changed", OPTIONS_KIND, null, null,
							Map.of("order", new Change(before, after))), actor);
				return null;
			});
		}
	}

	/**
	 * Add Provider's first step: a new provider's page, filled from its kind's preset and off, under an id no provider,
	 * setting or page uses ({@link SignInProviders#checkNewId}). Nothing is stored or recorded until it's saved
	 * ({@link #save}) with what it needs.
	 *
	 * @param id the id, which is in the redirect address and can't change afterwards
	 * @param preset the kind's key, {@code entra}, {@code authentik} or {@code other}; anything else is Other
	 * @param base where the redirect address starts, for the request
	 * @param actor who adds it
	 * @return the new provider's page
	 * @throws IdRefused as {@link SignInProviders#checkNewId} refuses: not an id, or one already used
	 */
	public ProviderDetail create(String id, String preset, RedirectBase base, User actor)
			throws HealdanRuleException {
		Objects.requireNonNull(base, "base");
		Objects.requireNonNull(actor, "actor");
		checkNewId(id);
		SignInProvider p = SignInProvider.fromPreset(id, Preset.of(preset));
		return new ProviderDetail(p.id(), p.preset().key(), p.label(), false, p.issuer(), p.clientId(), false,
				p.identityClaim(), p.usernameClaim(), p.emailClaim(), p.groupsClaim(), p.linkByEmail(), List.of(), 0,
				null, null, redirect(base, id), !base.usable(), SignInProviders.httpAllowed());
	}

	/**
	 * @param id a provider's id, possibly null
	 * @param base where the redirect address starts, for the request
	 * @return its page, which says whether a client secret is stored, never the secret; null if there is no such
	 *         provider
	 * @throws PersistenceException error at data layer
	 */
	public ProviderDetail provider(String id, RedirectBase base) throws PersistenceException {
		Objects.requireNonNull(base, "base");
		Optional<SignInProvider> found = providers.find(id);
		if (found.isEmpty())
			return null;
		SignInProvider p = found.get();
		List<GroupMapping> map = providers.groups(id);
		Map<Long, String> names = groupNames(map);
		List<ProviderDetail.MapRow> rows = new ArrayList<>();
		for (GroupMapping row : map)
			rows.add(new ProviderDetail.MapRow(row.value(), row.groupId(), names.get(row.groupId()),
					isDeleted(row.groupId())));
		LastCheck last = lastCheck(id);
		return new ProviderDetail(p.id(), p.preset().key(), p.label(), p.enabled(), p.issuer(), p.clientId(),
				p.hasSecret(), p.identityClaim(), p.usernameClaim(), p.emailClaim(), p.groupsClaim(), p.linkByEmail(),
				rows, identities.countLinked(id), last.checked(), last.ok(), redirect(base, id), !base.usable(),
				SignInProviders.httpAllowed());
	}

	/**
	 * Saves a provider's page, adding the provider or changing it, whichever its id needs, as
	 * {@link #save(String, ProviderDraft, Boolean, boolean, RedirectBase, User)} does with no intent
	 *
	 * @param id the provider's id
	 * @param draft the page; its secret null or blank keeps the one stored
	 * @param newKey whether the administrator confirmed making a new key for the new secret
	 * @param base where the redirect address starts, for the request
	 * @param actor who saves it
	 * @return the provider's page as saved
	 * @throws PersistenceException error at data layer
	 * @throws HealdanRuleException as the other {@code save} refuses
	 */
	public ProviderDetail save(String id, ProviderDraft draft, boolean newKey, RedirectBase base, User actor)
			throws PersistenceException {
		return save(id, draft, null, newKey, base, actor);
	}

	/**
	 * Saves a provider's page, adding the provider if no provider has the id ({@link SignInProviders#checkNewId}),
	 * with its group map, in one transaction, as the Sign-In tab's Save does: every value is checked before any is
	 * written, and a refusal changes nothing. A row of the map whose Healdan group was deleted, and which the stored
	 * map holds, is dropped; any other row naming no group is refused. A save that adds records every field it set; an
	 * edit records only what changed, and one that changes nothing isn't recorded. An edit that changes the issuer, the
	 * client id or the secret loses the last Check, which was of other values ({@link SignInProviders#save} deletes it).
	 *
	 * @param id the provider's id
	 * @param draft the page; its secret null or blank keeps the one stored
	 * @param adding true for a new provider's page, whose first save refuses an id a provider has meanwhile (an
	 *        {@link IdRefused}, {@code TAKEN}) rather than change that provider; false for a stored provider's page,
	 *        whose save refuses a provider removed meanwhile rather than add it again; null for either
	 * @param newKey whether the administrator confirmed making a new key for the new secret, should Healdan's secret
	 *        key file be missing while stored values are sealed with it
	 * @param base where the redirect address starts, for the request
	 * @param actor who saves it
	 * @return the provider's page as saved
	 * @throws PersistenceException error at data layer
	 * @throws HealdanRuleException as {@link SignInProviders#checkNewId} (an {@link IdRefused}),
	 *         {@link SignInProviders#checkGroups} and {@link SignInProviders#save} refuse; a {@link ProviderLinked} if
	 *         the identity claim or the issuer would change while people are linked; a
	 *         {@link SignInProviders.SecretKeyMissing} if a new secret can't be sealed without a new key, which
	 *         {@code newKey} gives
	 */
	public ProviderDetail save(String id, ProviderDraft draft, Boolean adding, boolean newKey, RedirectBase base,
			User actor) throws PersistenceException {
		Objects.requireNonNull(base, "base");
		Objects.requireNonNull(actor, "actor");
		if (draft == null)
			throw new HealdanRuleException(MISSING);
		// One lock with SignInProviders' own, held to the commit, so that two administrators adding one id can't both
		// pass the check, and a remove can't come between this save and its record, or its answer
		synchronized (providers) {
			try {
				inTransaction(() -> {
					Optional<SignInProvider> before = providers.find(id);
					if (before.isEmpty()) {
						if (Boolean.FALSE.equals(adding))
							throw new HealdanRuleException(REMOVED);
						checkNewId(id);
					} else if (Boolean.TRUE.equals(adding)) {
						// Taken meanwhile: refused as Add Provider refuses it
						checkNewId(id);
					}
					List<GroupMapping> mapBefore = before.isPresent() ? providers.groups(id) : List.of();
					// Checked first, so that a refused map doesn't leave the provider saved without it
					List<GroupMapping> map = providers.checkGroups(withoutDeleted(draft.groups(), mapBefore));
					Preset preset = before.map(SignInProvider::preset).orElse(Preset.of(draft.preset()));
					SignInProvider p = new SignInProvider(id, preset, draft.label(), draft.enabled(), draft.issuer(),
							draft.clientId(), false, draft.identityClaim(), draft.usernameClaim(), draft.emailClaim(),
							draft.groupsClaim(), draft.linkByEmail());
					try {
						providers.save(p, draft.secret(), newKey, map);
					} catch (SignInProviders.LinkedChange e) {
						// After every value's own check, as on the Sign-In tab
						throw new ProviderLinked(e);
					}

					SignInProvider after = providers.find(id).orElseThrow();
					Map<String, Change> changes = changes(before.orElse(null), after, mapBefore, providers.groups(id));
					if (StringUtils.isNotBlank(draft.secret()))
						changes.put("clientSecret", Change.secret());
					if (before.isEmpty() || !changes.isEmpty())
						events.record(new AdminEvent(AdminArea.SIGN_IN,
								before.isEmpty() ? "sign-in-provider.added" : "sign-in-provider.changed", TARGET_KIND,
								null, id, changes), actor);
					return null;
				});
			} finally {
				// The next sign-in fetches the discovery document again, for the provider as it now is
				client.forget(id);
			}
			// Under the lock, which a remove takes too, so the provider just saved is there to read
			return provider(id, base);
		}
	}

	/**
	 * Turn On and Turn Off: changes whether people can sign in through a provider, and nothing else. The provider is
	 * read as stored, under {@link SignInProviders}' lock. Turn On saves it with only {@code enabled} changed, through
	 * {@link SignInProviders#save(SignInProvider, String, boolean)}, which checks every stored value again as the
	 * page's Save would, and keeps the secret, so the last Check stays. Turn Off always works: it writes the
	 * {@code enabled} setting alone ({@link SignInProviders#turnOff}), checking nothing. So a page read before another
	 * administrator's change can't undo it. Recorded as a save that changed only {@code enabled} is; one that changes
	 * nothing isn't.
	 *
	 * @param id the provider's id
	 * @param enabled whether people can sign in through it
	 * @param base where the redirect address starts, for the request
	 * @param actor who turns it on or off
	 * @return the provider's page as saved
	 * @throws PersistenceException error at data layer
	 * @throws HealdanRuleException if there is no such provider, in the words a save of a removed provider's page
	 *         gives, or, turning it on, as {@link SignInProviders#save} refuses a stored value that no longer passes
	 *         its rule, such as a plain {@code http://} issuer the server no longer takes
	 */
	public ProviderDetail setEnabled(String id, boolean enabled, RedirectBase base, User actor)
			throws PersistenceException {
		Objects.requireNonNull(base, "base");
		Objects.requireNonNull(actor, "actor");
		// The save's lock, held to the commit, so the provider read is the one saved, and a remove can't come between
		synchronized (providers) {
			try {
				inTransaction(() -> {
					SignInProvider before = providers.find(id).orElseThrow(() -> new HealdanRuleException(REMOVED));
					if (before.enabled() == enabled)
						return null;
					if (enabled)
						// No secret typed: the stored one is kept, and with it the last Check
						providers.save(new SignInProvider(before.id(), before.preset(), before.label(), true,
								before.issuer(), before.clientId(), before.hasSecret(), before.identityClaim(),
								before.usernameClaim(), before.emailClaim(), before.groupsClaim(),
								before.linkByEmail()), null, false);
					else
						// Turn Off always works: its setting alone, with no value checked again
						providers.turnOff(id);
					SignInProvider after = providers.find(id).orElseThrow();
					Map<String, Change> changes = new LinkedHashMap<>();
					changed(changes, "enabled", String.valueOf(before.enabled()), String.valueOf(after.enabled()));
					if (!changes.isEmpty())
						events.record(new AdminEvent(AdminArea.SIGN_IN, "sign-in-provider.changed", TARGET_KIND, null,
								id, changes), actor);
					return null;
				});
			} finally {
				// As a save does: the next sign-in fetches the discovery document again
				client.forget(id);
			}
			// Under the lock, which a remove takes too, so the provider just saved is there to read
			return provider(id, base);
		}
	}

	/**
	 * Removes a provider nobody is linked to, as {@link SignInProviders#remove} does: its settings, its last Check
	 * among them, and its group map go.
	 *
	 * @param id the provider's id
	 * @param actor who removes it
	 * @throws PersistenceException error at data layer
	 * @throws HealdanRuleException as {@link SignInProviders#remove} refuses: no such provider, or, a
	 *         {@link ProviderLinked}, people are linked
	 */
	public void remove(String id, User actor) throws PersistenceException {
		Objects.requireNonNull(actor, "actor");
		synchronized (providers) {
			try {
				inTransaction(() -> {
					boolean exists = providers.find(id).isPresent();
					try {
						providers.remove(id);
					} catch (HealdanRuleException e) {
						// Under the lock, a provider that exists is refused only while people are linked to it
						throw exists ? new ProviderLinked(e) : e;
					}
					events.record(new AdminEvent(AdminArea.SIGN_IN, "sign-in-provider.removed", TARGET_KIND, null, id,
							null), actor);
					return null;
				});
			} finally {
				client.forget(id);
			}
		}
	}

	/**
	 * Check: asks the provider, with the saved values, whether a sign-in through it would work
	 * ({@link ProviderClient#check}), with the redirect address the sign-in pages send, and keeps when it ran and
	 * whether it found a problem, for the list. With no address Healdan can use it says so first, and doesn't test the
	 * client secret, as the Sign-In tab's Check does. A save of the issuer, the client id or the secret while it ran
	 * leaves its answer kept nowhere and unrecorded, as it was of the values that save replaced.
	 *
	 * @param id the provider's id
	 * @param base where the redirect address starts, for the request
	 * @param actor who checks it
	 * @return what it found
	 * @throws PersistenceException error at data layer
	 * @throws HealdanRuleException if there is no such provider
	 */
	public CheckResult check(String id, RedirectBase base, User actor) throws PersistenceException {
		Objects.requireNonNull(base, "base");
		Objects.requireNonNull(actor, "actor");
		// Read before the provider, so that a secret typed in between counts as a change below
		String sealed = settings.get(SignInProviders.secretKey(id));
		SignInProvider p = providers.find(id).orElseThrow(() -> new HealdanRuleException(NO_PROVIDER));
		List<String> problems = new ArrayList<>();
		if (!base.usable())
			problems.add(NO_PUBLIC_ADDRESS);
		// Over the network, outside the lock and any transaction
		problems.addAll(client.check(p, SignInProviders.callback(base.base(), id), base.usable()).problems());
		boolean ok = problems.isEmpty();
		Instant checked = Instant.now().truncatedTo(ChronoUnit.MILLIS);

		synchronized (providers) {
			// Removed meanwhile: kept nowhere, as its settings would make its id one that can't be added again
			Optional<SignInProvider> now = providers.find(id);
			if (now.isEmpty())
				throw new HealdanRuleException(NO_PROVIDER);
			// Saved meanwhile with another issuer, client id or secret, which that save's Check is still to check
			if (!Objects.equals(now.get().issuer(), p.issuer()) || !Objects.equals(now.get().clientId(), p.clientId())
					|| !Objects.equals(settings.get(SignInProviders.secretKey(id)), sealed))
				return new CheckResult(ok, problems, checked);
			inTransaction(() -> {
				String before = settings.get(SignInProviders.checkedOkKey(id));
				settings.set(SignInProviders.checkedKey(id), checked.toString());
				settings.set(SignInProviders.checkedOkKey(id), String.valueOf(ok));
				events.record(new AdminEvent(AdminArea.SIGN_IN, "sign-in-provider.checked", TARGET_KIND, null, id,
						Map.of("passed", new Change(before, String.valueOf(ok)))), actor);
				return null;
			});
		}
		return new CheckResult(ok, problems, checked);
	}

	/**
	 * The Linked People tab
	 *
	 * @param id the provider's id
	 * @param q only the people whose username or name holds it, in any case; null or blank for everyone
	 * @param offset how many to skip
	 * @param limit the most to give
	 * @return a page of the people linked to the provider, by username, as {@link SignInAdmin#linked} lists them,
	 *         read a page at a time; none for a provider that doesn't exist
	 * @throws PersistenceException error at data layer
	 */
	public Page<LinkedRow> linked(String id, String q, int offset, int limit) throws PersistenceException {
		if (id == null || !SignInProviders.ID.matcher(id).matches())
			return new Page<>(List.of(), offset, limit, 0);
		String where = LINKED_FROM;
		MapSqlParameterSource params = new MapSqlParameterSource("provider", id);
		String text = StringUtils.strip(q);
		if (StringUtils.isNotEmpty(text)) {
			where += " and (lower(u.ld_username) like :q %1$s or lower(%2$s) like :q %1$s)"
					.formatted(ListingSql.LIKE_ESCAPE, FULL_NAME);
			params.addValue("q", ListingSql.containing(text.toLowerCase(Locale.ROOT)));
		}
		NamedParameterJdbcTemplate jdbc = new NamedParameterJdbcTemplate(Context.get(DataSource.class));
		Integer total = jdbc.queryForObject("select count(*)" + where, params, Integer.class);
		params.addValue("offset", Math.max(offset, 0)).addValue("limit", Math.max(limit, 0));
		List<LinkedRow> rows = jdbc.query("select u.ld_id, u.ld_username, u.ld_firstname, u.ld_name, i.hd_how, "
				+ "i.hd_linked, i.hd_lastsignin" + where + " order by u.ld_username, i.ld_id" + ListingSql.PAGE,
				params, (rs, n) -> new LinkedRow(rs.getLong(1), rs.getString(2),
						name(rs.getString(3), rs.getString(4), rs.getString(2)), rs.getString(5),
						instant(rs.getTimestamp(6)), instant(rs.getTimestamp(7))));
		return new Page<>(rows, offset, limit, total == null ? 0 : total);
	}

	/**
	 * Unlinks one person from their provider, as {@link SignInAdmin#unlink} does: they sign in with a temporary
	 * password from now on, emailed when outgoing email is set up. Call it outside a transaction: the unlinking
	 * commits before the email goes, and it's recorded straight after.
	 *
	 * @param userId the person's user id
	 * @param actor who unlinks them
	 * @return the person, and their temporary password when it wasn't emailed
	 * @throws PersistenceException error at data layer
	 * @throws HealdanRuleException as {@link SignInAdmin#unlink} refuses: the account doesn't exist, or, a
	 *         {@link NotLinked}, it isn't linked
	 */
	public UnlinkResult unlink(long userId, User actor) throws PersistenceException {
		Objects.requireNonNull(actor, "actor");
		UnlinkedAccount done;
		try {
			done = admin.unlinkAccount(userId, actor);
		} catch (HealdanRuleException e) {
			// SignInAdmin refuses an account that exists only when it isn't linked
			throw UserDAO.get().findById(userId) != null && identities.findLinkedByUser(userId).isEmpty()
					? new NotLinked(e)
					: e;
		}
		// The account and the provider as SignInAdmin unlinked them, whatever changed before it took the lock
		User user = done.account();
		recordUnlinked(done.provider(), user, actor);
		return new UnlinkResult(userId, user.getUsername(), PersonNames.of(user), done.password());
	}

	/**
	 * Unlinks everyone linked to a provider, each as {@link #unlink} does, as {@link SignInAdmin#unlinkEveryone} does:
	 * someone who can't be unlinked is logged and left linked, and the others are unlinked all the same. Each person
	 * unlinked is recorded.
	 *
	 * @param id the provider's id
	 * @param actor who unlinks them
	 * @return one result for each person it unlinked, by username, with their temporary password when it wasn't
	 *         emailed; none for a provider that doesn't exist or has nobody linked
	 * @throws PersistenceException error at data layer
	 */
	public List<UnlinkResult> unlinkEveryone(String id, User actor) throws PersistenceException {
		Objects.requireNonNull(actor, "actor");
		if (id == null || !SignInProviders.ID.matcher(id).matches() || identities.countLinked(id) == 0)
			return List.of();
		// Exactly the accounts SignInAdmin unlinked, as it unlinked them: not those someone else unlinked meanwhile,
		// and every one it did, whoever links again before it answers
		List<UnlinkResult> results = new ArrayList<>();
		for (UnlinkedAccount done : admin.unlinkEveryone(id, actor).accounts()) {
			User user = done.account();
			recordUnlinked(done.provider(), user, actor);
			results.add(new UnlinkResult(user.getId(), user.getUsername(), PersonNames.of(user), done.password()));
		}
		return results;
	}

	/**
	 * {@link SignInProviders#checkNewId}, its refusal told apart by why
	 *
	 * @throws IdRefused as it refuses
	 */
	private void checkNewId(String id) throws IdRefused {
		try {
			providers.checkNewId(id);
		} catch (HealdanRuleException e) {
			IdRefused.Reason reason;
			if (id == null || !SignInProviders.ID.matcher(id).matches())
				reason = IdRefused.Reason.INVALID;
			else if (SignInProviders.RESERVED_IDS.contains(id))
				reason = IdRefused.Reason.RESERVED;
			else
				reason = IdRefused.Reason.TAKEN;
			throw new IdRefused(reason, e);
		}
	}

	/**
	 * Records an unlink, aimed at the provider by its id and at the person by their user id as the target's id, so
	 * that the provider's Activity tab and the person's both find it
	 */
	private void recordUnlinked(String provider, User user, User actor) {
		events.recordAfter(new AdminEvent(AdminArea.SIGN_IN, "sign-in-provider.account-unlinked", TARGET_KIND,
				user.getId(), provider, Map.of("account", new Change(PersonNames.recorded(user), null))), actor);
	}

	/** The providers' ids in the order of their buttons, as the record shows it */
	private String order() {
		return providers.all().stream().map(SignInProvider::id).collect(Collectors.joining(", "));
	}

	/**
	 * @return the draft's rows, but empty ones, as the Sign-In tab's are, and those the stored map holds whose Healdan
	 *         group was deleted; a missing list stays missing, for {@link SignInProviders#checkGroups} to refuse
	 */
	private static List<GroupMapping> withoutDeleted(List<GroupMapping> rows, List<GroupMapping> stored)
			throws PersistenceException {
		if (rows == null)
			return null;
		List<GroupMapping> kept = new ArrayList<>();
		for (GroupMapping row : rows) {
			if (row == null)
				continue;
			boolean storedRow = stored.contains(new GroupMapping(StringUtils.strip(row.value()), row.groupId()));
			if (!storedRow || !isDeleted(row.groupId()))
				kept.add(row);
		}
		return kept;
	}

	/** @return true if the group was deleted, or never was */
	private static boolean isDeleted(long groupId) throws PersistenceException {
		return GroupDAO.get().findById(groupId) == null;
	}

	/**
	 * @return each group's name, a deleted one's as it was: CE's delete adds {@code .<id>} to it
	 */
	private static Map<Long, String> groupNames(List<GroupMapping> map) {
		Map<Long, String> names = GroupNames.of(map.stream().map(GroupMapping::groupId).distinct().toList());
		names.replaceAll((groupId, name) -> StringUtils.removeEnd(name, "." + groupId));
		return names;
	}

	/** @return the map as the record shows it: each row as {@code value: Group}, in the map's order */
	private static String describe(List<GroupMapping> map) {
		if (map.isEmpty())
			return null;
		Map<Long, String> names = groupNames(map);
		return map.stream().map(row -> row.value() + ": " + names.get(row.groupId()))
				.collect(Collectors.joining("; "));
	}

	/**
	 * @param before the provider before the save; null for one it adds, whose every field is then a change
	 * @return what changed, by field, the secret aside
	 */
	private static Map<String, Change> changes(SignInProvider before, SignInProvider after,
			List<GroupMapping> mapBefore, List<GroupMapping> mapAfter) {
		Map<String, Change> changes = new LinkedHashMap<>();
		boolean adding = before == null;
		if (adding)
			changes.put("preset", new Change(null, after.preset().key()));
		changed(changes, "label", adding ? null : before.label(), after.label());
		changed(changes, "enabled", adding ? null : String.valueOf(before.enabled()), String.valueOf(after.enabled()));
		changed(changes, "issuer", adding ? null : before.issuer(), after.issuer());
		changed(changes, "clientId", adding ? null : before.clientId(), after.clientId());
		changed(changes, "identityClaim", adding ? null : before.identityClaim(), after.identityClaim());
		changed(changes, "usernameClaim", adding ? null : before.usernameClaim(), after.usernameClaim());
		changed(changes, "emailClaim", adding ? null : before.emailClaim(), after.emailClaim());
		changed(changes, "groupsClaim", adding ? null : before.groupsClaim(), after.groupsClaim());
		changed(changes, "linkByEmail", adding ? null : String.valueOf(before.linkByEmail()),
				String.valueOf(after.linkByEmail()));
		changed(changes, "groups", describe(mapBefore), describe(mapAfter));
		return changes;
	}

	private static void changed(Map<String, Change> changes, String field, String before, String after) {
		if (!Objects.equals(before, after))
			changes.put(field, new Change(before, after));
	}

	/** When the last Check ran and whether it found no problem; both null if none has */
	private record LastCheck(Instant checked, Boolean ok) {
	}

	private LastCheck lastCheck(String id) {
		String time = settings.get(SignInProviders.checkedKey(id));
		if (time == null)
			return new LastCheck(null, null);
		try {
			return new LastCheck(Instant.parse(time.strip()),
					"true".equalsIgnoreCase(settings.get(SignInProviders.checkedOkKey(id))));
		} catch (DateTimeParseException e) {
			return new LastCheck(null, null);
		}
	}

	/** @return the provider's redirect address, as the sign-in pages send it */
	private static String redirect(RedirectBase base, String id) {
		return SignInProviders.callback(base.base(), id).toString();
	}

	private static Instant instant(Timestamp time) {
		return time == null ? null : time.toInstant();
	}

	/**
	 * @return the person's name as CE's {@code User.getFullName()} gives it, stripped, or the username where that's
	 *         blank
	 */
	private static String name(String firstName, String lastName, String username) {
		String name = firstName != null && lastName != null ? firstName + " " + lastName
				: Objects.requireNonNullElse(firstName, lastName);
		return StringUtils.isBlank(name) ? username : name.strip();
	}

	/** Runs the work in a transaction, the caller's if one is open, else one of its own, committed when it returns */
	private <T> T inTransaction(Work<T> work) throws PersistenceException {
		return Transactions.run(transactions, work);
	}
}
