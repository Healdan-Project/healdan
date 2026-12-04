// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan;

import static org.junit.Assert.assertEquals;

import java.util.ArrayList;
import java.util.List;

import org.junit.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;

import com.logicaldoc.healdan.db.HealdanMigrator;
import com.logicaldoc.healdan.email.EmailIndexWorker;
import com.logicaldoc.healdan.preview.PreviewWorker;
import com.logicaldoc.healdan.seed.SeedRunner;
import com.logicaldoc.healdan.signin.AdminSignInAlert;
import com.logicaldoc.util.spring.Context;

/**
 * {@link HealdanStartup} starts Healdan's threads only once Spring has made every bean. While Spring still makes
 * them, it lets another thread that asks for a bean make it without the lock the starting thread holds. If the
 * starting thread asks for the same bean as that thread finishes it, Spring can keep the bean without its
 * transactions until the next restart: from such a start on 2026-11-25, {@code FolderDAO} failed with "Could not
 * obtain transaction-synchronized Session" for four hours.
 */
public class HealdanStartupWorkersTest extends AbstractHealdanTestCase {

	/** What happened, in order */
	private final List<String> events = new ArrayList<>();

	private class RecordingWorker extends PreviewWorker {

		@Override
		public synchronized void start() {
			events.add("workers started");
		}
	}

	private class RealStart extends HealdanStartup {

		RealStart() {
			super(Context.get(HealdanMigrator.class), Context.get(SeedRunner.class), new RecordingWorker(),
					Context.get(EmailIndexWorker.class), Context.get(AdminSignInAlert.class));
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
		}
	}

	@Test
	public void testWorkersStartOnceSpringHasMadeEveryBean() {
		try (AnnotationConfigApplicationContext spring = new AnnotationConfigApplicationContext()) {
			// What HealdanStartup's @DependsOn names
			spring.registerBean("context", Object.class, Object::new);
			spring.registerBean("healdanHooksImpl", Object.class, Object::new);
			spring.registerBean("healdanStartup", HealdanStartup.class, RealStart::new);
			spring.registerBean("later", Later.class, Later::new);

			spring.refresh();

			assertEquals(List.of("migrated and seeded", "later bean made", "workers started"), events);
		}
	}
}
