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

The pools still stop at shutdown. A sign-out's event is now submitted while its pool runs, and the pool's
`shutdownNow` ends it with the rest.

## 4. Tests

- `ShutdownOrderTest` (`healdan-core`): with events gathered, as on a server, closing the context kills the open
  session and `ThreadPools` logs no error. It failed with the error before the change.
