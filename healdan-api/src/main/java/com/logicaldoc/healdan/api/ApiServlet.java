// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api;

import java.util.List;

import org.apache.cxf.bus.extension.ExtensionManagerBus;
import org.apache.cxf.transport.servlet.CXFNonSpringServlet;

import com.logicaldoc.healdan.admin.AdminContext;

import jakarta.servlet.ServletConfig;
import jakarta.servlet.ServletException;
import jakarta.servlet.annotation.WebInitParam;
import jakarta.servlet.annotation.WebServlet;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;

/**
 * Serves Healdan's API at {@code /api/*} (spec section 10.2). Tomcat finds it
 * by its annotation in the plugin jar.
 * <p>
 * It runs on a CXF bus of its own. CE's {@code /services/*} servlet uses CXF's
 * Spring bus, and every {@code /services/rest} server hangs off that bus: a
 * servlet on it would answer them all under {@code /api/rest} too (spec
 * correction 4). CXF's list of services is hidden.
 */
@WebServlet(urlPatterns = "/api/*", loadOnStartup = 2, initParams = @WebInitParam(name = "hide-service-list-page", value = "true"))
public class ApiServlet extends CXFNonSpringServlet {

	private static final long serialVersionUID = 1L;

	private final transient List<Object> extraBeans;

	/**
	 * The constructor Tomcat uses.
	 */
	public ApiServlet() {
		this(List.of());
	}

	/**
	 * @param extraBeans objects to serve as resources besides the Spring beans,
	 *        for tests
	 */
	ApiServlet(List<Object> extraBeans) {
		this.extraBeans = List.copyOf(extraBeans);
	}

	/**
	 * Gives the servlet its own bus and starts the API's server on it.
	 * CXFNonSpringServlet's own version isn't called: it would replace the bus
	 * with one from {@code BusFactory}, which is CXF's Spring bus factory here.
	 */
	@Override
	protected void loadBus(ServletConfig servletConfig) {
		ExtensionManagerBus apiBus = new ExtensionManagerBus();
		apiBus.setId("healdan-api");
		apiBus.initialize();
		setBus(apiBus);
		ApiServer.start(getBus(), extraBeans);
	}

	/**
	 * Serves a request with nothing signed in on the thread before it, and
	 * nothing left after it, whatever happens: Tomcat's threads serve one
	 * request after another. Only here is it cleared, so that a streamed body
	 * (a document's content) still has its caller. The admin API's address
	 * ({@link AdminContext}) goes with it, here only too, so an export's
	 * streamed body still has it, and so does what a route opened for its
	 * body ({@link HeldStreams}), closed if the body didn't take it.
	 */
	@Override
	protected void invoke(HttpServletRequest request, HttpServletResponse response) throws ServletException {
		clear();
		try {
			super.invoke(request, response);
		} finally {
			clear();
		}
	}

	private static void clear() {
		TokenFilter.clear();
		AdminContext.clear();
		// What a streamed body didn't take, such as a ZIP's first file when the answer never began
		HeldStreams.closeAll();
	}
}
