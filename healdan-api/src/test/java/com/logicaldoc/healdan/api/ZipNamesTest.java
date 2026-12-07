// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

package com.logicaldoc.healdan.api;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;

import org.junit.Test;

/**
 * The names of a ZIP's entries (user app gaps spec section 8.2): distinct, and
 * none that leaves the archive's root or holds a control character.
 */
public class ZipNamesTest {

	@Test
	public void aTakenNameGetsANumberBeforeItsExtension() {
		Set<String> taken = new HashSet<>(Set.of("a.pdf"));

		assertEquals("a (2).pdf", ZipNames.entry("", "a.pdf", taken));
		assertEquals("a (3).pdf", ZipNames.entry("", "a.pdf", taken));
		assertTrue(taken.containsAll(List.of("a (2).pdf", "a (3).pdf")));
	}

	@Test
	public void aNameWithoutAnExtensionGetsItsNumberAtTheEnd() {
		Set<String> taken = new HashSet<>();

		assertEquals("Notes", ZipNames.entry("", "Notes", taken));
		assertEquals("Notes (2)", ZipNames.entry("", "Notes", taken));
		// A leading dot isn't an extension
		assertEquals(".profile", ZipNames.entry("", ".profile", taken));
		assertEquals(".profile (2)", ZipNames.entry("", ".profile", taken));
	}

	@Test
	public void namesInAFolderAreItsOwn() {
		Set<String> taken = new HashSet<>();

		assertEquals("a.pdf", ZipNames.entry("", "a.pdf", taken));
		assertEquals("Old Drafts/a.pdf", ZipNames.entry("Old Drafts", "a.pdf", taken));
		assertEquals("Old Drafts/Sub/a.pdf", ZipNames.entry("Old Drafts/Sub", "a.pdf", taken));
		assertEquals("Old Drafts/Sub/a (2).pdf", ZipNames.entry("Old Drafts/Sub", "a.pdf", taken));
	}

	@Test
	public void theArchivesSetKeepsNamesApartWithoutRegardToUnicodeForm() {
		Set<String> taken = ZipNames.taken();

		// Caf\u00e9 as Windows sends it (NFC), then as a Mac often does (NFD): one name on macOS
		assertEquals("Caf\u00e9.docx", ZipNames.entry("", "Caf\u00e9.docx", taken));
		assertEquals("Cafe\u0301 (2).docx", ZipNames.entry("", "Cafe\u0301.docx", taken));
		// And without regard to case, as before
		assertEquals("CAF\u00c9 (3).docx", ZipNames.entry("", "CAF\u00c9.docx", taken));
	}

	@Test
	public void aNumberedNameStaysWithin255Characters() {
		Set<String> taken = ZipNames.taken();
		String name = "x".repeat(251) + ".eml";

		assertEquals(name, ZipNames.entry("", name, taken));
		String second = ZipNames.entry("", name, taken);
		assertEquals("x".repeat(247) + " (2).eml", second);
		assertEquals(255, second.length());
		// A folder's too, and one past (9)
		String folder = "y".repeat(255);
		assertEquals(folder, ZipNames.folder("", folder, taken));
		for (int n = 2; n <= 10; n++)
			assertTrue(ZipNames.folder("", folder, taken).length() <= 255);
		assertEquals("y".repeat(250) + " (11)", ZipNames.folder("", folder, taken));
	}

	@Test
	public void aSetThatIgnoresCaseKeepsNamesApartWithoutRegardToCase() {
		Set<String> taken = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);

		assertEquals("Lease.pdf", ZipNames.entry("", "Lease.pdf", taken));
		assertEquals("lease (2).pdf", ZipNames.entry("", "lease.pdf", taken));
	}

	@Test
	public void noNameLeavesTheRootOrHoldsAControlCharacter() {
		Set<String> taken = new HashSet<>();
		for (String name : List.of("../x", "..", ".", "a/b.txt", "a\\b.txt", "a\u0000b.txt", "a\nb.txt",
				"tab\there.txt", "del\u007f.txt", "c1\u0085.txt", "/etc/passwd", "\\\\server\\share", "   ", "")) {
			String entry = ZipNames.entry("", name, taken);
			assertSafe(name, entry);
			assertFalse(name + " gave " + entry, entry.contains("/"));
		}
	}

	@Test
	public void aFolderPathKeepsItsSlashBetweenSegmentsOnly() {
		Set<String> taken = new HashSet<>();

		String top = ZipNames.folder("", "../Old/Drafts", taken);
		assertEquals(".._Old_Drafts", top);
		String sub = ZipNames.folder(top, "a\\b\u0001", taken);
		assertEquals(".._Old_Drafts/a_b_", sub);
		String entry = ZipNames.entry(sub, "x/y.pdf", taken);
		assertEquals(".._Old_Drafts/a_b_/x_y.pdf", entry);
		assertSafe("the entry", entry);
	}

	@Test
	public void aFolderTakesItsNumberAtTheEnd() {
		Set<String> taken = new HashSet<>();

		assertEquals("v1.2", ZipNames.folder("", "v1.2", taken));
		assertEquals("v1.2 (2)", ZipNames.folder("", "v1.2", taken));
		// A file and a folder of one name are kept apart too
		assertEquals("v1 (2).2", ZipNames.entry("", "v1.2", taken));
	}

	@Test
	public void noNameHoldsWhatWindowsRefuses() {
		Set<String> taken = new HashSet<>();

		assertEquals("a_b_c_d_e_f_g_h.txt", ZipNames.entry("", "a:b*c?d\"e<f>g|h.txt", taken));
		// Dots and spaces at the end go, as Windows' extractor refuses them
		assertEquals("report", ZipNames.entry("", "report. . ", taken));
		assertEquals("Drafts", ZipNames.folder("", "Drafts... ", taken));
		assertEquals("Q3_ plan", ZipNames.folder("Drafts", " Q3: plan. ", taken).substring("Drafts/".length()));
		for (String entry : taken)
			for (String segment : entry.split("/"))
				assertFalse(entry, segment.matches(".*[:*?\"<>|].*") || segment.endsWith(".") || segment.endsWith(" "));
	}

	@Test
	public void namesAreKeptApartOnceMade() {
		Set<String> taken = new TreeSet<>(String.CASE_INSENSITIVE_ORDER);

		assertEquals("a_b.txt", ZipNames.entry("", "a:b.txt", taken));
		assertEquals("a_b (2).txt", ZipNames.entry("", "a?b.txt", taken));
		assertEquals("A_B (3).txt", ZipNames.entry("", "A_B.txt", taken));
		assertEquals("Notes", ZipNames.entry("", "Notes.", taken));
		assertEquals("Notes (2)", ZipNames.entry("", "Notes", taken));
	}

	@Test
	public void theArchiveIsNamedAfterItsFolder() {
		assertEquals("Old Drafts.zip", ZipNames.archive("Old Drafts"));
		assertEquals("a_b.zip", ZipNames.archive("a/b"));
		assertEquals("Q3_ plan.zip", ZipNames.archive("Q3: plan."));
	}

	private static void assertSafe(String name, String entry) {
		assertFalse(name + " gave an empty entry", entry.isEmpty());
		assertFalse(name + " gave " + entry, entry.startsWith("/"));
		assertFalse(name + " gave " + entry, entry.contains("\\"));
		for (String segment : entry.split("/", -1)) {
			assertFalse(name + " gave " + entry, segment.isEmpty());
			assertFalse(name + " gave " + entry, segment.equals(".") || segment.equals(".."));
		}
		for (char c : entry.toCharArray())
			assertFalse(name + " gave a control character", Character.isISOControl(c));
	}
}
