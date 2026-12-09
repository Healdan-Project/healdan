// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.profile;

import java.time.Duration;
import java.util.List;

import javax.sql.DataSource;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;

import com.logicaldoc.healdan.setting.HealdanSettings;
import com.logicaldoc.healdan.util.CacheEvictor;
import com.logicaldoc.util.spring.Context;

/**
 * The profile's template row, which every Healdan writer of the template takes before it reads the template to store it
 * (Settings &gt; Properties' custom properties, the matter's label from Settings &gt; Firm and the Classic Interface's
 * Healdan Settings): CE's DAO stores the whole template as read, so two stores of one read lose the first's change,
 * silently (Task 12's review findings M7 and 2). Taken, the row is evicted from the second-level cache, so the writer
 * reads the template as stored.
 * <p>
 * The lock is {@code for no key update}: it excludes another writer's (and Hibernate's own {@code UPDATE} of the row),
 * but not the {@code for key share} lock PostgreSQL takes on the row for each insert of a document or folder that names
 * the template (their foreign keys), so no filing ever waits for it. It's tried with {@code skip locked}, which returns no
 * row rather than wait or fail, every {@link #RETRY} for {@link #WAIT} at most, so no statement fails inside the caller's
 * transaction, and a writer that holds the lists' lock never waits long behind another. LogicalDOC's own template editor
 * (the Classic Interface's Templates, which holds its own copy) takes no such lock: it can't, without an upstream edit.
 * Seeds store the template at start, before anything else can, and take none.
 */
@Component
public class ProfileTemplateLock {

	/** How often a writer tries for the row while another holds it */
	static final Duration RETRY = Duration.ofMillis(50);

	/** How long a writer tries for the row before it gives up */
	static final Duration WAIT = Duration.ofSeconds(3);

	/** Tests: run on a writing thread each time it found the row taken */
	static volatile Runnable onBusy;

	/** Tests: how long a writer tries; {@link #WAIT} but in a test */
	static volatile Duration wait = WAIT;

	private final JdbcTemplate jdbc;

	private final CacheEvictor evictor;

	@Autowired
	public ProfileTemplateLock(DataSource dataSource, CacheEvictor evictor) {
		this.jdbc = new JdbcTemplate(dataSource);
		this.evictor = evictor;
	}

	/**
	 * @return the bean in the application context
	 */
	public static ProfileTemplateLock get() {
		return Context.get(ProfileTemplateLock.class);
	}

	/**
	 * Takes the profile template's row to the end of the caller's transaction, trying while another writer holds it, and
	 * evicts the template from the second-level cache, so the caller then reads it as stored. Holds nothing and returns
	 * true when the profile has no template. No statement it runs can fail for the lock.
	 *
	 * @return true if the row is the caller's; false if another writer held it throughout the wait
	 * @throws IllegalStateException outside a transaction, where the lock would end with the statement
	 */
	public boolean tryHold() {
		if (!TransactionSynchronizationManager.isActualTransactionActive())
			throw new IllegalStateException("The profile template's lock is taken inside a transaction only");
		Long id = HealdanSettings.get().profileTemplateId();
		if (id == null)
			return true;
		long until = System.nanoTime() + wait.toNanos();
		while (true) {
			List<Long> taken = jdbc.queryForList(
					"select ld_id from ld_template where ld_id = ? for no key update skip locked", Long.class, id);
			if (!taken.isEmpty() || !exists(id)) {
				evictor.evictTemplates(List.of(id));
				return true;
			}
			Runnable seam = onBusy;
			if (seam != null)
				seam.run();
			if (System.nanoTime() >= until)
				return false;
			try {
				Thread.sleep(RETRY.toMillis());
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
				return false;
			}
		}
	}

	/** @return true if the template's row is there, as {@code skip locked} returns none for a row gone too */
	private boolean exists(long id) {
		return Boolean.TRUE.equals(
				jdbc.queryForObject("select exists (select 1 from ld_template where ld_id = ?)", Boolean.class, id));
	}
}
