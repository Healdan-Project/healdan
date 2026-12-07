// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.atomic.AtomicInteger;

import org.apache.commons.io.FileUtils;
import org.apache.logging.log4j.Level;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.springframework.dao.CannotAcquireLockException;
import org.springframework.dao.PessimisticLockingFailureException;

import com.fasterxml.jackson.databind.JsonNode;
import com.logicaldoc.core.communication.EventCollector;
import com.logicaldoc.core.communication.EventListener;
import com.logicaldoc.core.document.Document;
import com.logicaldoc.core.document.DocumentDAO;
import com.logicaldoc.core.document.DocumentEvent;
import com.logicaldoc.core.document.DocumentHistory;
import com.logicaldoc.core.document.DocumentHistoryDAO;
import com.logicaldoc.core.document.DocumentLink;
import com.logicaldoc.core.document.DocumentLinkDAO;
import com.logicaldoc.core.folder.Folder;
import com.logicaldoc.core.folder.FolderDAO;
import com.logicaldoc.core.history.History;
import com.logicaldoc.core.runtime.Aspect;
import com.logicaldoc.core.runtime.RunLevel;
import com.logicaldoc.core.security.Permission;
import com.logicaldoc.core.security.Tenant;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.core.store.FSStore;
import com.logicaldoc.core.store.Store;
import com.logicaldoc.core.threading.ThreadPools;
import com.logicaldoc.healdan.HealdanConstants;
import com.logicaldoc.healdan.admin.audit.AuditFeed;
import com.logicaldoc.healdan.admin.audit.AuditPage;
import com.logicaldoc.healdan.admin.audit.AuditQuery;
import com.logicaldoc.healdan.admin.audit.AuditRow;
import com.logicaldoc.healdan.support.LogCapture;

/**
 * {@code /v1/documents/{docNumber}/links}: listing and removing a document's
 * links (spec section 6).
 * <p>
 * Clerk reads, writes, downloads and previews in matter 998.1; Reader may only read
 * there. Nobody but an administrator reads the Store "Other Work".
 */
public class LinkResourceTest extends ApiTestCase {

	/** The first attachment of {@code parts-attached.eml}, byte for byte */
	private static final String PDF = "%PDF-1.4\n% Healdan test fixture\n%%EOF\n";

	private User clerk;

	private User reader;

	private Folder documents;

	private Folder elsewhere;

	@Before
	public void createLayout() throws Exception {
		// Ids restart with each test's database, so files of earlier tests would be read unseen
		FileUtils.deleteDirectory(((FSStore) Store.get()).getRoot());
		clerk = fx.user("clerk");
		reader = fx.user("reader");
		Folder store = fx.store("Client Work");
		fx.grant(store, clerk.getUserGroup(), Permission.READ, Permission.WRITE, Permission.DOWNLOAD,
				Permission.PREVIEW);
		fx.grant(store, reader.getUserGroup(), Permission.READ);
		Folder workspace = FolderDAO.get()
				.findById(fx.matter(fx.client(998, "Healdan"), 1, "Demo", store, "Documents").getFolderId());
		documents = FolderDAO.get().findByName(workspace, "Documents", Tenant.DEFAULT_ID, true).get(0);
		Folder other = fx.store("Other Work");
		Folder otherWorkspace = FolderDAO.get()
				.findById(fx.matter(fx.client(999, "Elsewhere"), 1, "Secret", other, "Documents").getFolderId());
		elsewhere = FolderDAO.get().findByName(otherWorkspace, "Documents", Tenant.DEFAULT_ID, true).get(0);
	}

	@After
	public void putBackTheSeams() {
		DocumentLinks.afterLinkDeleted = null;
		DocumentLinks.beforeEvicted = null;
		LinkResource.beforeRecorded = null;
	}

	@Test
	public void listsBothEndsWithTheirKinds() throws Exception {
		Document email = upload(documents, "parts-attached.eml", fixture("parts-attached.eml"));
		String token = signIn(clerk);
		ApiResponse filed = post("/api/v1/documents/" + email.getCustomId() + "/message/attachments/1/file")
				.token(token).send();
		assertEquals(filed.toString(), 201, filed.status());
		long attachment = filed.json().path("docNumber").asLong();

		JsonNode fromEmail = links(token, Long.parseLong(email.getCustomId()));
		assertEquals(1, fromEmail.path("total").asInt());
		JsonNode row = fromEmail.path("items").get(0);
		assertEquals("attachment", row.path("kind").textValue());
		assertEquals(attachment, row.path("document").path("docNumber").asLong());
		assertEquals("Contract.pdf", row.path("document").path("name").textValue());

		JsonNode fromAttachment = links(token, attachment);
		assertEquals(1, fromAttachment.path("total").asInt());
		JsonNode back = fromAttachment.path("items").get(0);
		assertEquals("attached-to", back.path("kind").textValue());
		assertEquals(row.path("id").asLong(), back.path("id").asLong());
		assertEquals(Long.parseLong(email.getCustomId()), back.path("document").path("docNumber").asLong());
	}

	@Test
	public void aCopyLinkReadsBothWays() throws Exception {
		Document source = upload(documents, "Lease.txt", "the lease");
		Document copy = upload(documents, "Lease copy.txt", "the lease");
		DocumentLinks.link(copy, source, DocumentLinks.COPY);
		String token = signIn(clerk);

		JsonNode fromCopy = links(token, number(copy)).path("items");
		assertEquals(1, fromCopy.size());
		assertEquals("copied-from", fromCopy.get(0).path("kind").textValue());
		assertEquals(number(source), fromCopy.get(0).path("document").path("docNumber").asLong());

		JsonNode fromSource = links(token, number(source)).path("items");
		assertEquals(1, fromSource.size());
		assertEquals("copy", fromSource.get(0).path("kind").textValue());
		assertEquals(number(copy), fromSource.get(0).path("document").path("docNumber").asLong());
	}

	@Test
	public void anyOtherTypeIsLinked() throws Exception {
		Document a = upload(documents, "a.txt", "a");
		Document b = upload(documents, "b.txt", "b");
		DocumentLinks.link(a, b, "default");
		String token = signIn(clerk);

		assertEquals("linked", links(token, number(a)).path("items").get(0).path("kind").textValue());
		assertEquals("linked", links(token, number(b)).path("items").get(0).path("kind").textValue());
	}

	@Test
	public void hidesALinkToWhatTheCallerCantRead() throws Exception {
		Document a = upload(documents, "a.txt", "a");
		Document readable = upload(documents, "readable.txt", "r");
		Document secret = upload(elsewhere, "secret.txt", "s");
		Document deleted = upload(documents, "deleted.txt", "d");
		Document outside = upload(documents, "outside.txt", "o");
		for (Document other : List.of(readable, secret, deleted, outside))
			DocumentLinks.link(a, other, "default");
		// Marked by JDBC, as CE's delete would mark its links too, and then the route would never see them
		jdbc().update("update ld_document set ld_deleted = 1 where ld_id = ?", deleted.getId());
		DocumentDAO.get().evict(Document.class, deleted.getId());
		// As a document CE filed before Healdan, in its Default workspace
		jdbc().update("update ld_document set ld_folderid = ? where ld_id = ?", Folder.DEFAULTWORKSPACEID,
				outside.getId());
		DocumentDAO.get().evict(Document.class, outside.getId());
		assertEquals(4, live(a.getId(), "default"));

		JsonNode page = links(signIn(clerk), number(a));

		assertEquals(1, page.path("total").asInt());
		assertEquals(1, page.path("items").size());
		assertEquals(number(readable), page.path("items").get(0).path("document").path("docNumber").asLong());
		// An administrator reads the secret one, but no more
		assertEquals(2, links(signInAdmin(), number(a)).path("total").asInt());
	}

	@Test
	public void pagesCountOnlyWhatTheCallerSees() throws Exception {
		Document a = upload(documents, "a.txt", "a");
		Document first = upload(documents, "first.txt", "1");
		Document secret = upload(elsewhere, "secret.txt", "s");
		Document second = upload(documents, "second.txt", "2");
		Document third = upload(documents, "third.txt", "3");
		// In this order, so the hidden link falls between the ones the clerk sees
		for (Document other : List.of(first, secret, second, third))
			DocumentLinks.link(a, other, "default");
		String token = signIn(clerk);

		JsonNode start = page(token, number(a), 0, 2);
		assertEquals(3, start.path("total").asInt());
		assertEquals(List.of(number(first), number(second)), numbers(start));
		JsonNode rest = page(token, number(a), 2, 2);
		assertEquals(3, rest.path("total").asInt());
		assertEquals(List.of(number(third)), numbers(rest));
		JsonNode middle = page(token, number(a), 1, 1);
		assertEquals(3, middle.path("total").asInt());
		assertEquals(List.of(number(second)), numbers(middle));
		JsonNode past = page(token, number(a), 3, 2);
		assertEquals(3, past.path("total").asInt());
		assertEquals(List.of(), numbers(past));
	}

	@Test
	public void canRemoveFollowsWrite() throws Exception {
		Document a = upload(documents, "a.txt", "a");
		Document b = upload(documents, "b.txt", "b");
		DocumentLinks.link(a, b, "default");

		assertTrue(links(signIn(clerk), number(a)).path("canRemove").booleanValue());
		assertFalse(links(signIn(reader), number(a)).path("canRemove").booleanValue());
	}

	@Test
	public void removeNeedsWrite() throws Exception {
		Document a = upload(documents, "a.txt", "a");
		Document b = upload(documents, "b.txt", "b");
		DocumentLink link = DocumentLinks.link(a, b, "default");

		ApiResponse response = delete(path(number(a)) + "/" + link.getId()).token(signIn(reader)).send();

		assertEquals(response.toString(), 403, response.status());
		assertEquals(1, live(link.getId()));
		assertEquals(0, removals());
	}

	@Test
	public void removeOfAnothersLinkIs404() throws Exception {
		Document a = upload(documents, "a.txt", "a");
		Document b = upload(documents, "b.txt", "b");
		Document c = upload(documents, "c.txt", "c");
		Document secret = upload(elsewhere, "secret.txt", "s");
		DocumentLink ab = DocumentLinks.link(a, b, "default");
		DocumentLink toSecret = DocumentLinks.link(a, secret, "default");
		String token = signIn(clerk);

		ApiResponse notItsOwn = delete(path(number(c)) + "/" + ab.getId()).token(token).send();
		ApiResponse unreadable = delete(path(number(a)) + "/" + toSecret.getId()).token(token).send();
		ApiResponse none = delete(path(number(a)) + "/999999").token(token).send();

		assertEquals(notItsOwn.toString(), 404, notItsOwn.status());
		assertEquals(unreadable.toString(), 404, unreadable.status());
		assertEquals(none.toString(), 404, none.status());
		assertEquals(1, live(ab.getId()));
		assertEquals(1, live(toSecret.getId()));
		assertEquals(0, removals());
	}

	@Test
	public void removeWithoutWriteOfWhatTheCallerCantSeeIs404() throws Exception {
		Document a = upload(documents, "a.txt", "a");
		Document secret = upload(elsewhere, "secret.txt", "s");
		DocumentLink toSecret = DocumentLinks.link(a, secret, "default");
		String token = signIn(reader);

		// Never 403, which would tell the reader the link is there
		ApiResponse unreadable = delete(path(number(a)) + "/" + toSecret.getId()).token(token).send();
		ApiResponse none = delete(path(number(a)) + "/999999").token(token).send();

		assertEquals(unreadable.toString(), 404, unreadable.status());
		assertEquals("not-found", unreadable.json().path("code").textValue());
		assertEquals(none.toString(), 404, none.status());
		assertEquals("not-found", none.json().path("code").textValue());
		assertEquals(1, live(toSecret.getId()));
		assertEquals(0, removals());
	}

	@Test
	public void removeTriesAgainWhenTheDatabaseEndsItForALock() throws Exception {
		Document a = upload(documents, "a.txt", "a");
		Document b = upload(documents, "b.txt", "b");
		Document c = upload(documents, "c.txt", "c");
		DocumentLink ab = DocumentLinks.link(a, b, "default");
		DocumentLinks.link(a, c, "default");
		AtomicInteger tries = new AtomicInteger();
		// As PostgreSQL ends the loser of a deadlock, after the delete and before the recounts
		DocumentLinks.afterLinkDeleted = () -> {
			if (tries.incrementAndGet() == 1)
				throw new PessimisticLockingFailureException("deadlock detected");
		};

		ApiResponse removed = delete(path(number(b)) + "/" + ab.getId()).token(signIn(clerk)).send();

		assertEquals(removed.toString(), 204, removed.status());
		assertEquals(2, tries.get());
		assertEquals(0, jdbc().queryForObject("select count(*) from ld_link where ld_id = ?", Integer.class,
				ab.getId()).intValue());
		assertEquals(1, linksOf(a.getId()));
		assertEquals(0, linksOf(b.getId()));
		assertEquals(0, DocumentDAO.get().findById(b.getId()).getLinks());
		// The removal is recorded once on each document, though it took two tries
		assertEquals(1, removals(a.getId()).size());
		assertEquals(1, removals(b.getId()).size());

		// A try that finds the link gone, as another caller removed it, recounts nothing and says so
		DocumentLinks.afterLinkDeleted = null;
		assertFalse(DocumentLinks.remove(ab.getId()));
		assertEquals(1, linksOf(a.getId()));
	}

	@Test
	public void removeThrowsWhenTheDatabaseEndsBothTries() throws Exception {
		Document a = upload(documents, "a.txt", "a");
		Document b = upload(documents, "b.txt", "b");
		DocumentLink ab = DocumentLinks.link(a, b, "default");
		AtomicInteger tries = new AtomicInteger();
		DocumentLinks.afterLinkDeleted = () -> {
			tries.incrementAndGet();
			throw new PessimisticLockingFailureException("deadlock detected");
		};

		try {
			DocumentLinks.remove(ab.getId());
			fail("Removed, though the database ended both tries");
		} catch (PessimisticLockingFailureException expected) {
			// The second failure stands
		}

		assertEquals(DocumentLinks.REMOVE_TRIES, tries.get());
		// Each try rolled back whole, its delete with it
		assertEquals(1, live(ab.getId()));
		assertEquals(1, linksOf(a.getId()));
		assertEquals(1, linksOf(b.getId()));
	}

	@Test
	public void removeDoesntTryAgainAfterALockTimeout() throws Exception {
		Document a = upload(documents, "a.txt", "a");
		Document b = upload(documents, "b.txt", "b");
		DocumentLink ab = DocumentLinks.link(a, b, "default");
		AtomicInteger tries = new AtomicInteger();
		// As Spring's translation by error codes names a statement that waited out lock_timeout (55P03). By
		// SQL state, as it translates here, that is an UncategorizedSQLException, which remove doesn't catch;
		// this pins the guard for the other translation, where it is a PessimisticLockingFailureException
		DocumentLinks.afterLinkDeleted = () -> {
			tries.incrementAndGet();
			throw new CannotAcquireLockException("canceling statement due to lock timeout");
		};

		try {
			DocumentLinks.remove(ab.getId());
			fail("Removed, though the database ended the try for its lock timeout");
		} catch (CannotAcquireLockException expected) {
			// Thrown at once, so the request waits out one timeout, not two
		}

		assertEquals(1, tries.get());
		assertEquals(1, live(ab.getId()));
	}

	@Test
	public void theDocumentItselfUnreadableOrOutsideTheStoresIs404() throws Exception {
		Document secret = upload(elsewhere, "secret.txt", "s");
		Document secretOther = upload(elsewhere, "secret other.txt", "o");
		Document outside = upload(documents, "outside.txt", "o");
		Document readable = upload(documents, "readable.txt", "r");
		DocumentLink inSecret = DocumentLinks.link(secret, secretOther, "default");
		DocumentLink fromOutside = DocumentLinks.link(outside, readable, "default");
		// As a document CE filed before Healdan, in its Default workspace
		jdbc().update("update ld_document set ld_folderid = ? where ld_id = ?", Folder.DEFAULTWORKSPACEID,
				outside.getId());
		DocumentDAO.get().evict(Document.class, outside.getId());
		String token = signIn(clerk);

		for (long docNumber : List.of(number(secret), number(outside))) {
			ApiResponse listed = get(path(docNumber)).token(token).send();
			assertEquals(listed.toString(), 404, listed.status());
			assertEquals("not-found", listed.json().path("code").textValue());
		}
		ApiResponse unreadable = delete(path(number(secret)) + "/" + inSecret.getId()).token(token).send();
		ApiResponse notShown = delete(path(number(outside)) + "/" + fromOutside.getId()).token(token).send();

		assertEquals(unreadable.toString(), 404, unreadable.status());
		assertEquals("not-found", unreadable.json().path("code").textValue());
		assertEquals(notShown.toString(), 404, notShown.status());
		assertEquals("not-found", notShown.json().path("code").textValue());
		assertEquals(1, live(inSecret.getId()));
		assertEquals(1, live(fromOutside.getId()));
		assertEquals(0, removals());
	}

	@Test
	public void removeRecordsItInBothDocumentsHistory() throws Exception {
		Document a = upload(documents, "a.txt", "a");
		Document b = upload(documents, "b.txt", "b");
		DocumentLink ab = DocumentLinks.link(a, b, "default");
		String token = signIn(clerk);

		ApiResponse removed = delete(path(number(b)) + "/" + ab.getId()).token(token).send();

		assertEquals(removed.toString(), 204, removed.status());
		Map<String, Object> onA = only(removals(a.getId()));
		Map<String, Object> onB = only(removals(b.getId()));
		// Each names the other document, by doc # and name
		assertEquals("Removed the link to # %d, b.txt".formatted(number(b)), onA.get("ld_comment"));
		assertEquals("Removed the link to # %d, a.txt".formatted(number(a)), onB.get("ld_comment"));
		for (Map<String, Object> entry : List.of(onA, onB)) {
			assertEquals("event.changed", entry.get("ld_event"));
			assertEquals(clerk.getId(), ((Number) entry.get("ld_userid")).longValue());
			assertEquals("clerk", entry.get("ld_userlogin"));
			assertEquals("127.0.0.1", entry.get("ld_ip"));
			assertNotNull(entry.get("ld_sessionid"));
			assertEquals(documents.getId(), ((Number) entry.get("ld_folderid")).longValue());
			assertEquals(FolderDAO.get().computePathExtended(documents.getId()), entry.get("ld_path"));
			assertEquals(Tenant.DEFAULT_ID, ((Number) entry.get("ld_tenantid")).longValue());
		}
		assertEquals("a.txt", onA.get("ld_filename"));
		assertEquals(a.getVersion(), onA.get("ld_version"));
		assertEquals("b.txt", onB.get("ld_filename"));

		// Gone now: removing it again is 404, and records nothing more
		ApiResponse again = delete(path(number(a)) + "/" + ab.getId()).token(token).send();
		assertEquals(again.toString(), 404, again.status());
		assertEquals(2, removals());
	}

	@Test
	public void removeStandsWhenItsHistoryCantBeRecorded() throws Exception {
		Document a = upload(documents, "a.txt", "a");
		Document b = upload(documents, "b.txt", "b");
		DocumentLink ab = DocumentLinks.link(a, b, "default");
		String token = signIn(clerk);
		LinkResource.beforeRecorded = history -> {
			if (history.getDocId() == b.getId())
				throw new IllegalStateException("the history is full");
		};

		ApiResponse removed;
		List<String> lines;
		try (LogCapture log = LogCapture.of(LinkResource.class, Level.WARN)) {
			removed = delete(path(number(b)) + "/" + ab.getId()).token(token).send();
			lines = log.lines();
		}

		assertEquals(removed.toString(), 204, removed.status());
		assertEquals(0, live(ab.getId()));
		assertEquals(0, linksOf(b.getId()));
		// The other document's entry is written all the same
		assertEquals(0, removals(b.getId()).size());
		assertEquals(1, removals(a.getId()).size());
		assertTrue(lines.toString(), lines.stream().anyMatch(line -> line.startsWith("WARN")
				&& line.contains("document " + b.getId()) && line.contains("the history is full")));
	}

	@Test
	public void removeIsntToldToCEsEventCollector() throws Exception {
		Document a = upload(documents, "a.txt", "a");
		Document b = upload(documents, "b.txt", "b");
		DocumentLink ab = DocumentLinks.link(a, b, "default");
		List<History> heard = new CopyOnWriteArrayList<>();
		EventListener listener = heard::add;
		// As on a server, where it's on; the tests' run level has it off
		RunLevel level = RunLevel.current();
		boolean gathering = level.aspectEnabled(Aspect.EVENTSGATHERING);
		level.setAspect(Aspect.EVENTSGATHERING, true);
		EventCollector.get().addListener(listener);
		try {
			ApiResponse removed = delete(path(number(a)) + "/" + ab.getId()).token(signIn(clerk)).send();
			assertEquals(removed.toString(), 204, removed.status());
			assertEquals(2, removals());

			// An entry the collector is told of, stored after the removal's, reaches the listener
			DocumentHistory control = new DocumentHistory();
			control.setDocument(DocumentDAO.get().findById(a.getId()));
			control.setUser(clerk);
			control.setEvent(DocumentEvent.CHANGED);
			control.setComment("The control entry");
			DocumentHistoryDAO.get().store(control);
			long deadline = System.currentTimeMillis() + 20_000L;
			ThreadPoolExecutor pool = ThreadPools.get().getPool("EventCollector");
			while (heard.stream().noneMatch(h -> "The control entry".equals(h.getComment()))
					|| !pool.getQueue().isEmpty() || pool.getActiveCount() > 0) {
				if (System.currentTimeMillis() > deadline)
					fail("CE's event collector didn't pass on the control entry: " + heard);
				Thread.sleep(50L);
			}
		} finally {
			EventCollector.get().removeListener(listener);
			level.setAspect(Aspect.EVENTSGATHERING, gathering);
		}

		// Not activity: no subscription, no pushed event
		assertTrue(heard.toString(), heard.stream().noneMatch(
				h -> h.getComment() != null && h.getComment().startsWith(HealdanConstants.LINK_REMOVED)));
	}

	@Test
	public void removeOfALinkCEMarkedDeletedRecordsNothing() throws Exception {
		Document a = upload(documents, "a.txt", "a");
		Document b = upload(documents, "b.txt", "b");
		DocumentLink ab = DocumentLinks.link(a, b, "default");
		// As CE's delete leaves it, after the route found it live
		DocumentLinks.unlink(ab.getId());

		// The marked row is deleted all the same, for ak_link, but this call didn't remove the link
		assertFalse(DocumentLinks.remove(ab.getId()));
		assertEquals(0, jdbc().queryForObject("select count(*) from ld_link where ld_id = ?", Integer.class,
				ab.getId()).intValue());
		assertEquals(0, removals());
	}

	@Test
	public void removeOfALinkToItselfRecordsOneEntry() throws Exception {
		Document a = upload(documents, "a.txt", "a");
		Document b = upload(documents, "b.txt", "b");
		DocumentLink link = DocumentLinks.link(a, b, "default");
		// As CE's REST link makes it, with the same document at both ends
		jdbc().update("update ld_link set ld_docid2 = ld_docid1 where ld_id = ?", link.getId());
		DocumentLinkDAO.get().evict(link.getId());

		ApiResponse removed = delete(path(number(a)) + "/" + link.getId()).token(signIn(clerk)).send();

		assertEquals(removed.toString(), 204, removed.status());
		assertEquals("Removed the link to # %d, a.txt".formatted(number(a)),
				only(removals(a.getId())).get("ld_comment"));
		assertEquals(1, removals());
	}

	@Test
	public void removeIsRecordedWhenTheCachesCantBeEmptied() throws Exception {
		Document a = upload(documents, "a.txt", "a");
		Document b = upload(documents, "b.txt", "b");
		DocumentLink ab = DocumentLinks.link(a, b, "default");
		DocumentLinks.beforeEvicted = () -> {
			throw new IllegalStateException("the cache is down");
		};

		ApiResponse removed;
		List<String> lines;
		try (LogCapture log = LogCapture.of(DocumentLinks.class, Level.WARN)) {
			removed = delete(path(number(a)) + "/" + ab.getId()).token(signIn(clerk)).send();
			lines = log.lines();
		}

		// The removal committed before the eviction, so it is answered and recorded as any other
		assertEquals(removed.toString(), 204, removed.status());
		assertEquals(0, live(ab.getId()));
		assertEquals(1, removals(a.getId()).size());
		assertEquals(1, removals(b.getId()).size());
		assertTrue(lines.toString(), lines.stream()
				.anyMatch(line -> line.startsWith("WARN") && line.contains("the cache is down")));
	}

	@Test
	public void removeShowsInTheAuditTrailOfBothDocuments() throws Exception {
		Document a = upload(documents, "a.txt", "a");
		Document b = upload(documents, "b.txt", "b");
		DocumentLink ab = DocumentLinks.link(a, b, "default");

		ApiResponse removed = delete(path(number(a)) + "/" + ab.getId()).token(signIn(clerk)).send();
		assertEquals(removed.toString(), 204, removed.status());

		for (Document[] pair : List.of(new Document[] { a, b }, new Document[] { b, a })) {
			AuditPage page = AuditFeed.get().page(new AuditQuery(Set.of(AuditRow.DOCUMENT), null, null,
					number(pair[0]), null, null, null, null, 50, null), fx.admin());
			List<AuditRow> rows = page.items().stream().filter(row -> row.what().equals("Removed a link")).toList();
			assertEquals(page.items().toString(), 1, rows.size());
			AuditRow row = rows.get(0);
			assertEquals("event.changed", row.event());
			assertEquals(Long.valueOf(number(pair[0])), row.docNumber());
			assertTrue(row.detail(), row.detail().startsWith("# %d, %s".formatted(number(pair[0]),
					pair[0].getFileName())));
			assertTrue(row.detail(), row.detail().endsWith(
					"; link to # %d, %s".formatted(number(pair[1]), pair[1].getFileName())));
			assertEquals("127.0.0.1", row.from());
		}
	}

	@Test
	public void unlinkRecordsNothing() throws Exception {
		Document email = upload(documents, "a.txt", "a");
		Document attachment = upload(documents, "b.txt", "b");
		DocumentLink link = DocumentLinks.link(email, attachment, DocumentLinks.ATTACHMENT);

		// As a failed filing is undone
		DocumentLinks.unlink(link.getId());

		assertEquals(0, live(link.getId()));
		assertEquals(0, removals());
	}

	@Test
	public void removedPairCanBeLinkedAgain() throws Exception {
		Document copy = upload(documents, "copy.txt", "x");
		Document source = upload(documents, "source.txt", "x");
		DocumentLink link = DocumentLinks.link(copy, source, DocumentLinks.COPY);
		String token = signIn(clerk);

		ApiResponse removed = delete(path(number(copy)) + "/" + link.getId()).token(token).send();
		assertEquals(removed.toString(), 204, removed.status());
		assertEquals(0, links(token, number(copy)).path("total").asInt());

		DocumentLinks.link(copy, source, DocumentLinks.COPY);

		JsonNode page = links(token, number(copy));
		assertEquals(1, page.path("total").asInt());
		assertEquals("copied-from", page.path("items").get(0).path("kind").textValue());
	}

	@Test
	public void removeRecountsBothEnds() throws Exception {
		Document a = upload(documents, "a.txt", "a");
		Document b = upload(documents, "b.txt", "b");
		Document c = upload(documents, "c.txt", "c");
		DocumentLink ab = DocumentLinks.link(a, b, "default");
		DocumentLinks.link(a, c, "default");
		assertEquals(2, linksOf(a.getId()));
		assertEquals(1, linksOf(b.getId()));
		// Cached, as a read of either would leave it
		DocumentDAO.get().findById(a.getId());
		DocumentDAO.get().findById(b.getId());

		ApiResponse removed = delete(path(number(b)) + "/" + ab.getId()).token(signIn(clerk)).send();

		assertEquals(removed.toString(), 204, removed.status());
		assertEquals(1, linksOf(a.getId()));
		assertEquals(0, linksOf(b.getId()));
		assertEquals(1, linksOf(c.getId()));
		// The DAOs see it too
		assertEquals(1, DocumentDAO.get().findById(a.getId()).getLinks());
		assertEquals(0, DocumentDAO.get().findById(b.getId()).getLinks());
		// For good, not marked
		assertEquals(0, jdbc().queryForObject("select count(*) from ld_link where ld_id = ?", Integer.class,
				ab.getId()).intValue());
	}

	@Test
	public void messageRoutesIgnoreACopyLink() throws Exception {
		Document email = upload(documents, "parts-attached.eml", fixture("parts-attached.eml"));
		// Named and sized as the email's first attachment, which an attachment link would pair it with
		Document copy = upload(documents, "Contract.pdf", PDF.getBytes(StandardCharsets.US_ASCII));
		DocumentLinks.link(email, copy, DocumentLinks.COPY);
		String token = signIn(clerk);

		ApiResponse message = get("/api/v1/documents/" + email.getCustomId() + "/message").token(token).send();

		assertEquals(message.toString(), 200, message.status());
		JsonNode attachments = message.json().path("attachments");
		assertTrue(attachments.size() > 0);
		List<String> filed = new ArrayList<>();
		for (JsonNode attachment : attachments)
			if (!attachment.path("docNumber").isNull())
				filed.add(attachment.toString());
		assertEquals(List.of(), filed);

		// The same pair as an attachment link is paired, so the copy link alone was ignored
		DocumentLinks.link(email, copy, DocumentLinks.ATTACHMENT);
		JsonNode paired = get("/api/v1/documents/" + email.getCustomId() + "/message").token(token).send().json()
				.path("attachments");
		assertEquals(number(copy), paired.get(0).path("docNumber").asLong());
	}

	private Document upload(Folder folder, String name, String text) throws Exception {
		return upload(folder, name, text.getBytes(StandardCharsets.UTF_8));
	}

	private Document upload(Folder folder, String name, byte[] content) throws Exception {
		Document d = fx.upload(folder, name, content, fx.admin());
		awaitAsyncWork();
		return DocumentDAO.get().findById(d.getId(), true);
	}

	private static byte[] fixture(String name) throws IOException {
		try (var in = LinkResourceTest.class.getResourceAsStream("/email/" + name)) {
			if (in == null)
				throw new IOException("No fixture " + name);
			return in.readAllBytes();
		}
	}

	private static long number(Document d) {
		return Long.parseLong(d.getCustomId());
	}

	private static String path(long docNumber) {
		return "/api/v1/documents/" + docNumber + "/links";
	}

	private JsonNode links(String token, long docNumber) {
		ApiResponse response = get(path(docNumber)).token(token).send();
		assertEquals(response.toString(), 200, response.status());
		return response.json();
	}

	private JsonNode page(String token, long docNumber, int offset, int limit) {
		ApiResponse response = get(path(docNumber) + "?offset=" + offset + "&limit=" + limit).token(token).send();
		assertEquals(response.toString(), 200, response.status());
		return response.json();
	}

	/** @return the doc #s of the page's other documents, in its order */
	private static List<Long> numbers(JsonNode page) {
		List<Long> numbers = new ArrayList<>();
		for (JsonNode item : page.path("items"))
			numbers.add(item.path("document").path("docNumber").asLong());
		return numbers;
	}

	/** @return how many of the document's links of the type are there and not marked deleted */
	private int live(long docId, String type) {
		return jdbc().queryForObject(
				"select count(*) from ld_link where ld_deleted = 0 and ld_type = ? and (ld_docid1 = ? or ld_docid2 = ?)",
				Integer.class, type, docId, docId).intValue();
	}

	/** @return 1 while the link's row is there and not marked deleted */
	private int live(long linkId) {
		return jdbc().queryForObject("select count(*) from ld_link where ld_deleted = 0 and ld_id = ?",
				Integer.class, linkId).intValue();
	}

	/**
	 * @return the history entries that record a link's removal on the document, marked as such in
	 *         {@code hd_link_removal}, oldest first
	 */
	private List<Map<String, Object>> removals(long docId) {
		return jdbc().queryForList("select h.* from ld_history h join hd_link_removal lr on lr.hd_historyid = h.ld_id"
				+ " where h.ld_deleted = 0 and h.ld_docid = ? and h.ld_comment like ? order by h.ld_id", docId,
				HealdanConstants.LINK_REMOVED + "%");
	}

	/** @return how many history entries record a link's removal, on any document, marked or not */
	private int removals() {
		return jdbc().queryForObject("select count(*) from ld_history where ld_comment like ?", Integer.class,
				HealdanConstants.LINK_REMOVED + "%").intValue();
	}

	private static Map<String, Object> only(List<Map<String, Object>> rows) {
		assertEquals(rows.toString(), 1, rows.size());
		return rows.get(0);
	}

	/** @return the count of links CE keeps on the document's row */
	private int linksOf(long docId) {
		return jdbc().queryForObject("select ld_links from ld_document where ld_id = ?", Integer.class, docId)
				.intValue();
	}
}
