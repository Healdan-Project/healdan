// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.signin;

import java.net.URI;
import java.net.URISyntaxException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.function.Supplier;
import java.util.regex.Pattern;

import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.logicaldoc.core.PersistenceException;
import com.logicaldoc.core.security.user.Group;
import com.logicaldoc.core.security.user.GroupDAO;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.core.security.user.UserDAO;
import com.logicaldoc.healdan.HealdanRuleException;
import com.logicaldoc.healdan.setting.HealdanSettings;
import com.logicaldoc.healdan.util.StorableText;
import com.logicaldoc.healdan.util.Transactions;
import com.logicaldoc.util.spring.Context;

/**
 * The sign-in providers an admin set up, and the options that go with them
 * (M4, spec section 10). They are kept in {@code hd_setting} under
 * {@code signin.<id>.<name>}, with {@code signin.providers} listing the ids in
 * the order of their buttons, and the group maps in {@code hd_signin_group}.
 * <p>
 * Nothing is cached, so a change takes effect at once, with no restart. The
 * client secret is sealed by {@link SecretBox} and never leaves it except
 * through {@link #secret}, which the code that calls the provider uses; it is
 * never logged.
 */
@Component
public class SignInProviders {

	/** What a provider's id looks like: it appears in the sign-in address, so it can't change */
	public static final Pattern ID = Pattern.compile("[a-z0-9-]{1,32}");

	/** The environment variable that lets providers be reached over plain HTTP, which only the smoke overlay sets */
	static final String ALLOW_HTTP_VARIABLE = "HEALDAN_SIGNIN_ALLOW_HTTP";

	/** Reads the variable, as production does */
	static final Supplier<String> ENVIRONMENT = () -> System.getenv(ALLOW_HTTP_VARIABLE);

	/** Where {@link #httpAllowed()} reads the variable; {@code SignInTestHooks} replaces it in tests */
	static volatile Supplier<String> allowHttpSetting = ENVIRONMENT;

	static final String PROVIDERS = "signin.providers";

	static final String PASSWORD_LABEL = "signin.password.label";

	static final String ADMIN_ALERT = "signin.adminAlert";

	static final String ADMIN_ALERT_RECIPIENTS = "signin.adminAlert.recipients";

	/** How many minutes pass between a device token's checks with its provider, an {@code hd_setting} row */
	public static final String RECHECK_MINUTES = "signin.recheck.minutes";

	public static final String DEFAULT_PASSWORD_LABEL = "Sign In with a Password";

	public static final int DEFAULT_RECHECK_MINUTES = 480;

	private static final String DEFAULT_RECIPIENT = "admin";

	private static final String LABEL = "label";

	private static final String PRESET = "preset";

	private static final String ENABLED = "enabled";

	private static final String ISSUER = "issuer";

	private static final String CLIENT_ID = "clientId";

	private static final String CLIENT_SECRET = "clientSecret";

	/** The names of the settings that hold a client secret, sealed, as an SQL pattern */
	static final String SECRET_SETTINGS = "signin.%." + CLIENT_SECRET;

	private static final String IDENTITY_CLAIM = "claim.identity";

	private static final String USERNAME_CLAIM = "claim.username";

	private static final String EMAIL_CLAIM = "claim.email";

	private static final String GROUPS_CLAIM = "claim.groups";

	private static final String LINK_BY_EMAIL = "linkByEmail";

	/** When the Admin app's Check last ran, as {@code signin.<id>.checked}; {@link #checkedKey} */
	private static final String CHECKED = "checked";

	/**
	 * Ids a provider can't have: {@code done} names a page of the sign-in
	 * address, where a provider's id would be, and {@code password} and
	 * {@code recheck} are where Healdan's own options are kept
	 * ({@code signin.password.label}, {@code signin.recheck.minutes}), even
	 * while their rows are missing
	 */
	public static final Set<String> RESERVED_IDS = Set.of("done", "password", "recheck");

	private static final int MAX_LABEL = 60;

	private static final int MAX_CLAIM = 100;

	private static final int MAX_CLIENT_ID = 255;

	private static final int MAX_ISSUER = 1000;

	/**
	 * The most bytes a client secret may have in UTF-8, as it's sealed: 1000
	 * characters of letters and digits, fewer in a script that takes more bytes
	 * a character. Sealed, it's at most 1375 characters, well within the
	 * setting's 4000.
	 */
	static final int MAX_SECRET_BYTES = 1000;

	/** The width of {@code hd_signin_group.hd_value} */
	private static final int MAX_GROUP_VALUE = 255;

	/**
	 * Claims some providers let people change, which can't name the person
	 * (ruling R34): changing one would hand another person's linked account to
	 * them. Compared ignoring case.
	 */
	static final Set<String> MUTABLE_CLAIMS = Set.of("email", "preferred_username", "upn", "unique_name", "name",
			"nickname");

	/**
	 * A recipient a refusal may quote: what a username usually is, and nothing
	 * the Sign-In tab, which shows a refusal as HTML, could read as markup
	 */
	private static final Pattern QUOTABLE_RECIPIENT = Pattern.compile("[A-Za-z0-9._@+-]{1,100}");

	private static final Logger log = LoggerFactory.getLogger(SignInProviders.class);

	/**
	 * Refuses a typed client secret while Healdan's secret key file is missing
	 * and stored values are sealed with it, until the administrator confirms a
	 * new key (ruling R37). Nothing is saved.
	 */
	public static final class SecretKeyMissing extends HealdanRuleException {

		private static final long serialVersionUID = 1L;

		private final long sealed;

		SecretKeyMissing(long sealed, Throwable cause) {
			super("Healdan's secret key file is missing, and %s sealed with it. Restore it from a backup and save again, or make a new key."
					.formatted(sealed == 1 ? "1 stored value is" : sealed + " stored values are"), cause);
			this.sealed = sealed;
		}

		/**
		 * @return how many stored values are sealed with the missing key
		 */
		public long sealed() {
			return sealed;
		}
	}

	/**
	 * Refuses a change of the identity claim, or of the issuer but for a
	 * trailing slash, while accounts are linked to the provider (rulings R21
	 * and R33), so that a caller can tell this refusal from the others
	 */
	public static final class LinkedChange extends HealdanRuleException {

		private static final long serialVersionUID = 1L;

		LinkedChange(String message) {
			super(message);
		}
	}

	private final HealdanSettings settings;

	private final SecretBox box;

	private final SignInIdentityDAO identities;

	private final SignInGroupDAO groupMaps;

	@Autowired
	public SignInProviders(HealdanSettings settings, SecretBox box, SignInIdentityDAO identities,
			SignInGroupDAO groupMaps) {
		this.settings = settings;
		this.box = box;
		this.identities = identities;
		this.groupMaps = groupMaps;
	}

	/**
	 * @return the bean in the application context
	 */
	public static SignInProviders get() {
		return Context.get(SignInProviders.class);
	}

	/**
	 * @return true if the environment variable {@code HEALDAN_SIGNIN_ALLOW_HTTP}
	 *         is {@code true}, which lets providers be reached over plain HTTP.
	 *         Only the smoke overlay sets it; production never does.
	 */
	public static boolean httpAllowed() {
		return "true".equalsIgnoreCase(StringUtils.strip(allowHttpSetting.get()));
	}

	/**
	 * The redirect address of a provider, which an admin registers at it and
	 * the sign-in pages send it (spec section 5.2, step 6): one per provider,
	 * so a callback always knows which provider it expects.
	 *
	 * @param base the server's public address, with its path and no slash at
	 *        the end ({@code PublicAddress.Address.base})
	 * @param id the provider's id
	 * @return {@code <base>/api/signin/<id>/callback}
	 */
	public static URI callback(String base, String id) {
		return URI.create(base + "/api/signin/" + id + "/callback");
	}

	/**
	 * @return every provider, in the order of their buttons
	 */
	public List<SignInProvider> all() {
		return ids().stream().map(this::read).toList();
	}

	/**
	 * @return the providers people can sign in through: those that are on and
	 *         have an issuer, a client id and a secret that can be opened. A
	 *         lost key turns a provider off rather than failing (spec section
	 *         13).
	 */
	public List<SignInProvider> enabled() {
		return all().stream().filter(SignInProvider::usable).toList();
	}

	/**
	 * @param id a provider's id, possibly null
	 * @return the provider, or empty if there is none with that id
	 */
	public Optional<SignInProvider> find(String id) {
		return ids().contains(id) ? Optional.of(read(id)) : Optional.empty();
	}

	/**
	 * @param id a provider's id, possibly null
	 * @return the provider's client secret, opened; null if there is none or it
	 *         can't be opened, such as after the key was lost
	 */
	public String secret(String id) {
		return id == null ? null : box.open(settings.get(key(id, CLIENT_SECRET)));
	}

	/**
	 * Checks an id a new provider could be added under, as {@link #save} does
	 * when it adds one. The Sign-In tab's Add calls it, so that it refuses an id
	 * before the form is filled in, and refuses an id a provider already has
	 * rather than change that provider.
	 *
	 * @param id the id, possibly null
	 * @throws HealdanRuleException if it isn't an id, or a provider, a setting
	 *         or a page already uses it
	 */
	public synchronized void checkNewId(String id) throws HealdanRuleException {
		checkId(id);
		if (ids().contains(id))
			throw alreadyUsed(id);
		checkUnused(id);
	}

	/**
	 * @param id a provider's id
	 * @return the setting that holds when the Admin app's Check of the provider
	 *         last ran, an ISO-8601 instant
	 */
	public static String checkedKey(String id) {
		return key(id, CHECKED);
	}

	/**
	 * @param id a provider's id
	 * @return the setting that holds whether that Check found no problem
	 */
	public static String checkedOkKey(String id) {
		return checkedKey(id) + ".ok";
	}

	/**
	 * @param id a provider's id
	 * @return the setting that holds its client secret, sealed: a new value
	 *         whenever a secret is typed, even the one stored, as each seal
	 *         differs
	 */
	public static String secretKey(String id) {
		return key(id, CLIENT_SECRET);
	}

	/**
	 * Adds a provider, if no provider has its id, or else changes it. Every
	 * value is checked before any is written, so a refusal changes nothing. A
	 * new provider starts with no group map, whatever rows are under its id.
	 * A change of the issuer (exactly, as the ID tokens' {@code iss} is
	 * matched), of the client id, or a client secret typed, even the one
	 * stored, deletes the last Check ({@link #checkedKey}), which was of other
	 * values, so neither screen shows an outcome for values never checked.
	 *
	 * @param p the provider; {@code hasSecret} is ignored
	 * @param newSecret the client secret to keep, sealed; null or blank keeps the
	 *        one stored, which a new provider doesn't have
	 * @throws PersistenceException error at data layer
	 * @throws HealdanRuleException if a value isn't acceptable, the identity
	 *         claim is one people can change (ruling R34), or the identity
	 *         claim or the issuer would change while accounts are linked
	 *         (rulings R21 and R33, a {@link LinkedChange}, checked after the
	 *         values themselves); the message names the field, for the
	 *         person who typed it, and never quotes the label, which the
	 *         Sign-In tab would show as HTML; a {@link SecretKeyMissing} if a
	 *         new secret can't be sealed with no key while stored values are
	 *         sealed
	 */
	public void save(SignInProvider p, String newSecret) throws PersistenceException {
		save(p, newSecret, false);
	}

	/**
	 * Adds or changes a provider, as {@link #save(SignInProvider, String)}
	 * does
	 *
	 * @param p the provider; {@code hasSecret} is ignored
	 * @param newSecret the client secret to keep, sealed; null or blank keeps
	 *        the one stored
	 * @param newKey whether the administrator confirmed making a new key for
	 *        the new secret, should the key file be missing while stored values
	 *        are sealed with it (ruling R37)
	 * @throws PersistenceException error at data layer
	 * @throws HealdanRuleException as {@link #save(SignInProvider, String)}
	 *         refuses
	 */
	public synchronized void save(SignInProvider p, String newSecret, boolean newKey) throws PersistenceException {
		String id = p == null ? null : p.id();
		checkId(id);
		List<String> ids = ids();
		boolean adding = !ids.contains(id);
		if (adding)
			checkUnused(id);

		String label = required(p.label(), "label", MAX_LABEL);
		String issuer = checkIssuer(p.issuer());
		String clientId = required(p.clientId(), "client id", MAX_CLIENT_ID);
		String identityClaim = required(p.identityClaim(), "identity claim", MAX_CLAIM);
		String mutable = identityClaim.toLowerCase(Locale.ROOT);
		if (MUTABLE_CLAIMS.contains(mutable))
			throw refuse(("The identity claim can't be %s: some providers let people change it, so it could hand one "
					+ "person's account to another. Use a claim that never changes, such as sub or oid.")
					.formatted(mutable));
		String usernameClaim = required(p.usernameClaim(), "username claim", MAX_CLAIM);
		String emailClaim = required(p.emailClaim(), "email claim", MAX_CLAIM);
		String groupsClaim = required(p.groupsClaim(), "groups claim", MAX_CLAIM);
		Preset preset = p.preset() == null ? Preset.OTHER : p.preset();
		boolean connectionChanges = false;
		if (!adding) {
			SignInProvider current = read(id);
			// What the last Check was of: the issuer as stored, the client id, and the secret, which is sealed, so any
			// typed is a change
			connectionChanges = !issuer.equals(current.issuer()) || !clientId.equals(current.clientId())
					|| StringUtils.isNotBlank(newSecret);
			// A changed identity claim would make every linked person a new identity (ruling R21). A link is the
			// provider's id and the identity, with no issuer, so a new issuer would map the links onto whoever the
			// new one's identities are (ruling R33); a trailing slash, which the issuer must match exactly, can be
			// put right.
			boolean claimChanges = !identityClaim.equals(current.identityClaim());
			boolean issuerChanges = !withoutTrailingSlash(issuer).equals(withoutTrailingSlash(current.issuer()));
			if (claimChanges || issuerChanges) {
				int linked = identities.countLinked(id);
				if (linked > 0)
					throw new LinkedChange(
							"The %s can't change while the provider %s has %s linked. Unlink its accounts first."
									.formatted(claimChanges ? "identity claim" : "issuer address", id,
											linked == 1 ? "1 account" : linked + " accounts"));
			}
		}
		String sealed = sealedSecret(id, newSecret, newKey);

		// A new provider starts with no group map. Rows already under its id belong to nobody (the provider
		// they were saved for is gone), and the map is the gate and the grant, so they must not be adopted.
		if (adding) {
			int stale = groupMaps.findByProvider(id).size();
			if (stale > 0) {
				groupMaps.replace(id, List.of());
				log.warn("Dropped {} group map rows left under the id of the new sign-in provider {}", stale, id);
			}
		}

		settings.set(key(id, LABEL), label);
		settings.set(key(id, PRESET), preset.key());
		settings.set(key(id, ENABLED), Boolean.toString(p.enabled()));
		settings.set(key(id, ISSUER), issuer);
		settings.set(key(id, CLIENT_ID), clientId);
		if (sealed != null)
			settings.set(key(id, CLIENT_SECRET), sealed);
		settings.set(key(id, IDENTITY_CLAIM), identityClaim);
		settings.set(key(id, USERNAME_CLAIM), usernameClaim);
		settings.set(key(id, EMAIL_CLAIM), emailClaim);
		settings.set(key(id, GROUPS_CLAIM), groupsClaim);
		settings.set(key(id, LINK_BY_EMAIL), Boolean.toString(p.linkByEmail()));
		if (connectionChanges) {
			settings.delete(checkedKey(id));
			settings.delete(checkedOkKey(id));
		}
		// Last, so that a provider is listed only once all of it is there
		if (adding) {
			List<String> listed = new ArrayList<>(ids);
			listed.add(id);
			settings.set(PROVIDERS, String.join(",", listed));
		}
		log.info("Sign-in provider {} {}", id, adding ? "added" : "saved");
	}

	/**
	 * Adds or changes a provider, as {@link #save(SignInProvider, String,
	 * boolean)} does, and replaces its group map, as {@link #saveGroups} does,
	 * in one transaction: if either fails, neither is saved, so a failed add
	 * leaves no settings under the id to refuse it as in use, and a failed
	 * change leaves the provider as it was. The Sign-In tab's Save calls it.
	 *
	 * @param p the provider; {@code hasSecret} is ignored
	 * @param newSecret the client secret to keep, sealed; null or blank keeps
	 *        the one stored
	 * @param newKey whether the administrator confirmed making a new key for
	 *        the new secret (ruling R37)
	 * @param mappings the new group map
	 * @throws PersistenceException error at data layer
	 * @throws HealdanRuleException as {@link #save(SignInProvider, String)} and
	 *         {@link #saveGroups} refuse
	 */
	public synchronized void save(SignInProvider p, String newSecret, boolean newKey, List<GroupMapping> mappings)
			throws PersistenceException {
		Transactions.run(new TransactionTemplate(Context.get(PlatformTransactionManager.class)), () -> {
			save(p, newSecret, newKey);
			saveGroups(p.id(), mappings);
			return null;
		});
	}

	/**
	 * Turn Off: stops people signing in through a provider by writing its
	 * {@code enabled} setting alone, so it always works, even for a provider
	 * whose stored values {@link #save} would refuse now, such as a plain
	 * {@code http://} issuer kept from when the server took one (Admin app
	 * Stage 2, owner's ruling). The secret, the group map and the last Check
	 * stay. Turning one on is a save, which checks every value again.
	 *
	 * @param id the provider's id
	 * @throws HealdanRuleException if there is no such provider
	 */
	public synchronized void turnOff(String id) throws HealdanRuleException {
		if (id == null || !ids().contains(id))
			throw refuse("That provider doesn't exist.");
		settings.set(key(id, ENABLED), Boolean.toString(false));
		log.info("Sign-in provider {} turned off", id);
	}

	/**
	 * Removes a provider that has no linked accounts: every setting of it and its
	 * group map go, and its id leaves the list. The rows that record which
	 * accounts it once linked stay, as history.
	 *
	 * @param id the provider's id
	 * @throws PersistenceException error at data layer
	 * @throws HealdanRuleException if there is no such provider, or accounts are
	 *         still linked to it
	 */
	public synchronized void remove(String id) throws PersistenceException {
		List<String> ids = ids();
		if (id == null || !ids.contains(id))
			throw refuse("That provider doesn't exist.");
		int linked = identities.countLinked(id);
		if (linked > 0)
			throw refuse("The provider %s still has %s linked. Unlink its accounts first.".formatted(id,
					linked == 1 ? "1 account" : linked + " accounts"));

		groupMaps.replace(id, List.of());
		for (String name : settings.names(prefix(id)))
			settings.delete(name);
		// Last, so that a failure leaves the provider listed, to be removed again
		List<String> left = new ArrayList<>(ids);
		left.remove(id);
		settings.set(PROVIDERS, String.join(",", left));
		log.info("Sign-in provider {} removed", id);
	}

	/**
	 * Puts the providers' buttons in a new order. A provider the list leaves out
	 * goes after the others, in its old order, so a stale list can't drop one.
	 *
	 * @param ids the providers' ids in the new order
	 * @throws HealdanRuleException if the list names a provider that doesn't
	 *         exist, or one twice
	 */
	public synchronized void reorder(List<String> ids) throws HealdanRuleException {
		if (ids == null)
			throw refuse("The list of providers is missing.");
		List<String> current = ids();
		Set<String> ordered = new LinkedHashSet<>();
		for (String id : ids) {
			if (!current.contains(id))
				throw refuse("The list names a provider that doesn't exist.");
			if (!ordered.add(id))
				throw refuse("The list names a provider twice.");
		}
		ordered.addAll(current);
		settings.set(PROVIDERS, String.join(",", ordered));
	}

	/**
	 * @param id a provider's id
	 * @return its group map, by provider group and then Healdan group. It holds
	 *         the rows of groups that were deleted too, for the tab to show.
	 * @throws PersistenceException error at data layer
	 */
	public List<GroupMapping> groups(String id) throws PersistenceException {
		if (id == null)
			return List.of();
		return groupMaps.findByProvider(id).stream().map(row -> new GroupMapping(row.getValue(), row.getGroupId()))
				.toList();
	}

	/**
	 * Replaces a provider's group map. The values are stripped and a repeated
	 * row is kept once. If any row is refused, the map stays as it was.
	 *
	 * @param id the provider's id
	 * @param mappings the new map
	 * @throws PersistenceException error at data layer
	 * @throws HealdanRuleException if there is no such provider, a value is
	 *         blank, too long or can't be stored, or a group doesn't exist or is
	 *         a person's own group
	 */
	public synchronized void saveGroups(String id, List<GroupMapping> mappings) throws PersistenceException {
		// Rows for an id nobody has would be adopted by the provider added under it later; the lock keeps
		// this from running between the steps of remove
		if (id == null || !ids().contains(id))
			throw refuse("That provider doesn't exist.");
		List<GroupMapping> clean = checkGroups(mappings);

		List<SignInGroup> rows = new ArrayList<>();
		for (GroupMapping mapping : clean) {
			SignInGroup row = new SignInGroup();
			row.setValue(mapping.value());
			row.setGroupId(mapping.groupId());
			rows.add(row);
		}
		groupMaps.replace(id, rows);
	}

	/**
	 * Checks a group map as {@link #saveGroups} does, without saving it, so a
	 * caller that saves a provider and its map together can refuse a bad map
	 * before it saves anything.
	 *
	 * @param mappings the map
	 * @return the map as it would be saved: its values stripped, and a repeated
	 *         row kept once
	 * @throws PersistenceException error at data layer
	 * @throws HealdanRuleException if the map is missing, a value is blank, too
	 *         long or can't be stored, or a group doesn't exist or is a
	 *         person's own group
	 */
	public List<GroupMapping> checkGroups(List<GroupMapping> mappings) throws PersistenceException {
		if (mappings == null)
			throw refuse("The group map is missing.");

		Set<GroupMapping> clean = new LinkedHashSet<>();
		Set<Long> found = new LinkedHashSet<>();
		for (GroupMapping mapping : mappings) {
			String value = required(mapping.value(), "provider group's value", MAX_GROUP_VALUE);
			if (!found.contains(mapping.groupId())) {
				Group group = GroupDAO.get().findById(mapping.groupId());
				if (group == null)
					throw refuse("There is no Healdan group with id %d.".formatted(mapping.groupId()));
				// The groups Security > Groups lists; a person's own group is hidden there and isn't one to map
				if (group.getType() == Group.Type.USER)
					throw refuse("The group with id %d is a person's own group, which can't be mapped."
							.formatted(mapping.groupId()));
				found.add(mapping.groupId());
			}
			clean.add(new GroupMapping(value, mapping.groupId()));
		}
		return List.copyOf(clean);
	}

	/**
	 * @return the label of the link to sign in with a password
	 */
	public String passwordLabel() {
		return StringUtils.defaultIfBlank(StringUtils.strip(settings.get(PASSWORD_LABEL)), DEFAULT_PASSWORD_LABEL);
	}

	/**
	 * @return true if the recipients are emailed when {@code admin} signs in with
	 *         its password
	 */
	public boolean adminAlert() {
		return "true".equalsIgnoreCase(StringUtils.strip(settings.get(ADMIN_ALERT)));
	}

	/**
	 * @return the usernames to email, {@code admin} if the setting is missing, and
	 *         nobody if an admin emptied it
	 */
	public List<String> adminAlertRecipients() {
		String value = settings.get(ADMIN_ALERT_RECIPIENTS);
		if (value == null)
			return List.of(DEFAULT_RECIPIENT);
		return Arrays.stream(value.split(",")).map(String::strip).filter(name -> !name.isEmpty()).distinct().toList();
	}

	/**
	 * @return how many minutes pass between a device token's checks with its
	 *         provider, 480 by default and when the setting isn't a number
	 *         from 0
	 */
	public int recheckMinutes() {
		try {
			int minutes = Integer.parseInt(StringUtils.strip(settings.get(RECHECK_MINUTES)));
			return minutes >= 0 ? minutes : DEFAULT_RECHECK_MINUTES;
		} catch (NumberFormatException e) {
			return DEFAULT_RECHECK_MINUTES;
		}
	}

	/**
	 * Takes a username out of the admin sign-in alert's recipients, in the caller's transaction, as the Admin app's
	 * Delete does for the account it deletes, so the next account given the username doesn't get the alert. A missing
	 * setting means {@code admin} alone, which is never deleted, so it's left as it is.
	 *
	 * @param username an account's username, matched in any case
	 * @return the recipients before, or null when the username wasn't one of them
	 */
	public List<String> dropAdminAlertRecipient(String username) {
		if (settings.get(ADMIN_ALERT_RECIPIENTS) == null)
			return null;
		List<String> before = adminAlertRecipients();
		List<String> after = before.stream().filter(name -> !name.equalsIgnoreCase(username)).toList();
		if (after.size() == before.size())
			return null;
		settings.set(ADMIN_ALERT_RECIPIENTS, String.join(",", after));
		return before;
	}

	/**
	 * Saves the options that aren't a provider's. Every value is checked before
	 * any is written.
	 *
	 * @param passwordLabel the label of the link to sign in with a password
	 * @param adminAlert whether to email the recipients when {@code admin} signs
	 *        in with its password
	 * @param recipients the usernames to email; blank names are left out
	 * @throws PersistenceException error at data layer
	 * @throws HealdanRuleException if the label is blank, too long or can't be
	 *         stored, a recipient isn't a user, or the alert is on with no
	 *         recipient
	 */
	public void saveOptions(String passwordLabel, boolean adminAlert, List<String> recipients)
			throws PersistenceException {
		String label = required(passwordLabel, "password link's label", MAX_LABEL);
		List<String> names = new ArrayList<>();
		for (String entry : recipients == null ? List.<String>of() : recipients) {
			String name = StringUtils.strip(entry);
			if (StringUtils.isEmpty(name))
				continue;
			User user = UserDAO.get().getUser(name);
			if (user == null)
				// Shown as HTML in the Sign-In tab: quoted only if nothing in it could be markup
				throw refuse(QUOTABLE_RECIPIENT.matcher(name).matches()
						? "'%s' isn't a user, so it can't get the alert.".formatted(name)
						: "A recipient isn't a user, so it can't get the alert. Check the recipients' usernames.");
			if (!names.contains(user.getUsername()))
				names.add(user.getUsername());
		}
		if (adminAlert && names.isEmpty())
			throw refuse("Name at least one recipient for the alert.");

		settings.set(PASSWORD_LABEL, label);
		settings.set(ADMIN_ALERT, Boolean.toString(adminAlert));
		settings.set(ADMIN_ALERT_RECIPIENTS, String.join(",", names));
	}

	private static String key(String id, String name) {
		return prefix(id) + name;
	}

	private static String prefix(String id) {
		return "signin." + id + ".";
	}

	private static HealdanRuleException refuse(String message) {
		return new HealdanRuleException(message);
	}

	private static void checkId(String id) throws HealdanRuleException {
		if (id == null || !ID.matcher(id).matches())
			throw refuse("A provider's id can have only lower-case letters, digits and hyphens, and at most "
					+ "32 characters.");
	}

	/** An id is also where its settings are, and the address of the pages around the providers' */
	private void checkUnused(String id) throws HealdanRuleException {
		if (RESERVED_IDS.contains(id) || !settings.names(prefix(id)).isEmpty())
			throw alreadyUsed(id);
	}

	private static HealdanRuleException alreadyUsed(String id) {
		return refuse("The id '%s' is already used. Choose another.".formatted(id));
	}

	/** The ids in {@code signin.providers}, in order, leaving out any that aren't ids */
	private List<String> ids() {
		Set<String> ids = new LinkedHashSet<>();
		String list = settings.get(PROVIDERS);
		if (list != null)
			for (String entry : list.split(",")) {
				String id = entry.strip();
				if (ID.matcher(id).matches())
					ids.add(id);
			}
		return new ArrayList<>(ids);
	}

	private SignInProvider read(String id) {
		Preset preset = Preset.of(settings.get(key(id, PRESET)));
		// Whether the secret opens, not the secret: listing providers, as the public GET /server does, opens none
		return new SignInProvider(id, preset, setting(id, LABEL, preset.label()), flag(id, ENABLED, true),
				optional(id, ISSUER), optional(id, CLIENT_ID), box.opens(settings.get(key(id, CLIENT_SECRET))),
				setting(id, IDENTITY_CLAIM, preset.identityClaim()), setting(id, USERNAME_CLAIM, preset.usernameClaim()),
				setting(id, EMAIL_CLAIM, preset.emailClaim()), setting(id, GROUPS_CLAIM, preset.groupsClaim()),
				flag(id, LINK_BY_EMAIL, preset.linkByEmail()));
	}

	private String optional(String id, String name) {
		return StringUtils.trimToNull(settings.get(key(id, name)));
	}

	private String setting(String id, String name, String defaultValue) {
		return StringUtils.defaultIfBlank(StringUtils.strip(settings.get(key(id, name))), defaultValue);
	}

	private boolean flag(String id, String name, boolean defaultValue) {
		String value = StringUtils.strip(settings.get(key(id, name)));
		return StringUtils.isEmpty(value) ? defaultValue : "true".equalsIgnoreCase(value);
	}

	/**
	 * @param value what was typed
	 * @param field the field's name in plain words, for the refusal
	 * @param max the most characters it may have
	 * @return the value, stripped
	 * @throws HealdanRuleException if it's blank, too long, or has a character
	 *         Healdan can't keep
	 */
	private static String required(String value, String field, int max) throws HealdanRuleException {
		String text = StringUtils.strip(value);
		if (StringUtils.isEmpty(text))
			throw refuse("The %s can't be empty.".formatted(field));
		if (text.length() > max)
			throw refuse("The %s can't be longer than %d characters.".formatted(field, max));
		if (!StorableText.holds(text))
			throw refuse("The %s can't contain %s.".formatted(field, StorableText.CANT_KEEP));
		return text;
	}

	/**
	 * @return the issuer address, stripped but otherwise as typed: it is compared
	 *         exactly with the {@code iss} of the ID tokens, so a trailing slash
	 *         matters
	 */
	private static String checkIssuer(String value) throws HealdanRuleException {
		String issuer = StringUtils.strip(value);
		if (StringUtils.isEmpty(issuer))
			throw refuse("The issuer address can't be empty.");
		if (issuer.length() > MAX_ISSUER)
			throw refuse("The issuer address can't be longer than %d characters.".formatted(MAX_ISSUER));
		URI uri;
		try {
			uri = new URI(issuer);
		} catch (URISyntaxException e) {
			throw refuse("The issuer address isn't a valid address.");
		}
		if (!uri.isAbsolute() || StringUtils.isEmpty(uri.getHost()))
			throw refuse("The issuer address must be a full address, such as https://login.example/realm.");
		if (uri.getRawQuery() != null || uri.getRawFragment() != null)
			throw refuse("The issuer address can't have a query or a fragment.");
		if (uri.getRawUserInfo() != null)
			throw refuse("The issuer address can't have a user name or password in it.");
		boolean https = "https".equalsIgnoreCase(uri.getScheme());
		boolean http = "http".equalsIgnoreCase(uri.getScheme());
		if (!https && !(http && httpAllowed()))
			throw refuse("The issuer address must start with https://.");
		return issuer;
	}

	/** @return the issuer address without the slashes it ends with; empty for none */
	private static String withoutTrailingSlash(String issuer) {
		return StringUtils.stripEnd(StringUtils.defaultString(issuer), "/");
	}

	/**
	 * @param newKey whether the administrator confirmed a new key, should there
	 *        be none while stored values are sealed
	 * @return the new secret sealed; null to keep the one stored
	 * @throws HealdanRuleException if there is neither; a
	 *         {@link SecretKeyMissing} if there is no key, stored values are
	 *         sealed, and {@code newKey} is false
	 */
	private String sealedSecret(String id, String newSecret, boolean newKey) throws HealdanRuleException {
		if (StringUtils.isBlank(newSecret)) {
			if (StringUtils.isBlank(settings.get(key(id, CLIENT_SECRET))))
				throw refuse("The client secret can't be empty.");
			return null;
		}
		String secret = newSecret.strip();
		// The bytes that are sealed, not the characters typed: a character can take up to four of them
		if (secret.getBytes(StandardCharsets.UTF_8).length > MAX_SECRET_BYTES)
			throw refuse(("The client secret can't be longer than %d characters, or fewer in a script that takes "
					+ "more than one byte a character.").formatted(MAX_SECRET_BYTES));
		try {
			// Only an administrator who confirmed it makes a new key over sealed values: the file may only be missing
			// for a while, and a new key would leave every other value unreadable (ruling R37)
			return newKey ? box.sealWithNewKey(secret) : box.seal(secret);
		} catch (SecretBox.KeyMissingException e) {
			throw new SecretKeyMissing(e.sealed(), e);
		} catch (IllegalStateException e) {
			// The message holds no secret, and neither does this one
			throw new HealdanRuleException("The client secret couldn't be kept, because Healdan couldn't read or "
					+ "make its secret key file. Ask whoever runs the server to check the configuration folder.", e);
		}
	}
}
