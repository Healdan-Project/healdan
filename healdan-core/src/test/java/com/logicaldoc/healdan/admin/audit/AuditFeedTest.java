// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.audit;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.StringWriter;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Date;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

import javax.sql.DataSource;

import org.apache.logging.log4j.Level;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

import com.logicaldoc.core.communication.Message;
import com.logicaldoc.core.communication.Recipient;
import com.logicaldoc.core.communication.SystemMessage;
import com.logicaldoc.core.communication.SystemMessageDAO;
import com.logicaldoc.core.document.Document;
import com.logicaldoc.core.document.DocumentDAO;
import com.logicaldoc.core.document.DocumentManager;
import com.logicaldoc.core.folder.Folder;
import com.logicaldoc.core.folder.FolderDAO;
import com.logicaldoc.core.security.Client;
import com.logicaldoc.core.security.Device;
import com.logicaldoc.core.security.LoginThrottle;
import com.logicaldoc.core.security.Tenant;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.core.security.user.UserDAO;
import com.logicaldoc.core.security.user.UserEvent;
import com.logicaldoc.core.security.user.UserHistory;
import com.logicaldoc.core.security.user.UserHistoryDAO;
import com.logicaldoc.healdan.AbstractHealdanTestCase;
import com.logicaldoc.healdan.HealdanConstants;
import com.logicaldoc.healdan.HealdanRuleException;
import com.logicaldoc.healdan.admin.AdminArea;
import com.logicaldoc.healdan.admin.AdminContext;
import com.logicaldoc.healdan.admin.AdminEvent;
import com.logicaldoc.healdan.admin.AdminEvent.Change;
import com.logicaldoc.healdan.admin.AdminEvents;
import com.logicaldoc.healdan.admin.people.UserAdministration;
import com.logicaldoc.healdan.matter.Matter;
import com.logicaldoc.healdan.support.HealdanFixtures;
import com.logicaldoc.healdan.support.LogCapture;
import com.logicaldoc.util.spring.Context;

/**
 * The Audit Trail's one feed (Admin app spec sections 8.8 and 9.3; rulings P5-R8 to P5-R14): the five sources merged
 * newest first, paged by a cursor that holds each source's place, every filter, the bounded reads, and the words.
 * Rows that need exact ids and times are written by JDBC; the rest by the writers that make them.
 */
public class AuditFeedTest extends AbstractHealdanTestCase {

	private static final Instant T0 = Instant.parse("2026-11-20T12:00:00Z");

	private static final String[] TABLES = { "ld_history", "ld_folder_history", "ld_user_history", "hd_admin_event",
			"hd_storage_event" };

	private final HealdanFixtures fx = new HealdanFixtures();

	private JdbcTemplate jdbc;

	private AuditFeed feed;

	private User admin;

	@Before
	public void prepare() throws Exception {
		jdbc = new JdbcTemplate(Context.get(DataSource.class));
		feed = AuditFeed.get();
		admin = fx.admin();
	}

	@After
	public void putBack() {
		feed.scanPerSource = AuditFeed.SCAN_PER_SOURCE;
		feed.sent = AuditFeed.NOBODY;
		AdminContext.clear();
	}

	@Test
	public void testTheBean() {
		assertSame(Context.get(AuditFeed.class), AuditFeed.get());
	}

	@Test
	public void testMergesTheFiveSourcesNewestFirst() throws Exception {
		empty();
		history("ld_history", 1001, T0.plusSeconds(60), 1L, "admin", "event.downloaded");
		history("ld_history", 1002, T0.plusSeconds(300), 1L, "admin", "event.checkedin");
		history("ld_history", 1003, T0.plusSeconds(540), 1L, "admin", "event.viewed");
		history("ld_folder_history", 2001, T0.plusSeconds(120), 1L, "admin", "event.folder.created");
		history("ld_folder_history", 2002, T0.plusSeconds(360), 1L, "admin", "event.folder.renamed");
		history("ld_user_history", 3001, T0.plusSeconds(180), 1L, "admin", "event.user.login");
		history("ld_user_history", 3002, T0.plusSeconds(420), 1L, "admin", "event.user.passwordchanged");
		adminRow(11, T0.plusSeconds(240), 1L, "admin", "client.renamed", "client", 5L, "Ashcombe", null);
		adminRow(12, T0.plusSeconds(480), 1L, "admin", "matter.created", "matter", 6L, "1001.1 Charter", null);
		storage(100, T0.plusSeconds(600), 1L, 1L, "admin", "key-shown");

		AuditPage page = feed.page(AuditQuery.all(100), admin);

		assertEquals(List.of("s100", "d1003", "a12", "u3002", "f2002", "d1002", "a11", "u3001", "f2001", "d1001"),
				ids(page.items()));
		assertNull(page.nextCursor());
		assertEquals(List.of("administration", "document", "administration", "user", "folder", "document",
				"administration", "sign-in", "folder", "document"), page.items().stream().map(AuditRow::kind).toList());
		assertEquals(List.of("Showed a recovery key", "Viewed", "Created a matter", "Password changed",
				"Renamed a folder", "Saved a new version", "Renamed a client", "Signed in", "Created a folder",
				"Downloaded"), page.items().stream().map(AuditRow::what).toList());
		assertEquals(T0.plusSeconds(600), page.items().get(0).when());
		assertEquals("key-shown", page.items().get(0).event());
	}

	@Test
	public void testPagesByCursorWithNoRepeatAndNoGapWhileRowsArrive() throws Exception {
		empty();
		Set<String> written = new HashSet<>();
		long minute = 0;
		for (int i = 0; i < 6; i++) {
			written.add("d" + history("ld_history", 1000 + i, T0.plusSeconds(60 * minute++), 1L, "admin", "event.viewed"));
			written.add("f" + history("ld_folder_history", 2000 + i, T0.plusSeconds(60 * minute++), 1L, "admin",
					"event.folder.created"));
			written.add("u" + history("ld_user_history", 3000 + i, T0.plusSeconds(60 * minute++), 1L, "admin",
					"event.user.login"));
			written.add("a" + adminRow(10 + i, T0.plusSeconds(60 * minute++), 1L, "admin", "client.renamed",
					"client", 1L, "C", null));
			written.add("s" + storage(100 + 50 * i, T0.plusSeconds(60 * minute++), 1L, 1L, "admin", "key-entered"));
		}

		List<AuditRow> seen = new ArrayList<>();
		AuditQuery query = AuditQuery.all(7);
		int arriving = 0;
		while (true) {
			AuditPage page = feed.page(query, admin);
			assertTrue(page.items().size() <= 7);
			seen.addAll(page.items());
			if (page.nextCursor() == null)
				break;
			// New rows arrive in every source between pages, newer than everything, with higher ids
			arriving++;
			Instant later = T0.plus(Duration.ofHours(1)).plusSeconds(arriving);
			history("ld_history", 5000 + arriving, later, 1L, "admin", "event.downloaded");
			history("ld_folder_history", 6000 + arriving, later, 1L, "admin", "event.folder.renamed");
			history("ld_user_history", 7000 + arriving, later, 1L, "admin", "event.user.logout");
			adminRow(500 + arriving, later, 1L, "admin", "client.created", "client", 2L, "D", null);
			storage(10000 + 50 * arriving, later, 1L, 1L, "admin", "key-shown");
			query = query.at(page.nextCursor());
			// No offset, no total: the cursor holds each source's place, and nothing else
			assertFalse(page.nextCursor().atEnd());
		}

		List<String> ids = ids(seen);
		assertEquals(written, Set.copyOf(ids));
		assertEquals("no repeat", ids.size(), Set.copyOf(ids).size());
		assertNewestFirst(seen);
		assertTrue(arriving >= 4);

		// A first page afresh starts with the rows that arrived
		AuditPage fresh = feed.page(AuditQuery.all(5), admin);
		assertTrue(fresh.items().stream().allMatch(row -> row.when().isAfter(T0.plus(Duration.ofMinutes(59)))));
	}

	@Test
	public void testASourceNoPageHasReachedKeepsItsPlace() throws Exception {
		empty();
		Set<String> written = new HashSet<>();
		for (int i = 0; i < 3; i++)
			written.add("d" + history("ld_history", 1000 + i, T0.plusSeconds(i), 1L, "admin", "event.viewed"));
		for (int i = 0; i < 10; i++)
			written.add("a" + adminRow(10 + i, T0.plusSeconds(100 + i), 1L, "admin", "client.renamed", "client", 1L,
					"C", null));

		AuditPage first = feed.page(AuditQuery.all(5), admin);
		assertEquals(List.of("a19", "a18", "a17", "a16", "a15"), ids(first.items()));
		// Newer than everything, in a source the first page took nothing from
		history("ld_history", 5000, T0.plusSeconds(1000), 1L, "admin", "event.downloaded");

		List<AuditRow> seen = new ArrayList<>(first.items());
		seen.addAll(all(AuditQuery.all(5).at(first.nextCursor())));

		assertEquals(written, Set.copyOf(ids(seen)));
		assertEquals(13, seen.size());
	}

	@Test
	public void testTheRealWritersRows() throws Exception {
		User alice = fx.user("alice");
		alice.setFirstName("Alice");
		alice.setName("Ng");
		UserDAO.get().store(alice);
		Folder store = fx.store("Client Work");
		Matter matter = fx.matter(fx.client(1001, "Ashcombe"), 1, "Charter Dispute", store, "Documents");
		Folder documents = child(matter.getFolderId(), "Documents");
		Document letter = fx.upload(documents, "Skeleton Argument.docx", "Dear Sir", alice);
		HealdanFixtures.awaitVersionSaves();
		Folder notes = fx.folder(documents, "Notes", alice);
		signIn(alice, "192.0.2.17");
		AdminContext.set("192.0.2.9");
		AdminEvents.get().record(new AdminEvent(AdminArea.PEOPLE, "user.changed", "user", alice.getId(),
				"Alice Ng (alice)", Map.of("email", new Change("a@example.com", "alice@example.com"),
						"password", Change.secret())),
				admin);
		AdminContext.clear();
		long backend = backend("Wasabi EU");
		storage(100, Instant.now(), backend, admin.getId(), "admin", "key-shown");
		storage(150, Instant.now(), 987654L, admin.getId(), "admin", "key-entered");

		List<AuditRow> rows = all(AuditQuery.all(200));

		AuditRow stored = only(rows, row -> row.kind().equals("document") && row.event().equals("event.stored")
				&& row.who() != null && row.who().equals("Alice Ng"));
		String docNumber = DocumentDAO.get().findById(letter.getId()).getCustomId();
		assertNotNull(docNumber);
		assertEquals(Long.valueOf(docNumber), stored.docNumber());
		assertEquals("# %s, Skeleton Argument.docx, version 1.0".formatted(docNumber), stored.detail());
		assertEquals(Long.valueOf(documents.getId()), stored.folderId());
		assertEquals("Filed", stored.what());
		assertNull(stored.changes());
		assertTrue(stored.id().startsWith("d"));

		AuditRow created = only(rows, row -> row.kind().equals("folder") && row.folderId() != null
				&& row.folderId() == notes.getId() && row.event().equals("event.folder.created"));
		assertEquals("Alice Ng", created.who());
		assertEquals(jdbc.queryForObject("select ld_path from ld_folder_history where ld_folderid = ?"
				+ " and ld_event = 'event.folder.created'", String.class, notes.getId()), created.detail());
		assertNull(created.docNumber());

		AuditRow login = only(rows, row -> row.kind().equals("sign-in"));
		assertEquals("Alice Ng", login.who());
		assertEquals("Signed in", login.what());
		assertEquals("192.0.2.17", login.from());
		assertEquals(jdbc.queryForObject("select ld_device from ld_user_history where ld_event = 'event.user.login'",
				String.class), login.detail());
		assertTrue(login.detail(), login.detail().startsWith("Safari v18 on macOS"));
		assertNull(login.folderId());

		AuditRow changed = only(rows, row -> row.event().equals("user.changed"));
		assertEquals("administration", changed.kind());
		assertEquals("Changed a user", changed.what());
		assertEquals(fullName(admin), changed.who());
		assertEquals("192.0.2.9", changed.from());
		assertEquals("Alice Ng (alice)", changed.detail());
		assertNull(changed.folderId());
		assertEquals(List.of("email", "password"), List.copyOf(changed.changes().keySet()));
		assertEquals(new Change("a@example.com", "alice@example.com"), changed.changes().get("email"));
		assertTrue(changed.changes().get("password").isSecret());

		AuditRow shown = only(rows, row -> row.id().equals("s100"));
		assertEquals("administration", shown.kind());
		assertEquals("Wasabi EU", shown.detail());
		assertNull(shown.from());
		assertNull(shown.changes());
		assertEquals("Backend 987654", only(rows, row -> row.id().equals("s150")).detail());

		AuditRow matterCreated = only(rows, row -> row.event().equals("matter.created"));
		assertEquals("administration", matterCreated.kind());
		assertNotNull(matterCreated.changes());
		assertNewestFirst(rows);
	}

	@Test
	public void testEachKind() throws Exception {
		empty();
		history("ld_history", 1001, T0.plusSeconds(1), 1L, "admin", "event.viewed");
		history("ld_folder_history", 2001, T0.plusSeconds(2), 1L, "admin", "event.folder.created");
		history("ld_user_history", 3001, T0.plusSeconds(3), 1L, "admin", "event.user.login");
		history("ld_user_history", 3002, T0.plusSeconds(4), 1L, "admin", "event.user.logout");
		history("ld_user_history", 3003, T0.plusSeconds(5), 1L, "admin", "event.user.timeout");
		history("ld_user_history", 3004, T0.plusSeconds(6), 1L, "admin", "event.user.login.failed");
		history("ld_user_history", 3005, T0.plusSeconds(7), 1L, "admin", "event.user.passwordchanged");
		history("ld_user_history", 3006, T0.plusSeconds(8), 1L, "admin", null);
		adminRow(11, T0.plusSeconds(9), 1L, "admin", "client.renamed", "client", 5L, "Ashcombe", null);
		storage(100, T0.plusSeconds(10), 1L, 1L, "admin", "key-shown");

		assertEquals(List.of("u3004", "u3003", "u3002", "u3001"), ids(all(kinds("sign-in"))));
		assertEquals(List.of("u3006", "u3005"), ids(all(kinds("user"))));
		assertEquals(List.of("d1001"), ids(all(kinds("document"))));
		assertEquals(List.of("f2001"), ids(all(kinds("folder"))));
		assertEquals(List.of("s100", "a11"), ids(all(kinds("administration"))));
		assertEquals(List.of("u3006", "u3005", "u3004", "u3003", "u3002", "u3001", "d1001"),
				ids(all(kinds("sign-in", "user", "document"))));
		AuditRow none = only(all(kinds("user")), row -> row.id().equals("u3006"));
		assertEquals("", none.event());
		assertEquals("", none.what());
		assertThrows(IllegalArgumentException.class, () -> kinds("everything"));
	}

	@Test
	public void testThePersonFilter() throws Exception {
		User alice = fx.user("alice", "admin");
		User bob = fx.user("bob", "admin");
		Folder store = fx.store("Client Work");
		Matter matter = fx.matter(fx.client(1001, "Ashcombe"), 1, "Charter Dispute", store, "Documents");
		Folder documents = child(matter.getFolderId(), "Documents");
		Folder aliceFolder = fx.folder(documents, "Alice's", alice);
		fx.folder(documents, "Bob's", bob);
		fx.upload(aliceFolder, "a.txt", "a", alice);
		fx.upload(aliceFolder, "b.txt", "b", bob);
		signIn(alice, "192.0.2.1");
		signIn(bob, "192.0.2.2");
		AdminEvents events = AdminEvents.get();
		events.record(new AdminEvent(AdminArea.PEOPLE, "user.disabled", "user", alice.getId(), "alice", null), admin);
		events.record(new AdminEvent(AdminArea.PEOPLE, "user.disabled", "user", bob.getId(), "bob", null), admin);
		events.record(new AdminEvent(AdminArea.MATTERS, "client.created", "client", 3L, "Done by Alice", null),
				alice);
		events.record(new AdminEvent(AdminArea.PEOPLE, "group.changed", "group", alice.getId(), "Same id", null),
				admin);
		storage(100, Instant.now(), 1L, alice.getId(), "alice", "key-shown");
		storage(150, Instant.now(), 1L, bob.getId(), "bob", "key-shown");

		List<AuditRow> rows = all(person(alice.getId()));

		assertFalse(rows.isEmpty());
		for (AuditRow row : rows) {
			boolean byAlice = "alice alice".equals(row.who());
			boolean aboutAlice = row.event().equals("user.disabled") && "alice".equals(row.detail())
					|| row.kind().equals("user") && row.detail() != null
							&& row.detail().startsWith("alice alice (alice)");
			assertTrue(row.toString(), byAlice || aboutAlice);
		}
		assertTrue(rows.stream().anyMatch(row -> row.kind().equals("document") && row.event().equals("event.stored")));
		assertTrue(rows.stream().anyMatch(row -> row.kind().equals("folder")));
		assertTrue(rows.stream().anyMatch(row -> row.kind().equals("sign-in")));
		assertTrue(rows.stream().anyMatch(row -> row.event().equals("user.disabled")));
		assertTrue(rows.stream().anyMatch(row -> "Done by Alice".equals(row.detail())));
		assertTrue(rows.stream().anyMatch(row -> row.id().equals("s100")));
		assertFalse(rows.stream().anyMatch(row -> row.id().equals("s150")));
		assertFalse(rows.stream().anyMatch(row -> "Same id".equals(row.detail())));
		// The account's own history, as CE writes it at its creation, is about her
		assertTrue(rows.stream().anyMatch(row -> row.kind().equals("user")));

		assertEquals(List.of(), all(person(987654L)));
	}

	@Test
	public void testTheMatterFilter() throws Exception {
		Folder store = fx.store("Client Work");
		Matter matter = fx.matter(fx.client(1001, "Ashcombe"), 1, "Charter Dispute", store, "Documents", "Drafts");
		Matter other = fx.matter(fx.client(1002, "Brook"), 1, "Lease", store, "Documents");
		Folder documents = child(matter.getFolderId(), "Documents");
		Folder drafts = child(matter.getFolderId(), "Drafts");
		Folder old = fx.folder(drafts, "Old");
		Folder search = fx.searchFolder(documents, "Recent");
		Folder otherDocuments = child(other.getFolderId(), "Documents");
		Document kept = fx.upload(documents, "kept.txt", "kept", admin);
		Document trashed = fx.upload(old, "trashed.txt", "trashed", admin);
		Document leaving = fx.upload(documents, "leaving.txt", "leaving", admin);
		fx.upload(otherDocuments, "elsewhere.txt", "elsewhere", admin);
		HealdanFixtures.awaitVersionSaves();
		// A folder in the Trash is still the matter's
		FolderDAO.get().deleteTree(old.getId(), fx.folderHistory(admin));
		// A document that leaves keeps the rows it made while it was in the matter
		DocumentManager.get().moveToFolder(DocumentDAO.get().findById(leaving.getId()), otherDocuments,
				fx.documentHistory(admin));
		HealdanFixtures.awaitVersionSaves();
		AdminEvents events = AdminEvents.get();
		events.record(new AdminEvent(AdminArea.MATTERS, "folder.renamed", "folder", drafts.getId(), "Drafts", null),
				admin);
		events.record(new AdminEvent(AdminArea.MATTERS, "search-folder.rule-changed", "search-folder", search.getId(),
				"Recent", null), admin);
		events.record(new AdminEvent(AdminArea.MATTERS, "folder.renamed", "folder", otherDocuments.getId(), "Other",
				null), admin);
		events.record(new AdminEvent(AdminArea.MATTERS, "folder.renamed", "matter", other.getId(), "Wrong kind",
				null), admin);
		signIn(admin, "192.0.2.3");
		storage(100, Instant.now(), 1L, admin.getId(), "admin", "key-shown");

		List<AuditRow> rows = all(matter(matter.getId()));

		Set<Long> tree = Set.of(matter.getFolderId(), documents.getId(), drafts.getId(), old.getId(), search.getId());
		for (AuditRow row : rows) {
			assertTrue(row.toString(), Set.of("document", "folder", "administration").contains(row.kind()));
			if (!row.kind().equals("administration"))
				assertTrue(row.toString(), tree.contains(row.folderId()));
			assertFalse(row.toString(), row.id().startsWith("s"));
		}
		Set<Long> docRows = rows.stream().filter(row -> row.kind().equals("document")).map(AuditRow::docNumber)
				.collect(Collectors.toSet());
		assertTrue(docRows.contains(docNumber(kept)));
		assertTrue(docRows.contains(docNumber(trashed)));
		assertTrue(docRows.contains(docNumber(leaving)));
		assertFalse(rows.stream().anyMatch(row -> row.kind().equals("document")
				&& docNumber(leaving).equals(row.docNumber()) && row.event().equals("event.moved")));
		assertTrue(rows.stream().anyMatch(row -> row.event().equals("matter.created")));
		assertTrue(rows.stream().anyMatch(row -> row.event().equals("folder.renamed") && "Drafts".equals(row.detail())
				&& Long.valueOf(drafts.getId()).equals(row.folderId())));
		assertTrue(rows.stream().anyMatch(row -> row.event().equals("search-folder.rule-changed")
				&& Long.valueOf(search.getId()).equals(row.folderId())));
		assertFalse(rows.stream().anyMatch(row -> "Other".equals(row.detail()) || "Wrong kind".equals(row.detail())));
		assertTrue(rows.stream().anyMatch(row -> row.kind().equals("folder") && row.folderId() == old.getId()));

		// The other matter has the move
		assertTrue(all(matter(other.getId())).stream().anyMatch(row -> row.event().equals("event.moved")
				&& docNumber(leaving).equals(row.docNumber())));
		// A matter that doesn't exist keeps no row
		AuditPage none = feed.page(matter(987654L), admin);
		assertEquals(List.of(), none.items());
		assertNull(none.nextCursor());
	}

	@Test
	public void testTheProviderFilter() throws Exception {
		empty();
		history("ld_history", 1001, T0.plusSeconds(10), 1L, "admin", "event.downloaded", "entra.txt", null, null);
		history("ld_user_history", 3001, T0.plusSeconds(20), 1L, "admin", "event.user.login");
		adminRow(11, T0.plusSeconds(30), 1L, "admin", "sign-in-provider.added", "sign-in-provider", null, "entra",
				null);
		adminRow(12, T0.plusSeconds(40), 1L, "admin", "sign-in-provider.added", "sign-in-provider", null, "authentik",
				null);
		// Another kind of target with the same name, and the options' rows, which name no provider
		adminRow(13, T0.plusSeconds(50), 1L, "admin", "job.run-requested", "job", null, "entra", null);
		adminRow(14, T0.plusSeconds(60), 1L, "admin", "sign-in.order-changed", "sign-in", null, null, null);
		adminRow(15, T0.plusSeconds(70), 1L, "admin", "sign-in-provider.checked", "sign-in-provider", null, "entra",
				null);
		storage(100, T0.plusSeconds(80), 1L, 1L, "admin", "key-shown");

		// The administration record's rows aimed at the provider, newest first, a page at a time
		List<AuditRow> rows = all(provider("entra"));
		assertEquals(List.of("a15", "a11"), ids(rows));
		assertTrue(rows.stream().allMatch(row -> row.kind().equals("administration") && "entra".equals(row.detail())));
		assertEquals(List.of("a12"), ids(all(provider("authentik"))));
		// One no row names, a removed provider's included, is an empty page
		AuditPage none = feed.page(provider("ghost"), admin);
		assertEquals(List.of(), none.items());
		assertNull(none.nextCursor());
		// The other filters narrow it as they narrow any feed
		Query documents = new Query().kinds("document");
		documents.provider = "entra";
		assertEquals(List.of(), all(documents));
		Query text = text("nothing like it");
		text.provider = "entra";
		assertEquals(List.of(), all(text));

		// Not a provider's id, or a provider with a person, a matter or a document
		for (String id : java.util.Arrays.asList("Entra", "", "a".repeat(33), "entra/x"))
			assertThrows(id, IllegalArgumentException.class,
					() -> new AuditQuery(null, null, null, null, id, null, null, null, null, 4, null));
		assertThrows(IllegalArgumentException.class,
				() -> new AuditQuery(null, 1L, null, null, "entra", null, null, null, null, 4, null));
		assertThrows(IllegalArgumentException.class,
				() -> new AuditQuery(null, null, 1L, null, "entra", null, null, null, null, 4, null));
		assertThrows(IllegalArgumentException.class,
				() -> new AuditQuery(null, null, null, 1L, "entra", null, null, null, null, 4, null));
	}

	@Test
	public void testTheDocNumberFilter() throws Exception {
		Folder store = fx.store("Client Work");
		Matter matter = fx.matter(fx.client(1001, "Ashcombe"), 1, "Charter Dispute", store, "Documents");
		Folder documents = child(matter.getFolderId(), "Documents");
		Document one = fx.upload(documents, "one.txt", "one", admin);
		Document two = fx.upload(documents, "two.txt", "two", admin);
		HealdanFixtures.awaitVersionSaves();
		DocumentManager.get().rename(one.getId(), "first.txt", fx.documentHistory(admin));
		HealdanFixtures.awaitVersionSaves();

		List<AuditRow> rows = all(docNumber(docNumber(one)));

		assertTrue(rows.size() >= 2);
		assertTrue(rows.stream().allMatch(row -> row.kind().equals("document")
				&& docNumber(one).equals(row.docNumber())));
		assertTrue(rows.stream().anyMatch(row -> row.event().equals("event.renamed")));
		assertFalse(rows.stream().anyMatch(row -> docNumber(two).equals(row.docNumber())));

		AuditPage none = feed.page(docNumber(987654321L), admin);
		assertEquals(List.of(), none.items());
		assertNull(none.nextCursor());
	}

	/**
	 * The text filter (ruling P5-R29), on rows the writers make for people with first and last names: a file name, a
	 * folder path, a target's name, an address, and the person as the row kept them, their username and, in
	 * LogicalDOC's history, their name at the time; never their name now, nor what was typed at a failed sign-in for
	 * a username no account has (ruling P5-R31)
	 */
	@Test
	public void testTheTextFilter() throws Exception {
		User dora = named(fx.user("dvance"), "Dorothy", "Vance");
		User sam = named(fx.user("sokafor"), "Sam", "Okafor");
		Folder store = fx.store("Client Work");
		Matter matter = fx.matter(fx.client(1001, "Ashcombe"), 1, "Charter Dispute", store, "Documents");
		Folder documents = child(matter.getFolderId(), "Documents");
		long backend = backend("Garage_Main");
		empty();
		fx.upload(documents, "Skeleton_Argument.docx", "Dear Sir", dora);
		fx.upload(documents, "SkeletonXArgument.docx", "Dear Madam", sam);
		HealdanFixtures.awaitVersionSaves();
		fx.folder(documents, "100% Done", sam);
		signIn(dora, "192.0.2.55");
		signIn(sam, "198.51.100.4");
		// An administrator disables Sam's account in the Admin app: a row of his account's history, and one of the
		// administration record
		AdminContext.set("198.51.100.9");
		UserAdministration.get().disable(sam.getId(), admin);
		AdminEvents.get().record(new AdminEvent(AdminArea.STORAGE, "backend.changed", "backend", 5L, "Wasabi 100%",
				null), admin);
		AdminEvents.get().record(new AdminEvent(AdminArea.STORAGE, "backend.changed", "backend", 6L, "Wasabi 1000",
				null), admin);
		AdminContext.clear();
		// A password typed into the username box, which no account has
		LoginThrottle.recordFailedLogin("Vance-Secret!", new Client(null, "203.0.113.9", "host"), "Unknown user");
		storage(100, Instant.now(), backend, admin.getId(), "admin", "key-shown");
		storage(150, Instant.now(), backend, admin.getId(), "erin", "key-shown");
		// Renamed after the rows were written
		jdbc.update("update ld_user set ld_firstname = 'Doris', ld_name = 'Vane' where ld_id = ?", dora.getId());

		// A file name, its % and _ as they are, in any case
		List<AuditRow> underscore = all(text("_ARGUMENT"));
		assertFalse(underscore.isEmpty());
		assertTrue(underscore.toString(),
				underscore.stream().allMatch(row -> row.detail().contains("Skeleton_Argument")));
		assertTrue(all(text("argument")).stream().anyMatch(row -> row.detail().contains("SkeletonXArgument")));
		// A folder path, and a target's name
		List<AuditRow> percent = all(text("100%"));
		assertTrue(percent.toString(), percent.stream().anyMatch(row -> row.kind().equals("folder")));
		assertTrue(percent.toString(), percent.stream().anyMatch(row -> "Wasabi 100%".equals(row.detail())));
		assertTrue(percent.toString(), percent.stream().noneMatch(row -> "Wasabi 1000".equals(row.detail())));
		// An address
		assertEquals(List.of("Signed in"), all(text("198.51.100.4")).stream().map(AuditRow::what).toList());
		assertTrue(all(text("198.51.100.")).stream().anyMatch(row -> row.event().equals("user.disabled")));

		// The username the row kept, trimmed, in any case: every row by Sam, and about him
		List<AuditRow> byLogin = all(text("  SOKAFOR "));
		assertEquals(Set.of("document", "folder", "sign-in", "user", "administration"),
				byLogin.stream().map(AuditRow::kind).collect(Collectors.toSet()));
		for (AuditRow row : byLogin)
			assertTrue(row.toString(),
					"Sam Okafor".equals(row.who()) || row.detail().startsWith("Sam Okafor (sokafor)"));
		// And his name as the row kept it, which finds the same rows
		assertEquals(Set.copyOf(ids(byLogin)), Set.copyOf(ids(all(text("okafor")))));
		// Dorothy's name when the rows were written finds hers; her name now finds nothing
		List<AuditRow> byName = all(text("dorothy"));
		assertTrue(byName.toString(), byName.stream().anyMatch(row -> row.kind().equals("document")));
		assertTrue(byName.toString(), byName.stream().anyMatch(row -> row.kind().equals("sign-in")));
		assertEquals(Set.copyOf(ids(byName)), Set.copyOf(ids(all(text("dvance")))));
		assertEquals(List.of(), all(text("doris")));
		// What was typed at the failed sign-in isn't compared, though its address is
		assertEquals(List.of(), all(text("secret")));
		assertTrue(all(text("vance")).stream().noneMatch(row -> AuditFeed.UNKNOWN_USERNAME.equals(row.detail())));
		assertEquals(List.of(AuditFeed.UNKNOWN_USERNAME),
				all(text("203.0.113.9")).stream().map(AuditRow::detail).toList());
		// Healdan's records: the username kept, and a storage row's backend
		assertEquals(List.of("s150"), ids(all(text("erin"))));
		assertEquals(List.of("s150", "s100"), ids(all(text("garage_"))));
		assertEquals(List.of(), ids(all(text("nothing like it"))));
	}

	/**
	 * An account's history, but for its sign-ins, names who made the change and, in its detail, the account it was
	 * made to, with LogicalDOC's note only where it's a short label (ruling P5-R30), on rows the writers make
	 */
	@Test
	public void testAnAccountsRowNamesWhoMadeTheChange() throws Exception {
		User sam = named(fx.user("sokafor"), "Sam", "Okafor");
		User rita = named(fx.user("rboss", "admin"), "Rita", "Boss");
		empty();
		// In the Admin app, by Rita
		UserAdministration.get().disable(sam.getId(), rita);
		// As LogicalDOC's own screens store a change: with no author
		User stored = UserDAO.get().findById(sam.getId());
		UserDAO.get().initialize(stored);
		stored.setEmail("sam@example.org");
		UserHistory changed = new UserHistory();
		changed.setEvent(UserEvent.UPDATED);
		changed.setComment("sokafor");
		UserDAO.get().store(stored, changed);
		// A message Rita sent him, whose text is his and hers only
		SystemMessage message = new SystemMessage();
		message.setTenantId(Tenant.DEFAULT_ID);
		message.setType(Message.Type.SYSTEM);
		message.setAuthor(rita.getUsername());
		message.setSubject("Settlement");
		message.setMessageText("Private: the settlement figure is 40,000");
		message.setSentDate(new Date());
		Recipient recipient = new Recipient();
		recipient.setName(sam.getUsername());
		recipient.setAddress(sam.getUsername());
		recipient.setType(Recipient.Type.SYSTEM);
		recipient.setMode(Recipient.Mode.TO);
		message.getRecipients().add(recipient);
		SystemMessageDAO.get().store(message);
		// A search he ran, whose note is what he searched for
		UserHistoryDAO.get().createUserHistory(sam, UserEvent.SEARCH, "SearchOptions[expression=settlement figure]",
				null, null);
		// A legal notice he confirmed, with a note longer than a detail gives
		UserHistory legal = new UserHistory();
		legal.setUser(sam);
		legal.setEvent(UserEvent.LEGAL_CONFIRMED);
		legal.setComment("T".repeat(400));
		UserHistoryDAO.get().store(legal);

		List<AuditRow> rows = all(kinds("user"));

		AuditRow disabled = only(rows, row -> row.event().equals("event.user.disabled"));
		assertEquals("Rita Boss", disabled.who());
		assertEquals("Account disabled", disabled.what());
		assertEquals("Sam Okafor (sokafor): By rboss in the Admin app", disabled.detail());
		AuditRow updated = only(rows, row -> row.event().equals("event.user.updated"));
		assertNull("nobody the row names", updated.who());
		assertEquals("Account changed", updated.what());
		assertEquals("Sam Okafor (sokafor): sokafor", updated.detail());
		AuditRow received = only(rows, row -> row.event().equals("event.user.message.received"));
		assertEquals("Rita Boss", received.who());
		assertEquals("Message received", received.what());
		assertEquals("Sam Okafor (sokafor)", received.detail());
		AuditRow searched = only(rows, row -> row.event().equals("event.user.search"));
		assertNull(searched.who());
		assertEquals("Sam Okafor (sokafor)", searched.detail());
		AuditRow confirmed = only(rows, row -> row.event().equals("event.user.legal.confirmed"));
		assertEquals("Sam Okafor (sokafor): " + "T".repeat(AuditFeed.COMMENT_LIMIT), confirmed.detail());
		// Neither the message nor the search is in a row, nor in the export
		for (AuditRow row : rows)
			assertFalse(row.toString(), row.toString().contains("settlement"));
		StringWriter csv = new StringWriter();
		AuditCsv.write(feed.prepare(kinds("user"), admin), 100, csv);
		assertFalse(csv.toString(), csv.toString().contains("settlement"));
		// The person filter is his rows and those about him
		assertTrue(ids(all(person(sam.getId()))).containsAll(ids(rows)));
	}

	/**
	 * A deleted person's username given to someone new: each account change is named by whoever had the username when
	 * it was made, so the first person's changes are never shown as the second's
	 */
	@Test
	public void testAReusedUsernameNamesWhoHadItThen() throws Exception {
		User sam = named(fx.user("sokafor"), "Sam", "Okafor");
		User tom = named(fx.user("tnash"), "Tom", "Nash");
		User rita = named(fx.user("rboss", "admin"), "Rita", "Boss");
		empty();
		UserAdministration.get().disable(sam.getId(), rita);
		UserAdministration.get().disable(rita.getId(), admin);
		UserAdministration.get().delete(rita.getId(), "rboss", null, admin);
		User rosa = named(fx.user("rboss", "admin"), "Rosa", "Bell");
		UserAdministration.get().disable(tom.getId(), rosa);
		// Rita's account and her change, made well before Rosa's account
		jdbc.update("update ld_user set ld_creation = ld_creation - interval '2 hours' where ld_id = ?", rita.getId());
		jdbc.update("update ld_user_history set ld_date = ld_date - interval '1 hour' where ld_userid = ?"
				+ " and ld_event = 'event.user.disabled'", sam.getId());

		List<AuditRow> rows = all(kinds("user"));

		assertEquals("Rita Boss", only(rows, row -> row.event().equals("event.user.disabled")
				&& row.detail().startsWith("Sam Okafor")).who());
		assertEquals("Rosa Bell", only(rows, row -> row.event().equals("event.user.disabled")
				&& row.detail().startsWith("Tom Nash")).who());
	}

	/**
	 * A failed sign-in for a username no account has names nobody, and what was typed, a password among it, is never
	 * answered (ruling P5-R31); an id no account has, 0 included, keeps no row
	 */
	@Test
	public void testAFailedSignInForAUsernameNoAccountHas() throws Exception {
		User sam = named(fx.user("sokafor"), "Sam", "Okafor");
		empty();
		Client client = new Client(null, "203.0.113.9", "host");
		LoginThrottle.recordFailedLogin("Okafor-Pa55word!", client, "Unknown user");
		LoginThrottle.recordFailedLogin(sam.getUsername(), client, "Wrong password");

		List<AuditRow> rows = all(kinds("sign-in"));

		AuditRow unknown = only(rows, row -> AuditFeed.UNKNOWN_USERNAME.equals(row.detail()));
		assertNull(unknown.who());
		assertEquals("Failed to sign in", unknown.what());
		assertEquals("203.0.113.9", unknown.from());
		assertFalse(unknown.toString(), unknown.toString().contains("Pa55word"));
		AuditRow known = only(rows, row -> "Sam Okafor".equals(row.who()));
		assertEquals("Failed to sign in", known.what());
		assertEquals(List.of(known.id()), ids(all(text("okafor"))));
		assertEquals(List.of(), all(text("pa55word")));
		StringWriter csv = new StringWriter();
		AuditCsv.write(feed.prepare(kinds("sign-in"), admin), 100, csv);
		assertFalse(csv.toString(), csv.toString().contains("Pa55word"));
		// The typed text's row has user id 0, which no account has
		assertEquals(List.of(), all(person(0L)));
		assertEquals(List.of(known.id()), ids(all(person(sam.getId()))));
	}

	/**
	 * A page says how far back it has read (ruling P5-R33): a bounded read's window end when it found nothing, the
	 * last row when it's full, and null at the end
	 */
	@Test
	public void testAPageSaysHowFarBackItRead() throws Exception {
		empty();
		feed.scanPerSource = 10;
		// One row the filter keeps, below 30 it doesn't, a minute apart
		history("ld_history", 1000, T0, 1L, "admin", "event.viewed", "wanted.txt", null, null);
		for (int i = 1; i <= 30; i++)
			history("ld_history", 1000 + i, T0.plusSeconds(60L * i), 1L, "admin", "event.viewed", "other.txt", null,
					null);
		AuditQuery wanted = text("wanted").kinds("document").build();

		// Each page looks through ten rows and finds none: back to the tenth's time
		AuditPage first = feed.page(wanted, admin);
		assertEquals(List.of(), first.items());
		assertNotNull(first.nextCursor());
		assertEquals(T0.plusSeconds(60L * 21), first.readBackTo());
		AuditPage second = feed.page(wanted.at(first.nextCursor()), admin);
		assertEquals(T0.plusSeconds(60L * 11), second.readBackTo());
		AuditPage third = feed.page(wanted.at(second.nextCursor()), admin);
		assertEquals(T0.plusSeconds(60L), third.readBackTo());
		// The last page has the row, and reads to the end
		AuditPage last = feed.page(wanted.at(third.nextCursor()), admin);
		assertEquals(List.of("d1000"), ids(last.items()));
		assertNull(last.nextCursor());
		assertNull(last.readBackTo());

		// A full page reaches back to its last row, and the next page's rows are no newer
		AuditPage full = feed.page(new Query().kinds("document").build(), admin);
		assertEquals(4, full.items().size());
		assertEquals(full.items().get(3).when(), full.readBackTo());
		AuditPage after = feed.page(new Query().kinds("document").build().at(full.nextCursor()), admin);
		assertFalse(after.items().get(0).when().isAfter(full.readBackTo()));
	}

	@Test
	public void testADateRangeBecomesAnIdRangeAndKeepsAFullScansRows() throws Exception {
		empty();
		Instant start = Instant.parse("2026-11-20T00:00:00Z");
		for (int i = 0; i < 100; i++) {
			Instant when = start.plus(Duration.ofHours(i));
			// Some rows up to three quarters of an hour out of step with their ids
			if (i % 7 == 3)
				when = when.minus(Duration.ofMinutes(45));
			if (i % 11 == 5)
				when = when.plus(Duration.ofMinutes(40));
			// At each edge, a row within the hour's margin: half an hour into the first day, below a row of the day
			// before, and half an hour before the last day's end, above rows of the day after
			if (i == 23)
				when = start.plus(Duration.ofHours(24)).plus(Duration.ofMinutes(30));
			if (i == 74)
				when = start.plus(Duration.ofHours(71)).plus(Duration.ofMinutes(30));
			history("ld_history", 5000 + i, when, 1L, "admin", "event.viewed");
			adminRow(100 + i, when, 1L, "admin", "client.renamed", "client", 1L, "C", null);
			storage(100 + 50L * i, when, 1L, 1L, "admin", "key-shown");
		}
		LocalDate from = LocalDate.parse("2026-11-21");
		LocalDate to = LocalDate.parse("2026-11-22");

		AuditFeed.Prepared prepared = feed.prepare(dates(from, to, ZoneOffset.UTC).build(), admin);

		Timestamp low = Timestamp.from(Instant.parse("2026-11-21T00:00:00Z"));
		Timestamp high = Timestamp.from(Instant.parse("2026-11-23T00:00:00Z"));
		List<String> scanned = new ArrayList<>();
		scanned.addAll(jdbc.queryForList("select 'd' || ld_id from ld_history where ld_date >= ? and ld_date < ?",
				String.class, low, high));
		scanned.addAll(jdbc.queryForList("select 'a' || hd_id from hd_admin_event where hd_date >= ? and hd_date < ?",
				String.class, low, high));
		scanned.addAll(jdbc.queryForList(
				"select 's' || ld_id from hd_storage_event where hd_date >= ? and hd_date < ?", String.class, low, high));
		List<AuditRow> listed = all(dates(from, to, ZoneOffset.UTC));
		assertEquals(Set.copyOf(scanned), Set.copyOf(ids(listed)));
		assertEquals(scanned.size(), listed.size());
		assertTrue(listed.size() > 100);
		assertTrue(ids(listed).containsAll(List.of("d5023", "d5074", "a123", "a174", "s" + (100 + 50 * 23),
				"s" + (100 + 50 * 74))));

		// The id range: from the first row at or after the first day's start less an hour (i = 23, the edge row) to
		// the last before the last day's end plus an hour (i = 74, the other). Without the margin a search ends past
		// its edge row, and the full scan above finds rows the list leaves out
		long[] range = prepared.idRange("d");
		assertEquals(5023, range[0]);
		assertEquals(5074, range[1]);
		long[] admins = prepared.idRange("a");
		assertEquals(123, admins[0]);
		assertEquals(174, admins[1]);
		long[] stored = prepared.idRange("s");
		assertEquals(100 + 50 * 23, stored[0]);
		assertEquals(100 + 50 * 74, stored[1]);

		// From a day on, and to a day
		assertEquals(jdbc.queryForObject("select count(*) from ld_history where ld_date >= ?", Long.class, low),
				Long.valueOf(all(dates(from, null, ZoneOffset.UTC).kinds("document")).size()));
		assertEquals(jdbc.queryForObject("select count(*) from ld_history where ld_date < ?", Long.class, high),
				Long.valueOf(all(dates(null, to, ZoneOffset.UTC).kinds("document")).size()));
		// Days before the first row, or after the last, keep none, at once
		AuditPage before = feed.page(dates(LocalDate.parse("2026-01-01"), LocalDate.parse("2026-01-02"),
				ZoneOffset.UTC).build(), admin);
		assertEquals(List.of(), before.items());
		assertNull(before.nextCursor());
		AuditPage after = feed.page(dates(LocalDate.parse("2027-01-01"), null, ZoneOffset.UTC).build(), admin);
		assertEquals(List.of(), after.items());
		assertNull(after.nextCursor());
		// A last day before the first keeps none
		assertEquals(List.of(), all(dates(to, from, ZoneOffset.UTC)));
	}

	@Test
	public void testTheDaysAreTheZones() throws Exception {
		empty();
		history("ld_history", 1001, Instant.parse("2026-11-20T23:30:00Z"), 1L, "admin", "event.viewed");
		history("ld_history", 1002, Instant.parse("2026-11-21T00:30:00Z"), 1L, "admin", "event.viewed");
		LocalDate day = LocalDate.parse("2026-11-21");

		assertEquals(List.of("d1002"), ids(all(dates(day, day, ZoneOffset.UTC))));
		assertEquals(List.of(), ids(all(dates(day, day, ZoneId.of("America/New_York")))));
		assertEquals(List.of("d1002", "d1001"), ids(all(dates(day, day, ZoneId.of("Asia/Tokyo")))));
	}

	@Test
	public void testAPageReadsOnlySoFarIntoEachSource() throws Exception {
		empty();
		feed.scanPerSource = 10;
		history("ld_history", 1000, T0, 1L, "admin", "event.viewed", "wanted.txt", null, null);
		for (int i = 1; i <= 35; i++)
			history("ld_history", 1000 + i, T0.plusSeconds(i), 1L, "admin", "event.viewed", "other.txt", null, null);

		AuditQuery query = text("wanted").build();
		List<Integer> sizes = new ArrayList<>();
		AuditPage page;
		do {
			page = feed.page(query, admin);
			sizes.add(page.items().size());
			if (page.nextCursor() != null)
				query = query.at(page.nextCursor());
		} while (page.nextCursor() != null);

		// Ten rows a page: three empty pages, each with a cursor, then the one row, at the end
		assertEquals(List.of(0, 0, 0, 1), sizes);

		// Unfiltered, a page reads only as many rows as it holds
		feed.scanPerSource = AuditFeed.SCAN_PER_SOURCE;
		assertEquals(List.of("d1035", "d1034", "d1033"), ids(feed.page(AuditQuery.all(3), admin).items()));
	}

	@Test
	public void testShortReadsKeepTheOrderAcrossSources() throws Exception {
		empty();
		long minute = 0;
		List<String> expected = new ArrayList<>();
		for (int i = 0; i < 12; i++) {
			expected.add(0, "d" + history("ld_history", 1000 + i, T0.plusSeconds(60 * minute++), 1L, "tom",
					"event.viewed"));
			expected.add(0, "u" + history("ld_user_history", 3000 + i, T0.plusSeconds(60 * minute++), 1L, "tom",
					"event.user.login"));
			if (i % 3 == 0)
				expected.add(0, "a" + adminRow(10 + i, T0.plusSeconds(60 * minute++), 1L, "tom", "client.renamed",
						"client", 1L, "C", null));
		}
		feed.scanPerSource = 2;

		List<AuditRow> rows = all(text("tom"));

		assertEquals(expected, ids(rows));
	}

	@Test
	public void testADocNumbersRowsComeInOnePageThroughItsIndex() throws Exception {
		Folder store = fx.store("Client Work");
		Matter matter = fx.matter(fx.client(1001, "Ashcombe"), 1, "Charter Dispute", store, "Documents");
		Document old = fx.upload(child(matter.getFolderId(), "Documents"), "old-letter.txt", "old", admin);
		HealdanFixtures.awaitVersionSaves();
		DocumentManager.get().rename(old.getId(), "old-letter-2.txt", fx.documentHistory(admin));
		HealdanFixtures.awaitVersionSaves();
		List<Long> its = jdbc.queryForList("select ld_id from ld_history where ld_docid = ? order by ld_id desc",
				Long.class, old.getId());
		assertTrue(its.size() >= 2);
		// Many more rows since, of other documents, than a bounded read looks through
		feed.scanPerSource = 10;
		unrelated("ld_history", 60);

		AuditPage page = feed.page(new AuditQuery(null, null, null, docNumber(old), null, null, null, null, 50, null),
				admin);

		assertEquals(its.stream().map(id -> "d" + id).toList(), ids(page.items()));
		assertNull(page.nextCursor());

		// The same document found by its file name, which no index serves: pages a window at a time
		AuditQuery byName = text("old-letter").build();
		AuditPage first = feed.page(byName, admin);
		assertEquals(List.of(), first.items());
		assertNotNull(first.nextCursor());
		assertTrue(ids(all(byName)).containsAll(its.stream().map(id -> "d" + id).toList()));
	}

	@Test
	public void testAPersonsRowsComeInOnePageThroughTheIndexes() throws Exception {
		User alice = fx.user("alice");
		empty();
		// Hers, old: a document's, the account's, one she made, one about her, a folder's and a key's
		history("ld_history", 1001, T0.plusSeconds(1), alice.getId(), "alice", "event.viewed");
		history("ld_user_history", 3001, T0.plusSeconds(2), alice.getId(), "alice", "event.user.login");
		adminRow(11, T0.plusSeconds(3), alice.getId(), "alice", "client.renamed", "client", 1L, "C", null);
		adminRow(12, T0.plusSeconds(4), 1L, "admin", "user.disabled", "user", alice.getId(), "alice", null);
		history("ld_folder_history", 2001, T0.plusSeconds(5), alice.getId(), "alice", "event.folder.created");
		storage(100, T0.plusSeconds(6), 1L, alice.getId(), "alice", "key-shown");
		// Many more since, by others, than a bounded read looks through, in each source an index serves
		feed.scanPerSource = 10;
		unrelated("ld_history", 60);
		unrelated("ld_user_history", 60);
		unrelated("hd_admin_event", 60);
		// Fewer than that in the two it doesn't: a person's folder rows and key rows are read a window at a time
		unrelated("ld_folder_history", 5);
		unrelated("hd_storage_event", 5);

		AuditQuery query = new AuditQuery(null, alice.getId(), null, null, null, null, null, null, 50, null);
		AuditPage page = feed.page(query, admin);

		assertEquals(List.of("s100", "f2001", "a12", "a11", "u3001", "d1001"), ids(page.items()));
		assertNull(page.nextCursor());

		// Where a source no index serves holds more than its window, a page waits for it, and the order holds
		unrelated("ld_folder_history", 60);
		AuditPage short1 = feed.page(query, admin);
		assertTrue(short1.items().size() < 6);
		assertNotNull(short1.nextCursor());
		List<AuditRow> rows = all(query);
		assertEquals(List.of("s100", "f2001", "a12", "a11", "u3001", "d1001"), ids(rows));
	}

	@Test
	public void testEveryStatementKeepsItsBoundUnderACustomPlanAndAGenericOne() throws Exception {
		Folder store = fx.store("Client Work");
		Matter matter = fx.matter(fx.client(1001, "Ashcombe"), 1, "Charter Dispute", store, "Documents");
		long workspace = matter.getFolderId();
		long documents = child(workspace, "Documents").getId();
		Document letter = fx.upload(child(workspace, "Documents"), "letter.txt", "x", admin);
		HealdanFixtures.awaitVersionSaves();
		// The person, as a person filter keeps rows only for an id an account has
		long person = fx.user("someone").getId();
		empty();
		// 40,000 rows a table, each about as wide as a real one. A person who left, the matter's two folders and the
		// document hold the oldest: 400 rows (1%), 400 and 120 (0.3%), more than a page; the rest are 40 others',
		// in 3,000 folders, 20,000 documents and 1,000 clients
		for (String table : List.of("ld_history", "ld_folder_history", "ld_user_history"))
			jdbc.update("insert into " + table + " (ld_id, ld_lastmodified, ld_creation, ld_recordversion,"
					+ " ld_deleted, ld_tenantid, ld_notified, ld_date, ld_userid, ld_username, ld_event, ld_docid,"
					+ " ld_folderid, ld_filename, ld_path, ld_comment, ld_sessionid, ld_ip, ld_device)"
					+ " select 1000000 + n, current_timestamp, current_timestamp, 1, 0, 1, 0,"
					+ " timestamp '2024-01-01 00:00:00' + n * interval '1 minute',"
					+ " case when n <= 400 then ? else 20000 + n % 40 end, 'someone', 'event.viewed',"
					+ " case when n <= 120 then ? else 40000 + n % 20000 end,"
					+ " case when n <= 400 then case when n % 2 = 0 then ? else ? end else 30000 + n % 3000 end,"
					+ " 'Skeleton Argument for the Hearing ' || n || '.docx',"
					+ " '/Default/Client Work/1001.' || (n % 1000) || ' Charter Dispute with a Long Name/Documents'"
					+ " || '/Correspondence/Letters to the Other Side', 'Saved from the Healdan Helper on a laptop,"
					+ " version ' || n || ', with a comment as long as a real one is', 'session-' || md5(cast(n as text)),"
					+ " '192.0.2.' || (n % 250), 'Safari v18 on macOS (computer)' from generate_series(1, 40000) n",
					person, letter.getId(), workspace, documents);
		jdbc.update("insert into hd_admin_event (hd_id, hd_tenantid, hd_date, hd_userid, hd_username, hd_area,"
				+ " hd_action, hd_targetkind, hd_targetid, hd_targetname, hd_detail) select 1000000 + n, 1,"
				+ " timestamp '2024-01-01 00:00:00' + n * interval '1 minute',"
				+ " case when n <= 400 then ? else 20000 + n % 40 end, 'someone', 'MATTERS', 'folder.renamed',"
				+ " case when n <= 400 then 'folder' else 'client' end,"
				+ " case when n <= 400 then case when n % 2 = 0 then ? else ? end else n % 1000 end,"
				+ " 'A target with a name as long as a real one', '{\"name\":{\"before\":\"Old name of it\","
				+ "\"after\":\"New name of it\"}}' from generate_series(1, 40000) n", person, workspace, documents);
		// And a storage record as large, older than the rest, none of it the person's: a window of it is read
		jdbc.update("insert into hd_storage_event (ld_id, ld_lastmodified, ld_creation, ld_recordversion, ld_deleted,"
				+ " ld_tenantid, hd_backendid, hd_event, hd_date, hd_userid, hd_username) select 1000000 + n,"
				+ " current_timestamp, current_timestamp, 1, 0, 1, n % 10, 'key-shown',"
				+ " timestamp '2023-01-01 00:00:00' + n * interval '1 second', 20000 + n % 40, 'someone'"
				+ " from generate_series(1, 40000) n");
		for (String table : TABLES)
			jdbc.execute("analyze " + table);
		int window = 2_000;
		feed.scanPerSource = window;
		Long docNumber = docNumber(letter);
		record Read(String name, AuditQuery query, String index, int own, int items) {

			Read(String name, AuditQuery query, String index, int own) {
				this(name, query, index, own, 50);
			}
		}

		List<Read> reads = List.of(new Read("a page with no filter", query(Set.of("document"), null, null, null), null, 0),
				new Read("a file name, which no index serves", new AuditQuery(Set.of("document"), null, null, null, null,
						null, null, "Hearing 5.docx", 50, null), null, 0, 0),
				new Read("a person's username or name as kept, which no index serves", new AuditQuery(Set.of("sign-in",
						"user"), null, null, null, null, null, null, "Nobody of this name", 50, null), null, 0, 0),
				new Read("a person's documents", query(Set.of("document"), person, null, null), "ld_hist_uid", 400),
				new Read("a person's account", query(Set.of("sign-in", "user"), person, null, null), "ld_uhist_uid",
						400),
				new Read("a person's administration", query(Set.of("administration"), person, null, null),
						"hd_admin_event_user", 400),
				new Read("a matter's folders", query(Set.of("folder"), null, matter.getId(), null), "ld_fhist_fid",
						400),
				new Read("a matter's administration", query(Set.of("administration"), null, matter.getId(), null),
						"hd_admin_event_target", 400),
				new Read("a doc #", query(null, null, null, docNumber), "ld_hist_docid", 120));
		for (Read read : reads) {
			List<AuditFeed.Sql> statements = new ArrayList<>();
			feed.sent = statements::add;
			AuditPage page = feed.page(read.query(), admin);
			feed.sent = AuditFeed.NOBODY;

			// The oldest rows come in the first page, a page of them
			assertEquals(read.name(), read.items(), page.items().size());
			assertNotNull(read.name(), page.nextCursor());
			boolean unfiltered = read.query().text() == null && read.index() == null;
			// Each statement as a one-off sends it, and as a statement prepared on a connection runs it once its plan
			// is the generic one, which pgjdbc's server-side prepare reaches after five executions
			for (boolean generic : List.of(false, true)) {
				String mode = read.name() + (generic ? ", generic plan" : ", custom plan");
				String plans = "";
				long removed = 0;
				for (AuditFeed.Sql sql : statements) {
					List<String> plan = generic ? analysedGeneric(sql) : analysed(sql);
					String shown = sql.text() + "\n" + String.join("\n", plan);
					plans += shown + "\n\n";
					removed += removedByFilter(plan);
					// A window is a range of the key by design: it looks at no more than the window's rows; a page
					// with no filter, at no more than a page's
					if (!sql.text().contains("array(select"))
						assertTrue(mode + ": looked at " + examined(plan) + "\n" + shown,
								examined(plan) <= (unfiltered && !sql.text().contains(" offset ") ? 50 : window));
				}
				// Through the filter's index, looking through no more than a window for each source read a window
				// at a time, and the value's own rows
				long windows = statements.stream().filter(sql -> sql.text().contains(" offset ")).count();
				if (read.index() != null)
					assertTrue(mode + ":\n" + plans, plans.contains(" " + read.index()));
				assertTrue(mode + ": " + removed + " rows looked through and left\n" + plans,
						removed <= windows * window + read.own());
			}
		}
		// The statement for a plan test is a bounded or unfiltered read's: an index-served one sends two
		assertThrows(IllegalArgumentException.class,
				() -> feed.prepare(query(Set.of("document"), person, null, null), admin).firstPageSql("d"));

		// The single statement the two steps replaced walks the primary key back through the whole table
		List<String> single = analysed(new AuditFeed.Sql("select t.ld_id from ld_history t where t.ld_tenantid = ?"
				+ " and t.ld_id < ? and t.ld_userid = ? order by t.ld_id desc limit ?",
				new Object[] { 1L, Long.MAX_VALUE, person, 50 }));
		assertTrue(String.join("\n", single), removedByFilter(single) > 30_000);
	}

	@Test
	public void testAnActivePersonsRowsComeFromTheWindowAlone() throws Exception {
		long person = fx.user("someone").getId();
		empty();
		feed.scanPerSource = 100;
		// 300 rows: someone else's, then the person's every other row among the newest 100
		for (int i = 0; i < 300; i++)
			history("ld_history", 1000 + i, T0.plusSeconds(i), i >= 200 && i % 2 == 0 ? person : 987654L, "someone",
					"event.viewed");
		List<AuditFeed.Sql> statements = new ArrayList<>();
		feed.sent = statements::add;

		AuditPage page = feed.page(query(Set.of("document"), person, null, null), admin);

		// A page of them from the window, which didn't reach the end, with no read through the index after it
		assertEquals(50, page.items().size());
		assertNotNull(page.nextCursor());
		// The window's end and the window's rows, and nothing through the index after them
		assertEquals(statements.toString(), 2, statements.size());
		assertTrue(statements.stream().noneMatch(sql -> sql.text().contains("array(")));
	}

	@Test
	public void testAStorageRecordOfTwinsIsReadAWindowAtATime() throws Exception {
		empty();
		feed.scanPerSource = 10;
		// One shown from the Classic Interface, then 50 shown through the Admin app, each with its twin
		storage(100, T0, 7L, 1L, "admin", "key-shown");
		for (int i = 1; i <= 50; i++) {
			storage(100 + 50L * i, T0.plusSeconds(60L * i), 7L, 1L, "admin", "key-shown");
			adminRow(10 + i, T0.plusSeconds(60L * i + 1), 1L, "admin", "backend.recovery-key-shown", "backend", 7L,
					"Wasabi EU", null);
		}

		AuditPage page = feed.page(kinds("administration"), admin);

		// The first page looked through ten of the storage record's rows, all twins, and stopped there
		assertEquals(List.of("a60", "a59", "a58", "a57"), ids(page.items()));
		assertEquals(100 + 50 * 41, page.nextCursor().storage());
		assertTrue(ids(all(kinds("administration"))).contains("s100"));
	}

	@Test
	public void testTheUnfilteredPageUsesEachTablesPrimaryKey() throws Exception {
		// Rows enough for statistics, and sequential scans off: the test is that the plan can read the primary key
		// backwards, with no sort, not which plan a near-empty table would get
		for (String table : TABLES) {
			String insert = switch (table) {
			case "hd_admin_event" -> "insert into hd_admin_event (hd_id, hd_tenantid, hd_date, hd_userid, hd_username,"
					+ " hd_area, hd_action, hd_targetkind) select 100000 + n, 1, current_timestamp, 1, 'admin',"
					+ " 'MATTERS', 'client.renamed', 'client' from generate_series(1, 2000) n";
			case "hd_storage_event" -> "insert into hd_storage_event (ld_id, ld_lastmodified, ld_creation,"
					+ " ld_recordversion, ld_deleted, ld_tenantid, hd_backendid, hd_event, hd_date, hd_userid,"
					+ " hd_username) select 100000 + n, current_timestamp, current_timestamp, 1, 0, 1, 1, 'key-shown',"
					+ " current_timestamp, 1, 'admin' from generate_series(1, 2000) n";
			default -> "insert into " + table + " (ld_id, ld_lastmodified, ld_creation, ld_recordversion, ld_deleted,"
					+ " ld_tenantid, ld_notified, ld_date, ld_userid, ld_username, ld_event) select 100000 + n,"
					+ " current_timestamp, current_timestamp, 1, 0, 1, 0, current_timestamp, 1, 'admin', 'event.x'"
					+ " from generate_series(1, 2000) n";
			};
			jdbc.update(insert);
			jdbc.execute("analyze " + table);
		}
		AuditFeed.Prepared prepared = feed.prepare(AuditQuery.all(50), admin);
		TransactionTemplate transaction = new TransactionTemplate(Context.get(PlatformTransactionManager.class));

		Map<String, String> tables = Map.of("d", "ld_history", "f", "ld_folder_history", "u", "ld_user_history", "a",
				"hd_admin_event", "s", "hd_storage_event");
		tables.forEach((source, table) -> {
			AuditFeed.Sql sql = prepared.firstPageSql(source);
			String plan = transaction.execute(status -> {
				jdbc.execute("set local enable_seqscan = off");
				return String.join("\n", jdbc.queryForList("explain (costs off) " + sql.text(), String.class,
						sql.params()));
			});
			String key = jdbc.queryForObject("select c.conname from pg_constraint c join pg_class t on t.oid ="
					+ " c.conrelid where t.relname = ? and c.contype = 'p'", String.class, table);
			assertTrue(table + ":\n" + plan, plan.contains("Index Scan Backward using " + key + " on " + table));
			assertFalse(table + ":\n" + plan, plan.contains("Sort"));
		});
	}

	@Test
	public void testWhoIsReadNow() throws Exception {
		User erin = fx.user("erin");
		User blank = fx.user("blank");
		empty();
		jdbc.update("update ld_user set ld_firstname = ' ', ld_name = null where ld_id = ?", blank.getId());
		history("ld_history", 1001, T0.plusSeconds(1), erin.getId(), "erin", "event.viewed");
		history("ld_history", 1002, T0.plusSeconds(2), 987654L, "ghost", "event.viewed");
		history("ld_history", 1003, T0.plusSeconds(3), null, null, "event.viewed");
		history("ld_history", 1004, T0.plusSeconds(4), blank.getId(), "blank", "event.viewed");
		adminRow(11, T0.plusSeconds(5), erin.getId(), "erin", "client.renamed", "client", 1L, "C", null);
		// Renamed after the rows were written: the rows name her as she is now
		jdbc.update("update ld_user set ld_firstname = 'Erin', ld_name = 'Stone' where ld_id = ?", erin.getId());
		// Deleted, with no name: under the username it had, not the one LogicalDOC's delete gave it
		User gone = fx.user("gone");
		history("ld_history", 1005, T0.plusSeconds(6), gone.getId(), "gone", "event.viewed");
		UserDAO.get().delete(gone.getId(), null);
		// After the delete, which stores the account as the cache holds it, names included
		jdbc.update("update ld_user set ld_firstname = null, ld_name = null where ld_id = ?", gone.getId());
		assertEquals("gone." + gone.getId(), jdbc.queryForObject("select ld_username from ld_user where ld_id = ?",
				String.class, gone.getId()));

		List<AuditRow> rows = all(AuditQuery.all(50));

		assertEquals("Erin Stone", only(rows, row -> row.id().equals("d1001")).who());
		assertEquals("Erin Stone", only(rows, row -> row.id().equals("a11")).who());
		assertEquals("ghost", only(rows, row -> row.id().equals("d1002")).who());
		assertNull(only(rows, row -> row.id().equals("d1003")).who());
		assertEquals("blank", only(rows, row -> row.id().equals("d1004")).who());
		assertEquals("gone", only(rows, row -> row.id().equals("d1005")).who());
	}

	@Test
	public void testASecretChangeHasNoValue() throws Exception {
		AdminEvents.get().record(new AdminEvent(AdminArea.STORAGE, "backend.changed", "backend", 5L, "Wasabi EU",
				Map.of("secret", Change.secret(), "name", new Change("Wasabi", "Wasabi EU"))), admin);

		AuditRow row = only(all(kinds("administration")), r -> r.event().equals("backend.changed"));

		assertTrue(row.changes().get("secret").isSecret());
		assertNull(row.changes().get("secret").before());
		assertNull(row.changes().get("secret").after());
		assertEquals(new Change("Wasabi", "Wasabi EU"), row.changes().get("name"));
		assertEquals(List.of("name", "secret"), List.copyOf(row.changes().keySet()));
	}

	@Test
	public void testARemovedLinkSaysSoAndNamesTheOtherDocument() throws Exception {
		empty();
		history("ld_history", 1001, T0.plusSeconds(1), 1L, "admin", "event.changed", "Letter.eml", null, null);
		history("ld_history", 1002, T0.plusSeconds(2), 1L, "admin", "event.changed", "Letter.eml", null, null);
		history("ld_history", 1003, T0.plusSeconds(3), 1L, "admin", "event.deleted", "Letter.eml", null, null);
		history("ld_history", 1004, T0.plusSeconds(4), 1L, "admin", "event.changed", "Letter.eml", null, null);
		// As LinkResource writes it: CE has no link event, so the comment says what was done, and the entry is
		// marked; 1001's comment, typed the same way on LogicalDOC's routes, isn't
		jdbc.update("update ld_history set ld_version = '1.0', ld_comment = ? where ld_id in (1001, 1002, 1003)",
				HealdanConstants.LINK_REMOVED + "# 13, Contract.pdf");
		jdbc.update("update ld_history set ld_comment = ? where ld_id = 1004",
				HealdanConstants.LINK_REMOVED + "# 14, " + "x".repeat(400) + ".pdf");
		jdbc.update("insert into hd_link_removal (hd_historyid) values (1002), (1003), (1004)");

		List<AuditRow> rows = all(kinds("document"));

		AuditRow changed = only(rows, row -> row.id().equals("d1001"));
		assertEquals("Changed the properties", changed.what());
		assertEquals("Letter.eml, version 1.0", changed.detail());
		AuditRow removed = only(rows, row -> row.id().equals("d1002"));
		assertEquals("event.changed", removed.event());
		assertEquals("Removed a link", removed.what());
		assertEquals("Letter.eml, version 1.0; link to # 13, Contract.pdf", removed.detail());
		// Only a change's comment says so
		AuditRow deleted = only(rows, row -> row.id().equals("d1003"));
		assertEquals("Deleted", deleted.what());
		assertEquals("Letter.eml, version 1.0", deleted.detail());
		// The other document's name is cut, as a note is
		AuditRow longName = only(rows, row -> row.id().equals("d1004"));
		assertEquals("Removed a link", longName.what());
		assertEquals("Letter.eml; link to " + ("# 14, " + "x".repeat(400)).substring(0, AuditFeed.COMMENT_LIMIT),
				longName.detail());

		StringWriter csv = new StringWriter();
		AuditCsv.write(feed.prepare(kinds("document"), admin), 100, csv);
		assertTrue(csv.toString(), csv.toString().contains(",Document,Removed a link,"
				+ "\"Letter.eml, version 1.0; link to # 13, Contract.pdf\","));
	}

	@Test
	public void testADetailThatIsntJsonHasNoChanges() throws Exception {
		empty();
		adminRow(11, T0, 1L, "admin", "client.renamed", "client", 1L, "C", null, "{not json");
		adminRow(12, T0.plusSeconds(1), 1L, "admin", "client.renamed", "client", 1L, "C", null, "[1, 2]");
		adminRow(13, T0.plusSeconds(2), 1L, "admin", "client.renamed", "client", 1L, "C", null,
				"{\"number\":{\"before\":1,\"after\":2},\"odd\":\"x\"}");

		List<AuditRow> rows;
		try (LogCapture log = LogCapture.of(AuditFeed.class, Level.WARN)) {
			rows = all(AuditQuery.all(50));
			assertEquals(log.lines().toString(), 2, log.lines().size());
			for (String line : log.lines())
				assertTrue(line, line.startsWith("WARN ") && !line.contains("not json"));
		}

		assertNull(only(rows, row -> row.id().equals("a11")).changes());
		assertNull(only(rows, row -> row.id().equals("a12")).changes());
		Map<String, Change> changes = only(rows, row -> row.id().equals("a13")).changes();
		assertEquals(new Change("1", "2"), changes.get("number"));
		assertEquals(new Change(null, null), changes.get("odd"));
		assertFalse(changes.get("odd").isSecret());
	}

	@Test
	public void testARecoveryKeyShownThroughTheAdminAppIsOneRow() throws Exception {
		User sam = fx.user("sam", "admin");
		empty();
		// Through the Admin app: the storage record's row, then the administration record's, seconds apart
		storage(100, T0, 7L, admin.getId(), "admin", "key-shown");
		adminRow(11, T0.plusSeconds(3), admin.getId(), "admin", "backend.recovery-key-shown", "backend", 7L,
				"Wasabi EU", "192.0.2.9");
		storage(150, T0.plusSeconds(60), 7L, admin.getId(), "admin", "key-entered");
		adminRow(12, T0.plusSeconds(60), admin.getId(), "admin", "backend.recovery-key-entered", "backend", 7L,
				"Wasabi EU", "192.0.2.9");
		// From the Classic Interface: no twin, so listed; nor are these twins
		storage(200, T0.plusSeconds(120), 7L, admin.getId(), "admin", "key-shown");
		adminRow(13, T0.plusSeconds(131), admin.getId(), "admin", "backend.recovery-key-shown", "backend", 7L,
				"Wasabi EU", null);
		storage(250, T0.plusSeconds(200), 7L, sam.getId(), "sam", "key-shown");
		adminRow(14, T0.plusSeconds(201), admin.getId(), "admin", "backend.recovery-key-shown", "backend", 7L,
				"Wasabi EU", null);
		storage(300, T0.plusSeconds(300), 7L, admin.getId(), "admin", "key-entered");
		adminRow(15, T0.plusSeconds(301), admin.getId(), "admin", "backend.recovery-key-shown", "backend", 7L,
				"Wasabi EU", null);
		storage(350, T0.plusSeconds(400), 8L, admin.getId(), "admin", "key-shown");
		adminRow(16, T0.plusSeconds(401), admin.getId(), "admin", "backend.recovery-key-shown", "backend", 7L,
				"Wasabi EU", null);

		assertEquals(List.of("a16", "s350", "a15", "s300", "a14", "s250", "a13", "s200", "a12", "a11"),
				ids(all(AuditQuery.all(50))));
	}

	@Test
	public void testOnlyTheActorsTenant() throws Exception {
		empty();
		history("ld_history", 1001, T0.plusSeconds(1), 1L, "admin", "event.viewed");
		history("ld_history", 1002, T0.plusSeconds(2), 1L, "admin", "event.viewed");
		jdbc.update("update ld_history set ld_tenantid = 2 where ld_id = 1002");
		history("ld_folder_history", 2001, T0.plusSeconds(3), 1L, "admin", "event.folder.created");
		jdbc.update("update ld_folder_history set ld_tenantid = 2");
		history("ld_user_history", 3001, T0.plusSeconds(4), 1L, "admin", "event.user.login");
		jdbc.update("update ld_user_history set ld_tenantid = 2");
		adminRow(11, T0.plusSeconds(5), 1L, "admin", "client.renamed", "client", 1L, "C", null);
		jdbc.update("update hd_admin_event set hd_tenantid = 2");
		storage(100, T0.plusSeconds(6), 1L, 1L, "admin", "key-shown");
		jdbc.update("update hd_storage_event set ld_tenantid = 2");

		assertEquals(List.of("d1001"), ids(all(AuditQuery.all(50))));
		assertEquals(List.of("d1001"), ids(all(text("admin"))));
		assertEquals(List.of("d1001"), ids(all(person(1L))));
		feed.scanPerSource = 1;
		assertEquals(List.of("d1001"), ids(all(text("admin"))));
	}

	@Test
	public void testOnlyAnAdministratorReads() throws Exception {
		User clerk = fx.user("clerk");

		HealdanRuleException page = assertThrows(HealdanRuleException.class,
				() -> feed.page(AuditQuery.all(10), clerk));
		assertEquals(AuditFeed.ONLY_ADMINS, page.getMessage());
		HealdanRuleException each = assertThrows(HealdanRuleException.class,
				() -> feed.forEach(AuditQuery.all(10), clerk, 10, row -> fail()));
		assertEquals(AuditFeed.ONLY_ADMINS, each.getMessage());
		assertThrows(HealdanRuleException.class, () -> feed.prepare(AuditQuery.all(10), null));
	}

	@Test
	public void testForEachStopsAtItsMost() throws Exception {
		empty();
		for (int i = 0; i < 8; i++)
			history("ld_history", 1000 + i, T0.plusSeconds(i), 1L, "admin", "event.viewed");
		List<String> given = new ArrayList<>();

		assertTrue(feed.forEach(AuditQuery.all(3), admin, 5, row -> given.add(row.id())));
		assertEquals(List.of("d1007", "d1006", "d1005", "d1004", "d1003"), given);

		given.clear();
		assertFalse(feed.forEach(AuditQuery.all(3), admin, 8, row -> given.add(row.id())));
		assertEquals(8, given.size());
		// Following short pages to the end
		feed.scanPerSource = 1;
		given.clear();
		assertFalse(feed.forEach(text("admin").build(), admin, 100, row -> given.add(row.id())));
		assertEquals(8, given.size());
	}

	@Test
	public void testADestroyedDocumentsAdministrationRowsAndTrashRecordRemain() throws Exception {
		Folder store = fx.store("Client Work");
		Matter matter = fx.matter(fx.client(1001, "Ashcombe"), 1, "Charter Dispute", store, "Documents");
		Folder documents = child(matter.getFolderId(), "Documents");
		Document gone = fx.upload(documents, "gone.txt", "gone", admin);
		HealdanFixtures.awaitVersionSaves();
		Long docNumber = docNumber(gone);
		AdminEvents.get().record(new AdminEvent(AdminArea.MATTERS, "folder.properties-changed", "folder",
				documents.getId(), "Documents", Map.of("Note", new Change(null, "about gone.txt"))), admin);
		DocumentDAO.get().delete(gone.getId(), fx.documentHistory(admin));
		HealdanFixtures.awaitVersionSaves();
		assertFalse(all(docNumber(docNumber)).isEmpty());

		DocumentManager.get().destroyDocument(gone.getId(), fx.folderHistory(admin));
		HealdanFixtures.awaitVersionSaves();

		// The destroy takes the document's history; its store's deletes, written after it, name a document no row
		// holds now, and are listed with no doc #
		List<String> left = jdbc.queryForList("select ld_event from ld_history where ld_docid = ?", String.class,
				gone.getId());
		assertFalse(left.toString(), left.contains("event.stored"));
		assertFalse(left.toString(), left.contains("event.deleted"));
		List<Long> leftIds = jdbc.queryForList("select ld_id from ld_history where ld_docid = ?", Long.class,
				gone.getId());
		List<AuditRow> everything = all(AuditQuery.all(200));
		for (Long id : leftIds) {
			AuditRow row = only(everything, r -> r.id().equals("d" + id));
			assertNull(row.docNumber());
			assertFalse(row.detail(), row.detail() != null && row.detail().startsWith("# "));
		}
		List<AuditRow> rows = all(matter(matter.getId()));
		assertTrue(rows.stream().anyMatch(row -> row.event().equals("folder.properties-changed")));
		assertTrue(rows.stream().anyMatch(row -> row.event().equals("matter.created")));
		assertTrue(rows.stream().anyMatch(row -> row.event().equals("event.folder.document.destroyed")));
		assertFalse(rows.stream().anyMatch(row -> docNumber.equals(row.docNumber())));
		// The Trash's record of it stays
		assertTrue(jdbc.queryForObject("select count(*) from hd_trash_member where hd_objecttype = 'D'"
				+ " and hd_objectid = ?", Long.class, gone.getId()) > 0);
		assertEquals(List.of(), all(docNumber(docNumber)));
	}

	// What the tests write and read

	/** @return the statement's plan as it ran, with each node's rows */
	private List<String> analysed(AuditFeed.Sql sql) {
		return jdbc.query("explain (analyze, costs off, timing off, summary off) " + sql.text(),
				ps -> AuditFeed.bind(ps, sql.params()), (rs, n) -> rs.getString(1));
	}

	/**
	 * @return the statement's plan as it ran under a generic plan: prepared on one connection with
	 *         {@code plan_cache_mode = force_generic_plan}, then executed with the statement's values
	 */
	private List<String> analysedGeneric(AuditFeed.Sql sql) {
		StringBuilder numbered = new StringBuilder();
		int n = 0;
		for (char c : sql.text().toCharArray())
			if (c == '?')
				numbered.append('$').append(++n);
			else
				numbered.append(c);
		String values = java.util.Arrays.stream(sql.params()).map(AuditFeedTest::literal)
				.collect(Collectors.joining(", "));
		String execute = "execute audit_generic" + (n > 0 ? "(" + values + ")" : "");
		TransactionTemplate transaction = new TransactionTemplate(Context.get(PlatformTransactionManager.class));
		return transaction.execute(status -> {
			jdbc.execute("set local plan_cache_mode = force_generic_plan");
			jdbc.execute("prepare audit_generic as " + numbered);
			try {
				return jdbc.queryForList("explain (analyze, costs off, timing off, summary off) " + execute,
						String.class);
			} finally {
				jdbc.execute("deallocate audit_generic");
			}
		});
	}

	/** @return a statement's value as an SQL literal, for {@code execute} */
	private static String literal(Object value) {
		return switch (value) {
		case Long number -> number.toString();
		case Integer number -> number.toString();
		case String text -> "'" + text.replace("'", "''") + "'";
		case Instant instant -> "'" + Timestamp.from(instant) + "'";
		case AuditFeed.Ids ids -> "'{" + java.util.Arrays.stream(ids.ids()).map(String::valueOf)
				.collect(Collectors.joining(",")) + "}'";
		default -> throw new IllegalArgumentException("No literal for a " + value.getClass().getName());
		};
	}

	/**
	 * @return how many rows the plan's scans looked at: each scan's rows and the rows its filter left out, but for
	 *         a bitmap index scan's entries, which its heap scan's rows count
	 */
	private static long examined(List<String> plan) {
		java.util.regex.Pattern rows = java.util.regex.Pattern.compile("actual rows=([0-9.]+) loops=([0-9]+)");
		long examined = 0;
		boolean scan = false;
		for (String line : plan) {
			boolean node = line.contains("->") || line.strip().startsWith("InitPlan") || !line.startsWith(" ");
			if (node) {
				scan = (line.contains(" Scan ") || line.contains("Scan on") || line.contains("Scan using"))
						&& !line.contains("Bitmap Index Scan");
				java.util.regex.Matcher matcher = rows.matcher(line);
				if (scan && matcher.find())
					examined += Math.round(Double.parseDouble(matcher.group(1)) * Long.parseLong(matcher.group(2)));
			} else if (scan && line.contains("Rows Removed by Filter: ")) {
				examined += Long.parseLong(line.substring(line.indexOf("Rows Removed by Filter: ")
						+ "Rows Removed by Filter: ".length()).strip());
			}
		}
		return examined;
	}

	/** @return how many rows the plan's nodes looked at and left out by a filter */
	private static long removedByFilter(List<String> plan) {
		long removed = 0;
		for (String line : plan) {
			int at = line.indexOf("Rows Removed by Filter: ");
			if (at >= 0)
				removed += Long.parseLong(line.substring(at + "Rows Removed by Filter: ".length()).strip());
		}
		return removed;
	}

	private static AuditQuery query(Set<String> kinds, Long userId, Long matterId, Long docNumber) {
		return new AuditQuery(kinds, userId, matterId, docNumber, null, null, null, null, 50, null);
	}

	/** Writes rows of others, newer than the tests' own, with ids above theirs */
	private void unrelated(String table, int count) {
		long first = jdbc.queryForObject("select coalesce(max(" + (table.equals("hd_admin_event") ? "hd_id" : "ld_id")
				+ "), 0) + 1000 from " + table, Long.class);
		Instant later = Instant.now().plusSeconds(3600);
		for (int i = 0; i < count; i++) {
			Instant when = later.plusSeconds(i);
			switch (table) {
			case "hd_admin_event" -> adminRow(first + i, when, 987654L, "other", "client.renamed", "client", 1L,
					"Other", null);
			case "hd_storage_event" -> storage(first + 50L * i, when, 1L, 987654L, "other", "key-shown");
			default -> history(table, first + i, when, 987654L, "other", "event.viewed", "other.txt", null, null);
			}
		}
	}

	private void empty() {
		for (String table : TABLES)
			jdbc.update("delete from " + table);
	}

	/** Writes a history row, as CE writes it, with an exact id and time */
	private long history(String table, long id, Instant when, Long userId, String username, String event) {
		return history(table, id, when, userId, username, event, null, null, null);
	}

	private long history(String table, long id, Instant when, Long userId, String username, String event,
			String fileName, String path, String ip) {
		jdbc.update("insert into " + table + " (ld_id, ld_lastmodified, ld_creation, ld_recordversion, ld_deleted,"
				+ " ld_tenantid, ld_notified, ld_date, ld_userid, ld_username, ld_event, ld_filename, ld_path, ld_ip)"
				+ " values (?, ?, ?, 1, 0, 1, 0, ?, ?, ?, ?, ?, ?, ?)", id, Timestamp.from(when), Timestamp.from(when),
				Timestamp.from(when), userId, username, event, fileName, path, ip);
		return id;
	}

	private long adminRow(long id, Instant when, long userId, String username, String action, String targetKind,
			Long targetId, String targetName, String address) {
		return adminRow(id, when, userId, username, action, targetKind, targetId, targetName, address, null);
	}

	private long adminRow(long id, Instant when, long userId, String username, String action, String targetKind,
			Long targetId, String targetName, String address, String detail) {
		jdbc.update("insert into hd_admin_event (hd_id, hd_tenantid, hd_date, hd_userid, hd_username, hd_address,"
				+ " hd_area, hd_action, hd_targetkind, hd_targetid, hd_targetname, hd_detail)"
				+ " values (?, 1, ?, ?, ?, ?, 'MATTERS', ?, ?, ?, ?, ?)", id, Timestamp.from(when), userId, username,
				address, action, targetKind, targetId, targetName, detail);
		return id;
	}

	/** Writes the storage record's row, as healdan-storage's StorageAdmin does, with an exact id and time */
	private long storage(long id, Instant when, long backendId, long userId, String username, String event) {
		jdbc.update("insert into hd_storage_event (ld_id, ld_lastmodified, ld_creation, ld_recordversion, ld_deleted,"
				+ " ld_tenantid, hd_backendid, hd_event, hd_date, hd_userid, hd_username)"
				+ " values (?, ?, ?, 1, 0, 1, ?, ?, ?, ?, ?)", id, Timestamp.from(when), Timestamp.from(when), backendId,
				event, Timestamp.from(when), userId, username);
		return id;
	}

	private long backend(String name) {
		long id = jdbc.queryForObject("select coalesce(max(ld_id), 100) + 50 from hd_storage_backend", Long.class);
		jdbc.update("insert into hd_storage_backend (ld_id, ld_lastmodified, ld_creation, ld_recordversion,"
				+ " ld_deleted, ld_tenantid, hd_name, hd_kind, hd_pathstyle, hd_encrypted, hd_keyconfirmed)"
				+ " values (?, current_timestamp, current_timestamp, 1, 0, 1, ?, 's3', 0, 1, 1)", id, name);
		return id;
	}

	/** Signs in as CE's session does, writing the account's history */
	private static void signIn(User user, String address) throws Exception {
		Client client = new Client(null, address, "host");
		Device device = new Device();
		device.setBrowser("Safari");
		device.setBrowserVersion("18");
		device.setOperativeSystem("macOS");
		client.setDevice(device);
		UserHistoryDAO.get().createUserHistory(user, UserEvent.LOGIN, null, null, client);
	}

	/** @return the user with a first and last name, stored as the Admin app's and LogicalDOC's screens store them */
	private static User named(User user, String first, String last) throws Exception {
		user.setFirstName(first);
		user.setName(last);
		UserDAO.get().store(user);
		return UserDAO.get().findById(user.getId());
	}

	private static Folder child(long parentId, String name) throws Exception {
		return FolderDAO.get().findByName(FolderDAO.get().findById(parentId), name, Tenant.DEFAULT_ID, true).get(0);
	}

	/** @return the document's doc #, read from its row, deleted or not */
	private Long docNumber(Document document) {
		return Long.valueOf(jdbc.queryForObject("select ld_customid from ld_document where ld_id = ?", String.class,
				document.getId()));
	}

	private static String fullName(User user) {
		return com.logicaldoc.healdan.admin.PersonNames.of(user);
	}

	/** @return every row the query keeps, following the cursor to the end */
	private List<AuditRow> all(AuditQuery query) throws Exception {
		List<AuditRow> rows = new ArrayList<>();
		AuditQuery next = query;
		for (int pages = 0; pages < 10_000; pages++) {
			AuditPage page = feed.page(next, admin);
			rows.addAll(page.items());
			if (page.nextCursor() == null)
				return rows;
			next = next.at(page.nextCursor());
		}
		throw new AssertionError("The pages didn't end");
	}

	private List<AuditRow> all(Query query) throws Exception {
		return all(query.build());
	}

	private static List<String> ids(List<AuditRow> rows) {
		return rows.stream().map(AuditRow::id).toList();
	}

	private static AuditRow only(List<AuditRow> rows, java.util.function.Predicate<AuditRow> which) {
		List<AuditRow> found = rows.stream().filter(which).toList();
		assertEquals(rows.toString(), 1, found.size());
		return found.get(0);
	}

	private static void assertNewestFirst(List<AuditRow> rows) {
		for (int i = 1; i < rows.size(); i++)
			assertFalse(rows.get(i - 1) + " before " + rows.get(i), rows.get(i - 1).when().isBefore(rows.get(i).when()));
	}

	private static AuditQuery kinds(String... kinds) {
		return new Query().kinds(kinds).build();
	}

	private static AuditQuery person(long userId) {
		Query query = new Query();
		query.userId = userId;
		return query.build();
	}

	private static AuditQuery matter(long matterId) {
		Query query = new Query();
		query.matterId = matterId;
		return query.build();
	}

	private static AuditQuery docNumber(long docNumber) {
		Query query = new Query();
		query.docNumber = docNumber;
		return query.build();
	}

	private static AuditQuery provider(String id) {
		Query query = new Query();
		query.provider = id;
		return query.build();
	}

	private static Query text(String text) {
		Query query = new Query();
		query.text = text;
		return query;
	}

	private static Query dates(LocalDate from, LocalDate to, ZoneId zone) {
		Query query = new Query();
		query.from = from;
		query.to = to;
		query.zone = zone;
		return query;
	}

	/** An {@link AuditQuery} put together a member at a time */
	private static class Query {

		Set<String> kinds;

		Long userId;

		Long matterId;

		Long docNumber;

		String provider;

		LocalDate from;

		LocalDate to;

		ZoneId zone;

		String text;

		int limit = 4;

		Query kinds(String... kinds) {
			this.kinds = Set.of(kinds);
			return this;
		}

		AuditQuery build() {
			return new AuditQuery(kinds, userId, matterId, docNumber, provider, from, to, zone, text, limit, null);
		}
	}
}
