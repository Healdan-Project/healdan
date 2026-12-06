# Logging a folder's delete and a file with no parser as info: design

- **Date:** 2026-12-06
- **Status:** proposed (Claude, 2026-12-06). The owner decides on the pull request.

**(owner)** marks what the owner decided, and **(call)** marks Claude's proposal.

## 1. Why

**(owner)** A warning means something unusual happened, and a normal event is info. A repeating warning is worth fixing
even when it's harmless: it alarms an administrator who doesn't know the project. LogicalDOC logs two more normal events
as warnings, found in a demo stack's log on 2026-12-06:

| When | What it says | How often |
| --- | --- | --- |
| A folder's delete (`HibernateFolderDAO.deleteTree`, which the Trash, the User app, the Admin app, the Classic Interface and REST all use) | "Deleted 1 folders in tree Old Drafts - 9961", "Deleted 0 folder aliases in tree …", "Deleted 0 documents in tree …", then the first line again | Four lines a delete. The owner's server's logs hold eight, from two deletes |
| A file of a kind with no parser of its own, each time its parser is looked up (`ParserFactory.getParser`): as it's stored and its pages counted, and as it's indexed | "Unable to find a specific parser for extension png" (or `jpg`, `odg`, …) | Once or more a file. A demo stack's first start logs it for each picture and drawing the demo firm files |

## 2. A file with no parser of its own is normal

**(call)** The second line reports CE's design, not a failure, so it's info:

- `getParser` answers such a file with `CatchAllParser`, CE's parser for every kind with none of its own (since 8.5.3). It
  converts the file to PDF and reads the PDF's text.
- Healdan relies on it. A LibreOffice Draw drawing (`.odg`), which LibreOffice converts, has the text of its shapes read
  this way, so a search finds it by its words. A TIFF's or HEIC's PDF conversion is what the User app's preview shows
  (`DocumentResource.preview`). The demo firm's seed makes the conversion before it indexes each file read this way
  (`DemoTimeline.readThroughConversion`).
- The line logged just before it, "No registered parser for extension png. Search for an alias.", is already info.

Avoiding the line for pictures would take a parser that reads nothing, registered for each kind of picture, and would
still leave the line for a drawing and any other kind read through its conversion. That changes what's indexed and
converted, not how it's logged, so it's left out (§5).

## 3. The changes

| File | Change |
| --- | --- |
| `logicaldoc-core/.../folder/HibernateFolderDAO.java` (upstream) | `deleteTree`'s four lines log at info. CE logs the folders' line twice, and both stay, so each edit is the level alone |
| `logicaldoc-core/.../parser/ParserFactory.java` (upstream) | `getParser`'s line for a file with no parser of its own logs at info |

The webapp's `log.xml` keeps `com.logicaldoc.core` at info, and sets no level of its own for either class or its
package, so both lines still reach `dms.log`. A refused delete ("Found undeletable documents in tree …") stays a warning,
and so does `CatchAllParser`'s "Cannot convert the file … into pdf": both are unusual.

## 4. Tests

- `NormalEventsInfoTest` (`logicaldoc-core`, Healdan's, in CI's `UPSTREAM_TESTS`): a tree's delete logs its lines at
  info and no warning; a `png`, a `jpg` and an `odg` get `CatchAllParser` and log info and no warning, and a `txt` gets
  its own parser and logs nothing; and the server's `log.xml` lets both classes' info through. Its first two tests fail
  on CE's code. Core's `LogCapture`, Healdan's, now keeps each line's level too.
- `docker/smoke-test.sh`, step 8: `dms.log` holds step 4's `smoke.png` line as info, and none as a warning. After step 9:
  it holds the Trash specs' folder deletes as info, and none as warnings.

## 5. Left as they are

- Indexing a PNG or a JPEG converts it to PDF with ImageMagick and stores the conversion, whose text is empty, as
  Healdan has no OCR. Not converting pictures that have no text would save that work and storage. It's a change of what's
  converted, for its own decision.
- `HibernateFolderDAO.applySecurityToTree` logs "Applied security to … folders in tree …" as a warning each time an
  administrator applies a folder's rights to its subfolders. It's a normal event too, but no log has shown it yet.
