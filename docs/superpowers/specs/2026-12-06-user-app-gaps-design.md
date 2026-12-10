# The User app's remaining gaps, and closing the Classic Interface to non-admins: design

- **Date:** 2026-12-06
- **Status:** designed with the owner on 2026-12-06, question by question and through the mockup in
  [`2026-12-06-user-app-gaps-mockups/`](2026-12-06-user-app-gaps-mockups/README.md), from
  Healdan-Project/healdan#345's "Should add before the cut" list and its block. The owner approved it the same day.
  **Built** on 2026-12-06 and 2026-12-07, in six pull requests, as D15 says: Restore This Version (#355), Links
  (#357), Copy To… (#359, with #365 lowering the folder copy's limit to 50), Download as ZIP (#364), Permissions
  (#366), and the block, the sixth, with no upstream edit (§12).
- **Follows:** the [must-fix design](2026-12-06-classic-must-fix-design.md) (its §8 left all of this out) and the
  [sign-in page design](2026-12-06-sign-in-page-design.md) (its §2.2 left the block out). Both have merged.

**(owner)** marks what the owner decided, and **(call)** marks Claude's proposal, which the owner can overrule. Where
the mockup and this document differ, this document wins.

## 1. Why

The Classic Interface (LogicalDOC's GWT UI at `/frontend.jsp`) is to close to everyone but administrators, on the
server and not only in its menus. Before it does, the User app has to cover what a non-admin would lose from daily
work. #345 lists seven such items. The owner took five and left two out:

- **In:** restoring an earlier version, links between documents, copying a document or a folder, downloading several
  documents or a folder as one ZIP, and permissions on a document and on a folder. Then the block itself.
- **Out (owner):** notes and messages. Neither is used on the owner's server (no notes, no messages, 2026-12-06).
  After the block a non-admin can read neither; §11 says what that leaves.

On the owner's server on 2026-12-06 there were 56 live documents, five people, two `attachment` links, one document
with permissions of its own, and three non-admins in LogicalDOC's `author` group, the only people the block changes
anything for.

## 2. Goals, non-goals and anti-goals

**Goals.**

- A non-admin does each of the five things in the User app, by Healdan's rules, checked on the server.
- A matter's owners (a group an administrator gave Full Access on the matter) adjust who can use its folders and
  documents day to day, without an administrator. **(owner)**
- After the last pull request, no signed-in non-admin can load the Classic Interface or call its services.
- No upstream file is edited. If the build finds it needs one, it is listed in §12 and in
  `docs/reference/upstream-edits.md`, kept to a small hook.

**Non-goals.**

- Notes and messages (owner). Linking two documents by hand (owner: read and remove only). Apply to Subfolders, the
  25-permission view, Stores' and templates' permissions: these stay in the Admin app.
- Making a document private by its own permissions. LogicalDOC can't (§9.1); ethical walls (M7) will revisit it
  (owner).
- A switch that lets non-admins back into the Classic Interface (owner: always on).
- Copying or zipping in the background as a job. Both are one request with a limit (§7.4, §8.3).
- The Admin app's Stage 2 (#343), including a screen for the three new limits.

**Anti-goals.** These would make the work a failure even if it ran:

- A copy that carries access from one matter into another (a document's own permission rows, or a link the reader of
  the copy shouldn't see).
- A ZIP or a copy that gives someone a file they couldn't download one at a time, or that reveals the name or the
  existence of something they can't read.
- A permissions change in the User app that breaks the rules the Admin app keeps (a folder granting more than its
  parent, the owner's row, the read-only cap), or that locks out the person making it.
- The block cutting off anything that isn't the Classic Interface: sign-in, the API, the helper and the add-ins,
  WebDAV, CMIS, REST, shared links, the links in LogicalDOC's notification emails.

## 3. Decisions

| # | Question | Decision |
|---|---|---|
| D1 | Which "Should add" items | **(owner)** Copying a document or folder, links, restoring a version, ZIP, permissions. Not notes, not messages. |
| D2 | Who changes permissions | **(owner)** Anyone who holds Security on the folder or document, directly or through a group. Security comes only from the matter's setup: creating a folder gives its creator nothing extra. |
| D3 | A fourth level between Read/Write and Full Access | **(owner)** No. A matter's owners get Full Access. |
| D4 | Folders too, or documents only | **(owner)** Both. A lawyer or paralegal who adds folders needs to adjust them. |
| D5 | A copy's link to its source | **(owner)** A checkbox in the Copy To… picker only, **Link the copy to the original**, off by default. |
| D6 | Links in the app | **(owner)** Read and remove. Nobody links two documents by hand. |
| D7 | Who may take a ZIP | **(owner)** A selection of documents: anyone who can download them. As soon as a folder is in the selection: the Export permission on that folder. |
| D8 | A way back from the block | **(owner)** None. Always on, no setting. |
| D9 | Where a document's permissions show | **(owner)** An **Access** tab in the details panel to look, and a dialog to change (mockup scene 1, A). A folder has no details panel, so it gets the dialog from its menus. |
| D10 | Where links show | **(owner)** A **Links** section at the foot of the Properties tab, only when the document has one (scene 3, L1). |
| D11 | Where Restore is offered | **(owner)** Both: an icon on each earlier version, and the version's right-click menu (scene 5, R1 and R2). |
| D12 | The toolbar | **(owner)** It is icons with tooltips and a More menu. Download as ZIP is the existing Download icon working for several items; Copy To… and Permissions… go in More and the right-click menus. |
| D13 | A document's own permissions | **(owner)** Shown as they are: the folder's list, read-only, and **Exceptions for This Document** (§9.1). No change to how LogicalDOC evaluates them. |
| D14 | Which groups a non-admin can pick | **(owner)** Every group, by name, as every person already is. |
| D15 | Delivery | **(owner)** One pull request per feature, the block last: Restore, Links, Copy To…, Download as ZIP, Permissions, the block. |
| D16 | What Restore brings back | **(call)** The file only. Properties, the file name and where it's filed stay as they are now. LogicalDOC's own Promote also brings back the old version's properties. |
| D17 | What a copy carries | **(call)** The file and its properties. Never permissions of its own, notes, links (but D5's), a legacy doc #, a check-out, a lock or the immutable flag. |
| D18 | Copying a folder with things inside the person can't use | **(call)** They are left out and counted, as in a ZIP. A move refuses instead, as moving hidden things is dangerous; leaving them out of a copy isn't. |
| D19 | A matter's own folder | **(call)** Its permissions can be changed in the User app too, by someone with Security on it, under the Admin app's rules (the owner's row stays, everyone on it must be able to see the Store). Without that a matter's owners couldn't add a person to the matter, as no folder inside may grant what the matter's own folder doesn't. |
| D20 | Document copy's permission on the target | **(call)** Write on the target folder, as filing and moving a document need. A folder copy needs Add, as a folder move does, and Write too when the tree holds a document the person can copy, as its documents are filed into folders that follow the target; a copy of folders alone needs only Add, as New Folder does. (In the session the owner was shown "Add" for both.) |
| D21 | Limits | **(call)** A ZIP: at most 1,000 documents and 2 GB. A folder copy: at most 50 documents (changed after the build: 200 until the owner lowered it on 2026-12-07, as each copied document takes about 1.2 seconds, so 200 took about four minutes in one request; §7.2). Each is a setting in `hd_setting` with that default and no screen yet (#343). A folder copy also makes at most 1,000 folders, a fixed cap in the code rather than a setting (the final review), and a ZIP takes at most 1,000 folders, the same cap (the ZIP's task review). |
| D22 | Classic-only servlets beside the page | **(call)** The block closes them to non-admins too (§10.2), not only the page, its RPC and its data. |

## 4. Approaches

Three ways of building it were weighed.

1. **Healdan's own API routes over LogicalDOC's server code, a pull request per feature, the block last (chosen).**
   Each feature is a route in `healdan-api`, a screen in the User app, tests and its User Guide page. The owner's
   server can take each as it merges, and non-admins aren't cut off until what they'd lose is in the app.
2. **Server first, then the app**, as Folders and the Trash went. Fewer pull requests, but nothing is usable until
   the second lands and each is large to review.
3. **The block first.** The fastest cut, but non-admins lose copying, links and permissions meanwhile.

Within 1, each feature calls LogicalDOC's managers and DAOs from Healdan code, and never exposes LogicalDOC's own
servlet or reuses its ready-made operation where that operation breaks a decision above:

- `/zip-export` checks Download where D7 wants Export, builds the whole archive in memory, names nothing it left out
  and is among the servlets the block closes.
- `DocumentManager.promoteVersion` brings back old properties (D16), does nothing without saying so on a held or
  immutable document, and can leave the document checked out when its check-in fails.
- `FolderDAO.copy` copies documents the person can't read, keeps each document's own permission rows whatever is
  asked (D17), runs the tree as one transaction whose version rows can be lost, and leaves files behind on a
  rollback.
- `FolderAccessService` is right but for its first line: it refuses everyone but an administrator.

## 5. Restore This Version (pull request 1)

### 5.1 What it does

For someone with Write on a document nobody has checked out or locked: an earlier version's file becomes a new
version at the top. Nothing between is lost.

- It is a save, and follows the save's rules (`VersionResource.save`): the document's lock, the retry when another
  write overtakes it, the doc ID stamp in the file (the restored file is stamped with the new version, as an upload
  is), and the email once-per-matter check on a check-in.
- The new version is a new major version (`VersionResource.nextVersion(document, true)`), as Upload New Version
  makes (`kind: version`): the Versions tab names a version by its major number, so the restored file is a new
  Version at the top (in the approved mockup, Version 2 becomes Version 4).
- Its comment is set by the server: `Restored from Version {n}`, with `{n}` as the Versions tab shows that version.
- **(call, D16)** The document's properties, name and folder don't change. If the old file's extension differs from
  the document's current one (a `.doc` that later became a `.docx`), the document's name takes the old extension, as
  the content is that kind again.
- If the save fails after the check-out it makes, the check-out is released, so the document is never left held.

### 5.2 Route

`POST /v1/documents/{docNumber}/versions/{version}/restore`, no body, on both routes (token and web session), answers
`200` with the `DocumentView`. `{version}` is a row's `version` as `GET …/versions` lists it; the file restored is
that row's `fileVersion`, so a row that kept its file (a rename, a move) restores the file it shows.

Checks, in order: `404` (the document or the version isn't there, or can't be read); `403 forbidden` (no Write);
`409 checked-out`, `locked` or `held-elsewhere` (any hold, the caller's own included: check in or release first);
`409 refused` for an immutable or archived document or a rule's veto, as the save answers them; `409 already-current`, a new code, when
that file is the current one; `409 already-filed` when the old file is an email the matter holds elsewhere.

No new capability flag: the app offers Restore on a row when the document's `canEdit` is true, the document isn't
held by anyone, and the row's `fileVersion` isn't the current one.

### 5.3 In the app

- On the Versions tab each earlier version's row gets a third small icon after Preview and Download, with the tooltip
  **Restore Version {n}** (scene 5, R1).
- Version rows get a right-click menu, which they don't have today: Preview Version {n}, Download Version {n},
  Restore This Version… (R2). It follows the context menu's rules in the M6 spec §10.5, keyboard included.
- Both ask first: **Restore Version {n}?**, saying who saved it and when, the number it becomes, and that the others
  stay. Then a toast, and the Versions tab shows the new version.
- No Undo: restoring another version is the way back.

## 6. Links Between Documents (pull request 2)

### 6.1 What a link is

LogicalDOC's `ld_link`: two documents and a type. Healdan makes two types and shows any other as plain:

| Type | Made by | First document | Second document | Shown on the first as | Shown on the second as |
|---|---|---|---|---|---|
| `attachment` | filing an email with its attachments, and Save to Matter (M5) | the email | the attachment's document | Attachment | Attached to |
| `copy` (new) | Copy To… with the box ticked (§7) | the copy | the source | Copied from | Copy |
| anything else | the Classic Interface, SOAP | | | Linked | Linked |

### 6.2 Routes

- `GET /v1/documents/{docNumber}/links` answers a `Page` of `LinkView`: the link's `id`, its `kind` (`attachment`,
  `attached-to`, `copied-from`, `copy` or `linked`), and the other document as the lists show one (doc #, name, kind
  of file). It needs Read. A link whose other end is deleted, outside the Stores or unreadable to the caller isn't
  listed. The page also says `canRemove`.
- `DELETE /v1/documents/{docNumber}/links/{id}` answers `204`. It needs Write on the document named **(call)**, and
  answers `404` for a link that isn't this document's or whose other end the caller can't read.

Removing a link deletes its row for good and recounts both documents' `ld_links`. LogicalDOC's own delete only marks
the row, and its unique key on the pair and type still counts marked rows, so the same pair could never be linked
again; the builder confirms that with a test before relying on it. Writes follow `EmailFiling.link`: outside a
transaction, read back, retried.

Removing an `attachment` link is allowed. The email's reading pane then offers Save to Matter for that attachment
again, as it reads these links; the User Guide says so. The builder checks that `MessageResource` reads only
`attachment` links, so a `copy` link on an email is never taken for a filed attachment.

### 6.3 In the app

A **Links ({n})** section at the foot of the Properties tab, drawn only when the document has a link (scene 3, L1).
The app asks for the links when the details open; `DocumentView` gets no count, as LogicalDOC's counter goes stale.
Each row is the other document's icon and name, which opens it (`/app/doc/n`), with `# n · kind` under it, and a
Remove button when `canRemove`. Remove asks first (**Remove this link?** Both documents stay).

## 7. Copy To… (pull request 3)

### 7.1 A document

`POST /v1/documents/{docNumber}/copy` with `{folderId, link}` (`link` false when left out) answers `201` with
`{document, linked}`: the copy's `DocumentView`, and whether the link asked for was made.

Checks, in order: `400`; `404` (the document or the folder can't be read); `409 filing-rule` (the target is a Store,
a matter's top level, a search folder or outside a matter); `403 forbidden` with `cause` `no-download` (Download on
the source) or `no-write` (Write on the target, D20), and for a password-protected source; `409 refused` for an
alias, with "Copy the document it points to." **(call)**; `409 already-filed` for an email the target matter already
holds, its own matter included.

The copy **(D17)**:

- is a new document: a new doc #, the first version, from the source's current file, Date Filed now;
- keeps the source's name and its properties, as a new filing in the target would: Client and Matter are the
  target's, a value the target folder sets is taken where the source's was blank or the same, and a different value
  is kept as the document's own (`Inheritance.applyOnCreate`);
- has no permission rows of its own, no notes, no links but §7.3's, no legacy doc #, no hold, and isn't immutable
  even if its source is;
- an email's copy is recorded as that message in the target matter, as a filed one is.

A check-out or lock on the source doesn't stop a copy, which takes the last file saved. LogicalDOC records
`event.copyed` on the source, with where the copy went; the copy's own history starts with its filing.

### 7.2 A folder

`POST /v1/folders/{id}/copy` with `{folderId, link}` answers `201` with `{folder, folders, documents, leftOut,
failed}`: the new folder's `FolderView`, how many folders and documents were made, how many things were left out, and
any document that failed, by name with the reason.

What can be copied is a folder inside a matter (kind `folder`), into a matter's own folder or a folder inside one.
Checks, in order, before anything is made:

1. `404`, then `409 not-copyable` (a new code: a matter's own folder, a Store, a search folder, or a target that is
   the folder itself or inside it). A template's folder is `404`, as the public API never shows a folder outside a
   Store.
2. `409 filing-rule` for the target, and `403 admins-only` with `cause` `into-top-level` where a move would say it.
3. `403 forbidden` with `cause` `no-add` (Add on the target, D20), then `403 forbidden` with `cause` `no-write`
   (Write on the target, D20), asked only when the tree holds a document the person can copy.
4. `409 name-taken` when the target already has a folder of that name. **(call)** No renaming on the way in.
5. `413 too-large` when the tree holds more documents the person can copy than the limit, or more than 1,000 folders
   the person can read, the folder itself included (D21). The reading of the tree stops once either is passed. The
   limit on documents is 50 by default (changed after the build: the owner lowered it from 200 on 2026-12-07; a
   copied document takes about 1.2 seconds, so 200 took about four minutes in one request, and 50 take about one).
6. `409 already-filed`, naming the first email, when an email that would be copied is one the target matter already
   holds, or two that would be copied are the same message. Only the emails the person can read and download count:
   `OncePerMatter.checkSubtreeCopy` checks every email in the tree, so using it as it is would refuse the copy over
   an email the person can't see. This needs a variant of it that takes the documents to be copied.

Then Healdan walks the tree itself:

- Each folder the person can read is made under the target, following its new parent's permissions, with the
  source's name and its own property values.
- Each document the person can read and download is copied by §7.1's rules, and commits on its own.
- **(D18)** A folder the person can't read, a document they can't read or download (or open, one protected by a
  password), a search folder and an alias are left out and counted in `leftOut`. Nothing says which.
- A document that fails on the way (storage, a rule) goes in `failed` and the copy goes on. So a copy that stops
  half-way leaves what it made; the answer and the toast say what was made.
- With `link`, every copied document is linked to its own source.

### 7.3 The link

Type `copy`, the copy first and the source second (§6.1), written after the copy is stored, as §6.2 writes. If it
can't be written the copy stands and `linked` is false; the app's toast then says the copy was made without its link.
LogicalDOC's own "copy links" option, which gives the copy its source's links to third documents, is never used.

### 7.4 In the app

- **Copy To…** is in More (⋯), a document's, a folder's and a selection's right-click menus, the tree's ⋯ and the
  folder heading's ⋯, after Move To… (scenes 1 and 6).
- It opens the Move To… picker in a copy mode: the title **Copy "{name}" to…** (or the count), the button **Copy
  Here**, its own reasons for a greyed-out place (no "Already there"; "You can't add here"), and the checkbox **Link
  the copy to the original**, unticked. `MovePicker` gets a mode for this; it isn't copied.
- Several selected items are one call each, one after another, as moves are (`eachItem`), with the Refusals dialog
  for what couldn't be copied.
- The toast names where the copy went, with **Show**: for one document its doc #, for a folder its counts and "2
  were left out" when some were. A folder copy shows that it's working while its one request runs.
- No Undo: the copy can be deleted.

## 8. Download as ZIP (pull request 4)

### 8.1 Who and what (D7)

- **Documents in the selection:** each needs Download. One without it, or password-protected, is left out and
  counted. If none is left, `403 forbidden`.
- **A folder in the selection:** needs Export on that folder (`403 forbidden` with `cause` `no-export`). Inside it,
  at every level, the folders the person can read and the documents they can download go in; the rest is left out
  and counted. Aliases and search folders are left out.
- Only each document's current version goes in.

### 8.2 Routes

Both take the selection as repeated query parameters, `doc` (doc #s) and `folder` (folder ids), 200 at most together
(`400` beyond), as a download has to be a `GET` for the web session to allow it as a plain navigation. **(call)**
200 is a list's page, and keeps the address well inside Tomcat's 8 KB limit for a request's line and headers and a
proxy's; the app greys Download as ZIP out beyond it, saying to select fewer or the folder.

- `GET /v1/zip/plan` answers `{name, documents, bytes, leftOut}`, or the refusal. The app calls it first, so a
  refusal arrives as an ordinary problem and the toast has its numbers.
- `GET /v1/zip` answers the archive, streamed (`application/zip`), named `{folder}.zip` for one folder alone and
  `Documents.zip` otherwise. It makes every check `plan` makes before its first byte, and opens nothing it then
  can't read: if the store can't be reached it answers `503 storage-unreachable` first.

In the archive a selected document is at the top and a folder's tree is under the folder's name. Two entries that
would share a path get ` (2)`, ` (3)` before the extension.

### 8.3 Limits and the record (D21)

- Over 1,000 documents, 2 GB of files or 1,000 folders, the folders named included, both answer `413 too-large`. The
  reading stops as soon as a limit is passed, as the folder copy's does (§7.2), so the answer says the limit and that
  the selection holds more, not the whole size asked for, which only reading all
  of it would give. The settings are `zip.maxDocuments` and `zip.maxBytes`; the folders' cap is the folder copy's
  fixed one, not a setting; the folder copy's (§7.2) setting is `copy.maxDocuments`.
- Each document that goes in is recorded as downloaded (`event.downloaded`, as `/content` records it), and each
  folder named gets LogicalDOC's folder event `EXPORTED`. Nothing is recorded for what was left out.
- Before the first byte the download opens the first document's file and the first file of each other Store it takes
  from, as each Store has a storage backend of its own, so storage that can't be reached is a `503`.
- A file that fails once the stream has begun cuts the archive short, and the browser shows a failed download: the
  archive is left with no central directory, and the connection is closed with no end to the body (Tomcat's
  `CLOSE_NOW`, as CXF would otherwise end the body cleanly). That can't be reported better from inside a stream.

### 8.4 In the app (D12)

- The toolbar's **Download** icon, greyed out today when several are selected, works there and for a folder, with
  the tooltip **Download as ZIP**. With a folder in the selection and no Export on it, it stays greyed out and the
  tooltip says **Download as ZIP: you need the Export permission on {folder}** (scene 6).
- **Download as ZIP** is in a selection's right-click menu, and in a folder's menus (row, tree ⋯, heading ⋯), greyed
  out with the same reason.
- `FolderView` gets `canExport`.
- Toasts: "Downloaded {name}: 12 documents", and with some left out, "…2 were left out, as you can't download them."

## 9. Permissions (pull request 5)

### 9.1 What LogicalDOC does, which this keeps

**A folder** has a list of its own or follows another folder's. The list decides who can use the folder. Healdan's
rules already hold on every route (`PermissionRules`, `PermissionsFolderListener`): inside a matter a folder grants
nobody anything its parent doesn't, and when a folder narrows, the folders below narrow with it.

**A document** has no list of its own in that sense **(D13)**:

- If one of a person's groups has a row on the document that grants something, that row is their access to it,
  whatever the folder says. So a row can raise a group, lower it, or let in someone the folder doesn't.
- With no such row, the person gets what the folder gives.
- A row that grants nothing is refused (`PermissionsDocumentListener`), as it would keep nobody out.

So a document's rows are **exceptions** to its folder's list. They can't shut out anyone the folder lets in. A
document isn't bound by its folder's list either: an exception may let in a person who can't read the folder, who
then finds the document by its doc # or a search, not by browsing (owner, M1 spec §7.3). The dialog says both.

**Found while building, 2026-12-07: for the owner's decision.** LogicalDOC adds up the document's rows for all of a
person's groups, and once any of their groups has a row on the document, the folder's list no longer counts for that
person there. So an exception on a wide group reaches everyone in it: an exception that sets Everyone to Read Only
leaves every member of Everyone at Read Only on that document, those who hold more through another group on the
folder and the matter's owner included, unless an exception of their own (or of another group of theirs) gives them
more. Someone who loses Security that way can't change it back; only the person making the change is protected, by
rule 6. A search for a document's words also drops a document whose folder the person can't read, so someone let in
by an exception alone finds it by its doc # or a link. The dialog's fixed sentence is unchanged; the User Guide says
both.

### 9.2 Levels

The Admin app's three, by exact match, anything else **Custom**:

| Level | On a folder | On a document |
|---|---|---|
| Read Only | Read, Preview, Download, Print, Email | the same |
| Read/Write | those, and Write, Add, Rename, Move, Delete | those without Add |
| Full Access | all 25 | all 21 a document has (no Add, Import, Export, Store) |

In the User app a row is set to a named level only. A Custom row is shown as **Custom ({n} permissions)**; it can be
kept as it is, removed, or set to a named level. The 25-permission view stays in the Admin app.

### 9.3 Who

- **Looks:** anyone who can read the folder or document sees who can use it and at what level. **(owner)**
- **Changes:** anyone with Security on it, and administrators (D2). In practice a matter's owners group.
- **Folders in the User app:** a matter's own folder (D19) and the folders inside it. Not Stores, templates or search
  folders.

### 9.4 Routes

In the public contract (`openapi.yaml`), which repeats the admin contract's `Permission`, `AccessLevel` and
`AccessRow`, as one file can't refer to the other.

- `GET /v1/folders/{id}/access` answers `{folderId, follows, rows, parentRows, canChange}`: the folder it follows
  (id and name) or null; its rows, each a group or a person with its level and permissions, and whether it's the
  owner's; the parent's effective rows, for a folder inside a matter, so the app can grey out what the parent
  doesn't allow; and whether the caller may change it.
- `PUT /v1/folders/{id}/access` takes `{rows}` or `{followParent: true}`. A row is `{groupId}` or `{userId}`, and a
  `level`: a named level sets exactly its permissions, and `custom` keeps the row's permissions as they are (`422`
  for a row that isn't there).
- `GET /v1/documents/{docNumber}/access` answers `{folder, rows, exceptions, canChange}`: the folder's id and name,
  its effective rows, and the document's own.
- `PUT /v1/documents/{docNumber}/access` takes `{exceptions}`, rows as above; an empty list removes them all.
- `GET /v1/groups?q=` answers up to 20 groups by name, `{id, name}`, for anyone signed in, as `GET /v1/users` does
  for people (D14). It never lists a person's own hidden group or a deleted group.

Changes need `403 forbidden` checked first (Security). Then `422` for a row that names nobody, both a group and a
person, or the same one twice; and `409 refused`, with the rule's own words, for the rules below.

### 9.5 Rules on a change

For a folder, `FolderAccessService`'s rules, moved so that both the Admin app's routes and these call them, the only
difference being who may: an administrator there, a holder of Security here, and here never a template's folder.

1. The person or group still exists; a deleted group the folder already grants something may stay.
2. A read-only person, and `guest`, get Read Only at most.
3. On a matter's own folder, the owner's row keeps Full Access.
4. Inside a matter, nothing the parent doesn't grant (P1); on a matter's own folder, everyone on it can see its
   Store (P2). A non-admin can't change a Store's list, so adding someone who can't see the Store is refused with
   words that say to ask an administrator.
5. Follow Parent is refused on a matter's own folder.
6. **New, for both apps' non-admin callers: no locking yourself out.** After the change the caller must still hold
   Security on the item, or it's refused: "This would take away your own right to change these permissions."
7. The change is recorded as the Admin app's is (`folder.access-changed`), so the audit trail shows it whoever made
   it.

For a document: Security on it; rule 1, 2 and 6; no row that grants nothing (the listener's rule); stored with
LogicalDOC's `PERMISSION` event, so its history shows it; and an admin record of its own kind,
`document.access-changed`.

Decided while building:

- **P2 counts a person's groups (decided 2026-12-07 during the build).** A person's own row on a matter's own folder
  passes P2 when the person reads the Store through any of their groups, whether or not their account is enabled; a
  deleted account never passes (changed 2026-12-07 from "live and enabled", as a disabled account on a matter blocked
  every later change of its permissions). It holds in both apps, and for a Store's change too: taking a
  group off a Store is refused while a person on one of its matters reads the Store only through that group. Before,
  only the owner's row passed this way, so rule 4 would have refused every person a holder added by name.
- **Every exception includes Read (decided 2026-12-07 during the build).** On a document, each exception a save adds
  or changes must grant Read, as under LogicalDOC's rule a row without it keeps its group out of what the folder lets
  them read: "An exception must let {who} read the document: …". A row already stored that comes back unchanged may
  stay, so one the Classic Interface left doesn't block every other change.
- **No template's folder or search folder for a holder, in the service too (decided 2026-12-07 during the build).**
  `FolderAccessService` refuses a holder (`AccessActor.HOLDER`) a template's folder and a search folder itself, as
  `AccessDeniedException` (`403`), as well as the route answering `404` for them, so no other caller of the service
  reaches them.

### 9.6 In the app

- **The Access tab (D9),** third in a document's details after Properties and Versions: **From the Folder {name}**,
  the folder's rows; **Exceptions for This Document**, the document's, or "None"; and **Change…** for `canChange`
  (scene 1).
- **The dialog,** **Who Can Use {name}** (scene 2):
  - for a document, the same two parts, the second editable, with Add Person or Group and the line "An exception
    changes one group's or person's access to this document. It can't keep out anyone the folder lets in: to do
    that, move the document to a folder they can't use.";
  - for a folder that follows another, that folder's rows and **Set Own Permissions**, which starts from a copy of
    them; for one with its own, the rows, Add Person or Group, **Follow {parent}**, and "A folder inside can narrow
    this list, never widen it.";
  - a level the parent doesn't grant is greyed out with "More than {parent} allows", and a group or person the
    parent doesn't have at all can't be added below a matter's own folder: "Not on {parent}. Add them there first.";
  - someone without Security gets the same dialog with no controls.
- **Permissions…** is in a folder's menus (row, tree ⋯, heading ⋯) and, for one document, in More and its
  right-click menu.
- **Shared, not copied.** The levels, the rows table with its level picker, and Add Person or Group move out of
  `apps/admin` into the shared packages (`@healdan/ui`, or `@healdan/shell` for what calls the API), with their
  strings in the shared catalogue, and the Admin app's `AccessPanel` is rebuilt on them. The finder takes its two
  searches as arguments, so the Admin app keeps `/v1/admin/groups` and the User app uses `/v1/groups`. Show Every
  Permission stays in the Admin app.

## 10. The Block (pull request 6)

### 10.1 The rule

A request from a signed-in person who isn't in the `admin` group never reaches the Classic Interface. It is always
on (D8). A request with no session passes, as LogicalDOC's own security has already sent those to sign in or the
address is public.

- **Who is an administrator:** `AccessChecks.isAdmin`, the Admin app's test, which reads the person's groups afresh
  each time. A session opened as another account is judged as that account.
- **Finding the session:** the way LogicalDOC's servlets do (`SessionManager`), so the `sid` header, the `ldoc-sid`
  cookie and an API key count as well as the web session; a filter that read only the web session would leave the
  services open to a REST session. It must not renew the session, and the builder avoids creating an HTTP session
  where there is none.

### 10.2 What closes

A Healdan filter (`@WebFilter`, in `healdan-web`), on:

| Address | For a non-admin |
|---|---|
| `/frontend.jsp` | `302` to `/app/`. A link that names a document or folder has already gone to the app (`OldLinkFilter`); the two filters' order isn't given, so either the redirect lives in one filter or each leaves the other's cases alone. |
| `/frontend/*` (every GWT service, Healdan's own `/frontend/healdan*`, the module's files), `/data/*`, `/wk-event` | `403` |
| **(D22)** `/upload`, `/uploadresource`, `/thumbnail`, `/convertpdf/*`, `/download-attachment`, `/zip-export`, `/stat`, `/log`, `/avatar`, `/legal`, `/dashletcontent`, `/webservicechart`, `/echo`, `/sessions/*`, `/prev/legal.jsp`, and `/prev/index.jsp` without a `ticketId` (the Classic Interface's own viewer; with one it is a shared link's page) | `403` |
| The fragments the Classic Interface's pages include, which a request can still name: `/body.jsp`, `/header.jsp`, `/footer.jsp`, `/detectmobile.jsp`, and `/releasecheck.jsp` (its page after an upgrade); found by §10.3's check | `403` |
| `/mobile.jsp`, `/mobile/*` (LogicalDOC's mobile GUI) | `302` to `/app/` |

Every refusal sets `Cache-Control: no-store` and its status directly (not `sendError`, which could reach LogicalDOC's
error page).

Accepted in the build's review (2026-12-07): `/legal`, `/echo`, `/prev/legal.jsp` and `/upload`'s branch that reads
the HTTP session alone answer a request with no LogicalDOC session as they did before, so their `403` closes them to a
signed-in non-admin and is no security boundary of its own; and `SecurityService.getSession(locale, sid)` takes a
`sid` in its body, reachable only where Spring Security already lets the request in, and shows a person only their
own session.

### 10.3 What stays open

`/signin/*`, `/login.jsp` (which goes to `/signin/`) and `/j_spring_security_check`; `/api/*`; `/app/*` and
`/admin/*` (which has its own gate); `/display` (old links); `/download` and `/download/*` (the links in
LogicalDOC's notification emails, which check Download themselves); `/download-ticket` and a ticket's `/prev/*`
(shared links), with the viewer's static files under `/prev/` and the page both viewers include, `/prev/preview.jsp`; `/services/*`, `/webdav/*`, `/service/cmis/*`; the mobile apps' status
pages (`android/`, `ios/`, `androidstatus.jsp`); `/index.jsp`; `/error.jsp` (the WAR's error page); and static files. `/setup*` is already refused to
everyone by the image.

*Note, 2026-12-10:* the Admin app's Stage 2 removed WebDAV, CMIS and LogicalDOC's web services ([spec](2026-12-08-admin-stage-2-design.md) §9). `/services/*`, `/webdav/*` and `/service/cmis/*` no longer stay open: `healdan-core`'s `GoneServicesFilter` answers them `404` for everyone, and `ClassicAddresses` lists them as `ALREADY_REFUSED`.

The two lists are meant to cover every address the WAR can serve. `ClassicAddressesTest` checks that against them:
`web.xml`'s servlet mappings, every JSP the WAR serves (`logicaldoc-gui/war` and each `logicaldoc-*` module's
webapp), the `addServlet` and `addServletMapping` calls of LogicalDOC's plugins, `@ServerEndpoint` values, the
`@WebServlet` and `@WebFilter` values of every module, and `urlrewrite.xml`, whose rules may only redirect. It fails
on an address in no list or in two, and when the filter's mapping differs from §10.2's closed and redirected
addresses. One in neither list closes if it serves the Classic Interface and nothing else, stays open otherwise, and
is added to its list here either way, so that §14's test covers it.

### 10.4 Start In

With Start In set to the Classic Interface, a non-admin lands in the app: where the landing is decided with the
person known it says `/app/` for them, and elsewhere §10.2's redirect catches it. Administrators land as the setting
says.

### 10.5 In the apps

- The person menu's **Classic Interface** shows only for an administrator (`me.admin`); it shows for everyone today.
- The page at an address that isn't secure keeps its small link "Classic Interface (for administrators)", as it
  can't know who is asking.

### 10.6 Who it cuts off

Non-admins in LogicalDOC's four groups (`author`, `guest`, `poweruser`, `publisher`), `poweruser`'s Administration
screens included, and anonymous sign-in. People made in the Admin app already saw an empty Classic Interface. #343
keeps the question of groups given Administration screens.

## 11. What's Left After the Block

- **Notes and messages** have no place a non-admin can read them. The builder checks, in pull request 6, what sends
  a non-admin a system message today, and lists it in #345; nothing is built for it here.
- #345's "Could wait" and "Could be dropped" lists stay as they are.

## 12. Upstream Edits

None is planned. `docs/reference/upstream-edits.md` gets a line saying so, or the edits the build needed.

## 13. Docs

Each pull request changes the pages for its feature, and takes its line out of the Install manual's Known
Limitations (The User App) and the User Guide's The Classic Interface.

| Pull request | User Guide | Developer Guide (`api.md`) |
|---|---|---|
| 1 | Versions: restoring one | the route, `already-current` |
| 2 | Links Between Documents, rewritten for the app, its Classic callout gone | the routes |
| 3 | Copying, Moving and Deleting: copying, for the app | the routes, `not-copyable` |
| 4 | Downloading Documents: several, and a folder | the routes, `canExport` |
| 5 | Document Permissions, rewritten, and folders' permissions; the Admin Guide where it describes the levels and who can change them | the routes |
| 6 | The Classic Interface: administrators only; Signing In where it mentions it. The Admin Guide's Healdan Settings (Start In, and the three limits, set in the database until they have a screen). The Install manual's Upgrading: what changes for non-admins at this version | none |

`healdan-web/CLAUDE.md`, `healdan-api/CLAUDE.md` and `healdan-core/CLAUDE.md` take what a later session needs: the
gate, the shared access components, the copy and ZIP rules.

## 14. Tests

- **Java, per route:** each check in each route's order, as a non-admin with exactly the permission in question and
  without it; every answer against the contract (`ApiTestCase`); `RouteCoverageTest` and the problem-code test pass.
- **The anti-goals, each as a test:**
  - a copy into another matter has no permission rows, no legacy doc #, and isn't immutable;
  - a folder copy and a ZIP leave out what the person can't read or download, count it, and name none of it;
  - a ZIP with a folder needs Export, and one of documents alone doesn't;
  - a folder permission change by a non-admin is refused where the Admin app's would be (P1, P2, the owner's row,
    the read-only cap), and when it would lock them out;
  - a document's exception that grants nothing is refused;
  - the block: a non-admin gets `302` or `403` on each address in §10.2 by web session, by `sid` header and by
    cookie, an administrator gets through, and each address in §10.3 still answers a non-admin.
- **Restore:** the properties stay; a failed check-in leaves no check-out; a held or immutable document is refused
  out loud.
- **Links:** remove, then link the same pair again.
- **Web (Vitest):** the actions' rules in `useDocumentActions`, the picker's copy mode, the dialog's greyed-out
  levels, the person menu for a non-admin.
- **Browser specs** (`e2e/`, as `webuser`): one per feature. The smoke fixture gives `webuser` Full Access on a
  matter for the permissions spec, in a new seed step. `signin.spec.ts` and `signin-page.spec.ts` expect
  `/frontend.jsp` for `webuser` today and change in pull request 6 to expect the app.
- **Docker tests** drive the Classic Interface's services only as `admin`, so the block leaves them alone; the
  builder runs `smoke-test.sh` to confirm.

## 15. Left to the Builder

- Names of classes, components and strings; the exact JSON field names, within the contract's rules.
- Whether Restore and a document copy reuse LogicalDOC's `checkin` and `copyToFolder` with their inputs cleaned, or
  Healdan code of their own, so long as §5.1 and §7.1 hold.
- Where the shared access components sit between `@healdan/ui` and `@healdan/shell`.
- How the folder copy shows that it's working.
- The wording of refusals not quoted here, in the app's voice.
