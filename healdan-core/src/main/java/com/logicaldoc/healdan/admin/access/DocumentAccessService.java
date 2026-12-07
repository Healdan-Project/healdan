// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.access;

import java.util.ArrayList;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

import javax.sql.DataSource;

import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import com.logicaldoc.core.PersistenceException;
import com.logicaldoc.core.document.Document;
import com.logicaldoc.core.document.DocumentAccessControlEntry;
import com.logicaldoc.core.document.DocumentDAO;
import com.logicaldoc.core.document.DocumentEvent;
import com.logicaldoc.core.document.DocumentHistory;
import com.logicaldoc.core.folder.Folder;
import com.logicaldoc.core.folder.FolderDAO;
import com.logicaldoc.core.security.Permission;
import com.logicaldoc.core.security.user.Group;
import com.logicaldoc.core.security.user.GroupDAO;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.healdan.HealdanRuleException;
import com.logicaldoc.healdan.admin.AdminArea;
import com.logicaldoc.healdan.admin.AdminEvent;
import com.logicaldoc.healdan.admin.AdminEvent.Change;
import com.logicaldoc.healdan.admin.AdminEvents;
import com.logicaldoc.healdan.admin.audit.AuditRow;
import com.logicaldoc.healdan.matter.FolderPosition.Kind;
import com.logicaldoc.healdan.matter.MatterLocator;
import com.logicaldoc.healdan.rules.FilingRules;
import com.logicaldoc.healdan.security.AccessChecks;
import com.logicaldoc.healdan.security.AclMath;
import com.logicaldoc.healdan.security.PermissionsDocumentListener;
import com.logicaldoc.healdan.util.CacheEvictor;
import com.logicaldoc.util.spring.Context;

/**
 * A document's exceptions to its folder's permissions (User app gaps spec, section 9). In LogicalDOC a group's row on
 * a document that grants something is that group's access to it, whatever the folder says, and with no such row its
 * people get what the folder gives. So a row can lower a group, raise one, or let in someone the folder doesn't, but
 * can't keep out anyone the folder lets in.
 * <p>
 * Anyone with Security on the document changes them, administrators included, under these rules, the first two the
 * folder's ({@link AccessRules}), each checked before anything is written, so a refusal changes nothing:
 * <ul>
 * <li>a group or person that no longer exists is refused, but a deleted group the document already grants something
 * may stay;</li>
 * <li>{@code guest} and a read-only person's own group get Read Only at most, as on a folder, the cap binding only what
 * a row adds to what the document grants that group now;</li>
 * <li>a row that grants nothing is refused, with {@link PermissionsDocumentListener}'s words, as it would keep no one
 * out;</li>
 * <li>a new or changed row without Read is refused ({@link #NO_READ}), as LogicalDOC would keep its group out of a
 * document the folder lets them read; a row already stored that comes back as it is may stay, so one LogicalDOC or the
 * Classic Interface left doesn't block every other change;</li>
 * <li>and, checked after the store so its refusal rolls the store back, someone who isn't an administrator still holds
 * Security on the document afterwards ({@link FolderAccessService#LOCKOUT}).</li>
 * </ul>
 * The rows are stored through {@link DocumentDAO#store} with the event {@code PERMISSION}, so LogicalDOC's listeners
 * run and the document's history shows the change, then recorded in the administration record as
 * {@code document.access-changed}, inside the save's transaction, each row as it's stored. A save that changes nothing
 * writes and records nothing.
 */
@Service
public class DocumentAccessService {

	/** A change without Security on the document */
	static final String NO_SECURITY = "You need the security permission on this document to change who can use it.";

	static final String NO_DOCUMENT = "That document no longer exists.";

	/** A legacy shortcut, whose permissions are its document's */
	static final String SHORTCUT = "A shortcut has no permissions of its own: change those of the document it "
			+ "points to.";

	/** A document in a template, which isn't a matter's (User app gaps spec, section 9.3) */
	static final String TEMPLATE = "Only an administrator can change who can use a template's documents.";

	/** The record's action */
	static final String CHANGED = "document.access-changed";

	/** A row without Read, which under LogicalDOC's rule would keep its group out */
	static final String NO_READ = "An exception must let %s read the document: an exception can't keep out anyone "
			+ "the folder lets in. To keep someone out of a document, move it to a folder they can't read.";

	/** A document's rows */
	private static final String ROWS = "select ld_groupid, " + String.join(", ", AccessChecks.PERMISSION_COLUMNS)
			+ " from ld_document_acl where ld_docid = ?";


	private final FolderAccessService folders;

	private final MatterLocator locator;

	private final AdminEvents events;

	private final CacheEvictor evictor;

	private final JdbcTemplate jdbc;

	@Autowired
	public DocumentAccessService(FolderAccessService folders, MatterLocator locator, AdminEvents events,
			CacheEvictor evictor, DataSource dataSource) {
		this.folders = folders;
		this.locator = locator;
		this.events = events;
		this.evictor = evictor;
		this.jdbc = new JdbcTemplate(dataSource);
	}

	/**
	 * @return the bean in the application context
	 */
	public static DocumentAccessService get() {
		return Context.get(DocumentAccessService.class);
	}

	/**
	 * @param document a document the actor can read
	 * @param actor who asks
	 * @return who can use it: its folder's rows and its own, read afresh
	 * @throws PersistenceException {@link #NO_DOCUMENT} as a {@link HealdanRuleException} if it's gone, or an error at
	 *         data layer
	 */
	public DocumentAccess read(Document document, User actor) throws PersistenceException {
		Objects.requireNonNull(actor, "actor");
		Document current = existing(document);
		Folder folder = FolderDAO.get().findById(current.getFolder().getId());
		Long ownersGroup = folders.ownersGroup(locator.locate(folder));

		// The owner has no rule of their own on a document: their exception is anyone's
		List<AccessRow> exceptions = new ArrayList<>();
		for (AccessRow row : folders.rows(rows(current.getId()), null))
			exceptions.add(new AccessRow(row.groupId(), row.name(), row.person(), row.userId(),
					AccessLevel.ofDocument(row.permissions()), row.permissions(), false));
		return new DocumentAccess(current.getId(), folder.getId(), folder.getName(),
				folders.rows(AclMath.effective(folder.getId()), ownersGroup), List.copyOf(exceptions),
				placeRefusal(current, folder) == null && AccessChecks.allowed(actor, Permission.SECURITY, current));
	}

	/**
	 * Gives the document exactly these exceptions: each group or person gets the flags its row gives, and every row it
	 * had before goes. An empty list removes them all, so everyone gets what the folder gives.
	 *
	 * @param document the document
	 * @param exceptions its rows, each group or person once, each with a document's permissions
	 *        ({@link AccessLevel#documentPermissions()})
	 * @param actor who saves them
	 * @return who can use it now
	 * @throws PersistenceException a refusal: an {@link AccessDeniedException} for a legacy shortcut
	 *         ({@link #SHORTCUT}) or a document in a template ({@link #TEMPLATE}), whoever asks, and for an actor
	 *         without Security on the document ({@link #NO_SECURITY}); a {@link HealdanRuleException} with its
	 *         sentence for a row a rule refuses, and for rows that would take a non-administrator's Security away
	 *         ({@link FolderAccessService#LOCKOUT}); or an error at data layer
	 * @throws IllegalArgumentException for a row that names neither a group nor a person, or both, a group or person
	 *         an earlier row named, or a permission a document's row can't hold (Add, Import, Export or Store)
	 */
	@Transactional(rollbackFor = Exception.class)
	public DocumentAccess save(Document document, List<AccessGrant> exceptions, User actor)
			throws PersistenceException {
		Objects.requireNonNull(actor, "actor");
		Objects.requireNonNull(exceptions, "exceptions");
		Document current = existing(document);
		long docId = current.getId();
		// Where it is first, whoever asks, as the folder service refuses a holder a template's folder
		String refused = placeRefusal(current, FolderDAO.get().findById(current.getFolder().getId()));
		if (refused != null)
			throw new AccessDeniedException(refused);
		// Read afresh: LogicalDOC gives an administrator every permission
		if (!AccessChecks.allowed(actor, Permission.SECURITY, current))
			throw new AccessDeniedException(NO_SECURITY);

		for (AccessGrant grant : exceptions)
			for (Permission flag : Objects.requireNonNull(grant.permissions(), "permissions"))
				if (!AccessLevel.FULL_ACCESS.documentPermissions().contains(flag))
					throw new IllegalArgumentException("A document's row can't hold " + flag);

		// The folder's rules 1 and 2, rows that grant nothing kept for the listener's rule
		Map<Long, Set<Permission>> before = rows(docId);
		Map<Long, Set<Permission>> after = AccessRules.resolve(exceptions, before, folders::personalGroupId, true);
		// A row stored before that comes back as it is may stay, as LogicalDOC or the Classic Interface left it
		Set<Long> unchanged = new TreeSet<>();
		after.forEach((group, flags) -> {
			if (flags.equals(before.get(group)))
				unchanged.add(group);
		});
		List<DocumentAccessControlEntry> entries = new ArrayList<>();
		for (Map.Entry<Long, Set<Permission>> row : after.entrySet()) {
			AccessRules.checkReadOnlyCap(row.getKey(), AccessRules.added(row.getValue(), before.get(row.getKey())));
			Group group = GroupDAO.get().findById(row.getKey());
			if (group != null && group.isGuest())
				// As LogicalDOC stores a guest's row, so what's recorded is what's stored
				row.getValue().removeAll(PermissionsDocumentListener.NOT_FOR_GUESTS);
			DocumentAccessControlEntry entry = new DocumentAccessControlEntry(row.getKey());
			entry.grantPermissions(row.getValue());
			entries.add(entry);
		}
		// The listener's rule, before the store: LogicalDOC's store logs a listener's refusal as an error
		PermissionsDocumentListener.check(entries);
		// Under LogicalDOC's rule a row without Read would keep its group out of what the folder lets them read
		for (Map.Entry<Long, Set<Permission>> row : after.entrySet())
			if (!unchanged.contains(row.getKey()) && !row.getValue().contains(Permission.READ))
				throw new HealdanRuleException(NO_READ.formatted(AclMath.describe(row.getKey())));

		if (after.equals(before))
			return read(current, actor);

		// The cache isn't transactional: a rollback, such as the lockout's, mustn't leave the new rows cached
		evictor.evictDocumentsOnRollback(List.of(docId));
		Document stored = DocumentDAO.get().findById(docId, true);
		stored.getAccessControlList().clear();
		entries.forEach(stored::addAccessControlEntry);
		DocumentHistory history = new DocumentHistory();
		history.setUser(actor);
		history.setEvent(DocumentEvent.PERMISSION);
		DocumentDAO.get().store(stored, history);

		// LogicalDOC's store swallows a flush that fails, and the transaction would then roll back unseen at its end
		if (!rows(docId, false).equals(after))
			throw new PersistenceException("The permissions of document %d weren't stored".formatted(docId));
		Map<Long, Set<Permission>> written = rows(docId);
		if (!FilingRules.get().isAdmin(actor))
			FolderAccessService.requireStillHolds(actor, Permission.SECURITY, stored);
		record(stored, before, written, actor);
		return read(stored, actor);
	}

	/**
	 * The documents the User app doesn't change, whoever asks, administrators too, as the folder service refuses a
	 * {@link AccessActor#HOLDER} a template's folder: a legacy shortcut, and a document in a template. A document
	 * anywhere else, one directly in a Store's own folder included, is the route's to judge.
	 *
	 * @param document the document, read afresh
	 * @param folder its folder
	 * @return the refusal's sentence, {@link #SHORTCUT} or {@link #TEMPLATE}; null where a change may be made
	 * @throws PersistenceException error at data layer
	 */
	private String placeRefusal(Document document, Folder folder) throws PersistenceException {
		if (document.getDocRef() != null)
			return SHORTCUT;
		Kind kind = locator.locate(folder).kind();
		return kind == Kind.IN_TEMPLATES || kind == Kind.TEMPLATES_STORE ? TEMPLATE : null;
	}

	/**
	 * @return the document, read afresh
	 * @throws HealdanRuleException {@link #NO_DOCUMENT} if it's gone
	 */
	private static Document existing(Document document) throws PersistenceException {
		Objects.requireNonNull(document, "document");
		Document current = DocumentDAO.get().findById(document.getId());
		if (current == null || current.getDeleted() != 0)
			throw new HealdanRuleException(NO_DOCUMENT);
		return current;
	}

	/**
	 * @return the document's rows that grant something, by group, those of groups deleted with no one left in them left
	 *         out, read with JDBC so a rollback's leftovers in the cache don't show
	 */
	private Map<Long, Set<Permission>> rows(long docId) {
		return rows(docId, true);
	}

	/**
	 * @param live whether to leave out the rows of groups deleted with no one left in them
	 * @return the document's rows that grant something, by group
	 */
	private Map<Long, Set<Permission>> rows(long docId, boolean live) {
		Map<Long, Set<Permission>> rows = new TreeMap<>();
		jdbc.query(live ? ROWS + " and " + AclMath.LIVE_GROUPS : ROWS, rs -> {
			Set<Permission> granted = EnumSet.noneOf(Permission.class);
			for (String column : AccessChecks.PERMISSION_COLUMNS)
				if (rs.getInt(column) == 1)
					granted.add(Permission.valueOf(column.substring("ld_".length()).toUpperCase(Locale.ROOT)));
			if (!granted.isEmpty())
				rows.put(rs.getLong("ld_groupid"), granted);
		}, docId);
		return rows;
	}

	/**
	 * Records the change: each row that changed, by whom it grants ({@link FolderAccessService#rowName}), its flags
	 * before and after
	 */
	private void record(Document document, Map<Long, Set<Permission>> before, Map<Long, Set<Permission>> after,
			User actor) {
		Map<String, Change> changes = new HashMap<>();
		Set<Long> groups = new TreeSet<>(before.keySet());
		groups.addAll(after.keySet());
		for (long group : groups)
			if (!Objects.equals(before.get(group), after.get(group)))
				changes.put(FolderAccessService.rowName(group), new Change(FolderAccessService.flags(before.get(group)),
						FolderAccessService.flags(after.get(group))));
		if (!changes.isEmpty())
			events.record(new AdminEvent(AdminArea.MATTERS, CHANGED, AuditRow.DOCUMENT, document.getId(), label(document),
					changes), actor);
	}

	/**
	 * @return how the record names a document, as the Search Index's records do: {@code # 1042 Lease.pdf}
	 */
	private static String label(Document document) {
		String number = document.getCustomId();
		String name = document.getFileName();
		boolean numbered = number != null && !number.isBlank();
		if (name == null || name.isBlank())
			return numbered ? "# " + number.strip() : null;
		return numbered ? "# " + number.strip() + " " + name : name;
	}
}
