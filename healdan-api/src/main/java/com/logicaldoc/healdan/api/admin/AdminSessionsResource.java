// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api.admin;

import java.util.Date;

import org.springframework.stereotype.Component;

import com.logicaldoc.core.PersistenceException;
import com.logicaldoc.healdan.admin.AdminArea;
import com.logicaldoc.healdan.admin.Page;
import com.logicaldoc.healdan.admin.PersonRef;
import com.logicaldoc.healdan.admin.people.OpenSessions;
import com.logicaldoc.healdan.admin.people.SessionRow;
import com.logicaldoc.healdan.admin.people.SessionRow.Through;
import com.logicaldoc.healdan.api.ApiProblem;
import com.logicaldoc.healdan.api.Caller;
import com.logicaldoc.healdan.api.Paging;
import com.logicaldoc.healdan.api.admin.MatterView.PersonBrief;

import jakarta.ws.rs.DELETE;
import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.Response;

/**
 * {@code /v1/admin/sessions}: Monitoring's Signed In (Stage 2 spec section 7.11), the sessions open now on this
 * server, and Sign Out, through {@code healdan-core}'s {@link OpenSessions}, which closes a browser's session or
 * revokes a device's token, and records it. A session is named by its key, never LogicalDOC's session id. The checks
 * come in the admin API's order: a malformed parameter ({@code 400}), a key that names no session open now
 * ({@code 404}), then the caller's own session ({@code 409 own-session}).
 */
@Component
@Path("/v1/admin/sessions")
@AdminRoute(AdminArea.MONITORING)
@Produces(MediaType.APPLICATION_JSON)
public class AdminSessionsResource {

	/**
	 * {@code SessionRow}: a session open now. Never LogicalDOC's session id, nor a token.
	 */
	public record SessionView(String key, PersonBrief person, String through, String device, Date signedIn,
			Date lastActive, String address, boolean own) {

		static SessionView of(SessionRow row) {
			PersonRef person = row.person();
			return new SessionView(row.key(), new PersonBrief(person.id(), person.username(), person.name()),
					row.through().code(), row.device(), ListOrder.date(row.signedIn()),
					ListOrder.date(row.lastActive()), row.address(), row.own());
		}
	}

	/**
	 * @param user only this person's sessions
	 * @param through only those signed in through the {@code browser} or a {@code device}
	 * @param sort the column to sort by, {@code person} by default
	 * @param order {@code asc}, the default, or {@code desc}
	 * @param offset how many to skip
	 * @param limit the most to return
	 * @return a page of the sessions open now that match
	 */
	@GET
	public com.logicaldoc.healdan.api.model.Page<SessionView> list(@QueryParam("user") Long user,
			@QueryParam("through") String through, @QueryParam("sort") String sort, @QueryParam("order") String order,
			@QueryParam("offset") Integer offset, @QueryParam("limit") Integer limit) {
		String column = sort == null ? OpenSessions.PERSON : sort;
		if (!OpenSessions.sorts(column))
			throw ApiProblem.badRequest("Sort by person, through, signedIn, lastActive or address.");
		boolean descending = ListOrder.descending(order);
		AdminCheckoutsResource.notNegative("user", user);
		Through only = through == null ? null : Through.of(through);
		if (through != null && only == null)
			throw ApiProblem.badRequest("Give through as browser or device.");
		Paging paging = Paging.of(offset, limit);

		Caller caller = Caller.current();
		Page<SessionRow> page = OpenSessions.get().list(user, only, column, descending, paging.offset(),
				paging.limit(), caller.user(), caller.session().getSid());
		return new com.logicaldoc.healdan.api.model.Page<>(page.items().stream().map(SessionView::of).toList(),
				page.offset(), page.limit(), page.total());
	}

	/**
	 * Sign Out: ends one session. A browser's closes; a device's token is revoked, as Revoke on the person's page
	 * does, so the device has to sign in again.
	 *
	 * @param key the session's key, as the list gives it
	 * @return {@code 204}
	 */
	@DELETE
	@Path("{key}")
	public Response signOut(@PathParam("key") String key) {
		Caller caller = Caller.current();
		boolean done;
		try {
			done = OpenSessions.get().signOut(key, caller.user(), caller.session().getSid());
		} catch (OpenSessions.OwnSession e) {
			throw ApiProblem.conflict("own-session", e.getMessage());
		} catch (PersistenceException e) {
			throw new IllegalStateException("Can't sign a session out", e);
		}
		if (!done)
			throw ApiProblem.notFound("There's no session open with that key.");
		return Response.noContent().build();
	}
}
