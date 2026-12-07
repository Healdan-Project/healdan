// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package org.apache.catalina.connector;

import org.springframework.mock.web.MockHttpServletResponse;

/**
 * Healdan's test fakes, in the package of Tomcat's {@code ResponseFacade}, of
 * a Tomcat whose classes no longer match what {@code ConnectionAbort} asks
 * for, each one piece short. Tomcat itself isn't on the test classpath.
 */
public final class TomcatShapedResponses {

	private TomcatShapedResponses() {
	}

	/** No {@code response} field */
	public static class WithoutField extends MockHttpServletResponse {
	}

	/** A connector's response with no {@code getCoyoteResponse()} */
	public static class WithoutCoyote extends MockHttpServletResponse {

		protected Object response = new Object();
	}

	/** As Coyote's {@code ActionCode}, without {@code CLOSE_NOW} */
	public enum ShortActionCode {
		COMMIT
	}

	/** A Coyote response whose codes have no {@code CLOSE_NOW} */
	public static class ShortCoyote {

		public void action(ShortActionCode code, Object param) {
			// Never reached
		}
	}

	/** A connector's response whose Coyote response can't close now */
	public static class ShortConnector {

		public ShortCoyote getCoyoteResponse() {
			return new ShortCoyote();
		}
	}

	/** A Coyote response whose codes have no {@code CLOSE_NOW} */
	public static class WithoutCloseNow extends MockHttpServletResponse {

		protected ShortConnector response = new ShortConnector();
	}
}
