// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.settings;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.logicaldoc.core.PersistenceException;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.healdan.HealdanRuleException;
import com.logicaldoc.healdan.admin.AdminArea;
import com.logicaldoc.healdan.admin.AdminEvent;
import com.logicaldoc.healdan.admin.AdminEvent.Change;
import com.logicaldoc.healdan.admin.AdminEvents;
import com.logicaldoc.healdan.admin.FieldRefusal;
import com.logicaldoc.healdan.docnumber.DocNumberCounter;
import com.logicaldoc.healdan.matter.MatterNumbering;
import com.logicaldoc.healdan.matter.NumberingMode;
import com.logicaldoc.healdan.profile.ProfileSchema;
import com.logicaldoc.healdan.setting.HealdanSettings;
import com.logicaldoc.healdan.setting.SettingRules;
import com.logicaldoc.healdan.setting.SettingRules.Problem;
import com.logicaldoc.util.spring.Context;

/**
 * Settings &gt; Firm (Admin app Stage 2 spec section 7.3): what a matter is called, matter numbers, the default Class,
 * the next doc # and the Recent lists' window. Its checks and words are the Classic Interface's Healdan Settings', from
 * the classes that own them ({@link SettingRules}, {@link MatterNumbering#checkMode}, {@link ProfileSchema}), and its
 * reads and writes go through {@link HealdanSettings}, {@link MatterNumbering} and {@link DocNumberCounter}, so the two
 * can't disagree. A save collects every field's refusal before it throws.
 */
@Service
public class FirmSettingsService {

	/** The page's name, the record's target name */
	public static final String PAGE = "Firm";

	/** Raise..., in the administration record */
	public static final String RAISED = "settings.next-document-number-raised";

	private final HealdanSettings settings;

	private final MatterNumbering numbering;

	private final DocNumberCounter counter;

	private final SettingsSave saver;

	private final AdminEvents events;

	/** One Raise at a time */
	private final Object raising = new Object();

	@Autowired
	public FirmSettingsService(HealdanSettings settings, MatterNumbering numbering, DocNumberCounter counter,
			SettingsSave saver, AdminEvents events) {
		this.settings = settings;
		this.numbering = numbering;
		this.counter = counter;
		this.saver = saver;
		this.events = events;
	}

	/**
	 * @return the bean in the application context
	 */
	public static FirmSettingsService get() {
		return Context.get(FirmSettingsService.class);
	}

	/**
	 * @return the settings as stored now, the next doc # as the counter has it
	 */
	public FirmSettings read() {
		return new FirmSettings(settings.matterLabel(), settings.matterLabelPlural(), settings.numberingMode().name(),
				settings.defaultClass(), counter.peekNext(), settings.recentMattersDays());
	}

	/**
	 * @return the Class options the default Class is one of, in their order
	 */
	public List<String> classOptions() {
		return ProfileSchema.get().classOptions();
	}

	/**
	 * @return one line for each matter number two clients share, such as {@code 1: 998.1, 999.1}, which refuse
	 *         firm-wide numbering; empty if there is none
	 */
	public List<String> numberingClashes() {
		return numbering.systemWideClashes();
	}

	/**
	 * Saves the page, all or none. Labels and the default Class are stripped. The next doc # isn't saved here
	 * ({@link #raiseNextDocumentNumber}). A save that changes nothing isn't recorded.
	 *
	 * @param page the page's values
	 * @param actor who saves
	 * @throws FieldRefusal naming every field refused, with the Classic Interface's words; nothing is written
	 * @throws PersistenceException error at data layer
	 */
	public void save(FirmSettings page, User actor) throws PersistenceException {
		Objects.requireNonNull(page, "page");
		Objects.requireNonNull(actor, "actor");
		String label = StringUtils.strip(page.matterLabel());
		String plural = StringUtils.strip(page.matterLabelPlural());
		String docClass = StringUtils.strip(page.defaultClass());

		List<FieldRefusal.Field> refused = new ArrayList<>();
		check(refused, "matterLabel", SettingRules.label(label, "singular"));
		Problem pluralProblem = SettingRules.label(plural, "plural");
		check(refused, "matterLabelPlural", pluralProblem);
		Problem modeProblem = SettingRules.mode(page.numbering());
		NumberingMode mode = null;
		if (modeProblem == null) {
			mode = SettingRules.toMode(page.numbering());
			modeProblem = clash(mode);
		}
		check(refused, "numbering", modeProblem);
		check(refused, "defaultClass", SettingRules.defaultClass(docClass, classOptions()));
		// A refused plural isn't the window's name: the stored one is
		check(refused, "recentDays",
				SettingRules.recentDays(page.recentDays(), pluralProblem == null ? plural : settings.matterLabelPlural()));
		if (!refused.isEmpty())
			throw new FieldRefusal(refused);

		FirmSettings wanted = new FirmSettings(label, plural, mode.name(), docClass, 0, page.recentDays());
		Map<String, String> hd = new LinkedHashMap<>();
		hd.put(HealdanSettings.MATTER_LABEL, label);
		hd.put(HealdanSettings.MATTER_LABEL_PLURAL, plural);
		hd.put(HealdanSettings.CLASS_DEFAULT, docClass);
		hd.put(HealdanSettings.RECENT_MATTERS_DAYS, Integer.toString(page.recentDays()));
		NumberingMode newMode = mode;
		saver.save(PAGE, hd, Map.of(), () -> changes(read(), wanted), actor, () -> {
			/*
			 * The Default Class checked again too, under the lock a Class's rename and removal take
			 * (SettingsSave.alone): one that ended while this waited leaves the Class checked above out of the list
			 */
			Problem stale = SettingRules.defaultClass(docClass, classOptions());
			if (stale != null)
				throw new FieldRefusal(List.of(new FieldRefusal.Field("defaultClass", stale.code(), stale.message())));
			try {
				// Checked again here, as a clash may have come since; first, so a refusal leaves the template alone
				numbering.setMode(newMode);
			} catch (HealdanRuleException e) {
				throw new FieldRefusal(List.of(new FieldRefusal.Field("numbering", FieldRefusal.INVALID,
						e.getMessage())));
			}
			// As the Classic save does: the profile's matter attribute takes the singular label
			SettingRules.labelMatterAttribute(label);
		});
	}

	/**
	 * Follows a Class's rename (Settings &gt; Properties): the Default Class becomes the new name if it was the old one,
	 * in the caller's transaction, which the rename holds under {@link SettingsSave#alone}. The rename records it.
	 *
	 * @param from the Class's old name
	 * @param to its new name
	 * @return true if the Default Class was the old name, and is now the new one
	 */
	public boolean renameDefaultClass(String from, String to) {
		Objects.requireNonNull(to, "to");
		if (!Objects.equals(from, settings.defaultClass()))
			return false;
		settings.set(HealdanSettings.CLASS_DEFAULT, to);
		return true;
	}

	/**
	 * @param docClass a Class
	 * @return true if it's the Default Class
	 */
	public boolean isDefaultClass(String docClass) {
		return Objects.equals(docClass, defaultClass());
	}

	/**
	 * @return the Default Class, read once for a whole list
	 */
	public String defaultClass() {
		return settings.defaultClass();
	}

	/**
	 * Raise...: makes the next doc # higher, never lower, through {@link DocNumberCounter#raiseNext}, and records it.
	 *
	 * @param to the number the next document gets
	 * @param actor who raises it
	 * @return the next doc # now
	 * @throws FieldRefusal ({@code nextDocumentNumber}) if the number isn't above the next one now, or is above
	 *         {@link SettingRules#MAX_NEXT_DOC_NUMBER}
	 */
	public long raiseNextDocumentNumber(long to, User actor) throws FieldRefusal {
		Objects.requireNonNull(actor, "actor");
		synchronized (raising) {
			long current = counter.peekNext();
			refuse(SettingRules.nextDocNumber(to, current, false));
			try {
				counter.raiseNext(to);
			} catch (HealdanRuleException e) {
				// Documents took numbers past it meanwhile
				refuse(SettingRules.nextDocNumber(to, counter.peekNext(), false));
				throw new FieldRefusal(List.of(new FieldRefusal.Field("nextDocumentNumber",
						FieldRefusal.OUT_OF_RANGE, e.getMessage())));
			}
			// The counter commits on its own connection
			events.recordAfter(new AdminEvent(AdminArea.SETTINGS, RAISED,
					SettingsSave.TARGET_KIND, null, PAGE,
					Map.of("nextDocumentNumber", new Change(Long.toString(current), Long.toString(to)))), actor);
			return counter.peekNext();
		}
	}

	/** @return the fields that differ, by the page's names, but the next doc #, which the page doesn't save */
	private static Map<String, Change> changes(FirmSettings before, FirmSettings after) {
		Map<String, Change> changes = new LinkedHashMap<>();
		changed(changes, "matterLabel", before.matterLabel(), after.matterLabel());
		changed(changes, "matterLabelPlural", before.matterLabelPlural(), after.matterLabelPlural());
		changed(changes, "numbering", before.numbering(), after.numbering());
		changed(changes, "defaultClass", before.defaultClass(), after.defaultClass());
		changed(changes, "recentDays", Integer.toString(before.recentDays()), Integer.toString(after.recentDays()));
		return changes;
	}

	private static void changed(Map<String, Change> changes, String field, String before, String after) {
		if (!Objects.equals(before, after))
			changes.put(field, new Change(before, after));
	}

	/** @return MatterNumbering's refusal of the mode, or null */
	private Problem clash(NumberingMode mode) {
		try {
			numbering.checkMode(mode);
			return null;
		} catch (HealdanRuleException e) {
			return new Problem(FieldRefusal.INVALID, e.getMessage());
		}
	}

	private static void check(List<FieldRefusal.Field> refused, String field, Problem problem) {
		if (problem != null)
			refused.add(new FieldRefusal.Field(field, problem.code(), problem.message()));
	}

	private static void refuse(Problem problem) throws FieldRefusal {
		if (problem != null)
			throw new FieldRefusal(List.of(new FieldRefusal.Field("nextDocumentNumber", problem.code(),
					problem.message())));
	}
}
