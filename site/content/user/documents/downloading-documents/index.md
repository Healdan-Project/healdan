---
title: Downloading Documents
weight: 5
aliases: [/user/documents/dropbox/]
---

Downloading saves a copy of a document's file on your computer. The document in Healdan stays as it was, and nothing
you do to your copy reaches it. To change a document, check it out, or open it in LibreOffice with the
[Healdan Helper](../../office/).

You need the Download permission on a document to download it. Without it, **Download** is greyed out.

## One Document in the App

Select the document and choose **Download**, in the toolbar above the list or in its details, or in Quick Look's bar.
Your browser saves the file under the document's name, as it does any file it downloads. Healdan doesn't open the
file in the page or keep a copy of it there.

![The web page in the Due Diligence folder of matter 1002.1 – Commercial Lease, with Site Plan – Unit 4 Weir Lane.odg selected: the toolbar above the list, of icons, with Upload in blue and New Folder, then Open, Preview, Download, Check Out and ⋯ (More) joined in one group, the document count and the Filters funnel at its right end, and the document's details at the right, in a tinted header with the thumbnail, its name and Favorites star, and the Preview, Open, Download, Copy Link and Check Out icons, above the Properties and Versions (1) tabs](download-toolbar.png)

If the file can't be reached right now, because it's in cloud storage or on a share that's down, nothing is saved and
the app says "Files are unavailable for now. Try again in a few minutes." If you've been signed out since you opened
the page, nothing is saved either, and the app shows its signed-out page, where you sign in again.

Firefox doesn't tell the app that a download was refused, so there nothing is saved and the app says nothing. Reload
the page, which asks you to sign in if you've been signed out, and try again in a few minutes.

**Open** downloads too, for a kind of file the helper doesn't open, such as a picture or a zip file. Double-clicking a
document, or pressing **Enter** on it, does what **Open** does. See [Opening
Documents](../../office/opening-documents/).

## One Document in the Classic Interface

Right-click the document and choose **Download**. The download button on the toolbar above the list does the same,
and so does the **Download** link beside **Permalink** on the document's **Properties** tab.

## Several Documents

In the app, select them, then choose **Download** on the toolbar, whose tooltip then says **Download as ZIP**, or
right-click one of them and choose **Download as ZIP**. Your browser saves one ZIP file, `Documents.zip`, with each
document's file at its top, under the document's name. Two files with the same name are kept apart, as `Lease.docx`
and `Lease (2).docx`. Only each document's current version goes in.

You need the Download permission on each document. One you can't download, or one protected by a password, is left
out, and the app's message says how many were, never which: "Downloaded Documents.zip: 12 documents. 2 were left out,
as you can't download them." If you can't download any of them, nothing is saved and the app says so.

That message comes as the download starts, before your browser has the file. If the server then refuses it, or it
fails part-way, your browser's own list of downloads is what tells you. Firefox doesn't tell the app that a download
was refused, so there nothing is saved and the app says nothing more.

You can select folders with the documents: see [A Whole Folder](#a-whole-folder).

### The Limits

- **200 selected at once.** With more than 200 documents and folders selected, **Download as ZIP** is greyed out, and
  its tooltip says "Download as ZIP: select 200 or fewer, or their folder". Select their folder instead, or fewer.
- **1,000 documents, 2 GB of files or 1,000 folders in one ZIP.** That's counted over everything that would go in,
  folders' contents included, but not what's left out. Over any of them, nothing is saved, and the app says the limit.
  Download a part at a time. Your administrator can change the first two.

If the first file can't be reached right now, nothing is saved and the app says "Files are unavailable for now. Try
again in a few minutes." If a later one can't be read once the download has begun, the download stops short, and your
browser shows that it failed. Try again in a few minutes.

### In the Classic Interface

Select the documents, then right-click one and choose **Download**, or use the toolbar's download button. They come as
one zip file, named after their folder, such as `export-Correspondence.zip`. A document you can't download is left out
of it.

In the Classic Interface, **Download package**, on the right-click menu of a document's **Links** tab, zips the document
with the documents linked to it. The app shows a document's links at the foot of its **Properties** tab: see
[Links Between Documents](../links-between-documents/).

## A Whole Folder

In the app, right-click the folder and choose **Download as ZIP**. It's on the folder's **⋯** in the **My Matters**
tree too, after **Copy To…**, and on the open folder's **⋯** beside its name, where a matter's own folder has it as
well, so you can download a whole matter. Or select the folder in the list, with other folders or documents if you
like, and choose **Download** on the toolbar.

The ZIP is named after the folder, such as `Correspondence.zip`, when the folder is all you selected, and
`Documents.zip` otherwise. The folder goes in under its own name, with every folder inside it, at every level, empty
ones too, and their documents' current files. The [limits](#the-limits) are the same.

You need the Export permission on each folder you select. Without it, **Download as ZIP** is greyed out, and its
tooltip says why: "Download as ZIP: you need the Export permission on Correspondence". Ask your administrator if you
need it. Inside the folder you need only to see a folder and to have Download on a document. What you can't see or
download is left out and counted, as above, and never named. A search folder is left out too, as it holds no documents
of its own.

In the Classic Interface, right-click the folder and choose **Export to ZIP**. It's greyed out unless you have both
the Export and the Download permission on the folder.

## An Earlier Version

In the app, each version in the document's details has its own **Download**. In the Classic Interface, open the
document's **Versions** tab, right-click the version and choose **Download**, or use the **Download** link in its
**Permalink** column. See [Versions](../versions/).

## A Password-Protected Document

Healdan no longer protects documents with a password. A document given one before can't be downloaded until an
administrator removes it. See [Locking a Document](../locking-a-document/#password-protection).

## What Healdan Records

Each download is in the document's history, as "The document has been downloaded", and so is each document that goes
into a ZIP. A folder you download as a ZIP is recorded as exported. Nothing is recorded for what was left out. See
[Document History](../document-history/).

## Dropbox

Healdan doesn't connect to Dropbox. To put a document there, download it, then upload it to Dropbox yourself, if
your firm allows it.
