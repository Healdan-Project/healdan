// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.logs;

import java.beans.PropertyChangeEvent;
import java.beans.PropertyChangeListener;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Supplier;
import java.util.regex.Pattern;

import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.config.Configuration;
import org.apache.logging.log4j.core.config.LoggerConfig;
import org.apache.logging.log4j.core.config.NullConfiguration;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.logicaldoc.core.PersistenceException;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.healdan.admin.AdminArea;
import com.logicaldoc.healdan.admin.AdminEvent;
import com.logicaldoc.healdan.admin.AdminEvent.Change;
import com.logicaldoc.healdan.admin.AdminEvents;
import com.logicaldoc.healdan.admin.FieldRefusal;
import com.logicaldoc.healdan.setting.HealdanSettings;
import com.logicaldoc.healdan.util.Texts;
import com.logicaldoc.healdan.util.Transactions;
import com.logicaldoc.util.spring.Context;

import jakarta.annotation.PreDestroy;

/**
 * Server Log &gt; Detail Levels (Admin app Stage 2 spec section 7.13): a logger's level changed while the server runs,
 * and kept across restarts. Each is an {@code hd_setting} row, {@code log.level.<logger>}, applied to the live
 * logging configuration through Log4j's own objects, never by rewriting {@code log.xml}, which the image's entrypoint
 * and LogicalDOC's own screens also edit.
 * <p>
 * A level set on a logger applies to every logger under it that has no level of its own. Reset returns the logger to
 * what the logging configuration's file gives it: its own level where the file names it, else no configuration of
 * its own, so it inherits again. Nothing quieter than Error and nothing on the root logger can be set.
 * <p>
 * No level may make a part of the server write a secret ({@link SecretLoggers}): a level on such a part, or on a
 * logger under it, more detailed than it allows is refused ({@link LevelRevealsSecrets}), and when a level on a
 * package above one would make it more detailed than it allows and than it shipped as, Healdan gives the part the
 * level it shipped as, a level of its own, while the package's level stands for the rest.
 * <p>
 * Debug and Trace can't be set on a name with no dot, such as {@code org}: it covers too much of the server at once.
 * <p>
 * Log4j replaces its configuration when something reloads it. No monitor is set in {@code log.xml}; the Classic
 * Interface's log settings write the file and call {@code Configurator.initialize}, which reloads a running context
 * only while it has no configuration location of its own (as far as read, at the first call). Whatever reloads it, a
 * listener on the context puts every level back on the new configuration, from memory, with no database read, so the
 * levels survive it.
 */
@Service
public class LogLevels {

	/** The levels a part can be set to, quietest first; nothing quieter than Error (spec section 7.13) */
	public static final List<String> LEVELS = List.of("ERROR", "WARN", "INFO", "DEBUG", "TRACE");

	/** The start of each level's {@code hd_setting} row's name; the logger's name follows */
	public static final String PREFIX = "log.level.";

	/** The longest logger name, as a row's name has 255 characters */
	public static final int MAX_NAME = 255 - PREFIX.length();

	/** The record's actions */
	static final String CHANGED = "log-level.changed";

	static final String RESET = "log-level.reset";

	/** The record's target kind; the target's name is the logger's */
	static final String TARGET_KIND = "logger";

	/** A Java package's or class's name: identifiers joined by dots, an inner class's {@code $} included */
	private static final Pattern NAME = Pattern.compile("[A-Za-z_$][A-Za-z0-9_$]*(\\.[A-Za-z_$][A-Za-z0-9_$]*)*");

	private static final Logger log = LoggerFactory.getLogger(LogLevels.class);

	private final HealdanSettings settings;

	private final AdminEvents events;

	private final TransactionTemplate transactions;

	/** The logging context the levels apply to: the server's own; tests set another */
	volatile Supplier<LoggerContext> logging = LogLevels::serverContext;

	/** Run as the rows are read again after a change; tests make it fail, as a database that stops answering */
	volatile Runnable reloading = () -> {
	};

	/** One change at a time, and the fields below */
	private final Object lock = new Object();

	/** The levels to apply, by logger, as the rows give them; guarded by lock */
	private final Map<String, Level> wanted = new TreeMap<>();

	/** Every logger given a level of Healdan's on the configuration applied to, pins included; guarded by lock */
	private final Set<String> touched = new HashSet<>();

	/**
	 * What each logger touched had before Healdan's first change of it, for a reset while the configuration's file
	 * can't be read; guarded by lock
	 */
	private final Map<String, Before> before = new HashMap<>();

	/**
	 * A logger as it was before Healdan changed it
	 *
	 * @param configured whether it had a configuration of its own
	 * @param level that configuration's own level, null for none
	 */
	private record Before(boolean configured, Level level) {
	}

	/** The context the listener is on, or null; guarded by lock */
	private LoggerContext attached;

	/** Puts the levels back on a configuration that replaced another */
	private final PropertyChangeListener listener = this::configurationChanged;

	@Autowired
	public LogLevels(HealdanSettings settings, AdminEvents events, PlatformTransactionManager transactionManager) {
		this.settings = settings;
		this.events = events;
		this.transactions = new TransactionTemplate(transactionManager);
	}

	/**
	 * @return the bean in the application context
	 */
	public static LogLevels get() {
		return Context.get(LogLevels.class);
	}

	private static LoggerContext serverContext() {
		return LogManager.getContext(LogLevels.class.getClassLoader(), false) instanceof LoggerContext core ? core
				: null;
	}

	/**
	 * @param level one of {@link #LEVELS}, or any of Log4j's
	 * @return the level as the Admin app names it: Error, Warning, Info, Debug, Trace
	 */
	static String word(Level level) {
		return level == Level.WARN ? "Warning"
				: level.name().charAt(0) + level.name().substring(1).toLowerCase(Locale.ROOT);
	}

	/**
	 * @return each part whose level an administrator changed, by name, with what it shipped as (null when the logging
	 *         configuration's file can't be read); a row that no longer passes the checks but names a part and a level
	 *         (Debug on a name with no dot, or a level that would have a part write a secret, as the list of those can
	 *         grow), which {@link #applyAll()} skips, is listed with why, so it can be reset; one with a name or a level
	 *         that isn't one is left out
	 */
	public List<LogLevel> changed() {
		List<Row> rows = read();
		LoggerContext context = logging.get();
		ShippedLevels shipped = context != null ? ShippedLevels.of(context.getConfiguration()) : null;
		List<LogLevel> levels = new ArrayList<>();
		for (Row row : rows)
			if (row.skipped() == null || row.listed())
				levels.add(new LogLevel(row.logger(), row.level().name(),
						shipped != null && shipped.read() ? shipped.level(row.logger()).name() : null, row.skipped()));
		return levels;
	}

	/**
	 * Sets a part's level, kept across restarts and applied at once. Setting the level it has changes nothing and
	 * records nothing.
	 *
	 * @param logger the logger's name, a Java package's or class's; stripped first
	 * @param level one of {@link #LEVELS}, in any case
	 * @param actor who sets it
	 * @throws FieldRefusal for a name that isn't a package's or class's, the root logger, or a level outside
	 *         {@link #LEVELS} ({@code logger}, {@code level}), or Debug or Trace on a name with no dot
	 *         ({@code logger}); nothing is changed
	 * @throws LevelRevealsSecrets for a level that would have the part write a secret; nothing is changed
	 * @throws PersistenceException error at data layer
	 */
	public void set(String logger, String level, User actor) throws PersistenceException {
		Objects.requireNonNull(actor, "actor");
		List<FieldRefusal.Field> refused = new ArrayList<>();
		String name = checkName(logger, refused);
		Level wantedLevel = checkLevel(level, refused);
		if (refused.isEmpty())
			checkReach(name, wantedLevel, refused);
		if (!refused.isEmpty())
			throw new FieldRefusal(refused);
		SecretLoggers.Secret secret = SecretLoggers.refusing(name, wantedLevel);
		if (secret != null)
			throw new LevelRevealsSecrets(name, secret);

		synchronized (lock) {
			String before = settings.get(PREFIX + name);
			if (wantedLevel.name().equals(before)) {
				// Nothing to record, but applied again: an apply that failed after the row committed is tried anew
				reload(false);
				return;
			}
			AdminEvent event = new AdminEvent(AdminArea.MONITORING, CHANGED, TARGET_KIND, null, name,
					Map.of("level", new Change(before, wantedLevel.name())));
			Transactions.run(transactions, () -> {
				settings.set(PREFIX + name, wantedLevel.name());
				events.record(event, actor);
				return null;
			});
			reload(false);
		}
	}

	/**
	 * Returns a part to what the logging configuration's file gives it, and forgets its level.
	 *
	 * @param logger the logger's name; stripped first
	 * @param actor who resets it
	 * @return whether it had a level to forget; false changes and records nothing
	 * @throws FieldRefusal for a name that isn't a package's or class's, or the root logger; nothing is changed
	 * @throws PersistenceException error at data layer
	 */
	public boolean reset(String logger, User actor) throws PersistenceException {
		Objects.requireNonNull(actor, "actor");
		List<FieldRefusal.Field> refused = new ArrayList<>();
		String name = checkName(logger, refused);
		if (!refused.isEmpty())
			throw new FieldRefusal(refused);

		synchronized (lock) {
			String before = settings.get(PREFIX + name);
			if (before == null)
				return false;
			AdminEvent event = new AdminEvent(AdminArea.MONITORING, RESET, TARGET_KIND, null, name,
					Map.of("level", new Change(before, null)));
			Transactions.run(transactions, () -> {
				settings.delete(PREFIX + name);
				events.record(event, actor);
				return null;
			});
			reload(false);
			return true;
		}
	}

	/**
	 * Applies every level kept, at a real start ({@link LogLevelsStartup}), and keeps them on any configuration that
	 * replaces this one. A row that no longer passes the checks (a name, a level, Debug or Trace on a name with no
	 * dot, or a level that would have a part write a secret, as the list of those can grow) is skipped with one warn
	 * line, its row kept.
	 */
	public void applyAll() {
		synchronized (lock) {
			reload(true);
		}
	}

	/**
	 * Reads the rows and applies them; under the lock. After a change the rows have committed, so a failure here, as
	 * a database that stops answering as they're read again, is a warn line, not the caller's: the rows are kept, and
	 * the next change or start applies them.
	 */
	private void reload(boolean warn) {
		try {
			reloading.run();
			Map<String, Level> rows = rows(warn);
			wanted.clear();
			wanted.putAll(rows);
			LoggerContext context = logging.get();
			if (context == null) {
				if (warn)
					log.warn("The logging isn't Log4j's own, so the detail levels can't be applied");
				return;
			}
			attach(context);
			apply(context, context.getConfiguration());
		} catch (RuntimeException e) {
			log.warn("The detail levels couldn't be applied to the logging: {}", Texts.causes(e));
		}
	}

	/**
	 * A level row as read
	 *
	 * @param logger its logger's name, as the row has it
	 * @param level its level, null for one that isn't one
	 * @param skipped why it isn't applied, null if it is
	 * @param listed whether the tab lists it: applied, or skipped with a name and a level it can show and reset
	 */
	private record Row(String logger, Level level, String skipped, boolean listed) {
	}

	/** @return every level row, each with why it isn't applied, by name */
	private List<Row> read() {
		List<Row> rows = new ArrayList<>();
		for (String key : settings.names(PREFIX)) {
			String logger = key.substring(PREFIX.length());
			String value = settings.get(key);
			List<FieldRefusal.Field> refused = new ArrayList<>();
			String name = checkName(logger, refused);
			Level level = checkLevel(value, refused);
			// A name and a level the tab can show and reset, whatever the checks below say
			boolean listed = refused.isEmpty() && name.equals(logger);
			if (refused.isEmpty())
				checkReach(name, level, refused);
			SecretLoggers.Secret secret = refused.isEmpty() ? SecretLoggers.refusing(name, level) : null;
			String why = !refused.isEmpty() ? refused.get(0).message()
					: !name.equals(logger) ? "its name has spaces around it"
							: secret != null ? new LevelRevealsSecrets(name, secret).getMessage() : null;
			rows.add(new Row(logger, level, why, listed));
		}
		return rows;
	}

	/**
	 * @param warn whether to log a row skipped
	 * @return the rows that pass the checks, by logger
	 */
	private Map<String, Level> rows(boolean warn) {
		Map<String, Level> rows = new TreeMap<>();
		for (Row row : read()) {
			if (row.skipped() != null) {
				if (warn)
					log.warn("The detail level kept for {}{} was skipped: {}", PREFIX, row.logger(), row.skipped());
				continue;
			}
			rows.put(row.logger(), row.level());
		}
		return rows;
	}

	/** Moves the listener to the context, if it's on another; under the lock */
	private void attach(LoggerContext context) {
		if (attached == context)
			return;
		if (attached != null)
			attached.removePropertyChangeListener(listener);
		touched.clear();
		before.clear();
		attached = context;
		context.addPropertyChangeListener(listener);
	}

	/**
	 * Applies the levels to a configuration of the attached context's, as a change that read it does; for tests,
	 * which hand it one a reload has replaced
	 */
	void applyTo(Configuration config) {
		synchronized (lock) {
			apply(attached, config);
		}
	}

	/** Takes the listener off its context, as the bean ends (a redeploy, the server's stop) and in tests */
	@PreDestroy
	void detach() {
		synchronized (lock) {
			if (attached != null)
				attached.removePropertyChangeListener(listener);
			attached = null;
			touched.clear();
			before.clear();
		}
	}

	/**
	 * A configuration replaced another, as a reload does: the levels go on the new one, from memory. Log4j also tells
	 * this when the loggers are updated with the same configuration, as this class's own changes do, and when they are
	 * put on a configuration that isn't the context's own (Log4j 2.24's {@code updateLoggers(config)} names the
	 * context's as old and the one given as new), both of which change nothing here.
	 */
	private void configurationChanged(PropertyChangeEvent event) {
		if (!LoggerContext.PROPERTY_CONFIG.equals(event.getPropertyName())
				|| event.getOldValue() == event.getNewValue() || !(event.getNewValue() instanceof Configuration config)
				|| !(event.getSource() instanceof LoggerContext source) || config != source.getConfiguration())
			return;
		synchronized (lock) {
			LoggerContext context = attached;
			if (context == null || event.getSource() != context)
				return;
			try {
				apply(context, config);
			} catch (RuntimeException e) {
				log.warn("The detail levels couldn't be applied to the reloaded logging: {}", Texts.causes(e));
			}
		}
	}

	/**
	 * Puts the loggers changed before back as the file gives them, sets each level wanted, holds each part that would
	 * write a secret to what it allows, and updates the loggers; under the lock
	 */
	private void apply(LoggerContext context, Configuration config) {
		// Only the context's own configuration: one a reload replaced is stopped, and telling Log4j to put the
		// loggers on it would have it tell the listener of it as new, which would apply it again, without end. The
		// reload's own call to the listener, waiting on the lock, applies the levels to the new one.
		if (context == null || config != context.getConfiguration() || context.isStopping() || context.isStopped()
				|| config instanceof NullConfiguration)
			return;
		ShippedLevels shipped = ShippedLevels.of(config);
		for (String name : touched)
			restore(config, shipped, name, before.get(name));
		touched.clear();
		wanted.forEach((name, level) -> {
			own(config, name, level);
			touched.add(name);
		});
		for (SecretLoggers.Secret secret : SecretLoggers.ALL) {
			Level now = config.getLoggerConfig(secret.logger()).getLevel();
			// What it shipped as; where the file can't be read, the most it allows, not the root's Error
			Level was = shipped.read() ? shipped.level(secret.logger()) : secret.most();
			// More detailed than it allows and than it shipped as: back to what it shipped as
			Level most = was.intLevel() > secret.most().intLevel() ? was : secret.most();
			if (now.intLevel() > most.intLevel()) {
				own(config, secret.logger(), was);
				touched.add(secret.logger());
			}
		}
		context.updateLoggers(config);
	}

	/**
	 * Gives the logger a level of its own, a configuration of its own first if it has none; remembers what it had
	 * before Healdan's first change of it
	 */
	private void own(Configuration config, String name, Level level) {
		LoggerConfig own = config.getLoggers().get(name);
		before.putIfAbsent(name, own == null ? new Before(false, null) : new Before(true, own.getLevel()));
		if (own == null)
			config.addLogger(name, new LoggerConfig(name, level, true));
		else
			own.setLevel(level);
	}

	/**
	 * Puts a logger back as the file gives it: its own level where the file names it, else without a configuration
	 * of its own, or with no level of its own where something else gave it appenders or filters. Where the file
	 * can't be read, the logger gets back what it had before Healdan's first change of it.
	 */
	private static void restore(Configuration config, ShippedLevels shipped, String name, Before was) {
		LoggerConfig own = config.getLoggers().get(name);
		if (own == null)
			return;
		if (shipped.names(name))
			own.setLevel(shipped.own(name));
		else if (!shipped.read() && was != null && was.configured())
			own.setLevel(was.level());
		else if (own.isAdditive() && own.getAppenders().isEmpty() && !own.hasFilter())
			config.removeLogger(name);
		else
			own.setLevel(null);
	}

	/** @return the name stripped, or null with its refusal added */
	private static String checkName(String logger, List<FieldRefusal.Field> refused) {
		String name = logger == null ? "" : logger.strip();
		if (name.isEmpty() || name.equalsIgnoreCase("root") || name.equals(LogManager.ROOT_LOGGER_NAME))
			refused.add(new FieldRefusal.Field("logger", FieldRefusal.INVALID,
					"The root logger can't be changed here. Name a part of the server, such as "
							+ "com.logicaldoc.healdan."));
		else if (name.length() > MAX_NAME)
			refused.add(new FieldRefusal.Field("logger", FieldRefusal.TOO_LONG,
					"A part's name can be %d characters at most.".formatted(MAX_NAME)));
		else if (!NAME.matcher(name).matches())
			refused.add(new FieldRefusal.Field("logger", FieldRefusal.INVALID,
					"Name a part as a Java package or class, such as com.logicaldoc.healdan."));
		else
			return name;
		return null;
	}

	/**
	 * Adds a refusal for Debug or Trace on a name with no dot ({@code org}, {@code com}), which covers too much of the
	 * server at once: the log would fill and roll its older lines away within minutes, and it reaches every library
	 * the server runs (Phase 4's final review). Error, Warning and Info are taken.
	 */
	private static void checkReach(String name, Level level, List<FieldRefusal.Field> refused) {
		if (name.indexOf('.') < 0 && level.intLevel() > Level.INFO.intLevel())
			refused.add(new FieldRefusal.Field("logger", FieldRefusal.INVALID,
					"A name with no dot covers too much of the server for Debug or Trace. Name a narrower part, "
							+ "such as com.logicaldoc.healdan."));
	}

	/** @return the level, or null with its refusal added */
	private static Level checkLevel(String level, List<FieldRefusal.Field> refused) {
		String wanted = level == null ? "" : level.strip().toUpperCase(Locale.ROOT);
		if (LEVELS.contains(wanted))
			return Level.getLevel(wanted);
		refused.add(new FieldRefusal.Field("level", FieldRefusal.INVALID,
				"OFF".equals(wanted) || "FATAL".equals(wanted) ? "Nothing can be set quieter than Error."
						: "Choose Error, Warning, Info, Debug or Trace."));
		return null;
	}
}
