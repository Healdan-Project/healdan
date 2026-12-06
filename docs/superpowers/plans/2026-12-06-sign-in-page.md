# Healdan's Own Sign-In Page Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Replace LogicalDOC's GWT `login.jsp` with Healdan's own sign-in page at `/signin/`, with the forced password change and a one-link Forgot Your Password?, and switch off the GWT page's leaky routes.

**Architecture:** A third small app in the web workspace (`apps/signin`), served by `SignInPageServlet`, talks to five new public JSON routes in `healdan-api` that sign the browser in to CE's web session the way M4's provider sign-in already does (`BrowserSignIn`). Reset links live in a new Flyway table (`hd_password_reset`) behind `healdan-core`'s `PasswordResets`. A cut-over task points every way in at `/signin/`; nothing upstream is edited.

**Tech Stack:** Java 25, CXF JAX-RS, Spring, PostgreSQL 18 (Flyway), JUnit 4; React 19, TypeScript, Vite 8, Vitest, Playwright; C# (.NET 10) for the helper's wording.

**Spec:** `docs/superpowers/specs/2026-12-06-sign-in-page-design.md` (cited as "spec §n"), with its mockups in `docs/superpowers/specs/2026-12-06-sign-in-page-mockups/`. Read the spec before any task.

**Start from:** `master` once PR #348 (`claude/classic-must-fix`) has merged: Tasks 3, 5 and 9 build on its `OwnPasswordResource` and `ChangePassword`.

## Global Constraints

- **No upstream file changes** (spec §12.1). Healdan's servlets and filters register by annotation (`@WebServlet`, `@WebFilter`), never in `web.xml`.
- **Addresses:** the page `/signin/`; `/signin/forgot`; `/signin/new-password#<token>`; M4's refusals `/signin/?signin=<code>`; after the apps' Sign Out `/signin/?signed-out`.
- **The routes** (spec §8.1): `POST /api/v1/session`, `POST /api/v1/session/password`, `POST /api/v1/password-reset`, `POST /api/v1/password-reset/check`, `POST /api/v1/password-reset/complete`; all `@Public`, each refusing a broken web-session rule `403 web-session-refused` and a Bearer header `403 web-session-only`; landings answered as a path, never an absolute address (spec §7.3, D15).
- **Server sentences**, exactly:
  - `401 sign-in-failed`: "The username or password is wrong."
  - `403 account-refused`: "This account can't sign in now. Contact an administrator."
  - `401 password-must-change`: "Your password has to change before you can sign in."
  - `409 refused` at `POST /v1/session/password` when it needn't change: "Your password doesn't have to change. Sign in with it."
  - `410 link-expired`: "A link to choose a new password works once, within 15 minutes of being sent. Ask for another."
  - `429 too-many-attempts`: `AuthResource.throttled`'s own ("Too many failed sign-ins. Try again in 15 minutes.").
- **"Contact an administrator."** replaces "Ask an administrator." in every sign-in sentence, and "Try again, or contact an administrator." replaces "Try again, or ask an administrator." (spec §6.5).
- **Reset links** (spec §9): 32 bytes from `SecureRandom`, base64url without padding (43 characters); stored only as its SHA-256 in lower-case hex; 15 minutes; one live link per account; none sent less than 1 minute after the account's last; the link `<public address>/signin/new-password#<token>`; offered only with `PublicAddress.configured()` present, `OutgoingEmail.isSetUp()` and `gui.lostpassword.show` on.
- **Licence headers** on every new source file (`SPDX-FileCopyrightText: 2026 The Healdan Project`, `SPDX-License-Identifier: LGPL-3.0-only`), but never on the Flyway migration.
- **Labels** in Title Case, British spelling; the page's words are spec §6's, which the catalogue in Task 8 lists.
- **Healdan's Java tests** run on PostgreSQL (`docker/tests/test-db.sh start`); `healdan-api`'s and `healdan-web`'s need `healdan-core` installed with its test-jar (`mvn -pl healdan-core -DskipTests install`) after any change there.
- **A username a person types** is trimmed in Java before any lookup that compares it (root `CLAUDE.md`, Persistence); `POST /v1/session` passes it to CE's chain as typed, as `AuthResource` does.

## Review Focus

1. **The button pressed twice, or Enter held:** one request, one session. Task 8 pins it (the button is disabled while a request is on its way, and a second submit sends nothing).
2. **Signing in at another name than the public address** (an IP, `healdan.local`): the person stays on the name they used. Tasks 2 and 4 pin that landings are paths.
3. **The reset link opened in another browser,** with no HTTP session and no cookie from the ask: it still works. Task 6 pins it.
4. **The token left in the address bar and the browser's history** after the link opened: the page takes the fragment out with `history.replaceState` before it asks the server. Task 10 pins it.
5. **A username typed with spaces or in another case at Forgot Your Password?**: trimmed, and matched as sign-in matches it (`login.ignorecase`). Task 1 pins it.

---

### Task 1: Reset links in `healdan-core`

**Files:**
- Create: `healdan-core/src/main/resources/healdan/db/migration/postgresql/V16__password_reset.sql` (the next free version: renumber if another branch took 16)
- Create: `healdan-core/src/main/java/com/logicaldoc/healdan/signin/PasswordResets.java`
- Modify: `healdan-core/src/main/java/com/logicaldoc/healdan/web/PublicAddress.java`
- Create: `healdan-core/src/test/java/com/logicaldoc/healdan/signin/PasswordResetTestHooks.java` (test-jar)
- Test: `healdan-core/src/test/java/com/logicaldoc/healdan/signin/PasswordResetsTest.java`, `healdan-core/src/test/java/com/logicaldoc/healdan/web/PublicAddressTest.java`

**Interfaces:**
- Produces:
  - `PublicAddress.configured()` → `Optional<PublicAddress.Address>`: `server.url` alone, under `of`'s rule (https, or http on this machine or while `HEALDAN_SIGNIN_ALLOW_HTTP` is set); empty when unset or the placeholder. Never the request's address.
  - `PasswordResets.offered()` → `boolean`: `configured()` present, `OutgoingEmail.isSetUp()`, and the tenant setting `gui.lostpassword.show` true (CE's default true).
  - `PasswordResets.request(String username)` → `void`: never throws for any username; writes a link and sends `psw.rec2` only for an account of the default tenant found by `UserDAO.getUser(username.trim())`, `UserSource.DEFAULT`, not `User.Type.SYSTEM`, enabled, with an email, and only while `offered()`; marks the account's unused links used; sends nothing within `MIN_GAP` of the account's last link; deletes rows past `hd_expires` by more than a day. The email goes after the commit on a daemon thread `healdan-password-reset` via `OutgoingEmail.sendTemplate(user, "psw.rec2", Map.of("url", link, "product", "Healdan", "user", user))`; a failure logs at error with the user's id.
  - `PasswordResets.check(String token)` → `Optional<String>`: the account's username for a token in time and unused, else empty. Reads only.
  - `PasswordResets.complete(String token, Function<User, T> change)` → `<T> Optional<T>`: in one `TransactionTemplate`, `select … for update` the row by hash, empty if unknown, used or late; else calls `change` with the account (from `UserDAO.findById(id, true)`), sets `hd_used` to now and commits; an exception from `change` rolls back and propagates, leaving the link usable.
  - Constants `PasswordResets.LIFETIME = Duration.ofMinutes(15)`, `MIN_GAP = Duration.ofMinutes(1)`, `LINK_PATH = "/signin/new-password#"`.
  - Test-jar `PasswordResetTestHooks.passTime(Duration)` and `reset()` (a `Clock` seam on `PasswordResets`), and `PasswordResetTestHooks.tokenIn(EMail)` → the token parsed from the email's link.

- [ ] **Step 1: Write the migration** (no licence header: a new line changes a script's checksum)

```sql
create table hd_password_reset (
  hd_id bigint generated by default as identity primary key,
  hd_tenantid bigint not null,
  hd_userid bigint not null,
  hd_hash char(64) not null,
  hd_created timestamp not null,
  hd_expires timestamp not null,
  hd_used timestamp
);
create unique index ak_hd_password_reset_hash on hd_password_reset (hd_hash);
create index hd_password_reset_user on hd_password_reset (hd_userid, hd_created);
```

- [ ] **Step 2: Write the failing tests**

`PublicAddressTest#testConfiguredIsServerUrlAlone`: with `server.url` unset, `configured()` is empty whatever the request; with `https://healdan.example`, its base is that; with `http://healdan.example` it's empty; with `http://localhost:8080` it's present.

`PasswordResetsTest` (on `AbstractHealdanTestCase`; `server.url` = `https://healdan.example`, `default.smtp.host` and `default.smtp.sender` set as `SignInAdminTest` sets them, emails captured with `SignInTestHooks.captureEmails`; user `clerk` with email `clerk@example.com` from `fx.user`):
- `testRequestSendsOneLinkToTheAccountsEmail`: one email to `clerk@example.com`, template `psw.rec2`, its link starts `https://healdan.example/signin/new-password#`, the token 43 characters of `[A-Za-z0-9_-]`; `hd_password_reset` holds one row whose `hd_hash` is `sha256Hex(token)` and no column holds the token.
- `testUsernameIsTrimmedAndFoundAsSignInFindsIt`: `request("  CLERK ")` with `login.ignorecase` true sends one email; with it false, none.
- `testNothingForUnknownProviderDisabledSystemOrEmailless`: unknown username, an `UserSource.OIDC` account, a disabled one, `_system`, one with no email: no email, no row, no exception.
- `testNothingWithoutPublicAddressEmailOrSetting`: `server.url` unset; then mail host `localhost`; then `gui.lostpassword.show` false: `offered()` false and no email in each.
- `testNewRequestReplacesTheOldLink` and `testNoSecondEmailWithinAMinute`: second request at +30 s sends nothing; at +61 s (`PasswordResetTestHooks.passTime`) sends one and the first token's `check` is empty.
- `testCheckAndExpiry`: `check(token)` is `Optional.of("clerk")`; after `passTime(Duration.ofMinutes(16))` it's empty.
- `testCompleteIsOnceAndRollsBackOnRefusal`: `complete(token, u -> { throw new IllegalArgumentException(); })` throws and `check(token)` is still present; `complete(token, u -> u.getUsername())` is `Optional.of("clerk")`; a second `complete` is empty.
- `testTheTokenIsInNoLogLine`: with the logs captured as `UserAdministrationTest#testATemporaryPasswordIsInNoRecordLogOrOtherAnswer` captures them, a request and a complete log the user's id at info and never the token or the username typed.
- `testTwoCompletesAtOnceOneWins`: two threads complete one token, each `change` holding until both have called (a `CyclicBarrier` in the first `change`, with a timeout): exactly one result present.

- [ ] **Step 3: Run them to see them fail**

Run: `mvn -pl healdan-core test -Dtest='PasswordResetsTest,PublicAddressTest'`
Expected: compilation failure (`PasswordResets`, `configured` missing).

- [ ] **Step 4: Implement `PublicAddress.configured()` and `PasswordResets`** with the signatures above. JDBC through the context's `JdbcTemplate` and `PlatformTransactionManager`, as `admin` services do; the hash with `MessageDigest` SHA-256 and `HexFormat`; the account's tenant default (`Tenant.DEFAULT_ID`).

- [ ] **Step 5: Run them to see them pass**

Run: `mvn -pl healdan-core test -Dtest='PasswordResetsTest,PublicAddressTest,PostgresMigrationsTest'`
Expected: PASS.

- [ ] **Step 6: Commit**

```bash
git add healdan-core/src
git commit -m "Sign-in page: reset links in healdan-core"
```

### Task 2: `BrowserSignIn`, shared by M4's callback and the new routes

**Files:**
- Create: `healdan-api/src/main/java/com/logicaldoc/healdan/api/BrowserSignIn.java`
- Modify: `healdan-api/src/main/java/com/logicaldoc/healdan/api/SignInResource.java` (`signInBrowser`, `landing`, `onThisServer` move out; `refused` lands at `/signin/?signin=`; `MESSAGES` and `BAD_HELPER_REQUEST` worded per Global Constraints)
- Test: `healdan-api/src/test/java/com/logicaldoc/healdan/api/BrowserSignInTest.java`, `SignInResourceTest.java`, `HelperSignInTest.java`

**Interfaces:**
- Produces (package `com.logicaldoc.healdan.api`):
  - `BrowserSignIn.checkPageRequest(HttpServletRequest)`: throws `ApiProblem(403, "web-session-only", …)` for an `Authorization: Bearer …` header (`TokenFilter.bearerScheme`), then `ApiProblem(403, WebSessionRoute.REFUSED, …)` when `WebSessionRoute.refusal(request)` has one.
  - `BrowserSignIn.handOver(Session, HttpServletRequest, HttpServletResponse)`: kills the CE session already in the HTTP session (`WebSessionRoute.session(request)`) when it isn't this one, then does what `signInBrowser` did; on a `RuntimeException` kills `session` and rethrows.
  - `BrowserSignIn.landingPath(HttpServletRequest)` → `String`: the context path plus the waiting `RequestedUrl`'s path and query under `onThisServer`'s rules, else `request.getContextPath() + Landing.page()`. Always starts with `/`, never `//`, never a scheme.
  - `BrowserSignIn.landingAddress(HttpServletRequest, PublicAddress.Address)` → `String`: M4's absolute landing, as `SignInResource.landing` answered it.
  - `BrowserSignIn.PAGE = "/signin/"`.

- [ ] **Step 1: Write the failing tests**

`BrowserSignInTest`:
- `testLandingPathFollowsAWaitingReturnPath`: `RequestedUrl` = `/app/doc/12.1?tab=versions` → `landingPath` is `/app/doc/12.1?tab=versions`; with an old link's `/display/docId/5` → that.
- `testLandingPathIsAPathEvenWithAPublicAddress`: `server.url` `https://healdan.example`, request to `https://10.0.0.5`, `RequestedUrl` `https://healdan.example/app/recent` → `/app/recent`; to another host's address → `Landing.page()`'s path.
- `testLandingPathFallsBackToStartIn`: none waiting → `/app/`; with `ui.start` `classic` → `/frontend.jsp`.
- `testHandOverGivesANewHttpSessionIdAndClosesAnEarlierSession`: an HTTP session holding an open CE session S1; after `handOver(S2, …)`, the HTTP session's id changed, `sid` is S2's, the `ldoc-sid` cookie is set HttpOnly on `/`, and S1 is closed.
- `testCheckPageRequestRefusesTokensAndOtherSites`: a Bearer header → `web-session-only`; `Sec-Fetch-Site: cross-site` → `web-session-refused`; a POST without `X-Healdan-Client` → `web-session-refused`.

`SignInResourceTest` (changed): a refused provider sign-in redirects to `<public base>/signin/?signin=no-group`; each `MESSAGES` sentence ends "Contact an administrator." or "Try again, or contact an administrator.", none contains "ask an administrator" in any case. `HelperSignInTest`: the done page's sentences likewise.

- [ ] **Step 2: Run them to see them fail**

Run: `mvn -pl healdan-api test -Dtest='BrowserSignInTest,SignInResourceTest,HelperSignInTest'`
Expected: FAIL (`BrowserSignIn` missing; old redirect and wording).

- [ ] **Step 3: Implement `BrowserSignIn`** and make `SignInResource` call `handOver` and `landingAddress`; change `refused`'s address and the sentences.

- [ ] **Step 4: Run them to see them pass**

Run: `mvn -pl healdan-api test -Dtest='BrowserSignInTest,SignInResourceTest,HelperSignInTest'`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add healdan-api/src
git commit -m "Sign-in page: BrowserSignIn, and M4's refusals at /signin/ in its new words"
```

### Task 3: `PasswordChanges`, out of `OwnPasswordResource`

**Files:**
- Create: `healdan-api/src/main/java/com/logicaldoc/healdan/api/PasswordChanges.java`
- Modify: `healdan-api/src/main/java/com/logicaldoc/healdan/api/OwnPasswordResource.java`
- Test: `healdan-api/src/test/java/com/logicaldoc/healdan/api/OwnPasswordResourceTest.java` (unchanged; must still pass)

**Interfaces:**
- Produces:
  - `PasswordChanges.currentIsRight(String username, String current, Client client)` → `boolean`: throws `AuthResource.throttled`'s `429` while the throttle blocks the account (`HealdanThrottle.account(username)`) or the address; on a wrong password records the failure (`LoginThrottle.recordFailure(account, null, client, new WrongPasswordException())`) and returns false.
  - `PasswordChanges.store(User user, String newPassword, Session sessionOrNull)`: `OwnPasswordResource.store`'s body, the history's session null when none; throws `ApiProblem.validation` with `newPassword` `weak` / `used-before` as today.
  - `PasswordChanges.CURRENT = "currentPassword"`, `NEW = "newPassword"`.

- [ ] **Step 1: Move the code** (`checkCurrent`'s throttle and check into `currentIsRight`; `store` and `usedBefore` into `PasswordChanges`); `OwnPasswordResource` throws its `422 wrong` when `currentIsRight` is false.

- [ ] **Step 2: Run the existing tests**

Run: `mvn -pl healdan-api test -Dtest=OwnPasswordResourceTest`
Expected: PASS, every test as before.

- [ ] **Step 3: Commit**

```bash
git add healdan-api/src
git commit -m "Sign-in page: PasswordChanges, shared with Change Password"
```

### Task 4: `POST /v1/session`, and `restartNeeded`

**Files:**
- Modify: `healdan-api/src/main/java/com/logicaldoc/healdan/api/SessionResource.java`, `ServerResource.java`, `model/ServerInfo.java` (adds `boolean forgotPassword, boolean restartNeeded` at the end; `forgotPassword` false until Task 6)
- Create: `healdan-api/src/main/java/com/logicaldoc/healdan/api/model/WebSignIn.java` (`record WebSignIn(String username, String password)`), `model/SignedIn.java` (`record SignedIn(String landing)`)
- Modify: `healdan-api/src/main/resources/healdan/api/openapi.yaml` (the route, `WebSignIn`, `SignedIn`, the codes; `ServerInfo`'s two members, required)
- Test: `healdan-api/src/test/java/com/logicaldoc/healdan/api/WebSignInTest.java`, `ServerResourceTest.java`

**Interfaces:**
- Consumes: `BrowserSignIn.checkPageRequest`, `handOver`, `landingPath` (Task 2).
- Produces: `POST /api/v1/session` → `200 SignedIn`; refusals per Global Constraints; `422 validation` (`username`, `password` `required`); `ServerInfo.restartNeeded` = `PluginRegistry.getInstance().isRestartRequired()`.
- Mapping (spec §8.1): `AuthResource.throttled(e)` first; then, only when `HealdanThrottle.isPassword(username, password)`, `PasswordExpiredException` or `PasswordWeakException` → `401 password-must-change`, any other `AuthenticationException` → `403 account-refused`; everything else, and a null session, `401 sign-in-failed`.

- [ ] **Step 1: Write the failing tests** (`WebSignInTest`, requests built with `post("/v1/session").webSession(new MockHttpSession())`):
- `testSignsInAndAnswersThePath`: `clerk` with `HealdanFixtures.PASSWORD` → `200`, `landing` `/app/`, the HTTP session holds an open CE session for `clerk`, and `GET /v1/me` on that HTTP session is `200`.
- `testLandsOnTheWaitingReturnPath`: `RequestedUrl` set as `AppServlet` sets it → that path.
- `testSameWordsForWrongPasswordUnknownUserProviderAndDisabledWithWrongPassword`: four requests, each `401`, code `sign-in-failed`, detail "The username or password is wrong.".
- `testAccountRefusedOnlyWithTheRightPassword`: disabled `clerk` with the right password → `403 account-refused`, detail "This account can't sign in now. Contact an administrator."; with a wrong one → `sign-in-failed`.
- `testMustChangeForTheFlagAndForAge`: `passwordExpired` set → `401 password-must-change`; `passwordExpires` with `ld_passwordchanged` 100 days ago → the same; neither opens a session (the HTTP session has no `sid`).
- `testThrottleCountsAndBlocks`: five wrong → the sixth, right, is `429` with "Too many failed sign-ins. Try again in 15 minutes.".
- `testRefusesTokensAndOtherSites`: a Bearer header → `403 web-session-only`; `Sec-Fetch-Site: cross-site` → `403 web-session-refused`; neither opens a session.
- `testASecondSignInClosesTheFirst`: sign in twice on one HTTP session: the first CE session is closed.

`ServerResourceTest#testRestartNeeded`: `restartNeeded` false; after `PluginRegistry.getInstance().setRestartRequired()` true (and the test resets it).

- [ ] **Step 2: Run them to see them fail**

Run: `mvn -pl healdan-api test -Dtest='WebSignInTest,ServerResourceTest'`
Expected: FAIL (no route; `ServerInfo` lacks the members).

- [ ] **Step 3: Implement `SessionResource.signIn(WebSignIn body, HttpServletRequest, HttpServletResponse)`** (`@POST @Public @Consumes(JSON) @Produces(JSON)`, `checkPageRequest` first), the `ServerInfo` members and the contract.

- [ ] **Step 4: Run them, the contract and route coverage**

Run: `mvn -pl healdan-api test -Dtest='WebSignInTest,ServerResourceTest,RouteCoverageTest,WebSessionRouteTest'`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add healdan-api/src
git commit -m "Sign-in page: POST /v1/session, and restartNeeded"
```

### Task 5: `POST /v1/session/password`

**Files:**
- Modify: `healdan-api/src/main/java/com/logicaldoc/healdan/api/SessionResource.java`, `openapi.yaml`
- Create: `healdan-api/src/main/java/com/logicaldoc/healdan/api/model/PasswordAtSignIn.java` (`record PasswordAtSignIn(String username, String currentPassword, String newPassword)`)
- Test: `healdan-api/src/test/java/com/logicaldoc/healdan/api/PasswordAtSignInTest.java`

**Interfaces:**
- Consumes: Tasks 2 and 3; `PersonSessions.closeAll(long, String)`.
- Produces: `POST /api/v1/session/password` → `200 SignedIn`. Order: `checkPageRequest`; `422 required` for missing members; the impersonation form (`>`) `401 sign-in-failed`; `PasswordChanges.currentIsRight` (`429`, or false → `401 sign-in-failed`); the account not `DEFAULT` → `401 sign-in-failed`; `UserDAO.isPasswordExpired(username)` false → `409 refused` ("Your password doesn't have to change. Sign in with it."); `PasswordChanges.store(user, new, null)` (`422`); `PersonSessions.closeAll`; `SessionManager.newSession(username, newPassword, client)` mapped as Task 4; `handOver`; landing.

- [ ] **Step 1: Write the failing tests** (`PasswordAtSignInTest`):
- `testChangesAndSignsIn`: `clerk` with `passwordExpired` → `200`, `landing` `/app/`, `HealdanThrottle.isPassword("clerk", NEW)`, the flag cleared, a `PASSWORDCHANGED` history row, and the HTTP session signed in.
- `testWrongCurrentIsCountedAndBlocks`: five wrong currents (each `401 sign-in-failed`) → the right one is `429`.
- `testRefusesAPasswordThatNeedntChange`: `409`, code `refused`, the sentence.
- `testRulesAndHistoryRefusals`: `abc` → `422` `newPassword` `weak`; the current again → `422` `used-before`; nothing signed in.
- `testRefusesImpersonationAndProviderAccounts`: `admin>clerk` and an OIDC account → `401 sign-in-failed`.
- `testRevokesDeviceTokens`: a device token of `clerk` from before is refused (`401`) after the change.

- [ ] **Step 2: Run them to see them fail**

Run: `mvn -pl healdan-api test -Dtest=PasswordAtSignInTest`
Expected: FAIL (`404` or no route).

- [ ] **Step 3: Implement `SessionResource.changeAndSignIn(PasswordAtSignIn, HttpServletRequest, HttpServletResponse)`** at `@Path("password")`, and the contract.

- [ ] **Step 4: Run it, the contract and route coverage**

Run: `mvn -pl healdan-api test -Dtest='PasswordAtSignInTest,RouteCoverageTest,OwnPasswordResourceTest'`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add healdan-api/src
git commit -m "Sign-in page: POST /v1/session/password, the forced change that signs in"
```

### Task 6: The reset routes, and `forgotPassword`

**Files:**
- Create: `healdan-api/src/main/java/com/logicaldoc/healdan/api/PasswordResetResource.java` (`@Path("/v1/password-reset")`)
- Create: `healdan-api/src/main/java/com/logicaldoc/healdan/api/model/ResetRequest.java` (`record ResetRequest(String username)`), `ResetToken.java` (`record ResetToken(String token)`), `ResetFor.java` (`record ResetFor(String username)`), `ResetCompletion.java` (`record ResetCompletion(String token, String newPassword)`)
- Modify: `ServerResource.java` (`forgotPassword` = `PasswordResets.offered()`), `openapi.yaml`
- Test: `healdan-api/src/test/java/com/logicaldoc/healdan/api/PasswordResetResourceTest.java`

**Interfaces:**
- Consumes: Task 1 (`PasswordResets`), Tasks 2 and 3.
- Produces: `POST /v1/password-reset` → `202` empty (calls `PasswordResets.request` whatever the username); `POST /v1/password-reset/check` → `200 ResetFor` or `410 link-expired`; `POST /v1/password-reset/complete` → `200 SignedIn`, `410 link-expired`, `422` (`newPassword` `weak`/`used-before`, `required`), `429`. Complete runs `PasswordResets.complete(token, user -> { PasswordChanges.store(user, newPassword, null); return user; })`, then `PersonSessions.closeAll`, `SessionManager.newSession(username, newPassword, client)` (Task 4's mapping), `handOver`, landing. All take `checkPageRequest` first.

- [ ] **Step 1: Write the failing tests** (`PasswordResetResourceTest`; `server.url`, the mail settings and `SignInTestHooks.captureEmails` as in Task 1; the token from `PasswordResetTestHooks.tokenIn`):
- `testSameAnswerForEveryUsername`: `202` with no body for `clerk`, `nobody`, an OIDC account and a disabled one; one email, to `clerk`.
- `testCheckNamesTheAccount`: `200` `{ "username": "clerk" }`; a made-up 43-character token → `410 link-expired` with the sentence.
- `testCompleteSignsInFromAnotherBrowser`: `complete` on a fresh `MockHttpSession` (no cookie from the ask) → `200`, landing `/app/`, signed in; the same token again → `410`.
- `testAWeakPasswordLeavesTheLinkUsable`: `abc` → `422 weak`; then a good one → `200`.
- `testCompleteLiftsABlockAndRevokesTokens`: five wrong sign-ins block `clerk`; `complete` → `200`; a device token from before → `401`.
- `testForgotPasswordOffered`: `GET /v1/server` `forgotPassword` true with the three conditions, false with `server.url` unset.
- `testRefusesTokensAndOtherSites` for all three routes, as Task 4's.

- [ ] **Step 2: Run them to see them fail**

Run: `mvn -pl healdan-core -DskipTests install && mvn -pl healdan-api test -Dtest=PasswordResetResourceTest`
Expected: FAIL (`404`).

- [ ] **Step 3: Implement `PasswordResetResource`** with `request(ResetRequest, …)`, `check(ResetToken, …)`, `complete(ResetCompletion, …, HttpServletResponse)`, and the contract.

- [ ] **Step 4: Run it, the contract and route coverage**

Run: `mvn -pl healdan-api test -Dtest='PasswordResetResourceTest,ServerResourceTest,RouteCoverageTest'`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add healdan-api/src
git commit -m "Sign-in page: the reset routes, and forgotPassword"
```

### Task 7: `SignInPageServlet`

**Files:**
- Create: `healdan-web/src/main/java/com/logicaldoc/healdan/app/SignInPageServlet.java`
- Modify: `healdan-web/src/main/java/com/logicaldoc/healdan/app/BuiltAppServlet.java` (a `boolean keepsReturnPath()` hook, false by default, which `doGet` asks before `forgetReturnPath`)
- Modify: `healdan-web/pom.xml` (execution `copy-signin-app`: `web/apps/signin/dist` → `healdan/app/signin`, beside `copy-admin-app`)
- Create: `healdan-web/src/test/resources/healdan/app/signin/index.html`, `healdan-web/src/test/resources/healdan/app/signin/assets/index-AbCdEf12.js` (fixtures)
- Test: `healdan-web/src/test/java/com/logicaldoc/healdan/app/SignInPageServletTest.java`

**Interfaces:**
- Consumes: `BrowserSignIn.landingPath` (Task 2), `AppServlet.hasWebSession`.
- Produces: `@WebServlet(urlPatterns = "/signin/*", loadOnStartup = 3)`; `ROOT = "healdan/app/signin/"`; `POLICY` = `AppServlet.POLICY` with `worker-src 'none'` and `frame-src 'none'`; `access` always `OPEN`; `keepsReturnPath` true; `notBuilt` "The sign-in page wasn't built into this server."; a `GET` of `/signin` redirects to `/signin/`; a page load (not a file) with a web session redirects to `landingPath`.

- [ ] **Step 1: Write the failing tests** (`SignInPageServletTest`, as `AppServletTest` drives `AppServlet`, no database):
- `testAnyPathIsTheIndexAndNoStore`: `/signin/`, `/signin/forgot`, `/signin/new-password` → `200`, `index.html`, `Cache-Control: no-store`.
- `testPolicy`: the header equals `POLICY`, which contains `worker-src 'none'`, `frame-src 'none'` and `frame-ancestors 'none'`.
- `testHashedAssetIsImmutable`: the fixture asset → `private, max-age=31536000, immutable`.
- `testKeepsTheReturnPath`: an HTTP session with `RequestedUrl` `/app/recent` loads `/signin/`: still there.
- `testNoSlashRedirects` and `testNotBuiltIs503`.

A test with a web session lives in `AdminAppServletTest`'s database-backed style: `SignInPageServletSessionTest#testSignedInGoesToTheLanding` (signed in, `/signin/` → `302` to `/app/`).

- [ ] **Step 2: Run them to see them fail**

Run: `mvn -pl healdan-web test -Dhealdan.web.skip=true -Dtest='SignInPageServletTest,SignInPageServletSessionTest'`
Expected: FAIL (class missing).

- [ ] **Step 3: Implement the servlet, the hook and the pom execution.**

- [ ] **Step 4: Run them and the other servlets' tests**

Run: `mvn -pl healdan-web test -Dhealdan.web.skip=true -Dtest='SignInPageServlet*,AppServletTest,AdminAppServletTest'`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add healdan-web/src healdan-web/pom.xml
git commit -m "Sign-in page: SignInPageServlet at /signin/"
```

### Task 8: The sign-in app, and its first page

**Files:**
- Create in `healdan-web/web/apps/signin/`: `package.json` (`@healdan/signin`; dependencies `@healdan/api`, `@healdan/shell`, `@healdan/ui`, `react`, `react-dom`; `"build": "vite build && node ../../scripts/check-dist.mjs signin"`), `index.html` (the pressable link as the other apps have it), `tsconfig.json`, `vite.config.ts` (`base: '/signin/'`, `publicDir: '../../packages/ui/public'`, dev proxy `/api` and `/app/notices.txt` to `HEALDAN_DEV_TARGET` as the Admin app's, test project as the Admin app's, no PDF.js)
- Create in `apps/signin/src/`: `main.tsx` (`start(root, secure = window.isSecureContext)`), `SignInPage.tsx` (picks the view by `location.pathname`: `/signin/forgot`, `/signin/new-password`, else the form), `frame/Split.tsx` + `Split.module.css` (spec §5), `frame/Band.tsx`, `form/SignInForm.tsx`, `form/Providers.tsx`, `form/Refusal.tsx`, `Insecure.tsx`, `server.ts` (`useServerInfo()` → `{ info, failed }` from `GET /v1/server`), `strings/en-US.ts`, `strings/index.ts`, `test/setup.ts`, `test/fakeServer.ts`
- Modify: `healdan-web/web/package.json` (`typecheck` adds `&& tsc -p apps/signin`; `build` adds `--workspace @healdan/signin`), `scripts/check-dist.mjs` (`BASES.signin = '/signin/'`; the signin build: no PDF.js, no `ADMIN_MARKER`), `scripts/check-dist.test.mjs`, `scripts/workspace.test.mjs` (the third app in each check), `eslint.config.js` if its app list is explicit, `packages/ui/src/strings/en-US.ts` (`insecure.askAdmin` → "Contact your administrator for Healdan's secure address, which starts with https://.") and the shell tests that quote it
- Test: `apps/signin/src/SignInPage.test.tsx`, `apps/signin/src/Insecure.test.tsx`, `apps/signin/src/strings/strings.test.ts`

**Interfaces:**
- Consumes: the routes of Tasks 4 and 6 through `createApi()` from `@healdan/api` (types from `npm run generate`); `Mark` and `secureAddressOf` from `@healdan/shell`.
- Produces: `start(root: HTMLElement, secure?: boolean): () => void`; the catalogue keys below, every key `signin.`, through `createCatalogue`.

| Key | Text |
|---|---|
| `signin.title` | Sign In |
| `signin.username` / `signin.password` | Username / Password |
| `signin.submit` | Sign In |
| `signin.forgot` | Forgot Your Password? |
| `signin.withPassword` | (the server's `passwordLabel`; this key only when it sends none) Sign In with a Password |
| `signin.signedOut` | You've signed out. |
| `signin.restart` | Healdan has to be restarted. Contact an administrator. |
| `signin.unreachable` | Healdan isn't answering. Try again in a moment. |
| `signin.notices` | Notices |
| `signin.provider.no-group` | Your account doesn't give you access to Healdan. Contact an administrator. |
| `signin.provider.email-taken` | Healdan can't tell which account is yours. Contact an administrator. |
| `signin.provider.username-taken` | Healdan already has an account with your username. Contact an administrator. |
| `signin.provider.account` | This account can't sign in now. Contact an administrator. |
| `signin.provider.provider` | The sign-in provider couldn't sign you in. Try again, or contact an administrator. |
| `signin.provider.expired` | That sign-in took too long or was already used. Start again. |
| `signin.insecure.title` | Healdan Can't Open Here |
| `signin.insecure.detail` | This address isn't secure, so Healdan won't take a password here. Use the secure address. |
| `signin.insecure.open` | Open the Secure Address |
| `signin.credit.healdan` / `signin.credit.basedOn` / `signin.credit.logicaldoc` | © 2026 Healdan Project / Based on LogicalDOC Community Edition / © 2006–2027 LOGICALDOC Srl |

A `sign-in-failed`, `account-refused` or `too-many-attempts` refusal shows the server's `detail`; any other failure `problems`' shared message.

- [ ] **Step 1: Write the failing tests** (`SignInPage.test.tsx`, the fake server answering `GET /v1/server` and `POST /v1/session`; `window.location` assigned through a spy):
- `draws the form with the username focused and the fields autocomplete`: `Username` has focus, `autocomplete="username"`, `Password` `current-password`; the credits' three lines and Notices (`href="/app/notices.txt"`).
- `signs in and goes to the landing`: typing and Enter sends `{ username: 'pnair', password: … }` with `X-Healdan-Client: web`, then `location.assign('/app/doc/12')` from the answer.
- `sends once however often it's submitted`: two Enters and a click while the first is on its way → one request; the button disabled meanwhile.
- `shows a refusal above the form, keeps the username and empties the password`: `401 sign-in-failed` → "The username or password is wrong." in an alert region, `Username` still `pnair`, `Password` empty and focused; `429` → its detail.
- `folds the password form behind the providers`: `providers: [{ id: 'entra', label: 'Sign In with Microsoft' }]` → a link to `/api/signin/entra`, and the `passwordLabel` link that shows the form (Forgot inside it).
- `says a provider's refusal`: `?signin=no-group` → `signin.provider.no-group`'s text above the buttons; `?signin=xyz` → `signin.provider.provider`'s.
- `says You've signed out after Sign Out`: `?signed-out`.
- `shows the restart band, and the unreachable band`: `restartNeeded: true`; `GET /v1/server` failing → the form without providers and `signin.unreachable`.
- `hides Forgot Your Password? when it isn't offered`: `forgotPassword: false`.

`Insecure.test.tsx`: `start(root, false)` draws `signin.insecure.title`, the button to `secureAddress + location.pathname`, no `input` element and no link to `frontend.jsp`; with no secure address, `insecure.askAdmin`'s new text.

`strings.test.ts`: every `signin.` key is used; no value contains "Ask an administrator".

- [ ] **Step 2: Run them to see them fail**

Run: `cd healdan-web/web && npm ci --ignore-scripts && npm run generate && npx vitest run apps/signin`
Expected: FAIL (the app doesn't exist).

- [ ] **Step 3: Implement the app,** the Split frame by spec §5 (the panel `--hd-topbar`, 250 px; the form column 270 px; below 600 px a band across the top with the credits under the form) and the moments of spec §6.1, §6.4 and §6.5. The look is `docs/superpowers/specs/2026-12-06-sign-in-page-mockups/moments.html`; components from `@healdan/ui` (`TextField`, `Button`); no `dangerouslySetInnerHTML`; no `localStorage` or `sessionStorage`.

- [ ] **Step 4: Run the app's tests, the workspace's checks and the build**

Run: `cd healdan-web/web && npx vitest run apps/signin packages && npm run typecheck && npm run lint && node --test 'scripts/*.test.mjs' && npm run build`
Expected: PASS; `apps/signin/dist/index.html` exists and `check-dist.mjs signin` prints nothing.

- [ ] **Step 5: Commit**

```bash
git add healdan-web/web
git commit -m "Sign-in page: the sign-in app and its form"
```

### Task 9: The forced change on the page

**Files:**
- Create: `healdan-web/web/apps/signin/src/form/NewPasswordStep.tsx`
- Create: `healdan-web/web/packages/shell/src/frame/passwordRefusals.ts` (`refusalOf`, `said`, `mismatched` moved out of `ChangePassword.tsx`, exported from `@healdan/shell`)
- Modify: `healdan-web/web/packages/shell/src/frame/ChangePassword.tsx`, `packages/shell/src/index.ts`, `apps/signin/src/form/SignInForm.tsx`, `apps/signin/src/strings/en-US.ts`
- Test: `healdan-web/web/apps/signin/src/form/NewPasswordStep.test.tsx`; `apps/user/src/frame/ChangePassword.test.tsx` still passes

**Interfaces:**
- Consumes: `POST /v1/session/password` (Task 5); `refusalOf`, `said`, `mismatched` (moved here).
- Produces: `NewPasswordStep({ username, currentPassword, onCancel }: …)`; keys `signin.change.title` "Choose a New Password", `signin.change.lead` "Your password has to change before you can sign in.", `signin.change.as` "Signing in as {username}", `signin.change.submit` "Change Password and Sign In", `signin.change.cancel` "Cancel"; New Password and Confirm New Password take the shared `password.new`, `password.confirm` and `password.mismatch`.

- [ ] **Step 1: Write the failing tests** (`NewPasswordStep.test.tsx`):
- `a password that has to change moves to the step`: `POST /v1/session` `401 password-must-change` → the step's heading, "Signing in as pnair", New Password focused with `autocomplete="new-password"`.
- `the button waits for two matching passwords`: disabled until both are filled and equal; a mismatch says `password.mismatch` under Confirm.
- `sends the current password with the new and lands`: the request body `{ username: 'pnair', currentPassword, newPassword }`, then `location.assign(landing)`.
- `says the server's rules under New Password`: `422` with two `weak` fields → both sentences under New Password, the step kept.
- `Cancel goes back with the username and no password`: the form, `Username` `pnair`, `Password` empty; the component holds no copy of the old password after Cancel (a second must-change shows the step again only after a new sign-in).
- `keeps nothing in the browser's storage`: `localStorage.length` and `sessionStorage.length` stay 0 throughout.

- [ ] **Step 2: Run them to see them fail**

Run: `cd healdan-web/web && npx vitest run apps/signin/src/form/NewPasswordStep.test.tsx`
Expected: FAIL.

- [ ] **Step 3: Implement the step and move the helpers.**

- [ ] **Step 4: Run the sign-in app's and the apps' tests**

Run: `cd healdan-web/web && npx vitest run apps packages && npm run typecheck && npm run lint`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add healdan-web/web
git commit -m "Sign-in page: a password that has to change, changed on the page"
```

### Task 10: Forgot Your Password? and the link's page

**Files:**
- Create: `healdan-web/web/apps/signin/src/reset/Forgot.tsx`, `reset/NewPasswordFromLink.tsx`, `reset/LinkExpired.tsx`
- Modify: `apps/signin/src/SignInPage.tsx`, `apps/signin/src/strings/en-US.ts`
- Test: `healdan-web/web/apps/signin/src/reset/Forgot.test.tsx`, `reset/NewPasswordFromLink.test.tsx`

**Interfaces:**
- Consumes: the routes of Task 6; Task 9's helpers and `password.*` strings.
- Produces: keys `signin.forgot.title` "Forgot Your Password?", `signin.forgot.lead` "Give your username. Healdan emails a link to choose a new password to the address your account has.", `signin.forgot.send` "Send the Link", `signin.forgot.back` "Back to Sign In", `signin.forgot.sentTitle` "Check Your Email", `signin.forgot.sent` "If {username} is an account with an email address, a link to choose a new password is on its way. It works once, within 15 minutes.", `signin.forgot.unchanged` "Nothing has changed yet: your password works until you choose a new one.", `signin.forgot.notOffered` "Contact an administrator to reset your password.", `signin.link.lead` "Choose the password you'll sign in with from now on.", `signin.link.for` "For {username}", `signin.expired.title` "This Link Has Expired", `signin.expired.again` "Send Another Link".

- [ ] **Step 1: Write the failing tests**

`Forgot.test.tsx`:
- `asks with the username from the form`: arriving from the form with `pnair` typed fills Username; Send the Link posts `{ username: 'pnair' }`; the answer shows Check Your Email with "If pnair is an account…" and the unchanged line.
- `says the same whatever the answer`: a `202` and a network failure both show Check Your Email (a failure adds the shared problem line, nothing that says whether the account exists).
- `says to contact an administrator when not offered`: `forgotPassword: false` → `signin.forgot.notOffered` and Back to Sign In, no field.

`NewPasswordFromLink.test.tsx` (address `/signin/new-password#<43-char token>`):
- `takes the token out of the address before it asks`: `history.replaceState` called with `/signin/new-password` (no fragment) before `POST /v1/password-reset/check`, whose body holds the token.
- `names the account and sets the password`: `check` → `{ username: 'pnair' }` → "For pnair"; Change Password and Sign In posts `{ token, newPassword }`, then `location.assign(landing)`.
- `a late or used link`: `check` → `410` → This Link Has Expired, with Send Another Link to `/signin/forgot`; `complete` → `410` likewise.
- `a refused password keeps the step`: `422 weak` → its sentences under New Password.
- `no token at all`: `/signin/new-password` with no fragment → This Link Has Expired, no request sent.

- [ ] **Step 2: Run them to see them fail**

Run: `cd healdan-web/web && npx vitest run apps/signin/src/reset`
Expected: FAIL.

- [ ] **Step 3: Implement the three views** (spec §6.3).

- [ ] **Step 4: Run the app's tests, the checks and the build**

Run: `cd healdan-web/web && npx vitest run apps/signin && npm run typecheck && npm run lint && npm run build`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add healdan-web/web
git commit -m "Sign-in page: Forgot Your Password? by one link"
```

### Task 11: The cut-over

**Files:**
- Modify: `healdan-core/src/main/java/com/logicaldoc/healdan/web/LoginLandingFilter.java` (after today's work, redirects to the context path + `/signin/`, adding `?signin=<code>` when the request has a `signin` matching `[A-Za-z0-9_.-]{1,64}`; never calls the chain)
- Create: `healdan-core/src/main/java/com/logicaldoc/healdan/web/RetiredSignInRoutesFilter.java` (`@WebFilter({"/pswrecovery", "/login/login", "/login/security", "/login/info"})`, answering `404` with no body, logging nothing above debug)
- Modify: `healdan-web/src/main/java/com/logicaldoc/healdan/app/BuiltAppServlet.java` (the signed-out redirect goes to `/signin/`), `healdan-web/web/packages/shell/src/frame/PersonMenu.tsx` (`goTo('/signin/?signed-out')`), `healdan-web/web/apps/user/vite.config.ts` and `apps/admin/vite.config.ts` (proxy `/signin` instead of `/login.jsp` and `/j_spring_security_check`)
- Test: `healdan-core/src/test/java/com/logicaldoc/healdan/web/LoginLandingFilterTest.java`, `RetiredSignInRoutesFilterTest.java`; `healdan-web`'s `AppServletTest`, `AdminAppServletTest`; `apps/user/src/frame/PersonMenu.test.tsx`

**Interfaces:**
- Consumes: Task 7's servlet and Tasks 8 to 10's app at `/signin/`.

- [ ] **Step 1: Write the failing tests**
- `LoginLandingFilterTest`: `login.jsp` → `302` to `/signin/` with `RequestedUrl` set as today (`/app/` or `/frontend.jsp` by Start In; an old link's `/display/docId/5` from `?docId=5`; a waiting `/app/…` kept; `?switch` leaving it unset); `?signin=no-group` → `/signin/?signin=no-group`; `?signin=<script>` → `/signin/`; the chain is never called.
- `RetiredSignInRoutesFilterTest`: a `POST` to each of the four paths → `404`, the chain never called.
- `AppServletTest`/`AdminAppServletTest`: a signed-out page → `302` to `/signin/`, the return path stored as before.
- `PersonMenu.test.tsx`: Sign Out goes to `/signin/?signed-out`.

- [ ] **Step 2: Run them to see them fail**

Run: `mvn -pl healdan-core test -Dtest='LoginLandingFilterTest,RetiredSignInRoutesFilterTest'`
Expected: FAIL.

- [ ] **Step 3: Implement the four changes.**

- [ ] **Step 4: Run them all**

Run: `mvn -pl healdan-core test -Dtest='LoginLandingFilterTest,RetiredSignInRoutesFilterTest,OldLinkTest' && mvn -pl healdan-core -DskipTests install && mvn -pl healdan-web test -Dhealdan.web.skip=true && (cd healdan-web/web && npx vitest run)`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add healdan-core/src healdan-web
git commit -m "Sign-in page: every way in goes to /signin/; the GWT page's leaky routes answer 404"
```

### Task 12: The helper's words

**Files:**
- Modify: `clients/helper/Healdan.Helper.Core/Session/HelperSession.cs` (the provider codes' map, per Global Constraints)
- Test: `clients/helper/Healdan.Helper.Core.Tests/Session/HelperSessionTests.cs`, `clients/helper/Healdan.Helper.Tests/Windows/SignInWindowTests.cs` (their quoted sentences)

- [ ] **Step 1: Change the tests' expected sentences** to "… Contact an administrator." and "… Try again, or contact an administrator."
- [ ] **Step 2: Run them to see them fail**

Run: `dotnet test clients/helper/Healdan.Helper.sln --filter "FullyQualifiedName~HelperSessionTests|FullyQualifiedName~SignInWindowTests"`
Expected: FAIL on the sentences.

- [ ] **Step 3: Change the map.**
- [ ] **Step 4: Run them to see them pass** (the same command). Expected: PASS.
- [ ] **Step 5: Commit**

```bash
git add clients/helper
git commit -m "Sign-in page: the helper says Contact an administrator."
```

### Task 13: Browser specs and the Docker tests

**Files:**
- Modify: `healdan-web/web/e2e/helpers.ts` (`signIn` fills the fields by their labels, Username and Password, at `/signin/`, opening the password form behind the providers' link when the server lists a provider), every spec that opens `/login.jsp` (`a11y`, `admin-*`, `checked-out`, `columns`, `context-menu`, `favorite-names`, `filing`, `finding`, `folders`, `keyboard`, `organising`, `resizing`, `signin`, `trash`, `working`) to open `/signin/` and expect `/\/signin\//`
- Create: `healdan-web/web/e2e/signin-page.spec.ts`
- Modify: `docker/smoke-test.sh` (step 2: `/login.jsp` → `302` to `/signin/`, `/signin/` → `200`, `/pswrecovery` → `404`; the two `object-src 'none'` checks read `$LOADER`'s policy), `docker/tests/test-image.sh` and `test-overlays.sh` (`/signin/` for `/login.jsp`), `docker/tests/test-signin.sh` (step 3 ends at `$BASE/signin/?signin=no-group`), `docker/tests/test-web.sh` (`signs_in` posts JSON to `POST /api/v1/session` with `Sec-Fetch-Site: same-origin` and `X-Healdan-Client: web`, expecting `200`)

- [ ] **Step 1: Write `signin-page.spec.ts`** (Chromium and WebKit, the smoke stack):
- `signs in at /signin/ and lands in the app`; `a link into the app comes back after signing in` (as `signin.spec.ts`).
- `a wrong password says so and keeps the username`.
- `a temporary password is changed on the page and signs in`: as `admin`, signed in in a page of its own, `page.evaluate` a `fetch` of `POST /api/v1/admin/users` with `X-Healdan-Client: web` (so the browser sends the web session's headers) to make a person for this run, with no email; its answer's `temporaryPassword` has to change. Sign in as that person, choose a new password, land in `/app/`. `webuser` is never changed, as the other specs sign in as it.
- `Sign Out says so`; `the Classic Interface comes through the page` (`/frontend.jsp` signed out → `/signin/` → sign in → the app, then the person menu's Classic Interface opens `frontend.jsp`).
- `Forgot Your Password? isn't offered on a stack without a public address or mail`.
- `a11y.spec.ts`: Axe on `/signin/` (form, refusal, providers' fold).

- [ ] **Step 2: Run the stack's tests**

Run: `docker/smoke-test.sh` (it builds the image and runs step 9's browser specs through `docker/tests/test-web.sh`)
Expected: every check PASS, including the new spec in both browsers.

- [ ] **Step 3: Commit**

```bash
git add healdan-web/web/e2e docker
git commit -m "Sign-in page: the browser specs and the Docker tests sign in at /signin/"
```

### Task 14: Docs, notes and pictures

**Files:**
- Modify (spec §12.3): `site/content/user/getting-started/signing-in/index.md` and its pictures (`sign-in.png`, `sign-in-provider.png`, and new `sign-in-refused.png`, `new-password.png`, `forgot-password.png`), `site/content/user/getting-started/your-profile-and-password/index.md`, `site/content/user/the-classic-interface.md`, `site/content/install/configuration.md`, `site/content/install/sign-in/_index.md` (and the provider pages' pictures that show the page), `site/content/install/troubleshooting.md`, `site/content/install/upgrading.md`, `site/content/install/known-limitations.md` (if anything there changes), `site/content/admin/healdan-settings/index.md`, `site/content/developer/the-web-app.md`, `site/content/developer/api.md`, `site/content/developer/how-healdan-extends-logicaldoc.md`, `site/content/developer/tests.md`, `site/content/developer/building-from-source.md`
- Modify: `healdan-web/CLAUDE.md` (the third app, its servlet, policy and dev server; `ReturnPath`'s redirect target), `healdan-api/CLAUDE.md` (the five routes, `BrowserSignIn`, `PasswordChanges`), `healdan-core/CLAUDE.md` (`PasswordResets`, `hd_password_reset`, the retired routes), `docker/CLAUDE.md` (the sign-in in the tests), `docs/ROADMAP.md` (this design's line under "Admin app, then retiring the old GWT UI": designed, spec and plan, built), `docs/reference/upstream-edits.md` (the notes of spec §12.1), `docs/reference/healdan-api-inventory.md`, `docs/reference/logicaldoc-ce-capability-map.md`

- [ ] **Step 1: Take the pictures** on the demo stack (`python3 docker/demo/build.py`, the Developer Guide's A Demo Firm for Screenshots), as `pnair`, in Light, at the sizes the pages use today.
- [ ] **Step 2: Write the pages** by the Writing Docs rules (Title Case, British spelling), the refusals' table in "Contact an administrator."'s words, Remember me and the language picker gone.
- [ ] **Step 3: Run the docs checks**

Run: `python3 -m unittest discover -s .github/scripts/tests && hugo --source site --panicOnWarning && python3 .github/scripts/check-site-sources.py && python3 .github/scripts/check-site-links.py && python3 .github/scripts/check-logicaldoc-doc-links.py && python3 .github/scripts/check-logicaldoc-hosts.py`
Expected: PASS.

- [ ] **Step 4: Commit**

```bash
git add site docs healdan-web/CLAUDE.md healdan-api/CLAUDE.md healdan-core/CLAUDE.md docker/CLAUDE.md
git commit -m "Sign-in page: the docs, the notes and the pictures"
```

## After the tasks

- Open the pull request to `master` with the spec, the mockups and this plan; CI's `build`, `Test (amd64)`, `Test (arm64)`, `Clients`, `Web` and `Docs site` must pass.
- The owner's acceptance is spec §13.2, on the owner's server once it's upgraded (its step 4 needs a server that sends email).
- `docs/ROADMAP.md` then says built, with the PR.
