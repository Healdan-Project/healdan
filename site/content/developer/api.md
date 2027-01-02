---
title: API
weight: 8
---

Healdan has a JSON API for clients such as Office add-ins. The same server runs it as runs the web page, under
`/api` at your install's address.

{{< callout type="warning" >}}
**No compatibility promises yet.** Until Healdan's initial
[roadmap](https://github.com/Healdan-Project/healdan/blob/master/docs/ROADMAP.md) is complete, any endpoint can be
renamed or reshaped when one of Healdan's own clients needs it to. Build against the description file of the
server you're talking to.
{{< /callout >}}

## The Description File and the Docs Page

- **`/api/v1/openapi.yaml`** describes every endpoint, in OpenAPI 3.1, but the Admin app's (see
  [The Admin App's Routes](#the-admin-apps-routes)). It's the contract: Healdan's tests check every answer an
  endpoint gives them against it, and fail on an endpoint it leaves out. Generate your client's types from it. Its
  paths start at `/api`, so `/v1/server` in the file is `/api/v1/server`.
- **`/api/docs/`** shows the file as a page you can browse, with **Try it out** on each endpoint. Healdan serves the
  page itself, so it loads nothing from the internet. To call an endpoint that needs a sign-in, sign in with
  `POST /v1/auth/tokens` first, then paste the token into **Authorize**.

Every path below starts with `/api/v1`.

## Two Ways In

The API signs a request in one of two ways:

- **A device token,** for a client on a computer, such as the Healdan Helper. The client sends it as
  `Authorization: Bearer`. Most of this page is about tokens. The Office add-ins and the LibreOffice extension hold
  none: they work through the helper.
- **The browser's web session,** for Healdan's own pages, which the server serves from its own address. The page
  sends no token: the browser sends its session cookie, and the session is the one the sign-in page opened, the
  same as the web page's.

A request with a Bearer `Authorization` header goes by that header alone, and never by its cookies. Another scheme's,
such as the Basic credentials a browser sends to a proxy in front of Healdan, signs nothing in. The web session is
let in only when all of these hold:

1. **No Bearer `Authorization` header.**
2. **`Sec-Fetch-Site: same-origin`.** Browsers send this Fetch Metadata header with their requests, and say
   `same-origin` only when a page from the same origin made it. A request without the header, from an old browser
   or from no browser, isn't let in. Nor is the one request WebKit sends without it, Safari's included: a link with
   the `download` attribute, whose request has the cookie and no Fetch Metadata header at all, so a page downloads
   another way (see [Working with a Document](../the-web-app/#working-with-a-document)).
3. **An `Origin`, when there is one, is the server's own.** That's the origin of the public address
   (`LOGICALDOC_PUBLIC_URL`) when Healdan has one it can use (see [Sign-In Pages](#sign-in-pages)), or the scheme
   and `Host` the request came to, so another name for the server, such as its address on the office network, works
   too. A port that is the scheme's own, 443 for `https` and 80 for `http`, is the same whether it's written or not.
   Behind a proxy that rewrites `Host`, set the public address.
4. **A change sends `X-Healdan-Client: web`.** That's every `POST`, `PATCH`, `PUT` and `DELETE`, in any case. Another site's page
   can't add a header to a request to Healdan without a CORS preflight, and the API never allows one with cookies
   (see [Calling the API from Another Origin](#calling-the-api-from-another-origin)). A `GET` needs no header, so
   downloads, thumbnails and previews work as plain navigations and images. The method is the request's own: CXF's
   `_method` parameter and `X-HTTP-Method-Override` header are off, so a `GET` never becomes a change.
5. **The HTTP session holds an open web-page session.** Tomcat finds the HTTP session by its `JSESSIONID` cookie,
   which is HttpOnly, and the sign-in page keeps the web-page session's id in it. The API never takes that id from
   a `sid` parameter or header, or from the `ldoc-sid` cookie, though LogicalDOC's own routes do.

A same-origin request that breaks one of these rules is `403 web-session-refused`: signing in again wouldn't mend
it, so a page mustn't take it for a sign-out. One with no open session is `401 unauthenticated`, with no
`WWW-Authenticate` challenge. A request with no Bearer `Authorization` header that isn't a same-origin browser
request is answered as a client with no token is, `401` with `WWW-Authenticate: Bearer`.

- **The account is checked on every request,** as for a token: one disabled, expired or deleted since the sign-in
  is `401`, though its session is still open.
- **Every request renews the session,** so it stays open while the page is in use, and lapses after
  `session.timeout` without one (30 minutes as shipped). No one signs in on this route, so the
  [sign-in throttle](#the-sign-in-throttle) doesn't come into it.
- **There's no token.** `GET /auth/tokens` lists your tokens with none `current`, and
  `DELETE /auth/tokens/current` is `403 token-only`. A session a client handed over is the exception (see
  [Handing a Device's Sign-In to a Web View](#handing-a-devices-sign-in-to-a-web-view)).
- **Signing out** is `DELETE /session`: it closes the web-page session and ends the HTTP session, so that browser
  is signed out of the web page too. A token gets `403 web-session-only` there.
- **The web session is no device** (see [Check-Outs and Devices](#check-outs-and-devices)), but for a session a
  client handed over, whose check-outs are held on its token's device.

## Signing In

A client signs in once with a username and password, and gets a device token. From then on it sends only the
token, as `Authorization: Bearer`. With `curl`, against a stack on your own machine:

```bash
BASE=http://127.0.0.1:8080        # or your install's address, such as https://docs.example.org
curl -s -X POST "$BASE/api/v1/auth/tokens" -H 'Content-Type: application/json' \
  -d '{"username": "pnair", "password": "…", "name": "Word on Office PC"}'
```

The answer is `201`:

```json
{
  "token": "hd_bm90LWEtcmVhbC1kZXZpY2UtdG9rZW4tZXhhbXBsZSE",
  "id": 12,
  "name": "Word on Office PC",
  "expiresAt": "2027-10-24T09:15:00Z",
  "user": { "id": 7, "username": "pnair", "name": "Priya Nair", "email": "priya.nair@ashcombe-reeve.example", "language": "en", "admin": false, "hasPassword": true }
}
```

Then:

```bash
TOKEN=hd_…
curl -s "$BASE/api/v1/me" -H "Authorization: Bearer $TOKEN"
```

- **The token is shown only once,** in that answer. Keep it as you would a password, in the system's keychain for
  example. A client never needs to keep the password.
- **Only the token signs a client's request in.** The API ignores `sid`, Basic authentication and `X-API-KEY`, and
  takes the browser's session only from Healdan's own pages, on the rule in [Two Ways In](#two-ways-in), so another
  site's page can't make your browser call it with your sign-in.
- **The token works only in the API,** under `/api`. LogicalDOC's own services refuse it (see
  [below](#logicaldocs-web-services-and-api-keys)).
- **`GET /server`** needs no sign-in. A client calls it first, to check that it's talking to Healdan and to see how
  it can sign in (see [Signing In Through a Provider](#signing-in-through-a-provider)).
- **A refused sign-in:** `401 sign-in-failed` never says whether the username or the password was wrong, or that
  the account can't sign in. `401 password-expired` means the password has to be changed in the web page first,
  which Healdan's sign-in page does itself (see [The Sign-In Page's Routes](#the-sign-in-pages-routes)).
- **`hasPassword`** says whether the account signs in with a password of Healdan's own, which it can change (see
  [Changing Your Own Password](#changing-your-own-password)). It's false for an account linked to a sign-in
  provider.

## Signing In Through a Provider

When an administrator turns a sign-in provider on, such as Microsoft Entra ID, `GET /server` lists it:

```json
{
  "product": "Healdan",
  "version": "9.3.2",
  "apiVersion": "v1",
  "labels": { "matter": "Matter", "matters": "Matters" },
  "signIn": ["password", "provider"],
  "providers": [{ "id": "entra", "label": "Sign In with Microsoft" }],
  "passwordLabel": "Sign In with a Password",
  "secureAddress": "https://healdan.example",
  "forgotPassword": true,
  "restartNeeded": false
}
```

- **`providers`** are the providers people can sign in through, in the order their buttons go in. With none on,
  it's empty and `signIn` is `["password"]`. A client shows a button for each, labelled with its `label`, and
  the password form behind a link labelled `passwordLabel`.
- **`secureAddress`** is where Healdan's web pages work, when that address starts with `https://`: the public
  address (`LOGICALDOC_PUBLIC_URL`), or, when there's none, the address the request was made to, with the install's
  path and no slash at the end. It's null when there's no such address. The apps' page for an address that isn't
  secure offers it.
- **`forgotPassword`** says whether the sign-in page offers **Forgot Your Password?**: the public address is set
  (`LOGICALDOC_PUBLIC_URL`, as `https://`, or plain `http://` on this machine), outgoing email is set up, and
  LogicalDOC's `gui.lostpassword.show` is on. A client that draws a sign-in doesn't offer a reset when it's false.
- **`restartNeeded`** says whether a plugin was installed that needs a restart of the server before it works, so the
  sign-in page says so.
- **An account that signs in through a provider has no password.** A password sign-in for it gets
  `401 sign-in-failed`, in the same words as a wrong password, so the answer doesn't say the account is linked.

A desktop client, such as the Healdan Helper, signs in through the system browser and a loopback redirect
(RFC 8252), then exchanges a one-time code for its device token:

1. **It gets ready.** It makes a PKCE verifier and its `S256` challenge (RFC 7636), and a state of 1 to 128
   letters, digits, `-`, `.`, `_` and `~`. It listens on `http://127.0.0.1:<port>/` or `http://[::1]:<port>/`.
2. **It opens the system browser** at
   `/api/signin/<id>?client=helper&redirect_uri=http://127.0.0.1:<port>/&state=<state>&code_challenge=<challenge>&code_challenge_method=S256`.
   The `redirect_uri` must be exactly that: `http`, the host `127.0.0.1` or `[::1]`, a port, a path of `/` or
   none, and nothing else. Another address, a challenge that isn't 43 characters of base64url, a method other than
   `S256`, or a missing or wrong state is `400`, with a page, and the browser goes nowhere. Make a new verifier for
   each sign-in: a start whose challenge another sign-in already has, still waiting or with a code waiting, goes
   to its own `redirect_uri` with `error=expired`, so that another program on the computer that saw the start's
   address can't race a sign-in of its own to the client's port.
3. **The person signs in at the provider,** in that browser. Healdan sends the browser to the loopback address with
   `?code=<code>&state=<state>`, or with `?error=<code>&state=<state>` when it refuses, with one of the codes in
   [Sign-In Pages](#sign-in-pages). A provider that isn't on is `error=provider` straight away.
4. **It checks the state,** then sends the browser on to `/api/signin/done`, with `?error=<code>`
   after a refusal. The page tells the person to close the tab, or what went wrong. Only a `GET` of `/` at the
   loopback address is the answer: the Healdan Helper answers anything else, such as a browser's `/favicon.ico`,
   with `404` and goes on waiting.
5. **It exchanges the code** within 60 seconds:

   ```bash
   curl -s -X POST "$BASE/api/v1/auth/tokens" -H 'Content-Type: application/json' \
     -d '{"code": "…", "codeVerifier": "…", "redirectUri": "http://127.0.0.1:50123/",
          "name": "Healdan Helper on Office PC", "device": {"id": "…"}}'
   ```

   The answer is `201`, as for a password.

- **The code works once,** for 60 seconds, with the verifier of the challenge the sign-in started with and the same
  `redirectUri`, character for character, while its provider is still on. Anything else is `401 sign-in-failed`, as
  a wrong password is, and a wrong verifier or address, or a provider turned off since the code was issued, uses the
  code up. A sign-in the server can't keep, as when its secret key file is missing, is `500 server-error`, whose
  `detail` says so; the code is used up, and the helper starts again.
- **A body has a password or a code, never both.** One with fields of each is `422 validation`, and so is a code
  without its `codeVerifier` or `redirectUri` (`required`), or with a `codeVerifier` that isn't 43 to 128 letters,
  digits, `-`, `.`, `_` and `~`, as RFC 7636 has it (`invalid`). `name` and `device` are checked as for a password.
  All of these are checked before the code is used, so it still works with a body put right.
- **The token is a device token like any other,** with the same limits and the same routes to sign it out. Healdan
  keeps the provider's refresh token with it, encrypted, and never sends it to the client.

## Device Sign-Ins

Each token is one device's sign-in, such as Word on a laptop. `name` labels it, so people can tell their devices
apart; a blank name is "Unnamed device".

- **A token stops working** when it hasn't been used for 30 days, 365 days after sign-in at the latest
  (`expiresAt`), when it's revoked, and when its user is disabled or deleted. An administrator can change the 30
  and the 365 on [Passwords and Sessions](../../admin/settings/passwords-and-sessions/).
- **Changing your password signs out every device.** For a lost device, do that, or ask an administrator to use
  **Sign Out Everywhere** on your page in the Admin app, which signs out every device and closes every session you
  opened (see [Passwords and Sessions](../../admin/settings/passwords-and-sessions/#device-sign-ins)).
- **An account that signs in through a provider** has no password to change. For
  a lost device, ask an administrator to use **Sign Out Everywhere** on your page in the Admin app, which signs out
  every device and closes every session you opened.
- **Signing out** is `DELETE /auth/tokens/current`, which revokes the token making the request.
- **Your devices:** `GET /auth/tokens` lists your tokens that still work, newest first, never the tokens themselves.
  `current` marks the one making the request, and none on the web session. `DELETE /auth/tokens/{id}` revokes one
  of them.
- **A token that no longer works** gets `401 unauthenticated`. Ask for the password and sign in again.
- **A computer says who it is** with `device` in the sign-in: `{"id": "…"}`, 1 to 64 letters, digits and hyphens,
  such as a random UUID the client keeps. Send the same id on every sign-in from that computer. A bad id is
  `422 validation` with the field `device.id`. A token with no `device` belongs to no computer (see
  [Check-Outs and Devices](#check-outs-and-devices)).

## Handing a Device's Sign-In to a Web View

A client with a device token can open a page of the server under `/helper/` in a web view of its own. The page
mustn't see the token, so the client hands its sign-in over with a one-time code instead:

1. **It asks for a code** with `POST /auth/handover` and its token. The answer is `201`, `no-store`:

   ```json
   { "code": "hd_handover_…", "expiresIn": 60, "pages": ["/helper/save", "/helper/open", "/helper/properties"] }
   ```

   `pages` names the helper pages the server serves, so a client opens only a page the server has. A server built
   without them (`-Dhealdan.web.skip=true`) names none. A server from before the Open and Properties pages leaves it
   out, and serves `/helper/save` alone.

2. **The web view loads** `/api/v1/auth/handover/<code>?to=/helper/save` as a page. A code that works opens a web
   session for the token's person, gives the web view its cookie, and answers `302` to `to`, with `no-store` and
   `Referrer-Policy: no-referrer`. `to` must be a path under `/helper/`; any other, or none, lands on
   `/helper/save`. A `to` with a NUL or a lone surrogate is `400 bad-request`, as any query parameter is.

- **A code works once,** within 60 seconds, while its token still works and its person may sign in. Anything else is
  a `410` page of plain text that says only that the link has expired. So is a load another site, or another host
  of this one, started (`Sec-Fetch-Site: cross-site` or `same-site`), and a load in a browser that already holds a
  web session that wasn't handed over, whose session stays open. Both are refused before the code is looked at, so
  the code still works.
- **Only a device token asks for a code.** The web session, and a session a code opened, are `403 token-only`. A
  token may ask 30 times a minute, as each of the helper's pages asks once as its window opens; past that it's
  `429 too-many-attempts`.
- **The session is the device's.** The account's history records the sign-in with the token's name, and the Admin
  app's **Signed In** lists it as that device's session. Revoking the token, by any route, closes it.

### What a Handed-Over Session May Do

A handed-over session may do anything its device token can do, and nothing more, so a stolen token can't use it to
reach what tokens are refused:

- **It's the token's caller.** Every API route answers it as it would answer the token: `GET /auth/tokens` marks the
  token `current`, its check-outs are held on the token's device, and `DELETE /auth/tokens/current` revokes the
  token, which closes the session.
- **What a token is refused, it's refused.** The [Admin app's routes](#the-admin-apps-routes) and
  [`POST /me/password`](#changing-your-own-password) are `403 web-session-only`.
- **It may end itself** with `DELETE /session`, as a web page signs out, though a token is refused there.
- **The web session's rule still binds it,** as it binds any cookie session (see [Two Ways In](#two-ways-in)), since
  it is a cookie a page could be tricked into sending.
- **Its token is read again at every request,** and checked back with its sign-in provider when that's due, as for
  the token's own calls (see [Signing In Through a Provider](#signing-in-through-a-provider)). Once the token no
  longer works, as when it passes its idle limit or the provider refuses it, the session is closed and the request
  is `401 unauthenticated`.
- **The apps don't take it.** To the User app at `/app/`, the Admin app at `/admin/`, the sign-in page and the
  Classic Interface's old links it's no session: a page goes to the sign-in page, and the sign-in page is shown, as
  to someone signed out. [The sign-in page's routes](#the-sign-in-pages-routes) take it as any web session, and a
  sign-in replaces it.
- **LogicalDOC's `/download` refuses it,** `401` with no body, as it can't take a token either.

## Errors

Errors are RFC 9457 problems, sent as `application/problem+json`:

```json
{
  "type": "https://healdan.com/problems/checked-out",
  "title": "Checked out",
  "status": 409,
  "detail": "Document #1234 is checked out to Jamie Clarke.",
  "code": "checked-out",
  "hold": { "kind": "checkout", "by": { "id": 8, "name": "Jamie Clarke" }, "since": "2026-10-23T15:00:00Z",
            "device": null, "heldOn": null }
}
```

Switch on `code`, which is stable. `detail` is an English sentence you can show as it is. `type` needn't resolve.

| Status | `code` | When |
|---|---|---|
| 400 | `bad-request` | The request is malformed: bad JSON, a field the server doesn't know, a bad `offset` or `limit`, or a NUL or a lone surrogate in a query parameter or in a JSON body's text |
| 401 | `unauthenticated` | No token and no web session the API lets in, or a token that no longer works |
| 401 | `sign-in-failed` | A wrong username or password, or an account that can't sign in |
| 401 | `password-expired` | The password has to be changed in the web page first |
| 403 | `forbidden` | You can see the object, but may not do this to it. A folder move's and a document or folder copy's add `cause`, which says which permission was missing |
| 403 | `token-only` | `DELETE /auth/tokens/current` on the web session, which has no token; `POST /auth/handover` on any web session |
| 403 | `web-session-only` | `DELETE /session` with a token, which signs out with `DELETE /auth/tokens/current`; a token, or a session a client handed over, on an `/admin` route (see [The Admin App's Routes](#the-admin-apps-routes)) or at `POST /me/password` |
| 403 | `admins-only` | Only an administrator may do this: a folder directly in a matter's workspace, search folders included, or anything in the Templates Store, to rename, move or delete, or a move or copy into a matter's top level; `GET /trash` with `view=everyone` or `view=removed`; an `/admin` route |
| 403 | `items-not-allowed` | A folder delete or move that needs a permission on something inside that you lack, hidden or not. The detail names nothing |
| 403 | `web-session-refused` | A same-origin request on the web session that breaks one of its rules, such as a change without `X-Healdan-Client: web` (see [Two Ways In](#two-ways-in)). Signing in again doesn't mend it |
| 404 | `not-found` | It doesn't exist, **or you can't read it**: the two get the same answer |
| 404 | `no-preview` | `GET /documents/{docNumber}/preview` for a file with no preview: its type has none, or its conversion failed (see [Previews](#previews)); `GET /documents/{docNumber}/message/parts/{id}?inline=true` for an attachment that isn't a PDF or a picture |
| 404 | `not-an-email` | A `/documents/{docNumber}/message` route for a document that isn't an email, or whose file can't be read as one (see [Reading a Filed Email](#reading-a-filed-email)) |
| 409 | `checked-out`, `locked` | Someone else has the document checked out, or anyone has it locked with the web page's Lock action. The problem adds the `hold`. A folder delete or move is `checked-out` while any document inside is checked out, the caller's too, and the problem adds `holds`: the checked-out documents the caller can read, with who holds each and since when. It never says there are others |
| 409 | `held-elsewhere` | You have the document checked out on another of your devices. The problem adds the `hold` and `lastSaved`. A release can name the device in `elsewhere` (see [Check-Outs and Devices](#check-outs-and-devices)) |
| 409 | `not-held` | A save with `ifHeld: true` found the document free, or, from a device, checked out where no device holds it: its check-out was released |
| 409 | `version-moved` | A save with `ifVersion` found the document at another version. The problem adds the `document` |
| 409 | `already-current` | `POST /documents/{docNumber}/versions/{version}/restore` for a version whose file is the document's current one (see [Restoring a Version](#restoring-a-version)) |
| 409 | `not-renamable` | `PATCH /folders/{id}` on a Store or a matter's own folder, which takes the matter's name through Edit Matter |
| 409 | `not-deletable`, `not-movable` | `DELETE /folders/{id}` or `POST /folders/{id}/move` on a Store or a matter's own folder, administrators too. The Admin app's routes delete them instead (`DELETE /v1/admin/stores/{id}` and `DELETE /v1/admin/matters/{id}`) and move a matter to another Store (`POST /v1/admin/matters/{id}/move`): see [The Admin App's Routes](#the-admin-apps-routes) |
| 409 | `not-copyable` | `POST /folders/{id}/copy` on a Store, a matter's own folder or a search folder, administrators too, or into the folder itself or a folder inside it (see [Copying a Folder](#copying-a-folder)) |
| 409 | `immutable` | A folder delete found an immutable document inside, administrators too |
| 409 | `name-taken` | Another folder that you can see in the destination has the folder's name, compared without regard to case. A folder you can't read doesn't count |
| 409 | `place-gone` | `POST /trash/{id}/restore` with no `folderId`: the folder the item was deleted from is deleted, can't be read by you, or the rules or your permissions no longer let the item in. Restore it again with a `folderId` (see [The Trash](#the-trash)) |
| 409 | `filing-rule` | The folder can't hold documents: a Store, a matter's top folder or a search folder |
| 409 | `already-filed` | The matter already holds the email's message, in a copy you can read. `detail` names its doc #, and the problem adds the copy as `document` |
| 409 | `filing-in-progress` | Another request was filing the same email into the matter, and it didn't end within 30 seconds. Nothing was kept: send the request again |
| 409 | `not-browsable` | A Store's contents were asked for. Find a matter by search, My Matters or Recent Matters instead |
| 409 | `refused` | Another of Healdan's rules refused it. `detail` says which |
| 413 | `too-large` | The file is over the upload limit, or a folder's copy holds more documents than the copy's limit |
| 422 | `validation` | Some values are wrong. `fields` lists each one, with its own `code` and `detail` |
| 429 | `too-many-attempts` | Too many failed sign-ins (see below) |
| 500 | `server-error` | Anything else. The detail never holds a stack trace |
| 503 | `storage-unreachable` | A file is in storage that can't be reached right now (cloud storage, or a local backend such as a network share), and isn't among the recently read files the server keeps. `detail` names the Store and can be shown as it is. Nothing is wrong with the file: ask again later |

Other client errors, such as `405` for a method an address doesn't take, keep their status, with the code
`bad-request`. A request whose connection broke, or stalled past the server's timeout, while the server read it or
answered it gets an empty `500`, not a problem.

`storage-unreachable` is sent before any of the file, never as a `200` that stops short. A thumbnail that can't be read
for the same reason is `404 not-found`, as one that isn't made yet is, so clients show their placeholder.

## Lists and Paging

Lists take `offset` (0 to begin with) and `limit` (50 to begin with, from 1 to 200), and answer:

```json
{ "items": [ … ], "offset": 0, "limit": 50, "total": 123 }
```

- `total` is `null` for the `folders`, `matters` and `clients` searches, where counting would be slow, unless they're
  sorted. A page with fewer than `limit` items is the last. The `documents`, `emails` and `all` searches count, up to
  a point, and so does a sorted `folders`, `matters` or `clients` search: see [Searching](#searching).
- Some lists, such as Recent Matters and your check-outs, come back whole, in the same shape, and take no paging
  parameters. The docs page says which.

## Conventions

- **Healdan's words.** Names say `store`, `matter`, `client`, `docNumber`, `legacyDocNumber`, `dateFiled` and
  `snapshot`, never LogicalDOC's `workspace` or `customId`. The API always says `matter`; `GET /server` gives the
  word your install shows people instead, such as Project.
- **Documents are addressed by doc #:** `/documents/1234` is document #1234.
- **Versions use Healdan's numbering:** `2.0` is version 2, and `2.1` is a snapshot on its timeline. A document's
  `version` moves on every save, and on a change of properties, a move or a rename too, so it can be ahead of
  `fileVersion`, the save the file comes from. A save's new number counts from `version`: a document saved as 1.0
  whose properties then changed is at `version` 1.1, and its next snapshot is 1.2. In the timeline, a row whose
  `fileVersion` isn't its `version` is one of those changes, not a save.
- **Every document, folder and matter carries `type`:** `document`, `folder` or `matter`. Folder listings and
  search results mix them, so switch on it.
- **A document's or folder's `matter` names its client,** as `{ "id", "display", "client": { "id", "number",
  "name" } }`, so a list can show the client beside the matter without asking for each one. An older server sends
  only `id` and `display`, so a client that may meet one reads `client` as optional.
- **A document's `author`** is its Author property, as `{ "username": "pnair", "displayName": "Priya Nair" }`: the
  name to show, and the username the `author` filter takes. An Author who is no longer a user shows by the username
  kept with the property, as the Author counts do. It's `null` for a document with no Author. A folder's list and
  the search results read their page's Authors in one query.
- **A document's `docClass` and `docSubclass`** are its Class and Subclass properties as stored, and **`typist`** its
  Typist, named as `author` is. **`email`** is `{ "from", "to", "sent" }`: an email's From and To properties as
  stored, and its Sent property as a time. It's `null` for a document that isn't an email, whatever its properties
  hold: one is an email by its type, as the `from`, `to` and `sent` sorts and the File Type filter decide, which
  `kind`, read from the file's name, follows unless the name has lost its extension. Each of these, and each of `email`'s members, is `null` when the document has no value, and a blank
  text counts as none. A list reads them for its page in one query, beside its Authors'.
- **Field names are camelCase.** A field with no value is `null`, never left out, but for a list's `facets`,
  which is there only when asked for, a search's `totalAtLeast`, there only when `total` isn't, and a property column's
  `classes`, there only when a search offers it and it's limited to Classes. Timestamps are ISO 8601 in UTC, such as `2026-10-23T14:05:00Z`.
- **Text can hold any character but NUL,** emoji included, and a lone surrogate isn't a character. A query
  parameter, or a text value anywhere in a JSON body, a property's value or a favourite's name included, that holds
  either is `400 bad-request`. For a body, `detail` names the field where it can, as in "The field name has a
  character Healdan can't keep." A query parameter is checked before the token, so a request that isn't signed in
  gets the `400` too.
- **A doc ID is `#<doc #> v<version>`,** the form of the title bar and the filed files: `#1234 v2.1`.
- **Nothing caches the answers:** Healdan sends them with `no-store` in `Cache-Control`.

## What's There

| Area | Endpoints |
|---|---|
| The server and you | `GET /server`, `GET /me`, `GET /users?q=` for user fields such as Author |
| Signing in | `POST /auth/tokens`, `GET /auth/tokens`, `DELETE /auth/tokens/current`, `DELETE /auth/tokens/{id}`; `DELETE /session` for the web session |
| Matters and folders | `GET /matters/{id}`, `/matters/mine`, `/matters/recent`, `GET /clients/recent`, `/clients/{number}`, `/clients/{number}/matters`, `PUT` and `DELETE /me/matters/{folderId}`, `GET /folders/{id}`, `/folders/{id}/children`, `/folders/{id}/contents`, `/folders/recent`, `POST /folders`, `PATCH /folders/{id}` to rename, `POST /folders/{id}/move`, `POST /folders/{id}/copy` and `DELETE /folders/{id}`; `GET /stores` and `/stores/{id}/matters` for administrators only |
| Finding | `GET /search?scope=&q=&within=`, with filters and `facets`, `GET /properties/columns?class=` for the custom properties it filters by, or with `all=true` those it sorts by, `GET /suggest?q=` for the search box as someone types, `GET /lookup?q=` for a typed doc #, `GET /documents?legacyDocNumber=` |
| Filing | `GET /folders/{id}/form`, then `POST /documents` with the file |
| A document | `GET /documents/{docNumber}`, `/content`, `/preview`, `/versions`, `/thumbnail`, `GET` and `PATCH /properties`, `GET /links` and `DELETE /links/{id}`; `GET /documents/recent`, with `?kind=email` for emails alone; `PATCH /documents/{docNumber}` to rename, `POST /documents/{docNumber}/move`, `POST /documents/{docNumber}/copy` and `DELETE /documents/{docNumber}` |
| Permissions | `GET` and `PUT /folders/{id}/access` and `/documents/{docNumber}/access`, `GET /groups?q=` for groups to add |
| Several at once | `GET /zip/plan` and `GET /zip` with `doc` and `folder` for several documents, or a folder's tree, as one ZIP |
| Email | `POST /emails/inspect` for what is in an `.eml`, `POST /emails` to file it with its attachments, `GET /emails?messageId=` for where its copies are; `GET /documents/{docNumber}/message` and its `/body`, `/parts/{id}` and `POST /attachments/{id}/file` for reading a filed email |
| Check-out and saves | `POST` and `DELETE /documents/{docNumber}/checkout`, `POST /documents/{docNumber}/versions`, `POST /documents/{docNumber}/versions/{version}/restore`; `GET /me/checkouts` |
| The Trash | `GET /trash`, `POST /trash/{id}/restore`, `DELETE /trash/{id}`, `DELETE /trash` |
| Favorites | `GET` and `POST /me/favorites`, `PATCH` and `DELETE /me/favorites/{id}`: the user's bookmarks, apart from My Matters |

The sections below say more about the parts a client needs to know before it starts.

## Finding

- **A typed doc #.** `GET /lookup?q=` takes what a person types and returns the document and version it names:
  `#1234`, `#1234.2`, `#1234v2`, `#1234.2.1`, and the title bar's `#1234 v2.1`, which may have spaces after the
  `#` and before the `v`. Encode the `#` as `%23`. Input that isn't a doc # is `400`; a document the caller can't
  read, a version it hasn't got, and a legacy shortcut (a document row from before Healdan that points to another
  document) are `404`, and `GET /documents/{docNumber}` of a shortcut's own doc # is the same `404`.
- **Suggestions as someone types.** `GET /suggest?q=` answers `{ "matters": [...], "documents": [...] }`: up to 5
  matters whose number or name matches `q` (as the `matters` search scope finds them), then up to 5 documents whose
  title has every word of `q`, the last as the start of a word. Each matter has `id`, `number`, `name` and its
  `client` (`number` and `name`); each document has `docNumber`, `name` and its `matter` (`id`, `number` and
  `display`). It shows only what the caller can read. A `q` of fewer than two characters answers two empty lists.
  Punctuation never makes an error: only the letters and digits of `q` reach the full-text engine. Documents come
  in the engine's score order, with a lift for those dated in the last year, and each is checked for the caller
  until 5 are found, so titles in matters the caller can't read don't crowd out their own. The engine hands back at
  most 1,000 hits per request: a caller who can read only titles ranked after 1,000 others gets fewer, or none,
  until the word is longer.
- **Searching inside a folder.** `GET /search` takes `within`, the id of a folder, usually a matter's workspace
  (its `folderId`) or one of its folders. The `documents` and `folders` scopes then return only what is inside it,
  at any depth, and a `#` lookup keeps its document only if it is in there. A Store as `within` is
  `409 not-browsable`; the other scopes with `within` are `400`.
- **Comments.** Every document has a Comments property (`comments`), free text of up to 4000 characters that comes
  after Subclass in the form and the properties. A search finds a document by them: see the next item.
- **Finding by a value.** After the full-text hits, `GET /search`'s `documents`, `emails` and `all` scopes add the
  documents, newest first, with one value that matches `q`: Comments or a Text or List custom property holding every
  word of it, in any case, part of a longer word included, or, when the whole of `q` is one number (`4500`, `4500.00`,
  `4,500`, `-12.5`), a Number custom property equal to it. A word after `-` or `NOT` must not be in the value, nor
  may every word of a phrase in quotes after one, nor any of a group in brackets (`AND` in it ties two together), and a
  `q` with no other word finds none, unless it's one negative number, whose minus is part of it. `AND`, `OR`, quotes,
  brackets, `*` and a leading `+` are left out, and every other word must be in the value; `INV-2041(b)` is the two
  words between its brackets. Inside quotes, `-`, `+` and the operators are plain text. A `/` is plain everywhere in the
  three scopes, so there are no regular expressions. Date, Person and Yes or No
  properties aren't searched, nor a property on a document whose Class it doesn't apply to. `within`, the filters and
  a sort apply to these hits too. The search looks at the newest 1,000 matching files of the scope's kind (emails,
  other files or both) that the caller can read, inside `within` if given, and only then applies the filters, so an older
  match behind 1,000 newer ones can be left out. At 1,000 or more such files the page has `totalAtLeast` and no `total`. When
  the full-text hits alone fill the largest window, 10,000, values aren't looked at, even with a `sort`.

- **Where a property's value comes from.** `GET /documents/{docNumber}/properties` gives each property a `source`:
  `local` for a value set on the document, `inherited` with `inheritedFrom` naming the folder it comes from, or
  `default`. A `local` value also has `overrides`, the folder whose value it takes the place of, which the document
  would inherit if its own value went. It is null for a value no folder would supply (Author, Comments, a value no
  folder sets), for every value that isn't `local`, and in the filing form. A client shows a value as overridden only
  when `overrides` isn't null, and `PATCH` with `null` for it makes the property follow that folder again.
- **A custom property can be limited to some Classes.** Each property's `classes` lists the Classes it applies to: null
  for every Class, as for a built-in property, and empty for none. `GET` and `PATCH /documents/{docNumber}/properties`,
  `GET /folders/{id}/form` and the [admin's folder values](#the-admin-apps-routes) answer every custom property,
  whatever the Class, and one that doesn't apply as if it were empty: its `value`, `source`, `inheritedFrom` and
  `overrides` are null, though the document or folder may keep a value, which no route answers until the property
  applies again.
  - **A client shows a property** only when `classes` is null or holds the form's Class: what its Class field has now,
    or the page's `classWhenBlank` (the folder's Class, or else the default Class) while that is blank. So a form
    follows the Class without asking again. A property that isn't shown isn't sent.
  - **A value for a property that doesn't apply** to the Class the document will have after the request is `422
    validation` with the field's code `not-for-class`, on the `PATCH`, `POST /documents`, `POST /emails` and the admin's
    folder `PUT`. The order the values come in doesn't matter: the Class sent counts, or else the document's, or for one
    cleared, `classWhenBlank`.
  - **An empty value** for a property shown empty changes nothing, so a kept value stays. `null` for one that has a
    value, sent together with a Class it doesn't apply to, is refused too: leave it out, and the value is kept.

## Searching

`GET /search?q=` searches the `scope` given: `documents` (the default, every file but emails), `emails`, `all`,
`folders`, `matters` or `clients`. The hits are what the caller can read, best first.

- **Paging to the end.** The `documents`, `emails` and `all` scopes page through every hit the full-text engine
  finds, up to its first 10,000, each on one page only. Past those, a page is empty. The engine ranks hits by a
  score rounded to a percentage of the best one's, then by file name, so a search cuts a page only from the hits
  ranked above its window's lowest score, which come in the same order however far it reads, and reads further when
  those don't reach the page's end. When many hits score the same, a page can read up to 10,000 hits.
- **How many.** Each of those searches reads at least the engine's first 2,500 hits, more for a page further on.
  When it has found every hit, `total` says how many there are. When it stopped before the last, `total` is `null`
  and `totalAtLeast` says how many it found that the caller can read: there are more, so a client shows "more than"
  that number.
- **Filters.** The same as a folder's (see [Listing a Folder](#listing-a-folder)): `type` takes file kinds, and
  `author`, `class`, `client`, `matter`, `edited`, `from`, `to` and `zone` as there. They're applied in the database, after
  the read check, to the hits read, so they find their matches among the first 10,000 hits, and `total` and
  `totalAtLeast` count the hits that pass. `type=folder` is `400`: search the `folders` scope instead. Custom
  properties filter too: see [Filtering a Search by a Custom Property](#filtering-a-search-by-a-custom-property).
- **Sorting.** `sort` and `order` take a folder's values (see [Listing a Folder](#listing-a-folder)), and sort the
  hits the caller can read the same way. A sorted search reads the engine's first 10,000 hits and sorts those, so
  past 10,000 hits it sorts the 10,000 most relevant, and answers `totalAtLeast`. Without `sort` the best hits come
  first, and `order` alone is `400`. A custom property sorts too: see
  [Custom Property Columns in Other Lists](#custom-property-columns-in-other-lists).
- **Counts.** `facets=` adds the counts, as for a folder, each applying every filter but its own. They're taken in
  the database over the hits the caller can read that rank above the engine's 2,500th hit, whatever the page or
  the sort, never by the full-text engine, whose counts would include documents the caller can't read. When the
  engine has more than 2,500 hits, `facets` has `"partial": true`, so a client can say the counts come from the
  first results. When fewer than 1,250 hits rank above the 2,500th, as when most hits score the same, they're taken
  over the readable hits among the first 2,500 the search read instead, and then can differ slightly from page to
  page.
- **The other scopes,** `folders`, `matters` and `clients`, look at the first 10,000 hits. They take no filters or
  `facets`, a custom property's included; any is `400 bad-request`. Without `sort` they keep the search's own order, and their `total` is
  `null`: a page with fewer than `limit` items is the last.
- **Sorting the other scopes.** Each takes `sort` and `order` of its own, named after its columns: `folders` sorts
  by `title` (the folder's name, ignoring case, then its matter) or `matter` (then the folder's name), `matters` by
  `matter` or `client` (then the matter, so one client's matters go by number), and `clients` by `client`. `matter`
  and `client` sort as a folder's list does (see [Listing a Folder](#listing-a-folder)), and what is still equal goes
  by `id`. Any other `sort`, such as a document's `docNumber`, is `400`. As in a sorted document
  search, a sorted search reads its hits until it has them all or 10,000, sorts those the caller can read and pages
  them, so pages neither repeat nor skip, with `total` when it read them all and `totalAtLeast` when it stopped at
  10,000.

```json
{
  "items": [ … ],
  "offset": 0, "limit": 100, "total": null, "totalAtLeast": 2500,
  "facets": {
    "type": [{ "value": "pdf", "count": 1210 }, { "value": "word", "count": 845 }],
    "partial": true
  }
}
```

### Filtering a Search by a Custom Property

A folder has one Class, which decides the properties its list filters by. A search's results mix Classes, so the Classes
in its `class` filter decide: it offers every custom property that applies to every Class, and each one limited to Classes
with a Class of the filter among them. Without `class` it offers only the first kind.

`GET /properties/columns?class=Invoices` answers what a search with that filter offers, so a client can draw its filters,
and check an address, before it searches. Anyone signed in may ask. Repeat `class` for more than one; a Class that doesn't
exist adds nothing, and a blank one is `400 bad-request`.

```json
{
  "columns": [
    { "id": "p.region", "label": "Region", "type": "string", "list": true },
    { "id": "p.supplier", "label": "Supplier", "type": "string", "list": true, "classes": ["Invoices"] }
  ],
  "limited": true
}
```

- **`columns`** holds each property as a folder's `propertyColumns` does (see [Listing a Folder](#listing-a-folder)), in
  the profile's order. `classes` is there only for a property limited to Classes, and names them all, not only those asked
  about. A folder's answer and the Admin app's routes never have it.
- **`limited`** says whether any property that could be offered is limited to Classes, whatever `class` was given. When
  it's `false`, choosing a Class adds nothing.

`GET /search`, in the `documents`, `emails` and `all` scopes, takes the same `p.` parameters as a folder's list, with the
same values, refusals and limit of 10, as [Listing a Folder](#listing-a-folder) says:
`?q=paper&class=Invoices&p.supplier=Northgate%20Paper&p.amount.min=500`.

- **What is ignored.** A `p.` parameter of a property the search doesn't offer, whatever it holds: its Class isn't in the
  `class` filter, or the property was removed or never existed. The search answers as if it weren't given, and it doesn't
  count towards the 10.
- **More than one Class.** With `class=Invoices&class=Letters`, a filter on a value of a property only Invoices have keeps
  invoices alone: a value hidden from a document, as the property doesn't apply to its Class, counts as none. So `.none`
  keeps the letters too.
- **Counts.** `facets` takes the `id` of an offered List, Person or Yes or No beside the built-in names, and answers it in
  `facets.properties`, as a folder's list does. They're taken over the same hits as the built-in counts, so
  `"partial": true` says the same of them. An `id` the search doesn't offer, or of another kind, is ignored.
- **Sorting.** `sort` takes a property's `id` whatever the `class` filter holds, as the next section says.

### Custom Property Columns in Other Lists

A search's hits, Recent, the check-outs and a search folder's documents come from many folders and Classes. Each of those
lists can show any custom property that applies to at least one Class.

`GET /properties/columns?all=true` answers them all, in the same form as above and in the profile's order, each limited
one with its `classes`. `limited` is then `false`, as no Class could add any. `all=true` with a `class`, or `all` with
anything but `true` or `false`, is `400 bad-request`, and `all=false` is as leaving it out.

- **Their values.** Each document of `GET /search` (the `documents`, `emails` and `all` scopes), `GET /documents/recent`,
  `GET /me/checkouts` and a search folder's `GET /folders/{id}/children` has `properties`, as a folder's documents do (see
  [Listing a Folder](#listing-a-folder)), and so has `GET /documents/{n}`. They're the values of the document's own Class,
  so a document of a Class the property doesn't apply to has none of it.
- **Sorting.** `GET /search`, in those three scopes, and a search folder's list take any of these properties' `id` as
  `sort`, with `order`: `?q=paper&sort=p.amount&order=desc`. It sorts as a folder's list does, a document with no value or
  a hidden one last either way, and a search sorted so reads and counts its hits as one sorted by any other column does.
  A `p.` id that isn't among them answers `200` in the list's usual order, as if neither `sort` nor `order` were given: a
  search by relevance. The `folders`, `matters` and `clients` scopes refuse one, `400 bad-request`. Recent and the
  check-outs take no `sort`.

## Last Used in Recent's Lists

Each item of `GET /documents/recent` and `GET /folders/recent` has `lastUsed`, a UTC time: when the caller last filed,
changed, checked in or out, or downloaded the document, or, for a folder, last filed or changed a document in it. It's
the time the lists are ordered by, and no other answer has it.

## Listing a Folder

`GET /folders/{id}/children` lists the subfolders the caller can read, by name, then the documents the caller can
read. A search folder lists its own documents, at most 1,000 (see **More than 1,000** below). The server pages, sorts,
filters and counts in the database, so a folder of thousands of documents answers as fast as a small one.

- **Sorting.** `sort` takes one of these, each a column of the User app's lists of documents:

  | `sort` | Sorts by |
  |---|---|
  | `title` | the file name, ignoring case; the default |
  | `docNumber` | the doc #, as a number, so #9 comes before #10 |
  | `version` | the file version, `fileVersion`, as the list shows it: by its major, then its minor number, so 2.9 comes before 2.10 |
  | `author` | the Author's name as `author.displayName` shows it, not the username |
  | `edited` | when its file last changed: filed, or a new version saved, as the view's `lastModified` says; a change to its properties, a rename or a move doesn't count |
  | `matter` | the client's number, then the matter's, each as a number, so 998.9 comes before 998.10 |
  | `client` | the client's name, ignoring case |
  | `location` | the folder's name, ignoring case, then as `matter` |
  | `filed` | `dateFiled` |
  | `size` | `size`, in bytes |
  | `type` | the name the File Type filter gives the document's kind, such as Word or PDF, A to Z, then the extension, ignoring case |
  | `class`, `subclass` | `docClass`, `docSubclass`, ignoring case |
  | `typist` | the Typist's name, as `author` sorts |
  | `from`, `to` | an email's From and To, ignoring case |
  | `sent` | when an email was sent |

  `matter`, `client` and `location` take their matter from the client and matter numbers stamped on the document,
  which Healdan stamps again on every move, so they agree with the `matter` it shows. A document that isn't an
  email, by its type as the File Type filter decides, has no From, To or Sent to sort by, whatever properties it
  holds. `order` is `asc` (the default) or `desc`. Documents with nothing to sort by, such as no Author, or a blank
  value, come last either way, and ties go by the document's age, so no document shows on two pages. Subfolders always come first, by name. A search folder keeps its own order,
  newest change first, unless `sort` says otherwise.
- **Sorting by a custom property.** `sort` also takes the `id` of one of the folder's `propertyColumns` (below), such as
  `p.invoiceno`: text and a List's choice sort ignoring case, a number and a date as they are, a yes or no with No first,
  and a person by name. A document with no value comes last either way, and so does one whose value is hidden, as the
  property doesn't apply to its own Class. A `p.` id the folder doesn't offer, as from a bookmark made before the
  property stopped applying, answers `200` in the usual order, as if neither `sort` nor `order` were given. A search
  folder has no `propertyColumns`, and sorts by any custom property, as a search does: see
  [Custom Property Columns in Other Lists](#custom-property-columns-in-other-lists).
- **Filters.** `type` takes file kinds: `word`, `excel`, `powerpoint`, `pdf`, `email`, `opendocument`, `picture`
  and `other`, for any extension the others don't name. `author` takes usernames, `class` classes, `client` client
  numbers such as `998`, and `matter` matters such as `998.1`. `edited` is `today`, `7d`, `30d` or `year`; or give
  `from` and `to`, either or both, as days such as `2026-06-01`, both included. `zone` says whose days they are, as
  an IANA time zone such as `Europe/London`: today, and where each day starts and ends. The User app sends the
  browser's, so the days match the dates it shows. Without `zone` they're the server's, and one the server doesn't
  know is `400 bad-request`.
  A document with no Class stored counts as one of the Default Class, in the `class` filter and its counts.
  Repeat a parameter for more than one value, `type=pdf&type=word`: any value passes, and the filters all apply
  together. With any filter set, a property's (below) included, the list holds documents alone, and `total` counts the
  documents that pass.
- **How many.** `total` counts the subfolders and the documents, and `documents` the documents alone, so a client
  can say "7 documents" without asking twice. With a filter set, or in a search folder, the two are the same.
- **More than 1,000.** When a search folder's rule matches more documents the caller can read than it lists, the answer
  has `"more": true`, and the list is the 1,000 changed last: the sort, the filters and the counts work among those.
  `more` is about the rule, so it's there on every page and whatever the filters leave. Without it, the search folder
  lists everything its rule matches. No other folder's answer has it, nor one to `type=folder`.
- **`type=folder`** still lists the subfolders alone, for a folder tree. It takes no filters or `facets`.
- **Counts.** `facets=type,author,class,client,matter`, or any of them, adds `facets` to the answer: for each one
  asked for, its options, most documents first, each with how many documents it would leave. Each facet applies
  every filter but its own, so ticking Word leaves the File Type counts as they were and narrows the others. They
  count only documents the caller can read. Without `facets` the answer has none.

```json
"facets": {
  "type": [{ "value": "pdf", "count": 12 }, { "value": "word", "count": 7 }],
  "author": [{ "value": "pnair", "displayName": "Priya Nair", "count": 9 }],
  "matter": [{ "value": "998.1", "displayName": "998.1 – Demo", "count": 12 }]
}
```

An Author's `value` is the username, which `author` takes, and `displayName` the name to show. A client's or a
matter's `value` is its number, which `client` or `matter` takes, and `displayName` is how people read it
(`998 – Healdan`, `998.1 – Demo`). It's the number alone when the caller can't read the matter's own folder, or, for a
client, the own folder of any of its matters, or when nothing has that number any more. That rule is the options':
a document's own `matter` names its matter to anyone who can read the document. A value the
filters don't take, such as `sort=colour` or `type=docx`, is `400 bad-request`.

**Filtering by a custom property.** The list also takes a filter on each of the folder's `propertyColumns` (below). Its
parameters are named by the column's `id`, so OpenAPI can't list them, and what they hold follows the property's kind:

| Parameter | Kinds | Value |
|---|---|---|
| `p.<name>`, repeatable | a List, a Person, a Yes or No | an option's word; a username; `yes` or `no`. Any of them passes |
| `p.<name>`, once | a Text | the text to find anywhere in the value, ignoring case, 200 characters at most |
| `p.<name>.none`, once | a List, a Person, a Yes or No | `true`: a document with no value passes, beside those with a value asked for |
| `p.<name>.min`, `p.<name>.max`, once each | a Number | a decimal number such as `1250.5`, with no exponent, 30 characters at most; both ends are included |
| `p.<name>.from`, `p.<name>.to`, once each | a Date | a day in UTC such as `2026-03-01`, in the years 0001 to 9999; both are included |

So `?p.supplier=Northgate%20Paper&p.supplier=Calder%20Freight&p.amount.min=500` lists either supplier's documents of 500 or
more. The property filters apply together with the built-in ones and any `sort`. A value hidden from a document, as the
property doesn't apply to its own Class, counts as none. An option the List doesn't have, or a username nobody has,
matches nothing and isn't refused.

- **What is refused.** `400 bad-request`, whose `detail` names the parameter: a value of the wrong form for the kind, or a
  blank one; a parameter given twice that is taken once; a suffix the kind doesn't take, such as `.min` on a List; a range
  that ends before it starts; and more than 10 properties at once. `type=folder` takes no property filter either.
- **What is ignored.** A `p.` parameter of a property the folder doesn't offer, whatever it holds: the property was
  removed, no longer applies to the folder's Class, or never existed. The list answers as if it weren't given, and it
  doesn't count towards the 10, so an old bookmark still works. A search folder ignores every `p.` parameter.
- **Counts.** `facets` also takes the `id` of a List, a Person or a Yes or No, as in `facets=type,p.supplier`, and answers
  it in `facets.properties`, by `id`. `options` holds the values with documents, most first, then by value; a Person's has
  a `displayName` too, the username when the person is no longer a user. `none` counts the documents with no value, and is
  left out at 0. Each property's counts apply every filter but its own. An `id` the folder doesn't offer, or of another
  kind, is ignored, as any is in a search folder, and when nothing else was asked for the answer has no `facets`. Any
  other name is refused.

```json
"facets": {
  "properties": {
    "p.supplier": {
      "options": [{ "value": "Northgate Paper", "count": 18 }, { "value": "Calder Freight", "count": 12 }],
      "none": 3
    }
  }
}
```

`GET /search` takes these too, for the properties its `class` filter offers: see
[Filtering a Search by a Custom Property](#filtering-a-search-by-a-custom-property).

**The columns a folder's list starts with.** `GET /folders/{id}`, and no other answer that holds a folder, carries
`listColumns`: `{ "docClass", "columns" }`, both always there. A folder inside a matter and a matter's own folder have
the Class they hold, or the Default Class where theirs is blank; `columns` is that Class's list columns, as an
administrator set them on the Properties page, `title` first, or `null` when the Class has none, and a client then
starts from its own standard columns. A Store and a search folder answer `{ "docClass": null, "columns": null }`. Each
is a `ListColumn`: a `BuiltInListColumn`, one of the `sort` values above, or a custom property's id, `p.` and its
internal name (`^p\.[a-z0-9]+$`). One whose property is gone, or no longer applies to the Class, is left out.

**The custom properties a folder's list can show.** The same answer, and no other, carries `propertyColumns`: the
custom properties that apply to the folder's Class, in the profile's order, whether or not the Class has list columns
of its own, and `[]` where there are none, in a Store and in a search folder. `type` is `string` (a List's too),
`integer`, `decimal`, `date`, `boolean` or `user`, and `list` is `true` for a List, so a client can tell it from a Text and
offer its options to tick. A property whose internal name isn't small letters and digits alone,
as LogicalDOC's editor could once make, isn't among them, and nor is one that editor marked hidden, whose values no
document's `properties` have either.

```json
"propertyColumns": [
  { "id": "p.invoiceno", "label": "Invoice No", "type": "string", "list": false },
  { "id": "p.supplier", "label": "Supplier", "type": "string", "list": true },
  { "id": "p.amount", "label": "Amount", "type": "decimal", "list": false }
]
```

**Their values.** Each document `GET /folders/{id}/children` lists has `properties`, its custom properties' values by
internal name, the column's `id` without its `p.`: `{ "invoiceno": "INV-0042", "amount": 1250.5 }`, or `{}`. They're the
properties of the document's own Class, which may not be the folder's. One with no value isn't there, and nor is one with
a hidden value. A date is an ISO 8601 timestamp, the day's midnight in UTC, and a person an `AuthorRef`, as `author` is. The
other lists with columns to choose have them too, and `GET /documents/{n}`: see
[Custom Property Columns in Other Lists](#custom-property-columns-in-other-lists). A document in any other answer, such as
a favourite or a change's own answer, has no `properties`.

## Creating a Folder

`POST /folders` with `{"parentId": 1234, "name": "Drafts"}` creates a folder, as the web page's New Folder does,
and answers `201` with the folder and its address in `Location`. The new folder inherits its parent's properties
and permissions. It needs the Add permission on the parent (`403` without it). A Store is `409 not-browsable`, a
search folder is `409 filing-rule`, and a matter's top level is `409 refused` unless the caller is an
administrator. A name is cleaned of `/` and markup; one that is empty then is `422 validation`.

## Renaming, Moving and Deleting

These three go through the calls the old web page uses (`DocumentManager`'s rename and move, and the document DAO's
delete), so Healdan's rules decide as they do on every route: M1's re-stamping when a document moves into another
matter, once per matter for an email, and the filing rules. Each runs under the document's lock, as a save does, and
the checks come in this order: `404` for a document the caller can't read; for a move, `404` for a folder the caller
can't read and `409 filing-rule` for one that can't hold documents (a Store, a matter's top level, a search folder);
`403` without the permission (Rename, Move on the document and Write on the folder, or Delete) and for a document
protected by a password; the holds a save is refused for (`409 checked-out`, `locked` and `held-elsewhere`); `409
refused` for an immutable document, unless the caller is an administrator, as CE allows.

- **`PATCH /documents/{docNumber}`** with `{"name": "Lease"}` answers `200` with the document. A name that doesn't
  end in the document's extension keeps it, so `Lease` is `Lease.docx` and `Lease v1.2` is `Lease v1.2.docx`; one that
  ends in another extension (`Lease.pdf`) is `422 validation` with `extension` for `name`, as a save's name is. A name
  with a `/`, a `\` or a control character is `invalid`, checked first, and an emoji is kept; one over 255
  characters, with the extension it keeps, is `too-long`, and a blank one `required`. The same name changes nothing
  and makes no version. Once a deleted document is in the trash the answer is `204`, and a shortcut that
  can't follow it is left and logged.
- **`POST /documents/{docNumber}/move`** with `{"folderId": 1234}` answers `200` with the document. Into another matter
  it takes that matter's Client and Matter and the values its folders pass down; a matter that holds the same email
  already answers `409 already-filed` with the copy as `document`. A move into the folder it's in changes nothing.
- **`DELETE /documents/{docNumber}`** answers `200` with the `TrashItem` the delete made (see [The Trash](#the-trash)),
  where it used to answer `204`. The document, and any shortcuts to it, go to the caller's Trash, and the document is
  `404` from then on. Restore the item to undo the delete. A checked-out document is
  `409 checked-out` for everyone, the caller too: release it first. The document goes first and then its shortcuts, so a rule
  that refuses it leaves them.

`PATCH /api/v1/folders/{id}` with `{ "name": "…" }` renames a folder inside a matter and answers it. Its checks run in
this order: `400 bad-request` for a body that isn't the JSON expected; `404` for a folder you can't read; `409
not-renamable` for a Store or a matter's own folder, which takes the matter's name through Edit Matter; `403 forbidden`
without the Rename permission; `403 admins-only` for a folder directly in a matter's workspace, search folders
included, unless you're an administrator; `422 validation` for the name (`required`, also for a name of characters that
show nothing, such as U+200B; `too-long`; `invalid`: `/`, `\`, a control character, a character that changes the
text's direction, HTML tags, or a character reference such as `&amp;`; an emoji is fine); `409 name-taken` when
another folder beside it that you can see has the name, without regard to case (a hidden folder, or one you can't
read, doesn't count); and `409 refused` when one of Healdan's rules refuses, or when the folder
moved to another folder while it was being renamed (try again). The folder's own name, sent back, changes nothing and
answers `200`, even one a new name couldn't have.
Every folder carries `canRename`, which says whether the call would rename it for you.

### Moving and Deleting a Folder

`POST /api/v1/folders/{id}/move` with `{ "folderId": n }` moves a folder, and everything in it, into another folder, and
answers `200` with the folder in its new place. `DELETE /api/v1/folders/{id}` moves it, and everything live in it, to the
caller's Trash, and answers `200` with the `TrashItem`, whose `id` undoes the delete. Both go through LogicalDOC's
own calls, so the rules decide as they do on every route. The moves and deletes need the permission on the
folder **and on every live folder and document inside it**, hidden ones included, and a move needs Add on the
destination too. Moving into the folder it's already in changes nothing and answers `200`.

Their checks run in this order, and none names or counts anything you can't read:

| Order | Answer | When |
|---|---|---|
| 1 | `400 bad-request` | A move with no `folderId`, or a body that isn't the JSON expected |
| 2 | `404 not-found` | A folder you can't read, one outside the Stores (the Templates Store too), an alias, one already deleted, and for a move a destination you can't read |
| 3 | `409 not-deletable` or `not-movable` | A Store, or a matter's own folder, administrators included |
| 4 | `409 filing-rule` | A move into a Store, a search folder, the folder itself or a folder inside it |
| 5 | `403 forbidden` | No Delete, or no Move on the folder, or no Add on the destination. A move's `cause` says which: `no-move` or `no-add` |
| 6 | `403 admins-only` | A folder directly in a matter's workspace, search folders included, unless you're an administrator; a move into a matter's top level likewise. A move's `cause` says which: `top-level` or `into-top-level` |
| 7 | `403 items-not-allowed` | You lack Delete (or Move) on something inside. The same words whether the item is hidden or not |
| 8 | `409 checked-out` | A document inside is checked out, by anyone, you too. `holds` lists the ones you can read |
| 9 | `409 immutable` | A delete found an immutable document inside, administrators too |
| 10 | `409 name-taken` | A move into a folder that holds another with its name that you can see |
| 11 | `409 already-filed`, `409 refused` | A move into a matter that already holds an email the folder holds (with the copy as `document`), or another of Healdan's rules, or the folder moved while the call ran: try again |

A folder moved into another matter gives its documents that matter's Client and Matter and the values its folders pass
down, as a document does. Moving a folder into a folder that holds a same-named folder you can't read makes LogicalDOC
number it, `Letters(1)`, as creating a folder does: the number is the only trace of the hidden one.

`GET /api/v1/folders/{id}/contents` counts the live folders and documents in a folder's tree that you can read, the
folder itself left out, as `{ "folders": 3, "documents": 11 }`. A client uses it to say what a delete or a move takes. It
counts nothing you can't read, so it tells you nothing of that; an administrator's counts take everything.

Every `FolderView` also carries **`canMove`** and **`canDelete`**, beside `canRename`, from the same lookup. Each says
whether the folder itself allows the call for you: never a Store or a matter's own folder, with the permission on the
folder, and directly in a matter's workspace only for an administrator. What the folder holds isn't counted, so a move or
a delete that the flag allows can still be refused for what's inside.

**`canExport`** says whether you may download the folder as a ZIP: the Export permission on it, a Store and a matter's
own folder included, wherever it sits, and never a search folder (see [Downloading Several as a
ZIP](#downloading-several-as-a-zip)).

## The Trash

Deleting is recorded as an **item**: one delete, a document or a folder with what it took. The item has an `id`, which
the delete's answer gives (`200` with the `TrashItem`) and which the calls below take. An item is in the Trash, then
removed, then destroyed: see the Admin Guide's [The Trash and Removed Items](../../admin/the-trash-and-removed-items/).
The nightly job that destroys removed items isn't in the API.

A `TrashItem` has:

- `id`, `type` (`document` or `folder`), `name` (as it was deleted), `docNumber` (a document's, else null), `kind` (the
  file kind for an icon, as a document's, or `folder`) and `size` (a document's, in bytes);
- `contents`, the `{ folders, documents }` a folder took that is still in the item's state, counting only what the
  caller can read, and null for a document;
- `deletedFrom`, `{ folder, path }`: `folder` is a `FolderRef` while the folder it was deleted from is live, in a Store
  and readable by the caller, else null, and `path` the folders' names from the Store down, as they are now when
  `folder` is given and as they were at the delete otherwise;
- `matter`, the matter that folder is in now while `deletedFrom.folder` is given, so it goes with the path, and the one
  recorded at the delete otherwise;
- `deletedBy` and `deletedAt`;
- `removedBy`, `removedAt` and `destroyAfter`, the night the job will destroy it. They are null unless the item is
  removed, and `removedBy` is null too for one removed before Healdan recorded who.

The calls:

- **`GET /trash?view=mine|everyone|removed`** lists a page of items, with `removedDays` (the days an administrator can
  still restore a removed item) beside the usual page fields. `mine` is what the caller deleted that is still in the
  Trash, and the default. `everyone`, the items in the Trash, and `removed`, the items removed from it, are for
  administrators: anyone else gets `403 admins-only`. `sort` names one of the app's Trash columns: `name`,
  `docNumber`, `deletedFrom`, `deleted`, `deletedBy`, `removedBy`, `removed` or `destroyed`; `order` is `asc` or
  `desc`. Without `sort` it sorts by `removed` in the `removed` view and by `deleted` in the others. Without `order`,
  names and numbers go A to Z or smallest first, and times newest first. The page's `total` counts the items.
  - `name` sorts ignoring case, and `docNumber` as a number, with folders, which have none, last either way.
  - `deletedBy` and `removedBy` sort by the names recorded when the item was deleted or removed, ignoring case.
  - `deletedFrom` sorts as the app's column shows it: by the client's and the matter's numbers of the matter recorded
    at the delete, each as a number, so 998.9 comes before 998.10 whichever Store each is in, then by the folders
    inside the matter on the path recorded then, folder by folder, ignoring case. An item deleted from outside a
    matter, as a matter's own folder is, comes after those, by its whole path. So an item whose folder was renamed
    or moved since sorts by its old place, though `deletedFrom.path` gives the new one whenever `deletedFrom.folder`
    is given. Sorting by the path shown would mean building every item's path before paging.
  - `destroyed` sorts as `removed` does: the night an item is destroyed follows from when it was removed.
  - An item with nothing to sort by comes last either way.
- **`POST /trash/{id}/restore`** restores an item and what its delete took, and answers `200` with `{ place, item }`:
  where it went, as the folder's `FolderView`, and the item, restored. With no body, or no `folderId`, it goes back
  to the folder it was deleted from, and `409 place-gone` says that folder isn't there for it. Ask the person where, and
  send `{ "folderId": n }`: that is refused as a move there would be (`404`, `409 filing-rule`, `403 forbidden` or
  `admins-only`, then `409 already-filed` and `refused`). A caller restores the items they deleted, while they are in the
  Trash, and needs Delete on them; an administrator restores anyone's, from the Trash or from Removed. An item that
  doesn't exist, is restored or destroyed already, is someone else's, or is removed (for anyone but an administrator) is
  `404`. A Store's item, which only an administrator makes, is `409 refused`, with or without `folderId`, before
  anything is written, as no folder a client could send would change where it goes: "A Store is restored from Deleted
  Stores on the Admin app's Stores page." (`POST /v1/admin/stores/{id}/restore`, see
  [Stores](#stores)).
  A restore brings back only what that delete took, queues the documents for indexing, and never brings back what was
  removed since.
- **`DELETE /trash/{id}`** removes an item, moving it and what it holds from the Trash to Removed, and answers `204`.
  The caller's own, or anyone's for an administrator. After `removedDays`, the nightly job destroys it.
- **`DELETE /trash`** empties the caller's Trash, moving every item they deleted that is still in it to Removed, and
  answers `204`. It has no checks.

Healdan's rules decide on all of these as they do on every route, so a client's pre-checks only shape the answer.

## Favorites

The user's bookmarks in LogicalDOC, apart from those on matters' workspaces, which are My Matters.
`GET /me/favorites` lists them in one page, folders first, then documents, each by its `name`. `POST /me/favorites`
takes exactly one of `folderId` and `docNumber`, and answers `201`; adding a favourite twice answers `201` with the
existing one. `DELETE /me/favorites/{id}` takes the bookmark's `id` from the list. A matter's workspace is `400`,
and what the user can't read is `404`.

- **A favourite's name.** Each favourite has a `name` beside its `item`: the bookmark's title, which only its owner
  sees. It's the item's own name
  (`item.name`) until the user gives it one of its own, and differs from `item.name` once they have.
- **`PATCH /me/favorites/{id}`** with `{ "name": "Smith Real Estate Docs" }` gives it one and answers `200` with the
  favourite. A `name` that is `null`, empty or only spaces puts back the item's own name; a body without `name` is
  `400`. Another user's favourite, one that doesn't exist and one whose item the user can no longer read are `404`.
  A name over 255 characters is `422 validation` with `too-long`, and one with a control character is `invalid`. A
  `/` is fine: it's a label, not a file name, and so is an emoji.
- **Renames follow.** A favourite whose name is still its item's takes the item's new name when the folder or
  document is renamed, by any route: the API, a check-in under another file name or LogicalDOC's own code. Every one
  of them stores the folder or document through LogicalDOC's DAO, whose listeners
  `FavoriteNamesDocumentListener` and `FavoriteNamesFolderListener` (in `healdan-core`, last of Healdan's) compare the
  name before the store with each bookmark's title, exactly, and give the new name to those that match once the
  store's transaction has committed, in a transaction of their own, so a bookmark that can't be renamed never fails
  the rename. A favourite with a name of its own keeps it. Bookmarks whose item was renamed before Healdan
  did this can't be told from ones their owners named, so they keep the names they have.

## My Matters and Recent Clients

`PUT /me/matters/{folderId}` adds a matter to the caller's My Matters, taking the matter's workspace folder
(`folderId` in a matter) and answering `204`; adding one already there is `204` too. A folder that isn't a matter's
workspace, one the caller can't read and one that doesn't exist are all `404`. `DELETE /me/matters/{folderId}`
removes it, and `204` is the answer when it wasn't there. `GET /matters/mine` lists the result.

`GET /clients/recent` lists the clients of the caller's Recent Matters and My Matters, each once, by name then
number, as a plain array of `number` and `name`. Healdan has no list of all clients, and a client of a matter the
caller can no longer read isn't listed.

`GET /clients/{number}` is one client (`id`, `number` and `name`), by the number people know it by, and
`GET /clients/{number}/matters` its matters that the caller can read, by matter number, paged with `offset` and `limit`
and with their `total`. Use it to show a client's matters: `GET /search?scope=clients&q=7` also finds the clients whose
names contain a 7. Both are `404` for a client with no matter the caller can read, as for one that doesn't exist.

## Check-Outs and Devices

A check-out is held on a **device**: the `device` the token signed in with. A client that edits a local copy needs
this, because the same person may have the document open on two computers.

- **The hold names its device.** `hold.device` (`id`, `name`, `app`) is shown only to the user who holds the
  check-out. It is `null` for anyone else, for a lock, and when no device holds it: a check-out from the web page,
  from Healdan's own pages on the web session, or from a token that signed in with no device. A client treats a
  check-out whose `device` is its own as its own, so nobody else gets it.
- **The hold says where it's held, for showing.** `hold.heldOn` (`name`, `app`) is the computer's name and the app,
  with no device id. It's given to the user who holds the check-out and to administrators, so an administrator can
  say which computer to check it in on, and it's `null` for anyone else, for a lock, and when no device holds it.
  Problems that carry the `hold`, such as `409 checked-out` and `held-elsewhere`, give it on the same terms. Show
  it; never decide anything by it.
- **`POST /documents/{docNumber}/checkout`** takes an optional body: `{"app": "LibreOffice"}` records the app the
  document is opened in, and `{"move": true}` moves your own check-out from another of your devices to this one.
  The move is recorded in the history as a check-out. Edits the other device hasn't saved are not in Healdan.
- **`409 held-elsewhere`** is the answer, from any of your other devices, to a check-out without `move`, a save, a
  check-in, a release without `elsewhere` (below) and a change of properties on a document you have checked out
  on one device. The problem carries the `hold` and `lastSaved`, when the content was last stored, so a client can
  warn that what the other device hasn't sent is not in Healdan. The web page itself, which doesn't go through the
  API, is never refused for a device.
- **A check-out with no device** (from the web page, from Healdan's own pages, or from a token that signed in with
  none) works from any of your devices until a check-out or a save through the API records one.
- **Releasing another device's check-out:** `DELETE /documents/{docNumber}/checkout?elsewhere=<device id>` lets
  the user who holds the check-out release it while another of their devices holds it, for a device that's lost or
  out of reach. What that device hasn't saved isn't in Healdan, and is lost to the document, so ask the person first,
  as the web page's warning does, and send the `hold.device.id` the warning named. Only a check-out held on that
  device is released, as it may have moved since: one on another of your devices is `409 held-elsewhere`, and one
  no device holds, or someone else's, `409 checked-out`, administrators included. Any route may send it, the web
  session too. The document's history records the release with the device's name and app, and that device's saves
  with `ifHeld: true` are `409 not-held` until it checks the document out again. Without `elsewhere`, the release
  is `409 held-elsewhere`. Someone else still gets `409 checked-out` or `locked`, an administrator releases as before
  without it, and a check-out held on the caller's own device is released as it would be without it. An
  administrator's release is recorded in
  the same way: whenever a check-out a device holds is released from anywhere but that device, the history's comment
  names the device and its app, such as "Released while checked out on Healdan Helper on MacBook (Word)".
- **Healdan's own pages are no device.** On the web session, a document you have checked out on one of your devices
  is `409 held-elsewhere`, as for a token with no device, and `move` can't bring the check-out to the page. A release
  with `elsewhere` naming the device can end it.
- **Filing with `checkOut: true`** holds the new document on the filing token's device, with no `app`, as
  `POST /documents` takes none.
- **A free document** is checked out for a save, saved and checked in again, so a client needn't check out
  first. A client that edits for a while checks out when it opens the file.

## Saving Safely

`POST /documents/{docNumber}/versions` takes three optional members in its `version` part, so that a client
working from a local copy doesn't overwrite something it hasn't seen, and can send a save again after a lost
answer.

- **`ifVersion`**, the document's `version` the save started from, such as `"2.1"`. A document at another version
  is `409 version-moved`, nothing is stored, and the problem carries the `document` as it is now. If its
  `fileVersion` is still the one the client started from, nobody stored newer content: someone changed its
  properties or name, and the client may send the save again with the new `ifVersion`.
- **`ifHeld: true`** makes the save apply only while the document is checked out to you, and, from a device, held on
  that device. A free document is `409 not-held`, because its check-out was released (from the web page, or with
  `elsewhere` from another device) or checked in from the web page. So is one checked out again where no device holds
  it, from the web page say, after the device's own check-out ended: its copy is no longer the one checked out.
  Without it, a free document is checked out for the save. Another device's check-out is `409 held-elsewhere` either
  way.
- **`saveId`**, a UUID the client makes for a save and sends again, unchanged, if it didn't hear the answer. The
  server keeps the last one stored for each document, with the version it stored. A save that repeats it stores
  nothing. It's answered `201` with the document as it is now while the document's file is still that version's,
  even if its properties have changed. Once newer content has been stored, from the web page say, or that version
  has been deleted, it's `409 version-moved`, so a late retry is never answered with someone else's content. A
  `saveId` that isn't a UUID is `422 validation`.

Nothing is stored unless every check passes. They run in this order, and the first that fails gives the answer
(the docs page has the whole list):

1. read access (`404`);
2. a repeated `saveId`, answered `201` or `409 version-moved` as above;
3. the Write permission (`403`);
4. someone else's check-out or a lock (`409 checked-out` or `locked`), and your own on another device
   (`409 held-elsewhere`);
5. `ifHeld` (`409 not-held`), then `ifVersion` (`409 version-moved`);
6. an immutable or archived document (`409 refused`);
7. the name, the file and the comment (`413`, `422`).

A rule that refuses the check-in itself is `409 refused`. A new version that is an email of another message than the
document's is `409 already-filed` when the document's matter holds that message in a copy you can read. Either way the
document is left as it was, and checked out to you.

## Restoring a Version

`POST /documents/{docNumber}/versions/{version}/restore`, with no body, makes an earlier version's file the document's
new version, at the top of its timeline, and answers `200` with the document. Nothing between is lost. `{version}` is
a row's `version` from `GET /documents/{docNumber}/versions`, and the file restored is that row's `fileVersion`, so a
row that kept its file (a change of properties, a move or a rename) restores the file it shows.

It's stored as a save is, as a new version: the next major number, as `kind: version` makes (2.2 becomes 3.0), since
a version is named by its major number. It's stamped with its new number when it's a Word or LibreOffice file that
carries the doc ID (see [Doc IDs in Word and LibreOffice Files](#doc-ids-in-word-and-libreoffice-files)), and has the
comment `Restored from Version {n}`, `{n}` being the row's `version` without a final `.0` (`1.1`, or `1` for
`1.0`). The document's properties, name and folder don't change, but a
name whose extension isn't the old file's takes the old one, as the content is that kind again: restoring version 1.0
of a `Lease.doc` that's now `Lease.docx` makes it `Lease.doc` again.

The checks run in this order, and the first that fails gives the answer, changing nothing:

1. read access and the version (`404`);
2. the Write permission, and a document protected by a password (`403`);
3. any hold (`409 checked-out` or `locked`), your own check-out included: check it in or release it first; your
   check-out on another device is `409 held-elsewhere`;
4. an immutable or archived document (`409 refused`);
5. a version whose file is the current one (`409 already-current`).

Storage that can't be reached is `503 storage-unreachable`. The restore checks the document out to you and checks it
in with the file. A rule that refuses the check-in is `409 refused`, or `409 already-filed` when the old file is an
email of another message that the document's matter holds in a copy you can read. Either way the document's content
and properties are as they were, though its history records the check-out and its release. Whatever fails, the
check-out the restore made is released, so the document is never left held. A restore the server can't store is
`500 server-error`, whose `detail` says what's left: the document as it was, or its content the file restored, as a
version that isn't in its timeline. Either way you can try the restore again.

## Copying a Document

`POST /documents/{docNumber}/copy` with `{"folderId": 1234}` makes a copy of the document in the folder and answers
`201`, with the copy's address as `Location`, and `{"document": …, "linked": false}`: the copy as a list shows it, and
whether it was linked to the document. The copy is a new document, with a doc # of its own, at the first version,
from the document's current file, and with its Date Filed now. It's filed as a new document is, so it keeps the
document's name and properties, but takes the target's Client and Matter, and the values the target's folders pass
down where the document's were blank or the same; a different value is kept as the copy's own. A Word or LibreOffice
file is stamped with the copy's own doc ID (see [Doc IDs in Word and LibreOffice
Files](#doc-ids-in-word-and-libreoffice-files)), and an email's copy is filed as that message in the target matter.

The copy carries nothing else: no permissions of its own, no notes, no links, no legacy doc #, no check-out or lock,
and it isn't immutable even when the document is. A check-out or a lock on the document doesn't stop a copy, which
takes the last file saved. The document's history records the copy (`event.copyed`), with where it went; the copy's
starts with its filing. A copy doesn't check the folder's required properties, as filing does, so it can be made in a
folder whose form asks for a value it doesn't have, as a move can.

With `"link": true` the copy is linked to the document, as a link of type `copy` that [Links Between
Documents](#links-between-documents) lists as `copied-from` on the copy and `copy` on the document. The link is made
after the copy is stored, and when it can't be made the copy stands and `linked` is `false`.

The checks run in this order, and the first that fails gives the answer, making nothing:

1. no `folderId` (`400`);
2. read access to the document and to the folder (`404`); a shortcut has no address of its own, so it's `404` too;
3. a folder that can't hold documents: a Store, a matter's top level, a search folder (`409 filing-rule`);
4. the Write permission on the folder (`403 forbidden`, with `cause` `no-write`);
5. the Download permission on the document (`403 forbidden`, with `cause` `no-download`), and a document protected
   by a password (`403 forbidden`, with `cause` `protected`);
6. a document whose file is empty, which can't be stored (`409 refused`);
7. an email the target matter already holds, its own matter included (`409 already-filed`, with the copy the matter
   holds as `document`).

The copy reads the document's file before it stores anything, so storage that can't be reached is
`503 storage-unreachable` with nothing made. A refused copy can leave a gap in the doc #s, as a refused filing can.

## Copying a Folder

`POST /folders/{id}/copy` with `{"folderId": 1234}` copies a folder inside a matter into another folder, with what you
can use inside it, and answers `201`, with the new folder's address as `Location`, and:

```json
{ "folder": { … }, "folders": 3, "documents": 12, "leftOut": 2, "failed": [] }
```

`folder` is the new folder, as `GET /folders/{id}` shows it; `folders` counts the folders made, the new one included,
and `documents` the documents copied. Each folder you can read is made under the copy, top down, with its name and
the property values set on it (not those passed down to it), following its new parent's permissions: none gets
permissions of its own. Each document you can read and download is copied as [Copying a
Document](#copying-a-document) copies one. With `"link": true`, each copy is linked to its own source.

What you can't use is left out and counted in `leftOut`, without saying which: a folder you can't read (what's inside
it isn't counted), a document you can't read or download, one protected by a password, a search folder, a folder
alias and a shortcut. A document
that fails on the way, such as one whose file is missing from storage, goes in `failed` as `{"name", "detail"}` and
the copy goes on, so a copy that stops half way leaves what it made; so does a folder that can't be made, or that was
deleted or closed to you before its turn, and nothing inside it is made. A copied document whose link can't be made
stands, and is in `failed` too, saying so.

The checks run in this order, and the first that fails gives the answer, making nothing:

1. no `folderId` (`400`);
2. read access to the folder and to the folder it goes into (`404`);
3. a Store, a matter's own folder or a search folder, administrators too, or a folder it goes into that is the
   folder itself or inside it (`409 not-copyable`);
4. a folder it goes into that holds no folders, a Store or a search folder (`409 filing-rule`), and a matter's own
   folder, unless you're an administrator (`403 admins-only`, with `cause` `into-top-level`);
5. the Add permission on the folder it goes into (`403 forbidden`, with `cause` `no-add`), then the Write permission
   on it when the folder holds a document you can copy, as copying a document needs (`403 forbidden`, with `cause`
   `no-write`); a copy of folders alone needs only Add;
6. a folder there that you can see with its name, compared without regard to case (`409 name-taken`): nothing is
   renamed on the way in, so a copy into its own parent is refused;
7. more documents you can copy than the limit, 50 unless an administrator sets `copy.maxDocuments` in `hd_setting`,
   or more than 1,000 folders you can read, the folder itself included, a fixed cap (`413 too-large`); what's left out
   doesn't count;
8. an email that would be copied that the target matter already holds, or two that would be copied that are the same
   message (`409 already-filed`, with the copy as `document`); only the emails you can read and download count;
9. one of Healdan's rules refusing the new folder (`409 refused`).

The copy is one request, which runs until everything is made, at about 1.2 seconds a document, so 50 documents take
about one minute and can outlast a reverse proxy's timeout (see [Known
Limitations](../../install/known-limitations/#the-user-app)). If the request is cut off, the copy carries on at the
server.

## Downloading Several as a ZIP

`GET /zip?doc=1001&doc=1002&folder=1234` answers several documents, or a folder's tree, as one archive
(`application/zip`), streamed, named in `Content-Disposition` as `{folder}.zip` for one folder alone and
`Documents.zip` otherwise. It's a `GET`, so a page on the web session starts it as a plain navigation, with no
`X-Healdan-Client` header. `GET /zip/plan` with the same query makes the same checks and answers what the archive
would hold, recording nothing:

```json
{ "name": "Documents.zip", "documents": 12, "bytes": 3481920, "leftOut": 2 }
```

A client asks for the plan first, so a refusal arrives as an ordinary problem and the toast has its numbers, then
starts the download.

A document named with `doc` goes in at the archive's top, if you may download it. A folder named with `folder` goes in
under its own name, with every folder inside it, at every level, that you can read, each as an entry of its own ending
in `/`, so an empty one is kept, and every document in them that you can read and download. Only each document's
current file goes in.

Each name in the archive is made as a filed email's attachments' file names are: `/ \ : * ? " < > |` and control
characters become `_`, spaces at either end and dots at the end go, as Windows' extractor refuses them, a name is cut
to 255 characters, and one with nothing left is `_`. So no entry leaves the archive's root, and Windows, macOS and
Linux all unpack it. Two entries that would then share a path, compared without regard to case, get ` (2)`, ` (3)`
before the extension, or at the end of a folder's name.

What you can't use is left out and counted in `leftOut`, without saying which: a document you can't read or download,
one protected by a password, a shortcut, a folder you can't read, a hidden folder, a search folder (a named one too)
and a folder alias. What's inside a folder left out isn't counted.

The checks run in this order, before the first byte, and the first that fails gives the answer:

1. nothing named, more than 200 `doc` and `folder` values together, repeats included, or a value that isn't a whole
   number from 0 up (`400`); the address stays well inside the 8 KB a server or a proxy takes for a request's line
   and headers, and a client asks for a larger selection's folder instead;
2. read access to each document and folder named (`404`);
3. the Export permission on each folder named (`403 forbidden`, with `cause` `no-export`); documents alone need only
   Download;
4. more documents that go in than the limit, 1,000 unless an administrator sets `zip.maxDocuments` in `hd_setting`,
   more bytes of their files than 2 GB (2,147,483,648) unless an administrator sets `zip.maxBytes`, or more than
   1,000 folders that go in, the folders named included, a fixed cap as a folder's copy has (`413 too-large`); what's
   left out doesn't count, and the reading stops at the limit, so the `detail` says the limit and that the selection
   holds more, not its whole size;
5. nothing that would go in (`403 forbidden`, with `cause` `no-download`);
6. for the download, storage that can't be reached right now (`503 storage-unreachable`), as for a single
   document's content: the first document's file is opened, and so is the first file of each other Store the archive
   takes from, as each Store keeps its files on a storage backend of its own.

A file that fails once the archive has begun cuts it short: the archive is left unfinished, with no central
directory, and the connection is closed with no end to the body, so the browser shows a failed download rather than a
whole one with files missing. That can't be said better from inside a stream.

Each document that goes in is recorded as downloaded once its file is in the archive, as `/content` records one, and
each folder named gets LogicalDOC's folder event `EXPORTED`. Nothing is recorded for what's left out, nor for a
`HEAD`, which answers the headers alone.

## Links Between Documents

A link joins two documents: an email and an attachment filed with it, a copy and the document it was copied from
(when the copy asked for it, see [Copying a Document](#copying-a-document)), or two documents linked in LogicalDOC
before. `GET /documents/{docNumber}/links` lists the document's links,
oldest first, as a page with `canRemove` beside the usual page fields. Each link has its `id`, the other document as a
list shows it (`document`), and its `kind`, what the other document is to this one:

| `kind` | The other document |
|---|---|
| `attachment` | An attachment filed with this email, by `POST /emails` or Save to Matter |
| `attached-to` | The email this attachment was filed with |
| `copied-from` | The document this one is a copy of |
| `copy` | A copy of this document |
| `linked` | Any other link |

It needs read access to the document. A link whose other document is deleted, outside the Stores or one you can't
read isn't listed, and isn't counted in `total`. `canRemove` says whether you have the Write permission on the
document, which removing its links takes.

`DELETE /documents/{docNumber}/links/{id}` removes a link for good and answers `204`. Both documents stay, and the same
two can be linked again afterwards. It's `404` for a document you can't read, a link that isn't the document's or one
it doesn't list, then `403` without Write. Removing an `attachment` link is allowed: the email's `/message` then no
longer gives that attachment a `docNumber`, so it can be saved to the matter again. Only `attachment` links count
there, so a `copy` link on an email never makes one of its attachments look filed.

A removal is recorded in both documents' history, after the link is gone: an `event.changed` entry on each, by the
caller, with the session's address and client, whose comment names the other document, as in
`Removed the link to # 13, Contract.pdf`, and marked as a removed link in Healdan's own table, so a comment typed the
same way elsewhere doesn't count as one. The Admin app's Audit Trail shows it as "Removed a link". A link to the
document itself gets one entry. Nothing is recorded when the link was already gone, or already deleted by LogicalDOC's
own routes, and a failure to record it is logged and leaves the removal and its `204` as they are.

Only this route records a removal.

## Permissions

Who can use a matter's folder or a document, as the User app's Permissions… dialog shows and changes it. Anyone who can
read the folder or the document may look; a change needs the Security permission on it, which administrators always
hold. The Admin app's own routes, with the 25 permissions flag by flag, are under
[A Workspace's Folders](#a-workspaces-folders).

`GET /folders/{id}/access` answers the folder's rows, its own or those of the folder it follows:

```json
{
  "folderId": 1234,
  "follows": { "id": 1200, "name": "1001.1 Charter Dispute" },
  "rows": [
    { "groupId": 12, "name": "Partners", "person": false, "userId": null, "level": "read-write",
      "permissions": ["read", "download", "write", "add", "delete", "rename", "print", "move", "email", "preview"],
      "owner": false }
  ],
  "parentRows": [],
  "canChange": true
}
```

`follows` is null when the folder has rows of its own. A row is a group, or a person's own group with `person` true and
the person's `userId`, at a `level`: `read-only` (Read, Preview, Download, Print and Email), `read-write` (those, and
Write, Add, Rename, Move and Delete), `full-access` (all 25), `can-see` (Read alone, a Store's level) or `custom` for
any other set. `owner` marks the matter's owner's row. `parentRows` are what the folder's parent grants, for a folder
inside a matter, which can't grant more, so a client can grey out what the parent doesn't allow; a matter's own folder
has none. `canChange` is whether you hold Security on the folder.

It takes a matter's own folder and the folders inside it. A Store, a template's folder, a search folder, a folder in
the Trash and a folder you can't read are `404`, as an unknown id is: only an administrator changes those, in the
Admin app.

`PUT /folders/{id}/access` takes `{ "rows": [...] }`, the folder's own rows, all of them (Set Own Permissions), or
`{ "followParent": true }`. Each row is `{ "groupId", "level" }` or `{ "userId", "level" }`: a named level sets exactly
its permissions, and `custom` keeps the row's permissions as `GET` gives them, so a row the User app can't edit flag by
flag can still be sent back as it is. `custom` keeps the row as it's stored when the change arrives: a row someone
changed since you read it keeps its new permissions. A group or person left out gets nothing on the folder, and inside a matter the
folders below narrow with it. It answers the folder's rows as `GET` does.

`GET /documents/{docNumber}/access` answers the document's folder by id and name (`folder`), what the folder grants
(`rows`), the document's own rows (`exceptions`), and `canChange`. An exception is the group's or person's access to
the document, whatever the folder says: it can raise them, lower them, or let in someone the folder doesn't, but it
can't keep out anyone the folder lets in. Its level is a document's: Read/Write without Add, and Full Access the 21
permissions a document's row holds (no Add, Import, Export or Store). The document is one the other document routes
take, so one you can't read, one outside the Stores and a legacy shortcut are `404`. `PUT /documents/{docNumber}/access`
takes `{ "exceptions": [...] }`, rows as a folder's, and gives the document exactly those; an empty list removes them
all.

A change's checks run in this order, the first that fails giving the answer, and a refusal changes nothing:

1. a body that isn't the JSON expected, a level the contract doesn't list among them (`400`);
2. read access, and for a folder one these routes take (`404`);
3. the Security permission on it (`403 forbidden`);
4. the fields (`422 validation`, each in `fields`): `rows` missing without `followParent: true`, or sent with it;
   `exceptions` missing; more than 200 rows (`invalid`, on `rows` or `exceptions`); a row that names nobody (`required`), both a group and a person (`invalid`), or one an earlier
   row named, a person and their own group being one (`duplicate`); a row's `level` missing, or `custom` for a group or
   person with no row now (`invalid`);
5. the rules (`409 refused`, with the rule's own words in `detail`): a group deleted or a person disabled since you read
   the list, each by name, though a row of theirs kept as it is, or lowered, may stay; a person or group that no longer
   exists; `guest` or a read-only person given more than Read Only; on a folder, P1 inside a matter, and on a matter's
   own folder its owner's row below Full Access, Follow Parent, and a group or person that can't read the Store (an
   administrator lets them read it, or the change takes them off); on a document, a new or changed exception without
   Read; and anything that would take away your own Security: "This would take away your own right to change these
   permissions."

A folder's change is recorded as the Admin app's is (`folder.access-changed`), and a document's in its history, as
LogicalDOC's permission event, and as `document.access-changed`, so the Audit Trail shows either whoever made it.

`GET /groups?q=` finds groups to add, for anyone signed in, as `GET /users?q=` finds people: up to 20 whose name holds
`q`, in any case, the whitespace at either end of `q` left out, sorted by name, as a plain array of `{ "id", "name" }`.
It lists what the Admin app's groups list lists, LogicalDOC's own groups such as `admin` and `guest` among them, never a
person's own group or a deleted one. A blank `q` is `400`.

## Filing Email

A client that files email from a mail program asks two things before it files: what is in the message, and whether
it is filed already. Then it files the message, with any attachments the person ticked. Each call counts only the
documents the caller can read, so none shows that a hidden document exists.

### Looking Inside an Email

`POST /emails/inspect` takes the `.eml` in a multipart part named `file` and says what is in it. Nothing is stored,
so the upload limits apply as for `POST /documents`, and nothing is left on the server afterwards.

```json
{
  "messageId": "abc123@mail.example.com",
  "subject": "Contract for review",
  "from": "Ann Smith <ann@example.com>",
  "to": "Bob Jones <bob@example.com>, carol@example.com",
  "cc": null,
  "sent": "2026-11-03T10:00:00Z",
  "received": "2026-11-03T10:00:05Z",
  "attachments": [
    { "index": 0, "name": "logo.png", "type": "image/png", "size": 70, "inline": true, "message": false },
    { "index": 1, "name": "Contract.pdf", "type": "application/pdf", "size": 48213, "inline": false, "message": false }
  ],
  "copies": [ { "type": "document", "docNumber": 1234, … } ]
}
```

- **The Message-ID** is the header's value without its angle brackets (every pair of them, as some mail programs add
  their own) or surrounding space, compared exactly, case included. It is `null` when the message has none or one
  over 998 characters, and a message without one is never taken for a copy of another. A field the message lacks or
  has damaged is `null`.
- **The recipients,** `to` and `cc`, are each as `from` is, joined with `, `. `received` is the date of the message's
  most recent `Received` header, else its `Delivery-Date`.
- **The attachments** are the message's attachments and inline parts, numbered by `index` in a walk of its parts
  that always gives the same list for the same bytes. An attachment has a file name and is sent as an attachment,
  or has no disposition and isn't shown by the message's HTML; an attached message (`message/rfc822`) is one too,
  with `message: true`, named after its subject when it has no name. A part the HTML shows by `cid:` is `inline`:
  it is listed so that a client can say it is there, and isn't an attachment. Each name is made safe for a Store and an operating system.
  A message that is encrypted (S/MIME) or rights-protected has no readable parts, and lists none, nor does one
  signed opaquely (S/MIME) more than three times over.
- **The copies** are the documents that are copies of this message and that the caller can read, oldest first, as
  `GET /emails` finds them below.
- **Refusals.** A request without a `file` part is `400`, a file over the upload limit `413 too-large`, and a file
  that isn't an email (empty, not MIME, or with no header lines) `422 validation` with the field `file` and the
  code `not-an-email`. Only an `.eml` is read: an Outlook `.msg` is `422`.

### Finding a Message's Copies

`GET /emails` takes `messageId`, once for each message, from 1 to 100 times, and says for each where it is filed:

```text
GET /api/v1/emails?messageId=abc123%40mail.example.com&messageId=%3Cdef456%40mail.example.com%3E
```

```json
{
  "items": [
    {
      "messageId": "abc123@mail.example.com",
      "copies": [
        { "document": { "type": "document", "docNumber": 1234, … }, "address": "https://healdan.example/app/doc/1234" }
      ]
    },
    { "messageId": "def456@mail.example.com", "copies": [] }
  ]
}
```

- **Percent-encode every value.** A Message-ID can hold a `+`, `&`, `=` or `#`, which a query string reads in its
  own way. With or without angle brackets, it is the same Message-ID.
- **One item for each different Message-ID,** in the order they were first asked, with the Message-ID as Healdan
  compares it. A value that isn't a Message-ID (blank, or over 998 characters) is answered as it was sent, with no
  copies. No `messageId`, or more than 100, is `400`.
- **The copies** are the documents the caller can read, oldest first. A deleted document and a shortcut are left
  out, and so is a document from before Healdan with no numeric doc #, as in every list.
- **`address`** is where the User app opens the document: the server's public address (`LOGICALDOC_PUBLIC_URL`),
  or, when there is none, the address the request was made to, then `/app/doc/` and the doc #. A client links to
  it as it is.

### Filing an Email and Its Attachments

`POST /emails` files an `.eml` whole, as received, attachments inside. It takes two multipart parts: `email`, JSON
with `folderId`, `properties` (as `POST /documents` takes them) and `attachments`, and `file`, the `.eml`:

```text
email={"folderId": 812, "properties": {"docclass": "Letters"}, "attachments": [1, 2]};type=application/json
file=@message.eml
```

```json
{
  "email": { "type": "document", "docNumber": 1234, "name": "Contract for review.eml", … },
  "attachments": [ { "type": "document", "docNumber": 1235, "name": "Contract.pdf", … } ],
  "skipped": [ { "index": 2, "code": "already-filed", "document": { "type": "document", "docNumber": 998, … } } ]
}
```

The answer is `201`, with the email's address as `Location`.

- **The email** is filed as `POST /documents` files a document: the next doc #, named after its subject, with its
  email fields read from the message.
- **Each attachment ticked** in `attachments`, by the `index` `POST /emails/inspect` gave it, becomes a document of
  its own in the same folder, with its own doc #, named by its file name and linked to the email (a link of type
  `attachment`, the email first, which the app's Links section shows). Leave `attachments` out to file the email
  alone. An inline part, such as a logo the message shows, can't be ticked.
- **The properties** sent apply to the email and to each attachment. Anything not sent inherits from the folder.
  The email fields can't be sent: each document takes its own from its file, and a value for one is `422` with the
  code `read-only`.
- **An attached message** (a forward) is filed as an `.eml` of its own, so it gets its own email fields. One whose
  message the matter already holds is skipped, not refused, and listed in `skipped` with its copy; the email still
  files. So is an attached `.eml` or `.msg` file the matter holds. A copy from before Healdan has no doc #, so its
  `document` is `null`.
- **All or nothing.** Everything is checked before anything is stored: the folder (`404`, `409 filing-rule`,
  `403`), the email (`413 too-large`, `422 not-an-email`), whether the matter holds it already, each ticked
  attachment against the upload rules, then the properties. A `422` names a ticked attachment's problem under the
  field `attachments[<index>]`, such as `attachments[2]`, so a client can show it by that attachment, with its index
  and name in the `detail` too, and an index that isn't an attachment with the code `not-an-attachment`. An index
  sent as `null` is `attachments`. If storing then fails part way, everything stored is taken back to the trash before the
  answer, so the answer is either everything filed or nothing filed.
- **`409 already-filed`** means the matter already holds this message, by its Message-ID; the problem's `document`
  is the copy. A client that repeats a filing whose answer it lost meets this, naming the copy its first try made,
  and can take it as done. A repeat that arrives while the first try is still filing waits for it to end, then meets
  this, or files the email if the first try was taken back, and so does a `POST /documents` of the same message.
  One that waits more than 30 seconds is `409 filing-in-progress`: send it again. The same refusal comes from the
  web page and every other way a copy of the message could reach the matter.

### Reading a Filed Email

A filed `.eml` or `.msg` can be read as a message, for a client that shows email without opening a mail program. All
of these need the Preview permission on top of reading (`/parts/{id}` needs Download unless it is `inline`, and Save
to Matter needs Download on the email and Write on its folder), and answer `404 not-an-email` for a document that
isn't an email, `404 not-found` first for one the caller can't read, and `403 forbidden` for one protected by a
password.

| Route | Answers |
|---|---|
| `GET /documents/{docNumber}/message` | The subject, From, To, Cc, Sent and Received, the attachments (`index`, `name`, `type`, `size`, `message`, and the `docNumber` of a document already filed from it that the caller can read), and the `body` address. Pictures the body shows aren't attachments |
| `GET /documents/{docNumber}/message/body?pictures=` | The body as a page of its own, `text/html;charset=utf-8`, recorded as the caller's view of the email (`event.viewed`), once per person and email in half an hour |
| `GET /documents/{docNumber}/message/parts/{id}` | An attachment, by its `index`, as a download: `Content-Disposition: attachment`, recorded as a download of the email. With `?inline=true`, a PDF or a picture every browser draws (JPEG, PNG, GIF, WebP, BMP or SVG), known by its type or by its name, to show in place as that type, under Preview, recorded as a view of the email, as the body is; any other, a TIFF or a HEIC included, is `404 no-preview` |
| `POST /documents/{docNumber}/message/attachments/{id}/file` | Save to Matter: files the attachment in the email's folder as a document of its own, linked to the email as `attachment`, as `POST /emails` does. It takes the properties the email was filed with (its own values of the properties that can be changed, without the email fields, the legacy doc # and any a new document there can't take now, such as an author whose account was deleted, or a property or Subclass that doesn't fit the Class sent), and an optional JSON body, `{"properties": {…}}`, as `POST /documents` takes them, is laid over them. `201`; saving it again files another copy, but an attached message the matter holds is `409 already-filed` with the copy |

Each of them takes `?version=`, a version from the email's timeline such as `1.0`, as `/preview` does: that version's
message, its body, its attachments and Save to Matter of one of them. `/message`'s `body` address names it too. A
version the document doesn't have is `404 not-found`.

Reading the email is recorded as a view of it, as a preview is (see [Previews](#previews)): its body and its
attachments shown in place are one view, once per person and email in half an hour, whichever is served first, so the
body asked again with `pictures=true`, or an attachment shown after it, adds none. `/message` itself records nothing,
and nor do a `HEAD`, a refusal or a `404`.

The body page is cleaned by the server: no script, event handler, form, `object`, `embed`, `iframe`, `base` or meta
refresh, no link but `http`, `https` and `mailto` (each opening in a new window, `noopener noreferrer`), and styles
with no `url()` or `@import`. Pictures the message carries are embedded as `data:` addresses, up to 2 MiB in all
(a placeholder past that); pictures from the internet are removed unless `pictures=true`. Its own
`Content-Security-Policy` sandboxes it (`sandbox allow-popups allow-popups-to-escape-sandbox`), allows no fetch but
embedded pictures (`default-src 'none'`, `img-src data:`, plus `https:` with `pictures=true`) and lets only the
same origin frame it, so a client shows it in `<iframe sandbox="allow-popups allow-popups-to-escape-sandbox">`, never
with `allow-scripts` or `allow-same-origin`. It is a `GET` that changes nothing, so the web session may ask for it as
a frame's address. Every answer that serves stored bytes inline, an attachment with `inline=true` or a picture from
`/preview`, carries `X-Content-Type-Options: nosniff` and `Content-Security-Policy: sandbox`, so going to one directly
runs no script.

`/message` pairs each attachment with the document filed from it by the name and size it was filed with (CE numbers a second file of one name, `Name(1).ext`), then by order for identical ones, so two attachments of one name are told apart. The body's answer is `Referrer-Policy: no-referrer`. An inline part (one the body shows) isn't an attachment: `/parts` and Save to Matter answer `404` for it, as `/message` doesn't list it. An `.msg` is read through CE's reader into the same views. It keeps no Content-IDs, so every file in it is an
attachment and a `cid:` picture in its HTML shows as a placeholder. Its body is its HTML, whatever the HTML starts
with, or else its text, or else HTML made from its RTF, never the RTF itself, which CE's reader would put before the
text.

## Doc IDs in Word and LibreOffice Files

A Word or LibreOffice file (`.docx`, `.docm`, `.dotx`, `.dotm`, `.odt` or `.ott`) that carries the document
property **`Healdan Doc ID`** has it filled in by the server when it stores the file: on filing (`POST
/documents`) and on every save. The property becomes the doc ID of the version being stored, such as `#1234 v2.1`,
and so does the shown text of each field in the file that displays it, so that the stored file, its preview and
every download show the number.

- **Only files that carry the property** are changed, and nothing else in them. Any other file, and one the server
  can't read as such, is stored as sent, byte for byte.
- **A client that stamps its own copy,** to show the number before the save, works it out from the `version` it
  last read: a save's new number counts from `version` (see [Conventions](#conventions)).

## Thumbnails

`GET /documents/{docNumber}/thumbnail` returns a small PNG of the current file's first page. It needs the Download
permission, as the content does, and isn't recorded as a download. The server makes thumbnails in the background
after each save, of Office files, PDFs and pictures (not SVG or HEIC), so a document whose thumbnail isn't ready yet,
like one whose file has none, is `404`: show a placeholder, and ask again later. Asking never makes one.

The docs page has each one's fields, rules and errors. Every endpoint makes the checks the web page makes, so a
document you can't read through the web page doesn't exist through the API either.

## Previews

`GET /documents/{docNumber}/preview` answers what to show of a file in a page: a PDF's own file, the own bytes
(`image/*`) of a picture every browser draws (JPEG, PNG, GIF, WebP, BMP or SVG), or the PDF conversion of any other
file, a TIFF or a HEIC included (M1.5's queue makes one in the background for Office files; asking never makes one). `HEAD` answers the headers alone. `?version=` asks for a version's, as
for `/content`. It needs the Preview permission on top of reading (`403` without it, and for a document protected by a
password), and isn't recorded as a download, for a picture as for a PDF (it needs no Download permission). Served, it's
recorded in the document's history as the caller's view of it (`event.viewed`), once per person and document in half
an hour, with the address the caller's session signed in from; a `202`, a refusal, a `404`, a `503` and a `HEAD`
record nothing, and a failure to record it never fails the preview. A preview of an earlier file is recorded with the
version that made it. The half hour is kept in the server's memory, so a restart can record one more.

| Answer | When |
|---|---|
| `200`, `application/pdf` or `image/*` | There is a PDF, or the file is a picture every browser draws |
| `202`, with `Retry-After` in seconds (5) and no body | The conversion is queued: ask again after that |
| `404 no-preview` | The type has none, the conversion failed (the "not available" PDF CE stores counts), or its job was given up on |
| `404 not-found` | The document or the version isn't there, or the caller can't read it |
| `503 storage-unreachable` | The file's storage can't be reached, as for `/content` |

A document's `kind` (the one list the File Type filter uses: `word`, `excel`, `powerpoint`, `pdf`, `email`,
`opendocument`, `picture` and `other`) says how a client previews it. The app draws a `picture` and every
other kind from `/preview`, a `picture` that isn't one every browser draws as a PDF, and asks again while it is `202`;
it has no list of types that convert.

## The Sign-In Throttle

Healdan limits wrong passwords on every way in, the API included: five in a row block a username for 15 minutes,
and 20 in a row from one network address block that address for 15 minutes. An administrator can change the
limits ([Passwords and Sessions](../../admin/settings/passwords-and-sessions/#the-sign-in-throttle)).

- **A blocked sign-in** gets `429 too-many-attempts`, even with the right password. The detail says when to try
  again, such as "Too many failed sign-ins. Try again in 15 minutes.", so show it to the person.
- **Attempts during a block don't count,** so they don't make it longer. Still, don't retry by yourself: ask the
  person.
- **`401 password-expired`** comes only for the right password, and doesn't count: it clears the count as a
  sign-in does. The person changes the password in the web page, then signs in with the new one.
- **A request with a token** can get `429` too, while its network address is blocked.
- **A token that no longer works** doesn't count against anyone, so an old token left in a client doesn't block
  its user.
- **A wrong current password at [Change Password](#changing-your-own-password)** counts as a wrong password at
  sign-in.

## Changing Your Own Password

`POST /me/password` changes the caller's own password, as the apps' **Change Password…** does:

```text
POST /api/v1/me/password
Content-Type: application/json
X-Healdan-Client: web

{"currentPassword": "…", "newPassword": "…"}
```

It works only from Healdan's own pages, on the web session (see [Two Ways In](#two-ways-in)): with a device token,
or from a session a client handed over, it's `403 web-session-only`, so a stolen token can't take the account
over. The answer is `204`. Then:

- **Every device token of the account is revoked,** so the Healdan Helper and other clients ask for the new
  password, and the account's other open sessions on the server are closed. The page that changed it stays
  signed in.
- **The change is in the account's history,** as any change of password is.

A refusal changes nothing. The checks run in this order:

| Answer | When |
|---|---|
| `409 refused` | The account signs in through a provider (`hasPassword` is false), or the session was opened as another account (`theirname>yourname`). |
| `422 validation`, `required` | `currentPassword` or `newPassword` is missing or empty. |
| `429 too-many-attempts` | The [sign-in throttle](#the-sign-in-throttle) blocks the account or the request's address, with the wait in `detail`. |
| `422 validation`, `wrong` | `currentPassword` isn't the account's. It counts as a wrong password at sign-in, so five in a row block the account everywhere for 15 minutes; the page stays signed in. A right one clears the account's count, as a sign-in with it would. |
| `422 validation`, `used-before` | `newPassword` is the current password, whatever the install's password history. |
| `422 validation`, `weak` | `newPassword` breaks one of the install's password rules: an entry for each rule, its `detail` the rule's sentence. |
| `422 validation`, `used-before` | The account has had `newPassword` before. `detail` says when. |

## The Sign-In Page's Routes

Healdan's own sign-in page, at `/signin/` (see [The Web App](../the-web-app/#the-sign-in-page)), signs in through five
routes, all public and JSON, which `openapi.yaml` describes under the tag Sign-in. They're for that page alone. Each
takes the web session's rule for a change (`Sec-Fetch-Site: same-origin`, an `Origin` that's the server's own,
`X-Healdan-Client: web`: see [Two Ways In](#two-ways-in)) and answers `403 web-session-refused` when it's broken, so
another site's page can't sign a browser in. A request with a Bearer header is `403 web-session-only`. A session a
client handed over isn't refused: a sign-in replaces it (see
[What a Handed-Over Session May Do](#what-a-handed-over-session-may-do)). A client with a device token uses
`POST /auth/tokens` instead.

| Route | Body | Answers |
|---|---|---|
| `POST /v1/session` | `username`, `password` | `200` `WebSignedIn`; `401 sign-in-failed`; `401 password-must-change`; `403 account-refused`; `429 too-many-attempts`; `422` for a missing member |
| `POST /v1/session/password` | `username`, `currentPassword`, `newPassword` | `200` `WebSignedIn`; the refusals above for the current password; `409 refused`; `422` with `newPassword` `weak` or `used-before` |
| `POST /v1/password-reset` | `username` | `202`, whoever the username is, with no body; `422` for a missing member; `429 too-many-attempts` for an address |
| `POST /v1/password-reset/check` | `token` | `200` with the account's `username`; `410 link-expired` |
| `POST /v1/password-reset/complete` | `token`, `newPassword` | `200` `WebSignedIn`; `410 link-expired`; `422` with `newPassword` `weak` or `used-before`; `429 too-many-attempts` |

`WebSignedIn` is `{ "landing": "…" }`, a path under the install's context path with its query, never an absolute
address, so a person at another name than the public address (an IP, `https://healdan.local`) keeps the session
cookie they were given. M4's callback is the one that keeps an absolute address, at the public address.

- **`POST /v1/session`** runs LogicalDOC's whole sign-in (`SessionManager.newSession`) and Healdan's throttle: see [The
  Sign-In Throttle](#the-sign-in-throttle). A username is trimmed first, and a malformed one in the impersonation form
  (`a>b`, with a blank or padded half or a second `>`) is refused as `401 sign-in-failed`, as a wrong password is. A
  well-formed one whose `b` is no account gets the answer one gets whose `b` is an account `a` may not act as, after the
  throttle and `a`'s own checks, so the answer never tells which usernames exist. It gives the browser its session as a
  provider's sign-in does: a new HTTP session id against fixation, the `ldoc-sid` cookie, and the session bound to the
  HTTP session. A second sign-in on the same browser closes the first.
- **Nothing is said about an account until its password is right.** A wrong password, an unknown username, a provider
  account and a disabled account with a wrong password all get the same `401 sign-in-failed`: "The username or
  password is wrong." Only the right password hears `403 account-refused` ("This account can't sign in now. Contact an
  administrator.": disabled, expired, inactive, outside its working hours, a type that can't sign in) or
  `401 password-must-change` ("Your password has to change before you can sign in.": a temporary password, one reset,
  one that aged out or one too weak for the rules). Acting as another account (`a>b`), a password that has to change is
  `403 account-refused`, as `POST /v1/session/password` doesn't take that form: the person signs in as themselves to
  change it.
- **`POST /v1/session/password`** checks the throttle and the current password as `POST /me/password` does, with a
  wrong one counted as a failed sign-in, then that the account's password has to change (`409 refused` otherwise:
  "Your password doesn't have to change. Sign in with it."). A disabled account, or one whose type can't sign in, is
  `403 account-refused` before anything changes. It stores the new password as `POST /me/password` does, closes the
  account's sessions and device tokens, and signs in with the new password. Other refusals of that final sign-in
  (inactivity, working hours) are `403 account-refused` too, and can come after the change was stored.
- **`POST /v1/password-reset`** answers `202` whoever the username is, before the account is looked up: one
  background thread takes the requests in turn, so the answer's timing says nothing of the account. An email goes only
  to an enabled account of the default tenant that has a password of its own, is not a system account and has an email
  address, while `forgotPassword` is true, and never more than one a minute for an account: requests for one account
  take turns, so that wait holds under load. While the throttle blocks the request's address, or once the address has
  asked ten times in 15 minutes, whatever the usernames, it's `429 too-many-attempts` and nothing is sent. A new
  request marks the account's earlier links used, and so does any change of the account's password, such as an
  administrator's Reset Password or the person's own Change Password. The email is LogicalDOC's
  `psw.rec2` template, with its link `<public address>/signin/new-password#<token>`.
- **The token** is 32 random bytes, base64url without padding (43 characters). It's in the link's `#` fragment, which
  browsers never send, so it's in no access log or `Referer`: the page reads it and sends it in a body. Healdan stores
  only its SHA-256, in `hd_password_reset`, never the token.
- **`POST /v1/password-reset/check`** reads and changes nothing. `410 link-expired` ("A link to choose a new password
  works once, within 15 minutes of being sent. Ask for another.") is for a token that is unknown, used, replaced or
  past its time, and for a link whose account can no longer be reset: disabled, now signing in through a provider, a
  system account or of another tenant.
- **`POST /v1/password-reset/complete`** first refuses a request from an address the throttle blocks, with
  `429 too-many-attempts`, before it touches the link, so nothing changes and the link still works once the block
  lifts. Then it locks the link's row, checks it again, stores the new password and marks the link used, in one
  transaction. A `422` refusal rolls back, so the link works for a better password. Then it closes
  the account's sessions and device tokens, lifts the username's sign-in block and signs the browser in, which needn't
  be the browser that asked. The account's history records the change with the request's address and device.

## Calling the API from Another Origin

A page served from Healdan's own address needs nothing. A page served from somewhere else, such as an add-in's
development server, needs its origin in **Other Sites Allowed to Call the API** on
[Passwords and Sessions](../../admin/settings/passwords-and-sessions/), the `api.cors.origins` setting. It's empty to
begin with.

- **Exact origins only:** scheme, host and an optional port, such as `https://localhost:3000`, one a line on the page
  (the setting holds them separated by commas). No path, and no `*`.
- **For a listed origin,** the API answers preflight requests and adds the CORS headers. It allows `GET`, `POST`,
  `PATCH` and `DELETE`, the `Authorization` and `Content-Type` request headers, and lets the page read `Location`
  and `Content-Disposition`. Preflights are cached for 10 minutes. No credentials are allowed: tokens aren't
  cookies, and the web session works only from Healdan's own origin.
- **An unlisted origin's preflight** gets `403 forbidden`.

## Office Add-Ins Need HTTPS

Office loads an add-in's pages over HTTPS, and a page loaded over HTTPS can't call an address that's plain HTTP.
So an Office add-in needs Healdan behind a [reverse proxy](../../install/reverse-proxy/) that serves HTTPS, with a
certificate the computer running Office trusts.

## The Office Add-In's Files

`/api/addin/` isn't part of the JSON API. It serves the Microsoft Office add-in's manifest, pages and icons, which
Office loads with no sign-in, so nothing there takes a token or follows the API's conventions: no `/v1`, and
`openapi.yaml` doesn't describe it. A missing file, or an address Office can't use, is still answered with a problem
as everywhere under `/api`. [Office Integration](../../install/office-integration/#microsoft-office) says what
the server needs for it.

## Sign-In Pages

`/api/signin/` isn't part of the JSON API either. It runs a sign-in through a provider, such as Microsoft Entra ID,
for the web page and for the Healdan Helper. Its addresses are pages a browser is sent through, so they take no token,
answer with redirects and HTML rather than JSON, and `openapi.yaml` doesn't describe them.

- **`/api/signin/<id>`** starts a sign-in through the provider with that id, and sends the browser to the provider.
  A random value in an `hd_signin` cookie ties the sign-in to that browser, and it has 10 minutes to come back.
  With `?client=helper` and the helper's parameters, it starts the helper's sign-in (see
  [Signing In Through a Provider](#signing-in-through-a-provider)).
- **`/api/signin/<id>/callback`** is where the provider sends the browser back, and the redirect address an
  administrator registers at the provider: your install's public address followed by `/api/signin/<id>/callback`.
  Each sign-in comes back once, to the browser that started it and to its own provider's address, or it's refused.
  The web page's sign-in ends signed in, with the same session cookie as the password form, on the page asked for
  or the web page. A refusal goes back to the sign-in page as `/signin/?signin=<code>`. The helper's sign-in opens
  no session in the browser: it ends at the helper's loopback address with a one-time code, or a refusal's code. A
  sign-in that's unknown, used or expired has no helper's address, so it goes to the sign-in page.
- **`/api/signin/done`** is the page that says "Signed in to Healdan. You can close this tab." With
  `?error=<code>`, it says what went wrong instead. No message names the provider, and a `provider` parameter is
  ignored.

| Code | When |
|---|---|
| `no-group` | The person's groups at the provider map to no Healdan group |
| `email-taken` | The email matches more than one account, or one that can't be linked |
| `username-taken` | A new account's username is taken, or isn't one Healdan can use |
| `account` | LogicalDOC's sign-in refused the account: disabled, expired or outside its working hours, say |
| `provider` | The provider couldn't be reached, refused, or what it sent failed a check |
| `expired` | The sign-in took more than 10 minutes, was already used, or came back to another browser or provider; or a client's start whose challenge another sign-in already has |

The addresses are built from the server's public address, as the Office add-in's are: `LOGICALDOC_PUBLIC_URL`
when it's set, otherwise the address the request came to. It must be `https://`, or plain `http://` on the machine
itself. Without one, the pages answer `409` with a page that says to set `LOGICALDOC_PUBLIC_URL`. A start that
comes to another host name than `LOGICALDOC_PUBLIC_URL`'s, such as the server's own name on the office network, is
sent to the same path and query at the public address first, with nothing kept and no cookie set: the cookie
belongs to the name the browser asked for, and the provider sends the browser back to the public address. Only
the host name is compared, as a cookie ignores the scheme and port.

## The Admin App's Routes

The routes under `/api/v1/admin` are the [Admin app's](../the-web-app/#the-admin-app), and aren't for other clients.
`openapi.yaml` doesn't list them: they're described in a file of their own, `openapi-admin.yaml`, beside it in
`healdan-api`'s source, which the server doesn't serve. Healdan's tests check every answer under `/api/v1/admin`
against it, as they check the others against `openapi.yaml`.

- **Only the browser's web session signs in there.** A device token is `403 web-session-only`, so a stolen token
  can't administer anything, and so is a session a client handed over, which may do only what its token may. No
  session is `401 unauthenticated`.
- **Only members of the `admin` group get in.** Anyone else is `403 admins-only`, asked again at every request, so
  someone taken out of `admin` is refused at their next one.

### How a Change Is Answered

A change is checked in one order, and a refusal changes nothing:

1. `400 bad-request` for a body that isn't the JSON the route takes, holds a member it doesn't take (but for those it
   answers `not-editable`), or holds NUL or a lone surrogate.
2. `404 not-found` for what the path names, when it doesn't exist or isn't what the route acts on. Two query
   parameters are read the same way: `clientId` of `GET /v1/admin/matters/next-number`, and `backendId` of
   `GET /v1/admin/stores/{id}/backend`. A list's filter that names nothing keeps nothing.
3. `422 validation` for a member that's missing or blank (`required`), one that can't change (`not-editable`), and
   what a route names, such as an access row's, each in `fields`.
4. `409 refused` for what Healdan's rules refuse, with the rule's sentence in `detail`, which the Admin app shows as
   it is. An id in a body that names nothing, such as a client or an owner deleted meanwhile, is refused this way
   too, and so are a matter's or a workspace folder's move or delete while a document inside is checked out, and its
   delete while one is immutable, with the sentence the public routes' `checked-out` and `immutable` give, but no
   `holds`.

Beside `401` and the two `403`s above, these are the only problems the admin routes answer, but for the Storage
routes' two (see [Storage](#storage)): `503 storage-unavailable`, on a server without Healdan's storage module, after a
body that isn't the JSON expected and before anything else, and `409 secret-key-missing`, which a sign-in provider's
save answers too; the Sign-In routes' `409 provider-linked` and `409 not-linked` (see [Sign-In](#sign-in)); the
Settings routes' `409 email-not-set-up` and `500 settings-not-saved` (see [Settings](#settings)); Sign Out's
`409 own-session` (see [Monitoring](#monitoring)); and Try Again's `503 storage-unreachable` (see
[Search Index](#search-index)). A create that loses a
race for its number, of two creates of one client number, or of one number in one client's matters, at the same
moment, is answered as a number already used, `409 refused` with the same sentence: the database's unique index
refuses the second, and the server asks the number's check again once the first has committed.

Each change is recorded in the administration record, with who made it, from where and the fields it changed, before
and after (see [How Healdan Extends LogicalDOC](../how-healdan-extends-logicaldoc/#healdans-code)). A change that's
one transaction is recorded inside it, and one that isn't, such as a delete, straight after it succeeds. A change
that changes nothing isn't recorded.

### The Dashboard and the Find

- **`GET /v1/admin/dashboard`** is the Dashboard's Needs Attention and Server Health: `attention`, what an
  administrator should act on, each with its `code`, a `count`, a `detail` line and a `link`; `unchecked`, the codes
  whose source couldn't be read this time; and `health`, the ten tiles, each `ok`, `attention` or `off`, with a
  `detail` line, `used` and `total` bytes for the disk and the memory (`used` alone, the size, for the database),
  its `link`, and `problem` in place of the detail when its source couldn't be read; and `readAt`, when the oldest
  answer it gives was read. Each link is the Admin app's screen that fixes it, and null where there's none, as for the
  disk while storage backends are off. The server keeps each source's answer for a minute
  (the database's for five), so asking again within that costs almost nothing, and a source with no recent answer
  makes the request wait for it, 5 seconds at most, after which its codes are `unchecked` and its tiles say it's
  still being worked out. A read of a source still running after its minute isn't waited for: its tiles say it
  couldn't be read (see
  [How Healdan Extends LogicalDOC](../how-healdan-extends-logicaldoc/#healdans-code)).
- **`GET /v1/admin/dashboard/usage`** is the Dashboard's Usage, from one summary the server keeps in memory and works
  out on a thread of its own, at the start and then 15 minutes after the last one ended, never for a request (see
  [How Healdan Extends LogicalDOC](../how-healdan-extends-logicaldoc/#healdans-code)). It has the documents, their
  storage, the matters, the clients and the people, each as a total with how much of it came in the last 7 and 30
  days, how many people are signed in now, the documents filed on each of the last 30 days, each Store but Default
  and Templates with its documents, bytes and backend, and up to five matters most documents were filed in in the last
  7 days. Its days start at midnight in `zone`, the browser's IANA time zone, as the User app's do (the server's
  without it; one it doesn't know is `400 bad-request`). The server keeps a summary for its own zone and the four
  asked for most recently, and a zone asked for the first time gets the empty one while its own is worked out.
  `computedAt` says when it was worked out, and is null, with the totals, until the first summary after a
  start. `failedAt` says when the last try failed, until a try works again: beside the last summary that worked, or,
  with `computedAt` null, when no try has worked since the start. The error itself is only in the server's log.
- **`GET /v1/admin/find?q=`** is the top bar's find: at most five each of clients (by name or number), live matters
  (by name, by a number such as `1001.1`, or all of a client's for a bare client number) and people (by username or
  name, disabled ones too, never a system account). `%` and `_` in `q` are taken as they are, and a blank `q` is
  `422 validation`.

### Clients and Matters

The two lists are pages (`offset` and `limit`, as in [Lists and Paging](#lists-and-paging)) with `figuresAt` beside
`items`. Their `documents`, `bytes` and `lastActivity` come from the Dashboard's usage summary, and `figuresAt` says
when it was worked out: until the first summary after a start, they and `figuresAt` are null, and a matter made since
the last summary has `documents` and `bytes` 0 and `lastActivity` null until the next. `q` is read trimmed, in any
case, with `%` and `_` taken as they are. `sort` takes the names below exactly, and `order` is `asc` (the default) or
`desc`; anything else is `400 bad-request`. Ties go by number, ascending whichever the order, and a row with nothing to
sort by comes last either way. A matter's `number` is text with its client's, such as `"1001.1"`; in a request, and in
`next-number`'s answer, it's the matter's own integer.

- **`GET /v1/admin/clients`**: each client with `matters`, its live matters, and its matters' figures. `q` keeps the
  clients whose number starts with it or whose name contains it. `sort` is `number` (the default), `name`, `matters`,
  `documents` or `lastActivity`.
- **`GET /v1/admin/clients/next-number`**: the highest client number plus 1, or 1. It reserves nothing.
- **`GET /v1/admin/clients/{id}`**: one client, as the list gives it.
- **`POST /v1/admin/clients`** with `{ "number", "name" }` answers `201`, with the client and its `Location`. A
  number below 1 or used already, and a name over 255 characters, are `409 refused`.
- **`PATCH /v1/admin/clients/{id}`** with `{ "name" }` renames it, and no matter's folder with it. A `number`, even
  the one it has, is `422` `not-editable`. Nothing deletes a client: `DELETE` is `405`.
- **`GET /v1/admin/matters`**: the live matters, not deleted or in the Trash, each with its client, Store, `owner`
  (null once that account is deleted), `template` (null when it was made from none, or that template isn't live
  now), figures and `folderId`, the matter's own folder. `q` keeps the matters whose number, as `1001.1`, starts with
  it, or whose name or client's name contains it; `clientId`, `storeId` and `ownerId` keep a client's, a Store's or
  an owner's, and `storeId` can be repeated for any of several Stores; all of them apply together. `sort` is `number` (the default, by client number, then matter number),
  `name`, `client`, `store`, `owner`, `template`, `documents`, `bytes` or `lastActivity`.
- **`GET /v1/admin/matters/next-number?clientId=`**: the client's highest matter number plus 1, or the install's when
  numbers are system-wide, deleted matters included, as a number is never used again; 1 with none. It reserves
  nothing.
- **`POST /v1/admin/matters/check`** with the form as it stands, a `MatterDraft` whose members may each be null or
  left out, answers `problems`: what creating it would refuse, found with the create's own rules and sentences, each
  looked for once the members it needs are given (`MatterProblemCode` says which), in the order the codes are
  listed. Each has a `code`, a `message` to show, and, for `store-unreadable`, a group (or the owner) that can't read
  the Store, with `storeId`, `groupId`, `groupName` and `fixAction` `grant-store-read`: the Store's access with that
  group added. It never answers `422`, and writes and records nothing.
- **`GET /v1/admin/matters/{id}`**: the matter, with its description, its figures and their `figuresAt`, and
  `indexFailed` and `previewsGivenUp`, its documents that couldn't be indexed and whose previews were given up on,
  counted at the request. A matter in the Trash is `404`.
- **`POST /v1/admin/matters`** with `clientId`, `number`, `name`, `description` (optional), `storeId`, `ownerId` and
  `templateId` makes the matter and its workspace from the template, all or nothing, and answers `201` with it and
  its `Location`. `409 refused` covers what the check reports, and the permission rules: a folder of the template
  that grants more than its parent, and a group that could read the matter but can't read its Store.
- **`PATCH /v1/admin/matters/{id}`** changes `name`, `description` and `ownerId`: a member left out stays as it is,
  and a `description` of null or blank takes it away. A new name renames the matter's folder. A new owner's own group
  gets Full Access to the matter's folder, and the old owner's row goes from it and from the folders below that
  narrow with it. `clientId`, `number`, `storeId` and `templateId` are `422` `not-editable`, even as null.
- **`POST /v1/admin/matters/{id}/move`** with `{ "storeId" }` moves the matter's folder into another live Store and
  answers the matter there; its files follow to the Store's storage backend in the background. A move into the Store
  it's in changes nothing. A folder in the Store with the matter's folder's name, compared without regard to case, is
  `409 refused`, as the folder is never renamed to fit, and so is a group that could read the matter but can't read
  the new Store.
- **`DELETE /v1/admin/matters/{id}`** moves the matter's folder to the caller's Trash, as the public folder delete
  does, and answers `{ "trashItemId", "folders", "documents" }`, the Trash item and what went with it. The matter's
  row stays, so its number stays taken. `POST /v1/trash/{id}/restore` brings it back as it was.

### A Workspace's Folders

A workspace is a matter's own folder and everything in it, or a workspace template's top folder, directly in the
Templates Store, and everything in it. These routes take only those folders and search folders: any other id, such as
a Store's, the Templates Store's, an alias, a folder in the Trash or one that doesn't exist, is `404 not-found`. A
workspace's top folder is renamed, moved and deleted with its matter or template, through their routes, so the
folder routes refuse to rename, move or delete it (`409 refused`). A name has the whitespace at either end taken off,
and is checked as `renameFolder` in `openapi.yaml` checks it (`FolderName`: `422` `required`, `too-long` or
`invalid`), and a name another folder or search folder in the same folder has, compared without regard to case, is
`409 refused`; changing only the case of a folder's own name works. Each change is recorded, naming the folder by its
path from the workspace's top folder, as `1001.1 – Charter Dispute/Documents`.

- **`GET /v1/admin/workspaces/{folderId}/tree`**, with a matter's own folder (its `folderId`) or a template's id: the
  workspace's top folder as a `WorkspaceNode`, `{ "id", "name", "kind", "ownPermissions", "children" }`, with every
  live folder and search folder in it, at every level, hidden ones too, each folder's folders first and then its
  search folders, each by name, ignoring case. `kind` is `folder` or `search-folder`, which has no children, and
  `ownPermissions` is true for a folder with permissions of its own. A folder alias is left out, as New Matter's copy
  leaves it out. A folder inside a workspace, rather than its top, is `404`.
- **`POST /v1/admin/folders/{id}/children`** with `{ "name" }` makes a folder in that one, at any level, its top
  included, and answers `201` with it as a node with no children, and no `Location`. It follows its parent's
  permissions and takes what its parent passes down and, in a matter, the matter's client and matter. A search folder
  holds no folders: `409 refused`. Recorded as `folder.created`.
- **`PATCH /v1/admin/folders/{id}`** with `{ "name" }` renames a folder or a search folder, the only route that renames
  a search folder, and answers `204`. Recorded as `folder.renamed`.
- **`POST /v1/admin/folders/{id}/move`** with `{ "folderId" }` moves a folder or search folder, with everything in it,
  into another folder of the same workspace, its top included, and answers `204`; inside a matter, a folder that would
  then grant more than its new parent is narrowed to fit, as on every route. A move into the folder it's in changes
  nothing. A missing `folderId` is `422` `required`; one that isn't a live folder of a workspace is `409 refused`, as
  any id in a body that names nothing is, and so are a move into another workspace (a matter's folder moves to another
  matter through the public `POST /v1/folders/{id}/move`, and a template's stays in its template), into a search
  folder, the folder itself or a folder inside it, and one while a document in it is checked out, by anyone. Recorded
  as `folder.moved`.
- **`DELETE /v1/admin/folders/{id}`** moves a folder or search folder, and everything live in it, to the caller's
  Trash, as the public folder delete does, and answers the Trash item, `DeletedFolder`,
  `{ "trashItemId", "folders", "documents" }`, as a matter's delete does. `POST /v1/trash/{id}/restore` brings a
  matter's folder back where it was, and answers a template's, or a folder of one, `409 place-gone`, as it restores
  into a Store only; nothing in Healdan puts those back (see
  [The Trash and Removed Items](../../admin/the-trash-and-removed-items/#restoring)). A document in it
  checked out, by anyone, or an immutable one, is `409 refused`, with the sentence the public routes' `checked-out`
  and `immutable` give. Recorded as `folder.deleted`, straight after.
- **`GET /v1/admin/folders/{id}/access`** is who can use the folder: `ownPermissions`, true when it has its own, or
  `followsFolderId`, the folder whose permissions it follows, which may be above its parent, or its Store; `rows`,
  groups first and then people, each by name; and `canApplyToSubfolders`. A row has its `groupId` (a person's own group
  for a person, with `person` true and their `userId`), its `name` (a person's first and last name, or their username
  when both are blank; `Group` and its id for a group whose record is gone), its `permissions` and `level`, and `owner`,
  true for the matter owner's row. A group or person the folder grants nothing isn't listed, so every row can go back to
  `PUT` as it is. A `level` is `read-only` (Read, Preview, Download, Print and Email), `read-write` (those, and Write,
  Add, Rename, Move and Delete), `full-access` (all 25), `can-see` (Read alone) or `custom` for any other set: the match
  is exact. Permissions are LogicalDOC's names in lower case, such as `read`, `readingreq` and `customid`.
- **`PUT /v1/admin/folders/{id}/access`** takes either `rows`, each `{ "groupId" }` or `{ "userId" }` with its
  `permissions`, which become the folder's own and replace every row it had (an empty list leaves it to administrators),
  or `{ "followParent": true }`, which gives them up for its parent's, as LogicalDOC's `updateSecurityRef` does: the
  folders that followed it then follow what it follows. A permission that isn't one of the names, or is named twice in a
  row, is `400`. A row with neither id or both, or naming someone an earlier row named, a person by `userId` and by
  their own group's `groupId` included, is `422`, and so are missing or empty `permissions`. `409 refused` covers a
  group or person that no longer exists (but a deleted group the folder already grants something may stay, so a save
  needn't take away what's there); `guest`, or a read-only person's own group, given anything beyond Read Only's five
  permissions that the folder doesn't grant it already (so a row sent back as it is, such as a read-only owner's that
  a folder took over from the one it followed, passes), but for the owner's row on a matter's own folder; on a
  matter's own folder, its owner's row left out or
  given less than Full Access, or the folder following its Store; and, inside a matter, a folder granting more than its
  parent, or, on the matter's own folder, a group that could read the matter but can't read its Store. In a template
  those two rules aren't checked as it's edited. The owner's row on a matter's own folder is sent with Full Access
  whoever owns the matter, and a read-only owner's is then kept as what a read-only person's row can hold: `read`,
  `download`, `preview`, `print`, `email`, `subscription` and `store`, which `GET` answers as `custom`, with `owner`
  true. Below that folder the owner's row may go, and is capped as anyone's. Inside a matter, the folders below that
  would grant more then narrow with it, as on every route.
- **`POST /v1/admin/folders/{id}/apply-access`** is LogicalDOC's `applySecurityToTree`, and answers `204`. Every folder
  and search folder below this one, at every level, those in the Trash too, loses its own rows and follows what this
  folder follows: nothing is skipped, moved or deleted, so a restricted folder below stays where it is but is opened
  up, granting exactly what this folder grants. The folder itself doesn't change. A folder with no live folder below
  it is `409 refused`.
- **`GET /v1/admin/folders/{id}/properties`** is the values a folder sets for what's filed below it: `folderId` and
  `properties`, each property of the Healdan profile that passes down from folders, in the profile's order, but Client
  and Matter, which come from the matter. Each has its `name`, `label`, `type`, `value`, `source` (`local`, set here
  and passed down; `inherited`, from `inheritedFrom`; `default`, the install's default Class; or null for none) and
  `options`, a Subclass option with its `class`, and `classes`, as a document's properties have: one that doesn't apply
  to the folder's Class is answered empty, though the folder may keep a value, which still passes down. A search folder
  sets none: `409 refused`.
- **`PUT /v1/admin/folders/{id}/properties`** with `{ "values" }`, by name: a value that differs from what
  the folder would inherit becomes its own and passes down to what below sets none; one equal to it, null or empty text
  goes back to inheriting, and so does a Class or Subclass left out. Any other property left out stays as the folder
  keeps it, as it may apply only since the client read the folder. In a matter what's below takes it at once; in a template, matters made
  afterwards do. It answers the folder's values. A missing or null `values` is `422` `required`, after the `404` for
  the folder, and every wrong value is `422`, by its name, before anything is saved, with the codes `setProperties` in
  `openapi.yaml` uses (`read-only` for Client and Matter, `not-for-class` for a value of a property that doesn't apply
  to the Class the folder will have). Recorded as `folder.properties-changed`, with each value of
  its own that changed, null for one it inherits.
- **`POST /v1/admin/folders/{id}/search-folders`** with `{ "name", "rule" }` makes a search folder there, through
  `SearchFolderService.create`, and answers `201` with it and its `Location`; its name is checked as a folder's,
  before the service runs, so it's stored as sent. A `rule` is `{ "days", "onlyMine", "kind", "docClass",
  "docSubclass", "conditions" }`: the window from 1 day, or null for none; only the changes of whoever opens it or
  anyone's, `all`, `documents` or `emails`, and a Class and a Subclass, each null for any, whose choices are the
  `docclass` and `docsubclass` options of any folder's properties in the workspace; and its conditions, which
  [A Rule's Conditions](#a-rules-conditions) describes. `days` and `conditions` may be left out, for no window and no
  conditions. A missing `rule` or other member is `422` `required`; `days` below 1, `onlyMine` with no `days` and a
  `docSubclass` without a `docClass` are `409 refused`. A search folder made directly in the Templates Store is
  `404`, as it's no workspace's. Recorded as `search-folder.created`, with its name, the folder it's in and its rule.
- **`GET /v1/admin/search-folders/{id}`** is a search folder, `{ "id", "name", "rule" }`, and
  **`PATCH /v1/admin/search-folders/{id}`** with `{ "rule" }` replaces its whole rule, through
  `SearchFolderService.update` with the name it has, and answers it: a rule sent without `days` or `conditions` has none
  afterwards. A `name` in the body is `400`, as any member the route doesn't take is: it's
  renamed only as a folder is. Recorded as `search-folder.rule-changed`, with the rule's values that changed. A
  template's search folder changes only the matters made from it afterwards.

#### A Rule's Conditions

A rule holds up to 10 conditions, each on one property, a custom one or one of Healdan's own, and a document has to meet them all. This rule lists
the open and late invoices of at least 500 that Ann approved and that have no paid date, whenever they changed:

```json
"rule": {
  "days": null, "onlyMine": false, "kind": "all", "docClass": "Invoices", "docSubclass": null,
  "conditions": [
    { "property": "p.status", "values": ["Open", "Late"] },
    { "property": "p.amountdue", "min": "500" },
    { "property": "p.paiddate", "none": true },
    { "property": "p.approver", "values": ["alee"] }
  ]
}
```

- **`property`** is `p.` and the property's internal name. A rule may name Healdan's own `author`, `typist`, `comments`
  and `legacydocnum`; an email's `emailfrom`, `emailto`, `emailcc`, `emailsubject`, `emailsent` and `emailreceived`,
  unless its `kind` is `documents`; and the custom properties its Class offers: those of every Class and its own, or,
  with no Class, those of every Class alone.
- **`GET /v1/admin/search-folders/properties`** lists them all, `{ "properties" }`, whatever the Class and the kind, in
  the order above: each with `id`, `label`, `type` and `list`, as [a folder's `propertyColumns`](#listing-a-folder) has
  them, `classes` when it's limited to some, `builtIn` and `emailsOnly`. A client offers those whose `classes` are
  missing or hold the rule's Class, and those with `emailsOnly` unless the kind is `documents`.
  `GET /v1/properties/columns` answers custom properties alone, as no list has a column or a filter for the others.
- **Only an email meets a condition on an email's property,** `"none": true` included: a document whose file is an
  `.eml` or `.msg`. The days of `emailsent` and `emailreceived` are counted in the server's time zone; a custom Date's
  are the days it holds.
- **What it takes follows the property's kind.** A List takes `values`, its options; a Person `values`, usernames; and a
  Yes or No `values`, `yes` and `no`: any of them meets it, and `"none": true` beside them, or alone, lets a document with
  no value meet it too. A Text takes `text`, 1 to 200 characters its value contains, ignoring case; a Number `min`,
  `max` or both; and a Date `from`, `to` or both; or, instead, `"none": true`. Both ends of a range are included.
- **Numbers are text**, a plain decimal such as `"1250.5"`, with no exponent and 30 characters at most, as typed. An
  answer leaves out the zero before the point, as in `".5"`, only where the number would be longer than that with it. A
  day is `YYYY-MM-DD`, of the years 0001 to 9999.
- **An answer always has `conditions`**, and each has the property's `label`, `type` and `list` too, as a
  `propertyColumns` entry has, so a client can draw it without another request. A Person's has `people`,
  `{ "username", "displayName" }` for each of its `values`, the name being the username for someone removed since. What
  a condition doesn't hold is left out:

  ```json
  {
    "property": "p.approver", "label": "Approver", "type": "user", "list": false,
    "values": ["alee"], "people": [{ "username": "alee", "displayName": "Ann Lee" }]
  }
  ```

  Take `label`, `type`, `list` and `people` off before sending it back: a request with one is `400`, as with any member
  a route doesn't take.
- **Refusals** are `422 validation`, in the `fields` of both routes, `rule.conditions[i]` or
  `rule.conditions[i].<member>`, with `i` from 0, and every condition that's wrong is named at once. What isn't a
  column id, a number or a day is refused first (`property` `required` or `invalid`; `min`, `max`, `from` and `to`
  `invalid`), and the rest once those are right:

  | Field | `code` | When |
  |---|---|---|
  | `rule.conditions[i].property` | `not-an-option` | The rule's Class doesn't offer it, it's an email's and the `kind` is `documents`, a rule can't name it, or it no longer exists |
  | `rule.conditions[i].property` | `invalid` | An earlier condition is on it |
  | `rule.conditions[i]` | `required` | It asks for nothing |
  | `rule.conditions[i].<member>` | `invalid` | The property's kind doesn't take the member |
  | `rule.conditions[i].none` | `invalid` | It's beside a text or a range |
  | `rule.conditions[i].values` | `not-an-option` | An option the List doesn't have, or a username nobody has; someone removed since may stay in the condition that already named them |
  | `rule.conditions[i].values` | `required` | One of a List's or a Person's is blank |
  | `rule.conditions[i].values` | `invalid` | A Yes or No's isn't `yes` or `no` |
  | `rule.conditions[i].text` | `too-long` | Over 200 characters |
  | `rule.conditions[i].max`, `.to` | `invalid` | The range ends before it starts |
  | `rule.conditions[10]` | `invalid` | There are more than 10; named alone |

### Workspace Templates

A template is a live folder directly in the Templates Store that a matter can be made from, not a search folder or an
alias. Its `id` is its folder's: New Matter's `templateId`, and the `folderId` of its tree. Its folders are changed
through the routes above, and its name is checked as a folder's is (`FolderName`, `422`).

- **`GET /v1/admin/templates`**: every template, `{ "id", "name", "folders", "matters" }`, by name, ignoring case, as a
  plain array, a short list: `folders` counts its live folders and search folders at every level, its own and any
  folder alias left out, and `matters` the live matters made from it. Empty on a fresh install.
- **`GET /v1/admin/templates/{id}`**: one template, as the list gives it. Anything else is `404`.
- **`POST /v1/admin/templates`** with `{ "name", "copyOf" }` makes a template and answers `201` with it and its
  `Location`. Without `copyOf` it's empty, following the Templates Store's permissions as a folder made there does;
  with it, it's a copy of that template made as New Matter copies one, in one transaction: its folders and search
  folders, but folder aliases, each folder's permissions and values, and each search folder's rule, its top folder
  following what the other's follows or with its own as the other's has. A name another template has, compared
  without regard to case, and a `copyOf` that isn't a template are `409 refused`. Recorded as `template.created`, with
  its name and the template it copies.
- **`PATCH /v1/admin/templates/{id}`** with `{ "name" }` renames it, and answers it. A name another template has is
  `409 refused`; changing only the case of its own works. Recorded as `template.renamed`.
- **`DELETE /v1/admin/templates/{id}`** moves the template, with its folders and search folders, to the caller's Trash
  and answers `DeletedFolder`, as a folder's delete does. The User app's Trash lists it, but answers its restore
  `409 place-gone`: the two routes below list and restore it. Matters made from it are unchanged, with `template` null
  from then on, and New Matter no longer offers it. Recorded as `template.deleted`, straight after.
- **`GET /v1/admin/templates/deleted`** is the templates in the Trash, everyone's, deleted or removed from it and not
  destroyed yet, the most recently deleted first, as a plain array (`DeletedTemplate`): `trashItemId`, the Trash item
  the restore takes; `id`, the template's; `name`; `state`, `deleted` or `removed`; `folders`, as many as it held when
  it was deleted; `deletedAt`; `deletedBy` (`{ "id", "username", "name" }`, or null where the server's data doesn't
  say or the account has gone); and `removedAt` and `destroyAfter`, the night the nightly job destroys it, both null
  unless it's `removed`. One removed for longer than Removed Items Kept is listed, and restored, until the nightly job
  destroys it, as a removed Store is.
- **`POST /v1/admin/templates/deleted/{trashItemId}/restore`** takes no body, puts the template back in the Templates
  Store with what its delete took, and answers the template as `GET /v1/admin/templates/{id}` does. A Trash item the
  list doesn't give now (not a template's, already restored or destroyed, or unknown) is `404`; a name a folder in the
  Templates Store has now, in any case, is `409 refused` ("Another template is called Litigation."), as Healdan's
  rules are. Recorded as `template.restored`, inside the restore.
- **`GET /v1/admin/templates/{id}/problems`** is what New Matter would refuse in a matter made from the template, as
  warnings, as nothing checks a template's permissions as it's edited: each a `code`, a `message` to show,
  `folderId`, `storeId`, `groupId` and `groupName`, as `MatterProblem` has them. `wider-than-parent` comes once for each
  folder or search folder that grants a group more than the folder it's in, in the tree's order: one with permissions
  of its own, or one that still follows a folder above the folder it's in, as a folder made while the folder it's in
  followed that folder goes on doing (LogicalDOC's way). `store-unreadable` comes for each Store, once for each group
  that could read a matter made from the template but can't read that Store, by Store name and then group name; the
  owner, not known yet, is left aside. Empty for a clean template.

### Stores

A Store is a workspace directly under the root that holds matters: LogicalDOC's Default workspace and the Templates
Store aren't Stores, and nor is the root. The Stores routes are the `STORES` area's; a Store's backend and files are
the Storage area's, under the same address (see [Storage](#storage)). A Store's create, rename and restore hold the
root's lock while they check and give its name, so of two at the same moment giving one name, the second is refused
as a name taken, `409 refused` with the same sentence.

- **`GET /v1/admin/stores`**: every live Store, by name, ignoring case, as a plain array: a short list, for the Store
  menus of New Matter, Move to Another Store and the Matters list, and for the Stores list. Each is a `StoreInfo`:
  `id`, `name`, `matters` (its live matters, counted at the request), `documents` and `bytes` (its matters', from the
  Dashboard's usage summary, null with `figuresAt` until the first after a start, and 0 for a Store made or restored
  since the last), `figuresAt`, `readers` (each group and person whose row has Read, with `groupId`, `name` and
  `person`), `backend` (the `StoreBackend` it keeps its files on: `id`, `name`, `kind` and `encrypted`) and `pending`
  (`waiting`, `waitingBytes` and `stuck`, its files not on that backend yet and those the mover gave up on). `backend`
  and `pending` are null while storage backends are off, on a server without the storage module, and when the storage
  backends can't be read, which the server logs as a warning: the route answers all the same, so New Matter's Store
  menu still works.
- **`POST /v1/admin/stores`** with `{ "name", "groupIds", "backendId" }` makes the Store, and gives each group in
  `groupIds`, a person's own group among them, Read, the Store's one level, **Can See**, all in one transaction, so a
  matter can be made in it at once. It answers `201` with `{ "id", "name", "backendId" }` and no `Location`. An empty `groupIds`
  leaves the Store to administrators. The Store keeps its files on the backend `backendId` names, Original when it's
  null or left out: the backend is checked before anything is made, the Store made, then given the backend as
  `PUT /v1/admin/stores/{id}/backend` gives one. Should the backend stop being offered in between, the Store stays on
  Original, the answer is still `201`, with Original's id, 1, as its `backendId`, and the server logs it. A `groupIds` that names a group twice or holds a null
  is `400`; the name is checked as a folder's is (`422`), and a missing `groupIds` is `422` `required`. It's
  `409 refused` for a name another live folder directly under the root has, compared without regard to case, a group
  that no longer exists, and a `backendId` that names no backend, one not offered to Stores (an encrypted backend whose
  recovery key isn't confirmed), or any but Original while storage backends are off or there's no storage module.
- **`GET /v1/admin/stores/{id}`**: one Store, as the list gives it, for its page. Anything but a live Store, Default,
  the Templates Store, the root and a Store in the Trash among them, is `404`.
- **`PATCH /v1/admin/stores/{id}`** with `{ "name" }` renames the Store's folder, through `StoreService.rename`, and
  answers the Store; its matters keep their folders and names. Default, the Templates Store and the root are
  `409 refused`, each with a sentence that says so, whatever the name, their own included; any other folder that
  isn't a live Store is `404`. The name is checked as a folder's is (`422`); its own name changes nothing, and
  changing only its case renames it. A name another live folder directly under the root has is `409 refused`, with
  the create's sentences. Recorded as `store.renamed`.
- **`DELETE /v1/admin/stores/{id}`** moves the Store, every matter in it and everything live in them, to the caller's
  Trash as one item, as a matter's delete does, and answers the Trash item, `DeletedFolder`,
  `{ "trashItemId", "folders", "documents" }`, `folders` counting its matters' folders too. The matters' rows stay,
  so their numbers stay taken. Default, the Templates Store and the root are `409 refused`, each with its sentence,
  and so is a Store with a document inside checked out, by anyone, or immutable, with the sentence the public routes'
  `checked-out` and `immutable` give. Recorded as `store.deleted`, straight after. The Store's files stay on its
  backend while it's in the Trash, as its restore needs them, so the backend lists it in `storesInTrash` and can't be
  removed, nor its place changed, until the Store is restored, given another backend and deleted again (see
  [Storage](#storage)).
- **`GET /v1/admin/stores/deleted`**: the Stores in the Trash, most recently deleted first, a plain array of
  `DeletedStore`: the Store's folder `id`, `name`, `trashItemId`, `state` (`deleted`, or `removed` from the Trash and
  not destroyed yet), `matters` (its matters' folders still in its item in that state), `deletedAt`, `deletedBy` (a
  `PersonBrief`, null when it isn't known), and `removedAt` and `destroyAfter`, null unless `removed`, as the public
  `TrashItem`'s.
- **`POST /v1/admin/stores/{id}/restore`**, with the Store's folder `id` and no body, restores it directly under the
  root, with the matters and everything else its delete took, through the Trash's restore (`TrashRestore`), whether
  its item is `deleted` or `removed`, and answers the Store. What was deleted on its own before the Store was stays
  in the Trash. `404` only when `id` names no Store, live or in the Trash; `409 refused` for a live Store ("That Store
  isn't in the Trash."), for a name another live folder directly under the root now has, with the create's sentences,
  so that folder is renamed first, for an item the nightly destroy or another restore takes as this one runs, and for
  what Healdan's rules refuse on a restore. Recorded as `store.restored`, straight after. The public
  `POST /v1/trash/{id}/restore` refuses a Store's item (see [The Trash](#the-trash)).
- **`GET /v1/admin/stores/{id}/access`**: who can see the Store, `storeId` and its `rows`, as a folder's rows are
  given, but with `level` `can-see` for a row of Read alone and `custom` for any other, and `owner` always false. A
  group or person the Store grants nothing isn't listed. Default, Templates, the root and anything else that isn't a
  live Store are `404`.
- **`PUT /v1/admin/stores/{id}/access`** with `{ "groupIds" }`: each group listed gets Read, keeping any other
  permission its row has, and every other row goes; a Store that followed another folder's permissions gets its own,
  and an empty list leaves it to administrators. It's `409 refused` for a group that no longer exists (but a deleted
  group the Store grants something to now may stay), and for a change that would shut a group out of the Store while
  that group can read one of the Store's matters: whoever can read a matter must be able to read its Store (P2).
  That's checked before anything is written, a person's own group passing while the person could read the Store
  through any of their groups, whether or not their account is enabled (a deleted account never passes), and the
  sentence names the first group shut out and its matter, or how many of the Store's matters it can
  read and the first by name, as in "Group Partners can read the matter 1001.1 – Charter Dispute but would no longer
  read its Store." A matter that already let in a group the Store didn't refuses no other change, so the change that
  puts it right goes through. New Matter's **Let Everyone Read the Store** sends the groups whose rows have `read`, with
  the problem's group added, so the `PUT` takes away a `custom` row without `read`, which lets nobody see a Store.
  The Admin app adds groups only; a person's row already there is sent back by its `groupId`, their own group.

### Storage

The Storage area's routes hold the storage screens' rules and sentences: the backends, a Store's backend, the files the
mover gave up on, and the storage settings. Each reads and changes storage through `healdan-core`'s storage port, which
`healdan-storage` implements (see [How Healdan Extends LogicalDOC](../how-healdan-extends-logicaldoc/#healdans-code)).

- **Without the storage module,** every route here is `503 storage-unavailable`, after a body that isn't the JSON
  expected (`400`) and before anything else. The Stores routes answer all the same, with a Store's storage parts null.
- **While storage backends are off,** on a server that keeps its files in LogicalDOC's own store,
  `GET /v1/admin/backends`, `GET /v1/admin/storage/settings` and `GET /v1/admin/stores/{id}/backend` answer `on: false`,
  with no backends; a backend named in the path is `404`, as none is listed; the two lists of stuck files answer what's
  recorded; and every other route, Test before saving included, is `409 refused`, with a sentence of its own:
  "Storage backends are off: this server keeps its files in its own document folder, so
  its storage backends, its Stores' backends and its storage settings can't be changed."
- **The refusals** are `StorageAdmin`'s, each `409 refused` with its sentence in `detail`, and two of the Admin
  app's own: storage backends off (above), and a Store in the Trash that keeps its files on a backend being removed,
  or whose bucket, prefix or path would change, which names each such Store, says it's in the Trash and how to free
  the backend, as "Store Archive is in the Trash, and its files stay on this backend while it's there, so the backend
  can't be removed: restore the Store, give it another backend, then delete it again."
- **`409 secret-key-missing`** answers an add or an edit that types an S3 secret while Healdan's secret key file is
  missing and values are sealed with it: `detail` says so, and `sealed` counts the stored values sealed with the missing
  key. Nothing is written. Sent again with `newKey: true`, the change makes a new key, which leaves those values to be
  entered again, so the Admin app asks first, as the tab does.
- **Nothing secret is answered.** No answer holds an S3 secret, only `hasSecret`, whether one is stored. A `Backend`
  holds the access key ID, which Edit shows. An encrypted backend's recovery key is in two answers only: its add's, as
  `recoveryKey`, and `POST /v1/admin/backends/{id}/recovery-key/show`'s, each recorded as a showing. Neither a
  problem nor a Test's `problems` holds what a request typed as a secret, a recovery key or its last group.
- **Each change is recorded** in the Storage area, straight after it succeeds, by the port, as a storage change isn't
  one transaction with its record: `backend.added`, `backend.changed`, `backend.removed`,
  `backend.recovery-key-shown`, `-confirmed` and `-entered`, `store.backend-changed`, `storage.stuck-retried` and
  `storage.settings-changed`. An access key's and a secret's changes are recorded as changed, with no value, and a
  change that changes nothing, a retry with nothing stuck among them, isn't recorded.

The routes:

- **`GET /v1/admin/backends`**: `on`, `backends`, every backend as its page shows it (`Backend`), Original first, then
  the others in the order they were added, and `otherFiles`, the `waiting`, `waitingBytes` and `stuck` of the files
  with no Store, such as a document's saved before it had a folder. A `Backend` has its `id`, `name`, `kind` (`local` or
  `s3`), `original`, its settings (`path`; `endpoint`, the scheme, host and port alone, null for a folder or an
  endpoint that can't be read; `region`, `bucket`, `prefix`, `pathStyle` and `accessKey`), `hasSecret`, `encrypted`,
  `keyConfirmed`, `offered` (whether a Store can be given it), `inUse`, `files`, `bytes`, `status` (`ok`,
  `unreachable`, `failing` or `unchecked`), `error` and `since`, `keyLastShown` and `keyLastShownBy`, `stores`, the
  names of the live Stores on it, and `storesInTrash`, the names of the Stores in the Trash on it, deleted or removed,
  whose files stay there for their restore: for Original, every such Store with no other backend, the Templates Store
  left out of both.
- **`POST /v1/admin/backends`** adds a local folder or an S3 bucket, as the tab's Add does, and answers `201` with an
  `AddedBackend`, `{ "backend", "recoveryKey" }`, and its `Location`. Test runs on the settings first, and must pass;
  `recoveryKey` is null for a backend that isn't encrypted. `422` for what the kind needs, missing or blank
  (`required`), a `kind` other than `local` and `s3`, and a member of the other kind sent with a value (`invalid`).
- **`POST /v1/admin/backends/test`** tests the settings as typed, saving nothing, with `id` for the backend being
  edited, whose stored secret a missing one uses. It answers `{ "problems" }`, empty when it passed: a test that fails
  isn't a refusal, and it never answers `422`.
- **`GET`, `PATCH` and `DELETE /v1/admin/backends/{id}`** read, edit and remove a backend. `PATCH` is partial, a member
  left out staying, and a `secret` null, blank or left out keeping the stored one. A null member counts as left out
  where the kind doesn't take it, and is `422` `required` where it does (`name` always), but for `pathStyle`, which
  null keeps, and `prefix`, which null empties; `newKey` null is false. `kind` and `encrypted`, any member but `name`
  for Original, and a member of the other kind are `422` `not-editable`, each only when sent with a value. A new
  bucket, prefix or path is refused once files are recorded or copies held on the backend, or while a Store keeps its
  files there, live or in the Trash, a Store in the Trash refused first, by name. `DELETE` answers `204`, and removes
  only an empty backend, never Original: one no Store keeps its files on, live or in the Trash, a Store in the Trash
  again refused first, by name, before `StorageAdmin`'s refusals but Original's.
- **`POST /v1/admin/backends/{id}/test`** tests the saved backend in full, and answers its `problems`.
- **`POST /v1/admin/backends/{id}/recovery-key/show`**, **`/confirm`** with `{ "lastGroup" }`, and **`/enter`** with
  `{ "recoveryKey" }` show, confirm and enter an encrypted backend's recovery key; `confirm` and `enter` answer the
  backend. `enter` refuses what isn't a recovery key, by its length, its last character or a character a recovery key
  can't hold, and a key that isn't the backend's, writing nothing. **`GET /v1/admin/backends/{id}/key-events`** is
  every showing and entering, newest first, each `event` `shown` or `entered`, with `at`, `userId` and `username`.
- **`GET /v1/admin/stores/{id}/backend`** is a Store's `StoreStorage`: `storeId`, `on`, its `backend` (null while
  storage backends are off), its `files` and `bytes` on any backend, and its `pending`. With `backendId`,
  `switchPreview` says how many files, and their bytes, a switch to that backend would move, and changes nothing.
  **`PUT /v1/admin/stores/{id}/backend`** with `{ "backendId" }` gives the Store that backend; its files move in the
  background. Its own backend changes nothing, and one not offered to Stores is `409 refused`.
- **`GET /v1/admin/stores/{id}/stuck-files`** and **`GET /v1/admin/storage/stuck-files`** list a Store's stuck files and
  those with no Store, the newest documents first, at most 1,000 (`pending.stuck` or `otherFiles.stuck` counts them
  all): each with `docId` (the internal id, not the doc #), `fileName` (null for a document deleted for good),
  `resource`, `attempts` and `lastError`. **`POST` to each list's `/retry`** puts them all back to waiting, and answers
  `204`.
- **`GET /v1/admin/storage/settings`** is `on`, `holdDays`, `cacheGb` and `transfers`, and `limits`, each setting's
  `min` (1) and `max` from the server. **`PUT`** takes all three, and answers them as saved: a value that isn't a whole
  number is `400`, a missing one `422` `required`, and one outside its limits `422` `out-of-range`, on its field,
  before anything is saved.

### Users and Groups

The People area's routes, for the Users and Groups screens. A *person* is an account of the caller's tenant that
isn't deleted or a system account, such as `_system`: anything else is `404 not-found` on every
`/v1/admin/users/{id}` path, and as the `{userId}` of a group's members routes. A *group* is a live ordinary group of
the caller's tenant that isn't a person's own (`_user_…`): anything else is `404` on every `/v1/admin/groups/{id}`
path. LogicalDOC's own groups have negative ids, `publisher`'s `-10000`, so a group's id in a path or in `groupId` may
carry a minus sign. A group id in a body that names no group is `409 refused`, as any id in a body that names nothing
is.

- **The checks come in the order above:** `400` for a body that isn't the JSON expected, and for `groupIds` with a
  null or a group named twice; `404`; `422 validation`, with each field's `required`, `too-long`, `invalid`, `taken`
  or `not-editable`; then `409 refused`, with the rule's sentence.
- **A change that would change nothing is answered as it is,** before any refusal of the rules, and isn't recorded:
  a Disable of a disabled account, the `admin` account's included, an Enable of an enabled one, a `PUT …/groups` of
  the groups they're in, a Clear Sign-In Block with nothing counted, a Sign Out Everywhere with nothing to close
  (`{ "sessions": 0, "devices": 0 }`), and a member's add when they're in the group and remove when they're not (`204`
  both). A person's `refusals` agree: an action that would change nothing isn't refused.
- **The guards,** each `409 refused` with its sentence: disabling the `admin` account or yourself; taking the `admin`
  account out of the `admin` group, or yourself; and any change that would leave the tenant with no enabled
  administrator, an enabled account in `admin` that isn't a system account. That's counted after the change and before
  it commits, under a lock every such change holds, so of two administrators taking each other out at the same moment,
  the second is refused. They bind Disable, `PUT …/groups` and a member's `DELETE`. Every change to people and groups
  first refuses a caller whose own account is no longer enabled, as another administrator disabled it while the
  change waited its turn ("Your own account has been disabled, so you can't change people's accounts and groups."),
  under that lock where the change holds it. New User, Edit, Enable, Reset Password and a group's `DELETE` hold the
  lock too, so the changes to one person take turns, none puts back what another has just changed, and nobody is made
  in a group as it's deleted.
- **Everyone and `guest`.** Every person but a read-only one is always in Everyone, and a read-only one always in its
  own group and `guest`, and in no other. `PUT …/groups` keeps them whether it names them or not, so the answer's
  `groups` has them. Naming any other group for a read-only account, Everyone included, a member's `PUT` of one into
  any group but `guest`, taking anyone out of Everyone and taking a read-only account out of `guest` are each
  `409 refused`.
- **The temporary password** is in two answers only, `POST /v1/admin/users`' `CreatedUser` and `reset-password`'s
  `TemporaryPassword`, and only when it wasn't emailed: never in another answer, a problem, the administration record
  or a log line. `emailed` says whether the mail server took it, within 15 seconds, and `notEmailed` why it wasn't:
  `not-asked`, `not-set-up`, `no-email` or `not-taken` (the email couldn't be sent, or the mail server didn't take it
  in time), null when it was emailed.
- **Signing out.** Disable and Reset Password revoke the person's device tokens in their transaction, and once it has
  committed close every session the person opened on the server, however it was opened, as themselves or as another
  account they may impersonate; Sign Out Everywhere does both. A session is closed by its id, never through the
  request that asks, so the caller's own stays open unless it's the person's: signing yourself out is allowed, and
  your next request is `401`.
- **Each change is recorded** in the People area, inside its transaction, or straight after it for one with steps
  after its commit: `user.created`, `user.changed`, `user.disabled`, `user.enabled`, `user.password-reset` (`password`
  as a secret, with no value, and `emailed`), `user.signed-out` (the counts), `user.block-cleared`,
  `user.groups-changed`, `user.device-revoked` (the device's name), `user.impersonator-added` and
  `user.impersonator-removed` (who, named as below), `group.created`, `group.changed`,
  `group.deleted`, `group.member-added` and `group.member-removed`, a person named as `Ann Lee (alee)`.

The routes:

- **`GET /v1/admin/users`**: a page of people (`UserRow`): `id`, `username`, `name` (their first and last name, or the
  username when both are blank), `firstName`, `lastName` and `email` (null for blank), `groups` (their ordinary
  groups as `{ "id", "name" }`, by name, Everyone among them, never a person's own), `signsInWith`
  (`{ "kind", "provider" }`: `password` with no provider, or `provider` with the provider an account is linked to, as
  `{ "id", "label" }`), `status` (`active`, `disabled` or `blocked`, disabled winning over blocked), `blockedUntil`
  (when a block ends, else null), `lastSignIn`, `devices` (how many usable device tokens), `readOnly` and `admin`.
  `lastSignIn` is null for an account that has never signed in, and otherwise when a session was last opened
  for the person, by any route: a device token's request opens one once its last has timed out, so a device in steady
  use keeps it recent. Filters, all together: `q`, read trimmed, in any case, with `%` and `_` taken as they are, on the
  username, the email, the first name, the last name and the two together; `groupId`, a group's members, by an id as
  `GET /v1/admin/groups` gives it, keeping nobody for one that names no group; and `status`. `sort` is `name` (the
  default), `username`, `groups` (their names but Everyone's, compared group by group), `signsInWith` (password accounts, then provider
  accounts by label), `status` (active, blocked, disabled), `lastSignIn`, `devices`, `firstName`, `lastName` or `email`,
  and `order` `asc` or `desc`. Text ignores case and the whitespace at either end. Ties go by username, and someone with nothing to sort by comes last
  either way. Any other value is `400`.
- **`GET /v1/admin/users/options`**, beyond the spec's list, is what New User and Edit offer: `languages`
  (`{ "code", "name" }`, those the tenant's interface offers, by name), `defaultLanguage`, `timeZones` (the IANA
  region names and `UTC`, sorted, without three-letter ids such as `PST` and `SystemV/` names), `providers` (the sign-in
  providers that are on, as `{ "id", "label" }`, in their buttons' order) and `outgoingEmail`, whether outgoing email
  counts as set up.
- **`POST /v1/admin/users`** with `{ "username", "firstName", "lastName", "email", "language", "timeZone",
  "groupIds", "emailPassword" }` makes a password account, an ordinary one, never read-only, in Everyone and the
  groups named, with a temporary password to change at its first sign-in, and answers `201` with `CreatedUser`,
  `{ "user", "temporaryPassword", "emailed" }`, and its `Location`. `username`, `firstName`, `lastName` and
  `emailPassword` are needed; text is read trimmed, a blank email is none, a language left out the default, and a time
  zone left out none. `422` is `required`; `too-long` past 255 characters; `invalid` for a username with `>` or a
  control character, a first or last name with a control character or markup, an email with no `@` but first or last
  or with whitespace or a control character, and a language or time zone the options don't offer; and `taken`
  for a username another account has, in any case, a deleted or a system account's included, and for the second of
  two creates of one username at the same moment.
- **`GET /v1/admin/users/{id}`** is a person's page, `User`: the row, with `language` (never null), `timeZone`,
  `created`, `passwordChanged` (null for a provider account), `mustChangePassword` (a temporary password, or one that
  has expired by age), `checkedOut`, `locked` (their live documents locked, not checked out), `mattersOwned` (their
  live matters) and `refusals`: `disable`, `enable`, `delete`, `resetPassword` and `leaveAdmin`, each the sentence
  that action's route would refuse with at that moment, or null (`delete`'s is its rules', before its fields).
- **`PATCH /v1/admin/users/{id}`** changes `firstName`, `lastName`, `email`, `language` and `timeZone`, and answers the
  person. A member left out stays; `email` or `timeZone` null or blank takes it away, and `language` null or blank is
  the default. A `username`, even as null, is `422 not-editable`. A first or last name null or blank is `422 required`
  over a name that isn't blank, and one that's blank now, as a provider account's can be, may stay blank. A language
  or time zone equal to the person's own is taken as it is, offered or not, and so is an email equal to theirs, but for
  whitespace at either end, even one set elsewhere that `POST` wouldn't take; a different one is checked as `POST`'s.
  A provider account's names and email may be set again at its next sign-in through the provider.
- **`POST /v1/admin/users/{id}/disable`** and **`/enable`** answer the person. Disable revokes the device tokens and
  closes the sessions; Enable gives no token back.
- **`POST /v1/admin/users/{id}/delete`** with `{ "username", "newOwnerId" }` deletes a disabled person for good and
  answers `204`. `username` is the account's, exactly, case included (`422 required`, `invalid`); `newOwnerId`, an
  enabled person of the tenant other than them, is needed only while they own live matters (`422 required`,
  `invalid`), both fields judged at once. In one transaction their live matters go to the new owner, as an edit gives a
  matter an owner; what they hold, checked out or locked, is released, as an administrator's release does;
  LogicalDOC's delete renames the account `<username>.<id>`, freeing the username, and takes away its groups, its own
  group and its API keys; and its device tokens are revoked, its password reset links voided, its provider link closed
  and the wrong passwords counted against its username cleared, and the username taken off the admin sign-in alert's
  recipients (and, once it commits, `throttle.alert.recipients`). An immutable document stays immutable. An account
  that isn't disabled, the `admin` account, your own, one whose `<username>.<id>` is over 255 characters or another
  account's username, and a matter the permission rules won't give the new owner (named by its number) are
  `409 refused`.
- **`GET /v1/admin/users/deleted?q=`** finds the tenant's deleted people whose name or username holds `q`, any case,
  20 at most, by name, as a plain array of `{ "id", "username", "name" }` with the username they had, not the one
  LogicalDOC renamed; a blank or missing `q` is `400`. **`GET /v1/admin/users/deleted/{id}`** names one, or `404`. The
  Audit Trail's **Person** filter offers them, as their rows stay theirs.
- **`POST /v1/admin/users/{id}/reset-password`** with `{ "emailPassword" }`, `422 required` without it, gives the
  person a temporary password, revokes their device tokens, closes their sessions and clears the wrong passwords
  counted against their username, and answers `TemporaryPassword`, `{ "temporaryPassword", "emailed", "notEmailed" }`. A provider
  account and your own are `409 refused`; another administrator may reset the `admin` account's.
- **`POST /v1/admin/users/{id}/sign-out`** revokes the person's device tokens and closes their sessions, and answers
  `{ "sessions", "devices" }`: the sessions it closed and the usable devices it signed out.
- **`POST /v1/admin/users/{id}/clear-block`** clears the wrong passwords counted against the person's username, never
  an address's, and answers the person.
- **`PUT /v1/admin/users/{id}/groups`** with `{ "groupIds" }` gives the person exactly those groups, beside their own
  group and Everyone or `guest`, and answers the person. A missing `groupIds` is `422 required`, and an empty one
  leaves them in no other group.
- **`GET /v1/admin/users/{id}/devices`** is the person's usable device tokens, newest first, as a plain array: `id`,
  `name`, `device` (the computer's id, or null), `provider` (null for a password sign-in), `created`, `lastUsed` and
  `expires`, never a token or its hash. **`DELETE /v1/admin/users/{id}/devices/{tokenId}`** revokes one and answers
  `204`; a token that isn't a usable one of theirs is `404`.
- **`GET /v1/admin/users/{id}/impersonators`** is who may sign in as the person, with their own password, by name, as a
  plain array: `id`, `username`, `name`, `signInAs` (the username they type, `alee>pnair`) and `cannot` (why they can't
  now, for a reason in either account, as a sentence, or null). **`PUT …/impersonators/{userId}`** lets someone, and **`DELETE`** stops them and closes
  the sessions they have open as the person; each answers `204`, also when it changes nothing. Adding the person
  themselves, or where either account is linked to a sign-in provider, is `409 refused`.
- **`GET /v1/admin/users/{id}/checkouts`**, beyond the spec's list, is the documents the person has checked out, the
  latest check-out first, as a plain array, as `GET /v1/me/checkouts` reads one's own: `docNumber`, `fileVersion` (the
  file version, as `DocumentView` names it), `title`, `matter` (`{ "id", "number", "name" }`, or null), `since`,
  `device`, `deviceId` and `app`. Documents only locked aren't listed. The Admin app releases one with the public
  `DELETE /v1/documents/{n}/checkout`, which an administrator may call on anyone's check-out; for the caller's own,
  held on a computer, it sends that computer's `deviceId` as `elsewhere`, as the route asks of a check-out's holder.
- **`POST /v1/admin/users/{id}/unlink`**, with no body, unlinks a person from their sign-in provider, as the
  provider's Linked People tab does (see [Sign-In](#sign-in)): they sign in with a password from now on. They get a
  temporary password, emailed to them when outgoing email is set up and can reach them; their device tokens are
  revoked and their sessions on this server closed; their documents and groups
  stay. It answers `UnlinkedPerson`, `{ "userId", "username", "name", "temporaryPassword" }`, the password null when it
  was emailed, and in this answer only. A person who isn't linked is `409 not-linked`. It's in the People area, but
  recorded in the Sign-In area, aimed at the provider, as `sign-in-provider.account-unlinked`.
- **`GET /v1/admin/groups?q=`**: a page of groups, without people's own, in the order `sort` (`name`, the default,
  `description` or `members`) and `order` (`asc` or `desc`) give, text ignoring case and the whitespace at either end, ties by name and a group with no
  description last either way, each with `id`, `name`, `description` (null for none), `members` (its people, disabled
  and read-only accounts included), `fixed` (true for `admin`, `guest`, `publisher` and Everyone), `admin` and `mappedBy`, the labels of the sign-in providers,
  on or off, whose group map names it. `q` is read as the Users list's, on the name; without it, every group. The
  pickers read `id`, `name` and `description`.
- **`POST /v1/admin/groups`** with `{ "name", "description" }` makes a group with no members and answers `201` with
  `GroupDetail`, the row with `folders`, and its `Location`. Both are read trimmed, and a blank description is none.
  `422` is `required`; `too-long` for a name past 200 characters, which leaves room for the `<name>.<id>` a deleted
  group keeps in LogicalDOC's 255, and a description past 255; `invalid` for a name starting `_user_`, and either with
  a control character; and `taken` for a name another live group has, in any case, or a deleted group has kept,
  exactly.
- **`GET /v1/admin/groups/{id}`** is a group, `GroupDetail`: the row, with `folders`, how many folders and search
  folders not in the Trash give it something with permissions of their own, Stores and templates' folders among them.
- **`PATCH /v1/admin/groups/{id}`** changes `name` and `description`, and answers the group. A member left out stays,
  and a description null or blank takes it away. The name is checked as New Group's, its own in another case not
  taken. A fixed group's name is `409 refused` unless it's exactly its own; its description changes.
- **`DELETE /v1/admin/groups/{id}`** takes every member out of the group and deletes it, and answers `204`. A fixed
  group, a group a sign-in provider's group map names ("… Take it out of the sign-in provider's group map first.") and
  a group named elsewhere too long to keep as `<name>.<id>` (with the length to rename it to) are `409 refused`.
  Folders' rows for it stay, granting nobody.
- **`GET /v1/admin/groups/{id}/members`**: a page of its people, `id`, `username`, `name`, `status` and `readOnly`, with
  `q` as the Users list's, sorted by `sort` (`name`, the default, `username` or `status`: active, blocked, then
  disabled) and `order`, ties by name, ignoring case, then username, whichever the order. The whole list is sorted
  before it's paged (`GroupAdministration.members`, `MemberSort`). A `sort`'s, an `order`'s and paging's `400` come
  before the group's `404`.
- **`PUT`** and **`DELETE /v1/admin/groups/{id}/members/{userId}`** add and remove one person, and answer `204`: the
  group's `404` first, then the person's, then the change that would change nothing, then the refusals above.

### Sign-In

The Sign-In area's routes, for the Sign-In screen and a provider's page (see the Admin Guide's
[Sign-In](../../admin/sign-in/)). Every rule is made by the class that owns it, as `healdan-core`'s
`SignInProviders`. A provider is named by its id, which is in its redirect
address and never changes: lower-case letters, digits and hyphens, at most 32 characters, and not `done`, `password`
or `recheck`.

- **A client secret is write-only.** No answer holds it, only whether one is stored (`hasSecret`), and no problem
  quotes what a request sent as one. It's recorded only as changed.
- **The codes,** beside `refused`: `422 validation` with the field `id` coded `invalid` (not an id), `id-reserved` (one
  of Healdan's own) or `id-taken` (a provider has it, or settings are kept under it); `409 provider-linked`, for
  removing a provider, or changing its identity claim, or its issuer address but for the slashes it ends with, while
  people are linked to it; `409 not-linked`, for unlinking someone who isn't linked; and `409 secret-key-missing`, with
  `sealed`, as the Storage routes answer it, for a client secret typed while Healdan's secret key file is missing and
  stored values are sealed with it. Any other rule is `409 refused`, with its sentence in `detail`.
- **Each change is recorded** in the Sign-In area: a provider's aimed at it (`sign-in-provider`), named by its id, as
  `sign-in-provider.added` (every field set), `.changed` (what changed, turning it on or off included), `.checked`
  (whether it passed), `.removed` and `.account-unlinked` (the person as `account`), and the options' and the order's
  as `sign-in.options-changed` and `sign-in.order-changed`. A change that changes nothing isn't recorded.

The routes:

- **`GET /v1/admin/sign-in`** is the screen (`SignInScreen`): `providers`, in the order of their buttons, each
  (`SignInProviderRow`) with `id`, `preset` (`entra`, `authentik` or `other`), `label`, `enabled`, `hasSecret`,
  `linked` (how many people), and its last Check's `checked` and `checkedOk`, both null when it hasn't run since the
  connection last changed; `options` (`SignInOptions`: `passwordLabel`, `adminAlert` and `recipients`, usernames); and
  `outgoingEmail`, whether outgoing email is set up, which the alert needs.
- **`PUT /v1/admin/sign-in/options`** with `{ "passwordLabel", "adminAlert", "recipients" }` saves both forms, all or
  none, and answers the screen. A null recipient is `400`; each member missing, and `passwordLabel` blank, `422
  required`; a label too long, a recipient that isn't a person, and the alert on with nobody to get it `409 refused`.
  A blank recipient is left out, and one named twice kept once.
- **`PUT /v1/admin/sign-in/order`** with `{ "ids" }` puts the buttons in that order, a provider it leaves out after the
  others in its old order, and answers the screen. A null id is `400`, `ids` missing `422 required`, and an id no
  provider has or one named twice `409 refused`.
- **`POST /v1/admin/sign-in/providers`** with `{ "id", "preset" }` is Add Provider's first step: a new provider's page
  (`SignInProvider`), filled from the preset and off, answered `200` with nothing stored or recorded. `422` for either
  missing (`required`), a preset that isn't one (`invalid`), then the id's codes above.
- **`GET /v1/admin/sign-in/providers/{id}`** is a provider's page, `SignInProvider`: `id`, `preset`, `label`,
  `enabled`, `issuer` and `clientId` (null until set), `hasSecret`, `identityClaim`, `usernameClaim`, `emailClaim`,
  `groupsClaim`, `linkByEmail`, `groups` (its group map, each row `{ "value", "groupId", "groupName", "deleted" }`, a
  deleted group's row marked), `linked`, `checked` and `checkedOk`, `redirect`, the redirect address, with
  `redirectGuessed` true when Healdan has no public address and it was made from the request's, and `httpAllowed`,
  whether a plain `http://` issuer is taken (only where `HEALDAN_SIGNIN_ALLOW_HTTP` is set, as on a test stack), so a
  page can say before Save that one would be refused. `POST` and `PUT` answer the same page.
- **`PUT /v1/admin/sign-in/providers/{id}`** saves the page and its group map, all or none, and answers it as saved.
  With `adding` true, a new provider's first save, it adds the provider; any other save changes a provider that
  exists, so a page left open never adds again a provider someone removed, or changes one someone added under its id.
  Its body (`SignInProviderChange`) is the page's `label`, `enabled`, `issuer`, `clientId`, the four claims,
  `linkByEmail` and `groups` (`{ "value", "groupId" }` each), with `secret`, which left out, null or blank keeps the
  one stored, `preset`, read only when the save adds the provider, `newKey`, true to make a new secret key after
  `409 secret-key-missing`, and `adding`. A null map row or one with no `groupId` is `400`; a save that doesn't add,
  of an id no provider has, `404`; each member missing or blank but those four `422 required`, `secret` too when the
  save adds the provider, and, when it does, the id's codes, `id-taken` for an id a provider has meanwhile;
  `409 provider-linked` and `secret-key-missing` as above; and `SignInProviders`'
  other rules, such as an identity claim people can change, an issuer that isn't `https://` (unless `httpAllowed`), a
  value too long or a map row naming a person's own group, `409 refused`. A save that changes the issuer, the client
  id or the secret forgets the last Check.
- **`DELETE /v1/admin/sign-in/providers/{id}`** removes the provider, its settings, its last Check and its group map,
  and answers `204`; the records of who it linked stay. `409 provider-linked` while anyone is linked.
- **`POST /v1/admin/sign-in/providers/{id}/enabled`** with `{ "enabled" }` is Turn On and Turn Off: it changes
  `enabled` alone, from the provider as stored, so a page read before another administrator's save can't undo it, and
  answers the page. The secret and the last Check stay, and nobody is unlinked. `enabled` missing is `422 required`.
  Turn Off always works, checking none of the stored values; turning a provider on with a stored value that no longer
  passes `SignInProviders`' rules, such as a plain `http://` issuer the server no longer takes, is `409 refused`, as a
  Save of the page would be. It's recorded as `sign-in-provider.changed`, with
  `enabled` alone; turning on a provider that's on changes nothing.
- **`POST /v1/admin/sign-in/providers/{id}/check`**, with no body, is Check: it asks the provider, with the saved
  values and the redirect address the sign-in pages send, whether a sign-in through it would work, keeps when it ran
  and whether it passed, and answers `SignInCheck`, `{ "ok", "problems", "checked" }`, each problem a sentence.
- **`GET /v1/admin/sign-in/providers/{id}/linked`** is a page of the people linked to it, by username
  (`LinkedPerson`: `userId`, `username`, `name`, `how`, `email` or `new`, `linked`, and `lastSignIn`, null for
  none), with `q`, the people whose username or name holds it, in any case, trimmed, and `offset` and `limit`, whose
  `400` comes before the provider's `404`.
- **`POST /v1/admin/sign-in/providers/{id}/unlink-all`**, with no body, unlinks everyone linked to it, each as
  `POST /v1/admin/users/{id}/unlink` does and recorded alike, and answers `UnlinkedEveryone`, `{ "unlinked" }`, each
  an `UnlinkedPerson`.
- An id no provider has is `404` on every route but a `PUT` with `adding` true, which adds one.

### Settings

The Settings area's routes, for the Admin app's [Settings](../../admin/settings/) pages Firm, Passwords and
Sessions, Documents, Email and Indexing, and About, which only reads.
Every rule is made by the class that owns it, as `healdan-core`'s `SettingRules` and LogicalDOC's own settings.
Each page has a `GET`, which answers the page as stored, and a `PUT`, its Save, which takes the whole page and answers
it as saved.

- **A Save is all or none.** After the general order's `400`s (a member the page doesn't take, one of the wrong type,
  a null in a list), each number, switch or list left out is `422 required`; then every field the page's rules refuse
  is named at once, `422 validation`, each by its member's name, with `required`, `too-long`, `invalid` or
  `out-of-range` and a sentence the page shows beside the field. Text left out is taken as blank, and text is
  trimmed. Each schema in `openapi-admin.yaml` gives a number's unit and the values a Save takes.
- **Text kept in `context.properties` is refused where the file would give it back as something else**, `422
  invalid`: a character above U+00FF, such as `€`, which the file can't hold; a leading space, tab or form feed, which
  it drops; `${` anywhere, which LogicalDOC reads as a variable; and a leading `_b64_`, which it reads as encoded.
- **`500 settings-not-saved`** means Healdan couldn't write its configuration file, `context.properties`, which holds
  LogicalDOC's settings: nothing was saved, and the `detail` says so. Healdan's own settings, kept in its database, are
  put back. It's the server's fault, not what was typed, and the same Save works once the file can be written.
- **The mail server's password and Microsoft 365's client secret are write-only.** No answer holds them, only
  `hasPassword` and `hasClientSecret`; a `PUT` that leaves one out, or sends it null or empty, keeps the one stored;
  and no problem quotes one.
- **Each Save is recorded** as one `settings.changed`, aimed at the page by its name (`Firm`, `Passwords and
  Sessions`, `Documents`, `Email` or `Indexing`), with each field changed, before and after, and a secret only as changed;
  **Raise...** as `settings.next-document-number-raised`. A Save that changes nothing isn't recorded, nor is a test
  email. Two administrators saving one page: the later Save wins.

The routes:

- **`GET`, `PUT /v1/admin/settings/firm`** is Firm (`FirmSettings`): `matterLabel` and `matterLabelPlural` (at most
  50 characters), `numbering` (`PER_CLIENT` or `SYSTEM_WIDE`), `defaultClass`, `nextDocumentNumber` and `recentDays`
  (1 to 3,650), with `classOptions`, which the default Class is one of, and `numberingClashes`, a line for each matter
  number two clients share, which refuse `SYSTEM_WIDE`. The `PUT` (`FirmSettingsChange`) takes all but the next
  doc #, the lists and nothing else.
- **`POST /v1/admin/settings/firm/next-document-number`** with `{ "to" }` is Raise...: the next document gets that
  number, which must be above the one it would get now and at most 999,999,999,999 (`422 out-of-range` on `to`). It
  answers `{ "nextDocumentNumber" }`.
- **`GET`, `PUT /v1/admin/settings/access`** is Passwords and Sessions (`AccessSettings`): `minLength` (8 to 64),
  the switches `upper`, `lower`, `digit` and `symbol`, `expireDays` (0 for never, at most 3,650),
  `refuseUsedBefore`, `offerForgot`, `checkAtSignIn` (shown only: the `PUT` doesn't take it), `idleMinutes` (5 or
  more; 0 when LogicalDOC signs nobody out, which a Save refuses), `deviceIdleDays` and `deviceMaxDays` (1 to 3,650,
  the second not under the first), `recheckMinutes` (1 or more) and `apiOrigins`. A Save also shortens the device
  sign-ins that would outlast the new maximum.
- **`GET`, `PUT /v1/admin/settings/documents`** is Documents (`DocumentSettings`, the `PUT` taking the same):
  `largestFileMb` (1 or more), `refusedTypes` (each an extension, stored in lower case without its dot),
  `previewLargestMb` (0 for no limit), `copyMaxDocuments`, `zipMaxDocuments` and `zipMaxBytes` (each 1 or more) and
  `removedDays` (1 to 365).
- **`GET`, `PUT /v1/admin/settings/email`** is Email (`EmailSettings`): `kind` (`smtp` or `microsoft365`), `host`,
  `port`, `security` (`none`, `starttls`, `tls` or `ssl`), `username`, `hasPassword`, `sender` (the From address),
  `clientId`, `hasClientSecret`, `clientTenant` and `setUp`, whether outgoing email is set up; and the copies of sent
  email: `sentFolderId`, the folder a copy of each email sent is kept in (LogicalDOC's `smtp.save.folderId`), null for
  none; `sentFolder` (`SentEmailFolder`), that folder as it is now, its `state` (`ready`; `deleted`, in the Trash;
  `missing`; or `misplaced`, no longer a folder inside a matter below its own), `path`, `matter` and `readers`, those
  with Read on it; and `sentFoldering`, the subfolders (`none`, `year`, `month` or `day`). The `PUT`
  (`EmailSettingsChange`) takes the page with `password` and `clientSecret` instead of the two `has` members, and not
  `setUp` or `sentFolder`. Microsoft 365 needs a username, a client ID, a tenant and a client secret, sent or stored. For
  Microsoft 365, `clientTenant` takes only letters, digits, dots and hyphens, as it goes into Microsoft's token address.
  `sentFolderId` is needed (`422 validation`, `required`, when left out or null), so a client that doesn't know of it
  can't turn copies off, and 0 keeps none; another than the one stored must be a folder Healdan's filing rule lets a
  document into (`409 refused` with the rule's sentence otherwise, once every field has passed); the one stored is
  taken unchecked, so the page saves while its folder is in the Trash. A `sentFoldering` left out or blank keeps the
  one stored.
- **`POST /v1/admin/settings/email/test`**, with no body, is Send Test Email: it sends a plain email to the signed-in
  administrator's own address, as stored now, and answers `{ "to", "sent", "answer" }`, `answer` being what the mail
  server said when it didn't take the email, with each stored secret replaced by `[hidden]`, and null when it did. A
  mail server that doesn't answer within 30 seconds is `sent` false too, its `answer` saying so; the sending's thread is
  interrupted, which ends one blocked on the mail server's connection, and only the server's log hears how it ended.
  While a sending given up on still runs, another test sends nothing and answers that the last one is still waiting.
  Outgoing email not set up is `409 email-not-set-up`, and an account with no email address `409 refused`.
- **`GET /v1/admin/settings/email/messages`** lists the emails Healdan sends from one of LogicalDOC's message
  templates (`key`, `title`, `sentWhen`, `edited`), and **`GET …/messages/{key}`** answers one: its `subject` and `body`
  as stored (the default tenant's English row, which every sender falls back to), the `values` its text can use, and
  its `preview` with sample values. A key no message has is `404`.
  - **`PUT …/messages/{key}`** with `{ "subject", "body" }` keeps the text, and the next email is written from it. A
    message's text is a Velocity template, which LogicalDOC gives its automation tools, so Healdan reads the text with
    Velocity's own parser and keeps only plain text and HTML, the message's own values exactly as listed,
    `$I18N.get` and `$I18N.format`, five of `$DateTool`'s methods that write a date or a length of time, and `#if`,
    `#elseif`, `#else` and `#end`. Anything else is `422 validation` on `subject` or `body` (`invalid`), its `detail`
    naming what was found; blank is `required`, and over 1,000 or 4,000 characters `too-long`. Recorded as
    `email-message.changed`, aimed at the message (`email-message`) by its title, with the subject and the body before
    and after.
  - **`POST …/messages/{key}/preview`** makes the message from text that isn't stored and answers
    `{ "subject", "html" }`, refusing what a save refuses. The `html` is whatever the text holds, so show it only where
    nothing in it runs or loads: the Admin app uses an `iframe` with an empty `sandbox`.
  - **`POST …/messages/{key}/restore`**, with no body, puts back the text the message shipped with
    (`email-message.restored`).
  - **`POST …/messages/{key}/test`** sends the message made from the text sent to the administrator's own address and
    answers as `POST /v1/admin/settings/email/test` does, sharing its one test in flight. No copy of it is kept.
  - Text written elsewhere, before Healdan had this page, that Healdan wouldn't keep is answered as it is, with
    `subjectProblems` and `bodyProblems` and a null `preview`; LogicalDOC sends from it until it's saved or restored
    here.
  - **Languages.** `GET`, `PUT`, `preview` and `test` take `language` in the query, one of the message's `languages`
    (`{ "code", "name", "stored" }`: those the server offers people, and any it has text in); without it they're the
    English text, which everyone whose language has none is sent. Any other is `400`. For one with no text, `stored` is
    false and the text is the English one. **`DELETE …/messages/{key}?language=it`** removes a language's text, never
    English's (`email-message.language-removed`).
- **`GET`, `PUT /v1/admin/settings/indexing`** is Indexing (`IndexingSettings`): `includes` and `excludes`, the
  patterns of the file names whose text is read and never read, each list joined by `, ` (empty `includes` for every
  file; LogicalDOC's Indexer sets a file `excludes` names to Skip at its next run, and a reindex or Try Again that
  reaches it first indexes it by its properties alone, its text never read), `unreadable` (`retry`,
  `skip` or `properties`: what happens to a document whose text can't be read), `timeoutSeconds` (10 to 86,400; 0
  when LogicalDOC is set to wait without limit, which a Save refuses), `maxTextCharacters` (characters, not bytes;
  0 for all of it), `threads` (1 to 8: the reindex reads that many at once, LogicalDOC's Indexer at most 5; read as
  stored outside that, as LogicalDOC's own screen can write any number, which a Save refuses) and
  `threadsNeedRestart`, whether a change of `threads` waits for a restart, false now, which the `PUT`
  (`IndexingSettingsChange`) doesn't take. The `PUT` needs every other member, the patterns too: left out isn't taken
  as none, which would read every file's text. A pattern with a control character, or one the configuration file
  can't keep, is `422 invalid`. Nothing needs a restart.
- **`GET /v1/admin/about`** is About (`About`): `version` (as the Dashboard's Server tile gives it, or null), `build`
  (the commit the image was built from, which Healdan's image records in `HEALDAN_REVISION` from its `REVISION`
  build argument; null for an image built with none, as a local build is), `licence` (`id`, `name`, `url`),
  `basedOn`, `docs`, `publicAddress` (or null), `database` (`product`, `version`), `java` (`version`, `vendor`),
  `memory` (`usedBytes`, `totalBytes`, `maxBytes`), `system` (`name`, `version`, `architecture`, `processors`),
  `timeZone`, `parts` (each `id` and `version`, by id) and `environment` (each `scope`, `system`, `java` or
  `database`, `name` and `value`, by scope then name). A value that looks secret is `********`, and so is every
  secret the server holds wherever it stands in a value; the Admin Guide's
  [Secrets](../../admin/system/system-information/#secrets) lists what's masked and what isn't. It's `no-store`, as
  the report is, and records nothing.
- **`GET /v1/admin/about/report`** is the same, as a plain text file to save (`text/plain; charset=UTF-8`, an
  attachment named `healdan-about-<UTC yyyyMMdd-HHmmss>.txt`, `no-store`), one line a fact, part and environment row,
  a value's line breaks written `\n`, masked as the page is. It records nothing.

### Properties

The Settings area's routes for the Admin app's [Properties](../../admin/settings/properties/) page: the Class list and
each Class's Subclasses, the firm's custom properties, and the profile's built-in properties, which can't be changed
here. Each change is made at once and answers the whole page as it is now (`PropertiesPage`): `classes`, each with
`name`, `documents` (how many documents not in the Trash hold it), `isDefault`, `held`, its `subclasses`, `columns`,
its list columns in order, `title` first, or `null` while it has none, and `propertyColumns`, the custom properties its
list columns can hold too, as [a folder answers them](#listing-a-folder); `custom`, each with `name` (its internal
name), `label`, `kind` (`TEXT`, `NUMBER`, `DATE`, `YES_NO`, `LIST` or `PERSON`), `documents`, `held`, a List's
`choices`, `classes` (the Classes it applies to, null for every Class and empty for No Class), `heldByClass` and
`hiddenClearable` (below); and `builtIn`, each with `name`, `label`, `source` (`matter`, `class`, `subclass`, `filer`,
`typed`, `legacy` or `email`) and `emailsOnly`. A Subclass and a choice have `name`, `documents` and `held`, and a choice
`hidden` and `hiddenClearable` too. The lists are a firm's option lists, short enough to answer whole.

- **A Class, a Subclass or a custom property is named in the query,** percent-encoded, never in the path: `class`,
  `subclass` and `name`. A Class's name can hold anything a person types, `/`, `%`, `;`, `?` and `#` among them, which
  a path segment can't carry: Tomcat refuses an encoded slash, and a semicolon starts a path parameter. A custom
  property is named by its internal name, which never changes. A query parameter a route needs, missing, is `400`;
  sent empty, it names nothing, so it's `404`.
- **`held` says whether anything holds a word or a property's value:** a document or a folder, in the Trash or not,
  or, for a Class or a Subclass, a search folder's rule. Something held can't be removed, so the Admin app offers
  Remove only where `held` is false. A custom property or a choice that a search folder's rule names can't be removed
  either, though its `held` doesn't say so. The `documents` counts are of documents not in the Trash.
- **A value is hidden** where its property doesn't apply to its holder's Class, and it still counts as held.
  `heldByClass` gives how many documents and folders hold a value, in the Trash or not, by their Class, one with no
  Class of its own under the Default Class; those of the Classes not in `classes` are hidden. A choice's `hidden` is its
  count of them. `hiddenClearable` is how many Clear Hidden Values would clear now, for the property or the choice, so 0
  where every hidden value is inherited or still shows below its folder.
- **A rename gives every holder of the old word the new one,** in one transaction: documents and folders (in the
  Trash too, and workspace templates' folders), search folders' rules and the Default Class. The documents are queued
  to be indexed again; earlier versions keep the word they were filed under.
- **The checks** come in the general order. After the `400`s (the body, a null in a list, a member the route doesn't
  take), a word or property no list has now is `404`; then every field refused is named at once, `422 validation`: a
  name `required`, `too-long` (over 255 characters) or `invalid`, and `name-taken` for a name another word of the list
  has, compared trimmed and without case (a Subclass's name can be in one Class only); a custom property's `label` the
  same, `kind` `required` or `invalid`, `choices` `required`, `invalid` or `name-taken`, and `classes` `required` for an
  empty list or `invalid` for a word that isn't a Class now or is given twice. Then the `409`s:
  `in-use`, with `documents`, `folders`, `searchFolders` and `inTrash`, how many of each hold it, the last being
  what the lists' counts leave out, and `searchFolderNames` (below); `is-default` for the Default Class, which the Firm settings page sets; `built-in` for a
  custom property's route naming one of the profile's own; `busy` when what the change needs was held throughout its
  short wait, so nothing changed and the same change can be tried again, its `detail` a sentence to show that says
  which: people filing, who hold the lists, a save of the settings, which holds the profile's template, or another
  store of the same row, which came first; and `refused` for an order that isn't the list as it is now.
- **Search folders' rules name custom properties.** While one does, removing the property, or a choice its rule names,
  is `409 in-use`, and so is a change of `classes` that would leave the rule's Class out, or that limits the property
  to some Classes when the rule has no Class. `searchFolderNames` names up to five of them, `{ "id", "name", "in",
  "trash" }`, those not in the Trash first: `in` is the name of the matter's own folder or of the template, null when a
  folder between them is gone, and `trash` is true for one in the Trash, whose rule still counts. It's empty for a Class
  or a Subclass, whose search folders are only counted.
- **Each change is recorded** in the Settings area: `class.added`, `class.renamed`, `class.removed` and
  `class.reordered`; `class.columns-set` and `class.columns-cleared`, with the columns before and after;
  `subclass.added`, `subclass.renamed`, `subclass.removed` and `subclass.reordered`; and
  `property.added`, `property.changed`, `property.removed`, `property.reordered` and `property.hidden-cleared`, with how
  many values were cleared and the choice. A change of where a property applies is a `classes` change of
  `property.changed`. A rename records how many
  documents, folders, search folders and items in the Trash followed it. A change that changes nothing isn't recorded.
- **What the lists mean for the other routes.** A filing, a property change, a folder's values or a search folder's
  rule that brings a Class, a Subclass or a List's choice no list offers is `422 validation` with the field's code
  `not-an-option`, on every route; a word documents or folders already hold is kept where nothing new brings it, such
  as a template's folders copied into a new matter. A Class, Subclass or choice a client read before a rename is taken
  as the word it was renamed to. A write that comes while a list changes waits for the change, up to 30 seconds, then
  is `409 refused`, nothing written, and can be sent again.

The routes:

- **`GET /v1/admin/properties`** is the page.
- **`POST /v1/admin/properties/classes`** with `{ "name" }` is Add Class, at the end of the list;
  **`PUT /v1/admin/properties/classes?class=`** with `{ "name" }` renames a Class; and
  **`DELETE /v1/admin/properties/classes?class=`** removes one nothing holds, with its Subclasses.
- **`PUT /v1/admin/properties/classes/columns?class=`** with `{ "columns" }` gives a Class the list columns its folders
  start with, in that order, `title` put first when the list leaves it out; and
  **`DELETE /v1/admin/properties/classes/columns?class=`** takes them away, so its folders start from the standard
  columns again. An empty list is `422` `required`, and an id that is neither a `BuiltInListColumn` nor one of the
  Class's own `propertyColumns`, or one given twice, `invalid`; neither route is ever `409`. A rename carries the
  Class's columns, and a removal removes them. Clearing a Class that has none changes and records nothing.
- **`POST`, `PUT` and `DELETE /v1/admin/properties/subclasses?class=`** do the same for a Class's Subclasses, the
  `PUT` and the `DELETE` naming the Subclass in `subclass` too.
- **`POST /v1/admin/properties/custom`** with `{ "label", "kind", "choices", "classes" }` is Add Property: optional,
  inherited from folders, its internal name made once from its label. `classes` lists the Classes it applies to, null or
  left out for every Class. **`PUT /v1/admin/properties/custom?name=`** with
  `{ "label", "choices", "classes" }` is its Edit: `choices` is the whole list as the edit leaves it, each
  `{ "from", "to" }`, `from` null for a new choice, a choice no `from` names being removed and a renamed one carrying
  its documents; without `choices` they stay as they are. `classes` left out stays as it is too, and null is every
  Class. The kind never changes, and `kind` is `400` there. **`DELETE /v1/admin/properties/custom?name=`** removes one
  nothing holds a value of.
- **`DELETE /v1/admin/properties/custom/hidden?name=`** is Clear Hidden Values, with `choice=` for only the values that
  are that choice of a List (`404` for one the list lacks). It takes a hidden value off every document and folder whose
  own it is, in the Trash or not, never a copy inherited from a folder above, and a folder keeps its own while a
  document or folder below it, in the Trash or not, still shows it. What inherited a cleared value takes the next
  folder's above, or none, at once. Shortcuts and earlier versions keep theirs. The documents are queued to be indexed
  again. With nothing to clear, nothing changes and nothing is recorded.
- **`PUT /v1/admin/properties/classes/order`**, **`PUT /v1/admin/properties/subclasses/order?class=`** and
  **`PUT /v1/admin/properties/custom/order`** take `{ "names" }`, every word, or every custom property's internal
  name, once each, in the new order. Custom properties stay after the built-in ones.

### Monitoring

The Monitoring area's routes, for the Errors, Server Log (with its Detail Levels), Audit Trail, Background Jobs,
Checked Out and Signed In screens. None takes a body
but a schedule's and a detail level's, and none answers a problem beyond those above but a detail level's and Sign
Out's, below. A fault's message and stack, each log line and a
job's error are answered as the server logged them, but for the user name and password of each URL written plainly in
them, which are cut: `https://user:secret@host` reads `https://host`, and so does a URL that follows another's host
directly, as in a list of hosts joined by commas. What isn't recognised stays as it was logged: a password that itself
holds a raw `/`, `?`, `#`, a space, a quote or an angle bracket; a URL that is JSON-escaped or percent-encoded; and a
URL cut short by a length limit before its `@`. So a client treats these answers as holding what the server logged. A
log's download is its files as they are. Marking a fault resolved or unresolved is recorded inside its transaction,
and a job's action straight after it, as a task's schedule is kept in the server's configuration; a change that
changes nothing, and anything that only reads, a log's download and the export included, records nothing.

- **`GET /v1/admin/errors`** is a page of faults (`ErrorList`), one row for each kind of fault logged at error level
  or above that was last seen in `window`, the one last seen first: `id`, `message` (the latest), `area`, `times` in
  the window, `firstSeen`, `lastSeen` and `resolved`, beside `total`, the faults the filters keep, and `errors`, how
  many times they were seen in the window. `window` is `1h`, `24h` (the default), `7d` or `30d`, counted by whole
  clock hours in UTC from the start of the hour the window begins in, so the last hour's counts are the hour now and
  the one before. `q`, read trimmed, in any case, with `%` and `_` taken as they are, keeps the faults whose latest
  message or logger's name holds it, compared as stored, before URLs' user names and passwords are cut; `area` keeps
  one area's faults; and `unresolved=true` those nobody has marked resolved since they were last seen. A `window` or
  an `area` that isn't one of these, and an `unresolved` that is neither `true` nor `false`, are `400`.
- **`GET /v1/admin/errors/{id}`** is a fault (`ErrorDetail`): the row but for `times`, with its `level`, `logger`,
  latest `stack`, `total`, `resolvedBy` and `resolvedAt` (null unless it's resolved), `documents`, those its latest
  message names (each `id`, with `docNumber` and `fileName`, null for a document with no doc # or no longer there),
  and `log`, the log its logger writes to, as `GET /v1/admin/logs` names it, or null, for **Show in Server Log**. A
  fault the server has deleted, as it deletes a resolved one unseen for 90 days, is `404`.
- **`POST /v1/admin/errors/{id}/resolve`** and **`/reopen`** mark the fault resolved by the caller, now, or
  unresolved again, forgetting who resolved it and when, and answer it as `GET` does. A fault already so is answered
  as it is. They're recorded as `error.resolved` and `error.reopened`, aimed at the fault (`error`) by its id and
  named by its message, as the routes answer it, cut to fit. A resolved fault that's seen again is unresolved again,
  of itself.
- **`GET /v1/admin/logs`** is the logs, as a plain array (`LogInfo`: `name`, the appender's, `label`, `size`, its
  files together, and `modified`, when its current file last changed): the main log, `DMS`, labelled Main Log,
  first, then each other log whose files hold anything, by label, ignoring case. The logs' HTML copies, whose names
  end `_WEB`, aren't listed. A log's `{name}` is taken only as one of these, and any other is `404`: nothing a request
  sends is read as a file's name or path.
- **`GET /v1/admin/logs/{name}/lines`** is at most 200 entries (`LogLines`), oldest first, of the log's current file
  and the files it rolled over to, read as one. Each entry has its `position`, `time`, `level`, `source`, `message`
  and `continuation`, the lines after it, such as a stack's. An entry starts with its time, as the server's logging
  writes it; the main log and most others then write the level, the source and the message, and a few the level and
  the message, or the message alone, whose entries have no `source`, or neither `level` nor `source`. A line that
  starts no entry at the start of what was read is an entry of its own, with no time, level or source, and a line is
  cut at 10,000 characters. Positions are
  opaque strings. With neither `before` nor `after` the answer is the newest entries; with `before`, the newest
  before it, going back into older files, until `atStart`; with `after`, the oldest at it or after it, in the current
  file, until `atEnd`, or, when its file has rolled over since, the current file's first entries, with `rolled`.
  `level` (`all`, `warn` or `error`) and `q` (in any case, on the message, the source and the continuation lines, as
  answered) keep what they match. A read looks through at most 5 MiB and 50,000 lines, so a filtered one can give few
  entries, or none, before its end: ask again from its `before` or `after`. Both `before` and `after`, a position the
  route didn't give, or another `level`, is `400`.
- **`GET /v1/admin/logs/{name}/file`** is the log's files as they are, zipped, each under its own name, as an
  attachment named after the log's file and the time, in UTC, such as `dms-20261122-104107.zip`. It's `no-store`, as
  the files hold what the server logged, and a `HEAD` answers the headers and reads no file.
- **`GET /v1/admin/log/levels`** is the Server Log's Detail Levels (`LogLevels`): `items`, each part whose level was
  changed, by name (`logger`, `level`, and `shipped`, the level the logging file gives it, which a reset returns it
  to, usually one of `levels` but possibly `OFF` or `FATAL`, null when the logging can't be read); `levels`, those a
  part can be set to, `ERROR`, `WARN`, `INFO`, `DEBUG` and `TRACE`, nothing quieter than Error; and `suggestions`,
  Healdan's own packages.
- **`PUT /v1/admin/log/levels/{logger}`** with `{ "level" }`, in any case, sets a part's level, applied at once and kept
  across restarts, and answers the tab as it is then. `{logger}` is one path segment, a package's or class's name
  (Java names joined by dots, `$` taken), percent-encoded: a segment with matrix parameters is `400`. A name that
  isn't one, `root` in any case, or one over 245 characters is `422` on `logger` (`invalid`, `too-long`), with a
  `level` missing (`required`) or quieter than Error or unknown (`invalid`) named at the same time. With both taken,
  `DEBUG` or `TRACE` on a name with no dot, such as `org`, which covers too much of the server, is `422` `invalid` on
  `logger`; `ERROR`, `WARN` and `INFO` are taken there. A level that
  would have the part write a secret (a password, a session id or a ticket) is `409 refused`, its `detail` naming the
  part and the most detailed level it takes; a package above such a part can be set, and the part stays at its
  shipped level. Recorded as `log-level.changed`, aimed at the part (`logger`) by its name, with its level before and
  after; the same level again records nothing.
- **`DELETE /v1/admin/log/levels/{logger}`** puts a part back at its shipped level and answers the tab: `404` for a
  part with no level set, or a name that can't be one. Recorded as `log-level.reset`.
- **`GET /v1/admin/audit`** is a page of the Audit Trail (`AuditPage`: `items`, `nextCursor` and `readBackTo`), newest
  first, from LogicalDOC's history of documents, folders and accounts, the administration record, and the record of
  storage backends' recovery keys shown and entered, a showing through the Admin app being one row, the administration
  record's. A row (`AuditRow`) has `id`, `when`, `who` (the person's name now, or, where no account has the row's
  user, the person as the row kept them: their name at the time in LogicalDOC's history, their username in Healdan's
  records), `kind` (`sign-in`, `document`, `folder`, `user` or `administration`), `event` (the stored key) and `what`
  (its words, in US English, true whoever did it), `detail` (one line), `from` (the address), `docNumber` and
  `folderId` where it names one, and an administration row's `changes`, each `{ "before", "after" }`, or `{ "secret":
  true }` with no value. On a `user` row, `who` is the person who made the change, where the row names them, as a
  change made in the Admin app does, and null where it doesn't, and `detail` is the account, as the administration
  record names a person, then, for an account created, changed, disabled, enabled or deleted, a password changed, an
  API key made, a sign-in as another account, a change of who can sign in as it, or a legal notice confirmed, the note
  LogicalDOC kept, cut to 300 characters, as `Sam Okafor (sokafor): By admin in the Admin app`. A failed sign-in for a
  username no account has has `who` null and the detail `Unknown username`: what was typed is never answered, exported
  or compared. The filters all apply together: `kind`, repeated; `userId`, the rows the person did and those about
  them, which a person's Activity tab is; `matterId`, the document and folder rows of the matter's folders, those in
  the Trash included, and the administration rows aimed at the matter or at a folder or search folder in it, which a
  matter's Activity tab is; `docNumber`; `provider`, a sign-in provider's id, the administration rows aimed at it
  alone, which a provider's Activity tab is, and never with `userId`, `matterId` or `docNumber`; `from` and `to`, days
  in `zone` (the server's without it); and `q`, on a file name, a folder's path, a target's name, an address, or the
  person as the row kept them (their username, and in LogicalDOC's history their name at the time), never a name read
  now. A page holds at most `limit` rows, 200 at most, and where no index serves the filter it reads each source only
  so far, so it can hold fewer, or none, and still have a `nextCursor`, which goes back as `cursor`, with the same
  filters, for the rows after it. It's null once every source has been read to its end, and there's no total.
  `readBackTo` says how far back the reading has reached: every row the filters keep that's newer has been given, on
  this page or an earlier one, and the next page's rows are no newer; it's null when `nextCursor` is. A `kind`, a
  `zone`, a `limit` or a `cursor` that isn't one of these, a `userId`, `matterId` or `docNumber` that isn't a whole
  number from 0 up, a `provider` that isn't a provider's id or comes with one of those three, and a day that isn't one
  of the years 0001 to 9999 written as `2026-11-22`, are `400`; an id or a doc # that names nothing keeps no row, `0`
  included, and so do a provider's id no provider has, a removed one's included, and a `to` before `from`.
- **`GET /v1/admin/audit/export`** is the rows the same filters keep, newest first, as CSV (`text/csv;charset=utf-8`),
  streamed: UTF-8 with a byte order mark, its lines ending in CR LF, with the columns Time (UTC, ISO 8601, to the
  millisecond), Who, Kind, What, Detail, From and Changes (`name: before → after`, `(none)` for no value, and a secret
  as `name: changed`). A cell that starts with `=`, `+`, `-`, `@`, a tab or a CR starts with `'` before it, and a cell
  holding a comma, a double quote, a CR or an LF is then quoted. It's named after the day, in `zone`, as
  `audit-trail-2026-11-22.csv`, and is `no-store`. Its filters are checked, as the page's are, and its first page of
  rows read, before anything is sent, so a first page that can't be read is a `500` problem; then the column names go
  out at once, and the rows as each page is read. It stops at 100,000 rows, with a last line that says so, and one that
  can't finish says so in its last line, a cell of its own: "Stopped before the end: the server couldn't read the
  rest. Export again." when a later page can't be read, and "Stopped before the end: only an administrator can export
  the Audit Trail." when, as the next page is read, the person exporting is no longer an administrator, which is asked
  at each page. A `HEAD` answers the headers once the filters are checked, and reads no row.
- **`GET /v1/admin/jobs`** is every job (`Job`), as a plain array, Healdan's first, in a fixed order, then
  LogicalDOC's six tasks (`logicalDocTask`), each with its `name`, `label`, `lastStart`, `lastEnd`, `result`, `error`,
  `nextRun`, `overdue`, `enabled` and `running`, what it allows now, `canRun`, `canStop` and `switchable`, and a task's
  `schedule` (`mode` `simple` with `intervalSeconds`, or `cron` with `cron`), null for Healdan's. Healdan's jobs report
  as they run, so a restart forgets their last runs.
- **`POST /v1/admin/jobs/{name}/run`**, **`/stop`**, **`/enable`** and **`/disable`** take no body and answer the job.
  Run Now is for a task that's enabled and idle, while the server has scheduled tasks on, and for five of Healdan's
  jobs, `trash-destroyer`, `storage-mover`, `storage-retest`, `storage-purge` and `storage-nightly-check`, while
  they're switched on and not running. It runs on a thread of its own, reporting as a scheduled run does, so the answer
  may not show it running yet. Stop asks a task's run to stop, at its next check. Enable and Disable save whether a
  task runs on its schedule, so they last across a restart. None of Healdan's jobs is stopped, enabled or disabled
  here. What a job doesn't allow now is `409 refused`, with a sentence that says why, and a name the list doesn't have
  is `404`, whose sentence doesn't repeat the name.
- **`PUT /v1/admin/jobs/{name}/schedule`** with `{ "mode", "intervalSeconds", "cron" }` saves a task's schedule in
  the server's configuration, and answers the job with its next run: `simple`, every 1 to 31,536,000
  seconds, or `cron`, an expression in Quartz's form, in the server's time zone. Its other settings stay, and so does
  whether it's enabled. A body that isn't the object, a member it doesn't take, an `intervalSeconds` that isn't a whole
  number, and a `cron` that isn't text are `400`; then the job's `404`; then `422 validation`, naming `mode`,
  `intervalSeconds` or `cron` (`required`, `invalid` or `out-of-range`), a `mode` of any other value or type
  `invalid`, and the other mode's member sent with a value among them; and last `409 refused` for one of Healdan's
  jobs, which keep their own schedules.
- **What's recorded:** `job.run-requested`, `job.stop-requested`, `job.enabled`, `job.disabled` and
  `job.schedule-changed`, with the schedule before and after as `every 1800 seconds` or `cron 0 0 3 * * ?`, each aimed
  at the job by its name. The Dashboard's jobs, and so the Admin app's left pane, follow each of them at their next
  read, and so do a run of one of Healdan's jobs that ends otherwise than the one before and a task's run that Run Now
  started; a task's scheduled run shows within the Dashboard's minute or two.
- **`GET /v1/admin/checkouts`** is a page of everyone's check-outs, of the caller's tenant (`CheckoutList`), each as
  `GET /v1/admin/users/{id}/checkouts` lists a person's, with `checkedOutTo` (`{ "id", "username", "name" }`), who has
  it checked out. Documents only locked aren't listed, nor those in the Trash. `user` keeps one person's; `matter` the
  documents in one matter; and `olderThan`, in days of 24 hours, those checked out longer ago than that, never one whose
  `since` is null. An id that names nobody, or no matter, keeps none. `sort` is `since` (the default), `docNumber`,
  `title` or `checkedOutTo` (by name), and `order` `asc` (the default, so the oldest first) or `desc`; text ignores
  case, a null `since` comes last either way, and ties go by doc #. A `sort` or `order` that isn't one of these, or a
  negative `user`, `matter` or `olderThan`, is `400`. The Admin app releases one with the public
  `DELETE /v1/documents/{n}/checkout`, as on a person's page.
- **`GET /v1/admin/sessions`** is a page of the sessions open now on this server (`SessionList`), of people, not system
  accounts: each with its `key`, `person`, `through` (`device` when a device token opened it or is bound to it, and
  `browser` for any other, a web page's above all), `device` (that token's name, null for the browser), `signedIn`,
  `lastActive`, `address` (null where it isn't known) and `own`, true for the session the caller is using. A device
  idle past the session time-out has no open session, so it isn't listed, though its token still works. A `key` is
  opaque, never LogicalDOC's session id, from which the id can't be worked out, and lasts while the session and the
  server do: a restart gives every session a new one. `user` keeps one person's, and `through` one kind. `sort` is
  `person` (the default, by name), `through` (the browser, then devices by name), `signedIn`, `lastActive` or
  `address`, with `order` as above; a missing value comes last either way, and ties go by `signedIn`, then `key`. A `sort`, `order` or `through` that isn't one of these, or a negative `user`, is `400`.
- **`DELETE /v1/admin/sessions/{key}`** signs that one session out and answers `204`: a browser's session ends, so the
  browser's next call is `401`, and a device's token is revoked, as Revoke on a person's page does, which ends every
  session it opened. A key that names no session open now, as after the session ended or the server restarted, is
  `404`; the caller's own session is `409 own-session` ("This is the session you're using now. Sign out from your
  person menu instead."), but another of their own account's is signed out like anyone's. Recorded as
  `session.signed-out` after the sign-out, aimed at the person, with what it was signed in through and, for a device,
  its name; never the session's id or a token.

### Search Index

The Search Index area's routes, for the Search Index screen, its Reindex dialog and the User app's **Reindex**. The
documents counted are the live ones, not shortcuts and not in the Trash: indexed once its entry has been written,
until it's marked to be indexed again; waiting while it's marked to be indexed, its file or its properties alone, and
isn't archived; and couldn't be indexed while it's marked to be indexed, its file or its properties alone, isn't
archived, and its last try failed, counted apart from those waiting. One set to Skip is in none of the three. A document is named by its doc #,
as in the public API (`IndexDocument`: `id`, `docNumber`, `fileName` and `matter`, with the matter's `number`).

- **`GET /v1/admin/search-index`** is the screen's heading (`SearchIndex`): `indexed`, `waiting` and `failed`, one count
  the server keeps for up to 10 seconds, which the two lists' totals share, counted again at once after Try Again, Skip,
  a reindex's end and a waiting reindex's cancel, and once a run of LogicalDOC's Indexer has ended; `entries`, the index's entries, documents' and shortcuts' alike, and
  `bytes`, the size of its folder, each null where it can't be read; `health`, as the Dashboard's Search Index tile
  gives it (`ok` or `attention`, with its `detail`); and `indexer`, LogicalDOC's Indexer as `GET /v1/admin/jobs` gives
  it, with `runRefusal`, the sentence `POST /v1/admin/search-index/run` would refuse with now, or null. Beside them,
  `unreadable` is how many of the indexed had text that couldn't be read, counted at each request.
- **`GET /v1/admin/search-index/failed`** and **`/waiting`** are pages (`offset`, `limit`, `total`) of the documents
  that couldn't be indexed, the latest error first, each with its `reason` and `when`, and of those waiting, by id,
  the order they were filed in, each with `lastChanged`, when the document last changed, which a bulk mark to index
  doesn't move.
- **`GET /v1/admin/search-index/unreadable`** is a page of the documents indexed though Healdan's readers (PDF, Word,
  Excel, PowerPoint and email) couldn't read their current file version, the latest failure first, each an
  `IndexFailure` with the reader's `reason` and `when`. A document leaves it when its file is read, when it gets a new
  version or is marked to be indexed again, and when it's deleted. A file that reads cleanly with no text isn't one.
- **`GET /v1/admin/search-index/history`** is a page of the index's events (`IndexHistoryPage`: `items`,
  `nextCursor` and `readBackTo`), newest first: each `event.indexed` (`indexed`) and `event.indexed.error` (`failed`)
  row of LogicalDOC's document history, whoever wrote it, with the document, the `reason` for `failed` only (an
  indexed row's comment, which LogicalDOC fills with the start of the document's text, is never answered), and `who`,
  named as the Audit Trail names a row's person. A page looks through only so many rows of the history, of every
  kind, so it can hold fewer than `limit`, or none, and still have a `nextCursor`, as the Audit Trail's can.
- **`POST /v1/admin/search-index/run`** is **Run Indexer Now**: Background Jobs' Run Now of `IndexerTask`, with its
  refusals (`409 refused`) and its record (`job.run-requested`, in the Monitoring area), answering the Indexer.
- **`POST /v1/admin/search-index/failed/{docNumber}/retry`** is **Try Again**: it indexes the document while the
  request waits and answers `IndexRetry`, `outcome` `indexed` or `failed` with the `reason`, `200` either way, then
  writes the History tab's row as the caller. It follows LogicalDOC's file patterns (`index.includes`,
  `index.excludes` and their `.metadata` pair) as LogicalDOC's save of a document does: a document they have indexed
  by its properties alone is indexed so, its file never read, and one they leave out is set to Skip, answered
  `failed` with the reason "The server's settings leave this kind of file out of the index, so it's set to Skip.".
  With LogicalDOC's `index.skiponerror` on, a document that fails again is set to Skip, as the Indexer sets it. A
  failure after which the document was indexed meanwhile, as by the Indexer, is answered `indexed`, with nothing
  written over that. **`/skip`** sets the document to Skip and answers `204`. A doc # no live
  document of the caller's tenant has is `404`, and a document that isn't among those that couldn't be indexed is
  `409 refused`, "This document is no longer waiting after an error.". When the storage that keeps the document's
  file can't be reached, Try Again is `503 storage-unreachable`, as the public API answers it, its `detail` naming the
  Store, the one admin route that answers that problem, whatever `index.ignorecontenterror` says, as the file's text
  is read before LogicalDOC's index; and when the index can't be written (an index fault, and the
  index doesn't answer a write check), it's `409 refused`, "The search index can't be written just now. Try again
  later.". Either way nothing is written, set to Skip, counted or recorded, and the document stays as it was. Any other
  failure is the document's own, `failed`, never a `500`.
- **`POST /v1/admin/search-index/unreadable/{docNumber}/retry`** is **Try Again** on Text Couldn't Be Read: it reads the
  file again and indexes the document while the request waits, answering `TextRetry`, `outcome` `read`, `unreadable`
  with the reader's new `reason`, or `failed` when the index couldn't take it, with why, `200` whichever way, and for
  `read` and `unreadable` writes the History tab's `indexed` row as the caller. A document that isn't among those whose
  text couldn't be read is `409 refused`, "This document's text has been read since, or it's no longer indexed.", and
  the `404`, `503 storage-unreachable` and index's `409` are Couldn't Be Indexed's Try Again's. It follows the file
  rules as they are now: a kind they index by its properties alone is indexed so and answers `read`, and one they leave
  out is `409 refused`, "The server's settings now leave this kind of file out of the index, so its text isn't read
  again.", with nothing read, written or recorded.
- **`POST /v1/admin/reindex/preview`** takes the body `POST /v1/admin/reindex` takes (`ReindexScope`), checks it as
  that route does, and changes nothing. It answers `ReindexPreview`: the `name` the reindex would have, as
  `Matter 1001.1 Charter Dispute`, `Folder Pleadings in 1001.1 Charter Dispute`, `Store Client Work`,
  `412 Documents` or `Everything`; `count`, the documents it would try; `skipped`, those of its scope it would leave
  out (shortcuts, and documents set to Skip, archived or being changed); `estimateSeconds`; for `documents`, each doc
  # given, once, in the order given (`ReindexMatch`: `found`, `left-out` or `not-found`, with the document); and
  `refusal`, the sentence a start would be refused with now, or null.
- **`POST /v1/admin/reindex`** starts a reindex and answers `201` with it (`ReindexJob`), its address in `Location`.
  `ReindexScope` is `{ "kind", "targetId", "docNumbers", "emptyFirst" }`: `kind` is `documents` (with `docNumbers`,
  doc #s), `folder` (a folder's id), `matter` (the matter's id, not its folder's), `store` (the Store's folder id) or
  `everything`, and `emptyFirst`, for `everything` alone, empties the index as its run begins. A member for another
  kind, a doc # that isn't a whole number from 0 up, more than 10,000 numbers, and an `emptyFirst` that isn't a
  boolean, null included, are `400`; a target that isn't live is `404`; `kind` missing (`required`) or not one of the
  five (`invalid`), a missing target or empty `docNumbers` (`required`), more than 1,000 different doc #s
  (`too-many`), and `emptyFirst` off `everything` (`invalid`) are `422 validation`; and `409 refused` is "There's
  nothing here to reindex." for a scope with nothing to try and "This is already being reindexed." for a folder,
  matter, Store or everything a waiting or running reindex covers already, never for `documents`. The documents it
  tries are fixed as it's started, and each is indexed as the file patterns have it at its turn, as Try Again does,
  one they leave out skipped and set to Skip. A document it can't index waits again as it was tried, or is set to
  Skip where `index.skiponerror` is on, as Try Again does, unless it was indexed since the try began, when it counts
  as done; one whose save collides with another write is tried once more at its batch's end. A batch is stalled for
  the index when a document in it met an index fault and the index doesn't answer a write check, whatever was indexed
  beside it. `emptyFirst` marks the documents to index as the patterns have them, then empties the index and counts
  it, and waits, as for an index that can't be written, while it isn't empty.
- **`GET /v1/admin/reindex`** is a page of the reindexes, newest first, and with `active=true` only those waiting or
  running. **`GET /v1/admin/reindex/{id}`** is one. A `ReindexJob` has its `state` (`waiting`, `running`, `done` or
  `cancelled`), `cancelling` for a running one asked to stop, `total`, `done`, `failed` and `skipped` (which add up to
  `total` once it's `done`), `unreachable`, the part of `skipped` whose storage couldn't be reached, `leftOut`,
  `created`, `started` and `ended`, `stalledSince` while the index can't be written, `failingSince` while the worker
  itself fails at each try (kept in memory, so null after a restart), `startedBy` and `estimateSecondsLeft`, null while
  either is set.
- **`DELETE /v1/admin/reindex/{id}`** cancels a reindex: one waiting at once, one running at the end of the batch it's
  indexing, answering it `running` with `cancelling` meanwhile. A second cancel is answered as it is. One that has
  ended is `409 refused`, "This reindex has ended.", and an id no reindex of the caller's tenant has is `404`.
- **What's recorded:** `reindex.started` in the start's transaction, aimed at the matter, folder or Store by its id,
  or at `documents` or `everything` with none, named by the reindex's name, with `kind`, `documents` (its total) and
  `emptyFirst`; `reindex.cancelled`, `index.retried` (with its `outcome`), `index.reread` (with its `outcome`) and
  `index.skipped` straight after each, the last three aimed at the document, named as `# 10412 Witness Statement.pdf`. The Dashboard's index counts, and so
  the Admin app's left pane, follow Try Again, Skip and a reindex's end at their next read.

## Healdan's Own Client

The Healdan Helper, which brings Healdan into LibreOffice, is a client of this API, and uses most of what's above:
device sign-ins, the windows' lists and searches, filing, device check-outs, and saves with `ifVersion`, `ifHeld`
and `saveId`. It too refuses a plain `http://` server other than `localhost`. [Desktop Clients](../desktop-clients/)
describes it, and its tests fail when it calls a route or reads a field the description file doesn't have.

## Trying It

- **A stack to try it on.** A throwaway stack with the smoke overlay has a matter to file into: see
  [Running a Development Stack](../development-stack/#a-matter-to-upload-into). Open `/api/docs/` on it.
- **A worked example.** `docker/tests/test-api.sh` runs a client's whole flow with `curl`: sign in, find a
  matter, file a `.docx`, check it out, save twice, download two of its versions, and sign out. It checks that
  WebDAV, CMIS and LogicalDOC's web services answer `404`, signed out and signed in first, and to the token later.
  It also covers M3's additions: searching inside a folder, creating a folder, favorites, a stamped `.docx`, a second
  device, moving a check-out, `ifVersion` and `saveId`, and the `#1234 v2.1` lookup. The smoke test runs it.

## LogicalDOC's Web Services and API Keys

LogicalDOC's web services are gone. Every address under `/services`, its REST services under `/services/rest/` and
its SOAP services among them, answers `404`, as do WebDAV's under `/webdav` and CMIS's under `/service/cmis`, signed
in or not and whatever `context.properties` says (see the Admin Guide's
[WebDAV, CMIS and Web Services](../../admin/system/webdav-cmis-and-web-services/)). A client written for them uses
`/api` instead.

LogicalDOC's API keys are gone too. A key starts `ld-`, and LogicalDOC took one as the `X-API-KEY` header or as the
secret key of its sign-in form (`j_secretkey` or `key`), with no password. Healdan refuses every one at sign-in, on
every route and for every account, without counting it against the address (`HealdanThrottle`, in `logicaldoc-core`),
and the `remove-apikeys` seed step deleted the keys there were.

**A device token isn't LogicalDOC's to take.** It works only under `/api`. LogicalDOC's own addresses refuse it
however it's sent: as `X-API-KEY`, as the secret key of LogicalDOC's sign-in form, or as the password or key of a
Basic sign-in. Still, guard a token as you would the password: until it's revoked, it signs in to the API as you.
