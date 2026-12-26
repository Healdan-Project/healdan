// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.support;

import java.security.InvalidKeyException;
import java.security.NoSuchAlgorithmException;
import java.security.NoSuchProviderException;
import java.security.Provider;
import java.security.Security;
import java.security.spec.InvalidKeySpecException;
import java.security.spec.KeySpec;
import java.util.List;

import javax.crypto.SecretKey;
import javax.crypto.SecretKeyFactory;
import javax.crypto.SecretKeyFactorySpi;

/**
 * Counts the slow password hashes a thread makes, which are nearly all the
 * time a password check takes: a test of how long two refusals take compares
 * their counts, as their times vary with the machine. While it's open, it
 * stands in front of the JDK's PBKDF2 and hands each hash on to it.
 */
public final class SlowHashes implements AutoCloseable {

	private static final String ALGORITHM = "PBKDF2WithHmacSHA256";

	private static final ThreadLocal<Integer> MADE = ThreadLocal.withInitial(() -> 0);

	/** The lock a hash counts under, or null when each counts */
	private static final ThreadLocal<Object> LOCK = new ThreadLocal<>();

	private final Provider counting = new CountingProvider();

	public SlowHashes() {
		Security.insertProviderAt(counting, 1);
	}

	/**
	 * @param work what to run, on this thread
	 * @return how many slow hashes it made
	 */
	public int of(Runnable work) {
		MADE.set(0);
		work.run();
		return MADE.get();
	}

	/**
	 * @param lock a lock others wait for
	 * @param work what to run, on this thread
	 * @return how many slow hashes it made while it held the lock
	 */
	public int holding(Object lock, Runnable work) {
		LOCK.set(lock);
		try {
			return of(work);
		} finally {
			LOCK.remove();
		}
	}

	@Override
	public void close() {
		Security.removeProvider(counting.getName());
		MADE.remove();
	}

	private static final class CountingProvider extends Provider {

		private static final long serialVersionUID = 1L;

		CountingProvider() {
			super("HealdanSlowHashes", "1", "Counts PBKDF2 hashes in tests");
			putService(new Service(this, "SecretKeyFactory", ALGORITHM, Counting.class.getName(), List.of(), null) {
				@Override
				public Object newInstance(Object parameter) {
					return new Counting();
				}
			});
		}
	}

	private static final class Counting extends SecretKeyFactorySpi {

		private static SecretKeyFactory jdk() {
			try {
				return SecretKeyFactory.getInstance(ALGORITHM, "SunJCE");
			} catch (NoSuchAlgorithmException | NoSuchProviderException e) {
				throw new IllegalStateException(e);
			}
		}

		@Override
		protected SecretKey engineGenerateSecret(KeySpec spec) throws InvalidKeySpecException {
			Object lock = LOCK.get();
			if (lock == null || Thread.holdsLock(lock))
				MADE.set(MADE.get() + 1);
			return jdk().generateSecret(spec);
		}

		@Override
		protected KeySpec engineGetKeySpec(SecretKey key, Class<?> spec) throws InvalidKeySpecException {
			return jdk().getKeySpec(key, spec);
		}

		@Override
		protected SecretKey engineTranslateKey(SecretKey key) throws InvalidKeyException {
			return jdk().translateKey(key);
		}
	}
}
