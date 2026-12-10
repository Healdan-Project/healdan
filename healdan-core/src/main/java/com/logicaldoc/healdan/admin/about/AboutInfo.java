// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.about;

import java.util.List;

/**
 * Settings &gt; About (Admin app Stage 2 spec section 7.9): Healdan, this server, its parts and its environment, read
 * at the request. Nothing in it is a secret: {@link #environment()} is masked by {@link EnvironmentMask}, and the
 * other members are facts About reads on purpose, never a setting's value.
 *
 * @param version Healdan's version, LogicalDOC's {@code product.release}, as the Dashboard's Server tile gives it; null
 *        when the configuration has none
 * @param build the commit the image was built from, as its build set {@code HEALDAN_REVISION}; null where it records
 *        none (a local build's {@code unknown}, or a server run outside Healdan's image)
 * @param licence Healdan's licence
 * @param basedOn what Healdan is a modified version of, credited through any rebrand
 * @param docs the address of Healdan's docs site
 * @param publicAddress the server's public address, as set ({@code server.url}); null when none is set that Healdan
 *        can use
 * @param database the database's product and version
 * @param java the Java runtime's version and vendor
 * @param memory the Java runtime's memory
 * @param system the operating system and the processors
 * @param timeZone the server's time zone, such as {@code Europe/London}
 * @param parts each plugin and its version, by id
 * @param environment each environment variable, Java system property and database fact, by scope then name
 */
public record AboutInfo(String version, String build, Licence licence, String basedOn, String docs,
		String publicAddress, Database database, Java java, Memory memory, OperatingSystem system, String timeZone,
		List<PartRow> parts, List<EnvironmentRow> environment) {

	/**
	 * @param id the licence's SPDX identifier
	 * @param name its name
	 * @param url where its text is
	 */
	public record Licence(String id, String name, String url) {
	}

	/**
	 * @param product the database's product, such as {@code PostgreSQL}
	 * @param version its major and minor version, such as {@code 18.1}
	 */
	public record Database(String product, String version) {
	}

	/**
	 * @param version the runtime's version, such as {@code 25.0.1+8-LTS}
	 * @param vendor its vendor, such as {@code Eclipse Adoptium}
	 */
	public record Java(String version, String vendor) {
	}

	/**
	 * @param usedBytes the heap in use
	 * @param totalBytes the heap the runtime holds now
	 * @param maxBytes the most heap it will take
	 */
	public record Memory(long usedBytes, long totalBytes, long maxBytes) {
	}

	/**
	 * @param name the operating system, such as {@code Linux}
	 * @param version its version
	 * @param architecture the processor's architecture, such as {@code amd64}
	 * @param processors the processors the runtime can use
	 */
	public record OperatingSystem(String name, String version, String architecture, int processors) {
	}
}
