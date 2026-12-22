---
title: Editing and Versions
weight: 4
---

While a Healdan document is open in LibreOffice, Word, Excel or PowerPoint, it's checked out to you, and the window is
the helper's local copy of it. You edit and save as usual, and the helper sends each save to Healdan.

## The Title Bar

The title bar shows the document's name, doc # and version: `Lease agreement #1234 v2.1`. The version is the one
your copy holds, so it moves on with each save that reaches Healdan. A read-only copy's title ends in "(read-only)".

### In Word, Excel and PowerPoint

Word, Excel and PowerPoint take the title from the name of the file they have open, which is the helper's local copy.

- **In Word and Excel,** once Healdan has your save, the helper saves the window again under the new version's name,
  without a prompt, so the title moves on with each save, as in LibreOffice. In Word, a
  [doc ID footer](../doc-id-footer/) moves on with it.
- **While there are changes you haven't saved,** the title waits, as renaming would save them too, as a version you
  didn't ask for. It catches up at your next save, going straight to that save's version: from `v2.1` to `v2.3`, say.
- **In PowerPoint,** the title stays at the version the presentation was opened as. After the helper renames a
  presentation that PowerPoint has open, PowerPoint's **⌘S** asks where to save it, so the helper doesn't. Your saves
  still reach Healdan, and the helper's menu shows the version Healdan has.
- **The first time** Word or Excel saves into the helper's folder, it asks for access to it, and a notice from the
  helper says what to do: click **Select…**, go up one level, select **Copies**, and click **Grant Access**. Each app
  asks once.

The title's form is also the doc ID: type `#1234 v2.1` into any search box to find that version. See
[Versions](../../documents/versions/) for how versions and snapshots are numbered.

## Saving as You Work

Press **⌘S**, or **File › Save**, as you always would.

- **LibreOffice saves at once,** to your Mac. You never wait for the server.
- **The helper sends the save to Healdan** as a snapshot, once the file has stopped changing. A few seconds later
  the title bar moves on: `v2.1` becomes `v2.2`.
- **A Word, Excel or PowerPoint file** saves in its own format, without LibreOffice asking whether to keep it.
- **Saves close together** go to Healdan in order. If a newer save is waiting before an older one has started, only
  the newer one goes, as it holds everything. The title bar ends on your last save.
- **If Healdan can't be reached,** the save waits on your Mac until it can. See
  [When Things Go Wrong](../when-things-go-wrong/#healdan-cant-be-reached).

Saving never renames the document in Healdan, whatever the copy's file is called.

## Save as New Version

Choose **Healdan › Save as New Version**, or **Save as New Version** on the Healdan toolbar (the Healdan tab, in Word,
Excel and PowerPoint), to start the document's next version: `v2.2` becomes `v3.0`.

- Unsaved changes are saved first, and that save becomes the new version.
- With no unsaved changes, the document as it stands becomes the new version.
- If you save again while the new version is still waiting for an earlier save to reach Healdan, that later save
  becomes the new version instead, as it holds everything.
- A read-only copy can't: use Save as New Document instead (from Word, see
  [Read-Only Copies](../opening-documents/#read-only-copies)).

## Save as New Document

Choose **Healdan › Save as New Document…**, or **File › Save As** on a Healdan document, to file what's in the window
as a new document with its own doc #. In Word, Excel and PowerPoint, press **Save as New Document** on the Healdan
tab: their own Save As stays Office's own. The Save as New Document window is the Save to Healdan window (see
[Saving to Healdan](../saving-to-healdan/)), filled in from the original:

- it starts in the original's folder, with its properties;
- the name is the original's;
- the original's format is chosen, if the app offers it.

Choose where it goes, change what you need to, and save. Then:

- **The window becomes the new document,** with its own title, such as `Lease agreement #1240 v1.0`, checked out to
  you.
- **The original is let go:** its check-out ends, and it stays at the last version you saved to it. Changes you hadn't
  saved go only into the new document.
- **The doc ID footer,** if the document has one, shows the new document's number: see
  [The Doc ID Footer](../doc-id-footer/).

## Properties

Choose **Healdan › Properties…**, or **Properties** on the Healdan toolbar (the Healdan tab, in Word, Excel and
PowerPoint), to see or change the document's properties without leaving the app. They're the properties the **Properties** tab of the document's details shows in the web page.

![The Properties window for #31: a header with the document's icon, Subscription Agreement – Draft.docx, and #31 · v2.0 · 13 KB, then the read-only Client 1003 – Kestrel Software Ltd and Matter 1003.1 – Series A Investment, then Author Helen Ashcombe, Typist Chris Doyle, Class Agreements, marked required with a star, Subclass Draft, Comments and Legacy doc #, with Cancel and Save, which is greyed out as nothing has changed yet](properties.png)

On Ubuntu, the helper still shows a window of its own, laid out a little differently: the picture is the Mac's.

- **The header** gives the document's doc #, version and size, as in `#31 · v2.0 · 13 KB`.
- **Client and Matter** are read-only: they show the matter the document is filed in and its client, and can't be
  changed here.
- **The fields follow the Class,** as in the web page: choose another, and the properties your firm keeps to some
  Classes come and go with it (see
  [Properties for Some Classes](../../working-with-matters/properties/#properties-for-some-classes)).
- **A date,** such as a filed email's Sent, is in your Mac's region's order: "Mar 3, 2026" in the US, "3 Mar 2026" in
  the UK.
- **Save** stores your changes in Healdan straight away. It's on once something has changed and every required field
  (marked with a star) has a value. If Healdan doesn't take a value, the foot says "Healdan didn't take some of the
  values: see the fields marked." and the window stays open. **Cancel**, **Esc** and the window's red button close it
  without saving.
- **If you may not edit the document,** or it's checked out to someone else, the properties are shown read-only with
  a note saying so, and the one button is **Close**.
- **On a document that isn't in Healdan yet,** Properties opens Save to Healdan instead.

## Closing

Close the document's window as usual. If LibreOffice asks whether to save your changes, **Save** sends them to
Healdan, and **Don't Save** leaves Healdan at your last save.

- **The helper checks the document in.** Changes Healdan hasn't had yet go with the check-in; otherwise the check-out
  is simply released.
- **Then it deletes the local copy,** once Healdan has confirmed it, and the document leaves the helper's menu.
- **LibreOffice's Recent Documents** doesn't list Healdan's copies. To reopen a document, open it from Healdan.
- **Word's, Excel's and PowerPoint's Open Recent** list each document you open from Healdan, though not the names
  Word's and Excel's copies take as you save. An entry for a copy that's gone can't be opened, and the helper can't
  remove it: open the document from Healdan instead.

## The Local Copies

The helper keeps the copies in `~/Library/Application Support/Healdan Helper/Copies/` (on Ubuntu,
`~/.local/share/healdan-helper/Copies/`), named after the title, such as
`Lease agreement #1234 v2.1.docx`. A copy open in LibreOffice or PowerPoint keeps the name it was opened with while
it's open, even as the title moves on; one open in Word or Excel takes each saved version's name. Leave the folder to
the helper: opening, moving or renaming a copy yourself would cut it off from Healdan.

A copy with changes Healdan hasn't confirmed is never deleted, even after a crash or a refused save. Once its window
has closed, the helper's menu lists it under **Not Yet in Healdan** until you file it. See
[When Things Go Wrong](../when-things-go-wrong/#your-check-out-ended).

When you sign in to another server, the copies left from the old one move to a folder of their own beside `Copies`,
such as `Copies from healdan.example`, and the helper never sends them to the new server. Close your documents first:
while one is still open in LibreOffice, the helper names it and doesn't sign in. They come back when you sign
in to the old server again.
