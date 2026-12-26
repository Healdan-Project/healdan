# The Search Box Finds a Custom Property's Value: Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** In the Documents, Emails and Docs & Emails scopes, the search box also finds a document by a value of one of
its Text, List or Number custom properties, and by its Comments in all three.

**Architecture:** `healdan-core`'s `CommentsMatch` becomes `ValueMatch`, one database scan of `ld_document_ext` for
Comments and the offered custom properties, each limited to its Classes through `PropertyScope`. The step that adds its
matches after the full-text hits moves from `DocumentsOnlySearch` up to `ExtensionFilteredSearch`, so the three scopes
share it. Nothing in `healdan-api`'s code or the web apps changes; the contract's words, tests and manuals do.

**Tech Stack:** Java 25, Spring JDBC on PostgreSQL 18, JUnit 4 (`AbstractHealdanTestCase`, `ApiTestCase`), Playwright.

**Spec:** `docs/superpowers/specs/2026-12-25-search-box-property-values-design.md`

## Global Constraints

- No Flyway script, no upstream (`logicaldoc-*`) edit, no change to an API shape.
- Only properties in `PropertyScope.get().allOffered()` are searched, of type `STRING` (Text and List) by words and
  `INTEGER` or `DOUBLE` (Number) by equality. `USER`, `DATE` and `BOOLEAN` never.
- A property matches only where it applies to the document's own Class; a blank Class is the Default Class. Use
  `PropertyScope`'s `condition`, never a second reading of `hd_property_classes`.
- Every word in the same value: `lower(value) like` each word, through `ListingSql.containing` and
  `ListingSql.LIKE_ESCAPE`. Words are cut by `CommentsMatch.words` as it is today.
- A Number is compared only when the whole query is one word that reads as a number: digits, an optional leading `-`,
  an optional `.` with digits, grouping commas removed (`4,500`); no exponent, no `+`. Bind it as a double.
- One cap for Comments and properties together: 1,000 matches checked for access (today's `COMMENTS_WINDOW`).
- SQL for CE's helpers never uses `::`. Java sources are read as ISO-8859-1: non-ASCII as `\u` escapes.
- New Healdan source files open with the SPDX lines, year 2026. Docs and tests use invented data only.
- Docs change in this branch. Commit messages end `Co-Authored-By: Claude Fable 5.2 <noreply@anthropic.com>`.
- Timing: on 50,000 documents with ten property rows each, report the scan's time for a one-word query. If it passes
  about half a second, stop and report instead of committing.

## Review Focus

1. A value kept but hidden (its property no longer applies to the document's Class) must not find the document.
2. A removed property's left-over rows in `ld_document_ext`, and built-in properties other than Comments (client,
   matter, author, the email ones), must not match.
3. `%`, `_` and `\` typed are plain characters; a query of operators alone (`AND`) finds nothing and runs no scan.
4. A number among other words (`invoice 4500`) is not compared with Number properties, but still matches a Text value
   holding both words.
5. An email matched by a property shows in Emails and Docs & Emails and never in Documents; an unreadable document is
   never added, and the cap turns the total into a floor.

---

### Task 1: One matcher for Comments and properties, in all three scopes

**Files:**
- Rename: `healdan-core/src/main/java/com/logicaldoc/healdan/search/CommentsMatch.java` → `ValueMatch.java`
- Modify: `.../search/ExtensionFilteredSearch.java`, `.../search/DocumentsOnlySearch.java`
- Test: rename `healdan-core/src/test/java/com/logicaldoc/healdan/search/CommentsSearchTest.java` →
  `ValueSearchTest.java`, keeping its cases

**Interfaces:**
- Produces: `ValueMatch.documentIds(String q, long tenantId, int max)` and
  `documentIds(String q, long tenantId, int max, Long folderId, boolean subPath)` → `List<Long>`, live documents newest
  first (`ld_id desc`), each once.
- Produces: `ExtensionFilteredSearch.VALUES_WINDOW = 1000` (replaces `DocumentsOnlySearch.COMMENTS_WINDOW`), and its
  `internalSearch` adding the matches for every subclass; `DocumentsOnlySearch` keeps only `accepts`.

- [ ] **Step 1: Write the failing tests** in `ValueSearchTest`, on a layout with a Class `Invoice`, a Text property
  `invoiceno` limited to `Invoice`, a List property `status` and a Number property `amount` of every Class
  (`fx`'s helpers, or `CustomProperties` as `PropertySqlTest` and `SearchFolderServiceTest` set theirs up):
  - `testFindsATextValue`: `INV-2041` in `invoiceno` → found by `inv-2041`.
  - `testFindsAListValue`, `testFindsANumber` (`4500`, `4500.00` and `4,500` each find 4500; `45` does not).
  - `testEveryWordInOneValue`: `overdue 2041` with the words in two properties → none; both in one → found.
  - `testANumberAmongWordsIsText`: `invoice 4500` doesn't match `amount` = 4500, does match a Text value
    `Invoice 4500 paid`.
  - `testHiddenValueFindsNothing`: the document's Class changed to one `invoiceno` doesn't apply to → none; a blank
    Class where `invoiceno` applies to the Default Class → found.
  - `testRemovedAndBuiltInPropertiesFindNothing`: a row left under a removed property's name, and the author's
    username, → none.
  - `testLikeCharactersArePlain`: `50%` finds `50% deposit` and not `500 deposit`; `AND` alone runs nothing.
  - `testEmailsScope`: an `.eml` with a property value is a hit of `SEARCH_EMAILS_ONLY` and `SEARCH_ALL_FILES`, not of
    `SEARCH_DOCUMENTS_ONLY`; an email's Comments are found in Emails.
  - `testUnreadableIsNotAdded` (bob, without READ) and the existing folder and cap cases, renamed.
- [ ] **Step 2: Run** `mvn -pl healdan-core test -Dtest=ValueSearchTest` — expected: fails to compile, then fails.
- [ ] **Step 3: Implement `ValueMatch`.** One statement where the plan allows: `ld_document d` with
  `exists` over `ld_document_ext` rows, one branch for Comments, one for the STRING properties (names bound as a
  list, the Class condition per limited property from `PropertyScope.get().all()` and `condition`), one for the
  number when the query is one. Keep `setMaxRows(max)`.
- [ ] **Step 4: Move `addCommentsHits`** to `ExtensionFilteredSearch` as `addValueHits`, called at the end of its
  `internalSearch`; behaviour otherwise unchanged (`setWindowFull`, `setIncomplete`, `accepts`, a new `Hit` per match).
- [ ] **Step 5: Run** `mvn -pl healdan-core test -Dtest='ValueSearchTest,MatterSearchTest,PropertySqlTest'` — expected: pass.
- [ ] **Step 6: Time it** as Global Constraints say (a throwaway test or script, not committed) and put the figure in
  the report.
- [ ] **Step 7: Commit** "The search box finds a Text, List or Number property's value, and Comments in every scope".

### Task 2: The API's contract words, its tests, and a browser test

**Files:**
- Modify: `healdan-api/src/main/resources/healdan/api/openapi.yaml` (the description of `GET /v1/search`'s `q` and of
  its scopes: what words find)
- Test: `healdan-api/src/test/java/com/logicaldoc/healdan/api/SearchPropertyFiltersTest.java` (or a new
  `SearchPropertyValuesTest` beside it, on its fixture)
- Test: `healdan-web/web/e2e/finding.spec.ts`

**Interfaces:**
- Consumes: Task 1's behaviour through `GET /v1/search?scope=documents|emails|all&q=`; `healdan-core` re-installed
  (`mvn -pl healdan-core -DskipTests install`) before the API's tests.

- [ ] **Step 1: Write the API tests:** `q` = a Text value finds its document in `documents` and `all`, not `emails`;
  a hidden value finds nothing; with `p.status=Overdue` on top only the matching one stays, and `facets=p.status`
  counts the added hits; `sort=p.amount` orders hits found by value with the rest; `folders`, `matters` and `clients`
  scopes are unchanged by a property's value.
- [ ] **Step 2: Run** `mvn -pl healdan-api test -Dtest='SearchPropertyValuesTest,SearchResourceTest,SearchPropertyFiltersTest' -Dhealdan.web.skip=true` — expected: pass (the code is Task 1's); fix the contract's words.
- [ ] **Step 3: Browser test** in `finding.spec.ts`, "the search box finds a document by a property's value": with the
  spec's own seeded data (see `healdan-web/web/e2e/CLAUDE.md` for how specs make properties and documents), set a Text
  property on a document, type the value in the box, press Enter, and expect the document's row. It runs in
  `docker/smoke-test.sh` step 9; `npx playwright test --list` must list it.
- [ ] **Step 4: Commit** "The search's contract and tests say what words find".

### Task 3: The manuals and notes

**Files:**
- Modify: `site/content/user/finding-documents/searching/index.md` (the scopes table's three rows, and a short
  paragraph: words in a Text or List property, a number equal to a Number property, all words in one value, Comments;
  not dates or people)
- Modify: `site/content/admin/settings/properties.md` (one sentence)
- Modify: `site/content/developer/api.md` and `tests.md` where they name the Comments match or its test
- Modify: `healdan-api/CLAUDE.md` (the search's paragraphs), `healdan-core`'s `CLAUDE.md` or the nested one that
  names `CommentsMatch`, `healdan-web/web/e2e/CLAUDE.md` if it lists `finding.spec.ts`'s tests
- Modify: `docs/ROADMAP.md` (the line on Comments being searched by a database scan, and the backlog row for
  finding by custom property), and the spec's status line ("built")

- [ ] **Step 1: Edit the pages** by `site/CLAUDE.md`'s writing rules.
- [ ] **Step 2: Run** the site's checks as `site/CLAUDE.md` gives them (source check, build, link check) — expected: clean.
- [ ] **Step 3: `grep -rn CommentsMatch\|CommentsSearchTest\|COMMENTS_WINDOW .`** outside `target/` — expected: no
  stale name left.
- [ ] **Step 4: Commit** "The manuals say the search box finds property values".
