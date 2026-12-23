# Properties by Class, and property columns: design

Date: 2026-12-21. Status: approved by the owner, 2026-12-21. The plan is
`docs/superpowers/plans/2026-12-21-properties-by-class.md`.
Amended 2026-12-22 while building Part A: Clear Hidden Values (C5, §5.6), the write check's two cases (C4).
Amended 2026-12-22 while building Part B: a search folder's rows and a property's sort (§5.5), what a layout's save stores
(§5.5), `PropertyScope`'s questions for the columns (§5.2), a date's cell drawn as a day (§6).
Stage three's first piece, filtering a folder's list by these properties, is
`2026-12-22-property-filters-design.md`.

This is stage two of list columns by Class (`2026-12-21-columns-by-class-design.md`, cited as "stage one"), designed
with Healdan-Project/healdan#310.

## 1. Intent

A custom property an administrator adds is on every document and folder: it shows in every form, empty where it means
nothing. The owner files invoices, manuals and letters in one system, and wants Invoice # on invoices only, the
publisher's number on manuals only. And a folder's list can't show a custom property at all, so stage one's layout for
an Invoices Class can't hold the three columns it was wanted for (number, date, amount).

Stage two does both: a property applies to every Class or to the Classes an administrator ticks, and a folder's list
can show, and sort by, the properties of its Class.

## 2. Goals, non-goals, anti-goals

**Goals**

- An administrator says, per custom property, where it applies: every Class, or chosen Classes.
- A document or folder shows and takes only the properties that apply to its Class: in its details, Edit Properties,
  the filing form, the helper's Save and Properties windows, an administrator's folder properties, and the API.
- A form's fields follow the Class as a person changes it, before saving.
- A value whose property stops applying is kept, hidden, and shows again when the property applies again.
- A Class's list columns (stage one's List Columns tab) and a person's Columns panel offer the Class's properties, and
  a folder's list sorts by them.
- Nothing changes for a firm until an administrator limits a property or adds a property column.

**Non-goals**

- Finding by a custom property: filters, search and search-folder rules. Stage three, with
  Healdan-Project/healdan#308.
- Property columns in lists that mix Classes (search results, a matter's list, Recent, Checked Out, search folders).
- A property tied to a Subclass. Named groups of properties.
- A required custom property. Every one stays optional.
- A per-property switch for passing down from a folder.
- A view of the properties from a Class's side. The Custom Properties tab's Applies To column answers it.
- Import and export of the definitions (Healdan-Project/healdan#245).
- The built-in properties. Each keeps applying as it does now.

**Anti-goals**

- A value lost because a Class was changed by mistake, a folder was moved, or a Class was unticked.
- The rule for whether a property applies living in more than one place on the server.
- A hidden value leaking: shown in a list, a form or details of a document whose Class it doesn't apply to.
- Any change to the structure of LogicalDOC's tables, or to how a value is stored.

## 3. Approaches

**How a property is tied to Classes.** Per property, with a list of Classes (chosen by the owner), over named groups of
properties attached to Classes: a group is a second thing to name and manage, and a property two groups share is
awkward.

**When a property stops applying.** The value is kept but hidden (chosen by the owner), over clearing it: one mistaken
Class change or folder move would destroy values with no way back.

**Where property columns show.** Folder lists only (chosen by the owner), as stage one's layouts are, over every list:
in a list that mixes Classes the column is mostly blank until a person can filter by it.

The three below are the builder's calls, told to the owner, who left them to the builder:

1. **Where "applies to" is kept.** A table of Healdan's own (chosen), over one LogicalDOC template per Class, which
   breaks the one profile Healdan's rules, search and API rely on.
2. **How a value is hidden.** Nothing about storing or passing down a value changes: one rule filters it on the way
   out and refuses it on the way in (chosen). Two others were dropped. Moving hidden values to a side table: every Class
   change and folder move would move rows, and a bug there loses values. Teaching inheritance to skip objects a property
   doesn't apply to: inheritance reads only the folder directly above, so a value would stop at the first folder of
   another Class, a Class ticked again would need the whole firm restamped, and a skipped value could lose the mark that
   makes it the object's own (the builder check, 2026-12-21).
3. **How a list gets the values.** Each row of a folder's list carries its own Class's property values (chosen), over
   the app naming the columns it wants: every tick would read the list again and split its cache.

## 4. What is decided

**By the owner**

- O1. A property applies to every Class or to the Classes ticked. Today's properties start as every Class.
- O2. A value whose property stops applying is kept, hidden everywhere, and returns when it applies again. This holds
  for a document's Class change, a move that changes its inherited Class, and an administrator unticking a Class.
- O3. Property columns are offered in folder lists only.
- O4. The Admin app: the property's dialog gains **Applies To**; the Custom Properties tab gains an **Applies To**
  column; the List Columns tab offers a Class its properties under the built-in columns (mockup accepted 2026-12-21).

**Calls (the builder's, for the owner to check)**

- C1. Class only. A property can't be tied to a Subclass.
- C2. An object's Class, for this rule, is the Class the profile gives it: its own or the one it inherits, the Default
  Class where that is blank. A document's own Class decides for the document, not its folder's (a folder of Invoices
  can hold a document of another Class, which then has no Invoice #).
- C3. Passing down is unchanged underneath. A value is stored and passed down the tree exactly as now, through folders
  and onto documents it doesn't apply to, where it is hidden; it shows wherever it applies. So a value set on a matter's
  folder reaches an invoice three folders down even when a folder between them is of another Class, and ticking a Class
  again needs no repair. Two things follow that the owner should know: a folder whose Class changes keeps passing down a
  value it no longer shows, until an administrator changes it where it shows or clears it (C5); and a copy of a
  document, a folder or a workspace template carries hidden values with it, as it carries every value.
- C4. A request that gives a property a value where it doesn't apply to the Class the object will have after that
  request is refused, `422`, naming the field. So is `null` for a property that has a value, sent together with a Class
  it doesn't apply to: left out, the value is kept. This is the API's check alone (`PropertyInput`): moves, copies,
  check-ins, restores and the listeners never refuse or remove a value because of its Class.
- C5. A hidden value still counts as in use. Removing a property or a List's choice is still refused while anything
  holds it; the Admin app says how many of the holders are hidden and offers **Clear Hidden Values**, which asks first
  and can't be undone. The count includes values passed down to where they don't apply (C3). Clearing takes no value
  anyone can see: it removes a hidden value only where it is the object's own, never an inherited copy, and leaves a
  folder's that still shows on something below it, the Trash's items included. It is offered only while something can be
  cleared (`hiddenClearable`, §5.6); otherwise the app says why nothing can.
- C6. Removing a Class takes it out of every property's list. A property left with none applies to no Class, is shown
  as **No Class**, and its values stay, hidden, until an administrator ticks a Class or Every Class.
- C7. A rename of a Class carries over, in the rename's own transaction, as stage one's layouts do.
- C8. A limited property is still indexed for search as LogicalDOC indexes it today. Nothing searches those fields, and
  stage three decides what search does with hidden values.
- C9. Property cells show on document rows only, as the Class and Subclass columns do.
- C10. An older helper's own windows, which know nothing of this, show every property as they do today; a value typed
  into one that doesn't apply is refused in the server's words (C4). They never send a hidden value by themselves, as
  the API answers none (§5.4).
- C11. A property whose internal name isn't lower-case letters and digits (one made in the Classic Interface before it
  went) can be limited to Classes like any other but isn't offered as a column.

## 5. Server

### 5.1 Storage

Flyway `V19__property_classes.sql`, one table:

```sql
create table hd_property_classes (
  hd_property varchar(255) primary key,   -- the property's internal name (ld_template_ext.ld_name)
  hd_classes  text not null               -- a JSON array of Class words, possibly empty
);
```

No row means every Class. A row means those Classes only; an empty array is C6's No Class. The words are the Classes'
words as `ClassOptions` keeps them. `PostgresMigrationsTest` and `HealdanMigratorTest` follow V19 as they followed V18.
The move's `TARGET_VERSION` stays 13: it is the version that pairs with the MariaDB source.

Values stay in `ld_document_ext`, `ld_folder_ext` and `ld_version_ext` exactly as now. Nothing is moved, copied or
cleared by this rule, except by Clear Hidden Values (§5.6). The profile's listeners and `Inheritance` are not changed, nor
is how `Propagation` passes values down (C3); `Propagation.inheritAgain` was added for Clear Hidden Values alone.

### 5.2 The rule: `PropertyScope`

One class in `healdan-core` (`com.logicaldoc.healdan.profile`), the only place that reads the table:

- `applies(String property, String docClass)`: true for a built-in property, for a custom one with no row, and for one
  whose row lists `docClass` (exact word, as stage one's lookup).
- `classesOf(String property)`: `null` for every Class, else the list.
- `columnsFor(String docClass)`: the custom properties that apply to it and that a list can show as columns (§5.5), in
  the profile's order, each a `PropertyColumn`; and `columnsForEach(docClasses)`, the same for many Classes in one
  read, for the admin API's page.
- `condition(classes, docClass, params)`: the same rule as an SQL condition, for the sort by a property (§5.5), which can't
  read every row first. A test holds it equal to the rule in Java.
- `set(property, classes)`, `renamed(from, to)`, `removedClass(docClass)` and `removedProperty(property)`, called only
  from `CustomProperties` and `ClassOptions` (which are in `admin.properties`, so these are public) inside their locks
  and transactions.

It reads the table once per request at most, or caches it and drops the cache on every write; the builder chooses, but
a change by an administrator is seen by the next request on that server, so a cache is dropped after the commit, not
inside the transaction.

Where the rule needs an object's Class and the stored one is blank, it is the Default Class, as the profile reads it.

A `classes` list is refused (`422`, field `classes`) when a word isn't a Class now. An empty list from the Admin app is
refused too: No Class comes only from C6.

### 5.3 Where the rule is asked

Storing and passing down don't ask it (C3). Every route that answers or takes a custom value does. The builder finds
each one; these are known:

- **Reading a document's or a folder's properties**: `ProfileFieldPage` (`GET /v1/documents/{n}/properties`,
  `GET /v1/folders/{id}/form`) and the admin's `FolderProperties` (`GET /v1/admin/folders/{id}/properties`). §5.4.
- **Writing** (`PropertyInput`: the `PATCH`, `POST /v1/documents`, `POST /v1/emails`, an attachment's filing, the
  admin's folder `PUT`). C4, with the Class worked out first, whatever the order the values were sent in: the Class
  sent (a rename followed), else the stored one, else the folder's, else the Default Class. A value sent unchanged is
  still dropped before any check, as now. The admin's folder `PUT` leaves a custom property that is
  left out as the folder keeps it, whatever the Class, as it may apply only since the sender read the folder; a Class or
  Subclass left out goes back to inheriting. An empty value for a property
  shown empty is a value sent unchanged; `null` for one that has a value, sent with a Class it doesn't apply to, is
  refused (C4). Save to Matter's attachments leave out the email's properties, its Subclass among them, that don't fit
  the Class sent, asked again after each is left out, and refuse only what the request itself sent.
- **List rows** (§5.5).
- **Held counts** (`WordRows`): unchanged, plus the counts by Class (§5.6).

No version, Trash or export route answers a custom value today; one added later asks the rule.

### 5.4 The public API's forms

`ProfileField` gains `classes`: `null` for a built-in property and for a custom one that applies to every Class, else
the list of Classes. `ProfileFieldPage` answers every custom property, as now, each with its `classes`, so a form can
follow the Class as it is changed without another request. A property that doesn't apply to the object's Class is
answered as if it were empty: `value` null, no `source`, `inheritedFrom` or `overrides`. A hidden value is in no answer.
So a form that brings a property in on a Class change shows it empty, if it didn't apply when the form opened; left
empty it isn't sent, and the kept value shows once the save has made it apply. One that applied when the form opened,
left it and comes back shows what it held then.

`ProfileFieldPage` gains `classWhenBlank`: the Class the object has while its Class field is blank or follows the
folder (the folder's, else the Default Class), which no answer carries today.

A client shows a custom field only when its `classes` is `null` or holds the form's Class: the Class field's draft, or
`classWhenBlank` while that is blank. That is the whole client rule, and `openapi.yaml` says it once on
`ProfileField.classes`. A field not shown is not sent.

The admin's `FolderProperty` gains `classes` and follows the same two rules.

### 5.5 A folder's list

- **The folder's answer.** `GET /v1/folders/{id}` gains `propertyColumns`: for a folder that has a Class by stage one's
  rule (inside a matter), the properties that apply to its Class, each `{ id, label, type }`, with `id` the column id
  below and `type` as `ProfileField.type` (a List is `string`); `[]` where none, and for a folder stage one answers no
  Class for. It lists only what `CustomProperties.list()` does, less C11's. It is answered whether or not the Class has a layout, as a person's Columns panel offers them either way.
- **Column ids.** A property's column id is `p.` and its internal name (`p.invoiceno`). Internal names are lower-case
  letters and digits, never change and are never reused, so the id is stable and can't meet a built-in id. `ListColumn`
  in both API files becomes the built-in enum or the pattern `^p\.[a-z0-9]+$`; stage one's agreement test still holds
  the built-in ids equal.
- **A Class's layout.** `ClassColumns` takes a `p.` id on write when the property exists and applies to that Class,
  and refuses any other as it refuses an unknown id now. On read it drops a `p.` id whose property is gone or no longer
  applies, as it drops an unknown id; the stored row keeps it until the layout is next saved, which stores what was
  drawn. So a save is written even when it equals what a read shows, and is recorded only when the layout shown changes.
  What makes a property one Healdan lists, its kind (`PropertyKind`), is in `profile`, so that `PropertyScope` can ask it.
- **The rows.** On `GET /v1/folders/{id}/children` only, a document's `DocumentView` gains `properties`: a map from
  internal name to value, holding the custom properties that apply to that document's own Class and have a value.
  Hidden values are never in it. A search folder's rows, which the same route answers, carry none. The values are read
  in bulk per page beside `DocumentExtras`' own, not one query a row, each by the type the profile gives its attribute, never the row's own (a Number
  made in the old editor can be an integer). A value is JSON of its kind: text and a List's word as a string, a number, a boolean, a date as the API writes
  dates, a person as the API names a person elsewhere in a row.
- **Sorting.** The children route's `sort` takes a `p.` id. For a property the folder offers, the order is by the value
  in its type's own column, a row with no value, or whose value is hidden (the join reads the document's Class, blank as
  the Default Class), last in either direction, then by the list's usual tiebreak; a person sorts by name. Folders stay
  where the list keeps them. A `p.` id the folder doesn't offer, as from a bookmark made before a Class was unticked,
  sorts as if no `sort` were given, so the list still answers; so does one given for a search folder's rows, which
  the same route answers. Every other route, search included, refuses a `p.` id as an unknown key (`400`); the `sort`
  parameter the routes share in `openapi.yaml` is split to say so.

### 5.6 The admin API

- `CustomProperty` (in `PropertiesPage`) gains `classes` (`null` or the list) and `heldByClass`: for each Class, how many
  documents and folders, the Trash's included, hold a value of it. The app adds up the Classes the property doesn't
  apply to for the hidden count, and the Classes being unticked for the dialog's warning. A List's choice gains
  `hidden`: how many of its holders are hidden (its schema becomes `PropertyChoice`, as `PropertyWord` is the
  Subclasses' too). Both gain `hiddenClearable`: how many values Clear Hidden Values would clear now.
- `NewCustomProperty` and `CustomPropertyChange` take `classes`: `null` for every Class, else a non-empty list. A
  change that leaves `classes` out leaves it as it is.
- `DELETE /v1/admin/properties/custom/hidden?name=<name>`, with an optional `choice=<word>`: Clear Hidden Values.
  Removes that property's values, or with `choice` only those holding that word, from every document and folder it
  doesn't apply to, the Trash's included, with their `hd_local_value` marks, where the value is the object's own (C5). A
  folder whose hidden value still shows on something below it, in the Trash or not, is skipped. What is below a cleared
  folder follows at once: it takes the next folder's value above, or none, and the Trash's copies go. Shortcuts are left
  out, and versions keep theirs, as history. Known limit: the inherited copy on an item in the Trash whose folder was
  since emptied by hand can't be cleared, and keeps the property from being removed until the item is restored or
  destroyed. It marks
  the documents for reindexing and drops what caches them, as a rename of a word does. It answers the page. Like every
  route here it runs under the Settings lock, and writes the Audit Trail.
- The Audit Trail, in words (`AuditWords`, one-dot keys as stage one learnt): a change of where a property applies
  names the Classes before and after (a `classes` change on `property.changed`); Clear Hidden Values names the property and the count.
- `PropertyColumns` and `PropertyClass.columns` (stage one) take and answer `p.` ids. `PropertyClass` gains
  `propertyColumns` as §5.5's, so the List Columns tab needs no second request.

## 6. User app, and the helper's pages

- **Forms**: `FieldsForm`, which Edit Properties, the filing form and the helper's Properties page share, and the
  helper's Save page's own `NewDocumentForm`. A custom field is drawn only by §5.4's client rule, following the Class
  as drafted the way Subclass's choices do. A field that leaves the form on a Class change is not sent; one that enters
  shows what it held when the form opened, empty if it didn't apply then (§5.4). Save as New Document copies only fields
  the new form shows, and the helper's Save keeps the others while the person looks for a folder, for the next form that
  shows them. A required field that enters isn't waited for: the folder may pass down a value the form isn't told of, so
  the server refuses a filing that lacks one. A yes-or-no limited to Classes is picked from None, Yes and No, so that No can be
  sent over a kept Yes.
- **Details** (`DocumentProperties`, the helper's Open details). A custom property shows only when it applies to the
  document's Class and has a value.
- **Columns.** `useDocumentListColumns` for a folder adds the folder's `propertyColumns` to what it offers: in the
  Columns panel under the built-in ones, named by `label`, sortable, a cell drawn by `type` from the row's `properties`
  (a date as a day, the UTC day it is kept as, with `formatDay` as the details show it; a yes/no as Yes or No; a number
  plain; a person by name). A stored layout's `p.` id the folder doesn't offer is skipped, as an unknown id is now, and
  kept in storage.
- **A person's own layout.** Unchanged from stage one: a folder whose Class has a layout uses that Class's key, any
  other the one `folder` key. Under the `folder` key a property column a person adds shows only in folders that offer
  it.
- **The helper's own windows** (`FormModel`, the fallback and the windows off macOS): `Shown` follows the same client
  rule (§5.4). This ships with the next helper release; until a person has it, C10.

## 7. Admin app

As the accepted mockup:

- **The property's dialog** (`PropertyDialog`, Add and Edit). **Applies To**: Every Class, or Only These Classes with a
  tick per Class in the Classes' order. Only These Classes with none ticked is refused before Save. On Edit, unticking
  a Class says, before Save, how many documents and folders of the Classes unticked hold a value, and that they stay,
  hidden.
- **Custom Properties tab.** An **Applies To** column: Every Class, the Classes' names, or No Class (C6), which is
  marked as needing attention.
- **Removing** a property or a choice that hidden values hold: the property's dialog, and a refusal, say how many are
  hidden and, while `hiddenClearable` is above 0, offer **Clear Hidden Values…** (for a choice, that choice's only),
  which asks first, naming that count and that it can't be undone, then lets the removal be tried again. With nothing to
  clear they say why: each still gets its value from a folder above, passes it to something that shows it, or is in the
  Trash. It waits
  while Applies To has changes not saved.
- **List Columns tab.** More Columns lists the built-in columns, then **Properties of <Class>** with the Class's
  `propertyColumns`; the preview names them by label.
- **Workspace Editor's folder properties** (`PropertiesPanel`): only the properties that apply to the folder's Class.

## 8. Upstream edits

None. LogicalDOC's tables, `Template`, `Attribute` and its search indexing are untouched.

## 9. Tests

- `PropertyScope`: the rule, a rename, a Class's removal to No Class, awkward Class words, a change seen by the next
  read.
- Kept and hidden: a Class change, a move under a folder of another Class, and an untick each hide a value in every
  answer without touching the stored row, and the reverse of each shows it again; a folder's value reaches a document
  it applies to through a folder it doesn't; a copy keeps hidden values.
- The API: `classes` and `classWhenBlank` on every form route, a hidden value in none; C4's refusal; the Class and a
  property set in one request, the property sent first; a hidden value's field left empty keeps the value; the admin folder `PUT` leaving a property that doesn't apply untouched; the children rows' `properties`
  without hidden values; sorting by each type, both directions, empty and hidden last; the default order for a `p.` id
  the folder doesn't offer, and `400` on search; `propertyColumns`; the contract tests for both API files.
- `ClassColumns` with `p.` ids: taken, refused, dropped on read and kept in the row.
- Admin: `heldByClass` and a choice's `hidden`, Clear Hidden Values (documents, folders, the Trash, one choice only,
  versions kept, reindexing, the Audit Trail), the
  words in `AuditWordsTest`.
- Web: forms following the Class; details; the Columns panel and cells per kind; the dialog, the column and the
  removal flow; the List Columns tab's properties.
- A browser spec: limit a property to a Class, file a document of that Class with a value, add the column for the
  Class, see and sort it in the folder, change the document's Class and see the value gone, change it back and see it
  return.

## 10. Docs

- Admin Guide, Settings › Properties: Applies To, hidden values and clearing them, No Class, property columns in List
  Columns; the two places that say no column uses a custom property.
- User Guide: properties in forms follow the Class; property columns in a folder's list.
- Developer Guide: the API page, the web app's page, how Healdan extends LogicalDOC (the one rule and where it is
  asked), tests.
- `CLAUDE.md` files: `healdan-core`'s profile and admin properties, `healdan-api`'s, the web apps', the helper's.
- Stage one's spec gets a pointer here; issue #310 is closed by the PR, with what stage three keeps.

## 11. Left to the builder

- Whether `PropertyScope` caches, and how.
- The SQL of the bulk read and of the sort, within §5.5.
- The exact JSON of a person's value in a row, matching how a row names a person now.
- The wording of every new string, in the app's voice, and the audit keys' names.
- How the work is split into pull requests (server rule and forms first, columns second, is the likely cut).
