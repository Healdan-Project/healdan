---
title: Properties
weight: 5
aliases: [/admin/system/property-templates/]
---

**Properties**, under **Settings** in the Admin app's left pane, at `/admin/settings/properties`, holds the lists the
properties of every document and folder choose from, and the properties your firm adds. It has three tabs: **Class and
Subclass**, **Custom Properties** and **Built In**. The [User Guide's Properties](../../../user/working-with-matters/properties/)
describes the properties as people see them.

Unlike the other Settings pages, Properties has no **Save**: each change is made at once, through its own dialog or
move, and the page shows the lists as they are afterwards. Each is one row in the Audit Trail, among its
**Administration** rows, such as "Renamed a Subclass" with the old and new names and how many documents, folders,
search folders and items in the Trash followed, or "Added a custom property". See [Audit Trail](../../monitoring/audit-trail/).

{{< callout type="warning" >}}
Properties is the one place to change the Class and Subclass lists and the firm's properties. LogicalDOC keeps them
as a *template* and an *attribute set*, both called **Healdan profile** (a LogicalDOC template has nothing to do with a
matter's [workspace template](../../workspace-templates/)), and the Classic Interface's **Administration → Document
metadata → Templates** edits the same ones without Healdan's rules. A save there can undo a change made here, as it
holds its own copy of the template, and a rename there leaves documents holding the old word. Don't use it for the
Healdan profile.
{{< /callout >}}

## Class and Subclass

The **Classes** list is on the left: each Class with how many Subclasses it has and how many documents hold it, not
counting those in the Trash. The Default Class, the one a document gets when its folder sets none, is marked
**Default**. Click a Class's name to show its Subclasses on the right, under **Subclasses of** and the Class's name,
with how many documents hold each.

- **Add Class** and **Add Subclass** ask for a **Name**, at most 235 characters, which goes at the end of its list.
  Names are compared without regard to case or to spaces at either end, and a Class's name must be unlike every other
  Class's. **A Subclass's name must be unlike every Subclass's, whatever its Class:** two Classes can't each have a
  Subclass called "General", as LogicalDOC keeps every Class's Subclasses in one list.
- **The order** is the order people see the choices in. Drag a row onto another to put it there, or use its
  **Move Up** and **Move Down** buttons, which the keyboard reaches; the page says where it went, such as
  "Letter is now 2 of 5.".
- **Rename Class…** (above the Subclasses) and a Subclass's **Rename…** give the word a new name. The dialog says how
  many documents hold it. Everything that holds the old word follows, in one go: documents, folders (workspace
  templates' folders included), search folders' rules, items in the Trash and removed items, and, for the Default
  Class, the **Default Class** on [Firm](../firm/). Earlier versions of a document keep the word they were filed
  under. The change itself, in the database, takes about 3 seconds for every 200,000 documents and folders that hold
  the word. Then every document that holds it and isn't in the Trash is indexed again, so a search finds it by the new
  word, and the Indexer reads each one's file again from its storage to do it: for a Class many thousands of
  documents hold, that's hours of the Indexer's work. **Waiting** on the [Search Index](../../system/search-and-indexing/#waiting)
  page counts the documents still to go.
- **Remove** shows only beside a word nothing holds: no document, folder or search folder, those in the Trash and
  removed items included, which the list's count leaves out. Removing a Class removes its Subclasses with it. If
  something came to hold the word since the page was read, nothing is removed, and the question says what holds it,
  such as "Something holds Letter now, so it wasn't removed: 1 folder and 2 items in the Trash.". A word an item in
  the Trash holds can be removed once the item is restored and changed, or destroyed (see
  [The Trash and Removed Items](../../the-trash-and-removed-items/)).
- **The Default Class can't be removed.** It's chosen on [Firm](../firm/), which the page links to when the Default
  Class is the one chosen.

### Filing While a List Changes

Healdan keeps every document, folder and search folder holding a word its lists offer.

- **A word no list offers is refused** where a filing, a save, a folder's properties or a search folder's rule would
  bring it, such as from a form read before the word was removed, and nothing is saved. A word that documents or
  folders already hold keeps working where nothing new brings it: a workspace template copied into a new matter
  carries its folders' words, and a restored document keeps its own.
- **A form read before a rename** sends the old word, and Healdan files the new one, until Healdan restarts: it
  remembers a rename only while it runs, so after a restart such a form is refused on the word's field, and the person
  chooses again.
- **A change waits for filings already on their way,** up to 3 seconds. If people go on filing throughout, nothing
  changes, and the page says "People are filing just now, so nothing was changed. Try again in a moment.", or, when
  it's another administrator's change that's on its way, "Another change of the properties is being made just now, so
  nothing was changed. Try again in a moment.". Try it
  again. On a firm that files all the time the page can say it again and again: keep trying, or make the change out
  of hours.
- **A filing that comes while a list is changing waits** until the change is done, up to 30 seconds, and then files
  under the list as it is now. Past 30 seconds it's refused, with a sentence asking the person to try again in a
  moment, and nothing is filed. At about 3 seconds for every 200,000 holders, only a rename of a word some two million
  documents and folders hold takes that long.

## Custom Properties

The properties your firm adds, with their **Kind**, a List's **Choices** and how many documents hold a value
(**Documents With a Value**). The tab's name counts them.

- **Add Property** asks for the **Name** people see, at most 235 characters and unlike every other property's, the
  built-in ones' included, and a **Kind**: **Text**, **Number**, **Date**, **Yes or No**, **List** or **Person**. A List
  needs at least one choice: **Add Choice** adds a field for each (**Choice 1**, **Choice 2** and so on), each unlike
  the others.
- **The kind can't change** once the property exists. To change it, add another property.
- **A custom property is always optional,** as filing an email, a save from the Healdan Helper, a dropped file and
  **Copy To…** show no form. It passes down like Class: set it on a folder, in the Workspace Editor, and the folders
  and documents inside that have no value of their own take the folder's. People set it in the User app's
  **Edit Properties** form, the helper's form and the Office add-ins, after the built-in properties, in the order of
  this list.
- **Healdan's own name for it** is made once from the name people see, in small letters and digits only, accents
  dropped, such as `hearingdate` for "Hearing Date". **Edit…** shows it. It never changes, and it's never given to
  another property, even once this one is removed.
- **Edit…** changes the name people see and a List's choices: renaming a choice changes it on every document and
  folder that holds it, as a rename of a Class does; a choice can be added, moved up or down, and removed while nothing
  holds it (one that something holds says **In use**).
- **Remove Property…**, in **Edit…**, shows only while no document or folder holds a value of it, those in the Trash
  included. Its choices go with it.
- The order changes as the Classes' does, by a drag or by **Move Up** and **Move Down**.
- **A custom property's change and a [Firm](../firm/) save of a new word for a matter take turns,** as both change the
  Healdan profile: the later waits for the earlier to finish. The Classic Interface's **Healdan Settings** save of the
  word for a matter doesn't take turns, so it can meet either midway, and whichever finds the other at work waits up to
  3 seconds. A property's change then changes nothing and says "Settings are being saved just now, so the property
  wasn't changed. Try again in a moment.". A settings save says "The properties are being changed just now, so the
  settings weren't saved. Try again in a moment.": from **Firm** nothing is saved, but the Classic Interface's save has
  kept its new words for a matter, and only the Matter property's label keeps the old one. Save it again once the
  change is done, and the label follows.

A custom property isn't among the search's filters or the document lists' columns, and search folders' rules choose
only by Class and Subclass.

## Built In

The properties Healdan needs, which can't be changed here: Client, Matter, Author, Typist, Class, Subclass, Comments,
Legacy doc # and the email fields (From, To, CC, Subject, Sent, Received and Message-ID). The tab says where each one's
value comes from. The Matter property's label is the word for a matter on [Firm](../firm/), and the Class and Subclass
lists are the first tab's.

- **The email fields** are filled from an `.eml` or `.msg` file when it's filed. Saving a new version reads only the
  Message-ID again; the others keep their values. See the User Guide's
  [Emails](../../../user/working-with-matters/emails/).
- **Healdan finds an email's copies through a table of its own,** which holds each document's Message-ID from when
  it's created, so editing the property afterwards doesn't change which messages count as copies. A new `.eml` or
  `.msg` whose file gives no Message-ID, such as a copy stored without its file, goes into that table with the
  Message-ID property it was created with, if it has one. Any other document never goes into it, whatever its
  property says.
- **Emails filed before Message-ID was added** get it in the background after the upgrade, starting a minute after
  Healdan starts. An email Healdan can't read stays without it. Their Message-ID can be searched for once they've been
  indexed again: see [Search and Indexing](../../system/search-and-indexing/#indexing-again).
- **Healdan puts the profile on every document and folder in a matter** each time one is saved, so one given another
  LogicalDOC template there gets the Healdan profile back at its next save. Healdan refuses deleting the profile's
  attribute set, or taking Class or Subclass out of it, to everyone, administrators included.

## Which Classic Screens It Replaces

| In the Classic Interface | Now |
|---|---|
| **Document metadata → Templates**: the **Healdan profile** template's attributes | **Custom Properties** and **Built In** |
| **Document metadata → Templates**, **Attribute sets** tab: the **docclass** and **docsubclass** options | **Class and Subclass** |
