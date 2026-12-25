// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.searchfolder;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;

import javax.sql.DataSource;

import org.junit.Before;
import org.junit.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import com.logicaldoc.core.folder.Folder;
import com.logicaldoc.healdan.TestDatabase;
import com.logicaldoc.healdan.db.HealdanMigrator;
import com.logicaldoc.healdan.db.MigrationTestSupport;
import com.logicaldoc.healdan.rules.AbstractRulesTestCase;
import com.logicaldoc.healdan.searchfolder.SearchFolderRule.Kind;
import com.logicaldoc.healdan.searchfolder.SearchFolderRuleDAO.Naming;
import com.logicaldoc.healdan.trash.TrashDestroyer;
import com.logicaldoc.healdan.trash.TrashMember;
import com.logicaldoc.healdan.trash.TrashRemoval;
import com.logicaldoc.healdan.trash.TrashState;
import com.logicaldoc.healdan.trash.TrashStore;

/**
 * A search folder's rule as {@code hd_searchfolder} and {@code hd_searchfolder_property} keep it (the search folder
 * property rules design, section 8): its conditions, in their order, and a window it may have none of.
 */
public class SearchFolderRuleDAOTest extends AbstractRulesTestCase {

	/** One condition of each form */
	private static final List<RuleCondition> CONDITIONS = List.of(
			values("status", true, "Unpaid", "Part \"Paid\", Late", "R\u00e9gl\u00e9e"),
			new RuleCondition("reference", null, false, "Lot 7", null, null, null, null),
			new RuleCondition("amount", null, false, null, new BigDecimal("-0.50"),
					new BigDecimal("12345678901234567890.125"), null, null),
			new RuleCondition("due", null, false, null, null, null, LocalDate.of(1, 1, 1), LocalDate.of(9999, 12, 31)),
			values("approver", false, "alice"),
			new RuleCondition("paidon", null, true, null, null, null, null, null));

	private SearchFolderRuleDAO rules;

	@Before
	public void setUpRules() {
		rules = SearchFolderRuleDAO.get();
	}

	@Test
	public void testSaveAndFindKeepTheConditionsInOrder() throws Exception {
		SearchFolderRule rule = rule(search, 7, CONDITIONS);
		rules.save(rule);

		SearchFolderRule found = rules.find(search.getId()).orElseThrow();
		assertEquals(rule, found);
		// A set's equality says nothing of its order
		assertEquals(List.of("Unpaid", "Part \"Paid\", Late", "R\u00e9gl\u00e9e"),
				new ArrayList<>(found.conditions().get(0).values()));
		assertEquals(Set.of(), found.conditions().get(1).values());

		List<RuleCondition> reversed = CONDITIONS.reversed();
		rules.save(rule(search, 7, reversed));
		assertEquals(reversed, rules.find(search.getId()).orElseThrow().conditions());
	}

	@Test
	public void testSaveReplacesTheConditions() throws Exception {
		Folder other = fx.searchFolder(documents, "Other");
		rules.save(rule(other, 7, CONDITIONS));
		rules.save(rule(search, 7, CONDITIONS));

		List<RuleCondition> fewer = List.of(values("status", false, "Paid"), values("office", true));
		rules.save(rule(search, 7, fewer));
		assertEquals(fewer, rules.find(search.getId()).orElseThrow().conditions());
		assertEquals(2, conditionRows(search.getId()));

		rules.save(rule(search, 7, List.of()));
		assertEquals(List.of(), rules.find(search.getId()).orElseThrow().conditions());
		assertEquals(0, conditionRows(search.getId()));

		assertEquals(CONDITIONS, rules.find(other.getId()).orElseThrow().conditions());
	}

	@Test
	public void testARuleWithNoWindow() throws Exception {
		rules.save(rule(search, null, List.of()));
		assertNull(rules.find(search.getId()).orElseThrow().days());

		rules.save(rule(search, 14, List.of()));
		assertEquals(Integer.valueOf(14), rules.find(search.getId()).orElseThrow().days());

		rules.save(rule(search, null, CONDITIONS));
		assertEquals(Optional.of(rule(search, null, CONDITIONS)), rules.find(search.getId()));
	}

	@Test
	public void testCopyTakesTheConditions() throws Exception {
		Folder copy = fx.searchFolder(documents, "Copy");
		rules.save(rule(search, null, CONDITIONS));
		rules.save(rule(copy, 3, List.of(values("office", true))));

		rules.copy(search.getId(), copy.getId());
		assertEquals(Optional.of(rule(copy, null, CONDITIONS)), rules.find(copy.getId()));
		assertEquals(Optional.of(rule(search, null, CONDITIONS)), rules.find(search.getId()));

		// From one with no rule: none, and nothing of the old one stays
		Folder bare = fx.searchFolder(documents, "Bare");
		rules.copy(bare.getId(), copy.getId());
		assertEquals(Optional.empty(), rules.find(copy.getId()));
		assertEquals(0, conditionRows(copy.getId()));
	}

	@Test
	public void testDestroyRemovesTheConditions() throws Exception {
		Folder other = fx.searchFolder(documents, "Other");
		rules.save(rule(search, 7, CONDITIONS));
		rules.save(rule(other, 7, CONDITIONS));

		destroy(search);

		assertEquals(Optional.empty(), rules.find(search.getId()));
		assertEquals(0, conditionRows(search.getId()));
		assertEquals(CONDITIONS.size(), conditionRows(other.getId()));
	}

	@Test
	public void testNamingListsLiveAndTrashedFolders() throws Exception {
		Folder trashed = fx.searchFolder(documents, "Trashed");
		Folder destroyed = fx.searchFolder(documents, "Destroyed");
		Folder inTemplate = fx.searchFolder(template, "Template's");
		Folder another = fx.searchFolder(documents, "Another");
		for (Folder folder : List.of(search, trashed, destroyed, inTemplate))
			rules.save(rule(folder, 7, CONDITIONS));
		rules.save(rule(another, 7, List.of(values("office", true))));

		folderDao.deleteTree(trashed.getId(), folderHistory(admin));
		destroy(destroyed);

		assertEquals(List.of(search.getId(), trashed.getId(), inTemplate.getId()),
				rules.naming("status").stream().map(Naming::folderId).toList());
		assertEquals(List.of(false, true, false), rules.naming("status").stream().map(Naming::inTrash).toList());
		assertEquals(List.of(another.getId()), rules.naming("office").stream().map(Naming::folderId).toList());
		assertEquals(List.of(), rules.naming("stat"));
	}

	@Test
	public void testRenameValueRewritesOnlyThatPropertysValue() throws Exception {
		Folder trashed = fx.searchFolder(documents, "Trashed");
		Folder both = fx.searchFolder(documents, "Both");
		rules.save(rule(search, 7, List.of(values("status", true, "Unpaid", "Late", "Unpaid Too"),
				values("office", false, "Late"),
				new RuleCondition("reference", null, false, "Late", null, null, null, null))));
		rules.save(rule(trashed, 7, List.of(values("status", false, "Late"))));
		rules.save(rule(both, 7, List.of(values("status", false, "Late", "Paid", "Overdue"))));
		folderDao.deleteTree(trashed.getId(), folderHistory(admin));

		assertEquals(3, rules.renameValue("status", "Late", "Overdue"));

		assertEquals(List.of(values("status", true, "Unpaid", "Overdue", "Unpaid Too"), values("office", false, "Late"),
				new RuleCondition("reference", null, false, "Late", null, null, null, null)),
				rules.find(search.getId()).orElseThrow().conditions());
		assertEquals(List.of("Unpaid", "Overdue", "Unpaid Too"),
				new ArrayList<>(rules.find(search.getId()).orElseThrow().conditions().get(0).values()));
		assertEquals(List.of(values("status", false, "Overdue")),
				rules.find(trashed.getId()).orElseThrow().conditions());
		// One that held the new word too holds it once
		assertEquals(List.of(values("status", false, "Overdue", "Paid")),
				rules.find(both.getId()).orElseThrow().conditions());

		assertEquals(0, rules.renameValue("status", "Late", "Overdue"));
		assertEquals(0, rules.renameValue("status", "Unpaid T", "Paid"));
	}

	@Test
	public void testARuleSavedBeforeV20ReadsWithNoConditions() throws Exception {
		String database = TestDatabase.create();
		try {
			DataSource before = TestDatabase.dataSource(database);
			try (Connection con = before.getConnection()) {
				TestDatabase.load(con, List.of("sql/logicaldoc-core.sql"));
			}
			MigrationTestSupport.migrateTo(before, "19");
			new JdbcTemplate(before).update("insert into hd_searchfolder (hd_folderid, hd_days, hd_onlymine, hd_kind,"
					+ " hd_docclass, hd_docsubclass) values (5, 30, 1, 'EMAILS', 'Letters', 'Sub1'),"
					+ " (6, 7, 0, 'ALL', null, null)");

			new HealdanMigrator(before).migrate();

			SearchFolderRuleDAO dao = new SearchFolderRuleDAO(before);
			assertEquals(Optional.of(new SearchFolderRule(5, 30, true, Kind.EMAILS, "Letters", "Sub1", List.of())),
					dao.find(5));
			assertEquals(Optional.of(new SearchFolderRule(6, 7, false, Kind.ALL, null, null, List.of())), dao.find(6));
		} finally {
			TestDatabase.drop(database);
		}
	}

	private static SearchFolderRule rule(Folder folder, Integer days, List<RuleCondition> conditions) {
		return new SearchFolderRule(folder.getId(), days, false, Kind.ALL, null, null, conditions);
	}

	private static RuleCondition values(String property, boolean none, String... values) {
		return new RuleCondition(property, new LinkedHashSet<>(List.of(values)), none, null, null, null, null, null);
	}

	private int conditionRows(long folderId) {
		return jdbc.queryForObject("select count(*) from hd_searchfolder_property where hd_folderid = ?", Integer.class,
				folderId);
	}

	/** Deletes a folder, removes it from the Trash and lets the nightly job destroy it */
	private void destroy(Folder folder) throws Exception {
		folderDao.deleteTree(folder.getId(), folderHistory(admin));
		TrashMember member = new TrashMember('F', folder.getId());
		TrashRemoval.get().removeItem(TrashStore.get().itemHolding(member, TrashState.DELETED).orElseThrow(), admin);
		Instant now = Instant.now();
		jdbc.update("update hd_trash_member set hd_removedat = ? where hd_objecttype = 'F' and hd_objectid = ?",
				Timestamp.from(now.minus(Duration.ofDays(400))), folder.getId());
		assertTrue(TrashDestroyer.get().runOnce(now) >= 1);
	}
}
