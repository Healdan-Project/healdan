// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.search;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;

import java.io.IOException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.ThreadPoolExecutor;

import javax.sql.DataSource;

import org.apache.commons.io.FileUtils;
import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import com.logicaldoc.core.document.Document;
import com.logicaldoc.core.document.DocumentDAO;
import com.logicaldoc.core.folder.Folder;
import com.logicaldoc.core.folder.FolderDAO;
import com.logicaldoc.core.metadata.Attribute;
import com.logicaldoc.core.metadata.Template;
import com.logicaldoc.core.metadata.TemplateDAO;
import com.logicaldoc.core.searchengine.Hit;
import com.logicaldoc.core.searchengine.Search;
import com.logicaldoc.core.searchengine.SearchEngine;
import com.logicaldoc.core.searchengine.SearchOptions;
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
import com.logicaldoc.healdan.admin.properties.CustomProperties;
import com.logicaldoc.healdan.profile.ProfileSchema;
import com.logicaldoc.healdan.profile.PropertyKind;
import com.logicaldoc.healdan.profile.PropertyScope;
import com.logicaldoc.healdan.setting.HealdanSettings;
import com.logicaldoc.healdan.support.BulkHits;
import com.logicaldoc.healdan.support.HealdanFixtures;
import com.logicaldoc.util.spring.Context;

/**
 * The Documents, Emails and Docs &amp; Emails searches find a document by the words in its Comments or in a custom
 * property's value, which the full-text index doesn't hold as words, and by a Number property's number. The properties'
 * values are written with JDBC, as they're stored.
 */
public class ValueSearchTest extends AbstractHealdanTestCase {

	private final HealdanFixtures fx = new HealdanFixtures();

	private User admin;

	private User bob;

	private Group readers;

	private Folder documents;

	private Folder other;

	private Document commented;

	private JdbcTemplate jdbc;

	/** A Text property of the Class Invoice alone */
	private String invoiceNo;

	/** A List property of every Class */
	private String status;

	/** A Number property of every Class */
	private String amount;

	/** A document of the Class Invoice, with no value of a custom property */
	private long invoice;

	@Before
	public void createLayout() throws Exception {
		FileUtils.deleteDirectory(((FSStore) Store.get()).getRoot());
		SearchEngine.get().unlock();
		SearchEngine.get().dropIndex();

		admin = fx.admin();
		readers = fx.group("readers");
		bob = fx.user("bob");
		Folder store = fx.store("Main");
		Folder workspace = FolderDAO.get()
				.findById(fx.matter(fx.client(998, "Healdan"), 1, "Demo", store, "Documents").getFolderId());
		documents = FolderDAO.get().findByName(workspace, "Documents", Tenant.DEFAULT_ID, true).get(0);
		other = fx.folder(workspace, "Elsewhere");

		commented = file(documents, "a.txt", "Draft for the Brexit clause review");
		invoice = file(documents, "b.txt", null).getId();
		awaitAsyncWork();

		jdbc = new JdbcTemplate(Context.get(DataSource.class));
		invoiceNo = property("Invoice No", PropertyKind.TEXT, null);
		PropertyScope.get().set(invoiceNo, List.of("Invoice"));
		status = property("Status", PropertyKind.LIST, List.of("Paid", "Long overdue"));
		amount = property("Amount", PropertyKind.NUMBER, null);
		docClass(invoice, "Invoice");
		fx.grant(store, readers, Permission.READ);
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

	private Document file(Folder folder, String name, String comments) throws Exception {
		Document d = fx.upload(folder, name, "text " + name, admin);
		if (comments != null) {
			Document current = DocumentDAO.get().findById(d.getId(), true);
			current.setValue(HealdanConstants.ATTR_COMMENTS, comments);
			DocumentDAO.get().store(current, fx.documentHistory(admin));
		}
		return d;
	}

	private List<Long> search(String q, User as, Long folderId, boolean subPath) throws Exception {
		return ids(run(HealdanConstants.SEARCH_DOCUMENTS_ONLY, q, as, 40, folderId, subPath));
	}

	/** Searches everywhere, as the admin, for documents */
	private List<Long> search(String q) throws Exception {
		return search(q, admin, null, false);
	}

	private List<Long> search(int type, String q) throws Exception {
		return ids(run(type, q, admin, 40, null, false));
	}

	private Search run(int type, String q, User as, int maxHits, Long folderId, boolean subPath) throws Exception {
		SearchOptions options = Search.newOptions(type);
		options.setExpression(q);
		options.setUserId(as.getId());
		options.setMaxHits(maxHits);
		options.setFolderId(folderId);
		options.setSearchInSubPath(subPath);
		Search search = Search.get(options);
		search.search();
		return search;
	}

	private static List<Long> ids(Search search) {
		return search.getHits().stream().map(Hit::getId).toList();
	}

	private static List<Long> matches(String q) {
		return ValueMatch.documentIds(q, Tenant.DEFAULT_ID, 0);
	}

	/** Adds a property of every Class */
	private String property(String label, PropertyKind kind, List<String> choices) throws Exception {
		return CustomProperties.get().add(label, kind, choices, null, admin).name();
	}

	private void docClass(long docId, String docClass) {
		text(docId, HealdanConstants.ATTR_DOCCLASS, docClass);
	}

	private void text(long docId, String name, String value) {
		row(docId, name, Attribute.Type.STRING, "ld_stringvalue", value);
	}

	private void number(long docId, double value) {
		row(docId, amount, Attribute.Type.DOUBLE, "ld_doublevalue", value);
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

	@Test
	public void testFindsAWordInComments() throws Exception {
		assertEquals(List.of(commented.getId()), search("brexit", admin, null, false));
		assertEquals(List.of(commented.getId()), search("CLAUSE", admin, null, false));
	}

	@Test
	public void testAllWordsMustMatch() throws Exception {
		assertEquals(List.of(), search("brexit annex", admin, null, false));
		assertEquals(List.of(commented.getId()), search("brexit review", admin, null, false));
	}

	@Test
	public void testOperatorsAndWildcardsAreNotMatchedAsText() throws Exception {
		assertEquals(List.of(commented.getId()), search("\"brexit\" AND +review", admin, null, false));
		assertEquals(List.of(), search("%", admin, null, false));
		assertEquals(List.of(), search("b_exit", admin, null, false));
	}

	@Test
	public void testUnreadableIsNotAdded() throws Exception {
		text(invoice, invoiceNo, "INV-2041");
		number(invoice, 4500);
		assertEquals(List.of(), search("brexit", bob, null, false));
		assertEquals(List.of(), search("inv-2041", bob, null, false));
		assertEquals(List.of(), search("4500", bob, null, false));
	}

	@Test
	public void testRespectsTheFolderScope() throws Exception {
		Document outside = file(other, "c.txt", "Brexit notes elsewhere");

		assertEquals(List.of(outside.getId()),
				ValueMatch.documentIds("brexit", Tenant.DEFAULT_ID, 10, ValueMatch.Kind.ALL, null, other.getId(),
						false));
		assertEquals(List.of(commented.getId()), search("brexit", admin, documents.getId(), false));
		assertEquals(List.of(outside.getId()), search("brexit", admin, other.getId(), true));

		// The subfolders count when asked for, at any depth
		Folder deeper = fx.folder(fx.folder(documents, "Sub"), "Deeper");
		Document inside = file(deeper, "d.txt", "Brexit deep");
		assertEquals(List.of(commented.getId()), search("brexit", admin, documents.getId(), false));
		assertEquals(List.of(inside.getId(), commented.getId()), search("brexit", admin, documents.getId(), true));
	}

	@Test
	public void testNewestFirst() throws Exception {
		Document newer = file(documents, "e.txt", "Brexit again");
		assertEquals(List.of(newer.getId(), commented.getId()),
				ValueMatch.documentIds("brexit", Tenant.DEFAULT_ID, 10));
		assertEquals(List.of(newer.getId()), ValueMatch.documentIds("brexit", Tenant.DEFAULT_ID, 1));
	}

	@Test
	public void testFindsATextValue() throws Exception {
		text(invoice, invoiceNo, "INV-2041");
		assertEquals(List.of(invoice), search("inv-2041"));
		assertEquals(List.of(), search("inv-2042"));
		assertEquals(List.of(invoice), search("inv-2041", admin, documents.getId(), false));
		assertEquals(List.of(), search("inv-2041", admin, other.getId(), true));
	}

	@Test
	public void testFindsAListValue() throws Exception {
		text(invoice, status, "Long overdue");
		assertEquals(List.of(invoice), search("OVERDUE long"));
	}

	@Test
	public void testFindsANumber() throws Exception {
		number(invoice, 4500);
		for (String q : List.of("4500", "4500.00", "4,500", " 4500 "))
			assertEquals(q, List.of(invoice), search(q));
		for (String q : List.of("45", "4500.01"))
			assertEquals(q, List.of(), search(q));
		// Not written as a number is here
		for (String q : List.of("+4500", "4.5e3", "4500d", "45,00", "4500.", "0x1194", "-4500", "NaN"))
			assertEquals(q, List.of(), matches(q));

		number(invoice, -0.75);
		assertEquals(List.of(invoice), matches("-0.75"));
		// Which the index reads as leaving a word out
		assertEquals(List.of(invoice), search("-0.75"));
		assertEquals(List.of(), matches("0.75"));
		number(invoice, 1234567.5);
		assertEquals(List.of(invoice), matches("1,234,567.50"));
	}

	@Test
	public void testFindsAWholeNumber() throws Exception {
		// Only LogicalDOC's own editor made one
		Template profile = ProfileSchema.get().template();
		Attribute attribute = new Attribute();
		attribute.setLabel("Copies");
		attribute.setType(Attribute.Type.INTEGER);
		profile.getTemplateAttributes().put("copies", attribute);
		TemplateDAO.get().store(profile);
		row(invoice, "copies", Attribute.Type.INTEGER, "ld_intvalue", 12L);

		assertEquals(List.of(invoice), matches("12.0"));
		assertEquals(List.of(), matches("12.5"));
		assertEquals(List.of(), matches("1"));
	}

	@Test
	public void testEveryWordInOneValue() throws Exception {
		text(invoice, invoiceNo, "INV-2041");
		text(invoice, status, "Long overdue");
		assertEquals(List.of(), search("overdue 2041"));
		// Nor between Comments and a property
		text(commented.getId(), status, "Long overdue");
		assertEquals(List.of(), search("brexit overdue"));

		text(invoice, invoiceNo, "2041, overdue");
		assertEquals(List.of(invoice), search("overdue 2041"));
	}

	@Test
	public void testANumberAmongWordsIsText() throws Exception {
		number(invoice, 4500);
		assertEquals(List.of(), search("invoice 4500"));
		assertEquals(List.of(), search("4500 4500"));
		text(commented.getId(), status, "Invoice 4500 paid");
		assertEquals(List.of(commented.getId()), search("invoice 4500"));
		// Alone, it's both
		assertEquals(List.of(invoice, commented.getId()), search("4500"));
	}

	@Test
	public void testHiddenValueFindsNothing() throws Exception {
		text(invoice, invoiceNo, "INV-2041");
		docClass(invoice, "Letter");
		assertEquals(List.of(), search("inv-2041"));

		// A document with no Class is of the Default Class
		HealdanSettings.get().set(HealdanSettings.CLASS_DEFAULT, "Letter");
		docClass(invoice, " ");
		assertEquals(List.of(), search("inv-2041"));
		HealdanSettings.get().set(HealdanSettings.CLASS_DEFAULT, "Invoice");
		assertEquals(List.of(invoice), search("inv-2041"));
		jdbc.update("delete from ld_document_ext where ld_docid = ? and ld_name = ?", invoice,
				HealdanConstants.ATTR_DOCCLASS);
		assertEquals(List.of(invoice), search("inv-2041"));

		// Each property by its own Classes, a Number too
		number(invoice, 4500);
		PropertyScope.get().set(amount, List.of("Letter"));
		text(invoice, status, "Long overdue");
		PropertyScope.get().set(status, List.of());
		assertEquals(List.of(), search("4500"));
		assertEquals(List.of(), search("overdue"));
		docClass(invoice, "Letter");
		assertEquals(List.of(invoice), search("4500"));
		assertEquals(List.of(), search("inv-2041"));
	}

	@Test
	public void testRemovedAndBuiltInPropertiesFindNothing() throws Exception {
		String gone = property("Gone", PropertyKind.TEXT, null);
		String goneNumber = property("Gone number", PropertyKind.NUMBER, null);
		CustomProperties.get().remove(gone, admin);
		CustomProperties.get().remove(goneNumber, admin);
		text(invoice, gone, "INV-2041");
		row(invoice, goneNumber, Attribute.Type.DOUBLE, "ld_doublevalue", 4500d);
		row(invoice, HealdanConstants.ATTR_AUTHOR, Attribute.Type.USER, "ld_stringvalue", "zoe.quill");
		text(invoice, HealdanConstants.ATTR_EMAILSUBJECT, "Kestrel");
		for (String q : List.of("inv-2041", "4500", "zoe.quill", "kestrel"))
			assertEquals(q, List.of(), search(q));
	}

	@Test
	public void testOtherKindsFindNothing() throws Exception {
		row(invoice, property("Approver", PropertyKind.PERSON, null), Attribute.Type.USER, "ld_stringvalue",
				"zoe.quill");
		row(invoice, property("Approved", PropertyKind.YES_NO, null), Attribute.Type.BOOLEAN, "ld_intvalue", 1L);
		row(invoice, property("Due", PropertyKind.DATE, null), Attribute.Type.DATE, "ld_datevalue",
				Timestamp.from(Instant.parse("2026-03-01T00:00:00Z")));
		for (String q : List.of("zoe.quill", "1", "2026", "2026-03-01"))
			assertEquals(q, List.of(), search(q));
	}

	@Test
	public void testOnlyTheValueShownIsLookedAt() throws Exception {
		// LogicalDOC keeps a property's further values in rows named after it, which Healdan shows nowhere
		text(invoice, status, "Paid");
		text(invoice, status + "-0001", "Long overdue");
		jdbc.update("update ld_document_ext set ld_parent = ? where ld_docid = ? and ld_name = ?", status, invoice,
				status + "-0001");
		assertEquals(List.of(invoice), search("paid"));
		assertEquals(List.of(), search("overdue"));
	}

	@Test
	public void testLikeCharactersArePlain() throws Exception {
		text(invoice, invoiceNo, "50% deposit");
		text(commented.getId(), status, "500 deposit");
		assertEquals(List.of(invoice), search("50%"));
		text(invoice, invoiceNo, "a_b\\c!d");
		text(commented.getId(), status, "axb\\c!d");
		assertEquals(List.of(invoice), matches("a_b\\c!d"));

		text(invoice, invoiceNo, "Smith and Jones");
		assertEquals(List.of(), matches("AND"));
		assertEquals(List.of(), matches("NOT \"\" ()"));
		assertEquals(List.of(), matches(" "));
		assertEquals(List.of(), matches(null));
	}

	@Test
	public void testEmailsScope() throws Exception {
		long email = file(documents, "mail.eml", "Sent about the Brexit clause").getId();
		text(email, status, "Long overdue");
		text(invoice, status, "Long overdue");

		assertEquals(List.of(email), search(HealdanConstants.SEARCH_EMAILS_ONLY, "overdue"));
		assertEquals(List.of(invoice), search(HealdanConstants.SEARCH_DOCUMENTS_ONLY, "overdue"));
		assertEquals(List.of(email, invoice), search(HealdanConstants.SEARCH_ALL_FILES, "overdue"));

		assertEquals(List.of(email), search(HealdanConstants.SEARCH_EMAILS_ONLY, "brexit"));
		assertEquals(List.of(commented.getId()), search(HealdanConstants.SEARCH_DOCUMENTS_ONLY, "brexit"));
		assertEquals(List.of(email, commented.getId()), search(HealdanConstants.SEARCH_ALL_FILES, "brexit"));
	}

	@Test
	public void testAnExcludedWordIsNotInTheValue() throws Exception {
		text(invoice, status, "Acme draft");
		long finished = file(documents, "f.txt", null).getId();
		text(finished, status, "Acme final");
		for (String q : List.of("acme -draft", "-DRAFT acme", "acme NOT draft", "acme AND NOT (draft)", "acme NOT -draft"))
			assertEquals(q, List.of(finished), search(q));
		assertEquals(List.of(), matches("acme -draft NOT final"));
		// What an excluded word is part of is left out too, and its wildcards are plain
		assertEquals(List.of(finished), matches("acme -raf"));
		assertEquals(List.of(finished, invoice), matches("acme -%"));
		// One NOT excludes one word
		assertEquals(List.of(), matches("NOT draft paid"));
		assertEquals(List.of(finished), matches("NOT draft final"));

		for (String q : List.of("-draft", "NOT draft", "-draft -final", "-paid", "NOT 4500"))
			assertEquals(q, List.of(), matches(q));

		// Comments too
		assertEquals(List.of(), search("brexit -clause"));
		assertEquals(List.of(), search("brexit NOT clause"));
		assertEquals(List.of(commented.getId()), search("brexit -annex"));
	}

	@Test
	public void testOperatorsInsideQuotesAreText() throws Exception {
		text(invoice, status, "DO NOT PAY until approved");
		assertEquals(List.of(invoice), search("\"DO NOT PAY\""));
		assertEquals(List.of(invoice), search("\"do NOT pay\" approved"));
		assertEquals(List.of(), search("DO NOT PAY"));
		text(invoice, status, "Unit -A12 (rear)");
		assertEquals(List.of(invoice), search("\"-A12\""));
		assertEquals(List.of(invoice), search("\"unit -A12 (rear)\""));
		// A lone sign isn't looked for
		assertEquals(List.of(invoice), matches("\"unit - rear\""));
		text(invoice, status, "Unit A12");
		assertEquals(List.of(), matches("\"-A12\""));
	}

	@Test
	public void testAPhraseOrAGroupIsExcludedWhole() throws Exception {
		text(invoice, status, "Acme final");
		long approved = file(documents, "f.txt", null).getId();
		text(approved, status, "Acme approved");
		for (String q : List.of("acme -(draft OR final)", "acme NOT (draft OR final)", "acme -(draft final)",
				"-(draft (final)) acme", "acme -(\"final\")"))
			assertEquals(q, List.of(approved), search(q));
		// AND leaves out only what holds both, and what follows a group is wanted again
		assertEquals(List.of(approved, invoice), matches("acme -(draft AND final)"));
		assertEquals(List.of(invoice), matches("-(draft OR approved) final"));

		text(invoice, status, "Acme long overdue");
		text(approved, status, "Acme overdue");
		for (String q : List.of("acme -\"long overdue\"", "acme NOT \"long overdue\"", "acme -(\"long overdue\" OR paid)"))
			assertEquals(q, List.of(approved), search(q));
	}

	@Test
	public void testBracketsInsideAWord() throws Exception {
		text(invoice, invoiceNo, "INV-2041(b)");
		for (String q : List.of("INV-2041(b)", "\"INV-2041(b)\"", "inv*41"))
			assertEquals(q, List.of(invoice), search(q));
		assertEquals(List.of(), search("INV-2041(c)"));

		// Left out, it's one word too
		text(invoice, status, "Acme INV-2041(b)");
		text(commented.getId(), status, "Acme INV-2041(c)");
		assertEquals(List.of(commented.getId()), matches("acme -INV-2041(b)"));
	}

	@Test
	public void testASlashIsText() throws Exception {
		text(invoice, invoiceNo, "2026/041");
		for (String q : List.of("2026/041", "\"2026/041\"", "026/04"))
			assertEquals(q, List.of(invoice), search(q));
		assertEquals(List.of(), search("2026/042"));

		assertEquals("2026\\/041", ExtensionFilteredSearch.plainSlashes("2026/041"));
		assertEquals("a\\/b\\\\\\/c", ExtensionFilteredSearch.plainSlashes("a\\/b\\\\/c"));
	}

	@Test
	public void testCapitalsAreTheDatabases() throws Exception {
		// Java's lower case of these isn't PostgreSQL's
		for (String value : List.of("\u03a0\u0391\u03a0\u0391\u0394\u039f\u03a0\u039f\u03a5\u039b\u039f\u03a3",
				"\u0130STANBUL")) {
			text(invoice, invoiceNo, value);
			assertEquals(value, List.of(invoice), search(value));
		}
	}

	@Test
	public void testALoneNegativeNumberIsNotAnExcludedWord() throws Exception {
		text(invoice, status, "Adjusted by -0.75");
		text(commented.getId(), status, "Adjusted by 0.75");
		assertEquals(List.of(invoice), matches("-0.75"));
		// Beside another word, it is
		assertEquals(List.of(), matches("adjusted -0.75"));
	}

	@Test
	public void testDeletedAndOtherTenantsDocumentsAreNotFound() throws Exception {
		text(invoice, status, "Long overdue");
		text(commented.getId(), status, "Long overdue");
		jdbc.update("update ld_document set ld_deleted = 1 where ld_id = ?", invoice);
		jdbc.update("update ld_document set ld_tenantid = 99 where ld_id = ?", commented.getId());
		new BulkHits().evict(List.of(invoice, commented.getId()));
		assertEquals(List.of(), matches("overdue"));
		assertEquals(List.of(), search("overdue"));
		assertEquals(List.of(commented.getId()), ValueMatch.documentIds("overdue", 99, 0));
	}

	@Test
	public void testATypeInCapitals() throws Exception {
		text(invoice, status, "Long overdue");
		jdbc.update("update ld_document set ld_type = 'EML' where ld_id = ?", invoice);
		new BulkHits().evict(List.of(invoice));
		assertEquals(List.of(invoice), search(HealdanConstants.SEARCH_EMAILS_ONLY, "overdue"));
		assertEquals(List.of(), search(HealdanConstants.SEARCH_DOCUMENTS_ONLY, "overdue"));
	}

	@Test
	public void testAFileWithNoTypeIsADocument() throws Exception {
		text(invoice, status, "Long overdue");
		jdbc.update("update ld_document set ld_type = null where ld_id = ?", invoice);
		new BulkHits().evict(List.of(invoice));
		assertEquals(List.of(invoice), search(HealdanConstants.SEARCH_DOCUMENTS_ONLY, "overdue"));
		assertEquals(List.of(), search(HealdanConstants.SEARCH_EMAILS_ONLY, "overdue"));
	}

	@Test
	public void testDocumentsDontFillTheEmailsCap() throws Exception {
		long email = file(documents, "mail.eml", null).getId();
		text(email, status, "Long overdue");
		newerOverdue("txt");
		assertEquals(List.of(email), search(HealdanConstants.SEARCH_EMAILS_ONLY, "overdue"));
	}

	@Test
	public void testEmailsDontFillTheDocumentsCap() throws Exception {
		text(invoice, status, "Long overdue");
		newerOverdue("eml");
		assertEquals(List.of(invoice), search(HealdanConstants.SEARCH_DOCUMENTS_ONLY, "overdue"));
	}

	/** Adds more matching files than are found, newer than the rest */
	private void newerOverdue(String ext) {
		newerOverdue(documents, ext);
	}

	private void newerOverdue(Folder folder, String ext) {
		BulkHits bulk = new BulkHits();
		bulk.set(bulk.copies(invoice, folder, ExtensionFilteredSearch.VALUES_WINDOW + 1,
				i -> "copy-" + i + "." + ext), status, Attribute.Type.STRING, "Long overdue", null);
	}

	@Test
	public void testUnreadableDocumentsDontFillTheCap() throws Exception {
		User carol = fx.user("carol", readers.getName());
		Folder matter = FolderDAO.get().findById(documents.getParentId());
		fx.grant(matter, readers, Permission.READ);
		Folder closed = FolderDAO.get().findById(
				fx.matter(fx.client(999, "Elsewhere"), 1, "Closed", fx.store("Closed"), "Documents").getFolderId());
		text(invoice, status, "Long overdue");
		newerOverdue(FolderDAO.get().findByName(closed, "Documents", Tenant.DEFAULT_ID, true).get(0), "txt");

		ExtensionFilteredSearch found = (ExtensionFilteredSearch) run(HealdanConstants.SEARCH_DOCUMENTS_ONLY, "overdue",
				carol, 2000, null, false);
		assertEquals(List.of(invoice), ids(found));
		assertTrue(found.isComplete());
		// The admin reads them all
		assertFalse(overdue(2000).isComplete());
	}

	@Test
	public void testAReaderFindsWhatTheyMayRead() throws Exception {
		User carol = fx.user("carol", readers.getName());
		// The folder's rights are its matter's
		fx.grant(FolderDAO.get().findById(documents.getParentId()), readers, Permission.READ);
		text(invoice, status, "Long overdue");
		text(commented.getId(), status, "Long overdue");
		assertEquals(List.of(invoice, commented.getId()), search("overdue", carol, null, false));

		// The document's own grants come before its folder's
		fx.documentRow(invoice, readers.getId(), Permission.WRITE);
		assertEquals(List.of(commented.getId()), search("overdue", carol, null, false));

		jdbc.update("update ld_document set ld_published = 0 where ld_id = ?", commented.getId());
		new BulkHits().evict(List.of(commented.getId()));
		assertEquals(List.of(), search("overdue", carol, null, false));
		assertEquals(List.of(invoice, commented.getId()), search("overdue"));
	}

	@Test
	public void testARowThatGrantsNothingKeepsAReaderOut() throws Exception {
		User carol = fx.user("carol", readers.getName());
		fx.grant(FolderDAO.get().findById(documents.getParentId()), readers, Permission.READ);
		text(invoice, status, "Long overdue");
		text(commented.getId(), status, "Long overdue");

		// The document's own row decides, though her folder reads
		fx.documentRow(invoice, readers.getId());
		assertEquals(List.of(commented.getId()), search("overdue", carol, null, false));
		// The query itself leaves it out, so it doesn't count toward the cap
		assertEquals(List.of(commented.getId()), ValueMatch.documentIds("overdue", Tenant.DEFAULT_ID, 0,
				ValueMatch.Kind.ALL, UserDAO.get().findById(carol.getId()), null, false));
		assertEquals(List.of(invoice, commented.getId()), search("overdue"));
	}

	@Test
	public void testADocumentFoundTwiceIsOneHit() throws Exception {
		text(commented.getId(), status, "Brexit");
		text(invoice, status, "Brexit");
		Document current = DocumentDAO.get().findById(invoice, true);
		SearchEngine.get().addHit(current, "brexit in the file");
		// The index's hit first, though the other's Comments and property hold the word too
		text(file(documents, "z.txt", null).getId(), status, "Paid");
		assertEquals(List.of(invoice, commented.getId()), search("brexit"));
	}

	@Test
	public void testCapMakesTheTotalAFloor() throws Exception {
		BulkHits bulk = new BulkHits();
		List<Long> copies = bulk.copies(invoice, documents, ExtensionFilteredSearch.VALUES_WINDOW - 1,
				i -> "copy-" + i + ".txt");
		bulk.set(copies, status, Attribute.Type.STRING, "Long overdue", null);
		ExtensionFilteredSearch below = overdue(2000);
		assertEquals(copies.size(), below.getHits().size());
		assertTrue(below.isComplete());

		// One cap for Comments and properties together
		text(commented.getId(), HealdanConstants.ATTR_COMMENTS, "Overdue");
		ExtensionFilteredSearch capped = overdue(2000);
		assertEquals(ExtensionFilteredSearch.VALUES_WINDOW, capped.getHits().size());
		assertFalse(capped.isComplete());
		assertFalse("A wider window would find the same", capped.isWindowFull());

		// The search's own window, filled
		ExtensionFilteredSearch full = overdue(10);
		assertEquals(10, full.getHits().size());
		assertTrue(full.isWindowFull());
	}

	private ExtensionFilteredSearch overdue(int maxHits) throws Exception {
		return (ExtensionFilteredSearch) run(HealdanConstants.SEARCH_DOCUMENTS_ONLY, "overdue", admin, maxHits, null,
				false);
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
