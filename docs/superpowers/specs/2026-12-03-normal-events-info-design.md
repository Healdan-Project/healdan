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
**(call)**. `Session` at info adds two lines a session, "has been started" and "was closed". A logger's own level also
holds below the package's, so the package at `debug` doesn't reach the three: the Install manual's Log Levels says to set
them to `debug` too to look into a sign-in.

These lines become a record of who signed in, so they name a session by the last eight characters of its id
(`Session.sidLabel`), not the whole id, which lets anyone who reads the log act as its user **(call)**. So do the other
lines at info and warning that named one whole: the Classic Interface's sign-out, the upload folder's clean-up as a
session ends (whose folder's name is the id), and `ApiTokens`' failure to end a revoked device's session; and
`SessionManager`'s two debug lines, as the three loggers are the ones to set to `debug`. Other debug lines, such as
`com.logicaldoc.core.security.spring`'s, still give the whole id: the Install manual says so. And
`SessionManager.kill` closes only an open session: CE closed one that had already ended too, as evicting a session past
the 50 it keeps in memory does, which logged a second sign-out and wrote one to the user's history, the Admin app's
Audit Trail **(call)**.

An install keeps its own `log.xml` in the conf volume. So the entrypoint adds a missing logger at each start, as it
does LogicalDOC's allowed commands **(call)**. It adds one only while the package is at `warn`, and never changes a
level an administrator set. It reads attributes in either quote, and the package's level from its own start tag, not an
`AppenderRef`'s. It adds a logger only before a `</Loggers>` on a line of its own, and only when there's one such line,
as log4j takes the last of two loggers with one name; otherwise it leaves the file and logs a warning, which the
Install manual's Troubleshooting lists.

## 3. The changes

| File | Change |
| --- | --- |
| `logicaldoc-core/.../security/SessionManager.java`, `Session.java`, `authentication/AuthenticationChain.java` (upstream) | the lines in §1's table log at info; `SessionManager` and `Session` name a session by `Session.sidLabel`, and `SessionManager.kill` closes only an open session (§2) |
| `logicaldoc-core/.../searchengine/StandardSearchEngine.java` (upstream) | the same |
| `logicaldoc-webapp/.../web/listener/ApplicationListener.java` (upstream) | the same |
| `logicaldoc-webapp/.../web/service/SecurityServiceImpl.java`, `web/UploadServlet.java` (upstream) | the sign-out's line, and the upload folder's clean-up's, name a session by `Session.sidLabel` (reverted, with `SessionIdLogTest`, when `logicaldoc-webapp` returned to upstream's: `docs/superpowers/specs/2026-12-11-classic-interface-removal-design.md` §6.2) |
| `healdan-core/.../token/ApiTokens.java` | the same, when it can't end a revoked device's session |
| `logicaldoc-webapp/src/main/resources/log.xml` (upstream) | the three loggers at info |
| `docker/entrypoint.sh` | adds the three loggers to an older `log.xml` |

A failed sign-in, a suspected attack and an expired password stay warnings.

## 4. Tests

- `NormalEventsLogTest` (`healdan-core`): the sign-in and index lines are info and name no session by its whole id,
  killing a session that ended logs and records nothing, and the server's `log.xml` has the loggers.
- `SessionIdLogTest` (`logicaldoc-webapp`): the Classic Interface's sign-out and the upload folder's clean-up name no
  session by its whole id.
- `SessionManagerTest` and `StandardSearchEngineTest` (`logicaldoc-core`), and `SessionIdLogTest`, added to CI's
  `UPSTREAM_TESTS`.
- `docker/smoke-test.sh`, step 8: the loggers are added to an older `log.xml`, and `dms.log` holds shutdowns and
  sign-ins as info and none as warnings.
