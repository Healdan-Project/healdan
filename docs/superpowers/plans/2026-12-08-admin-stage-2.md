# The Admin App, Stage 2: Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Give every administration screen still only in the Classic Interface a future in the Admin app, or drop it, so an administrator never needs the Classic Interface; and remove WebDAV, CMIS and LogicalDOC's REST service.

**Architecture:**
- **`healdan-core`** gains four packages under `com.logicaldoc.healdan.admin` (`signin`, `settings`, `properties`, `about`) and additions to `people`, `logs` and `workspace`. Each is a thin, recorded service over the classes that already own the rule (`SignInProviders`, `SignInAdmin`, `HealdanSettings`, `ProfileSchema`, `TrashRestore`).
- **`healdan-api`** gains the routes of spec §8.1 in `com.logicaldoc.healdan.api.admin`, in `openapi-admin.yaml`.
- **`healdan-web`**'s Admin app gains Sign-In, a Settings group of seven pages, Checked Out, Signed In and three tabs.
- **The removals** are classes in `healdan-core`'s `web` package and a start step, with no upstream edit.

**Tech Stack:** Java 25, Spring 6.2, Hibernate 7, CXF 4 JAX-RS, Log4j 2, JUnit 4 (`AbstractHealdanTestCase`, `ApiTestCase`) on PostgreSQL 18. React 19, TypeScript, React Aria Components through `@healdan/ui`, TanStack Query and Router, Vitest, Testing Library, Playwright.

**Spec:** [`docs/superpowers/specs/2026-12-08-admin-stage-2-design.md`](../specs/2026-12-08-admin-stage-2-design.md), with its [mockups](../specs/2026-12-08-admin-stage-2-mockups/README.md). Every task's implementer reads the sections its task names, and the first spec's §7.2 and §9. Where a mockup and the spec differ, the spec wins; the mockups' README lists three places they do.

**Status:** written on 2026-12-08, after the spec's approval, and approved by the owner the same day for subagent-driven building. Phase 1 (Tasks 1 to 4) was built the same day, in pull request `Admin app: Sign-In` (Healdan-Project/healdan#370), and Phase 2 (Tasks 5 to 9) on 2026-12-08 too, in pull request `Admin app: Settings` (Healdan-Project/healdan#371). Phase 3 (Tasks 10 to 13) was built on 2026-12-09, in pull request `Admin app: Properties` (Healdan-Project/healdan#372), and Phase 4 (Tasks 14 to 16) on 2026-12-09 too, in pull request `Admin app: Indexing, About and Detail Levels` (Healdan-Project/healdan#375). Phase 5 (Tasks 17 and 18) was built on 2026-12-10, in pull request `Admin app: Checked Out, Signed In and Deleted Templates` (Healdan-Project/healdan#378), and Phase 6 (Tasks 19 to 21) on 2026-12-10 too, in pull request `Remove WebDAV, CMIS and LogicalDOC's REST service` (Healdan-Project/healdan#379). All six have merged, the last on 2026-12-10, and no task edited an upstream file. Their departures from this plan are in the [Decision Log](#decision-log). Task 22, the records, was written on 2026-12-10; the owner's walkthrough (spec §14.2) remains.

## Global Constraints

Every task's requirements include these.

- **No upstream edit.** No file in a `logicaldoc-*` module changes (spec §12.1). A task that finds it can't avoid one stops and asks the owner.
- **The Classic Interface's screens aren't edited** (spec §2). Reads and writes go through the classes that already own each setting, so its tabs and the new pages can't disagree while both exist (spec §8).
- **Who gets in.** `admin` only. Every route carries `@AdminRoute(area)`, is never `@Public`, and refuses a device token with `403 web-session-only`.
- **A secret is write-only** (spec §6.2): a provider's client secret, the mail server's password and Microsoft 365's client secret are in no response, log line, `hd_admin_event` row, or About's report. An event records one only as `{"secret":true}`.
- **A settings save is all or none** (spec §6.2): every field is checked before any is written, and a refusal is `422 validation` naming each field.
- **Every change is recorded** in `hd_admin_event` through `AdminEvents`: `record` inside the change's transaction, `recordAfter` where the change writes `context.properties`. Each action's key is in `AuditWordsTest`'s sources.
- **Check order:** `400`, `404`, `422 validation`, `409 refused`, as RFC 9457 problems with stable codes.
- **The contract changes with the route:** `openapi-admin.yaml` in the same commit (`RouteCoverageTest`, `AdminRoutesTest`).
- **Text a person types** passes `StorableText.holds` (a refusal ends `StorableText.CANT_KEEP`), and is trimmed in Java before SQL compares it.
- **The SQL rules** of the root `CLAUDE.md`'s Persistence section: no statement expected to fail inside a transaction, `Savepoints.run` where one may, `cast(x as text)` never `::`, `on conflict` naming its key, `nulls first` or `last` on a nullable sort key, a flag as an `int`.
- **No new table is expected.** A task that needs one adds the next free Flyway script and leaves the move's `TARGET_VERSION` at 13.
- **Anything that can grow long is a search:** people, groups, matters. Lists that can grow long are paged and sorted on the server.
- **No new runtime npm package.**
- **Words.** Labels are US English and Title Case, in `AD/strings/en-US.ts`. Docs are British, quoting labels in bold as the app shows them (`site/CLAUDE.md`).
- **Licence headers** on every new source file, with the year 2026.
- **Docs change in the same pull request** as the code they describe (spec §13).

## Review Focus

What the spec implies and a task's happy path wouldn't meet, most likely first. Each has its test in the task named.

1. **A settings save that locks people out or stops filing.** A minimum length nobody's password meets while check-at-sign-in is on, an idle sign-out of 0, a largest file of 0, a Default Class that was just removed. A person expects the page to refuse or to warn before Save (Task 6, Task 7, Task 11).
2. **A word that documents hold changing under them.** A Class renamed to another's name in a different case or with a trailing space, a rename while someone files under the old word, a Subclass held only by items in the Trash, a restore after a remove. A person expects no document left holding a word no list offers (Task 11).
3. **A secret leaking sideways.** The client secret in a `GET`, in the event's detail, in a `422`'s echo of the request, in About's Environment tab or its report. A person expects never to see it again once saved (Task 1, Task 6, Task 15).
4. **Half a save.** `context.properties` unwritable after `hd_setting` committed, two administrators saving one page at once, the Classic tab changing the same setting between a page's load and its save. A person expects the page to show what is really stored, and a failed save to say so (Task 5).
5. **A removal that takes too much or too little.** `/services` matching `/servicesX`, `/webdav` reached as `/WebDAV`, `/webdav;x=1` or `/app/../webdav`, a signed-out request getting `401` where a signed-in one gets `404`, and `/api/v1`, `/api/signin/*/callback` and the helper's calls still answering. A person expects the three services gone by every spelling and nothing else touched (Task 20).

## Spec Corrections and Calls This Plan Makes

1. **REST's removal extends `SoapRemover`'s approach in a class of its own,** `RestRemover`, removing CXF `JAXRSServerFactoryBean` definitions outside `ApiServlet`'s bus, and a servlet filter, `GoneServicesFilter`, answers `404` for the three path prefixes ahead of every other filter. Both are needed: the filter is what a request meets, and removing the definitions stops the servers being built at all.
2. **Settings pages share one server helper and one web component** (`SettingsSave`, `SettingsPage`), so "all or none", the unsaved-changes question and the record are written once.
3. **About's build commit** is shown only where the image records one; Task 15 checks and leaves the row out otherwise (spec §15).
4. **Signed In reads CE's open sessions** and joins each to the device token that opened it, where one did; a row with none is the browser (spec §15).
5. **A changed log level is kept in `hd_setting`** (`log.level.<logger>`) and applied at start and on change through Log4j's `Configurator`, never by rewriting `log.xml`, which the image's entrypoint also edits.
6. **Phase 6 moves the Docker tests off REST first, in its own task,** so the removal's task starts from tests that pass without it.

## Conventions

- **Paths.** `HC` = `healdan-core/src/main/java/com/logicaldoc/healdan`, `HCT` = its `src/test/java` twin, `HA` = `healdan-api/src/main/java/com/logicaldoc/healdan/api`, `HAT` = its test twin, `WEB` = `healdan-web/web`, `AD` = `WEB/apps/admin/src`, `SITE` = `site/content`.
- **Server tests** need the test database: `docker/tests/test-db.sh start`. After changing `healdan-core`: `mvn -B -ntp -pl healdan-core -DskipTests install`, then `healdan-api`'s tests.
- **Server test bases:** `AbstractHealdanTestCase` with `HealdanFixtures`; `ApiTestCase` with `ApiCall.webSession(signInWeb(user))`. Each resource test covers `403` for a non-admin and for a device token.
- **Web checks,** from `WEB`: `npm run generate`, `npm run typecheck`, `npm run lint`, `npm test`, `npm run build`.
- **Each screen task** tests with Vitest and Testing Library over `AD/test/fakeApi.ts`, and calls `expectNoAxeViolations` on what it draws.
- **A step that says "Run them to see them fail"** names no command where the task's tests are one class or one file: run that class (`mvn -pl <module> test -Dtest=<Class>`) or file (`npx vitest run <file>`).
- **Each phase ends with a task** that adds its Playwright spec and docs, runs `docker/smoke-test.sh`, and opens its pull request.
- Commit after each task: `Admin app: …`.

## Pull Requests

Each merges to `master` before the next starts.

| PR | Phase | Tasks |
|---|---|---|
| A | 1. Sign-In | 1 to 4 |
| B | 2. Settings: Firm, Passwords and Sessions, Email, Documents | 5 to 9 |
| C | 3. Properties | 10 to 13 |
| D | 4. Indexing, About and Detail Levels | 14 to 16 |
| E | 5. Checked Out, Signed In and Deleted Templates | 17 to 18 |
| F | 6. The removals | 19 to 21 |
| G | The records | 22 |

---

# Phase 1: Sign-In

### Task 1: The Sign-In service

**Files:**
- Create: `HC/admin/signin/{SignInAdministration.java,ProviderRow.java,ProviderDetail.java,ProviderDraft.java,SignInOptions.java,CheckResult.java,LinkedRow.java,UnlinkResult.java,CLAUDE.md}`
- Modify: `HC/admin/AdminArea.java` (add `SIGN_IN`, `SETTINGS`), `HC/admin/CLAUDE.md`
- Test: `HCT/admin/signin/SignInAdministrationTest.java`

**Interfaces:**
- Consumes: `SignInProviders` (`save`, `reorder`, `saveOptions`, its new-id check and remove), `SignInAdmin` (`unlink`, `unlinkEveryone`), `ProviderClient.check`, `SignInIdentityDAO`, `SecretBox`, `AdminEvents`, `HealdanSettings`. Read their signatures before writing; this class adds no rule.
- Produces:

```java
@Service public class SignInAdministration {
	public List<ProviderRow> providers();                  // in button order, with linked count and the last Check
	public SignInOptions options();
	public void saveOptions(SignInOptions options, User actor);
	public void reorder(List<String> ids, User actor);
	public ProviderDetail create(String id, String preset, User actor);    // off, filled from the preset
	public ProviderDetail provider(String id);             // hasSecret, never the secret
	public ProviderDetail save(String id, ProviderDraft draft, boolean newKey, User actor); // draft.secret null keeps it
	public void remove(String id, User actor);
	public CheckResult check(String id, User actor);       // stores signin.<id>.checked and .checked.ok
	public Page<LinkedRow> linked(String id, String q, int offset, int limit);
	public UnlinkResult unlink(long userId, User actor);   // temporaryPassword null when emailed
	public List<UnlinkResult> unlinkEveryone(String id, User actor);
}
```
- `ProviderDraft(label, enabled, issuer, clientId, secret, identityClaim, usernameClaim, emailClaim, groupsClaim, linkByEmail, List<GroupMapping> groups)`.

- [ ] **Step 1: Write the failing tests**
  - `create` with each preset gives the preset's label and claims (spec §3, `Preset`), off; a reserved or taken id is refused with `SignInProviders`' message.
  - `save` keeps the secret when the draft's is null, refuses an empty one when none is stored, and refuses an identity claim or issuer change while someone is linked.
  - `save` with the sealing key missing throws the existing `SecretKeyMissingException`; with `newKey` true it seals with a new key.
  - `check` stores its time and outcome, and `providers()` shows them; a sign-in writes neither.
  - `remove` is refused with someone linked; `reorder` refuses an unknown or repeated id.
  - `unlink` gives a temporary password only when it wasn't emailed; `unlinkEveryone` returns one result a person.
  - Each change writes one `hd_admin_event`. **Review Focus 3:** after a `save` with a secret, no `hd_admin_event.hd_detail` contains it, and `provider(id)` has no field holding it.
  - The group map: a personal group or a missing group is refused; a row for a deleted group is dropped on save.

- [ ] **Step 2: Run them to see them fail.**
- [ ] **Step 3: Implement** as calls to the classes above, each followed by `AdminEvents.record` in the same transaction where there is one.
- [ ] **Step 4: Run them to see them pass.**
- [ ] **Step 5: Commit**: `Admin app: the sign-in service`

### Task 2: The Sign-In API

**Files:**
- Create: `HA/admin/{AdminSignInResource.java,SignInView.java}`
- Modify: `HA/admin/AdminUsersResource.java` (`POST /users/{id}/unlink`), `healdan-api`'s `openapi-admin.yaml`, `HA/admin/CLAUDE.md`
- Test: `HAT/admin/AdminSignInResourceTest.java`, `HAT/admin/AdminUsersResourceTest.java`

**Interfaces:**
- Consumes: `SignInAdministration` (Task 1).
- Produces: spec §8.1's `SIGN_IN` row and `POST /v1/admin/users/{id}/unlink`. `PUT /sign-in/providers/{id}` takes `newKey` in its body. Refusal codes: `secret-key-missing` (`409`), `provider-linked` (`409`, on remove and on a locked field), `id-taken` and `id-reserved` (`422`), `not-linked` (`409`, on unlink).

- [ ] **Step 1: Write the failing tests**: each route's happy path; `403` for a non-admin and a device token; the check order; each refusal's code; `GET /sign-in` and `GET /sign-in/providers/{id}` carry `hasSecret` and no secret; a `422` never echoes the secret sent (**Review Focus 3**); `linked` pages and filters by `q`.
- [ ] **Step 2: Run them to see them fail. Step 3: Implement.** `@AdminRoute(AdminArea.SIGN_IN)` on the resource; the unlink route stays `PEOPLE`. **Step 4: Run them to see them pass.**
- [ ] **Step 5: Commit**: `Admin app: the sign-in API`

### Task 3: The Sign-In screens

**Files:**
- Create: `AD/views/{SignInView.tsx,ProviderView.tsx}`, `AD/signin/{queries.ts,AddProviderDialog.tsx,ProviderDetails.tsx,GroupMap.tsx,LinkedPeople.tsx,PasswordOptions.tsx,NewKeyQuestion.tsx,UnlinkDialog.tsx,columns.tsx}`, tests beside each
- Modify: `AD/router.tsx`, `AD/addresses.ts` (`/admin/sign-in`, `/admin/sign-in/{id}`), `AD/strings/en-US.ts`, `AD/test/fakeApi.ts`

**Interfaces:**
- Produces: `UnlinkDialog({ person, provider, onDone })`, which Task 4 uses on a person's page.

- [ ] **Step 1: Write the failing tests**, to spec §7.1, §7.2 and `01-settings-and-sign-in.html`:
  - The list's columns and statuses; drag and the keyboard both reorder and call `PUT /sign-in/order`.
  - **Add Provider** suggests `authentik` or `entra` from the kind, says the id can't change, and opens the new page.
  - Details: the secret field shows "Set. Leave empty to keep it." or "Not set"; the identity claim and issuer are locked with their reason while people are linked; the redirect address copies; with no public address it says it's a guess.
  - **Check** is disabled with unsaved changes, and shows what answered or each problem.
  - **Turn Off** asks first only with people linked; **Remove** is absent with people linked and says why.
  - `secret-key-missing` opens the new-key question, and a yes saves with `newKey`.
  - Group Map: the Healdan group is a search; a deleted group's row says so; the two rules are on the page.
  - Linked People: Unlink and Unlink Everyone ask first; a temporary password that wasn't emailed is shown once.
  - Password options: one Save; the alert's form says when outgoing email isn't set up.
  - Activity: the provider's Administration events, through the component a person's Activity tab uses, filtered by the provider's id (Task 1 records each event with the provider's id as its subject).
  - Leaving with unsaved changes asks. axe in both themes.
- [ ] **Step 2: Run them to see them fail. Step 3: Implement. Step 4: Run them to see them pass.**
- [ ] **Step 5: Commit**: `Admin app: the Sign-In screens`

### Task 4: Unlink on a person's page, Phase 1's browser tests and docs, and PR A

**Files:**
- Modify: `AD/views/UserView.tsx` and its test, `AD/frame/LeftPane.tsx` (Sign-In under People), `AD/strings/en-US.ts` (the two group-map refusals at `admin.groups…` that name the Classic Interface's Sign-In tab now name Sign-In)
- Create: `WEB/e2e/admin-signin.spec.ts`, `SITE/admin/sign-in/index.md`
- Modify: `SITE/admin/healdan-settings/index.md`, `SITE/admin/users-and-groups.md`, `SITE/admin/the-admin-app/index.md`, `SITE/install/sign-in/*.md`, `SITE/developer/api.md`, `docs/reference/healdan-api-inventory.md`

- [ ] **Step 1: Write the failing tests**: a provider account's page offers **Unlink from <provider>…** where a password account's offers Reset Password; the dialog's words are spec §7.2's.
- [ ] **Step 2: Run them to see them fail. Step 3: Implement. Step 4: Run them to see them pass.**
- [ ] **Step 5: Write `admin-signin.spec.ts`**, on the sign-in overlay: as `admin`, add a provider from the Authentik preset against the overlay's provider, Check it, map a group, save; sign in through it as the overlay's person; back as `admin`, see them under Linked People, unlink them from their page, and see the provider's count fall.
- [ ] **Step 6: Docs, smoke test and PR A:** `Admin app: Sign-In`.

---

# Phase 2: Settings, part one

### Task 5: The settings frame, Firm and Documents, on the server

**Files:**
- Create: `HC/admin/settings/{SettingsSave.java,LogicalDocSettings.java,FirmSettings.java,FirmSettingsService.java,DocumentSettings.java,DocumentSettingsService.java,CLAUDE.md}`
- Test: `HCT/admin/settings/{SettingsSaveTest.java,FirmSettingsServiceTest.java,DocumentSettingsServiceTest.java}`

**Interfaces:**
- Consumes: `HealdanSettings`, `MatterNumbering.checkMode` and `setMode`, `DocNumberCounter`, `ProfileSchema.classOptions()`, CE's `ContextProperties`, `FieldRefusal`, `AdminEvents.recordAfter`.
- Produces:

```java
public final class LogicalDocSettings {            // the one reader and writer of context.properties for these pages
	public static String get(String key); public static int getInt(String key, int fallback);
	static void write(Map<String, String> changes) throws IOException;   // one write of the file
}
@Component public class SettingsSave {
	/** Checks came first. Writes hd in a transaction, then ld once; if ld fails, puts hd back and throws. Records one event. */
	public void save(String page, Map<String, String> hd, Map<String, String> ld, Map<String, Object[]> changed, User actor);
}
public record FirmSettings(String matterLabel, String matterLabelPlural, String numbering, String defaultClass,
		long nextDocumentNumber, int recentDays) {}
public record DocumentSettings(int largestFileMb, List<String> refusedTypes, int previewLargestMb,
		int copyMaxDocuments, int zipMaxDocuments, long zipMaxBytes, int removedDays) {}
@Service public class FirmSettingsService { FirmSettings read(); void save(FirmSettings s, User actor); long raiseNextDocumentNumber(long to, User actor); }
@Service public class DocumentSettingsService { DocumentSettings read(); void save(DocumentSettings s, User actor); }
```
- Both `save` methods throw the app's existing validation exception carrying `List<FieldRefusal>`; read `FieldRefusal`'s callers for its name.

- [ ] **Step 1: Write the failing tests**
  - Firm: the checks of `HealdanSettingsServiceImpl` (labels not empty and at most 50; numbering refused firm-wide while numbers clash; Default Class one of the options; recent days 1 to 3,650); saving the matter label renames the profile's matter attribute as the Classic save does; `raiseNextDocumentNumber` refuses a number not above the current one or above 999,999,999,999.
  - Documents: largest file at least 1 MB; refused types trimmed, lower-cased, without dots; preview limit 0 or more; copy and ZIP limits at least 1; removed days 1 to 365. Each lands in the key spec §3 names (`upload.maxsize`, `upload.disallow`, `gui.preview.maxfilesize` with the default tenant's prefix; `copy.maxDocuments`, `zip.maxDocuments`, `zip.maxBytes`, `trash.removedDays` in `hd_setting`).
  - One refusal writes nothing. One event a save, listing only the fields that changed, old and new.
  - **Review Focus 4:** `SettingsSaveTest` makes the `context.properties` write fail (an unwritable file) and asserts the `hd_setting` values are back and no event is written; two saves at once leave one whole page; a value changed through `HealdanSettings` after `read()` is what the next `read()` returns.
  - **Review Focus 1:** a largest file of 0 is refused; a Default Class that isn't an option is refused.
- [ ] **Step 2: Run them to see them fail. Step 3: Implement.** `SettingsSave` keeps the `hd_setting` values it replaced and writes them back in a second transaction when the file write throws. **Step 4: Run them to see them pass.**
- [ ] **Step 5: Commit**: `Admin app: the settings frame, Firm and Documents`

### Task 6: Passwords and Sessions, and Email, on the server

**Files:**
- Create: `HC/admin/settings/{AccessSettings.java,AccessSettingsService.java,EmailSettings.java,EmailSettingsService.java,TestEmailResult.java}`
- Test: `HCT/admin/settings/{AccessSettingsServiceTest.java,EmailSettingsServiceTest.java}`

**Interfaces:**
- Consumes: `SettingsSave`, `LogicalDocSettings` (Task 5), `ApiTokens` (its `capLifetime`), `OutgoingEmail`, `PasswordResets`.
- Produces:

```java
public record AccessSettings(int minLength, boolean upper, boolean lower, boolean digit, boolean symbol, int expireDays,
		boolean refuseUsedBefore, boolean offerForgot, boolean checkAtSignIn /* read-only */, int idleMinutes,
		int deviceIdleDays, int deviceMaxDays, int recheckMinutes, List<String> apiOrigins) {}
public record EmailSettings(String kind /* smtp | microsoft365 */, String host, int port, String security, String username,
		boolean hasPassword, String sender, String clientId, boolean hasClientSecret, String clientTenant, boolean setUp) {}
@Service public class AccessSettingsService { AccessSettings read(); void save(AccessSettings s, User actor); }
@Service public class EmailSettingsService {
	EmailSettings read(); void save(EmailSettings s, String password, String clientSecret, User actor); // null keeps a secret
	TestEmailResult test(User actor);            // to actor's own address, through OutgoingEmail
}
```

- [ ] **Step 1: Write the failing tests**
  - Access: the keys of spec §3 and §7.4 (`default.password.size`, `.uppercase`, `.lowercase`, `.digit`, `.special`, `.ttl`, `.enforcehistory`, `default.gui.lostpassword.show`, `default.session.timeout`, and `api.token.idledays`, `api.token.maxdays`, `signin.recheck.minutes`, `api.cors.origins` in `hd_setting`). A switch turned on writes 1 where the count was 0; a stored count above 1 survives a save that leaves its switch on. `password.sequence`, `.occurrence`, `.checklogin` and `security.user.maxinactivity` are never written.
  - Floors: minimum length 8 to 64, idle at least 5 minutes, re-check at least 1; device max not less than device idle; each origin matches `^https?://host(:port)?$`. Saving a lower device max caps existing tokens.
  - **Review Focus 1:** an idle sign-out of 0 is refused; `read()` reports `checkAtSignIn` so the page can warn; a new temporary password made after a save meets the saved rules.
  - Email: each `default.smtp.*` key; `kind` `microsoft365` needs client ID and tenant and a stored or sent client secret; a null password keeps the stored one. `read()` returns `hasPassword`, never the value. **Review Focus 3:** no event row and no log line holds either secret.
  - `test` sends through `OutgoingEmail` to the actor's address and returns the mail server's refusal as text when it fails; an actor with no address is refused before sending.
- [ ] **Step 2: Run them to see them fail. Step 3: Implement. Step 4: Run them to see them pass.**
- [ ] **Step 5: Commit**: `Admin app: Passwords and Sessions, and Email, on the server`

### Task 7: The settings API

**Files:**
- Create: `HA/admin/{AdminSettingsResource.java,SettingsView.java}`
- Modify: `openapi-admin.yaml`
- Test: `HAT/admin/AdminSettingsResourceTest.java`

**Interfaces:**
- Produces: `GET`, `PUT /v1/admin/settings/{firm,access,documents,email}`; `POST /settings/firm/next-document-number` `{ "to": n }`; `POST /settings/email/test`. `PUT /settings/email` takes `password` and `clientSecret` as optional fields beside the record.

- [ ] **Step 1: Write the failing tests**: each route; `403`s; a `422` names every bad field at once; no `GET` or `422` carries a secret; the test route answers `409 refused` with code `email-not-set-up` when it isn't.
- [ ] **Step 2: Run them to see them fail. Step 3: Implement,** `@AdminRoute(AdminArea.SETTINGS)`. **Step 4: Run them to see them pass.**
- [ ] **Step 5: Commit**: `Admin app: the settings API`

### Task 8: The Settings group and its first four pages

**Files:**
- Create: `AD/settings/{SettingsPage.tsx,SettingRow.tsx,queries.ts,Settings.module.css}`, `AD/views/{FirmSettingsView.tsx,AccessSettingsView.tsx,EmailSettingsView.tsx,DocumentSettingsView.tsx}`, `AD/settings/RaiseNumberDialog.tsx`, tests beside each
- Modify: `AD/router.tsx`, `AD/addresses.ts` (`/admin/settings/{firm,access,email,documents}`), `AD/strings/en-US.ts`, `AD/test/fakeApi.ts`

**Interfaces:**
- Produces: `SettingsPage<T>({ title, query, save, children, warnBeforeSave? })`: one Save and Discard, problems beside their fields from a `422`, the unsaved-changes question, and a refresh when the window comes back. Tasks 12 and 16 reuse it.

- [ ] **Step 1: Write the failing tests**, to spec §6.2, §7.3 to §7.6 and the mockups:
  - `SettingsPage`: Save is disabled with no change; a `422` puts each problem beside its field and keeps what was typed; Discard restores; leaving asks.
  - Firm: firm-wide numbering says why it's refused before Save; **Raise…** asks for a higher number and confirms.
  - Passwords and Sessions: the four switches; **Review Focus 1:** with `checkAtSignIn` true, raising the minimum length or turning a switch on shows, before Save, that people whose password no longer meets the rules will choose a new one at their next sign-in; Offer Forgot Your Password? says when outgoing email isn't set up, with a link to Email.
  - Email: the banner's two states; Microsoft 365 swaps the password for three fields; **Send Test Email** is disabled with unsaved changes and shows the answer.
  - Documents: each number's unit and its meaning for 0.
  - axe in both themes.
- [ ] **Step 2: Run them to see them fail. Step 3: Implement. Step 4: Run them to see them pass.**
- [ ] **Step 5: Commit**: `Admin app: the first Settings pages`

### Task 9: Phase 2's browser tests and docs, and PR B

**Files:**
- Modify: `AD/frame/LeftPane.tsx` (the Settings group, with these four)
- Create: `WEB/e2e/admin-settings.spec.ts`, `SITE/admin/settings/{_index.md,firm.md,passwords-and-sessions.md,email.md,documents.md}`
- Modify: `SITE/admin/healdan-settings/index.md`, `SITE/admin/system/{outgoing-email.md,interface-settings.md}`, `SITE/admin/the-admin-app/index.md`, `SITE/developer/api.md`

- [ ] **Step 1: Write `admin-settings.spec.ts`**, restoring each value at its end: lower the largest file and see a bigger upload refused in the User app as `webuser`; raise the minimum length and see a shorter new password refused on Reset Password's change step; rename the matter label and see it in the User app's left pane; an Audit Trail row for each.
- [ ] **Step 2: Docs, smoke test and PR B:** `Admin app: Settings`.

---

# Phase 3: Properties

### Task 10: Class and Subclass, on the server

**Files:**
- Create: `HC/admin/properties/{ClassOptions.java,ClassRow.java,SubclassRow.java,WordUse.java,CLAUDE.md}`
- Test: `HCT/admin/properties/ClassOptionsTest.java`

**Interfaces:**
- Consumes: `ProfileSchema` (the set's `docclass` and `docsubclass` options, a Subclass option's category being its Class), `HealdanSettings` (`class.default`), the search-folder rule store, CE's attribute-option DAO, the indexer's "index again" flag on a document.
- Produces:

```java
@Service public class ClassOptions {
	public List<ClassRow> classes();                                   // name, position, subclasses, documents, isDefault
	public List<SubclassRow> subclasses(String className);
	public void addClass(String name, User actor); public void addSubclass(String className, String name, User actor);
	public void renameClass(String from, String to, User actor);       // one transaction, see below
	public void renameSubclass(String className, String from, String to, User actor);
	public void removeClass(String name, User actor); public void removeSubclass(String className, String name, User actor);
	public void orderClasses(List<String> names, User actor); public void orderSubclasses(String className, List<String> names, User actor);
	WordUse use(String attribute, String value, String category);      // documents, folders, searchFolders, inTrash
}
```

- [ ] **Step 1: Write the failing tests**
  - A rename updates, in one transaction: the option, the value on every document and folder that holds it (workspace templates' folders and deleted rows included), every search folder's rule naming it, `class.default` when it's the default, and a renamed Class's Subclass options' category. The documents are marked to be indexed again. Earlier versions keep the old word.
  - **Review Focus 2:** a rename to a name another Class has, compared trimmed and without case, is refused; a rename that only changes case is allowed; a document filed under the old word while the rename runs holds the new word after both commit (two threads, with the rename taking a lock the filing path's write waits for or re-reads behind; assert no document holds the old word); a Subclass held only by a document in the Trash can't be removed, the refusal's `WordUse.inTrash` is 1, and restoring that document after a rename shows the new word.
  - Remove is refused for the Default Class, and for anything a document, folder or search folder holds; removing a Class with unused Subclasses removes them.
  - Names pass `StorableText.holds`, are trimmed, and are at most the option column's length.
  - Each change writes one event with the counts it touched.
- [ ] **Step 2: Run them to see them fail. Step 3: Implement.** The rename takes a transaction-level advisory lock keyed on the attribute, updates `ld_document_ext` and `ld_folder_ext` by value, then the option, so a concurrent filing sees either word whole. **Step 4: Run them to see them pass.**
- [ ] **Step 5: Commit**: `Admin app: Class and Subclass options`

### Task 11: Custom properties, on the server

**Files:**
- Create: `HC/admin/properties/{CustomProperties.java,CustomProperty.java,PropertyKind.java,BuiltInProperty.java}`
- Test: `HCT/admin/properties/CustomPropertiesTest.java`

**Interfaces:**
- Consumes: `ProfileSchema` (which attributes are fixed or document-only; anything else is custom), CE's template and attribute-set DAOs, `ClassOptions.use` (Task 10).
- Produces:

```java
public enum PropertyKind { TEXT, NUMBER, DATE, YES_NO, LIST, PERSON }   // each maps to one CE attribute type
public record CustomProperty(String name /* internal, made once */, String label, PropertyKind kind, List<String> choices, long documentsWithValue) {}
@Service public class CustomProperties {
	public List<CustomProperty> list(); public List<BuiltInProperty> builtIn();
	public CustomProperty add(String label, PropertyKind kind, List<String> choices, User actor);
	public CustomProperty edit(String name, String label, List<String> choices, User actor);   // a renamed choice updates its holders
	public void remove(String name, User actor); public void order(List<String> names, User actor);
}
```

- [ ] **Step 1: Write the failing tests**
  - `add` puts the attribute in the set and the template, optional, inherited (`ProfileSchema.inheritable()` contains it), after the built-in ones; the internal name is a slug of the label, unique, never a built-in's name.
  - A document's properties through `ProfileView` show it, and a value set on a folder reaches a document filed in it.
  - `edit` never changes the kind; a List choice renames with its holders and can't be removed while held, Trash included.
  - `remove` is refused while a document or folder holds a value.
  - **Review Focus 1 and 2:** no method here accepts a built-in property's name: `edit`, `remove` and `order` refuse `client`, `matter`, `docclass`, `docsubclass`, the email fields and the rest of `ProfileSchema`'s own, and after any call `ProfileSeed`'s attributes are as they were.
  - `builtIn()` lists each of `ProfileSchema`'s own with a sentence key for where its value comes from.
- [ ] **Step 2: Run them to see them fail. Step 3: Implement. Step 4: Run them to see them pass.**
- [ ] **Step 5: Commit**: `Admin app: custom properties`

### Task 12: The Properties API and screen

**Files:**
- Create: `HA/admin/{AdminPropertiesResource.java,PropertiesView.java}`, `AD/views/PropertiesView.tsx`, `AD/properties/{queries.ts,ClassLists.tsx,CustomList.tsx,BuiltInList.tsx,PropertyDialog.tsx,RenameDialog.tsx}`, tests
- Modify: `openapi-admin.yaml`, `AD/router.tsx`, `AD/addresses.ts` (`/admin/settings/properties`), strings, `fakeApi.ts`
- Test: `HAT/admin/AdminPropertiesResourceTest.java`

**Interfaces:**
- Produces: `GET /v1/admin/properties` (classes with their subclasses, custom, built-in); `POST`, `PUT`, `DELETE /properties/classes[/{name}]`, `/properties/classes/{name}/subclasses[/{sub}]`, `/properties/custom[/{name}]`; `PUT /properties/classes/order`, `/properties/classes/{name}/subclasses/order`, `/properties/custom/order`. Refusals: `in-use` (`409`, with `documents`, `folders`, `searchFolders`, `inTrash`), `is-default` (`409`), `name-taken` (`422`), `built-in` (`409`).

- [ ] **Step 1: Write the failing tests**: the API's routes, `403`s and codes; the screen to spec §7.7 and `02-settings-pages.html`: the tab is in the address; Remove is absent where the counts say it's used; an `in-use` answer that raced the page says how many holders are in the Trash; the rename dialog says the documents follow; Add Property's kind can't be changed in Edit; Built In has no controls; reorder by drag and by keyboard; axe.
- [ ] **Step 2: Run them to see them fail. Step 3: Implement. Step 4: Run them to see them pass.**
- [ ] **Step 5: Commit**: `Admin app: the Properties screen`

### Task 13: Phase 3's browser tests and docs, and PR C

**Files:**
- Modify: `AD/frame/LeftPane.tsx`
- Create: `WEB/e2e/admin-properties.spec.ts`
- Modify: `SITE/admin/system/property-templates/index.md` (rewritten for Properties, moved to `SITE/admin/settings/properties.md` with an alias), `SITE/admin/the-admin-app/index.md`, `SITE/developer/api.md`

- [ ] **Step 1: Write `admin-properties.spec.ts`**, with names of its own run: add a Class and a Subclass; file a document under them in the User app; rename the Subclass and see the document show the new word and a search by Class and Subclass find it; see Remove absent; add a custom Date property and set it on the document in the User app; delete the document for good and remove everything the spec added.
- [ ] **Step 2: Docs, smoke test and PR C:** `Admin app: Properties`.

---

# Phase 4: Indexing, About and Detail Levels

### Task 14: Indexing settings and log levels, on the server

**Files:**
- Create: `HC/admin/settings/{IndexingSettings.java,IndexingSettingsService.java}`, `HC/admin/logs/{LogLevels.java,LogLevel.java,LogLevelsStartup.java}`
- Test: `HCT/admin/settings/IndexingSettingsServiceTest.java`, `HCT/admin/logs/LogLevelsTest.java`

**Interfaces:**
- Consumes: `SettingsSave`, `LogicalDocSettings`, `IndexRules`, `IndexSettings`, `HealdanSettings`, Log4j's `Configurator` and `LoggerContext`.
- Produces:

```java
public record IndexingSettings(String includes, String excludes, String unreadable /* the choices IndexSettings really has */,
		int timeoutSeconds, long maxTextMb /* 0 = all, stored as -1 */, int threads, boolean threadsNeedRestart) {}
@Service public class IndexingSettingsService { IndexingSettings read(); void save(IndexingSettings s, User actor); }
public record LogLevel(String logger, String level, String shipped) {}
@Service public class LogLevels {
	public static final List<String> LEVELS = List.of("ERROR", "WARN", "INFO", "DEBUG", "TRACE");
	public List<LogLevel> changed(); public void set(String logger, String level, User actor); public void reset(String logger, User actor);
	public void applyAll();        // at start, from hd_setting's log.level.<logger>
}
```

- [ ] **Step 1: Write the failing tests**
  - Indexing: the keys spec §7.8 names, the patterns, the choice and the timeout with the default tenant's prefix, `index.maxtext` and `threadpool.IndexerTask.max` global; 0 for the text limit stores -1 and -1 reads as 0; timeout at least 10; threads 1 to 8; a pattern list passes `StorableText.holds`. `IndexRules` applies a saved pattern to the next Try Again without a restart.
  - Log levels: `set` changes the live logger and writes `log.level.<logger>`; `applyAll` after clearing the live configuration puts it back; `reset` returns the logger to what `log.xml` gives it and deletes the row; `OFF` and `FATAL` are refused, as is the root logger and a name that isn't a Java package or class name; `ErrorCapture` still receives an ERROR from a logger set to `ERROR`.
- [ ] **Step 2: Run them to see them fail. Step 3: Implement.** `LogLevelsStartup` is a `HealdanStartListener` that calls `applyAll()`. Read CE's indexer for whether the thread count is read at each run, and set `threadsNeedRestart` to what you find. **Step 4: Run them to see them pass.**
- [ ] **Step 5: Commit**: `Admin app: indexing settings and detail levels, on the server`

### Task 15: About, and the API for this phase

**Files:**
- Create: `HC/admin/about/{AboutInfo.java,AboutService.java,PartRow.java,EnvironmentRow.java,CLAUDE.md}`, `HA/admin/{AdminAboutResource.java,AboutView.java}`
- Modify: `HA/admin/AdminSettingsResource.java` (`/settings/indexing`), `HA/admin/AdminLogsResource.java` (`/log/levels`), `openapi-admin.yaml`
- Test: `HCT/admin/about/AboutServiceTest.java`, `HAT/admin/{AdminAboutResourceTest.java,AdminSettingsResourceTest.java,AdminLogsResourceTest.java}`

**Interfaces:**
- Consumes: `HealdanSystemInfo`, `product.release`, `PublicAddress`, CE's plugin registry, the masking `EnvironmentDataServlet` uses (move it to a shared static in `healdan-core` if it's private), `LogLevels`, `IndexingSettingsService`.
- Produces: `GET /v1/admin/about` (`AboutInfo`: version, build or null, licence, basedOn, docs, publicAddress, database, java, memory, system, timeZone, parts, environment); `GET /v1/admin/about/report` (`text/plain`, as a download); `GET`, `PUT /settings/indexing`; `GET /log/levels`, `PUT`, `DELETE /log/levels/{logger}`.

- [ ] **Step 1: Write the failing tests**: About names LogicalDOC Community Edition in `basedOn`; `parts` lists `healdan-core` with the root version. **Review Focus 3:** with `HEALDAN_TEST_SECRET=hunter2` in the environment rows' source and a `…password…` system property, neither value is in `GET /about` or the report, and no `jdbc` password, `default.smtp.password` or `signin.*.clientSecret` appears in either. The log-level routes' `403`s, `422` for a level outside `LEVELS`, and `404` for a reset of a logger with no row.
- [ ] **Step 2: Run them to see them fail. Step 3: Implement.** `/about` and `/settings/indexing` are `SETTINGS`; `/log/levels` is `MONITORING`. **Step 4: Run them to see them pass.**
- [ ] **Step 5: Commit**: `Admin app: About and this phase's API`

### Task 16: The Indexing, About and Detail Levels screens, browser tests, docs, and PR D

**Files:**
- Create: `AD/views/{IndexingSettingsView.tsx,AboutView.tsx}`, `AD/monitoring/DetailLevels.tsx`, `AD/monitoring/AddPartDialog.tsx`, tests, `WEB/e2e/admin-about.spec.ts`
- Modify: `AD/views/ServerLogView.tsx` (a **Log** and a **Detail Levels** tab, the tab in the address, the count in its name), `AD/router.tsx`, `AD/addresses.ts` (`/admin/settings/{indexing,about}`), `AD/frame/LeftPane.tsx`, strings, `fakeApi.ts`
- Modify: `SITE/admin/system/{search-and-indexing/index.md,system-information.md}`, `SITE/admin/monitoring/server-log/index.md`, `SITE/admin/the-admin-app/index.md`, `SITE/developer/api.md`

- [ ] **Step 1: Write the failing tests**, to spec §7.8, §7.9, §7.13: Indexing on `SettingsPage`, with the from-now-on note linking to Search Index and a restart note only when `threadsNeedRestart`; About's two cards and three tabs, read-only, the build row absent when null, **Download as a Report** fetching the report; Detail Levels listing only changed parts, **Add a Part…** suggesting Healdan's packages, no level quieter than Error offered, Reset, the caution; axe.
- [ ] **Step 2: Run them to see them fail. Step 3: Implement. Step 4: Run them to see them pass.**
- [ ] **Step 5: Write `admin-about.spec.ts`**: About shows the version the Dashboard's server tile shows; set `com.logicaldoc.healdan.signin` to Debug, see the tab count 1, reset it; change the per-file time limit and put it back.
- [ ] **Step 6: Docs, smoke test and PR D:** `Admin app: Indexing, About and Detail Levels`.

---

# Phase 5: Checked Out, Signed In and Deleted Templates

### Task 17: Check-outs, sessions and deleted templates, on the server and in the API

**Files:**
- Create: `HC/admin/people/{AllCheckouts.java,CheckoutRow.java,CheckoutFilter.java,OpenSessions.java,SessionRow.java}`, `HC/admin/workspace/DeletedTemplates.java`, `HA/admin/{AdminCheckoutsResource.java,AdminSessionsResource.java}`
- Modify: `HA/admin/AdminTemplatesResource.java`, `openapi-admin.yaml`, `HC/admin/people/CLAUDE.md`, `HC/admin/workspace/CLAUDE.md`
- Test: `HCT/admin/people/{AllCheckoutsTest.java,OpenSessionsTest.java}`, `HCT/admin/workspace/DeletedTemplatesTest.java`, `HAT/admin/{AdminCheckoutsResourceTest.java,AdminSessionsResourceTest.java,AdminTemplatesResourceTest.java}`

**Interfaces:**
- Consumes: `PersonCheckouts` (its row and its device join; widen its query, don't copy it), CE's `SessionManager`, `ApiTokens`, `PersonSessions`, `TrashStore`, `TrashRestore.restore(item, targetFolderId, …)` as `StoreService.restore` calls it, `HealdanSettings.templatesStoreId`.
- Produces:

```java
@Service public class AllCheckouts { public Page<CheckoutRow> list(CheckoutFilter filter, String sort, int offset, int limit); }
public record CheckoutFilter(Long userId, Long matterId, Integer olderThanDays) {}
@Service public class OpenSessions {
	public Page<SessionRow> list(Long userId, String through /* browser | device | null */, int offset, int limit);
	public void signOut(String sessionKey, User actor);     // a device's: revokes its token; refuses the actor's own
}
@Service public class DeletedTemplates { public List<TrashItemRow> list(); public long restore(long trashItemId, User actor); }
```
- Routes: `GET /v1/admin/checkouts?user=&matter=&olderThan=&sort=&offset=&limit=`; `GET /sessions`, `DELETE /sessions/{key}`; `GET /templates/deleted`, `POST /templates/deleted/{id}/restore`. `SessionRow.key` is an opaque id the server maps to the session, never CE's session id itself.

- [x] **Step 1: Write the failing tests**
  - Check-outs: only checked-out documents, not ones locked without a check-out, and none in the Trash; each row's holder; the three filters; sort by since; paging.
  - Sessions: an open browser session and a device's both list, a closed one doesn't; `signOut` on a browser session closes it and that session's next API call is `401`; on a device's it revokes the token, and the device's next call is `401`; the actor's own is refused with `409 refused`, code `own-session`; a key that maps to nothing is `404`. `GET /sessions` never returns CE's session id.
  - Deleted templates: a template deleted through `DELETE /templates/{id}` lists with its folder count, who and when; `restore` puts it back in the Templates Store with its folders and their access; a name now taken follows `StoreService.restore`'s handling; an item past Removed Items Kept isn't listed (changed: listed until the nightly job destroys it, Decision 53); a Trash item that isn't a template is `404`.
  - `403`s for each route; check-outs and sessions are `MONITORING`, templates `MATTERS`. Each sign-out and restore is recorded.
- [x] **Step 2: Run them to see them fail. Step 3: Implement. Step 4: Run them to see them pass.**
- [x] **Step 5: Commit**: `Admin app: check-outs, sessions and deleted templates`

### Task 18: The three screens, browser tests, docs, and PR E

**Files:**
- Create: `AD/views/{CheckedOutView.tsx,SignedInView.tsx}`, `AD/monitoring/{checkoutColumns.tsx,sessionColumns.tsx,ReleaseDialog.tsx}`, `AD/templates/DeletedTemplates.tsx`, tests, `WEB/e2e/admin-checked-out.spec.ts`
- Modify: `AD/views/TemplatesView.tsx` (a **Templates** and a **Deleted** tab), `AD/people/CheckoutsPanel.tsx` (share `ReleaseDialog`), `AD/router.tsx`, `AD/addresses.ts` (`/admin/checked-out`, `/admin/signed-in`), `AD/frame/LeftPane.tsx`, strings (`admin.deleteTemplate.trash` and `admin.deleteFolder.templateTrash` no longer name the Classic Interface's Trash), `fakeApi.ts`
- Create: `SITE/admin/monitoring/{checked-out.md,signed-in.md}`
- Modify: `SITE/admin/system/reports/index.md`, `SITE/admin/workspace-templates/index.md`, `SITE/admin/the-admin-app/index.md`, `SITE/developer/api.md`

- [x] **Step 1: Write the failing tests**, to spec §7.10 to §7.12 and `03-the-rest.html`: Checked Out's columns, an age over 30 days marked, the person and matter filters as searches, Release on one row and on several asking first in the person page's words and calling `DELETE /v1/documents/{n}/checkout`; Signed In's columns, no button on the administrator's own row, Sign Out refreshing the list; the Deleted tab's Restore and its note; the lists use the app's column and sort components; axe.
- [x] **Step 2: Run them to see them fail. Step 3: Implement. Step 4: Run them to see them pass.**
- [x] **Step 5: Write `admin-checked-out.spec.ts`**: `webuser` checks a document out in the User app; `admin` sees it on Checked Out, releases it, and it's free in the User app; `admin` signs `webuser`'s browser session out from Signed In and that page lands on the sign-in page; `admin` deletes a template of the run's own and restores it from Deleted.
- [x] **Step 6: Docs and the local browser run** (CI's smoke test and PR E follow): `Admin app: Checked Out, Signed In and Deleted Templates`.

---

# Phase 6: The removals

### Task 19: The Docker tests leave REST

**Files:**
- Modify: `docker/smoke-test.sh`, `docker/tests/{test-api.sh,test-fulltext.sh,test-storage.sh,test-previews.sh,test-image.sh,test-move.sh}`, `docker/tests/CLAUDE.md`, `WEB/e2e/signin-page.spec.ts`
- Create: `docker/tests/lib/api-session.sh`

**Interfaces:**
- Produces, in `api-session.sh`, sourced by each script: `api_sign_in <base> <user> <password>` (a web session through Healdan's sign-in route, its cookie jar's path on stdout), `api_get`, `api_post_json`, `api_upload <jar> <folderId> <file>` (the doc # on stdout), `api_search <jar> <text>` (doc #s, one a line).

- [x] **Step 1: List every call:** `grep -rn 'services/rest' docker WEB/e2e` and write each one's replacement route from `healdan-api`'s `openapi.yaml` in the commit message's body. `docker/tests/move-fixture/make.sh` stays as it is (spec §9.2).
- [x] **Step 2: Replace them,** script by script. `test-storage.sh`'s download-ticket check is deleted (restored at the PR's review, its ticket written to `ld_ticket` through the db service). `test-api.sh`'s two checks that REST refuses a device token are deleted here and return in Task 20 as checks that REST is gone. Where a script made a folder or set its access through REST, it uses the admin API or `HealdanFixtures`' equivalent route.
- [x] **Step 3: Run each script** against a built image, one at a time (`docker/tests/CLAUDE.md` says how), and `grep -rn 'services/rest' docker WEB/e2e` finds only `move-fixture/make.sh`.
- [x] **Step 4: Commit**: `Docker tests: use Healdan's API, not LogicalDOC's REST`

### Task 20: WebDAV, CMIS and REST are gone, and the fixed settings

**Files:**
- Create: `HC/web/{RestRemover.java,GoneServicesFilter.java,FixedSettings.java}`
- Modify: `HC/HealdanStartup.java` (call `FixedSettings.apply()` in `prepare()`, before the workers), `HC/web/CLAUDE.md`
- Test: `HCT/web/{RestRemoverTest.java,GoneServicesFilterTest.java,FixedSettingsTest.java}`, `docker/tools`' `WarGoneServicesTest.java`, `docker/tests/test-api.sh`

**Interfaces:**
- Produces:

```java
@Component public class RestRemover implements BeanDefinitionRegistryPostProcessor, BeanClassLoaderAware {
	static final List<String> REST_TYPES = List.of("org.apache.cxf.jaxrs.JAXRSServerFactoryBean");   // as SoapRemover.SOAP_TYPES
}
@WebFilter(urlPatterns = "/*") public class GoneServicesFilter implements Filter {
	static final List<String> GONE = List.of("/webdav", "/service/cmis", "/services");   // a prefix, then end or '/'
	static boolean gone(String pathWithinContext);
}
public final class FixedSettings {
	static final Map<String, String> VALUES;   // default.anonymous.enabled=false, security.geolocation.enabled=false,
	                                           // default.history.events=all, webservice.enabled=false, webdav.enabled=false, cmis.enabled=false
	public static List<String> apply();        // the keys it changed; logs one info line when any
}
```

- [x] **Step 1: Write the failing tests**
  - `RestRemoverTest`: after the context starts, no bean of a `REST_TYPES` type exists but those of `ApiServlet`'s own bus, and `ApiServlet` still answers `/v1/server`. Check how `healdan-api` builds its server before writing the exclusion; if it uses no Spring bean of that type, there is none.
  - **Review Focus 5,** in `GoneServicesFilterTest`, each answering `404` signed in and signed out, with no `WWW-Authenticate` header: `/webdav`, `/webdav/`, `/webdav/x/y`, `/WebDAV/x`, `/webdav;x=1`, `/service/cmis/atom`, `/services`, `/services/rest/auth/login`, `/services/Auth?wsdl`, `/app/../webdav/x`, `//webdav/x`, `/%77ebdav/x`. Each passing through untouched: `/servicesX`, `/service/other`, `/webdavx`, `/api/v1/server`, `/api/signin/authentik/callback`, `/app/`, `/admin/`, `/signin/`, `/download-ticket`.
  - The filter runs before every other filter (its order in the image's rebuilt `web.xml`; read `docker/CLAUDE.md` for how filters are ordered there) so a signed-out request gets `404`, not `401`.
  - `FixedSettingsTest`: each key set otherwise is put right and named in the result; a second `apply()` changes nothing and logs nothing; an `?anonymous=` link reaches the sign-in page.
  - `WarGoneServicesTest`: the WAR's `web.xml`, as the image rebuilds it, maps `GoneServicesFilter` first.
  - `test-api.sh`: `/webdav/`, `/service/cmis/atom` and `/services/rest/auth/login` answer `404` with and without a session, and with a device token.
- [x] **Step 2: Run them to see them fail. Step 3: Implement.** `gone` normalises the path (decode once, drop `;` parameters, collapse `//`, resolve `..`, lower-case) before comparing. **Step 4: Run them to see them pass.**
- [x] **Step 5: Run the Docker tests,** one script at a time, and `docker/smoke-test.sh`.
- [x] **Step 6: Commit**: `WebDAV, CMIS and LogicalDOC's REST service are removed`

### Task 21: Phase 6's docs, and PR F

**Files:**
- Modify: `SITE/admin/system/webdav-cmis-and-web-services.md` (they're gone, since which version, and what to use), `SITE/install/known-limitations.md`, the Install manual's upgrade notes, `SITE/developer/{how-healdan-extends-logicaldoc.md,tests.md,api.md}`, the root `CLAUDE.md` (REST and notes; the hosts check's note on SOAP, CMIS and WebDAV namespaces stays), `healdan-core/CLAUDE.md`, `docker/CLAUDE.md`, `docs/reference/logicaldoc-ce-capability-map.md`
- Modify: `AD/strings/en-US.ts`: any string left that sends an administrator to the Classic Interface for something Stage 2 covers (`grep -n 'Classic Interface' AD/strings/en-US.ts`; Background Jobs' and the Classic Interface entry's own stay)

- [x] **Step 1: Write the docs.** The upgrade note leads with what stops working: WebDAV drives, CMIS clients, scripts against `/services/rest`, anonymous links, and notes on documents (Healdan-Project/healdan#345).
- [x] **Step 2: Run the site's checks** (`site/CLAUDE.md`) and `python3 .github/scripts/check-logicaldoc-doc-links.py`.
- [x] **Step 3: PR F:** `Remove WebDAV, CMIS and LogicalDOC's REST service` (Healdan-Project/healdan#379).

---

### Task 22: The records

**Files:**
- Modify: `docs/ROADMAP.md` (the Admin app row: Stage 2 built, with each pull request), the spec's and this plan's Status lines, `docs/reference/upstream-edits.md` only if a task had to edit an upstream file

- [x] **Step 1: Update them** as each phase merges, and after the last, tick Healdan-Project/healdan#343's list and say on the issue that the owner's walkthrough (spec §14.2) is what remains.
- [ ] **Step 2: PR G:** `Admin app Stage 2: the records`.

## Carried From Phase 1's Reviews

Findings the reviews judged safe to merge without, to settle where named. None is a known fault in what a person sees today, but for the last. Phase 2 settled those listed for its start: one transaction helper (`util.Transactions`), `CopyButton`, `useEditParts`, Enter saving a `<form>` on a provider's page and every Settings page, Turn On and Turn Off changing `enabled` alone, the alert's link to Email, and the `Settings` tag.

**In a small follow-up to Sign-In:**

- No test pins a temporary password out of the logs and records on the two unlink routes (the code is right).
- `unlink-all` has no tenant check (Healdan runs one tenant).
- A group map row missing `value` answers `409`, one missing `groupId` `400`.
- No index serves the Audit Trail's provider filter, so past 100,000 administration rows a provider's Activity can page short. A later migration on `(hd_targetkind, hd_targetname)`.
- Alert recipients show as usernames, and a provider's Activity has no **Open in the Audit Trail**: each needs a contract change.
- Toasts name a provider two ways; the page shown when a new provider's id was taken since has no heading or Try Again; a mid-paragraph line break and an unclear "their page" in `site/content/install/sign-in/_index.md`.

**For the owner's list of server warnings:** every unlink logs LogicalDOC's warning "password already marked as expired" (`SignInAdmin.unlinkNow`). It predates this work, and two new routes now produce it.

## Carried From Phase 2's Reviews

Findings Phase 2's reviews judged safe to merge without; the whole-branch review's Important and listed Minor findings were fixed before its pull request.

**Task 5 (the settings frame):**

- If the file's write and the put-back of Healdan's rows both fail, the new values stay unrecorded (logged).
- `SettingsSave` joins a caller's transaction; no route opens one, but consider asserting none.
- Firm's Default Class skips `StorableText.holds` when there are no Class options.
- No test shows that a save after a Classic-tab change records the Classic value as "before".
- `changed(...)` is repeated in the services.

**Task 6 (Passwords and Sessions, and Email, on the server):**

- Scrubbing a secret out of a mail server's answer garbles the answer when the secret is very short.
- A stored secret can't be cleared, and switching the kind keeps the other kind's (documented).
- `ApiTokens.capLifetime` runs outside the save's lock.
- No ceiling on the idle minutes or the re-check minutes beyond the `int`'s.
- Tests to add: a generated temporary password through `checkPasswordCompliance`, the client secret's scrub, a kind switch.
- `AccessSettings`' javadoc says origins are `https` only.

**Task 7 (the settings API):**

- `FirmSettingsChange.required` is stricter than the route.
- Jackson coerces `"30"` and `1.9` into numbers on every route.
- `ProviderClient.forget` runs on an unchanged `enabled`.
- `run`, `required` and `refuse` are repeated across the admin resources.
- No route test for Microsoft 365 with text left out.

**Task 8 (the first four pages):**

- Raise… shows a stale "now" after a `422`.
- `edits.ts`' `clear()` also resets `standing`.
- The last test email's answer stays after later edits.
- No tests for Enter in the Raise… dialog or in the origins' text box.
- A label's length is counted in UTF-16 units on the server and in code points on the page.
- The Admin app shows a new matter word only after a reload.

**The final review's re-review:**

- A hand-edited stored value holding an unresolved `${X}`, a `\uXXXX` escape or a raw `_b64_` in Email's host, username or client ID (or the tenant, which SMTP sends back as stored) blocks Email saves until it's retyped.
- A given-up test email's worker has no cap per press: a single "still waiting" guard would do.

**For later tasks:**

- Task 14 (Detail Levels): LogicalDOC's `EMailSender` at Debug prints the SMTP conversation, its sign-in step included, to standard output (`mail.debug.auth`). Keep that logger off Debug, or warn before it's set there.
- Task 15 (About): mask `default.smtp.password` and the client secret in the report and in Environment.

## Carried From Phase 3's Reviews

Findings Phase 3's reviews judged safe to merge without; the whole-branch review's Important findings and the listed Minor ones were fixed before its pull request.

- An edit's and a check-in's offered-word checks run outside the lists' lock (`DocumentManager.update` and `beforeCheckin` open no transaction, so `ListWords.share()` holds nothing there): a removal in the milliseconds between the check and the store leaves a held word no list offers. Repeat the checks in the store's edit branch under the lock, once it's confirmed CE's `update` has written nothing before its store.
- The Properties page's reads (`WordRows.documentsByWord`, `heldWords`, `heldPairs`, `documentsByPair`, `valuesHeld`) and `CustomProperties.nameTaken` scan `ld_document_ext`, `ld_folder_ext` and `ld_version_ext` by name with no index: about six scans plus two per List on each read and each Move Up. Fold `held` into the count statements; keep retired property names in `hd_setting`; consider an index with the next migration.
- `ListWords.classOffered` and `offered` don't filter by attribute set (one tenant).
- A rename's bulk update can meet row locks of writers outside the shared lock (CE's JDBC updates, the Trash's tree deletes) and then fails whole at `lock_timeout`, answered `500` rather than `busy`.
- `AdminPropertiesResource.change`: a failed page read after a committed change answers an error for a change that happened.
- Classic only (retiring): `promoteVersion` of a version whose Class was since removed is refused; LogicalDOC's own option and template editors bypass `InUse` and the template's lock; Classic's Healdan Settings save commits the two label settings before the template's label can be refused.
- `PropertyInput.followRenames` with the Class sent as JSON null; `PUT subclasses/order` with an unknown Class and no names answers `422` before `404`; an empty `name` on `PUT custom` is untested.
- A filing waiting on the lock can store a value for a just-removed custom property (never shown; the name is never reused). A removed property leaves empty value rows; versions keep their values.
- The internal name's slug drops ß, æ, ø, ł and đ (it falls back to a numbered name).
- The interrupt of an abandoned test email can, rarely, break a pooled connection in LogicalDOC's save after the send (the pool evicts it).
- Tidy-ups: name checks repeated between `CustomProperties` and `ClassOptions`; `BuiltInProperty.SOURCE_*` name unused keys; `SignInView` keeps its own ordering code beside `useOrdering`; `StoredProfile.storedText` forwards to a private method; test gaps (`choices()` in the built-in loop, Subclass options in the snapshot, `valueHeld` for Date, Yes or No and Person, `checkChoices` on check-in, the rollback of an edit, an API round trip per kind, `held` for a Subclass held only by a rule or a template's folder, an order refusal on the screen).
- `admin-a11y.spec.ts`'s Search Index test needs a live document left by earlier smoke steps (it predates this phase).
- Not checked in a browser: dragging a row across a long list.
- A removed property's internal name stays taken through its `hd_admin_event` record (`CustomProperties.nameTaken` finds it there), so the lookup must move, to a list of retired names in `hd_setting`, before those records ever get a retention rule.
- The review commit 282e9e0ac made three fixes with no test of their own: a search folder rule's Subclass is held with its Class (`heldPair`); the checks run before the lock is taken (`checkFirst`); and the page skips a property removed while it was being read.
- A rename marks its holders `TO_INDEX`, so CE's Indexer reads every holder's file again. The final review proposed `TO_INDEX_METADATA`, but CE indexes such a document by its properties alone and writes its entry anew without the file's text (`StandardSearchEngine.addHit` replaces the whole entry), so the documents would leave every search by their words (`ClassOptionsTest#testARenameKeepsTheFilesTextInTheIndex`). To keep the text without reading the file again, a Healdan worker could leave the holders `INDEXED`, queue them, and add each to the index again from the text the index already holds: Solr stores each entry's text (`logicaldoc-core`'s `index/logicaldoc/conf/schema.xml`, `content` `stored="true"`), `SearchEngine.getHit(id).getContent()` returns it, and `DocumentManager.index(id, text, null)` with text skips the parse, as CE does for an alias (`DocumentManager.index`) and Healdan's `DocumentIndexing` already does. No upstream edit; it needs a queue table and `ReindexWorker`'s guards against a check-in racing it, so it's a follow-up of its own, milestone-sized.

## Carried From Phase 4's Reviews

Findings Phase 4's reviews judged safe to merge without; the whole-branch review's Important findings and the listed Minor ones were fixed before its pull request.

- About's report could default to an allow-list of names (`TZ`, `LANG`, `DB_HOST`, `DB_PORT`, `DB_NAME`, `LOGICALDOC_*`, `HEALDAN_*`, `CATALINA_*`, `java.*`, `os.*`, `user.timezone`, `file.encoding`, `catalina.*`, `healdan.*`), other names listed without their values, since the report is what gets emailed to support.
- The mask misses far-fetched forms: `password: p`, `password= p`, the tail after an escaped quote, numeric JSON values, `-p secret`, `PGP PRIVATE KEY BLOCK`, a secret under 6 characters under an unrelated name. `jmxremote.authenticate=false` shows masked; a `pass`-named variable's long value is cut wherever it repeats.
- Storage backends' S3 secrets aren't among the secrets About masks by value (they have no route into About today; a hook from `healdan-storage` would make it certain).
- `SecretLoggers` is a survey: CXF and Spring Security weren't fully audited, and its test runs on the test log configuration, trying only each part's immediate parent.
- A level can still make the log hold search terms and document text (stated on the page and in the manual).
- A report download isn't recorded in the Audit Trail (nor is a log download).
- The table CSS is repeated between `About.module.css` and `DetailLevels.module.css`; `adminApi` is copied into four e2e specs.
- `admin-a11y.spec.ts`'s Search Index test needs a live document left by earlier smoke steps.
- `Tabs`' `fill` makes the Detail Levels table scroll in a box of its own (untested).
- A level's record keeps the part's effective level before the change, not the one set on it explicitly.
- The mask's 80-character cap on an assignment's name fails open for a very long one.
- The manual's Add a Part example names `org.apache.solr`, where the page suggests `com.logicaldoc.healdan`.
- Two loggers were declined for `SecretLoggers`: `org.hibernate.orm.cache` (values at Trace only, the class name only)
  and `EventEndpoint` (counter ids); `EntityPrinter` logs through `org.hibernate.orm.core`, held at Info.
- A document indexed, then excluded by name, then given a new version may keep its old index entry (unverified).
- From #375's review: a direct link to Detail Levels reads the log once before it pauses; the storage-secrets hook and
  the unreadable-log-file fallback have no test; the override file's reflection depends on CE's private field name (a
  test covers it). #372's review's two (a removed property's name kept taken through `hd_admin_event`, and three fixes
  with no test) are under Phase 3's above.

## Carried From Phase 5's Reviews

Findings Phase 5's reviews judged safe to merge without; the reviews' Important findings and the listed Minor ones
were fixed before its pull request.

- The Signed In and Checked Out routes repeat their `sort` and `through` names in their `400` messages.
- Signed In shows the person's name as it was when the session began (CE's session keeps its user).
- A Release from a row read before another release frees whatever hold the document has by then, as a person's page
  always has.
- `DeletedTemplates.restore`'s backstop compares the restored folder's name with the Trash item's: the Trash records
  the folder's `ld_name` as it is (`TrashRecorder`), never cut or cleaned, so the check stands; it fails only if a
  folder in the Trash were renamed.
- Not checked on a stack: an Office add-in's or the LibreOffice extension's device session (only a token made through
  the API), and the on-screen stale-key and age checks in WebKit (Chromium only).
- For the owner's server-warnings list: `UploadServlet`'s "Empty SID, cannot identify the upload folder to clear" at
  each restart, as Tomcat ends HTTP sessions that hold no LogicalDOC session.
- LogicalDOC's own folder restore (the Classic Interface's Trash) marks the members before it writes the folder rows,
  so it can deadlock with the nightly job's folder step: PostgreSQL detects it and aborts one side, and nothing is lost
  (the job's item waits for the next night; the restore rolls back whole).
- From #378's code review (2026-12-10), whose nine findings were all fixed in the PR (Decision 57): no test covers the
  new locks (a shortcut's in `claimAlong`, a folder's aliases before `keptBecause`, a document's row before its member
  in `claimMember`), the Deleted tab's folder count without an alias, the 30-day mark between 30 and 31 days, or
  Release's wait for who's releasing.

## Carried From Phase 6's Reviews

Findings Phase 6's reviews judged safe to merge without; the reviews' Important findings and the listed Minor ones
were fixed before its pull request.

- **For the owner: LogicalDOC's API keys outlive REST.** An `ld-` key posted to `/j_spring_security_check`
  (`j_secretkey` or `key`) opens a web session the API takes. Nothing of Healdan's uses a key, a key never expires
  and survives a password change, and non-admins can no longer reach the screen that deletes theirs. Provider
  accounts' keys are refused already (`HealdanThrottle.refuseProviderKey`). A follow-up could refuse every key the
  same way, or delete them at start.
- The API's thumbnail route serves only a thumbnail that exists, and the worker makes them for Office files only, so
  a fresh PDF or picture likely shows a placeholder in the User app until LogicalDOC's `/thumbnail` servlet is asked.
- The image no longer proves LogicalDOC's own save path refuses a filing-rule break (REST was the way in); Java tests
  cover the listener.
- `ChannelHarness`, `ChannelFilingTest`, `ChannelTreePermissionsTest`, `ProviderApiKeysTest` and `LogicalDocRoutesTest`
  prove rules on channels production no longer has, and need `webservice.enabled=true`; a test run killed between
  `apply()` and the restore leaves `webservice.enabled=false` in `target/test-classes` until `mvn clean`. Retire the
  REST- and SOAP-only assertions so the test config can match production.
- An administrator can switch anonymous sign-in back on in the Classic Interface until the next restart. (A tenant's
  `anonymous.enabled` set only in `context-override.properties` was neither changed nor warned about; #379's code
  review settled it for a tenant in the database and the bare key, Decision 64.)
- `ld_webservicecall` rows from before the removal never age out, as LogicalDOC cleans them only when a call is
  recorded.
- Test passwords appear on `jq` and `curl` command lines in `api-session.sh` (test credentials, as before).
- For the owner's server-warnings list: `WARN UploadServlet -- Empty SID, cannot identify the upload folder to clear`,
  about ten a run, from LogicalDOC's session-destroy listener.
- Not covered by any test: Tomcat taking the `web.xml` entry and the `@WebFilter` as one filter is proven only by
  `test-api.sh`'s signed-out `404`s.

## Decision Log

Entries are added as the build meets a choice the plan didn't make.

1. **Phase 1, 2026-12-08.** `check`, `create`, `provider` and `save` take a `RedirectBase` built from the request, so Check agrees with the Classic tab where no public address is set.
2. **Phase 1, 2026-12-08.** A save that changes the issuer, client ID or secret clears the last Check, in `SignInProviders.save`, so a Classic-tab save clears it too.
3. **Phase 1, 2026-12-08.** `ProviderDraft` carries `preset`, since a new provider is stored only by its first save.
4. **Task 2, 2026-12-08.** Task 2 gained `GET /v1/admin/audit?provider=<id>` for the Activity tab.
5. **Phase 1, 2026-12-08.** A provider's page is `/admin/sign-in/provider?id=<id>`, so an id such as `login` is never a path segment.
6. **Phase 1, 2026-12-08.** The provider's answer carries `httpAllowed`, so the page refuses an `http://` issuer before Save everywhere but the sign-in overlay.
7. **Phase 1, 2026-12-08.** The local runs were the touched test classes and the browser specs for Sign-In, people, access and accessibility; the whole Java suites and the smoke test are left to CI on the pull request.
8. **Phase 1, 2026-12-08, the pull request's review.** A provider's Save says its intent: a new provider's first save sends `adding`, and only it adds, so a page left open can't change a provider added since under its id, or add again one removed (`404`). Check keeps its outcome only if the issuer, client ID and sealed secret it checked are still stored. An unlink's record carries the person's user id as its target's id, which the person filter matches. `SignInAdmin` says which accounts it unlinked and from which provider (`unlinkAccount`, `Unlinked.accounts`), so neither unlink route guesses. `SignInProviders.save` refuses a linked change with a `LinkedChange`, after every value's own rule, as on the Sign-In tab. Linked People pages and filters in SQL. The app shows a `provider-linked` or `not-linked` refusal's own sentence, and a refused id on a first save as Add Provider says it.
9. **Phase 2, 2026-12-08.** Refuse a Password Used Before is a switch over LogicalDOC's history count: off writes 0, on keeps a stored count above 0 and turns 0 into 3, LogicalDOC's shipped value. The Must Include switches work the same way over their counts.
10. **Phase 2, 2026-12-08.** A `422`'s sentences are the server's, shown beside each field on a Settings page and in Raise…, as the Classic tab shows them; every other form keeps the catalogue's words. A field the page draws no place for has its sentence said above Save.
11. **Phase 2, 2026-12-08.** A file that can't be written is `500 settings-not-saved`, the server's fault, not a `409`: nothing is changed, and the same Save works once the file can be.
12. **Phase 2, 2026-12-08.** Send Test Email while outgoing email isn't set up is `409 email-not-set-up` (`EmailNotSetUp`), apart from a plain refusal; a mail server that refuses the email is an answer, `sent` false, not a problem; one that doesn't answer within 30 seconds is too (the final review).
13. **Phase 2, 2026-12-08.** `SettingsSave.save` asks the page's changes through a `Supplier`, under its lock, against what's stored then, and takes an optional `Step` (Firm's `setMode` and matter attribute) inside the rows' transaction, for a page with no `context.properties` keys.
14. **Phase 2, 2026-12-08.** The rules the Classic save and the pages share moved from `HealdanSettingsServiceImpl` into `setting.SettingRules`, with their words, so the two can't disagree.
15. **Phase 2, 2026-12-08.** Turn On and Turn Off are `POST /sign-in/providers/{id}/enabled`, changing `enabled` alone. The final review's ruling: Turn Off always works, writing that setting alone (`SignInProviders.turnOff`); Turn On checks every stored value, as Save does.
16. **Phase 2, 2026-12-08.** Raise… is one dialog, the new number and a Raise button, with no second question: the number can only go up, and the dialog says so.
17. **Phase 2, 2026-12-08.** The ZIP's size is bytes on the server and MB on the page (`SettingNumber`'s `scale`), and a stored size that isn't a whole MB stays as stored until it's typed.
18. **Phase 2, 2026-12-08.** The Backends list's storage settings are named **Storage Settings**, as axe's `landmark-unique` refuses a region named **Settings** beside the left pane's group.
19. **Phase 2, 2026-12-08.** Check a Provider Sign-In Again Every takes 1 or more, as the spec says, though the smoke stack stores 0; a run of `admin-settings.spec.ts` leaves it at 1.
20. **Phase 2, 2026-12-08.** Text the pages write to `context.properties` is refused where the file would give it back as something else (`SettingRules.fileText`), and a failed read-back writes the file again from memory (the final review).
21. **Phase 2, 2026-12-08.** The local runs were the touched test classes and the browser specs for Settings, Sign-In, access, people, storage and accessibility on a local stack; the whole Java suites and the smoke test are left to CI on the pull request. The final review's fixes ran the touched classes and the web checks only.
22. **Phase 3, 2026-12-09.** #371's review left three behaviours untested: Phase 3's first commit tests them (only changed keys written, the override's refusal, one test email at a time), and a test email given up on now has its sending thread interrupted, which ends one blocked on a mail server that never answers.
23. **Phase 3, 2026-12-09.** A Subclass's name is unique among every Class's Subclasses, compared without case, as LogicalDOC's options are unique by value in an attribute (`AK_EXTOPTION`), whatever their Class; the spec's §7.7 has a dated correction.
24. **Phase 3, 2026-12-09.** The lists share one advisory lock (`ListWords.LOCK_KEY`). A change tries for it alone (`pg_try_advisory_xact_lock`) for 3 seconds, then `Busy` (`409 busy`), and never waits in PostgreSQL's queue, where it would hold every filing behind it; a write of a word takes it shared, polling for up to 30 seconds, then `ListsChanging` (`409 refused`). A filing that waited follows a rename in memory (`ListWords.renamed`).
25. **Phase 3, 2026-12-09.** A word no list offers is refused where a store brings it (`NotOffered`, `422 not-an-option`), unless it's the stored one, the inherited one, or one something in the firm still holds, so a template copied into a matter, a copy and a restore keep their words.
26. **Phase 3, 2026-12-09.** The services' refusals are typed (`NotFound`, `NameTaken`, `InUse`, `IsDefault`, `BuiltIn`, `Busy`), each answered by its own code. A Class, a Subclass or a property is named in the query (`class`, `subclass`, `name`), never the path; an empty one is `404`; the Subclass routes are at `/properties/subclasses`. A List's choices are edited as `ChoiceEdit`s (`from`, `to`), and `CustomProperties.choices(name)` lists them with their counts.
27. **Phase 3, 2026-12-09.** Each row of the page carries `held` (anything holds the word or a value, the Trash's included), so the page offers Remove only where nothing does.
28. **Phase 3, 2026-12-09.** A Class's rename and removal and a property's change run under `SettingsSave.alone`, so a Firm save waits for them and then checks its Default Class against the list again; every Healdan writer of the profile's template takes its row first (`ProfileTemplateLock`, tried for 3 seconds, never waited for). A property change that finds the row held says a save of the settings holds it (`Busy.SAVING`), not that people are filing, and the Admin app shows `busy`'s own sentence (the final review). A label save evicts the template from its own session before it reads it, so a property added in between is kept (the final review).
29. **Phase 3, 2026-12-09.** A rename marks its holders `TO_INDEX`, as `Propagation` does, so the Indexer reads each holder's file again. The final review asked for `TO_INDEX_METADATA`; it's kept as it is, as that would drop the documents' text from the index. Re-adding each holder from the text its entry already stores, by a worker of Healdan's own, is carried as a follow-up (see Carried From Phase 3's Reviews).
30. **Phase 3, 2026-12-09.** The User app's read view of a document's properties shows each custom property with a value, after the built-in ones, in the profile's order (spec §7.7, the final review); there's no read view of a folder's properties in the User app.
31. **Phase 3, 2026-12-09.** `admin-properties.spec.ts` stands in for two steps of spec §14.1: "delete the document for good" is taking its words off, deleting it and removing it from the Trash (only the nightly job destroys), and "a search by Class and Subclass" is a search folder made through the admin API (the User app's search has no Subclass filter). Its `afterAll` finds what a failure left after the server's write (the Class counted from Add, the property by its label, every document in the run's folder).
32. **Phase 3, 2026-12-09.** The local runs were the touched test classes, the Java packages the phase's checks reach (rules, Trash, email, profile, search folders, seeds, properties, settings, workspace, matters) and the browser specs for Properties, accessibility, filing and columns on a local stack; the whole Java suites and the smoke test are left to CI on the pull request.
33. **Phase 4, 2026-12-09.** Indexing's text limit is in characters (`maxTextCharacters`), not megabytes as the mockup drew it, as LogicalDOC cuts the text with `substring`; 0 is all of it.
34. **Phase 4, 2026-12-09.** Files Read at Once stays 1 to 8, as the reindex reads that many, and the page and the manual say LogicalDOC's Indexer reads 5 at once at most whatever the number, its pool's size being fixed when it's made. No field needs a restart (`threadsNeedRestart` is always false). A stored number outside 1 to 8, which LogicalDOC's own screen can write, is read as stored and said beside the field with what a save takes, as a stored time limit of 0 is (the final review).
35. **Phase 4, 2026-12-09.** `LogLevels.reset` returns whether the part had a level, so `DELETE` answers `404` for one with none; a `DELETE` of a name that can't be a logger's is `404` too, while a `PUT` of one is `422`.
36. **Phase 4, 2026-12-09.** Detail Levels' changes are recorded in the Monitoring area (`log-level.changed`, `log-level.reset`), beside the Server Log, not in Settings.
37. **Phase 4, 2026-12-09.** `SecretLoggers` is a survey of the parts that would write a credential at Debug or Trace, held at the level they allow, with a package above them settable while they keep their shipped level; widened at Task 14's review and the final review (HttpClient's cookies, Hibernate's core, the AWS SDK's signers), each library logger's name read from the shipped jar. It covers credentials, not content. Debug and Trace on a name with no dot (`org`, `com`) are refused (`422`, `logger`), as covering too much of the server (the final review's ruling).
38. **Phase 4, 2026-12-09.** A listener on the logging context puts the levels back on any configuration that replaces the live one, from memory; it and each change touch only the context's own configuration, so a change racing a reload can't recurse. A failure after a change's rows committed is a warn line, and the bean takes its listener off as it ends (the final review).
39. **Phase 4, 2026-12-09.** The Detail Levels routes are `AdminLogLevelsResource`, a root of their own at `/v1/admin/log/levels`, as `levels/{logger}` under `/v1/admin/logs` would meet a log named `levels`.
40. **Phase 4, 2026-12-09.** About's masking is a new `EnvironmentMask` in `healdan-core`, as the Classic tab's `HealdanSecrets` is in `logicaldoc-webapp`: a deny-list by name, wider than the Classic tab's, plus every secret the server holds masked by its value wherever it stands. An allow-list is carried (see Carried From Phase 4's Reviews).
41. **Phase 4, 2026-12-09.** Indexing's `PUT` needs every member, the patterns too (`422 required`), as blank patterns mean every file.
42. **Phase 4, 2026-12-09.** About's build is the image's `HEALDAN_REVISION`, which the `Dockerfile` sets from its `REVISION` build argument, the commit CI passes; a local build's `unknown` shows no row.
43. **Phase 4, 2026-12-09.** LogicalDOC's own Indexer checks only the include and exclude patterns, so it sets a file the excludes name to Skip at its next run, with no entry, though LogicalDOC's save marks it to be indexed by its properties; a reindex leaves a Skip alone. Only a reindex or Try Again that reaches such a file first, or a reindex of one indexed before its name was excluded, indexes it by its properties alone (`ExcludedFilesTest`). The page, the contract, the manual and the spec's §7.8 correction say so (the final review, correcting Task 14's ruling).
44. **Phase 4, 2026-12-09.** About's licence label is **License**, as the app's labels are US English; the manual quotes it so.
45. **Phase 4, 2026-12-09.** Detail Levels has no row for the rest of the server: the API sets no root level, and the tab says the other parts keep their levels.
46. **Phase 4, 2026-12-09.** Indexing's and About's manual stay in the Admin Guide's `system/` pages (Search and Indexing, System Information), which `settings/_index.md` links to, not new `settings/` pages.
47. **Phase 5, 2026-12-10.** A session is named by an opaque key, an HMAC-SHA256 of LogicalDOC's session id under a key made at each start and never stored: no table, nothing to clean up, and a key from before a restart is `404`.
48. **Phase 5, 2026-12-10.** "The administrator's own session", which has no Sign Out, is the session they're using now (`409 own-session`); another session of their account is signed out like anyone's.
49. **Phase 5, 2026-12-10.** Checked Out and Signed In both take `sort` and `order`, as the Users list does, a missing value last whichever the order (the final fix wave, for sessions).
50. **Phase 5, 2026-12-10.** A deleted template is a `DeletedTemplate` record (its state, `removedAt` and `destroyAfter`), not a `TrashItemRow`, as the tab says until when it's kept.
51. **Phase 5, 2026-12-10.** A Sign Out is recorded with `recordAfter`, as ending a session and revoking a token aren't one transaction; a template's restore is recorded inside its transaction.
52. **Phase 5, 2026-12-10.** Checked Out reads every check-out of the reader's tenant, a few statements each, then filters, sorts and pages in Java, as the Users list does; a SQL page is the change if a firm holds thousands.
53. **Phase 5, 2026-12-10.** A removed template is listed, and restorable, until the nightly job destroys it, as a removed Store is (`StoreService.deleted`), rather than cut at Removed Items Kept while the job runs a night later; a restore racing the job goes through the same `TrashRestore` a Store's does (the final fix wave's item 10).
54. **Phase 5, 2026-12-10.** Release tries every chosen check-out, keeps only the refused ones in its question with each reason, and says a `404` as no longer checked out rather than a refusal; a document checked in meanwhile counts as released, as the route answers `200`.
55. **Phase 5, 2026-12-10.** Signed In is at `/admin/signed-in` and asks before Sign Out; the browser spec signs out only a session of its own, found by the key its sign-in adds.
56. **Phase 5, 2026-12-10.** A restore and the nightly job take turns on an item's folders: the job's folder step locks the rows (`for update`, the item's own folder first, then by id, only those still removed) before it reads them, and `TrashRestore.restore` and `DeletedTemplates.restore` lock the top row first, so a restore that commits first leaves the item whole for that night (the job skips it), and one that waits finds what the job left: the item destroyed (`NOT_IN_TRASH`, or `404` for a template, whose own folder the job always destroys), or, where the job keeps the item's own folder (a Store, a matter's own folder, one a folder takes its security from), that folder still removed, which the restore brings back without what the job destroyed. Before, a restore that committed between the job's read and its delete was destroyed anyway, which Decision 53 had made reachable for a template's own folder (the re-review of the fix wave).
57. **Phase 5, 2026-12-10.** #378's code review, fixed in the PR: the nightly job locks a shortcut's row before it claims it (`claimAlong`) and a folder's aliases, live or not, before it judges the folder, so it never destroys one that a restore of another item has brought back (the alias item carried above is so closed), and a document's row before its member (`claimMember`), the order `TrashRestore` takes them, so a restore of a document and the job wait for each other rather than deadlock. Decision 56's "leaves the item whole" holds for its folders only: a document the job destroyed earlier in the run stays destroyed, as the manual already said, and the notes now say so too. Checked Out reads the checked-out documents with Healdan's own query, as CE's `findByLockUserAndStatus` answers none when its read fails. The Deleted tab counts a template's folders and search folders without aliases, as the Templates tab does, not `hd_folders`. A check-out is marked once older than 30 days of 24 hours, as Older Than counts; Release asks who's releasing before it releases one's own held on a computer; `admin-checked-out.spec.ts` no longer compares webuser's other sessions, one of which may time out meanwhile.
58. **Phase 6, 2026-12-10.** `GoneServicesFilter` can't be put first by its annotation, so `docker/tools`' `GoneServicesWebXml` writes it first in the image's `web.xml` at build; outside the image it runs after Spring Security, which answers a signed-out request to WebDAV, CMIS or REST `401`.
59. **Phase 6, 2026-12-10.** `FixedSettings` also turns off every other tenant's `anonymous.enabled`, warns on a key `context-override.properties` sets otherwise, stops the start on a failed write, and runs only at a real start; the three real-start tests restore the shared test config (`ConfigSnapshot`).
60. **Phase 6, 2026-12-10.** `RestRemovedTest` lives in `healdan-api`, beside the `ApiServlet` it checks; `ClassicAddresses` moved the three services from `OPEN` to `ALREADY_REFUSED`.
61. **Phase 6, 2026-12-10.** LogicalDOC's `/services` servlet, CXF's bus and the service classes stay in the WAR, serving nothing: removing them needs an upstream edit.
62. **Phase 6, 2026-12-10.** The Docker tests read some values from the database (document ids, the Default workspace's id, an email's Subject), and use the admin routes for the reindex and the matter move; a PNG's thumbnail comes from LogicalDOC's `/thumbnail` servlet.
63. **Phase 6, 2026-12-10.** Notes: spec §9.4 says no route reads or writes them; in fact administrators still have the Classic Interface's Notes tab, and the manuals say so.
64. **Phase 6, 2026-12-10.** #379's code review, fixed in the PR: `FixedSettings` also turns off the bare `anonymous.enabled`, which CE reads for a tenant with no key of its own, and looks for a database tenant's key and the bare one in `context-override.properties` too, which `stringPropertyNames()` doesn't see, so one set otherwise there is a warning naming it (Decision 59 so widened; `FixedSettingsTest` covers it and a failed write stopping the start). `test-storage.sh`'s shared-link check is back, its ticket written to `ld_ticket` through the db service, as no route of Healdan's makes one now (Task 19's Step 2 says so). `test-api.sh`'s anonymous-link check is a regression guard only, as the smoke stack never turns anonymous sign-in on. `GoneServicesFilter.printable` replaces C1 controls and U+2028 and U+2029 too.
