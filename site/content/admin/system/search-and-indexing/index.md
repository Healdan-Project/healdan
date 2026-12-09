---
title: Search and Indexing
weight: 3
---

Full-text search reads from an index of the words in every document. **Search Index**, under **Search** in
[the Admin app](../../the-admin-app/)'s left pane, at `/admin/search-index`, shows how the index is doing: how many
documents are indexed, how many wait and how many couldn't be indexed, with those that couldn't and why, the
documents whose text couldn't be read, and the reindexes, which it starts, follows and cancels. **Indexing**, under
**Settings** in the same pane, at `/admin/settings/indexing`, holds the index's settings: which files' text is read,
what happens when it can't be, and how hard the Indexer works (see [Indexing Settings](#indexing-settings)).

## How a Document Gets Indexed

The [Indexer](../scheduled-tasks/) reads the text of new and changed documents into the index every 30 minutes to
begin with, so a document's words can be searched for after its first run since the document was filed.
[Finding New Documents Sooner](../scheduled-tasks/#finding-new-documents-sooner) says how to run it more often.

| Files | How their text is read |
|---|---|
| Word, Excel and PowerPoint (`.docx`, `.docm`, `.dotx`, `.xlsx`, `.xlsm`, `.pptx`, `.ppsx`) | by Healdan's own readers: a document's text, a workbook's cells, a presentation's slides |
| Emails (`.eml`, `.msg`) | by Healdan's own reader: From, To, CC, Subject, the date, the message's text and the attachments' names. What's in an attachment isn't indexed |
| PDFs | by Healdan's own reader, which reads the same text as LogicalDOC's: each page's, then a form's fields. It also reads a PDF that has only an owner's password, which restricts what may be done with it, where LogicalDOC's read nothing |
| OpenDocument files, older Office formats, text, HTML and others | by LogicalDOC's readers |
| Other Office files: `.dotm`, `.xltx`, `.xltm`, `.pptm`, `.potx` and `.odg` drawings | converted to PDF with LibreOffice, then read |

### When a File's Text Can't Be Read

A file Healdan's readers can't read, as a damaged one, one that isn't what its name says, or one that needs a
password to open, is still indexed, with its text partly or wholly missing: search finds it by its name, doc # and
properties, and by any words that were read (a PDF keeps the pages that could be read, an email its headers), but not
by the rest. Healdan then:

- logs one error naming the document, as `Couldn't read the text of document 60 "Broken Test File.pdf": End-of-File,
  expected line at offset 89`, which [Errors](../../monitoring/errors/) lists, with the document under **Documents
  Named**. The same failure on several documents is one fault there, which names the latest;
- lists it on the Search Index's [Text Couldn't Be Read](#text-couldnt-be-read) tab, with the reader's reason, once
  the index has taken what could be read.

A password the file needs, or an Office file in an older format than its name says, is logged without the reader's
stack, as nothing more is to be learnt from it. A file whose storage can't be reached partway through its read isn't a
failure of the file: it's treated as the storage being away, as when its file can't be opened at all, and it isn't
listed.

A file that reads cleanly with nothing in it to read, as a scanned PDF with no text layer, isn't a failure: it's
indexed by its properties, as its text is empty, and nothing is logged or listed. LogicalDOC's readers, for the other
formats, don't say when they fail, so such a file is indexed by its properties with nothing listed.

The documents the Search Index counts are the live ones: not shortcuts, and not in the Trash. Each is in one of three
states, or in none of them while it's set to Skip:

- **Indexed:** its entry has been written to the index, and it hasn't been marked to be indexed again since.
- **Waiting:** it's marked to be indexed, its file or only its properties, for the Indexer to take at one of its runs.
  An archived document isn't counted, as the Indexer leaves it alone.
- **Couldn't Be Indexed:** it's marked to be indexed, its file or only its properties, isn't archived, and the last
  time it was tried, it couldn't be. The Indexer goes on trying it at each run until it's indexed or set to Skip.

## The Search Index

At the top of the page are **Run Indexer Now** and **Reindex…**, then the four counts, **Indexed**, **Waiting**,
**Couldn't Be Indexed** and **Text Couldn't Be Read**, the last two in the caution colour while they're above 0, and:

- **under Indexed,** how many entries the index holds, for documents and shortcuts alike, so it can differ from the
  count, and the size of the index's folder on the server's disk, each where it can be read;
- **the index's health,** as the Dashboard's Search Index tile gives it: **Index Healthy** while every document is
  indexed or waits to be, and **Needs Attention**, with how many wait and how many failed, while one or more couldn't
  be indexed, as in "5 waiting, 2 failed";
- **the Indexer's runs:** when it last ran and when it runs next, or that it's running and since when.

The tabs carry their counts, as in "Couldn't Be Indexed (2)", and the tab that's open is in the page's address. The
server keeps one count of the first three for up to 10 seconds, shared by the page and its lists, and counts again at once
after **Try Again**, **Skip**, a reindex's end or a waiting one cancelled, and once a run of the Indexer has ended.

**Run Indexer Now** runs the Indexer at once, as **Run Now** on [Background Jobs](../../monitoring/background-jobs/)
does, and says "Asked the Indexer to run now". The run takes the next documents waiting, as many as one run takes,
those that couldn't be indexed among them. It's greyed out, with the reason under it, while the Indexer is running
already or is disabled, and while the server is set not to run scheduled tasks.

### Reindexes Running

A reindex that's running, or waiting its turn, shows above the tabs, in the order they were started.

- **Running,** as "Reindexing Matter 1001.1 Charter Dispute": who started it and when, a bar of how far it has got,
  and under it a line such as "212 of 412 documents · about 6 minutes left · search keeps working while it runs", with
  how many it skipped because their storage couldn't be reached, as "9 on storage that couldn't be reached", when
  there are any. While the index can't be written, the line says it's waiting for the index, since when, and that it
  tries again shortly (see [While It Runs](#while-it-runs)). While Healdan itself can't go on with it, the line says
  it's making no progress, since when, and that it tries again every 30 seconds, and [Background
  Jobs](../../monitoring/background-jobs/) shows the error. One that has been asked to stop says it's stopping once
  the documents it has started on are done, and has no **Cancel**.
- **Waiting,** as "Waiting to Reindex Store Client Work": who started it and when, and how many documents it will try
  once its turn comes.

The rest have **Cancel** (see [Cancel](#cancel)). A reindex that ends while the page is open stays where it was, as
"Reindexed …" or "Cancelled Reindexing …", saying how it went, as in "408 reindexed, 3 couldn't be indexed, 12
skipped (9 on storage that couldn't be reached).", with **Close**.

While a reindex waits or runs, the page asks again every 5 seconds for its progress, and every 30 seconds for the
counts and the open tab, while the page is showing. While the Indexer runs, it asks for the heading every 5 seconds,
and once 2 seconds after **Run Indexer Now**, so the button is ready again once the run ends, when the open tab and
the left pane's count are asked for again. It asks again each time you come back to its window too. When a reindex
ends, the counts, the tabs and the left pane's count are asked for again at once. **History**'s events are asked for
again on the timer only until **Show More** has been pressed.

### Couldn't Be Indexed

Each document that couldn't be indexed, the latest error first: its **Doc #**, its file name under **Title**, its
matter, the **Reason** and **When** it was last tried.

- **Try Again** indexes the document now, while you wait, as the Indexer would, so a large or slow file takes a while.
  It follows the patterns (see [Indexing Settings](#indexing-settings)) as they are now: a file they have indexed by its
  properties only is indexed so, its text never read, and one they leave out altogether isn't indexed but set to Skip,
  with the reason "The server's settings leave this kind of file out of the index, so it's set to Skip." The row and a
  message say how it went. Indexed, it leaves the list. If it couldn't be indexed again, it stays, with the new reason,
  and the Indexer goes on trying it, unless **When a File's Text Can't Be Read** is **Set It to Skip**, which sets it to Skip, so it leaves
  the list; but if the Indexer indexed it in the moment Try Again was trying, it's indexed. When the
  [storage backend](../../storage-backends/) that keeps its file can't be reached just then, Healdan says so, naming the
  Store, and changes nothing, even with **Index It by Its Properties Alone** chosen, and so it does while the index itself can't be
  written: "The search index can't be written just now. Try again later." Either way the document stays as it was,
  with no row on the **History** tab, and nothing is recorded. For the storage, LogicalDOC's reader still logs two errors, which
  [Errors](../../monitoring/errors/) counts under two faults, made the first time and seen again after (see
  [While It Runs](#while-it-runs)). Try again once the backend, or the index, is back.
- **Skip** asks first, then sets the document not to be indexed, so the Indexer stops trying it, and it leaves the
  list. It's then counted in none of the three. Its entry in the index, if it has one, stays, and every reindex leaves
  it out from then on. Skip lasts until someone chooses **Mark indexable** for it on the Classic Interface's
  **Indexing History** tab (see [Indexing Again](#indexing-again)).

If the document has been indexed or set to Skip since the list was read, Healdan says "This document is no longer
waiting after an error." in its row, and the row goes at the list's next read.

A document with no doc #, filed before Healdan gave documents their numbers, is listed as "No doc #", with **Try Again**
and **Skip** greyed out: reindex its folder to try it again.

### Text Couldn't Be Read

Each document indexed though its file couldn't be read (see [When a File's Text Can't Be
Read](#when-a-files-text-cant-be-read)), the latest first: its **Doc #**, its file name under **Title**, its matter,
the reader's **Reason** and **When** it last failed. These documents are counted as indexed too, and they aren't in the
left pane's count or the Dashboard's Needs Attention, which count only those that couldn't be indexed: nothing waits on
them, so there's no **Skip**.

- **Try Again** reads the file again now and indexes the document, while you wait. Read, its text is searchable and it
  leaves the list: "Indexed again, and off this list." If its text still couldn't be read, it stays, indexed again with
  what could be read, with the new reason. If the index couldn't take it for another reason, the row says so and the
  document stays as it was, on the list. When the file's storage can't be reached, or the index can't be written,
  Healdan says so, as **Try Again** on Couldn't Be Indexed does, and changes nothing. **Try Again** follows the
  patterns (see [Indexing Settings](#indexing-settings)) as they are now: a kind of file they now index by its properties alone is indexed so, its
  file not read, and leaves the list; one they now leave out of the index is refused, "The server's settings now leave
  this kind of file out of the index, so its text isn't read again.", and nothing changes.
- **A row goes by itself** when the document is indexed with its text read, by a reindex or the Indexer, whichever
  reader read it (so renaming a `.docx` that's really an older `.doc` and reading it again takes it off), or by its
  properties alone as the patterns say, when a new version is filed or it's marked to be indexed again (it's read
  afresh then, and comes back if it still can't be), and when it's deleted. A read that isn't an index, as when
  LogicalDOC fills properties from a file, changes nothing here.

If the document's text has been read since the list was read, Healdan says "This document's text has been read since,
or it's no longer indexed." in its row, and the row goes at the list's next read. A document with no doc # has **Try
Again** greyed out: reindex its folder to read it again.

### Waiting

Each document waiting for the Indexer, those that couldn't be indexed left out, in the order they were filed in, with
its **Doc #**, **Title**, matter and **Last Changed**: when the document last changed, which is when most began to
wait.

### History

Two lists:

- **Reindexes,** the newest first, those waiting and running and those that ended: what each covered, who started it
  and when, how many documents it set out to try, and its outcome.
- **Index Events:** each time a document was indexed or couldn't be, newest first, with its doc #, file name and
  matter, **Indexed** or **Couldn't Be Indexed**, the reason when it couldn't, and who did it, the Indexer's runs
  included, and when. They read back as the [Audit Trail](../../monitoring/audit-trail/#reading-further-back) does, a
  stretch at a time, with **Show More**, so a page can hold few rows, or none, while there's more to read. A document
  destroyed for good takes its rows with it.

In a window too narrow for them, **Waiting**'s list and **History**'s two scroll sideways, and each is then a stop of
its own, which Tab reaches and the arrow keys scroll.

## Reindex

**Reindex…**, at the top of the Search Index, indexes again the documents you choose, straight through, on the server.
Its dialog opens on **Matter**. Choose what to reindex:

| Choice | What it covers |
|---|---|
| **Documents** | the documents whose doc #s you type or paste, with commas, spaces or new lines between them, up to 1,000; a doc # with its version, as `10388.2`, is read as the document's. Each is listed under **Doc #s Given**, the first 1,000 and then how many more, found, with its file name and matter; "Left out: it's set to Skip, archived or being changed"; or "No such document" |
| **Folder** | find the matter, then choose one of its folders, listed as they nest and filtered by what you type: the documents in that folder and in every folder inside it, at every level. **Choose Another Matter** goes back to the search. The matter's own folder isn't listed: choose **Matter** for that |
| **Matter** | a search that starts from your Recent Matters and finds a matter by its number, its name or its client's name: the documents of the matter's whole workspace |
| **Store** | a plain list of the Stores, each with its documents: the documents of every matter in the Store |
| **Everything** | every document |

A folder has no entry of its own in the index, so reindexing one means reindexing the documents in it. The dialog
shows how many documents the reindex will try, on its button, as in **Reindex 412 Documents** (**Reindex Everything**
for Everything), and about how long it will take once it runs, as in "About 12 minutes for 412 documents. Search keeps
working meanwhile." It reckons each document to take as long as one took in the latest reindex that ran to its end
having tried 20 or more, or 1.75 seconds until one has, not counting any reindex that runs before it. A running
reindex that has tried 20 or more reckons what it has left at its own pace.

**What's left out** isn't on the button, and the dialog says how many, as in "3 more are left out: shortcuts, and
documents set to Skip, archived or being changed.". Shortcuts are left out as the Indexer indexes each again once the
document it leads to is done, and archived documents as the Indexer leaves them alone too.

Healdan says before the button when it won't start one, and greys the button out: "There's nothing here to reindex."
for a choice with no documents to try, and "This is already being reindexed." for a folder, matter, Store or
Everything that a waiting or running reindex covers already. Documents chosen by doc # are never refused as already
being reindexed. More than 1,000 different doc #s at once are refused. Enter in the matter search or the folder filter
picks the row the arrow keys are on, and never starts the reindex.

### While It Runs

- **Search keeps working.** Nothing is taken out of the index: each document's entry is replaced as it's done, so
  search finds it throughout. A document filed meanwhile is the Indexer's, as usual.
- **One reindex runs at a time,** across the server. One started while another waits or runs waits its turn, oldest
  first, and shows above the tabs as waiting.
- **It always reaches its end.** The documents it tries are fixed as it's started, and each is tried in the order
  they were filed in. A document deleted, in the Trash or destroyed by its turn, or set to Skip, archived or being
  changed at that moment, is skipped. A document moved or given a new version since is indexed as it is then.
- **It follows the patterns** (see [Indexing Settings](#indexing-settings)) as they are at each document's turn, as LogicalDOC
  does when a document is saved: a file they have indexed by its properties only, such as an `.iso` to begin with, is
  indexed so, its text never read, and one they leave out altogether is skipped and set to Skip, keeping any entry it
  had. LogicalDOC's Indexer sets a file the exclude patterns name to Skip at its next run, so a reindex finds such a
  file only before then, or one indexed before its name was added to them.
- **A document whose file's storage can't be reached** at its turn is skipped too, keeping its entry and staying as it
  was, with no row on the **History** tab, even with **Index It by Its Properties Alone** chosen: a reindex once the
  [storage backend](../../storage-backends/) is back covers it. LogicalDOC's reader still logs two errors for each such document: one naming its file, as "Cannot parse
  document Witness Statement.pdf (…)", and one with the outage's sentence, which names the Store.
  [Errors](../../monitoring/errors/) groups faults by their message with its numbers and quoted names left aside, so
  the second is one fault, seen once for each document, and the first is a fault of its own for each file name, each
  naming its file. The left pane's Errors count and the Dashboard's unresolved errors rise by about as many as there
  were such documents, and each fault is marked resolved on its own.
- **A document it couldn't index** joins **Couldn't Be Indexed**, keeping the entry it had, and the Indexer goes on
  trying it at each run, by its file or by its properties as it was tried, unless **When a File's Text Can't Be Read** is
  **Set It to Skip**, which sets it to Skip, as **Try Again** does. A document whose save met another's at that moment, as when the
  Indexer took it too, is tried once more at the end of its stretch before it counts as one it couldn't index. One
  that **Try Again** or the Indexer indexed after the reindex tried it counts as indexed, and keeps that index.
- **When the index can't be written,** so that a document in a stretch fails because of it and the index doesn't
  answer a check, the reindex waits and tries that stretch again, counting nothing meanwhile, not even a document
  indexed before the index went or one that failed for its own reason beside them, and its card says it's waiting for
  the index. While the index answers, a document it refuses is that document's failure, so one such document never
  holds a reindex up.
- **When Healdan itself fails** part way, the reindex stays running, its card saying it's making no progress, and
  Healdan tries again every 30 seconds.
- **A restart** of the server lets the running reindex go on from where it was, and the waiting ones wait their turn
  as before.

A reindex that has ended is on the **History** tab, saying how many documents it indexed, how many it couldn't, which
are on **Couldn't Be Indexed**, and how many it skipped. Together they're the documents it set out to try.

### Cancel

**Cancel** asks first, as "Cancel the Reindex of Matter 1001.1 Charter Dispute?", and **Cancel Reindex** stops it. One
waiting its turn is cancelled at once, so nothing in the index changes. One that's running finishes the documents it's
working on, then stops. Documents it hadn't reached keep the entries they have, and stay indexed, waiting or failed as
they were. A reindex that has ended can't be cancelled: "This reindex has ended."

### Empty the Index First

**Empty the Index First**, a tick box shown only under **Everything**, beneath its warning and unticked, is for a
damaged index; ticked, the button reads **Empty the Index and Reindex Everything**. As the reindex's run begins, not
as it's started, so no other reindex is running then, it marks every document to be indexed, its file or only its
properties as the patterns have it, or set to Skip where they leave it out, then empties the index and checks that
it's empty. An index that couldn't be emptied is waited for, as one that can't be written is, and
emptied again; a reindex cancelled meanwhile leaves the documents marked, with their entries, for the Indexer. Once
it's empty, search misses documents until each is done again, and the Indexer takes any the reindex doesn't cover,
such as those filed meanwhile. A document set to Skip loses its entry, and stays set to Skip. Without the tick,
nothing is taken out of the index.

### Reindex from Elsewhere

- **A matter's page,** in the Admin app, has **Reindex**, which opens the Search Index with Reindex open and the matter
  chosen (see [A Matter's Page](../../clients-and-matters/#reindex)).
- **A folder in the Workspace Editor,** on a matter's **Workspace** tab, has **Reindex** too, after **Delete** and on
  its menu in the tree, which opens it with the folder chosen (see
  [The Folder Chosen](../../top-level-folders/#the-folder-chosen)). The matter's own folder at the top has none, as the
  matter's page covers it, and nor have search folders or a template's folders.
- **In the User app,** an administrator's right-click menu of a document, of several selected documents, of a folder
  and of a matter has **Reindex**. It asks first, naming what will be reindexed and how many documents, and its message
  has **View Progress**, which opens the Search Index in a new tab, so you stay where you were. See
  [Right-Click Menus](../../../user/getting-started/getting-around/#right-click-menus) in the User Guide.

The Reindex dialog is in the page's address, so a link can open it with its choice made. Opened with **Reindex…**,
Back closes it. Opened from a matter's page or the Workspace Editor, Back goes back to that page. **Cancel**, Esc and
starting a reindex close it and leave you on the Search Index.

## What Healdan Records

Healdan records, in the [Audit Trail](../../monitoring/audit-trail/), with who did it, when and from where:

- **a reindex started,** as "Started a reindex", named by what it covers, with its kind, how many documents it will
  try and whether it empties the index first;
- **a reindex cancelled,** as "Cancelled a reindex";
- **Try Again,** as "Tried to index a document again", named by the document's doc # and file name, as in
  `# 10412 Witness Statement.pdf`, with whether it was indexed or failed;
- **Skip,** as "Set a document not to be indexed", named the same way;
- **Try Again on Text Couldn't Be Read,** as "Tried to read a document's text again", named the same way, with whether
  its text was read, still couldn't be, or the document couldn't be indexed.

A save of [Indexing](#indexing-settings) is "Changed settings", aimed at **Indexing**, with each field changed, its old
and new value, such as `timeoutSeconds: 120 → 300`, as every Settings page's save is (see
[How a Settings Page Works](../../settings/#how-a-settings-page-works)).

**Run Indexer Now** is recorded as Background Jobs' **Run Now** is: "Asked a job to run". A reindex of a matter, or of
a folder in it, is on the matter's **Activity** tab too. A change that changes nothing isn't recorded, and nor is
anything that only reads, such as the count the Reindex dialog shows. **Try Again** that finds the file's storage
can't be reached records nothing, and adds no row to the **History** tab.

## Indexing Settings

**Indexing**, under **Settings** in the Admin app's left pane, at `/admin/settings/indexing`, holds the index's
settings. Save, Discard, the Audit Trail's row and what happens when two administrators save are as every Settings page
has them: see [How a Settings Page Works](../../settings/#how-a-settings-page-works). A change applies with no restart,
from the Indexer's next run and the next document a reindex takes.

A change applies to what's indexed from now on: documents indexed already keep their entries until they're indexed
again. The page says so, and links to **Reindex on Search Index**, which opens [Reindex](#reindex) on **Everything**;
choose less there if the change concerns only some documents.

### Which Files Are Indexed

| Setting | What it does |
|---|---|
| **Index the Text of Files Named** | the files whose text is read, by patterns of their names separated by commas, such as `*.pdf, *.docx`: `*` stands for any characters and `?` for one, and case doesn't matter. Empty means every file, as to begin with |
| **But Never the Text of Files Named** | patterns as above, which win over the first: the text of a file they name is never read. LogicalDOC's Indexer sets such a file to Skip at its next run, so a search doesn't find it at all, not even by its name. A reindex or **Try Again** that reaches it before the Indexer does, and a reindex of one indexed before its name was added here, index it by its properties alone, its name, its Class and the rest, as the properties-only patterns have it (see [What Isn't on the Indexing Page](#what-isnt-on-the-indexing-page)). `*.exe, *.bin, *.iso` to begin with |
| **When a File's Text Can't Be Read** | what happens to a document whose file's text can't be read, one of the three choices below |

The choices for a file whose text can't be read:

- **Try It Again at Each Indexer Run**, as to begin with: the document waits, listed on
  [Couldn't Be Indexed](#couldnt-be-indexed), and the Indexer tries it again at each run, until it's indexed or set to
  Skip.
- **Set It to Skip:** the document is set not to be indexed, so the Indexer stops trying it, and it leaves Couldn't Be
  Indexed. It stays so until someone marks it indexable again (see [Indexing Again](#indexing-again)). A document the
  index itself couldn't take is set to Skip too.
- **Index It by Its Properties Alone:** the document is indexed by its properties, without its text, so a search finds
  it by its name, Class and the rest. LogicalDOC's Indexer indexes a file whose storage it can't reach the same way
  under this choice; a reindex and **Try Again** don't, and leave such a document as it was.

The choice is for the files LogicalDOC's readers read. A PDF, Word, Excel, PowerPoint or email file that Healdan's own
readers can't read is indexed with what they could read, whatever it says, and listed on Text Couldn't Be Read (see
[When a File's Text Can't Be Read](#when-a-files-text-cant-be-read)).

### How Hard the Indexer Works

| Setting | What it does |
|---|---|
| **Give Up on One File After** | how many seconds the text of one file is read for before the reader gives up, from 10 to 86,400. The text read by then is kept. 120 to begin with. Where LogicalDOC was set to wait without limit, the page shows 0 and says so, and **Save** waits for 10 or more |
| **Text Kept from One File** | the most of one file's text the index keeps, in characters, not bytes or megabytes. The rest is left out, so a search doesn't find the words past it. 0 means all of it, as to begin with |
| **Files Read at Once** | how many files are read at once, from 1 to 8. 2 to begin with. A reindex reads that many at once. LogicalDOC's Indexer splits each run into that many parts, but reads 5 at once at most, whatever the number, so 6 to 8 speed up only a reindex. More is faster, and takes more memory |

## In the Classic Interface

The Classic Interface's **Administration → Settings → Search and Indexing** changes the same settings while
administrators can still open it, and whichever saves later wins; the Indexing page shows the other's change once it
reads its settings again. Its own buttons and tabs still work beside the Admin app's Search Index.

![The Search and Indexing tab: the entries count and status, the index's folder, the include and exclude patterns, the sorting, threads, batch and timeouts, and the Save, Unlock, Purge, Reschedule all for indexing, Drop index and Check buttons](search-and-indexing.png)

### What Isn't on the Indexing Page

These settings of the Classic tab aren't in the Admin app, and keep the values they have:

| Setting | What it does |
|---|---|
| Include patterns(metadata only), Exclude patterns(metadata only) | which of the files the patterns above leave out are marked, as they're saved, to be indexed by their properties: empty, as to begin with, means all of them. Only a reindex and **Try Again** follow them. LogicalDOC's Indexer doesn't: at its next run it sets every file the patterns above leave out to Skip, these notwithstanding. A file these leave out too is set to Skip as it's saved |
| Sorting | which documents the Indexer takes first, such as the most recent. **none** to begin with |
| Batch | how many documents one run of the Indexer takes. 500 to begin with |
| Filters, Languages, Parsers' aliases | the steps each word goes through before it's indexed, the languages whose word rules the index uses (so that "leases" finds "lease"), and which reader a kind of file with none of its own goes to (see [The Other Tabs](#the-other-tabs)) |

### Indexing Again

The Admin app's [Reindex](#reindex) runs straight through, so a large reindex doesn't wait for the Indexer's runs, 500
documents every 30 minutes to begin with. These buttons mark documents for the Indexer instead:

- **Reschedule all for indexing** marks every indexed document to be indexed again, which the Indexer's next runs
  do. Use it after changing the patterns or the [languages](#the-other-tabs). It leaves documents marked
  unindexable as they are: select them on the **Indexing History** tab and choose **Mark indexable** from the
  right-click menu.
- **Drop index** empties the index and marks the same documents again. Until the Indexer has worked through them, a
  search finds less than it should.
- **Purge** removes deleted documents from the index, those in the Trash included.
- **Check** checks the index for damage, and **Unlock** frees an index left locked after a crash.

**Entries count** shows how many documents are in the index; click its icon to count them. The Search Index shows how
many entries the index holds too.

### The Other Tabs

| Tab | What it holds |
|---|---|
| Filters | the steps each word goes through before it's indexed |
| Languages | the languages whose word rules the index uses, so that "leases" finds "lease" |
| Parsers | which reader each kind of file goes to, Healdan's among them. A kind with no reader of its own can be sent to another kind's in **Aliases**: `tex` in `txt`'s Aliases would read `.tex` files as plain text |
| Indexing queue | the documents waiting to be indexed, which the Search Index's **Waiting** tab lists too |
| Entries | the index's entries, one per document |
| Indexing History | when each document was indexed, or failed to be, with the start of its text. The Search Index's **History** tab lists the same events, without the text |
| Search History | who searched for what, and when |
