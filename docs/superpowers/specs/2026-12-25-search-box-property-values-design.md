# The search box finds a custom property's value

Status: approved 2026-12-25, built.

Changed in the build: the 1,000 cap counts only the scope's kind of file, and only what the caller can read; a word
excluded with `-` or `NOT` must not be in the value, nor a whole quoted phrase or bracketed group (§5 said the operators
were dropped); inside quotes operators are text; a `/` is a plain character.

The last piece of "finding documents by custom property" (stage three of the columns-by-Class work). The earlier pieces
filter a folder's list and a search by properties, show them as columns, and let a search folder's rule name them. This
one lets the plain search box find a document by a value someone typed into a property, with no filter to build.

## 1. Why

The roadmap's anti-goal is a common lookup that needs search-building. An invoice's number lives in a property, not in
its file's name, and often not in its text (a scan). Today typing `INV-2041` in the box finds it only if the index read
those characters from the file. It should find it because the Invoice No. property says so.

## 2. What it does

In the **Documents**, **Emails** and **Docs & Emails** scopes, after the full-text hits, the search adds the documents
that have one value holding every word typed:

- **a Text or List property's value** that contains every word, in any case and any order, as Comments match today;
- **a Number property's value** equal to the number typed, when the whole query is one number (`4500` or `4500.00`
  finds 4,500.00; a grouping comma as in `4,500` is read too);
- **Comments**, as today, now in all three scopes and not the Documents scope alone, so the scopes behave alike.

Rules that follow from the rest of the feature:

- Only custom properties the install offers now (`PropertyScope.allOffered`) are looked at. A removed property's
  left-over values match nothing.
- A property matches only on a document whose Class it applies to. A value kept but hidden never finds its document.
- Every word must be in the same value. `acme INV-2041` with "acme" only in the file's text finds nothing by this
  route (the full-text index may still find it).
- Date and Person properties aren't searched: the Filters panel's range and ticks do that.

Everything else about a search stays as it is: the read check on every added document, the scope's kind of file, the
folder a search is kept within, the filters, their counts, the sort by a column, paging, and the `#` lookup.

## 3. Goals, non-goals, anti-goals

- Goal: a value saved in a property is findable by the box at once, with nothing to rebuild.
- Non-goal: ranking these matches among the full-text hits. They come after them, newest first, as Comments' do. A sort
  by a column orders everything together, as now.
- Non-goal: suggestions under the box (still matters and titles), saying on a row why it matched (the property's
  column can be added to the list), the Folders, Matters and Clients scopes, the built-in email properties, search
  folders.
- Anti-goal: finding a document through a value its reader couldn't see on it (a hidden property, an unreadable
  document).

## 4. Approaches

- **A. Ask the database, as Comments does (chosen by the owner, 2026-12-25).** A scan of `ld_document_ext` for the
  offered properties, capped, added after the index's hits. No new table, nothing to keep in step.
- B. Put the values in the full-text index. Ranked together and words could span file and property, but every change
  of a value, a Class or a property's Applies To would re-index documents, LogicalDOC's indexer would need edits, and
  an upgrade a full re-index.
- C. A search table of Healdan's own with a text index, kept current by listeners. Fast at any size; new machinery
  that can drift, for a speed problem not yet seen. It can replace A's inside later without changing what anyone sees.

## 5. How

- `healdan-core`, package `search`: `CommentsMatch` grows into one matcher for Comments and custom properties (the
  builder names it), keeping its signature's shape: the query, the tenant, the most ids, the folder and whether its
  subfolders count; newest first. It reads the value from the column the profile's type gives the property, as
  `PropertySql` does, and limits each property to its Classes through `PropertyScope` (blank Class is the Default
  Class). One query where it can be.
- The words are cut as today (`AND`, `OR`, `NOT`, quotes, brackets, `*` and a leading `+` or `-` dropped), and matched
  with `ListingSql.containing` and its escape.
- The adding of these hits moves from `DocumentsOnlySearch` up to `ExtensionFilteredSearch`, so all three scopes do it;
  each still keeps only its own kind of file (`accepts`).
- One cap for all of it, 1,000 matches checked for access, as Comments has now. At the cap the total is a floor
  ("at least"), as today.
- No Flyway script, no change to the API's shapes. `openapi.yaml`'s description of `q` says what it finds.
- No change to the web apps' code is expected.

## 6. Left to the builder

- Whether a multi-valued property stores a row per value, and so what "the same value" is for one.
- How a typed number is read and compared (integer and decimal columns; no exponent, no sign beyond a leading minus).
- Whether the scan is one statement or one per kind of value, by what the query plan shows on 50,000 documents with
  ten property rows each. Report the timing; if a search's added cost passes about half a second, stop and say so.

## 7. Tests

- Core: a Text value, a List value and a Number found; two words in one value found, split across two values not; a
  number among other words not compared as a number; a property not applying to the document's Class not found; a
  removed property not found; an unreadable document not added; emails found in Emails and not in Documents; Comments
  found in Emails; kept within a folder; the cap makes the total a floor; `%` and `_` typed are plain characters.
- API: `SearchResourceTest` cases for the three scopes, and with a property filter and a property sort on top.
- Browser: one test that types a property's value in the box and opens the document found.

## 8. Docs

- User Guide, Searching: the scopes table and a short paragraph on what words find.
- Admin manual, Settings, Properties: one sentence that Text, List and Number values are found by the search box.
- Developer Guide's API page and tests page, `healdan-api/CLAUDE.md` and `healdan-core`'s notes where they describe
  the Comments match; `docs/ROADMAP.md`'s row.

## 9. Upstream edits

None.
