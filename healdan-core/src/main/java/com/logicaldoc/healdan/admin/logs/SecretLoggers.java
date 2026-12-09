// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.logs;

import java.util.List;

import org.apache.logging.log4j.Level;

/**
 * The parts of the server that write a secret to the log, or to the server's standard output, once their logger is
 * more detailed than a level, so that a Detail Level never makes Healdan leak one (Admin app Stage 2 spec section
 * 7.13). Each is a logger name, which covers every logger under it, and the most detailed level at which it writes
 * none. Found by reading LogicalDOC's and its libraries' code on 2026-12-09; none of Healdan's own code is here, as
 * none of it writes a secret at any level.
 */
final class SecretLoggers {

	/**
	 * One part
	 *
	 * @param logger the logger's name, a class's or a package's
	 * @param most the most detailed level at which it writes no secret
	 * @param why what it writes beyond that, for the record of this list
	 */
	record Secret(String logger, Level most, String why) {

		/**
		 * @param name a logger's name
		 * @return whether this part's level reaches it: it is the part's logger or one under it
		 */
		boolean covers(String name) {
			return name.equals(logger) || name.startsWith(logger + ".");
		}
	}

	/** The parts, by name */
	static final List<Secret> ALL = List.of(
			// At Debug its sending turns on JavaMail's session debug (mail.debug, mail.debug.auth), which prints the
			// SMTP exchange to standard output, the AUTH command with the account's password in base64 included
			new Secret("com.logicaldoc.core.communication.EMailSender", Level.INFO,
					"the mail server's password"),
			// SessionFilter, LDDeferredSecurityContext and LDAuthenticationSuccessHandler log a request's session id,
			// which signs its holder in, at Debug
			new Secret("com.logicaldoc.core.security.spring", Level.INFO, "session ids"),
			new Secret("com.logicaldoc.web.service.InfoServiceImpl", Level.INFO, "session ids"),
			new Secret("com.logicaldoc.web.data.SessionsDataServlet", Level.INFO, "the id of a session closed"),
			// The id of a password reset's ticket and of a download link's, either of which opens what it names
			new Secret("com.logicaldoc.web.PswRecovery", Level.INFO, "password reset tickets"),
			new Secret("com.logicaldoc.web.TicketDownload", Level.INFO, "download link tickets"),
			// Apache HttpClient's wire and header logs: every request's headers, Authorization included, and bodies
			new Secret("org.apache.http.wire", Level.INFO, "requests' headers and bodies"),
			new Secret("org.apache.http.headers", Level.INFO, "requests' headers"),
			new Secret("org.apache.hc.client5.http.wire", Level.INFO, "requests' headers and bodies"),
			new Secret("org.apache.hc.client5.http.headers", Level.INFO, "requests' headers"),
			// Every value bound to an SQL statement, at Trace: session ids, keys and whatever a row holds
			new Secret("org.hibernate.orm.jdbc.bind", Level.DEBUG, "values bound to SQL statements"),
			new Secret("org.springframework.jdbc.core.StatementCreatorUtils", Level.DEBUG,
					"values bound to SQL statements"));

	private SecretLoggers() {
	}

	/**
	 * @param logger a logger's name
	 * @param level a level for it
	 * @return the part the level would have write a secret, or null
	 */
	static Secret refusing(String logger, Level level) {
		for (Secret secret : ALL)
			if (secret.covers(logger) && level.intLevel() > secret.most().intLevel())
				return secret;
		return null;
	}
}
