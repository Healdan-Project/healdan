// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.searchfolder;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import javax.sql.DataSource;

import org.junit.Before;
import org.junit.Test;

import com.logicaldoc.core.PersistenceException;
import com.logicaldoc.core.document.Document;
import com.logicaldoc.core.document.DocumentEvent;
import com.logicaldoc.core.document.FolderAccessControlEntry;
import com.logicaldoc.core.folder.Folder;
import com.logicaldoc.core.folder.FolderEvent;
import com.logicaldoc.core.folder.FolderHistory;
import com.logicaldoc.core.metadata.Attribute;
import com.logicaldoc.core.metadata.AttributeOption;
import com.logicaldoc.core.metadata.AttributeOptionDAO;
import com.logicaldoc.core.metadata.AttributeSetDAO;
import com.logicaldoc.core.security.Permission;
import com.logicaldoc.core.security.Tenant;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.healdan.HealdanConstants;
import com.logicaldoc.healdan.admin.properties.CustomProperties;
import com.logicaldoc.healdan.matter.MatterLocator;
import com.logicaldoc.healdan.profile.ProfileSchema;
import com.logicaldoc.healdan.profile.PropertyColumn;
import com.logicaldoc.healdan.profile.PropertyKind;
import com.logicaldoc.healdan.profile.PropertyScope;
import com.logicaldoc.healdan.rules.AbstractRulesTestCase;
import com.logicaldoc.healdan.rules.FilingRules;
import com.logicaldoc.healdan.searchfolder.SearchFolderRule.Kind;
import com.logicaldoc.healdan.searchfolder.SearchFolderService.Found;
import com.logicaldoc.healdan.setting.HealdanSettings;
import com.logicaldoc.healdan.support.LogCapture;
import com.logicaldoc.healdan.util.CacheEvictor;
import com.logicaldoc.util.spring.Context;

/**
 * What a search folder lists by its conditions and with no window (the search folder property rules design, sections
 * 4 and 5). The documents are copies of the layout's own, made with JDBC, as an upload takes a second: each has no
 * Class, no property and no change until a test gives it one. The rules are saved with the DAO, as some are ones
 * nobody may save.
 */
public class RuleConditionsTest extends AbstractRulesTestCase {

	private static final String CREATED = DocumentEvent.STORED.toKey();

	private SearchFolderService service;

	/** The ids given to documents and history entries so far */
	private long ids = 50_000_000L;

	@Before
	public void emptyTheMatter() throws Exception {
		service = SearchFolderService.get();
		// A rule names Classes and Subclasses the lists offer
		long setId = AttributeSetDAO.get().findByName(HealdanConstants.PROFILE_TEMPLATE, Tenant.DEFAULT_ID, true)
				.getId();
		AttributeOptionDAO options = AttributeOptionDAO.get();
		options.store(new AttributeOption(setId, HealdanConstants.ATTR_DOCCLASS, "Invoice"));
		options.store(new AttributeOption(setId, HealdanConstants.ATTR_DOCCLASS, "Letter"));
		options.store(new AttributeOption(setId, HealdanConstants.ATTR_DOCSUBCLASS, "Sub1", "Letter"));
		// The layout's document leaves the matter, so that a list holds a test's own alone
		jdbc.update("update ld_document set ld_folderid = ? where ld_id = ?", loose.getId(), doc.getId());
	}

	@Test
	public void testAListCondition() throws Exception {
		PropertyColumn colour = property("Colour", PropertyKind.LIST, List.of("Red", "Blue", "Green"));
		long red = file(3);
		long blue = file(2);
		long none = file(1);
		value(red, colour, "ld_stringvalue", "Red");
		value(blue, colour, "ld_stringvalue", "Blue");

		assertEquals(List.of(red), list(ticks(colour, false, "Red")));
		assertEquals(List.of(blue, red), list(ticks(colour, false, "Red", "Blue")));
		assertEquals(List.of(none, red), list(ticks(colour, true, "Red")));
		assertEquals(List.of(none), list(ticks(colour, true)));
	}

	@Test
	public void testAPersonCondition() throws Exception {
		PropertyColumn approver = property("Approver", PropertyKind.PERSON, null);
		long alices = file(3);
		long bobs = file(2);
		long none = file(1);
		value(alices, approver, "ld_stringvalue", "alice");
		value(bobs, approver, "ld_stringvalue", "bob");

		assertEquals(List.of(alices), list(ticks(approver, false, "alice")));
		assertEquals(List.of(none, bobs), list(ticks(approver, true, "bob")));
	}

	@Test
	public void testAYesOrNoCondition() throws Exception {
		PropertyColumn paid = property("Paid", PropertyKind.YES_NO, null);
		long yes = file(3);
		long no = file(2);
		long none = file(1);
		value(yes, paid, "ld_intvalue", 1L);
		value(no, paid, "ld_intvalue", 0L);

		assertEquals(List.of(yes), list(ticks(paid, false, "yes")));
		assertEquals(List.of(none, no), list(ticks(paid, true, "no")));
	}

	@Test
	public void testATextCondition() throws Exception {
		PropertyColumn reference = property("Reference", PropertyKind.TEXT, null);
		long north = file(2);
		long south = file(1);
		value(north, reference, "ld_stringvalue", "Northgate House");
		value(south, reference, "ld_stringvalue", "Southgate House");

		assertEquals(List.of(north), list(text(reference, "NORTH")));
		assertEquals(List.of(south, north), list(text(reference, "gate")));
	}

	@Test
	public void testANumberCondition() throws Exception {
		PropertyColumn amount = property("Amount", PropertyKind.NUMBER, null);
		long four = file(3);
		long five = file(2);
		long six = file(1);
		value(four, amount, "ld_doublevalue", 4.5);
		value(five, amount, "ld_doublevalue", 5d);
		value(six, amount, "ld_doublevalue", 6d);

		assertEquals(List.of(six, five), list(numbers(amount, "5", null)));
		assertEquals(List.of(five, four), list(numbers(amount, null, "5")));
		assertEquals(List.of(five), list(numbers(amount, "4.6", "5.9")));
	}

	@Test
	public void testADateCondition() throws Exception {
		PropertyColumn due = property("Due", PropertyKind.DATE, null);
		long before = file(3);
		long on = file(2);
		long after = file(1);
		date(before, due, "2026-02-28T23:59:59Z");
		date(on, due, "2026-03-01T12:00:00Z");
		date(after, due, "2026-03-02T00:00:00Z");
		LocalDate day = LocalDate.of(2026, 3, 1);

		assertEquals(List.of(on), list(days(due, day, day)));
		assertEquals(List.of(after, on), list(days(due, day, null)));
		assertEquals(List.of(on, before), list(days(due, null, day)));
	}

	/** The built-in property conditions design, section 5 */
	@Test
	public void testAnAuthorCondition() throws Exception {
		PropertyColumn author = builtIn("author");
		long alices = file(3);
		long bobs = file(2);
		type(bobs, "eml");
		value(alices, author, "ld_stringvalue", "alice");
		value(bobs, author, "ld_stringvalue", "bob");

		assertEquals(List.of(alices), list(ticks(author, false, "alice")));
		assertEquals(List.of(bobs), list(ticks(author, false, "bob")));
	}

	@Test
	public void testACommentsAndALegacyNumberCondition() throws Exception {
		long first = file(3);
		long second = file(2);
		value(first, builtIn("comments"), "ld_stringvalue", "Urgent: signed copy");
		value(second, builtIn("legacydocnum"), "ld_stringvalue", "PC-00412");

		assertEquals(List.of(first), list(text(builtIn("comments"), "urgent")));
		assertEquals(List.of(second), list(text(builtIn("legacydocnum"), "0412")));
	}

	@Test
	public void testAnEmailConditionWithEachKind() throws Exception {
		PropertyColumn subject = builtIn("emailsubject");
		long email = file(3);
		long letter = file(2);
		type(email, "eml");
		value(email, subject, "ld_stringvalue", "Matter Intake: Northgate");
		value(letter, subject, "ld_stringvalue", "Matter Intake: Northgate");
		RuleCondition intake = text(subject, "Matter Intake:");

		assertEquals(List.of(email), evaluate(kind(Kind.ALL, intake)));
		assertEquals(List.of(email), evaluate(kind(Kind.EMAILS, intake)));
		assertEquals(List.of(), list(ticks(subject, true)));
		// None is saved so, but one stored so is applied whole or lists nothing
		assertNothing("emailsubject", kind(Kind.DOCUMENTS, intake));
		// A new version that's no email takes it out
		type(email, "pdf");
		assertEquals(List.of(), list(intake));
	}

	@Test
	public void testASentConditionCountsTheServersDays() throws Exception {
		PropertyColumn sent = builtIn("emailsent");
		long before = file(3);
		long on = file(2);
		for (long id : List.of(before, on))
			type(id, "msg");
		date(before, sent, "2026-03-01T04:59:59Z");
		date(on, sent, "2026-03-02T04:59:59Z");
		LocalDate day = LocalDate.of(2026, 3, 1);

		service = in(ZoneId.of("America/New_York"));
		assertEquals(List.of(on), list(days(sent, day, day)));
		service = in(ZoneOffset.UTC);
		assertEquals(List.of(before), list(days(sent, day, day)));
	}

	@Test
	public void testABuiltInAndACustomConditionTogether() throws Exception {
		PropertyColumn paid = property("Paid", PropertyKind.YES_NO, null);
		PropertyColumn author = builtIn("author");
		long both = file(3);
		long authored = file(2);
		long only = file(1);
		value(both, paid, "ld_intvalue", 1L);
		value(only, paid, "ld_intvalue", 1L);
		value(both, author, "ld_stringvalue", "alice");
		value(authored, author, "ld_stringvalue", "alice");

		assertEquals(List.of(both), list(ticks(author, false, "alice"), ticks(paid, false, "yes")));
	}

	private void type(long docId, String type) {
		assertEquals(1, jdbc.update("update ld_document set ld_type = ? where ld_id = ?", type, docId));
	}

	/** One of the profile's own properties, whether or not a rule is offered it */
	private static PropertyColumn builtIn(String name) {
		Attribute attribute = ProfileSchema.get().template().getAttribute(name);
		return new PropertyColumn("p." + name, name, attribute.getLabel(), attribute.getType(), false);
	}

	private static SearchFolderRule kind(Kind kind, RuleCondition... conditions) {
		return new SearchFolderRule(0, null, false, kind, null, null, List.of(conditions));
	}

	/** The service on a server in another time zone */
	private static SearchFolderService in(ZoneId zone) {
		return new SearchFolderService(SearchFolderRuleDAO.get(), FilingRules.get(), MatterLocator.get(),
				Context.get(CacheEvictor.class), Context.get(DataSource.class)) {
			@Override
			ZoneId zone() {
				return zone;
			}
		};
	}

	@Test
	public void testNoneOnText() throws Exception {
		PropertyColumn reference = property("Reference", PropertyKind.TEXT, null);
		long held = file(3);
		long blank = file(2);
		long missing = file(1);
		value(held, reference, "ld_stringvalue", "Northgate");
		value(blank, reference, "ld_stringvalue", " \t");
		assertEquals(List.of(missing, blank), list(ticks(reference, true)));
	}

	@Test
	public void testNoneOnNumber() throws Exception {
		PropertyColumn amount = property("Amount", PropertyKind.NUMBER, null);
		long zero = file(2);
		long missing = file(1);
		value(zero, amount, "ld_doublevalue", 0d);
		assertEquals(List.of(missing), list(ticks(amount, true)));
	}

	@Test
	public void testNoneOnDate() throws Exception {
		PropertyColumn paid = property("Paid On", PropertyKind.DATE, null);
		long dated = file(2);
		long missing = file(1);
		date(dated, paid, "2026-03-01T00:00:00Z");
		assertEquals(List.of(missing), list(ticks(paid, true)));
	}

	@Test
	public void testAHiddenValueNeverMeetsACondition() throws Exception {
		PropertyColumn reference = property("Reference", PropertyKind.TEXT, null);
		PropertyScope.get().set(reference.name(), List.of("Invoice"));
		HealdanSettings.get().set(HealdanSettings.CLASS_DEFAULT, "Invoice");
		long invoice = file(4);
		long classless = file(3);
		// Of the rule's Class, which is compared trimmed, but not of the property's, which is compared exactly
		long spaced = file(2);
		long letter = file(1);
		docClass(invoice, "Invoice");
		docClass(spaced, "Invoice ");
		docClass(letter, "Letter");
		for (long id : List.of(invoice, classless, spaced, letter))
			value(id, reference, "ld_stringvalue", "Northgate");

		assertEquals(List.of(classless, invoice), evaluate(rule(null, "Invoice", text(reference, "north"))));
		// A hidden value is none
		assertEquals(List.of(spaced), evaluate(rule(null, "Invoice", ticks(reference, true))));
	}

	@Test
	public void testNoWindowListsTheWholeMatterNewestChangeFirst() throws Exception {
		Folder deep = fx.folder(fx.folder(documents, "Pleadings"), "Drafts");
		long old = file(documents, 4000);
		long recent = file(deep, 2);
		long older = file(correspondence, 400);
		// Its latest change counts, not its first
		long changedAgain = file(correspondence, 900);
		event(changedAgain, CREATED, 1, alice);
		// Neither of these is a change
		event(old, DocumentEvent.VIEWED.toKey(), 0, alice);
		removedLink(older);
		long deleted = file(documents, 1);
		jdbc.update("update ld_document set ld_deleted = 1 where ld_id = ?", deleted);

		assertEquals(List.of(changedAgain, recent, older, old), evaluate(rule(null, null)));

		// The rule's other fields still count
		jdbc.update("update ld_document set ld_type = 'eml' where ld_id = ?", older);
		assertEquals(List.of(older),
				evaluate(new SearchFolderRule(0, null, false, Kind.EMAILS, null, null, List.of())));
	}

	@Test
	public void testNoWindowWithConditions() throws Exception {
		PropertyColumn paid = property("Paid", PropertyKind.YES_NO, null);
		PropertyColumn amount = property("Amount", PropertyKind.NUMBER, null);
		PropertyScope.get().set(amount.name(), List.of("Invoice"));
		long old = file(4000);
		long recent = file(2);
		long settled = file(1);
		long small = file(1);
		long letter = file(1);
		for (long id : List.of(old, recent, settled, small)) {
			docClass(id, "Invoice");
			value(id, amount, "ld_doublevalue", 100d);
		}
		docClass(letter, "Letter");
		value(settled, paid, "ld_intvalue", 1L);
		value(small, amount, "ld_doublevalue", 1d);

		RuleCondition unpaid = ticks(paid, true, "no");
		RuleCondition large = numbers(amount, "50", null);
		assertEquals(List.of(recent, old), evaluate(rule(null, "Invoice", unpaid, large)));
		// With a window the conditions count as well
		assertEquals(List.of(recent), evaluate(rule(30, "Invoice", unpaid, large)));
	}

	@Test
	public void testADocumentWithNoChangeEventSortsByItsEditDate() throws Exception {
		long changed = file(5);
		// Its change says when, not its Edit Date
		edited(changed, 0);
		long edited = file(null);
		edited(edited, 3);
		event(edited, DocumentEvent.VIEWED.toKey(), 0, alice);
		// The creation date stands in, as in a list's Edit Date
		long filed = file(null);
		jdbc.update("update ld_document set ld_date = null, ld_creation = ? where ld_id = ?", daysAgo(10), filed);
		// Equals are in a stable order, the higher id first
		long twin = file(null);
		jdbc.update("update ld_document set ld_date = null, ld_creation = (select ld_creation from ld_document"
				+ " where ld_id = ?) where ld_id = ?", filed, twin);

		assertEquals(List.of(edited, changed, twin, filed), evaluate(rule(null, null)));
		// A window is about changes
		assertEquals(List.of(changed), evaluate(rule(30, null)));
	}

	@Test
	public void testTheDefaultClassTakesABlankClass() throws Exception {
		HealdanSettings.get().set(HealdanSettings.CLASS_DEFAULT, "Letter");
		long letter = file(5);
		long missing = file(4);
		long empty = file(3);
		long blank = file(2);
		long invoice = file(1);
		docClass(letter, "Letter");
		docClass(empty, null);
		docClass(blank, " \t");
		docClass(invoice, "Invoice");

		for (Integer days : new Integer[] { null, 30 }) {
			assertEquals(List.of(blank, empty, missing, letter), evaluate(rule(days, "Letter")));
			assertEquals(List.of(invoice), evaluate(rule(days, "Invoice")));
		}
		// A Subclass is as it was: the Class has to be stored
		for (long id : List.of(letter, missing))
			row(id, HealdanConstants.ATTR_DOCSUBCLASS, Attribute.Type.STRING, "ld_stringvalue", "Sub1");
		assertEquals(List.of(letter),
				evaluate(new SearchFolderRule(0, null, false, Kind.ALL, "Letter", "Sub1", List.of())));
	}

	@Test
	public void testTheClassIsStillComparedTrimmed() throws Exception {
		HealdanSettings.get().set(HealdanSettings.CLASS_DEFAULT, "Letter");
		long letter = file(2);
		long invoice = file(1);
		docClass(letter, "Letter ");
		docClass(invoice, " Invoice ");
		for (Integer days : new Integer[] { null, 30 }) {
			// The Default Class and another
			assertEquals(List.of(letter), evaluate(rule(days, "Letter")));
			assertEquals(List.of(invoice), evaluate(rule(days, "Invoice")));
		}
	}

	@Test
	public void testAnUnofferedPropertyListsNothing() throws Exception {
		PropertyColumn colour = property("Colour", PropertyKind.LIST, List.of("Red"));
		PropertyColumn reference = property("Reference", PropertyKind.TEXT, null);
		PropertyScope.get().set(reference.name(), List.of("Letter"));
		long id = file(1);
		docClass(id, "Letter");
		value(id, colour, "ld_stringvalue", "Red");
		value(id, reference, "ld_stringvalue", "Northgate");
		RuleCondition red = ticks(colour, false, "Red");
		assertEquals(List.of(id), evaluate(rule(null, "Letter", red, text(reference, "north"))));

		// Another Class's, and with no Class any Class's own
		assertNothing(reference.name(), rule(null, "Invoice", text(reference, "north")));
		assertNothing(reference.name(), rule(null, null, red, text(reference, "north")));
		// Not even where None would let every document in
		assertNothing(reference.name(), rule(null, null, red, ticks(reference, true)));
		// No property at all
		assertNothing("gone", rule(30, "Letter", red,
				new RuleCondition("gone", null, true, null, null, null, null, null)));
		// A form the property's kind doesn't take, alone or beside one it does, and none at all
		assertNothing(colour.name(), rule(null, "Letter", text(colour, "Red")));
		assertNothing(colour.name(), rule(null, "Letter",
				new RuleCondition(colour.name(), Set.of("Red"), false, "Red", null, null, null, null)));
		assertNothing(reference.name(), rule(null, "Letter",
				new RuleCondition(reference.name(), null, true, "north", null, null, null, null)));
		assertNothing(colour.name(), rule(null, "Letter", ticks(colour, false)));
	}

	@Test
	public void testOnlyMineWithNoWindowListsNothing() throws Exception {
		file(1);
		assertNothing("window", new SearchFolderRule(0, null, true, Kind.ALL, null, null, List.of()));
	}

	@Test
	public void testNewestStopsAtTheLimitAndSaysMore() throws Exception {
		List<Long> newestFirst = files(1001);
		save(rule(null, null));
		LoadCounter counter = new LoadCounter();

		Found few = counter.newest(search, alice, 10);
		assertEquals(newestFirst.subList(0, 10), idsOf(few));
		assertTrue(few.more());
		// One batch, not the matter
		assertEquals(List.of(500), counter.loads);

		// The document that says there are more is in the second batch, and the third isn't read
		counter.loads.clear();
		Found batch = counter.newest(search, alice, 500);
		assertEquals(newestFirst.subList(0, 500), idsOf(batch));
		assertTrue(batch.more());
		assertEquals(List.of(500, 500), counter.loads);

		Found thousand = service.newest(search, alice, 1000);
		assertEquals(newestFirst.subList(0, 1000), idsOf(thousand));
		assertTrue(thousand.more());

		Found all = service.newest(search, alice, 1001);
		assertEquals(newestFirst, idsOf(all));
		assertFalse(all.more());
	}

	@Test
	public void testNewestChecksReadRightsBeforeTheLimit() throws Exception {
		Folder secured = fx.folder(documents, "Secured");
		onlyLawyers(secured);
		long first = file(9);
		long second = file(8);
		long third = file(7);
		// Newer than these, and none of them Bob's to see
		long secret = file(secured, 5);
		long unpublished = file(4);
		jdbc.update("update ld_document set ld_published = 0 where ld_id = ?", unpublished);
		long expired = file(3);
		jdbc.update("update ld_document set ld_stoppublishing = ? where ld_id = ?", daysAgo(1), expired);
		// Nor anyone's, as no list shows them
		long shortcut = file(2);
		jdbc.update("update ld_document set ld_docref = ? where ld_id = ?", first, shortcut);
		long unnumbered = file(1);
		jdbc.update("update ld_document set ld_customid = 'A-1' where ld_id = ?", unnumbered);
		save(rule(null, null));

		Found two = service.newest(search, bob, 2);
		assertEquals(List.of(third, second), idsOf(two));
		assertTrue(two.more());
		Found three = service.newest(search, bob, 3);
		assertEquals(List.of(third, second, first), idsOf(three));
		assertFalse(three.more());

		assertEquals(List.of(secret, third, second, first), idsOf(service.newest(search, alice, 10)));
		// An administrator sees what isn't published
		assertEquals(List.of(expired, unpublished, secret, third, second, first),
				idsOf(service.newest(search, admin, 10)));

		// Nothing in a search folder Bob can't read, or in a folder that isn't one
		assertEquals(new Found(List.of(), false), service.newest(documents, admin, 10));
		onlyLawyers(search);
		assertEquals(new Found(List.of(), false), service.newest(search, bob, 10));
	}

	@Test
	public void testNewestAsksADocumentsOwnAclBeforeItsFolders() throws Exception {
		Folder secured = fx.folder(documents, "Secured");
		onlyLawyers(secured);
		long granted = file(secured, 1);
		long denied = file(2);
		long open = file(3);
		long deniedToo = file(4);
		long closed = file(secured, 5);
		ownAcl(granted, true);
		ownAcl(denied, false);
		ownAcl(deniedToo, false);
		save(rule(null, null));

		assertEquals(new Listed(List.of(granted, open), false), listed(service.newest(search, bob, 10)));
		assertEquals(new Listed(List.of(granted), true), listed(service.newest(search, bob, 1)));
		// What comes after the limit is denied, so it isn't more
		assertEquals(new Listed(List.of(granted, open), false), listed(service.newest(search, bob, 2)));
		// The rows are the readers' alone, so for Alice the folders decide
		assertEquals(List.of(granted, denied, open, deniedToo, closed), idsOf(service.newest(search, alice, 10)));
	}

	@Test
	public void testNewestLeavesOutADocumentMovedOrDeletedSinceTheQuery() throws Exception {
		Folder secured = fx.folder(documents, "Secured");
		onlyLawyers(secured);
		long moved = file(1);
		long kept = file(2);
		long deleted = file(3);
		long movedToo = file(4);
		save(rule(null, null));
		LoadCounter counter = new LoadCounter();
		counter.beforeLoad = () -> {
			// Bob could read them where they were
			jdbc.update("update ld_document set ld_folderid = ? where ld_id in (?, ?)", secured.getId(), moved,
					movedToo);
			jdbc.update("update ld_document set ld_deleted = 1 where ld_id = ?", deleted);
		};

		// Nor do those after the limit count as more
		assertEquals(new Listed(List.of(kept), false), listed(counter.newest(search, bob, 1)));
	}

	@Test
	public void testNewestAtALimitWhereABatchEnds() throws Exception {
		files(500);
		save(rule(null, null));
		Found all = service.newest(search, alice, 500);
		assertEquals(500, all.documents().size());
		assertFalse(all.more());

		file(1);
		Found cut = service.newest(search, alice, 500);
		assertEquals(500, cut.documents().size());
		assertTrue(cut.more());
	}

	@Test
	public void testAWindowedRuleIsAsBefore() throws Exception {
		long inside = file(6);
		long outside = file(8);
		long latest = file(40);
		event(latest, CREATED, 2, bob);
		long unchanged = file(null);
		event(unchanged, DocumentEvent.VIEWED.toKey(), 0, alice);
		long unlinked = file(20);
		removedLink(unlinked);
		// Equals, the higher id first
		long low = file(null);
		long high = file(null);
		Timestamp same = daysAgo(4);
		event(low, CREATED, same, alice);
		event(high, CREATED, same, alice);

		assertEquals(List.of(latest, high, low, inside), evaluate(rule(7, null)));
		assertEquals(List.of(latest, high, low, inside, outside), evaluate(rule(9, null)));
		SearchFolderRule mine = new SearchFolderRule(0, 7, true, Kind.ALL, null, null, List.of());
		assertEquals(List.of(high, low, inside), evaluate(mine));
		assertEquals(List.of(latest), service.evaluate(search.getId(), bob));
		assertEquals(List.of(latest), idsOf(service.newest(search, bob, 10)));
	}

	/*
	 * Helpers
	 */

	/** What {@code newest} found, by the documents' ids */
	private record Listed(List<Long> ids, boolean more) {
	}

	private static Listed listed(Found found) {
		return new Listed(idsOf(found), found.more());
	}

	/** The service, noting how many documents each batch loads */
	private static final class LoadCounter extends SearchFolderService {

		private final List<Integer> loads = new ArrayList<>();

		/** Run after the rule's query, before each batch loads */
		private Runnable beforeLoad = () -> {
		};

		LoadCounter() {
			super(SearchFolderRuleDAO.get(), FilingRules.get(), MatterLocator.get(), Context.get(CacheEvictor.class),
					Context.get(DataSource.class));
		}

		@Override
		List<Document> load(List<Long> docIds) throws PersistenceException {
			beforeLoad.run();
			List<Document> loaded = super.load(docIds);
			loads.add(loaded.size());
			return loaded;
		}
	}

	private static List<Long> idsOf(Found found) {
		return found.documents().stream().map(Document::getId).toList();
	}

	private void assertNothing(String named, SearchFolderRule rule) throws Exception {
		try (LogCapture log = LogCapture.of(SearchFolderService.class)) {
			assertEquals(List.of(), evaluate(rule));
			assertEquals(log.lines().toString(), 1, log.lines().size());
			String line = log.lines().get(0);
			assertTrue(line, line.startsWith("WARN ") && line.contains("#" + search.getId()) && line.contains(named));
		}
		assertEquals(new Found(List.of(), false), service.newest(search, alice, 10));
	}

	private void save(SearchFolderRule rule) throws PersistenceException {
		SearchFolderRuleDAO.get().save(rule.withFolderId(search.getId()));
	}

	private List<Long> evaluate(SearchFolderRule rule) throws Exception {
		save(rule);
		return service.evaluate(search.getId(), alice);
	}

	/** @return what a rule of the conditions alone lists */
	private List<Long> list(RuleCondition... conditions) throws Exception {
		return evaluate(rule(null, null, conditions));
	}

	private static SearchFolderRule rule(Integer days, String docClass, RuleCondition... conditions) {
		return new SearchFolderRule(0, days, false, Kind.ALL, docClass, null, List.of(conditions));
	}

	private static RuleCondition ticks(PropertyColumn property, boolean none, String... values) {
		return new RuleCondition(property.name(), Set.of(values), none, null, null, null, null, null);
	}

	private static RuleCondition text(PropertyColumn property, String text) {
		return new RuleCondition(property.name(), null, false, text, null, null, null, null);
	}

	private static RuleCondition numbers(PropertyColumn property, String min, String max) {
		return new RuleCondition(property.name(), null, false, null, min == null ? null : new BigDecimal(min),
				max == null ? null : new BigDecimal(max), null, null);
	}

	private static RuleCondition days(PropertyColumn property, LocalDate from, LocalDate to) {
		return new RuleCondition(property.name(), null, false, null, null, null, from, to);
	}

	/** Adds a property of every Class */
	private PropertyColumn property(String label, PropertyKind kind, List<String> choices) throws Exception {
		String name = CustomProperties.get().add(label, kind, choices, null, admin).name();
		return PropertyScope.get().columnsFor("Invoice").stream().filter(c -> c.name().equals(name)).findFirst()
				.orElseThrow();
	}

	private long file(Integer changedDaysAgo) {
		return file(documents, changedDaysAgo);
	}

	/**
	 * @param changedDaysAgo when Alice created it; null for no history
	 * @return a new document in the folder
	 */
	private long file(Folder folder, Integer changedDaysAgo) {
		long id = copy(folder, 1);
		if (changedDaysAgo != null)
			event(id, CREATED, changedDaysAgo, alice);
		return id;
	}

	/** @return new documents in Documents, newest change first, each changed a minute before the one before it */
	private List<Long> files(int count) {
		long first = copy(documents, count);
		jdbc.update("""
				insert into ld_history (ld_id, ld_lastmodified, ld_creation, ld_recordversion, ld_deleted, ld_tenantid,
				                        ld_notified, ld_docid, ld_date, ld_userid, ld_username, ld_event)
				select ld_id, current_timestamp, current_timestamp, 1, 0, 1, 0, ld_id,
				       current_timestamp - (ld_id - ?) * interval '1 minute', 1, 'admin', ?
				  from ld_document where ld_id >= ?""", first, CREATED, first);
		List<Long> files = new ArrayList<>();
		for (int n = 0; n < count; n++)
			files.add(first + n);
		return files;
	}

	/** @return the first id of so many copies of the layout's document, without its properties */
	private long copy(Folder folder, int count) {
		long first = ids;
		ids += count;
		jdbc.update("""
				insert into ld_document
				select (jsonb_populate_record(d, jsonb_build_object('ld_id', n, 'ld_customid', cast(n as text),
				        'ld_filename', 'copy' || n || '.txt', 'ld_folderid', cast(? as bigint)))).*
				  from ld_document d cross join generate_series(cast(? as bigint), cast(? as bigint)) n
				 where d.ld_id = ?""", folder.getId(), first, ids - 1, doc.getId());
		return first;
	}

	private void edited(long docId, int daysAgo) {
		jdbc.update("update ld_document set ld_date = ? where ld_id = ?", daysAgo(daysAgo), docId);
	}

	private long event(long docId, String event, int daysAgo, User as) {
		return event(docId, event, daysAgo(daysAgo), as);
	}

	private long event(long docId, String event, Timestamp date, User as) {
		long id = ids++;
		jdbc.update("""
				insert into ld_history (ld_id, ld_lastmodified, ld_creation, ld_recordversion, ld_deleted, ld_tenantid,
				                        ld_notified, ld_docid, ld_date, ld_userid, ld_username, ld_event)
				values (?, current_timestamp, current_timestamp, 1, 0, 1, 0, ?, ?, ?, ?, ?)""", id, docId, date,
				as.getId(), as.getUsername(), event);
		return id;
	}

	/** Records a link removed now, which isn't a change */
	private void removedLink(long docId) {
		jdbc.update("insert into hd_link_removal (hd_historyid) values (?)",
				event(docId, DocumentEvent.CHANGED.toKey(), 0, alice));
	}

	private static Timestamp daysAgo(int days) {
		return Timestamp.from(Instant.now().minus(Duration.ofDays(days)));
	}

	/** Gives the folder an ACL of its own that only the lawyers are on */
	private void onlyLawyers(Folder folder) throws Exception {
		Folder current = reload(folder);
		current.setSecurityRef(null);
		current.getAccessControlList().clear();
		FolderAccessControlEntry entry = new FolderAccessControlEntry(lawyers.getId());
		entry.grantPermissions(Set.of(Permission.values()));
		current.addAccessControlEntry(entry);
		FolderHistory history = fx.folderHistory(admin);
		history.setEvent(FolderEvent.PERMISSION);
		folderDao.store(current, history);
	}

	/**
	 * Gives the document an ACL row of its own for the readers, Bob's group, with or without READ. Either grants
	 * print.
	 */
	private void ownAcl(long docId, boolean read) {
		List<String> others = List.of("write", "security", "immutable", "delete", "customid", "rename", "sign",
				"preview", "archive", "workflow", "download", "calendar", "subscription", "password", "move",
				"email", "automation", "readingreq", "revision");
		jdbc.update("insert into ld_document_acl (ld_docid, ld_groupid, ld_read, ld_print, ld_"
				+ String.join(", ld_", others) + ") select ?, ld_id, ?, 1" + ", 0".repeat(others.size())
				+ " from ld_group where ld_name = 'readers'",
				docId, read ? 1 : 0);
	}

	private void docClass(long docId, String docClass) {
		row(docId, HealdanConstants.ATTR_DOCCLASS, Attribute.Type.STRING, "ld_stringvalue", docClass);
	}

	private void date(long docId, PropertyColumn property, String instant) {
		value(docId, property, "ld_datevalue", Timestamp.from(Instant.parse(instant)));
	}

	private void value(long docId, PropertyColumn property, String column, Object value) {
		row(docId, property.name(), property.type(), column, value);
	}

	/** Sets one column of a property's row, adding the row if the document has none */
	private void row(long docId, String name, Attribute.Type type, String column, Object value) {
		jdbc.update("""
				insert into ld_document_ext (ld_docid, ld_name, ld_mandatory, ld_type, ld_editor, ld_position,
				                             ld_hidden, ld_readonly, ld_multiple)
				values (?, ?, 0, ?, 0, 0, 0, 0, 0) on conflict (ld_docid, ld_name) do nothing
				""", docId, name, type.ordinal());
		jdbc.update("update ld_document_ext set %s = ? where ld_docid = ? and ld_name = ?".formatted(column), value,
				docId, name);
	}
}
