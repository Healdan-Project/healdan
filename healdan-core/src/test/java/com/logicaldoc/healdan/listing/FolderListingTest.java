// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.listing;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;
import static org.junit.Assert.fail;
import static org.junit.Assume.assumeTrue;

import java.io.IOException;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.time.zone.ZoneOffsetTransition;
import java.util.ArrayList;
import java.util.Date;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.stream.Collectors;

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
import com.logicaldoc.core.folder.Folder;
import com.logicaldoc.core.folder.FolderDAO;
import com.logicaldoc.core.metadata.Attribute;
import com.logicaldoc.core.security.Permission;
import com.logicaldoc.core.security.Tenant;
import com.logicaldoc.core.security.user.Group;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.core.store.FSStore;
import com.logicaldoc.core.store.Store;
import com.logicaldoc.core.threading.ThreadPools;
import com.logicaldoc.healdan.AbstractHealdanTestCase;
import com.logicaldoc.healdan.HealdanConstants;
import com.logicaldoc.healdan.admin.properties.CustomProperties;
import com.logicaldoc.healdan.listing.ListingQuery.Edited;
import com.logicaldoc.healdan.listing.ListingQuery.Sort;
import com.logicaldoc.healdan.profile.PropertyColumn;
import com.logicaldoc.healdan.profile.PropertyKind;
import com.logicaldoc.healdan.profile.PropertyScope;
import com.logicaldoc.healdan.security.AccessChecks;
import com.logicaldoc.healdan.security.FolderReads;
import com.logicaldoc.healdan.setting.HealdanSettings;
import com.logicaldoc.healdan.support.HealdanFixtures;
import com.logicaldoc.healdan.util.CacheEvictor;
import com.logicaldoc.util.spring.Context;

/**
 * {@link FolderListing}: a folder's documents paged, sorted, filtered and
 * counted in the database (M6 spec sections 9.2 and 9.5), showing exactly what
 * {@link AccessChecks#readableDocuments} allows.
 * <p>
 * Alice, Bob and Carol read matter 998.1 through the Store; Carol is a
 * publisher; Outsider has no grant. {@link #ruleLayout()} fills Open, whose
 * documents differ in their own ACLs, publishing, deletion and doc #, and
 * Closed, which has an ACL of its own that grants the admin alone.
 * {@link #sortedLayout()} fills Sorted with five documents whose title, doc #,
 * version, author, class and edit date are set to sort and filter by, and
 * {@link #columnsLayout()} Columns with six whose list columns are, and
 * {@link #propertyLayout} a folder with five to sort by a custom property.
 * <p>
 * Uploads are slow, about a second each, so the layouts upload a few
 * documents and copy the rest, rows and properties and ACL, with JDBC.
 */
public class FolderListingTest extends AbstractHealdanTestCase {

	/** The day the edit-date presets count from, at noon */
	private static final LocalDate TODAY = LocalDate.of(2026, 6, 15);

	private static final ZoneId ZONE = ZoneId.systemDefault();

	private static final Clock CLOCK = Clock.fixed(TODAY.atTime(12, 0).atZone(ZONE).toInstant(), ZONE);

	private final HealdanFixtures fx = new HealdanFixtures();

	private User admin;

	private User alice;

	private User bob;

	private User carol;

	private User outsider;

	private Folder documents;

	private Folder open;

	private Folder closed;

	private Folder sorted;

	/** The next id {@link #copy} gives */
	private long nextId;

	/** In Open: no ACL of its own */
	private long a;

	/** In Open: Alice's group may read it */
	private long b;

	/** In Open: Alice's group has a row that grants something, but not READ */
	private long c;

	/** In Open: only another group has rows */
	private long d;

	/** In Open: not published */
	private long e;

	/** In Open: deleted */
	private long f;

	/** In Open: no doc #, or one that isn't 1 to 18 digits */
	private final List<Long> g = new ArrayList<>();

	/** In Open: Alice's group has a row that grants nothing */
	private long h;

	/** In Closed: no ACL of its own */
	private long closedPlain;

	/** In Closed: Alice's group may read it */
	private long closedGranted;

	/** In Closed: Alice's group has a row without READ */
	private long closedNoRead;

	/** In Closed: Alice's group has a row that grants nothing */
	private long closedEmpty;

	/** In Sorted */
	private long s1, s2, s3, s4, s5;

	private Folder columns;

	/** In Columns */
	private long k1, k2, k3, k4, k5, k6;

	private Folder properties;

	/** In {@link #properties} */
	private long p1, p2, p3, p4, p5;

	@Before
	public void createLayout() throws Exception {
		FileUtils.deleteDirectory(((FSStore) Store.get()).getRoot());

		admin = fx.admin();
		alice = fx.user("alice");
		bob = fx.user("bob");
		carol = fx.user("carol", "publisher");
		outsider = fx.user("outsider");

		Folder store = fx.store("Main");
		for (User reader : List.of(alice, bob, carol))
			fx.grant(store, reader.getUserGroup(), Permission.READ);
		Folder workspace = FolderDAO.get()
				.findById(fx.matter(fx.client(998, "Healdan"), 1, "Demo", store, "Documents").getFolderId());
		documents = FolderDAO.get().findByName(workspace, "Documents", Tenant.DEFAULT_ID, true).get(0);
		nextId = jdbc().queryForObject("select coalesce(max(ld_id), 0) from ld_document", Long.class) + 100_000;
	}

	/**
	 * Fills Open and Closed
	 */
	private void ruleLayout() throws Exception {
		Group it = fx.group("IT");
		open = fx.folder(documents, "Open");
		closed = fx.folder(documents, "Closed");

		a = fx.upload(open, "a.pdf", "a", admin).getId();
		b = fx.upload(open, "b.pdf", "b", admin).getId();
		c = fx.upload(open, "c.pdf", "c", admin).getId();
		d = fx.upload(open, "d.docx", "d", admin).getId();
		e = fx.upload(open, "e.pdf", "e", admin).getId();
		h = fx.upload(open, "h.docx", "h", admin).getId();
		awaitAsyncWork();

		own(b, alice.getUserGroup(), Permission.READ);
		own(c, alice.getUserGroup(), Permission.DOWNLOAD);
		own(d, it, Permission.READ, Permission.WRITE);
		own(h, alice.getUserGroup());
		Document current = DocumentDAO.get().findById(e, true);
		current.setPublished(false);
		DocumentDAO.get().store(current, fx.documentHistory(admin));

		// Closed: an ACL of its own, which grants the admin alone
		Folder secret = FolderDAO.get().findById(closed.getId(), true);
		secret.setSecurityRef(null);
		FolderDAO.get().store(secret, fx.folderHistory(admin));
		fx.grant(closed, admin.getUserGroup(), Permission.READ, Permission.WRITE);
		awaitAsyncWork();

		// What a listener could change goes in last
		f = copy(a, open, "f.pdf");
		jdbc().update("update ld_document set ld_deleted = 1 where ld_id = ?", f);
		for (String customId : new String[] { null, "ABC", "1234567890123456789", "77 ", "" }) {
			long odd = copy(a, open, "g.pdf");
			jdbc().update("update ld_document set ld_customid = ? where ld_id = ?", customId, odd);
			g.add(odd);
		}
		closedPlain = copy(a, closed, "plain.pdf");
		closedGranted = copy(b, closed, "granted.pdf");
		closedNoRead = copy(c, closed, "noread.pdf");
		closedEmpty = copy(h, closed, "empty.pdf");
		evict();
	}

	/**
	 * Fills Sorted. The two titles alike but for case tie.
	 */
	private void sortedLayout() throws Exception {
		User zed = fx.user("zed");
		User abe = fx.user("abe");
		sorted = fx.folder(documents, "Sorted");
		s1 = fx.upload(sorted, "beta.docx", "1", admin).getId();
		awaitAsyncWork();
		s2 = copy(s1, sorted, "alpha.pdf");
		s3 = copy(s1, sorted, "Alpha.pdf");
		s4 = copy(s1, sorted, "gamma.xlsx");
		s5 = copy(s1, sorted, "delta.msg");

		JdbcTemplate jdbc = jdbc();
		jdbc.update("update ld_user set ld_firstname = 'Aaron', ld_name = 'Zed' where ld_id = ?", zed.getId());
		jdbc.update("update ld_user set ld_firstname = 'Zoe', ld_name = 'Abe' where ld_id = ?", abe.getId());
		set(s1, "8000009", "2.10", abe, "Letters", LocalDateTime.of(2026, 6, 15, 9, 0));
		set(s2, "80000010", "10.0", zed, "Letters", LocalDateTime.of(2026, 6, 12, 23, 59));
		set(s3, "6000007", "1.0", null, null, LocalDateTime.of(2026, 6, 1, 0, 0));
		set(s4, "8000011", "2.9", zed, "Contracts", LocalDateTime.of(2026, 2, 1, 10, 0));
		set(s5, "90000001", "2.0", abe, null, LocalDateTime.of(2025, 12, 31, 23, 0));
		evict();
	}

	/**
	 * Fills Columns with six documents, in id order, whose new columns (list
	 * columns spec section 4.7) are set to sort by, some tying, some missing
	 * (none: no value, a property with no row, or a blank one):
	 *
	 * <pre>
	 *     file          type  matter  filed       size  class      subclass  typist       from               to                 sent
	 * k1  minutes.docx  docx  998.10  03-01 10h   300   Letters    b         Zoe Abe      [Zara &lt;zara@...&gt;] [team@example.com]  [05-02 9h]
	 * k2  letter.msg    msg   998.9   01-01       20    contracts  (null)    Aaron Zed    adam@example.com   (blank)            05-01
	 * k3  mail.eml      eml   998.1   03-01 10h   300   Advice     A         mlee (kept)  Adam@example.com   Board@example.com  (null)
	 * k4  notes.EML     EML   998.1   02-01       null  (no row)   a         (null)       Zed &lt;zed@...&gt;    alice@example.com  05-02 9h
	 * k5  scan.PDF      PDF   998.-   04-01       4000  letters    (no row)  Aaron Zed    (null)             [board@example.com] [04-30]
	 * k6  README        null  -.-     2025-12-31  1     (blank)    c         (blank)      [bob@example.com]  (no row)           (no row)
	 * </pre>
	 *
	 * Abby is Zoe Abe and Zara is Aaron Zed, so their names sort the other way
	 * from their usernames; mlee is a username kept with no user. Only k2, k3
	 * and k4 are emails, by their type, so the email fields in brackets, on
	 * the others, count as none. All are in Columns, in matter 998.1's
	 * Documents, whatever their stamps say.
	 */
	private void columnsLayout() throws Exception {
		User abby = fx.user("abby");
		User zara = fx.user("zara");
		JdbcTemplate jdbc = jdbc();
		jdbc.update("update ld_user set ld_firstname = 'Zoe', ld_name = 'Abe' where ld_id = ?", abby.getId());
		jdbc.update("update ld_user set ld_firstname = 'Aaron', ld_name = 'Zed' where ld_id = ?", zara.getId());
		columns = fx.folder(documents, "Columns");
		k1 = fx.upload(columns, "minutes.docx", "1", admin).getId();
		awaitAsyncWork();
		List<Long> copies = bulk(k1, columns, List.of("letter.msg", "mail.eml", "notes.EML", "scan.PDF", "README"));
		k2 = copies.get(0);
		k3 = copies.get(1);
		k4 = copies.get(2);
		k5 = copies.get(3);
		k6 = copies.get(4);

		file(k1, "docx", 300L, LocalDateTime.of(2026, 3, 1, 10, 0));
		file(k2, "msg", 20L, LocalDateTime.of(2026, 1, 1, 0, 0));
		file(k3, "eml", 300L, LocalDateTime.of(2026, 3, 1, 10, 0));
		file(k4, "EML", null, LocalDateTime.of(2026, 2, 1, 0, 0));
		file(k5, "PDF", 4000L, LocalDateTime.of(2026, 4, 1, 0, 0));
		file(k6, null, 1L, LocalDateTime.of(2025, 12, 31, 0, 0));

		stamp(k1, "998", "10");
		stamp(k2, "998", "9");
		stamp(k3, "998", "1");
		stamp(k4, "998", "1");
		stamp(k5, "998", null);
		stamp(k6, null, null);

		text(k1, HealdanConstants.ATTR_DOCCLASS, "Letters");
		text(k2, HealdanConstants.ATTR_DOCCLASS, "contracts");
		text(k3, HealdanConstants.ATTR_DOCCLASS, "Advice");
		noAttribute(k4, HealdanConstants.ATTR_DOCCLASS);
		text(k5, HealdanConstants.ATTR_DOCCLASS, "letters");
		text(k6, HealdanConstants.ATTR_DOCCLASS, "");

		text(k1, HealdanConstants.ATTR_DOCSUBCLASS, "b");
		text(k2, HealdanConstants.ATTR_DOCSUBCLASS, null);
		text(k3, HealdanConstants.ATTR_DOCSUBCLASS, "A");
		text(k4, HealdanConstants.ATTR_DOCSUBCLASS, "a");
		noAttribute(k5, HealdanConstants.ATTR_DOCSUBCLASS);
		text(k6, HealdanConstants.ATTR_DOCSUBCLASS, "c");

		attribute(k1, HealdanConstants.ATTR_TYPIST, Attribute.Type.USER, abby.getUsername(), abby.getId());
		attribute(k2, HealdanConstants.ATTR_TYPIST, Attribute.Type.USER, zara.getUsername(), zara.getId());
		attribute(k3, HealdanConstants.ATTR_TYPIST, Attribute.Type.USER, "mlee", null);
		attribute(k4, HealdanConstants.ATTR_TYPIST, Attribute.Type.USER, null, null);
		attribute(k5, HealdanConstants.ATTR_TYPIST, Attribute.Type.USER, zara.getUsername(), zara.getId());
		attribute(k6, HealdanConstants.ATTR_TYPIST, Attribute.Type.USER, "", null);

		text(k1, HealdanConstants.ATTR_EMAILFROM, "Zara <zara@example.com>");
		text(k2, HealdanConstants.ATTR_EMAILFROM, "adam@example.com");
		text(k3, HealdanConstants.ATTR_EMAILFROM, "Adam@example.com");
		text(k4, HealdanConstants.ATTR_EMAILFROM, "Zed <zed@example.com>");
		text(k5, HealdanConstants.ATTR_EMAILFROM, null);
		text(k6, HealdanConstants.ATTR_EMAILFROM, "bob@example.com");

		text(k1, HealdanConstants.ATTR_EMAILTO, "team@example.com");
		// Blank as a row reads it (StringUtils.isBlank): a space, a tab and a newline, where btrim alone takes off spaces
		text(k2, HealdanConstants.ATTR_EMAILTO, " \t\n");
		text(k3, HealdanConstants.ATTR_EMAILTO, "Board@example.com");
		text(k4, HealdanConstants.ATTR_EMAILTO, "alice@example.com");
		text(k5, HealdanConstants.ATTR_EMAILTO, "board@example.com");
		noAttribute(k6, HealdanConstants.ATTR_EMAILTO);

		sent(k1, LocalDateTime.of(2026, 5, 2, 9, 0));
		sent(k2, LocalDateTime.of(2026, 5, 1, 0, 0));
		sent(k3, null);
		sent(k4, LocalDateTime.of(2026, 5, 2, 9, 0));
		sent(k5, LocalDateTime.of(2026, 4, 30, 0, 0));
		noAttribute(k6, HealdanConstants.ATTR_EMAILSENT);
		evict();
	}

	/**
	 * Fills a new folder with five documents of the Class Invoice, in id order, and adds the custom property they sort
	 * by, which applies to every Class. Their titles run the other way from their ids.
	 *
	 * @return the property's column
	 */
	private PropertyColumn propertyLayout(PropertyKind kind) throws Exception {
		properties = fx.folder(documents, "By " + kind);
		p1 = fx.upload(properties, "e.docx", "1", admin).getId();
		awaitAsyncWork();
		text(p1, HealdanConstants.ATTR_DOCCLASS, "Invoice");
		List<Long> copies = bulk(p1, properties, List.of("d.docx", "c.docx", "b.docx", "a.docx"));
		p2 = copies.get(0);
		p3 = copies.get(1);
		p4 = copies.get(2);
		p5 = copies.get(3);
		String name = CustomProperties.get().add("By " + kind, kind, kind == PropertyKind.LIST ? List.of("b", "C") : null,
				null, admin).name();
		return PropertyScope.get().columnsFor("Invoice").stream().filter(c -> c.name().equals(name)).findFirst()
				.orElseThrow();
	}

	/** Sets the value of a property kept in a column {@link #attribute} doesn't write */
	private void value(long docId, PropertyColumn property, String column, Object value) {
		attribute(docId, property.name(), property.type(), null, null);
		jdbc().update("update ld_document_ext set %s = ? where ld_docid = ? and ld_name = ?".formatted(column), value,
				docId, property.name());
	}

	private static List<Long> byProperty(Folder folder, User user, PropertyColumn property, boolean descending)
			throws Exception {
		return FolderListing.get().page(folder, user, all().sortedBy(property, descending)).docIds();
	}

	private void assertOrder(PropertyColumn property, List<Long> ascending, List<Long> descending) throws Exception {
		assertEquals("ascending", ascending, byProperty(properties, bob, property, false));
		assertEquals("descending", descending, byProperty(properties, bob, property, true));
	}

	/** Sets a document's type, size and date filed */
	private void file(long docId, String type, Long size, LocalDateTime filed) {
		jdbc().update("update ld_document set ld_type = ?, ld_filesize = ?, ld_creation = ? where ld_id = ?", type,
				size, Timestamp.valueOf(filed), docId);
	}

	/** Sets a document's Client and Matter properties: the client's number and the matter's own */
	private void stamp(long docId, String client, String matter) {
		text(docId, HealdanConstants.ATTR_CLIENT, client);
		text(docId, HealdanConstants.ATTR_MATTER, matter);
	}

	private void text(long docId, String name, String value) {
		attribute(docId, name, Attribute.Type.STRING, value, null);
	}

	private void sent(long docId, LocalDateTime sent) {
		attribute(docId, HealdanConstants.ATTR_EMAILSENT, Attribute.Type.DATE, null, null);
		jdbc().update("update ld_document_ext set ld_datevalue = ? where ld_docid = ? and ld_name = ?",
				sent == null ? null : Timestamp.valueOf(sent), docId, HealdanConstants.ATTR_EMAILSENT);
	}

	private void noAttribute(long docId, String name) {
		jdbc().update("delete from ld_document_ext where ld_docid = ? and ld_name = ?", docId, name);
	}

	@After
	@Override
	public void tearDown() throws IOException {
		try {
			awaitAsyncWork();
		} catch (Exception ex) {
			// The database goes anyway
		}
		super.tearDown();
	}

	/**
	 * Replaces the document's ACL with one row. A row that grants nothing,
	 * which a save refuses, is written with JDBC instead, so it's added to the
	 * rows the document has: give it to a document with none.
	 */
	private void own(long docId, Group group, Permission... permissions) throws Exception {
		if (permissions.length == 0) {
			// A save of the document's permissions refuses a row that grants nothing
			fx.documentRow(docId, group.getId());
			return;
		}
		Document current = DocumentDAO.get().findById(docId, true);
		current.getAccessControlList().clear();
		DocumentAccessControlEntry ace = new DocumentAccessControlEntry(group.getId());
		ace.grantPermissions(EnumSet.copyOf(List.of(permissions)));
		current.addAccessControlEntry(ace);
		DocumentHistory history = fx.documentHistory(admin);
		history.setEvent(DocumentEvent.PERMISSION);
		DocumentDAO.get().store(current, history);
	}

	/**
	 * Copies a document as a new one with JDBC: its row, its properties and
	 * its ACL, with a new id and doc #, the name and the type given, in the
	 * folder given
	 *
	 * @return the copy's id
	 */
	private long copy(long templateId, Folder folder, String fileName) {
		return bulk(templateId, folder, List.of(fileName)).get(0);
	}

	/**
	 * Copies a document many times; see {@link #copy}
	 *
	 * @return the copies' ids, in the order of the names
	 */
	private List<Long> bulk(long templateId, Folder folder, List<String> fileNames) {
		JdbcTemplate jdbc = jdbc();
		long first = nextId;
		nextId += fileNames.size();
		List<Long> ids = new ArrayList<>();
		List<Object[]> documentRows = new ArrayList<>();
		Map<String, List<Object[]>> childRows = new LinkedHashMap<>();
		Map<String, List<String>> childColumns = new LinkedHashMap<>();
		Map<String, Object> row = jdbc.queryForMap("select * from ld_document where ld_id = ?", templateId);
		List<String> columns = new ArrayList<>(row.keySet());
		for (String table : new String[] { "ld_document_ext", "ld_document_acl" }) {
			List<Map<String, Object>> rows = jdbc.queryForList("select * from " + table + " where ld_docid = ?",
					templateId);
			childRows.put(table, new ArrayList<>());
			childColumns.put(table, rows.isEmpty() ? List.of() : new ArrayList<>(rows.get(0).keySet()));
			for (int i = 0; i < fileNames.size(); i++) {
				long id = first + i;
				for (Map<String, Object> child : rows)
					childRows.get(table).add(childColumns.get(table).stream()
							.map(col -> "LD_DOCID".equalsIgnoreCase(col) ? (Object) id : child.get(col)).toArray());
			}
		}
		for (int i = 0; i < fileNames.size(); i++) {
			String name = fileNames.get(i);
			long id = first + i;
			ids.add(id);
			Map<String, Object> copy = new LinkedHashMap<>();
			for (String col : columns)
				copy.put(col.toUpperCase(), row.get(col));
			copy.put("LD_ID", id);
			copy.put("LD_CUSTOMID", Long.toString(5_000_000L + id));
			copy.put("LD_FILENAME", name);
			copy.put("LD_TYPE", name.contains(".") ? name.substring(name.lastIndexOf('.') + 1).toLowerCase() : "");
			copy.put("LD_FOLDERID", folder.getId());
			documentRows.add(columns.stream().map(col -> copy.get(col.toUpperCase())).toArray());
		}
		jdbc.batchUpdate(insert("ld_document", columns), documentRows);
		for (String table : childRows.keySet())
			if (!childRows.get(table).isEmpty())
				jdbc.batchUpdate(insert(table, childColumns.get(table)), childRows.get(table));
		return ids;
	}

	private static String insert(String table, List<String> columns) {
		return "insert into %s (%s) values (%s)".formatted(table, String.join(", ", columns),
				String.join(", ", columns.stream().map(col -> "?").toList()));
	}

	/** Sets what Sorted's documents sort and filter by */
	private void set(long docId, String docNumber, String version, User author, String docClass,
			LocalDateTime edited) {
		JdbcTemplate jdbc = jdbc();
		jdbc.update("update ld_document set ld_customid = ?, ld_version = ?, ld_fileversion = ?, ld_lastmodified = ?, ld_date = ? where ld_id = ?",
				docNumber, version, version, Timestamp.valueOf(edited), Timestamp.valueOf(edited), docId);
		attribute(docId, HealdanConstants.ATTR_AUTHOR, Attribute.Type.USER,
				author == null ? null : author.getUsername(), author == null ? null : author.getId());
		attribute(docId, HealdanConstants.ATTR_DOCCLASS, Attribute.Type.STRING, docClass, null);
	}

	private void attribute(long docId, String name, Attribute.Type type, String stringValue, Long intValue) {
		JdbcTemplate jdbc = jdbc();
		if (jdbc.update("update ld_document_ext set ld_stringvalue = ?, ld_intvalue = ? where ld_docid = ? and ld_name = ?",
				stringValue, intValue, docId, name) == 0)
			jdbc.update("""
					insert into ld_document_ext (ld_docid, ld_name, ld_mandatory, ld_type, ld_editor, ld_position,
					                             ld_hidden, ld_readonly, ld_multiple, ld_stringvalue, ld_intvalue)
					values (?, ?, 0, ?, 0, 0, 0, 0, 0, ?, ?)
					""", docId, name, type.ordinal(), stringValue, intValue);
	}

	private void evict() {
		Set<Long> ids = new HashSet<>(jdbc().queryForList("select ld_id from ld_document", Long.class));
		Context.get(CacheEvictor.class).evictDocuments(ids);
	}

	private static JdbcTemplate jdbc() {
		return new JdbcTemplate(Context.get(DataSource.class));
	}

	private static ListingQuery query(Sort sort, boolean descending) {
		return ListingQuery.of(sort, descending, 0, 100);
	}

	private static ListingQuery all() {
		return query(Sort.TITLE, false);
	}

	private static Set<Long> set(long... ids) {
		Set<Long> set = new HashSet<>();
		for (long id : ids)
			set.add(id);
		return set;
	}

	private static List<Long> list(long... ids) {
		List<Long> list = new ArrayList<>();
		for (long id : ids)
			list.add(id);
		return list;
	}

	/** What the batched read check of today's listing shows, with a numeric doc # */
	private static Set<Long> expected(Folder folder, User user) throws Exception {
		List<Document> all = DocumentDAO.get().findByFolder(folder.getId(), null);
		return AccessChecks.readableDocuments(folder, all, user).stream()
				.filter(doc -> doc.getCustomId() != null && doc.getCustomId().matches("[0-9]{1,18}"))
				.map(Document::getId).collect(Collectors.toSet());
	}

	@Test
	public void testRule() throws Exception {
		ruleLayout();

		ListedPage page = FolderListing.get().page(open, alice, all());
		assertEquals(set(a, b, d, h), new HashSet<>(page.docIds()));
		assertEquals(4, page.total());

		// A folder Alice can't read shows only what her own grants open
		ListedPage shut = FolderListing.get().page(closed, alice, all());
		assertEquals(list(closedGranted), shut.docIds());
		assertEquals(1, shut.total());
		ListedPage nothing = FolderListing.get().page(closed, bob, all());
		assertTrue(nothing.docIds().isEmpty());
		assertEquals(0, nothing.total());

		// The publisher sees the unpublished one; the admin that and C
		assertTrue(FolderListing.get().page(open, carol, all()).docIds().contains(e));
		assertEquals(set(a, b, c, d, e, h), new HashSet<>(FolderListing.get().page(open, admin, all()).docIds()));
		assertEquals(set(closedPlain, closedGranted, closedNoRead, closedEmpty),
				new HashSet<>(FolderListing.get().page(closed, admin, all()).docIds()));
		assertTrue(FolderListing.get().page(open, outsider, all()).docIds().isEmpty());

		// Exactly what the read check of today's listing shows, for everyone
		for (User user : List.of(admin, alice, bob, carol, outsider))
			for (Folder folder : List.of(open, closed)) {
				ListedPage listed = FolderListing.get().page(folder, user, all());
				String where = user.getUsername() + " in " + folder.getName();
				assertEquals(where, expected(folder, user), new HashSet<>(listed.docIds()));
				assertEquals(where, listed.docIds().size(), listed.total());
			}

		// A filter never opens what the read check closes
		ListedPage pdfs = FolderListing.get().page(open, alice, all().withKinds(Set.of("pdf")));
		assertEquals(set(a, b), new HashSet<>(pdfs.docIds()));
		assertEquals(set(closedGranted),
				new HashSet<>(FolderListing.get().page(closed, alice, all().withKinds(Set.of("pdf"))).docIds()));
	}

	/**
	 * A document published since a minute ago is listed for someone who doesn't
	 * see unpublished documents, and one published from a minute from now
	 * isn't. Hibernate writes the start of publishing, and the listing compares
	 * it with now through JDBC, so the two must store dates in the same zone, as
	 * they do in production: the first document goes missing when Hibernate's
	 * zone is ahead of the JVM's, and the second shows when it's behind. When
	 * the test context had Hibernate in Rome's zone and the JVM in UTC, a
	 * document whose start LogicalDOC had set to midnight, as it does for every
	 * new one, was unlisted until one in the morning (CI on 15 November 2026).
	 */
	@Test
	public void testListsADocumentPublishedAMinuteAgoAndNotOneInAMinute() throws Exception {
		Folder fresh = fx.folder(documents, "Fresh");
		long doc = fx.upload(fresh, "fresh.pdf", "fresh", admin).getId();
		long due = fx.upload(fresh, "due.pdf", "due", admin).getId();
		awaitAsyncWork();
		long now = System.currentTimeMillis();
		// The dates are stored as wall-clock times, which repeat when the clocks go back
		ZoneOffsetTransition change = ZONE.getRules().nextTransition(Instant.ofEpochMilli(now - 120_000L));
		assumeTrue("The clocks change within two minutes",
				change == null || change.getInstant().toEpochMilli() > now + 120_000L);
		// Through Hibernate, as a store writes it, but past the store's truncation to the day
		String start = "set startPublishing = :start where id = :id";
		assertEquals(1, DocumentDAO.get().bulkUpdate(start, Map.of("start", new Date(now - 60_000L), "id", doc)));
		assertEquals(1, DocumentDAO.get().bulkUpdate(start, Map.of("start", new Date(now + 60_000L), "id", due)));
		evict();

		assertEquals(list(doc), FolderListing.get().page(fresh, alice, all()).docIds());
	}

	@Test
	public void testFacetsCountOnlyWhatCanBeRead() throws Exception {
		ruleLayout();
		Facets facets = FolderListing.get().facets(open, alice, all(), Set.of("type", "author"));

		// A and B are PDFs, D and H Word: C, E, F and the G's are PDFs too, and never counted
		assertEquals(Map.of("pdf", 2L, "word", 2L), facets.counts().get("type"));
		assertEquals(Map.of("admin", 4L), facets.counts().get("author"));
		assertEquals(Set.of("type", "author"), facets.counts().keySet());

		assertEquals(Map.of("pdf", 1L),
				FolderListing.get().facets(closed, alice, all(), Set.of("type")).counts().get("type"));
		assertEquals(Map.of(), FolderListing.get().facets(closed, bob, all(), Set.of("type")).counts().get("type"));
		// Carol, a publisher, reads the folder: A, B, C and E, D and H
		assertEquals(Map.of("pdf", 4L, "word", 2L),
				FolderListing.get().facets(open, carol, all(), Set.of("type")).counts().get("type"));
	}

	@Test
	public void testSorting() throws Exception {
		sortedLayout();
		Map<Sort, List<Long>> ascending = new LinkedHashMap<>();
		// alpha.pdf and Alpha.pdf tie, so the older id comes first
		ascending.put(Sort.TITLE, list(s2, s3, s1, s5, s4));
		// Numerically, not as text, where 80000010 would come before 8000009
		ascending.put(Sort.DOC_NUMBER, list(s3, s1, s4, s2, s5));
		// 1.0, 2.0, 2.9, 2.10, 10.0
		ascending.put(Sort.VERSION, list(s3, s5, s4, s1, s2));
		// Aaron Zed, then Zoe Abe, by name, not username; no author last
		ascending.put(Sort.AUTHOR, list(s2, s4, s1, s5, s3));
		ascending.put(Sort.EDITED, list(s5, s4, s3, s2, s1));

		Map<Sort, List<Long>> descending = new LinkedHashMap<>();
		descending.put(Sort.TITLE, list(s4, s5, s1, s3, s2));
		descending.put(Sort.DOC_NUMBER, list(s5, s2, s4, s1, s3));
		descending.put(Sort.VERSION, list(s2, s1, s4, s5, s3));
		// No author stays last either way
		descending.put(Sort.AUTHOR, list(s5, s1, s4, s2, s3));
		descending.put(Sort.EDITED, list(s1, s2, s3, s4, s5));

		// The columns' new sorts have a test of their own
		for (Sort sort : ascending.keySet()) {
			assertEquals(sort + " ascending", ascending.get(sort),
					FolderListing.get().page(sorted, bob, query(sort, false)).docIds());
			assertEquals(sort + " descending", descending.get(sort),
					FolderListing.get().page(sorted, bob, query(sort, true)).docIds());
		}

		// No sort is by title
		assertEquals(ascending.get(Sort.TITLE),
				FolderListing.get().page(sorted, bob, ListingQuery.of(null, false, 0, 100)).docIds());
		// Pages of one follow the same order
		List<Long> paged = new ArrayList<>();
		for (int offset = 0; offset < 5; offset++)
			paged.addAll(FolderListing.get().page(sorted, bob, ListingQuery.of(Sort.VERSION, false, offset, 1))
					.docIds());
		assertEquals(ascending.get(Sort.VERSION), paged);
	}

	/**
	 * Each column's sort (list columns spec section 4.7) on Columns, both
	 * ways: a document with no value last either way, ties by id in the sort's
	 * direction, and the same order for a search's window of the same
	 * documents. See {@link #columnsLayout()} for the values.
	 */
	@Test
	public void testEachNewSort() throws Exception {
		columnsLayout();
		Map<Sort, List<List<Long>>> orders = new LinkedHashMap<>();
		// The client's number, then the matter's: 998.1 (k3 and k4 tie), 998.9, 998.10; no matter, then no client
		orders.put(Sort.MATTER, List.of(list(k3, k4, k2, k1, k5, k6), list(k1, k2, k4, k3, k5, k6)));
		// Every stamp is client 998, Healdan, but k6's
		orders.put(Sort.CLIENT, List.of(list(k1, k2, k3, k4, k5, k6), list(k5, k4, k3, k2, k1, k6)));
		// One folder, so by matter
		orders.put(Sort.LOCATION, List.of(list(k3, k4, k2, k1, k5, k6), list(k1, k2, k4, k3, k5, k6)));
		orders.put(Sort.FILED, List.of(list(k6, k2, k4, k1, k3, k5), list(k5, k3, k1, k4, k2, k6)));
		orders.put(Sort.SIZE, List.of(list(k6, k2, k1, k3, k5, k4), list(k5, k3, k1, k2, k6, k4)));
		// Email, Other, PDF, Word: the File Type names A to Z; then the extension, ignoring case (eml, EML, msg)
		orders.put(Sort.TYPE, List.of(list(k3, k4, k2, k6, k5, k1), list(k1, k5, k6, k2, k4, k3)));
		// Ignoring case, so Letters and letters tie; no row and a blank last
		orders.put(Sort.CLASS, List.of(list(k3, k2, k1, k5, k4, k6), list(k5, k1, k2, k3, k6, k4)));
		orders.put(Sort.SUBCLASS, List.of(list(k3, k4, k1, k6, k2, k5), list(k6, k1, k4, k3, k5, k2)));
		// Aaron Zed, mlee, Zoe Abe: by name, not username, as Author sorts; a blank kept username is no one
		orders.put(Sort.TYPIST, List.of(list(k2, k5, k3, k1, k4, k6), list(k1, k3, k5, k2, k6, k4)));
		// The emails alone, k2 to k4: what k1, k5 and k6 hold, which their rows leave blank, sorts as none
		orders.put(Sort.FROM, List.of(list(k2, k3, k4, k1, k5, k6), list(k4, k3, k2, k6, k5, k1)));
		orders.put(Sort.TO, List.of(list(k4, k3, k1, k2, k5, k6), list(k3, k4, k6, k5, k2, k1)));
		orders.put(Sort.SENT, List.of(list(k2, k4, k1, k3, k5, k6), list(k4, k2, k6, k5, k3, k1)));
		// Every sort the columns added
		assertEquals(EnumSet.complementOf(EnumSet.of(Sort.TITLE, Sort.DOC_NUMBER, Sort.VERSION, Sort.AUTHOR,
				Sort.EDITED)), EnumSet.copyOf(orders.keySet()));

		List<Long> ids = list(k1, k2, k3, k4, k5, k6);
		for (Map.Entry<Sort, List<List<Long>>> sort : orders.entrySet())
			for (boolean descending : new boolean[] { false, true }) {
				String what = sort.getKey() + (descending ? " descending" : " ascending");
				List<Long> expected = sort.getValue().get(descending ? 1 : 0);
				assertEquals(what, expected,
						FolderListing.get().page(columns, bob, query(sort.getKey(), descending)).docIds());
				assertEquals(what + ", a search's window", expected, FolderListing.get()
						.sortedPage(ids, new FolderReads(bob), query(sort.getKey(), descending)).docIds());
			}
	}

	@Test
	public void testSortByATextProperty() throws Exception {
		for (PropertyKind kind : List.of(PropertyKind.TEXT, PropertyKind.LIST)) {
			PropertyColumn property = propertyLayout(kind);
			text(p1, property.name(), "b");
			// Blank, and no row: none, last each way, by id in the sort's direction
			text(p2, property.name(), " \t");
			text(p3, property.name(), "C");
			text(p5, property.name(), "a");
			assertOrder(property, list(p5, p1, p3, p2, p4), list(p3, p1, p5, p4, p2));

			// Pages of one follow the same order, with the total
			List<Long> paged = new ArrayList<>();
			for (int offset = 0; offset < 5; offset++) {
				ListedPage page = FolderListing.get().page(properties, bob,
						all().sortedBy(property, false).page(offset, 1));
				assertEquals(5, page.total());
				paged.addAll(page.docIds());
			}
			assertEquals(list(p5, p1, p3, p2, p4), paged);
			// A filter by Class joins the same row the sort's condition reads
			PropertyScope.get().set(property.name(), List.of("Invoice"));
			assertEquals(list(p5, p1, p3, p2, p4), FolderListing.get()
					.page(properties, bob, all().withClasses(Set.of("Invoice")).sortedBy(property, false)).docIds());
		}
	}

	@Test
	public void testSortByANumberProperty() throws Exception {
		PropertyColumn property = propertyLayout(PropertyKind.NUMBER);
		value(p1, property, "ld_doublevalue", 10d);
		value(p2, property, "ld_doublevalue", 2d);
		value(p3, property, "ld_doublevalue", null);
		value(p4, property, "ld_doublevalue", 2.5);
		value(p5, property, "ld_doublevalue", -1d);
		assertOrder(property, list(p5, p2, p4, p1, p3), list(p1, p4, p2, p5, p3));

		// One LogicalDOC's editor made keeps an integer
		PropertyColumn whole = new PropertyColumn(property.id(), property.name(), property.label(),
				Attribute.Type.INTEGER, false);
		long[] numbers = { 10, 2, 3, 1, 20 };
		long[] docs = { p1, p2, p3, p4, p5 };
		for (int i = 0; i < docs.length; i++)
			value(docs[i], whole, "ld_intvalue", numbers[i]);
		assertOrder(whole, list(p4, p2, p3, p1, p5), list(p5, p1, p3, p2, p4));
	}

	@Test
	public void testSortByADateProperty() throws Exception {
		PropertyColumn property = propertyLayout(PropertyKind.DATE);
		value(p1, property, "ld_datevalue", Timestamp.valueOf(LocalDateTime.of(2026, 3, 1, 10, 0)));
		value(p3, property, "ld_datevalue", Timestamp.valueOf(LocalDateTime.of(2025, 12, 31, 0, 0)));
		value(p4, property, "ld_datevalue", null);
		value(p5, property, "ld_datevalue", Timestamp.valueOf(LocalDateTime.of(2026, 3, 1, 9, 0)));
		assertOrder(property, list(p3, p5, p1, p2, p4), list(p1, p5, p3, p4, p2));
	}

	@Test
	public void testSortByAYesNoProperty() throws Exception {
		PropertyColumn property = propertyLayout(PropertyKind.YES_NO);
		value(p1, property, "ld_intvalue", 1L);
		value(p2, property, "ld_intvalue", null);
		value(p3, property, "ld_intvalue", 0L);
		value(p4, property, "ld_intvalue", 1L);
		// No, then Yes; none, with a row or without, last each way
		assertOrder(property, list(p3, p1, p4, p2, p5), list(p4, p1, p3, p5, p2));
	}

	@Test
	public void testSortByAPersonProperty() throws Exception {
		PropertyColumn property = propertyLayout(PropertyKind.PERSON);
		User abby = fx.user("abby");
		User zara = fx.user("zara");
		User gone = fx.user("mlee");
		jdbc().update("update ld_user set ld_firstname = 'Zoe', ld_name = 'Abe' where ld_id = ?", abby.getId());
		jdbc().update("update ld_user set ld_firstname = 'Aaron', ld_name = 'Zed' where ld_id = ?", zara.getId());
		jdbc().update("update ld_user set ld_firstname = 'Aaa', ld_deleted = 1 where ld_id = ?", gone.getId());
		attribute(p1, property.name(), Attribute.Type.USER, "abby", abby.getId());
		attribute(p2, property.name(), Attribute.Type.USER, "zara", zara.getId());
		// An account that's gone goes by the username kept
		attribute(p3, property.name(), Attribute.Type.USER, "mlee", gone.getId());
		attribute(p4, property.name(), Attribute.Type.USER, null, null);
		// Aaron Zed, mlee, Zoe Abe: by name, not username
		assertOrder(property, list(p2, p3, p1, p4, p5), list(p1, p3, p2, p5, p4));
	}

	@Test
	public void testAHiddenValueSortsAsEmpty() throws Exception {
		for (PropertyKind kind : List.of(PropertyKind.NUMBER, PropertyKind.PERSON)) {
			PropertyColumn property = propertyLayout(kind);
			User ann = kind == PropertyKind.PERSON ? fx.user("ann") : null;
			long[] docs = { p1, p2, p3, p4, p5 };
			for (int i = 0; i < docs.length; i++)
				if (ann == null)
					value(docs[i], property, "ld_doublevalue", 5d - i);
				else
					// p2's is an account; the others' usernames have none
					attribute(docs[i], property.name(), Attribute.Type.USER, i == 1 ? "ann" : "u" + (5 - i),
							i == 1 ? ann.getId() : null);
			PropertyScope.get().set(property.name(), List.of("Invoice"));
			// p2 and p5 aren't Invoices, a word compared exactly
			text(p2, HealdanConstants.ATTR_DOCCLASS, "Letters");
			text(p5, HealdanConstants.ATTR_DOCCLASS, "invoice");
			assertOrder(property, list(p4, p3, p1, p2, p5), list(p1, p3, p4, p5, p2));

			// No Class: every value is hidden
			PropertyScope.get().set(property.name(), List.of());
			assertOrder(property, list(p1, p2, p3, p4, p5), list(p5, p4, p3, p2, p1));
		}
	}

	@Test
	public void testABlankClassInTheSortCountsAsTheDefault() throws Exception {
		PropertyColumn property = propertyLayout(PropertyKind.TEXT);
		PropertyScope.get().set(property.name(), List.of("Invoice"));
		text(p1, property.name(), "e");
		text(p2, property.name(), "d");
		text(p3, property.name(), "c");
		text(p4, property.name(), "b");
		text(p5, property.name(), "a");
		text(p2, HealdanConstants.ATTR_DOCCLASS, null);
		text(p3, HealdanConstants.ATTR_DOCCLASS, " \t\n");
		noAttribute(p4, HealdanConstants.ATTR_DOCCLASS);
		text(p5, HealdanConstants.ATTR_DOCCLASS, "Letters");

		HealdanSettings.get().set(HealdanSettings.CLASS_DEFAULT, "Invoice");
		assertOrder(property, list(p4, p3, p2, p1, p5), list(p1, p2, p3, p4, p5));
		HealdanSettings.get().set(HealdanSettings.CLASS_DEFAULT, "Letters");
		assertOrder(property, list(p1, p2, p3, p4, p5), list(p1, p5, p4, p3, p2));
	}

	@Test
	public void testAnAwkwardClassWordInTheSort() throws Exception {
		PropertyColumn property = propertyLayout(PropertyKind.TEXT);
		String awkward = "Rock & 'Roll', :2? \uD83D\uDCC1";
		PropertyScope.get().set(property.name(), List.of("Other Class", awkward));
		text(p1, property.name(), "c");
		text(p2, property.name(), "b");
		text(p3, property.name(), "a");
		text(p1, HealdanConstants.ATTR_DOCCLASS, awkward);
		text(p2, HealdanConstants.ATTR_DOCCLASS, "Other Class");
		// p3, p4 and p5 are Invoices
		assertOrder(property, list(p2, p1, p3, p4, p5), list(p1, p2, p5, p4, p3));
	}

	/** The API lists the subfolders first; the sort orders the folder's own documents alone */
	@Test
	public void testFoldersStayWhereTheListKeepsThem() throws Exception {
		PropertyColumn property = propertyLayout(PropertyKind.TEXT);
		text(p5, property.name(), "b");
		long below = copy(p5, fx.folder(properties, "A subfolder"), "below.docx");
		text(below, property.name(), "a");

		for (boolean descending : new boolean[] { false, true }) {
			ListedPage page = FolderListing.get().page(properties, bob, all().sortedBy(property, descending));
			assertEquals(descending ? list(p5, p4, p3, p2, p1) : list(p5, p1, p2, p3, p4), page.docIds());
			assertEquals(5, page.total());
		}
	}

	/** A search folder's rows keep the order given, whatever property is asked */
	@Test
	public void testAListOfIdsIgnoresTheProperty() throws Exception {
		PropertyColumn property = propertyLayout(PropertyKind.TEXT);
		text(p1, property.name(), "b");
		text(p2, property.name(), "a");
		assertEquals(list(p3, p1, p2),
				FolderListing.get().page(list(p3, p1, p2), all().sortedBy(property, false)).docIds());
	}

	@Test
	public void testSortedPagesNeitherRepeatNorSkip() throws Exception {
		columnsLayout();
		for (boolean descending : new boolean[] { false, true }) {
			List<Long> whole = FolderListing.get().page(columns, bob, query(Sort.CLASS, descending)).docIds();
			assertEquals(6, whole.size());
			List<Long> paged = new ArrayList<>();
			List<Long> window = new ArrayList<>();
			for (int offset = 0; offset < 6; offset += 2) {
				ListingQuery page = ListingQuery.of(Sort.CLASS, descending, offset, 2);
				ListedPage listed = FolderListing.get().page(columns, bob, page);
				assertEquals(2, listed.docIds().size());
				paged.addAll(listed.docIds());
				window.addAll(FolderListing.get().sortedPage(whole, new FolderReads(bob), page).docIds());
			}
			assertEquals("descending " + descending, whole, paged);
			assertEquals("descending " + descending + ", a search's window", whole, window);
		}
	}

	/**
	 * File Type sorts by the File Type filter's names, A to Z (the app's
	 * {@code filters.type.*}), then by the extension, ignoring case; a type no
	 * kind names, or none, is Other
	 */
	@Test
	public void testTypeSortsByTheFileTypeNames() throws Exception {
		Folder kinds = fx.folder(documents, "Kinds");
		long word = fx.upload(kinds, "w.docx", "w", admin).getId();
		awaitAsyncWork();
		List<Long> copies = bulk(word, kinds,
				List.of("p.pptx", "i.png", "f.pdf", "t.txt", "o.odt", "x.xlsx", "e.msg", "n", "z.zip"));
		long powerpoint = copies.get(0), picture = copies.get(1), pdf = copies.get(2), text = copies.get(3),
				odt = copies.get(4), excel = copies.get(5), email = copies.get(6), none = copies.get(7),
				zip = copies.get(8);
		jdbc().update("update ld_document set ld_type = null where ld_id = ?", none);
		evict();

		assertEquals(list(email, excel, odt, text, zip, none, pdf, picture, powerpoint, word),
				FolderListing.get().page(kinds, bob, query(Sort.TYPE, false)).docIds());
		assertEquals(list(word, powerpoint, picture, pdf, zip, text, none, odt, excel, email),
				FolderListing.get().page(kinds, bob, query(Sort.TYPE, true)).docIds());
		// The order names every kind once
		assertEquals(FileKinds.KINDS.size(), FileKinds.BY_NAME.size());
		assertEquals(Set.copyOf(FileKinds.KINDS), Set.copyOf(FileKinds.BY_NAME));
	}

	/** Each number as a number, not as text: 998.9 before 998.10, 99 before 998 before 1000 */
	@Test
	public void testMatterSortIsNumeric() throws Exception {
		Folder matters = fx.folder(documents, "Matters");
		long m1 = fx.upload(matters, "m1.pdf", "m", admin).getId();
		awaitAsyncWork();
		List<Long> copies = bulk(m1, matters, List.of("m2.pdf", "m3.pdf", "m4.pdf"));
		long m2 = copies.get(0), m3 = copies.get(1), m4 = copies.get(2);
		stamp(m1, "998", "10");
		stamp(m2, "998", "9");
		stamp(m3, "1000", "1");
		stamp(m4, "99", "20");
		evict();

		List<Long> ids = list(m1, m2, m3, m4);
		assertEquals(list(m4, m2, m1, m3), FolderListing.get().page(matters, bob, query(Sort.MATTER, false)).docIds());
		assertEquals(list(m3, m1, m2, m4), FolderListing.get().page(matters, bob, query(Sort.MATTER, true)).docIds());
		assertEquals(list(m4, m2, m1, m3),
				FolderListing.get().sortedPage(ids, new FolderReads(bob), query(Sort.MATTER, false)).docIds());
	}

	/**
	 * A stamp that isn't 1 to 18 digits is no number: it sorts last both ways,
	 * and never reaches the cast, which would fail
	 */
	@Test
	public void testMatterSortPutsANumberWithoutDigitsLast() throws Exception {
		Folder odd = fx.folder(documents, "Odd");
		long n1 = fx.upload(odd, "n1.pdf", "n", admin).getId();
		awaitAsyncWork();
		List<Long> copies = bulk(n1, odd, List.of("n2.pdf", "n3.pdf", "n4.pdf", "n5.pdf", "n6.pdf"));
		long n2 = copies.get(0), n3 = copies.get(1), n4 = copies.get(2), n5 = copies.get(3), n6 = copies.get(4);
		stamp(n1, "998", "1");
		stamp(n2, "998", "1a");
		stamp(n3, "x", "1");
		stamp(n4, "998", "1234567890123456789");
		stamp(n5, "998", "2");
		stamp(n6, "998", " 3");
		evict();

		assertEquals(list(n1, n5, n2, n4, n6, n3), FolderListing.get().page(odd, bob, query(Sort.MATTER, false)).docIds());
		assertEquals(list(n5, n1, n6, n4, n2, n3), FolderListing.get().page(odd, bob, query(Sort.MATTER, true)).docIds());
		// And Client, which joins the clients by the number
		assertEquals(list(n1, n2, n4, n5, n6, n3), FolderListing.get().page(odd, bob, query(Sort.CLIENT, false)).docIds());
	}

	/**
	 * By the client's name, ignoring case, not its number; a stamp no client
	 * that isn't deleted has, or that isn't a number, sorts last both ways
	 */
	@Test
	public void testClientSortsByName() throws Exception {
		fx.client(5, "Zeta");
		fx.client(1000, "acme");
		long bravo = fx.client(42, "Bravo").getId();
		jdbc().update("update hd_client set ld_deleted = 1 where ld_id = ?", bravo);
		Folder clients = fx.folder(documents, "Clients");
		long c1 = fx.upload(clients, "c1.pdf", "c", admin).getId();
		awaitAsyncWork();
		List<Long> copies = bulk(c1, clients, List.of("c2.pdf", "c3.pdf", "c4.pdf", "c5.pdf", "c6.pdf"));
		long c2 = copies.get(0), c3 = copies.get(1), c4 = copies.get(2), c5 = copies.get(3), c6 = copies.get(4);
		stamp(c1, "998", "1");
		stamp(c2, "5", "1");
		stamp(c3, "1000", "1");
		stamp(c4, "77", "1");
		stamp(c5, "42", "1");
		stamp(c6, "abc", "1");
		evict();

		List<Long> ids = list(c1, c2, c3, c4, c5, c6);
		// acme, Healdan, Zeta; no client 77, a deleted one and no number
		assertEquals(list(c3, c1, c2, c4, c5, c6), FolderListing.get().page(clients, bob, query(Sort.CLIENT, false)).docIds());
		assertEquals(list(c2, c1, c3, c6, c5, c4), FolderListing.get().page(clients, bob, query(Sort.CLIENT, true)).docIds());
		assertEquals(list(c2, c1, c3, c6, c5, c4),
				FolderListing.get().sortedPage(ids, new FolderReads(bob), query(Sort.CLIENT, true)).docIds());
	}

	/**
	 * Location, in a search's window across folders: the folder's name,
	 * ignoring case, then the matter
	 */
	@Test
	public void testLocationSortsByFolderThenMatter() throws Exception {
		Folder archive = fx.folder(documents, "archive");
		Folder briefs = fx.folder(documents, "Briefs");
		Folder letters = fx.folder(documents, "Letters");
		long x1 = fx.upload(letters, "x1.pdf", "x", admin).getId();
		awaitAsyncWork();
		long x2 = copy(x1, archive, "x2.pdf");
		long x3 = copy(x1, briefs, "x3.pdf");
		long x4 = copy(x1, archive, "x4.pdf");
		long x5 = copy(x1, briefs, "x5.pdf");
		stamp(x1, "998", "1");
		stamp(x2, "998", "5");
		stamp(x3, "998", "1");
		stamp(x4, "998", "3");
		stamp(x5, "998", null);
		evict();

		List<Long> ids = list(x1, x2, x3, x4, x5);
		assertEquals(list(x4, x2, x3, x5, x1),
				FolderListing.get().sortedPage(ids, new FolderReads(bob), query(Sort.LOCATION, false)).docIds());
		assertEquals(list(x1, x3, x5, x2, x4),
				FolderListing.get().sortedPage(ids, new FolderReads(bob), query(Sort.LOCATION, true)).docIds());
	}

	@Test
	public void testPaging() throws Exception {
		Folder bulk = fx.folder(documents, "Bulk");
		long template = fx.upload(bulk, "template.pdf", "t", admin).getId();
		awaitAsyncWork();
		String[] types = { "pdf", "docx", "xlsx", "eml", "odt" };
		List<String> names = new ArrayList<>();
		for (int i = 0; i < 1999; i++)
			names.add("doc-%04d.%s".formatted(i % 700, types[i % types.length]));
		List<Long> copies = bulk(template, bulk, names);
		// Many share a version and an edit date, so ties have to be broken
		List<Object[]> values = new ArrayList<>();
		for (int i = 0; i < copies.size(); i++)
			values.add(new Object[] { "%d.%d".formatted(1 + i % 3, i % 2),
					Timestamp.valueOf(LocalDateTime.of(2026, 5, 1, 0, 0).plusHours(i % 50)),
					Timestamp.valueOf(LocalDateTime.of(2026, 5, 1, 0, 0).plusHours(i % 50)), copies.get(i) });
		jdbc().batchUpdate("update ld_document set ld_fileversion = ?, ld_lastmodified = ?, ld_date = ? where ld_id = ?", values);
		Set<Long> all = new HashSet<>(copies);
		all.add(template);
		evict();

		CountingDataSource counting = new CountingDataSource(Context.get(DataSource.class));
		FolderListing listing = new FolderListing(counting.dataSource());
		for (Sort sort : Sort.values())
			for (boolean descending : new boolean[] { false, true }) {
				List<Long> seen = new ArrayList<>();
				for (int offset = 0; offset < 2000; offset += 100) {
					counting.reset();
					ListedPage page = listing.page(bulk, bob, ListingQuery.of(sort, descending, offset, 100));
					assertEquals(sort + " " + descending, 2000, page.total());
					assertEquals(100, page.docIds().size());
					seen.addAll(page.docIds());

					// The page's own rows, and a count: never the whole folder
					List<CountingDataSource.Query> queries = counting.queries();
					assertEquals(queries.toString(), 2, queries.size());
					assertTrue(queries.get(0).sql, queries.get(0).sql.endsWith("limit ? offset ?"));
					assertEquals(queries.get(0).sql, 100, queries.get(0).rows);
					assertTrue(queries.get(1).sql, queries.get(1).sql.startsWith("select count(*)"));
					assertEquals(1, queries.get(1).rows);
				}
				assertEquals(sort + " " + descending + " showed a document twice", 2000, new HashSet<>(seen).size());
				assertEquals(all, new HashSet<>(seen));
			}

		// The last page, short, says the total itself
		counting.reset();
		ListedPage last = listing.page(bulk, bob, ListingQuery.of(Sort.TITLE, false, 1950, 100));
		assertEquals(50, last.docIds().size());
		assertEquals(2000, last.total());
		assertEquals(1, counting.queries().size());
		// Past the end: nothing, and still the total
		ListedPage beyond = listing.page(bulk, bob, ListingQuery.of(Sort.TITLE, false, 2000, 100));
		assertTrue(beyond.docIds().isEmpty());
		assertEquals(2000, beyond.total());
		// A limit of 0 counts alone
		counting.reset();
		ListedPage counted = listing.page(bulk, bob, ListingQuery.of(Sort.TITLE, false, 0, 0));
		assertTrue(counted.docIds().isEmpty());
		assertEquals(2000, counted.total());
		assertEquals(1, counting.queries().size());
	}

	@Test
	public void testFilters() throws Exception {
		sortedLayout();
		assertEquals(set(s2, s3), filtered(all().withKinds(Set.of("pdf"))));
		assertEquals(set(s1, s2, s3), filtered(all().withKinds(Set.of("pdf", "word"))));
		assertEquals(set(s5), filtered(all().withKinds(Set.of("email"))));
		assertEquals(Set.of(), filtered(all().withKinds(Set.of("picture"))));

		assertEquals(set(s2, s4), filtered(all().withAuthors(Set.of("zed"))));
		assertEquals(set(s1, s2, s4, s5), filtered(all().withAuthors(Set.of("zed", "abe"))));
		assertEquals(set(s1, s2), filtered(all().withClasses(Set.of("Letters"))));
		assertEquals(set(s1, s2, s4), filtered(all().withClasses(Set.of("Letters", "Contracts"))));

		assertEquals(set(s1), filtered(all().withEdited(Edited.preset("today", CLOCK))));
		assertEquals(set(s1, s2), filtered(all().withEdited(Edited.preset("7d", CLOCK))));
		assertEquals(set(s1, s2, s3), filtered(all().withEdited(Edited.preset("30d", CLOCK))));
		assertEquals(set(s1, s2, s3, s4), filtered(all().withEdited(Edited.preset("year", CLOCK))));
		// Both ends count, the last day to its end
		assertEquals(set(s2, s3),
				filtered(all().withEdited(new Edited(LocalDate.of(2026, 6, 1), LocalDate.of(2026, 6, 12)))));
		assertEquals(set(s1, s2), filtered(all().withEdited(new Edited(LocalDate.of(2026, 6, 2), null))));
		assertEquals(set(s4, s5), filtered(all().withEdited(new Edited(null, LocalDate.of(2026, 5, 31)))));

		assertEquals(set(s1, s2, s3, s4, s5), filtered(all().withClients(Set.of("998"))));
		assertEquals(Set.of(), filtered(all().withClients(Set.of("999"))));
		assertEquals(set(s1, s2, s3, s4, s5), filtered(all().withMatters(Set.of("998.1"))));
		assertEquals(Set.of(), filtered(all().withMatters(Set.of("998.2"))));
		assertEquals(Set.of(), filtered(all().withMatters(Set.of("1"))));

		// Combined, every filter applies
		assertEquals(set(s2), filtered(all().withKinds(Set.of("pdf")).withEdited(Edited.preset("7d", CLOCK))));
		assertEquals(set(s2), filtered(all().withAuthors(Set.of("zed")).withClasses(Set.of("Letters"))));
		assertEquals(Set.of(),
				filtered(all().withKinds(Set.of("word")).withAuthors(Set.of("zed")).withClasses(Set.of("Letters"))));

		// The total follows the filters, and so do the pages
		ListingQuery pdfs = ListingQuery.of(Sort.DOC_NUMBER, true, 0, 1).withKinds(Set.of("pdf"));
		ListedPage first = FolderListing.get().page(sorted, bob, pdfs);
		assertEquals(2, first.total());
		assertEquals(list(s2), first.docIds());
		assertEquals(list(s3), FolderListing.get().page(sorted, bob, pdfs.page(1, 1)).docIds());
	}

	@Test
	public void testOtherKind() throws Exception {
		sortedLayout();
		long text = copy(s1, sorted, "notes.txt");
		long none = copy(s1, sorted, "README");
		evict();

		assertEquals(set(text, none), filtered(all().withKinds(Set.of("other"))));
		assertEquals(set(text, none, s5), filtered(all().withKinds(Set.of("other", "email"))));
		Facets facets = FolderListing.get().facets(sorted, bob, all(), Set.of("type"));
		assertEquals(Long.valueOf(2), facets.counts().get("type").get("other"));
	}

	private Set<Long> filtered(ListingQuery query) throws Exception {
		ListedPage page = FolderListing.get().page(sorted, bob, query);
		assertEquals(page.docIds().size(), page.total());
		return new HashSet<>(page.docIds());
	}

	@Test
	public void testEachFacetIgnoresItsOwnFilter() throws Exception {
		sortedLayout();
		Set<String> which = Set.of("type", "author", "class", "client", "matter");
		Facets none = FolderListing.get().facets(sorted, bob, all(), which);
		Map<String, Long> types = Map.of("word", 1L, "pdf", 2L, "excel", 1L, "email", 1L);
		assertEquals(types, none.counts().get("type"));
		assertEquals(Map.of("abe", 2L, "zed", 2L), none.counts().get("author"));
		// The two with no Class stored are the Default Class's
		assertEquals(Map.of("Letters", 2L, "Contracts", 1L, "Docs", 2L), none.counts().get("class"));
		assertEquals(Map.of("998", 5L), none.counts().get("client"));
		assertEquals(Map.of("998.1", 5L), none.counts().get("matter"));
		// In the order the filters show them, and most first
		assertEquals(List.of("type", "author", "class", "client", "matter"), List.copyOf(none.counts().keySet()));
		assertEquals(List.of("pdf", "email", "excel", "word"), List.copyOf(none.counts().get("type").keySet()));

		// Ticking Word leaves File Type as it was, and narrows the others
		Facets word = FolderListing.get().facets(sorted, bob, all().withKinds(Set.of("word")), which);
		assertEquals(types, word.counts().get("type"));
		assertEquals(Map.of("abe", 1L), word.counts().get("author"));
		assertEquals(Map.of("Letters", 1L), word.counts().get("class"));
		assertEquals(Map.of("998", 1L), word.counts().get("client"));
		assertEquals(Map.of("998.1", 1L), word.counts().get("matter"));

		// Word and Aaron Zed: each of the two counts applies the other filter alone
		Facets both = FolderListing.get().facets(sorted, bob,
				all().withKinds(Set.of("word")).withAuthors(Set.of("zed")), which);
		assertEquals(Map.of("pdf", 1L, "excel", 1L), both.counts().get("type"));
		assertEquals(Map.of("abe", 1L), both.counts().get("author"));
		assertEquals(Map.of(), both.counts().get("class"));

		// The matter's own filter doesn't narrow Matter; the client's does
		Facets elsewhere = FolderListing.get().facets(sorted, bob, all().withMatters(Set.of("998.2")), which);
		assertEquals(Map.of("998.1", 5L), elsewhere.counts().get("matter"));
		assertEquals(Map.of(), elsewhere.counts().get("type"));

		try {
			FolderListing.get().facets(sorted, bob, all(), Set.of("size"));
			fail("size isn't a facet");
		} catch (IllegalArgumentException expected) {
			// As it should
		}
	}

	@Test
	public void testListOfIds() throws Exception {
		sortedLayout();
		// A search folder's documents, already read-checked, in its own order
		List<Long> given = list(s4, s1, s5, s2);
		FolderListing listing = FolderListing.get();

		assertEquals(given, listing.page(given, ListingQuery.of(null, false, 0, 100)).docIds());
		assertEquals(list(s2, s5, s1, s4), listing.page(given, ListingQuery.of(null, true, 0, 100)).docIds());
		assertEquals(list(s1, s5), listing.page(given, ListingQuery.of(null, false, 1, 2)).docIds());
		assertEquals(4, listing.page(given, ListingQuery.of(null, false, 1, 2)).total());
		assertEquals(list(s2, s1, s5, s4), listing.page(given, query(Sort.TITLE, false)).docIds());
		ListedPage pdfs = listing.page(given, ListingQuery.of(null, false, 0, 100).withKinds(Set.of("pdf")));
		// Never one that wasn't given
		assertEquals(list(s2), pdfs.docIds());
		assertEquals(1, pdfs.total());

		Facets facets = listing.facets(given, all().withAuthors(Set.of("abe")), Set.of("type", "author"));
		assertEquals(Map.of("word", 1L, "email", 1L), facets.counts().get("type"));
		assertEquals(Map.of("abe", 2L, "zed", 2L), facets.counts().get("author"));
		assertTrue(listing.page(List.of(), all()).docIds().isEmpty());
		assertEquals(Map.of(), listing.facets(List.of(), all(), Set.of("type")).counts().get("type"));

		List<Long> tooMany = new ArrayList<>();
		for (long i = 1; i <= FolderListing.MAX_IDS + 1; i++)
			tooMany.add(i);
		try {
			listing.page(tooMany, all());
			fail("More than " + FolderListing.MAX_IDS + " ids");
		} catch (IllegalArgumentException expected) {
			// As it should
		}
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
