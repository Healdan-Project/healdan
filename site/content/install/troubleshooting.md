---
title: Troubleshooting
weight: 12
---

Where to look first:

- **While Healdan is running,** open the Admin app's [Errors](../../admin/monitoring/errors/), under **Monitoring** in
  its left pane. It lists the errors the server has logged, one row for each kind of fault, with its message, its
  stack and the documents it names, and **Show in Server Log** opens the
  [Server Log](../../admin/monitoring/server-log/) on the log it was written to, for what happened around it. A job that
  failed shows on [Background Jobs](../../admin/monitoring/background-jobs/). The Server Log shows Healdan's own log,
  `repository/logs/dms.log` in the repository volume, and the tasks' logs.
- **When the app doesn't start,** start with the container's output, where the start-up tool says why it stopped:

  ```bash
  docker compose logs app
  ```

  Once the server has started, its own log is `repository/logs/dms.log`: read it there when the Admin app can't be
  opened.

PostgreSQL's log is `docker compose logs db`. Its error lines can quote the row a statement failed on, with names,
subjects and comments in it, so read what you copy from it before you post it anywhere, such as in an issue.

## A Source Build Takes Longer Than Usual

Docker's default build cache policy can remove unused download caches after 48 hours. The next source build
downloads about 650 MB of Maven dependencies again.
See [Docker's build cache policy](https://docs.docker.com/build/cache/garbage-collection/).

To see each step's output as it runs, build the app image on its own. The running app stays up during this command.

```bash
docker compose --progress plain build app
```

For download details, temporarily remove `-ntp` from the Maven command in `Dockerfile` and run the build again.
Maven then prints the repository URLs as it tries them. Once the build succeeds, use the upgrade command to
start the new image. See [Upgrading](../upgrading/).

## The Build Stops with "Illegal Instruction"

When `docker compose up -d --build` stops while building `healdan-web` with these lines, the processor lacks
instructions the build needs:

```text
Illegal instruction (core dumped)
npm error code 132
```

The User app is built with Vite, whose bundler, Rolldown, runs a native program that needs AVX2 (the x86-64-v3 level)
on an x86-64 processor. Only the build needs it: the image Healdan runs from doesn't. The app that was running keeps
running, as Compose replaces it only once a build has worked.

To see whether the processor has AVX2, run this on the machine:

```bash
grep -q -w avx2 /proc/cpuinfo && echo "AVX2: yes" || echo "AVX2: no"
```

- **On a virtual machine,** the hypervisor decides which instructions the guest sees, and the default types offer
  too few. In Proxmox, open the VM's **Hardware**, edit **Processors** and set **Type** to `host`, or to `x86-64-v3`
  if you move VMs between hosts. Shut the VM down and start it again, then build again. Other hypervisors have a
  setting like it, often called host passthrough.
- **On a processor without AVX2,** such as Intel's before 2013 and some low-power chips, build the image on another
  x86-64 machine that has it, with `docker build -t logicaldoc-community:local .` in a checkout of the same commit.
  Copy it across with `docker save logicaldoc-community:local | ssh <server> docker load`, then start the stack on
  the server with `docker compose up -d`, without `--build`, so Compose uses the image it has.

## Messages and What They Mean

| Message | What it means |
|---|---|
| `DB_PASSWORD is not set` | Set it in `.env`. |
| `DB_PASSWORD must not …` or `… cannot be stored in context.properties` | The value breaks one of the rules in [Passwords and Special Characters](../configuration/#passwords-and-special-characters). |
| `database authentication failed` | `.env` doesn't match the password the app's database role was made with. See [Changing the Database Password](../configuration/#changing-the-database-password). |
| `database not reachable … after 60s` | PostgreSQL didn't come up, or isn't where `.env` says. Check `docker compose logs db`, or raise `DB_WAIT_SECONDS` on slow disks. If the address ends `:3306/…`, `.env` still sets `DB_PORT` to MariaDB's port, as an install that ran on MariaDB may: delete it, as [Moving from MariaDB to PostgreSQL](../moving-from-mariadb/#before-you-start) says. |
| `dependency failed to start: container logicaldoc-db-1 is unhealthy` (from `docker compose up -d`, after about five minutes) | PostgreSQL never became ready for the app. On a new install, see [The Database Never Becomes Healthy](#the-database-never-becomes-healthy); otherwise, `docker compose logs db` says why. |
| `schema initialization incomplete` or `… its initialization did not finish` | Creating the schema on a new install's first start failed or was interrupted. On a new install only, whose database holds nothing yet: run `docker compose down`, then `docker volume rm logicaldoc_pg-data`, and start again. |
| `this install's conf volume names MariaDB as its database, …` | The install's data is still in MariaDB, and this version runs on PostgreSQL only. The start changed nothing. An older version moves it, as [Moving from MariaDB to PostgreSQL](../moving-from-mariadb/) says. |
| `the database holds a move from MariaDB that didn't finish: …` | A move from MariaDB failed or was stopped part-way. The start changed nothing, and Docker starts the app again and again, each time refused, until you run `docker compose stop app`. Then check out the version that has the move, `git checkout move-from-mariadb-final`, and run it again: see [If It Stops](../moving-from-mariadb/#if-it-stops). |
| `the database is empty, but the repository volume already holds an install's files. …` | The database's volume is new or was lost, or a restore brought the files back before the database. The start changed nothing. If you're restoring, run `docker compose stop app`, load the database as [Restoring onto a Fresh Stack](../backup-and-restore/#restoring-onto-a-fresh-stack) says, and `docker compose start app`. For a new install, start on empty volumes. For an install still on MariaDB, see [Moving from MariaDB to PostgreSQL](../moving-from-mariadb/). |
| `the database server is PostgreSQL …, and Healdan needs PostgreSQL 18 or later: …` | `DB_HOST` points at an older PostgreSQL of your own. Point it at one on 18 or later, or move the database to one with a dump and a restore. |
| `the database's encoding is …, and Healdan needs UTF8. …` | A database of your own was made with another encoding, which can't be changed. Make a new one as [A PostgreSQL of Your Own](../what-runs/#a-postgresql-of-your-own) says, and point `DB_NAME` at it. |
| `the role '…' can't create tables in the schema '…', as Healdan has to: …` | The role `DB_USER` names doesn't own the database. The message gives the SQL that makes it the owner, or grants it the right. |
| `the role '…' has no schema to create tables in: no schema its search_path names exists` | Healdan makes its tables in the first schema of the role's `search_path` that exists, and this database has none of them, as when its `public` schema was dropped, or the role's `search_path` was changed. A database made as [A PostgreSQL of Your Own](../what-runs/#a-postgresql-of-your-own) says has `public`, which PostgreSQL's default `search_path` names: point `DB_NAME` at one made so, or give the role back a schema its `search_path` names. |
| `WARNING: the database's collation is …, which PostgreSQL doesn't take as sorting by code point: …` | Healdan starts, but a database of your own was made with another locale, so lists can sort in another order, and LogicalDOC's folder lookups are slower. To change it, dump the database and restore it into one made as [A PostgreSQL of Your Own](../what-runs/#a-postgresql-of-your-own) says. |
| `WARNING: the database server is PostgreSQL …, which Healdan hasn't been tested on …` | Healdan starts. It's tested on PostgreSQL 18, and `DB_HOST` points at a newer one. |
| `can't give the role '…' a lock_timeout in its database: …` or `lock_timeout reads back as '…' on a new connection, …` | Healdan gives its role a lock timeout of 50 seconds in its database, so that a wait for a lock nothing would end fails instead. PostgreSQL refused it, or something between Healdan and the server sets another for each connection, such as a connection pooler: connect Healdan to the server directly. |
| `could not change ownership of … uid 1000 cannot write to it` | A [host folder](../host-folders/) refuses the change of owner, as an NFS share with `root_squash` does. On the NAS, give the folder to user and group id 1000, or make it writable for them. |
| `WARNING: could not add … at info to /opt/logicaldoc/conf/log.xml, so its info lines are not logged` | Healdan starts, but that logger's info lines, its sign-ins and sessions or the sign-in chain's set-up, don't reach `dms.log`. The app adds three loggers to an older `log.xml` in the configuration volume, and leaves the file as it is when it can't be written, or when its `</Loggers>` isn't on a line of its own or is there more than once. Add the logger by hand, as [Log Levels](../what-runs/#log-levels) gives it, and restart. |
| `context.properties was just created, but the database already has a schema` | The configuration volume was lost. [Restore it](../backup-and-restore/) from a backup. |
| `Command … is not allowed. Add it to allowed-commands.txt` (in `dms.log`) | Add the program to `conf/allowed-commands.txt` in the configuration volume. It's read again on every call, so you don't need to restart. |
| `Healdan's database migration failed: …` | An upgrade of Healdan's tables failed, and the app stopped. PostgreSQL undid the failed step, so fix the cause the message gives, and start again. Back up first. The message ends with what else to do if the step ran outside a transaction, which none of Healdan's steps so far does. |
| `Seed step '…' failed: …` | One of Healdan's one-time setup steps failed, and the app stopped. Fix the cause and start again. The message also gives the SQL that skips the step instead. |
| `Healdan runs on PostgreSQL, and this database is MariaDB. Move it across first: …` (in `dms.log`) | The app reached a MariaDB database, which Healdan no longer runs on. See [Moving from MariaDB to PostgreSQL](../moving-from-mariadb/). |
| `Healdan's tables support PostgreSQL only; found …` | The database isn't PostgreSQL, as when it's MySQL: see [Supported Databases](../what-runs/#supported-databases). |
| `LogicalDOC's tables lack what this version needs: …` | The database lacks a change to LogicalDOC's tables that this version needs, such as `table ld_tenant lacks columns ld_formsquotathr, …`, so the app stopped as it started, before it could fail where it reads them. Healdan never makes the change itself. Make it as Upgrading's [Changes to LogicalDOC's Tables](../upgrading/#changes-to-logicaldocs-tables) says, then start the app again. |
| `column … does not exist`, as `column t1_0.ld_apicallsquotathr does not exist` (in `dms.log`) | The database lacks a change to LogicalDOC's tables that this version needs, so what reads that table fails, such as signing in. Make it as Upgrading's [Changes to LogicalDOC's Tables](../upgrading/#changes-to-logicaldocs-tables) says, then start the app again. |
| `Seed step 'storage-record-original' failed: Original's folder looks unmounted: …` | The first start on Healdan's storage found Original's folder empty, with no marker, while the database has documents, and stopped rather than mark an empty folder. Check that the folder the message names is there, such as a [host folder](../host-folders/) that didn't mount, and start again. The message also says how to write the marker by hand, if every document really has lost its file. |
| `Storage backend … can't be reached, so reads of its files the read cache doesn't hold fail at once …` (in `dms.log`) | A storage backend's outage: see [A Storage Backend Is Failing](#a-storage-backend-is-failing). |

## The Database Never Becomes Healthy

On a new install's first start, the `db` service makes the app's role and database from `DB_USER`, `DB_PASSWORD` and
`DB_NAME` in `.env`, and refuses a few values: a `DB_USER` of `postgres`, PostgreSQL's administrator, or one beginning
`pg_`, and a `DB_NAME` of `postgres`, `template0` or `template1`. `docker compose up -d` then waits about five minutes
for the database, and gives up with `dependency failed to start: container logicaldoc-db-1 is unhealthy`.
`docker compose logs db` says which value it refused, near the top:

```text
DB_USER must not be 'postgres', the database server's own superuser: the app connects as an ordinary role. Choose another DB_USER.
```

PostgreSQL had made its data folder before it refused, and it makes the role and database only in a new folder, so
correcting `.env` isn't enough. **On a new install, and only there,** its volume holds nothing yet: correct `.env`,
then remove the volume and start again:

```bash
docker compose down
docker volume rm logicaldoc_pg-data
docker compose up -d
```

**Never remove it on an install that has run,** as it holds the database. There, the database stays unhealthy when
`DB_USER` or `DB_NAME` in `.env` no longer names the role and database PostgreSQL made on the first start, and
`docker compose logs db` repeats a line such as `FATAL:  role "…" does not exist`. Put them back as they were.

## The App Shows as Unhealthy

`docker compose ps` shows the `app` service as unhealthy when it can't reach the database: the health check asks every
30 seconds, and three failures in a row turn it unhealthy. Check `docker compose ps db` and `docker compose logs db`. The
app becomes healthy by itself once the database answers again. It also shows as unhealthy while the app itself doesn't
answer, which `docker compose logs app` explains.

## The App Signs People Out, or Says It Refused Something

The User app at `/app/`, and the Admin app at `/admin/`, use Healdan's sign-in page, at `/signin/`. These are what
people tell you they see, and where to look.

- **"Healdan Can't Open Here"** on the sign-in page. It was opened at a plain `http://` address, where it takes no
  password: it draws no form. It offers **Open the Secure Address**, which is
  the address `LOGICALDOC_PUBLIC_URL` gives. Without one, it says to contact an administrator for the secure
  address. Set `LOGICALDOC_PUBLIC_URL`, or use the `https://` address the proxy serves: see
  [Reverse Proxy](../reverse-proxy/).
- **"Healdan has to be restarted. Contact an administrator."** in a band on the sign-in page. LogicalDOC's plugins
  were installed or changed, as on a fresh install's first start, and the app asks for a restart:
  `docker compose restart app`. The form works meanwhile.
- **"Healdan isn't answering. Try again in a moment."** on the sign-in page. The page couldn't reach the API
  (`GET /api/v1/server`), or it didn't answer within 5 seconds: the app is starting, stopped or unhealthy. See
  [The App Shows as Unhealthy](#the-app-shows-as-unhealthy).
- **No "Forgot Your Password?" link.** Opened by hand, `/signin/forgot` says "Contact an administrator to reset your password." It's drawn only with `LOGICALDOC_PUBLIC_URL` set, outgoing email set up and
  **Offer Forgot Your Password?** on, on the Admin app's
  [Passwords and Sessions](../../admin/settings/passwords-and-sessions/#passwords): see
  [Forgot Your Password?](../configuration/#forgot-your-password).

- **"You've been signed out."** The session ended: it timed out, the person signed out in another tab, or an
  administrator ended it. **Sign In** brings them back to the page they were on. If it happens again straight after
  every sign-in, the proxy may be removing the browser's `Sec-Fetch-Site` header: see
  [Reverse Proxy](../reverse-proxy/).
- **"Healdan needs a secure address."** The User app or the Admin app was opened at a plain `http://` address from
  another machine, where browsers don't send the `Sec-Fetch-Site` header its sign-in needs. Use the `https://` address
  the proxy serves (`LOGICALDOC_PUBLIC_URL`): see [Reverse Proxy](../reverse-proxy/). The sign-in page says the
  same at such an address, as "Healdan Can't Open Here", above.
- **"You don't have access to Healdan Admin."** Someone who isn't in the `admin` group opened the Admin app: only its
  members get in. Healdan asks at every page load and request, so someone taken out of the group sees it at their
  next one. **Open Healdan** takes them to the User app. If they should be an administrator, add them to `admin`: see
  [Users and Groups](../../admin/users-and-groups/).
- **"Healdan couldn't check your access just now. Try again in a moment."** Opening the Admin app, Healdan couldn't
  ask whether the person is in `admin`, usually because the database didn't answer, so it answered `503` and changed
  nothing: reload once the database is back, and `dms.log` says why.
- **"Healdan refused that from this page."** The request didn't look like the page's own: its `Origin` header named
  another address than Healdan's, or a change was sent without the app's own header. Nobody is signed out by it.
  Check that `LOGICALDOC_PUBLIC_URL` is the address people type, that the proxy passes `Origin` on, and that people don't reach Healdan under two different host names, such as by IP address and by name.
- **"Not found, or you can't see it."** The document, folder or page doesn't exist, or the person can't read it.
  Healdan says the same for both, so a reader can't tell which documents exist. If someone swears it exists, check
  their permission on its folder, on the matter's **Workspace** tab in the Admin app, and that it isn't in the Trash.
- **"You don't have permission to do that."** The person can see the document or folder, but not do what they
  asked: delete or move it, write into the folder, or change its properties. Give them the permission on the
  folder, or have someone who has it do the work.
- **"Files are unavailable for now. Try again in a few minutes."** A storage backend can't be reached: see
  [A Storage Backend Is Failing](#a-storage-backend-is-failing).

## Office Previews Say "Not Available"

See [Office Previews](../what-runs/#office-previews) in What Runs.

## A Storage Backend Is Failing

The Admin app's **Backends**, under **Storage** in its left pane, shows each storage backend's status. A failing one
says since when and why; the Admin Guide's [When a Backend Fails](../../admin/storage-backends/when-a-backend-fails/)
lists the reasons. A backend that's OK isn't checked on a timer, so press **Test**, on its page, to check one now.

- **"Can't be reached".** The server can't reach the S3 service, or the service is down. To see whether the app's
  container reaches it, from the folder with Healdan's `compose.yaml`, with the backend's endpoint:

  ```bash
  docker compose exec app curl -sS -o /dev/null -w '%{http_code}\n' https://s3.eu-west-1.wasabisys.com
  ```

  Any HTTP status, such as `403`, means it answers. An error, such as `Could not resolve host`, means it doesn't:
  check the server's network, DNS and firewall. Meanwhile saves into the backend's Stores wait on the server, and
  files in the read cache open. The first read of another file to meet the outage waits for the S3 client to give
  up, about 20 seconds when nothing answers at the address and up to two minutes when the server takes the
  connection and stalls. While the outage is known, the reads after it fail at once with "This file is in …'s
  cloud storage, which can't be reached right now." Healdan checks the backend again every minute, and sooner when
  someone asks for a file, and carries on by itself once it answers.
- **"Bucket not found".** The bucket was deleted or renamed. A bucket deleted while the server runs shows first as
  "can't be reached", and as "bucket not found" after the next check, within a minute.
- **"Access denied … check its access key and secret".** The S3 service refused the backend's keys: put the access
  key and secret right with **Edit**, on the backend's page, or the user's policy at the service (see
  [Cloud Storage](../cloud-storage/#make-a-user-for-healdan)).
- **"Enter the secret again in Edit".** The backend's S3 secret can't be read, as after Healdan's secret key was made
  again: see [If the Key Is Lost](../backup-and-restore/#if-the-key-is-lost).
- **A key file that's missing or isn't the backend's.** Restore the configuration volume, or enter the backend's
  recovery key: see
  [Encryption and Recovery Keys](../../admin/storage-backends/encryption-and-recovery-keys/#putting-a-lost-key-file-back).

## A Storage Backend's Marker Is Missing

Every local storage backend holds a marker file, `.healdan-backend`, which Healdan wrote in its folder when it added
it. A backend whose marker is missing fails, and refuses saves into its Stores, rather than write into what may be an
empty mount point. Usually the share behind it didn't mount: mount it on the host, then press **Test** on the
backend's page, or wait a minute for Healdan to check it again. If the marker itself was deleted, restore it from
the folder's backup.

A marker that names another backend or install means two backends, or two servers, were given the same folder or
bucket: give each its own.

## Files Are Stuck

A file the mover failed to move ten times in a row, over about four hours, is stuck. The Admin app's Stores list, in
**Storage → Stores**, counts each Store's in its **Files** column, and the Dashboard's Needs Attention says how many are
stuck in all, linking to the Stores list. On the Store's page, its **Storage** tab lists each one under **Stuck Files**
with its last error: put the cause right, and press **Retry**. A file whose document isn't in a Store is counted under
**Files with No Store**, on **Backends**. See
[Waiting and Stuck Files](../../admin/storage-backends/waiting-and-stuck-files/). An outage never makes a file stuck:
the mover waits for the backend instead.

## An Email Says Storage Needs Attention

Healdan emails the `admin` group once a day while a file has waited more than 24 hours to reach its Store's backend,
or a backend has been failing for more than 24 hours. The email says to open **Backends**, under **Storage** in the
Admin app, which shows which backend is failing; a Store's page in **Storage → Stores** shows its files waiting. If
an administrator edited its text in an earlier release's Classic Interface, it says what they wrote instead. Put it
right as above, and the emails stop. See
[The 24-Hour Alert](../../admin/storage-backends/when-a-backend-fails/#the-24-hour-alert).
