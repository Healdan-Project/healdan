// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.util;

import java.io.IOException;

import org.apache.commons.lang3.exception.ExceptionUtils;

/**
 * A storage backend that answers and refuses, as with a revoked key or a bucket that is gone: a fault of the storage,
 * which says nothing about the file. {@code healdan-storage}'s {@code BackendFailingException} is one. It lives here
 * for the reason {@link StorageUnreachableException} does: {@code healdan-core}'s preview worker waits it out, and
 * doesn't depend on that module.
 */
public class StorageFailingException extends IOException {

	private static final long serialVersionUID = 1L;

	public StorageFailingException(String message) {
		super(message);
	}

	public StorageFailingException(String message, Throwable cause) {
		super(message, cause);
	}

	/**
	 * @param failure what went wrong, possibly null
	 * @return the first of these in the failure's chain of causes, the failure itself included; null if there is none
	 */
	public static StorageFailingException in(Throwable failure) {
		return ExceptionUtils.throwableOfType(failure, StorageFailingException.class);
	}
}
