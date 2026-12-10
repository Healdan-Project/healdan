---
title: Server Log
weight: 2
---

**Server Log**, under **Monitoring** in [the Admin app](../../the-admin-app/)'s left pane, at `/admin/server-log`,
shows the server's log files: the main log, `dms.log`, and the logs some of LogicalDOC's tasks write, in
`repository/logs/` in the repository volume. It reads the files as LogicalDOC writes them, so it holds what they hold.
It doesn't show the container's own output, such as the start-up tool's messages before the server starts, which
`docker compose logs app` has: see the Install manual's [Troubleshooting](../../../install/troubleshooting/).

It has two tabs: **Log**, the log's lines, which it opens on, and **Detail Levels**, where a part of the server is
made to log more while you chase a fault (see [Detail Levels](#detail-levels)). The tab that's open is in the page's
address, as `/admin/server-log?tab=levels`. While **Detail Levels** is open, the log isn't read, and **Pause**,
**Follow** and **Download** aren't shown. Back on **Log**, the lines you'd read are still there, at the place you left,
and a log you were following is followed again.

## Choosing a Log

The **Log** menu has **Main Log** first, then each other log that holds anything, A to Z by the name the menu gives
it: a LogicalDOC task's log under the task's name, such as **Indexer**, and any other under its name in the server's
logging configuration. A task such as the Indexer writes to its own log, not to the main log.

A log is its current file and the older files it rolled over to, read as one. As Healdan ships, the main log starts a
new file once it reaches 5 MB and keeps the five before it, so it holds about 30 MB: lines older than that are gone
from the server.

The page's address keeps the log, the level and the search, as in `/admin/server-log?log=DMS`, so a reload or a copied
link shows the same, and the [Errors](../errors/) screen's **Show in Server Log** opens it this way. An address that
names a log the server doesn't have says so, as in "The server has no log called Archive. Pick one from the Log menu."

## Reading It

The entries show in a box of their own, the oldest at the top and the newest at the bottom. Each shows its time, to the
second, in your browser's time zone, with its day for one before today; its level in words, such as **Warn** or
**Error**; its source, the class and line of code that logged it, such as `Mover:322`, whose whole name shows when you
point at it; and its message, with the lines that follow it, such as a stack trace, under it. A line that starts no
entry, as the rest of a stack can be, shows indented, on its own. A few logs write no source, or neither a level nor
a source: their entries show the time, the level and the message, or the time and the message alone. A line longer
than 10,000 characters is cut there: **Download** has it whole.

Above the box:

- **Level:** **Everything**, which the page starts on, **Warnings and Errors**, or **Errors**. Lines that start no
  entry, such as those at the very start of the oldest file, and the entries of a log that writes no level, show only
  under Everything.
- **Search the Log** keeps the entries whose message, source or following lines hold what you type, in any case. It
  looks through the lines as the page shows them, where a user name and password written in a URL have been cut (see
  [below](#a-user-name-and-password-in-a-url)), and through a source by its whole name, such as
  `com.logicaldoc.healdan.preview`. The box follows once you pause typing.

Choosing another log, level or search starts again from the newest entries. With a level or a search, each read looks
through only so much of the log, about 5 MB, so it can find few entries, or none. The page then goes on back by
itself, a few reads in a row, and then waits for **Show Earlier**. So "No lines match these filters in what was read."
means only that, until the page says it has reached the start of the log.

## Following It Live

The Server Log opens on the log's newest entries, following it, as **Following Live** beside the search says. It asks
for new entries every 3 seconds, and adds them at the bottom as they're written, asking again at once while it has more
to catch up on. It asks only while the page is showing: not while its tab is hidden, and it asks at once when you come
back. **Pause** stops it: the page then says **Paused**, and the button becomes **Follow**, which asks at once from
where it stopped and takes the box back to the newest entries.

At the bottom, the box keeps to the newest entries as they come. Scrolled further up, the entry you're reading stays
where it is, whatever comes, and nothing takes the focus.

The page holds 1,000 entries at most. While you're at the bottom, the oldest go as new ones come, and **Show Earlier**
reads them again. While you're reading further up, it pauses following instead, so the lines you're reading stay, and
says "Following paused, so the earlier lines stay. Follow goes back to the newest." Going back past 1,000 entries with
Show Earlier pauses it the same way, leaving out the newest, which **Follow** reads again. Choosing another log, level
or search after such a pause follows again; a pause you chose stays.

If a read of the new entries fails, the page keeps what it shows and says "Couldn't read the newest lines, so this shows
what was read last. Healdan keeps trying.", and it does, waiting twice as long after each read that fails, up to a
minute, and every 3 seconds again once one is answered. Should the server no longer know the log, or the place it was
read to, following stops, and the page says "The server no longer knows this log, or the place it was read to, so
following has stopped. Follow starts again from the newest lines."

When the log rolls over to a new file while you're following it, the page says "The log rolled over to a new file, so
this starts again at its top. Show Earlier reads the lines before it.", and carries on from the start of the new file.
What was written to the older file in the meantime is there when you go back. The note goes once it's no longer so:
when Show Earlier reads the lines before it, when you press **Follow**, or when the new file's first entries leave the
page.

## Going Back

Scroll to the top of the box, or press **Show Earlier** there, to read earlier entries, back through the older files.
Your place in the box is kept as they come. A read that finds few entries goes on back by itself a few times, as with a
level or a search, then waits for Show Earlier again. At the start of the oldest file, the box says "This is the start
of the log: it holds nothing older.", and takes the focus Show Earlier had. If a read of earlier entries fails, it
says "Couldn't read the earlier lines.", and Show Earlier tries again.

## Download

**Download**, beside **Pause** or **Follow**, saves a zip of the log's files as they are on the server, its current
file and the older ones, each under its own name. The zip is named after the log's file and the time it was made, in
UTC, such as `dms-20261122-104107.zip`. Downloading a log isn't recorded.

**Download** first asks Healdan for the logs, and only then downloads the file, so a refusal is said on the page,
under the **Log**, **Level** and **Search the Log** fields, as is one Healdan answers in the file's place; should your
session have ended, or you no longer be an administrator, the Admin app says so in place of the screen. Firefox
doesn't tell the page that Healdan answered in the file's place, so there nothing is saved and the page says nothing
of it: try again, or reload the page, which asks you to sign in if you've been signed out.

For a zip of the logs with the server's settings and environment, for whoever helps you with a problem, use
**Download the logs** on the Classic Interface's
[System Information](../../system/system-information/#downloading-the-logs), and for the server's details alone,
About's [Download as a Report](../../system/system-information/#download-as-a-report).

## A User Name and Password in a URL

As on the Errors screen, a URL written plainly in a line shows without the user name and password written before its
host: `https://user:password@host` shows as `https://host`, and the search finds what shows. Not every way of writing
one is recognised, so take a line as holding what the server logged: see
[A User Name and Password in a URL](../errors/#a-user-name-and-password-in-a-url) for what isn't. The files themselves
aren't changed, so **Download** has them as the server wrote them.

## Detail Levels

Each part of the server writes to the log at a level: **Error**, **Warning**, **Info**, **Debug** or **Trace**, from
the fewest lines to the most. Each part is a Java package or class, named as the server's logging names it, such as
`com.logicaldoc.healdan.signin`, and the parts inside a package follow it unless they're set themselves. As Healdan
ships, most parts write at Info.

The **Detail Levels** tab lists only the parts whose level was changed here, by name, each with its level, **Shipped
As**, the level it had before, which **Reset** puts back, and **Reset**. "Not known" there means Healdan couldn't read
the server's logging settings or its logging file. With none changed, it says "Every part of the server is at the level it shipped with."
The tab's name counts the parts changed, as **Detail Levels (2 Changed)**, so one left on is seen whichever tab is
open.

- **Add a Part…** takes the part's name, with Healdan's own packages listed under the field, each filling it at a press,
  and its level, **Debug** to begin with. The name is a package's or a class's: names of letters and digits joined by
  dots, at most 245 characters; an inner class's `$` is taken. A name with no dot, such as `org` or `com`, covers too
  much of the server for **Debug** or **Trace**, which the dialog says before **Add**: name a narrower part, such as
  `org.apache.solr`. Such a name can still be set to **Error**, **Warning** or **Info**. **Add** sets it, and the part
  joins the list. Adding a part that's listed already changes its level; at the level it has, it says the part was
  already at it, and nothing is recorded.
- **The level** beside a part changes it as soon as you choose another, and says so, as
  "com.logicaldoc.healdan.signin is now at Trace."
- **Reset** puts the part back at the level it shipped with, and it leaves the list.

While a change is on its way, every part's level, **Reset** and **Add a Part…** wait for it.

A change applies at once, to every line written from then on, and lasts across restarts until it's reset. Nothing can
be set quieter than Error, so the [Errors](../errors/) screen always hears of a part's errors, and the server as a
whole (its root) can't be set here. A level set here is kept by Healdan, not in the server's logging file, so the
Classic Interface's **Log** tab neither shows it nor changes it, and setting a level there doesn't undo one set here.

Debug and Trace write far more to the log, and can slow the server: the log rolls over sooner, so its older lines go
sooner (see [Choosing a Log](#choosing-a-log)). Reset each part when you're done.

{{< callout type="warning" >}}
A more detailed level can put your firm's own words in the log. At Debug, LogicalDOC's search
(`com.logicaldoc.core.searchengine`) writes the words of every search, its fillers (`com.logicaldoc.core.filler`)
part of a document's text, and its data layer the text of every query; at Info, the search index (`org.apache.solr`)
writes each query. The log stays in the server's logs volume, in its backups and in any log you send for help, until
it rolls over. The parts held back below are held for credentials alone, not for such content.
{{< /callout >}}

### Parts That Would Write a Secret

Some parts can't be set to Debug or Trace, and a few not to Trace, as they would then write passwords, session IDs or
tickets to the log or the server's output: LogicalDOC's sending of email, which writes the mail server's password,
the parts that write the session ID a sign-in opens or a download link's or password reset's ticket, Spring Security's
and CXF's request lines and headers, the libraries that write each request's headers or cookies or every value an SQL
statement sends or reads, Hibernate's core (`org.hibernate.orm.core`), whose list of the records it saves shows every
field, password hashes included, and the AWS SDK's signing of storage requests, which can show a security token. Setting one of them is refused, in a sentence that names the part and why, as
"com.logicaldoc.core.communication.EMailSender can't be set more detailed than Info: beyond Info it writes the mail
server's password to the server's log or output.", and nothing changes.

A package above one of them, such as `com.logicaldoc.core` at Debug, can be set: the part inside it then stays at the
level it shipped with, while the rest of the package follows. A part that a later Healdan adds to this list, set here
before, is left as it shipped at the next start, and the list shows it with "Not in effect" and the reason under its
name until you reset it or choose a level it takes. The list is what Healdan's makers found by reading the server's code
and its libraries: it isn't a proof that no other part writes a secret at Debug, so reset each part when you're done.

### What Healdan Records

Each change is recorded in the [Audit Trail](../audit-trail/), among its **Administration** rows: "Changed a part's
detail level" and "Reset a part's detail level", aimed at the part by its name, with its level before and after. A
level chosen again that the part has already isn't recorded.
