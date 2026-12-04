# Quieting three repeating warnings: design

- **Date:** 2026-12-03
- **Status:** proposed (Claude, 2026-12-03). The owner decides on the pull request.

**(owner)** marks what the owner decided, and **(call)** marks Claude's proposal.

## 1. Why

A server's logs held three warnings that repeated and meant nothing. **(owner)** A repeating warning is worth fixing
even when it's harmless: it fills the logs and alarms an administrator who doesn't know the project. A warning means
something unusual happened; a normal event is info.

| Warning | How often | Where |
| --- | --- | --- |
| "Index locked, skipping indexing" (or "… optimization") | 40 times in 70 starts of both jobs | Indexer's and Index Optimizer's logs |
| "Unable to calculate … statistics" | 12 a run, twice a day, with 36 `ERROR` lines in PostgreSQL's log | Statistics Collector's log |
| "Empty SID, cannot identify the upload folder to clear" | 2 a minute, 90% of the main log's lines | Main log |

## 2. The causes

1. **The lock check finds itself.** The Indexer and the Index Optimizer both start 30 minutes after a start. Each asks
   `isLocked()`, which takes the lock for an instant with Lucene's native lock. Two at once find each other's, and one
   task skips its run. Solr's own lock is of another type (`simple`), so the check never sees it.
2. **The statistics count missing tables.** `collectFeatureUsageStats` counts twelve tables this edition doesn't have.
   Its numbers go only into the upload, which Healdan doesn't send.
3. **The health check starts sessions.** It loads `/login.jsp` every 30 seconds. Each load starts an HTTP session, and
   30 minutes later LogicalDOC's listener warns that the session has no sign-in to clear uploads for.

## 3. The changes

| File | Change |
| --- | --- |
| `logicaldoc-core/.../searchengine/StandardSearchEngine.java` (upstream) | the checks in `obtainLock`, Check Index's taking of the lock (`openCheckIndex`) and `unlock`'s own take turns on a lock of their own, so a check never waits for indexing; `unlock` no longer deletes `write.lock`, which is Solr's own lock too, so a task that ended while Check Index ran stopped Solr's writes (`init` and `close` still delete it) **(call)** |
| `logicaldoc-core/.../stats/StatsCollector.java` (upstream) | `runTask` no longer calls `collectFeatureUsageStats`; the methods stay, unused, to keep syncs cheap **(call)** |
| `healdan-core/.../healdan/web/HealthServlet.java` (new) | `/api/health`: `200` while the database answers and `503` while it doesn't, with no session and no log line; it asks on a connection of its own that gives up after 3 seconds, so neither a pool's dead connections nor a full pool counts; only the server itself is answered, anyone else gets `404` **(call)** |
| `Dockerfile` | the health check asks `/api/health` **(call)** |
| `docker/tests/db-log-expected.txt` | the statistics' two patterns go, so the list is empty |

The health check now needs the database: an app that can't reach it shows as unhealthy. Nothing in the stack waits on or
restarts the app by its health. It goes through neither the Spring Security chain, which skips `/api/`, nor a JSP, as
`/login.jsp` did, so a sign-in page that fails no longer shows as unhealthy: that cover is given up, as both start a
session. The smoke test's step 2 still loads `/login.jsp`.

## 4. Tests

- `SearchEngineLockTest` (`healdan-core`): four threads' checks and unlocks at once find no lock, an unlock while the lock
  is held leaves `write.lock`, and Check Index answers while the lock is being checked.
- `StatsCollectorTest#testCountsNoMissingTables`: a run that reaches its end logs no failed count.
- `HealthServletTest` (`healdan-core`): `200` with the database, `503` with none and with one that never answers, `404` from
  anywhere else, and no session.
- `docker/smoke-test.sh`, step 2: the image's health check address answers 200 in the container and 404 from outside it,
  and starts no session.

## 5. Left as they are

- The lock check still can't see Solr's lock. Writes go through one `SolrServer`, so nothing relies on it.
- Someone who opens the sign-in page and leaves still causes one "Empty SID" warning 30 minutes later.
