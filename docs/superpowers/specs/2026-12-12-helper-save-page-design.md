# The helper's Save window as a server page: design for a trial

- **Date:** 2026-12-12
- **Status:** designed with the owner on 2026-12-12, for Healdan-Project/healdan#383's step 2, and read by a builder
  check whose findings are in §7. Built (pull requests 413 to 416) and tried by the owner on 2026-12-13: the result is
  §12.1. Still a trial behind the helper's hidden setting: nothing here is released until the owner decides what
  follows (§12).
- **Changed:** 2026-12-12, in review of pull request 414: the redeem also refuses a load from another host of the
  site and a load in a browser signed in already (§7.1), and the sign-in page's routes take a handed-over session,
  whose sign-in replaces it (§7.1a).
- **Changed:** 2026-12-13, in review of pull request 415: a `save` the helper refuses closes the page's window and
  opens the native Save window, as the page has ended its session and can't answer again (§8.3), and `/helper/` is
  refused to a handed-over session whose device token no longer works, which is closed, as the API closes it (§7.1a).
- **Changed:** 2026-12-14: the page is the default, behind `serverPages` (helper pages spec §6.4).
- **Changed:** 2026-12-13, from the owner's first trial: a Save window's search starts on Matters, on the page and in
  the native window alike, as the matter is what a person looks for first (§6.2). Adding the open matter to My Matters
  from the page is Healdan-Project/healdan#418.

**(owner)** marks what the owner decided, and **(call)** marks Claude's proposal. Step 1 of #383, the helper's colours
from the web apps' tokens, is Healdan-Project/healdan#411 and isn't needed by this.

## 1. Why

The Healdan Helper's Save to Healdan window is about 1,200 lines of Avalonia (`SaveWindow`, `PlacesPane`,
`BrowseControls`, `PropertiesForm`) that draw what the User app already draws: places, a folder's contents and a new
document's properties. Each change to those on the server means a helper change too, and an older helper can show an
out-of-date form to a newer server. The owner wants the helper's server-data windows to look like the web apps and to
follow the server (#383).

The trial answers one question: **is a server page in the helper's WebView good enough to replace the native Save
window?** It is judged on what a user would notice (§12), and decides which windows move afterwards.

## 2. What the spike found (2026-12-12)

A throwaway window with Avalonia's `NativeWebView` (branch `claude/helper-webview-spike`, never to be merged) on the
owner's Mac, against a local stack and the owner's server:

- `Avalonia.Controls.WebView` 12.1.2 (MIT, depends on Avalonia 12.0.0 or later) builds and runs with the helper's
  Avalonia 12.1.4, on macOS's own WebKit.
- A window showed a server page 0.7 to 0.8 s after it was made, cold, and 0.13 s after for a second window.
- The page looked as it does in Safari, followed the app's light and dark switch, and reported `isSecureContext`.
- The page reached the native side with `invokeCSharpAction(text)`, which raises `WebMessageReceived`; the native side
  ran script in the page with `InvokeScript`.
- The WebView keeps its own cookies, apart from Safari's: it starts signed out. A second window shared the first's
  sign-in.
- Memory: the spike's process held about 230 MB. WebKit's processes added about 85 MB for the sign-in page and about
  375 MB for the whole User app (an 8-day-old build), plus about 75 MB of GPU and networking processes shared between
  windows.

Not measured: Ubuntu's WebKitGTK, and focus when the helper itself opens the window in answer to Word or LibreOffice.

## 3. Goals

- Save to Healdan and Save as New Document, from LibreOffice and from Word, Excel and PowerPoint, open a server page in
  a helper window when the trial's setting is on (owner).
- The page is in the web apps' look, built from `@healdan/ui` and `@healdan/shell`, with the User app's left pane in a
  pick mode (owner, mockup layout A; §6).
- The answer the helper gives the office app is exactly today's (`WindowAnswers.Save`, `Local`, `Cancel`), so the
  extension, the add-in and everything after the window are untouched.
- The trial produces the measurements of §12 on the owner's Mac.

## 4. Non-goals

- Outlook's File to Healdan (the Save window's email mode) stays the native window (call, agreed).
- The Properties and Open windows, the tray, notifications, pairing, Settings and the crash window stay native.
- Ubuntu: the setting does nothing there, and the native window opens. It follows once the Mac trial is judged (call,
  agreed).
- "Save next to a recent document": Recent holds folders and clients only (call, agreed).
- No release: no helper version, no manual page for users, no change for anyone who hasn't turned the setting on.

Anti-goals: the page must never be handed the helper's device token, and the helper must never act on a message from a
page that isn't this server's Save page.

## 5. Approaches

1. **Its own small app, signed in with a web session (chosen, owner).** A new app in `healdan-web`, served at its own
   address. The helper trades its token for a one-time code, and the WebView opens the page with it and gets a web
   session limited to what the token may do (§7.1a). The page is a normal web page, uses the apps' API client and can be tested in the browser
   specs. It needs the properties form and the place queries moved into the shared packages, which the shared UI audit
   already orders (its §5 step 4), and one new server route.
2. **A route of the User app.** Fastest to show, as nothing moves. It loads the whole User app each time (the 375 MB
   case) and ties the helper to the User app's router, so the trial would measure something that wouldn't ship.
3. **Its own small app, with the helper carrying the API calls** over the bridge with its token. No new server route.
   The page then works only inside the helper, the browser specs can't test it, and the helper becomes a general door
   to the API for whatever page its window holds.

## 6. The page

### 6.1 Where it lives (call)

A fourth app in the workspace, `healdan-web/web/apps/helper`, for the helper's pages: Save now, and Properties and Open
if the trial says so. It registers one route, `/helper/save`. `HelperPagesServlet` (`@WebServlet("/helper/*")`, on
`BuiltAppServlet`, in `com.logicaldoc.healdan.app`) serves it from the jar's `healdan/app/helper`, as the other three
are served:

- With a session the helper handed over (§7.1a), `index.html` for any path that isn't a file, and hashed files
  `private, max-age=31536000, immutable`.
- Without one, an ordinary web session included, a page load is a `no-store` `401` with a line of plain text, and a
  file an empty `401`. It never
  redirects to `/signin/` and never stores a return path: only the helper opens it, and the helper signs it in first.
- Its policy is `AppServlet`'s with `frame-src 'none'`, `worker-src 'none'` and `frame-ancestors 'none'`.
- Answers use `setStatus`, never `sendError`.

The Maven build gains an execution `copy-helper-app` in `healdan-web/pom.xml`, beside `copy-signin-app`.
`docker/maven-build.sh` needs no change: it runs only the three Node executions by their ids, and the copies run in its
ordinary step. `docker/tools`' `WarGoneServicesTest` must accept the new mapping.

### 6.2 Layout (owner: mockup layout A)

One window-filling page, no app frame of its own beyond these parts:

```
+--------------------------------------------------------------------------------+
| Healdan   < > ^   [Matters v][ Search matters                                ]  |  top bar, --hd-topbar
+------------------+-------------------------------------+-----------------------+
| RECENT           | Smoke Client > 1.1 - Smoke Matter > | New Document          |
|   Folders        | Documents                           | Properties            |
|   Clients        | Documents  *          [+ New Folder] |                       |
| RECENT MATTERS   |-------------------------------------| Name *                |
|   1.1 - Smoke M. | Title            Doc #  Ver  Edited | [ Engagement letter ] |
|   1.2 - Other    | [] Drafts                           | Client   (read-only)  |
| MY MATTERS       | [] Letter.docx     12   1.0  Dec 9  | Matter   (read-only)  |
|  v 1.1 - Smoke M.|    (documents are greyed)           | Document Type *       |
|   |> Documents   |                                     | [ Correspondence  v ] |
|    > Email       |                                     | File Format           |
|  > 1.2 - Other   |                                     | [ Word (.docx)    v ] |
| MY FAVORITES     |                                     |                       |
|   Correspondence |                                     |                       |
+------------------+-------------------------------------+-----------------------+
| Save to Local Computer...            Saves into Drafts      [ Cancel ] [ Save ] |
+--------------------------------------------------------------------------------+
```

- **Top bar:** `@healdan/shell`'s `TopBar` with the mark and name (not a link), Back, Forward and Up, and the search
  with its scope, the scopes the native window offers today (`SearchScope`), starting on Matters (owner, 2026-12-13).
  No Help or person menu.
- **Left pane (owner):** `@healdan/ui`'s `NavPane` with the User app's sections in a pick mode: **Recent** (Folders,
  Clients), **Recent Matters**, **My Matters** (each matter opens to its folders, as a tree) and **My Favorites**
  (folders only, as the native window shows). Checked Out to Me, Trash, and Recent's Documents and Emails are left
  out. No item menus, no drag and drop, no "+" on My Matters. Choosing an entry shows it in the middle. (Changed by
  #418, 2026-12-16: My Matters has the User app's "+", for the matter of the folder the page saves into, else of the
  place shown, when it isn't in My Matters; the native window still has none.)
- **Middle:** the trail (`Breadcrumbs`, kind `path`), the place's name with its favorite star, **New Folder**, and the
  place's contents in a `PlainTable`: Title, Doc #, Version, Edited, as the native window's columns. Folders, matters
  and clients open on a double-click or Enter; a folder is selected on one click. Documents are shown greyed and can't
  be selected (call, agreed), so the person sees what is already there.
- **Right:** **New Document Properties**: Name, required, then the folder's form (`FieldsForm`, the form the User
  app's filing uses, with Client and Matter read-only), then **File Format**, a select of the formats the office app
  offered, the default chosen. With no formats offered the select is replaced by the native window's line, "LibreOffice
  didn't say which formats it can save in.", and Save stays off.
- **Foot:** **Save to Local Computer…** (a link-style button), a line saying where it saves or what is missing, then
  `DialogButtons` with Cancel and Save.

The target folder is the folder selected in the list, else the folder shown, as today. Save is on only when the target
can take documents and every required field has a value; otherwise the foot's line says why, in the native window's
words ("Choose a folder to file the document in."). For Save as New Document the page opens on the original's folder
with the original's properties as the form's starting values and the original's name; otherwise on Recent Folders.

Strings go in a catalogue of the app's own, as the sign-in page's do; a string the native window already has keeps its
wording.

### 6.3 What moves into the packages

The shared UI audit's §5 step 4, done as part of this work, each with its tests:

- To `@healdan/shell`: `FieldsForm` with `propertyDraft`, `propertyValue` and `PropertyControl`
  (`apps/user/src/details/FieldsForm.tsx`, `UserField.tsx`, `PropertyList.tsx`, `filing/required.ts`); the User app's
  place queries (`apps/user/src/queries.ts`: My Matters, recent folders, favorites, a folder's listing and form, a
  document and its properties). The User app re-exports what moved, as it did for earlier moves.
- To `@healdan/shell`: the left pane's sections as `PlacesNav({ mode, link, onOpen, current })`, with `mode` `browse`
  (the User app's, unchanged in behaviour: its menus, drag targets and "+" stay the app's, passed in) and `pick`
  (since #418 the "+" is `PlacesNav`'s `myMattersAction` in either mode, `@healdan/shell`'s `useAddMatterAction`). The
  User app's `frame/LeftPane.tsx` becomes a thin caller. The audit's §6.2 asked whether the Move picker was the better
  base for Save: the owner chose the left pane (layout A), so the Move picker stays where it is.

The Admin app's `workspace/PropertiesPanel.tsx`, which repeats the form's per-type logic, is not switched over here: it
has no part in the trial (call).

### 6.4 The API it calls

Only routes that exist, each one a device token may call, on the handed-over session: the places' lists, a folder's listing and its form, search, a document and
its properties (Save as New Document), `POST` for New Folder and the favorite star's two calls. The page files nothing:
the helper does, with its token, as today.

## 7. Signing the WebView in

### 7.1 The handover

Nothing today turns a device token into a web session: tokens work only at `/api`, and the pages take only a session.
Two new routes do it, on the pattern of M4's one-time codes:

- `POST /api/v1/auth/handover`, with the helper's `Authorization: Bearer hd_…`. It answers `201` with
  `{ "code": "hd_handover_…", "expiresIn": 60 }`: a one-time code for the token, good for 60 seconds and one use, kept
  as M4's are (`OneTimeCodes`: in memory, by its SHA-256). On any cookie session, a handed-over one included, it is
  `403 token-only`. It is throttled per token (10 a minute, `429`).
- `GET /api/v1/auth/handover/{code}?to=/helper/save`, `@Public`, a top-level page load. A code that is unknown, used
  or expired, or whose token is no longer usable (revoked or its person disabled within the 60 seconds; the redeem
  checks again), is a `no-store` `410` page of plain text, and nothing else is said. So is a load another site, or
  another host of this one, started (`Sec-Fetch-Site: cross-site` or `same-site`), and a load in a browser that
  already holds a web session that wasn't handed over, whose session stays open: both are refused before the code is
  looked at, so the code stays unused. A good one opens a CE session for
  the token's person through the whole chain with a one-time key, hands it to the browser with `BrowserSignIn.handOver`
  (a new HTTP session id, the cookie, the CE session bound to the HTTP session), and answers a `no-store` `302` to
  `to`, with `Referrer-Policy: no-referrer`. `to` must start with `/helper/` and pass `ReturnPath`'s character rule;
  anything else is `/helper/save`.
- Both go in `openapi.yaml`, which the helper's `ContractTests` read.

`SignIns.openSession` can't open that session: its authenticator takes provider accounts only (R15), and device tokens
belong to password accounts too. So the handover has a key prefix and an authenticator of its own in CE's chain, which
`HealdanTokenAuthenticator` steps aside for as it does for `SignIns.PREFIX` (builder check, call). It is a third way
into the chain, and the owner reviews it with the rest of this section.

The code travels in an address, as a provider's code does at M4's callback: it is one-use, short-lived, and never
leaves the machine's WebView. A form post from a page the helper writes itself would keep it out of the address; it is
left out as it needs the web-session rule relaxed for a cross-site `POST` (call).

### 7.1a What a handed-over session may do (owner)

A handed-over session is the device's, not a browser's: **it may do anything its device token can do, on every page
under `/helper/`, and nothing more.** Device tokens are refused the Admin app's API and Change Password "so a stolen
token can't administer anything"; a full web session from a token would undo that. The pages under `/helper/` will
grow (Properties and Open are the likely next), so the limit is by what the token may do, not by page.

- **The mark.** The session carries the token it came from under the existing mark, `ApiTokens.SESSION_TOKEN`. So
  revoking the token (`DELETE /v1/auth/tokens/current`, Signed-in Devices' Revoke, a password change through
  `TokenUserListener`) closes it through `killOpenedSessions`, with no new code, and the Admin app's Signed In lists it
  as that device's session (`ApiTokens.openedBy`).
- **The API.** `TokenFilter` makes the caller of a marked session the token's: `Caller.token()` is that token, so
  device holds and everything else that reads the device behave as for the helper's own calls. Every route answers it
  as it would answer the token: the admin API `403 web-session-only` (`AdminFilter`) and `POST /v1/me/password`
  `403 web-session-only`. The exceptions are `DELETE /v1/session`, which a marked session may call to end itself, and
  the sign-in page's and the password reset's routes, which take it as any web session, so a sign-in there replaces
  it. The web-session rule still applies to it as to any cookie session (`Sec-Fetch-Site`, `Origin`,
  `X-Healdan-Client` on writes), since it is a cookie a page could be tricked into sending.
- **The pages (call, from the owner's rule).** `HelperPagesServlet` serves only marked sessions: an ordinary web session at `/helper/` is the same
  `401` as none, so the pages are reached only through the helper. It asks of the session's token what the API's
  web-session route asks (usable, and kept by its provider when a check is due), and closes a session whose token
  no longer works. `AppServlet`, `AdminAppServlet` and
  `SignInPageServlet` treat a marked session as no session (`WebSessionRoute.session` and `user` leave it out for
  them): `/app/` and `/admin/` redirect to `/signin/`, and `/signin/` shows the sign-in page.
- The history records the sign-in with the device's name, so the Audit Trail shows who opened what from where.

### 7.2 The session's life

One session per Save window. When the window closes, the page's last act is `DELETE /v1/session`; a window that dies
first leaves the session to CE's timeout and to the token's revocation. The WebView's cookies are kept in memory only
where the engine allows it (WKWebView's non-persistent store), so nothing of the session is on disk (call).

## 8. The helper's side

### 8.1 The window

`SavePageWindow`, an Avalonia `Window` holding a `NativeWebView` and nothing else, at the native Save window's size and
title ("Save to Healdan", or "Save as New Document"). `AppWindows.SaveNewAsync` opens it in place of `SaveWindow` when
the setting is on, the platform is macOS and the helper is signed in; it comes to the front and hands the focus back
as every helper window does (`IWindows`' contract). Its steps:

1. `POST /v1/auth/handover` with the helper's token.
2. Navigate to `<server>/api/v1/auth/handover/<code>?to=/helper/save`.
3. On the page's `ready` message, send it the request (§8.2).
4. On `save`, `local` or `cancel`, check the message (§8.3), close, and answer.

The native window opens instead, with a line in the helper's log saying why, when: the handover answers anything but
`201` (an older server answers `404`); the page hasn't said `ready` within 5 seconds of the window being made; the
navigation fails; or the WebView can't be made. The person sees at most a blank window for that long. Closing the
window by its red button is Cancel.

The WebView stays on the page: `NavigationStarted` cancels any address that isn't under `<server>/helper/` or the
handover's own, `NewWindowRequested` is refused, and a link to anywhere else opens in the default browser.

### 8.2 The bridge (call)

Text messages, each one JSON object with a `type`. The page sends with `invokeCSharpAction`; the helper sends by
calling `window.healdanHelper.receive(json)` with `InvokeScript`.

| From | Message | Meaning |
|---|---|---|
| page | `{ "type": "ready", "version": 1 }` | The page has loaded and set `window.healdanHelper.receive`. |
| helper | `{ "type": "request", "app", "name", "formats": […], "defaultFormat", "docNumber" }` | What `SaveNewRequest` holds: the office app, the starting name, the formats it can save in, and for Save as New Document the original's doc #. |
| page | `{ "type": "save", "folderId", "name", "format", "properties": {…} }` | Save was pressed. |
| page | `{ "type": "local" }` | Save to Local Computer… |
| page | `{ "type": "cancel" }` | Cancel, or Esc. |

In a browser with no helper (the browser specs, Vite's dev server) the page finds no `invokeCSharpAction`: it then
reads the request from its address's query (`?name=…&formats=odt,docx`) and writes its outgoing messages to
`window.healdanHelper.sent`, so a spec can read them. That path is for tests; it is reached only with a handed-over session, and
can do nothing the device's token couldn't.

### 8.3 What the helper trusts

The page is the server's, and the server already decides what the person may file, so the page is trusted as the
server is. The helper still checks what it acts on, in `Healdan.Helper.Core` so it is tested without a window
(`SavePageBridge`):

- A message counts only while the WebView's address is under `<server>/helper/`.
- `save`: `folderId` is a whole number; `format` is one of the request's formats; `name` goes through
  `SaveNewRequest.FinalName` and must pass `DocumentNames.Problem` and not be an offered extension alone; `properties`
  is an object. The temporary path is the helper's own (`WindowAnswers.TempPath`), never the page's. A `save` that
  fails any of these is logged, the page's window closes, and the native Save window opens instead, from the app's
  original request: the page has answered once and ended its session, so it can't be asked again. The page checks
  the name the same way first, so this is rare.
- A second `save`, `local` or `cancel` after the first is ignored.

### 8.4 The setting and the package

- *Superseded on 2026-12-14 by the helper pages spec §6.4: the setting is `serverPages`, on unless `false`.*
  `HelperSettings.SavePage` (`savePage` in `settings.json`), false unless set by hand. It has no place in the Settings
  window during the trial (call, agreed: a hidden setting).
- `Avalonia.Controls.WebView` 12.1.2 joins `Directory.Packages.props` and the app's project, with its notice in
  `THIRD-PARTY-NOTICES.txt` (`NoticesTests`). On Ubuntu the package is referenced but no `NativeWebView` is ever made,
  and the `.deb`'s `Depends` don't change; the Linux package job must still pass.

## 9. Tests

- **`healdan-api`:** the handover's two routes: a code works once, not twice, not after 60 seconds, and not once its
  token is revoked; the session is the token's person's, for a password account and a provider's; `to` outside
  `/helper/` falls back; revoking the token closes the session; no cookie session can ask for a code; the throttle.
  The redeem's refusals: a `cross-site` or `same-site` load, and a browser with a web session of its own, are `410`
  with the code unused. And the limit (§7.1a), one test for each: the admin API and Change Password refuse a
  handed-over session as they refuse its token; the sign-in page's routes take it, and a sign-in replaces it;
  `DELETE /v1/session` ends it; `Caller.token()` is its token; the
  web-session rule still binds it.
- **`healdan-web`:** `HelperPagesServletTest` on `AdminAppServletTest`'s pattern: served with a handed-over session,
  `401` with an ordinary web session and with none, never a redirect, its policy's text. `AppServletTest`,
  `AdminAppServletTest` and the sign-in page's servlet test each gain a case: a handed-over session is treated as
  none.
- **The app:** Vitest for the page (the pick-mode pane, the target rule, Save's enabling, the format select, Save as
  New Document's start, each outgoing message) with `fakeApi`; the moved parts' tests move with them, and the User
  app's keep passing unchanged.
- **Browser specs:** one spec for `/helper/save`, in a browser the spec signs in as the helper would (a device token,
  then the handover's two calls), through the test path of §8.2, on the smoke
  stack's matter, with the accessibility check the other apps' pages get.
- **The helper:** `SavePageBridge`'s checks and the fallback's decision in `Healdan.Helper.Core.Tests`; `ContractTests`
  for the new route. The window itself can't be driven headless (Avalonia's headless platform has no web engine), so
  it is checked by hand in §12.

## 10. Docs

In the same pull requests as the code: the Developer Guide's Desktop Clients (the page window, the bridge, the
setting), The Web App (the fourth app, `PlacesNav`'s modes, what moved) and API pages (the handover); `openapi.yaml`;
`healdan-web/CLAUDE.md`, `healdan-api/CLAUDE.md`, `clients/helper/CLAUDE.md` and `docker/CLAUDE.md` where they name
the build's executions. No manual page for users while it is a hidden trial. No upstream file is edited.

## 11. Order of work (call)

Each its own pull request to `master`; all of it is inert until the helper's setting is on.

1. The moves into `@healdan/shell` (§6.3), with no change in either app's behaviour.
2. The handover routes (§7), with their tests and the API docs.
3. The app and its servlet (§6), with its tests and browser spec.
4. The helper's window, bridge, setting and package (§8).

Then the owner's trial (§12) on a helper built from the branch, against a stack built from it.

## 12. Judging the trial (owner, from #383)

By hand on the owner's Mac, with the helper logging the time from the office app's request to the page's `ready`:

| What | How it is judged |
|---|---|
| How fast the window opens | The logged time, cold and warm, beside the native window's |
| Keyboard focus | From Word and from LibreOffice: the window takes the keyboard, Name is focused and selected, Tab order is sensible, Esc cancels, and the focus returns to the document on close |
| Sign-in | The window never shows a sign-in page; a revoked token falls back to the native window's path |
| Dark mode | The page follows the Mac's appearance, with no white flash while it loads |
| Memory | WebKit's processes with the window open and after it closes |
| The save itself | A document saved through the page is filed as one saved through the native window is |

The owner then decides which windows move (Save, Properties and Open are the likely ones), whether Ubuntu follows, and
whether a milestone spec for a release is written. Until then the native Save window stays the default and stays in
the code. *(Superseded on 2026-12-14: the page is the default on macOS, helper pages spec §6.4; the native window stays
in the code as its fallback.)*

### 12.1 The trial's result (2026-12-13)

The owner ran the checklist (the Developer Guide's Desktop Clients page, Trying the Save Page) on a Mac, first with a
Debug helper against a local stack over plain HTTP, then with the unsigned packaged app against a server with HTTPS
built from `master`. It was the first time the window ran in a real web view.

| What | What was found |
|---|---|
| How fast the window opens | 310 to 657 ms from the office app's request to `ready`, over some twenty opens; the first of a run is the slowest. Every window loads afresh, so there is no warm open apart from WebKit's processes already running |
| Keyboard focus | Passed from LibreOffice and Word (Excel and PowerPoint weren't looked at for it): Name focused and selected, Tab order sensible, Esc cancels; Esc in File Format's list and in the search box stays in the page |
| Sign-in | No sign-in page was ever shown. A token revoked while the window was open made the page say so, and Cancel still closed it; one revoked before a Save gave the native window and the helper's sign-in, and the page came back with the next Save after signing in |
| Dark mode | Passed |
| Memory | Passed by the owner's look in Activity Monitor; nothing of WebKit's was left on disk for the helper |
| The save itself | Filed from all four apps as through the native window, and the cycle after it (a second save's minor version, Save as New Version, Properties, the title and the footer) went on as before. Save as New Document started from the original's name and properties |

Also passed: Save to Local Computer, Cancel, Esc and the red button, a name with `/`, Reload refused once the page is
ready, a dragged file (WebKit attempted no load), no session left open and no device piling up, the fallback with
the server stopped (the native window within a third of a second of the refusal, with the keyboard in Name), and
`"savePage": false`. Not tried: a server without the handover routes, and one with them but without the page.
Nothing fell back that shouldn't have, and the helper logged no error.

What the trial changed or raised:

- A Save window's search starts on Matters (§6.2), on the page and in the native window.
- Adding the open matter to My Matters from the page is Healdan-Project/healdan#418.
- PowerPoint's title keeps the version it was saved at, as before the page (M3.5's known limit): Healdan-Project/healdan#419.
- A Debug helper with its files elsewhere can't run the whole checklist, which now says so.

The owner's decisions (2026-12-13): Properties and Open move to pages too (Healdan-Project/healdan#421), and Ubuntu
follows (Healdan-Project/healdan#422). Both are prerequisites for the helper's next release, as are adding the open
matter to My Matters from the Save page (Healdan-Project/healdan#418) and the panel in place of the menu-bar menu
(Healdan-Project/healdan#412). Until they're done the Save page stays behind its hidden setting. *(Superseded the
same day by the helper pages spec §2: the owner made the page the default first, before the others are done.)*

## 13. Left to the builder

- The app's file layout, its component names and its CSS, within the web apps' rules (React Aria only through
  `@healdan/ui`, shared parts' class names carry their names).
- `PlacesNav`'s exact props, so long as the User app's pane behaves as before.
- Whether the WebView's store can be made non-persistent on this package's WKWebView adapter; if it can't, the
  window deletes the session cookie on close.
