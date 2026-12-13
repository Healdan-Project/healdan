---
title: Building from Source
weight: 1
---

Healdan is a Maven project. To run it, you don't need any of this: the [Docker stack](../../install/quick-start/)
builds it for you. This page is for working on the code.

## What You Need

- **JDK 25.** It's the JDK the `Dockerfile`'s `MAVEN_IMAGE` and `TOMCAT_IMAGE` name. CI's `build` check reads it
  from there, and fails if the two differ.
- **Maven 3.9 or newer.**
- **Healdan's Maven settings.** The build uses Maven Central, Healdan's copies of LogicalDOC's artifacts, and
  Terracotta's statistics library and its parent POM. (Healdan's copies include Alfresco's Jakarta build of
  OpenCMIS, which only `logicaldoc-cmis` uses, a module the build leaves out.)
  `docker/maven-settings.xml` sends unused repositories from upstream's POMs to Central. CI and the Docker build
  copy it to `~/.m2/settings.xml`. For local builds, copy it there or pass `-s docker/maven-settings.xml` from
  the repository root.
- **`~/logicaldoc-dev.properties`.** Spring-based tests fail in `setUp` without it. An empty file works.
- **Docker, for the test database.** The tests in Healdan's modules run on a PostgreSQL server, which
  `docker/tests/test-db.sh start` runs in a container (see [The Test Database](../tests/#the-test-database)).
  LogicalDOC's own modules' tests don't need it.
- **On x86-64, a processor with AVX2** (the x86-64-v3 level). `healdan-web`'s build runs Vite, whose bundler,
  Rolldown, ships a native program that stops with `Illegal instruction` (exit code 132) without it.
  `-Dhealdan.web.skip=true` skips that build, and a 64-bit Arm machine needs nothing more.

## Commands

```bash
mvn -B -ntp -DskipTests install                            # the whole build, which the Docker image runs in three parts
mvn -B -ntp -pl logicaldoc-webapp -am -DskipTests package  # the deployable WAR, in logicaldoc-webapp/target/
docker/tests/test-db.sh start                              # the PostgreSQL Healdan's tests run on (see Tests)
mvn -pl healdan-core test                                  # healdan-core's tests
mvn -pl healdan-core test -Dtest=FilingRulesTest           # one test class
mvn -pl logicaldoc-core test -Dtest='DocumentManagerTest#testCopyToFolder'  # one test method
mvn -pl healdan-core -DskipTests install                   # healdan-core, with the test-jar healdan-api's tests use
mvn -pl healdan-api test                                   # the API's tests
mvn -pl healdan-storage test                               # the storage module's tests
mvn -pl healdan-web test -Dhealdan.web.skip=true           # the web module's servlet tests, without the Node build
docker/tests/test-db.sh stop                               # removes it, with what a killed run left
```

A module's tests run against the installed jars of the modules it uses, so install those first.

- **`healdan-api`'s, `healdan-storage`'s and `healdan-web`'s tests need `healdan-core` installed,** including its
  test-jar: they reuse `healdan-core`'s base test case and fixtures. Install it again after changing `healdan-core`.
- **`-DskipTests` and `-Dmaven.test.skip=true` differ here.** `-DskipTests` compiles the tests without running them,
  so it still builds and installs `healdan-core`'s test-jar. `-Dmaven.test.skip=true` doesn't compile them, so
  there's no test-jar. Their `with-tests` profiles then leave the test-jar out, and the build still works, but
  `healdan-api`'s, `healdan-storage`'s and `healdan-web`'s tests can't run until `healdan-core` is installed with
  `-DskipTests`.

## Checking Repository Changes

When changing where Maven gets its dependencies, run a build with a fresh local repository. Use a current
Maven 3.9 release with `-itr`, the option CI and the Docker build use to ignore repositories declared by
transitive dependencies. Leave transfer logging on so you can see both the repositories Maven tries and the
ones that serve files.

```bash
healdan_maven_cache=$(mktemp -d)
mvn -B -itr -s docker/maven-settings.xml -Dmaven.repo.local="$healdan_maven_cache" -DskipTests install
```

## LogicalDOC's GUI Module

`logicaldoc-gui` is LogicalDOC's GWT web client, which Healdan doesn't ship. It stays in the build, so that merges
from upstream don't conflict, and its Java compiles, but no build runs its GWT compile or its package step: the root
POM sets `gwt.skipCompilation`, and the module's own POM `maven.antrun.skip`, so no command needs a flag for it.
Nothing of it reaches the WAR, which the image's build checks (`docker/tools`' `WarGoneServicesTest`), and Healdan's
modules don't use it. See
[The Classic Interface, Removed](../how-healdan-extends-logicaldoc/#the-classic-interface-removed).

After changing `logicaldoc-core` or `logicaldoc-webapp`, re-install that module before running `healdan-core`'s,
`healdan-api`'s, `healdan-storage`'s or `healdan-web`'s tests:

```bash
mvn -pl logicaldoc-core -DskipTests install
```

## The Web Apps

The User app is the web page at `/app/`, the Admin app, for administrators, is at `/admin/`, Healdan's sign-in page
is at `/signin/`, and the helper's pages, which the Healdan Helper opens in a window of its own, are at `/helper/`.
Their source is one
npm workspace in `healdan-web/web`, and the `healdan-web` module builds it with Maven, so a full build needs no Node
of your own: `frontend-maven-plugin` downloads the Node version that `healdan-web/web/.nvmrc` names (the same one
`healdan-web/pom.xml` names, which `scripts/workspace.test.mjs` checks) into `healdan-web/target/`, runs
`npm ci --ignore-scripts` and `npm run build`, and copies `apps/user/dist/`, `apps/admin/dist/`, `apps/signin/dist/`
and `apps/helper/dist/` into the module's jar, under `healdan/app/user/`, `healdan/app/admin/`, `healdan/app/signin/`
and `healdan/app/helper/`.

- **`-Dhealdan.web.skip=true`** skips all of that. The jar then holds none of the four, and `/app/` and `/signin/`
  answer `503`, as `/admin/` does an administrator and `/helper/` a session the helper handed over. Use it when you aren't working on the apps, as CI's `build` check does.
- **The Docker image's build** runs Maven through `docker/maven-build.sh`, which builds the apps beside the other
  modules, not after them: a Maven of their own runs `healdan-web`'s three `frontend-maven-plugin`
  executions, by their ids in `healdan-web/pom.xml` (`install-node-and-npm`, `npm-ci` and `npm-run-build`), while a
  second installs every module but `healdan-web` and `logicaldoc-webapp`, then a third builds those two with
  `-Dhealdan.web.skip=true`, the jar taking the apps the first built. On a 12-core Mac in December 2026 the image's
  Maven step took about a minute when only the source had changed and the Mac was quiet (the apps' build, about 27
  seconds, beside the rest, about 43), and about two minutes when the build stage ran afresh on the Mac while it was
  busy; the script's comments have the figures. The script first checks the POM has exactly those three executions,
  so one added or renamed there fails the image's build.
- **`npm ci --ignore-scripts`** installs the packages exactly as the lockfile records them, and runs none of their
  install scripts. The build tools' binaries come from platform packages, so nothing needs a script. The
  workspace's `.npmrc` sets `ignore-scripts` and `save-exact`, so your own `npm install` runs none either and pins
  the exact version of a package it adds.
- **The packages' licences** are checked by `.github/scripts/check-web-licences.py`, and the build writes the
  notices for the ones the apps ship into `apps/user/dist/notices.txt`. It fails on a shipped package with no
  licence file, and on an entry in `scripts/notices.mjs`' `DECLARED_ONLY`, the few reviewed packages that declare
  their licence without a file, that no longer needs to be there.

To work on the apps themselves, use Node from `.nvmrc` and run, in `healdan-web/web`:

```bash
npm ci --ignore-scripts   # install the packages
npm run generate          # the APIs' types, from healdan-api's openapi.yaml and openapi-admin.yaml
npm run typecheck         # tsc over the packages, then over each app on its own
npm run lint              # ESLint
npm test                  # Vitest, and Node's runner for the build's scripts
npm run build             # generate, typecheck, then Vite's production builds into each app's dist/: user, admin, signin and helper
```

## The Desktop Clients

The desktop clients are under `clients/`, and build separately from Maven. [Desktop Clients](../desktop-clients/)
describes how they work.

- **The helper's core** is a .NET project in `clients/helper/Healdan.Helper.Core`, with its tests in
  `clients/helper/Healdan.Helper.Core.Tests`. The app's own tests, which need Avalonia, are in
  `clients/helper/Healdan.Helper.Tests`, and run only on macOS. You need the .NET 10 SDK;
  `clients/helper/global.json` pins the version, and `clients/helper/nuget.config` restores packages from nuget.org
  only.
- **The LibreOffice extension** is Python, in `clients/libreoffice`. Its tests are Python's `unittest`, in
  `clients/libreoffice/tests`. You need Python 3 and nothing else: the tests use the standard library only.
  `build.sh` packages the extension as `clients/libreoffice/healdan.oxt`, which the tests also build and check.
  The same sources give the same bytes; `SOURCE_DATE_EPOCH`, when set, is the time every entry carries.
- **The Office add-in** is plain JavaScript, in `clients/office`. Its logic is one file with no Office and no page in it,
  `clients/office/web/healdan.js`, and its tests are Node's built-in runner, in `clients/office/test`. You need Node 22
  or later and nothing else: there is no `package.json` and nothing to install. Keep the pattern quoted, as Node 21 and
  later read `--test`'s arguments as file patterns, and a folder fails.

```bash
dotnet test clients/helper/Healdan.Helper.sln                                  # the helper's tests
dotnet test clients/helper/Healdan.Helper.sln --filter "Category=MacKeychain"  # the real macOS keychain, on a Mac
HEALDAN_MAC_OFFICE=1 dotnet test clients/helper/Healdan.Helper.sln --filter "Category=MacOffice"  # the real Word, Excel and PowerPoint, on a Mac with Office
dotnet test clients/helper/Healdan.Helper.sln --filter "Category=Stack"        # needs HEALDAN_STACK_URL
python3 -m unittest discover -s clients/libreoffice/tests -v                   # the extension's tests
node --test 'clients/office/test/*.test.js'                                  # the add-in's tests
clients/libreoffice/build.sh                                                   # the extension's healdan.oxt
clients/helper/packaging/mac/package.sh 1.2.3                                  # the macOS app and disk image, on a Mac
clients/helper/packaging/linux/package.sh 1.2.3 amd64                          # the Ubuntu .deb (or arm64), on Ubuntu 26.04
```

`package.sh` signs only with `SIGN_IDENTITY` set (see
[Releasing the macOS Helper](../continuous-integration/#releasing-the-macos-helper)). Without it, the app gets only
an ad-hoc signature, without the hardened runtime, which runs on the Mac that built it and which Gatekeeper refuses
on any other. The hardened runtime would refuse the app's own libraries, as an ad-hoc signature has no team for its
library validation to match. A `SIGN_IDENTITY` that isn't in the keychains stops it.

The Linux `package.sh` needs no signing. It writes `clients/helper/packaging/linux/out/Healdan-Helper-1.2.3-amd64.deb`,
which installs on Ubuntu 26.04 with `sudo apt install ./` and the file's name (see
[Desktop Clients](../desktop-clients/#the-package)).

Tests marked `Stack` run against a live Healdan and skip without `HEALDAN_STACK_URL`, the stack's base URL, such as
`http://localhost:8080`. Start a throwaway stack with the smoke fixture overlay first (see
[Tests](../tests/)). Tests marked `MacKeychain` touch your real keychain, so they run only when you ask for them.
Tests marked `MacOffice` open Word, Excel and PowerPoint on your screen, and the apps ask for Automation and Grant File
Access the first time, so they run by hand on a Mac with Office, and are skipped unless `HEALDAN_MAC_OFFICE=1` is set.
When Grant File Access asks, go up one level from the folder it opens in and grant `healdan-office-tests`, which
holds every test's folder, so the app doesn't ask again.
The one that only compiles the AppleScript (`EveryScriptCompiles`) starts nothing and needs no variable.

## Running the WAR Outside Docker

The [Docker stack](../../install/quick-start/) is the only install Healdan supports, and the only one its manuals
describe. The WAR also runs in a Tomcat of your own, against a PostgreSQL 18 database made as
[A PostgreSQL of Your Own](../../install/what-runs/#a-postgresql-of-your-own) gives it, but it then gets none of the
start-up tool's work (see [The Start-Up Tool](../how-healdan-extends-logicaldoc/#the-start-up-tool)):

- the checks of the server and the database: PostgreSQL 18 or later, a UTF-8 database, a role that can create tables
  in its schema, and the warning for a collation that doesn't sort by code point;
- the guard that stops an install from starting empty beside its own files, or on a move from MariaDB that didn't
  finish;
- the settings it owns in `context.properties` on every start: `jdbc.driver`, `jdbc.dbms`, `hibernate.dialect`, and
  `store`, without which Healdan's storage is off;
- the 50-second `lock_timeout` it gives the app's role in its database, without which a lock cycle can wait for good;
- `?logServerErrorDetail=false` on the JDBC URL, without which a failed statement's exception quotes the row's values
  into Healdan's log.

Set the last two by hand. The lock timeout, once, as the app's role or as a superuser, naming your role and
database:

```sql
alter role logicaldoc in database logicaldoc set lock_timeout = '50s';
```

It takes effect on the role's next connection, so restart Tomcat after it. The URL parameter goes at the end of
`jdbc.url` in `context.properties`:

```properties
jdbc.url=jdbc:postgresql://localhost:5432/logicaldoc?logServerErrorDetail=false
```

## Good to Know

- `logicaldoc-parent` is a module of the build, and the root POM inherits from it, so dependency and plugin
  versions live there. Its `source.level` sets the Java language level.
- `logicaldoc-webservicesamples` and `logicaldoc-webserviceclient` aren't part of the build. Nor are
  `logicaldoc-webservice`, `logicaldoc-webservicedoc`, `logicaldoc-webdav`, `logicaldoc-cmis`, `logicaldoc-android`
  and `logicaldoc-ios`: Healdan has no WebDAV, CMIS or LogicalDOC web services, and their folders stay only so that
  merges from upstream don't conflict (see
  [WebDAV, CMIS and the Web Services, Removed](../how-healdan-extends-logicaldoc/#webdav-cmis-and-the-web-services-removed)).
  Nor is `logicaldoc-dropbox`, whose menu Healdan hides (see
  [Dropbox, Removed](../how-healdan-extends-logicaldoc/#dropbox-removed)).
