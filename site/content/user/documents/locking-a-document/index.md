---
title: Locking a Document
weight: 4
---

A locked document is frozen: nobody can change it until it's unlocked.

The app doesn't lock documents. It shows a lock a document already has, and [unlocks](#unlocking) it. A locked
document shows a padlock in the documents list, and its details show **Lock Info**.

## What a Lock Stops

While it's locked, nobody can check the document out, edit its properties, rename it, move it or delete it, the
person who locked it included. It can still be read, previewed, downloaded and copied.

- **In LibreOffice,** a locked document opens read-only, even for the person who locked it. See
  [Opening Documents](../../office/opening-documents/#read-only-copies).
- **Through Healdan's API,** saves are refused, even for the person who locked it.

## Unlocking

Only the person who locked it, or an administrator, can unlock it.

- **In the app,** select the document. Its details show **Lock Info**, with who locked it and when. If you locked it,
  choose **Unlock**, inside **Lock Info**, in the document's right-click menu or in the toolbar's **⋯** (More), and
  Healdan says "Unlocked 1 document". Select several of your locked documents to unlock them at once.

  ![The details of Particulars of Claim – As Filed.pdf, # 59, locked by its viewer: below its name and Favorites star, the Preview, Open, Download and Copy Link icons, then Lock Info, with User Tom Reeve (You) and Lock Time 3 Dec 2026, 14:00, and the Unlock button inside it](lock-info.png)
- **An administrator** unlocks anyone's lock with **Unlock…**, which asks first: it says who locked the document and
  when, and that once it's unlocked, anyone who can edit it can check it out. **Cancel** has the focus.

The app offers no **Unlock** to anyone else.

## Locking or Checking Out

A [check-out](../checking-out-and-checking-in/) says "I'm editing this": it stops others saving over your work, and
your check-in saves it. A lock says "nobody edits this", the person who locked it included. **Unlock** ends a lock,
and **Release…** a check-out.
