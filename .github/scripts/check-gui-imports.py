#!/usr/bin/env python3
# SPDX-FileCopyrightText: 2026 The Healdan Project
# SPDX-License-Identifier: LGPL-3.0-only
#
# Checks that Healdan's own server code doesn't depend on LogicalDOC's GWT interface, which is being removed from the
# build. Fails on each import of com.logicaldoc.gui or com.google.gwt (static imports and wildcards included) in a
# tracked .java file under healdan-*/ or docker/tools/. A comment or a string naming them is fine: only an import
# statement at the start of a line counts.
#
# EXEMPT holds exact paths, each with the reason its imports stay. An entry whose file no longer exists, or no longer
# has such an import, fails, so the list can't go stale.
#
# Usage: check-gui-imports.py [repo root]
# Exit status: 0 when no file imports them, 1 otherwise.

import pathlib
import re
import subprocess
import sys

EXEMPT = {}

PREFIXES = ("healdan-", "docker/tools/")
IMPORT = re.compile(r"^\s*import\s+(?:static\s+)?((?:com\.logicaldoc\.gui|com\.google\.gwt)\b[\w.]*(?:\.\*)?)\s*;")


def tracked_files(root):
    listing = subprocess.run(["git", "ls-files", "-z"], cwd=root, check=True, capture_output=True).stdout
    return sorted(name.decode("utf-8", errors="replace") for name in listing.split(b"\0") if name)


def checked(name):
    return name.endswith(".java") and name.startswith(PREFIXES)


def imports(path):
    """(line number, imported name) for each import of the GUI or GWT in the file."""
    text = path.read_bytes().decode("iso-8859-1")
    found = []
    for number, line in enumerate(text.splitlines(), start=1):
        match = IMPORT.match(line)
        if match:
            found.append((number, match.group(1)))
    return found


def find_problems(root):
    root = pathlib.Path(root)
    problems = []
    used = set()
    for name in tracked_files(root):
        path = root / name
        if not checked(name) or not path.is_file():
            continue
        found = imports(path)
        if not found:
            continue
        if name in EXEMPT:
            used.add(name)
            continue
        for number, imported in found:
            problems.append(f"{name}:{number}: imports {imported}")
    tracked = set(tracked_files(root))
    for name in sorted(EXEMPT):
        if name in used:
            continue
        why = ("is no longer tracked" if name not in tracked or not (root / name).is_file()
               else "no longer imports the GUI or GWT")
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
