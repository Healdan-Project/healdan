# Property Columns in Mixed Lists: Design

Date: 2026-12-24. Status: approved by the owner, 2026-12-24.

Stage three of custom properties, piece two, second part. It follows the property columns of a folder's list
(`2026-12-21-properties-by-class-design.md` §6, called "the folder design" here), the folder's property filters
(`2026-12-22-property-filters-design.md`) and the search's (`2026-12-23-property-search-filters-design.md`, which left
these columns and sorts to this design).

## 1. Intent

A folder's list can show a custom property as a column, such as Invoice Number, and sort by it. A list whose documents
come from many folders and Classes can't: Search, Recent, Checked Out, a search folder's list and the page of one document
found by its number. A person who filters a search by Invoice Number can't see the number in the results. This piece gives
those lists the same columns.

## 2. Goals, Non-Goals, Anti-Goals

**Goals**

- In every mixed list, the Columns panel offers every custom property a folder's list could offer for some Class.
- A row shows a property's value where the property applies to the row's own Class, and a blank cell otherwise.
- A property column's heading sorts the list, in every mixed list.

**Non-goals**

- Rules by property for a search folder (the next piece, with #308).
- The search box finding a property's value.
- Taking the blank-Class rule to the Class column, the sort by Class and the Admin app's counts.
- A layout per Class for a mixed list. A mixed list has one layout, as today.
- The Trash, Favourites, a document's links and an email's copies: they aren't lists with a Columns panel.

**Anti-goals**

- A value shown on a row of a Class the property doesn't apply to (a hidden value). The folder design keeps these out, and
  so does this.
- A heading that looks sortable and does nothing.
- A column that comes and goes as Classes are ticked in Filters. The owner chose against it (§3).

## 3. The Owner's Decisions

1. **All properties are offered.** Every mixed list offers every property, whatever Classes are ticked in Filters. The
   filter rows stay by ticked Class; the columns don't follow them.
2. **Sortable everywhere.** Search and a search folder sort on the server; Recent and Checked Out in the browser, as their
   other columns do.
3. **Approach A, with search folders** (§7).

## 4. What Is Offered

The properties offered are those `PropertyScope` would make a column of for at least one Class: not a built-in, not hidden
in LogicalDOC's editor, of a kind Healdan offers, with a name a column id can carry, and not set to No Class. They come in
the profile's order. One limited to Classes carries those Classes, in stored order, as `GET /v1/properties/columns`
already gives them.

## 5. The API

### 5.1 `GET /v1/properties/columns`

Takes `all=true`: the answer's `columns` are then every property of §4, each limited one with its `classes`, and `limited`
is false, as ticking a Class would add nothing. `all` with a `class` is `400 bad-request`, naming `all`. Any other value of
`all` than `true` or `false` is `400`. Without `all`, or with `all=false`, the route is as it was.

### 5.2 Rows

A document's row carries `properties` (values by internal name, as a folder's rows do) on:

- `GET /v1/search`, in the scopes `documents`, `emails` and `all`;
- `GET /v1/documents/recent`;
- `GET /v1/me/checkouts`;
- a search folder's children in `GET /v1/folders/{id}/children`;
- `GET /v1/documents/{n}`, which the page of one document draws as a row.

The values are read as a folder's are (`DocumentPropertyValues.of`), so each is judged by its own document's Class: a
hidden value, a blank one and a property hidden in LogicalDOC's editor are left out. A row with none carries `{}`. Other
routes that answer a `DocumentView` leave `properties` out, as today.

### 5.3 Sort

`sort` takes a property column's id on `GET /v1/search` (the three scopes above) and on a search folder's children, with
`order`. The order is the folder's (`FolderListing`'s property sort): by the value where the property applies to the
document's Class, with hidden values and none last in both directions, then the list's usual tie-break.

- An id of a property that isn't one of §4's answers `200` in the list's usual order, as a folder does for one it doesn't
  offer.
- A search sorted by a property is a sorted search: it has the limits and the answer shape a search sorted by a built-in
  column has.
- The scopes `folders`, `matters` and `clients` refuse a `p.` sort with `400`, as they refuse a `p.` filter.
- Recent and Checked Out take no `sort`, as today.

## 6. The User App

- **Asking.** One request, `GET /v1/properties/columns?all=true`, serves every mixed list. It is kept as any other answer
  is (30 seconds), and asked for only by a view that draws a mixed list.
- **Columns panel.** The properties come after the built-in columns under **Properties**, as in a folder. One limited to
  Classes names them beside its label, quietly, as a search's filter rows do when more than one Class is ticked.
- **Layouts.** A `p.` id is kept in the list's own layout (`documents`, `all`, `emails`, `recentDocuments`,
  `recentEmails`, `checkedOut`, `folder` for a search folder, and `beside`). No property column is shown by default. One
  kept but no longer offered is skipped and stays in storage, as in a folder.
- **A search folder** offers these columns, not a Class's: it has no Class and no Class layout, so it uses the plain
  `folder` layout, which folders whose Class has no layout use too. A property column ticked in one therefore shows in
  the other where it is offered. That is one layout doing what it does, as with `beside`, and is left so. A search folder's
  Filters panel offers no property rows, as today: the server ignores property filters there.
- **Search has two lists of properties**: its columns and sort go by all of them, its filter rows and counts by the ticked
  Classes, as before.
- **Cells** are drawn by `views/propertyColumns.tsx`, as a folder's. A row of a Class the property doesn't apply to is
  blank.
- **Sort.**
  - Search and a search folder put the `p.` id in the address and send it, as a folder does. An id the list doesn't offer
    shows no arrow.
  - Recent and Checked Out sort their rows in the browser by the row's value, in the server's order for the property's
    type, so one heading sorts the same way in every list: text without regard to case, numbers by amount, dates by their
    moment, No before Yes when ascending (as a folder sorts them), a person by the name shown. Rows with no value come
    last in both directions, and ties keep the list's own order.
  - A `p.` sort in the address is always sent, as a folder sends it before it knows what it offers: the server answers an
    id it doesn't offer in the list's usual order. While the columns haven't answered, or can't be had, no property
    column is drawn, and a sort by one shows no arrow and reads as the list's usual order (in Search, "by relevance").
    Nothing waits for the columns.
- **Beside the reading pane** the one `beside` layout is shared by every list, so a property column ticked there shows
  beside any list that offers it. That is how `beside` already works, and is left so.
- **The page of one document** (`/doc/N`) shares Search's `documents` layout, so it draws the same property columns from
  its one row. After a check-out, a release or a restore there, the row keeps its property values until it is read again.

## 7. Approaches

- **A. One list of all properties, values on every row.** Chosen. The app asks once; the rows of each mixed list always
  carry their values, at one more read per 500 rows, which a folder already pays. Columns appear at once when ticked.
- **B. Each list's answer names its property columns**, as a folder's does. No extra request, but the same list repeats in
  every page of every search, and three routes change shape for something that is the same everywhere.
- **C. Values only when asked for.** The app names the columns it shows and the server reads those. It saves the read
  when no property column is shown, but a ticked column refetches the list, the request and its cache key grow, and it
  differs from a folder.

The owner picked A, and to include a search folder's list, so that no document list with a Columns panel is left without
these columns.

## 8. The Server

- `PropertyScope` gains the list of §4, sharing `columnsForEach`'s column rules and `offeredFor`'s `Offered`.
- `PropertyColumnsResource` takes `all`.
- The four routes of §5.2 attach `DocumentPropertyValues.of(ids)` to their rows, as `FolderResource` does.
- `SearchResource` and a search folder's children let `sort` name a property. `DocumentSearch` treats a property sort as a
  sort; `FolderListing.sortedPage` and the ids form of `page` take one.
- No table changes, and no upstream file is edited.

## 9. Tests

- Core: the list of §4 (order, No Class left out, hidden left out, `classes`); a property sort over ids, with a hidden
  value and none last, ascending and descending, with a filter set.
- API: `all`, its refusals, and that the route is unchanged without it; `properties` on each route of §5.2, with a hidden
  value left out; a search and a search folder sorted by a property, by one not offered, and the refusing scopes; the
  contract tests.
- Web: the columns offered in each mixed list, the Class names, a kept unoffered id, the address and request of a sorted
  search, the browser sort of each type with empty values last, no property column while the columns can't be had.
- Browser: one test in `admin-property-classes.spec.ts`: a search shows a Class's property as a column, sorts by it, and
  a document of another Class has a blank cell; Recent shows the same column.

## 10. Docs

- User manual: Searching (columns and sort by a property), the pages for Recent and Checked Out and for search folders
  where columns are described, and the page on choosing columns.
- Admin manual: Properties (a property is a column in every list of documents).
- Developer Guide: the API page (the route's `all`, `properties` on more rows, the sorts), The Web App, Tests.
- `healdan-api/CLAUDE.md`, `healdan-core/CLAUDE.md`, the User app's `CLAUDE.md`.
- `openapi.yaml`: `DocumentView.properties`' description, the search's `sort`, the route's `all`.
- A pointer to this design in the search filters design.

## 11. Left to the Builder

- Whether the search's `sort` parameter gets a schema of its own or shares the folder's.
- The name of `PropertyScope`'s new method and of the web hook.
- How a search folder's children sort by a property within their limit of 1,000.
- Where the browser sort's comparison lives beside `compareRows.ts`.
- How the Columns panel carries a property's Class names (`@healdan/ui`'s panel takes an id, a name and a group today).

## 12. Calls Made After the Builder's Check

- Yes/No sorts No first when ascending in the browser, to match the server and a folder (§6). The first draft said Yes
  first.
- A `p.` sort is always sent (§6). The first draft held it back until the columns were known.
- The shared `folder` layout between a search folder and folders with no Class layout is accepted (§6).
- Checked Out has no limit on its rows, and the left pane's count reads the same route, so it now reads property values
  too: one read per 500 rows.
- `all=true` shows every offered property's label and Classes to anyone signed in, which `class=` already allows.
