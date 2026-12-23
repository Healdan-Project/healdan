// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api;

import static org.junit.Assert.assertEquals;

import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;

import org.apache.commons.io.FileUtils;
import org.junit.Before;
import org.junit.Test;

import com.fasterxml.jackson.databind.JsonNode;
import com.logicaldoc.core.document.DocumentEvent;
import com.logicaldoc.core.folder.Folder;
import com.logicaldoc.core.folder.FolderDAO;
import com.logicaldoc.core.security.Permission;
import com.logicaldoc.core.security.Tenant;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.core.store.FSStore;
import com.logicaldoc.core.store.Store;
import com.logicaldoc.healdan.matter.Client;
import com.logicaldoc.healdan.matter.ClientDAO;
import com.logicaldoc.healdan.matter.Matter;
import com.logicaldoc.healdan.navigation.MyMatters;

/**
 * {@code GET /v1/clients/recent} (M6 spec section 9.1), and one client by its
 * number with its matters, which opening a client shows.
 */
public class ClientResourceTest extends ApiTestCase {

	private User clerk;

	private Folder store;

	private Matter zebra;

	private Matter apple;

	@Before
	public void createLayout() throws Exception {
		FileUtils.deleteDirectory(((FSStore) Store.get()).getRoot());

		clerk = fx.user("clerk");
		store = fx.store("Client Work");
		fx.grant(store, clerk.getUserGroup(), Permission.READ, Permission.WRITE, Permission.DOWNLOAD);
		zebra = fx.matter(fx.client(1001, "Zebra Shipping"), 1, "Ships", store, "Documents");
		apple = fx.matter(fx.client(1002, "Apple Holdings"), 1, "Orchard", store, "Documents");
	}

	private void changeIn(Matter matter, long id) throws Exception {
		Folder documents = FolderDAO.get().findByName(FolderDAO.get().findById(matter.getFolderId()), "Documents",
				Tenant.DEFAULT_ID, true).get(0);
		Timestamp date = Timestamp.from(Instant.now().minus(Duration.ofHours(1)));
		jdbc().update("""
				insert into ld_history (ld_id, ld_lastmodified, ld_creation, ld_recordversion, ld_deleted,
				                        ld_tenantid, ld_folderid, ld_userid, ld_username, ld_date, ld_event,
				                        ld_notified)
				values (?, ?, ?, 1, 0, ?, ?, ?, ?, ?, ?, 0)
				""", id, date, date, Tenant.DEFAULT_ID, documents.getId(), clerk.getId(), clerk.getUsername(), date,
				DocumentEvent.STORED.toKey());
	}

	@Test
	public void testEmptyAtFirst() throws Exception {
		ApiResponse response = get("/api/v1/clients/recent").token(signIn(clerk)).send();
		assertEquals(response.toString(), 200, response.status());
		assertEquals(0, response.json().size());
	}

	@Test
	public void testClientsOfRecentAndMyMatters() throws Exception {
		changeIn(zebra, 3_000_001L);
		MyMatters.get().add(clerk.getId(), apple.getFolderId());

		ApiResponse response = get("/api/v1/clients/recent").token(signIn(clerk)).send();

		assertEquals(response.toString(), 200, response.status());
		JsonNode clients = response.json();
		assertEquals(2, clients.size());
		assertEquals(1002, clients.get(0).path("number").asLong());
		assertEquals("Apple Holdings", clients.get(0).path("name").textValue());
		assertEquals(1001, clients.get(1).path("number").asLong());
		assertEquals("Zebra Shipping", clients.get(1).path("name").textValue());
	}

	@Test
	public void testUnreadableMatterIsLeftOut() throws Exception {
		User outsider = fx.user("outsider");
		MyMatters.get().add(clerk.getId(), apple.getFolderId());
		changeIn(zebra, 3_000_002L);
		// Another person's list never shows through
		assertEquals(0, get("/api/v1/clients/recent").token(signIn(outsider)).send().json().size());

		jdbc().update("delete from ld_folder_acl where ld_folderid in (?, ?)", store.getId(), apple.getFolderId());
		FolderDAO.get().evict(Folder.class, apple.getFolderId());
		FolderDAO.get().evict(Folder.class, store.getId());

		// Apple's workspace is no longer readable; Zebra's still is
		JsonNode clients = get("/api/v1/clients/recent").token(signIn(clerk)).send().json();
		assertEquals(clients.toString(), 1, clients.size());
		assertEquals(1001, clients.get(0).path("number").asLong());
	}

	/** The numbers of a page's matters, as client.matter */
	private static List<String> numbers(ApiResponse response) throws Exception {
		assertEquals(response.toString(), 200, response.status());
		List<String> numbers = new ArrayList<>();
		for (JsonNode matter : response.json().path("items"))
			numbers.add(matter.path("client").path("number").asLong() + "." + matter.path("number").asLong());
		return numbers;
	}

	/** Takes away everyone's rights on the matter's workspace but the administrators' */
	private void close(Matter matter) throws Exception {
		jdbc().update("delete from ld_folder_acl where ld_folderid = ?", matter.getFolderId());
		FolderDAO.get().evict(Folder.class, matter.getFolderId());
	}

	@Test
	public void testOneClient() throws Exception {
		ApiResponse response = get("/api/v1/clients/1002").token(signIn(clerk)).send();

		assertEquals(response.toString(), 200, response.status());
		assertEquals(apple.getClientId(), response.json().path("id").asLong());
		assertEquals(1002, response.json().path("number").asLong());
		assertEquals("Apple Holdings", response.json().path("name").textValue());
	}

	/**
	 * A client's list has its own matters only. The Clients search also finds
	 * the clients whose names contain the number, as a typed search should.
	 */
	@Test
	public void testMattersOfThatClientOnly() throws Exception {
		fx.matter(fx.client(7, "Orchard Lane Dairy"), 1, "Milk Contract", store, "Documents");
		fx.matter(fx.client(1003, "7-Star Couriers"), 4, "Van Leases", store, "Documents");
		String token = signIn(clerk);

		ApiResponse matters = get("/api/v1/clients/7/matters").token(token).send();
		assertEquals(List.of("7.1"), numbers(matters));
		assertEquals("7.1 \u2013 Milk Contract", matters.json().path("items").get(0).path("display").textValue());
		assertEquals("Orchard Lane Dairy",
				matters.json().path("items").get(0).path("client").path("name").textValue());

		assertEquals(List.of("7.1", "1003.4"),
				numbers(get("/api/v1/search?scope=clients&q=7").token(token).send()));
		assertEquals(List.of("1003.4"),
				numbers(get("/api/v1/search?scope=clients&q=couriers").token(token).send()));
	}

	@Test
	public void testMattersByNumberInPages() throws Exception {
		Client client = ClientDAO.get().findByNumber(1001);
		fx.matter(client, 10, "Salvage", store, "Documents");
		fx.matter(client, 2, "Crew", store, "Documents");
		String token = signIn(clerk);

		ApiResponse all = get("/api/v1/clients/1001/matters").token(token).send();
		assertEquals(List.of("1001.1", "1001.2", "1001.10"), numbers(all));
		assertEquals(3, all.json().path("total").asLong());

		ApiResponse second = get("/api/v1/clients/1001/matters?offset=1&limit=1").token(token).send();
		assertEquals(List.of("1001.2"), numbers(second));
		assertEquals(3, second.json().path("total").asLong());
		assertEquals(List.of(), numbers(get("/api/v1/clients/1001/matters?offset=3").token(token).send()));

		assertEquals(400, get("/api/v1/clients/1001/matters?limit=0").token(token).send().status());
	}

	@Test
	public void testUnreadableMattersAreLeftOut() throws Exception {
		Matter crew = fx.matter(ClientDAO.get().findByNumber(1001), 2, "Crew", store, "Documents");
		close(crew);
		String token = signIn(clerk);

		ApiResponse matters = get("/api/v1/clients/1001/matters").token(token).send();
		assertEquals(List.of("1001.1"), numbers(matters));
		assertEquals(1, matters.json().path("total").asLong());

		// An administrator reads every folder
		assertEquals(List.of("1001.1", "1001.2"),
				numbers(get("/api/v1/clients/1001/matters").token(signIn(fx.user("boss", "admin"))).send()));
	}

	/** A client the caller can read no matter of is the same 404 as one that doesn't exist */
	@Test
	public void testNoReadableMatterIsNotFound() throws Exception {
		close(apple);
		String token = signIn(clerk);
		for (String path : List.of("", "/matters")) {
			ApiResponse hidden = get("/api/v1/clients/1002" + path).token(token).send();
			ApiResponse unknown = get("/api/v1/clients/4004" + path).token(token).send();
			assertEquals(hidden.toString(), 404, hidden.status());
			assertEquals(unknown.toString(), 404, unknown.status());
			assertEquals(unknown.json().path("code"), hidden.json().path("code"));
			assertEquals("No client 1002", hidden.json().path("detail").textValue());
			assertEquals("No client 4004", unknown.json().path("detail").textValue());
		}
	}

	@Test
	public void testDeletedOrAnotherTenantsIsNotFound() throws Exception {
		String token = signIn(fx.user("boss", "admin"));
		assertEquals(200, get("/api/v1/clients/1002").token(token).send().status());
		assertEquals(200, get("/api/v1/clients/1001").token(token).send().status());

		// Its only matter's workspace is in the Trash
		jdbc().update("update ld_folder set ld_deleted = 1 where ld_id = ?", apple.getFolderId());
		jdbc().update("update hd_matter set ld_tenantid = 99 where ld_id = ?", zebra.getId());

		for (String path : List.of("/1001", "/1001/matters", "/1002", "/1002/matters"))
			assertEquals(path, 404, get("/api/v1/clients" + path).token(token).send().status());
	}
}
