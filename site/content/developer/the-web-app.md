---
title: The Web App
weight: 10
---

The User app is Healdan's browser app, served at `/app/`, the Admin app is the administrators' own, at `/admin/`,
Healdan's sign-in page is a third, small app at `/signin/`, and the helper's pages, which the Healdan Helper opens in a
window of its own, are a fourth, at `/helper/`.
This page is for working on them: how their source is laid out, how to run them against a local stack, how to add a
view, and the rules their code keeps. To build them and run their tests, see
[Building from Source](../building-from-source/#the-web-apps) and [Tests](../tests/#the-web-apps-tests). How the
server sends them and signs people in is in [How Healdan Extends LogicalDOC](../how-healdan-extends-logicaldoc/).

## The Workspace

The source is an npm workspace in `healdan-web/web`. React 19, TypeScript, Vite, React Aria Components, TanStack
Router and TanStack Query do the work, and every package version in `package.json` is exact.

| Folder | What's in it |
|---|---|
| `packages/api` | `@healdan/api`: the client for `/api/v1`, with its types generated from `healdan-api`'s `openapi.yaml` by `npm run generate`, and the admin API's from `openapi-admin.yaml`, exported as `adminPaths` and `adminComponents` (the generated files aren't committed). A change to a contract that breaks an app fails the type check |
| `packages/ui` | `@healdan/ui`: Healdan's components on React Aria Components, the left pane's parts (`NavPane`, `NavSection`, `NavList`, `NavEntry` and `NavNote`, which take the app's link, so the package needs no router), the look parts every app shares (`Notice`, a refusal's line in the danger text's red; `DialogButtons`, Cancel first and the action last, at the right; `PlainTable` and `TableBox`; `PageHead`; `Breadcrumbs`), the colour, type and spacing settings, the icons, and the string catalogue |
| `packages/shell` | `@healdan/shell`: what both apps need that asks the server or draws the frame's shared parts: `useApi`, the query client, the signed-out state, the error messages (`messageFor`), the frame every app draws (`FrameLayout`, with the narrow window's folding pane, and `TopBar`, which takes the app's brand link, search and controls), the person and Help menus, the mark, the pages for being signed out, an address that isn't secure and no access, the place queries, the properties form and the left pane's sections (`PlacesNav`; see [Places and Properties](#places-and-properties)), and in `access/` who can use a folder or a document, which both apps draw (the levels, `AccessRows` with its level picker, a `labelledBy` for a table its heading names, and an `AccessLimit` that greys what the parent doesn't allow, and Add Person or Group, whose two `Search`es take `(q, signal)` so a search nobody waits for is called off, and its pause, `TYPING_DELAY_MS`). It registers no router |
| `apps/user` | the User app: what its frame holds (its search, its left pane's own parts), its router and its views |
| `apps/admin` | `@healdan/admin`, the Admin app (see [The Admin App](#the-admin-app)) |
| `apps/signin` | `@healdan/signin`, the sign-in page (see [The Sign-In Page](#the-sign-in-page)) |
| `apps/helper` | `@healdan/helper`, the helper's pages (see [The Helper's Pages](#the-helpers-pages)) |
| `scripts` | the build's checks, with their own tests, run by Node's test runner |
| `e2e` | the browser tests ([Tests](../tests/#the-web-apps-tests)) |

Each app is a TypeScript program of its own: `npm run typecheck` runs `tsc -p .` over the packages, then
`tsc -p apps/user`, `tsc -p apps/admin`, `tsc -p apps/signin` and `tsc -p apps/helper`, as each app registers its own
router with TanStack Router, which one program can't hold twice. `npm run build` builds the four apps, into
`apps/user/dist/`, `apps/admin/dist/`, `apps/signin/dist/` and `apps/helper/dist/`.

## Running It Against a Local Stack

The app talks to the server on its own address, so run it beside a stack, such as the [development
stack](../development-stack/), and let Vite's dev server pass the server's addresses on:

```bash
cd healdan-web/web
npm ci --ignore-scripts
npm run generate
cd apps/user
HEALDAN_DEV_TARGET=http://127.0.0.1:8080 npm run dev -- --host 127.0.0.1    # the stack's address; that one is the default
```

Sign in at the stack's own address, `http://127.0.0.1:8080/signin/`, then open `http://127.0.0.1:5173/app/`. A
cookie belongs to a host name, not a port, so the dev server's page on the same host name is signed in too; one at
`localhost` isn't, as that's another host name. The dev server sends `/api` and `/signin` to the stack. The API's web-session route refuses a request whose `Origin` isn't the
server's own, so the dev server rewrites `Origin` to the stack's address. The app's own **Sign In**, after a sign-out,
reloads the dev server's page, which only the stack's `AppServlet` would send to the sign-in page: sign in at the stack
again. Pages the app links to that the proxy doesn't pass, such as the Admin app from the User app's dev server, are on
the stack's address.

The Admin app's dev server works the same way: run `npm run dev` in `apps/admin` and open `/admin/` at the address it
prints. It sends `/app` and `/signin` to the stack too. The sign-in page's own, in `apps/signin`, serves `/signin/` and
sends `/api` and `/app/notices.txt` (the credits' **Notices** link) to the stack, with `Origin` rewritten as the apps'
do, so you can work on the page against a running stack.

## Adding a View

1. Write the view in `apps/user/src/views/`. Take its data from the API client through `useApi()` and the queries
   in `queries.ts`, and its pieces from `@healdan/ui`.
2. Give it a route in `router.tsx`. The selected document's number, `?sel=`, is part of every address.
3. Add its words to the catalogue, and a left-pane entry if it needs one.
4. Test it in `views/`, with `renderApp(path, routes)` from `test/renderApp.tsx`, which renders the whole app at an
   address and answers from a small fake API, and `expectNoAxeViolations`. Add what the fake API doesn't answer to
   `test/fakeApi.ts`, typed from the contract.

The test helpers more than one app needs live in the packages: `@healdan/ui`'s `src/test/` (axe, the intersection
observer, list sizes, tooltips, `viewport.ts`, `slowAnswer.ts`, and `common.ts`'s `installCommonTestSetup()`, the resets
the User and Admin apps' and the packages' `setup.ts` call first; the sign-in page's keeps its own), `@healdan/shell`'s
(`frames.ts` for downloads' frames, `visibility.ts`), and `@healdan/api`'s (`fakeApi.ts`'s machinery, `fakeApiOf`, from
which each app's `fakeApi` is made with its own fixtures and default routes). An app's `test/` folder re-exports the
ones its tests use, so a test imports from its own app's `test/`: the Admin app's re-exports them all, and the User
app's all but `slowAnswer.ts`, `frames.ts` and `visibility.ts`, which its tests don't use yet. Add the re-export before
a test uses one. The browser specs' calls to the API from a signed-in page go through `e2e/helpers.ts`' `sessionApi`.

The router's types are registered (`router.tsx`), so `Link`, `navigate()` and the search hooks check each address's
parameters. Build an API path from data with `apiPath`, from `@healdan/api`, which encodes each value as one
segment: `` apiPath`/v1/folders/${id}/children` ``. The Admin app's screens are added as
[Adding a Screen](#adding-a-screen) says.

## Places and Properties

The User app's places and its properties form are `@healdan/shell`'s, for the helper's Save page to draw too (the
shared UI audit's step 4). The User app's files they came from re-export them, so its own imports didn't change.

- **The place queries** are in `packages/shell/src/queries.ts`: the person, a folder (`useFolder`), Recent Matters,
  My Matters, recent folders and clients, My Favorites, a document and its properties, a folder's form
  (`useFolderForm`) and everything it holds (`useFolderContents`), its subfolders (`fetchSubfolders`, page by page),
  and `createFolder`. The document queries are there too: `useRecentDocuments`, `useCheckouts`, `useVersions` and
  `useLookup`. Their keys are `shellKeys`, which the User app's `keys` take, so invalidating one refreshes
  what the shell asked. `places/favorite.ts` has `useFavorite`, a folder's or a document's star, and `search.ts`
  has `docReferenceOf`, which reads a doc # the person typed.
- **The properties form** is in `packages/shell/src/properties/`: `FieldsForm`, with `PropertyControl` for each field,
  `UserField` for a user property, `PropertyList`, `propertyDraft` and `propertyValue`, and the required fields' rules
  (`missingRequired`, `withUntickedAsNo`). `propertyValues.ts` also has the one client rule for a property limited to
  some Classes: `appliesTo` (a field shows when its `classes` is null or holds the Class) over `formClass` (the Class
  field's draft, or the answer's `classWhenBlank` while that is blank), and `shownFields`, a form's fields by the two.
  `shownAtOpening` is those of the Class the form opened with: a required field that comes in later isn't waited for,
  as the server may keep a value for it that the form isn't told of, and refuses a filing that has none. A yes-or-no
  limited to Classes is a list of None, Yes and No (`isYesNoList`), so that No can be sent over a kept Yes.
  `FieldsForm`, the helper's Save page, `DocumentProperties` and the Admin app all ask it. `PropertiesForm`, the Edit
  Properties form over `GET` and `PATCH /v1/documents/{n}/properties`, is there too, and with `FieldsForm`'s
  `submitWhenChanged` its Save stays off until a value differs from what the form opened with. The document details'
  parts are in `packages/shell/src/details/`: `Thumbnail`, `DocumentProperties` (its `locationLink` draws Location's
  folder as the app's own link) and `Versions` (its `onPick` makes a row one button that a click or Enter chooses and
  `selected` marks).
- **`PlacesNav`** (`packages/shell/src/places/PlacesNav.tsx`) is the left pane's sections: Recent, Recent Matters,
  My Matters as a tree that opens a matter to its folders, and My Favorites, on `@healdan/ui`'s `NavPane` and
  `Tree`. It takes the place shown (`current`, whose matter My Matters opens to), `onOpen` and an optional `link`;
  without one an entry is a button that calls `onOpen`. It has two modes:
  - **`browse`** is the User app's pane. What the app adds comes in through `browse`: Checked Out to Me before the
    sections and the Trash at the foot, the right-click menus around Recent Matters and My
    Favorites, each tree row's ⋯ and a folder's name that becomes a field, the tree's menu, rename, delete and drag
    and drop, and each favorite's entry. `frame/LeftPane.tsx` is that caller: it turns the address into `current`
    and draws the router's `Link`s.
  - **`pick`** lists only places to choose from: Recent's Folders and Clients, Recent Matters, My Matters and the
    folders of My Favorites, with no menus, rename, drag and drop, Checked Out to Me or Trash. With
    `documents` it also draws **Checked Out to Me**, with its count, above the sections (the place
    `{ kind: 'checkedOut' }`), Recent's **Documents** first in Recent (Emails stays out), and the documents among My
    Favorites, each of which opens the folder it is in, naming itself as the one to select there (the place's
    `select`, its doc #), which the Open page selects once the folder's list has it. The Open page turns `documents` on and the Save page leaves it off, and the User app's
    pane, in `browse`, ignores it.

  In either mode, `myMattersAction` is drawn beside My Matters' heading. Both callers give it
  `useAddMatterAction(folder)` (`places/myMatters.tsx`, with `useMyMattersChange`), a **+** that adds the folder's
  matter to My Matters when it isn't there yet, and nothing otherwise: the User app's pane for the folder open, the
  helper's Save page for the folder it saves into, else the folder or matter shown. Pressed from the keyboard, its
  focus goes to the matter's row once it's added. The Save page's answers wait for a **+** still on its way
  (`useMyMattersSettled`), as an answer ends the page's session and the helper closes the window.

## A Secure Address Only

Browsers send `Sec-Fetch-Site` only to a potentially trustworthy address (HTTPS, or the machine itself), and the
web-session route needs it, so at a plain `http://` address off the machine every call would be `401`. Each app's
`main.tsx` starts it through `@healdan/shell`'s `startApp(root, { secure, before, prepare })`, which checks
`window.isSecureContext` first and, without it, draws only `@healdan/shell`'s `InsecureAddress`, in the catalogue's words, before anything else asks the server. The page asks `GET /api/v1/server`
itself, with a plain `fetch` and no credentials (a public route, which the web-session rule never reaches), for
`secureAddress`, and with an `https://` one (`secureAddressOf` checks the scheme) offers **Open the Secure Address**,
that address with the page's path, query and fragment, shown under the button; with none, a failure or anything but
`https://`, it asks the person to get the address from their administrator. Only then does `startApp` call `prepare`,
which makes the app's client and what draws it, and it waits up to five seconds (`SERVER_INFO_WAIT_MS`) for the firm's
word for a matter before the first draw.
Nothing that runs as the app loads may need a secure context either: a drag's page token (`organising/rows.ts`) is made
with `crypto.getRandomValues`, as `crypto.randomUUID` exists only at a secure address.

## The Sign-In Page

`apps/signin` (`@healdan/signin`) is Healdan's own sign-in page, a third app beside the User app and the Admin app, at
`/signin/`. Every way into Healdan comes to it: the two apps when signed out, old links, M4's refused provider sign-ins
and the link in a reset email. The design is
`docs/superpowers/specs/2026-12-06-sign-in-page-design.md`.

- **Its source** is Vite and React, with `@healdan/ui`'s components, tokens and catalogue, `@healdan/api`'s types and
  `@healdan/shell`'s mark and secure-address lookup, and nothing that needs a session. It has no TanStack Query and
  no shared router: a small client over `fetch` for the five routes (see
  [The Sign-In Page's Routes](../api/#the-sign-in-pages-routes)), and plain history for its three addresses,
  `/signin/`, `/signin/forgot` and `/signin/new-password`. The forced change of a password that has to change is a
  step of `/signin/`, not an address, as it holds the password in memory. `healdan/no-app-imports-another` holds for
  it as for the others.
- **Its words** are a catalogue of its own, `apps/signin/src/strings/en-US.ts`, every key `signin.`, over the shared
  one, so the apps never download them.
- **Its servlet** is `SignInPageServlet` in `healdan-web` (`@WebServlet("/signin/*")`), on `BuiltAppServlet`, serving
  the build from the jar's `healdan/app/signin`. It's open to anyone, signed in or not. A page load with an open web
  session redirects to where the sign-in lands, as a path, so a bookmark or the Back button doesn't show the form.
  Unlike the apps' servlets it never forgets the return path, which the sign-in is about to follow. `/signin` with no
  slash redirects to `/signin/`.
- **Its policy** is the User app's with `frame-src 'none'` and `worker-src 'none'`, and `frame-ancestors 'none'`: it
  frames nothing and runs no worker.
- **Its build** is `npm run build`'s third output, `apps/signin/dist/`, which `healdan-web/pom.xml`'s
  `copy-signin-app` execution copies into the jar. `scripts/check-dist.mjs signin` fails on PDF.js or the Admin app's
  marker in it. With `-Dhealdan.web.skip=true` it's not built, and `/signin/` answers `503`.
- **No password is kept.** The page holds the password given at its form in memory only, to send it with the new one
  when the password has to change, and forgets it on **Cancel**, on leaving and once signed in. Nothing goes to the
  browser's storage, and a link's token, which is in the address's `#` fragment, is cleaned from the address once
  read.
- **An address that isn't secure** draws only `InsecureAddress`, with no form, as the apps do (see [A Secure Address
  Only](#a-secure-address-only)).

## The Helper's Pages

`apps/helper` (`@healdan/helper`) holds the pages of the server that the Healdan Helper opens in a web view of its own,
in place of a window it draws itself. There are three: **Save to Healdan** at `/helper/save`, where an office app's
new document is filed, and its properties; **Open from Healdan** at `/helper/open`, where a document is chosen to open;
and **Properties** at `/helper/properties`, a document's properties, edited and saved. The helper opens them by default
on macOS, and `"serverPages": false` in `settings.json` gives the native windows back (see
[The Helper's Pages](../desktop-clients/#the-helpers-pages)). The Save page's design is
`docs/superpowers/specs/2026-12-12-helper-save-page-design.md`; the Open and Properties pages and the browsing the Save
and Open pages share are in `docs/superpowers/specs/2026-12-13-helper-pages-design.md`.

- **Who is served.** `HelperPagesServlet` in `healdan-web` (`@WebServlet("/helper/*")`, on `BuiltAppServlet`) serves
  the build from the jar's `healdan/app/helper` only to a session the helper handed over (see [Handing a Device's
  Sign-In to a Web View](../api/#handing-a-devices-sign-in-to-a-web-view)). Anyone else, a person signed in to the
  User app included, gets a `401` of plain text, never the sign-in page: only the helper opens these pages, and it
  signs the web view in first. A handed-over session whose device token no longer works, as by its idle limit, gets
  the same `401`, and is closed, as the API closes it. The handed-over session may do only what the helper's device token may, so the page's
  calls are the token's. The User app and the Admin app send it to the sign-in page, which is shown to it as to
  someone signed out, and a sign-in there replaces it. Its policy is the User app's with `frame-src 'none'`,
  `worker-src 'none'` and `frame-ancestors 'none'`.
- **The Save page** is laid out as the helper's own Save window: the top bar with **Back**, **Forward**, **Up** and the
  search, the left pane's places in `PlacesNav`'s `pick` mode (see [Places and Properties](#places-and-properties)),
  with My Matters' **+** for the matter it saves into,
  what the place holds in the middle, **New Document Properties** on the right, built from the shell's properties
  parts, and at the foot **Save to Local Computer…**, a line saying why **Save** is off or where it saves, **Cancel**
  and **Save**. **Save** is off until the folder can take documents, its form has loaded, the document has a name the
  helper files and every required property has a value. The name rule is the helper's: it refuses a save whose name,
  once it has dropped an offered format's extension, is empty or an extension alone, holds `/`, `\` or a control
  character, or is longer than 255 characters with the format's extension, and opens its native Save window instead,
  which starts from the app's original request, losing the name and folder chosen on the page. The page checks the
  same rule, so that this is rare, in the helper's own words (`apps/helper/src/save/target.ts`), so a change to it is
  made in both.
- **The Open page** is laid out as the helper's own Open window: the top bar with **Back**, **Forward**, **Up** and the
  search, which starts on Documents and takes a doc # (`#1234`, `#1234 v2`) to that document, the left pane's places in
  `pick` mode with `documents` on, so that **Recent ▸ Documents** comes first and **Checked Out to Me** is there, the
  documents in the middle (with a Matter column, to be chosen from, not greyed; the list fits its width, Title taking what
  the other columns leave and each cutting its words short, and in a narrower window Edited goes, then Matter), and on
  the right the chosen document's **Details**: its thumbnail, `#12 · v1.0 · 21 KB` as on the Properties page,
  **Properties** and **Versions**. At the foot are **Open from Local Computer…** (only when the office app asked), **Open
  Read-Only**, **Cancel** and **Open**. A double-click or Enter on a row opens it too. A document
  opens read-only, whatever the box says, when it is an older version (a version that kept the document's file, as a
  properties-only save does, isn't older), when the person may not edit it, or when its kind isn't one the office app
  edits (the request's `editable` extensions): the box is then ticked and greyed, and the page says why, in the helper's
  own words. **Open** answers with the version to open, none for the document's own file.
- **The Properties page** is the form alone: a header with the document's icon and name and `#12 · v1.0 · 21 KB`, the
  shell's `PropertiesForm` (the User app's Edit Properties form), and the foot's **Cancel** and **Save**. **Save** is off
  until a value has changed and every required property has a value (one set to follow its folder has the folder's);
  meanwhile an empty required property says "This needs a value." under it, as a refused one says why. The page saves through the API itself, answers
  `saved`, says "Saved." in place of the form, so nothing saves twice while the helper closes the window, and ends its
  session; **Cancel**, **Close** and Esc answer `cancel`, though Esc does nothing while the save is
  on its way, which answers `saved` when it's done. A refusal that marks fields says so in
  the foot, in place of a toast. A document with nothing editable shows the read-only list with a note and **Close**
  alone, and one that can't be read, or a request with no document (a `docNumber` of 0 or below, or none), shows the
  problem and **Close**.
- **The bridge** (`src/bridge.ts`) is a few JSON messages, each with a `type`. The page sends with the web view's
  `window.invokeCSharpAction`, and the helper calls `window.healdanHelper.receive(json)`:

  | From | Message | Meaning |
  |---|---|---|
  | page | `{ "type": "ready", "version": 1 }` | The page has loaded and is listening (every page) |
  | helper | `{ "type": "request", "app", "name", "formats", "defaultFormat", "docNumber" }` | Save: the office app, the starting name, the formats it can save in, and for Save as New Document the original's doc # |
  | helper | `{ "type": "request", "fromApp", "editable" }` | Open: whether an office app asked, and the extensions (with their dot) it can edit |
  | helper | `{ "type": "request", "docNumber" }` | Properties: the document to show |
  | page | `{ "type": "save", "folderId", "name", "format", "properties" }` | **Save**: the folder, the name as typed (trimmed; the helper drops an offered format's extension), the format chosen and the properties that differ from the folder's own |
  | page | `{ "type": "open", "docNumber", "version", "readOnly" }` | **Open**: the document, the file version of the row picked in **Versions** or `null` for the document's own file, and whether to open it read-only |
  | page | `{ "type": "saved" }` | Properties' **Save** worked: the page has saved the values itself |
  | page | `{ "type": "local" }` | **Save to Local Computer…** or **Open from Local Computer…** |
  | page | `{ "type": "cancel" }` | **Cancel**, **Close** or Esc, from the moment the page is drawn |

  The page answers once: after `save`, `open`, `saved`, `local` or `cancel` it sends nothing more, and ends its own session with
  `DELETE /api/v1/session`, as the helper files with its token. The web view has to give the page
  `invokeCSharpAction` before the page's script runs, or the page takes the plain-browser path below and the helper
  never hears `ready`. The page sends `ready` as its script starts, before it waits for the firm's word for a matter,
  but not at an address that isn't secure, where it can't work: there the helper, hearing nothing, opens its own window.
- **In a plain browser** there's no `invokeCSharpAction`, so the page reads its request from the address's query and keeps what it would
  send in `window.healdanHelper.sent` (it sends no `ready`, which only the helper hears). Save takes `name`, `formats`
  apart by commas, and `app`, `defaultFormat` and `docNumber` if wanted; Open takes `fromApp=1` and `editable`, the
  extensions apart by commas; Properties takes `docNumber`. That's the path the browser specs,
  `e2e/helper-save.spec.ts`, `helper-open.spec.ts` and `helper-properties.spec.ts`, and Vite's dev server
  (`npm run dev` in `apps/helper`) take.
- **Two of the window's habits** it keeps: choosing **Recent ▸ Clients** switches the search to Clients, for the
  person who reaches for the search next, and Enter in a one-line field (**Name**, or a property's) presses **Save**
  when it's on, on the Save page and the Properties page. A list, a person's field and a date keep Enter for
  themselves, and on the Properties page no other Enter in the form submits it. The Save page's search never jumps to a doc #, by choice; the Open page's does.
- **What it doesn't do yet** that the helper's own windows do: their more particular words for a folder that takes no
  documents.
- **Its words** are a catalogue of its own, `apps/helper/src/strings/en-US.ts`, every key `helper.`, which keeps the
  helper's own wording where its window has it. **Its build** is `npm run build`'s fourth output, which
  `healdan-web/pom.xml`'s `copy-helper-app` copies into the jar, and `scripts/check-dist.mjs helper` fails on PDF.js
  or the Admin app's code in it.

### Opening the Save Page by Hand

To see the page in a browser against a stack on your own machine, sign in as the helper would, with a device token
and a handover code, then load the code's address within 60 seconds, in a private window or a browser that isn't
signed in to Healdan: a browser that holds a web session of its own gets the `410` page, and the code stays unused.

```bash
BASE=http://127.0.0.1:8080
TOKEN=$(curl -s -X POST "$BASE/api/v1/auth/tokens" -H 'Content-Type: application/json' \
  -d '{"username": "pnair", "password": "…", "name": "Save page by hand"}' | jq -r .token)
CODE=$(curl -s -X POST "$BASE/api/v1/auth/handover" -H "Authorization: Bearer $TOKEN" | jq -r .code)
echo "$BASE/api/v1/auth/handover/$CODE?to=%2Fhelper%2Fsave%3Fname%3DLetter%26formats%3Dodt%252Cdocx"
```

Open the address it prints. The page asks for a name of `Letter` and offers `odt` and `docx`. `to` is encoded once
for the address, and the comma between the formats twice (`%252C`), as `to` takes no comma: one lands on
`/helper/save` with nothing in its query, where the page has no name and says LibreOffice offered no formats. Once you
press **Save**, type `window.healdanHelper.sent` in the browser's console to see what the helper would get. Revoke the token
when you're done, which closes the page's session too:

```bash
curl -s -X DELETE "$BASE/api/v1/auth/tokens/current" -H "Authorization: Bearer $TOKEN"
```

## The Admin App

`apps/admin` is the Admin app, for members of the `admin` group, at `/admin/` (the design is
`docs/superpowers/specs/2026-11-18-admin-app-design.md`). The server sends its files to administrators only (see
[How Healdan Extends LogicalDOC](../how-healdan-extends-logicaldoc/#healdans-code)), and it calls the admin API
under `/api/v1/admin` (see the [API](../api/#the-admin-apps-routes)).

- **Its router** has the base path `/admin` (`ADMIN_BASE` in `addresses.ts`), and reads and writes an address's
  parameters with the shell's `parseSearch` and `stringifySearch`, as plain strings. A page reads only the parameters
  its route takes, so others in an address are ignored.
- **Its addresses** are listed in `addresses.ts` (the spec's section 6.3). LogicalDOC's `UrlRewriteFilter` isn't
  anchored at the start of a path, and a sign-in doesn't land on some return paths (`BrowserSignIn`, which keeps
  `login.jsp`'s rule: none with `/ace/`, `/sc/` or `/info` in it, or that ends in `/frontend`), so `addresses.test.ts`
  fails on an address, routed or listed, with a segment `login`, `setup`, `frontend`, `license`, `sessions`, `mobile`,
  `view`, `webform`, `sc` or `ace`, or one starting `info`, or that ends in a slash, `/admin/` apart.
- **Its words** are a catalogue of its own, over the shared one (see [The Catalogue](#the-catalogue)), so the User
  app never downloads them.
- **No PDF.js.** It previews no document, and its page's policy allows no worker (`worker-src 'none'`), so its build
  has none (see [The Dependency Rules](#the-dependency-rules)).
- **Its components** are `@healdan/ui`'s, which has some the User app doesn't use: `ProgressBar` (React Aria's, whose
  count, such as "212 of 412", is what a screen reader hears), `StatusDot` (a status always said in words, the dot only
  decoration), `GroupChip`, and `SearchPicker`, a field with rows under it: starting rows, then the server's answer once
  the typing pauses, from two characters (`minLength` sets fewer, as the Reindex dialog's matter search and folder
  filter take one), with the words it matched marked as text and an older answer dropped; `isDisabled` disables the
  field and every row, as a dialog holds while its change is on its way; and Enter in its field picks the row the
  arrow keys are on, or does nothing, never submitting a form around it. The
  arrow keys in its field reach every row, as the focus stays there, and while the rows hold more than their box shows,
  the box is a stop of its own, which Tab reaches after the field and the arrow keys scroll, so what it holds below
  isn't for a pointer alone (axe's `scrollable-region-focusable`); while it's a stop, and only then, it's a region named
  by the picker's field label and the heading over the rows together (`aria-labelledby` names both, so on a person's
  page "Add a Group Groups"), so it never repeats the name of the section it's in (axe's `landmark-unique`).
  `TextField` takes `multiline`, a `PickField` option an `icon` and `meta` (secondary text
  that is part of its name), and `Table` `selectionMode="none"`, for a list whose rows lead to a page: a click or Enter
  opens a row, and none draws as selected.
- **To test it,** `test/renderApp.tsx` renders the whole app at an address under `/admin`, answering from a small
  fake API in `test/fakeApi.ts`, and `test/axe.ts` gives `packages/ui`'s `expectNoAxeViolations`.

At an `/admin` address the server answers someone who isn't an administrator with a `403` and the User app's own
`index.html`. The User app's `main.tsx` checks the address before anything else (`startApp`'s `before`) and draws only `@healdan/shell`'s
`NoAdminAccess` there, "You don't have access to Healdan Admin.", with **Open Healdan**, a link to `/app/`: it asks the
server nothing, at a secure address or not.

The way in is the User app's person menu (`apps/user/src/frame/PersonMenu.tsx`): **Admin**, a link to `/admin/`, just
before **Sign Out**, offered when `useMe()` says `admin`. It's a link and no more, so none of the Admin app's
code is in the User app's build, and only the server decides who gets in.

An administrator's **Reindex**, on the User app's right-click menus, is the one place the User app calls admin routes
(`apps/user/src/actions/useReindex.tsx`, from `ReindexProvider` in `Frame`, as the menu that asked closes): the
preview, then the start, through the User app's own client and web session (`apps/user/src/adminApi.ts`'s
`adminPost`, typed from `adminPaths`). Only the admin contract's types come in, which the build drops, so
`check-dist.mjs` still finds none of the Admin app's catalogue in the User app's build. Its strings are the shared
catalogue's (`reindex.*`), and its toast's **View Progress** opens `/admin/search-index` in a new tab.

### The Frame

`frame/Frame.tsx` is the root route's component: `@healdan/shell`'s `FrameLayout` with the top bar (`TopBar.tsx`, on
the shell's `TopBar`), the left pane (`LeftPane.tsx`, on `@healdan/ui`'s `NavPane`) and `<main>` with the route's view,
the pane fixed at 232 pixels (`--left-width`, in `Frame.module.css`). Below 1,024 pixels (`useNarrow()`) the pane folds away behind the top bar's
**Navigation** button, as the User app's does: it opens over the main area, and following a link in it closes it, as
does Esc, which puts the focus back on the button (the shell's `openLayer` and `isInnermost`, so a menu in the pane
takes Esc first).

- **The top bar** has the mark, **Healdan** and the **Admin** tag, which link to the Dashboard; the find; the shell's
  `HelpMenu`, whose guide is `ADMIN_GUIDE`, the Admin Guide's [The Admin App](../../admin/the-admin-app/) (moving
  that page breaks Help's link); and the shell's `PersonMenu`, with one item of the Admin app's own, **Open
  Healdan**, a link to `/app/`, just before **Sign Out**, as the User app's has **Admin** there. The shell's
  menu has **Change Password…** in both apps, after the app's own first items, for an account with `hasPassword`: the
  shell's `ChangePassword` dialog (`POST /v1/me/password`), whose field refusals go under their fields in the
  server's words and anything else, a `429` included, at its top; on success it makes `shellKeys.devices` stale, as
  the change revoked every device token, and closes with a toast.
- **The find** (`FindBox.tsx`) is `@healdan/ui`'s `ComboBox`, as the User app's search box is. It asks
  `GET /v1/admin/find` once the typing has paused for 150 ms (`FIND_DELAY_MS`), from two characters, or a number of any
  length, as a client's is, sending at most 100 (`FIND_MAX`), and keeps the last answer on screen while the next comes.
  What's chosen opens where `DESTINATIONS` says for its kind: a client's page at `/admin/clients/{id}`, a matter's at
  `/admin/matters/{id}` and a person's at `/admin/users/{id}`, by the ids `FoundClient`, `FoundMatter` and
  `FoundPerson` carry, inside the app with the router (`ServerLink.tsx`'s `useFollow`). A hidden `role="status"` says
  "Nothing found." or the error.
- **An address no route has** is `views/NotFoundView.tsx`, in the frame, with **Go to the Dashboard**. A view that
  fails as it draws is `@healdan/shell`'s `RouteError`, both apps' `defaultErrorComponent`: the catalogue's message and
  Try Again, never the error's own text.

### Adding a Screen

`NAV`, in `frame/LeftPane.tsx`, is the left pane: the Dashboard, then the spec's groups in its order (Firm, People,
Storage, Search and Monitoring), each a heading from the catalogue and its `NavItem`s. A group with no items isn't
drawn, so the pane shows only the groups a shipped screen is in: Firm, with Clients, Matters and Workspace Templates;
People, with Users and Groups; Storage, with Stores and Backends; Search, with Search Index; and Monitoring, with
Errors, Server Log, Audit Trail and Background Jobs, so far. A screen joins when its phase ships:

1. Write the view in `views/`. Take its data through `useAdminQuery` (below), and its pieces from `@healdan/ui`.
2. Give it a route in `router.tsx`, a child of the root, at its path in `addresses.ts`' `routes`.
3. Add a `NavItem` to its group in `NAV`: `label`, an `admin.` key of the catalogue; `route`, typed `NavRoute`, the
   registered router's route ids, so only a routed path type-checks; `icon`; and, where something there can need
   attention, `count`, the attention codes whose counts its badge adds up from the Dashboard's answer, as **Backends**
   has `backend-unreachable`, **Errors** `errors`, and **Background Jobs** `job-failed` and `job-overdue`. The pane
   reads them with `useDashboardCounts` (`queries.ts`), only while an entry it
   shows has a `count`: the Dashboard's own query, under its key, asked as the frame loads and at each return to the
   window, with no timer of its own, so the counts come every 30 seconds only while the Dashboard or Errors is open
   and polls (the spec's section 7.2 keeps the 30-second asks to the Dashboard and running jobs; issue #336 added
   Errors). `aria-current="page"` marks
   the open entry:
   the Dashboard at `/` only, and any other at its address and the pages under it.
4. Point what should lead to it at it: the Dashboard's links, which the server gives (`AttentionItem.link` and
   `HealthTile.link`, from `healdan-core`'s `DashboardService.Screen`, null for an item or tile with no screen, as
   the disk's while storage backends are off), and the find's `DESTINATIONS`. The Dashboard's rows and tiles draw
   their links with `frame/ServerLink.tsx`: a plain click on a link to one of the app's own addresses
   (`appAddressOf`) opens it with the router, without a page load, and another of the server's pages, a click with a
   modifier or another button and a link with a `target` stay the browser's. An attention row's link takes its label
   from `NAV` by its path (`linkLabel`, through `screenAt`: the screen's name, or **Open**), so it follows by itself.
5. Add its words to the app's catalogue, and test it with `renderApp`, the fake API and `expectNoAxeViolations`.

### Asking the Server

`useAdminQuery(path, options)`, in `queries.ts`, makes every GET a screen asks. Its `path` is an admin route with a
JSON answer (`AdminGetPath`), and its query and answer are typed from `openapi-admin.yaml`. Its key is
`adminKey(path, query)`, `['admin', ...the segments after /v1/admin, the query]`, so `adminKeys.dashboard`,
`['admin', 'dashboard']`, covers the Dashboard and its Usage alike, and no key of the shell's is one of the app's.

| Option | What it does |
|---|---|
| `query` | the route's query parameters |
| `enabled` | `false` asks nothing, as for a find with nothing typed |
| `poll` | asks again every `POLL_MS`, 30 seconds, while the page is visible, never while it's hidden (`refetchIntervalInBackground: false`), and at each return to it however fresh the answer is (`ASK_ON_RETURN`) |
| `keepPrevious` | keeps the last answer on screen while a new question is asked, so a list doesn't blink while someone types |
| `staleTime` | TanStack Query's |

`useDashboard` and `useUsage` poll. The Dashboard's **Refresh** invalidates `adminKeys.dashboard`, which asks for both
again. Each part (`dashboard/`) draws its query through `PartState`: Loading, its own `ErrorPanel` with Try Again, or
what it shows, so a part that fails leaves the others whole. An attention code or a tile the app's catalogue doesn't
know, a newer server's, shows the server's own detail or name rather than failing.

### Refusals Are the App's

A screen never handles a `401` or a `403 admins-only` itself. `start`, in `main.tsx`, makes the app's one client, in `startApp`'s `prepare`, with
`guardApi(api, access, signedOut)` (`access.tsx`) where it makes the raw one, and hands it and `access` to `App`, which
gives it to `ServicesProvider`, so every `useApi()` gets it and nothing in the app can reach a client that isn't
guarded; the tests' `renderApp` does the same over the fake API. Its `get`, `getResponse` and `send` mark `access` at a
`403 admins-only` from any call, and once that or a `401` has come (the shell's signed-out state, which `createApi`
marks), no call is sent again: each throws the refusal, made in the browser. `url()` makes an address, not a call, so it
isn't guarded. `Frame` reads `useSignedOut()` and `useRefused()`, and draws `SignedOut` or `NoAdminAccess` in place of
the frame and every screen in it, which stops their polls; the guard stops a call already on its way and one an effect
makes as it goes. `access` never goes back: only a page load, which the server answers, lets someone in again. Any other
refusal or failure is the screen's own. `access.test.ts` has the cases.

### Forms, Lists and Refusals

What the screens from Phase 2 on share (the spec's section 7.2):

- **Messages in the app's words.** `App` wraps the router in `@healdan/shell`'s `MessagesProvider`, with the Admin app's
  catalogue (`problemLookup`, in `strings/index.ts`), so `useMessageFor()` says a problem in the Admin app's words, in
  its own screens and in the shell's shared components alike. Outside React, `messageFor(error, catalogue?)` does the
  same.
- **Refusals.** Every form and dialog says a refusal through `@healdan/shell`'s `useRefusalFor()` (`frame/refusals.ts`,
  which the Admin app's `strings/refusals.ts` re-exports): the rule's own
  sentence, which Healdan writes to be shown as it is, when the refusal carries one (the `detail` of a `409 refused`,
  of Sign-In's `provider-linked` and `not-linked`, or of Properties' `busy`, which says what held the change; or the
  `message` of a problem a check found, `MatterProblem` or `TemplateProblem`), drawn as text; otherwise the catalogue's
  message for the problem's code. A `422 validation` names its fields, which the form shows beside them, in the
  catalogue's words for each code (the shell's `fieldErrors`). The one exception is a Settings page's `422` and
  **Raise…**'s: each field's `detail` is a rule's sentence Healdan's settings services write to be shown beside it,
  so it's shown there, as text (`settings/checks.ts`' `fieldSentences`); a
  field the page draws no place for (one `SettingsPage` never asks `error` of while it draws) has its sentence above
  **Save**, as an alert, and a live region says the save was refused. Nothing
  else the server says is shown, and an ordinary `Error`'s message never is. `@healdan/shell`'s `Refusal` (which the
  Admin app's `forms/Refusal.tsx` re-exports) draws one, as an alert, on `@healdan/ui`'s `Notice`, from a `failure` (`useRefusalFor`) or from a sentence the screen has itself, and nothing when
  there's none: every form, dialog and question draws its refusal with it. `forms/Problems.tsx` draws the problems a
  screen finds before its button is pressed, or a test finds, each after the warning sign, with an optional line above
  them and what can put each right under it, and `framed` puts each in a box of its own, as New Matter's check does;
  a person's and a group's page draw with it the sentences of the actions the server would refuse.
- **A list's right-click menu** (issue #341) is a hook beside what it's for, such as `matters/useMatterMenu.tsx`, given
  the list's rows. It returns the Table's `contextMenu` and the `dialogs` its items open, which the screen draws beside
  the list. `lists/useRowMenu.tsx` has what they share: `useRowDialog`, the one dialog open, and `useReadAfresh`, for an
  action that needs more than its row has. The Errors list's, `monitoring/useErrorMenu.tsx`, opens no dialog. An item
  that deletes never sends the delete: it opens the question the page asks, a component both draw
  (`DeleteMatterDialog`, `DeleteTemplateDialog`, `DeleteStoreDialog`, `DeleteGroupDialog`, `DeleteUserDialog`,
  `RemoveBackendDialog`), read afresh first where its words count something. `lists/rowMenus.test.tsx` checks each menu,
  and that **Cancel** and Esc send no delete.
- **Headings, notes and tags** are `@healdan/ui`'s. `SectionHeading` is every heading below a page's title, in one of
  three looks: `section` for a part of a page, `panel` for a panel or a card, and `group`, small capitals, for a few
  facts together. `Note` is a small, quiet line, and `Tag` a word marking a row. A page's class gives them their place,
  never their type.
- **A setting** is `@healdan/ui`'s `SettingRow` in a `SettingsSection`, with `SettingNumber`, `SettingText`,
  `SettingList`, `SettingSwitch` or `SettingSelect` in it. A page that lays out its own label, as the message editor
  does, takes the bare boxes: `InputBox`, `TextAreaBox` and `SelectBox`.
- **A dialog holds while its change is on its way.** A dialog that makes or changes something greys out **Cancel**, and
  takes no Esc or click outside, until the answer comes: then it closes, or stays with the reason, so nothing is made
  that someone thought they had cancelled. `@healdan/shell`'s `Confirm` (which the Admin app's `dialogs/Confirm.tsx`
  re-exports), the question with the warning sign that a delete,
  Follow Parent, Apply to Subfolders and the Leave question use, does it, and so do the forms, such as `ClientDialog`,
  New Matter and the Workspace Editor's `FolderDialogs`.
- **Lists as high as their rows.** A list on a page that scrolls as a whole (the Stores and Backends lists, a Store's
  matters) takes its box's height from `lists/useRowsHeight(rows, shown)`: a heading and its rows, up to `shown` of
  them, plus the room a sideways scroll bar takes where the browser's takes any, so the bar never covers the last row.
  Its `boxRef` goes on the box around the `Table`. Such a list takes the page's width, never a form section's
  (`Storage.module.css`'s `.section`, 760 pixels), which is too narrow for the matter columns.
- **Paged lists.** `lists/usePagedList(path, query, pageSize, ids)` is a list that comes a page at a time, the Clients,
  Matters, Users, Groups and Errors lists and a group's members (whose `{id}` segment `ids` fills, the key holding the
  id as a number, so the members are under the group's own key): TanStack Query's infinite query over the route by
  `offset`, which keeps the last question's rows while a new filter or order loads and asks again at each return to
  the window (`ASK_ON_RETURN`), with the summary's `figuresAt`, and the Errors list's `errors`, from its last page.
- **Cursor lists.** `lists/useCursorList(path, query, pageSize)` is a list that comes by cursor, the Audit Trail and
  the Activity tabs: an infinite query by each answer's `nextCursor`, sent back as `cursor`, which keeps the last
  question's rows while a new one loads, asks again at each return to the window, as `usePagedList` does, and asks
  again each time it's shown (`refetchOnMount: 'always'`), however fresh its last answer; it gives the last page as
  the server gave it (`last`), and drops a row a later page gives again (`distinct`). The
  server reads each source only so far for a page, so a page can come back short, or empty, with a cursor: the list
  then asks for the next by itself, `FOLLOW_SHORT_PAGES` (3) pages in a row at most after the page that started the
  run, then stops, and `hasMore` offers the rest to **Show More**, which starts a run again. A full page, a null
  cursor or a failure ends a run. The Table's `loadMore`, as the list's end comes into view, is `loadMoreOnScroll`,
  which reads on only after a full page and never while a read has failed: a browser says the end is in view again
  each time the rows change, and a short list whose run has stopped has its end in view, so without that the list
  would read on over nothing, or ask a failing server again and again. `lists/useWords(q, send)` is such a list's
  words field: what's typed shows at once and goes into the address, trimmed, once the typing pauses
  (`TYPING_DELAY_MS`, 150 ms, in `@healdan/shell`'s `access/typing.ts`, which the app's `pickers/typing.ts`
  re-exports), and the field follows the address when something else changes
  it, as the left pane's entry does. `lists/useChosen(id)` holds what was picked for a filter, shown at once while the
  address, which names it by id, follows a moment later, so a picker doesn't wait for the address with its list open:
  the Matters list's Client and Owner and the Users list's Group.
- **Pickers.** Anything that can grow long is a search, `@healdan/ui`'s `PickField` asking as it's typed:
  `pickers/ClientPicker.tsx`, by a client's number or name (`useClientSearch`), and `pickers/PersonPicker.tsx`, whose
  `accounts` each caller chooses. `enabled` offers the people who can sign in, from `GET /v1/users`, for a field that
  makes someone an owner; `all` the admin find's people, those whose accounts are disabled marked **Disabled**, for a
  filter, as their matters stay theirs; `users` everyone the Users list lists, from `GET /v1/admin/users`, 20 at
  most, disabled accounts marked, for a filter whose person may be one of many who match, which the find's five would
  cap; and `users-and-deleted` those, then the deleted people the words find (`GET /v1/admin/users/deleted`), each
  marked **Deleted** under the username they had, for the Audit Trail's **Person** alone, as their rows stay theirs. No
  other field offers a deleted person: their old username may be a live account's now. `pickers/MatterPicker.tsx` finds a matter by its number, its name
  or its client's name, from `GET /v1/admin/matters`, 20 at most, each offered as `1001.1 – Charter Dispute` with its
  client's name beside it, for the Audit Trail's **Matter**. `pickers/GroupPicker.tsx` finds one group, for the Users
  list's Group filter.
  `pickers/GroupsField.tsx` is a list of groups that more are added to from a search (**Add a Group**, through
  `pickers/useGroupPicker`) and each removed from, the focus moving to the next Remove, or to the field after the
  last: New Store, a Store's **Who Can See It**, New User and a person's groups use it. An item can be `locked`, its
  reason said in place of its Remove, carry a `tag` or a `note`, and be `linked` to the group's page; `adding={false}`
  offers no group to add, as to a read-only account. Stores and templates are plain menus.
- **The Workspace Editor** is `workspace/`: `WorkspaceEditor.tsx` (the tree, the chosen folder's panels, the dialogs and
  the questions), `FolderTree.tsx`, `AccessPanel.tsx` (which draws `@healdan/shell`'s `AccessRows` and
  `AddPersonOrGroup`, from `packages/shell/src/access/`) with `EveryPermission.tsx`, `levels.ts` and `grants.ts` (thin
  wrappers over the shell's, for a folder's levels and the admin route's exact flags), `PropertiesPanel.tsx`,
  `SearchFolderPanel.tsx` and `FolderDialogs.tsx`, beside `queries.ts` (`workspaceKeys`), `tree.ts`, `text.ts` and
  `edits.ts`. Each panel tells the editor whether it's `clean`, `dirty` or
  `saving` (`edits.ts`' `useEditState`), which the questions before choosing another folder and before leaving the page
  read. While a panel saves, its fields are in a disabled `<fieldset>` (and `DatePicker` takes `isDisabled`, as React
  Aria's date segments aren't form controls), and it cancels the folder's queries before it writes the answer into the
  cache, so an answer asked for before the save can't land after it. A save sends back what the server gave: a row the
  server listed by its `groupId`, a person's own group included, and only a person added in the editor by `userId`, so a
  person whose account has gone doesn't stop the save; and a value left alone as the server's own `value`, only an
  edited one converted. `PropertiesPanel` draws and sends only the properties that apply to the folder's Class, and the
  server leaves the rest as the folder keeps them. A search folder's rule is `RuleFields` in `SearchFolderPanel.tsx`, which
  New Search Folder draws too, with its conditions in `RuleConditions.tsx` and what's sent of them, or wrong with them, in
  `conditions.ts`. The draft keeps everything as typed, and a refusal that names a condition is said beside it. The
  properties a rule can name come from `GET /v1/admin/search-folders/properties`. The owner's row on a matter's own folder
  is drawn at Full Access, locked, and sent with all 25 permissions, whatever the folder holds.
- **Leaving the page.** `workspace/LeavePageQuestion.tsx` holds the Leave question, which the Workspace Editor and a
  Store's page (over **Who Can See It**, whose `StoreAccessPanel` reports through the same `useEditState`) both draw:
  while anything is dirty or saving, TanStack Router's `useBlocker` (with `withResolver`) asks it before the page's path
  changes, by a link, the find, the crumb or Back, but not when a page's tab changes, which changes only the search;
  and a `beforeunload` handler has the browser ask before a reload or closing the tab, as `FilingProvider` does for
  uploads. Unsaved, it offers **Discard Changes**; saving, **Leave Page**. A page's own delete navigates with
  `ignoreBlocker: true`, as the change goes with what it deletes.
- **A page starts afresh.** A client's, a matter's, a template's, a Store's, a backend's, a person's and a group's page
  are keyed by its id, so Back or Forward between two pages of one route carries no dialog, tab or chosen folder over.
- **Stores** are `stores/`: `NewStoreDialog` (its **Backend** menu, the `offered` backends from `useBackends`, Original
  first, and a note that the Store will be made on Original when that read fails with anything but
  `503 storage-unavailable`), `RenameStoreDialog`, `StoreAccessPanel` (groups only, from `useGroupPicker`, which New
  Store shares, through `pickers/GroupsField`; a person's row already there is kept and can be removed; the rows that
  grant something but not Read, which it doesn't list, named under the list, as Save removes them) and
  `StoreStoragePanel`, beside `queries.ts` (`storeKeys`, under `['admin', 'stores']`, and `useStore`, `useStoreAccess`,
  `useStoreStorage`, `useDeletedStores` and `useSwitchPreview`) and `text.ts`. After a change, `storesChanged` asks for
  the Stores again (the list, the deleted ones, the Store's page and the Dashboard, and with `matters` the matters,
  clients and find too), never splicing an answer in, as a create answers only `{ id, name }`; `storeFilesChanged` does
  the same after a Store's files change place. The list's and a page's reads ask again at each return to the window,
  with no timer (`ASK_ON_RETURN`).
- **Storage** is `storage/`: `BackendDialog` (add and edit, Test first, the `secret-key-missing` question and **Make a
  New Key**), `RecoveryKeyDialog` (show, after its question, confirm, enter and history), `SwitchBackendDialog` (every
  backend, one not `offered` greyed out with why, the count from `switchPreview` before **Change Backend** is
  offered), `StorageSettingsForm` (the server's `limits`), and `StuckFiles.tsx`: `StuckFiles`, the inline list a
  Store's page draws, `StuckFilesDialog`, the same list in a window, for the files with no Store, and `useStuckRetry`,
  the retry both use. `queries.ts` has the shared reads (`storageKeys`, `useBackends`, `useBackend`, `useKeyEvents`,
  `useStorageSettings`, `useStuckFiles`), `backendsChanged` and `isStorageUnavailable`, for a
  `503 storage-unavailable`, which a screen says in words and doesn't retry; `text.ts` says a backend's kind, place,
  status and files. An S3 secret and a recovery key live only in a dialog's state and the request: never in the query
  cache, the address or the browser's storage. The admin catalogue holds the two problem codes only the admin API
  answers (`problems.storage-unavailable`, `problems.secret-key-missing`), and `strings.test.ts` allows a `problems.`
  key there only when the shared catalogue lacks it. `@healdan/ui`'s `TextField` takes `type: 'password'`,
  `autoComplete` (`off` or `new-password`, which turn spell checking off too) and `description`, `CheckField` and
  `SelectField` a `description` too, drawn under the box (the Path-Style Addressing and Encrypt notes, New Matter's next
  free number and its "no templates" note), and `RadioChoices` a choice `disabled`, each `description` tied to its
  control by `aria-describedby`, with the error's id after it when both show, a `TextField`'s even when it comes after
  the field first draws. `CheckField` also takes `describedBy`, the id of a line elsewhere on the page, read first, and
  `disabled`, a box greyed with `aria-disabled` that stays in the Tab order and as `checked` says, as the helper's Open
  Read-Only is when the Open page has decided, described by the details' line that says why. `BackendDialog` holds its fields in a disabled `<fieldset>` while Test is on its way, as while it saves, so
  what Test says is about the settings shown. A backend's page knows what keeps the backend (`stores`,
  `storesInTrash`, `inUse`), so its **Remove** opens, while anything does, a dialog that says what and how to free it,
  with only **Close**, and the question with **Remove** only when nothing does; the server's refusal still shows in
  that question, for a change made meanwhile. A Store's delete question names its backend when it isn't Original.
- **People** are `people/`, with `views/UsersView.tsx`, `UserView.tsx`, `GroupsView.tsx` and `GroupView.tsx`:
  `NewUserDialog`, `EditUserDialog` and `PersonFields` (the fields they share, a time zone found as it's typed among the
  options' `timeZones`, a language or time zone the options don't offer kept as it is, the server's email rule,
  `isEmail`, an `@` neither first nor last and no whitespace, control character or lone surrogate, and in Edit a field
  still holding what it opened with left unjudged, so a name blank then may stay blank and an email set elsewhere stays,
  as the server allows), `ResetPasswordDialog` and `TemporaryPassword.tsx` (`PasswordShown`: the password once, with
  **Copy**, or that it was emailed, or why it wasn't, in a dialog only **Done** closes, Esc and a click outside ignored,
  as it's the only showing), `GroupsEditor` (a person's groups, which reports through `useEditState`, so the page's
  Leave question covers it, and whose Save reads the groups again and sends them with what was added and removed
  here, so another administrator's change meanwhile stays), `DevicesPanel`, `CheckoutsPanel` (whose **Release** is the
  public `DELETE /v1/documents/{n}/checkout`, with `elsewhere` for the caller's own check-out held on a computer), `MembersPanel`, `AddMemberDialog` and `GroupDialogs` (New Group, Rename and Edit
  Description), beside `queries.ts` (`peopleKeys`, under `['admin', 'users']`, `peopleChanged` and `personChanged`),
  `groupQueries.ts` (`groupKeys`, under `['admin', 'groups']`, `groupChanged`, which asks every admin answer again as a
  group's name is in many, and `membersChanged`), `text.ts`, `groupText.ts` (the name checks and what a group's page and
  its members refuse, worked out as the server would) and `columns.tsx`. A temporary password lives only in its dialog's
  state, never in the query cache, the address or the browser's storage, and goes as the dialog closes. When New User
  can't read `GET /v1/admin/users/options`, it says so before its buttons, in a status region, with **Try Again**; once
  they come, the note goes and the focus moves to the Language menu they fill. Adding someone to `admin` asks as the
  change is sent, at **Create User**, a person's groups' **Save** and Add Member's **Add** (`AddAdminQuestion`), not as
  the group is picked: a question at the pick left React Aria's autocomplete pointing at an option that had gone. An
  action the server would refuse is greyed out, from the person's `refusals` or the group's facts, with the sentence
  under the actions, which the button's `aria-describedby` names (`Problem`'s `id`; a fixed group's one sentence
  describes both its Rename and its Delete). The server's own refusal still shows for a change made meanwhile, and on a
  person's page until a dialog opens or their status changes. After **Clear Sign-In Block**, which goes once the block
  is cleared, the focus moves to **Sign Out Everywhere**.
- **Monitoring** is `monitoring/`, with `views/ErrorsView.tsx`, `ServerLogView.tsx`, `AuditView.tsx` and
  `JobsView.tsx`, and the Activity tabs on a matter's and a person's page. A screen's filters, and the Errors screen's
  open fault, are in the address's search, never a path segment, so a log's name (`?log=DMS`) can't look like a file.
  - **Errors** (`errorQueries.ts`, `errorColumns.tsx`, `ErrorDetails.tsx`, `errorText.ts`): the paged list, 100 a time,
    with a row's details in a region of their own below it, as the list's rows keep their height; the open fault is
    `?id=`. **Mark Resolved** and **Reopen** are one button whose words follow the fault, so the focus stays on it, and
    `errorChanged` puts the answer in place and invalidates the list and the Dashboard's query, which the left pane's
    count reads. A `404` on either makes the fault's own query stale, so its details say it has gone, and the focus
    the button had goes to them. The list, the open fault and, through `useErrorCounts`, the Dashboard's query are
    asked every 30 seconds (`POLL_MS`) while the page is visible (issue #336).
  - **The Server Log** (`useLogLines.ts`, `LogLines.tsx`, `logQueries.ts`): `useLogLines(name, level, q)` reads the
    newest entries, then, while following, the page is visible and the person hasn't paused, what's new every
    `FOLLOW_MS` (3 seconds) from the last answer's `after`, at once again while an answer isn't `atEnd`, `QUICK_READS`
    (5) in a row at most; going back, a short answer not at the start is followed by another by itself, `EARLIER_RUN`
    (3) at most after the read that started the run, the first read or **Show Earlier**. Each request has its own
    `AbortController`, and a pause, the page hidden, leaving the page, or a new log, level or words cancels the one on
    its way and drops its answer. It keeps `MAX_KEPT` (1,000) entries, one per `position`: following drops the oldest
    while the box is at its end, and with the reader further up pauses instead (`pausedToKeep`), as **Show Earlier**
    past the cap does, so the lines being read stay; a new log or filter after such a pause follows again. A follow
    that fails waits twice as long each time (`FOLLOW_MS` × 2 to the failures in a row, `FOLLOW_MOST_MS`, a minute, at
    most), back to 3 seconds at the first answer, and one answered `400` or `404`, a position or a log the server no
    longer knows, ends the follow with `followLost`'s note, after which **Follow** starts afresh from the newest
    lines. `rolled` replaces the entries with the new file's, and its note goes once Show Earlier reads before it, on
    Follow, and once the new file's top leaves the kept entries. The session's view is kept with the log, level and
    words it's of, so the box never draws an old log's lines for a new one. **Download** is a button: `useDownload`
    (`download.ts`) first asks `GET /v1/admin/logs` through the guarded client, then sends the shared
    `launchDownload`'s frame to the log's file, and says under the filters, with `forms/Refusal`, what either refused
    (of the frame's, what Chromium and WebKit tell the page; Firefox tells it nothing), while a `401` or a
    `403 admins-only`, from the check or in the frame, is the app's own Signed Out or no-access page. The box
    (`LogLines`) is a named region that's a Tab stop, not a live region: at its end it keeps to its end, and further
    up the first entry in view keeps its place, so new lines never move the reader or take the focus.
  - **The Audit Trail** (`AuditList.tsx`, `AuditFilters.tsx`, `ActivityPanel.tsx`, `queries.ts`, `text.ts`): one list,
    the screen's and both Activity tabs', through `useCursorList`, 100 rows a time, with the browser's `zone`; every
    cell plain text, an administration row's changes after its detail, and a row's details in a region under the list,
    with **Open Document in Healdan** or **Open Folder in Healdan**, as no link is inside a row. A row with no `who`
    says "Not recorded" in its Who cell. **Export CSV** is a button through `useDownload`: `auditCheck` asks
    `GET /v1/admin/audit` with the same filters and `limit=1`, then the frame goes to `/api/v1/admin/audit/export`
    with the filters and `zone`, never `limit` or `cursor` (`auditExportHref`). **Refresh** (`useAuditRefresh`) reads
    the list again, held while it reads. Every change the app sends that succeeds makes the audit lists stale
    (`guardApi`'s `onChange`, which `main.tsx` gives `auditListsStale`), so a list on screen, or the next shown, has
    the change. An empty list still looking says how far back it has read, from the last page's `readBackTo` ("Nothing
    found back to …"), and a list with rows says it beside **Show More** ("Read back to …"); a visually hidden status
    says how a run of Show More ended. A person or a matter the address names by id is read through its page's query,
    and shown as "Person 7" when it can't be, and an address with a doc # and words keeps the doc # alone. An Activity
    tab is the list with `{ matterId }` or `{ userId }` fixed, Kind ticks of its own (a matter's Document, Folder and
    Administration), **From Date** and **To Date** (`DaysFilter`, which the screen shares, and which says when To Date
    is before From Date), **Refresh**, no export, and **Open in the Audit Trail**. A matter's Activity tab leaves the
    Workspace tab mounted, so moving to it raises no Leave question, and a person's page is **Overview** and
    **Activity**, the Overview kept mounted once opened, so a change to their groups survives a visit to Activity.
  - **Background Jobs** (`jobQueries.ts`, `jobText.ts`, `ScheduleDialog.tsx`, `useKeptFocus.ts`): a plain table of
    about fourteen rows with their buttons, in two groups, a failed run's error in a row of its own under its job's.
    `useJobs` asks again every 30 seconds while a job runs and the page is visible, once `SOON_MS` (2 seconds) after a
    Run Now or a Stop is answered, and at each return to the window. Run Now and Stop are separate buttons, so a poll
    that turns one into the other never leaves the wrong one under the focus, and `useKeptFocus` puts the focus, when
    the button that had it goes, on the button that says it follows it (`data-follows`: Stop after Run Now), else on
    the job's name, and back on a row's button after a dialog opened from it closes. A row's refusal stays only while
    the job is as it was when the button was pressed: a `409` or `404` makes the list stale and waits for its read
    (`jobsStale`) before the refusal shows, so the row shows the job as the refusal found it. The schedule dialog
    takes a whole number of seconds, minutes or hours, checked as the server checks it in seconds, or a cron
    expression, which only the server checks beyond its being typed.
  - **Their words and fixtures** are in sections of their own of the catalogue (`strings/en-US.ts`, the strings and the
    plurals) and of `test/fakeApi.ts`, one for Errors and the Server Log, one for the Audit Trail and the Activity
    tabs, and one for Background Jobs, each under a comment naming it, with each screen's routes in a function of its
    own (`errorRoutes`, `logRoutes`, `auditRoutes`, `jobRoutes`) that its tests spread, never in `defaultRoutes()`, so
    screens built side by side merge without a conflict.
- **The Search Index** is `views/SearchIndexView.tsx` and `index/`, at `/admin/search-index`, the open tab
  (`?tab=unreadable`, `?tab=waiting` or `?tab=history`; Couldn't Be Indexed without one) and the Reindex dialog in the address's search
  (`SearchIndexSearch`, `searchIndexSearch` in `addresses.ts`).
  - **The heading** (`useSearchIndex(poll, askedAt)`) draws the counts, the health and the Indexer's runs. It's asked
    every `INDEXER_POLL_MS` (5 seconds) while the Indexer runs (`indexerRunning`: `job.running`, or `runRefusal` set
    while `job.canRun` still says it could, the moment after a Run Now), once `SOON_MS` (2 seconds) after Run Indexer
    Now is answered, and every 30 seconds while a reindex is active, the page visible; as a run ends, `indexerEnded`
    asks for the tabs and the Dashboard. **Run Indexer Now** follows the server's `runRefusal`, not the job's `canRun`,
    greyed out with the sentence as its description, and its answer goes into the heading (`indexerAnswered`) before the
    counts, the tabs, the Dashboard and Background Jobs' list are read again; a refusal is said only while a new read
    shows the Indexer as it was.
  - **The reindexes** (`ReindexJobCard.tsx`): a card for each one waiting or running, from `useActiveReindexes` (`GET
    /v1/admin/reindex?active=true`, every `REINDEX_POLL_MS`, 5 seconds, while there's one and the page is visible), and
    for each that ended while the page was open (`useReindexEnds`), with **Close**, all by id, so a card keeps its
    place. A card says a reindex's `unreachable` ("9 on storage that couldn't be reached") and, while `failingSince` is
    set, that it makes no progress; `reindexChanged` also asks for Background Jobs' list and the Dashboard again. While
    there's one, the heading and the open tab are asked every 30 seconds (`POLL_MS`); `usePagedList` and `useCursorList`
    take a `{ poll }` for it. A reindex's end, Try Again, Skip and Run Indexer Now call `indexChanged`, which asks for
    the heading, the tabs, the reindexes and the Dashboard's query again. Cancel asks first (`dialogs/Confirm`), and
    `reindexChanged` puts its answer, or a start's, in the active list.
  - **Couldn't Be Indexed** (`FailedList.tsx`) is a plain table, as each row has buttons, through `usePagedList` (which
    now takes the three lists' paths and drops a row a later page repeats by `id` or `document.id`). Try Again holds its
    button and says the outcome in the row and a toast; Skip asks first. A `409` or `404` calls `countsStale`, which
    asks for the heading and the Dashboard only, so the row and the refusal said in it stay until the list's next read;
    a `503 storage-unreachable` shows the server's `detail`, which names the Store. A row with no doc # has both buttons
    greyed out, described by why. `useKeptFocus` takes `{ attribute, name, toNextRow }`, so the focus goes to the row
    that took a removed row's place. **Waiting** (`WaitingList.tsx`) and **History** (`IndexHistory.tsx`: the reindexes
    by offset, then the index's events through `useCursorList`, which polls only until Show More is pressed) follow. A
    table wider than its box is in `@healdan/ui`'s `TableBox` with a `name`, which while it scrolls sideways is a named region and a Tab
    stop ("Waiting (Scrolls Sideways)"), checked after each render and through a `ResizeObserver`, the vertical rule
    `SearchPicker` follows turned sideways. Each Couldn't Be Indexed row's line keeps the row as it was when its button
    was pressed, so it goes once a later read gives the row another reason or time. **Text Couldn't Be Read**
    (`UnreadableList.tsx`, issue #336) is the same kind of table with Try Again alone (`retryText`), its outcome
    `read`, `unreadable` or `failed` said in the row and a toast, its refusal through `FailedList`'s `RowRefusal`.
  - **The Reindex dialog** (`ReindexDialog.tsx`, `ReindexChoices.tsx`, `reindexQueries.ts`, `reindexText.ts`) is drawn
    by the page while the address has `reindex` (`documents`, `folder`, `matter`, `store` or `everything`), with `id`
    and, for a folder, `matter`, and keyed by them, so another address opens it afresh. `reindexHref(kind, id?,
    matter?)` writes the address for the openers: **Reindex** on a matter's page and, in a matter's Workspace Editor, on
    a folder below the top (`FolderAction` `'reindex'`), each a `ServerLink`, so opening it is a push and Back leaves
    it; **Reindex…** on the page pushes `reindex=matter`. Cancel, Esc and a start take the dialog's parameters out in
    place (`replace`), but for one the page's own **Reindex…** opened, which closes by stepping back
    (`router.history.back()`), so Back leaves no second Search Index behind; a dialog a link opened gives the focus,
    once it has closed, to the page's heading. Its choices are `ToggleButtons`, Tab landing on the checked one; Matter
    and Folder search with `SearchPicker`, Folder over the matter's tree (`GET /v1/admin/workspaces/{folderId}/tree`)
    with no count per folder; Documents parses what's typed itself (a doc # with its version, `10388.2`, as the
    document's) and sends only whole numbers, at most 1,000, drawing the first 1,000 and "… and N more"; its too-many
    sentence is `reindex.tooMany`, the shared catalogue's, for its own check and the server's `too-many` alike, as the
    shared `fields.too-many` is general. `useReindexPreview` asks `POST /v1/admin/reindex/preview` once a choice is
    complete, after a pause in typing, under `['admin', 'reindex-preview', scope]`, outside the reindexes' prefix, so a
    start's invalidation never asks a preview again; the last answer stays while the next comes, for the same choice
    only. The button follows the preview's `count` and `refusal`. While the start is on its way the dialog holds, its
    choices in a disabled fieldset and its search rows disabled.
  - **Their words and fixtures** are the `// Search Index` and `// Reindex dialog` sections of the catalogue and of
    `test/fakeApi.ts`, with `searchIndexRoutes` and `reindexRoutes`. `kindLabel` (`monitoring/text.ts`) gives a kind the
    catalogue lacks as the kind itself, so a new action never breaks the Audit Trail.
- **The last good answer stays.** The Users and Groups lists, a person's page, a group's page and the panels on them,
  the Monitoring screens and the Activity tabs, and a client's page, a Store's page and the Backends list, keep their last answer while a new read fails, with
  `people/StaleNote.tsx`, "Couldn't refresh this, so it shows what was read last." and **Try Again**, in place of the
  error that would take the page, and any dialog open on it, away; only a read that has never answered shows
  `ErrorPanel`. A `404` on a new read still shows the page's Not Found. The other older screens don't do this yet.
- **A group's id has a sign.** LogicalDOC's own groups have negative ids, `publisher`'s `-10000`, so the Admin app reads
  a group's id from an address with `groupIdFrom` (`addresses.ts`), which takes a minus sign, for a group's page, the
  Groups list's rows and the Users list's `group` parameter, and `groupHref` writes one as one segment. The shell's
  `idFrom`, which the User app shares, stays digits only.
- **One way to draw a fact and a count.** `facts/Fact.tsx`'s `Fact` draws a page's facts (a term and its value, in the
  page's `<dl>`), and `@healdan/ui`'s `formatCount` (in `format.ts`, which its `plural` uses too) writes every count,
  as "3,902", rather than an `Intl.NumberFormat` of the screen's own.
- **The focus when what had it goes.** `focus.ts`' `useFocusWhenGone(gone, target)` moves the focus to `target`, such
  as a section's heading with `tabIndex={-1}`, once `gone` turns true, and only when the focus was lost to the page's
  body (`focusLost()`, which a screen can ask itself), so focus the person has moved stays. After a Retry that leaves
  nothing stuck, it goes to the Files with No Store heading, or to a Store's Stuck Files heading, whose section then
  stays, saying none are stuck; after a Restore in Deleted Stores, to the next row's **Restore**, or the section's
  heading after the last. **Discard Changes** in Who Can See It and in a person's groups puts the focus on **Add a
  Group**. Once a device revoked, a check-out released or a member taken out has gone from its list, the focus goes to
  the list's heading.
- **A link the server gives,** such as the Dashboard's, goes through `frame/ServerLink.tsx` (see
  [Adding a Screen](#adding-a-screen)).

## Lists

A list of documents is `@healdan/ui`'s `Table`: React Aria's Table, virtualised so only the rows on screen are drawn,
with sortable headings and single or multiple selection. It passes Enter (or a double-click) out as `onOpen`, Space as
`onPreview`, F2 as `onRename`, and Delete or Backspace (the Mac's delete key) as `onDelete`, for the view to act on.
It takes those keys only from a row or its cells, so a field inside a row keeps them, and leaves them to the browser
with ⌘, Ctrl or Option held. A row whose `selectable` is false, such as a matter among a search's results, opens on a
click instead. So does a row whose `opensOnClick` is true, a folder among documents, though it selects as a document's
row does, with Shift- or ⌘-click, the arrows, Space and a right-click: the Table stops a plain press of the main button
on its way down to the row, so React Aria never selects it, and opens the row on the click. A touch or a pen is left to
React Aria, whose tap opens it. Pass `busy` while the rows shown are about to change, as `useListing`'s `isStale` says while a new order
loads: the old rows stay, and a screen reader waits for the new ones. Give it `loadMore` and `total`, and it calls `loadMore`
when the end of the loaded rows comes into view while fewer than `total` are loaded. A folder's list takes its rows
from `views/useListing.ts`, TanStack Query's infinite query over `GET /folders/{id}/children`, 100 at a time. Offset
pages shift when the folder changes between them, so it keeps one copy of a row a later page repeats.

Every list of documents takes its Title column from `views/listColumns.tsx`, whose cell ends with `HoldMarker`
(`actions/HoldMarker.tsx`) for a document whose `hold` isn't null: Check Out's pencil for a check-out, or the padlock for
a lock, in a `role="img"` span whose name and `title` are `holdLabel`'s: who has it and nothing more, such as "Checked
out by Priya Nair" or "Locked by you", with no time, computer or full stop. The span holds the icon alone, and no rule of
a hovered, focused or selected row changes it, so it never moves; a screen reader reads its name, and the details'
Check-Out Info has the rest. Only a held row asks who the person is (`useMe`), to tell their own holds from others'. The
Table colours a cell's icons `--hd-text-secondary`, and the row's own text colour on a selected row, so the marker meets
contrast in both themes. An icon that stands for a kind of item keeps its kind's colour (see
[Kind Colours](#kind-colours)) but on the accent fill of a selected row in a list that has the focus, where it takes the
text's colour too.

The virtualiser places the rows itself, so the Table needs a height: it fills a flex column, as the folder view's is.
jsdom has no IntersectionObserver, which notices the end of a list, so the tests' setup installs one that sees
nothing until a test calls `bringObservedIntoView()` from `test/intersection.ts`, as scrolling to the end would.
jsdom lays nothing out either, and with no size to go by React Aria's virtualiser draws every row a list holds, and
every cell of them again each time a row is added, so a test that pages a few hundred rows takes seconds.
`setListSize(1280, 680)` from `test/listSize.ts`, called before the render, gives the list a size: it then draws only
the rows in view, as in a browser, and the grid's `aria-rowcount` says how many it holds, its heading row included. The
setup takes the size away after each test. To reach a row further down, set the grid's `scrollTop` (a number past the
end stops at the end) and send it `fireEvent.scroll`. For 300 ms after a scroll React Aria lets no pointer event reach
the rows, so wait that long before a click on one. Both helpers are `packages/ui`'s, in its `src/test/`, and each app's
`test/` folder exports them again.

### Columns and Sorting

Each option below is one a list switches on; a bare `Table` behaves as before.

- **`resizing`** (`{ widths, onResizeEnd, onReset }`) wraps the table in React Aria's `ResizableTableContainer` and draws
  a `ColumnResizer` 24 pixels wide on each heading's edge, half of it over the next heading. The last heading's lies inside
  it, and narrows to 12 pixels on a heading under 106 wide, and on one lined up at the end, so it leaves more of the
  name to its sort. Widths are pixels by column id. Resizing fixes the column and
  those to its left, as React Aria does, and a double-click on the edge calls `onReset` for that column. Each column's
  `minWidth` is its least width. A layout wider than the list scrolls sideways. A heading's keyboard focus is then its
  name, a `tabIndex={-1}` span before the edge (React Aria's way for a heading with a resizer), where Enter and Space
  sort; the edge's slider is disabled and hidden from a screen reader except while a resize lasts.
- **The heading menu** opens when any of `onSort`, `resizing`, `choice` or `onResetColumns` is given: a right-click, or
  Shift+F10 or the menu key on a heading (`data-column-key`; Table's one `ContextMenu` takes a `{ row }` or `{ column }`
  subject). **`choice`** (`{ onMove, onHide, panel }`) adds **Move Left**, **Move Right**, **Hide** and **Choose Columns…**,
  and the **Columns** button, which open `panel` in a popover; **`onResetColumns`** adds **Reset Columns**, and
  **`relevance`** (`{ onSelect }`) adds **Sort by Relevance** while a sort is set. **Resize Column** starts the column's
  keyboard resize.
- **Dragging a heading** moves its column (not the first, Title on a list of documents) when `choice` is given, with a drag of its own type,
  `COLUMN_TYPE` (`application/x-healdan-column`), never `ROWS_TYPE`, so it can't drop on a row, a folder or the tree,
  and a row drag can't drop on the headings. It needs no React Aria drag and drop code, as the row drag doesn't. A
  heading that drags shows a grip beside its name while pointed at, drawn by `Table.module.css` alone, clear of the edges that resize.
- **`TableColumn.newestFirst`** makes the first click sort descending, for a date column.
- **`ColumnsPanel`** (`@healdan/ui`) is the panel's content: **Shown**, **More Columns**, **Always Shown** for the
  first column, and **Reset to Default**, each change applied at once. Only a shown column's tick box hides it: a click
  on the rest of its row chooses the column, by giving its tick box the focus, and the chosen column's row holds **Move
  Up** and **Move Down** (icon buttons) and a grip, as the row also drags. The buttons go with the row, so more clicks
  on the same spot go on moving the same column. Alt with the Up or Down key moves the focused column. A click anywhere
  on a row under **More Columns** shows its column (#434). Its two lists, with all of that, are `ColumnsChooser`
  (`@healdan/ui`: `shown`, `offered`, `onShow`, `onHide`, `onMove`; the chosen column is its own state), which the
  Admin app's list columns by Class draw too, without the panel's title, "For …" line or Reset. There
  `layout="page"` puts the lists side by side at full height, as **Shown, in This Order** and **Available**, and draws
  the same tick boxes as a × and a +. An offered column can
  have a `group`: those of one group, which must follow each other in `offered`, stand under its name in **More
  Columns**, as a `role="group"`. The folder list's seventeen built-in column ids, its standard five and their names
  are `@healdan/shell`'s `FOLDER_COLUMN_IDS`, `STANDARD_FOLDER_COLUMNS` and `folderColumnNames()`.

What every app's lists share is in `@healdan/shell`'s `lists/`; each app names its own kinds of list and columns:

- **`createColumnLayouts({ preferences, defaults, migrate? })`** makes an app's layouts, kept as `columns.<kind>` under the
  prefix of its preferences. A kind in `defaults` is one whose columns are chosen, and the first of its columns always
  shows and always comes first. Any other kind keeps its widths alone. A change made in another tab is drawn in this one
  (the browser's `storage` event), so neither tab's next change undoes the other's. Its `useListWidths(kind, columns)` and
  `useListColumns(kind, offered, forLabel)` give a list its Table's props.
- **`useTableWidths(layout)`**, **`useShownColumns(layout)`** and **`useTableChoice(layout, shown, names, forLabel)`** turn
  a layout into the Table's `resizing`, `choice` and `onResetColumns`.
- **`useBrowserSort`**, **`sortSearch`** and **`directionOf`** keep the sort of a list the browser sorts in the address. The
  app passes `keep`, which navigates, as the package has no router. `own` is undefined for a list whose own order is no
  column.
- **`shownSort(columns, address)`** is the address's sort, unless its column is hidden: then none, so the list is in its
  own order. Matters, Clients and Users use it.
- **`sortByKeys(rows, sort, keys)`** sorts rows by a key for each column, rows with no value last either way.

The Admin app's are `apps/admin/src/lists/`: `columnLayouts.ts` (the kinds, kept under `healdan.admin.columns.<kind>`;
`matters`, `users` and `clients` are chosen, the others keep widths) and `useListColumns.ts` (`useListColumns(kind,
offered)`, `useListWidths(kind, columns)` and `useListSort(columns, own, address)`). Stores, Backends and Workspace
Templates sort in the browser; Clients, Matters, Users and Groups by the server. Errors and the audit trail don't sort.
A group's members (`groupMembers`, `people/memberColumns.tsx`) sort by the server too, as they come 100 at a time, the
order in the panel's state, not the address, as their words are; their name is a link and Remove a button in a cell,
reached by the grid's arrow keys (React Aria's cells focus their first control). The stuck files (`stuckFiles`,
`storage/stuckColumns.tsx`) sort in the browser (`sortByKeys`), the order in state, as a Store's page's address has
its matters' `sort`; a selected row shows whole in a region below the list, as the audit trail's does.

The User app's layouts are `views/columnLayouts.ts`, one per kind of list, kept in this browser's `localStorage` under
`healdan.columns.<kind>` through `@healdan/shell`'s `readJson` and `keepJson`, each in `try`. The document kinds are
`folder`, `documents`, `all`, `emails`, `recentDocuments`, `recentEmails`, `checkedOut` and `beside`, the layout every
document list takes while the reading pane is docked; the others (`folders`, `matters`, `clients`, `recentFolders`,
`recentClients`, `trashMine`, `trashEveryone`, `trashRemoved`) keep widths only. A document kind's default columns are
its `DEFAULT_SHOWN` (`emails`' are Title, Doc #, Matter, From and Sent, and `recentEmails`' the same then Last Used),
and the columns it offers `offeredFor(kind)` in `views/listColumns.tsx`: every document column, in `OFFERED_ORDER`,
then Last Used for Recent's two kinds, or Computer and Checked Out for `checkedOut`. The value is
`{"v":1,"shown"?:[…],"widths":{…}}`: `shown` (column ids in order) is written only once someone has chosen columns, so a
layout of widths alone still gets the kind's defaults, a later release's included. A value that isn't that shape, or of
another version, reads as no layout; ids the kind doesn't offer are dropped, and Title goes first. `useColumnLayout(kind,
offered)` returns `shown`, `widths` and `resized`, `resetWidth`, `show`, `hide`, `move` and `reset`, and writes when a
change ends, not during a drag. The sort isn't kept: it's in the address.

A folder's list can start with its Class's columns (list columns by Class,
`docs/superpowers/specs/2026-12-21-columns-by-class-design.md`). `GET /v1/folders/{id}` answers `listColumns` (the
folder's `docClass` and that Class's `columns`, each `null` when it has none: a Store, a search folder or a Class on
Standard), and only that route does. `classLayout(listColumns, propertyColumns)` in `views/useListColumns.tsx` turns it
into an `OwnLayout` (`@healdan/shell`'s `lists/columnLayouts.ts`: `name` and `defaults`), which `useColumnLayout(kind,
offered, own?)` takes in place of the kind's own defaults and key. The layout is then kept as
`healdan.columns.folder.class.<the Class's word, URI-encoded>`, in the same shape, with `shown` absent until the person
chooses, so the firm's later change reaches them, and Reset to Default returns to the Class's columns. Columns the
folder doesn't offer are dropped, and a Class with no layout leaves `healdan.columns.folder` as it was. Beside the
docked reading pane the `beside` layout is used and no `OwnLayout` is given, and the other lists take none.

A folder's custom properties are columns of its list too (properties by Class,
`docs/superpowers/specs/2026-12-21-properties-by-class-design.md` §6). `FolderView` hands the folder's `propertyColumns`
to `useDocumentListColumns` as `properties`, which offers them after the built-in columns with the group **Properties**,
beside the reading pane too. `propertyColumn` in `views/propertyColumns.tsx` makes each a `TableColumn`: its id is the
server's, `p.` and the internal name, its heading the label, and its cell the row's `properties` value, drawn by type. A
date is a day, drawn with `formatDay` as the details draw it, as `formatDate` would move it by the time zone; a yes or no is
**Yes** or **No**; a number stands at the end of its cell; and a person is their name. A folder's row is blank. A kept
layout's `p.` id the folder doesn't offer is skipped and stays in storage, so under the `folder` key such a column shows
only in the folders, and the search folders, that offer it. The Admin app's `ListColumns` gives the chooser a Class's `propertyColumns` the same
way, in the group **Properties of** and the Class's name.

A list whose documents have any Class offers every property (property columns in mixed lists,
`docs/superpowers/specs/2026-12-24-property-columns-mixed-lists-design.md` §6): a search's three document scopes, Recent's
documents and emails, Checked Out to Me, a search folder and the page of one document.

- **`views/useAllPropertyColumns.ts`** asks `GET /v1/properties/columns?all=true` once for them all, and only a view that
  draws such a list asks. It gives `undefined` while they're asked for and when they can't be had. Nothing waits for it:
  the list draws its built-in columns until it answers. The view hands what it gives to `useDocumentListColumns` as
  `properties`, as a folder does its own.
- **The Classes' names.** A property limited to Classes carries `classes`, which the Columns panel draws beside its name:
  `@healdan/ui`'s `ColumnsChooser` takes a `note` for a column. The note describes the tick box and is the name's tooltip,
  and the tick box's accessible name stays the column's.
- **A search holds two lists of properties.** Its columns and its sort go by every one, from `useAllPropertyColumns`. Its
  filter rows, chips and counts go by the Classes ticked, from `usePropertyColumns` (see
  [Filters and the Right Region](#filters-and-the-right-region)).
- **A search folder** has no Class layout, so it uses the plain `folder` layout, which the folders whose Class has no
  layout share. It has no filter rows for properties, as the server ignores those filters there. When its answer has `more`,
  its rule finds more than the 1,000 it lists, and the count (`countText` in `views/Toolbar.tsx`) says "The newest 1,000 of
  more", or "7 of the newest 1,000" with a filter in use. When the count without the filter fails, it's "7 of the newest
  documents".
- **The page of one document** draws its row from the document's own cache entry. The answers to a check-out, a check-in, a
  release and a restore carry no `properties`, so they go into the cache through `showDocument` (`actions/refresh.ts`),
  which keeps the values the page had until the document is read again. Put any new change's answer there the same way.

A list the server sends whole (Recent, Checked Out to Me) sorts in the browser, by the server's rules, with `compareRows`
and `sortRows` in `views/compareRows.ts` (titles by file name ignoring case, doc #s as numbers, versions by major then
minor, Matter by client number then matter number, other text ignoring case, Author and Typist by the name shown, rows
with no value last either way, ties in the list's own order). `sortRows` takes the list's properties too, and sorts by one
through `propertyKey` in `views/comparePropertyValues.ts`, in the server's order for the property's type: text ignoring
case, a number by its amount, a date by its moment, **No** before **Yes**, and a person by the name shown. A paged list (a folder, a search, the Trash) sorts on the
server, by its columns: a folder and a document search by any document column, each column's id being the API's
`sort` (`sortColumns` in `views/useListing.ts`, which `SERVER_SORTS` in `views/listColumns.tsx` holds), a Folders,
Matters or Clients search by each of its columns but the Clients search's Matter (`hitColumns`, from `scopeSorts` in
`search/scopes.ts`), and the Trash by each of its columns (`trashSorts` in `actions/trash.ts`). Last Used, Computer
and Checked Out are only the one-page lists', which the browser sorts.

Class, Subclass, Typist, From, To and Sent are blank on a folder's row, as Doc # is, and From, To and Sent on a
document whose `email` is `null`. An address that names a sort without an order takes the column's first sort, as a
click does, a date's newest first (`addressDirection` in `views/useListColumns.tsx`), in every list. A property's
column is the exception: with no order it sorts ascending, a date's too (see below). Author, Class, Subclass, Typist,
From and To are drawn on one line (`TextCell` in `views/listColumns.tsx`), which ends in an ellipsis, with the whole
text as the cell's `title`, so a long To can be read by pointing at it.

A view takes its columns from `views/useListColumns.tsx`. `useDocumentListColumns(kind, { beside, serverSorted, own?,
properties? })` gives a list of documents its `columns` and the Table's `resizing`, `choice` (with the `ColumnsPanel`)
and `onResetColumns`, from its kind's layout, or from `beside`'s while `beside` is true (`useRegionKind(…) ===
'preview'`), so a change made beside the reading pane changes only that layout. `useListWidths(kind, columns)` gives a
list that isn't of documents its `resizing` and `onResetColumns`. Each keeps the props it hands the Table the same
objects while nothing in them changes, so a refetch (a return to the window) leaves the Columns panel open with its
focus. A list the browser sorts starts in its own order, which is a column (Last Used, newest first, for Recent's
documents, emails and folders; Checked Out for Checked Out to Me; Client for Recent Clients), and keeps another in the
address: `useBrowserSort(ids, own, address)` reads it and writes it with `replace`, leaving the address without one
when the list's own order is chosen again, and the routes' `validateSearch` keep only a column one of the route's lists
has (`sortSearch`; `/recent/$kind` takes any of `RECENT_SORTS`, and a list ignores a sort by a column it doesn't have).
Recent's and Checked Out's routes also keep any id of a property's form (`documentSortSearch`). While that property isn't
offered, or isn't known to be yet, the list is in its own order, whose arrow shows.

A folder (`folder`, a search folder too) and a search keep their sort in the address too, and take their columns with
`serverSorted: true`. Their sort is a `ListSort` (`views/useListing.ts`): a `SortColumn`, one of the built-in
columns, or a `PropertySort`, a property column's id. A folder's route keeps a column the server sorts by
(`isSortColumn`), or any id of a property's form (`isPropertySort`), as only the server's answer says which the list offers
and the list doesn't wait for it. A property's sort is always sent. The server answers one the list doesn't offer in its
usual order, and `isUnofferedSort` (`views/propertyColumns.tsx`) leaves its arrow out, in a folder and in a search, whose
line under the heading then reads "by relevance". An address with a property's sort and no order sorts ascending, a date's too, for the same reason; a click always
writes the order. The search's route keeps only a sort its scope takes (`isScopeSort` in `search/scopes.ts`, from
`scopeSorts(scope)`: every document column for a document scope, which takes any property's id too; `title` and `matter` for Folders, `matter` and
`client` for Matters, and `client` for Clients), as the API refuses any other with `400`. Each document scope of a
search is a kind of its own (`documents`, `all`, `emails`), and its Folders, Matters and Clients scopes take
`hitColumns(scope)` through `useListWidths`, each column sorting when its id is one of `scopeSorts(scope)` (the Matters
and Clients scopes' first column is `matter`, the sort's name). Those three start in the search's own order and have no
**Sort by Relevance**. A sorted document search passes the Table `relevance`, whose **Sort by Relevance** replaces the
address with one without `sort` and `order`.

## Keeping the Page Up to Date

The app has no push updates yet (M6's spec §16). Instead it asks again for what's on screen each time the person comes
back to its window, as well as after their own changes. The rules are in `@healdan/shell`'s `queryClient.ts`, whose
`createQueryClient` makes each app's one `QueryClient`:

- **An answer stays fresh for 30 seconds** (`staleTime`), so moving between views doesn't ask again, and a return asks
  again for what's on screen and older than that (TanStack Query's `refetchOnWindowFocus: true`).
- **A return asks again for what shows a document's state, however fresh the answer is.** A query that shows it carries
  `meta: ASK_ON_RETURN`: the document, its properties and versions and Recent (`queries.ts`), and a folder's list (`views/useListing.ts`). The return marks them stale (`invalidateQueries` with `refetchType: 'none'`)
  before it tells TanStack Query, which then asks for them as for any stale answer. A document opened in Excel through
  the helper is checked out a few seconds after the click, and saved to minutes later, so an answer from just before
  would show it free, or at its old version. A new query keeps to the 30 seconds unless it carries the same `meta`.
- **A return is the window getting the focus back, or a hidden tab showing again.** TanStack Query listens only for
  `visibilitychange`, which moving from Excel back to a browser window that stayed on screen doesn't fire.
  `createQueryClient` gives `focusManager.setEventListener` the app's own `listenForReturn`, which listens for the
  window's own `focus` too. The focus coming back to the page from a frame in it, an email's body, fires that as well,
  and is no return: the window's `blur` notes whether the focus went into an `<iframe>`. A tab's return fires both, and a
  request already under way isn't sent twice.
- **The person's own changes** call `invalidateDocumentLists` (`actions/refresh.ts`) when they're done, which asks again
  for the document, its properties and versions, the folders' lists, search results, Recent, My Favorites, Recent Matters
  and Recent Clients. A folder's rename that worked calls `invalidateFolderNames` instead, which asks again for what shows
  a folder's name: the folders, their lists and My Matters' subfolders, search results, My Favorites and the documents,
  whose views carry their folder's path. A refused one asks again for nothing.
- **Open in App** calls `markDocumentListsStale` instead, which marks the same as stale without asking now
  (`refetchType: 'none'`), but for My Matters' folders, which a tree with many open would ask for one by one: the
  helper's check-out comes later, so an answer now would stay fresh for 30 seconds and show the document free. The return
  to the window asks again for what's on screen, and so does any view moved to.
- **A failed refresh keeps what's shown.** `DetailsPanel` gives way to an error only when the document or its properties
  never answered, or the document is gone (`404`), so an open properties form keeps what's typed in it.

What shows a document's state but isn't asked again on every return:

| Query | Setting | Why |
|---|---|---|
| A search folder's list (`views/FolderView.tsx`) | `useListing`'s `searchFolder`, which leaves out `ASK_ON_RETURN` | Each page runs the folder's saved search on the server, as its counts do |
| A list scrolled past its first page (`askedOnReturn` in `queryClient.ts`) | Not marked stale on a return | A return would ask for every page it has, one after another |
| Search results and their counts (`search/useSearchResults.ts`) | `refetchOnWindowFocus: false` | Each page and each count runs the whole search on the server; a search is asked again when it's run again |
| An email's message, a picture and a PDF in Quick Look (`preview/`) | `refetchOnWindowFocus: false`, `staleTime: Infinity` | They're read once for each file version, and a new version has a key of its own |
| The left pane's Checked Out to Me count (`useCheckouts` in `queries.ts`) | No `ASK_ON_RETURN`; the view itself asks with `refetchOnWindowFocus: 'always'` (`useCheckouts({ live: true })`) | The count is on every page, and the list reads every document checked out to the person, each with its device's hold; it's asked again after the person's own changes, as every list is |

The first two are asked again on a return once their answer is over 30 seconds old, as everything else is. Thumbnails
aren't queries: each is an `<img>` addressed by its file version. A test comes back to the window with `comeBack()` from
`src/test/comeBack.ts`, which dispatches a `focus` event on `window`, and `settle()` gives what would be asked a moment
before the test checks it wasn't. `e2e/working.spec.ts` dispatches the same in both browsers after checking a document
out and saving to it through the API with a device token, each once the page has every answer it asked for: a return
while one is on its way is met by that answer, from before the change.

## Filters and the Right Region

A folder's filters are `?type=pdf&type=word&author=pnair&class=…&edited=7d` (or `from` and `to` as `2026-11-02`) in the
address: `filters/useFilters.ts` reads them (`readFilters` leaves out what the API would refuse, so a pasted address
never makes the list an error), counts them for the funnel's badge, and writes them back with `navigate`, replacing the
entry. The router's `parseSearch` and `stringifySearch` carry the repeated ones as lists, and each route that takes
filters adds `filterSearch` to its `validateSearch`. `filterParams` adds `zone`, the browser's IANA time zone
(`Intl.DateTimeFormat().resolvedOptions().timeZone`), which the server cuts Today and a range's days in, so they are the
days the list's dates show. `useListing` sends them with every page; `filters/useFacets.ts`
asks for the counts on their own (`GET /folders/{id}/children` with `facets`, `limit=1`) only while the panel is open,
and for the folder's count with no filters only while one is in use, which is the "7" of "3 of 7 documents".
The chips name Authors, clients and matters from the list's rows and the panel's options (`useAuthorNames`,
`useMatterNames`), and show a username or a number they have no name for. The panel takes the same client and matter
names for a ticked option its counts don't offer.

A folder's custom properties are filters too (`docs/superpowers/specs/2026-12-22-property-filters-design.md` §6).

- **The address** holds the API's own parameters, by column id: `?p.supplier=Northgate%20Paper&p.amount.min=500`.
  `parseSearch`'s `repeatedPattern` keeps every value of a repeated `p.<name>`, and the folder's route keeps the `p.` keys
  of the right form (`propertySearch`). What makes a value right (`filterKind`, the numbers', days' and lengths' checks) is
  `@healdan/shell`'s `properties/filterValues.ts`, which the Admin app's search folder conditions use too, and the range of
  days is `@healdan/ui`'s `DayRange`. `filters/propertyFilters.ts` reads them by form alone (`readPropertyFilters`), then
  `offeredFilters` keeps those the folder's `propertyColumns` offer, in the forms each one's kind takes, with the values
  the API accepts, and the first ten. The rest isn't sent and shows nowhere, and the next change to the filters drops it
  from the address.
- **The requests wait.** Only the folder's answer says which properties it offers. So while the address holds a `p.` key
  and the folder hasn't answered, `useFilters` says `waiting`, and the list, the counts and the unfiltered count aren't
  asked for. With no `p.` key they're asked for at once.
- **The panel** draws `PropertyFilterRows`, a `FilterRow` (`@healdan/ui`) for each property, which opens to a
  `CheckGroup`, a `TextField`, a `NumberRange` or Edit Date's `DayRange` (`filterKind`). The view holds which rows are
  open (`usePropertyRows`, which a folder and a search share, over `useOpenRows`: those with a filter each time the panel
  opens), as `useFacets` asks only for the open tick lists' counts, in the same request as the built-in ones.
- **What's typed** goes through `useTypedFilter`: sent once the typing pauses (`TYPING_DELAY_MS`) or at Enter, and not at
  all while it's no number or a range that ends before it starts, which the field says. A number may be typed with its
  thousands grouped, `2,000`, and is sent plain. **Clear All** empties the fields too, by `useFilters`' `clears`, as what
  wasn't sent isn't in the address.
- **A closed row and the chip** say the filter in short, by `summaryOf`. A property counts once on the funnel's badge.
  With ten set, the other rows open to a note in place of a control.

A search's filters by property are the same rows, address and chips, in the Documents, Emails and Docs & Emails scopes
(`docs/superpowers/specs/2026-12-23-property-search-filters-design.md` §6). What differs is where the properties come
from, as the Classes ticked in the address decide them.

- **The columns** come from `filters/usePropertyColumns.ts`, which asks `GET /v1/properties/columns` with those Classes,
  sorted. An answer is kept as any other is: once it's 30 seconds old it's asked for again, on the next visit or a return to
  the window, as the server ignores a filter by a property it no longer offers. Its `offered` is the answer for exactly those Classes, undefined while
  it's asked for: `useFilters` reads and sends by it. Its `shown` is that or the last answer: the rows and chips are drawn
  by it, with `useFilters`' `drawn` filters, so what is open or being typed stays as a Class is ticked.
- **The gate** is `waiting` again: while the address holds a `p.` key and `offered` is undefined, the results, their total
  and the counts aren't asked for. With no `p.` key the search never waits.
- **A change of Class keeps every `p.` key** (`byClass`), as the properties the next Classes offer aren't known yet. One
  whose Class isn't ticked is neither sent nor shown. Any other change drops the unoffered ones from the address.
- **When the columns can't be had** (`failed`), the search runs without the property filters, no rows are drawn, and the
  panel says so in the words it uses for the counts. If the address holds a `p.` key, a line above the list and the panel
  both say instead that the filters by property aren't applied (`filters.properties.notApplied`). The `p.` keys stay in the address for the next try, and only
  **Clear All** takes them out.
- **The page guard.** `useFilters` changes the address only while it's still the page the filters are of, as what was typed
  is sent when its panel closes, which may be because the page was left. Every search has one path, so the guard
  (`pageOf`) compares the words and the scope too, and a text typed just before another search never goes to it.
- **The line and the names.** `SearchView` hands the panel "Tick a Class to filter by its properties." as `note` while no
  Class is ticked and the answer's `limited` is true. With two or more ticked, `PropertyFilterRows`' `showClasses` puts a
  limited property's Classes beside its label, as `FilterRow`'s `labelNote`.

The Admin app's lists filter the same way. What both apps share:

- **`@healdan/ui`** has the look: `FiltersButton` (the funnel and its count), `FiltersPane` (the heading, the **×** and
  the scrolling body), `FiltersGroup`, `FiltersNote`, and `FilterChips` (`chips`, `onRemove(id)`, `onClear`, and
  `onEmpty` for the focus once the last chip goes). `daysText` words a range of days for a chip.
- **`@healdan/shell`** has the region beside a list, `SideRegion`, and its widths (`frame/sideWidths.ts`). An app with
  nothing else at the right takes the rest too: `FiltersProvider` once in its frame, then on a list `useFiltersBeside()`,
  a `FiltersFunnel`, and `FiltersBeside` around the list with the controls to draw in the pane. It keeps the width in
  the app's preferences, keeps the pane open from list to list, and draws it over the list in a narrow window.
- **The Admin app** lays the find box and the funnel out with `lists/ListFilters.tsx`' `ListTools`. A filter that takes
  several values is a repeated parameter, named in `router.tsx`' `REPEATED`, without which only its last value is kept.
  **Clear All** leaves the find box's words alone.

In the User app, the right of a list is one region (`frame/RightRegion.tsx`): `useRightRegion()` gives `show` (`'filters'`, `'details'`,
`'preview'` or null), `docked`, `open(kind)` and `close()`. Details are the default while a document is selected; the
funnel opens Filters over them, and a view opens the details again when a row is clicked with Filters showing. The
reading pane, once docked (`open('preview')`), is what `'details'` means until `close()` closes it, so the funnel's
Filters give way to it again at the next click on a row. A view renders
`RightRegionView` beside its list with what each kind shows, and the region isn't in the page at all when there's
nothing to show. The panel's groups are `@healdan/ui`'s `CheckGroup` and `RadioChoices`, and its dates `DatePicker`
(React Aria's, taking and giving days as `2026-11-02`). A search view offers the panel with `context="search"`, which
adds Client and Matter.

## Details and the \# Result

`details/DetailsPanel.tsx` is the region's details: `<DetailsPanel docNumber row version context />` asks for the
document, its properties, its versions and its links (`useDocument`, `useProperties`, `useVersions` and `useLinks` in
`queries.ts`; the list's row shows at once as the placeholder) and renders a fixed header, with the thumbnail, the name,
`# n · Version v · size` (`formatSize` in `@healdan/ui`), the actions as one `ButtonGroup` of icons (Preview, Open,
Download, Copy Link and, while the document is free, Check Out, from `useDocumentActions`), and a held document's
`HoldInfo`, with `CheckoutControls`' labelled Check In, Release…, Unlock or Unlock… inside its box, all in a tinted header; then `@healdan/ui`'s `Tabs`
(React Aria's tabs, drawn as the helper's segmented control): **Properties**, with **Edit Properties**, an icon, at its
top right, `Properties` or the form under it, and at its foot `details/Links.tsx`, and **Versions**, with `useVersions`'s
`total` in brackets once it's known, and **Access** (`access/AccessTab.tsx`). Only the selected tab's panel is drawn, except Properties while its form is open: `Tabs`' `keepMounted`
keeps it mounted, hidden and inert, so what's typed in it stays while the person looks at Versions. The tab is `details/DetailsTab.tsx`'s,
a context in the frame, so it stays as the person left it while each document's panel comes and goes, and a page
load starts on Properties; a `version` (a `#` that named one) switches it to Versions, and the filing tray's **Edit**
to Properties. A search view passes
`context="search"`, which adds Location, linking to `/app/folders/<id>`. The panel never reads a file: the thumbnail
is an `<img>` on `/api/v1/documents/{n}/thumbnail`, which the web session's cookie goes with, and an icon of the
file's kind (`@healdan/ui`'s `kindIcons.ts`) shows when there's none or the person can't open the document. Properties come from the
list the server gives, by name; an email's From, To, Sent and Received show when any of them has a value, as the
server fills them from the message and the browser never parses a file. **Preview** opens Quick Look (see Previews,
below), as a click on the thumbnail does, which is no Tab stop, and **Copy Link** (`actions/copyLink.ts`) writes `location.origin + '/app/doc/' + n` with the Clipboard API
and shows a Toast, either way. The other actions are in "Working with a Document", next.

`details/Links.tsx` is the Properties tab's **Links ({n})** section (`GET /v1/documents/{n}/links`, one page of 200
under `['documents', n, 'links']`, so whatever asks a document's state again asks its links too), drawn only when the
document has a link the person can see, with a line saying how many are shown when the total is more. Each row's name
opens the other document at `/app/doc/n`, and its Remove, for `canRemove`, opens `details/ConfirmRemoveLink.tsx`, which
holds while its request is on its way, as Restore's question does. Done, the row leaves the cached page at once and
both documents' links and messages are asked again; a `404` closes the question with a toast and asks the list again.
Once the row has gone, the focus takes its place, the first row if it had already left the list, and with no row left
goes to `onEmpty`: `DetailsPanel` gives Edit Properties, or the Properties tab while that's greyed out.

`/app/doc/10388`, `/app/doc/10388.2` and the other forms of the lookup are `views/DocResult.tsx`: it asks
`GET /v1/lookup?q=%2310388.2` and shows a list of that one document (`useDocumentListColumns('documents', …)`, a
Documents search's layout, with no sort), selected, with its details beside it on the Versions tab and the named
version marked. `useSelection` takes the number from the address on this route. A `404` shows "No document # 10388 that you can see.", the same for a
document that isn't there and one that can't be read, and says only the number as typed; a `400` shows the not-found
view.

**Who can use a document or a folder** is `access/` (user app gaps spec §9.6). `AccessTab.tsx` is the details' third
tab: `AccessLists.tsx`'s **From the Folder {name}** (the folder's rows, at a folder's levels) and **Exceptions for
This Document** (at a document's), or **None**, each table named by its heading, and **Change…** for `canChange`.
`AccessProvider.tsx`, in `Frame`, draws the one dialog that Change…, **Permissions…** in More and a document's menu,
and a folder's and a matter's menus (`usePermissionsAction`, for a folder of kind `matter` or `folder`, never a Store or a search folder) open,
through `useAccess().open(...)`. `AccessDialog.tsx` reads the item again as it opens (`queries.ts`' `fresh`,
`['folders', id, 'access']` or `['documents', n, 'access']`), so a change is made to what the server has now. A
document's dialog edits only the exceptions; a folder's shows its rows, or those it follows with **Set Own
Permissions**, and **Follow {parent}**, the parent being `useFolder(id).path`'s last but one, as the access view
doesn't name it. Below a matter's own folder the parent's rows (`parentRows`) bound it: a level is allowed only when
the parent's row for that same group or person holds all its permissions, and the finder greys out anyone the parent
has no row for. A save is sent once at a time; its answer becomes the item's access, the folder's listing or the
document's state is asked again, a toast says it's saved and the dialog closes. A `409` shows its `detail` in an alert
and the dialog keeps its changes. Without `canChange` the dialog has no controls, only **Close**.

## Working with a Document

`actions/` holds what a person does to a document, and every place that offers it goes through it.

- **`launch.ts`** is the one place the page goes to an address. `launch` clicks a transient `<a>`, so a `healdan:`
  link goes to the helper without leaving the page. `launchDownload`, which both apps share from `@healdan/shell`
  (`packages/shell/src/download.ts`) and `launch.ts` re-exports, sends a hidden `<iframe>` to a file's address: a
  plain navigation the web session carries, which the answer's own `Content-Disposition` makes a download and names.
  No script reads the bytes, and no blob is made. A `401` in the frame goes to its `onSignedOut`, and any other
  refusal to its `onRefused` when the app gives one, or else to a toast. jsdom can't navigate, so `test/setup.ts`
  replaces both with mocks for every test, and a test that cares imports them and reads their calls.
  - **A download is never a link with the `download` attribute, in either app.** WebKit, Safari's included, sends such
    a link's request with the session's cookie but with no `Sec-Fetch-Site`, `Sec-Fetch-Mode` or `Sec-Fetch-Dest`
    header, so the web session's route refuses it (`401`, see [Two Ways In](../api/#two-ways-in)) and Safari saves the
    refusal under the file's name. Chromium and Firefox send the headers. Without the attribute a link's navigation
    carries them in every browser, but a refusal's page would then take the app's place, so the navigation is a hidden
    frame's (`Sec-Fetch-Dest: iframe`), which `AppServlet`'s and `AdminAppServlet`'s policies allow
    (`frame-src 'self'`). The Admin app's three downloads, the Server Log's **Download**, the Audit Trail's **Export
    CSV** and About's **Download as a Report**, are buttons that go through `download.ts`' `useDownload` (see Monitoring, under [Forms, Lists and
    Refusals](#forms-lists-and-refusals)).
  - **A frame is a download's own,** so two started together don't stop each other. It's removed after an hour
    (`FRAME_KEPT`): a download that has begun doesn't need it, in Chromium, WebKit or Firefox, but taking it away
    stops one the server hasn't begun to answer, and says nothing, and a cloud file that isn't in the read cache is
    fetched whole before its first byte is sent. It's sandboxed (`allow-same-origin allow-downloads`), so a page
    that comes in a file's place runs no script, and the app can still read it.
- **Open** (`openInApp.ts`, ported from the old UI's `HealdanOpenInApp` with the same cases in its test) builds
  `healdan://open/<doc #>?server=<host>` for the kinds the helper opens, and downloads any other. `OpenInAppProvider`,
  in the frame, shows the notice ("If nothing opened, install the Healdan Helper") as a toast with a link, for 15
  seconds (`toastWithLink` in `@healdan/ui`; the Toast region is above Quick Look and outside what its dialog hides), and gives `useOpenInApp()` to
  Open buttons, Quick Look and the lists. It then marks the document and the lists stale, for the return to the window
  to ask again (see [Keeping the Page Up to Date](#keeping-the-page-up-to-date)). Double-click and Enter on a row go through `useOpenKey`, on every list of
  documents, as Space goes through `usePreviewKey`; a document the person can't download (`canOpen`) is only selected.
- **Download** (`download.ts`) is `launchDownload` on `GET /v1/documents/{n}/content`, with `?version=` for a
  version. The web session carries it, as it does for an email's attachment chip, and the server names the file. A
  refusal the server makes after the click (a `503 storage-unreachable`, a `500`, a session that has ended) is a
  problem, which is a page and no download: Chromium and WebKit load it in the hidden frame, and `launchDownload`
  then shows the problem's message from the catalogue as a toast, or "Something went wrong." for a page that holds
  no problem. A `401` goes to the caller's `onSignedOut` instead, which is the signed-out state's `mark`
  (`useReportSignedOut`), so the app shows its signed-out page as after any request's `401`. Firefox neither saves a
  file nor tells the frame, so there the person sees nothing. `canOpen` disables the button for the usual refusal, a
  missing permission or a password.
- **Download as ZIP** (`download.ts`' `downloadZip` and `zipRule`, `useDocumentActions`' `useZipAction`) is the
  same Download action for several items, or with a folder among them: the toolbar's icon, whose label (its tooltip
  and accessible name) becomes **Download as ZIP**, a document menu's **Download** with several selected, and an item
  of its own in a folder's three menus (`FolderChangeItems`), a mixed selection's (`SelectionMenuItems`) and a matter's
  own folder's heading **⋯** (`ZipItem`). `zipRule` greys it out, naming why in its label, over 200 items
  (`ZIP_MOST`, the address's limit, which the server keeps too) and for a folder without `canExport`, and with nothing
  that could go in; a search folder is left out, as the server leaves it. Pressed, it asks `GET /v1/zip/plan` with
  each doc # as `doc` and each folder as `folder`, repeated, then sends `launchDownload`'s frame to `GET /v1/zip` with
  the same query, and toasts the plan's `name`, `documents` and `leftOut`. A refusal of the plan, or one the frame
  shows, is a toast: the server's `detail` for a `400`, `403` or `413`, which names the folder or the limit, and the
  catalogue's message for any other. Every control that offers it is pending while a plan is asked for.
- **Check Out, Check In and Release** (`checkout.ts`, `useCheckout.ts`, `CheckoutControls.tsx`) follow the document's
  `hold`. The web session is no device, so the app never takes over a check-out a device holds (`409 held-elsewhere`);
  it only releases the person's own, after a warning (below). `details/HoldInfo.tsx` is the hold's own section above the
  tabs, **Check-Out Info** or **Lock Info**, a `Section` with `boxed`: User, Check-Out Time (or Lock Time), and, from
  `hold.heldOn`, Application and Computer, each but User left out when the API gives no value (User is "Someone" then),
  in `details/PropertyList.tsx`, which `Properties` draws its rows with too. The API gives `heldOn` to the holder and to
  administrators only, and the app never decides anything by it: `device` still says whether the check-out is the
  person's own on a computer. `holdSentence` says who has it and since when, as a sentence, for the drop-on-a-row
  question and the refusals (`filing/refusal.ts`). A check-in from the app is a file picked into
  `POST /v1/documents/{n}/versions` as a snapshot, with `ifHeld` and `ifVersion`. Every outcome asks for the document
  and the lists again.
- **Release** (`actions/ReleaseProvider.tsx`, in the frame) is every release, from the toolbar, a row's menu and
  Check-Out Info, always labelled **Release…**, as every release asks first (issue #345: what wasn't saved back to
  Healdan is lost): `useReleasing().askRelease(documents)` decides once, by `holdState`'s `yourDevice`, which of them
  another of the person's computers holds. `ConfirmRelease`, an alert dialog with Cancel first and focused and the red
  button last, as in every dialog, lists those by computer (by `hold.device.id`, not the name, so two computers of one name are two lists),
  saying that what the web page holds goes too (`releaseWebToo`); with none on a computer, it's the shorter warning for
  the web page's check-outs (`release.titleWeb`, `releaseWebLost`, `releaseWebKeep`: the person's copy, and uploading
  it as a new version once released). Then it releases each in turn (`eachDocument`), sending `elsewhere` only for
  those on a computer, with the device id the warning named, so a check-out that has moved since stays where it is,
  and names the refusals in `Refusals`. **Unlock** goes through it too (`ReleaseBatch`'s `unlock`): the person's own
  lock at once, and an administrator's **Unlock…** on another's lock after `ConfirmUnlock`, which names who locked it
  and when; refusals under "Some Documents Weren't Unlocked". The warning's title counts what it lists; its red button, everything it releases. Its
  mutation's variables are the documents, which `useHoldsBusy` reads to make every control that offers a change to
  one of them pending. It
  doesn't wait for the lists to answer, as useCheckout doesn't; the focus moves to the next row once they have, and
  only when the released rows were drawn.
- **Editing properties** is the shell's `properties/PropertiesForm.tsx`, made from `GET /v1/documents/{n}/properties` and saved with
  `PATCH`, sending only the fields that changed. `frame/errors.ts`'s `fieldErrors` gives each field a 422 names its
  message from the catalogue (`fields.<code>`). **Overridden** shows only where the API's `overrides` names the folder a
  `local` value takes the place of, and **Follow Folder** sends `null`; a local value with no folder behind it is a plain
  value. Save compares with the list the form opened with, not the live one, which a refetch can change under it. The
  fields follow the Class as it's changed (`shownFields`, see [Places and Properties](#places-and-properties)): one that
  leaves goes back to what the form opened with, so what was typed in it is neither checked nor sent, and one that
  enters shows what it held when the form opened: nothing where the property didn't apply then, as the server answers a
  hidden value as none.

## Filing by Drag and Drop

`filing/` is filing in the app (M6 spec 6.5). `FilingProvider` sits in the frame and owns the pieces that outlive a view:

- **The queue.** `uploads.ts` (`createUploads`) runs at most three requests at once, each its own `POST /v1/documents`
  or, for a drop on a row, `POST /v1/documents/{n}/versions` (the call `actions/checkout.ts`'s `saveVersion` makes, shared with
  Check In). It lives in memory only, so uploads go on while the person moves between views, and a `beforeunload` handler
  asks before the page is left while any is running. A finished request asks for the lists again
  (`invalidateDocumentLists`), and a new document is `fresh` for a few seconds, which flashes its row.
- **The drop.** `dropTargets.ts` decides what a drag carries and where it may go: `refusalOf` says a matter's top level, a
  search folder and a Store hold no documents (`filing.chooseFolder`), and a folder the person may not write to takes none.
  `useDropZone` puts the handlers on a folder's list: a folder's row is a drop target for that folder (its kind and `canFile` decide, as for a tree folder),
  and one file on a document's row asks for a version only when its extension is the document's (`sameExtension`). The left
  pane's tree takes drops through `Tree`'s `acceptsDrop` and `onDrop`. Both count `dragenter` and `dragleave` rather than trust
  `relatedTarget`, which WebKit can leave null. A drag outside every target is cancelled by `FilingProvider`'s `window` listeners,
  so the browser never opens a dropped file in place of the app. A drop is read at once, as the browser empties its data transfer when the event ends. It handles only
  drops that carry `Files`; a drop that carries `ROWS_TYPE` (`application/x-healdan-documents`, the app's own rows,
  which a move takes) is left alone, and a drop of a link or text says to drag the email to Finder first. A dragover of a
  link or text is cancelled too, or the browser would follow the link and leave the page.
- **The form.** `GET /v1/folders/{id}/form` says what a new document would have. When a required property has no value, or
  Option is held, `FilingForm` appears first: a title for each file, and `FieldsForm` (`@healdan/shell`'s, which `details/FieldsForm.tsx` re-exports), the form of a document's
  properties (`PropertiesForm` is the same form over `PATCH`), so the two share their rules (required marks, lists, Subclass
  narrowing, dates, number checks, the fields the Class has). Whether a required property has no value is asked only of
  the fields shown. A user property, such as Author or Typist, is the shell's `UserField`: `@healdan/ui`'s `PickField`
  (React Aria's ComboBox with its label above it), which asks `GET /v1/users?q=` once the typing pauses (one character
  is enough; the server answers 20 at most), offers the field's own person first, and sends `{ id }`, as the helper
  does. A folder or document property stays text. React Aria opens a combo box's list only as the text changes, so
  people who come once the typing has stopped would wait for another key: `OpensWhenOptionsCome` (shared with
  `ComboBox`) opens the list when they come, while the box has the focus and holds typed text, never the picked person's
  name. The Esc that closes the list is the list's: with someone picked React Aria passes it on, so `PickField` marks it
  as taken (`preventDefault`), and the properties form's own Esc, which cancels the form, leaves it alone. `PickField`
  draws its list as `ComboBox` does (see [The Search Box and Search Results](#the-search-box-and-search-results)): right
  after the field, so in the form or in the filing form's dialog, in a layer fixed over the window. In a dialog the list
  is above the dialog's fields and can hang past its edge, and React Aria is kept from hiding the dialog's other fields
  and buttons while it's open; the dialog still hides the page behind it, and its Tab, Esc (the first closes the list,
  the next the dialog) and a click outside it (which closes only the list while it's open) are as they were.
  `PickField.test.tsx` runs axe with the list open on a page and in a `Dialog`, and fails if React Aria hides anything
  there again.
- **The tray.** `FilingTray` over `@healdan/ui`'s `Tray`, marked `data-react-aria-top-layer` so a modal's hiding of the page
  leaves it for a screen reader. A refusal is said from the catalogue (`refusal.ts`), from the problem's `code`, its
  `fields` or its `hold`, and an `already-filed` names the copy. **Edit** asks the details panel to open its form
  (`details/editRequest.ts`).

- **The Upload button** is the keyboard's route into filing, as a drop has none: it opens the file picker, and pressed with
  Option held (Option-Enter, or an Option click) the form comes first, as it does for a drop with Option. Dropping on a
  row and dragging rows are for a pointer; Check In and **More › Move To…** are their keyboard forms.

Test it with `filing/*.test.tsx`; jsdom has no `DragEvent`, so a test that needs Option puts `altKey` on the event by hand.
`e2e/filing.spec.ts` drops real `File`s in a real browser, which Playwright can only do by dispatching the events itself
with a `DataTransfer` built in the page.

## Organising

`organising/` is New Folder, rename, copy, move and delete (M6 spec 6.7; folders and Trash spec 7.4 and 7.5; user app
gaps spec 7.4). `OrganisingProvider` sits in the frame under the filing's and owns what outlives a view: which document's
title is a field now, and the dialogs that ask (`ConfirmDelete`, `MovePicker`, `NewFolderDialog`) and say what was refused
(`Refusals`). Views reach it through `useOrganising`, whose `askDelete`, `askMove` and `askCopy` take `OrganisingItems`, the
documents and folders together, and `useOrganisingTable(rows, selection)` gives a list its `onRename` (F2), `onDelete`
and `drag` props and the selected documents and folders for the toolbar's More menu (`actions/MoreMenu.tsx`).

- **One call each.** `actions/rename.ts`, `move.ts` and `remove.ts` make `PATCH /documents/{n}`, `POST /documents/{n}/move`
  and `DELETE /documents/{n}`, and `actions/folders.ts` makes `DELETE /folders/{id}`, `POST /folders/{id}/move` and
  `GET /folders/{id}/contents`. A change to several items (`actions/batch.ts`) is a call for each, one after another,
  the folders first, as a list shows them, then the documents (`eachItem`); it keeps going when one is refused, so what
  was done stays done, and the refusals come back as lines, each the item's name and why, from the catalogue
  (`filing/refusal.ts`: a hold says who holds it, an `already-filed` names the copy).
- **Deleting folders.** The Delete key on a folder's row or on a folder in the tree, the folder's right-click menu, the
  tree's ⋯ and the open folder's ⋯ all ask (**Move To…**, **Copy To…** and **Delete** follow **Rename** in each, and a
  matter's own folder has none of them). For one folder, `canDelete` greys **Delete** out, and `whyNotDelete` says why the key does
  nothing, as `whyNotRename` does for F2. In a selection of several, **Delete** stays while anything in it can be
  deleted: a folder that can't makes no call and is a line of `Refusals` with `whyNotDelete`'s reason, while the rest is
  deleted. The question names one item, "Move "Old Drafts" to the Trash?", with what a folder holds
  from `GET /folders/{id}/contents`, which counts only what the person can read, and lists several. A refusal is a line
  of `Refusals` (`folderDeleteRefusal`): `items-not-allowed` names nothing, and `checked-out` lists only the problem's
  `holds`, the documents the person can read. An open folder that's deleted gives way to its parent.
- **Undo.** Every delete says what it did with **Undo** (`toastWithAction`), and `organising/undo.ts` restores each Trash
  item the delete answered with, back where it was (no `folderId`), then says what came back. One already restored
  (`404`) or whose place is gone (`409 place-gone`) is a line of `Refusals` in Undo's own words, which say what happened
  (`undo.alreadyRestored`, and `undo.placeGone`, which sends the person to the Trash, as `Refusals` only closes), and
  the rest is restored. The action spends itself on its first press, whatever presses it, as the server doesn't
  serialise two restores of one item.
- **Renaming folders** uses the same field. `RenameField.tsx` holds one field for documents and folders
  (`DocumentTitle`, `FolderName`), built on `useNameField`, which a favourite's name in My Favorites shares, and `OrganisingProvider`'s `renaming` is a row key and a place (`row`, `tree`,
  `heading`), where the focus goes back once it's done. F2 on a folder's row in a list or in the My Matters tree, the
  tree's ⋯, the ⋯ beside the open folder's name and the folder's right-click menu all start it, and `canRename` on the
  folder decides whether **Rename** is greyed out. A save that ends after another rename began leaves that one open. In
  the tree, which is narrow, a refusal goes below the field (`stacked`), and a row's ⋯ sits over the row's end
  (`Tree.module.css`), so a hidden one takes none of the name's width.
- **Rename in place.** `RenameField` replaces the title in the row. Enter saves, Esc cancels, and leaving the field with a
  new name saves it. A refusal keeps the field open with the message beside it (`renameRefusal` words another extension
  as what to do about it), and the focus goes back to the row when the field goes. The field stops its key and pointer
  events, so the Table's own keys (Space, Delete, the arrows) and a double-click don't reach the row.
- **The picker.** `MovePicker` takes the `OrganisingItems` being moved. It starts from Recent Matters and My Matters (the left
  pane's queries) and the search box's matter suggestions, then lists the chosen matter's folders from `fetchSubfolders` (also
  the tree's), a level at a time. It never browses Stores and lists no search folders. A folder being moved is a greyed-out
  choice ("The folder itself") that doesn't open, and **Move Here** is greyed out, with the reason as its description, only
  where nothing being moved can go: where every item already is ("Already there"), and where none of them can go, which for
  documents is a place that holds none (at a matter's top level, as before) and for folders a matter's top level for anyone
  but an administrator ("Administrators only"). While some of them can go, Move Here moves those and Refusals says the rest,
  as a drop does (`whyNotHere`, `planMove`). The Trash's restore picker passes no items, so it greys nothing out and the
  server decides.
- **Moving folders.** `actions/move.ts`'s `planMove` works out a move before any call: what's in the place already is left
  out, documents go nowhere that holds none, and a folder goes neither into its own tree nor anywhere its `canMove` or M1's
  placement rules refuse. What it refuses, and what the server refuses (`folderMoveRefusal`: `items-not-allowed` names
  nothing, and `checked-out` lists only the problem's `holds`), are lines of `Refusals`, while the rest is moved, the
  documents first and then the folders, each with its own call. A refusal names the check the server's `cause` says:
  for `admins-only` the folder's own top level, or the matter's top level it was going into (as a drop on a matter in the
  tree is refused before any call), and for `forbidden` no Move on the folder, or no Add where it was going. **Move To…** is there while anything selected can be moved (`anyMovable`). Before a folder moves into another matter (its `matterId` and the place's differ), `CrossMatter` asks, once
  for each such folder, in turn, counting its documents with `GET /folders/{id}/contents`; **Cancel** keeps only that folder
  where it is. The toast names a folder by the name the server answered, which CE changes on its way in when a folder the
  person can't see already has its name.
- **Copying.** **Copy To…** follows **Move To…** in More, a document's, a folder's and a selection's right-click menus,
  the tree's ⋯ and the open folder's ⋯ (`DocumentActions.copy`, `FolderChangeItems`, `SelectionMenuItems`), there while
  anything selected can be copied (`anyCopyable`: a search folder can't). `askCopy` opens `MovePicker` with
  `mode="copy"`: its title ("Copy "Lease.docx" to…", `copyTitle`, `copy.manyTitle`), **Copy Here**, and the box **Link
  the Copy to the Original**, unticked each time, which `onChoose(place, { link })` passes on (a move's is always
  false). Where nothing can be copied, `whyNotCopyHere` greys Copy Here out by `planCopy` (`actions/copy.ts`), never for
  "Already there", and for folders alone in their own parent, where the server always answers `name-taken`; a subfolder
  without `canFile` is a greyed-out choice, "You can't add here", that doesn't open. A second press of the picker's
  button chooses nothing more. Each item is its own call through `eachItem` (`copyDocument`, `POST /documents/{n}/copy`;
  `copyFolder`, `POST /folders/{id}/copy`), and while a folder's runs, or two documents or more (`WORKING_FROM`, about a
  second each), `@healdan/ui`'s `toastWorking` shows the job, and with a folder that a large one can take a few minutes, over an indeterminate `ProgressBar` (one without `value` and `total`),
  named "Working…" so the message isn't heard twice, until it answers. The toast (`toastWithLink`) says what was made,
  with **Show**: one document's doc #, one folder's counts and its `leftOut`, the copies made without the link asked for
  (`linked: false`). A refusal is a line of `Refusals` in the copy's words (`copyRefusal`: `cause` `no-write`,
  `no-download`, `protected`, `no-add` and `into-top-level`, a folder copy's `413 too-large`, too many documents or folders, which
  isn't a file's, and a `409 refused`'s own sentence), and a folder copy's `failed`, a copied document whose link failed
  included, are lines in the server's own sentences, which the contract gives to be shown, under "Not Everything Was
  Copied as Asked". A copy that got no answer (`@healdan/shell`'s `isLostRequest`: the network, or a gateway's 502, 503
  or 504) is no refusal: a toast of its own says a folder's may still be running and a document's may have been made,
  with **Show** to the place, and the run stops there, the toast counting what wasn't sent after it (`copy.notSent`).
  The lists are asked again after every copy, whether it worked or not, as a move's are. No Undo.
- **Dragging rows.** The Table's `drag` prop makes its selectable rows draggable, with the browser's own drag and drop (React
  Aria's would add some 140 kB to the app's chunk of it), so a drag of a selected row carries every selected row, and of another row only that one. A drag carries `ROWS_TYPE` with the documents, and the folders dragged with them, as JSON (`rows.ts`);
  the tree's own folders drag the same way (`Tree`'s `drag` prop), and a matter in it doesn't. `FilingProvider` leaves the
  drag alone and the tree takes it (`acceptsDrop`, `dropRows`, then `planMove`): the folder lights up as it does for files,
  and a place that holds no documents, or a folder dropped into its own tree, is refused before any call. There's no
  keyboard drag: More › Move To… is the way for a keyboard.
- **New Folder** is offered inside a matter's folders, and at a matter's top level only to an administrator (`useMe`).
- **Every list of documents** has it: a folder, search results, Recent Documents and Emails, Checked Out to Me and the
  `#` result, each with `useOrganisingTable` and a `Toolbar` holding `SelectionActions`, and Recent › Folders and a
  Folders search have F2 and Delete. `useRowSelection(rows)` puts one document selected alone in `?sel=`, and keeps
  several, or any with a folder, in the view, as a folder is never in the address and has no details. A matter's own
  folder, where a list shows one (Recent › Folders), isn't selected or dragged, as a matter's row isn't (`selectable` in
  `useListing.ts`), and a click opens it. It keeps only the selected rows still listed, so once they're deleted or moved
  F2 and Delete take the focused row.

Test it with `organising/*.test.tsx` (copying in `Copy.test.tsx`, and the picker's copy mode in `MovePicker.test.tsx`); `testing.tsx` has routes for a folder that rename, move, delete and restore as the
server would, a second matter for moves out of a matter, a `DataTransfer` that keeps what a drag writes, and `closeMenu`,
which waits after Esc for React Aria to give the focus back a frame later, before the next control is pressed. `e2e/organising.spec.ts` does it in a real browser, and `e2e/folders.spec.ts` for renaming folders.

## The Trash

`views/TrashView.tsx` is `/app/trash`, from the **Trash** entry at the foot of the left pane, apart from its sections. Its
rows are `GET /trash`'s items, paged as a folder's list is (`useTrash` in `queries.ts`, keyed `['trash', view, sort, order]`),
each keyed `t<id>` and selectable; the selection isn't a document, so it isn't in `?sel=`, and `RightRegionView`'s
`selected` shows `TrashDetails` for one item as a selected document's details are shown. `?view=` is `everyone` or
`removed` only for an administrator (`useMe`): anyone else is asked for, and shown, Mine whatever the address says, and
the switch, `@healdan/ui`'s `ToggleButtons` (React Aria's toggle button group, labelled **Show**), is drawn for
administrators alone. As a radio group's, its one Tab stop is the pressed button, from either side, and the arrow
keys reach the others, which are out of the Tab order (React Aria's group would otherwise take the focus on its
first button). Every column sorts on the server, by its id (`trashSorts` in `actions/trash.ts`): a time
(Deleted, Removed, Destroyed) newest first at its first click, the others A to Z, and a `?sort=` without `?order=` the
same first way, as the server's default is. `?sort=` and `?order=` are in the address.

- **Restore** (`actions/trash.ts`'s `restoreItems`) is a call for each item, one after another. Each one restored toasts
  where it went, with **Open** (`toastWithAction`); one answered `409 place-gone` opens `MovePicker` with the title
  "Restore "…" to…", one at a time, and its **Move Here** restores with `folderId`; one answered `409 refused` (a Store's
  item, or a shortcut deleted on its own) says it can't be restored from here. The server's own text is never shown.
- **Remove…** and **Empty Trash…** ask first (`organising/ConfirmRemove.tsx`, with `Button`'s `danger` variant),
  saying how long an administrator can still restore it from the page's `removedDays`, never a constant. It's an alert
  dialog with a warning sign, as `ConfirmRelease` is, as the one step a person can't undo themselves; Delete's question
  and `CrossMatter` can both be undone, and stay plain dialogs. A folder's
  counts come only from its `contents`, which take in only what the person can read.
- **One at a time.** Restore, Remove and Empty Trash are disabled while one of them runs, so a second press sends nothing:
  the server doesn't serialise two restores of one item. Once the rows have gone, a focus left on the page, a gone row or
  a disabled button goes to the row that followed them.
- **Refreshing.** `'trash'` is among the roots `invalidateDocumentLists` asks again, so a delete anywhere, and a restore or
  a removal here, refresh the Trash with the lists of documents.

Test it with `views/TrashView.test.tsx`, whose routes answer each view's items and restore each to its place.

## The Search Box and Search Results

`search/SearchBox.tsx` is the top bar's scope picker (`scopes.ts`: the API's six `scope` values, and the four Recent
kinds, which are scopes too) joined to `@healdan/ui`'s `ComboBox`, React Aria's, with the options the caller gives in
named sections and not filtered by it. Focus stays in the box and the arrow keys move through the options. The list
comes right after the box in the page, in the top bar's search landmark, drawn in a layer fixed over the window
(`.layer` in `ComboBox.module.css`, so an element round the box that clips or is positioned can't cut it off or move
it, and above the panes, the filing tray and the toasts), where React Aria would draw it at the end of `<body>`. That holds while nothing round the box holds what is fixed
inside it: a transform, a filter or `backdrop-filter`, a perspective, or containment (`contain: layout` or `paint`,
`container-type`) would shrink the layer to that element and let it cut the list off, so a combo box never goes inside
one, and the a11y specs check that the layer covers the window and the list starts under the field (`e2e/helpers.ts`'s
`expectListUnder`). React Aria's combo box hides everything outside the box and its list from screen readers while the
list is open (`aria-hidden`), because a list at the end of `<body>` is far from the box in reading order; with the list
beside the box there's nothing to hide, and `ComboBox.tsx`'s `PageStaysShown` keeps React Aria from hiding anything, as
React Aria has no switch for it yet ([adobe/react-spectrum#4937](https://github.com/adobe/react-spectrum/issues/4937)).
`PickField` draws its list the same way, with the same `useListLayer` and `ListPopover`. What scrolls when the options
don't fit is an element of its own with a `tabindex` of -1, as Firefox and Chromium otherwise stop Tab on a scroller
with nothing focusable in it (the options have none, as the focus stays in the box). `ComboBox.test.tsx` runs axe on a
whole page with the list open, and fails if React Aria hides anything again. Enter with
none under the arrow keys is `onSubmit`, which React Aria itself never reports (it only commits a custom value), so the
wrapper reads the focused option from the combobox state. An option with `isDisabled`, such as one Add Person or Group
greys out with "Not on {parent}. Add them there first.", stays within the arrow keys' reach, so a screen reader says
why: React Aria's per-item `disabledBehavior: 'selection'`, which `ListBoxItem` doesn't declare, so it's spread in
(`ComboBox.test.tsx` checks it still holds). It's drawn with `data-unavailable`, and Enter on it does nothing. The scope follows the address (the start page and Recent's
entries are Documents or their kind, `/search` names its own), and so do the words, so Back and a reload show them.
`/` focuses the box unless the target is a field, an editable element, or the box is hidden from assistive technology,
which React Aria does to everything outside a modal dialog.

Suggestions (`search/Suggestions.tsx`) are `GET /v1/suggest`, asked 150 ms after the typing stops, from two characters,
never for a `#`, with the first 100 characters. The request gets TanStack Query's `signal`, which the Api client's
`get(path, query, { signal })` hands to `fetch`, so a newer ask aborts the older one in flight. Enter on words runs
`/search?scope=…&q=…`; a `#` and a doc # (`#10388`, `#10388.2`, `#10388 v2.1`) goes to `/doc/<reference>`, made without
spaces; in the Matters scope a `998.1` asks `GET /search?scope=matters` for that number and opens the matter's
`folderId`, else shows the results.

`views/SearchView.tsx` is `/app/search`: the scope, words, filters (`useFilters`), `sort`, `order` and `sel` are all in the
address. `search/useSearchResults.ts` is the infinite query over `GET /search` (100 a page) and the twin of
`useFacets` for the panel's counts (`facets=type,author,class,client,matter` and the open tick lists' `p.` ids, `limit=1`);
only the Documents, Emails and Docs & Emails scopes send filters, as the API refuses them for the others. Every scope sends a sort, its own
(`scopeSorts`), and `paramsOf` leaves out one the scope doesn't take, whoever asked. A page is the last when the
answer's `total` is reached, or, when it's `null`, when it's shorter than the 100 asked. `totalAtLeast` is the count's
"More than". `FiltersPanel` shows no made-up `0` for a ticked value no option offers when the counts are `partial`.
`views/RecentView.tsx` is the start page and `/recent/<kind>`, a Table each, with `useRowSelection` (the selection of
document and folder rows, shared with search) putting a document in `?sel=` and its details in the region; a recent client opens
its page. `views/ClientView.tsx` is `/clients/<number>`: the client's name, its number under it, and a Table of its
matters from `views/useClientMatters.ts`, `GET /v1/clients/{number}` and the infinite query over its `/matters` (100 a
page, the server's order, no sort), with a matter's row menu. It isn't a Clients search, which also finds the clients
whose names contain the number. `views/CheckedOutView.tsx` is `/checked-out`, the same list page as Recent's documents
(`views/DocumentListPage.tsx`) over `GET /v1/me/checkouts` (`useCheckouts`), with its own kind of list, `checkedOut`,
which adds Computer and Checked Out and starts sorted by Checked Out, newest first, the server's order. The left pane's
entry (`CheckedOutEntry` in
`frame/LeftPane.tsx`) reads the same query's `total` for its count.

## Previews

`preview/PreviewBody.tsx` is the one switch that picks the view of a document by its `kind`, for both places that show
one: a `picture` is `PictureView` (the preview's own bytes, `image/*`, read through the API client and shown from a `blob:`
address that is revoked when it's replaced or unmounted), an `email` is `EmailView` (below), and every other
kind is `PdfView`, which asks `GET /documents/{n}/preview`, shows "Preparing a preview…" and asks again after
`Retry-After` while it's `202`, and shows `NoPreview` for `404 no-preview`. The app has no list of types that convert. Neither a picture's nor a PDF's preview is recorded as a download.
The client's `getResponse` gives the `Response` for such an answer (its bytes, its status and its headers), with the
sign-out and problem handling `get` has. `PdfView` and `PictureView` read a `PreviewSource` (an API path, its query and a
name) that is the document's own preview by default, so an email's attachment is drawn by the same views, not a second viewer.

### Reading an Email

`preview/EmailView.tsx` shows a filed email as a message from `GET /documents/{n}/message` (see
[Reading a Filed Email](../api/#reading-a-filed-email)): the subject and the sender, To, Cc, Sent and Received, the
attachments as chips, then the body. The body is `EmailBodyFrame`, an `<iframe>` of the server's page at
`/message/body`, with `sandbox="allow-popups allow-popups-to-escape-sandbox"` and never `allow-scripts` or
`allow-same-origin`: `EmailBodyFrame.test.tsx` asserts both on the element. The server cleans the page and gives it its own
Content-Security-Policy, so the app's (`AppServlet`'s) stays as it is. Pictures from the internet are removed from it
until **Show Pictures**, which reloads the frame with `?pictures=true`, for that viewing only (`EmailView` has no
state that outlives its document: `PreviewBody` keys it on the document). A chip is a button that previews a PDF or a
picture in place of the body (`/message/parts/{id}?inline=true`, with **Back to Message**) or downloads anything else
through `launchDownload`. It's no link, and neither is **Download** beside **Back to Message**: a link could be dragged out of
the page or saved from its menu, and a download started there can lack the `Sec-Fetch-Site` the web session needs, so
the refusal would be saved under the file's name. **Save to Matter** posts to
`/message/attachments/{id}/file`, is greyed out when the email's folder has `canFile: false` (asked only while an
attachment could be saved), and the chip shows the new document's # when the message is read again. `working.spec.ts` checks the whole path in both browsers, with a tracking
picture on a host that never resolves.

`preview/QuickLook.tsx` is the modal over a list, in `@healdan/ui`'s `Overlay` (a React Aria modal with ‹ ›, the arrow
keys, Space and Esc). A view renders `<QuickLook documents total loadMore />` with the documents of its list, in order,
and passes Space on a row to `usePreviewKey`; which document is shown is in `QuickLookState`, a context in the frame, so
the details' and the toolbar's Preview buttons open it too. ‹ › move the selection with them, and at the end of the
loaded rows › calls the list's `loadMore` and moves on when the page comes. `ReadingPane` is the same view docked in the
right region, and the list uses the `beside` column layout (by default **Title**, **Doc #** and **Edit Date**) while it's there.

### PDF.js Under the Page's Policy

`AppServlet`'s Content-Security-Policy allows no `eval`, no WebAssembly and nothing but the server's own address.
`preview/pdfEngine.ts` is the only file that imports `pdfjs-dist`, and it's loaded on demand, as a chunk of its own,
when the first PDF is previewed. These are the settings that keep it inside the policy; change none without running
`working.spec.ts` in both browsers and watching for a violation:

- **The worker** is `pdf.worker.min.mjs`, imported with `?url`, so Vite emits it under `/app/assets/` with a hash
  (`worker-src 'self'`). Pages draw on the main thread, in a canvas; there's no text layer.
- **`isEvalSupported: false`** is what the spec names. PDF.js 6 dropped the option along with the `new Function` it
  guarded, so it isn't passed, and `scripts/pdfjs-policy.test.mjs` fails if a version of PDF.js brings an eval back.
- **`useWasm: false`.** PDF.js compiles WebAssembly for ICC colour profiles, PostScript functions and JPEG 2000 and JBIG2
  images, which the policy refuses without `'wasm-unsafe-eval'` (a refused compile is a violation report even though
  PDF.js recovers). With it off, the two image decoders run as JavaScript, loaded from `wasmUrl`, and an ICC colour
  space uses its alternate.
- **Its data comes from `/app/pdfjs/`**, never a CDN: `cMapUrl` (`cmaps/`, for CJK text whose fonts aren't in the PDF),
  `standardFontDataUrl` (`standard_fonts/`, for the fourteen fonts a PDF may not embed) and `wasmUrl` (`wasm/`, the two
  JavaScript decoders). `apps/user/pdfjs-data.mjs` is a Vite plugin that emits those files into the build, and serves
  them from `node_modules` in `npm run dev`, so none is committed. `AppServlet` treats only what Vite writes under
  `assets/` as hashed (and so immutable for a year). These keep PDF.js's own names, so they're served `no-cache` with
  an `ETag` of their bytes: the browser keeps each and asks again before using it, and gets a `304` until an upgrade of
  PDF.js changes it. `scripts/check-dist.mjs` fails the build when the worker or a folder is missing, and
  `scripts/notices.mjs` adds their licences (Foxit's and Liberation's fonts, OpenJPEG's and JBIG2's decoders) to
  `notices.txt`.
- **Fonts from the file** are made with the FontFace API from the file's bytes, which `font-src` doesn't govern.
- **One worker** is shared by every document opened, for the page's life, and **a copy of the bytes** is given to PDF.js,
  which hands its argument to the worker and leaves the caller's empty. PDF.js can't run its parsing under jsdom (its
  main-thread worker times out there), so `pdfEngine.ts` has no unit test: `working.spec.ts` is its test.

## Signed-in Devices

`devices/SignedInDevices.tsx` is the dialog the person menu opens: `GET /v1/auth/tokens` lists the person's device
tokens (name, created, last used, expiry), and **Revoke** asks first, in the same dialog, then calls
`DELETE /v1/auth/tokens/{id}`. The web page's own sign-in is no device (`Caller.token()` is null on the web-session
route), so it isn't in the list, and the dialog says **Sign Out** ends it. A name is shown as text, never as markup.

## A Narrow Window

Below 1,024 pixels (`NARROW` in `@healdan/shell`'s `frame/narrow.ts`, read with `useNarrow()`) the left pane and the
right region fold away behind buttons in the top bar, **Navigation** and **Details and Filters**, each saying with
`aria-expanded` whether it's open. The app is designed for 1,280 pixels and works at a tablet's 768; phones aren't a goal.

- **The left pane** isn't drawn while it's folded, so it isn't in the tab order. Opened, it covers the list's left edge
  (`@healdan/shell`'s `FrameLayout`, which both apps draw), and following a link in it, or Esc, closes it. Esc puts the focus back on the button.
- **The right region** keeps its content (Filters, the details or the docked reading pane), shown by
  `RightRegionView` over the list from the right edge while `narrowOpen` is true, and `useRegionKind` gives a list no
  narrower columns for it. `RightRegion.open()` opens it, so the funnel, **Preview** and the tray's **Edit** show it, but a
  click on a row doesn't (`open('details', { reveal: false })`): selecting is not a request to see it. With nothing to
  show it says so.
- **To test it** in Vitest, `test/viewport.ts` gives jsdom a `matchMedia` for a width (`setViewport(768)` before a
  render, `resize()` after), and `frame/Narrow.test.tsx` has the cases. `e2e/a11y.spec.ts` looks at it at 768 × 1024.

## Resizing the Panes

In a wider window the left pane and the right region each have a divider, which a person drags or moves by keys, and
the list takes the rest.

- **The divider** is `@healdan/ui`'s `Splitter`: a focusable `role="separator"` with `aria-orientation="vertical"`,
  whose `aria-valuenow`, `-valuemin` and `-valuemax` are the pane's width and limits, and `aria-controls` the pane. A
  pointer drags it through `useMove` from `react-aria` (a direct dependency of `packages/ui`, at the version React Aria
  Components pins), with the pointer captured, so a mouse, a finger or a pen moves it, and an email's frame under the
  pointer doesn't take its moves. Its own keys replace `useMove`'s: Left and Right by 16 pixels (`SPLITTER_STEP`),
  64 with Shift, Home and End to the limits, and Enter, like a double-click, calls `onReset`. Left and Right follow
  the direction the divider is drawn in (its computed `direction`), not React Aria's locale, which is the browser's
  language: the app is drawn left to right whatever language the browser asks for. A drag reports each width with
  `onResize` and the last with `onResizeEnd`, and a key only `onResizeEnd`, and neither reports the width the pane is
  drawn at, so a press that only jitters keeps nothing. When the frame renders while a drag lasts (the window resized),
  it draws the widths it kept, and the divider reports the drag's width again before the page is painted. While a drag
  lasts, the page's root has `data-hd-resizing`, which keeps the cursor and stops text being selected. The visible line
  is the pane's own hairline edge, drawn over in the accent while dragged or focused. The target is 24 pixels wide: the
  left pane's divider covers only the pane's 1-pixel border, not its scrollbar, and 23 pixels of the main area's
  gutter, which the views' padding and the storage banner's, 24 each, keep clear; the right region's covers 4 pixels of
  the region and 20 of the list's gutter.
- **The widths** are `frame/PaneWidths.tsx`'s. `PaneFrame` is the frame's element: it holds each pane's width as a
  custom property, `--left-width`, `--right-width` (the details and Filters) and `--preview-width` (the docked reading
  pane), which the frame's grid (`@healdan/shell`'s `FrameLayout.module.css`), the left divider (`Frame.module.css`),
  `@healdan/shell`'s `SideRegion.module.css` and the top bar's brand read, each with its old width as the
  fallback. A drag sets them on the element as it goes, so neither the frame nor a view renders again, and React Aria's
  virtualiser measures the list's new width itself (its scroll view watches its own size). Only the drag's end changes
  state. In a narrow window it sets none, and `PaneSplitter` draws nothing. The left pane's divider sits in `<main>`,
  fixed to the window, since axe wants all content in a landmark and the main area scrolls; the right region's is in a
  box of no width before the region (`RightRegionView`).
- **The limits** are `frame/paneLayout.ts`'s `layoutFor(windowWidth, chosen)`: the left pane 180 to 420 pixels (248 by
  default), the right region 260 pixels to half the window (300 by default; the reading pane 42% of the window, from 360
  to 640), and at least `MAIN_MIN`, 481 pixels, for the list: room for the three columns it keeps beside the reading
  pane (416 for a search's hits), the view's padding (48) and the list's own scrollbar (17, Windows'). The region's
  border is inside its width (`box-sizing: border-box`), so the list has the rest to the pixel.
  Room for the region at its narrowest is always left, so the left pane doesn't move as the region opens and closes, and
  the region takes what the list leaves. A chosen width that doesn't fit is drawn at the limit and not kept again.
- **What's kept** is `preferences.ts`, the User app's `preferences('healdan.')` from `@healdan/shell`, which keeps
  each app's preferences under a prefix of its own: numbers in `localStorage` under `healdan.pane.left`,
  `healdan.pane.right` and `healdan.pane.preview`, each call in `try`, so a browser that refuses storage (or whose
  `localStorage` getter throws) gets the defaults. Enter forgets the pane's, so the reading pane follows the window again. Preferences are
  the only thing the browser keeps (M6's spec §2.3).
- **A PDF waits:** `PdfView` draws its page at the first width it's given, and again only once a new width has stayed
  put for 150 milliseconds, as a canvas drawn again at each step of a resize would be blank for most of it. That holds
  for a divider dragged, the window's edge and the window snapped alike.
- **The window's width** is the root element's `clientWidth`, the layout width the frame's grid has, not
  `window.innerWidth`, which mobile Safari gives as the visual viewport's, smaller while the page is pinch-zoomed.
- **To test it,** `test/viewport.ts` also sets the root element's `clientWidth` and `window.innerWidth`, and sends the
  window's `resize` event, and the test
  setup clears `localStorage` after each test. `frame/paneLayout.test.ts` has the limits, `preferences.test.ts` storage
  that throws, `frame/Resizing.test.tsx` the dividers in the app, and `e2e/resizing.spec.ts` drags them in a real
  browser and reloads.

## The Look in the Dark

Both themes are defined as custom properties in `tokens.css` and chosen by the browser's `prefers-color-scheme`.
Anything that isn't a custom property is on purpose: the brand mark's blues (`@healdan/shell`'s `frame/Mark.tsx`),
which sit on a white tile on the top bar in both themes, as the mark's own deep blue is the bar's, and the white paper a
PDF page or a sender's email is drawn on (`preview/preview.module.css`, `preview/email.module.css`), which keep their own
colours so a document reads as it was made. `tokens.test.ts` checks every text colour on every background it may sit
on, and every kind colour on every surface its icons sit on, in both themes. jsdom draws no colours, so `e2e/a11y.spec.ts` runs axe in a real browser in both, where contrast is
checked on what is drawn.

## The Keyboard

Rows 3 to 9 of the spec's manual acceptance run by keyboard in `e2e/keyboard.spec.ts`, with no click after the sign-in
page. A step that can't be done by keys is a finding to fix in the app, never to work round in the spec. The keys are in
the spec's section 10.5: `/` jumps to the search box, the arrow keys move through a list, Enter opens in the app, Space
opens Quick Look and Esc closes it, F2 renames, Delete moves to the trash after the question, and the tree, menus and
dialogs follow React Aria's, the details' tabs too (the arrow keys between them, Tab on into the selected one). The properties form (the shell's `properties/PropertiesForm.tsx`) takes the focus in its first field when **Edit Properties** opens it, since the button goes grey, cancels on Esc (but not while its save is on its way, whose answer, a refusal included, has to find the form), and gives the focus back to **Edit Properties** when it closes. A list's keys are in `@healdan/ui`'s `Table`, which takes them ahead of React Aria's so
Space previews rather than selects, and leaves them to a field inside a row.

## The Catalogue

Every word the app shows is in one typed catalogue, `packages/ui/src/strings/en-US.ts`, and a view gets it with
`t('key')`. A translation is a new file beside it. Labels are in US English and Title Case. `{matter}` and `{matters}`
are the firm's own words for a matter, which each app's `start` reads from `GET /server` before it first draws, waiting
5 seconds at most, and other `{name}`s are filled from the variables `t()` is given. Each of the API's problem `code`s
has a message here too, so the wording is decided in one place, and a test fails when one has none: the User app's
`frame/errors.test.ts` reads `openapi.yaml`'s codes, and the Admin app's `strings/problems.test.ts` reads
`openapi-admin.yaml`'s, which may have a message in the Admin app's catalogue or the shared one.

An app's own words are a catalogue of their own over the shared one, so neither app downloads the other's:
`createCatalogue(strings, plurals)` in `@healdan/ui` gives a `t()` and a `plural()` that look in the app's strings
first and then in the shared ones, with `{matter}` and `{matters}` still the firm's words. The Admin app's are in
`apps/admin/src/strings/en-US.ts`, each key starting `admin.`. `messageFor(error, catalogue)`, in `@healdan/shell`,
asks an app's catalogue for a problem's message before the shared one.

## The Colour, Type and Spacing Settings

They are CSS custom properties, prefixed `--hd-`, in `packages/ui/src/tokens.css`, and every component's CSS uses
them, never a colour of its own. Light and dark are both defined there, and follow the browser's setting. A test
checks the contrast of every text colour on every background it may sit on, so a new colour goes into that test's
lists as well. The Healdan Helper takes its colours from the same file: after adding, renaming or changing a token, run
`python3 clients/helper/tools/write-helper-tokens.py`, as a pull request that changes `tokens.css` runs the `Clients`
check, whose `TokensTests` fail until the helper's copy matches (Desktop Clients has the rest). Write a colour as
`#rrggbb` or `rgb(r g b / a%)`, the forms the script reads. Also, the Admin app's `test/colours.test.ts` reads its stylesheets for the same rules, and the frame's it
draws from the packages (`@healdan/shell`'s `TopBar.module.css` and `FrameLayout.module.css`, `@healdan/ui`'s
`NavPane.module.css`).

The palette began as the Healdan Helper's and adds the frame's, the selection's, the hover's and the tooltips' colours
(the web polish design, `docs/superpowers/specs/2026-12-05-web-polish-design.md`):

- **The top bar** is `--hd-topbar`, its words and icons `--hd-on-topbar`. Its buttons take white faces and edges at
  `--hd-topbar-control` and `--hd-topbar-control-line`, and a hover of `--hd-topbar-hover` and
  `--hd-topbar-hover-edge`: `@healdan/shell`'s `TopBar.module.css` sets the shared tokens to these inside `.topBarControls`, so
  `Button` and `Menu` need no variant of their own. Anything that takes the focus on the bar draws its edge in
  `--hd-topbar-focus`, as `--hd-focus-edge` is 1.3:1 on the blue: the bar sets `--hd-focus-outline` again, as that
  token is made of the edge on `:root`. The search box keeps `--hd-field`, edged in `--hd-topbar-field-line` (none in
  light; one in dark, where the field alone is too close to the bar).
- **The left pane** is `--hd-sidebar`, its headings `--hd-section-text`. The open entry, and a tree's open item, is
  `--hd-current` with `--hd-current-text` and a 3-pixel `--hd-selection-edge` bar at its start.
- **Selection:** a list's selected row is the accent fill while the list has the focus, and `--hd-selection-inactive`
  with the `--hd-selection-edge` bar once it hasn't.
- **Hover** is `--hd-hover` with a 1-pixel inset `--hd-hover-edge`, which is 3:1 on the window and the pane, on a
  list's, a tree's and a pane's rows, a picker's options and every secondary or quiet button; the accent and red
  buttons darken a little instead. A selected, open or dropping row, a pressed or open button, and one with the
  keyboard's ring keep their own look.
- **The heading row** of a list, the details' header and a version's comment are `--hd-header-tint`.
- **A secondary button's icon** is the accent; a kind's icon keeps its colour.
- **A tooltip** is `--hd-tooltip` with `--hd-on-tooltip` words.

### Kind Colours

An icon that stands for a kind of item is drawn in that kind's colour: `--hd-kind-word-processing`,
`--hd-kind-spreadsheet`, `--hd-kind-presentation`, `--hd-kind-pdf`, `--hd-kind-email`, `--hd-kind-picture`,
`--hd-kind-folder` (the accent, `--hd-accent-text`, as the Healdan Helper draws folders), `--hd-kind-matter` and
`--hd-kind-client`. A view, in either app, gets the icon and its kind together from `@healdan/ui`'s `kindIcons.ts`
(`matterIcon`, `clientIcon`, `folderIcon(kind)`, `fileIcon(name)`), which takes items by their shape, so the package
needs no API types, and passes both to
`@healdan/ui`'s `Icon`, as `<Icon {...fileIcon(name)} />`, or `itemIcon` for a list's row. `fileIcon` goes by the
file's extension alone, which decides the icon and the colour. Its extensions are the server's kinds of file
(`FileKinds` in `healdan-core`, which the File Type filter uses), which `kindIcons.test.ts` reads from the Java source
(`@healdan/ui`'s Vite config allows it to read outside the workspace)
and compares, so an extension added there fails the test until it has its colour here. LibreOffice's formats take their
Office counterparts' colours: an `.odt` is word processing's blue, an `.ods` spreadsheets' green and an `.odp`
presentations' orange-red, each with the plain icon of its kind, where Office's own formats have Tabler's DOCX, DOC, XLS
and PPT icons. A CSV, Other to the server, has Tabler's CSV icon in no kind's colour. Any other file, a drawing included,
is the plain document with no kind, and keeps the colour of what it sits in, as action and frame icons do. A matter's own
folder, as a favourite or a Folders search's hit may be, is the matter's briefcase (`folderIcon`).

`Icon` gives every icon `flex: none`, so it keeps its size beside text that a row cuts short, and a kind's icon a class
from `icons.module.css` and a `data-kind` attribute. A kind's colour fails on the accent fill (the folders' is the accent
itself), so each class draws in `var(--hd-icon-on-fill, <the kind's colour>)`, and every accent fill with text on it sets
`--hd-icon-on-fill` to `currentColor`, the text's own: a selected row in a list that has the focus (`Table.module.css`),
the item or option the keys are on in a menu or the search box's suggestions (`Menu.module.css`,
`ComboBox.module.css`), the accent button, a ticked box, and a date field's focused part and chosen day.
`icons.test.tsx` finds every rule in the components' stylesheets that fills with `--hd-accent-fill` and colours with
`--hd-accent-on-fill`, and fails on one that doesn't set it, so a new fill does too. On Inactive selection and
`--hd-pill` a kind's icon keeps its colour, and the Table leaves `[data-kind]` out of its muted icons with `:not()`.

The kind colours are icons, not text, so `tokens.test.ts` asks each for the 3:1 of WCAG 1.4.11, not text's 4.5:1, on
every surface such an icon sits on, in both themes: `--hd-window`, `--hd-row-alt`, `--hd-sidebar`, `--hd-line`,
`--hd-pill`, `--hd-selection-inactive`, `--hd-field`, `--hd-current`, `--hd-hover` and `--hd-header-tint`. A new kind needs its token, light and dark, its class in
`icons.module.css`, its name in `iconKinds` and, if it sits on a new surface, that surface in the test's list. jsdom
works out a computed colour from the stylesheets and the tokens, so a component test can check what colour an icon
takes (`Table.test.tsx`, `Menu.test.tsx`, `ComboBox.test.tsx`), though only a real browser draws it.

## Icon Buttons and Tooltips

A button that is an icon alone is `@healdan/ui`'s `IconButton`: an `icon`, and a `label` that is its accessible name
and its tooltip (`name` when the name differs, as Filters' "Filters 2 in Use"), with `keys` for the key that does the
same (Open's Enter, Preview's Space, as `keys.enter` and `keys.space`), a `badge` after the icon, and `size="small"` for
a row's. A menu whose trigger is an icon is `Menu` with `icon` (and `tooltip` when its words differ from its name); a
button with a face of its own, as the Favorites star, the Columns button and a date field's Calendar, Previous and
Next, goes inside `Tooltip`. `Menu` takes a `badge` after its icon too, as the small chevron of a backend's Recovery Key
menu, an `aria-describedby` for sentences saying why some of its items are greyed out (a greyed item takes no focus, so
it can't say so itself), and a `buttonRef`. What goes somewhere rather than does something is an `IconLink`, a real link
with a button's face, so a new tab and a copied address work: its `link` draws the app's own `<a>` or router link from
the props it's given. `CopyButton` is an icon with `iconOnly`. A tree's chevron is the one without: it's no Tab stop, and React Aria names it by its
row. Screens never use React Aria's tooltip directly. `ButtonGroup` joins buttons into one outlined bar, each still a Tab stop: the list's
toolbar's Open, Preview, Download, Check Out and More, the details' Preview, Open, Download, Copy Link and Check Out,
and the actions beside a page's title in the Admin app, where Delete or Remove stands apart from the group.

A tooltip shows 500 ms after the pointer rests on its button, and at once on the keyboard's focus; once one has shown,
the next shows at once. It's built from React Aria's tooltip state and hover, not its `TooltipTrigger`, whose Esc stops
the key: Esc closes the tooltip and goes on, so a dialog or Quick Look round the button closes in the same press. A press
closes it, heard as the event goes down to the button, as React Aria's press stops it coming back up. A disabled
button takes no pointer in some browsers, so the tooltip's box round it does: with nothing selected, every document
button still shows its name. Inside a modal the tooltip is hidden from a screen reader with the rest of the page outside
it, as React Aria's own is; its words are the button's name anyway, and a button with `keys` is described by it while
it shows.

Buttons whose words say what they do keep them: the Trash's **Restore**, **Remove…** and **Empty Trash…**, Quick Look's
**Open** and **Download** (`OpenDownload`), and the held document's **Check In**, **Release…**, **Unlock** and
**Unlock…**. In the Admin app, a page's actions, a list's Refresh, Export CSV and the like, and a row's Edit, Rename and
Remove are icons, a row's named after it ("Remove Trainees"). These keep their words:

- each page's main button, such as **New Store**, **Add Backend** and **Reindex…**;
- forms and dialogs, **Save** and **Discard** among them;
- what changes how a person signs in: **Reset Password**, **Disable** and the rest are in words in their page's More menu,
  and a backend's recovery key actions in its Recovery Key menu;
- a sign-in provider's page, **Release…**, **Sign Out**, **Revoke**, **Restore**, **Mark Resolved**, and a job's and the
  Search Index's actions.

An action has one icon wherever it shows, on a page and in a right-click menu: Reindex is `fileSearch` (`refresh` is only
Refresh), Rename `edit`, Move `folderSymlink`, and Edit `pencil`.

A dialog a menu item opens gives the focus back to the menu's button. One that gives way to a second dialog, as Unlink's
question does to the temporary password, has nothing to give it back to, so its page does, with `useFocusWhenGone`.

## The Dependency Rules

ESLint enforces these, so `npm run lint` fails on a break:

- **Only `packages/ui` imports React Aria** (`react-aria-components`, `react-aria`, `react-stately` and their
  `@react-aria` and `@react-stately` packages). A screen takes its components from `@healdan/ui`.
- **No `dangerouslySetInnerHTML`.** The server's text is never HTML: names, messages and fields are shown as text.
- **No app imports another's code,** by a relative path or by its package (an `@healdan/` name that isn't a folder of
  `packages/`), in an `import`, an `export … from` or an `import()`: the workspace's own rule,
  `healdan/no-app-imports-another` in `eslint.config.js`. What two apps need goes into a package, such as
  `packages/shell`.

And the build checks these:

- **Versions are exact,** and `npm ci --ignore-scripts` installs them with no install script run. The workspace's
  `.npmrc` sets `ignore-scripts` and `save-exact` for a plain `npm install` too, and `scripts/workspace.test.mjs`
  checks both, and that `.nvmrc` names the Node that `healdan-web/pom.xml` downloads. It also checks that
  `typecheck` has a `tsc -p apps/<app>` for every app and that the root program holds none, and that
  `healdan/no-app-imports-another` refuses and allows what it should.
- **Licences are checked** by `.github/scripts/check-web-licences.py`, and the build writes the notices for what the
  apps ship, which share the lockfile, into `apps/user/dist/notices.txt`. It fails on a shipped package with no
  licence file, and on an entry in `scripts/notices.mjs`' `DECLARED_ONLY` (a reviewed package that declares its
  licence without a file) that the apps no longer ship without one.
- **The page's Content-Security-Policy** allows no inline style, so a library that injects one is a problem:
  `scripts/check-dist.mjs` checks the one React Aria would inject, for pressed states, is a linked file under the
  app's base, `pressable.css`, which both apps take from `packages/ui/public/` (each app's Vite `publicDir`).
- **Each app's build holds only its own code.** Each app's `build` runs `scripts/check-dist.mjs` (with `admin` for the
  Admin app's), which fails when any file of the User app's build holds `admin.dashboard.title` (`ADMIN_MARKER`), a key
  of the Admin app's catalogue, so no one downloads the Admin app's code with the User app's, and when the Admin
  app's build has PDF.js, or lacks the marker, without which the first check would prove nothing.
- **The libraries are chunks of their own** (`vite.config.ts`): React Aria in one, PDF.js in another (loaded only
  when a PDF is previewed) and the rest in a third, each named with its hash, which `AppServlet` serves as immutable,
  so a browser keeps them across the app's updates. The Admin app's are the same, without PDF.js, and
  `AdminAppServlet` serves them `private`, so no proxy keeps them.
