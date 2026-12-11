// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.settings;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.concurrent.atomic.AtomicLong;

import javax.sql.DataSource;

import org.apache.commons.lang3.StringUtils;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import com.logicaldoc.core.PersistenceException;
import com.logicaldoc.core.communication.EMailSender;
import com.logicaldoc.core.folder.Folder;
import com.logicaldoc.core.folder.FolderDAO;
import com.logicaldoc.core.security.Permission;
import com.logicaldoc.core.security.Tenant;
import com.logicaldoc.healdan.HealdanRuleException;
import com.logicaldoc.healdan.admin.access.AccessActor;
import com.logicaldoc.healdan.admin.access.AccessRow;
import com.logicaldoc.healdan.admin.access.FolderAccessService;
import com.logicaldoc.healdan.matter.Client;
import com.logicaldoc.healdan.matter.ClientDAO;
import com.logicaldoc.healdan.matter.FolderPosition;
import com.logicaldoc.healdan.matter.Matter;
import com.logicaldoc.healdan.matter.MatterDisplay;
import com.logicaldoc.healdan.matter.MatterLocator;
import com.logicaldoc.healdan.rules.FilingRules;
import com.logicaldoc.util.spring.Context;

/**
 * Copies of sent email (issue #373): LogicalDOC's {@code EMailSender} keeps a copy of each email it sends, as a
 * {@code .eml} document filed by {@code _system}, in the folder {@code smtp.save.folderId} names, into the subfolders
 * {@code smtp.save.foldering} makes (none, a year's, a month's or a day's), unless the email is marked not to be kept
 * ({@code EMail.setHistoricyze(false)}: the emails that carry a password or a link to choose one). This reads that
 * folder as it is now, for Settings &gt; Email and the Dashboard, and checks a folder an administrator chooses.
 * <p>
 * Healdan's filing rules hold for the copies as for any document ({@link FilingRules#checkDocumentTarget}): only a
 * folder inside a matter, below the matter's own, can hold one, and the subfolders below it are folders anyone may make.
 * A folder that's in the Trash, gone, or no longer such a folder keeps nothing: LogicalDOC finds no folder and keeps no
 * copy without a word, or Healdan's rules refuse the copy, which LogicalDOC logs at warn.
 */
@Component
public class SentEmailCopies {

	/** The folder, by id; empty or 0 for none */
	public static final String FOLDER = Tenant.DEFAULT_NAME + ".smtp.save.folderId";

	/** The subfolders, in LogicalDOC's numbering ({@code EMailSender.FOLDERING_*}); blank for a day's */
	public static final String FOLDERING = Tenant.DEFAULT_NAME + ".smtp.save.foldering";

	/** The page's words for the subfolders, in LogicalDOC's numbering */
	public static final List<String> FOLDERINGS = List.of("none", "year", "month", "day");

	/** Copies are kept in the folder */
	public static final String READY = "ready";

	/** The folder is in the Trash: nothing is kept until it's restored */
	public static final String DELETED = "deleted";

	/** The folder no longer exists */
	public static final String MISSING = "missing";

	/** The folder is no longer one inside a matter, below its own, so Healdan's rules refuse the copies */
	public static final String MISPLACED = "misplaced";

	/** Between a path's folders, as the Admin app joins them */
	static final String PATH_JOIN = " \u203a ";

	/** Each Email save that wrote these keys, so the Dashboard's next read asks again */
	private static final AtomicLong CHANGES = new AtomicLong();

	private final MatterLocator locator;

	private final FolderAccessService access;

	private final JdbcTemplate jdbc;

	@Autowired
	public SentEmailCopies(MatterLocator locator, FolderAccessService access, DataSource dataSource) {
		this.locator = locator;
		this.access = access;
		this.jdbc = new JdbcTemplate(dataSource);
	}

	/**
	 * @return the bean in the application context
	 */
	public static SentEmailCopies get() {
		return Context.get(SentEmailCopies.class);
	}

	/**
	 * @return the folder copies are kept in, as stored; null for none, and for text that isn't a folder's id
	 */
	public static Long storedFolderId() {
		String value = StringUtils.strip(LogicalDocSettings.get(FOLDER));
		if (StringUtils.isEmpty(value))
			return null;
		try {
			long id = Long.parseLong(value);
			return id > 0 ? id : null;
		} catch (NumberFormatException e) {
			return null;
		}
	}

	/**
	 * @return the subfolders as stored, as LogicalDOC's sender reads them: blank is a day's, as it defaults, and a
	 *         number it doesn't know none, as it then files into the folder itself
	 */
	public static String storedFoldering() {
		int foldering = LogicalDocSettings.getInt(FOLDERING, EMailSender.FOLDERING_DAY);
		return foldering >= 0 && foldering < FOLDERINGS.size() ? FOLDERINGS.get(foldering) : FOLDERINGS.get(0);
	}

	/**
	 * @return how many Email saves have written the folder or its subfolders, for the Dashboard's cache
	 */
	public static long changes() {
		return CHANGES.get();
	}

	/** Counts an Email save that wrote these keys */
	static void changed() {
		CHANGES.incrementAndGet();
	}

	/**
	 * @return the folder copies are kept in as it is now, without who can open it, for the Dashboard; null when none
	 *         is set
	 * @throws PersistenceException error at data layer
	 */
	public SentEmailFolder storedState() throws PersistenceException {
		Long id = storedFolderId();
		return id == null ? null : folder(id, false);
	}

	/**
	 * @param id a folder's id
	 * @return the folder as it is now, as a place for copies of sent email, with who can open it
	 * @throws PersistenceException error at data layer
	 */
	public SentEmailFolder folder(long id) throws PersistenceException {
		return folder(id, true);
	}

	private SentEmailFolder folder(long id, boolean withReaders) throws PersistenceException {
		// LogicalDOC's sender follows an alias to its folder, so this does too
		Folder folder = FolderDAO.get().findFolder(id);
		if (folder == null) {
			List<String> names = jdbc.queryForList("select ld_name from ld_folder where ld_id = ?", String.class, id);
			if (names.isEmpty())
				return new SentEmailFolder(id, "", MISSING, "", null, List.of());
			String name = StringUtils.defaultString(names.get(0));
			return new SentEmailFolder(id, name, DELETED, name, null, List.of());
		}
		FolderPosition position = locator.locate(folder);
		SentEmailFolder.Matter matter = matterOf(position);
		String path = matter != null ? path(folder, matter.folderId()) : folder.getName();
		if (position.kind() != FolderPosition.Kind.IN_MATTER || position.searchFolder())
			return new SentEmailFolder(id, folder.getName(), MISPLACED, path, matter, List.of());
		return new SentEmailFolder(id, folder.getName(), READY, path, matter,
				withReaders ? readers(folder.getId()) : List.of());
	}

	/**
	 * Checks a folder chosen for the copies, as Healdan's filing rules would the first copy filed there
	 *
	 * @param id the folder's id
	 * @return why it can't hold copies, in a sentence for the page; null if it can
	 * @throws PersistenceException error at data layer
	 */
	public String refusal(long id) throws PersistenceException {
		Folder folder = FolderDAO.get().findFolder(id);
		if (folder == null)
			return "That folder no longer exists, or is in the Trash. Choose another.";
		try {
			FilingRules.get().checkDocumentTarget(folder);
			return null;
		} catch (HealdanRuleException e) {
			return e.getMessage();
		}
	}

	/** @return the matter the position is in, with its number and client's name; null outside one */
	private static SentEmailFolder.Matter matterOf(FolderPosition position) throws PersistenceException {
		Matter matter = position.matter();
		if (matter == null)
			return null;
		Client client = ClientDAO.get().findById(matter.getClientId());
		return new SentEmailFolder.Matter(matter.getId(),
				client != null ? MatterDisplay.number(client.getNumber(), matter.getNumber())
						: Long.toString(matter.getNumber()),
				matter.getName(), client != null ? client.getName() : "", matter.getFolderId());
	}

	/** @return the folders below the matter's own down to this one, joined */
	private static String path(Folder folder, long matterFolderId) throws PersistenceException {
		List<String> names = new ArrayList<>();
		boolean below = false;
		for (Folder parent : FolderDAO.get().findParents(folder.getId())) {
			if (below)
				names.add(parent.getName());
			else if (parent.getId() == matterFolderId)
				below = true;
		}
		names.add(folder.getName());
		return String.join(PATH_JOIN, names);
	}

	/** @return who has Read on the folder, groups first, each by name */
	private List<SentEmailFolder.Reader> readers(long folderId) throws PersistenceException {
		// As the User app reads it: what Apply to Subfolders would offer isn't worked out
		return access.read(folderId, null, AccessActor.HOLDER).rows().stream()
				.filter(row -> row.permissions().contains(Permission.READ))
				.sorted(Comparator.comparing(AccessRow::person).thenComparing(AccessRow::name,
						String.CASE_INSENSITIVE_ORDER))
				.map(row -> new SentEmailFolder.Reader(row.name(), row.person())).toList();
	}
}
