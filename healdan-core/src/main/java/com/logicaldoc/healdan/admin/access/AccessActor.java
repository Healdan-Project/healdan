// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.access;

/**
 * Who changes a folder's permissions, which decides who may (User app gaps spec, section 9.5): the rules that bind the
 * change are the same either way.
 */
public enum AccessActor {

	/** The Admin app: only an administrator, on any workspace's folder, a template's included */
	ADMIN,

	/**
	 * The User app: anyone who holds Security on the folder, administrators included, on a matter's folder only, and
	 * never so as to lose that Security
	 */
	HOLDER
}
