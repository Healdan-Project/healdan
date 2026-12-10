// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api.admin;

import java.util.Date;

import org.springframework.stereotype.Component;

import com.logicaldoc.healdan.admin.AdminArea;
import com.logicaldoc.healdan.admin.Page;
import com.logicaldoc.healdan.admin.PersonRef;
import com.logicaldoc.healdan.admin.people.AllCheckouts;
import com.logicaldoc.healdan.admin.people.CheckedOut;
import com.logicaldoc.healdan.admin.people.CheckoutFilter;
import com.logicaldoc.healdan.admin.people.CheckoutRow;
import com.logicaldoc.healdan.api.ApiProblem;
import com.logicaldoc.healdan.api.Caller;
import com.logicaldoc.healdan.api.Paging;
import com.logicaldoc.healdan.api.admin.MatterView.PersonBrief;
import com.logicaldoc.healdan.api.admin.PeopleView.MatterBrief;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;

/**
 * {@code /v1/admin/checkouts}: Monitoring's Checked Out (Stage 2 spec section 7.10), everyone's check-outs, through
 * {@code healdan-core}'s {@link AllCheckouts}, which reads them as a person's page does. It only reads and records
 * nothing; Release is the public API's {@code DELETE /v1/documents/{docNumber}/checkout}, as on a person's page.
 */
@Component
@Path("/v1/admin/checkouts")
@AdminRoute(AdminArea.MONITORING)
@Produces(MediaType.APPLICATION_JSON)
public class AdminCheckoutsResource {

	/**
	 * {@code CheckoutRow}: a check-out, as Checked Out lists it.
	 */
	public record CheckoutView(long docNumber, String fileVersion, String title, MatterBrief matter,
			PersonBrief checkedOutTo, Date since, String device, String deviceId, String app) {

		static CheckoutView of(CheckoutRow row) {
			CheckedOut held = row.checkout();
			CheckedOut.Matter matter = held.matter();
			PersonRef holder = row.holder();
			return new CheckoutView(held.docNumber(), held.fileVersion(), held.title(),
					matter != null ? new MatterBrief(matter.id(), matter.number(), matter.name()) : null,
					new PersonBrief(holder.id(), holder.username(), holder.name()), ListOrder.date(held.since()),
					held.device(), held.deviceId(), held.app());
		}
	}

	/**
	 * @param user only this person's check-outs
	 * @param matter only those of documents in this matter
	 * @param olderThan only those made more than this many days ago
	 * @param sort the column to sort by, {@code since} by default
	 * @param order {@code asc}, the default, or {@code desc}
	 * @param offset how many to skip
	 * @param limit the most to return
	 * @return a page of the check-outs that match
	 */
	@GET
	public com.logicaldoc.healdan.api.model.Page<CheckoutView> list(@QueryParam("user") Long user,
			@QueryParam("matter") Long matter, @QueryParam("olderThan") Integer olderThan,
			@QueryParam("sort") String sort, @QueryParam("order") String order, @QueryParam("offset") Integer offset,
			@QueryParam("limit") Integer limit) {
		String column = sort == null ? AllCheckouts.SINCE : sort;
		if (!AllCheckouts.sorts(column))
			throw ApiProblem.badRequest("Sort by since, docNumber, title or checkedOutTo.");
		boolean descending = ListOrder.descending(order);
		notNegative("user", user);
		notNegative("matter", matter);
		if (olderThan != null && olderThan < 0)
			throw ApiProblem.badRequest("Give olderThan as a number of days from 0.");
		Paging paging = Paging.of(offset, limit);

		Page<CheckoutRow> page = AllCheckouts.get().list(Caller.current().user().getTenantId(),
				new CheckoutFilter(user, matter, olderThan), column, descending, paging.offset(), paging.limit());
		return new com.logicaldoc.healdan.api.model.Page<>(page.items().stream().map(CheckoutView::of).toList(),
				page.offset(), page.limit(), page.total());
	}

	static void notNegative(String name, Long value) {
		if (value != null && value < 0)
			throw ApiProblem.badRequest("The %s can't be negative.".formatted(name));
	}
}
