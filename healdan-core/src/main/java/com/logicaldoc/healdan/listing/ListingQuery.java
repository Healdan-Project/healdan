// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.listing;

import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;

import com.logicaldoc.healdan.profile.PropertyColumn;

/**
 * How to list documents (M6 spec sections 6.2 and 9.2): the order, the filters
 * and the page. An empty filter doesn't filter; values within one filter are
 * alternatives, and the filters all apply together.
 *
 * @param sort what to sort by; null, with no {@code property}, keeps the
 *        order of a list of ids given (reversed when descending), and lists a
 *        folder by title
 * @param descending whether the order is reversed; documents with no value
 *        to sort by come last either way, and ties go by id, the same way
 * @param kinds the {@link FileKinds} to keep
 * @param authors the usernames of the authors to keep
 * @param classes the classes to keep
 * @param clients the client numbers to keep, such as {@code 998}
 * @param matters the matters to keep, by client and matter number, such as
 *        {@code 998.1}
 * @param edited the edit dates to keep, or null for any
 * @param offset how many documents to skip
 * @param limit the most documents to return; 0 asks for the total alone
 * @param property the custom property to sort by, in place of {@code sort},
 *        which is then null; null for none
 * @param properties the filters on custom properties, never null; a folder's
 *        list alone is given any
 */
public record ListingQuery(Sort sort, boolean descending, Set<String> kinds, Set<String> authors,
		Set<String> classes, Set<String> clients, Set<String> matters, Edited edited, int offset, int limit,
		PropertyColumn property, List<PropertyFilter> properties) {

	/**
	 * What a listing sorts by
	 */
	public enum Sort {
		/** The file name, ignoring case */
		TITLE,
		/** The doc #, as a number */
		DOC_NUMBER,
		/** The file's version, as a list shows it, by its major then its minor number */
		VERSION,
		/** The Author's name, as it shows */
		AUTHOR,
		/** When the document last changed */
		EDITED,
		/** The stamped client's number, then the matter's, each as a number: 998.9 before 998.10 */
		MATTER,
		/** The stamped client's name, ignoring case */
		CLIENT,
		/** The folder's name, ignoring case, then as {@link #MATTER} */
		LOCATION,
		/** When the document was filed */
		FILED,
		/** The file's size */
		SIZE,
		/** The names the File Type filter shows, A to Z, then the extension, ignoring case */
		TYPE,
		/** The Class, ignoring case */
		CLASS,
		/** The Subclass, ignoring case */
		SUBCLASS,
		/** The Typist's name, as {@link #AUTHOR} sorts */
		TYPIST,
		/** An email's From, ignoring case; a document that isn't an email, by its type, has none */
		FROM,
		/** An email's To, ignoring case; a document that isn't an email has none */
		TO,
		/** When an email was sent; a document that isn't an email has none */
		SENT
	}

	/**
	 * The days a document's last change falls on, both included, each from its
	 * midnight to the next in the time zone given (M6 R90: the person's own,
	 * which the app sends).
	 *
	 * @param from the first day, or null for no start
	 * @param to the last day, or null for no end
	 * @param zone the time zone the days are in; null for the server's
	 */
	public record Edited(LocalDate from, LocalDate to, ZoneId zone) {

		public Edited {
			if (from != null && to != null && from.isAfter(to))
				throw new IllegalArgumentException("The edit dates end before they start");
		}

		/**
		 * The days in the server's time zone
		 */
		public Edited(LocalDate from, LocalDate to) {
			this(from, to, null);
		}

		/**
		 * @return the time zone the days are in: the one given, else the
		 *         server's
		 */
		public ZoneId zoneOrServers() {
			return zone != null ? zone : ZoneId.systemDefault();
		}

		/**
		 * @param name {@code today}, {@code 7d} (today and the six days
		 *        before), {@code 30d} (today and the 29 before) or {@code year}
		 *        (from the 1st of January)
		 * @param clock what today is, and in which time zone, which the days
		 *        are then in too
		 * @return the days, up to today
		 * @throws IllegalArgumentException for another name
		 */
		public static Edited preset(String name, Clock clock) {
			LocalDate today = LocalDate.now(clock);
			ZoneId zone = clock.getZone();
			return switch (name == null ? "" : name) {
			case "today" -> new Edited(today, today, zone);
			case "7d" -> new Edited(today.minusDays(6), today, zone);
			case "30d" -> new Edited(today.minusDays(29), today, zone);
			case "year" -> new Edited(today.withDayOfYear(1), today, zone);
			default -> throw new IllegalArgumentException("No edit date preset " + name);
			};
		}
	}

	public ListingQuery {
		kinds = copy(kinds);
		authors = copy(authors);
		classes = copy(classes);
		clients = copy(clients);
		matters = copy(matters);
		properties = properties == null ? List.of() : List.copyOf(properties);
		for (String kind : kinds)
			if (!FileKinds.isKind(kind))
				throw new IllegalArgumentException("No file kind " + kind);
		if (offset < 0 || limit < 0)
			throw new IllegalArgumentException("The offset and the limit can't be negative");
		if (sort != null && property != null)
			throw new IllegalArgumentException("A listing sorts by a column or by a property, not both");
	}

	private static Set<String> copy(Set<String> values) {
		return values == null ? Set.of() : Set.copyOf(values);
	}

	/**
	 * @param sort what to sort by, or null
	 * @param descending whether the order is reversed
	 * @param offset how many documents to skip
	 * @param limit the most documents to return
	 * @return the query, with no filters
	 */
	public static ListingQuery of(Sort sort, boolean descending, int offset, int limit) {
		return new ListingQuery(sort, descending, null, null, null, null, null, null, offset, limit, null,
				null);
	}

	/**
	 * @return the same query for another page
	 */
	public ListingQuery page(int newOffset, int newLimit) {
		return new ListingQuery(sort, descending, kinds, authors, classes, clients, matters, edited, newOffset,
				newLimit, property, properties);
	}

	public ListingQuery withKinds(Set<String> newKinds) {
		return new ListingQuery(sort, descending, newKinds, authors, classes, clients, matters, edited, offset,
				limit, property, properties);
	}

	public ListingQuery withAuthors(Set<String> newAuthors) {
		return new ListingQuery(sort, descending, kinds, newAuthors, classes, clients, matters, edited, offset,
				limit, property, properties);
	}

	public ListingQuery withClasses(Set<String> newClasses) {
		return new ListingQuery(sort, descending, kinds, authors, newClasses, clients, matters, edited, offset,
				limit, property, properties);
	}

	public ListingQuery withClients(Set<String> newClients) {
		return new ListingQuery(sort, descending, kinds, authors, classes, newClients, matters, edited, offset,
				limit, property, properties);
	}

	public ListingQuery withMatters(Set<String> newMatters) {
		return new ListingQuery(sort, descending, kinds, authors, classes, clients, newMatters, edited, offset,
				limit, property, properties);
	}

	public ListingQuery withEdited(Edited newEdited) {
		return new ListingQuery(sort, descending, kinds, authors, classes, clients, matters, newEdited, offset,
				limit, property, properties);
	}

	/**
	 * @param newProperties the filters on custom properties; null for none
	 * @return the same query with these in place of any it had
	 */
	public ListingQuery withProperties(List<PropertyFilter> newProperties) {
		return new ListingQuery(sort, descending, kinds, authors, classes, clients, matters, edited, offset,
				limit, property, newProperties);
	}

	/**
	 * @param id a property's column id
	 * @return the same query without the property's own filter, as its counts
	 *         are taken
	 */
	public ListingQuery withoutProperty(String id) {
		return withProperties(properties.stream().filter(filter -> !filter.property().id().equals(id)).toList());
	}

	/**
	 * @param newProperty the custom property to sort by
	 * @param newDescending whether the order is reversed
	 * @return the same query, sorted by the property in place of any sort it
	 *         had. {@link FolderListing} sorts a folder and a list of ids by it
	 *         alike, a hidden value as none, and doesn't check that a list
	 *         offers the property: that's the caller's.
	 */
	public ListingQuery sortedBy(PropertyColumn newProperty, boolean newDescending) {
		return new ListingQuery(null, newDescending, kinds, authors, classes, clients, matters, edited, offset,
				limit, newProperty, properties);
	}

	/**
	 * @return whether any filter is set
	 */
	public boolean filtered() {
		return !kinds.isEmpty() || !authors.isEmpty() || !classes.isEmpty() || !clients.isEmpty()
				|| !matters.isEmpty() || !properties.isEmpty()
				|| edited != null && (edited.from() != null || edited.to() != null);
	}

	/**
	 * @param facet a facet's name ({@link Facets#NAMES})
	 * @return the same query without the facet's own filter, as its counts
	 *         are taken
	 */
	ListingQuery without(String facet) {
		return switch (facet) {
		case Facets.TYPE -> withKinds(null);
		case Facets.AUTHOR -> withAuthors(null);
		case Facets.CLASS -> withClasses(null);
		case Facets.CLIENT -> withClients(null);
		case Facets.MATTER -> withMatters(null);
		default -> throw new IllegalArgumentException("No facet " + facet);
		};
	}
}
