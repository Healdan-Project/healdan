---
title: Links Between Documents
weight: 9
---

A link ties two documents together, such as an email and an attachment filed with it, or a copy and the document it
was copied from, so that whoever has one in front of them can find the other. Both documents show it.

Healdan makes the links for you, when you file an email with its attachments or ask for a copy to be linked. Nobody
links two documents by hand in the app:

- **Filing an email with its attachments** links the email to each attachment filed as a document of its own. Filing
  from Outlook, tick **Also file attachments as separate documents** in the Healdan Helper's Save window (see
  [Filing Email from Outlook](../../office/filing-email/#attachments)).
- **Save to Matter** on an attachment in an email's reading pane links the document it files to the email (see
  [Emails](../../working-with-matters/emails/#save-to-matter)).
- **Copy To…** with **Link the Copy to the Original** ticked links each copy to the document it was copied from (see
  [Copying in the App](../copying-moving-and-deleting/#copying-in-the-app)). The box isn't ticked to begin with, and a
  copy made without it has no link.

## Seeing a Document's Links

Select a document and look at the foot of the **Properties** tab in its details. A document with links ends with a
**Links** section, which says how many in brackets, such as **Links (2)**. A document with none has no section.

Each link shows the other document's name, with its doc # and what it is to this document under it, such as
**# 51 · Attachment**:

| Shown as | The other document is |
|---|---|
| **Attachment** | an attachment filed with this email |
| **Attached to** | the email this document was filed with |
| **Copied from** | the document this one is a copy of, made with **Copy To…** and its box ticked |
| **Copy** | a copy of this document, made with **Copy To…** and its box ticked |
| **Linked** | linked to this one some other way, such as in the Classic Interface |

Click the other document's name to open it at its doc #.

You only see links to documents you can read. A link to a document you can't see, or to one in the Trash, isn't
shown, and isn't counted.

## Removing a Link

1. Choose the cross at the end of the link. Its tooltip says **Remove link to** and the other document's name and
   doc #.
2. Healdan asks "Remove this link?". Choose **Remove Link**.

Only the link goes: both documents stay as they are, where they are. You need the Write permission on the document
whose details you're in, and without it there's no cross. If someone else removed the link first, or you can no
longer see the other document, Healdan says "That link is no longer there for you." and reads the links again.

Removing the link between a copy and its original leaves both documents as they are: the copy stays a document of its
own, and only the link that said where it came from goes.

Removing the link between an email and one of its attachments means the attachment no longer counts as filed from that
email, so the email's reading pane offers **Save to Matter** for it again.

Removing a link is recorded in both documents' history, under your name, each naming the other document by its doc #
and name, so an administrator can see who removed it and when in the Admin app's
[Audit Trail](../../../admin/monitoring/audit-trail/).

## Links and Matters

A link doesn't put a document in a second matter, and doesn't share it with anyone: each document keeps its own folder
and permissions, and opening the other document still needs permission to read it.
