---
title: Properties
weight: 6
aliases: [/admin/system/property-templates/]
---

**Properties**, under **Settings** in the Admin app's left pane, at `/admin/settings/properties`, holds the lists the
properties of every document and folder choose from, and the properties your firm adds. It has four tabs: **Class and
Subclass**, **Custom Properties**, **Built In** and **List Columns**. The [User Guide's Properties](../../../user/working-with-matters/properties/)
describes the properties as people see them.

Unlike the other Settings pages, Properties has no **Save**: each change is made at once, through its own dialog or
move, and the page shows the lists as they are afterwards. Each is one row in the Audit Trail, among its
**Administration** rows, such as "Renamed a Subclass" with the old and new names and how many documents, folders,
search folders and items in the Trash followed, or "Added a custom property". See [Audit Trail](../../monitoring/audit-trail/).

Properties is the one place to change the Class and Subclass lists and the firm's properties. LogicalDOC keeps them
as a *template* and an *attribute set*, both called **Healdan profile** (a LogicalDOC template has nothing to do with a
matter's [workspace template](../../workspace-templates/)).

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
- **Rename Class…** (above the Subclasses) and **Rename**, the icon on a Subclass's row, give the word a new name. The dialog says how
  many documents hold it. Everything that holds the old word follows, in one go: documents, folders (workspace
  templates' folders included), search folders' rules, items in the Trash and removed items, and, for the Default
  Class, the **Default Class** on [Firm](../firm/). Earlier versions of a document keep the word they were filed
  under. The change itself, in the database, takes about 3 seconds for every 200,000 documents and folders that hold
  the word. Then every document that holds it and isn't in the Trash is indexed again, so a search finds it by the new
  word, and the Indexer reads each one's file again from its storage to do it: for a Class many thousands of
  documents hold, that's hours of the Indexer's work. **Waiting** on the [Search Index](../../system/search-and-indexing/#waiting)
  page counts the documents still to go.
- **Remove** (the **×** on a row) shows only beside a word nothing holds: no document, folder or search folder, those in the Trash and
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

The properties your firm adds, with their **Kind**, the Classes each **Applies To**, a List's **Choices** and how many
documents hold a value (**Documents With a Value**). The tab's name counts them.

- **Add Property** asks for the **Name** people see, at most 235 characters and unlike every other property's, the
  built-in ones' included, and a **Kind**: **Text**, **Number**, **Date**, **Yes or No**, **List** or **Person**. A List
  needs at least one choice: **Add Choice** adds a field for each (**Choice 1**, **Choice 2** and so on), each unlike
  the others. **Applies To** says which documents and folders have it: see [Applies To](#applies-to), below.
- **The kind can't change** once the property exists. To change it, add another property.
- **A custom property is always optional,** as filing an email, a save from the Healdan Helper, a dropped file and
  **Copy To…** show no form. It passes down like Class: set it on a folder, in the Workspace Editor, and the folders
  and documents inside that have no value of their own take the folder's. People set it in the User app's
  **Edit Properties** form, the helper's form and the Office add-ins, after the built-in properties, in the order of
  this list.
- **Healdan's own name for it** is made once from the name people see, in small letters and digits only, accents
  dropped, such as `hearingdate` for "Hearing Date". **Edit** shows it. It never changes, and it's never given to
  another property, even once this one is removed.
- **Edit** (the pencil on its row) changes the name people see, where the property applies and a List's choices: renaming a choice changes it
  on every document and folder that holds it, as a rename of a Class does; a choice can be added, moved up or down, and
  removed while nothing holds it (one that a document or folder holds says **In use**). A search folder's rule holds
  choices too: see [Search Folders' Rules](#search-folders-rules).
- **Remove Property…**, in **Edit**, shows only while no document or folder holds a value of it, those in the Trash
  included. A [hidden value](#hidden-values) counts too. Its choices go with it. When only a search folder's rule names
  the property, the button shows, but Healdan refuses the removal.
- The order changes as the Classes' does, by a drag or by **Move Up** and **Move Down**.
- **A custom property's change and a [Firm](../firm/) save of a new word for a matter take turns,** as both change the
  Healdan profile: the later waits for the earlier to finish.

The User app's search box finds documents by the values of Text, List and Number properties, but not of the
[few old properties](#list-columns) that can't be columns: see the User Guide's
[Values](../../../user/finding-documents/searching/#values).

A custom property can be a column in every list of documents: see [Columns in Every List](#columns-in-every-list). It's a
filter in a folder and in search results too: see [Filters in a Folder](#filters-in-a-folder) and
[Filters in a Search](#filters-in-a-search). A search folder's rule can choose documents by it: see
[Search Folders' Rules](#search-folders-rules).

### Columns in Every List

Each person picks the columns they want in a list's **Columns** panel, which offers the custom properties under
**Properties**, in the order of this tab's list. There's nothing to turn on.

- **A folder** offers those that apply to its Class. You can give a Class's folders columns to start with: see
  [List Columns](#list-columns), below.
- **Lists that mix Classes** offer them all, whatever Classes they apply to: search results, **Recent Documents**,
  **Recent Emails**, **Checked Out to Me**, search folders and the page a doc # opens. A property for **Only These
  Classes** has the Classes' names beside it there. No property shows in these lists until a person picks it, and you
  can't set their columns.
- **A document of a Class the property doesn't apply to** has a blank cell, and its [hidden value](#hidden-values), if it
  has one, neither shows nor sorts. Sorted by the column, documents with no value come last either way.
- **Not offered anywhere:** a property that applies to [**No Class**](#applies-to), and the
  [few old properties](#list-columns) that can't be columns, such as those LogicalDOC's editor marked hidden.

### Filters in a Folder

Every custom property that applies to a folder's Class is in the folder's **Filters** panel, under **Properties**, in the
order of this tab's list. There's nothing to turn on, and it needn't be a column. The User Guide's
[Filtering by Your Firm's Properties](../../../user/finding-documents/searching/#filtering-by-your-firms-properties) has
how people use them.

- **The kind decides how it filters.** A List, a Person and a Yes or No have a tick list with counts, a Text a box to
  type part of the value in, and a Number and a Date a range. The kind can't change later, so if people should pick a
  supplier from ticks, make Supplier a **List**, not a **Text**.
- **A [hidden value](#hidden-values) never matches and is never counted.** A document whose Class doesn't have the
  property counts as having no value, under **None**.
- **When a property stops applying to a Class,** or is removed, its filter leaves that Class's folders. A bookmark that
  still names it opens the list without it.
- **At most ten properties** filter a list at once, however many the Class has.
- **The [few old properties](#list-columns) that can't be columns can't be filters:** those whose own name in Healdan,
  which **Edit…** shows, has anything but small letters and digits, and those LogicalDOC's editor marked hidden.

### Filters in a Search

Search results mix Classes, so the **Filters** panel of a search offers the custom properties that apply to **Every
Class**, and a Class's own properties once the person ticks that Class under **Class**. While no Class is ticked, and some
property applies to **Only These Classes**, the panel says "Tick a Class to filter by its properties." They filter as in
a folder, with the same limit of ten, and a hidden value never matches there either.

- **To offer a property in every search,** set its **Applies To** to **Every Class**. One that only invoices use is better
  kept to them, so that it doesn't fill the panel of every search.
- **A document with no Class stored** counts as one of the Default Class in the **Class** filter and its counts, in a
  folder and in a search. So ticking the Default Class finds it, with the values of that Class's properties it holds.

### Search Folders' Rules

An administrator can have a [search folder's rule](../../top-level-folders/#conditions-on-properties) choose documents
by custom properties, such as the invoices with no Paid Date. A rule names the properties that apply to **Every Class**,
and those of its own Class, but not the [few old properties](#list-columns) that can't be columns or filters. So that no
search folder ever shows more than its rule says, Healdan refuses a change that would take away what a rule names:

- **Removing the property.** **Remove Property…** can still show, as it goes only by the values documents and folders
  hold. Healdan then refuses, and says which search folders name the property.
- **Taking the property off the rule's Class,** by unticking the Class in [**Applies To**](#applies-to), or by changing
  **Every Class** to **Only These Classes** without it. A rule with no Class needs its properties to stay on **Every
  Class**.
- **Removing a List's choice** a condition ticks. The choice can show its Remove button, and **Save** is then refused.

The refusal names up to five of the search folders, each with its matter or workspace template, as in "Search folders
whose rules name it: Unpaid (1001.1 – Charter Dispute)." Change their rules in
[the Workspace Editor](../../top-level-folders/#a-search-folders-rule), then make your change again.

- **Remove the conditions from a search folder's rule before you delete the search folder,** above all in a workspace
  template. One in the Trash still counts, and so does one among the removed items, until Healdan destroys it, and its
  rule can't be changed there.
- **When the refusal says "in the Trash"** beside a search folder, restore it and change its rule. One deleted from a
  template can't go back into its template; only a whole deleted template comes back, from [Deleted
  Templates](../../workspace-templates/#deleted-templates). Remove such a search folder from the Trash and wait until
  Healdan destroys it: until then it blocks these changes (see [The Trash and Removed
  Items](../../the-trash-and-removed-items/)).
- **A renamed choice is renamed in the rules too,** as a renamed Class or Subclass is, and a new name for the property
  changes no rule. The search folders list the same documents as before.

### Applies To

A property can be for every document and folder, or only for those of some Classes, such as an Invoice No on invoices
alone. **Applies To**, in **Add Property** and **Edit…**, offers **Every Class**, which a new property starts with, and
**Only These Classes**, with a tick box for each Class. At least one must be ticked. The tab's **Applies To** column
shows **Every Class** or the Classes' names.

- **A document or folder has only the properties of its Class.** Its details, **Edit Properties**, the form that comes
  before filing, the Healdan Helper's Save and Properties windows and a folder's
  [values](../../top-level-folders/#the-values-a-folder-sets) leave the others out. While someone changes the Class in a
  form, the fields follow it. Healdan refuses a new value typed or sent for a property the Class doesn't have.
- **The Class is the document's or folder's own,** or the one it inherits, or else the Default Class. A document's own
  Class decides, not its folder's: a document of another Class in an Invoices folder has no Invoice No.
- **A value still passes down through a folder that doesn't have the property,** and shows on what's below it that
  does. So an Invoice No set on a matter's folder reaches an invoice inside a Correspondence folder.
- **Renaming a Class** keeps it ticked, under its new name. **Removing a Class** takes it off every property. A property
  whose last Class was removed applies to **No Class**, which the column marks with a coloured dot: nobody sees it
  until you tick a Class, or **Every Class**, in **Edit…**.
- **A Class a search folder's rule needs can't be unticked:** see [Search Folders' Rules](#search-folders-rules).
- **The built-in properties** apply to every Class, and that can't be changed. The email fields among them show on emails
  only: see [Built In](#built-in).

### Hidden Values

A value isn't lost when its property stops applying. When a document's Class changes, when a move gives it another
Class, or when you untick a Class, Healdan keeps the value and hides it from everyone. It shows again once the property
applies again: the Class changed back, the document moved back, or the Class ticked again. A copy carries its hidden
values with it.

- **Before you save,** **Edit…** says how many documents and folders of the Classes you unticked have a value, and
  that the values stay, hidden.
- **A hidden value still counts as a value,** so neither the property nor a List's choice can be removed while anything
  holds one. **Edit…** says how many documents and folders hold a hidden value, and under a List's choice, how many
  hold that choice hidden.
- **Clear Hidden Values…**, under that line, removes them, or for a choice only the hidden values that are that choice.
  It asks first, with how many values it removes, and it can't be undone. Save a change to **Applies To** before you
  press it. Healdan records it in the Audit Trail as "Cleared a property's hidden values".

Clear Hidden Values takes no value anyone can still see:

- **Only a value of its own is cleared** from a document or folder, not one that comes from a folder above. Clear that
  folder's, and what's below follows at once.
- **A folder keeps a hidden value that still shows on something below it,** a document or folder in the Trash
  included. Change the value where it shows, or tick the folder's Class again to change it on the folder.
- **Items in the Trash** are cleared too. Shortcuts and earlier versions keep theirs.

A clear makes filing wait, as a rename of a word does. Where many cleared items lie in folders that still have a value
of their own, it can take a while: do a large one out of hours.

When nothing can be cleared, there's no button, and the dialog says "They can't be cleared: each still gets its value
from a folder above it, passes it to something that shows it, or is in the Trash." For a single value, it says the same
of that one.

**One hidden value can't be cleared at all:** that of an item in the Trash which took it from its folder, when the
folder's own value has since been emptied by hand. It keeps the property from being removed until the item is restored,
or destroyed from the Trash (see [The Trash and Removed Items](../../the-trash-and-removed-items/)).

## Built In

The properties Healdan needs, which can't be changed here: Client, Matter, Author, Typist, Class, Subclass, Comments,
Legacy doc # and the email fields (From, To, CC, Subject, Sent, Received and Message-ID). The tab says where each one's
value comes from, and marks those that only emails have with **Emails Only**. The Matter property's label is the word for a matter on [Firm](../firm/), and the Class and Subclass
lists are the first tab's.

- **Only emails have the email fields:** `.eml` and `.msg` files, whatever their Class. Healdan never shows one on any
  other document. If one holds a value there, Healdan keeps it out of sight.
- **The email fields** are filled from an `.eml` or `.msg` file when it's filed. Saving a new version reads only the
  Message-ID again; the others keep their values. See the User Guide's
  [Emails](../../../user/working-with-matters/emails/).
- **Healdan finds an email's copies through a table of its own,** which holds each document's Message-ID from when
  it's created, so editing the property afterwards doesn't change which messages count as copies. A new `.eml` or
  `.msg` whose file gives no Message-ID, such as a copy stored without its file, goes into that table with the
  Message-ID property it was created with, if it has one. Any other document never goes into it, whatever its
  property says.
- **Emails filed before Message-ID was added** get it in the background after the upgrade, starting a minute after
  Healdan starts. An email Healdan can't read stays without it. Their Message-ID reaches the search index once
  they've been indexed again: see [Search and Indexing](../../system/search-and-indexing/#indexing-again).
- **Healdan puts the profile on every document and folder in a matter** each time one is saved, so one given another
  LogicalDOC template there gets the Healdan profile back at its next save. Healdan refuses deleting the profile's
  attribute set, or taking Class or Subclass out of it, to everyone, administrators included.

## List Columns

The columns a folder's list starts with can depend on its Class: a folder of emails can start with **From**, **To** and
**Sent**, and a folder of ordinary documents without them. The **List Columns** tab, the last of the four, sets this for
each Class.

The Classes are on the left, in the order of the Class and Subclass tab, each marked **Standard** or with its number of
columns, such as "5 columns". Click a Class to edit it on the right, where there are two lists side by side: **Shown, in
This Order** has its columns, with **Title** always first, and **Available** the rest a folder list offers.

- **To show a column**, click it under **Available**. It goes to the end of the shown ones.
- **To hide one**, click the × at the end of its row. Title has a lock instead, as it's always shown.
- **To change the order**, drag a shown column by its row. Or click its name: its row is marked and gets **Move Up** and
  **Move Down** arrows. With the keyboard, press Alt (Option on a Mac) with the Up or Down key while the focus is on the
  column.

After Healdan's own columns, under **Properties of** and the Class's name, **Available** has the
[custom properties](#custom-properties) that apply to the Class. **Preview**, below the lists, shows the headings as a
folder will have them, over one made-up document: an email while **From**, **To** or **Sent** is shown. Each change is
made at once, with no **Save**.

- **Standard** is the usual columns: **Title**, **Doc #**, **Version**, **Author** and **Edit Date**. A Class on
  **Standard** has them under **Shown, in This Order**, and the first change you make gives the Class a layout of its own. **Use Standard**
  takes the layout away again. Nothing changes for a Class until you set one.
- **A folder starts with its Class's columns.** Its Class is the one it sets or inherits. A folder inside a matter that
  sets none counts as the Default Class, as what is filed there does. A Store, which nothing is filed into, shows the
  standard columns.
- **Each person can still change their own.** A person's changes to the columns of a Class's folders apply to every
  folder of that Class and stay in their browser, as the rest of their column choices do. **Reset to Default** in the
  Columns panel puts back the firm's layout for that Class. Until a person changes something, they see the layout as
  it is now, so a change here reaches them the next time they open a folder.
- **A layout sets aside each person's own folder columns.** Once a Class has a layout, its folders no longer use the
  columns and widths each person chose for folder lists in general: they start from the firm's layout, and each
  person's changes for that Class are kept apart from then on. **Use Standard** brings their earlier columns and widths
  back to that Class's folders. So a layout on the Default Class, which most folders count as, changes most folder
  lists for everyone.
- **Folders only.** The layouts apply to a folder's own list. Search results, **Recent Documents**, **Recent Emails** and
  **Checked Out to Me** mix Classes, and each keeps a layout of its own. A search folder uses the one a person has for
  folders whose Class is on **Standard**, and a list beside the docked reading pane keeps the narrow layout every such
  list shares.
- **The Class decides, not what the folder holds.** A folder of a Class with email columns shows them for a document
  of another Class too, with those cells empty.
- **A property's column holds each document's own value.** It's empty for a folder, for a document with no value, and
  for one of a Class the property doesn't apply to, whose [hidden value](#hidden-values) no list shows.
- **People can add these columns themselves.** The Columns panel in a folder of the Class offers its properties whether
  or not you give the Class a layout, and lists that mix Classes offer
  [every property](#columns-in-every-list).
- **A column goes when its property does.** Untick the Class in the property's **Applies To**, or remove the property,
  and its column leaves the lists of the Class's folders, for everyone. Tick the Class again and the column comes back
  to the layout where it was, unless you changed the layout in between: a change saves the columns as they're shown,
  without it. A removed property's column doesn't come back. Lists that mix Classes go on offering a property
  you unticked from one Class while it still applies to another.
- **A rename keeps the layout and removing a Class removes it.** Renaming a Class moves its layout to the new name. A
  person's own changes for the old name stay in their browser under it, so they start from the firm's layout again.
- **Widths aren't set here.** Each person sizes their own columns, and the usual columns themselves stay as they are.
- **A few old properties can't be columns:** those whose own name in Healdan, which **Edit…** shows, has a capital, an
  underscore or anything else but small letters and digits, as LogicalDOC's old editor could make, and those that editor
  marked hidden, which no form or list shows.
