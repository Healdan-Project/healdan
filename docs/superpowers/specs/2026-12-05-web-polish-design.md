# Web apps polish: more colour, icon buttons, versions and the tree: design

- **Date:** 2026-12-05
- **Status:** approved by the owner on 2026-12-05, from a design session with the owner and the mockups in
  [`2026-12-05-web-polish-mockups/`](2026-12-05-web-polish-mockups/README.md). The plan is
  [`2026-12-05-web-polish.md`](../plans/2026-12-05-web-polish.md).

**(owner)** marks what the owner decided, and **(call)** marks Claude's proposal. Where a mockup and this document
differ, this document wins.

## 1. Why

**(owner)** The User app works, but it looks plain. Its colours are right for Healdan's identity: what it lacks is
more of them. A selected item should have colour of its own. The owner asked to look at the buttons above the lists
and in the details too, the thumbnail's Preview button, the Versions tab ("functional, but could use some polish") and
the room the My Matters tree takes before each name.

What made it plain, measured on the app as M6 left it (the User Guide's `whole-window.png`):

- Colour is almost absent. The accent appears in the folder icons and the mark; the top bar, left pane and details are
  white or nearly so.
- A selected row is the accent only while the list has the focus. Once the focus moves, to the details say, it's grey
  (`--hd-selection-inactive`, `#dcdcdc`), which is what a person sees most of the time.
- Every button is the same outlined white box, so nothing leads the eye.
- The panes are told apart by hairlines alone.

## 2. Goals, non-goals, anti-goals

**Goals.** Both web apps (the User app and the Admin app), through the shared packages, so the two apps to come get the
same look:

1. A top bar in the mark's deep blue, and a frame tinted in Healdan's blues (§4.2, §4.3).
2. Colour where you act: a selection that stays blue when the focus leaves, a blue open entry, and Upload filled
   blue (§4.4, §4.5).
3. A hover that is clearly seen in both themes, its edge at 3:1 against what is around it (§4.4).
4. The list's toolbar and the details' buttons as icons, each named in a tooltip (§5).
5. The thumbnail clear of buttons, with Preview among the details' buttons (§6).
6. The Versions tab as a timeline (§7).
7. A tighter tree (§8).
8. Every text, icon and edge at least as accessible as today: AA text, 3:1 icons and edges (§9).

**Non-goals.**

- The Healdan Helper. **(owner)** Its palette follows in a session of its own afterwards. Until then the web apps and
  the helper differ in their frame and selection colours.
- The Classic Interface (GWT): no upstream file changes.
- Layout, density, type sizes and row heights, but for the tree's spacing (§8) and the details' buttons (§5, §6).
- A theme setting. Light and dark still follow the browser.
- The Admin app's own buttons: they keep their labels (§5.4). Changed on 2026-12-29, as §5.4 says.

**Anti-goals.**

- Colour that costs contrast. A pair that fails AA (text) or 3:1 (icons, edges) where `tokens.test.ts` asks for it is a
  failure, however it looks.
- A hover that can be taken for a selection or for the keyboard's focus.
- Colours written into a component or an app: every colour is a token in `packages/ui/src/tokens.css`.
- A loud app. Colour marks the frame and state, not decoration.
- A button whose name a person can't find: every icon button is named, to a screen reader and in a tooltip.

## 3. Constraints

- **The shared library.** Colours are tokens in `@healdan/ui`'s `tokens.css`, read by the components in `packages/ui`,
  the shell's frame pieces in `packages/shell` and each app's frame CSS. No app gets a copy of another's styles
  (the owner's rule for `healdan-web`).
- **The tests that guard colour.** `tokens.test.ts` checks every text colour on every surface it may sit on, every kind
  colour on every surface its icons sit on, and the focus edge, in both themes. `icons.test.tsx` fails on an accent
  fill that doesn't set `--hd-icon-on-fill`. `e2e/a11y.spec.ts` runs axe in a real browser in both themes.
- **Text on the selection and on `--hd-pill` stays `--hd-text` only** (both fail AA for secondary text, as today), so
  a selected row's secondary text keeps turning to `--hd-text`.
- **The mark keeps its own blues** (`frame/Mark.tsx`), as the Developer Guide's The Look in the Dark says.
- **[Healdan-Project/healdan#344](https://github.com/Healdan-Project/healdan/pull/344) has landed** (merged
  2026-12-05). It moved the Admin app's Open Healdan from the top bar into the person's menu, so the Admin app's bar
  holds the mark, the name and its tag, the find, Help and the person's menu. This work builds on `master` after it.
- **Docs change with the code.** A pull request that changes a screen updates the screenshots it makes wrong
  (the Developer Guide's Writing Docs).
- **No upstream files.** Everything here is in `healdan-web`, the docs site and the specs.

## 4. Colour

### 4.1 Approaches

The owner was shown three directions on the real layout, each adding to the one before
([`01-colour-directions.html`](2026-12-05-web-polish-mockups/01-colour-directions.html)):

- **A, Colour Where You Act:** a blue selection and open entry, Upload and Open filled blue, nothing else.
- **B, Tinted Panes:** A, plus a blue-grey left pane, tinted list headings and details header, blue toolbar icons, the
  folder's icon beside its name and blue breadcrumb links.
- **C, Brand Bar:** B, plus a top bar in the mark's deep blue.

**(owner)** C. Its dark hover was too faint (a hovered row 1.12:1 against the list, a hovered entry 1.24:1 against the
left pane; the app today is 1.06 and 1.29), so two fixes were drawn
([`02-hover.html`](2026-12-05-web-polish-mockups/02-hover.html)): C1, a stronger fill, which can't reach 3:1 without
looking like a selection, and C2, a faint fill with a 1-pixel edge at 3:1 or more. **(owner)** C2, in both themes.

How it's built has one sensible way **(call)**: the shared tokens and components, with each app's frame CSS reading
them. A copy per app breaks the shared-library rule, and a theme switch adds a setting nobody asked for.

### 4.2 Tokens

Changed and new tokens, light and dark. Values are the mockups'. The builder may nudge one so that `tokens.test.ts`
passes, keeping the look.

| Token | Use | Light | Dark | |
| --- | --- | --- | --- | --- |
| `--hd-topbar` | the top bar | `#0b5dab` | `#0d3a66` | new |
| `--hd-on-topbar` | text and icons on the bar | `#ffffff` | `#ffffff` | new |
| `--hd-topbar-control` | a button's face on the bar (Help, the person's menu, the narrow window's two) | `rgb(255 255 255 / 14%)` | `rgb(255 255 255 / 12%)` | new |
| `--hd-topbar-control-line` | its edge | `rgb(255 255 255 / 30%)` | `rgb(255 255 255 / 25%)` | new |
| `--hd-topbar-focus` | the focus edge on the bar, where `--hd-focus-edge` would vanish | `#ffffff` | `#ffffff` | new |
| `--hd-topbar-field-line` | the search box's edge on the bar | `transparent` | `#7f99b8` | new |
| `--hd-sidebar` | the left pane, the scope picker | `#edf2f8` | `#1d2530` | changed (`#f5f5f7`, `#262628`) |
| `--hd-pill` | tab and toggle tracks, badges, chips | `#dde7f2` | `#2f3a47` | changed (`#e1e1e6`, `#3a3a3c`) |
| `--hd-selection-inactive` | a selection while its list hasn't the focus | `#dbe9f8` | `#204a75` | changed (`#dcdcdc`, `#464646`) |
| `--hd-selection-edge` | the 3-pixel bar at a selection's and the open entry's start | `#0c69c0` | `#5cb3f0` | new |
| `--hd-current` | the left pane's open entry, the tree's open item | `#d3e4f6` | `#22507f` | new |
| `--hd-current-text` | text on it, a selected tab's label, the Versions avatars' initials | `#0a4f94` | `#d3e9fb` | new |
| `--hd-hover` | a hovered row or entry | `#f5f9fd` | `#26313e` | new |
| `--hd-hover-edge` | its 1-pixel inset edge | `#6488b1` | `#5a7ba0` | new |
| `--hd-header-tint` | the list's heading row, the details' header, a version's comment | `#f5f8fc` | `#1b222b` | new |
| `--hd-section-text` | the left pane's section headings, the list's heading labels | `#3f5f80` | `#93b4d6` | new |
| `--hd-tooltip` | a tooltip's face | `#1d1d1f` | `#e5e5ea` | new |
| `--hd-on-tooltip` | its text | `#ffffff` | `#1d1d1f` | new |

`--hd-row-alt`, `--hd-line`, `--hd-pressed` and the rest keep their values; only the rules named below stop using them
for hover and for the open entry.

### 4.3 The frame

- **The top bar (both apps)** is `--hd-topbar`, its bottom border gone. The mark sits on a 26-pixel white tile with a
  6-pixel radius (white in both themes, beside the mark's own colours) **(owner)**. The name, the narrow window's
  Navigation and Details and Filters buttons, Help and the person's menu are `--hd-on-topbar` on
  `--hd-topbar-control` faces with `--hd-topbar-control-line` edges. The person's avatar is a white circle with
  `--hd-topbar` initials. The search box (the User app's scope picker and field, the Admin app's find) keeps
  `--hd-field`, with a 1-pixel `--hd-topbar-field-line` edge **(call)**: none in light, where the white field is 6.63:1
  on the bar, and in dark one at 3.94:1 against the bar, as the dark field alone would be 1.2:1 (today's dark edge is
  1.83:1). The scope picker's segment takes `--hd-sidebar`. Anything focusable on the bar draws
  its focus edge in `--hd-topbar-focus` **(call)**: `--hd-focus-edge` is 1.3:1 on the light bar.
- **The Admin app's tag** **(owner: the same bar, option 1)**: "Admin" in `--hd-on-topbar`, a 1-pixel edge of
  `rgb(255 255 255 / 70%)`, no face.
- **The left pane (both apps)** is `--hd-sidebar`. Its section headings are `--hd-section-text`. Its open entry, and
  the My Matters tree's open item, is `--hd-current` with `--hd-current-text`, weight 600 and a 3-pixel
  `--hd-selection-edge` bar at its start, inset 6 pixels top and bottom; the muted client beside a matter takes
  `--hd-current-text` there. Checked Out to Me's count is always the accent fill. The Admin app's left pane follows
  the same rules.
- **The list's heading row** is `--hd-header-tint`, its labels `--hd-section-text`, the sorted column's label
  `--hd-text`.
- **The details' header** (thumbnail to buttons) is `--hd-header-tint` with a `--hd-line` border below.
- **The main area's heading (User app)**: a folder's page shows the folder's kind icon (`kindIcons`' `folderIcon`: a
  folder, a search folder, or the matter's briefcase for its own folder) at 22 pixels before its name. Other views
  keep their headings as they are **(call)**. The breadcrumb's ancestors that are links (a matter, a folder) are
  `--hd-accent-text`. The client, which has no page of its own, stays plain secondary text, so nothing blue is
  unclickable **(call)**. The last crumb stays `--hd-text`.

### 4.4 Selection and hover

- **Selection.** A list's selected row while the list has the focus is the accent fill, as today. Once the focus
  leaves, it is `--hd-selection-inactive` with a 3-pixel `--hd-selection-edge` bar at its start (an inset shadow, so
  the row's width doesn't change). The other users of `--hd-selection-inactive` (SearchPicker's picked row, the
  User app's pressed `views` row) take the new colour without the bar **(call)**.
- **Hover (C2)** **(owner)**: `--hd-hover` with a 1-pixel inset `--hd-hover-edge`, on a list's rows (`Table`), the
  tree's rows (`Tree`), the left panes' entries (both apps' `LeftPane`) and SearchPicker's options. A selected, open or
  drop-target row keeps its own look under the pointer: no hover edge on it. Rows touch, so the edge is inset, as the
  focus ring's is. Tabs' and ToggleButtons' unselected hover moves from `--hd-selection-inactive` to `--hd-hover`, with
  no edge, as they sit on a track **(call)**.
- **Buttons** get a hover too, as the mockups draw it (the shared `Button` has none today) **(call, from the
  mockups)**: a secondary or quiet button takes `--hd-hover` with the 1-pixel inset `--hd-hover-edge`; the accent and
  red buttons darken a little (`filter: brightness(0.95)`), less than a press (0.92). A disabled or pending button
  shows no hover. This reaches every button in both apps.
- **The keyboard's focus** keeps its 2-pixel ring in `--hd-focus-edge`, which is lighter and twice as thick as the
  hover edge, so the two are told apart.

### 4.5 Buttons, tabs and toggles

- **Upload** is the accent button **(owner)**. No other toolbar button changes variant.
- **A secondary button's icon** is `--hd-accent-text`; its label stays `--hd-text`. A disabled one's icon is muted, as
  its label. A kind's icon keeps its kind's colour.
- **Tabs and ToggleButtons** (the details' Properties and Versions, the Admin app's choices): the track is
  `--hd-pill`, and the selected one's label is `--hd-current-text` on its white (dark: `--hd-button-secondary`) face.

## 5. Icon buttons with tooltips

### 5.1 Approaches

The owner was shown three styles ([`04-buttons.html`](2026-12-05-web-polish-mockups/04-buttons.html)): (1) every
action an icon with its name in a tooltip, (2) the main ones labelled and the rest icons, and (3) quiet buttons that
keep their labels. **(owner)** 1. This reverses M6's R94, where the final review kept labels shown because they are
easier to find; the owner chose icons knowing that.

### 5.2 Where

**(owner)** The buttons above the User app's lists and in its details panel. **(call)** That is:

- **The list's toolbar,** wherever `SelectionActions` and the folder's Upload and New Folder are: a folder, search
  results, Recent Documents and Emails, the `#` result and Checked Out to Me. Left to right: **Upload** (the accent),
  **New Folder**, a separator, then one joined group of **Open**, **Preview**, **Download**, **Check Out** (or
  **Release**, which takes its place) and **More**; then at the end the count, as text, and **Filters**, an icon
  with its badge. The Columns button in the heading row is already an icon with a tooltip; it gets the shared
  tooltip.
- **The details' buttons:** one joined group of **Preview** (§6), **Open**, **Download**, **Copy Link** and, while
  the document isn't held, **Check Out**. While it is held, the group ends at Copy Link, and the Check-Out Info (or
  Lock Info) box follows it in the header as today, with its own actions under it as today, labelled: **Check In**
  and **Release** for the person's own check-out from the web page, **Release…** for one on a computer **(call)**.
  M6's punch list put those actions under the information they act on, and one of them throws away unsaved work, so
  a word says what each does. **Edit Properties** is an icon at the top right of the Properties tab, where its button
  is today.
- **Quick Look's bar** keeps its labelled Open and Download **(call)**: the owner's request was the list's toolbar
  and the details. `OpenDownload`, which both use, keeps its labelled form for Quick Look.
- **The Trash's** Restore, Remove… and Empty Trash… keep their labels **(call)**: they can't be undone or are rare,
  and a word says what they do.

### 5.3 The component

- **(call)** `@healdan/ui` gets an icon button: React Aria's `Button` inside a `TooltipTrigger`, taking an icon, a
  `label` and optional `keys`. The label is the button's accessible name and the tooltip's text, so tests and screen
  readers find the same names as today. Screens use it, never React Aria's tooltip directly. A joined group is a
  `Toolbar`-like wrapper of these, with the arrow keys moving between them as React Aria's `Toolbar` does, if the
  builder finds that adds no Tab stops' surprise; otherwise each stays a Tab stop as today.
- **The tooltip** is `--hd-tooltip` with `--hd-on-tooltip` text, 12-pixel type, a 5-pixel radius and a small arrow,
  below the button unless there's no room. It shows on hover after 500 ms, and at once on keyboard focus; once one has
  shown, the next shows at once (React Aria's warm-up). Esc closes it.
- **Keys** show in the tooltip as a chip: Open **Enter** and Preview **Space** (spec M6 §10.5's keys). No other
  button has a key.
- **A disabled button still shows its tooltip when pointed at.** With nothing selected every document action is
  disabled, and a person must still be able to learn what each is. A disabled `<button>` gets no pointer events in
  some browsers, so the trigger is a wrapper around it; the builder picks how, and a test checks it.
- **Icons.** Each action keeps its icon (`useDocumentActions`): Open `external`, Preview `eye`, Download `download`,
  Check Out `pencil` (as the held marker), Release `lockOpen`, New Folder `folderPlus`, Upload `upload`, More `dots`,
  Filters `filter`. **(call)** New: Copy Link a link icon (Tabler's `IconLink`), in its menus too, as copy reads as
  copying the file; Edit Properties `IconAdjustmentsHorizontal`, so it isn't another pencil; Check In, in its menus, a distinct
  icon (Tabler's `IconPencilCheck`, or another the builder finds clearer), as it shares Upload's today.
- **Touch** has no hover, so on a touch screen the names are only for screen readers. Accepted with the owner's choice.
- **Every icon-only button already in either app gets the same tooltip** **(call)**, so the anti-goal holds
  everywhere: in the User app, the tree's and the folder heading's ⋯ menus, My Matters' +, the narrow window's
  Navigation and Details and Filters, the PDF viewer's page and zoom buttons, Quick Look's dock, the reading pane's
  and Filters' close buttons, an email's attachment buttons and the Columns button; in both apps, the shell's Help and
  person's menu; and the Admin app's own. So the icon button works as a menu's trigger too. Each keeps its accessible
  name as it is.

### 5.4 The Admin app

Its buttons keep their labels **(call)**: its pages are forms and lists of records, where a word is clearer, and they
weren't part of the owner's request. It gets the shared tooltip wherever it already has an icon-only button (§5.3).

**Changed on 2026-12-29 (owner).** The Admin app takes icon buttons too, as drawn in the
[mockups](2026-12-29-admin-icon-buttons-mockups/) and chosen there: a page's actions, a list's utilities and a row's Edit,
Rename and Remove. Its main buttons, forms and dialogs keep their words, as does what changes how a person signs in, in
the User page's **⋯** menu. The Developer Guide's Icon Buttons and Tooltips lists which are which.

## 6. The thumbnail's Preview

**(owner: T3)** ([`05-thumbnail-and-versions.html`](2026-12-05-web-polish-mockups/05-thumbnail-and-versions.html))
Nothing sits on the thumbnail. Preview leads the details' group (§5.2). A click on the thumbnail (or the kind's icon
that stands in for a missing one) still opens Quick Look; it isn't a Tab stop, as the group's Preview is the
keyboard's way, and it shows the hover edge under the pointer **(call)**.

## 7. The Versions tab

**(owner: V1, Timeline)** The same rows, rules and loading as today (`Versions.tsx`, #303), drawn as a timeline:

- **A line** (2 pixels, `--hd-line`) runs down the left, with a 10-pixel dot per version: a ring in `--hd-accent-text`,
  filled for the newest version.
- **A version's first line:** **Version n** in bold; beside it, when its newest row isn't n.0, **Latest n.m** muted
  (the words kept, though the mockup showed the number alone **(call)**, as the User Guide uses them); a **Current**
  tag (`--hd-current`, `--hd-current-text`) on the newest version; and at the line's end its Preview and Download as
  small icon buttons with tooltips that name the row, as their names do now ("Preview Version 1.1").
- **Who and when** under it: an 18-pixel circle of the person's initials (`--hd-current` with `--hd-current-text`),
  the name, and the date and time on the line below in secondary text. No name, no circle.
- **A row that kept the file** (Properties Changed, Moved, Renamed, Same File as …) shows its words as a tag
  (`--hd-pill`, `--hd-text`) under who and when, not in italics.
- **A comment** is a note under them: `--hd-header-tint`, a 3-pixel `--hd-hover-edge` bar at its start.
- **Earlier rows:** the disclosure ("1 Earlier", "3+ Earlier") is a quiet button in `--hd-accent-text` with its
  chevron. Opened, the earlier rows hang from a dotted branch under the version, each with its number (1.0), who and
  when, and its two icons.
- **The row a `#` named** is `--hd-selection-inactive` with the `--hd-selection-edge` bar, as a selected row.
- **Hover** on a version: §4.4's fill and edge.
- **Show More Versions** stays a labelled button.

## 8. The tree's spacing

**(owner: N1)** ([`06-my-matters-tree.html`](2026-12-05-web-polish-mockups/06-my-matters-tree.html)) In the shared
`Tree`, so the left pane's My Matters, the Admin app's Workspace Editor and any other tree get it:

| | Today | N1 |
| --- | --- | --- |
| Indent per level | 24 (`--hd-space-6`) | 16 (`--hd-space-5`), so a folder's chevron sits under its parent's icon |
| Chevron's column | 16 | 12 |
| Chevron to icon | 8 | 4 |
| Icon to name | 8 | 6 |
| A name starts (levels 1, 2, 3, from the pane's edge) | 64, 88, 112 | 54, 70, 86 |

A leaf's spacer is 12. **(call)** The chevron's button keeps a 16-pixel-wide hit area by covering the 4-pixel gap after
it, so it is no harder to hit than today. The flat entries above the tree (Recent, Recent Matters) don't change.

## 9. Accessibility

Measured with WCAG's formula on the values in §4.2:

| Pair | Light | Dark | Needs |
| --- | --- | --- | --- |
| `--hd-on-topbar` on `--hd-topbar` | 6.63 | 11.58 | 4.5 |
| `--hd-topbar-focus` on `--hd-topbar` | 6.63 | 11.58 | 3 |
| the search box against `--hd-topbar` (light its field, dark its edge) | 6.63 | 3.94 | 3 |
| `--hd-text-secondary` on `--hd-sidebar` | 4.51 | 6.99 | 4.5 |
| `--hd-section-text` on `--hd-sidebar` | 5.90 | 7.16 | 4.5 |
| `--hd-current-text` on `--hd-current` | 6.33 | 6.67 | 4.5 |
| `--hd-text` on `--hd-selection-inactive` | 13.64 | 8.19 | 4.5 |
| `--hd-text-secondary` on `--hd-hover` | 4.79 | 5.97 | 4.5 |
| `--hd-hover-edge` against `--hd-window` | 3.69 | 3.79 | 3 |
| `--hd-hover-edge` against `--hd-sidebar` | 3.27 | 3.51 | 3 |
| `--hd-selection-edge` on `--hd-selection-inactive` | 4.48 | 3.99 | 3 |
| a secondary button's icon (`--hd-accent-text` on `--hd-button-secondary`) | 5.53 | 3.85 | 3 |
| a selected tab's label (`--hd-current-text` on `--hd-button-secondary`) | 8.21 | 7.07 | 4.5 |
| the weakest kind icon on `--hd-current` | 4.00 | 3.28 | 3 |
| the weakest kind icon on `--hd-selection-inactive` | 4.20 | 3.60 | 3 |
| the weakest kind icon on `--hd-pill` | 4.14 | 4.55 | 3 |

Secondary text on `--hd-selection-inactive` (4.11, 4.13) and `--hd-pill` (light 4.05) stays below AA, as today, so
those surfaces keep holding `--hd-text` only. `--hd-text-secondary` on the light sidebar passes by 0.01: if a nudge
elsewhere tips it, darken the sidebar's tint a little, never the text.

## 10. Tests

- **`tokens.test.ts`:** the new surfaces in its lists: `--hd-hover` and `--hd-header-tint` with every text colour
  (PLAIN); `--hd-current` with `--hd-current-text` and `--hd-text`; `--hd-on-topbar` and `--hd-topbar-focus` on
  `--hd-topbar`; the dark `--hd-topbar-field-line` and the light `--hd-field` against `--hd-topbar` at 3:1;
  `--hd-on-tooltip` on `--hd-tooltip`; `--hd-hover-edge` against `--hd-window` and `--hd-sidebar` at
  3:1; `--hd-selection-edge` on `--hd-selection-inactive` and `--hd-current` at 3:1; `--hd-current-text` on
  `--hd-button-secondary`; and `--hd-current`, `--hd-hover` and `--hd-header-tint` in `KIND_SURFACES`.
- **`icons.test.tsx`** stays green: Upload's accent fill already sets `--hd-icon-on-fill`.
- **The icon button:** its name, the tooltip on hover and on focus, the keys' chip, Esc, a disabled button's tooltip,
  as a menu's trigger, and axe.
- **`Button`:** the hover on a secondary, quiet, accent and red button, and none on a disabled or pending one.
- **The views' and details' tests** that find buttons by visible text find them by role and name, which don't change;
  a test that read a label's text, or clicked the thumbnail's Preview, changes with it. `Versions` tests cover the
  Current tag, the circles, the kept-file tag and the `#` row's look.
- **`Tree` tests** for the spacing (computed styles) and the chevron's hit area.
- **Browser specs:** `e2e/a11y.spec.ts` (axe, both themes) and `e2e/keyboard.spec.ts` run as they do; any spec that
  used the thumbnail's Preview or a label's text changes.
- **By hand,** in both themes and a narrow window: each screen of both apps, the bar's focus ring, hover against
  selection and focus, tooltips on disabled buttons.

## 11. Docs

- **The Developer Guide's The Web App:** The Colour, Type and Spacing Settings (the new tokens and what each is for,
  hover's fill and edge, the bar's focus edge), Kind Colours' list of surfaces, The Look in the Dark (the mark's
  tile), and a short section on icon buttons and tooltips (the component, keys, disabled buttons, the Trash's and Admin
  app's labelled buttons).
- **`tokens.css`'s opening comment:** the web apps' palette, which began as the helper's (its polish spec §4.1) and now
  adds the frame and states above, until the helper follows.
- **The User Guide:** pages that name a button's place or look, as Previews' "the one on the thumbnail", Versions' rows
  and Getting Around's toolbar, and every picture of the User app the change makes wrong (most of the 48; not the
  helper's or Office's), retaken as Writing Docs says (headless Chrome at 1280 × 800, `TZ=Europe/London`, the demo
  stack, light mode).
- **The Admin Guide:** any picture of the Admin app the change makes wrong.
- **Specs:** M6's §6.1 (the toolbar's and details' buttons, R94 reversed, the thumbnail's Preview), §6.8 (colours no
  longer the helper's alone) and the Admin app spec's top bar, each with a "changed after" note pointing here.

## 12. Delivery

**(call)** One pull request on `master` after #344, as its docs and pictures belong with the code. Built in this order,
so each step can be checked before the next: the tokens and their tests; the frame (top bars, left panes, the tag);
selection and hover in the shared components; the tree's spacing; the icon button and tooltip; the toolbar and the
details' buttons; the thumbnail; the Versions timeline; the docs and pictures. The owner checks it by hand on a stack
before merging.

**Follow-up (owner):** the Healdan Helper's palette, in a session of its own, so the helper matches.

## 13. Left to the builder

- Exact values within §9's limits, where a token must move a little to pass `tokens.test.ts`.
- How a disabled icon button keeps its tooltip (§5.3), and whether the joined groups use React Aria's `Toolbar`.
- Check In's icon (§5.3).
- Which pictures need retaking, by looking at each.
