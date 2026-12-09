// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.setting;

import java.util.List;
import java.util.regex.Pattern;

import org.apache.commons.lang3.StringUtils;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.logicaldoc.core.PersistenceException;
import com.logicaldoc.core.metadata.Attribute;
import com.logicaldoc.core.metadata.Template;
import com.logicaldoc.core.metadata.TemplateDAO;
import com.logicaldoc.healdan.HealdanConstants;
import com.logicaldoc.healdan.HealdanRuleException;
import com.logicaldoc.healdan.admin.FieldRefusal;
import com.logicaldoc.healdan.matter.NumberingMode;
import com.logicaldoc.healdan.profile.ProfileSchema;
import com.logicaldoc.healdan.profile.ProfileTemplateLock;
import com.logicaldoc.healdan.util.StorableText;
import com.logicaldoc.healdan.util.Transactions;
import com.logicaldoc.util.spring.Context;

/**
 * The rules of Healdan's own settings that both the Classic Interface's Healdan Settings
 * ({@code web.HealdanSettingsServiceImpl}) and the Admin app's Settings pages ({@code admin.settings}) apply, with
 * their words, so that the two can't disagree while both exist (Admin app Stage 2 spec section 8). Each check gives
 * its {@link Problem}, or null when the value is fine; the Classic save throws the first, and a page collects them
 * all. The device sign-in days and the API's origins are Passwords and Sessions' too. The numbering mode's clash rule is {@code MatterNumbering.checkMode}'s, and the next doc #'s lock is
 * {@code DocNumberCounter.raiseNext}'s.
 */
public final class SettingRules {

	/** The longest matter label */
	public static final int MAX_LABEL_LENGTH = 50;

	/** The longest Recent Matters window, in days: ten years */
	public static final int MAX_RECENT_DAYS = 3650;

	/**
	 * The highest next doc #: far above the spec's 999,999,999, well below the counter's overflow and the 2^53 a
	 * browser's number keeps exactly
	 */
	public static final long MAX_NEXT_DOC_NUMBER = 999_999_999_999L;

	/** The longest time removed items are kept, in days */
	public static final int MAX_TRASH_DAYS = 365;

	/** The longest device sign-in lifetime, and the longest it may go unused, in days: ten years */
	public static final int MAX_API_DAYS = 3650;

	/** An origin the API may be called from: scheme, host and optional port, no path */
	private static final Pattern ORIGIN = Pattern.compile("^https?://[A-Za-z0-9.-]+(:[0-9]{1,5})?$");

	/** The highest character LogicalDOC's settings file keeps: it writes one byte a character, as ISO-8859-1 */
	private static final char MAX_FILE_CHAR = '\u00ff';

	/** The start of a value LogicalDOC's settings file reads as base64 ({@code AdvancedProperties.getString}) */
	private static final String FILE_BASE64 = "_b64_";

	private SettingRules() {
	}

	/**
	 * Why a value is refused
	 *
	 * @param code {@link FieldRefusal}'s code for it
	 * @param message the sentence the person sees
	 */
	public record Problem(String code, String message) {
	}

	/**
	 * @param label a matter label, stripped
	 * @param which {@code singular} or {@code plural}, for the message
	 * @return why the label is refused, or null
	 */
	public static Problem label(String label, String which) {
		if (StringUtils.isEmpty(label))
			return new Problem(FieldRefusal.REQUIRED, "The %s label cannot be empty.".formatted(which));
		if (label.length() > MAX_LABEL_LENGTH)
			return new Problem(FieldRefusal.TOO_LONG,
					"The %s label cannot be longer than %d characters.".formatted(which, MAX_LABEL_LENGTH));
		if (!StorableText.holds(label))
			return new Problem(FieldRefusal.INVALID,
					"The %s label cannot contain %s.".formatted(which, StorableText.CANT_KEEP));
		return null;
	}

	/**
	 * @param value a numbering mode's name, as a form sends it
	 * @return why it is refused, or null when {@link #mode} reads it
	 */
	public static Problem mode(String value) {
		if (StringUtils.isBlank(value))
			return new Problem(FieldRefusal.REQUIRED, "Choose a numbering mode.");
		try {
			NumberingMode.valueOf(value.strip());
			return null;
		} catch (IllegalArgumentException e) {
			return new Problem(FieldRefusal.INVALID, "Unknown numbering mode: " + value);
		}
	}

	/**
	 * @param value a numbering mode's name that {@link #mode(String)} took
	 * @return the mode
	 */
	public static NumberingMode toMode(String value) {
		return NumberingMode.valueOf(value.strip());
	}

	/**
	 * @param docClass the default Class, stripped
	 * @param options the Class options, {@code ProfileSchema.classOptions()}
	 * @return why it is refused, or null; with no options, any Class is taken
	 */
	public static Problem defaultClass(String docClass, List<String> options) {
		if (StringUtils.isEmpty(docClass))
			return new Problem(FieldRefusal.REQUIRED, "The default Class cannot be empty.");
		if (!options.isEmpty() && !options.contains(docClass))
			return new Problem(FieldRefusal.INVALID, "The default Class must be one of the Class options.");
		return null;
	}

	/**
	 * @param days how many days the Recent lists look back
	 * @param plural the plural matter label, for the message
	 * @return why it is refused, or null
	 */
	public static Problem recentDays(int days, String plural) {
		if (days < 1 || days > MAX_RECENT_DAYS)
			return new Problem(FieldRefusal.OUT_OF_RANGE,
					"The Recent %s window must be between 1 and %d days.".formatted(plural, MAX_RECENT_DAYS));
		return null;
	}

	/**
	 * @param next the next doc # wanted
	 * @param current the next doc # now
	 * @param sameTaken whether the number now is taken, as the Classic save takes it, leaving the counter as it is;
	 *        the Admin app's Raise asks for a higher one
	 * @return why it is refused, or null
	 */
	public static Problem nextDocNumber(long next, long current, boolean sameTaken) {
		if (next < current || (!sameTaken && next == current))
			return new Problem(FieldRefusal.OUT_OF_RANGE,
					"The next doc # can only be raised. The next document gets #%d.".formatted(current));
		if (next > MAX_NEXT_DOC_NUMBER)
			return new Problem(FieldRefusal.OUT_OF_RANGE,
					"The next doc # can't be higher than %d.".formatted(MAX_NEXT_DOC_NUMBER));
		return null;
	}

	/**
	 * @param days how many days removed items are kept
	 * @return why it is refused, or null
	 */
	public static Problem trashDays(int days) {
		if (days < 1 || days > MAX_TRASH_DAYS)
			return new Problem(FieldRefusal.OUT_OF_RANGE,
					"Removed items must be kept for between 1 and %d days.".formatted(MAX_TRASH_DAYS));
		return null;
	}

	/**
	 * @param days after how many unused days a device's sign-in expires ({@code api.token.idledays})
	 * @return why it is refused, or null
	 */
	public static Problem apiIdleDays(int days) {
		if (days < 1 || days > MAX_API_DAYS)
			return new Problem(FieldRefusal.OUT_OF_RANGE,
					"A device sign-in must expire after between 1 and %d unused days.".formatted(MAX_API_DAYS));
		return null;
	}

	/**
	 * @param days how many days a device's sign-in lasts at most ({@code api.token.maxdays})
	 * @return why it is refused, or null
	 */
	public static Problem apiMaxDays(int days) {
		if (days < 1 || days > MAX_API_DAYS)
			return new Problem(FieldRefusal.OUT_OF_RANGE,
					"A device sign-in must last between 1 and %d days.".formatted(MAX_API_DAYS));
		return null;
	}

	/**
	 * @param idleDays after how many unused days a device's sign-in expires, which {@link #apiIdleDays} took
	 * @param maxDays how many days it lasts at most, which {@link #apiMaxDays} took
	 * @return why the two together are refused, or null
	 */
	public static Problem apiDaysOrder(int idleDays, int maxDays) {
		if (maxDays < idleDays)
			return new Problem(FieldRefusal.OUT_OF_RANGE,
					"A device sign-in can't last fewer days than it may go unused.");
		return null;
	}

	/**
	 * @param origin an origin allowed to call the API, stripped and not empty
	 * @return why it is refused, or null when it's {@code http} or {@code https}, a host and an optional port, with no
	 *         path
	 */
	public static Problem origin(String origin) {
		if (!ORIGIN.matcher(origin).matches())
			return new Problem(FieldRefusal.INVALID,
					"'%s' isn't an origin. Write it as https://host or https://host:port, with no path."
							.formatted(origin));
		return null;
	}

	/**
	 * Whether LogicalDOC's settings file, {@code context.properties}, gives back the text as it was written, for every
	 * text a settings page writes there. CE writes one byte a character ({@code OrderedProperties.store}), so a
	 * character above U+00FF comes back as another; Java's {@code Properties.load} drops a value's leading spaces,
	 * tabs and form feeds; and CE's reads put an environment variable's value for {@code ${NAME}} and decode a value
	 * starting {@code _b64_} ({@code AdvancedProperties}), so a password or a username holding either would be read
	 * as something else, a username of {@code ${DB_PASSWORD}} as the database's password. The Classic Interface's
	 * Healdan Settings writes nothing to the file, so only the Admin app's pages call this. The sentence never quotes
	 * the text, which may be a secret.
	 *
	 * @param text the text as it will be written; null or empty is fine
	 * @param what the field as the sentence names it, first letter capitalised: {@code The password}
	 * @return why the file can't keep it, or null
	 */
	public static Problem fileText(String text, String what) {
		if (StringUtils.isEmpty(text))
			return null;
		char first = text.charAt(0);
		if (first == ' ' || first == '\t' || first == '\f')
			return new Problem(FieldRefusal.INVALID, "%s cannot start with a space or a tab.".formatted(what));
		if (text.startsWith(FILE_BASE64))
			return new Problem(FieldRefusal.INVALID,
					"%s cannot start with %s, which LogicalDOC reads as encoded text.".formatted(what, FILE_BASE64));
		if (text.contains("${"))
			return new Problem(FieldRefusal.INVALID,
					"%s cannot contain ${, which LogicalDOC reads as the start of a variable.".formatted(what));
		if (text.chars().anyMatch(c -> c > MAX_FILE_CHAR))
			return new Problem(FieldRefusal.INVALID,
					"%s cannot contain characters LogicalDOC's settings file can't keep, such as \u20ac or letters "
							.formatted(what) + "outside Western European languages.");
		return null;
	}

	/** What a save that found the profile's template taken throughout its short wait says */
	public static final String TEMPLATE_BUSY = "The properties are being changed just now, so the settings weren't "
			+ "saved. Try again in a moment.";

	/**
	 * Labels the profile's matter attribute with the singular matter label, as a saved label asks. In the caller's
	 * transaction, if one is open, else in one of its own. A label that's the one stored changes nothing and takes
	 * nothing. Another changes the template as stored: the template's row is taken first ({@link ProfileTemplateLock}),
	 * as a custom property's change takes it, and the template read after it, as stored, not as the caller's session
	 * may hold it from before, so neither store loses the other's change. The caller's copy is dropped from its session
	 * to read it so: a caller must not have changed the template before it calls this, as that change would be lost.
	 *
	 * @param label the singular label
	 * @throws HealdanRuleException ({@link #TEMPLATE_BUSY}) if a change of the properties held the template throughout
	 *         the short wait; nothing changed
	 * @throws PersistenceException error at data layer
	 */
	public static void labelMatterAttribute(String label) throws PersistenceException {
		Attribute now = ProfileSchema.get().template().getAttribute(HealdanConstants.ATTR_MATTER);
		if (now == null || label.equals(now.getLabel()))
			return;
		Transactions.run(new TransactionTemplate(Context.get(PlatformTransactionManager.class)), () -> {
			if (!ProfileTemplateLock.get().tryHold())
				throw new HealdanRuleException(TEMPLATE_BUSY);
			/*
			 * Read as stored: the caller's session may hold the template from a read before the row was taken (the
			 * label's comparison above, in the caller's transaction), which another writer may have changed since
			 */
			Long id = HealdanSettings.get().profileTemplateId();
			if (id != null)
				TemplateDAO.get().evict(id);
			Template template = ProfileSchema.get().template();
			Attribute matter = template.getAttribute(HealdanConstants.ATTR_MATTER);
			if (matter != null && !label.equals(matter.getLabel())) {
				matter.setLabel(label);
				TemplateDAO.get().store(template);
			}
			return null;
		});
	}
}
