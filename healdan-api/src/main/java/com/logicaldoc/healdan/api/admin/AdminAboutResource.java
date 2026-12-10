// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api.admin;

import java.time.Instant;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;

import org.springframework.stereotype.Component;

import com.logicaldoc.healdan.admin.AdminArea;
import com.logicaldoc.healdan.admin.about.AboutInfo;
import com.logicaldoc.healdan.admin.about.AboutService;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.HttpHeaders;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

/**
 * {@code /v1/admin/about}: Settings &gt; About (Admin app Stage 2 spec section 7.9), read through
 * {@code healdan-core}'s {@link AboutService}, and its Download as a Report. Read-only, and nothing is recorded. Review
 * Focus 3: neither answer holds a secret, as the service masks the environment knowing every secret the server holds,
 * and the report is made from the same {@link AboutInfo} as the page.
 */
@Component
@Path("/v1/admin/about")
@AdminRoute(AdminArea.SETTINGS)
@Produces(MediaType.APPLICATION_JSON)
public class AdminAboutResource {

	private static final String TEXT = MediaType.TEXT_PLAIN + "; charset=UTF-8";

	private static final DateTimeFormatter FILE_TIME = DateTimeFormatter.ofPattern("yyyyMMdd-HHmmss")
			.withZone(ZoneOffset.UTC);

	/**
	 * @return About as it is now, its environment masked, {@code no-store}, as the report is: it holds the server's
	 *         environment, which no browser or proxy should keep
	 */
	@GET
	public Response about() {
		AboutInfo about = AboutService.get().read();
		return Response.ok(about).header(HttpHeaders.CACHE_CONTROL, "no-store").build();
	}

	/**
	 * Download as a Report: the page as text, masked as the page is, as an attachment named for when it was made, in
	 * UTC. It's {@code no-store}, as the server's other downloads are.
	 *
	 * @return the report
	 */
	@GET
	@Path("report")
	@Produces(TEXT)
	public Response report() {
		Instant made = Instant.now().truncatedTo(ChronoUnit.SECONDS);
		String text = AboutService.report(AboutService.get().read(), made);
		return Response.ok(text, TEXT)
				.header(HttpHeaders.CONTENT_DISPOSITION, "attachment; filename=\"%s\"".formatted(fileName(made)))
				.header(HttpHeaders.CACHE_CONTROL, "no-store").build();
	}

	/**
	 * @return the report's file name, letters, digits, hyphens and its dot only, such as
	 *         {@code healdan-about-20261209-104107.txt}
	 */
	static String fileName(Instant made) {
		return "healdan-about-" + FILE_TIME.format(made) + ".txt";
	}
}
