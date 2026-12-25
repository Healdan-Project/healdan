// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.search;

import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

import org.apache.commons.lang3.StringUtils;

import com.logicaldoc.core.PersistenceException;
import com.logicaldoc.core.document.Document;
import com.logicaldoc.core.document.DocumentDAO;
import com.logicaldoc.core.searchengine.FulltextSearch;
import com.logicaldoc.core.searchengine.Hit;
import com.logicaldoc.core.searchengine.SearchException;
import com.logicaldoc.core.searchengine.SearchOptions;
import com.logicaldoc.core.security.user.User;
import com.logicaldoc.core.security.user.UserDAO;
import com.logicaldoc.healdan.security.AccessChecks;
import com.logicaldoc.healdan.security.FolderReads;

/**
 * CE's full-text search, keeping only the hits whose file extension a subclass
 * accepts (spec 8.1). CE's search stops at the maximum number of hits, so it
 * runs with a window of at least {@link #FILTER_WINDOW} hits (or none, when no
 * maximum is asked for), and the filtered hits are then cut to the maximum
 * asked for. A caller that widens its own window, as the API's search does,
 * can {@link #setWidened turn that off}.
 * <p>
 * After the index's hits it adds the documents found by the words in their
 * Comments or in a custom property's value, or by a Number property's number
 * ({@link ValueMatch}), as the index can't find words in a property.
 * <p>
 * A window over 1,000 reaches the index as its number of rows, up to
 * {@link #ENGINE_ROWS}, through Healdan's edit in {@code FulltextSearch} (M6
 * spec 9.5); at or below it, the index's search handler gives its default of
 * {@link #HANDLER_ROWS}. The search {@link #isComplete says} whether it read
 * every hit the index has, and keeps the index's hits' scores, so a caller can
 * tell which of a window's hits come in the same order in every window
 * ({@link #lowestScore}).
 */
public abstract class ExtensionFilteredSearch extends FulltextSearch implements CountableSearch {

	/** The rows CE's search handler gives when FulltextSearch asks for none ({@code solrconfig.xml}) */
	static final int HANDLER_ROWS = 1000;

	/**
	 * How many full-text hits are filtered at least, when there is a maximum:
	 * the handler's own rows, which the old web page's searches always had. A
	 * wider window would reach the index as its rows since Healdan's edit in
	 * {@code FulltextSearch}, at several times the cost of every search
	 */
	static final int FILTER_WINDOW = HANDLER_ROWS;

	/** The most rows FulltextSearch asks the index for, Healdan's cap in its edit */
	static final int ENGINE_ROWS = 10000;

	/** How many documents the user can read that a value matches ({@link ValueMatch}) are found, at most */
	static final int VALUES_WINDOW = 1000;

	/** A character with the backslash that escapes it, or a slash with none */
	private static final Pattern SLASH = Pattern.compile("(?s)(\\\\.)|/");

	/** Documents matched by a value loaded and checked at a time */
	private static final int CHUNK = 500;

	private boolean widened = true;

	private boolean complete;

	/** Whether a wider window could find more: the index had more than it handed back, or the window cut hits */
	private boolean windowFull;

	/** The scores of the hits the index handed back in the last run, before CE's checks, highest first */
	private int[] scores = new int[0];

	/** Public, as CE creates the searches by reflection; FulltextSearch's own is protected */
	public ExtensionFilteredSearch() {
		super();
	}

	/**
	 * @param ext a hit's file extension, lower case; null if it has none
	 * @return true if hits with that extension are kept
	 */
	protected abstract boolean accepts(String ext);

	/**
	 * @return the files {@link #accepts} keeps, for the search by value to look
	 *         at no others, which would count toward {@link #VALUES_WINDOW}
	 */
	abstract ValueMatch.Kind kind();

	/**
	 * @param widened whether to read at least {@link #FILTER_WINDOW} hits, as
	 *        the old web page's searches do (the default); without, the
	 *        maximum asked for is the window
	 */
	public void setWidened(boolean widened) {
		this.widened = widened;
	}

	@Override
	public boolean isComplete() {
		return complete;
	}

	/**
	 * @return true if a wider window could find more hits in the last run;
	 *         false when the run is complete, or when only a cap of its own
	 *         that no window changes (that of the documents matched by a value) left
	 *         some out, so that widening would find the same hits again
	 */
	public boolean isWindowFull() {
		return windowFull;
	}

	/**
	 * CE orders a window's hits by {@link Hit#getScore()}, the score rounded
	 * to a percentage of the best hit's (1 to 100), then by file name. A hit
	 * the window left out scores no higher than the window's lowest, so every
	 * hit that scores above it is in the window, and those come in the same
	 * order whatever the window.
	 *
	 * @return the lowest score of the hits the index handed back in the last
	 *         run, including those CE then left out; 0 when there were none
	 */
	public int lowestScore() {
		return scores.length == 0 ? 0 : scores[scores.length - 1];
	}

	/**
	 * @param rank a hit's place in the index's order, from 1
	 * @return the score of the hit at that place among those the index handed
	 *         back in the last run, including those CE then left out; 0 past
	 *         the last
	 */
	public int scoreAt(int rank) {
		return rank >= 1 && rank <= scores.length ? scores[rank - 1] : 0;
	}

	/**
	 * @return how many hits the index handed back in the last run, including
	 *         those CE then left out
	 */
	public int engineHits() {
		return scores.length;
	}

	/**
	 * @param score a score
	 * @return how many of the hits the index handed back in the last run,
	 *         including those CE then left out, score above it
	 */
	public int engineHitsAbove(int score) {
		int above = 0;
		while (above < scores.length && scores[above] > score)
			above++;
		return above;
	}

	@Override
	protected void enrichAndPopulateHits(SearchOptions opt, Map<Long, Hit> hitsMap, long tenantId,
			Collection<Long> accessibleFolderIds) throws SearchException {
		// Before CE's checks drop any: the index's own hits
		scores = hitsMap.values().stream().mapToInt(Hit::getScore).map(score -> -score).sorted()
				.map(score -> -score).toArray();
		super.enrichAndPopulateHits(opt, hitsMap, tenantId, accessibleFolderIds);
	}

	/**
	 * Lucene reads what is between two slashes as a regular expression, and refuses a lone one, as in {@code 2026/041}.
	 *
	 * @param q the user's query
	 * @return it with every slash escaped, so that each is a plain character
	 */
	public static String plainSlashes(String q) {
		return SLASH.matcher(q).replaceAll(found -> found.group(1) != null ? "$1" : "\\\\/");
	}

	@Override
	public void internalSearch() throws SearchException {
		String expression = options.getExpression();
		int maxHits = options.getMaxHits();
		// Wider, never narrower: 0 asks for every hit
		int window = maxHits > 0 && widened ? Math.max(maxHits, FILTER_WINDOW) : maxHits;
		options.setMaxHits(window);
		if (expression != null)
			options.setExpression(plainSlashes(expression));
		// FulltextSearch leaves them as they were when the index finds nothing
		estimatedHitsNumber = 0;
		scores = new int[0];
		try {
			super.internalSearch();
		} finally {
			options.setMaxHits(maxHits);
			options.setExpression(expression);
		}

		// The index's own count of the hits, before CE's checks: more than it handed back means some were left there
		long rows = window > HANDLER_ROWS ? Math.min(window, ENGINE_ROWS) : HANDLER_ROWS;
		boolean engineHadMore = estimatedHitsNumber > rows;

		List<Hit> kept = hits.stream().filter(hit -> accepts(StringUtils.lowerCase(hit.getType()))).toList();
		boolean cut = maxHits > 0 && kept.size() > maxHits;
		// A full window may have left matching hits out
		moreHitsPresent = moreHitsPresent || cut;
		windowFull = engineHadMore || moreHitsPresent;
		complete = !windowFull;
		hits.clear();
		hits.addAll(cut ? kept.subList(0, maxHits) : kept);
		estimatedHitsNumber = kept.size();

		try {
			addValueHits();
		} catch (PersistenceException e) {
			throw new SearchException(e);
		}
	}

	private void addValueHits() throws PersistenceException {
		int maxHits = options.getMaxHits();
		if (StringUtils.isBlank(options.getExpression()))
			return;
		if (maxHits > 0 && hits.size() >= maxHits) {
			// The values weren't looked at, so there may be more, which a wider window would look at
			setWindowFull();
			return;
		}
		User user = UserDAO.get().findById(options.getUserId(), true);
		if (user == null)
			return;

		Set<Long> seen = new HashSet<>();
		hits.forEach(hit -> seen.add(hit.getId()));
		List<Long> matches = ValueMatch.documentIds(options.getExpression(), user.getTenantId(), VALUES_WINDOW,
				kind(), user, options.getFolderId(), options.isSearchInSubPath());
		// More documents may match than their window, whatever the search's: the total is a floor, but widening would
		// find the same matches again
		if (matches.size() >= VALUES_WINDOW)
			setIncomplete();
		List<Long> fresh = matches.stream().filter(id -> !seen.contains(id)).toList();
		FolderReads reads = new FolderReads(user);
		for (int from = 0; from < fresh.size(); from += CHUNK)
			for (Document document : readable(fresh.subList(from, Math.min(from + CHUNK, fresh.size())), reads)) {
				if (!accepts(StringUtils.lowerCase(document.getType())))
					continue;
				if (maxHits > 0 && hits.size() >= maxHits) {
					moreHitsPresent = true;
					setWindowFull();
					return;
				}
				hits.add(hit(document));
				estimatedHitsNumber++;
			}
	}

	/**
	 * @return those of the documents the user may read, in the order given; checked together, as one by one is slow, and
	 *         again after {@link ValueMatch}'s SQL, as the one rule is Java's
	 */
	private static List<Document> readable(List<Long> ids, FolderReads reads) throws PersistenceException {
		Map<Long, Document> readable = new HashMap<>();
		for (Document document : AccessChecks.readableDocuments(
				DocumentDAO.get().findByWhere("_entity.id in (:ids)", Map.of("ids", ids), null, null), reads))
			readable.put(document.getId(), document);
		List<Document> ordered = new ArrayList<>();
		for (Long id : ids)
			if (readable.containsKey(id))
				ordered.add(readable.get(id));
		return ordered;
	}

	/**
	 * A new hit, so that nothing done to it reaches the document. Like the index's hits it has no properties or tags,
	 * which {@code copyAttributes} would load one document at a time.
	 */
	private static Hit hit(Document document) {
		Hit hit = new Hit();
		hit.setId(document.getId());
		hit.setTenantId(document.getTenantId());
		hit.setDocRef(document.getDocRef());
		hit.setFolder(document.getFolder());
		hit.setCustomId(document.getCustomId());
		hit.setFileName(document.getFileName());
		// CE's search fails on a first hit whose type is null
		hit.setType(StringUtils.defaultString(document.getType()));
		hit.setFileSize(document.getFileSize());
		hit.setVersion(document.getVersion());
		hit.setFileVersion(document.getFileVersion());
		hit.setDate(document.getDate());
		hit.setPublisher(document.getPublisher());
		hit.setCreation(document.getCreation());
		hit.setCreator(document.getCreator());
		return hit;
	}

	/** A cap of the search's own, which no window changes, left some hits out */
	private void setIncomplete() {
		this.complete = false;
	}

	/** The window was full before every hit was added, so a wider one could find more */
	private void setWindowFull() {
		this.windowFull = true;
		this.complete = false;
	}
}
