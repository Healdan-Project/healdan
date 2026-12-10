// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.springframework.stereotype.Component;

import com.logicaldoc.healdan.admin.errors.ErrorCapture;
import com.logicaldoc.healdan.db.HealdanMigrator;
import com.logicaldoc.healdan.email.EmailIndexWorker;
import com.logicaldoc.healdan.preview.PreviewWorker;
import com.logicaldoc.healdan.seed.SeedRunner;
import com.logicaldoc.healdan.setting.HealdanSettings;
import com.logicaldoc.healdan.signin.AdminSignInAlert;
import com.logicaldoc.healdan.support.ConfigSnapshot;
import com.logicaldoc.healdan.support.LogCapture;
import com.logicaldoc.util.config.ContextProperties;
import com.logicaldoc.util.spring.Context;

/**
 * {@link HealdanStartup} tells each {@link HealdanStartListener} at a real start, after the seeds, and never from
 * {@code run()}, which every test's {@code setUp} calls (call 5). A real start fixes the settings Healdan keeps too.
 */
public class HealdanStartListenerTest extends AbstractHealdanTestCase {

	/** The first seed's marker, which a seed run writes again once it's gone */
	private static final String SEED_MARKER = "seed.settings";

	/**
	 * Remembers each call, and the first seed's marker as it was then. A bean in every context that has
	 * {@code healdan-core}'s test classes, where Spring finds no schema.
	 */
	@Component
	public static class Recorder implements HealdanStartListener {

		private final List<String> calls = new ArrayList<>();

		@Override
		public synchronized void started() {
			calls.add(String.valueOf(HealdanSettings.get().get(SEED_MARKER)));
		}

		synchronized List<String> calls() {
			return List.copyOf(calls);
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

	/** A real start, as Spring makes it */
	private static void start(HealdanStartup startup) {
		startup.prepare();
		startup.afterSingletonsInstantiated();
	}

	private static Recorder recorder() {
		return Context.get(Recorder.class);
	}

	/**
	 * Throws what a test arms it with, once, and remembers how many calls {@link Recorder} had then. Its name puts it
	 * before {@link Recorder} in the scan, so the recorder is the next listener. Does nothing unless armed.
	 */
	@Component
	public static class Breaker implements HealdanStartListener {

		static volatile Throwable armed;

		static volatile int recorderCallsBefore = -1;

		@Override
		public void started() {
			Throwable failure = armed;
			if (failure == null)
				return;
			armed = null;
			recorderCallsBefore = recorder().calls().size();
			if (failure instanceof Error error)
				throw error;
			throw (RuntimeException) failure;
		}

		static void reset() {
			armed = null;
			recorderCallsBefore = -1;
		}
	}

	@Override
	public void tearDown() throws IOException {
		Breaker.reset();
		super.tearDown();
	}

	@Test
	public void testAnErrorIsLoggedAndTheNextListenerStarts() {
		// A class missing from a plugin's zip
		Breaker.armed = new NoClassDefFoundError("com/example/Missing");

		try (LogCapture log = LogCapture.of(HealdanStartup.class)) {
			start(Context.get(HealdanStartup.class));

			assertEquals("the breaker ran first", 0, Breaker.recorderCallsBefore);
			assertEquals("the next listener started", 1, recorder().calls().size());
			assertTrue(log.lines().toString(), log.lines().stream()
					.anyMatch(line -> line.startsWith("ERROR Breaker failed to start: com/example/Missing")));
		}
	}

	@Test
	public void testTheJvmsOwnErrorIsThrown() {
		Breaker.armed = new InternalError("the JVM failed");

		InternalError thrown = assertThrows(InternalError.class, () -> start(Context.get(HealdanStartup.class)));

		assertEquals("the JVM failed", thrown.getMessage());
		assertEquals(0, Breaker.recorderCallsBefore);
	}

	@Test
	public void testStartCallsEachListenerOnceAfterTheSeeds() {
		HealdanSettings.get().delete(SEED_MARKER);
		assertNull(HealdanSettings.get().get(SEED_MARKER));

		start(Context.get(HealdanStartup.class));

		List<String> calls = recorder().calls();
		assertEquals(1, calls.size());
		assertNotNull("the seeds ran before the listener", HealdanSettings.get().get(SEED_MARKER));
		assertEquals("the seeds ran before the listener", HealdanSettings.get().get(SEED_MARKER), calls.get(0));
	}

	/**
	 * A real start fixes the settings Healdan keeps ({@code FixedSettings}, Admin app Stage 2 spec section 9.3), in
	 * the shared config every reader has: the test's config holds the web services on, as the channel tests need, and
	 * {@link #putConfigBack()} puts it back
	 */
	@Test
	public void testARealStartFixesTheSettings() {
		ContextProperties config = Context.get().getConfig();
		assertEquals("the test's config before the start", "true", config.getProperty("webservice.enabled"));

		start(Context.get(HealdanStartup.class));

		assertEquals("false", config.getProperty("webservice.enabled"));
		assertEquals("false", config.getProperty("default.anonymous.enabled"));
	}

	@Test
	public void testPreparingAloneCallsNone() {
		Context.get(HealdanStartup.class).prepare();

		assertEquals("Spring may still be making beans", List.of(), recorder().calls());
	}

	@Test
	public void testRunAloneCallsNone() {
		// setUp's run() called none
		assertEquals(List.of(), recorder().calls());

		Context.get(HealdanStartup.class).run();

		assertEquals(List.of(), recorder().calls());
	}

	@Test
	public void testNoCeSchemaCallsNone() throws Exception {
		// The context's own start found no CE schema, as the test database is loaded after it
		assertEquals(List.of(), recorder().calls());

		String empty = TestDatabase.create();
		try {
			HealdanStartup startup = new HealdanStartup(new HealdanMigrator(TestDatabase.dataSource(empty)),
					Context.get(SeedRunner.class), Context.get(PreviewWorker.class),
					Context.get(EmailIndexWorker.class), Context.get(AdminSignInAlert.class), Context.get(ErrorCapture.class));
			start(startup);

			assertEquals(List.of(), recorder().calls());
		} finally {
			TestDatabase.drop(empty);
		}
	}
}
