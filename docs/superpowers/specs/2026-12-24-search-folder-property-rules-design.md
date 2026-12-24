# Search Folders: Conditions by Property, and an Optional Window: Design

Date: 2026-12-24. Status: approved 2026-12-24, built.

Stage three of custom properties, piece three, and the first step of Healdan-Project/healdan#308. It follows the property
filters of a folder's list (`2026-12-22-property-filters-design.md`, "the filter design" here) and of a search
(`2026-12-23-property-search-filters-design.md`), and the search folder of M1 (`2026-10-17-m1-move-in-design.md` §5.4).

## 1. Intent

A search folder lists its matter's documents by one rule of five fields: changed within N days, by anyone or by whoever
opens it, of a kind, a Class and a Subclass. It can't say "every invoice in this matter that isn't paid": it has no
condition on a custom property, and the window is required. This piece adds conditions by custom property to the rule
and makes the window optional, so a firm can keep such a list in every matter, from its templates.

## 2. Goals, Non-Goals, Anti-Goals

**Goals**

- A rule holds up to ten conditions, each on one custom property, in the forms the filters have.
- A rule needs no window.
- A rule that names the Default Class matches a document with no Class stored, as the Class filter does since #444.
- A rule never goes stale: what it names can't be taken away under it.

**Non-goals**

- The rest of #308: words, file type, Author, dates other than the window, several Classes, part of the matter, the
  rule's own order, checked-out, and making a search folder in the User app.
- A date condition counted from the day the folder is opened ("due in the next 30 days"). Later.
- Either/or between conditions, and "not".
- Property filter rows in a search folder's Filters panel. Its list keeps the columns and sort of #446.
- The blank-Class rule in the Class column, the sort by Class and the Admin app's counts.

**Anti-goals**

- A folder that shows more than its rule says, because something the rule named is gone.
- A condition applied after the limit of 1,000, so that a large matter's list silently misses documents.
- Moving the rules that exist. They read and behave as before.

## 3. The Owner's Decisions

1. **Scope:** conditions by property, the window optional, the blank-Class rule. Admins make the rule in the Admin app.
2. **A stale rule is refused, not mended:** a property can't be removed, or a Class unticked from it, while a search
   folder's rule names it.
3. **The editor** as drawn (§6), with these calls: "Only Changes by Whoever Opens It" needs a window; conditions are the
   filter rows' forms, ten at most, all to be met; the properties offered follow the rule's Class; dates are fixed days;
   with no window the list is still newest change first.
4. **Approach A** (§7): conditions in a table of their own, checked in the folder's own query.

## 4. The Rule

### 4.1 The Window

`days` may be absent: the rule then takes every document of the matter, whenever it changed. `onlyMine` needs a window,
as it is about the changes in it: a rule with `onlyMine` and no `days` is refused. With a window the rule is as today.

### 4.2 Conditions

A rule has zero to ten conditions. Each names one custom property, once, and has one of the filter design's forms (its
§5), by the property's kind:

| Kind | Form |
|---|---|
| List, Person | one or more values, and optionally None |
| Yes/No | Yes, No, None, any of them |
| Text | a text of 1 to 200 characters that the value contains, case ignored; or None |
| Number | a least, a most, or both; or None |
| Date | a first day, a last day, or both; or None |

None means the document has no value of the property that applies to it. A document must meet every condition. A
condition with nothing chosen is refused.

None on a Text, Number or Date property is new with rules (the owner, after the builder's check): the filter rows of a
folder and a search offer it for List, Person and Yes/No only, and stay so. For those three kinds a condition is either
None or a text or range, not both.

### 4.3 Which Properties

The properties a rule may name are those its Class offers: `PropertyScope.offeredFor` of the rule's Class, which is the
properties of every Class and the rule's Class's own; with no Class, the properties of every Class alone. A condition is
judged against the document's own Class as a filter's is, so a value hidden on a document never meets one.

### 4.4 The Default Class

A rule whose Class is the Default Class also matches a document with no Class stored, through `PropertyScope`. The
stored word is still compared trimmed, as rules compare it today, so no existing rule loses a document. This is the one
change to the rules that exist: one naming the Default Class gains the matter's documents that have no Class. A rule
with a Subclass is as today.

### 4.5 Order, and the Limit

The list is newest change first, with or without a window: by the document's latest change event, the events the window
counts, and by its Edit Date where it has none. With no window the rule therefore still reads the history, for the order
alone.

The limit of 1,000 stays, taken after the rule, the read rule and the publishing check, so the list is the newest 1,000
that match. When more match, the folder's answer says so, and the User app's list says it shows the newest 1,000 of
more, where it shows its count (the owner, after the builder's check). The documents are read in order, in batches, and
the reading stops once the limit is passed, so a large matter isn't loaded whole on each page.

## 5. Keeping a Rule Whole

- **Saving a rule** is refused when a condition names a property the rule's Class doesn't offer, a kind's wrong form, a
  List value the property doesn't have, a Person who doesn't exist, an eleventh condition, or a property twice.
- **Removing a property** is refused while a rule names it, as it is while a document holds a value of it. The refusal
  says how many search folders name it, and names up to five with their matters or templates.
- **Unticking a Class** in a property's **Applies To** is refused the same way while a rule of that Class names the
  property; so is limiting a property of every Class to Classes that leave out a naming rule's Class, or limiting it at
  all when a naming rule has no Class. A property's last Class can't be unticked, and a Class a rule names can't be
  removed, as today.
- **A search folder in the Trash** counts: its rule blocks these changes until it is destroyed or restored, as it
  already blocks removing its Class, and the refusal says it is in the Trash.
- **A rule that names a property it isn't offered**, which these refusals should make impossible, lists nothing and is
  logged. A condition is never skipped.
- **A List option** renamed is renamed in the conditions that hold it, as it is on documents. One removed is refused
  while a condition holds it, as it is while a document does.
- **A Class renamed** needs nothing new: a rule's conditions go by its Class, which already follows the rename.
- **A person removed** leaves a condition on their username as it is, as documents' values are left.
- **A template's search folder** is copied into each new matter with its conditions. A search folder sent to the Trash
  and destroyed takes its conditions with it.

## 6. The Admin App

The rule's form in the Workspace Editor (`workspace/SearchFolderPanel`) and in New Search Folder:

- **Changed:** a choice of **At Any Time** and **Within a Number of Days**, the days' field shown for the second.
- **Only Changes by Whoever Opens It:** disabled, and unticked, with At Any Time.
- **Kind, Class, Subclass:** as today.
- **Properties:** one row per condition, each with the property's label, its control by kind as the User app's filter rows
  draw it (ticks with None; a text box; a least and a most; a first and a last day), and a button that removes it. A
  Text, Number or Date row also has **Has No Value**, which takes the place of its text or range. A List's ticks are
  the property's options and a Person's are picked by name, as a form has no counts to draw them from. Below,
  **Add a Condition** lists the offered properties not yet named; with ten conditions it is disabled and says why. A line
  says a document has to meet every condition, and which properties are offered.
- **Changing the Class** when a condition's property isn't offered by the new one asks first, naming the conditions it
  will drop.
- The form's note says what the rule lists, with and without a window.
- Problems are said before Save; the server's refusal is shown beside the condition it names.
- The controls and the validation a filter row and a condition share are shared code in `@healdan/ui` or
  `@healdan/shell`, not a copy. The rows themselves aren't shared: a filter row draws counts and sends as it's typed, and
  a condition waits for Save.

The User app changes in one place: a search folder's list says when it shows the newest 1,000 of more (§4.5). Its
columns, sort and Filters panel are as #446 left them.

## 7. Approaches

- **A. Conditions in their own table, checked in the folder's own query.** Chosen. A new table beside `hd_searchfolder`
  holds one row per condition. `SearchFolderService`'s query gains the conditions, sharing with `FolderListing` the SQL
  that joins a property's value only where the property applies to the document's Class. With no window the query reads
  the matter's documents, not their history. "Which rules name this property" is a plain query.
- **B. The whole rule as one JSON document**, with a version: the shape #308 will probably want. It moves every existing
  rule, rewrites what reads, copies and renames rules, and makes "which rules name this property" a JSON search, all in
  this piece.
- **C. Conditions applied after the folder is found**, by the filter code. Least new code, but the limit of 1,000 cuts
  first, so a large matter's list would miss documents.

## 8. The Server

- **Flyway `V20`**, with `HealdanMigratorTest` and `PostgresMigrationsTest` brought up to it: `hd_searchfolder_property` (the search folder's id, the property's internal name, and the condition's
  values), keyed by folder and property; and `hd_searchfolder.hd_days` allowed to hold no window.
- **`searchfolder`:** `SearchFolderRule` gains `conditions` and an optional `days`; the DAO reads, saves, copies and
  deletes them with the rule; `SearchFolderService` validates (§5) and evaluates (§4).
- **`listing`:** the property join and condition of `FolderListing` become reachable to `SearchFolderService` without a
  second copy.
- **`admin.properties` and `profile`:** `CustomProperties.remove` and `edit` and `ListWords` learn of the rules (§5).
- **API (`openapi-admin.yaml`):** `SearchFolderRule.days` may be null; `conditions` is an array of
  `{ property, values?, none?, text?, min?, max?, from?, to? }`, `property` a column id (`p.<name>`). An answer always
  carries `conditions`; a request without it means none. Refusals keep the route's codes: `422` naming
  `rule.conditions[i]` and its field, `409 refused` for `onlyMine` without `days`. The property routes' refusals stay
  `409 in-use` with their count of search folders, and gain up to five names. An answer's Person values carry the
  display name with the username. The folder route's answer for a search folder gains the flag of §4.5.
- **Audit:** `WorkspaceAdmin` records a change to the conditions and to the window as it records the other fields.
- The limit of 1,000 is taken as §4.5 says, in `FolderResource`'s reading of a search folder's documents.

## 9. Tests

- Core: each form of condition; None; a hidden value never meets a condition; a rule with no window, with and without
  conditions; `onlyMine` without `days` refused; the Default Class and a blank Class; ten and eleven conditions; a
  condition for a property the Class doesn't offer; copy to a new matter; destroy; each refusal of §5; a List option
  renamed; a matter with more than 1,000 matching documents lists the newest 1,000 that match and says there are more; None
  on a Text, a Number and a Date; a search folder in the Trash blocks the changes.
- API: the rule's JSON both ways, existing rules without `conditions`, each refusal's code and field, the audit, the
  contract tests.
- Web (Admin): the form's choices, each control, Add a Condition and its limit, the Class change's question, the
  server's refusal shown beside its condition.
- Browser: one test: an admin gives a matter's search folder a condition and no window, and a person opening it in the
  User app sees the documents that meet it and not the others; unticking the Class from the property is refused and names the folder.

## 10. Docs

- Admin manual: Top-Level Folders (the rule's fields), Properties (search folders' rules name properties; the refusals).
- User manual: Search Folders (a search folder needn't be about recent changes).
- Developer Guide: the API page's admin routes, How Healdan Extends LogicalDOC or the page that describes search
  folders, Tests.
- `healdan-core/CLAUDE.md` and its nested files for `searchfolder`, `listing` and `admin`; `healdan-api/CLAUDE.md`.
- `docs/ROADMAP.md` and M1's spec §5.4: a pointer to this design. Issue #308: a comment saying what this piece did and
  what it left, when the PR opens.

## 11. Left to the Builder

- The table's columns for a condition's values, and whether no window is a null or a zero in `hd_days`.
- How `FolderListing`'s property SQL is shared.
- Which package holds the controls the filter rows and the conditions share.
- The wording of the refusals, the form's note and the list's line.
- The name and place of the flag in the folder route's answer.

## 12. Calls Made After the Builder's Check

- The Class is still compared trimmed (§4.4); the first draft said as `FolderListing` does, which would have cost
  existing rules documents.
- The order with no window is by the latest change event, then Edit Date (§4.5); the first draft left it to the builder
  and said the query wouldn't read the history.
- A search folder in the Trash blocks the changes of §5, as it already blocks removing its Class.
- A named property that isn't offered lists nothing (§5).
- The documents are read in batches up to the limit (§4.5): today every match is loaded before the cut.
- The browser test proves the refusal by unticking the Class, as the Admin app hides Remove while a document holds a
  value.
