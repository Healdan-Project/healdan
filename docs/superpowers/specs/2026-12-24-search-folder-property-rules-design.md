# Search Folders: Conditions by Property, and an Optional Window: Design

Date: 2026-12-24. Status: for the owner's approval.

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

### 4.3 Which Properties

The properties a rule may name are those its Class offers: `PropertyScope.offeredFor` of the rule's Class, which is the
properties of every Class and the rule's Class's own; with no Class, the properties of every Class alone. A condition is
judged against the document's own Class as a filter's is, so a value hidden on a document never meets one.

### 4.4 The Default Class

A rule whose Class is the Default Class also matches a document with no Class stored, through `PropertyScope`, and the
Class is compared as `FolderListing` compares it. A rule with a Subclass is as today.

## 5. Keeping a Rule Whole

- **Saving a rule** is refused when a condition names a property the rule's Class doesn't offer, a kind's wrong form, a
  List value the property doesn't have, a Person who doesn't exist, an eleventh condition, or a property twice.
- **Removing a property** is refused while a rule names it, as it is while a document holds a value of it. The refusal
  says how many search folders name it, and names up to five with their matters or templates.
- **Unticking a Class** in a property's **Applies To**, or setting it to No Class, is refused the same way while a rule of
  that Class names the property; so is limiting a property of every Class to Classes that leave out a naming rule's
  Class, or that leave out every Class when the naming rule has none.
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
  draw it (ticks with None; a text box; a least and a most; a first and a last day), and a button that removes it. Below,
  **Add a Condition** lists the offered properties not yet named; with ten conditions it is disabled and says why. A line
  says a document has to meet every condition, and which properties are offered.
- **Changing the Class** when a condition's property isn't offered by the new one asks first, naming the conditions it
  will drop.
- The form's note says what the rule lists, with and without a window.
- Problems are said before Save; the server's refusal is shown beside the condition it names.
- The controls a filter row and a condition share are shared code in `@healdan/ui` or `@healdan/shell`, not a copy.

The User app is unchanged, apart from its manual: a search folder's list, columns, sort and Filters panel are as #446
left them.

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

- **Flyway `V20`:** `hd_searchfolder_property` (the search folder's id, the property's internal name, and the condition's
  values), keyed by folder and property; and `hd_searchfolder.hd_days` allowed to hold no window.
- **`searchfolder`:** `SearchFolderRule` gains `conditions` and an optional `days`; the DAO reads, saves, copies and
  deletes them with the rule; `SearchFolderService` validates (§5) and evaluates (§4).
- **`listing`:** the property join and condition of `FolderListing` become reachable to `SearchFolderService` without a
  second copy.
- **`admin.properties` and `profile`:** `CustomProperties.remove` and `edit` and `ListWords` learn of the rules (§5).
- **API (`openapi-admin.yaml`):** `SearchFolderRule.days` may be null; `conditions` is an array of
  `{ property, values?, none?, text?, min?, max?, from?, to? }`, `property` a column id (`p.<name>`). An answer always
  carries `conditions`; a request without it means none. Refusals keep the route's codes: `422` naming
  `rule.conditions[i]` and its field, `409 refused` for `onlyMine` without `days`. The property routes' refusals gain the
  search folders' count and names.
- **Audit:** `WorkspaceAdmin` records a change to the conditions and to the window as it records the other fields.
- The limit of 1,000 stays, applied after the rule, the read rule and the publishing check, as today.

## 9. Tests

- Core: each form of condition; None; a hidden value never meets a condition; a rule with no window, with and without
  conditions; `onlyMine` without `days` refused; the Default Class and a blank Class; ten and eleven conditions; a
  condition for a property the Class doesn't offer; copy to a new matter; destroy; each refusal of §5; a List option
  renamed; a matter with more than 1,000 matching documents still lists the newest 1,000 that match.
- API: the rule's JSON both ways, existing rules without `conditions`, each refusal's code and field, the audit, the
  contract tests.
- Web (Admin): the form's choices, each control, Add a Condition and its limit, the Class change's question, the
  server's refusal shown beside its condition.
- Browser: one test: an admin gives a matter's search folder a condition and no window, and a person opening it in the
  User app sees the documents that meet it and not the others; removing the property is refused and names the folder.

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
- The order with no window: the document's date nearest to "last change" that the history query's order agrees with.
- Which package holds the controls the filter rows and the conditions share.
- The wording of the refusals and the form's note.
