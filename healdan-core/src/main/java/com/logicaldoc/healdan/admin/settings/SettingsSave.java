// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.settings;

import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Supplier;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.logicaldoc.core.PersistenceException;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.healdan.HealdanRuleException;
import com.logicaldoc.healdan.admin.AdminArea;
import com.logicaldoc.healdan.admin.AdminEvent;
import com.logicaldoc.healdan.admin.AdminEvent.Change;
import com.logicaldoc.healdan.admin.AdminEvents;
import com.logicaldoc.healdan.setting.HealdanSettings;
import com.logicaldoc.healdan.util.Texts;
import com.logicaldoc.healdan.util.Transactions;
import com.logicaldoc.util.spring.Context;

/**
 * The save every Settings page of the Admin app shares (Admin app Stage 2 spec sections 6.2 and 8): all of a page or
 * none of it, and one row of the administration record.
 * <p>
 * The page's service checks every field first, collecting each refusal ({@code FieldRefusal}), and hands this the
 * page's values whole: Healdan's {@code hd_setting} rows and LogicalDOC's {@code context.properties} keys. Under one
 * lock for every page, so two saves at once leave one page whole, it asks the page what changed against what is
 * stored now; with nothing changed it writes and records nothing. It then writes Healdan's rows in a transaction and
 * commits, then LogicalDOC's file once ({@link LogicalDocSettings#write}). If the file can't be written, it puts back
 * the rows it replaced, in a second transaction, each only where it still holds what this save wrote, records
 * nothing and throws {@link NotSaved}. A page with nothing to write to the file records in the rows' transaction
 * ({@link AdminEvents#record}); one that writes the file records once it's written ({@link AdminEvents#recordAfter}).
 */
@Component
public class SettingsSave {

	/** A page's save, in the administration record */
	public static final String CHANGED = "settings.changed";

	/** The record's target kind for the settings pages; the target's name is the page's */
	public static final String TARGET_KIND = "settings";

	private static final Logger log = LoggerFactory.getLogger(SettingsSave.class);

	/**
	 * More work in the rows' transaction, after the rows are written, such as a rule's own write
	 * ({@code MatterNumbering.setMode}); it isn't put back if the file then fails, so a page with one writes no file
	 */
	@FunctionalInterface
	public interface Step {
		void run() throws PersistenceException;
	}

	/**
	 * The file couldn't be written, and Healdan's rows were put back: nothing of the save stands. Its message is an
	 * English sentence for the page.
	 */
	public static class NotSaved extends PersistenceException {

		private static final long serialVersionUID = 1L;

		NotSaved(String message, Throwable cause) {
			super(message, cause);
		}
	}

	private final HealdanSettings settings;

	private final AdminEvents events;

	private final TransactionTemplate transactions;

	/** One save at a time, whatever the page */
	private final Object lock = new Object();

	@Autowired
	public SettingsSave(HealdanSettings settings, AdminEvents events, PlatformTransactionManager transactionManager) {
		this.settings = settings;
		this.events = events;
		this.transactions = new TransactionTemplate(transactionManager);
	}

	/**
	 * @return the bean in the application context
	 */
	public static SettingsSave get() {
		return Context.get(SettingsSave.class);
	}

	/**
	 * {@link #save(String, Map, Map, Supplier, User, Step)} with no step
	 */
	public void save(String page, Map<String, String> hd, Map<String, String> ld,
			Supplier<Map<String, Change>> changes, User actor) throws PersistenceException {
		save(page, hd, ld, changes, actor, null);
	}

	/**
	 * Saves a page whose fields were all checked.
	 *
	 * @param page the page's name as the app shows it, such as {@code Firm}: the record's target name
	 * @param hd Healdan's settings, each {@code hd_setting} name and its value (null removes it)
	 * @param ld LogicalDOC's, each whole {@code context.properties} key and its value (null removes it)
	 * @param changes what the page changes, by field, against what is stored when it's asked, under the lock: the
	 *        record's detail. Empty for no change, which writes nothing. A secret's is {@link Change#secret()}.
	 * @param actor who saves
	 * @param also more work in the rows' transaction, null for none; only with no {@code ld}
	 * @throws NotSaved if the file couldn't be written; Healdan's rows were put back
	 * @throws PersistenceException as the step refuses or fails, which rolls the rows back
	 */
	public void save(String page, Map<String, String> hd, Map<String, String> ld,
			Supplier<Map<String, Change>> changes, User actor, Step also) throws PersistenceException {
		Objects.requireNonNull(page, "page");
		Objects.requireNonNull(actor, "actor");
		if (also != null && !ld.isEmpty())
			throw new IllegalArgumentException("A step's writes can't be put back if the file fails");
		synchronized (lock) {
			Map<String, Change> changed = changes.get();
			if (changed.isEmpty())
				return;
			AdminEvent event = new AdminEvent(AdminArea.SETTINGS, CHANGED, TARGET_KIND, null, page, changed);
			// Only the keys whose value differs from what CE reads: a key left as it was keeps its text as stored,
			// such as a ${...} reference, which CE's read gives expanded
			Map<String, String> fileChanges = new LinkedHashMap<>();
			ld.forEach((key, value) -> {
				if (!Objects.equals(LogicalDocSettings.get(key), value))
					fileChanges.put(key, value);
			});
			List<String> overridden = fileChanges.keySet().stream().filter(LogicalDocSettings::overridden).toList();
			if (!overridden.isEmpty())
				throw new HealdanRuleException(("context-override.properties sets %s, which takes the place of what "
						+ "this page saves, so nothing was saved. Change it there.").formatted(String.join(", ",
								overridden)));
			boolean file = !fileChanges.isEmpty();

			Map<String, String> replaced = Transactions.run(transactions, () -> {
				Map<String, String> before = new LinkedHashMap<>();
				for (Map.Entry<String, String> row : hd.entrySet()) {
					before.put(row.getKey(), settings.get(row.getKey()));
					write(row.getKey(), row.getValue());
				}
				if (also != null)
					also.run();
				if (!file)
					events.record(event, actor);
				return before;
			});
			if (!file)
				return;

			try {
				LogicalDocSettings.write(fileChanges);
			} catch (IOException | RuntimeException e) {
				log.warn("The {} settings weren't saved: context.properties couldn't be written: {}", page,
						Texts.causes(e));
				log.debug("context.properties couldn't be written", e);
				putBack(page, hd, replaced);
				throw new NotSaved("Healdan couldn't write its configuration file, so the settings weren't saved. "
						+ "Nothing was changed.", e);
			}
			events.recordAfter(event, actor);
		}
	}

	/**
	 * Runs work that changes what a page's checks read, under the lock every save takes, so no save checks or writes
	 * meanwhile: Settings &gt; Properties' rename or removal of a Class, which a Firm save's Default Class names. A save
	 * that began before it waits, and checks again in its own transaction ({@link Step}).
	 *
	 * @param <T> what the work returns
	 * @param work the work, which opens its own transaction
	 * @return what it returns
	 * @throws PersistenceException what it throws
	 */
	public <T> T alone(Transactions.Work<T> work) throws PersistenceException {
		synchronized (lock) {
			return work.run();
		}
	}

	/** Puts the replaced rows back, each only where it still holds this save's value */
	private void putBack(String page, Map<String, String> written, Map<String, String> replaced)
			throws PersistenceException {
		try {
			Transactions.run(transactions, () -> {
				for (Map.Entry<String, String> row : replaced.entrySet())
					if (Objects.equals(settings.get(row.getKey()), written.get(row.getKey())))
						write(row.getKey(), row.getValue());
				return null;
			});
		} catch (PersistenceException | RuntimeException e) {
			// Names the settings, never a value
			log.error("The {} settings weren't saved, and putting back {} failed: {}", page, replaced.keySet(),
					Texts.causes(e));
			throw new NotSaved("Healdan couldn't write its configuration file, and putting back the settings it had "
					+ "already saved failed too. Check the settings before saving again.", e);
		}
	}

	private void write(String key, String value) {
		if (value == null)
			settings.delete(key);
		else
			settings.set(key, value);
	}
}
