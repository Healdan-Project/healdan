---
title: Opening Documents
weight: 3
---

You can open a Healdan document in LibreOffice, Word, Excel or PowerPoint from the web page, or from inside the app.
Either way, a document you can edit opens checked out to you, and one you can't opens as a read-only copy.

## From the App: Open

Select one document, then choose **Open** in the toolbar or in its details, or double-click it, or press **Enter**
on it. The document opens in the app you've chosen for its kind in the helper's Settings (see
[Opening in Word, Excel and PowerPoint](#opening-in-word-excel-and-powerpoint)), and the helper's menu lists it.

- **A kind the helper doesn't open downloads instead,** such as a picture, an email or a zip file. The kinds it opens
  are the ones LibreOffice or Microsoft Office edits, and PDFs: `.doc`, `.docx`, `.docm`, `.dotx`, `.dotm`, `.rtf`,
  `.odt`, `.ott`, `.xls`, `.xlsx`, `.xlsm`, `.ods`, `.ppt`, `.pptx`, `.pptm`, `.odp`, `.odg` and `.pdf`. A PDF opens as
  it does from a link: in CoffeePDF, checked out like any document you can edit, when CoffeePDF is installed with
  Healdan support on, or else read-only in your Mac's usual app for PDFs. A link opens the same kinds, and a link to
  any other file is refused, with a notice (see [Other Kinds of File](#other-kinds-of-file)).
- **You need permission to download the document.** Without it, **Open** is greyed out, and double-clicking only
  selects it.
- **The first time,** your browser asks whether this page may open Healdan Helper. Allow it, and tick the box to
  remember, if there is one.
- **A notice appears:** "If nothing opened, install the Healdan Helper", with a link to
  [Installing the Healdan Helper](../installing-the-helper/). If the document did open, ignore it. It stays for 15
  seconds, or until you dismiss it, and shows over Quick Look too.
- **Use one address.** The helper opens only documents from the server it's signed in to, so open the web page at
  the address you signed the helper in with. If you sign in to the helper as `docs.example.org`, a web page opened
  as `healdan.example.org` has its links refused, with a notice saying why.
- **Come back to the web page** to see the document checked out to you, on the computer you opened it on, and each
  save you make in the app as a new version. The page brings what it shows up to date each time you click back into
  its window or switch back to its tab, so you don't need to reload it.

![The notice at the bottom right of the web page after Open: "If nothing opened, install the Healdan Helper.", with a link to install it and a close button, over the end of a document's details](open-notice.png)

Double-clicking and **Enter** work in every list of documents: a folder, search results, Recent Documents and the
result of a `#` search.

## From LibreOffice: Open from Healdan

Any of LibreOffice's ways of opening shows the **Open from Healdan** window: **⌘O**, **File › Open**, **Open File**
in the Start Center, and **Healdan › Open from Healdan…**. So does **Open from Healdan…** in the helper's menu.

![The Open from Healdan window: a blue bar with Back, Forward and Up and the search box with its Documents choice; on the left Checked Out to Me, then Recent with Documents, Folders and Clients, Recent Matters, My Matters and My Favorites; in the middle Recent Documents, in columns Title, Doc #, Version, Matter and Edited, with Particulars of Claim – Draft.docx selected; and on the right its details, under a header with a preview of its first page, its name, a star, and #53 · v2.0 · 9.6 KB, then the Properties and Versions (2) tabs, with Properties showing Location Drafts, Client 1001 – Saltmarsh Shipping Ltd, Matter 1001.1 – Charter Dispute – MV Northern Star, Class Court Documents, Subclass Pleading, Author Tom Reeve, Typist Priya Nair and Date Filed 5 Dec 2026. At the foot are Open from Local Computer…, Open Read-Only, Cancel and Open](open-from-healdan.png)

On Ubuntu, the helper still shows a window of its own, laid out a little differently: the picture is the Mac's.

- **On the left:** Checked Out to Me, with how many you have, then Recent (Documents, where it starts, Folders and
  Clients), Recent Matters, My Matters and My Favorites, with the documents and folders you've starred. A matter opens
  to its folders, and a starred document to its folder, with the document selected. Choosing Recent › Clients also
  switches the search to Clients.
- **In the middle:** each document's title, doc #, version, matter, and when it was last edited. Under the title of a
  document someone has checked out, who has it: "Checked out to you on Office PC", or "Checked out to Jamie Clarke".
  The Matter column shows the matter's number and name, cut short when the column is narrow: point at it to see it
  all. In a narrower window, Edited goes first, then Matter.
- **Matters** are listed with their client's name after them, in smaller type. Open a client under Recent › Clients and
  the middle lists that client's matters alone, under its name.
- **On the right:** the selected document's details. A header shows a small preview of its first page, when Healdan
  has made one, its name, and its doc #, version and size, as in `#53 · v2.0 · 9.6 KB`. Its star adds the document to
  your **My Favorites**, or takes it off. Two tabs sit under the header:
  - **Properties,** where each Open window starts, shows the document's properties: its Location, the folder it's
    in, when the list comes from more than one folder (Recent, Checked Out to Me, My Favorites or a search), then its
    Client, Matter, Class, Subclass, Author, Typist and Date Filed. A filed email's From, To, Sent and Received, and
    any other property your firm added for the document's Class, show when the document has them.
  - **Versions** lists the document's versions, the number of them in brackets.

  The tab stays as you left it while you choose other documents. Before you choose a document, the pane asks you to,
  and on a folder it says to double-click it. To see since when a document has been checked out, look at its details
  in the web page: see [Checking Out and Checking In](../../documents/checking-out-and-checking-in/).
- **Dates and times** follow your Mac's region, which you set in System Settings › General › Language & Region:
  "Oct 12, 2026" in the US and "12 Oct 2026" in the UK. A date that's today shows the time instead: "10:42 AM" in the
  US, "10:42" in the UK.
- **To find a document,** type in the search box: it searches documents, unless you choose another scope beside it.
  `#1234` and Enter shows document 1234, and `#1234 v2.1` selects that version, or says the document has no such
  version. That's what the box's hint, "or # and a doc number", means, and a typed doc # works from any scope.
- **To open it,** double-click it, press Enter on it, or select it and choose **Open**. The arrow keys move the
  selection up and down the list, and the details follow it. On a folder, a matter or a client, a double-click or
  Enter goes into it. **Esc** is Cancel.

At the bottom:

- **Open Read-Only:** tick it, then choose **Open**, for a copy you can read but not save to Healdan, even if you
  could edit it.
- **An older version** always opens read-only: choose the details' **Versions** tab, then the version in the list.
  The header then shows that version, with the warning **Older version: opens read-only**, and Open Read-Only is
  ticked for you. Choosing another document goes back to its current version.
- **A document you may not edit** opens read-only too, because you don't have permission to edit it, or it's archived
  or can't be changed. The header says **Opens read-only: you can't edit this document**, and Open Read-Only is
  ticked for you.
- **A document you can't open from here,** because you may not download it, says **You can't open this document
  here**, and Open is off.
- **Open from Local Computer…** shows LibreOffice's own Open box, for a file on your Mac.

## Opening in Word, Excel and PowerPoint

Which app opens a Healdan document depends on its kind of file, and you choose it in the helper's **Settings**, under
**Open Each Kind of File In**: see [Settings](../installing-the-helper/#settings). Until you choose, documents open in
Word, spreadsheets in Excel and presentations in PowerPoint when your Mac already opens `.docx`, `.xlsx` and `.pptx`
files in them, and in LibreOffice when it doesn't.

- **From the web page,** **Open** opens the copy in that app. A `.docx` opens in Word, a `.xlsx` in Excel and a
  `.pptx` in PowerPoint, if you chose them.
- **From inside the app,** choose **Open from Healdan** on the **Healdan** tab. It shows the same window as above,
  where you can search for `#1234`. **Word's own Open** and **File › Open** stay Office's own, and show files on your
  Mac.
- **With no document open,** Word, Excel and PowerPoint show no ribbon, so there's no Healdan tab to press. Open a
  Healdan document another way:
  - **Open from Healdan…** in the helper's menu, under Healdan's icon in the menu bar (see
    [The Helper's Menu](../installing-the-helper/#the-helpers-menu)). It shows the same window, and opens the document
    in the app you chose for its kind of file, as **Open** does.
  - **Open** in the app: see [From the App](#from-the-app-open).
  - **A new blank document,** then **Open from Healdan** on its Healdan tab. The blank document stays open, so close it
    afterwards.
- **OpenDocument files** (`.odt`, `.ods`, `.odp` and `.odg` drawings) open in LibreOffice, whatever you've chosen,
  while it's installed. Office turns the Healdan tab off in a window holding one.
- **The first time** the helper opens a copy in an app, macOS asks whether Healdan Helper may control it, and the
  first time the app saves into the helper's `Copies` folder it asks for access to it: see
  [The Prompts to Expect](../installing-the-helper/#the-prompts-to-expect).
- **The title bar** reads `Lease agreement #1234 v2.1`, as in LibreOffice. A copy open in Word or Excel takes each
  saved version's name as the title moves on; one in PowerPoint keeps the version it opened as. See
  [Editing and Versions](../editing-and-versions/#in-word-excel-and-powerpoint).
- **A read-only copy** opens with "(read-only)" at the end of its title, and a notice says why, as for LibreOffice.
  In Excel and PowerPoint, **Save as New Document** on the Healdan tab files your changes. Word turns its ribbon off
  for a read-only copy, the Healdan tab included: see [Read-Only Copies](#read-only-copies).

## What Happens When It Opens

If you can edit the document and nobody else has it checked out, the helper checks it out to you on this Mac,
downloads it and opens it. The title bar shows its doc # and version: `Lease agreement #1234 v2.1`. Each save goes
to Healdan, and closing checks it back in: see [Editing and Versions](../editing-and-versions/).

A document you already have open comes to the front instead of opening twice, and choosing **Open** twice opens
it once.

## Read-Only Copies

A document opens as a read-only copy when:

- someone else has it checked out, or it's locked in the web page;
- you may read it but not edit it, which Open from Healdan says before you open it;
- you ticked Open Read-Only, or chose an older version.

Its title ends in "(read-only)", and a notice says why, such as "Opened read-only: Jamie Clarke has it checked out."
The app opens it read-only, and nothing you do to it reaches the document. To file your changes as a new document,
with its own doc # (see [Editing and Versions](../editing-and-versions/#save-as-new-document)):

- **In LibreOffice,** save it: Save as New Document opens instead.
- **In Excel and PowerPoint,** press **Save to Healdan** or **Save as New Document** on the Healdan tab. Their own
  Save can't save over the copy, so if Excel asks whether to save your changes as you close it, choose
  **Don't Save**.
- **In Word,** the ribbon is off, the Healdan tab included, and Word's banner offers **Duplicate**, which is Word's
  own Save As. Save the duplicate in a folder of your own, such as Documents, then press **Save to Healdan** on it:
  it isn't in Healdan, so the Save window files it as a new document. Then delete the file you saved in your
  folder, which Healdan doesn't look after.

The copy is deleted when you close it in LibreOffice. Word, Excel and PowerPoint leave no sign that a read-only
copy's window has closed, so it's deleted when you quit the app.

## Checked Out to You on Another Computer

If you have the document checked out on another of your computers, the helper asks first:

![The Checked Out on Another Computer window: Healdan's mark with a warning triangle, then #54 is checked out to you on Office PC (LibreOffice), when it was last saved to Healdan, a warning that edits on Office PC that haven't reached Healdan won't be in this copy, and the Open Read-Only, Edit Here Instead and Cancel buttons](checked-out-on-another-computer.png)

- **Open Read-Only** opens a read-only copy here, and leaves the check-out where it is.
- **Edit Here Instead** moves the check-out to this computer and opens the document for editing. What you saved on
  the other computer since its last save to Healdan isn't in it. The other computer keeps its copy, but its next save
  or close is refused: see [When Things Go Wrong](../when-things-go-wrong/#your-check-out-ended).
- **Cancel** does nothing.

A document checked out in the web page isn't held on any computer, so it opens for editing on whichever you use.

## Other Kinds of File

A PDF opens in [CoffeePDF](https://github.com/coffeemuse/CoffeePDF), checked out like any document you can edit, when
CoffeePDF is installed with Healdan support on (in CoffeePDF's Settings). Otherwise it opens read-only in your Mac's
usual app for PDFs. An image or any other file LibreOffice doesn't edit opens read-only in your Mac's usual app for it,
from the Open from Healdan window. A read-only copy isn't checked out.

- **A link opens a PDF too.** The helper opens only documents, spreadsheets, presentations, drawings and PDFs from a
  link, whichever way it was made. A link to another kind of file says "… wasn't opened: a link opens only
  documents, spreadsheets, presentations, drawings and PDFs". Open it from the Open from Healdan window, or download
  it from the web page.
- **Your Mac checks it.** The helper marks a copy it opens in your Mac's usual app as downloaded from the internet, so
  macOS checks it as it would any download. Ubuntu has no such mark, so on Ubuntu the list below is the only check.
- **Never the kinds on its list.** The helper keeps one list, the same on a Mac and on Ubuntu, of the common kinds of
  file that can run a program or change your computer when opened, such as `.app`, `.command`, `.pkg`, `.dmg`, `.sh`
  or `.mobileconfig`. A file of one of those kinds isn't downloaded or opened: the helper says it never opens that kind
  of file. If you need it, download it from the web page. A kind that isn't on the list, such as a `.zsh` script, can
  still open, and then your Mac's check is what protects you.
- **The list also has** the kinds that run on Linux, or under Wine: `.desktop`, `.appimage`, `.deb`, `.rpm`, `.snap`,
  `.flatpak`, `.flatpakref`, `.flatpakrepo`, `.run`, `.bin`, `.exe`, `.msi`, `.bat`, `.cmd`, `.com`, `.ps1`, `.vbs`,
  `.lnk`, `.jnlp`, `.url`, `.msp`, `.scr`, `.pif`, `.cpl`, `.reg`, `.js`, `.jse`, `.vbe`, `.wsf`, `.wsh`, and `.hta`, on a Mac too, where they do no harm but can't be opened from the helper either. Ubuntu opens a
  file that isn't on the list with `xdg-open`, in the app Ubuntu has for it.

## What Can't Be Opened

- **Anything while Healdan can't be reached.** Opening always needs the server; only saves can wait for it.
