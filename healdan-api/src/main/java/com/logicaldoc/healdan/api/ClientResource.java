// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api;

import java.util.ArrayList;
import java.util.List;

import org.springframework.stereotype.Component;

import com.logicaldoc.core.PersistenceException;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.healdan.api.model.ClientEntryView;
import com.logicaldoc.healdan.api.model.ClientRef;
import com.logicaldoc.healdan.api.model.MatterView;
import com.logicaldoc.healdan.api.model.Page;
import com.logicaldoc.healdan.matter.Client;
import com.logicaldoc.healdan.matter.ClientDAO;
import com.logicaldoc.healdan.matter.Matter;
import com.logicaldoc.healdan.matter.MatterDAO;
import com.logicaldoc.healdan.navigation.RecentClients;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.PathParam;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;

/**
 * Clients (M6 spec section 9.1). Healdan has no list of clients but the
 * caller's recent ones. A client is found by its number, and only through a
 * matter the caller can read: one with none is the same {@code 404} as one
 * that doesn't exist.
 */
@Component
@Path("/v1/clients")
@Produces(MediaType.APPLICATION_JSON)
public class ClientResource {

	/**
	 * @return the clients of the caller's Recent Matters and My Matters, each
	 *         once, by name; a client appears only through a matter the caller
	 *         can read
	 */
	@GET
	@Path("recent")
	public List<ClientEntryView> recent() {
		try {
			return RecentClients.get().list(Caller.current().user().getId()).stream()
					.map(c -> new ClientEntryView(c.number(), c.name())).toList();
		} catch (PersistenceException e) {
			throw new IllegalStateException("Can't list Recent Clients", e);
		}
	}

	/**
	 * @param number the client's number
	 * @return the client
	 */
	@GET
	@Path("{number: [0-9]+}")
	public ClientRef get(@PathParam("number") long number) {
		User caller = Caller.current().user();
		try {
			Client client = ClientDAO.get().findByNumber(number);
			if (client == null || MatterDAO.get().countReadableByClient(client.getId(), caller) == 0)
				throw notFound(number);
			return new ClientRef(client.getId(), client.getNumber(), client.getName());
		} catch (PersistenceException e) {
			throw new IllegalStateException("Can't read client " + number, e);
		}
	}

	/**
	 * @param number the client's number
	 * @return the client's matters that the caller can read, by number, and no
	 *         other client's: the Clients search also matches names
	 */
	@GET
	@Path("{number: [0-9]+}/matters")
	public Page<MatterView> matters(@PathParam("number") long number, @QueryParam("offset") Integer offset,
			@QueryParam("limit") Integer limit) {
		Paging paging = Paging.of(offset, limit);
		User caller = Caller.current().user();
		try {
			MatterDAO matters = MatterDAO.get();
			Client client = ClientDAO.get().findByNumber(number);
			long total = client == null ? 0 : matters.countReadableByClient(client.getId(), caller);
			if (total == 0)
				throw notFound(number);
			List<MatterView> views = new ArrayList<>();
			for (Matter matter : matters.findReadableByClient(client.getId(), caller, paging.offset(), paging.limit()))
				views.add(ApiViews.matter(matter, null));
			return new Page<>(views, paging.offset(), paging.limit(), total);
		} catch (PersistenceException e) {
			throw new IllegalStateException("Can't list the matters of client " + number, e);
		}
	}

	private static ApiProblem notFound(long number) {
		return ApiProblem.notFound("No client " + number);
	}
}
