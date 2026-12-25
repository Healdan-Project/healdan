// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.properties;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import com.logicaldoc.core.document.Document;
import com.logicaldoc.core.document.DocumentManager;
import com.logicaldoc.core.document.IndexingStatus;
import com.logicaldoc.core.folder.Folder;
import com.logicaldoc.core.folder.FolderEvent;
import com.logicaldoc.core.folder.FolderHistory;
import com.logicaldoc.core.metadata.Attribute;
import com.logicaldoc.core.metadata.AttributeOption;
import com.logicaldoc.core.metadata.AttributeOptionDAO;
import com.logicaldoc.core.metadata.AttributeSet;
import com.logicaldoc.core.metadata.AttributeSetDAO;
import com.logicaldoc.core.searchengine.SearchEngine;
import com.logicaldoc.core.security.Tenant;
import com.logicaldoc.healdan.HealdanConstants;
import com.logicaldoc.healdan.HealdanRuleException;
import com.logicaldoc.healdan.admin.FieldRefusal;
import com.logicaldoc.healdan.admin.settings.FirmSettings;
import com.logicaldoc.healdan.admin.settings.FirmSettingsService;
import com.logicaldoc.healdan.profile.ListWordsTestHooks;
import com.logicaldoc.healdan.profile.ProfileSchema;
import com.logicaldoc.healdan.profile.PropertyKind;
import com.logicaldoc.healdan.profile.PropertyScope;
import com.logicaldoc.healdan.rules.AbstractRulesTestCase;
import com.logicaldoc.healdan.searchfolder.SearchFolderRule;
import com.logicaldoc.healdan.searchfolder.SearchFolderRule.Kind;
import com.logicaldoc.healdan.searchfolder.SearchFolderRuleDAO;
import com.logicaldoc.healdan.setting.HealdanSettings;
import com.logicaldoc.healdan.util.StorableText;
import com.logicaldoc.util.spring.Context;

/**
 * Settings &gt; Properties' Class and Subclass lists (Admin app Stage 2 spec section 7.7, Review Focus 2): a rename
 * updates every holder of the old word in one transaction, the Trash's included, a filing racing it ends with the new
 * word, and nothing that holds a word lets it be removed.
 */
public class ClassOptionsTest extends AbstractRulesTestCase {

	private static final String CLASS = HealdanConstants.ATTR_DOCCLASS;

	private static final String SUBCLASS = HealdanConstants.ATTR_DOCSUBCLASS;

	private ClassOptions options;

	private AttributeSet set;

	private ExecutorService pool;

	@Before
	public void createOptions() throws Exception {
		options = Context.get(ClassOptions.class);
		set = AttributeSetDAO.get().findByName(HealdanConstants.PROFILE_TEMPLATE, Tenant.DEFAULT_ID, true);
		option(CLASS, "Letters", null, 1);
		option(CLASS, "Pleadings", null, 2);
		option(SUBCLASS, "Sub1", "Letters", 0);
		option(SUBCLASS, "Sub2", "Letters", 1);
		option(SUBCLASS, "Motions", "Pleadings", 0);
		pool = Executors.newFixedThreadPool(2);
	}

	@After
	public void resetSeams() {
		ClassOptions.beforeCommit = null;
		ListWordsTestHooks.reset();
		pool.shutdownNow();
	}

	private void option(String attribute, String value, String category, int position) throws Exception {
		AttributeOption option = new AttributeOption(set.getId(), attribute, value, category);
		option.setPosition(position);
		AttributeOptionDAO.get().store(option);
	}

	// The lists

	@Test
	public void testListsTheClassesWithTheirCounts() throws Exception {
		createWith(correspondence, "a.txt", Map.of(CLASS, "Letters", SUBCLASS, "Sub1"));
		createWith(documents, "b.txt", Map.of(CLASS, "Letters"));
		Document trashed = createWith(documents, "c.txt", Map.of(CLASS, "Letters", SUBCLASS, "Sub1"));
		documentDao.delete(trashed.getId(), documentHistory(admin));

		List<ClassRow> rows = options.classes();

		assertEquals(List.of("Docs", "Letters", "Pleadings"), rows.stream().map(ClassRow::name).toList());
		ClassRow docs = rows.get(0);
		assertTrue(docs.isDefault());
		assertEquals(liveDocuments("Docs"), docs.documents());
		assertEquals(new ClassRow("Letters", 1, 2, 2, false, true), rows.get(1));
		assertEquals(new ClassRow("Pleadings", 2, 1, 0, false, false), rows.get(2));
		assertEquals(List.of(new SubclassRow("Sub1", 0, 1, true), new SubclassRow("Sub2", 1, 0, false)),
				options.subclasses("Letters"));
		assertThrows(NotFound.class, () -> options.subclasses("Nope"));
	}

	/**
	 * Remove is offered only when nothing holds a word (spec section 7.7): each row says whether anything does, a
	 * folder, the Trash or a search folder's rule too, though its count is of live documents only, and the removal
	 * agrees with it
	 */
	@Test
	public void testEachRowSaysWhetherAnythingHoldsItsWord() throws Exception {
		option(CLASS, "Memos", null, 3);
		option(CLASS, "Notes", null, 4);
		option(SUBCLASS, "Briefs", "Pleadings", 1);
		// Letters and its Sub2 only on a folder; Pleadings and Motions only in the Trash; Memos only in a rule
		Folder lettersFolder = fx.folder(documents, "Lets");
		setFolderValue(lettersFolder, CLASS, "Letters");
		setFolderValue(lettersFolder, SUBCLASS, "Sub2");
		Document trashed = createWith(correspondence, "t.txt", Map.of(CLASS, "Pleadings", SUBCLASS, "Motions"));
		documentDao.delete(trashed.getId(), documentHistory(admin));
		SearchFolderRuleDAO.get().save(new SearchFolderRule(search.getId(), 7, false, Kind.ALL, "Memos", null, List.of()));

		List<ClassRow> rows = options.classes();

		assertEquals(List.of("Docs", "Letters", "Pleadings", "Memos", "Notes"),
				rows.stream().map(ClassRow::name).toList());
		assertTrue(rows.get(0).held());
		assertEquals(new ClassRow("Letters", 1, 2, 0, false, true), rows.get(1));
		assertEquals(new ClassRow("Pleadings", 2, 2, 0, false, true), rows.get(2));
		assertEquals(new ClassRow("Memos", 3, 0, 0, false, true), rows.get(3));
		assertEquals(new ClassRow("Notes", 4, 0, 0, false, false), rows.get(4));
		List<SubclassRow> letters = List.of(new SubclassRow("Sub1", 0, 0, false), new SubclassRow("Sub2", 1, 0, true));
		assertEquals(letters, options.subclasses("Letters"));
		Map<String, List<SubclassRow>> all = options.subclassesByClass();
		assertEquals(letters, all.get("Letters"));
		assertEquals(List.of(new SubclassRow("Motions", 0, 0, true), new SubclassRow("Briefs", 1, 0, false)),
				all.get("Pleadings"));
		assertFalse(all.containsKey("Memos"));

		// The removal agrees with each row
		assertThrows(InUse.class, () -> options.removeClass("Memos", admin));
		assertThrows(InUse.class, () -> options.removeClass("Letters", admin));
		assertThrows(InUse.class, () -> options.removeSubclass("Letters", "Sub2", admin));
		assertThrows(InUse.class, () -> options.removeSubclass("Pleadings", "Motions", admin));
		options.removeClass("Notes", admin);
		options.removeSubclass("Letters", "Sub1", admin);
		options.removeSubclass("Pleadings", "Briefs", admin);
	}

	/** The page's lists count every Class's Subclasses in one go, as one Class's are counted */
	@Test
	public void testEveryClassesSubclassesAreCountedAtOnce() throws Exception {
		createWith(correspondence, "a.txt", Map.of(CLASS, "Letters", SUBCLASS, "Sub1"));
		createWith(correspondence, "b.txt", Map.of(CLASS, "Letters", SUBCLASS, "Sub1"));
		createWith(correspondence, "c.txt", Map.of(CLASS, "Pleadings", SUBCLASS, "Motions"));
		Document trashed = createWith(correspondence, "d.txt", Map.of(CLASS, "Pleadings", SUBCLASS, "Motions"));
		documentDao.delete(trashed.getId(), documentHistory(admin));

		Map<String, List<SubclassRow>> all = options.subclassesByClass();

		assertEquals(List.of(new SubclassRow("Sub1", 0, 2, true), new SubclassRow("Sub2", 1, 0, false)),
				all.get("Letters"));
		assertEquals(List.of(new SubclassRow("Motions", 0, 1, true)), all.get("Pleadings"));
		assertEquals(options.subclasses("Letters"), all.get("Letters"));
		assertEquals(options.subclasses("Pleadings"), all.get("Pleadings"));
	}

	// Names

	@Test
	public void testAddsAClassTrimmedAtTheEnd() throws Exception {
		options.addClass("  Memos ", admin);

		assertEquals(List.of("Docs", "Letters", "Pleadings", "Memos"), ProfileSchema.get().classOptions());
		assertEquals(3, options.classes().get(3).position());
		assertEquals(List.of("class.added class Memos {\"name\":{\"before\":null,\"after\":\"Memos\"}}"), events());
	}

	@Test
	public void testANameIsCheckedBeforeAnythingIsWritten() throws Exception {
		assertField(FieldRefusal.REQUIRED, () -> options.addClass("  ", admin));
		assertField(FieldRefusal.REQUIRED, () -> options.addClass(null, admin));
		assertField(FieldRefusal.TOO_LONG, () -> options.addClass("x".repeat(236), admin));
		FieldRefusal cantKeep = assertField(FieldRefusal.INVALID, () -> options.addClass("a\u0000b", admin));
		assertTrue(cantKeep.getMessage(), cantKeep.getMessage().contains(StorableText.CANT_KEEP));
		// Taken, trimmed and without case
		NameTaken taken = assertThrows(NameTaken.class, () -> options.addClass(" LETTERS ", admin));
		assertEquals(FieldRefusal.TAKEN, taken.fields().get(0).code());
		assertEquals(ClassOptions.NAME_FIELD, taken.fields().get(0).name());
		assertEquals(List.of("Docs", "Letters", "Pleadings"), ProfileSchema.get().classOptions());
		assertEquals(List.of(), events());

		// 235 characters, counted as PostgreSQL counts them: the option column's 255 less room for the .<id> a removal adds
		String emoji = "\uD83D\uDCC1".repeat(235);
		options.addClass(emoji, admin);
		assertTrue(ProfileSchema.get().classOptions().contains(emoji));
		options.addClass("y".repeat(235), admin);
		// So the longest name can be removed too
		options.removeClass(emoji, admin);
		assertFalse(ProfileSchema.get().classOptions().contains(emoji));
	}

	@Test
	public void testASubclassIsUniqueInItsClassAndInTheList() throws Exception {
		assertThrows(NameTaken.class, () -> options.addSubclass("Letters", " sub1", admin));
		// The option's value is unique in the list, whatever the Class
		NameTaken elsewhere = assertThrows(NameTaken.class, () -> options.addSubclass("Pleadings", "Sub1", admin));
		assertTrue(elsewhere.getMessage(), elsewhere.getMessage().contains("Letters"));
		assertThrows(NotFound.class, () -> options.addSubclass("Nope", "X", admin));
		assertEquals(List.of(), events());

		options.addSubclass("Pleadings", " Briefs ", admin);

		assertEquals(List.of("Motions", "Briefs"), subclassOptions("Pleadings"));
		assertEquals(List.of("subclass.added subclass Briefs {\"class\":{\"before\":null,\"after\":\"Pleadings\"},"
				+ "\"name\":{\"before\":null,\"after\":\"Briefs\"}}"), events());
	}

	/** A Subclass's name another Class's Subclass has, trimmed and in any case, is taken too (LogicalDOC's index) */
	@Test
	public void testASubclassNameAnotherClassHasInAnyCaseIsTaken() throws Exception {
		NameTaken added = assertThrows(NameTaken.class, () -> options.addSubclass("Pleadings", " sub1 ", admin));
		assertTrue(added.getMessage(), added.getMessage().contains("Letters"));
		assertThrows(NameTaken.class, () -> options.renameSubclass("Pleadings", "Motions", "SUB2", admin));
		assertEquals(List.of("Motions"), subclassOptions("Pleadings"));
		assertEquals(List.of(), events());
	}

	/** Review Focus 2: another Class's name in another case or with a space is refused; a change of case isn't */
	@Test
	public void testARenameToAnotherClassesNameIsRefusedButACaseChangeIsnt() throws Exception {
		assertThrows(NameTaken.class, () -> options.renameClass("Letters", " pleadings  ", admin));
		assertThrows(NameTaken.class, () -> options.renameSubclass("Letters", "Sub1", "SUB2 ", admin));
		assertThrows(NotFound.class, () -> options.renameClass("Nope", "Other", admin));
		assertThrows(NotFound.class, () -> options.renameSubclass("Letters", "Motions", "Other", admin));
		assertEquals(List.of(), events());

		// The same name: nothing to do
		options.renameClass("Letters", " Letters ", admin);
		assertEquals(List.of(), events());

		options.renameClass("Letters", "LETTERS", admin);
		assertEquals(List.of("Docs", "LETTERS", "Pleadings"), ProfileSchema.get().classOptions());
		assertEquals(List.of("Sub1", "Sub2"), subclassOptions("LETTERS"));
		assertEquals(1, events().size());
	}

	// The rename

	@Test
	public void testARenameUpdatesEveryHolderOfTheWord() throws Exception {
		Folder lettersFolder = fx.folder(documents, "Lets");
		setFolderValue(lettersFolder, CLASS, "Letters");
		setFolderValue(template, CLASS, "Letters");
		Document filed = fx.upload(lettersFolder, "filed.txt", CONTENT, alice);
		Document local = createWith(correspondence, "local.txt", Map.of(CLASS, "Letters", SUBCLASS, "Sub1"));
		Document trashed = createWith(correspondence, "trashed.txt", Map.of(CLASS, "Letters"));
		documentDao.delete(trashed.getId(), documentHistory(admin));
		SearchFolderRuleDAO.get().save(new SearchFolderRule(search.getId(), 7, false, Kind.ALL, "Letters", "Sub1", List.of()));
		HealdanSettings.get().set(HealdanSettings.CLASS_DEFAULT, "Letters");
		jdbc.update("update ld_document set ld_indexed = ? where ld_id in (?, ?)", IndexingStatus.INDEXED.ordinal(),
				filed.getId(), local.getId());
		long versionsHolding = versionRows("Letters");
		assertTrue(versionsHolding > 0);
		// Cached before the rename, as a read would have
		assertEquals("Letters", text(reload(filed), CLASS));
		assertEquals("Letters", text(reload(lettersFolder), CLASS));
		assertTrue(ProfileSchema.get().classOptions().contains("Letters"));
		assertEquals(List.of("Sub1", "Sub2"), subclassOptions("Letters"));

		options.renameClass("Letters", " Mail ", admin);

		// Read as the User app's lists read them, straight after
		assertEquals(List.of("Docs", "Mail", "Pleadings"), ProfileSchema.get().classOptions());
		assertEquals(List.of("Sub1", "Sub2"), subclassOptions("Mail"));
		assertEquals(List.of(), subclassOptions("Letters"));
		assertEquals("Mail", text(reload(filed), CLASS));
		assertEquals("Mail", text(reload(local), CLASS));
		assertEquals("Sub1", text(reload(local), SUBCLASS));
		assertEquals("Mail", text(reload(lettersFolder), CLASS));
		assertEquals("Mail", text(reload(template), CLASS));
		assertEquals(0, extRows("ld_document_ext", CLASS, "Letters"));
		assertEquals(0, extRows("ld_folder_ext", CLASS, "Letters"));
		// Earlier versions keep the word they were filed under
		assertEquals(versionsHolding, versionRows("Letters"));
		SearchFolderRule rule = SearchFolderRuleDAO.get().find(search.getId()).orElseThrow();
		assertEquals("Mail", rule.docClass());
		assertEquals("Sub1", rule.docSubclass());
		assertEquals("Mail", HealdanSettings.get().defaultClass());
		assertEquals("Mail", FirmSettingsService.get().read().defaultClass());
		for (Document d : List.of(filed, local))
			assertEquals(Integer.valueOf(IndexingStatus.TO_INDEX.ordinal()), jdbc.queryForObject(
					"select ld_indexed from ld_document where ld_id = ?", Integer.class, d.getId()));
		long documentsHeld = 2;
		long foldersHeld = jdbc.queryForObject("""
				select count(*) from ld_folder_ext e join ld_folder f on f.ld_id = e.ld_folderid
				 where e.ld_name = 'docclass' and e.ld_stringvalue = 'Mail' and f.ld_deleted = 0
				""", Long.class);
		assertTrue(foldersHeld >= 2);
		assertEquals(List.of(("class.renamed class Mail {\"defaultClass\":{\"before\":\"Letters\",\"after\":\"Mail\"},"
				+ "\"documents\":{\"before\":null,\"after\":\"%d\"},\"folders\":{\"before\":null,\"after\":\"%d\"},"
				+ "\"inTrash\":{\"before\":null,\"after\":\"1\"},\"name\":{\"before\":\"Letters\",\"after\":\"Mail\"},"
				+ "\"searchFolders\":{\"before\":null,\"after\":\"1\"}}").formatted(documentsHeld, foldersHeld)),
				events());

		// The Trash's document comes back with the new word
		documentDao.restore(trashed.getId(), correspondence.getId(), documentHistory(admin));
		awaitAsyncWork();
		assertEquals("Mail", text(reload(trashed), CLASS));
	}

	/**
	 * A rename marks its holders to be indexed again whole ({@code TO_INDEX}), not by their properties alone: CE's
	 * metadata-only index ({@code TO_INDEX_METADATA}) writes the entry anew without the file's text, so the document
	 * would leave every search by its words (final review of Phase 3, item 3)
	 */
	@Test
	public void testARenameKeepsTheFilesTextInTheIndex() throws Exception {
		Document filed = createWith(correspondence, "filed.txt", Map.of(CLASS, "Letters"));
		SearchEngine.get().unlock();
		DocumentManager.get().index(filed.getId(), null, null);
		assertEquals(IndexingStatus.INDEXED, reload(filed).getIndexed());
		assertTrue(SearchEngine.get().getHit(filed.getId()).getContent().contains("filing"));

		options.renameClass("Letters", "Mail", admin);
		// What CE's Indexer does with each document it finds marked
		DocumentManager.get().index(filed.getId(), null, null);

		assertEquals("Mail", text(reload(filed), CLASS));
		String content = SearchEngine.get().getHit(filed.getId()).getContent();
		assertTrue(content, content != null && content.contains("filing"));
	}

	/**
	 * A document read before a rename and stored after it, as the Indexer's pass that was reading its file then is
	 * (it indexes the old word, writes INDEXED with JDBC over the rename's mark, then stores), is marked again
	 */
	@Test
	public void testADocumentReadBeforeARenameIsIndexedAgainAtItsStore() throws Exception {
		Document filed = createWith(correspondence, "filed.txt", Map.of(CLASS, "Letters"));
		Document read = reload(filed);

		options.renameClass("Letters", "Mail", admin);
		jdbc.update("update ld_document set ld_indexed = ? where ld_id = ?", IndexingStatus.INDEXED.ordinal(),
				filed.getId());
		read.setIndexingStatus(IndexingStatus.INDEXED);
		documentDao.store(read);

		Document now = reload(filed);
		assertEquals("Mail", text(now, CLASS));
		assertEquals(IndexingStatus.TO_INDEX, now.getIndexed());
	}

	@Test
	public void testARenamedSubclassFollowsItsHoldersAndNoOthers() throws Exception {
		Document local = createWith(correspondence, "local.txt", Map.of(CLASS, "Letters", SUBCLASS, "Sub1"));
		// Sub1 held under another Class isn't this Class's Subclass
		jdbc.update("""
				insert into ld_document_ext (ld_docid, ld_mandatory, ld_type, ld_editor, ld_position, ld_stringvalue,
				  ld_name, ld_hidden, ld_readonly, ld_multiple)
				select ?, 0, 0, 0, 0, 'Sub1', 'docsubclass', 0, 0, 0
				 where not exists (select 1 from ld_document_ext where ld_docid = ? and ld_name = 'docsubclass')
				""", doc.getId(), doc.getId());
		jdbc.update("update ld_document_ext set ld_stringvalue = 'Sub1' where ld_docid = ? and ld_name = 'docsubclass'",
				doc.getId());
		SearchFolderRuleDAO.get().save(new SearchFolderRule(search.getId(), 7, false, Kind.ALL, "Letters", "Sub1", List.of()));

		options.renameSubclass("Letters", "Sub1", "Replies", admin);

		assertEquals("Replies", text(reload(local), SUBCLASS));
		assertEquals("Letters", text(reload(local), CLASS));
		assertEquals("Sub1", jdbc.queryForObject(
				"select ld_stringvalue from ld_document_ext where ld_docid = ? and ld_name = 'docsubclass'",
				String.class, doc.getId()));
		assertEquals("Replies", SearchFolderRuleDAO.get().find(search.getId()).orElseThrow().docSubclass());
		assertEquals(List.of("Replies", "Sub2"), subclassOptions("Letters"));
		assertEquals(List.of("subclass.renamed subclass Replies {\"class\":{\"before\":null,\"after\":\"Letters\"},"
				+ "\"documents\":{\"before\":null,\"after\":\"1\"},\"folders\":{\"before\":null,\"after\":\"0\"},"
				+ "\"inTrash\":{\"before\":null,\"after\":\"0\"},\"name\":{\"before\":\"Sub1\",\"after\":\"Replies\"},"
				+ "\"searchFolders\":{\"before\":null,\"after\":\"1\"}}"), events());
	}

	/** A rename is one transaction: one that fails at its end leaves every holder, and the record, as it was */
	@Test
	public void testARenameThatFailsChangesNothing() throws Exception {
		Document local = createWith(correspondence, "local.txt", Map.of(CLASS, "Letters", SUBCLASS, "Sub1"));
		setFolderValue(template, CLASS, "Letters");
		SearchFolderRuleDAO.get().save(new SearchFolderRule(search.getId(), 7, false, Kind.ALL, "Letters", null, List.of()));
		HealdanSettings.get().set(HealdanSettings.CLASS_DEFAULT, "Letters");
		ClassOptions.beforeCommit = () -> {
			throw new IllegalStateException("The commit fails");
		};

		assertThrows(IllegalStateException.class, () -> options.renameClass("Letters", "Mail", admin));

		ClassOptions.beforeCommit = null;
		assertEquals(List.of("Docs", "Letters", "Pleadings"), ProfileSchema.get().classOptions());
		assertEquals(List.of("Sub1", "Sub2"), subclassOptions("Letters"));
		assertEquals("Letters", text(reload(local), CLASS));
		assertEquals("Letters", text(reload(template), CLASS));
		assertEquals("Letters", SearchFolderRuleDAO.get().find(search.getId()).orElseThrow().docClass());
		assertEquals("Letters", HealdanSettings.get().defaultClass());
		assertEquals(List.of(), events());
		// A filing after it keeps the word, which is still offered
		Document after = createWith(correspondence, "after.txt", Map.of(CLASS, "Letters"));
		assertEquals("Letters", text(reload(after), CLASS));
	}

	/** Review Focus 2: a filing under the old word that began first holds the lock; the rename waits, then takes it */
	@Test(timeout = 120_000)
	public void testAFilingThatBeganFirstEndsWithTheNewWord() throws Exception {
		CountDownLatch held = new CountDownLatch(1);
		CountDownLatch go = new CountDownLatch(1);
		AtomicReference<Thread> filer = new AtomicReference<>();
		AtomicBoolean once = new AtomicBoolean();
		ListWordsTestHooks.afterShare(() -> {
			if (Thread.currentThread() == filer.get() && once.compareAndSet(false, true)) {
				held.countDown();
				await(go);
			}
		});

		Future<Document> filing = pool.submit(() -> {
			filer.set(Thread.currentThread());
			return create(correspondence, "racing.txt", Map.of(CLASS, "Letters"));
		});
		try {
			assertTrue(held.await(30, TimeUnit.SECONDS));
			CountDownLatch renameTried = new CountDownLatch(1);
			ListWordsTestHooks.onBusyChange(renameTried::countDown);
			Future<?> renaming = pool.submit(() -> {
				options.renameClass("Letters", "Mail", admin);
				return null;
			});
			// The rename found the lock taken, and tries again shortly, queuing no wait meanwhile
			assertTrue(renameTried.await(30, TimeUnit.SECONDS));
			assertFalse(renaming.isDone());
			assertEquals(0, lockWaits());
			go.countDown();

			Document filed = filing.get(60, TimeUnit.SECONDS);
			renaming.get(60, TimeUnit.SECONDS);
			assertEquals("Mail", text(reload(filed), CLASS));
		} finally {
			go.countDown();
		}
		assertNoneHolds("Letters");
		// It was there when the rename ran, so the rename counted it
		assertTrue(events().get(0), events().get(0).contains("\"documents\":{\"before\":null,\"after\":\"1\"}"));
	}

	/**
	 * Review Focus 2: a filing under the old word that comes while the rename holds the lock waits for its commit,
	 * and then files under the new word
	 */
	@Test(timeout = 120_000)
	public void testAFilingThatWaitedBehindTheRenameEndsWithTheNewWord() throws Exception {
		// The client checked Letters against the list before the rename, and sends it
		Document filed = behindARename(() -> create(correspondence, "racing.txt", Map.of(CLASS, "Letters")));

		assertEquals("Mail", text(reload(filed), CLASS));
		assertNoneHolds("Letters");
	}

	/** Review Focus 2: an edit of a document's Class to the old word, behind a rename, ends with the new word */
	@Test(timeout = 120_000)
	public void testAnUpdateBehindARenameEndsWithTheNewWord() throws Exception {
		Document document = createWith(correspondence, "edited.txt", Map.of());

		behindARename(() -> {
			edit(document, Map.of(CLASS, "Letters", SUBCLASS, "Sub1"));
			return null;
		});

		assertEquals("Mail", text(reload(document), CLASS));
		assertEquals("Sub1", text(reload(document), SUBCLASS));
		assertNoneHolds("Letters");
	}

	/** Review Focus 2: a check-in that sets the old word, behind a rename, ends with the new word */
	@Test(timeout = 120_000)
	public void testACheckInBehindARenameEndsWithTheNewWord() throws Exception {
		Document document = createWith(correspondence, "checked.txt", Map.of());
		DocumentManager.get().checkout(document.getId(), documentHistory(admin));

		behindARename(() -> {
			checkin(document, Map.of(CLASS, "Letters"));
			return null;
		});
		awaitAsyncWork();

		assertEquals("Mail", text(reload(document), CLASS));
		assertNoneHolds("Letters");
	}

	/** Review Focus 2: a folder's Class set to the old word, behind a rename, ends with the new word, as below it */
	@Test(timeout = 120_000)
	public void testAFolderStoreBehindARenameEndsWithTheNewWord() throws Exception {
		Folder folder = fx.folder(documents, "Filed");
		Document inside = createWith(folder, "inside.txt", Map.of());

		behindARename(() -> {
			setFolderValue(folder, CLASS, "Letters");
			return null;
		});

		assertEquals("Mail", text(reload(folder), CLASS));
		assertEquals("Mail", text(reload(inside), CLASS));
		assertNoneHolds("Letters");
	}

	/** Review Focus 2: a search folder's rule saved with the old words, behind a rename, ends with the new ones */
	@Test(timeout = 120_000)
	public void testARuleSavedBehindARenameEndsWithTheNewWord() throws Exception {
		behindARename(() -> inTransaction(() -> SearchFolderRuleDAO.get()
				.save(new SearchFolderRule(search.getId(), 7, false, Kind.ALL, "Letters", "Sub1", List.of()))));

		SearchFolderRule rule = SearchFolderRuleDAO.get().find(search.getId()).orElseThrow();
		assertEquals("Mail", rule.docClass());
		assertEquals("Sub1", rule.docSubclass());
	}

	/**
	 * Review finding 4: a folder restored behind a rename takes its new place's word; the restore re-stamps what it
	 * brings back from its parent, which it reads only once the rename has ended
	 */
	@Test(timeout = 120_000)
	public void testAFolderRestoreBehindARenameEndsWithTheNewWord() throws Exception {
		Folder parent = fx.folder(documents, "Parent");
		setFolderValue(parent, CLASS, "Letters");
		Folder child = fx.folder(parent, "Child");
		Document inside = createWith(child, "inside.txt", Map.of());
		assertEquals("Letters", text(reload(child), CLASS));
		folderDao.deleteTree(child.getId(), folderHistory(admin));
		awaitAsyncWork();

		behindARename(() -> {
			folderDao.restore(child.getId(), parent.getId(), folderHistory(admin));
			return null;
		});
		awaitAsyncWork();

		assertEquals("Mail", text(reload(child), CLASS));
		assertEquals("Mail", text(reload(inside), CLASS));
		assertNoneHolds("Letters");
	}

	/**
	 * Review finding 2: a filing that would wait for a rename longer than it may gives up with a sentence, a
	 * refusal that changes nothing, not a lock timeout inside LogicalDOC's save
	 */
	@Test(timeout = 120_000)
	public void testAFilingGivesUpCleanlyBehindARenameThatTakesTooLong() throws Exception {
		ListWordsTestHooks.shareWait(java.time.Duration.ofMillis(300));
		CountDownLatch held = new CountDownLatch(1);
		CountDownLatch go = new CountDownLatch(1);
		ClassOptions.beforeCommit = () -> {
			held.countDown();
			await(go);
		};
		Future<?> renaming = pool.submit(() -> {
			options.renameClass("Letters", "Mail", admin);
			return null;
		});
		try {
			assertTrue(held.await(30, TimeUnit.SECONDS));
			ClassOptions.beforeCommit = null;
			Future<Document> filing = pool.submit(() -> create(correspondence, "late.txt", Map.of(CLASS, "Letters")));

			Exception failed = assertThrows(Exception.class, () -> filing.get(60, TimeUnit.SECONDS));
			assertTrue(String.valueOf(failed.getCause()),
					ruleIn(failed.getCause()) instanceof com.logicaldoc.healdan.profile.ListsChanging);
			assertEquals(0, documentsNamed("late.txt"));
			go.countDown();
			renaming.get(60, TimeUnit.SECONDS);
		} finally {
			go.countDown();
		}
		assertEquals(List.of("Docs", "Mail", "Pleadings"), ProfileSchema.get().classOptions());
	}

	/**
	 * Review finding 2: a change that finds people filing throughout its short wait gives up, changing and recording
	 * nothing, rather than queue a wait every later filing would stand behind
	 */
	@Test(timeout = 120_000)
	public void testAChangeGivesUpWhilePeopleFile() throws Exception {
		CountDownLatch held = new CountDownLatch(1);
		CountDownLatch go = new CountDownLatch(1);
		AtomicReference<Thread> filer = new AtomicReference<>();
		AtomicBoolean once = new AtomicBoolean();
		ListWordsTestHooks.afterShare(() -> {
			if (Thread.currentThread() == filer.get() && once.compareAndSet(false, true)) {
				held.countDown();
				await(go);
			}
		});
		Future<Document> filing = pool.submit(() -> {
			filer.set(Thread.currentThread());
			return create(correspondence, "held.txt", Map.of(CLASS, "Letters"));
		});
		try {
			assertTrue(held.await(30, TimeUnit.SECONDS));

			Busy busy = assertThrows(Busy.class, () -> options.renameClass("Letters", "Mail", admin));

			assertEquals(Busy.MESSAGE, busy.getMessage());
			assertEquals(0, lockWaits());
			go.countDown();
			Document filed = filing.get(60, TimeUnit.SECONDS);
			assertEquals("Letters", text(reload(filed), CLASS));
		} finally {
			go.countDown();
		}
		assertEquals(List.of("Docs", "Letters", "Pleadings"), ProfileSchema.get().classOptions());
		assertEquals(List.of(), events());
	}

	/** A change that finds another administrator's change holding the lists says so, not that people are filing */
	@Test(timeout = 120_000)
	public void testAChangeBehindAnotherChangeSaysSo() throws Exception {
		CountDownLatch held = new CountDownLatch(1);
		CountDownLatch go = new CountDownLatch(1);
		ClassOptions.beforeCommit = () -> {
			held.countDown();
			await(go);
		};
		Future<?> first = pool.submit(() -> {
			options.addClass("Memos", admin);
			return null;
		});
		try {
			assertTrue(held.await(30, TimeUnit.SECONDS));
			ClassOptions.beforeCommit = null;

			Busy busy = assertThrows(Busy.class, () -> options.addClass("Notes", admin));

			assertEquals(Busy.CHANGING, busy.getMessage());
			go.countDown();
			first.get(60, TimeUnit.SECONDS);
		} finally {
			go.countDown();
		}
		assertEquals(List.of("Docs", "Letters", "Pleadings", "Memos"), ProfileSchema.get().classOptions());
	}

	/** Review finding 3: a Subclass renamed, then its Class renamed, is followed for a filing that held both */
	@Test
	public void testASubclassRenamedThenItsClassRenamedIsFollowed() throws Exception {
		options.renameSubclass("Letters", "Sub1", "Replies", admin);
		options.renameClass("Letters", "Mail", admin);

		Document filed = createWith(correspondence, "stale.txt", Map.of(CLASS, "Letters", SUBCLASS, "Sub1"));

		assertEquals("Mail", text(reload(filed), CLASS));
		assertEquals("Replies", text(reload(filed), SUBCLASS));
	}

	/**
	 * Review finding 1(b): a Class removed while a form was open is refused when the form brings it, on every write
	 * of a word; nothing is filed
	 */
	@Test
	public void testAClassNoListOffersIsRefusedWhereAStoreBringsIt() throws Exception {
		Document existing = createWith(correspondence, "existing.txt", Map.of());
		Folder folder = fx.folder(documents, "Edited");
		options.removeClass("Pleadings", admin);

		NotOfferedCheck.refused("docclass", () -> createWith(correspondence, "new.txt", Map.of(CLASS, "Pleadings")));
		assertEquals(0, documentsNamed("new.txt"));
		NotOfferedCheck.refused("docclass", () -> edit(existing, Map.of(CLASS, "Pleadings")));
		assertEquals("Docs", text(reload(existing), CLASS));
		DocumentManager.get().checkout(existing.getId(), documentHistory(admin));
		NotOfferedCheck.refused("docclass", () -> checkin(existing, Map.of(CLASS, "Pleadings")));
		assertEquals("Docs", text(reload(existing), CLASS));
		NotOfferedCheck.refused("docclass", () -> setFolderValue(folder, CLASS, "Pleadings"));
		assertEquals("Docs", text(reload(folder), CLASS));
		NotOfferedCheck.refused("rule.docClass", () -> inTransaction(() -> SearchFolderRuleDAO.get()
				.save(new SearchFolderRule(search.getId(), 7, false, Kind.ALL, "Pleadings", null, List.of()))));
		NotOfferedCheck.refused("rule.docSubclass", () -> inTransaction(() -> SearchFolderRuleDAO.get()
				.save(new SearchFolderRule(search.getId(), 7, false, Kind.ALL, "Letters", "Motions", List.of()))));
		// Another Class's Subclass, though documents hold it with that Class: a Subclass is a word of its Class's list
		createWith(correspondence, "letter.txt", Map.of(CLASS, "Letters", SUBCLASS, "Sub1"));
		NotOfferedCheck.refused("rule.docSubclass", () -> inTransaction(() -> SearchFolderRuleDAO.get()
				.save(new SearchFolderRule(search.getId(), 7, false, Kind.ALL, "Docs", "Sub1", List.of()))));
		assertTrue(SearchFolderRuleDAO.get().find(search.getId()).map(r -> r.docClass() == null).orElse(true));
	}

	/**
	 * Review finding 1(c): a word renamed before a restart, which forgets the renames, is refused from a form opened
	 * before it; one remembered is followed
	 */
	@Test
	public void testAWordRenamedBeforeARestartIsRefused() throws Exception {
		options.renameClass("Letters", "Mail", admin);
		Document followed = createWith(correspondence, "followed.txt", Map.of(CLASS, "Letters"));
		assertEquals("Mail", text(reload(followed), CLASS));

		ListWordsTestHooks.forgetRenames();

		NotOfferedCheck.refused("docclass", () -> createWith(correspondence, "stale.txt", Map.of(CLASS, "Letters")));
		assertEquals(0, documentsNamed("stale.txt"));
	}

	/**
	 * Only a value a store brings is checked: one inherited, one left as it was, a restore and a re-stamp keep a word
	 * no list offers, and with no Class list at all nothing is refused, as before
	 */
	@Test
	public void testAWordNoListOffersIsKeptWhereNothingBringsIt() throws Exception {
		Folder legacy = fx.folder(documents, "Legacy");
		jdbc.update("update ld_folder_ext set ld_stringvalue = 'Ghost' where ld_folderid = ? and ld_name = 'docclass'",
				legacy.getId());
		com.logicaldoc.healdan.util.CacheEvictor.get().evictFolders(List.of(legacy.getId()));

		Document inherits = createWith(legacy, "inherits.txt", Map.of());
		assertEquals("Ghost", text(reload(inherits), CLASS));
		// An edit that leaves the Class as it is
		edit(inherits, Map.of(HealdanConstants.ATTR_COMMENTS, "Seen"));
		assertEquals("Ghost", text(reload(inherits), CLASS));
		// A document holding it, deleted and restored
		Document trashed = createWith(correspondence, "trashed.txt", Map.of());
		jdbc.update("update ld_document_ext set ld_stringvalue = 'Ghost' where ld_docid = ? and ld_name = 'docclass'",
				trashed.getId());
		com.logicaldoc.healdan.util.CacheEvictor.get().evictDocuments(List.of(trashed.getId()));
		documentDao.delete(trashed.getId(), documentHistory(admin));
		documentDao.restore(trashed.getId(), legacy.getId(), documentHistory(admin));
		awaitAsyncWork();
		assertEquals("Ghost", text(reload(trashed), CLASS));

		// No Class list: as before, anything is filed
		inTransaction(() -> AttributeOptionDAO.get().deleteBySetIdAndAttribute(set.getId(), CLASS));
		Document anything = createWith(correspondence, "anything.txt", Map.of(CLASS, "Anything"));
		assertEquals("Anything", text(reload(anything), CLASS));
	}

	/**
	 * Review Focus 1: a Firm save that sets the Default Class to a Class being renamed waits for the rename, and is then
	 * refused, as the Class it names is no longer in the list
	 */
	@Test(timeout = 120_000)
	public void testAFirmSaveRacingARenameOfItsDefaultClassIsRefused() throws Exception {
		CountDownLatch held = new CountDownLatch(1);
		CountDownLatch go = new CountDownLatch(1);
		ClassOptions.beforeCommit = () -> {
			held.countDown();
			await(go);
		};
		FirmSettings firm = FirmSettingsService.get().read();
		FirmSettings toLetters = new FirmSettings(firm.matterLabel(), firm.matterLabelPlural(), firm.numbering(),
				"Letters", 0, firm.recentDays());

		Future<?> renaming = pool.submit(() -> {
			options.renameClass("Letters", "Mail", admin);
			return null;
		});
		try {
			assertTrue(held.await(30, TimeUnit.SECONDS));
			ClassOptions.beforeCommit = null;
			AtomicReference<Thread> saver = new AtomicReference<>();
			Future<?> saving = pool.submit(() -> {
				saver.set(Thread.currentThread());
				FirmSettingsService.get().save(toLetters, admin);
				return null;
			});
			// It checked Letters against the list as it was, and now waits for the rename to end
			long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
			while ((saver.get() == null || saver.get().getState() != Thread.State.BLOCKED) && !saving.isDone()
					&& System.nanoTime() < deadline)
				Thread.sleep(10);
			assertEquals(Thread.State.BLOCKED, saver.get().getState());
			go.countDown();

			renaming.get(60, TimeUnit.SECONDS);
			Exception refused = assertThrows(Exception.class, () -> saving.get(60, TimeUnit.SECONDS));
			assertTrue(String.valueOf(refused.getCause()), refused.getCause() instanceof FieldRefusal refusal
					&& "defaultClass".equals(refusal.fields().get(0).name()));
		} finally {
			go.countDown();
		}
		assertEquals("Docs", HealdanSettings.get().defaultClass());
	}

	// Remove

	@Test
	public void testTheDefaultClassCantBeRemoved() throws Exception {
		IsDefault refused = assertThrows(IsDefault.class, () -> options.removeClass("Docs", admin));
		assertTrue(refused.getMessage(), refused.getMessage().contains("Docs"));
		assertTrue(ProfileSchema.get().classOptions().contains("Docs"));
		assertEquals(List.of(), events());
	}

	@Test
	public void testAnythingThatHoldsAWordStopsItsRemoval() throws Exception {
		createWith(correspondence, "a.txt", Map.of(CLASS, "Letters"));
		InUse byDocument = assertThrows(InUse.class, () -> options.removeClass("Letters", admin));
		assertEquals(new WordUse(1, 0, 0, 0), byDocument.use());
		assertEquals("Class Letters can't be removed: 1 document holds it.", byDocument.getMessage());

		setFolderValue(template, CLASS, "Pleadings");
		InUse byFolder = assertThrows(InUse.class, () -> options.removeClass("Pleadings", admin));
		assertEquals(new WordUse(0, 1, 0, 0), byFolder.use());
		setFolderValue(template, CLASS, "");

		SearchFolderRuleDAO.get()
				.save(new SearchFolderRule(search.getId(), 7, false, Kind.ALL, "Pleadings", "Motions", List.of()));
		InUse bySearchFolder = assertThrows(InUse.class, () -> options.removeClass("Pleadings", admin));
		assertEquals(new WordUse(0, 0, 1, 0), bySearchFolder.use());
		InUse subclassBySearchFolder = assertThrows(InUse.class,
				() -> options.removeSubclass("Pleadings", "Motions", admin));
		assertEquals(new WordUse(0, 0, 1, 0), subclassBySearchFolder.use());

		assertThrows(NotFound.class, () -> options.removeClass("Nope", admin));
		assertThrows(NotFound.class, () -> options.removeSubclass("Letters", "Motions", admin));
		assertEquals(List.of("Docs", "Letters", "Pleadings"), ProfileSchema.get().classOptions());
		assertEquals(List.of(), events());
	}

	/**
	 * Review Focus 2: a Subclass only a document in the Trash holds can't be removed, and the refusal says so; renamed,
	 * the document comes back from the Trash with the new word
	 */
	@Test
	public void testASubclassHeldOnlyInTheTrashCantBeRemovedAndARestoreShowsItsRename() throws Exception {
		Document trashed = createWith(correspondence, "t.txt", Map.of(CLASS, "Letters", SUBCLASS, "Sub2"));
		documentDao.delete(trashed.getId(), documentHistory(admin));

		InUse refused = assertThrows(InUse.class, () -> options.removeSubclass("Letters", "Sub2", admin));

		assertEquals(new WordUse(0, 0, 0, 1), refused.use());
		assertEquals("Subclass Sub2 of Class Letters can't be removed: 1 item in the Trash holds it.",
				refused.getMessage());
		assertEquals(List.of("Sub1", "Sub2"), subclassOptions("Letters"));

		options.renameSubclass("Letters", "Sub2", "Replies", admin);
		documentDao.restore(trashed.getId(), correspondence.getId(), documentHistory(admin));
		awaitAsyncWork();

		assertEquals("Replies", text(reload(trashed), SUBCLASS));
		assertEquals("Letters", text(reload(trashed), CLASS));
	}

	@Test
	public void testRemovingAnUnusedClassRemovesItsSubclasses() throws Exception {
		options.removeClass("Pleadings", admin);

		assertEquals(List.of("Docs", "Letters"), ProfileSchema.get().classOptions());
		assertEquals(List.of(), subclassOptions("Pleadings"));
		assertEquals(Long.valueOf(0), jdbc.queryForObject(
				"select count(*) from ld_extoption where ld_deleted = 0 and (ld_value = 'Pleadings' or ld_category = 'Pleadings')",
				Long.class));
		assertEquals(List.of("class.removed class Pleadings {\"name\":{\"before\":\"Pleadings\",\"after\":null},"
				+ "\"subclasses\":{\"before\":\"Motions\",\"after\":null}}"), events());

		// The name can be added again
		options.addClass("Pleadings", admin);
		options.removeSubclass("Letters", "Sub2", admin);
		assertEquals(List.of("Sub1"), subclassOptions("Letters"));
		assertEquals(3, events().size());
	}

	// Order

	@Test
	public void testReordersTheLists() throws Exception {
		options.orderClasses(List.of("Pleadings", "Docs", "Letters"), admin);
		options.orderSubclasses("Letters", List.of("Sub2", "Sub1"), admin);

		assertEquals(List.of("Pleadings", "Docs", "Letters"), ProfileSchema.get().classOptions());
		assertEquals(List.of("Sub2", "Sub1"), subclassOptions("Letters"));
		assertEquals(List.of(0, 1, 2), options.classes().stream().map(ClassRow::position).toList());
		assertEquals(List.of(
				"class.reordered class null {\"order\":{\"before\":\"Docs, Letters, Pleadings\",\"after\":\"Pleadings, Docs, Letters\"}}",
				"subclass.reordered subclass Letters {\"order\":{\"before\":\"Sub1, Sub2\",\"after\":\"Sub2, Sub1\"}}"),
				events());

		// A list that isn't the whole list as it is now is refused
		assertThrows(HealdanRuleException.class, () -> options.orderClasses(List.of("Docs", "Letters"), admin));
		assertThrows(HealdanRuleException.class,
				() -> options.orderClasses(List.of("Docs", "Letters", "Letters"), admin));
		assertThrows(NotFound.class, () -> options.orderSubclasses("Nope", List.of(), admin));
		assertEquals(List.of("Pleadings", "Docs", "Letters"), ProfileSchema.get().classOptions());
		assertEquals(2, events().size());

		// The same order again records nothing
		options.orderClasses(List.of("Pleadings", "Docs", "Letters"), admin);
		assertEquals(2, events().size());
	}

	// Helpers

	/** Checks a refusal of a word no list offers */
	private static final class NotOfferedCheck {

		static void refused(String field, org.junit.function.ThrowingRunnable call) {
			Throwable thrown = assertThrows(Throwable.class, call);
			com.logicaldoc.healdan.profile.NotOffered refusal = null;
			for (Throwable t = thrown; t != null && refusal == null; t = t.getCause())
				if (t instanceof com.logicaldoc.healdan.profile.NotOffered n)
					refusal = n;
			assertTrue(String.valueOf(thrown), refusal != null);
			assertEquals(field, refusal.field());
			assertTrue(refusal.getMessage(), refusal.getMessage().contains("any more"));
		}
	}

	/**
	 * Holds a rename of Letters to Mail at its commit, runs the write on another thread, waits until the write found
	 * the lists' lock taken, then lets the rename commit
	 *
	 * @return what the write returned
	 */
	/** @return the Subclass options that belong to that Class, in their order */
	private static List<String> subclassOptions(String docClass) throws Exception {
		Attribute attribute = ProfileSchema.get().template().getAttribute(HealdanConstants.ATTR_DOCSUBCLASS);
		return AttributeOptionDAO.get()
				.findByAttributeAndCategory(attribute.getSetId(), HealdanConstants.ATTR_DOCSUBCLASS, docClass).stream()
				.map(AttributeOption::getValue).toList();
	}

	private <T> T behindARename(java.util.concurrent.Callable<T> write) throws Exception {
		CountDownLatch held = new CountDownLatch(1);
		CountDownLatch go = new CountDownLatch(1);
		CountDownLatch writeWaits = new CountDownLatch(1);
		ClassOptions.beforeCommit = () -> {
			held.countDown();
			await(go);
		};
		ListWordsTestHooks.onBusyShare(writeWaits::countDown);
		Future<?> renaming = pool.submit(() -> {
			options.renameClass("Letters", "Mail", admin);
			return null;
		});
		try {
			assertTrue(held.await(30, TimeUnit.SECONDS));
			ClassOptions.beforeCommit = null;
			Future<T> writing = pool.submit(write);
			assertTrue("The write didn't wait for the rename", writeWaits.await(30, TimeUnit.SECONDS));
			assertFalse(writing.isDone());
			assertEquals(0, lockWaits());
			go.countDown();
			renaming.get(60, TimeUnit.SECONDS);
			return writing.get(60, TimeUnit.SECONDS);
		} finally {
			go.countDown();
		}
	}

	private static <T> T inTransaction(org.junit.function.ThrowingRunnable work) throws Exception {
		new org.springframework.transaction.support.TransactionTemplate(
				Context.get(org.springframework.transaction.PlatformTransactionManager.class)).execute(status -> {
					try {
						work.run();
					} catch (RuntimeException e) {
						throw e;
					} catch (Throwable e) {
						throw new IllegalStateException(e);
					}
					return null;
				});
		return null;
	}

	/** Edits through CE's update, as the GUI and the web services do */
	private void edit(Document document, Map<String, Object> values) throws Exception {
		Document current = reload(document);
		Document vo = new Document(current);
		vo.getAttributes().replaceAll((n, a) -> new Attribute(a));
		values.forEach(vo::setValue);
		DocumentManager.get().update(current, vo, documentHistory(admin));
	}

	private void checkin(Document document, Map<String, Object> values) throws Exception {
		Document vo = new Document(reload(document));
		vo.getAttributes().replaceAll((n, a) -> new Attribute(a));
		values.forEach(vo::setValue);
		java.io.File file = java.io.File.createTempFile("checkin", ".txt");
		try {
			java.nio.file.Files.writeString(file.toPath(), "new content");
			DocumentManager.get().checkin(document.getId(), file, document.getFileName(), false, vo,
					documentHistory(admin));
		} finally {
			file.delete();
		}
	}

	private long documentsNamed(String fileName) {
		return jdbc.queryForObject("select count(*) from ld_document where ld_filename = ?", Long.class, fileName);
	}

	/** @return how many sessions of this database wait for the lists' lock: none, as neither side queues a wait */
	private long lockWaits() {
		return jdbc.queryForObject("""
				select count(*) from pg_locks
				 where locktype = 'advisory' and not granted
				   and database = (select oid from pg_database where datname = current_database())
				   and ((cast(classid as bigint) << 32) | cast(objid as bigint)) = ?
				""", Long.class, ListWordsTestHooks.lockKey());
	}

	private Document createWith(Folder folder, String fileName, Map<String, Object> values) throws Exception {
		Document created = create(folder, fileName, values);
		awaitAsyncWork();
		return created;
	}

	private Document create(Folder folder, String fileName, Map<String, Object> values) throws Exception {
		Document vo = documentVO(folder, fileName);
		values.forEach(vo::setValue);
		return DocumentManager.get().create(content(), vo, documentHistory(admin)).getDocument();
	}

	/** Edits the folder's value as CE's folder save does, which passes it down */
	private void setFolderValue(Folder folder, String name, String value) throws Exception {
		Folder current = reload(folder);
		current.setValue(name, value);
		FolderHistory transaction = folderHistory(admin);
		transaction.setEvent(FolderEvent.CHANGED);
		folderDao.store(current, transaction);
	}

	private static String text(Document document, String name) {
		Attribute attribute = document.getAttribute(name);
		return attribute != null ? attribute.getStringValue() : null;
	}

	private static String text(Folder folder, String name) {
		Attribute attribute = folder.getAttribute(name);
		return attribute != null ? attribute.getStringValue() : null;
	}

	private long liveDocuments(String docClass) {
		return jdbc.queryForObject("""
				select count(*) from ld_document_ext e join ld_document d on d.ld_id = e.ld_docid
				 where e.ld_name = 'docclass' and e.ld_stringvalue = ? and d.ld_deleted = 0 and d.ld_docref is null
				""", Long.class, docClass);
	}

	private long extRows(String table, String name, String value) {
		return jdbc.queryForObject("select count(*) from %s where ld_name = ? and ld_stringvalue = ?".formatted(table),
				Long.class, name, value);
	}

	private long versionRows(String value) {
		return extRows("ld_version_ext", CLASS, value);
	}

	private void assertNoneHolds(String word) {
		assertEquals(0, extRows("ld_document_ext", CLASS, word));
		assertEquals(0, extRows("ld_folder_ext", CLASS, word));
		assertFalse(ProfileSchema.get().classOptions().contains(word));
	}

	// List columns by Class

	private static final List<String> LAYOUT = List.of("title", "author", "size");

	@Test
	public void testARenameCarriesTheClassesColumns() throws Exception {
		ClassColumns columns = ClassColumns.get();
		columns.set("Letters", LAYOUT, admin);

		options.renameClass("Letters", "Messages", admin);

		assertEquals(Optional.of(LAYOUT), columns.of("Messages"));
		assertEquals(Optional.empty(), columns.of("Letters"));
	}

	@Test
	public void testACaseOnlyRenameCarriesTheColumns() throws Exception {
		ClassColumns columns = ClassColumns.get();
		columns.set("Letters", LAYOUT, admin);

		options.renameClass("Letters", "LETTERS", admin);

		assertEquals(Optional.of(LAYOUT), columns.of("LETTERS"));
		assertEquals(Optional.empty(), columns.of("Letters"));
	}

	@Test
	public void testARemovalRemovesTheClassesColumns() throws Exception {
		options.addClass("Temp", admin);
		ClassColumns columns = ClassColumns.get();
		columns.set("Temp", LAYOUT, admin);

		options.removeClass("Temp", admin);
		options.addClass("Temp", admin);

		assertEquals(Optional.empty(), columns.of("Temp"));
	}

	@Test
	public void testARefusedRenameLeavesTheColumns() throws Exception {
		ClassColumns columns = ClassColumns.get();
		columns.set("Letters", LAYOUT, admin);

		assertThrows(NameTaken.class, () -> options.renameClass("Letters", "pleadings", admin));

		assertEquals(Optional.of(LAYOUT), columns.of("Letters"));
	}

	/** A row left under the new word, as by an earlier Class of that name that LogicalDOC removed, gives way */
	@Test
	public void testARenameOverALeftRowCarriesTheColumns() throws Exception {
		ClassColumns columns = ClassColumns.get();
		columns.set("Letters", LAYOUT, admin);
		jdbc.update("insert into hd_class_columns (hd_docclass, hd_columns) values ('Messages', '[\"title\",\"to\"]')");

		options.renameClass("Letters", "Messages", admin);

		assertEquals(Optional.of(LAYOUT), columns.of("Messages"));
		assertEquals(Optional.empty(), columns.of("Letters"));
	}

	/** The columns' rename is the Class's transaction's: one that fails at its end leaves both rows as they were */
	@Test
	public void testARenameThatFailsLeavesTheColumns() throws Exception {
		ClassColumns columns = ClassColumns.get();
		columns.set("Letters", LAYOUT, admin);
		jdbc.update("insert into hd_class_columns (hd_docclass, hd_columns) values ('Messages', '[\"title\",\"to\"]')");
		ClassOptions.beforeCommit = () -> {
			throw new IllegalStateException("The commit fails");
		};

		try {
			assertThrows(IllegalStateException.class, () -> options.renameClass("Letters", "Messages", admin));
		} finally {
			ClassOptions.beforeCommit = null;
		}

		assertEquals(List.of("Docs", "Letters", "Pleadings"), ProfileSchema.get().classOptions());
		assertEquals(Optional.of(LAYOUT), columns.of("Letters"));
		assertEquals(Optional.of(List.of("title", "to")), columns.of("Messages"));
	}

	// Properties by Class

	@Test
	public void testARenameCarriesThePropertiesClasses() throws Exception {
		limited("Fee", "Letters", "Pleadings");

		options.renameClass("Letters", "Messages", admin);

		assertEquals(List.of("Messages", "Pleadings"), PropertyScope.get().classesOf("fee"));
	}

	@Test
	public void testARemovalTakesTheClassOffEveryProperty() throws Exception {
		options.addClass("Temp", admin);
		limited("Fee", "Letters", "Temp");
		limited("Memo", "Temp", "Pleadings");

		options.removeClass("Temp", admin);

		assertEquals(Map.of("fee", List.of("Letters"), "memo", List.of("Pleadings")), PropertyScope.get().all());
	}

	@Test
	public void testARemovalCanLeaveAPropertyWithNoClass() throws Exception {
		options.addClass("Temp", admin);
		limited("Fee", "Temp");

		options.removeClass("Temp", admin);
		options.addClass("Temp", admin);

		assertEquals(List.of(), PropertyScope.get().classesOf("fee"));
	}

	/** The properties' rename is the Class's transaction's too */
	@Test
	public void testARenameThatFailsLeavesThePropertiesClasses() throws Exception {
		limited("Fee", "Letters");
		ClassOptions.beforeCommit = () -> {
			throw new IllegalStateException("The commit fails");
		};

		try {
			assertThrows(IllegalStateException.class, () -> options.renameClass("Letters", "Messages", admin));
		} finally {
			ClassOptions.beforeCommit = null;
		}

		assertEquals(List.of("Letters"), PropertyScope.get().classesOf("fee"));
	}

	private void limited(String label, String... classes) throws Exception {
		CustomProperties.get().add(label, PropertyKind.TEXT, null, List.of(classes), admin);
	}

	private static void await(CountDownLatch latch) {
		try {
			if (!latch.await(60, TimeUnit.SECONDS))
				throw new IllegalStateException("Not released");
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new IllegalStateException(e);
		}
	}

	private static FieldRefusal assertField(String code, org.junit.function.ThrowingRunnable call) {
		FieldRefusal refused = assertThrows(FieldRefusal.class, call);
		assertFalse(refused instanceof NameTaken);
		assertEquals(code, refused.fields().get(0).code());
		assertEquals(ClassOptions.NAME_FIELD, refused.fields().get(0).name());
		return refused;
	}

	private List<String> events() {
		return jdbc.query("""
				select hd_action, hd_targetkind, hd_targetname, hd_detail from hd_admin_event
				 where hd_area = 'SETTINGS' order by hd_id
				""", (rs, n) -> "%s %s %s %s".formatted(rs.getString(1), rs.getString(2), rs.getString(3),
				rs.getString(4)));
	}
}
