// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.web.data;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.util.List;

import org.apache.logging.log4j.Level;
import org.junit.Test;

import com.logicaldoc.core.document.DocumentDAO;
import com.logicaldoc.util.servlet.MockServletRequest;
import com.logicaldoc.web.AbstractWPTestCase;
import com.logicaldoc.web.LogCapture;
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
		// The fixture's documents are all live: boss deletes 4, which only the report's menu shows the admin
		DocumentDAO.get().jdbcUpdate(
				"update ld_document set ld_deleted=1, ld_deleteuserid=2, ld_deleteuser='Marco Meschieri' where ld_id=4");

		try (LogCapture log = new LogCapture(DeletedDocsDataServlet.class)) {
			String xml = report();

			assertTrue(xml, xml.contains("<document><id>4</id>"));
			assertEquals(List.of(), log.errors());
			List<String> debug = log.messages(Level.DEBUG);
			assertTrue(debug.toString(), debug.stream().anyMatch(line -> line.contains("from ld_document A")));
		}
	}

	/**
	 * @return the report the admin gets
	 */
	private String report() throws Exception {
		MemoryResponse response = new MemoryResponse();
		// HttpServlet's public entry, which calls the data servlet's own service method
		new DeletedDocsDataServlet().service((ServletRequest) new MockServletRequest(servletSession),
				(ServletResponse) response);
		assertNull(response.error());
		return response.text();
	}
}
