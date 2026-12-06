# Logging a sign-in as another account as info or a warning: design

- **Date:** 2026-12-06
- **Status:** proposed (Claude, 2026-12-06), with the levels the owner chose. The owner decides on the pull request.

**(owner)** marks what the owner decided, and **(call)** marks Claude's proposal.

## 1. Why

LogicalDOC lets one account sign in as another that lists it as an allowed impersonator: `a>b` as the username, with
`a`'s password. `AuthenticationChain.handleImpersonation` logs both outcomes at error, with no exception:

| When | What it says |
| --- | --- |
| `b` lists `a` | "User a impersonates b" |
| `b` doesn't list `a` | "User a not allowed to impersonate b" |

The Admin app's Errors screen lists every error the server logs. `ErrorCapture` leaves out only the chain's errors
that carry an `AuthenticationException`, so each of these lines is a fault there. A refused one returns no user and
throws nothing, so the sign-in throttle doesn't count it either: anyone with their own right password could add one to
the Errors screen as often as they liked. Found in the final review of Healdan's sign-in page (#351), which routes the
page's sign-in through the chain as LogicalDOC's did.

## 2. The levels

**(owner, 2026-12-06)** An allowed sign-in as another account is a normal event, like any sign-in, so it's info. A
refused one is a failed sign-in, which stays a warning (§3 of `2026-12-03-normal-events-info-design.md`): unusual, and
worth a look in the log, but not a fault.

The webapp's `log.xml` gives `AuthenticationChain` a logger of its own at info (§2 of the same spec), and the
entrypoint adds it to an older install's `log.xml`, so both lines still reach `dms.log`. Neither reaches the Errors
screen, which catches error and above.

## 3. The change

| File | Change |
| --- | --- |
| `logicaldoc-core/.../security/authentication/AuthenticationChain.java` (upstream) | `handleImpersonation`'s line for an allowed sign-in as another account logs at info, and its line for a refused one at warn |

## 4. Tests

- `NormalEventsInfoTest` (`logicaldoc-core`, Healdan's, in CI's `UPSTREAM_TESTS`): `admin>boss` with `admin`'s
  password signs in as `boss`, with `admin` as its impersonator, and logs info and no warning once `boss` lists
  `admin`; while it doesn't, it's refused and logs a warning and no error. The server's `log.xml` lets the chain's info
  through. Both new tests fail on CE's code.
- `docker/smoke-test.sh` isn't changed: its step 8 checks the levels of what the stack logs, and no step signs in as
  another account. Adding one would lengthen the image's CI for what the test above and the `log.xml` check cover.

## 5. Left as they are

- CE builds a `ForbiddenImpersonationException` for a refused sign-in as another account and never throws it, so the
  throttle doesn't count the refusal. The password is the account's own and right, so a refusal guesses nothing.
  Throwing it would change what each sign-in route answers, for its own decision.
