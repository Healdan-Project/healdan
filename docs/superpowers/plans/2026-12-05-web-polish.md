# Web Apps Polish Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Give both web apps more of Healdan's blues (a brand bar, tinted panes, a blue selection and a clear hover), icon
buttons with tooltips in the User app's toolbar and details, a clean thumbnail, a Versions timeline and a tighter tree.

**Architecture:** Colours are tokens in `@healdan/ui`'s `tokens.css`, read by the shared components (`packages/ui`),
the shell's frame pieces (`packages/shell`) and each app's frame CSS. A new `Tooltip` and `IconButton` in `@healdan/ui`
carry every icon-only button's name. The User app's toolbar and details panel are rebuilt on them; the Versions tab
keeps its rules and loading and changes only its markup and styles.

**Tech Stack:** React 19, TypeScript 5.9, CSS Modules, React Aria Components 1.22, Tabler icons 3.51, Vitest with jsdom,
Playwright for the browser specs, Hugo for the docs site.

**Spec:** [`docs/superpowers/specs/2026-12-05-web-polish-design.md`](../specs/2026-12-05-web-polish-design.md), with
its mockups in [`2026-12-05-web-polish-mockups/`](../specs/2026-12-05-web-polish-mockups/README.md). Read both; the
spec wins where they differ.

## Global Constraints

- Every colour is a token in `healdan-web/web/packages/ui/src/tokens.css`, light and dark. No colour value in a
  component's or an app's CSS, but `rgb(255 255 255 / n%)` overrides scoped to the top bar (Task 5).
- Token values are the spec's §4.2 table, exactly, unless `tokens.test.ts` needs one nudged; a nudge keeps the look and
  is noted in the commit.
- Shared code lives in `packages/ui` or `packages/shell`, never copied into an app.
- Screens import React Aria only through `@healdan/ui` (ESLint refuses it elsewhere).
- Every word is in a catalogue: shared ones in `packages/ui/src/strings/en-US.ts`, US English, Title Case labels.
- No existing button's accessible name changes. Tests and the browser specs find buttons by role and name.
- New source files open with `SPDX-FileCopyrightText: 2026 The Healdan Project` and
  `SPDX-License-Identifier: LGPL-3.0-only` in their comment syntax.
- No upstream (LogicalDOC) file changes.
- Docs: British spelling, Title Case headings, per the Developer Guide's Writing Docs.
- Run commands from `healdan-web/web`: one file with `npx vitest run <path>`; everything with `npm test`,
  `npm run typecheck` and `npm run lint`.

## Review Focus

1. **Nothing selected:** every document button in the toolbar is disabled, and pointing at one must still show its
   name. Pinned in Task 4 (`IconButton.test.tsx`) and Task 7 (`Toolbar` with no selection).
2. **Esc with a tooltip showing:** inside Quick Look, a dialog or a narrow window's pane, Esc must still close the
   surrounding overlay in one press when the focused icon button's tooltip shows. Pinned in Task 4 and Task 11.
3. **The narrow window:** the top bar's Navigation and Details and Filters buttons sit on the blue bar, with the bar's
   faces and white focus edge, and the left pane opened over the list keeps its tint. Pinned in Task 5.
4. **A document with no thumbnail:** the kind's icon stands in, and a click on it still opens Quick Look. Pinned in
   Task 8.
5. **A version with no person, and a `#` that names an earlier row of a closed version:** no initials circle; the
   version's own row takes the selection's look. Pinned in Task 9.

---

### Task 1: Tokens

**Files:**
- Modify: `healdan-web/web/packages/ui/src/tokens.css`
- Test: `healdan-web/web/packages/ui/src/tokens.test.ts`

**Interfaces:**
- Produces: the tokens in spec §4.2, light and dark: `--hd-topbar`, `--hd-on-topbar`, `--hd-topbar-control`,
  `--hd-topbar-control-line`, `--hd-topbar-focus`, `--hd-topbar-field-line`, `--hd-selection-edge`, `--hd-current`,
  `--hd-current-text`, `--hd-hover`, `--hd-hover-edge`, `--hd-header-tint`, `--hd-section-text`, `--hd-tooltip`,
  `--hd-on-tooltip`; and the new values of `--hd-sidebar`, `--hd-pill` and `--hd-selection-inactive`.

- [ ] **Step 1: Commit the design, its mockups and this plan**

```bash
git add docs/superpowers/specs/2026-12-05-web-polish-design.md docs/superpowers/specs/2026-12-05-web-polish-mockups docs/superpowers/plans/2026-12-05-web-polish.md
git commit -m "Web apps polish: design, mockups and plan"
```

- [ ] **Step 2: Write the failing tests in `tokens.test.ts`**

  - Add `'hover'` and `'header-tint'` to `PLAIN`, and `'current'`, `'hover'` and `'header-tint'` to `KIND_SURFACES`.
  - Add `['--hd-current-text', '--hd-current']`, `['--hd-text', '--hd-current']`, `['--hd-on-topbar', '--hd-topbar']`,
    `['--hd-on-tooltip', '--hd-tooltip']`, `['--hd-current-text', '--hd-button-secondary']` and
    `['--hd-section-text', '--hd-sidebar' | '--hd-header-tint' | '--hd-window']` to `PAIRS` (AA, 4.5).
  - New `it.each` inside the scheme loop, each at 3:1:
    - `${scheme}: the bar's focus edge shows on it`: `--hd-topbar-focus` on `--hd-topbar`.
    - `${scheme}: the search box shows on the bar`: when `--hd-topbar-field-line` is `transparent`, `--hd-field`
      against `--hd-topbar`; otherwise `--hd-topbar-field-line` against `--hd-topbar`.
    - `${scheme}: the hover edge shows on --hd-%s`, for `window` and `sidebar`.
    - `${scheme}: the selection edge shows on --hd-%s`, for `selection-inactive` and `current`.
    - `${scheme}: a secondary button's icon shows`: `--hd-accent-text` on `--hd-button-secondary`.
  - `contrast()` takes six-digit hex only: the `rgb(… / n%)` tokens (`--hd-topbar-control`, `--hd-topbar-control-line`)
    and `transparent` are never passed to it.

- [ ] **Step 3: Run the tests to see them fail**

Run: `npx vitest run packages/ui/src/tokens.test.ts`
Expected: FAIL, the new tokens undefined.

- [ ] **Step 4: Add the tokens to `tokens.css`**

The values in spec §4.2, light in `:root` and dark in the `prefers-color-scheme: dark` block (both blocks name
every new token whose dark value differs). Rewrite the file's opening comment: the web apps' palette, which began as
the Healdan Helper's (its polish spec §4.1) and adds the frame, selection, hover and tooltip tokens of
`2026-12-05-web-polish-design.md`, until the helper follows; keep its notes on which surfaces hold `--hd-text` only.

- [ ] **Step 5: Run the tests to see them pass**

Run: `npx vitest run packages/ui/src/tokens.test.ts`
Expected: PASS. Then `npx vitest run packages/ui` stays green (`Table.test.tsx`'s pressed-button grey is
`--hd-pressed`, which doesn't change).

- [ ] **Step 6: Commit**

```bash
git add healdan-web/web/packages/ui/src/tokens.css healdan-web/web/packages/ui/src/tokens.test.ts
git commit -m "Web polish: the frame, selection, hover and tooltip tokens"
```

---

### Task 2: Buttons, tabs and toggles

**Files:**
- Modify: `packages/ui/src/components/Button.module.css`, `Tabs.module.css`, `ToggleButtons.module.css`
- Test: `packages/ui/src/components/Button.test.tsx`, `Tabs.test.tsx`, `ToggleButtons.test.tsx`

**Interfaces:**
- Consumes: Task 1's tokens.
- Produces: a hover on every `Button` (spec §4.4) and the accent icon on secondary buttons (§4.5), which Tasks 4 to 10
  rely on.

- [ ] **Step 1: Write the failing tests**

  - `Button.test.tsx`, `it('gives a secondary and a quiet button the hover fill and edge, and the accent and red ones a
    darker face')`: read `Button.module.css?raw` and match a rule for `.button[data-hovered]` that isn't
    `.default`/`.danger` with `var(--hd-hover)` and `inset 0 0 0 1px var(--hd-hover-edge)`, and a rule for
    `.default[data-hovered]` and `.danger[data-hovered]` with `brightness(0.95)`; and that `[data-disabled]` and
    `[data-pending]` rules come after them and take the hover away.
  - `Button.test.tsx`, `it('draws a secondary button's icon in the accent and its label in the text colour')`: render
    `<Button><Icon name="download" /> Download</Button>`; the `svg`'s computed colour is `rgb(12, 105, 192)` and the
    button's is `rgb(29, 29, 31)`; disabled, the `svg`'s is the muted text's, `rgb(142, 142, 147)`.
  - `Tabs.test.tsx` and `ToggleButtons.test.tsx`, `it('names the selected one in the current text colour')`: the
    selected tab's or button's computed colour is `rgb(10, 79, 148)`; and a CSS-text match that the unselected hover
    uses `var(--hd-hover)`, not `var(--hd-selection-inactive)`.

- [ ] **Step 2: Run them to see them fail**

Run: `npx vitest run packages/ui/src/components/Button.test.tsx packages/ui/src/components/Tabs.test.tsx packages/ui/src/components/ToggleButtons.test.tsx`
Expected: FAIL.

- [ ] **Step 3: Change the three stylesheets**

Button: the hover rules above; a secondary (and quiet) button's `svg:not([data-kind])` takes `--hd-accent-text`, its
disabled or pending one the muted text; the pressed rule stays as it is (`brightness(0.92)`). Tabs and ToggleButtons:
the selected one's `color: var(--hd-current-text)`; the unselected hover `background: var(--hd-hover)` with no edge;
the track keeps `var(--hd-pill)`.

- [ ] **Step 4: Run them to see them pass**

Same command. Expected: PASS. Then `npx vitest run packages/ui` stays green.

- [ ] **Step 5: Commit**

```bash
git commit -am "Web polish: button hover, accent icons and the selected tab's colour"
```

---

### Task 3: Selection and hover in lists and trees, and the tree's spacing

**Files:**
- Modify: `packages/ui/src/components/Table.module.css`, `Tree.module.css`, `SearchPicker.module.css`,
  `apps/user/src/views/views.module.css` (the pressed `.row`)
- Test: `packages/ui/src/components/Table.test.tsx`, `Tree.test.tsx`, `SearchPicker.test.tsx`

**Interfaces:**
- Consumes: Task 1's tokens.
- Produces: the selection, hover, open-item and heading-row looks of spec §4.3 and §4.4, and the tree's spacing of §8.

- [ ] **Step 1: Write the failing tests**

  - `Table.test.tsx`, `it('marks a selected row blue with an edge once the list loses the focus')`: select a row, move
    the focus out; its computed background is `rgb(219, 233, 248)`, and a CSS-text match finds `.row[data-selected]`
    with `inset 3px 0 0 var(--hd-selection-edge)`. With the focus back, the background is `rgb(12, 105, 192)` as today.
  - `Table.test.tsx`, `it('draws a hovered row with the hover fill and edge, but not a selected or dropping one')`:
    CSS-text matches for `.row[data-hovered]:not([data-selected]):not([data-dropping])` with `var(--hd-hover)` and
    `inset 0 0 0 1px var(--hd-hover-edge)`.
  - `Table.test.tsx`, `it('tints the heading row')`: a heading's computed background is `rgb(245, 248, 252)` and its
    colour `rgb(63, 95, 128)`; the sorted column's label stays `rgb(29, 29, 31)`.
  - `Tree.test.tsx`, `it('draws the open item in the current colours with an edge')`: the current row's computed
    background is `rgb(211, 228, 246)`, its colour `rgb(10, 79, 148)`, and a CSS-text match finds its 3-pixel
    `--hd-selection-edge` bar inset 6 pixels top and bottom.
  - `Tree.test.tsx`, `it('draws a hovered item with the hover fill and edge')`: a CSS-text match as the Table's.
  - `Tree.test.tsx`, `it('indents 16 pixels a level, with a 12-pixel chevron, 4 pixels to the icon and 6 to the name')`:
    a second-level item's computed `padding-inline-start` is `16px`; the chevron's and the spacer's width `12px`; and
    CSS-text matches for the row's gap of 6 pixels and the chevron's and spacer's `-2px` end margin (or whatever pair
    gives 4 and 6).
  - `Tree.test.tsx`, `it('keeps the chevron 16 pixels wide to a pointer')`: a CSS-text match for a hit area that
    covers the 4-pixel gap after it (such as `.chevron::after` with `inset-inline-end: -4px`), the chevron
    `position: relative`.
  - `SearchPicker.test.tsx`, `it('marks the picked option blue and a hovered one with the hover')`: the picked option's
    computed background `rgb(219, 233, 248)`; a CSS-text match for the hovered option's fill and edge.

- [ ] **Step 2: Run them to see them fail**

Run: `npx vitest run packages/ui/src/components/Table.test.tsx packages/ui/src/components/Tree.test.tsx packages/ui/src/components/SearchPicker.test.tsx`
Expected: FAIL.

- [ ] **Step 3: Change the stylesheets**

Table: `.row[data-selected]` adds the edge as an inset shadow (no width change); the focused accent rule keeps no edge;
`.row[data-hovered]` as tested; `.column` takes `--hd-header-tint` and `--hd-section-text`. Tree: hover and current as
tested (the current row's text `--hd-current-text`, weight 600); the drop target keeps `--hd-pill` with its outline;
spacing per spec §8. SearchPicker: hover and picked as tested. `views.module.css`'s pressed `.row` keeps
`--hd-selection-inactive` (now blue), no edge.

- [ ] **Step 4: Run them to see them pass**

Same command. Expected: PASS. Then `npx vitest run packages/ui apps/user/src/views` stays green.

- [ ] **Step 5: Commit**

```bash
git commit -am "Web polish: blue selection, the hover edge, tinted headings and a tighter tree"
```

---

### Task 4: Tooltip and IconButton

**Files:**
- Create: `packages/ui/src/components/Tooltip.tsx`, `Tooltip.module.css`, `IconButton.tsx`, `ButtonGroup.tsx`,
  `ButtonGroup.module.css`
- Modify: `packages/ui/src/components/Menu.tsx` (a `tooltip` prop), `packages/ui/src/icons.ts` (three icons),
  `packages/ui/src/index.ts`, `packages/ui/src/strings/en-US.ts`
- Test: `packages/ui/src/components/IconButton.test.tsx`, `Menu.test.tsx`

**Interfaces:**
- Consumes: Task 2's Button hover.
- Produces:
  - `Tooltip({ label, keys, children }: { label: string; keys?: string; children: ReactElement }): JSX.Element`: React
    Aria's `TooltipTrigger` (`delay={500}`, the warm-up React Aria gives) round `children`, and its `Tooltip` with an
    `OverlayArrow`, `--hd-tooltip` and `--hd-on-tooltip`, 12-pixel type, a 5-pixel radius, below by default. `keys`
    shows after the label in a `<kbd>`.
  - `IconButton(props: IconButtonProps)`, where `IconButtonProps extends Omit<ButtonProps, 'children' | 'aria-label'>`
    with `icon: IconName`, `label: string` (the tooltip, and the accessible name unless `name` is given),
    `name?: string` (an accessible name that differs, as Filters' "Filters 2 in Use"), `keys?: string`,
    `badge?: ReactNode` (drawn after the icon) and `size?: 'regular' | 'small'`. Regular is 30 by 28 with a 16-pixel
    icon; small (the Versions rows') 26 by 24 with a 15-pixel icon. `variant` passes through, so a row's icons can be
    `quiet`.
  - `ButtonGroup({ label, children }: { label?: string; children: ReactNode })`: a `role="group"` whose buttons join
    into one outlined bar (shared edge, rounded ends, a 1-pixel `--hd-button-secondary-line` divider). Each button stays
    its own Tab stop, as today.
  - `Menu` gets `tooltip?: string` and `keys?: string`: set, the trigger is wrapped in `Tooltip`.
  - `icons.ts`: `link` (`IconLink`), `adjustments` (`IconAdjustmentsHorizontal`), `pencilCheck` (`IconPencilCheck`).
  - Strings: `'keys.enter': 'Enter'`, `'keys.space': 'Space'`.

- [ ] **Step 1: Write the failing tests in `IconButton.test.tsx`**

  - `it('is named by its label and shows it in a tooltip on hover')`: render `<IconButton icon="download"
    label="Download" />`; `getByRole('button', { name: 'Download' })`; hover; after 500 ms (fake timers) a
    `role="tooltip"` reads "Download".
  - `it('shows the tooltip at once on keyboard focus, with its keys')`: `keys="Space"`; Tab to it; the tooltip reads
    "Preview" and holds a `kbd` "Space".
  - `it('shows a disabled button's tooltip when pointed at')`: `isDisabled`; hover the button's wrapper; the tooltip
    shows; the button is still `disabled` and has its name.
  - `it('takes a name that differs from its label')`: `label="Filters" name="Filters 2 in Use"`: the button's name is
    the latter, the tooltip the former.
  - `it('closes the tooltip and the dialog around it with one Esc')`: inside `Dialog`, focus the button (tooltip
    showing), press Esc once: the dialog's `onClose` is called. If React Aria needs two presses, the component closes
    the tooltip and lets the key through.
  - `it('passes axe')`: `expectNoAxeViolations` with a tooltip showing.
  - `ButtonGroup`: `it('joins its buttons into one group, each a Tab stop')`.
  - `Menu.test.tsx`, `it('shows a tooltip on its trigger when given one, and still opens')`.

- [ ] **Step 2: Run them to see them fail**

Run: `npx vitest run packages/ui/src/components/IconButton.test.tsx packages/ui/src/components/Menu.test.tsx`
Expected: FAIL, the modules missing.

- [ ] **Step 3: Write `Tooltip`, `IconButton`, `ButtonGroup`, `Menu`'s prop, the icons and strings, and export them**

A disabled `<button>` gets no pointer events in every browser, so `IconButton` wraps it in a `span` that is the tooltip's
hover target when disabled (a controlled `TooltipTrigger` opened by `useHover` on the span); the button keeps its
`disabled` attribute and isn't made focusable.

- [ ] **Step 4: Run them to see them pass**

Same command. Expected: PASS. Then `npm run typecheck` and `npx vitest run packages/ui`.

- [ ] **Step 5: Commit**

```bash
git add healdan-web/web/packages/ui/src
git commit -m "Web polish: Tooltip, IconButton and ButtonGroup"
```

---

### Task 5: The top bars

**Files:**
- Modify: `apps/user/src/frame/TopBar.module.css`, `apps/user/src/frame/TopBar.tsx`, `apps/admin/src/frame/TopBar.module.css`,
  `apps/admin/src/frame/TopBar.tsx`, `apps/user/src/search/SearchBox.module.css`, `apps/admin/src/frame/FindBox.module.css`,
  `packages/shell/src/frame/PersonMenu.module.css`, `PersonMenu.tsx`, `HelpMenu.tsx`
- Test: `apps/user/src/frame/TopBar.test.tsx`, `apps/admin/src/frame/TopBar.test.tsx`, `apps/user/src/frame/Narrow.test.tsx`

**Interfaces:**
- Consumes: Task 1's `--hd-topbar*` tokens; Task 4's `Menu` `tooltip` prop.
- Produces: the bar of spec §4.3 in both apps.

- [ ] **Step 1: Write the failing tests**

  - User `TopBar.test.tsx`, `it('is the brand blue, with its name and controls in white')`: the `header`'s computed
    background `rgb(11, 93, 171)`; the brand link's colour `rgb(255, 255, 255)`; Help's button colour
    `rgb(255, 255, 255)`.
  - `it('draws the mark on a white tile')`: the brand's mark wrapper's computed background `rgb(255, 255, 255)`.
  - `it('names Help and the person's menu in tooltips')`: hover each: tooltips "Help" (the `help.menu` string) and the
    person's name.
  - `it('draws the focus edge in white on the bar')`: a CSS-text match that the bar's controls set
    `--hd-focus-edge: var(--hd-topbar-focus)`.
  - `it('keeps the search box's own colours')`: the search field's text colour stays `rgb(29, 29, 31)`.
  - Admin `TopBar.test.tsx`, `it('draws the Admin tag in white on the bar')`: the tag's colour `rgb(255, 255, 255)`,
    no background.
  - `Narrow.test.tsx`, `it('draws the narrow window's buttons on the bar')`: Navigation and Details and Filters'
    computed colour `rgb(255, 255, 255)`.

- [ ] **Step 2: Run them to see them fail**

Run: `npx vitest run apps/user/src/frame/TopBar.test.tsx apps/admin/src/frame/TopBar.test.tsx apps/user/src/frame/Narrow.test.tsx`
Expected: FAIL.

- [ ] **Step 3: Restyle the bars**

Each bar is `--hd-topbar`, no bottom border, and sets `--hd-field-line: var(--hd-topbar-field-line)` for the search box.
Its controls (the narrow window's buttons and `.right`) are wrapped or classed so they alone set:
`--hd-text: var(--hd-on-topbar)`, `--hd-button-secondary: var(--hd-topbar-control)`,
`--hd-button-secondary-line: var(--hd-topbar-control-line)`, `--hd-focus-edge: var(--hd-topbar-focus)`,
`--hd-hover: rgb(255 255 255 / 22%)`, `--hd-hover-edge: rgb(255 255 255 / 60%)` and the avatar's two below; the search
box sits outside them. The brand's text is `--hd-on-topbar`, and `Mark` sits in a 26-pixel tile of `--hd-on-topbar` (white in both
themes) with a 6-pixel radius. `PersonMenu.module.css`'s avatar reads `var(--hd-avatar, var(--hd-pill))` and
`var(--hd-on-avatar, var(--hd-text))`; the bar sets them to `--hd-on-topbar` and `--hd-topbar`. `HelpMenu` and
`PersonMenu` pass `tooltip` (Help's label; the person's name, or `person.menu`). The Admin tag: `--hd-on-topbar` text,
a 1-pixel `rgb(255 255 255 / 70%)` edge, no face. Popovers render outside the bar, so menus keep their own colours.

- [ ] **Step 4: Run them to see them pass**

Same command. Expected: PASS. Then `npx vitest run apps/user/src/frame apps/admin/src/frame`.

- [ ] **Step 5: Commit**

```bash
git commit -am "Web polish: the brand bar in both apps"
```

---

### Task 6: The left panes

**Files:**
- Modify: `apps/user/src/frame/LeftPane.module.css`, `apps/admin/src/frame/LeftPane.module.css`
- Test: `apps/user/src/frame/LeftPane.test.tsx`, `apps/admin/src/frame/LeftPane.test.tsx`,
  `apps/user/src/frame/Narrow.test.tsx`

**Interfaces:**
- Consumes: Task 1's tokens; Task 3's tree looks.
- Produces: spec §4.3's left pane.

- [ ] **Step 1: Write the failing tests**

  - User, `it('tints the pane and its headings')`: the `nav`'s computed background `rgb(237, 242, 248)`; a section
    heading's colour `rgb(63, 95, 128)`.
  - User, `it('marks the open entry in the current colours, with an edge')`: the `aria-current="page"` entry's
    background `rgb(211, 228, 246)`, colour `rgb(10, 79, 148)`, its client's colour the same; a CSS-text match for the
    3-pixel `--hd-selection-edge` bar.
  - User, `it('fills Checked Out to Me's count with the accent')`: its badge's background `rgb(12, 105, 192)` whether
    or not the entry is open.
  - User, `it('draws a hovered entry with the hover fill and edge')`: CSS-text match.
  - Admin: the same open-entry and hover tests on its entries.
  - `apps/user/src/frame/Narrow.test.tsx`, `it('keeps the pane's tint when it opens over the list')`: in a narrow
    window, with Navigation pressed, the pane's computed background is `rgb(237, 242, 248)`.

- [ ] **Step 2: Run them to see them fail**

Run: `npx vitest run apps/user/src/frame/LeftPane.test.tsx apps/admin/src/frame/LeftPane.test.tsx`
Expected: FAIL.

- [ ] **Step 3: Restyle both panes**

Per the tests: section headings `--hd-section-text`; `.entry:hover` (not the open one) the hover fill and edge; the open
entry `--hd-current`, `--hd-current-text`, weight 600, the bar as an inset pseudo-element; the badge always the accent
fill with `--hd-accent-on-fill`.

- [ ] **Step 4: Run them to see them pass**

Same command. Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git commit -am "Web polish: the left panes"
```

---

### Task 7: The User app's toolbar, heading and breadcrumb

**Files:**
- Modify: `apps/user/src/actions/ActionControls.tsx` (add `ActionIconButton`), `SelectionActions.tsx`, `MoreMenu.tsx`,
  `apps/user/src/filing/UploadButton.tsx`, `apps/user/src/organising/NewFolder.tsx` (`NewFolderButton`),
  `apps/user/src/filters/FiltersButton.tsx`, `apps/user/src/views/Toolbar.tsx`, `views.module.css`, `FolderView.tsx`,
  `apps/user/src/views/Breadcrumb.tsx`
- Test: `apps/user/src/views/Toolbar.test.tsx`, `FolderView.test.tsx`, `apps/user/src/filters/FiltersButton.test.tsx`

**Interfaces:**
- Consumes: Task 4's `IconButton`, `ButtonGroup`, `Menu`'s `tooltip`, `keys.*` strings.
- Produces: `ActionIconButton({ action, keys }: { action: DocumentAction; keys?: string }): JSX.Element` (an `IconButton`
  from a `DocumentAction`'s `icon`, `label`, `isDisabled`, `isPending` and `perform`), used by Task 8 too.

- [ ] **Step 1: Write the failing tests**

  - `Toolbar.test.tsx` (or `FolderView.test.tsx` where the folder's buttons are), `it('lays the toolbar out as icons:
    Upload, New Folder, then the document's group')`: buttons by name in order: Upload, New Folder, then inside one
    `role="group"` Open, Preview, Download, Check Out, More; none shows its label as text; Upload's computed background
    is `rgb(12, 105, 192)`.
  - `it('names every button in a tooltip, with Enter for Open and Space for Preview')`.
  - `it('shows each disabled button's name with nothing selected')`: no selection; hover Download; the tooltip reads
    "Download".
  - `it('puts Release in Check Out's place for the person's own check-outs')` (the existing rule, now as an icon,
    `lockOpen`).
  - `FiltersButton.test.tsx`: `it('is a funnel named "Filters", its badge counting the filters in use')`: the
    accessible name stays `filters.buttonInUse`'s with a count; the tooltip reads "Filters".
  - `FolderView.test.tsx`: `it('puts the folder's icon before its name')` (a matter's own folder the briefcase, a
    search folder its icon, via `kindIcons`' `folderIcon`), and `it('draws the breadcrumb's links blue and the client
    grey')`: a matter crumb's link colour `rgb(12, 105, 192)`, the client's `rgb(110, 110, 115)`, the last crumb
    `rgb(29, 29, 31)`.

- [ ] **Step 2: Run them to see them fail**

Run: `npx vitest run apps/user/src/views/Toolbar.test.tsx apps/user/src/views/FolderView.test.tsx apps/user/src/filters/FiltersButton.test.tsx`
Expected: FAIL.

- [ ] **Step 3: Rebuild the buttons**

`UploadButton` becomes an accent `IconButton` (`upload`), keeping its Option-press and refusal toast; `NewFolderButton`
an `IconButton` (`folderPlus`); a 1-by-20-pixel `--hd-line` separator after them in folder views; `SelectionActions`
renders `ActionIconButton`s in a `ButtonGroup` (Open with `keys={t('keys.enter')}`, Preview with `t('keys.space')`),
then `MoreMenu`, whose `Menu` gets `tooltip={t('organising.more')}`; `FiltersButton` an `IconButton` (`filter`) with
`badge` and `name`. The toolbar no longer needs to wrap at 1,280 pixels; its `flex-wrap` stays for narrow windows.
The folder heading's icon is 22 pixels; the breadcrumb's `a` takes `--hd-accent-text`, its plain-text client stays
`--hd-text-secondary`. Update any existing test in `apps/user/src` that read a toolbar label's text.

- [ ] **Step 4: Run them to see them pass**

Same command, then `npx vitest run apps/user/src`. Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git commit -am "Web polish: the toolbar as icon buttons, the folder's icon and blue breadcrumbs"
```

---

### Task 8: The details panel's header and the thumbnail

**Files:**
- Modify: `apps/user/src/details/DetailsPanel.tsx`, `details.module.css`, `apps/user/src/actions/CheckoutControls.tsx`,
  `apps/user/src/actions/useDocumentActions.ts` (Copy Link's icon `link`, Check In's `pencilCheck`)
- Test: `apps/user/src/details/DetailsPanel.test.tsx`, `apps/user/src/details/Actions.test.tsx`

**Interfaces:**
- Consumes: Task 7's `ActionIconButton`; Task 4's `ButtonGroup` and `IconButton`; `useDocumentActions`.
- Produces: spec §5.2's details buttons and §6's thumbnail.

- [ ] **Step 1: Write the failing tests**

  - `it('groups Preview, Open, Download, Copy Link and Check Out as icons')`: in one `role="group"`, by name, in that
    order; Preview's tooltip has Space and Open's Enter.
  - `it('ends the group at Copy Link while the document is held, with Check-Out Info and its labelled actions after
    it')`: the person's own web-page check-out shows the Check-Out Info box after the group, then "Check In" and
    "Release" as labelled buttons (visible text); one on a computer shows "Release…".
  - `it('puts no button on the thumbnail, and opens Quick Look on a click')`: no button inside the thumbnail; a click
    on it calls Quick Look with the document; it isn't a Tab stop (`tabIndex` absent or -1).
  - `it('opens Quick Look from the kind's icon when there's no thumbnail')`: `canOpen: false` (or a failed image); click
    the icon; Quick Look opens.
  - `it('tints the header')`: the header's computed background `rgb(245, 248, 252)`.
  - `it('makes Edit Properties an icon at the top right of Properties')`: `getByRole('button', { name: 'Edit
    Properties' })` holds no visible text and draws the `adjustments` icon; its tooltip reads "Edit Properties"; the
    existing focus-return test still passes.
  - `it('keeps Quick Look's Open and Download labelled')` (in Quick Look's own test file if that's where it fits).

- [ ] **Step 2: Run them to see them fail**

Run: `npx vitest run apps/user/src/details`
Expected: FAIL.

- [ ] **Step 3: Rebuild the header**

Wrap the thumbnail, name, meta, group, `HoldInfo` and the held actions in one header element with `--hd-header-tint`
and a `--hd-line` border below, edge to edge in the panel. The group comes from `useDocumentActions({ document: doc,
documents: [doc] })`: preview, open, download, copyLink, and checkOut while `useCheckout(doc).state.kind === 'free'`.
`CheckoutControls` keeps only the held states' labelled buttons. The thumbnail's click handler opens Quick Look and
shows the hover edge under the pointer; it isn't focusable. `OpenDownload` keeps its labelled form for Quick Look.

- [ ] **Step 4: Run them to see them pass**

Same command. Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git commit -am "Web polish: the details' icon buttons and a clean thumbnail"
```

---

### Task 9: The Versions timeline

**Files:**
- Modify: `apps/user/src/details/Versions.tsx`, `details.module.css`, `packages/ui/src/strings/en-US.ts`,
  `packages/ui/src/format.ts` and `packages/ui/src/index.ts` (`initials`), `packages/shell/src/frame/PersonMenu.tsx`
  (imports it)
- Test: `apps/user/src/details/Versions.test.tsx`, `packages/ui/src/format.test.ts`

**Interfaces:**
- Consumes: Task 4's `IconButton`; Task 1's tokens.
- Produces: spec §7. `VersionsProps` doesn't change. New string `'details.versionCurrent': 'Current'`.
  `initials(name: string): string` moves, unchanged, from `PersonMenu.tsx` to `@healdan/ui`'s `format.ts`, so the
  person's menu and the Versions rows share it.

- [ ] **Step 1: Write the failing tests**

  - `format.test.ts`, `it('gives a name's initials: the first letters of its first and last words')`: "Helen
    Ashcombe" is "HA", "Priya" is "P", " " is "".
  - `it('tags the newest version Current, and no other')`.
  - `it('keeps Latest n.m beside a version whose newest row isn't n.0')` (the words stay, as the User Guide has them).
  - `it('shows who as initials and a name, and when on the line below')`: Helen Ashcombe's row has a circle "HA"
    (`aria-hidden`), her name, and the date; `it('draws no circle for a row with no person')`.
  - `it('tags a row that kept the file')`: "Properties Changed" in a tag element, not in italics (computed
    `font-style` `normal`).
  - `it('names its Preview and Download icons by the row')`: buttons "Preview Version 1.1" and "Download Version 1.1",
    with those tooltips; Download disabled without `canOpen`, its tooltip still showing.
  - `it('shows a comment as a note')`.
  - `it('marks the row a # named with the selection's colours')`: background `rgb(219, 233, 248)`; and, while its
    version is closed, on the version's own row.
  - `it('fills the newest version's dot')`: a CSS-text match for the newest item's dot filled with
    `--hd-accent-text` and the others' rings.
  - The existing tests for loading, the disclosure, focus after Show More and `#` opening still pass unchanged.

- [ ] **Step 2: Run them to see them fail**

Run: `npx vitest run apps/user/src/details/Versions.test.tsx`
Expected: FAIL.

- [ ] **Step 3: Redraw `Versions` as the timeline**

Same component, rules and focus handling; new markup and styles per spec §7 and mockup 05's V1: the line, the dots,
the first line (name, Latest, Current tag, the two quiet small `IconButton`s), the who block (`initials(name)`),
the kept-file tag, the note, the
disclosure as a quiet accent button, and the earlier rows on a dotted branch. Show More Versions stays a labelled
button.

- [ ] **Step 4: Run them to see them pass**

Same command, then `npx vitest run apps/user/src/details`. Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git commit -am "Web polish: the Versions tab as a timeline"
```

---

### Task 10: Tooltips on every other icon-only button

**Files:**
- Modify (each icon-only `Button` or `Menu` becomes an `IconButton`, or gets `tooltip`): in `apps/user/src`,
  `actions/FavoriteStar.tsx`, `details/FieldsForm.tsx`, `filing/FilingTray.tsx`, `filters/FiltersPanel.tsx`,
  `frame/LeftPane.tsx` (My Matters' +), the folder heading's ⋯ and the tree's ⋯ menus, `preview/EmailView.tsx`,
  `preview/PdfView.tsx`, `preview/QuickLook.tsx`, `preview/ReadingPane.tsx`; in `apps/admin/src`,
  `index/FailedList.tsx`, `index/ReindexJobCard.tsx`, `monitoring/ErrorDetails.tsx`, `people/CheckoutsPanel.tsx`,
  `people/DevicesPanel.tsx`, `people/MembersPanel.tsx`, `views/JobsView.tsx`; in `packages/ui/src/components`,
  `ColumnsButton.tsx` (its `title` goes), `Overlay.tsx`, `Toast.tsx`, `Tray.tsx`. The list comes from
  `grep -rln -E '<(Button|Menu)[^>]*aria-label=' --include='*.tsx' apps packages`; only buttons whose visible content
  is an icon alone change (a button with visible words, as Versions' was, isn't one).
- Test: each touched component's existing test file.

**Interfaces:**
- Consumes: Task 4's `IconButton` and `Menu`'s `tooltip`.

- [ ] **Step 1: Write a failing test per file group**, each `it('names its icon buttons in tooltips')`, hovering each
  icon-only button and reading the tooltip; and in `QuickLook`'s test,
  `it('closes on one Esc while the dock button's tooltip shows')`.
- [ ] **Step 2: Run them to see them fail:** `npx vitest run apps packages` (the new tests FAIL).
- [ ] **Step 3: Convert each button,** keeping its accessible name, `isDisabled`, `aria-expanded`, `aria-pressed` and
  refs.
- [ ] **Step 4: Run them to see them pass:** `npm test`. Expected: PASS.
- [ ] **Step 5: Commit:** `git commit -am "Web polish: tooltips on every icon-only button"`

---

### Task 11: Docs and pictures

**Files:**
- Modify: `site/content/developer/the-web-app.md` (The Colour, Type and Spacing Settings; Kind Colours' surfaces; The
  Look in the Dark; a new Icon Buttons and Tooltips section), `site/content/user/documents/previews/index.md`
  (Preview's places), `site/content/user/documents/versions/index.md` (the timeline, Current, the icons),
  `site/content/user/getting-started/getting-around/index.md` (the toolbar as icons with names on hover), any other
  User Guide page that names a button's look or place, `docs/superpowers/specs/2026-11-10-m6-user-app-design.md`
  (§6.1's toolbar and details, R94 reversed, the thumbnail; §6.8's colours; each "changed after M6:" pointing to the
  polish spec), `docs/superpowers/specs/2026-11-18-admin-app-design.md` (its top bar's look), `healdan-web/CLAUDE.md`
  (one line: icon-only buttons are `IconButton`s, or `Menu` with `tooltip`, so each has a tooltip)
- Retake: every picture of either app the change makes wrong; at least `getting-around/whole-window.png`,
  `narrow-window.png`, `your-menu.png`, `searching/results-filters.png`, `suggestions.png`,
  `finding-by-doc-number/doc-page.png`, `my-matters-menu.png`, `checking-out-and-checking-in/*.png`,
  `copying-moving-and-deleting/*.png`, `downloading-documents/download-toolbar.png`, `previews/quick-look.png`,
  `the-trash/trash.png`, `versions/versions.png`, `signed-in-devices/*.png`, `emails/email-quick-look.png`,
  `filing-a-document/*.png`, `properties/edit-properties.png`, and any Admin Guide picture of the Admin app.

- [ ] **Step 1: Update the pages and specs.** Each changed paragraph says what a person now sees; alt text describes
  the new picture.
- [ ] **Step 2: Start the demo stack and retake the pictures** as Writing Docs says: headless Chrome at a true
  1280 × 800, `TZ=Europe/London`, light mode, signed in as `pnair` (User Guide) or `sokafor` (Admin Guide).
- [ ] **Step 3: Check the site:** `python3 -m unittest discover -s .github/scripts/tests`,
  `hugo --source site --panicOnWarning`, `python3 .github/scripts/check-site-sources.py`,
  `python3 .github/scripts/check-site-links.py`. Expected: all pass.
- [ ] **Step 4: Commit:** `git add site docs healdan-web/CLAUDE.md && git commit -m "Web polish: docs and pictures"`

---

### Task 12: Verify the whole change

- [ ] **Step 1: The Web check's commands,** from `healdan-web/web`: `npm ci --ignore-scripts`, `npm run build`
  (generate, typecheck, both apps' Vite builds), `npm run lint`, `npm test`. Expected: all pass.
- [ ] **Step 2: The browser specs** that cover what changed, in Chromium and WebKit, against a stack (Developer Guide's
  Tests): `e2e/a11y.spec.ts` (axe, both themes), `e2e/keyboard.spec.ts`, `e2e/working.spec.ts`. Expected: pass; a
  spec that used a toolbar label's text or the thumbnail's Preview is updated in the task that changed it.
- [ ] **Step 3: By hand on the stack,** in light and dark and a window under 1,024 pixels: each screen of both apps;
  the bar's white focus edge; hover against selection and focus; tooltips on disabled buttons; a checked-out
  document's details; the Versions tab with a `#` naming an earlier row; the tree three levels deep.
- [ ] **Step 4: Push and open the pull request** on `master`, once the owner says to; the owner checks it by hand on a
  stack before merging.
