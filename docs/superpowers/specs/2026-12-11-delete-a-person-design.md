# Deleting a person in the Admin app: design

- **Date:** 2026-12-11
- **Status:** decided with the owner on 2026-12-11, for Healdan-Project/healdan#340. Built in one pull request.

**(owner)** marks what the owner decided, and **(call)** marks Claude's proposal. The mockup is in
[`2026-12-11-delete-a-person-mockups/`](2026-12-11-delete-a-person-mockups/README.md); where it and this document
differ, this document wins.

## 1. Why

The Admin app can disable a person but not delete one, so deleting someone is possible only in the Classic Interface,
which is leaving the build. The Admin app spec (§2.2, decision log row 16) left Delete out on purpose, because
LogicalDOC's delete can't be undone from any screen. #340 reopened the question.

Disable doesn't cover two needs (owner):

- **Removing test and temporary accounts,** the main one. A disabled account stays in the Users list for good.
- **Reusing a username.** John Smith (`smithj`) retires, and three years later Jane Smith joins and needs `smithj`. A
  disabled account keeps its username, so New User refuses it, and so does a first sign-in through a provider that
  would make `smithj`.

Both work once the account is deleted. LogicalDOC's delete renames the account `smithj.42`, which frees the username,
and every record points at the account's id, not its username: LogicalDOC's history rows (`ld_history`,
`ld_user_history`) keep the id and the name and username the person had then, documents keep their creator's id and
name, a matter its owner's id, and the Admin app's record (`hd_admin_event`) the id and username. John's rows stay
"John Smith (smithj)" under his id, and Jane's are hers under another.

## 2. Decisions

| # | Question | Decision |
|---|---|---|
| D1 | Offer Delete at all? | **(owner)** Yes, in the Admin app, on a person's page. |
| D2 | Who can be deleted? | **(owner)** Only a disabled person. Disable is the step that can be undone, and Delete comes after it. **(call)** This also keeps out `admin`, yourself and the last enabled administrator, none of whom can be disabled; the server refuses them again anyway. |
| D3 | Guarding against a slip | **(owner)** A stronger warning than Disable's, and **Delete** stays off until the administrator types the person's username. **(call)** Exactly as stored, case included; the server checks it too, so the route can't skip it. |
| D4 | Can a deleted person be restored? | **(owner)** No. Delete is final. A restore couldn't bring back what LogicalDOC's delete removes (group memberships, the person's own group and every permission given to it), and the username may have been taken by then. |
| D5 | What they still hold | **(owner)** Delete handles it: their check-outs are released, and their live matters go to one new owner, chosen in the dialog. |
| D6 | A provider account | **(call)** The dialog warns that if the provider still lets them sign in, Healdan makes them a new, empty account at their next sign-in, so remove them at the provider first. Their link to the provider is closed. Healdan doesn't block the identity: a person rehired later couldn't sign in through the provider without another screen to lift the block. |
| D7 | Clean-up LogicalDOC's delete doesn't do | **(call)** Revoke their device tokens, mark their password-reset links used, close their provider link, clear the wrong passwords counted against their username (so the next account with it doesn't start blocked), and close their sessions after the commit. A disabled person has none of the tokens or sessions, so those two are backstops. |
| D8 | Finding a deleted person's history | **(call)** The Audit Trail's Person filter finds deleted people too, marked **Deleted**, as the Matters list's Owner filter marks a disabled owner, with the username they had rather than the `<username>.<id>` LogicalDOC renamed it to. Without it, their rows keep their name but nothing can list them. |

## 3. Approaches

- **Healdan's own Delete beside Disable (chosen, call).** A server action in `healdan-core`'s
  `admin.people.UserAdministration` checks everything, hands their matters over and releases their check-outs, calls
  LogicalDOC's `UserDAO.delete`, and then does Healdan's clean-up (D7). A route in `healdan-api` and a dialog in the
  Admin app sit on top. No upstream file is edited.
- **A hook in LogicalDOC's `HibernateUserDAO.delete`,** so the Classic Interface's Delete would clean up too. Rejected:
  an upstream edit, which every sync then carries, for a screen that's admins-only and leaving the build.
- **Healdan's own removal, without LogicalDOC's delete.** Rejected: it would copy what LogicalDOC's delete already
  does (the soft delete, the rename, the person's own group, memberships, API keys, impersonation rows, the history
  event) and drift from upstream.

## 4. What Delete Does

`UserAdministration.delete(userId, typedUsername, newOwnerId, actor)`, under `ADMIN_CHANGES` like Disable and Enable,
so a Delete and an Enable of one person take turns.

**Checks, in this order, each refusal changing nothing.** The people package's usual order (`admin/people/CLAUDE.md`)
holds: `ONLY_ADMINS` and `requireEnabledAdmin` (`YOUR_ACCOUNT_DISABLED`), then not a person (`404`, as for a deleted,
system or other tenant's account), then the fields (`422`, both at once), then the rules (`409`):

1. **The typed username** must equal the stored one exactly, or the field `username` is refused (`required` when
   blank, else `invalid`).
2. **Their live matters** (not deleted, not in the Trash: the person page's "Owner of 3 matters") need a new owner:
   none given is `newOwnerId` `required`; someone who isn't an enabled person of the tenant, or the person being
   deleted, is `invalid`. With no live matters, `newOwnerId` is ignored.
3. **The `admin` account** and **your own account** are refused, each with a sentence of its own. Neither can be
   disabled, so the dialog never offers them; these are backstops.
4. **An enabled account** is refused: "Disable this person before deleting them."
5. **The new owner on each matter:** the permission rules' check `MatterService` makes on an owner change (P2) is run
   for every matter before anything changes. A failure is refused with the matter's number and name and the rule's
   sentence.

The person's page reads the rules' sentence beforehand as `refusals.delete`, as it does Disable's.

**Then the changes, in one transaction (call):**

1. Each live matter's owner becomes the new owner through `MatterService.update`, keeping its name and description.
   That moves the workspace's permission from the old owner's own group to the new one's, and records each matter's
   owner change as an Edit does.
2. Every document they hold, checked out or locked, is released as the public release route
   (`DELETE /v1/documents/{n}/checkout`) does for an administrator, device hold included, with the history's event
   under the administrator.
3. LogicalDOC's `UserDAO.delete`, with a `UserHistory` of `event.user.deleted`: the account is marked deleted and
   renamed `<username>.<id>`, its own group deleted, and its memberships, LogicalDOC API keys and impersonation rows
   removed.
4. Healdan's clean-up (D7): `ApiTokens.revokeAll`, their `hd_password_reset` rows marked used, their
   `hd_signin_identity` link closed (unlinked now, by the administrator), and the username's count in the sign-in
   throttle cleared.
5. `hd_admin_event` records `user.deleted` (area People, target kind `user`), with the username, the new owner and
   how many matters they took, and how many documents were released.

After the commit, `PersonSessions.closeAll`. If `MatterService.update` can't join the caller's transaction, the matters'
hand-over runs first, on its own, and the rest in one transaction after it: a failure then leaves a disabled account
whose matters have moved, which is harmless, and Delete can be pressed again. The builder records which it is here.

**What stays:** the account's row (deleted, renamed), its history, its name on documents, versions and matters in the
Trash, the Admin app's records, storage events and reindex jobs. Rows only the person used (LogicalDOC's bookmarks and
saved searches, dashlets) stay as LogicalDOC leaves them; nothing shows them. The email address stays on the deleted
row: linking by email and New User's checks read live accounts only (`findByWhere` adds `deleted = 0`), which the
builder confirms with a test.

## 5. The Route

`POST /v1/admin/users/{id}/delete`, body `{"username": "smithj", "newOwnerId": 12}` (`newOwnerId` optional), answering
`204` (call). Refusals as Disable's: `404`, `403`, the rules as `409` with their sentence, the fields as `422` with
`FieldError`s. For D8, `GET /v1/admin/users/deleted?q=` finds deleted people (20 at most, by name, as `PersonBrief`s
named with the username they had) and `GET /v1/admin/users/deleted/{id}` names one, for the Audit Trail's filter after
a reload. All three go into `openapi-admin.yaml`, and the Developer Guide's list of the Admin app's routes.

## 6. The Dialog

**Delete** shows on a disabled person's page only, beside **Enable**, in the danger style. A matter-owner picker is the
one Edit Matter uses, limited to enabled people other than this one. Its words name the person and avoid pronouns:

```
Delete John Smith?

This can't be undone. John Smith's account is removed, and the username
smithj is free for someone else. What they filed and did keeps their name.

  • Their 2 check-outs are released. Changes not yet saved back to
    Healdan are lost.
  • Their 3 matters need a new owner:  [ Pick a person      ▾ ]
  • John Smith signs in through Microsoft. If it still lets them sign in,
    Healdan makes them a new, empty account at their next sign-in.
    Remove them there first.

Type smithj to confirm:  [               ]

                                          [ Cancel ]  [ Delete ]
```

Each bullet shows only when it applies. **Delete** is off until the typed username matches exactly and, if they own
live matters, a new owner is chosen; a username that differs only in case says "Type it exactly as shown, small and
capital letters included." A refusal shows in the dialog, which stays open. After a delete the app goes to the Users
list with the toast "Deleted John Smith", as Disable's "Disabled John Smith".

## 7. Docs and Records

- The Admin Guide's Users and Groups page: a **Delete** section after Disable and Enable, **Delete** in the person
  page's list of actions, Delete's refusals in What Healdan Refuses, and "The Admin app never deletes an account"
  replaced by when to disable and when to delete.
- The Admin Guide's Audit Trail page: `user.deleted`, and the Person filter finding deleted people (D8).
- The Developer Guide's API page: the new route.
- The Admin app spec's §2.2 and decision log row 16: a note that Delete came later, with this spec.
- The roadmap's Admin app row: a sentence naming this spec and its pull request.
- `healdan-core`'s `admin/people/CLAUDE.md`: Delete's checks and order.

## 8. Tests

- `healdan-core`: each check refuses and changes nothing (enabled; `admin`; yourself; the username in another case;
  no new owner; a disabled, deleted or same new owner; a P2 failure naming the matter). A delete marks and renames the
  account, moves its live matters and their workspace permission, releases its check-outs and locks with their device
  holds, revokes its tokens, marks its reset links used, closes its provider link, clears its throttle count and
  records `user.deleted`. New User can then make `smithj` again, with a new id, and the Audit Trail by each id lists
  only that account's rows. A provider sign-in with the deleted account's identity makes a new account
  (`FakeProvider`). A Delete and an Enable of one person take turns (`whileLocked`).
- `healdan-api`: the route's answers against `openapi-admin.yaml`, and `RouteCoverageTest`.
- `healdan-web`: **Delete** only on a disabled person's page; off until the username is typed exactly and, with
  matters, a new owner chosen; the bullets that apply; a refusal kept in the dialog; the Users list after.

## 9. Not Doing

- **Restoring a deleted person** (D4).
- **Deleting their documents or matters.** What they filed stays, under their name; the Trash is for documents.
- **Erasing their name from records.** Their name stays on everything they did; a privacy erasure would be another
  design.
- **Deleting several people at once,** or anything at the provider.
- **Changing the Classic Interface's Delete,** which keeps LogicalDOC's behaviour until the Classic Interface leaves.

**Anti-goals:** an account deleted by a slip; anything John did shown as Jane's once she has `smithj`; a provider
account quietly coming back without the administrator having been told it could.
