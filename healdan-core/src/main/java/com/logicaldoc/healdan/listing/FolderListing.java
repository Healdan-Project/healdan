// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.listing;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.IntStream;

import javax.sql.DataSource;

import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import com.logicaldoc.core.PersistenceException;
import com.logicaldoc.core.folder.Folder;
import com.logicaldoc.core.folder.FolderDAO;
import com.logicaldoc.core.metadata.Attribute;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.healdan.HealdanConstants;
import com.logicaldoc.healdan.listing.ListingQuery.Sort;
import com.logicaldoc.healdan.profile.PropertyColumn;
import com.logicaldoc.healdan.profile.PropertyScope;
import com.logicaldoc.healdan.security.AccessChecks;
import com.logicaldoc.healdan.security.FolderReads;
import com.logicaldoc.util.spring.Context;

/**
 * A folder's documents paged, sorted, filtered and counted in the database
 * (M6 spec sections 9.2 and 9.5), so a page reads only its own rows.
 * <p>
 * It shows what {@link AccessChecks#readableDocuments} would, restated in
 * SQL: the folder's READ asked once; a document whose own ACL rows for the
 * user's groups grant anything is read if they grant READ, any other takes
 * its folder's answer, and an administrator reads all; it must be published
 * now, unless the user {@link AccessChecks#seesUnpublished sees unpublished
 * documents}; deleted documents never show. Besides, as the API's lists
 * decide, a document shows only with a doc # of 1 to 18 digits
 * ({@link ListingSql#isDocNumber}). The tests compare it with
 * {@code readableDocuments}: a change to one is a change to the other.
 * <p>
 * Author, Typist, Class, Subclass, Client, Matter, From, To and Sent are the
 * document's own properties ({@code ld_document_ext}); Client sorts by the
 * name of the client whose number it holds. File Type is the document's
 * extension, and Location its folder's name. A document with no Class stored
 * is filtered and counted as one of the Default Class. A listing also sorts by a custom
 * property, and filters and counts by any number of them, whose hidden values
 * ({@link PropertyScope}) count as none.
 */
@Component
public class FolderListing {

	/** The most ids {@link #page(List, ListingQuery)} and {@link #facets(List, ListingQuery, Set)} take */
	public static final int MAX_IDS = 1000;

	/** The most ids {@link #sortedPage} takes: a search's window, sorted in one query */
	public static final int MAX_SORTED_IDS = 10000;

	/** The documents' properties a listing sorts, filters or counts by, and the aliases they join as */
	private static final String AUTHOR = "ax";

	private static final String CLASS = "cx";

	private static final String CLIENT = "clx";

	private static final String MATTER = "mx";

	private static final String SUBCLASS = "scx";

	private static final String TYPIST = "tx";

	private static final String FROM = "fmx";

	private static final String TO = "tox";

	private static final String SENT = "snx";

	/** The Author's user */
	private static final String AUTHOR_USER = "au";

	/** The Typist's user */
	private static final String TYPIST_USER = "tu";

	/** The custom property sorted or counted by */
	private static final String PROPERTY = "px";

	/** The person it holds */
	private static final String PROPERTY_USER = "pu";

	/** What a custom property filtered by joins as, before its place among the filters */
	private static final String PROPERTY_FILTER = "pf";

	/** The client whose number the Client property holds */
	private static final String CLIENT_ROW = "c";

	/** The document's folder */
	private static final String FOLDER = "f";

	/** The most digits of a client's number or a matter's that sort as a number, as the filters take them */
	private static final int NUMBER_DIGITS = 18;

	/**
	 * Every character Java counts as whitespace ({@link Character#isWhitespace}), as SQL text: what
	 * {@code StringUtils.isBlank} looks for, where a plain {@code btrim} takes off spaces alone
	 */
	private static final String WHITESPACE = "concat(%s)".formatted(IntStream.rangeClosed(1, Character.MAX_VALUE)
			.filter(Character::isWhitespace).mapToObj(c -> "chr(" + c + ")").collect(Collectors.joining(", ")));

	/** An ACL row {@code a} is one of the user's groups' */
	private static final String USER_GROUPS = "a.ld_groupid in (select g.ld_groupid from ld_usergroup g where g.ld_userid = :user)";

	private final NamedParameterJdbcTemplate jdbc;

	@Autowired
	public FolderListing(DataSource dataSource) {
		this.jdbc = new NamedParameterJdbcTemplate(dataSource);
	}

	/**
	 * @return the bean
	 */
	public static FolderListing get() {
		return Context.get(FolderListing.class);
	}

	/**
	 * @param folder the folder
	 * @param user who looks, with its groups
	 * @param query the order, by a column or by a custom property, the
	 *        filters and the page; none is by title
	 * @return the page of the folder's documents the user may read, and how
	 *         many of them pass the filters
	 * @throws PersistenceException error at data layer
	 */
	public ListedPage page(Folder folder, User user, ListingQuery query) throws PersistenceException {
		return pageOf(readable(folder, user), query);
	}

	/**
	 * @return the scope's page, sorted and paged in one query, and how many of
	 *         its documents pass the filters
	 */
	private ListedPage pageOf(Scope scope, ListingQuery query) {
		List<Long> ids = List.of();
		if (query.limit() > 0) {
			Select select = new Select(scope, query);
			String order = query.property() != null ? order(propertyKey(select, query.property()), query.descending())
					: order(select, query.sort() != null ? query.sort() : Sort.TITLE, query.descending());
			select.params.addValue("limit", query.limit()).addValue("offset", query.offset());
			ids = jdbc.queryForList("select d.ld_id" + select.from() + order + ListingSql.PAGE, select.params,
					Long.class);
		}

		// A page that isn't full, and isn't past the end, says the total itself
		long total;
		if (query.limit() > 0 && ids.size() < query.limit() && (!ids.isEmpty() || query.offset() == 0))
			total = (long) query.offset() + ids.size();
		else {
			Select select = new Select(scope, query);
			total = jdbc.queryForObject("select count(*)" + select.from(), select.params, Long.class);
		}
		return new ListedPage(ids, total);
	}

	/**
	 * @param folder the folder
	 * @param user who looks, with its groups
	 * @param query the filters; the order and the page don't matter
	 * @param which the facets to count ({@link Facets#NAMES})
	 * @return the counts over the folder's documents the user may read; each
	 *         facet applies every filter but its own, so its options stay as
	 *         they were when one is ticked
	 * @throws PersistenceException error at data layer
	 * @throws IllegalArgumentException for an unknown facet
	 */
	public Facets facets(Folder folder, User user, ListingQuery query, Set<String> which)
			throws PersistenceException {
		Facets.check(which);
		return facets(readable(folder, user), query, which);
	}

	/**
	 * For documents already known to be readable, such as a search folder's.
	 * They are checked for nothing else but deletion and a doc #: for ids from
	 * anywhere else, {@link #page(List, User, ListingQuery)} applies the read
	 * rule.
	 *
	 * @param docIds the documents, in their order; at most {@link #MAX_IDS}
	 * @param query the order, the filters and the page; with neither a
	 *        sort nor a property, the order given is kept, reversed when
	 *        descending
	 * @return the page of the documents that pass the filters, and how many
	 *         pass them
	 */
	public ListedPage page(List<Long> docIds, ListingQuery query) {
		if (docIds.isEmpty())
			return new ListedPage(List.of(), 0);
		return page(ids(docIds), docIds, query);
	}

	private ListedPage page(Scope scope, List<Long> docIds, ListingQuery query) {
		if (query.property() != null)
			return pageOf(scope, query);
		Select select = new Select(scope, query);
		String order = query.sort() == null ? "" : order(select, query.sort(), query.descending());
		List<Long> passed = jdbc.queryForList("select d.ld_id" + select.from() + order, select.params, Long.class);
		if (query.sort() == null) {
			Set<Long> kept = new HashSet<>(passed);
			passed = new ArrayList<>(docIds.stream().filter(kept::contains).distinct().toList());
			if (query.descending())
				Collections.reverse(passed);
		}
		int from = Math.min(query.offset(), passed.size());
		int to = (int) Math.min((long) query.offset() + query.limit(), passed.size());
		return new ListedPage(passed.subList(from, to), passed.size());
	}

	/**
	 * As {@link #facets(Folder, User, ListingQuery, Set)}, for documents
	 * already known to be readable; for ids from anywhere else,
	 * {@link #facets(List, User, ListingQuery, Set)} applies the read rule.
	 *
	 * @param docIds the documents; at most {@link #MAX_IDS}
	 * @param query the filters
	 * @param which the facets to count
	 * @return the counts
	 */
	public Facets facets(List<Long> docIds, ListingQuery query, Set<String> which) {
		Facets.check(which);
		if (docIds.isEmpty()) {
			Map<String, Map<String, Long>> none = new LinkedHashMap<>();
			for (String facet : Facets.NAMES)
				if (which.contains(facet))
					none.put(facet, Map.of());
			return new Facets(none);
		}
		return facets(ids(docIds), query, which);
	}

	/**
	 * As {@link #page(List, ListingQuery)}, for documents anywhere, applying
	 * the read rule again: a document the user can't read, or that is deleted
	 * or not published to the user, is left out, whoever passed it in.
	 *
	 * @param docIds the documents, in their order; at most {@link #MAX_IDS}
	 * @param user who looks, with its groups
	 * @param query the order, the filters and the page; with neither a
	 *        sort nor a property, the order given is kept, reversed when
	 *        descending
	 * @return the page of the documents that the user may read and that pass
	 *         the filters, and how many do
	 * @throws PersistenceException error at data layer
	 */
	public ListedPage page(List<Long> docIds, User user, ListingQuery query) throws PersistenceException {
		return page(docIds, new FolderReads(user), query);
	}

	/**
	 * As {@link #page(List, User, ListingQuery)}, asking each folder's READ
	 * only if the caller's {@link FolderReads} doesn't know it yet
	 *
	 * @param docIds the documents, in their order; at most {@link #MAX_IDS}
	 * @param reads who looks, and the folders' READ known so far
	 * @param query the order, the filters and the page
	 * @return the page, and how many pass
	 * @throws PersistenceException error at data layer
	 */
	public ListedPage page(List<Long> docIds, FolderReads reads, ListingQuery query) throws PersistenceException {
		if (docIds.isEmpty())
			return new ListedPage(List.of(), 0);
		return page(readable(docIds, reads, MAX_IDS), docIds, query);
	}

	/**
	 * A page of documents anywhere, sorted, filtered and paged in one query,
	 * applying the read rule as {@link #page(List, User, ListingQuery)} does:
	 * a search's window sorted by a column or by a custom property.
	 *
	 * @param docIds the documents; at most {@link #MAX_SORTED_IDS}
	 * @param reads who looks, and the folders' READ known so far
	 * @param query the order, which must be set, the filters and the page
	 * @return the page of the documents the user may read that pass the
	 *         filters, in the order asked, and how many pass
	 * @throws PersistenceException error at data layer
	 * @throws IllegalArgumentException with neither a sort nor a property to
	 *         sort by, or too many ids
	 */
	public ListedPage sortedPage(List<Long> docIds, FolderReads reads, ListingQuery query)
			throws PersistenceException {
		if (query.sort() == null && query.property() == null)
			throw new IllegalArgumentException("A sorted page needs a sort or a property");
		if (docIds.isEmpty())
			return new ListedPage(List.of(), 0);
		return pageOf(readable(docIds, reads, MAX_SORTED_IDS), query);
	}

	/**
	 * As {@link #facets(List, ListingQuery, Set)}, for documents anywhere,
	 * applying the read rule again, as {@link #page(List, User, ListingQuery)}
	 * does.
	 *
	 * @param docIds the documents; at most {@link #MAX_IDS}
	 * @param user who looks, with its groups
	 * @param query the filters
	 * @param which the facets to count
	 * @return the counts over the documents the user may read
	 * @throws PersistenceException error at data layer
	 * @throws IllegalArgumentException for an unknown facet
	 */
	public Facets facets(List<Long> docIds, User user, ListingQuery query, Set<String> which)
			throws PersistenceException {
		return facets(docIds, new FolderReads(user), query, which);
	}

	/**
	 * As {@link #facets(List, User, ListingQuery, Set)}, asking each folder's
	 * READ only if the caller's {@link FolderReads} doesn't know it yet
	 *
	 * @param docIds the documents; at most {@link #MAX_IDS}
	 * @param reads who looks, and the folders' READ known so far
	 * @param query the filters
	 * @param which the facets to count
	 * @return the counts over the documents the user may read
	 * @throws PersistenceException error at data layer
	 */
	public Facets facets(List<Long> docIds, FolderReads reads, ListingQuery query, Set<String> which)
			throws PersistenceException {
		Facets.check(which);
		if (docIds.isEmpty())
			return facets(List.of(), query, which);
		return facets(readable(docIds, reads, MAX_IDS), query, which);
	}

	private Facets facets(Scope scope, ListingQuery query, Set<String> which) {
		Map<String, Map<String, Long>> counts = new LinkedHashMap<>();
		Map<String, Long> authorUsers = new HashMap<>();
		for (String facet : Facets.NAMES)
			if (which.contains(facet))
				counts.put(facet, count(scope, query.without(facet), facet, authorUsers));
		return new Facets(counts, authorUsers);
	}

	/**
	 * @param authorUsers where the Author facet puts each option's user, by
	 *        the property's user id, as {@link DocumentAuthors} reads it
	 */
	private Map<String, Long> count(Scope scope, ListingQuery query, String facet, Map<String, Long> authorUsers) {
		Select select = new Select(scope, query);
		Map<String, Long> counts = new HashMap<>();
		if (Facets.AUTHOR.equals(facet)) {
			// The user by the property's id, as the rows and the sort by Author name them, not by the kept username
			select.join(AUTHOR, HealdanConstants.ATTR_AUTHOR);
			select.joinUser(AUTHOR_USER, AUTHOR);
			select.where.add(AUTHOR + ".ld_stringvalue is not null");
			jdbc.query("select %1$s.ld_stringvalue, max(%2$s.ld_id), count(*)%3$s group by %1$s.ld_stringvalue"
					.formatted(AUTHOR, AUTHOR_USER, select.from()), select.params, rs -> {
						String value = rs.getString(1);
						if (StringUtils.isBlank(value))
							return;
						counts.merge(value, rs.getLong(3), Long::sum);
						long user = rs.getLong(2);
						if (!rs.wasNull())
							authorUsers.putIfAbsent(value, user);
					});
		} else if (Facets.TYPE.equals(facet)) {
			// Counted by extension, then added up by kind
			jdbc.query("select lower(d.ld_type), count(*)" + select.from() + " group by lower(d.ld_type)",
					select.params, rs -> {
						counts.merge(FileKinds.of(rs.getString(1)), rs.getLong(2), Long::sum);
					});
		} else if (Facets.MATTER.equals(facet)) {
			select.join(CLIENT, HealdanConstants.ATTR_CLIENT);
			select.join(MATTER, HealdanConstants.ATTR_MATTER);
			select.where.add(CLIENT + ".ld_stringvalue is not null and " + MATTER + ".ld_stringvalue is not null");
			jdbc.query("select %1$s.ld_stringvalue, %2$s.ld_stringvalue, count(*)%3$s group by %1$s.ld_stringvalue, %2$s.ld_stringvalue"
					.formatted(CLIENT, MATTER, select.from()), select.params, rs -> {
						String client = rs.getString(1);
						String matter = rs.getString(2);
						if (StringUtils.isNotBlank(client) && StringUtils.isNotBlank(matter))
							counts.merge(client + "." + matter, rs.getLong(3), Long::sum);
					});
		} else if (Facets.CLASS.equals(facet)) {
			// Read before the query, so that the two never hold a connection each
			String defaultClass = PropertyScope.get().classOf(null);
			select.join(CLASS, HealdanConstants.ATTR_DOCCLASS);
			jdbc.query("select %1$s.ld_stringvalue, count(*)%2$s group by %1$s.ld_stringvalue".formatted(CLASS,
					select.from()), select.params, rs -> {
						// None stored is the Default Class, as the filter takes it
						counts.merge(StringUtils.defaultIfBlank(rs.getString(1), defaultClass), rs.getLong(2),
								Long::sum);
					});
		} else {
			String alias = select.join(CLIENT, HealdanConstants.ATTR_CLIENT);
			select.where.add(alias + ".ld_stringvalue is not null");
			jdbc.query("select %1$s.ld_stringvalue, count(*)%2$s group by %1$s.ld_stringvalue".formatted(alias,
					select.from()), select.params, rs -> {
						String value = rs.getString(1);
						if (StringUtils.isNotBlank(value))
							counts.merge(value, rs.getLong(2), Long::sum);
					});
		}
		return counts;
	}

	/**
	 * @param folder the folder
	 * @param user who looks, with its groups
	 * @param query the filters; the order and the page don't matter
	 * @param properties the custom properties to count, each a List, a Person
	 *        or a Yes or No
	 * @return by column id, in the order given, the counts over the folder's
	 *         documents the user may read; each property applies every filter
	 *         but its own, as {@link #facets(Folder, User, ListingQuery, Set)}
	 *         does
	 * @throws PersistenceException error at data layer
	 * @throws IllegalArgumentException for a property of another kind
	 */
	public Map<String, PropertyCounts> propertyCounts(Folder folder, User user, ListingQuery query,
			List<PropertyColumn> properties) throws PersistenceException {
		checkOptions(properties);
		if (properties.isEmpty())
			return new LinkedHashMap<>();
		return propertyCounts(List.of(readable(folder, user)), query, properties);
	}

	/**
	 * As {@link #propertyCounts(Folder, User, ListingQuery, List)}, for
	 * documents anywhere, such as a search's hits, applying the read rule as
	 * {@link #facets(List, FolderReads, ListingQuery, Set)} does. They are
	 * counted {@link #MAX_IDS} at a time and added up.
	 *
	 * @param docIds the documents, any number of them; repeats count once
	 * @param reads who looks, and the folders' READ known so far
	 * @param query the filters
	 * @param properties the custom properties to count
	 * @return by column id, in the order given, the counts over the documents
	 *         the user may read
	 * @throws PersistenceException error at data layer
	 * @throws IllegalArgumentException for a property of another kind
	 */
	public Map<String, PropertyCounts> propertyCounts(List<Long> docIds, FolderReads reads, ListingQuery query,
			List<PropertyColumn> properties) throws PersistenceException {
		checkOptions(properties);
		if (properties.isEmpty())
			return new LinkedHashMap<>();
		List<Long> ids = new ArrayList<>(new LinkedHashSet<>(docIds));
		List<Scope> chunks = new ArrayList<>();
		for (int from = 0; from < ids.size(); from += MAX_IDS)
			chunks.add(readable(ids.subList(from, Math.min(from + MAX_IDS, ids.size())), reads, MAX_IDS));
		return propertyCounts(chunks, query, properties);
	}

	/** @param scopes the documents, none of them in two scopes */
	private Map<String, PropertyCounts> propertyCounts(List<Scope> scopes, ListingQuery query,
			List<PropertyColumn> properties) {
		Map<String, PropertyCounts> counts = new LinkedHashMap<>();
		for (PropertyColumn property : properties) {
			ListingQuery others = query.withoutProperty(property.id());
			PropertyCounts sum = new PropertyCounts(Map.of(), 0, Map.of());
			for (Scope scope : scopes)
				sum = sum.plus(count(scope, others, property));
			counts.put(property.id(), sum);
		}
		return counts;
	}

	/** Refuses a property that has no options to count */
	private static void checkOptions(List<PropertyColumn> properties) {
		for (PropertyColumn property : properties) {
			boolean ticks = switch (property.type()) {
			case STRING -> property.list();
			case USER, BOOLEAN -> true;
			default -> false;
			};
			if (!ticks)
				throw new IllegalArgumentException("%s has no options to count".formatted(property.id()));
		}
	}

	/**
	 * Groups the documents by the value {@link #property} filters by
	 */
	private PropertyCounts count(Scope scope, ListingQuery query, PropertyColumn property) {
		Select select = new Select(scope, query);
		select.joinProperty(PROPERTY, property, "countclasses");
		String value = PROPERTY + ".ld_stringvalue";
		String userId = "null";
		if (property.type() == Attribute.Type.BOOLEAN)
			value = "case %s.ld_intvalue when 1 then '%s' when 0 then '%s' end".formatted(PROPERTY, PropertyFilter.YES,
					PropertyFilter.NO);
		else if (property.type() == Attribute.Type.USER) {
			select.joinUser(PROPERTY_USER, PROPERTY);
			userId = "max(%s.ld_id)".formatted(PROPERTY_USER);
		}
		Map<String, Long> options = new HashMap<>();
		Map<String, Long> users = new HashMap<>();
		long[] none = new long[1];
		jdbc.query("select %s, count(*), %s%s group by 1".formatted(value, userId, select.from()), select.params,
				rs -> {
					String option = rs.getString(1);
					if (StringUtils.isBlank(option)) {
						none[0] += rs.getLong(2);
						return;
					}
					options.put(option, rs.getLong(2));
					long id = rs.getLong(3);
					if (!rs.wasNull())
						users.put(option, id);
				});
		return new PropertyCounts(options, none[0], users);
	}

	/**
	 * The documents of the folder the user may read, as
	 * {@link AccessChecks#readableDocuments} decides, with a doc #
	 */
	private static Scope readable(Folder folder, User user) throws PersistenceException {
		boolean admin = user.isAdmin();
		// Asked once, as readableDocuments asks it
		boolean folderRead = admin || FolderDAO.get().isReadAllowed(folder.getId(), user.getId());
		boolean seesUnpublished = AccessChecks.seesUnpublished(user);
		long folderId = folder.getId();
		long userId = user.getId();
		return select -> {
			select.where.add("d.ld_folderid = :folder");
			select.where.add("d.ld_deleted = 0");
			// A legacy shortcut is no document of its own: the API answers 404 for its doc #
			select.where.add("d.ld_docref is null");
			select.where.add(ListingSql.isDocNumber("d"));
			select.params.addValue("folder", folderId);
			if (!seesUnpublished)
				published(select);
			if (!admin) {
				// The user's own ACL rows that grant anything decide, by READ; with none, the folder does
				select.where.add(folderRead ? "(%s or not %s)".formatted(reading(), granting())
						: "(%s and %s)".formatted(granting(), reading()));
				select.params.addValue("user", userId);
			}
		};
	}

	/**
	 * Documents given by id, anywhere, that the user may read: the rule of
	 * {@link #readable(Folder, User)}, with each document's folder's READ asked
	 * once per folder. With {@code R} for "a row of the user's groups grants
	 * READ" and {@code G} for "a row of theirs grants anything", R implies G,
	 * so that rule, {@code R or not G} in a readable folder and {@code G and R}
	 * in another, is {@code R or (the folder is readable and not G)}.
	 */
	private Scope readable(List<Long> docIds, FolderReads reads, int max) throws PersistenceException {
		Scope listed = ids(docIds, max);
		User user = reads.user();
		boolean admin = user.isAdmin();
		boolean seesUnpublished = AccessChecks.seesUnpublished(user);
		List<Long> readFolders = new ArrayList<>();
		if (!admin) {
			MapSqlParameterSource params = new MapSqlParameterSource("ids", List.copyOf(new TreeSet<>(docIds)));
			for (Long folderId : jdbc.queryForList("select distinct ld_folderid from ld_document where ld_id in (:ids)",
					params, Long.class))
				if (reads.readable(folderId))
					readFolders.add(folderId);
		}
		long userId = user.getId();
		return select -> {
			listed.apply(select);
			if (!seesUnpublished)
				published(select);
			if (!admin) {
				select.where.add(readFolders.isEmpty() ? reading()
						: "(%s or (d.ld_folderid in (:readfolders) and not %s))".formatted(reading(), granting()));
				if (!readFolders.isEmpty())
					select.params.addValue("readfolders", readFolders);
				select.params.addValue("user", userId);
			}
		};
	}

	/** Document.isPublishing */
	private static void published(Select select) {
		select.where.add("""
				d.ld_published = 1
				and (d.ld_startpublishing is null or d.ld_startpublishing <= :now)
				and (d.ld_stoppublishing is null or d.ld_stoppublishing > :now)""");
		select.params.addValue("now", new Timestamp(System.currentTimeMillis()));
	}

	/** Some own ACL row of the user's groups grants anything */
	private static String granting() {
		return "exists (select 1 from ld_document_acl a where a.ld_docid = d.ld_id and %s and (%s) > 0)"
				.formatted(USER_GROUPS, AccessChecks.anyPermission("a."));
	}

	/** Some own ACL row of the user's groups grants READ */
	private static String reading() {
		return "exists (select 1 from ld_document_acl a where a.ld_docid = d.ld_id and %s and a.ld_read > 0)"
				.formatted(USER_GROUPS);
	}

	/**
	 * Documents given by id, at most {@link #MAX_IDS}
	 */
	private static Scope ids(List<Long> docIds) {
		return ids(docIds, MAX_IDS);
	}

	/**
	 * Documents given by id, at most {@code max}
	 */
	private static Scope ids(List<Long> docIds, int max) {
		if (docIds.size() > max)
			throw new IllegalArgumentException("At most %d documents at a time, not %d".formatted(max,
					docIds.size()));
		List<Long> ids = List.copyOf(new TreeSet<>(docIds));
		return select -> {
			select.where.add("d.ld_id in (:ids)");
			select.where.add("d.ld_deleted = 0");
			// A legacy shortcut is no document of its own: the API answers 404 for its doc #
			select.where.add("d.ld_docref is null");
			select.where.add(ListingSql.isDocNumber("d"));
			select.params.addValue("ids", ids);
		};
	}

	/**
	 * Adds the filters' conditions
	 */
	private static void filter(Select select, ListingQuery query) {
		if (!query.kinds().isEmpty()) {
			Set<String> extensions = new TreeSet<>();
			for (String kind : query.kinds())
				extensions.addAll(FileKinds.extensions(kind));
			List<String> any = new ArrayList<>();
			if (!extensions.isEmpty()) {
				any.add("lower(d.ld_type) in (:kinds)");
				select.params.addValue("kinds", extensions);
			}
			if (query.kinds().contains(FileKinds.OTHER)) {
				any.add("d.ld_type is null or lower(d.ld_type) not in (:known)");
				select.params.addValue("known", new TreeSet<>(FileKinds.known()));
			}
			select.where.add("(" + String.join(" or ", any) + ")");
		}
		values(select, AUTHOR, HealdanConstants.ATTR_AUTHOR, "authors", query.authors());
		classes(select, query.classes());
		values(select, CLIENT, HealdanConstants.ATTR_CLIENT, "clients", query.clients());
		matters(select, query.matters());
		edited(select, query.edited());
		for (int i = 0; i < query.properties().size(); i++)
			property(select, PROPERTY_FILTER + i, query.properties().get(i));
	}

	/**
	 * Keeps the documents whose value of a custom property passes its filter.
	 * The value is read as {@link #propertyKey} reads it, on a join of the
	 * filter's own.
	 *
	 * @param alias what the property joins as, and what its parameters' names
	 *        start with
	 */
	private static void property(Select select, String alias, PropertyFilter filter) {
		select.joinProperty(alias, filter.property(), alias + "classes");
		switch (filter.property().type()) {
		case STRING, USER -> {
			if (filter.text() != null) {
				// Both sides in the database's lower case, which needn't be Java's
				select.where.add("lower(%1$s.ld_stringvalue) like lower(:%1$stext) escape '\\'".formatted(alias));
				select.params.addValue(alias + "text", "%" + filter.text().replaceAll("[\\\\%_]", "\\\\$0") + "%");
			} else {
				String value = alias + ".ld_stringvalue";
				ticks(select, alias, value, new TreeSet<>(filter.values()),
						filter.none() ? unlessBlank(value) : null);
			}
		}
		case BOOLEAN -> {
			String value = alias + ".ld_intvalue";
			ticks(select, alias, value,
					filter.values().stream().map(answer -> PropertyFilter.YES.equals(answer) ? 1L : 0L).toList(),
					filter.none() ? value : null);
		}
		// Bound as a double, which takes a number of any size, and which both columns compare with
		case INTEGER -> range(select, alias, alias + ".ld_intvalue", number(filter.min()), "<=", number(filter.max()));
		case DOUBLE -> range(select, alias, alias + ".ld_doublevalue", number(filter.min()), "<=",
				number(filter.max()));
		// The days a list shows a date as, which are UTC's
		case DATE -> range(select, alias, alias + ".ld_datevalue",
				filter.from() == null ? null : startOf(filter.from(), ZoneOffset.UTC), "<",
				filter.to() == null ? null : startOf(filter.to().plusDays(1), ZoneOffset.UTC));
		default -> throw new IllegalArgumentException("No list filters by a " + filter.property().type());
		}
	}

	/**
	 * @param none the value, null in SQL where the document has none, to keep
	 *        those documents too; null not to
	 */
	private static void ticks(Select select, String alias, String value, Collection<?> ticked, String none) {
		List<String> any = new ArrayList<>();
		if (!ticked.isEmpty()) {
			any.add("%s in (:%svalues)".formatted(value, alias));
			select.params.addValue(alias + "values", ticked);
		}
		if (none != null)
			any.add(none + " is null");
		select.where.add("(" + String.join(" or ", any) + ")");
	}

	/**
	 * @param least the least value kept, or null
	 * @param upTo how a value compares with the end: {@code <=} or {@code <}
	 * @param end the end, or null
	 */
	private static void range(Select select, String alias, String value, Object least, String upTo, Object end) {
		if (least != null) {
			select.where.add("%s >= :%sleast".formatted(value, alias));
			select.params.addValue(alias + "least", least);
		}
		if (end != null) {
			select.where.add("%s %s :%send".formatted(value, upTo, alias));
			select.params.addValue(alias + "end", end);
		}
	}

	private static Double number(BigDecimal value) {
		return value == null ? null : value.doubleValue();
	}

	/**
	 * A document with no Class stored is of the Default Class, as
	 * {@link PropertyScope} takes it
	 */
	private static void classes(Select select, Set<String> classes) {
		// The Default Class is read only for a filter that needs it
		if (classes.isEmpty() || !classes.contains(PropertyScope.get().classOf(null))) {
			values(select, CLASS, HealdanConstants.ATTR_DOCCLASS, "classes", classes);
			return;
		}
		String docClass = select.join(CLASS, HealdanConstants.ATTR_DOCCLASS) + ".ld_stringvalue";
		select.where.add("(%s in (:classes) or %s)".formatted(docClass, PropertyScope.isBlank(docClass)));
		select.params.addValue("classes", new TreeSet<>(classes)).addValue(PropertyScope.BLANK_PARAM,
				PropertyScope.BLANK);
	}

	private static void values(Select select, String alias, String attribute, String param, Set<String> values) {
		if (values.isEmpty())
			return;
		select.join(alias, attribute);
		select.where.add("%s.ld_stringvalue in (:%s)".formatted(alias, param));
		select.params.addValue(param, new TreeSet<>(values));
	}

	/**
	 * A matter is its client's number and its own, such as {@code 998.1}: the
	 * document's Client and Matter properties
	 */
	private static void matters(Select select, Set<String> matters) {
		if (matters.isEmpty())
			return;
		select.join(CLIENT, HealdanConstants.ATTR_CLIENT);
		select.join(MATTER, HealdanConstants.ATTR_MATTER);
		List<String> any = new ArrayList<>();
		int i = 0;
		for (String matter : new TreeSet<>(matters)) {
			int dot = matter.indexOf('.');
			if (dot <= 0 || dot == matter.length() - 1)
				continue;
			any.add("(%s.ld_stringvalue = :matterclient%d and %s.ld_stringvalue = :matter%d)".formatted(CLIENT, i,
					MATTER, i));
			select.params.addValue("matterclient" + i, matter.substring(0, dot));
			select.params.addValue("matter" + i, matter.substring(dot + 1));
			i++;
		}
		// None that names a matter keeps nothing
		select.where.add(any.isEmpty() ? "1 = 0" : "(" + String.join(" or ", any) + ")");
	}

	/**
	 * A document's Edit Date: when its file last changed, which is when it was
	 * filed or a new version of the file was saved ({@code ld_date}, which CE
	 * sets at create and at check-in). Not {@code ld_lastmodified}, which CE
	 * sets on every store, so the Indexer, a change of properties, a rename and
	 * a move all move it. The creation date stands in for a document with none.
	 */
	static final String EDIT_DATE = "coalesce(d.ld_date, d.ld_creation)";

	/**
	 * The days, in the time zone they were given in (the server's without one),
	 * the last day to its end
	 */
	private static void edited(Select select, ListingQuery.Edited edited) {
		if (edited == null)
			return;
		ZoneId zone = edited.zoneOrServers();
		if (edited.from() != null) {
			select.where.add(EDIT_DATE + " >= :editedfrom");
			select.params.addValue("editedfrom", startOf(edited.from(), zone));
		}
		if (edited.to() != null) {
			select.where.add(EDIT_DATE + " < :editedto");
			select.params.addValue("editedto", startOf(edited.to().plusDays(1), zone));
		}
	}

	private static Timestamp startOf(LocalDate day, ZoneId zone) {
		return Timestamp.from(day.atStartOfDay(zone).toInstant());
	}

	/**
	 * @return the {@code order by}: the key's parts, each with nulls last both
	 *         ways, then the id, so that pages never overlap (list columns spec
	 *         section 4.7 for the columns' keys)
	 */
	private static String order(Select select, Sort sort, boolean descending) {
		List<String> keys = switch (sort) {
		case TITLE -> List.of("lower(d.ld_filename)");
		case DOC_NUMBER -> List.of(ListingSql.docNumberOrder("d"));
		// The file's version, which a list shows; CE's own version moves on every change of properties too
		case VERSION -> List.of(ListingSql.versionMajor("d.ld_fileversion"), ListingSql.versionMinor("d.ld_fileversion"));
		case AUTHOR -> List.of(personName(select, AUTHOR, HealdanConstants.ATTR_AUTHOR, AUTHOR_USER));
		case EDITED -> List.of(EDIT_DATE);
		case MATTER -> matterNumbers(select);
		case CLIENT -> List.of("lower(%s.hd_name)".formatted(select.joinClient()));
		case LOCATION -> {
			List<String> location = new ArrayList<>();
			location.add("lower(%s.ld_name)".formatted(select.joinFolder()));
			location.addAll(matterNumbers(select));
			yield location;
		}
		case FILED -> List.of("d.ld_creation");
		case SIZE -> List.of("d.ld_filesize");
		case TYPE -> List.of(typeRank(select), "lower(d.ld_type)");
		case CLASS -> List.of(text(select.join(CLASS, HealdanConstants.ATTR_DOCCLASS)));
		case SUBCLASS -> List.of(text(select.join(SUBCLASS, HealdanConstants.ATTR_DOCSUBCLASS)));
		case TYPIST -> List.of(personName(select, TYPIST, HealdanConstants.ATTR_TYPIST, TYPIST_USER));
		case FROM -> List.of(emailOnly(select, text(select.join(FROM, HealdanConstants.ATTR_EMAILFROM))));
		case TO -> List.of(emailOnly(select, text(select.join(TO, HealdanConstants.ATTR_EMAILTO))));
		case SENT -> List.of(emailOnly(select, select.join(SENT, HealdanConstants.ATTR_EMAILSENT) + ".ld_datevalue"));
		};
		return order(keys, descending);
	}

	private static String order(List<String> keys, boolean descending) {
		String direction = descending ? " desc" : "";
		List<String> order = new ArrayList<>();
		for (String key : keys) {
			order.add(ListingSql.nullsLast(key));
			order.add(key + direction);
		}
		order.add("d.ld_id" + direction);
		return " order by " + String.join(", ", order);
	}

	/**
	 * @return the value of a custom property, from the column of its type, as
	 *         {@link DocumentPropertyValues} shows it: text ignoring case, and
	 *         a person by name; null for none, and where the property doesn't
	 *         apply to the document's Class, whose row isn't joined
	 */
	private static List<String> propertyKey(Select select, PropertyColumn property) {
		select.joinProperty(PROPERTY, property, "sortclasses");
		// By the template's type, as the rows show each value: the type stored with one can be another
		return List.of(switch (property.type()) {
		case STRING -> text(PROPERTY);
		case INTEGER, BOOLEAN -> PROPERTY + ".ld_intvalue";
		case DOUBLE -> PROPERTY + ".ld_doublevalue";
		case DATE -> PROPERTY + ".ld_datevalue";
		case USER -> personName(select, PROPERTY, property.name(), PROPERTY_USER);
		default -> throw new IllegalArgumentException("No list sorts by a " + property.type());
		});
	}

	/**
	 * @return the name of the person a user property holds, as
	 *         {@link DocumentAuthors#named} makes it, in lower case, so the
	 *         order is that of the names a list shows: the user's, as
	 *         {@code User.getFullName} makes it, or the username kept with the
	 *         property for one who is no longer a user; null for no one, as
	 *         for a blank kept username
	 */
	private static String personName(Select select, String property, String attribute, String user) {
		select.join(property, attribute);
		select.joinUser(user, property);
		return """
				lower(case when %1$s.ld_id is null then %2$s
				 when %1$s.ld_firstname is not null and %1$s.ld_name is not null
				  then concat(concat(%1$s.ld_firstname, ' '), %1$s.ld_name)
				 when %1$s.ld_name is not null then %1$s.ld_name
				 when %1$s.ld_firstname is not null then %1$s.ld_firstname
				 else %1$s.ld_username end)""".formatted(user, unlessBlank(property + ".ld_stringvalue"));
	}

	/**
	 * @return a text property's value in lower case; null for none, and for a
	 *         blank one, which a list shows as none ({@link DocumentExtras})
	 */
	private static String text(String alias) {
		return "lower(%s)".formatted(unlessBlank(alias + ".ld_stringvalue"));
	}

	/**
	 * @return an email's value, and null for a document that isn't an email,
	 *         by its type, as the File Type filter decides: CE's screens can
	 *         give any document the email properties, and a list leaves its
	 *         email cells blank
	 */
	private static String emailOnly(Select select, String value) {
		select.params.addValue("emailtypes", new TreeSet<>(FileKinds.extensions(FileKinds.EMAIL)));
		return "case when lower(d.ld_type) in (:emailtypes) then %s end".formatted(value);
	}

	/**
	 * @return the value, or null when it's blank, as a row shows it
	 *         ({@code StringUtils.isBlank}): empty, or whitespace alone
	 */
	private static String unlessBlank(String value) {
		return "case when btrim(%1$s, %2$s) <> '' then %1$s end".formatted(value, WHITESPACE);
	}

	/**
	 * @return the stamped client's number and the matter's own (the Client and
	 *         Matter properties, such as {@code 998} and {@code 1}), each as a
	 *         number; null for a stamp that isn't 1 to 18 digits, which never
	 *         reaches the cast
	 */
	private static List<String> matterNumbers(Select select) {
		return List.of(number(select.join(CLIENT, HealdanConstants.ATTR_CLIENT) + ".ld_stringvalue"),
				number(select.join(MATTER, HealdanConstants.ATTR_MATTER) + ".ld_stringvalue"));
	}

	private static String number(String value) {
		return "case when %s then cast(%s as decimal(%d,0)) end".formatted(ListingSql.digits(value, NUMBER_DIGITS),
				value, NUMBER_DIGITS);
	}

	/**
	 * @return the place of the document's kind in {@link FileKinds#BY_NAME},
	 *         by its type, ignoring case; never null, as a type no kind names,
	 *         and none, is Other's, as {@link FileKinds#of} decides. The
	 *         extensions are bound, each kind's as a parameter of its own.
	 */
	private static String typeRank(Select select) {
		StringBuilder rank = new StringBuilder("case");
		for (int i = 0; i < FileKinds.BY_NAME.size(); i++) {
			Set<String> extensions = FileKinds.extensions(FileKinds.BY_NAME.get(i));
			// Other names none: it's every type the others don't
			if (extensions.isEmpty())
				continue;
			rank.append(" when lower(d.ld_type) in (:typerank%d) then %d".formatted(i, i));
			select.params.addValue("typerank" + i, new TreeSet<>(extensions));
		}
		return rank.append(" else %d end".formatted(FileKinds.BY_NAME.indexOf(FileKinds.OTHER))).toString();
	}

	/**
	 * What a listing's documents are, before the filters
	 */
	@FunctionalInterface
	private interface Scope {
		void apply(Select select);
	}

	/**
	 * A query on {@code ld_document d}, with the scope and the filters applied
	 */
	private static final class Select {

		private final StringBuilder joins = new StringBuilder();

		private final Set<String> joined = new HashSet<>();

		private final List<String> where = new ArrayList<>();

		private final MapSqlParameterSource params = new MapSqlParameterSource();

		/** The limited properties' Classes, read once when the first custom property joins */
		private Map<String, List<String>> limited;

		Select(Scope scope, ListingQuery query) {
			scope.apply(this);
			filter(this, query);
		}

		/**
		 * Joins the document's property, once; a document has one row by name
		 *
		 * @return the alias
		 */
		String join(String alias, String attribute) {
			return join(alias, attribute, null);
		}

		/**
		 * Joins the document's property, once, where the condition holds
		 *
		 * @param condition a condition on what is joined already; null for none
		 * @return the alias
		 * @throws IllegalStateException if there's a condition and the alias is
		 *         joined already, as its join couldn't take the condition
		 */
		String join(String alias, String attribute, String condition) {
			if (joined.add(alias)) {
				joins.append(" left join ld_document_ext %1$s on %1$s.ld_docid = d.ld_id and %1$s.ld_name = :%1$sname%2$s"
						.formatted(alias, condition == null ? "" : " and " + condition));
				params.addValue(alias + "name", attribute);
			} else if (condition != null)
				throw new IllegalStateException("%s is joined already, without this condition".formatted(alias));
			return alias;
		}

		/**
		 * Joins the document's custom property where it applies to the
		 * document's Class, so that a hidden value is none
		 *
		 * @param classesParam the parameter its Classes are bound as
		 */
		void joinProperty(String alias, PropertyColumn property, String classesParam) {
			PropertyScope scope = PropertyScope.get();
			if (limited == null)
				limited = scope.all();
			List<String> classes = limited.get(property.name());
			if (classes == null) {
				join(alias, property.name());
				return;
			}
			String docClass = join(CLASS, HealdanConstants.ATTR_DOCCLASS) + ".ld_stringvalue";
			join(alias, property.name(), scope.condition(classes, docClass, params, classesParam));
		}

		/**
		 * Joins the user, not deleted, whose id a user property holds, once
		 *
		 * @param alias the user's alias
		 * @param property the property's alias, joined already
		 */
		void joinUser(String alias, String property) {
			if (joined.add(alias))
				joins.append(" left join ld_user %1$s on %1$s.ld_id = %2$s.ld_intvalue and %1$s.ld_deleted = 0"
						.formatted(alias, property));
		}

		/**
		 * Joins the client, not deleted, whose number the Client property
		 * holds, once; a stamp that isn't 1 to 18 digits joins none
		 *
		 * @return the client's alias
		 */
		String joinClient() {
			String stamp = join(CLIENT, HealdanConstants.ATTR_CLIENT) + ".ld_stringvalue";
			if (joined.add(CLIENT_ROW))
				joins.append(" left join hd_client %1$s on %1$s.hd_number = case when %2$s then cast(%3$s as bigint) end and %1$s.ld_deleted = 0"
						.formatted(CLIENT_ROW, ListingSql.digits(stamp, NUMBER_DIGITS), stamp));
			return CLIENT_ROW;
		}

		/**
		 * Joins the document's folder, once
		 *
		 * @return the folder's alias
		 */
		String joinFolder() {
			if (joined.add(FOLDER))
				joins.append(" left join ld_folder %1$s on %1$s.ld_id = d.ld_folderid".formatted(FOLDER));
			return FOLDER;
		}

		String from() {
			return " from ld_document d" + joins + " where " + String.join(" and ", where);
		}
	}
}
