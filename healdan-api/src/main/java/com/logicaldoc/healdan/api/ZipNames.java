// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api;

import java.util.Set;

/**
 * The names in a ZIP (user app gaps spec section 8.2). Each name, a file's or
 * a folder's, is one segment: {@code /}, {@code \} and control characters
 * become {@code _}, spaces at either end go, and a segment of dots alone, or
 * none at all, is {@code _}, so no entry leaves the archive's root. Two
 * entries that would share a path get {@code " (2)"}, {@code " (3)"}, a
 * file's before its extension and a folder's at the end.
 */
final class ZipNames {

	/** What takes the place of a character a name can't keep, and of a name that is none */
	private static final char PLACEHOLDER = '_';

	private ZipNames() {
	}

	/**
	 * @param folderPath the path of the folder it goes in, as {@link #folder}
	 *        gave it; empty for the archive's top
	 * @param fileName the file's name
	 * @param taken the paths given so far, files' and folders', to which this
	 *        one is added; a set that ignores case keeps apart names that
	 *        differ only in case
	 * @return the file's path in the archive, one no other entry has
	 */
	static String entry(String folderPath, String fileName, Set<String> taken) {
		String name = segment(fileName);
		int dot = name.lastIndexOf('.');
		// A leading dot starts no extension
		String base = dot > 0 ? name.substring(0, dot) : name;
		String extension = dot > 0 ? name.substring(dot) : "";
		return unique(folderPath, base, extension, taken);
	}

	/**
	 * @param parentPath the path of the folder it is in, as this gave it;
	 *        empty for the archive's top
	 * @param name the folder's name
	 * @param taken the paths given so far, to which this one is added
	 * @return the folder's path in the archive, without a {@code /} at its
	 *         end, one no other entry has
	 */
	static String folder(String parentPath, String name, Set<String> taken) {
		return unique(parentPath, segment(name), "", taken);
	}

	/**
	 * @param folderName the folder's name
	 * @return the archive's name for one folder alone
	 */
	static String archive(String folderName) {
		return segment(folderName) + ".zip";
	}

	private static String unique(String parentPath, String base, String extension, Set<String> taken) {
		String prefix = parentPath.isEmpty() ? "" : parentPath + "/";
		String path = prefix + base + extension;
		for (int n = 2; taken.contains(path); n++)
			path = prefix + base + " (" + n + ")" + extension;
		taken.add(path);
		return path;
	}

	/**
	 * @param name a file's or a folder's name
	 * @return the name as one segment of a path in the archive
	 */
	static String segment(String name) {
		if (name == null)
			return String.valueOf(PLACEHOLDER);
		StringBuilder clean = new StringBuilder(name.length());
		for (char c : name.toCharArray())
			clean.append(c == '/' || c == '\\' || Character.isISOControl(c) ? PLACEHOLDER : c);
		String segment = clean.toString().strip();
		if (segment.isEmpty() || segment.chars().allMatch(c -> c == '.'))
			return String.valueOf(PLACEHOLDER).repeat(Math.max(1, segment.length()));
		return segment;
	}
}
