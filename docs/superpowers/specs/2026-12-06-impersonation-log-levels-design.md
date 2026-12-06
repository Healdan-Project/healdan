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
entrypoint adds it to an older install's `log.xml` while `com.logicaldoc.core.security` is at `warn` there, so both
lines still reach `dms.log`. Where an administrator set that package to `error` and the install has no logger of the
chain's own, neither line reaches `dms.log` any more, where both did at error. Neither reaches the Errors screen, which
catches error and above.

**(call, from the pull request's review)** A sign-in as an account that doesn't exist is refused as one that doesn't
allow it, with the same warning, where CE threw a `NullPointerException`. And one as an account that couldn't sign in
itself (disabled, expired, of a type that can't sign in, with a password that has to change, or inactive for too long)
is refused with a warning naming why, where CE signed in as it: so disabling a leaver shuts out their impersonators
too. Unlike CE's `DefaultAuthenticator.validateUser`, the check changes nothing on the account, and leaves out the
password's strength and the legals to confirm, which are the account's own to answer.

## 3. The change

| File | Change |
| --- | --- |
| `logicaldoc-core/.../security/authentication/AuthenticationChain.java` (upstream) | `handleImpersonation`'s line for an allowed sign-in as another account logs at info, and its line for a refused one at warn; an account that doesn't exist, or that couldn't sign in itself (`impersonationRefusal`), is refused |
| `logicaldoc-core/.../security/spring/LDAuthenticationProvider.java` (upstream) | a sign-in the chain refused without an exception, such as one as another account, is `BadCredentialsException("badcredentials")`, where `session.getUser()` threw a `NullPointerException` whose text the failure handler logged as a second warning |

## 4. Tests

- `NormalEventsInfoTest` (`logicaldoc-core`, Healdan's, in CI's `UPSTREAM_TESTS`): `admin>boss` with `admin`'s
  password signs in as `boss`, with `admin` as its impersonator, and logs info and no warning once `boss` lists
  `admin`; while it doesn't, it's refused and logs a warning and no error. The server's `log.xml` lets the chain's info
  through. Both new tests fail on CE's code. `admin>nosuchuser` is refused with the warning and no error, and so is
  `admin>boss` once `boss` lists `admin` but is disabled; the form sign-in's provider answers a refused `admin>boss`
  with `BadCredentialsException`. Those three fail on CE's code too.
- `docker/smoke-test.sh` isn't changed: its step 8 checks the levels of what the stack logs, and no step signs in as
  another account. Adding one would lengthen the image's CI for what the test above and the `log.xml` check cover.

## 5. Left as they are

- CE builds a `ForbiddenImpersonationException` for a refused sign-in as another account and never throws it, so the
  throttle doesn't count the refusal. The password is the account's own and right, so a refusal guesses nothing.
  Throwing it would change what each sign-in route answers, for its own decision.
- A refused sign-in as another account writes no user history, so the Audit Trail doesn't list it, and with this
  change the Errors screen doesn't either: the Server Log's warning is its only record.
