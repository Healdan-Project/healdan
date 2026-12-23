// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api;

import java.time.Clock;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;

import javax.sql.DataSource;

import org.apache.commons.lang.StringUtils;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;

import org.apache.lucene.analysis.standard.StandardAnalyzer;
import org.apache.lucene.queryparser.classic.ParseException;
import org.apache.lucene.queryparser.classic.QueryParser;

import com.logicaldoc.core.PersistenceException;
import com.logicaldoc.core.folder.Folder;
import com.logicaldoc.core.folder.FolderDAO;
import com.logicaldoc.core.searchengine.FulltextSearchOptions;
import com.logicaldoc.core.searchengine.Hit;
import com.logicaldoc.core.searchengine.Search;
import com.logicaldoc.core.searchengine.SearchException;
import com.logicaldoc.core.searchengine.SearchOptions;
import com.logicaldoc.core.searchengine.folder.FolderCriterion;
import com.logicaldoc.core.searchengine.folder.FolderSearchOptions;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.core.security.user.UserHistory;
import com.logicaldoc.healdan.HealdanConstants;
import com.logicaldoc.healdan.api.model.SearchPage;
import com.logicaldoc.healdan.docnumber.DocNumberQuery;
import com.logicaldoc.healdan.listing.ListingQuery.Sort;
import com.logicaldoc.healdan.matter.Client;
import com.logicaldoc.healdan.matter.ClientDAO;
import com.logicaldoc.healdan.matter.FolderPosition;
import com.logicaldoc.healdan.matter.Matter;
import com.logicaldoc.healdan.matter.MatterDAO;
import com.logicaldoc.healdan.matter.MatterLocator;
import com.logicaldoc.healdan.matter.MatterLocator.Located;
import com.logicaldoc.healdan.profile.OfferedColumns;
import com.logicaldoc.healdan.profile.PropertyColumn;
import com.logicaldoc.healdan.profile.PropertyScope;
import com.logicaldoc.healdan.search.MatterSearch;
import com.logicaldoc.healdan.security.AccessChecks;
import com.logicaldoc.util.spring.Context;

import jakarta.ws.rs.GET;
import jakarta.ws.rs.Path;
import jakarta.ws.rs.Produces;
import jakarta.ws.rs.QueryParam;
import jakarta.ws.rs.core.MediaType;
import jakarta.ws.rs.core.UriInfo;

/**
 * The search box (spec section 6.3); {@link LookupResource} resolves a typed
 * doc #. It is its own root resource: a root resource at {@code /v1} would
 * take {@code /v1/openapi.yaml} from {@link DocsResource}, which JAX-RS then
 * answers {@code 404}. Search runs
 * CE's own searches, as the old UI's search box does, and shows only what the
 * caller may read and what is published to the caller.
 * <p>
 * The documents, emails and all scopes ({@link DocumentSearch}) page through
 * every hit up to {@link #MAX_WINDOW}, take the filters, custom properties'
 * included, and a sort, and count (M6 spec sections 9.2 and 9.5, and the
 * property search filters design, section 5). The other scopes page as the
 * old UI's search box does, and count nothing; sorted by one of their columns
 * ({@link #SCOPE_SORTS}), they read every hit up to {@code MAX_WINDOW}, sort
 * what the caller may see, and count it (list columns spec section 5.2).
 */
@Component
@Path("/v1/search")
@Produces(MediaType.APPLICATION_JSON)
public class SearchResource {

	/** The most hits a search looks at; a page beyond them is empty */
	static final int MAX_WINDOW = 10000;

	/** The most hits checked together, and ids per query */
	private static final int CHUNK = 500;

	/**
	 * The hits a document search reads at least, so that a first page knows its
	 * total, and the most hits counted: the counts are taken over the readable
	 * hits that score above the one at this place. Past it, the total is a
	 * floor and the counts are {@code partial} (Task 10's measurement).
	 */
	static final int FACET_WINDOW = 2500;

	/**
	 * The sorts of the scopes that aren't of documents, by scope: the columns
	 * their lists show (list columns spec section 5.2)
	 */
	private static final Map<String, List<String>> SCOPE_SORTS = Map.of("folders", List.of("title", "matter"),
			"matters", List.of("matter", "client"), "clients", List.of("client"));

	/**
	 * @param scope {@code documents} (the default), {@code emails}, {@code all},
	 *        {@code folders}, {@code matters} or {@code clients}
	 * @param q what to look for
	 * @param offset how many hits to skip
	 * @param limit the most hits to return
	 * @param within a folder to search inside, at any depth; only for the
	 *        {@code folders} and {@code documents} scopes
	 * @param sort what to sort the documents by, as a folder's are; in the
	 *        folders, matters and clients scopes, one of their columns
	 *        ({@link #SCOPE_SORTS}); none for the best hits first, or the
	 *        search's own order
	 * @param order {@code asc} or {@code desc}, with a sort
	 * @param type the file kinds to keep ({@link Filters})
	 * @param author the Authors to keep, by username
	 * @param docClass the classes to keep
	 * @param client the clients to keep, by number
	 * @param matter the matters to keep, such as {@code 998.1}
	 * @param edited {@code today}, {@code 7d}, {@code 30d} or {@code year}
	 * @param from the first day of an edit-date range
	 * @param to the last day of the range
	 * @param zone the time zone of the edit dates' days, as an IANA id; the
	 *        server's without one
	 * @param facets the counts to take, as a comma list, property columns' ids
	 *        among them
	 * @param uri the request's addresses, whose query names the property
	 *        filters by column id ({@link Filters#properties}). The Classes
	 *        {@code docClass} names decide which properties are offered
	 *        ({@link PropertyScope#offeredFor}); the others are ignored
	 * @return the hits as documents, folders or matters, best first; for the
	 *         documents, emails and all scopes, how many there are, and the
	 *         counts asked for
	 */
	@GET
	public SearchPage search(@QueryParam("scope") String scope, @QueryParam("q") String q,
			@QueryParam("offset") Integer offset, @QueryParam("limit") Integer limit,
			@QueryParam("within") Long within, @QueryParam("sort") String sort, @QueryParam("order") String order,
			@QueryParam("type") List<String> type,
			@QueryParam("author") List<String> author, @QueryParam("class") List<String> docClass,
			@QueryParam("client") List<String> client, @QueryParam("matter") List<String> matter,
			@QueryParam("edited") String edited, @QueryParam("from") String from, @QueryParam("to") String to,
			@QueryParam("zone") String zone, @QueryParam("facets") String facets,
			@jakarta.ws.rs.core.Context UriInfo uri) {
		Paging paging = Paging.of(offset, limit);
		String chosen = StringUtils.isEmpty(scope) ? "documents" : scope;
		if (!List.of("documents", "emails", "all", "folders", "matters", "clients").contains(chosen))
			throw ApiProblem.badRequest("The scope must be documents, emails, all, folders, matters or clients.");
		if (StringUtils.isBlank(q))
			throw ApiProblem.badRequest("Say what to search for with q.");
		if (within != null && !List.of("documents", "folders").contains(chosen))
			throw ApiProblem.badRequest("Only the documents and folders scopes can search within a folder.");
		if (StringUtils.isNotEmpty(order) && StringUtils.isEmpty(sort))
			throw ApiProblem.badRequest("Give a sort with the order. Without one, the best hits come first.");
		boolean documents = List.of("documents", "emails", "all").contains(chosen);
		if (!documents && StringUtils.isNotEmpty(sort) && !SCOPE_SORTS.get(chosen).contains(sort))
			throw ApiProblem.badRequest("The %s scope's sort can be %s, not %s."
					.formatted(chosen, String.join(" or ", SCOPE_SORTS.get(chosen)), sort));
		Filters filters = Filters.of(type, sort, order, author, docClass, client, matter, edited, from, to, facets,
				zone, Clock.systemDefaultZone());
		if (filters.foldersOnly())
			throw ApiProblem.badRequest("A search's type is a file kind. Search the folders scope for folders.");
		boolean namesAProperty = filters.namesAProperty(uri.getQueryParameters());
		if (!documents && (filters.query().filtered() || !filters.facets().isEmpty() || namesAProperty))
			throw ApiProblem.badRequest("Only the documents, emails and all scopes take filters and facets.");

		Caller caller = Caller.current();
		User user = caller.user();
		String text = q.strip();
		// Judged before anything is searched, by what the Classes ticked offer
		Filters.OfProperties properties = filters.properties(uri.getQueryParameters(),
				namesAProperty ? offered(filters) : List.of());
		try {
			if (within != null && "store".equals(FolderResource.view(within, user).kind()))
				throw ApiProblem.conflict("not-browsable",
						"A Store can't be searched as a place. Search without it, or search within one of its matters.");
			SearchOptions options = options(chosen, text, user);
			if (within != null && !(options instanceof FolderSearchOptions)) {
				options.setFolderId(within);
				options.setSearchInSubPath(true);
			}
			if (options instanceof FulltextSearchOptions)
				checkSyntax(text);
			options.setUserId(user.getId());
			options.setTenantId(user.getTenantId());
			// One history object for every run, so that the search is recorded once
			options.setTransaction(new UserHistory(caller.session()));

			Search search = Search.get(options);
			if (search == null)
				throw new ApiProblem(500, "server-error", "The search for scope %s isn't available.".formatted(chosen));

			if (documents)
				return DocumentSearch.run(search, options, user, filters, properties, paging, within);
			return others(search, options, user, paging, within, filters.query().sort(),
					filters.query().descending());
		} catch (SearchException e) {
			// The mapper logs it, and answers 500 server-error
			throw new IllegalStateException("Search failed", e);
		} catch (PersistenceException e) {
			throw new IllegalStateException("Can't search", e);
		}
	}

	/** @return the property columns a search with these filters offers, to filter by and count */
	private static List<PropertyColumn> offered(Filters filters) {
		return PropertyScope.get().offeredFor(filters.query().classes()).columns().stream()
				.map(OfferedColumns.Offered::column).toList();
	}

	/**
	 * The folders, matters and clients scopes. Without a sort, the window grows
	 * until the page is full or the search has no more, and the total isn't
	 * counted. With one, the search reads one window of {@link #MAX_WINDOW},
	 * and every hit the caller may see is sorted ({@link #sorted}) and paged;
	 * the answer has the total when the search had no more, and otherwise how
	 * many it found, as a document search's sort does.
	 *
	 * @param sort {@code TITLE} or {@code MATTER} in the folders scope,
	 *        {@code MATTER} or {@code CLIENT} in the matters scope,
	 *        {@code CLIENT} in the clients scope; null for the search's own
	 *        order
	 * @param descending whether the sort is reversed
	 */
	static SearchPage others(Search search, SearchOptions options, User user, Paging paging, Long within, Sort sort,
			boolean descending) throws SearchException, PersistenceException {
		// A sort looks at every hit
		long wanted = sort != null ? MAX_WINDOW : Math.min((long) paging.offset() + paging.limit(), MAX_WINDOW);
		long window = wanted;
		List<Found> shown;
		boolean complete;
		// Each hit is checked once, however often the window grows
		Map<Long, Optional<Found>> checked = new HashMap<>();
		List<Object> items;
		while (true) {
			while (true) {
				options.setMaxHits((int) window);
				List<Hit> hits = search.search();
				shown = shown(hits, options.getType(), user, wanted, checked, within);
				// Fewer hits than asked for: the search has no more. A matters or clients search also says whether it
				// had more, so one that fills its window exactly is complete too; CE's folder search never says.
				complete = hits.size() < window || search instanceof MatterSearch && !search.isMoreHitsPresent();
				if (shown.size() >= wanted || complete || window >= MAX_WINDOW)
					break;
				window = Math.min(window * 2, MAX_WINDOW);
			}
			if (sort != null)
				shown = sorted(shown, sort, descending);

			// The page from the offset; a hit whose view is empty, such as a folder deleted since it was checked,
			// gives its place to the next, so that a short page still means the last
			items = new ArrayList<>();
			for (int i = (int) Math.min(paging.offset(), shown.size()); i < shown.size()
					&& items.size() < paging.limit(); i++)
				view(shown.get(i), user).ifPresent(items::add);
			// Without a sort the hits found end at the page's end: a page left short while the search has more
			// reads that many further
			if (items.size() >= paging.limit() || complete || shown.size() < wanted || wanted >= MAX_WINDOW)
				break;
			wanted = Math.min(wanted + paging.limit() - items.size(), MAX_WINDOW);
			window = Math.max(window, wanted);
		}
		Long total = sort != null && complete ? (long) shown.size() : null;
		Long totalAtLeast = sort != null && !complete ? (long) shown.size() : null;
		return new SearchPage(List.copyOf(items), paging.offset(), paging.limit(), total, totalAtLeast, null);
	}

	/**
	 * A hit the caller may see
	 *
	 * @param folderId the folder's id, in the folders scope; null in the
	 *        matters and clients scopes
	 * @param name the folder's name, in the folders scope; null in the others
	 * @param matter in those scopes, the matter; in the folders scope, the
	 *        matter the folder is or is inside, or null for none, as for a
	 *        Store
	 */
	private record Found(Long folderId, String name, Matter matter) {

		/** @return the id of the folder or matter, as its view's {@code id} */
		long id() {
			return folderId != null ? folderId : matter.getId();
		}
	}

	/**
	 * What a sort compares for a hit
	 *
	 * @param found the hit
	 * @param text the name in lower case, or null: the client's by
	 *        {@code CLIENT}, else the folder's, which a matter hit has none of
	 * @param clientNumber the number of the matter's client, or null for no
	 *        matter
	 * @param matterNumber the matter's number, or null for no matter
	 */
	private record Keyed(Found found, String text, Long clientNumber, Long matterNumber) {
	}

	/**
	 * @return the hits in the sort's order, by each key's column (list columns
	 *         spec section 4.7): {@code TITLE} by the folder's name, then by
	 *         the matter; {@code MATTER} by the client's number, then the
	 *         matter's, then a folder's name, so one matter's folders go A to
	 *         Z; {@code CLIENT} by the client's name, then by the matter, so one
	 *         client's matters go by number. Names are compared ignoring case as
	 *         the browser compares them: lower-cased ({@link Locale#ROOT}), by
	 *         UTF-16 code unit. A hit with no value, a folder in no matter or a
	 *         matter by {@code TITLE}, comes last either way; ties go by id, in
	 *         the sort's direction.
	 */
	private static List<Found> sorted(List<Found> shown, Sort sort, boolean descending)
			throws PersistenceException {
		Comparator<String> texts = descending ? Comparator.reverseOrder() : Comparator.naturalOrder();
		Comparator<Long> numbers = descending ? Comparator.reverseOrder() : Comparator.naturalOrder();
		Comparator<Keyed> byText = Comparator.comparing(Keyed::text, Comparator.nullsLast(texts));
		Comparator<Keyed> byMatter = Comparator.comparing(Keyed::clientNumber, Comparator.nullsLast(numbers))
				.thenComparing(Keyed::matterNumber, Comparator.nullsLast(numbers));
		// A sort no scope takes is refused before anything is read
		Comparator<Keyed> order = switch (sort) {
		case TITLE -> byText.thenComparing(byMatter);
		case MATTER -> byMatter.thenComparing(byText);
		case CLIENT -> byText.thenComparing(byMatter);
		default -> throw new IllegalArgumentException("Only a document search sorts by " + sort);
		};

		// Every client at once, however many of its matters there are; a deleted one is none
		Map<Long, Client> clients = clients(
				shown.stream().map(Found::matter).filter(Objects::nonNull).map(Matter::getClientId).toList());
		List<Keyed> keyed = new ArrayList<>(shown.size());
		for (Found found : shown) {
			Matter matter = found.matter();
			Client client = matter != null ? clients.get(matter.getClientId()) : null;
			// Only the folders scope's hits are folders; the resource refuses a Title sort in the others
			String text = sort == Sort.CLIENT ? (client != null ? client.getName() : null) : found.name();
			keyed.add(new Keyed(found, text != null ? text.toLowerCase(Locale.ROOT) : null,
					client != null ? client.getNumber() : null, matter != null ? matter.getNumber() : null));
		}
		keyed.sort(order.thenComparing(k -> k.found().id(), numbers));
		return keyed.stream().map(Keyed::found).toList();
	}

	/**
	 * @param ids clients' ids
	 * @return the live clients among them, by id, in a query per
	 *         {@value #CHUNK} ids, as {@code ClientDAO.findById} finds each
	 */
	private static Map<Long, Client> clients(Collection<Long> ids) throws PersistenceException {
		List<Long> distinct = new ArrayList<>(new LinkedHashSet<>(ids));
		Map<Long, Client> clients = new HashMap<>();
		for (int from = 0; from < distinct.size(); from += CHUNK)
			for (Client client : ClientDAO.get().findByWhere("_entity.id in (:ids)",
					Map.of("ids", List.copyOf(distinct.subList(from, Math.min(from + CHUNK, distinct.size())))),
					null, null))
				clients.put(client.getId(), client);
		return clients;
	}

	/**
	 * Full-text input goes to Lucene as it is, and the search engine answers
	 * a query it can't parse with no hits at all. So it is parsed here first.
	 */
	private static void checkSyntax(String q) {
		try {
			QueryParser parser = new QueryParser("content", new StandardAnalyzer());
			// The engine's parser takes *word and ?word, as the old web page's searches do
			parser.setAllowLeadingWildcard(true);
			parser.parse(q);
		} catch (ParseException e) {
			throw ApiProblem.badRequest("That search can't be understood. Check its quotes and brackets, or put the words in quotes.");
		}
	}

	private static SearchOptions options(String scope, String q, User user) {
		int type = switch (scope) {
		case "emails" -> HealdanConstants.SEARCH_EMAILS_ONLY;
		case "all" -> HealdanConstants.SEARCH_ALL_FILES;
		case "folders" -> SearchOptions.TYPE_FOLDERS;
		case "matters" -> HealdanConstants.SEARCH_MATTERS;
		case "clients" -> HealdanConstants.SEARCH_CLIENTS;
		default -> DocNumberQuery.looksLikeNumber(q) ? HealdanConstants.SEARCH_DOC_NUMBER
				: HealdanConstants.SEARCH_DOCUMENTS_ONLY;
		};
		SearchOptions options = Search.newOptions(type);
		if (options == null)
			throw new ApiProblem(500, "server-error", "The search for scope %s isn't available.".formatted(scope));
		options.setExpression(q);
		// The API shows no shortcut (ApiViews.shows refuses it, as its own address is 404); and CE scores the rows it adds for them 0, which its
		// order of a window's hits can't place consistently among the scored ones
		if (List.of("documents", "emails", "all").contains(scope))
			options.setRetrieveAliases(false);
		if (options instanceof FulltextSearchOptions fulltext)
			fulltext.setExpressionLanguage(StringUtils.defaultIfBlank(user.getLanguage(), "en"));
		if (options instanceof FolderSearchOptions folders) {
			FolderCriterion name = new FolderCriterion();
			name.setField("name");
			name.setOperator(FolderCriterion.OPERATOR_CONTAINS);
			name.setValue(q);
			folders.setCriteria(new ArrayList<>(List.of(name)));
			folders.setCaseSensitive(false);
			// Stable page boundaries; aliases are not shown, and would be a second query
			folders.setOrder(new ArrayList<>(List.of("name", "id")));
			folders.setRetrieveAliases(false);
		}
		return options;
	}

	/**
	 * Checks the hits in order, in bulk: the first hit not checked yet and up
	 * to {@value #CHUNK} after it that aren't either, in a few queries
	 * ({@link #check}), until {@code wanted} are found.
	 *
	 * @param wanted how many to find; the hits after them, beyond their
	 *        chunk, aren't checked
	 * @param checked what earlier windows found for each hit, by id; this
	 *        window's answers are added
	 * @param within the folder the hits must be inside, or null
	 * @return what of the hits the caller may see, in the hits' order, at
	 *         most {@code wanted}; the views come later, for the page alone
	 */
	private static List<Found> shown(List<Hit> hits, int type, User user, long wanted,
			Map<Long, Optional<Found>> checked, Long within) throws PersistenceException {
		List<Found> shown = new ArrayList<>();
		for (int i = 0; i < hits.size() && shown.size() < wanted; i++) {
			long id = hits.get(i).getId();
			if (!checked.containsKey(id)) {
				Set<Long> chunk = new LinkedHashSet<>();
				for (int next = i; next < hits.size() && chunk.size() < CHUNK; next++)
					if (!checked.containsKey(hits.get(next).getId()))
						chunk.add(hits.get(next).getId());
				checked.putAll(check(chunk, type, user, within));
			}
			checked.get(id).ifPresent(shown::add);
		}
		return shown;
	}

	/**
	 * Each hit's answer, as a folder listing checks its rows: the readable
	 * folders ({@link AccessChecks#readableFolderIds}), then in the matters
	 * and clients scopes their matters ({@link MatterDAO#findByFolderIds}),
	 * and in the folders scope where each sits ({@link MatterLocator#locateAll}).
	 *
	 * @param ids the hits' ids
	 * @return for each hit, the matter or folder it is, with the folder's
	 *         matter, if the caller may see it and, with {@code within}, it is
	 *         inside that folder at any depth; otherwise empty
	 */
	private static Map<Long, Optional<Found>> check(Collection<Long> ids, int type, User user, Long within)
			throws PersistenceException {
		Map<Long, Optional<Found>> answers = new HashMap<>();
		for (long id : ids)
			answers.put(id, Optional.empty());
		Set<Long> readable = AccessChecks.readableFolderIds(ids, user);
		if (type == HealdanConstants.SEARCH_MATTERS || type == HealdanConstants.SEARCH_CLIENTS) {
			for (Matter matter : MatterDAO.get().findByFolderIds(readable).values())
				answers.put(matter.getFolderId(), Optional.of(new Found(null, null, matter)));
			return answers;
		}

		// The API shows folders inside Stores only, and no aliases
		Map<Long, String> names = new HashMap<>();
		List<Long> listed = new ArrayList<>(readable);
		NamedParameterJdbcTemplate jdbc = new NamedParameterJdbcTemplate(Context.get(DataSource.class));
		for (int from = 0; from < listed.size(); from += CHUNK)
			jdbc.query("select ld_id, ld_name from ld_folder where ld_id in (:ids) and ld_type <> :alias",
					Map.of("ids", listed.subList(from, Math.min(from + CHUNK, listed.size())), "alias",
							Folder.TYPE_ALIAS),
					rs -> {
						names.put(rs.getLong(1), rs.getString(2));
					});
		for (Map.Entry<Long, Located> entry : MatterLocator.get().locateAll(names.keySet()).entrySet()) {
			long id = entry.getKey();
			FolderPosition position = entry.getValue().position();
			if (position.isUnderAStore() && (within == null || id != within && entry.getValue().isInside(within)))
				answers.put(id, Optional.of(new Found(id, names.get(id), position.matter())));
		}
		return answers;
	}

	private static Optional<Object> view(Found found, User user) throws PersistenceException {
		if (found.folderId() == null)
			return Optional.of(ApiViews.matter(found.matter(), null));
		// Read for the page alone; one deleted since it was checked is left out
		Folder folder = FolderDAO.get().findById(found.folderId());
		return folder != null ? ApiViews.folder(folder, user).map(Object.class::cast) : Optional.empty();
	}
}
