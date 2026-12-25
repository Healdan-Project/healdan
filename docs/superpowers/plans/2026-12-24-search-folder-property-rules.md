# Search Folders' Conditions by Property Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A search folder's rule holds up to ten conditions on custom properties and needs no window, and what a rule names can't be taken away under it.

**Architecture:** Conditions are rows of a new table, `hd_searchfolder_property`, read and written with the rule. `SearchFolderService`'s own query checks them, through SQL shared with `FolderListing`, before the limit of 1,000, which is now taken while reading in batches. `CustomProperties` and `ListWords` refuse or follow changes to what a rule names. The Admin app's rule form gains the window's choice and the conditions.

**Tech Stack:** Java 25, Spring JDBC, PostgreSQL 18, Flyway, JAX-RS (CXF), React, TypeScript, TanStack Query, Vitest, Playwright, Hugo.

**Spec:** `docs/superpowers/specs/2026-12-24-search-folder-property-rules-design.md`

## Global Constraints

- No upstream (`logicaldoc-*`) file is edited. The one schema change is Flyway `V20`; no shipped script is edited.
- A condition is never skipped: a rule that names a property it isn't offered lists nothing.
- A condition is checked before the limit of 1,000, and judged against the document's own Class, so a hidden value never meets one.
- `PropertyScope` stays the only code that decides whether a property applies to a Class and the only reader of `hd_property_classes`.
- Existing rules read and behave as before, except that one naming the Default Class gains documents with no Class stored. The Class is still compared trimmed.
- Healdan's SQL is PostgreSQL's: no statement expected to fail inside a transaction; SQL given to CE's DAO helpers never uses `::`; a flag is an `int`.
- A rule's conditions: ten at most; a property once; Text 1 to 200 characters; a Number a plain decimal of at most 30 characters; a Date `YYYY-MM-DD`, years 0001 to 9999; a range's least not above its most.
- The filter rows of a folder and a search are unchanged: None on Text, Number and Date is for rules only.
- `openapi.yaml` and `openapi-admin.yaml` keep identical `PropertyColumn` schemas.
- Shared UI goes in `@healdan/ui` or `@healdan/shell`, never copied into an app.
- New Healdan source files open with the SPDX header (`SPDX-FileCopyrightText: 2026 The Healdan Project`, `SPDX-License-Identifier: LGPL-3.0-only`); a Flyway script carries none.
- Docs, tests and examples use invented data.
- Java sources are read as ISO-8859-1: non-ASCII characters in Java are written as `\u` escapes.

## Review Focus

1. A matter with more than 1,000 documents meeting a no-window rule: the list is the newest 1,000 that meet it, says there are more, and the read stops early. (Tasks 3, 5.)
2. A rule saved by the old Admin form's shape (no `conditions`, `days` set): reads, saves and lists exactly as before. (Tasks 1, 5.)
3. Every way a rule could go stale is refused or followed: remove the property; untick the rule's Class; limit an every-Class property; remove or rename a List option; with the search folder live, in a template, and in the Trash. (Task 4.)
4. A condition on a property limited to the rule's Class, over a matter that also holds another Class's documents with a stored (hidden) value of it: none of those meets it, and None doesn't count them as "no value" beyond what the filters do. (Task 3.)
5. Changing the rule's Class in the form with conditions the new Class doesn't offer, then Save refused by the server for another reason: the form keeps what was typed and shows the refusal beside its condition. (Task 7.)

---

### Task 1: Core: The Conditions' Table, the Rule and Its DAO

**Files:**
- Create: `healdan-core/src/main/resources/healdan/db/migration/postgresql/V20__searchfolder_conditions.sql`
- Create: `healdan-core/src/main/java/com/logicaldoc/healdan/searchfolder/RuleCondition.java`
- Modify: `searchfolder/SearchFolderRule.java`, `searchfolder/SearchFolderRuleDAO.java`, `trash/TrashDestroyer.java` (the search folder's rows), `healdan-core/CLAUDE.md` (Flyway's history; the `searchfolder` paragraph)
- Test: `searchfolder/SearchFolderRuleDAOTest` (create if absent), `HealdanMigratorTest`, `PostgresMigrationsTest`

**Interfaces:**
- Produces:
  - `V20`: table `hd_searchfolder_property (hd_folderid bigint not null, hd_property varchar(255) not null, hd_position int not null, hd_none int not null, hd_values text, hd_text varchar(200), hd_min numeric, hd_max numeric, hd_from date, hd_to date, primary key (hd_folderid, hd_property))`; `alter table hd_searchfolder alter column hd_days drop not null`. `hd_values` holds the chosen values as a JSON array of strings.
  - `record RuleCondition(String property, Set<String> values, boolean none, String text, BigDecimal min, BigDecimal max, LocalDate from, LocalDate to)`; `property` is the internal name, without `p.`.
  - `SearchFolderRule(long folderId, Integer days, boolean onlyMine, Kind kind, String docClass, String docSubclass, List<RuleCondition> conditions)`; `days` null for no window; `conditions` never null, in `hd_position` order.
  - `SearchFolderRuleDAO`: `find`, `save` (replaces the conditions whole), `copy` (with the conditions) and the row's deletion take the conditions; `List<Long> naming(String property)` (the ids of the search folders, live or in the Trash, whose rule has a condition on it); `int renameValue(String property, String from, String to)`.

- [ ] **Step 1: Write the failing tests**: `testSaveAndFindKeepTheConditionsInOrder`, `testSaveReplacesTheConditions`, `testARuleWithNoWindow`, `testCopyTakesTheConditions`, `testDestroyRemovesTheConditions`, `testNamingListsLiveAndTrashedFolders`, `testRenameValueRewritesOnlyThatPropertysValue`, `testARuleSavedBeforeV20ReadsWithNoConditions`; the two migration tests' version and table lists.
- [ ] **Step 2: Run and see them fail.** `mvn -pl healdan-core test -Dtest='SearchFolderRuleDAOTest,HealdanMigratorTest,PostgresMigrationsTest'`
- [ ] **Step 3: Implement.** Every caller of the record's constructor compiles with `List.of()` and its present `days`.
- [ ] **Step 4: Run again**, with `SearchFolderServiceTest,WorkspaceAdminTest,TemplateCopierTest` and the Trash's destroyer test. Expected: 0 failures.
- [ ] **Step 5: Install and commit.** `mvn -pl healdan-core -DskipTests install`; "A search folder's rule keeps conditions by property, and needs no window"

### Task 2: Core: The Property SQL, Shared

**Files:**
- Create: `healdan-core/src/main/java/com/logicaldoc/healdan/listing/PropertySql.java`
- Modify: `listing/FolderListing.java`, `listing/PropertyFilter.java`
- Test: `listing/PropertySqlTest`, the existing `PropertyFilterTest`, `PropertyCountsTest`, `PropertySortOverIdsTest`, `FolderListingTest`

**Interfaces:**
- Produces:
  - `PropertySql.condition(PropertyFilter filter, String docAlias, String joinAlias, MapSqlParameterSource params)` returning a record `(String join, String where)`: the left join of the property's value where it applies to the document's Class, and the condition on it. `FolderListing` builds its own filters with it; nothing else in `FolderListing` changes behaviour.
  - `PropertyFilter` allows `none` alone for a Text, Number or Date property through new factories `PropertyFilter.noText(PropertyColumn)`, `noNumber`, `noDay`; the API's `Filters` still never makes one.

- [ ] **Step 1: Write the failing tests**: `PropertySqlTest` (`testEachKindsCondition`, `testNoneOnAText`, `testNoneOnANumber`, `testNoneOnADate`, `testAHiddenValueMeetsNoConditionAndCountsAsNone`), run against a plain `select d.ld_id from ld_document d` it builds itself.
- [ ] **Step 2: Run and see them fail.**
- [ ] **Step 3: Extract**, keeping `FolderListing`'s SQL text and parameter names the same where it uses the helper.
- [ ] **Step 4: Run** the five listing test classes and `ClassFilterBlankTest,HitFacetsTest`. Expected: 0 failures, none changed.
- [ ] **Step 5: Install and commit.** "The property condition's SQL, for more than one query"

### Task 3: Core: Evaluating the Rule

**Files:**
- Modify: `searchfolder/SearchFolderService.java`
- Test: `searchfolder/SearchFolderServiceTest`, a new `searchfolder/RuleConditionsTest`

**Interfaces:**
- Consumes: Tasks 1 and 2; `PropertyScope.offeredFor`, `classOf`, `isBlank`.
- Produces:
  - `SearchFolderService.evaluate` (its present signature) applies the conditions, a rule with no window, and the Default Class's blank (spec §4); the order is the latest change event, then Edit Date (§4.5).
  - A paged form for the limit: `Found SearchFolderService.newest(Folder searchFolder, User user, int limit)` with `record Found(List<Document> documents, boolean more)`: the newest `limit` documents that meet the rule, the read rule and the publishing check, read in order in batches of 500 and stopping once `limit + 1` pass.
  - A rule naming a property that `offeredFor` of its Class doesn't offer evaluates to nothing and logs a warning.

- [ ] **Step 1: Write the failing tests**: one per form of condition; `testNoneOnText`, `…Number`, `…Date`; `testAHiddenValueNeverMeetsACondition`; `testNoWindowListsTheWholeMatterNewestChangeFirst`; `testNoWindowWithConditions`; `testADocumentWithNoChangeEventSortsByItsEditDate`; `testTheDefaultClassTakesABlankClass`; `testTheClassIsStillComparedTrimmed`; `testAnUnofferedPropertyListsNothing`; `testNewestStopsAtTheLimitAndSaysMore` (1,001 matching documents; assert the read stopped: fewer than all loaded); `testNewestChecksReadRightsBeforeTheLimit`; `testAWindowedRuleIsAsBefore`.
- [ ] **Step 2: Run and see them fail.**
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** `SearchFolderServiceTest,RuleConditionsTest`. Expected: 0 failures.
- [ ] **Step 5: Install and commit.** "A search folder lists by its conditions, with or without a window"

### Task 4: Core: Keeping a Rule Whole

**Files:**
- Modify: `searchfolder/SearchFolderService.java` (`cleanRule`, `save`), `admin/properties/CustomProperties.java`, `admin/properties/ClassOptions.java` or `WordRows.java` as the counts need, `profile/ListWords.java`
- Test: `SearchFolderServiceTest`, `admin/properties/CustomPropertiesTest`, the List words' test, `WorkspaceAdminTest` (the audit)

**Interfaces:**
- Consumes: `SearchFolderRuleDAO.naming`, `renameValue`.
- Produces:
  - Saving a rule refuses, as a field refusal naming `conditions[i]` and the field: an unoffered property, a property twice, an eleventh condition, a wrong form for the kind, a List value the property lacks, a Person who doesn't exist (one already stored and since removed may be saved unchanged), an empty condition, a reversed range; and `onlyMine` without `days` as today's rule refusals are.
  - `CustomProperties.remove` and `edit` refuse, with the present in-use refusal carrying the count of search folders and up to five names (each with its matter or template, and "in the Trash"), while a rule names the property (spec §5).
  - `ListWords`: a renamed option is renamed in the conditions; a removed one is refused while a condition holds it.
  - `WorkspaceAdmin`'s audit records a change to the window and to the conditions.

- [ ] **Step 1: Write the failing tests**: one per refusal above; `testRemoveIsRefusedWhileARuleNamesIt` (live, template, Trash); `testUntickingTheRulesClassIsRefused`; `testLimitingAnEveryClassPropertyIsRefusedForARuleWithNoClass`; `testLimitingItToClassesThatKeepTheRulesClassIsAllowed`; `testARenamedOptionFollowsIntoConditions`; `testARemovedOptionIsRefusedWhileAConditionHoldsIt`; `testTheRefusalNamesUpToFiveFolders`; `testTheAuditRecordsTheConditions`.
- [ ] **Step 2: Run and see them fail.**
- [ ] **Step 3: Implement**, inside the locks and transactions those classes already take.
- [ ] **Step 4: Run** the four classes and `ClassOptionsTest`. Expected: 0 failures.
- [ ] **Step 5: Install and commit.** "What a search folder's rule names can't be taken away under it"

### Task 5: API: The Rule's JSON, the Refusals, and the List's Flag

**Files:**
- Modify: `healdan-api/.../admin/WorkspaceRequests.java`, `WorkspaceView.java`, `AdminSearchFoldersResource.java`, `AdminFoldersResource.java`, the admin properties resource (the in-use refusal's names), `ProblemMapper.java`, `FolderResource.java` (`searchDocuments`, `searchFolderChildren`), `model/FolderChildPage`
- Modify: `openapi-admin.yaml`, `openapi.yaml`, `site/content/developer/api.md`, `healdan-api/CLAUDE.md`
- Test: `AdminWorkspaceResourceTest`, the admin properties resource test, `FolderResourceTest`, `ContractTest`, `OpenApiFileTest`

**Interfaces:**
- Consumes: Tasks 1, 3, 4.
- Produces (the web task generates its types from these):
  - `SearchFolderRule` (`openapi-admin.yaml`): `days` required and nullable (integer, at least 1); `conditions` an array, at most 10, of `SearchFolderCondition { property (a column id, p.<name>), values?: string[], none?: boolean, text?: string, min?: string, max?: string, from?: date, to?: date }`. An answer always has `conditions`, each with `label`, `type`, `list` and, for a Person's values, `people: [{ username, displayName }]`. A request without `conditions` means none.
  - Refusals: `422` with the field `rule.conditions[i].<field>` (or `rule.conditions[i]`) for the save refusals; `409 refused` for `onlyMine` without `days`; the property routes' `409 in-use` gains `searchFolderNames: [{ id, name, in, trash }]`.
  - `GET /v1/folders/{id}/children` for a search folder: `FolderChildPage` gains `more: true` when over 1,000 meet the rule (absent otherwise, and on every other folder); it reads through `SearchFolderService.newest(…, 1000)`.

- [ ] **Step 1: Write the failing tests**: the rule round trip with each form; `testARuleWithoutConditionsInTheRequest`; `testDaysNull`; each refusal's status, code and field; `testInUseNamesTheSearchFolders`; `testASearchFolderOverTheLimitSaysMore`; `testASearchFolderUnderTheLimitDoesNot`; `testAPersonsValueCarriesTheDisplayName`.
- [ ] **Step 2: Run and see them fail.**
- [ ] **Step 3: Implement**, mapping the field refusals in both the create and the change routes.
- [ ] **Step 4: Update both OpenAPI files, `api.md`, `healdan-api/CLAUDE.md`.**
- [ ] **Step 5: Run** the five classes and `RouteCoverageTest,FolderPropertyFiltersTest`; the site's three checks. Expected: clean.
- [ ] **Step 6: Commit.** "The admin API takes a search folder's conditions, and a search folder's list says when there are more"

### Task 6: Web: The Shared Controls and Validation

**Files:**
- Create/move into `healdan-web/web/packages/ui` or `packages/shell`: the day-range hook (`useDayRange`), and the kind, text, number and day validation now in `apps/user/src/filters/propertyFilters.ts` (`filterKind`, `isReversedNumbers` and the limits)
- Modify: `apps/user/src/filters/*` to import them; `apps/user/src/views/FolderView.tsx` and its count line for `more`
- Test: the moved code's tests move with it; `FolderView.test.tsx`

**Interfaces:**
- Produces: the moved names, exported from the shared package under the same names; the User app's search folder list says, where it shows its count, that it shows the newest 1,000 of more when the answer has `more` (new string `list.count.newestOf`: "The newest {count} of more").

- [ ] **Step 1: `npm run generate`; write the failing test** for the count line (`more` and not).
- [ ] **Step 2: Move the code and its tests**, with no behaviour change in the User app.
- [ ] **Step 3: Run** `npx vitest run`, `npm run typecheck`, `npm run lint`. Expected: all pass.
- [ ] **Step 4: Commit.** "The filter controls' rules move to the shared packages, and a search folder's list says when it was cut"

### Task 7: Admin App: The Rule's Form

**Files:**
- Create: `apps/admin/src/workspace/RuleConditions.tsx` (and its test)
- Modify: `apps/admin/src/workspace/SearchFolderPanel.tsx` (`RuleDraft`, `ruleOf`, `RuleFields`, `RuleForm`), `FolderDialogs.tsx`, `apps/admin/src/strings/en-US.ts`, the properties page's in-use message (the folders' names), `apps/admin/CLAUDE.md` if it describes the form
- Test: `WorkspaceEditor.test.tsx`, `RuleConditions.test.tsx`, the properties page's test

**Interfaces:**
- Consumes: the API of Task 5; the shared controls of Task 6; the Admin app's property list (type, options, Classes) and `PersonPicker`.
- Produces: the form of spec §6. Strings: `admin.searchFolder.changed` "Changed", `.anyTime` "At Any Time", `.withinDays` "Within a Number of Days", `.properties` "Properties", `.addCondition` "Add a Condition", `.noValue` "Has No Value", `.everyCondition` "A document has to meet every condition.", `.tenConditions` "A rule takes ten conditions at most.", `.dropConditions` "Changing the Class removes the conditions on {properties}, which {class} doesn't have."

- [ ] **Step 1: Write the failing tests**: the window's choice and the disabled Only Changes; each kind's control and Has No Value; Add a Condition lists only offered properties not yet named, and is disabled at ten; removing a condition; the Class change's question and both answers; the saved body for each form; a rule read from the server drawn as conditions, Person names included; the server's `422` shown beside its condition with what was typed kept; New Search Folder takes conditions; the in-use message names the folders.
- [ ] **Step 2: Run and see them fail.**
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Run** `npx vitest run`, `npm run typecheck`, `npm run lint`. Expected: all pass.
- [ ] **Step 5: Commit.** "The Admin app: a search folder's conditions by property, and a rule with no window"

### Task 8: The Browser Spec and the Docs

**Files:**
- Modify: `healdan-web/web/e2e/admin-property-classes.spec.ts` (or `admin-properties.spec.ts`, where search folders are covered), `healdan-web/web/e2e/CLAUDE.md`
- Modify: `site/content/admin/top-level-folders.md`, `site/content/admin/settings/properties.md`, `site/content/user/finding-documents/search-folders.md`, `site/content/developer/tests.md`, the Developer Guide page that describes search folders, `docs/ROADMAP.md`, `docs/superpowers/specs/2026-10-17-m1-move-in-design.md` §5.4 (a pointer), `healdan-core/CLAUDE.md` and its nested files as the earlier tasks left them

- [ ] **Step 1: Write the browser test** "a search folder with a condition and no window lists what meets it, and its property can't lose its Class": an admin makes a search folder in a matter with a condition on a Class's List property and At Any Time; a person opens it in the User app and sees the documents that meet it and not the others; back in the Admin app, unticking the Class from the property is refused and the message names the search folder; the test cleans up as the file's others do.
- [ ] **Step 2: Lint and typecheck the spec.**
- [ ] **Step 3: Write the docs**, true to the code as built.
- [ ] **Step 4: Run** the site's three checks. Expected: clean.
- [ ] **Step 5: Commit.** "Search folders' conditions: the browser spec and the docs"

The smoke test, the full `healdan-core` and `healdan-api` suites, and the comment on #308 when the PR opens are the controller's.
