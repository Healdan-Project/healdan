# Property Filters in Search Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Search's Filters panel offers custom properties by ticked Class, and the results narrow by them.

**Architecture:** A search's hits already pass through `FolderListing`'s query over a list of ids, which applies property filters. The search route resolves the offered properties from its `class` filter through a new `PropertyScope` lookup, parses piece one's `p.` parameters with the folder route's parser, and counts options over the hits. A small route tells the app which properties a set of Classes offers. The User app reuses piece one's rows, address handling and chips in the Search view.

**Tech Stack:** Java 25, Spring JDBC, PostgreSQL 18, JAX-RS (CXF), React with TanStack Router and Query, Vitest, Playwright, Hugo.

**Spec:** `docs/superpowers/specs/2026-12-23-property-search-filters-design.md` (cited by section). It builds on `docs/superpowers/specs/2026-12-22-property-filters-design.md` ("piece one"), which is merged.

## Global Constraints

- `PropertyScope` stays the only code that decides whether a property applies to a Class and the only reader of `hd_property_classes`.
- Piece one's code is reused, not copied: `Filters.properties`, `FolderListing`'s filter joins and counts, `PropertyFilterRows`, `useFilters`, `propertyFilters.ts`, the chips.
- Piece one's rules hold unchanged on the search: the parameter forms, the refusals (`400 bad-request` naming the parameter), an unoffered property ignored, the limit of ten counting offered properties only, a hidden value never matching or counted.
- The search's `sort` takes no `p.` id. The folders, matters and clients scopes refuse `p.` parameters and property facets, as they refuse every filter.
- No table changes, no migration, no edit to any upstream (`logicaldoc-*`) file.
- SQL given to CE's helpers never uses `::`. Every statement is PostgreSQL's.
- Shared UI goes in `@healdan/ui` or `@healdan/shell`, never a per-app copy.
- Every new source file opens with the SPDX lines, with the year 2026.
- Tests, docs and the browser spec use invented data only.
- Docs change in the same PR: the pages in spec §10. Title Case for labels and headings; British spelling.
- Commit messages end with the `Co-Authored-By` line the session gives.

## Review Focus

1. A document with no Class stored: ticking the Default Class keeps it, counts it, and offers and matches the Default Class's limited properties, in a folder and in a search; with no Default Class set, nothing changes. (Task 1.)
2. More hits than one chunk of ids (`FolderListing.MAX_IDS`): property counts add up across chunks, None and a Person's user included. (Task 2.)
3. A filter left in the address after its Class is unticked, and a stale `p.gone=x`: the search answers 200, and ten valid filters beside it still do. (Task 3.)
4. A sorted search (`sort=title`) with a property filter narrows as an unsorted one does. (Task 3.)
5. Ticking a Class while a typed filter is pending, and the columns request failing with a `p.` key in the address: no filter is dropped or sent wrongly, and the search still shows results. (Task 4.)

---

### Task 1: Core: A Document with No Class Is of the Default Class

**Files:**
- Modify: `healdan-core/src/main/java/com/logicaldoc/healdan/listing/FolderListing.java` (`filter`'s Class condition; `count`'s Class branch)
- Test: `healdan-core/src/test/java/com/logicaldoc/healdan/listing/FolderListingTest.java` (or a new `ClassFilterBlankTest` beside it)

**Interfaces:**
- Consumes: `PropertyScope.isBlank(String sql)`, `PropertyScope.BLANK`, `BLANK_PARAM`; however `PropertyScope` reads the Default Class today (`classOf`).
- Produces: no new signature. Behaviour (spec §4.1): with a Default Class set, the Class filter keeps a document whose stored Class is missing or blank when the Default Class is among the ticked Classes, and the Class counts add such documents to the Default Class's count.

- [ ] **Step 1: Write the failing tests:** `testABlankClassIsFilteredAsTheDefaultClass` (ticking the Default Class keeps a blank and a missing one; ticking another Class doesn't), `testABlankClassIsCountedAsTheDefaultClass` (one count for the Default Class, the stored and the blank together), `testWithNoDefaultClassABlankClassIsSkipped` (both as before this change), each for a folder's page and for a list of ids.
- [ ] **Step 2: Run** `mvn -pl healdan-core test -Dtest='FolderListingTest,ClassFilterBlankTest'`. Expected: the new tests fail.
- [ ] **Step 3: Implement.** The Class condition becomes "the stored word is ticked, or it is blank and the Default Class is ticked"; the Class count's blank group is added to the Default Class's.
- [ ] **Step 4: Run** `mvn -pl healdan-core test -Dtest='FolderListingTest,ClassFilterBlankTest,PropertyFilterTest,PropertyCountsTest'`. Expected: all pass.
- [ ] **Step 5: Commit** "A document with no Class stored filters and counts as the Default Class".

---

### Task 2: Core: The Properties a Set of Classes Offers, and Counts over Ids

**Files:**
- Modify: `healdan-core/src/main/java/com/logicaldoc/healdan/profile/PropertyScope.java`, `healdan-core/src/main/java/com/logicaldoc/healdan/listing/FolderListing.java`
- Create: `healdan-core/src/main/java/com/logicaldoc/healdan/profile/OfferedColumns.java`
- Test: `PropertyScopeTest`, `PropertyCountsTest`

**Interfaces:**
- Consumes: `PropertyScope.all()`, `columnsForEach`'s column-making code; `FolderListing.propertyCounts(Folder, User, ListingQuery, List<PropertyColumn>)` and the ids forms of `facets` (`FolderListing.facets(List<Long>, FolderReads, ListingQuery, Set<String>)`).
- Produces:
  - `public record OfferedColumns(List<Offered> columns, boolean limited)` with `public record Offered(PropertyColumn column, List<String> classes)` (`classes` null when the property applies to every Class; otherwise its Classes, in stored order).
  - `PropertyScope.offeredFor(Collection<String> classes)` returning `OfferedColumns` by spec §4: the properties that apply to every Class, and those limited to Classes with at least one of `classes` among them, in the profile's order; `limited` true when any column-able property is limited to Classes, whatever `classes` holds. One read of `hd_property_classes`.
  - `FolderListing.propertyCounts(List<Long> docIds, FolderReads reads, ListingQuery query, List<PropertyColumn> properties)` returning `Map<String, PropertyCounts>`: as the folder form, over the readable documents among `docIds`, any number of ids, summed across chunks of `MAX_IDS` (`options`, `none` and `users`).

- [ ] **Step 1: Write the failing tests.** `PropertyScopeTest`: `testNoClassOffersTheUnlimited`, `testAClassAddsItsOwn`, `testTwoClassesOfferBoth` (a property limited to both appears once), `testAClassThatIsGoneOffersNothingOfItsOwn`, `testAHiddenAttributeAndAnOldStyleNameAreNotOffered`, `testLimitedSaysWhetherAnyPropertyIsLimited` (true with no Class given; false when none is limited). `PropertyCountsTest`: `testCountsOverIds`, `testCountsOverIdsLeaveOutUnreadableDocuments`, `testCountsOverMoreIdsThanOneChunk` (lower `MAX_IDS` for the test if the class has a seam for it, else make `MAX_IDS + 1` documents with batch inserts), `testHiddenValuesCountUnderNoneOverIds`.
- [ ] **Step 2: Run** `mvn -pl healdan-core test -Dtest='PropertyScopeTest,PropertyCountsTest'`. Expected: compilation fails.
- [ ] **Step 3: Implement**, sharing the folder form's count query.
- [ ] **Step 4: Run** the same command, then `mvn -pl healdan-core -DskipTests install`. Expected: all pass; installed.
- [ ] **Step 5: Commit** "The properties a set of Classes offers, and a property's counts over a list of documents".

---

### Task 3: API: The Columns Route and the Search's Filters

**Files:**
- Create: `healdan-api/src/main/java/com/logicaldoc/healdan/api/PropertyColumnsResource.java`, `model/PropertyColumnsView.java`
- Modify: `healdan-api/.../api/SearchResource.java`, `DocumentSearch.java`, `HitChecks.java` or `search/HitFacets` callers as needed, `Filters.java`, `ApiViews.java`, `model/PropertyColumnView.java`, `openapi.yaml`, `openapi-admin.yaml` (the shared `PropertyColumn` schema)
- Test: `SearchResourceTest` (or a new `SearchPropertyFiltersTest`), a new `PropertyColumnsResourceTest`, `ContractTest`, `OpenApiFileTest`, `ListColumnContractTest`, `RouteCoverageTest`
- Docs: `site/content/developer/api.md`, `healdan-api/CLAUDE.md`

**Interfaces:**
- Consumes: Task 2's `offeredFor` and ids `propertyCounts`; piece one's `Filters.properties(MultivaluedMap<String, String>, List<PropertyColumn>)` and `PropertyFacetView`.
- Produces (JSON, exact):
  - `GET /v1/properties/columns?class=A&class=B` → `{ "columns": [ { "id", "label", "type", "list", "classes"? } ], "limited": true|false }`. `classes` is left out when the property applies to every Class. Any signed-in caller. A blank `class` value is `400`.
  - `PropertyColumn` gains optional `classes` (array of strings) in both OpenAPI files; a folder's answer and the admin API leave it out.
  - `GET /v1/search` in the `documents`, `emails` and `all` scopes takes piece one's `p.` parameters and property ids in `facets`, answered under `facets.properties`; the offered properties are `offeredFor(the request's class values)`.

- [ ] **Step 1: Write the failing tests:**
  - the route: no Class, one, two, `limited` both ways, `classes` present only on a limited property, signed out is `401`, a blank `class` is `400`;
  - the search: each parameter form narrows `documents` and the hits; with `class=Invoice` an Invoice-only property filters, and without `class` the same parameter is ignored (200, unfiltered); `p.gone=x` ignored alone and beside ten valid filters; each of piece one's refusals answers 400 on the search (one case per kind is enough, as the parser is shared); eleven offered properties is 400;
  - `sort=title` with a property filter narrows as the unsorted search does;
  - `scope=folders` (and `matters`, `clients`) with a `p.` parameter or `facets=p.supplier` is 400;
  - `facets=class,p.supplier` answers both; `p.supplier`'s counts ignore its own ticks; with more hits than the facet window `partial` is true and `properties` is still there; a Text id and an unoffered id in `facets` are ignored;
  - `sort=p.supplier` on the search is still 400.
- [ ] **Step 2: Run** `mvn -pl healdan-api test -Dtest='SearchResourceTest,SearchPropertyFiltersTest,PropertyColumnsResourceTest,ContractTest,OpenApiFileTest,ListColumnContractTest,RouteCoverageTest'`. Expected: the new tests fail.
- [ ] **Step 3: Implement.** The search reads the request's query through `@Context UriInfo`, as the folder's route does.
- [ ] **Step 4: Run** the same command. Expected: all pass.
- [ ] **Step 5: Write the API page's sections** (the route; the search's parameters, what is ignored, the counts and `partial`), and `healdan-api/CLAUDE.md`. Run `hugo --source site --gc --minify --panicOnWarning` and `python3 .github/scripts/check-site-sources.py site`. Expected: clean.
- [ ] **Step 6: Commit** "The API filters search results by properties and says which a set of Classes offers".

---

### Task 4: User App: Properties in Search's Filters

**Files:**
- Create: `healdan-web/web/apps/user/src/filters/usePropertyColumns.ts` (+ test)
- Modify: `apps/user/src/router.tsx` (the search route keeps `p.` keys), `apps/user/src/views/SearchView.tsx`, `apps/user/src/search/useSearchResults.ts` and the search's counts hook, `apps/user/src/filters/FiltersPanel.tsx`, `PropertyFilterRows.tsx`, `apps/user/src/queries.ts`, the string table, `apps/user/CLAUDE.md` (+ tests)
- Run first: `npm run generate`

**Interfaces:**
- Consumes: Task 3's route and schemas; piece one's `useFilters(columns?)` (`waiting`, `clears`), `useOpenRows`, `PropertyFilterRows`, `offeredFilters`, `propertyParams`.
- Produces:
  - `usePropertyColumns(classes: string[])` returning `{ offered: PropertyColumn[] | undefined; shown: PropertyColumn[]; limited: boolean; failed: boolean }`: `offered` is the answer for exactly these Classes (undefined while it is asked for), `shown` that or the last answer while a new one is asked for, `failed` when it couldn't be had. Each answer is kept for the session, keyed by the sorted Classes.
  - `PropertyFilterRows` takes optional `note?: string` (a line under the rows) and shows a limited column's `classes` beside its label when `showClasses` is true.
  - Strings: `filters.properties.tickAClass` "Tick a Class to filter by its properties."; the unavailable line reuses `filters.unavailable`.

- [ ] **Step 1: Write the failing tests:**
  - `usePropertyColumns`: asks with the address's Classes in a stable order; keeps the last answer in `shown` while the next is asked for, with `offered` undefined; `failed` on an error;
  - `SearchView`: with no Class ticked the rows are the unlimited properties and the line shows when `limited`; no line when not `limited`; no Properties heading when there is neither row nor line; ticking a Class adds its rows; with two ticked a limited row names its Classes;
  - with `?q=paper&class=Invoice&p.supplier=A` the search request waits for the columns and then carries `p.supplier=A`; with `?q=paper&p.supplier=A` (Class not ticked) it carries none and shows no chip; with no `p.` key the search is asked at once;
  - ticking a Class while a typed filter is pending: nothing is dropped, and the typed value is sent once the new columns arrive;
  - the columns request failing with a `p.` key in the address: the search runs without property filters, the panel shows the unavailable line, the address keeps the key;
  - unticking a Class leaves its filter unsent, and the next change drops it from the address;
  - the search route keeps `p.` keys and repeated values; the folders scope shows no Properties.
- [ ] **Step 2: Run** `npx vitest run apps/user`. Expected: the new tests fail.
- [ ] **Step 3: Implement.** `useFilters` gets `offered` (undefined while asked for, or `[]` when it failed), the panel gets `shown`.
- [ ] **Step 4: Run** `npx vitest run && npm run typecheck && npm run lint`. Expected: the whole web suite is clean.
- [ ] **Step 5: Commit** "The User app: a ticked Class's properties in Search's Filters".

---

### Task 5: The Browser Spec and the Docs

**Files:**
- Modify: `healdan-web/web/e2e/admin-property-classes.spec.ts` (a new test beside the folder-filter one, reusing its set-up)
- Modify: `site/content/user/finding-documents/searching/index.md`, `site/content/admin/settings/properties.md`, `site/content/developer/the-web-app.md`, `site/content/developer/tests.md`, `healdan-core/CLAUDE.md`, `docs/superpowers/specs/2026-12-22-property-filters-design.md` (a pointer to this spec)

- [ ] **Step 1: Write the browser test** "a search offers a ticked Class's properties, filters by one and keeps the filter across a reload": search for a word the test's documents share, see no Class-only property and the Tick a Class line, tick the Class, open the List property's row, tick an option, see the results narrow and the chip; reload and see them kept.
- [ ] **Step 2: Write the docs** in spec §10: the Searching page's section now says search offers properties by ticked Class (replacing the sentence that it doesn't), and what a blank Class counts as (§4.1) where the Class filter is described.
- [ ] **Step 3: Run** `npm run lint && npm run typecheck` in `healdan-web/web`, `python3 -m unittest discover -s .github/scripts/tests`, `hugo --source site --gc --minify --panicOnWarning`, `python3 .github/scripts/check-site-sources.py site`, `python3 .github/scripts/check-site-links.py site/public`. Expected: clean.
- [ ] **Step 4: Run** `docker/smoke-test.sh`. Expected: ALL PASSED, the new test in Chromium and WebKit.
- [ ] **Step 5: Commit** "Property filters in search: the browser spec and the docs".
