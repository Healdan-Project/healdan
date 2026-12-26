---
title: Searching
weight: 1
---

The search box is in the top bar, with the scope picker joined to its left. The picker says what to search:
**Documents** unless you change it. Press `/` anywhere on the page, except while you're typing in a field or a dialog
is open, and the cursor jumps to the box.

## Scopes

| Scope | Type | Finds |
|---|---|---|
| Documents | words, or a number | documents containing them, or with a [value](#values) that matches, without emails |
| Emails | words, or a number | emails containing them, or with a [value](#values) that matches |
| Docs & Emails | words, or a number | documents and emails containing them, or with a [value](#values) that matches |
| Folders | words | folders, inside matters, whose names contain them |
| Matters | a matter number such as `998.1`, or words | the matter with that number, opened straight away; or the matters whose name or description contains the words |
| Clients | a client number or words | the matters of every client whose number or name matches |

In every scope, `#1234` goes to document 1234 (see [`#` in the Box](#in-the-box)). Your install may call matters
*projects*: the Matters scope then uses that word.

Opening an entry under **Recent** in the left pane sets the picker to that scope, as does the start page, and so does
the address of a search. A choice you make in the picker stands until one of those changes it. Nothing about your
searches is kept: the box starts empty each time you open the page, except that the address of a search puts its
words in the box.

## Values {#values}

In the **Documents**, **Emails** and **Docs & Emails** scopes, the box also finds what someone typed into a document's
properties, such as an invoice's number that isn't in its file:

- **Comments, and your firm's Text and List properties.** One value must contain every word you type, in any case and
  any order, and part of a word counts: `inv-204` finds INV-2041. With one word in Comments and the other in Invoice No,
  neither value matches.
- **A word after `-` or `NOT`** must not be in the value: `acme -draft` and `acme NOT draft` find Acme Final and not
  Acme Draft. A phrase in quotes or a group in brackets is left out whole: `acme -(draft OR final)` finds neither Acme
  Draft nor Acme Final. Type another word too, as an excluded word alone finds no value.
- **Inside quotes, `-` and `NOT` are plain text:** `"DO NOT PAY"` finds a document whose Comments say so.
- **Your firm's Number properties.** Type the number alone: `4500`, `4500.00` and `4,500` each find 4,500.00. With other
  words beside it, it isn't compared as a number. A minus in front of it is part of the number: `-12.5` finds -12.50.
- **Dates, people and Yes or No** aren't searched. Use [Filters](#filtering-by-your-firms-properties).
- **A property counts only on the Classes it applies to.** A value Healdan keeps out of sight, because the property
  doesn't apply to the document's Class, never finds it.

A value is found as soon as it's saved. Documents found this way come after those whose text matches, newest first.

**An older document can be missing** when a great many match. The search looks at the newest 1,000 matching documents or
emails that you can read, of the kinds the scope searches, and only then leaves out those your filters don't allow. When there are 1,000 or more, the count reads "More than … documents". For Comments, Text and List values, type
more of the value, or more words from it, so that fewer match. For a number, which is found only when it's all you type,
open a folder and [filter its list](#filtering-by-your-firms-properties) by the property instead. When the words are in
the names, text and tags of so many files of the kinds the scope searches that those alone fill the 10,000 hits the
server reads, it doesn't look at values at all, whichever column you sort by.

## Suggestions

After two characters, a list opens under the box with what the words match, as you type:

- **Matters** first, each as `1001.1 – Charter Dispute` with its client's name beside it, up to five;
- then **Documents** by title, each with its doc # and matter number, up to five;
- then **Search Documents for "…"**, naming the scope you're in.

Use the arrow keys to pick one and press Enter, or click it. A matter opens at its top level, a document opens at
its doc # result, and the last choice runs the search. With nothing picked, Enter runs the search as well. Esc closes
the list and leaves your words.

The list waits for a short pause in your typing, so it doesn't ask the server for every key. You only ever see what
you're allowed to read. Suggested documents come from the same index as a search (see [Full-Text
Search](#full-text-search)), so a document filed moments ago may not be suggested until the Indexer has read it, which
can be up to 30 minutes by default. Matters are suggested at once.

![The search box on the blue top bar with "lease" typed in the Documents scope and its suggestions open: the matter 1002.1 – Commercial Lease with its client Brightwell Bakeries Ltd; five documents, among them Report on Lease – Unit 4 Weir Lane.odt, # 35 · 1002.1, and Lease – Draft for Client.docx, # 4 · 1002.1; and Search Documents for "lease" at the end](suggestions.png)

## `#` in the Box {#in-the-box}

Type `#` and a doc # and press Enter to go straight to that document: `#10388`, `#10388.2` for version 2, `#10388.2.1`
for snapshot 2.1, or the doc ID as a title shows it, `#10388 v2.1`. The page is the one in [Finding a Document by Doc
#](../finding-by-doc-number/). No list of suggestions opens for a `#`, and any scope will do.

## Matter Numbers

In the **Matters** scope:

- **`998.1` and Enter** opens matter 1 of client 998, at its top level.
- **A bare number,** such as `1`, or words, lists the matters that match. Which ones a bare number matches depends on
  how your install numbers matters: if each client numbers its own matters, it lists every matter numbered 1.
- **Each matter in the list shows its client's name,** so two clients' "Leases" matters can be told apart. Click or
  press Enter on one to open it.
- **Clients** lists the matters of every client whose name or number matches, so `7` finds client 7's matters and those
  of a client called 7-Star Couriers. To see one client's matters alone, open it under **Recent › Clients** (see
  [Recent](../my-matters-and-recent-matters/#recent)).

## Results

Enter on words opens the results at `/app/search`, with your words and the scope under the heading, such as `"charter"`
*in Documents, by relevance*.

- **Documents come by relevance,** best first, with those found only by a [value](#values) after them, newest first,
  until you click a column header. A header sorts the results by that
  column, the server doing the sorting, and a second click reverses it. Every column sorts; no header is marked while
  the order is relevance. **Sort by Relevance**, in a header's menu, puts a sorted search back in that order.
- **Your firm's properties can be columns** in the Documents, Emails and Docs & Emails scopes: see
  [Your Firm's Properties as Columns](#your-firms-properties-as-columns), below.
- **The Matter column** shows the matter's number and name, for example `1001.1 – Charter Dispute`. A name too long for
  the column ends in an ellipsis, and a wider window gives the column more room. Point at it to see the whole name and
  the client, or select the document and see its details. A screen reader reads the client with the cell.
- **The count** above the list reads "6 documents". When there are more hits than the server counted, it says so,
  as "More than 10,000 documents", rather than guess. The server reads up to the first 10,000 hits of a search, and
  all of them when you sort by a column, so that is the largest number it names; a search by relevance can stop
  sooner and name a smaller one.
- **Rows load as you scroll,** 100 at a time.
- **Select a document** and its **Details** open at the right, as in a folder, with **Location** added: the folder the
  document is in, which you can click. See [Getting
  Around](../../getting-started/getting-around/#the-details-panel).
- **Folders, Matters and Clients** list what they found, without filters, in the order the search found them until
  you click a column header: **Folders** sorts by **Title** or **Matter**, **Matters** by **Matter** or **Client**, and
  **Clients** by **Client**. They have no **Sort by Relevance**: run the search again from the box for its own order.
  Open a folder or a matter with Enter or a click.
- **The address holds the search:** the scope, your words, the filters, the sort and the selected document. Back,
  Reload and a copied link all bring you to the same results.

If you can read nothing that matches, the list says "Nothing found." You only ever see what you're allowed to read.

### Your Firm's Properties as Columns

Search results can show the properties your firm added, such as an Invoice No beside each invoice. Press the **Columns**
button at the end of the headings, and click one under **Properties**, at the end of **More Columns** (see
[The List's Columns](../../getting-started/getting-around/#the-lists-columns)).

- **Every property is offered,** whatever Classes you've ticked in **Filters**. One your firm keeps to some Classes has
  their names beside it.
- **A blank cell** means the document has no value, or is of a Class that doesn't have the property: a letter among the
  invoices has no Invoice No.
- **Click its heading** to sort by it, as by any column. Documents with no value come last, whichever way you sort.
- **The filters differ.** The **Filters** panel offers a property kept to some Classes only once you tick one of them: see
  [Properties in a Search](#properties-in-a-search), below.

## Full-Text Search

Full-text search finds words inside documents, including Word, Excel and PowerPoint files, PDFs, and emails' text
and attachment names. A document's words are searchable once the server's Indexer has read it, which it does every 30
minutes unless your administrator has changed that, so a document filed a moment ago may not show up in a search by
its text yet. A `#` and its doc # finds it at once, and so does a [value](#values) saved on it.

Search keeps working while an administrator reindexes documents: each document's entry in the index is replaced as
it's done, so search goes on finding it. Only a reindex that empties a damaged index first leaves documents out, until
each is done again. An administrator can reindex a document, several selected, a folder or a matter from its
right-click menu (see [An Administrator's Items](../../getting-started/getting-around/#an-administrators-items)), and
see on the Admin app's Search Index which documents couldn't be indexed, and why.

An email's From, To, CC and Subject are part of its text, so words in them are found. Its Message-ID isn't, so the
search box doesn't find it, and nothing in the app searches by it: the email's details show its Message-ID.

## Filters

In Healdan's app, **Filters** narrow the documents a folder lists, and the documents a search finds. Press the
**Filters** button, a funnel at the right end of the list's toolbar, and the filters open at the right of the list.
Press the button again, or **Close Filters** in the panel, to put them away. The Documents, Emails and Docs & Emails
scopes have them; Folders, Matters and Clients don't.

| Filter | Options |
|---|---|
| **Edit Date** | when the file last changed (filed, or a new version saved; not a change to its properties, a rename or a move): Any Time, Today, Last 7 Days, Last 30 Days, This Year, or Between… with a **From** day and a **To** day (either can be left empty; an end date before the start date isn't applied, and the field says so) |
| **File Type** | Word, Excel, PowerPoint, PDF, Email, OpenDocument, Picture, Other |
| **Author** | the people who are an Author of documents in the folder, or among the results |
| **Class** | the classes of documents in the folder, or among the results; a document with no Class stored counts as your firm's Default Class, the one a document gets when nothing sets another |
| **Client** | in search results only: the clients of the matters the results are in, such as `1001 – Saltmarsh Shipping Ltd` |
| **Matter** | in search results only: the matters the results are in, such as `1001.1 – Charter Dispute` |

In the Filters panel, a matter shows as its number alone if you can't open its own folder, and a client if you can't
open the own folder of any of its matters. A result still names the matter it's in, so the filter's chip above the
list, or a ticked filter the panel has no count for, can show that name.

Today and the days of a range are your own: they follow your computer's time zone, as the dates in the list do. A
document saved late in the evening counts as that day's, wherever the server is.

- **Each option shows a count:** how many documents ticking it would leave, among those you can read that pass the
  other filters. Options that would leave none aren't listed, apart from any you've already ticked.
- **Ticking several options in one list** keeps documents that match any of them, such as Word or PDF. Filters of
  different lists apply together, such as Word or PDF *and* by Priya Nair.
- **Chips** above the list name every filter in use, such as "File Type: Word, PDF", each with a **×** that drops it,
  and **Clear All** drops them all. A filter that no option in the panel offers any more still has its chip, so a
  filter can never leave a document out of sight without saying so.
- **The button's badge** counts the filters in use, even while the panel is closed. The count above the list then
  reads "3 of 7 documents" in a folder: the documents that pass, of all the folder's documents you can read. In a
  search it's the number of results that pass.
- **In a search, the counts can come from the most relevant matches only.** Counting every hit of a search with a great
  many would be slow, so the panel counts the best-ranked results you can read and says "Counts from the most relevant
  matches". A filter you've ticked that none of those counted is still listed, without a count, so it can be unticked.
- **A search's filters look among its first 10,000 hits,** the most the server reads, so a filter on a search with
  more hits than that can leave some out.
- **Filters list documents, not folders,** so a folder's own folders are left out while a filter is in use.
- **Clicking a document** while the filters are open puts the panel away to make room for that document's own
  panel. The filters stay set, and the button brings the panel back.
- **The filters are in the page's address,** so Back, bookmarks and a copied link keep them.

![Search results for "lease" in Documents, by relevance, with Filters open at the right and the File Type filter set to Word and PDF: the toolbar's icons, the Filters funnel pressed with its badge, 1, the chip "File Type: Word, PDF" above eight documents with their doc #s, versions, matters, authors and Edit Dates, such as # 48 on 22 Nov 2026 and # 62 on 3 Dec 2026, where long titles, the matters 1002.1 – Commercial Lease and 1003.1 – Series A Investment and the authors' names end in an ellipsis, and the Columns button at the end of the headings; and the filters' groups, with File Type counts of Word 5 and PDF 3, then Author](results-filters.png)

### Filtering by Your Firm's Properties

The Filters panel ends with **Properties**: a row for each property your firm added that the list can be filtered by.
Which ones it offers goes by Class (see
[Properties for Some Classes](../../working-with-matters/properties/#properties-for-some-classes)):

- **In a folder,** the properties that apply to the folder's Class, whether or not they're columns in the list.
- **In a search,** the properties that apply to every Class, and those of each Class you tick under **Class**. See
  [Properties in a Search](#properties-in-a-search), below.

Click a row to open it, and again to close it. How it filters depends on the kind of property:

| Kind | How it filters |
|---|---|
| List, such as a Supplier | tick any of the values the documents have, or **None** for documents with no value |
| Person | tick any of the people, or **None** |
| Yes or No | tick **Yes**, **No** or **None** |
| Text, such as an Invoice No | type part of the value, in capitals or not: `0042` finds INV-0042 |
| Number | **At Least**, **At Most** or both; a number equal to either end counts |
| Date | a **From** day, a **To** day or both; both days count |

- **Ticks apply at once,** each option showing its count as the other filters' do. Text and numbers apply when you stop
  typing, or press Enter. An **At Most** below **At Least** isn't applied, and the field says so.
- **A closed row says what's set,** such as "Northgate Paper +2" for three ticks, and the filter has a chip above the
  list, such as "Supplier: Northgate Paper". When you open the panel again, the rows with a filter are open.
- **Up to ten properties can filter at once.** With ten set, the panel says so, and any other row you open says
  "Remove another property's filter to use this one" in place of its filter.
- **A document of another Class that doesn't have the property** counts as having no value, even if Healdan keeps one out
  of sight for it. That value is never found or counted.
- **These filters stay in the address** as the others do. In a folder that doesn't offer one of the properties, its filter
  is left out, and the list shows as if it weren't there.
- **Search folders don't offer them,** nor does a search in the Folders, Matters or Clients scope, which has no filters.
- **A few old properties have no row:** those with an old-style name, and those marked hidden in LogicalDOC's
  old editor. They can't be columns either.

### Properties in a Search

A search finds documents of many Classes, so you say whose properties to filter by. To find one supplier's invoices among
everything that mentions "paper", search for `paper`, open **Filters**, tick **Invoices** under **Class**, then open
**Supplier** under **Properties** and tick the supplier.

- **The columns don't follow the ticks:** the **Columns** panel offers every property, whatever you tick here.
- **With no Class ticked,** the panel offers only the properties that apply to every Class. If your firm keeps any
  property to some Classes, a line there says "Tick a Class to filter by its properties."
- **With two or more Classes ticked,** it offers the properties of them all, and a property kept to some Classes has their
  names beside its own. A filter on a value of a property that only one of the ticked Classes has keeps that Class's documents
  alone; **None** keeps the other Classes' documents as well, as they have no value of it.
- **Tick both Classes first** if you want the properties of two. Once you filter by a value of an Invoices property, a
  Class without that property has no documents left to count, so it's no longer listed under **Class**.
- **Untick a Class** and the filters on its own properties stop applying, and their chips go. Tick the Class again and
  they come back, unless you changed another filter in between, which drops them.
- **If Healdan can't get the properties,** the search runs without your filters on them, and a line above the list says
  "The filters by property aren't applied, as the properties aren't available right now." The filters stay in the
  address, and apply again once Healdan can get the properties.
