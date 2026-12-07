// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api;

import java.util.List;
import java.util.Locale;

import javax.sql.DataSource;

import org.apache.commons.lang.StringUtils;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import com.logicaldoc.core.security.user.Group;
import com.logicaldoc.healdan.api.model.GroupHit;
import com.logicaldoc.healdan.listing.ListingSql;
import com.logicaldoc.util.spring.Context;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;

/**
 * {@code GET /v1/groups?q=}: groups to pick in Add Person or Group, for anyone signed in (User app gaps spec, section
 * 9.4, D14), as {@code GET /v1/users} finds people. It lists what the Admin app's groups lookup lists: the caller's
 * tenant's live groups, LogicalDOC's own among them, never a person's own group or a deleted one.
 */
@Component
@Path("/v1/groups")
@Produces(MediaType.APPLICATION_JSON)
public class GroupResource {

	/** The most groups a search returns */
	static final int MAX_HITS = 20;

	/** Live groups, not a person's own, whose name holds the text, in any case, by name, then id */
	private static final String FIND = """
			select ld_id, ld_name from ld_group
			 where ld_tenantid = ? and ld_deleted = 0 and ld_type = %1$d and not ld_name like '!_user!_%%' %2$s
			   and lower(ld_name) like ? %2$s
			 order by lower(ld_name), ld_id
			 limit %3$d""".formatted(Group.Type.DEFAULT.ordinal(), ListingSql.LIKE_ESCAPE, MAX_HITS);

	/**
	 * @param q what to look for in a group's name, in any case, the whitespace at either end left out
	 * @return the groups that match, by name, at most 20
	 */
	@GET
	public List<GroupHit> find(@QueryParam("q") String q) {
		if (StringUtils.isBlank(q))
			throw ApiProblem.badRequest("Say what to look for, with q.");
		String text = ListingSql.containing(q.strip().toLowerCase(Locale.ROOT));
		return new JdbcTemplate(Context.get(DataSource.class)).query(FIND,
				(rs, n) -> new GroupHit(rs.getLong(1), rs.getString(2)), Caller.current().user().getTenantId(), text);
	}
}
