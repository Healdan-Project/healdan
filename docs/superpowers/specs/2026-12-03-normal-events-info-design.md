# Logging normal events as info: design

- **Date:** 2026-12-03
- **Status:** proposed (Claude, 2026-12-03). The owner decides on the pull request.

**(owner)** marks what the owner decided, and **(call)** marks Claude's proposal.

## 1. Why

**(owner)** A warning means something unusual happened. A normal event, such as signing in, is info, like an audit
trail. LogicalDOC logs these as warnings:

| When | What it says |
| --- | --- |
| Every shutdown | "Shutting down the application", "Application stopped", "Closing the indexer", "Driver … unregistered", "Killed thread …" |
| The index's upkeep | "Started" and "Finished optimization of the index", "Checking" and "Finished checking index" |
| Setting up sign-in | "Added authenticator …", "Authentication chain initialized" |
| Signing in and out | "Created new session …", "Killed session …", "Session … expired" |

## 2. Keeping the sign-in lines

`log.xml` keeps `com.logicaldoc.core.security` at `warn`, so a sign-in line at info would disappear. Three loggers get a
level of their own, `info`, rather than the whole package, which would add lines about redirects and clean-ups
**(call)**. `Session` at info adds two lines a session, "has been started" and "was closed".

An install keeps its own `log.xml` in the conf volume. So the entrypoint adds a missing logger at each start, as it
does LogicalDOC's allowed commands **(call)**. It adds one only while the package is at `warn`, and never changes a
level an administrator set.

## 3. The changes

| File | Change |
| --- | --- |
| `logicaldoc-core/.../security/SessionManager.java`, `Session.java`, `authentication/AuthenticationChain.java` (upstream) | the lines in §1's table log at info |
| `logicaldoc-core/.../searchengine/StandardSearchEngine.java` (upstream) | the same |
| `logicaldoc-webapp/.../web/listener/ApplicationListener.java` (upstream) | the same |
| `logicaldoc-webapp/src/main/resources/log.xml` (upstream) | the three loggers at info |
| `docker/entrypoint.sh` | adds the three loggers to an older `log.xml` |

A failed sign-in, a suspected attack and an expired password stay warnings.

## 4. Tests

- `NormalEventsLogTest` (`healdan-core`): the sign-in and index lines are info, and the server's `log.xml` has the
  loggers.
- `docker/smoke-test.sh`, step 8: the loggers are added to an older `log.xml`, and `dms.log` holds shutdowns and
  sign-ins as info and none as warnings.
