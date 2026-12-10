// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.DependsOn;
import org.springframework.stereotype.Component;

import com.logicaldoc.core.parser.ParserFactory;
import com.logicaldoc.core.security.SessionManager;
import com.logicaldoc.healdan.admin.errors.ErrorCapture;
import com.logicaldoc.healdan.db.HealdanMigrator;
import com.logicaldoc.healdan.db.HealdanMigrator.Status;
import com.logicaldoc.healdan.email.EmailIndexWorker;
import com.logicaldoc.healdan.preview.PreviewWorker;
import com.logicaldoc.healdan.seed.SeedRunner;
import com.logicaldoc.healdan.signin.AdminSignInAlert;
import com.logicaldoc.healdan.web.FixedSettings;
import com.logicaldoc.util.spring.Context;

import jakarta.annotation.PostConstruct;

/**
 * Prepares Healdan's data when the Spring context starts: first the schema, then the seeds,
 * then the listeners that need what the seeds made. A failure throws
 * {@link HealdanStartupException} and stops the startup. At a real start it
 * then attaches the error capture, fills LogicalDOC's parsers and, once Spring has made every bean, starts
 * the workers and tells each {@link HealdanStartListener}.
 * <p>
 * The workers wait until then because, while Spring still makes beans, it lets
 * any other thread that asks for one make it without the lock
 * the starting thread holds. If the starting thread asks for the same bean as
 * that thread finishes it, Spring can keep the bean without its transactions,
 * and every call to it fails until the next restart.
 * <p>
 * A start listener's failure doesn't stop the start: it is logged and the start
 * goes on. The data is migrated and seeded by then, and stopping the webapp
 * for a background worker would take every Store down.
 */
/*
 * The seeds reach the DAOs and the config through Context.get(), which is only
 * set once CE's "context" bean exists. They also need Healdan's hooks, which
 * HealdanHooksImpl registers when Spring makes it: without them a seed's folder
 * delete, move or restore records no Trash item and skips Healdan's checks.
 */
@Component
@DependsOn({ "context", "healdanHooksImpl" })
public class HealdanStartup implements SmartInitializingSingleton {

	private static final Logger log = LoggerFactory.getLogger(HealdanStartup.class);

	private final HealdanMigrator migrator;

	private final SeedRunner seedRunner;

	private final PreviewWorker previewWorker;

	private final EmailIndexWorker emailIndexWorker;

	private final AdminSignInAlert adminSignInAlert;

	private final ErrorCapture errorCapture;

	/** Whether the migrations and seeds ran, so the workers may start */
	private boolean prepared;

	@Autowired
	public HealdanStartup(HealdanMigrator migrator, SeedRunner seedRunner, PreviewWorker previewWorker,
			EmailIndexWorker emailIndexWorker, AdminSignInAlert adminSignInAlert, ErrorCapture errorCapture) {
		this.migrator = migrator;
		this.seedRunner = seedRunner;
		this.previewWorker = previewWorker;
		this.emailIndexWorker = emailIndexWorker;
		this.adminSignInAlert = adminSignInAlert;
		this.errorCapture = errorCapture;
	}

	/**
	 * Migrates and seeds, then fixes the settings Healdan keeps ({@link FixedSettings}), attaches the error capture
	 * and fills the parsers, on the starting thread while Spring makes its beans, before the workers, CE's scheduler
	 * and any request. A seed's store can have CE finish it on a pool thread, as a new template's does
	 * ({@code HibernateTemplateDAO.storeAclAsync}): such a thread may ask only for beans already made.
	 */
	@PostConstruct
	void prepare() {
		prepared = run();
		if (prepared) {
			FixedSettings.apply();
			captureErrors();
			fillParsers();
		}
	}

	/**
	 * Attaches the error capture now, so that what the beans still to be made log as errors reaches the Errors
	 * screen. It asks for no bean and starts no thread: the errors wait on its queue for {@code ErrorWriter}, a start
	 * listener. A failure is logged and the start goes on, as for a start listener.
	 */
	private void captureErrors() {
		try {
			errorCapture.attach();
		} catch (VirtualMachineError e) {
			throw e;
		} catch (Throwable e) {
			log.error("The error capture failed to attach: {}", e.getMessage(), e);
		}
	}

	/**
	 * Starts the workers and the start listeners, once Spring has made every bean and before it starts CE's
	 * scheduler.
	 */
	/*
	 * Only when the migrations and seeds ran. Tests build the context before the
	 * schema exists, so for them run() returns false, no thread starts, the
	 * parsers fill on first use, as in CE, and the settings stay as the test's
	 * context.properties has them (the channel tests drive CE's web services).
	 */
	@Override
	public void afterSingletonsInstantiated() {
		if (!prepared)
			return;
		previewWorker.start();
		emailIndexWorker.start();
		for (HealdanStartListener listener : Context.get().getBeansOfType(HealdanStartListener.class))
			started(listener);
	}

	/**
	 * Fills CE's {@link ParserFactory} once, on the starting thread, before any thread can parse: the
	 * workers start once Spring has made every bean, CE's scheduler (and with it the Indexer) once the
	 * Spring context has started, and requests once Tomcat has deployed the webapp. Every plugin is
	 * registered by now, as CE's
	 * {@code ApplicationListener} loads them before the Spring context starts, so the factory holds
	 * Healdan's parsers too.
	 * <p>
	 * CE fills the factory on first use instead: {@code getParser} calls {@code init()} whenever its plain
	 * {@code HashMap} is empty. After a start the Indexer's two threads make that first call at the same
	 * moment, and two {@code init()}s at once can leave the map without some extensions for good. Without
	 * {@code pdf}, CE's {@code CatchAllParser} converts a PDF to PDF and asks for a parser again, each time
	 * on a new thread that waits for the next, until the JVM can start no more threads. Once filled, the map
	 * is never empty again, so CE never calls {@code init()} again and only reads it.
	 */
	private static void fillParsers() {
		ParserFactory.init();
		log.info("Filled LogicalDOC's parsers for {} extensions", ParserFactory.getExtensions().size());
	}

	/**
	 * Tells a listener that Healdan has started. One that fails is logged and the
	 * start goes on: its data is migrated and seeded already, and LogicalDOC
	 * still serves what the listener's work doesn't touch. That holds for an
	 * Error such as a class missing from a plugin's zip too, but not for the
	 * JVM's own failures (VirtualMachineError).
	 */
	private static void started(HealdanStartListener listener) {
		try {
			listener.started();
		} catch (VirtualMachineError e) {
			throw e;
		} catch (Throwable e) {
			log.error("{} failed to start: {}", listener.getClass().getSimpleName(), e.getMessage(), e);
		}
	}

	/**
	 * Migrates Healdan's tables, then runs the first-start seeds that haven't
	 * run yet, then registers the {@code admin} sign-in alert with CE's
	 * sessions, once: its template and settings come from a seed. Does nothing
	 * more when LogicalDOC's own schema doesn't exist yet: it runs again on the
	 * next start. Nothing here contacts a sign-in provider, so one that can't
	 * be reached never stops a start (M4 spec section 7.5).
	 * 
	 * @return true if the migrations and seeds ran
	 */
	public boolean run() {
		if (migrator.migrate() == Status.SKIPPED_NO_CE_SCHEMA) {
			log.info("LogicalDOC's schema doesn't exist yet, Healdan will set up its tables on the next start");
			return false;
		}
		seedRunner.runPending();
		// SessionManager adds a listener it already has no second time
		SessionManager.get().addListener(adminSignInAlert);
		return true;
	}
}
