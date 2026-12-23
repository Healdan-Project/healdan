# Stopping what the web app leaves running at shutdown: design

- **Date:** 2026-12-04
- **Status:** proposed (Claude, 2026-12-04). The owner decides on the pull request.
- **Amended:** 2026-12-22 (Claude), for Infinispan's threads (#417): the last cause in §2, `InfinispanThreads` in §3 and
  its test in §4.

**(owner)** marks what the owner decided, and **(call)** marks Claude's proposal.

## 1. Why

**(owner)** A warning or error that repeats is worth fixing even when it's harmless. Each shutdown logs, in the app's
output, three warnings and a SEVERE line from Tomcat as it stops the web app:

> WARNING … WebappClassLoaderBase.clearReferencesThreads The web application [ROOT] appears to have started a thread
> named [commons-pool-evictor] but has failed to stop it. This is very likely to create a memory leak.

and the same for `RxCachedWorkerPoolEvictor-1` and `Thread-4` (the number varies), and

> SEVERE … WebappClassLoaderBase.checkThreadLocalMapForLeaks The web application [ROOT] created a ThreadLocal with key
> of type [java.lang.ThreadLocal] … and a value of type [org.apache.cxf.BusFactory.BusHolder] … but failed to remove
> it when the web application was stopped

On a server whose Stores are on S3, the shutdown also logs a warning for `response-input-stream-timeout-scheduler` and
a SEVERE line for a `ThreadLocal` holding `com.ctc.wstx.stax.WstxInputFactory`, both the AWS SDK's (CI's smoke test
found them, after a read from Garage).

A server logs them at every restart, the nightly backup's included, and a new install would too. They do no harm
there: Healdan never reloads the web app in a running Java, and each stop ends Java and the container.

## 2. The causes

- **`commons-pool-evictor`:** `ConnectionPool.close()`, the data source's `destroy-method`, closes the pool it wraps
  only when that is `Closeable`. Hikari's is, but DBCP's `BasicDataSource`, which `jdbc.cp=dbcp`, the default, makes,
  is only `AutoCloseable`, so a server on DBCP never closed its pool: its connections stayed open until Java ended,
  and Commons Pool's evictor thread, which a pool with `timeBetweenEvictionRuns` starts, ran on.
- **`Thread-4`:** `SystemLoadMonitor`'s `LoadTracker`, which samples the processor once a second. `stop()` sets its
  flag, which isn't `volatile`, and the thread sees it at its next check, after its second's sleep: after Tomcat has
  looked.
- **`RxCachedWorkerPoolEvictor-1`:** RxJava 3, which Infinispan, the second-level cache, brings in. Its `Schedulers`
  start their threads as the class loads, and nothing stops them.
- **CXF's `BusHolder`:** CXF keeps a thread's bus in a `ThreadLocal` once one is set, and putting back the bus the
  thread had sets it too. `healdan-api`'s `ApiServer.start` set the API's bus while it built the server, then put
  back the bus the thread had, which was the Spring bus, as every bus CXF makes becomes its thread's
  (`ExtensionManagerBus` calls `BusFactory.possiblySetDefaultBus`). It runs as `ApiServlet` starts, on Tomcat's
  start-up thread, which lives until the shutdown.
- **`response-input-stream-timeout-scheduler`:** the AWS SDK's `ResponseInputStream`, which `getObject` returns,
  aborts a stream whose first byte isn't read within 60 seconds, on a timer thread of its own that the SDK starts with
  the first such stream and keeps 60 seconds after the last.
- **The SDK's `WstxInputFactory`:** the SDK's XML parser (`XmlDomParser`), which reads S3's listings and error answers,
  keeps its factory in a `ThreadLocal` of each thread that parsed, never cleared. Tomcat's request threads live until
  the shutdown.
- **`blocking-thread--p3-t2`, or `-t3`, at some shutdowns (#417):** a thread of Infinispan's blocking pool. The step 8
  check below failed on it in at least seven runs of the image workflow in its first 18 days.
  - The pool is Hibernate's second-level cache's. Its region factory makes the only cache manager there is, from
    `infinispan.xml`, which is that factory's setting and no cache of CE's own. The number after `p` counts the pools
    made, and the blocking one is the third.
  - What runs on it is the clearing of expired entries: each cache's reaper (`ExpirationManagerImpl.processExpiration`)
    hands every entry it finds expired to the pool. The pool keeps an idle thread for 60 seconds, so a shutdown within
    a minute of an expiry finds one or more, idle.
  - `DefaultCacheManager.stop()` calls each pool's `shutdownNow()` and returns. Nothing in Infinispan waits for a
    pool's threads: its executors offer `awaitTermination`, and nothing calls it.
  - The pool's last thread runs JBoss Threads' `EnhancedQueueExecutor.completeTermination()` as it ends, which loads
    `ContextClassLoaderSavingRunnable`, a class nothing has used before. On an idle machine that takes a quarter of a
    millisecond, and the thread ends just after `stop()` returns. Tomcat closes the web app's jars when they go unused,
    so it can also mean opening the jar and reading its directory again, and on a busy CI runner the thread was still at
    it when Tomcat looked, some milliseconds later. The six warnings read each had such a read, or the class's
    definition, at the top of the thread's stack.

## 3. The change

| File | Change |
| --- | --- |
| `logicaldoc-core/.../util/ConnectionPool.java` (upstream) | `close()` closes an `AutoCloseable` pool, an exception that isn't an `IOException` wrapped in one **(call)** |
| `logicaldoc-core/.../system/SystemLoadMonitor.java` (upstream) | `stop()` interrupts the tracker's sleep and waits for it, 5 seconds at most, its flag is `volatile`, and the tracker woken by a stop takes no further sample, so it doesn't log a change of load as the web app stops **(call)** |
| `healdan-core/.../preview/PreviewWorker.java` | `@DependsOn("dataSource")`: its thread reaches the pool through `Context`, so nothing else made it stop before the pool, which now closes **(call)** |
| `healdan-core/.../RxJavaThreads.java` (new) | Starts RxJava's schedulers as it's made and shuts them down as it's destroyed; a bean factory post-processor makes `sessionFactory`, whose region factory runs Infinispan, depend on it, so the schedulers start before Infinispan and stop after it. RxJava is called by name, as `healdan-core` doesn't compile against it **(call)** |
| `healdan-core/.../InfinispanThreads.java` (new, 2026-12-22) | As it's destroyed, waits for the threads of Infinispan's pools to end, 5 seconds at most for all of them, and logs a warning naming those that haven't. `RxJavaThreads`' post-processor makes `sessionFactory` depend on it too, so it waits once Infinispan has stopped, and before Tomcat looks **(call)** |
| `healdan-api/.../ApiServer.java` | `start` leaves the thread with no bus of its own, as CXF's servlets leave a request's thread, rather than put back the one it had **(call)** |
| `healdan-storage/.../backend/S3Backend.java` | Its three reads ask for a stream with no first-byte timeout, so the SDK starts no timer thread, and its client has the interceptor below **(call)** |
| `healdan-storage/.../backend/SdkThreadState.java` (new) | An SDK interceptor that clears the XML parser's `ThreadLocal` as each call ends, on the thread that made it, found by name as the SDK keeps it private **(call)** |

Closing DBCP's pool also closes its connections as Tomcat stops, so PostgreSQL sees them end rather than drop when the
container does.

The schedulers start again with each context, as the tests make many in one JVM, and the restart is harmless on a
server, where they're running already.

`InfinispanThreads` joins the threads, which it finds by the names Infinispan gives them (`blocking-thread--p3-t2`: the
pool's component, an empty node name, the pool's number and the thread's). Waiting for the pool's termination wouldn't
do: `EnhancedQueueExecutor` releases those who wait for it before its last thread has unregistered its MBean and ended.
The wait covers all of Infinispan's pools, as none of them is waited for, though only the blocking one has been seen.
RxJava's evictor isn't waited for either, and is left so: traced, it ended a tenth of a millisecond after its shutdown,
loading nothing, and no run has reported it since `RxJavaThreads`.

Every read `S3Backend` opens is read at once by its caller, as before the SDK added the timeout, and a backend's calls
keep the SDK's own call timeouts. A parse after the clear makes its factory again, which costs little beside the call.

A thread with no bus of its own gets CXF's default bus, the Spring bus, when it asks for one, as before: the start-up
thread had no bus anyone chose.

## 4. Tests

- `ConnectionPoolTest` (`logicaldoc-core`, in `UPSTREAM_TESTS`): a DBCP pool with an evictor is closed by `close()`,
  and Commons Pool's evictor thread ends. It failed before the change.
- `SystemLoadMonitorTest` (`logicaldoc-core`, in `UPSTREAM_TESTS`): the tracker thread has ended when `stop()` returns.
  It failed before the change.
- `RxJavaThreadsTest` (`healdan-core`): the session factory depends on the bean, and RxJava's evictor thread ends as
  the context closes. It fails with the shutdown taken out.
- `InfinispanThreadsTest` (`healdan-core`): a thread of the blocking pool that ends a second after the pool's stop
  interrupts it has ended when the context's close returns, and the wait gives up at its limit. The first fails without
  the wait.
- `ApiThreadBusTest` (`healdan-api`): starting the servlet, and serving a request, leave no bus in the thread's
  `ThreadLocal`. Both failed before the change.
- `S3BackendTest#testTheSdkLeavesNothingBehind` (`healdan-storage`): a put, a read, a ranged read, a listing and a
  missing key leave the parser's factory cleared, and no thread named `response-input-stream-timeout-scheduler`. It
  fails with either half taken out, and fails too where a version of the SDK keeps the factory elsewhere.
- `docker/smoke-test.sh`, step 8: the first container is stopped before the `down`, and its output must reach Tomcat's
  last shutdown line, `Destroying ProtocolHandler`, with no `clearReferencesThreads` or `checkThreadLocalMapForLeaks`
  line.

On 2026-12-22 the stop was also repeated on real stacks, each stopped with `docker compose stop` more than two minutes
after a session had filled the caches, so that entries had expired. A Java agent made the load of
`ContextClassLoaderSavingRunnable` take 300 ms, so that every stop met the slow case:

| Image | Class load | Stops | With a `clearReferencesThreads` line |
| --- | --- | --- | --- |
| before the change | slowed | 5 | 5, each `blocking-thread--p3-t2` |
| with `InfinispanThreads` | slowed | 12 | 0 |
| with `InfinispanThreads` | as it is | 8 | 0 |
