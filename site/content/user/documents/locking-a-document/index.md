---
title: Locking a Document
weight: 4
---

{{< callout type="info" >}}
Locking is in the [Classic Interface](../../the-classic-interface/), which only administrators can open: the Healdan app doesn't have it. An administrator opens it from their menu in the app, on the same sign-in. [Unlocking](#unlocking) is in the app too.
{{< /callout >}}

Locking a document freezes it: nobody can change it until it's unlocked.

## Locking

1. Right-click the document and choose **Lock**. You need the Write permission on it.
2. **Give a reason for this lock**, such as "Filed at court: don't change", and choose **Ok**.

The document shows a padlock in the documents list. Your locked documents are also listed on the Dashboard, under
**Documents locked**. The reason is kept in the document's [history](../document-history/), as the comment on "The
document has been locked".

### What a Lock Stops

While it's locked, nobody can check the document out, edit its properties, rename it, cut it or delete it: those are
greyed out on its menu, for you too. It can still be read, previewed, downloaded and copied.

- **In LibreOffice,** a locked document opens read-only, even for the person who locked it. See
  [Opening Documents](../../office/opening-documents/#read-only-copies).
- **Through Healdan's API,** saves are refused, even for the person who locked it.

### Unlocking

Only the person who locked it, or an administrator, can unlock it.

- **In the app,** select the document. Its details show **Lock Info**, with who locked it and when. If you locked it,
  choose **Unlock**, inside **Lock Info**, in the document's right-click menu or in the toolbar's **⋯** (More), and
  Healdan says "Unlocked 1 document". Select several of your locked documents to unlock them at once.

  ![The details of Particulars of Claim – As Filed.pdf, # 59, locked by its viewer: below its name and Favorites star, the Preview, Open, Download and Copy Link icons, then Lock Info, with User Tom Reeve (You) and Lock Time 3 Dec 2026, 14:00, and the Unlock button inside it](lock-info.png)
- **An administrator** unlocks anyone's lock with **Unlock…**, which asks first: it says who locked the document and
  when, and that once it's unlocked, anyone who can edit it can check it out. **Cancel** has the focus.
- **In the Classic Interface,** right-click the document and choose **Unlock**. Anyone else is refused, with a message
  naming who has it locked.

The app offers no **Unlock** to anyone else.

### Locking or Checking Out

A [check-out](../checking-out-and-checking-in/) says "I'm editing this": it stops others saving over your work, and
your check-in saves it. A lock says "nobody edits this", the person who locked it included. **Unlock** ends either.

While you edit a document's properties, it shows a padlock too, until you choose **Save** or **Cancel**.

## Password Protection

Healdan doesn't protect documents with a password. Giving a document one is refused, wherever it's tried and whoever
tries it, with "Healdan doesn't protect documents with a password."

A document given a password before keeps it until it's removed. Until then, the app, the
[Healdan Helper](../../office/) and Healdan's API don't open, download, check out or save it, though its properties
can still be read.

An administrator removes it in the Classic Interface, without knowing it: open the document, and choose **Unset
password** in the window that asks for its password.
