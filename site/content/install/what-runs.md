---
title: What Runs
weight: 2
---

## The Two Services

| Service | What it is | Where its data lives |
|---|---|---|
| `db` | PostgreSQL 18 | the volume `logicaldoc_pg-data` |
| `app` | Tomcat 11 running Healdan | the volumes `logicaldoc_logicaldoc-conf` (configuration: `context.properties`, `log.xml`, `allowed-commands.txt`), `logicaldoc_logicaldoc-repository` (documents, the search index, user data and logs) and `logicaldoc_logicaldoc-cache` (the [read cache](../../admin/storage-backends/the-read-cache/): copies of the files kept in S3 buckets, so they open faster the next time and during an outage, 20 GB at most to begin with) |

[Backup and Restore](../backup-and-restore/) covers the database and the configuration and repository volumes. The
cache needs no backup, as it holds only copies. A Store whose files are kept in an S3 bucket keeps them there, not in
these volumes: see [Cloud Storage](../cloud-storage/).

## Supported Databases

Healdan runs on PostgreSQL 18: the stack's own `db` service, or a PostgreSQL server of your own, which `DB_HOST` and
`DB_PORT` point at (see [Configuration](../configuration/)). It supports only open-source databases, and of those
only PostgreSQL: on any other database it stops when it starts.

- **MariaDB isn't supported any more.** Healdan ran on it until November 2026. An install made then moves its data
  to PostgreSQL once, with an older version that has the command for it: see
  [Moving from MariaDB to PostgreSQL](../moving-from-mariadb/).
- **MySQL, Oracle and SQL Server aren't supported.** Healdan doesn't include MariaDB's, Oracle's or SQL Server's
  driver, so it can't connect to any of the three.
- **A PostgreSQL older than 18 is refused.** A newer one works, but Healdan is tested on 18, and its log says so as
  it starts.

### A PostgreSQL of Your Own

Healdan connects as an ordinary role that owns its database, never as the server's administrator. Make both on your
server, as its administrator, with the database made as the stack makes its own: UTF-8, with PostgreSQL's built-in
`C.UTF-8` locale, which sorts text by its characters' code points whatever the server's operating system:

```sql
create role logicaldoc login password 'choose-a-strong-password';
create database logicaldoc owner logicaldoc template template0 encoding 'UTF8' locale_provider builtin builtin_locale 'C.UTF-8' locale 'C';
```

Then set `DB_HOST` and `DB_PORT` in `.env` to the server, and `DB_NAME`, `DB_USER` and `DB_PASSWORD` to the database,
the role and its password. The server must accept the app's container's connections with a password.

Healdan checks the database each time it starts. It stops on a database that isn't UTF-8, or a role that can't
create tables in it, and its log says what to change. On a database that sorts text another way, it starts, with a
warning that lists may sort in another order, and that LogicalDOC's folder lookups can't use their index. A
database's encoding and locale can't be changed afterwards: only a dump and a restore into a new one change them.

The stack's `db` service still starts, as the app waits for it, but holds none of Healdan's data.

## What the App Does When It Starts

- **Before it changes anything,** it checks that it isn't about to start an install empty. It stops, and changes
  nothing, when the configuration volume says the install's data is in MariaDB, when the database holds a move from
  MariaDB that didn't finish, or when the database is empty while the repository volume holds an install's files.
  [Troubleshooting](../troubleshooting/) has each message.
- **On the first start** it writes `context.properties`, waits for PostgreSQL, and creates the database schema.
  Then it installs LogicalDOC's plugins, before the app starts, so the first start doesn't ask for a restart.
- **On every later start** it re-applies the settings that come from `.env` (see
  [Configuration](../configuration/)), and four of Healdan's own: `store`, which makes Healdan's storage keep the
  documents' files, and `jdbc.driver`, `jdbc.dbms` and `hibernate.dialect`, which name PostgreSQL. Healdan sets them
  whatever `context.properties` holds, so changing them yourself does nothing. It also installs any plugin a new
  release adds, which can add that plugin's own settings to `context.properties`.
- **It checks LogicalDOC's tables.** On every start but the first, it checks that the database has every one of
  LogicalDOC's tables and columns that a new database would get. If one is missing, the app stops before it starts,
  and the log names each table and the columns it lacks. Healdan never changes LogicalDOC's tables itself: make the
  change as Upgrading's [Changes to LogicalDOC's Tables](../upgrading/#changes-to-logicaldocs-tables) says. Tables
  and columns the database has besides, such as one an older version used, are left alone.
- **It adds new default settings.** A setting that's in the image's defaults but missing from your
  `context.properties`, such as one a new release introduces, is added. A value you already have is never changed,
  except Healdan's own four (above), the release number and copyright years (`product.release` and
  `product.year`), which always come from the image, and an older image's default that the new image replaces (so
  far only `cachecontrol`), unless you changed it yourself. Non-breaking spaces in the Content-Security-Policy
  (`security.csp`) also become ordinary ones, in a policy you changed too.
- **The setup wizard is gone.** `/setup` answers with HTTP 404, because `.env` configures the database.

## External Programs

The image includes ImageMagick, Poppler and Ghostscript for thumbnails and previews, and LibreOffice for Office
and drawing previews. Healdan only runs external programs listed in `conf/allowed-commands.txt`, in the
configuration volume. The app puts its own entries back in that file on every start; add your own lines there if
you need more.
Ghostscript isn't listed, because ImageMagick calls it directly.

## Log Levels

`conf/log.xml`, in the configuration volume, sets what Healdan logs. A warning means something unusual happened.
Normal events, such as a person signing in or the server stopping, are logged as `INFO`.

The app adds three loggers to an older `log.xml` at its start, so that sign-ins still reach `dms.log`:
`com.logicaldoc.core.security.SessionManager`, `com.logicaldoc.core.security.Session` and
`com.logicaldoc.core.security.authentication.AuthenticationChain`. To log less, set one's `level` to `warn` and restart;
the app leaves a level you set as it is. Each has a level of its own, so setting `com.logicaldoc.core.security` to
`debug` doesn't reach them: to look into a sign-in that fails, set all three to `debug` too.

The log names a session by the last eight characters of its id, such as `...4f2a9c1e`, as the whole id would let
anyone who reads the log act as that person until the session ends. Some lines at `debug` still give the whole id,
such as those of `com.logicaldoc.core.security.spring`, so set `debug` only while you look into something, and keep
the logs from that time as private as a password.

## Office Previews

The image includes LibreOffice (headless Writer, Calc, Impress and Draw) and fonts metrically compatible with
Microsoft's (Carlito, Caladea and Liberation), so Word, Excel, PowerPoint and OpenDocument files, LibreOffice Draw's
`.odg` drawings among them, get a PDF preview and a thumbnail. Nothing needs configuring.

- **When conversions run.** In the background, after upload. After an upgrade, Office documents already in Healdan
  are converted in the background too, newest first, alongside new uploads, and so are drawings, after the upgrade
  that adds their previews.
- **Thumbnails of PDFs and pictures** are made in the background too, without LibreOffice, and after the upgrade that
  adds this, for those already in Healdan that have none.
- **When a conversion fails,** the preview says "not available". To find out why, search
  `repository/logs/dms.log` for `LibreOffice` or `com.logicaldoc.healdan.preview`.
- **Files that keep timing out.** After a version first times out, its previews say "not available" straight
  away instead of waiting, and Healdan gives up on it after four tries. To try again, raise
  `converter.OfficeConverter.timeout` (in seconds, default 120) in the configuration volume's
  `context.properties` and restart. Healdan then gives each version that timed out under the shorter limit one
  more try. Replacing a version's file also starts its conversion over.
- **LibreOffice's own output** reaches the log only at DEBUG level, on the logger `com.logicaldoc.util.exec`. The
  default `log.xml` already sets it to `debug`. If your copy in the configuration volume sets it higher, change
  that logger's line back to `level="debug"` and restart.
