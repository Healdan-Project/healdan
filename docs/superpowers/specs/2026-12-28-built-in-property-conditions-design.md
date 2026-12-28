# Search Folders: Conditions on Built-In Properties, and Emails-Only Properties: Design

Date: 2026-12-28. Status: approved 2026-12-28, built the same day.

Covers Healdan-Project/healdan#452 and Healdan-Project/healdan#453 together, as the first needs the second's rule. It
expands `2026-12-24-search-folder-property-rules-design.md` ("the rules design" here), which gave a search folder's rule
conditions on custom properties, and is a further step of Healdan-Project/healdan#308.

## 1. Intent

A search folder's rule can name the firm's custom properties, but none of Healdan's own. So a firm can't keep a folder
of one person's documents in a matter, or of the emails whose subject contains "Matter Intake:". When no custom property
applies to the rule's Class, Add a Condition is greyed out, and looks broken.

The email properties (From, To, CC, Subject, Sent, Received and Message-ID) belong to emails only, but no single rule
says so: each screen decides for itself. A condition such as "Subject has no value" needs that rule, or it would list
every ordinary document.

## 2. Goals, Non-Goals, Anti-Goals

**Goals**

- A rule can hold conditions on Author, Typist, Comments, Legacy doc # and an email's From, To, CC, Subject, Sent and
  Received, whatever its Class.
- One rule on the server says which properties are for emails only and which documents are emails.
- Both examples in §1 work in a matter's search folder and in one copied from a template.

**Non-goals**

- Either/or between conditions, and "not".
- "Whoever opens it" as an Author, and days counted from today.
- New columns or filters in the User app, or searching by the email properties in its search box.
- A Class given to newly filed emails by default.
- Reading an email's properties again when a new version is saved. Only its Message-ID is read again today, so a
  condition goes by the From, Subject and the rest that the document was filed with.
- Rows for CC and Subject in a document's details.

**Anti-goals**

- Author or From offered twice in the User app's columns or filters.
- A value deleted because it's hidden.
- A rule that exists listing anything else than it does today.

## 3. The Owner's Decisions

1. Email properties are scoped by the file's type, not by a built-in Class: a document has one Class, which says what it
   is about, and people can change it.
2. #452 and #453 are designed together.
3. The dialog is as mocked up on 2026-12-28 (§6).

Everything else here is a proposal, marked as such where it's a choice (§10).

## 4. Emails Only

### 4.1 The Rule

The seven email properties have the scope **Emails Only**. A document is an email when its stored file type
(`ld_document.ld_type`) is `eml` or `msg`, in any case: what the lists' From, To and Sent, the File Type filter and a
rule's Kind go by already. Its Class and its name have no part in it.

The set of properties is named once, in `ProfileSchema`, and replaces `ProfileView`'s `FROM_MESSAGE`. The extensions stay
`HealdanConstants.EMAIL_EXTENSIONS`.

### 4.2 A Value on Another Document

A document that isn't an email can hold one of these values: typed in LogicalDOC's old screens, or kept when a new
version isn't a message. The value is **kept and hidden**, as one of a property that doesn't apply to the document's
Class is. If a later version is an email, the value shows again.

- `ProfileView.forDocument` answers the field empty, with no source. The field stays in the answer, so no app has to
  change to leave it out: the details and the edit form already show an email property only when it has a value.
- A list's rows and its sorts by From, To and Sent already do this, and stay as they are.
- The form for a new document stays as it is: it has no email values.

### 4.3 Settings → Properties → Built In

The tab marks the seven properties **Emails Only**. The API's `BuiltInProperty` gains `emailsOnly`.

## 5. The Rule's Conditions

### 5.1 The Properties

| Group | Property | Condition |
|---|---|---|
| Built In | Author, Typist | any of the people added, or None |
| Built In | Comments, Legacy doc # | contains a text, or Has No Value |
| Emails Only | From, To, CC, Subject | contains a text, or Has No Value |
| Emails Only | Sent, Received | From, To or both, or Has No Value |
| Custom | those the rule's Class offers | as today |

Left out: Client and Matter, the same throughout a matter; Class and Subclass, which have fields of their own; and
Message-ID, which no form shows.

The forms, their limits and the ten conditions at most are the rules design's §4.2. A built-in property is offered with
any Class, or none.

### 5.2 Email Conditions Take Emails Only

A condition on an email property is met only by an email, **Has No Value included**: "Subject has no value" lists emails
with no subject. This differs from a custom property limited to Classes, where a document of another Class counts as
having no value. That stays as it is.

With the Kind **Documents, Not Emails**, email properties aren't offered, as no document could meet the condition. The
server refuses such a rule, naming the condition. If one were stored all the same, it lists nothing and is logged, as
any rule that can't be applied whole.

### 5.3 The Days of Sent and Received

A custom date is a day, kept as its midnight in UTC, and its condition counts days in UTC. Sent and Received are moments,
which the apps show in the viewer's own time zone. Counted in UTC, an email sent at 8 pm in New York on March 1 would
fall on March 2.

So conditions on Sent and Received count days in the **server's time zone**: `TZ` in the stack's `.env`, `UTC` when it
isn't set. Everyone then sees the same list. A day runs from its midnight there to the next day's, so it's right when the
clocks change. Three things follow, and the manual says them:

- A new install sets `TZ` to the firm's zone for the days to be its own. The Install manual's row on `TZ` says what it affects.
- A person in another zone may see an email near midnight under the day before or after the one they're shown.
- `TZ` has to be chosen before the first start. Times are stored without a zone, so changing it later shifts every
  stored time and leaves filed emails on the days they had (corrected 2026-12-28, after the review).

### 5.4 What Can Go Stale

Nothing new. A built-in property can't be removed or limited to Classes, so the refusals of the rules design's §5 stay
about custom ones. A person removed since leaves the condition on their username, as for a custom Person.

## 6. The Admin App

New Search Folder and the Workspace Editor's rule share the form, so both change.

```
PROPERTIES
A document has to meet every condition. Built-in properties can always
be used. With no Class chosen, custom ones have to be of every Class.

┌ Subject ─────────────────────────────── × ┐
│ [ Matter Intake:                        ] │
│ [ ] Has No Value                          │
│ Only emails can meet this condition.      │
└───────────────────────────────────────────┘

Add a Condition
[ Choose a Property                       ▾ ]
    Built In      Author · Typist · Comments · Legacy doc #
    Emails Only   From · To · CC · Subject · Sent · Received
    Custom        Invoice Status · Due Date
```

- **Add a Condition** groups the properties under **Built In**, **Emails Only** and **Custom**, in that order, each in the
  profile's order and with the profile's labels. A group with nothing left isn't drawn. `SelectField` in `@healdan/ui`
  gains groups.
- **The note** says built-in properties can always be used, and which custom ones the Class allows.
- **"Only emails can meet this condition."** stands under an email condition while the Kind is Everything.
- **Changing the Kind** to Documents, Not Emails with email conditions there asks first, naming them, as changing the
  Class does: **Change Kind** removes them, and **Cancel** keeps the Kind.
- **An empty list** needs every property offered to be in the rule already, such as the four Built In ones with
  Documents, Not Emails and no custom property for the Class. The message then says that no other property applies to
  this Class and Kind, and that a custom one's Classes are set in Settings → Properties, instead of "There are no more
  properties to choose from."
- The controls for people, text and days are those there now.

The User app doesn't change.

## 7. Approaches

- **A. A list of the properties for rules alone.** Chosen. `PropertyScope` gains a list for rules, the built-in ones
  above and what `offeredFor` gives; the User app's columns, filters and search keep theirs. Conditions are kept and
  checked by what is there: `hd_searchfolder_property` keys them by the property's name, and `PropertySql` reads a value
  by name and type.
- **B. Built-in properties added to the shared list.** Less code, but the User app would offer Author, From and others
  twice, as columns and as filters, and its search box would search them.
- **C. Fields of their own on the rule,** as Kind and Class are. Each needs a column, a check, a control and its place in
  the API and the audit, for what a condition does already.

## 8. The Server

- **`profile`:** `ProfileSchema` names the email properties and the built-in ones a rule can name. `ProfileView` hides an
  email value on a document that isn't an email. `PropertyScope` gives the list for rules, for one rule's Class and
  Kind, and for any, each entry saying whether it's built in and whether it's for emails only. `columns()`,
  `offeredFor`, `allOffered` and `columnsFor` don't change.
- **`listing`:** `PropertySql` keeps an email property's condition to emails, and takes the time zone for the days of a
  property that is a moment.
- **`searchfolder`:** `SearchFolderService` checks and runs a rule by the new list, both from the same call, and refuses
  an email condition with Documents, Not Emails.
- **API:** `GET /v1/properties/columns` doesn't change, as the User app reads it. The dialog reads a new admin route, whose
  entries are a `PropertyColumn` with its Classes, `builtIn` and `emailsOnly`. A condition's JSON doesn't change:
  `p.emailsubject` is a valid column id already. The descriptions of `SearchFolderCondition`, `SearchFolderConditionChange`,
  `BuiltInProperty` and the document's properties follow.
- **Database:** no migration. `hd_searchfolder_property` has the columns these conditions need.
- No upstream file is edited.

## 9. Tests and Docs

**Tests**

- Core: a condition of each form on each built-in property; Has No Value on Subject, with an email without one, an
  ordinary document, and one that isn't an email but holds a Subject; a `.MSG` in capitals; email conditions with each
  Kind; a rule with a built-in and a custom condition; a copy into a new matter; days of Sent at both ends, in a zone
  behind UTC, in one ahead, and across a change of clocks, with the zone given to the code, not taken from the JVM; a
  custom date still counted in UTC; the built-in properties absent from `offeredFor`, `allOffered` and `columnsFor`.
- API: the new route, for administrators only; the refusal's code and field; an email property empty in the properties
  of a document that isn't an email, and still stored; the contract tests.
- Web: the groups; the note; the line under an email condition; the question on changing the Kind; the Built In tab.
- Helper: its details leave out an email property that comes empty.
- Browser: an admin makes a search folder of emails whose subject contains a text, and one of a person's documents, and a
  person opening each in the User app sees those and no others.

**Docs**

- Admin manual: Top-Level Folders (the conditions, the time zone), Properties (Built In, Search Folders' Rules).
- User manual: Properties (email details show on emails only), Search Folders.
- Install manual: Configuration's `TZ`.
- `healdan-core/CLAUDE.md` and its nested files for `profile`, `listing` and `searchfolder`, `healdan-api/CLAUDE.md`, and
  the Developer Guide's API page.
- `docs/ROADMAP.md`'s rows on search folders, and a comment on #308 with what this did and left.

## 10. Calls Made Here, to Check

- Comments and Legacy doc # come along, as they cost nothing more (§5.1).
- An email value on another document is hidden and kept, and the API answers the field empty rather than leaving it out
  (§4.2).
- Has No Value on an email property lists emails only (§5.2).
- Email properties aren't offered with Documents, Not Emails (§5.2).
- Sent and Received go by the server's time zone (§5.3).

## 11. Left to the Builder

- The new route's path, and the names of the new methods.
- How `PropertyFilter` or `PropertySql` learns that a property is for emails only, and is a moment.
- How the Built In tab marks a property, and the wording of the refusal and the empty list's message.
- Whether it's one PR or two, the email scope first. One is expected to do.
