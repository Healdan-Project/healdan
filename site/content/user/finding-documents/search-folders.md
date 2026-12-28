---
title: Search Folders
weight: 3
---

A **search folder** is a folder in a matter whose list of documents comes from a rule, such as "documents anyone
changed in the last 30 days" or "invoices that aren't paid". It can't hold documents or folders of its own. A template
might include some, for example:

- **Recent Work:** documents anyone in the matter changed in the last 30 days.
- **My Recent Work:** documents you changed in the last 30 days. Each person sees their own list.
- **Unpaid Invoices:** documents of the Class Invoice with no Paid Date, whenever they changed.
- **Priya's Documents:** documents whose Author is Priya Nair.
- **Intake Emails:** emails whose Subject contains "Matter Intake:".

## Opening One

Search folders show among a matter's folders, by name, with their own icon: a folder with a magnifying glass.
They're in the **My Matters** tree in the left pane, and in the list of a matter's top level. Click one to open it,
and the main area lists its documents, as a folder's list does, with their **Title**, **Doc #**, **Version**,
**Author** and **Edit Date**.

- **Newest change first,** worked out each time you open the folder. No column heading is marked while the list is in
  this order.
- **Click a column's heading** to sort by it instead, and click it again to sort the other way.
- **Choose the columns** as in any list, your firm's own properties among them, whatever Class they're for. A search
  folder shares its columns with the folders whose Class has none of its own, so a change here shows there too. See
  [The List's Columns](../../getting-started/getting-around/#the-lists-columns).
- **At most 1,000 documents.** The count above the list says how many there are. When the folder's rule finds more
  than it can list, the count says "The newest 1,000 of more": you see the 1,000 changed last, and the older ones aren't
  in the list. Sorting puts those 1,000 in another order, and the **Filters** panel narrows them, so with a filter in use
  the count reads "7 of the newest 1,000", or "7 of the newest documents" while Healdan can't say how many there are
  without the filter. To find an older document, [search](../searching/) instead.

## What a Search Folder Shows

- **Only its own matter.** A search folder looks at its matter's workspace and everything in it.
- **What its rule says.** A rule can go by when documents changed, whose changes count (anyone's, or only yours), their
  Class and Subclass, whether they're emails, who their Author or Typist is, their Comments, an email's details, such as
  its Subject or the day it was sent, and your firm's own properties, such as a Status or a Paid Date. A document has to
  meet all of it.
- **Changes in a window, if it has one,** such as the last 30 days. A change is filing a document, a new version or
  snapshot, a property edit, a rename, or a move into the matter. Checking a document out or locking it doesn't count.
  A search folder with no window lists its documents however long ago they changed.
- **Documents with no Class too,** when its rule is for your firm's Default Class, which they count as.
- **Only what you can read.**

## Creating One

Administrators make and change a matter's search folders, and a workspace template's, in the Admin app: see the
Admin Guide's [A Search Folder's Rule](../../../admin/top-level-folders/#a-search-folders-rule). If a matter needs
one, or one's rule should change, ask an administrator.
