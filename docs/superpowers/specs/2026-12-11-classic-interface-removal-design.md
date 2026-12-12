# Removing the Classic Interface: design

- **Date:** 2026-12-11
- **Status:** approved (owner, 2026-12-11), after a design session the same day and a builder's review.

As in the roadmap, **(owner)** marks what the owner decided, and **(call)** marks Claude's proposal.

## 1. Decision

Healdan no longer ships the Classic Interface, LogicalDOC's GWT web UI. Nothing of it is in the WAR: not its pages,
its compiled JavaScript, its skins, its jar or SmartGWT's. Every address that served only it answers `404`, for
administrators too, with no setting to bring it back. (owner)

The removal is "unplug it and stop shipping it" (§4, approach 2). `logicaldoc-gui` stays in the Maven reactor and
still compiles as plain Java, because upstream's classes in `logicaldoc-webapp` are compiled against it. Taking it
out of the reactor is a later follow-up, not part of this work. (owner)

The folders stay, as they did for the services #385 and #397 stopped building, so an upstream sync doesn't conflict
on a deleted file.

## 2. Why

- **The User app and the Admin app replace it.** It has been for administrators only since #368, and everything an
  administrator still needed from it has been built or dropped on purpose: the Admin app's Stage 2 (#343), what
  Stage 2 missed (#373, in #398 and #399), what only it could read or write (#390, in #400), and deleting a person
  (#340, in #401).
- **Work on it is wasted,** and flaws only it reaches aren't worth fixing (owner, 2026-12-11).
- **It's most of what upstream changes.** Upstream edits `logicaldoc-gui` more than any other module, and Healdan
  edits about 50 of its files and adds 60 of its own there. Once Healdan's edits are gone, the module never
  conflicts in a sync again (§6.5).
- **It's attack surface an administrator's session opens:** 16 GWT services, 53 `/data/*.xml` servlets, the setup
  wizard's routes and a websocket, none of which Healdan's apps use.
- **The image's build loses the GWT compile,** two to three minutes of it.

## 3. Goals

### Goals

- No Classic Interface file or class in the WAR, checked by a test that fails the image's build (§8).
- Every address that served only the Classic Interface answers `404`, signed in or not (§5).
- Old links people have already sent keep working (§5.2).
- `logicaldoc-gui` equals upstream's at the last sync, file for file (§6.5).
- Healdan's server code imports nothing from `com.logicaldoc.gui` or `com.google.gwt` (§6.3).
- An existing install upgrades by taking the new image, with nothing to do by hand (§7).
- The manuals stop describing it (§9), which finishes #384.

### Not goals

- Taking `logicaldoc-gui` out of the reactor, or stopping the compile of the webapp's GWT service classes
  (approach 3; a follow-up, owner).
- Deleting upstream's files, in `logicaldoc-gui` or `logicaldoc-webapp`.
- Removing CE's server code the Classic Interface called (notes, messages, tickets, tags, contacts and so on in
  `logicaldoc-core`). It stays, unreached.
- New features in either app. Whatever the Classic Interface alone still does on the day goes away (§5.4).

### What would make this a failure

- The stack starts, but something fails only at runtime because a class it loads needs a GUI or GWT class that no
  longer ships.
- A person following an old link, or signing in, lands on a `404` or a blank page.
- An existing install fails to start, or logs a repeating warning, because of what the Classic Interface left behind.

## 4. Approaches

1. **Unplug it.** Stop the GWT compile, take the Classic servlets and pages out of the WAR's `web.xml`, answer `404`.
   The GUI's jar and SmartGWT still ship, unused. Lowest risk, as no class can go missing, but the WAR carries dead
   jars and Healdan's server code stays tied to GUI classes.
2. **Unplug it and stop shipping it. Chosen (owner).** As 1, and the GUI's plugin zip leaves the WAR, Healdan's
   RPC servlets and GWT client code are deleted, and Healdan's server code moves off GUI classes. Everything a
   person or a sync would notice is done. Its risk is the first failure in §3, which §8's tests are for.
3. **Take the GUI out of the build.** As 2, and `logicaldoc-gui` leaves the reactor, with the 30 webapp files that
   use GUI or GWT classes excluded from compilation. The cleanest build, but it needs lasting edits to upstream's
   `logicaldoc-webapp/pom.xml` and its tests, which cost something at every sync. A follow-up (owner).

## 5. What a person sees

### 5.1 Addresses

`healdan-web`'s `ClassicAddresses` already sorts every address the WAR maps into three lists, and its test checks
that none is missing. The removal follows those lists:

| Addresses | Today | After |
|---|---|---|
| `REDIRECTED`: `/frontend.jsp`, `/mobile.jsp`, `/mobile/*` | the Classic Interface for an administrator; `302` to `/app/` for anyone else | `302` to `/app/` for everyone, signed in or not (the app sends a signed-out person to sign in) (call) |
| `CLOSED`: `/frontend/*`, `/data/*`, `/wk-event`, `/upload`, `/uploadresource`, `/thumbnail`, `/convertpdf/*`, `/download-attachment`, `/zip-export`, `/stat`, `/log`, `/avatar`, `/legal`, `/dashletcontent`, `/echo`, `/sessions/*`, the JSP fragments | served to an administrator; `403` for anyone else | `404` for everyone, signed in or not |
| `/setup`, `/setup.jsp`, `/setup/*` | `403`, from Tomcat's rewrite valve (`docker/rewrite.config`), before the web app | `404`: the valve's rule goes and the filter answers |
| `/download-ticket`, `/prev/*` (the shared link's page and the viewer) | open: a ticket's download and its page | `404`. Tickets were dropped for good (owner, 2026-12-11) |
| `/login.jsp`, `/index.jsp`, `/` | redirect to `/signin/` or on to the landing page | the same redirects, from Healdan's code, as the JSP files no longer ship (§6.4) |
| `/display`, `/display/*`, `/download`, `/download/*` | old links and the downloads LogicalDOC's emails link to | unchanged |
| `/signin/*`, `/api/*`, `/app/*`, `/admin/*`, `/error.jsp` | Healdan's | unchanged |

- A `404` here is plain, `no-store`, with no body, set directly and never through `sendError`, as
  `GoneServicesFilter` answers. (call)
- **These answers come before Spring Security.** Spring Security is in `web.xml` and runs before any `@WebFilter`,
  and `context-security.xml` sends a signed-out `/frontend.jsp`, `/frontend/**`, `/data/**` and `/wk-event` to
  `/login.jsp`, answers `/setup/**` and `/sessions/**` with a basic-auth `401`, and opens `/download-ticket`. Only
  `GoneServicesFilter` runs first, placed there by the image (`docker/tools`' `GoneServicesWebXml`). So §5.1's
  `404`s and the `/frontend.jsp` redirect go through that mechanism, widened, not through a new `@WebFilter`. One
  test lists every pattern and its answer, as `ClassicAddressesTest` does today.
- The GUI's static folders and module files are in no list today and join the `404`s: `/skin/*`, `/skin-Tahoe/*`,
  `/skin-Shiva/*`, `/fontawesome/*`, `/js/*`, `/sc/*`, `/login/*`, `/setup/*`, and `urlrewrite.xml`'s `/license/`,
  `/webform/*` and `/view/*`, which redirect to JSPs that no longer exist.
- `/frontend.jsp` redirects, where it could answer `404`, because administrators have it bookmarked and
  `ui.start = classic` installs land on it out of habit. (call)
- `j_spring_security_check`, LogicalDOC's form sign-in, answers `404`, through the same mechanism, as it is Spring
  Security's own `login-processing-url`. Nothing in the sign-in app or the API posts to it; only `test-api.sh`'s
  step 32 does, which changes to expect the `404`.

### 5.2 Old links

`OldLinkFilter` keeps answering `/display?docId=`, `/display/docId/N`, `/frontend.jsp?docId=` and the `folderId`
forms, for everyone, as it does now. Nothing about them changes. The builder checks the filter still runs for
`/frontend.jsp` once no JSP is behind it.

### 5.3 The apps

- **Classic Interface** leaves the person menu (`@healdan/shell`'s `PersonMenu`, and its `admin` prop if nothing
  else reads it), the Admin app's left pane (`LeftPane.tsx`), and the insecure-address page's small link
  (`InsecureAddress.tsx`, and the sign-in app's `Insecure`).
- **Start In** goes. `ui.start` is no longer read: `Landing.page()` always answers the app, and `Landing.CLASSIC`
  leaves. The key stays in `hd_setting` on installs that have it, unread; no seed step removes it. (call)
  The Admin app's Dashboard and `GET /v1/server`, or wherever else `uiStart` shows, stop reporting it.
- Any sentence in either app that names the Classic Interface is rewritten or removed. Three in the Admin app name
  it as the only remedy (`en-US.ts`: other-language message text, the Notify credentials email, enabling a job);
  each is reworded to say what is true without it. For other-language message text that means saying it can't be
  changed, though it is still sent; cleaning that text up is a separate issue, filed with the removal. (owner)
- The Dashboard's full-disk row (`DashboardService`'s `SETTINGS(Landing.CLASSIC)`, used when storage backends are
  off) loses its link and says in words what to do, as the Admin app has no screen for CE's storage. (call)

### 5.4 What goes away with it

Decided before this design, and listed so nothing is a surprise:

- Notes, messages, tickets, tags, contacts, sending a document by email from the server, CE's dashlets, the gallery
  view, the text-content editor, Merge, Split, Summary, bookmark descriptions, Make Immutable (until Declare as
  Record), and making a lock (the app only unlocks). (owner, 2026-12-11, on #345)
- The Protocols, Proxy, Parameters, Auditing, API Calls and Tickets screens. (Stage 2 spec §5)
- **Restart from the browser.** The Classic Interface's Administration › Restart runs the image's `restart.sh`. Neither
  app has it. After the removal an administrator restarts the stack on its host (`docker compose restart app`).
  (owner) `restart.sh`, its line in the `Dockerfile` and in `allowed-commands.txt`, the reasoning about it in
  `entrypoint.sh` and `test-image.sh`'s check of it leave with the button.
- The setup wizard. The container never ran it, and the Install manual never offered it.

## 6. The build and the code

### 6.1 The GUI module

- `logicaldoc-gui` stays in the reactor and compiles its Java. Its GWT compile never runs, in any build:
  the builder chooses how (a property set in the root or parent POM, or `docker/maven-build.sh` and CI passing
  `-Dgwt.skipCompilation=true`), preferring whatever edits the fewest upstream lines.
- Its plugin zip is no longer an `artifactItem` in `logicaldoc-webapp/pom.xml`, so nothing of it reaches the WAR:
  the jar, SmartGWT, `plugin.xml`, the JSPs, `favicon.ico`, `robots.txt`, the skins and the JavaScript.
- With the zip unused, the module's antrun step, which fails without GWT output, has to be skipped or made harmless
  for the module in every build. Today CI skips antrun for every module and so can't build plugin zips; the builder
  finds the least upstream edit that lets the other modules' antrun steps run.
- `gwt-servlet` and `gwt-servlet-jakarta`, which `logicaldoc-webapp/pom.xml` holds at compile scope, leave the WAR
  too, by becoming `provided` there.
- `logicaldoc-gui`'s `plugin.xml` declared `Feature` extensions (`f5`, `f11`, `f22`, `f24`, `f25` and more). The
  builder checks nothing on the server reads `Feature_<n>` for them (Healdan's rules never rely on features), and
  names any that does in the plan.

### 6.2 The webapp module

Upstream's Java in `logicaldoc-webapp` is not deleted or excluded: it compiles as now.

- `web.xml` loses every servlet, mapping, filter and listener that serves only the Classic Interface: the 16
  `/frontend/*` services, the `/data/*.xml` servlets, `/login/*`, `/setup/*`, `/sessions/*`, `/upload`,
  `/uploadresource`, `/thumbnail`, `/convertpdf/*`, `/download-attachment`, `/download-ticket`, `/zip-export`,
  `/stat`, `/log`, `/avatar`, `/legal`, `/dashletcontent`, `/echo`, and the welcome files that name JSPs. Each
  removal is named in `web.xml`'s existing Healdan comment, as #385 and #397 did. It is made in upstream's file,
  not in the image's rewrite of it (`docker/tools`' `GoneServicesWebXml`), because every WAR the build makes, not
  only the image's, must name no class it no longer ships. The cost is a conflict when a sync edits those lines,
  which the `upstream-sync` skill resolves by keeping Healdan's side and sorting each address upstream's adds.
- `/wk-event` is registered by annotation (`@ServerEndpoint` on `EventEndpoint`), so taking it out of `web.xml`
  isn't enough, and its class loads GUI classes. The builder stops the container deploying it, with the smallest
  edit that survives a sync. `HealdanEventDelivery`, Healdan's hook there, stays until the fourth pull request
  deletes it with its test, as the bullet on Healdan's edits below and §10 give it.
- Thirty of the module's files import GUI or GWT classes. Apart from `EventEndpoint`, none is registered by
  annotation or as a Spring bean, so once `web.xml` stops naming them nothing loads them. The builder confirms this
  for all thirty (§8.1 is the check that would catch a miss).
- **Healdan's edits here are reverted, in a fourth pull request after the removal.** (owner) Healdan has edited
  30 upstream files in this module and added 4 (about 2,650 lines), nearly all guarding routes that now answer
  `404` (`/frontend/*`, `/data/*`, `/upload`, `/convertpdf`, `/log`). They stay through the removal, so the guards
  hold until the `404`s are proven on a running stack, and then go: each edited file returns to upstream's, and
  Healdan's added files (`HealdanRpcChecks`, `HealdanImports`, `HealdanEventDelivery` and the fourth) are deleted
  with their tests. An edit that protects data on a route that still exists (`/download`, `/display`) stays. The
  one exception to the timing is an edit that pairs with a GUI file §6.5 reverts (`SystemServiceImpl`'s `startTask`
  and `stopTask`, which match the `throws ServerException` Healdan added to the `SystemService` interface), which
  reverts with it so the module still compiles.
- Spring Security's configuration and `urlrewrite.xml` lose their entries for addresses that no longer exist, only
  where leaving them would break a start or a redirect. Otherwise they stay as upstream's.

### 6.3 Healdan's server code

- The five RPC servlets go (`HealdanLookupServiceImpl`, `HealdanSearchFolderServiceImpl`,
  `HealdanSettingsServiceImpl`, `HealdanMatterServiceImpl`, `HealdanStorageServiceImpl`), with
  `HealdanRemoteService` and their tests. Before deleting each, the builder checks every rule it enforced is also
  enforced by the service the Admin app's API calls, and moves any that isn't.
- The other seven files that import GUI classes (`HealdanSessions`, `SignInBeans`, `SmokeStorageSeed`,
  `StorageAdmin`, `StorageAdministrationImpl`, `BackendDrafts`, and whichever of the above survive) move to Healdan's
  own types: the `GUI*` beans in `com.logicaldoc.gui.frontend.client.healdan.beans` become plain classes or records
  in `healdan-core` or `healdan-storage`, and `ServerException`, `AccessDeniedException`,
  `InvalidSessionServerException` and `SecretKeyMissingException` become Healdan's own exceptions or the ones the
  API already maps.
- `healdan-core`, `healdan-api`, `healdan-storage` and `healdan-web` drop their Maven dependency on
  `logicaldoc-gui`. A source check (§8.3) keeps it that way.
- `ClassicGateFilter`, `ClassicAddresses` and their tests go: there is nothing left to gate, and
  `GoneServicesFilter` and its test hold §5.1's list.
- `LoginLandingFilter` stays, widened as §6.4 needs. `RetiredSignInRoutesFilter` goes if `GoneServicesFilter`'s
  list covers its four addresses.
- Seed steps that only arranged the Classic Interface's menus (`DashboardMenusSeed`, `DetailsMenuSeed`,
  `hide-dropbox` and the like) are unchanged, as a shipped step never changes. They keep running on a fresh
  database and change rows nothing reads.

### 6.4 Pages that came from the GUI's zip

The zip supplied a few files Healdan still relies on. Each gets a replacement in Healdan's modules:

- `/`, `/index.jsp` and `/login.jsp`: today `index.jsp` redirects to `login.jsp`, which `LoginLandingFilter`
  redirects to `/signin/`. A Healdan filter or servlet answers all three with the same redirects, query string kept,
  so signed-out old links still work.
- `favicon.ico` and `robots.txt`: served from `healdan-web`, the favicon being Healdan's own (it's a Healdan edit
  in the GUI's folder today), `robots.txt` disallowing everything as upstream's does.
- `error.jsp` is the webapp's own and stays.

### 6.5 Healdan's GUI code

- The 60 files under `logicaldoc-gui/.../client/healdan/` are deleted.
- Every upstream file Healdan edited in `logicaldoc-gui` (about 50, among them `MainMenu`, `AdminMenu`, `Menu`,
  `LoginPanel`, `Setup`, `header.jsp`, `favicon.ico`, `style-login.css`) is restored to upstream's content at the
  merge base with `upstream/master`, keeping upstream's line endings (many are CRLF).
- Done means `git diff <merge base> -- logicaldoc-gui` is empty, except where §6.1 needs a POM edit, which is then
  listed in `docs/reference/upstream-edits.md`.
- `HealdanCredits` goes with them. LogicalDOC's credit stays where the apps and the sign-in page already show it;
  the builder confirms both do before deleting it.
- `docs/reference/upstream-edits.md` and each spec's list of GUI edits are marked as reverted by this work, and the
  `UPSTREAM_TESTS` entries that cover only reverted edits leave the workflow.
- `check-fontawesome-icons.py` only guards the GUI. It leaves `build` and the repository, with its mentions in the
  `CLAUDE.md` files, the `upstream-sync` skill, the Developer Guide and `test_site_build.py`.
- Restoring upstream's files brings back what Healdan took out of them: LogicalDOC's hosts (`GUIBranding`,
  `releasecheck.jsp`), links to its docs, and Font Awesome Pro icons. None of it ships or runs any more, so
  `check-logicaldoc-hosts.py` and `check-logicaldoc-doc-links.py` skip `logicaldoc-gui`, as they skip the other
  folders the build leaves out, and §8.1's WAR test is what proves the folder doesn't ship.

## 7. Existing installs

- **Nothing to do by hand.** Taking the new image is the whole upgrade.
- The GUI plugin has no plugin class, so it never had an install marker, and the start-up tool only installs the
  `*-plugin.jar` files it finds in the WAR. An install keeps at most a leftover folder under the repository
  volume's plugins folder, which nothing reads and nothing warns about.
- `ConfigPlan.REPLACED_DEFAULTS`' `cachecontrol` entry existed for the GWT loaders. It stays, as existing installs
  still carry the old value, unless the builder finds the key itself is now unread.
- `ui.start`, the Classic Interface's menu rows and ACLs, saved grid layouts and other per-user GUI settings stay in
  the database, unread.
- An administrator with the Classic Interface open during the upgrade gets `404`s from its next call. Its page
  redirects to the app on a reload.

## 8. Tests

### 8.1 The WAR

`docker/tools`' `WarGoneServicesTest` (or a sibling) fails the image's build when the WAR has:

- any class under `com.logicaldoc.gui`, any SmartGWT class, or `gwt-servlet`'s `RemoteServiceServlet`;
- `frontend.jsp`, `setup.jsp`, `login.jsp`, or a `frontend/`, `login/`, `setup/` or `sc/` folder;
- `logicaldoc-gui` among the plugins `PluginInstallTest` sees.

A start-up check catches what a file list can't: the smoke test already fails on an `ERROR` in the server log, and
it gains a check that the log has no `NoClassDefFoundError` or `ClassNotFoundException` naming `com.logicaldoc.gui`
or `com.google.gwt` after every step has run.

### 8.2 Addresses

- A unit test lists every pattern of §5.1 and the answer each gets, signed out, as a non-admin and as an
  administrator.
- `healdan-web/web/e2e/classic-block.spec.ts` becomes a spec for the removal: an administrator at `/frontend.jsp`
  lands in the app, a `/frontend/*` and a `/data/*` address answer `404`, and an old link still opens its document.
  `signin-page.spec.ts` loses what it says about the Classic Interface.

### 8.3 Source checks

A check in `build`, beside the others in `.github/scripts/`, fails on an import of `com.logicaldoc.gui` or
`com.google.gwt` in a `healdan-*` module or in `docker/tools`, naming the file and line. Healdan's files in
`logicaldoc-webapp` are exempt, by name, until the fourth pull request deletes them (§6.2), which also removes the
exemption.

### 8.4 The Docker tests

Every step that drives the Classic Interface moves to Healdan's API or goes. Those that have an equivalent, or none,
today are done **first, in their own pull request** (as #379 did before removing the REST service):

- `smoke-test.sh`: the GWT-RPC helpers (`gwt_long`, `rpc_types`, `rpc`), creating a matter and disabling `apiuser`
  through the Classic Interface's services (both exist in the admin API), and the GWT loader cache check (§13 of the
  Docker spec).
- `test-previews.sh`, `test-move.sh`, `test-storage.sh` and `lib/api-session.sh`: each use of `/thumbnail`,
  `/convertpdf`, `/data/*` or a ticket. Where Healdan's API has no equivalent (the tile, a ticket's row), the check
  goes, with a line in the pull request saying what is no longer covered and why that's acceptable.

The checks of behaviour the removal itself changes go with it, in the third pull request:

- `smoke-test.sh`'s `GET /setup is 403`, which becomes `404`.
- `test-image.sh`: the Restart check (§5.4), which goes with the button and `restart.sh`, and the two `/setup` checks,
  which become `404`.
- `test-api.sh`: `/frontend.jsp?anonymous=login` still ends at `/signin/`.

### 8.5 Upstream's tests

`logicaldoc-gui`'s and `logicaldoc-webapp`'s own tests don't run in CI apart from `UPSTREAM_TESTS`. Those that
covered reverted edits leave the list (§6.5); the rest stay.

## 9. Docs

Docs change in the same pull request as the code they describe.

- **Admin manual** (34 pages mention it): the Classic Interface's own page goes, with a redirect; every "in the
  Classic Interface" section and comparison goes; `the-admin-app` and `healdan-settings` lose Start In and the links
  back.
- **User manual** (2 pages left): the last mentions go.
- **Install manual** (7 pages): Known Limitations and Upgrading say what's true now, with an upgrade note for this
  release: the Classic Interface is gone, its addresses answer `404`, Restart is done on the host, and nothing needs
  doing by hand.
- **Developer Guide** (8 pages): a "The Classic Interface, Removed" section beside the others (WebDAV, CMIS and
  REST; SOAP; Dropbox), saying what was removed, what stays in the repository unbuilt and why. How Healdan Extends
  LogicalDOC stops describing GUI hooks, Building from Source loses the GWT compile and its flags, and the pages on
  CI and the image follow §8.
- **Screenshots** that show the Classic Interface are replaced or removed.
- **`CLAUDE.md` files:** the root's GWT, Font Awesome, feature-gating and `healdan-core` GUI paragraphs, and the
  nested ones (`healdan-core`'s `web/`, `healdan-web`, `docker`, `docker/tests`, `.github`, `e2e`).
- **`docs/ROADMAP.md`:** the Admin app row records the retirement; principle and glossary lines that describe the
  old UI as present are updated. `docs/reference/logicaldoc-ce-capability-map.md` marks the GUI as unbuilt.
- **Memory of the build's speed:** `docker/maven-build.sh`'s comments and the Developer Guide's timings are
  measured again, not estimated.

This closes #384.

## 10. Order of work

Four pull requests, each green on its own: (call; the fourth, owner)

1. **The Docker tests leave the Classic Interface** (§8.4's first list). No behaviour changes.
2. **Healdan's server code leaves the GUI's classes** (§6.3's bean and exception moves, with the RPC servlets
   deleted and the source check of §8.3). The Classic Interface still ships and works for administrators, except
   Healdan's own panels in it (Healdan Settings, Sign-In, Storage, the matter dialogs), which stop working here
   because their services are gone. The app's Classic Interface links stay until 3.
3. **The removal:** §5, §6.1, §6.2, §6.4, §6.5, §7, §8.1, §8.2, §8.4's second list and §9.

4. **The WAR module returns to upstream's** (§6.2): Healdan's edits to routes that are gone are reverted, with their
   `UPSTREAM_TESTS` entries and their rows in `docs/reference/upstream-edits.md`.

If 2 and 3 merge within a day of each other, the gap where Healdan's Classic panels are broken doesn't matter. If
the builder finds they can't, 2 folds into 3.

## 11. Upstream edits

Listed here as the roadmap asks, to be completed in the plan with exact lines:

| File | Edit | Why |
|---|---|---|
| `logicaldoc-webapp/pom.xml` | the GUI plugin zip's `artifactItem` removed | nothing of the GUI ships |
| `logicaldoc-webapp/src/main/webapp/WEB-INF/web.xml` | the Classic servlets, mappings and welcome files removed | §6.2 |
| `logicaldoc-webapp/.../websockets/EventEndpoint.java` (or a deployment setting, if one avoids the edit) | not deployed | it loads GUI classes at start |
| `pom.xml` (the root) and `logicaldoc-gui/pom.xml` | the GWT compile and the GUI's antrun step off | §6.1 |
| every other Healdan-edited file in `logicaldoc-gui` | **reverted** to upstream's | §6.5 |
| Healdan's edits in `logicaldoc-webapp` to routes that are gone (30 files) | **reverted** to upstream's, in the fourth pull request, but for `SystemServiceImpl`'s `startTask` and `stopTask`, reverted with the GUI | §6.2 |
| `logicaldoc-webapp/.../data/NotesDataServlet.java` | kept: the Maven repository spec's edit, which drops a branch on Oracle's timestamp type, stays in the fourth pull request | the build has no Oracle driver, so upstream's file doesn't compile (changed in the build) |
| `logicaldoc-webapp/.../listener/ApplicationListener.java` | `sessionDestroyed` no longer asks `UploadServlet` to clean a session's uploads, in the fourth pull request (`ApplicationListenerTest`) | upstream's clean-up warned `Empty SID, cannot identify the upload folder to clear` at the end of every HTTP session that never signed in, many times a day, and logged a signed-in session's upload folder, named by its whole id, at debug, and `/upload` is gone (changed in the build: the fourth pull request asked only when the session had a `sid`, and the pull request after it dropped the call) |

## 12. Left to the builder

- How the GWT compile and the GUI's antrun step are turned off with the fewest upstream lines (§6.1).
- Whether `GoneServicesFilter` or a sibling answers §5.1's `404`s, and where its pattern list lives.
- How `EventEndpoint` is kept from deploying.
- The names and packages of Healdan's replacements for the GUI beans and exceptions.
- Which Docker test checks move and which go (§8.4), each justified in its pull request.
- Whether pull requests 2 and 3 stay separate (§10).
