// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.settings;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;

import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.logicaldoc.core.PersistenceException;
import com.logicaldoc.core.security.Tenant;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.healdan.admin.AdminEvent.Change;
import com.logicaldoc.healdan.admin.FieldRefusal;
import com.logicaldoc.healdan.setting.HealdanSettings;
import com.logicaldoc.healdan.setting.SettingRules;
import com.logicaldoc.healdan.setting.SettingRules.Problem;
import com.logicaldoc.healdan.signin.SignInProviders;
import com.logicaldoc.healdan.token.ApiTokens;
import com.logicaldoc.util.spring.Context;

/**
 * Settings &gt; Passwords and Sessions (Admin app Stage 2 spec section 7.4): LogicalDOC's password rules, Forgot Your
 * Password? and the idle sign-out, in {@code context.properties} (through {@link LogicalDocSettings}, read as
 * LogicalDOC reads them, with its defaults), and Healdan's device sign-ins, provider re-check and API origins, in
 * {@code hd_setting} (through {@link HealdanSettings} and {@link SignInProviders}). The device days and origins are
 * checked by {@link SettingRules}, as the Classic Interface's Healdan Settings checks them, and a lower maximum
 * shortens the device sign-ins already made, through {@link ApiTokens#capLifetime}, as the Classic save does.
 * <p>
 * The four "must include" switches and "refuse a password used before" sit over LogicalDOC's counts: off writes 0; on
 * keeps a stored count above 0 and turns a 0 into 1 (a password used before: LogicalDOC's shipped 3, as 1 would only
 * refuse the password in use). LogicalDOC's {@code password.sequence}, {@code password.occurrence},
 * {@code password.checklogin} (shown as {@code checkAtSignIn}, read-only) and {@code security.user.maxinactivity} are
 * never written. A save collects every field's refusal before it throws.
 */
@Service
public class AccessSettingsService {

	/** The page's name, the record's target name */
	public static final String PAGE = "Passwords and Sessions";

	/** A password's minimum length */
	public static final String PASSWORD_SIZE = Tenant.DEFAULT_NAME + ".password.size";

	/** How many upper-case letters a password must include */
	public static final String PASSWORD_UPPERCASE = Tenant.DEFAULT_NAME + ".password.uppercase";

	/** How many lower-case letters */
	public static final String PASSWORD_LOWERCASE = Tenant.DEFAULT_NAME + ".password.lowercase";

	/** How many digits */
	public static final String PASSWORD_DIGIT = Tenant.DEFAULT_NAME + ".password.digit";

	/** How many symbols */
	public static final String PASSWORD_SPECIAL = Tenant.DEFAULT_NAME + ".password.special";

	/** After how many days a password expires, 0 never */
	public static final String PASSWORD_TTL = Tenant.DEFAULT_NAME + ".password.ttl";

	/** How many of a person's last passwords are refused, 0 none */
	public static final String PASSWORD_HISTORY = Tenant.DEFAULT_NAME + ".password.enforcehistory";

	/** Whether a stored password that no longer meets the rules must be changed at sign-in; read-only here */
	public static final String PASSWORD_CHECK_LOGIN = Tenant.DEFAULT_NAME + ".password.checklogin";

	/** Whether the sign-in page offers Forgot Your Password? */
	public static final String LOST_PASSWORD_SHOW = Tenant.DEFAULT_NAME + ".gui.lostpassword.show";

	/** After how many idle minutes a browser's session ends */
	public static final String SESSION_TIMEOUT = Tenant.DEFAULT_NAME + ".session.timeout";

	/** The shortest minimum length the page takes */
	public static final int MIN_PASSWORD_LENGTH = 8;

	/** The longest minimum length the page takes */
	public static final int MAX_PASSWORD_LENGTH = 64;

	/** The most days a password may last */
	public static final int MAX_EXPIRE_DAYS = 3650;

	/** The shortest idle sign-out, in minutes */
	public static final int MIN_IDLE_MINUTES = 5;

	/** The shortest time between a provider sign-in's checks, in minutes */
	public static final int MIN_RECHECK_MINUTES = 1;

	/** How many past passwords are refused when the switch is turned on from none: LogicalDOC's shipped value */
	static final int HISTORY_WHEN_TURNED_ON = 3;

	/*
	 * LogicalDOC's own defaults where the file has no value, as HibernateUserDAO and PasswordGenerator read them
	 */
	private static final int CE_SIZE = 8;

	private static final int CE_UPPERCASE = 2;

	private static final int CE_LOWERCASE = 2;

	private static final int CE_DIGIT = 1;

	private static final int CE_SPECIAL = 1;

	private static final int CE_TTL = 90;

	private static final int CE_HISTORY = 10;

	private final HealdanSettings settings;

	private final SignInProviders providers;

	private final ApiTokens tokens;

	private final SettingsSave saver;

	@Autowired
	public AccessSettingsService(HealdanSettings settings, SignInProviders providers, ApiTokens tokens,
			SettingsSave saver) {
		this.settings = settings;
		this.providers = providers;
		this.tokens = tokens;
		this.saver = saver;
	}

	/**
	 * @return the bean in the application context
	 */
	public static AccessSettingsService get() {
		return Context.get(AccessSettingsService.class);
	}

	/**
	 * @return the settings as stored now, each missing one as the code that reads it takes it; an idle sign-out
	 *         LogicalDOC doesn't apply (none, or 0 or less) reads as 0
	 */
	public AccessSettings read() {
		return new AccessSettings(LogicalDocSettings.getInt(PASSWORD_SIZE, CE_SIZE),
				LogicalDocSettings.getInt(PASSWORD_UPPERCASE, CE_UPPERCASE) > 0,
				LogicalDocSettings.getInt(PASSWORD_LOWERCASE, CE_LOWERCASE) > 0,
				LogicalDocSettings.getInt(PASSWORD_DIGIT, CE_DIGIT) > 0,
				LogicalDocSettings.getInt(PASSWORD_SPECIAL, CE_SPECIAL) > 0,
				LogicalDocSettings.getInt(PASSWORD_TTL, CE_TTL),
				LogicalDocSettings.getInt(PASSWORD_HISTORY, CE_HISTORY) > 0, flag(LOST_PASSWORD_SHOW, true),
				flag(PASSWORD_CHECK_LOGIN, false), Math.max(0, LogicalDocSettings.getInt(SESSION_TIMEOUT, 0)),
				settings.apiTokenIdleDays(), settings.apiTokenMaxDays(), providers.recheckMinutes(),
				settings.apiCorsOrigins());
	}

	/**
	 * Saves the page, all or none, then shortens the device sign-ins that would outlast the maximum saved. The page's
	 * {@code checkAtSignIn} is ignored. Origins are stripped, blank ones dropped and each kept once. A save that
	 * changes nothing isn't recorded.
	 *
	 * @param page the page's values
	 * @param actor who saves
	 * @throws FieldRefusal naming every field refused; nothing is written
	 * @throws SettingsSave.NotSaved if {@code context.properties} couldn't be written; nothing is changed
	 * @throws PersistenceException error at data layer
	 */
	public void save(AccessSettings page, User actor) throws PersistenceException {
		Objects.requireNonNull(page, "page");
		Objects.requireNonNull(actor, "actor");
		List<FieldRefusal.Field> refused = new ArrayList<>();
		if (page.minLength() < MIN_PASSWORD_LENGTH || page.minLength() > MAX_PASSWORD_LENGTH)
			refused.add(new FieldRefusal.Field("minLength", FieldRefusal.OUT_OF_RANGE,
					"A password's minimum length must be between %d and %d characters.".formatted(MIN_PASSWORD_LENGTH,
							MAX_PASSWORD_LENGTH)));
		if (page.expireDays() < 0 || page.expireDays() > MAX_EXPIRE_DAYS)
			refused.add(new FieldRefusal.Field("expireDays", FieldRefusal.OUT_OF_RANGE,
					"Passwords must expire after between 1 and %d days, or 0 for never.".formatted(MAX_EXPIRE_DAYS)));
		if (page.idleMinutes() < MIN_IDLE_MINUTES)
			refused.add(new FieldRefusal.Field("idleMinutes", FieldRefusal.OUT_OF_RANGE,
					"A browser must be signed out after at least %d idle minutes.".formatted(MIN_IDLE_MINUTES)));
		Problem idle = SettingRules.apiIdleDays(page.deviceIdleDays());
		check(refused, "deviceIdleDays", idle);
		Problem max = SettingRules.apiMaxDays(page.deviceMaxDays());
		if (max == null && idle == null)
			max = SettingRules.apiDaysOrder(page.deviceIdleDays(), page.deviceMaxDays());
		check(refused, "deviceMaxDays", max);
		if (page.recheckMinutes() < MIN_RECHECK_MINUTES)
			refused.add(new FieldRefusal.Field("recheckMinutes", FieldRefusal.OUT_OF_RANGE,
					"A provider sign-in must be checked again after at least %d minute."
							.formatted(MIN_RECHECK_MINUTES)));
		List<String> origins = new ArrayList<>();
		check(refused, "apiOrigins", origins(page.apiOrigins(), origins));
		if (!refused.isEmpty())
			throw new FieldRefusal(refused);

		AccessSettings wanted = new AccessSettings(page.minLength(), page.upper(), page.lower(), page.digit(),
				page.symbol(), page.expireDays(), page.refuseUsedBefore(), page.offerForgot(), false,
				page.idleMinutes(), page.deviceIdleDays(), page.deviceMaxDays(), page.recheckMinutes(),
				List.copyOf(origins));
		Map<String, String> hd = new LinkedHashMap<>();
		hd.put(HealdanSettings.API_TOKEN_IDLE_DAYS, Integer.toString(wanted.deviceIdleDays()));
		hd.put(HealdanSettings.API_TOKEN_MAX_DAYS, Integer.toString(wanted.deviceMaxDays()));
		hd.put(SignInProviders.RECHECK_MINUTES, Integer.toString(wanted.recheckMinutes()));
		hd.put(HealdanSettings.API_CORS_ORIGINS, String.join(", ", wanted.apiOrigins()));
		Map<String, String> ld = new LinkedHashMap<>();
		ld.put(PASSWORD_SIZE, Integer.toString(wanted.minLength()));
		ld.put(PASSWORD_UPPERCASE, count(PASSWORD_UPPERCASE, CE_UPPERCASE, wanted.upper(), 1));
		ld.put(PASSWORD_LOWERCASE, count(PASSWORD_LOWERCASE, CE_LOWERCASE, wanted.lower(), 1));
		ld.put(PASSWORD_DIGIT, count(PASSWORD_DIGIT, CE_DIGIT, wanted.digit(), 1));
		ld.put(PASSWORD_SPECIAL, count(PASSWORD_SPECIAL, CE_SPECIAL, wanted.symbol(), 1));
		ld.put(PASSWORD_TTL, Integer.toString(wanted.expireDays()));
		ld.put(PASSWORD_HISTORY,
				count(PASSWORD_HISTORY, CE_HISTORY, wanted.refuseUsedBefore(), HISTORY_WHEN_TURNED_ON));
		ld.put(LOST_PASSWORD_SHOW, Boolean.toString(wanted.offerForgot()));
		ld.put(SESSION_TIMEOUT, Integer.toString(wanted.idleMinutes()));
		saver.save(PAGE, hd, ld, () -> changes(read(), wanted), actor);

		// A lower maximum applies to the device sign-ins already made too, as the Classic save does
		tokens.capLifetime(wanted.deviceMaxDays());
	}

	/** @return a LogicalDOC flag of the default tenant's, read as LogicalDOC reads it */
	private static boolean flag(String key, boolean fallback) {
		return Context.get().getConfig().getBoolean(key, fallback);
	}

	/**
	 * @return the count to store under a switch: 0 when off; when on, the count stored now if above 0, else
	 *         {@code turnedOn}
	 */
	private static String count(String key, int fallback, boolean on, int turnedOn) {
		if (!on)
			return "0";
		int stored = LogicalDocSettings.getInt(key, fallback);
		return Integer.toString(stored > 0 ? stored : turnedOn);
	}

	/**
	 * Takes the origins as the page writes them into {@code into}
	 *
	 * @return why one is refused, or null
	 */
	private static Problem origins(List<String> given, List<String> into) {
		Set<String> origins = new LinkedHashSet<>();
		for (String entry : given == null ? List.<String>of() : given) {
			String origin = StringUtils.strip(StringUtils.defaultString(entry));
			if (origin.isEmpty())
				continue;
			Problem problem = SettingRules.origin(origin);
			if (problem != null)
				return problem;
			origins.add(origin);
		}
		into.addAll(origins);
		return null;
	}

	/** @return the fields that differ, by the page's names, but {@code checkAtSignIn}, which a save never writes */
	private static Map<String, Change> changes(AccessSettings before, AccessSettings after) {
		Map<String, Change> changes = new LinkedHashMap<>();
		changed(changes, "minLength", before.minLength(), after.minLength());
		changed(changes, "upper", before.upper(), after.upper());
		changed(changes, "lower", before.lower(), after.lower());
		changed(changes, "digit", before.digit(), after.digit());
		changed(changes, "symbol", before.symbol(), after.symbol());
		changed(changes, "expireDays", before.expireDays(), after.expireDays());
		changed(changes, "refuseUsedBefore", before.refuseUsedBefore(), after.refuseUsedBefore());
		changed(changes, "offerForgot", before.offerForgot(), after.offerForgot());
		changed(changes, "idleMinutes", before.idleMinutes(), after.idleMinutes());
		changed(changes, "deviceIdleDays", before.deviceIdleDays(), after.deviceIdleDays());
		changed(changes, "deviceMaxDays", before.deviceMaxDays(), after.deviceMaxDays());
		changed(changes, "recheckMinutes", before.recheckMinutes(), after.recheckMinutes());
		changed(changes, "apiOrigins", String.join(", ", before.apiOrigins()), String.join(", ", after.apiOrigins()));
		return changes;
	}

	private static void changed(Map<String, Change> changes, String field, Object before, Object after) {
		String was = String.valueOf(before);
		String is = String.valueOf(after);
		if (!was.equals(is))
			changes.put(field, new Change(was, is));
	}

	private static void check(List<FieldRefusal.Field> refused, String field, Problem problem) {
		if (problem != null)
			refused.add(new FieldRefusal.Field(field, problem.code(), problem.message()));
	}
}
