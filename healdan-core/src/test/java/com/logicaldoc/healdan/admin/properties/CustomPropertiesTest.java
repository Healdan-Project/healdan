// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.properties;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertThrows;
import static org.junit.Assert.assertTrue;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import org.apache.commons.lang3.StringUtils;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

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
import com.logicaldoc.core.metadata.Template;
import com.logicaldoc.core.security.Tenant;
import com.logicaldoc.healdan.HealdanConstants;
import com.logicaldoc.healdan.HealdanRuleException;
import com.logicaldoc.healdan.admin.FieldRefusal;
import com.logicaldoc.healdan.profile.ListWordsTestHooks;
import com.logicaldoc.healdan.profile.ListWords;
import com.logicaldoc.healdan.profile.NotOffered;
import com.logicaldoc.healdan.profile.ProfileSchema;
import com.logicaldoc.healdan.profile.PropertyKind;
import com.logicaldoc.healdan.profile.PropertyScope;
import com.logicaldoc.healdan.profile.ProfileTemplateLockTestHooks;
import com.logicaldoc.healdan.profile.ProfileView;
import com.logicaldoc.healdan.profile.ProfileView.ProfileField;
import com.logicaldoc.healdan.rules.AbstractRulesTestCase;
import com.logicaldoc.healdan.searchfolder.RuleCondition;
import com.logicaldoc.healdan.searchfolder.SearchFolderRule;
import com.logicaldoc.healdan.searchfolder.SearchFolderRule.Kind;
import com.logicaldoc.healdan.searchfolder.SearchFolderRuleDAO;
import com.logicaldoc.healdan.searchfolder.SearchFolderService;
import com.logicaldoc.healdan.util.CacheEvictor;
import com.logicaldoc.healdan.setting.HealdanSettings;
import com.logicaldoc.healdan.setting.SettingRules;
import com.logicaldoc.healdan.util.StorableText;
import com.logicaldoc.healdan.util.Transactions;
import com.logicaldoc.util.spring.Context;

/**
 * Settings &gt; Properties' custom properties (Admin app Stage 2 spec section 7.7, Review Focus 1 and 2): each is an
 * optional attribute of the profile, inherited from folders; its internal name is made once; a List's choices follow
 * the Class list's rules; and nothing here touches a built-in property.
 */
public class CustomPropertiesTest extends AbstractRulesTestCase {

	private static final List<String> PRIVILEGE = List.of("None", "Legal Advice", "Litigation");

	private CustomProperties properties;

	private ExecutorService pool;

	@Before
	public void createProperties() {
		properties = Context.get(CustomProperties.class);
		pool = Executors.newFixedThreadPool(2);
	}

	@After
	public void resetSeams() {
		CustomProperties.beforeCommit = null;
		ListWordsTestHooks.reset();
		ProfileTemplateLockTestHooks.reset();
		pool.shutdownNow();
	}

	// Adding

	@Test
	public void testAddPutsAnOptionalInheritedAttributeAfterTheBuiltInOnes() throws Exception {
		int lastBuiltIn = ProfileSchema.get().template().getTemplateAttributes().values().stream()
				.mapToInt(Attribute::getPosition).max().orElseThrow();

		CustomProperty added = properties.add("  Review Date ", PropertyKind.DATE, null, null, admin);

		assertEquals(new CustomProperty("reviewdate", "Review Date", PropertyKind.DATE, List.of(), 0, false, null, Map.of(), 0), added);
		Attribute attribute = ProfileSchema.get().template().getAttribute("reviewdate");
		assertNotNull(attribute);
		assertEquals("Review Date", attribute.getLabel());
		assertEquals(Attribute.Type.DATE, attribute.getType());
		assertFalse(attribute.isMandatory());
		assertFalse(attribute.isReadonly());
		assertFalse(attribute.isHidden());
		assertEquals(lastBuiltIn + 1, attribute.getPosition());
		assertTrue(ProfileSchema.get().inheritable().contains("reviewdate"));
		assertEquals(List.of(added), properties.list());
		assertEquals(List.of("property.added property Review Date {\"kind\":{\"before\":null,\"after\":\"DATE\"},"
				+ "\"label\":{\"before\":null,\"after\":\"Review Date\"},\"name\":{\"before\":null,\"after\":\"reviewdate\"}}"),
				events());

		// The next goes after it
		properties.add("Counterparty", PropertyKind.TEXT, List.of(), null, admin);
		assertEquals(lastBuiltIn + 2, ProfileSchema.get().template().getAttribute("counterparty").getPosition());
		assertEquals(List.of("reviewdate", "counterparty"),
				properties.list().stream().map(CustomProperty::name).toList());
	}

	@Test
	public void testEachKindIsOneAttributeType() throws Exception {
		Map<PropertyKind, Attribute.Type> types = Map.of(PropertyKind.TEXT, Attribute.Type.STRING, PropertyKind.NUMBER,
				Attribute.Type.DOUBLE, PropertyKind.DATE, Attribute.Type.DATE, PropertyKind.YES_NO,
				Attribute.Type.BOOLEAN, PropertyKind.LIST, Attribute.Type.STRING, PropertyKind.PERSON,
				Attribute.Type.USER);
		for (PropertyKind kind : PropertyKind.values()) {
			CustomProperty added = properties.add("Kind " + kind, kind, kind == PropertyKind.LIST ? PRIVILEGE : null,
					null,
					admin);
			Attribute attribute = ProfileSchema.get().template().getAttribute(added.name());
			assertEquals(kind.name(), types.get(kind), attribute.getType());
			assertEquals(kind.name(), kind == PropertyKind.LIST ? Attribute.EDITOR_LISTBOX : Attribute.EDITOR_DEFAULT,
					attribute.getEditor());
			assertEquals(kind, PropertyKind.of(attribute));
		}

		// A List's choices are the profile set's options, the set holding the attribute so LogicalDOC keeps them
		CustomProperty list = properties.list().stream().filter(p -> p.kind() == PropertyKind.LIST).findFirst()
				.orElseThrow();
		assertEquals(PRIVILEGE, list.choices());
		AttributeSet set = profileSet();
		Attribute attribute = ProfileSchema.get().template().getAttribute(list.name());
		assertEquals(Long.valueOf(set.getId()), attribute.getSetId());
		assertNotNull(set.getAttribute(list.name()));
		assertEquals(PRIVILEGE, AttributeOptionDAO.get().findByAttribute(set.getId(), list.name()).stream()
				.map(AttributeOption::getValue).toList());
		assertEquals(List.of(new ChoiceRow("None", 0, 0, false, 0, 0), new ChoiceRow("Legal Advice", 1, 0, false, 0, 0),
				new ChoiceRow("Litigation", 2, 0, false, 0, 0)), properties.choices(list.name()));
	}

	@Test
	public void testTheInternalNameIsMadeOnceUniqueAndNeverABuiltInOne() throws Exception {
		assertEquals("societegenerale", properties.add("Soci\u00E9t\u00E9 G\u00E9n\u00E9rale", PropertyKind.TEXT, null,
				null, admin).name());
		// A built-in property's name, made from a label no property has
		assertEquals("emailfrom2", properties.add("E-mail From", PropertyKind.TEXT, null, null, admin).name());
		// A label with no letter a name can keep
		assertEquals("property", properties.add("\u671F\u65E5", PropertyKind.DATE, null, null, admin).name());
		assertEquals("property2", properties.add("\u5099\u8003", PropertyKind.TEXT, null, null, admin).name());
		// Another property's name
		assertEquals("societegenerale2", properties.add("Societe-Generale!", PropertyKind.TEXT, null, null,
				admin).name());

		// A removed property's name stays with the values documents filed meanwhile were given, empty or not
		properties.add("Counterparty", PropertyKind.TEXT, null, null, admin);
		createWith(correspondence, "after.txt", Map.of());
		properties.remove("counterparty", admin);
		assertNull(ProfileSchema.get().template().getAttribute("counterparty"));
		assertEquals("counterparty2", properties.add("Counter Party", PropertyKind.NUMBER, null, null, admin).name());

		// A new label never changes the name
		properties.edit("counterparty2", "Other Side", null, null, admin);
		Attribute renamed = ProfileSchema.get().template().getAttribute("counterparty2");
		assertEquals("Other Side", renamed.getLabel());
		assertEquals(Attribute.Type.DOUBLE, renamed.getType());
	}

	@Test
	public void testEverythingIsCheckedBeforeAnythingIsWritten() throws Exception {
		Map<String, Attribute> before = snapshot();

		assertFields(() -> properties.add("  ", PropertyKind.TEXT, null, null, admin), "name:required");
		assertFields(() -> properties.add(null, PropertyKind.TEXT, null, null, admin), "name:required");
		assertFields(() -> properties.add("x".repeat(236), PropertyKind.TEXT, null, null, admin), "name:too-long");
		FieldRefusal cantKeep = assertFields(() -> properties.add("a\u0000b", PropertyKind.TEXT, null, null, admin),
				"name:invalid");
		assertTrue(cantKeep.getMessage(), cantKeep.getMessage().contains(StorableText.CANT_KEEP));
		assertFields(() -> properties.add("Fee", null, null, null, admin), "kind:required");
		assertFields(() -> properties.add("Fee", PropertyKind.NUMBER, List.of("1"), null, admin), "choices:invalid");
		assertFields(() -> properties.add("Privilege", PropertyKind.LIST, List.of(), null, admin), "choices:required");
		assertFields(() -> properties.add("Privilege", PropertyKind.LIST, List.of("None", " none "), null, admin),
				"choices:taken");
		assertFields(() -> properties.add("Privilege", PropertyKind.LIST, List.of("None", " "), null, admin),
				"choices:required");
		assertFields(() -> properties.add("Privilege", PropertyKind.LIST, List.of("a\u0000"), null, admin),
				"choices:invalid");
		assertFields(() -> properties.add("Privilege", PropertyKind.LIST, List.of("y".repeat(236)), null, admin),
				"choices:too-long");
		// Every field at once
		assertFields(() -> properties.add(" ", PropertyKind.LIST, List.of(), null, admin), "name:required",
				"choices:required");
		// A label another property has, built-in ones included, trimmed and in any case
		NameTaken taken = assertThrows(NameTaken.class, () -> properties.add(" CLASS ", PropertyKind.TEXT, null, null,
				admin));
		assertEquals(CustomProperties.NAME_FIELD, taken.fields().get(0).name());
		properties.add("Fee", PropertyKind.NUMBER, null, null, admin);
		assertThrows(NameTaken.class, () -> properties.add("fee ", PropertyKind.TEXT, null, null, admin));

		Map<String, Attribute> after = snapshot();
		assertEquals(1, after.size() - before.size());
		assertEquals(1, events().size());
		// 235 characters, counted as PostgreSQL counts them; and the longest choice can be removed
		CustomProperty longest = properties.add("\uD83D\uDCC1".repeat(235), PropertyKind.LIST,
				List.of("\uD83D\uDCC1".repeat(235)), null, admin);
		properties.remove(longest.name(), admin);
	}

	// Values

	@Test
	public void testADocumentShowsItAndAFolderValueReachesWhatsFiledInIt() throws Exception {
		CustomProperty counterparty = properties.add("Counterparty", PropertyKind.TEXT, null, null, admin);
		properties.add("Privilege", PropertyKind.LIST, PRIVILEGE, null, admin);

		setFolderValue(documents, counterparty.name(), "Acme Ltd");
		Document filed = createWith(documents, "filed.txt", Map.of("privilege", "Litigation"));

		ProfileField inherited = field(ProfileView.get().forDocument(reload(filed)), counterparty.name());
		assertEquals("Acme Ltd", inherited.value());
		assertEquals(ProfileView.Source.INHERITED, inherited.source());
		assertEquals(Long.valueOf(documents.getId()), inherited.inheritedFromId());
		assertFalse(inherited.required());
		assertTrue(inherited.editable());
		ProfileField privilege = field(ProfileView.get().forDocument(reload(filed)), "privilege");
		assertEquals("Litigation", privilege.value());
		assertEquals(ProfileView.Source.LOCAL, privilege.source());
		assertEquals(PRIVILEGE, privilege.options().stream().map(ProfileView.Option::value).toList());
		ProfileField onNew = field(ProfileView.get().forNewDocument(documents.getId(), alice), counterparty.name());
		assertEquals("Acme Ltd", onNew.value());

		// A folder's change passes down to what's filed in it
		setFolderValue(documents, counterparty.name(), "Beta plc");
		awaitAsyncWork();
		assertEquals("Beta plc", text(reload(filed), counterparty.name()));
		assertEquals(1, find("counterparty").documentsWithValue());
		assertEquals(1, find("privilege").documentsWithValue());
		assertEquals(1, properties.choices("privilege").get(2).documents());
	}

	// Editing

	@Test
	public void testAnEditChangesTheLabelAndChoicesNeverTheNameOrKind() throws Exception {
		properties.add("Privilege", PropertyKind.LIST, PRIVILEGE, null, admin);

		CustomProperty edited = properties.edit("privilege", " Privileged ", List.of(ChoiceEdit.keep("Litigation"),
				ChoiceEdit.keep("None"), ChoiceEdit.add(" Common Interest "), ChoiceEdit.keep("Legal Advice")), null, admin);

		assertEquals(new CustomProperty("privilege", "Privileged", PropertyKind.LIST,
				List.of("Litigation", "None", "Common Interest", "Legal Advice"), 0, false, null, Map.of(), 0), edited);
		Attribute attribute = ProfileSchema.get().template().getAttribute("privilege");
		assertEquals(Attribute.Type.STRING, attribute.getType());
		assertEquals(Attribute.EDITOR_LISTBOX, attribute.getEditor());
		assertEquals("Privileged", attribute.getLabel());
		assertEquals(List.of("Litigation", "None", "Common Interest", "Legal Advice"),
				field(ProfileView.get().forNewDocument(documents.getId(), alice), "privilege").options().stream()
						.map(ProfileView.Option::value).toList());
		assertEquals(("property.changed property Privileged {\"choices\":{\"before\":\"None, Legal Advice, Litigation\","
				+ "\"after\":\"Litigation, None, Common Interest, Legal Advice\"},"
				+ "\"label\":{\"before\":\"Privilege\",\"after\":\"Privileged\"}}"), events().get(1));

		// Nothing changed: nothing recorded
		properties.edit("privilege", "Privileged", null, null, admin);
		assertEquals(2, events().size());
		// A choice is only a List's
		CustomProperty fee = properties.add("Fee", PropertyKind.NUMBER, null, null, admin);
		assertFields(() -> properties.edit(fee.name(), "Fee", List.of(ChoiceEdit.add("1")), null, admin),
				"choices:invalid");
		assertThrows(NotFound.class, () -> properties.edit("nope", "Nope", null, null, admin));
		assertThrows(NotFound.class,
				() -> properties.edit("privilege", "Privileged", List.of(ChoiceEdit.keep("Gone")), null, admin));
		assertFields(() -> properties.edit("privilege", "Privileged", List.of(), null, admin), "choices:required");
	}

	/**
	 * Remove is offered only when nothing holds a value (spec section 7.7): each property and choice says whether
	 * anything does, a folder or the Trash too, though its count is of live documents only, and the removal agrees
	 */
	@Test
	public void testEachRowSaysWhetherAnythingHoldsAValueOrChoice() throws Exception {
		CustomProperty fee = properties.add("Fee", PropertyKind.NUMBER, null, null, admin);
		properties.add("Memo", PropertyKind.TEXT, null, null, admin);
		properties.add("Privilege", PropertyKind.LIST, PRIVILEGE, null, admin);
		// Fee only in the Trash; Privilege's Litigation only on a folder
		Document trashed = createWith(correspondence, "t.txt", Map.of(fee.name(), 12.5));
		documentDao.delete(trashed.getId(), documentHistory(admin));
		setFolderValue(fx.folder(documents, "Disputes"), "privilege", "Litigation");

		assertEquals(List.of(new CustomProperty("fee", "Fee", PropertyKind.NUMBER, List.of(), 0, true, null, Map.of("Docs", 1L), 0),
				new CustomProperty("memo", "Memo", PropertyKind.TEXT, List.of(), 0, false, null, Map.of(), 0),
				new CustomProperty("privilege", "Privilege", PropertyKind.LIST, PRIVILEGE, 0, true, null,
						Map.of("Docs", 1L), 0)),
						properties.list());
		assertEquals(List.of(new ChoiceRow("None", 0, 0, false, 0, 0), new ChoiceRow("Legal Advice", 1, 0, false, 0, 0),
				new ChoiceRow("Litigation", 2, 0, true, 0, 0)), properties.choices("privilege"));
		assertTrue(properties.edit("privilege", "Privilege", null, null, admin).held());

		assertThrows(InUse.class, () -> properties.remove("fee", admin));
		assertThrows(InUse.class, () -> properties.edit("privilege", "Privilege",
				List.of(ChoiceEdit.keep("None"), ChoiceEdit.keep("Legal Advice")), null, admin));
		properties.edit("privilege", "Privilege", List.of(ChoiceEdit.keep("None"), ChoiceEdit.keep("Litigation")), null,
				admin);
		properties.remove("memo", admin);
	}

	/**
	 * Review finding M7: a property change racing another store of the profile's template, which a Settings &gt; Firm
	 * save of the matter's label makes (here outside Settings' lock, as the Classic Interface's save does), finds the
	 * template's row taken, tries again, and then makes its change on the template as stored, never a fault, and neither
	 * change is lost; no statement waits for the row
	 */
	@Test
	public void testAChangeRacingAnotherStoreOfTheTemplateWaitsForIt() throws Exception {
		CountDownLatch stored = new CountDownLatch(1);
		CountDownLatch release = new CountDownLatch(1);
		Future<?> other = holdingTheTemplate("Case", stored, release);
		assertTrue(stored.await(30, TimeUnit.SECONDS));
		CountDownLatch tried = new CountDownLatch(1);
		ProfileTemplateLockTestHooks.onBusy(tried::countDown);

		Future<CustomProperty> added = pool.submit(() -> properties.add("Fee", PropertyKind.NUMBER, null, null, admin));
		// The add finds the template's row taken by the other store, and waits for it without a waiting statement
		assertTrue(tried.await(30, TimeUnit.SECONDS));
		assertEquals(0, rowLockWaits());
		release.countDown();
		other.get(30, TimeUnit.SECONDS);

		assertEquals("fee", added.get(30, TimeUnit.SECONDS).name());
		Template template = ProfileSchema.get().template();
		assertNotNull(template.getAttribute("fee"));
		assertEquals("Case", template.getAttribute(HealdanConstants.ATTR_MATTER).getLabel());
		assertEquals(1, events().size());
	}

	/**
	 * A save of the matter's label whose transaction read the template before it took the row (Settings &gt; Firm's
	 * save reads it to compare the label) stores the template as it is once the row is its own, not its session's copy
	 * from before: a property added in between is kept, and the save is no fault (final review of Phase 3, item 13)
	 */
	@Test
	public void testALabelSaveThatReadTheTemplateEarlierKeepsAPropertyAddedSince() throws Exception {
		TransactionTemplate transaction = new TransactionTemplate(Context.get(PlatformTransactionManager.class));
		Transactions.run(transaction, () -> {
			// Read in the save's session, as its own check of the label reads it
			assertNull(ProfileSchema.get().template().getAttribute("fee"));
			try {
				pool.submit(() -> properties.add("Fee", PropertyKind.NUMBER, null, null, admin)).get(30,
						TimeUnit.SECONDS);
			} catch (Exception e) {
				throw new IllegalStateException(e);
			}
			SettingRules.labelMatterAttribute("Case");
			return null;
		});

		Template template = ProfileSchema.get().template();
		assertNotNull(template.getAttribute("fee"));
		assertEquals("Case", template.getAttribute(HealdanConstants.ATTR_MATTER).getLabel());
	}

	/** A change that finds the template's row taken throughout its short wait gives up, changing nothing */
	@Test
	public void testAChangeGivesUpWhileTheTemplateStaysTaken() throws Exception {
		CountDownLatch stored = new CountDownLatch(1);
		CountDownLatch release = new CountDownLatch(1);
		Future<?> other = holdingTheTemplate("Case", stored, release);
		assertTrue(stored.await(30, TimeUnit.SECONDS));
		ProfileTemplateLockTestHooks.waitFor(java.time.Duration.ofMillis(300));
		try {
			Busy busy = assertThrows(Busy.class, () -> properties.add("Fee", PropertyKind.NUMBER, null, null, admin));
			// Its cause, not the lists' (final review of Phase 3, item 4)
			assertEquals(Busy.SAVING, busy.getMessage());
		} finally {
			release.countDown();
			other.get(30, TimeUnit.SECONDS);
		}
		assertNull(ProfileSchema.get().template().getAttribute("fee"));
		assertEquals("Case", ProfileSchema.get().template().getAttribute(HealdanConstants.ATTR_MATTER).getLabel());
		assertEquals(List.of(), events());
	}

	/**
	 * Review finding 1 (Task 12): while a change holds the template's row until its commit, a document or folder that
	 * names the template can still be made, as its foreign key's lock on the row is one the change's doesn't exclude;
	 * a filing that never shares the lists' lock must never wait for a property change
	 */
	@Test
	public void testAHeldChangeLetsAFolderNamingTheTemplateBeMade() throws Exception {
		CountDownLatch holding = new CountDownLatch(1);
		CountDownLatch release = new CountDownLatch(1);
		CustomProperties.beforeCommit = () -> {
			holding.countDown();
			try {
				release.await(30, TimeUnit.SECONDS);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
		};
		Future<CustomProperty> added = pool.submit(() -> properties.add("Fee", PropertyKind.NUMBER, null, null, admin));
		try {
			assertTrue(holding.await(30, TimeUnit.SECONDS));
			long templateId = HealdanSettings.get().profileTemplateId();
			Future<?> made = pool.submit(() -> insertFolderNaming(templateId));
			// It doesn't wait for the change's commit
			made.get(10, TimeUnit.SECONDS);
		} finally {
			release.countDown();
		}
		assertEquals("fee", added.get(30, TimeUnit.SECONDS).name());
	}

	/**
	 * Review finding 2 (Task 12): the Classic Interface's save of the matter's label, which takes no Settings lock,
	 * coming while a property change holds the template finds its row taken, waits, and then labels the template as
	 * the change left it, so the property isn't lost
	 */
	@Test
	public void testClassicsLabelAfterAChangeKeepsTheChange() throws Exception {
		CountDownLatch holding = new CountDownLatch(1);
		CountDownLatch release = new CountDownLatch(1);
		CustomProperties.beforeCommit = () -> {
			holding.countDown();
			try {
				release.await(30, TimeUnit.SECONDS);
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
		};
		Future<CustomProperty> added = pool.submit(() -> properties.add("Fee", PropertyKind.NUMBER, null, null, admin));
		Future<?> labelled;
		try {
			assertTrue(holding.await(30, TimeUnit.SECONDS));
			CountDownLatch tried = new CountDownLatch(1);
			ProfileTemplateLockTestHooks.onBusy(tried::countDown);
			// As the Classic Interface's save calls it: in no transaction of its own
			labelled = pool.submit(() -> {
				SettingRules.labelMatterAttribute("Case");
				return null;
			});
			assertTrue(tried.await(30, TimeUnit.SECONDS));
			assertEquals(0, rowLockWaits());
		} finally {
			release.countDown();
		}
		added.get(30, TimeUnit.SECONDS);
		labelled.get(30, TimeUnit.SECONDS);

		Template template = ProfileSchema.get().template();
		assertNotNull(template.getAttribute("fee"));
		assertEquals("Case", template.getAttribute(HealdanConstants.ATTR_MATTER).getLabel());
	}

	/** Another store of the template, held open after it wrote, as a save that hasn't committed yet */
	private Future<?> holdingTheTemplate(String label, CountDownLatch stored, CountDownLatch release) {
		TransactionTemplate transaction = new TransactionTemplate(Context.get(PlatformTransactionManager.class));
		return pool.submit(() -> Transactions.run(transaction, () -> {
			SettingRules.labelMatterAttribute(label);
			stored.countDown();
			try {
				assertTrue(release.await(30, TimeUnit.SECONDS));
			} catch (InterruptedException e) {
				Thread.currentThread().interrupt();
			}
			return null;
		}));
	}

	/**
	 * Makes a folder that names the template, as a filing's insert does, on a connection of its own, and rolls it back:
	 * a copy of a folder's row, every column as it is but the id, the name and the template
	 */
	private void insertFolderNaming(long templateId) {
		TransactionTemplate transaction = new TransactionTemplate(Context.get(PlatformTransactionManager.class));
		transaction.execute(status -> {
			List<String> columns = jdbc.queryForList("""
					select column_name from information_schema.columns
					 where table_schema = current_schema() and table_name = 'ld_folder' order by ordinal_position
					""", String.class);
			long id = jdbc.queryForObject("select max(ld_id) + 1000 from ld_folder", Long.class);
			String values = String.join(", ", columns.stream().map(column -> switch (column) {
			case "ld_id" -> Long.toString(id);
			case "ld_name" -> "'Made " + id + "'";
			case "ld_templateid" -> Long.toString(templateId);
			default -> column;
			}).toList());
			jdbc.update("insert into ld_folder (%s) select %s from ld_folder where ld_id = ?"
					.formatted(String.join(", ", columns), values), documents.getId());
			status.setRollbackOnly();
			return null;
		});
	}

	/** @return how many of this test database's statements wait for a row's lock */
	private long rowLockWaits() {
		return jdbc.queryForObject("""
				select count(*) from pg_stat_activity
				 where datname = current_database() and wait_event_type = 'Lock' and wait_event in ('transactionid', 'tuple')
				""", Long.class);
	}

	/** Review finding M3: an edit's choices that aren't choices are refused on the field, never a fault */
	@Test
	public void testAnEditsChoicesAreRefusedOnTheFieldNeverAFault() throws Exception {
		properties.add("Privilege", PropertyKind.LIST, PRIVILEGE, null, admin);

		assertFields(() -> properties.edit("privilege", "Privilege",
				java.util.Arrays.asList(ChoiceEdit.keep("None"), null), null, admin), "choices:invalid");
		assertFields(() -> properties.edit("privilege", "Privilege",
				List.of(ChoiceEdit.keep("None"), new ChoiceEdit("None", "Nil")), null, admin), "choices:invalid");
		assertFields(() -> properties.add("Status", PropertyKind.LIST, java.util.Arrays.asList("Open", null), null,
				admin),
				"choices:required");
		assertEquals(PRIVILEGE, find("privilege").choices());
		assertEquals(1, events().size());
	}

	/** Review Focus 2: a renamed choice carries every holder, the Trash's and a workspace template's included */
	@Test
	public void testARenamedChoiceCarriesItsHolders() throws Exception {
		properties.add("Privilege", PropertyKind.LIST, PRIVILEGE, null, admin);
		Folder disputes = fx.folder(documents, "Disputes");
		setFolderValue(disputes, "privilege", "Litigation");
		setFolderValue(template, "privilege", "Litigation");
		Document filed = createWith(disputes, "filed.txt", Map.of());
		Document local = createWith(correspondence, "local.txt", Map.of("privilege", "Litigation"));
		Document trashed = createWith(correspondence, "trashed.txt", Map.of("privilege", "Litigation"));
		documentDao.delete(trashed.getId(), documentHistory(admin));
		// A Class of the same word isn't this list's
		jdbc.update("update ld_document_ext set ld_stringvalue = 'Litigation' where ld_docid = ? and ld_name = 'docclass'",
				doc.getId());
		CacheEvictor.get().evictDocuments(List.of(doc.getId()));
		jdbc.update("update ld_document set ld_indexed = ? where ld_id in (?, ?)", IndexingStatus.INDEXED.ordinal(),
				filed.getId(), local.getId());
		long versionsHolding = extRows("ld_version_ext", "privilege", "Litigation");
		assertTrue(versionsHolding > 0);
		// Cached before the rename
		assertEquals("Litigation", text(reload(filed), "privilege"));
		assertEquals("Litigation", text(reload(disputes), "privilege"));

		properties.edit("privilege", "Privilege", List.of(ChoiceEdit.keep("None"), ChoiceEdit.keep("Legal Advice"),
				new ChoiceEdit("Litigation", " Disputes ")), null, admin);

		assertEquals(List.of("None", "Legal Advice", "Disputes"), find("privilege").choices());
		assertEquals("Disputes", text(reload(filed), "privilege"));
		assertEquals("Disputes", text(reload(local), "privilege"));
		assertEquals("Disputes", text(reload(disputes), "privilege"));
		assertEquals("Disputes", text(reload(template), "privilege"));
		assertEquals("Litigation", text(reload(doc), HealdanConstants.ATTR_DOCCLASS));
		assertEquals(0, extRows("ld_document_ext", "privilege", "Litigation"));
		assertEquals(0, extRows("ld_folder_ext", "privilege", "Litigation"));
		assertEquals(versionsHolding, extRows("ld_version_ext", "privilege", "Litigation"));
		for (Document d : List.of(filed, local))
			assertEquals(Integer.valueOf(IndexingStatus.TO_INDEX.ordinal()), jdbc.queryForObject(
					"select ld_indexed from ld_document where ld_id = ?", Integer.class, d.getId()));
		long folders = jdbc.queryForObject("""
				select count(*) from ld_folder_ext e join ld_folder f on f.ld_id = e.ld_folderid
				 where e.ld_name = 'privilege' and e.ld_stringvalue = 'Disputes' and f.ld_deleted = 0
				""", Long.class);
		assertTrue(folders >= 2);
		assertEquals(("property.changed property Privilege {\"choices\":{\"before\":\"None, Legal Advice, Litigation\","
				+ "\"after\":\"None, Legal Advice, Disputes\"},\"documents\":{\"before\":null,\"after\":\"2\"},"
				+ "\"folders\":{\"before\":null,\"after\":\"%d\"},\"inTrash\":{\"before\":null,\"after\":\"1\"},"
				+ "\"renamed\":{\"before\":\"Litigation\",\"after\":\"Disputes\"},"
				+ "\"searchFolders\":{\"before\":null,\"after\":\"0\"}}").formatted(folders),
				events().get(1));

		// The Trash's document comes back with the new word
		documentDao.restore(trashed.getId(), correspondence.getId(), documentHistory(admin));
		awaitAsyncWork();
		assertEquals("Disputes", text(reload(trashed), "privilege"));
	}

	/** Choices are unique in their List, trimmed and in any case; two Lists may share one */
	@Test
	public void testChoicesAreUniqueInTheirListOnly() throws Exception {
		properties.add("Privilege", PropertyKind.LIST, PRIVILEGE, null, admin);
		properties.add("Status", PropertyKind.LIST, List.of("Open", "None"), null, admin);
		int recorded = events().size();

		// A rename to another choice's name, in any case, would merge them: refused, as a swap is
		assertFields(() -> properties.edit("privilege", "Privilege", List.of(new ChoiceEdit("None", " litigation"),
				ChoiceEdit.keep("Legal Advice"), ChoiceEdit.keep("Litigation")), null, admin), "choices:taken");
		NameTaken merge = assertThrows(NameTaken.class, () -> properties.edit("privilege", "Privilege",
				List.of(new ChoiceEdit("None", " litigation"), ChoiceEdit.keep("Legal Advice")), null, admin));
		assertEquals(CustomProperties.CHOICES_FIELD, merge.fields().get(0).name());
		assertThrows(NameTaken.class, () -> properties.edit("privilege", "Privilege", List.of(
				new ChoiceEdit("None", "Litigation"), ChoiceEdit.keep("Legal Advice"), new ChoiceEdit("Litigation", "None")), null,
				admin));
		assertThrows(NameTaken.class, () -> properties.edit("privilege", "Privilege",
				List.of(ChoiceEdit.keep("None"), ChoiceEdit.keep("Legal Advice"), ChoiceEdit.add("LITIGATION")), null, admin));
		// A choice named twice
		assertThrows(HealdanRuleException.class, () -> properties.edit("privilege", "Privilege",
				List.of(ChoiceEdit.keep("None"), new ChoiceEdit("None", "Nil")), null, admin));
		assertEquals(PRIVILEGE, find("privilege").choices());
		assertEquals(recorded, events().size());

		// A change of case is a rename
		properties.edit("privilege", "Privilege",
				List.of(new ChoiceEdit("None", "NONE"), ChoiceEdit.keep("Legal Advice"), ChoiceEdit.keep("Litigation")), null,
				admin);
		assertEquals(List.of("NONE", "Legal Advice", "Litigation"), find("privilege").choices());
		assertEquals(List.of("Open", "None"), find("status").choices());
	}

	/** Review Focus 2: a choice held only in the Trash can't be removed, and the refusal says so */
	@Test
	public void testAHeldChoiceCantBeRemovedTrashIncluded() throws Exception {
		properties.add("Privilege", PropertyKind.LIST, PRIVILEGE, null, admin);
		Document trashed = createWith(correspondence, "t.txt", Map.of("privilege", "Legal Advice"));
		documentDao.delete(trashed.getId(), documentHistory(admin));
		setFolderValue(template, "privilege", "Litigation");
		int recorded = events().size();

		InUse inTrash = assertThrows(InUse.class, () -> properties.edit("privilege", "Privilege",
				List.of(ChoiceEdit.keep("None"), ChoiceEdit.keep("Litigation")), null, admin));
		assertEquals(new WordUse(0, 0, 0, 1), inTrash.use());
		assertEquals("Choice Legal Advice of Privilege can't be removed: 1 item in the Trash holds it.",
				inTrash.getMessage());
		InUse byFolder = assertThrows(InUse.class, () -> properties.edit("privilege", "Privilege",
				List.of(ChoiceEdit.keep("None"), ChoiceEdit.keep("Legal Advice")), null, admin));
		assertEquals(new WordUse(0, 1, 0, 0), byFolder.use());
		assertEquals(PRIVILEGE, find("privilege").choices());
		assertEquals(recorded, events().size());

		properties.edit("privilege", "Privilege", List.of(ChoiceEdit.keep("Legal Advice"),
				ChoiceEdit.keep("Litigation")), null,
				admin);
		assertEquals(List.of("Legal Advice", "Litigation"), find("privilege").choices());
		// Its name can come back
		properties.edit("privilege", "Privilege", List.of(ChoiceEdit.keep("Legal Advice"),
				ChoiceEdit.keep("Litigation"),
				ChoiceEdit.add("None")), null, admin);
		assertEquals(PRIVILEGE.size(), find("privilege").choices().size());
	}

	/** Review Focus 2: a choice no list offers and nothing holds can't be filed, as a Class can't */
	@Test
	public void testAChoiceNoListOffersIsRefusedWhereAStoreBringsIt() throws Exception {
		properties.add("Privilege", PropertyKind.LIST, PRIVILEGE, null, admin);

		refusedOn("privilege", () -> createWith(correspondence, "ghost.txt", Map.of("privilege", "Ghost")));
		assertEquals(0, documentsNamed("ghost.txt"));
		Document edited = createWith(correspondence, "edited.txt", Map.of("privilege", "None"));
		refusedOn("privilege", () -> edit(edited, Map.of("privilege", "Ghost")));
		assertEquals("None", text(reload(edited), "privilege"));
		Folder folder = fx.folder(documents, "Ghostly");
		refusedOn("privilege", () -> setFolderValue(folder, "privilege", "Ghost"));

		// A word the firm still holds is no new word; one left as it was isn't checked
		jdbc.update("update ld_folder_ext set ld_stringvalue = 'Legacy' where ld_folderid = ? and ld_name = 'privilege'",
				folder.getId());
		CacheEvictor.get().evictFolders(List.of(folder.getId()));
		Document inherits = createWith(folder, "inherits.txt", Map.of());
		assertEquals("Legacy", text(reload(inherits), "privilege"));
		edit(inherits, Map.of(HealdanConstants.ATTR_COMMENTS, "Seen"));
		assertEquals("Legacy", text(reload(inherits), "privilege"));

		// A renamed choice is followed while remembered, refused after a restart
		properties.edit("privilege", "Privilege", List.of(ChoiceEdit.keep("None"), ChoiceEdit.keep("Legal Advice"),
				new ChoiceEdit("Litigation", "Disputes")), null, admin);
		Document followed = createWith(correspondence, "followed.txt", Map.of("privilege", "Litigation"));
		assertEquals("Disputes", text(reload(followed), "privilege"));
		ListWordsTestHooks.forgetRenames();
		refusedOn("privilege", () -> createWith(correspondence, "stale.txt", Map.of("privilege", "Litigation")));
	}

	/**
	 * The check of a store's choices reads the template its caller holds, the one just stamped on the object, not the
	 * profile's again on every store (final review of Phase 3, item 14)
	 */
	@Test
	public void testAStoresChoicesAreCheckedAgainstTheTemplateItsCallerHolds() throws Exception {
		properties.add("Privilege", PropertyKind.LIST, PRIVILEGE, null, admin);
		Document vo = documentVO(correspondence, "given.txt");
		vo.setValue("privilege", "Ghost");
		Template held = ProfileSchema.get().template();

		refusedOn("privilege", () -> ListWords.get().checkChoices(vo, held, name -> null, correspondence.getId()));
		// A template with no List property brings nothing to check
		ListWords.get().checkChoices(vo, new Template(), name -> null, correspondence.getId());
	}

	/** Review Focus 2: a filing that comes during a choice's rename waits for it, then files the new word */
	@Test(timeout = 120_000)
	public void testAFilingBehindAChoiceRenameEndsWithTheNewWord() throws Exception {
		properties.add("Privilege", PropertyKind.LIST, PRIVILEGE, null, admin);
		CountDownLatch held = new CountDownLatch(1);
		CountDownLatch go = new CountDownLatch(1);
		CountDownLatch writeWaits = new CountDownLatch(1);
		CustomProperties.beforeCommit = () -> {
			held.countDown();
			await(go);
		};
		ListWordsTestHooks.onBusyShare(writeWaits::countDown);
		Future<?> renaming = pool.submit(() -> properties.edit("privilege", "Privilege",
				List.of(ChoiceEdit.keep("None"),
				ChoiceEdit.keep("Legal Advice"), new ChoiceEdit("Litigation", "Disputes")), null, admin));
		try {
			assertTrue(held.await(30, TimeUnit.SECONDS));
			CustomProperties.beforeCommit = null;
			Future<Document> filing = pool.submit(
					() -> create(correspondence, "racing.txt", Map.of("privilege", "Litigation")));
			assertTrue("The filing didn't wait for the rename", writeWaits.await(30, TimeUnit.SECONDS));
			assertFalse(filing.isDone());
			go.countDown();
			renaming.get(60, TimeUnit.SECONDS);
			Document filed = filing.get(60, TimeUnit.SECONDS);
			awaitAsyncWork();
			assertEquals("Disputes", text(reload(filed), "privilege"));
		} finally {
			go.countDown();
		}
	}

	// Removing

	@Test
	public void testRemoveIsRefusedWhileAnythingHoldsAValue() throws Exception {
		CustomProperty fee = properties.add("Fee", PropertyKind.NUMBER, null, null, admin);
		properties.add("Privilege", PropertyKind.LIST, PRIVILEGE, null, admin);
		Document holder = createWith(correspondence, "fee.txt", Map.of(fee.name(), 12.5));
		setFolderValue(template, "privilege", "None");
		int recorded = events().size();

		InUse byDocument = assertThrows(InUse.class, () -> properties.remove(fee.name(), admin));
		assertEquals(new WordUse(1, 0, 0, 0), byDocument.use());
		assertEquals("Property Fee can't be removed: 1 document holds it.", byDocument.getMessage());
		InUse byFolder = assertThrows(InUse.class, () -> properties.remove("privilege", admin));
		assertEquals(new WordUse(0, 1, 0, 0), byFolder.use());
		documentDao.delete(holder.getId(), documentHistory(admin));
		InUse inTrash = assertThrows(InUse.class, () -> properties.remove(fee.name(), admin));
		assertEquals(new WordUse(0, 0, 0, 1), inTrash.use());
		assertEquals(recorded, events().size());
		assertNotNull(ProfileSchema.get().template().getAttribute(fee.name()));

		setFolderValue(template, "privilege", "");
		properties.remove("privilege", admin);

		assertNull(ProfileSchema.get().template().getAttribute("privilege"));
		assertNull(profileSet().getAttribute("privilege"));
		assertEquals(List.of(), AttributeOptionDAO.get().findByAttribute(profileSet().getId(), "privilege"));
		assertEquals(Long.valueOf(0), jdbc.queryForObject(
				"select count(*) from hd_local_value where hd_attribute = 'privilege'", Long.class));
		assertFalse(ProfileSchema.get().inheritable().contains("privilege"));
		assertEquals(List.of("fee"), properties.list().stream().map(CustomProperty::name).toList());
		assertEquals("property.removed property Privilege {\"choices\":{\"before\":\"None, Legal Advice, Litigation\","
				+ "\"after\":null},\"kind\":{\"before\":\"LIST\",\"after\":null},\"label\":{\"before\":\"Privilege\","
				+ "\"after\":null},\"name\":{\"before\":\"privilege\",\"after\":null}}", events().get(recorded));
		// Filing goes on
		createWith(correspondence, "after.txt", Map.of());
		assertThrows(NotFound.class, () -> properties.remove("privilege", admin));
		// Its choices are gone for good, so no later store of the set renames them again, and its name stays taken
		assertEquals(Long.valueOf(0), jdbc.queryForObject(
				"select count(*) from ld_extoption where ld_attribute = 'privilege'", Long.class));
		assertEquals("privilege2", properties.add("Privilege", PropertyKind.LIST, List.of("None"), null, admin).name());
	}

	// Order

	@Test
	public void testReordersTheCustomPropertiesAfterTheBuiltInOnes() throws Exception {
		int lastBuiltIn = ProfileSchema.get().template().getTemplateAttributes().values().stream()
				.mapToInt(Attribute::getPosition).max().orElseThrow();
		properties.add("Fee", PropertyKind.NUMBER, null, null, admin);
		properties.add("Counterparty", PropertyKind.TEXT, null, null, admin);
		properties.add("Review Date", PropertyKind.DATE, null, null, admin);
		int recorded = events().size();

		properties.order(List.of("reviewdate", "fee", "counterparty"), admin);

		assertEquals(List.of("reviewdate", "fee", "counterparty"),
				properties.list().stream().map(CustomProperty::name).toList());
		assertEquals(lastBuiltIn + 1, ProfileSchema.get().template().getAttribute("reviewdate").getPosition());
		assertEquals(lastBuiltIn + 3, ProfileSchema.get().template().getAttribute("counterparty").getPosition());
		assertEquals("property.reordered property null {\"order\":{\"before\":\"Fee, Counterparty, Review Date\","
				+ "\"after\":\"Review Date, Fee, Counterparty\"}}", events().get(recorded));

		assertThrows(HealdanRuleException.class, () -> properties.order(List.of("fee", "counterparty"), admin));
		assertThrows(HealdanRuleException.class,
				() -> properties.order(List.of("fee", "fee", "counterparty"), admin));
		properties.order(List.of("reviewdate", "fee", "counterparty"), admin);
		assertEquals(recorded + 1, events().size());
	}

	// Built in

	/** Review Focus 1 and 2: nothing here takes a built-in property's name, and the seeds' attributes stay as they were */
	@Test
	public void testNoCallTouchesABuiltInProperty() throws Exception {
		Map<String, Attribute> before = builtInSnapshot();
		List<String> classes = ProfileSchema.get().classOptions();

		for (String name : ProfileSchema.get().builtIn()) {
			assertThrows(name, BuiltIn.class, () -> properties.edit(name, "Other", null, null, admin));
			assertThrows(name, BuiltIn.class, () -> properties.edit(name, "Other", List.of(ChoiceEdit.add("X")), null,
					admin));
			assertThrows(name, BuiltIn.class, () -> properties.remove(name, admin));
			assertThrows(name, BuiltIn.class, () -> properties.order(List.of(name), admin));
		}
		CustomProperty fee = properties.add("Fee", PropertyKind.NUMBER, null, null, admin);
		properties.add("Privilege", PropertyKind.LIST, PRIVILEGE, null, admin);
		assertThrows(BuiltIn.class, () -> properties.order(List.of("privilege", HealdanConstants.ATTR_CLIENT, "fee"),
				admin));
		properties.edit("privilege", "Privileged", List.of(ChoiceEdit.keep("None"), new ChoiceEdit("Litigation",
				"Disputes")), null,
				admin);
		properties.order(List.of("privilege", "fee"), admin);
		properties.remove(fee.name(), admin);
		properties.remove("privilege", admin);

		assertEquals(before, builtInSnapshot());
		assertEquals(classes, ProfileSchema.get().classOptions());
		assertEquals(List.of(), properties.list());
	}

	@Test
	public void testBuiltInListsEachOfTheProfilesOwnWithWhereItsValueComesFrom() throws Exception {
		List<BuiltInProperty> builtIn = properties.builtIn();

		assertEquals(ProfileSchema.get().builtIn(), builtIn.stream().map(BuiltInProperty::name).toList());
		Map<String, String> sources = new LinkedHashMap<>();
		builtIn.forEach(p -> sources.put(p.name(), p.source()));
		assertEquals(BuiltInProperty.SOURCE_MATTER, sources.get(HealdanConstants.ATTR_CLIENT));
		assertEquals(BuiltInProperty.SOURCE_MATTER, sources.get(HealdanConstants.ATTR_MATTER));
		assertEquals(BuiltInProperty.SOURCE_CLASS, sources.get(HealdanConstants.ATTR_DOCCLASS));
		assertEquals(BuiltInProperty.SOURCE_SUBCLASS, sources.get(HealdanConstants.ATTR_DOCSUBCLASS));
		assertEquals(BuiltInProperty.SOURCE_FILER, sources.get(HealdanConstants.ATTR_AUTHOR));
		assertEquals(BuiltInProperty.SOURCE_FILER, sources.get(HealdanConstants.ATTR_TYPIST));
		assertEquals(BuiltInProperty.SOURCE_TYPED, sources.get(HealdanConstants.ATTR_COMMENTS));
		assertEquals(BuiltInProperty.SOURCE_LEGACY, sources.get(HealdanConstants.ATTR_LEGACYDOCNUM));
		assertEquals(BuiltInProperty.SOURCE_EMAIL, sources.get(HealdanConstants.ATTR_EMAILMESSAGEID));
		assertEquals(BuiltInProperty.SOURCE_EMAIL, sources.get(HealdanConstants.ATTR_EMAILSUBJECT));
		assertEquals(
				List.of("emailfrom", "emailto", "emailcc", "emailsubject", "emailsent", "emailreceived", "emailmessageid"),
				builtIn.stream().filter(BuiltInProperty::emailsOnly).map(BuiltInProperty::name).toList());
		Template template = ProfileSchema.get().template();
		for (BuiltInProperty p : builtIn)
			assertEquals(template.getAttribute(p.name()).getLabel(), p.label());
		// Every attribute the profile's rules name is a built-in one
		Template profile = ProfileSchema.get().template();
		assertTrue(ProfileSchema.get().builtIn().containsAll(profile.getAttributeNames()));
	}

	/** A change that fails at its end changes nothing: the template, the set, the options and the record */
	@Test
	public void testAChangeThatFailsChangesNothing() throws Exception {
		Map<String, Attribute> before = snapshot();
		CustomProperties.beforeCommit = () -> {
			throw new IllegalStateException("The commit fails");
		};

		assertThrows(IllegalStateException.class, () -> properties.add("Privilege", PropertyKind.LIST, PRIVILEGE, null,
				admin));

		CustomProperties.beforeCommit = null;
		assertEquals(before, snapshot());
		assertNull(profileSet().getAttribute("privilege"));
		assertEquals(List.of(), AttributeOptionDAO.get().findByAttribute(profileSet().getId(), "privilege"));
		assertEquals(List.of(), events());
		assertEquals("privilege", properties.add("Privilege", PropertyKind.LIST, PRIVILEGE, null, admin).name());
	}

	// Helpers

	// Classes

	@Test
	public void testAPropertyIsAddedForChosenClasses() throws Exception {
		classes("Letters", "Invoice");

		CustomProperty added = properties.add("Invoice #", PropertyKind.TEXT, null, List.of("Invoice", "Letters"),
				admin);

		// In the Classes' own order
		assertEquals(List.of("Letters", "Invoice"), added.classes());
		assertEquals(List.of("Letters", "Invoice"), PropertyScope.get().classesOf("invoice"));
		assertEquals(List.of("property.added property Invoice # {\"classes\":{\"before\":null,\"after\":"
				+ "\"Letters, Invoice\"},\"kind\":{\"before\":null,\"after\":\"TEXT\"},\"label\":{\"before\":null,"
				+ "\"after\":\"Invoice #\"},\"name\":{\"before\":null,\"after\":\"invoice\"}}"), events());
	}

	@Test
	public void testAnEmptyListOfClassesIsRefused() throws Exception {
		assertFields(() -> properties.add("Fee", PropertyKind.NUMBER, null, List.of(), admin), "classes:required");
		assertFields(() -> properties.add(" ", PropertyKind.NUMBER, null, List.of(), admin), "name:required",
				"classes:required");
		assertEquals(List.of(), properties.list());

		properties.add("Fee", PropertyKind.NUMBER, null, null, admin);
		assertFields(() -> properties.edit("fee", "Fee", null, Optional.of(List.of()), admin), "classes:required");
		assertNull(PropertyScope.get().classesOf("fee"));
	}

	@Test
	public void testAnUnknownClassIsRefused() throws Exception {
		classes("Invoice");
		for (List<String> refused : List.of(List.of("Nope"), List.of("invoice"), List.of("Invoice", "Invoice"),
				Arrays.asList("Invoice", null))) {
			assertFields(() -> properties.add("Fee", PropertyKind.NUMBER, null, refused, admin), "classes:invalid");
		}
		assertEquals(List.of(), properties.list());

		properties.add("Fee", PropertyKind.NUMBER, null, null, admin);
		assertFields(() -> properties.edit("fee", "Fees", null, Optional.of(List.of("Nope")), admin),
				"classes:invalid");
		assertEquals("Fee", properties.list().get(0).label());
	}

	@Test
	public void testAnEditLeavesTheClassesWhenNotGiven() throws Exception {
		classes("Invoice");
		properties.add("Fee", PropertyKind.NUMBER, null, List.of("Invoice"), admin);

		CustomProperty edited = properties.edit("fee", "Fees", null, null, admin);

		assertEquals(List.of("Invoice"), edited.classes());
		assertEquals("property.changed property Fees {\"label\":{\"before\":\"Fee\",\"after\":\"Fees\"}}",
				events().get(events().size() - 1));
	}

	@Test
	public void testAnEditSetsEveryClassAgain() throws Exception {
		classes("Invoice");
		properties.add("Fee", PropertyKind.NUMBER, null, List.of("Invoice"), admin);

		CustomProperty edited = properties.edit("fee", "Fee", null, Optional.empty(), admin);

		assertNull(edited.classes());
		assertNull(PropertyScope.get().classesOf("fee"));
		assertEquals("property.changed property Fee {\"classes\":{\"before\":\"Invoice\",\"after\":"
				+ "\"Every Class\"}}", events().get(events().size() - 1));
	}

	@Test
	public void testAChangeOfClassesIsRecorded() throws Exception {
		classes("Invoice", "Letters");
		properties.add("Fee", PropertyKind.NUMBER, null, null, admin);

		CustomProperty edited = properties.edit("fee", "Fee", null, Optional.of(List.of("Letters", "Invoice")),
				admin);

		assertEquals(List.of("Invoice", "Letters"), edited.classes());
		assertEquals("property.changed property Fee {\"classes\":{\"before\":\"Every Class\",\"after\":"
				+ "\"Invoice, Letters\"}}", events().get(events().size() - 1));

		// The same Classes again are no change, nor are they once the Class list's order is another
		List<String> reversed = new ArrayList<>(ProfileSchema.get().classOptions());
		Collections.reverse(reversed);
		ClassOptions.get().orderClasses(reversed, admin);
		assertEquals(reversed, ProfileSchema.get().classOptions());
		int recorded = events().size();
		properties.edit("fee", "Fee", null, Optional.of(List.of("Letters", "Invoice")), admin);
		properties.edit("fee", "Fee", null, null, admin);
		assertEquals(recorded, events().size());
		assertEquals(List.of("Invoice", "Letters"), PropertyScope.get().classesOf("fee"));
	}

	@Test
	public void testAChangeFromNoClassIsRecorded() throws Exception {
		classes("Invoice");
		properties.add("Fee", PropertyKind.NUMBER, null, List.of("Invoice"), admin);
		PropertyScope.get().set("fee", List.of());

		properties.edit("fee", "Fee", null, Optional.empty(), admin);

		assertEquals("property.changed property Fee {\"classes\":{\"before\":\"No Class\",\"after\":"
				+ "\"Every Class\"}}", events().get(events().size() - 1));
	}

	@Test
	public void testRemovingAPropertyForgetsItsClasses() throws Exception {
		classes("Invoice");
		properties.add("Fee", PropertyKind.NUMBER, null, List.of("Invoice"), admin);

		properties.remove("fee", admin);

		assertEquals(Map.of(), PropertyScope.get().all());
		assertTrue(events().get(events().size() - 1)
				.startsWith("property.removed property Fee {\"classes\":{\"before\":\"Invoice\",\"after\":null}"));
	}

	@Test
	public void testListAnswersEachPropertysClasses() throws Exception {
		classes("Invoice", "Letters");
		properties.add("Fee", PropertyKind.NUMBER, null, List.of("Invoice"), admin);
		properties.add("Memo", PropertyKind.TEXT, null, null, admin);
		properties.add("Kept", PropertyKind.TEXT, null, List.of("Letters"), admin);
		PropertyScope.get().set("kept", List.of());

		assertEquals(Arrays.asList(List.of("Invoice"), null, List.of()),
				properties.list().stream().map(CustomProperty::classes).toList());
	}

	// How many hold a value by Class, and Clear Hidden Values

	@Test
	public void testHeldByClassCountsDocumentsFoldersAndTheTrash() throws Exception {
		classes("Invoice", "Letters");
		properties.add("Memo", PropertyKind.TEXT, null, List.of("Invoice"), admin);
		properties.add("Fee", PropertyKind.NUMBER, null, null, admin);
		assertEquals(Map.of(), find("memo").heldByClass());

		holder("a.txt", "Invoice", "memo", "x");
		trash(holder("b.txt", "Invoice", "memo", "x"));
		holder("c.txt", "Letters", "memo", "x");
		holderFolder("Disputes", "Letters", "memo", "x");
		createWith(correspondence, "fee.txt", Map.of(HealdanConstants.ATTR_DOCCLASS, "Letters", "fee", 12.5));
		// Empty text is no value, and a shortcut holds its document's
		holder("empty.txt", "Invoice", "memo", "");
		Document shortcut = holder("shortcut.txt", "Letters", "memo", "x");
		jdbc.update("update ld_document set ld_docref = ? where ld_id = ?", doc.getId(), shortcut.getId());

		assertEquals(Map.of("Invoice", 2L, "Letters", 2L), find("memo").heldByClass());
		assertEquals(Map.of("Letters", 1L), find("fee").heldByClass());
		assertEquals(Map.of("Invoice", 2L, "Letters", 2L),
				properties.edit("memo", "Memo", null, null, admin).heldByClass());
	}

	/** Review Focus 2: an object with no Class of its own has the Default Class of the moment, as the rule reads it */
	@Test
	public void testHeldByClassCountsABlankClassAsTheDefault() throws Exception {
		classes("Invoice", "Letters");
		properties.add("Memo", PropertyKind.TEXT, null, List.of("Invoice"), admin);
		String[] blanks = { "", "  ", "\t\n", "\u2003", null };
		for (int i = 0; i < blanks.length; i++) {
			Document blank = holder("blank" + i + ".txt", "Letters", "memo", "x");
			jdbc.update("update ld_document_ext set ld_stringvalue = ? where ld_docid = ? and ld_name = 'docclass'",
					blanks[i], blank.getId());
		}
		Document none = holder("none.txt", "Letters", "memo", "x");
		jdbc.update("delete from ld_document_ext where ld_docid = ? and ld_name = 'docclass'", none.getId());
		// Not blank to the rule, nor the word it's like
		Document spaced = holder("spaced.txt", "Letters", "memo", "x");
		jdbc.update("update ld_document_ext set ld_stringvalue = ' Invoice' where ld_docid = ? and ld_name = 'docclass'",
				spaced.getId());

		assertEquals(Map.of("Docs", 6L, " Invoice", 1L), find("memo").heldByClass());

		HealdanSettings.get().set(HealdanSettings.CLASS_DEFAULT, "Invoice");
		assertEquals(Map.of("Invoice", 6L, " Invoice", 1L), find("memo").heldByClass());
		assertEquals(1, properties.clearHidden("memo", null, admin));
		assertEquals(Map.of("Invoice", 6L), find("memo").heldByClass());

		HealdanSettings.get().set(HealdanSettings.CLASS_DEFAULT, "Letters");
		assertEquals(6, properties.clearHidden("memo", null, admin));
		assertEquals(Map.of(), find("memo").heldByClass());
	}

	/** Review Focus 3 */
	@Test
	public void testHeldByClassWithAnAwkwardWord() throws Exception {
		String start = "R&D, \"x\"  o'Brien ? : \\ \uD83D\uDCC1 ";
		String awkward = start + "x".repeat(ClassOptions.MAX_LENGTH - start.codePointCount(0, start.length()));
		classes(awkward, "Letters");
		properties.add("Memo", PropertyKind.TEXT, null, List.of(awkward), admin);
		Document kept = holder("a.txt", awkward, "memo", "x");
		holder("b.txt", "Letters", "memo", "x");

		assertEquals(Map.of(awkward, 1L, "Letters", 1L), find("memo").heldByClass());

		assertEquals(1, properties.clearHidden("memo", null, admin));
		assertEquals(Map.of(awkward, 1L), find("memo").heldByClass());
		assertEquals("x", text(reload(kept), "memo"));
	}

	@Test
	public void testAChoicesHiddenCount() throws Exception {
		classes("Invoice", "Letters");
		properties.add("Privilege", PropertyKind.LIST, PRIVILEGE, null, admin);
		holder("a.txt", "Invoice", "privilege", "Litigation");
		holder("b.txt", "Letters", "privilege", "Litigation");
		trash(holder("c.txt", "Letters", "privilege", "Litigation"));
		holderFolder("Disputes", "Letters", "privilege", "None");
		assertEquals(List.of(0L, 0L, 0L), hidden("privilege"));

		properties.edit("privilege", "Privilege", null, Optional.of(List.of("Invoice")), admin);

		assertEquals(List.of(1L, 0L, 2L), hidden("privilege"));
		PropertyScope.get().set("privilege", List.of());
		assertEquals(List.of(1L, 0L, 3L), hidden("privilege"));
	}

	@Test
	public void testClearHiddenRemovesOnlyWhereItDoesNotApply() throws Exception {
		classes("Invoice", "Letters");
		properties.add("Memo", PropertyKind.TEXT, null, null, admin);
		properties.add("Note", PropertyKind.TEXT, null, List.of("Invoice"), admin);
		Document kept = holder("a.txt", "Invoice", "memo", "x");
		Document hidden = createWith(correspondence, "b.txt",
				Map.of(HealdanConstants.ATTR_DOCCLASS, "Letters", "memo", "x", "note", "y"));
		Document keptInTrash = holder("c.txt", "Invoice", "memo", "x");
		trash(keptInTrash);
		Document hiddenInTrash = holder("d.txt", "Letters", "memo", "x");
		trash(hiddenInTrash);
		Folder keptFolder = holderFolder("Bills", "Invoice", "memo", "x");
		Folder hiddenFolder = holderFolder("Post", "Letters", "memo", "x");
		// For every Class nothing is hidden
		assertEquals(0, properties.clearHidden("memo", null, admin));
		properties.edit("memo", "Memo", null, Optional.of(List.of("Invoice")), admin);
		// Cached before
		assertEquals("x", text(reload(hidden), "memo"));
		assertEquals("x", text(reload(hiddenFolder), "memo"));

		assertEquals(3, properties.clearHidden("memo", null, admin));

		assertTrue(StringUtils.isEmpty(text(reload(hidden), "memo")));
		assertTrue(StringUtils.isEmpty(text(reload(hiddenFolder), "memo")));
		assertEquals("x", text(reload(kept), "memo"));
		assertEquals("x", text(reload(keptFolder), "memo"));
		assertEquals(2, extRows("ld_document_ext", "memo", "x"));
		assertEquals(1, extRows("ld_folder_ext", "memo", "x"));
		assertEquals(Map.of("Invoice", 3L), find("memo").heldByClass());
		// Another property's hidden value isn't this one's
		assertEquals("y", text(reload(hidden), "note"));
		assertEquals("Letters", text(reload(hidden), HealdanConstants.ATTR_DOCCLASS));
	}

	@Test
	public void testClearHiddenRemovesTheLocalMarks() throws Exception {
		classes("Invoice", "Letters");
		properties.add("Memo", PropertyKind.TEXT, null, List.of("Invoice"), admin);
		Document kept = holder("a.txt", "Invoice", "memo", "x");
		Document hidden = holder("b.txt", "Letters", "memo", "x");
		Folder folder = holderFolder("Post", "Letters", "memo", "x");
		assertTrue(local("D", kept.getId(), "memo"));
		assertTrue(local("D", hidden.getId(), "memo"));
		assertTrue(local("F", folder.getId(), "memo"));
		// The folder's id as a document's: another object's mark
		jdbc.update("insert into hd_local_value (hd_objecttype, hd_objectid, hd_attribute) values ('D', ?, 'memo')"
				+ " on conflict (hd_objecttype, hd_objectid, hd_attribute) do nothing", folder.getId());

		properties.clearHidden("memo", null, admin);

		assertTrue(local("D", kept.getId(), "memo"));
		assertFalse(local("D", hidden.getId(), "memo"));
		assertFalse(local("F", folder.getId(), "memo"));
		assertTrue(local("D", folder.getId(), "memo"));
		assertTrue(local("D", hidden.getId(), HealdanConstants.ATTR_DOCCLASS));
	}

	@Test
	public void testClearHiddenKeepsVersions() throws Exception {
		classes("Invoice", "Letters");
		properties.add("Memo", PropertyKind.TEXT, null, List.of("Invoice"), admin);
		holder("a.txt", "Letters", "memo", "x");
		long versions = extRows("ld_version_ext", "memo", "x");
		assertTrue(versions > 0);

		assertEquals(1, properties.clearHidden("memo", null, admin));

		assertEquals(versions, extRows("ld_version_ext", "memo", "x"));
	}

	@Test
	public void testClearHiddenForOneChoice() throws Exception {
		classes("Invoice", "Letters");
		properties.add("Privilege", PropertyKind.LIST, PRIVILEGE, List.of("Invoice"), admin);
		properties.add("Memo", PropertyKind.TEXT, null, List.of("Invoice"), admin);
		Document kept = holder("a.txt", "Invoice", "privilege", "Litigation");
		Document cleared = holder("b.txt", "Letters", "privilege", "Litigation");
		Document other = holder("c.txt", "Letters", "privilege", "None");
		int recorded = events().size();

		assertThrows(NotFound.class, () -> properties.clearHidden("privilege", "Nope", admin));
		assertThrows(NotFound.class, () -> properties.clearHidden("privilege", "litigation", admin));
		assertThrows(NotFound.class, () -> properties.clearHidden("memo", "Litigation", admin));
		assertEquals(recorded, events().size());
		assertEquals(1, properties.clearHidden("privilege", "Litigation", admin));

		assertEquals("Litigation", text(reload(kept), "privilege"));
		assertTrue(StringUtils.isEmpty(text(reload(cleared), "privilege")));
		assertEquals("None", text(reload(other), "privilege"));
		assertEquals(List.of(1L, 0L, 0L), hidden("privilege"));
		assertEquals(List.of("property.hidden-cleared property Privilege {\"choice\":{\"before\":null,\"after\":"
				+ "\"Litigation\"},\"values\":{\"before\":\"1\",\"after\":\"0\"}}"),
				events().subList(recorded, events().size()));
	}

	@Test
	public void testClearHiddenMarksDocumentsForIndexing() throws Exception {
		classes("Invoice", "Letters");
		properties.add("Memo", PropertyKind.TEXT, null, List.of("Invoice"), admin);
		Document kept = holder("a.txt", "Invoice", "memo", "x");
		Document hidden = holder("b.txt", "Letters", "memo", "x");
		Document skipped = holder("c.txt", "Letters", "memo", "x");
		Document trashed = holder("d.txt", "Letters", "memo", "x");
		trash(trashed);
		jdbc.update("update ld_document set ld_indexed = ? where ld_id in (?, ?, ?)", IndexingStatus.INDEXED.ordinal(),
				kept.getId(), hidden.getId(), trashed.getId());
		jdbc.update("update ld_document set ld_indexed = ? where ld_id = ?", IndexingStatus.SKIP.ordinal(),
				skipped.getId());

		assertEquals(3, properties.clearHidden("memo", null, admin));

		assertEquals(IndexingStatus.TO_INDEX.ordinal(), indexed(hidden));
		assertEquals(IndexingStatus.INDEXED.ordinal(), indexed(kept));
		assertEquals(IndexingStatus.INDEXED.ordinal(), indexed(trashed));
		assertEquals(IndexingStatus.SKIP.ordinal(), indexed(skipped));
	}

	@Test
	public void testClearHiddenIsRecorded() throws Exception {
		classes("Invoice", "Letters");
		properties.add("Memo", PropertyKind.TEXT, null, List.of("Invoice"), admin);
		holder("a.txt", "Letters", "memo", "x");
		trash(holder("b.txt", "Letters", "memo", "x"));
		int recorded = events().size();

		assertEquals(2, properties.clearHidden("memo", null, admin));

		assertEquals(List.of("property.hidden-cleared property Memo {\"values\":{\"before\":\"2\",\"after\":\"0\"}}"),
				events().subList(recorded, events().size()));
	}

	@Test
	public void testClearHiddenWithNothingHiddenRecordsNothing() throws Exception {
		classes("Invoice", "Letters");
		properties.add("Memo", PropertyKind.TEXT, null, List.of("Invoice"), admin);
		holder("a.txt", "Invoice", "memo", "x");
		int recorded = events().size();

		assertEquals(0, properties.clearHidden("memo", null, admin));
		assertThrows(NotFound.class, () -> properties.clearHidden("nope", null, admin));
		assertThrows(BuiltIn.class, () -> properties.clearHidden(HealdanConstants.ATTR_DOCCLASS, null, admin));

		assertEquals(recorded, events().size());
	}

	@Test
	public void testClearHiddenForNoClassClearsEverything() throws Exception {
		classes("Invoice", "Letters");
		properties.add("Fee", PropertyKind.NUMBER, null, null, admin);
		for (String docClass : List.of("Invoice", "Letters", "Docs"))
			createWith(correspondence, docClass + ".txt", Map.of(HealdanConstants.ATTR_DOCCLASS, docClass, "fee", 1.5));
		PropertyScope.get().set("fee", List.of());

		assertEquals(3, properties.clearHidden("fee", null, admin));

		assertEquals(Map.of(), find("fee").heldByClass());
		assertFalse(find("fee").held());
	}

	@Test
	public void testAPropertyCanBeRemovedOnceItsHiddenValuesAreCleared() throws Exception {
		classes("Invoice", "Letters");
		properties.add("Memo", PropertyKind.TEXT, null, List.of("Invoice"), admin);
		holder("a.txt", "Letters", "memo", "x");
		holderFolder("Post", "Letters", "memo", "x");
		assertThrows(InUse.class, () -> properties.remove("memo", admin));

		properties.clearHidden("memo", null, admin);
		properties.remove("memo", admin);

		assertEquals(List.of(), properties.list());
	}

	// Clear Hidden Values leaves what still shows below (a value reaches past a folder it doesn't show on)

	/** A folder between holds a hidden copy that isn't its own: it stays, so what's below goes on inheriting */
	@Test
	public void testClearHiddenLeavesAnInheritedCopyOnAFolderBetween() throws Exception {
		classes("Invoice", "Letters");
		properties.add("Memo", PropertyKind.TEXT, null, List.of("Invoice"), admin);
		setFolderValue(workspace, HealdanConstants.ATTR_DOCCLASS, "Invoice");
		setFolderValue(workspace, "memo", "x");
		Folder middle = fx.folder(documents, "Post");
		setFolderValue(middle, HealdanConstants.ATTR_DOCCLASS, "Letters");
		Document invoice = createWith(middle, "a.txt", Map.of(HealdanConstants.ATTR_DOCCLASS, "Invoice"));
		Document letter = createWith(middle, "b.txt", Map.of("memo", "y"));
		assertEquals("x", text(reload(invoice), "memo"));

		assertEquals(1, find("memo").hiddenClearable());
		assertEquals(1, properties.clearHidden("memo", null, admin));

		assertEquals("x", text(reload(middle), "memo"));
		// A cleared value gives way to the folder's, as one emptied by hand does
		assertEquals("x", text(reload(letter), "memo"));
		assertFalse(local("D", letter.getId(), "memo"));
		documentDao.store(reload(invoice));
		assertEquals("x", text(reload(invoice), "memo"));
		Document later = createWith(middle, "c.txt", Map.of(HealdanConstants.ATTR_DOCCLASS, "Invoice"));
		assertEquals("x", text(reload(later), "memo"));
		assertEquals(0, find("memo").hiddenClearable());
		int recorded = events().size();
		assertEquals(0, properties.clearHidden("memo", null, admin));
		assertEquals(recorded, events().size());
	}

	@Test
	public void testClearHiddenSkipsAFolderWhoseValueStillShowsBelow() throws Exception {
		classes("Invoice", "Letters");
		properties.add("Memo", PropertyKind.TEXT, null, List.of("Invoice"), admin);
		Folder folder = fx.folder(documents, "Bills");
		setFolderValue(folder, "memo", "x");
		Folder sub = fx.folder(folder, "2026");
		Document invoice = createWith(sub, "a.txt", Map.of(HealdanConstants.ATTR_DOCCLASS, "Invoice"));

		assertEquals(0, find("memo").hiddenClearable());
		assertEquals(0, properties.clearHidden("memo", null, admin));
		assertEquals("x", text(reload(folder), "memo"));
		assertTrue(local("F", folder.getId(), "memo"));
		assertEquals("x", text(reload(sub), "memo"));
		documentDao.store(reload(invoice));
		assertEquals("x", text(reload(invoice), "memo"));

		// In the Trash it would come back without it
		trash(invoice);
		assertEquals(0, find("memo").hiddenClearable());
		assertEquals(0, properties.clearHidden("memo", null, admin));
		assertEquals("x", text(reload(folder), "memo"));
	}

	/** A folder can show it below too, not a document alone */
	@Test
	public void testClearHiddenSkipsAFolderWhoseValueShowsOnAFolderBelow() throws Exception {
		classes("Invoice", "Letters");
		properties.add("Memo", PropertyKind.TEXT, null, List.of("Invoice"), admin);
		Folder folder = fx.folder(documents, "Bills");
		setFolderValue(folder, "memo", "x");
		Folder sub = fx.folder(folder, "2026");
		setFolderValue(sub, HealdanConstants.ATTR_DOCCLASS, "Invoice");

		assertEquals(0, properties.clearHidden("memo", null, admin));
		assertEquals("x", text(reload(sub), "memo"));

		// Nothing applies to No Class, so nothing shows below
		PropertyScope.get().set("memo", List.of());
		assertEquals(1, properties.clearHidden("memo", null, admin));
		assertEquals(Map.of(), find("memo").heldByClass());
	}

	/** What's below a cleared folder follows at once, the Trash's too, or the property could never be removed */
	@Test
	public void testClearHiddenClearsAFolderOnceNothingBelowShowsIt() throws Exception {
		classes("Invoice", "Letters");
		properties.add("Memo", PropertyKind.TEXT, null, List.of("Invoice"), admin);
		Folder folder = fx.folder(documents, "Bills");
		setFolderValue(folder, "memo", "x");
		Folder sub = fx.folder(folder, "2026");
		Document letter = createWith(sub, "a.txt", Map.of(HealdanConstants.ATTR_DOCCLASS, "Letters"));
		Document trashed = createWith(sub, "b.txt", Map.of());
		trash(trashed);
		assertEquals("x", text(reload(letter), "memo"));
		jdbc.update("update ld_document set ld_indexed = ? where ld_id in (?, ?)", IndexingStatus.INDEXED.ordinal(),
				letter.getId(), trashed.getId());
		assertEquals(Map.of("Docs", 3L, "Letters", 1L), find("memo").heldByClass());
		assertEquals(1, find("memo").hiddenClearable());

		assertEquals(1, properties.clearHidden("memo", null, admin));

		assertFalse(local("F", folder.getId(), "memo"));
		assertEquals(0, extRows("ld_folder_ext", "memo", "x"));
		assertEquals(0, extRows("ld_document_ext", "memo", "x"));
		assertTrue(StringUtils.isEmpty(text(reload(folder), "memo")));
		assertTrue(StringUtils.isEmpty(text(reload(sub), "memo")));
		assertTrue(StringUtils.isEmpty(text(reload(letter), "memo")));
		assertEquals(IndexingStatus.TO_INDEX.ordinal(), indexed(letter));
		assertEquals(IndexingStatus.INDEXED.ordinal(), indexed(trashed));
		assertTrue(events().get(events().size() - 1).contains("\"values\":{\"before\":\"1\",\"after\":\"0\"}"));
		properties.remove("memo", admin);
	}

	@Test
	public void testALocalValueBelowBreaksTheChain() throws Exception {
		classes("Invoice", "Letters");
		properties.add("Memo", PropertyKind.TEXT, null, List.of("Invoice"), admin);
		Folder folder = fx.folder(documents, "Bills");
		setFolderValue(folder, "memo", "x");
		Document own = createWith(folder, "a.txt", Map.of(HealdanConstants.ATTR_DOCCLASS, "Invoice", "memo", "w"));
		Folder sub = fx.folder(folder, "2026");
		setFolderValue(sub, "memo", "z");
		Document below = createWith(sub, "b.txt", Map.of(HealdanConstants.ATTR_DOCCLASS, "Invoice"));

		assertEquals(1, find("memo").hiddenClearable());
		assertEquals(1, properties.clearHidden("memo", null, admin));

		assertTrue(StringUtils.isEmpty(text(reload(folder), "memo")));
		assertEquals("w", text(reload(own), "memo"));
		// Its own value shows below it
		assertEquals("z", text(reload(sub), "memo"));
		assertEquals("z", text(reload(below), "memo"));
	}

	/** One cleared folder in another: neither leaves the other's old value behind */
	@Test
	public void testClearHiddenClearsNestedFolders() throws Exception {
		classes("Invoice", "Letters");
		properties.add("Memo", PropertyKind.TEXT, null, List.of("Invoice"), admin);
		Folder folder = fx.folder(documents, "Bills");
		setFolderValue(folder, "memo", "x");
		Folder between = fx.folder(folder, "2026");
		Folder inner = fx.folder(between, "June");
		setFolderValue(inner, "memo", "z");
		createWith(inner, "a.txt", Map.of());

		assertEquals(2, properties.clearHidden("memo", null, admin));

		assertEquals(Map.of(), find("memo").heldByClass());
	}

	/** The copies below go with the value they came from, in its statement: none is emptied one by one, its row kept */
	@Test
	public void testClearHiddenTakesTheCopiesBelowWithTheirSource() throws Exception {
		classes("Invoice", "Letters");
		properties.add("Memo", PropertyKind.TEXT, null, List.of("Invoice"), admin);
		Folder folder = fx.folder(documents, "Bills");
		setFolderValue(folder, "memo", "x");
		Folder sub = fx.folder(folder, "2026");
		Document letter = createWith(sub, "a.txt", Map.of(HealdanConstants.ATTR_DOCCLASS, "Letters"));
		assertEquals("x", text(reload(sub), "memo"));
		assertEquals("x", text(reload(letter), "memo"));
		jdbc.update("update ld_document set ld_indexed = ? where ld_id = ?", IndexingStatus.INDEXED.ordinal(),
				letter.getId());

		assertEquals(1, properties.clearHidden("memo", null, admin));

		for (Folder cleared : List.of(folder, sub))
			assertEquals(0, valueRows("ld_folder_ext", "ld_folderid", cleared.getId()));
		assertEquals(0, valueRows("ld_document_ext", "ld_docid", letter.getId()));
		assertEquals(IndexingStatus.TO_INDEX.ordinal(), indexed(letter));
		assertTrue(StringUtils.isEmpty(text(reload(sub), "memo")));
		assertTrue(StringUtils.isEmpty(text(reload(letter), "memo")));
	}

	/** Cleared folders, one in the other, below one whose value stays: they and everything below take that value */
	@Test
	public void testClearHiddenGivesTheValueAboveToWhatWasCleared() throws Exception {
		classes("Invoice", "Letters");
		properties.add("Memo", PropertyKind.TEXT, null, List.of("Invoice"), admin);
		setFolderValue(documents, HealdanConstants.ATTR_DOCCLASS, "Invoice");
		setFolderValue(documents, "memo", "y");
		Folder outer = holderFolder("Post", "Letters", "memo", "x");
		Folder between = fx.folder(outer, "2026");
		Folder inner = fx.folder(between, "June");
		setFolderValue(inner, "memo", "z");
		Document below = createWith(between, "a.txt", Map.of());
		Document belowInner = createWith(inner, "b.txt", Map.of());
		Document own = createWith(between, "c.txt", Map.of("memo", "w"));
		// An own value that shows stays, and the cleared folder below it takes that one
		Folder kept = fx.folder(between, "Bills");
		setFolderValue(kept, HealdanConstants.ATTR_DOCCLASS, "Invoice");
		setFolderValue(kept, "memo", "v");
		Folder underKept = fx.folder(kept, "Notes");
		setFolderValue(underKept, HealdanConstants.ATTR_DOCCLASS, "Letters");
		setFolderValue(underKept, "memo", "u");
		Document belowKept = createWith(underKept, "d.txt", Map.of());
		assertEquals("x", text(reload(below), "memo"));
		assertEquals("z", text(reload(belowInner), "memo"));
		assertEquals("u", text(reload(belowKept), "memo"));
		jdbc.update("update ld_document set ld_indexed = ? where ld_id = ?", IndexingStatus.INDEXED.ordinal(),
				below.getId());
		assertEquals(4, find("memo").hiddenClearable());

		assertEquals(4, properties.clearHidden("memo", null, admin));

		for (Folder folder : List.of(outer, between, inner)) {
			assertEquals(folder.getName(), "y", text(reload(folder), "memo"));
			assertFalse(folder.getName(), local("F", folder.getId(), "memo"));
		}
		for (Document document : List.of(below, belowInner, own)) {
			assertEquals(document.getFileName(), "y", text(reload(document), "memo"));
			assertFalse(document.getFileName(), local("D", document.getId(), "memo"));
		}
		assertEquals(IndexingStatus.TO_INDEX.ordinal(), indexed(below));
		assertEquals("y", text(reload(documents), "memo"));
		assertEquals("v", text(reload(kept), "memo"));
		assertTrue(local("F", kept.getId(), "memo"));
		assertEquals("v", text(reload(underKept), "memo"));
		assertEquals("v", text(reload(belowKept), "memo"));
		assertEquals(0, find("memo").hiddenClearable());
		assertTrue(events().get(events().size() - 1).contains("\"values\":{\"before\":\"4\",\"after\":\"0\"}"));
	}

	/** Given the property's row, a List's choices are counted only where the row says there is something to count */
	@Test
	public void testChoicesOfAPropertysRow() throws Exception {
		classes("Invoice", "Letters");
		properties.add("Privilege", PropertyKind.LIST, PRIVILEGE, List.of("Invoice"), admin);
		properties.add("Memo", PropertyKind.TEXT, null, null, admin);
		holder("a.txt", "Invoice", "privilege", "Litigation");
		assertEquals(properties.choices("privilege"), properties.choices(find("privilege")));
		assertEquals(List.of(), properties.choices(find("memo")));
		CustomProperty nothingHidden = find("privilege");

		Folder shown = holderFolder("Shown", "Letters", "privilege", "None");
		createWith(shown, "b.txt", Map.of(HealdanConstants.ATTR_DOCCLASS, "Invoice"));
		CustomProperty nothingClearable = find("privilege");
		assertEquals(0, nothingClearable.hiddenClearable());
		assertEquals(properties.choices("privilege"), properties.choices(nothingClearable));
		assertEquals(List.of(1L, 0L, 0L), properties.choices(nothingClearable).stream().map(ChoiceRow::hidden).toList());

		holder("c.txt", "Letters", "privilege", "Litigation");
		assertEquals(properties.choices("privilege"), properties.choices(find("privilege")));
		assertEquals(List.of(0L, 0L, 1L), clearable("privilege"));
		// Rows read before: what they say isn't there isn't asked for
		assertEquals(List.of(0L, 0L, 0L),
				properties.choices(nothingClearable).stream().map(ChoiceRow::hiddenClearable).toList());
		assertEquals(List.of(1L, 0L, 1L),
				properties.choices(nothingClearable).stream().map(ChoiceRow::hidden).toList());
		assertEquals(List.of(0L, 0L, 0L),
				properties.choices(nothingHidden).stream().map(ChoiceRow::hidden).toList());
	}

	@Test
	public void testHiddenClearableCountsWhatAClearWouldDelete() throws Exception {
		classes("Invoice", "Letters");
		properties.add("Privilege", PropertyKind.LIST, PRIVILEGE, List.of("Invoice"), admin);
		properties.add("Memo", PropertyKind.TEXT, null, List.of("Letters"), admin);
		properties.add("Note", PropertyKind.TEXT, null, null, admin);
		holder("a.txt", "Letters", "privilege", "Litigation");
		trash(holder("b.txt", "Letters", "privilege", "Litigation"));
		holder("c.txt", "Invoice", "privilege", "Litigation");
		holder("d.txt", "Letters", "memo", "x");
		holder("e.txt", "Invoice", "memo", "x");
		holder("f.txt", "Invoice", "note", "x");
		Folder shown = holderFolder("Shown", "Letters", "privilege", "Litigation");
		createWith(shown, "g.txt", Map.of(HealdanConstants.ATTR_DOCCLASS, "Invoice"));
		Folder hides = holderFolder("Hides", "Letters", "privilege", "None");
		createWith(hides, "h.txt", Map.of());

		assertEquals(List.of(3L, 1L, 0L), properties.list().stream().map(CustomProperty::hiddenClearable).toList());
		assertEquals(List.of(1L, 0L, 2L), clearable("privilege"));
		assertEquals(List.of(2L, 0L, 3L), hidden("privilege"));
		assertEquals(3, properties.edit("privilege", "Privilege", null, null, admin).hiddenClearable());

		assertEquals(2, properties.clearHidden("privilege", "Litigation", admin));
		assertTrue(events().get(events().size() - 1).contains("\"values\":{\"before\":\"2\",\"after\":\"0\"}"));
		assertEquals(List.of(1L, 0L, 0L), clearable("privilege"));
		assertEquals(List.of(2L, 0L, 1L), hidden("privilege"));
		assertEquals(1, properties.clearHidden("privilege", null, admin));
		assertTrue(events().get(events().size() - 1).contains("\"values\":{\"before\":\"1\",\"after\":\"0\"}"));
		assertEquals(List.of(0L, 1L, 0L), properties.list().stream().map(CustomProperty::hiddenClearable).toList());
	}

	// Search folders' rules

	@Test
	public void testRemoveIsRefusedWhileARuleNamesIt() throws Exception {
		String paid = properties.add("Paid", PropertyKind.YES_NO, null, null, admin).name();
		Folder unpaid = fx.searchFolder(documents, "Unpaid");
		Folder trashed = fx.searchFolder(documents, "Old");
		Folder inTemplate = fx.searchFolder(fx.folder(template, "Accounts"), "To Pay");
		int recorded = events().size();

		// Each alone keeps it: a matter's, a template's and the Trash's
		saveRule(unpaid, null, ticks(paid, true));
		InUse live = assertThrows(InUse.class, () -> properties.remove(paid, admin));
		assertEquals(new WordUse(0, 0, 1, 0), live.use());
		assertEquals("Property Paid can't be removed: 1 search folder holds it. Search folders whose rules name it:"
				+ " Unpaid (%s).".formatted(workspace.getName()), live.getMessage());
		saveRule(unpaid, null);

		saveRule(inTemplate, null, ticks(paid, true));
		InUse template = assertThrows(InUse.class, () -> properties.remove(paid, admin));
		assertEquals(new NamingRules(1, 0,
				List.of(new NamingRules.Named(inTemplate.getId(), "To Pay", "Standard", false))), template.rules());
		saveRule(inTemplate, null);

		saveRule(trashed, null, ticks(paid, true));
		folderDao.deleteTree(trashed.getId(), folderHistory(admin));
		InUse inTrash = assertThrows(InUse.class, () -> properties.remove(paid, admin));
		assertEquals(new WordUse(0, 0, 0, 1), inTrash.use());
		assertEquals("Property Paid can't be removed: 1 item in the Trash holds it. Search folders whose rules name it:"
				+ " Old (%s, in the Trash).".formatted(workspace.getName()), inTrash.getMessage());
		assertEquals(recorded, events().size());
		// The page's figures are of documents and folders alone
		assertFalse(find(paid).held());

		SearchFolderRuleDAO.get().save(new SearchFolderRule(trashed.getId(), 7, false, Kind.ALL, null, null,
				List.of()));
		properties.remove(paid, admin);
		assertNull(ProfileSchema.get().template().getAttribute(paid));
	}

	@Test
	public void testTheRefusalNamesUpToFiveFolders() throws Exception {
		String paid = properties.add("Paid", PropertyKind.YES_NO, null, null, admin).name();
		Folder old = fx.searchFolder(documents, "Old");
		saveRule(old, null, ticks(paid, true));
		folderDao.deleteTree(old.getId(), folderHistory(admin));
		for (int i = 1; i <= 6; i++)
			saveRule(fx.searchFolder(documents, "Unpaid " + i), null, ticks(paid, true));

		InUse refused = assertThrows(InUse.class, () -> properties.remove(paid, admin));

		// Those not in the Trash first; the count is of all
		assertEquals(List.of("Unpaid 1", "Unpaid 2", "Unpaid 3", "Unpaid 4", "Unpaid 5"),
				refused.rules().first().stream().map(NamingRules.Named::name).toList());
		assertEquals(7, refused.rules().count());
		assertEquals(new WordUse(0, 0, 6, 1), refused.use());
		assertTrue(refused.getMessage(), refused.getMessage().startsWith("Property Paid can't be removed:"
				+ " 6 search folders hold it, and 1 item in the Trash. "));
		assertTrue(refused.getMessage(), refused.getMessage().endsWith("Unpaid 5 (%s) and 2 more."
				.formatted(workspace.getName())));
	}

	@Test
	public void testUntickingTheRulesClassIsRefused() throws Exception {
		classes("Invoice", "Letter", "Memo");
		String paid = properties.add("Paid", PropertyKind.YES_NO, null, List.of("Invoice", "Letter"), admin).name();
		saveRule(search, "Invoice", ticks(paid, true));
		int recorded = events().size();

		InUse refused = assertThrows(InUse.class,
				() -> properties.edit(paid, "Paid", null, Optional.of(List.of("Letter", "Memo")), admin));

		assertEquals(new WordUse(0, 0, 1, 0), refused.use());
		assertEquals("Property Paid can't stop applying to Class Invoice: 1 search folder names it. Search folders whose"
				+ " rules name it: Recent (%s).".formatted(workspace.getName()), refused.getMessage());
		assertEquals(List.of("Invoice", "Letter"), PropertyScope.get().classesOf(paid));
		assertEquals(recorded, events().size());
		// The Trash's counts too
		folderDao.deleteTree(search.getId(), folderHistory(admin));
		assertThrows(InUse.class,
				() -> properties.edit(paid, "Paid", null, Optional.of(List.of("Letter", "Memo")), admin));
		// Another Class may go
		properties.edit(paid, "Paid", null, Optional.of(List.of("Invoice")), admin);
		assertEquals(List.of("Invoice"), PropertyScope.get().classesOf(paid));
	}

	@Test
	public void testLimitingAnEveryClassPropertyIsRefusedForARuleWithNoClass() throws Exception {
		classes("Invoice", "Letter");
		String paid = properties.add("Paid", PropertyKind.YES_NO, null, null, admin).name();
		saveRule(search, null, ticks(paid, true));

		InUse refused = assertThrows(InUse.class, () -> properties.edit(paid, "Paid", null,
				Optional.of(List.of("Docs", "Invoice", "Letter")), admin));

		assertEquals("Property Paid has to apply to every Class: 1 search folder names it. Search folders whose rules"
				+ " name it: Recent (%s).".formatted(workspace.getName()), refused.getMessage());
		assertNull(PropertyScope.get().classesOf(paid));
		// Its label still changes
		properties.edit(paid, "Settled", null, null, admin);
	}

	@Test
	public void testTheRefusalNamesEachClassARuleNeeds() throws Exception {
		classes("Invoice", "Letter", "Memo", "Note");
		String paid = properties
				.add("Paid", PropertyKind.YES_NO, null, List.of("Invoice", "Letter", "Memo", "Note"), admin).name();
		Folder letters = fx.searchFolder(documents, "Letters");
		Folder memos = fx.searchFolder(documents, "Memos");
		saveRule(search, "Invoice", ticks(paid, true));
		saveRule(letters, "Letter", ticks(paid, true));
		saveRule(fx.searchFolder(documents, "More Letters"), "Letter", ticks(paid, true));
		saveRule(memos, "Memo", ticks(paid, true));
		String in = workspace.getName();

		assertEquals("Property Paid can't stop applying to Classes Invoice and Letter: 3 search folders name it. Search"
				+ " folders whose rules name it: Recent (%1$s), Letters (%1$s), More Letters (%1$s).".formatted(in),
				refusedClasses(paid, "Memo"));
		assertEquals("Property Paid can't stop applying to Classes Invoice, Letter and Memo: 4 search folders name it."
				+ " Search folders whose rules name it: Recent (%1$s), Letters (%1$s), Memos (%1$s), More Letters (%1$s)."
						.formatted(in),
				refusedClasses(paid, "Note"));
	}

	@Test
	public void testARuleWithNoClassAmongOthersNeedsEveryClass() throws Exception {
		classes("Invoice", "Letter");
		String paid = properties.add("Paid", PropertyKind.YES_NO, null, null, admin).name();
		Folder letters = fx.searchFolder(documents, "Letters");
		saveRule(search, null, ticks(paid, true));
		saveRule(letters, "Letter", ticks(paid, true));
		String in = workspace.getName();

		// Keeping Letter wouldn't be enough, so no Class is named
		assertEquals("Property Paid has to apply to every Class: 2 search folders name it. Search folders whose rules"
				+ " name it: Recent (%1$s), Letters (%1$s).".formatted(in), refusedClasses(paid, "Invoice"));
		// The one whose Class stays isn't in the way
		assertEquals("Property Paid has to apply to every Class: 1 search folder names it. Search folders whose rules"
				+ " name it: Recent (%s).".formatted(in), refusedClasses(paid, "Letter"));
	}

	/** @return the refusal's sentence when the property is limited to the Class */
	private String refusedClasses(String property, String docClass) {
		return assertThrows(InUse.class, () -> properties.edit(property, find(property).label(), null,
				Optional.of(List.of(docClass)), admin)).getMessage();
	}

	@Test
	public void testLimitingItToClassesThatKeepTheRulesClassIsAllowed() throws Exception {
		classes("Invoice", "Letter");
		String paid = properties.add("Paid", PropertyKind.YES_NO, null, null, admin).name();
		saveRule(search, "Invoice", ticks(paid, true));

		assertThrows(InUse.class, () -> properties.edit(paid, "Paid", null, Optional.of(List.of("Letter")), admin));
		properties.edit(paid, "Paid", null, Optional.of(List.of("Invoice")), admin);
		assertEquals(List.of("Invoice"), PropertyScope.get().classesOf(paid));
		properties.edit(paid, "Paid", null, Optional.empty(), admin);
		assertNull(PropertyScope.get().classesOf(paid));
	}

	@Test
	public void testARenamedOptionFollowsIntoConditions() throws Exception {
		properties.add("Privilege", PropertyKind.LIST, PRIVILEGE, null, admin);
		properties.add("Second", PropertyKind.LIST, PRIVILEGE, null, admin);
		Folder trashed = fx.searchFolder(documents, "Old");
		saveRule(search, null, ticks("privilege", true, "Litigation", "None"), ticks("second", false, "Litigation"));
		saveRule(trashed, null, ticks("privilege", false, "Litigation"));
		folderDao.deleteTree(trashed.getId(), folderHistory(admin));

		properties.edit("privilege", "Privilege", List.of(ChoiceEdit.keep("None"), ChoiceEdit.keep("Legal Advice"),
				new ChoiceEdit("Litigation", "Disputes")), null, admin);

		assertEquals(List.of(ticks("privilege", true, "Disputes", "None"), ticks("second", false, "Litigation")),
				conditions(search));
		assertEquals(List.of(ticks("privilege", false, "Disputes")), conditions(trashed));
		String event = events().get(events().size() - 1);
		assertTrue(event, event.contains("\"inTrash\":{\"before\":null,\"after\":\"1\"}"));
		assertTrue(event, event.contains("\"searchFolders\":{\"before\":null,\"after\":\"1\"}"));
	}

	@Test
	public void testARemovedOptionIsRefusedWhileAConditionHoldsIt() throws Exception {
		properties.add("Privilege", PropertyKind.LIST, PRIVILEGE, null, admin);
		saveRule(search, null, ticks("privilege", true, "Litigation"));

		InUse refused = assertThrows(InUse.class, () -> properties.edit("privilege", "Privilege",
				List.of(ChoiceEdit.keep("None"), ChoiceEdit.keep("Legal Advice")), null, admin));
		assertEquals(new WordUse(0, 0, 1, 0), refused.use());
		assertEquals("Choice Litigation of Privilege can't be removed: 1 search folder holds it. Search folders whose"
				+ " rules name it: Recent (%s).".formatted(workspace.getName()), refused.getMessage());
		assertEquals(PRIVILEGE, find("privilege").choices());

		// One the condition doesn't hold may go
		properties.edit("privilege", "Privilege", List.of(ChoiceEdit.keep("Litigation")), null, admin);
		assertEquals(List.of("Litigation"), find("privilege").choices());
	}

	/** As a Class renamed is followed (ClassOptionsTest#testARuleSavedBehindARenameEndsWithTheNewWord) */
	@Test(timeout = 120_000)
	public void testARuleSavedBehindAnOptionsRenameEndsWithTheNewWord() throws Exception {
		properties.add("Privilege", PropertyKind.LIST, PRIVILEGE, null, admin);

		behind(() -> properties.edit("privilege", "Privilege", List.of(ChoiceEdit.keep("None"),
				ChoiceEdit.keep("Legal Advice"), new ChoiceEdit("Litigation", "Disputes")), null, admin), () -> {
					SearchFolderService.get().update(search.getId(), search.getName(),
							rule(search, null, ticks("privilege", false, "Litigation")), admin);
					return null;
				});

		assertEquals(List.of(ticks("privilege", false, "Disputes")), conditions(search));
	}

	/** A rule checked against a property that goes before the rule is saved would name one that doesn't exist */
	@Test(timeout = 120_000)
	public void testARuleSavedBehindAPropertysRemovalIsRefused() throws Exception {
		String paid = properties.add("Paid", PropertyKind.YES_NO, null, null, admin).name();

		java.util.concurrent.ExecutionException failed = assertThrows(java.util.concurrent.ExecutionException.class,
				() -> behind(() -> {
					properties.remove(paid, admin);
					return null;
				}, () -> Transactions.run(new TransactionTemplate(Context.get(PlatformTransactionManager.class)), () -> {
					// The save's session has the template from before
					assertNotNull(ProfileSchema.get().template().getAttribute(paid));
					SearchFolderService.get().update(search.getId(), search.getName(),
							rule(search, null, ticks(paid, true)), admin);
					return null;
				})));

		assertTrue(String.valueOf(failed.getCause()), ruleIn(failed) instanceof FieldRefusal);
		assertEquals("This condition is on a property that no longer exists. Remove the condition.",
				ruleIn(failed).getMessage());
		assertEquals(List.of(), SearchFolderRuleDAO.get().naming(paid));
	}

	/** A change that waits for a rule's save reads the rule it saved */
	@Test(timeout = 120_000)
	public void testAPropertysRemovalBehindARulesSaveIsRefused() throws Exception {
		String paid = properties.add("Paid", PropertyKind.YES_NO, null, null, admin).name();

		assertRefusedBehindSave(rule(search, null, ticks(paid, true)), () -> {
			properties.remove(paid, admin);
			return null;
		});

		assertNotNull(find(paid));
	}

	@Test(timeout = 120_000)
	public void testLimitingAPropertyBehindARulesSaveIsRefused() throws Exception {
		classes("Invoice", "Letter");
		String paid = properties.add("Paid", PropertyKind.YES_NO, null, null, admin).name();

		assertRefusedBehindSave(rule(search, "Invoice", ticks(paid, true)),
				() -> properties.edit(paid, "Paid", null, Optional.of(List.of("Letter")), admin));

		assertNull(PropertyScope.get().classesOf(paid));
	}

	/**
	 * Saves the rule in the search folder, starts the change while the save holds the lists' lock with nothing written
	 * yet, and checks that the change waits, then is refused for the rule
	 */
	private void assertRefusedBehindSave(SearchFolderRule rule, java.util.concurrent.Callable<?> change)
			throws Exception {
		CountDownLatch held = new CountDownLatch(1);
		CountDownLatch go = new CountDownLatch(1);
		CountDownLatch changeWaits = new CountDownLatch(1);
		ListWordsTestHooks.afterShare(() -> {
			held.countDown();
			await(go);
		});
		ListWordsTestHooks.onBusyChange(changeWaits::countDown);
		Future<?> saving = pool.submit(() -> {
			SearchFolderService.get().update(search.getId(), search.getName(), rule, admin);
			return null;
		});
		try {
			assertTrue(held.await(30, TimeUnit.SECONDS));
			assertEquals(List.of(), SearchFolderRuleDAO.get().naming(rule.conditions().get(0).property()));
			Future<?> changing = pool.submit(change);
			assertTrue("The change didn't wait for the save", changeWaits.await(30, TimeUnit.SECONDS));
			go.countDown();
			saving.get(60, TimeUnit.SECONDS);
			java.util.concurrent.ExecutionException failed = assertThrows(
					java.util.concurrent.ExecutionException.class, () -> changing.get(60, TimeUnit.SECONDS));
			assertTrue(String.valueOf(failed.getCause()), ruleIn(failed) instanceof InUse);
			assertEquals(new WordUse(0, 0, 1, 0), ((InUse) ruleIn(failed)).use());
			assertEquals(rule.conditions(), conditions(search));
		} finally {
			go.countDown();
		}
	}

	/** Runs the write while the change holds the lists' lock, which it waits for, then lets both end */
	private void behind(java.util.concurrent.Callable<?> change, java.util.concurrent.Callable<?> write)
			throws Exception {
		CountDownLatch held = new CountDownLatch(1);
		CountDownLatch go = new CountDownLatch(1);
		CountDownLatch writeWaits = new CountDownLatch(1);
		CustomProperties.beforeCommit = () -> {
			held.countDown();
			await(go);
		};
		ListWordsTestHooks.onBusyShare(writeWaits::countDown);
		Future<?> changing = pool.submit(change);
		try {
			assertTrue(held.await(30, TimeUnit.SECONDS));
			CustomProperties.beforeCommit = null;
			Future<?> writing = pool.submit(write);
			assertTrue("The write didn't wait for the change", writeWaits.await(30, TimeUnit.SECONDS));
			go.countDown();
			changing.get(60, TimeUnit.SECONDS);
			writing.get(60, TimeUnit.SECONDS);
		} finally {
			go.countDown();
		}
	}

	private static SearchFolderRule rule(Folder folder, String docClass, RuleCondition... conditions) {
		return new SearchFolderRule(folder.getId(), null, false, Kind.ALL, docClass, null, List.of(conditions));
	}

	private void saveRule(Folder folder, String docClass, RuleCondition... conditions) throws Exception {
		SearchFolderService.get().update(folder.getId(), folder.getName(), rule(folder, docClass, conditions), admin);
	}

	private static List<RuleCondition> conditions(Folder folder) {
		return SearchFolderRuleDAO.get().find(folder.getId()).orElseThrow().conditions();
	}

	private static RuleCondition ticks(String property, boolean none, String... values) {
		return new RuleCondition(property, Set.of(values), none, null, null, null, null, null);
	}

	private List<Long> clearable(String property) throws Exception {
		return properties.choices(property).stream().map(ChoiceRow::hiddenClearable).toList();
	}

	/** @return a document in Correspondence of the Class, with the value as its own */
	private Document holder(String fileName, String docClass, String property, String value) throws Exception {
		return createWith(correspondence, fileName, Map.of(HealdanConstants.ATTR_DOCCLASS, docClass, property, value));
	}

	/** @return a folder in Documents of the Class, with the value as its own */
	private Folder holderFolder(String name, String docClass, String property, String value) throws Exception {
		Folder folder = fx.folder(documents, name);
		setFolderValue(folder, HealdanConstants.ATTR_DOCCLASS, docClass);
		setFolderValue(folder, property, value);
		return folder;
	}

	private void trash(Document document) throws Exception {
		documentDao.delete(document.getId(), documentHistory(admin));
	}

	/** @return how many rows of Memo the object has, with a value or none */
	private long valueRows(String table, String idColumn, long id) {
		return jdbc.queryForObject("select count(*) from %s where %s = ? and ld_name = 'memo'".formatted(table, idColumn),
				Long.class, id);
	}

	private boolean local(String type, long id, String attribute) {
		return jdbc.queryForObject("""
				select count(*) from hd_local_value where hd_objecttype = ? and hd_objectid = ? and hd_attribute = ?
				""", Long.class, type, id, attribute) > 0;
	}

	private int indexed(Document document) {
		return jdbc.queryForObject("select ld_indexed from ld_document where ld_id = ?", Integer.class,
				document.getId());
	}

	/** @return each choice's hidden count, in their order */
	private List<Long> hidden(String property) throws Exception {
		return properties.choices(property).stream().map(ChoiceRow::hidden).toList();
	}

	/** Adds Classes to the profile's list, after those it has, with no record */
	private void classes(String... names) throws Exception {
		int position = 1;
		for (String name : names) {
			AttributeOption option = new AttributeOption(profileSet().getId(), HealdanConstants.ATTR_DOCCLASS, name);
			option.setPosition(position++);
			AttributeOptionDAO.get().store(option);
		}
	}

	private CustomProperty find(String name) throws Exception {
		return properties.list().stream().filter(p -> p.name().equals(name)).findFirst().orElseThrow();
	}

	private static AttributeSet profileSet() throws Exception {
		return AttributeSetDAO.get().findByName(HealdanConstants.PROFILE_TEMPLATE, Tenant.DEFAULT_ID, true);
	}

	/** @return every attribute of the template as it is now, copied, by name */
	private static Map<String, Attribute> snapshot() {
		Map<String, Attribute> copy = new TreeMap<>();
		ProfileSchema.get().template().getTemplateAttributes().forEach((n, a) -> copy.put(n, new Shape(a)));
		return copy;
	}

	/** @return the built-in attributes, of the template and the set, as they are now */
	private static Map<String, Attribute> builtInSnapshot() throws Exception {
		Map<String, Attribute> copy = new TreeMap<>();
		ProfileSchema.get().template().getTemplateAttributes().forEach((n, a) -> {
			if (ProfileSchema.get().isBuiltIn(n))
				copy.put(n, new Shape(a));
		});
		profileSet().getTemplateAttributes().forEach((n, a) -> copy.put("set." + n, new Shape(a)));
		return copy;
	}

	/** An attribute compared by what Settings &gt; Properties could change */
	private static final class Shape extends Attribute {

		private static final long serialVersionUID = 1L;

		Shape(Attribute attribute) {
			super(attribute);
		}

		private List<Object> key() {
			return java.util.Arrays.asList(getLabel(), getType(), getEditor(), isMandatory(), isReadonly(), isHidden(),
					isMultiple(), getPosition(), getSetId(), getDependsOn());
		}

		@Override
		public boolean equals(Object other) {
			return other instanceof Shape c && key().equals(c.key());
		}

		@Override
		public int hashCode() {
			return key().hashCode();
		}

		@Override
		public String toString() {
			return key().toString();
		}
	}

	private static void refusedOn(String field, org.junit.function.ThrowingRunnable call) {
		Throwable thrown = assertThrows(Throwable.class, call);
		NotOffered refusal = null;
		for (Throwable t = thrown; t != null && refusal == null; t = t.getCause())
			if (t instanceof NotOffered n)
				refusal = n;
		assertTrue(String.valueOf(thrown), refusal != null);
		assertEquals(field, refusal.field());
		assertTrue(refusal.getMessage(), refusal.getMessage().contains("any more"));
	}

	private static FieldRefusal assertFields(org.junit.function.ThrowingRunnable call, String... fields) {
		FieldRefusal refused = assertThrows(FieldRefusal.class, call);
		List<String> found = new ArrayList<>();
		refused.fields().forEach(f -> found.add(f.name() + ":" + f.code()));
		assertEquals(List.of(fields), found);
		return refused;
	}

	private static ProfileField field(List<ProfileField> fields, String name) {
		return fields.stream().filter(f -> f.name().equals(name)).findFirst().orElseThrow();
	}

	/** Edits through CE's update, as the GUI and the web services do */
	private void edit(Document document, Map<String, Object> values) throws Exception {
		Document current = reload(document);
		Document vo = new Document(current);
		vo.getAttributes().replaceAll((n, a) -> new Attribute(a));
		values.forEach(vo::setValue);
		DocumentManager.get().update(current, vo, documentHistory(admin));
	}

	private long documentsNamed(String fileName) {
		return jdbc.queryForObject("select count(*) from ld_document where ld_filename = ?", Long.class, fileName);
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

	private long extRows(String table, String name, String value) {
		return jdbc.queryForObject("select count(*) from %s where ld_name = ? and ld_stringvalue = ?".formatted(table),
				Long.class, name, value);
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

	private List<String> events() {
		return new ArrayList<>(jdbc.query("""
				select hd_action, hd_targetkind, hd_targetname, hd_detail from hd_admin_event
				 where hd_area = 'SETTINGS' order by hd_id
				""", (rs, n) -> "%s %s %s %s".formatted(rs.getString(1), rs.getString(2), rs.getString(3),
				rs.getString(4))));
	}

}
