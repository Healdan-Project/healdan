---
title: Versions
weight: 1
---

A document's history is a series of **versions**, and each version has **snapshots** along the way.

## Versions and Snapshots

- **The first number is the version.** `2.0` is version 2.
- **The second is a snapshot of that version.** `2.1` and `2.2` are snapshots on version 2's way.
- **Most changes make a snapshot:** saving the file again, editing its properties, moving it or renaming it.
- **A new version is a decision.** When you check a document in in the Classic Interface, tick **New version
  (otherwise a snapshot)** to start the next version. Otherwise it's saved as a snapshot, as the app's **Check In**
  does.

So version 2.3 is the third snapshot after version 2 was started, and the next new version will be 3.0.

## Saving a File as a New Version

Drag **one** file from your desktop onto a document's row in the app. If it is the same kind of file (the same extension,
in any case), choose **Save as Version 4 of # 10431**, where 4 is the next version number; a file of another kind is
filed as a new document instead. The file becomes the document's next version, under the document's own name. It's the same
as **Save as new version** in the Classic Interface. A document held by someone else, or on a computer, or locked can't
take it: see [Filing a Document](../../working-with-matters/filing-a-document/#dropping-a-file-on-a-document).

## Where to See Them

- **In the app,** select a document and choose the **Versions** tab in its details, which says how many rows its
  timeline has in brackets, such as **Versions (4)**. It's a timeline down the left, with a dot for each version, the
  newest filled in and tagged **Current**. It lists each version once, newest first, as its latest snapshot:
  **Version 2** with **Latest 2.3** beside it; under it who made that snapshot, beside their initials, and when; and
  the comment they left, as a note. A version with earlier snapshots has a blue button under it, such as **3 Earlier**,
  which opens them under it, newest first, on a dotted line, and closes them again.
- **A snapshot that kept the file says what it was,** in a grey tag: **Properties Changed**, **Moved** or **Renamed**,
  or for anything else which file it has, such as **Same File as 2**. Editing the properties, moving or renaming a
  document makes a snapshot, but its file is the one before.
- **Each row has its own Preview and Download,** two icons at the end of its first line: point at one to see what it
  does, such as "Preview Version 2.3". **Preview** opens [Quick Look](../previews/) on that version, and **Download**
  saves that version's file (see [Downloading Documents](../downloading-documents/)). Quick Look's bar says which
  version it shows; **Open** is greyed out there, as it opens only the current file. An earlier version may have a
  third icon, **Restore** (see [Restoring an Earlier Version](#restoring-an-earlier-version)).
- **A long timeline loads 200 rows at a time:** choose **Show More Versions** for the rest. Until then, a version
  whose first snapshot hasn't come yet (2.0, for version 2) counts what it has with a plus, such as **3+ Earlier**, as
  it may have more on the next page, and opening it loads them. If they don't come, the tab says so, and **Show More
  Versions** asks again.
- **The File version column** in the Classic Interface's documents list shows the version the file was last saved as.
- **The Versions tab** in the Classic Interface shows the same timeline. Preview or download any of them from there.

![The details of Subscription Agreement – Draft.docx, # 31, selected in a folder's list: its name with the filled Favorites star, as it's one of your favourites, then the Preview, Open, Download, Copy Link and Check Out icons, and the Versions (3) tab chosen, a timeline newest first: Version 2, tagged Current, by Helen Ashcombe on 21 Nov 2026 at 16:00, then Version 1 with Latest 1.1 beside it, by Priya Nair on 15 Nov 2026 at 15:30, and its 1 Earlier button opened to show the version 1 snapshot under it on a dotted line, by Chris Doyle on 8 Nov 2026 at 14:30, each row with its Preview and Download icons, the two earlier rows with Restore after them, and its person's initials](versions.png)

## Restoring an Earlier Version

To go back to an earlier version's file, restore it. Its file becomes a new version at the top, and nothing between is
lost: restoring Version 2 of a document at Version 3 makes Version 4, and Versions 1 to 3 stay as they are.

1. In the app, select the document and choose its **Versions** tab.
2. On the version you want, choose the third icon after Preview and Download, **Restore Version 2**. Or right-click the
   version's row, or press Shift-F10 on it, and choose **Restore This Version…** (see
   [Right-Click Menus](../../getting-started/getting-around/#right-click-menus)). The menu also has the row's
   **Preview** and **Download**.
3. The question says who saved that version and when, and the number it becomes. Choose **Restore**.

The new version's comment is **Restored from Version 2**, and a message at the foot of the window says it's done.

- **Only the file comes back.** The document keeps its properties, its name and its folder as they are now. If the
  old file was another kind (a `.doc` that later became a `.docx`), the name takes the old file's extension.
- **It's offered only where it can be done:** on a document you may change, that nobody has checked out or locked, you
  included (check it in or release it first), and on a version whose file isn't already the current one. A snapshot
  since the last save that only changed the properties, or moved or renamed the document, has the current file, so
  it has no Restore.
- **There's no Undo.** To go back, restore the version you came from.
- **If it can't be done,** the question says why and stays open, so you can try again or cancel. If someone checked the
  document out meanwhile, for example, it says so.

## Finding a Version by Number

Type `#1234.2` in the search box and press Enter to go to version 2 of document 1234 as it stands, and `#1234.2.1` for
exactly snapshot 2.1. The snapshot is marked in blue, as a selected row is: on version 2's own row when it's the newest of version 2, and
otherwise under it, with version 2 opened to show it. See
[Finding a Document by Doc #](../../finding-documents/finding-by-doc-number/).
