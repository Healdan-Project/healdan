---
title: Folder and Document Permissions
weight: 5
---

A matter's folders decide who can use them, and a document normally follows its folder: whoever can use the folder
can use the documents in it, at the same level. A document can also have **exceptions** of its own, for one group or
person. In the app you can see who can use a matter's folder or document, and change it if you have Full Access to
it.

## Levels

Each group or person on a list has one of three levels, or **Custom**:

| Level | On a folder | On a document |
|---|---|---|
| **Read Only** | Read, Preview, Download, Print and Email | the same |
| **Read/Write** | Read Only's, and Write, Add, Rename, Move and Delete | the same without Add |
| **Full Access** | every permission, Security among them | every permission a document has |
| **Custom** | any other set | any other set |

A document has no Add, Import, Export or Store permission, as those are about what goes into a folder, so its levels
leave them out. A row with Read Only's five permissions and one more shows as **Custom**, with how many it holds, as
in **Custom (6 permissions)**. In the app a row can be set to one of the three levels, kept as it is or removed, but
not given permissions one by one: an administrator does that, for a folder in the Admin app's Workspace Editor, and
for a document on its **Security** tab in the Classic Interface.

## Who Can Change Permissions

Anyone who can see a folder or a document can see who can use it. Changing who can use it needs the Security
permission on it, which **Full Access** includes; a matter's owner has Full Access to its own folder. Administrators
can always change it.

You can't take away your own right to change a list: a change that would leave you without Security on the folder or
document, through yourself or a group you're in, is refused with "This would take away your own right to change these
permissions." Keep Full Access for yourself, or for a group you're in.

The app changes the permissions of a matter's folders and the documents in them. A Store's and a workspace
template's are set by an administrator in the Admin app.

## A Document's Access

Select a document and open its **Access** tab, after **Properties** and **Versions**. It shows two lists:

- **From the Folder** and the folder's name: who can use the folder the document is in, and at what level.
- **Exceptions for This Document**: the document's own rows, or **None**.

**Change…**, shown only if you have Security on the document, opens **Who Can Use** and the document's name. So does
**Permissions…** in **More** when one document is selected, and in a document's right-click menu. Without Security
you see the same dialog with no controls.

### Exceptions

In the dialog, the folder's list is shown as it is, and **Exceptions for This Document** can be changed. As the dialog
says: "An exception changes one group's or person's access to this document. It can't keep out anyone the folder lets
in: to do that, move the document to a folder they can't use."

- **An exception raises or lowers a group or a person on this document,** and with a group, everyone in it (see
  [An Exception Reaches Everyone in Its Group](#an-exception-reaches-everyone-in-its-group)). For example, a group the
  folder gives Read/Write can be lowered to Read Only for this document, or a person given Full Access to it alone.
- **It can let in someone the folder doesn't.** They can reach the document by its doc # or a link, and open it as
  their exception allows, but not by browsing, as they can't open its folder, or by a search for its words.
- **It can't keep anyone out.** Every exception lets its group or person read the document, as each of the three
  levels includes Read. To keep someone out of a document, move it to a folder they can't use, such as a restricted
  folder inside the matter.

**Add Person or Group** finds a group by its name, or a person by their name or username, and adds them at Read Only;
a row's menu changes its level, and the Remove button (an ×) beside it takes it off. **Save** saves the exceptions,
exactly as listed: with none left, everyone gets what the folder gives them. The document's history shows the change.

#### An Exception Reaches Everyone in Its Group

Once any group you're in, or you yourself, has an exception on a document, the folder's list no longer counts for you
on that document: what you can do there is what all your exceptions on it give you together, and nothing from the
folder. So an exception for a group changes the access of everyone in it, including people who get more on the
folder through another group, and the matter's owner.

For example, the folder Drafts gives Lease Team Full Access and Everyone Read/Write. Chris is in both groups. An
exception that sets Everyone to Read Only on one document leaves Chris at Read Only on it, not Full Access: Everyone
now has an exception there, and Lease Team has none, so the folder's Full Access no longer counts for Chris. The same
happens to everyone in Everyone, the matter's owner included. Having lost Full Access on the document, they can't
change its exceptions back; only an administrator, or someone who still has Full Access to it, can. Healdan stops you
taking away your own right to change it ("This would take away your own right to change these permissions."), but
not anyone else's.

So when you give a wide group such as Everyone an exception:

- **Give the groups that should keep more an exception of their own too,** such as Lease Team at Full Access, so
  their members keep what the folder gave them.
- **Or use a folder instead.** Move the document to a folder whose list gives each group what it should have there:
  a folder's list doesn't take anyone's access from another group away.

## A Folder's Permissions

Choose **Permissions…** in a folder's menu: right-click it in a list, or use the ⋯ beside it in My Matters or beside
the open folder's name. A matter's menu has it too, for the matter's own folder, wherever the matter is listed: My
Matters, Recent Matters and search results. The dialog, **Who Can Use** and the folder's name, shows who can use the folder, groups and
people each by name with their level. The matter's owner is marked **Owner**.

A folder either follows the permissions of the folder it's in, or has its own:

- **A folder that follows** says so, as in "This folder follows the permissions of Drafts.", and shows that folder's
  list. **Set Own Permissions** gives it a list of its own, starting as a copy of that one, to change.
- **A folder with its own list** says "This folder has its own permissions.", and has **Add Person or Group**, a menu
  of levels on each row and a Remove button beside each, and **Follow** and the name of the folder it's in, which
  gives its own list up for that folder's. Until you save, the dialog says so, as in "Once saved, this folder follows
  the permissions of Drafts."

**Save** saves the list. Anything Healdan refuses is shown in the dialog in the rule's own words, and your changes
stay, to put right.

### Folders Narrow, Never Widen

As the dialog says, "A folder inside can narrow this list, never widen it." A folder inside a matter can't give
anyone more than the folder it's in does, so a Secured Documents folder can keep people out of part of a matter, but
no folder can let in someone the matter doesn't:

- **A level the folder above doesn't allow is greyed out** in a row's menu, with the reason, as in
  **Full Access (More than Drafts allows)**. A level is greyed out when it holds any permission the folder above
  doesn't give that same group or person on its own row. So where the folder above gives a group a **Custom** set,
  for example one without Print or Email, none of the three levels can be chosen for that group below it: its row
  can be kept as it is or removed, and once removed it can't be added back in the app but by **Follow** (see
  [Known Limitations](../../../install/known-limitations/#the-user-app)).
- **Someone the folder above doesn't list can't be added.** **Add Person or Group** greys them out with
  "Not on Drafts. Add them there first.", and someone it gives less than Read Only with "More than Drafts allows".
- **Narrowing a folder narrows the folders inside it** that have lists of their own, so they never give more than it.

### A Matter's Own Folder

A matter's own folder, its top folder, decides who can see the matter at all, and always has its own list:

- **The owner's row stays,** with Full Access.
- **Everyone on it must be able to see the matter's Store.** A Store lets in groups, so a person added by name needs
  to be in a group that can see it. Adding someone who can't is refused, and the reason names them, as in "Group
  Partners can read this matter but not its Store.", and says what to do: ask an administrator to let them see the
  Store, as only an administrator changes who can see a Store, or take them off this list.

## Who Can't Be Given More

The `guest` group, and people whose accounts are read-only, can't be given more than Read Only, on a folder or a
document. A person whose account is disabled can't be given more than they have; their row can stay as it is, or be
lowered.

See also the Admin Guide's [Permissions](../../../admin/permissions/), and
[Stores and Matter Workspaces](../stores-and-matter-workspaces/#permissions).
