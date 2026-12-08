// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.util;

import org.springframework.transaction.support.TransactionTemplate;

import com.logicaldoc.core.PersistenceException;

/**
 * Work that throws CE's checked {@link PersistenceException} (a Healdan rule's refusal is one), run in a Spring
 * transaction: the caller's if one is open, else one of its own, committed when the work returns. A
 * {@code PersistenceException} the work throws rolls the transaction back and reaches the caller as it was thrown,
 * which a {@link TransactionTemplate} alone can't do, as it rolls back only on an unchecked exception.
 */
public final class Transactions {

	private Transactions() {
	}

	/**
	 * Work that may throw CE's checked exception
	 *
	 * @param <T> what it returns
	 */
	@FunctionalInterface
	public interface Work<T> {
		T run() throws PersistenceException;
	}

	/**
	 * Runs the work in the template's transaction.
	 *
	 * @param transactions the template, which names the transaction manager and how to join the caller's
	 * @param work the work
	 * @return what the work returns
	 * @throws PersistenceException what the work threw, once the transaction is rolled back (the caller's, if it
	 *         joined one, is then marked to roll back)
	 */
	public static <T> T run(TransactionTemplate transactions, Work<T> work) throws PersistenceException {
		try {
			return transactions.execute(status -> {
				try {
					return work.run();
				} catch (PersistenceException e) {
					// A checked exception: wrapped, so that the template rolls back
					throw new Checked(e);
				}
			});
		} catch (Checked e) {
			throw e.wrapped;
		}
	}

	/** Carries a {@link PersistenceException} out of a transaction, which then rolls back */
	private static final class Checked extends RuntimeException {

		private static final long serialVersionUID = 1L;

		private final transient PersistenceException wrapped;

		Checked(PersistenceException wrapped) {
			super(wrapped);
			this.wrapped = wrapped;
		}
	}
}
