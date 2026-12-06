// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.web;

import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;

import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.LoggerContext;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Configuration;
import org.apache.logging.log4j.core.config.LoggerConfig;
import org.apache.logging.log4j.core.config.Property;

/**
 * Collects what the server logs while a test runs: every line one class's
 * logger writes, down to debug, and every error any logger writes, as the
 * Admin app's Errors screen catches them.
 * <p>
 * Like the Errors screen's appender, it is attached to the root logger and to
 * every logger whose additivity is false, whose events never reach the root.
 * Meanwhile the class's logger writes at debug, and a logger the test
 * {@code log.xml} sets above error, as the server's own doesn't, writes
 * errors. Closing it puts the configuration back as it found it, removing the
 * class's logger's own configuration if it made one, so the logger follows its
 * parent's level again.
 */
public final class LogCapture extends AbstractAppender implements AutoCloseable {

	private final List<LogEvent> events = new CopyOnWriteArrayList<>();

	private final LoggerContext context;

	private final Configuration config;

	/** The name of the class's logger */
	private final String source;

	/** Whether it made a configuration for the class's logger */
	private final boolean made;

	/** The configurations whose level it changed, with the level each set, null for its parent's */
	private final Map<LoggerConfig, Level> levels = new IdentityHashMap<>();

	/** The configurations it is attached to */
	private final List<LoggerConfig> attached = new ArrayList<>();

	/**
	 * Starts collecting.
	 *
	 * @param source the class whose every line to collect
	 */
	public LogCapture(Class<?> source) {
		super("capture-" + UUID.randomUUID(), null, null, true, Property.EMPTY_ARRAY);
		Logger logger = (Logger) LogManager.getLogger(source);
		this.source = logger.getName();
		context = logger.getContext();
		config = context.getConfiguration();

		LoggerConfig own = config.getLoggerConfig(this.source);
		made = !own.getName().equals(this.source);
		if (made) {
			// As Configurator.setLevel makes one, which closing removes
			config.addLogger(this.source, new LoggerConfig(this.source, Level.DEBUG, true));
		} else {
			levels.put(own, own.getExplicitLevel());
			own.setLevel(Level.DEBUG);
		}

		List<LoggerConfig> all = new ArrayList<>(config.getLoggers().values());
		if (!all.contains(config.getRootLogger()))
			all.add(config.getRootLogger());
		for (LoggerConfig each : all) {
			if (!each.getLevel().isLessSpecificThan(Level.ERROR)) {
				levels.putIfAbsent(each, each.getExplicitLevel());
				each.setLevel(Level.ERROR);
			}
			if (each == config.getRootLogger() || !each.isAdditive()) {
				each.addAppender(this, null, null);
				attached.add(each);
			}
		}

		start();
		context.updateLoggers();
	}

	@Override
	public void append(LogEvent event) {
		if (event.getLoggerName().equals(source) || event.getLevel().isMoreSpecificThan(Level.ERROR))
			events.add(event.toImmutable());
	}

	/**
	 * @return the messages collected, in order
	 */
	public List<String> messages() {
		return events.stream().map(event -> event.getMessage().getFormattedMessage()).toList();
	}

	/**
	 * @param level the level
	 *
	 * @return the messages collected at exactly this level
	 */
	public List<String> messages(Level level) {
		return events.stream().filter(event -> event.getLevel() == level)
				.map(event -> event.getMessage().getFormattedMessage()).toList();
	}

	/**
	 * @return the errors any logger wrote, each as
	 *         {@code <logger>: <message>}
	 */
	public List<String> errors() {
		return events.stream().filter(event -> event.getLevel().isMoreSpecificThan(Level.ERROR))
				.map(event -> event.getLoggerName() + ": " + event.getMessage().getFormattedMessage()).toList();
	}

	@Override
	public void close() {
		for (LoggerConfig each : attached)
			each.removeAppender(getName());
		levels.forEach(LoggerConfig::setLevel);
		if (made)
			config.removeLogger(source);
		context.updateLoggers();
		stop();
	}
}
