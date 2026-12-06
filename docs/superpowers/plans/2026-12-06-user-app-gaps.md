# The User App's Remaining Gaps and the Classic Block Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Give non-admins Restore This Version, Links, Copy To…, Download as ZIP and Permissions in the User app, then close the Classic Interface to everyone outside the `admin` group.

**Architecture:** Each feature is a route in `healdan-api` over LogicalDOC's managers and DAOs (never its own servlets or ready-made operations, spec §4), a screen in the User app from the shared packages, tests and docs. Folder permissions reuse `FolderAccessService`'s rules with the admin check lifted out. The block is one annotated filter in `healdan-web`.

**Tech Stack:** Java 25, CXF JAX-RS, Spring, PostgreSQL 18, JUnit 4; React 19, TypeScript, Vite 8, Vitest, Playwright.

**Spec:** `docs/superpowers/specs/2026-12-06-user-app-gaps-design.md` (cited as "spec §n"), with its mockup in `docs/superpowers/specs/2026-12-06-user-app-gaps-mockups/`. Read the spec before any task; it holds the rules, and this plan holds the files, names and tests.

**Start from:** `master` at or after `11c5d4b45`. Six pull requests, in this order, each from its own branch off `master` once the one before has merged (spec D15): Tasks 1–2, 3–4, 5–7, 8–9, 10–15, 16–18.

## Global Constraints

- **No upstream file is edited** (spec §12). If a task finds it must, stop and ask the owner before making the edit.
- **Routes are in the public contract** (`healdan-api/src/main/resources/healdan/api/openapi.yaml`) in the same commit as their code: camelCase, a null field never left out, lists as `Page` with `offset` and `limit`, `additionalProperties: false`. `RouteCoverageTest` and `Contract` enforce it.
- **A new problem code** goes in the contract's `code` examples and as `problems.<code>` in `healdan-web/web/packages/ui/src/strings/en-US.ts` (`apps/user/src/frame/errors.test.ts` fails otherwise). The new codes are `already-current` (409) and `not-copyable` (409). Everything else reuses a code that exists.
- **`forbidden` causes** added: `no-download`, `no-write`, `no-export`. `no-add` and `into-top-level` exist.
- **A route that changes something** is a `POST`, `PUT` or `DELETE` and so needs `X-Healdan-Client: web` on the web session; a download is a `GET`.
- **Permissions are read fresh** with `AccessChecks.allowed(user, Permission.X, item)`; an administrator is `AccessChecks.isAdmin(user)`.
- **Healdan's SQL** is PostgreSQL's, never `::`, and no statement may fail inside a transaction (root `CLAUDE.md`, Persistence).
- **Limits** (spec D21), read through `HealdanSettings` with these defaults: `zip.maxDocuments` 1000, `zip.maxBytes` 2147483648, `copy.maxDocuments` 200. A ZIP request names at most 200 items.
- **Exact words** the spec fixes:
  - Restore's comment: `Restored from Version {n}`.
  - Alias copy refusal: "Copy the document it points to."
  - Self-lockout refusal: "This would take away your own right to change these permissions."
  - Document dialog's line: "An exception changes one group's or person's access to this document. It can't keep out anyone the folder lets in: to do that, move the document to a folder they can't use."
  - Folder dialog's line: "A folder inside can narrow this list, never widen it."
  - Greyed-out level: "More than {parent} allows". Not on the parent: "Not on {parent}. Add them there first."
- **The app's strings** are US English in the shared catalogue; the docs are British, Title Case for titles and labels (`site/content/developer/writing-docs.md`).
- **Shared UI** goes in `@healdan/ui` or `@healdan/shell`, never copied between apps (ESLint `healdan/no-app-imports-another`).
- **Licence headers** on every new source file (`SPDX-FileCopyrightText: 2026 The Healdan Project`, `SPDX-License-Identifier: LGPL-3.0-only`).
- **Docs change in the pull request of the code they describe** (spec §13), including the line each feature takes out of `site/content/install/known-limitations.md` (The User App) and `site/content/user/the-classic-interface.md`.
- **Tests:** `docker/tests/test-db.sh start` first; after a change in `healdan-core`, `mvn -pl healdan-core -DskipTests install` before `healdan-api`'s or `healdan-web`'s tests. Web: `cd healdan-web/web && npm run generate && npm run typecheck && npm run lint && npm test`.
- **Each pull request ends** with the module's whole test suite, the web checks, `python3 .github/scripts/check-site-sources.py` and a strict `hugo --source site --panicOnWarning` build for changed docs, and `docker/tests/test-web.sh` for its browser spec. Open it against `master` with the spec section it implements in its description; don't merge it.

## Review Focus

1. **A button pressed twice** (Restore, Copy Here, Save in the permissions dialog): one request. Tasks 2, 7 and 14 pin that the button is disabled while its request is on its way.
2. **The store can't be reached during a Restore:** `503 storage-unreachable`, and the document is left free, not checked out. Task 1 pins it.
3. **Two things with one name in a ZIP, and a name with `/`, `\` or a control character:** distinct, safe entry names; no entry escapes the archive's root. Task 8 pins it.
4. **A group deleted or a person disabled between the dialog opening and Save:** a `409 refused` that names them, the dialog still open with what was entered. Tasks 12 and 14 pin it.
5. **A non-admin with the Classic Interface open in a tab when the block arrives, and an administrator taken out of `admin` mid-session:** the next call is refused (`403`), and a reload lands in the app. Task 16 pins both, the second by changing the group between two requests on one session.

---

## Pull request 1: Restore This Version (spec §5)

### Task 1: The restore route

**Files:**
- Create: `healdan-api/src/main/java/com/logicaldoc/healdan/api/VersionRestore.java`
- Modify: `healdan-api/src/main/java/com/logicaldoc/healdan/api/VersionResource.java` (the route; share `save`'s check-in path)
- Modify: `healdan-api/src/main/resources/healdan/api/openapi.yaml`, `site/content/developer/api.md`
- Modify: `healdan-web/web/packages/ui/src/strings/en-US.ts` (`problems.already-current`)
- Test: `healdan-api/src/test/java/com/logicaldoc/healdan/api/VersionRestoreTest.java`

**Interfaces:**
- Produces: `POST /v1/documents/{docNumber}/versions/{version}/restore` → `200 DocumentView`. `static DocumentView VersionRestore.restore(long docNumber, String version, Caller caller)`.
- Consumes: `VersionResource`'s check-in (`checkIn`, `nextVersion`, the doc ID stamp, `DocumentLocks.withLock`), `CheckoutResource.checkOut`, `DocumentChanges.refuseChange`'s order of holds.

- [ ] **Step 1: Write the failing tests** in `VersionRestoreTest extends ApiTestCase`, on a document saved three times through `POST …/versions` with a property changed after the second save:

```java
@Test public void restoresTheFileAsANewVersion()        // 200; versions list grows by one; top row's comment is "Restored from Version 2"; GET /content equals version 2's bytes but for the doc ID stamp
@Test public void keepsPropertiesNameAndFolder()        // the property changed after save 2 is unchanged; fileName and folderId unchanged
@Test public void stampsTheNewVersion()                 // a .docx's footer stamp names the new version, as StampingTest reads it
@Test public void takesTheOldExtension()                // version 1 was "a.doc", document now "a.docx": after restoring 1 the name is "a.doc"
@Test public void aRowThatKeptItsFileRestoresThatFile() // {version} of a rename row restores its fileVersion
@Test public void refusesWithoutWrite()                 // 403 forbidden
@Test public void refusesAnyHold()                      // caller's own check-out: 409 checked-out; another's lock: 409 locked
@Test public void refusesImmutableAsTheSaveDoes()       // 409 refused
@Test public void refusesTheCurrentFile()               // 409 already-current
@Test public void unknownVersionIs404()
@Test public void aFailedCheckInLeavesNoCheckOut()      // make the check-in veto (an email already in the matter: 409 already-filed), then the document's hold is null
@Test public void anUnreachableStoreLeavesNoCheckOut()  // with the storage test seam failing reads: 503 storage-unreachable, hold null
```

- [ ] **Step 2: Run** `mvn -pl healdan-api test -Dtest=VersionRestoreTest`. Expected: FAIL, 404 for the route.
- [ ] **Step 3: Implement `VersionRestore.restore`.** Under `DocumentLocks.withLock`: the checks in spec §5.2's order; read the old `fileVersion`'s file from the store to a temp file; check out; check in through the same private path `save` uses (so the retry, the stamp and `nextVersion(document, true)` apply: a restore is a new major version, as Upload New Version's `kind: version` makes, since the Versions tab names a version by its major number); `try/finally` that releases the check-out it made if the check-in didn't complete. Do not call `DocumentManager.promoteVersion`.
- [ ] **Step 4: Add the route to `VersionResource`, the contract (with `already-current` in the code examples) and `api.md`'s Errors table and a "Restoring a Version" section.**
- [ ] **Step 5: Run** `mvn -pl healdan-api test -Dtest='VersionRestoreTest,RouteCoverageTest,ContractTest,SaveTest'`. Expected: PASS.
- [ ] **Step 6: Commit** `Restore an earlier version's file as a new version`.

### Task 2: Restore in the app

**Files:**
- Modify: `healdan-web/web/apps/user/src/details/Versions.tsx`, `DetailsPanel.tsx`
- Create: `healdan-web/web/apps/user/src/details/ConfirmRestore.tsx`, `useRestoreVersion.ts`
- Modify: `healdan-web/web/packages/ui/src/strings/en-US.ts`
- Modify: `site/content/user/documents/versions/index.md`, `site/content/install/known-limitations.md`
- Test: `apps/user/src/details/Versions.test.tsx`, `ConfirmRestore.test.tsx`; `healdan-web/web/e2e/working.spec.ts`

**Interfaces:**
- Consumes: Task 1's route; `DocumentView.canEdit`, `DocumentView.hold`.
- Produces: `VersionsProps.onRestore?: (row: VersionView) => void` and `canRestore?: boolean`; strings `details.versionRestore` ("Restore Version {version}"), `details.versionRestoreMenu` ("Restore This Version…"), `restore.title` ("Restore Version {version}?"), `restore.line`, `restore.confirm` ("Restore"), `restore.done` ("Restored Version {from} as Version {to}").

- [ ] **Step 1: Write the failing tests.** In `Versions.test.tsx`: an earlier row shows a button named "Restore Version 2" when `canRestore`, the current row never does, and no row does when `canRestore` is false; a right-click on a row opens a menu with Preview Version 2, Download Version 2 and Restore This Version…, and Shift+F10 on a focused row opens it too. In `ConfirmRestore.test.tsx`: the dialog names who saved it and when and "becomes Version 4"; Restore posts once and is disabled while it's on its way (press it twice, one request); a `409` shows the server's `detail` and leaves the dialog open.
- [ ] **Step 2: Run** `npm test -- apps/user/src/details`. Expected: FAIL.
- [ ] **Step 3: Implement.** `DetailsPanel` passes `canRestore = document.canEdit && document.hold == null`; a row offers it when its `fileVersion` isn't the current one. The row menu is `@healdan/ui`'s `ContextMenu`, as lists use it. On success: toast `restore.done`, invalidate the document's and its versions' queries.
- [ ] **Step 4: Run** the web checks. Expected: PASS.
- [ ] **Step 5: Add a browser test** to `working.spec.ts`: save a document twice, restore version 1 from the icon, see the new top version with "Restored from Version 1".
- [ ] **Step 6: Update the docs:** Versions gets "Restoring an Earlier Version" in place of the sentence that sends readers to the Classic Interface; Known Limitations loses nothing yet (restoring isn't listed), so check and leave it.
- [ ] **Step 7: Commit** `Restore This Version in the Versions tab`, run the pull request's closing checks, and open pull request 1.

---

## Pull request 2: Links Between Documents (spec §6)

### Task 3: The links routes

**Files:**
- Create: `healdan-api/src/main/java/com/logicaldoc/healdan/api/DocumentLinks.java`, `LinkResource.java`, `model/LinkView.java`, `model/LinksPage.java`
- Modify: `EmailFiling.java` (its `link`, `stored` and `unlink` move into `DocumentLinks`), `openapi.yaml`, `site/content/developer/api.md`
- Test: `healdan-api/src/test/java/com/logicaldoc/healdan/api/LinkResourceTest.java`

**Interfaces:**
- Produces:
  - `static DocumentLink DocumentLinks.link(Document first, Document second, String type)` (what `EmailFiling.link` did, for any type); constants `DocumentLinks.ATTACHMENT = "attachment"`, `DocumentLinks.COPY = "copy"`.
  - `static void DocumentLinks.remove(long linkId)`: deletes the row for good and recounts `ld_links` on both ends.
  - `GET /v1/documents/{docNumber}/links` → `LinksPage` (`Page` of `LinkView` plus `canRemove: boolean`). `LinkView {id: long, kind: "attachment"|"attached-to"|"copied-from"|"copy"|"linked", document: DocumentView}`, the other document as `ApiViews.document` makes it for a list row.
  - `DELETE /v1/documents/{docNumber}/links/{id}` → `204`.

- [ ] **Step 1: Write the failing tests** in `LinkResourceTest`:

```java
@Test public void listsBothEndsWithTheirKinds()     // an email filed with one attachment: the email lists kind "attachment", the attachment lists "attached-to"
@Test public void aCopyLinkReadsBothWays()          // DocumentLinks.link(copy, source, COPY): copy lists "copied-from", source lists "copy"
@Test public void anyOtherTypeIsLinked()            // type "default" → "linked"
@Test public void hidesALinkToWhatTheCallerCantRead() // other end unreadable, deleted, or outside the Stores: not listed, total excludes it
@Test public void canRemoveFollowsWrite()
@Test public void removeNeedsWrite()                // 403
@Test public void removeOfAnothersLinkIs404()       // a link id that isn't this document's; and one whose other end is unreadable
@Test public void removedPairCanBeLinkedAgain()     // remove, then DocumentLinks.link the same pair and type: no exception, listed once
@Test public void removeRecountsBothEnds()          // ld_links of both documents
@Test public void messageRoutesIgnoreACopyLink()    // an email with a COPY link: GET /message shows no attachment as filed because of it
```

- [ ] **Step 2: Run** `mvn -pl healdan-api test -Dtest=LinkResourceTest`. Expected: FAIL.
- [ ] **Step 3: Implement.** First write `removedPairCanBeLinkedAgain` against LogicalDOC's own `DocumentLinkDAO.delete` to confirm the unique key refuses the second link; if it doesn't, use the DAO's delete and say so in the commit. Otherwise `remove` deletes by JDBC inside `Savepoints`-safe code and recounts with the DAO's count query. The list reads `DocumentLinkDAO.findByDocId`, then `AccessChecks.readableDocument` on each other end.
- [ ] **Step 4: Contract and `api.md` ("Links Between Documents").**
- [ ] **Step 5: Run** `mvn -pl healdan-api test -Dtest='LinkResourceTest,EmailFilingTest,MessageResourceTest,RouteCoverageTest,ContractTest'`. Expected: PASS.
- [ ] **Step 6: Commit** `List and remove a document's links`.

### Task 4: Links in the app

**Files:**
- Create: `healdan-web/web/apps/user/src/details/Links.tsx`, `ConfirmRemoveLink.tsx`
- Modify: `apps/user/src/details/Properties.tsx` (or `DetailsPanel.tsx`, wherever the Properties tab's body is composed), `apps/user/src/queries.ts`, the shared strings
- Modify: `site/content/user/documents/links-between-documents/index.md` (rewritten for the app, its Classic callout gone), `known-limitations.md`, `the-classic-interface.md`
- Test: `apps/user/src/details/Links.test.tsx`; `e2e/filing.spec.ts`

**Interfaces:**
- Consumes: Task 3's routes.
- Produces: `<Links docNumber canEdit />`; strings `links.title` ("Links ({count})" as a plural), `links.kind.attachment` ("Attachment"), `links.kind.attached-to` ("Attached to"), `links.kind.copied-from` ("Copied from"), `links.kind.copy` ("Copy"), `links.kind.linked` ("Linked"), `links.remove` ("Remove link to {name}"), `links.removeTitle` ("Remove this link?"), `links.removeLine`, `links.removeConfirm` ("Remove Link").

- [ ] **Step 1: Write the failing tests:** no section with no links; with two, a heading "Links (2)" and each row a link to `/app/doc/{n}` with `# n · kind`; Remove buttons only when `canRemove`; Remove asks first, then deletes and the row goes; a refusal's `detail` shows in the dialog.
- [ ] **Step 2: Run** `npm test -- apps/user/src/details/Links.test.tsx`. Expected: FAIL.
- [ ] **Step 3: Implement,** under the Properties tab's list, using `Section`.
- [ ] **Step 4: Browser test** in `filing.spec.ts`: an email filed with an attachment shows the link on both documents and clicking it opens the other.
- [ ] **Step 5: Docs,** then the web checks. Expected: PASS.
- [ ] **Step 6: Commit** `Show a document's links in its Properties`, closing checks, open pull request 2.

---

## Pull request 3: Copy To… (spec §7)

### Task 5: Copying a document

**Files:**
- Create: `healdan-api/src/main/java/com/logicaldoc/healdan/api/DocumentCopies.java`, `model/CopyRequest.java`, `model/DocumentCopy.java`
- Modify: `DocumentResource.java`, `openapi.yaml`, `api.md`
- Test: `healdan-api/src/test/java/com/logicaldoc/healdan/api/DocumentCopiesTest.java`

**Interfaces:**
- Produces:
  - `POST /v1/documents/{docNumber}/copy`, body `CopyRequest {folderId: long, link: boolean = false}` → `201 DocumentCopy {document: DocumentView, linked: boolean}`.
  - `static Document DocumentCopies.copy(Document source, Folder target, Caller caller)`: the checks that concern one document (Download, protected, alias, already-filed) and the copy itself, with no target check; Task 6 calls it per document.
  - `static void DocumentCopies.checkTarget(Folder target, User user)`: `409 filing-rule`, then `403 forbidden` cause `no-write`.
- Consumes: `DocumentLinks.link` and `COPY` (Task 3); `FormResource.fileable`; `DocumentManager.copyToFolder(doc, folder, tx, false, false, false)` or `create`, the builder's choice (spec §15).

- [ ] **Step 1: Write the failing tests:**

```java
@Test public void theCopyIsANewDocument()              // 201; a new doc #; version is the start version; one versions row; dateFiled is now; same name and bytes
@Test public void takesTheTargetMattersClientAndMatter() // copy into another matter: Client and Matter are the target's; Class kept as the document's own
@Test public void carriesNothingElse()                 // source has an ACL row, a note, a link, legacydocnum, immutable=1: the copy has no ACL rows, no notes, no links, no legacy doc #, isn't immutable, no hold
@Test public void aHeldSourceStillCopies()             // checked out by another: 201, the last saved bytes
@Test public void needsDownloadOnTheSource()           // 403 forbidden, cause no-download
@Test public void needsWriteOnTheTarget()              // 403 forbidden, cause no-write
@Test public void refusesTheFilingRules()              // target a matter's top level: 409 filing-rule
@Test public void refusesAnAlias()                     // 409 refused, detail "Copy the document it points to."
@Test public void refusesAnEmailTheMatterHolds()       // into its own matter: 409 already-filed; into another matter: 201 and hd_email has its row
@Test public void linksWhenAsked()                     // link:true → linked true; GET links on the copy says copied-from the source
@Test public void recordsTheCopyOnTheSource()          // the source's history has event.copyed
```

- [ ] **Step 2: Run** `mvn -pl healdan-api test -Dtest=DocumentCopiesTest`. Expected: FAIL.
- [ ] **Step 3: Implement.** Whichever CE call is used, the copy must be made from a clean clone: empty ACL, `immutable` 0, the `legacydocnum` attribute removed, no `comment` carried from the source's last version. Wait for the version row (`DocumentFuture`) before answering, as `save` does (`confirmStored`).
- [ ] **Step 4: Contract, `api.md` ("Copying").**
- [ ] **Step 5: Run** the test class with `RouteCoverageTest,ContractTest`. Expected: PASS.
- [ ] **Step 6: Commit** `Copy a document to another folder`.

### Task 6: Copying a folder

**Files:**
- Create: `healdan-api/src/main/java/com/logicaldoc/healdan/api/FolderCopies.java`, `model/FolderCopy.java`
- Modify: `healdan-core/src/main/java/com/logicaldoc/healdan/email/OncePerMatter.java`, `healdan-core/src/main/java/com/logicaldoc/healdan/setting/HealdanSettings.java`
- Modify: `FolderResource.java`, `openapi.yaml`, `api.md`, the shared strings (`problems.not-copyable`)
- Test: `healdan-core/src/test/java/com/logicaldoc/healdan/email/OncePerMatterCopiesTest.java`, `healdan-api/src/test/java/com/logicaldoc/healdan/api/FolderCopiesTest.java`

**Interfaces:**
- Produces:
  - `void OncePerMatter.checkCopies(Collection<Document> copies, Folder target, User actor) throws AlreadyFiledException`: refuses when one of `copies` is a message the target's matter already holds, or two of them are one message; looks at nothing but `copies`.
  - `int HealdanSettings.copyMaxDocuments()` (`copy.maxDocuments`, default 200).
  - `POST /v1/folders/{id}/copy`, body `CopyRequest` → `201 FolderCopy {folder: FolderView, folders: int, documents: int, leftOut: int, failed: [{name: string, detail: string}]}`.
- Consumes: `DocumentCopies.copy` (Task 5), `FolderChanges`' move checks for `into-top-level`, `FolderRenames.taken`, `FolderResource`'s folder creation (follows the parent's permissions).

- [ ] **Step 1: Write the failing tests.** `OncePerMatterCopiesTest`: an email already in the target matter refuses, naming it; two of one message refuse; an email in the source tree that isn't in `copies` never refuses. `FolderCopiesTest`, on a tree `Old Drafts/{a.docx, Sub/{b.pdf}, Hidden/{c.docx}}` where the caller can't read `Hidden` and lacks Download on `b.pdf`:

```java
@Test public void copiesWhatTheCallerCanUse()      // 201; folders 2 (Old Drafts, Sub); documents 1; leftOut 2; the new tree has no Hidden and no b.pdf
@Test public void saysNothingOfWhatItLeftOut()     // the answer's JSON contains neither "Hidden" nor "c.docx" nor "b.pdf"
@Test public void newFoldersFollowTheTarget()      // each new folder's securityRef is the target's effective one; no ACL rows of their own
@Test public void copiedDocumentsHaveNoRowsOfTheirOwn()
@Test public void needsAddOnTheTarget()            // 403 forbidden, cause no-add
@Test public void refusesAMattersOwnFolderAStoreASearchFolder() // 409 not-copyable each
@Test public void refusesIntoItself()              // 409 not-copyable
@Test public void refusesATakenName()              // 409 name-taken; nothing made
@Test public void refusesOverTheLimit()            // copy.maxDocuments=1 and two copyable documents: 413 too-large; nothing made
@Test public void aHiddenEmailNeverRefuses()       // Hidden holds an email the target matter has: still 201
@Test public void aVisibleDuplicateEmailRefusesBeforeAnythingIsMade() // 409 already-filed; target has no new folder
@Test public void aFailingDocumentIsReportedAndTheRestCopied() // make one document's copy veto: failed has its name; documents counts the others
@Test public void linksEachToItsSource()           // link:true
```

- [ ] **Step 2: Run** both classes. Expected: FAIL.
- [ ] **Step 3: Implement,** spec §7.2: the six checks in order, gathering the tree once (folders the caller can read by `AccessChecks.readableFolder`, documents by `readableDocuments` then Download); then make folders top-down and copy documents, each committing on its own. Aliases and search folders count in `leftOut`. Do not call `FolderDAO.copy`.
- [ ] **Step 4: Contract and `api.md`;** `mvn -pl healdan-core -DskipTests install`.
- [ ] **Step 5: Run** `mvn -pl healdan-core test -Dtest=OncePerMatterCopiesTest` and `mvn -pl healdan-api test -Dtest='FolderCopiesTest,FolderChangesTest,RouteCoverageTest,ContractTest'`. Expected: PASS.
- [ ] **Step 6: Commit** `Copy a folder and what the person can use inside it`.

### Task 7: Copy To… in the app

**Files:**
- Modify: `apps/user/src/organising/MovePicker.tsx`, `OrganisingProvider.tsx`, `apps/user/src/actions/useDocumentActions.ts`, `MoreMenu.tsx`, `apps/user/src/menus/ContextMenus.tsx`, `apps/user/src/actions/folders.ts`, the shared strings
- Modify: `site/content/user/documents/copying-moving-and-deleting/index.md`, `known-limitations.md`, `the-classic-interface.md`
- Test: `apps/user/src/organising/MovePicker.test.tsx`, `apps/user/src/organising/Copy.test.tsx` (new), `apps/user/src/menus/ContextMenus.test.tsx`; `e2e/organising.spec.ts`

**Interfaces:**
- Consumes: Tasks 5 and 6's routes.
- Produces: `MovePickerProps.mode?: 'move' | 'copy'` (default `'move'`) and `onChoose(place: Place, options: { link: boolean })`; `organising.askCopy({documents, folders})`; `DocumentActions.copy`; strings `copy.to` ("Copy To…"), `copy.here` ("Copy Here"), `copy.link` ("Link the copy to the original"), `copy.cantAdd` ("You can't add here"), plurals `copyTitle`, toasts `copy.done` ("Copied to {place} as # {number}"), `copy.doneFolder` ("Copied {name} to {place}: {folders} folders, {documents} documents"), `copy.leftOut` ("{count} were left out"), `copy.noLink` ("The copy was made without its link").

- [ ] **Step 1: Write the failing tests:** in copy mode the picker's title, button and checkbox are the copy's, the checkbox is unticked, a folder the item is already in is not greyed out, a folder without `canFile` is greyed with `copy.cantAdd`; in move mode there's no checkbox (the existing tests still pass); `askCopy` with two documents makes two `POST …/copy` calls in order and shows the Refusals dialog for one refused; Copy Here pressed twice sends each call once; the toast for a folder with `leftOut: 2` says so; `linked: false` adds `copy.noLink`. Menus: Copy To… follows Move To… in a document's, a folder's and a selection's menu and in More.
- [ ] **Step 2: Run** `npm test -- apps/user/src/organising apps/user/src/menus`. Expected: FAIL.
- [ ] **Step 3: Implement.** Reuse `eachItem` and `Refusals`; `toastWithLink` for **Show** (`/app/doc/{n}` or `/app/folders/{id}`); a folder copy's request shows a toast with `ProgressBar` (indeterminate) until it answers. Invalidate the target folder's listing.
- [ ] **Step 4: Browser test** in `organising.spec.ts`: copy a document into the second matter with the box ticked; the copy opens from Show with a new doc #, the second matter's number in Matter, and a Links row "Copied from".
- [ ] **Step 5: Docs:** the Copying sections rewritten for the app (what a copy carries, the checkbox, folders, what's left out, the 200-document limit).
- [ ] **Step 6: Commit** `Copy To… for documents and folders`, closing checks, open pull request 3.

---

## Pull request 4: Download as ZIP (spec §8)

### Task 8: The ZIP routes

**Files:**
- Create: `healdan-api/src/main/java/com/logicaldoc/healdan/api/ZipPlan.java`, `ZipResource.java`, `ZipNames.java`, `model/ZipPlanView.java`
- Modify: `HealdanSettings.java` (`zipMaxDocuments()`, `zipMaxBytes()`), `ApiViews.java` and `model/FolderView.java` (`canExport`), `DocumentResource.java` (make `recordDownload` reachable), `openapi.yaml`, `api.md`
- Test: `healdan-api/src/test/java/com/logicaldoc/healdan/api/ZipResourceTest.java`, `ZipNamesTest.java`

**Interfaces:**
- Produces:
  - `GET /v1/zip/plan?doc=…&folder=…` → `ZipPlanView {name: string, documents: int, bytes: long, leftOut: int}`.
  - `GET /v1/zip?doc=…&folder=…` → `200 application/zip`, `Content-Disposition` by `DocumentResource.disposition`.
  - `static ZipPlan ZipPlan.of(List<Long> docNumbers, List<Long> folderIds, User user)` with `entries()` (path and document), `leftOut()`, `bytes()`, `name()`; it throws the refusals.
  - `static String ZipNames.entry(String folderPath, String fileName, Set<String> taken)`.
  - `FolderView.canExport: boolean` (Export, by `ApiViews.may`).
- Consumes: `AccessChecks`, `DocumentResource.recordDownload`, `StorageUnreachableException`.

- [ ] **Step 1: Write the failing tests.** `ZipNamesTest`: `entry("", "a.pdf", {…"a.pdf"})` is `"a (2).pdf"`, then `"a (3).pdf"`; a name `"../x"`, `"a/b.txt"`, `"a\\b.txt"` and one with `\u0000` come back with no `/`, `\`, `..` segment or control character; a folder path keeps its `/` between segments only. `ZipResourceTest`:

```java
@Test public void documentsNeedOnlyDownload()        // two docs, caller Read Only: 200; the archive has both at its top
@Test public void leavesOutWhatCantBeDownloaded()    // one of three lacks Download: plan.leftOut 1, documents 2; archive has 2
@Test public void noneLeftIsForbidden()              // 403 forbidden
@Test public void aFolderNeedsExport()               // folder without Export: 403 forbidden, cause no-export, from plan and from the download
@Test public void aFoldersTreeGoesUnderItsName()     // "Old Drafts/a.docx", "Old Drafts/Sub/b.pdf"; unreadable subfolder and its documents absent; leftOut counts them
@Test public void namesTheArchive()                  // one folder alone: "Old Drafts.zip"; otherwise "Documents.zip"
@Test public void refusesOverEitherLimit()           // zip.maxDocuments=1: 413 too-large; zip.maxBytes=1: 413 too-large
@Test public void refusesMoreThan200Items()          // 201 doc params: 400
@Test public void recordsEachDocumentAndEachFolder() // event.downloaded on each document in the archive, none on one left out; FolderEvent.EXPORTED on the folder
@Test public void anUnreachableStoreAnswersBeforeTheFirstByte() // 503 storage-unreachable, not a 200
@Test public void worksAsAPlainNavigation()          // web session, GET, no X-Healdan-Client: 200
@Test public void folderViewSaysCanExport()
```

- [ ] **Step 2: Run** both classes. Expected: FAIL.
- [ ] **Step 3: Implement.** `ZipResource.download` builds the plan, opens the first entry's stream before answering (so an outage is a `503`), then streams a `ZipOutputStream` through `StreamingOutput`, recording each document as it's added. Current versions only; aliases, search folders and password-protected documents count in `leftOut`.
- [ ] **Step 4: Contract (`canExport` in `FolderView`'s `required`), `api.md` ("Downloading Several as a ZIP").**
- [ ] **Step 5: Run** the two classes with `FolderResourceTest,RouteCoverageTest,ContractTest`. Expected: PASS.
- [ ] **Step 6: Commit** `Download several documents or a folder as one ZIP`.

### Task 9: Download as ZIP in the app

**Files:**
- Modify: `apps/user/src/actions/useDocumentActions.ts`, `download.ts`, `SelectionActions.tsx`, `apps/user/src/menus/ContextMenus.tsx`, the shared strings
- Modify: `site/content/user/documents/downloading-documents/index.md`, `known-limitations.md`, `the-classic-interface.md`
- Test: `apps/user/src/actions/zip.test.tsx` (new), `apps/user/src/views/Toolbar.test.tsx`, `ContextMenus.test.tsx`; `e2e/working.spec.ts`

**Interfaces:**
- Consumes: Task 8's routes; `launchDownload` (`@healdan/shell`).
- Produces: `downloadZip({documents, folders})` in `actions/download.ts`; `DocumentActions.download` covering several; strings `zip.download` ("Download as ZIP"), `zip.needExport` ("Download as ZIP: you need the Export permission on {folder}"), `zip.tooMany` ("Download as ZIP: select 200 or fewer, or their folder"), `zip.done` ("Downloaded {name}: {count} documents"), `zip.leftOut` ("{count} were left out, as you can't download them.").

- [ ] **Step 1: Write the failing tests:** with one document the Download icon does what it does today; with three its accessible name is "Download as ZIP" and pressing it calls `/v1/zip/plan` then launches `/v1/zip` with the same query; with a folder lacking `canExport` it's disabled and named by `zip.needExport`; with 201 items it's disabled and named by `zip.tooMany`; a plan refusal shows its `detail` and launches nothing; the toast carries `leftOut`. Menus: Download as ZIP is in a selection's menu and a folder's three menus.
- [ ] **Step 2: Run** `npm test -- apps/user/src/actions apps/user/src/views/Toolbar.test.tsx apps/user/src/menus`. Expected: FAIL.
- [ ] **Step 3: Implement.**
- [ ] **Step 4: Browser test** in `working.spec.ts`: select two documents, Download as ZIP, a real `200` whose suggested name is `Documents.zip` (`downloadBy`).
- [ ] **Step 5: Docs:** Several Documents and A Whole Folder rewritten (Export for a folder, what's left out, the limits).
- [ ] **Step 6: Commit** `Download as ZIP from the toolbar and the menus`, closing checks, open pull request 4.

---

## Pull request 5: Permissions (spec §9)

### Task 10: Folder access for a holder of Security

**Files:**
- Modify: `healdan-core/src/main/java/com/logicaldoc/healdan/admin/access/FolderAccessService.java`
- Create: `healdan-core/src/main/java/com/logicaldoc/healdan/admin/access/AccessActor.java`
- Test: `healdan-core/src/test/java/com/logicaldoc/healdan/admin/access/FolderAccessByHolderTest.java` (and the existing `FolderAccessServiceTest` unchanged and passing)

**Interfaces:**
- Produces:
  - `enum AccessActor { ADMIN, HOLDER }`.
  - `FolderAccess read(long folderId, User actor)` unchanged; new `FolderAccess save(long folderId, List<AccessGrant> grants, User actor, AccessActor as)` and `followParent(long folderId, User actor, AccessActor as)`. The existing three-argument methods call these with `ADMIN`. `HOLDER` needs `Permission.SECURITY` on the folder (else `HealdanVetoException` with the existing "only administrators" replaced by a `forbidden` the API maps to `403`: throw `AccessDeniedException`, a new subclass of `HealdanVetoException` in this package), refuses a template's folder, and then applies every rule `ADMIN` gets.
  - `List<AccessRow> parentRows(long folderId)`: the parent's effective rows for a folder inside a matter, empty for a matter's own folder.
  - `static void requireStillHolds(User actor, Permission permission, Folder folder)` used after the store, inside the transaction: throws `HealdanVetoException("This would take away your own right to change these permissions.")`.
- Consumes: `PermissionRules`, `AclMath`, `WorkspaceAdmin.workspaceFolder`.

- [ ] **Step 1: Write the failing tests,** as a non-admin `owner` in a group with Full Access on a matter, and `reader` with Read Only:

```java
@Test public void aHolderChangesAFolderInsideTheMatter()   // lower a group to Read Only on Drafts: saved; ld_folder_acl shows it; a folder.access-changed record exists naming owner
@Test public void aHolderChangesTheMattersOwnFolder()      // add a person who can see the Store: saved
@Test public void aNonHolderIsDenied()                     // reader: AccessDeniedException
@Test public void theParentsLimitHolds()                   // grant Full Access on Drafts to a group the matter gives Read/Write: HealdanVetoException (P1's words)
@Test public void theStoreRuleHolds()                      // add someone who can't see the Store to the matter's folder: refused, words name the Store
@Test public void theOwnersRowStays()                      // drop the owner's row from the matter's folder: refused
@Test public void theReadOnlyCapHolds()                    // a read-only person given Read/Write: refused
@Test public void cantLockThemselvesOut()                  // owner lowers their only group to Read/Write: refused with the exact sentence; rows unchanged afterwards
@Test public void anAdminMayRemoveTheirOwnRow()            // ADMIN: no lockout rule
@Test public void aTemplatesFolderIsRefusedToAHolder()
@Test public void followParentAsAHolder()                  // allowed inside a matter; refused on the matter's own folder
@Test public void parentRowsAreTheParentsEffectiveRows()
```

- [ ] **Step 2: Run** `mvn -pl healdan-core test -Dtest=FolderAccessByHolderTest`. Expected: FAIL to compile.
- [ ] **Step 3: Implement.** Replace `requireAdmin` at the top of `save` and `followParent` with a check by `AccessActor`; leave `applyToSubfolders` admin-only. The lockout check runs after the store and before the commit, so a refusal rolls the change back (`HealdanVetoException` does).
- [ ] **Step 4: Run** `mvn -pl healdan-core test -Dtest='FolderAccessByHolderTest,FolderAccessServiceTest'`, then `mvn -pl healdan-core -DskipTests install`. Expected: PASS.
- [ ] **Step 5: Commit** `Let a holder of Security change a folder's permissions, by the same rules`.

### Task 11: Document access

**Files:**
- Create: `healdan-core/src/main/java/com/logicaldoc/healdan/admin/access/DocumentAccessService.java`, `DocumentAccess.java`
- Modify: `AccessLevel.java` (a level's permissions for a document)
- Test: `healdan-core/src/test/java/com/logicaldoc/healdan/admin/access/DocumentAccessServiceTest.java`

**Interfaces:**
- Produces:
  - `record DocumentAccess(long docId, long folderId, String folderName, List<AccessRow> folderRows, List<AccessRow> exceptions, boolean canChange)`.
  - `DocumentAccess DocumentAccessService.read(Document document, User actor)`.
  - `DocumentAccess DocumentAccessService.save(Document document, List<AccessGrant> exceptions, User actor)`; needs Security on the document or an administrator.
  - `Set<Permission> AccessLevel.documentPermissions()`: the level's permissions without `ADD`, `IMPORT`, `EXPORT`, `STORE`; and `static AccessLevel AccessLevel.ofDocument(Set<Permission>)` by exact match, else `CUSTOM`.
- Consumes: `AclMath.effective(folderId)`, `PermissionsDocumentListener`, `FolderAccessService.requireStillHolds`, the admin record writer `FolderAccessService` uses (kind `document.access-changed`).

- [ ] **Step 1: Write the failing tests:**

```java
@Test public void readsTheFoldersRowsAndTheDocumentsOwn()
@Test public void anExceptionLowersAGroup()            // Property Group Read/Write on the folder, Read Only exception: a member's allowed permissions on the document are Read Only's five
@Test public void anExceptionLetsInSomeoneOffTheFolder() // readableDocument is present for them; the folder is still unreadable to them
@Test public void anEmptyListRemovesThemAll()
@Test public void levelsFitADocument()                 // Full Access stores 21 flags and reads back as full-access; Read/Write has no add
@Test public void aRowThatGrantsNothingIsRefused()     // the listener's words
@Test public void needsSecurity()                      // AccessDeniedException
@Test public void cantLockThemselvesOut()              // an exception that lowers the actor's only Security-bearing group
@Test public void isRecorded()                         // the document's history has a PERMISSION event; an admin record document.access-changed
```

- [ ] **Step 2: Run.** Expected: FAIL to compile.
- [ ] **Step 3: Implement,** storing through `DocumentDAO.store` with `DocumentEvent.PERMISSION`.
- [ ] **Step 4: Run** the class; install `healdan-core`. Expected: PASS.
- [ ] **Step 5: Commit** `A document's exceptions to its folder's permissions`.

### Task 12: The access routes and the groups lookup

**Files:**
- Create: `healdan-api/src/main/java/com/logicaldoc/healdan/api/AccessResource.java`, `GroupResource.java`, `model/AccessRowView.java`, `model/FolderAccessView.java`, `model/DocumentAccessView.java`, `model/AccessChange.java`, `model/GroupHit.java`
- Modify: `ProblemMapper.java` (`AccessDeniedException` → `403 forbidden`), `openapi.yaml` (repeat `Permission`, `AccessLevel`, `AccessRow` from `openapi-admin.yaml` unchanged), `api.md`
- Test: `healdan-api/src/test/java/com/logicaldoc/healdan/api/AccessResourceTest.java`, `GroupResourceTest.java`

**Interfaces:**
- Produces (spec §9.4):
  - `GET /v1/folders/{id}/access` → `FolderAccessView {folderId, follows: {id, name}|null, rows: AccessRow[], parentRows: AccessRow[], canChange}`.
  - `PUT /v1/folders/{id}/access`, body `AccessChange {rows?: Grant[], followParent?: true}`, `Grant {groupId?: long, userId?: long, level: "read-only"|"read-write"|"full-access"|"custom"}` → the new `FolderAccessView`.
  - `GET /v1/documents/{docNumber}/access` → `DocumentAccessView {folder: {id, name}, rows: AccessRow[], exceptions: AccessRow[], canChange}`.
  - `PUT /v1/documents/{docNumber}/access`, body `{exceptions: Grant[]}` → the new `DocumentAccessView`.
  - `GET /v1/groups?q=` → `GroupHit[]` `{id, name}`, 20 at most.
- Consumes: Tasks 10 and 11.

- [ ] **Step 1: Write the failing tests.** `GroupResourceTest`: a name match is found by any signed-in non-admin; a person's own group (`ld_type` 1) and a deleted group never are; at most 20; `q` is trimmed; signed out is `401`. `AccessResourceTest`:

```java
@Test public void aReaderSeesTheListAndCantChange()        // GET 200, canChange false; PUT 403 forbidden
@Test public void outsideAMatterIs404()                    // a Store's folder, a template's, a search folder
@Test public void aNamedLevelSetsExactlyItsPermissions()
@Test public void customKeepsTheRowAsItIs()                // a row of 7 permissions sent back as custom: unchanged
@Test public void customForANewRowIs422()
@Test public void aRowNamingBothOrNeitherOrTwiceIs422()    // each, with its field
@Test public void aRuleRefusalIs409WithItsWords()          // P1; the self-lockout sentence
@Test public void aDeletedGroupOrDisabledPersonIsRefusedByName() // 409 refused, detail names them
@Test public void followParentAndSetOwn()
@Test public void aDocumentsExceptionsRoundTrip()
@Test public void parentRowsComeForAFolderInsideAMatter()
```

- [ ] **Step 2: Run** both. Expected: FAIL.
- [ ] **Step 3: Implement,** mapping `Grant` to `AccessGrant` (a named level to its permissions, `documentPermissions()` for a document; `custom` to the stored row's).
- [ ] **Step 4: Contract (`OpenApiFileTest` must still pass), `api.md` ("Permissions").**
- [ ] **Step 5: Run** both with `RouteCoverageTest,ContractTest,OpenApiFileTest` and the admin `AdminFolderAccess*Test`. Expected: PASS.
- [ ] **Step 6: Commit** `Read and change who can use a folder or a document, and look up groups`.

### Task 13: The access components, shared

**Files:**
- Create: `healdan-web/web/packages/shell/src/access/` with `levels.ts`, `grants.ts`, `AccessRows.tsx`, `LevelPicker.tsx`, `AddPersonOrGroup.tsx`, `typing.ts`, their tests, and exports in `packages/shell/src/index.ts`
- Modify: `apps/admin/src/workspace/AccessPanel.tsx`, `EveryPermission.tsx`, `levels.ts`, `grants.ts`, `AddPersonOrGroup.tsx` (the last three become re-exports or go), `apps/admin/src/strings/en-US.ts`, `packages/ui/src/strings/en-US.ts`
- Test: the moved `levels.test.ts`; `packages/shell/src/access/AccessRows.test.tsx`, `AddPersonOrGroup.test.tsx`; the Admin app's `WorkspaceEditor.test.tsx` and `e2e/admin-access.spec.ts` unchanged and passing

**Interfaces:**
- Produces, from `@healdan/shell`:
  - `type Permission` (the contract's 25 names, declared here; a compile-time check in each app that the public and the admin contracts' `Permission` equal it), `PERMISSIONS`, `NAMED_LEVELS`, `permissionsOf(level, kind: 'folder' | 'document')`, `levelOf(permissions, kind)`.
  - `<AccessRows rows editable limit? onLevel onRemove />` where `limit?: (row) => NamedLevel[]` gives the levels allowed and the component greys the rest with `access.moreThan`.
  - `<AddPersonOrGroup searchGroups searchPeople exclude onAdd disabledReason? />` with `searchGroups: (q: string) => Promise<{id: number; name: string}[]>` and the same shape for people.
  - Shared strings `access.*` (title "Who Can Use {name}", "Person or Group", "Access", the three level names "Read Only", "Read/Write", "Full Access", "Custom ({count} permissions)", "Add Person or Group", "Set Own Permissions", "Follow {parent}", and the Global Constraints' sentences).
- Consumes: nothing new.

- [ ] **Step 1: Move the tests first** (`levels.test.ts` to shell, adding the document kind: Read/Write for a document has no `add`; Full Access has 21), and write `AccessRows.test.tsx` (a greyed level shows "More than {parent} allows" and can't be chosen; a Custom row offers Keep, the three levels and Remove) and `AddPersonOrGroup.test.tsx` (it calls the two searches it was given, debounced; an excluded entry isn't offered).
- [ ] **Step 2: Run** `npm test -- packages/shell/src/access`. Expected: FAIL.
- [ ] **Step 3: Move and generalise the code;** rebuild the Admin app's `AccessPanel` on it, passing `/v1/admin/groups` and `/v1/users` as its searches. The Admin app's strings that moved are deleted from its catalogue.
- [ ] **Step 4: Run** all web checks and `npm run build` (its `check-dist.mjs` must still find no admin string in the User app). Expected: PASS, with the Admin app's access tests untouched.
- [ ] **Step 5: Commit** `Move the access levels, rows and finder into the shared shell`.

### Task 14: Permissions in the User app

**Files:**
- Create: `apps/user/src/access/AccessTab.tsx`, `AccessDialog.tsx`, `AccessProvider.tsx`, `queries.ts`
- Modify: `apps/user/src/details/DetailsTab.ts` (`'access'`), `DetailsPanel.tsx`, `apps/user/src/actions/useDocumentActions.ts`, `MoreMenu.tsx`, `apps/user/src/menus/ContextMenus.tsx`, `App.tsx` (the provider), the shared strings
- Test: `apps/user/src/access/AccessTab.test.tsx`, `AccessDialog.test.tsx`, `ContextMenus.test.tsx`

**Interfaces:**
- Consumes: Task 12's routes, Task 13's components.
- Produces: `useAccess().open({kind: 'document', docNumber} | {kind: 'folder', id, name})`; `DocumentActions.permissions`; strings `access.tab` ("Access"), `access.fromFolder` ("From the Folder {name}"), `access.exceptions` ("Exceptions for This Document"), `access.none` ("None"), `access.change` ("Change…"), `access.menu` ("Permissions…"), `access.notOnParent`.

- [ ] **Step 1: Write the failing tests.** Tab: both lists drawn; "None" with no exceptions; Change… only with `canChange`. Dialog, document: the folder's rows read-only, the exceptions editable, the exact line from Global Constraints; Save sends `{exceptions}`. Dialog, folder following its parent: the parent's rows and Set Own Permissions, which makes them editable; with its own rows: Follow {parent}, the folder's line, a level outside `parentRows` greyed, and adding someone not in `parentRows` below the matter's own folder refused in the finder with `access.notOnParent`. Without `canChange`: no controls. Save pressed twice sends one request; a `409` shows its `detail` and keeps the dialog and its entries. Menus: Permissions… in More for one document, a document's menu and a folder's three menus.
- [ ] **Step 2: Run** `npm test -- apps/user/src/access apps/user/src/menus`. Expected: FAIL.
- [ ] **Step 3: Implement.** The dialog refetches on open. After a save, invalidate the item's access query and, for a folder, its listing (`canExport` and the like may have changed).
- [ ] **Step 4: Run** the web checks. Expected: PASS.
- [ ] **Step 5: Commit** `The Access tab and the permissions dialog`.

### Task 15: The fixture, the browser spec and the docs

**Files:**
- Create: `healdan-core/src/main/java/com/logicaldoc/healdan/seed/SmokeMatterOwnerSeed.java`; `healdan-web/web/e2e/permissions.spec.ts`
- Modify: `SeedRunner.java` (`ORDER`), `healdan-core/CLAUDE.md` or `docker/CLAUDE.md` where the smoke fixtures are listed
- Modify: `site/content/user/working-with-matters/document-permissions.md` (rewritten, its callout gone; folders' permissions added), the Admin Guide page that describes the levels, `known-limitations.md`, `the-classic-interface.md`
- Test: `healdan-core/src/test/java/com/logicaldoc/healdan/seed/SmokeMatterOwnerSeedTest.java`

**Interfaces:**
- Produces: seed step `smoke-matter-owner`, which runs only where the smoke fixture does (as `SmokeWebUserSeed` decides) and gives `webuser`'s own group Full Access on the smoke fixture's second matter's own folder.

- [ ] **Step 1: Write the failing seed test:** after the step, `webuser` holds Security on that matter's folder; run twice, once applied.
- [ ] **Step 2: Implement the step,** after `smoke-second-matter` in `ORDER`. Check no existing browser spec relied on `webuser` lacking a permission there (`organising.spec.ts`, `folders.spec.ts`); if one did, use a matter of the step's own.
- [ ] **Step 3: Write `permissions.spec.ts`** (as `webuser`): open a folder's Permissions…, Set Own Permissions, lower Everyone to Read Only, Save, reopen and see it; add an exception on a document and see it in the Access tab; a level above the parent's is greyed out.
- [ ] **Step 4: Run** `mvn -pl healdan-core test -Dtest=SmokeMatterOwnerSeedTest` and `docker/tests/test-web.sh`. Expected: PASS.
- [ ] **Step 5: Docs.**
- [ ] **Step 6: Commit** `Permissions: the smoke fixture, the browser spec and the guides`, closing checks, open pull request 5.

---

## Pull request 6: The Block (spec §10)

### Task 16: The gate

**Files:**
- Create: `healdan-web/src/main/java/com/logicaldoc/healdan/web/app/ClassicGateFilter.java`, `ClassicAddresses.java`
- Modify: `OldLinkFilter.java` (so the two never both answer `/frontend.jsp`), `healdan-core/src/main/java/com/logicaldoc/healdan/web/Landing.java`, and its callers that know the person (`BrowserSignIn`, M4's `SignInResource.landing`)
- Test: `healdan-web/src/test/java/com/logicaldoc/healdan/web/app/ClassicGateFilterTest.java`, `ClassicAddressesTest.java`; `healdan-core/src/test/java/com/logicaldoc/healdan/web/LandingTest.java`

**Interfaces:**
- Produces:
  - `ClassicAddresses.CLOSED` and `ClassicAddresses.REDIRECTED` (the `@WebFilter` url patterns of spec §10.2: `REDIRECTED` = `/frontend.jsp`, `/mobile.jsp`, `/mobile/*`; `CLOSED` = `/frontend/*`, `/data/*`, `/wk-event`, `/upload`, `/uploadresource`, `/thumbnail`, `/convertpdf/*`, `/download-attachment`, `/zip-export`, `/stat`, `/log`, `/avatar`, `/legal`, `/dashletcontent`, `/webservicechart`, `/echo`, `/sessions/*`, `/prev/legal.jsp`, `/prev/index.jsp`), and `ClassicAddresses.OPEN` (spec §10.3's, as patterns), used only by the tests.
  - `static String Landing.page(User user)`: `/app/` for a non-admin whatever Start In says; `Landing.page()` otherwise.
- Consumes: `SessionManager` (read the session without renewing it or creating an HTTP session: look the `sid` up from the header, the `ldoc-sid` cookie, the existing HTTP session's attribute and the API key, in that order, as `SessionManager.getSession(request)` does, with `request.getSession(false)`), `AccessChecks.isAdmin`, `OldLink.of(request)`.

- [ ] **Step 1: Write the failing tests.** `ClassicGateFilterTest` (servlet mocks, as `OldLinkFilterTest`):

```java
@Test public void aNonAdminIsRedirectedFromThePage()        // /frontend.jsp → 302 /app/, Cache-Control no-store
@Test public void aNonAdminIsRefusedEachClosedAddress()     // each of CLOSED → 403, no-store, the chain not called; by web session, by sid header, by ldoc-sid cookie
@Test public void anAdministratorPasses()                   // the chain is called for each
@Test public void noSessionPasses()                         // the chain is called; no HTTP session was created (request.getSession(false) still null)
@Test public void anOldLinkStillGoesToItsDocument()         // /frontend.jsp?docId=… as a non-admin → /app/doc/<n>, once
@Test public void theViewerWithATicketPasses()              // /prev/index.jsp?ticketId=x → the chain; without → 403
@Test public void groupsAreReadFresh()                      // an admin's request passes; remove them from admin; the same session's next request is 403
@Test public void aSessionOpenedAsAnotherAccountIsJudgedAsThatAccount()
@Test public void theSessionIsNotRenewed()                  // its last-renew time is unchanged after a refused request
```

`ClassicAddressesTest`: parse `logicaldoc-webapp/src/main/webapp/WEB-INF/web.xml`'s `url-pattern`s, the JSPs under `logicaldoc-gui/war` and every `@WebServlet`/`@WebFilter` value in the `healdan-*` modules' sources; assert each is matched by exactly one of `CLOSED`, `REDIRECTED`, `OPEN` or a short `ALREADY_REFUSED` list (`/setup*`, the 404'd `/pswrecovery` and `/login/{login,security,info}`), so an address a later sync adds fails here until someone classifies it. `LandingTest`: Start In classic, a non-admin → `/app/`; an admin → `/frontend.jsp`.

- [ ] **Step 2: Run** `mvn -pl healdan-web test -Dhealdan.web.skip=true -Dtest='ClassicGate*,ClassicAddresses*'`. Expected: FAIL to compile.
- [ ] **Step 3: Implement.** Refusals use `setStatus`, never `sendError`. If `ClassicAddressesTest` finds an address in no list, classify it by spec §10.3's last paragraph and add it to the spec's tables in this commit.
- [ ] **Step 4: Run** those tests with `OldLinkFilterTest`, `LandingTest` and `BrowserSignInTest`. Expected: PASS.
- [ ] **Step 5: Commit** `Close the Classic Interface to everyone outside the admin group`.

### Task 17: The apps, the specs and the Docker tests

**Files:**
- Modify: `healdan-web/web/packages/shell/src/frame/PersonMenu.tsx` (an `admin` prop), `apps/user/src/frame/PersonMenu.tsx`, `apps/admin/src/frame/` where it renders the menu
- Modify: `apps/user/src/frame/PersonMenu.test.tsx`; `e2e/signin.spec.ts` (59–71), `e2e/signin-page.spec.ts` (137–145)
- Create: `healdan-web/web/e2e/classic-block.spec.ts`

- [ ] **Step 1: Change the tests first:** a non-admin's person menu has no Classic Interface and an administrator's has; `signin.spec.ts` and `signin-page.spec.ts` expect `webuser` to land in `/app/` where they expected `/frontend.jsp`. `classic-block.spec.ts`: as `webuser`, going to `/frontend.jsp` ends at `/app/`, and a `fetch` of `/data/folders.xml` and of `/frontend/info` answers `403`; as `admin`, `/frontend.jsp` loads the Classic Interface.
- [ ] **Step 2: Run** `npm test -- PersonMenu`. Expected: FAIL.
- [ ] **Step 3: Implement** the prop; the Admin app passes `true`.
- [ ] **Step 4: Run** the web checks, `docker/tests/test-web.sh` and `docker/tests/smoke-test.sh`. Expected: PASS; the smoke test's Classic calls all run as `admin`. If one doesn't, it's a finding: report it before changing the test.
- [ ] **Step 5: Commit** `Classic Interface in the person menu for administrators only`.

### Task 18: Docs and records

**Files:**
- Modify: `site/content/user/the-classic-interface.md` (administrators only), `site/content/user/getting-started/signing-in/index.md`, the Admin Guide's Healdan Settings page (Start In for a non-admin; the three limits and their `hd_setting` names, set in the database until they have a screen), `site/content/install/upgrading.md` (what changes for non-admins at this version), `site/content/install/known-limitations.md`
- Modify: `healdan-web/CLAUDE.md`, `healdan-api/CLAUDE.md`, `healdan-core/CLAUDE.md` (the gate; the shared access components; the copy and ZIP rules; `AccessActor`), root `CLAUDE.md` only if a statement there became untrue
- Modify: `docs/ROADMAP.md` (the Admin app row and the User app row: built, with the pull requests), `docs/reference/upstream-edits.md` (this spec: none), the spec's status line

- [ ] **Step 1: Find what sends a non-admin a system message** (`grep -rn "SystemMessage" logicaldoc-core/src/main healdan-*/src/main` and the callers of `SystemMessageDAO.store`), and add the list to Healdan-Project/healdan#345 as a comment with the notes question, as spec §11 asks. Ask the owner before posting the comment.
- [ ] **Step 2: Write the docs and the records.**
- [ ] **Step 3: Run** `python3 .github/scripts/check-site-sources.py`, `python3 .github/scripts/check-site-links.py` and `hugo --source site --panicOnWarning`. Expected: PASS.
- [ ] **Step 4: Commit** `The Classic Interface is for administrators: docs and records`, closing checks, open pull request 6.
