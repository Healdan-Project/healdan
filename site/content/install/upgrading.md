---
title: Upgrading
weight: 9
---

{{< callout type="info" >}}
These docs describe Healdan as it is on its `master` branch. If your server runs an older build, some pages may
describe features or settings it doesn't have yet.
{{< /callout >}}

{{< callout type="warning" >}}
**Since December 2026, the Classic Interface, LogicalDOC's own screens, is gone, for administrators too.** Its
addresses answer `404`, Restart is done on the host, and what only it did, such as notes, goes with it. See
[The Classic Interface, Gone](#the-classic-interface-gone) before you upgrade.
{{< /callout >}}

{{< callout type="warning" >}}
**Since December 2026, WebDAV drives, CMIS clients, scripts written for LogicalDOC's REST web services and links that
signed in anonymously stop working.** See
[WebDAV, CMIS and LogicalDOC's Web Services, Gone](#webdav-cmis-and-logicaldocs-web-services-gone) before you
upgrade.
{{< /callout >}}

{{< callout type="warning" >}}
**An install still on MariaDB** moves its data to PostgreSQL before it upgrades: see
[Moving from MariaDB to PostgreSQL](../moving-from-mariadb/), which says how to tell, and which older version moves it.
Upgrading as below without moving stops as the app starts, and changes nothing.
{{< /callout >}}

[Back up](../backup-and-restore/) first. Then, from the folder you cloned Healdan into, fetch the new version:

```bash
git pull
```

If [Changes to LogicalDOC's Tables](#changes-to-logicaldocs-tables) lists one your database doesn't have yet, make
it now. Then fetch the Tomcat image the new version is built on, which brings its Java, and build and start it:

```bash
docker pull tomcat:11.0.29-jre25-temurin
docker compose up -d --build
```

If Compose spends longer than usual on the build, see
[A Source Build Takes Longer Than Usual](../troubleshooting/#a-source-build-takes-longer-than-usual).

To update PostgreSQL to the newest release of its version, 18, too, run `docker compose pull --ignore-buildable`
before that. A plain `docker compose pull` fails, because the app's image is built here and can't be pulled. A new
major version of PostgreSQL is another matter: see
[Moving to a New PostgreSQL Major Version](#moving-to-a-new-postgresql-major-version).

## What an Upgrade Changes

- **Your data stays.** The volumes are kept.
- **New default settings are added** to your `context.properties` when the app starts. Values you already have
  aren't changed, apart from five kinds:
  - the release number and copyright years (`product.release` and `product.year`), which the new image updates;
  - a setting still holding an older image's default that the new image replaces. If you changed it yourself, your
    value stays. So far that's `cachecontrol`, which tells browsers how long to keep Healdan's files;
  - non-breaking spaces in the Content-Security-Policy (`security.csp`), which tells browsers what Healdan's pages
    may load. They become ordinary spaces, in a policy you changed too, and the rest of it stays. Until November
    2026 the default had one after `object-src`, so browsers ignored that part of the policy, and their consoles
    showed "Unrecognized Content-Security-Policy directive";
  - `store`, which says what keeps the documents' files. Healdan sets it to its own storage on every start, whatever
    the file holds, so changing it yourself does nothing. Until November 2026 it was LogicalDOC's. The first start
    after the upgrade that changes it moves nothing: the files stay in the repository volume, where Healdan's
    storage reads them. Healdan sets three more on every start the same way: `jdbc.driver`, `jdbc.dbms` and
    `hibernate.dialect`, which name PostgreSQL;
  - the switches for WebDAV, CMIS, LogicalDOC's web services, anonymous sign-in and geolocation, which Healdan turns
    off on every start, and the events LogicalDOC's history records, which it sets to all. See
    [Settings Healdan Sets at Every Start](../../admin/system/webdav-cmis-and-web-services/#settings-healdan-sets-at-every-start).
- **Browsers load the new interface** the next time they open Healdan. A tab left open during the upgrade keeps the
  old one until it's reloaded.
- **The User app arrives,** Healdan's browser app at `/app/`. Signing in lands there from now on, by password or
  through a provider, and a link into the app followed while signed out comes back to that page after signing in.
- **Healdan's own sign-in page arrives,** at `/signin/`, in place of LogicalDOC's. Every way into Healdan comes to
  it, and a bookmark of `login.jsp` still works: it redirects there, and signing in lands where it always did. It
  has no **Remember me** and no language picker, so what people saved with Remember me in their browsers is no
  longer used, and nothing needs clearing. **Forgot Your Password?** replaces **Lost your password?**: it emails a
  link to choose a new password instead of a new password, and it needs `LOGICALDOC_PUBLIC_URL` and outgoing email
  (see [Configuration](../configuration/#forgot-your-password)). LogicalDOC's `/pswrecovery` and the old sign-in
  page's own services (`/login/login`, `/login/security` and `/login/info`) answer `404`. A reset link is a new table of
  Healdan's own, `hd_password_reset`, which the first start makes.
- **Healdan's own tables are upgraded** when the app starts. If an upgrade step fails, PostgreSQL undoes it, and the
  app stops instead of running on a half-upgraded database, and the log says which step failed. See
  [Troubleshooting](../troubleshooting/).
- **LogicalDOC's tables aren't.** A change to them is made by hand, before the new version's first start: see
  [Changes to LogicalDOC's Tables](#changes-to-logicaldocs-tables). If one is missing, the app stops as it starts,
  and its log names the tables and columns the database lacks.

## The Classic Interface, Gone

Since December 2026, Healdan has no Classic Interface, LogicalDOC's own screens, which only administrators could open
by then. The User app and the Admin app do what administrators did there, and nothing of it is installed with
Healdan, with no setting to bring it back. From the first start after the upgrade:

- **Its addresses answer `404`,** signed in or not, administrators included: its services, the data its screens
  read, its pages' files and the setup wizard's `/setup`. A Classic Interface page left open during the upgrade gets
  `404`s from its next call, and reloading it opens the User app.
- **`/frontend.jsp` opens the User app,** for everyone, so a bookmark of it still lands somewhere. Someone signed out
  signs in first. `/mobile.jsp` and `/mobile/` do the same.
- **Old links still work.** A link to a document or a folder from the Classic Interface, such as a **Permalink**
  someone sent, or the Outlook pane's link to a filed email, opens it in the User app, at its doc #, as before.
- **Start In is gone.** Signing in lands everyone in the User app, administrators too. An install that had it set to
  the Classic Interface keeps the setting, `ui.start`, which nothing reads.
- **Restart is done on the host.** The apps have no **Restart**: from the folder with Healdan's `compose.yaml`, run
  `docker compose restart app`. An existing configuration volume keeps a line for the old restart script in its
  `allowed-commands.txt`, which is harmless, and nothing needs doing about it.
- **LogicalDOC's form sign-in address, `/j_spring_security_check`, answers `404`.** People sign in on Healdan's
  sign-in page, and scripts through Healdan's [API](../../developer/api/).
- **What only the Classic Interface did goes with it,** such as notes, messages, tags, shared links, sending a document
  by email from the server, making a lock, read-only accounts and its reports. [Known
  Limitations](../known-limitations/#not-in-healdan) lists what people might look for.

Tell your administrators before you upgrade. Nothing changes in the database, so there's nothing to do by hand.

## WebDAV, CMIS and LogicalDOC's Web Services, Gone

Since December 2026, Healdan has no WebDAV, no CMIS and none of LogicalDOC's web services, with no setting to bring
them back. From the first start after the upgrade:

- **WebDAV drives stop working.** A drive mapped or mounted from `/webdav` finds nothing there. People edit documents
  in Word, Excel, PowerPoint and LibreOffice through the [Healdan Helper](../office-integration/), and browse and
  upload in the User app.
- **CMIS clients stop working,** at `/service/cmis`.
- **Scripts and programs written for LogicalDOC's REST web services stop working,** under `/services/rest`, however
  they signed in: a password, a LogicalDOC API key or a session. Write them again for Healdan's
  [API](../../developer/api/).
- **Links that signed in anonymously go to the sign-in page.** Healdan turns LogicalDOC's anonymous sign-in off at every
  start. Shared links went later, with the Classic Interface: see
  [The Classic Interface, Gone](#the-classic-interface-gone).
- **Nobody reads or writes notes on documents,** as the REST web services were the last way to, but for the Classic
  Interface, which went later too.

Every address under `/webdav`, `/service/cmis` and `/services` answers `404`, signed in or not, without asking for a
password. Tell the people who use them before you upgrade. Nothing changes in the database, so there's nothing to do
by hand. [WebDAV, CMIS and Web Services](../../admin/system/webdav-cmis-and-web-services/) says what to use instead,
and which of LogicalDOC's settings Healdan sets at every start.

## The Build Needs AVX2, Since the User App

Healdan's build has needed AVX2 on an x86-64 processor (the x86-64-v3 level) since the User app arrived, in November
2026. A server whose processor offers less, as a virtual machine with its hypervisor's default processor type often
does, builds as before until then, and then stops while building `healdan-web` with "Illegal instruction". The app
that was running keeps running. [The Build Stops with "Illegal
Instruction"](../troubleshooting/#the-build-stops-with-illegal-instruction) says how to check the processor, and
what to change.

## Getting a Newer Java

Healdan's image is built on Tomcat's, which brings Java. Each version of Healdan names the image of one Tomcat
version, the one in the commands on this page. While that's Tomcat's newest version, Docker Hub rebuilds its image
on each new release of Java, but `docker compose up -d --build` on its own reuses the copy of the image your server
already has, so it doesn't bring a newer Java. That's why an upgrade pulls Tomcat's image first. To get a newer Java
without changing your version of Healdan, run the same two commands without `git pull`. The build reuses what it
already made for Healdan itself:

```bash
docker pull tomcat:11.0.29-jre25-temurin
docker compose up -d --build
```

Once a newer version of Tomcat is out, the older one's image isn't rebuilt, so pulling it again brings no newer Java.
A later fix to Java then comes with a version of Healdan that names a newer Tomcat image, so upgrade to it as at the
top of this page.

If `.env` sets `LOGICALDOC_IMAGE` to a published image, your server doesn't build Healdan. Run `docker compose pull`
and `docker compose up -d` instead, as `--build` would store a build of your checkout under the published name.

To see which Java the app runs:

```bash
docker compose exec app java -version
```

### The Base64 Option in `.env` {#cve-2026-114938-java4shell}

In November 2026 this page suggested adding `-XX:-UseBASE64Intrinsics` to `CATALINA_OPTS` in `.env`, to turn off
the part of Java that CVE-2026-114938 ("Java4Shell") affects until Tomcat's image had the fix. Builds of Healdan
from 21 November 2026 have it. If you added the option, take it out of `.env` once `java -version` shows 25.0.5.1 or
later, and run `docker compose up -d`. It does no harm left in, but Java decodes Base64 more slowly with it.

## Moving to a New PostgreSQL Major Version

Healdan's `compose.yaml` names PostgreSQL's major version, `postgres:18`, and
`docker compose pull --ignore-buildable` brings only that version's newest release. A new major version, such as 19,
can't open an older one's data. So when a new version of Healdan names a newer one, the database moves across by a
dump and a restore, never by the change of image alone: the new PostgreSQL would start on an empty database, and
Healdan would refuse to start on that beside your documents.

PostgreSQL's image keeps each major version's data in a folder of its own in the `db` service's volume, such as
`/var/lib/postgresql/18/docker` for 18. So the new version starts on a new, empty folder, and the old one stays as it
was, beside it, until you remove it. Run these from the folder with Healdan's `compose.yaml`.

{{% steps %}}

### Back Up the Database, and Take the Stack Down

```bash
docker compose stop app
docker compose exec -T db sh -c 'pg_dump -U postgres -Fc "$HEALDAN_DB_NAME"' > logicaldoc-db.dump
docker compose down
```

That's [Backup and Restore](../backup-and-restore/)'s database backup, with the app left stopped. If you haven't
backed up the files lately, do that too.

### Fetch the New Version

```bash
git pull
docker pull tomcat:11.0.29-jre25-temurin
docker compose build
```

### Start the New Database

```bash
docker compose up -d db
```

Wait until `docker compose ps` shows it healthy. Its first start makes the app's role and an empty database, in the
new version's folder.

### Load the Database

```bash
docker compose exec -T db sh -c 'pg_restore -U "$HEALDAN_DB_USER" -d "$HEALDAN_DB_NAME" --no-owner --exit-on-error --single-transaction' < logicaldoc-db.dump
```

It prints nothing when it works, as in [Restoring onto a Fresh Stack](../backup-and-restore/#restoring-onto-a-fresh-stack).

### Start Everything

```bash
docker compose up -d
```

### Remove the Old Version's Data

When Healdan has run well on the new version for a while, and a backup of it works, remove the old version's folder.
First see which folders there are, and which version the database runs:

```bash
docker compose exec db ls /var/lib/postgresql
docker compose exec db psql -U postgres -Atc 'show server_version'
```

The first lists a folder for each major version the volume has held, such as `18  19`. The second prints the
version that runs, in the form `18.4 (Debian 18.4-1.pgdg13+1)`: the number before the first dot names the live
database's folder, `18` there, and after a move to 19 it begins `19.`. Only when the list shows two folders,
remove the one that isn't the running version's, here 18's:

```bash
docker compose exec db rm -rf /var/lib/postgresql/18
```

Never remove the folder of the version that runs: that deletes the database.

{{% /steps %}}

## Changes to LogicalDOC's Tables

Healdan upgrades its own tables when it starts, but never LogicalDOC's. So when a new version needs a change to them,
run its SQL by hand, after the backup and before the new version's first start. If you don't, the app stops as it
starts, before anyone can sign in, and its log says what the database lacks, such as
`LogicalDOC's tables lack what this version needs: table ld_tenant lacks columns …`. Each change has a check that shows
whether your database has it, as one made by a version that already had the change does. Its SQL leaves alone what
the database already has, so it's safe to run again.

Run the commands from the folder with Healdan's `compose.yaml`. Stop the app and start the database first, so a
change doesn't have to wait for the app to let go of the table:

```bash
docker compose stop app
docker compose up -d db
```

Each change gives its SQL to `psql`, PostgreSQL's own client, in the `db` service's container, signed in as the
app's role, whose tables they are. If `DB_HOST` points at a PostgreSQL of your own (see
[Supported Databases](../what-runs/#supported-databases)), run each change's SQL there instead, in Healdan's
database, as that role. The stack's `db` then holds none of Healdan's tables, so a check there prints `0`, and a
change to one of its tables fails with `relation … does not exist`. The Document Locks change below would make its
table there without a word, so check you're on the right server.

Every change is listed here, the newest first. A database has the ones its first version already had: a new install's
was made by its first start, and one moved from MariaDB by the move, which makes the tables as a new install of its
version has them. An install still on MariaDB makes those it lacks before it moves: see
[Changes to LogicalDOC's Tables Before That Version](../moving-from-mariadb/#changes-to-logicaldocs-tables-before-that-version).

### Document Locks (December 2026)

LogicalDOC adds a table, `ld_document_lock`, for locks that several servers can share. Healdan runs on one server and
puts nothing in it, but the app checks for it as it starts. A database first made by an older version lacks it, and
so does one moved from MariaDB. Without it, the app's log says
`LogicalDOC's tables lack what this version needs: table ld_document_lock is missing`.

Check whether the database has it:

```bash
docker compose exec -T db sh -c 'psql -At -U "$HEALDAN_DB_USER" -d "$HEALDAN_DB_NAME"' <<'CHECK'
select count(*) from information_schema.tables where table_schema = current_schema() and table_name = 'ld_document_lock';
CHECK
```

`1` means it's there, and there's nothing to do. `0` means it's missing, so make it:

```bash
docker compose exec -T db sh -c 'psql -v ON_ERROR_STOP=1 -U "$HEALDAN_DB_USER" -d "$HEALDAN_DB_NAME"' <<'SQL'
create table if not exists ld_document_lock (
  ld_docid bigint not null,
  ld_owner varchar(100) not null,
  ld_expires bigint default 0 not null,
  ld_fence bigint default 0 not null,
  primary key (ld_docid)
);
SQL
```

It prints `CREATE TABLE`. The check then prints `1`.

### If the App Has Already Stopped

If the new version has already tried to start without a change, it stopped, and its log says what the database
lacks. Docker starts it again and again until it's there. Make the change the same way, the app stopped first, then
start it again:

```bash
docker compose start app
```

## The First Start on Healdan's Storage

The upgrade that brings [storage backends](../../admin/storage-backends/) switches the `store` setting to Healdan's
own storage, as above. Its first start does a few things once:

- **It records every file already in the repository,** with its size and its document's Store, so that Healdan knows
  where each file is. This adds to that start's time on a large repository: on the tests' database it recorded about
  9,450 small files a second, so 100,000 files took about 11 seconds. Your server will differ, so take that as a rough
  guide. A start that's stopped part-way records the rest at the next.
- **It writes a marker, `.healdan-backend`,** in Original's folder, `/opt/logicaldoc/repository/docs`. If that folder
  has neither a marker nor any file while the database has documents, as when a [host folder](../host-folders/)
  didn't mount, the app stops instead of marking an empty folder: see [Troubleshooting](../troubleshooting/).
- **Healdan's own storage screens take the place of LogicalDOC's Stores screen:** the Admin app's **Backends** and
  **Stores**. LogicalDOC's screen went with the [Classic Interface](#the-classic-interface-gone).
- **Nothing moves.** Every Store stays on Original, the repository's own folder, until you give it another backend.

## Presentations and Spreadsheets Whose Text Wasn't Read

Until November 2026, Healdan couldn't read the text of PowerPoint presentations (`.pptx`, `.ppsx`), older Excel
workbooks (`.xls`, `.xlt`), or newer ones (`.xlsx`, `.xlsm`) with a cell in a format such as Excel's Accounting.
Unless **Ignore content error** was on (see below), a full-text search didn't find them at all, not even by their
names, and only a search by their properties did. The log showed
`NoClassDefFoundError: com/zaxxer/sparsebits/SparseBitSet` at each run of the Indexer.

After the upgrade, the Indexer reads them at its next run, as it kept trying them, unless one of two settings on
[Search and Indexing](../../admin/system/search-and-indexing/) was on:

- **On error, mark unindexable** gave up on them, and set them to Skip, which stays: nothing in Healdan marks a
  document to be indexed again.
- **Ignore content error** indexed them without their text, so a full-text search found them by their names but not
  their words. A [reindex](../../admin/system/search-and-indexing/#indexing-again) has them read.

## Words Indexed Under a Wrong Stem

Until November 2026, LogicalDOC's code that cuts a word down to its stem for the full-text index (so that "leases"
finds "lease") kept one working copy per language, which every thread that indexed or searched used at once. Two
threads using it together could confuse each other. The Indexer, which works on two documents at a time, could
store a word under the wrong stem or fail a document, and a search that ran while another did could answer
with no hits. A search from the User app, which asks for its list and its Filters' counts together, met this most
often.

The fix gives each thread its own copy, so no new damage is done. Documents indexed before it may hold a few words
under a wrong stem, and a search for those words won't find them. If **On error, mark unindexable** was on (see
[above](#presentations-and-spreadsheets-whose-text-wasnt-read)), a document the fault made fail was set to Skip, and
isn't in the index at all, which nothing in Healdan undoes. After the upgrade, rebuild the index once: on the Admin
app's Search Index, choose **Reindex…**, then **Everything**, and leave **Empty the Index First** unticked. It indexes
every document again straight through, without waiting for the Indexer's runs, and each one's new entry replaces its
old. See [Indexing Again](../../admin/system/search-and-indexing/#indexing-again).

- Searches keep working meanwhile, but until the reindex has reached a document, a search may still miss it. Choose
  a quiet time. The Search Index shows how far it has got. **Empty the Index First** isn't needed, and makes searches
  find less than they should for longer.
- The reindex reads each file again. On a Store kept on an S3 backend, every file is read back from its bucket, which
  costs the bucket's downloads and fills and turns over the [read cache](../../admin/storage-backends/).

Rebuilding the index doesn't change the User app's **Edit Date**, which is when a document's file last changed.

## Emails Filed Before the Outlook Add-in

The upgrade that brings [Filing Email from Outlook](../../user/office/filing-email/) also starts keeping each email's
Message-ID, which is how Healdan knows that a matter already holds a message. The emails already in Healdan get
theirs in the background:

- **A minute after the app starts,** Healdan reads the emails already filed, 50 at a time with a second's pause
  between batches, in the order they were filed. A restart carries on where it stopped. Until it has read an email,
  that email doesn't count when the same message is filed into its matter again, and the Outlook pane doesn't show it
  as filed.
- **Emails already filed twice in one matter** stay as they are. Once both are read, a folder move, merge, copy or
  restore that would bring the two copies into a matter together is refused, saying the message is already there.
  Delete one copy, or move it to another matter, first.
- **To see whether it has finished,** look for `email.index` in Healdan's `hd_setting` table. Run this from the
  folder with Healdan's `compose.yaml`:

  ```bash
  echo "select name, value from hd_setting where name like 'email.index%'" | docker compose exec -T db sh -c 'psql -U "$HEALDAN_DB_USER" -d "$HEALDAN_DB_NAME"'
  ```

  `email.index` is `done` once every email filed before the upgrade has been read, and `email.index.cursor` is the
  last document it has read so far.

## Document Permissions with Nothing Ticked

Until November 2026, a document's **Security** tab saved a row with nothing ticked. It looked as if it kept that person
or group out, and LogicalDOC's folder list and search did hide the document from them, but they could still open it,
by its doc #, a link or the User app, with whatever its folder gave them. Healdan now refuses to save such a row (see
[Permissions](../../admin/permissions/#one-off-grants-on-a-document)).

The first start after the upgrade deletes the rows of that kind already there, once. Its log names each row before
it goes, with its document's id and doc # and its group's id and name, in a line beginning `Removing a document
permission row that granted nothing:`, then says how many, in a line beginning `Document permission rows that granted
nothing, removed:`. A person's own group is named `_user_` and the person's user id. Who can open each document
doesn't change. A document those rows hid shows in folder lists and in searches to the people who could already open
it. If one of them should be kept from someone, move it to a folder they can't read.

Since the upgrade that brings LogicalDOC's changes of December 25, 2026, such a row does keep its person or group out
of the document. Healdan still refuses to save one. An install that has run any version since November 2026 has none
left, but for a row that lost everything it granted when its user was made read-only: that user can't open that
document until its exceptions are next changed, which takes the row off.

## What Was Already in the Trash

The upgrade that brings the Trash's three places (In the Trash, Removed and destroyed) makes an item of everything
already deleted, once, on its first start, so that the Trash, restores and removal all see it. It reads LogicalDOC's
two deleted states, which Healdan's Trash view and the nightly job didn't know before:

- **What is in LogicalDOC's Trash becomes In the Trash.** Each folder deleted from a live folder, with what it held,
  is one item, and so is each document deleted from a live folder. Each item shows the person LogicalDOC recorded as
  deleting it and the time it last changed as the time it was deleted.
- **What was already removed counts as removed on the upgrade's first start.** An administrator sees those items in
  **Removed** at once, and can restore any of them. The nightly job destroys what is left once **Removed Items
  Kept** days have passed, 30 by default (see [Documents](../../admin/settings/documents/)). So everything
  removed before the upgrade is destroyed that many days after it, unless an administrator restores it first.
  Nobody is shown as having removed those items, as LogicalDOC didn't record who did.
- **Rows LogicalDOC left in the Trash under a folder that was removed** go to Removed with that folder.

To give yourself longer, raise **Removed Items Kept** (1 to 365 days) on the Admin app's
[Documents](../../admin/settings/documents/) settings before the
upgrade's first night. The setting arrives with the upgrade, so open it as soon as the new version has started, before
2:47 in the morning, when the job first runs. Take a [backup](../backup-and-restore/) first, as destroying is for
good.

The start's log says how many items it made, in a line beginning `Trash items made for what was already deleted:`.

## Reindexing from the Admin App

The upgrade that brings the Admin app's [Search Index](../../admin/system/search-and-indexing/) adds two tables of
Healdan's own, which keep the reindexes started there. The app's first start makes them, as it upgrades Healdan's own
tables on every start, so there's nothing to do by hand. LogicalDOC's tables don't change.

## LogicalDOC's API Keys, Gone

Healdan has no API keys. LogicalDOC's, made under **Security → API Keys**, signed an account in with no password and
outlasted a password change. They opened LogicalDOC's web services, which went in December 2026, and still opened a
session on LogicalDOC's own pages. From this upgrade:

- **No key signs in,** on any route, whoever's account it was made for. A request that carries one is refused, and
  isn't counted by the [sign-in throttle](../../admin/settings/passwords-and-sessions/#the-sign-in-throttle).
- **The keys there were are deleted,** at the first start.
- **A script that used one** signs in to Healdan's [API](../../developer/api/) with a password instead, and keeps the
  device token it's given.
- **The sign-in throttle's alert no longer has a line for a key.** If you changed the email's wording on the Admin
  app's [Email Messages](../../admin/settings/email-messages/), yours is kept as it is.

## Document Passwords Are Taken Off

Healdan doesn't protect documents with a password, and has refused to give a document one since December 2026. A
document given one before kept it, and nothing but the Classic Interface could open it or take its password off. So
the first start after this upgrade takes the password off every document that has one, its versions' and those in the
Trash included.

- **Those documents open like any other,** for whoever their permissions allow. If one was protected to keep it from
  people who can read its folder, set [its own permissions](../../admin/permissions/) instead.
- **Each one's history records it,** as a password taken off by the system, with the comment "Healdan no longer
  protects documents with a password". The Admin app's [Audit Trail](../../admin/monitoring/audit-trail/) shows it,
  under the document's doc #.
- **It runs once.** With no protected document, it changes nothing.

## Passwords Are Hashed More Strongly

Since the upgrade that brings LogicalDOC's changes of December 25, 2026, a new password is stored as a salted
PBKDF2 hash, which is far slower to guess from a stolen copy of the database than the SHA-256 one before it.

- **Nobody has to do anything.** Everyone signs in with the password they have.
- **A password set before the upgrade gets a new hash the next time its person signs in** with it, on any of
  Healdan's pages or apps. It's the same password: its age and expiry stay, and so do the person's signed-in devices.
- **An account keeps its old hash until then,** even while its person works on a device that's already signed in. To
  have it replaced sooner, have the password changed.
- **The list of an account's earlier passwords keeps its old hashes.** Healdan uses it to refuse a password used
  before, and it holds the current password too, so a password set before the upgrade is as easy to guess from a
  stolen copy of the database as it was. Changing it is what helps there.
- **An earlier version can't check a new hash.** If you go back to one, restore the database from before the upgrade
  too, or anyone who has signed in with their password since, or changed it, can't sign in.
