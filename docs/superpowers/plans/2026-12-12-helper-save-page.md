# The Helper's Save Window as a Server Page: Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** With a hidden setting on, the Healdan Helper's Save to Healdan opens a server page in a WebView in place of its native window, on macOS, for a trial.

**Architecture:** A fourth web app, `apps/helper`, served at `/helper/` only to a session the helper handed over. The helper trades its device token for a one-time code, the WebView redeems it for a cookie session that may do only what the token may, and the page tells the helper the answer over the WebView's message bridge. Shared parts (the properties form, the place queries, the left pane's sections) move from the User app into `@healdan/shell` first.

**Tech Stack:** Java 25, CXF JAX-RS and servlets (`healdan-core`, `healdan-api`, `healdan-web`); React 19, TypeScript, Vite, Vitest, Playwright (`healdan-web/web`); .NET 10, Avalonia 12.1.4, `Avalonia.Controls.WebView` 12.1.2 (`clients/helper`).

**Spec:** `docs/superpowers/specs/2026-12-12-helper-save-page-design.md`. Read it with this plan; section numbers below (§) are the spec's.

## Global Constraints

- Four pull requests to `master`, in this order: PR 1 = Tasks 1 to 3, PR 2 = Tasks 4 to 6, PR 3 = Tasks 7 to 10, PR 4 = Tasks 11 and 12. Merge commits only. Each is inert until the helper's setting is on.
- Every new source file opens with the SPDX lines (`SPDX-FileCopyrightText: 2026 The Healdan Project`, `SPDX-License-Identifier: LGPL-3.0-only`) in its own comment syntax.
- No upstream (`logicaldoc-*`) file is edited. No Flyway script: handover codes are kept in memory.
- Fixtures, tests, docs and sketches use invented data only: "Smoke Client", "1.1 – Smoke Matter", "Jane Smith". Never names from a real server.
- Web: React Aria only through `@healdan/ui`; no `dangerouslySetInnerHTML`; a shared part's CSS classes carry its name; one app never imports another's code.
- Servlets answer with `setStatus`, never `sendError`. Every refusal and page is `no-store`.
- The page must never be given the helper's device token. The helper acts only on messages from a page under `<server>/helper/`.
- A string the native Save window already has keeps its wording: "Choose a folder to file the document in.", "LibreOffice didn't say which formats it can save in.", "New Document Properties", "Save to Local Computer…", "Save to Healdan", "Save as New Document".
- Docs change in the same pull request as the code they describe (the pages are named in each PR's last task).
- Test prerequisites: `docker/tests/test-db.sh start`; `~/logicaldoc-dev.properties` exists; after changing `healdan-core`, `mvn -pl healdan-core -DskipTests install` before `healdan-api`'s or `healdan-web`'s tests, and likewise `healdan-api` before `healdan-web`'s. Web commands run in `healdan-web/web` after `npm ci --ignore-scripts` and `npm run generate`.

## Review Focus

Inputs the spec implies and a person would meet, each pinned by a test in the task named:

1. **`to` that climbs out of `/helper/`** (`/helper/../admin/`, `/helper//x`, `//evil.example`): the redirect goes to `/helper/save`. Task 4.
2. **Two redeems of one code at the same moment:** exactly one gets a session, the other the `410`. Task 4.
3. **The token is revoked while the Save window is open:** the page's next call is `401`; it says "Healdan Helper is no longer signed in. Close this window and save again." and Save turns off; Cancel still answers. Task 9.
4. **A message from the wrong place or at the wrong time:** from an address not under `<server>/helper/`, a second `save` after the first, or malformed JSON: ignored, logged, the window stays as it was. Task 11.
5. **A name that is blank, only spaces, or only an offered extension (".docx"):** the page keeps Save off, and the helper refuses the message if it comes anyway. Tasks 9 and 11.

---

## PR 1: shared parts (no behaviour changes)

### Task 1: The properties form moves to `@healdan/shell`

**Files:**
- Create: `packages/shell/src/properties/propertyValues.ts`, `PropertyControl.tsx`, `FieldsForm.tsx`, `UserField.tsx`, `PropertyList.tsx`, `required.ts`, `properties.module.css`
- Create: `packages/shell/src/properties/FieldsForm.test.tsx`, `required.test.ts`
- Modify: `packages/shell/src/index.ts`, `packages/shell/src/queries.ts` (gains `keys.users`)
- Modify (become re-exports): `apps/user/src/details/FieldsForm.tsx`, `UserField.tsx`, `PropertyList.tsx`, `apps/user/src/filing/required.ts`; `apps/user/src/details/Properties.tsx` (takes `textOf` from the shell); `apps/user/src/details/details.module.css` (loses the moved rules)

**Interfaces:**
- Produces, from `@healdan/shell`:
  - `isEditable(field: ProfileField): boolean`
  - `propertyDraft(field: ProfileField): string` (today's private `draftOf`: the form's text for the field's own value), `propertyValue(field: ProfileField, draft: string): PropertyValue` (today's `valueOf`: null clears it), `textOf` (moved from `Properties.tsx` with its `moments` set). Save as New Document seeds the form by handing `FieldsForm` the original's properties as its `fields`; neither helper takes another value.
  - `PropertyControl({ field, draft, onChange, error?, choices?, personName?, onPerson? })`: the control today drawn inline at `FieldsForm.tsx:181-214`; without `personName`, a user field names the person picked in it, or the field's own while the draft is still that person
  - `FieldsForm(props: FieldsFormProps)` and `FieldsFormProps`, unchanged in shape
  - `UserField`, `UserFieldProps`, `PropertyList`, `PropertyRow`, unchanged
  - `isEmpty`, `withUntickedAsNo`, `missingRequired`, unchanged

- [ ] **Step 1: Write `FieldsForm.test.tsx` and `required.test.ts` in the shell.** The four files have no tests of their own today. With `fakeApiOf` (`packages/api/src/test/fakeApi.ts`) and a two-field form (a required text field "Document Type", an optional yes/no "Privileged"):
  - submitting with the text empty calls `onSubmit` and shows the returned error `Map` under its field;
  - typing "Correspondence" and submitting calls `onSubmit({ documentType: 'Correspondence' })`;
  - a read-only field (Client) is drawn as text, not a control, and is not in the values;
  - `missingRequired(fields, {})` names the required field; `withUntickedAsNo` gives the unticked yes/no `false`.
- [ ] **Step 2: Run them; they fail** (`npx vitest run packages/shell/src/properties`): the modules don't exist.
- [ ] **Step 3: Move the code** as the Files list says. CSS classes are renamed with the part's name: `.propertyForm`, `.propertyFormActions`, `.propertyList`, `.property`, `.propertyNote`, `.propertyWideLabels`. `UserField` takes `keys.users` from the shell's `queries.ts`. The User app's four files become one-line re-exports, as earlier moves did.
- [ ] **Step 4: Run the shell's tests and the User app's** (`npx vitest run packages/shell apps/user`): all pass, with no edit to an existing User app test.
- [ ] **Step 5: `npm run typecheck && npm run lint`**, then commit: `Shared properties form: FieldsForm and its parts move to @healdan/shell (#382 step 4, #383)`.

### Task 2: The place queries move to `@healdan/shell`

**Files:**
- Modify: `packages/shell/src/queries.ts`, `packages/shell/src/index.ts`
- Create: `packages/shell/src/places/favorite.ts`, `packages/shell/src/queries.places.test.tsx`
- Modify (become re-exports or callers): `apps/user/src/queries.ts`, `apps/user/src/filing/FilingProvider.tsx:139-143`, `apps/user/src/actions/FavoriteStar.tsx`, `apps/user/src/organising/NewFolder.tsx:54`

**Interfaces:**
- Produces, from `@healdan/shell`, each with its key in the shell's `keys`:
  - `useRecentFolders()`, `useRecentClients()`, `useMyMatters()`, `useFavorites()`, `useDocument(docNumber, placeholder?)`, `useProperties(docNumber)`: moved unchanged
  - `useFolderForm(folderId: number | undefined)`: `GET /v1/folders/{id}/form`, key `keys.form(id)`, enabled only with an id
  - `useFolderContents(folderId: number | undefined)`: `GET /v1/folders/{id}/children`, every page (200 a page, as `fetchSubfolders` pages, each with `zone`), folders first then documents, server order, `ASK_ON_RETURN`, stopping when the query is cancelled; key `shellKeys.contents(id)`, `['folders', id, 'contents', 'all']`, apart from the User app's own `keys.contents(id)` (the delete question's counts, another answer)
  - `createFolder(api, parentId: number, name: string): Promise<FolderView>`: `POST /v1/folders`
  - `useFavorite(what: Starred | undefined): Favorite` (`{ favorite, isUnknown, isBusy, toggle(): Promise<void> }`) and the `Starred` and `Favorite` types, moved unchanged from `FavoriteStar.tsx:40`

- [ ] **Step 1: Write `queries.places.test.tsx`:** `useFolderForm(11)` asks `/v1/folders/11/form` once and gives its fields; `useFolderForm(undefined)` asks nothing; `useFolderContents(11)` with 250 children asks two pages and returns 250 rows; `createFolder` posts `{ parentId: 11, name: 'Drafts' }`; `useFavorite(...).toggle()` posts, then deletes.
- [ ] **Step 2: Run; they fail.**
- [ ] **Step 3: Move and add** as listed. `FilingProvider`'s form query stays its own `queryClient.fetchQuery` (a drop asks it imperatively, so it can't be a hook), under the same key as `useFolderForm`; `NewFolderDialog` calls `createFolder`; `FavoriteStar` keeps its component and takes `useFavorite` from the shell. The User app's `useListing` stays: it is the app's own list with filters.
- [ ] **Step 4: Run the shell's and the User app's tests; typecheck; lint.** All pass with no edit to an existing test.
- [ ] **Step 5: Commit:** `Shared place queries: the User app's place queries move to @healdan/shell (#382 step 4, #383)`.

### Task 3: The left pane's sections become `PlacesNav`, with a pick mode

**Files:**
- Create: `packages/shell/src/places/PlacesNav.tsx`, `PlacesNav.module.css`, `PlacesNav.test.tsx`
- Modify: `packages/shell/src/index.ts`; `apps/user/src/frame/LeftPane.tsx` (becomes a caller); `apps/user/src/frame/LeftPane.module.css`
- Docs: `site/content/developer/the-web-app.md`, `healdan-web/CLAUDE.md`, `docs/superpowers/specs/2026-12-12-shared-ui-audit.md` (status: step 4 done)

**Interfaces:**
- Produces, from `@healdan/shell`:

```ts
export type NavPlace =
  | { kind: 'recent'; of: 'documents' | 'emails' | 'folders' | 'clients' }
  | { kind: 'matter'; id: number; name: string }
  | { kind: 'folder'; id: number; name: string }

/** A row of My Matters, by its id: the matter whose own folder it is, or the folder */
export interface PlacesRows {
  matter: (id: string) => MatterView | undefined
  folder: (id: string) => FolderView | undefined
}

export interface PlacesNavBrowse {
  /** Drawn before Recent: the User app's Checked Out to Me */
  before?: ReactNode
  /** The pane's foot: the User app's Trash */
  foot?: ReactNode
  /** My Matters' "+" */
  myMattersAction?: ReactNode
  /** Wraps a section's list, as the app's right-click menu does */
  sectionMenu?: (section: 'recentMatters' | 'favorites', children: ReactNode) => ReactNode
  /** A matter's and a folder's row of My Matters: its ⋯, and a folder's label, which may become a field */
  matterNode?: (matter: MatterView) => Partial<Pick<TreeNode, 'label' | 'menu'>>
  folderNode?: (folder: FolderView) => Partial<Pick<TreeNode, 'label' | 'menu'>>
  /** My Matters' right-click menu, rename, delete and drag and drop, by the rows' ids */
  tree?: (rows: PlacesRows) => Partial<Pick<TreeProps, 'contextMenu' | 'onRename' | 'onDelete' | 'drag' | 'acceptsDrop' | 'onDrop'>>
  /** A favorite's entry, inside its `<li>`, with its kind's icon; without it a document favorite is left out */
  favorite?: (favorite: FavoriteView, icon: ReactNode) => ReactNode
}

export interface PlacesNavProps {
  mode: 'browse' | 'pick'
  /** The place shown, which its entry marks as current */
  current?: NavPlace
  onOpen: (place: NavPlace) => void
  /** How an entry is drawn as a link; without it an entry is a button that calls onOpen */
  link?: (place: NavPlace, props: NavLinkProps) => ReactElement
  /** Only read in browse mode */
  browse?: PlacesNavBrowse
}
export function PlacesNav(props: PlacesNavProps): ReactElement
```

- In `pick` mode: sections Recent (Folders, Clients only), Recent Matters, My Matters (the tree, a matter opening to its folders through `fetchSubfolders`, auto-opening the trail of `current`), My Favorites (folders only). No `before`, no `foot`, no menus, no rename, no drag, no "+". `browse` is ignored. Without `link`, an entry is a button, and the marked one is `aria-current="location"`.

- [ ] **Step 1: Write `PlacesNav.test.tsx`** with `fakeApiOf` (two matters, one with folders Documents and Email; a folder favorite and a document favorite):
  - pick mode shows headings Recent, Recent Matters, My Matters, My Favorites; entries Folders and Clients; no "Documents", "Emails", "Checked Out to Me" or "Trash"; the document favorite is absent;
  - pick mode has no element with role `menu` or a "More" button, and no "+" button;
  - pressing "Recent Matters › 1.1 – Smoke Matter" calls `onOpen({ kind: 'matter', id, name })`; opening the matter in My Matters shows Documents and Email, and pressing Documents calls `onOpen({ kind: 'folder', … })`;
  - `current` a folder inside a closed matter opens that matter and gives the folder `aria-current`;
  - browse mode with `browse.before` and `browse.foot` draws both, and Recent has all four entries;
  - `expectNoViolations` on the pick mode's pane.
- [ ] **Step 2: Run; it fails.**
- [ ] **Step 3: Build `PlacesNav`** from `LeftPane.tsx`'s `RecentSection`, `RecentMattersSection`, `MyMattersSection` (its tree, l.158-338) and `FavoritesSection`, drawing through `@healdan/ui`'s `NavPane`, `NavSection`, `NavList`, `NavEntry` and `Tree`. Strings stay in `packages/ui`'s catalogue, where they are.
- [ ] **Step 4: Make `apps/user/src/frame/LeftPane.tsx` a caller:** `mode="browse"`, `link` its router `Link`, `onOpen` its `navigate`, and `browse` carrying `CheckedOutEntry`, `TrashEntry`, the "+", its `ItemContextMenu`s and menu items, `FolderName` rename, delete, drag and drop, and favorite rename.
- [ ] **Step 5: Run `npx vitest run packages/shell apps/user`.** `LeftPane.test.tsx` and `FavoriteNames.test.tsx` pass unchanged. Then `npm run typecheck && npm run lint`.
- [ ] **Step 6: Browser check.** On a stack built from the branch, the User app's left pane behaves as before: open a matter, rename a folder, drag a document onto a folder, rename a favorite (`npx playwright test e2e/a11y.spec.ts` and the specs that touch the pane, in Chromium).
- [ ] **Step 7: Docs** (The Web App: `PlacesNav` and its two modes, what moved; `healdan-web/CLAUDE.md`; the audit's status), then commit: `Shared left pane sections: PlacesNav with browse and pick modes (#382 step 4, #383)`. Open PR 1.

---

## PR 2: the handover and its limit

### Task 4: `Handovers` in `healdan-core`

**Files:**
- Create: `healdan-core/src/main/java/com/logicaldoc/healdan/token/Handovers.java`, `HandoverAuthenticator.java`
- Create: `healdan-core/src/test/java/com/logicaldoc/healdan/token/HandoversTest.java`; `healdan-core/src/test/java/com/logicaldoc/healdan/web/ReturnPathHelperTest.java`
- Modify: `token/ApiTokens.java` (`SESSION_TOKEN` stays; gains `usableById`, `tokenOf`), `token/HealdanTokenAuthenticator.java:110`, `signin/AdminSignInAlert.java:131`, `web/ReturnPath.java`, `src/main/resources/plugin.xml` (near l.121-131)

**Interfaces:**
- Produces:
  - `Handovers` (`@Component`, `static Handovers get()`):
    - `public static final String PREFIX = "hd_handover_"`; `public static final Duration LIFETIME = Duration.ofSeconds(60)`; `static final int MAX = 10_000`; `static final int PER_MINUTE = 10`; `static volatile Clock clock`
    - `public boolean allow(long tokenId)`: at most `PER_MINUTE` in any 60 seconds for one token (the window `PasswordResets.allowFrom` keeps)
    - `public String issue(ApiToken token)`: a new code `PREFIX + ApiTokens.randomPart()`, kept by `ApiTokens.hash(code)` with the token's id and its expiry
    - `public Optional<Session> redeem(String code, Client client)`: removes the code atomically (one caller wins); empty for unknown, used or expired, or when `ApiTokens.usableById` finds no usable token or `HealdanTokenAuthenticator.signInUser` refuses; otherwise opens a CE session for the token's person through the chain with a one-time key `PREFIX + randomPart()` held in a `ThreadLocal` (as `SignIns.openSession` does), marks it, and returns it
    - `public static boolean handedOver(Session session)`: the session's dictionary has `HANDED_OVER` (`"healdan.handedOver"`)
    - `public static boolean opening(String key)`
  - `HandoverAuthenticator` (`@Component("handoverAuthenticator")`, extends `AbstractAuthenticator`, as `SignInAuthenticator`): a key not starting with `PREFIX` is null; one not pending is `TokenRefusedException`; then `DefaultAuthenticator.validateUser(user)`. `plugin.xml` declares it in `Authentication` at position 107.
  - `ApiTokens.usableById(long id, Date now): Optional<ApiToken>` (the checks `findUsable` makes, by id); `ApiTokens.tokenOf(Session session): Optional<Long>` (the `SESSION_TOKEN` mark)
  - A redeemed session's dictionary holds `SESSION_TOKEN` = the token's id and `HANDED_OVER` = `Boolean.TRUE`. It is not bound as the token's own session (`bind` is not called), so the helper's API session is untouched.
  - `ReturnPath.safeHelper(String pathAndQuery): String`: the path when it matches `/helper/[A-Za-z0-9/._~%?&=+*-]*`, is at most `MAX_LENGTH`, and holds no `//` and no `..`; else `"/helper/save"`.

- [ ] **Step 1: Write `HandoversTest`** (extends `AbstractHealdanTestCase`; a password account and an OIDC account from `HealdanFixtures`, each with a device token):
  - `testCodeOnce`: `redeem` gives a session whose user is the token's and whose dictionary has both marks; a second `redeem` of the code is empty;
  - `testCodeExpires`: after `clock` moves 61 seconds, empty;
  - `testRevokedTokenRedeemsNothing`: `ApiTokens.revoke(token)` between `issue` and `redeem`, empty;
  - `testRevokeClosesTheSession`: redeem, then `revoke`: the session is no longer open;
  - `testPasswordAndProviderAccounts`: both redeem;
  - `testTwoRedeemsAtOnce` (Review Focus 2): two threads redeem one code behind a latch; exactly one `Optional` is present;
  - `testThrottle`: the 11th `allow` within a minute is false, and true again after the clock moves a minute;
  - `testDeviceListsIt`: `ApiTokens.openedBy` maps the session to the token;
  - `testApiKeyStillRefused`: CE's chain given a made-up `hd_handover_x` key that isn't pending opens no session.
- [ ] **Step 2: Write `ReturnPathHelperTest`** (Review Focus 1): `/helper/save` and `/helper/save?name=A` pass; `/helper/../admin/`, `/helper//x`, `//evil.example`, `/app/`, `https://evil.example/helper/`, null and a 2,001-character path each give `/helper/save`.
- [ ] **Step 3: Run both; they fail** (`mvn -pl healdan-core test -Dtest='HandoversTest,ReturnPathHelperTest'`).
- [ ] **Step 4: Implement** as the Interfaces say. `HealdanTokenAuthenticator:110` also returns null for a key starting with `Handovers.PREFIX`; `AdminSignInAlert:131` also skips `Handovers.opening(key)`.
- [ ] **Step 5: Run them, then the token and sign-in tests** (`-Dtest='*Token*,*SignIn*,HandoversTest,ReturnPathHelperTest,ReturnPathTest'`): pass.
- [ ] **Step 6: `mvn -pl healdan-core -DskipTests install`, commit:** `Handover codes: a device token's one-time code for a limited web session (#383)`.

### Task 5: The handover's two routes

**Files:**
- Create: `healdan-api/src/main/java/com/logicaldoc/healdan/api/HandoverResource.java`; `healdan-api/src/test/java/com/logicaldoc/healdan/api/HandoverResourceTest.java`
- Modify: `Caller.java` (gains `handedOver()`), `BrowserSignIn.java` (nothing but visibility if needed), `healdan-api/src/main/resources/healdan/api/openapi.yaml`

**Interfaces:**
- Consumes: `Handovers` (Task 4), `BrowserSignIn.handOver(Session, HttpServletRequest, HttpServletResponse)`, `ReturnPath.safeHelper`.
- Produces:
  - `Caller.handedOver(): boolean` = `Handovers.handedOver(session())`
  - `POST /api/v1/auth/handover` (`operationId: handOver`, `bearerAuth`): `201` with schema `Handover` `{ "code": string, "expiresIn": 60 }`. `403 token-only` when `Caller.token() == null` or `Caller.handedOver()`. `429` with the code and wording `PasswordResetResource`'s `429` uses when `Handovers.allow` is false.
  - `GET /api/v1/auth/handover/{code}` (`operationId: redeemHandover`, `@Public`, `security: []`), query `to`: a good code answers `302`, `Location` = `ReturnPath.safeHelper(to)`, `Cache-Control: no-store`, `Referrer-Policy: no-referrer`, after `BrowserSignIn.handOver`. Anything else answers `410`, `text/plain`, `no-store`, body `This link has expired.` The `Client` is built as `SignInResource` builds its, with id `helper`.
  - The session's sign-in is in the person's history with the device's (token's) name, as `ApiTokens.openSession` records its.

- [ ] **Step 1: Write `HandoverResourceTest`** (extends `ApiTestCase`):
  - `testHandsOver`: `post("/v1/auth/handover").token(t)` is `201` with a code starting `hd_handover_` and `expiresIn` 60; `get("/v1/auth/handover/" + code + "?to=/helper/save")` is `302` to `/helper/save` with `no-store` and `no-referrer`, and the response's HTTP session then calls `get("/v1/me").webSession(http)` as the token's person;
  - `testCodeOnceAndExpired`: a second `GET` is `410` with the plain body; so is one after 61 seconds, and one for `hd_handover_nonsense`;
  - `testToOutsideHelper`: `?to=/admin/` and `?to=/helper/../admin/` both land on `/helper/save`;
  - `testNoCodeFromACookie`: `post(...).webSession(signInWeb(user))` is `403 token-only`; so is the same from a handed-over session;
  - `testThrottled`: the 11th `POST` in a minute is `429`;
  - `testHistoryNamesTheDevice`: the person's history has a sign-in event naming the token's name.
- [ ] **Step 2: Run; it fails** (`mvn -pl healdan-api test -Dtest=HandoverResourceTest`).
- [ ] **Step 3: Implement `HandoverResource` and `Caller.handedOver()`; add both operations and the `Handover` schema to `openapi.yaml`**, in the shape of `/v1/auth/tokens` (l.63): `tags: [Sign-in]`, a prose `description` naming each refusal, the `302` and `410` declared (every test response is checked against the contract), `default: Problem`.
- [ ] **Step 4: Run `HandoverResourceTest`, `RouteCoverageTest`, `AdminRoutesTest`:** pass. (Until Task 6, `testHandsOver`'s `/v1/me` call sees a caller with no token; it asserts only the person.)
- [ ] **Step 5: Commit:** `Handover routes: POST /v1/auth/handover and its redeem (#383)`.

### Task 6: A handed-over session may do only what its token may

**Files:**
- Modify: `healdan-api/.../TokenFilter.java` (`webSession()`, l.158-179), `SessionResource.java:232`, `BrowserSignIn.java:54` (`checkPageRequest`), `WebSessionRoute.java` (gains `pageSession`)
- Modify: `healdan-web/.../app/AppServlet.java:46`, `AdminAppServlet.java:76-87`, `SignInPageServlet.java` (`signedIn`), `OldLinkFilter.java` (its session check)
- Create: `healdan-api/src/test/java/com/logicaldoc/healdan/api/HandedOverSessionTest.java`
- Modify tests: `healdan-web`'s `AdminAppServletTest`, `SignInPageServletSessionTest`, `OldLinkFilterTest`
- Docs: `site/content/developer/api.md`, `healdan-api/CLAUDE.md`, `healdan-web/CLAUDE.md`, `healdan-core/CLAUDE.md` (the token package's file if it has one)

**Interfaces:**
- Consumes: `Handovers.handedOver`, `ApiTokens.tokenOf`, `ApiTokens.usableById`.
- Produces:
  - `TokenFilter.webSession()`: after the web-session rule and `WebSessionRoute.user`, a handed-over session resolves its token (`tokenOf`, `usableById`); none usable kills the session and answers `401`; else `signIn(user, session, token)`. So `Caller.token()` is the token and `AdminFilter` and `OwnPasswordResource` refuse it unchanged.
  - `SessionResource`'s `DELETE` refuses `caller.token() != null && !caller.handedOver()`.
  - `BrowserSignIn.checkPageRequest` also refuses, `403 web-session-only`, a request whose `WebSessionRoute.session` is handed over.
  - `WebSessionRoute.pageSession(HttpServletRequest): Optional<Session>` = `session(request)` without handed-over ones. `AppServlet.hasWebSession`, `AdminAppServlet.access`, `SignInPageServlet.signedIn` and `OldLinkFilter` use it.

- [ ] **Step 1: Write `HandedOverSessionTest`** (extends `ApiTestCase`; a helper that returns the `MockHttpSession` of a redeemed code for an `admin` member), one test each (§9):
  - `testCallerIsTheToken`: `GET /v1/auth/tokens` marks the handed-over session's token as current, as it does for the Bearer call;
  - `testAdminApiRefuses`: `get("/v1/admin/about").webSession(http)` is `403 web-session-only`;
  - `testChangePasswordRefuses`: `post("/v1/me/password")` is `403 web-session-only`;
  - `testSignInRoutesRefuse`: `post("/v1/session")` and `post("/v1/session/password")` with the cookie are `403 web-session-only`;
  - `testEndsItself`: `delete("/v1/session").webSession(http)` is `204`, and the session is closed; a Bearer call's `DELETE /v1/session` is still `403 web-session-only`;
  - `testWebSessionRuleStillBinds`: a `POST` without `X-Healdan-Client`, and any call with `Sec-Fetch-Site: cross-site`, is `403 web-session-refused` (`.session(http)` sends it raw);
  - `testRevokedTokenSignsItOut`: after `ApiTokens.revoke`, the next call is `401`;
  - `testOrdinaryWorkStillWorks`: `get("/v1/matters/mine")`, `get("/v1/folders/{id}/form")` and `post("/v1/folders")` succeed.
- [ ] **Step 2: Add a case to each servlet test:** with a handed-over session, `/app/` and `/admin/` redirect to `/signin/` (and an `/admin/assets/…` file is `401`), `/signin/` serves the page, not a redirect, and an old link goes to `login.jsp` as when signed out.
- [ ] **Step 3: Run them; they fail.**
- [ ] **Step 4: Implement** as the Interfaces say.
- [ ] **Step 5: Run** `mvn -pl healdan-api test -Dtest='HandedOverSessionTest,HandoverResourceTest,WebSessionRouteTest,WebSignInTest,SessionResourceTest,BrowserSignInTest'`, install `healdan-api`, then `mvn -pl healdan-web test -Dhealdan.web.skip=true`: pass.
- [ ] **Step 6: Docs** (the API page gains the handover and the handed-over session's rule; the three `CLAUDE.md` files), commit: `Handed-over sessions: limited to what their device token may do (#383)`. Open PR 2.

---

## PR 3: the helper pages app

### Task 7: The app's shell and `HelperPagesServlet`

**Files:**
- Create: `healdan-web/web/apps/helper/` with `package.json` (`@healdan/helper`), `vite.config.ts` (`base: '/helper/'`), `tsconfig.json`, `index.html`, `src/main.tsx`, `src/App.tsx`, `src/strings/en-US.ts`, `src/strings/index.ts`, `src/strings/strings.test.ts`, `src/test/setup.ts`, `src/test/fakeApi.ts` — each on `apps/signin`'s pattern
- Modify: `healdan-web/web/package.json` (`typecheck` gains `&& tsc -p apps/helper`; `build` gains `--workspace @healdan/helper`), `scripts/check-dist.mjs` (`BASES.helper = '/helper/'`, its branch as signin's) and `check-dist.test.mjs`
- Create: `healdan-web/src/main/java/com/logicaldoc/healdan/app/HelperPagesServlet.java`; `healdan-web/src/test/java/com/logicaldoc/healdan/app/HelperPagesServletTest.java`; fixtures `healdan-web/src/test/resources/healdan/app/helper/index.html` and `assets/app-abc123.js`
- Modify: `BuiltAppServlet.java` (the hook below), `healdan-web/pom.xml` (execution `copy-helper-app`, a twin of `copy-signin-app` at l.356-370 with `helper` for `signin`)

**Interfaces:**
- Produces:
  - `BuiltAppServlet.answerSignIn(HttpServletRequest, HttpServletResponse)`: protected; the default is today's `ReturnPath.remember` and redirect to `/signin/` (l.236-250, moved, not changed).
  - `HelperPagesServlet`: `@WebServlet(urlPatterns = "/helper/*", loadOnStartup = 3)`; `ROOT = "healdan/app/helper/"`; `POLICY` = `AppServlet.POLICY` with `frame-src 'none'`, `worker-src 'none'` and `frame-ancestors 'none'`, as `SignInPageServlet` builds its; `access` is `OPEN` when `WebSessionRoute.session(request).filter(Handovers::handedOver).map(WebSessionRoute::user).isPresent()`, else `SIGN_IN`; `answerSignIn` sets `401`, `no-store`, `text/plain`, body `Open this page from Healdan Helper.`; a file without the session is an empty `401`; `keepsReturnPath()` is false.
  - The app's strings are `helper.*` keys through `createCatalogue`, `export const t`. `main.tsx` starts through `@healdan/shell`'s `startApp`. `App` wraps `MessagesProvider` and the query client and routes `/helper/save` to `SavePage` (Task 9), anything else to `RouteError`'s not-found.

- [ ] **Step 1: Write `HelperPagesServletTest`** (extends `AbstractHealdanTestCase`, as `AdminAppServletTest`): with a handed-over session `/helper/save` and `/helper/` are the fixture's `index.html`, `no-store`, with the policy's exact text, and the hashed file is `private, max-age=31536000, immutable`; with an ordinary web session and with none, a page is `401` `text/plain` with the body above and no `Location`, a file is an empty `401`, and no return path is stored; `HEAD` behaves as `GET`; `POST` is `405`.
- [ ] **Step 2: Run; it fails** (`mvn -pl healdan-web test -Dhealdan.web.skip=true -Dtest=HelperPagesServletTest`).
- [ ] **Step 3: Implement the servlet, the hook, the POM execution and the fixtures.** Run the module's tests: `AppServletTest`, `AdminAppServletTest` and the sign-in page's still pass.
- [ ] **Step 4: Create the app's shell** with a placeholder `SavePage` that renders its heading only. `strings.test.ts` is signin's (every key prefixed `helper.`, every key used).
- [ ] **Step 5: `npm run typecheck && npm run lint && npm test && npm run build`:** pass; `node --test scripts/workspace.test.mjs scripts/check-dist.test.mjs` pass, and `apps/helper/dist/index.html` exists with `/helper/` asset paths.
- [ ] **Step 6: Commit:** `Helper pages: the fourth app's shell and its servlet at /helper/ (#383)`.

### Task 8: The bridge on the page's side

**Files:**
- Create: `apps/helper/src/bridge.ts`, `apps/helper/src/bridge.test.ts`

**Interfaces:**
- Produces:

```ts
export interface SaveRequest { app: string; name: string; formats: string[]; defaultFormat: string | null; docNumber: number | null }
export type PageMessage =
  | { type: 'ready'; version: 1 }
  | { type: 'save'; folderId: number; name: string; format: string; properties: Record<string, PropertyValue> }
  | { type: 'local' }
  | { type: 'cancel' }
export interface Bridge { request: Promise<SaveRequest>; send(message: PageMessage): void }
export function connectBridge(win?: Window): Bridge
```

- With `win.invokeCSharpAction` a function: `connectBridge` sets `win.healdanHelper = { receive(json: string) }`, sends `ready` through `invokeCSharpAction(JSON.stringify(...))`, and resolves `request` on the first `{ "type": "request", … }` it receives; later ones and anything else are ignored.
- Without it (a plain browser): `request` resolves from the address's query (`name`, `formats` comma-separated, `defaultFormat`, `docNumber`, `app`, default `"LibreOffice"`), and `send` pushes to `win.healdanHelper.sent`, an array.
- After one `save`, `local` or `cancel`, `send` does nothing.

- [ ] **Step 1: Write `bridge.test.ts`:** with a fake `invokeCSharpAction`, `ready` is sent once at connect, and `receive('{"type":"request","app":"Word","name":"Engagement letter","formats":["docx"],"defaultFormat":"docx","docNumber":null}')` resolves `request` with those values; `receive('not json')` and a second request change nothing; `send({type:'cancel'})` then `send({type:'local'})` reaches the helper once. Without `invokeCSharpAction`, `?name=Letter&formats=odt,docx` resolves `{ name: 'Letter', formats: ['odt','docx'], defaultFormat: null, docNumber: null, app: 'LibreOffice' }` and a sent message is in `healdanHelper.sent`.
- [ ] **Step 2: Run; it fails. Step 3: Implement. Step 4: Run; it passes.**
- [ ] **Step 5: Commit:** `Helper pages: the page's side of the bridge (#383)`.

### Task 9: The Save page

**Files:**
- Create under `apps/helper/src/save/`: `SavePage.tsx`, `useBrowse.ts`, `Contents.tsx`, `NewDocumentForm.tsx`, `target.ts`, `save.module.css`, and tests `SavePage.test.tsx`, `useBrowse.test.ts`, `target.test.ts`
- Modify: `apps/helper/src/strings/en-US.ts`, `apps/helper/src/test/fakeApi.ts` (fixtures: Smoke Client; 1.1 – Smoke Matter with Documents, holding a folder Drafts and a document; a folder's form with Client and Matter read-only and a required Document Type)

**Interfaces:**
- Consumes: `Bridge`, `SaveRequest` (Task 8); `PlacesNav`, `NavPlace` (Task 3); `FieldsForm`, `missingRequired`, `withUntickedAsNo` (Task 1); `useFolderForm`, `useFolderContents`, `createFolder`, `useFavorite`, `useDocument`, `useProperties`, `useRecentFolders`, `useRecentClients`, `useFolder` (Task 2); `@healdan/shell`'s `TopBar`; `@healdan/ui`'s `Breadcrumbs`, `PlainTable`, `TableBox`, `DialogButtons`, `Notice`, `IconButton`.
- Produces:
  - `useBrowse(start: Shown)`: `{ shown, selected, open(place), select(folderId | null), back(), forward(), up(), canBack, canForward, canUp }`, where `Shown` is a `NavPlace` or `{ kind: 'search'; scope; words }`. A history kept in memory, as the native `Browser` keeps its.
  - `targetOf(shown: Shown, selected: FolderView | null, folder: FolderView | undefined): FolderView | null`: the selected folder, else the folder shown, else null.
  - `whySaveIsOff({ target, name, formats, missing, signedOut }): string | null`, in this order: signed out → "Healdan Helper is no longer signed in. Close this window and save again."; no formats → "LibreOffice didn't say which formats it can save in."; no target, or a target that can't take documents → "Choose a folder to file the document in."; an empty name → "Give the document a name."; missing required fields → null with the fields marked; else null and Save is on.
  - `SavePage({ bridge }: { bridge?: Bridge })`: the layout of §6.2. Its window title is the helper's, so the page has no heading of its own beyond the place's name.

- [ ] **Step 1: Write `target.test.ts` and `useBrowse.test.ts`:** a selected folder wins over the folder shown; a matter or a recent list shown with nothing selected gives null; `back` after two `open`s returns to the first and `forward` to the second; `up` from a folder goes to its parent, from a matter's first folder to the matter; `whySaveIsOff` gives each line above for its case, and a name of `"   "` counts as empty (Review Focus 5).
- [ ] **Step 2: Write `SavePage.test.tsx`** with the fake API and a bridge whose `request` is `{ app: 'LibreOffice', name: 'Engagement letter', formats: ['odt', 'docx'], defaultFormat: 'odt', docNumber: null }`:
  - it opens on Recent Folders; the left pane is pick mode (no "Trash", no "Checked Out to Me"); Name holds "Engagement letter", focused and selected; File Format shows the `odt` label; Save is disabled and the foot says "Choose a folder to file the document in.";
  - opening Documents lists Drafts and the document; the document's row is `aria-disabled` and pressing it selects nothing; pressing Drafts selects it and the foot says "Saves into Drafts";
  - with the folder's required Document Type empty, Save marks the field and sends nothing; once filled, Save sends exactly `{ type: 'save', folderId: <Drafts' id>, name: 'Engagement letter', format: 'odt', properties: { documentType: 'Correspondence' } }`; Client and Matter are not in `properties`;
  - a name of ".docx" keeps Save off (Review Focus 5);
  - "Save to Local Computer…" sends `{ type: 'local' }`; Cancel and Esc send `{ type: 'cancel' }`;
  - New Folder with "Briefs" posts `{ parentId, name: 'Briefs' }`, and the new folder is listed and selected; a refusal shows in a `Notice` and nothing is selected;
  - the star calls the favorite's `POST`, then `DELETE`;
  - a request with `formats: []` shows "LibreOffice didn't say which formats it can save in." and no select;
  - a request with `docNumber: 12` opens on the original's folder with its properties as the form's starting values and its name without the extension;
  - once any API call answers `401`, the notice "Healdan Helper is no longer signed in. Close this window and save again." shows, Save is disabled, and Cancel still sends `cancel` (Review Focus 3);
  - search: typing "smoke" with scope Matters lists the matter, and opening it shows its folders;
  - `expectNoViolations` on the page.
- [ ] **Step 3: Run; they fail.**
- [ ] **Step 4: Build the page** from the shared parts. The search's scopes are the native window's (`clients/helper/Healdan.Helper.Core/Browse/SearchScope.cs`), calling `GET /v1/search` as `SearchScopes` does. On unmount with no answer sent, and on `pagehide`, it calls `DELETE /v1/session` with `keepalive` (§7.2). The page fills the window: a grid of the top bar, 220 pixels of left pane, the middle, 290 pixels of form, and the foot.
- [ ] **Step 5: Run the app's tests, typecheck, lint, build:** pass.
- [ ] **Step 6: Commit:** `Helper pages: Save to Healdan as a page (#383)`.

### Task 10: The browser spec and PR 3's docs

**Files:**
- Create: `healdan-web/web/e2e/helper-save.spec.ts`
- Modify: `healdan-web/web/e2e/helpers.ts`
- Docs: `site/content/developer/the-web-app.md` (the fourth app, its test path), `healdan-web/CLAUDE.md`, `healdan-web/web/e2e/CLAUDE.md`, `docker/CLAUDE.md` (the POM's fourth copy)

**Interfaces:**
- Consumes: `deviceToken(api, run, who?)`, `authorized(token)`, `matterFolders(api, token)`, `expectNoViolations(page, what)`.
- Produces: `handOver(page: Page, api: APIRequestContext, token: string, to: string): Promise<void>` in `helpers.ts`: `POST /api/v1/auth/handover` with the token, then `page.goto('/api/v1/auth/handover/<code>?to=' + encodeURIComponent(to))`.

- [ ] **Step 1: Write the spec** (Chromium and WebKit, on the smoke stack's matter): after `handOver(page, api, token, '/helper/save?name=Spec%20letter&formats=odt,docx')` the page shows "New Document Properties" and the pick-mode pane; open My Matters › 1.1 – Smoke Matter › Documents; press Save; `window.healdanHelper.sent` holds one `save` message with the Documents folder's id, name "Spec letter" and format "odt"; `expectNoViolations`. Then: `page.goto('/app/')` with that same session lands on `/signin/`; a fresh browser context at `/helper/save` gets `401`. The spec revokes its token at the end.
- [ ] **Step 2: Run it against a stack built from the branch** (`docker/CLAUDE.md` and `e2e/CLAUDE.md` say how the smoke stack runs a spec): it passes in both engines.
- [ ] **Step 3: Docs, commit:** `Helper pages: the Save page's browser spec and docs (#383)`. Open PR 3.

---

## PR 4: the helper

### Task 11: The handover call, the setting and `SavePageBridge` in the core

**Files:**
- Modify: `clients/helper/Healdan.Helper.Core/Api/HealdanApi.cs`, `Api/Models.cs`, `Settings/HelperSettings.cs`
- Create: `clients/helper/Healdan.Helper.Core/Ui/SavePageBridge.cs`
- Create: `clients/helper/Healdan.Helper.Core.Tests/Ui/SavePageBridgeTests.cs`; modify `Api/ContractTests.cs` (`Routes` gains `{ "post", "/v1/auth/handover" }`), `Settings/HelperSettingsTests.cs`, and the API client's tests for the new call

**Interfaces:**
- Produces:
  - `[Schema("Handover")] public sealed record Handover(string Code, int ExpiresIn)`; `public Task<Handover> HandOverAsync(CancellationToken ct = default)`: `POST v1/auth/handover`, no body.
  - `public bool SavePage { get; set; }` on `HelperSettings` (`savePage` in the file), false by default.
  - `public static class SavePageBridge`:
    - `public static readonly JsonObject Fallback` = `{"action":"fallback"}`: the page window's answer when the native window should open
    - `public static bool Wanted(HelperSettings settings, bool macOS)` = `settings.SavePage && macOS`
    - `public static Uri HandoverAddress(Uri server, string code)`: `<server>/api/v1/auth/handover/<code>?to=%2Fhelper%2Fsave`
    - `public static bool MayNavigate(Uri address, Uri server)`: same scheme, host and port as `server`, and a path under `/helper/` or `/api/v1/auth/handover/`
    - `public static bool OnPage(Uri? address, Uri server)`: same origin and a path under `/helper/`
    - `public static string RequestMessage(SaveNewRequest request)`: `{"type":"request","app","name","formats","defaultFormat","docNumber"}`, the name being `request.Name` (Save as New Document's name is set by the page from the original)
    - `public abstract record Message; public sealed record Ready : Message; public sealed record Answer(JsonObject Value) : Message`
    - `public static Message? Read(string text, Uri? address, Uri server, SaveNewRequest request, HelperPaths paths)`: null (ignored) unless `OnPage(address, server)` and `text` is a JSON object with a known `type`. `ready` → `Ready`. `local` → `Answer(WindowAnswers.Local())`. `cancel` → `Answer(WindowAnswers.Cancel())`. `save` → `Answer(WindowAnswers.Save(folderId, request.FinalName(name), format, properties, WindowAnswers.TempPath(paths, format)))` only when `folderId` is a whole number (`JsonNumbers.Whole`), `format` is one of `request.Formats`, `request.FinalName(name)` is non-empty and `properties` is an object; else null.

- [ ] **Step 1: Write `SavePageBridgeTests`** with server `https://healdan.test` and a request with formats `odt`, `docx`:
  - a good `save` from `https://healdan.test/helper/save` gives `Answer` whose JSON has `action` "save", the `folderId`, `name`, `format`, the `properties`, and a `tempPath` under the helper's Temp folder ending `.odt`;
  - `name` "Lease.docx" with format `odt` is filed as "Lease";
  - each of these is null (Review Focus 4 and 5): the address `https://healdan.test/app/`, `https://evil.test/helper/save`, `http://healdan.test/helper/save` or null; `format` "pdf"; `folderId` "12" as text, 1.5 or missing; `name` "", "   " or ".docx"; `properties` an array; `type` "nonsense"; the text `not json`, `[]`, or 2 MB of `a`;
  - `ready`, `local` and `cancel` give their messages; a `tempPath` or `action` the page sends inside `save` is not used;
  - `MayNavigate`: `/helper/save` and `/api/v1/auth/handover/x` yes; `/app/`, `/signin/`, another host, `https://healdan.test.evil.test/helper/` no;
  - `Wanted`: on only with the setting and macOS;
  - `RequestMessage` round-trips through `JsonNode.Parse` with the request's values.
- [ ] **Step 2: Add to the API client's tests** (its existing fake-handler pattern): `HandOverAsync` posts to `v1/auth/handover` with the Bearer header and reads `code`; a `404` throws `ApiException` with `Status` 404. Add to `HelperSettingsTests`: `savePage` is false in a new file, round-trips, and a file without it loads as false.
- [ ] **Step 3: Run; they fail** (`dotnet test clients/helper/Healdan.Helper.Core.Tests --filter "FullyQualifiedName~SavePageBridge|FullyQualifiedName~Contract|FullyQualifiedName~HelperSettings"`).
- [ ] **Step 4: Implement.** Run again, then the whole core suite: pass.
- [ ] **Step 5: Commit:** `Helper: the handover call, the savePage setting and the page bridge's checks (#383)`.

### Task 12: `SavePageWindow`, the switch and the package

**Files:**
- Create: `clients/helper/Healdan.Helper/Windows/SavePageWindow.cs`
- Modify: `clients/helper/Healdan.Helper/Windows/AppWindows.cs:108-117`, `clients/helper/Directory.Packages.props`, `clients/helper/Healdan.Helper/Healdan.Helper.csproj`, `clients/helper/Healdan.Helper/THIRD-PARTY-NOTICES.txt`
- Check, and modify only if it fails: `clients/helper/packaging/mac/package.sh` (its rule that every published file is Mach-O, l.97-100), `clients/helper/packaging/linux/package.sh`
- Docs: `site/content/developer/desktop-clients.md` (the page window, the bridge, the setting, how to run the trial), `clients/helper/CLAUDE.md`, `clients/CLAUDE.md` if a command is added

**Interfaces:**
- Consumes: `SavePageBridge` and `HealdanApi.HandOverAsync` (Task 11); `AppWindows.Answering`, `Ready`, `OnUi`; `SaveWindow`.
- Produces:
  - `internal sealed class SavePageWindow : Window`, constructor `(SaveNewRequest request, HealdanApi api, HelperPaths paths, Handover handover, HelperLog log)`; `internal JsonObject Answer { get; private set; } = WindowAnswers.Cancel();`. Title and size are `SaveWindow`'s. Its content is one `NativeWebView`.
  - Behaviour: `Source` = `SavePageBridge.HandoverAddress(...)`. `NavigationStarted` cancels an address `MayNavigate` refuses and opens an `http(s)` one in the default browser (`AppWindows.OpenWebPage`). `NewWindowRequested` is refused. `WebMessageReceived` goes through `SavePageBridge.Read` with the WebView's current address: `Ready` → `InvokeScript("window.healdanHelper.receive(" + <the request message as a JSON string literal> + ")")`, logs `Save page ready in N ms` (from the window's construction), and stops the timer; `Answer` → sets `Answer` and closes, once. A 5-second timer from construction, a failed navigation, and a `NativeWebView` that throws on creation each set `Answer = SavePageBridge.Fallback`, log why with `log.Warn`, and close. The session's cookie isn't left on disk (§7.2): the WebView uses a non-persistent store if this package's WKWebView adapter offers one (`EnvironmentRequested`), and otherwise the window deletes the server's cookies through `TryGetCookieManager` as it closes; the docs say which it is.
  - `AppWindows.SaveNewAsync`: when `SavePageBridge.Wanted(HelperSettings.Load(paths), OperatingSystem.IsMacOS())` and `Ready("save-new")` gives an api, it awaits `api.HandOverAsync()`; an `ApiException` or any other failure logs `Save page not used: <reason>` and opens the native window as today. Otherwise `Answering("save", () => new SavePageWindow(...), w => w.Answer)`; an answer whose `action` is `fallback` then opens the native window with the same request. The `DevAnswers` branch stays first.

- [ ] **Step 1: Add the package.** `Avalonia.Controls.WebView` 12.1.2 in `Directory.Packages.props` (beside Avalonia's three, with a comment naming the spec) and the app's project. Restore, then add a notice for it and for each package it brings in, at the restored versions, in the file's entry format; `dotnet test clients/helper/Healdan.Helper.Core.Tests --filter FullyQualifiedName~NoticesTests` passes.
- [ ] **Step 2: Write `SavePageWindow` and the switch** as the Interfaces say. All of its decisions are `SavePageBridge`'s; the window holds no rule of its own.
- [ ] **Step 3: `dotnet test clients/helper/Healdan.Helper.sln`** passes on the Mac, with the setting off by default so no test opens a WebView.
- [ ] **Step 4: Check the packages build.** `clients/helper/packaging/mac/package.sh 0.0.0-savepage` succeeds unsigned and the app starts; if the Mach-O rule trips on a file the WebView package publishes, exclude exactly that file with a comment saying what it is, never the rule. On CI, `Helper (ubuntu-24.04)` passes; by hand in an `ubuntu:26.04` container, `packaging/linux/package.sh 0.0.0 amd64` builds and its `ldd` check finds nothing missing, with `control.in`'s `Depends` unchanged.
- [ ] **Step 5: Check it by hand on the Mac**, against a stack built from PR 3's `master`: a Debug helper (`HEALDAN_HELPER_DEV_ROOT=… dotnet run --project clients/helper/Healdan.Helper`) with `"savePage": true` in its `settings.json`. Save to Healdan from LibreOffice opens the page; a save files the document; Save to Local Computer… and Cancel answer as the native window's; with the stack stopped, and against a server without PR 2, the native window opens and the log says why; with `savePage` false nothing differs from today.
- [ ] **Step 6: Docs, commit:** `Helper: Save to Healdan as a server page, behind the savePage setting (#383)`. Open PR 4.

---

## After PR 4: the owner's trial (§12)

Not a task for the builder. With PR 4 merged, build a helper from `master` (`package.sh`, unsigned or a release candidate as the owner chooses), point it at a server running `master`, set `savePage`, and go through the spec's §12 table from Word and from LibreOffice. The helper's log holds `Save page ready in N ms` for the open times; WebKit's memory is read from Activity Monitor. The owner then decides which windows move, whether Ubuntu follows, and whether a release spec is written. Record the result in the spec's status and in #383.
