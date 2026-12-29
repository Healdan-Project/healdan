---
title: Signed In
weight: 6
---

**Signed In**, under **Monitoring** in [the Admin app](../../the-admin-app/)'s left pane, at `/admin/signed-in`,
lists the sessions open now on this server, by person: each device's, such as the Healdan Helper on someone's computer
or an Office add-in, and every other session, a browser's above all, which the list calls **The browser**. **Sign Out**
ends one of them. System accounts' sessions aren't listed.

## The List

| Column | What it shows |
|---|---|
| Person | who it's signed in as, which opens their page. Your own session, the one you're using, says **You** after your name |
| Through | **The browser**, or the device, named as its sign-in is, such as "Healdan Helper on iMac" |
| Signed In | when the session began |
| Last Active | when it was last used |
| From | the address it signed in from |

Where Healdan doesn't know a time or an address, the column says **Not Known**. Click a column's heading to sort by
it, and again to reverse the order; **Signed In** and **Last Active** sort the newest first at their first click. The
list comes 100 rows at a time, the next as you scroll to its end, and the count beside the title, such as
"7 Sessions", is how many there are in all.

A person can have several rows: one for each browser they're signed in on, and one for each device session.

A device that hasn't been used for longer than the session time-out has no session open, so it isn't listed, though
its sign-in still works and opens a new session at its next call. To sign such a device out, use **Revoke** on the
person's page (see [Devices](../../users-and-groups/#devices)).

## Filters

The funnel at the right of the title's line opens the filters (see [Filters](../../the-admin-app/#filters)):

- **Person:** type part of a name or username, and choose the person.
- **Through:** **The Browser** or **A Device**; **Browser or Device** keeps both.

The page's address keeps the filters and the order. With nobody signed in the list
says "No session is open.", and with nothing matching the filters, "No session matches these filters."

## Sign Out

**Sign Out**, at the end of a row, asks first, then ends that one session. The person's other sessions stay open.

- **A browser's session**, after "Sign Ann Lee Out of the Browser?": that browser goes to the sign-in page at its next
  request, as when a session times out.
- **A device's session**, after "Sign Ann Lee Out of Healdan Helper on iMac?": the device's sign-in is revoked, as
  **Revoke** on the person's page does (see [Devices](../../users-and-groups/#devices)), so it's signed out at its next
  request and signs in again to go on. Otherwise it would open a new session at its next call.

Healdan then says "Signed Ann Lee out of the browser", or out of the device. If the session ended meanwhile, as when
it timed out or the person signed out, Healdan says "That session of Ann Lee's is no longer open." and reads the list
again. The server gives each session a new key when it restarts, so a list read before a restart says the same.

Your own session has no **Sign Out**: sign out from your menu instead. Another session of your own account, on
another browser or device, has one. To end all of a person's sessions and sign out every device at once, use
[Sign Out Everywhere](../../users-and-groups/#sign-out-everywhere) on their page, as the note under the list says.

Signing someone out doesn't stop them signing in again. To keep them out, [disable](../../users-and-groups/#disable-and-enable)
their account.

## Only This Server's Sessions

The list is the sessions this server holds in its memory. A restart ends them: people in a browser sign in again,
and a device still signed in opens a new session at its next call.

## What Healdan Records

Each Sign Out is recorded in the [Audit Trail](../audit-trail/), with who did it, when and from where, aimed at the
person signed out, with what they were signed in through and, for a device, its name. Opening the list records
nothing.

## When It Can't Be Read

If Healdan can't be read when the list asks again, as when you come back to its window, the list keeps what it showed,
with "Couldn't refresh this, so it shows what was read last." and **Try Again**.
