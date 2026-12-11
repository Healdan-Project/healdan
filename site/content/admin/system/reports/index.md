---
title: Reports
weight: 8
---

LogicalDOC's reports are under **Administration → Reports**. Only admins have them to begin with, and each can be
given to a group, as [Giving a Report to Others](#giving-a-report-to-others) says.

The Admin app's [Audit Trail](../../monitoring/audit-trail/) lists what **Last Changes** does, what people did to
documents and folders, with sign-ins, accounts' history and every change made through the Admin app in one list, which
it filters by matter too, and exports as CSV. Its [Checked Out](../../monitoring/checked-out/) lists everyone's
check-outs, the documents **Locked documents** lists but those only locked, and releases one or several; and
Workspace Templates' [Deleted tab](../../workspace-templates/#deleted-templates) restores a deleted template, which
**Deleted folders** lists too. These reports stay for now.

![The Reports menu, with Deleted documents open: three documents in the Trash, with their version, size, when they were last changed and who deleted them](reports.png)

## The Reports

| Report | What it lists | What you can do from it |
|---|---|---|
| Last Changes | what people did to documents and folders: who, what, when and where. Filter it by person, dates, folder and kind of event | print it |
| Locked documents | documents that are checked out or locked, and who holds them. Filter it by who holds them | right-click one to **Unlock** it, download it, preview it, or open it in its folder. See [Unlocking Someone Else's Document](#unlocking-someone-elses-document). The Admin app's [Checked Out](../../monitoring/checked-out/) releases a check-out |
| Deleted documents | documents in the Trash, and who deleted them. Filter it by who deleted them and by folder | right-click one to **Restore** it, or **Permanently Delete** it |
| Deleted folders | folders in the Trash, and who deleted them | right-click one to restore it |
| Tickets | the download links people have made to share documents, with how often each was used | right-click one to disable it, set a password on it, or open its document |
| API Calls | the calls to LogicalDOC's web services recorded before they went. Nothing is recorded now, and the calls recorded before stay in the report, as nothing ages them out any more. A server installed since they went has no such record, and the report lists nothing: see [WebDAV, CMIS and Web Services](../webdav-cmis-and-web-services/) | print it |

A restored document or folder has to go back into a matter's folder, as it does from the Trash.

## Unlocking Someone Else's Document

To release a check-out, use **Release…** on the Admin app's [Checked Out](../../monitoring/checked-out/), which asks
first and says what's lost. A document only locked, without a check-out, is unlocked here.

An admin can unlock any document in Locked documents. Anyone else who has the report sees everyone's, but can unlock
only the ones they hold.

Unlocking a checked-out document ends the check-out, and whatever its holder hasn't checked in stays with them. If
they have it open in LibreOffice, their copy is kept, and they can file it as a new document: see
[Your Check-Out Ended](../../../user/office/when-things-go-wrong/#your-check-out-ended) in the User Guide.

## Giving a Report to Others

Each report opens from a menu, and each menu can be given to a group:

1. Go to **Administration → Access Control → Security**, and open the **Menus** tab.
2. Open **Administration**, then **Reports**, in the tree, and select the report.
3. Choose the group in **Add Group**, and click **Apply Rights**.
4. Do the same for **Administration** itself and for **Reports**.

Each menu is checked on its own, so the group needs all three. The Classic Interface is for members of `admin` only,
so a report given to another group reaches only those of its members who are administrators too. **Permanently Delete** on Deleted documents also
needs **Destroy documents**, which is under Deleted documents in the tree.

Without a deleted-items report, people see only what they deleted themselves, in their own Trash.
