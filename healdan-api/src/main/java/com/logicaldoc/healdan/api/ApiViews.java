// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api;

import java.util.ArrayList;
import java.util.Collection;
import java.util.Date;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;

import org.apache.commons.io.FilenameUtils;
import org.apache.commons.lang.StringUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.logicaldoc.core.PersistenceException;
import com.logicaldoc.core.document.Document;
import com.logicaldoc.core.document.DocumentDAO;
import com.logicaldoc.core.document.DocumentEvent;
import com.logicaldoc.core.document.DocumentHistory;
import com.logicaldoc.core.document.DocumentHistoryDAO;
import com.logicaldoc.core.document.DocumentStatus;
import com.logicaldoc.core.folder.Folder;
import com.logicaldoc.core.folder.FolderDAO;
import com.logicaldoc.core.security.Permission;
import com.logicaldoc.core.security.Session;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.core.security.user.UserSource;
import com.logicaldoc.healdan.HealdanConstants;
import com.logicaldoc.healdan.api.model.AuthorRef;
import com.logicaldoc.healdan.api.model.ClientRef;
import com.logicaldoc.healdan.api.model.DeviceView;
import com.logicaldoc.healdan.api.model.DocumentView;
import com.logicaldoc.healdan.api.model.EmailView;
import com.logicaldoc.healdan.api.model.FolderRef;
import com.logicaldoc.healdan.api.model.FolderView;
import com.logicaldoc.healdan.api.model.HeldOnView;
import com.logicaldoc.healdan.api.model.HoldView;
import com.logicaldoc.healdan.api.model.MatterRef;
import com.logicaldoc.healdan.api.model.MatterView;
import com.logicaldoc.healdan.api.model.PropertyColumnView;
import com.logicaldoc.healdan.api.model.PropertyColumnsView;
import com.logicaldoc.healdan.api.model.StoreRef;
import com.logicaldoc.healdan.api.model.UserRef;
import com.logicaldoc.healdan.api.model.UserView;
import com.logicaldoc.healdan.listing.DocumentAuthors;
import com.logicaldoc.healdan.listing.DocumentAuthors.Author;
import com.logicaldoc.healdan.listing.DocumentExtras;
import com.logicaldoc.healdan.listing.DocumentExtras.Extras;
import com.logicaldoc.healdan.listing.DocumentPropertyValues;
import com.logicaldoc.healdan.listing.FileKinds;
import com.logicaldoc.healdan.matter.Client;
import com.logicaldoc.healdan.matter.ClientDAO;
import com.logicaldoc.healdan.matter.FolderPosition;
import com.logicaldoc.healdan.matter.Matter;
import com.logicaldoc.healdan.matter.MatterDisplay;
import com.logicaldoc.healdan.matter.MatterLocator;
import com.logicaldoc.healdan.profile.OfferedColumns;
import com.logicaldoc.healdan.profile.PropertyColumn;
import com.logicaldoc.healdan.security.AccessChecks;
import com.logicaldoc.healdan.token.DeviceHolds;

/**
 * Turns CE's and Healdan's objects into the API's views.
 */
public final class ApiViews {

	private static final Logger log = LoggerFactory.getLogger(ApiViews.class);

	/** A document's fields when it has none of them */
	private static final Extras NO_EXTRAS = new Extras(null, null, null, null, null, null);

	private ApiViews() {
	}

	/**
	 * What a list reads for its page's documents at once, so a row's view
	 * asks the database for none of it
	 *
	 * @param authors the documents' Authors, by id
	 * @param extras the documents' Class, Subclass, Typist and email fields,
	 *        by id
	 */
	record RowReads(Map<Long, Author> authors, Map<Long, Extras> extras) {

		/**
		 * @param docIds documents' ids
		 * @return what their rows show, read in one go; nothing is read for
		 *         no ids
		 */
		static RowReads of(Collection<Long> docIds) {
			return new RowReads(DocumentAuthors.get().of(docIds), DocumentExtras.get().of(docIds));
		}
	}

	/**
	 * @param user a user, with its groups
	 * @return the user's view; a blank email or language is null
	 */
	public static UserView user(User user) {
		return new UserView(user.getId(), user.getUsername(), user.getFullName(),
				StringUtils.defaultIfBlank(user.getEmail(), null), StringUtils.defaultIfBlank(user.getLanguage(), null),
				user.isAdmin(), user.getSource() == UserSource.DEFAULT);
	}

	/**
	 * @param id a user's id, or null
	 * @param name the name recorded with it
	 * @return a reference to the user, or null when there's no id
	 */
	public static UserRef userRef(Long id, String name) {
		return id == null ? null : new UserRef(id, name);
	}

	/**
	 * @param d a document
	 * @return whether it has a numeric doc #. Lists leave out one that
	 *         hasn't, rather than fail the page.
	 */
	public static boolean hasDocNumber(Document d) {
		String customId = d.getCustomId();
		boolean numbered = customId != null && !customId.isEmpty() && customId.length() <= 18
				&& customId.chars().allMatch(c -> c >= '0' && c <= '9');
		if (!numbered)
			log.debug("Leaving document {} out of a list: its doc # '{}' isn't a number", d.getId(), customId);
		return numbered;
	}

	/**
	 * @param d a document
	 * @return whether the API shows it: it has a numeric doc # and is in a
	 *         Store, like every folder the API shows, and is no legacy shortcut
	 *         (a row with {@code ld_docref}, whose own address is
	 *         {@code 404}). Elsewhere it answers like one that doesn't exist.
	 * @throws PersistenceException error at data layer
	 */
	public static boolean shows(Document d) throws PersistenceException {
		return shows(d, MatterLocator.get().locate(d.getFolder().getId()));
	}

	/**
	 * As {@link #shows(Document)}, for a caller that knows where the
	 * document's folder sits, such as a search checking many hits
	 *
	 * @param d a document
	 * @param folder where the document's folder sits
	 * @return whether the API shows it
	 */
	static boolean shows(Document d, FolderPosition folder) {
		return d.getDocRef() == null && hasDocNumber(d) && folder.isUnderAStore();
	}

	/**
	 * @param d a document the caller may read
	 * @param caller the signed-in user, with its groups
	 * @return the document's view; {@code canEdit} and {@code canOpen} also ask
	 *         that the current request's session may open the document
	 *         ({@link #opens})
	 * @throws PersistenceException error at data layer
	 */
	public static DocumentView document(Document d, User caller) throws PersistenceException {
		return document(d, caller, rows(List.of(d)));
	}

	/**
	 * As {@link #document(Document, User)}, for a list that read what its
	 * documents' rows show at once ({@link #rows})
	 *
	 * @param d a document the caller may read
	 * @param caller the signed-in user, with its groups
	 * @param rows what the list's documents' rows show, by id
	 * @return the document's view
	 * @throws PersistenceException error at data layer
	 */
	static DocumentView document(Document d, User caller, RowReads rows) throws PersistenceException {
		FolderPosition position = MatterLocator.get().locate(d.getFolder().getId());
		return document(d, caller, folderKind(position), matterOf(position), rows);
	}

	/**
	 * @param documents the documents of a list
	 * @return what their rows show, by id, read in one go
	 */
	static RowReads rows(Collection<Document> documents) {
		return RowReads.of(documents.stream().map(Document::getId).toList());
	}

	/**
	 * @param d a document the caller may read
	 * @param caller the signed-in user, with its groups
	 * @param folderKind the kind of the document's folder
	 * @param matter the matter of the document's folder, or null
	 * @param rows what the list's documents' rows show, by id
	 * @return the document's view, for a listing that knows its folder
	 * @throws PersistenceException error at data layer
	 */
	static DocumentView document(Document d, User caller, String folderKind, MatterRef matter, RowReads rows)
			throws PersistenceException {
		long folderId = d.getFolder().getId();
		HoldView hold = hold(d, caller);
		Caller current = Caller.current();
		// One lookup for both, as CE's check of one permission reads them all
		Set<Permission> allowed = DocumentDAO.get().getAllowedPermissions(d.getId(), caller.getId());
		boolean unprotected = opens(d, current.session());
		// As the check-out and the save decide: no one else's hold, no lock at all (spec correction 10), and not
		// the caller's on another device (M3 spec section 9.4)
		boolean canEdit = allowed.contains(Permission.WRITE) && !d.isImmutable()
				&& d.getStatus() != DocumentStatus.ARCHIVED
				&& (hold == null || checkedOutBy(d, caller) && heldHere(hold, current)) && unprotected;
		// As the content and the thumbnail decide
		boolean canOpen = allowed.contains(Permission.DOWNLOAD) && unprotected;
		long docNumber = Long.parseLong(d.getCustomId());
		String kind = FileKinds.of(FilenameUtils.getExtension(d.getFileName()));
		Extras extras = rows.extras().getOrDefault(d.getId(), NO_EXTRAS);
		// Only an email's: CE's screens can give any document the email properties. By its type, as the sorts by From,
		// To and Sent and the File Type filter decide (FolderListing), not by its name, which can lose its extension
		EmailView email = FileKinds.EMAIL.equals(FileKinds.of(d.getType()))
				? new EmailView(extras.emailFrom(), extras.emailTo(), extras.emailSent())
				: null;
		return new DocumentView("document", docNumber, d.getFileName(), kind, d.getFileSize(), d.getVersion(),
				d.getFileVersion(), docNumber + "." + d.getFileVersion(),
				new FolderRef(folderId, d.getFolder().getName(), folderKind), matter,
				authorRef(rows.authors().get(d.getId())), d.getCreation(),
				// When the file last changed (filed, or a new version saved), not CE's last-modified time, which the Indexer moves
				d.getDate() != null ? d.getDate() : d.getCreation(), hold, canEdit, canOpen, extras.docClass(),
				extras.docSubclass(), authorRef(extras.typist()), email, null, null);
	}

	private static AuthorRef authorRef(Author person) {
		return person == null ? null : new AuthorRef(person.username(), person.displayName());
	}

	/**
	 * @param values a document's values, as {@link DocumentPropertyValues#of} gives them
	 * @return them as a row shows them, by name: a person as an {@link AuthorRef}, the rest as they are
	 */
	static Map<String, Object> properties(Map<String, Object> values) {
		Map<String, Object> shown = new TreeMap<>(values);
		shown.replaceAll((name, value) -> value instanceof Author person ? authorRef(person) : value);
		return shown;
	}

	/**
	 * @param view a document's view
	 * @param d the document
	 * @param values its list's documents' values, as {@link DocumentPropertyValues#of} gives them
	 * @return the view with the document's {@code properties}, empty for none
	 */
	static DocumentView withProperties(DocumentView view, Document d, Map<Long, Map<String, Object>> values) {
		return view.withProperties(properties(values.getOrDefault(d.getId(), Map.of())));
	}

	/**
	 * @param columns a Class's property columns
	 * @return them as the API shows them, each {@code type} the word a property's form field has
	 */
	public static List<PropertyColumnView> propertyColumns(List<PropertyColumn> columns) {
		return columns.stream().map(column -> propertyColumn(column, null)).toList();
	}

	/**
	 * @param offered the properties a search offers for some Classes
	 * @return them as the API shows them, each with the Classes it's limited to
	 */
	static PropertyColumnsView offeredColumns(OfferedColumns offered) {
		return new PropertyColumnsView(
				offered.columns().stream().map(column -> propertyColumn(column.column(), column.classes())).toList(),
				offered.limited());
	}

	private static PropertyColumnView propertyColumn(PropertyColumn column, List<String> classes) {
		return new PropertyColumnView(column.id(), column.label(), PropertyValues.typeName(column.type()),
				column.list(), classes);
	}

	/**
	 * @param d a document
	 * @param user a user
	 * @return true if the document is checked out to the user; a lock isn't a
	 *         check-out
	 */
	public static boolean checkedOutBy(Document d, User user) {
		return d.getStatus() == DocumentStatus.CHECKEDOUT && d.getLockUserId() != null
				&& d.getLockUserId() == user.getId();
	}

	/**
	 * As every CE download path asks: a document protected by a password opens
	 * only for a session that gave the password in the web page.
	 *
	 * @param d a document
	 * @param session the caller's CE session
	 * @return true if the session may open the document
	 */
	public static boolean opens(Document d, Session session) {
		return !d.isPasswordProtected() || session.getUnprotectedDocs().containsKey(d.getId());
	}

	/**
	 * @param d a document
	 * @param caller the signed-in user, with its groups
	 * @return who holds it and since when, or null if it's free, as
	 *         {@link #hold(Document)}; for the user who has it checked out,
	 *         also the device that holds the check-out, if one does; and for
	 *         that user or an administrator, the computer and app it's held on
	 * @throws PersistenceException error at data layer
	 */
	public static HoldView hold(Document d, User caller) throws PersistenceException {
		HoldView hold = hold(d);
		boolean holder = checkedOutBy(d, caller);
		return heldWhere(hold, d, caller).map(held -> new HoldView(hold.kind(), hold.by(), hold.since(),
				holder ? new DeviceView(held.row().getDevice(), held.name(), held.row().getApp()) : null,
				new HeldOnView(held.name(), held.row().getApp()))).orElse(hold);
	}

	/**
	 * The hold as a {@code 409 checked-out} or {@code locked} problem names it
	 * to the caller: the computer and app a check-out is held on, for the user
	 * who holds it or an administrator, and never the device, which those
	 * problems have never carried. {@code 409 held-elsewhere}, which names the
	 * holder's other device, takes {@link #hold(Document, User)} instead.
	 *
	 * @param hold the document's hold, as {@link #hold(Document)} gives it
	 * @param d the document
	 * @param caller the signed-in user, with its groups
	 * @return the hold, with {@code heldOn} when the caller may see it
	 */
	static HoldView heldOn(HoldView hold, Document d, User caller) {
		return heldWhere(hold, d, caller).map(held -> new HoldView(hold.kind(), hold.by(), hold.since(), null,
				new HeldOnView(held.name(), held.row().getApp()))).orElse(hold);
	}

	/**
	 * Who sees where a check-out is held (changed after M6: the owner's
	 * dogfooding punch list, 2026-11-14): the holder and administrators, so
	 * an administrator can say which computer to check it in on. Only the
	 * holder gets the device itself, which a client takes for its own. The
	 * caller's groups decide who is an administrator, as the API's other
	 * checks do, so a list asks the database nothing more for a row someone
	 * else holds.
	 *
	 * @return the device's record of the check-out, with its name; empty for
	 *         anyone else, for a lock, and when no device holds it
	 */
	private static Optional<DeviceHolds.Held> heldWhere(HoldView hold, Document d, User caller) {
		if (hold == null || !"checkout".equals(hold.kind()) || !checkedOutBy(d, caller) && !caller.isAdmin())
			return Optional.empty();
		return DeviceHolds.get().held(d);
	}

	/**
	 * @param hold the holder's view of a document's hold ({@link #hold(Document, User)})
	 * @param caller the signed-in caller
	 * @return false if another of the caller's devices holds the check-out;
	 *         on the web-session route, which is no device, if any does
	 */
	static boolean heldHere(HoldView hold, Caller caller) {
		return hold.device() == null
				|| caller.token() != null && hold.device().id().equals(caller.token().getDevice());
	}

	/**
	 * @param d a document
	 * @return who holds it and since when, or null if it's free; the holder is
	 *         null when CE's data doesn't say who it is. It never says which
	 *         device, or which computer: see {@link #hold(Document, User)}.
	 * @throws PersistenceException error at data layer
	 */
	public static HoldView hold(Document d) throws PersistenceException {
		String kind;
		DocumentEvent event;
		if (d.getStatus() == DocumentStatus.CHECKEDOUT) {
			kind = "checkout";
			event = DocumentEvent.CHECKEDOUT;
		} else if (d.getStatus() == DocumentStatus.LOCKED) {
			kind = "lock";
			event = DocumentEvent.LOCKED;
		} else {
			return null;
		}

		// The holder's own latest check-out or lock, never an earlier holder's
		Date since = null;
		if (d.getLockUserId() != null) {
			// A missing date last, where PostgreSQL would put it first in a descending sort
			List<DocumentHistory> latest = DocumentHistoryDAO.get().findByWhere(
					"_entity.docId = :docId and _entity.event = :event and _entity.userId = :userId",
					Map.of("docId", d.getId(), "event", event.toKey(), "userId", d.getLockUserId()),
					"_entity.date desc nulls last, _entity.id desc", 1);
			if (!latest.isEmpty())
				since = latest.get(0).getDate();
		}
		return new HoldView(kind, userRef(d.getLockUserId(), d.getLockUser()), since, null, null);
	}

	/**
	 * @param folderId a folder's id
	 * @return the matter the folder is, or is inside; null if there is none
	 * @throws PersistenceException error at data layer
	 */
	public static MatterRef matterOf(long folderId) throws PersistenceException {
		return matterOf(MatterLocator.get().locate(folderId));
	}

	static MatterRef matterOf(FolderPosition position) throws PersistenceException {
		return matterRef(position.matter());
	}

	/**
	 * @param matter a matter, or null
	 * @return a reference to it, with its client; null for none
	 * @throws PersistenceException error at data layer
	 */
	static MatterRef matterRef(Matter matter) throws PersistenceException {
		if (matter == null)
			return null;
		Client client = ClientDAO.get().findById(matter.getClientId());
		return new MatterRef(matter.getId(), MatterDisplay.format(client.getNumber(), matter.getNumber(), matter.getName()),
				new ClientRef(client.getId(), client.getNumber(), client.getName()));
	}

	/**
	 * @param position where a folder sits
	 * @return {@code store}, {@code matter} for a matter's workspace,
	 *         {@code searchFolder} or {@code folder}
	 */
	public static String folderKind(FolderPosition position) {
		if (position.searchFolder())
			return "searchFolder";
		return switch (position.kind()) {
		case STORE -> "store";
		case MATTER_WORKSPACE -> "matter";
		default -> "folder";
		};
	}

	/**
	 * @param f a folder the caller may read
	 * @param caller the signed-in user, with its groups
	 * @return the folder's view; empty for a folder outside the Stores (the
	 *         root, the Default workspace, the Templates Store and what is in
	 *         them), which the API doesn't show
	 * @throws PersistenceException error at data layer
	 */
	public static Optional<FolderView> folder(Folder f, User caller) throws PersistenceException {
		FolderPosition position = MatterLocator.get().locate(f);
		if (!position.isUnderAStore())
			return Optional.empty();

		FolderDAO folders = FolderDAO.get();
		List<FolderRef> path = new ArrayList<>();
		for (Folder parent : folders.findParents(f.getId())) {
			// CE's parents run from the root, which isn't part of a path
			FolderPosition above = MatterLocator.get().locate(parent);
			if (above.isUnderAStore())
				path.add(new FolderRef(parent.getId(), parent.getName(), folderKind(above)));
		}
		String kind = folderKind(position);
		path.add(new FolderRef(f.getId(), f.getName(), kind));

		// One lookup of the caller's permissions serves every flag, canExport's on a Store and a matter's own folder too
		Set<Permission> allowed = folders.getAllowedPermissions(f.getId(), caller.getId());
		boolean canFile = "folder".equals(kind) && position.depth() >= 1 && allowed.contains(Permission.WRITE);
		boolean topLevel = position.isMatterTopLevel();
		AdminCheck admin = new AdminCheck(caller);
		return Optional.of(new FolderView("folder", f.getId(), f.getName(), kind, matterOf(position),
				storeRef(position.storeId()), List.copyOf(path), canFile,
				may(Permission.RENAME, kind, topLevel, allowed, admin),
				may(Permission.MOVE, kind, topLevel, allowed, admin),
				may(Permission.DELETE, kind, topLevel, allowed, admin), canExport(kind, allowed), null, null, null));
	}

	/**
	 * As {@link #folder(Folder, User)}, from the parent's view: below a matter's
	 * workspace every folder is in the same matter and Store, as
	 * {@link MatterLocator} decides, so nothing is looked up again.
	 *
	 * @param f a subfolder the caller may read
	 * @param parent the view of a matter's workspace or a folder inside a matter
	 * @param caller the signed-in user, with its groups
	 * @param admin whether the caller is an administrator, asked once for all
	 *        the subfolders of a page
	 * @return the subfolder's view
	 * @throws PersistenceException error at data layer
	 */
	static FolderView subfolder(Folder f, FolderView parent, User caller, AdminCheck admin)
			throws PersistenceException {
		String kind = f.getType() == HealdanConstants.FOLDER_TYPE_SEARCH ? "searchFolder" : "folder";
		List<FolderRef> path = new ArrayList<>(parent.path());
		path.add(new FolderRef(f.getId(), f.getName(), kind));
		Set<Permission> allowed = FolderDAO.get().getAllowedPermissions(f.getId(), caller.getId());
		boolean canFile = "folder".equals(kind) && allowed.contains(Permission.WRITE);
		// The parent is a matter's own folder: the subfolder is at the matter's top level
		boolean topLevel = "matter".equals(parent.kind());
		return new FolderView("folder", f.getId(), f.getName(), kind, parent.matter(), parent.store(),
				List.copyOf(path), canFile, may(Permission.RENAME, kind, topLevel, allowed, admin),
				may(Permission.MOVE, kind, topLevel, allowed, admin),
				may(Permission.DELETE, kind, topLevel, allowed, admin), canExport(kind, allowed), null, null, null);
	}

	/**
	 * @param kind the folder's kind, as its view has it
	 * @param allowed the caller's permissions on it
	 * @return whether the caller may download the folder as a ZIP, as
	 *         {@code GET /v1/zip} decides (user app gaps spec section 8.1, D7):
	 *         the Export permission on it, a Store and a matter's own folder
	 *         included, wherever it sits; never a search folder, which holds no
	 *         documents of its own
	 */
	static boolean canExport(String kind, Set<Permission> allowed) {
		return !"searchFolder".equals(kind) && allowed.contains(Permission.EXPORT);
	}

	/**
	 * A folder or a search folder: never a Store or a matter's own folder,
	 * which aren't renamed, moved or deleted here
	 */
	private static boolean changeableKind(String kind) {
		return "folder".equals(kind) || "searchFolder".equals(kind);
	}

	/**
	 * @param permission {@code RENAME}, {@code MOVE} or {@code DELETE}
	 * @param kind the folder's kind, as its view has it
	 * @param topLevel whether it is directly in a matter's workspace
	 * @param allowed the caller's permissions on it
	 * @param admin whether the caller is an administrator, asked only for a
	 *        top-level folder with the permission
	 * @return whether the folder itself lets the caller rename, move or delete
	 *         it, as {@code PATCH}, {@code POST .../move} and {@code DELETE} of
	 *         {@code /v1/folders/{id}} decide (folder rename spec section 4.2,
	 *         folders and Trash spec 6.3): a folder or a search folder, never a
	 *         Store or a matter's own folder; with the permission; and directly
	 *         in a matter's workspace, only for an administrator. Where a move
	 *         goes, and what the folder holds, aren't counted.
	 * @throws PersistenceException error at data layer
	 */
	static boolean may(Permission permission, String kind, boolean topLevel, Set<Permission> allowed,
			AdminCheck admin) throws PersistenceException {
		if (!changeableKind(kind) || !allowed.contains(permission))
			return false;
		return !topLevel || admin.get();
	}

	/**
	 * Whether a caller is an administrator, asked at most once: outside a
	 * transaction, as the API's requests are, each {@link AccessChecks#isAdmin}
	 * loads the user again, and a page of folders would ask for each top-level
	 * one
	 */
	static final class AdminCheck {

		private final User caller;

		private Boolean admin;

		/** @param caller the signed-in user */
		AdminCheck(User caller) {
			this.caller = caller;
		}

		/**
		 * @return whether the caller is an administrator
		 * @throws PersistenceException error at data layer
		 */
		boolean get() throws PersistenceException {
			if (admin == null)
				admin = AccessChecks.isAdmin(caller);
			return admin;
		}
	}

	private static StoreRef storeRef(Long storeId) throws PersistenceException {
		if (storeId == null)
			return null;
		Folder store = FolderDAO.get().findById(storeId);
		return store == null ? null : new StoreRef(store.getId(), store.getName());
	}

	/**
	 * @param m a matter whose workspace the caller may read
	 * @param lastChange the caller's latest change in it, or null
	 * @return the matter's view
	 * @throws PersistenceException error at data layer
	 */
	public static MatterView matter(Matter m, Date lastChange) throws PersistenceException {
		Client client = ClientDAO.get().findById(m.getClientId());
		Folder workspace = FolderDAO.get().findById(m.getFolderId());
		return new MatterView("matter", m.getId(), m.getNumber(),
				MatterDisplay.format(client.getNumber(), m.getNumber(), m.getName()), m.getName(),
				StringUtils.defaultIfBlank(m.getDescription(), null),
				new ClientRef(client.getId(), client.getNumber(), client.getName()),
				storeRef(workspace.getParentId()), m.getFolderId(), lastChange);
	}
}
