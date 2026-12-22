# List columns by Class: design

Date: 2026-12-21. Status: for the owner's approval.

## 1. Intent

Every folder in the User app shows the same starting columns. A folder of emails wants From, To and Sent; a folder of
ordinary documents doesn't. The owner wants the columns to suit what a folder holds, set once for the firm, without each
person arranging every folder.

A folder already carries a Class, which passes down to its subfolders and to what is filed there. So the Class of the
folder being browsed chooses the columns: an administrator gives a Class a column layout, and every folder of that Class
starts with it.

This is stage one. Stage two, designed with Healdan-Project/healdan#310 (properties that apply to one Class only), makes
added properties available as columns, which is what an Invoice layout (number, date, amount) needs. Stage one must not
make stage two harder (§8).

## 2. Goals, non-goals, anti-goals

**Goals**

- An administrator sets, for a Class, which columns folders of that Class show and in what order.
- Browsing a folder shows its Class's layout, or the standard columns when its Class has none.
- A person can still show, hide, reorder and resize columns for themselves. Their change applies to folders of that
  Class only, and Reset to Default returns to the firm's layout for that Class.
- A Class with no layout behaves exactly as every folder does today, so nothing changes until an administrator sets one.

**Non-goals**

- Added (custom) properties as columns, and properties per Class (#310): stage two.
- Layouts by Class for search results, Recent, Checked Out or search folders. Those lists mix Classes and keep their one
  layout each.
- A layout per individual folder. The owner chose the Class as the key.
- Keeping a person's own layouts on the server. They stay in the browser, as now.
- An administrator's choice of column widths, or of the standard columns themselves. Widths stay each person's; the
  standard columns stay the app's (`DEFAULT_SHOWN.folder`).
- A layout shipped for emails. Healdan seeds no Email Class (only the Default Class), so there is nothing to attach one
  to: the administrator sets it on the Class the firm uses for emails.
- Letting a person set a subfolder's Class in the User app (Healdan-Project/healdan#395). A folder's Class still comes
  from the workspace template or an administrator.

**Anti-goals**

- A person's existing column choices being lost or silently overridden where the administrator has set nothing.
- The column rule living in more than one place (app and server disagreeing on what a Class shows).

## 3. Approaches

1. **The folder's answer carries its layout (chosen by the owner).** `GET /v1/folders/{id}` gains the folder's Class and
   that Class's columns. The server is the one place that knows a Class's layout, and an administrator's change is seen
   the next time a folder is loaded.
2. **The app loads every Class's layout once.** One request, but a new route, a copy in the app that goes stale, and the
   lookup rule repeated in every client.
3. **No API change: the app reads the Class from the filing-form route.** An extra request per folder, on a route made
   for something else. Dropped.

Where an administrator sets it, from three mockups: **a tab of its own, List Columns, in Settings › Properties (chosen
by the owner)**, over a panel beside a Class's Subclasses and a dialog from the Class's menu. The tab shows every Class
and whether it has a layout, and has room for stage two.

## 4. What is decided

Decided by the owner:

- The Class is the key, one layout per Class.
- An administrator sets the default; each person can adjust for themselves.
- Stage one uses the columns that exist today; #310 and property columns follow.
- The folder's answer carries the layout (approach 1).
- The Admin app's editor is a List Columns tab in Settings › Properties.

Calls made in writing this (the owner to check):

- **C1. A Class without a layout answers `null`, and the app shows its standard columns.** The standard list stays in the
  User app beside the other lists' defaults; the server doesn't hold a copy.
- **C2. A person's present folder layout is kept as it is, for every folder whose Class has no layout.** Its storage key
  doesn't change, so nothing moves. A Class with a layout gets a new key per Class, which starts empty, so the person
  sees the firm's layout there. (In conversation this was described as "becomes your layout for the Default Class";
  this is the same idea, without the app needing to know which Class is the default.)
- **C3. Beside the docked reading pane, nothing changes.** Every list there shares the one narrow `beside` layout today,
  and still does, so an Emails folder with the pane docked shows that layout, not the Class's.
- **C4. Renaming a Class carries its layout; removing a Class removes it.** A person's own layout for a renamed Class is
  left behind in their browser under the old name, and they start from the firm's layout again.
- **C5. Only an administrator's layout, not the folder's documents, decides.** A folder of Class Email holding a document
  of another Class shows the Email layout, with From, To and Sent empty on that row.
- **C6. A folder inside a matter with no Class of its own counts as the Default Class**, as what is filed there gets the
  Default Class (`Inheritance`). So if the Default Class has a layout, such a folder and its subfolders show the same
  one. A Store, which nothing is filed into, shows the standard columns.
- **C7. Only `GET /v1/folders/{id}` answers the layout.** `FolderView` is used for subfolder rows, search results and
  other answers, which don't need it and shouldn't pay a lookup per row.
- **C8. The column ids are declared in both API files**, as the two don't refer to each other, with a test that they and
  the server's list agree.
- **C9. List Columns is the last tab**, after Built-in.

## 5. Server

### 5.1 Storage

A new Flyway script (the next free version; V17 is the latest today) makes `hd_class_columns`:

- `hd_docclass`: the Class's word as the profile's list holds it, the primary key.
- `hd_columns`: the shown columns' ids in order, as text (a JSON array).

One row per Class that has a layout; no row means standard. No seed step.

### 5.2 The column ids

The ids are the User app's (`documentColumns` in `apps/user/src/views/listColumns.tsx`): those the folder list offers.
One list of them is the contract, an enum in the API's schema (`ListColumn`), which the web apps' types come from. The
user API's file and the admin API's file don't refer to each other, so each declares it, and a test holds the two and
the server's own list for validation equal (C8).

- `title` is always shown and always first, as in the lists today; the server puts it first if a request leaves it out.
- The server refuses an id outside the enum, a duplicate, and an empty list (`422`, in the admin API's usual shape).
- A reader of a stored layout ignores an id it doesn't know. That is what lets stage two add ids (§8).

### 5.3 The service

In `healdan-core`, beside the Admin app's properties records (`com.logicaldoc.healdan.admin.properties`): read every
layout, read one Class's, set one, clear one. Setting and clearing record an admin event in area `SETTINGS`, as the
other Properties changes do, and are refused for a Class the list doesn't have.

`ClassOptions.renameClass` moves the row to the new word and `removeClass` deletes it, each inside the work it already
does for search-folder rules and the Default Class.

### 5.4 The admin API

Following the Properties routes' conventions (`/v1/admin/properties/classes…`, the Class named in the `class` query
parameter, each change answering the page):

- The Properties page (`PropertiesPage`) gains, on each Class, `columns`: the layout's ids, or `null`.
- `PUT /v1/admin/properties/classes/columns?class=…` with `{ "columns": [ids] }` sets a layout.
- `DELETE /v1/admin/properties/classes/columns?class=…` returns the Class to standard.

Both need what the other Properties changes need.

### 5.5 The folder's answer

`FolderView` gains one optional member, which only `getFolder` (`GET /v1/folders/{id}`) answers, always. Every other
answer that holds a `FolderView` (subfolder rows, search results, copies, restores, Recent) leaves it out (C7):

```yaml
listColumns:
  docClass: string | null     # the folder's Class as C6 gives it; null for a Store
  columns: [ListColumn] | null # that Class's layout; null when it has none
```

The Class is the folder's own profile value or, where that is blank inside a matter, the Default Class: the same rule
`Inheritance` applies to what is filed there (C6), reused, not written again. A Store and a search folder answer `null`
for both.

## 6. User app

- `FolderView.tsx` passes the folder's `listColumns` to the columns hook. With `columns` null it behaves as today: kind
  `folder`, key `healdan.columns.folder`, defaults `DEFAULT_SHOWN.folder`.
- With a layout, the list's defaults are the answer's `columns`, and the person's own layout is kept under a key that
  names the Class (for example `healdan.columns.folder.class.<Class>`), in the same `{v:1, shown?, widths}` shape. Until
  the person changes something, `shown` is absent and the firm's layout shows, so an administrator's later change
  reaches them. Once they choose, theirs shows until they Reset to Default.
- Ids in a layout that the app doesn't offer are dropped before display.
- The Columns panel, the heading menus, sorting and resizing are unchanged. So is the `beside` layout (C3).
- The shared column code is in `packages/shell/src/lists/columnLayouts.ts`; it needs a way to give a list defaults and a
  key that aren't fixed per kind. How is the builder's.

```
Matter 2041 › Correspondence (Class: Document)     Matter 2041 › Emails (Class: Email)
Title | Doc # | Version | Author | Edited           Title | From | To | Sent | Doc #
```

## 7. Admin app

Settings › Properties gains a fourth tab, **List Columns**, last, after Class and Subclass, Custom Properties and
Built-in (C9).

```
Class                         Email                          [Use standard]
  Document      standard      Shown            More
> Email         5 columns     [x] Title        [ ] Version
  Invoice       standard      [x] From         [ ] Author
  Pleading      standard      [x] To           [ ] Edited
                              [x] Sent         [ ] Subclass
                              [x] Doc #
                              Title | From | To | Sent | Doc #      (preview of the headings)
```

- The left list is every Class in the list's order, each marked `standard` or with its count of columns.
- The right side edits the chosen Class: the Shown and More lists of the Columns panel the lists already use
  (`packages/ui/src/components/ColumnsPanel.tsx`), with the same show, hide and reorder, Title fixed first, and a
  preview of the headings.
- A Class on standard shows the standard columns ticked; the first change saves a layout for it. **Use standard** clears
  the layout.
- Each change is made at once and answers the page, as the tab beside it does.
- The columns' names must be the User app's. Per the shared UI rule, the ids and names move to where both apps can use
  them (`@healdan/shell` or `@healdan/ui`), not a copy in the Admin app.

## 8. Room for stage two

Stage two's design is `2026-12-21-properties-by-class-design.md`.

- A stored layout is a list of ids, and readers ignore ids they don't know (§5.2, §6), so an id for an added property
  can be stored later with no migration. The form of that id is stage two's to choose.
- The List Columns tab's More list is where a Class's property columns will be offered.
- Nothing here reads or stores property values.

## 9. Upstream edits

None. Everything is in `healdan-core`, `healdan-api` and `healdan-web`.

## 10. Tests

- `healdan-core`: the service (set, clear, refusals, the admin event), and a Class's rename and removal carrying and
  deleting its layout.
- `healdan-api`: the two admin routes and the page's new member (including who may call them), and `getFolder`'s
  `listColumns` for a folder with a layout, a folder without, a folder with a blank Class under a Default Class that has
  one, a Store and a search folder, and its absence from a subfolder row.
- `healdan-web`: the columns hook with and without a layout (defaults, the per-Class key, Reset, unknown ids, the
  untouched `healdan.columns.folder` layout), the List Columns tab, and a test that every `ListColumn` id is a column
  the folder list offers. One browser spec: an administrator gives a Class a layout, and a person sees it in a folder of
  that Class and not in another.

## 11. Docs

- Admin Guide: `site/content/admin/settings/properties.md` gains List Columns.
- User Guide: the page that describes choosing columns (the builder finds it; several pages under
  `site/content/user/` mention columns) says that a folder's starting columns can depend on its Class, and what Reset
  to Default returns to.
- `healdan-core`'s, `healdan-api`'s and `healdan-web`'s `CLAUDE.md` files for the new table, routes and tab.
- `docs/superpowers/specs/2026-11-19-list-columns-design.md` ruled out "a layout per folder"; add a line there pointing
  here, as this changes the folder list's rule from one layout to one per Class.

## 12. Left to the builder

- The table's and classes' exact names, and the Flyway version.
- The shape of the shared column code's change (§6) and where the shared column names live (§7).
- The exact localStorage key for a Class's layout, and how a Class's word is made safe in it.
- The wording of the new strings, following the Properties screen's.
