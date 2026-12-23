# Filtering a Folder's List by Custom Properties

Design, 2026-12-22. Stage three of list columns by Class, piece one of three.

Stage one (`2026-12-21-columns-by-class-design.md`) gave each Class its own list columns. Stage two
(`2026-12-21-properties-by-class-design.md`, cited as "stage two") made a custom property apply to chosen Classes and
let a folder's list show and sort by one. Stage two left "finding by a custom property" to stage three. The owner split
that into three pieces on 2026-12-22 and chose this one first:

1. **Filtering a folder's list by a property** (this design).
2. Searching by a property, and property columns in lists that mix Classes. Its first part, the same filters on search
   results, is `2026-12-23-property-search-filters-design.md`; the rest is later, each its own design.
3. Search-folder rules, with Healdan-Project/healdan#308. Later, its own design.

## 1. Why

A folder of invoices can now show Supplier, Invoice Date and Amount as columns and sort by them, but a person can't
narrow the list to one supplier, to March's invoices or to the unpaid ones. The Filters panel knows only the built-in
filters (Edit Date, Type, Author, Class). Without a filter, a property column is something to read and sort, not
something to find by.

## 2. Goals, Non-Goals, Anti-Goals

**Goals**

- In a folder whose Class has custom properties, the Filters panel offers each of them, and the list narrows to the
  documents that match.
- Each kind of property filters in the way that suits it (§4).
- A filtered list's address holds its filters, as the built-in ones do, so Back, a bookmark and a pasted link keep them.
- A value that is hidden from a document (its property doesn't apply to the document's own Class) never matches, and is
  never counted.

**Non-goals**

- Search results, a matter's list, Recent, Checked Out and a search folder's rows. Pieces 2 and 3.
- Property filters in the Admin app or the helper.
- Filtering by a property with an old-style name (one a column id can't carry) or one LogicalDOC's editor marked
  hidden. They are no columns either (stage two).
- Saving a set of filters. Piece 3.

**Anti-goals**

- A second place that decides whether a property applies to a Class. `PropertyScope` stays the only one.
- A filter that turns a list into an error because of a stale bookmark (§5.3).
- A panel that grows without bound as an administrator adds properties (§6.1).

## 3. Decisions the Owner Made

- **Folder-list filters first** of the three pieces.
- **A Text property filters by a typed box**: the list keeps the documents whose value contains what was typed. Not a
  tick list of its values; an administrator who wants ticks makes the property a List.
- **Layout B**: under a Properties heading, each property is one row that opens to its control when chosen. A closed
  row with a filter set shows its value.
- **Filters travel as parameters named by column id** (`p.supplier=…`), the ids columns and the sort already use.

## 4. How Each Kind Filters

| Kind | Control | Matches |
|---|---|---|
| List | Tick list with counts, and None | Any ticked option, exactly |
| Person | Tick list with counts, and None | Any ticked person |
| Yes or No | Yes, No, and None, with counts | Any ticked answer |
| Text | Typed box | The value contains the text, ignoring case |
| Number | At Least and At Most | The value is in the range, ends included |
| Date | From and To | The value's day is in the range, ends included |

- **None** finds documents with no value for the property (the proposer's call, shown to the owner in the mockup).
  It is offered for the tick-list kinds only, and combines with the other ticks as one more option. A document whose
  value is hidden counts as having none.
- **A range** may have one end only.
- **A date property's value is a day**, compared as the UTC day the list shows (stage two's `formatDay`), so no time
  zone is sent for it.
- **Text** is trimmed; blank text is no filter. `%`, `_` and `\` in it are matched as themselves.
- A tick list's options are the values the folder's documents have, most first, as Author's are, not the List's whole
  set of options. A ticked value that no document has any more still shows, ticked, so it can be unticked (as the
  built-in groups do).

Within one property, ticks are alternatives. Different properties, and the built-in filters, all have to hold.

## 5. The API

`GET /v1/folders/{id}/children` takes the filters; no other route reads these parameters. One member is added to the
folder's own answer (§5.6).

### 5.1 Parameters

For a property column id `p.<name>` that the folder offers (`FolderView.propertyColumns`):

| Parameter | Kinds | Value |
|---|---|---|
| `p.<name>` (repeatable) | List, Person, Yes or No | An option's word; a username; `yes` or `no` |
| `p.<name>` (once) | Text | The text to find, 200 characters at most |
| `p.<name>.none` | List, Person, Yes or No | `true` |
| `p.<name>.min`, `p.<name>.max` | Number | A decimal number |
| `p.<name>.from`, `p.<name>.to` | Date | A day, as `2026-03-01` |

The OpenAPI document can't name each parameter, so the route's description states the pattern and the table above, and
the contract tests cover examples of each form.

### 5.2 What Is Refused

`400 bad-request`, naming the parameter:

- A value of the wrong form for the property's kind: text for a number, a day that isn't one, anything but `yes` and
  `no` for a Yes or No, anything but `true` for `.none`.
- A range that ends before it starts.
- A suffix the kind doesn't take (`.min` on a List, `.none` on a Text).
- A Text value given twice, or longer than 200 characters.
- More than 10 properties filtered in one request, counting only those the folder offers (§5.3), so a stale bookmark
  never trips it.
- Text Healdan can't keep (the existing `TextFilter` rule).

### 5.3 What Is Ignored

A `p.` parameter for a property the folder doesn't offer is ignored, and the list answers as if it weren't given: the
property was deleted, was limited to other Classes, the folder's Class changed, or the id never existed. This is what an
unoffered `sort` does today (stage two §5.5). A search folder's rows, which the same route answers, ignore every `p.`
parameter.

A ticked value that isn't one of a List's options, or a username nobody has, is not refused: it matches nothing.

### 5.4 Counts

`facets` takes a property column id beside `type`, `author` and `class`, for the tick-list kinds. `Facets` gains
`properties`, a map from id to:

```json
"p.supplier": {
  "options": [{ "value": "Northgate Paper", "count": 18 }, { "value": "Calder Freight", "count": 12 }],
  "none": 3
}
```

- `options` holds the values with documents, most first. A Person's option carries `displayName` as an Author's does,
  and its `value` is the username. A Yes or No's values are `yes` and `no`.
- `none` is left out when it is 0.
- Each property's counts apply every filter but that property's own, as the built-in facets do.
- An id the folder doesn't offer, or of a kind with no tick list, is ignored in `facets`; an unknown plain name is
  still refused, as today.

### 5.5 What Stays as It Is

- `documents`, the paging, the sort and the built-in filters and facets. A property filter counts as a filter wherever
  the route already asks whether the list is filtered (which rows show beside documents, "3 of 7").
- A filter on a property and a sort by the same or another property work together.

### 5.6 The Folder's Answer

A `PropertyColumn` in `FolderView.propertyColumns` gains `list` (a boolean, always present): whether the property is a
List. Its `type` is `string` for a Text and a List alike, and the app has to choose between a typed box and ticks (the
proposer's call; the server's `PropertyColumn` holds it already). The admin API's `PropertyColumn` gains it too, so the
two files' schemas stay the same.

## 6. The User App

### 6.1 The Panel

In a folder (not a search), when `propertyColumns` isn't empty, the Filters panel shows a **Properties** heading after
the built-in groups, with one row for each property in the profile's order, whether or not it is a column in the list.

- A row opens to its control (§4) and closes again; several may be open. A row with a filter set opens by itself when
  the panel opens.
- A closed row with a filter set shows it in short beside the name: the ticked values (the first, then "+2"), the
  typed text, "At least 500", "500 to 2,000", "From 1 Mar 2026".
- Counts are asked for only for the tick-list rows that are open, in the same request as the built-in counts.
- Text and numbers apply when the typing pauses or on Enter, not at each key. An At Most below At Least shows an
  error under the field and isn't sent. Dates apply as Edit Date's range does.
- The row's control is the shared library's, where it has one (`CheckGroup`, `DatePicker`); what's missing (the
  opening row, a number range) goes into `@healdan/ui`, not the User app.

### 6.2 The Address, the Chips and the Count

- The address holds the API's own parameters (`?p.supplier=Northgate%20Paper&p.amount.min=500`). The router keeps a
  `p.` key of a well-formed id and drops the rest. The shared address parser (`@healdan/shell`'s `parseSearch`) keeps
  every value of a repeated `p.<name>` key, as it does for the built-in multi-valued filters; today it would keep the
  last alone. A value the API would refuse (§5.2) is left out of the request, as
  the built-in filters do, so a pasted address never turns the list into an error.
- A filter in the address for a property the folder doesn't offer is left out of the request and shows nowhere; the
  next change to the filters drops it from the address.
- Which filters are offered, and of what kind, comes from the folder's answer. So when the address holds a `p.` key,
  the list, the counts and "3 of 7" wait for the folder's answer before they are asked for; with no `p.` key they are
  asked for at once, as today. The Filters button's number counts only the filters that are sent.
- Each property with a filter is one chip, "Supplier: Northgate Paper", removable as the others are, and counts once in
  the Filters button's number. Clear All drops them too.
- Moving to another folder keeps the address's filters as it does today; one the new folder doesn't offer falls under
  the rule above.

### 6.3 Words

New strings, in the User app's string table: the Properties heading, None, Yes, No, At Least, At Most, From, To, the
closed row's short forms and the chip's form. The Text box's placeholder is "Contains".

## 7. The Server

- **`ListingQuery`** gains the property filters: for each, the `PropertyColumn` and one of a set of values with a
  none flag, a text, a number range or a day range. `filtered()` counts them, and `without(facet)` drops one
  property's.
- **`FolderListing`** adds each filter as its own join on the property's values, with the Class rule on the join
  through `PropertyScope.condition`, as the sort's join has it, so a hidden value is no value. `condition` binds one
  fixed parameter name today and allows one condition a query: it takes a name for its parameters, so that two
  filters, or a filter and the sort, each on a property limited to different Classes, keep their own Class lists
  (a test covers exactly that). The value is read from
  the column of the type the profile gives the property, never the row's own (the fix in Healdan-Project/healdan#440).
  None is "no joined row, or a blank value". A Person compares the username kept with the value. Text compares in lower
  case with the pattern characters escaped. The sort's join stays its own.
- **The counts** group the same join by value, on the list's scope with the other filters applied.
- **`Filters`** (the API's parser) reads the `p.` parameters from the request's query, resolves each against the
  folder's `PropertyScope.columnsFor`, and builds the query or the refusal. It reads `hd_property_classes` no more
  often than a sorted page does today.
- No table changes and no migration. No upstream file is edited.

## 8. Approaches Considered

How a filter travels in the request and the address:

1. **Parameters named by column id** (chosen). The same ids as columns and sort, plain in an address, and the same
   shape as `author` and `class`. The OpenAPI document describes the pattern in words.
2. **One repeated `property` parameter with a grammar** (`supplier:is:…`). Declarable exactly, but a new small
   language beside plain parameters, with escaping for a colon in a value.
3. **One JSON parameter.** The most flexible, and more than a folder's filters need; addresses stop being readable.

Search-folder rules (piece 3) may want a richer stored form. That is a storage format and needn't be this one.

## 9. Tests

- **Core:** each kind's filter, None, hidden values never matching or counted, a row whose stored type differs from the
  profile's, the counts leaving out the property's own filter, a filter with a property sort, text with `%` and `_`.
- **API:** each parameter form, each refusal in §5.2, each ignored case in §5.3, the `facets` answer, the contract
  tests.
- **Web:** the panel's rows opening and their short forms, each control, the pause before text applies, the address
  round trip, the chips, the count, a stale `p.` key.
- **Browser (`docker/smoke-test.sh` step 9):** in a Class's folder, filter by a List property and by a text, see the
  list narrow and the chip, reload and see it kept, and see a document of another Class left out.

## 10. Docs

- User manual, Getting Around: the Filters panel's Properties.
- Admin manual, Properties: that a Class's properties are filters in its folders, and which old properties aren't.
- Developer Guide: the API page (the parameters, the refusals, the counts), The Web App (the panel and the address),
  How Healdan Extends LogicalDOC (the listing's joins).
- `openapi.yaml`; `healdan-core/CLAUDE.md`'s paragraph on property columns.
- Stage two's spec gets a pointer here.

## 11. Left to the Builder

- The shape of the filter inside `ListingQuery` and the join aliases.
- Whether the opening row is a new `@healdan/ui` component or an existing one.
- How long the pause before text applies is, following the app's other typed filters.
- The closed row's exact short forms, within §6.1.
