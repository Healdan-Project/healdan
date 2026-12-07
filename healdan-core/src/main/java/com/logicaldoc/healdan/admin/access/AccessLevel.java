// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.access;

import java.util.Collections;
import java.util.EnumSet;
import java.util.Objects;
import java.util.Set;

import com.logicaldoc.core.security.Permission;

/**
 * A row's permissions as a level (Admin app spec section 8.4; owner: as in iManage), {@code openapi-admin.yaml}'s
 * {@code AccessLevel}. The match is exact: a row with one flag more or fewer than a level's is {@link #CUSTOM}, which
 * Show Every Permission edits flag by flag. The Workspace Editor offers Read Only, Read/Write and Full Access, and
 * shows {@link #CAN_SEE}, a Store's one level, as Custom on a folder.
 */
public enum AccessLevel {

	/** Read, Preview, Download, Print and Email */
	READ_ONLY(EnumSet.of(Permission.READ, Permission.PREVIEW, Permission.DOWNLOAD, Permission.PRINT,
			Permission.EMAIL)),

	/** Read Only's, plus Write, Add, Rename, Move and Delete */
	READ_WRITE(EnumSet.of(Permission.READ, Permission.PREVIEW, Permission.DOWNLOAD, Permission.PRINT,
			Permission.EMAIL, Permission.WRITE, Permission.ADD, Permission.RENAME, Permission.MOVE, Permission.DELETE)),

	/** All 25, which is what a matter's owner gets */
	FULL_ACCESS(EnumSet.allOf(Permission.class)),

	/** Read alone: who can see a Store */
	CAN_SEE(EnumSet.of(Permission.READ)),

	/** Any other set of permissions, none included */
	CUSTOM(null);

	private final Set<Permission> permissions;

	/** The permissions without Add, Import, Export and Store, which only a folder's row holds */
	private final Set<Permission> documentPermissions;

	AccessLevel(Set<Permission> permissions) {
		this.permissions = permissions != null ? Collections.unmodifiableSet(permissions) : null;
		if (permissions != null) {
			// Written out here: an enum's constants are made before its static fields
			Set<Permission> document = EnumSet.noneOf(Permission.class);
			document.addAll(permissions);
			document.removeAll(EnumSet.of(Permission.ADD, Permission.IMPORT, Permission.EXPORT, Permission.STORE));
			this.documentPermissions = Collections.unmodifiableSet(document);
		} else {
			this.documentPermissions = null;
		}
	}

	/**
	 * @param granted what a row grants
	 * @return the level whose permissions are exactly those, {@link #CUSTOM} if none's are
	 */
	public static AccessLevel of(Set<Permission> granted) {
		Objects.requireNonNull(granted, "granted");
		for (AccessLevel level : values())
			if (level.permissions != null && level.permissions.equals(granted))
				return level;
		return CUSTOM;
	}

	/**
	 * @return the level's permissions, which can't be changed
	 * @throws UnsupportedOperationException for {@link #CUSTOM}, which is any set but the others'
	 */
	public Set<Permission> permissions() {
		if (permissions == null)
			throw new UnsupportedOperationException("Custom is any set of permissions but the levels'");
		return permissions;
	}

	/**
	 * A document's row holds 21 of the 25 permissions (User app gaps spec, section 9.2): a folder's Add, Import,
	 * Export and Store mean nothing on a document, so its Read/Write has no Add, and its Full Access is the 21.
	 *
	 * @return the level's permissions without Add, Import, Export and Store, which can't be changed
	 * @throws UnsupportedOperationException for {@link #CUSTOM}, which is any set but the others'
	 */
	public Set<Permission> documentPermissions() {
		if (documentPermissions == null)
			throw new UnsupportedOperationException("Custom is any set of permissions but the levels'");
		return documentPermissions;
	}

	/**
	 * @param granted what a document's row grants
	 * @return Read Only, Read/Write or Full Access, whose {@link #documentPermissions()} are exactly those;
	 *         {@link #CUSTOM} for any other set, a Store's {@link #CAN_SEE} included, as a document offers only the
	 *         three
	 */
	public static AccessLevel ofDocument(Set<Permission> granted) {
		Objects.requireNonNull(granted, "granted");
		for (AccessLevel level : new AccessLevel[] { READ_ONLY, READ_WRITE, FULL_ACCESS })
			if (level.documentPermissions().equals(granted))
				return level;
		return CUSTOM;
	}
}
