// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.people;

import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;

import org.springframework.stereotype.Service;

import com.logicaldoc.healdan.admin.Page;
import com.logicaldoc.util.spring.Context;

/**
 * Monitoring's Checked Out (Stage 2 spec section 7.10): everyone's check-outs, of the reader's tenant, as a person's
 * page lists theirs ({@link PersonCheckouts}, whose query this widens to everyone), each with who has it checked out.
 * It reads every check-out once, a few statements each, then filters, sorts and pages in Java, as the Users list does:
 * fine for hundreds; a firm holding thousands would want a page read in SQL.
 */
@Service
public class AllCheckouts {

	/** The sort by default: when it was checked out */
	public static final String SINCE = "since";

	/**
	 * What the list sorts by, each a column's order, lowest first: when it was checked out, its doc #, its title and
	 * who has it, by name, ignoring case
	 */
	private static final Map<String, Comparator<CheckoutRow>> SORTS = Map.of(SINCE,
			Comparator.comparing((CheckoutRow row) -> row.checkout().since(),
					Comparator.nullsLast(Comparator.naturalOrder())),
			"docNumber", Comparator.comparingLong((CheckoutRow row) -> row.checkout().docNumber()), "title",
			text(row -> row.checkout().title()), "checkedOutTo", text(row -> row.holder().name()));

	/**
	 * @return the bean in the application context
	 */
	public static AllCheckouts get() {
		return Context.get(AllCheckouts.class);
	}

	/**
	 * @param sort a column's name
	 * @return whether the list sorts by it: {@code since}, {@code docNumber}, {@code title} or {@code checkedOutTo}
	 */
	public static boolean sorts(String sort) {
		return SORTS.containsKey(sort);
	}

	/**
	 * Everyone's check-outs, filtered, sorted and paged. A check-out whose time isn't recorded comes last whichever
	 * the order when sorted by it; ties go by doc #, lowest first, whichever the order.
	 *
	 * @param tenantId the reader's tenant, whose documents alone it lists
	 * @param filter which to keep
	 * @param sort the column to sort by, one {@link #sorts} takes
	 * @param descending true for the highest first
	 * @param offset how many to skip
	 * @param limit the most to return
	 * @return the page
	 * @throws IllegalArgumentException for a sort it doesn't take, which the caller refuses first
	 */
	public Page<CheckoutRow> list(long tenantId, CheckoutFilter filter, String sort, boolean descending, int offset,
			int limit) {
		Objects.requireNonNull(filter, "filter");
		Comparator<CheckoutRow> column = SORTS.get(sort);
		if (column == null)
			throw new IllegalArgumentException("No sort by " + sort);
		Instant before = filter.olderThanDays() != null
				? Instant.now().minus(filter.olderThanDays(), ChronoUnit.DAYS)
				: null;
		List<CheckoutRow> kept = PersonCheckouts.rows(filter.userId(), tenantId).stream()
				.filter(row -> filter.matterId() == null || row.checkout().matter() != null
						&& row.checkout().matter().id() == filter.matterId())
				.filter(row -> before == null || row.checkout().since() != null
						&& row.checkout().since().isBefore(before))
				.sorted(order(sort, column, descending)).toList();
		int from = Math.min(Math.max(offset, 0), kept.size());
		int to = (int) Math.min((long) from + Math.max(limit, 0), kept.size());
		return new Page<>(kept.subList(from, to), offset, limit, kept.size());
	}

	private static Comparator<CheckoutRow> order(String sort, Comparator<CheckoutRow> column, boolean descending) {
		Comparator<CheckoutRow> directed = descending ? column.reversed() : column;
		// A check-out with no time comes last both ways
		if (SINCE.equals(sort))
			directed = Comparator.comparing((CheckoutRow row) -> row.checkout().since(),
					Comparator.nullsLast(descending ? Comparator.<Instant>reverseOrder() : Comparator.naturalOrder()));
		return directed.thenComparingLong(row -> row.checkout().docNumber());
	}

	private static Comparator<CheckoutRow> text(Function<CheckoutRow, String> value) {
		return Comparator.comparing((CheckoutRow row) -> value.apply(row) == null ? "" : value.apply(row).strip()
				.toLowerCase(Locale.ROOT));
	}
}
