# The Admin App, Stage 2: design

- **Date:** 2026-12-08
- **Status:** designed with the owner on 2026-12-08, question by question and through the mockups in
  [`2026-12-08-admin-stage-2-mockups/`](2026-12-08-admin-stage-2-mockups/README.md), from
  Healdan-Project/healdan#343. The owner approved it the same day. Implementation plan:
  [`docs/superpowers/plans/2026-12-08-admin-stage-2.md`](../plans/2026-12-08-admin-stage-2.md). All six phases were
  built and merged between 2026-12-08 and 2026-12-10, with no upstream edit: Phase 1 in pull request
  `Admin app: Sign-In` (Healdan-Project/healdan#370), Phase 2 in `Admin app: Settings` (#371), Phase 3 in
  `Admin app: Properties` (#372), Phase 4 in `Admin app: Indexing, About and Detail Levels` (#375), Phase 5 in
  `Admin app: Checked Out, Signed In and Deleted Templates` (#378) and Phase 6 in
  `Remove WebDAV, CMIS and LogicalDOC's REST service` (#379). The owner's walkthrough (§14.2) remains.
- **Follows:** the [Admin app design](2026-11-18-admin-app-design.md) ("the first spec" below), whose §11 left these
  screens in the Classic Interface for a design of their own, and the
  [user app gaps design](2026-12-06-user-app-gaps-design.md), whose block closed the Classic Interface to everyone but
  `admin`.

**(owner)** marks what the owner decided, and **(call)** marks Claude's proposal, which the owner can overrule. Where
a mockup and this document differ, this document wins.

## 1. Why

The Admin app's first version was accepted on 2026-12-05. Some administration still means opening the Classic
Interface (LogicalDOC's GWT UI): sign-in providers above all, which the owner met in daily use, then Healdan's own
settings, the mail server, password rules, the property template, index settings and a few reports. The Classic
Interface can't retire while that's so. Stage 2 gives each of those screens a future in the Admin app, or drops it,
so that after its last pull request an administrator never needs the Classic Interface.

The owner chose to design all of Stage 2 in one spec and build it in phases, sign-in first (owner).

## 2. Goals, non-goals and anti-goals

**Goals (done when).**

- Every row of the first spec's §11 marked Stage 2 is either a screen in the Admin app or dropped, as §5 says.
- An administrator adds, edits, checks, turns off and removes a sign-in provider, maps its groups and unlinks people,
  without the Classic Interface.
- Every setting Healdan reads has a named field on a Settings page, with its checks said before the button. The four
  settings that have no screen today (the Copy To… limit, the two ZIP limits, the provider re-check) get one.
- Every change made on these screens is in the Audit Trail, with who made it. The Classic tabs record nothing today.
- WebDAV, CMIS and LogicalDOC's REST service are off for good, with no switch (owner).
- No upstream file is edited. If the build finds it needs one, it's listed in §12 and in
  `docs/reference/upstream-edits.md`, kept to a small hook.

**Non-goals.**

- Removing the Classic Interface itself, its GWT module or its menus. Stage 2 makes that possible; it's the next piece
  of work, with a design of its own.
- Changing the Classic Interface's own screens. Its Healdan Settings, Sign-In and LogicalDOC settings screens stay as
  they are for administrators until it retires (call): editing GWT screens that are about to go costs syncs for
  nothing. Where a screen there no longer does anything (Protocols' switches, §9), the docs say so.
- Properties that apply to some Classes only (Healdan-Project/healdan#310), importing and exporting templates (#245),
  and custom properties as list columns or search fields in the User app.
- A Matter Administrator, or any way into the Admin app for someone outside `admin` (§6.3).
- Deleting a person (#340), right-click menus (#341) and Open Healdan's place (#342), which have their own issues.
- Notes on documents. With REST gone nothing reads or writes one (§9.4); #345 keeps that question.

**Anti-goals.** These would make the work a failure even if it ran:

- A settings page that can lock everyone out or stop filing: a password rule nobody can meet, a session that ends at
  once, a Default Class that doesn't exist, an upload limit of nothing.
- A secret (a provider's client secret, the mail server's password) returned by the API, written to the Audit Trail
  or the log, or shown again once saved.
- A change to Class, Subclass or a custom property that leaves documents holding a word no list offers, or that
  touches the properties filing depends on (Client, Matter, Class, Subclass, the email fields).
- A removal (§9) that cuts off anything of Healdan's: the JSON API, the helper, the Office add-ins, the LibreOffice
  extension, sign-in through a provider, or the Docker tests' own way in.
- A Detail Level that hides a part of the server's errors from the Errors screen.

## 3. What exists

Three surveys of the code on 2026-12-08 found the following. File paths are in `docs/reference/` where noted, and the
builder should re-read the code named here before planning each phase.

- **Sign-In.** The Classic tab (`SignInTab`, `ProviderDialog`) calls `HealdanSettingsServiceImpl`, which calls
  `SignInProviders`, `SignInAdmin`, `ProviderClient.check` and `SecretBox` in `healdan-core`'s `signin` package. The
  rules, their messages and the storage (`signin.*` rows in `hd_setting`, `hd_signin_group`, `hd_signin_identity`)
  are all there. The admin API has no provider route; it only reads a provider's name onto a person or a group.
- **Healdan Settings.** Eleven fields, all `hd_setting` rows through `HealdanSettings` but the next document number,
  which is `hd_counter`'s `docnumber` row. Four settings have no screen: `copy.maxDocuments`, `zip.maxDocuments`,
  `zip.maxBytes` and `signin.recheck.minutes`.
- **LogicalDOC's settings** live in its `context.properties`, read through `ContextProperties`, most with the default
  tenant's prefix (`default.`). Of GUI Settings' fifty or so fields, Healdan's code reads `upload.maxsize`,
  `upload.disallow`, `gui.preview.maxfilesize`, `gui.lostpassword.show` and `session.timeout`; the thumbnail keys
  reach `PreviewWorker` through CE's `ThumbnailManager`. The password rules, expiry and history apply to every
  password Healdan sets, through CE's `HibernateUserDAO`.
- **Outgoing email** is CE's `EMailSender` over the `default.smtp.*` keys; Healdan's `OutgoingEmail` decides whether
  it's set up and sends through it. CE's own test (`SettingServiceImpl.testEmail`) reads a misspelt key and sends
  with no author.
- **The property template** is the template and attribute set named `Healdan profile`, made by `ProfileSeed`.
  `ProfileSchema` knows which properties are fixed, which belong to a document alone, and that anything an
  administrator adds is inherited from folders. The public API hands every property to its clients without knowing
  them in advance (`ProfileField`), so the User app already shows and edits a custom property.
- **Indexing.** `IndexRules` applies the four pattern keys, `IndexSettings` reads `index.skiponerror` and
  `index.ignorecontenterror`, and `ReindexWorker` takes its threads from `threadpool.IndexerTask.max`. Healdan
  registers its own parsers and fills `ParserFactory` once at start, so parser aliases must not be editable.
- **Reports and General.** A person's check-outs are in the admin API (`PersonCheckouts`); no route lists everyone's.
  No route lists sessions. `EnvironmentDataServlet` already masks values that look secret. CE's logger editing writes
  through `LogConfigurator`.
- **A deleted workspace template** is an `hd_trash` item whose place is the Templates Store, which the User app's
  Trash refuses to restore into (`place-gone`). A deleted Store restores through `StoreService.restore`, which hands
  `TrashRestore` an explicit target.
- **WebDAV, CMIS and REST** are on by default. Healdan's clients use only `/api/v1`. SOAP is already removed
  (`SoapRemover`). The Docker tests sign in and upload through REST in about thirty places (`smoke-test.sh`,
  `test-api.sh`, `test-fulltext.sh`, `test-storage.sh`, `test-previews.sh`, `test-image.sh`, `test-move.sh`,
  `move-fixture/make.sh`), and one browser spec names it.
- **The first spec's open question** (groups given Administration screens through the Classic Interface's menu
  permissions) has answered itself: since Healdan-Project/healdan#368 only `admin` can open the Classic Interface.

## 4. Approaches

How the settings are built. The owner picked A.

- **A. A route and a record per page, saving each setting where it lives today (owner).** Each page has its own read
  and save in the admin API, with its own checks and wording. Healdan's settings stay in `hd_setting`; LogicalDOC's
  are written to its `context.properties`, which its code already reads. No upstream edit.
- **B. One generic settings route and a page drawn from a list of settings.** Seven pages come almost free, but they
  lose checks that span fields, Raise… and Send Test Email, and the rule that problems are said before the button.
- **C. Move LogicalDOC's settings into Healdan's table.** One home, but LogicalDOC's code would have to read from it:
  edits to upstream files that change most months, paid for at every sync.

## 5. Every Stage 2 Screen's Future

| Classic screen | Future |
|---|---|
| Healdan › Sign-In | **Sign-In**, under People (§7.1). Unlink is on a person's page too |
| Healdan › Settings | Split between **Firm**, **Passwords and Sessions** and **Documents** (§7.3 to §7.5). Start In is dropped (call): it only chooses the Classic Interface, and stays on the Classic tab until that retires |
| Settings › Outgoing Email | **Email** (§7.6), its Message Templates as **Messages** (D11). Saving sent mail to a folder was dropped (call), and the owner overruled that in #373: it's on the page (§7.6, D10). Sending as the person stays dropped (owner, D10) |
| Access Control › Security | Password rules, expiry, history and session timeout move to **Passwords and Sessions**. The cookie, SSL, content-policy, session-id, client-id, login-case, new-device, save-login, inactivity and check-at-sign-in fields are dropped and their values left as they are (call): a wrong value locks people out, and Healdan's apps send their own policy |
| Security: Anonymous, Geolocation | Dropped and forced off (owner agreed the table; §9.3) |
| Document Metadata › Templates | **Properties** (§7.7), Healdan's own screen, not LogicalDOC's editor |
| Settings › GUI Settings | Its live fields fold into **Documents** and **Passwords and Sessions**. The rest, thumbnail sizes included, are dropped (call) |
| Settings › Protocols | Dropped. WebDAV, CMIS and REST are removed (owner; §9) |
| Settings › Proxy | Dropped (call). It affects only Microsoft 365 mail sign-in; the Install manual covers the JVM's proxy settings |
| Settings › Parameters | Dropped |
| Search and Indexing: patterns, batch and threads, filters, languages, parsers | **Indexing** (§7.8) keeps the file-name patterns, the text-can't-be-read choice, the per-file time limit, the text limit and the threads. Property patterns, batch, sorting, filters, languages and parser aliases are dropped (call) |
| Settings › Auditing | The event chooser is dropped and recording fixed at everything (§9.3) |
| General: Sessions | **Signed In**, under Monitoring (§7.11) |
| General: Log's logger levels | **Detail Levels**, a tab on Server Log (§7.13) |
| General: Plugins, Environment | **About** (§7.9), read-only |
| Reports › Locked Documents | **Checked Out**, under Monitoring (§7.10): check-outs only, not documents locked without one (call) |
| Reports › Tickets, API Calls | Dropped (call). Nothing makes a ticket once the Classic Interface is gone, and API Calls only ever recorded SOAP and REST |
| Restoring a deleted workspace template | A **Deleted** tab on Workspace Templates (§7.12) |

## 6. The Frame

### 6.1 The left pane (owner: A, a Settings group)

- **Dashboard**
- **Firm:** Clients, Matters, Workspace Templates
- **People:** Users, Groups, **Sign-In**
- **Storage:** Stores, Backends
- **Search:** Search Index
- **Monitoring:** Errors, Server Log, Audit Trail, Background Jobs, **Checked Out**, **Signed In**
- **Settings:** **Firm**, **Passwords and Sessions**, **Email**, **Documents**, **Properties**, **Indexing**,
  **About**
- **Classic Interface**

An entry joins the pane in the pull request that ships its screen, as the first spec's §7.1 says. Its §7.2 rules hold
for every screen here.

### 6.2 Rules for a settings page (call)

- **One Save for the page.** The server checks every field, then writes them all or none. A refusal names each field
  and how to fix it (`422 validation`), and the page shows it beside the field. **Discard** puts the page back.
- **Leaving with unsaved changes asks first.**
- **A number says its unit and its meaning for 0** where 0 is special ("0 means never").
- **A secret is write-only.** The page shows "Set. Leave empty to keep it." or "Not set", never the value.
- **A save is one row in the Audit Trail's Administration events:** the page, each field changed, its old and new
  value. A secret is recorded only as changed.
- **Two administrators saving the same page:** the later save wins, as on the app's other forms. The page refreshes
  when the window comes back.

### 6.3 Who can use it

Only `admin`, as the first spec's §5 says. Two areas join `AdminArea`: `SIGN_IN` and `SETTINGS`. Checked Out, Signed
In and Detail Levels are `MONITORING`, the Deleted tab `MATTERS`. Nothing replaces the Classic Interface's menu
permissions for other groups: none can reach an Administration screen today (#368), and a later Matter Administrator
would change `AdminAccess.allowed`, as the first spec planned.

## 7. The Screens

Mockups: `01-settings-and-sign-in.html` (§7.1, §7.2, §7.4), `02-settings-pages.html` (§7.3, §7.5 to §7.9),
`03-the-rest.html` (§7.2's dialog, §7.10 to §7.13). The owner accepted each as drawn.

### 7.1 Sign-In

**The list.** One row per provider: the button's words, its kind (Authentik, Microsoft Entra ID, Other), its status
(On, with whether it answered its last check; Off), the people linked and when it was last checked. The check meant
is the administrator's **Check**: its time and outcome are kept per provider in `hd_setting` (call). Sign-ins and
`ProviderRecheck` write nothing here; the Dashboard's sign-in tile stays the live signal. Rows drag to set
the order of the buttons on the sign-in page. **Add Provider** asks for the kind and an id, suggested from the kind
(`authentik`, `entra`) and editable (call): the id is part of the redirect address and can't change afterwards, and
the dialog says so. It then opens the new provider's page, filled from the kind's preset, off until saved with what
it needs.

Below the list, two small forms with one Save: the password link's words, and the email sent when `admin` signs in
with its password (on or off, and who gets it, chosen by a search for people). The alert's form says when outgoing
email isn't set up, with a link to Email.

**A provider's page** has the actions **Check**, **Turn Off** or **Turn On**, and **Remove**, and four tabs:

- **Details.** Connection: the button's words, issuer, client ID, client secret (write-only), and the redirect
  address, read-only with Copy. Who a person is: the identity, username, email and groups claims, and Link to an
  Existing Account by Email. The identity claim and the issuer are locked while people are linked, and say why.
  Where Healdan has no public address the redirect address says it's a guess from this browser's address.
- **Group Map.** Rows of a provider group and a Healdan group, the Healdan group a search over groups that can be
  mapped. It says the two rules in words: someone in none of these groups can't sign in, and at each sign-in a person
  joins the mapped groups they qualify for and leaves the others. A row whose Healdan group was deleted shows so and
  goes at the next save.
- **Linked People.** Name (a link to the person's page), username, how they were linked, when, and their last
  sign-in, with a filter. **Unlink…** on a row and **Unlink Everyone…** above.
- **Activity.** The provider's Administration events, as a matter's and a person's page have.

**Check** runs `ProviderClient.check` on the saved values and shows its answer at the top of the page: what answered,
or each problem in a sentence. It's offered only when the page has no unsaved changes.

**Turn Off** asks first when people are linked, and says nothing is unlinked. **Remove** is offered only with nobody
linked; otherwise it says to unlink them first.

**The secret key.** Where the server's key for sealing secrets is missing (`SecretKeyMissingException`), saving
answers `409 refused` with the code `secret-key-missing`, and the page asks whether to make a new key, in the words
the Classic tab's `NewKeyQuestion` uses.

Every rule and message is the one `SignInProviders` and `SignInAdmin` already enforce; the routes add none and drop
none.

### 7.2 Unlink

On a provider's Linked People tab and on a person's page (**Unlink from <provider>…**, where Reset Password would be
for a password account). The dialog names the person and says what happens: they sign in with a password from now
on, a temporary password is emailed to their address, the devices they use are signed out and their API keys
removed, and their documents and groups stay. Where the email can't be sent the temporary password is shown once, as
Reset Password does. Unlink Everyone says how many people, and lists afterwards anyone whose password had to be
shown.

### 7.3 Settings › Firm

- **What a matter is called:** one of them, several (each up to 50 characters), and matter numbers (start again for
  each client, or firm-wide, which is refused while two clients share a number, said before the button).
- **Documents:** Default Class (a menu of the Classes), the next document number (shown, with **Raise…**, which asks
  for a higher number and confirms; it can't go down), and how many days the Recent lists look back (1 to 3,650).

### 7.4 Settings › Passwords and Sessions

- **Passwords:** minimum length; must include upper case, lower case, a digit, a symbol (each on or off; on means at
  least one, and a stored count above one is kept until the switch is turned) (call); passwords expire after so many
  days, 0 never; refuse a password used before; offer Forgot Your Password?, which says when outgoing email isn't
  set up.
  - The mockup's "Refuse a password equal to the username" is not built (call, from the builder's review): LogicalDOC
    has no such rule. The key the survey took for it, `default.password.checklogin`, makes a person whose stored
    password no longer meets the rules choose a new one at their next sign-in. It isn't shown and keeps its value,
    and while it's on, the page says before Save that tightening a rule will ask those people for a new password.
- **Sessions and devices:** sign out a browser left idle after so many minutes; a device's sign-in expires when unused for so many days, and lasts at most so many (not less
  than the first); check a provider sign-in again every so many minutes; and the other sites allowed to call the API,
  one origin a line.
- **Floors (call):** minimum length 8 to 64, idle sign-out at least 5 minutes, re-check at least 1 minute. The page
  refuses rules the administrator's own next password couldn't meet only in so far as the floors do.
- LogicalDOC's "max sequence" and "max occurrences" rules aren't shown and keep their values (call).
- **The mockup's "Disable an account nobody uses" is not built (call, from the builder's review; the owner can
  overrule).** LogicalDOC's rule exempts nobody and counts only browser sessions, so in a firm that signs in through a
  provider it would disable `admin`, the one account that reaches this app, and might disable someone who only uses
  the helper. The setting isn't shown and keeps its value.

### 7.5 Settings › Documents

- **Filing:** the largest file (MB, at least 1), the file types refused (extensions, commas), and the largest Office
  file to preview (MB, 0 no limit).
- **Copying, downloading and removing:** Copy To…'s limit in documents, Download as ZIP's limits in documents and in
  size, and the days removed items are kept (1 to 365).

### 7.6 Settings › Email

A banner says whether outgoing email is set up, in `OutgoingEmail.isSetUp()`'s terms, and what Healdan uses it for.

- **Mail server:** kind (SMTP, or Microsoft 365, which swaps the password for a client ID, client secret and tenant),
  server, port, security, username and password.
- **What people see:** the From address.
- **Send Test Email** sends to the signed-in administrator's own address through Healdan's `OutgoingEmail`, with the
  saved values, and says what the mail server answered. It's offered only with no unsaved changes. LogicalDOC's own
  test isn't used.
- **Copies of Sent Email** (owner, #373, after Stage 2 shipped): the folder LogicalDOC's sender keeps a copy of each
  email in (`smtp.save.folderId`) and the subfolders it files them into (`smtp.save.foldering`: none, year, month or
  day). The folder must be one Healdan's filing rule lets a document into, a folder inside a matter below its own, so
  **Choose…** reuses Reindex's Folder choice (a matter, then its folders), not the User app's Move To picker, which the
  issue suggested: it's the Admin app's own, on its admin routes, and lists exactly those folders. The page lists who
  can read the folder and warns, but doesn't refuse one that people outside `admin` can open (owner). A folder in the
  Trash, gone, or no longer able to hold documents keeps nothing without a word from LogicalDOC, so the page says so,
  and so does a ninth Needs Attention code, `sent-email-not-kept`, with a count on Email in the left pane (owner). The
  stored folder is taken unchecked on Save, so the page saves while it's in the Trash. Healdan's reset-link email is
  never kept (`OutgoingEmail.sendPrivateTemplate`), as temporary passwords already weren't; the Classic Interface's
  **Notify credentials** email still is. **Use user's email as sender** isn't offered (owner): only the Classic
  Interface's own emails set a sender of their own.
- **Messages** (owner, #373, D11): a second page of Email, at `/admin/settings/email/messages`, for the subject and
  body of the six emails Healdan still sends from one of LogicalDOC's message templates: the temporary password
  (`psw.rec1`), the reset link (`psw.rec2`), the emergency account's sign-in (`signin.adminalert`), sign-ins blocked
  (`bfa.alert`), a sign-in from a new device (`newdevice`) and a background job's report (`task.report`), each under a
  plain name. `newdoc`, `checkin` and `empty`, which only the Classic Interface sends from, aren't listed. The messages
  on the left, **Edited** beside one that differs from what shipped; on the right the subject, the body, the values
  that message can use (click to insert), a preview with sample values that follows the typing, **Save**, **Send Me a
  Test** and **Restore Default**.
  - English only: every template has only an English row, and every sender falls back to it. No Add: nothing would
    send a new template.
  - A template is Velocity, and LogicalDOC gives every template its automation tools (`ClassTool`, `SystemTool`,
    `DocTool`, `HttpTool` and more), so text typed here would run on the server with all of them. Healdan reads the
    text with Velocity's own parser and keeps, previews and sends a test of only what's on a list: plain text and HTML,
    the message's own values exactly as listed, `$I18N.get` and `$I18N.format`, five of `$DateTool`'s methods, and
    `#if`, `#elseif`, `#else` and `#end` (call: the owner approved "refuse a save that doesn't render", and this is
    what makes rendering it safe). A subject is one line of 1,000 characters at most and a body 4,000, the columns'
    sizes.
  - The defaults Restore Default puts back are Healdan's own copies: LogicalDOC's exist only in its install script. A
    test fails when a fresh database's templates differ from them, as after a sync that changes LogicalDOC's.
  - Text written in the Classic Interface that wouldn't be kept is shown with why and no preview, and LogicalDOC sends
    from it until it's saved or restored. The upstream sender isn't changed.
  - The service is `healdan-core`'s `admin.messages.EmailMessages`, the routes `healdan-api`'s
    `AdminEmailMessagesResource`, and a save and a restore are recorded as `email-message.changed` and
    `email-message.restored`. No upstream file is edited.

### 7.7 Settings › Properties

Three tabs over LogicalDOC's `Healdan profile` template and attribute set. No new table.

- **Class and Subclass.** Classes on the left, with how many Subclasses and documents each has and which is the
  default; the chosen Class's Subclasses on the right. Add, rename and reorder by drag.
  - **Rename updates what holds the old word (call):** documents, folders (workspace templates' folders included),
    search folders' rules, and the Default Class setting, in one transaction, and the documents are queued for the
    indexer. Earlier versions keep the word they were filed under.
  - **Remove is offered only when nothing uses it:** no document, folder or search folder, and it isn't the Default
    Class. The server checks again.
  - **Items in the Trash and among removed items count (call):** a rename updates them, so a restore never brings
    back a word no list offers, and they block Remove. The refusal says how many of the holders are in the Trash,
    since the administrator can't see them in the list's count otherwise.
  - Names are unique among Classes, and among one Class's Subclasses, compared without case and trimmed.
    **Correction (2026-12-09, from the build):** a Subclass's name is unique among every Class's Subclasses, not
    only its own Class's, compared the same way: LogicalDOC's unique index on options ignores which Class a Subclass
    belongs to, so two Classes can't each have a Subclass called "General".
- **Custom Properties.** The properties the firm adds: name, kind (Text, Number, Date, Yes or No, List, Person),
  choices for a List, and how many documents hold a value.
  - **A custom property is always optional (call, from the builder's review).** The mockup's Required isn't built:
    filing an email, the helper's save, a dragged upload and Copy To… show no form, so a required property would
    either stop them or mean nothing. **Add Property** and **Edit…**.
  - The kind can't change once the property exists. The name people see can; the internal name is made once from it.
  - A List's choices follow Class's rules: rename updates the documents, remove only when unused.
  - **Remove** is in the Edit dialog, offered only when no document or folder holds a value.
  - A custom property is inherited from folders, as `ProfileSchema` already treats one, and the User app shows it in
    a document's properties with no change.
- **Built In.** Client, Matter, Class, Subclass, Author, Typist, Comments, the old document number and the email
  fields, read-only, each with a sentence on where its value comes from.

`HealdanHooksImpl` already refuses deleting the profile's attribute set or its Class and Subclass. The routes here
never offer what it refuses, and add the guard it lacks: nothing on this page removes or retypes a built-in property.

### 7.8 Settings › Indexing

- **Which files are indexed:** index files named (patterns, empty means all), but never files named, and what
  happens when a file's text can't be read.
- **How hard the indexer works:** give up on one file after so many seconds (at least 10), the text kept from one
  file (0 all of it), and files read at once (1 to 8), which is the reindex's too.
- A note says a change applies from now on, and links to Reindex on Search Index.

The page writes the keys the code reads: the default tenant's for the patterns, the choice and the time limit, and
the global `index.maxtext` (where the page's 0 is the key's -1) and `threadpool.IndexerTask.max`. The builder reads `IndexSettings` and CE's indexer to word the
text-can't-be-read choices and the text limit's unit as they really behave, and says on the page if a field needs a
restart.

> **Correction (2026-12-09, Phase 4's build).** Three things the build found CE does differently from these words:
> - **"Never files named" is "never the text of files named".** A file the exclude patterns name is still indexed by
>   its properties (its name, Class and the rest); only its text is never read. It's set to Skip only where the
>   properties-only patterns, which the page doesn't show, leave it out too. The page and the manual say so.
>   **Corrected again (2026-12-09, Phase 4's final review):** that holds for CE's save, Healdan's reindex and Try Again,
>   not for CE's own Indexer, which checks only the include and exclude patterns (`Indexer.processDocument`) and sets
>   such a file to Skip, with no entry, at its next run; a reindex leaves a Skip alone. So a new file the excludes name
>   isn't found at all, unless a reindex or Try Again reaches it before the Indexer does; one indexed before its name
>   was excluded keeps its entry until a reindex, which indexes it by its properties alone (`ExcludedFilesTest`). The
>   page, the contract and the manual say this now.
> - **The text kept is in characters**, not megabytes as the mockup drew it: CE cuts the text with `substring`. 0 is
>   still all of it.
> - **Files read at once stays 1 to 8,** and the reindex reads that many at once, but LogicalDOC's Indexer reads 5 at
>   once at most whatever the number, as its pool's size is fixed when the pool is made. The page and the manual say
>   so. No field needs a restart.

### 7.9 Settings › About

Read-only. **Healdan:** version, build, licence, the credit to LogicalDOC Community Edition (which stays through any
rebrand) and a link to the docs. **This server:** public address, database and its version, Java and memory, system,
time zone. Tabs: **Parts** (each plugin and its version), **Environment** (as `EnvironmentDataServlet` lists it,
with the same masking) and **Open-Source Notices** (the apps' `notices.txt`). **Download as a Report** saves the
page as a text file, masked the same way, for a support request.

### 7.10 Monitoring › Checked Out

Everyone's check-outs: doc #, title, matter, who it's checked out to (a link to their page), what holds it (the
device and app, or the browser), and since when, with an age over 30 days marked. Filters: a search for a person, a
search for a matter, and Older Than. **Release…** on a row or on several chosen rows asks first, in the words a
person's page uses, and uses the same release.

### 7.11 Monitoring › Signed In

The sessions open now: the person, what they're signed in through (the browser, or a device and its app), when they
signed in, when they were last active, and the address it came from (owner accepted). A search for a person, and a
filter by what they're signed in through.

**Sign Out** ends that one session. For a device it revokes that device's sign-in, as Revoke on the person's page
does, since a device would otherwise open a new session at its next call (call). The administrator's own session has
no button. Sign Out Everywhere stays on the person's page.

### 7.12 Workspace Templates › Deleted

A second tab on Workspace Templates: each deleted template with its folder count, who deleted it, when, and until
when it's kept. **Restore** puts it back in the Templates Store with its folders, handing `TrashRestore` the
Templates Store as the target, as a deleted Store restores. A name now taken is handled as a Store's restore handles
one. After Removed Items Kept the nightly job destroys it, as now.

> **Correction (2026-12-10, Phase 5's build).** What the build settled, beside these words: Signed In is at
> `/admin/signed-in`, as `sessions` is a segment §6.3 forbids, and Sign Out asks first, as every dangerous action does.
> A session is named by an opaque key, an HMAC of LogicalDOC's session id under a key made at each start, so the routes
> are `DELETE /v1/admin/sessions/{key}` and a key from before a restart is `404`; "the administrator's own session" is
> the one they're using now, and another of their account's is signed out like anyone's (`409 own-session` for the
> current one). "The browser" is any session no device token opened, and a device idle past the session time-out has
> no open session, so it isn't listed. Checked Out lists the reader's tenant's check-outs, sorted and paged in Java, and
> Release tries every chosen row, keeping only the refused ones in its question. Deleted templates restore through
> `POST /v1/admin/templates/deleted/{trashItemId}/restore`, and a removed template is listed and restorable until the
> nightly job destroys it, as a removed Store is, not only within Removed Items Kept.

### 7.13 Server Log › Detail Levels

A second tab on Server Log. It lists only the parts of the server whose level differs from what shipped, each with
its level (Error, Warning, Info, Debug, Trace), what it shipped as, and **Reset**. **Add a Part…** takes a logger's
name, suggesting Healdan's own packages. Nothing can be set quieter than Error (call), and the root logger isn't
offered. A caution says Debug writes far more. A changed level survives a restart and the tab's name counts them, so
one left on is seen.

## 8. The Server

- **Routes** follow `healdan-api/CLAUDE.md` and `admin/CLAUDE.md`: `@AdminRoute(area)`, never `@Public`, in
  `openapi-admin.yaml` in the same change, the check order `400`, `404`, `422 validation`, `409 refused`, problems
  with stable codes.
- **Records.** Every change writes `hd_admin_event` through `AdminEvents`, in the change's transaction where it has
  one and `recordAfter` where it writes `context.properties`. Each new action's key is in `AuditWordsTest`'s sources.
- **Where a setting is written.** `hd_setting` through `HealdanSettings` for Healdan's, and `ContextProperties` for
  LogicalDOC's, written once per save. A page that holds both writes Healdan's in a transaction first, then
  LogicalDOC's, and a failure of the second is reported as a failed save with the first rolled back where it still
  can be; the builder says how in the plan.
- **Reads go through the classes that already own each setting** (`HealdanSettings`, `SignInProviders`,
  `MatterNumbering`, `DocNumberCounter`, `ApiTokens`), so the Classic tabs and the new pages can't disagree while
  both exist.
- **Text a person types** passes `StorableText.holds`, and is trimmed before SQL compares it.
- **No new table is expected.** If the build needs one, it's a new Flyway script and the move's `TARGET_VERSION`
  stays as it is.

### 8.1 Routes (call: names are the builder's to adjust)

All under `/v1/admin`.

| Area | Routes |
|---|---|
| `SIGN_IN` | `GET /sign-in`; `PUT /sign-in/options`; `PUT /sign-in/order`; `POST /sign-in/providers`; `GET`, `PUT`, `DELETE /sign-in/providers/{id}`; `POST /sign-in/providers/{id}/check`; `GET /sign-in/providers/{id}/linked`; `POST /sign-in/providers/{id}/unlink-all` |
| `PEOPLE` | `POST /users/{id}/unlink` |
| `SETTINGS` | `GET`, `PUT /settings/firm`; `POST /settings/firm/next-document-number`; `GET`, `PUT /settings/access`; `GET`, `PUT /settings/documents`; `GET`, `PUT /settings/email`; `POST /settings/email/test`; `GET`, `PUT /settings/indexing`; `GET /about`; `GET /about/report` |
| `SETTINGS` | Properties: `GET /properties`; `POST`, `PUT`, `DELETE` for a Class, a Subclass and a custom property; `PUT` for each list's order |
| `MONITORING` | `GET /checkouts`; `GET /sessions`; `DELETE /sessions/{id}`; `GET /log/levels`; `PUT`, `DELETE /log/levels/{logger}` |
| `MATTERS` | `GET /templates/deleted`; `POST /templates/{id}/restore` |

Lists that can grow long (Checked Out, Signed In, Linked People) are paged and sorted on the server, as the app's
other lists are.

## 9. The Removals

### 9.1 WebDAV, CMIS and REST (owner)

After Stage 2 every address under `/webdav`, `/service/cmis` and `/services` answers `404`, whatever
`context.properties` says, with no setting to bring them back. The mechanism is the builder's, in `healdan-core`
with no upstream edit, as `SoapRemover` removes SOAP: removing CXF's REST server definitions, and refusing the
WebDAV and CMIS servlets' paths before they run. A test in the image proves each answers `404` signed in and signed
out.

### 9.2 What used REST

The Docker tests sign in, upload, search and reindex through `/services/rest` in about thirty places. The removal's
pull request moves each to Healdan's API (`/api/v1`, with its web session or an API key) first, in the same change.
`test-api.sh`'s checks that a device token is refused by REST become checks that REST is gone.

Two exceptions (call). `move-fixture/make.sh` drives a checkout of the last MariaDB release, where REST exists, and
stays as it is. `test-storage.sh`'s download-ticket check goes: no route of Healdan's makes a ticket.

### 9.3 Settings fixed at start (call)

A step at every start, in `healdan-core`, sets these whatever they held, and logs a line when it changes one:
anonymous sign-in off (`default.anonymous.enabled`), geolocation off (`security.geolocation.enabled`), every event
recorded (`default.history.events=all`), and `webservice.enabled`, `webdav.enabled` and `cmis.enabled` false. An old
`?anonymous=` link then reaches the sign-in page.

### 9.4 What's lost

- WebDAV drives, CMIS clients and anything scripted against LogicalDOC's REST stop working. The upgrade notes say so
  first.
- Notes on documents can no longer be read or written by any route (#345).
- LogicalDOC's proxy settings have no screen. Microsoft 365 mail behind a proxy is the one thing that read them; the
  values stay in `context.properties` and keep working.

## 10. Delivery (owner: this order, a pull request each)

1. **Sign-In**, with Unlink on a person's page, and the `SIGN_IN` area.
2. **Settings, part one:** the Settings group, the `SETTINGS` area, Firm, Passwords and Sessions, Email, Documents.
3. **Properties.**
4. **Indexing, About and Detail Levels.**
5. **Checked Out, Signed In and Deleted Templates.**
6. **The removals** (§9), with the Docker tests moved off REST.

Each pull request changes the Admin app's strings that send an administrator to the Classic Interface for what it
now covers, and the docs pages §13 names for it.

## 11. Decisions Made in This Session

| # | Decision | Who |
|---|---|---|
| D1 | All of Stage 2 in one spec, built in phases, sign-in first | owner |
| D2 | Each screen's future as §5's table | owner, on Claude's proposal |
| D3 | WebDAV and CMIS deprecated: off and out of the UI | owner |
| D4 | LogicalDOC's REST removed too | owner |
| D5 | Settings is a group in the left pane (A), not one entry with tabs | owner |
| D6 | Sign-In, the seven Settings pages and the five other pieces as the mockups draw them | owner |
| D7 | A route and a record per settings page, saved where each setting lives today | owner |
| D8 | The delivery order of §10 | owner |
| D9 | Everything marked (call) | Claude |
| D10 | After Stage 2 (#373): Copies of Sent Email on Email, warning on who can read the folder and on a folder that can't hold copies (the page and Needs Attention); no Use user's email as sender; Message Templates designed apart, after | owner, 2026-12-11 |
| D11 | After Stage 2 (#373): Messages on Email, for the six emails Healdan still sends, in English, with each message's values, a live preview, Send Me a Test and Restore Default; no Add; text limited to a list, as a template runs on the server (§7.6) | owner, 2026-12-11; the list is Claude's call |

## 12. Files

### 12.1 Upstream files

None expected. Any the build needs is added here and to `docs/reference/upstream-edits.md`, with its test in CI's
`UPSTREAM_TESTS`.

### 12.2 Fork-owned files

New packages under `com.logicaldoc.healdan.admin` (`signin`, `settings`, `properties`, `about`, with a `CLAUDE.md`
each where the others have one), resources under `healdan-api`'s admin package, `openapi-admin.yaml`, the Admin
app's views, strings and addresses, its end-to-end specs, the removal's classes in `healdan-core`'s `web` package,
and the Docker tests.

## 13. Docs (each with the phase that ships it)

- **Administrator's manual** (`site/content/admin/`):
  - 1: a Sign-In page for the Admin app; `healdan-settings/` and the Install manual's `sign-in/` pages point to it;
    `users-and-groups.md` gains Unlink.
  - 2: pages for Firm, Passwords and Sessions, Email and Documents; `healdan-settings/`, `system/outgoing-email.md`
    and `system/interface-settings.md` are rewritten around them.
  - 3: `system/property-templates/` is rewritten for Properties.
  - 4: `system/search-and-indexing/`, `system/system-information.md` and `monitoring/server-log/`.
  - 5: `system/reports/`, `workspace-templates/` and a Monitoring page each for Checked Out and Signed In.
  - 6: `system/webdav-cmis-and-web-services.md` says they're gone and what to use; the Install manual's known
    limitations and upgrade notes say so first.
  - `the-admin-app/` follows the left pane in every phase.
- **Developer Guide:** the API page (the admin routes), tests (the Docker tests' way in), and how Healdan extends
  LogicalDOC (the removals).
- **`CLAUDE.md` files:** the root file's notes on REST and notes; `healdan-api/`, `healdan-core/`'s admin index and
  each new package; `docker/tests/`.
- **`docs/ROADMAP.md`:** the Admin app row, as each phase merges.

## 14. Testing and Acceptance

### 14.1 Automated

- **`healdan-core`:** each new record and rule on PostgreSQL through `AbstractHealdanTestCase`: a rename that
  updates documents, folders, search folders and the default; removal refused while in use; a settings save that
  writes all or nothing; secrets absent from the event; the start step's fixed settings; a level that survives a
  restart of the logging configuration.
- **`healdan-api`:** every route through `ApiTestCase`: its area, `403` for a non-admin and for a device token, the
  check order, each refusal's code, and that no answer carries a secret. `RouteCoverageTest` and `AdminRoutesTest`
  cover the contract.
- **The Admin app:** Vitest for each view (the checks said before the button, the unsaved-changes question, locked
  fields), and an end-to-end spec per screen in `healdan-web/web/e2e`, on the sign-in overlay for Sign-In.
- **The image:** `/webdav`, `/service/cmis` and `/services` answer `404`; the Docker tests pass with no call to REST.

### 14.2 Acceptance (owner)

On the owner's server, after the last phase, without opening the Classic Interface:

| # | The owner… | And sees |
|---|---|---|
| 1 | Opens the Authentik provider, runs Check, adds a group map row and saves | The check's answer; the row kept; the change in the Audit Trail |
| 2 | Unlinks a test person from their page | The dialog's words come true: a password email, devices signed out |
| 3 | Changes the minimum password length, then sets a shorter password for a test person | The password refused with the new rule |
| 4 | Sends a test email | It arrives, from the From address |
| 5 | Lowers the largest file, then uploads a bigger one in the User app | The upload refused |
| 6 | Renames a Subclass that documents use | Those documents show the new word, and a search by it finds them |
| 7 | Adds a custom property, then sets it on a document in the User app | The value kept |
| 8 | Releases someone's check-out from Checked Out | The document free |
| 9 | Signs a session out from Signed In | That browser back at the sign-in page |
| 10 | Deletes a workspace template and restores it | It's back with its folders |
| 11 | Turns a part of the server to Debug, reads the log, resets it | More lines, then the usual |
| 12 | Opens `/webdav`, `/service/cmis` and `/services/rest` | `404` for each |

## 15. Left to the Builder

- Route names, record shapes and the split of work inside each phase.
- How WebDAV, CMIS and REST are removed (§9.1), so long as no upstream file is edited and the image's test holds.
- How a page that writes both stores keeps "all or none" (§8).
- The wording of each field's hint and refusal, within `site/CLAUDE.md`'s rules and the app's strings conventions.
- The unit and the choices on Indexing that depend on how CE behaves (§7.8), and whether a field needs a restart.
- Which facts About can show: a build's commit is shown only if the image records one.
- How Signed In tells a browser session from a device's (§7.11), from what `PersonSessions` and `ApiTokens` hold.
- Whether a changed log level is kept by `LogConfigurator`'s file or by a row Healdan applies at start (§7.13).
