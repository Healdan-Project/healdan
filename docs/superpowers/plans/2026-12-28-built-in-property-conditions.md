# Built-In Property Conditions and Emails-Only Properties Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** A search folder's rule can hold conditions on Healdan's own properties (Author, an email's Subject and others), and an email's properties belong to emails only, by one rule on the server.

**Architecture:** `ProfileSchema` names the email properties and says what an email is; `ProfileView`, `PropertySql` and the Built In tab go by it. `PropertyScope` gains a list of properties for rules alone, which `SearchFolderService` and a new admin route read; the User app's lists don't change. The dialog groups that list.

**Tech Stack:** Java 25, Spring JDBC, PostgreSQL 18, JAX-RS (CXF), React, TypeScript, Vitest, Playwright, Hugo.

**Spec:** `docs/superpowers/specs/2026-12-28-built-in-property-conditions-design.md`

## Global Constraints

- No upstream (`logicaldoc-*`) file is edited, and there is no Flyway script.
- A document is an email when `ld_document.ld_type` is `eml` or `msg`, in any case. Never its name, never its Class.
- An email value on another document is hidden, never deleted.
- A condition on an email property is met only by an email, Has No Value included.
- `PropertyScope.columns()`, `offeredFor`, `allOffered`, `columnsFor` and `GET /v1/properties/columns` don't change.
- Sent and Received count days in the server's time zone. Custom dates stay in UTC.
- A rule can name: `author`, `typist`, `comments`, `legacydocnum`, `emailfrom`, `emailto`, `emailcc`, `emailsubject`, `emailsent`, `emailreceived`, and the custom properties its Class offers. Never `client`, `matter`, `docclass`, `docsubclass` or `emailmessageid`.
- Existing rules read, save and list as before.
- Shared UI goes in `@healdan/ui` or `@healdan/shell`, never copied into an app.
- New source files open with the SPDX header, year 2026. Java has no literal non-ASCII characters.
- Docs, tests and examples use invented data.

## Review Focus

1. An email whose new version is a PDF: its From and Subject vanish from the details, and it leaves a folder by Subject. (Tasks 1, 2.)
2. A subject of whitespace alone counts as no subject. (Task 2.)
3. An email renamed so that its name has no extension is still an email. (Task 2.)
4. A subject text with `%` or `_` in it finds those characters, not anything. (Task 2.)
5. Changing a rule's Class keeps its built-in conditions and asks nothing about them. (Task 5.)

## Running the Tests

This Mac has no Maven, so Maven runs in a container, with a repository volume of this branch's own:

```bash
docker run --rm -v healdan-m2:/from:ro -v healdan-m2-builtin:/to alpine cp -a /from/. /to/
docker/tests/test-db.sh start
cat > "$SCRATCH/hmvn" <<'E'
#!/bin/sh
exec docker run --rm --network healdan-test -e HEALDAN_TEST_DB_URL=jdbc:postgresql://healdan-test-db:5432/ \
  -v "$(git rev-parse --show-toplevel)":/src -w /src -v healdan-m2-builtin:/root/.m2/repository \
  -v "$(git rev-parse --show-toplevel)/docker/maven-settings.xml":/root/.m2/settings.xml:ro \
  maven:3.9-eclipse-temurin-25 sh -c 'touch /root/logicaldoc-dev.properties && exec mvn -B -ntp "$@"' mvn "$@"
E
chmod +x "$SCRATCH/hmvn"
"$SCRATCH/hmvn" -Dhealdan.web.skip=true -DskipTests install
```

`SCRATCH` is a scratch folder outside the repository, and `hmvn` below is that script. Web commands run in `healdan-web/web`, after `npm ci` and `npm run generate`.

Java paths below are under `healdan-core/src/main/java/com/logicaldoc/healdan/` (tests: `src/test/...`), or `healdan-api`'s `.../healdan/api/` where it says API.

---

### Task 1: Core: Emails Only

**Files:**
- Modify: `profile/ProfileSchema.java`, `profile/ProfileView.java`, `admin/properties/BuiltInProperty.java`, `admin/properties/CustomProperties.java` (`builtIn()`)
- Test: `profile/ProfileViewTest.java`, `admin/properties/CustomPropertiesTest.java`

**Interfaces:**
- Produces, on `ProfileSchema`:
  - `static boolean isEmailOnly(String name)`: the seven email properties, Message-ID among them.
  - `static boolean isMoment(String name)`: `emailsent` and `emailreceived`.
  - `static boolean isEmail(String fileType)`: by `HealdanConstants.EMAIL_EXTENSIONS`, in any case; false for null.
- Produces: `BuiltInProperty(String name, String label, String source, boolean emailsOnly)`.

- [ ] **Step 1: Write the failing tests** in `ProfileViewTest`, with its `create`, `update`, `reload`, `field` and `EMAIL`:

```java
@Test
public void testAnEmailValueShowsOnAnEmailOnly() throws Exception {
	Document letter = create(documents, "letter.txt", Map.of(HealdanConstants.ATTR_EMAILSUBJECT, "Lease"));
	ProfileField hidden = field(ProfileView.get().forDocument(reload(letter)), HealdanConstants.ATTR_EMAILSUBJECT);
	assertTrue(hidden.hidden());
	assertNull(hidden.value());
	assertNull(hidden.source());
	assertNull(hidden.classes());
	assertFalse(hidden.editable());
	// It's kept, and shows again once the file is an email, in any case
	assertEquals("Lease", reload(letter).getValue(HealdanConstants.ATTR_EMAILSUBJECT));
	Document email = reload(letter);
	email.setType("MSG");
	assertEquals("Lease",
			field(ProfileView.get().forDocument(email), HealdanConstants.ATTR_EMAILSUBJECT).value());
}
```

  Add `testAnEmailValueIsHiddenWhateverIsLimited`: the same first three assertions while a custom property is limited to a Class (`invoiceNumber()`), and with none limited, as `scoped` returns early then. In `CustomPropertiesTest`, beside the assertions on sources, assert that the names with `emailsOnly()` are exactly the seven.
- [ ] **Step 2: Run and see them fail.** `hmvn -pl healdan-core test -Dtest='ProfileViewTest,CustomPropertiesTest'`. Expected: they don't compile.
- [ ] **Step 3: Implement.** `isEmailOnly` replaces `ProfileView.FROM_MESSAGE`. `forDocument` empties each email-only field when `!ProfileSchema.isEmail(document.getType())`, as `limitedTo` empties one of another Class, with `classes` null and `hidden` true. `forNewDocument` and `forFolder` don't change. Update the javadoc of `ProfileView`, `ProfileField.hidden` and `ProfileSchema`.
- [ ] **Step 4: Run again.** Expected: 0 failures.
- [ ] **Step 5: Install and commit.** `hmvn -pl healdan-core -DskipTests install`; "An email's properties show on emails only"

### Task 2: Core: The SQL of an Email's Condition

**Files:**
- Modify: `listing/PropertySql.java`, `listing/PropertyFilter.java` (javadoc of `from`: the days are UTC's, but for Sent and Received)
- Test: `listing/PropertySqlTest.java`

**Interfaces:**
- Consumes: `ProfileSchema.isEmailOnly`, `isMoment`.
- Produces: `public static Condition condition(PropertyFilter filter, String docAlias, String joinAlias, MapSqlParameterSource params, Map<String, List<String>> limited, ZoneId zone)`. The two public overloads there now call it with `ZoneId.systemDefault()`.

- [ ] **Step 1: Write the failing tests** in `PropertySqlTest`. Two helpers: `builtIn(String name, Attribute.Type type)` gives `new PropertyColumn("p." + name, name, name, type, false)`; `type(long docId, String type)` updates `ld_document.ld_type`. `kept` gains an overload that takes a `ZoneId`.

```java
@Test
public void testAnEmailPropertysConditionTakesEmailsOnly() throws Exception {
	PropertyColumn subject = builtIn(HealdanConstants.ATTR_EMAILSUBJECT, Attribute.Type.STRING);
	type(d1, "eml");
	type(d2, "MSG");
	type(d3, "pdf");
	value(d1, subject, "ld_stringvalue", "Matter Intake: 100% new_client");
	value(d2, subject, "ld_stringvalue", " \t");
	value(d3, subject, "ld_stringvalue", "Matter Intake: old");
	assertKept(List.of(d1), PropertyFilter.text(subject, "matter intake:"));
	// A blank subject is none, and a document that isn't an email is never listed
	assertKept(List.of(d2), PropertyFilter.noText(subject));
	assertKept(List.of(d1), PropertyFilter.text(subject, "100% new_"));
	assertKept(List.of(), PropertyFilter.text(subject, "100_ new%"));
	// By its type, whatever its name
	jdbc.update("update ld_document set ld_filename = 'Intake' where ld_id = ?", d1);
	assertKept(List.of(d1), PropertyFilter.text(subject, "matter intake:"));
}

@Test
public void testTheDaysOfSentAreTheZonesOwn() throws Exception {
	PropertyColumn sent = builtIn(HealdanConstants.ATTR_EMAILSENT, Attribute.Type.DATE);
	for (long id : List.of(d1, d2, d3, d4))
		type(id, "eml");
	// The clocks go forward in New York on March 8, 2026, so the day has 23 hours
	date(d1, sent, "2026-03-08T04:59:59Z");
	date(d2, sent, "2026-03-08T05:00:00Z");
	date(d3, sent, "2026-03-09T03:59:59Z");
	date(d4, sent, "2026-03-09T04:00:00Z");
	LocalDate day = LocalDate.of(2026, 3, 8);
	assertEquals(List.of(d2, d3), kept(ZoneId.of("America/New_York"), PropertyFilter.days(sent, day, day)));
	assertEquals(List.of(d1, d2), kept(ZoneOffset.UTC, PropertyFilter.days(sent, day, day)));
	// Tokyo's March 9 starts at 15:00 UTC on the 8th
	assertEquals(List.of(d3, d4), kept(ZoneId.of("Asia/Tokyo"), PropertyFilter.days(sent, day.plusDays(1), null)));
}
```

  Also `testACustomDatesDaysStayUtcs`: the `Due` part of `testEachKindsCondition`, through `kept` with `America/New_York`, keeps `d2, d3`. And `testAnAuthorsCondition`: `author` (`USER`) by username and None, on documents of any type.
- [ ] **Step 2: Run and see them fail.** `hmvn -pl healdan-core test -Dtest=PropertySqlTest`
- [ ] **Step 3: Implement.** For an email-only property, `where` is `(lower(<docAlias>.ld_type) in (:<joinAlias>emails) and <the condition>)`, bound to `HealdanConstants.EMAIL_EXTENSIONS`; every parameter still starts with `joinAlias`. `startOf` takes a zone: the one given for `isMoment`, UTC for any other. The package-private overload `FolderListing` uses keeps UTC, as it only sees custom properties.
- [ ] **Step 4: Run again**, with `PropertyFilterTest,PropertyCountsTest,FolderListingTest`. Expected: 0 failures.
- [ ] **Step 5: Install and commit.** "A condition on an email's property takes emails only, and counts Sent's days in the server's zone"

### Task 3: Core: The Properties a Rule Can Name

**Files:**
- Create: `profile/RuleProperty.java`
- Modify: `profile/PropertyScope.java`, `searchfolder/SearchFolderService.java`, `healdan-core/CLAUDE.md` (the two `PropertyScope` and search folder paragraphs)
- Test: `profile/PropertyScopeTest.java`, `searchfolder/RuleConditionsTest.java`, `searchfolder/SearchFolderServiceTest.java`

**Interfaces:**
- Consumes: Task 1's `ProfileSchema` methods, Task 2's `PropertySql.condition` with a zone.
- Produces:
  - `record RuleProperty(PropertyColumn column, List<String> classes, boolean builtIn, boolean emailsOnly)`; `classes` null for every Class, always null for a built-in one.
  - `PropertyScope.forRule(String docClass, boolean emails)` → `List<RuleProperty>`: what a rule of that Class can name (`docClass` null for none); `emails` false leaves out the emails-only ones.
  - `PropertyScope.forAnyRule()` → `List<RuleProperty>`: the same for any Class and Kind, custom ones as `allOffered` gives them.
  - Both in this order: built-in, emails only, custom; each part in the profile's order. A built-in one that's hidden in the profile, or gone from it, is left out.
  - `SearchFolderService`: package-private `ZoneId zone()`, `ZoneId.systemDefault()`, for tests to override as they do `load`.

- [ ] **Step 1: Write the failing tests.** `PropertyScopeTest`, with the names of `column().name()`:

```java
assertEquals(List.of("author", "typist", "comments", "legacydocnum", "emailfrom", "emailto", "emailcc",
		"emailsubject", "emailsent", "emailreceived"), names(scope.forRule(null, true)));
assertEquals(List.of("author", "typist", "comments", "legacydocnum"), names(scope.forRule(null, false)));
```

  - `testARuleIsOfferedItsClassesCustomProperties`: after the built-in ones, `forRule("Invoice", true)` ends with the every-Class and Invoice's properties; `forRule(null, true)` with the every-Class ones; `forAnyRule()` with all but one of No Class.
  - `testBuiltInPropertiesStayOutOfTheLists`: none of the ten is in `offeredFor`, `allOffered` or `columnsFor`.

  `RuleConditionsTest`, each through `list` or `evaluate`:
  - `testAnAuthorCondition`, `testACommentsCondition`, `testALegacyNumberCondition`, `testASubjectCondition`, and one for `Sent` in a zone set by overriding `zone()`.
  - `testAnEmailConditionWithEachKind`: with `ALL` and `EMAILS` it lists the email; a rule stored with `DOCUMENTS` lists nothing and logs (`assertNothing`).
  - `testABuiltInAndACustomConditionTogether`: only the document that meets both.
  - `testAnEmailWhoseNewVersionIsNoEmailLeavesTheFolder`: `ld_type` changed from `eml` to `pdf`.

  `SearchFolderServiceTest`:
  - `testABuiltInConditionSavesWithAnyClass`: with no Class and with one; and a copy into a new matter keeps it.
  - `testAnEmailConditionIsRefusedWithDocumentsNotEmails`: a `FieldRefusal` on `rule.conditions[0].property`, code `NotOffered.CODE`, saying "Subject is a property of emails only. Choose another Kind, or remove the condition."
  - `testOtherBuiltInPropertiesAreRefused`: `client`, `matter`, `docclass`, `docsubclass`, `emailmessageid`, saying "Client can't be in a rule's conditions. Remove the condition." with each one's label.
- [ ] **Step 2: Run and see them fail.** `hmvn -pl healdan-core test -Dtest='PropertyScopeTest,RuleConditionsTest,SearchFolderServiceTest'`
- [ ] **Step 3: Implement.** `offered(rule)` and `checkConditions` both take their properties from `forRule(rule.docClass(), rule.kind() != Kind.DOCUMENTS)`. The ten names are one constant in `ProfileSchema`. Existing refusals keep their words for custom properties.
- [ ] **Step 4: Run again**, with `CustomPropertiesTest,SearchFolderRuleDAOTest,WorkspaceAdminTest`. Expected: 0 failures.
- [ ] **Step 5: Install and commit.** "A search folder's rule can name Healdan's own properties"

### Task 4: The API

**Files:**
- Modify (API): `admin/AdminSearchFoldersResource.java`, `admin/RuleConditions.java` (javadoc), `admin/PropertiesView.java` (`BuiltInView`), `healdan-api/src/main/resources/healdan/api/openapi-admin.yaml`, `openapi.yaml` (descriptions), `healdan-api/CLAUDE.md`, `admin/CLAUDE.md`
- Test (API): `admin/AdminWorkspaceResourceTest.java`, `admin/AdminPropertiesResourceTest.java`, `PropertiesResourceTest.java`, `PropertyColumnsResourceTest.java`, and what `ContractTest` and `RouteCoverageTest` ask of a new route

**Interfaces:**
- Consumes: `PropertyScope.forAnyRule()`, `BuiltInProperty.emailsOnly()`.
- Produces:
  - `GET /v1/admin/search-folders/properties` (operation `adminListRuleProperties`, tag Matters) → `RuleProperties`: `{ properties: RuleProperty[] }`.
  - Schema `RuleProperty`: `id`, `label`, `type`, `list` and `classes` as `PropertyColumn` has them, plus `builtIn` and `emailsOnly`, both required booleans.
  - `BuiltInProperty` gains the required boolean `emailsOnly`.

- [ ] **Step 1: Write the failing tests.**
  - `testTheRuleProperties`: the ten built-in ones first, in Task 3's order; `p.author` is `{type: user, list: false, builtIn: true, emailsOnly: false}`; `p.emailsubject` has `emailsOnly: true` and no `classes`; a custom one limited to Invoice has `classes: ["Invoice"]`, `builtIn: false`. A clerk gets `403`.
  - `testARulesBuiltInConditions`: `PATCH` a rule with `{"property":"p.author","values":["<username>"]}` and `{"property":"p.emailsubject","text":"Matter Intake:"}`; the answer has their labels and types, and the Author's `people`.
  - `testAnEmailConditionWithDocumentsNotEmails`: `422 validation`, field `rule.conditions[0].property`.
  - `AdminPropertiesResourceTest`: `emailsOnly` on the page, true for seven.
  - `PropertiesResourceTest`: a `.txt` with a stored `emailsubject` answers the field with `value: null` and `source: null`; `ld_document_ext` still holds it.
  - `PropertyColumnsResourceTest`: no built-in id in the answer, with `all=true` and without.
- [ ] **Step 2: Run and see them fail.** `hmvn -pl healdan-api test -Dtest='AdminWorkspaceResourceTest,AdminPropertiesResourceTest,PropertiesResourceTest,PropertyColumnsResourceTest'`
- [ ] **Step 3: Implement**, with the descriptions of `SearchFolderCondition` and `SearchFolderConditionChange` saying: a custom or built-in property; an email property's condition is met by emails only; Sent's and Received's days are the server's time zone's.
- [ ] **Step 4: Run again**, with `ContractTest,RouteCoverageTest,OpenApiFileTest,AdminRoutesTest,ListColumnContractTest`. Expected: 0 failures.
- [ ] **Step 5: Commit.** "The admin API lists the properties a rule can name"

### Task 5: The Admin App

**Files** (under `healdan-web/web/`):
- Modify: `packages/ui/src/components/Fields.tsx` (`SelectField`), `apps/admin/src/workspace/{conditions.ts,RuleConditions.tsx,SearchFolderPanel.tsx,queries.ts}`, `apps/admin/src/properties/BuiltInList.tsx`, `apps/admin/src/strings/en-US.ts`, `apps/admin/src/test/fakeApi.ts`, `apps/admin/CLAUDE.md`
- Test: `packages/ui/src/components/Fields.test.tsx`, `apps/admin/src/workspace/{RuleConditions,WorkspaceEditor}.test.tsx`, the Built In tab's test

**Interfaces:**
- Consumes: Task 4's route and schemas.
- Produces:
  - `SelectField`'s options gain `group?: string`: neighbouring options with the same group are drawn in one `<optgroup label={group}>`; those with none are drawn as now.
  - `RuleProperty = A['RuleProperty'] & { options?: string[] }`.
  - `offeredBy(properties: readonly RuleProperty[], docClass: string, kind: Rule['kind']): RuleProperty[]`; `RuleConditions` gains the prop `kind`.
  - `useRuleProperties(enabled?)` replaces `usePropertyColumns` in `queries.ts`.

**Strings** (exact):

| Key | Text |
|---|---|
| `admin.searchFolder.group.builtIn` | Built In |
| `admin.searchFolder.group.emailsOnly` | Emails Only |
| `admin.searchFolder.group.custom` | Custom |
| `admin.searchFolder.offeredEvery` (changed) | Built-in properties can always be used. With no Class chosen, custom ones have to be of every Class. |
| `admin.searchFolder.offeredClass` (changed) | Built-in properties can always be used, and the custom ones of every Class and of {class}. |
| `admin.searchFolder.emailsOnly` | Only emails can meet this condition. |
| `admin.searchFolder.notOfKind` | {property} is a property of emails only. Remove the condition, or choose another Kind. |
| `admin.searchFolder.dropKindTitle` | Change the Kind? |
| `admin.searchFolder.dropKindConfirm` | Change Kind |
| `admin.searchFolder.dropKindConditions` | Changing the Kind removes the conditions on {properties}, which only emails have. |
| `admin.searchFolder.noneLeft` (changed) | No other property applies to this Class and Kind. A custom property's Classes are set in Settings → Properties. |
| `admin.settings.properties.builtIn.emailsOnly` | Emails Only |

- [ ] **Step 1: Write the failing tests.**
  - `Fields.test.tsx`: two groups and an ungrouped option give two `optgroup`s with those labels, and choosing in one calls `onChange` with its value.
  - `RuleConditions.test.tsx`:
    - with no Class the `optgroup`s are Built In (Author, Typist, Comments, Legacy doc #), Emails Only (From, To, CC, Subject, Sent, Received) and Custom, and a group with nothing left isn't drawn;
    - with the Kind `documents` there is no Emails Only group;
    - a Subject condition says "Only emails can meet this condition." with the Kind `all`, and not with `emails`;
    - Author takes a person through **Add a Person**; Subject sends `{ property: 'p.emailsubject', text: 'Matter Intake:' }`;
    - the new `noneLeft` words, with every property offered in use.
  - `WorkspaceEditor.test.tsx`:
    - changing the Kind to Documents, Not Emails with a Subject condition asks "Change the Kind?"; **Cancel** keeps the Kind and the condition, **Change Kind** drops the condition and keeps an Author one;
    - changing the Class with only built-in conditions asks nothing and keeps them.
  - The Built In tab: the seven rows, and no others, say Emails Only.
- [ ] **Step 2: Run and see them fail.** `npx vitest run packages/ui/src/components apps/admin/src/workspace apps/admin/src/views apps/admin/src/properties`
- [ ] **Step 3: Implement.** `RuleFields` generalises its one question over the Class to one over either change, holding what is asked and what it would drop. `ruleOf` passes the Kind to `offeredBy`. In the Built In tab the words follow the property's name, in the secondary text colour. In `fakeApi.ts`, the default route answers the ten built-in properties and `ruleRoutes()` adds the custom ones.
- [ ] **Step 4: Run everything.** `npm run typecheck && npm run lint && npm test`. Expected: all pass, axe's checks included.
- [ ] **Step 5: Commit.** "The search folder dialog offers Healdan's own properties, in groups"

### Task 6: The Browser Test and the Docs

**Files:**
- Create: `healdan-web/web/e2e/admin-search-folders.spec.ts`
- Modify: `healdan-web/web/e2e/CLAUDE.md` if it lists the specs; `site/content/admin/top-level-folders.md`, `site/content/admin/settings/properties.md`, `site/content/user/working-with-matters/properties/index.md`, `site/content/user/finding-documents/search-folders.md`, `site/content/install/configuration.md`, `site/content/developer/{api,tests,how-healdan-extends-logicaldoc}.md`, `.env.example`; `docs/ROADMAP.md`; the spec's status; `clients/helper/Healdan.Helper.Core.Tests/Browse/DocumentDetailsTests.cs`

- [ ] **Step 1: Write the browser test**, built as `admin-property-classes.spec.ts` is (its own names, its own folder in matter 1.1, all of it removed afterwards). It files, through the API as `webuser`, an `.eml` with the subject `Matter Intake: <run>`, one with another subject, and a text file. The admin makes in the dialog:
  1. "Intake <run>", At Any Time, Subject contains `Matter Intake: <run>`: `webuser` opens it and sees the first email alone.
  2. "By Author <run>", At Any Time, Author is `webuser`, and Comments contains the run's word, which only the text file has: `webuser` sees the text file alone.

  It also changes the first one's Kind to Documents, Not Emails in the dialog, reads the question and cancels.
- [ ] **Step 2: Run it on a stack built from this branch**, in Chromium and WebKit, as `healdan-web/web/e2e/CLAUDE.md` says. Expected: it passes, and the stack is left as it was.
- [ ] **Step 3: Add the helper's test:** an `emailsubject` whose value is null gives no row. It should pass at once, as the helper leaves out a field with no value.
- [ ] **Step 4: Write the docs**, by `site/CLAUDE.md`'s rules:
  - Top-Level Folders: the built-in properties and their conditions; emails only; the Kind; days of Sent and Received by the server's time zone, and what changing `TZ` does to existing rules; conditions go by what an email held when it was filed.
  - Admin Properties: Emails Only on the Built In tab; a value on another document is hidden and kept.
  - User Properties: email details show on emails only. User Search Folders: an example by Author and one by Subject.
  - Configuration: `TZ` is the time zone the server uses, which the days of an email's Sent and Received go by in search folders; set it to the firm's.
  - Roadmap: the glossary's and the plan's rows on search folders. Spec: "built", with the date.
- [ ] **Step 5: Check the site.** Run `check-site-sources.py` and the build as `site/CLAUDE.md` says. Expected: no error.
- [ ] **Step 6: Commit.** "Test and document conditions on built-in properties"

### Task 7: The Whole, and the Pull Request

- [ ] **Step 1: Run the suites whole:** `hmvn -pl healdan-core test`, then `hmvn -pl healdan-core -DskipTests install` and `hmvn -pl healdan-api test`. Expected: 0 failures. Both take long, so run them in the background.
- [ ] **Step 2: Run the source checks** that `build-logicaldoc.yml` starts with. Expected: all pass.
- [ ] **Step 3: Review the whole branch** against the spec, with a fresh reviewer, and fix what's real.
- [ ] **Step 4: Ask the owner before pushing.** The PR targets `master`, closes #452 and #453, and says what was tested. After it's open, comment on #308 with what this did and what's left.
- [ ] **Step 5: Clean up:** remove the volume `healdan-m2-builtin` and the test stack.
