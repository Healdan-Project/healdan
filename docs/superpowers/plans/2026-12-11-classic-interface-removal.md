# Removing the Classic Interface Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Nothing of LogicalDOC's GWT UI ships in Healdan's WAR, its addresses answer `404`, and `logicaldoc-gui` (then `logicaldoc-webapp`) returns to upstream's content.

**Architecture:** Four pull requests, each green on its own. PR 1 moves the Docker tests off the Classic Interface. PR 2 moves Healdan's server code off the GUI's classes and deletes its five GWT-RPC servlets. PR 3 is the removal: the build, `web.xml`, the addresses, the apps, the GUI folder's restore and the manuals. PR 4 restores Healdan's edits in `logicaldoc-webapp` to upstream's. `logicaldoc-gui` stays in the reactor and compiles as plain Java throughout.

**Tech Stack:** Java 25, Maven 3.9, Tomcat (servlet filters, JSR 356 websockets), JPF plugins, Bash and Playwright tests, React (Vitest), Hugo docs site, Python source checks.

**Spec:** `docs/superpowers/specs/2026-12-11-classic-interface-removal-design.md`. Read it first; section numbers below (§) are the spec's.

## Global Constraints

- Read the `CLAUDE.md` beside whatever you change before changing it (root, `docker/`, `docker/tests/`, `healdan-core/`, `healdan-storage/`, `healdan-web/`, `healdan-web/web/e2e/`, `.github/`, `site/`).
- Never delete an upstream file. Upstream files are restored to upstream's content or edited; only Healdan's own files are deleted.
- Many upstream files are CRLF. Restore them with git (`git restore --source=<base>`), never by retyping. A scripted edit keeps line endings (`newline=''`). `web.xml` and `context-security.xml` are CRLF.
- Upstream's base is `git merge-base HEAD upstream/master` (`6b99caf90` when this plan was written). Recompute it at the start of PR 3 and PR 4; if a sync has merged since, use the new base.
- A `404` for a gone address is `no-store`, has no body, and is set directly, never through `sendError` (§5.1).
- A shipped seed step and a shipped Flyway script never change.
- Every new Healdan source file opens with the SPDX header (root `CLAUDE.md`, "Licence headers").
- Docs change in the same pull request as the code they describe. Site pages follow `site/CLAUDE.md`'s writing rules.
- Each new or edited upstream line is recorded in `docs/reference/upstream-edits.md` and §11's table is kept true.
- Java tests for `healdan-*` need `docker/tests/test-db.sh start`. After changing `logicaldoc-webapp` or `logicaldoc-gui`, re-install it before running `healdan-*` tests (root `CLAUDE.md`, "Build and test").
- Run a full `healdan-*` suite only once per pull request, at its end; run the named test classes while working.
- Pull requests target `master`, merge commits only. Don't merge; the owner merges on green.

## Review Focus

1. **A class that needs a GUI or GWT class loads at start or on a request** (a websocket endpoint, a listener, a Spring bean, an error page). Expected: the stack starts and every request path answers. Pinned by Task 12's WAR test and Task 13's log check.
2. **A signed-out person follows `/frontend.jsp?docId=N`.** Expected: sign-in, then the document in the app, as today, though the gone-address filter now runs first. Pinned in Task 8.
3. **An existing install whose `ui.start` is `classic` signs in.** Expected: lands in the app, for an administrator too, with no error. Pinned in Task 9.
4. **A browser asks for `/favicon.ico` or `/` after the GUI's zip is gone.** Expected: Healdan's icon, and a redirect to sign-in or the app, never a `404` or a stack trace. Pinned in Task 8.
5. **A gone address written with tricks** (`/Frontend/x`, `/data/..;/data/x.xml`, `//frontend/x`, a trailing `;jsessionid`). Expected: `404`, the same as the plain spelling. Pinned in Task 8 through `GoneServicesFilterTest`'s existing normalisation cases, extended to the new list.

---

## PR 1: The Docker tests leave the Classic Interface

Branch `claude/classic-removal-tests`. No behaviour changes. Each script must pass against an image built from `master` before and after.

### Task 1: `smoke-test.sh` drives the admin API

**Files:**
- Modify: `docker/smoke-test.sh` (lines 396-401, 474-480, 506-526, 611-737, 818-819, 908-910)
- Modify: `docker/CLAUDE.md`, `site/content/developer/tests.md` (the lines that describe these steps)

**Interfaces:**
- Consumes: `docker/tests/lib/api-session.sh` (`api_sign_in`, `api_post_json <jar> <path> <json>`, `api_get`, `api_curl`). Admin routes need the web session's jar, never a device token (`AdminFilter` answers `403 web-session-only`).

- [ ] **Step 1: Replace the matter creation (660-678).** `POST /v1/admin/matters` with `NewMatter` (`clientId`, `number`, `name`, `storeId`, `ownerId`, `templateId`; `openapi-admin.yaml:9389`), keeping `$MATTER_NAME` with its emoji. New label: `matter $client_number.$MATTER_NUMBER, '$MATTER_NAME', created through the admin API`. The read-back checks at 679-685 stay.
- [ ] **Step 2: Replace `change_status` (707-737).** `POST /v1/admin/users/{id}/disable` and `/enable`. Labels: `apiuser disabled through the admin API`, `apiuser enabled again`. Disabling revokes apiuser's tokens and closes its sessions, so any later step that used apiuser's earlier token signs in again; move or re-sign-in as needed and say so in a comment.
- [ ] **Step 3: Delete `gwt_long`, `rpc_types` and `rpc` (611-656)** once nothing calls them. `grep -n 'gwt_long\|rpc_types\|rpc ' docker/smoke-test.sh` prints nothing.
- [ ] **Step 4: The GWT loader cache checks (396-401, 474-480).** Delete the two `login.nocache.js` / `$build.cache.js` checks. Keep the Content-Security-Policy check and its "again" twin (908-910), pointed at `$BASE/login.jsp`: its `302` to `/signin/` carries LogicalDOC's `security.csp`, which Spring Security sends, while `/signin/` and the apps send fixed policies of their own, so only `/login.jsp` still tests step 8's non-breaking-space fix (and it keeps answering after the removal, §6.4).
- [ ] **Step 5: Keep, unchanged:** the `cachecontrol` replaced-default check (825-828, 873), `GET /login.jsp is 302 to /signin/` (431-437), and `GET /setup is 403` (818-819; it changes in Task 8).
- [ ] **Step 6: The thumbnail checks (506-526).** They prove ImageMagick and Poppler run through `allowed-commands.txt`, by asking LogicalDOC's `/thumbnail` to make one. Healdan's API only serves a thumbnail that exists (`DocumentResource.java:540-546`) and `PreviewWorker` makes them only for Office files. Replace both with one check that needs no Classic route: file a `.docx` through `api_upload`, wait for `GET /v1/documents/{n}/thumbnail` to answer `200` with a PNG (poll up to 120 s). Label: `Office thumbnail generated (LibreOffice, Poppler and ImageMagick via allowed-commands.txt)`, as the thumbnail of the PDF conversion is Poppler's `pdftoppm` render scaled by ImageMagick. If `PreviewWorker.convert` (healdan-core `preview/PreviewWorker.java:361-365`) doesn't run ImageMagick or Poppler for that, say in the pull request that nothing covers those two commands' allow-list entries any more, and list which commands in `allowed-commands.txt` no remaining code runs (a follow-up may remove them; don't remove them here).
- [ ] **Step 7: Run it.** Build the image and run `docker/smoke-test.sh` as `docker/CLAUDE.md` describes. Expected: every check passes, and the output has no line containing `Classic Interface's service`.
- [ ] **Step 8: Update the docs lines and commit.**

```bash
git add docker/smoke-test.sh docker/CLAUDE.md site/content/developer/tests.md
git commit -m "Smoke test: create a matter and disable a user through the admin API"
```

### Task 2: The other Docker test scripts

**Files:**
- Modify: `docker/tests/test-previews.sh` (372-437), `docker/tests/test-storage.sh` (229-255, 336-340), `docker/tests/test-move.sh` (526-531), `docker/tests/lib/api-session.sh` (comment 12-14), `docker/tests/CLAUDE.md`, `site/content/developer/tests.md`
- Not touched: `docker/tests/move-fixture/make.sh` (frozen; it runs against the last MariaDB release, `docker/tests/CLAUDE.md:7`), `docker/tests/test-image.sh` and `docker/tests/test-api.sh` (Tasks 8 and 11 change them with the behaviour).

- [ ] **Step 1: `test-previews.sh`.** `pdf_text` fetches `GET /api/v1/documents/{docNumber}/preview` (convert ids with the script's `number()` helper at 252; on `202` wait `Retry-After` and retry, up to 180 s). All ten "…'s PDF holds …" labels stay. `placeholder` (437) becomes: the preview of `bad.docx` answers `404` with problem type `no-preview`; label `bad.docx has no preview, and says so`. Delete the tile check (409-410), which has no API equivalent.
- [ ] **Step 2: `test-storage.sh`.** The `/convertpdf` outage check (340) becomes `GET /api/v1/documents/{n}/preview` answering `503 storage-unreachable`; label `the preview of F, a PDF never read, answers 503 during the outage`. Delete `ticket()` and its check (243-255, 338-339): tickets are dropped (§5.4). The `/download` check (336-337) stays.
- [ ] **Step 3: `test-move.sh`.** The history check reads milliseconds, which the API truncates (`ApiJson.java:108-109`). No route of Healdan's reads them, and section 5 already checks the three dates in the database, so the check goes: the app's reading of them to the millisecond is no longer covered. Admin's sign-in check stays, and signs the session out after it.
- [ ] **Step 4: Run each changed script** as `docker/tests/CLAUDE.md` describes. Expected: all pass.
- [ ] **Step 5: Docs and commit.** In the pull request's description, list what is no longer covered: the tile, a shared link during an outage, the two cache checks from Task 1, the app's reading of history dates to the millisecond, and a foreground conversion leaving no `soffice` behind.

```bash
git add docker/tests site/content/developer/tests.md
git commit -m "Docker tests: read previews and history without the Classic Interface's servlets"
```

- [ ] **Step 6: Open PR 1** with title `Docker tests: stop using the Classic Interface`.

---

## PR 2: Healdan's server code leaves the GUI's classes

Branch `claude/classic-removal-server`, from `master` after PR 1. After it, Healdan's own panels in the Classic Interface no longer work (§10); the GWT client code still compiles, as its service interfaces stay in `logicaldoc-gui` until PR 3.

### Task 3: A source check for GUI and GWT imports

**Files:**
- Create: `.github/scripts/check-gui-imports.py`, `.github/scripts/tests/test_check_gui_imports.py`
- Modify: `.github/workflows/build-logicaldoc.yml` (beside the other checks, after `check-web-licences.py`), `.github/CLAUDE.md`, root `CLAUDE.md`, `site/content/developer/continuous-integration.md`

**Interfaces:**
- Produces: `python3 .github/scripts/check-gui-imports.py` exits `1` and prints `<file>:<line>: imports <name>` for each `import com.logicaldoc.gui…` or `import com.google.gwt…` (static imports too) in a tracked `.java` file under `healdan-*/` or `docker/tools/`; exits `0` otherwise. A constant `EXEMPT` holds exact paths, each with its reason, and an entry whose file no longer exists or no longer has such an import fails, as the other checks' `ALLOWED` lists do.

- [ ] **Step 1: Write the tests** following `.github/scripts/tests/` conventions (how the other checks' tests build a temporary tree): a `healdan-core` file with `import com.logicaldoc.gui.common.client.ServerException;` fails naming file and line; one with `import com.google.gwt.user.server.rpc.RemoteServiceServlet;` fails; a comment that mentions `com.logicaldoc.gui` passes; a file in `logicaldoc-webapp/` passes; an `EXEMPT` entry for a missing file fails.
- [ ] **Step 2: Run them, expect failures** (`python3 -m unittest .github/scripts/tests/test_check_gui_imports.py`).
- [ ] **Step 3: Write the script,** modelled on `check-database-drivers.py`. `EXEMPT` starts empty.
- [ ] **Step 4: Run the tests, expect a pass. Run the script on the tree, expect it to fail** listing the 12 main and 10 test files; that is Task 4's and 5's to-do list. Don't add it to the workflow yet.
- [ ] **Step 5: Commit.**

### Task 4: Storage moves to Healdan's own types

**Files:**
- Modify: `healdan-storage/src/main/java/com/logicaldoc/healdan/storage/web/StorageAdmin.java`, `StorageAdministrationImpl.java`, `BackendDrafts.java`, `healdan-storage/src/main/java/com/logicaldoc/healdan/storage/seed/SmokeStorageSeed.java`
- Modify tests: `StorageAdminTest`, `StorageAdministrationImplTest`, `BackendDraftsTest`, `SmokeStorageSeedTest`
- Possibly modify: `healdan-core/src/main/java/com/logicaldoc/healdan/admin/storage/StorageRecords.java`

**Interfaces:**
- Consumes: `StorageRecords`' existing records (`BackendDraft`, `BackendDetail`, `AddedBackend`, `KeyEvent`, `StorageOverview`, `BackendList`, `StoreBackendInfo`, `StuckFile`).
- Produces: `StorageAdmin`'s public methods (`overview`, `testNew`, `add`, `save`, `keyEvents`, `stuck`) and `BackendDrafts.draft` take and return only Healdan types. The `StorageRecords` port that `healdan-api` sees doesn't change, so no route or contract changes.

`GUIStorageBackend` is both the input and the output of `StorageAdmin` today, and carries fields no `StorageRecords` record has together (`unreachable`, `keyShown`, `keyShownBy`, `recoveryKey`, `newKey`, `offered`, `original`).

- [ ] **Step 1: Decide the types by reading the callers** (`StorageAdministrationImpl.java:166-787`, `BackendDrafts.java:121,186`, `SmokeStorageSeed.java:179-209`). Use a `StorageRecords` record wherever one fits exactly. Where `StorageAdmin` needs more than a record carries, add a package-private class in `healdan-storage`'s `web` package with the same field names as the GUI bean it replaces (`BackendState`, `OverviewState`, `StoreState`, `KeyEventState`; plain classes with getters and setters, so the method bodies change only in type names). Don't widen `StorageRecords` unless the Admin API needs the field.
- [ ] **Step 2: Change the tests first** to the new types; they must fail to compile or fail.
- [ ] **Step 3: Change the four main files.** `StorageAdministrationImpl.gui()` (699-723) and the readers (623-787) lose their conversion to and from GUI beans where the new type is the record itself.
- [ ] **Step 4: Run** `mvn -pl healdan-storage test -Dtest='StorageAdminTest,StorageAdministrationImplTest,BackendDraftsTest,SmokeStorageSeedTest'` (with `healdan-core` installed). Expected: pass, with the same number of tests as before (25, 14, 3, and the seed's).
- [ ] **Step 5: Commit.**

### Task 5: The RPC servlets go

**Files:**
- Delete (main): in `healdan-core/src/main/java/com/logicaldoc/healdan/web/`: `HealdanRemoteService.java`, `HealdanLookupServiceImpl.java`, `HealdanSearchFolderServiceImpl.java`, `HealdanSettingsServiceImpl.java`, `HealdanMatterServiceImpl.java`, `HealdanSessions.java`, `SignInBeans.java`; in `healdan-storage/.../storage/web/`: `HealdanStorageServiceImpl.java`
- Delete (tests): `HealdanLookupServiceImplTest`, `HealdanSearchFolderServiceImplTest`, `HealdanMatterServiceImplTest`, `HealdanSettingsServiceImplTest`, `HealdanSettingsSignInTest`, `HealdanStorageServiceTest`
- Modify: `healdan-core/src/test/.../admin/signin/SignInAdministrationTest.java`, `healdan-core/src/test/.../branding/HealdanSystemInfoTest.java:23,60`
- Modify: `healdan-core/pom.xml:143-148,210-214`, `healdan-api/pom.xml:147-152,168-172`, `healdan-storage/pom.xml:125-130,146-150`, `healdan-web/pom.xml:171-176,192-196` and its comment at 86-89
- Modify: `.github/workflows/build-logicaldoc.yml` (add Task 3's check), the `CLAUDE.md` files that name these servlets or `/frontend/healdan*`

- [ ] **Step 1: Keep the one rule only a servlet test pins.** Move `HealdanSettingsSignInTest#testSavesForgetTheDiscoveryDocument` into `SignInAdministrationTest`, calling `SignInAdministration.save` and asserting `discoveryRequests` as the old test does. Run it: pass.
- [ ] **Step 2: Confirm nothing else is lost,** rule by rule, against this table; for each row open the named service and its test and confirm the rule and a test of it exist. If one is missing, add the test (and the rule) to the service before deleting.

| Servlet's own rule | Where it lives without the servlet |
|---|---|
| admin gate on every settings, storage and matter-admin method | `AdminFilter` on `/v1/admin/*`; `MatterService.create` checks admin itself; `StorageAdministrationImpl.requireAdmin` |
| settings validation in `save` (labels, mode, default class, recent days, token days and their order, origins, trash days, raising the next doc #) | `FirmSettingsService`, `AccessSettingsService`, `DocumentSettingsService` and their tests |
| provider save: `checkNewId`, group check before save, forgetting the discovery document | `SignInAdministration.save:380-426` |
| unlink checks who unlinks | `AdminFilter`; `POST /v1/admin/users/{id}/unlink` |
| search folder: Add, Write and Rename checks | `SearchFolderService` |
| `uiStart` is `app` or `classic` | dropped: Start In goes in Task 9 |
| the 1,000-id listing cap, `describeFolder`'s read check, `resolve`, an unreadable search folder answering as missing | dropped: only the Classic Interface called them; the API's own routes (`FolderResource`, `/v1/search`) have their own checks and tests |
| a missing secret key becomes `SecretKeyMissingException` | `StorageAdmin.SecretKeyMissing`, `SignInProviders.SecretKeyMissing`, `SecretKeyMissingProblem` |

- [ ] **Step 3: Delete the eight main files and six test files.** `HealdanSystemInfoTest:60` compares with the literal value `GUIBranding`'s default help address had at the base (read it from `git show <base>:logicaldoc-gui/src/main/java/com/logicaldoc/gui/common/client/beans/GUIBranding.java`); if that makes the assertion a tautology against `HealdanSystemInfo.HELP`, delete the assertion.
- [ ] **Step 4: Remove the `logicaldoc-gui` and `gwt-servlet-jakarta` dependencies** from the four POMs. Then `mvn -B -ntp -DskipTests -Dgwt.skipCompilation=true -Dmaven.antrun.skip=true -Dhealdan.web.skip=true -pl healdan-core,healdan-storage,healdan-api,healdan-web install` compiles. If a test context or fixture needs a GUI class at runtime, the failing class names it; fix the fixture, don't restore the dependency.
- [ ] **Step 5: Run** `python3 .github/scripts/check-gui-imports.py`. Expected: exit `0` with `EXEMPT` empty. Add it to `build-logicaldoc.yml` after the web-licences check, and to the docs listed in Task 3.
- [ ] **Step 6: Run the four modules' suites once** (in parallel worktrees or shards if available). Expected: pass.
- [ ] **Step 7: Update the `CLAUDE.md` files** (root :128-129; `healdan-core/CLAUDE.md`; `healdan-storage/CLAUDE.md`; nested ones that name an RPC servlet) and the Developer Guide's `how-healdan-extends-logicaldoc.md:150-154`. Commit.
- [ ] **Step 8: Open PR 2** with title `Healdan's server code: stop using the Classic Interface's classes`. Its description says Healdan's panels in the Classic Interface stop working until PR 3.

---

## PR 3: The removal

Branch `claude/classic-removal`, from `master` after PR 2. Tasks 6 to 14 are one pull request; commit after each.

### Task 6: The build stops compiling and shipping the GUI's JavaScript

**Files:**
- Modify: `pom.xml` (properties, 145-147), `logicaldoc-gui/pom.xml` (properties, 15-17), `logicaldoc-webapp/pom.xml` (36-43, 551-560, and 631-646 only if needed)
- Modify: `.github/workflows/build-logicaldoc.yml` (294-312, comment 3-4), `.github/workflows/docker-image.yml` (comment 3-4), `docker/maven-build.sh` (comments 5-24, the under-12-GB branch 53-64), `Dockerfile` if a flag there mentions GWT

- [ ] **Step 1:** Root `pom.xml` properties gain `<gwt.skipCompilation>true</gwt.skipCompilation>`, with a `Healdan:` comment naming this spec.
- [ ] **Step 2:** `logicaldoc-gui/pom.xml` properties gain `<maven.antrun.skip>true</maven.antrun.skip>` with a `Healdan:` comment (the module's `package` step fails without GWT output, `antrun.xml:53`; this skips only this module's executions).
- [ ] **Step 3:** `logicaldoc-webapp/pom.xml`: delete the GUI's `artifactItem` (551-560); set `gwt-servlet` and `gwt-servlet-jakarta` (36-43) to `<scope>provided</scope>`. Each with a `Healdan:` comment.
- [ ] **Step 4:** CI no longer passes `-Dgwt.skipCompilation=true`. It keeps `-Dmaven.antrun.skip=true` and `-Dassembly.skipAssembly=true` only if the build check still needs them for speed; try without, and keep whichever is faster and green. Rewrite the comments at 3-4 and 294-299 to say what is true.
- [ ] **Step 5:** `docker/maven-build.sh`: its memory reasoning was for the GWT compile's workers. Re-read the script, remove what only the GWT compile needed, keep the three-Maven split only if the Node build still gains from running beside the Java modules (measure both on one machine, per the script's own comments), and rewrite the comments with the new timings.
- [ ] **Step 6: Verify.** `mvn -B -ntp -s docker/maven-settings.xml -itr -DskipTests install` builds the whole reactor with no GWT compile in the log (`grep -c 'gwt-maven-plugin.*compile' build.log` shows the goal skipped), and `unzip -l logicaldoc-webapp/target/*.war | grep -ciE 'smartgwt|logicaldoc-gui|gwt-servlet|frontend\.jsp|\.cache\.js'` prints `0`.
- [ ] **Step 7:** Record the three POM edits in `docs/reference/upstream-edits.md`. Commit.

### Task 7: `web.xml` and the websocket

**Files:**
- Modify: `logicaldoc-webapp/src/main/webapp/WEB-INF/web.xml` (CRLF; comment 11-13; servlets 92-271, 276-347, 352-427; mappings 429-728, 733-736, 741-772, 781-796; welcome files 798-802)
- Create: `healdan-web/src/main/java/com/logicaldoc/healdan/app/NoWebSockets.java`, `healdan-web/src/test/java/com/logicaldoc/healdan/app/NoWebSocketsTest.java`
- Modify: `docker/tools/test/PluginInstallTest.java` (its `EDITS`, line 25), `docker/tools/test/WarGoneServicesTest.java`

**Interfaces:**
- Produces: `public class NoWebSockets implements jakarta.websocket.server.ServerApplicationConfig` whose `getEndpointConfigs(Set<Class<? extends Endpoint>>)` and `getAnnotatedEndpointClasses(Set<Class<?>>)` both return an empty set. With one such class in the web app, Tomcat deploys only what it returns, so upstream's `@ServerEndpoint("/wk-event")` on `EventEndpoint`, whose methods name GUI classes, is never deployed.

- [ ] **Step 1: `web.xml`.** Remove every servlet and mapping in the line ranges above, keeping `Download` (272-275; mappings 729-732, 737-740), `Display` (348-351; 773-780), every filter, the three listeners, the error page, `jsp-config` and the security constraint. Remove the three welcome files. Extend the `Healdan:` comment at 11-13 with one sentence naming what left and this spec. Keep CRLF. Verify: `grep -c '<servlet>' web.xml` prints `2`, and `xmllint --noout` passes.
- [ ] **Step 2: Write `NoWebSocketsTest`:** both methods return an empty set when given a set holding a class.
- [ ] **Step 3: Write `NoWebSockets`.** Run the test: pass. (`healdan-web` needs `jakarta.websocket-api` at `provided` scope if it doesn't have it.)
- [ ] **Step 4: `PluginInstallTest`.** `CorePlugin.addServlet` still writes `DashletContent` at `/data/dashletcontent` into the image's `web.xml`; that is upstream's and stays. Its address answers `404` through Task 8's filter. Leave `EDITS` as it is unless the test now fails; if it does, fix the expectation, not `CorePlugin`.
- [ ] **Step 5: Verify in a container.** Build the image and start the stack. Expected: it reaches healthy, `docker compose logs app | grep -ciE 'NoClassDefFoundError|ClassNotFoundException'` prints `0`, and a websocket upgrade to `/wk-event` doesn't get `101`. If Tomcat's scan still fails on `EventEndpoint`, fall back to deleting `WEB-INF/classes/com/logicaldoc/web/websockets/EventEndpoint.class` in `logicaldoc-webapp/pom.xml`'s antrun `package` step (one `<delete>` beside 631-632), record that upstream edit, and keep `NoWebSockets`.
- [ ] **Step 6:** Record the `web.xml` edit in `docs/reference/upstream-edits.md`. Commit.

### Task 8: The addresses

**Files:**
- Modify: `healdan-core/src/main/java/com/logicaldoc/healdan/web/GoneServicesFilter.java`, `healdan-core/src/test/.../web/GoneServicesFilterTest.java`
- Modify: `healdan-core/src/main/java/com/logicaldoc/healdan/web/LoginLandingFilter.java` and its test
- Delete: `healdan-web/src/main/java/com/logicaldoc/healdan/app/ClassicGateFilter.java`, `ClassicAddresses.java`, and their tests
- Create: `healdan-web/src/main/java/com/logicaldoc/healdan/app/SiteFilesServlet.java`, its test, `healdan-web/src/main/resources/com/logicaldoc/healdan/app/site/favicon.ico` and `robots.txt`
- Modify: `docker/rewrite.config:3`, `docker/smoke-test.sh:818-819`, `docker/tests/test-image.sh:118-119`, `docker/tests/test-api.sh:321-343`
- Modify: `healdan-web/src/main/java/com/logicaldoc/healdan/app/OldLinkFilter.java` only if Step 5 shows it must

**Interfaces:**
- Produces, in `GoneServicesFilter`:
  - `static final List<String> GONE`, the existing three plus: `/frontend`, `/data`, `/wk-event`, `/upload`, `/uploadresource`, `/thumbnail`, `/convertpdf`, `/download-attachment`, `/download-ticket`, `/zip-export`, `/stat`, `/log`, `/avatar`, `/legal`, `/dashletcontent`, `/echo`, `/sessions`, `/setup`, `/setup.jsp`, `/prev`, `/body.jsp`, `/header.jsp`, `/footer.jsp`, `/detectmobile.jsp`, `/releasecheck.jsp`, `/login`, `/pswrecovery`, `/j_spring_security_check`, `/skin`, `/skin-tahoe`, `/skin-shiva`, `/fontawesome`, `/js`, `/sc`, `/license`, `/webform`, `/view`. (`under` matches a path or anything under it, on the normalised, lowercased path.)
  - `static final List<String> MOVED = List.of("/frontend.jsp", "/mobile.jsp", "/mobile")`: a `GET` or `HEAD` there answers a `no-store` `302` to `<context path>/app/`; any other method answers `404`.
  - An old link passes through untouched: a request to `/frontend.jsp` that carries a `docId` or `folderId` parameter that `OldLink` would parse goes down the chain, so Spring Security and `OldLinkFilter` treat it as today.
- `RetiredSignInRoutesFilter`'s four addresses are now under `GONE`; delete that filter and its test if `GONE` covers every one of its patterns, else leave it.

`GoneServicesFilter` is placed first in the image's `web.xml` by `docker/tools`' `GoneServicesWebXml`, mapped `/*`, so it answers before Spring Security (which would send a signed-out `/frontend/**` to `/login.jsp`, and answer `/setup/**` with `401`).

- [ ] **Step 1: Extend `GoneServicesFilterTest` first.** Its `KEPT` list (45-48) holds `/download-ticket`, `/thumbnail`, `/convertpdf`, `/data/x.xml`, `/frontend/x`: move them to `GONE`'s cases. `KEPT` becomes `/download`, `/download/x`, `/display`, `/display/docId/7`, `/api/v1/server`, `/app/`, `/admin/`, `/signin/`, `/error.jsp`, `/login.jsp`, `/index.jsp`, `/`, `/favicon.ico`, `/robots.txt`, `/datax`, `/frontendx`, `/logs`. Add:

```java
// Every gone address, signed out, with a web session, with Basic and with a token, on GET and POST
assertGone("/frontend/document", "/data/folders.xml", "/wk-event", "/setup", "/setup.jsp", "/setup/setup",
        "/sessions/info", "/login/login", "/j_spring_security_check", "/prev/index.jsp", "/download-ticket",
        "/sc/skins/Tahoe/skin_styles.css", "/skin/style-login.css", "/fontawesome/css/all.css");
// Spellings that mean the same address
assertGone("/Frontend/document", "//frontend/document", "/data/..;/data/folders.xml", "/frontend/document;jsessionid=1",
        "/x/../frontend/document");
// The pages that moved
assertRedirects("GET", "/frontend.jsp", "/app/");
assertRedirects("HEAD", "/mobile.jsp", "/app/");
assertRedirects("GET", "/mobile/index.html", "/app/");
assertStatus("POST", "/frontend.jsp", 404);
// An old link is left to the filters after this one
assertPasses("GET", "/frontend.jsp?docId=12");
assertPasses("GET", "/frontend.jsp?folderId=5");
assertRedirects("GET", "/frontend.jsp?docId=abc", "/app/");
```

Write the three helpers in the test's existing style; each asserts `Cache-Control: no-store` and, for `404`, an empty body. A redirect's `Location` is the context path plus `/app/`, under a non-root context path too.

- [ ] **Step 2: Run it, expect failures. Implement, run again, expect a pass.** `mvn -pl healdan-core test -Dtest=GoneServicesFilterTest`.
- [ ] **Step 3: `/` and `/index.jsp`.** Widen `LoginLandingFilter` from `/login.jsp` to also answer the context root and `/index.jsp` with the redirect it gives `/login.jsp`, query string kept. A filter mapped to `""` matches only the context root; check Tomcat honours it under a non-root context path, and if it doesn't, answer the root from `SiteFilesServlet` (Step 4) with a redirect to `login.jsp`. Tests in `LoginLandingFilterTest`: `/`, `/index.jsp` and `/index.jsp?docId=3` each end where `/login.jsp` with the same query does today.
- [ ] **Step 4: `SiteFilesServlet`** (`@WebServlet({"/favicon.ico", "/robots.txt"})`) serves the two resources with their content types and `Cache-Control: max-age=86400`; any other method than `GET`/`HEAD` is `405`. `favicon.ico` is `git show HEAD:logicaldoc-gui/war/favicon.ico` (Healdan's icon, taken before Task 10 restores upstream's); `robots.txt` is `User-agent: *` / `Disallow: /`. Test: both answer `200` with the bytes; `/favicon.ico` is `image/x-icon`.
- [ ] **Step 5: Old links still work with no JSP behind `/frontend.jsp`.** Run `OldLinkFilterTest`; then in a running stack follow `/frontend.jsp?docId=<id>` signed in (expect `/app/doc/<n>`) and signed out (expect `/signin/`, then the document after signing in). Spring Security's `login-page` is `/login.jsp`, which `LoginLandingFilter` answers, so no file is needed. Fix `OldLinkFilter` only if one of these fails.
- [ ] **Step 6: Delete `ClassicGateFilter`, `ClassicAddresses` and their two tests.** `GoneServicesFilterTest` now holds the address list. Grep for remaining references (`Landing.APP` stays).
- [ ] **Step 7: `docker/rewrite.config`:** delete the `/setup` rule (line 3), so the request reaches the filter. `smoke-test.sh:819` becomes `check "GET /setup is 404" …`; `test-image.sh:118-119` become `/setup is 404` and `/setup.jsp is 404`.
- [ ] **Step 8: `test-api.sh` step 32** (321-343): the token posted to `/j_spring_security_check` now gets `404` and opens no session; label `32. CE's form sign-in is gone: the token posted there gets 404 and opens no session`. The `anonymous_link` check (213-227) stays and must still pass.
- [ ] **Step 9: Commit.**

### Task 9: Start In, the apps' links and the sentences

**Files:**
- Modify: `healdan-core/src/main/java/com/logicaldoc/healdan/web/Landing.java`, `healdan-core/.../setting/HealdanSettings.java:51,279-281`, `healdan-core/.../admin/dashboard/DashboardService.java:162,404`, `healdan-api/.../BrowserSignIn.java:131-158`, `healdan-api/.../TrashResource.java:114-115`
- Modify tests: `LandingTest`, `LoginLandingFilterTest:81-103`, `DashboardServiceTest`, `DashboardScreensTest`, `SignInResourceTest:66,290-307`, `BrowserSignInTest:51-121`, `SignInPageServletSessionTest:93-132`, `AdminDashboardResourceTest:57,66`, `TrashResourceTest:470`
- Modify: `healdan-api`'s `openapi.yaml` (3435-3437 and the prose lines the recon lists) and `openapi-admin.yaml` (8771-8776, 8822-8827 and prose)
- Modify web: `packages/shell/src/frame/PersonMenu.tsx` (17-34, 82-86), `packages/shell/src/frame/InsecureAddress.tsx:59,79-81`, `packages/shell/src/frame/SignedOut.module.css:60-70`, `packages/ui/src/strings/en-US.ts:395,428`, `apps/user/src/frame/PersonMenu.tsx:11-21`, `apps/admin/src/frame/TopBar.tsx:26,51`, `apps/admin/src/frame/LeftPane.tsx:13-14,38,174-180`, `LeftPane.module.css:19-25`, `apps/admin/src/dashboard/Attention.tsx:9,26,32`, `apps/admin/src/strings/en-US.ts` (1258-1259, 1397-1398, 1901-1902, 1951-1952), and each test the recon names
- Modify e2e: `healdan-web/web/e2e/classic-block.spec.ts` (rename to `classic-gone.spec.ts`), `signin-page.spec.ts:152`, `admin-access.spec.ts:66-85`, `e2e/CLAUDE.md`

**Interfaces:**
- Produces: `Landing.APP` stays; `Landing.CLASSIC`, `Landing.page()` with no argument's setting read, `HealdanSettings.UI_START` and `uiStart()` go. `Landing.page(User)` and `Landing.start(request)` always answer the app; if every caller then passes a constant, inline `Landing.APP` and delete the methods.
- Produces: `DashboardService`'s disk row and tile, when storage backends are off, carry no `link` (the field is already optional in the contract; if it isn't, make it so in `openapi-admin.yaml` and the app).

- [ ] **Step 1: Server tests first.** `LandingTest`: with `ui.start` stored as `classic`, an administrator and a non-admin both land at `/app/`. `BrowserSignInTest#testStartInClassicLandsANonAdminInTheApp` becomes `testAStoredStartInIsIgnored` for an administrator. `DashboardServiceTest`: the disk row with backends off has no link. `TrashResourceTest:470`: the sentence ends `…on the Admin app's Stores page.` Run: fail.
- [ ] **Step 2: Change the server code and the two contracts.** In the contracts' prose, a sentence that describes what the Classic Interface does is deleted or rewritten to what is true; the `/frontend.jsp` examples go. Run the named tests: pass. Run `healdan-api`'s contract tests (`healdan-api/CLAUDE.md` names them).
- [ ] **Step 3: Web apps.** Remove the `admin` prop from `@healdan/shell`'s `PersonMenu` (the User app keeps its own `admin` variable for the Admin item), the Classic menu item, the insecure page's link and its `.quiet` style, the Admin app's left-pane foot and `CLASSIC` export, and `Attention.tsx`'s Classic label. Strings:

| Key | New text |
|---|---|
| `admin.jobs.disableLine` | `It doesn't run on its schedule until it's enabled again here, after a restart too. A run already going on goes on to its end, unless it's stopped.` |
| `admin.settings.messages.otherLanguages` | `This message also has text in other languages ({languages}), written before Healdan had this page. People whose language is one of those are sent that text, not this one. Healdan doesn't check it, and it can't be changed here.` |
| `admin.settings.email.sentNote` | `Every email Healdan sends is kept in the folder as a document, such as sign-in and storage alerts, but never a temporary password or a link to choose one. Anyone who can open the folder can read the copies.` |
| `admin.levels.caution` | the same sentence with `, and the Classic Interface's log settings don't change it` removed |

Delete `person.classic` and `insecure.classic`. Update every test the recon lists (menu order tests lose the Classic entry; negative regexes that only guard against the word stay or go as each test's intent says).
- [ ] **Step 4:** `npm test`, `npm run lint`, `npm run typecheck` in `healdan-web/web`. Expected: pass. `grep -rn "frontend.jsp\|Classic" apps packages --include='*.ts' --include='*.tsx' -l | grep -v node_modules` lists only files where the word is in a test's negative assertion or an old-link test.
- [ ] **Step 5: e2e.** `classic-gone.spec.ts` has three tests: `an administrator's person menu has no Classic Interface, and its address lands in the app`; `the Classic Interface's services and data answer 404, for an administrator too` (`/frontend/info`, `/data/folders.xml`, each `404` with `no-store`); `an old Classic Interface link still opens its document`. `signin-page.spec.ts:152` becomes "…lands an administrator in the app". `admin-access.spec.ts` asserts Admin and Open Healdan by their own positions, not relative to Classic. Run the three specs as `e2e/CLAUDE.md` describes.
- [ ] **Step 6: File the follow-up issue** the spec calls for (other-language message text can't be edited or removed): title `Email messages: remove or edit text in other languages`, body from §5.3. Link it in the pull request.
- [ ] **Step 7: Commit.**

### Task 10: `logicaldoc-gui` returns to upstream's

**Files:**
- Restore: all of `logicaldoc-gui/` to the base, then re-apply Task 6's one-line POM property
- Modify: `logicaldoc-webapp/src/main/java/com/logicaldoc/web/service/SystemServiceImpl.java:522,537`
- Modify: `.github/scripts/check-logicaldoc-hosts.py:35`, `.github/scripts/check-logicaldoc-doc-links.py` (its skipped prefixes), their tests
- Delete: `.github/scripts/check-fontawesome-icons.py` and its test, if it has one
- Modify: `.github/workflows/build-logicaldoc.yml` (44-46; `UPSTREAM_TESTS` lines 146-149 and 156), `.github/scripts/tests/test_site_build.py` (401-406, 463-469), `.claude/skills/upstream-sync/SKILL.md:26`, `docs/reference/upstream-edits.md`

- [ ] **Step 1: Confirm LogicalDOC's credit survives** `HealdanCredits`' deletion: the sign-in app and both apps' About show it (grep the web strings for `LogicalDOC`). If one doesn't, stop and report; don't delete the credit's last home.
- [ ] **Step 2: Restore.**

```bash
BASE=$(git merge-base HEAD upstream/master)
git restore --source="$BASE" --staged --worktree -- logicaldoc-gui
```

Then re-add `<maven.antrun.skip>true</maven.antrun.skip>` and its comment to `logicaldoc-gui/pom.xml`. Verify: `git diff "$BASE" --stat -- logicaldoc-gui` lists only `logicaldoc-gui/pom.xml`, one insertion block.
- [ ] **Step 3: `SystemServiceImpl`:** restore `startTask` and `stopTask` (522, 537) to the base's signatures so they match the restored `SystemService` interface. If other Healdan edits in `logicaldoc-webapp` or its tests no longer compile against the restored GUI, restore exactly those hunks to the base's as well and list each in the commit message; PR 4 takes the rest.
- [ ] **Step 4: Compile.** `mvn -B -ntp -DskipTests -pl logicaldoc-gui,logicaldoc-webapp -am install`. Expected: success.
- [ ] **Step 5: The source checks.** Add `"logicaldoc-gui/"` to `SKIPPED_PREFIXES` in `check-logicaldoc-hosts.py` and the equivalent in `check-logicaldoc-doc-links.py`, with the header comment saying why (unbuilt into the WAR; `WarGoneServicesTest` proves it doesn't ship). Remove `ALLOWED` entries for `logicaldoc-gui` files, which would now fail as unused. Delete `check-fontawesome-icons.py`, its workflow step and its other mentions. Run all `.github/scripts/check-*.py` and `python3 -m unittest discover .github/scripts/tests`: pass, after fixing `test_site_build.py`'s two assertions (the Font Awesome one goes; the one that reads `HealdanDocumentOpener.java` reads the notice from where the User app now holds it, or goes if no source remains).
- [ ] **Step 6: `UPSTREAM_TESTS`:** remove `HealdanNamesTest`, `HealdanOpenInAppTest`, `HealdanAppLinkTest`, `HealdanTextTest`, `HealdanSignInButtonsTest`. The workflow's "a name no upstream module has fails" step passes.
- [ ] **Step 7: `docs/reference/upstream-edits.md`:** mark every `logicaldoc-gui` edit as reverted by this spec, and replace the "Outside any spec" `Menu.java` entry. Commit.

### Task 11: Restart leaves the image

**Files:**
- Delete: `docker/restart.sh`
- Modify: `Dockerfile:82`, `docker/allowed-commands.txt:3,13`, `docker/entrypoint.sh:68-74,115`, `docker/tests/test-image.sh:6,13,25-26,33,106,124-138`, `site/content/developer/tests.md:763`

- [ ] **Step 1:** Remove the `COPY` line, the allow-list line and its comment's clause, and `test-image.sh`'s Restart section with the `api-session.sh` source, `API_SESSION_DIR` and trap entry it alone used. The `PID 1 is tini, running as uid 1000` check stays; reword `entrypoint.sh:115`'s comment to the reason that remains (tini reaps processes).
- [ ] **Step 2:** `entrypoint.sh:68-74` adds allow-list lines back into an existing conf volume; confirm it no longer adds `restart.sh`'s. An existing volume keeps the old line, pointing at a file that no longer exists; that's harmless, and the upgrade note (Task 14) says nothing needs doing.
- [ ] **Step 3:** Run `docker/tests/test-image.sh`. Expected: pass, with no "restart" check. Commit.

### Task 12: The WAR test

**Files:**
- Modify: `docker/tools/test/WarGoneServicesTest.java`, `docker/tools/test/PluginInstallTest.java:41,48-50`, `docker/tools/build.sh` only if a new argument is needed

- [ ] **Step 1: Add to `WarGoneServicesTest`:**

```java
// Nothing of the Classic Interface is in the WAR
assertNoClassUnder("com/logicaldoc/gui/");          // in WEB-INF/classes and in every jar of WEB-INF/lib
assertNoClassUnder("com/smartgwt/");
assertNoClass("com/google/gwt/user/server/rpc/RemoteServiceServlet.class");
assertNoEntry("frontend.jsp", "setup.jsp", "login.jsp", "index.jsp");
assertNoEntryUnder("frontend/", "login/", "setup/", "sc/", "skin/", "prev/", "fontawesome/");
assertNoJarNamed("logicaldoc-gui", "smartgwt", "gwt-servlet");
// What replaced the GUI's files
assertClassInLibs("com/logicaldoc/healdan/app/NoWebSockets.class");
assertClassInLibs("com/logicaldoc/healdan/app/SiteFilesServlet.class");
```

Write the helpers in the test's existing style (it already checks removed plugins' classes at 59-67). `WEB-INF/classes/com/logicaldoc/gui` is already deleted by the webapp's antrun (631-632); the test now proves it.
- [ ] **Step 2: `PluginInstallTest`:** assert `logicaldoc-gui` is not among the plugins it sees, beside the six at 48-50, and fix the comment at 41.
- [ ] **Step 3:** Build the tools stage (`docker/tests/test-init.sh` does). Expected: both tests pass. To see the test fail first, run it against a WAR built from `master`. Commit.

### Task 13: The smoke test's last checks, then the whole stack

**Files:**
- Modify: `docker/smoke-test.sh` (near its final log check)

- [ ] **Step 1: Add, after every other step has run:**

```bash
check "the server log names no missing GUI or GWT class" \
  lacks 'NoClassDefFoundError|ClassNotFoundException' "$(compose logs app 2>&1 | grep -E 'com\.logicaldoc\.gui|com\.google\.gwt|com\.smartgwt' || true)"
check "GET /frontend.jsp is 302 to /app/" test "$(redirect_of "$BASE/frontend.jsp")" = "$BASE/app/"
check "GET /frontend/info is 404" test "$(http_code "$BASE/frontend/info")" = 404
check "GET /data/folders.xml is 404, signed in" test "$(curl -s -o /dev/null -w '%{http_code}' -b "$jar" "$BASE/data/folders.xml")" = 404
check "GET /favicon.ico is 200" test "$(http_code "$BASE/favicon.ico")" = 200
check "GET / ends at /signin/" test "$(final_url "$BASE/")" = "$BASE/signin/"
```

Use the script's own helpers for a redirect's target and a final URL; write `redirect_of` and `final_url` only if it has none.
- [ ] **Step 2: Run everything:** `docker/smoke-test.sh`, `docker/tests/test-image.sh`, `test-api.sh`, `test-web.sh`, `test-previews.sh`, `test-storage.sh`, `test-init.sh`, and `test-move.sh` (whose fixture was made by an old image; it must still move and start). One suite at a time. Expected: all pass.
- [ ] **Step 3: An upgrade.** Start a stack on the image built from `master`, sign in as an administrator with `ui.start` set to `classic`, stop it, start it on the new image with the same volumes. Expected: healthy; the administrator's sign-in lands at `/app/`; no `WARN` or `ERROR` repeats in the log over five minutes; the Admin app's Errors page shows nothing new.
- [ ] **Step 4:** Measure the image build's time and the `build` check's time against `master`'s last runs, for the docs. Commit.

### Task 14: The manuals and the notes

**Files:** under `site/content/` as the spec's §9 lists; `.github/scripts/tests/test_site_build.py` (365-381, a new redirect test); every `CLAUDE.md` the recon lists; `docs/ROADMAP.md`; `docs/reference/logicaldoc-ce-capability-map.md`; `.claude/skills/upstream-sync/SKILL.md`. Read `site/CLAUDE.md` first.

- [ ] **Step 1: Admin manual, pages that go.** Delete `the-classic-interface.md`, `system/interface-settings.md`, `system/scheduled-tasks/` (Background Jobs replaces it), `system/reports/`, `healdan-settings/`, with their screenshots. Each gets an `aliases:` entry on the page that replaces it (`the-admin-app`, `settings/_index.md`, `monitoring/background-jobs`, `monitoring/_index.md`, `settings/_index.md`), as #400 did for the User Guide. `system/_index.md` loses its menus-for-groups text; if nothing is left under `system/` but pages about gone screens, retire the section the same way. `test_site_build.py`'s `ADMIN_LAUNCH_PAGES` and `ADMIN_SYSTEM_PAGES` change to match, and a `test_retired_admin_pages_redirect` checks each alias, modelled on `test_retired_user_pages_redirect` (439-446).
- [ ] **Step 2: Admin manual, sections that go.** Remove every "In the Classic Interface" section, "Which Classic Screens It Replaces" table and passing comparison on the pages §9 and the recon name (17 pages with a section, 12 with a passing mention), and all nine screenshots of it. `the-admin-app/index.md` loses Start In, the links back and "What's Still in the Classic Interface". Fix every anchor link the recon lists as pointing into a removed section.
- [ ] **Step 3: User manual.** `your-profile-and-password` (73, 87-90) and `searching:108` say what the app does, with no Classic Interface.
- [ ] **Step 4: Install manual.** `upgrading.md`: a warning callout at the top and a section `## The Classic Interface, Gone`, in the page's house style ("Since December 2026, …", "From the first start after the upgrade:" bullets, ending "Nothing changes in the database, so there's nothing to do by hand."), covering: its addresses answer `404`; `/frontend.jsp` opens the app; old links still work; Start In is gone and a stored value is ignored; **Restart** is done on the host with `docker compose restart app`; LogicalDOC's form sign-in address is gone; the setup address answers `404`. Remove the older section "The Classic Interface, for Administrators Only" and the `j_spring_security_check` line at 82-83, and fix links to them. `known-limitations.md` loses its Classic group (154-228) and gains what is now simply not in Healdan, only where a person would otherwise look for it (notes, messages, tags, tickets, making a lock). `what-runs.md:75`, `troubleshooting.md`, `reverse-proxy.md:31`, `sign-in/_index.md`, `backup-and-restore.md:96`, `moving-from-mariadb.md:252` follow.
- [ ] **Step 5: Developer Guide.** `how-healdan-extends-logicaldoc.md`: a section `## The Classic Interface, Removed` after `## Dropbox, Removed` (1392), on the same pattern (what the build leaves out; what left the WAR; the image's build fails if it comes back; what an earlier install keeps; which filter answers), cross-linked from "LogicalDOC's Modules" (13-17); the GUI-hook text (18, 150-154, 448-476, 1327-1335) goes or is rewritten. `building-from-source.md`: "Skipping the GWT Compile" (66-80) goes, commands lose the flags, timings are Task 13's measurements. `continuous-integration.md`: the Font Awesome check goes, the GUI-imports check is described, the hosts and doc-links checks say they skip `logicaldoc-gui`. `tests.md`, `api.md`, `the-web-app.md`, `upstream-syncs.md`, `development-stack.md` follow the recon's line list.
- [ ] **Step 6: `CLAUDE.md` files.** Root: lines 13, 15-16, 70-71, 77, 81, 119-123, 128-129, 146, 148 are rewritten to what is true (the GUI compiles but never ships or GWT-compiles; no flags needed; feature gating is history; credits live in the apps). Nested: each line the recon lists. A passing "as the Classic tab does" comparison is simply deleted.
- [ ] **Step 7: `docs/ROADMAP.md`:** the Admin app row (683) records the retirement with this spec, this plan and the pull requests; lines 606-635 that describe the old UI as present are updated; principle 4 (46) keeps its rule and loses the present tense about the GWT UI. The capability map gets a note at its top that `logicaldoc-gui` and the webapp's GWT services are no longer shipped, with the sections it affects (§1, §4.1, the GUI-only defect rows) marked, not rewritten. `upstream-sync` skill: the Font Awesome step goes, and it says a sync's GUI changes need no merge fixes.
- [ ] **Step 8: Check.** `python3 .github/scripts/check-site-sources.py`, `check-site-links.py`, the Hugo build with `--panicOnWarning`, and `python3 -m unittest .github/scripts/tests/test_site_build.py`, as `site/CLAUDE.md` gives them. Then `grep -rniE 'classic interface|frontend\.jsp|gwt' site/content | grep -v upgrading.md` shows only the Developer Guide's "Removed" section and history that is meant to stay. Commit.
- [ ] **Step 9: Open PR 3** with title `Remove the Classic Interface`, closing #384, listing: what a person sees (§5), the upgrade (§7), what tests no longer cover (from PR 1), the build-time change measured in Task 13, and the follow-up issue from Task 9.

---

## PR 4: `logicaldoc-webapp` returns to upstream's

Branch `claude/classic-removal-webapp`, from `master` after PR 3 has merged **and** its image has run on the owner's server, so the `404`s are proven before the guards go (§6.2).

### Task 15: Restore the edits to routes that are gone

**Files:**
- Restore to the base: in `logicaldoc-webapp/src/main/java/com/logicaldoc/web/`: `ConvertPdf`, `LogDownload`, `UploadServlet`; `data/` `AttributeSetsDataServlet`, `DeletedDocsDataServlet`, `DeletedFoldersDataServlet`, `DocumentsDataServlet`, `EnvironmentDataServlet`, `JobsDataServlet`, `LockedDocsDataServlet`, `NotesDataServlet`, `TasksDataServlet`, `TemplatesDataServlet`, `TicketsDataServlet`, `VersionsDataServlet`; `service/` `AttributeSetServiceImpl`, `DocumentServiceImpl`, `FolderServiceImpl`, `LoginServiceImpl`, `MessageServiceImpl`, `SearchEngineServiceImpl`, `SearchServiceImpl`, `SecurityServiceImpl`, `SettingServiceImpl`, `SystemServiceImpl`, `TemplateServiceImpl`; `websockets/EventEndpoint`
- Delete: `data/HealdanSecrets.java`, `service/HealdanImports.java`, `service/HealdanRpcChecks.java`, `websockets/HealdanEventDelivery.java`
- Keep as they are: `util/ServletUtil.java` (`/download`, `/display`), `listener/ApplicationListener.java`, `pom.xml`, `web.xml`, `context-security.xml`, `context.properties`, `context.xml`, `log.xml`
- Tests, restore to the base: `AclDataServletTest`, `DocumentsDataServletTest`, `NotesDataServletTest`, `DocumentServiceImplTest`, `FolderServiceImplTest`, `SearchServiceImplTest`, `SecurityServiceImplTest`, `SettingServiceImplTest`. Keep `ServletUtilTest` and `contexttest.properties` if `ServletUtil`'s and `context.xml`'s kept edits need them.
- Tests, delete (Healdan's, covering restored code): `ConvertPdfTest`, `LogDownloadSecretsTest`, `SessionIdLogTest`, the nine added `data/*Test` classes, the fourteen added `service/*Test` classes, `EventEndpointPermissionTest`, and any of the helpers `AuthorMenus`, `ImpersonatingProxy`, `LogCapture`, `MemoryResponse` nothing else uses
- Keep: `TransactionProxyTemplateTest`, `CacheControlFilterTest`
- Modify: `.github/workflows/build-logicaldoc.yml` (`UPSTREAM_TESTS` 101-175), `.github/scripts/check-gui-imports.py` (if PR 2 or 3 added an `EXEMPT` entry), `docs/reference/upstream-edits.md`, the specs' upstream-edit lists that name these files, `site/content/developer/tests.md`, `how-healdan-extends-logicaldoc.md`, the capability map's defect rows for these routes

- [ ] **Step 1: Before restoring each file, read its Healdan diff** (`git diff $BASE -- <file>`) and sort every hunk: (a) guards a route that is gone: restore; (b) is reached from a route or code that still runs (for example something `ServletUtil`, `ApplicationListener`, a listener, a Spring bean or `logicaldoc-core` calls): keep, and say which caller. Write the sort into the pull request's description. If a file is all (a), restore it whole with `git restore --source="$BASE" -- <file>`.
- [ ] **Step 2: Restore and delete** as sorted. `SessionIdLogTest` covers `UploadServlet` and `SecurityServiceImpl`, both restored, so it goes.
- [ ] **Step 3: Compile and run what remains.** `mvn -B -ntp -DskipTests -pl logicaldoc-webapp -am install`, then the kept upstream tests: `mvn -pl logicaldoc-webapp test -Dtest='ServletUtilTest#testDownloadDocument+CacheControlFilterTest+TransactionProxyTemplateTest'`. Expected: pass.
- [ ] **Step 4: `UPSTREAM_TESTS`:** remove every entry the recon lists under `/frontend/*`, `/data/*`, `/convertpdf`, `/log`, `/wk-event` and the mixed one (lines 108, 110-115, 120-124, 130-131, 133-145, 150-151, 158, 161, 163, 170 at the time of writing; match by name, not number). Keep `ServletUtilTest#testDownloadDocument`, `CacheControlFilterTest`, `TransactionProxyTemplateTest` and every entry outside `logicaldoc-webapp`.
- [ ] **Step 5: Verify.** `git diff "$BASE" --stat -- logicaldoc-webapp/src/main/java` lists only `ServletUtil.java`, `ApplicationListener.java` and any file Step 1 sorted a hunk of as (b). Build the image; run `docker/smoke-test.sh` and `test-api.sh`. Expected: pass; the WAR test of Task 12 still passes.
- [ ] **Step 6: Docs.** `docs/reference/upstream-edits.md` and the specs' lists mark these edits reverted; the Developer Guide's tests page drops the deleted classes; the capability map's defect rows for these routes say the route is gone. Run the site's checks. Commit.
- [ ] **Step 7: Open PR 4** with title `logicaldoc-webapp: return the Classic Interface's services to upstream's`.

---

## Self-review notes

- **Spec coverage:** §5.1 Tasks 8, 13; §5.2 Task 8; §5.3 Task 9; §5.4 Tasks 9, 11, 14; §6.1 Task 6; §6.2 Tasks 7, 10, 15; §6.3 Tasks 3-5, 8; §6.4 Task 8; §6.5 Task 10; §7 Tasks 11, 13; §8.1 Tasks 12, 13; §8.2 Tasks 8, 9; §8.3 Task 3; §8.4 Tasks 1, 2; §8.5 Tasks 10, 15; §9 Task 14; §10 the four pull requests; §11 Tasks 6, 7, 10, 15.
- **Left to the builder by the spec, decided here:** the GWT compile is turned off by a root POM property and the GUI's antrun by a property in its own POM (Task 6); `GoneServicesFilter` answers the new addresses (Task 8); `EventEndpoint` is kept from deploying by a `ServerApplicationConfig`, with a fallback (Task 7); storage keeps `StorageRecords` and gains package-private state classes (Task 4).
- **Found while planning, for the owner to know:** Healdan makes thumbnails only for Office files; a PDF's or an image's was only ever made on request by LogicalDOC's `/thumbnail`, which is gone for non-admins since #368 and for everyone after this (Task 1, Step 6).
