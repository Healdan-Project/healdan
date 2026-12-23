# Properties by Class, and Property Columns Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A custom property applies to every Class or to the Classes an administrator ticks, and a folder's list can show
and sort by the properties of its Class.

**Architecture:** One table of Healdan's own says where each property applies, and one class, `PropertyScope`, reads it.
Nothing about storing or passing down a value changes: every route that answers a custom value asks the rule and leaves
a hidden value out, and the API's one input check refuses a value where it won't apply. A folder's answer names its
Class's property columns, each document row of its list carries its own values, and the list sorts by them in SQL.

**Tech Stack:** Java 25, Spring, Flyway (PostgreSQL 18), JAX-RS (`healdan-api`), React with TanStack Query and React Aria
through `@healdan/ui`, Vitest, Playwright, .NET (the helper).

**Spec:** `docs/superpowers/specs/2026-12-21-properties-by-class-design.md`. Read it first; section numbers and O1 to
O4, C1 to C11 below are its.

**Two pull requests.** Part A (Tasks 1 to 9) is the rule, the forms and the Admin app's Applies To. Part B (Tasks 10 to
15) is the columns. Part A is opened and merged before Part B's branch is cut from `master`.

## Global Constraints

- No upstream file is edited (§8). All code is in `healdan-core`, `healdan-api`, `healdan-web` and `clients/helper`.
- A shipped Flyway script never changes; this adds `V19__property_classes.sql` only. Migrations carry no licence
  header; every other new source file opens with the SPDX lines (`2026 The Healdan Project`, `LGPL-3.0-only`).
- `PropertyScope` is the only code that reads or writes `hd_property_classes`, and the only place that decides whether
  a property applies (anti-goal 2). No other class repeats the comparison.
- `ProfileDocumentListener`, `ProfileFolderListener`, `Inheritance`, `Propagation`, `FolderCopies`, `DocumentCopies`
  and the stored values are not changed (C3). Only Clear Hidden Values deletes a value because of its Class.
- A hidden value is in no answer of any route (anti-goal 3). A property that doesn't apply is answered empty.
- An object's Class for the rule is its stored `docclass`, and the Default Class (`HealdanSettings.defaultClass()`)
  when that is null or blank (`StringUtils.isBlank`), read at the time of asking. Class words are compared exactly.
- Healdan's SQL is PostgreSQL only: never `::` in SQL given to CE's DAO helpers (`cast(x as text)`), an insert that may
  find its key taken says `on conflict (hd_property)`, no statement is expected to fail inside a transaction, and an
  `order by` on a key that can be NULL says `nulls last`.
- A column id for a property is `p.` + its internal name and matches `^p\.[a-z0-9]+$`. A property whose name doesn't
  match `[a-z0-9]+` is never offered as a column (C11).
- Audit actions have exactly one dot (`AuditWordsTest`): `property.changed` (existing) and `property.hidden-cleared`.
- Refusals follow the admin API's order: `404` for what is named, then `422` for what is given. Text a person types is
  checked with `StorableText`.
- Form code more than one app needs goes in `@healdan/shell` or `@healdan/ui`, never copied into an app.
- Mockups, fixtures and docs use invented names, never names from the owner's server.
- Docs change with the code (Tasks 9 and 15), and each task updates the `CLAUDE.md` beside the code it changes.
- Before running Java tests, read the root `CLAUDE.md`'s "Build and test": `healdan-*` tests need
  `docker/tests/test-db.sh start`, and `healdan-api`'s need `healdan-core` installed with `-DskipTests` after it
  changes. Web: `cd healdan-web/web`, `npm run generate` after either API file changes, `npx vitest run <file>`,
  `npm run typecheck`, `npm run lint`. Helper: `dotnet test clients/helper/Healdan.Helper.sln`.

## Rulings made while planning (the spec is amended to match in this plan's commit)

- `PropertyScope` is in `com.logicaldoc.healdan.profile`, but `ClassOptions` and `CustomProperties` are in
  `admin.properties`, so `renamed`, `removedClass`, `removedProperty` and `set` are public, with a line of Javadoc
  saying who may call them.
- The Java routes answer `Page<ProfileFieldView>`; a new record `ProfileFieldPage` carries `classWhenBlank`.
- Clear Hidden Values names its property with `name`, as the sibling routes do:
  `DELETE /v1/admin/properties/custom/hidden?name=<name>[&choice=<word>]`.
- A change of where a property applies is recorded as `property.changed` with a `classes` change (before and after, the
  Classes joined with `, `, `Every Class` for none), not a new action.
- A custom property's choices get a schema of their own, `PropertyChoice` (`PropertyWord` plus `hidden`), as
  `PropertyWord` is shared with Subclasses.

## Review Focus

1. **A Class change and a property in one save, in either order, and a field left empty.** A `PATCH` that sends an
   Invoice-only property before `docclass: Invoice` is taken; a form that brings a field in on a Class change and
   leaves it empty sends nothing for it, so the kept value survives; the admin folder `PUT`, which sends every field,
   never clears a property that doesn't apply. Tests in Tasks 4, 6 and 7.
2. **A blank Class and a Default Class that changes.** A document with no Class of its own counts as the Default
   Class; when an administrator changes the Default Class, what such a document shows changes with the next request,
   and Clear Hidden Values counts by the Default Class of that moment. Tests in Tasks 1, 3 and 5.
3. **An awkward Class word** (spaces, a quote, `,`, an emoji, 235 characters, a case-only rename): stored and read back
   in the JSON list, carried by a rename, a key of `heldByClass`, and bound in the sort's SQL. Tests in Tasks 1, 2, 5
   and 11.
4. **A stale `p.` id**: in a Class's stored layout, in a person's layout in the browser, and in a bookmarked `sort`,
   after the property was removed or its Class unticked. The list still answers and draws; nothing is `500` or `400`
   on the children route. Tests in Tasks 10, 12 and 13.
5. **Values of an unusual stored shape**: a Number kept as an integer, a Person whose account was removed, a List's
   word since renamed, a property with an old-style internal name. Rows, cells and sorting cope; the old-style name is
   limited like any other but is no column. Tests in Tasks 10, 11 and 13.

---

# Part A: the rule, the forms, Applies To

### Task 1: The table and `PropertyScope`

**Files:**
- Create: `healdan-core/src/main/resources/healdan/db/migration/postgresql/V19__property_classes.sql` (§5.1's SQL, no
  comments beyond its two)
- Create: `healdan-core/src/main/java/com/logicaldoc/healdan/profile/PropertyScope.java`
- Test: `healdan-core/src/test/java/com/logicaldoc/healdan/profile/PropertyScopeTest.java` (extends
  `AbstractRulesTestCase`)
- Modify: `healdan-core/src/test/java/com/logicaldoc/healdan/db/PostgresMigrationsTest.java` (:34, :53, :56, :101, and
  an index assertion beside :159), `HealdanMigratorTest.java` (:61, :66, :120, :137): 18 becomes 19, the table list and
  the indexes gain `hd_property_classes`
- Modify: `healdan-core/CLAUDE.md` (Flyway's history: V19), `site/content/developer/how-healdan-extends-logicaldoc.md`
  (beside :524)

**Interfaces — Produces:**

```java
@Component public class PropertyScope {
  public static PropertyScope get();
  /** True for a built-in property, a custom one with no row, and one whose row lists docClass (blank = Default). */
  public boolean applies(String property, String docClass);
  /** The same question for many properties and one Class, with one read of the table. */
  public Set<String> hiddenFor(String docClass);          // custom property names that do NOT apply
  public List<String> classesOf(String property);         // null = every Class; may be empty (No Class)
  public Map<String, List<String>> all();                 // only properties with a row
  public String classOf(String stored);                   // blank -> the Default Class
  /** Called only by CustomProperties, inside its lock and transaction. classes null = delete the row. */
  public void set(String property, List<String> classes);
  /** Called only by ClassOptions (renameClass, removeClass) and CustomProperties (remove). */
  public void renamed(String from, String to);
  public void removedClass(String docClass);
  public void removedProperty(String property);
}
```

No cache: one `select hd_property, hd_classes from hd_property_classes` per call of `all()`, `hiddenFor` or
`classesOf`, joining the caller's transaction (`NamedParameterJdbcTemplate` over the `DataSource`, as `ClassColumns`).
Callers that ask for many rows use `hiddenFor` or `all()` once. A row whose text isn't a JSON array of strings is
treated as no row, with one warning per content (as `ClassColumns.read`).

- [ ] **Step 1: Write the failing tests** in `PropertyScopeTest`:
  - `testAPropertyWithNoRowAppliesEverywhere`: `applies("invoiceno", "Letters")`, `classesOf` null.
  - `testALimitedPropertyAppliesToItsClassesOnly`: after `set("invoiceno", List.of("Invoice"))`: true for `Invoice`,
    false for `Letters` and for `invoice` (exact word).
  - `testABuiltInPropertyAlwaysApplies`: `applies("author", "Anything")` even with a row written for it by SQL.
  - `testABlankClassIsTheDefaultClass`: Default Class set to `Invoice`; `applies("invoiceno", null)` and `""` and
    `"  "` true; Default changed to `Letters`, now false, with no write to the table.
  - `testARenameCarriesOver`, `testARenameInCaseOnly`, `testARemovedClassLeavesTheOthers`,
    `testARemovedClassCanLeaveNoClass` (`classesOf` is an empty list, `applies` false for every Class).
  - `testAwkwardClassWords`: `Rock & "Roll", 2`, an emoji, a 235-character word: set, read back equal, renamed.
  - `testSetWithNullForgetsTheRow`, `testRemovedPropertyForgetsTheRow`.
  - `testABadRowIsNoRow`: `hd_classes = 'nonsense'` by SQL gives every Class, and nothing throws.
  - `testHiddenForNamesOnlyCustomPropertiesThatDoNotApply`.
- [ ] **Step 2: Run** `mvn -pl healdan-core test -Dtest=PropertyScopeTest` — FAIL (no class).
- [ ] **Step 3: Add V19 and `PropertyScope`.** `set` upserts with `on conflict (hd_property) do update`.
- [ ] **Step 4: Update the two migration tests; run** `mvn -pl healdan-core test
  -Dtest='PropertyScopeTest,PostgresMigrationsTest,HealdanMigratorTest'` — PASS.
- [ ] **Step 5: Commit** "Properties by Class: the table and the rule".

### Task 2: Classes on a custom property (core)

**Files:**
- Modify: `healdan-core/.../admin/properties/CustomProperty.java`, `CustomProperties.java`, `ClassOptions.java`
  (beside `columns.renamed` :303 and `columns.removed` :397)
- Test: `CustomPropertiesTest.java`, `ClassOptionsTest.java` (mirror :1072 to :1130)
- Modify: `healdan-core/.../admin/properties/CLAUDE.md`

**Interfaces — Consumes:** Task 1. **Produces:**

```java
public record CustomProperty(String name, String label, PropertyKind kind, List<String> choices,
    long documentsWithValue, boolean held, List<String> classes) {}          // classes null = every Class
// CustomProperties
public static final String CLASSES_FIELD = "classes";
public CustomProperty add(String label, PropertyKind kind, List<String> choices, List<String> classes, User actor);
public CustomProperty edit(String name, String label, List<ChoiceEdit> choices, Optional<List<String>> classes, User actor);
```

`classes` on `add`: null = every Class. On `edit`: a null `Optional` = leave as is, `Optional.empty()` = every Class,
else the list. A list is refused with `FieldRefusal` on field `classes`: `REQUIRED` when empty, `INVALID` when a word
isn't in `ProfileSchema.classOptions()` or is given twice. The list is stored in the Classes' own order.
`remove` calls `scope.removedProperty(name)`. A change of classes adds a `classes` entry to `property.changed`'s
changes (the ruling above); an edit that changes nothing writes no record, as now.

- [ ] **Step 1: Failing tests.** `CustomPropertiesTest`: `testAPropertyIsAddedForChosenClasses`,
  `testAnEmptyListOfClassesIsRefused`, `testAnUnknownClassIsRefused`, `testAnEditLeavesTheClassesWhenNotGiven`,
  `testAnEditSetsEveryClassAgain`, `testAChangeOfClassesIsRecorded` (changes hold `classes` before `Every Class`,
  after `Invoice, Letters`), `testRemovingAPropertyForgetsItsClasses`, `testListAnswersEachPropertysClasses`.
  `ClassOptionsTest`: `testARenameCarriesThePropertiesClasses`, `testARemovalTakesTheClassOffEveryProperty`,
  `testARemovalCanLeaveAPropertyWithNoClass`, `testARenameThatFailsLeavesThePropertiesClasses` (the `beforeCommit`
  seam, as :1130).
- [ ] **Step 2: Run both classes** — FAIL.
- [ ] **Step 3: Implement.** Fix the other constructors of `CustomProperty` (`CustomProperties` :186, :291, :656 and
  the tests' :97, :253, :293).
- [ ] **Step 4: Run** `-Dtest='CustomPropertiesTest,ClassOptionsTest,ClassRenameTimingTest'` — PASS.
- [ ] **Step 5: Commit** "A custom property keeps the Classes it applies to".

### Task 3: Reading: forms, details and the admin's folder properties

**Files:**
- Modify: `healdan-core/.../profile/ProfileView.java` (`ProfileField` gains `List<String> classes`, `boolean hidden`;
  `forDocument`, `forNewDocument`, `forFolder`), `healdan-core/.../admin/workspace/WorkspaceAdmin.java` (:430)
- Create: `healdan-api/.../api/model/ProfileFieldPage.java`
- Modify: `healdan-api/.../api/model/ProfileFieldView.java`, `PropertyValues.java` (:235 to :254),
  `PropertiesResource.java`, `FormResource.java`, `MessageResource.java` (:537 `emailProperties`),
  `admin/WorkspaceView.java` (`FolderProperty`), `openapi.yaml` (`ProfileField` :5680, `ProfileFieldPage` :5768),
  `openapi-admin.yaml` (`FolderProperty` :10035)
- Test: `ProfileViewTest`, `PropertiesResourceTest`, `FormResourceTest`, `MessageResourceTest`,
  `AdminWorkspaceResourceTest`, `WorkspaceAdminTest`
- Modify: `healdan-api/CLAUDE.md`

**Interfaces — Produces:**

```java
// ProfileView.ProfileField: two components added last
…, List<Option> options, List<String> classes, boolean hidden)
// hidden = a custom property that does not apply to the object's Class. A hidden field's value is null,
// source null, inheritedFrom/overrides null, editable as it would be if it applied.
public String classWhenBlank(Document document);   // the folder's Class, else the Default Class
public String classWhenBlank(long folderId);
// API
public record ProfileFieldView(…, List<OptionView> options, @JsonInclude(ALWAYS) List<String> classes) {}
public record ProfileFieldPage(List<ProfileFieldView> items, int offset, int limit, Long total, String classWhenBlank) {}
public record FolderProperty(…, List<OptionView> options, @JsonInclude(ALWAYS) List<String> classes) {}
```

`ProfileView` blanks a hidden field itself, so no caller can leak one; the object's Class is the field `docclass`'s
value as that view worked it out (own or inherited), through `PropertyScope.classOf`. One `PropertyScope.all()` read
per view. `hidden` stays server-side (not in JSON): `PropertyInput` and `WorkspaceAdmin` use it. `classWhenBlank` is
`Inheritance.inheritedFrom(folderId).get(ATTR_DOCCLASS)`, which already gives the Default Class. `openapi.yaml` says
the client rule once, on `ProfileField.classes` (§5.4). `emailProperties` skips hidden fields.

- [ ] **Step 1: Failing tests.**
  - `ProfileViewTest`: `testAPropertyOfAnotherClassIsAnsweredEmpty` (value stored by SQL stays in `ld_document_ext`),
    `testItShowsAgainWhenTheClassReturns`, `testAMoveUnderAnotherClassHidesTheInheritedValue`,
    `testAValuePassesThroughAFolderItDoesNotApplyTo` (matter folder sets it, middle folder of another Class shows it
    empty, an Invoice document three levels down shows it inherited), `testAnUntickHidesAndATickShows`,
    `testABlankClassFollowsTheDefaultClass`, `testACopyKeepsAHiddenValue` (copy, then tick the Class: value shows).
  - `PropertiesResourceTest`, `FormResourceTest`: `classes` on every item (null for built-ins), `classWhenBlank`, and
    a hidden value in neither answer (`assertFalse(body.contains("INV-0042"))`).
  - `AdminWorkspaceResourceTest`: `FolderProperty.classes`, a hidden one answered empty.
  - `MessageResourceTest`: an attachment's filing doesn't carry the email's hidden value.
- [ ] **Step 2: Run** — FAIL. **Step 3: Implement**, then `mvn -pl healdan-core -DskipTests install`.
- [ ] **Step 4: Run** the six classes and `OpenApiFileTest`, `RouteCoverageTest` — PASS.
- [ ] **Step 5: Commit** "Forms and details answer only the properties of an object's Class".

### Task 4: Writing: the one check

**Files:**
- Modify: `healdan-api/.../api/PropertyInput.java` (`check` :62), `Filer.java` (:292),
  `admin/AdminFoldersResource.java` (:237 to :262)
- Test: `PropertiesResourceTest`, `FilingTest`, `EmailFilingTest`, `MessageResourceTest`, `AdminWorkspaceResourceTest`

**Interfaces — Consumes:** `ProfileField.classes`, `hidden` (Task 3), `PropertyScope.applies`.

`PropertyInput.check` works out the Class the object will have before its loop: `sent.docclass` after
`followRenames` when sent and non-null, else the `docclass` field's value, else `inherited.get(ATTR_DOCCLASS)`, each
through `PropertyScope.classOf`. In the loop, after the unchanged check (a hidden field's current value is null, so a
null or empty value sent for it is unchanged and dropped) and before `read-only`: a custom property that doesn't apply
to that Class adds `new FieldError(name, "not-for-class", "<Label> isn't a property of <Class> documents.")` (folders:
"folders"). The admin `PUT` no longer adds `NullNode` for a field that is `hidden` for the folder's Class after the
request. Save to Matter's attachments drop `not-for-class` names as they drop every refused name (already so).

- [ ] **Step 1: Failing tests.**
  - `PropertiesResourceTest`: `testAValueForAnotherClassIsRefused` (422, `fields[0].field == "invoiceno"`, code
    `not-for-class`), `testTheClassAndItsPropertyInOneRequest` (body built with a `LinkedHashMap`, property first:
    200), `testAClassChangeAwayWithItsPropertyIsRefused`, `testAnEmptyValueForAHiddenPropertyKeepsTheStoredOne`
    (send `null`, 200, the row in `ld_document_ext` unchanged), `testABlankClassUsesTheFoldersThenTheDefault`.
  - `FilingTest`, `EmailFilingTest`: a new document with a property of another Class is 422; with `docclass` and the
    property together it is filed.
  - `AdminWorkspaceResourceTest`: `testThePutLeavesAPropertyOfAnotherClassAsItIs` (stored value and its
    `hd_local_value` mark both remain), `testThePutRefusesAValueForAnotherClass`.
- [ ] **Step 2: Run** — FAIL. **Step 3: Implement.** **Step 4: Run** the five classes — PASS.
- [ ] **Step 5: Commit** "A value is refused where its property doesn't apply".

### Task 5: Counts by Class, Clear Hidden Values, the admin API

**Files:**
- Modify: `healdan-core/.../admin/properties/WordRows.java`, `CustomProperties.java`, `ChoiceRow.java`,
  `CustomProperty.java`, `admin/audit/AuditWords.java`
- Modify: `healdan-api/.../admin/AdminPropertiesResource.java`, `PropertiesView.java`, `openapi-admin.yaml`
  (`CustomProperty` :14514, `NewCustomProperty` :14600, `CustomPropertyChange` :14616, new `PropertyChoice`, new path
  after :8458)
- Test: `CustomPropertiesTest`, `AuditWordsTest`, `AdminPropertiesResourceTest` (add the route to `everyRoute()` :586)
- Modify: `healdan-core/.../admin/properties/CLAUDE.md`, `healdan-api/.../admin/CLAUDE.md`

**Interfaces — Produces:**

```java
// WordRows (package-private)
Map<String, Long> heldByClass(String attribute, String defaultClass);   // Class word -> documents + folders, Trash included
long hidden(String attribute, String word, List<String> classes, String defaultClass);   // word null = any value
Cleared clearHidden(String attribute, String word, List<String> classes, String defaultClass);
record Cleared(long documents, long folders, long inTrash) {}
// CustomProperty gains Map<String, Long> heldByClass; ChoiceRow gains long hidden
// CustomProperties
public static final String HIDDEN_CLEARED = "property.hidden-cleared";
public long clearHidden(String name, String choice, User actor) throws PersistenceException;   // the count cleared
// PropertiesView
record CustomView(String name, String label, String kind, long documents, boolean held, List<ChoiceView> choices,
    @JsonInclude(ALWAYS) List<String> classes, Map<String, Long> heldByClass) {}
record ChoiceView(String name, long documents, boolean held, long hidden) {}
record NewPropertyBody(String label, String kind, List<String> choices, List<String> classes) {}
record PropertyChangeBody(String label, List<ChoiceChange> choices, Optional<List<String>> classes) {}
// AdminPropertiesResource
@DELETE @Path("custom/hidden") PropertiesPage clearHidden(@QueryParam("name") String name, @QueryParam("choice") String choice);
```

An object's Class in these queries is `coalesce(nullif(btrim(c.ld_stringvalue), ''), :defaultClass)` over a left join
to its own `docclass` row. "Hidden" is `classes` not null and that Class not among them (every row when `classes` is
empty: bind no empty `in ()` list). `clearHidden` deletes from `ld_document_ext` and `ld_folder_ext` (shortcuts
aside, the Trash's included), deletes the matching `hd_local_value` marks, never touches `ld_version_ext`, marks the
live documents `TO_INDEX` first and evicts as `WordRows.rename` does (:291, :315). `CustomProperties.clearHidden`
runs in `change(…)`, refuses a built-in or unknown name as `find` does, an unknown `choice` with `NotFound`, does
nothing and records nothing when the count is 0, else records `property.hidden-cleared` with `changes` `values`
(before: the count, after: `0`) and, with a choice, `choice`. `AuditWords`: `"Cleared a property's hidden values"`.
`PropertyChangeBody.classes` needs Jackson to tell absent from null: use the module's `Optional` support if
`ApiJson` has it, else a `JsonNode classes` field read by hand; the YAML says "left out: unchanged; null: every
Class".

- [ ] **Step 1: Failing tests.**
  - `CustomPropertiesTest`: `testHeldByClassCountsDocumentsFoldersAndTheTrash`,
    `testHeldByClassCountsABlankClassAsTheDefault`, `testHeldByClassWithAnAwkwardWord`,
    `testAChoicesHiddenCount`, `testClearHiddenRemovesOnlyWhereItDoesNotApply` (documents, a folder, a Trash item;
    the applying ones keep theirs), `testClearHiddenRemovesTheLocalMarks`, `testClearHiddenKeepsVersions`,
    `testClearHiddenForOneChoice`, `testClearHiddenMarksDocumentsForIndexing`, `testClearHiddenIsRecorded`,
    `testClearHiddenWithNothingHiddenRecordsNothing`, `testClearHiddenForNoClassClearsEverything`,
    `testAPropertyCanBeRemovedOnceItsHiddenValuesAreCleared`.
  - `AuditWordsTest`: `property.hidden-cleared` in the sample list (:69) and the size floor raised by one.
  - `AdminPropertiesResourceTest`: `classes` and `heldByClass` on the page; `POST` and `PUT` with `classes`; a `PUT`
    without `classes` leaves them; `422` field `classes` for `[]` and an unknown word; the `DELETE` answers the page,
    `404` for an unknown name, `403` for a non-admin (through `everyRoute()`).
- [ ] **Step 2: Run** — FAIL. **Step 3: Implement**; install core. **Step 4: Run** the three classes, `OpenApiFileTest`,
  `RouteCoverageTest` — PASS.
- [ ] **Step 5: Commit** "The Admin API: where a property applies, and clearing hidden values".

### Task 6: The User app's and the helper pages' forms and details

**Files** (under `healdan-web/web`):
- Modify: `packages/shell/src/properties/propertyValues.ts`, `FieldsForm.tsx`, `PropertiesForm.tsx`,
  `packages/shell/src/details/DocumentProperties.tsx`, `packages/shell/src/queries.ts` (:122, :132),
  `packages/shell/src/pages.ts`, `apps/user/src/filing/FilingProvider.tsx` (:54, :140 to :150), `FilingForm.tsx`,
  `apps/user/src/details/DetailsPanel.tsx`, `apps/helper/src/save/NewDocumentForm.tsx`, `SavePage.tsx`,
  `apps/helper/src/properties/PropertiesPage.tsx`, `apps/helper/src/open/Details.tsx`
- Create: `packages/shell/src/properties/propertyValues.test.ts`
- Test: `FieldsForm.test.tsx`, `DocumentProperties.test.tsx`, `apps/user/src/details/EditProperties.test.tsx`,
  `filing/FilingForm.test.tsx`, `apps/helper/src/save/SavePage.test.tsx`, `properties/PropertiesPage.test.tsx`
- Modify: fixtures `packages/shell/src/test/details.ts:63`, `apps/user/src/test/fakeApi.ts:140`,
  `apps/helper/src/test/fakeApi.ts:179` (add `classes: null`, and `classWhenBlank` on the pages);
  `apps/user/CLAUDE.md`, `apps/helper/CLAUDE.md`

**Interfaces — Consumes:** `ProfileField.classes`, `ProfileFieldPage.classWhenBlank` (run `npm run generate`).
**Produces** (in `propertyValues.ts`, exported from the shell):

```ts
/** §5.4's client rule: a field is shown when it has no classes, or they hold the form's Class. */
export const appliesTo = (field: Field, docClass: string): boolean
/** The Class a form is of: the Class field's draft, or classWhenBlank while that is blank. */
export const formClass = (classDraft: string, classWhenBlank: string): string
export type FieldsPage = PageOf<S['ProfileField']> & { classWhenBlank: string }
```

`FieldsForm` and `NewDocumentForm` gain a prop `classWhenBlank: string`; each draws, checks as required
(`missingRequired`, `notNumbers`) and sends only fields that pass `appliesTo(field, formClass(…))`. A field that
leaves on a Class change drops its draft and its error; one that enters starts empty. `FilingForm.submit` runs its
checks over the shown fields only. `SavePage`: `valuesOf` and `problemsOf` take the shown fields; `editsOf(original)`
for Save as New Document copies only fields the new form shows, and `carriedEdits` likewise. `DocumentProperties`
gains `classWhenBlank` and skips a custom field that doesn't apply (the server already answers it empty; this keeps a
cached page honest after a Class change in the form).

- [ ] **Step 1: Failing tests.**
  - `propertyValues.test.ts`: `appliesTo` for null, a holding list, another list, an empty list; `formClass`.
  - `FieldsForm.test.tsx`: "shows a property only for its Class", "a field follows the Class as it is changed"
    (choose Invoice: Invoice # appears, empty), "a field that left the form is not sent" (type, change Class back,
    save: `onSubmit` values have no `invoiceno`), "a field that came in and stayed empty is not sent", "a blank Class
    uses the folder's".
  - `FilingForm.test.tsx`: a required-looking empty field of another Class doesn't block Save.
  - `SavePage.test.tsx`: Save as New Document doesn't carry a property the target's Class lacks; the carried one of
    the same Class stays.
  - `DocumentProperties.test.tsx`: a firm-added property of another Class isn't drawn.
- [ ] **Step 2: Run** the files — FAIL. **Step 3: Implement.** **Step 4: Run** them, `npm run typecheck`,
  `npm run lint` — PASS.
- [ ] **Step 5: Commit** "Forms and details follow the Class's properties".

### Task 7: The Admin app: Applies To, hidden values, the Workspace Editor

**Files** (under `healdan-web/web/apps/admin/src`):
- Modify: `properties/PropertyDialog.tsx`, `properties/CustomList.tsx`, `properties/queries.ts` (`PropertiesPath`
  gains `/v1/admin/properties/custom/hidden`, `PropertiesQuery` gains `choice`), `workspace/PropertiesPanel.tsx`,
  `strings/en-US.ts`, `test/fakeApi.ts` (:2396 `propertiesCustom`, :2426 routes)
- Create: `properties/ClearHidden.tsx`, `properties/appliesTo.ts`
- Test: `views/PropertiesView.test.tsx`, `workspace/WorkspaceEditor.test.tsx`
- Modify: `apps/admin/CLAUDE.md`

**Interfaces — Produces:**

```ts
// appliesTo.ts
export const appliesToText = (property: A['CustomProperty']): string        // "Every Class" | "Invoice, Letters" | "No Class"
export const hiddenCount = (property: A['CustomProperty']): number          // heldByClass summed over Classes not in classes
export const heldIn = (property: A['CustomProperty'], classes: string[]): number
// ClearHidden.tsx: a Confirm that sends the DELETE and resolves when the page is back
export function ClearHidden(props: { property: A['CustomProperty']; choice?: string; count: number; onClose: () => void })
```

Strings (new keys under `admin.settings.properties.property.*` and `.custom.*`; plurals as :2494):
`appliesTo` "Applies To", `everyClass` "Every Class", `onlyThese` "Only These Classes", `noClass` "No Class",
`noClassHint` "Tick a Class, or Every Class, to show this property again.", `pickAClass` "Tick at least one Class.",
`unticking` "{count} documents and folders of the Classes you unticked have a value. The values stay, hidden.",
`hiddenHolders` "{count} of them are hidden, on documents and folders this property doesn't apply to.",
`clearHidden` "Clear Hidden Values…", `clearHidden.title` "Clear Hidden Values",
`clearHidden.body` "This removes {label} from {count} documents and folders it doesn't apply to. It can't be undone.",
`clearHidden.confirm` "Clear Values".

- `PropertyDialog`: a radio pair and, under Only These Classes, a tick box per Class in `page.classes`' order (the
  dialog gains a prop `classes: A['PropertyClass'][]`). Save is off with none ticked. On Edit, `unticking` shows when
  `heldIn(property, unticked) > 0`. It sends `classes` only when changed (`null` for Every Class). A No Class property
  opens on Only These Classes with none ticked and `noClassHint`.
- `CustomList`: an Applies To column after Kind; No Class drawn with the app's attention mark.
- Removal: where the dialog shows "In use" for a choice, or `inUseOf` refuses a property's removal, and the hidden
  count (`choice.hidden`, or `hiddenCount(property)`) is above 0, add `hiddenHolders` and a `clearHidden` button that
  opens `ClearHidden`; after it the page is fresh, so the removal can be tried again.
- `PropertiesPanel`: draws and sends only properties whose `classes` is null or holds `chosenClass` (:127); its `PUT`
  body (:157) leaves the others out.

- [ ] **Step 1: Failing tests** in `PropertiesView.test.tsx`: "adds a property for chosen Classes" (the POST body's
  `classes`), "Save waits for a Class to be ticked", "says how many values unticking hides", "an edit that doesn't
  touch Applies To sends no classes", "the Applies To column" (three rows: Every Class, names, No Class), "offers to
  clear hidden values that block a removal" (the DELETE to `/custom/hidden?name=…`, then Remove works), "clears one
  choice's hidden values" (`choice=` in the query). `WorkspaceEditor.test.tsx`: "shows only the properties of the
  folder's Class", "leaves the others out of the save".
- [ ] **Step 2: Run** — FAIL. **Step 3: Implement.** **Step 4: Run** both files, `strings.test.ts`, typecheck, lint —
  PASS.
- [ ] **Step 5: Commit** "Admin app: Applies To, and clearing hidden values".

### Task 8: The helper's own windows

**Files:**
- Modify: `clients/helper/Healdan.Helper.Core/Api/Models.cs` (:197, `ProfileField` gains `List<string>? Classes`),
  `Forms/FormModel.cs` (:40, :58, and `Values`, `CanSave`, `Carry`, `Prefill`), `Forms/FormField.cs`,
  `Healdan.Helper/Windows/PropertiesForm.cs` (:47, :264: rebuild its rows when `Shown` changes)
- Test: `Healdan.Helper.Core.Tests/Forms/FormModelTests.cs`, `Forms/Forms.cs` (fixture),
  `Healdan.Helper.Tests/Windows/PropertiesFormTests.cs`
- Modify: `clients/CLAUDE.md`

**Interfaces:** `FormModel` reads `classWhenBlank` from the page when it is given the page (an `items` array alone
means none, and every field shows, as now). `Shown` becomes: `Editable || HasValue`, and
`Classes is null || Classes.Contains(formClass)`, with `formClass` the Class field's draft or `classWhenBlank`.
`Values()`, the required check in `CanSave` and `Prefill` work over fields that pass that Class test; `Carry` too.

- [ ] **Step 1: Failing tests** in `FormModelTests`: `APropertyShowsOnlyForItsClass`,
  `ShownFollowsTheClassAsItIsChanged`, `AFieldNotShownIsNotSent`, `PrefillSkipsWhatTheNewFormLacks`,
  `AnOlderServersPageShowsEveryField` (no `classes`, no `classWhenBlank`). `PropertiesFormTests`:
  `TheRowsFollowTheClass`.
- [ ] **Step 2: Run** `dotnet test clients/helper/Healdan.Helper.sln` — FAIL. **Step 3: Implement.** **Step 4: Run**
  — PASS, `ContractTests.EveryFieldReadIsInTheSchema` included.
- [ ] **Step 5: Commit** "The helper's windows follow the Class's properties".

### Task 9: Part A's browser spec and docs, then the pull request

**Files:**
- Create: `healdan-web/web/e2e/admin-property-classes.spec.ts`; modify `e2e/CLAUDE.md` (what it changes and puts
  back: a Class and a custom property it makes, removed at the end and in `afterAll`)
- Modify: `site/content/admin/settings/properties.md` (Custom Properties :75: Applies To, hidden values, Clear
  Hidden Values, No Class), `site/content/admin/clients-and-matters/index.md` and `workspace-templates/index.md`
  (folder properties follow the Class), `site/content/user/working-with-matters/properties/index.md`,
  `filing-a-document/index.md`, `user/office/saving-to-healdan/index.md`, `site/content/developer/api.md`
  (Properties :2335; `classes`, `classWhenBlank`, `not-for-class`), `developer/the-web-app.md` (:98, :1102, :1128),
  `developer/how-healdan-extends-logicaldoc.md` (the one rule and where it is asked), `developer/tests.md`,
  `developer/desktop-clients.md`
- Modify: `docs/superpowers/specs/2026-12-21-columns-by-class-design.md` (§8: a pointer to this stage's spec)

The spec (as `admin`, invented names): make Class `Spec Invoices` and a Text property `Spec Invoice No` limited to
it; file a document in a matter folder with that Class and the value `INV-0042`; see it in details; Edit Properties,
change the Class: the field leaves the form; save; details no longer show it; change the Class back: `INV-0042`
shows again; in the Admin app untick the Class, see the count of hidden values, Clear Hidden Values, remove the
property.

- [ ] **Step 1: Write the spec and the docs.** Follow `site/CLAUDE.md`'s writing rules.
- [ ] **Step 2: Run** `npm run lint` (e2e), the site's checks as `site/CLAUDE.md` gives them, then
  `docker/smoke-test.sh` — ALL PASSED, with the new spec among step 9's.
- [ ] **Step 3: Commit** "Properties by Class: the browser spec and the docs". Push and open the pull request only
  when the owner says so; its body says Part B follows and that #310 closes with it.

---

# Part B: property columns

### Task 10: A Class's property columns, and `p.` ids in its layout (core)

**Files:**
- Create: `healdan-core/.../profile/PropertyColumn.java`
- Modify: `healdan-core/.../profile/PropertyScope.java`, `admin/properties/ClassColumns.java` (`check` :216, `read`
  :240)
- Test: `PropertyScopeTest`, `ClassColumnsTest`

**Interfaces — Produces:**

```java
public record PropertyColumn(String id, String name, String label, Attribute.Type type, boolean list) {}
// id = "p." + name. In PropertyScope:
public static final String COLUMN_PREFIX = "p.";
public static boolean isColumnId(String id);                       // ^p\.[a-z0-9]+$
public List<PropertyColumn> columnsFor(String docClass);           // profile order; custom, kind known, applies, name [a-z0-9]+
```

`ClassColumns.check` gains the Class: a `p.` id passes when `columnsFor(docClass)` has it, else `INVALID` as an
unknown id. `read` drops a `p.` id not in `columnsFor(docClass)`, leaving the stored row as it is.

- [ ] **Step 1: Failing tests.** `PropertyScopeTest`: `testColumnsForListsTheClassesPropertiesInOrder`,
  `testAnOldStyleNameIsNoColumn` (an attribute `Invoice_No` added to the template by hand: limited fine, not in
  `columnsFor`), `testANoClassPropertyIsNoColumn`. `ClassColumnsTest`: `testAPropertyColumnIsTaken`,
  `testAPropertyOfAnotherClassIsRefused`, `testAnUnknownPropertyIsRefused`, `testAnUntickedPropertyIsDroppedOnRead`
  (and `select hd_columns` still holds it), `testItReturnsWhenTickedAgain`, `testARemovedPropertyIsDroppedOnRead`.
- [ ] **Step 2 to 4: Run, implement, run** `-Dtest='PropertyScopeTest,ClassColumnsTest'` — PASS.
- [ ] **Step 5: Commit** "A Class's layout takes its property columns".

### Task 11: The rows' values and the sort (core)

**Files:**
- Create: `healdan-core/.../listing/DocumentPropertyValues.java`
- Modify: `healdan-core/.../listing/ListingQuery.java`, `FolderListing.java` (`order` :594, `Select` :723)
- Test: `healdan-core/src/test/.../listing/DocumentPropertyValuesTest.java`, `FolderListingTest`, `ListingQueryTest`

**Interfaces — Produces:**

```java
@Component public class DocumentPropertyValues {
  public static DocumentPropertyValues get();
  /** Per document: name -> value (String, Double or Long, Boolean, Date, or Author for a person), for the custom
      properties that apply to that document's own Class and have a value. One query per 500 documents. */
  public Map<Long, Map<String, Object>> of(Collection<Long> docIds);
}
// ListingQuery gains a last component and a wither
public record ListingQuery(…, int offset, int limit, PropertyColumn property) {}
public ListingQuery sortedBy(PropertyColumn property, boolean descending);     // sort() is then null
```

`of` reads `ld_document_ext` for the custom names with a left join to the document's `docclass` row and to `ld_user`
(`ld_deleted = 0`), picks the column by `ld_type` (integer and double both a number; boolean `ld_intvalue = 1`; a
person through `DocumentAuthors.named`, the kept username when the account is gone), and leaves out what
`PropertyScope` hides (one `all()` read, Class through `classOf`). When `query.property()` is set, `order` joins that
property's row (alias `px`) with the condition that it applies to the document's Class (`classesOf` bound as a list;
no condition when null), and orders by its type's column (`lower(text)` for text and a List, the person's name as
`personName` does) `nulls last` in both directions, then the usual tiebreak. Page methods that take ids
(search folders) ignore `property`.

- [ ] **Step 1: Failing tests.** `DocumentPropertyValuesTest`: one test per kind (Text, Number as double, Number as
  integer, Date, Yes/No, List, Person, Person removed); `testAHiddenValueIsLeftOut`;
  `testABlankClassCountsAsTheDefault`; `testOneQueryForAPage` (`CountingDataSource`); `testBuiltInsAreNotInTheMap`.
  `FolderListingTest`: `testSortByATextProperty` both directions with an empty one last each way;
  `testSortByANumberProperty` (2 before 10), `…ADateProperty`, `…AYesNoProperty`, `…APersonProperty` (by name);
  `testAHiddenValueSortsAsEmpty`; `testAnAwkwardClassWordInTheSort`; `testFoldersStayWhereTheListKeepsThem`.
- [ ] **Step 2 to 4: Run, implement** (fix `ListingQuery`'s constructor calls, :151 to :188 and `Filters` :106),
  **run** `-Dtest='DocumentPropertyValuesTest,FolderListingTest,ListingQueryTest,DocumentExtrasTest'` — PASS; install
  core.
- [ ] **Step 5: Commit** "A folder's list reads and sorts by its documents' properties".

### Task 12: The API: the folder's answer, the rows, the sort

**Files:**
- Create: `healdan-api/.../api/model/PropertyColumnView.java`
- Modify: `FolderView.java` (+ `withPropertyColumns`), `DocumentView.java` (+ `withProperties`), `FolderResource.java`
  (:188, :205, :317 to :366), `Filters.java` (:75 to :91), `ApiViews.java`, `admin/PropertiesView.java` (`ClassView`),
  `admin/AdminPropertiesResource.java` (`pageNow` :439), `openapi.yaml` (`FolderView` :5004, `ListColumn` :5069,
  `DocumentView` :4705, `ListSort` :3687, the children route :3031), `openapi-admin.yaml` (`ListColumn` :14573,
  `PropertyClass` :14452)
- Test: `FolderResourceTest` (:344 also sets `properties` aside), `SearchResourceTest`, `ListColumnContractTest`,
  `OpenApiFileTest` (:313), `AdminPropertiesResourceTest`
- Modify: `healdan-api/CLAUDE.md` (:18)

**Interfaces — Produces:**

```java
public record PropertyColumnView(String id, String label, String type) {}      // type as ProfileField.type
// FolderView: last component  List<PropertyColumnView> propertyColumns   (always answered by GET /v1/folders/{id}; [] where none)
// DocumentView: last component  @JsonInclude(NON_NULL) Map<String, Object> properties
// ClassView: last component  List<PropertyColumnView> propertyColumns
// Filters
static Filters of(…, Clock clock, boolean propertySorts);     // a 13-argument overload keeps false for search
String propertySort();                                        // the p. id asked for, or null
```

- `ListColumn` in both files: `oneOf` the built-in enum (kept as its own schema `BuiltInListColumn`, which
  `ListColumnContractTest` and `folderColumns.test.ts` now read) and `type: string, pattern: '^p\.[a-z0-9]+$'`.
  `OpenApiFileTest.REPEATED` gains `schemas/BuiltInListColumn`.
- `ListSort` stays the enum for search; the children route gets its own parameter `FolderListSort`, `oneOf` that
  enum and the pattern, saying a `p.` id the folder doesn't offer sorts as if none were given.
- `children`: with `propertySort` set, after the folder is read, find it in
  `PropertyScope.columnsFor(<the folder's Class by listColumns' rule>)`; found, `query.sortedBy(column, descending)`;
  not found, or a search folder, the default order. Rows: `DocumentPropertyValues.of(page ids)` once, each document
  `withProperties(map or empty map)`; search-folder rows carry none (null).
- A value in JSON: text and a List's word a string, a number, a boolean, a date as `DocumentView`'s dates, a person
  `AuthorRef`.

- [ ] **Step 1: Failing tests.** `FolderResourceTest`: `testAFolderAnswersItsClassesPropertyColumns`,
  `testAFolderOutsideAMatterAnswersNone`, `testPropertyColumnsWithoutALayout`, `testRowsCarryTheirOwnClassesValues`
  (a letter in an Invoices folder has no `invoiceno`), `testAHiddenValueIsInNoRow`, `testAValueOfEachKind`,
  `testSortByAProperty`, `testAStalePropertySortGivesTheUsualOrder` (200, order equal to no `sort`),
  `testASearchFoldersRowsCarryNone`. `SearchResourceTest`: `testAPropertySortIsRefused` (400).
  `AdminPropertiesResourceTest`: `propertyColumns` on each Class; the columns `PUT` takes `p.invoiceno` and refuses
  `p.nosuch` (422).
- [ ] **Step 2 to 4: Run, implement, run** those and `ListColumnContractTest`, `OpenApiFileTest`, `RouteCoverageTest`,
  `ContractTest` — PASS.
- [ ] **Step 5: Commit** "The API answers a folder's property columns, values and sort".

### Task 13: The User app's columns

**Files** (under `healdan-web/web`):
- Modify: `packages/shell/src/lists/folderColumns.ts` (+ its test's schema line: `BuiltInListColumn`),
  `apps/user/src/views/listColumns.tsx`, `useListColumns.tsx`, `useListing.ts` (:24 to :35), `FolderView.tsx`
  (:47 to :134), `apps/user/src/router.tsx` (:68 to :84), `packages/ui/src/components/ColumnsChooser.tsx`,
  `ColumnsPanel.tsx`, `packages/ui/src/strings/en-US.ts`
- Create: `apps/user/src/views/propertyColumns.tsx`
- Test: `propertyColumns.test.tsx` (new), `useListColumns.test.tsx`, `listColumns.test.tsx`, `FolderView.test.tsx`,
  `useListing.test.tsx`, `ColumnsChooser.test.tsx`, `apps/user/src/views/columnLayouts.test.ts`
- Modify: `apps/user/CLAUDE.md`, `healdan-web/CLAUDE.md`

**Interfaces — Produces:**

```ts
// propertyColumns.tsx
export type PropertyColumn = S['FolderView']['propertyColumns'][number]
export const isPropertySort = (value: unknown): value is `p.${string}`       // /^p\.[a-z0-9]+$/
export const propertyColumn = (column: PropertyColumn): TableColumn<ListRow> // allowsSorting, newestFirst for a date, end-aligned number
// useDocumentListColumns' options gain  properties?: PropertyColumn[]
// ColumnsChooserProps.offered items gain an optional  group?: string  (a heading above the first item of each group in More Columns)
```

A cell reads `row.item.properties?.[name]` on a document row and is empty on a folder row (C9): a date as the list's
dates, a boolean `details.yes` / `details.no`, a number plain, a person `displayName`, text in `TextCell`. Property
columns are offered after the built-in ones, under a heading "Properties" (`columns.properties`). `SortColumn` for a
folder becomes the built-in keys or a `p.` id: `foldersRoute.validateSearch` keeps one that passes `isPropertySort`,
`useListing` sends it, and `FolderView` shows the sort arrow only when the folder offers that column. `FOLDER_COLUMN_IDS`
stays the built-in list; `classLayout` (:26) keeps a `p.` id the folder's `propertyColumns` has.

- [ ] **Step 1: Failing tests.** `propertyColumns.test.tsx`: a cell per kind; a folder row is empty; `isPropertySort`.
  `useListColumns.test.tsx`: "offers the folder's properties after the built-in columns", "a Class's layout with a
  property column", "a stored property column the folder doesn't offer is skipped and kept". `FolderView.test.tsx`:
  "sorts by a property" (the request's `sort=p.invoiceno`), "a property sort in the address the folder doesn't
  offer draws the list unsorted". `ColumnsChooser.test.tsx`: "names a group in More Columns".
  `columnLayouts.test.ts`: under the `folder` key a property column shows only where offered.
- [ ] **Step 2 to 4: Run, implement, run** those, typecheck, lint — PASS.
- [ ] **Step 5: Commit** "The User app: property columns in a folder's list".

### Task 14: The Admin app's List Columns

**Files:** `healdan-web/web/apps/admin/src/properties/ListColumns.tsx` (:67 to :73, :172 to :183),
`strings/en-US.ts`, `test/fakeApi.ts` (:2380); test `properties/ListColumns.test.tsx`; `apps/admin/CLAUDE.md`.

`offered` for the chosen Class is `folderColumnNames()` then its `propertyColumns` with
`group: "Properties of {class}"` (`admin.settings.properties.columns.propertiesOf`). `nameOf` and the preview name a
`p.` id by its label. The Class table's count counts them.

- [ ] **Step 1: Failing tests**: "offers a Class its properties under their heading", "saves a property column"
  (the PUT's `columns` holds `p.invoiceno`), "the preview names it by its label", "another Class isn't offered it".
- [ ] **Step 2 to 4: Run, implement, run**, typecheck, lint — PASS.
- [ ] **Step 5: Commit** "Admin app: a Class's properties in List Columns".

### Task 15: Part B's browser spec and docs, then the pull request

**Files:**
- Modify: `healdan-web/web/e2e/admin-property-classes.spec.ts` (a second test), `e2e/CLAUDE.md`
- Modify: `site/content/admin/settings/properties.md` (:102 and :166, the two "no column" places; List Columns
  :127), `site/content/user/getting-started/getting-around/index.md` (The List's Columns :96), `developer/api.md`
  (Listing a Folder :502, `propertyColumns`, `properties`, the sort; Properties :2387), `developer/the-web-app.md`
  (:776 to :874), `developer/how-healdan-extends-logicaldoc.md`, `developer/tests.md`
- Modify: `docs/ROADMAP.md` if it names #310 or list columns as open

The second test: with Part A's Class and property, add the property's column to the Class in List Columns; open the
folder as `webuser`; see the column and `INV-0042`; file a second document with `INV-0007`; sort by the column both
ways; change the first document's Class and see its cell empty and last; change it back.

- [ ] **Step 1: Write the test and the docs.**
- [ ] **Step 2: Run** lint, the site's checks, `docker/smoke-test.sh` — ALL PASSED.
- [ ] **Step 3: Commit** "Property columns: the browser spec and the docs". Push and open the pull request only when
  the owner says so; its body closes Healdan-Project/healdan#310 and says what stage three keeps (filters, search
  and search-folder rules, with #308).
