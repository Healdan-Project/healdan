// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.properties;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.util.List;
import java.util.Map;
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
import com.logicaldoc.core.security.Tenant;
import com.logicaldoc.healdan.HealdanConstants;
import com.logicaldoc.healdan.HealdanRuleException;
import com.logicaldoc.healdan.admin.FieldRefusal;
import com.logicaldoc.healdan.admin.settings.FirmSettings;
import com.logicaldoc.healdan.admin.settings.FirmSettingsService;
import com.logicaldoc.healdan.profile.ListWordsTestHooks;
import com.logicaldoc.healdan.profile.ProfileSchema;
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
		assertEquals(new ClassRow("Letters", 1, 2, 2, false), rows.get(1));
		assertEquals(new ClassRow("Pleadings", 2, 1, 0, false), rows.get(2));
		assertEquals(List.of(new SubclassRow("Sub1", 0, 1), new SubclassRow("Sub2", 1, 0)),
				options.subclasses("Letters"));
		assertThrows(NotFound.class, () -> options.subclasses("Nope"));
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
		assertField(FieldRefusal.TOO_LONG, () -> options.addClass("x".repeat(256), admin));
		FieldRefusal cantKeep = assertField(FieldRefusal.INVALID, () -> options.addClass("a\u0000b", admin));
		assertTrue(cantKeep.getMessage(), cantKeep.getMessage().contains(StorableText.CANT_KEEP));
		// Taken, trimmed and without case
		NameTaken taken = assertThrows(NameTaken.class, () -> options.addClass(" LETTERS ", admin));
		assertEquals(FieldRefusal.TAKEN, taken.fields().get(0).code());
		assertEquals(ClassOptions.NAME_FIELD, taken.fields().get(0).name());
		assertEquals(List.of("Docs", "Letters", "Pleadings"), ProfileSchema.get().classOptions());
		assertEquals(List.of(), events());

		// 255 characters is the option column's length, counted as PostgreSQL counts them
		String emoji = "\uD83D\uDCC1".repeat(255);
		options.addClass(emoji, admin);
		assertTrue(ProfileSchema.get().classOptions().contains(emoji));
		options.addClass("y".repeat(255), admin);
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

		assertEquals(List.of("Motions", "Briefs"), ProfileSchema.get().subclassOptions("Pleadings"));
		assertEquals(List.of("subclass.added subclass Briefs {\"class\":{\"before\":null,\"after\":\"Pleadings\"},"
				+ "\"name\":{\"before\":null,\"after\":\"Briefs\"}}"), events());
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
		assertEquals(List.of("Sub1", "Sub2"), ProfileSchema.get().subclassOptions("LETTERS"));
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
		SearchFolderRuleDAO.get().save(new SearchFolderRule(search.getId(), 7, false, Kind.ALL, "Letters", "Sub1"));
		HealdanSettings.get().set(HealdanSettings.CLASS_DEFAULT, "Letters");
		jdbc.update("update ld_document set ld_indexed = ? where ld_id in (?, ?)", IndexingStatus.INDEXED.ordinal(),
				filed.getId(), local.getId());
		long versionsHolding = versionRows("Letters");
		assertTrue(versionsHolding > 0);
		// Cached before the rename, as a read would have
		assertEquals("Letters", text(reload(filed), CLASS));
		assertEquals("Letters", text(reload(lettersFolder), CLASS));
		assertTrue(ProfileSchema.get().classOptions().contains("Letters"));
		assertEquals(List.of("Sub1", "Sub2"), ProfileSchema.get().subclassOptions("Letters"));

		options.renameClass("Letters", " Mail ", admin);

		// Read as the User app's lists read them, straight after
		assertEquals(List.of("Docs", "Mail", "Pleadings"), ProfileSchema.get().classOptions());
		assertEquals(List.of("Sub1", "Sub2"), ProfileSchema.get().subclassOptions("Mail"));
		assertEquals(List.of(), ProfileSchema.get().subclassOptions("Letters"));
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
		SearchFolderRuleDAO.get().save(new SearchFolderRule(search.getId(), 7, false, Kind.ALL, "Letters", "Sub1"));

		options.renameSubclass("Letters", "Sub1", "Replies", admin);

		assertEquals("Replies", text(reload(local), SUBCLASS));
		assertEquals("Letters", text(reload(local), CLASS));
		assertEquals("Sub1", jdbc.queryForObject(
				"select ld_stringvalue from ld_document_ext where ld_docid = ? and ld_name = 'docsubclass'",
				String.class, doc.getId()));
		assertEquals("Replies", SearchFolderRuleDAO.get().find(search.getId()).orElseThrow().docSubclass());
		assertEquals(List.of("Replies", "Sub2"), ProfileSchema.get().subclassOptions("Letters"));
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
		SearchFolderRuleDAO.get().save(new SearchFolderRule(search.getId(), 7, false, Kind.ALL, "Letters", null));
		HealdanSettings.get().set(HealdanSettings.CLASS_DEFAULT, "Letters");
		ClassOptions.beforeCommit = () -> {
			throw new IllegalStateException("The commit fails");
		};

		assertThrows(IllegalStateException.class, () -> options.renameClass("Letters", "Mail", admin));

		ClassOptions.beforeCommit = null;
		assertEquals(List.of("Docs", "Letters", "Pleadings"), ProfileSchema.get().classOptions());
		assertEquals(List.of("Sub1", "Sub2"), ProfileSchema.get().subclassOptions("Letters"));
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
			Future<?> renaming = pool.submit(() -> {
				options.renameClass("Letters", "Mail", admin);
				return null;
			});
			awaitALockWait();
			assertFalse(renaming.isDone());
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
			// The client checked Letters against the list before the rename, and sends it
			Future<Document> filing = pool.submit(() -> create(correspondence, "racing.txt", Map.of(CLASS, "Letters")));
			awaitALockWait();
			assertFalse(filing.isDone());
			go.countDown();

			renaming.get(60, TimeUnit.SECONDS);
			Document filed = filing.get(60, TimeUnit.SECONDS);
			assertEquals("Mail", text(reload(filed), CLASS));
		} finally {
			go.countDown();
		}
		assertNoneHolds("Letters");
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

		SearchFolderRuleDAO.get().save(new SearchFolderRule(search.getId(), 7, false, Kind.ALL, "Pleadings", "Motions"));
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
		assertEquals(List.of("Sub1", "Sub2"), ProfileSchema.get().subclassOptions("Letters"));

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
		assertEquals(List.of(), ProfileSchema.get().subclassOptions("Pleadings"));
		assertEquals(Long.valueOf(0), jdbc.queryForObject(
				"select count(*) from ld_extoption where ld_deleted = 0 and (ld_value = 'Pleadings' or ld_category = 'Pleadings')",
				Long.class));
		assertEquals(List.of("class.removed class Pleadings {\"name\":{\"before\":\"Pleadings\",\"after\":null},"
				+ "\"subclasses\":{\"before\":\"Motions\",\"after\":null}}"), events());

		// The name can be added again
		options.addClass("Pleadings", admin);
		options.removeSubclass("Letters", "Sub2", admin);
		assertEquals(List.of("Sub1"), ProfileSchema.get().subclassOptions("Letters"));
		assertEquals(3, events().size());
	}

	// Order

	@Test
	public void testReordersTheLists() throws Exception {
		options.orderClasses(List.of("Pleadings", "Docs", "Letters"), admin);
		options.orderSubclasses("Letters", List.of("Sub2", "Sub1"), admin);

		assertEquals(List.of("Pleadings", "Docs", "Letters"), ProfileSchema.get().classOptions());
		assertEquals(List.of("Sub2", "Sub1"), ProfileSchema.get().subclassOptions("Letters"));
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

	/** Waits until a session of this database waits for the lists' lock, which is what the race needs */
	private void awaitALockWait() throws InterruptedException {
		long key = ListWordsTestHooks.lockKey();
		long deadline = System.nanoTime() + TimeUnit.SECONDS.toNanos(30);
		while (System.nanoTime() < deadline) {
			Long waiting = jdbc.queryForObject("""
					select count(*) from pg_locks
					 where locktype = 'advisory' and not granted
					   and database = (select oid from pg_database where datname = current_database())
					   and ((cast(classid as bigint) << 32) | cast(objid as bigint)) = ?
					""", Long.class, key);
			if (waiting != null && waiting > 0)
				return;
			Thread.sleep(10);
		}
		throw new AssertionError("Nothing waited for the lists' lock");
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
