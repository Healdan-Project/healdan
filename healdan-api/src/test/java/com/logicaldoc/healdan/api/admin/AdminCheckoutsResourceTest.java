// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api.admin;

import static com.logicaldoc.healdan.api.admin.AdminMattersResourceTest.assertProblem;
import static com.logicaldoc.healdan.support.HealdanFixtures.awaitVersionSaves;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.List;

import org.junit.Before;
import org.junit.Test;
import org.springframework.mock.web.MockHttpSession;

import com.fasterxml.jackson.databind.JsonNode;
import com.logicaldoc.core.PersistenceException;
import com.logicaldoc.core.document.Document;
import com.logicaldoc.core.document.DocumentDAO;
import com.logicaldoc.core.document.DocumentEvent;
import com.logicaldoc.core.document.DocumentHistory;
import com.logicaldoc.core.document.DocumentManager;
import com.logicaldoc.core.document.DocumentStatus;
import com.logicaldoc.core.folder.Folder;
import com.logicaldoc.core.folder.FolderDAO;
import com.logicaldoc.core.security.Tenant;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.healdan.api.ApiCall;
import com.logicaldoc.healdan.api.ApiResponse;
import com.logicaldoc.healdan.api.ApiTestCase;
import com.logicaldoc.healdan.matter.Matter;
import com.logicaldoc.healdan.token.ApiToken;
import com.logicaldoc.healdan.token.ApiTokens;
import com.logicaldoc.healdan.token.DeviceHolds;

/**
 * Monitoring's Checked Out's route, {@code GET /v1/admin/checkouts} (Stage 2 spec section 7.10), every answer checked
 * against {@code openapi-admin.yaml}: everyone's check-outs, each with who has it and what holds it, filtered, sorted
 * and paged; not locks, nor documents in the Trash; and a release through the public route takes one off.
 * <p>
 * Carol checks out Brief and then Memo, Dave Notes in between; Brief and Notes are in 1001.1, Memo in 1002.1.
 */
public class AdminCheckoutsResourceTest extends ApiTestCase {

	private static final String CHECKOUTS = "/api/v1/admin/checkouts";

	private MockHttpSession web;

	private User carol;

	private User dave;

	private Matter charter;

	private Matter lease;

	private Document brief;

	private Document notes;

	private Document memo;

	@Before
	public void prepare() throws Exception {
		User boss = fx.user("boss", "admin");
		web = signInWeb(boss);
		User admin = fx.admin();
		carol = fx.user("carol");
		dave = fx.user("dave");
		Folder store = fx.store("Client Work");
		charter = fx.matter(fx.client(1001, "Ashcombe"), 1, "Charter", store, "Documents");
		lease = fx.matter(fx.client(1002, "Bexley"), 1, "Lease", store, "Documents");
		brief = fx.upload(documents(charter), "Brief.docx", "one", admin);
		notes = fx.upload(documents(charter), "notes.txt", "two", admin);
		memo = fx.upload(documents(lease), "Memo.docx", "three", admin);
		Document locked = fx.upload(documents(charter), "locked.txt", "four", admin);
		Document trashed = fx.upload(documents(charter), "trashed.txt", "five", admin);
		awaitVersionSaves();
		checkout(brief, carol);
		Thread.sleep(20);
		checkout(notes, dave);
		Thread.sleep(20);
		checkout(memo, carol);
		DocumentHistory lock = fx.documentHistory(carol);
		lock.setEvent(DocumentEvent.LOCKED);
		DocumentManager.get().lock(locked.getId(), DocumentStatus.LOCKED, lock);
		checkout(trashed, dave);
		jdbc().update("update ld_document set ld_deleted = 1 where ld_id = ?", trashed.getId());
	}

	@Test
	public void testTheList() throws Exception {
		ApiToken laptop = ApiTokens.get().issue(carol, "Healdan Helper on MacBook", "mac-1", null, null, null).row();
		DeviceHolds.get().record(DocumentDAO.get().findById(brief.getId()), laptop, "Word");

		ApiResponse response = get(CHECKOUTS).webSession(web).send();

		assertEquals(response.toString(), 200, response.status());
		JsonNode body = response.json();
		// The oldest first; no lock, nothing in the Trash
		assertEquals(List.of(number(brief), number(notes), number(memo)), numbers(body));
		assertEquals(3, body.path("total").asLong());
		assertEquals(0, body.path("offset").asInt());
		assertEquals(50, body.path("limit").asInt());
		JsonNode first = body.path("items").get(0);
		assertEquals("Brief.docx", first.path("title").textValue());
		assertEquals("1.0", first.path("fileVersion").textValue());
		assertEquals(charter.getId(), first.path("matter").path("id").asLong());
		assertEquals("1001.1", first.path("matter").path("number").textValue());
		assertEquals("Charter", first.path("matter").path("name").textValue());
		assertEquals(carol.getId(), first.path("checkedOutTo").path("id").asLong());
		assertEquals("carol", first.path("checkedOutTo").path("username").textValue());
		assertEquals("carol carol", first.path("checkedOutTo").path("name").textValue());
		assertNotNull(first.path("since").textValue());
		assertEquals("Healdan Helper on MacBook", first.path("device").textValue());
		assertEquals("mac-1", first.path("deviceId").textValue());
		assertEquals("Word", first.path("app").textValue());
		JsonNode second = body.path("items").get(1);
		assertEquals("dave", second.path("checkedOutTo").path("username").textValue());
		assertTrue(second.path("device").isNull());
		assertTrue(second.path("app").isNull());

		// Released through the public route, as the screen's Release does, it's gone
		ApiResponse released = delete("/api/v1/documents/" + number(notes) + "/checkout").webSession(web).send();
		assertEquals(released.toString(), 200, released.status());
		assertEquals(List.of(number(brief), number(memo)), numbers(get(CHECKOUTS).webSession(web).send().json()));
	}

	@Test
	public void testFiltersSortAndPaging() throws Exception {
		jdbc().update("update ld_history set ld_date = ? where ld_docid = ? and ld_event = ?",
				Timestamp.from(Instant.now().minus(40, ChronoUnit.DAYS)), brief.getId(),
				DocumentEvent.CHECKEDOUT.toKey());

		assertEquals(List.of(number(brief), number(memo)), list("?user=" + carol.getId()));
		assertEquals(List.of(number(memo)), list("?matter=" + lease.getId()));
		assertEquals(List.of(number(brief)), list("?olderThan=30"));
		assertEquals(List.of(number(brief)), list("?user=" + carol.getId() + "&matter=" + charter.getId()
				+ "&olderThan=30"));
		assertEquals(List.of(), list("?user=" + dave.getId() + "&matter=" + lease.getId()));
		assertEquals(List.of(), list("?user=999999"));
		assertEquals(List.of(), list("?matter=999999"));

		assertEquals(List.of(number(memo), number(notes), number(brief)), list("?order=desc"));
		assertEquals(List.of(number(memo), number(notes), number(brief)), list("?sort=docNumber&order=desc"));
		assertEquals(List.of(number(brief), number(memo), number(notes)), list("?sort=title"));
		assertEquals(List.of(number(notes), number(brief), number(memo)), list("?sort=checkedOutTo&order=desc"));
		JsonNode page = get(CHECKOUTS + "?sort=docNumber&offset=1&limit=1").webSession(web).send().json();
		assertEquals(List.of(number(notes)), numbers(page));
		assertEquals(3, page.path("total").asLong());

		for (String query : List.of("?sort=matter", "?sort=Since", "?order=up", "?olderThan=-1", "?olderThan=x",
				"?user=-1", "?user=x", "?matter=-1", "?offset=-1", "?limit=0", "?limit=201"))
			assertProblem(get(CHECKOUTS + query).webSession(web).send(), 400, "bad-request", null);
	}

	@Test
	public void testNonAdministrator403() throws Exception {
		MockHttpSession clerk = signInWeb(fx.user("clerk"));
		for (ApiCall call : List.of(get(CHECKOUTS)))
			assertProblem(call.webSession(clerk).send(), 403, "admins-only", null);
		assertProblem(get(CHECKOUTS).token(signInAdmin()).send(), 403, "web-session-only", null);
	}

	private List<Long> list(String query) {
		ApiResponse response = get(CHECKOUTS + query).webSession(web).send();
		assertEquals(response.toString(), 200, response.status());
		return numbers(response.json());
	}

	private static List<Long> numbers(JsonNode page) {
		List<Long> numbers = new ArrayList<>();
		page.path("items").forEach(item -> numbers.add(item.path("docNumber").asLong()));
		assertFalse(page.path("items").isMissingNode());
		return numbers;
	}

	private static Folder documents(Matter matter) throws PersistenceException {
		Folder workspace = FolderDAO.get().findById(matter.getFolderId());
		return FolderDAO.get().findByName(workspace, "Documents", Tenant.DEFAULT_ID, true).get(0);
	}

	private void checkout(Document doc, User as) throws Exception {
		DocumentHistory history = fx.documentHistory(as);
		history.setEvent(DocumentEvent.CHECKEDOUT);
		DocumentManager.get().checkout(doc.getId(), history);
	}

	private static long number(Document doc) throws PersistenceException {
		return Long.parseLong(DocumentDAO.get().findById(doc.getId()).getCustomId());
	}
}
