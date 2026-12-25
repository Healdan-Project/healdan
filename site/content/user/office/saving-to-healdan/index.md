---
title: Saving to Healdan
weight: 2
---

A new document goes into Healdan the first time you save it, through the **Save to Healdan** window. It works the
same in Writer, Calc, Impress and Draw. Word, Excel and PowerPoint open the same window from their Healdan tab: see
[From Word, Excel and PowerPoint](#from-word-excel-and-powerpoint).

## Opening the Window

On a document that isn't in Healdan yet, any of these opens Save to Healdan:

- **Save** (**⌘S**), or **File › Save As**;
- **Healdan › Save to Healdan…**, or **Save to Healdan** on the Healdan toolbar;
- **Save** when LibreOffice asks whether to save your changes as you close the document.

![The Save to Healdan window: a blue bar with the search box and its Matters choice on top, Recent, Recent Matters and My Matters on the left, matter 1002.1 – Commercial Lease in the middle under its client Brightwell Bakeries Ltd, with the Drafts folder selected, and the new document's properties on the right: Name Rent Deposit Deed, Client and Matter, Author and Typist Priya Nair, Class Docs, Subclass, Comments and Legacy doc #. At the foot are Save to Local Computer…, the line Saves into Drafts, Cancel and Save](save-to-healdan.png)

This page describes the Mac's window, a page of Healdan. On Ubuntu, the helper still shows a window of its own, and
so does a Mac when the page can't be reached. It works the same way, apart from these:

- **Its places** are **Recent Folders**, **Recent Matters**, **My Matters**, **Clients** and **Favorites**.
  **Clients** lists nothing by itself: it sets the search to Clients, so you can type a client's number or name.
- **My Matters** has no **+**: add a matter to it in the web page.
- **`#1234`** and Enter in its search goes to the folder of document 1234, with the document selected.
- **Client / Matter** is one field, marked "from the matter", with the client's name under the matter. A chip such
  as "from Drafts" beside a property says where its value comes from.

## Choosing a Folder

The window is a page of Healdan, as in your browser, and starts on **Folders** under **Recent**. Choose where the
document goes from the left:

| Place | What it lists |
|---|---|
| Recent › Folders | the folders you've filed in or worked in lately |
| Recent › Clients | the clients you've worked for lately |
| Recent Matters | the matters you've worked in lately |
| My Matters | your own list of matters, as in the web page; open one to see its folders |
| My Favorites | your favourite folders: see [Favourites](#favourites) |

- **Double-click a client** to list its matters, under its name.
- **Double-click a matter or a folder** to go into it. The trail above the list's heading shows where you are, from
  the client down: `Brightwell Bakeries Ltd › 1002.1 – Commercial Lease`. Click the matter or a folder in it to go back there. The
  arrows at the top go back, forward and up.
- **Click a folder in the list** to file into it, or leave nothing selected to file into the folder shown.
- **+** beside **My Matters** adds the matter you're saving into, or else the matter you're in, to your My Matters,
  when it isn't there yet, so the next document for it is a click away. It's the web page's **+**, and the document isn't saved until you press
  **Save**.
- **Save turns on** once you've chosen a folder that can hold documents, inside a matter, and every required
  property has a value. A Store, a matter's top folder and a search folder can't hold documents, as in the web page.

### Searching

The picker beside the search box chooses what to search for: **Folders**, **Documents**, **Matters** or **Clients**.
It starts on **Matters**, as the matter is usually what you look for first.
Inside a matter, Folders and Documents search only that matter: the box says so, as in "Search folders within
1002.1 – Commercial Lease". Type and press Enter.

- **A matter number** such as `998.1`, with Matters chosen, finds that matter.

### New Folder

**New Folder** makes a folder inside the folder shown. Type its name, then **Create** or Enter. It's selected, ready
to file into.

- It takes its properties and permissions from the folder it's in, like a folder made in the web page.
- You need permission to add to that folder. Only administrators can add a folder at a matter's top level.

### Favourites

The star beside the heading adds the folder shown to your **My Favorites**, or takes it off. Your favourites are the same as
your **My Favorites** in the web page, apart from your matters, which are My Matters, and each shows under its own name if
you've given it one in the app. See [Bookmarks](../../documents/bookmarks/).

## The Properties

The right of the window, headed **New Document Properties**, holds the new document's properties, mostly filled in
from the folder you chose. Required ones are marked with a red star.

- **Name:** the document's name. It starts from the name LibreOffice gave it, or the file's name if it was saved on
  your Mac before. Healdan adds the extension.
- **Client and Matter** are read-only: they show the matter of the folder you chose and its client, and can't be
  changed here.
- **Author** and **Typist** are you, unless you change them. Type part of a name to find someone else.
- **Class** and **Subclass** follow the folder. Choosing another Class narrows the Subclass list to its own.
- **Comments:** anything you want to note about the document, up to 4000 characters. A search of the **Documents** or
  **Docs & Emails** scope finds the document by the words in it, here and in the web page.
- **Any other property** your administrator added for the Class chosen. Choosing another Class changes these fields to
  that Class's, and a field that goes takes what you typed in it: if it comes back, it shows
  the folder's value, if any. A date is a calendar date: pick it from the calendar.

See [Properties](../../working-with-matters/properties/) for what each one holds.

## The File Format

Below the properties, the **File Format** pop-up chooses the file format. The app's own comes first, and is chosen
until you change it:

| App | Its own format | The other |
|---|---|---|
| Writer | OpenDocument Text (`.odt`) | Word Document (`.docx`) |
| Calc | OpenDocument Spreadsheet (`.ods`) | Excel Workbook (`.xlsx`) |
| Impress | OpenDocument Presentation (`.odp`) | PowerPoint Presentation (`.pptx`) |
| Draw | OpenDocument Drawing (`.odg`) | None |

Draw saves no Microsoft format, so a drawing is always filed as `.odg`, the pop-up's only choice.

Choose with care: a document keeps the format it was filed in for life. To have it in the other format later, save it
as a new document (see [Editing and Versions](../editing-and-versions/#save-as-new-document)).

## After You Save

LibreOffice's status bar says "Saving to Healdan…" for a moment, then the title bar shows the document's doc # and
version: `Lease agreement #1235 v1.0`.

- **It's still open, and checked out to you.** The window is now Healdan's local copy of it, and each save from now
  on goes to Healdan: see [Editing and Versions](../editing-and-versions/).
- **It's filed in Healdan at once,** with its doc #, so others can find it, and it's in your Recent Documents.

## From Word, Excel and PowerPoint

In Word, Excel and PowerPoint, file a new document with **Save to Healdan** on the ribbon's **Healdan** tab. The
same window opens, and works as above, apart from these:

- **The first press pairs the app** with the helper, and files nothing: see
  [Pairing Word, Excel, PowerPoint and Outlook](../installing-the-helper/#pairing-word-excel-powerpoint-and-outlook). Press the button
  again once the Healdan window says it's paired.

- **Only the app's own format.** The File Format pop-up offers Word Document (`.docx`), Excel Workbook (`.xlsx`) or
  PowerPoint Presentation (`.pptx`), and nothing else. Office turns the Healdan tab off in a window holding an
  OpenDocument file, and Excel and PowerPoint can't save one.
- **The app's own Save stays its own.** **⌘S** on a document that isn't in Healdan yet saves it on your Mac, as
  before. Use the Healdan tab to file it.
- **Keep the document in front** until it's filed. The helper saves the window you pressed Save to Healdan in. If it
  can't be sure which window that is, it files nothing and says so: click in the document, and press Save to Healdan
  again.
- **The window becomes Healdan's local copy,** and the title bar shows its doc # and version, as in LibreOffice:
  `Budget forecast #1236 v1.0`. PowerPoint then closes the presentation and opens it again a moment later, so that
  its own Save saves to Healdan from then on.
- **Anything you type while it's filing** isn't lost: the helper sends it to Healdan as the next version, `v1.1`.
- **Save as New Document,** on the same tab, files a Healdan document's window as a new document in the same way: see
  [Editing and Versions](../editing-and-versions/#save-as-new-document).
- **On a document that's already in Healdan,** Save to Healdan saves it, as **⌘S** does, and the save goes up as the
  next version. On a read-only copy, it opens the Save as New Document window instead, in Excel and PowerPoint:
  Word turns the Healdan tab off on one (see
  [Read-Only Copies](../opening-documents/#read-only-copies)).

### The First Save in Each App

The first time Word, Excel or PowerPoint saves into the helper's folder, it asks for access to it. A notice from the
helper says what to do just before it asks:

1. Click **Select…**. The folder chooser opens inside the helper's **Copies** folder, with **Grant Access** greyed
   out.
2. Go up one level, and select **Copies**.
3. Click **Grant Access**.

Each app asks once, and the helper tells you once for each app.

## Saving to Your Mac Instead

**Save to Local Computer…**, at the bottom left, shows LibreOffice's own Save As box instead. A document saved there
isn't in Healdan. Choose **Healdan › Save to Healdan…** whenever you want to file it.

## If It Doesn't Work

- **"… couldn't be filed in Healdan"** gives Healdan's reason, such as a required property or a name that isn't
  allowed. The document is still open: save it again.
- **Healdan can't be reached,** so the filing fails. Save again once it can: a new document needs Healdan to get its
  doc #.
- **The helper isn't running,** so LibreOffice shows its own Save As box, and says so. Start Healdan Helper from your
  Applications folder.

More in [When Things Go Wrong](../when-things-go-wrong/).
