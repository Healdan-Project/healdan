---
title: Passwords and Sessions
weight: 2
---

**Passwords and Sessions**, under **Settings** in the Admin app's left pane, at `/admin/settings/access`, holds the
rules for a Healdan password and how long people and their devices stay signed in. Save, Discard, the Audit Trail's
row and what happens when two administrators save are as every Settings page has them: see
[How a Settings Page Works](../#how-a-settings-page-works). Each change applies from the save, with no restart.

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
more than so many times, aren't shown, and keep their values. As shipped, LogicalDOC also refuses a password that uses
any one character more than three times, which a long passphrase can meet. So does its setting that disables an account nobody has
used for a while, which isn't shown because it would count only browser sign-ins and could disable `admin` in a firm
that signs in through a provider.

## Sessions and Devices

| Setting | What it does |
|---|---|
| **Sign Out a Browser Left Idle After** | how many minutes of doing nothing sign someone out of the User app, the Admin app and the Classic Interface, 5 or more. 30 to begin with. An install where LogicalDOC's value was 0, which signs nobody out, shows 0 with "While this is 0 nobody is signed out. Enter 5 minutes or more.", and the page saves once it's 5 or more |
| **A Device's Sign-In Expires When Unused For** | how many days a device signed in through Healdan's [API](../../../developer/api/), such as the Healdan Helper, stays signed in without being used, from 1 to 3,650. 30 to begin with. A change applies to every device at once |
| **A Device's Sign-In Lasts at Most** | how many days a device's sign-in lasts however often it's used, from 1 to 3,650, and no less than the days unused above. 365 to begin with. Lowering it shortens the sign-ins that already outlast the new maximum, at once: their devices have to sign in again |
| **Check a Provider Sign-In Again Every** | how many minutes a helper signed in through a sign-in provider goes before Healdan checks back with the provider that the person may still sign in, 1 or more. 480, eight hours, to begin with. See [Sign-In](../../sign-in/) |
| **Other Sites Allowed to Call the API** | the addresses, other than Healdan's own, whose pages may call the API, one a line, such as `https://intranet.firm.example`: scheme, host and an optional port, with no path and no `*`. Empty, which means none, to begin with, which is right unless an add-in is served from another address |

A device's sign-in is also signed out by **Sign Out Everywhere**, **Reset Password** and **Disable** on a person's page:
see [Device Sign-Ins](../../healdan-settings/#device-sign-ins).
