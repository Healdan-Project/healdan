---
name: upstream-sync
description: Use when syncing Healdan with upstream LogicalDOC (merging upstream/master into a sync branch), or when a sync PR's CI fails. Covers the merge fixes each source check asks for, LogicalDOC schema changes and the SQL existing databases need, module version bumps, missing Maven artifacts, and when to hold a sync for the owner.
---

# Upstream Sync

The root `CLAUDE.md` has the rules (merge, never squash; sync PRs carry no feature work; the checks' prohibitions). This skill has the steps. Read `docs/reference/upstream-edits.md` before a sync too.

## Schema Changes

- Existing databases never get LogicalDOC's schema changes (see `docker/CLAUDE.md`). When a sync changes LogicalDOC's tables, in a `logicaldoc-*` module's `sql/` scripts or in the columns an entity maps, add the SQL an existing PostgreSQL database needs, with a check, to the Install manual's Changes to LogicalDOC's Tables (`site/content/install/upgrading.md`) in the sync PR, a merge fix like the icons. Write it as that section says, fed to `psql` as the app's role in a heredoc inside the section (`docker compose exec -T db sh -c 'psql -U "$HEALDAN_DB_USER" -d "$HEALDAN_DB_NAME"' <<'SQL'` … `SQL`), the shape `docker/tests/test-init.sh`'s section 3c finds and runs; it lists none yet. While the move from MariaDB exists, a sync that adds, drops or renames a table or a column in LogicalDOC's scripts also fails CI's Move test: hold it and ask the owner (see the database bullet below).

## Module Versions

- The build leaves `logicaldoc-webservice`, `logicaldoc-webservicedoc`, `logicaldoc-webdav`, `logicaldoc-cmis`, `logicaldoc-android` and `logicaldoc-ios` out (Healdan-Project/healdan#385; `logicaldoc-webservicesamples` and `logicaldoc-webserviceclient` were out already). Take a sync's changes to those folders as they come: nothing compiles or tests them (`healdan-web`'s `ClassicAddressesTest` reads only the root POM's modules), so they need no merge fix, and a conflict there is resolved without a test to pass. The source checks still read them. If a sync puts one back in the root POM's `<modules>`, `logicaldoc-webapp/pom.xml`'s `artifactItem`s or `web.xml`, take it out again: the image's build fails on it (`WarGoneServicesTest`, `PluginInstallTest`, `DbInitPlanTest`). No script in the WAR makes `ld_webservicecall` now, so the start-up tool doesn't check it, but `logicaldoc-webapp`'s `SystemServiceImpl.searchApiCalls` still reads it on a database that has one (the Classic Interface's API Calls report): a sync that changes that query's columns, or the table's in `logicaldoc-webservice`'s SQL script, needs SQL for existing databases or a guard in the report. Keep the `// Healdan:` check there, which lists nothing where the table is absent.
- Healdan's own modules (`healdan-*`) follow upstream's version: their POM parent and `plugin.xml` version match the root POM's. A module left behind makes Maven look for stock LogicalDOC jars, which the build no longer fetches: it fails with `Non-resolvable parent POM … Could not find artifact com.logicaldoc:logicaldoc:pom:<old version>`. Bump the module instead.
  - When a clean sync merge brings a LogicalDOC release bump, `.github/scripts/upstream-sync.sh` adds a "Follow upstream to <version>" commit. After a conflicted merge it doesn't, so whoever resolves the conflicts bumps them too.

## When CI Fails Fast

- Upstream sometimes ships POMs that fail Maven validation (for example, a duplicate dependency). If CI fails within a minute, check POM errors, the icon check, the doc-links check, the hosts check, the Maven repository check, the database driver check and the web licence check (next bullets) first.

## Merge Fixes for the Source Checks

- Font Awesome (`check-fontawesome-icons.py`): when it flags lines an upstream sync brought in, swap them for Free icons in the sync PR itself. That's a merge fix, not feature work.
- LogicalDOC doc links (`check-logicaldoc-doc-links.py`): when a sync brings one in, point it at docs.healdan.com in the sync PR, a merge fix like the icons.
- LogicalDOC hosts (`check-logicaldoc-hosts.py`): when a sync brings one in, remove the call in the sync PR, a merge fix like the icons.
- Database drivers (`check-database-drivers.py`): when a sync brings one in, take it out in the sync PR, a merge fix like the icons.
- The Classic Interface's addresses (`healdan-web`'s `ClassicAddressesTest`, in `build`): a sync that adds a servlet, a JSP, a plugin's `addServlet` mapping, an `@ServerEndpoint` or a forwarding rule in `urlrewrite.xml` fails it until the address is classified in `ClassicAddresses`, closed, redirected or open, by §10.3's last paragraph of `docs/superpowers/specs/2026-12-06-user-app-gaps-design.md`, and named in that spec's tables: a merge fix like the icons. A sync that changes `prev/index.jsp` so that a ticket it doesn't know falls back to the person's own session must be held and the owner asked, as the gate lets that page through for anyone with a `ticketId`.

## Maven Repositories and Artifacts

- `docker/maven-settings.xml` mirrors unused upstream repository ids, including Eclipse, Google, MuleSoft, `java.net` and `sourceforge`, to Central. Eclipse's long HTTP retries delayed a cold build in #302. When a sync adds a repository, check where a cold build gets its artifacts and handle the repository in the sync PR. See the Developer Guide's Checking Repository Changes.
- When a sync bumps one of those artifacts or brings a new one, the build fails with `Could not find artifact … in healdan`. In the sync PR, as a merge fix, check its licence allows hosting it, run `python3 import-artifact.py <group>:<artifact>:<version> --project … --licence …` in a checkout of `Healdan-Project/maven`, push, and re-run CI once `python3 import-artifact.py --verify https://maven.healdan.com/` passes. One whose licence doesn't allow hosting is dropped instead, as JAI was. A missing `com.logicaldoc:*` artifact is never imported: it means a module or version was left behind, so bump it. When the old GWT UI retires, its GWT libraries leave the build too (§3.1 of `docs/superpowers/specs/2026-10-29-healdan-maven-repository-design.md`).

## The Move from MariaDB

- An install made on MariaDB moves its data across once with `move-from-mariadb`, a command in the image (`docker/tools/src/MoveFromMariaDb.java` and the `Move*` classes beside it; see `docker/CLAUDE.md`), from a source at `mariadb-final`, a tag made as the switch merges (the plan's Task 23), on the commit of `master` it merges onto, the last that runs on MariaDB, as the Install manual's Moving from MariaDB to PostgreSQL (`site/content/install/moving-from-mariadb.md`) gives it. MariaDB's driver stays in the WAR for it. Both stay until the owner says otherwise, about a month after the owner's server has moved (PostgreSQL spec §9.7); the removal (the plan's Task 26) deletes the command, `compose.move.yaml`, `test-move.sh` and its fixture, drops MariaDB's driver from the WAR (an upstream POM edit) and adds it to `check-database-drivers.py`.
- Until then, an upstream sync that adds, drops or renames a table or a column in CE's scripts breaks the move or its test: the move makes CE's tables with the current scripts and refuses a table or column its MariaDB source lacks (`MovePlan`), and the test's check of the report fails on one only the source has, so the Move test, a step of the required `Test (amd64)`, fails and the sync can't merge as it is. Hold such a sync and ask the owner (the plan's Open Points for the Owner Before the Merge). Healdan's own migrations aren't affected: the move takes Healdan's tables to version 13 (`TARGET_VERSION`), the one that pairs with its version-12 source, and no further, and the app's first start applies any later one to the moved rows, as on any upgrade.
