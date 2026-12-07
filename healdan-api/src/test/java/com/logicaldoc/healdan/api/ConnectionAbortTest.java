// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import org.junit.Test;
import org.springframework.mock.web.MockHttpServletResponse;

import jakarta.servlet.http.HttpServletResponseWrapper;

/**
 * {@link ConnectionAbort} asks Tomcat's connector to close a connection at
 * once, through classes shaped as Tomcat's are: a facade holding the
 * connector's response in {@code response}, whose {@code getCoyoteResponse()}
 * takes {@code action(ActionCode.CLOSE_NOW, null)}. A real Tomcat 11 was tried
 * by hand: the body then ends with no last chunk.
 */
public class ConnectionAbortTest {

	/** As Coyote's {@code ActionCode} */
	public enum ActionCode {
		COMMIT, CLOSE_NOW
	}

	/** As Coyote's response */
	public static class Coyote {

		ActionCode asked;

		Object param = "unset";

		public void action(ActionCode code, Object param) {
			this.asked = code;
			this.param = param;
		}
	}

	/** As the connector's response */
	public static class Connector {

		final Coyote coyote = new Coyote();

		public Coyote getCoyoteResponse() {
			return coyote;
		}
	}

	/** As Tomcat's {@code ResponseFacade}, with its field */
	static class Facade extends MockHttpServletResponse {

		protected Connector response = new Connector();
	}

	@Test
	public void asksTheConnectorToCloseNow() {
		Facade facade = new Facade();

		assertTrue(ConnectionAbort.closeNow(facade));

		assertEquals(ActionCode.CLOSE_NOW, facade.response.coyote.asked);
		assertNull(facade.response.coyote.param);
	}

	@Test
	public void findsTheFacadeInsideWrappers() {
		Facade facade = new Facade();

		assertTrue(ConnectionAbort.closeNow(new HttpServletResponseWrapper(new HttpServletResponseWrapper(facade))));

		assertEquals(ActionCode.CLOSE_NOW, facade.response.coyote.asked);
	}

	@Test
	public void leavesAnyOtherResponseAsItIs() {
		MockHttpServletResponse mock = new MockHttpServletResponse();

		assertFalse(ConnectionAbort.closeNow(mock));
		assertFalse(mock.isCommitted());
	}
}
