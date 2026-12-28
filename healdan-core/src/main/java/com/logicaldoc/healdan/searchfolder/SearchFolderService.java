// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.searchfolder;

import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.Callable;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;

import javax.sql.DataSource;

import org.apache.commons.lang3.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import com.logicaldoc.core.PersistenceException;
import com.logicaldoc.core.document.Document;
import com.logicaldoc.core.document.DocumentDAO;
import com.logicaldoc.core.folder.Folder;
import com.logicaldoc.core.folder.FolderDAO;
import com.logicaldoc.core.folder.FolderEvent;
import com.logicaldoc.core.folder.FolderHistory;
import com.logicaldoc.core.metadata.Attribute;
import com.logicaldoc.core.security.Permission;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.healdan.HealdanConstants;
import com.logicaldoc.healdan.HealdanOperation;
import com.logicaldoc.healdan.HealdanRuleException;
import com.logicaldoc.healdan.admin.FieldRefusal;
import com.logicaldoc.healdan.admin.FieldRefusal.Field;
import com.logicaldoc.healdan.listing.FolderListing;
import com.logicaldoc.healdan.listing.PropertyFilter;
import com.logicaldoc.healdan.listing.PropertySql;
import com.logicaldoc.healdan.matter.FolderPosition;
import com.logicaldoc.healdan.matter.MatterLocator;
import com.logicaldoc.healdan.profile.ListWords;
import com.logicaldoc.healdan.profile.NotOffered;
import com.logicaldoc.healdan.profile.ProfileSchema;
import com.logicaldoc.healdan.profile.PropertyColumn;
import com.logicaldoc.healdan.profile.PropertyScope;
import com.logicaldoc.healdan.profile.RuleProperty;
import com.logicaldoc.healdan.rules.FilingRules;
import com.logicaldoc.healdan.security.AccessChecks;
import com.logicaldoc.healdan.security.FolderReads;
import com.logicaldoc.healdan.setting.HealdanSettings;
import com.logicaldoc.healdan.trash.TrashRecorder;
import com.logicaldoc.healdan.util.StorableText;
import com.logicaldoc.healdan.util.CacheEvictor;
import com.logicaldoc.util.spring.Context;

/**
 * Search folders (spec 5.4): folders of type
 * {@link HealdanConstants#FOLDER_TYPE_SEARCH} whose list of documents comes
 * from a rule, kept in {@code hd_searchfolder}.
 * <p>
 * Creating and editing run inside {@link HealdanOperation.Kind#SEARCH_FOLDER},
 * which lets the folder have type 1001; the filing rules still decide where it
 * may go (in a matter or below a template, by any route) and who may create
 * or rename it there (a matter's top level and the templates are for admins,
 * and so is changing a template's rule). That operation also exempts the
 * store from the permission rule on security references (plan, R32), so
 * nothing the caller gives reaches the folder but its name: the value object
 * is built here, and an edit changes the name and the rule, never the type or
 * where the permissions come from.
 * <p>
 * The rule runs each time the folder is opened ({@link #newest}, and
 * {@link #evaluate} for ids alone): the documents of the search folder's own
 * matter that match it, with a change in its window if it has one, newest
 * change first, that the viewer can read. A rule that can't be applied whole,
 * such as one naming a property its Class isn't offered, lists nothing and
 * logs why: no part of a rule is ever skipped. Saving refuses such a rule
 * ({@link #checkConditions}), and Settings &gt; Properties refuses to take away
 * what a saved one names.
 */
@Component
public class SearchFolderService {

	static final int MAX_NAME_LENGTH = 255;

	static final String NO_PARENT = "That folder no longer exists.";

	static final String NO_SEARCH_FOLDER = "That search folder no longer exists.";

	static final String NO_ADD = "You need the add permission on this folder to create a search folder in it.";

	static final String NO_WRITE = "You need the write permission on this search folder to edit it.";

	static final String NO_RENAME = "You need the rename permission on this search folder to rename it.";

	static final String BAD_NAME = "A search folder name can't be empty or longer than %d characters.";

	static final String CANT_KEEP_NAME = "A search folder name can't contain " + StorableText.CANT_KEEP + ".";

	static final String BAD_DAYS = "A search folder's window must be at least 1 day.";

	static final String ONLY_MINE_WITHOUT_DAYS = "Only changes by whoever opens it needs a window of days.";

	static final String SUBCLASS_WITHOUT_CLASS = "A search folder can't filter by Subclass without a Class.";

	/** The rule's conditions as the routes name them, which a refusal of one names with its place */
	static final String CONDITION_FIELD = "rule.conditions[%d]";

	/** The most conditions a rule has */
	public static final int MAX_CONDITIONS = 10;

	/** The longest text a condition holds, in characters */
	public static final int MAX_TEXT = 200;

	/** The longest a condition's number is, written as {@link #shortest} writes it, its sign and point included */
	public static final int MAX_NUMBER = 30;

	private static final Logger log = LoggerFactory.getLogger(SearchFolderService.class);

	/** Large id lists are queried in chunks, and {@link #newest} reads as many documents at a time */
	private static final int CHUNK = 500;

	private final SearchFolderRuleDAO rules;

	private final FilingRules filingRules;

	private final MatterLocator locator;

	private final CacheEvictor evictor;

	private final NamedParameterJdbcTemplate jdbc;

	@Autowired
	public SearchFolderService(SearchFolderRuleDAO rules, FilingRules filingRules, MatterLocator locator,
			CacheEvictor evictor, DataSource dataSource) {
		this.rules = rules;
		this.filingRules = filingRules;
		this.locator = locator;
		this.evictor = evictor;
		this.jdbc = new NamedParameterJdbcTemplate(dataSource);
	}

	/**
	 * @return the service bean
	 */
	public static SearchFolderService get() {
		return Context.get(SearchFolderService.class);
	}

	/**
	 * Creates a search folder, which inherits its parent's permissions as any
	 * new folder does
	 *
	 * @param parentId where; the actor needs the add permission there
	 * @param name its name; it is trimmed
	 * @param rule its rule; the folder id in it is ignored
	 * @param actor the user who asks
	 * @return the new search folder
	 * @throws PersistenceException a refusal (a {@link HealdanRuleException}
	 *         with a message for the user), or an error at data layer
	 */
	@Transactional(rollbackFor = Exception.class)
	public Folder create(long parentId, String name, SearchFolderRule rule, User actor) throws PersistenceException {
		return run(() -> doCreate(parentId, name, rule, actor));
	}

	private Folder doCreate(long parentId, String name, SearchFolderRule rule, User actor)
			throws PersistenceException {
		String cleanName = cleanName(name);
		SearchFolderRule cleanRule = cleanRule(rule);
		FolderDAO dao = FolderDAO.get();
		Folder parent = dao.findById(parentId);
		if (parent == null)
			throw new HealdanRuleException(NO_PARENT);
		if (!dao.isPermissionAllowed(Permission.ADD, parentId, actor.getId()))
			throw new HealdanRuleException(NO_ADD);
		cleanRule = checkConditions(rules.follow(cleanRule.withFolderId(0L)), List.of());

		Folder vo = new Folder(cleanName);
		vo.setType(HealdanConstants.FOLDER_TYPE_SEARCH);
		vo.setTenantId(parent.getTenantId());
		Folder created = dao.create(parent, vo, true, history(actor));
		// The cache isn't transactional: a failure further on mustn't leave the folder cached
		evictor.evictFoldersOnRollback(List.of(created.getId()));
		rules.save(cleanRule.withFolderId(created.getId()));
		return created;
	}

	/**
	 * Changes a search folder's name and rule
	 *
	 * @param folderId the search folder; the actor needs the write permission
	 *        on it, and the rename permission when the name changes. In the
	 *        templates only admins may change it
	 * @param name its name; it is trimmed
	 * @param rule its rule; the folder id in it is ignored
	 * @param actor the user who asks
	 * @throws PersistenceException a refusal (a {@link HealdanRuleException}
	 *         with a message for the user), or an error at data layer
	 */
	@Transactional(rollbackFor = Exception.class)
	public void update(long folderId, String name, SearchFolderRule rule, User actor) throws PersistenceException {
		run(() -> {
			doUpdate(folderId, name, rule, actor);
			return null;
		});
	}

	private void doUpdate(long folderId, String name, SearchFolderRule rule, User actor)
			throws PersistenceException {
		FolderDAO dao = FolderDAO.get();
		Folder folder = dao.findById(folderId, true);
		if (folder == null)
			throw new HealdanRuleException(NO_SEARCH_FOLDER);
		// Permission first, so a user who can't write a folder doesn't learn what kind it is
		if (!dao.isWriteAllowed(folderId, actor.getId()))
			throw new HealdanRuleException(NO_WRITE);
		if (folder.getType() != HealdanConstants.FOLDER_TYPE_SEARCH)
			throw new HealdanRuleException(NO_SEARCH_FOLDER);
		String cleanName = cleanName(name);
		SearchFolderRule cleanRule = cleanRule(rule);
		// A template's rule is copied by every new matter
		filingRules.checkFolderEdit(folderId, actor);
		boolean renamed = !cleanName.equals(folder.getName());
		if (renamed && !dao.isPermissionAllowed(Permission.RENAME, folderId, actor.getId()))
			throw new HealdanRuleException(NO_RENAME);

		cleanRule = rules.follow(cleanRule.withFolderId(folderId));
		rules.save(checkConditions(cleanRule,
				rules.find(folderId).map(SearchFolderRule::conditions).orElse(List.of())));
		if (renamed) {
			FolderHistory history = history(actor);
			history.setEvent(FolderEvent.RENAMED);
			history.setFilenameOld(folder.getName());
			history.setPathOld(dao.computePathExtended(folderId));
			// The name alone: the type and the security reference stay as stored
			folder.setName(cleanName);
			evictor.evictFoldersOnRollback(List.of(folderId));
			dao.store(folder, history);
		}
	}

	/**
	 * Runs a search folder's rule
	 *
	 * @param folderId the search folder
	 * @param viewer who opens it
	 * @return the documents of the search folder's matter that match the rule
	 *         (with a window, those changed within it, by the viewer if the
	 *         rule says so) and the viewer can read, by their latest change,
	 *         newest first, or by their Edit Date where they have none; none
	 *         if the folder is not a live search folder in a matter, the viewer
	 *         can't read it or the rule can't be applied whole
	 * @throws PersistenceException error at data layer
	 */
	public List<Long> evaluate(long folderId, User viewer) throws PersistenceException {
		return readable(matching(folderId, viewer), new FolderReads(viewer)).stream().map(Match::docId).toList();
	}

	/**
	 * The newest documents a search folder shows
	 *
	 * @param documents the documents, in the rule's order
	 * @param more true if the search folder has more than these
	 */
	public record Found(List<Document> documents, boolean more) {

		public Found {
			documents = List.copyOf(documents);
		}
	}

	/**
	 * Runs a search folder's rule as {@link #evaluate} does, for a list: it
	 * also leaves out what no list shows the user, a document that isn't
	 * published to them, a legacy shortcut and one with no doc #. The documents
	 * are loaded in order, {@value #CHUNK} at a time, only until the limit is
	 * passed, so a large matter isn't loaded whole.
	 *
	 * @param searchFolder the search folder
	 * @param user who opens it, with its groups
	 * @param limit the most documents to give
	 * @return the newest of the documents, and whether there are more
	 * @throws PersistenceException error at data layer
	 */
	public Found newest(Folder searchFolder, User user, int limit) throws PersistenceException {
		FolderReads reads = new FolderReads(user);
		List<Document> documents = new ArrayList<>();
		for (List<Match> batch : chunks(matching(searchFolder.getId(), user))) {
			List<Match> readable = readable(batch, reads);
			if (readable.isEmpty())
				continue;
			Map<Long, Document> loaded = new HashMap<>();
			for (Document document : load(readable.stream().map(Match::docId).toList()))
				loaded.put(document.getId(), document);
			for (Match match : readable) {
				Document document = loaded.get(match.docId());
				if (document == null || !shows(document, match, user))
					continue;
				if (documents.size() == limit)
					return new Found(documents, true);
				documents.add(document);
			}
		}
		return new Found(documents, false);
	}

	/**
	 * @return whether a list shows the user a document they may read, as the
	 *         API's {@code ApiViews.shows} decides. One deleted or moved since
	 *         the rule ran isn't shown: it may have left the matter, and its
	 *         READ was asked of the folder it was in.
	 */
	private static boolean shows(Document document, Match match, User user) {
		return document.getDeleted() == 0 && document.getFolder().getId() == match.folderId()
				&& AccessChecks.visible(document, user) && document.getDocRef() == null
				&& TrashRecorder.docNumber(document.getCustomId()) != null;
	}

	/**
	 * @param docIds documents, at most {@value #CHUNK}
	 * @return those that aren't deleted, in any order
	 */
	List<Document> load(List<Long> docIds) throws PersistenceException {
		return DocumentDAO.get().findByWhere("_entity.id in (:ids)", Map.of("ids", docIds), null, null);
	}

	/**
	 * @return the documents that match the search folder's rule, in its order,
	 *         whether or not the viewer can read them; none if the folder is
	 *         not a live search folder in a matter that the viewer can read
	 */
	private List<Match> matching(long folderId, User viewer) throws PersistenceException {
		FolderDAO folders = FolderDAO.get();
		Folder folder = folders.findById(folderId);
		if (folder == null || folder.getType() != HealdanConstants.FOLDER_TYPE_SEARCH
				|| !folders.isReadAllowed(folderId, viewer.getId()))
			return List.of();
		Optional<SearchFolderRule> rule = rules.find(folderId);
		FolderPosition position = locator.locate(folder);
		if (rule.isEmpty() || !position.isInsideMatter())
			return List.of();
		if (rule.get().onlyMine() && rule.get().days() == null) {
			log.warn("The search folder #{} lists nothing: its rule asks for the viewer's own changes with no window",
					folderId);
			return List.of();
		}
		Optional<Offered> offered = offered(rule.get());
		if (offered.isEmpty())
			return List.of();
		return matching(rule.get(), offered.get(), subtree(position.workspaceId()), viewer.getId());
	}

	/**
	 * @return the documents the viewer can read, in the order given. As
	 *         DocumentDAO.getAllowedPermissions decides: a document with its own
	 *         ACL rows for the viewer's groups is asked one by one, any other
	 *         takes its folder's permissions, asked once per folder
	 */
	private List<Match> readable(List<Match> matches, FolderReads reads) throws PersistenceException {
		long viewerId = reads.user().getId();
		Set<Long> ownAcl = withOwnAcl(matches, viewerId);
		List<Match> readable = new ArrayList<>();
		for (Match match : matches)
			if (ownAcl.contains(match.docId()) ? DocumentDAO.get().isReadAllowed(match.docId(), viewerId)
					: reads.readable(match.folderId()))
				readable.add(match);
		return readable;
	}

	/**
	 * @return the documents among the matches that have ACL rows of their own
	 *         for one of the user's groups
	 */
	private Set<Long> withOwnAcl(List<Match> matches, long userId) {
		Set<Long> ids = new HashSet<>();
		for (List<Long> chunk : chunks(matches.stream().map(Match::docId).toList()))
			ids.addAll(jdbc.queryForList("""
					select distinct ld_docid from ld_document_acl
					 where ld_docid in (:ids)
					   and ld_groupid in (select ld_groupid from ld_usergroup where ld_userid = :user)
					""", Map.of("ids", chunk, "user", userId), Long.class));
		return ids;
	}

	/**
	 * @return the folder and every live folder below it, walked by parent id
	 */
	private List<Long> subtree(long rootId) {
		Set<Long> seen = new HashSet<>(List.of(rootId));
		List<Long> all = new ArrayList<>(seen);
		List<Long> level = List.of(rootId);
		while (!level.isEmpty()) {
			List<Long> next = new ArrayList<>();
			for (List<Long> chunk : chunks(level))
				for (Long child : jdbc.queryForList(
						"select ld_id from ld_folder where ld_deleted = 0 and ld_parentid in (:ids)",
						Map.of("ids", chunk), Long.class))
					if (seen.add(child))
						next.add(child);
			all.addAll(next);
			level = next;
		}
		return all;
	}

	/**
	 * A rule's conditions as filters on the properties its Class is offered
	 *
	 * @param filters the filters, all to be met
	 * @param limited the Classes of those that are limited to some, by the
	 *        property's name
	 */
	private record Offered(List<PropertyFilter> filters, Map<String, List<String>> limited) {
	}

	/**
	 * Finds each condition's property among those the rule can name, by its
	 * Class and its Kind, reading the properties and their Classes once
	 *
	 * @return the conditions as filters; empty, and logged, if one names a
	 *         property that isn't offered, or has a form its kind doesn't take
	 */
	private static Optional<Offered> offered(SearchFolderRule rule) {
		if (rule.conditions().isEmpty())
			return Optional.of(new Offered(List.of(), Map.of()));
		Map<String, RuleProperty> properties = properties(rule);

		List<PropertyFilter> filters = new ArrayList<>();
		Map<String, List<String>> limited = new HashMap<>();
		for (RuleCondition condition : rule.conditions()) {
			RuleProperty property = properties.get(condition.property());
			if (property == null) {
				log.warn("The search folder #{} lists nothing: its rule names the property {}, which its Class"
						+ " and Kind don't offer", rule.folderId(), condition.property());
				return Optional.empty();
			}
			try {
				// Everything the condition holds, so that a part its kind doesn't take is refused, not dropped
				filters.add(new PropertyFilter(property.column(), condition.values(), condition.none(),
						condition.text(), condition.min(), condition.max(), condition.from(), condition.to()));
			} catch (IllegalArgumentException e) {
				log.warn("The search folder #{} lists nothing: its rule's condition on the property {} can't be"
						+ " applied: {}", rule.folderId(), condition.property(), e.getMessage());
				return Optional.empty();
			}
			if (property.classes() != null)
				limited.put(condition.property(), property.classes());
		}
		return Optional.of(new Offered(filters, limited));
	}

	/** @return the properties the rule can hold a condition on, by name */
	private static Map<String, RuleProperty> properties(SearchFolderRule rule) {
		Map<String, RuleProperty> properties = new HashMap<>();
		PropertyScope.get().forRule(rule.docClass(), rule.kind() != SearchFolderRule.Kind.DOCUMENTS)
				.forEach(property -> properties.put(property.column().name(), property));
		return properties;
	}

	/**
	 * @return the time zone the days of an email's Sent and Received are
	 *         counted in: the server's own
	 */
	ZoneId zone() {
		return ZoneId.systemDefault();
	}

	/**
	 * @return the live documents in the folders that match the rule, by their
	 *         latest change, newest first (and the higher id first between
	 *         equals). With a window, those with a change in it; with none, all
	 *         of them, one with no change by its Edit Date.
	 */
	private List<Match> matching(SearchFolderRule rule, Offered offered, List<Long> folderIds, long viewerId) {
		MapSqlParameterSource params = new MapSqlParameterSource("events", HealdanConstants.CHANGE_EVENT_KEYS);
		StringBuilder joins = new StringBuilder();
		StringBuilder where = new StringBuilder();
		if (rule.kind() != SearchFolderRule.Kind.ALL) {
			where.append(rule.kind() == SearchFolderRule.Kind.EMAILS ? " and lower(d.ld_type) in (:emails)"
					: " and (d.ld_type is null or lower(d.ld_type) not in (:emails))");
			params.addValue("emails", HealdanConstants.EMAIL_EXTENSIONS);
		}
		// A document with no Class stored is of the Default Class, but has no Subclass of it
		if (rule.docClass() != null && rule.docSubclass() == null
				&& rule.docClass().equals(PropertyScope.get().classOf(null)))
			appendDefaultClass(where, params, rule.docClass());
		else
			appendValue(where, params, "docclass", HealdanConstants.ATTR_DOCCLASS, rule.docClass());
		appendValue(where, params, "docsubclass", HealdanConstants.ATTR_DOCSUBCLASS, rule.docSubclass());
		for (int i = 0; i < offered.filters().size(); i++) {
			PropertySql.Condition condition = PropertySql.condition(offered.filters().get(i), "d", "p" + i, params,
					offered.limited(), zone());
			joins.append(condition.join());
			where.append(" and ").append(condition.where());
		}

		String isChange = "h.ld_deleted = 0 and h.ld_event in (:events) and "
				+ HealdanConstants.NOT_LINK_REMOVED.formatted("h.");
		String inFolders = " where d.ld_deleted = 0 and d.ld_folderid in (:folders)";
		String sql;
		if (rule.days() == null)
			// The history is read for the order alone, by document, once the rest has decided
			sql = "select d.ld_id, d.ld_folderid, coalesce((select max(h.ld_date) from ld_history h"
					+ " where h.ld_docid = d.ld_id and " + isChange + "), " + FolderListing.EDIT_DATE + ")"
					+ " from ld_document d" + joins + inFolders + where;
		else {
			// From the start of the epoch at the earliest, whatever the window
			params.addValue("since", new Timestamp(
					Math.max(0L, System.currentTimeMillis() - rule.days() * HealdanConstants.DAY)));
			if (rule.onlyMine()) {
				where.append(" and h.ld_userid = :viewer");
				params.addValue("viewer", viewerId);
			}
			sql = "select h.ld_docid, d.ld_folderid, max(h.ld_date) from ld_history h"
					+ " join ld_document d on d.ld_id = h.ld_docid" + joins + inFolders + " and " + isChange
					+ " and h.ld_date >= :since" + where + " group by h.ld_docid, d.ld_folderid";
		}

		// A document is in one folder, so each chunk finds other documents
		List<Match> matches = new ArrayList<>();
		for (List<Long> chunk : chunks(folderIds)) {
			params.addValue("folders", chunk);
			matches.addAll(jdbc.query(sql, params,
					(rs, i) -> new Match(rs.getLong(1), rs.getLong(2), rs.getTimestamp(3).getTime())));
		}
		matches.sort(Comparator.comparingLong(Match::last).thenComparingLong(Match::docId).reversed());
		return matches;
	}

	/**
	 * Restricts the query to the documents of the Default Class: those that
	 * {@link #appendValue} would keep, and those with no Class or a blank one,
	 * as {@link PropertyScope} takes them
	 */
	private static void appendDefaultClass(StringBuilder sql, MapSqlParameterSource params, String docClass) {
		String stored = "(select x.ld_stringvalue from ld_document_ext x"
				+ " where x.ld_docid = d.ld_id and x.ld_name = :docclassname)";
		sql.append(" and (trim(%s) = :docclass or %s)".formatted(stored, PropertyScope.isBlank(stored)));
		params.addValue("docclassname", HealdanConstants.ATTR_DOCCLASS).addValue("docclass", docClass)
				.addValue(PropertyScope.BLANK_PARAM, PropertyScope.BLANK);
	}

	/**
	 * Restricts the query to the documents whose attribute has the value, if
	 * there is a value. The stored value is compared without the spaces at its
	 * ends, {@code trim()}, as the legacy doc # lookup compares (PostgreSQL
	 * plan, Decision Log 27): the rule's is stripped when it's saved, and
	 * PostgreSQL compares trailing spaces, which MariaDB, where the value may
	 * have been stored, ignored. A folder's listing filters and counts the
	 * stored value as it is.
	 */
	private static void appendValue(StringBuilder sql, MapSqlParameterSource params, String param,
			String attribute, String value) {
		if (value == null)
			return;
		sql.append("""
				 and exists (select 1 from ld_document_ext x where x.ld_docid = d.ld_id
				                and x.ld_name = :%1$sname and trim(x.ld_stringvalue) = :%1$s)
				""".formatted(param));
		params.addValue(param + "name", attribute).addValue(param, value);
	}

	/**
	 * A document that matches a rule
	 *
	 * @param docId the document
	 * @param folderId the folder it is in
	 * @param last when it last changed, or its Edit Date, in milliseconds
	 */
	private record Match(long docId, long folderId, long last) {
	}

	private static <T> List<List<T>> chunks(List<T> all) {
		List<List<T>> chunks = new ArrayList<>();
		for (int i = 0; i < all.size(); i += CHUNK)
			chunks.add(all.subList(i, Math.min(all.size(), i + CHUNK)));
		return chunks;
	}

	/**
	 * @return the name, trimmed
	 * @throws HealdanRuleException if it is empty or too long for a folder
	 *         name, or holds a character Healdan can't keep
	 *         ({@link StorableText})
	 */
	private static String cleanName(String name) throws HealdanRuleException {
		String clean = StringUtils.strip(name);
		if (StringUtils.isEmpty(clean) || clean.length() > MAX_NAME_LENGTH)
			throw new HealdanRuleException(BAD_NAME.formatted(MAX_NAME_LENGTH));
		if (!StorableText.holds(clean))
			throw new HealdanRuleException(CANT_KEEP_NAME);
		return clean;
	}

	/**
	 * @return the rule with a blank Class or Subclass as none, and its
	 *         conditions' values and texts trimmed, as what they're compared
	 *         with is
	 * @throws HealdanRuleException if the window is shorter than a day, only
	 *         the viewer's changes count with no window, or there is a Subclass
	 *         without a Class
	 */
	private static SearchFolderRule cleanRule(SearchFolderRule rule) throws HealdanRuleException {
		Objects.requireNonNull(rule, "rule");
		if (rule.days() != null && rule.days() < 1)
			throw new HealdanRuleException(BAD_DAYS);
		if (rule.days() == null && rule.onlyMine())
			throw new HealdanRuleException(ONLY_MINE_WITHOUT_DAYS);
		String docClass = StringUtils.stripToNull(rule.docClass());
		String docSubclass = StringUtils.stripToNull(rule.docSubclass());
		if (docSubclass != null && docClass == null)
			throw new HealdanRuleException(SUBCLASS_WITHOUT_CLASS);
		return new SearchFolderRule(rule.folderId(), rule.days(), rule.onlyMine(), rule.kind(), docClass,
				docSubclass, rule.conditions().stream().map(SearchFolderService::trimmed).toList());
	}

	private static RuleCondition trimmed(RuleCondition condition) {
		Set<String> values = new LinkedHashSet<>();
		condition.values().forEach(value -> values.add(StringUtils.stripToEmpty(value)));
		return new RuleCondition(condition.property(), values, condition.none(),
				StringUtils.stripToNull(condition.text()), condition.min(), condition.max(), condition.from(),
				condition.to());
	}

	/**
	 * Checks a rule's conditions against the properties it can name and
	 * their choices as they are now, so that none is saved that
	 * {@link #newest} couldn't apply. The caller holds the lists' lock shared
	 * ({@link SearchFolderRuleDAO#follow}), so what it finds stays so until the
	 * rule is saved.
	 *
	 * @param rule the rule, its words followed
	 * @param stored the conditions the search folder has now, whose people may
	 *        be kept though they were removed since
	 * @return the rule, its numbers without the zeros that say nothing
	 * @throws FieldRefusal naming each condition refused by its place, one field
	 *         for each thing wrong
	 */
	private SearchFolderRule checkConditions(SearchFolderRule rule, List<RuleCondition> stored) throws FieldRefusal {
		if (rule.conditions().isEmpty())
			return rule;
		if (rule.conditions().size() > MAX_CONDITIONS)
			throw new FieldRefusal(List.of(new Field(CONDITION_FIELD.formatted(MAX_CONDITIONS), FieldRefusal.INVALID,
					"A rule can have %d conditions at most.".formatted(MAX_CONDITIONS))));
		Map<String, RuleProperty> offered = properties(rule);
		// The caller's session may hold the profile as it was before a property's removal
		Set<String> existing = new HashSet<>(jdbc.queryForList(
				"select ld_name from ld_template_ext where ld_templateid = :template",
				new MapSqlParameterSource("template", HealdanSettings.get().profileTemplateId()), String.class));
		offered.keySet().retainAll(existing);

		List<Field> refused = new ArrayList<>();
		Set<String> named = new HashSet<>();
		for (int i = 0; i < rule.conditions().size(); i++) {
			RuleCondition condition = rule.conditions().get(i);
			String field = CONDITION_FIELD.formatted(i);
			PropertyColumn property = offered.containsKey(condition.property())
					? offered.get(condition.property()).column()
					: null;
			if (!existing.contains(condition.property()))
				// Its label went with it, and no Class would bring it back
				refused.add(new Field(field + ".property", NotOffered.CODE,
						"This condition is on a property that no longer exists. Remove the condition."));
			else if (property == null)
				refused.add(new Field(field + ".property", NotOffered.CODE,
						whyNotOffered(condition.property(), rule.docClass())));
			else if (!named.add(condition.property()))
				refused.add(new Field(field + ".property", FieldRefusal.INVALID,
						"%s is in the rule twice. A rule has one condition on each property."
								.formatted(property.label())));
			else {
				Set<String> kept = new HashSet<>();
				for (RuleCondition before : stored)
					if (before.property().equals(condition.property()))
						kept.addAll(before.values());
				checkCondition(field, property, condition, kept, refused);
			}
		}
		if (!refused.isEmpty())
			throw new FieldRefusal(refused);
		return new SearchFolderRule(rule.folderId(), rule.days(), rule.onlyMine(), rule.kind(), rule.docClass(),
				rule.docSubclass(), rule.conditions().stream().map(SearchFolderService::plain).toList());
	}

	/** @return the sentence that says why a rule can't name a property that exists */
	private static String whyNotOffered(String property, String docClass) {
		String label = label(property);
		// The Kind's doing: with another, the rule is offered it. One the profile hides is offered to no rule
		if (PropertyScope.get().forAnyRule().stream()
				.anyMatch(offered -> offered.emailsOnly() && offered.column().name().equals(property)))
			return "%s is a property of emails only. Choose another Kind, or remove the condition.".formatted(label);
		if (ProfileSchema.get().isBuiltIn(property))
			return "%s can't be in a rule's conditions. Remove the condition.".formatted(label);
		return docClass == null
				? "%s isn't a property of every Class. Choose another, or give the rule a Class that has it."
						.formatted(label)
				: "%s isn't a property of Class %s. Choose another.".formatted(label, docClass);
	}

	/** @return the label of a property that isn't offered; its internal name if it has none */
	private static String label(String property) {
		Attribute attribute = ProfileSchema.get().template().getAttribute(property);
		return attribute == null ? property : StringUtils.defaultIfBlank(attribute.getLabel(), property);
	}

	/** What a condition holds, by the name the routes give it */
	private static Set<String> parts(RuleCondition condition) {
		Set<String> parts = new LinkedHashSet<>();
		if (!condition.values().isEmpty())
			parts.add("values");
		if (condition.text() != null)
			parts.add("text");
		if (condition.min() != null)
			parts.add("min");
		if (condition.max() != null)
			parts.add("max");
		if (condition.from() != null)
			parts.add("from");
		if (condition.to() != null)
			parts.add("to");
		return parts;
	}

	/**
	 * Checks one condition, whose property is offered
	 *
	 * @param field the condition as the routes name it
	 * @param kept the values its search folder's stored condition on the
	 *        property holds
	 * @param refused where to add what's wrong
	 */
	private void checkCondition(String field, PropertyColumn property, RuleCondition condition, Set<String> kept,
			List<Field> refused) {
		String label = property.label();
		Set<String> taken = switch (property.type()) {
		case STRING -> Set.of(property.list() ? "values" : "text");
		case INTEGER, DOUBLE -> Set.of("min", "max");
		case DATE -> Set.of("from", "to");
		// A Person, and a Yes or No
		default -> Set.of("values");
		};
		Set<String> parts = parts(condition);
		boolean fits = true;
		for (String part : parts)
			if (!taken.contains(part)) {
				refused.add(new Field(field + "." + part, FieldRefusal.INVALID,
						"%s doesn't take that kind of condition.".formatted(label)));
				fits = false;
			}
		if (!fits)
			return;
		if (parts.isEmpty()) {
			if (!condition.none())
				refused.add(new Field(field, FieldRefusal.REQUIRED,
						"Say what %s has to be, or remove the condition.".formatted(label)));
			return;
		}
		if (condition.none() && !taken.contains("values")) {
			refused.add(new Field(field + ".none", FieldRefusal.INVALID,
					"Ask for no value of %s, or for a value, not both.".formatted(label)));
			return;
		}

		switch (property.type()) {
		case STRING -> {
			if (property.list())
				checkValues(field, label, condition, ListWords.get().choices(property.name())::contains,
						value -> "%s isn't in %s's list any more. Choose another.".formatted(value, label), refused);
			else
				checkText(field, label, condition.text(), refused);
		}
		case USER -> checkValues(field, label, condition, username -> kept.contains(username) || isUser(username),
				"There's no user %s. Choose another."::formatted, refused);
		case BOOLEAN -> {
			if (!Set.of(PropertyFilter.YES, PropertyFilter.NO).containsAll(condition.values()))
				refused.add(new Field(field + ".values", FieldRefusal.INVALID,
						"%s can only be yes or no.".formatted(label)));
		}
		case DATE -> {
			boolean years = checkYear(field + ".from", label, condition.from(), refused)
					& checkYear(field + ".to", label, condition.to(), refused);
			if (years && condition.from() != null && condition.to() != null
					&& condition.from().isAfter(condition.to()))
				refused.add(new Field(field + ".to", FieldRefusal.INVALID,
						"%s's last day can't be before its first.".formatted(label)));
		}
		default -> {
			boolean numbers = checkNumber(field + ".min", label, condition.min(), refused)
					& checkNumber(field + ".max", label, condition.max(), refused);
			if (numbers && condition.min() != null && condition.max() != null
					&& condition.min().compareTo(condition.max()) > 0)
				refused.add(new Field(field + ".max", FieldRefusal.INVALID,
						"%s's most can't be less than its least.".formatted(label)));
		}
		}
	}

	/** Refuses the first value that is empty or isn't one of the property's */
	private static void checkValues(String field, String label, RuleCondition condition, Predicate<String> known,
			UnaryOperator<String> message, List<Field> refused) {
		for (String value : condition.values())
			if (value.isEmpty()) {
				refused.add(new Field(field + ".values", FieldRefusal.REQUIRED,
						"A value chosen for %s is empty. Choose another, or remove it.".formatted(label)));
				return;
			} else if (!known.test(value)) {
				refused.add(new Field(field + ".values", NotOffered.CODE, message.apply(value)));
				return;
			}
	}

	private boolean isUser(String username) {
		return StorableText.holds(username) && Boolean.TRUE.equals(jdbc.queryForObject(
				"select exists (select 1 from ld_user where ld_deleted = 0 and ld_username = :username)",
				Map.of("username", username), Boolean.class));
	}

	private static void checkText(String field, String label, String text, List<Field> refused) {
		if (!StorableText.holds(text))
			refused.add(new Field(field + ".text", FieldRefusal.INVALID,
					"The text for %s can't contain %s.".formatted(label, StorableText.CANT_KEEP)));
		else if (text.codePointCount(0, text.length()) > MAX_TEXT)
			refused.add(new Field(field + ".text", FieldRefusal.TOO_LONG,
					"The text for %s can't be longer than %d characters.".formatted(label, MAX_TEXT)));
	}

	/** @return false, with a refusal added, for a day outside the years 0001 to 9999 */
	private static boolean checkYear(String field, String label, LocalDate day, List<Field> refused) {
		if (day == null || day.getYear() >= 1 && day.getYear() <= 9999)
			return true;
		refused.add(new Field(field, FieldRefusal.OUT_OF_RANGE,
				"A day for %s has to be in the years 0001 to 9999.".formatted(label)));
		return false;
	}

	/**
	 * @return the number written plainly, with no exponent, and with no zero before its point, as in {@code .5}: the
	 *         fewest characters it can be typed in, but for zeros that say nothing
	 */
	public static String shortest(BigDecimal number) {
		return number.toPlainString().replaceFirst("^(-?)0\\.", "$1.");
	}

	/** @return false, with a refusal added, for a number longer than {@link #MAX_NUMBER} as {@link #shortest} */
	private static boolean checkNumber(String field, String label, BigDecimal number, List<Field> refused) {
		// The digits first, as writing out a vast exponent would fill the memory
		if (number == null || number.precision() <= MAX_NUMBER && Math.abs((long) number.scale()) <= MAX_NUMBER
				&& shortest(number).length() <= MAX_NUMBER)
			return true;
		refused.add(new Field(field, FieldRefusal.INVALID,
				"A number for %s can't be longer than %d characters.".formatted(label, MAX_NUMBER)));
		return false;
	}

	private static RuleCondition plain(RuleCondition condition) {
		return new RuleCondition(condition.property(), condition.values(), condition.none(), condition.text(),
				plain(condition.min()), plain(condition.max()), condition.from(), condition.to());
	}

	/** @return the number as the database gives it back, without zeros after its decimals: 5 for 5.00 */
	private static BigDecimal plain(BigDecimal number) {
		if (number == null)
			return null;
		BigDecimal stripped = number.stripTrailingZeros();
		return stripped.scale() < 0 ? stripped.setScale(0) : stripped;
	}

	private static FolderHistory history(User actor) {
		FolderHistory history = new FolderHistory();
		history.setUser(actor);
		return history;
	}

	/**
	 * Runs the work as a search-folder operation, passing its refusals on as
	 * they are
	 */
	private static <T> T run(Callable<T> work) throws PersistenceException {
		try {
			return HealdanOperation.run(HealdanOperation.Kind.SEARCH_FOLDER, work);
		} catch (PersistenceException | RuntimeException e) {
			throw e;
		} catch (Exception e) {
			throw new PersistenceException(e.getMessage(), e);
		}
	}
}
