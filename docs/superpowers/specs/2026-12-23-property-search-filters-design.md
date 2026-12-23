# Filtering Search Results by Custom Properties

Design, 2026-12-23. Stage three of list columns by Class, piece two, first part.

Piece one (`2026-12-22-property-filters-design.md`, cited as "piece one") let a folder's list be filtered by its Class's
custom properties. The owner chose on 2026-12-23 to start piece two with the same filters on search results. Two things
stay for later designs of their own: the search box finding a property's value, and property columns in lists that mix
Classes (now `2026-12-24-property-columns-mixed-lists-design.md`). Search-folder rules (Healdan-Project/healdan#308) are piece three.

## 1. Why

A person who searches for "paper" and gets 300 hits can narrow them by Type, Author, Class and Edit Date, but not to one
supplier or to invoices over 500, though the same person can do that in the invoices' folder since piece one. A search
is where a list is longest and narrowing matters most.

A folder has one Class, so it knows which properties to offer. A search's results mix Classes, so this design has to say
which properties a search offers.

## 2. Goals, Non-Goals, Anti-Goals

**Goals**

- Search's Filters panel offers custom properties, and the results narrow to the documents that match.
- Which properties are offered follows one rule a person can see (§3).
- The filters behave as a folder's do: the same controls, the same address parameters, the same chips, the same limit
  of ten, and a hidden value never matches and is never counted.

**Non-goals**

- The search box matching a property's value. Later, its own design.
- Property columns, or a sort by a property, in search results, a matter's list, Recent or Checked Out. Since designed in
  `2026-12-24-property-columns-mixed-lists-design.md`.
- A search folder's rows. Piece three.
- The folders, matters and clients scopes, which take no filters today.

**Anti-goals**

- A filter offered that can match nothing in the results because of its Class.
- A second copy of the panel's rows, the address handling or the filter SQL. Piece one's are reused.
- A pasted or stale address that turns the results into an error.

## 3. Decisions the Owner Made

- **Filter search results first**, of piece two's three parts.
- **Properties are offered by ticked Class.** The panel always offers the properties that apply to every Class. Ticking
  a Class in the Class filter adds that Class's own properties. With no Class ticked, a line says to tick one to filter
  by its properties.

What follows from it, which the owner was told: with two Classes ticked the panel offers the properties of both, and a
filter on one Class's property keeps only that Class's documents, as a hidden value never matches.

## 4. Which Properties a Search Offers

For the Classes the `class` filter names (none, one or several), the offered properties are, in the profile's order:

- every custom property that applies to every Class, and
- every custom property limited to Classes, where at least one named Class is among them.

Only properties that can be a list column are offered, as in a folder (piece one §2): not one with an old-style name,
not one LogicalDOC's editor marked hidden. `PropertyScope` decides all of it; nothing else reads which Classes a
property has.

A Class named in the filter that no longer exists offers nothing of its own. The Default Class is offered its properties
when it is ticked by its word, as any Class is.

### 4.1 A Document with No Class Stored

`PropertyScope` takes a document whose stored Class is missing or blank as one of the Default Class. The Class filter and
its counts don't today: they skip such a document, so ticking the Default Class would offer its properties and drop the
very documents that hold their values. This design makes the two agree (the proposer's call, put to the owner with the
design): in the Class filter and the Class counts, a document with no Class stored counts as the Default Class, by
`PropertyScope`'s own blank test. This changes a folder's Class filter and counts as well as a search's, as they are one
piece of code. There is always a Default Class: where the setting is missing or blank it is `Docs`
(`HealdanSettings.defaultClass()`), as `PropertyScope` already takes it (amended 2026-12-23 while building).

## 5. The API

### 5.1 The Offered Properties

`GET /v1/properties/columns` answers the properties a search offers for some Classes, so the app can draw the panel and
check an address before it searches:

- `class` (repeatable, optional): the Classes ticked.
- Answers `{ "columns": [PropertyColumn…], "limited": true|false }`: each column a piece-one `PropertyColumn` (`id`,
  `label`, `type`, `list`) with one more member, `classes`: the Classes the property is limited to, or left out when it
  applies to every Class. `limited` says whether any property that could be offered is limited to Classes, whatever
  `class` was given, so the app knows whether ticking a Class could add anything.
- Any signed-in person may ask. It tells nothing a folder's answer doesn't already tell.

`PropertyColumn.classes` is optional in the schema, and a folder's answer leaves it out, as today.

### 5.2 The Search

`GET /v1/search`, in the `documents`, `emails` and `all` scopes, takes piece one's parameters (`p.<name>`, `.none`,
`.min`, `.max`, `.from`, `.to`) and property ids in `facets`, with piece one's rules unchanged:

- **Refused (`400`)**: piece one §5.2's list, word for word, and any `p.` parameter or property facet in the folders,
  matters and clients scopes, as those scopes refuse every filter today.
- **Ignored**: a `p.` parameter for a property the search doesn't offer for its `class` filter (§4). So a filter left
  in the address after its Class is unticked, or a stale bookmark, still answers.
- **The limit of ten** counts offered properties only.

The filters narrow the hits the way the built-in filters do, in the same query, before the page is cut and the total
counted. The search's `sort` takes no `p.` id, as today. (It does since
`2026-12-24-property-columns-mixed-lists-design.md` §5.3.)

### 5.3 The Counts

A property id in `facets` answers under `facets.properties`, in piece one's shape. The counts are taken over the same
hits as the built-in counts, so `partial` covers them too: over the best-ranked window when the search has more hits than
that. Each property's counts apply every filter but its own.

## 6. The User App

- **The panel.** In Search, after the built-in groups, the Properties heading and piece one's rows, for the properties
  §5.1 answers for the ticked Classes. The heading shows only when there is a row or the line below. When no Class is
  ticked and `limited` is true, a line under the rows says "Tick a Class to filter by its properties."; a firm with no
  property limited to a Class never sees it. When more than one Class is ticked, a row for a property
  limited to Classes names them beside its label, quietly, so a person sees why it narrows to those.
- **Asking for the columns.** The app asks `GET /v1/properties/columns` with the address's `class` values, and asks
  again once an answer is 30 seconds old, on the next visit or a return to the window, as the server ignores a filter by a
  property it no longer offers (amended 2026-12-23 in review; it was kept for the session). The search itself doesn't wait for it unless the address holds a
  `p.` key, in which case the search, its counts and the total wait, as a folder's list does (piece one §6.2).
- **While the columns for a new set of Classes are asked for**, the rows of the last answer stay drawn, and the filters
  wait as they do before a folder has answered, so no `p.` key is dropped or sent on the strength of the old answer.
  **If the columns can't be had**, the search runs without the property filters, the panel says the properties are
  unavailable in the words its counts use, and the address keeps its `p.` keys for the next try. When the address holds
  one, a line above the list and the panel both say instead that the filters by property aren't applied, as no chip shows
  them then (amended 2026-12-23 in review).
- **The Class list with a property filter set.** The Class counts apply every filter but Class, so with Invoice ticked
  and a filter on an Invoice-only property, the other Classes drop out of the list: they would leave no documents. That
  is the counts being right, and is left so. Two Classes' properties are reached by ticking both first.
- **The router** keeps `p.` keys on the search route, as it does on a folder's; today it strips them there.
- **Unticking a Class** leaves its properties' filters in the address unsent and unseen, and the next change to the
  filters drops them (piece one §6.2's rule for an unoffered filter). Ticking it again before that brings them back.
  A change of Class isn't that next change: every `p.` key is kept through changes of Class, so ticking the Class again
  brings its filter back, and any other change to the filters drops the unoffered ones. A kept filter can therefore come
  back later, after other Classes were ticked and unticked, as the user manual says (amended 2026-12-23 while building).
- **Everything else is piece one's**: the address parameters, the chips, the Filters button's count, Clear All, the
  ten-filter note, typed fields applying at a pause or Enter.
- **The Partial note** the panel shows today for counts over the best-ranked hits covers the property counts with no new
  words.

## 7. The Server

- **`PropertyScope`** gains the §4 lookup: the columns offered for a set of Classes, each with the Classes it is limited
  to. It reads `hd_property_classes` once.
- **`FolderListing`** already applies property filters to a query over a list of ids, which is how a search's hits are
  filtered. It gains the counts over a list of ids (`propertyCounts` takes a folder today), sharing the folder form's
  query.
- **`SearchResource` and `DocumentSearch`** resolve the offered columns from the `class` filter, parse the `p.`
  parameters with the parser the folder's route uses, and pass the filters and the property facets along with the
  built-in ones.
- **A new resource** answers §5.1.
- No table changes, no migration, no upstream file edited.

## 8. Approaches Considered

Which properties a search offers:

1. **By ticked Class** (chosen). One rule in a folder and in a search: a Class decides the properties. The list stays
   short and every offered filter can match. It costs a tick to reach a Class's own properties.
2. **Every property of any Class among the results.** Nothing to tick, but the list can be long, choosing one silently
   drops other Classes' results, and as counts cover only the best-ranked hits the offered list could change from page
   to page.
3. **Every property in the profile.** Simplest, and offers filters that can match nothing.

How the app learns the offered properties: a small route of its own (chosen), so the app can check an address before
the first search, as it does with a folder's answer; against carrying them in each search answer, which the request
would need before it is sent.

## 9. Tests

- **Core:** the §4 lookup (no Class, one, several, a Class that's gone, a hidden attribute, an old-style name) and
  `limited`; counts over a list of ids, summed across chunks of ids, with hidden values under None; §4.1 in the Class
  filter and counts, in a folder and over ids, with the Default Class set and with the setting missing.
- **API:** the new route; each parameter form on the search; a filter for an unticked Class's property ignored; the
  refusals; the other scopes' refusal; property counts with `partial`; the contract tests.
- **Web:** the panel in Search with no Class, one and two ticked; the line; the Class names beside a limited property;
  the wait when the address holds a `p.` key; an unticked Class's filter left unsent and dropped at the next change.
- **Browser:** search, tick a Class, filter by its List property, see the results narrow and the chip, reload and see
  it kept.

## 10. Docs

- User manual, Searching: the Properties in Search's Filters, replacing the sentence that search results don't offer
  them.
- Admin manual, Properties: that a Class's properties filter search results once the Class is ticked.
- Developer Guide: the API page (the route, the search's parameters and counts), The Web App, Tests.
- `openapi.yaml`; `healdan-core/CLAUDE.md`, `healdan-api/CLAUDE.md`.
- Piece one's spec gets a pointer here.

## 11. Left to the Builder

- The lookup's name and shape in `PropertyScope`, and how the ids form of the counts shares the folder form's code.
- Where the new route's resource class lives, and the hook that asks it.
- The exact look of the Class names beside a limited property's label.
