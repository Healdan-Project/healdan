# The helper's Properties and Open windows as server pages, and the pages as the default: design

- **Date:** 2026-12-13
- **Status:** designed with the owner on 2026-12-13, for Healdan-Project/healdan#421, with mockups in the browser, and
  read the same day by a builder check, which left nothing open and found three things wrong against the code, now
  corrected (the holder line, §4.1; versions by file version, §4.2; the missing page's case, §10). Built in five pull
  requests, merged in this order: #424 (the Save page the default), #425 (one window), #426 (the shell's shared parts),
  #427 (the web pages) and #428 (the helper's Open and Properties).
- **Follows:** the Save page's design, `docs/superpowers/specs/2026-12-12-helper-save-page-design.md` (cited below as
  "the Save page's design"), whose trial passed on 2026-12-13 (its §12.1). Everything that design settled holds here
  unless this one changes it: the handover, what a handed-over session may do (its §7.1a), the page app and its servlet,
  the web view's store, and the fallback.

**(owner)** marks what the owner decided, and **(call)** marks Claude's proposal.

## 1. Why

The owner wants the helper's server-data windows to look like the web apps and to follow the server (#383). The Save
page's trial answered whether a server page in the helper's web view is good enough to replace a native window: it is.
On the same day the owner decided that Properties and Open move to pages too, and that this, with #412 (the panel),
#418 (adding the open matter to My Matters) and #422 (the pages on Ubuntu), comes before the helper's next release.

The native Open window is about 460 lines of Avalonia on top of the shared browsing parts the Save window also uses, and
Properties about 150 on top of `PropertiesForm`. Both draw what the User app already draws: places, a document's
details and versions, and a properties form.

## 2. Goals

- **The pages are the default from now on (owner).** On macOS, Save to Healdan, Save as New Document, Properties and
  Open from Healdan open as server pages for everyone, with the native windows as the fallback. Save becomes the
  default first, before Properties and Open are built (§9).
- **One setting for all of them (owner).** A hidden off switch, on unless set to `false`, replaces `savePage`. It is
  for the owner and testers to get the native windows back, not something users see (§6.4).
- **Releases stay previews (owner)** until every piece is in and tested: the helper's 0.x releases and its `-dev` and
  `-rc` pre-releases, as now. Nothing in this design changes how releases are made.
- **Open from Healdan** as a page in the web apps' look, with the User app's left pane (owner, mockup choice A; §4).
- **Properties** as a page holding the User app's Edit Properties form alone (owner, mockup choice A; §5).
- **One window and one bridge for every page (owner, approach A; §3, §6).**
- The answer each route gives the office app is exactly today's (`WindowAnswers.Opened`, `Saved`, `Local`, `Cancel`),
  so the LibreOffice extension, the Office add-in and everything after the window are untouched.

## 3. Approaches

1. **One shared window and bridge for every page (chosen, owner).** The Save page's window and its rules become shared:
   the handover, which addresses the web view may load, ending the page's session, and the fallback exist once. Each
   page adds only its own request and the checks on its answers. The web side does the same: one bridge and three
   pages. It reworks the Save code that just passed its trial, so its tests and checklist must pass again; in return the
   security-sensitive parts exist once, and #422 moves one window to Ubuntu, not three.
2. **A window and a bridge per page.** Copies of `SavePageWindow` and `SavePageBridge` for Open and Properties. Save
   is untouched and each page starts sooner, but the navigation, session and fallback code exists three times, each fix
   is made three times, and #422 moves three windows.

Already ruled out by the Save page's design, for the same reasons: the helper carrying the page's API calls with its
token, and pages as routes of the User app.

## 4. The Open page

### 4.1 Layout (owner: mockup, Open as drawn, left pane choice A)

The native window's size, 1000 × 600 (minimum 820 × 440), titled "Open from Healdan":

```
+----------------------------------------------------------------------------------------------+
| Healdan   < > ^   [Documents v][ Search documents, or # and a doc number                    ] |  top bar
+--------------------+------------------------------------------------+------------------------+
| Checked Out to Me 2| Recent                                         | [thumb] Engagement     |
| RECENT             | Recent Documents                               |         letter.docx  ☆ |
|  > Documents       |------------------------------------------------| #10377 · v1.0 · 48 KB  |
|    Folders         | Title                 Doc #  Ver  Matter Edited|------------------------|
|    Clients         | Lease heads.docx      10412  1.4  2041.1 Today | [Properties][Versions 3]|
| RECENT MATTERS     |   Checked out to you                           | Client    Bramwell & Co|
|   2041.1 - Wareh.  | Rent schedule.xlsx    10398  2.0  2041.1 Yest. | Matter    1187.4 - ... |
| MY MATTERS         |#Engagement letter.docx 10377 1.0  1187.4 Dec 9#| Document Type  ...     |
|  > 2041.1 - Wareh. | Board minutes.pdf     10360  1.1  1187.4 Dec 8 | Author    J. Okafor    |
| MY FAVORITES       | Settlement offer.docx 10344  3.2  2041.2 Dec 5 | ...                    |
|  * Lease heads.docx|   Checked out to M. Lindqvist                  |                        |
|  * Correspondence  |                                                |                        |
+--------------------+------------------------------------------------+------------------------+
| Open from Local Computer...                          [ ] Open Read-Only   [ Cancel ] [ Open ] |
+----------------------------------------------------------------------------------------------+
```

- **Top bar:** as the Save page's: the mark and name, Back, Forward and Up, and the search with its scope, which starts
  on **Documents** here (Save's starts on Matters).
- **Left pane (owner, choice A):** `@healdan/shell`'s `PlacesNav` in pick mode with documents shown: **Checked Out to
  Me** with its count, above the sections as in the User app; **Recent** (Documents, Folders, Clients); **Recent
  Matters**; **My Matters** (each matter opens to its folders, as a tree); **My Favorites**, documents and folders. The
  page opens on Recent ▸ Documents. Recent ▸ Emails and the Trash are left out (call: Open opens office documents; an
  email found by search still opens, read-only, in the default app). No item menus, no drag and drop, no "+".
- **Middle:** the trail, the place's name with its favorite star when it's a folder, and its contents: Title (with a
  matter's client after it, and a held document's holder on a line under it in the native window's words, from
  `Holds.Text`, every case of it: "Checked out to you on <device>" for the person's own, "Checked out to you" for
  their own without a device, "Checked out to <name>" for someone else's, as the API never gives anyone but the holder
  the device, and "Locked by you" or "Locked by <name>" for a lock), Doc #, Version, Matter, Edited. Documents can be selected; folders, matters
  and clients open on a double-click or Enter. No New Folder (call: the native Open window has none).
- **Right:** the selected document's details, built from the User app's details panel without its buttons or its
  Access tab: the tinted header with the thumbnail, the name, its favorite star and `#doc · vversion · size`; then the
  **Properties** and **Versions** tabs. The tab chosen stays as the person left it while they choose other documents.
  With nothing selected the pane says "Choose a document to see its properties and versions."; with a folder selected,
  "Double-click to open it.", as the native window says.
- **Foot:** **Open from Local Computer…** (a link-style button, only when Word or LibreOffice asked; §4.3), then **Open
  Read-Only**, a checkbox, then `DialogButtons` with Cancel and **Open**.

### 4.2 Behaviour

What the native window does, and what the issue lists as missing from the Save page:

- **Opening.** Open is on when a document is selected and the server says it can be opened (`canOpen`). Open, Enter on
  a document's row, or a double-click on it, answers `open` (§6.3). Enter on a folder's, matter's or client's row goes
  into it, as a double-click does.
- **The doc # jump.** Typing `#10377` in the search box and Enter shows that document alone in the middle, selected,
  with its details; a version written after it (`#10377 v2`, `#10377.2`, the forms the User app's search box takes)
  is selected in Versions. The parser moves from the User app's `SearchBox` into `@healdan/shell` (§7). A number the
  server doesn't know says so in the middle, in the User app's words.
- **Recent ▸ Clients** switches the search's scope to Clients, on Open and on Save (the native windows do this because
  their Clients place lists nothing; the pages keep it for the person who reaches for the search next).
- **Enter as the default action.** In the search box Enter searches (or jumps); on a list row it opens the row; in a
  single-line field elsewhere it presses the default button when that is on (Open here, Save on the Save page and on
  Properties). A select, a textarea and a menu keep Enter for themselves.
- **Read-only.** The box is ticked and greyed when the document must open read-only, and the header says why, in the
  native window's words: an older version picked in Versions ("Older version: opens read-only"), a document the person
  may not edit ("Opens read-only: you can't edit this document"), or a file that opens in the Mac's default app
  (§4.3), with the native note under the thumbnail ("PDFs open read-only in the computer's default app. Turn on Healdan
  support in CoffeePDF to edit them there." or "Only office documents can be edited from here: this one opens
  read-only."). A document the server won't give the helper says "You can't open this document here", and Open stays
  off. Otherwise the box is the person's, and it keeps its state while they choose other documents.
- **Versions.** The User app's version list, without its menu: picking an older version marks it, and Open opens that
  version, read-only. The list holds rows that kept the file (a properties change, a move, a rename) as well as saves,
  so "older" is by **file version**: a row whose file version is the document's own is the current file, even when its
  version number is newer, as after a Properties save. The page sends a row's file version, and none when it is the
  document's.
- **Stars.** The details header's star and the middle's folder star add and remove favorites, as on the Save page.
- **Esc** is Cancel, unless something inside took it first (the search box, a list or menu), as on the Save page.

### 4.3 What only the helper knows

Which files open read-only depends on the helper's settings and the Mac: the app chosen for each kind, whether
LibreOffice or Microsoft Office is installed, and CoffeePDF's Healdan switch (`AppChooser.OpensReadOnly`). The page
can't work that out, so the request carries it: **`editable`**, the extensions (with their dot, lower case) whose new
copy opens for editing, which the helper computes when the window opens from `FileKinds.All`'s extensions and `.pdf`,
each through the chooser (call). The page treats any other extension as one that opens read-only. A window left open
while the person flips CoffeePDF's switch keeps the list it opened with; the cycle decides at the open itself, as now.

Whether the window was asked for by an app (`/v1/open-dialog`) or the menu (Open from Healdan…) is the request's
**`fromApp`**: Open from Local Computer… shows only with it.

## 5. The Properties page (owner: mockup choice A)

The native window's size, 440 × 600 (minimum 380 × 360), titled "Properties", for the document the office app has
open:

```
+--------------------------------------------+
| [W] Engagement letter.docx                 |
|     #10377 · v1.0 · 48 KB                  |
|                                            |
| Client              (read-only)            |
| Matter              (read-only)            |
| Document Type *     [ Engagement Letter v ]|
| Author              [ J. Okafor          ] |
| Description         [ ...                ] |
|                                            |
| <problem line>          [ Cancel ] [ Save ]|
+--------------------------------------------+
```

- **Header:** the file's kind icon, the name, and `#doc · vversion · size`, as the native window shows them.
- **The form** is the User app's Edit Properties form (`PropertiesForm` over `FieldsForm`), moved into
  `@healdan/shell` (§7): the fields the server lists for the document, Client and Matter read-only, required fields
  marked. It takes the focus in its first editable field.
- **Save** is off until something changes and every required field has a value. It sends only what changed (`PATCH
  /v1/documents/{n}/properties`); a `422` marks each refused field and the foot says "Healdan didn't take some of the
  values: see the fields marked."; any other refusal says what went wrong in the foot, in the page's own words for the
  problem, and the window stays (changed in review: this was "the server's detail", but the web apps never show the
  server's own text). On success the page answers `saved` (§6.3). **The page saves through the API itself** (call,
  from the issue's two options): the form already does exactly this in the User app, and the handed-over session may
  change only what the device token may, which is what the native window changes today.
- **Can't be changed.** When no field is editable (someone else has it checked out, or the person may not edit it), the
  fields are read-only, the native note shows ("These properties can't be changed now: you may not edit this document,
  or it's checked out to someone else."), and the one button is **Close**.
- **A document that can't be read** (gone, or no longer the person's to see) says so in the page's own words for the
  problem, with Close (changed in review: this was "the server's message", for the same reason).
- Cancel, Close, Esc and the red button answer `cancel`. No Versions tab, star or check-out line (owner, choice A over
  B): the Properties button asks about properties.

## 6. One window and one bridge

### 6.1 The helper's window (call, from approach A)

`SavePageWindow` becomes **`HelperPageWindow`**, which holds any page: it takes a **page** (§6.2), the API client, the
handover and the log, and does what `SavePageWindow` does today, unchanged in behaviour for Save: the handover's
address, WebKit's non-persistent store, the 5-second `ready` timer, the navigation rules, the browser rule, ending the
session on a close without an answer, and the fallback. Its title, size and log name come from the page.

`SavePageBridge` becomes **`HelperPageBridge`** in `Healdan.Helper.Core` with every rule that isn't Save's
(`HandOverAsync`, `HandoverAddress`, `MayNavigate`, `OpensInBrowser`, `Landed`, `OnPage`, `MayNavigateOnceReady`,
`EndSessionScript`, the timeouts, `Fallback`, `NativeWindowNext`, the message reading and its unescaping), and each page
has its own rules beside it. Two changes to the shared rules:

- **A window takes messages from its own page only.** `OnPage`, `MayNavigate` and `Landed` take the window's page path
  (`/helper/save`, `/helper/open`, `/helper/properties`), not all of `/helper/`: an Open window's web view loads only
  the handover's address and `/helper/open`, and a message counts only while the web view is there. The handover's `to`
  is the page's path (`HandoverAddress(server, code, page)`).
- **Log lines name the page:** `Save page not used: …` stays as it is, and the others are `Open page not used: …` and
  `Properties page not used: …`, as are their `ready in <n> ms` lines.

### 6.2 A page's rules (call)

Each page is a small type in `Healdan.Helper.Core.Ui` (`SavePage`, `OpenPage`, `PropertiesPage`, or one interface
with three implementations; the names are the builder's), holding:

- its path, the window's title, size and minimum size, and its log name;
- `RequestMessage()`, the `request` the helper sends on `ready`;
- `Read(message)`: the page's answer messages, each checked (§6.3), giving the window's answer or null;
- which of its messages are answers, so a refused one gives way to the native window (`GivesWay`, today's rule for a
  refused `save`): the page has answered and ended its session by then, so its window would be dead.

`SavePageBridgeTests` moves with the rules: the shared ones' tests to `HelperPageBridgeTests`, Save's to the Save page
type's, each test unchanged in what it asserts but for the path a message counts from.

### 6.3 The messages

Every page sends `{ "type": "ready", "version": 1 }` once loaded, and the helper answers with its `request`. Every page
may send `{ "type": "cancel" }`. The rest:

| Page | Helper's `request` | Page's answers | What the helper checks |
|---|---|---|---|
| Save | as today: `app`, `name`, `formats`, `defaultFormat`, `docNumber` | `save`, `local`, `cancel` | as today (the Save page's design §8.3) |
| Open | `fromApp` (boolean), `editable` (extensions, §4.3) | `{ "type": "open", "docNumber", "version", "readOnly" }`; `local` (only with `fromApp`); `cancel` | `docNumber` a whole number above 0; `version` null or a file version as the API writes one (§4.2); `readOnly` a boolean. A `version` means read-only whatever `readOnly` says. A `local` without `fromApp` is refused |
| Properties | `docNumber` | `{ "type": "saved" }`, `cancel` | nothing more: `saved` has no fields |

- **Open's answer.** The helper closes the window, answers the route `Opened` (or, from the menu, nothing), and opens the
  document through the cycle after the window has closed, as `AppWindows.OpenAsync` does for the native window today,
  log line and `LinkHandler.SayIfReadOnly` included. `readOnly: true` is honoured; `false` is only a request: the cycle
  checks out only what the server allows, and opens in the default app, read-only, what no office app edits.
- **Properties' answer.** `saved` answers the route `Saved`, which the office app takes as it does today. The page has
  already saved. The helper can't check that it did, and needn't: `Saved` only tells the app to refresh what it shows.
- A refused `open` gives way to the native Open window; a refused `save` to the native Save window, as today.

### 6.4 The setting

- **`HelperSettings.ServerPages`** (`serverPages` in `settings.json`), **true unless set to `false`** (owner). It
  replaces `SavePage`: a file that still has `"savePage"` has it ignored, as only the owner set it, and set it to on
  (call). It has no place in the Settings window (owner: the pages are the default; the switch is for testing).
- It is read at each window, as `savePage` is, so a change needs no restart, and only on macOS. Off macOS, and with it
  off, every window is the native one, with no handover asked for.
- Only `false` is written: with the pages on, the key is left out of the file (`ServerPagesInFile`), so a later
  release can still turn the pages off for everyone by changing the default (changed in review: the file once took
  `"serverPages": true` at its next save, which would have fixed the default in every file). A `settings.json` the
  helper can't read is never written over (`HelperSettings.Update`), so a typo in the hand edit loses no setting.

### 6.5 `AppWindows`

`SaveNewAsync`'s page path, with its `Hold`, `_starting` and switch to the native window, becomes one method used by
all three routes, keyed by the window's kind (`save`, `open`, `properties`), so a second request for a kind whose
window is open or on its way is brought up or cancelled, as today. `OpenAsync` (from the app and from the menu) and
`PropertiesAsync` take the page path when the setting is on, the platform is macOS and the helper is signed in, and fall
back to `OpenWindow` and `PropertiesWindow` with the same request otherwise. The Outlook email mode of the Save window
stays native, as the Save page's design decided.

**Only a page the server has (call, from review).** Helper and server are released apart, so a helper with these pages
meets servers without them. The handover's answer lists the helper pages the server serves (§8), and the page path
opens a page's window only when the list names it; otherwise the native window opens at once, logging
`<Page> page not used: the server has no <page> page`. A handover with no list, from a server built before this work,
serves the Save page alone; an empty list, from a server built without the helper pages, serves none (changed in
#427's review). So no one waits 5 seconds on a not-found page before every Open or Properties. The helper keeps the
list it was last given for 10 minutes and asks for no code for a page it leaves out meanwhile, and the server allows a
token 30 codes a minute in place of the Save page's 10, as each of the three pages asks for one (both from #428's
review).

## 7. What moves into `@healdan/shell`

On the pattern of the Save page's moves (its §6.3), each with its tests, the User app re-exporting what moved and its
behaviour unchanged:

- **The Edit Properties form**, `apps/user/src/details/PropertiesForm.tsx`, with what it needs from the User app's
  `frame/errors` and `actions/refresh`.
- **The details' parts Open needs:** the thumbnail (`DetailsPanel`'s `Thumbnail`), the read-only properties list
  (`Properties.tsx`, without its router link in pick use), and the version list (`Versions.tsx` and `versionGroups`),
  with a pick use that marks a version and has no menu.
- **The doc # parser** (`docReference` in `apps/user/src/search/SearchBox.tsx`).
- **`PlacesNav`'s pick mode gains documents:** Checked Out to Me with its count, Recent ▸ Documents, and documents in My
  Favorites, switched on by the caller (Open on, Save off). The User app's own Checked Out to Me entry, which is its
  pane's `before` today, may move in with it, so long as the User app's pane looks and behaves as before.

Within `apps/helper`, the Save page's toolbar, list and browse state become shared by Save and Open (Open's list adds the
Matter column, the holder line and selectable documents).

## 8. The web side

- **`apps/helper`** gains `/helper/open` and `/helper/properties`. `App.tsx` keeps picking the page by its path, with
  no router (call), and any other path stays the not-found page. `main.tsx`, which connects the bridge before the first
  draw only on the Save page's address today, does so on each page's address.
- **`bridge.ts`** becomes one bridge for all three pages: `ready`, the page's own request (each page's reader checks
  its fields, as `asRequest` does Save's), one answer at most, and the test path in a plain browser, which reads the
  request from the address (`?fromApp=1&editable=.docx%2C.xlsx`, `?docNumber=10377`) and keeps what it would send in
  `window.healdanHelper.sent`.
- Each page ends its session once it has answered (`save/session.ts`'s `sessionEnder`, shared), and on `pagehide`, as
  Save does.
- **One server change: the handover lists the pages (§6.5).** `POST /v1/auth/handover`'s answer gains `pages`, the
  paths under `/helper/` the server's helper app serves (`["/helper/save", "/helper/open", "/helper/properties"]`, or
  none when the server was built without its build, `-Dhealdan.web.skip=true`, whose pages answer `503`),
  in `openapi.yaml` and the API's docs, with `HandoverResourceTest` and the helper's `ContractTests` covering it.
  Nothing else changes: `HelperPagesServlet` already serves any path under `/helper/` to a handed-over session, the
  handover's `to` takes any `/helper/` path, and every API route the pages call (lists, a document, its properties, its
  versions, its thumbnail, search, the favorites, and Properties' `PATCH`) is one a device token may call, as the
  native windows call them today.

## 9. Order of work (call)

Each its own pull request to `master`, with its docs and tests:

1. **The Save page by default.** `serverPages`, on unless `false`, replacing `savePage`; the user manual's Saving to
   Healdan page and its picture show the page; the Developer Guide's "The Save Page, a Trial" and "Trying the Save
   Page" say it's the default; the checklist gains the two server cases the trial didn't try (§10).
2. **One window and one bridge,** helper only: `HelperPageWindow`, `HelperPageBridge`, the Save page's rules apart,
   `AppWindows`' page path by kind. No change in what Save does, so the Save checklist runs again on this one before a
   preview carries it.
3. **The moves into `@healdan/shell`** (§7), with no change in the User app's or the Save page's behaviour.
4. **The pages** `/helper/open` and `/helper/properties`, the shared bridge, Recent ▸ Clients and Enter on the Save
   page too, the browser specs.
5. **The helper's Open and Properties through the shared window,** their rules and tests, and the docs that describe
   them (§12).

Then the owner's trial of all three pages (§10), on a helper built from `master`.

## 10. Checking by hand

The Developer Guide's "Trying the Save Page" becomes **"Trying the Helper's Pages"**, one checklist with a part for each
page and these, which apply to all three:

- **Two server cases the Save page's trial skipped:** a server without the handover routes (the native window at
  once, with `<Page> page not used: the server answered 404`), and one with the routes but without the page. With no
  helper app at all the redeem lands on a `404`, and the person sees it for up to 5 seconds, then the native window
  (a server from between the handover routes and the Save page, for Save only). A server with the Save page but not
  the new pages answers the handover without `pages` (§6.5), so Open and Properties open their native windows at
  once, with `<Page> page not used: the server has no <page> page`, and Save still opens its page.
- `"serverPages": false` gives every native window, with no handover in the log.
- The keyboard, dark mode, memory, the revoked token and the session's end, as the Save page's trial judged them (its
  §12).

**Open:** from LibreOffice, Word, Excel, PowerPoint and the menu; the search starting on Documents; `#n` and `#n v2`;
Enter and double-click; Recent ▸ Clients; each read-only case (an older version, a document the person may not edit, a
PDF with CoffeePDF's switch off and on, a file for the default app); a document held on another computer, which then
gives the Checked Out on Another Computer window as the native window does; Open from Local Computer… from an app and
not from the menu.

**Properties:** from LibreOffice and Word; a change saved and shown in the app's title or footer as before; a refused
value marked on its field; a document checked out to someone else, read-only with Close.

## 11. Tests

- **The helper (`Healdan.Helper.Core.Tests`):** `HelperPageBridgeTests` (moved), with the page-path rule (an Open
  window ignores a message from `/helper/save`, and refuses to load it); each page's request and answer checks; the
  setting's default and its `false`; `AppWindowsTests` for the page path by kind (one window of a kind at a time, the
  hold across the switch, the fallback to each native window); `HelperPageHandoverTests` for a page the handover's
  `pages` leaves out giving no handover, so the native window opens with no page window, and a handover without
  `pages` meaning Save alone. `ContractTests` check
  `Handover`'s `pages`.
- **The app (Vitest):** the Open page (the pane with documents, the jump, the read-only rule from `editable`, each
  answer and its fields, Local only with `fromApp`), the Properties page (Save's enabling, a `422` on its fields, the
  read-only case, `saved` only after the `PATCH`), the shared bridge, and the Save page's new Recent ▸ Clients and
  Enter; the moved parts' tests move with them and the User app's keep passing unchanged.
- **Browser specs:** `helper-open.spec.ts` and `helper-properties.spec.ts`, on `helper-save.spec.ts`'s pattern (a
  device token, the handover, the test path, the smoke stack's matter, the accessibility check). Properties' spec reads
  the document's properties back through the API after `saved`.
- **`healdan-web`:** `HelperPagesServletTest` gains a case for `/helper/open`, served as `/helper/save` is.

## 12. Docs

In the pull request that changes what they describe (§9):

- **The user manual:** Saving to Healdan (step 1), Opening Documents' Open from Healdan and Editing and Versions'
  Properties (step 5): their text and pictures show the pages. The pictures use the demo firm's invented data, as the
  current ones do, never names from a real server.
- **The Developer Guide:** Desktop Clients ("The Helper's Pages" in place of "The Save Page, a Trial", the shared
  window and bridge, the messages, the setting, and the checklist of §10) and The Web App (the helper app's three
  pages and what moved into `@healdan/shell`).
- **The `CLAUDE.md` files:** `clients/helper/CLAUDE.md` (the Save page paragraph becomes the pages' paragraph),
  `healdan-web/CLAUDE.md` and `healdan-web/web/e2e/CLAUDE.md` (the new specs).
- No upstream file is edited. The API's docs and `openapi.yaml` gain the handover's `pages` (§8).

## 13. Left to the builder

- File and component names on both sides, within the web apps' rules (React Aria only through `@healdan/ui`) and the
  helper's (every rule in `Healdan.Helper.Core`, the window holding none).
- How the moved details parts take a pick use (props or small wrappers), so long as the User app's details panel looks
  and behaves as before.
- How `editable` is computed from `AppChooser`, so long as it gives what `OpensReadOnly` would for each extension.
- Whether the Open page's empty, loading and error states reuse the Save page's lines or the User app's, choosing the
  native window's words where it has them.
