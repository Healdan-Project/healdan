# Property Filters Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A folder's Filters panel offers its Class's custom properties, and the list narrows by them.

**Architecture:** Each filter is one more join on `ld_document_ext` in `FolderListing`, with the Class rule on the join through `PropertyScope.condition`, as the property sort has it. The children route reads parameters named by column id (`p.<name>`, `.none`, `.min`, `.max`, `.from`, `.to`) and answers counts for the tick-list kinds. The User app keeps the filters in the address and draws one opening row per property.

**Tech Stack:** Java 25, Spring JDBC, PostgreSQL 18, JAX-RS (CXF), React with TanStack Router and Query, Vitest, Playwright, Hugo.

**Spec:** `docs/superpowers/specs/2026-12-22-property-filters-design.md` (cited by section). It builds on `docs/superpowers/specs/2026-12-21-properties-by-class-design.md`.

## Global Constraints

- `PropertyScope` stays the only code that decides whether a property applies to a Class. A filter asks it in SQL through `condition`; nothing re-derives the rule.
- A value is read from the column of the type the **profile** gives the property (`PropertyColumn.type()`), never the row's `ld_type`.
- No table changes, no migration, no edit to any upstream (`logicaldoc-*`) file.
- SQL given to CE's helpers never uses `::`; write `cast(x as text)`. Every statement is PostgreSQL's.
- Only `GET /v1/folders/{id}/children` reads the filters. A search folder's rows ignore every `p.` parameter.
- A `p.` parameter for a property the folder doesn't offer is ignored, never refused (spec §5.3). The limit of 10 counts offered properties only.
- Shared UI goes in `@healdan/ui` or `@healdan/shell`, never a per-app copy.
- Every new source file opens with the SPDX lines, with the year 2026.
- Tests, docs and the browser spec use invented data only.
- Docs change in the same PR: the pages in spec §10.
- Title Case for labels and headings in the apps and docs; British spelling.
- Commit messages end with the `Co-Authored-By` line the session gives.

## Review Focus

1. Two filters on properties limited to **different** Classes, and a filter plus a sort on such properties: each keeps its own Class list. (Task 1 tests it.)
2. A stale bookmark: `p.gone=x` for a property the folder no longer offers, alone and beside ten valid filters, answers 200. (Task 3.)
3. Text holding `%`, `_` or `\` matches those characters only. (Task 1.)
4. A row whose stored `ld_type` differs from the profile's type (LogicalDOC leaves a cleared value a yes-or-no) still matches by the profile's column. (Task 1.)
5. A pasted address with a value the API would refuse (`p.amount.min=abc`) or two ticks of one List (`p.supplier=A&p.supplier=B`) reloads to a working list with both ticks kept and the bad value unsent. (Tasks 4 and 5.)

---

### Task 1: Core: Filter a Folder's Documents by Properties

**Files:**
- Create: `healdan-core/src/main/java/com/logicaldoc/healdan/listing/PropertyFilter.java`
- Modify: `healdan-core/src/main/java/com/logicaldoc/healdan/profile/PropertyScope.java` (`condition`)
- Modify: `healdan-core/src/main/java/com/logicaldoc/healdan/listing/ListingQuery.java`
- Modify: `healdan-core/src/main/java/com/logicaldoc/healdan/listing/FolderListing.java` (`filter`, `propertyKey`)
- Test: `healdan-core/src/test/java/com/logicaldoc/healdan/listing/PropertyFilterTest.java` (new, extends `AbstractRulesTestCase`, as `DocumentPropertyValuesTest` does), `PropertyScopeTest`

**Interfaces:**
- Consumes: `PropertyColumn(String id, String name, String label, Attribute.Type type, boolean list)`; `PropertyScope.classesOf(String name)` (null for every Class).
- Produces:
  - `PropertyScope.condition(List<String> classes, String docClass, MapSqlParameterSource params, String name)`: as today, binding the Classes under `name` (a caller-unique parameter name). The three-argument form goes; the sort passes `"sortclasses"`.
  - `public record PropertyFilter(PropertyColumn property, Set<String> values, boolean none, String text, BigDecimal min, BigDecimal max, LocalDate from, LocalDate to)` with `static PropertyFilter values(PropertyColumn, Set<String>, boolean none)`, `text(PropertyColumn, String)`, `numbers(PropertyColumn, BigDecimal min, BigDecimal max)`, `days(PropertyColumn, LocalDate from, LocalDate to)`, and constants `YES = "yes"`, `NO = "no"`. The compact constructor refuses (`IllegalArgumentException`) a form the property's kind doesn't take, and a filter that holds nothing.
  - `ListingQuery` gains the component `List<PropertyFilter> properties` (never null), `withProperties(List<PropertyFilter>)`, `withoutProperty(String id)`; `filtered()` is true when it isn't empty.

- [ ] **Step 1: Write the failing tests** in `PropertyFilterTest`. One folder of Class `Invoice` with documents made by the helpers `DocumentPropertyValuesTest` has (`property(label, kind, classes)`, `value(...)`, `person(...)`); assert the page's document ids for each:
  - `testAListKeepsAnyTickedOption`, `testAPersonKeepsAnyTickedUsername`, `testAYesOrNoKeepsItsAnswer`
  - `testNoneKeepsDocumentsWithNoValue`, `testNoneGoesWithTicks` (None or a ticked option)
  - `testTextIsContainedIgnoringCase`, `testTextTakesPatternCharactersAsThemselves` (values `50% off`, `50 off`, `a_b`, `axb`; filters `50%`, `a_b`)
  - `testANumberRange` (both ends included; one end alone; a profile-`INTEGER` property)
  - `testADayRange` (both ends included, as UTC days)
  - `testAHiddenValueNeverMatches` (property limited to `Invoice`; a document of Class `Letter` holding a value isn't kept, and is kept by None)
  - `testTwoLimitedPropertiesKeepTheirOwnClasses` (one limited to `Invoice`, one to `Letter`; filter by both, then by one with a sort by the other)
  - `testAValueIsReadByItsPropertysType` (row's `ld_type` set to `BOOLEAN` by `jdbc.update`, as `DocumentPropertyValuesTest` does)
  - `testFiltersAllHaveToHold` (a property filter with `withAuthors`)
  - In `PropertyScopeTest`: `testTheConditionAgreesWithCovers` passes a name; add `testTwoConditionsBindTheirOwnClasses`.

- [ ] **Step 2: Run them to see them fail**

Run: `mvn -pl healdan-core test -Dtest='PropertyFilterTest,PropertyScopeTest'`
Expected: compilation fails (`PropertyFilter` doesn't exist).

- [ ] **Step 3: Implement.** In `FolderListing.filter`, for the i-th filter join alias `pf<i>` on the property's name, with `condition(classes, docClass, params, "pf<i>classes")` when `classesOf` isn't null. Then by form:
  - values: `ld_stringvalue in (…)` for a List and a Person (the username kept with the value); `ld_intvalue in (…)` for a Yes or No (`yes` is 1). None is "no joined row, or the kind's column is null (or blank, for text)", joined to the values by `or`.
  - text: `lower(ld_stringvalue) like :p escape '\'`, the text lower-cased with `\`, `%` and `_` escaped and wrapped in `%`.
  - numbers: on `ld_doublevalue`, or `ld_intvalue` for a profile `INTEGER`.
  - days: `ld_datevalue >= from` at UTC midnight and `< to + 1 day`.

- [ ] **Step 4: Run the tests to see them pass**, with the classes that use what changed.

Run: `mvn -pl healdan-core test -Dtest='PropertyFilterTest,PropertyScopeTest,FolderListingTest,DocumentPropertyValuesTest'`
Expected: all pass.

- [ ] **Step 5: Commit** "Filter a folder's documents by their properties".

---

### Task 2: Core: Count a Property's Options

**Files:**
- Create: `healdan-core/src/main/java/com/logicaldoc/healdan/listing/PropertyCounts.java`
- Modify: `healdan-core/src/main/java/com/logicaldoc/healdan/listing/FolderListing.java`
- Test: `healdan-core/src/test/java/com/logicaldoc/healdan/listing/PropertyCountsTest.java` (new)

**Interfaces:**
- Consumes: Task 1's `ListingQuery.withoutProperty`, the filter join.
- Produces:
  - `public record PropertyCounts(Map<String, Long> options, long none, Map<String, Long> users)`: `options` by value (a List's word, a username, `yes`/`no`), in no order; `users` the user id for a Person's username where there is one, as `Facets.authorUsers` is.
  - `FolderListing.propertyCounts(Folder folder, User user, ListingQuery query, List<PropertyColumn> properties)` returning `Map<String, PropertyCounts>` by column id, in the given order. A property of a kind with no tick list (`STRING` not a list, `DOUBLE`, `INTEGER`, `DATE`) throws `IllegalArgumentException`.

- [ ] **Step 1: Write the failing tests:** `testAListsOptionsAreCounted`, `testNoneCountsDocumentsWithNoValueAndHiddenOnes`, `testAPropertysOwnFilterIsLeftOut` (its counts ignore its own ticks but apply another property's and `withAuthors`), `testAPersonCarriesTheUser`, `testAYesOrNoCountsYesAndNo`, `testOnlyReadableDocumentsCount` (as `FolderListingTest` grants rights), `testATextPropertyIsRefused`.
- [ ] **Step 2: Run** `mvn -pl healdan-core test -Dtest=PropertyCountsTest`. Expected: compilation fails.
- [ ] **Step 3: Implement.** One grouped query per property on the list's scope with `query.withoutProperty(id)`, the property joined as Task 1 joins it; a null or blank group is `none`.
- [ ] **Step 4: Run** the same command. Expected: all pass.
- [ ] **Step 5: Commit** "Count a property's options in a folder's list".

---

### Task 3: API: The Parameters, the Counts and the List Flag

**Files:**
- Modify: `healdan-api/src/main/java/com/logicaldoc/healdan/api/Filters.java`, `FolderResource.java`, `ApiViews.java`, `model/PropertyColumnView.java`, `model/FacetsView.java` (and the admin view that answers `PropertyColumn`)
- Create: `healdan-api/src/main/java/com/logicaldoc/healdan/api/model/PropertyFacetView.java`
- Modify: `healdan-api/src/main/resources/healdan/api/openapi.yaml`, `openapi-admin.yaml`
- Test: `healdan-api/src/test/java/com/logicaldoc/healdan/api/FolderResourceTest.java` (or a new `FolderPropertyFiltersTest` beside it), `ContractTest`, `ListColumnContractTest`, `OpenApiFileTest`
- Docs: `site/content/developer/api.md`

**Interfaces:**
- Consumes: Task 1's `PropertyFilter` factories and `withProperties`; Task 2's `propertyCounts`; the folder's offered columns (what `FolderView.propertyColumns` is made from).
- Produces (JSON, exact):
  - `PropertyColumn` gains `list` (boolean, required) in both OpenAPI files.
  - `Facets` gains `properties`: an object keyed by column id, each `{ "options": [{ "value", "displayName"?, "count" }], "none"? }`; `options` most first then by value; `displayName` on a Person's only; `none` left out at 0.
  - Parameters as spec §5.1; refusals as §5.2 (`400 bad-request`, the problem naming the parameter); ignores as §5.3.
  - `Filters.properties(MultivaluedMap<String, String> query, List<PropertyColumn> offered)` returning the filters and the property facets asked for; `children` gets the request's query from `@Context UriInfo`.

- [ ] **Step 1: Write the failing tests**, one per row:
  - each parameter form in §5.1 narrows `documents` and the rows;
  - each refusal in §5.2 answers 400 naming the parameter (`p.amount.min=abc`, `p.due.from=2026-13-01`, `p.paid=maybe`, `p.supplier.none=1`, `p.amount.max` below `.min`, `p.supplier.min=1`, `p.ref.none=true`, `p.ref` twice, `p.ref` of 201 characters, eleven offered properties);
  - `p.gone=x` answers 200 unfiltered; ten valid filters plus `p.gone=x` answers 200; a search folder's rows ignore `p.supplier=A`;
  - a List value that is no option answers 200 with no documents;
  - `facets=type,p.supplier` answers both; its `p.supplier` counts ignore `p.supplier`'s own ticks; `facets=p.ref` (a Text) and `facets=p.gone` are ignored; `facets=nosuch` is still 400;
  - `GET /v1/folders/{id}` answers `list: true` for a List and `false` for a Text;
  - a filtered list answers no subfolder rows (the existing rule, now for a property filter).
- [ ] **Step 2: Run** `mvn -pl healdan-core -DskipTests install && mvn -pl healdan-api test -Dtest='FolderResourceTest,FolderPropertyFiltersTest,ContractTest,ListColumnContractTest,OpenApiFileTest'`. Expected: the new tests fail.
- [ ] **Step 3: Implement.** `facets` splits off well-formed `p.` ids before `Facets.check`. In `openapi.yaml` the children route's description states the parameter pattern and §5.1's table in words, since the names can't be listed; add the schemas above.
- [ ] **Step 4: Run** the same test command. Expected: all pass.
- [ ] **Step 5: Write the API page's section** (parameters, refusals, what is ignored, the counts, `list`), then run `hugo --source site --gc --minify --panicOnWarning` and `python3 .github/scripts/check-site-sources.py site`. Expected: clean.
- [ ] **Step 6: Commit** "The API filters a folder's list by properties and counts their options".

---

### Task 4: Web: The Shared Pieces

**Files:**
- Modify: `healdan-web/web/packages/shell/src/search.ts` (+ its test), both apps' routers where they call `parseSearch`
- Create in `healdan-web/web/packages/ui/src/components/`: `FilterRow.tsx` (+ `.module.css`, test), `NumberRange.tsx` (+ test); export both from the package's index
- Run: `npm run generate` (types from Task 3's OpenAPI)

**Interfaces:**
- Consumes: Task 3's schemas through `@healdan/api`.
- Produces:
  - `parseSearch(search: string, repeated?: readonly string[], repeatedPattern?: RegExp)`: a key matching `repeatedPattern` comes as a list, as the names in `repeated` do. The User app passes `/^p\.[a-z0-9]+$/`.
  - `<FilterRow label={string} summary={string | undefined} open={boolean} onOpenChange={(open: boolean) => void}>{children}</FilterRow>`: a button row (the label, the summary in the accent colour when set, a chevron) with `aria-expanded`, and its children below when open.
  - `<NumberRange label={string} minLabel={string} maxLabel={string} min={string} max={string} error={string | undefined} onChange={(range: { min: string; max: string }) => void} />`: two decimal text inputs.

- [ ] **Step 1: Write the failing tests:** `parseSearch('?p.supplier=A&p.supplier=B&p.amount.min=5', [], pattern)` gives `{ 'p.supplier': ['A', 'B'], 'p.amount.min': '5' }`; `FilterRow` toggles `aria-expanded`, shows the summary when closed and set, and renders children only when open; `NumberRange` reports each edit and shows its error.
- [ ] **Step 2: Run** `npx vitest run packages/shell packages/ui`. Expected: the new tests fail.
- [ ] **Step 3: Implement**, following `CheckGroup`'s and `DatePicker`'s styling and string conventions.
- [ ] **Step 4: Run** `npx vitest run packages/shell packages/ui && npm run typecheck && npm run lint`. Expected: clean.
- [ ] **Step 5: Commit** "Shared UI: an opening filter row, a number range, repeated address keys by pattern".

---

### Task 5: User App: Property Filters in the Address and the Requests

**Files:**
- Create: `healdan-web/web/apps/user/src/filters/propertyFilters.ts` (+ test)
- Modify: `apps/user/src/filters/useFilters.ts`, `useFacets.ts`, `apps/user/src/router.tsx`, `apps/user/src/views/FolderView.tsx`, `apps/user/src/queries.ts` (+ their tests)

**Interfaces:**
- Consumes: Task 4's `parseSearch`; `components['schemas']['PropertyColumn']` with `list`.
- Produces (in `propertyFilters.ts`):
  - `type PropertyFilterValue = { values?: string[]; none?: boolean; text?: string; min?: string; max?: string; from?: string; to?: string }`
  - `type PropertyKindOfFilter = 'ticks' | 'text' | 'number' | 'date'` and `filterKind(column: PropertyColumn): PropertyKindOfFilter` (`string` with `list`, `user` and `boolean` are `ticks`; `integer` and `decimal` are `number`).
  - `readPropertyFilters(search: Record<string, unknown>): Record<string, PropertyFilterValue>` (every well-formed `p.` key, kinds unknown).
  - `offeredFilters(raw: Record<string, PropertyFilterValue>, columns: PropertyColumn[]): Record<string, PropertyFilterValue>`: only offered ids, only the forms the kind takes, only values the API accepts (spec §5.2), at most 10.
  - `propertyParams(filters: Record<string, PropertyFilterValue>): Record<string, string | string[]>` (the API's parameters).
  - `Filters` gains `properties: Record<string, PropertyFilterValue>`; `change` takes a patch of it; `remove` takes a column id; `clear` drops them; `activeCount(filters, columns)` counts each offered property once.
  - `useFacets` takes `openProperties: string[]` and adds their ids to `facets`.

- [ ] **Step 1: Write the failing tests:**
  - `propertyFilters.test.ts`: round trip of each form; `offeredFilters` drops an unoffered id, `min: 'abc'`, a reversed range, `.none` on a text, text over 200 characters, an eleventh property;
  - `FolderView.test.tsx`: with `?p.supplier=A&p.supplier=B` the children request waits for the folder's answer and then carries both values; with `?p.gone=x` it carries none; with no `p.` key it is asked at once, as today; the "3 of 7" request waits likewise;
  - the router keeps `p.` keys and a `p.` sort together.
- [ ] **Step 2: Run** `npx vitest run apps/user/src/filters apps/user/src/views/FolderView.test.tsx`. Expected: the new tests fail.
- [ ] **Step 3: Implement.** The gate: the list, counts and unfiltered-count queries are `enabled` once the folder has answered whenever the address holds a `p.` key (spec §6.2).
- [ ] **Step 4: Run** `npx vitest run apps/user && npm run typecheck && npm run lint`. Expected: clean.
- [ ] **Step 5: Commit** "The User app: property filters in the address and the list's requests".

---

### Task 6: User App: The Panel, the Chips and the Words

**Files:**
- Modify: `apps/user/src/filters/FiltersPanel.tsx`, `FilterChips.tsx`, `FiltersButton.tsx`, the User app's string table, `apps/user/src/views/FolderView.tsx` (+ tests)
- Create: `apps/user/src/filters/PropertyFilterRows.tsx` (+ test)

**Interfaces:**
- Consumes: Task 4's `FilterRow`, `NumberRange`; Task 5's types, `filterKind`, `useFacets`' `openProperties`; `CheckGroup`, `DatePicker`.
- Produces: `<PropertyFilterRows columns filters facets onChange onOpenChange />` inside `FiltersPanel` for `context === 'folder'` with columns; `summaryOf(column, value, names): string | undefined`, used by a closed row and by the chip.

- [ ] **Step 1: Write the failing tests:**
  - a Properties heading and one row per column, in order, only in a folder with columns;
  - a row with a filter starts open; a closed one shows `summaryOf`: `Northgate Paper +2`, the typed text, `At least 500`, `At most 2,000`, `500 to 2,000`, `From 1 Mar 2026`, `None`;
  - ticks show counts, None with its count, and a ticked value the counts don't offer;
  - text and numbers call `onChange` after the pause and at Enter, not at each key (fake timers, the pause the app's other typed filters use);
  - an At Most below At Least shows the error and isn't sent;
  - a chip per property (`Supplier: Northgate Paper`), removed by its button; Clear All drops them; the Filters button counts each property once;
  - opening a tick row adds its id to the counts request; a text row adds none.
- [ ] **Step 2: Run** `npx vitest run apps/user/src/filters`. Expected: the new tests fail.
- [ ] **Step 3: Implement.** Strings (spec §6.3): `filters.properties` "Properties", `filters.none` "None", `filters.yes` "Yes", `filters.no` "No", `filters.atLeast` "At Least", `filters.atMost` "At Most", the Text placeholder "Contains", and the summary forms above.
- [ ] **Step 4: Run** `npx vitest run && npm run typecheck && npm run lint`. Expected: the whole web suite is clean.
- [ ] **Step 5: Commit** "The User app: a Class's properties in the Filters panel".

---

### Task 7: The Browser Spec and the Docs

**Files:**
- Modify: `healdan-web/web/e2e/admin-property-classes.spec.ts` (a new test beside the property-column one, reusing its set-up)
- Modify: `site/content/user/getting-started/getting-around/index.md`, `site/content/admin/settings/properties.md`, `site/content/developer/the-web-app.md`, `site/content/developer/how-healdan-extends-logicaldoc.md`, `healdan-core/CLAUDE.md`, `docs/superpowers/specs/2026-12-21-properties-by-class-design.md` (a pointer to this stage's spec)

- [ ] **Step 1: Write the browser test** "a Class's folder filters by a List property and by a text, keeps the filter across a reload, and leaves out a document of another Class": tick an option, see the rows and the chip; reload, see them kept; type in the Text row, see the list narrow; a document of the other Class holding the same value isn't listed.
- [ ] **Step 2: Write the docs** in spec §10, following `site/CLAUDE.md` and the Writing Docs page.
- [ ] **Step 3: Run** `npm run lint && npm run typecheck` in `healdan-web/web`, `python3 -m unittest discover -s .github/scripts/tests`, `hugo --source site --gc --minify --panicOnWarning`, `python3 .github/scripts/check-site-sources.py site`, `python3 .github/scripts/check-site-links.py site/public`. Expected: clean.
- [ ] **Step 4: Run** `docker/smoke-test.sh`. Expected: ALL PASSED, the new test in Chromium and WebKit.
- [ ] **Step 5: Commit** "Property filters: the browser spec and the docs".
