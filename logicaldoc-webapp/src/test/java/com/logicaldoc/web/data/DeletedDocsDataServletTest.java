// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.web.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;

import org.apache.logging.log4j.Level;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.Logger;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Configurator;
import org.apache.logging.log4j.core.config.Property;
import org.junit.Test;

import com.logicaldoc.core.document.DocumentDAO;
import com.logicaldoc.util.servlet.MockServletRequest;
import com.logicaldoc.web.AbstractWPTestCase;
import com.logicaldoc.web.MemoryResponse;

import jakarta.servlet.ServletRequest;
import jakarta.servlet.ServletResponse;

/**
 * Healdan: Reports › Deleted documents logs its query at debug. CE logged it
 * at error each time the report was opened, and the Admin app's Errors screen,
 * which catches every error the server logs, listed the report as a fault.
 */
public class DeletedDocsDataServletTest extends AbstractWPTestCase {

	@Test
	public void testLogsItsQueryAtDebugNotError() throws Exception {
		// The fixture's documents are all live: the admin deletes 4
		DocumentDAO.get().jdbcUpdate(
				"update ld_document set ld_deleted=1, ld_deleteuserid=1, ld_deleteuser='Admin Admin' where ld_id=4");

		try (Capture log = new Capture()) {
			MemoryResponse response = new MemoryResponse();
			// HttpServlet's public entry, which calls the data servlet's own service method
			new DeletedDocsDataServlet().service((ServletRequest) new MockServletRequest(servletSession),
					(ServletResponse) response);

			assertNull(response.error());
			assertTrue(response.text(), response.text().contains("<document><id>4</id>"));
			assertEquals(List.of(), log.at(Level.ERROR));
			List<String> debug = log.at(Level.DEBUG);
			assertTrue(debug.toString(), debug.stream().anyMatch(line -> line.contains("from ld_document A")));
		}
	}

	/** Every line the servlet's logger writes while it's open, at debug and above */
	private static final class Capture extends AbstractAppender implements AutoCloseable {

		private final List<LogEvent> events = new CopyOnWriteArrayList<>();

		private final Logger logger;

		private final Level level;

		Capture() {
			super("capture-" + DeletedDocsDataServlet.class.getName(), null, null, true, Property.EMPTY_ARRAY);
			logger = (Logger) LogManager.getLogger(DeletedDocsDataServlet.class);
			level = logger.getLevel();
			Configurator.setLevel(logger.getName(), Level.DEBUG);
			start();
			logger.addAppender(this);
		}

		@Override
		public void append(LogEvent event) {
			events.add(event.toImmutable());
		}

		/**
		 * @return the messages logged at exactly this level
		 */
		List<String> at(Level wanted) {
			return events.stream().filter(event -> event.getLevel() == wanted)
					.map(event -> event.getMessage().getFormattedMessage()).toList();
		}

		@Override
		public void close() {
			logger.removeAppender(this);
			Configurator.setLevel(logger.getName(), level);
			stop();
		}
	}
}
