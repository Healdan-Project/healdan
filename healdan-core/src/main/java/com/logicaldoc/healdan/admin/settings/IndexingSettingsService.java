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
import com.logicaldoc.healdan.setting.SettingRules;
import com.logicaldoc.healdan.setting.SettingRules.Problem;
import com.logicaldoc.healdan.util.StorableText;
import com.logicaldoc.util.spring.Context;

/**
 * Settings &gt; Indexing (Admin app Stage 2 spec section 7.8): which files LogicalDOC indexes and how hard its indexer
 * works. A file the exclude patterns name is saved to be indexed by its properties, but LogicalDOC's Indexer, which
 * checks only the include and exclude patterns, sets it to Skip at its next run; a reindex or Try Again that reaches it
 * first indexes it by its properties alone. A stored number of threads outside 1 to 8, which LogicalDOC's own screen
 * can write, is read as stored, and a save refuses it. Every value is LogicalDOC's, in {@code context.properties} through {@link LogicalDocSettings}: the default
 * tenant's {@code index.includes}, {@code index.excludes}, {@code index.ignorecontenterror},
 * {@code index.skiponerror} and {@code parser.timeout}, and the global {@code index.maxtext} and
 * {@code threadpool.IndexerTask.max}. Each is read again at each use: the patterns by CE's save of a document
 * ({@code HibernateDocumentDAO.setIndexed}) and by Try Again and the reindex ({@code IndexRules}), the two choices by
 * CE's index ({@code DocumentManager}), the time limit at each file's parse ({@code AbstractParser}), the text limit at
 * each entry written ({@code StandardSearchEngine}), and the threads at each run of LogicalDOC's Indexer
 * ({@code AbstractDocumentProcessor}) and at each batch of Healdan's reindex ({@code ReindexWorker}); so a save applies
 * from the next file, with no restart. A save collects every field's refusal before it throws.
 */
@Service
public class IndexingSettingsService {

	/** The page's name, the record's target name */
	public static final String PAGE = "Indexing";

	/**
	 * A file whose text can't be read leaves its document waiting after the error: the Search Index lists it as
	 * failed, LogicalDOC's Indexer tries it again at each run, and Try Again tries it at once (both choices off)
	 */
	public static final String RETRY = "retry";

	/** A file whose text can't be read sets its document to Skip, never indexed until marked again (skip on) */
	public static final String SKIP = "skip";

	/**
	 * A document whose file's text can't be read is indexed by its properties alone, with no text (ignore content
	 * error on; skip on error is left as stored, as it then applies only to a failure to write the index's entry)
	 */
	public static final String PROPERTIES = "properties";

	/** The choices, in the page's order */
	public static final List<String> UNREADABLE_CHOICES = List.of(RETRY, SKIP, PROPERTIES);

	/** The fewest seconds one file's text is read before LogicalDOC gives up (spec section 7.8) */
	public static final int MIN_TIMEOUT_SECONDS = 10;

	/** The most: a day, which no file needs, so more is taken for a slip */
	public static final int MAX_TIMEOUT_SECONDS = 86_400;

	/** The fewest files read at once */
	public static final int MIN_THREADS = 1;

	/** The most files read at once (spec section 7.8) */
	public static final int MAX_THREADS = 8;

	/** A change of the threads needs no restart: LogicalDOC's Indexer and the reindex read it at each run */
	public static final boolean THREADS_NEED_RESTART = false;

	static final String INCLUDES = Tenant.DEFAULT_NAME + ".index.includes";

	static final String EXCLUDES = Tenant.DEFAULT_NAME + ".index.excludes";

	static final String IGNORE_CONTENT_ERROR = Tenant.DEFAULT_NAME + ".index.ignorecontenterror";

	static final String SKIP_ON_ERROR = Tenant.DEFAULT_NAME + ".index.skiponerror";

	static final String TIMEOUT = Tenant.DEFAULT_NAME + ".parser.timeout";

	static final String MAX_TEXT = "index.maxtext";

	static final String THREADS = "threadpool.IndexerTask.max";

	/** CE's time limit when {@code parser.timeout} is missing or unreadable ({@code AbstractParser}) */
	static final int DEFAULT_TIMEOUT_SECONDS = 120;

	/**
	 * The threads when the key is missing or unreadable: what LogicalDOC's Indexer then takes
	 * ({@code AbstractDocumentProcessor}, {@code getInt(..., 1)}), though its file ships with 2
	 */
	static final int DEFAULT_THREADS = 1;

	private final SettingsSave saver;

	@Autowired
	public IndexingSettingsService(SettingsSave saver) {
		this.saver = saver;
	}

	/**
	 * @return the bean in the application context
	 */
	public static IndexingSettingsService get() {
		return Context.get(IndexingSettingsService.class);
	}

	/**
	 * @return the settings as stored now, each missing one as the code that reads it takes it
	 */
	public IndexingSettings read() {
		int timeout = LogicalDocSettings.getInt(TIMEOUT, DEFAULT_TIMEOUT_SECONDS);
		int maxText = LogicalDocSettings.getInt(MAX_TEXT, -1);
		return new IndexingSettings(String.join(", ", patterns(LogicalDocSettings.get(INCLUDES))),
				String.join(", ", patterns(LogicalDocSettings.get(EXCLUDES))), unreadable(),
				Math.max(timeout, 0), Math.max(maxText, 0), LogicalDocSettings.getInt(THREADS, DEFAULT_THREADS),
				THREADS_NEED_RESTART);
	}

	/**
	 * Saves the page, all or none. The patterns are split at commas and stripped, empty ones dropped, each kept once
	 * in its order; a list that reads as the stored one keeps the stored text. A save that changes nothing isn't
	 * recorded. {@code threadsNeedRestart} is ignored.
	 *
	 * @param page the page's values
	 * @param actor who saves
	 * @throws FieldRefusal naming every field refused; nothing is written
	 * @throws SettingsSave.NotSaved if {@code context.properties} couldn't be written; nothing is changed
	 * @throws com.logicaldoc.healdan.HealdanRuleException if {@code context-override.properties} sets a key the save
	 *         changes; nothing is written
	 * @throws PersistenceException error at data layer
	 */
	public void save(IndexingSettings page, User actor) throws PersistenceException {
		Objects.requireNonNull(page, "page");
		Objects.requireNonNull(actor, "actor");
		List<FieldRefusal.Field> refused = new ArrayList<>();
		List<String> includes = new ArrayList<>();
		Problem problem = patterns(page.includes(), LogicalDocSettings.get(INCLUDES), includes);
		if (problem != null)
			refused.add(new FieldRefusal.Field("includes", problem.code(), problem.message()));
		List<String> excludes = new ArrayList<>();
		problem = patterns(page.excludes(), LogicalDocSettings.get(EXCLUDES), excludes);
		if (problem != null)
			refused.add(new FieldRefusal.Field("excludes", problem.code(), problem.message()));
		String unreadable = StringUtils.strip(page.unreadable());
		if (!UNREADABLE_CHOICES.contains(unreadable))
			refused.add(new FieldRefusal.Field("unreadable", FieldRefusal.INVALID,
					"Choose what happens to a file whose text can't be read."));
		if (page.timeoutSeconds() < MIN_TIMEOUT_SECONDS || page.timeoutSeconds() > MAX_TIMEOUT_SECONDS)
			refused.add(new FieldRefusal.Field("timeoutSeconds", FieldRefusal.OUT_OF_RANGE,
					"The time to read one file must be between 10 and 86,400 seconds."));
		if (page.maxTextCharacters() < 0)
			refused.add(new FieldRefusal.Field("maxTextCharacters", FieldRefusal.OUT_OF_RANGE,
					"The text kept from one file must be 0 characters (all of it) or more."));
		if (page.threads() < MIN_THREADS || page.threads() > MAX_THREADS)
			refused.add(new FieldRefusal.Field("threads", FieldRefusal.OUT_OF_RANGE,
					"The files read at once must be between 1 and 8."));
		if (!refused.isEmpty())
			throw new FieldRefusal(refused);

		IndexingSettings wanted = new IndexingSettings(String.join(", ", includes), String.join(", ", excludes),
				unreadable, page.timeoutSeconds(), page.maxTextCharacters(), page.threads(), THREADS_NEED_RESTART);
		Map<String, String> ld = new LinkedHashMap<>();
		ld.put(INCLUDES, stored(INCLUDES, includes));
		ld.put(EXCLUDES, stored(EXCLUDES, excludes));
		ld.put(IGNORE_CONTENT_ERROR, Boolean.toString(PROPERTIES.equals(unreadable)));
		// With the properties alone, skip on error is left as it is: it then applies only to the index's failures
		ld.put(SKIP_ON_ERROR, PROPERTIES.equals(unreadable) ? LogicalDocSettings.get(SKIP_ON_ERROR)
				: Boolean.toString(SKIP.equals(unreadable)));
		ld.put(TIMEOUT, Integer.toString(page.timeoutSeconds()));
		ld.put(MAX_TEXT, page.maxTextCharacters() == 0 ? "-1" : Integer.toString(page.maxTextCharacters()));
		ld.put(THREADS, Integer.toString(page.threads()));
		saver.save(PAGE, Map.of(), ld, () -> changes(read(), wanted), actor);
	}

	/** @return the choice the two keys make, read as CE's index reads them */
	private static String unreadable() {
		if (flag(IGNORE_CONTENT_ERROR))
			return PROPERTIES;
		return flag(SKIP_ON_ERROR) ? SKIP : RETRY;
	}

	/** @return the key as CE's {@code getTenantBoolean} reads it */
	private static boolean flag(String key) {
		String value = StringUtils.strip(LogicalDocSettings.get(key));
		return "true".equals(value) || "yes".equals(value) || "1".equals(value);
	}

	/**
	 * @return the list as it's written: the stored text when it reads as the same list, so a list left as it was
	 *         keeps its text, else the patterns comma-joined, as LogicalDOC writes them
	 */
	private static String stored(String key, List<String> patterns) {
		String now = LogicalDocSettings.get(key);
		if (patterns(now).equals(patterns))
			return now;
		return String.join(",", patterns);
	}

	/**
	 * Takes the patterns as the page writes them into {@code into}; a pattern stored already isn't held to
	 * {@link SettingRules#fileText}, as it is what the file gives back
	 *
	 * @return why one is refused, or null
	 */
	private static Problem patterns(String given, String stored, List<String> into) {
		List<String> now = patterns(stored);
		List<String> patterns = patterns(given);
		for (String pattern : patterns) {
			if (!StorableText.holds(pattern))
				return new Problem(FieldRefusal.INVALID,
						"A file pattern cannot contain %s.".formatted(StorableText.CANT_KEEP));
			if (pattern.chars().anyMatch(Character::isISOControl))
				return new Problem(FieldRefusal.INVALID, "A file pattern cannot contain control characters.");
			Problem file = now.contains(pattern) ? null : SettingRules.fileText(pattern, "A file pattern");
			if (file != null)
				return file;
		}
		into.addAll(patterns);
		return null;
	}

	/** @return the patterns a list holds, as CE splits it: at commas, each stripped, empty ones dropped, once each */
	static List<String> patterns(String list) {
		Set<String> patterns = new LinkedHashSet<>();
		for (String entry : StringUtils.split(StringUtils.defaultString(list), ',')) {
			String pattern = entry.strip();
			if (!pattern.isEmpty())
				patterns.add(pattern);
		}
		return List.copyOf(patterns);
	}

	private static Map<String, Change> changes(IndexingSettings before, IndexingSettings after) {
		Map<String, Change> changes = new LinkedHashMap<>();
		changed(changes, "includes", before.includes(), after.includes());
		changed(changes, "excludes", before.excludes(), after.excludes());
		changed(changes, "unreadable", before.unreadable(), after.unreadable());
		changed(changes, "timeoutSeconds", before.timeoutSeconds(), after.timeoutSeconds());
		changed(changes, "maxTextCharacters", before.maxTextCharacters(), after.maxTextCharacters());
		changed(changes, "threads", before.threads(), after.threads());
		return changes;
	}

	private static void changed(Map<String, Change> changes, String field, Object before, Object after) {
		String was = String.valueOf(before);
		String is = String.valueOf(after);
		if (!was.equals(is))
			changes.put(field, new Change(was, is));
	}
}
