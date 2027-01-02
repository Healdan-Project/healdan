---
title: Tests
weight: 3
---

## Java Tests

The tests use JUnit 4. [Building from Source](../building-from-source/) has the commands.

- **The base class** is `com.logicaldoc.util.junit.AbstractTestCase`. It builds a Spring context from the module's
  test `context.xml` and `context.properties`. For LogicalDOC's own modules that context has an in-memory HSQLDB,
  loaded from `getDatabaseScripts()`: for `logicaldoc-core` that's `sql/logicaldoc-core.sql` plus the test
  `data.sql`.
- **Each module has its own base class,** such as `AbstractCoreTestCase` or `AbstractWebappTestCase`. Extend the closest one.
- **Healdan's tests run on PostgreSQL,** a database for each test (see [The Test Database](#the-test-database)).
  `healdan-core`'s `AbstractHealdanTestCase` makes the test's database before the Spring context starts, and drops it
  when the test ends. It hands `AbstractTestCase` no scripts, so its HSQLDB steps do nothing, and loads LogicalDOC's
  schema and test data itself, from `databaseScripts()`, which a subclass overrides in place of
  `getDatabaseScripts()`. Then it empties the store (`store.1.dir`) and runs Healdan's migrations and setup steps.
  Ids restart with each test's database, while the store under `target/` stays, so a file an earlier test left would
  be taken for one of this test's documents.
- **The test's configuration** is its `context.properties`, which the base class writes again as
  `pg-context.properties`, with the test's database in `jdbc.url` and the server's user and password. A subclass
  names another file to start from with `baseConfigResource()`. LogicalDOC writes a changed setting back to its
  file, and a later test in the run reads it, so the next test starts from the `pg-` copy, unless the build has
  copied an edited `context.properties` in since.
- **Booleans first.** Once the context has started, and before it loads the schema, the base class checks that
  Hibernate binds Java booleans as integers (see
  [PostgreSQL](../how-healdan-extends-logicaldoc/#postgresql)), and fails naming
  `healdan-core`'s `hibernate.properties` if it doesn't. Without the setting, every test would fail in its first
  setup step, with an error that doesn't name the cause.
- **Plugin manifests.** Some tests load them from fixture jars in `src/test/resources` through
  `getPluginArchives()`. Those jars are kept by hand; they aren't built from source.
- Tests write their stores, indexes and temporary files under `target/`.
- **The sign-in throttle is on in every `healdan-core` and `healdan-api` test,** as on a real install. A test that
  gets one user's password wrong five times blocks that user for the rest of the test, unless the test then gives
  that user a new password, or creates the account after the failures: either clears its username's count.
- **The demo firm's test.** `DemoFixtureSeedTest` also runs the real manifest and files in `docker/demo/` on the
  test database, which takes about two and a half minutes. A step its user can't do, or a file the manifest names
  that's missing, fails the build. See [A Demo Firm for Screenshots](../development-stack/#a-demo-firm-for-screenshots).

### The Test Database

The tests in Healdan's modules need a PostgreSQL 18 server. `docker/tests/test-db.sh` runs one in Docker:

```bash
docker/tests/test-db.sh start   # postgres:18 as the container healdan-test-db, on 127.0.0.1:5432
docker/tests/test-db.sh stop    # removes the container
```

- **`start`** runs the container on the Docker network `healdan-test`, which it makes if it's missing, and publishes
  the server on `127.0.0.1` only, at port 5432, or the port `HEALDAN_TEST_DB_PORT` names. It waits until the server
  answers, then prints how to reach it from this machine and from a container. Run again while the server is up, it
  says so and leaves it running.
- **Its data is on a tmpfs,** and the server runs without `fsync`, `synchronous_commit` and `full_page_writes`, with
  300 connections, as nothing on it has to outlast the container. A run that was killed leaves its databases behind;
  `stop` clears them with the rest. It removes the server for every run using it, so don't stop it while another
  run's tests may still be going.
- **Its password is hashed with one SCRAM iteration,** where PostgreSQL's default is 4,096 (`-c scram_iterations=1`
  to `initdb`, which hashes it). Each test opens about 40 connections, most of them LogicalDOC's, which reads each
  setting of its context on a connection of its own, and the hashing was most of what a connection cost. The
  password is checked as before. A server started before `start` passed the setting keeps its old hash, as `start`
  leaves a running server as it is: `stop` and `start` it.
- **Each test has a database of its own** (`TestDatabase`, in `healdan-core`'s test-jar), in UTF-8 with PostgreSQL's
  built-in `C.UTF-8` locale, the encoding and locale Healdan uses on PostgreSQL, whatever the server's own default.
  So the tests sort and compare text as Healdan does there. Each name carries a number unique to the JVM that made
  it, so `healdan-core`'s, `healdan-api`'s, `healdan-storage`'s and `healdan-web`'s tests can
  run at once against one server.
- **It's a copy of a template.** The first test in a JVM to need a given list of scripts makes the template: an
  empty database from `template0`, LogicalDOC's scripts loaded into it, then Healdan's migrations. Every test's
  database is a copy of it (`create database … template`), which takes about 20 ms where loading the scripts and
  migrating took about 130. The JVM drops its templates as it ends; one that was killed leaves them for `stop`.
  - **A row the scripts or the migrations insert carries the template's time,** not the test's.
  - **The setup steps still run in every test,** in the test's own context, so a test sees what they made as it
    did before.
- **The template's tables are parked,** in a schema of their own, `healdan_parked`, which no unqualified name
  reaches, beside an empty `public`. LogicalDOC's context has to start with none of its tables in sight, as it did
  when every test began on an empty database: Healdan then finds no LogicalDOC schema as it starts, so it runs no
  setup step before the base class has emptied the store, and starts no worker. Once the context is up, the base
  class drops the empty `public` and renames the parked schema to it (`TestDatabase.unpark`), which fails if
  anything was made in `public` meanwhile. `TestDatabaseTest` pins both.
- **Three environment variables** say where the server is, and their defaults reach the one `start` runs:

  | Variable | Default | What it is |
  |---|---|---|
  | `HEALDAN_TEST_DB_URL` | `jdbc:postgresql://localhost:5432/` | the server's JDBC address, without a database |
  | `HEALDAN_TEST_DB_USER` | `healdan` | a user who can create databases |
  | `HEALDAN_TEST_DB_PASSWORD` | `healdan-test` | its password |

  With `HEALDAN_TEST_DB_PORT` set, set `HEALDAN_TEST_DB_URL` to the address `start` prints. The user of the server
  `start` runs is a superuser, which `VetoAtomicityTest` needs: it keeps one context and one database for its whole
  class, and its restores turn foreign keys off with `session_replication_role`.
- **Maven in a container** reaches the server on the `healdan-test` network: start the container with
  `--network healdan-test` and set `HEALDAN_TEST_DB_URL=jdbc:postgresql://healdan-test-db:5432/`, as `start`
  prints.
- **On a Linux host,** a connection to the published port goes through Docker's proxy, which about doubles each
  statement's round trip. CI's jobs give the tests the container's own address for that reason (see
  [Continuous Integration](../continuous-integration/)). Maven in a container on the `healdan-test` network
  doesn't go through the proxy either.
- **Without a server,** each test fails as it starts, with `Healdan's tests need a PostgreSQL. Start one with:
  docker/tests/test-db.sh start`.
- **The driver.** PostgreSQL's JDBC driver, pgjdbc, is a test dependency of `healdan-core`, `healdan-api`,
  `healdan-storage` and `healdan-web`, at the version the WAR ships (`postgresql.version` in `logicaldoc-parent/pom.xml`). `healdan-core`'s test `context.properties` names it in
  `jdbc.driver`, which the test `context.xml` reads as `${jdbc.driver}`, with `jdbc.dbms=postgresql`, PostgreSQL's
  Hibernate dialect, and a `jdbc.url` the base class always replaces.
- **LogicalDOC's own tests run on HSQLDB,** in memory, as its base classes make it, and need no server. So do the
  upstream tests CI runs among Healdan's (`UPSTREAM_TESTS`, see [Continuous Integration](../continuous-integration/)).
  HSQLDB's jars are on Healdan's test class path too: LogicalDOC's base class names its classes, and `TestDatabase`
  loads LogicalDOC's scripts with HSQLDB's `SqlFile`, as LogicalDOC's tests do.

In CI, each test job has a PostgreSQL of its own, set up as `start` sets up the local one (see
[How `build` Runs](../continuous-integration/#how-build-runs)).

### The Fake Sign-In Provider

Provider sign-in's tests, in `healdan-core` and `healdan-api`, run against `FakeProvider`, an OpenID Connect provider
in the test itself. It's in `healdan-core`'s test-jar, so `healdan-api`'s tests use it too.

- **It's a small JDK HTTP server** on `127.0.0.1` at a random port. It serves the discovery document, its keys and a
  token endpoint, and signs its ID tokens with Nimbus. Its authorisation endpoint isn't called over HTTP: the test
  reads the address a sign-in would send the browser to, and gets back the code the provider would send.
- **Its token endpoint checks what a real one does:** the client's id and secret, sent by a method its discovery
  document lists (`client_secret_basic` unless a test lists `client_secret_post`), a code used once, the redirect
  address the code was issued for, a verifier that matches the PKCE challenge, and refresh tokens that turn over on
  each use.
- **It can misbehave on purpose:** a bad signature, the wrong issuer or audience, an expired token, a refused or
  unanswered refresh, ID tokens on a refresh that are signed differently from a sign-in's (or not at all, as
  Microsoft's documentation describes Entra ID's), a discovery document it answers with an error, refresh tokens
  longer than a device token holds, a refresh answered with a body a test gives, answers padded past the size cap
  or trickled out a byte at a time, and the like, for the checks Healdan makes.
- **Plain HTTP.** While it runs it allows providers over plain HTTP, which only the smoke stack's overlay allows
  outside the tests. `SignInTestHooks` sets that by hand, sets the TLS provider calls trust (`providerTls`, which
  `FakeProvider.trust()` calls for one over HTTPS, so they trust its certificate only), and moves the clocks that
  time pending sign-ins, the helper's codes and the re-checks. A test that uses it resets it when it ends, or the
  setting leaks into the next test class.

### The API's Tests

`healdan-api`'s tests extend `ApiTestCase`, which builds on `healdan-core`'s `AbstractHealdanTestCase`, taken from
`healdan-core`'s test-jar. So they run on the same PostgreSQL server, each test with a database of its own and
Healdan's migrations and setup steps on it.

- **They drive the real `ApiServlet`** through Spring's servlet mocks, with its filters and providers, so a test
  goes through the token check, CORS and the error mapping as a client's request does.
- **Every answer is checked against `openapi.yaml`** (`Contract`), so a test fails when the server and the file
  disagree. Only a test-only route under `/api/v1/test/` can skip it, with `ApiCall.withoutContract()`, for an answer
  no client reads, such as one to a client that went away.
- **`ListColumnContractTest`** holds the column ids of both API files equal to the server's: `BuiltInListColumn` to
  `ClassColumns.IDS`, and `ListColumn` a built-in one or a property's `p.` id.
- **`RouteCoverageTest`** fails when the file describes an operation the server doesn't have, or the server answers
  a `/v1` route the file leaves out. `OpenApiFileTest` checks that the file parses.
- **The admin API has a file of its own,** `openapi-admin.yaml` (see the [API](../api/#the-admin-apps-routes)).
  `Contract` checks every answer under `/api/v1/admin` against it instead, and `RouteCoverageTest` compares the
  routes with both files, failing on a `/v1/admin` path in `openapi.yaml` or another in `openapi-admin.yaml`. A route
  the admin file describes before the server answers it, so the Admin app can be built against it, goes in
  `RouteCoverageTest`'s `DESCRIBED_AHEAD`, which fails once the server answers it, so the list never hides a route
  that's missing. It's empty now: the server answers every route the file describes.
  `OpenApiFileTest` checks that the admin file parses, uses the web session only and refers only to itself, and that
  its copies of `Page`, `FieldError` and the `Problem` response are the first file's, but for their words, and its
  `Problem` the first file's with fewer members. It also checks that every value of a string enum, in both files, is
  a string: YAML reads a bare `off`, `on`, `yes` or `no` as a boolean, as the Dashboard's tile status `off` would be.
  And `testNoValueIsCutShortByAHash` fails on a comment after a value on its line, in either file, as YAML ends a
  plain value at ` #` and reads the rest as a comment: a description that names a doc # is quoted.
  `DocsResourceTest` checks that the served `openapi.yaml` holds no admin route and that `openapi-admin.yaml` isn't
  served.
- **`AdminFilterTest`** checks the admin API's refusals through test-only resources under `/api/v1/admin/test/`,
  which count their calls: an administrator's web session gets through, a device token is
  `403 web-session-only`, someone not in `admin` `403 admins-only` (and someone taken out of it at their next
  request), no session `401`, and a route with no `@AdminRoute` is `403 admins-only` to everyone signed in, matrix
  parameters in the address or not. It also sends every admin route the server has an administrator's device token
  and a non-administrator's web session, and checks the filter refuses both. `AdminRoutesTest` scans the API's package for resource classes, test-only ones included, and fails on a route
  under `/v1/admin` whose class has no `@AdminRoute`, that is `@Public` or that locates a sub-resource, and on the
  annotation outside `/v1/admin`.
- **`ApiPluginXmlTest`** checks that JPF accepts the module's `plugin.xml`, which it would otherwise drop without an
  error.
- Their `context.properties` is `healdan-core`'s test copy, which the build copies in. Its public address,
  `server.url`, is `http://localhost:8080`, which is where `ApiCall` sends a request unless a test names another
  with `server(...)`: the sign-in pages send a start on any other name to the public address first.
- **`OwnPasswordResourceTest`** checks the person's own Change Password (`POST /v1/me/password`): the change, the
  device tokens revoked and the other sessions closed while the page that changed it stays signed in, each refusal,
  and a wrong current password counted by the sign-in throttle, so that after five in a row even the right password
  is `429`, here and at sign-in. The throttle is on in every test (the `throttle-signin` seed), so a test that needs
  more wrong passwords than that makes its own account.
- **`AddinResourceTest`** checks the Office add-in's pages and manifest: the files served, the Content Security Policy,
  and a manifest that names the server's own address. `/api/addin/` isn't JSON API, so `Contract` and
  `RouteCoverageTest` leave it out, as they do `/docs`.

### The Trash's Tests

The Trash's tests are in `healdan-core` (`com.logicaldoc.healdan.trash`) and `healdan-api`, with the upstream edits' tests
in `UPSTREAM_TESTS` (see [Continuous Integration](../continuous-integration/)). They use `HealdanFixtures` and
`AbstractRulesTestCase`'s layout, and call the job's `runOnce` themselves, as no real start happens in a test.

- **`TrashStoreTest`** checks the record's DAO: items, members, their states and the Trash's lists, and that an item of
  thousands of members changes state or moves in a few statements. It counts them on a data source of its own.
- **`TrashRecordingTest`** deletes a document and a folder by each route, LogicalDOC's DAO, a merge's emptied source
  and `FolderTool`'s, and checks that each makes one item with the right
  members, that a matter's own folder's item names its matter, that a folder delete leaves a colleague's deleted document
  where it was, and that a delete whose item can't be written is refused.
- **`TrashRulesTest`** checks the rules on a whole tree: Delete or Move needed on everything inside, hidden items
  included, with no name in the refusal; a check-out or an immutable document inside; and a non-admin restoring only from
  the Trash.
- **`TrashRestoreTest` and `TrashRemovalTest`** check a restore bringing back only what that delete took, back where it
  was, a removed subfolder staying removed, the queue for indexing, and the removals of every route, a folder's
  removal taking its contents.
- **`TrashExistingSeedTest`** checks the seed that makes items of what was already deleted.
- **`TrashDestroyerTest`** checks `runOnce`: what was removed more than the days before is destroyed, documents and folders
  deepest first, with Healdan's rows and the record kept; what is within the days isn't; a matter's own folder and a Store
  stay removed; and a failure, an `Error` such as a missing class or service provider included, leaves the rest of its
  item, and only that, for the next night. It counts the queries for folders that take their security from another,
  which scan `ld_folder`, in JdbcTemplate's debug log: one an item, and a folder that starts taking its security from one
  during the run keeps it. `TrashStartupTest` starts the timer with its waits shortened, once in America/Chicago with
  the first run on a night whose clocks skip 02:47 (skipped if the JDK's time zone data has no such night ahead).
  `TrashTestHooks` is in the test-jar so that other modules' tests can fail a destroy.
- **`ReadableCountsTest`**, in `com.logicaldoc.healdan.rules`, checks `StoredRows`' counts of the folders and documents,
  deleted or not, that a person can read, which the Trash's views and a folder's contents give: publishing dates, a
  publisher, and an administrator's counts, which take in only documents still stored.
- **`FolderChangesTest` and `TrashResourceTest`** in `healdan-api` check the folder delete, move and contents, a move into
  another client's matter re-stamping its Client and Matter, the Trash's three views and who may read them, restore,
  remove and empty, each answer against `openapi.yaml`.
- **`CeFlowsTest`**, in `healdan-storage`, checks that a document the Trash destroys is held, and that a failed destroy
  strands no held file.

The upstream tests this adds to `UPSTREAM_TESTS`, one for each upstream file the Trash edits, are
`HibernateFolderDAOTest#testDeleteTreeTakesOnlyLiveRows` (the folder DAO's delete) and `#testRestore` (CE's own
restore path, left unchanged when the hook answers null), and
`DocumentManagerTest#testDestroyDocumentNamesItsOwnFile` and `#testDestroyDocumentInsideATransaction` (`destroyDocument`).
`HealdanHooksTest` was already there, and now covers the new hooks (`#testFolderRestoreTakesTheScope` the restore's
scope, and `#testFolderDeleteTreeStoppedAtAnImmutableDocumentCallsTheAfterHook` `deleteTree`'s early return).
`ResourceServiceImplTest#testMoveFolder` (WebDAV's move) and `SoapPermissionGapsTest` left the list when the build
left WebDAV and the web services out, and `HealdanTrashHooksTest` and `RpcPermissionGapsTest`, which covered the
Classic Interface's services, went when `logicaldoc-webapp` returned to upstream's.

### The Admin App's Server Tests

The administration record's, the error capture's, the job status's, the Dashboard's, and the clients', matters', folder
access's, Stores', workspaces', templates', people's and Monitoring's tests are in `healdan-core`
(`com.logicaldoc.healdan.admin` and the packages under it), `healdan-api` and `healdan-storage`. No test makes a real
start, so they call `ErrorWriter.drainOnce()` and `UsageSummary.refreshNow()` themselves, and the tests of the threads
start them; `DashboardServiceTest` calls `forget()`, which drops what the Dashboard keeps, before it reads again.

- **`AdminEventsTest`** checks the record: who, what, when and from where, the detail's fields in the order of their
  names, no address outside an admin request, the record rolled back with its change and committed with it, a failed
  `record` failing its caller, a failed `recordAfter` logging no value and leaving its caller's transaction to commit,
  a secret with no value, and text too long for its column cut to fit. `ClientServiceTest` and `MatterServiceTest`
  check that their creates and edits are recorded, and `ClientServiceTest` that a rename whose record fails is rolled
  back.
- **`ErrorCaptureTest`** runs the appender on a Log4j context of its own (`capture-log4j.xml`): errors on additive and
  non-additive loggers, one appender however often it's attached, a new one after a reload, a storm of 5,000 that
  keeps the first 1,000, counts the rest and makes nobody wait, its own package's loggers and the writer's thread left
  out, a refused sign-in left out (`testASignInRefusedIsNoFault`: an `AuthenticationException` from LogicalDOC's
  sign-in chain, while a `PersistenceException` and an error with no exception from it, and a refusal another logger
  logs, are kept), detaching, and the caps.
- **`ErrorWriterTest`** checks the writer: the queue kept while the database is down and written once it's back, an
  error refused itself left out after three tries, and its count started again when the database goes down between
  them, a database that fails every write (a timeout, a lock, a full disk, a read-only database, an exhausted pool)
  leaving nothing out, which failures count as a refusal, the prune once a day, and, at a real start, the appender on
  the JVM's own logging, for a logger nothing else in the fork uses.
- **`ErrorStoreTest`** checks the tables: one row per fault with its counts by the hour, an older error written late,
  the caps and text the database would refuse, resolving, reopening and a resolved fault seen again, the list's time
  windows, filters and paging, and the prune. `ErrorFingerprintTest` checks the fingerprint, the logger's name in it
  when the error was logged from another class, and the documents a message names, and `ErrorAreasTest` the areas.
- **`JobsTest`** checks the job status: a worker's report, start, end, result and error, the error its exception's class
  and message, capped; reporting that never throws; a first run known before it's made; Healdan's jobs first, in their
  order, then LogicalDOC's six tasks; a Healdan job that says it doesn't run here switched off; the email index `done`
  once its setting says so; a task's error, the latest its logger logged since its start, `Task.run`'s stop not a
  failure, and two tasks failing alike each with their own; overdue, never while running or switched off; Run Now
  offered for a Healdan job that runs now only while it's switched on and idle; a task's schedule, simple or cron,
  and an interval under a second answered as a second.
  `PreviewWorkerTest`, `EmailIndexWorkerTest` and `TrashStartupTest` check that their jobs report, and
  `StorageJobsTest`, in `healdan-storage`, that the storage jobs are listed after `healdan-core`'s, switched off where
  LogicalDOC's Store isn't `HealdanStorage`, and that the mover, the purge and the retests report under their names, a
  purge that fails saying why.
- **`DashboardServiceTest`** checks Needs Attention and Server Health over fakes of each source: each attention code,
  several backends and Stores, the ten tiles in order and those that need attention, a part that fails leaving the rest
  whole, a source that can't be read unchecked, a slow one still being worked out, storage backends off, the database's
  tile on PostgreSQL, Sign-In and Outgoing Email, a fault marked resolved, or unresolved again, counted at the next read
  with no `forget()` (`testAFaultMarkedResolvedIsCountedAtTheNextRead`), and so a job action or a run that ends
  otherwise than the one before (`testAJobActionOrARunThatEndsIsCountedAtTheNextRead`), and a second read coming from
  what's kept. `DashboardScreensTest` pins where the links go: each shipped screen's Admin address, the Dashboard,
  Clients, Matters, Workspace Templates, Stores, Backends, Users, Errors (the unresolved errors' link with
  `?unresolved=true`), Server Log, Audit Trail and Background Jobs, no link for the disk while storage backends are off,
  and stuck files linking to Stores, or to Backends when only files with no Store are stuck, as `DashboardServiceTest`
  does too. `CachedTest` checks what's kept: one ask per period however many read, the last answer while it's asked
  again, none older than two periods, a read still running after a period answered at once as stuck (`Cached.Stuck`) and
  given up on and read again after ten, a failure kept like an answer, `forget()`, a change it's told of read at the
  next ask, and a clock set back. `WordsTest` checks the tiles' words, and `ProviderClientTest` that `answers` fetches a
  provider's discovery document afresh and remembers a failure for 30 seconds.
- **`UsageSummaryTest`** checks the Usage: nothing before the first summary, the totals, 30 days of documents,
  storage by Store with the backends the storage port names and a port that fails, the busiest matters, each matter's
  figures, the stamps read trimmed, the people signed in, reading the summary running no query (counted on a
  `CountingDataSource`), a failed refresh keeping the last summary, stopping during a refresh logging no error, and
  the summary's own thread.
- **`IndexCountsTest`** checks the failed, the waiting and the indexed, beside shortcuts, the Trash, skipped and
  archived documents; the latest of 200 tries deciding; two events at the same moment taken in the order they were
  written; and the failed list's order, matters and paging.
- **`AdminDashboardResourceTest` and `AdminFindResourceTest`**, in `healdan-api`, check the Dashboard's route, the
  usage route, before the first summary and after a failed refresh too, the find's clients, live matters and people,
  at most five of each, wildcards and the escape character `!` taken as they are, a blank query `422`, and the
  refusals of a non-administrator and of a device token, each answer against `openapi-admin.yaml`. `ListingSqlTest`
  checks the `like` patterns the lists and searches share.
- **`AdminClientsResourceTest`** checks the clients' routes: the list's columns before and after the summary, `q` by
  a number's start and a name's part, each sort both ways with ties by number and blanks last, paging, the next
  number, a create and its record, a rename that changes only the name and records nothing when the name is the same,
  each refusal changing and recording nothing, in the check order, a create that loses a race for its number answered
  as a used one, no delete, and the refusals of a non-administrator and of a device token.
- **`AdminMattersResourceTest`** checks the matters' routes the same way: the list's columns, a matter made since the
  summary, a deleted owner and template, `q` and each filter, alone and together, each sort, paging, and 10,000
  matters paged, sorted and searched; the next number, which a matter in the Trash keeps taken; a matter's page with
  its counts of documents that failed to index and previews given up on; the create, its refusals, the permission
  rules among them, and its race; the check; the edit, with `not-editable` members and a description cleared; the
  move, into the same Store, onto a name taken in another case, and with a document checked out; and the delete, its
  Trash item and counts, a restore that brings the matter back to its Store, and its refusals. `MatterCheckTest`, in
  `healdan-core`, checks each problem code and when it's looked for, their order, that the create refuses what the
  check reports, that the check writes nothing, and that only an administrator may ask. `MatterServiceTest` checks
  that a create or edit whose record fails is rolled back, and `IndexCountsTest` and `PreviewJobsTest` the counts for
  one matter.
- **`FolderAccessServiceTest`**, in `healdan-core`, checks a workspace's folder access: rows from its own permissions
  and from the folder it follows, rows that grant nothing left out, the owner's row, exact flags saved, P1 and P2
  refused inside a matter and saved in a template, the owner's row kept on the matter's folder, the cap on `guest` and
  read-only people, groups and people that no longer exist, a person named by id or by their own group, an empty
  list, Follow Parent, what's in scope, the records, and a refused save changing and recording nothing. Its
  `testApplyToSubfoldersOpensUpARestrictedFolderBelow` pins what LogicalDOC's `applySecurityToTree` does to a
  restricted folder below, a search folder and a folder in the Trash. `AccessLevelTest` checks the levels' exact
  matches, and `AdminFolderAccessResourceTest`, in `healdan-api`, the routes, their check order and their refusals.
- **`StoreServiceTest`**, in `healdan-core`, checks New Store and who can see a Store: a Store a matter can be made in
  at once, its record, a create whose record fails leaving no folder, the create's refusals, Read given and other
  permissions kept, each row as Can See or Custom, a change of nothing neither written nor recorded, a Store that
  followed another folder's permissions getting its own, what's a Store, and the refusals, P2's among them: a group a
  matter lets in refused while it can still read the matter, a person on a matter, its owner or another, passing while
  they can read the Store, a matter that already let in more blocking no other change, and only live matters with
  their own permissions checked; and a
  Store's rename (a change of case, its own name, a name taken under the root) and restore, deleted and removed, back
  under the root with its matters, and their refusals. `AdminStoresResourceTest`, in `healdan-api`, checks the Stores'
  routes, their check order and refusals, P2's among them: the list's rows before and after the summary, with and
  without the storage port, and with its overview failing, when the list and a Store's page still answer, their storage
  parts null, and the warning names no Store; a create on another backend, and one whose switch fails after it, left on
  Original; Default, the Templates Store and the root refused a rename and a delete; a delete's one Trash item, a
  document checked out inside refusing it, and its restore from Deleted Stores; and the root's lock, with two creates of
  one name at once, in different cases, one made and the other refused (`testTwoCreatesOfOneName`), and a create, a
  rename and a restore each made to wait for the lock while the test gives their name to another Store, then refused as
  a name taken (`testTheRootsLock`). Each also checks the refusals of a non-administrator and of a device token.
- **`AdminBackendsResourceTest`**, in `healdan-api`, checks the Storage routes through `FakeStoragePort`, a storage port
  in the tests that keeps its backends, Stores and settings in memory, refuses as `StorageAdmin` does with sentences
  of its own, and keeps what each write was given, never a secret or a recovery key. The tests set `StoragePort`'s
  seam to it and put the real one back after. It checks every route `503 storage-unavailable` without the port, after
  a body that isn't the JSON expected, while the Stores' own routes answer; storage backends off; each route's answer,
  `422`s and refusals, in the check order; `409 secret-key-missing` with `sealed`, then `newKey`; Test before saving,
  which never answers `422`; a Store's backend, its count before a switch, and its stuck files; the settings' limits
  and `out-of-range`; a backend's `storesInTrash` in the list and on its own; that each request reads the backends
  once at most, the settings' `GET` and `PUT` not at all (`testEachRequestReadsTheBackendsOnceAtMost`); and that a
  recovery key is in the add's and Show's answers only, and an S3 secret in none, no record, log line or refusal of a
  request that typed one holding either (`testNoAnswerRecordOrLogHoldsASecret`, which reads every logger's lines
  through `LogCapture.root()`, in `healdan-core`'s test-jar, which collects what the root logger writes, and so every
  logger that passes its lines up to it).
- **`WorkspaceAdminTest`**, in `healdan-core`, checks a workspace's folders: what's in scope, a search folder directly
  in the Templates Store among what isn't; a matter's tree and a template's, in order, hidden folders kept and aliases
  and deleted ones left out, search folders last; New Folder at a matter's top level, deeper and in a template, taking
  its parent's permissions and the matter's stamps, and its refusals, a name a hidden folder or a search folder has
  among them; renames, a change of case and the folder's own name, and their refusals; moves, a folder narrowed to fit
  its new parent inside a matter, and the refusals (the top folders, another matter, a template into a matter, a Store,
  into itself, a name taken, a document checked out); the values a folder sets, local, inherited and the default,
  and setting them, passed down to a folder and a document, back to inheriting, and Client refused; and search folders,
  their rule's round trip, a change recording only what changed, and their refusals. Each refusal writes nothing.
  `TemplateAdminTest` checks the list's counts, an empty template following the Templates Store, a copy (its folders,
  permissions of their own and followed, values, a search folder's rule, the template it copies unchanged), the
  create's refusals, the rename, and the problems: none for a clean template, a folder wider than its parent, a folder
  that keeps following a folder above its parent, and a group that can't read a Store, the template still renamed and
  added to and New Matter refusing it. `AdminWorkspaceResourceTest` and `AdminTemplatesResourceTest`, in
  `healdan-api`, check each route's answer, its check order and refusals, the records, the deletes' Trash items and
  their restore (a matter's folder comes back; a template's, and a template's folder, are `409 place-gone`), a matter
  made from a deleted template unchanged but for its template, and the refusals of a non-administrator and of a
  device token. `testTheAdminChangesRefuseANonAdministrator` calls `FolderChanges`' five entry points for the Admin
  app, a matter's move and delete, a workspace folder's, a template's and a Store's delete, as someone who isn't an
  administrator, and finds each `403 admins-only`, with nothing changed.
- **`UserAdministrationTest`**, in `healdan-core`, checks the people: the Users list leaving out system, deleted and
  other tenants' accounts, each row's fields, Disabled winning over Blocked and a block ending after its wait, a
  provider account signing in with its provider, the filters together, each sort both ways with someone who has nothing
  to sort by last, groups compared group by group, providers by label, the spaces around a stored name ignored, and paging; a person's page with their check-outs and the matters they own; the options; New User's password
  account in Everyone, its password emailed, or shown when it can't be, a username taken in any case, a deleted or
  system account's included, every field refused at once, and a group that isn't one; an edit of contacts, language and
  time zone, a stored blank name kept, a stored email New User wouldn't take kept (`testAnEditKeepsAStoredEmailAsItIs`)
  and a provider account given no password; a system account never changed, and a non-administrator refused every change
  first; Disable revoking the device tokens and closing the sessions, and Disable, Reset Password and Sign Out
  Everywhere closing one the person opened as another account (`testTheSessionsAPersonOpenedAsAnotherAccountCloseToo`,
  `carol>bob`, bob's own session staying); the guards, each with its sentence, a change that changes nothing answered
  before them and `refusals` null for it; Reset Password signing the person out everywhere, emailing the password, and
  refused for your own account and a provider's; Sign Out Everywhere's counts, an expired token revoked but not counted;
  Clear Sign-In Block clearing the username's count alone; a person's groups replaced, Everyone kept, and a read-only
  person given no group but `guest`; and the devices, one revoked, and one's provider named by its id once the provider
  is removed. `GroupAdministrationTest` checks the groups: the list by name, each sort both ways with no description last, a mapped group's providers, a page's count
  of the folders that grant it, what isn't a group having no page, New Group and its refused fields, a 200-character
  name made and 201 refused, an older name too long to keep once deleted still editable and its delete refused, a fixed
  group's name kept and its description changed, a delete taking the members out and never storing a system account in
  the group (its `ld_usergroup` row taken out alone), a fixed group never deleted, the members by name, a member added
  and removed, Everyone's and `guest`'s guards and the `admin` group's, and a non-administrator refused every change
  first.
- **The races.** `UserAdministrationTest#testTwoAdminsCannotRemoveEachOther` and `#testTwoAdminsCannotDisableEachOther`
  disable the `admin` account in their fixture, so two administrators are the only enabled ones, then run both changes
  at once: one is made and the other refused. `#testTwoCreatesOfOneUsernameInAnyCase` and
  `GroupAdministrationTest#testTwoCreatesOfOneNameInAnyCase` make one name twice, in two cases, at once: one is made
  and the other `taken`. Two threads started together would mostly run one after the other anyway, so the tests set
  `UserAdministration.whileLocked`, a package-private hook each lock's transaction runs once it has written (and, for
  the administrators, counted them), to hold a change there until the other thread is waiting for that very lock, as
  `ThreadMXBean` names it, or has reached the hook too, as it would without the lock. With any of the locks taken out,
  all four fail every time; an earlier version that waited before the count, or for any blocked state, let the race
  pass without the lock some of the time. The tests put the hook back to `NOTHING` as they end. With the same hook,
  `#testAnAdministratorDisabledMeanwhileChangesNothing` has two administrators disable each other at once, one made
  and the other refused as its own account is disabled, then holds a Disable of an administrator while their own
  change of someone's groups waits for the lock, which is then refused, changing nothing; and
  `#testTheAppsStoresOfAPersonTakeTurns` holds a change of someone's groups while an Edit, an Enable, a Reset Password
  and a group's delete start, and finds each waited for the lock and both changes kept.
- **Temporary passwords in tests.** `SignInTestHooks.makeTemporaryPasswords(generator)`, in `healdan-core`'s test-jar,
  has `TemporaryPasswords.make` use a test's generator in place of LogicalDOC's, so a test knows the password it gets,
  until `SignInTestHooks.reset()`; `captureEmails` keeps the credentials emails rather than send them, as for
  unlinking.
- **The secret tests.** `UserAdministrationTest#testATemporaryPasswordIsInNoRecordLogOrOtherAnswer` makes three
  temporary passwords, one shown, one emailed and one reset, and finds none in a log line (the root logger and the
  people's, the temporary passwords' and the sessions' loggers at debug, through `LogCapture`), in any
  `hd_admin_event` column, in a refusal's message or in another answer's `toString()`.
  `AdminUsersResourceTest#testNoAnswerRecordOrLogHoldsATemporaryPassword` does the same through the routes, with
  LogicalDOC's own generator, as a fixed list would repeat a password between answers: each password, read from the
  answer that shows it or the email captured, is in no other answer, log line or record, raw or escaped as JSON.
- **`AdminUsersResourceTest`** and **`AdminGroupsResourceTest`**, in `healdan-api`, check every People route against
  `openapi-admin.yaml` through `PeopleFixtures`, which holds what both share (a provider and its accounts, read-only
  and system accounts, a disable or a block past the guards, emails captured, and the configuration put back): each
  answer and its fields; both lists' sorts, and `400` for any other; every `/users/{id}` and `/groups/{id}` path `404` for a system, deleted, other tenant's or
  missing account, and for a person's own, a deleted or another tenant's group, with the route's own sentence ("There's
  no person 4953.") so a missing route can't pass; `publisher`'s page at its negative id; the check order (`400`
  before `404` before `422`); `422`'s fields, `taken` in any case among them; the guards and the no-ops through the
  routes; two administrators disabling each other at once without the hook, one `200` and the other `409`, with the
  sentence for a caller whose own account was disabled, or, its session closed first, `401`; an edit keeping a stored
  email that `POST` wouldn't take; the device tokens signed out and the sessions closed; and the refusals of a
  non-administrator and of a device token on every People route. A `FieldRefusal` answered `409` rather than `422`,
  or a password logged, fails them.
- **`DocumentViewsTest`** checks the views: an older file recorded under the version that made it, entries past the
  half hour dropped, the memory held to its cap (20,001 claims), a failed write warned of (the line pinned with
  `LogCapture`) and not remembered, and a real statement failing inside the write leaving the caller's transaction to
  go on and commit; an `Error` in the write, such as a missing class, warned of and not failing the read
  (`testAnErrorInTheWriteDoesntFailTheRead`), and the virtual machine's own going on up. `PreviewResourceTest` and
  `MessageResourceTest`, in `healdan-api`, check the routes: a preview
  served records one row, with its user, document, folder, path, version, session and address, once per person and
  document in half an hour, to the nanosecond at the window's edge; a `202`, a `404 no-preview`, a `403`, a `404`, an
  unknown version, a `HEAD` and a `503` record none; the thumbnail, the properties, the versions, the document and a
  folder's list record none, and `/content` is a download; the preview is served while the history store fails; and an
  email's body, `pictures=true` and an attachment shown in place are one view of the email, while a part downloaded is
  still a download. `DocumentViewsTestHooks`, in `healdan-core`'s test-jar, stops the views' clock (`stopTime`), so
  only the test moves it (`passTime`), makes the writes fail (`failWrites`), and puts both back (`reset`).
- **`UrlCredentialsTest`** checks the cut: a user with and without a password, an email address outside a URL and an
  `@` in a path or query kept, several URLs in a line, schemes, a password with a colon and escapes, an IPv6 host, the
  last `@` ending the user part, what ends an authority, a URL right after another's host, as in a list of hosts
  joined by commas (`testAUrlRightAfterAnothersHost`), as another's authority and in another's query, a comma or a
  bracket after one, the three limits each pinned as left as it was (a password holding what ends an authority, a URL
  escaped or encoded, one cut short before its `@`: `testAUrlCutShortBeforeItsAtIsntRecognised` and its two
  neighbours), and long lines of schemes, of `@`s and of 100,000 hosts joined by commas.
- **`ErrorReviewTest`** checks resolving and reopening: who is recorded; a fault already in the state asked for
  changed and recorded nothing; no such fault; the record named by the message with its credentials cut, fitted to its
  column; a non-administrator refused first; and the change and its record one transaction, a record that can't be
  written rolling the change back. `ErrorStoreTest` adds the list's count of the errors on every page, whether a
  resolve or a reopen changed the fault, and a fault's documents, another tenant's named by nothing.
  `AdminErrorsResourceTest`, in `healdan-api`, checks the routes: the windows counted from the hours (the last hour
  leaving out an error of the same fault five hours old), the filters and paging, the `400`s, the credentials cut in
  the list, the details, the stack and the record, a fault's documents and its log, `404`s, resolve and reopen
  recorded with who and from where, and every route for administrators on the web session only.
- **`NormalEventsLogTest`** checks that signing in and out, a session that expires, the sign-in chain's set-up and the
  index's upkeep are logged as info, naming a session by the end of its id and never by the whole, that killing a
  session that already ended logs nothing and records no second sign-out, and that the server's own `log.xml` lets the
  sign-in lines through. `NormalEventsInfoTest`, in `logicaldoc-core`, checks that a folder's delete and a file with
  no parser of its own, which is read through its PDF conversion, are logged as info, with nothing at warn or above,
  that a sign-in as another account is logged as info when it's allowed and as a warning, with nothing at error, when
  it's refused, as it is for an account that doesn't exist or is disabled, that the form sign-in answers a refused one
  as bad credentials, that a sign-in with a password that has to change is refused until it's changed and logged once,
  as info, with nothing at warn or above, while a wrong password and a disabled account are logged as LogicalDOC logs
  them, that the server's `log.xml` lets all of these through to `dms.log`, and that applying a folder's rights to its
  subfolders logs how many rights it removed.
- **`ApplicationListenerTest`**, in `logicaldoc-webapp` and in `UPSTREAM_TESTS`, checks that an HTTP session ends
  with nothing logged about uploads, whether it never signed in (no session id, or a blank one) or did. LogicalDOC
  asked for its upload folder to be cleared at the end of every session, warned many times a day that a session with
  no id had none, and logged a signed-in session's folder, named by its whole id, at debug.
- **`DownloadServletTest`**, in `logicaldoc-webapp` and in `UPSTREAM_TESTS`, checks LogicalDOC's `/download`, which
  still answers: a person whose only grant is on the document, not its folder, gets the file, and one without
  Download gets a `404`.
- **`SessionNewDeviceAlertTest`**, in `logicaldoc-core` and in `UPSTREAM_TESTS`, checks that someone signing in from a
  new device gets LogicalDOC's email about it when their account has an address, and that an account without one gets
  none, with no error or warning logged by the sending. `admin@admin.net`, the address LogicalDOC ships `admin` with,
  counts as none. `SessionManagerThrottleTest`'s `testAlertSkipsARecipientWithNoAddress` and
  `testAlertSkipsTheShippedAddress` check the same of the sign-in throttle's alert, which logs a warning naming the
  recipient. All of them send to `FakeMailServer`, a mail server on `127.0.0.1` that keeps only who each email was for.
  `healdan-core`'s `AdminSignInAlertTest` and `healdan-storage`'s `StorageAlertTest` check that the admin sign-in alert
  and the storage alert skip that address too.
- **`HealdanPasswordHashTest`**, in `logicaldoc-core` and in `UPSTREAM_TESTS`, checks Healdan's edits to LogicalDOC's
  password hashing: a password hashed with SHA-256 signs in and gets a new hash, which for `admin` reaches the
  `adminpasswd` setting, a new one is stored with PBKDF2, only as many old passwords are refused as the setting says,
  LogicalDOC's fallback `admin` sign-in takes either hash, and a key stays SHA-256. It also checks that a password the rules no longer accept signs in while LogicalDOC's check at
  sign-in (`password.checklogin`) is off, and is refused and marked expired while it's on; that a sign-in still waiting
  for the session manager's lock when the password changes is refused, that no sign-in leaves anything on its thread,
  and that what it keeps there while it runs shows neither the password nor its hash as text; and that a document with
  no password isn't kept as unlocked for the session.
- **`PasswordRenewalTest`** checks that new hash on PostgreSQL, with Healdan's listeners: the account's device tokens,
  reset links, failed sign-ins, history and other columns stay as they were, a password changed meanwhile stays, and a
  database that refuses the new hash doesn't stop the sign-in.
- **`RefusalCostTest`**, in `healdan-api`, checks that refusing a password costs one slow hash on each route that checks
  one, whether the username is unknown, or its account has no password, an old hash, an expired password or is
  disabled, that a sign-in which replaces an old hash costs one too, and that no sign-in makes one while it holds the
  session manager's lock. It counts the hashes (`SlowHashes`, in `healdan-core`'s test-jar, stands in front of the JDK's
  PBKDF2), as times vary with the machine.
- **`LogFilesTest`** checks the Server Log over the test `log.xml` (below): the list's order and labels, sizes with the
  rolled-over files, the `_WEB` copies and the empty logs left out, and the main log with no file; a name only ever one
  of the logs'; the newest entries and those before; forward over more than 200, with a level and without, and a
  follow; a last line not yet ended; a stack's lines joining their entry both ways; lines that start no entry; the
  level and text filters; a 1 MB line cut, the read going on; credentials cut; the 5 MiB budget back and forward, the
  50,000-line bound, and a forward read stopped by them leaving the entry it was reading whole
  (`testAForwardReadStoppedByWhatItLooksThroughLeavesTheEntryItWasReadingWhole`); a file that shrinks while it's read;
  back across the rolled-over files, ordered by their numbers under either `fileIndex`, whatever their files' times; a
  carriage return or a line separator in a message; following across a roll-over; a `before` whose file rolled over or
  has gone; a position's file found by what it holds, not its name; a file that can't be read; the zip, its name, and
  nothing left open after it; the log a logger writes to, and none when the configuration can't be read; and every
  pattern the server's own `log.xml` writes with (`testEveryShippedPatternStartsEntries`): it reads
  `logicaldoc-webapp/src/main/resources/log.xml`, formats events with each `RollingFile`'s pattern through log4j's
  own `PatternLayout`, and finds each an entry with its time, its level and source or none where the pattern writes
  none, a stack as its continuation, and the level and text filters and paging back keeping whole entries.
  `LogPositionTest` checks a position's one spelling. `AdminLogsResourceTest`, in `healdan-api`, checks the routes:
  back and forward, the `400`s, a name only ever one of the logs' (a path, an encoded `..`, a NUL, the file's own name
  and `DMS_WEB` among those refused), the download's headers, a `HEAD` writing no body and opening nothing, a file that
  can't be read answered `500` with one error line, and every route for administrators on the web session only.
- **The Server Log's tests read a `log.xml` of their own.** `healdan-core`'s `src/test/resources/log.xml` is a small
  configuration of the shipped kind (`DMS`, a task's log, CMIS's rolling over with `fileIndex="min"`, the `_WEB`
  copies, loggers that pass their lines up and loggers that don't): Log4j itself reads `log4j2.xml` in the tests, so
  nothing writes these files but the tests. `LogConfigurator` reads it as a file, so `healdan-api`'s POM copies it into
  its test classes, as it does `context.properties`; another module whose tests read the Server Log needs the same
  copy. `LogTestHooks`, in `healdan-core`'s test-jar, sets what `LogFiles` reads through its two seams: the logging
  configuration (`useNewFolder`, the test `log.xml` with its root in a folder of the test's own under `target/`, or
  `useConfiguration`) and what opens the files (`refuseToOpen`, `shrinkAfterOpening`, a file cut on disk under a read
  that still sees its old size, and `keepOpened`, to count what's left open); `reset()` puts both back and deletes the
  folder.
- **`AuditFeedTest`** checks the feed on the test database: the five sources merged newest first; paging with no
  repeat and no gap while rows arrive in every source; a source no page has reached keeping its place; the real
  writers' rows (a filing, a folder's, a sign-in with a device and an address, administration records with a secret,
  storage rows); each kind and the split of sign-ins from the rest; the person, matter (a folder in the Trash, a
  search folder, a document moved out keeping its earlier rows), doc # and text filters; a date range becoming an id
  range with a full scan's rows, with rows up to 45 minutes out of step and a row at each edge, and the days in three
  zones; a page reading only so far into each source, and short reads keeping the order across the sources; a doc #'s
  and a person's rows coming in one page through their indexes behind more rows than the window; `who` read now; a
  secret's change with no value; a detail that isn't JSON, its warning pinned; a recovery key shown through the Admin
  app as one row; another tenant's rows; a non-administrator refused; `forEach`'s most; and a destroyed document's
  administration rows and Trash record. It also checks the text filter on rows the writers
  make, the login and the name a row kept and never a name read now or what was typed at a failed sign-in
  (`testTheTextFilter`); a User row naming who made the change, its account and note, and no message's or search's
  text (`testAnAccountsRowNamesWhoMadeTheChange`); a failed sign-in for a username no account has naming nobody, its
  typed text in no row or cell, and a `userId` of 0 keeping nothing (`testAFailedSignInForAUsernameNoAccountHas`); and
  how far back each page has read (`testAPageSaysHowFarBackItRead`). Its plans are PostgreSQL's own.
  `testTheUnfilteredPageUsesEachTablesPrimaryKey` explains each source's unfiltered first page on 2,000 rows a table
  with sequential scans off, and finds the table's key read backwards with no sort.
  `testEveryStatementKeepsItsBoundUnderACustomPlanAndAGenericOne` puts a person's, a matter's and a doc #'s rows among
  the oldest 1% of 40,000 a table, takes each statement a page sends from the `sent` seam, the window's end included,
  and runs it twice with `explain (analyze)`, once as it's sent, under a custom plan, and once prepared on one
  connection under `plan_cache_mode = force_generic_plan`: under both, the rows its filters removed are no more than a
  window for each window it reads and the value's own rows, and each read uses its index (39,600 of 40,000 were
  removed before the read had two steps). `scanPerSource` is a seam a test sets low. `AuditCsvTest` checks each
  guarded character, guarding before quoting, quotes and new lines, the Changes column, the stopped line, the whole
  file, hostile text from real records in every column, parsed back as a spreadsheet would, no cell starting a
  formula, the header going out alone and each page after it (`testTheHeaderAndEachPageGoOutAtOnce`, on a writer that
  records each flush), and an export that can't finish, or whose reader is no longer an administrator, ending with its
  line. `AuditTestHooks`, in `healdan-core`'s test-jar, fails a page of a read or acts at one (`failPage`, `onPage`,
  `pages`, `reset`), through the feed's `paged` seam, which is told of each page's cursor before its statements.
  `AuditWordsTest` finds every action the modules record, reading their sources for each `AdminEvent` they make
  (`testTheRecordedActionsAreFound`), and checks each has words, an account's true whoever made it and a job's
  requests read as requests; `AuditCursorTest` checks the cursor's one spelling. `AdminAuditResourceTest`, in
  `healdan-api`, checks a page against the contract, paging by `nextCursor`, every filter through the route, a day's
  rows in `Asia/Tokyo`, the `400`s (days outside the years 0001 to 9999 among them) and the first and the last days
  answered, the export's headers (`no-store` among them), byte order mark, line ends, guarding and quoting, that
  reading and exporting record nothing, 100,001 rows stopping at 100,000 with the last line, a first page that can't
  be read answered `500` before anything is sent, a later one ending the file with its line, a reader taken out of
  `admin` as the first page is read, a `HEAD` that begins no page, and the refusals of a non-administrator and of a
  device token.
- **`JobControlTest`** checks the five actions: a task's Run Now off the caller's thread, a second refused while the
  first one's thread is starting, and none while scheduled tasks are off; a disabled task refused; Stop; Healdan's
  jobs neither stopped, switched nor scheduled, and a job that runs by itself refused; the Trash destroyer's Run Now
  reporting as a scheduled run, its next run as it was; Enable and Disable; simple and cron schedules, saved and
  recorded, the same again recording nothing, and each field's `422`; a save that fails changing nothing
  (`testAFailedSaveChangesNothing`, through the `saver` seam); an unknown job; a non-administrator refused every
  action first; and the Dashboard's change count moved by each action that changed a job and a run's end, never by a
  no-op or a refusal (`testAnActionThatChangedAJobMovesTheChangesOn`). `JobRunsTest` checks a run asked for now on a
  daemon thread of its own, none beside another or beside a scheduled run, a scheduled run waiting for one asked for
  now, one interrupted while it waits running nothing, and `stop()`. `TrashStartupTest` and `StorageJobsTest` check
  the Trash destroyer's and the storage jobs' Run Now, reporting as their scheduled runs do, off the caller's thread,
  a failure saying why, a scheduled run of each waiting for a Run Now (`testEachScheduledRunWaitsForARunNow`), the
  mover only while its coordinator runs, and none where storage isn't in use. `AdminJobsResourceTest`, in
  `healdan-api`, checks the routes: the list against the contract, a job's error without a URL's credentials, Run Now
  and Stop of a task, none while scheduled tasks are off, the Trash destroyer's Run Now, what Healdan's jobs don't
  allow, Enable and Disable, the schedule and what's refused of it, an unknown job, and a non-administrator's refusal.
  Every test that changes Index Optimizer's schedule or its enabled flag puts it back after, and those that switch
  scheduled tasks off put the run level back, in memory only.
- **A task of the tests' own.** `HeldTask`, in `healdan-core`'s test-jar, is a scheduled task run by LogicalDOC's
  `Task.run` as any task is, which waits until the test releases it (`release`), so a test can see it running and stop
  it, and which can hold the thread that runs it before its run begins (`holdTheStart`, `letStart`), so the task stays
  idle; it's enabled, every hour, in memory only. `JobsTestHooks.list(task)` lists it after LogicalDOC's tasks through
  `Jobs`' seam, `JobsTestHooks.instead(task)` puts it in place of LogicalDOC's task of the same name (a held Indexer,
  through `HeldTask(String name)`), and `reset()` puts the list back.
- **The Search Index's tests.** `IndexCountsTest` checks the three counts, the latest of many tries and tries at the
  same moment, the failed and waiting lists with their matters (a metadata-only document that failed among the failed),
  one document's failure and its Skip, and `moved()` moving the changes on. `IndexOverviewTest` checks the heading,
  entries and a size that can't be read (their warnings pinned), the lists with their totals, the count kept for 10
  seconds less a nanosecond and counted again at 10 or once `moved()` moves the changes on (through its `nanoTime`
  seam), counted again once LogicalDOC's Indexer has ended a run (`testTheCountsAfterTheIndexerEndsARun`, through the
  real task's scheduling, put back after), and a non-administrator refused. `IndexHistoryTest`
  checks the events newest first, a page looking through a window by key and short pages with a cursor, the cursor's one
  spelling, and, as `AuditFeedTest` does, every statement's bound under a custom plan and under `plan_cache_mode =
  force_generic_plan` (`testEveryStatementKeepsItsBoundUnderACustomPlanAndAGenericOne`). `IndexReviewTest` checks Try
  Again as the actor, one that fails again with its reason, one on a file whose storage can't be reached writing,
  counting and recording nothing, one that fails with `index.skiponerror` on setting Skip
  (`testTryAgainThatFailsWithSkipOnErrorSetsItToSkip`, with the document in the second-level cache first), Skip, only a
  failed document and only an administrator, a document by its doc #, the record's name, Try Again while the index can't
  be written leaving everything as it was until the index answers (`testTryAgainWhileTheIndexCantBeWritten`), and any
  other failure the document's own (`testTryAgainThatFailsOtherwiseIsTheDocumentsFailure`), and, since the owner's
  review, the file patterns (`testTryAgainKeepsTheFilePatterns`: a metadata-only file indexed without its text, one
  left out set to Skip), a file whose storage can't be reached with `index.ignorecontenterror` on still the outage
  (`testTryAgainWithIgnoreContentErrorOnAFileWhoseStorageCantBeReached`), and a failure not written over an index made
  meanwhile (`testTryAgainDoesntUndoANewerIndex`). `IndexEventRowsTest` checks both rows. `IndexFilesFail` (in the
  tests' package) wraps the store `DocumentManager` reads files through, so named documents' files fail with a
  `StorageUnreachableException` or an `IOException` inside LogicalDOC's own parse, or are read as empty files
  (`servedEmpty`), counting each document's reads (`reads`), and `TenantSetting` sets one of the
  default tenant's settings, such as `index.excludes`, in memory until closed. `IndexTestHooks`, in `healdan-core`'s test-jar, makes Try Again's index fail as LogicalDOC's does
  (`failIndexing(cause)`, wrapped in a `ParsingException`), the search index not answer Try Again's check
  (`indexDown()`), and the Search Index's next read count afresh (`forgetCounts()`), and puts the first two back
  (`reset()`). `AdminSearchIndexResourceTest`, in `healdan-api`, checks the routes: the heading as `IndexCounts` counts,
  the lists and their paging, the history, Run Indexer Now refused while it runs, Try Again and Skip with the row's user
  and the web session's address, a `503` on storage that can't be reached, a doc # no live document has, and
  administrators on the web session only.
- **The reindex's tests** extend `AbstractReindexTestCase`, whose layout is two Stores, three matters with their folders
  and an empty index, the reindex seams put back after each test. `ReindexServiceTest` checks each scope's live
  documents and what it leaves out, targets that aren't live, the scope's shape, `emptyFirst` for Everything only, a
  start recorded and waiting its turn, the start's refusals, a waiting reindex cancelled, the list newest first, and the
  estimates. `ReindexWorkerTest` checks a reindex in id order to `DONE`, one unreadable document, a cancel before and
  during a batch, one at a time oldest first, a restart resuming from its position, documents deleted, moved, checked
  out, replaced, set to Skip, destroyed, archived or busy after the start (`testDocumentsChangedAfterTheStart`, the
  counts adding up), the scope's folder deleted mid-run, an index that can't be written and its waits, an index fault
  beside a document indexed (that document's failure) and beside a document's own failure (the outage), a Solr fault, a
  document on storage that can't be reached skipped, the index emptied once as the run begins, a reindex asked to stop
  never ending `DONE`, a failure while idle, and the worker as a background job that runs by itself. Since the final
  review it also checks a marking that fails leaving the index as it was, a drop that leaves entries stalling, a failure
  between the emptying and the first batch, an `Error` failing the turn while the worker goes on
  (`testAnErrorFailsTheTurnAndTheWorkerGoesOn`), a document the index refuses while it answers failing on its own
  (`testADocumentTheIndexRefusesWhileItAnswersFails`), `index.skiponerror` setting a failed document to Skip, a save
  that collides tried once more, and `unreachable` counted. Since the owner's review it checks the file patterns
  (`testTheFilePatternsDecideHowEachDocumentIsIndexed`, `testEmptyTheIndexFirstKeepsTheFilePatterns`), a file whose
  storage can't be reached kept with `index.ignorecontenterror` on while a damaged one ends as LogicalDOC ends it
  (`testIgnoreContentErrorKeepsTheEntryOfAFileWhoseStorageCantBeReached`), an index fault after a document indexed
  stalling while the index doesn't answer (`testAnIndexFaultAfterADocumentDoneIsTheOutageWhileTheIndexDoesntAnswer`),
  and a failure not saved over an index made after its try began, by a row or by the status
  (`testAFailureIsntSavedOverANewerIndex`), or committed between that check and the save
  (`testAFailureIsntSavedOverAnIndexMadeAsItsSaved`, through the `afterIndexChecks` seam). `DocumentIndexingTest`
  checks that a document's file is read once: its text, a file with no text, a damaged one with
  `index.ignorecontenterror` on (its errors logged once) and without it, one whose storage can't be reached, and none
  for a metadata-only document. `ReindexTestHooks`, in `healdan-core`'s test-jar, sets the
  worker's seams: how it indexes (`real()`, `unwritable()`, `indexWith`, `fail(id, reason)`, `indexUnwritable()`), the
  search index it reaches (`indexDown()`, which doesn't answer, and `dropLeavesEntries()`), its batch (`batch(n)`) and
  its threads (`threads(n)`, one making a test's order fixed), what happens in a batch's save before its failures are saved
  (`afterIndexChecks`), and `reset()` puts them back, `IndexFilesFail`'s store too. `AdminReindexResourceTest`,
  in `healdan-api`, checks a preview's count as the started reindex's total, each kind, targets that aren't live, an
  empty set refused, the fields' `422`s and the body's `400`s, the refusals' order, the list, a reindex and its cancel,
  and administrators on the web session only.
- **The property columns' tests.** In `healdan-core`, `PropertyScopeTest` checks which Classes a property applies to,
  the columns a Class's properties make, what a set of Classes offers a search (none, one, two, one that's gone) and when
  `limited` is true, what a list of any Class offers (`allOffered`: the profile's order, each limited one's Classes, and
  none that's built in, hidden or of No Class), and that the rule asked in SQL agrees with the one in Java. `ClassColumnsTest`
  checks a Class's layout: a property's column taken, refused for another Class, dropped from a read once the property no
  longer applies, back when it does, and gone after a save. `DocumentPropertyValuesTest` checks a page's values, each
  kind, the hidden ones left out and the queries counted, and `FolderListingTest` the sort by each kind, both ways, empty
  and hidden values last. `PropertySortOverIdsTest` checks the same sort over a list of ids, as a search and a search folder
  use it: hidden values and none last both ways, with a property filter and a Class set, and No before Yes.
  `PropertyFilterTest` checks a filter by each kind, None, text with `%` and `_` in it, a value read by its property's
  type, a hidden value of each kind never matching, and two properties limited to different Classes filtered together,
  and `PropertyCountsTest` the options' counts: none and hidden values, a property's own filter left out, and only
  documents the person can read, over a folder and over a list of ids, more than one chunk of them included.
  `ClassFilterBlankTest` checks that a document with no Class stored filters and counts as the Default Class, in a folder
  and over ids, with the setting blank (Docs) too, and that the Class filter agrees with a limited property's. In
  `healdan-api`, `FolderPropertyFiltersTest` checks each form of the `p.` parameters, each refusal and what it names, the
  ten at most, what is ignored, a search folder ignoring them all, and `facets.properties`. `SearchPropertyFiltersTest`
  checks the same of a search: each form, the Classes ticked deciding what filters, the refusals, the ten at most, the
  scopes that take none, and the counts. It also checks the hits' `properties` in each document scope, a sort by a property
  whatever Classes are ticked, one not offered answered by relevance, and the scopes that refuse one. And it checks the
  documents a value finds: in each document scope, none by a hidden value, none in the other scopes, and with the filters,
  their counts and a sort by a property on top. The matcher's own cases are `healdan-core`'s `ValueSearchTest`: Comments
  and each kind of property, words split across two values, a number beside other words, words, phrases and groups left
  out, operators in quotes, brackets and slashes in a value, Classes, removed properties, unreadable documents, the
  folder kept to and the cap, which counts only what the person can read.
  `PropertyColumnsResourceTest` checks what `GET /v1/properties/columns` offers for no, one and more Classes, and with
  `all`, `limited`, the refusals, and that a folder's answer names no Classes. `FolderResourceTest` checks
  `propertyColumns`, the rows' `properties` and the sort, a stale one among them, and a search folder's rows and sort.
  `PropertySqlTest` checks a property's condition in a query of the caller's own: each kind's, no value of a Text, a
  Number and a Date, a hidden value as none, and every parameter named after the join.
  `DocumentResourceTest` checks the `properties` of Recent and of a document's own answer, `MeResourceTest` the
  check-outs', `FavoritesResourceTest` that a favourite has none, and `AdminPropertiesResourceTest` the Classes'
  `propertyColumns` and a layout that holds one.
  - In the User app, `useAllPropertyColumns.test.tsx` checks that every property is asked for once, and is undefined when
    that fails; `comparePropertyValues.test.ts` the browser's order for each type; and `SearchView`'s, `RecentView`'s,
    `CheckedOutView`'s, `FolderView`'s and `DocResult`'s tests the columns and sorts of each list.
    `refresh.test.ts` checks that `showDocument` keeps the page's values. `src/test/properties.ts` has the properties they
    share.
- **A search folder's rule** (search folder property rules spec, §9). In `healdan-core`, `RuleConditionsTest` checks what
  a rule lists: each kind's condition, no value among them, a hidden value meeting none, a rule with no window, by the
  latest change and then the Edit Date, the Default Class with a blank Class, a rule that can't be applied whole listing
  nothing, and `newest`, which checks READ before the limit, a document's own permissions before its folder's, stops
  loading at the limit, leaves out a document moved or deleted meanwhile and says when there are more.
  `SearchFolderServiceTest` checks the window, the kind, the Class and the permissions, and each refusal of a rule when it's
  saved; `SearchFolderRuleDAOTest` the conditions kept in order, replaced, copied, destroyed and renamed, which rules name
  a property, the Trash's included, and a row from before `V20`. `CustomPropertiesTest` checks what a rule holds back: the
  property's removal, its Classes and a List's choice, up to five search folders named, a renamed choice followed, and a
  rule saved while a rename or a removal is on its way, or a removal or a change of Classes that waits for a rule's save.
  `WorkspaceAdminTest` checks the audit of the conditions. For Healdan's own properties (built-in property conditions
  spec), `RuleConditionsTest` also checks an Author, a Subject, a document that isn't an email holding an email's value,
  no value among emails, and Sent's days in the server's time zone; `PropertyScopeTest` which a rule can name, by Class
  and kind; and `ProfileViewTest` an email's property hidden on any other document.
  - In `healdan-api`, `AdminWorkspaceResourceTest` checks a rule's JSON both ways and each refusal's field and code,
    `AdminPropertiesResourceTest` the search folders an `in-use` names, and `FolderResourceTest` the `more` of a list that
    was cut.
  - In the web apps, `RuleConditions.test.tsx` checks each kind's control, Add a Condition, its groups and its limit of ten;
    `WorkspaceEditor.test.tsx` the rule's form, the questions over a change of Class or of Kind and a refusal said beside its
    condition; `PropertiesView.test.tsx` the refusal that names the search folders; `FolderView.test.tsx` and
    `Toolbar.test.tsx` the count of a list that was cut; and `filterValues.test.ts` and `DayRange.test.tsx` what the
    filters and the conditions share.

### The Storage Tests

`healdan-storage`'s tests extend `AbstractStorageTestCase`, which builds on `healdan-core`'s `AbstractHealdanTestCase`,
taken from `healdan-core`'s test-jar, as the API's tests do, so they run on the same PostgreSQL server, a database for
each test.

- **They run LogicalDOC through Healdan's storage.** The base class takes `healdan-core`'s test `context.properties`,
  which the build copies in, and writes it again as `context-storage.properties` with `store` set to
  `HealdanStorage`. That's its `baseConfigResource()`, which `AbstractHealdanTestCase` then writes again with the
  test's database. It registers the module's `plugin.xml` with `PluginFixtures.archive("healdan-storage")`. So
  `CeFlowsTest` creates, checks in, replaces, deletes, purges and copies documents through LogicalDOC's own code, as
  a server does.
  `healdan-core`'s and `healdan-api`'s tests keep LogicalDOC's own store, as neither module can depend on
  `healdan-storage`.
- **Their folders are under `target/`.** The build sets `healdan.storageStaging`, `healdan.storageCache` and
  `healdan.storageKeys` there, as `docker/setenv.sh` does in the image, and `healdan.secretKey` in `target/conf/`, a
  configuration folder that no local backend may share. Each test starts with them empty.
- **Tests run the background work themselves.** As a real start never happens in a test, nothing runs on a timer:
  a test calls `Mover.runOnce()`, the purge's and the nightly check's `run()`, or a backend's check, when it needs
  one. The tests of the timers themselves, such as `StorageStartupTest`, start them with their waits shortened.

CI's runners have no S3 service, and the test shards don't run Docker, so storage is tested in three layers:

| Layer | Where | What it proves |
|---|---|---|
| `MemoryBackend`, and `LocalBackend` under `target/` | most of the module's tests | `HealdanStorage`, the mover, held deletes, the read cache, Store tracking and `StorageAdmin`. `MemoryBackend` keeps bytes in a map and takes faults on demand: a refused call, a failure after so many bytes, an outage, a slow call. `MemoryBackend.s3Like` behaves as a bucket does: a staged copy is at its key at once, and a hold sends nothing. `GatedBackend` wraps another and holds its calls at a gate, so a test acts at a known point of a transfer without sleeping. `LocalBackend` writes real files: the marker, `.held`, syncs and renames, and encryption at rest |
| `FakeS3`, an S3 server inside the test (below) | `S3BackendTest` | the S3 client's requests as they leave Healdan, and its answers to every failure |
| Garage, a real S3 server | the smoke test's step 5f (see [The Stand-In S3 Server](#the-stand-in-s3-server)) | the whole flow through the image: uploads, moves, reads, an outage and a restart |

`BackendContract` holds the tests every backend must pass, which `LocalBackendTest`, `MemoryBackendTest`,
`MemoryBackendS3LikeTest` and `S3BackendTest` each run. `HoldRollbackTest` checks that a delete whose transaction
rolls back puts each copy back from `.held/`, before the transaction's file marks clear, over the transaction's own
write but never another's, and that a transaction of its own inside it keeps its own; `CeFlowsTest#testDestroyRolledBack`
does the same for LogicalDOC's destroy on a local Store and an S3 one. `HoldRollbackTest` also checks what mends a
copy left under `.held/`: the purge's retry of a put back that failed, a due older hold that puts the row's copy back
rather than purge it, and a hold whose row can't be written. `TinkClasspathTest` checks that encryption runs without the
`gson` and `protobuf` classes Tink brings, which the plugin zip leaves out.

`StorageAdministrationImplTest` checks the storage port the Admin app reads and changes storage through (see
[How Healdan Extends LogicalDOC](../how-healdan-extends-logicaldoc/#healdans-code)): that `healdan-core` finds one by
type, and that it answers what `StorageAdmin`'s overview does, field for field, with no secret in it. Through the
port, it adds, tests, saves and removes a local backend, renames Original and is refused its removal, shows,
confirms and enters an encrypted one's recovery key, switches a Store with its count first, retries stuck files, a
Store's and those with no Store, and saves the settings within their limits, checking each record exactly, and that
a read, a refusal and a change that changes nothing record nothing. On `FakeS3`, an encrypted S3 backend's secret,
its sealed value, its access key and its recovery key reach no record, no answer's `toString()` and no log line, a
secret typed again the same isn't recorded as changed, and with the secret key file gone a save or an add with a
secret is `SecretKeyMissingProblem`, writing nothing, until `newKey`. A record that fails leaves its change standing,
as `recordAfter` does. `testStoresInTheTrashKeepTheirBackend` deletes two Stores on a second backend, one removed
from the Trash too, and checks that the backend's page, the list and a save's answer name them, ignoring case; that
a remove and a change of path are refused with the port's sentences, for one Store and for two, while a rename still
saves; that a Store in the Trash with no backend of its own is Original's, whose remove keeps its own sentence; that
the Templates Store is never named; and that only the rename is recorded. `testOnlyAnAdministratorAndOnlyWhileOn`
checks that every change, and Show Recovery Key, refuses someone who isn't an administrator and changes nothing,
that with storage backends off the administrator's check still comes first and every change is refused with the
port's own sentence, that `on()` and `settings()` answer, and that nothing is recorded.

`OverviewPort`, in `healdan-core`'s test-jar, is a storage port for the tests that read only its overview, such as
`DashboardServiceTest`'s and `UsageSummaryTest`'s: a lambda gives the overview, and every other method fails the test
that calls it.

#### The Fake S3 Server

`FakeS3` is a small JDK HTTP server on `127.0.0.1` at a random port, over plain HTTP (`start()`) or HTTPS
(`startTls()`), that holds its buckets in memory. It takes path-style requests only, as Healdan sends them, and
answers the calls `S3Backend` makes: putting, getting (with a range), heading, deleting and listing objects, and
uploads in parts (create, upload a part, complete, abort).

- **It refuses what S3 refuses:** a `Content-MD5` that doesn't match the bytes (`400 BadDigest`), a body whose length
  or SHA-256 isn't the one the request signed, another access key or region, a missing bucket, key or upload, a part
  list that doesn't match the parts, and a part under 5 MiB but the last. It doesn't check signatures:
  `refuseSignatures()` refuses as a wrong secret would.
- **It sees both shapes of request.** Over plain HTTP the S3 client sends `aws-chunked` bodies in signed chunks, as
  Garage gets them, which `FakeS3` decodes before any check. Over HTTPS it sends a plain body, as Wasabi gets it.
  `testContentMd5OnEveryUpload` checks, in both shapes, that every upload and part carries a `Content-MD5` and no
  `x-amz-checksum-*` header.
- **It records every request,** in `requests()`, and misbehaves on demand until `behave()`: it fails, stalls, delays,
  drops the connection, corrupts or cuts off a body, answers without a body or a length, or denies access. Close it
  in an `@After` method.
- **It holds a put of one key until the test lets it go** (`holdPut()`, `release()`), then answers it under the rules
  in force then. `StorageAdminTest` stops a backend's add or save at its marker this way, to check what other writes
  do meanwhile.
- **No test needs real DNS.** `FakeDns` answers the endpoint rule's address lookups from a map while it's open, so
  `EndpointsTest` checks which `http://` addresses count as private.

### The Web Module's Tests

`healdan-web`'s Java tests check the servlets that send the apps, against small fixture builds under
`src/test/resources/healdan/app/`, one for each app. Run them with `-Dhealdan.web.skip=true`, which leaves the Node
build out (see [Building from Source](../building-from-source/#commands)).

- **`AppServletTest`** drives `AppServlet` through Spring's servlet mocks, with no database: the files and their
  caching, the pages, the sign-in redirect and the return path, and that no path, however it's escaped, reaches the
  Admin app's build beside the User app's.
- **`SignInPageServletTest`** drives `SignInPageServlet` through the same mocks: any path to `index.html`, the
  policy (`frame-src 'none'`, `worker-src 'none'`, `frame-ancestors 'none'`), the headers, `503` when it isn't built,
  and the redirect, as a path, for someone who already has a web session. The apps' tests check their redirect to
  `/signin/`.
- **`AdminAppServletTest`** extends `AbstractHealdanTestCase`, from `healdan-core`'s test-jar, so it runs on the test
  database, with real people signed in to real web sessions: the check under test is the one the server makes. It
  checks the spec's table (signed out, signed in without `admin`, and an administrator, for a page and for a file),
  that a file that's there and one that isn't get the same refusal, the policy's text (the User app's with only the
  worker taken away, `frame-src 'self'` kept for the downloads' frame), the caching, `GET` and `HEAD`
  only, an administrator taken out of `admin` refused at the next load, a check that fails answering `503` to try
  again with the return path kept, and a server built without the apps.
- **`SiteFilesServletTest`** needs no database: `/favicon.ico` and `/robots.txt` answer `200` with the files' bytes
  and content types, kept a day, `HEAD` with no body, and any other method `405`. Which addresses are gone, and the
  redirect from `/frontend.jsp`, `/mobile.jsp` and `/mobile/`, is `healdan-core`'s `GoneServicesFilterTest`, address by
  address.
- Like the API's tests, they take `healdan-core`'s test `context.properties`, which the build copies in, and
  `healdan-core`'s Spring scan finds the API's beans, so the module's test class path is `healdan-api`'s. The build
  sets `healdan.secretKey` under `target/`.

## Docker Tests

| Command | What it checks |
|---|---|
| `docker build --target tools .` | the init tool's unit tests, among them `DbInitPlanTest`, which reads the tables and columns of the WAR's own DbInit scripts, `ld_tenant`'s 14 quota thresholds among them, and `PluginInstallTest`, which installs LogicalDOC's plugins as the init tool does, checks that each one started, that none of the removed ones (LogicalDOC's webservice, WebDAV, CMIS, Android, iOS and Dropbox plugins, and the Classic Interface's `logicaldoc-gui`) is among them, and that the installs edited a copy of `web.xml`, which the image then ships, then starts them again as Tomcat does after it, which must find them all installed and ask for no restart. `WarGoneServicesTest` checks that copy puts `GoneServicesFilter` first; that the WAR has nothing of the removed services or of the Classic Interface (no class of the GUI, SmartGWT or GWT's servlet, none of their jars, none of its pages or folders, and nothing at the WAR's top but `WEB-INF`, `META-INF` and `error.jsp`, the test's short list of kept entries, each with its reason), naming the jar or file it finds; and that every address the WAR maps, each servlet mapping in that `web.xml` and each JSP it serves, is one the filter answers (its `GONE` and `MOVED` lists, read from the filter's class in the WAR) or on the test's short list of kept ones (`/download`, `/display`, each with `/*`, and `/error.jsp`), so an address an upstream sync adds fails the build, naming it, until it joins one list or the other. Then three checks on the WAR's own libraries, which Maven's tests can't do: a module's tests have every library's dependencies but only that module's libraries, and the WAR has only what the plugin zips ship, from every plugin. `WarParsersTest` parses a `.pptx`, an `.xlsx` in Excel's Accounting format and an `.xls` with the server's parsers. `WarStorageTest` sends one request to a closed loopback port with the S3 client, and puts 3 MiB through Tink's streaming AEAD. `WarHibernateTest` checks that the libraries hold one `hibernate.properties`, `healdan-core`'s, with `hibernate.type.preferred_boolean_jdbc_type=INTEGER`: Hibernate reads the first it finds, so a jar that brought its own would drop the setting |
| `docker/tests/test-init.sh` | run by hand: the init tool against a throwaway PostgreSQL, started as `compose.yaml`'s `db` service is, its role script included. The checks of the server and the database, the role's 50-second `lock_timeout` set and read back on a new connection, LogicalDOC's plugins installed on the first run and not again, and a start refused while LogicalDOC's tables lack what the scripts create: `ld_tenant` without the 14 quota thresholds upstream sync #215 brought, then with them put back and the SQL of each change Upgrading's [Changes to LogicalDOC's Tables](../../install/upgrading/#changes-to-logicaldocs-tables) lists run as the page gives it, without `ld_document_lock` first, which must come back as LogicalDOC's script makes it, and then again on a database that has it, and `ld_bookmark` renamed away. Section 7 refuses a database that isn't UTF-8 and a role that can't create tables, making nothing in either, and starts one that doesn't sort by code point, with a warning. Section 8 is the guard against starting an install empty: a conf volume that names MariaDB, with PostgreSQL not answering (it gives up after 15 seconds, whatever `DB_WAIT_SECONDS` says) or answering with no move; a move that didn't finish; a finished one, where the start goes on and puts the conf volume's database settings right; and an empty database beside a repository that holds an install's files. Each refusal leaves the conf file as it was, byte for byte, and the database's tables and the role's settings too. `TEST_INIT_TOOLS` names the tools image it builds, and `TEST_INIT_PREFIX` its network, container and volumes, so two runs can share a machine |
| `docker/tests/test-image.sh` | run by hand: the image: a prompt stop during init, file ownership, `/setup` and `/setup.jsp` answering `404`, settings that persist. `TEST_IMAGE` names the image it builds, and `TEST_IMAGE_PREFIX` its network, containers and volumes |
| `docker/tests/test-overlays.sh` | run by hand: the dev and proxy overlays, the dev overlay's PostgreSQL port answering as PostgreSQL does before any sign-in. `OVERLAYS_PROJECT`, `OVERLAYS_NETWORK`, `OVERLAYS_PORT` and `OVERLAYS_DB_PORT` name its project, the proxy's network and the two ports, and `LOGICALDOC_IMAGE` the image it builds |
| `docker/tests/test-fulltext.sh` | full-text search: a `.docx` and an `.eml` are filed in a matter, reindexed through the Admin API and found by their words |
| `docker/tests/test-previews.sh` | Office and drawing previews, read through the API (`GET /api/v1/documents/{docNumber}/preview` and `/thumbnail`): converted ahead of time, text, markup and thumbnails, no fetching or macros while converting, a broken file failing cleanly, its preview answering `202` while its job waits for another try and `404 no-preview` once the worker has given up on it (the script gives up for it, as the worker would an hour later), leftover processes cleaned up |
| `docker/tests/test-proxies.sh` | which forwarded addresses Tomcat believes with `LOGICALDOC_TRUSTED_PROXIES` unset: a header from the Docker host, but not a private address in the chain or a header sent from inside the app's container. It reads the sign-in throttle's per-address counters, so it needs a running stack: `BASE=http://127.0.0.1:8080 APP_CONTAINER=<id> DB_CONTAINER=<id> docker/tests/test-proxies.sh` |
| `docker/tests/test-api.sh` | the API through the image's real filter chain, as the non-admin `apiuser` that the `smoke-api-user` setup step makes (`test-web.sh` signs in as `webuser`, made by `smoke-web-user`, since this script leaves `apiuser` blocked by the throttle for 15 minutes): LogicalDOC's SOAP services answering 404, then WebDAV, CMIS and LogicalDOC's REST service answering 404 with no `WWW-Authenticate` header, by several spellings, signed out, to a Basic sign-in, on the admin's web session, to an `ldoc-sid` and to a device token, an old `/login.jsp?anonymous=login` link ending at `/signin/` with no session, M2's client flow (sign in, find the smoke matter, file a `.docx`, check it out, save twice, download two versions, sign out), the docs page, a session cookie refused without a token, and the sign-in throttle. Then M3's additions: searching inside the matter, a new folder and a favourite, a stamped `.docx`, a second device refused with `held-elsewhere`, moving the check-out, `ifVersion` and a repeated `saveId`, and the `#1234 v2.1` lookup. Then M5's: an `.eml` inspected, filed with its attachment and found by its Message-ID, and `already-filed` for filing it again and for uploading it into the matter. And a device token isn't a LogicalDOC API key: as the secret key of LogicalDOC's sign-in form it opens no session, and as `X-API-KEY` it doesn't open `/download` (LogicalDOC answers `500`, so the check is that the answer isn't `200` and carries no file). Run it against a fresh stack with the smoke overlay: `BASE=http://127.0.0.1:8080 docker/tests/test-api.sh` |
| `docker/tests/test-web.sh` | the User app and the Admin app in a browser, against a stack with the smoke overlay (see [The Web Apps' Tests](#the-web-apps-tests)): Playwright's specs in Chromium and WebKit, or in the one `WEB_BROWSERS` names (`chromium` or `webkit`), all but the accessibility specs with `WEB_SKIP_A11Y=1`, then `curl` checks of the web session's forgery refusals and the Admin app's refusals. Needs Docker, curl and Python 3: `BASE=http://127.0.0.1:18080 docker/tests/test-web.sh`, which `docker/smoke-test.sh` runs as step 9, the last. It needs the Indexer set to every few seconds (see [The Web Apps' Tests](#the-web-apps-tests)). With `WEB_RESULTS=<folder>` it keeps each failed test's trace and screenshot (see [What a Failed Run Keeps](#what-a-failed-run-keeps)) |
| `docker/tests/test-signin.sh` | provider sign-in through the stand-in Keycloak (see below), with `curl` and a cookie jar: the web page's sign-in ending at the User app, signed in, a local account linked by email losing its password and its device token, the gate refusing someone in none of the mapped groups, the helper's sign-in handing a code to a pretend loopback address and the code exchanged for a device token, and a person disabled at Keycloak losing that token at its next re-check. Run it against a fresh stack with the sign-in overlay: `BASE=http://127.0.0.1:8080 KEYCLOAK=127.0.0.1:18180 docker/tests/test-signin.sh` |
| `docker/tests/test-storage.sh` | storage backends against the stand-in Garage (see below): a file filed in Smoke Cloud reaching Garage encrypted, files moved in from Smoke moving up and not cached, reads through Garage and from the read cache, then with Garage stopped a save waiting in staging, an uncached file answering `503` through the API and `/download`, and the API's preview of an uncached PDF answering `503`, and a matter moved to Smoke through the Admin API bringing its files home while Garage keeps them held. With `after-restart` it checks the same rows after a restart, a first read through Garage, and a read from the cache rebuilt from its folder with Garage stopped. It stops and starts Garage itself, and needs curl 8.0.0 or later, jq, sha256sum and docker: `docker/smoke-test.sh` runs it, passing it the stack's containers, as step 5f and again in step 8 |
| `docker/smoke-test.sh` | end to end: build, start, admin's web session, the API answering, the forwarded addresses Tomcat believes (`test-proxies.sh`, step 2b), `/login.jsp` answering `302` to `/signin/`, `/signin/` `200` and `/pswrecovery` `404`, the sign-in page showing no restart band on the first start (`GET /api/v1/server` saying `restartNeeded` false, which is what puts "Healdan has to be restarted. Contact an administrator." above the form), LogicalDOC's `security.csp`, which `/login.jsp`'s redirect carries, with `object-src 'none'` (step 2, and again after step 8's restart), the image's health check address answering in the container with no HTTP session, and `404` from outside it (step 2), uploads into a seeded matter, a `.docx`'s, a PDF's and a PNG's thumbnails, which the background worker makes through LibreOffice, Poppler and ImageMagick, the programs `allowed-commands.txt` lists, each served by the API within 120 seconds, the PNG's want of a parser of its own logged as info (step 4), Healdan's schema, doc #s and filing rule, the stack running on Healdan's storage (its setup steps recorded, Original's marker written and the storage alert's email naming the Admin app's **Backends**, step 5), the first start setting the settings Healdan fixes (`dms.log` saying so once and the conf volume's `context.properties` holding `webservice.enabled=false`, step 5, and the restart setting none, step 8), PostgreSQL itself in step 5 (the app's role waiting 50 seconds for a lock; an email's subject and file name, a new matter's name and a document's name keeping their emoji, the matter made through the Admin API's New Matter route (`POST /api/v1/admin/matters`) as client 1's next free number, 1.5 on today's stack, which stays for the later steps; a NUL in a query parameter answered `400 bad-request`; and `apiuser` disabled and enabled again through the Admin API (`POST /api/v1/admin/users/{id}/disable` and `/enable`), each edit read back from the database and the API, as LogicalDOC's typed reads lost such an edit on PostgreSQL without Healdan's fix), PostgreSQL's own log after steps 7 and 9 (see [PostgreSQL's Log](#postgresqls-log)), M2's client flow through the API (`test-api.sh`, step 5c), the User app in Chromium and WebKit (`test-web.sh`, step 9, the last, after which, when its specs passed, `dms.log` holds their folder deletes as info, never as warnings; `SMOKE_BROWSERS=chromium` or `webkit` runs one, and `SMOKE_SKIP_A11Y=1` leaves out the accessibility specs), the helper's open-save-close cycle and its sign-in through the stand-in Keycloak (step 5d, only with `SMOKE_HELPER_TEST=1` and the .NET SDK), provider sign-in through the stand-in Keycloak (`test-signin.sh`, step 5e), storage backends against a stand-in S3 server, Garage (`test-storage.sh`, step 5f, and again after step 8's restart), the Office add-in's manifest naming the stack (step 2), the search engine starting with no warning that Solr's HTTP clients trust any certificate or check no server's name (step 2), and data surviving a restart, which checks LogicalDOC's tables, replaces an older image's `cachecontrol` default and makes a non-breaking space in `security.csp` plain, adds the sign-in loggers to an older `log.xml`, and checks that `dms.log` holds shutdowns and sign-ins as info, and none of those or step 4's PNG lines as warnings, checks that the first container's Tomcat stopped to its end leaving no thread or `ThreadLocal` of the web app's behind, and checks that the restarted Tomcat has the two options `docker/setenv.sh` adds and that its search engine started, then that the app's output has neither Java's warning of the search library's call to `sun.misc.Unsafe` nor ESAPI's lines, which `docker/setenv.sh` quiets (step 8), and, after every step, that the Classic Interface is gone: the app's output and `dms.log` were read (each holds a line every start writes), and neither names a missing class of `com.logicaldoc.gui`, `com.google.gwt` or `com.smartgwt` in a `NoClassDefFoundError` or `ClassNotFoundException`, `/frontend.jsp` answers `302` to `/app/`, `/frontend/info` `404`, `/data/folders.xml` `404` to admin signed in, `/favicon.ico` `200`, and `/` ends at `/signin/`. Its stack's Tomcat writes an access log, which the image doesn't have (see [The Access Log](#the-access-log)): step 2 checks it's written, and step 8 that the restart kept it. With `SMOKE_BUILD=0 LOGICALDOC_IMAGE=<image>` it tests an existing image instead of building one. With `SMOKE_RESULTS=<folder>` a run that fails keeps its logs and its failed browser tests' traces there (see [What a Failed Run Keeps](#what-a-failed-run-keeps)). Two can run on one machine at once (see [Two Smoke Tests at Once](#two-smoke-tests-at-once)) |

`docker/tests/bulk-documents.sh` isn't a test: it fills a folder on a throwaway stack with generated `.docx`, `.pdf`,
`.xlsx`, `.eml` and `.odt` files, five uploads at a time, to measure big folders and searches. Give it the stack's
address, a device token of someone who may file there, the folder's id and how many:
`docker/tests/bulk-documents.sh http://127.0.0.1:8080 hd_… 1234 2000`. A fifth argument, a word, goes into every
file, for a search that finds them all.

`docker/tests/test-db.sh` isn't a test either: it runs the PostgreSQL that Healdan's Java tests use (see
[The Test Database](#the-test-database)).

The scripts call Healdan's own API, never LogicalDOC's REST service. Those that sign in as `admin` open a web session
as the sign-in page does, with `POST /api/v1/session`, through `docker/tests/lib/api-session.sh`, which keeps the
session in a cookie jar and gives them `api_sign_in`, `api_get`, `api_post_json`, `api_upload` (a file filed with
`POST /api/v1/documents`, its doc # back), `api_search` and `api_sign_out`. The same jar opens the one LogicalDOC
servlet the scripts still read: `/download`. What the API doesn't give, such as LogicalDOC's id of a document or a
folder outside the Stores, or a history date's milliseconds, which the API's dates leave out, the scripts read from
the database. Healdan's image answers every address under `/services` `404`, which `test-api.sh` checks.

### Building Behind a Proxy That Re-Signs HTTPS

Where a proxy re-signs HTTPS with a CA of its own, as in a Claude Code cloud session, whose containers reach the
internet through an egress gateway, the image's build stops at its first download: the Maven image trusts only the
public CAs, so Maven, the Node download and `npm ci` refuse the proxy's certificates. Name a file of the proxy's CA
certificates (PEM), as an absolute path, in `HEALDAN_BUILD_CA`, and the scripts that build hand it to the build. In a
cloud session it's `/root/.ccr/ca-bundle.crt`:

```bash
HEALDAN_BUILD_CA=/root/.ccr/ca-bundle.crt docker/smoke-test.sh
```

- **The scripts that build** are `docker/smoke-test.sh`, `test-image.sh`, `test-init.sh` and `test-overlays.sh`, and
  `test-web.sh` gives the file to `npm ci` in the browsers' container, so the smoke test's step 9 gets its packages
  too. Each refuses a path that isn't absolute, or a file it can't read, before it starts anything. The
  scripts that test a running stack build nothing, and need no file.
- **The file is the build's secret `build_ca`.** `docker build` takes it as `--secret id=build_ca,src=<file>`, and
  Compose from the overlay `docker/tests/compose.build-ca.yaml`, which the scripts add to the command that builds.
  A stack of your own takes the overlay after its other files:
  `HEALDAN_BUILD_CA=/root/.ccr/ca-bundle.crt docker compose -f compose.yaml -f compose.dev.yaml -f docker/tests/compose.build-ca.yaml up -d --build`.
- **The Maven step trusts it.** The `Dockerfile` mounts `docker/with-build-ca.sh` into the step and runs
  `docker/maven-build.sh`, and with it Maven, through it. Given the secret, the script copies the JDK's trust store and adds the file's certificates that the JDK lacks,
  with one JVM, as keytool would start one for each and a cloud session's file holds 120. Each of the
  script's three Mavens gets the copy (`-Djavax.net.ssl.trustStore` in `MAVEN_OPTS`), which downloads the artifacts and
  Node, and npm gets the file (`NODE_EXTRA_CA_CERTS`). The copy goes when the script ends. Without the secret, the script runs Maven as it is.
- **The image is the same either way.** A secret is neither in a layer nor in BuildKit's cache key, and nothing of it
  stays, so CI, which passes none, builds as it did, and a build with it and one without share the Maven step's cache.
  A change to `with-build-ca.sh` runs Maven again, as a change to the sources does.
- **Nothing else needs it.** The runtime stage's `apt-get` uses Ubuntu's plain-HTTP mirrors, the `tools` stage fetches
  nothing, and Docker pulls the images with the host's own trust store.

### The Stand-In Sign-In Provider

The smoke stack signs in through a real OpenID Connect provider, a throwaway Keycloak, as well as with passwords.
`docker/smoke-test.sh` adds the overlay `docker/tests/compose.signin.yaml`, which:

- **runs Keycloak 26.7.5** (`quay.io/keycloak/keycloak`) in development mode, which imports the realm `healdan` from
  `docker/tests/keycloak/healdan-realm.json` each time its container starts. The realm has a confidential client
  `healdan` that requires PKCE `S256` and puts the person's groups in the ID token's `groups` claim, the groups
  `healdan-users` and `healdan-other`, and five people: `sso-user`, `sso-helper`, `sso-helper2` and `sso-unlink` in
  `healdan-users`, and `sso-outsider` in `healdan-other`. Their passwords are throwaway ones, in the realm file.
  `sso-helper2` is the helper's stack test's (step 5d), so step 5e disabling `sso-helper` doesn't touch it, and
  `sso-unlink` is `admin-signin.spec.ts`'s alone.
- **publishes it on `127.0.0.1:18180` only** (`SMOKE_KEYCLOAK_PORT` changes the port). Keycloak names itself
  `http://keycloak:8080` in its discovery document and tokens, the address the app reaches it at on the stack's
  network. `test-signin.sh`'s `curl` sends that name to the published port with
  `--connect-to keycloak:8080:127.0.0.1:18180`. The smoke test waits for its health in step 1, through the
  container's health check, since Keycloak answers it on its management port, 9000, which isn't published.
- **sets Healdan up to use it.** It sets `HEALDAN_SIGNIN_ALLOW_HTTP=true`, as Keycloak's address is plain HTTP, and
  the provider's issuer, client id and secret in `HEALDAN_SMOKE_SIGNIN_ISSUER`, `HEALDAN_SMOKE_SIGNIN_CLIENT_ID` and
  `HEALDAN_SMOKE_SIGNIN_CLIENT_SECRET`. With all three set, and the smoke overlay's `HEALDAN_SMOKE_FIXTURE=true`,
  which ties the step to the smoke test's stack, the `smoke-signin` setup step adds the provider `smoke`,
  linking by email, maps `healdan-users` to a new group `Smoke SSO`, makes a local account `sso-user` with
  Keycloak's `sso-user`'s email and a password, so the first sign-in links it, and sets `signin.recheck.minutes` to
  `0`, so a device token is checked with Keycloak on every request. Production never sets these variables, and
  without all four the step does nothing.

Step 5e times itself, and step 1 prints how long Keycloak took to start, by its own log. Step 5d's
`StackProviderSignInTests` signs in through it too, as the helper does (see
[The Helper's Stack Tests in the Image CI](../continuous-integration/#the-helpers-stack-tests-in-the-image-ci)).

### The Stand-In S3 Server

The smoke stack keeps a Store's files in a real S3 server, a throwaway Garage, as well as in Original's folder.
`docker/smoke-test.sh` adds the overlay `docker/tests/compose.storage.yaml`, which:

- **runs Garage v2.5.0** (`dxflrs/garage`), a single node set up by `docker/tests/garage/garage.toml`, with fixed test
  values. Its data is in a volume of its own, so step 8's restart keeps the objects, as the app's volumes keep the
  rows.
- **sets it up before the app starts.** A one-shot `busybox:1.37` service, `garage-setup`, shares Garage's network
  and runs `docker/tests/garage/setup.sh` against Garage's admin API, as Garage's image has no shell: it applies the
  one-node layout, imports the fixed test key, and makes the bucket `healdan-smoke` and allows the key on it, each
  only if it isn't done, as step 8 runs it again on the kept volume. The app waits for it to finish, and step 1
  prints how long Garage took to start and be set up.
- **publishes Garage's S3 API on `127.0.0.1:13900` only** (`SMOKE_GARAGE_PORT` changes the port), for
  `test-storage.sh`'s `curl`, which reads the bucket with `--aws-sigv4`. The app reaches Garage at
  `http://garage:3900` on the stack's network, an address the endpoint rule allows, as it's private.
- **sets Healdan up to use it.** It sets `HEALDAN_SMOKE_STORAGE=true`, and Garage's endpoint, region, bucket, access key
  and secret in `HEALDAN_SMOKE_S3_ENDPOINT`, `HEALDAN_SMOKE_S3_REGION`, `HEALDAN_SMOKE_S3_BUCKET`,
  `HEALDAN_SMOKE_S3_ACCESS_KEY` and `HEALDAN_SMOKE_S3_SECRET`. With them, and the smoke overlay's
  `HEALDAN_SMOKE_FIXTURE=true`, the `smoke-storage` setup step adds the encrypted S3 backend `Smoke Garage`, with the
  prefix `healdan/`, through the same add the Admin app's Backends uses, and confirms its recovery key. It then makes
  the Store `Smoke Cloud` on it, readable by Everyone as `Smoke` is, with matters 1.2 and 1.3, and sets
  `storage.sweepSeconds` and `storage.retestSeconds`, which have no screen, to 5, so the checks wait seconds, not
  minutes. Production never sets these variables.

Step 5f runs `test-storage.sh`, which stops and starts Garage itself, and step 8 runs it again with `after-restart`.
It needs curl 8.0.0 or later: only from 8.0.0 does `--aws-sigv4` send the `x-amz-content-sha256` header, without which
Garage refuses a request. Step 5f prints how long it took. The first read to meet the outage waits about 20 seconds
for the S3 client to give up, and later reads fail at once, as they would on a server.

### Two Smoke Tests at Once

`docker/smoke-test.sh` runs its stack as a Compose project of its own, `logicaldoc-smoke`, which names the stack's
containers, volumes and network, and publishes the app, Keycloak and Garage on `127.0.0.1` ports `18080`, `18180` and
`13900`. CI uses those. A second run on the same machine, such as another Claude session's, gives itself another
project name and three other ports:

```bash
SMOKE_PROJECT=smoke-b SMOKE_PORT=28080 SMOKE_KEYCLOAK_PORT=28180 SMOKE_GARAGE_PORT=23900 docker/smoke-test.sh
```

- **The project's name is lowercase letters and digits joined by `-` or `_`.** It also names the image the run
  builds, `<project>:local`, unless `LOGICALDOC_IMAGE` names one, so a second run's build doesn't retag the image
  that the first run's step 8 starts its app from again. The image stays after the run, so
  `SMOKE_PROJECT=<project> SMOKE_BUILD=0 docker/smoke-test.sh` runs the tests again without building it, and says
  when it was built, and `docker image rm <project>:local` removes it. With `SMOKE_BUILD=0` and no such image, it
  refuses: `docker compose build` tags `logicaldoc-community:local`, which `LOGICALDOC_IMAGE` has to name.
- **It claims the project and its ports before it builds anything,** with a container, `<project>-claim`, which
  Docker makes only once, so of two runs started together one gets it. The claim holds the three ports through the
  build and stops just before the stack takes them, and it keeps the project claimed until the run removes its stack.
  The run sets its exit trap only once it has the claim, so a run only ever removes the stack it made.
- **It refuses a claimed project,** which is another run's, possibly still building, or was left by a run stopped
  before it could remove its stack. Once no run is using it,
  `docker rm -f <project>-claim && (cd / && docker compose -p <project> down -v --remove-orphans)` removes it: from a
  folder with no `compose.yaml`, Compose needs only the name. It also refuses a project that has containers or volumes
  and no claim, which is another stack, such as a development stack, and offers no command to remove it.
- **It refuses a port setting that isn't a number from 1 to 65535, and a port something already answers on,** such as
  another run's stack or claim. It names every setting to change at once.
- **The builds take turns at Maven.** The `Dockerfile`'s Maven cache mount is locked, as each build deletes the
  reactor's own artifacts from it when it ends. A second build waits there for the first, unless it builds the same
  files, which BuildKit builds once for both.
- **Step 5d builds the helper's tests in the checkout,** so two runs from one checkout can't both set
  `SMOKE_HELPER_TEST=1`. Runs from separate worktrees can.
- **Each run that sets `SMOKE_RESULTS` names a folder of its own.** The script refuses one that holds anything.

In two runs side by side on a Mac, each stack used up to about 2 GB of Docker's memory, besides step 9's browser
container.

### PostgreSQL's Log

A statement PostgreSQL refuses is an `ERROR` line in its own log, whatever the Java around it caught, and some of
LogicalDOC's code catches failures and says nothing. So after step 7, and again after step 9, `docker/smoke-test.sh`
reads the `db` service's whole log (`check_db_log`) and compares each `ERROR` line, with the first line of the
statement PostgreSQL logged after it, to the patterns in `docker/tests/db-log-expected.txt`:

```text
PostgreSQL's log, steps 1 to 7: 62 lines read, 0 ERROR lines, 0 expected and 0 unexpected
```

- **The list** holds what may appear, each pattern with its reason. It's empty today. Nothing Healdan does in the
  ordinary way may be on the list: a line no pattern matches is a finding, not a pattern to add.
  A line's `DETAIL`, which can quote a row's values, is left out.
- **A line no pattern matches fails the run.** After how many lines each pattern matched, the check
  prints each unexpected line, the first 50, with the first line of its statement:

  ```text
  PostgreSQL's log, steps 1 to 7: 70 lines read, 1 ERROR lines, 0 expected and 1 unexpected
    unexpected, which fail the run:
      2026-11-20 17:05:43.256 UTC [107] ERROR:  relation "hd_no_such_table" does not exist at character 21 STATEMENT:  select hd_name from hd_no_such_table where hd_id = 1
  FAIL  PostgreSQL's log, steps 1 to 7, has no ERROR line but those docker/tests/db-log-expected.txt expects (17:05:43 UTC)
  ```

  The statement is the place to start: find the code that sent it, and put it right there.
- **It fails too** when it can't read the log, when the log is empty or isn't PostgreSQL's (it has no `database
  system is ready to accept connections`), and when the list can't be read, so a clean log is one it read.

The start-up tool asks whether a table exists with `to_regclass`, never by reading it, so a start leaves no `ERROR`
line.

### When a Smoke Check Fails

The server's warnings go to its own log, `repository/logs/dms.log` in the repository volume, not to the container's
output. So when a check fails, or the script stops early, `docker/smoke-test.sh` prints the server's log before it
removes the stack. It's at the end of the script's output, after `SOME CHECKS FAILED` when a check failed, and in CI
at the end of the `Smoke test` step of the `Test (amd64)` or `Test (arm64)` job:

- **The app container's last 150 lines of output:** the entrypoint, the init tool and Tomcat's start.
- **Keycloak's last 40 lines of output,** for the stand-in sign-in provider.
- **Garage's last 40 lines of output, and its setup's,** for the stand-in S3 server.
- **PostgreSQL's last 100 lines of output,** the `db` service's log.
- **The run's warnings and errors from `dms.log`,** the last 200 lines of them. Each keeps its exception's message
  and `Caused by` lines, without the stack frames.
- **The last three API requests that failed with a `500`,** with their stack frames (80 lines each at most), which say
  where in the server they failed. A request whose client went away before its answer was sent isn't one: the API
  logs it in one line at info, with its frames at debug, and the dump skips one that an older server logged as a
  failure.
- **`dms.log`'s last 40 lines.**
- **The requests Tomcat took 2 seconds or more to answer,** from [its access log](#the-access-log), the last 40 of
  them, after a line that counts the log's requests. When step 9 was the first step to fail, only that step's: a
  browser test that waited on a request finds it there with its time, or learns that the server answered at once or
  not at all. Otherwise the whole run's, which has slow requests of its own (a start's first pages, the previews,
  step 5f's outage): a step that failed earlier may have broken the stack for step 9 too.

When a browser test in step 9 fails, `docker/tests/test-web.sh` also prints the page of each failed test as Playwright
saw it (its `error-context.md`), before the container that ran them goes. It's in the step's output, after the line
that names the failed tests.

`dms.log` and the access log cover the whole run. Step 8 replaces the container but keeps the volume, so its restart
doesn't lose the earlier steps' lines. Every `FAIL` line ends with its time in UTC, and the smoke stack logs in UTC,
so the logs' lines from around a failure are easy to find.

### The Access Log

The image's Tomcat writes no access log (`docker/server.xml` has no `AccessLogValve`), so on a server nothing records
each request. The smoke stack's does, so that a failed run can say whether a request reached the server, when, and
how long the answer took:

- **`docker/smoke-test.sh` makes the stack's `server.xml` from the image's own** (`smoke_server_xml`): it reads the
  file out of the image it tests and adds two valves to its `Host`. `docker/tests/compose.accesslog.yaml`, an overlay
  only the smoke test adds, mounts the result over the image's. So the stack still runs the `server.xml` the image
  ships, the two can't drift, and `docker/server.xml` stays as it is. The overlay's mount is the one place that
  names Tomcat's folder: the script reads the image's file there, and stops when the image's `CATALINA_HOME` isn't
  that folder.
- **The file is `docker/tests/.smoke-<project>.server.xml`,** in the checkout, which a Docker engine in a VM shares
  as the stack mounts other files from it, where the temporary folder may not be shared (Colima shares only the home
  folder). `docker/tests/.gitignore` leaves it out, and the run removes it at its end.
- **The log is `repository/logs/access.log`,** beside `dms.log` in the repository volume, which step 8's restart
  keeps. Tomcat writes a request's line when its answer ends, and the log is unbuffered, so a failed run reads every
  request answered so far.
- **A line is one request:** its start and end (UTC), the client's port, the thread that served it, the method, the
  path with its query, the status, the bytes sent and the time taken in microseconds. Tomcat ends a path that has no
  query with `-`. Requests on one connection share a client's port.

  ```text
  2026-11-20 07:15:02.123 07:15:02.180 rp=51234 http-nio-8080-exec-7 GET /api/v1/me- 200 412 57012us
  2026-11-20 07:15:02.201 07:15:02.215 rp=51234 http-nio-8080-exec-3 GET /api/v1/users?q=web 200 388 13544us
  ```

- **A request still being served after 10 seconds is reported while it runs.** The second valve, Tomcat's
  `StuckThreadDetectionValve`, writes a warning to the app's output with the request and its thread's stack, and
  another when it ends. So a request the access log has no line for is one Tomcat never had, or one it warned of.
- **Step 2 checks that the log is written in that form,** and step 8 that it still begins with the first start's
  first request, so a run that needs the log finds it.

A stack started by hand has no access log. To give it one, make the file as `smoke_server_xml` does and add the
overlay with `SMOKE_SERVER_XML` naming the file.

### What a Failed Run Keeps

What the script prints is the end of each log. With `SMOKE_RESULTS=<folder>`, a run that fails also keeps what
can't be printed, in that folder:

| In the folder | What it is |
|---|---|
| `logs/` | the server's logs folder, whole: Tomcat's [access log](#the-access-log) (`access.log`), `dms.log` and the files it rolled over into (`dms.log.1` to `.5`, the higher the newer), and each log a task writes of its own, such as the Indexer's `indexertask.log`, whose lines `dms.log` doesn't get |
| `app-output.log` | the app container's whole output, where Tomcat's own warnings go, a request still being served after 10 seconds among them |
| `e2e-results/` | when a browser test failed: a folder for each failed test, with its `trace.zip`, its screenshot (`test-failed-1.png`) and its `error-context.md` |

LogicalDOC's `log.xml` keeps five rolled-over files of 5 MB each, so a run whose `dms.log` grew past about 30 MB has
lost its first lines. `app-output.log` is the container step 8 started; the first one's output is gone with it.

```bash
SMOKE_RESULTS=/tmp/smoke-results docker/smoke-test.sh
```

- **The folder is empty or not there yet, in a folder that is there and that Docker can mount.** The script refuses
  one that holds anything, so nothing in it is another run's, and makes only the folder named. It checks Docker can
  mount the folder it's in by making a file there that a container has to see: a Docker engine in a VM sees only the
  host's folders it shares (Docker Desktop's `/Users`, `/private`, `/tmp` and `/var/folders` by default, Colima's
  home folder only). A run that passes keeps nothing, and leaves no folder it made. `docker/tests/lib.sh`'s
  `results_folder` and `results_finish` hold these rules for both scripts.
- **A trace is Playwright's record of one test:** every action with the page before and after it, the console, and
  each request the page and the spec made, with its times and its answer. Open it with
  `npx playwright show-trace <folder>/trace.zip` in `healdan-web/web`, or drop it on
  [trace.playwright.dev](https://trace.playwright.dev), which reads it in the browser and sends it nowhere. Playwright
  records a trace for every test and keeps only a failed one's (`trace: 'retain-on-failure'` in
  `playwright.config.ts`).
- **A request the page waited on is in both.** The trace has when the browser sent it and whether an answer came; the
  access log has when Tomcat began to serve it and for how long. A request in the trace with no line in the access
  log was never answered: it didn't reach Tomcat, or Tomcat was still serving it when the run ended, which
  `app-output.log` then has a warning of if it ran 10 seconds.
- **`docker/tests/test-web.sh` takes `WEB_RESULTS=<folder>`** for a run by hand, on the same terms: empty or not
  there yet, in a folder that is and that Docker can mount, each failed test's folder copied into it, and no folder
  left by a run that passes. It makes the folder just before the browsers' container starts. The smoke test sets it
  to `e2e-results` in its own folder.
- **The browser tests run 30 minutes at most.** `test-web.sh` then stops Playwright as Ctrl-C does, so it ends its
  tests and the results are still copied, and says so. A run in CI takes about 8 to 11 minutes, and a hang would
  otherwise run until the job's limit cancelled it, with nothing kept.
- **In CI** the image workflow sets `SMOKE_RESULTS` and uploads the folder when the smoke test fails (see
  [The Smoke Test's Results in the Image CI](../continuous-integration/#the-smoke-tests-results-in-the-image-ci)).
- **Everything in it is the smoke stack's:** invented documents, and accounts whose passwords are in this
  repository. The access log has each request's query, which on this stack is test data too.

## The Web Apps' Tests

The apps in `healdan-web/web` have two kinds of tests, apart from Maven ([The Web Module's
Tests](#the-web-modules-tests) are Maven's). [The Web App](../the-web-app/) says how the code is laid out.

- **Unit tests,** run by `npm test` in `healdan-web/web`. Vitest and Testing Library run each package's and each
  app's tests (`vitest.config.ts`'s projects, `apps/*` and `packages/*`): each `packages/ui` component, the shell's
  own, each of the User app's views against a small fake API typed from `openapi.yaml`, the Admin app's against its
  own (`apps/admin/src/test/fakeApi.ts`), and the string catalogue's mapping of the API's problem codes. Every
  component and view also gets an axe check for accessibility, which can't check
  colour contrast under jsdom, so `tokens.test.ts` checks it from the colours. Node's own test
  runner tests the build's scripts: `scripts/check-dist.test.mjs` gives `check-dist.mjs` builds of each app that pass
  and builds that fail, the Admin app's code in a User app's file or PDF.js in an Admin app's build among them, and
  `scripts/workspace.test.mjs` checks the workspace's settings: that `.npmrc` sets `ignore-scripts` and
  `save-exact`, that `.nvmrc` names the Node that `healdan-web/pom.xml` downloads, that every app has its own type
  check, and that ESLint refuses an app's import of another's code. `scripts/file-kinds.test.mjs` reads
  `healdan-core`'s `FileKinds.java` and the string catalogue, and fails unless `FileKinds.BY_NAME`, the order the
  server sorts File Type by, is the File Type filter's names A to Z, which is the order the browser sorts a one-page
  list by. CI runs them in the `Web` check.
- **Browser tests,** Playwright's specs in `healdan-web/web/e2e/`, in Chromium and WebKit, one browser after the
  other. `WEB_BROWSERS` (the smoke test's `SMOKE_BROWSERS`) runs them in one, `chromium` or `webkit`, and
  `WEB_SKIP_A11Y=1` (`SMOKE_SKIP_A11Y=1`) leaves out the accessibility specs, the files whose names end in
  `a11y.spec.ts`; a pull request's image CI runs each browser on one architecture, and, unless it changes the web apps, the
  accessibility specs in Chromium alone (see [Step 9's Browsers in the Image
  CI](../continuous-integration/#step-9s-browsers-in-the-image-ci)). `docker/tests/test-web.sh` runs them in
  Playwright's Docker image, `mcr.microsoft.com/playwright:v<version>-noble`, where `<version>` is the
  `@playwright/test` version in `package-lock.json`, so the image's browsers are the ones that version expects.
  The script copies the workspace in without `node_modules`, installs its packages inside the container, and
  runs the specs against `BASE`. They sign in as `webuser`, whom the `smoke-web-user` setup step makes on a stack
  with the smoke overlay (its password is `SmokeWebUserSeed.PASSWORD`), through `helpers.ts`' `signIn`, which signs
  in as someone else when a spec names them, and do not depend on anything an earlier smoke step left. They check
  that a link into the app, and a doc # link with its version (`/app/doc/<n>.1`, for a document `signin.spec.ts`
  files through the API first), followed signed out, come back to their page after signing
  in, that signing in lands on **Recent Documents**, and **Sign Out**. `finding.spec.ts` files three documents into
  matter 1.1's **Documents** folder through the API with a device token, under a word unique to the run, and then,
  through the page: opens the matter by its number in the Matters scope, adds it to My Matters and opens it from the
  tree, finds a document by that word and by its `#`, filters by **Picture** after reading the counts the panel shows
  (**Picture, 1** and **Other, 2**), and copies a document's link and follows it. It also finds a document by the value
  of a Text property: it signs in as the stack's administrator to add a Class of the run's own and a Text property
  limited to it, both of which its `afterAll` removes. The Indexer reads new documents into the index every 30 minutes, so `smoke-test.sh` sets it to every 5 seconds in
  `context.properties` and restarts the app at the start of step 9. Step 9 is the last, so that no other step runs with a fast Indexer, which would read storage document C through Garage and fill the read cache that step 8 checks it never did. The spec asks again until the document shows. Run by hand, `test-web.sh` has no such setting: make it yourself (`sed -i` the `schedule.delay.IndexerTask` and `schedule.interval.IndexerTask` lines of the conf volume's `context.properties` to `5000` and restart the app) and set `HEALDAN_INDEXER_FAST=1`, which only silences the script's warning, or `finding.spec` waits 80 seconds for a document the index doesn't have and fails. WebKit has no
  permission to read the clipboard, so the spec keeps what the page passes to `navigator.clipboard.writeText` on
  `window` and reads the link from there; Chromium's real clipboard is read as well. `working.spec.ts` files a one-page
  PDF into the same folder, and through the page selects it, presses Space and waits for Quick Look to draw page 1 of 1
  (dark pixels in the canvas), then checks that the page saw no `securitypolicyviolation` event and logged no policy
  error, which is how a change to PDF.js's settings or its version is caught under `AppServlet`'s policy, and that Esc
  gives the focus back to the row. It also files an `.eml` with an HTML body, a tracking picture on a host under `.invalid`, a link and a PDF attached, and through the page opens it in Quick Look: the body renders in its frame, no request reaches the tracker until **Show Pictures** and one does after, the link opens a page of its own with no `opener`, and **Save to Matter** on the attachment makes its chip show the new doc #. A download, of a document from its details and of an attachment from its chip (and `keyboard.spec.ts`'s, by keys), goes through `helpers.ts`' `downloadBy`, which waits for the browser's download and for the server's answer to that address to be `200`, and checks the page doesn't say something went wrong (the app takes a page that loads in the frame for a refusal, so each browser must report none for a file), and the document's saved bytes are compared with what was filed, in both browsers. The name alone proved nothing: while the app's download was a link with the `download` attribute, WebKit sent its request with the session's cookie but with no `Sec-Fetch-Site` header, the web session's route answered `401`, and WebKit saved the refusal under the document's name, so the spec passed on the name while every download in WebKit failed, in Safari too (the engine a Mac ships sends the same request). Playwright reports no response for such a link's request, and couldn't read WebKit's copy of the file in the container; it does both for the hidden frame's navigation the app uses now (see [Working with a Document](../the-web-app/#working-with-a-document)). A second test answers the document's download itself with a `503 storage-unreachable` problem (Playwright's `route.fulfill`, as a stack whose storage is down serves no other test) and checks that the page says the files are unavailable, in the catalogue's words, and that no file is saved. A third ends the page's session under it (the page itself sends `DELETE /v1/session`) and clicks **Download**: the frame's request is answered by the server's own `401`, the answer WebKit once saved, no file is saved, and the app shows its signed-out page. It files a text file too, and with the page showing its details checks it out and saves a snapshot to it through the API, with the device token, as the helper does after Open in App. After each, once the page has every answer it asked for, it fires `focus` on `window`, as coming back from Excel to the browser's window would, and waits for the details' **Check-Out Info** to name the token as its **Computer**, and the row's marker to say **Checked out by you**, then for the details to show **Version 1.1**, and the **Versions** tab version 1's row with **Latest 1.1** beside it. `filing.spec.ts` drops three files on the folder's list (Playwright can't drag real ones, so it dispatches `dragenter`, `dragover` and `drop` with a `DataTransfer` built in the page), one of them an `.eml` the matter already holds, and checks that the tray says **Already in this matter as #**, that the other two are filed and show in the list, and that one file dropped on a row and saved as **Version 2** is version 2.0 of that document. `organising.spec.ts` files six documents and makes two folders through the API, all inside the specs' shared `E2E` folder, adds the matter to My Matters, and through the page: makes a folder with **New Folder**; renames a document in place with F2, where another extension is refused beside the field and Esc leaves the name alone; moves a document with **More › Move To…**; drags two selected rows onto a folder in the tree (dispatching `dragstart` on the row and then `dragenter`, `dragover` and `drop` with one `DataTransfer` built in the page, so the row's own `dragstart` fills what the drop reads) and checks the folder lights up; and deletes two with the question, which it cancels first (the focus back in the row), then confirms. It needs the smoke fixture's Everyone group to hold the Rename, Move and Delete permissions, which the `smoke-organising` seed step gives it after `smoke-fixture`. `folders.spec.ts` makes its own folders inside `E2E` through the API and renames them: by F2 in a list, where a taken name is refused beside the field and the tree follows; from the tree's ⋯ and from the ⋯ beside the open folder's name, where the heading, the tree and the breadcrumb follow; by right-click › Rename on a list row; and once by keyboard alone. It also moves folders, in a folder of its own inside that one: by the dispatched drag events onto a folder of the tree (which lights up), by **Move To…** (whose picker greys out the folder itself and **Move Here** with its reason, **Already there**), once by keyboard alone (Tab, the arrow keys and Enter, to the picker's last choice), by a pointer's own drag of one tree folder onto another (Playwright's `dragTo`, from the start of the folder's name, as the middle of a long one is under the row's ⋯), and out of the matter into matter 1.4, **Second Matter**, which the `smoke-second-matter` seed step makes: the question names the matter and what its documents will take, **Cancel** leaves the folder, **Move** moves it, and a document in it then shows matter 1.4 through the API. It also checks that `webuser`, who isn't an administrator, sees Rename, **Move To…** and Delete greyed out on matter 1.1's top-level Documents folder, and that F2 and Delete there show their notes. Afterwards the script signs in with `curl`, as
  the sign-in page does, with `POST /api/v1/session`, which must answer `200`, so a failed sign-in says so, and checks
  that the web session refuses a cross-site
  sign-out and one without the `X-Healdan-Client` header, and still answers `GET`s, then that the Admin app answers
  `webuser` `403` at `/admin/`, and a signed-out request for `/admin/assets/x.js`, a name that stands for any of its
  build's files, anything but `200`; each `curl` has `--max-time 30`. Playwright stops after 10 failures
  (`maxFailures` in `playwright.config.ts`), so a stack that came up healthy but broken fails step 9 in minutes rather
  than the job's timeout.
  - `trash.spec.ts` checks the Trash (folders and Trash spec §7). It makes two folders, each with a document, and two documents
    of their own, in a folder inside `E2E`, and through the page: deletes a folder from the menu a right-click opens (the
    question says what it holds) and presses **Undo** on the toast, which puts the folder and its document back; deletes it
    again, opens **Trash** from the left pane, selects its row and presses **Restore**, and follows the toast's **Open** to
    the folder it went back to; deletes another and removes it with **Remove…**, whose question says an administrator can
    restore it for the days the administrators set, and checks through the API, with a device token of the smoke stack's
    `admin` (`ADMIN_PASSWORD`, which `test-web.sh` passes: the stack's published password), that the Removed view lists it
    with who removed it and when it is destroyed, and that `webuser` is refused the view; and deletes two documents and
    empties the Trash (**Cancel**, which has the focus, removes nothing), which then says **Nothing in the Trash.**
  - `keyboard.spec.ts` walks rows 3 to 11 by keyboard alone: rows 3 to 9 of M6's manual acceptance, then rows 10 and 11
    of its own, for folders and the Trash. After the sign-in page it presses keys (`page.keyboard`) and never clicks. A
    control is reached by Tab (`tabTo` in `helpers.ts`, which presses Tab until the control has the focus and fails after
    a bound). Not every walk starts where the page does: `focus()` starts a step
    at a row, which Tab and the arrow keys reach (row 4 proves Tab gets into the list), at a column header (Shift+Tab and
    the arrow keys reach it from a row), and at a menu item once Enter has opened the menu (its first key is ArrowDown),
    and some `tabTo` walks start from the folder's star, the search box or an attachment's **Preview**, each with a comment
    saying why. Those reaches by Shift+Tab and the menus' arrow keys aren't themselves walked. It files its own documents
    and an email into a folder of its own, inside `E2E`, a folder of Documents that this spec, `organising.spec.ts` and
    `a11y.spec.ts` share so they add no row to Documents' own list (where `filing.spec.ts` and `working.spec.ts` look for
    their documents, among the first rows the list draws). It walks:
    - **Row 3:** `/` to the search box; a suggestion chosen with the arrow keys (typed again until the Indexer has read the
      document, as the box asks once for words that settle); a `#` and `#n.N`; a matter number in the
      Matters scope, picked from the scope menu; a word search and its results; the funnel, Filters and a tick.
    - **Row 4:** Tab into the list, and each column sorted from its header by Enter, both ways (A to Z or smallest first
      at the first press, but **Edit Date** newest first). Then the columns by keys: the arrow keys from a row to the
      headings, whose focus is the heading's name; Shift+F10 for a heading's menu and its **Resize Column** (three
      arrows widen the column 30 pixels, and Enter ends the resize with the focus back on the name); Tab from a row to
      the **Columns** button, Enter for its panel, Tab into its columns, the arrows and Space to show **Client**, **Move
      Up**, and Esc, with the focus back on the button; and **Reset Columns**, which End reaches in a heading's menu.
    - **Row 5:** Space, the arrow keys and Esc in Quick Look, and docking the reading pane.
    - **Row 6:** an email in Quick Look, **Show Pictures**, **Save to Matter**, and Enter on the saved attachment, with the
      notice asserted.
    - **Row 7:** Enter to open in the app, **Download** (the download event asserted), **Check Out** and **Release**
      (the details' **Check-Out Info** coming and going), and **Edit Properties**, reached by Tab through the tab strip,
      with Enter to save and Esc to cancel.
    - **Row 8:** **Upload** by Enter, and Option-Enter for the form that comes first.
    - **Row 9:** **New Folder**, F2, **More › Move To…** and Delete, each with where the focus lands asserted.
    - **Row 10:** Delete on a folder row and Enter in the question; F6 to the toast (the region of notifications takes
      the focus, and Tab goes on to **Undo**) and Enter on **Undo**; Delete again, the **Trash** entry at the foot of the
      left pane by Tab, a row of the Trash by the arrow keys, and **Restore** in the details by Tab and Enter.
    - **Row 11:** Delete on a folder of the left pane's tree (Tab to the tree, the arrow keys and Right to open a folder),
      Enter in the question, and where the focus lands asserted: on the remaining row of the open folder's list, by name. Row 10 ends by asserting that the Trash leaves the focus on a row of its list, or the list itself.

    It leaves out **Copy Link**, as headless browsers' clipboards differ between engines (`finding.spec.ts` covers it), and
    row 9's move into another matter, which `folders.spec.ts` covers into matter 1.4 (a move into Smoke Cloud would
    write through Garage after step 8 has checked its read cache). A step that can't be done by keys is a bug in the
    app.
  - `context-menu.spec.ts` checks the right-click menus. It files three documents and makes two folders through the API,
    in a folder of its own inside `E2E`, adds one of the documents to Favorites and the matter to My Matters (the move
    picker lists My Matters), and through the page: renames a document from the menu a right-click opens on its row, which
    selects the row first; opens the menu with Shift+F10 on the focused row, closes it with Esc (the focus back in the
    row) and moves the document with **Move To…**, by keys; and removes the favorite from its menu in **My Favorites**.
    Afterwards it removes the bookmark, if a failed run left it, and takes the matter out of My Matters again.
  - `favorite-names.spec.ts` checks a favourite's own name. It makes a folder of its own inside `E2E` through the API,
    and through the page adds it to **My Favorites** with its star, checks the favourite's tooltip says what it is and
    where (the folder's name and matter 1.1), renames it from its menu with **Rename Favorite**, Enter and a new name,
    and checks the new name in **My Favorites** and through the API, the tooltip unchanged and the focus back on the
    favourite, then gives it the folder's name back with **Use Original Name**. Afterwards it removes the bookmark,
    if a failed run left it; the folder stays.
  - `checked-out.spec.ts` checks **Checked Out to Me** and releasing another computer's check-out. It files a `.docx`
    with a device token, in a folder of its own inside `E2E`, and checks it out for Word with that token, as the
    helper does when Word opens it. Through the page it opens **Checked Out to Me** from its entry, and checks the
    row's **Computer** (the token's name, and Word) and that the entry's badge equals the list's row count (the
    list's `aria-rowcount`, as other runs may have documents checked out to `webuser`). It then opens the warning with
    **Release…**, checks that **Cancel** has the focus and cancels, the document still checked out on the token's
    computer, then releases it with **Release Document** and checks that the row leaves the list, that the badge
    drops by one, and that the token's save with `ifHeld: true` is then `409 not-held`, as the computer's next save
    would be. Afterwards it releases the document, if a failed run left it held, and signs the token out.
  - `helper-save.spec.ts` checks the helper's Save page (see [The Helper's Pages](../the-web-app/#the-helpers-pages)).
    It signs a page in as the helper signs its web view in, with a device token of its own and the handover's two
    calls (`helpers.ts`' `handOver`), and opens `/helper/save` with a name and two formats in its address, which the
    page reads with no helper to talk to. It checks the page asks for that name and the first format, shows the
    left pane's places with nothing of the User app's own (no Trash, Checked Out to Me or menus), keeps **Save** off
    until matter 1.1's Documents folder is opened from **My Matters**, turns it off again, with the helper's own
    words for it, while the name holds a `/`, and then, after **Save**, holds one `save`
    message in `window.healdanHelper.sent` with that folder, the name and the format, and has ended its own session.
    Before **Save**, another page of the same browser goes to `/app/` and lands on the sign-in page, as the
    handed-over session is no session there. Axe runs on the page with Documents open, in the light theme and the dark one. In a window
    of 1100 by 700, about the helper's, Tab brings **File Format**, the form's last field, above the foot, and the
    form's own scroll, taken to its end, shows it whole with room under it. `/helper/save` is `401` to a browser with
    no session and to one signed in at the sign-in page. It adds matter 1.1 to `webuser`'s **My Matters** only if it
    wasn't there, takes it out again afterwards, and revokes its token. The address's comma between the formats is
    written `%2C`, as a handover's `to` takes no comma.
  - `helper-open.spec.ts` and `helper-properties.spec.ts` check the helper's Open and Properties pages the same way. Open: a document of the
    spec's own is found by its doc # in the search and sent as one `open` message, for editing when its kind is in the
    request's `editable` extensions and read-only when it isn't. Properties: **Author** is emptied and saved, the API holds
    the change, the page sends one `saved`, and the Author is put back. Axe runs on each page, in both themes.
  - `a11y.spec.ts` runs axe on each main view in the light theme and again in the dark one (a browser context with
    Playwright's `colorScheme`, signed in once per theme): Recent's four lists, **Checked Out to Me** with a document
    the spec checked out on its token, and the warning before releasing it (closed with Esc, so nothing is released), a
    matter, a folder with details (its toolbar buttons all one height, and a document the spec checked out through the
    API, and releases at the end, whose row shows its marker and is 34 pixels high, as a free row is), the properties
    form, alone and with Author's list of people open (Author emptied first, so the list opens when the people come;
    then, with someone picked, Esc closes the list and leaves the form open), that document's details with its **Check-Out Info** and the
    **Versions** tab, closed and with version 1 opened (the spec saves the document a second time before it checks it
    out, so 1.0 is under 1.1), a heading's menu and the **Columns** panel, with a column of **More Columns** shown (and the
    **Columns** button drawn as the toolbar's **More** is, its background, border, corners and colour, in each theme),
    Filters (with one in use, and
    while the counts are held open with `page.route`, since busy states keep AA contrast and the last answer's counts
    must stay, never zeros), the list while it is asked for again, the filing tray and the File Documents form, alone
    and with Author's list open in it (Author emptied first; Esc then closes the list and leaves the dialog open), the
    rename field, the delete question, the Help menu, the delete question for a folder with its line of what it holds, the toast
    with **Undo**, the move picker for a folder with its greyed choices, the question before a folder leaves its matter, the Trash
    with an item and with it selected, its **Remove** and **Empty Trash** questions and the empty Trash, search results for a word with their Filters (Title keeps 200
    pixels, and text that doesn't fit ends in an ellipsis), the search box's suggestions for the smoke fixture's matter
    with the whole page around them (and that their layer covers the window and the list starts under the field,
    `expectListUnder`), a document's page, Quick Look on a PDF and on an email, the
    reading pane, New Folder, More and Move To… (a matter's client starts clear of it, drawn smaller), the person menu,
    Signed-in Devices (whole in its dialog, with no sideways scroll, every Revoke inside it and a name of at most two
    lines at 1280, and again at 768) with the Revoke question and its refusal (and a real revoke, whose focus must stay
    in the dialog), at 768 × 1024 the folded top bar with the left pane, the empty region and the details opened over
    the list, and last the signed-out screen (the session is ended with `DELETE /api/v1/session` from the page). Colour
    contrast is checked here, as jsdom can't. axe-core is the workspace's own development dependency: `e2e/axe.ts` reads
    its file from `node_modules` and runs it with `page.evaluate`, which the browser's debugging protocol does and the
    page's Content-Security-Policy doesn't govern, so the policy stays as the app ships it. No spec turns it off:
    `addScriptTag` with the source in it would be blocked by `script-src 'self'`, and `bypassCSP` would test a page the
    app never serves.
  - `admin-access.spec.ts` checks the way into the Admin app (Admin app spec §6.1, §6.2 and §6.4). It follows
    `/admin/?x=1` signed out, signs in as the smoke stack's `admin` (`ADMIN_PASSWORD`) and checks it comes back to that
    address, with the Dashboard; reads the build's entry script from that page, under `/admin/assets/`, and checks
    the administrator gets it with `Cache-Control: private`; finds **Admin** just before **Sign Out** in `admin`'s
    person menu in the User app, which opens the Dashboard, and not in `webuser`'s; finds **Open Healdan** in `admin`'s
    person menu in the Admin app, which opens the User app; checks that
    `webuser` gets `403` at `/admin/` and the no-access page, with **Open Healdan** to `/app/`, passing axe, and for
    the real script, asked with `webuser`'s own session (`page.request`), a `403`, `no-store`, without the file's
    bytes; and that a request for it with no session isn't `200`, and holds none of its bytes either. It changes
    nothing on the stack.
  - `classic-gone.spec.ts` checks the Classic Interface is gone (its removal spec §5.1 to §5.3), for the stack's
    `admin`: neither app's person menu has it, `/frontend.jsp` lands in the User app, a data servlet and a GWT service
    answer `404` with `Cache-Control: no-store`, asked with the page's own session, and an old link at
    `/frontend.jsp` still opens its document in the User app. The document is the run's own, filed through the API,
    so it depends on nothing an earlier step left.
  - `admin-matters.spec.ts` takes a matter from nothing to the User app (Admin app spec §17.1). As `admin`, with names
    of its own run, it makes a Store that Everyone can see, a workspace template with a folder and a restricted
    subfolder, a client, and a matter from the template; edits the matter; and changes a folder's access in the
    Workspace Editor. Then it signs in as `webuser` and checks in the User app that the matter's restricted folder
    isn't visible and the other folder is. Like every admin spec, it changes nothing global: it makes its own clients,
    matters, Stores and templates, and changes neither `webuser`, Everyone nor `Smoke Garage`.
  - `admin-people.spec.ts` walks Phase 4's Users and Groups (Admin app spec §8.7). As `admin`, with a person and a
    group of its own run, it makes the person with **New User**, a password account, whose temporary password is shown
    once; makes the group with **New Group** and adds the person from its **Add Member**, and finds each listed on the
    other's page; and resets the person's password, which shows a new temporary password. In a second browser context
    the person signs in at the sign-in page with it, which asks for a new password (**Choose a New Password**), takes
    one the default password rules accept, and signs the person in, with no second sign-in, into the User app. **Disable**, after its
    question, closes that session: its next `/api/v1/me` is `401`, and the app, asked again by a window `focus` event,
    says it's signed out. **Enable** lets the person sign in again, with the password they chose. It never touches
    `webuser`, `apiuser`, Everyone or `admin`'s own account, and no sign-in of any name fails with a wrong password, as
    five block a username for 15 minutes: the person's first, with the temporary password, is the right password that
    has to change, which the sign-in throttle doesn't count. Its person and group stay on the stack, as the Admin app
    deletes no account, so a stack it runs on again and again collects one of each per browser per run, as
    `admin-a11y.spec.ts`'s are, one per theme.
  - `admin-signin.spec.ts` walks Stage 2's Sign-In (Admin app Stage 2 spec §7.1, §7.2) on the stand-in Keycloak. As
    `admin`, it finds **Sign-In** under **People** in the left pane, makes a group of its own run through the admin
    API from the page, and adds a provider of its own run (`e2e-<browser letter><run>`) from the Authentik kind with
    **Add Provider**, against the realm `healdan`'s client, linking by email; its first **Save** adds it, off, and
    **Check** finds that Keycloak answered. Its **Group Map** gets a row, `healdan-users` to the run's group, kept after
    a reload, and **Turn On** puts its button on the sign-in page, its row in the list **On · Check Passed**. In a
    second browser context the realm's `sso-unlink` signs in through that button, at Keycloak's own page, and lands in
    the User app. As `admin` again, the list counts them, the provider's **Linked People** lists them, their page shows
    the provider and the run's group, and **Unlink from …** asks, naming them, their address and what stays, unlinks
    them (the password shown once and closed with **Done**, or emailed), and leaves a password account with **Reset
    Password**; their browser's next `/api/v1/me` is `401`, and the provider's count is `0` in the list and on its
    page. Afterwards it unlinks anyone still linked, removes the provider and deletes the group, so the sign-in page
    has no button of its; `sso-unlink`'s account stays, a password account, which the next run's sign-in links again by
    email. Keycloak sends the browser to `keycloak:8080`: with `WEB_NETWORK=bridge` the browser is on the stack's
    network, where that name answers, and with `--network host`, as in CI, the spec sends those requests on to
    `KEYCLOAK_URL` (test-web.sh's: `http://127.0.0.1:<WEB_KEYCLOAK_PORT>`, which the smoke test passes as its
    `SMOKE_KEYCLOAK_PORT`, or `WEB_KEYCLOAK_URL`) and gives back their answers as Keycloak's, a redirect as a page
    that goes there, as WebKit can't be given a redirect. It fetches Healdan's start of the sign-in
    (`/api/signin/<id>`) the same way, as Chromium asks no route about a request that follows a redirect, so the
    browser's first trip to Keycloak, which follows the start's redirect, would otherwise go unrouted. To try that path
    on a Mac, put the browser on a network of its own, where `keycloak` doesn't answer:
    `docker network create <net>`, and `docker network connect <net>` with the app's container and again with
    Keycloak's, then run `test-web.sh` with `WEB_NETWORK=<net> WEB_KEYCLOAK_URL=http://<Keycloak's container>:8080`.
  - `admin-settings.spec.ts` walks Stage 2's first Settings pages (Admin app Stage 2 spec §6.1, §6.2, §7.3 to §7.6). As
    `admin`, it finds **Firm**, **Passwords and Sessions**, **Email** and **Documents** under **Settings** in the left
    pane, each opening its page, marked as the open one, with **Save** greyed out. Each test then changes a setting,
    sees it take effect, and finds the save as the newest "Changed settings" row of the Audit Trail's Administration
    rows, with the field's old and new value. **Firm**: the word for a matter, renamed to one of the run's own
    (`Brief <run>`, `Briefs <run>`), is the Admin app's left pane's after a reload and `webuser`'s User app's (**Recent
    …** and **My …**) at its next load. **Passwords and Sessions**: a **Minimum Length** 4 longer (the smoke stack's
    stored **Check a Provider Sign-In Again Every** of 0 said beside its field, with **Save** greyed out until it's
    set to 1) refuses, at **Choose a New Password** after **Reset Password** on a person of the run's own, made
    through the admin API, a password the old minimum took, in the rule's own sentence under **New Password**, and a
    longer one signs them in. **Documents**: **Largest File** of 0 is said beside the field before **Save**, and of 1
    refuses a 1.5 MB file `webuser` drops on a folder of the run's own in the shared `E2E` folder, as "That file is too
    large." in the filing tray; once the limit is put back, the same file is filed. **Email** is only read: it says
    **Set Up** or **Not Set Up**, and only where it's not set up is **Send Test Email** pressed, which the server refuses
    before sending anything. Each test puts its page back through the admin API at its end, and `afterAll` puts every
    page back again, so a run that fails midway changes nothing for the specs after it, and it passes run after run on
    one stack, in either browser. A run that's killed, rather than one that fails, puts nothing back, and leaves its
    changes on the stack. The one exception is Re-check, which a save can't put back to 0: once the spec has
    run it's 1. Only `test-signin.sh`'s device tokens depend on 0, and it runs before step 9. **Raise…** isn't pressed,
    as the next document number can't go down again. The run's person stays on the stack, as the Admin app deletes no
    account, one per browser per run.
  - `admin-properties.spec.ts` walks Stage 2's Properties (Admin app Stage 2 spec §6.1, §7.7). As `admin`, it finds
    **Properties** under **Settings** after **Documents**, its four tabs (each in the address), the Default Class's
    note with its link to Firm and no **Remove**, and **Built In** with nothing to press or type in. With names of its
    own run, it adds a Class and three Subclasses, puts them in a new order with **Move Up** by keyboard (the focus kept
    on the button, then on **Move Down** once at the top) and with a drag of one row onto another, each move said in a
    `status` in the Notifications region and kept on the server. `webuser` files a document under the Class and a
    Subclass with the form **Upload** opens with Option, in a folder of the run's own in the shared `E2E` folder; a
    search folder there by the Class and Subclass, made through the admin API, lists it. Renamed, the Subclass carries
    the document (its details, and its value through the API) and the search folder's rule, which still lists it, and
    neither word offers **Remove** while held. A custom Date property added on **Custom Properties** is set on the
    document in **Edit Properties** (the day typed into the field's parts), stored, shown in the document's details as
    the day, and counted on the page, whose **Edit…** then offers no **Remove Property…**. Last, the document's words
    are taken off it (its Class and Subclass follow the folder again, its date cleared) and it's deleted and removed
    from the Trash, the search folder's rule names no Class and it's deleted too, the renamed Subclass then offers
    **Remove**, and **Remove** takes the property, a Subclass and the Class with the rest. A test can't destroy a
    document (only the nightly job does, a day or more after its removal), so taking its words off is what frees them.
    `afterAll` does the same through the APIs, each step on its own whatever the run got to, and deletes the run's
    folder, throwing the first failure at the end. It doesn't count only on what the page confirmed: the Class counts
    as made from the moment **Add** is pressed (a `404` at its removal is fine), the property is found by its label
    through `GET /v1/admin/properties`, and every document in the run's folder, not just the one whose doc # the
    filing said, has its words taken off and is deleted and removed from the Trash before the Class is removed. It
    passes run after run on one stack, in either browser.
  - `admin-property-classes.spec.ts` checks a custom property limited to a Class (properties by Class spec §5.4, §5.6,
    §6, §7), with two Classes and a property of its own run. As `admin`, it adds a Text property on **Custom
    Properties** with **Only These Classes** and the first Class ticked, **Add Property** staying greyed out until one
    is. `webuser` files a document with the form **Upload** opens with Option, which has the property's field only once
    that Class is chosen, and its details show the value. In **Edit Properties** the second Class takes the field off
    the form and, once saved, the value out of the details and the API's answer; the first brings the field back empty
    and, once saved, the kept value. The property is then a column (§5.5): the run's folder is given the first Class,
    and a second document filed there with a value, both through the APIs; on **List Columns** the admin finds the
    property under **Properties of** that Class, and not offered to the second, and ticks it; and `webuser` sees both
    values in the folder, sorts by the heading both ways, and, with the first document given the second Class in **Edit
    Properties**, finds its cell empty and last either way, then full again once the Class is changed back. That test
    ends by clearing the layout, removing the second document and taking the folder's Class off. The next test is of the
    filters (property filters spec §6): with a List property added for the first Class and four documents in the folder, one of
    them given the second Class since, `webuser` opens **Filters**, reads the options' counts, the hidden value under
    **None**, and ticks an option, which narrows the list, shows a chip and says "2 of 4 documents"; a reload keeps it, and
    the row starts open; part of an invoice number typed in the Text row narrows the list further; with the List's chip
    removed, the text alone still doesn't find the second Class's document, which holds the same number, hidden; and
    **Clear All** brings all four back. It ends by removing the List property and the three documents. The next is of a search's
    filters (property search filters spec §6): with the List property added again, and two documents of the first Class and
    one of the second filed with a word of the run's own in their names, it waits until the API's search finds all three.
    `webuser` searches for the word, finds the property missing from **Filters** and the line that says to tick a Class,
    ticks the first Class, which leaves its two documents and offers the property, and ticks an option, which leaves one
    document and shows a chip. A reload keeps both ticks, and the row starts open. With the Class's chip removed, the
    property's filter stops applying and all three are back. It ends by removing the three documents and the List
    property. The next is of the columns of lists that mix Classes (property columns in mixed lists spec §6): three more
    documents are filed with another word in their names, each with a value of the Text property, and one is then given the
    second Class, which hides its value. `webuser` searches for the word and, with no Class ticked, adds the property from
    the **Columns** panel, which names its Class beside it; reads the two values and the blank cell; sorts by the heading
    both ways, the blank last in both; and reloads, which keeps the column and the sort. **Recent Documents**, whose layout
    is its own, then takes the column, shows the same cells and sorts by it. It puts each list's columns back with **Reset
    to Default** and removes the three documents. The next is of a search folder's rule (search folder property rules spec
    §4 to §6): with the List property added again and three more documents, one of them given the second Class since, the
    admin makes a search folder in the run's folder, on the **Workspace** tab of matter 1.1's page, with **At Any Time**,
    the first Class and a condition on one option, **Create** staying greyed out until the option is ticked. `webuser`
    opens it and sees the one document that meets the rule, and "1 document". Then **Edit…** of the List property, with the
    second Class ticked in place of the first, is refused, and the refusal names the search folder and its matter. It ends
    by emptying the search folder's rule, which counts in the Trash too, and removing the search folder, the three
    documents and the List property. The admin then ticks the second Class in place of the first: **Edit…** says how
    many values that hides, the details show the value no more, **Edit…** offers no **Remove Property…**, and **Clear
    Hidden Values…** asks, removes the value and brings **Remove Property…** back, which removes the property. Last, the
    document is deleted and the Classes removed. `afterAll` does the same through the APIs, each step on its own
    whatever the run got to, the search folder and then the folder's Class first, and deletes the run's folder. Both
    properties apply only to the run's Classes, so no other spec's form shows them.
  - `admin-search-folders.spec.ts` checks a rule's conditions on Healdan's own properties (built-in property conditions
    spec §4 to §6), with two emails and a text file in a folder of its own run. As `admin`, it makes a search folder on
    the **Workspace** tab of matter 1.1's page, where **Add a Condition** lists the groups **Built In** and **Emails
    Only**, with a condition on Subject, and `webuser` finds the one email in it. Its Kind changed to **Documents, Not
    Emails** asks "Change the Kind?", and **Cancel** keeps the Kind and the condition. A second search folder, by Author
    and Comments, lists the text file alone. `afterAll` deletes the run's folder and removes it from the Trash. It
    changes nothing firm-wide.
  - `admin-about.spec.ts` walks Stage 2's Indexing, About and Detail Levels (Admin app Stage 2 spec §6.1, §7.8, §7.9,
    §7.13). As `admin`, it finds **Indexing** and **About** under **Settings** after **Properties**; About shows the
    version the Dashboard's Server tile ends with, its two cards, read-only, and its three tabs, each in the address,
    and **Download as a Report** saves `healdan-about-<time>.txt`, through `downloadBy`, the server's answer `200`
    `text/plain`. On the Server Log's **Detail Levels** tab, **Add a Part…** first says that `org`, a name with no dot,
    can't be set to Debug, with **Add** greyed out, then sets `com.logicaldoc.healdan.signin`, picked from **Healdan's
    Parts**, to Debug: the row and the tab's count are there, the count one more than before unless a killed run left
    the part set (as **Detail Levels (1 Changed)** on a stack with none), and still after a reload, and **Reset** takes
    them away. On **Indexing**, a time limit of 5 is said beside
    **Give Up on One File After** before **Save**; the stored limit plus 30 seconds is saved, kept after a reload, and
    recorded in the Audit Trail as `timeoutSeconds: <before> → <after>`. It reads first what it counts on (the parts
    changed before it and the stored settings), so the counts it expects hold whatever an earlier run left, and puts
    back each global change at the test's end and again in `afterAll`, each tried on its own, also after a failure
    midway: the sign-in part reset, or set back to the level it found, and Indexing's settings written back whole. A
    stack whose time limit is stored at 0, which no save takes back, skips the Indexing test. It passes run after run
    on one stack, in either browser.
  - `admin-checked-out.spec.ts` walks Stage 2's Checked Out, Signed In and Deleted Templates (Admin app Stage 2 spec
    §7.10 to §7.12), as `admin` beside `webuser`, each in a browser context of the spec's own. `webuser` checks out a
    text file of the run's own (filed through the API into a folder of the run's own in `E2E`) on the User app's web
    page; `admin` opens **Checked Out** from **Monitoring**, finds the row through the address's person filter, held by
    **The browser**, its person linking to their page, and **Release…** asks in the person page's words and frees it,
    which the API and the User app's **Check Out** then show. Next `webuser` signs in once more, in a second context,
    and the key that sign-in adds to `GET /v1/admin/sessions` finds its row on **Signed In** (by `data-row-key`); the
    admin's own row says **You** with no **Sign Out**; **Sign Out** asks, the row goes, only that key leaves the list,
    and the second page's reload lands on `/signin/`, while the first `webuser` page stays signed in. Last, a template
    of the run's own, made through the admin API, is deleted from its page, whose question points to the **Deleted**
    tab, found there and restored, and is back on the **Templates** tab. `afterAll` releases the check-out as `admin`
    and deletes the template again if it's live, each step on its own whatever the run got to, and revokes the device
    token it filed with. A delete only moves the template to the Trash, so it stays there, one per browser per run.
  - `admin-storage.spec.ts` walks Phase 3's Storage screens (Admin app spec §8.6). As `admin`, with names of its own
    run, it finds `Smoke Garage` reachable on the Backends list, with its page and the storage settings and their
    limits, which it only reads: none of its requests there writes, and a value outside a setting's limits is said
    beside the field and never saved. Then it adds a local-folder backend of its own, encrypted, confirms its recovery
    key from the window the add opens, tests it and removes it. A new backend's folder has to be there already, and a
    spec can't make one in the app's container, so it uses `/var/tmp` in Chromium and `/tmp` in WebKit, which every
    container of the image has, outside its volumes and apart from Original, staging, the read cache, the key files and
    the conf folder; it first removes a backend an earlier run of it left there. Last, it makes a Store of its own on
    Original with **New Store**, Everyone able to see it, opens its page and its tabs, renames it, deletes it, finds it
    under **Deleted Stores** and restores it, then opens its right-click menu in the list, where **Delete** asks first:
    **Cancel** sends nothing, and the question's **Move to Trash**, reached by Shift+F10 and the keys, deletes it. It
    changes neither `Smoke Garage`, Smoke Cloud nor matters 1.2 and 1.3,
    which steps 5f and 8 check. As its backends share one folder per browser, and each run first removes what an
    earlier one left there, run one `test-web.sh` at a time against a stack: two at once could remove each other's
    backend.
  - `admin-monitoring.spec.ts` walks Phase 5's Monitoring screens (Admin app spec §8.8). As `admin`, with names of its
    own run, it opens the Audit Trail on **Administration** and the run's words, then makes a group and renames it in
    a second tab: the change shows only on **Refresh**, with no reload, as one row saying the old and the new name on
    its one line, every row 34 pixels high however long its Detail, and **Row Details** listing the change; **Export
    CSV** then answers `200` with a CSV of those rows. In a second browser context `webuser` selects one of two PDFs it
    filed in a folder of its own inside the shared `E2E` folder, which shows its details and asks for no `/preview`,
    and reads the other in Quick Look twice, once after a reload; the Audit Trail kept to each doc # then has one
    Viewed row, by `webuser`, for the one read, and none for the other. The Server Log on the Main Log follows the
    lines that emails filed through the API make the server write (LogicalDOC's `Before listener` lines, at info,
    found by the document's id, which the admin page reads from `POST /v1/admin/reindex/preview` for the email's
    doc #, as it changes nothing, once `GET /v1/emails` has addressed its copy at `/app/doc/<doc #>`), staying at
    its end, and, read halfway up, keeps the entry at its top where it was; paused, it reads nothing while two of the
    follow's turns pass, and catches up on **Follow**; and **Download** answers `200` with a zip. Then it presses
    **Show Earlier** by the keyboard, fourteen times at most, on each log in turn, the main log last, until one reaches
    its start, where the focus moves to the box of lines, and says in the run's output which log did, or that none
    did, as that depends on how long the stack has run. Errors answers `200` for its first read and for each window,
    **Area**, **Unresolved Only** and words no fault holds; **Clear All** leaves the focus on the funnel; and it opens the first fault's details when there is one (none resolved), the list and the details
    sharing the page at 1,280 × 800 and 768 pixels. Background Jobs lists Healdan's jobs and LogicalDOC's tasks, and
    **Schedule…** opens on Tags Processor's schedule as its row says it and is cancelled, the focus back on the button,
    with no request that writes. Matter 1.1's **Activity** lists its rows, and `webuser`'s, with **Document** ticked
    and its own dates and **Refresh**, has the view, which **Open in the Audit Trail** then reads to its end by doc #.
    Both downloads go through `helpers.ts`' `downloadBy`, which checks the server's answer and its `Content-Type`, not
    only the file saved. It changes nothing global: it resolves or reopens no fault, as the Dashboard's counts are
    other specs', runs, stops, switches or reschedules no job, as step 9 relies on the Indexer's 5 seconds, only reads
    `webuser`'s account and matter 1.1, and makes the server log no error; its group, folder and documents stay on
    the stack, one set per browser per run.
  - `admin-reindex.spec.ts` reindexes through the Search Index and the User app (Admin app spec §8.9, §13), in four
    tests run one after another. As `admin`, it makes a folder of its own, `Reindex <run>`, in the shared `E2E` folder
    of matter 1.1, with `Filed <run>` inside it, and files three text documents there whose contents hold a word of the
    run's own, through the admin's web session in the page (`fetch` from the page, with `X-Healdan-Client: web` on
    writes), not a device token: a device token's sign-in from a client LogicalDOC hasn't seen sends the account a
    new-device email, which a stack with no mail server logs at error. It waits until search finds the three. Coming to
    the Search Index from the Dashboard by the left pane, it then reindexes `Reindex <run>` from **Reindex…** by the
    keyboard alone (Tab landing on the checked choice, **Matter**, the left arrow and Space to **Folder**, matter 1.1
    found, the folder picked, Enter in the filter starting nothing, Tab to **Reindex 3 Documents**); the start steps
    back over the dialog's address, so Back then goes to the Dashboard, and the card ends with `3 reindexed.`, search
    finding the three after the start and after the end, and **History** listing it; then `Filed <run>` from a
    right-click in the User app, whose question names it with its count once in the accessibility tree, and whose
    toast's **View Progress** opens the Search Index in a new tab, the reindex read to its end through the page's
    session. A matter's page and the Workspace Editor's folder open the dialog on what they're for: **Cancel** and Esc
    close one a link opened in place, the focus on the heading, and Back goes back to the matter's page; **Cancel** and
    Back close one **Reindex…** opened by stepping back, the focus on **Reindex…**, and none of it sends a start. Last,
    the Audit Trail has one **Started a reindex** row for the folder, by `admin`. It never ticks **Empty the Index
    First**, reindexes Everything or a Store, presses **Run Indexer Now**, as step 9 relies on the Indexer's 5 seconds,
    or tries again or skips a document; its folders and documents stay on the stack, one set per browser per run.
  - `admin-a11y.spec.ts` runs axe on the Admin app as `admin`, in the light theme and again in the dark one, as
    `a11y.spec.ts` does: the Dashboard once its ten tiles and Usage's figures are drawn (it waits for Usage's chart,
    so a summary that failed fails it), the find's list for the smoke fixture's client and matter, the Help menu, the
    person menu, at 768 × 1024 the Dashboard (with no sideways scroll) and the left pane opened over it (Esc closes
    it, and the focus goes back to **☰**), Phase 2's screens (the Clients list, the Matters list, a matter's page on
    its Overview and Workspace tabs, and Workspace Templates, with the smoke fixture's client 1 and matter 1.1, which
    it only reads, so it needs the smoke overlay), Phase 3's (the Stores list, the smoke fixture's Store `Smoke` on
    its three tabs, the Backends list with the storage settings, and `Smoke Garage`'s page, which it only reads too,
    with **Change Backend** on `Smoke`, **Add Backend** and `Smoke Garage`'s **Recovery Key** menu and **Key History**, each closed with no
    request that writes, and the Stores and Backends lists at 768 × 1024), Phase 4's (the Users list, a person's page,
    the Groups list and a group's page, with **New User** and the temporary password it shows, the person's **More** menu, **Reset Password**'s
    question and the password it shows, **Disable**'s question, cancelled, **New Group**, and **Add Member** with its
    list of people open, cancelled), Phase 5's (Errors and the first fault's details, when there is one, the Server
    Log following and paused, its **Detail Levels** tab and **Add a Part…**, cancelled, the Audit Trail with its **Refresh** and **Export CSV**, a row's details and its
    **Person** and **Matter** lists open, Background Jobs with Tags Processor's **Schedule…** and **Disable**
    question, each cancelled with the focus back on its button, and the **Activity** tabs of matter 1.1, also with a
    **To Date** before its **From Date**, and of the person it made in the theme, with a listener failing it on any
    request that writes;
    and the Errors and Audit Trail lists at 768 × 1024 too), Phase 6's (the Search Index on each of its tabs; drawn
    from answers the test gives the page with `page.route`, as one Playwright sends itself lacks the browser's
    `Sec-Fetch-Site` and the web session refuses it: **Run Indexer Now** greyed out under the focus, the focus going to
    the heading, the heading asked again every 5 seconds while the Indexer runs, a running reindex's card, its progress
    bar, named **Documents** with "212 of 412" as its value, and its **Cancel** question, the focus back on the card's
    **Cancel**, the card while the worker fails at it, and **Try Again** on a made-up row refused while the index can't
    be written, its sentence in the row, the row kept and the focus on its button, the request never sent; the Reindex
    dialog on each of its five choices, cancelled, **Empty the Index First** unticked; and the User app's Reindex
    question, cancelled; with a listener that allows no write but the dialog's and the question's previews; and at
    768 × 1024 the Search Index, the Reindex dialog within the window with nothing scrolling sideways, on **Matter** and
    on **Folder**, and, with rows the test serves, the Waiting and History tables' sideways boxes, fitting at 768 and
    scrolling at 480 pixels, each a named region and a Tab stop only while narrower than its table, reached by Tab and
    scrolled by the arrow keys), Stage 2's Sign-In (the list, each row 34 pixels high, **Add Provider**, cancelled, and
    the sign-in overlay's provider `Smoke SSO` on each of its four tabs) and Settings pages (Firm with **Raise…**
    opened and cancelled, Passwords and Sessions with Re-check's problem said beside its field where the stack still
    stores 0,
    Email, Documents with a value it refuses said beside its field and the Leave question, cancelled, before
    **Discard**, Properties on each of its four tabs, with **Add Class** opened and cancelled, Indexing with a value
    it refuses said beside its field, then discarded, and About on each of its three tabs), and Checked Out, Signed In
    and Workspace Templates' **Deleted** tab, each with its question (**Release…**, **Sign Out**, **Restore**) opened
    and cancelled where the stack has a row to ask it on, each with a listener failing it on any request that writes,
    and last the signed-out screen. Phase
    4's dialogs are opened on a person and a group it makes in each theme, with names of its own run, so it changes
    nothing global.
    A check that follows the press of a button that goes pending (**Create User**, **Reset Password**, **Create Group**)
    first waits for React Aria's announcement of the button to go: a node in its live region that names the button by
    `aria-labelledby` and stays 7 seconds, after the button has gone with its form, which axe would otherwise find
    naming nothing. This is where the Dashboard's colour contrast is checked. The find's list is checked with the
    whole page around it, as the User app's search box's is: `@healdan/ui`'s `ComboBox` draws the list right after the
    box, inside the find's search landmark, and keeps the page around it shown to a screen reader while it's open (The
    Web App page's The Search Box and Search Results), so nothing hidden holds a link (axe's `aria-hidden-focus`).
    `e2e/helpers.ts`'s `expectListUnder` then checks that the list's layer covers the window and the list starts at
    the find's left edge, 4 pixels below it, as wide as the box, though the find's field is positioned and padded.
  - `resizing.spec.ts` files a document into a folder of its own inside `E2E`, and through the page drags the left
    pane's divider with the mouse and checks the pane's width, its value and that the list's Title column narrowed (the
    virtualiser measured the narrower list); reloads and finds the width kept; moves it by keys; checks that a window
    800 pixels wide has no divider and that the width comes back at 1280; and puts it back with Enter. It does the same
    for the details' divider, with End, Home and Enter. Each test has a browser context of its own, so its storage
    starts empty.
  - `columns.spec.ts` checks the list's columns (list columns spec §8.3). It files three documents and a PDF into a
    folder of its own inside `E2E`, and each test has a browser context of its own, so its layouts start from the
    defaults. Through the page it resizes **Recent Documents**' Matter by a drag of its heading's edge and by **Resize
    Column** and the arrows, and finds the widths kept after a reload; adds **Client** from the **Columns** panel, which
    stays open with its focus when coming back to the window asks for the list again, clicks a shown column's name
    there and finds it still shown (#434), moves **Client** with its row's **Move Up** and **Move Down**, moves it by a pointer's drag of
    its heading and by **Move Left**, and finds the order kept; hides **Doc #** beside the docked reading pane and finds
    the folder's own list unchanged; sorts **Recent Documents** by **Title** and back by **Last Used**, the rows drawn
    in the order the server's rules give the whole list the API returns; puts the defaults back with the panel's **Reset
    to Default** and the heading menu's **Reset Columns**; keeps widths set in a window 1,920 pixels wide in one 1,280
    wide, where the list scrolls sideways, every column keeps its width and rows stay 34 pixels high; and, in a folder
    of its own holding a document of each of three Classes, shows **Class** from the **Columns** panel, finds each
    document's Class in its cell, and sorts the folder by it with clicks on its heading, A to Z and then Z to A,
    checking the order of the server's answer and of the rows drawn, and that the address holds `sort=class`, then finds
    both kept after a reload. Class is picked from a list, and the filing refuses a Class the list lacks: a fresh
    install's list holds only the default Class, **Docs**, and on the smoke stack the `smoke-classes` setup step adds
    **Correspondence** and **Pleadings**, the test's other two. Every document has a Class (one with none of its own
    inherits its folder's, or the default), so no row is without one. On the way it checks what only a browser shows: an
    edge is 24 pixels wide and centred on the heading's edge, its line and a heading drag's drop line are the accent's,
    a heading doesn't brighten while the pointer is on its edge (a `:has()` rule), and a heading's first press drags it,
    with no sort after. WebKit sends a drag's `dragover` on a timer, so the spec moves the pointer a pixel each way
    while it waits for the drop line.
  - Each spec's own calls to the API (filing, checking, cleaning up) go through `apiContext` in `helpers.ts`, which
    sends every request on a connection of its own (`Connection: close`). Playwright's request context otherwise keeps
    connections for later requests, for as long as they stay open, and Tomcat closes one that has waited 20 seconds: a
    request sent on one at that moment fails with `socket hang up`, as `keyboard.spec.ts`'s sign-out after its tests
    did. A new spec makes its context with `apiContext` too.
  - Each spec signs in through `signIn` in `helpers.ts`, which finds the page's fields by their labels, **Username**
    and **Password**, and the **Sign In** button, on Healdan's own sign-in page at `/signin/`. The smoke stack has a
    provider on, so the page folds the password form behind its link until asked: the helper opens the form with the
    link, **Sign In with a Password**, before it fills the fields. A new spec signs in with `signIn` too.
  - `signin-page.spec.ts` covers the sign-in page itself, in Chromium and WebKit: signing in lands in the app, and at a
    link's address (a link into the app, and the Classic Interface's old `/display?docId=` link, which after the sign-in
    opens the document in the app); a refusal says "The username or password is wrong.", for a person of the run's own
    that the spec makes through the Admin API, so the throttle never blocks `webuser`; a temporary password (that
    person's, from the same call) asks for a new one and signs in; Sign Out
    shows "You've signed out."; and `/frontend.jsp`, followed signed out, comes to the page, and lands the stack's
    `admin` in the app. The smoke stack
    sets no public address and has no mail server, so **Forgot Your Password?** isn't drawn there, its address `/signin/forgot` opened by hand says "Contact an
    administrator to reset your password.", and the reset's
    steps are covered by the Java tests (`PasswordResetResourceTest`, `PasswordResetsTest`), the app's Vitest tests
    and the owner's acceptance, until the stack can send mail. `a11y.spec.ts` checks the page in each moment it can
    reach with axe. `test-signin.sh`'s provider checks land at `/signin/?signin=<code>`.
  - It runs in `docker/smoke-test.sh` as step 9, on amd64 and arm64. On a Mac, Docker Desktop doesn't reach the
    host's ports from the default `--network host`: set `WEB_NETWORK=bridge`. The browser's container then joins the
    network of the container that publishes the stack's port (another `WEB_NETWORK` names the network to join), and
    the browser still opens `http://127.0.0.1:<port>`, which a small proxy in its container forwards to that
    container's own address, because the web session refuses a request whose `Origin` isn't the server's own address.
    The proxy goes through the host (`host.docker.internal`) only when no container publishes the port, as for a
    server running on the Mac itself, and the script then warns. Docker Desktop's network remembers a connection's source port for 60 seconds when the
    server was the first to close it, as Tomcat is after each of `apiContext`'s calls, and answers no new connection
    from that port meanwhile; Linux uses a source port again within that time, so about one connection in 700 opened
    11 to 67 seconds late. WebKit sends every `POST` and `PATCH` on a new connection, so a save sometimes waited and
    its test failed at 30 seconds, a different test each run, in WebKit only. The browser's container has the label
    `healdan.web-browsers`, so `docker/smoke-test.sh`'s cleanup removes one that a stopped run left on its stack's
    network, which Compose couldn't remove otherwise. A failing spec leaves its trace and screenshot in the container,
    which is removed: set `WEB_RESULTS=<folder>` to have them copied out first (see
    [What a Failed Run Keeps](#what-a-failed-run-keeps)), or reproduce it with `npx playwright test` against the
    stack, using a Playwright version's browsers installed with `npx playwright install`.

## Desktop Client Tests

The helper's, the LibreOffice extension's and the Office add-in's tests run with `dotnet test`, Python's `unittest`
and `node --test`, apart from Maven: see [Desktop Clients](../desktop-clients/#tests) for what they cover, and
[Building from Source](../building-from-source/#the-desktop-clients) for the commands.

- **In CI,** `clients.yml` runs the helper's tests on Ubuntu and macOS, and the extension's and the add-in's on Ubuntu,
  each in its own job under the `Clients` check ([The Clients Check](../continuous-integration/#the-clients-check)).
  The add-in's tests are `node --test 'clients/office/test/*.test.js'`, with the pattern quoted, since Node 21 and
  later read `--test`'s arguments as file patterns. A change under `clients/office/` other than Markdown runs the
  server's tests and the image's too, because `healdan-api` packages the add-in's pages.
- **On Linux only,** a few tests are marked `[LinuxFact]`, defined in `OwnProcessesTests.cs`: they read the real
  `/proc` for the user's own processes, and skip on other systems. The Mac-only ones are `[MacFact]`.
- **By hand on a Mac,** the tests marked `MacKeychain` use the real keychain, and those marked `MacOffice` drive the
  real Word, Excel and PowerPoint, which open on the screen and ask for Automation and Grant File Access (grant the
  `healdan-office-tests` folder, one level up from where the prompt opens, and an app asks no more). The
  `MacOffice` tests skip unless `HEALDAN_MAC_OFFICE=1` is set, apart from `EveryScriptCompiles`, which starts nothing
  and runs without it wherever Word, Excel and PowerPoint are installed, as compiling reads their dictionaries. CI
  has neither, so they skip there.
- **Against a stack,** the tests marked `Stack` need `HEALDAN_STACK_URL`, and the provider sign-in's also
  `HEALDAN_STACK_SIGNIN_PROVIDER`; `docker/smoke-test.sh` runs them.

## Script and Docs Site Tests

The scripts in `.github/scripts/` and the docs site have Python tests, which need only Python 3 and, for the
site's build test, Hugo:

```bash
python3 -m unittest discover -s .github/scripts/tests -v
```
