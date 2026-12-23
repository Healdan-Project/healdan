# Property Columns in Mixed Lists Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Search, Recent, Checked Out, a search folder's list and the page of one document offer every custom property as a column, show each row's values, and sort by them.

**Architecture:** `PropertyScope` lists every property that is a column for some Class; `GET /v1/properties/columns?all=true` answers it. The mixed lists' routes attach `DocumentPropertyValues.of(ids)` to their rows as a folder's does. A property sort over a list of ids reuses `FolderListing`'s property sort; Search and a search folder take it, and Recent and Checked Out sort in the browser in the same order.

**Tech Stack:** Java 25, Spring JDBC, PostgreSQL 18, JAX-RS (CXF), React, TypeScript, TanStack Router and Query, Vitest, Playwright, Hugo.

**Spec:** `docs/superpowers/specs/2026-12-24-property-columns-mixed-lists-design.md`

## Global Constraints

- No upstream (`logicaldoc-*`) file is edited, and no table changes: no Flyway script.
- A value never shows on a row of a Class its property doesn't apply to; values are read only through `DocumentPropertyValues.of`.
- `PropertyScope` stays the only code that decides whether a property applies to a Class and the only reader of `hd_property_classes`.
- One heading sorts the same way in every list: the browser's order is the server's (text without regard to case, numbers by amount, dates by their moment, No before Yes ascending, a person by the name shown, no value last in both directions).
- A `p.` sort is always sent; an id the list doesn't offer answers `200` in the list's usual order and shows no arrow.
- Search's filter rows and counts still go by the ticked Classes (`offeredFor`); only its columns and sort go by all properties.
- `openapi.yaml` and `openapi-admin.yaml` keep identical `PropertyColumn` schemas.
- Shared UI goes in `@healdan/ui` or `@healdan/shell`, never copied into an app.
- New Healdan source files open with the SPDX header (`SPDX-FileCopyrightText: 2026 The Healdan Project`, `SPDX-License-Identifier: LGPL-3.0-only`).
- Docs, tests and examples use invented data.
- Java sources are read as ISO-8859-1: non-ASCII characters in Java are written as `\u` escapes.

## Review Focus

1. A search sorted by a property with a property filter set and a Class ticked: the rows are filtered, sorted, and each carries its values. (Task 2.)
2. A property limited to one Class, sorted over hits of two Classes: the other Class's documents, and one with a hidden value, come last in both directions and show a blank cell. (Tasks 1, 2, 3.)
3. A `p.` sort naming a property that no longer exists, or one hidden since: `200`, usual order, no arrow, and in Search the "by relevance" subtitle. (Tasks 2, 3.)
4. Recent sorted by a Yes/No, a date and a person property with some rows empty: the server's order, empty last both ways. (Task 3.)
5. The columns request failing: every mixed list still draws its built-in columns and nothing waits. (Task 3.)

---

### Task 1: Core: Every Offered Property, and a Property Sort over Ids

**Files:**
- Modify: `healdan-core/src/main/java/com/logicaldoc/healdan/profile/PropertyScope.java`
- Modify: `healdan-core/src/main/java/com/logicaldoc/healdan/listing/FolderListing.java`, `ListingQuery.java` (the `sortedBy` Javadoc)
- Modify: `healdan-core/src/main/java/com/logicaldoc/healdan/search/` (the class holding the document search's `sorted` test, `query.sort() != null`)
- Test: `healdan-core/src/test/java/com/logicaldoc/healdan/profile/PropertyScopeTest.java`, `listing/FolderListingTest.java` or a new `listing/PropertySortOverIdsTest.java`, the search package's test of sorted searches

**Interfaces:**
- Consumes: `OfferedColumns`, `OfferedColumns.Offered`, `PropertyScope.columnsForEach`'s column rules, `FolderListing`'s `propertyKey`/`joinProperty(…, "sortclasses")`.
- Produces:
  - `public OfferedColumns PropertyScope.allOffered()`: every property that is a column for at least one Class (spec §4), in the profile's order, a limited one with its Classes in stored order, one set to No Class left out; `limited` is always `false`. One read of `hd_property_classes`.
  - `FolderListing.sortedPage(List<Long>, FolderReads, ListingQuery)` accepts a query whose `property()` is set and `sort()` is null, and sorts by that property; it still throws with neither.
  - `FolderListing.page(List<Long> ids, ListingQuery)` (the form a search folder uses) sorts by `query.property()` when set, instead of keeping the given order.
  - The document search treats a query with `property()` set as sorted.

- [ ] **Step 1: Write the failing tests**
  - `PropertyScopeTest`: `testAllOfferedListsEveryColumnInProfileOrder`, `testAllOfferedLeavesOutNoClassHiddenAndBuiltIn`, `testAllOfferedCarriesALimitedPropertysClasses`, `testAllOfferedIsNeverLimited`.
  - Property sort over ids: `testIdsSortByAListProperty` (ascending and descending), `testIdsSortPutsOtherClassesHiddenValuesAndNoneLast` (both directions), `testIdsSortWithAPropertyFilterAndAClass`, `testIdsSortByAYesNoPropertyPutsNoFirst`, `testIdsPageOfASearchFolderSortsByAProperty`, `testSortedPageStillNeedsASortOrAProperty`.
  - Search: `testASearchSortedByAPropertyIsASortedSearch` (the hits come in the property's order with a total, not in relevance order).
- [ ] **Step 2: Run them and see them fail**

  Run: `mvn -pl healdan-core test -Dtest='PropertyScopeTest,PropertySortOverIdsTest,FolderListingTest'` plus the search test class. Expected: the new tests fail (compile errors or wrong order).
- [ ] **Step 3: Implement** `allOffered`, sharing the column rules with `columnsForEach` and `offeredFor`; the ids forms' property sort through the existing `pageOf`; the search's `sorted` test. Update `ListingQuery.sortedBy`'s Javadoc.
- [ ] **Step 4: Run the tests again** with `PropertyFilterTest,PropertyCountsTest,HitFacetsTest,ClassFilterBlankTest` added. Expected: 0 failures.
- [ ] **Step 5: Install and commit**

  Run: `mvn -pl healdan-core -DskipTests install`
  Commit: "Every offered property, and a property sort over a list of documents"

### Task 2: API: `all`, Values on Mixed Lists' Rows, and the Sorts

**Files:**
- Modify: `healdan-api/src/main/java/com/logicaldoc/healdan/api/PropertyColumnsResource.java`, `SearchResource.java`, `FolderResource.java` (`searchFolderChildren`), `DocumentResource.java` (Recent, `GET /v1/documents/{n}`), `MeResource.java` (checkouts), `Filters.java` if the search needs its own call, `model/DocumentView.java` (Javadoc)
- Modify: `healdan-api/src/main/resources/healdan/api/openapi.yaml`
- Modify: `site/content/developer/api.md`, `healdan-api/CLAUDE.md`
- Test: `PropertyColumnsResourceTest`, `SearchPropertyFiltersTest` or a new `SearchPropertyColumnsTest`, `FolderResourceTest` (search folder), `DocumentResourceTest`, `MeResourceTest`, `ContractTest`, `OpenApiFileTest`, `RouteCoverageTest`

**Interfaces:**
- Consumes: `PropertyScope.allOffered()`, the ids forms' property sort, `DocumentPropertyValues.of(List<Long>)`, `ApiViews.properties`, `DocumentView.withProperties`.
- Produces (the web task generates its types from these):
  - `GET /v1/properties/columns?all=true` → `OfferedPropertyColumns` with every property of spec §4 and `limited: false`. `all` with any `class` → `400 bad-request` naming `all`; a value other than `true`/`false` → `400`; `all=false` is as leaving it out.
  - `properties` (an object, `{}` when none) on each document row of `GET /v1/search` (scopes `documents`, `emails`, `all`), `GET /v1/documents/recent`, `GET /v1/me/checkouts`, a search folder's children, and on `GET /v1/documents/{n}`.
  - `sort=p.<name>` with `order` on `GET /v1/search` (those three scopes) and on a search folder's children. A `p.` id that isn't one of `allOffered()`'s answers `200` in the list's usual order (a search: by relevance). The scopes `folders`, `matters`, `clients` refuse it with `400`, as today.
  - Search resolves `sort` against `allOffered()` and its `p.` filters and facets against `offeredFor(classes)`, each asked only when the request needs it.

- [ ] **Step 1: Write the failing tests**
  - `PropertyColumnsResourceTest`: `testAllListsEveryProperty`, `testAllWithAClassIsRefused`, `testAllMustBeTrueOrFalse`, `testAllFalseIsAsWithout`.
  - Search: `testHitsCarryTheirProperties` (a hidden value and another Class's property left out; `{}` with none), `testSortByAProperty` (both orders; other Class and none last), `testSortByAPropertyWithAFilterAndAClass`, `testSortByAnUnofferedPropertyIsByRelevance`, `testOtherScopesRefuseAPropertySort`, `testEmailsAndAllScopesCarryProperties`.
  - `FolderResourceTest`: `testASearchFoldersRowsCarryProperties`, `testASearchFolderSortsByAProperty`.
  - `DocumentResourceTest`: `testRecentCarriesProperties`, `testADocumentCarriesItsProperties`; `MeResourceTest`: `testCheckoutsCarryProperties`.
  - A row of a route outside spec §5.2 (favourites) still has no `properties` key.
- [ ] **Step 2: Run them and see them fail**

  Run: `mvn -pl healdan-api -Dhealdan.web.skip=true test -Dtest='PropertyColumnsResourceTest,SearchPropertyColumnsTest,FolderResourceTest,DocumentResourceTest,MeResourceTest'`
- [ ] **Step 3: Implement**, validating before the core is called so no `IllegalArgumentException` answers `500`.
- [ ] **Step 4: Update `openapi.yaml`**: the route's `all` parameter; `DocumentView.properties`' description (which rows carry it); the search's `sort` (a schema that allows a `p.` id, as `FolderListSort` does); the search folder note under `listFolderChildren`.
- [ ] **Step 5: Run the tests again** with `ContractTest,OpenApiFileTest,RouteCoverageTest,SearchResourceTest,SearchPropertyFiltersTest,FolderPropertyFiltersTest`. Expected: 0 failures.
- [ ] **Step 6: Update `site/content/developer/api.md` and `healdan-api/CLAUDE.md`**; run `hugo --source site --gc --minify --panicOnWarning`, `python3 .github/scripts/check-site-sources.py site`, `python3 .github/scripts/check-site-links.py site/public`.
- [ ] **Step 7: Commit**: "The API gives mixed lists their property values and sorts a search by a property"

### Task 3: User App: Property Columns and Sorts in Mixed Lists

**Files:**
- Create: `healdan-web/web/apps/user/src/views/useAllPropertyColumns.ts` (and its test)
- Create: `healdan-web/web/apps/user/src/views/comparePropertyValues.ts` (and its test)
- Modify: `apps/user/src/views/SearchView.tsx`, `DocumentListPage.tsx` (Recent, Checked Out), `FolderView.tsx` (a search folder), `DocResult.tsx`, `useListColumns.tsx`, `propertyColumns.tsx`, `compareRows.ts`/`useBrowserSort`, `apps/user/src/search/scopes.ts` (`isScopeSort`), `apps/user/src/router.tsx`, `apps/user/src/queryKeys` (the key), `apps/user/src/test/fakeApi.ts`
- Modify: `packages/ui` (the Columns panel's optional note beside an offered column's name), `packages/ui/src/strings/en-US.ts` only if a string is needed
- Modify: `healdan-web/web/apps/user/CLAUDE.md`
- Test: the views' test files beside each, `packages/ui`'s Columns panel test

**Interfaces:**
- Consumes: the API of Task 2 (run `npm run generate` first); `propertyColumn` in `views/propertyColumns.tsx`; `useDocumentListColumns`' `properties`; `isPropertySort`.
- Produces:
  - `useAllPropertyColumns(enabled = true): PropertyColumn[] | undefined`: the answer of `GET /v1/properties/columns?all=true`, `undefined` while asked for or when it failed; query key `['propertyColumns', { all: true }]`; the client's usual 30 seconds.
  - `comparePropertyValues(column: PropertyColumn, a: unknown, b: unknown): number`: ascending order of two present values in the server's order for the column's type.
  - The Columns panel's offered entry gains an optional `note?: string`, drawn quietly beside the name.

- [ ] **Step 1: `npm run generate`**, then write the failing tests:
  - `useAllPropertyColumns.test.tsx`: asks with `all: true`; `undefined` on failure; not asked when not enabled.
  - `comparePropertyValues.test.ts`: text without regard to case; numbers by amount (`9` before `10`); dates by moment; No before Yes; a person by `displayName`, falling back to `username`.
  - Search: the Columns panel offers the properties under Properties with a limited one's Classes as its note; a ticked one draws the row's value and a blank for a row without it; clicking its heading puts `sort=p.<name>` in the address and in the request; a `p.` sort not offered shows no arrow and the "by relevance" subtitle; the filter rows still go by the ticked Classes.
  - Recent and Checked Out: the same columns; a heading sorts the rows in the browser, each type, empty last both ways, ties in the list's own order; the route keeps a `p.` sort.
  - A search folder in `FolderView`: offers all properties, sends the sort, draws no property filter rows; an ordinary folder is unchanged and doesn't ask for `all`.
  - `DocResult`: draws a kept property column from its row, and keeps the row's `properties` after a check-out's `setQueryData`.
  - The columns request failing: each list draws its built-in columns, and nothing waits.
- [ ] **Step 2: Run them and see them fail**

  Run (in `healdan-web/web`): `npx vitest run apps/user/src/views packages/ui`
- [ ] **Step 3: Implement.** Lift what `FolderView` and the mixed lists share into the existing column hook rather than copying it. `propertyColumn`'s `allowsSorting` stays true: every list that draws one now sorts it.
- [ ] **Step 4: Run** `npx vitest run`, `npm run typecheck`, `npm run lint`. Expected: all pass.
- [ ] **Step 5: Update `apps/user/CLAUDE.md`** (the paragraph on a folder's property columns: mixed lists).
- [ ] **Step 6: Commit**: "The User app: property columns and sorts in Search, Recent, Checked Out and search folders"

### Task 4: The Browser Spec and the Docs

**Files:**
- Modify: `healdan-web/web/e2e/admin-property-classes.spec.ts`, `healdan-web/web/e2e/CLAUDE.md`
- Modify: `site/content/user/finding-documents/searching/index.md`, the user manual's pages on Recent, Checked Out, search folders and choosing columns, `site/content/admin/` Properties page, `site/content/developer/the-web-app.md`, `site/content/developer/tests.md`
- Modify: `healdan-core/CLAUDE.md`, `docs/superpowers/specs/2026-12-23-property-search-filters-design.md` (a pointer)

**Interfaces:**
- Consumes: everything above, as built (the earlier tasks' reports).

- [ ] **Step 1: Write the browser test** "a search shows a Class's property as a column, sorts by it, leaves another Class's row blank, and Recent shows the column too", reusing the set-up of the file's search test and its wait for the index. It adds the column from the Columns panel, checks an Invoice row's value and a Manuals row's blank cell, clicks the heading and checks the order and the address, reloads and checks both again, then opens Recent, adds the column there and checks a value. It cleans up as the file's other tests do.
- [ ] **Step 2: Typecheck and lint the spec** (`npm run lint`; `tsc` on the e2e project as `e2e/CLAUDE.md` says).
- [ ] **Step 3: Write the docs** named above, true to the code as built: what is offered, the blank cell, the sort and where no value goes, that filters still go by ticked Class, the shared layouts.
- [ ] **Step 4: Run** `hugo --source site --gc --minify --panicOnWarning`, `python3 .github/scripts/check-site-sources.py site`, `python3 .github/scripts/check-site-links.py site/public`. Expected: clean.
- [ ] **Step 5: Commit**: "Property columns in mixed lists: the browser spec and the docs"

The smoke test (`docker/smoke-test.sh`) and the full `healdan-core` and `healdan-api` suites are the controller's to run after Task 4.
