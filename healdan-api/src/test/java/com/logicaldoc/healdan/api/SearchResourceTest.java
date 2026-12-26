// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import java.io.IOException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.IntFunction;
import java.util.function.Predicate;
import java.util.stream.IntStream;

import org.apache.commons.io.FileUtils;
import org.apache.commons.lang3.StringUtils;
import org.apache.logging.log4j.Level;
import org.hibernate.SessionFactory;
import org.hibernate.stat.Statistics;
import org.junit.Before;
import org.junit.Test;
import org.springframework.jdbc.core.JdbcTemplate;

import com.fasterxml.jackson.databind.JsonNode;
import com.logicaldoc.core.document.Document;
import com.logicaldoc.core.document.DocumentDAO;
import com.logicaldoc.core.folder.Folder;
import com.logicaldoc.core.folder.FolderDAO;
import com.logicaldoc.core.metadata.Attribute;
import com.logicaldoc.core.searchengine.Hit;
import com.logicaldoc.core.searchengine.Search;
import com.logicaldoc.core.searchengine.SearchEngine;
import com.logicaldoc.core.searchengine.SearchException;
import com.logicaldoc.core.searchengine.SearchOptions;
import com.logicaldoc.core.security.Permission;
import com.logicaldoc.core.security.Tenant;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.core.security.user.UserDAO;
import com.logicaldoc.core.store.FSStore;
import com.logicaldoc.core.store.Store;
import com.logicaldoc.healdan.HealdanConstants;
import com.logicaldoc.healdan.admin.properties.CustomProperties;
import com.logicaldoc.healdan.api.model.MatterView;
import com.logicaldoc.healdan.api.model.SearchPage;
import com.logicaldoc.healdan.listing.ListingQuery.Sort;
import com.logicaldoc.healdan.matter.Matter;
import com.logicaldoc.healdan.matter.MatterDAO;
import com.logicaldoc.healdan.profile.PropertyKind;
import com.logicaldoc.healdan.search.ClientSearch;
import com.logicaldoc.healdan.search.ExtensionFilteredSearch;
import com.logicaldoc.healdan.setting.HealdanSettings;
import com.logicaldoc.healdan.support.BulkHits;
import com.logicaldoc.healdan.support.LogCapture;
import com.logicaldoc.util.spring.Context;

/**
 * {@code GET /v1/search} (spec section 6.3): the old search box's scopes, the
 * {@code #} lookup in the Documents scope, and only what the caller may read;
 * paging past a thousand hits, the filters, the totals and the counts (M6
 * spec sections 9.2 and 9.5).
 */
public class SearchResourceTest extends ApiTestCase {

	private static final String DOCX_WORD = "zebracornapi";

	private static final String EML_WORD = "okapimailapi";

	private User clerk;

	private User outsider;

	private Folder documents;

	private Folder workspace;

	private Folder store;

	private Folder otherWorkspace;

	private Folder otherDocuments;

	@Before
	public void createLayout() throws Exception {
		// Ids restart with each test's database, so files and hits of earlier tests would be read unseen
		FileUtils.deleteDirectory(((FSStore) Store.get()).getRoot());
		SearchEngine.get().unlock();
		SearchEngine.get().dropIndex();

		clerk = fx.user("clerk");
		outsider = fx.user("outsider");
		store = fx.store("Client Work");
		fx.grant(store, clerk.getUserGroup(), Permission.READ, Permission.WRITE, Permission.DOWNLOAD);
		var client = fx.client(998, "Healdan");
		workspace = FolderDAO.get().findById(fx.matter(client, 1, "Demo", store, "Documents").getFolderId());
		otherWorkspace = FolderDAO.get().findById(fx.matter(client, 2, "Other", store, "Documents").getFolderId());
		otherDocuments = FolderDAO.get().findByName(otherWorkspace, "Documents", Tenant.DEFAULT_ID, true).get(0);
		documents = FolderDAO.get().findByName(workspace, "Documents", Tenant.DEFAULT_ID, true).get(0);
	}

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

	private Document file(String name, String text) throws Exception {
		Document d = fx.upload(documents, name, text, clerk);
		awaitAsyncWork();
		// CE's searches compare the start of publishing with the database's clock, which the test time zone skews
		jdbc().update("update ld_document set ld_startpublishing = ? where ld_id = ?",
				new java.sql.Timestamp(System.currentTimeMillis() - 24L * 60 * 60 * 1000), d.getId());
		SearchEngine.get().addHit(DocumentDAO.get().findById(d.getId(), true), text);
		return d;
	}

	private static long number(Document d) {
		return Long.parseLong(d.getCustomId());
	}

	private JsonNode items(String query, User as) {
		ApiResponse response = get("/api/v1/search?" + query).token(signIn(as)).send();
		assertEquals(response.toString(), 200, response.status());
		return response.json().path("items");
	}

	private static List<Long> docNumbers(JsonNode items) {
		List<Long> numbers = new ArrayList<>();
		items.forEach(i -> numbers.add(i.path("docNumber").asLong()));
		return numbers;
	}

	@Test
	public void testDocNumber() throws Exception {
		Document first = file("first.docx", "one");
		Document second = file("second.docx", "two");

		JsonNode found = items("q=%23" + number(second), clerk);
		assertEquals(List.of(number(second)), docNumbers(found));
		assertEquals("document", found.get(0).path("type").textValue());
		assertEquals(List.of(number(first)), docNumbers(items("scope=documents&q=%23" + number(first), clerk)));

		// Unreadable is the same answer as nothing
		assertEquals(0, items("q=%23" + number(first), outsider).size());
	}

	@Test
	public void testFullText() throws Exception {
		Document docx = file("report.docx", "Report " + DOCX_WORD);
		Document eml = file("mail.eml", "Mail " + EML_WORD);

		assertEquals(List.of(number(docx)), docNumbers(items("scope=documents&q=" + DOCX_WORD, clerk)));
		assertEquals(List.of(number(docx)), docNumbers(items("q=" + DOCX_WORD, clerk)));
		assertEquals(List.of(number(docx)), docNumbers(items("scope=all&q=" + DOCX_WORD, clerk)));
		assertEquals(0, items("scope=emails&q=" + DOCX_WORD, clerk).size());
		assertEquals(List.of(number(eml)), docNumbers(items("scope=emails&q=" + EML_WORD, clerk)));
		assertEquals(0, items("scope=documents&q=" + EML_WORD, clerk).size());

		// Indexed, but not readable
		assertEquals(0, items("scope=all&q=" + DOCX_WORD, outsider).size());
	}

	@Test
	public void testFolders() throws Exception {
		JsonNode found = items("scope=folders&q=docu", clerk);

		// Each matter has a Documents folder
		assertEquals(2, found.size());
		assertEquals("folder", found.get(0).path("type").textValue());
		assertEquals("Documents", found.get(0).path("name").textValue());
		assertEquals("Documents", found.get(1).path("name").textValue());
		List<Long> ids = List.of(found.get(0).path("id").asLong(), found.get(1).path("id").asLong());
		assertTrue(ids.contains(documents.getId()));
		assertEquals(0, items("scope=folders&q=docu", outsider).size());
	}

	@Test
	public void testFoldersWithin() throws Exception {
		Folder mine = fx.folder(documents, "Drafts");
		Folder deep = fx.folder(fx.folder(documents, "Deeper"), "More drafts");
		fx.folder(otherDocuments, "Drafts");

		List<Long> all = ids(items("scope=folders&q=draft", clerk));
		assertEquals(3, all.size());

		List<Long> within = ids(items("scope=folders&q=draft&within=" + workspace.getId(), clerk));
		assertEquals(2, within.size());
		assertTrue(within.contains(mine.getId()));
		assertTrue(within.contains(deep.getId()));
		// The place itself isn't inside itself
		assertEquals(List.of(), ids(items("scope=folders&q=documents&within=" + documents.getId(), clerk)));
		assertEquals(1, items("scope=folders&q=documents&within=" + workspace.getId(), clerk).size());
	}

	@Test
	public void testDocumentsWithin() throws Exception {
		Document mine = file("mine.docx", "Mine " + DOCX_WORD);
		Document other = fx.upload(otherDocuments, "other.docx", "Other " + DOCX_WORD, clerk);
		awaitAsyncWork();
		jdbc().update("update ld_document set ld_startpublishing = ? where ld_id = ?",
				new java.sql.Timestamp(System.currentTimeMillis() - 24L * 60 * 60 * 1000), other.getId());
		SearchEngine.get().addHit(DocumentDAO.get().findById(other.getId(), true), "Other " + DOCX_WORD);

		assertEquals(2, items("scope=documents&q=" + DOCX_WORD, clerk).size());
		assertEquals(List.of(number(mine)),
				docNumbers(items("scope=documents&q=" + DOCX_WORD + "&within=" + workspace.getId(), clerk)));
		assertEquals(List.of(number(mine)),
				docNumbers(items("scope=documents&q=" + DOCX_WORD + "&within=" + documents.getId(), clerk)));
		assertEquals(List.of(number(other)),
				docNumbers(items("q=" + DOCX_WORD + "&within=" + otherWorkspace.getId(), clerk)));
	}

	@Test
	public void testDocNumberWithin() throws Exception {
		Document mine = file("mine.docx", "Mine");
		Document other = fx.upload(otherDocuments, "other.docx", "Other", clerk);
		awaitAsyncWork();

		assertEquals(List.of(number(mine)),
				docNumbers(items("q=%23" + number(mine) + "&within=" + workspace.getId(), clerk)));
		assertEquals(List.of(number(mine)),
				docNumbers(items("q=%23" + number(mine) + "&within=" + documents.getId(), clerk)));
		// The document is real and readable, but not in the place
		assertEquals(0, items("q=%23" + number(other) + "&within=" + workspace.getId(), clerk).size());
		assertEquals(List.of(number(other)), docNumbers(items("q=%23" + number(other), clerk)));
	}

	@Test
	public void testWithinUnreadable404() throws Exception {
		ApiResponse unreadable = get("/api/v1/search?scope=folders&q=docu&within=" + workspace.getId())
				.token(signIn(outsider)).send();
		ApiResponse unknown = get("/api/v1/search?scope=folders&q=docu&within=99999").token(signIn(clerk)).send();

		assertEquals(unreadable.toString(), 404, unreadable.status());
		assertEquals("not-found", unreadable.code());
		assertEquals(404, unknown.status());
	}

	@Test
	public void testWithinStore409() throws Exception {
		for (String scope : new String[] { "folders", "documents" }) {
			ApiResponse response = get("/api/v1/search?scope=" + scope + "&q=docu&within=" + store.getId())
					.token(signIn(clerk)).send();
			assertEquals(response.toString(), 409, response.status());
			assertEquals("not-browsable", response.code());
		}
	}

	@Test
	public void testWithinIgnoredForMatters() throws Exception {
		for (String scope : new String[] { "matters", "clients", "emails", "all" }) {
			ApiResponse response = get("/api/v1/search?scope=" + scope + "&q=998&within=" + workspace.getId())
					.token(signIn(clerk)).send();
			assertEquals(response.toString(), 400, response.status());
			assertEquals("bad-request", response.code());
		}
	}

	private static List<Long> ids(JsonNode items) {
		List<Long> ids = new ArrayList<>();
		items.forEach(i -> ids.add(i.path("id").asLong()));
		return ids;
	}

	@Test
	public void testMattersAndClients() throws Exception {
		JsonNode byNumber = items("scope=matters&q=998.1", clerk);
		assertEquals(1, byNumber.size());
		assertEquals("matter", byNumber.get(0).path("type").textValue());
		assertEquals(1, byNumber.get(0).path("number").asLong());
		assertEquals("998.1 \u2013 Demo", byNumber.get(0).path("display").textValue());

		JsonNode byName = items("scope=matters&q=demo", clerk);
		assertEquals(1, byName.size());
		assertEquals(byNumber.get(0).path("id").asLong(), byName.get(0).path("id").asLong());

		JsonNode byClient = items("scope=clients&q=healdan", clerk);
		assertEquals(2, byClient.size());
		assertEquals("matter", byClient.get(1).path("type").textValue());
		assertEquals(2, byClient.get(1).path("number").asLong());

		assertEquals(0, items("scope=matters&q=998.1", outsider).size());
		assertEquals(0, items("scope=clients&q=healdan", outsider).size());
	}

	/**
	 * Each key sorts by its column's rule (spec section 4.7), in each scope
	 * that takes it: Title by the folder's name ignoring case, then by the
	 * matter; Matter by the client's number, then the matter's, as numbers,
	 * then a folder's name; Client by the client's name ignoring case, then by
	 * the matter. A folder in no matter (a Store) comes last either way, and
	 * ties go by id in the sort's direction.
	 */
	@Test
	public void testFoldersMattersAndClientsSort() throws Exception {
		// Made in an order that is none of the sorts': ids, numbers as text and names with their case all sort otherwise
		Matter beacon = fx.matter(fx.client(1000, "beacon Partners"), 1, "Lease Beacon", store);
		var zenith = fx.client(5, "Zenith Partners");
		Matter ten = fx.matter(zenith, 10, "Lease Ten", store);
		Matter nine = fx.matter(zenith, 9, "Lease Nine", store);
		Matter acme = fx.matter(fx.client(12, "Acme Partners"), 1, "Lease Acme", store);

		Folder courtBeacon = fx.folder(FolderDAO.get().findById(beacon.getFolderId()), "Court Brief");
		Folder courtTen = fx.folder(FolderDAO.get().findById(ten.getFolderId()), "court brief");
		Folder courtNine = fx.folder(FolderDAO.get().findById(nine.getFolderId()), "Court Brief");
		Folder zeta = fx.folder(FolderDAO.get().findById(acme.getFolderId()), "Zeta brief");
		Folder alpha = fx.folder(FolderDAO.get().findById(nine.getFolderId()), "alpha Brief");
		Folder briefs = fx.store("Briefs");
		fx.grant(briefs, clerk.getUserGroup(), Permission.READ);
		String token = signIn(clerk);

		// The three Court Briefs tie, ignoring case, and go by their matters
		List<Long> byTitle = List.of(alpha.getId(), briefs.getId(), courtNine.getId(), courtTen.getId(),
				courtBeacon.getId(), zeta.getId());
		assertEquals(byTitle, sortedIds("scope=folders&q=brief&sort=title", token, 6));
		assertEquals(reversed(byTitle), sortedIds("scope=folders&q=brief&sort=title&order=desc", token, 6));

		// The two in matter 5.9 go by their names, not by which was made first; the Store has no matter
		assertEquals(List.of(alpha.getId(), courtNine.getId(), courtTen.getId(), zeta.getId(), courtBeacon.getId(),
				briefs.getId()), sortedIds("scope=folders&q=brief&sort=matter", token, 6));
		assertEquals(List.of(courtBeacon.getId(), zeta.getId(), courtTen.getId(), courtNine.getId(), alpha.getId(),
				briefs.getId()), sortedIds("scope=folders&q=brief&sort=matter&order=desc", token, 6));

		List<Long> byMatter = List.of(nine.getId(), ten.getId(), acme.getId(), beacon.getId());
		assertEquals(byMatter, sortedIds("scope=matters&q=lease&sort=matter", token, 4));
		assertEquals(reversed(byMatter), sortedIds("scope=matters&q=lease&sort=matter&order=desc", token, 4));

		// Zenith's two matters go by number, 5.9 before 5.10, not by which was made first
		List<Long> byClient = List.of(acme.getId(), beacon.getId(), nine.getId(), ten.getId());
		for (String scope : new String[] { "scope=matters&q=lease", "scope=clients&q=partners" }) {
			assertEquals(scope, byClient, sortedIds(scope + "&sort=client", token, 4));
			assertEquals(scope, reversed(byClient), sortedIds(scope + "&sort=client&order=desc", token, 4));
		}

		// Without a sort, the search's own order, and no total
		JsonNode unsorted = page("scope=clients&q=partners", token);
		assertEquals(byMatter, ids(unsorted.path("items")));
		assertTrue(unsorted.path("total").isNull());
		assertTrue(unsorted.path("totalAtLeast").isMissingNode());
	}

	/**
	 * @return the ids of every page of the query, two at a time, to the first
	 *         short page; each page has the total and no floor
	 */
	private List<Long> sortedIds(String query, String token, long total) {
		List<Long> found = new ArrayList<>();
		for (int offset = 0;; offset += 2) {
			JsonNode page = page(query + "&limit=2&offset=" + offset, token);
			assertEquals(query, total, page.path("total").asLong());
			assertTrue(query, page.path("totalAtLeast").isMissingNode());
			found.addAll(ids(page.path("items")));
			if (page.path("items").size() < 2)
				return found;
		}
	}

	private static List<Long> reversed(List<Long> ids) {
		List<Long> reversed = new ArrayList<>(ids);
		Collections.reverse(reversed);
		return reversed;
	}

	/**
	 * A search that fills every window it's given, as one of more than 10,000
	 * hits does: sorted, its page says how many it found the caller can see,
	 * as a floor, and no total
	 */
	@Test
	public void testAScopesSortOverTenThousandSaysAtLeast() throws Exception {
		SearchOptions options = clientOptions();
		ClientSearch more = filling(options, true);
		long demo = MatterDAO.get().findByFolderId(workspace.getId()).getId();
		long other = MatterDAO.get().findByFolderId(otherWorkspace.getId()).getId();

		SearchPage first = SearchResource.others(more, options, clerk, new Paging(0, 1), null, Sort.CLIENT, false);
		assertNull(first.total());
		assertEquals(Long.valueOf(2), first.totalAtLeast());
		assertEquals(List.of(demo), matterIds(first));
		SearchPage last = SearchResource.others(more, options, clerk, new Paging(0, 1), null, Sort.CLIENT, true);
		assertEquals(List.of(other), matterIds(last));
		assertEquals(Long.valueOf(2), last.totalAtLeast());

		// Without a sort, as before: no total and no floor
		SearchPage unsorted = SearchResource.others(more, options, clerk, new Paging(0, 1), null, null, false);
		assertNull(unsorted.total());
		assertNull(unsorted.totalAtLeast());
		assertEquals(List.of(demo), matterIds(unsorted));
	}

	/**
	 * A matters or clients search of exactly 10,000 hits fills its window and
	 * says it had no more: sorted, its page has the total
	 */
	@Test
	public void testAScopesSortOfExactlyTenThousandHasItsTotal() throws Exception {
		SearchOptions options = clientOptions();
		SearchPage page = SearchResource.others(filling(options, false), options, clerk, new Paging(0, 1), null,
				Sort.CLIENT, false);
		assertEquals(Long.valueOf(2), page.total());
		assertNull(page.totalAtLeast());
	}

	/** @return a clients search's options for Healdan's two matters, as the clerk */
	private SearchOptions clientOptions() {
		SearchOptions options = Search.newOptions(HealdanConstants.SEARCH_CLIENTS);
		options.setExpression("healdan");
		options.setUserId(clerk.getId());
		options.setTenantId(Tenant.DEFAULT_ID);
		return options;
	}

	/**
	 * @param more whether the search says it had more hits than its window
	 * @return a clients search that fills every window it's given: Healdan's
	 *         two matters, then hits that are no matter, to the window's end
	 */
	private static ClientSearch filling(SearchOptions options, boolean more) {
		ClientSearch search = new ClientSearch() {
			@Override
			protected void internalSearch() throws SearchException {
				super.internalSearch();
				for (long id = -1; hits.size() < options.getMaxHits(); id--) {
					Hit hit = new Hit();
					hit.setId(id);
					hit.setType("folder");
					hits.add(hit);
				}
				moreHitsPresent = more;
			}
		};
		search.setOptions(options);
		return search;
	}

	/**
	 * Two folders of one name, ignoring case, in subfolders of one matter: equal
	 * by Title and by Matter, whose keys are their name and their matter, they
	 * go by id in the sort's direction
	 */
	@Test
	public void testAFoldersSortTiesByIdLast() throws Exception {
		Folder top = FolderDAO.get().findById(fx.matter(fx.client(7, "Tie Partners"), 1, "Tie", store).getFolderId());
		// The first made sorts after the second by code point, so only the tie by id puts it first
		Folder first = fx.folder(fx.folder(top, "Drafts"), "appeal brief");
		Folder second = fx.folder(fx.folder(top, "Finals"), "Appeal Brief");
		String token = signIn(clerk);

		List<Long> byId = List.of(first.getId(), second.getId());
		for (String sort : new String[] { "title", "matter" }) {
			assertEquals(sort, byId, sortedIds("scope=folders&q=appeal&sort=" + sort, token, 2));
			assertEquals(sort, reversed(byId), sortedIds("scope=folders&q=appeal&sort=" + sort + "&order=desc", token, 2));
		}
	}

	/**
	 * A sorted search checks its window in bulk and shows a non-admin what
	 * one-at-a-time checks did: through each folder's own ACL or the folder
	 * it follows, so nothing below a folder only the admin reads, and in no
	 * matter of a Store the clerk can't read; and to no one an alias, a
	 * template's folder or one outside the Stores
	 */
	@Test
	public void testASortedSearchShowsANonAdminWhatTheyMayRead() throws Exception {
		Folder open = fx.folder(documents, "Brief Open");
		Folder deep = fx.folder(fx.folder(documents, "Sub"), "brief deep");
		Folder other = fx.folder(otherDocuments, "Brief Other");
		Folder privileged = fx.folder(privileged(), "Brief Privileged");
		Folder firm = fx.store("Firm");
		Matter firmMatter = fx.matter(fx.client(999, "Firm Partners"), 1, "Firm Matter", firm, "Brief Firm");
		Folder inFirm = FolderDAO.get().findByName(FolderDAO.get().findById(firmMatter.getFolderId()), "Brief Firm",
				Tenant.DEFAULT_ID, true).get(0);
		fx.legacyAlias(documents, "Brief Alias", open);
		fx.folder(FolderDAO.get().findById(HealdanSettings.get().templatesStoreId()), "Brief Template");
		fx.folder(FolderDAO.get().findById(Folder.DEFAULTWORKSPACEID), "Brief Loose");
		String clerkToken = signIn(clerk);
		String adminToken = signInAdmin();

		// By name ignoring case; then by matter, 998.1 before 998.2 before 999.1
		assertEquals(List.of(deep.getId(), open.getId(), other.getId()),
				sortedIds("scope=folders&q=brief&sort=title", clerkToken, 3));
		assertEquals(List.of(deep.getId(), open.getId(), other.getId()),
				sortedIds("scope=folders&q=brief&sort=matter", clerkToken, 3));
		assertEquals(List.of(other.getId(), open.getId(), deep.getId()),
				sortedIds("scope=folders&q=brief&sort=matter&order=desc", clerkToken, 3));
		assertEquals(List.of(deep.getId(), open.getId()),
				sortedIds("scope=folders&q=brief&sort=title&within=" + workspace.getId(), clerkToken, 2));
		assertEquals(Set.of(deep.getId(), open.getId(), other.getId()),
				new HashSet<>(ids(items("scope=folders&q=brief", clerk))));
		assertEquals(List.of(), sortedIds("scope=folders&q=brief&sort=title", signIn(outsider), 0));

		assertEquals(List.of(deep.getId(), inFirm.getId(), open.getId(), other.getId(), privileged.getId()),
				sortedIds("scope=folders&q=brief&sort=title", adminToken, 5));
		assertEquals(List.of(deep.getId(), open.getId(), privileged.getId(), other.getId(), inFirm.getId()),
				sortedIds("scope=folders&q=brief&sort=matter", adminToken, 5));

		// The matters and clients scopes: the Firm's matter is the admin's alone
		assertEquals(List.of(), sortedIds("scope=matters&q=firm&sort=matter", clerkToken, 0));
		assertEquals(List.of(firmMatter.getId()), sortedIds("scope=matters&q=firm&sort=matter", adminToken, 1));
		assertEquals(List.of(), sortedIds("scope=clients&q=partners&sort=client", clerkToken, 0));
		assertEquals(List.of(firmMatter.getId()), sortedIds("scope=clients&q=partners&sort=client", adminToken, 1));
	}

	/**
	 * Copies a folder row with JDBC, as a firm's many folders of one name
	 *
	 * @return the copies' ids, in order
	 */
	private List<Long> folderCopies(Folder template, int count, IntFunction<String> names) {
		Map<String, Object> row = jdbc().queryForMap("select * from ld_folder where ld_id = ?", template.getId());
		List<String> columns = new ArrayList<>(row.keySet());
		long first = jdbc().queryForObject("select max(ld_id) from ld_folder", Long.class) + 100_000;
		String path = (String) row.get("ld_path");
		List<Long> ids = new ArrayList<>();
		List<Object[]> rows = new ArrayList<>();
		for (int i = 0; i < count; i++) {
			long id = first + i;
			ids.add(id);
			Map<String, Object> copy = new HashMap<>(row);
			copy.put("ld_id", id);
			copy.put("ld_name", names.apply(i));
			if (path != null)
				copy.put("ld_path", path.substring(0, path.lastIndexOf('/') + 1) + id);
			rows.add(columns.stream().map(copy::get).toArray());
		}
		jdbc().batchUpdate("insert into ld_folder (" + String.join(", ", columns) + ") values ("
				+ String.join(", ", Collections.nCopies(columns.size(), "?")) + ")", rows);
		return ids;
	}

	/**
	 * @return how many statements were sent while the query was answered:
	 *         those Hibernate prepared (the one-at-a-time checks read each
	 *         hit's matter with one, and those of the folders it is in, unless
	 *         cached), then those sent through Spring's {@code JdbcTemplate},
	 *         which the bulk checks and the settings use, by the line it logs
	 *         at debug for each
	 */
	private long[] statements(String query, String token) {
		Statistics statistics = Context.get(SessionFactory.class).getStatistics();
		boolean enabled = statistics.isStatisticsEnabled();
		statistics.setStatisticsEnabled(true);
		try (LogCapture jdbc = LogCapture.of(JdbcTemplate.class, Level.DEBUG)) {
			statistics.clear();
			page(query, token);
			return new long[] { statistics.getPrepareStatementCount(),
					jdbc.lines().stream()
							.filter(line -> line.startsWith("DEBUG Executing prepared SQL statement")
									|| line.startsWith("DEBUG Executing SQL query")
									|| line.startsWith("DEBUG Executing SQL statement"))
							.count() };
		} finally {
			statistics.setStatisticsEnabled(enabled);
		}
	}

	/**
	 * Issue #317: a sorted search checks every hit of its window, up to
	 * 10,000, so it checks them in bulk, a few statements for every 500 hits.
	 * One at a time, each of the 3,000 folders here took a statement of its
	 * own and about 0.7 ms.
	 */
	@Test
	public void testASortedSearchChecksItsWindowInBulk() throws Exception {
		Folder template = fx.folder(documents, "Correspondence 0000");
		List<Long> copies = folderCopies(template, 3000, i -> "Correspondence %04d".formatted(i + 1));
		String clerkToken = signIn(clerk);
		String adminToken = signInAdmin();

		JsonNode first = page("scope=folders&q=correspondence&sort=title&limit=100", clerkToken);
		assertEquals(3001, first.path("total").asLong());
		assertEquals(template.getId(), first.path("items").get(0).path("id").asLong());
		assertEquals(copies.get(0).longValue(), first.path("items").get(1).path("id").asLong());
		JsonNode last = page("scope=folders&q=correspondence&sort=title&order=desc&limit=1", adminToken);
		assertEquals(copies.get(copies.size() - 1).longValue(), last.path("items").get(0).path("id").asLong());

		for (String query : List.of("scope=folders&q=correspondence&sort=title&limit=1",
				"scope=folders&q=correspondence&sort=matter&offset=2000&limit=1",
				"scope=folders&q=correspondence&offset=2999&limit=1"))
			for (String token : List.of(clerkToken, adminToken)) {
				long[] statements = statements(query, token);
				assertTrue(query + ": Hibernate " + statements[0], statements[0] < 100);
				// Some there must be, so a change in what Spring logs fails here rather than counting nothing
				assertTrue(query + ": JDBC " + statements[1], statements[1] > 0 && statements[1] < 100);
			}
	}

	private static List<Long> matterIds(SearchPage page) {
		return page.items().stream().map(item -> ((MatterView) item).id()).toList();
	}

	@Test
	public void testBadInput() {
		String token = signIn(clerk);
		for (String query : new String[] { "scope=nope&q=x", "scope=all&q=", "scope=all&q=%20", "scope=all", "q=x&limit=0",
				"q=x&offset=-1" }) {
			ApiResponse response = get("/api/v1/search?" + query).token(token).send();
			assertEquals(query + " " + response, 400, response.status());
			assertEquals("bad-request", response.json().path("code").textValue());
		}
	}

	@Test
	public void testPaging() throws Exception {
		ApiResponse second = get("/api/v1/search?scope=clients&q=healdan&offset=1&limit=1").token(signIn(clerk)).send();

		assertEquals(second.toString(), 200, second.status());
		JsonNode page = second.json();
		assertEquals(1, page.path("items").size());
		assertEquals(2, page.path("items").get(0).path("number").asLong());
		assertEquals(1, page.path("offset").asInt());
		assertEquals(1, page.path("limit").asInt());
		assertTrue(page.path("total").isNull());

		ApiResponse beyond = get("/api/v1/search?scope=clients&q=healdan&offset=5&limit=1").token(signIn(clerk)).send();
		assertEquals(0, beyond.json().path("items").size());
	}

	@Test
	public void testNeedsSignIn() {
		assertEquals(401, get("/api/v1/search?q=x").send().status());
		assertEquals(401, get("/api/v1/lookup?q=%231").send().status());
	}

	@Test
	public void testUnparsableFullTextIs400() {
		String token = signIn(clerk);
		for (String q : new String[] { "%22unbalanced", "a)", "%28a" }) {
			for (String scope : new String[] { "documents", "emails", "all" }) {
				ApiResponse response = get("/api/v1/search?scope=" + scope + "&q=" + q).token(token).send();
				assertEquals(scope + " " + q + " " + response, 400, response.status());
				assertEquals("bad-request", response.json().path("code").textValue());
				assertEquals("That search can't be understood. Check its quotes and brackets, or put the words in quotes.",
						response.json().path("detail").textValue());
			}
		}
		// Only full text is parsed
		assertEquals(200, get("/api/v1/search?scope=folders&q=a)").token(token).send().status());
	}

	@Test
	public void testFolderPagesFillDespiteFoldersTheApiDoesNotShow() throws Exception {
		// Sorts before the matters' Documents folders, in the Templates Store the API doesn't show
		fx.folder(FolderDAO.get().findById(HealdanSettings.get().templatesStoreId()), "A Documents");
		String token = signInAdmin();

		JsonNode first = get("/api/v1/search?scope=folders&q=docu&limit=1").token(token).send().json();
		JsonNode second = get("/api/v1/search?scope=folders&q=docu&offset=1&limit=1").token(token).send().json();
		JsonNode both = get("/api/v1/search?scope=folders&q=docu&limit=2").token(token).send().json();
		JsonNode third = get("/api/v1/search?scope=folders&q=docu&offset=2&limit=1").token(token).send().json();

		assertEquals(1, first.path("items").size());
		assertEquals(1, second.path("items").size());
		assertEquals(2, both.path("items").size());
		assertEquals(0, third.path("items").size());
		long one = first.path("items").get(0).path("id").asLong();
		long two = second.path("items").get(0).path("id").asLong();
		assertTrue(one < two);
		assertEquals(one, both.path("items").get(0).path("id").asLong());
		assertEquals(two, both.path("items").get(1).path("id").asLong());
		assertEquals("Documents", both.path("items").get(0).path("name").textValue());
	}

	@Test
	public void testDocumentNamedLikeAFolderStaysADocument() throws Exception {
		Document d = file("x.folder", "Odd " + DOCX_WORD);

		JsonNode found = items("scope=all&q=" + DOCX_WORD, clerk);
		assertEquals(1, found.size());
		assertEquals("document", found.get(0).path("type").textValue());
		assertEquals(number(d), found.get(0).path("docNumber").asLong());
	}

	@Test
	public void testSearchIsRecordedOnce() throws Exception {
		fx.folder(FolderDAO.get().findById(HealdanSettings.get().templatesStoreId()), "A Documents");
		String token = signInAdmin();
		long before = searches();

		get("/api/v1/search?scope=folders&q=docu&limit=1").token(token).send();

		// The window grew and the search ran again, but it is one search
		assertEquals(before + 1, searches());
	}

	private long searches() {
		return jdbc().queryForObject("select count(*) from ld_user_history where ld_event = ?", Long.class,
				"event.user.search");
	}

	@Test
	public void testSearchFailureIs500() {
		String token = signIn(clerk);
		// FolderSearch joins ld_template
		jdbc().execute("alter table ld_template rename to ld_template_gone");

		ApiResponse response = get("/api/v1/search?scope=folders&q=docu").token(token).send();

		assertEquals(response.toString(), 500, response.status());
		assertEquals("server-error", response.json().path("code").textValue());
	}

	@Test
	public void testHugeOffsetIsAnEmptyPage() {
		ApiResponse response = get("/api/v1/search?scope=clients&q=healdan&offset=2147483647&limit=200")
				.token(signIn(clerk)).send();

		assertEquals(response.toString(), 200, response.status());
		assertEquals(0, response.json().path("items").size());
	}

	@Test
	public void testLeadingWildcardsAreAccepted() throws Exception {
		Document d = file("report.docx", "Report " + DOCX_WORD);
		for (String q : new String[] { "*report", "?oo", "*" }) {
			ApiResponse response = get("/api/v1/search?scope=documents&q=" + q).token(signIn(clerk)).send();
			assertEquals(q + " " + response, 200, response.status());
		}
		assertEquals(List.of(number(d)), docNumbers(items("scope=documents&q=*cornapi", clerk)));
	}

	/**
	 * @return a document to copy, in the folder, published since yesterday;
	 *         it isn't indexed, so no search finds it
	 */
	private Document source(Folder folder, String name) throws Exception {
		Document d = fx.upload(folder, name, "source", clerk);
		awaitAsyncWork();
		jdbc().update("update ld_document set ld_startpublishing = ? where ld_id = ?",
				new Timestamp(System.currentTimeMillis() - 24L * 60 * 60 * 1000), d.getId());
		return d;
	}

	/** The documents' doc #s, by id */
	private Map<Long, Long> numbers(List<Long> ids) {
		Map<Long, Long> numbers = new LinkedHashMap<>();
		for (long id : ids)
			numbers.put(id, Long.parseLong(
					jdbc().queryForObject("select ld_customid from ld_document where ld_id = ?", String.class, id)));
		return numbers;
	}

	private JsonNode page(String query, String token) {
		ApiResponse response = get("/api/v1/search?" + query).token(token).send();
		assertEquals(response.toString(), 200, response.status());
		return response.json();
	}

	@Test
	public void testPagesToTheEnd() throws Exception {
		Document first = source(documents, "first.pdf");
		BulkHits bulk = new BulkHits();
		List<Long> ids = bulk.copies(first.getId(), documents, 1500, i -> "kestrel-" + i + ".pdf");
		bulk.index(ids, "Notes on the kestrelapi");
		Set<Long> expected = new HashSet<>(numbers(ids).values());
		String token = signIn(clerk);

		Set<Long> seen = new HashSet<>();
		for (int offset = 0;; offset += 100) {
			JsonNode page = page("q=kestrelapi&limit=100&offset=" + offset, token);
			JsonNode items = page.path("items");
			items.forEach(item -> assertTrue("seen twice", seen.add(item.path("docNumber").asLong())));
			if (SearchResource.FACET_WINDOW >= 1500 || offset + 100 >= 1500) {
				assertEquals(page.toString(), 1500, page.path("total").asLong());
				assertTrue(page.path("totalAtLeast").isMissingNode());
			} else {
				assertTrue(page.path("total").isNull());
				assertTrue(page.path("totalAtLeast").asLong() >= offset + items.size());
			}
			if (items.size() < 100)
				break;
		}
		assertEquals(expected, seen);
	}

	@Test
	public void testTotalAtLeastPastTheWindow() throws Exception {
		Document first = source(documents, "first.docx");
		CustomProperties.get().add("Supplier", PropertyKind.LIST, List.of("Northgate"), null, fx.admin());
		BulkHits bulk = new BulkHits();
		// Twelve scores, 1,000 hits each, the first 500 of each from one supplier
		List<Long> ids = bulk.copies(first.getId(), documents, 12000, i -> "falcon-" + i + ".docx");
		bulk.set(IntStream.range(0, ids.size()).filter(i -> i % 1000 < 500).mapToObj(ids::get).toList(), "supplier",
				Attribute.Type.STRING, "Northgate", null);
		bulk.index(ids, i -> banded("falconapi", i / 1000));
		String token = signIn(clerk);

		JsonNode last = page("q=falconapi&offset=9900&limit=100", token);
		assertEquals(100, last.path("items").size());
		assertTrue(last.path("total").isNull());
		assertEquals(SearchResource.MAX_WINDOW, last.path("totalAtLeast").asLong());

		JsonNode beyond = page("q=falconapi&offset=10000&limit=100", token);
		assertEquals(0, beyond.path("items").size());
		assertEquals(SearchResource.MAX_WINDOW, beyond.path("totalAtLeast").asLong());

		// The first page reads 2,500 hits, and counts the 2,000 that score above the 2,500th
		JsonNode firstPage = page("q=falconapi&limit=100&facets=type", token);
		assertEquals(100, firstPage.path("items").size());
		assertTrue(firstPage.path("total").isNull());
		assertEquals(SearchResource.FACET_WINDOW, firstPage.path("totalAtLeast").asLong());
		assertTrue(firstPage.path("facets").path("partial").asBoolean());
		assertEquals(2000, firstPage.path("facets").path("type").get(0).path("count").asLong());
		// A property's are over the same hits, whether or not a built-in facet is asked for
		String supplier = "{\"p.supplier\":{\"options\":[{\"value\":\"Northgate\",\"count\":1000}],\"none\":1000}}";
		assertEquals("{\"properties\":" + supplier + ",\"partial\":true}",
				page("q=falconapi&limit=100&facets=p.supplier", token).path("facets").toString());
		JsonNode both = page("q=falconapi&offset=9900&limit=100&facets=type,p.supplier", token).path("facets");
		assertEquals(firstPage.path("facets").path("type"), both.path("type"));
		assertEquals(supplier, both.path("properties").toString());
		assertTrue(both.path("partial").asBoolean());
		// The counts depend on the query, not the page
		assertEquals(firstPage.path("facets"),
				page("q=falconapi&offset=9900&limit=100&facets=type", token).path("facets"));

		// Sorted, among the 10,000 most relevant
		JsonNode sorted = page("q=falconapi&limit=100&sort=docNumber", token);
		assertEquals(100, sorted.path("items").size());
		assertTrue(sorted.path("total").isNull());
		assertEquals(SearchResource.MAX_WINDOW, sorted.path("totalAtLeast").asLong());
		List<Long> numbers = docNumbers(sorted.path("items"));
		List<Long> ascending = new ArrayList<>(numbers);
		Collections.sort(ascending);
		assertEquals(ascending, numbers);
	}

	/** The documents a value finds, scored 0, are counted with an index's hits that don't fill the first window */
	@Test
	public void testCountsTakeAValuesDocumentsAtTheirCap() throws Exception {
		Document first = source(documents, "first.docx");
		CustomProperties.get().add("Supplier", PropertyKind.LIST, List.of("Northgate"), null, fx.admin());
		BulkHits bulk = new BulkHits();
		List<Long> letters = bulk.copies(first.getId(), documents, 1500, i -> "letter-" + i + ".docx");
		bulk.set(letters, HealdanConstants.ATTR_DOCCLASS, Attribute.Type.STRING, "Letters", null);
		bulk.index(letters, "About northgate");
		List<Long> invoices = bulk.copies(first.getId(), documents, 1000, i -> "invoice-" + i + ".docx");
		bulk.set(invoices, HealdanConstants.ATTR_DOCCLASS, Attribute.Type.STRING, "Invoices", null);
		bulk.set(invoices, "supplier", Attribute.Type.STRING, "Northgate", null);
		String token = signIn(clerk);

		JsonNode page = page("q=northgate&limit=1&facets=class", token);
		assertEquals(2500, page.path("totalAtLeast").asLong());
		assertEquals(Map.of("Letters", 1500L, "Invoices", 1000L), counts(page.path("facets").path("class")));
		assertTrue(page.path("facets").path("partial").asBoolean());

		// One of the index's more, and the first window leaves one of the others out
		List<Long> more = bulk.copies(first.getId(), documents, 1, i -> "more.docx");
		bulk.set(more, HealdanConstants.ATTR_DOCCLASS, Attribute.Type.STRING, "Letters", null);
		bulk.index(more, "About northgate");
		assertEquals(Map.of("Letters", 1501L, "Invoices", 999L),
				counts(page("q=northgate&limit=1&facets=class", token).path("facets").path("class")));
	}

	/**
	 * @return a text of twelve words, of which {@code 12 - band} are the
	 *         word: band 0 scores highest, and each band lower than the one
	 *         before
	 */
	private static String banded(String word, int band) {
		return (word + " ").repeat(12 - band) + "lorem ".repeat(band);
	}

	/**
	 * @return the doc #s of every hit, in the order a search that reads them
	 *         all gives, as the clerk
	 */
	private List<Long> wholeOrder(String word) throws Exception {
		return List.copyOf(numbers(rankedHits(word).stream().map(Hit::getId).toList()).values());
	}

	/**
	 * @return the doc #s of the pages of {@code query}, {@code limit} at a time,
	 *         in order, to the first short page
	 */
	private List<Long> paged(String query, int limit, String token) {
		List<Long> numbers = new ArrayList<>();
		for (int offset = 0;; offset += limit) {
			JsonNode items = page(query + "&limit=" + limit + "&offset=" + offset, token).path("items");
			numbers.addAll(docNumbers(items));
			if (items.size() < limit)
				return numbers;
		}
	}

	/**
	 * 4,000 hits in twelve scores, of mixed types: the window's cut at 2,500
	 * falls inside a score, where a wider window orders the hits otherwise
	 */
	@Test
	public void testPagesStayInOneOrder() throws Exception {
		Document first = source(documents, "first.pdf");
		BulkHits bulk = new BulkHits();
		String[] types = { ".pdf", ".docx", ".xlsx", ".odt", ".txt" };
		List<Long> ids = bulk.copies(first.getId(), documents, 4000, i -> "merlin-" + i + types[i % types.length]);
		bulk.index(ids, i -> banded("merlinapi", i % 12));
		String token = signIn(clerk);

		List<Long> whole = wholeOrder("merlinapi");
		assertEquals(4000, whole.size());
		// The cut at the first window falls inside a score
		List<Hit> ranked = rankedHits("merlinapi");
		assertEquals(ranked.get(SearchResource.FACET_WINDOW - 1).getScore(),
				ranked.get(SearchResource.FACET_WINDOW).getScore());

		// Every hit once, in one order, across windows of 2,500, 5,000 and all
		assertEquals(whole, paged("q=merlinapi", 100, token));

		// Filtered after the read check, the pages widen inside the first 2,500 hits
		Set<Long> pdfs = new HashSet<>();
		for (Map.Entry<Long, Long> number : numbers(ids).entrySet())
			if (jdbc().queryForObject("select ld_type from ld_document where ld_id = ?", String.class, number.getKey())
					.equals("pdf"))
				pdfs.add(number.getValue());
		List<Long> wholePdfs = whole.stream().filter(pdfs::contains).toList();
		assertEquals(800, wholePdfs.size());
		assertEquals(wholePdfs, paged("q=merlinapi&type=pdf", 100, token));

		// The counts are the query's, whatever the page
		JsonNode firstPage = page("q=merlinapi&limit=100&facets=type,author", token).path("facets");
		assertEquals(firstPage, page("q=merlinapi&limit=100&offset=3000&facets=type,author", token).path("facets"));
		assertTrue(firstPage.path("partial").asBoolean());
	}

	/**
	 * @return every hit, in CE's order, with its scores, as the clerk; the
	 *         search must find them all
	 */
	private List<Hit> rankedHits(String word) throws Exception {
		SearchOptions options = Search.newOptions(HealdanConstants.SEARCH_DOCUMENTS_ONLY);
		options.setExpression(word);
		options.setUserId(clerk.getId());
		options.setMaxHits(SearchResource.MAX_WINDOW);
		ExtensionFilteredSearch search = (ExtensionFilteredSearch) Search.get(options);
		search.setWidened(false);
		List<Hit> hits = search.search();
		assertTrue(search.isComplete());
		return hits;
	}

	/**
	 * 2,600 hits that all score the same: no window short of all of them is in
	 * the order of every other
	 */
	@Test
	public void testPagesStayInOneOrderAtOneScore() throws Exception {
		Document first = source(documents, "first.pdf");
		BulkHits bulk = new BulkHits();
		bulk.index(bulk.copies(first.getId(), documents, SearchResource.FACET_WINDOW + 100, i -> "kite-" + i + ".pdf"),
				"Notes on the kiteapi");
		List<Long> whole = wholeOrder("kiteapi");
		assertEquals(SearchResource.FACET_WINDOW + 100, whole.size());
		String token = signIn(clerk);
		assertEquals(whole, paged("q=kiteapi", 100, token));

		// None scores above the 2,500th, so the counts are of the first 2,500 read: never empty
		JsonNode facets = page("q=kiteapi&limit=100&facets=type", token).path("facets");
		assertTrue(facets.path("partial").asBoolean());
		assertEquals(Map.of("pdf", (long) SearchResource.FACET_WINDOW), counts(facets.path("type")));
	}

	/**
	 * Shortcuts (CE's aliases), from before Healdan, to documents that match:
	 * the API shows none, and CE's rows for them, which it scores 0, don't
	 * reach its sort, which can't order them among scored hits
	 */
	@Test
	public void testShortcutsAreLeftOut() throws Exception {
		Document first = source(documents, "first.pdf");
		BulkHits bulk = new BulkHits();
		java.util.Random random = new java.util.Random(7);
		List<Long> targets = bulk.copies(first.getId(), documents, 1500, i -> "r" + random.nextInt(1000000) + ".pdf");
		bulk.index(targets, i -> banded("petrelapi", i % 12));
		Document shortcut = fx.legacyShortcut(DocumentDAO.get().findById(targets.get(0)), documents);
		List<Long> shortcuts = new ArrayList<>(List.of(shortcut.getId()));
		shortcuts.addAll(bulk.copies(shortcut.getId(), documents, 999, i -> "s" + random.nextInt(1000000) + ".pdf"));
		for (int i = 1; i < shortcuts.size(); i++)
			jdbc().update("update ld_document set ld_docref = ? where ld_id = ?", targets.get(i), shortcuts.get(i));
		jdbc().update("update ld_document set ld_startpublishing = ? where ld_id = ?",
				new Timestamp(System.currentTimeMillis() - 24L * 60 * 60 * 1000), shortcut.getId());
		bulk.evict(shortcuts);
		Set<Long> shortcutNumbers = new HashSet<>(numbers(shortcuts).values());
		String token = signIn(clerk);

		for (String scope : new String[] { "documents", "all" }) {
			JsonNode page = page("scope=" + scope + "&q=petrelapi&limit=200&facets=type", token);
			assertEquals(scope, 1500, page.path("total").asLong());
			assertTrue(scope, docNumbers(page.path("items")).stream().noneMatch(shortcutNumbers::contains));
			assertEquals(scope, Map.of("pdf", 1500L), counts(page.path("facets").path("type")));
		}
		// Sorted, too
		JsonNode sorted = page("q=petrelapi&limit=200&sort=title", token);
		assertEquals(1500, sorted.path("total").asLong());
		assertTrue(docNumbers(sorted.path("items")).stream().noneMatch(shortcutNumbers::contains));
	}

	@Test
	public void testWidensPastHitsTheCallerCantRead() throws Exception {
		Folder privileged = privileged();
		Document hidden = source(privileged, "hidden.pdf");
		Document shown = source(documents, "shown.pdf");
		BulkHits bulk = new BulkHits();
		// Found first, as they come first in the index and score the same
		List<Long> unreadable = bulk.copies(hidden.getId(), privileged, SearchResource.FACET_WINDOW + 500,
				i -> "hidden-" + i + ".pdf");
		List<Long> readable = bulk.copies(shown.getId(), documents, 50, i -> "shown-" + i + ".pdf");
		List<Long> all = new ArrayList<>(unreadable);
		all.addAll(readable);
		bulk.index(all, "Notes on the osprey");

		JsonNode page = page("q=osprey&limit=100", signIn(clerk));
		assertEquals(50, page.path("items").size());
		assertEquals(50, page.path("total").asLong());
		// The admin reads them all; as they all score the same, only the window that holds them all is in one order
		JsonNode admin = page("q=osprey&limit=100", signInAdmin());
		assertEquals(100, admin.path("items").size());
		assertEquals(SearchResource.FACET_WINDOW + 550, admin.path("total").asLong());
	}

	/**
	 * @return a folder of the Demo matter's Documents with an ACL of its own,
	 *         which only the admin reads
	 */
	private Folder privileged() throws Exception {
		Folder folder = fx.folder(documents, "Privileged");
		folder = FolderDAO.get().findById(folder.getId(), true);
		folder.setSecurityRef(null);
		FolderDAO.get().store(folder, fx.folderHistory(fx.admin()));
		fx.grant(folder, fx.admin().getUserGroup(), Permission.READ, Permission.WRITE);
		return folder;
	}

	/** A document of the filters' layout, as it was made */
	private record Made(long docNumber, String name, String version, Timestamp edited, String author,
			String docClass, String kind, boolean recent, String matter, boolean privileged) {
	}

	/**
	 * Files 22 documents the clerk reads, in matters 998.1 and 998.2, and 3 in
	 * a privileged folder of 998.1, all holding the word harrierapi
	 *
	 * @return what was made
	 */
	private List<Made> filtersLayout() throws Exception {
		User jclarke = fx.user("jclarke");
		User treeve = fx.user("treeve");
		Folder privileged = privileged();
		Document one = source(documents, "one.pdf");
		Document two = source(otherDocuments, "two.pdf");
		Document secret = source(privileged, "secret.pdf");

		BulkHits bulk = new BulkHits();
		List<Made> made = new ArrayList<>();
		List<Long> indexed = new ArrayList<>();
		// The names and versions sort differently as text and as numbers
		group(bulk, made, indexed, one, documents, 6, i -> "a-" + (10 - i) + ".pdf", "1.1", jclarke,
				"Correspondence", "pdf", true, "1", false);
		group(bulk, made, indexed, one, documents, 4, i -> "B-" + i + ".docx", "10.0", jclarke, "Advice", "word",
				false, "1", false);
		group(bulk, made, indexed, one, documents, 5, i -> "c-" + i + ".pdf", "2.9", treeve, "Correspondence", "pdf",
				false, "1", false);
		group(bulk, made, indexed, one, documents, 3, i -> "d-" + i + ".xlsx", "2.10", treeve, null, "excel", true,
				"1", false);
		group(bulk, made, indexed, two, otherDocuments, 4, i -> "e-" + i + ".pdf", "1.0", treeve, "Correspondence",
				"pdf", true, "2", false);
		group(bulk, made, indexed, secret, privileged, 3, i -> "p-" + i + ".pdf", "3.0", treeve, "Correspondence",
				"pdf", true, "1", true);
		bulk.evict(indexed);
		bulk.index(indexed, "Notes on the harrierapi");
		return made;
	}

	private void group(BulkHits bulk, List<Made> made, List<Long> indexed, Document source, Folder folder, int count,
			IntFunction<String> names, String version, User author, String docClass, String kind, boolean recent,
			String matter, boolean privileged) {
		List<Long> ids = bulk.copies(source.getId(), folder, count, names);
		bulk.set(ids, HealdanConstants.ATTR_AUTHOR, Attribute.Type.USER, author.getUsername(), author.getId());
		bulk.set(ids, HealdanConstants.ATTR_DOCCLASS, Attribute.Type.STRING, docClass, null);
		bulk.set(ids, HealdanConstants.ATTR_CLIENT, Attribute.Type.STRING, "998", null);
		bulk.set(ids, HealdanConstants.ATTR_MATTER, Attribute.Type.STRING, matter, null);
		Timestamp edited = new Timestamp(System.currentTimeMillis() - (recent ? 0L : 60L * 24 * 60 * 60 * 1000));
		// The list shows and sorts the file version; CE's own version is moved on, as property edits move it. Edit Date is the
		// file's date (ld_date), so that is aged as well as the last-modified time
		for (long id : ids)
			jdbc().update("update ld_document set ld_lastmodified = ?, ld_date = ?, ld_fileversion = ?, ld_version = '50.0' where ld_id = ?",
					edited, edited, version, id);
		List<Long> numbers = List.copyOf(numbers(ids).values());
		for (int i = 0; i < count; i++)
			made.add(new Made(numbers.get(i), names.apply(i), version, edited, author.getUsername(), docClass, kind,
					recent, "998." + matter, privileged));
		indexed.addAll(ids);
	}

	/** The doc #s of what the clerk reads that the filter keeps, worked out by hand */
	private static Set<Long> byHand(List<Made> made, Predicate<Made> filter) {
		Set<Long> numbers = new HashSet<>();
		for (Made m : made)
			if (!m.privileged() && filter.test(m))
				numbers.add(m.docNumber());
		return numbers;
	}

	private static Set<Long> numbersOf(JsonNode page) {
		Set<Long> numbers = new HashSet<>();
		page.path("items").forEach(item -> numbers.add(item.path("docNumber").asLong()));
		return numbers;
	}

	@Test
	public void testFilters() throws Exception {
		List<Made> made = filtersLayout();
		String token = signIn(clerk);

		Map<String, Predicate<Made>> filters = new LinkedHashMap<>();
		filters.put("", m -> true);
		filters.put("&author=jclarke", m -> m.author().equals("jclarke"));
		filters.put("&class=Correspondence", m -> "Correspondence".equals(m.docClass()));
		filters.put("&author=jclarke&class=Correspondence",
				m -> m.author().equals("jclarke") && "Correspondence".equals(m.docClass()));
		filters.put("&type=pdf", m -> m.kind().equals("pdf"));
		filters.put("&type=word&type=excel", m -> m.kind().equals("word") || m.kind().equals("excel"));
		filters.put("&edited=30d", Made::recent);
		filters.put("&client=998", m -> true);
		filters.put("&client=999", m -> false);
		filters.put("&matter=998.2", m -> m.matter().equals("998.2"));
		filters.put("&matter=998.1", m -> m.matter().equals("998.1"));
		filters.put("&author=treeve&type=pdf&matter=998.1",
				m -> m.author().equals("treeve") && m.kind().equals("pdf") && m.matter().equals("998.1"));
		filters.put("&author=treeve&edited=30d", m -> m.author().equals("treeve") && m.recent());
		filters.put("&author=jclarke&author=treeve&class=Advice", m -> "Advice".equals(m.docClass()));
		for (Map.Entry<String, Predicate<Made>> filter : filters.entrySet()) {
			JsonNode page = page("q=harrierapi&limit=200" + filter.getKey(), token);
			Set<Long> expected = byHand(made, filter.getValue());
			assertEquals(filter.getKey(), expected, numbersOf(page));
			assertEquals(filter.getKey(), expected.size(), page.path("total").asLong());
			assertTrue(page.path("facets").isMissingNode());
		}
		assertEquals(22, byHand(made, m -> true).size());

		// Paged, filtered: the pages hold every match once
		Set<Long> paged = new HashSet<>();
		for (int offset = 0; offset < 15; offset += 4)
			paged.addAll(numbersOf(page("q=harrierapi&type=pdf&limit=4&offset=" + offset, token)));
		assertEquals(byHand(made, m -> m.kind().equals("pdf")), paged);

		// The other full-text scopes take them too
		assertEquals(byHand(made, m -> m.author().equals("jclarke")),
				numbersOf(page("scope=all&q=harrierapi&limit=200&author=jclarke", token)));
		assertEquals(0, page("scope=emails&q=harrierapi&author=jclarke", token).path("total").asLong());
	}

	@Test
	public void testFacetsCountOnlyWhatCanBeRead() throws Exception {
		filtersLayout();

		JsonNode facets = page("q=harrierapi&limit=1&facets=type,author,class,client,matter", signIn(clerk))
				.path("facets");
		assertEquals(Map.of("pdf", 15L, "word", 4L, "excel", 3L), counts(facets.path("type")));
		// Tom Reeve's 3 privileged documents aren't counted
		assertEquals(Map.of("treeve", 12L, "jclarke", 10L), counts(facets.path("author")));
		assertEquals("treeve treeve", facets.path("author").get(0).path("displayName").textValue());
		// The 3 with no Class stored are the Default Class's
		assertEquals(Map.of("Correspondence", 15L, "Advice", 4L, "Docs", 3L), counts(facets.path("class")));
		assertEquals(Map.of("998", 22L), counts(facets.path("client")));
		assertEquals(Map.of("998.1", 18L, "998.2", 4L), counts(facets.path("matter")));
		assertTrue(facets.path("partial").isMissingNode());

		// The admin reads the privileged folder
		JsonNode admin = page("q=harrierapi&limit=1&facets=author", signInAdmin()).path("facets");
		assertEquals(Map.of("treeve", 15L, "jclarke", 10L), counts(admin.path("author")));
		assertTrue(admin.path("type").isMissingNode());

		// A facet keeps its own options when one is ticked, and the others narrow
		JsonNode ticked = page("q=harrierapi&limit=1&author=jclarke&facets=type,author", signIn(clerk));
		assertEquals(10, ticked.path("total").asLong());
		assertEquals(Map.of("treeve", 12L, "jclarke", 10L), counts(ticked.path("facets").path("author")));
		assertEquals(Map.of("pdf", 6L, "word", 4L), counts(ticked.path("facets").path("type")));
	}

	/**
	 * The Client and Matter options are named only through a matter whose own
	 * folder the caller can read, the rule of {@code GET /matters/{id}}: a
	 * document the caller reads in it names nothing by itself.
	 */
	@Test
	public void testFacetsNameOnlyMattersTheCallerCanRead() throws Exception {
		filtersLayout();
		String query = "q=harrierapi&limit=1&facets=client,matter";

		JsonNode facets = page(query, signIn(clerk)).path("facets");
		assertEquals(Map.of("998", "998 \u2013 Healdan"), names(facets.path("client")));
		assertEquals(Map.of("998.1", "998.1 \u2013 Demo", "998.2", "998.2 \u2013 Other"), names(facets.path("matter")));

		// Matter 998.2's own folder is shut to the clerk, who still reads the documents inside it
		shut(otherWorkspace, otherDocuments);
		facets = page(query, signIn(clerk)).path("facets");
		assertEquals(Map.of("998.1", 18L, "998.2", 4L), counts(facets.path("matter")));
		assertEquals(Map.of("998", "998 \u2013 Healdan"), names(facets.path("client")));
		assertEquals(Map.of("998.1", "998.1 \u2013 Demo", "998.2", "998.2"), names(facets.path("matter")));

		// With no matter of the client readable, the client has no name either
		shut(workspace, documents);
		facets = page(query, signIn(clerk)).path("facets");
		assertEquals(Map.of("998", 22L), counts(facets.path("client")));
		assertEquals(Map.of("998", "998"), names(facets.path("client")));
		assertEquals(Map.of("998.1", "998.1", "998.2", "998.2"), names(facets.path("matter")));

		// The admin reads every folder
		facets = page(query, signInAdmin()).path("facets");
		assertEquals(Map.of("998", "998 \u2013 Healdan"), names(facets.path("client")));
		assertEquals("998.2 \u2013 Other", names(facets.path("matter")).get("998.2"));
	}

	/** A number no client or matter has any more shows as itself */
	@Test
	public void testFacetsShowANumberNothingHas() throws Exception {
		BulkHits bulk = new BulkHits();
		List<Long> indexed = new ArrayList<>();
		group(bulk, new ArrayList<>(), indexed, source(documents, "stray.pdf"), documents, 2, i -> "s-" + i + ".pdf",
				"1.0", fx.user("jclarke"), null, "pdf", true, "9", false);
		bulk.evict(indexed);
		bulk.index(indexed, "Notes on the harrierapi");

		JsonNode facets = page("q=harrierapi&limit=1&facets=client,matter", signIn(clerk)).path("facets");

		assertEquals(Map.of("998.9", "998.9"), names(facets.path("matter")));
		assertEquals(Map.of("998", "998 \u2013 Healdan"), names(facets.path("client")));
	}

	/**
	 * A matter whose own folder is deleted names nothing, as
	 * {@code GET /matters/{id}} shows nothing: neither itself nor, as the
	 * client's only matter, its client, even to the admin
	 */
	@Test
	public void testFacetsNameNoMatterWhoseFolderIsDeleted() throws Exception {
		Matter closed = fx.matter(fx.client(997, "Closing"), 1, "Closed", store, "Documents");
		BulkHits bulk = new BulkHits();
		List<Long> indexed = new ArrayList<>();
		group(bulk, new ArrayList<>(), indexed, source(documents, "stray.pdf"), documents, 2, i -> "s-" + i + ".pdf",
				"1.0", fx.user("jclarke"), null, "pdf", true, "1", false);
		bulk.set(indexed, HealdanConstants.ATTR_CLIENT, Attribute.Type.STRING, "997", null);
		bulk.evict(indexed);
		bulk.index(indexed, "Notes on the harrierapi");
		String query = "q=harrierapi&limit=1&facets=client,matter";

		JsonNode facets = page(query, signIn(clerk)).path("facets");
		assertEquals(Map.of("997", "997 \u2013 Closing"), names(facets.path("client")));
		assertEquals(Map.of("997.1", "997.1 \u2013 Closed"), names(facets.path("matter")));

		jdbc().update("update ld_folder set ld_deleted = 1 where ld_id = ?", closed.getFolderId());

		for (String token : List.of(signIn(clerk), signInAdmin())) {
			facets = page(query, token).path("facets");
			assertEquals(Map.of("997", "997"), names(facets.path("client")));
			assertEquals(Map.of("997.1", "997.1"), names(facets.path("matter")));
		}
	}

	/**
	 * Leaves a matter's own folder to the admin group alone, the folder inside
	 * it keeping the clerk's rights in security of its own
	 */
	private void shut(Folder workspace, Folder inside) throws Exception {
		Folder kept = FolderDAO.get().findById(inside.getId(), true);
		kept.setSecurityRef(null);
		FolderDAO.get().store(kept, fx.folderHistory(fx.admin()));
		fx.grant(kept, clerk.getUserGroup(), Permission.READ, Permission.WRITE, Permission.DOWNLOAD);

		Folder own = FolderDAO.get().findById(workspace.getId(), true);
		own.setSecurityRef(null);
		own.getAccessControlList().clear();
		FolderDAO.get().store(own, fx.folderHistory(fx.admin()));
		fx.grant(own, fx.admin().getUserGroup(), Permission.READ, Permission.WRITE);
	}

	private static Map<String, String> names(JsonNode options) {
		Map<String, String> names = new LinkedHashMap<>();
		options.forEach(option -> names.put(option.path("value").textValue(), option.path("displayName").textValue()));
		return names;
	}

	@Test
	public void testSortedAsAFolderIs() throws Exception {
		List<Made> made = new ArrayList<>(filtersLayout());
		made.removeIf(Made::privileged);
		Map<Long, Columns> columns = columnsOf(made);
		String token = signIn(clerk);

		// Each sort's key by hand, as the list columns spec's section 4.7 says; each Made's client is 998, Healdan,
		// and the fixture's users' first and last names are their usernames
		Map<String, Function<Made, List<Object>>> keys = new LinkedHashMap<>();
		keys.put("title", m -> parts(m.name().toLowerCase()));
		keys.put("docNumber", m -> parts(m.docNumber()));
		keys.put("version", m -> parts(Integer.parseInt(m.version().split("\\.")[0]),
				Integer.parseInt(m.version().split("\\.")[1])));
		keys.put("author", m -> parts((m.author() + " " + m.author()).toLowerCase()));
		keys.put("edited", m -> parts(m.edited()));
		keys.put("matter", m -> parts(998L, matterNumber(m)));
		keys.put("client", m -> parts("healdan"));
		keys.put("location",
				m -> parts(columns.get(m.docNumber()).folder().toLowerCase(), 998L, matterNumber(m)));
		keys.put("filed", m -> parts(columns.get(m.docNumber()).filed()));
		keys.put("size", m -> parts(columns.get(m.docNumber()).size()));
		// The File Type filter's names, A to Z, then the type, ignoring case: here the file name's extension, which
		// BulkHits.copies gives each copy as its type, lower-cased
		List<String> typeNames = List.of("email", "excel", "opendocument", "other", "pdf", "picture", "powerpoint",
				"word");
		keys.put("type", m -> parts(typeNames.indexOf(m.kind()),
				m.name().substring(m.name().lastIndexOf('.') + 1).toLowerCase(Locale.ROOT)));
		keys.put("class", m -> parts(lowerOrNone(m.docClass())));
		keys.put("subclass", m -> parts(lowerOrNone(columns.get(m.docNumber()).subclass())));
		keys.put("typist", m -> {
			String typist = columns.get(m.docNumber()).typist();
			return parts(typist == null ? null : (typist + " " + typist).toLowerCase());
		});
		// An email's alone: the layout has none, so the From, To and Sent each document holds sort as none, and
		// every document ties, as its row's email is null
		keys.put("from", m -> parts(emailOnly(m, lowerOrNone(columns.get(m.docNumber()).from()))));
		keys.put("to", m -> parts(emailOnly(m, lowerOrNone(columns.get(m.docNumber()).to()))));
		keys.put("sent", m -> parts(emailOnly(m, columns.get(m.docNumber()).sent())));
		assertTrue(made.stream().noneMatch(m -> m.kind().equals("email")));
		// Every sort the API takes
		assertEquals(Filters.SORTS.keySet(), keys.keySet());

		for (Map.Entry<String, Function<Made, List<Object>>> sort : keys.entrySet())
			for (String order : new String[] { "asc", "desc" }) {
				Comparator<Made> byHand = byKey(sort.getValue(), "desc".equals(order));
				List<Long> expected = made.stream().sorted(byHand).map(Made::docNumber).toList();
				String query = "q=harrierapi&sort=" + sort.getKey() + "&order=" + order;
				JsonNode page = page(query + "&limit=200", token);
				assertEquals(query, expected, docNumbers(page.path("items")));
				assertEquals(query, 22, page.path("total").asLong());
				// Paged, one order
				assertEquals(query, expected, paged(query, 5, token));
			}

		// No order is ascending; a filter and a sort together
		JsonNode titles = page("q=harrierapi&sort=title&type=pdf&limit=200", token);
		assertEquals(made.stream().filter(m -> m.kind().equals("pdf")).sorted(byKey(keys.get("title"), false))
				.map(Made::docNumber).toList(), docNumbers(titles.path("items")));
		assertEquals(15, titles.path("total").asLong());

		// The relevance order without a sort, and counts with one
		assertEquals(22, page("q=harrierapi&limit=200", token).path("total").asLong());
		JsonNode counted = page("q=harrierapi&sort=edited&order=desc&limit=1&facets=type", token);
		assertEquals(Map.of("pdf", 15L, "word", 4L, "excel", 3L), counts(counted.path("facets").path("type")));
	}

	/** A sort key's parts, any of which may be null */
	private static List<Object> parts(Object... parts) {
		return Arrays.asList(parts);
	}

	/** The text in lower case; null for none, and for a blank one, which a list shows as none */
	private static String lowerOrNone(String text) {
		return StringUtils.isBlank(text) ? null : text.toLowerCase();
	}

	/** An email's value; none for a document that isn't an email */
	private static Object emailOnly(Made made, Object value) {
		return made.kind().equals("email") ? value : null;
	}

	private static long matterNumber(Made made) {
		return Long.parseLong(made.matter().substring(made.matter().indexOf('.') + 1));
	}

	/**
	 * As FolderListing orders: part by part, one with no value after one with
	 * a value either way, the others in the direction given; then the doc #,
	 * which follows the id here, in the same direction
	 */
	@SuppressWarnings({ "unchecked", "rawtypes" })
	private static Comparator<Made> byKey(Function<Made, List<Object>> key, boolean descending) {
		int sign = descending ? -1 : 1;
		return (x, y) -> {
			List<Object> a = key.apply(x);
			List<Object> b = key.apply(y);
			for (int i = 0; i < a.size(); i++) {
				Object p = a.get(i);
				Object q = b.get(i);
				if (p == null || q == null) {
					if (p != q)
						return p == null ? 1 : -1;
					continue;
				}
				int order = ((Comparable) p).compareTo(q);
				if (order != 0)
					return sign * order;
			}
			return sign * Long.compare(x.docNumber(), y.docNumber());
		};
	}

	/** What a document of the filters' layout shows in the columns {@link Made} doesn't hold */
	private record Columns(String folder, Timestamp filed, Long size, String subclass, String typist, String from,
			String to, Timestamp sent) {
	}

	/**
	 * Gives the filters' layout's documents a date filed, a size, a Subclass,
	 * a Typist, a From, a To and a Sent, by their place in the list, so that
	 * some tie and, but for the date filed and the size, some have none (no
	 * value, or a blank one)
	 *
	 * @return what each now has, by doc #
	 */
	private Map<Long, Columns> columnsOf(List<Made> made) throws Exception {
		List<User> typists = Arrays.asList(UserDAO.get().findByUsername("jclarke"),
				UserDAO.get().findByUsername("treeve"), null);
		List<String> subclasses = Arrays.asList("Memo", "advice", null, "memo", " ");
		List<String> froms = Arrays.asList("Zed <zed@example.com>", "amy@example.com", null, "Amy@example.com");
		List<String> tos = Arrays.asList(null, "board@example.com", "Board@example.com", "team@example.com",
				"alice@example.com", "");
		LocalDateTime start = LocalDateTime.of(2026, 1, 1, 9, 0);
		BulkHits bulk = new BulkHits();
		Map<Long, Columns> columns = new HashMap<>();
		for (int i = 0; i < made.size(); i++) {
			long number = made.get(i).docNumber();
			long id = jdbc().queryForObject("select ld_id from ld_document where ld_customid = ?", Long.class,
					Long.toString(number));
			String folder = jdbc().queryForObject(
					"select f.ld_name from ld_document d join ld_folder f on f.ld_id = d.ld_folderid where d.ld_id = ?",
					String.class, id);
			Timestamp filed = Timestamp.valueOf(start.plusDays(i % 5));
			// Never none: CE's documents hold the size in a primitive, which a NULL can't be loaded into
			Long size = 100L * (i % 3);
			jdbc().update("update ld_document set ld_creation = ?, ld_filesize = ? where ld_id = ?", filed, size, id);
			User typist = typists.get(i % typists.size());
			Columns these = new Columns(folder, filed, size, subclasses.get(i % subclasses.size()),
					typist == null ? null : typist.getUsername(), froms.get(i % froms.size()), tos.get(i % tos.size()),
					i % 3 == 0 ? null : Timestamp.valueOf(start.plusHours(i % 4)));
			List<Long> one = List.of(id);
			bulk.set(one, HealdanConstants.ATTR_DOCSUBCLASS, Attribute.Type.STRING, these.subclass(), null);
			bulk.set(one, HealdanConstants.ATTR_TYPIST, Attribute.Type.USER, these.typist(),
					typist == null ? null : typist.getId());
			bulk.set(one, HealdanConstants.ATTR_EMAILFROM, Attribute.Type.STRING, these.from(), null);
			bulk.set(one, HealdanConstants.ATTR_EMAILTO, Attribute.Type.STRING, these.to(), null);
			bulk.set(one, HealdanConstants.ATTR_EMAILSENT, Attribute.Type.DATE, null, null);
			jdbc().update("update ld_document_ext set ld_datevalue = ? where ld_docid = ? and ld_name = ?",
					these.sent(), id, HealdanConstants.ATTR_EMAILSENT);
			bulk.evict(one);
			columns.put(number, these);
		}
		return columns;
	}

	private static Map<String, Long> counts(JsonNode options) {
		Map<String, Long> counts = new LinkedHashMap<>();
		options.forEach(option -> counts.put(option.path("value").textValue(), option.path("count").asLong()));
		return counts;
	}

	@Test
	public void testEditDateFiltersFollowTheZoneGiven() throws Exception {
		// M6 R90: the days are the person's, whose zone the app sends; without one, the server's
		ZoneId server = ZoneId.systemDefault();
		ZoneId far = ZoneMoments.far();
		Instant between = ZoneMoments.onDifferentDays(server, far);
		Instant today = ZoneMoments.todayInOneOnly(server, far);
		Document late = file("late.docx", "Notes on the gyrfalconapi");
		Document recent = file("recent.docx", "Notes on the gyrfalconapi");
		jdbc().update("update ld_document set ld_date = ? where ld_id = ?", Timestamp.from(between), late.getId());
		jdbc().update("update ld_document set ld_date = ? where ld_id = ?", Timestamp.from(today), recent.getId());
		DocumentDAO.get().evict(Document.class, late.getId());
		DocumentDAO.get().evict(Document.class, recent.getId());
		String token = signIn(clerk);
		String q = "q=gyrfalconapi&";
		String here = ZoneMoments.day(between, server);
		String there = ZoneMoments.day(between, far);
		assertNotEquals(here, there);

		// Between: the day it falls on in each zone
		Set<Long> lateOnly = Set.of(number(late));
		assertEquals(lateOnly, numbersOf(page(q + "from=" + here + "&to=" + here, token)));
		assertEquals(Set.of(), numbersOf(page(q + "from=" + here + "&to=" + here + ZoneMoments.param(far), token)));
		assertEquals(lateOnly, numbersOf(page(q + "from=" + there + "&to=" + there + ZoneMoments.param(far), token)));

		// Today: what is today in one zone is yesterday in the other
		boolean todayHere = ZoneMoments.today(today, server);
		assertNotEquals(todayHere, ZoneMoments.today(today, far));
		Set<Long> recentOnly = Set.of(number(recent));
		assertEquals(todayHere ? recentOnly : Set.of(), numbersOf(page(q + "edited=today", token)));
		assertEquals(todayHere ? Set.of() : recentOnly, numbersOf(page(q + "edited=today" + ZoneMoments.param(far), token)));
		// The counts take the zone too
		assertEquals(todayHere ? 0 : 1, page(q + "edited=today&facets=type" + ZoneMoments.param(far), token)
				.path("total").asLong());
	}

	@Test
	public void testFiltersAndFacetsRefused() {
		String token = signIn(clerk);
		for (String query : new String[] { "scope=folders&q=docu&author=jclarke", "scope=matters&q=998&facets=type",
				"scope=clients&q=healdan&type=pdf", "q=x&type=folder", "q=x&type=spreadsheet", "q=x&matter=998",
				"q=x&client=ABC", "q=x&facets=size", "q=x&edited=week", "q=x&edited=7d&from=2026-01-01",
				"q=x&from=2026-02-01&to=2026-01-01", "q=x&author=", "q=x&order=desc", "q=x&sort=colour",
				"q=x&sort=title&order=up", "scope=folders&q=docu&sort=client", "scope=folders&q=docu&sort=colour",
				"scope=folders&q=docu&sort=title&order=up", "scope=matters&q=998&sort=docNumber",
				"scope=matters&q=998&sort=title", "scope=clients&q=healdan&sort=matter",
				"scope=clients&q=healdan&order=asc", "q=x&zone=Mars/Olympus", "q=x&from=2026-01-01&zone=%2B99:00",
				"scope=folders&q=docu&zone=Nowhere" }) {
			ApiResponse response = get("/api/v1/search?" + query).token(token).send();
			assertEquals(query + " " + response, 400, response.status());
			assertEquals("bad-request", response.code());
		}
	}

	@Test
	public void testDocNumberCounts() throws Exception {
		Document d = file("counted.docx", "Counted");

		JsonNode page = page("q=%23" + number(d) + "&facets=type", signIn(clerk));
		assertEquals(1, page.path("total").asLong());
		assertEquals(Map.of("word", 1L), counts(page.path("facets").path("type")));
		assertEquals(0, page("q=%23" + number(d) + "&type=pdf", signIn(clerk)).path("total").asLong());
		assertFalse(page.path("facets").has("partial"));
	}
}
