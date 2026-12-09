// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api.admin;

import java.util.List;

import org.springframework.stereotype.Component;

import com.logicaldoc.core.PersistenceException;
import com.logicaldoc.healdan.admin.AdminArea;
import com.logicaldoc.healdan.admin.FieldRefusal;
import com.logicaldoc.healdan.admin.logs.LogLevels;
import com.logicaldoc.healdan.api.ApiProblem;
import com.logicaldoc.healdan.api.Caller;
import com.logicaldoc.healdan.api.admin.MonitoringView.LevelBody;
import com.logicaldoc.healdan.api.admin.MonitoringView.LogLevelList;
import com.logicaldoc.healdan.api.admin.MonitoringView.LogLevelView;
import com.logicaldoc.healdan.api.model.FieldError;

import jakarta.ws.rs.Consumes;
import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.PUT;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.PathSegment;

/**
 * {@code /v1/admin/log/levels}: the Server Log's Detail Levels (Admin app Stage 2 spec section 7.13), through
 * {@code healdan-core}'s {@link LogLevels}, which checks, keeps, applies and records each change. A root of its own
 * beside {@code AdminLogsResource}'s {@code /v1/admin/logs}, whose {@code {name}/lines} would otherwise meet
 * {@code levels/{logger}} for a log named {@code levels}. The routes record nothing and open no transaction.
 * <p>
 * A part is named by its logger's name, a Java package's or class's (an inner class's {@code $} included), as one path
 * segment: such a name holds no {@code /} or {@code ;}. Each change answers the tab as it is then. The checks come in
 * the admin API's order: the body and a path segment with matrix parameters ({@code 400}); then for a {@code PUT},
 * the service's {@code 422 validation} for the name ({@code logger}: {@code invalid}, {@code too-long}) and the level
 * ({@code level}: {@code invalid}, or {@code required} when it's left out), both at once, and
 * {@code 409 refused} for a level that would have the part write a secret
 * ({@link com.logicaldoc.healdan.admin.logs.LevelRevealsSecrets}, through the {@code ProblemMapper}); for a
 * {@code DELETE}, {@code 404} for a part with no level set, a name that can't be a logger's included, as it names
 * nothing.
 */
@Component
@Path("/v1/admin/log/levels")
@AdminRoute(AdminArea.MONITORING)
@Produces(MediaType.APPLICATION_JSON)
public class AdminLogLevelsResource {

	/** The parts Add a Part... suggests: Healdan's own packages */
	static final List<String> SUGGESTIONS = List.of("com.logicaldoc.healdan", "com.logicaldoc.healdan.admin",
			"com.logicaldoc.healdan.api", "com.logicaldoc.healdan.email", "com.logicaldoc.healdan.parser",
			"com.logicaldoc.healdan.preview", "com.logicaldoc.healdan.search", "com.logicaldoc.healdan.signin",
			"com.logicaldoc.healdan.storage", "com.logicaldoc.healdan.trash", "com.logicaldoc.healdan.web");

	private static final String NO_LEVEL = "There's no detail level set for that part.";

	/** The body's member, and the service's field, for the level */
	private static final String LEVEL = "level";

	/**
	 * @return the parts whose level was changed, by name, with the levels a part can have and the parts to suggest
	 */
	@GET
	public LogLevelList list() {
		return new LogLevelList(LogLevels.get().changed().stream().map(LogLevelView::of).toList(), LogLevels.LEVELS,
				SUGGESTIONS);
	}

	/**
	 * Sets a part's level, kept across restarts and applied at once. Setting the level it has changes nothing.
	 *
	 * @param logger the part's logger's name
	 * @param body the level
	 * @return the tab, as it is now
	 */
	@PUT
	@Path("{logger}")
	@Consumes(MediaType.APPLICATION_JSON)
	public LogLevelList set(@PathParam("logger") PathSegment logger, LevelBody body) {
		String name = name(logger);
		if (body == null)
			throw ApiProblem.badRequest("Send the level as a JSON object.");
		try {
			// A level left out is refused by the service with the name, every field at once, then named required
			LogLevels.get().set(name, body.level(), Caller.current().user());
		} catch (FieldRefusal e) {
			throw ApiProblem.validation(e.fields().stream()
					.map(field -> body.level() == null && LEVEL.equals(field.name())
							? new FieldError(LEVEL, FieldRefusal.REQUIRED, field.message())
							: new FieldError(field.name(), field.code(), field.message()))
					.toList());
		} catch (PersistenceException e) {
			// A rule's refusal is a veto, which the ProblemMapper answers 409 refused, wrapped or not
			throw new IllegalStateException("Can't set a part's detail level", e);
		}
		return list();
	}

	/**
	 * Reset: returns a part to the level the logging configuration gives it.
	 *
	 * @param logger the part's logger's name
	 * @return the tab, as it is now
	 */
	@DELETE
	@Path("{logger}")
	public LogLevelList reset(@PathParam("logger") PathSegment logger) {
		String name = name(logger);
		try {
			if (!LogLevels.get().reset(name, Caller.current().user()))
				throw ApiProblem.notFound(NO_LEVEL);
		} catch (FieldRefusal e) {
			// A name that can't be a logger's has no level to reset
			throw ApiProblem.notFound(NO_LEVEL);
		} catch (PersistenceException e) {
			throw new IllegalStateException("Can't reset a part's detail level", e);
		}
		return list();
	}

	/**
	 * @return the logger's name, as the path gives it, decoded
	 * @throws ApiProblem {@code 400 bad-request} for a segment with matrix parameters, which no logger's name holds
	 */
	private static String name(PathSegment logger) {
		if (!logger.getMatrixParameters().isEmpty())
			throw ApiProblem.badRequest("A part's name holds no ';'.");
		return logger.getPath();
	}
}
