// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.settings;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Pattern;

import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import com.logicaldoc.core.PersistenceException;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.healdan.admin.AdminEvent.Change;
import com.logicaldoc.healdan.admin.FieldRefusal;
import com.logicaldoc.healdan.setting.HealdanSettings;
import com.logicaldoc.healdan.setting.SettingRules;
import com.logicaldoc.healdan.setting.SettingRules.Problem;
import com.logicaldoc.healdan.util.StorableText;
import com.logicaldoc.util.spring.Context;

/**
 * Settings &gt; Documents (Admin app Stage 2 spec section 7.5): filing's limits, which are LogicalDOC's
 * ({@code default.upload.maxsize}, {@code default.upload.disallow}, {@code default.gui.preview.maxfilesize} in
 * {@code context.properties}, through {@link LogicalDocSettings}), and copying's, downloading's and removing's, which
 * are Healdan's ({@code copy.maxDocuments}, {@code zip.maxDocuments}, {@code zip.maxBytes} and
 * {@code trash.removedDays} in {@code hd_setting}, through {@link HealdanSettings}). A save collects every field's
 * refusal before it throws.
 */
@Service
public class DocumentSettingsService {

	/** The page's name, the record's target name */
	public static final String PAGE = "Documents";

	/** CE's largest file, in MB, when {@code upload.maxsize} isn't set, as its UploadServlet and Healdan's Uploads */
	static final int DEFAULT_LARGEST_FILE_MB = 10;

	/** A file type as written: an extension's characters, no dot, space or comma */
	private static final Pattern TYPE = Pattern.compile("[^\\s.,]+");

	private final HealdanSettings settings;

	private final SettingsSave saver;

	@Autowired
	public DocumentSettingsService(HealdanSettings settings, SettingsSave saver) {
		this.settings = settings;
		this.saver = saver;
	}

	/**
	 * @return the bean in the application context
	 */
	public static DocumentSettingsService get() {
		return Context.get(DocumentSettingsService.class);
	}

	/**
	 * @return the settings as stored now; each missing one as the code that reads it takes it
	 */
	public DocumentSettings read() {
		return new DocumentSettings(LogicalDocSettings.getInt(LogicalDocSettings.UPLOAD_MAX_SIZE, DEFAULT_LARGEST_FILE_MB),
				stored(LogicalDocSettings.get(LogicalDocSettings.UPLOAD_DISALLOW)),
				LogicalDocSettings.getInt(LogicalDocSettings.PREVIEW_MAX_FILE_SIZE, 0), settings.copyMaxDocuments(),
				settings.zipMaxDocuments(), settings.zipMaxBytes(), settings.trashRemovedDays());
	}

	/**
	 * Saves the page, all or none. The refused types are trimmed, lower-cased and taken without their dots, once each,
	 * in their order. A save that changes nothing isn't recorded.
	 *
	 * @param page the page's values
	 * @param actor who saves
	 * @throws FieldRefusal naming every field refused; nothing is written
	 * @throws SettingsSave.NotSaved if {@code context.properties} couldn't be written; nothing is changed
	 * @throws PersistenceException error at data layer
	 */
	public void save(DocumentSettings page, User actor) throws PersistenceException {
		Objects.requireNonNull(page, "page");
		Objects.requireNonNull(actor, "actor");
		List<FieldRefusal.Field> refused = new ArrayList<>();
		if (page.largestFileMb() < 1)
			refused.add(new FieldRefusal.Field("largestFileMb", FieldRefusal.OUT_OF_RANGE,
					"The largest file must be at least 1 MB."));
		List<String> types = new ArrayList<>();
		Problem typesProblem = types(page.refusedTypes(), stored(LogicalDocSettings.get(LogicalDocSettings.UPLOAD_DISALLOW)),
				types);
		if (typesProblem != null)
			refused.add(new FieldRefusal.Field("refusedTypes", typesProblem.code(), typesProblem.message()));
		if (page.previewLargestMb() < 0)
			refused.add(new FieldRefusal.Field("previewLargestMb", FieldRefusal.OUT_OF_RANGE,
					"The largest Office file to preview must be 0 MB (no limit) or more."));
		if (page.copyMaxDocuments() < 1)
			refused.add(new FieldRefusal.Field("copyMaxDocuments", FieldRefusal.OUT_OF_RANGE,
					"A copy must be allowed at least 1 document."));
		if (page.zipMaxDocuments() < 1)
			refused.add(new FieldRefusal.Field("zipMaxDocuments", FieldRefusal.OUT_OF_RANGE,
					"A ZIP must be allowed at least 1 document."));
		if (page.zipMaxBytes() < 1)
			refused.add(new FieldRefusal.Field("zipMaxBytes", FieldRefusal.OUT_OF_RANGE,
					"A ZIP must be allowed at least 1 byte."));
		Problem days = SettingRules.trashDays(page.removedDays());
		if (days != null)
			refused.add(new FieldRefusal.Field("removedDays", days.code(), days.message()));
		if (!refused.isEmpty())
			throw new FieldRefusal(refused);

		DocumentSettings wanted = new DocumentSettings(page.largestFileMb(), List.copyOf(types),
				page.previewLargestMb(), page.copyMaxDocuments(), page.zipMaxDocuments(), page.zipMaxBytes(),
				page.removedDays());
		Map<String, String> hd = new LinkedHashMap<>();
		hd.put(HealdanSettings.COPY_MAX_DOCUMENTS, Integer.toString(wanted.copyMaxDocuments()));
		hd.put(HealdanSettings.ZIP_MAX_DOCUMENTS, Integer.toString(wanted.zipMaxDocuments()));
		hd.put(HealdanSettings.ZIP_MAX_BYTES, Long.toString(wanted.zipMaxBytes()));
		hd.put(HealdanSettings.TRASH_REMOVED_DAYS, Integer.toString(wanted.removedDays()));
		Map<String, String> ld = new LinkedHashMap<>();
		ld.put(LogicalDocSettings.UPLOAD_MAX_SIZE, Integer.toString(wanted.largestFileMb()));
		ld.put(LogicalDocSettings.UPLOAD_DISALLOW, String.join(",", wanted.refusedTypes()));
		ld.put(LogicalDocSettings.PREVIEW_MAX_FILE_SIZE, Integer.toString(wanted.previewLargestMb()));
		saver.save(PAGE, hd, ld, () -> changes(read(), wanted), actor);
	}

	/**
	 * Takes the types as the page writes them into {@code into}; a type stored already isn't held to
	 * {@link SettingRules#fileText}, as it is what the file gives back
	 *
	 * @return why one is refused, or null
	 */
	private static Problem types(List<String> given, List<String> stored, List<String> into) {
		Set<String> types = new LinkedHashSet<>();
		for (String entry : given == null ? List.<String>of() : given) {
			String type = type(entry);
			if (type.isEmpty())
				continue;
			if (!TYPE.matcher(type).matches() || !StorableText.holds(type))
				return new Problem(FieldRefusal.INVALID,
						"'%s' isn't a file type. Write each as its extension, such as exe.".formatted(entry.strip()));
			Problem file = stored.contains(type) ? null : SettingRules.fileText(type, "A file type");
			if (file != null)
				return file;
			types.add(type);
		}
		into.addAll(types);
		return null;
	}

	/** @return the type stripped, in lower case, without its leading dots */
	private static String type(String entry) {
		return StringUtils.stripStart(StringUtils.strip(StringUtils.defaultString(entry)), ".").strip()
				.toLowerCase(Locale.ROOT);
	}

	/** @return the stored types as the upload reads them: each, once, in lower case, without dots */
	private static List<String> stored(String value) {
		Set<String> types = new LinkedHashSet<>();
		for (String entry : StringUtils.split(StringUtils.defaultString(value), ',')) {
			String type = type(entry);
			if (!type.isEmpty())
				types.add(type);
		}
		return List.copyOf(types);
	}

	private static Map<String, Change> changes(DocumentSettings before, DocumentSettings after) {
		Map<String, Change> changes = new LinkedHashMap<>();
		changed(changes, "largestFileMb", before.largestFileMb(), after.largestFileMb());
		changed(changes, "refusedTypes", String.join(", ", before.refusedTypes()),
				String.join(", ", after.refusedTypes()));
		changed(changes, "previewLargestMb", before.previewLargestMb(), after.previewLargestMb());
		changed(changes, "copyMaxDocuments", before.copyMaxDocuments(), after.copyMaxDocuments());
		changed(changes, "zipMaxDocuments", before.zipMaxDocuments(), after.zipMaxDocuments());
		changed(changes, "zipMaxBytes", before.zipMaxBytes(), after.zipMaxBytes());
		changed(changes, "removedDays", before.removedDays(), after.removedDays());
		return changes;
	}

	private static void changed(Map<String, Change> changes, String field, Object before, Object after) {
		String was = String.valueOf(before);
		String is = String.valueOf(after);
		if (!was.equals(is))
			changes.put(field, new Change(was, is));
	}
}
