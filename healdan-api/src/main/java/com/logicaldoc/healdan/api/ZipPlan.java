// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

import com.logicaldoc.core.PersistenceException;
import com.logicaldoc.core.document.Document;
import com.logicaldoc.core.document.DocumentDAO;
import com.logicaldoc.core.folder.Folder;
import com.logicaldoc.core.folder.FolderDAO;
import com.logicaldoc.core.security.Permission;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.healdan.api.model.FolderView;
import com.logicaldoc.healdan.api.model.ZipPlanView;
import com.logicaldoc.healdan.security.AccessChecks;
import com.logicaldoc.healdan.setting.HealdanSettings;

/**
 * What a ZIP of a selection holds (user app gaps spec section 8, D7, D21):
 * the entries, in the archive's order, and what was left out. Both
 * {@code GET /v1/zip/plan} and {@code GET /v1/zip} make it, so the download
 * makes every check the plan makes.
 * <p>
 * The checks run in this order, and the first that fails gives the answer:
 * <ol>
 * <li>{@code 400} for nothing named, or more than {@value #MAX_ITEMS} doc #s
 * and folder ids together, repeats included;</li>
 * <li>{@code 404} for a doc # or a folder the caller can't read, as
 * {@code GET} answers each;</li>
 * <li>{@code 403 forbidden} with {@code cause} {@code no-export} for a folder
 * without the Export permission; a search folder is left out instead, as it
 * holds no documents of its own;</li>
 * <li>{@code 413 too-large} as soon as the documents that go in are more than
 * {@link HealdanSettings#zipMaxDocuments()}, their files more than
 * {@link HealdanSettings#zipMaxBytes()}, or the folders that go in more than
 * the folder copy's fixed cap, {@link FolderCopies#MAX_FOLDERS}, the ones
 * named included: the reading stops there, so the refusal says the limit and
 * "more", not the whole size;</li>
 * <li>{@code 403 forbidden} with {@code cause} {@code no-download} when
 * nothing would go in: no document and no folder.</li>
 * </ol>
 * A selected document goes in at the archive's top when the caller may
 * download it; one without the Download permission, or protected by a
 * password, is left out and counted. A folder goes in under its own name, with
 * every folder inside it the caller can read, each as an entry of its own, and
 * every document in them the caller can read and download. A folder the caller
 * can't read, a hidden folder, a search folder, a folder alias, a document the
 * caller can't read or download, one protected by a password, and a shortcut
 * are left out and counted, and what is inside a folder left out isn't. Only
 * each document's current file goes in. A thing named twice, or named and
 * inside a folder named too, goes in once, at the first place it's met: a
 * document named at the archive's top, a folder where it was read first. A
 * document whose doc # isn't a number, which the API doesn't show, isn't
 * read from a folder at all.
 */
final class ZipPlan {

	/** The most doc #s and folder ids a request names together */
	static final int MAX_ITEMS = 200;

	/** Test seam: the cap on folders, {@link FolderCopies#MAX_FOLDERS} but in a test that sets it lower */
	static volatile int maxFolders = FolderCopies.MAX_FOLDERS;

	/** The archive's name for anything but one folder alone */
	static final String DOCUMENTS = "Documents.zip";

	/**
	 * An entry of the archive: a folder's, with no document, or a document's
	 * file
	 *
	 * @param path its path in the archive
	 * @param document the document whose file it is; null for a folder's
	 * @param top the folder named whose tree it is in; null for a document
	 *        named, at the archive's top
	 */
	record Entry(String path, Document document, Folder top) {

		/** @return whether it is a folder's entry, which holds no file */
		boolean folder() {
			return document == null;
		}
	}

	private final String name;

	private final List<Entry> entries;

	private final List<Folder> folders;

	private final int documents;

	private final long bytes;

	private final int leftOut;

	private ZipPlan(String name, Walk walk, List<Folder> folders) {
		this.name = name;
		this.entries = List.copyOf(walk.entries);
		this.folders = List.copyOf(folders);
		this.documents = walk.documents;
		this.bytes = walk.bytes;
		this.leftOut = walk.leftOut;
	}

	/** The archive as it is read: its entries, their names, the counts and the limits */
	private static final class Walk {

		final User user;

		final int maxDocuments = HealdanSettings.get().zipMaxDocuments();

		final long maxBytes = HealdanSettings.get().zipMaxBytes();

		final int folderCap = maxFolders;

		final List<Entry> entries = new ArrayList<>();

		/** The paths given so far, kept apart as a computer that unpacks the archive would need */
		final Set<String> taken = ZipNames.taken();

		/** The documents met so far, so one named and inside a folder named too is put in, or left out, once */
		final Set<Long> documentsMet = new HashSet<>();

		/** The folders read so far, so one named and inside a folder named too is put in once */
		final Set<Long> foldersRead = new HashSet<>();

		int documents;

		long bytes;

		int leftOut;

		/** The folders that go in so far, the ones named included */
		int folders;

		/** The folder named whose tree is being read; null while the documents named are */
		Folder top;

		Walk(User user) {
			this.user = user;
		}

		/** Puts a document in, or leaves it out and counts it */
		void document(String folderPath, Document document) throws PersistenceException {
			// Named and in a folder named too: in once, at the first place it's met
			if (!documentsMet.add(document.getId()))
				return;
			if (!downloadable(document, user)) {
				leftOut++;
				return;
			}
			entries.add(new Entry(ZipNames.entry(folderPath, document.getFileName(), taken), document, top));
			documents++;
			bytes += Math.max(0L, document.getFileSize());
			if (documents > maxDocuments)
				throw new ApiProblem(413, "too-large",
						"A ZIP can take at most %s documents, and this selection holds more that you can download."
								.formatted(String.format(Locale.ROOT, "%,d", maxDocuments)));
			if (bytes > maxBytes)
				throw new ApiProblem(413, "too-large",
						"A ZIP can take at most %s of files, and this selection holds more than that."
								.formatted(size(maxBytes)));
		}

		/** Puts a folder in, with what the caller can use inside it */
		void folder(String parentPath, Folder folder) throws PersistenceException {
			// Named and inside a folder named too: in once, where it was read first
			if (!foldersRead.add(folder.getId()))
				return;
			if (++folders > folderCap)
				throw new ApiProblem(413, "too-large",
						"A ZIP can take at most %s folders, and this selection holds more that you can download."
								.formatted(String.format(Locale.ROOT, "%,d", folderCap)));
			String path = ZipNames.folder(parentPath, folder.getName(), taken);
			entries.add(new Entry(path, null, top));

			DocumentDAO documentDao = DocumentDAO.get();
			// As a folder's listing has them: a document whose doc # isn't a number is one the API doesn't show
			List<Document> all = new ArrayList<>(documentDao.findByFolder(folder.getId(), null));
			all.removeIf(document -> !ApiViews.hasDocNumber(document));
			List<Document> readable = new ArrayList<>(AccessChecks.readableDocuments(folder, all, user));
			leftOut += all.size() - readable.size();
			readable.sort(Comparator.comparing(Document::getFileName, String.CASE_INSENSITIVE_ORDER)
					.thenComparingLong(Document::getId));
			for (Document document : readable)
				document(path, document);

			FolderDAO folderDao = FolderDAO.get();
			List<Folder> subfolders = new ArrayList<>();
			// findChildren(long, long) ignores the read flag of folders with an ACL of their own
			for (Folder child : folderDao.findChildren(folder.getId(), (Integer) null)) {
				if (child.getId() == folder.getId() || child.getDeleted() != 0)
					continue;
				if (child.getType() == Folder.TYPE_DEFAULT && child.getFoldRef() == null && !child.isHidden()
						&& folderDao.isReadAllowed(child.getId(), user.getId()))
					subfolders.add(child);
				else
					leftOut++;
			}
			subfolders.sort(Comparator.comparing(Folder::getName, String.CASE_INSENSITIVE_ORDER)
					.thenComparingLong(Folder::getId));
			for (Folder child : subfolders)
				folder(path, child);
		}
	}

	/**
	 * Reads the selection as the caller may download it. See the class's
	 * description for the checks.
	 *
	 * @param docNumbers the doc #s named, repeats included
	 * @param folderIds the folder ids named, repeats included
	 * @param user the caller, with its groups
	 * @return what the archive holds
	 * @throws ApiProblem the first refusal
	 * @throws PersistenceException error at data layer
	 */
	static ZipPlan of(List<Long> docNumbers, List<Long> folderIds, User user) throws PersistenceException {
		if (docNumbers.isEmpty() && folderIds.isEmpty())
			throw ApiProblem.badRequest("Say what to download, with doc for each doc # and folder for each folder.");
		if (docNumbers.size() + folderIds.size() > MAX_ITEMS)
			throw ApiProblem.badRequest(
					"A ZIP can be asked for with at most %d doc #s and folders together. Ask for their folder instead."
							.formatted(MAX_ITEMS));

		List<Document> selected = new ArrayList<>();
		for (long docNumber : new LinkedHashSet<>(docNumbers))
			selected.add(DocumentResource.readable(docNumber, user));
		List<Folder> named = new ArrayList<>();
		List<FolderView> views = new ArrayList<>();
		for (long id : new LinkedHashSet<>(folderIds)) {
			views.add(FolderResource.view(id, user));
			named.add(FolderDAO.get().findById(id));
		}
		for (FolderView view : views)
			if (!"searchFolder".equals(view.kind())
					&& !FolderDAO.get().isPermissionAllowed(Permission.EXPORT, view.id(), user.getId()))
				throw ApiProblem.forbidden(
						"You may not download %s as a ZIP: that needs the Export permission on it.".formatted(view.name()))
						.with("cause", "no-export");

		Walk walk = new Walk(user);
		for (Document document : selected)
			walk.document("", document);
		List<Folder> going = new ArrayList<>();
		for (int i = 0; i < named.size(); i++) {
			if ("searchFolder".equals(views.get(i).kind())) {
				walk.leftOut++;
				continue;
			}
			// Already read inside another folder named
			if (walk.foldersRead.contains(named.get(i).getId()))
				continue;
			going.add(named.get(i));
			walk.top = named.get(i);
			walk.folder("", named.get(i));
		}
		if (walk.entries.isEmpty())
			throw ApiProblem.forbidden("You may not download any of these.").with("cause", "no-download");

		String name = selected.isEmpty() && named.size() == 1 && going.size() == 1
				? ZipNames.archive(going.get(0).getName())
				: DOCUMENTS;
		return new ZipPlan(name, walk, going);
	}

	/**
	 * @return whether the caller may download the document into a ZIP: a
	 *         document, not a shortcut, with the Download permission and no
	 *         password, which Healdan no longer opens
	 */
	private static boolean downloadable(Document document, User user) throws PersistenceException {
		return document.getDocRef() == null && !document.isPasswordProtected()
				&& AccessChecks.allowed(user, Permission.DOWNLOAD, document);
	}

	/**
	 * @param bytes a size
	 * @return the size as people read it, such as {@code 2 GB} or
	 *         {@code 1.5 MB}, in units of 1,024
	 */
	static String size(long bytes) {
		if (bytes < 1024)
			return bytes + (bytes == 1 ? " byte" : " bytes");
		String[] units = { "KB", "MB", "GB", "TB" };
		double value = bytes;
		int unit = -1;
		while (value >= 1024 && unit < units.length - 1) {
			value /= 1024;
			unit++;
		}
		// Rounded to a tenth, which can reach the next unit: 1023.96 KB is 1 MB, not 1024.0 KB
		value = Math.round(value * 10) / 10.0;
		if (value >= 1024 && unit < units.length - 1) {
			value /= 1024;
			unit++;
		}
		String number = value == Math.floor(value) ? String.format(Locale.ROOT, "%.0f", value)
				: String.format(Locale.ROOT, "%.1f", value);
		return number + " " + units[unit];
	}

	/** @return the archive's name */
	String name() {
		return name;
	}

	/** @return the archive's entries, in order */
	List<Entry> entries() {
		return entries;
	}

	/** @return the folders named that go in, for the record */
	List<Folder> folders() {
		return folders;
	}

	/** @return how many documents go in */
	int documents() {
		return documents;
	}

	/** @return the size of their files, as recorded */
	long bytes() {
		return bytes;
	}

	/** @return how many things are left out */
	int leftOut() {
		return leftOut;
	}

	/** @return the plan as the API answers it */
	ZipPlanView view() {
		return new ZipPlanView(name, documents, bytes, leftOut);
	}
}
