# Healdan's own sign-in page: design

- **Date:** 2026-12-06
- **Status:** approved (owner, 2026-12-06).
- **Mockups:** [`2026-12-06-sign-in-page-mockups/`](2026-12-06-sign-in-page-mockups/README.md), which the owner reviewed in
  the browser on 2026-12-06.
- **Builds on:** the Classic Interface must-fix work (issue #345, PR #348, branch `claude/classic-must-fix`), whose
  `OwnPasswordResource` (`POST /v1/me/password`) this design reuses. Build this after #348 merges.

As in the roadmap, **(owner)** marks what the owner decided, and **(call)** marks Claude's proposal.

## 1. Intent

Healdan is retiring LogicalDOC's GWT Classic Interface: first for everyone but administrators (#345), and then GWT
altogether. The sign-in page is still LogicalDOC's GWT `login.jsp`, rebranded, with M4's provider buttons added. M6
decided that Healdan's own sign-in page comes before the old UI retires (owner, M6 spec §8). This design is that page:
Healdan's look, built like the User app and the Admin app, with no GWT, for every way into Healdan: both apps, the
Classic Interface while administrators still use it, old links, and the links in Healdan's emails. (owner: "part of our
deprecation of the old UI and GWT")

Reading today's page turned up faults the new page must not carry over (owner: "you are correct with the findings"):

- Before anyone signs in, the GWT page asks the server about whatever username was typed (`LoginService.getUser`), and
  the answer holds that account's name, email, whether it's enabled and why its last sign-in failed.
- **Lost your password?** (`LoginService.resetPassword`) says whether a username exists and whether an email matches it.
  Its email's link is built from the address the request named, so a forged request can send a link to another host.
  Opening the link (`/pswrecovery`, a `GET`) resets the password and emails a new one in plain text, so an email
  scanner that follows links resets it too.
- **Remember me** keeps the password itself in the browser's storage (`CookiesManager.saveLogin`).
- The password change at sign-in (`LoginService.changePassword`) checks the current password without the sign-in
  throttle, so it can be used to guess a password that has to change.

## 2. Goals, non-goals, anti-goals

### 2.1 Goals (done when)

- Every way into Healdan signs in at one page, `/signin/`, Healdan's own, and `login.jsp` is never drawn.
- The page does what today's page does that Healdan uses (§3), in the Split look (owner), Light and Dark.
- A password that has to change is changed on the page, and that change signs the person in.
- **Forgot Your Password?** sends one link, which leads to choosing a new password on the page (owner).
- None of the faults in §1 survives: the GWT page's routes that carry them are switched off (§10).
- No upstream file changes (call; §12.1).

### 2.2 Non-goals

- Retiring GWT, the GWT login module or the Classic Interface. The module stays compiled until GWT retires; it's
  simply never served (§10).
- Gating the Classic Interface to administrators (#345's block), and what Start In does for a non-admin once it's
  gated. The page lands where `Landing` says, as today.
- Two-factor sign-in, which CE Community doesn't have (feature 94 isn't declared).
- A firm's own name or logo on the page.
- Changing M4's provider sign-in, beyond where its refusals land and their wording (§6.5).

### 2.3 Anti-goals

- A page that says whether a username exists, or anything about an account, before its password is right.
- A password that travels by email, or a link that changes something when it's merely opened.
- A password route that the sign-in throttle doesn't count.
- A second copy of the apps' look drawn by hand, drifting from theirs (why §4 rules out server-drawn pages).

## 3. What today's page does, and what becomes of it

| Today | Becomes | Mark |
|---|---|---|
| Username and password form, posted to `j_spring_security_check` | The page's form, posted to `POST /api/v1/session` (§8) | call |
| The sign-in throttle (`HealdanThrottle`), `429` | The same throttle, through `SessionManager.newSession`; its words on the page | call |
| Provider buttons, the password form behind a link (`HealdanSignInButtons`, `/api/signin/<id>`) | The same, drawn by the page from `GET /v1/server` (§6.5) | owner (M4) |
| M4's refusals at `login.jsp?signin=<code>` | `/signin/?signin=<code>`, the same codes, worded "Contact an administrator." (§6.5) | owner |
| **Lost your password?**: two emails, the second with a password | **Forgot Your Password?**: one email, one link, choose your own (§6.3, §9) | owner |
| The forced change of an expired or temporary password (`LoginService.changePassword`) | A step on the page, which signs you in (§6.2), through `POST /api/v1/session/password` | owner (mockup), call |
| The legal documents' confirmation (`LegalsPopup`) | Dropped: nothing in Healdan can create a legal document (feature 68 isn't declared, and no script inserts one). An account that would need one is refused as "can't sign in now" | call |
| The language picker | Dropped: the apps are English only; the Classic Interface follows the account's language | owner (mockup) |
| Remember me | Dropped: the browser's password manager fills the form (§5) | owner (mockup) |
| "View the mobile web version" (a link to `login-mobile.jsp`, which the image doesn't have) and its `?switch` | Dropped: the page works on a phone | owner (mockup) |
| The version number, top left | Not shown. `GET /v1/server` still gives it, as the helper needs it | owner (mockup) |
| Messages above the form: setup needed, restart needed, database not connected, demo mode | Restart needed and an unreachable server, as a band (§6.4); the others never apply to Healdan's image | call |
| The return path (`RequestedUrl`, `ReturnPath`, `LoginLandingFilter`, `Landing`, Start In, old links' `login.jsp?docId=N`) | Unchanged, read by the new routes (§7.3) | call |
| The Classic Interface's own session (`j_spring_security_check`, the `SPRING_SECURITY_CONTEXT`) | The new routes hand the browser its session as M4's provider sign-in does, which the Classic Interface takes (§8.2) | call |

## 4. Approaches (owner: A)

- **A. Its own small app at `/signin/`.** A third app in the web workspace, beside the User app and the Admin app, with
  the same components and colours and a small servlet of its own. Every way in arrives at one address; it loads fast,
  carrying none of the User app's code; neither app has to learn to start without a session. It costs a third build
  output and servlet, both copies of what the two apps already have. **Chosen** (owner, 2026-12-06).
- **B. A page in `@healdan/shell`, drawn by both apps** at `/app/signin` and `/admin/signin`. No new build, but two
  addresses for one page (the email's link, old links and the Classic Interface would all pick the User app's);
  signing in would load the whole User app; both servlets and both apps' start-up would need a path drawn without a
  session, and the Admin app's servlet an exception to its administrator check on every request.
- **C. Pages drawn by the server,** like M4's done page: plain HTML forms, no JavaScript. The look drawn a second time
  by hand, outside the apps' components, and every step of the forced change and the reset a form post and a redirect
  with its state on the server.

## 5. The page (owner: Split)

The look the owner chose from three in [`look.html`](2026-12-06-sign-in-page-mockups/look.html) (A Card, B The App's
Bar, C Split):

- **A blue panel on the left,** in the top bar's colour (`--hd-topbar`), 250 pixels wide on a wide window: the mark on a
  white tile, large, and the name **Healdan** below it. At its foot, small, Healdan's credit and LogicalDOC's, as the
  GWT page and About have them (`HealdanCredits`; the root `CLAUDE.md` keeps LogicalDOC's credit through any rebrand):
  "© 2026 Healdan Project", "Based on LogicalDOC Community Edition", "© 2006–2027 LOGICALDOC Srl".
- **The form on the right,** on the window colour, about 270 pixels wide and centred: the heading **Sign In**, then
  **Username**, **Password** with an eye that shows what was typed, the **Sign In** button and the link **Forgot Your
  Password?**.
- **Light and Dark** follow the browser, as the apps do, from `@healdan/ui`'s tokens.
- **On a phone** (below 600 pixels, call), the panel becomes a band across the top, with the mark small beside the
  name, and the credits move under the form.
- **Fields:** `autocomplete="username"` and `current-password` (`new-password` in §6.2 and §6.3), so the browser's
  password manager fills and saves them; the focus starts in Username, or in Password when the username is kept.
  Enter submits; the button greys while the request is on its way.
- **Left off** (owner, from the mockup's note): Remember me, the language picker, the mobile-version link and the
  version number (§3).

## 6. The moments (owner: approved from the mockup)

The owner approved the moments in [`moments.html`](2026-12-06-sign-in-page-mockups/moments.html), with one change:
**"Ask an administrator." becomes "Contact an administrator."** (owner, 2026-12-06), here and in §6.5. The words below
are the mockup's, with that change.

### 6.1 Signing in, and its refusals

A refusal goes above the form, as a line with an icon on the danger tint; the username stays, the password empties and
takes the focus.

| When | Code (§8) | The page says | Mark |
|---|---|---|---|
| A wrong password, a username that doesn't exist, or a provider account given a password | `401 sign-in-failed` | "The username or password is wrong." | call |
| The throttle blocks the username or the address | `429 too-many-attempts` | "Too many failed sign-ins. Try again in 15 minutes." (the wait from the throttle's settings, as `AuthResource.throttled` words it) | call |
| The password is right, and CE's checks refuse the account: disabled, expired, inactive, outside its working hours, a type that can't sign in, or legal documents to confirm | `403 account-refused` | "This account can't sign in now. Contact an administrator." | owner (words), call |
| The password is right and has to change | `401 password-must-change` | No refusal: the page moves to §6.2 | owner (mockup) |

**Nothing is said about an account until its password is right** (call). CE's chain runs its account checks whatever
the password, so a disabled account's refusal would otherwise tell a guesser the account exists. The route asks
`HealdanThrottle.isPassword` first, as `AuthResource` does for `password-expired`, and answers `sign-in-failed` for
every refusal with a wrong password.

### 6.2 A password that has to change

A new account's temporary password, one an administrator reset, one that aged out (`password.ttl`), or one CE found too
weak at sign-in (`password.checklogin`). Once the right password is given:

- The page shows **Choose a New Password**, with "Your password has to change before you can sign in.", "Signing in as
  **pnair**", **New Password**, **Confirm New Password**, the button **Change Password and Sign In** and **Cancel**,
  which goes back to the form with the username kept.
- The button stays greyed until both are filled and match; a mismatch is said under Confirm as it's typed (as the apps'
  Change Password dialog, #348).
- The rules aren't listed up front: the server says which ones the new password breaks, in its own words, under New
  Password, as the apps' Change Password does: each `weak` rule, or `used-before` with its date.
- Changing it signs the person in: no second sign-in (owner, from the mockup).
- The page keeps the password given at the form in memory only, to send with the new one, and forgets it on Cancel, on
  leaving and once signed in.

### 6.3 Forgot Your Password? (owner: one link)

1. **The ask** (`/signin/forgot`, from the link under the form): "Give your username. Healdan emails a link to choose a
   new password to the address your account has.", **Username** (filled from the form when it has one), **Send the
   Link**, **Back to Sign In**.
2. **The answer,** the same for every username: **Check Your Email**, "If **pnair** is an account with an email address,
   a link to choose a new password is on its way. It works once, within 15 minutes." and "Nothing has changed yet: your
   password works until you choose a new one."
3. **The email** is CE's own `psw.rec2` template, "Request for password reset", which an administrator can reword, with
   its `$url` set to the new page at the server's public address (§9).
4. **The link opens** `/signin/new-password`: **Choose a New Password**, "Choose the password you'll sign in with from
   now on.", "For **pnair**", New Password and Confirm New Password, **Change Password and Sign In**, **Back to Sign
   In**. The rules' refusals are §6.2's. Saving signs the person in, and lifts a sign-in block on the username (as any new
   password does, through `ThrottleUserListener`).
5. **A link that's been used, or is older than 15 minutes:** **This Link Has Expired**, "A link to choose a new password
   works once, within 15 minutes of being sent. Ask for another.", **Send Another Link** (to step 1), **Back to Sign
   In**.

Opening the link changes nothing: only saving the new password does.

### 6.4 Other moments

- **After Sign Out** in either app: "You've signed out." above the form, as an information line (the apps go to
  `/signin/?signed-out`; call). The Classic Interface's own Sign Out goes to `login.jsp`, which shows the page without
  the line, as the filter can't tell a sign-out from a lapsed session.
- **A server that needs a restart** (`PluginRegistry.isRestartRequired()`, which a fresh install's first start sets
  and CE's `ApplicationListener` reads; `healdan-api` can't see the webapp's listener): a band across the top of the form's side, on the caution tint: "Healdan has to be restarted. Contact an
  administrator." The form stays usable, as today.
- **A server that doesn't answer** `GET /v1/server`: the form is drawn without providers, and a band says "Healdan isn't
  answering. Try again in a moment." (call)
- **An address that isn't secure** (`window.isSecureContext` false, as the apps check it): **Healdan Can't Open Here**,
  "This address isn't secure, so Healdan won't take a password here. Use the secure address.", **Open the Secure
  Address** with the address under it, from `GET /v1/server`'s `secureAddress`, looked up as #348's `InsecureAddress`
  does. With none, the shared sentence says to contact the administrator: `insecure.askAdmin` becomes "Contact your
  administrator for Healdan's secure address, which starts with https://.", in the apps too (owner's wording). **No
  form, and no Classic Interface link** (owner, from the mockup). This changes today: `login.jsp`
  takes a password over plain `http://`, and an administrator on such an address could reach the Classic Interface;
  with this page they can't sign in there. The routes refuse such a request anyway (§8.1).
- **Already signed in:** a page load of `/signin/` with an open web session goes to the landing (§7.3) at once (call).

### 6.5 Sign-in providers (M4)

- **With a provider on,** the form's side shows a button per provider in the Sign-In tab's order, labelled as the tab
  sets it, and the password form folds behind the link labelled by the setting ("Sign In with a Password" by default),
  as M4 §5.1 has it today. **Forgot Your Password?** is inside the folded form.
- A button is a link to `/api/signin/<id>`, unchanged.
- **M4's refusals land at `/signin/?signin=<code>`** instead of `login.jsp?signin=<code>` (`SignInResource.refused`),
  and `login.jsp?signin=<code>` still arrives there through the filter (§7.3). The message goes above the buttons. A
  code the page doesn't know gets the `provider` sentence, as today.
- **The wording** (owner): every sentence that ends "Ask an administrator." ends "Contact an administrator.", and
  "Try again, or ask an administrator." becomes "Try again, or contact an administrator.". That covers the new page,
  M4's server-side sentences (`SignInResource.MESSAGES` and `BAD_HELPER_REQUEST`, which the helper's done page shows)
  and the helper's own copy (`HelperSession`'s map), so a person sees the same words wherever they sign in (call on the
  reach). Other sentences in the apps that ask for an administrator are left for a separate sweep.

## 7. Where the page lives (owner: A; the rest call)

### 7.1 The app

- **`apps/signin`** (`@healdan/signin`) in `healdan-web/web`, a third app beside `apps/user` and `apps/admin`, with
  Vite and React, `@healdan/ui`'s components, tokens and catalogue, and `@healdan/api`'s types. It uses `@healdan/shell`
  for the mark and the insecure-address page's secure-address lookup, and nothing that needs a session; it needs no
  TanStack Query (plain `fetch` through a small client, call). ESLint's `healdan/no-app-imports-another` holds for it.
- **Its own catalogue,** `apps/signin/src/strings/en-US.ts`, every key `signin.`, through `createCatalogue`, as the
  Admin app's.
- **Addresses:** `/signin/` (the form and §6.2's step, which is no address of its own, as it holds a password in
  memory), `/signin/forgot` (§6.3 steps 1 and 2) and `/signin/new-password` (step 4, the link's token in the fragment,
  §9.2). Its own small router or plain history (builder's choice).
- **No PDF.js, no Query, no router shared with the apps.** The build should stay small: `check-dist.mjs` checks that
  none of the other apps' catalogues or code are in it.

### 7.2 `SignInPageServlet`

- `@WebServlet(urlPatterns = "/signin/*", loadOnStartup = 3)` in `healdan-web`, on `BuiltAppServlet`, serving the
  build from the jar's `healdan/app/signin`, as `AppServlet` serves the User app's: `index.html` for any path that
  isn't a file the jar holds; hashed files `private, max-age=31536000, immutable`; the page `no-store`; `setStatus`,
  never `sendError`; `503` with a line of plain text when the build isn't there.
- **Access:** anyone, signed in or not. A page load with an open web session (`WebSessionRoute.session`) redirects to
  the landing (§7.3), so a bookmark of the old page or a Back after signing in doesn't show the form. Unlike the apps'
  servlets, it never forgets the return path, which the sign-in is about to follow.
- **Policy:** `AppServlet`'s `Content-Security-Policy` with `frame-src 'none'` and `worker-src 'none'`, and
  `frame-ancestors 'none'` (call): it frames nothing and runs no worker.
- `/signin` (no slash) redirects to `/signin/`.

### 7.3 Every way in

| Way in | Today | With this design |
|---|---|---|
| A signed-out page of the User app or the Admin app | `AppServlet`/`AdminAppServlet` store `RequestedUrl`, redirect to `login.jsp` | The same, redirecting to `/signin/` |
| The apps' Sign Out (`PersonMenu`) | `goTo('/login.jsp')` | `goTo('/signin/?signed-out')` |
| The apps' Signed Out page's Sign In | the same address, which redirects | unchanged |
| `login.jsp` (the Classic Interface's own Sign Out and lapsed session, Spring Security's login page for `frontend.jsp`, `index.jsp`, bookmarks, old links' `login.jsp?docId=N`) | the GWT page, after `LoginLandingFilter` sets `RequestedUrl` | `LoginLandingFilter` does what it does today, then redirects to `/signin/`, passing on `signin` only. The JSP is never drawn |
| M4's refusals | `login.jsp?signin=<code>` | `/signin/?signin=<code>` |
| The reset email | `/pswrecovery?ticketId=…` | `/signin/new-password#…` (§9) |

**Where a sign-in lands** is unchanged: the HTTP session's `RequestedUrl` under `login.jsp`'s conditions, on this
server, else `Landing.page()`. **It stays on the name the person used** (call, from the builder check): the new routes
answer the landing as a path (the context path, the path and its query), as `login.jsp`'s relative `j_successurl` does
today, so someone at another name than the public address (`https://healdan.local`, an IP) keeps the session cookie
they were given. M4's callback keeps its absolute address at the public address, where its sign-in always happens
(`SignInResource.landing`, which the shared class keeps for it, §8.2). The already-signed-in redirect (§7.2) is a path
too. `ReturnPath`'s character rule
stays, though nothing writes the value into a script any more: it's what keeps a return path on this server. A
signed-in page load still forgets it (`AppServlet`, `AdminAppServlet`). Old links (`OldLink`, #345) keep working: the
filter stores their path form, and the landing follows it.

### 7.4 The build

- `healdan-web/pom.xml`'s Node build already runs `npm run build` for the workspace; the workspace's `build` script
  adds the sign-in app, and a third `maven-resources-plugin` execution, `copy-signin-app`, copies `apps/signin/dist/`
  into the jar's `healdan/app/signin`. With `-Dhealdan.web.skip=true` the copy does nothing and `/signin/` answers
  `503`, as the apps do.
- `npm run typecheck` adds `tsc -p apps/signin`; `scripts/workspace.test.mjs` checks the third app as it checks the
  others.
- **Notices:** `scripts/notices.mjs` already lists every package the workspace ships, the sign-in app's included, in
  `apps/user/dist/notices.txt`, which `AppServlet` serves to anyone; the credits link to `/app/notices.txt` as
  "Notices" (call).
- `.gitignore`'s `healdan-web/web/**/dist/` already covers its build.
- The Vite dev server: `apps/signin` gets `npm run dev` with the same proxy as the apps, for `/api`; the apps' proxies
  replace `/login.jsp` and `/j_spring_security_check` with `/signin` (the Developer Guide's The Web App).

## 8. The API's routes (call)

### 8.1 The routes

All under `/api/v1`, `@Public`, JSON, described in `openapi.yaml` and covered by `RouteCoverageTest` and `Contract`.
Each takes `WebSessionRoute.refusal(request)`'s rule for a change first (`Sec-Fetch-Site: same-origin`, an `Origin`
that is the public address's or the request's own, `X-Healdan-Client: web`), so another site can't sign a browser in
(login forgery), and answers `403 web-session-refused` when it's broken. None takes a device token: a Bearer header is
`403 web-session-only`.

| Route | Body | Answers |
|---|---|---|
| `POST /v1/session` | `username`, `password` | `200` `{ "landing": "…" }` with the session handed over (§8.2); `401 sign-in-failed`; `401 password-must-change`; `403 account-refused`; `429 too-many-attempts`; `422` for a missing member |
| `POST /v1/session/password` | `username`, `currentPassword`, `newPassword` | `200` `{ "landing": "…" }`, signed in; the refusals of `POST /v1/session` for the current password; `409 refused` when the password doesn't have to change ("Your password doesn't have to change. Sign in with it."); `422` with `newPassword` `weak` or `used-before` |
| `POST /v1/password-reset` | `username` | `202`, always, with no body, for any username (§9.1); `422` for a missing member |
| `POST /v1/password-reset/check` | `token` | `200` `{ "username": "…" }`; `410 link-expired` for a token that's unknown, used, replaced or past its time |
| `POST /v1/password-reset/complete` | `token`, `newPassword` | `200` `{ "landing": "…" }`, signed in; `410 link-expired`; `422` with `newPassword` `weak` or `used-before`; `429 too-many-attempts` when the address is blocked |

`GET /v1/server` (public, unchanged in its route) gains `forgotPassword` (boolean: §9.1's conditions) and
`restartNeeded` (boolean, `PluginRegistry.getInstance().isRestartRequired()`).

**`POST /v1/session`** calls `SessionManager.newSession(username, password, null, client)`, so CE's chain, its checks,
its session bookkeeping and Healdan's throttle (`HealdanThrottle.failed`) apply as on every password sign-in. A refusal
is mapped as `AuthResource` maps its own, with §6.1's rule: the throttle's first (`AuthResource.throttled`), then, only
when `HealdanThrottle.isPassword` says the password is right, `PasswordExpiredException` or `PasswordWeakException` as
`password-must-change` and any other `AuthenticationException` as `account-refused`; everything else `sign-in-failed`.
The username is passed as typed, so CE's `login.ignorecase` and its `impersonator>account` form behave as on today's
page. A web session already open in the HTTP session is closed before the new one is handed over.

**`POST /v1/session/password`** checks the throttle and the current password as `OwnPasswordResource.checkCurrent`
does (a wrong one counted as a failed sign-in of the account and from the address), then that the account is a
`DEFAULT` one whose password has to change (`UserDAO.isPasswordExpired`), refuses the impersonation form, stores the new
password as `OwnPasswordResource.store` does (CE's rules and history, `PASSWORDCHANGED` in the account's history, so
`TokenUserListener` and `ThrottleUserListener` run), closes the account's open sessions (`PersonSessions.closeAll`),
then signs in with the new password through `SessionManager.newSession` and hands the session over. The checks and the
store move out of `OwnPasswordResource` into a class both use (`PasswordChanges`, in `healdan-api`), with no change to
`POST /v1/me/password`'s behaviour.

### 8.2 Handing the browser its session

`SignInResource.signInBrowser` (a new HTTP session id against fixation, the `ldoc-sid` cookie, `saveSid`, the session
bound to the HTTP session as `LDSecurityContextRepository` binds a password sign-in's, a left-over
`SPRING_SECURITY_CONTEXT` dropped) and the landing move into one class (`BrowserSignIn`, call), which M4's callback and
the three new routes share: the landing as a path for the routes, and as an absolute address at the public address for
M4's callback (§7.3). So the Classic Interface takes a session from the new page as it takes one
from a provider today, and Sessions' Kill ends the HTTP session too. A session opened that the browser couldn't be
given is killed, as M4's callback does.

## 9. Reset links (owner: one link; the rest call)

### 9.1 Asking for one

- **Who gets an email:** an account of the default tenant, found by `UserDAO.getUser` as sign-in finds it (so
  `login.ignorecase` applies), that is `DEFAULT` source (a provider account's password isn't Healdan's), not a system
  account, enabled and with an email address. Anyone else: nothing is sent. The answer is `202` either way, given
  before the account is looked up: the lookup, the link and the email happen after it, on one background thread that
  takes the requests in turn (at most 100 waiting), so its timing says nothing of the account (code review of #351).
- **Per address:** while the sign-in throttle blocks the request's address, or once the address has asked ten times in
  15 minutes, whatever the usernames, the answer is `429 too-many-attempts` and nothing is sent, so one address can't
  make Healdan email every account (code review of #351).
- **Only with a public address.** The link is built from the server's public address (`server.url`, which
  `LOGICALDOC_PUBLIC_URL` sets), under `PublicAddress`'s own rule (`https://`, or plain `http://` on this machine or
  while `HEALDAN_SIGNIN_ALLOW_HTTP` is set), never from the address the request named, which a forged `Host` header
  could make another site's: `PublicAddress`'s fallback to the request's address isn't taken. Without one, the route
  sends nothing. The Install manual's Configuration page says so.
- **Only with outgoing email set up** (call, from the builder check): `OutgoingEmail.isSetUp()`, which
  `TemporaryPasswords` already asks, so an install still on CE's `localhost` mail server doesn't promise an email that
  never comes, or log a send failure at every request.
- **Only while CE's `gui.lostpassword.show`** (true as shipped) is on, the setting today's page follows.
- **Offered** (`GET /v1/server`'s `forgotPassword`) only when all three hold; otherwise **Forgot Your Password?** isn't
  drawn, `/signin/forgot` says "Contact an administrator to reset your password." with Back to Sign In, and the route
  sends nothing.
- **One live link per account:** a new request marks the account's unused links used, as does any change of the
  account's password, however it's made (`PasswordResetUserListener`; code review of #351), and a request less than a minute
  after the account's last link sends nothing (so the answer can't be used to flood someone's inbox).
- **The email:** CE's `psw.rec2` template through `OutgoingEmail.sendTemplate`, as `TemporaryPasswords` sends
  `psw.rec1`, in the account's language, `$url` the link, `$product` Healdan, `$user` the account, as CE's
  `resetPassword` fills it. A failure to send is logged at error with the account's id, so the Admin app's Errors
  shows it. The request is logged at info with the account's id, never the username typed.

### 9.2 The link and its table

- **The token** is 32 random bytes (`SecureRandom`), base64url, 43 characters.
- **The link** is `<public address>/signin/new-password#<token>`. The token is in the fragment, which browsers never
  send, so it's in no access log, proxy log or `Referer`; the page reads it and sends it in a `POST` body.
- **`hd_password_reset`**, a new Flyway migration (the next free version, V16 as this is written): `hd_id` (identity),
  `hd_tenantid`, `hd_userid`, `hd_hash` (the token's SHA-256, hex, unique), `hd_created`, `hd_expires` (15 minutes
  later), `hd_used` (`timestamp`, null until used or replaced). The token itself is never stored or logged. Rows past
  their time by more than a day are deleted at each request.
- **Completing:** one transaction locks the row (`for update`), checks it's unused and in time, stores the new password
  as §8.1's change does, and marks the row used. A refusal of the new password (`422`) rolls back, so the link still
  works for a better password. Then `PersonSessions.closeAll`, the sign-in with the new password and the handover, as
  in §8.1. `TokenUserListener` revokes the account's device tokens and `ThrottleUserListener` clears the username's
  count, as for any new password.
- **`check`** reads, never writes, and answers `410` for a token not found, used or past its time.

## 10. What's switched off, and what stays (call)

Switched off with `@WebFilter`s in `healdan-core` that answer `404`, so no upstream file changes. Spring Security's
filter chain, declared in `web.xml`, runs before any filter registered by annotation and passes these paths on, as it
passes `/login.jsp` on to `LoginLandingFilter` today:

- **`/pswrecovery`**, CE's reset that a `GET` triggers.
- **`/login/login`, `/login/security` and `/login/info`,** the GWT login module's RPC services, which only that page
  calls: `getUser`'s account details, `resetPassword`'s answers, `changePassword`'s unthrottled check of the current
  password, `getLegalsToConfirm` and `confirmLegal`. The module's static files stay, as the image still builds them.
Stays until GWT retires, unused: **`j_spring_security_check`,** the form route the GWT page posted to, which Spring
Security answers itself before any Healdan filter could refuse it (switching it off needs an edit to
`context-security.xml`, left to GWT's retirement; it signs in through `SessionManager`, so the throttle counts it, and
it follows whatever `j_successurl` it's sent once signed in); the GWT login module and its build, M4's hook in `LoginPanel` and
`HealdanSignInButtons`, and the upstream edits to `LoginServiceImpl.changePassword` and
`SecurityServiceImpl.changePasswordAtSignIn` (the aged-out password spec and #348). Removing them is GWT's retirement.
(Done: the Classic Interface's removal took them all, the two upstream edits when `logicaldoc-webapp` returned to
upstream's; `docs/superpowers/specs/2026-12-11-classic-interface-removal-design.md` §6.2.)

## 11. Security (calls)

- **Account details:** none before the password is right (§6.1); Forgot Your Password? answers the same for every
  username (§9.1).
- **Guessing:** every route that checks a password goes through the throttle and counts a wrong one (§8.1); the reset
  token is 256 random bits, single-use, 15 minutes.
- **Forgery:** the routes take the web-session rule (§8.1), so a page on another site can't sign a browser in or ask
  for a reset in its name; Tomcat's `SameSite=Lax` cookies stand behind it.
- **Fixation:** a new HTTP session id at every sign-in (§8.2).
- **Passwords in transit and at rest in the browser:** none by email; the page takes none at an insecure address
  (§6.4); none kept in the browser's storage; the §6.2 step's copy lives only in memory.
- **Host header:** the reset link comes only from the configured public address (§9.1).
- **Script injection:** the page's policy allows only the server's own scripts, React escapes values, and nothing from
  the address is drawn as HTML (`?signin=` picks one of the page's own sentences).
- **Framing:** `frame-ancestors 'none'`.

## 12. Upstream files, fork-owned files and docs pages

### 12.1 Upstream files

None (call). The redirects are Healdan filters and servlets registered by annotation; the GWT page and CE's RPCs are
left in place and refused, not edited; `logicaldoc-webapp/pom.xml` already ships `healdan-web`'s plugin zip, whose jar
gains the sign-in app; `.gitignore` already covers the build. `docs/reference/upstream-edits.md` needs no new row; its
rows for `LoginPanel`, `LoginServiceImpl` and `SecurityServiceImpl` gain a note that the page they serve is no longer
drawn (§10).

### 12.2 Fork-owned files

- **New:** `healdan-web/web/apps/signin/` (the app, its catalogue, tests and Vite config); `healdan-web`'s
  `SignInPageServlet` and its test; `healdan-api`'s session, password and reset resources (in `SessionResource` and a
  `PasswordResetResource`, call), `BrowserSignIn`, `PasswordChanges`, their models and tests; `healdan-core`'s
  `PasswordResets` (the table's store and the email), the migration, the switching-off filters and their tests;
  `healdan-web/web/e2e/signin-page.spec.ts` (§13).
- **Changed:** `SignInResource` (the refusal's address, the shared handover, the wording), `OwnPasswordResource` (the
  shared checks), `ServerResource` and `ServerInfo` (`forgotPassword`, `restartNeeded`), `openapi.yaml`,
  `LoginLandingFilter` (the redirect), `AppServlet` and `AdminAppServlet` (`/signin/`), `PersonMenu`
  (`/signin/?signed-out`), the apps' Vite proxies, `healdan-web/pom.xml` (`copy-signin-app`), the workspace's
  `package.json` scripts, `scripts/check-dist.mjs`, `scripts/workspace.test.mjs`, the e2e
  helpers' `signIn` and every spec that opens `/login.jsp`, the helper's `HelperSession` and its tests (the wording),
  `docker/smoke-test.sh`, `docker/tests/test-image.sh`, `test-overlays.sh`, `test-signin.sh` and `test-web.sh`, the
  CLAUDE.md files (`healdan-web`, `healdan-api`, `healdan-core`, `docker`), `docs/ROADMAP.md`,
  `docs/reference/healdan-api-inventory.md` and `docs/reference/logicaldoc-ce-capability-map.md`.

### 12.3 Docs pages (`site/content/`)

- **User Guide:** Signing In (rewritten, with new pictures: the page, with a provider, a refusal, the forced change,
  Forgot Your Password?; Remember me and the language picker gone; "Contact an administrator." in the refusals' table);
  Your Profile and Password (Forgot Your Password? by link; the forced change on the sign-in page); The Classic
  Interface (signing in there goes through the same page).
- **Install manual:** Configuration (Forgot Your Password? needs `LOGICALDOC_PUBLIC_URL` and outgoing email); Sign-In Providers
  (the page's buttons and refusals, the wording; pictures); Troubleshooting (the page at an `http://` address; restart
  needed); Known Limitations if anything changes there; Upgrading (people's saved Remember me data is no longer used;
  a bookmark of `login.jsp` still works).
- **Admin Guide:** Healdan Settings (the sign-in labels, where the page shows them).
- **Developer Guide:** The Web App (the third app, its servlet, policy and dev server), API (the five routes,
  `GET /v1/server`'s two members), How Healdan Extends LogicalDOC (the filters that switch CE's routes off, the reset
  table), Tests (the e2e sign-in helper), Building From Source (the third build output).

## 13. Verification

### 13.1 Automated

- **`healdan-api`:** each route's answers in §8.1, through `ApiTestCase`: the same `sign-in-failed` for a wrong
  password, an unknown username, a provider account and a disabled account with a wrong password; `account-refused`
  only with the right password; `password-must-change` for the flag and for age; the throttle counting wrong passwords
  at `POST /v1/session` and `POST /v1/session/password`, and blocking both; the session handed over (the CE session in
  the HTTP session, a new HTTP session id, the cookie) and the landing (`RequestedUrl`, an old link, Start In); the
  web-session rule refusing a cross-site request and a device token; `POST /v1/me/password` unchanged.
- **Reset links:** `202` for an unknown username, a provider account, a disabled one and one without an email, with no
  email sent; the link built from the public address and never the request's (the test context's `server.url`,
  `http://localhost:8080`, passes `PublicAddress`'s rule); nothing sent without one, without outgoing email set up, or
  while `gui.lostpassword.show` is off, and `forgotPassword` false in each case; one live link per account and the minute's wait; the token never stored or logged;
  `check` and `complete` refusing used, replaced and late tokens with `410`; a `422` leaving the link usable; a
  completed reset signing in, revoking device tokens, closing sessions and lifting a block; two completes of one link at
  once, of which one wins.
- **`healdan-core`:** the migration; the filters answering `404` for `/pswrecovery` and the three `/login/*` RPCs;
  `LoginLandingFilter` redirecting with the return path set, with `?docId=N`, with `?switch`, and passing on `signin`.
- **`healdan-web`:** `SignInPageServletTest` (any path to `index.html`, the policy, the headers, `503` unbuilt, the
  redirect when signed in); `AppServletTest` and `AdminAppServletTest` redirecting to `/signin/`.
- **The app (Vitest):** each moment of §6 drawn from a fake API, with the focus where §5 and §6.1 put it; the forced
  change's password kept in memory only (nothing in the browser's storage); the fragment's token read and the address
  cleaned of it; the insecure page drawing no form.
- **Browser specs:** `signin-page.spec.ts` on the smoke stack, in Chromium and WebKit: signing in lands in the app, and
  at a link's address; a refusal; the forced change (an administrator's reset through the Admin API, then signing in
  with it); Sign Out's line; the Classic Interface's `frontend.jsp` reached through the page; and, as the smoke stack
  sets no public address and has no mail server, Forgot Your Password? not drawn there (call, from the builder check).
  The reset's steps are covered by the Java tests, the app's Vitest tests and the owner's acceptance (§13.2, 4) until
  the stack can send mail (§15). Every spec signs in through the new page (`helpers.ts`'
  `signIn` finds the fields by their labels), and `test-signin.sh`'s provider checks land at `/signin/?signin=…`.
- **Axe:** `a11y.spec.ts` checks the page in each moment it can reach.

### 13.2 Manual acceptance (owner)

1. Sign in with a password in Light and in Dark, on a wide window and on a phone; the page matches the mockups.
2. A wrong password, then five, then the right one: the words of §6.1, then the block.
3. An administrator resets a password in the Admin app; signing in with it asks for a new one and signs in.
4. Forgot Your Password? on the owner's server, which can send email: the email, its link, a new password, signed in;
   the same link again: This Link Has Expired.
5. Sign in through the provider; a refused provider sign-in shows "Contact an administrator."
6. An old link (`/display?docId=N`) signed out lands on the document after signing in.
7. As an administrator, the Classic Interface's Sign Out, then signing in again from the page, reaches the Classic
   Interface through its link.
8. The `http://` address shows no form and offers the secure one.

## 14. Left to the builder

- The app's router, its client for the five routes, and how it shares the mark and the secure-address lookup with
  `@healdan/shell` without pulling in what needs a session.
- The phone breakpoint, and the panel's exact sizes, within §5.
- The names `BrowserSignIn`, `PasswordChanges`, `PasswordResets` and `PasswordResetResource`.

## 15. Open after this design

- **A mail catcher and a public address on the smoke stack,** so the browser spec and Axe can follow the reset link
  end to end. Until then the Java and Vitest tests and the owner's acceptance (§13.2, 4) cover it.
- **The other "ask an administrator" sentences** in the apps (§6.5), if the owner wants them swept.
- **Report to LogicalDOC** the `/pswrecovery` and `LoginService.getUser` findings of §1 (call; the owner's to send).
- **`j_spring_security_check`** is switched off with the rest of GWT's sign-in, by an edit to `context-security.xml`.

## 16. Decisions made in this session

| # | Decision | By |
|---|---|---|
| D1 | The page is part of retiring the old UI and GWT, and the faults found in today's page are real | owner |
| D2 | The Split look, of three shown | owner |
| D3 | Remember me, the language picker, the mobile link and the version number left off | owner (from the mockup's note) |
| D4 | Forgot Your Password? sends one link and the person chooses their own password | owner |
| D5 | The moments as drawn: refusals, the forced change signing in, the reset's steps, Sign Out's line, the restart band, no form at an `http://` address | owner |
| D6 | "Contact an administrator." in place of "Ask an administrator." | owner |
| D7 | Its own small app at `/signin/` | owner |
| D8 | That wording reaches M4's provider refusals in the helper and its done page too | call |
| D9 | Nothing about an account until its password is right | call |
| D10 | The routes, their codes and the shared handover (§8) | call |
| D11 | The reset link only from a configured public address, in the fragment, hashed in its own table, one live per account | call |
| D12 | `/pswrecovery` and the GWT login RPCs answer `404`; `j_spring_security_check` stays until GWT retires | call |
| D13 | Legal documents' confirmation dropped | call |
| D14 | No upstream file changes | call |
| D15 | A sign-in lands on the name the person used; M4's callback keeps the public address | call (builder check) |
| D16 | Forgot Your Password? is offered only with a public address, outgoing email set up and `gui.lostpassword.show` on | call (builder check) |
| D17 | The browser specs don't follow the reset link until the smoke stack can send mail | call (builder check) |
