// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.people;

import java.io.IOException;
import java.security.NoSuchAlgorithmException;
import java.sql.SQLException;
import java.time.Instant;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Date;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeSet;
import java.util.function.Function;
import java.util.stream.Collectors;

import javax.sql.DataSource;

import org.apache.commons.lang3.StringUtils;
import org.hibernate.SessionFactory;
import org.hibernate.StaleStateException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Qualifier;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.UnexpectedRollbackException;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.logicaldoc.core.HealdanVetoException;
import com.logicaldoc.core.PersistenceException;
import com.logicaldoc.core.document.Document;
import com.logicaldoc.core.document.DocumentDAO;
import com.logicaldoc.core.document.DocumentHistory;
import com.logicaldoc.core.document.DocumentManager;
import com.logicaldoc.core.document.DocumentStatus;
import com.logicaldoc.core.security.HealdanThrottle;
import com.logicaldoc.core.security.user.Group;
import com.logicaldoc.core.security.user.GroupDAO;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.core.security.user.UserDAO;
import com.logicaldoc.core.security.user.UserEvent;
import com.logicaldoc.core.security.user.UserHistory;
import com.logicaldoc.core.security.user.UserSource;
import com.logicaldoc.healdan.HealdanConstants;
import com.logicaldoc.healdan.HealdanRuleException;
import com.logicaldoc.healdan.admin.AdminArea;
import com.logicaldoc.healdan.admin.AdminEvent;
import com.logicaldoc.healdan.admin.AdminEvent.Change;
import com.logicaldoc.healdan.admin.AdminEvents;
import com.logicaldoc.healdan.admin.FieldRefusal;
import com.logicaldoc.healdan.admin.Page;
import com.logicaldoc.healdan.admin.PersonNames;
import com.logicaldoc.healdan.admin.people.PeopleReads.Account;
import com.logicaldoc.healdan.admin.people.PeopleReads.Counter;
import com.logicaldoc.healdan.admin.people.PeopleReads.DeletedAccount;
import com.logicaldoc.healdan.admin.people.PeopleReads.OwnedMatter;
import com.logicaldoc.healdan.admin.people.PeopleReads.Throttle;
import com.logicaldoc.healdan.admin.settings.LogicalDocSettings;
import com.logicaldoc.healdan.matter.Matter;
import com.logicaldoc.healdan.matter.MatterDAO;
import com.logicaldoc.healdan.matter.MatterService;
import com.logicaldoc.healdan.rules.FilingRules;
import com.logicaldoc.healdan.signin.OutgoingEmail;
import com.logicaldoc.healdan.signin.PasswordResets;
import com.logicaldoc.healdan.signin.SignInIdentity;
import com.logicaldoc.healdan.signin.SignInIdentityDAO;
import com.logicaldoc.healdan.signin.SignInProvider;
import com.logicaldoc.healdan.signin.SignInProviders;
import com.logicaldoc.healdan.signin.TemporaryPasswords;
import com.logicaldoc.healdan.token.ApiToken;
import com.logicaldoc.healdan.token.ApiTokens;
import com.logicaldoc.healdan.token.DeviceHolds;
import com.logicaldoc.healdan.util.CacheEvictor;
import com.logicaldoc.util.spring.Context;

import jakarta.persistence.OptimisticLockException;

/**
 * The Admin app's people (Admin app spec section 8.7): the Users list and a person's page, and every change to an
 * account made there, through LogicalDOC's DAOs, so its listeners and Healdan's run as on every route.
 * <p>
 * <b>Who is a person:</b> an account of the reader's tenant, not deleted, and not a system account. A system account
 * is never changed here. A read-only account belongs only to its own group and {@code guest}.
 * <p>
 * <b>The guards:</b> the {@code admin} account is never disabled or taken out of the {@code admin} group, nobody
 * disables or takes themselves out of it, and no change made here leaves the tenant without an enabled administrator.
 * Every change that could lower their count holds {@link #ADMIN_CHANGES}, runs in a transaction of its own, counts
 * them after its write and commits before it lets go, so two administrators taking each other out at once leave one.
 * New User, Edit, Enable, Reset Password and a group's delete hold it too, so this app's stores of a person take turns,
 * none puts back groups another has just changed, and nobody is made in a group as it's deleted. Every change refuses
 * a caller whose own account, as stored, is no longer enabled ({@link #YOUR_ACCOUNT_DISABLED}), inside its lock where
 * it holds one, so an administrator disabled while their change waited its turn changes nothing.
 * <p>
 * <b>Signing out:</b> Disable and Reset Password revoke the person's device tokens in their store, through
 * {@code TokenUserListener}, and once they commit close every open session on this server that the person opened, as
 * themselves or as another account ({@link PersonSessions}); Sign Out Everywhere does both. A session is closed by its
 * id, never through the request that asks.
 * <p>
 * <b>Temporary passwords:</b> New User and Reset Password give the account a temporary password the person changes at
 * their next sign-in, made and emailed by {@link TemporaryPasswords} once the change has committed. It's in their
 * answer once, when it isn't emailed, and in no record, log line, exception or other answer.
 * <p>
 * Every change refuses anyone but an administrator first, then what isn't a person, then a form's fields
 * ({@link FieldRefusal}), then Healdan's rules, each a {@link HealdanRuleException} with its sentence. A refusal
 * changes nothing. Each change is in the administration record, in its transaction, or straight after it when it
 * isn't one; a change that changes nothing isn't made or recorded.
 */
@Service
public class UserAdministration {

	/**
	 * Every change that could lower the number of enabled administrators, and every other store of a person made here,
	 * takes it outside its transaction and holds it until it has committed
	 */
	static final Object ADMIN_CHANGES = new Object();

	/**
	 * New User holds it until it has committed, so two accounts can't take one username in two cases; it takes
	 * {@link #ADMIN_CHANGES} inside it, never the other way round
	 */
	static final Object NEW_USERNAMES = new Object();

	/** Nothing, the default of {@link #whileLocked} */
	static final Runnable NOTHING = () -> {
	};

	/**
	 * Run inside each lock's transaction, once it has written and, for a change of the enabled administrators, counted
	 * them; a test sets it to hold a change there while another tries to start
	 */
	static volatile Runnable whileLocked = NOTHING;

	public static final String ONLY_ADMINS = "Only an administrator can change people's accounts and groups.";

	public static final String YOUR_ACCOUNT_DISABLED = "Your own account has been disabled, so you can't change "
			+ "people's accounts and groups.";

	public static final String NO_PERSON = "That person doesn't exist.";

	public static final String SYSTEM_ACCOUNT = "A system account can't be changed.";

	public static final String NO_GROUP = "That group doesn't exist.";

	public static final String DISABLE_ADMIN = "The admin account can't be disabled.";

	public static final String DISABLE_YOURSELF = "You can't disable your own account.";

	public static final String ADMIN_STAYS = "The admin account always stays in the admin group.";

	public static final String LEAVE_ADMIN_YOURSELF = "Another administrator has to take you out of the admin group.";

	public static final String LAST_ADMIN = "That would leave no enabled administrator. Make someone else an "
			+ "administrator first.";

	public static final String RESET_PROVIDER = "This person signs in through a sign-in provider, so they have no "
			+ "password here to reset.";

	public static final String RESET_YOURSELF = "Change your own password from your person menu.";

	public static final String READ_ONLY_GROUPS = "A read-only account belongs only to its own group and guest.";

	public static final String TAKEN = "Another account already has that username.";

	/** Delete's refusal of an account that isn't disabled: Disable comes first, and can be undone */
	public static final String DELETE_ENABLED = "Disable this person before deleting them.";

	public static final String DELETE_ADMIN = "The admin account can't be deleted.";

	public static final String DELETE_YOURSELF = "You can't delete your own account.";

	/** Delete's refusal of a username too long for LogicalDOC's rename, {@code <username>.<id>}, to store */
	public static final String DELETE_NAME_TOO_LONG = "This username is too long for a deleted account to keep, as a "
			+ "delete adds the account's number to it. Leave the account disabled instead.";

	/** Delete's refusal of an account whose new name, {@code <username>.<id>}, another account has */
	public static final String DELETE_NAME_TAKEN = "Another account has the username %s, which a delete would give "
			+ "this account. Leave the account disabled instead.";

	/** Delete's {@code username} field, left blank */
	public static final String CONFIRM_REQUIRED = "Type their username to confirm.";

	/** Delete's {@code username} field, not exactly the account's */
	public static final String CONFIRM_MISMATCH = "That isn't their username exactly as shown.";

	/** Delete's {@code newOwnerId} field, missing while they own live matters */
	public static final String NEW_OWNER_REQUIRED = "Choose who owns their matters from now on.";

	/** Delete's {@code newOwnerId} field, naming someone who can't own a matter */
	public static final String NEW_OWNER_INVALID = "Choose an enabled person other than them.";

	/** Delete's refusal of a matter the new owner can't take, with the matter's number and name, and why */
	public static final String MATTER_REFUSED = "%s can't go to the new owner: %s";

	/** How many times Delete is tried when another write overtakes it, which LogicalDOC's DAOs can hide */
	static final int DELETE_TRIES = 3;

	/** How many times a change to who can sign in as a person is tried when other writes overtake it */
	static final int CHANGE_TRIES = 3;

	/** The most deleted people a search finds */
	public static final int DELETED_SEARCH_LIMIT = 20;

	/** Why nobody can be let sign in as a provider account (M4's ruling R14): it would go round the provider */
	public static final String IMPERSONATE_PROVIDER = "This person signs in through a sign-in provider, so nobody "
			+ "else can sign in as them.";

	public static final String IMPERSONATE_THEMSELVES = "Choose someone other than them.";

	/** Why a provider account can't sign in as anyone: it has no password here to do it with */
	public static final String IMPERSONATOR_PROVIDER = "They sign in through a sign-in provider, so they have no "
			+ "password here to sign in as someone else with.";

	static final String IMPERSONATOR_DISABLED = "Their account is disabled.";

	static final String IMPERSONATOR_EXPIRED = "Their account has expired.";

	static final String IMPERSONATOR_MUST_CHANGE = "They have to change their own password first.";

	static final String IMPERSONATED_DISABLED = "The account they'd sign in as is disabled.";

	static final String IMPERSONATED_EXPIRED = "The account they'd sign in as has expired.";

	static final String IMPERSONATED_MUST_CHANGE = "The person they'd sign in as has to change their password first.";

	private static final Logger log = LoggerFactory.getLogger(UserAdministration.class);

	/** LogicalDOC's administrator's username, the account that always stays in the admin group */
	static final String ADMIN_ACCOUNT = "admin";

	/** The admin group's name */
	static final String ADMIN_GROUP = Group.GROUP_ADMIN;

	/** The group read-only accounts belong to */
	static final String GUEST_GROUP = "guest";

	/** The order the people's lists sort a status by: active, then blocked, then disabled */
	static final List<PersonStatus> STATUS_ORDER = List.of(PersonStatus.ACTIVE, PersonStatus.BLOCKED,
			PersonStatus.DISABLED);

	/** What the administration record calls a person */
	static final String USER = "user";

	private final PeopleReads reads;

	private final AdminEvents events;

	private final CacheEvictor evictor;

	private final TransactionTemplate transactions;

	private final SessionFactory sessionFactory;

	@Autowired
	public UserAdministration(DataSource dataSource, AdminEvents events, CacheEvictor evictor,
			PlatformTransactionManager transactionManager, @Qualifier("sessionFactory") SessionFactory sessionFactory) {
		this.reads = new PeopleReads(dataSource);
		this.events = events;
		this.evictor = evictor;
		this.transactions = new TransactionTemplate(transactionManager);
		this.sessionFactory = sessionFactory;
	}

	/**
	 * @return the bean in the application context
	 */
	public static UserAdministration get() {
		return Context.get(UserAdministration.class);
	}

	// Reads

	/**
	 * The Users list: the reader's tenant's people, filtered, sorted and paged.
	 *
	 * @param filter which people to keep
	 * @param sort the column to sort by; ties go by username, ignoring case, whichever the order
	 * @param descending true for the highest first
	 * @param offset how many people to skip
	 * @param limit the most to return
	 * @param reader who reads it, whose tenant's people it lists
	 * @return the page
	 */
	public Page<PersonRow> list(PeopleFilter filter, PeopleSort sort, boolean descending, int offset, int limit,
			User reader) {
		Objects.requireNonNull(filter, "filter");
		Objects.requireNonNull(sort, "sort");
		long tenantId = reader.getTenantId();
		List<Account> accounts = reads.accounts(tenantId, null);
		String text = filter.q() != null ? filter.q().strip().toLowerCase(Locale.ROOT) : "";
		Set<Long> matching = accounts.stream().filter(account -> text.isEmpty() || account.matches(text))
				.map(Account::id).collect(Collectors.toSet());
		List<PersonRow> found = rows(tenantId, null, accounts).stream().filter(row -> matching.contains(row.id()))
				.filter(row -> filter.groupId() == null
						|| row.groups().stream().anyMatch(group -> group.id() == filter.groupId()))
				.filter(row -> filter.status() == null || row.status() == filter.status())
				.toList();
		List<PersonRow> kept = found.stream().sorted(order(sort, descending, found)).toList();
		int from = Math.min(Math.max(offset, 0), kept.size());
		int to = Math.min(from + Math.max(limit, 0), kept.size());
		return new Page<>(kept.subList(from, to), offset, limit, kept.size());
	}

	/**
	 * @param id an account
	 * @param reader who reads it
	 * @return whether it's a person of the reader's tenant: not deleted and not a system account
	 */
	public boolean isPerson(long id, User reader) {
		return reads.isPerson(reader.getTenantId(), id);
	}

	/**
	 * A person's page, with which of its changes the reader would be refused now.
	 *
	 * @param id an account
	 * @param reader who reads it
	 * @return the person; null for what isn't a person of the reader's tenant ({@link #isPerson})
	 */
	public Person person(long id, User reader) {
		long tenantId = reader.getTenantId();
		List<Account> found = reads.accounts(tenantId, id);
		if (found.isEmpty())
			return null;
		Account account = found.get(0);
		PersonRow row = rows(tenantId, id, found).get(0);
		boolean provider = providerAccount(UserSource.values()[account.source()]);
		boolean mustChange = !provider
				&& (account.passwordExpired() || UserDAO.get().isPasswordExpired(account.username()));
		return new Person(row, account.language() != null ? account.language() : UserForm.defaultLanguage(tenantId),
				account.timeZone(), account.created(), provider ? null : account.passwordChanged(), mustChange,
				PersonCheckouts.count(id), reads.lockedDocuments(id), reads.mattersOwned(id),
				refusals(row, provider, reader));
	}

	/**
	 * @param reader who asks
	 * @return what New User and Edit offer and take
	 */
	public UserOptions options(User reader) {
		long tenantId = reader.getTenantId();
		List<SignsInWith.Provider> providers = SignInProviders.get().enabled().stream()
				.map(p -> new SignsInWith.Provider(p.id(),
						StringUtils.isNotBlank(p.label()) ? p.label() : p.id()))
				.toList();
		return new UserOptions(UserForm.languages(tenantId), UserForm.defaultLanguage(tenantId), UserForm.timeZones(),
				providers, OutgoingEmail.isSetUp());
	}

	/**
	 * @param id a person
	 * @return their signed-in devices, as {@link ApiTokens#list} gives their tokens, newest first; never a token or
	 *         its hash
	 */
	public List<DeviceRow> devices(long id) {
		Map<String, SignInProvider> providers = PeopleReads.providers();
		return ApiTokens.get().list(id).stream()
				.map(token -> new DeviceRow(token.getId(), token.getName(), token.getDevice(),
						token.getProvider() != null ? PeopleReads.provider(token.getProvider(), providers) : null,
						instant(token.getCreation()), instant(token.getLastUsed()), instant(token.getExpires())))
				.toList();
	}

	/**
	 * The documents a person has checked out, as the User app's Checked Out to Me reads them for its reader, but
	 * every one of them, as an administrator reads every document: documents with a doc # in a Store, locks left out.
	 *
	 * @param id a person
	 * @return their check-outs, the latest first, then by doc #, highest first
	 */
	public List<CheckedOut> checkouts(long id) {
		return PersonCheckouts.of(id);
	}

	/**
	 * Who may sign in as a person, with their own password, as LogicalDOC's sign-in reads it (issue #391). A username
	 * on the list that is no person's of the tenant now (a deleted account's) lets nobody in, and isn't listed.
	 *
	 * @param id a person
	 * @param reader who reads it
	 * @return them, by name
	 * @throws PersistenceException error at data layer
	 */
	public List<ImpersonatorRow> impersonators(long id, User reader) throws PersistenceException {
		User user = changeable(id, reader.getTenantId());
		List<ImpersonatorRow> rows = new ArrayList<>();
		// A provider account's are none, whatever is stored: a sign-in reads none (ProviderPasswordListener), though a
		// load by id, as here, fills them in
		if (providerAccount(user.getSource()))
			return rows;
		String nobodyCan = cannotSignIn(user, IMPERSONATED_DISABLED, IMPERSONATED_EXPIRED, IMPERSONATED_MUST_CHANGE);
		for (String username : user.getImpersonators()) {
			User other = UserDAO.get().findByUsername(username);
			if (other == null || !isPerson(other.getId(), reader))
				continue;
			String cannot = nobodyCan != null ? nobodyCan
					: providerAccount(other.getSource()) && other.isEnabled() ? IMPERSONATOR_PROVIDER
							: cannotSignIn(other, IMPERSONATOR_DISABLED, IMPERSONATOR_EXPIRED,
									IMPERSONATOR_MUST_CHANGE);
			rows.add(new ImpersonatorRow(other.getId(), username,
					StringUtils.defaultIfBlank(other.getFullName(), username).strip(),
					username + ">" + user.getUsername(), cannot));
		}
		rows.sort(byText(ImpersonatorRow::name, false).thenComparing(ImpersonatorRow::id));
		return rows;
	}

	/**
	 * @return why an account can't sign in with a password now, as LogicalDOC's sign-in refuses it, in the sentence
	 *         given for each reason; null when none of them holds
	 */
	private static String cannotSignIn(User user, String disabled, String expired, String mustChange) {
		if (!user.isEnabled())
			return disabled;
		if (user.isExpired())
			return expired;
		// The flag first, as LogicalDOC logs a warning at each question about an account that has it
		return user.isPasswordExpired() || UserDAO.get().isPasswordExpired(user.getUsername()) ? mustChange : null;
	}

	// Changes

	/**
	 * Lets someone sign in as a person, with their own password (issue #391): everything the person may do, an
	 * administrator's work included. Someone who may already changes nothing. Call it outside a transaction.
	 *
	 * @param id the person signed in as
	 * @param impersonatorId who may sign in as them
	 * @param actor who allows it
	 * @return false if they could already
	 * @throws PersistenceException a refusal: {@link #ONLY_ADMINS}, {@link #YOUR_ACCOUNT_DISABLED}, {@link #NO_PERSON},
	 *         {@link #SYSTEM_ACCOUNT}, {@link #IMPERSONATE_THEMSELVES}, {@link #IMPERSONATE_PROVIDER} or
	 *         {@link #IMPERSONATOR_PROVIDER}. Or an error at data layer
	 */
	public boolean addImpersonator(long id, long impersonatorId, User actor) throws PersistenceException {
		return changeImpersonators(id, impersonatorId, true, actor);
	}

	/**
	 * Takes away someone's leave to sign in as a person, and closes the sessions they have open as them. Someone who
	 * has none changes nothing. Call it outside a transaction.
	 *
	 * @param id the person signed in as
	 * @param impersonatorId who may no longer sign in as them
	 * @param actor who takes it away
	 * @return false if they had none
	 * @throws PersistenceException a refusal: {@link #ONLY_ADMINS}, {@link #YOUR_ACCOUNT_DISABLED}, {@link #NO_PERSON}
	 *         or {@link #SYSTEM_ACCOUNT}. Or an error at data layer
	 */
	public boolean removeImpersonator(long id, long impersonatorId, User actor) throws PersistenceException {
		return changeImpersonators(id, impersonatorId, false, actor);
	}

	/**
	 * Makes the change, reads it back and, when another write of the account overtook it unseen, tries it again, as
	 * {@link #delete} does: someone whose leave was said to be gone must not keep it.
	 */
	private boolean changeImpersonators(long id, long impersonatorId, boolean allow, User actor)
			throws PersistenceException {
		requireAdmin(actor);
		String closing;
		for (int tries = 1;; tries++) {
			try {
				synchronized (ADMIN_CHANGES) {
					closing = inTransaction(() -> changeImpersonatorsNow(id, impersonatorId, allow, actor));
					if (closing == null || reads.mayImpersonate(closing, id) == allow)
						break;
				}
			} catch (HealdanVetoException e) {
				// A refusal, which another try would meet again
				throw e;
			} catch (PersistenceException | RuntimeException e) {
				if (tries >= CHANGE_TRIES || !overtaken(e))
					throw e;
				log.info("Changing who can sign in as user {} again, as another write overtook try {}: {}", id, tries,
						e.getMessage());
				continue;
			}
			if (tries >= CHANGE_TRIES)
				throw new PersistenceException(
						"Who can sign in as user %d wasn't stored: other writes kept overtaking it".formatted(id));
			log.info("Changing who can sign in as user {} again, as another write overtook try {} unseen", id, tries);
		}
		// Once it has committed, so a sign-in at the same moment either finds the leave gone or its session closed
		if (closing != null && !allow)
			PersonSessions.closeOpenedAs(id, closing);
		return closing != null;
	}

	/** @return the impersonator's username, or null when there was nothing to change */
	private String changeImpersonatorsNow(long id, long impersonatorId, boolean allow, User actor)
			throws PersistenceException {
		requireEnabledAdmin(actor);
		User user = changeable(id, actor.getTenantId());
		User other = changeable(impersonatorId, actor.getTenantId());
		// Before what is stored is asked: a leftover row of a provider account lets nobody in
		if (allow && providerAccount(user.getSource()))
			throw new HealdanRuleException(IMPERSONATE_PROVIDER);
		if (user.getImpersonators().contains(other.getUsername()) == allow)
			return null;
		if (allow) {
			if (id == impersonatorId)
				throw new HealdanRuleException(IMPERSONATE_THEMSELVES);
			if (providerAccount(other.getSource()))
				throw new HealdanRuleException(IMPERSONATOR_PROVIDER);
			user.getImpersonators().add(other.getUsername());
		} else
			user.getImpersonators().remove(other.getUsername());
		evictor.evictUsersOnRollback(List.of(id));
		UserDAO.get().store(user, history(actor, UserEvent.IMPERSONATORS_CHANGED));
		String named = PersonNames.recorded(other);
		events.record(new AdminEvent(AdminArea.PEOPLE,
				allow ? "user.impersonator-added" : "user.impersonator-removed", USER, id, PersonNames.recorded(user),
				Map.of("impersonator", allow ? new Change(null, named) : new Change(named, null))), actor);
		whileLocked.run();
		return other.getUsername();
	}

	/**
	 * New User: makes a password account, in Everyone and the groups given, with a temporary password that has to
	 * change at the first sign-in. Once the account has committed the password is emailed, if asked; it's returned
	 * when it isn't emailed. Call it outside a transaction.
	 *
	 * @param draft the person's details
	 * @param emailPassword whether to email the temporary password
	 * @param actor who makes it
	 * @return the person, and the password unless it was emailed
	 * @throws PersistenceException a refusal: {@link #ONLY_ADMINS}; a {@link FieldRefusal} for the draft's fields,
	 *         a username that another account has in any case among them; {@link #NO_GROUP}. Or an error at data
	 *         layer
	 * @throws IllegalArgumentException for a group listed twice, or a null one
	 */
	public Created create(UserDraft draft, boolean emailPassword, User actor) throws PersistenceException {
		requireAdmin(actor);
		Objects.requireNonNull(draft, "draft");
		long tenantId = actor.getTenantId();
		Set<Long> groupIds = distinct(draft.groupIds());
		UserForm form = UserForm.check(draft, tenantId, null, this::taken);
		checkGroups(groupIds, tenantId);
		String password = TemporaryPasswords.make(tenantId);

		long id;
		try {
			// ADMIN_CHANGES too, inside it, so a group's delete and this take turns: nobody joins a group as it's deleted
			synchronized (NEW_USERNAMES) {
				synchronized (ADMIN_CHANGES) {
				id = inTransaction(() -> {
					requireEnabledAdmin(actor);
					if (taken(form.username()))
						throw new FieldRefusal(List.of(new FieldRefusal.Field("username", FieldRefusal.TAKEN, TAKEN)));
					// Again where they're added: a group deleted meanwhile is still read, and would be joined
					checkGroups(groupIds, tenantId);
					User user = new User();
					user.setUsername(form.username());
					user.setFirstName(form.firstName());
					user.setName(form.lastName());
					user.setEmail(StringUtils.defaultString(form.email()));
					user.setLanguage(form.language());
					user.setTimeZone(form.timeZone());
					user.setTenantId(tenantId);
					user.setType(User.Type.DEFAULT);
					user.setSource(UserSource.DEFAULT);
					user.setEnabled(true);
					setPassword(user, password);
					for (long groupId : groupIds)
						user.addGroup(GroupDAO.get().findById(groupId));
					UserDAO.get().store(user, history(actor, UserEvent.CREATED));
					evictor.evictUsersOnRollback(List.of(user.getId()));

					Map<String, Change> changes = new HashMap<>();
					changes.put("username", new Change(null, form.username()));
					changes.put("firstName", new Change(null, form.firstName()));
					changes.put("lastName", new Change(null, form.lastName()));
					if (form.email() != null)
						changes.put("email", new Change(null, form.email()));
					changes.put("language", new Change(null, form.language()));
					if (form.timeZone() != null)
						changes.put("timeZone", new Change(null, form.timeZone()));
					changes.put("groups", new Change(null, groupNames(listedGroups(user.getId(), tenantId))));
					changes.put("password", Change.secret());
					events.record(new AdminEvent(AdminArea.PEOPLE, "user.created", USER, user.getId(),
							PersonNames.recorded(form.firstName(), form.lastName(), form.username()), changes), actor);
					whileLocked.run();
					return user.getId();
				});
				}
			}
		} catch (RuntimeException | PersistenceException e) {
			// Another route made the username meanwhile, and LogicalDOC's unique index refused this one: its
			// transaction has rolled back, and the other has committed, so the check sees it
			if (uniqueViolation(e) && taken(form.username()))
				throw new FieldRefusal(List.of(new FieldRefusal.Field("username", FieldRefusal.TAKEN, TAKEN)));
			throw e;
		}

		NotEmailed notEmailed = emailPassword ? email(UserDAO.get().findById(id), password) : NotEmailed.NOT_ASKED;
		Person person = person(id, actor);
		return notEmailed == null ? new Created(person, null, true, null)
				: new Created(person, password, false, notEmailed);
	}

	/**
	 * Edit: changes a person's names, email, language and time zone. A provider account's names and email may be
	 * set again at its next sign-in through the provider.
	 *
	 * @param id a person
	 * @param draft their details, all of them, made with {@link UserDraft#edit}
	 * @param actor who changes them
	 * @return false if they had these details already, which changes nothing
	 * @throws PersistenceException a refusal: {@link #ONLY_ADMINS}, {@link #NO_PERSON}, {@link #SYSTEM_ACCOUNT}, or a
	 *         {@link FieldRefusal} for the draft's fields, a username among them, which never changes. A name, an
	 *         email, a language or a time zone the person has already is taken as it is, a blank name among them. Or an
	 *         error at data layer
	 * @throws IllegalArgumentException for a draft with groups, which an edit doesn't change
	 */
	public boolean update(long id, UserDraft draft, User actor) throws PersistenceException {
		requireAdmin(actor);
		Objects.requireNonNull(draft, "draft");
		if (draft.groupIds() != null)
			throw new IllegalArgumentException("An edit changes no groups");
		synchronized (ADMIN_CHANGES) {
			return inTransaction(() -> {
				requireEnabledAdmin(actor);
				User user = changeable(id, actor.getTenantId());
				UserForm form = UserForm.check(draft, user.getTenantId(), user, this::taken);
				String language = StringUtils.isBlank(user.getLanguage())
						? UserForm.defaultLanguage(user.getTenantId())
						: user.getLanguage();
				Map<String, Change> changes = new HashMap<>();
				// A stored blank name, which a provider's claims can leave, stays blank until one is typed
				changed(changes, "firstName", blankless(user.getFirstName()), blankless(form.firstName()));
				changed(changes, "lastName", blankless(user.getName()), blankless(form.lastName()));
				changed(changes, "email", blankless(user.getEmail()), form.email());
				changed(changes, "language", language, form.language());
				changed(changes, "timeZone", blankless(user.getTimeZone()), form.timeZone());
				if (changes.isEmpty())
					return false;

				user.setFirstName(StringUtils.defaultString(form.firstName()));
				user.setName(StringUtils.defaultString(form.lastName()));
				user.setEmail(StringUtils.defaultString(form.email()));
				user.setLanguage(form.language());
				user.setTimeZone(form.timeZone());
				evictor.evictUsersOnRollback(List.of(id));
				UserDAO.get().store(user, history(actor, UserEvent.UPDATED));
				events.record(new AdminEvent(AdminArea.PEOPLE, "user.changed", USER, id, PersonNames.recorded(user),
						changes), actor);
				return true;
			});
		}
	}

	/**
	 * Disable: the person can't sign in on any route. Their device tokens are revoked in the store and, once it
	 * commits, every open session they opened, as themselves or as another account, closes. Call it outside a
	 * transaction.
	 *
	 * @param id a person
	 * @param actor who disables them
	 * @return false if they were disabled already, which changes nothing, whoever they are; their sessions close all
	 *         the same
	 * @throws PersistenceException a refusal: {@link #ONLY_ADMINS}, {@link #YOUR_ACCOUNT_DISABLED}, {@link #NO_PERSON},
	 *         {@link #SYSTEM_ACCOUNT}, {@link #DISABLE_ADMIN}, {@link #DISABLE_YOURSELF} or {@link #LAST_ADMIN}. Or an
	 *         error at data layer
	 */
	public boolean disable(long id, User actor) throws PersistenceException {
		Objects.requireNonNull(actor, "actor");
		Disabling outcome;
		synchronized (ADMIN_CHANGES) {
			outcome = inTransaction(() -> {
				requireEnabledAdmin(actor);
				User user = changeable(id, actor.getTenantId());
				// Nothing to change comes before the guards: disabling a disabled account, admin's too, does nothing
				if (!user.isEnabled())
					return new Disabling(user.getUsername(), false);
				if (ADMIN_ACCOUNT.equals(user.getUsername()))
					throw new HealdanRuleException(DISABLE_ADMIN);
				if (user.getId() == actor.getId())
					throw new HealdanRuleException(DISABLE_YOURSELF);
				boolean lowersAdmins = user.isAdmin();
				if (lowersAdmins && reads.enabledAdmins(user.getTenantId(), user.getId()) == 0)
					throw new HealdanRuleException(LAST_ADMIN);

				user.setEnabled(false);
				evictor.evictUsersOnRollback(List.of(id));
				UserDAO.get().store(user, history(actor, UserEvent.DISABLED));
				checkAdminsLeft(lowersAdmins, user.getTenantId());
				events.record(new AdminEvent(AdminArea.PEOPLE, "user.disabled", USER, id, PersonNames.recorded(user),
						null), actor);
				return new Disabling(user.getUsername(), true);
			});
		}
		PersonSessions.closeAll(id, outcome.username());
		return outcome.disabled();
	}

	/**
	 * What a Disable found
	 *
	 * @param username the person's username, as stored, whose sessions close
	 * @param disabled whether it disabled them, false if they were disabled already
	 */
	private record Disabling(String username, boolean disabled) {
	}

	/**
	 * Enable: the person can sign in again. No device token comes back.
	 *
	 * @param id a person
	 * @param actor who enables them
	 * @return false if they were enabled already, which changes nothing
	 * @throws PersistenceException a refusal: {@link #ONLY_ADMINS}, {@link #NO_PERSON} or {@link #SYSTEM_ACCOUNT}. Or
	 *         an error at data layer
	 */
	public boolean enable(long id, User actor) throws PersistenceException {
		requireAdmin(actor);
		synchronized (ADMIN_CHANGES) {
			return inTransaction(() -> {
				requireEnabledAdmin(actor);
				User user = changeable(id, actor.getTenantId());
				if (user.isEnabled())
					return false;
				user.setEnabled(true);
				evictor.evictUsersOnRollback(List.of(id));
				UserDAO.get().store(user, history(actor, UserEvent.ENABLED));
				events.record(new AdminEvent(AdminArea.PEOPLE, "user.enabled", USER, id, PersonNames.recorded(user),
						null), actor);
				return true;
			});
		}
	}

	/**
	 * Delete (issue #340): deletes a disabled person's account for good. In one transaction, under
	 * {@link #ADMIN_CHANGES}: each of their live matters goes to the new owner, as an Edit gives a matter an owner; every
	 * document they hold, checked out or locked, is released, as an administrator's release does; LogicalDOC's delete
	 * marks the account deleted and renames it {@code <username>.<id>}, so the username is free at once, and takes away
	 * its groups, its own group and its API keys; then their device tokens are revoked, their reset links used up, their
	 * link to a sign-in provider closed and the failed sign-ins counted under their username cleared. Once it has
	 * committed, any session still open as them closes. What they filed and did keeps their name.
	 * <p>
	 * LogicalDOC's DAOs swallow a flush that meets a newer version of a record (another thread's write of a document
	 * being released, say), and the commit then rolls back without a word, so what it wrote is read back: the account
	 * marked deleted and this change's {@code user.deleted} record, as another route may have deleted the account
	 * meanwhile. A delete that didn't stick, or that another write overtook ({@link #overtaken}), is tried again from
	 * the start, every check with it, {@link #DELETE_TRIES} times at most; any other failure is passed on at once.
	 * Once it has committed, the username leaves CE's throttle alert's recipients too. Call it outside a
	 * transaction.
	 *
	 * @param id a person
	 * @param typedUsername their username, as the administrator typed it to confirm, which must be it exactly
	 * @param newOwnerId who owns their live matters from now on; ignored when they own none
	 * @param actor who deletes them
	 * @return what it did
	 * @throws PersistenceException a refusal: {@link #ONLY_ADMINS}, {@link #YOUR_ACCOUNT_DISABLED}, {@link #NO_PERSON},
	 *         {@link #SYSTEM_ACCOUNT}; a {@link FieldRefusal} for {@code username} ({@link #CONFIRM_REQUIRED},
	 *         {@link #CONFIRM_MISMATCH}) and {@code newOwnerId} ({@link #NEW_OWNER_REQUIRED},
	 *         {@link #NEW_OWNER_INVALID}), both at once; {@link #DELETE_ADMIN}, {@link #DELETE_YOURSELF},
	 *         {@link #DELETE_ENABLED}, {@link #DELETE_NAME_TOO_LONG}, {@link #DELETE_NAME_TAKEN}, or
	 *         {@link #MATTER_REFUSED} with the permission rules' sentence. Or an error at data layer
	 */
	public Deleted delete(long id, String typedUsername, Long newOwnerId, User actor) throws PersistenceException {
		requireAdmin(actor);
		Deleted done;
		for (int tries = 1;; tries++) {
			try {
				synchronized (ADMIN_CHANGES) {
					done = inTransaction(() -> deleteNow(id, typedUsername, newOwnerId, actor));
				}
			} catch (HealdanVetoException e) {
				// A refusal, which another try would meet again
				throw e;
			} catch (PersistenceException | RuntimeException e) {
				// Only a write another overtook is worth another try
				if (tries >= DELETE_TRIES || !overtaken(e) || committed(id))
					throw e;
				log.info("Deleting user {} again, try {} of {}, as another write overtook try {}: {}", id, tries + 1,
						DELETE_TRIES, tries, e.getMessage());
				continue;
			}
			if (committed(id))
				break;
			if (tries >= DELETE_TRIES)
				throw new PersistenceException(
						"User %d's delete wasn't stored: other writes kept overtaking it".formatted(id));
			log.info("Deleting user {} again, try {} of {}, as another write overtook try {} unseen", id, tries + 1,
					DELETE_TRIES, tries);
		}
		PersonSessions.closeAll(id, done.username());
		dropThrottleAlertRecipient(id, done.username());
		return done;
	}

	/**
	 * @param id an account
	 * @return whether a Delete of it committed: the account marked deleted, and the Admin app's record of its delete,
	 *         which the delete wrote in its transaction, so a delete by another route meanwhile doesn't count
	 */
	private boolean committed(long id) {
		return reads.deleted(id) && reads.deleteRecorded(id);
	}

	/**
	 * @param failure what a try of Delete threw
	 * @return whether another write overtook it, which another try may not meet: a commit that found the transaction
	 *         marked to roll back, or a record whose version had moved on
	 */
	static boolean overtaken(Throwable failure) {
		for (Throwable t = failure; t != null; t = t.getCause())
			if (t instanceof UnexpectedRollbackException || t instanceof OptimisticLockingFailureException
					|| t instanceof OptimisticLockException || t instanceof StaleStateException)
				return true;
		return false;
	}

	/**
	 * Once a Delete has committed, takes the username out of LogicalDOC's {@code throttle.alert.recipients} in
	 * {@code context.properties}, which isn't transactional, as {@code user.deleted} recorded; a failure is logged,
	 * naming the account by id
	 */
	private static void dropThrottleAlertRecipient(long id, String username) {
		String before = LogicalDocSettings.get(THROTTLE_ALERT_RECIPIENTS);
		String after = withoutRecipient(before, username);
		if (after == null)
			return;
		try {
			LogicalDocSettings.write(Map.of(THROTTLE_ALERT_RECIPIENTS, after));
		} catch (IOException | RuntimeException e) {
			log.error("User {} was deleted, but its username stays among the throttle alert's recipients: {}", id,
					e.getMessage(), e);
		}
	}

	/** LogicalDOC's list of the usernames its sign-in throttle alerts, comma-separated */
	static final String THROTTLE_ALERT_RECIPIENTS = "throttle.alert.recipients";

	/**
	 * @param recipients usernames, comma-separated; null for none
	 * @param username a username, matched in any case
	 * @return the list without it, as {@code throttle.alert.recipients} spells a list; null when it isn't in it
	 */
	static String withoutRecipient(String recipients, String username) {
		if (StringUtils.isBlank(recipients))
			return null;
		List<String> kept = Arrays.stream(recipients.split(",")).map(String::strip).filter(name -> !name.isEmpty())
				.toList();
		List<String> left = kept.stream().filter(name -> !name.equalsIgnoreCase(username)).toList();
		return left.size() == kept.size() ? null : String.join(",", left);
	}

	/**
	 * What a Delete did
	 *
	 * @param username the username the person had, now free
	 * @param matters how many live matters went to the new owner
	 * @param released how many documents they held were released
	 */
	public record Deleted(String username, int matters, int released) {
	}

	/** Delete's transaction: its checks, then its changes, in the order {@link #delete} gives */
	private Deleted deleteNow(long id, String typedUsername, Long newOwnerId, User actor)
			throws PersistenceException {
		requireEnabledAdmin(actor);
		User user = changeable(id, actor.getTenantId());
		String username = user.getUsername();
		String recorded = PersonNames.recorded(user);
		List<OwnedMatter> matters = reads.ownedMatters(id);

		// The fields, both at once
		List<FieldRefusal.Field> fields = new ArrayList<>();
		if (StringUtils.isBlank(typedUsername))
			fields.add(new FieldRefusal.Field("username", FieldRefusal.REQUIRED, CONFIRM_REQUIRED));
		else if (!typedUsername.equals(username))
			fields.add(new FieldRefusal.Field("username", FieldRefusal.INVALID, CONFIRM_MISMATCH));
		User newOwner = null;
		if (!matters.isEmpty()) {
			newOwner = newOwnerId == null ? null : UserDAO.get().findById(newOwnerId);
			if (newOwnerId == null)
				fields.add(new FieldRefusal.Field("newOwnerId", FieldRefusal.REQUIRED, NEW_OWNER_REQUIRED));
			else if (newOwner == null || newOwner.getId() == id || !canOwn(newOwner, user.getTenantId()))
				fields.add(new FieldRefusal.Field("newOwnerId", FieldRefusal.INVALID, NEW_OWNER_INVALID));
		}
		if (!fields.isEmpty())
			throw new FieldRefusal(fields);

		// The rules
		if (ADMIN_ACCOUNT.equals(username))
			throw new HealdanRuleException(DELETE_ADMIN);
		if (user.getId() == actor.getId())
			throw new HealdanRuleException(DELETE_YOURSELF);
		if (user.isEnabled())
			throw new HealdanRuleException(DELETE_ENABLED);
		String renaming = renameRefusal(id, username);
		if (renaming != null)
			throw new HealdanRuleException(renaming);

		// Their matters go to the new owner, each as an Edit gives it one: the workspace's permission moves with it
		for (OwnedMatter owned : matters) {
			Matter matter = MatterDAO.get().findById(owned.id());
			try {
				MatterService.get().update(matter.getId(), matter.getName(), matter.getDescription(), newOwner.getId(),
						actor);
			} catch (HealdanRuleException e) {
				throw new HealdanRuleException(MATTER_REFUSED.formatted(owned.display(), e.getMessage()));
			}
		}

		// What they hold is released, as an administrator's release does: by an administrator, groups loaded. An
		// administrator's release also makes a document editable, which Delete doesn't: an immutable one stays so
		User releaser = UserDAO.get().findById(actor.getId(), true);
		List<Long> held = reads.heldDocuments(id);
		List<Long> immutable = reads.immutable(held);
		evictor.evictDocumentsOnRollback(held);
		evictor.evictDocumentsAfterCompletion(immutable);
		for (long docId : held) {
			DocumentHistory history = new DocumentHistory();
			history.setUser(releaser);
			history.setComment("Released as the account of %s was deleted, by %s in the Admin app".formatted(recorded,
					actor.getUsername()));
			DocumentManager.get().unlock(docId, history);
			Document released = DocumentDAO.get().findById(docId);
			if (released != null)
				DeviceHolds.get().clear(released);
		}
		reads.makeImmutable(immutable);

		// The failed sign-ins under the username, which the next account to have it would otherwise start with
		HealdanThrottle.passwordSet(username);

		// LogicalDOC's delete, which renames the account and deletes its own group
		evictor.evictUsersOnRollback(List.of(id));
		if (user.getUserGroup() != null)
			evictor.evictGroupsOnRollback(List.of(user.getUserGroup().getId()));
		UserDAO.get().delete(id, history(actor, UserEvent.DELETED));

		// What LogicalDOC's delete leaves
		ApiTokens.get().revokeAll(id);
		PasswordResets.voidLinks(id);
		SignInIdentity link = SignInIdentityDAO.get().findLinkedByUser(id).orElse(null);
		if (link != null) {
			link.setUnlinked(new Date());
			link.setUnlinkedBy(actor.getId());
			SignInIdentityDAO.get().store(link);
		}
		// The alerts' recipients are usernames, which the next account to have it would get: off the admin sign-in
		// alert's now, and off LogicalDOC's throttle alert's once this commits (delete), as its file isn't
		// transactional
		List<String> alertBefore = SignInProviders.get().dropAdminAlertRecipient(username);
		String throttleBefore = LogicalDocSettings.get(THROTTLE_ALERT_RECIPIENTS);
		String throttleAfter = withoutRecipient(throttleBefore, username);
		checkAdminsLeft(false, user.getTenantId());

		Map<String, Change> detail = new HashMap<>();
		detail.put("username", new Change(username, null));
		if (!matters.isEmpty()) {
			detail.put("matters", new Change(String.valueOf(matters.size()), "0"));
			detail.put("newOwner", new Change(null, PersonNames.recorded(newOwner)));
		}
		if (!held.isEmpty())
			detail.put("released", new Change(String.valueOf(held.size()), "0"));
		if (alertBefore != null)
			detail.put("adminAlertRecipients", new Change(String.join(", ", alertBefore),
					String.join(", ", alertBefore.stream().filter(name -> !name.equalsIgnoreCase(username)).toList())));
		if (throttleAfter != null)
			detail.put("throttleAlertRecipients", new Change(throttleBefore.strip(), throttleAfter));
		events.record(new AdminEvent(AdminArea.PEOPLE, "user.deleted", USER, id, recorded, detail), actor);
		return new Deleted(username, matters.size(), held.size());
	}

	/**
	 * @return Delete's refusal of an account whose username LogicalDOC's delete couldn't rename to
	 *         {@code <username>.<id>}: too long for the column, or another account's; null when it can
	 */
	private String renameRefusal(long id, String username) {
		String renamed = "%s.%d".formatted(username, id);
		if (renamed.length() > UserForm.MAX_TEXT)
			return DELETE_NAME_TOO_LONG;
		return reads.usernameExists(renamed) ? DELETE_NAME_TAKEN.formatted(renamed) : null;
	}

	/** @return whether the account can own a matter: an enabled person of the tenant */
	private static boolean canOwn(User user, long tenantId) {
		return user.getDeleted() == 0 && user.getTenantId() == tenantId && user.getType() != User.Type.SYSTEM
				&& user.isEnabled();
	}

	// Deleted people, for the Audit Trail's Person filter

	/**
	 * The reader's tenant's deleted accounts whose name or username holds the words, by name, named as before their
	 * delete: the username they had, which a live account may have now
	 *
	 * @param q part of a name or username, in any case; the whitespace at either end left out
	 * @param reader who reads them
	 * @return {@link #DELETED_SEARCH_LIMIT} at most
	 */
	public List<DeletedPerson> deletedPeople(String q, User reader) {
		String words = lower(StringUtils.strip(q));
		return reads.deletedAccounts(reader.getTenantId(), null).stream()
				.filter(account -> StringUtils.isEmpty(words) || lower(account.name()).contains(words)
						|| lower(account.username()).contains(words))
				.sorted(Comparator.comparing((DeletedAccount account) -> lower(account.name()))
						.thenComparing(account -> lower(account.username())).thenComparingLong(DeletedAccount::id))
				.limit(DELETED_SEARCH_LIMIT).map(DeletedPerson::of).toList();
	}

	/**
	 * @param id an account
	 * @param reader who reads it
	 * @return the deleted account, named as {@link #deletedPeople} names it; null unless it's a deleted account of the
	 *         reader's tenant, and not a system account
	 */
	public DeletedPerson deletedPerson(long id, User reader) {
		return reads.deletedAccounts(reader.getTenantId(), id).stream().findFirst().map(DeletedPerson::of)
				.orElse(null);
	}

	/**
	 * A deleted person, as the Audit Trail's Person filter offers them
	 *
	 * @param id the user id
	 * @param username the username they had before their delete
	 * @param name their first and last name; the username when both are blank
	 */
	public record DeletedPerson(long id, String username, String name) {

		static DeletedPerson of(DeletedAccount account) {
			return new DeletedPerson(account.id(), account.username(), account.name());
		}
	}

	/**
	 * Reset Password: gives a password account a temporary password that has to change at the next sign-in. The store
	 * revokes the person's device tokens and lifts their username's sign-in block; once it commits, every open session
	 * they opened, as themselves or as another account, closes and the password is emailed, if asked. Call it outside
	 * a transaction.
	 *
	 * @param id a person
	 * @param email whether to email the temporary password
	 * @param actor who resets it, who may reset the {@code admin} account's but not their own
	 * @return the password unless it was emailed
	 * @throws PersistenceException a refusal: {@link #ONLY_ADMINS}, {@link #NO_PERSON}, {@link #SYSTEM_ACCOUNT},
	 *         {@link #RESET_PROVIDER} or {@link #RESET_YOURSELF}. Or an error at data layer
	 */
	public ResetResult resetPassword(long id, boolean email, User actor) throws PersistenceException {
		requireAdmin(actor);
		User target = changeable(id, actor.getTenantId());
		checkResettable(target, actor);
		String password = TemporaryPasswords.make(target.getTenantId());

		User user;
		synchronized (ADMIN_CHANGES) {
			user = inTransaction(() -> {
				requireEnabledAdmin(actor);
				User current = changeable(id, actor.getTenantId());
				checkResettable(current, actor);
				setPassword(current, password);
				evictor.evictUsersOnRollback(List.of(id));
				UserDAO.get().store(current, history(actor, UserEvent.PASSWORDCHANGED));
				return current;
			});
		}
		PersonSessions.closeAll(id, user.getUsername());

		NotEmailed notEmailed = email ? email(user, password) : NotEmailed.NOT_ASKED;
		events.recordAfter(new AdminEvent(AdminArea.PEOPLE, "user.password-reset", USER, id,
				PersonNames.recorded(user), Map.of("password", Change.secret(), "emailed",
						new Change(null, String.valueOf(notEmailed == null)))),
				actor);
		return notEmailed == null ? new ResetResult(null, true, null) : new ResetResult(password, false, notEmailed);
	}

	/**
	 * Sign Out Everywhere: closes every open session on this server that the person opened, as themselves or as another
	 * account, and revokes their device tokens. One's own is allowed, and closes one's own session too.
	 *
	 * @param id a person
	 * @param actor who signs them out
	 * @return how many sessions it closed, and how many of the devices their page showed it revoked
	 * @throws PersistenceException a refusal: {@link #ONLY_ADMINS}, {@link #NO_PERSON} or {@link #SYSTEM_ACCOUNT}. Or
	 *         an error at data layer
	 */
	public SignedOut signOut(long id, User actor) throws PersistenceException {
		requireEnabledAdmin(actor);
		User user = changeable(id, actor.getTenantId());
		// The devices their page shows; every token of theirs is revoked, expired and idle ones too
		int devices = ApiTokens.get().list(id).size();
		int sessions = PersonSessions.closeAll(id, user.getUsername());
		ApiTokens.get().revokeAll(id);
		if (sessions > 0 || devices > 0)
			events.recordAfter(new AdminEvent(AdminArea.PEOPLE, "user.signed-out", USER, id,
					PersonNames.recorded(user), Map.of("sessions", new Change(String.valueOf(sessions), "0"),
							"devices", new Change(String.valueOf(devices), "0"))),
					actor);
		return new SignedOut(sessions, devices);
	}

	/**
	 * Clear Sign-In Block: clears the sign-in throttle's count of the person's username, never the count of an
	 * address, which other accounts may share.
	 *
	 * @param id a person
	 * @param actor who clears it
	 * @return false if the username had no count, which changes nothing
	 * @throws PersistenceException a refusal: {@link #ONLY_ADMINS}, {@link #NO_PERSON} or {@link #SYSTEM_ACCOUNT}. Or
	 *         an error at data layer
	 */
	public boolean clearBlock(long id, User actor) throws PersistenceException {
		requireEnabledAdmin(actor);
		return inTransaction(() -> {
			User user = changeable(id, actor.getTenantId());
			Counter counter = reads.counters(PeopleReads.throttleAccount(user.getUsername()))
					.get(PeopleReads.throttleAccount(user.getUsername()));
			if (counter == null)
				return false;
			HealdanThrottle.passwordSet(user.getUsername());
			if (reads.counters(PeopleReads.throttleAccount(user.getUsername())).isEmpty()) {
				events.record(new AdminEvent(AdminArea.PEOPLE, "user.block-cleared", USER, id,
						PersonNames.recorded(user),
						Map.of("failures", new Change(String.valueOf(counter.value()), null))), actor);
				return true;
			}
			// The throttle is off, so its counts stay as they are
			return false;
		});
	}

	/**
	 * A person's groups: exactly these, besides their own group and, but for a read-only account, Everyone, which
	 * every person is in whether or not it's named. Call it outside a transaction.
	 *
	 * @param id a person
	 * @param groupIds the groups, each once
	 * @param actor who changes them
	 * @return false if they were in these groups already, which changes nothing
	 * @throws PersistenceException a refusal: {@link #ONLY_ADMINS}, {@link #YOUR_ACCOUNT_DISABLED}, {@link #NO_PERSON},
	 *         {@link #SYSTEM_ACCOUNT}, {@link #NO_GROUP}, {@link #READ_ONLY_GROUPS}, {@link #ADMIN_STAYS},
	 *         {@link #LEAVE_ADMIN_YOURSELF} or {@link #LAST_ADMIN}. Or an error at data layer
	 * @throws IllegalArgumentException for a group listed twice, or a null one
	 */
	public boolean setGroups(long id, List<Long> groupIds, User actor) throws PersistenceException {
		requireAdmin(actor);
		Set<Long> wanted = distinct(Objects.requireNonNull(groupIds, "groupIds"));
		return memberships(id, actor, (user, current) -> {
			Set<Long> target = new TreeSet<>(wanted);
			if (user.isReadonly())
				target.add(groupId(GUEST_GROUP, user.getTenantId()));
			else
				target.add(groupId(HealdanConstants.EVERYONE_GROUP, user.getTenantId()));
			return target;
		}, (user, before, after) -> new AdminEvent(AdminArea.PEOPLE, "user.groups-changed", USER, user.getId(),
				PersonNames.recorded(user), Map.of("groups", new Change(groupNames(before), groupNames(after)))));
	}

	/**
	 * Revoke on a person's page: revokes one of their device tokens and closes its sessions.
	 *
	 * @param id a person
	 * @param tokenId one of their tokens
	 * @param actor who revokes it
	 * @return false if it isn't one of their usable tokens ({@link ApiTokens#list}): another person's, revoked or
	 *         expired
	 * @throws PersistenceException a refusal: {@link #ONLY_ADMINS}, {@link #NO_PERSON} or {@link #SYSTEM_ACCOUNT}. Or
	 *         an error at data layer
	 */
	public boolean revokeDevice(long id, long tokenId, User actor) throws PersistenceException {
		requireEnabledAdmin(actor);
		User user = changeable(id, actor.getTenantId());
		ApiToken token = ApiTokens.get().list(id).stream().filter(t -> t.getId() == tokenId).findFirst()
				.orElse(null);
		if (token == null)
			return false;
		ApiTokens.get().revoke(token);
		events.recordAfter(new AdminEvent(AdminArea.PEOPLE, "user.device-revoked", USER, id,
				PersonNames.recorded(user), Map.of("device", new Change(token.getName(), null))), actor);
		return true;
	}

	// The guarded membership change, which GroupAdministration's members share

	/** What a person's groups become, from what they are */
	@FunctionalInterface
	interface Wanted {
		Set<Long> of(User user, Set<Long> current) throws PersistenceException;
	}

	/** The record of a change of a person's groups */
	@FunctionalInterface
	interface Recorded {
		AdminEvent of(User user, Set<Long> before, Set<Long> after) throws PersistenceException;
	}

	/**
	 * Changes a person's memberships of the listed groups (live groups of the tenant but people's own), under
	 * {@link #ADMIN_CHANGES}, in a transaction of its own: the caller's own account must be enabled still, the groups
	 * must be listed ones, a read-only account gets none but {@code guest}, and the admin group's guards hold. The
	 * groups a row doesn't list (their own, others' own groups, deleted ones) stay as they are.
	 *
	 * @return false if their groups were these already, which changes nothing
	 */
	boolean memberships(long id, User actor, Wanted wanted, Recorded recorded) throws PersistenceException {
		synchronized (ADMIN_CHANGES) {
			return inTransaction(() -> {
				requireEnabledAdmin(actor);
				User user = changeable(id, actor.getTenantId());
				long tenantId = user.getTenantId();
				Set<Long> current = listedGroups(id, tenantId);
				Set<Long> target = wanted.of(user, current);
				checkGroups(target, tenantId);
				// Nothing to change comes before the guards
				if (target.equals(current))
					return false;
				if (user.isReadonly()) {
					long guest = groupId(GUEST_GROUP, tenantId);
					if (target.stream().anyMatch(group -> group != guest))
						throw new HealdanRuleException(READ_ONLY_GROUPS);
				}
				long admins = groupId(ADMIN_GROUP, tenantId);
				boolean leavesAdmin = current.contains(admins) && !target.contains(admins);
				if (leavesAdmin) {
					if (ADMIN_ACCOUNT.equals(user.getUsername()))
						throw new HealdanRuleException(ADMIN_STAYS);
					if (user.getId() == actor.getId())
						throw new HealdanRuleException(LEAVE_ADMIN_YOURSELF);
				}
				boolean lowersAdmins = leavesAdmin && user.isEnabled();
				if (lowersAdmins && reads.enabledAdmins(tenantId, id) == 0)
					throw new HealdanRuleException(LAST_ADMIN);

				for (long group : current)
					if (!target.contains(group))
						user.removeGroup(group);
				for (long group : target)
					if (!current.contains(group))
						user.addGroup(GroupDAO.get().findById(group));
				evictor.evictUsersOnRollback(List.of(id));
				UserDAO.get().store(user, history(actor, UserEvent.UPDATED));
				checkAdminsLeft(lowersAdmins, tenantId);
				Set<Long> after = listedGroups(id, tenantId);
				events.record(recorded.of(user, current, after), actor);
				return true;
			});
		}
	}

	// Helpers

	/**
	 * @return the person, with their groups, read in the current transaction
	 * @throws HealdanRuleException {@link #NO_PERSON} for an account that isn't one of the tenant's, or is deleted;
	 *         {@link #SYSTEM_ACCOUNT} for a system account
	 */
	User changeable(long id, long tenantId) throws PersistenceException {
		User user = UserDAO.get().findById(id, true);
		if (user == null || user.getDeleted() != 0 || user.getTenantId() != tenantId)
			throw new HealdanRuleException(NO_PERSON);
		if (user.getType() == User.Type.SYSTEM)
			throw new HealdanRuleException(SYSTEM_ACCOUNT);
		return user;
	}

	/**
	 * @return the person's listed groups: live groups of the tenant but people's own
	 */
	Set<Long> listedGroups(long userId, long tenantId) {
		Set<Long> groups = new TreeSet<>();
		reads.groups(tenantId, userId).getOrDefault(userId, List.of()).forEach(group -> groups.add(group.id()));
		return groups;
	}

	/**
	 * @return the group's id, by its name, in the tenant
	 * @throws IllegalStateException if the tenant has no such group
	 */
	static long groupId(String name, long tenantId) throws PersistenceException {
		Group group = GroupDAO.get().findByName(name, tenantId);
		if (group == null)
			throw new IllegalStateException("The tenant has no " + name + " group");
		return group.getId();
	}

	/**
	 * @throws HealdanRuleException {@link #ONLY_ADMINS} for anyone but an administrator; a seed counts as one, as
	 *         for the other admin services
	 */
	static void requireAdmin(User actor) throws PersistenceException {
		Objects.requireNonNull(actor, "actor");
		// FilingRules reloads the user's groups, which are transient
		if (!FilingRules.get().isAdmin(actor))
			throw new HealdanRuleException(ONLY_ADMINS);
	}

	/**
	 * {@link #requireAdmin}, and the caller's own account, as stored now, must still be enabled; a change that holds a
	 * lock asks inside it, so an administrator disabled while their change waited its turn changes nothing
	 *
	 * @throws HealdanRuleException {@link #ONLY_ADMINS}, or {@link #YOUR_ACCOUNT_DISABLED} for a caller whose stored
	 *         account is disabled or deleted; a seed's caller too
	 */
	void requireEnabledAdmin(User actor) throws PersistenceException {
		requireAdmin(actor);
		if (!reads.enabled(actor.getId()))
			throw new HealdanRuleException(YOUR_ACCOUNT_DISABLED);
	}

	/**
	 * Runs the work in a transaction of its own, committed when it returns
	 *
	 * @throws IllegalStateException inside a caller's transaction, which would commit it later
	 */
	<T> T inTransaction(Work<T> work) throws PersistenceException {
		if (TransactionSynchronizationManager.isActualTransactionActive())
			throw new IllegalStateException("A people change runs its own transaction: call it outside one");
		try {
			return transactions.execute(status -> {
				try {
					return work.run();
				} catch (PersistenceException e) {
					// A checked exception: wrapped, so that the template rolls back
					throw new Checked(e);
				}
			});
		} catch (Checked e) {
			throw e.wrapped;
		}
	}

	@FunctionalInterface
	interface Work<T> {
		T run() throws PersistenceException;
	}

	private static final class Checked extends RuntimeException {

		private static final long serialVersionUID = 1L;

		private final transient PersistenceException wrapped;

		Checked(PersistenceException wrapped) {
			super(wrapped);
			this.wrapped = wrapped;
		}
	}

	/**
	 * Inside a guarded change's transaction, after its write: counts the enabled administrators as the change leaves
	 * them, then runs {@link #whileLocked}
	 *
	 * @param lowersAdmins whether the change took an enabled administrator out
	 * @throws HealdanRuleException {@link #LAST_ADMIN} if it leaves none, which rolls it back
	 */
	void checkAdminsLeft(boolean lowersAdmins, long tenantId) throws HealdanRuleException {
		// What LogicalDOC's store wrote through Hibernate, for the count to read
		sessionFactory.getCurrentSession().flush();
		if (lowersAdmins && reads.enabledAdmins(tenantId, null) == 0)
			throw new HealdanRuleException(LAST_ADMIN);
		whileLocked.run();
	}

	/**
	 * @param userId the one person whose row to make, or null for every person's
	 * @param accounts the accounts read, that person's or every person's
	 * @return the rows of the Users list, unsorted
	 */
	private List<PersonRow> rows(long tenantId, Long userId, List<Account> accounts) {
		Map<Long, List<PersonRow.GroupRef>> groups = reads.groups(tenantId, userId);
		Map<Long, String> links = reads.links(userId);
		Map<String, Counter> counters = reads.counters(
				userId != null && accounts.size() == 1 ? PeopleReads.throttleAccount(accounts.get(0).username())
						: null);
		Map<Long, Integer> devices = reads.devices(userId);
		Map<String, SignInProvider> providers = links.isEmpty() ? Map.of() : PeopleReads.providers();
		Throttle throttle = Throttle.now();
		Instant now = Instant.now();
		long admins = adminGroupId(tenantId);

		List<PersonRow> rows = new ArrayList<>();
		for (Account account : accounts) {
			List<PersonRow.GroupRef> listed = groups.getOrDefault(account.id(), List.of());
			String provider = links.get(account.id());
			SignsInWith signsInWith = provider != null
					? new SignsInWith(SignsInWith.Kind.PROVIDER, PeopleReads.provider(provider, providers))
					: SignsInWith.PASSWORD;
			Instant blockedUntil = account.enabled()
					? throttle.blockedUntil(counters.get(PeopleReads.throttleAccount(account.username())), now)
					: null;
			PersonStatus status = !account.enabled() ? PersonStatus.DISABLED
					: blockedUntil != null ? PersonStatus.BLOCKED : PersonStatus.ACTIVE;
			rows.add(new PersonRow(account.id(), account.username(), account.name(), account.firstName(),
					account.lastName(), account.email(), listed, signsInWith, status, blockedUntil,
					account.signedIn() ? account.lastLogin() : null, devices.getOrDefault(account.id(), 0),
					account.readOnly(), listed.stream().anyMatch(group -> group.id() == admins)));
		}
		return rows;
	}

	/** The admin group's id in the tenant; -1 for none */
	private static long adminGroupId(long tenantId) {
		try {
			Group group = GroupDAO.get().findByName(ADMIN_GROUP, tenantId);
			return group != null ? group.getId() : -1L;
		} catch (PersistenceException e) {
			throw new IllegalStateException("Can't read the admin group", e);
		}
	}

	private static Comparator<PersonRow> order(PeopleSort sort, boolean descending, List<PersonRow> rows) {
		Comparator<PersonRow> byUsername = Comparator
				.comparing((PersonRow row) -> row.username().toLowerCase(Locale.ROOT)).thenComparingLong(PersonRow::id);
		Comparator<PersonRow> column = switch (sort) {
		case NAME -> byText(PersonRow::name, descending);
		case USERNAME -> byText(PersonRow::username, descending);
		case GROUPS -> {
			// Each person's names are worked out once, not at every comparison
			Map<Long, String[]> names = new HashMap<>();
			rows.forEach(row -> names.put(row.id(), groupsShown(row)));
			Comparator<String[]> groupByGroup = Arrays::compare;
			yield Comparator.comparing((PersonRow row) -> names.get(row.id()),
					Comparator.nullsLast(directed(groupByGroup, descending)));
		}
		case SIGNS_IN_WITH -> directed(Comparator.comparing(UserAdministration::providerLabel,
				Comparator.nullsFirst(Comparator.<String>naturalOrder())), descending);
		case STATUS -> directed(Comparator.comparing((PersonRow row) -> STATUS_ORDER.indexOf(row.status())), descending);
		case LAST_SIGN_IN -> Comparator.comparing(PersonRow::lastSignIn,
				Comparator.nullsLast(directed(Comparator.<Instant>naturalOrder(), descending)));
		case DEVICES -> directed(Comparator.comparingInt(PersonRow::devices), descending);
		case FIRST_NAME -> byText(PersonRow::firstName, descending);
		case LAST_NAME -> byText(PersonRow::lastName, descending);
		case EMAIL -> byText(PersonRow::email, descending);
		};
		return column.thenComparing(byUsername);
	}

	/** The groups the list names for a person, as it shows them, in lower case: all theirs but Everyone; null for none */
	private static String[] groupsShown(PersonRow row) {
		String[] names = row.groups().stream().map(PersonRow.GroupRef::name)
				.filter(name -> !HealdanConstants.EVERYONE_GROUP.equals(name)).map(UserAdministration::lower)
				.toArray(String[]::new);
		return names.length == 0 ? null : names;
	}

	/** The label of a person's sign-in provider, in lower case; null for a password account */
	private static String providerLabel(PersonRow row) {
		SignsInWith.Provider provider = row.signsInWith().provider();
		return provider != null ? lower(provider.label()) : null;
	}

	/** Text as it sorts: in lower case, without the whitespace at either end, which no list shows; null for none */
	private static String lower(String text) {
		return text != null ? text.strip().toLowerCase(Locale.ROOT) : null;
	}

	/**
	 * @param text a row's text in a column, null for none
	 * @param descending true for the highest first
	 * @return the rows by it, ignoring case and the whitespace at either end, those with none last whichever the order
	 */
	static <T> Comparator<T> byText(Function<T, String> text, boolean descending) {
		return Comparator.comparing((T row) -> lower(text.apply(row)),
				Comparator.nullsLast(directed(Comparator.<String>naturalOrder(), descending)));
	}

	static <T> Comparator<T> directed(Comparator<T> comparator, boolean descending) {
		return descending ? comparator.reversed() : comparator;
	}

	/**
	 * @param provider whether it's a provider account ({@link #providerAccount})
	 * @return the refusals a person's page shows the reader
	 */
	private Person.Refusals refusals(PersonRow row, boolean provider, User reader) {
		boolean admin = ADMIN_ACCOUNT.equals(row.username());
		boolean self = row.id() == reader.getId();
		boolean lastAdmin = row.admin() && row.status() != PersonStatus.DISABLED
				&& reads.enabledAdmins(reader.getTenantId(), row.id()) == 0;
		// An action that would change nothing is refused nothing: a disabled account's Disable
		String disable = row.status() == PersonStatus.DISABLED ? null
				: admin ? DISABLE_ADMIN : self ? DISABLE_YOURSELF : lastAdmin ? LAST_ADMIN : null;
		String delete = admin ? DELETE_ADMIN
				: self ? DELETE_YOURSELF
						: row.status() != PersonStatus.DISABLED ? DELETE_ENABLED
								: renameRefusal(row.id(), row.username());
		String reset = provider ? RESET_PROVIDER : self ? RESET_YOURSELF : null;
		String leaveAdmin = !row.admin() ? null
				: admin ? ADMIN_STAYS : self ? LEAVE_ADMIN_YOURSELF : lastAdmin ? LAST_ADMIN : null;
		return new Person.Refusals(disable, null, delete, reset, leaveAdmin);
	}

	/**
	 * Whether the account signs in through a sign-in provider, and so has no password here: Reset Password refuses it,
	 * and its page shows no password change. Unlinking makes it a password account again.
	 *
	 * @param source how the account was made
	 */
	static boolean providerAccount(UserSource source) {
		return source != UserSource.DEFAULT;
	}

	/** @throws HealdanRuleException for a provider account, or one's own */
	private static void checkResettable(User user, User actor) throws HealdanRuleException {
		if (providerAccount(user.getSource()))
			throw new HealdanRuleException(RESET_PROVIDER);
		if (user.getId() == actor.getId())
			throw new HealdanRuleException(RESET_YOURSELF);
	}

	/** Sets a temporary password, which has to change at the next sign-in, as LogicalDOC's admin password does */
	private static void setPassword(User user, String password) throws PersistenceException {
		try {
			user.setDecodedPassword(password);
		} catch (NoSuchAlgorithmException e) {
			throw new PersistenceException("Couldn't set a temporary password", e);
		}
		user.setPasswordChanged(new Date());
		user.setRepass("");
		user.setPasswordExpired(true);
	}

	/**
	 * Emails the temporary password, once its change has committed
	 *
	 * @return null if the mail server took it, else why it wasn't emailed
	 */
	private static NotEmailed email(User user, String password) {
		return switch (TemporaryPasswords.email(new TemporaryPasswords.Pending(user, password))) {
		case EMAILED -> null;
		case NOT_SET_UP -> NotEmailed.NOT_SET_UP;
		case NO_EMAIL -> NotEmailed.NO_EMAIL;
		case NOT_TAKEN -> NotEmailed.NOT_TAKEN;
		};
	}

	/** A change's history, naming the administrator who made it */
	private static UserHistory history(User actor, UserEvent event) {
		UserHistory history = new UserHistory();
		history.setEvent(event);
		history.setAuthor(actor.getUsername());
		history.setComment("By " + actor.getUsername() + " in the Admin app");
		return history;
	}

	/**
	 * @return the groups, in the order listed
	 * @throws IllegalArgumentException for a group listed twice, or a null one
	 */
	private static Set<Long> distinct(List<Long> ids) {
		Set<Long> groups = new LinkedHashSet<>();
		if (ids == null)
			return groups;
		for (Long id : ids) {
			if (id == null)
				throw new IllegalArgumentException("A group is null");
			if (!groups.add(id))
				throw new IllegalArgumentException("Group " + id + " is listed twice");
		}
		return groups;
	}

	/**
	 * @throws HealdanRuleException {@link #NO_GROUP} for a group that isn't a live group of the tenant, or is a
	 *         person's own
	 */
	private void checkGroups(Set<Long> groupIds, long tenantId) throws PersistenceException {
		if (groupIds.isEmpty())
			return;
		Set<Long> listed = reads.listedGroupIds(tenantId, groupIds);
		if (!listed.containsAll(groupIds))
			throw new HealdanRuleException(NO_GROUP);
	}

	/**
	 * Whether another account has the username, in any case, deleted and system accounts included, as LogicalDOC
	 * compares a new account's
	 */
	private boolean taken(String username) {
		return reads.usernameTaken(username);
	}

	/** The groups' names, by name ignoring case, for the record */
	private String groupNames(Set<Long> groupIds) {
		if (groupIds.isEmpty())
			return null;
		return reads.groupNames(groupIds).stream().sorted(String.CASE_INSENSITIVE_ORDER)
				.collect(Collectors.joining(", "));
	}

	/** Whether a commit failed on a unique index, SQLState 23505 */
	static boolean uniqueViolation(Throwable e) {
		for (Throwable t = e; t != null && t != t.getCause(); t = t.getCause())
			if (t instanceof SQLException sql && "23505".equals(sql.getSQLState()))
				return true;
		return false;
	}

	private static void changed(Map<String, Change> changes, String field, String before, String after) {
		if (!Objects.equals(before, after))
			changes.put(field, new Change(before, after));
	}

	private static String blankless(String text) {
		return StringUtils.isBlank(text) ? null : text;
	}

	private static Instant instant(Date date) {
		return date != null ? date.toInstant() : null;
	}
}
