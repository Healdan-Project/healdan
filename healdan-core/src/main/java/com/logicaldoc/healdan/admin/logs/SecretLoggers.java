// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.logs;

import java.util.List;

import org.apache.logging.log4j.Level;

/**
 * The parts of the server that write a secret to the log, or to the server's standard output, once their logger is
 * more detailed than a level, so that a Detail Level never makes Healdan leak one (Admin app Stage 2 spec section
 * 7.13). Each is a logger name, which covers every logger under it, and the most detailed level at which it writes
 * none. A survey, not a proof: found by reading LogicalDOC's code and its libraries' (log4j-core 2.24, CXF 4.0,
 * Spring Security 6.3, Hibernate 7.4, HttpClient 4.5 and 5.2, the AWS SDK 2.57) on 2026-12-09, at Task 14's review
 * and at Phase 4's final review, each library logger's name read from the jar the WAR ships; a part missed is added
 * here. None of Healdan's own code is here, as none of it writes a secret at any level, and Tomcat logs through its
 * own logging, not Log4j, so its request dumper and access log aren't reached by a level.
 * <p>
 * The list is of credentials: what lets someone in or acts as someone. It isn't of content. A level can still make
 * the log hold what a firm keeps private, which no entry here holds back: LogicalDOC's search at Debug writes every
 * search's words, Solr at Info each query, LogicalDOC's fillers part of a document's text and its data layer every
 * query's text. The Detail Levels tab and the Admin Guide say so.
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
			// The servlet session's id (JSESSIONID) as a sid is saved in it or taken off it: the servlet session holds
			// the sid, so its id signs its holder in. log.xml gives it Info of its own
			new Secret("com.logicaldoc.core.security.SessionManager", Level.INFO, "servlet session ids"),
			new Secret("com.logicaldoc.web.service.InfoServiceImpl", Level.INFO, "session ids"),
			new Secret("com.logicaldoc.web.data.SessionsDataServlet", Level.INFO, "the id of a session closed"),
			// The id of a password reset's ticket and of a download link's, either of which opens what it names
			new Secret("com.logicaldoc.web.PswRecovery", Level.INFO, "password reset tickets"),
			new Secret("com.logicaldoc.web.TicketDownload", Level.INFO, "download link tickets"),
			// The clean-up of a signed-in session's upload folder, at each HTTP session's end, logs the folder's
			// path at Debug, and the folder is named by the session's id, which CE's servlets still take from the
			// sid header or the ldoc-sid cookie while the CE session stays open
			new Secret("com.logicaldoc.web.UploadServlet", Level.INFO, "session ids"),
			// Spring Security's FilterChainProxy logs each request's line with its query string, "Securing ..." at
			// Debug and "No security for ..." at Trace: a sid given as ?sid=, and the reset and download tickets
			new Secret("org.springframework.security", Level.INFO, "request addresses with their tickets and sids"),
			// CXF, which serves Healdan's API, logs each request's headers at Debug (Headers.copyFromRequest, FINE),
			// Authorization masked but not Cookie: the User app's session cookie
			new Secret("org.apache.cxf.transport.http.Headers", Level.INFO, "requests' cookies"),
			// The CMIS and REST services, while they run (Admin app Stage 2 spec section 9.1 removes them)
			new Secret("com.logicaldoc.cmis.ServiceFactory", Level.INFO, "session ids"),
			new Secret("com.logicaldoc.webservice.rest.endpoint.RestAuthService", Level.INFO, "session ids"),
			// Apache HttpClient's wire and header logs: every request's headers, Authorization included, and bodies
			new Secret("org.apache.http.wire", Level.INFO, "requests' headers and bodies"),
			new Secret("org.apache.http.headers", Level.INFO, "requests' headers"),
			new Secret("org.apache.hc.client5.http.wire", Level.INFO, "requests' headers and bodies"),
			new Secret("org.apache.hc.client5.http.headers", Level.INFO, "requests' headers"),
			// HttpClient's cookie handling, 4 (which Solr's client brings) and 5: RequestAddCookies and
			// ResponseProcessCookies log each cookie sent and accepted, its value included, at Debug
			new Secret("org.apache.http.client.protocol", Level.INFO, "cookies with their values"),
			new Secret("org.apache.hc.client5.http.protocol", Level.INFO, "cookies with their values"),
			// Hibernate's flush lists up to 20 entities with every property at Debug (EntityPrinter, which in
			// Hibernate 7.4 logs through its core logger, org.hibernate.orm.core): a user's password hash and
			// second-factor key, a session's id
			new Secret("org.hibernate.orm.core", Level.INFO, "entities with every property"),
			// The AWS SDK's signers log the canonical request at Debug, which carries x-amz-security-token where the
			// credentials are a session's: DefaultV4RequestSigner (http-auth-aws) and Aws4Signer (auth)
			new Secret("software.amazon.awssdk.http.auth", Level.INFO, "storage requests' security tokens"),
			new Secret("software.amazon.awssdk.auth.signer", Level.INFO, "storage requests' security tokens"),
			// Every value bound to an SQL statement, at Trace: session ids, keys and whatever a row holds
			new Secret("org.hibernate.orm.jdbc.bind", Level.DEBUG, "values bound to SQL statements"),
			// Every value Hibernate reads from a result, at Trace: session ids, tickets, second-factor keys
			new Secret("org.hibernate.orm.jdbc.extract", Level.DEBUG, "values read from SQL results"),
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
