// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.properties;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import com.logicaldoc.healdan.HealdanRuleException;

/**
 * A word that something holds can't be removed (Admin app Stage 2 spec section 7.7): the refusal carries what holds
 * it, the Trash's share included, as the list's count leaves the Trash out. The route's {@code 409 in-use}.
 */
public class InUse extends HealdanRuleException {

	private static final long serialVersionUID = 1L;

	private final transient WordUse use;

	/**
	 * @param what the word as the sentence names it, such as {@code Class Letters}
	 * @param use what holds it
	 */
	public InUse(String what, WordUse use) {
		super(sentence(what, use));
		this.use = Objects.requireNonNull(use, "use");
	}

	/**
	 * @return what holds the word
	 */
	public WordUse use() {
		return use;
	}

	private static String sentence(String what, WordUse use) {
		long live = use.documents() + use.folders() + use.searchFolders();
		List<String> parts = new ArrayList<>();
		count(parts, use.documents(), "document");
		count(parts, use.folders(), "folder");
		count(parts, use.searchFolders(), "search folder");
		StringBuilder text = new StringBuilder("%s can't be removed: ".formatted(what));
		if (parts.isEmpty())
			text.append(use.inTrash() == 1 ? "1 item in the Trash holds it."
					: "%d items in the Trash hold it.".formatted(use.inTrash()));
		else {
			text.append(join(parts)).append(live == 1 ? " holds it" : " hold it");
			if (use.inTrash() > 0)
				text.append(", and %d %s in the Trash".formatted(use.inTrash(), use.inTrash() == 1 ? "item" : "items"));
			text.append('.');
		}
		return text.toString();
	}

	private static void count(List<String> parts, long n, String noun) {
		if (n > 0)
			parts.add("%d %s%s".formatted(n, noun, n == 1 ? "" : "s"));
	}

	private static String join(List<String> parts) {
		if (parts.size() == 1)
			return parts.get(0);
		return String.join(", ", parts.subList(0, parts.size() - 1)) + " and " + parts.get(parts.size() - 1);
	}
}
