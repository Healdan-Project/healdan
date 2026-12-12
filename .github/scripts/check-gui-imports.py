#!/usr/bin/env python3
# SPDX-FileCopyrightText: 2026 The Healdan Project
# SPDX-License-Identifier: LGPL-3.0-only
#
# Checks that Healdan's own server code doesn't depend on LogicalDOC's GWT interface, which is being removed from the
# build. Fails on each import of com.logicaldoc.gui or com.google.gwt (static imports and wildcards included), and on
# each fully qualified name in either package written in the code itself, in a tracked .java file under healdan-*/ or
# docker/tools/. A comment, a string or a character literal naming them is fine: they are blanked before the file is
# read. Lines are counted at line feeds only.
#
# EXEMPT holds exact paths, each with the reason they name the GUI or GWT. An entry whose file no longer exists, or no
# longer names them, fails, so the list can't go stale.
#
# Usage: check-gui-imports.py [repo root]
# Exit status: 0 when no file names them, 1 otherwise.

import pathlib
import re
import subprocess
import sys

EXEMPT = {}

PREFIXES = ("healdan-", "docker/tools/")
PACKAGES = r"(?:com\.logicaldoc\.gui|com\.google\.gwt)\b"
IMPORT = re.compile(r"^\s*import\s+(?:static\s+)?(" + PACKAGES + r"[\w.]*(?:\.\*)?)\s*;")
NAME = re.compile(r"(?<![\w.])(" + PACKAGES + r"(?:\s*\.\s*\w+)*)")


def tracked_files(root):
    listing = subprocess.run(["git", "ls-files", "-z"], cwd=root, check=True, capture_output=True).stdout
    return sorted(name.decode("utf-8", errors="replace") for name in listing.split(b"\0") if name)


def checked(name):
    return name.endswith(".java") and name.startswith(PREFIXES)


def code_only(text):
    """The text with every comment, string, text block and character literal blanked, line feeds kept."""
    out = []
    i, n = 0, len(text)

    def blank(start, end):
        out.append("".join("\n" if c == "\n" else " " for c in text[start:end]))

    while i < n:
        if text.startswith("//", i):
            end = text.find("\n", i)
            end = n if end < 0 else end
        elif text.startswith("/*", i):
            end = text.find("*/", i + 2)
            end = n if end < 0 else end + 2
        elif text.startswith('"""', i):
            end = i + 3
            while end < n and not text.startswith('"""', end):
                end += 2 if text[end] == "\\" else 1
            end = min(n, end + 3)
        elif text[i] in "\"'":
            quote, end = text[i], i + 1
            while end < n and text[end] != quote and text[end] != "\n":
                end += 2 if text[end] == "\\" else 1
            end = min(n, end + 1)
        else:
            out.append(text[i])
            i += 1
            continue
        blank(i, end)
        i = end
    return "".join(out)


def names(path):
    """(line number, what) for each import of, or qualified name in, the GUI or GWT in the file's code."""
    code = code_only(path.read_bytes().decode("iso-8859-1"))
    found = []
    for number, line in enumerate(code.split("\n"), start=1):
        match = IMPORT.match(line)
        if match:
            found.append((number, f"imports {match.group(1)}"))
            continue
        for match in NAME.finditer(line):
            name = re.sub(r"\s+", "", match.group(1))
            found.append((number, f"names {name}"))
    return found


def find_problems(root):
    root = pathlib.Path(root)
    problems = []
    used = set()
    tracked = tracked_files(root)
    for name in tracked:
        path = root / name
        if not checked(name) or not path.is_file():
            continue
        found = names(path)
        if not found:
            continue
        if name in EXEMPT:
            used.add(name)
            continue
        for number, what in found:
            problems.append(f"{name}:{number}: {what}")
    for name in sorted(EXEMPT):
        if name in used:
            continue
        why = ("is no longer tracked" if name not in tracked or not (root / name).is_file()
               else "no longer names the GUI or GWT")
        problems.append(f"{name}: EXEMPT entry {why}. Remove it from EXEMPT.")
    return problems


def main(argv):
    root = pathlib.Path(argv[0]) if argv else pathlib.Path(__file__).resolve().parents[2]
    problems = find_problems(root)
    for problem in problems:
        print(problem)
    return 1 if problems else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
