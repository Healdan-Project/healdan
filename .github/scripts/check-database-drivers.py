#!/usr/bin/env python3
# SPDX-FileCopyrightText: 2026 The Healdan Project
# SPDX-License-Identifier: LGPL-3.0-only
#
# Checks that Healdan neither ships nor offers Oracle, SQL Server or MariaDB. Healdan runs on PostgreSQL only
# (Healdan-Project/healdan#110): the WAR ships none of the three's drivers, and an upstream sync can bring any back.
# MariaDB's went with the command that moved an install's data from it. Run by
# .github/workflows/build-logicaldoc.yml. The designs are
# docs/superpowers/specs/2026-11-01-open-source-databases-design.md and 2026-11-18-postgresql-design.md (section 9.7).
#
# Fails when:
#   - a tracked pom.xml declares a dependency on one of their JDBC drivers (DRIVER_GROUPS), managed or not, in any
#     scope. Excluding one (<exclusion>) is fine;
#   - a tracked file names one of their driver classes (DRIVER_CLASSES), as the setup wizard's database list did.
# CE's isOracle() and isSQLServer() code paths and upstream's .oracle, .mssql and .mariadb SQL variants stay, and name
# none. MySQL's driver, which upstream's POM declares, is left alone (owner, 2026-11-01).
# ALLOWED holds the exact lines that name one and offer nothing, each with its reason.
#
# Checks every file git tracks, except docs/ and Markdown files, which are prose; site/, the docs site; tests and their
# fixtures (src/test/ in any module, docker/tests/, docker/tools/test/ and .github/scripts/tests/), which never ship; logicaldoc-gui/, the Classic
# Interface and its setup wizard, which compile but go into no WAR (its removal spec,
# docs/superpowers/specs/2026-12-11-classic-interface-removal-design.md section 6.5; docker/tools' WarGoneServicesTest
# proves it doesn't ship), and whose files are upstream's, the wizard's database list included; and this checker.
# Binary files (with a NUL byte) are skipped.
#
# Usage: check-database-drivers.py [repo root]
# Exit status: 0 when nothing ships or offers Oracle, SQL Server or MariaDB, 1 otherwise.

import pathlib
import re
import subprocess
import sys
import xml.parsers.expat

DRIVER_GROUPS = {
    "com.microsoft.sqlserver": "SQL Server",
    "net.sourceforge.jtds": "SQL Server",
    "com.oracle.jdbc": "Oracle",
    "com.oracle.database.jdbc": "Oracle",
    "org.mariadb.jdbc": "MariaDB",
}

DRIVER_CLASSES = re.compile(r"\b(com\.microsoft\.sqlserver\.jdbc\.SQLServerDriver|net\.sourceforge\.jtds\.jdbc\.Driver"
                            r"|oracle\.jdbc\.(?:driver\.)?OracleDriver|org\.mariadb\.jdbc\.Driver)\b")

# (file, the line without the spaces around it): the reason
ALLOWED = {
    ("logicaldoc-webapp/src/main/resources/context.properties",
     "ai.vectorstore.ExtendedMariaDBVectorStore.driver = org.mariadb.jdbc.Driver"):
        "a default of upstream's paid AI plugin, whose code isn't in this repository, so nothing reads it",
}

SKIPPED_PREFIXES = ("docs/", "site/", ".github/scripts/tests/", "docker/tests/", "docker/tools/test/",
                    "logicaldoc-gui/")
SKIPPED_FILES = {".github/scripts/check-database-drivers.py"}

DEPENDENCY_FIX = ("is {database}'s JDBC driver, and Healdan runs on PostgreSQL only. Drop the dependency.")
CLASS_FIX = ("names {database}'s JDBC driver, and Healdan runs on PostgreSQL only. Remove it.")


def tracked_files(root):
    listing = subprocess.run(["git", "ls-files", "-z"], cwd=root, check=True, capture_output=True).stdout
    return sorted(name.decode("utf-8", errors="replace") for name in listing.split(b"\0") if name)


def skipped(name):
    return (name.startswith(SKIPPED_PREFIXES) or name in SKIPPED_FILES or name.endswith(".md")
            or "/src/test/" in f"/{name}")


def dependencies(path):
    """(line, groupId, artifactId) for each <dependency> in the POM. Raises xml.parsers.expat.ExpatError on a malformed
    file."""
    parser = xml.parsers.expat.ParserCreate()
    stack, found, text = [], [], []
    current = None

    def start(name, _attributes):
        nonlocal current
        if name == "dependency":
            current = {"line": parser.CurrentLineNumber, "groupId": None, "artifactId": None}
        stack.append(name)
        text.clear()

    def end(name):
        nonlocal current
        stack.pop()
        if current is not None:
            if name in ("groupId", "artifactId") and stack and stack[-1] == "dependency":
                current[name] = "".join(text).strip()
            elif name == "dependency":
                found.append((current["line"], current["groupId"], current["artifactId"]))
                current = None
        text.clear()

    parser.StartElementHandler = start
    parser.EndElementHandler = end
    parser.CharacterDataHandler = text.append
    parser.Parse(path.read_bytes(), True)
    return found


def database_of(driver_class):
    if "mariadb" in driver_class:
        return "MariaDB"
    return "SQL Server" if "sqlserver" in driver_class or "jtds" in driver_class else "Oracle"


def find_problems(root):
    root = pathlib.Path(root)
    problems = []
    for name in tracked_files(root):
        if skipped(name):
            continue
        path = root / name
        if not path.is_file():
            continue
        if name == "pom.xml" or name.endswith("/pom.xml"):
            try:
                for line, group, artifact in dependencies(path):
                    if group in DRIVER_GROUPS:
                        problems.append(f"{name}:{line}: dependency {group}:{artifact} "
                                        + DEPENDENCY_FIX.format(database=DRIVER_GROUPS[group]))
            except xml.parsers.expat.ExpatError as error:
                problems.append(f"{name}: can't be parsed: {error}")
                continue
        data = path.read_bytes()
        text = data.decode("iso-8859-1")
        if b"\0" in data or not DRIVER_CLASSES.search(text):
            continue
        for number, line in enumerate(text.splitlines(), start=1):
            match = DRIVER_CLASSES.search(line)
            if match and (name, line.strip()) not in ALLOWED:
                problems.append(f"{name}:{number}: " + CLASS_FIX.format(database=database_of(match.group(1))))
    return problems


def main(argv):
    root = pathlib.Path(argv[0]) if argv else pathlib.Path(__file__).resolve().parents[2]
    problems = find_problems(root)
    for problem in problems:
        print(problem)
    return 1 if problems else 0


if __name__ == "__main__":
    sys.exit(main(sys.argv[1:]))
