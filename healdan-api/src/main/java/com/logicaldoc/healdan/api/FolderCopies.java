// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import org.apache.commons.lang.math.NumberUtils;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import com.logicaldoc.core.HealdanVetoException;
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
import com.logicaldoc.healdan.api.model.FolderCopy;
import com.logicaldoc.healdan.api.model.FolderView;
import com.logicaldoc.healdan.email.AlreadyFiledException;
import com.logicaldoc.healdan.email.OncePerMatter;
import com.logicaldoc.healdan.profile.LocalValueDAO;
import com.logicaldoc.healdan.profile.ProfileSchema;
import com.logicaldoc.healdan.security.AccessChecks;
import com.logicaldoc.healdan.setting.HealdanSettings;
import com.logicaldoc.healdan.util.StorageUnreachableException;

/**
 * Copy To for a folder, {@code POST /v1/folders/{id}/copy} (user app gaps
 * spec section 7.2): a copy of a folder inside a matter, made under another
 * folder, with what the caller can use inside it.
 * <p>
 * The checks run in this order, before anything is made, and the first that
 * fails gives the answer:
 * <ol>
 * <li>{@code 400} with no {@code folderId};</li>
 * <li>{@code 404} for a folder, or a folder to copy it into, that the caller
 * can't read, as {@code GET} answers both;</li>
 * <li>{@code 409 not-copyable} for anything but a folder inside a matter (a
 * Store, a matter's own folder, a search folder), and for a target that is
 * the folder itself or inside it;</li>
 * <li>{@code 409 filing-rule} for a target that holds no folders (a Store, a
 * search folder), then {@code 403 admins-only} with {@code cause}
 * {@code into-top-level} into a matter's own folder, unless the caller is an
 * administrator;</li>
 * <li>{@code 403 forbidden} with {@code cause} {@code no-add} without the Add
 * permission on the target (D20);</li>
 * <li>{@code 403 forbidden} with {@code cause} {@code no-write} without the
 * Write permission on the target, when the tree holds a document to copy:
 * its documents are filed into folders that follow the target, as a
 * document's copy is filed into it (section 7.1, D20); folders alone need only
 * Add, as New Folder does;</li>
 * <li>{@code 409 name-taken} when a folder in the target that the caller can
 * see has the folder's name, without regard to case: nothing is renamed on
 * the way in;</li>
 * <li>{@code 413 too-large} when the tree holds more documents the caller can
 * copy than {@link HealdanSettings#copyMaxDocuments()} (D21), or more
 * folders the caller can read, the folder itself included, than
 * {@value #MAX_FOLDERS}, a fixed cap;</li>
 * <li>{@code 409 already-filed} when an email that would be copied is one the
 * target matter holds, or two that would be copied are one message
 * ({@link OncePerMatter#checkCopies}): only the emails the caller can read and
 * download count.</li>
 * </ol>
 * They run, and the new folder at the top is made, while the target's folder
 * lock is held ({@link FolderChanges#withFolderLocks}), as a rename's and a
 * move's are, so two changes can't give one name twice there.
 * <p>
 * Then the tree, gathered once by the checks, is made: each folder the caller
 * can read, top down, through CE's folder DAO as New Folder makes one, so
 * Healdan's listeners apply as on every route, following its new parent's
 * permissions, with the source's name and its own property values (those not
 * passed down to it); and each document the caller can read and download,
 * copied as {@link DocumentCopies#copy} copies one, each committing on its
 * own. CE's {@code FolderDAO.copy} isn't used: it copies the folders'
 * permission rows and every document, the hidden ones included, in one
 * transaction (D17, D18).
 * <p>
 * A folder the caller can't read, a hidden folder, a search folder, a folder
 * alias, a document the caller can't read, download or open (one protected by
 * a password), and a shortcut are
 * left out and counted in {@code leftOut}, without saying which; what is
 * inside a folder left out isn't counted (D18). A document that fails on the
 * way, a folder that can't be made or is gone by its turn (with what's
 * inside it), go in
 * {@code failed} by name with the reason, and the copy goes on, so a copy
 * that stops half way leaves what it made. A new folder at the top that is
 * gone by the end is answered as it was made.
 * <p>
 * The copy runs in the request, each document waiting for CE's version
 * record, which CE writes a second or more after the document: about 1.2
 * seconds a document.
 */
final class FolderCopies {

	private static final Logger log = LoggerFactory.getLogger(FolderCopies.class);

	/** The refusal's code for a folder that can't be copied, or a target inside it */
	static final String NOT_COPYABLE = "not-copyable";

	/** The {@code failed} reason for a copy whose link to its source couldn't be made */
	static final String NOT_LINKED = "It was copied, but couldn't be linked to the document it was copied from.";

	/** The {@code failed} reason for a document gone since the tree was read */
	static final String GONE = "It was deleted, or you lost access to it, while the folder was copied.";

	/** The {@code failed} reason for a folder gone since the tree was read */
	static final String FOLDER_GONE = "It was deleted, or you lost access to it, while the folder was copied, so "
			+ "nothing in it was copied.";

	/** The {@code failed} reason for a folder whose new parent, a folder of the copy, is gone */
	static final String PARENT_GONE = "The folder it was to go in was deleted while the folder was copied, so nothing "
			+ "in it was copied.";

	/** The {@code failed} reason for a failure that is no refusal */
	static final String SERVER_ERROR = "Something went wrong on the server.";

	/** A step a test runs before each document's copy; null otherwise */
	@FunctionalInterface
	interface DocumentStep {
		void before(Document source) throws PersistenceException;
	}

	/** Test seam: run before each document's copy */
	static volatile DocumentStep beforeEachDocument;

	/** A step a test runs before each subfolder is read again and made; null otherwise */
	@FunctionalInterface
	interface FolderStep {
		void before(Folder source) throws PersistenceException;
	}

	/** Test seam: run before each subfolder of the copy is read again and made */
	static volatile FolderStep beforeEachFolder;

	/** The most folders a copy makes, the new one at the top included: fixed, not a setting */
	static final int MAX_FOLDERS = 1_000;

	/** Test seam: the cap on folders, {@value #MAX_FOLDERS} but in a test that sets it lower */
	static volatile int maxFolders = MAX_FOLDERS;

	private FolderCopies() {
	}

	/** A folder of the tree the caller can read, with the documents to copy and its subfolders to make */
	private record Node(Folder folder, List<Document> documents, List<Node> children) {
	}

	/** What the checks found in the tree */
	private static final class Tree {

		/** The most documents to copy */
		final int limit;

		/** The most folders to make */
		final int folderCap;

		/** The documents that will be copied */
		final List<Document> copies = new ArrayList<>();

		/** The folders that will be made, the new one at the top included */
		int folders;

		int leftOut;

		/** Whether the documents to copy are more than the limit, where the reading stopped */
		boolean over;

		/** Whether the folders to make are more than the cap, where the reading stopped */
		boolean tooManyFolders;

		Tree(int limit, int folderCap) {
			this.limit = limit;
			this.folderCap = folderCap;
		}

		/** @return whether the reading stopped at a limit */
		boolean stopped() {
			return over || tooManyFolders;
		}
	}

	/** What the copy has made so far */
	private static final class Made {

		int folders;

		int documents;

		final List<FolderCopy.Failure> failed = new ArrayList<>();
	}

	/** The checks passed and the new folder made */
	private record Started(Folder top, Node root, Tree tree) {
	}

	/**
	 * Copies the folder into another, with what the caller can use inside it.
	 * See the class's description for the checks and what the copy makes.
	 *
	 * @param id the folder's id
	 * @param folderId the folder to put the copy in, null if none was sent
	 * @param link whether to link each copied document to its source
	 * @param caller the signed-in caller
	 * @param changes the folder changes, whose locks the copy holds
	 * @return what the copy made
	 */
	static FolderCopy copy(long id, Long folderId, boolean link, Caller caller, FolderChanges changes) {
		if (folderId == null)
			throw ApiProblem.badRequest("Say which folder to copy the folder into with folderId.");
		User user = caller.user();
		String failure = "Can't copy folder #" + id;
		Started started = changes.withFolderLocks(failure, () -> start(id, folderId, caller), folderId);
		Made made = new Made();
		made.folders = 1;
		try {
			// Before the walk, so the answer still says what was made if the new folder is deleted meanwhile
			FolderView before = ApiViews.folder(started.top(), user).orElse(null);
			fill(started.root(), started.top(), link, caller, made);
			return new FolderCopy(viewAfter(started.top().getId(), user, before), made.folders, made.documents,
					started.tree().leftOut, List.copyOf(made.failed));
		} catch (PersistenceException e) {
			throw new IllegalStateException(failure, e);
		}
	}

	/**
	 * @return the new folder as it is once the copy is done; as it was before
	 *         the walk when it's gone by then, deleted or closed to the
	 *         caller, as what was made is still the answer
	 */
	private static FolderView viewAfter(long id, User user, FolderView before) throws PersistenceException {
		try {
			return FolderResource.view(id, user);
		} catch (ApiProblem problem) {
			if (problem.status() != 404 || before == null)
				throw problem;
			log.info("Folder {}, a folder's copy, was gone when the copy was done", id);
			return before;
		}
	}

	/**
	 * The checks, in order, then the new folder at the top, while the target's
	 * lock is held
	 */
	private static Started start(long id, long folderId, Caller caller) throws PersistenceException {
		User user = caller.user();
		FolderView view = FolderResource.view(id, user);
		FolderView into = FolderResource.view(folderId, user);
		refuseSource(view, into);
		refuseTarget(into, user);

		FolderDAO folders = FolderDAO.get();
		Folder source = folders.findById(id);
		Folder target = folders.findById(folderId);
		int limit = HealdanSettings.get().copyMaxDocuments();
		Tree tree = new Tree(limit, maxFolders);
		Node root = gather(source, caller, tree);
		// The documents are filed into folders that follow the target, as a document's copy is filed into it (spec
		// section 7.1, D20); a copy of folders alone needs only Add, as New Folder does
		if (!tree.copies.isEmpty())
			DocumentCopies.checkWrite(target, user);
		if (FolderRenames.taken(folderId, 0L, source.getName(), user))
			throw ApiProblem.conflict("name-taken",
					"Another folder in folder %d is called %s.".formatted(folderId, source.getName()));
		if (tree.over)
			throw new ApiProblem(413, "too-large",
					"A folder's copy can take at most %d documents, and this folder holds more that you can copy."
							.formatted(limit));
		if (tree.tooManyFolders)
			throw new ApiProblem(413, "too-large",
					"A folder's copy can make at most %d folders, and this folder holds more that you can copy."
							.formatted(tree.folderCap));
		// The rule's AlreadyFiledException is answered 409 already-filed by the ProblemMapper
		OncePerMatter.get().checkCopies(tree.copies, target, user);

		// A veto of Healdan's listeners is answered 409 refused by the ProblemMapper, and nothing is made
		Folder top = make(source, target, caller);
		return new Started(top, root, tree);
	}

	/**
	 * @throws ApiProblem {@code 409 not-copyable} for anything but a folder
	 *         inside a matter, and for a target that is the folder or inside
	 *         it
	 */
	private static void refuseSource(FolderView view, FolderView into) throws PersistenceException {
		if (!"folder".equals(view.kind()))
			throw ApiProblem.conflict(NOT_COPYABLE,
					"Only a folder inside a matter can be copied, not a Store, a matter's own folder or a search folder.");
		if (into.id() == view.id() || FolderDAO.get().isInPath(view.id(), into.id()))
			throw ApiProblem.conflict(NOT_COPYABLE, "A folder can't be copied into itself or a folder inside it.");
	}

	/**
	 * @throws ApiProblem {@code 409 filing-rule} for a Store or a search
	 *         folder; {@code 403 admins-only} with {@code cause}
	 *         {@code into-top-level} into a matter's own folder, unless the
	 *         caller is an administrator; {@code 403 forbidden} with
	 *         {@code cause} {@code no-add} without the Add permission
	 */
	private static void refuseTarget(FolderView into, User user) throws PersistenceException {
		if ("store".equals(into.kind()))
			throw ApiProblem.conflict("filing-rule", "A Store holds matters, not folders. Copy it into a matter.");
		if ("searchFolder".equals(into.kind()))
			throw ApiProblem.conflict("filing-rule", "A search folder can't hold folders.");
		if ("matter".equals(into.kind()) && !AccessChecks.isAdmin(user))
			throw new ApiProblem(403, "admins-only", "Only administrators can add folders to a matter's top level.")
					.with("cause", "into-top-level");
		if (!FolderDAO.get().isPermissionAllowed(Permission.ADD, into.id(), user.getId()))
			throw ApiProblem.forbidden("You may not add folders to folder %d.".formatted(into.id())).with("cause",
					"no-add");
	}

	/**
	 * Reads the folder's tree as the caller may use it: the documents to copy
	 * and the subfolders to make, each sorted by name, and what's left out. A
	 * document protected by a password, which a copy can't open, is left out
	 * as one the caller can't download is. It stops as soon as the documents
	 * to copy are more than the limit, or the folders to make more than the
	 * cap, inside a folder as well as between folders, which the tree then
	 * says ({@code over}, {@code tooManyFolders}).
	 */
	private static Node gather(Folder folder, Caller caller, Tree tree) throws PersistenceException {
		User user = caller.user();
		if (++tree.folders > tree.folderCap) {
			tree.tooManyFolders = true;
			return new Node(folder, List.of(), List.of());
		}
		List<Document> all = DocumentDAO.get().findByFolder(folder.getId(), null);
		List<Document> readable = AccessChecks.readableDocuments(folder, all, user);
		tree.leftOut += all.size() - readable.size();
		List<Document> documents = new ArrayList<>();
		for (Document document : readable) {
			if (document.getDocRef() == null && opens(document, caller)
					&& AccessChecks.allowed(user, Permission.DOWNLOAD, document)) {
				documents.add(document);
				// Past the limit: no need to ask about the rest
				if (tree.copies.size() + documents.size() > tree.limit)
					break;
			} else {
				tree.leftOut++;
			}
		}
		tree.copies.addAll(documents);
		if (tree.copies.size() > tree.limit) {
			tree.over = true;
			return new Node(folder, documents, List.of());
		}
		documents.sort(Comparator.comparing(Document::getFileName, String.CASE_INSENSITIVE_ORDER)
				.thenComparingLong(Document::getId));

		FolderDAO folders = FolderDAO.get();
		List<Folder> subfolders = new ArrayList<>();
		// findChildren(long, long) ignores the read flag of folders with an ACL of their own
		for (Folder child : folders.findChildren(folder.getId(), (Integer) null)) {
			// Enough to pass the cap once they're read: no need to ask about the rest
			if (tree.folders + subfolders.size() > tree.folderCap)
				break;
			if (child.getId() == folder.getId() || child.getDeleted() != 0)
				continue;
			if (child.getType() == Folder.TYPE_DEFAULT && child.getFoldRef() == null && !child.isHidden()
					&& folders.isReadAllowed(child.getId(), user.getId()))
				subfolders.add(child);
			else
				tree.leftOut++;
		}
		subfolders.sort(Comparator.comparing(Folder::getName, String.CASE_INSENSITIVE_ORDER)
				.thenComparingLong(Folder::getId));
		List<Node> children = new ArrayList<>();
		for (Folder child : subfolders) {
			if (tree.stopped())
				break;
			children.add(gather(child, caller, tree));
		}
		return new Node(folder, documents, children);
	}

	/** @return whether the caller's session can open the document: false for one protected by a password */
	private static boolean opens(Document document, Caller caller) {
		return !document.isPasswordProtected() || caller.session() != null && ApiViews.opens(document, caller.session());
	}

	/**
	 * Copies the node's documents into the folder made for it, then makes its
	 * subfolders and fills each in turn. Each subfolder is read again first: one
	 * deleted, or taken away from the caller, since the tree was read is
	 * {@code failed}, as is one that can't be made, and nothing in it is made.
	 */
	private static void fill(Node node, Folder made, boolean link, Caller caller, Made counts)
			throws PersistenceException {
		for (Document document : node.documents())
			copyDocument(document, made, link, caller, counts);
		for (Node child : node.children()) {
			Folder sub;
			try {
				FolderStep step = beforeEachFolder;
				if (step != null)
					step.before(child.folder());
				Folder source = AccessChecks.readableFolder(child.folder().getId(), caller.user()).orElse(null);
				if (source == null) {
					counts.failed.add(new FolderCopy.Failure(child.folder().getName(), FOLDER_GONE));
					continue;
				}
				sub = make(source, made, caller);
			} catch (PersistenceException | RuntimeException e) {
				counts.failed.add(new FolderCopy.Failure(child.folder().getName(),
						reason(e, "folder " + child.folder().getId())));
				continue;
			}
			counts.folders++;
			fill(child, sub, link, caller, counts);
		}
	}

	/**
	 * Copies one document, reading it again first: one deleted, or taken away
	 * from the caller, since the tree was read is {@code failed}, as is a copy
	 * that fails or is refused. With {@code link}, a copy whose link can't be
	 * made stands, counted, and is {@code failed} too, saying so.
	 */
	private static void copyDocument(Document gathered, Folder into, boolean link, Caller caller, Made counts) {
		String name = gathered.getFileName();
		try {
			Document source = AccessChecks
					.readableDocument(DocumentDAO.get().findById(gathered.getId()), caller.user()).orElse(null);
			if (source == null) {
				counts.failed.add(new FolderCopy.Failure(name, GONE));
				return;
			}
			DocumentStep step = beforeEachDocument;
			if (step != null)
				step.before(source);
			Document copy = DocumentCopies.copy(source, into, caller);
			counts.documents++;
			if (link && !DocumentCopies.link(copy, source, NumberUtils.toLong(source.getCustomId())))
				counts.failed.add(new FolderCopy.Failure(name, NOT_LINKED));
		} catch (PersistenceException | RuntimeException e) {
			counts.failed.add(new FolderCopy.Failure(name, reason(e, "document " + gathered.getId())));
		}
	}

	/**
	 * Makes a folder of the copy under its new parent, as New Folder does:
	 * through CE's folder DAO, following the parent's permissions, so
	 * Healdan's listeners apply. It takes the source's name and its own
	 * property values, those marked as set on it; the rest it inherits from
	 * its new parent, Client and Matter included.
	 */
	private static Folder make(Folder source, Folder parent, Caller caller) throws PersistenceException {
		FolderDAO folders = FolderDAO.get();
		Folder full = folders.findById(source.getId(), true);
		// Deleted since it was read: a 409's sentence, which the failure's reason gives as it is, logging nothing
		if (full == null || full.getDeleted() != 0)
			throw ApiProblem.conflict("refused", FOLDER_GONE);
		Folder vo = new Folder();
		vo.setName(full.getName());
		vo.setType(Folder.TYPE_DEFAULT);
		vo.setTenantId(parent.getTenantId());
		// With a template of its own, CE leaves its values alone, rather than put the parent's over them
		vo.setTemplate(ProfileSchema.get().template());
		for (String name : LocalValueDAO.get().locals(LocalValueDAO.FOLDER, full.getId())) {
			Attribute value = full.getAttribute(name);
			if (value != null)
				vo.getAttributes().put(name, new Attribute(value));
		}
		FolderHistory history = new FolderHistory();
		history.setSession(caller.session());
		if (caller.session() == null)
			history.setUser(caller.user());
		history.setEvent(FolderEvent.CREATED);
		// CE copies the parent's values from the object it is given, so give it the parent as stored
		Folder stored = folders.findById(parent.getId());
		// A folder of the copy deleted meanwhile, which CE's create would fail on
		if (stored == null || stored.getDeleted() != 0)
			throw ApiProblem.conflict("refused", PARENT_GONE);
		return folders.create(stored, vo, true, history);
	}

	/**
	 * @return the reason a document or folder of the copy failed, as a
	 *         sentence to show: a refusal's own, a rule's, or storage that
	 *         can't be reached; anything else is logged, and said to be the
	 *         server's
	 */
	private static String reason(Throwable e, String what) {
		if (e instanceof ApiProblem problem) {
			if (problem.status() >= 500)
				log.warn("The copy of {} failed: {}", what, problem.detail());
			return problem.detail();
		}
		AlreadyFiledException filed = ProblemMapper.find(e, AlreadyFiledException.class);
		if (filed != null)
			return filed.getMessage();
		StorageUnreachableException unreachable = StorageUnreachableException.in(e);
		if (unreachable != null)
			return unreachable.getMessage();
		HealdanVetoException veto = ProblemMapper.find(e, HealdanVetoException.class);
		if (veto != null)
			return veto.getMessage();
		log.error("The copy of {} failed", what, e);
		return SERVER_ERROR;
	}
}
