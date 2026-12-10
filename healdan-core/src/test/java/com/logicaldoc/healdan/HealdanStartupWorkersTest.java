// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import javax.sql.DataSource;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.slf4j.LoggerFactory;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.jdbc.core.JdbcTemplate;

import com.logicaldoc.healdan.admin.errors.ErrorCapture;
import com.logicaldoc.healdan.db.HealdanMigrator;
import com.logicaldoc.healdan.email.EmailIndex;
import com.logicaldoc.healdan.email.EmailIndexWorker;
import com.logicaldoc.healdan.preview.PreviewWorker;
import com.logicaldoc.healdan.seed.SeedRunner;
import com.logicaldoc.healdan.setting.HealdanSettings;
import com.logicaldoc.healdan.signin.AdminSignInAlert;
import com.logicaldoc.healdan.support.ConfigSnapshot;
import com.logicaldoc.healdan.util.CacheEvictor;
import com.logicaldoc.util.spring.Context;

/**
 * {@link HealdanStartup} starts Healdan's threads only once Spring has made every bean. While Spring still makes
 * them, it lets another thread that asks for a bean make it without the lock the starting thread holds. If the
 * starting thread asks for the same bean as that thread finishes it, Spring can keep the bean without its
 * transactions until the next restart: from such a start on 2026-11-25, {@code FolderDAO} failed with "Could not
 * obtain transaction-synchronized Session" for four hours.
 */
public class HealdanStartupWorkersTest extends AbstractHealdanTestCase {

	/** The logger the later bean logs its error through */
	private static final String LATER = "com.logicaldoc.healdan.LaterBean";

	/** What happened, in order */
	private final List<String> events = new ArrayList<>();

	private class RecordingWorker extends PreviewWorker {

		@Override
		public synchronized void start() {
			events.add("preview worker started");
		}
	}

	private class RecordingEmailWorker extends EmailIndexWorker {

		RecordingEmailWorker() {
			super(Context.get(DataSource.class), HealdanSettings.get(), Context.get(EmailIndex.class),
					Context.get(CacheEvictor.class));
		}

		@Override
		public synchronized void start() {
			events.add("email index worker started");
		}
	}

	private class RealStart extends HealdanStartup {

		RealStart() {
			super(Context.get(HealdanMigrator.class), Context.get(SeedRunner.class), new RecordingWorker(),
					new RecordingEmailWorker(), Context.get(AdminSignInAlert.class), Context.get(ErrorCapture.class));
		}

		@Override
		public boolean run() {
			events.add("migrated and seeded");
			return super.run();
		}
	}

	/** A bean Spring makes after {@link HealdanStartup} */
	private class Later {

		Later() {
			events.add("later bean made");
			LoggerFactory.getLogger(LATER).error("A later bean failed");
		}
	}

	/** context.properties before the test: a real start fixes FixedSettings' keys in it, which later tests read */
	private ConfigSnapshot config;

	@Before
	public void takeConfig() {
		config = ConfigSnapshot.take();
	}

	@After
	public void putConfigBack() throws IOException {
		config.restore();
	}

	/** Starts Healdan in a Spring context that makes a bean after it */
	private void start(AnnotationConfigApplicationContext spring) {
		// What HealdanStartup's @DependsOn names
		spring.registerBean("context", Object.class, Object::new);
		spring.registerBean("healdanHooksImpl", Object.class, Object::new);
		spring.registerBean("healdanStartup", HealdanStartup.class, RealStart::new);
		spring.registerBean("later", Later.class, Later::new);
		spring.refresh();
	}

	@Test
	public void testWorkersStartOnceSpringHasMadeEveryBean() {
		try (AnnotationConfigApplicationContext spring = new AnnotationConfigApplicationContext()) {
			start(spring);

			assertEquals(List.of("migrated and seeded", "later bean made", "preview worker started",
					"email index worker started"), events);
		}
	}

	@Test
	public void testAnErrorALaterBeanLogsReachesTheErrorsScreen() throws Exception {
		JdbcTemplate jdbc = new JdbcTemplate(Context.get(DataSource.class));
		try (AnnotationConfigApplicationContext spring = new AnnotationConfigApplicationContext()) {
			start(spring);

			// The error writer's thread writes it
			long deadline = System.nanoTime() + Duration.ofSeconds(60).toNanos();
			while (jdbc.queryForObject("select count(*) from hd_error where hd_logger = ?", Long.class, LATER) == 0) {
				assertTrue("the error wasn't written within a minute", System.nanoTime() < deadline);
				Thread.sleep(10);
			}
		}
	}
}
