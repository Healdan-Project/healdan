# Ending sessions before the thread pools stop: design

- **Date:** 2026-12-04
- **Status:** proposed (Claude, 2026-12-04). The owner decides on the pull request.

**(owner)** marks what the owner decided, and **(call)** marks Claude's proposal.

## 1. Why

**(owner)** A warning or error that repeats is worth fixing even when it's harmless. Each shutdown with people signed
in logs, for each of them:

> ERROR (com.logicaldoc.core.threading.ThreadPools) -- EventCollector pool was shutdown or not is not available

A server logged it 194 times from 2026-10-26 to 2026-12-04, all at shutdowns, most at the nightly backup's restart.

## 2. The cause

At shutdown Spring destroys `threadPools` (`ThreadPools.shutdown`) before `sessionManager`, as nothing orders them.
`SessionManager.destroy` then kills each open session. A kill records a sign-out (`UserHistoryDAO`), and the history
DAO hands the event to `EventCollector`, which submits it to the `EventCollector` pool. The pool is shut down, so
`ThreadPools.execute` logs the error.

Nothing is lost. The history row is stored before the event is handed on, and the server's history has a sign-out for
each of the 194 sessions. What the pool would have run is `EventCollector`'s listeners, whose one in Healdan is the
Classic Interface's websocket endpoint, telling browsers that are about to lose the server anyway.

## 3. The change

| File | Change |
| --- | --- |
| `logicaldoc-core/.../security/SessionManager.java` (upstream) | `@DependsOn("threadPools")`, so Spring makes the pools first and destroys them after the session manager, whose `@PreDestroy` ends the sessions **(call)** |
| `logicaldoc-core/.../threading/ThreadPools.java` (upstream) | Once `shutdown()` runs, `getPool` hands out and makes no pool, whatever its name, and `shutdown()` takes the pools under `getPool`'s lock, so none is added while it walks them **(call)** |

The pools still stop at shutdown. A sign-out's event is now submitted while its pool runs, and the pool's
`shutdownNow` ends it with the rest.

No pool outlives the shutdown. CE made a new pool for a name it hadn't seen, which nothing then stopped: the sign-outs
did that when no event had started the `EventCollector` pool before. A call after the shutdown now gets
`ThreadPoolNotAvailableException`, which `execute` and `schedule` log as they did for a pool already shut down. CE also
walked the pools without the lock under which `getPool` adds one, so a pool made meanwhile could stop the walk with a
`ConcurrentModificationException` and leave the rest running.

## 4. Tests

- `ShutdownOrderTest` (`healdan-core`): with events gathered, as on a server, closing the context kills the open
  session, named by its id's end, the `EventCollector` pool is among those stopped, and `ThreadPools` logs no error. It
  failed with the error before the change.
- `ThreadPoolsTest` (`logicaldoc-core`, in `UPSTREAM_TESTS`): after `shutdown()`, `getPool` refuses a pool it had and
  one it hadn't, and every pool another thread made while the pools shut down is shut down, that thread getting none
  after.
