# The Classic Interface's must-fix items: design

- **Date:** 2026-12-06
- **Status:** decided with the owner on 2026-12-06, from Healdan-Project/healdan#345's "Must fix before the cut" list,
  read-only counts on the owner's server and the mockup in
  [`2026-12-06-classic-must-fix-mockups/`](2026-12-06-classic-must-fix-mockups/README.md). Built in one pull request.

**(owner)** marks what the owner decided, and **(call)** marks Claude's proposal. Where the mockup and this document
differ, this document wins.

## 1. Why

The Classic Interface (LogicalDOC's GWT UI at `/frontend.jsp`) is to close to everyone but administrators. Before it
does, the User app has to cover what a non-admin still needs there, and nothing a non-admin reaches may lead into it.
Issue #345 lists the gaps. This change takes its "Must fix" items, but the block itself, which needs its own design
(how it's enforced, and what it must leave working).

On the owner's server (2026-12-06, 56 live documents, five people): no document locked or password-protected, no
notes, two `attachment` links, one document with permissions of its own, no messages, and three non-admins in
LogicalDOC's `author` group.

## 2. Decisions

| # | Question | Decision |
|---|---|---|
| D1 | Password-protected documents: drop them, or ask for the password in the app? | **(owner)** Drop them. Healdan refuses giving a document a password, on every route. One that has one keeps it until it's removed; none has one on the owner's server. |
| D2 | Old links to a document (Classic Permalinks, `/frontend.jsp?docId=`, the Outlook pane's link to a copy): where do they land? | **(owner)** In the User app, for everyone, administrators too. |
| D3 | What does the app's page at an address that isn't secure offer, as its only way on was the Classic Interface? | **(owner)** The secure address, when Healdan has one over `https://`; otherwise it says to ask the administrator. The Classic Interface stays as a small link, for administrators. |
| D4 | Change Password: build as drawn, or a mockup first? | **(owner)** A mockup first. Reviewed on 2026-12-06. |
| D5 | Where does Unlock go? | **(owner)** Inside the Lock Info card, as its action is about what the card shows. **(call)** Check-Out Info's buttons move inside its card too, to match. |
| D6 | Release | **(owner)** Release always asks first, warning that changes to the document not yet saved back to Healdan would be lost: someone who works on a checked-out document for a long while and releases it before saving would have trouble getting it back into Healdan. |
| D7 | Who can unlock | **(call)** The person who locked it, at once, and an administrator, any lock, after a question; as the API already allows (`DELETE /v1/documents/{n}/checkout`). |
| D8 | What Change Password signs out | **(call)** Every device token (as on every route, `TokenUserListener`) and every other open session of the account. The page that changed it stays signed in. |
| D9 | A wrong current password | **(call)** Counts as a failed sign-in, so a session someone else has open can't be used to guess the password. |

## 3. Old Links (D2)

A Healdan filter, in front of LogicalDOC's `DisplayServlet` and `/frontend.jsp`, sends a link that names a document
(`docId`) to `/app/doc/<doc #>` when the person can read it, and anything else it names (missing, deleted, unreadable,
outside the Stores, without a doc #) to `/app/not-found`, the app's "Not found, or you can't see it." A folder
(`folderId`) goes to `/app/folders/<id>`, where the app checks it. A link without either passes through. No upstream
file changes. `GET /v1/emails` gives a copy's `address` as `<public address>/app/doc/<doc #>`.

## 4. Change Password (D4, D8, D9)

**Change Password…** is in the shared person menu (`@healdan/shell`), so both apps have it, hidden for an account that
signs in through a provider (`UserView.hasPassword`). The dialog takes the current password and the new one twice, and
says the Healdan Helper and other devices will ask for the new password. The route, `POST /v1/me/password`, works on
the web session only, and checks in the contract's order: provider account or a session opened as another account
(`409`), empty fields (`422 required`), the throttle (`429`), the current password (`422 wrong`, counted), the
install's rules (`422 weak`, a sentence each) and its history (`422 used-before`).

## 5. Unlock and Release (D5, D6, D7)

Lock Info's **Unlock** (the person's own lock) or **Unlock…** (an administrator, anyone's lock, after a question) sits
inside its card, and the row's menu and the toolbar's More menu offer the same. Check-Out Info's **Check In** and
**Release…** sit inside its card. Every Release asks first: the existing warning for a check-out another computer
holds, and a shorter one for those the web page holds, saying that changes to the person's copy not checked in would
be lost and that they can still upload their copy as a new version.

## 6. The Page at an Address That Isn't Secure (D3)

`GET /v1/server` gives `secureAddress`: the public address, or the request's own, when it starts with `https://`. The
page asks it (a public route, which needs no session) and offers **Open the Secure Address**, which opens the same page
there; without one, it asks the person to get the secure address from their administrator.

## 7. Upstream Edits

None. `HealdanThrottle.account`, made public for the route, is Healdan's own file in `logicaldoc-core`.

## 8. Not in This Change

- The block itself, and Start In sending a non-admin to the app: a design of their own (#345's "Open before a design").
- #345's "Should add" items (copying, links, notes, restoring a version, ZIP downloads, document permissions, messages).
