---
title: Passwords and Sessions
weight: 2
---

**Passwords and Sessions**, under **Settings** in the Admin app's left pane, at `/admin/settings/access`, holds the
rules for a Healdan password and how long people and their devices stay signed in. Save, Discard, the Audit Trail's
row and what happens when two administrators save are as every Settings page has them: see
[How a Settings Page Works](../#how-a-settings-page-works). Each change applies from the save, with no restart.
This page also says how [device sign-ins](#device-sign-ins) work, and the
[sign-in throttle](#the-sign-in-throttle), which limits wrong passwords and has no screen.

An account that [signs in through a provider](../../sign-in/) has no Healdan password, so the password rules don't
apply to it; its provider's do.

## Passwords

| Setting | What it does |
|---|---|
| **Minimum Length** | the fewest characters a new password may have, from 8 to 64. 8 to begin with |
| **Must Include** | **Upper Case**, **Lower Case**, **A Digit** and **A Symbol**, each on or off. On means a new password needs at least one. LogicalDOC's own rule can ask for more than one, and as shipped it asks for two capital and two small letters: a number like that is kept while its switch stays on, and goes when you turn it off |
| **Passwords Expire After** | how many days a password lasts before its owner must choose a new one at sign-in, at most 3,650. 0 means never. 90 to begin with |
| **Refuse a Password Used Before** | on, a new password can't be one of the person's last 3 (or as many as LogicalDOC's own setting already held). On to begin with |
| **Offer Forgot Your Password?** | shows **Forgot Your Password?** on the sign-in page, which emails a link to choose a new password. It needs outgoing email: the hint under it says whether that's set up, with **Set Up Email**, which opens [Email](../email/), when it isn't. It needs Healdan's public address too (see the Install manual's [Configuration](../../../install/configuration/#forgot-your-password)). On to begin with |

The rules apply to each new password a person chooses, at **Choose a New Password** after a reset, with **Change
Password…** or through **Forgot Your Password?**. A password someone already has stays usable, unless LogicalDOC's check at sign-in is on, which isn't shown here and is off as Healdan ships. While
it's on, people whose password no longer meets the rules must choose a new one at their next sign-in, and the page says
so above **Save** when a change makes a rule stricter: "People whose password no longer meets these rules will be asked
to choose a new one at their next sign-in."

LogicalDOC's other password rules, at most so many characters in a row such as `abcd` or `1234`, and no character used
more than so many times, aren't shown, and keep their values. So does its setting that disables an account nobody has
used for a while, which isn't shown because it would count only browser sign-ins and could disable `admin` in a firm
that signs in through a provider. As shipped, LogicalDOC refuses a password that uses any one character more than
three times, which a long passphrase can meet.

## Sessions and Devices

| Setting | What it does |
|---|---|
| **Sign Out a Browser Left Idle After** | how many minutes of doing nothing sign someone out of the User app and the Admin app, 5 or more. 30 to begin with. An install where LogicalDOC's value was 0, which signs nobody out, shows 0 with "While this is 0 nobody is signed out. Enter 5 minutes or more.", and the page saves once it's 5 or more |
| **A Device's Sign-In Expires When Unused For** | how many days a device signed in through Healdan's [API](../../../developer/api/), such as the Healdan Helper, stays signed in without being used, from 1 to 3,650. 30 to begin with. A change applies to every device at once |
| **A Device's Sign-In Lasts at Most** | how many days a device's sign-in lasts however often it's used, from 1 to 3,650, and no less than the days unused above. 365 to begin with. Lowering it shortens the sign-ins that already outlast the new maximum, at once: their devices have to sign in again |
| **Check a Provider Sign-In Again Every** | how many minutes a helper signed in through a sign-in provider goes before Healdan checks back with the provider that the person may still sign in, 1 or more. 480, eight hours, to begin with. See [Sign-In](../../sign-in/) |
| **Other Sites Allowed to Call the API** | the addresses, other than Healdan's own, whose pages may call the API, one a line, such as `https://intranet.firm.example`: scheme, host and an optional port, with no path and no `*`. Empty, which means none, to begin with, which is right unless an add-in is served from another address |

A device's sign-in is also signed out by **Sign Out Everywhere**, **Reset Password** and **Disable** on a person's page:
see [Device Sign-Ins](#device-sign-ins).

## Device Sign-Ins

A device that signs in through the API, such as Healdan Helper on a Mac, keeps a token instead of the password.
(The Office add-ins and the LibreOffice extension hold no token: they work through the helper.) The token works
only in the API: LogicalDOC's own addresses refuse it. A device can hand its sign-in, through the API, to a page of
Healdan's under `/helper/`, without giving the page the token: that page's session may do only what the token may,
so it can't reach the Admin app or change the password, and revoking the token closes it. A person's own
**Signed-in Devices**, in their menu in the User app, lists their sign-ins and revokes each one. An administrator
sees the same list on the person's page in the Admin app, under **Users**, and revokes any of them with **Revoke**:
see [Devices](../../users-and-groups/#devices). How long a device's sign-in lasts, unused and at most, is set in
[Sessions and Devices](#sessions-and-devices), above.

To sign out every device a person has signed in on, use **Sign Out Everywhere** on their page, which also closes
every session they opened: see [Sign Out Everywhere](../../users-and-groups/#sign-out-everywhere). **Reset Password**
and **Disable** there sign them out everywhere too. A new password set any other way signs out every device too.
Deleting a person stops their devices at once too.

**A lost device.** If the person can still sign in, they can revoke its row in their **Signed-in Devices**, or you can
revoke it on their page, which signs out that device alone. Otherwise, or to be sure, use **Sign Out Everywhere** on
their page, which signs out every device and closes every session they opened, and leaves their password as it is. If
whoever has the device may also know the password, use **Reset Password** instead, which does the same and gives them a
temporary one.

An account that [signs in through a provider](../../sign-in/) has no password in Healdan, so **Reset Password** is
refused for it: use **Sign Out Everywhere**.

## The Sign-In Throttle

Healdan limits wrong passwords on every way into it: the web page and the API.

- **Five wrong passwords in a row for one username** block that username for 15 minutes, wherever the attempts
  come from.
- **Twenty failed sign-ins in a row from one network address** block that address for 15 minutes, for every
  username.
- **A block lifts by itself** 15 minutes after the last failed attempt. Attempts during a block aren't counted, so
  they don't make it longer. A successful sign-in with the password clears the count for its username and its
  address.
- **A password that has to change counts as right when it is.** After you set someone's password, or once a password
  has expired, signing in with it asks for a new one. Typed right, that clears the count as a successful sign-in does.
  Typed wrong, it counts like any other wrong password.
- **A new password lifts its username's block.** When an account gets a new password, by the Admin app's
  **Reset Password**, the person's own **Change Password…** in the apps, or
  **Forgot Your Password?**, its username's count is cleared, and a block it's in lifts at once. The wrong passwords
  were for a password the account no longer has. The address's count stays, as the address may be shared.
- **An administrator can lift a username's block.** In the Admin app, a person whose username is blocked shows
  **Blocked** under **Users**, and their page says when the block ends. **Clear Sign-In Block**, on their page,
  clears their username's count, so they can sign in again at once, and leaves the address's. See
  [Clear Sign-In Block](../../users-and-groups/#clear-sign-in-block).
- **The account is never disabled,** so nobody has to unlock it.
- **People see** "Too many failed sign-ins. Try again in 15 minutes." on the sign-in page, for a blocked username or
  a blocked address alike. The API answers `429 too-many-attempts`.
- **Alerts.** When a username or an address gets blocked, the users in `throttle.alert.recipients`
  (`admin` to begin with) each get one email about it. The email is the only notice: it needs
  [outgoing email](../../system/outgoing-email/) set up, and each recipient's account needs an email address.
  `admin` comes with LogicalDOC's placeholder, `admin@admin.net`, which Healdan counts as no address here, so give
  `admin` a real one, or name people who have one. A recipient without one is skipped, and the log's warning names
  them. Attempts during the block don't send more.
- **`admin` and the server's own address.** The throttle never blocks the `admin` account signing in from
  `127.0.0.1` or `::1`. Only a request from inside the app's container comes from that address, and Healdan believes
  a forwarded `127.0.0.1` only from a proxy it trusts. Give `admin` a long password that isn't used anywhere else
  all the same.

Behind a reverse proxy, Healdan has to see each person's own address. See
[Reverse Proxy](../../../install/reverse-proxy/#the-sign-in-throttle-behind-a-proxy), which says which proxies
Healdan trusts and how to set yours.

### Changing the Limits

The throttle has no screen in Healdan. Its settings are in the configuration volume's `context.properties`. While
the app runs, a settings screen that saves rewrites the whole file from what the app read when it started, and your
change would be lost. So stop the app first, and start it again afterwards. From the folder with Healdan's
`compose.yaml`:

```bash
docker compose stop app
docker run --rm -it -v logicaldoc_logicaldoc-conf:/conf busybox vi /conf/context.properties
docker compose start app
```

In `vi`, find a setting with `/` and its name, press `i` to edit, then `Esc` and `:wq` to save and quit. The app
writes each setting as `name=value`. [Configuration](../../../install/configuration/#settings-without-a-screen) says
more about editing the file.

| Setting | Healdan's value | What it does |
|---|---|---|
| `throttle.enabled` | `true` | turns the throttle on or off |
| `throttle.username.max` | `5` | wrong passwords in a row that block a username |
| `throttle.username.wait` | `15` | minutes a username stays blocked |
| `throttle.ip.max` | `20` | failed sign-ins in a row that block an address |
| `throttle.ip.wait` | `15` | minutes an address stays blocked |
| `throttle.username.disableuser` | `false` | `true` would also disable the account when its username is blocked, so it stays shut until an admin enables it. Leave it `false` |
| `throttle.alert.recipients` | `admin` | the usernames alerted, separated by commas without spaces |

LogicalDOC ships the throttle switched off. Healdan sets the first six once per install, so values you change
afterwards stay.
