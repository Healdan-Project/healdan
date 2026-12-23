# List Columns by Class Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** An administrator gives a Class a column layout, and every folder of that Class in the User app starts with it.

**Architecture:** A table of Healdan's own holds one row per Class with a layout. The admin API's Properties page reads and
writes it, and `GET /v1/folders/{id}` answers the folder's Class and that Class's layout. The User app uses the answer as
the folder list's defaults and keeps a person's own changes in the browser under a key per Class; the Admin app gets a
List Columns tab.

**Tech Stack:** Java 25, Spring, Flyway (PostgreSQL 18), JAX-RS (`healdan-api`), React with TanStack Query and React Aria
through `@healdan/ui`, Vitest, Playwright.

**Spec:** `docs/superpowers/specs/2026-12-21-columns-by-class-design.md`. Read it first; section numbers below (§, C1 to
C9) are its.

## Global Constraints

- No upstream file is edited (§9). All code is in `healdan-core`, `healdan-api` and `healdan-web`.
- A shipped Flyway script never changes; this adds `V18__class_columns.sql`. Migrations carry no licence header; every
  other new source file opens with the SPDX lines (`2026 The Healdan Project`, `LGPL-3.0-only`).
- Healdan's SQL is PostgreSQL only: never `::` in SQL given to CE's DAO helpers, an insert that may find its key taken
  says `on conflict (hd_docclass)`, and no statement is expected to fail inside a transaction.
- The column ids, in this order, are the whole contract (`ListColumn`): `title`, `docNumber`, `version`, `author`,
  `edited`, `matter`, `client`, `location`, `filed`, `size`, `type`, `class`, `subclass`, `typist`, `from`, `to`, `sent`.
  They are what `offeredFor('folder')` returns in `apps/user/src/views/listColumns.tsx`; Task 4's and Task 5's tests fail
  if the lists differ.
- `title` is always shown and always first.
- A reader of a stored layout ignores an id it doesn't know (§5.2, §8). Nothing answers `500` because of a stored row.
- Text a person types is checked with `StorableText`; refusals follow the admin API's order (`404` for what is named,
  then `422` for what is given).
- Column code more than one app needs goes in `@healdan/shell` or `@healdan/ui`, never copied into an app.
- Docs change with the code (Task 8), and each task updates the `CLAUDE.md` beside the code it changes.
- Before running Java tests, read the root `CLAUDE.md`'s "Build and test": `healdan-*` tests need
  `docker/tests/test-db.sh start`, and `healdan-api`'s need `healdan-core` installed with `-DskipTests` after it changes.
- Before Task 1, read `healdan-core/CLAUDE.md`'s "Flyway's history" for what a new script must not disturb (the move's
  `TARGET_VERSION` stays as it is, as it did for V14 to V17).

## Review Focus

1. **A Class's word that is awkward in a key or an address** (spaces, `/`, `%`, `.`, an emoji, 235 characters): the
   person's own layout for it is kept and read back, and the admin routes' `class` parameter carries it. Tests in Tasks 5
   and 3.
2. **A stored row the code can't use** (text that isn't a JSON array of strings, or ids no longer known): the folder's
   answer and the Properties page treat a bad row as no layout and drop unknown ids, with a warning logged, never a
   `500`. Tests in Tasks 1 and 4.
3. **An administrator changes or clears a layout after a person made their own**: the person keeps theirs, Reset to
   Default gives the firm's present one, and when the layout is cleared the person is back on their
   `healdan.columns.folder` layout. Tests in Task 5.
4. **A Class removed and later added again under the same name, or renamed only in case**: no old layout comes back, and
   the layout follows a case-only rename. Tests in Task 2.
5. **Moving between folders of different Classes in one session**: the columns switch with the folder, and a change made
   straight after moving lands under the new Class's key, not the last one's. Test in Task 5.

---

### Task 1: The table and the service

**Files:**
- Create: `healdan-core/src/main/resources/healdan/db/migration/postgresql/V18__class_columns.sql`
- Create: `healdan-core/src/main/java/com/logicaldoc/healdan/admin/properties/ClassColumns.java`
- Modify: `healdan-core/src/main/java/com/logicaldoc/healdan/admin/properties/CLAUDE.md` (a bullet for `ClassColumns`)
- Modify: `healdan-core/CLAUDE.md` ("Flyway's history": V18)
- Test: `healdan-core/src/test/java/com/logicaldoc/healdan/admin/properties/ClassColumnsTest.java`

**Interfaces:**
- Consumes: `ClassOptions` (how it finds a Class by name and throws `NotFound`), `SettingsSave.alone`, `AdminEvents.record`
  (area `SETTINGS`), `FieldRefusal`, `util.Transactions`.
- Produces, on `@Component ClassColumns` (`static ClassColumns get()` as its neighbours have):
  - `public static final List<String> IDS` — the seventeen ids of Global Constraints, in that order.
  - `public Map<String, List<String>> all()` — every Class with a layout, its known ids in order.
  - `public Optional<List<String>> of(String docClass)` — by the Class's exact word; empty for null, for no row and for an
    unusable row.
  - `public void set(String docClass, List<String> columns, User actor) throws PersistenceException`
  - `public void clear(String docClass, User actor) throws PersistenceException`
  - `void renamed(String from, String to)` and `void removed(String docClass)` — package-private, plain statements for
    Task 2 to call inside its transaction.

- [ ] **Step 1: Write the migration**

```sql
create table hd_class_columns (
  hd_docclass varchar(255) not null,
  hd_columns text not null,
  primary key (hd_docclass)
);
```

- [ ] **Step 2: Write the failing tests** in `ClassColumnsTest` (extends `AbstractHealdanTestCase`; add Classes with
  `ClassOptions.get().addClass`):

  - `testSetThenRead`: `set("Email", ["title","from","to","sent"], admin)`; `of("Email")` is that list and `all()` has one entry.
  - `testTitleIsPutFirst`: `set("Email", ["from","title"])` reads `["title","from"]`; `set("Email", ["from"])` reads `["title","from"]`.
  - `testRefusals`: null and empty `columns` → `FieldRefusal` field `columns`, code `FieldRefusal.REQUIRED`; `["title","nope"]`,
    `["title","from","from"]` and a null element → field `columns`, code `FieldRefusal.INVALID`; `set("No such Class", …)`
    and `clear("No such Class", …)` → `NotFound`, thrown before the `columns` refusal when both are wrong.
  - `testSetNamesTheClassAsTheListHoldsIt`: with Class `Email`, `set(" email ", …)` (if `ClassOptions` finds a Class that
    way; follow its `find`) stores the row under `Email`.
  - `testClear`: after `clear`, `of` is empty; `clear` of a Class with no layout changes and records nothing.
  - `testEvents`: `set` records `class.columns.set`, target kind `class`, target name `Email`, change `columns` from the
    old ids to the new, each joined with `", "` (before null the first time); `clear` records `class.columns.cleared`
    with `columns` from the ids to null; a `set` equal to what is stored records nothing.
  - `testABadRowIsNoLayout` (Review Focus 2): write `hd_columns` by JDBC as `not json`, then as `{"a":1}`, then as
    `["title","gone","from"]`; `of` is empty, empty, and `["title","from"]`; `all()` agrees; none throws.

- [ ] **Step 3: Run them** — `mvn -pl healdan-core test -Dtest=ClassColumnsTest`. Expected: compile failure, `ClassColumns` missing.

- [ ] **Step 4: Implement `ClassColumns`**

  - `set` and `clear` run under `SettingsSave.alone`, as a Class's rename and removal do, so neither races them; inside,
    one transaction: find the Class as `ClassOptions` does, then the write, then the record.
  - `set` writes with `insert … on conflict (hd_docclass) do update`.
  - `hd_columns` is a JSON array of strings, written and read with the module's Jackson.
  - Reading keeps the ids in `IDS`, in stored order, `title` first; an unusable row logs one `warn` naming the Class.

- [ ] **Step 5: Run the tests** — same command. Expected: PASS. Then `mvn -pl healdan-core test -Dtest=PostgresMigrationsTest`
  (and any test its failure names) to see the new script is accepted.

- [ ] **Step 6: Commit** — `List columns by Class: the table and its service`

---

### Task 2: A Class's rename and removal

**Files:**
- Modify: `healdan-core/src/main/java/com/logicaldoc/healdan/admin/properties/ClassOptions.java` (`renameClass`, `removeClass`, the constructor)
- Modify: `healdan-core/src/main/java/com/logicaldoc/healdan/admin/properties/CLAUDE.md` (the rename's order, the removal)
- Test: `healdan-core/src/test/java/com/logicaldoc/healdan/admin/properties/ClassOptionsTest.java` (add to it)

**Interfaces:**
- Consumes: `ClassColumns.renamed(String from, String to)`, `ClassColumns.removed(String docClass)` from Task 1.
- Produces: nothing new.

- [ ] **Step 1: Write the failing tests** in `ClassOptionsTest`:

  - `testARenameCarriesTheClassesColumns`: Class `Email` with a layout; `renameClass("Email", "Messages", admin)`;
    `ClassColumns.get().of("Messages")` is the layout and `of("Email")` is empty.
  - `testACaseOnlyRenameCarriesTheColumns` (Review Focus 4): rename `Email` to `EMAIL`; `of("EMAIL")` is the layout.
  - `testARemovalRemovesTheClassesColumns` (Review Focus 4): an unheld Class `Temp` with a layout; `removeClass`; then
    `addClass("Temp")`; `of("Temp")` is empty.
  - `testARefusedRenameLeavesTheColumns`: a rename refused with `NameTaken` leaves `of("Email")` as it was.

- [ ] **Step 2: Run them** — `mvn -pl healdan-core test -Dtest=ClassOptionsTest`. Expected: the four new tests FAIL.

- [ ] **Step 3: Call `ClassColumns`** from `renameClass`, beside `searchFolders.renameClass(old, clean)`, and from
  `removeClass`, beside the option's delete, both inside the existing `change(…)` transaction. `ClassColumns` is a new
  constructor argument.

- [ ] **Step 4: Run** — `mvn -pl healdan-core test -Dtest='ClassOptionsTest,ClassColumnsTest'`. Expected: PASS.

- [ ] **Step 5: Commit** — `A Class's rename carries its list columns, and its removal removes them`

---

### Task 3: The admin API

**Files:**
- Modify: `healdan-api/src/main/java/com/logicaldoc/healdan/api/admin/AdminPropertiesResource.java`
- Modify: `healdan-api/src/main/java/com/logicaldoc/healdan/api/admin/PropertiesView.java` (`ClassView` gains `columns`)
- Modify: `healdan-api/src/main/resources/healdan/api/openapi-admin.yaml`
- Modify: `healdan-api/CLAUDE.md` (the admin API's Properties routes)
- Test: `healdan-api/src/test/java/com/logicaldoc/healdan/api/admin/AdminPropertiesResourceTest.java` (add to it)

**Interfaces:**
- Consumes: `ClassColumns.all()`, `set`, `clear`, `IDS`.
- Produces (admin API):
  - `PropertyClass.columns`: required, `ListColumn[] | null`.
  - `PUT /v1/admin/properties/classes/columns?class=<Class>` body `PropertyColumns` `{ "columns": ListColumn[] }`,
    operation `adminSetClassColumns`, answers `PropertiesPage`.
  - `DELETE /v1/admin/properties/classes/columns?class=<Class>`, operation `adminClearClassColumns`, answers `PropertiesPage`.
  - Schema `ListColumn`: a string enum of the seventeen ids, in order.

- [ ] **Step 1: Write the failing tests** in `AdminPropertiesResourceTest`, in its existing style (`ApiCall`):

  - `testPageCarriesEachClassesColumns`: a Class with a layout answers `columns` as the array; one without answers `"columns": null` (present).
  - `testSetColumns`: `PUT …/classes/columns?class=Email` with `{"columns":["title","from","to","sent"]}` → `200`, and the page's `Email` has them.
  - `testSetColumnsRefusals`: no `class` or an unknown one → `404`; body without `columns`, or `[]` → `422` naming
    `columns` `required`; `["title","nope"]` → `422` `columns` `invalid`; a null in the array → `400 bad-request` if that
    is what the other Properties routes answer for a null name (follow `orderClasses`).
  - `testClearColumns`: `DELETE` → `200`, `columns` null; again → `200`.
  - `testColumnsNeedAnAdministrator`: both routes refuse a non-administrator and a signed-out caller as the other
    Properties changes do.
  - `testAClassWithAnAwkwardName` (Review Focus 1): add Class `R&D / 50% "x".y`, set its columns with the name
    URL-encoded in `class`, read them back on the page.

- [ ] **Step 2: Run them** — `mvn -pl healdan-core -DskipTests install` then
  `mvn -pl healdan-api test -Dtest=AdminPropertiesResourceTest`. Expected: the new tests FAIL (`404`/missing member).

- [ ] **Step 3: Implement** the two routes and the page's member, and describe them in `openapi-admin.yaml` beside
  `/v1/admin/properties/classes/order`, with the same response set and a description listing the refusals and
  "Recorded as `class.columns.set`" / "`class.columns.cleared`". Change `PropertiesPage`'s description to "its four tabs".

- [ ] **Step 4: Run** — the same test class, then `mvn -pl healdan-api test -Dtest='ContractTest,OpenApiFileTest'`. Expected: PASS.

- [ ] **Step 5: Commit** — `The admin API sets and clears a Class's list columns`

---

### Task 4: The folder's answer

**Files:**
- Create: `healdan-api/src/main/java/com/logicaldoc/healdan/api/model/ListColumnsView.java`
- Modify: `healdan-api/src/main/java/com/logicaldoc/healdan/api/model/FolderView.java`
- Modify: `healdan-api/src/main/java/com/logicaldoc/healdan/api/FolderResource.java` (`getFolder`, line ~389)
- Modify: `healdan-api/src/main/java/com/logicaldoc/healdan/api/ApiViews.java` (the two `new FolderView(…)` calls pass `null`)
- Modify: `healdan-api/src/main/resources/healdan/api/openapi.yaml` (`FolderView`, new `ListColumns` and `ListColumn`)
- Modify: `healdan-api/CLAUDE.md`
- Test: `healdan-api/src/test/java/com/logicaldoc/healdan/api/FolderResourceTest.java` (add to it)
- Test: `healdan-api/src/test/java/com/logicaldoc/healdan/api/ListColumnContractTest.java` (new)

**Interfaces:**
- Consumes: `ClassColumns.of(String)`, `ClassColumns.IDS`; `Inheritance.get().inheritedFrom(long folderId)` (its
  `HealdanConstants.ATTR_DOCCLASS` entry is the folder's Class with the Default Class filled in); `FolderView.kind()`.
- Produces (user API): `FolderView.listColumns`, optional, answered only by `getFolder`:
  `{ "docClass": string | null, "columns": ListColumn[] | null }`, both members always present inside it.
  - `record ListColumnsView(String docClass, List<String> columns)` with both serialised when null.
  - `FolderView` gains a last component `@JsonInclude(NON_NULL) ListColumnsView listColumns` and
    `FolderView withListColumns(ListColumnsView columns)`; `withLastUsed` keeps it.

- [ ] **Step 1: Write the failing tests** in `FolderResourceTest`:

  - `testAFolderAnswersItsClassesColumns`: a folder inside a matter whose Class is `Email`, which has a layout →
    `listColumns` is `{"docClass":"Email","columns":[…]}`.
  - `testAFolderOfAClassWithoutColumns`: → `{"docClass":"<its Class>","columns":null}`.
  - `testABlankClassCountsAsTheDefaultClass` (C6): a folder inside a matter with a blank Class, the Default Class having a
    layout → `docClass` is the Default Class and `columns` its layout.
  - `testAStoreAndASearchFolderAnswerNoClass`: each → `{"docClass":null,"columns":null}`.
  - `testAMattersOwnFolder`: `kind` `matter` answers as a folder inside a matter does.
  - `testAClassNoListOffers`: a folder holding a Class word with no row → `docClass` that word, `columns` null.
  - `testABadRowAnswersNoColumns` (Review Focus 2): `hd_columns` set by JDBC to `not json` → `200`, `columns` null.
  - `testOtherAnswersLeaveItOut` (C7): `GET /v1/folders/{id}/children`'s subfolder rows have no `listColumns` member.

  And `ListColumnContractTest#testTheColumnIdsAgree`: the `ListColumn` enum read from `openapi.yaml`, the one from
  `openapi-admin.yaml`, and `ClassColumns.IDS` are equal lists (C8).

- [ ] **Step 2: Run them** — `mvn -pl healdan-api test -Dtest='FolderResourceTest,ListColumnContractTest'`. Expected: FAIL.

- [ ] **Step 3: Implement.** In `getFolder` only: for a view whose kind is `folder` or `matter` and that is inside a
  matter, the Class is `inheritedFrom(id)`'s `docclass` as text; otherwise null. `columns` is `ClassColumns.of(class)` or
  null. `inheritedFrom` answers the Default Class under a Store too, which is why the kind is checked first.

- [ ] **Step 4: Run** — the two classes again, then `mvn -pl healdan-api test -Dtest='ContractTest,OpenApiFileTest,FolderChangesTest'`. Expected: PASS.

- [ ] **Step 5: Commit** — `A folder's answer carries its Class and that Class's list columns`

---

### Task 5: The shared layout code and the User app

**Files:**
- Modify: `healdan-web/web/packages/shell/src/lists/columnLayouts.ts`
- Modify: `healdan-web/web/apps/user/src/views/useListColumns.tsx`
- Modify: `healdan-web/web/apps/user/src/views/FolderView.tsx` (line ~102)
- Modify: `healdan-web/web/packages/ui/src/strings/en-US.ts` (one string)
- Modify: `healdan-web/web/packages/api/src/schema.d.ts`, `admin-schema.d.ts` (by `npm run generate`)
- Modify: `healdan-web/web/apps/user/CLAUDE.md`
- Test: the test files beside each (`columnLayouts.test.ts`, `useListColumns.test.tsx`, `FolderView.test.tsx`; add to
  them, or create one beside the source where none exists)

**Interfaces:**
- Consumes: `components['schemas']['FolderView']['listColumns']` and `ListColumn` from Task 4's regenerated types.
- Produces:
  - In `columnLayouts.ts`: `export interface OwnLayout { name: string; defaults: string[] }`. `readLayout`, `keepLayout`,
    `forgetLayout`, `shownIds` and `useColumnLayout` each take an optional last argument `own?: OwnLayout`. With it, the
    storage name is `` `columns.${kind}.${own.name}` `` and the defaults are `own.defaults` in place of the kind's;
    without it nothing changes.
  - `useDocumentListColumns(kind, { beside, serverSorted, own }: { beside: boolean; serverSorted: boolean; own?: OwnLayout })`.
  - `export function classLayout(listColumns: FolderView['listColumns']): OwnLayout | undefined` in `useListColumns.tsx`:
    undefined when `listColumns`, its `docClass` or its `columns` is missing or null, or when no id survives; else
    `{ name: 'class.' + encodeURIComponent(docClass), defaults }` where `defaults` is `columns` with `title` first.
  - String `'columns.kind.folderOfClass': 'Folders of Class {class}'`, the panel's "For …" line when a Class's layout is in use.

- [ ] **Step 1: Regenerate the types** — `cd healdan-web/web && npm run generate`. Expected: both `.d.ts` files change.

- [ ] **Step 2: Write the failing tests**

  `columnLayouts.test.ts`:
  - `an own layout reads and keeps under its own name`: keep a layout with `own {name:'class.Email', defaults:[…]}`;
    `localStorage` has `<prefix>columns.folder.class.Email`, and `<prefix>columns.folder` is untouched.
  - `an own layout's defaults show until the person chooses`: `shownIds('folder', offered, {widths:{}}, own)` is
    `own.defaults` filtered to `offered`.
  - `ids the list doesn't offer are dropped`: defaults `['title','gone','from']` show `['title','from']`.
  - `reset forgets only the own layout`.
  - `the layout follows the own name` (Review Focus 5): render `useColumnLayout` with own A, rerender with own B, call
    `hide` at once; B's key has the change and A's has none. Rerender with no `own`; `shown` is the kind's.
  - `an own object made again with the same name and defaults changes nothing`: the hook's returned `shown` keeps its identity.
  - `another tab's change to the own key is drawn` and one to `columns.folder` isn't, while an own layout is in use.

  `useListColumns.test.tsx`:
  - `classLayout` for null, `{docClass:null,columns:null}`, `{docClass:'Email',columns:null}` → undefined;
    `{docClass:'Email',columns:['from','title']}` → `{name:'class.Email',defaults:['title','from']}`.
  - `an awkward Class name keeps and reads back` (Review Focus 1): for `R&D / 50% "x".y`, `Émail 📧` and a 235-character
    name, a layout kept through `classLayout` is read back, and two different names never share a key.
  - `the person's choice outlives the firm's change` (Review Focus 3): hide a column under own defaults D1; rerender with
    D2; `shown` is still the person's; `onResetColumns`; `shown` is D2.
  - `clearing the firm's layout returns to the folder layout` (Review Focus 3): with a kept `columns.folder` layout and a
    kept Class layout, rerender with `own` undefined; `shown` is the `columns.folder` layout's.
  - `beside the reading pane the Class's layout isn't used` (C3): `beside: true` with `own` shows the `beside` layout.

  `FolderView.test.tsx`:
  - a folder whose answer has `listColumns: {docClass:'Email', columns:['title','from','to','sent','docNumber']}` draws
    those headings in that order; one with `columns: null` draws Title, Doc #, Version, Author, Edited; an answer with no
    `listColumns` member draws the same.
  - the Columns panel's line reads "For Folders of Class Email" in the first and "For Folders" in the second.

- [ ] **Step 3: Run them** — `cd healdan-web/web && npx vitest run packages/shell/src/lists apps/user/src/views`. Expected: the new tests FAIL.

- [ ] **Step 4: Implement.** In `useColumnLayout`, key the state by the storage name, not the kind, and compare `own` by
  its name and its defaults joined, so a new object each render reads nothing again. `FolderView.tsx` passes
  `own: classLayout(folder.listColumns)`.

- [ ] **Step 5: Run** — the same command, then `npm run typecheck && npm run lint`. Expected: PASS.

- [ ] **Step 6: Commit** — `A folder's list starts with its Class's columns`

---

### Task 6: The shared column names and chooser

**Files:**
- Create: `healdan-web/web/packages/ui/src/components/ColumnsChooser.tsx` (and its CSS, moved from `ColumnsPanel`'s)
- Modify: `healdan-web/web/packages/ui/src/components/ColumnsPanel.tsx` (draws `ColumnsChooser`)
- Create: `healdan-web/web/packages/shell/src/lists/folderColumns.ts`
- Modify: the two packages' index files, to export them
- Modify: `healdan-web/web/apps/user/src/views/listColumns.tsx` (reads the ids from `folderColumns.ts`)
- Test: `ColumnsChooser.test.tsx`, `folderColumns.test.ts`, and `ColumnsPanel`'s existing tests unchanged and passing

**Interfaces:**
- Consumes: `ColumnsPanel`'s present props and behaviour.
- Produces:
  - `ColumnsChooser`: the Shown and More lists with show, hide, drag and Move Up / Move Down, exactly as `ColumnsPanel`
    has them, without the dialog's heading, the "For …" line or Reset. Props: `shown: string[]`, `offered: {id: string; name: string}[]`,
    `onShow(id)`, `onHide(id)`, `onMove(id, to)`. `ColumnsPanel` keeps its own props and wraps it.
  - `folderColumns.ts`: `export const FOLDER_COLUMN_IDS: readonly ListColumn[]` (the seventeen, in order),
    `export const STANDARD_FOLDER_COLUMNS = ['title','docNumber','version','author','edited']`, and
    `export function folderColumnNames(): {id: string; name: string}[]`, each name the `list.*` string the User app's
    column has (Matter's read when called, as it is the firm's word).

- [ ] **Step 1: Write the failing tests**
  - `folderColumns.test.ts`: `FOLDER_COLUMN_IDS` equals the `ListColumn` enum's members from both generated schema files;
    `folderColumnNames()` has one entry per id, `from` named "From".
  - In the User app (`listColumns.test.ts`): `offeredFor('folder')` equals `FOLDER_COLUMN_IDS`,
    `DEFAULT_SHOWN.folder` equals `STANDARD_FOLDER_COLUMNS`, and each `documentColumns[id].name` equals `folderColumnNames()`'s.
  - `ColumnsChooser.test.tsx`: ticking a More entry calls `onShow`; unticking a Shown one calls `onHide`; Title's box is
    disabled; Move Down on the second entry calls `onMove(id, 2)`.

- [ ] **Step 2: Run** — `npx vitest run packages/ui/src/components packages/shell/src/lists apps/user/src/views`. Expected: new tests FAIL.

- [ ] **Step 3: Implement**, moving code out of `ColumnsPanel` without changing what it draws.

- [ ] **Step 4: Run** — the same command (every existing `ColumnsPanel` test passes untouched), then `npm run typecheck && npm run lint`.

- [ ] **Step 5: Commit** — `The columns chooser and the folder list's column names, shared`

---

### Task 7: The Admin app's List Columns tab

**Files:**
- Create: `healdan-web/web/apps/admin/src/properties/ListColumns.tsx`
- Modify: `healdan-web/web/apps/admin/src/views/PropertiesView.tsx` (a fourth tab, id `columns`, address `?tab=columns`)
- Modify: `healdan-web/web/apps/admin/src/router.tsx` or wherever `PropertiesTab` is declared (add `'columns'`)
- Modify: `healdan-web/web/apps/admin/src/strings/en-US.ts`
- Modify: `healdan-web/web/apps/admin/src/properties/Properties.module.css`
- Modify: `healdan-web/web/apps/admin/CLAUDE.md`
- Test: `healdan-web/web/apps/admin/src/properties/ListColumns.test.tsx`, and `PropertiesView.test.tsx` (add to it)

**Interfaces:**
- Consumes: `ColumnsChooser`, `folderColumnNames`, `STANDARD_FOLDER_COLUMNS` (Task 6); `changeProperties` from
  `./queries` with `'/v1/admin/properties/classes/columns'` (Task 3); `page.classes[].columns`.
- Produces: `export function ListColumns({ page }: { page: A['PropertiesPage'] })`.

Strings (keys under `admin.settings.properties.`):

| Key | Text |
|---|---|
| `tab.columns` | `List Columns` |
| `columns.classes` | `Class` |
| `columns.standard` | `Standard` |
| `columns.count` | `{count} columns` |
| `columns.hint` | `The columns a folder of this Class starts with. Each person can still change their own.` |
| `columns.useStandard` | `Use Standard` |
| `columns.preview` | `Preview` |
| `columns.none` | the Class tab's `classes.none` text is reused; no new string |

- [ ] **Step 1: Write the failing tests**

  `ListColumns.test.tsx`:
  - the left list has every Class in the page's order, each marked `Standard` or `5 columns`; the first is chosen.
  - a Class on standard shows Title, Doc #, Version, Author, Edited ticked, and Use Standard disabled.
  - ticking From on a standard Class sends `PUT /v1/admin/properties/classes/columns?class=<Class>` with
    `{columns:['title','docNumber','version','author','edited','from']}` and draws the answered page.
  - unticking and Move Down on a Class with a layout each send the whole new list.
  - Use Standard sends `DELETE` with the Class and the row then reads `Standard`.
  - the preview row lists the shown columns' names in order.
  - a refusal (`409`, `422`) shows the page's `Refusal` as the Class tab's changes do, and the lists are as the server last answered.
  - a Class named `R&D / 50%` is sent whole in `class` (Review Focus 1).

  `PropertiesView.test.tsx`: `?tab=columns` opens List Columns; the tab is last, after Built-in; choosing it puts `tab=columns` in the address.

- [ ] **Step 2: Run** — `npx vitest run apps/admin/src/properties apps/admin/src/views/PropertiesView.test.tsx`. Expected: FAIL.

- [ ] **Step 3: Implement**, laid out as spec §7's sketch: the Classes on the left in the Class tab's column style, the
  chosen Class's chooser, hint, Use Standard and preview on the right. Each change is sent at once; no Save button.

- [ ] **Step 4: Run** — the same command, then `npm run typecheck && npm run lint && npx vitest run apps/admin/src/strings`. Expected: PASS.

- [ ] **Step 5: Commit** — `The Admin app's List Columns tab`

---

### Task 8: The browser spec and the docs

**Files:**
- Modify: `healdan-web/web/e2e/admin-properties.spec.ts` (one test) — read `healdan-web/web/e2e/CLAUDE.md` first
- Modify: `site/content/admin/settings/properties.md`
- Modify: the User Guide page that describes choosing columns (find it: `grep -rl "Columns" site/content/user`; it is
  the page that describes the Columns button and Reset)
- Modify: the Developer Guide's The Web App page, "Columns and Sorting" (the per-Class key and `OwnLayout`)
- Modify: `docs/superpowers/specs/2026-11-19-list-columns-design.md` (one line under its non-goal "A layout per folder",
  pointing to the new spec)
- Modify: `docs/reference/logicaldoc-ce-capability-map.md` only if it mentions list columns

**Interfaces:**
- Consumes: everything above, on a running stack.

- [ ] **Step 1: Write the browser test** `a Class's list columns reach its folders`: through the admin API, add a Class
  named for the run and make two folders in the specs' E2E folder, one given that Class with
  `PUT /v1/admin/folders/{id}/properties`; as the administrator, open Settings › Properties › List Columns, choose the
  Class, tick From and Sent; as `webuser`, open the Class's folder and see headings Title, Doc #, Version, Author,
  Edited, From, Sent, and open the other folder and see no From; hide Sent in the first, reload, and it is still
  hidden; Reset to Default brings it back. Afterwards clear the layout and remove the Class.

- [ ] **Step 2: Run it** — as `docker/tests/CLAUDE.md` says to run one spec against a stack (`test-web.sh`). Expected: PASS
  in each browser project. If no stack can be run in the session, say so in the report; do not mark the step done.

- [ ] **Step 3: Write the docs**, following `site/CLAUDE.md`'s writing rules:
  - Admin Guide, Properties: a List Columns section: what it sets, that a Class on Standard shows the usual columns, that
    each person can still change their own and Reset returns to the firm's, that a folder with no Class of its own counts
    as the Default Class, that a rename keeps the layout, and that it applies to folders only (not search results or
    Recent, and not beside the reading pane).
  - User Guide: that a folder's starting columns can depend on its Class, that a change applies to every folder of that
    Class, and what Reset to Default returns to.

- [ ] **Step 4: Run the site's checks** — the commands in `site/CLAUDE.md` (the build and `check-site-sources.py`). Expected: PASS.

- [ ] **Step 5: Run everything once** — `mvn -pl healdan-core test -Dtest='ClassColumnsTest,ClassOptionsTest'`,
  `mvn -pl healdan-core -DskipTests install`, `mvn -pl healdan-api test -Dtest='AdminPropertiesResourceTest,FolderResourceTest,ListColumnContractTest,ContractTest,OpenApiFileTest'`,
  `cd healdan-web/web && npm run typecheck && npm run lint && npm test`. Expected: PASS.

- [ ] **Step 6: Commit** — `List columns by Class: the browser spec and the docs`
