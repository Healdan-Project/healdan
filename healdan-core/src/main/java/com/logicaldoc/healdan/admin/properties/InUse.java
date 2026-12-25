// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.admin.properties;

import java.util.ArrayList;
import java.util.List;
import java.util.Objects;

import com.logicaldoc.healdan.HealdanRuleException;

/**
 * A word that something holds can't be removed (Admin app Stage 2 spec section 7.7): the refusal carries what holds
 * it, the Trash's share included, as the list's count leaves the Trash out. For a custom property and its choices it
 * also names the search folders whose rules name it, and it refuses a change of a property's Classes that one of those
 * rules needs ({@link #classes}). The route's {@code 409 in-use}.
 */
public class InUse extends HealdanRuleException {

	private static final long serialVersionUID = 1L;

	private final transient WordUse use;

	private final transient NamingRules rules;

	/**
	 * @param what the word as the sentence names it, such as {@code Class Letters}
	 * @param use what holds it
	 */
	public InUse(String what, WordUse use) {
		this(what, use, NamingRules.NONE);
	}

	/**
	 * @param what the word as the sentence names it, such as {@code Property Paid}
	 * @param use what holds it, the search folders counted
	 * @param rules the search folders whose rules name it
	 */
	public InUse(String what, WordUse use, NamingRules rules) {
		this(sentence(what + " can't be removed", "hold", use) + rules.sentence(), rules, use);
	}

	private InUse(String message, NamingRules rules, WordUse use) {
		super(message);
		this.use = Objects.requireNonNull(use, "use");
		this.rules = rules;
	}

	/**
	 * @param label a custom property's label
	 * @param lost the Classes of the rules in the way, which the change would take from the property; empty where a rule
	 *        names no Class, as it needs a property of every Class
	 * @param rules the search folders in the way
	 * @return the refusal of a change of the property's Classes; its {@link #use} counts these search folders alone
	 */
	static InUse classes(String label, List<String> lost, NamingRules rules) {
		String what = lost.isEmpty() ? "Property %s has to apply to every Class".formatted(label)
				: "Property %s can't stop applying to %s %s".formatted(label, lost.size() == 1 ? "Class" : "Classes",
						join(lost));
		WordUse use = new WordUse(0, 0, rules.live(), rules.inTrash());
		return new InUse(sentence(what, "name", use) + rules.sentence(), rules, use);
	}

	/**
	 * @return the search folders whose rules name it, for a custom property, a choice of one and a change of its Classes;
	 *         {@link NamingRules#NONE} for a Class or a Subclass, whose search folders are only counted
	 */
	public NamingRules rules() {
		return rules;
	}

	/**
	 * @return what holds the word
	 */
	public WordUse use() {
		return use;
	}

	/** @param verb what they do to it, {@code hold} or {@code name} */
	private static String sentence(String what, String verb, WordUse use) {
		long live = use.documents() + use.folders() + use.searchFolders();
		List<String> parts = new ArrayList<>();
		count(parts, use.documents(), "document");
		count(parts, use.folders(), "folder");
		count(parts, use.searchFolders(), "search folder");
		StringBuilder text = new StringBuilder("%s: ".formatted(what));
		if (parts.isEmpty())
			text.append(use.inTrash() == 1 ? "1 item in the Trash %ss it.".formatted(verb)
					: "%d items in the Trash %s it.".formatted(use.inTrash(), verb));
		else {
			text.append(join(parts)).append(" %s%s it".formatted(verb, live == 1 ? "s" : ""));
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
