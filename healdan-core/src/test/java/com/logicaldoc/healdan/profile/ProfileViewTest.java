// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.profile;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.ByteArrayInputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ThreadPoolExecutor;

import javax.sql.DataSource;

import org.apache.commons.io.FileUtils;
import org.junit.Before;
import org.junit.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import com.logicaldoc.core.document.Document;
import com.logicaldoc.core.document.DocumentDAO;
import com.logicaldoc.core.document.DocumentEvent;
import com.logicaldoc.core.document.DocumentHistory;
import com.logicaldoc.core.document.DocumentManager;
import com.logicaldoc.core.folder.Folder;
import com.logicaldoc.core.folder.FolderDAO;
import com.logicaldoc.core.folder.FolderEvent;
import com.logicaldoc.core.folder.FolderHistory;
import com.logicaldoc.core.metadata.Attribute;
import com.logicaldoc.core.metadata.AttributeOption;
import com.logicaldoc.core.metadata.AttributeOptionDAO;
import com.logicaldoc.core.metadata.AttributeSet;
import com.logicaldoc.core.metadata.AttributeSetDAO;
import com.logicaldoc.core.metadata.Template;
import com.logicaldoc.core.metadata.TemplateDAO;
import com.logicaldoc.core.security.Permission;
import com.logicaldoc.core.security.Tenant;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.core.store.FSStore;
import com.logicaldoc.core.store.Store;
import com.logicaldoc.core.threading.ThreadPools;
import com.logicaldoc.healdan.AbstractHealdanTestCase;
import com.logicaldoc.healdan.HealdanConstants;
import com.logicaldoc.healdan.admin.properties.ClassOptions;
import com.logicaldoc.healdan.admin.properties.CustomProperties;
import com.logicaldoc.healdan.matter.Matter;
import com.logicaldoc.healdan.profile.ProfileView.Option;
import com.logicaldoc.healdan.profile.ProfileView.ProfileField;
import com.logicaldoc.healdan.profile.ProfileView.Source;
import com.logicaldoc.healdan.setting.HealdanSettings;
import com.logicaldoc.healdan.support.HealdanFixtures;
import com.logicaldoc.healdan.util.CacheEvictor;
import com.logicaldoc.util.spring.Context;

/**
 * The properties form and a document's properties, with where each value
 * comes from (M2 spec section 6.7, M1 spec sections 6.6 and 6.7).
 */
public class ProfileViewTest extends AbstractHealdanTestCase {

	private static final String CLASS = HealdanConstants.ATTR_DOCCLASS;

	private static final String SUBCLASS = HealdanConstants.ATTR_DOCSUBCLASS;

	private static final List<String> EMAIL = List.of(HealdanConstants.ATTR_EMAILFROM, HealdanConstants.ATTR_EMAILTO,
			HealdanConstants.ATTR_EMAILCC, HealdanConstants.ATTR_EMAILSUBJECT, HealdanConstants.ATTR_EMAILSENT,
			HealdanConstants.ATTR_EMAILRECEIVED, HealdanConstants.ATTR_EMAILMESSAGEID);

	/** The internal name of the property Invoice No */
	private static final String INVOICE_NO = "invoiceno";

	private final HealdanFixtures fx = new HealdanFixtures();

	private User clerk;

	private Folder workspace;

	private Folder documents;

	@Before
	public void createLayout() throws Exception {
		// Ids restart with each test's database, so files of earlier tests would be read unseen
		FileUtils.deleteDirectory(((FSStore) Store.get()).getRoot());

		clerk = fx.user("clerk");
		Folder store = fx.store("Client Work");
		fx.grant(store, clerk.getUserGroup(), Permission.READ, Permission.WRITE);
		Matter matter = fx.matter(fx.client(998, "Healdan"), 1, "Demo", store, "Documents");
		workspace = FolderDAO.get().findById(matter.getFolderId());
		documents = FolderDAO.get().findByName(workspace, "Documents", Tenant.DEFAULT_ID, true).get(0);

		AttributeSet set = AttributeSetDAO.get().findByName(HealdanConstants.PROFILE_TEMPLATE, Tenant.DEFAULT_ID,
				true);
		AttributeOptionDAO options = AttributeOptionDAO.get();
		options.store(option(set, CLASS, "Letters", null, null, 1));
		options.store(option(set, CLASS, "Memos", null, null, 2));
		options.store(option(set, SUBCLASS, "Sub1", "Sub one", "Letters", 1));
		options.store(option(set, SUBCLASS, "Sub2", null, "Docs", 2));
	}

	@Test
	public void testNewDocumentInDocuments() throws Exception {
		List<ProfileField> fields = ProfileView.get().forNewDocument(documents.getId(), clerk);

		assertEquals(List.of("client", "matter", "author", "typist", "docclass", "docsubclass", "comments", "legacydocnum",
				"emailfrom", "emailto", "emailcc", "emailsubject", "emailsent", "emailreceived", "emailmessageid"),
				fields.stream().map(ProfileField::name).toList());

		ProfileField client = field(fields, HealdanConstants.ATTR_CLIENT);
		assertEquals("998", client.value());
		assertEquals(Source.INHERITED, client.source());
		assertEquals(Long.valueOf(workspace.getId()), client.inheritedFromId());
		assertEquals(workspace.getName(), client.inheritedFromName());
		assertFalse(client.editable());
		assertEquals("Client", client.label());
		assertEquals(Attribute.Type.STRING, client.type());
		ProfileField matter = field(fields, HealdanConstants.ATTR_MATTER);
		assertEquals("1", matter.value());
		assertEquals(Source.INHERITED, matter.source());
		assertEquals(Long.valueOf(workspace.getId()), matter.inheritedFromId());
		assertFalse(matter.editable());

		ProfileField docclass = field(fields, CLASS);
		assertEquals("Docs", docclass.value());
		assertEquals(Source.DEFAULT, docclass.source());
		assertNull(docclass.inheritedFromId());
		assertNull(docclass.inheritedFromName());
		assertTrue(docclass.required());
		assertTrue(docclass.editable());

		for (String name : List.of(HealdanConstants.ATTR_AUTHOR, HealdanConstants.ATTR_TYPIST)) {
			ProfileField user = field(fields, name);
			assertEquals(name, Long.valueOf(clerk.getId()), user.value());
			assertEquals(name, Source.DEFAULT, user.source());
			assertEquals(Attribute.Type.USER, user.type());
			assertTrue(user.editable());
			assertFalse(user.required());
		}

		for (String name : EMAIL) {
			ProfileField email = field(fields, name);
			assertFalse(name, email.editable());
			assertNull(name, email.value());
			assertNull(name, email.source());
		}
		assertEquals(Attribute.Type.DATE, field(fields, HealdanConstants.ATTR_EMAILSENT).type());

		// Empty fields have no source
		ProfileField legacy = field(fields, HealdanConstants.ATTR_LEGACYDOCNUM);
		assertTrue(legacy.editable());
		assertNull(legacy.value());
		assertNull(legacy.source());
		assertNull(field(fields, SUBCLASS).source());
	}

	@Test
	public void testInheritedFromTheNearestFolder() throws Exception {
		Folder sub = fx.folder(documents, "Sub");
		Folder deeper = fx.folder(sub, "Deeper");
		setFolderValue(documents, CLASS, "Letters");

		ProfileField docclass = field(ProfileView.get().forNewDocument(deeper.getId(), clerk), CLASS);
		assertEquals("Letters", docclass.value());
		assertEquals(Source.INHERITED, docclass.source());
		assertEquals(Long.valueOf(documents.getId()), docclass.inheritedFromId());
		assertEquals("Documents", docclass.inheritedFromName());

		// A nearer folder that sets its own wins
		setFolderValue(sub, CLASS, "Memos");
		docclass = field(ProfileView.get().forNewDocument(deeper.getId(), clerk), CLASS);
		assertEquals("Memos", docclass.value());
		assertEquals(Long.valueOf(sub.getId()), docclass.inheritedFromId());
		assertEquals("Sub", docclass.inheritedFromName());

		// The folder's own local value is what a new document in it inherits
		docclass = field(ProfileView.get().forNewDocument(sub.getId(), clerk), CLASS);
		assertEquals(Long.valueOf(sub.getId()), docclass.inheritedFromId());
	}

	@Test
	public void testDocumentOverride() throws Exception {
		setFolderValue(documents, CLASS, "Letters");
		Document memo = create(documents, "memo.txt", Map.of(CLASS, "Memos"));

		List<ProfileField> fields = ProfileView.get().forDocument(reload(memo));
		ProfileField docclass = field(fields, CLASS);
		assertEquals("Memos", docclass.value());
		assertEquals(Source.LOCAL, docclass.source());
		assertNull(docclass.inheritedFromId());
		// A document's own Author is local; client and matter come from the workspace
		ProfileField author = field(fields, HealdanConstants.ATTR_AUTHOR);
		assertEquals(Long.valueOf(clerk.getId()), author.value());
		assertEquals(Source.LOCAL, author.source());
		assertEquals(Source.INHERITED, field(fields, HealdanConstants.ATTR_CLIENT).source());
		assertEquals(Long.valueOf(workspace.getId()), field(fields, HealdanConstants.ATTR_CLIENT).inheritedFromId());
		assertNull(field(fields, HealdanConstants.ATTR_LEGACYDOCNUM).source());

		// Back to what it would inherit
		update(memo, CLASS, "Letters");
		docclass = field(ProfileView.get().forDocument(reload(memo)), CLASS);
		assertEquals("Letters", docclass.value());
		assertEquals(Source.INHERITED, docclass.source());
		assertEquals(Long.valueOf(documents.getId()), docclass.inheritedFromId());
		assertEquals("Documents", docclass.inheritedFromName());
	}

	@Test
	public void testSubclassOptionsCarryTheirClass() throws Exception {
		List<ProfileField> fields = ProfileView.get().forNewDocument(documents.getId(), clerk);

		assertEquals(List.of(new Option("Sub1", "Sub one", "Letters"), new Option("Sub2", "Sub2", "Docs")),
				field(fields, SUBCLASS).options());
		assertEquals(List.of("Docs", "Letters", "Memos"),
				field(fields, CLASS).options().stream().map(Option::value).sorted().toList());
		assertTrue(field(fields, CLASS).options().stream().allMatch(o -> o.docClass() == null));
		assertTrue(field(fields, CLASS).options().stream().allMatch(o -> o.value().equals(o.label())));
		// Fields that aren't picked from a list have no options
		assertNull(field(fields, HealdanConstants.ATTR_LEGACYDOCNUM).options());
		assertNull(field(fields, HealdanConstants.ATTR_AUTHOR).options());
	}

	@Test
	public void testAdminAddedAttribute() throws Exception {
		Document before = create(documents, "before.txt", Map.of());

		Template profile = TemplateDAO.get().findById(ProfileSchema.get().template().getId(), true);
		Attribute court = new Attribute();
		court.setLabel("Court");
		court.setType(Attribute.Type.STRING);
		court.setMandatory(true);
		court.setPosition(15);
		profile.getTemplateAttributes().put("court", court);
		Attribute secret = new Attribute();
		secret.setLabel("Secret");
		secret.setType(Attribute.Type.STRING);
		secret.setHidden(true);
		secret.setPosition(16);
		profile.getTemplateAttributes().put("secret", secret);
		Attribute section = new Attribute();
		section.setLabel("More");
		section.setType(Attribute.Type.SECTION);
		section.setPosition(17);
		profile.getTemplateAttributes().put("more", section);
		TemplateDAO.get().store(profile);

		List<ProfileField> fields = ProfileView.get().forNewDocument(documents.getId(), clerk);
		ProfileField last = fields.get(fields.size() - 1);
		assertEquals("court", last.name());
		assertEquals("Court", last.label());
		assertEquals(Attribute.Type.STRING, last.type());
		assertTrue(last.required());
		assertTrue(last.editable());
		assertNull(last.value());
		assertNull(last.source());
		// Hidden attributes and sections aren't fields
		assertEquals(16, fields.size());

		// A document filed before the attribute existed shows it empty
		ProfileField onBefore = field(ProfileView.get().forDocument(reload(before)), "court");
		assertNull(onBefore.value());
		assertNull(onBefore.source());
	}

	// A property that applies to some Classes only (the properties-by-Class design, section 5.4)

	@Test
	public void testAPropertyOfAnotherClassIsAnsweredEmpty() throws Exception {
		invoiceNumber();
		Document invoice = create(documents, "invoice.txt", Map.of(CLASS, "Invoice", INVOICE_NO, "INV-0042"));
		ProfileField shown = field(ProfileView.get().forDocument(reload(invoice)), INVOICE_NO);
		assertEquals("INV-0042", shown.value());
		assertEquals(Source.LOCAL, shown.source());
		assertEquals(List.of("Invoice"), shown.classes());
		assertFalse(shown.hidden());

		update(invoice, CLASS, "Letters");

		List<ProfileField> fields = ProfileView.get().forDocument(reload(invoice));
		ProfileField hidden = field(fields, INVOICE_NO);
		assertHidden(hidden);
		assertEquals("Invoice No", hidden.label());
		assertEquals(List.of("Invoice"), hidden.classes());
		assertTrue(hidden.editable());
		// It's kept
		assertEquals("INV-0042", stored(invoice));
		// A built-in property, and a custom one for every Class, say no Classes
		assertNull(field(fields, CLASS).classes());
		assertFalse(field(fields, CLASS).hidden());
		CustomProperties.get().add("Court", PropertyKind.TEXT, null, null, fx.admin());
		ProfileField court = field(ProfileView.get().forDocument(reload(invoice)), "court");
		assertNull(court.classes());
		assertFalse(court.hidden());
	}

	/** What a hidden value would take the place of isn't said either */
	@Test
	public void testAHiddenValueNamesNoFolderItOverrides() throws Exception {
		invoiceNumber();
		setFolderValue(documents, INVOICE_NO, "INV-0001");
		Document invoice = create(documents, "invoice.txt", Map.of(CLASS, "Invoice", INVOICE_NO, "INV-0042"));
		ProfileField shown = field(ProfileView.get().forDocument(reload(invoice)), INVOICE_NO);
		assertEquals("INV-0042", shown.value());
		assertEquals(Long.valueOf(documents.getId()), shown.overridesId());
		assertEquals("Documents", shown.overridesName());

		update(invoice, CLASS, "Letters");

		assertHidden(field(ProfileView.get().forDocument(reload(invoice)), INVOICE_NO));
		assertEquals("INV-0042", stored(invoice));
	}

	@Test
	public void testItShowsAgainWhenTheClassReturns() throws Exception {
		invoiceNumber();
		Document invoice = create(documents, "invoice.txt", Map.of(CLASS, "Invoice", INVOICE_NO, "INV-0042"));
		update(invoice, CLASS, "Letters");
		assertHidden(field(ProfileView.get().forDocument(reload(invoice)), INVOICE_NO));

		update(invoice, CLASS, "Invoice");

		ProfileField shown = field(ProfileView.get().forDocument(reload(invoice)), INVOICE_NO);
		assertEquals("INV-0042", shown.value());
		assertEquals(Source.LOCAL, shown.source());
	}

	@Test
	public void testAMoveUnderAnotherClassHidesTheInheritedValue() throws Exception {
		invoiceNumber();
		Folder invoices = fx.folder(documents, "Invoices");
		Folder mail = fx.folder(documents, "Mail");
		setFolderValue(invoices, CLASS, "Invoice");
		setFolderValue(invoices, INVOICE_NO, "INV-0042");
		setFolderValue(mail, CLASS, "Letters");
		setFolderValue(mail, INVOICE_NO, "INV-0099");
		Document moved = create(invoices, "moved.txt", Map.of());
		ProfileField inherited = field(ProfileView.get().forDocument(reload(moved)), INVOICE_NO);
		assertEquals("INV-0042", inherited.value());
		assertEquals(Long.valueOf(invoices.getId()), inherited.inheritedFromId());

		DocumentManager.get().moveToFolder(reload(moved), FolderDAO.get().findById(mail.getId()),
				fx.documentHistory(clerk));

		assertHidden(field(ProfileView.get().forDocument(reload(moved)), INVOICE_NO));
		assertEquals("INV-0099", stored(moved));
		// The form for a new document there, too
		assertHidden(field(ProfileView.get().forNewDocument(mail.getId(), clerk), INVOICE_NO));
	}

	@Test
	public void testAValuePassesThroughAFolderItDoesNotApplyTo() throws Exception {
		invoiceNumber();
		Folder middle = fx.folder(documents, "Middle");
		Folder deep = fx.folder(middle, "Deep");
		setFolderValue(documents, CLASS, "Invoice");
		setFolderValue(documents, INVOICE_NO, "INV-0042");
		setFolderValue(middle, CLASS, "Letters");

		assertEquals("INV-0042", field(ofFolder(documents), INVOICE_NO).value());
		assertHidden(field(ofFolder(middle), INVOICE_NO));
		assertEquals(List.of("Invoice"), field(ofFolder(middle), INVOICE_NO).classes());
		assertHidden(field(ofFolder(deep), INVOICE_NO));

		ProfileField inherited = field(ProfileView.get()
				.forDocument(reload(create(deep, "invoice.txt", Map.of(CLASS, "Invoice")))), INVOICE_NO);
		assertEquals("INV-0042", inherited.value());
		assertEquals(Source.INHERITED, inherited.source());
		assertEquals(Long.valueOf(documents.getId()), inherited.inheritedFromId());
		assertHidden(field(ProfileView.get().forDocument(reload(create(deep, "letter.txt", Map.of()))), INVOICE_NO));
	}

	@Test
	public void testAnUntickHidesAndATickShows() throws Exception {
		invoiceNumber();
		Document invoice = create(documents, "invoice.txt", Map.of(CLASS, "Invoice", INVOICE_NO, "INV-0042"));

		applyTo(List.of("Letters"));
		assertHidden(field(ProfileView.get().forDocument(reload(invoice)), INVOICE_NO));

		applyTo(List.of("Letters", "Invoice"));
		assertEquals("INV-0042", field(ProfileView.get().forDocument(reload(invoice)), INVOICE_NO).value());

		applyTo(null);
		ProfileField everywhere = field(ProfileView.get().forDocument(reload(invoice)), INVOICE_NO);
		assertEquals("INV-0042", everywhere.value());
		assertNull(everywhere.classes());
	}

	@Test
	public void testABlankClassFollowsTheDefaultClass() throws Exception {
		invoiceNumber();
		Document odd = create(documents, "odd.txt", Map.of(INVOICE_NO, "INV-0042"));
		new JdbcTemplate(Context.get(DataSource.class)).update(
				"update ld_document_ext set ld_stringvalue = null where ld_docid = ? and ld_name = ?", odd.getId(), CLASS);
		Context.get(CacheEvictor.class).evictDocuments(List.of(odd.getId()));
		assertNull(field(ProfileView.get().forDocument(reload(odd)), CLASS).value());
		assertHidden(field(ProfileView.get().forDocument(reload(odd)), INVOICE_NO));

		HealdanSettings.get().set(HealdanSettings.CLASS_DEFAULT, "Invoice");

		assertEquals("INV-0042", field(ProfileView.get().forDocument(reload(odd)), INVOICE_NO).value());
	}

	@Test
	public void testACopyKeepsAHiddenValue() throws Exception {
		invoiceNumber();
		Document invoice = create(documents, "invoice.txt", Map.of(CLASS, "Invoice", INVOICE_NO, "INV-0042"));
		update(invoice, CLASS, "Letters");

		Document copy = DocumentManager.get()
				.copyToFolder(reload(invoice), fx.folder(documents, "Copies"), fx.documentHistory(clerk), false, false,
						false)
				.getDocument();
		awaitAsyncWork();
		assertHidden(field(ProfileView.get().forDocument(reload(copy)), INVOICE_NO));

		applyTo(List.of("Invoice", "Letters"));
		assertEquals("INV-0042", field(ProfileView.get().forDocument(reload(copy)), INVOICE_NO).value());
	}

	/** The email properties belong to emails, by the file's type (built-in property conditions design, section 4) */
	@Test
	public void testAnEmailValueShowsOnAnEmailOnly() throws Exception {
		Document letter = create(documents, "letter.txt", Map.of(HealdanConstants.ATTR_EMAILSUBJECT, "Lease"));

		assertEmailValueHidden(letter);
		// It's kept, and shows again once the file is an email, in any case
		Document email = reload(letter);
		assertEquals("Lease", email.getValue(HealdanConstants.ATTR_EMAILSUBJECT));
		email.setType("MSG");
		ProfileField shown = field(ProfileView.get().forDocument(email), HealdanConstants.ATTR_EMAILSUBJECT);
		assertFalse(shown.hidden());
		assertEquals("Lease", shown.value());
		assertEquals(Source.LOCAL, shown.source());
		// An email whose new version isn't one
		email.setType("pdf");
		assertHidden(field(ProfileView.get().forDocument(email), HealdanConstants.ATTR_EMAILSUBJECT));
	}

	@Test
	public void testAnEmailValueIsHiddenWhateverIsLimited() throws Exception {
		invoiceNumber();
		Document invoice = create(documents, "invoice.txt",
				Map.of(CLASS, "Invoice", INVOICE_NO, "INV-0042", HealdanConstants.ATTR_EMAILSUBJECT, "Lease"));

		assertEmailValueHidden(invoice);
		assertEquals("INV-0042", field(ProfileView.get().forDocument(reload(invoice)), INVOICE_NO).value());
	}

	@Test
	public void testTheClassWhenBlankIsTheFoldersThenTheDefault() throws Exception {
		Folder sub = fx.folder(documents, "Sub");
		Document memo = create(sub, "memo.txt", Map.of(CLASS, "Memos"));
		assertEquals("Docs", ProfileView.get().classWhenBlank(sub.getId()));
		assertEquals("Docs", ProfileView.get().classWhenBlank(reload(memo)));

		setFolderValue(documents, CLASS, "Letters");

		assertEquals("Letters", ProfileView.get().classWhenBlank(sub.getId()));
		assertEquals("Letters", ProfileView.get().classWhenBlank(reload(memo)));
	}

	/** Adds the Class Invoice and the property Invoice No, for Invoice alone */
	private void invoiceNumber() throws Exception {
		ClassOptions.get().addClass("Invoice", fx.admin());
		assertEquals(INVOICE_NO, CustomProperties.get()
				.add("Invoice No", PropertyKind.TEXT, null, List.of("Invoice"), fx.admin()).name());
	}

	private void applyTo(List<String> classes) throws Exception {
		CustomProperties.get().edit(INVOICE_NO, "Invoice No", null, Optional.ofNullable(classes), fx.admin());
	}

	private List<ProfileField> ofFolder(Folder folder) throws Exception {
		return ProfileView.get().forFolder(FolderDAO.get().findById(folder.getId(), true), workspace.getId());
	}

	private static void assertHidden(ProfileField field) {
		assertTrue(field.toString(), field.hidden());
		assertNull(field.value());
		assertNull(field.source());
		assertNull(field.inheritedFromId());
		assertNull(field.inheritedFromName());
		assertNull(field.overridesId());
		assertNull(field.overridesName());
	}

	private static void assertEmailValueHidden(Document document) throws Exception {
		ProfileField subject = field(ProfileView.get().forDocument(reload(document)),
				HealdanConstants.ATTR_EMAILSUBJECT);
		assertHidden(subject);
		assertNull(subject.classes());
		assertFalse(subject.editable());
	}

	/** @return the document's stored Invoice No, shown or not */
	private static String stored(Document document) {
		return new JdbcTemplate(Context.get(DataSource.class)).queryForObject(
				"select ld_stringvalue from ld_document_ext where ld_docid = ? and ld_name = ?", String.class,
				document.getId(), INVOICE_NO);
	}

	private static AttributeOption option(AttributeSet set, String attribute, String value, String label,
			String category, int position) {
		AttributeOption option = new AttributeOption(set.getId(), attribute, value, category);
		option.setLabel(label);
		option.setPosition(position);
		return option;
	}

	private static ProfileField field(List<ProfileField> fields, String name) {
		return fields.stream().filter(f -> f.name().equals(name)).findFirst()
				.orElseThrow(() -> new AssertionError("No field " + name));
	}

	/** As the old UI's folder edit does: the listener records the local value and passes it down */
	private void setFolderValue(Folder folder, String name, String value) throws Exception {
		Folder current = FolderDAO.get().findById(folder.getId(), true);
		current.setValue(name, value);
		FolderHistory transaction = fx.folderHistory(fx.admin());
		transaction.setEvent(FolderEvent.CHANGED);
		FolderDAO.get().store(current, transaction);
	}

	private Document create(Folder folder, String fileName, Map<String, Object> values) throws Exception {
		Document vo = new Document();
		vo.setFileName(fileName);
		vo.setFolder(folder);
		vo.setTenantId(Tenant.DEFAULT_ID);
		vo.setLanguage("en");
		values.forEach(vo::setValue);
		Document created = DocumentManager.get()
				.create(new ByteArrayInputStream("Healdan".getBytes(StandardCharsets.UTF_8)), vo,
						fx.documentHistory(clerk))
				.getDocument();
		awaitAsyncWork();
		return created;
	}

	/** Edits through CE's update, as the GUI does */
	private void update(Document document, String name, Object value) throws Exception {
		Document current = reload(document);
		Document vo = new Document(current);
		// The attribute objects are shared with the stored document
		vo.getAttributes().replaceAll((n, a) -> new Attribute(a));
		vo.setValue(name, value);
		DocumentHistory transaction = fx.documentHistory(clerk);
		transaction.setEvent(DocumentEvent.CHANGED);
		DocumentManager.get().update(current, vo, transaction);
	}

	private static Document reload(Document document) throws Exception {
		return DocumentDAO.get().findById(document.getId(), true);
	}

	private static void awaitAsyncWork() throws Exception {
		ThreadPoolExecutor pool = ThreadPools.get().getPool("VersionSave");
		long deadline = System.currentTimeMillis() + 20000L;
		while (!pool.getQueue().isEmpty() || pool.getActiveCount() > 0) {
			if (System.currentTimeMillis() > deadline)
				fail("Background version saves didn't finish");
			Thread.sleep(50L);
		}
	}
}
