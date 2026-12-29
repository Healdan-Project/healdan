# Shared UI audit: design

- **Date:** 2026-12-12
- **Status:** audit done on 2026-12-12, for Healdan-Project/healdan#382, and its order and dialog buttons decided with the
  owner the same day (§5, §6.1). Step 1 merged in Healdan-Project/healdan#408 and step 2 in Healdan-Project/healdan#409; step 3 is the
  pull request after it, with refusals in the danger text's red (§6.3). Step 4 is done on the helper's Save page's branch
  (#383): the properties form, the place queries and the left pane's sections (`PlacesNav`, with a `browse` and a `pick`
  mode) are `@healdan/shell`'s.
- **Since (2026-12-29), before M7:** the filter pane, its chips and funnel, the Settings rows, one heading, note and tag
  are `@healdan/ui`'s, and the region beside a list is `@healdan/shell`'s. The Admin app's folder values
  (`workspace/PropertiesPanel.tsx`) use the shell's value conversions, but keep their own controls, as a folder inherits
  and its people are picked from the enabled accounts. Step 5, the pickers and the list toolkit, still waits for the
  Walls app.

**(owner)** marks what the owner decided, and **(call)** marks Claude's proposal.

## 1. Why

Two more pieces of UI are coming: the Walls app (M7) and the Healdan Helper's server-data windows as web pages (#383).
The rule is already that UI another app needs moves into `@healdan/ui` or `@healdan/shell`, never a per-app copy, and
so far parts have moved one at a time, when a second app needed them (#305, #322, #341). This audit takes stock once, so
the helper and Walls are built on shared parts, not a third copy.

Paths below are under `healdan-web/web`. Sizes, without tests: `apps/user/src` about 16,700 lines, `apps/admin/src`
about 36,300, `apps/signin/src` about 1,200, `packages/ui/src` about 8,000 and `packages/shell/src` about 2,200.

## 2. Rules for what moves (call)

- **Look to `@healdan/ui`, data to `@healdan/shell`.** A part with no router and no API goes to `@healdan/ui`; a part
  that reads Healdan's API or knows its places goes to `@healdan/shell`, taking callbacks or search functions instead of
  app routes or app endpoints, as `AddPersonOrGroup` already does. No new package: `@healdan/shell` already holds
  `access/` and `lists/` on the same terms, and neither package imports TanStack Router.
- **Links are passed in.** A shared part that draws a link (a pane's entry, the top bar's brand, a breadcrumb) takes the
  app's link component, or draws its content inside one the app gives, so `@healdan/ui` needs no router.
- **Text.** `@healdan/ui`'s catalogue is the shared one, and an app's own catalogue already layers over it
  (`createCatalogue`). A moved part's strings move into `packages/ui/src/strings/en-US.ts`; a part that shows an
  app's own words takes them as props.
- **Tests.** A moved part's Vitest tests move with it. The apps' browser specs (`a11y.spec.ts`, `admin-a11y.spec.ts`
  and the rest) keep covering it where it is drawn.
- **A part moves when it has two users,** or when the Walls app or the helper will be its second as soon as it starts.
  A part one app alone uses, with no second user in sight, stays.

## 3. Findings

### 3.1 The frame

| Part | Where now | Overlap | Goes to |
|---|---|---|---|
| Left pane's look: pane, section, heading (with an optional action), entry (icon, label, count, current), foot | `apps/user/src/frame/LeftPane.tsx` (469 lines), `apps/admin/src/frame/LeftPane.tsx` (183); their `LeftPane.module.css` | The CSS rule for rule (surface, heading, entry, hover, current bar, focus, text). Differences: section spacing (Admin above, User below), the count badge (Admin outlined in caution for "needs attention", User filled in the accent for a count), User's heading row with an action, its foot and its muted client | `@healdan/ui`: `NavPane`, `NavSection`, `NavEntry` (count with a `tone`: `attention` or `count`), `NavFoot` |
| Narrow window's fold: the layout, Esc, focus back to the Navigation button | `apps/user/src/frame/Frame.tsx:54-92`, `apps/admin/src/frame/Frame.tsx:27-65`; `Frame.module.css` | The same code, comments included; about 35 lines of TSX and 40 of CSS. The User app adds its resizable pane, splitter and storage banner | `@healdan/shell`: `FrameLayout`, beside `narrow.ts`, which it uses (call: no part moves twice) |
| Top bar: header, Navigation button, brand with the mark | `apps/user/src/frame/TopBar.tsx:12-38`, `apps/admin/src/frame/TopBar.tsx:16-46`; `TopBar.module.css` | About 25 lines of TSX and 80 of CSS, rule for rule. The search, the Admin tag, Help's guide and the person menu's items differ, rightly | `@healdan/shell`: `TopBar` with slots for the search and the controls, beside `Mark`, `HelpMenu` and `PersonMenu` |
| Start: the insecure-address check, the server labels' wait, the redraw | `apps/user/src/main.tsx:28-73`, `apps/admin/src/main.tsx:23-63` | About 30 lines | `@healdan/shell`: `startApp` |
| A route's error | `apps/user/src/router.tsx:141-153`, `apps/admin/src/router.tsx:341-353` | 13 identical lines | `@healdan/shell`: `RouteError` |
| The top bar's search field's look | `apps/admin/src/frame/FindBox.module.css`, `apps/user/src/search/SearchBox.module.css` | About 25 lines of CSS; behaviour differs | Waits until the Walls app has a find |

Stays in each app: `App.tsx` (providers), `addresses.ts`, `router.tsx`'s routes, the User app's pane widths, splitter,
right region and storage banner, the Admin app's `ServerLink`, and the sign-in page's `Split` and `Band`.

### 3.2 Content

| Part | Where now | Second user | Goes to |
|---|---|---|---|
| Place picker: matter, then folder, then "choose here", with a reason when greyed out | `apps/user/src/organising/MovePicker.tsx` (`Matters` 131-186, `Folders` 234-323); the Admin app's `index/ReindexChoices.tsx` is a second matter-then-folder chooser | The helper's Save | `@healdan/shell`: `PlacePicker({ whyNot, chooseLabel, onChoose })`; Move and Copy keep their rules |
| Properties form: the per-type drafts, values and controls | `apps/user/src/details/FieldsForm.tsx`, `UserField.tsx`, `PropertyList.tsx`, `filing/required.ts`; the Admin app's `workspace/PropertiesPanel.tsx` repeats the per-type logic almost line for line (its 30-75 and 185-216, the User app's 22-56 and 184-211) | Both apps now; the helper's Save and Properties | `@healdan/shell`: `propertyDraft`, `propertyValue`, `PropertyControl` (yes/no as a check or a three-way select), `FieldsForm` |
| The User app's place queries: My Matters, recent folders, favorites, checkouts, a document, its properties | `apps/user/src/queries.ts:74-118` | The helper's pages | `@healdan/shell`, with the place picker and the form |
| Person, matter and client pickers | User `details/UserField.tsx`; Admin `pickers/PersonPicker.tsx`, `MatterPicker.tsx`, `ClientPicker.tsx`; `matterLabel` twice | The Walls app | `@healdan/shell`: `PersonField`, `MatterField`, `ClientField`, each taking its search |
| Kind icons | `apps/user/src/kindIcons.ts`; the Admin app writes the matter, folder and client icons by hand in 17 places | Both apps now | `@healdan/ui` |
| A refusal or notice line | Six ways in four colours: Admin `forms/Refusal.tsx` and `forms/Problems.tsx`, `@healdan/shell`'s `ChangePassword`, User `details`, `access` and `devices` CSS, the sign-in page's `form/Refusal.tsx` and `frame/Band.tsx` | Every app | `@healdan/ui`: `Notice({ tone: 'refusal' \| 'info' \| 'caution' })`; the Admin app's `ruleSentence` and `useRefusalFor` to `@healdan/shell` |
| Confirm dialog and its button row | Admin `dialogs/Confirm.tsx`; six hand-built ones in the User app (`ConfirmDelete`, `ConfirmUnlock`, `ConfirmRestore`, `ConfirmRemoveLink`, `ConfirmRemove`, `ConfirmRelease`). The order differs (§6.1) | Both apps now | `@healdan/ui`: `DialogButtons`; `@healdan/shell`: `Confirm` |
| Plain tables | `.table`, its cells and `.tableBox` copied in 10 CSS modules (8 in the Admin app, the User app's `devices`, `@healdan/shell`'s `Access`); only the padding differs | Both apps now | `@healdan/ui`: `PlainTable`, `TableBox` (with the Admin app's `lists/SidewaysBox.tsx`) |
| Page heading and breadcrumbs | The heading in 16 Admin views (`matters/Matters.module.css` 7-63) and the User app's `views.module.css` 117-156; breadcrumbs inline in about 10 Admin views and the User app's `views/Breadcrumb.tsx` | The Walls app | `@healdan/ui`: `PageHead`, `Breadcrumbs` (link passed in) |
| The Admin app's list and form toolkit: `usePagedList`, `useCursorList`, `useWords`, `useChosen`, `useRowsHeight`, `StaleNote`, `useFocusWhenGone`, `useKeptFocus`, `useEditParts`, `LeavePageQuestion`, `ShowMore`; the User app's offset-paged queries (`useListing`, `useTrash`, `useVersions`) | `apps/admin/src/lists/`, `people/`, `monitoring/`, `workspace/`, `index/` | The Walls app | `@healdan/shell`, when the Walls app starts |

Stays in each app: both `CheckedOutView.tsx` (they share no code), both `columnLayouts.ts` (already thin configs of
`@healdan/shell`'s `createColumnLayouts`), both `download.ts` (`launchDownload` is already shared), the Admin app's own
queries, the access bodies (they differ by contract), the two release dialogs, and the Admin app's `Fact`.

`apps/user/src/search/Suggestions.tsx:24-31` is a copy of `@healdan/shell`'s `useDebounced`
(`packages/shell/src/access/typing.ts:19-26`), and `UserField`'s delay, limit and trim are `TYPING_DELAY_MS`,
`TYPED_MAX` and `typed()`.

### 3.3 Test support

- `axe.ts`, `intersection.ts`, `listSize.ts` and `tooltip.ts` are already shared: each app's file re-exports
  `packages/ui/src/test/`.
- `viewport.ts` is the same file in both apps: to `packages/ui/src/test/`, with a re-export in each.
- `setup.ts`: the common resets (intersection observer, `scrollTo`, cleanup, announcer, toasts, viewport, list size,
  local storage, labels) to a shared function in `packages/ui/src/test/`, each app adding its own. The User app's setup
  doesn't put back real timers or a shown page after a test, as the Admin app's does; the shared one would.
- `fakeApi.ts`'s machinery (about 100 lines in each) to `packages/api/src/test/`, with the User app's array-aware query
  and the Admin app's recorded body; each app keeps its fixtures and default routes.
- The Admin app's `frames.ts` (copied inline in `packages/shell/src/download.test.ts`) and `visibility.ts` to
  `packages/shell/src/test/`; its `slowAnswer.ts` (written by hand in 21 of the User app's tests) to
  `packages/ui/src/test/`.
- `renderApp.tsx` stays in each app (its router and access differ), and so do the sign-in page's `fakeServer.ts` and the
  User app's own helpers.
- Browser specs: `adminApi` is copied in six specs (`admin-about`, `admin-checked-out`, `admin-properties`,
  `admin-signin`, `admin-settings`, `admin-storage`, with `admin-reindex`'s `apiCall` a variant): to `e2e/helpers.ts`.

## 4. What the Walls app would copy today

About 260 lines of the frame (the layout, the top bar, the start, the route's error), the left pane's look, and for its
screens the pickers, the page heading, the tables, the notice, the confirm dialog and the list toolkit: well over a
thousand lines, much of it the Admin app's.

## 5. Order (owner)

Each its own pull request, in this order (owner, 2026-12-12, as proposed):

1. **The frame:** `NavPane` and its parts in `@healdan/ui`, `TopBar` and `FrameLayout` in `@healdan/shell`; both apps
   switch to them. What a third app draws from its first day. The pane's sections take the User app's spacing, so the
   Admin app's groups sit 12 pixels closer together than before, and both apps' main column is `minmax(0, 1fr)`.
2. **Small and shared:** `startApp` and `RouteError`; the User app's `useDebounced` copy; kind icons; the test helpers
   (§3.3).
3. **Look parts:** `Notice`, `PlainTable` and `TableBox`, `DialogButtons` and `Confirm`, `PageHead` and `Breadcrumbs`.
   Needs §6.1 first.
4. **With the helper's Save page (#383):** the properties form, the place picker and the User app's place queries.
5. **When the Walls app starts:** the pickers and the list toolkit, shaped by the Walls app's screens.

## 6. Decisions for the owner

### 6.1 A dialog's buttons

The apps put them two ways. The Admin app, `@healdan/shell` and the User app's access dialog put Cancel first and the
action last, to the right (`justify-content: flex-end`). The User app's other dialogs put the action first, to the left
(`organising.module.css`'s `.actions`, and the release and devices dialogs). A shared `DialogButtons` needs one order.

**Decided (owner, 2026-12-12):** Cancel first and the action last, to the right, in every app. The User app's confirm
dialogs change when `DialogButtons` comes (§5, step 3).

### 6.2 The left pane's pick mode

#382 proposed a pick mode for the User app's left pane sections, for choosing where to save. The User app's Move and Copy
picker (§3.2) already is a place picker, and may be the better base for the helper's Save. Either way it waits for the
helper's Save page to be confirmed (#383).

### 6.3 A refusal's red

A refusal line was three reds: `--hd-required` (the Admin app and Change Password), `--hd-danger-text` (the User app's
details and access dialogs) and `--hd-theirs` (its devices dialog). A shared `Notice` needs one.

**Decided (owner, 2026-12-12):** `--hd-danger-text`, the token meant for errors, in every app.
