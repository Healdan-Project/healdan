// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.searchfolder;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ThreadPoolExecutor;

import javax.sql.DataSource;

import org.apache.commons.io.FileUtils;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import com.logicaldoc.core.document.Document;
import com.logicaldoc.core.document.DocumentAccessControlEntry;
import com.logicaldoc.core.document.DocumentDAO;
import com.logicaldoc.core.document.DocumentEvent;
import com.logicaldoc.core.document.DocumentHistory;
import com.logicaldoc.core.document.DocumentHistoryDAO;
import com.logicaldoc.core.document.DocumentManager;
import com.logicaldoc.core.document.DocumentStatus;
import com.logicaldoc.core.document.FolderAccessControlEntry;
import com.logicaldoc.core.folder.Folder;
import com.logicaldoc.core.folder.FolderDAO;
import com.logicaldoc.core.folder.FolderEvent;
import com.logicaldoc.core.folder.FolderHistory;
import com.logicaldoc.core.metadata.AttributeOption;
import com.logicaldoc.core.metadata.AttributeOptionDAO;
import com.logicaldoc.core.metadata.AttributeSetDAO;
import com.logicaldoc.core.metadata.Template;
import com.logicaldoc.core.metadata.TemplateDAO;
import com.logicaldoc.core.searchengine.SearchEngine;
import com.logicaldoc.core.security.Permission;
import com.logicaldoc.core.security.Tenant;
import com.logicaldoc.core.security.user.Group;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.core.security.user.UserDAO;
import com.logicaldoc.core.store.FSStore;
import com.logicaldoc.core.store.Store;
import com.logicaldoc.core.threading.ThreadPools;
import com.logicaldoc.healdan.AbstractHealdanTestCase;
import com.logicaldoc.healdan.HealdanConstants;
import com.logicaldoc.healdan.HealdanRuleException;
import com.logicaldoc.healdan.admin.FieldRefusal;
import com.logicaldoc.healdan.admin.properties.CustomProperties;
import com.logicaldoc.healdan.matter.Client;
import com.logicaldoc.healdan.matter.Matter;
import com.logicaldoc.healdan.profile.ProfileSchema;
import com.logicaldoc.healdan.profile.PropertyKind;
import com.logicaldoc.healdan.profile.PropertyScope;
import com.logicaldoc.healdan.searchfolder.SearchFolderRule.Kind;
import com.logicaldoc.healdan.setting.HealdanSettings;
import com.logicaldoc.healdan.support.DbSnapshot;
import com.logicaldoc.healdan.support.HealdanFixtures;
import com.logicaldoc.healdan.util.LinkRemovals;
import com.logicaldoc.util.spring.Context;

/**
 * Spec \u00a75.4: a search folder lists the documents of its matter that changed
 * within its window, newest change first, that the viewer can read.
 * <p>
 * A lean layout, as each document costs over a second: a Store "Main" that
 * Alice (lawyers) may do anything in and Bob (readers) may only read, and in
 * it matter 998.1 with a top-level folder Documents and, as in the demo
 * template, a top-level search folder Recent Work (anyone's changes in the
 * last 30 days).
 */
public class SearchFolderServiceTest extends AbstractHealdanTestCase {

	private static final String PLACE = "A search folder can only be inside a matter or a workspace template.";

	private static final String TOP_LEVEL = "Only administrators can add, rename, move or delete a matter's top-level folders.";

	private static final String TEMPLATES = "Only administrators can change workspace templates.";

	private static final String FOLDER_IN_SEARCH_FOLDER = "Search folders can't hold folders.";

	private static final String NO_ADD = "You need the add permission on this folder to create a search folder in it.";

	private static final String NO_WRITE = "You need the write permission on this search folder to edit it.";

	private static final String NO_RENAME = "You need the rename permission on this search folder to rename it.";

	private static final String NO_SEARCH_FOLDER = "That search folder no longer exists.";

	private static final String BAD_DAYS = "A search folder's window must be at least 1 day.";

	private static final String ONLY_MINE_WITHOUT_DAYS = "Only changes by whoever opens it needs a window of days.";

	private static final String SUBCLASS_WITHOUT_CLASS = "A search folder can't filter by Subclass without a Class.";

	private static final String BAD_NAME = "A search folder name can't be empty or longer than 255 characters.";

	private static final String CANT_KEEP_NAME = "A search folder name can't contain characters Healdan can't keep.";

	private static final SearchFolderRule ANYONE_30 = rule(30, false, Kind.ALL, null, null);

	private final HealdanFixtures fx = new HealdanFixtures();

	private JdbcTemplate jdbc;

	private SearchFolderService service;

	private SearchFolderRuleDAO rules;

	private User admin;

	private Group lawyers;

	private Group readers;

	/** Every permission on the Store */
	private User alice;

	/** Read only on the Store */
	private User bob;

	private Folder store;

	private Client client;

	private Folder workspace;

	private Folder documents;

	/** Top level, anyone's changes in the last 30 days */
	private Folder recent;

	@Before
	public void createLayout() throws Exception {
		// Ids restart with each test's database, so files of earlier tests would be read unseen
		FileUtils.deleteDirectory(((FSStore) Store.get()).getRoot());

		jdbc = new JdbcTemplate(Context.get(DataSource.class));
		service = SearchFolderService.get();
		rules = SearchFolderRuleDAO.get();

		admin = fx.admin();
		lawyers = fx.group("lawyers");
		readers = fx.group("readers");
		alice = fx.user("alice", lawyers.getName());
		bob = fx.user("bob", readers.getName());

		store = fx.store("Main");
		fx.grant(store, lawyers, Permission.values());
		fx.grant(store, readers, Permission.READ);
		client = fx.client(998, "Healdan");
		Matter matter = fx.matter(client, 1, "Healdan Demo", store, "Documents");
		workspace = FolderDAO.get().findById(matter.getFolderId());
		documents = child(workspace, "Documents");
		recent = service.create(workspace.getId(), "Recent Work", ANYONE_30, admin);
	}

	@After
	@Override
	public void tearDown() throws IOException {
		try {
			awaitAsyncWork();
		} catch (Exception e) {
			// The database goes anyway
		}
		SearchEngine.get().unlock();
		SearchEngine.get().close();
		super.tearDown();
	}

	@Test
	public void testWindow() throws Exception {
		Folder week = service.create(documents.getId(), "This week", rule(7, false, Kind.ALL, null, null), alice);
		Document recentDoc = upload(documents, "recent.txt", alice);
		Document oldDoc = upload(documents, "old.txt", alice);
		changedDaysAgo(recentDoc, 6);
		changedDaysAgo(oldDoc, 8);
		assertEquals(List.of(recentDoc.getId()), service.evaluate(week.getId(), alice));

		// A window of 9 days reaches it
		service.update(week.getId(), "This week", rule(9, false, Kind.ALL, null, null), alice);
		assertEquals(List.of(recentDoc.getId(), oldDoc.getId()), service.evaluate(week.getId(), alice));
		service.update(week.getId(), "This week", rule(7, false, Kind.ALL, null, null), alice);

		// Locking isn't a change, though it moves CE's last modified date
		Date modified = reload(oldDoc).getLastModified();
		DocumentManager.get().lock(oldDoc.getId(), DocumentStatus.LOCKED, fx.documentHistory(alice));
		DocumentManager.get().unlock(oldDoc.getId(), fx.documentHistory(alice));
		awaitAsyncWork();
		assertTrue(reload(oldDoc).getLastModified().after(modified));
		assertEquals(List.of(recentDoc.getId()), service.evaluate(week.getId(), alice));

		// Renaming is
		rename(oldDoc, "renamed.txt", alice);
		assertEquals(List.of(oldDoc.getId(), recentDoc.getId()), service.evaluate(week.getId(), alice));
	}

	@Test
	public void testOnlyMine() throws Exception {
		Folder mine = service.create(workspace.getId(), "My Recent Work", rule(30, true, Kind.ALL, null, null),
				admin);
		Document alices = upload(documents, "alice.txt", alice);
		Document bobs = upload(documents, "bob.txt", bob);

		// One search folder, a list for each viewer
		assertEquals(List.of(alices.getId()), service.evaluate(mine.getId(), alice));
		assertEquals(List.of(bobs.getId()), service.evaluate(mine.getId(), bob));

		// Bob's change puts Alice's document on his list, and leaves hers as it was
		rename(alices, "alice-2.txt", bob);
		assertEquals(List.of(alices.getId(), bobs.getId()), service.evaluate(mine.getId(), bob));
		assertEquals(List.of(alices.getId()), service.evaluate(mine.getId(), alice));

		// Anyone's changes
		assertEquals(List.of(alices.getId(), bobs.getId()), service.evaluate(recent.getId(), alice));
	}

	@Test
	public void testARemovedLinkIsntAChange() throws Exception {
		Folder mine = service.create(workspace.getId(), "My Recent Work", rule(30, true, Kind.ALL, null, null),
				admin);
		Document unlinked = upload(documents, "unlinked.txt", alice);
		Document changed = upload(documents, "changed.txt", alice);
		changedDaysAgo(unlinked, 40);
		Document typed = upload(documents, "typed.txt", alice);
		changedDaysAgo(changed, 40);
		changedDaysAgo(typed, 40);
		// Bob removes a link of one, as LinkResource records it, and changes the other's properties
		recordChange(unlinked, bob, HealdanConstants.LINK_REMOVED + "# 13, other.txt", true);
		recordChange(changed, bob, "Edited the properties", false);
		// A change whose comment a person typed the same way isn't marked, and counts
		recordChange(typed, bob, HealdanConstants.LINK_REMOVED + "# 13, other.txt", false);

		assertEquals(List.of(typed.getId(), changed.getId()), service.evaluate(recent.getId(), alice));
		assertEquals(List.of(typed.getId(), changed.getId()), service.evaluate(mine.getId(), bob));
	}

	@Test
	public void testKind() throws Exception {
		Document memo = upload(documents, "memo.txt", alice);
		Document mail = upload(documents, "Reply.EML", alice);

		Folder all = service.create(documents.getId(), "All", rule(30, false, Kind.ALL, null, null), alice);
		Folder docsOnly = service.create(documents.getId(), "Documents only",
				rule(30, false, Kind.DOCUMENTS, null, null), alice);
		Folder emailsOnly = service.create(documents.getId(), "Emails only", rule(30, false, Kind.EMAILS, null, null),
				alice);

		assertEquals(List.of(mail.getId(), memo.getId()), service.evaluate(all.getId(), alice));
		assertEquals(List.of(memo.getId()), service.evaluate(docsOnly.getId(), alice));
		assertEquals(List.of(mail.getId()), service.evaluate(emailsOnly.getId(), alice));
	}

	@Test
	public void testClassAndSubclass() throws Exception {
		long setId = AttributeSetDAO.get().findByName(HealdanConstants.PROFILE_TEMPLATE, Tenant.DEFAULT_ID, true)
				.getId();
		AttributeOptionDAO options = AttributeOptionDAO.get();
		options.store(new AttributeOption(setId, HealdanConstants.ATTR_DOCCLASS, "Letters"));
		options.store(new AttributeOption(setId, HealdanConstants.ATTR_DOCSUBCLASS, "Sub1", "Letters"));
		options.store(new AttributeOption(setId, HealdanConstants.ATTR_DOCSUBCLASS, "Sub2", "Letters"));

		Document letter = createWith(documents, "letter.txt", alice,
				Map.of(HealdanConstants.ATTR_DOCCLASS, "Letters", HealdanConstants.ATTR_DOCSUBCLASS, "Sub1"));
		// The default Class, Docs
		Document plain = upload(documents, "plain.txt", alice);

		assertEquals(List.of(letter.getId()), evaluateWith(rule(30, false, Kind.ALL, "Letters", null)));
		assertEquals(List.of(letter.getId()), evaluateWith(rule(30, false, Kind.ALL, "Letters", "Sub1")));
		assertEquals(List.of(), evaluateWith(rule(30, false, Kind.ALL, "Letters", "Sub2")));
		assertEquals(List.of(plain.getId()), evaluateWith(rule(30, false, Kind.ALL, "Docs", null)));
		// Blank means no filter
		assertEquals(List.of(plain.getId(), letter.getId()), evaluateWith(rule(30, false, Kind.ALL, " ", "")));
	}

	@Test
	public void testClassStoredWithATrailingSpaceMatches() throws Exception {
		long setId = AttributeSetDAO.get().findByName(HealdanConstants.PROFILE_TEMPLATE, Tenant.DEFAULT_ID, true)
				.getId();
		AttributeOptionDAO.get().store(new AttributeOption(setId, HealdanConstants.ATTR_DOCCLASS, "Letters"));
		Document letter = createWith(documents, "letter.txt", alice, Map.of(HealdanConstants.ATTR_DOCCLASS, "Letters"));
		// As a value can come from before Healdan, or through the Classic Interface: PostgreSQL compares the space
		jdbc.update("update ld_document_ext set ld_stringvalue = ? where ld_docid = ? and ld_name = ?", "Letters ",
				letter.getId(), HealdanConstants.ATTR_DOCCLASS);

		// The stored value is compared without the spaces at its ends, as the rule's is stripped when it's saved
		assertEquals(List.of(letter.getId()), evaluateWith(rule(30, false, Kind.ALL, "Letters", null)));
	}

	@Test
	public void testExcludesOtherMattersAndDeleted() throws Exception {
		Matter other = fx.matter(client, 2, "Other", store, "Documents");
		Folder otherWorkspace = FolderDAO.get().findById(other.getFolderId());
		Folder otherRecent = service.create(otherWorkspace.getId(), "Recent Work", ANYONE_30, admin);

		Document kept = upload(documents, "kept.txt", alice);
		Document deleted = upload(documents, "deleted.txt", alice);
		Document moved = upload(documents, "moved.txt", alice);
		DocumentDAO.get().delete(deleted.getId(), fx.documentHistory(alice));
		DocumentManager.get().moveToFolder(reload(moved), child(otherWorkspace, "Documents"),
				fx.documentHistory(alice));
		awaitAsyncWork();

		// Each lists its own matter's documents, where they are now
		assertEquals(List.of(kept.getId()), service.evaluate(recent.getId(), alice));
		assertEquals(List.of(moved.getId()), service.evaluate(otherRecent.getId(), alice));

		// Nothing for what isn't a live search folder
		assertEquals(List.of(), service.evaluate(documents.getId(), alice));
		assertEquals(List.of(), service.evaluate(987654L, alice));
		FolderDAO.get().delete(otherRecent.getId(), fx.folderHistory(admin));
		assertEquals(List.of(), service.evaluate(otherRecent.getId(), alice));
	}

	@Test
	public void testPermissionFilter() throws Exception {
		Folder secured = securedFolder();
		Document open = upload(documents, "open.txt", alice);
		Document secret = upload(secured, "secret.txt", alice);

		assertEquals(List.of(secret.getId(), open.getId()), service.evaluate(recent.getId(), alice));
		assertEquals(List.of(open.getId()), service.evaluate(recent.getId(), bob));

		// The scope is the whole matter, wherever the search folder is; Bob can't read this one at all
		Folder inSecured = service.create(secured.getId(), "Recent", ANYONE_30, alice);
		assertEquals(List.of(secret.getId(), open.getId()), service.evaluate(inSecured.getId(), alice));
		assertEquals(List.of(), service.evaluate(inSecured.getId(), bob));
	}

	@Test
	public void testDocumentOnlyGrantAppears() throws Exception {
		Document minutes = upload(securedFolder(), "minutes.txt", alice);
		assertEquals(List.of(), service.evaluate(recent.getId(), bob));

		Document stored = DocumentDAO.get().findById(minutes.getId(), true);
		DocumentAccessControlEntry ace = new DocumentAccessControlEntry(readers.getId());
		ace.grantPermissions(Set.of(Permission.READ, Permission.DOWNLOAD));
		stored.getAccessControlList().add(ace);
		DocumentHistory history = fx.documentHistory(admin);
		history.setEvent(DocumentEvent.PERMISSION);
		DocumentDAO.get().store(stored, history);
		awaitAsyncWork();

		assertEquals(List.of(minutes.getId()), service.evaluate(recent.getId(), bob));
	}

	@Test
	public void testNewestFirst() throws Exception {
		Document first = upload(documents, "first.txt", alice);
		Document second = upload(documents, "second.txt", alice);
		changedDaysAgo(first, 3);
		changedDaysAgo(second, 2);
		assertEquals(List.of(second.getId(), first.getId()), service.evaluate(recent.getId(), alice));

		// By its latest change: created three days ago, renamed now
		rename(first, "first-2.txt", alice);
		assertEquals(List.of(first.getId(), second.getId()), service.evaluate(recent.getId(), alice));
	}

	@Test
	public void testCopiedFromTemplateKeepsRule() throws Exception {
		// A rule names words the lists offer
		offerLetters();
		Folder template = fx.storeTemplate(store);
		SearchFolderRule custom = rule(14, true, Kind.EMAILS, "Letters", "Sub1");
		Folder inTemplate = service.create(template.getId(), "My letters", custom, admin);
		assertEquals(Optional.of(custom.withFolderId(inTemplate.getId())), rules.find(inTemplate.getId()));

		Matter second = fx.matter(client, 2, "Second", store);
		Folder copy = child(FolderDAO.get().findById(second.getFolderId()), "My letters");
		assertEquals(HealdanConstants.FOLDER_TYPE_SEARCH, copy.getType());
		assertEquals(Optional.of(custom.withFolderId(copy.getId())), rules.find(copy.getId()));

		// A template's search folder isn't in a matter, so it lists nothing
		assertEquals(List.of(), service.evaluate(inTemplate.getId(), admin));

		// The copy is the matter's own
		service.update(inTemplate.getId(), "My letters", ANYONE_30, admin);
		assertEquals(Optional.of(custom.withFolderId(copy.getId())), rules.find(copy.getId()));
	}

	@Test
	public void testCannotCreateOutsideMatterOrTemplates() throws Exception {
		Folder defaultWorkspace = FolderDAO.get().findDefaultWorkspace(Tenant.DEFAULT_ID);
		Folder loose = fx.folder(defaultWorkspace, "Loose");
		Folder templates = FolderDAO.get().findById(HealdanSettings.get().templatesStoreId());
		Folder template = fx.storeTemplate(store);

		assertRefused(PLACE, () -> create(loose, admin));
		assertRefused(PLACE, () -> create(defaultWorkspace, admin));
		assertRefused(PLACE, () -> create(FolderDAO.get().findRoot(Tenant.DEFAULT_ID), admin));
		assertRefused(PLACE, () -> create(store, admin));
		// Directly in the Templates Store it would be a template
		assertRefused(PLACE, () -> create(templates, admin));
		assertRefused(FOLDER_IN_SEARCH_FOLDER, () -> create(recent, admin));
		assertRefused(TEMPLATES, () -> create(template, alice));
		assertRefused(NO_ADD, () -> create(documents, bob));

		Folder inTemplate = create(template, admin);
		Folder inMatter = create(documents, alice);
		assertEquals(HealdanConstants.FOLDER_TYPE_SEARCH, reload(inTemplate).getType());
		assertEquals(HealdanConstants.FOLDER_TYPE_SEARCH, reload(inMatter).getType());
		assertEquals(Optional.of(ANYONE_30.withFolderId(inMatter.getId())), rules.find(inMatter.getId()));
	}

	@Test
	public void testTopLevelNeedsAdmin() throws Exception {
		assertRefused(TOP_LEVEL, () -> service.create(workspace.getId(), "Mine", ANYONE_30, alice));

		// Below the top level CE's permissions decide
		create(documents, alice);

		// Renaming a top-level search folder is for admins too, but changing its rule isn't
		assertRefused(TOP_LEVEL, () -> service.update(recent.getId(), "Renamed", ANYONE_30, alice));
		service.update(recent.getId(), "Recent Work", rule(7, false, Kind.ALL, null, null), alice);
		assertEquals(Integer.valueOf(7), rules.find(recent.getId()).get().days());
		service.update(recent.getId(), "Renamed", ANYONE_30, admin);
		assertEquals("Renamed", reload(recent).getName());
	}

	@Test
	public void testTemplateRuleNeedsAdmin() throws Exception {
		Folder inTemplate = service.create(fx.storeTemplate(store).getId(), "Search", ANYONE_30, admin);
		// Alice may write there, as the template grants what the Store grants
		assertTrue(FolderDAO.get().isWriteAllowed(inTemplate.getId(), alice.getId()));

		// Every new matter copies the rule
		assertRefused(TEMPLATES,
				() -> service.update(inTemplate.getId(), "Search", rule(7, false, Kind.ALL, null, null), alice));
		service.update(inTemplate.getId(), "Search", rule(7, false, Kind.ALL, null, null), admin);
		assertEquals(Integer.valueOf(7), rules.find(inTemplate.getId()).get().days());
	}

	@Test
	public void testUpdateChangesOnlyNameAndRule() throws Exception {
		// A rule names words the lists offer
		offerLetters();
		assertRefused(BAD_DAYS, () -> service.create(documents.getId(), "Bad", rule(0, false, Kind.ALL, null, null),
				alice));
		assertRefused(SUBCLASS_WITHOUT_CLASS, () -> service.create(documents.getId(), "Bad",
				rule(30, false, Kind.ALL, null, "Sub1"), alice));
		assertRefused(BAD_NAME, () -> service.create(documents.getId(), " ", ANYONE_30, alice));
		// PostgreSQL stores no NUL, and a lone surrogate isn't a character (PostgreSQL spec section 7.5)
		assertRefused(CANT_KEEP_NAME, () -> service.create(documents.getId(), "Rec\u0000ent", ANYONE_30, alice));
		assertRefused(CANT_KEEP_NAME, () -> service.create(documents.getId(), "Recent \ud83d", ANYONE_30, alice));
		// An emoji is kept
		assertEquals("Recent \ud83d\udd0d",
				reload(service.create(documents.getId(), "Recent \ud83d\udd0d", ANYONE_30, alice)).getName());

		Folder search = create(documents, alice);
		assertRefused(BAD_NAME, () -> service.update(search.getId(), null, ANYONE_30, alice));
		assertRefused(BAD_DAYS,
				() -> service.update(search.getId(), "Search", rule(-1, false, Kind.ALL, null, null), alice));
		assertRefused(SUBCLASS_WITHOUT_CLASS,
				() -> service.update(search.getId(), "Search", rule(30, false, Kind.ALL, " ", "Sub1"), alice));
		assertRefused(NO_SEARCH_FOLDER, () -> service.update(documents.getId(), "Documents", ANYONE_30, admin));
		assertRefused(NO_WRITE, () -> service.update(search.getId(), "Search", ANYONE_30, bob));
		// Without write permission, a user isn't told whether an ordinary folder is a search folder
		assertRefused(NO_WRITE, () -> service.update(documents.getId(), "Documents", ANYONE_30, bob));

		// The folder id in the rule given is ignored
		Folder before = reload(search);
		service.update(search.getId(), "Renamed",
				new SearchFolderRule(987654L, 14, true, Kind.EMAILS, "Letters", null, List.of()), alice);
		Folder after = reload(search);
		assertEquals("Renamed", after.getName());
		assertEquals(before.getSecurityRef(), after.getSecurityRef());
		assertEquals(HealdanConstants.FOLDER_TYPE_SEARCH, after.getType());
		assertEquals(Optional.of(new SearchFolderRule(search.getId(), 14, true, Kind.EMAILS, "Letters", null, List.of())),
				rules.find(search.getId()));
		assertEquals(Optional.empty(), rules.find(987654L));

		// Write to change the rule; rename as well to change the name
		Folder narrowed = fx.folder(documents, "Narrowed");
		setAcl(narrowed, lawyers, Permission.READ, Permission.WRITE, Permission.ADD);
		Folder limited = create(narrowed, alice);
		service.update(limited.getId(), "Search", rule(7, false, Kind.ALL, null, null), alice);
		assertEquals(Integer.valueOf(7), rules.find(limited.getId()).get().days());
		assertRefused(NO_RENAME, () -> service.update(limited.getId(), "Other", ANYONE_30, alice));
	}

	@Test
	public void testARuleKeepsItsConditionsAsChecked() throws Exception {
		String status = property("Status", PropertyKind.LIST, "Open", "Closed");
		String approver = property("Approver", PropertyKind.PERSON);
		String paid = property("Paid", PropertyKind.YES_NO);
		String reference = property("Reference", PropertyKind.TEXT);
		String amount = property("Amount", PropertyKind.NUMBER);
		String due = property("Due", PropertyKind.DATE);
		String closed = property("Closed On", PropertyKind.DATE);
		LocalDate day = LocalDate.of(2026, 3, 1);
		String longest = "\ud83d\udd0d".repeat(200);

		// Text is trimmed, a number is kept plain, and a range may start where it ends
		Folder search = service.create(documents.getId(), "Search", rule(null, null,
				ticks(status, true, " Open "), ticks(approver, false, "bob "), ticks(paid, false, "yes", "no"),
				text(reference, " " + longest + " "), numbers(amount, "100.50", "100.5"),
				days(due, day, day), ticks(closed, true)), alice);

		assertEquals(rule(null, null, ticks(status, true, "Open"), ticks(approver, false, "bob"),
				ticks(paid, false, "yes", "no"), text(reference, longest), numbers(amount, "100.5", "100.5"),
				days(due, day, day), ticks(closed, true)).withFolderId(search.getId()),
				rules.find(search.getId()).orElseThrow());
		// Ten conditions, the most
		List<RuleCondition> ten = new ArrayList<>();
		for (int i = 1; i <= 10; i++)
			ten.add(ticks(property("Flag " + i, PropertyKind.YES_NO), true));
		service.update(search.getId(), "Search", rule(null, null, ten.toArray(new RuleCondition[0])), alice);
		assertEquals(10, rules.find(search.getId()).orElseThrow().conditions().size());

		ten.add(ticks(paid, true));
		assertFields(rule(null, null, ten.toArray(new RuleCondition[0])), "rule.conditions[10]:invalid");
	}

	@Test
	public void testAnUnofferedPropertyIsRefused() throws Exception {
		offerLetters();
		String reference = property("Reference", PropertyKind.TEXT);
		PropertyScope.get().set(reference, List.of("Letters"));

		assertFields(rule(null, null, text(reference, "north")), "rule.conditions[0].property:not-an-option");
		assertFields(rule(null, "Docs", text(reference, "north")), "rule.conditions[0].property:not-an-option");
		assertFields(rule(null, "Letters", text(reference, "north"), text("nosuch", "x"),
				text(HealdanConstants.ATTR_MATTER, "x")), "rule.conditions[1].property:not-an-option",
				"rule.conditions[2].property:not-an-option");
		assertRefused("Reference isn't a property of Class Docs. Choose another.", () -> service
				.create(documents.getId(), "Bad", rule(null, "Docs", text(reference, "north")), alice));
		service.create(documents.getId(), "Search", rule(null, "Letters", text(reference, "north")), alice);
		// One that's gone has no label to name it by, and no Class would bring it back
		for (String docClass : new String[] { null, "Letters" })
			assertRefused("This condition is on a property that no longer exists. Remove the condition.", () -> service
					.create(documents.getId(), "Bad", rule(null, docClass, text("nosuch", "x")), alice));
		// A Class no list offers is refused as before, whatever the conditions
		assertRefused("Class Nosuch isn't in the Class list any more. Choose another.", () -> service
				.create(documents.getId(), "Bad", rule(null, "Nosuch", text(reference, "north")), alice));
	}

	/** Hidden in the profile, it's in no rule's reach, so neither a Kind nor a Class is the way out */
	@Test
	public void testAHiddenBuiltInPropertyIsRefusedWithoutBlamingTheKind() throws Exception {
		Template template = ProfileSchema.get().template();
		template.getAttribute("emailsubject").setHidden(true);
		TemplateDAO.get().store(template);

		for (Kind kind : Kind.values())
			assertRefused("Subject can't be in a rule's conditions. Remove the condition.", () -> service
					.create(documents.getId(), "Bad", new SearchFolderRule(0L, null, false, kind, null, null,
							List.of(text("emailsubject", "x"))), alice));
	}

	/** The built-in property conditions design, section 5 */
	@Test
	public void testABuiltInConditionSavesWithAnyClass() throws Exception {
		offerLetters();
		RuleCondition[] conditions = { ticks("author", false, "bob"), text("comments", "urgent"),
				text("emailsubject", "Matter Intake:"), ticks("emailcc", true),
				days("emailsent", LocalDate.of(2026, 3, 1), null) };
		for (String docClass : new String[] { null, "Letters" }) {
			SearchFolderRule rule = rule(null, docClass, conditions);
			Folder search = service.create(documents.getId(), "Search " + docClass, rule, alice);
			assertEquals(rule.withFolderId(search.getId()), rules.find(search.getId()).orElseThrow());
		}

		// A new matter's copy keeps them
		Folder template = fx.storeTemplate(store);
		service.create(template.getId(), "Intake", rule(null, null, conditions), admin);
		Folder copy = child(FolderDAO.get().findById(fx.matter(client, 2, "Second", store).getFolderId()), "Intake");
		assertEquals(rule(null, null, conditions).withFolderId(copy.getId()), rules.find(copy.getId()).orElseThrow());
	}

	@Test
	public void testAnEmailConditionIsRefusedWithDocumentsNotEmails() throws Exception {
		SearchFolderRule emails = new SearchFolderRule(0L, null, false, Kind.EMAILS, null, null,
				List.of(ticks("author", true), text("emailsubject", "x")));
		service.create(documents.getId(), "Emails", emails, alice);
		SearchFolderRule rule = new SearchFolderRule(0L, null, false, Kind.DOCUMENTS, null, null, emails.conditions());

		assertFields(rule, "rule.conditions[1].property:not-an-option");
		assertRefused("Subject is a property of emails only. Choose another Kind, or remove the condition.",
				() -> service.create(documents.getId(), "Bad", rule, alice));
	}

	@Test
	public void testOtherBuiltInPropertiesAreRefused() throws Exception {
		for (String name : List.of("client", "matter", "docclass", "docsubclass", "emailmessageid")) {
			String label = ProfileSchema.get().template().getAttribute(name).getLabel();
			assertRefused(label + " can't be in a rule's conditions. Remove the condition.", () -> service
					.create(documents.getId(), "Bad", rule(null, null, text(name, "x")), alice));
		}
	}

	/** The form can change the Class and keep a condition only the old one offers */
	@Test
	public void testAConditionTheNewClassDoesntOfferIsRefused() throws Exception {
		offerLetters();
		String paid = property("Paid", PropertyKind.YES_NO);
		String reference = property("Reference", PropertyKind.TEXT);
		PropertyScope.get().set(reference, List.of("Letters"));
		RuleCondition[] conditions = { ticks(paid, true), text(reference, "north") };
		SearchFolderRule stored = rule(null, "Letters", conditions);
		Folder search = service.create(documents.getId(), "Search", stored, alice);

		for (String docClass : new String[] { "Docs", null }) {
			FieldRefusal refused = assertThrows(FieldRefusal.class,
					() -> service.update(search.getId(), "Search", rule(null, docClass, conditions), alice));
			assertEquals(List.of("rule.conditions[1].property:not-an-option"),
					refused.fields().stream().map(f -> f.name() + ":" + f.code()).toList());
		}
		assertEquals(stored.withFolderId(search.getId()), rules.find(search.getId()).orElseThrow());
		service.update(search.getId(), "Search", rule(null, "Docs", ticks(paid, true)), alice);
	}

	@Test
	public void testAPropertyNamedTwiceIsRefused() throws Exception {
		String reference = property("Reference", PropertyKind.TEXT);
		assertFields(rule(null, null, text(reference, "north"), text(reference, "south")),
				"rule.conditions[1].property:invalid");
	}

	@Test
	public void testAWrongFormForTheKindIsRefused() throws Exception {
		String status = property("Status", PropertyKind.LIST, "Open", "Closed");
		String paid = property("Paid", PropertyKind.YES_NO);
		String reference = property("Reference", PropertyKind.TEXT);
		String amount = property("Amount", PropertyKind.NUMBER);
		String due = property("Due", PropertyKind.DATE);
		LocalDate day = LocalDate.of(2026, 3, 1);

		assertFields(rule(null, null, text(status, "Open"), ticks(reference, false, "north"),
				days(amount, day, null), numbers(due, null, "5"), ticks(paid, false, "maybe")),
				"rule.conditions[0].text:invalid", "rule.conditions[1].values:invalid",
				"rule.conditions[2].from:invalid", "rule.conditions[3].max:invalid",
				"rule.conditions[4].values:invalid");
		// No value goes alone for a Text, a Number and a Date
		assertFields(rule(null, null, new RuleCondition(reference, null, true, "north", null, null, null, null),
				new RuleCondition(amount, null, true, null, BigDecimal.ONE, null, null, null),
				new RuleCondition(due, null, true, null, null, null, null, day)),
				"rule.conditions[0].none:invalid", "rule.conditions[1].none:invalid",
				"rule.conditions[2].none:invalid");
	}

	@Test
	public void testAnEmptyConditionIsRefused() throws Exception {
		String status = property("Status", PropertyKind.LIST, "Open");
		String reference = property("Reference", PropertyKind.TEXT);
		assertFields(rule(null, null, ticks(status, false), text(reference, " \t")),
				"rule.conditions[0]:required", "rule.conditions[1]:required");
	}

	@Test
	public void testTheLimitsOfAConditionsValuesAreRefused() throws Exception {
		String reference = property("Reference", PropertyKind.TEXT);
		String amount = property("Amount", PropertyKind.NUMBER);
		String due = property("Due", PropertyKind.DATE);

		assertFields(rule(null, null, text(reference, "x".repeat(201))), "rule.conditions[0].text:too-long");
		assertFields(rule(null, null, text(reference, "a\u0000b")), "rule.conditions[0].text:invalid");
		// 30 characters at most as written plainly, whatever its exponent
		service.create(documents.getId(), "Search", rule(null, null, numbers(amount, "-" + "9".repeat(29), null)),
				alice);
		assertFields(rule(null, null, numbers(amount, "9".repeat(31), "1E+999999999")),
				"rule.conditions[0].min:invalid", "rule.conditions[0].max:invalid");
		// As it can be typed, with no zero before the point, nor a plus sign
		String digits = "1".repeat(28);
		Folder longest = service.create(documents.getId(), "Longest",
				rule(null, null, numbers(amount, "-." + digits, "." + digits + "1")), alice);
		RuleCondition kept = rules.find(longest.getId()).orElseThrow().conditions().get(0);
		assertEquals(new BigDecimal("-0." + digits), kept.min());
		assertEquals(new BigDecimal("0." + digits + "1"), kept.max());
		service.create(documents.getId(), "Signed", rule(null, null, numbers(amount, "+" + "9".repeat(30), null)),
				alice);
		assertFields(rule(null, null, numbers(amount, "-." + digits + "1", "." + digits + "11")),
				"rule.conditions[0].min:invalid", "rule.conditions[0].max:invalid");
		assertFields(rule(null, null, days(due, LocalDate.of(0, 1, 1), LocalDate.of(10000, 1, 1))),
				"rule.conditions[0].from:out-of-range", "rule.conditions[0].to:out-of-range");
	}

	@Test
	public void testAReversedRangeIsRefused() throws Exception {
		String amount = property("Amount", PropertyKind.NUMBER);
		String due = property("Due", PropertyKind.DATE);
		assertFields(rule(null, null, numbers(amount, "5", "4.99"),
				days(due, LocalDate.of(2026, 3, 2), LocalDate.of(2026, 3, 1))), "rule.conditions[0].max:invalid",
				"rule.conditions[1].to:invalid");
	}

	@Test
	public void testAListValueThePropertyLacksIsRefused() throws Exception {
		String status = property("Status", PropertyKind.LIST, "Open", "Closed");
		String office = property("Office", PropertyKind.LIST, "North");
		assertFields(rule(null, null, ticks(status, true, "Open", "Lost"), ticks(office, false, "Open")),
				"rule.conditions[0].values:not-an-option", "rule.conditions[1].values:not-an-option");
	}

	@Test
	public void testABlankValueIsRefusedAsEmpty() throws Exception {
		String status = property("Status", PropertyKind.LIST, "Open", "Closed");
		String approver = property("Approver", PropertyKind.PERSON);
		RuleCondition missing = new RuleCondition(approver, Collections.singleton(null), false, null, null, null, null,
				null);
		assertFields(rule(null, null, ticks(status, false, "Open", " \t"), ticks(approver, true, "")),
				"rule.conditions[0].values:required", "rule.conditions[1].values:required");
		assertFields(rule(null, null, missing), "rule.conditions[0].values:required");
		assertRefused("A value chosen for Status is empty. Choose another, or remove it.", () -> service
				.create(documents.getId(), "Bad", rule(null, null, ticks(status, false, "")), alice));
		assertRefused("A value chosen for Approver is empty. Choose another, or remove it.",
				() -> service.create(documents.getId(), "Bad", rule(null, null, missing), alice));
	}

	@Test
	public void testAPersonWhoDoesntExistIsRefusedUnlessStored() throws Exception {
		String approver = property("Approver", PropertyKind.PERSON);
		String author = property("Second Approver", PropertyKind.PERSON);
		assertFields(rule(null, null, ticks(approver, false, "nobody")), "rule.conditions[0].values:not-an-option");
		User carol = fx.user("carol", lawyers.getName());
		Folder search = service.create(documents.getId(), "Search",
				rule(null, null, ticks(approver, false, "carol")), alice);
		UserDAO.get().delete(carol.getId());

		// Kept as it is, with someone else, though nobody can choose them now
		SearchFolderRule kept = rule(30, null, ticks(approver, false, "carol", "bob"));
		service.update(search.getId(), "Search", kept, alice);
		assertEquals(kept.withFolderId(search.getId()), rules.find(search.getId()).orElseThrow());
		assertFields(kept, "rule.conditions[0].values:not-an-option");
		// Stored for one property isn't stored for another
		FieldRefusal refused = assertThrows(FieldRefusal.class, () -> service.update(search.getId(), "Search",
				rule(30, null, ticks(author, false, "carol")), alice));
		assertEquals("rule.conditions[0].values", refused.fields().get(0).name());
	}

	@Test
	public void testOnlyMineNeedsAWindow() throws Exception {
		SearchFolderRule mine = new SearchFolderRule(0L, null, true, Kind.ALL, null, null, List.of());
		assertRefused(ONLY_MINE_WITHOUT_DAYS, () -> service.create(documents.getId(), "Mine", mine, alice));
		assertRefused(ONLY_MINE_WITHOUT_DAYS, () -> service.update(recent.getId(), "Recent Work", mine, alice));
	}

	/*
	 * Helpers
	 */

	/** Adds a property of every Class, and gives its internal name */
	private String property(String label, PropertyKind kind, String... choices) throws Exception {
		return CustomProperties.get().add(label, kind, List.of(choices), null, admin).name();
	}

	private static SearchFolderRule rule(Integer days, String docClass, RuleCondition... conditions) {
		return new SearchFolderRule(0L, days, false, Kind.ALL, docClass, null, List.of(conditions));
	}

	private static RuleCondition ticks(String property, boolean none, String... values) {
		return new RuleCondition(property, Set.of(values), none, null, null, null, null, null);
	}

	private static RuleCondition text(String property, String text) {
		return new RuleCondition(property, null, false, text, null, null, null, null);
	}

	private static RuleCondition numbers(String property, String min, String max) {
		return new RuleCondition(property, null, false, null, min == null ? null : new BigDecimal(min),
				max == null ? null : new BigDecimal(max), null, null);
	}

	private static RuleCondition days(String property, LocalDate from, LocalDate to) {
		return new RuleCondition(property, null, false, null, null, null, from, to);
	}

	/** A new search folder with the rule is refused on exactly these fields, each with its code */
	private void assertFields(SearchFolderRule rule, String... fields) throws Exception {
		awaitAsyncWork();
		DbSnapshot before = fx.snapshot();
		FieldRefusal refused = assertThrows(FieldRefusal.class,
				() -> service.create(documents.getId(), "Refused", rule, alice));
		assertEquals(List.of(fields), refused.fields().stream().map(f -> f.name() + ":" + f.code()).toList());
		before.assertUnchanged();
	}

	private static SearchFolderRule rule(int days, boolean onlyMine, Kind kind, String docClass, String docSubclass) {
		return new SearchFolderRule(0L, days, onlyMine, kind, docClass, docSubclass, List.of());
	}

	/**
	 * @return a new search folder named "Search" in the parent, anyone's
	 *         changes in the last 30 days
	 */
	private Folder create(Folder parent, User as) throws Exception {
		return service.create(parent.getId(), "Search", ANYONE_30, as);
	}

	/**
	 * @return what a new search folder with the rule in Documents lists for
	 *         Alice
	 */
	private List<Long> evaluateWith(SearchFolderRule rule) throws Exception {
		return service.evaluate(service.create(documents.getId(), "Search", rule, alice).getId(), alice);
	}

	/**
	 * @return a top-level folder only the lawyers can use
	 */
	private Folder securedFolder() throws Exception {
		Folder secured = fx.folder(workspace, "Secured");
		setAcl(secured, lawyers, Permission.values());
		return secured;
	}

	/**
	 * Gives the folder an ACL of its own granting the group exactly these
	 * permissions, as CE's Security tab does
	 */
	private void setAcl(Folder folder, Group group, Permission... permissions) throws Exception {
		Folder current = reload(folder);
		current.setSecurityRef(null);
		current.getAccessControlList().clear();
		FolderAccessControlEntry entry = new FolderAccessControlEntry(group.getId());
		entry.grantPermissions(Set.of(permissions));
		current.addAccessControlEntry(entry);
		FolderHistory history = fx.folderHistory(admin);
		history.setEvent(FolderEvent.PERMISSION);
		FolderDAO.get().store(current, history);
	}

	/**
	 * Dates every history entry of the document so many days back, as if all
	 * its changes were made then
	 */
	private void changedDaysAgo(Document document, int days) {
		jdbc.update("update ld_history set ld_date = ? where ld_docid = ?",
				Timestamp.from(Instant.now().minus(Duration.ofDays(days))), document.getId());
	}

	/**
	 * Records an {@code event.changed} entry with the comment on the document,
	 * without storing the document; marked as a removed link, as
	 * {@code LinkResource} records one, or not, as a typed comment is
	 */
	private static void recordChange(Document document, User as, String comment, boolean marked)
			throws Exception {
		DocumentHistory history = new DocumentHistory();
		history.setDocument(reload(document));
		history.setUser(as);
		history.setEvent(DocumentEvent.CHANGED);
		history.setComment(comment);
		history.setNotifyEvent(false);
		if (marked)
			LinkRemovals.record(history);
		else
			DocumentHistoryDAO.get().store(history);
	}

	private Document upload(Folder folder, String fileName, User as) throws Exception {
		Document document = fx.upload(folder, fileName, "Healdan search folders", as);
		awaitAsyncWork();
		return document;
	}

	private Document createWith(Folder folder, String fileName, User as, Map<String, Object> values)
			throws Exception {
		Document vo = new Document();
		vo.setFileName(fileName);
		vo.setFolder(folder);
		vo.setTenantId(Tenant.DEFAULT_ID);
		vo.setLanguage("en");
		values.forEach(vo::setValue);
		Document created = DocumentManager.get().create(
				new ByteArrayInputStream("Healdan search folders".getBytes(StandardCharsets.UTF_8)), vo,
				fx.documentHistory(as)).getDocument();
		awaitAsyncWork();
		return created;
	}

	private void rename(Document document, String name, User as) throws Exception {
		DocumentManager.get().rename(document.getId(), name, fx.documentHistory(as));
		awaitAsyncWork();
	}

	private Folder child(Folder parent, String name) throws Exception {
		return FolderDAO.get().findByName(parent, name, Tenant.DEFAULT_ID, true).get(0);
	}

	private static Folder reload(Folder folder) throws Exception {
		return FolderDAO.get().findById(folder.getId(), true);
	}

	private static Document reload(Document document) throws Exception {
		return DocumentDAO.get().findById(document.getId(), true);
	}

	/**
	 * Runs an operation a rule must refuse, and proves that it was refused by
	 * that rule and left the database as it was
	 */
	private void assertRefused(String message, Route route) throws Exception {
		awaitAsyncWork();
		DbSnapshot before = fx.snapshot();
		try {
			route.run();
			fail("Not refused, expected: " + message);
		} catch (Exception e) {
			HealdanRuleException rule = null;
			for (Throwable t = e; t != null && rule == null; t = t.getCause())
				if (t instanceof HealdanRuleException found)
					rule = found;
			assertNotNull("Refused, but not by a Healdan rule: " + e, rule);
			assertEquals(message, rule.getMessage());
		}
		before.assertUnchanged();
	}

	@FunctionalInterface
	private interface Route {
		void run() throws Exception;
	}

	/**
	 * Waits for the versions CE saves in the background
	 */
	private static void awaitAsyncWork() throws Exception {
		ThreadPoolExecutor pool = ThreadPools.get().getPool("VersionSave");
		long deadline = System.currentTimeMillis() + 20000L;
		while (!pool.getQueue().isEmpty() || pool.getActiveCount() > 0) {
			if (System.currentTimeMillis() > deadline)
				fail("Background version saves didn't finish");
			Thread.sleep(50L);
		}
	}

	/** Puts Letters, with its Subclasses Sub1 and Sub2, in the lists */
	private static void offerLetters() throws Exception {
		long setId = AttributeSetDAO.get().findByName(HealdanConstants.PROFILE_TEMPLATE, Tenant.DEFAULT_ID, true)
				.getId();
		AttributeOptionDAO options = AttributeOptionDAO.get();
		options.store(new AttributeOption(setId, HealdanConstants.ATTR_DOCCLASS, "Letters"));
		options.store(new AttributeOption(setId, HealdanConstants.ATTR_DOCSUBCLASS, "Sub1", "Letters"));
		options.store(new AttributeOption(setId, HealdanConstants.ATTR_DOCSUBCLASS, "Sub2", "Letters"));
	}
}
