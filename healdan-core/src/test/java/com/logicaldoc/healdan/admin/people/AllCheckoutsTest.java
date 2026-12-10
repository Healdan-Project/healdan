// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.people;

import static com.logicaldoc.healdan.support.HealdanFixtures.awaitVersionSaves;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;

import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;

import javax.sql.DataSource;

import org.junit.Before;
import org.junit.Test;
import org.springframework.jdbc.core.JdbcTemplate;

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
import com.logicaldoc.core.security.user.UserDAO;
import com.logicaldoc.healdan.AbstractHealdanTestCase;
import com.logicaldoc.healdan.admin.Page;
import com.logicaldoc.healdan.admin.PersonRef;
import com.logicaldoc.healdan.matter.Matter;
import com.logicaldoc.healdan.support.HealdanFixtures;
import com.logicaldoc.healdan.token.ApiToken;
import com.logicaldoc.healdan.token.ApiTokens;
import com.logicaldoc.healdan.token.DeviceHolds;
import com.logicaldoc.util.spring.Context;

/**
 * Monitoring's Checked Out (Stage 2 spec section 7.10): everyone's check-outs, each with who has it checked out and
 * what holds it, filtered by person, matter and age, sorted and paged. Documents only locked, and those in the Trash,
 * aren't listed.
 * <p>
 * Carol checks out Brief and then Memo, Dave Notes in between; Brief and Notes are in 1001.1, Memo in 1002.1.
 */
public class AllCheckoutsTest extends AbstractHealdanTestCase {

	private final HealdanFixtures fx = new HealdanFixtures();

	private JdbcTemplate jdbc;

	private AllCheckouts service;

	private User admin;

	private User carol;

	private User dave;

	private Matter charter;

	private Matter lease;

	private Document brief;

	private Document notes;

	private Document memo;

	@Before
	public void prepare() throws Exception {
		jdbc = new JdbcTemplate(Context.get(DataSource.class));
		service = AllCheckouts.get();
		admin = fx.admin();
		carol = fx.user("carol");
		jdbc.update("update ld_user set ld_firstname = 'Carol', ld_name = 'Ng' where ld_id = ?", carol.getId());
		UserDAO.get().evict(carol.getId());
		dave = fx.user("dave");
		Folder store = fx.store("Client Work");
		charter = fx.matter(fx.client(1001, "Ashcombe"), 1, "Charter", store, "Documents");
		lease = fx.matter(fx.client(1002, "Bexley"), 1, "Lease", store, "Documents");
		Folder charterDocs = documents(charter);
		brief = fx.upload(charterDocs, "Brief.docx", "one", admin);
		notes = fx.upload(charterDocs, "notes.txt", "two", admin);
		memo = fx.upload(documents(lease), "Memo.docx", "three", admin);
		Document locked = fx.upload(charterDocs, "locked.txt", "four", admin);
		Document trashed = fx.upload(charterDocs, "trashed.txt", "five", admin);
		awaitVersionSaves();

		checkout(brief, carol);
		Thread.sleep(20);
		checkout(notes, dave);
		Thread.sleep(20);
		checkout(memo, carol);
		// Locked without a check-out, and checked out but in the Trash
		DocumentHistory lock = fx.documentHistory(carol);
		lock.setEvent(DocumentEvent.LOCKED);
		DocumentManager.get().lock(locked.getId(), DocumentStatus.LOCKED, lock);
		checkout(trashed, dave);
		jdbc.update("update ld_document set ld_deleted = 1 where ld_id = ?", trashed.getId());
	}

	@Test
	public void testEveryCheckOutWithItsHolder() throws Exception {
		ApiToken laptop = ApiTokens.get().issue(carol, "Healdan Helper on MacBook", "mac-1", null, null, null).row();
		DeviceHolds.get().record(DocumentDAO.get().findById(brief.getId()), laptop, "Word");

		Page<CheckoutRow> page = service.list(Tenant.DEFAULT_ID, new CheckoutFilter(null, null, null), AllCheckouts.SINCE, false, 0, 50);

		// The oldest first, by default's column ascending
		assertEquals(List.of(number(brief), number(notes), number(memo)), numbers(page));
		assertEquals(3, page.total());
		CheckoutRow first = page.items().get(0);
		assertEquals(new PersonRef(carol.getId(), "carol", "Carol Ng"), first.holder());
		assertEquals("Brief.docx", first.checkout().title());
		assertEquals(new CheckedOut.Matter(charter.getId(), "1001.1", "Charter"), first.checkout().matter());
		assertEquals("Healdan Helper on MacBook", first.checkout().device());
		assertEquals("mac-1", first.checkout().deviceId());
		assertEquals("Word", first.checkout().app());
		CheckoutRow second = page.items().get(1);
		assertEquals(new PersonRef(dave.getId(), "dave", "dave dave"), second.holder());
		assertNull(second.checkout().device());
		assertEquals(new CheckedOut.Matter(lease.getId(), "1002.1", "Lease"), page.items().get(2).checkout().matter());
	}

	@Test
	public void testTheFilters() throws Exception {
		// Brief was checked out 40 days ago, and Notes at a time not recorded
		jdbc.update("update ld_history set ld_date = ? where ld_docid = ? and ld_event = ?",
				Timestamp.from(Instant.now().minus(40, ChronoUnit.DAYS)), brief.getId(),
				DocumentEvent.CHECKEDOUT.toKey());
		jdbc.update("delete from ld_history where ld_docid = ? and ld_event = ?", notes.getId(),
				DocumentEvent.CHECKEDOUT.toKey());

		assertEquals(List.of(number(brief), number(memo)), list(carol.getId(), null, null));
		assertEquals(List.of(number(notes)), list(dave.getId(), null, null));
		assertEquals(List.of(), list(admin.getId(), null, null));
		assertEquals(List.of(number(memo)), list(null, lease.getId(), null));
		assertEquals(List.of(number(brief), number(notes)), list(null, charter.getId(), null));
		assertEquals(List.of(), list(null, 999_999L, null));
		// Older than 30 days: Brief alone, as Notes' age isn't known
		assertEquals(List.of(number(brief)), list(null, null, 30));
		assertEquals(List.of(number(brief), number(memo)), list(null, null, 0));
		assertEquals(List.of(), list(null, null, 41));
		// Together
		assertEquals(List.of(number(brief)), list(carol.getId(), charter.getId(), 30));
		assertEquals(List.of(), list(dave.getId(), lease.getId(), null));
	}

	@Test
	public void testSortAndPaging() throws Exception {
		jdbc.update("delete from ld_history where ld_docid = ? and ld_event = ?", notes.getId(),
				DocumentEvent.CHECKEDOUT.toKey());

		// A check-out of no known time comes last whichever the order
		assertEquals(List.of(number(brief), number(memo), number(notes)), sorted(AllCheckouts.SINCE, false));
		assertEquals(List.of(number(memo), number(brief), number(notes)), sorted(AllCheckouts.SINCE, true));
		assertEquals(List.of(number(brief), number(notes), number(memo)), sorted("docNumber", false));
		assertEquals(List.of(number(memo), number(notes), number(brief)), sorted("docNumber", true));
		// Ignoring case
		assertEquals(List.of(number(brief), number(memo), number(notes)), sorted("title", false));
		// By the holder's name, ties by doc #
		assertEquals(List.of(number(brief), number(memo), number(notes)), sorted("checkedOutTo", false));
		assertEquals(List.of(number(notes), number(brief), number(memo)), sorted("checkedOutTo", true));

		Page<CheckoutRow> page = service.list(Tenant.DEFAULT_ID, new CheckoutFilter(null, null, null), "docNumber", false, 1, 1);
		assertEquals(List.of(number(notes)), numbers(page));
		assertEquals(1, page.offset());
		assertEquals(1, page.limit());
		assertEquals(3, page.total());
		assertEquals(List.of(), numbers(service.list(Tenant.DEFAULT_ID, new CheckoutFilter(null, null, null), "docNumber", false, 9, 5)));

		assertThrows(IllegalArgumentException.class,
				() -> service.list(Tenant.DEFAULT_ID, new CheckoutFilter(null, null, null), "matter", false, 0, 50));
		for (String sort : List.of("since", "docNumber", "title", "checkedOutTo"))
			assertEquals(sort, true, AllCheckouts.sorts(sort));
		assertEquals(false, AllCheckouts.sorts("Since"));
	}

	@Test
	public void testOnlyTheReadersTenantsCheckOuts() throws Exception {
		// Memo moved to another tenant: an administrator of the default one doesn't see it, nor one of that tenant ours
		jdbc.update("update ld_document set ld_tenantid = 99 where ld_id = ?", memo.getId());
		DocumentDAO.get().evict(memo.getId());

		assertEquals(List.of(number(brief), number(notes)), list(null, null, null));
		assertEquals(List.of(number(memo)),
				numbers(service.list(99L, new CheckoutFilter(null, null, null), AllCheckouts.SINCE, false, 0, 50)));
	}

	@Test
	public void testAPersonsPageListsTheirsAsBefore() throws Exception {
		List<CheckedOut> carols = UserAdministration.get().checkouts(carol.getId());
		// The latest first
		assertEquals(List.of(number(memo), number(brief)), carols.stream().map(CheckedOut::docNumber).toList());
		assertEquals(2, UserAdministration.get().person(carol.getId(), admin).checkedOut());
	}

	private List<Long> list(Long userId, Long matterId, Integer olderThan) {
		return numbers(service.list(Tenant.DEFAULT_ID, new CheckoutFilter(userId, matterId, olderThan), AllCheckouts.SINCE, false, 0, 50));
	}

	private List<Long> sorted(String sort, boolean descending) {
		return numbers(service.list(Tenant.DEFAULT_ID, new CheckoutFilter(null, null, null), sort, descending, 0, 50));
	}

	private static List<Long> numbers(Page<CheckoutRow> page) {
		return page.items().stream().map(row -> row.checkout().docNumber()).toList();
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
