---
title: Sign-In
weight: 6
---

A sign-in provider is a service your firm already signs people in with, such as Microsoft Entra ID or Authentik. Once
one is set up and on, Healdan's sign-in page shows its button, and people sign in there rather than with a Healdan
password. Providers are set up in [the Admin app](../the-admin-app/): **Sign-In** is under **People** in its left
pane. Changes take effect at once, with no restart. If a change stops people signing in, `admin` signs in with its
password and puts it right: see [`admin`, the Emergency Account](#admin-the-emergency-account).

The Install manual's [Sign-In Providers](../../install/sign-in/) has what to plan for, and the steps at the provider
for Microsoft Entra ID, Authentik and others. Entra ID's is experimental, as it hasn't been tried against a real Entra
tenant yet.

## The List

**Sign-In**, at `/admin/sign-in`, lists the providers in the order of their buttons on the sign-in page.

| Column | What it shows |
|---|---|
| Button on the Sign-In Page | the button's words, such as **Sign In with Microsoft**, which open the provider's page |
| Kind | **Microsoft Entra ID**, **Authentik** or **Other**: the preset it was added from |
| Status | **Off**, or, while it's on, what the last [Check](#checking-a-provider) found: **On · Check Passed**, **On · Check Found Problems**, or **On · Not Checked** when nobody has checked it since its connection last changed |
| Linked People | how many people's accounts are linked to it |
| Last Checked | when the last Check ran, or **Never** |
| Order | **Move Up** and **Move Down** |

To change the order of the buttons, drag a row to its place, or use its **Move Up** and **Move Down**. Each move is
saved at once, and Healdan says where the button now is, such as "Sign In with Microsoft is now button 1 of 2 on the
sign-in page."

Below the list, **Signing In with a Password** holds two options, saved together with one **Save**:

- **The Password Link's Words:** the link under the providers' buttons that unfolds the password form, **Sign In with a
  Password** to begin with, at most 60 characters.
- **Email When admin Signs In with Its Password**, with **Who Gets It**: see
  [The `admin` Alert](#the-admin-alert).

**Discard Changes** puts them back as saved. Leaving the page with a change unsaved asks first.

## Adding a Provider

**Add Provider**, beside the title, asks for the provider's **Kind** and an **ID**:

- **Kind** is **Microsoft Entra ID**, **Authentik** or **Other**. It fills in the new provider's settings to suit it
  (see [The Presets](#the-presets)).
- **ID** is suggested from the kind, `entra` or `authentik`, with `-2` and so on when that's taken, and can be changed.
  It's lower-case letters, digits and hyphens, at most 32, and not `done`, `password` or `recheck`, which are
  Healdan's own. It's part of the redirect address you give the provider, so it can't change afterwards, and the
  dialog says so.

**Continue** opens the new provider's page, marked **Not Saved Yet**: nothing is kept until its first **Save**, which
adds it, off. Fill in its connection, save, run [Check](#checking-a-provider), map its groups, then **Turn On**.

## A Provider's Page

A provider's page has its button's words as its title, with **Sign-In** in the crumb above it, and **On** or **Off**
beside it. Its actions are:

- **Check:** see [Checking a Provider](#checking-a-provider).
- **Turn Off**, or **Turn On** for one that's off: see [Turning a Provider Off](#turning-a-provider-off).
- **Remove:** see [Taking a Provider Away](#taking-a-provider-away).

**Check**, **Turn On** and **Turn Off** use the saved settings, so they're greyed out while the page has a change
unsaved, and the page says to save or discard it first. Under the actions, the page says what the last Check found.

It has four tabs: **Details**, **Group Map**, **Linked People** and **Activity**, the map's rows and the people linked
counted in their tabs' names. The page's address keeps the tab. **Details** and **Group Map** are saved together, with
one **Save** under each, so a change on one tab waits while you work on the other; if either can't be saved, neither
is. Leaving the page with a change unsaved asks first. **Save** stays greyed out while the page finds something
Healdan would refuse, and says what above it, in Healdan's words.

### Details

**Connection:**

| Field | What it holds |
|---|---|
| Button's Words | the button's words on the sign-in page, such as **Sign In with Microsoft**. The page draws them as set |
| Issuer | the provider's issuer address, which starts `https://`: `https://login.microsoftonline.com/<tenant id>/v2.0` for Entra ID, or `https://<authentik>/application/o/<slug>/` for Authentik. It must match the address the provider gives for itself exactly, a slash at the end included |
| Client ID, Client Secret | from Healdan's registration at the provider. The secret is never shown again: its field is always empty, and says "Set. Leave empty to keep it." or "Not set". Type a new one to replace it, or leave it empty to keep the one stored. A secret has at most 1000 characters, fewer in a script that takes more than one byte a character |
| Redirect Address | the address to register at the provider: Healdan's public address, then `/api/signin/<id>/callback`. **Copy** copies it. Where Healdan has no public address set, it says the address is a guess from your browser's address: see [Checking a Provider](#checking-a-provider) |

**Who a Person Is:**

| Field | What it holds |
|---|---|
| Identity Claim | the claim that names the person, and never changes at the provider. It can't be one people can change at some providers, which would let one person take over another's account: `email`, `preferred_username`, `upn`, `unique_name`, `name` or `nickname`. Use `sub` or `oid` |
| Username Claim, Email Claim, Groups Claim | where the provider puts a new account's username, the person's email and their groups |
| Link to an Existing Account by Email | whether a first sign-in links to the account that has the person's email. See [Which Account a Sign-In Is](#which-account-a-sign-in-is) |

While anyone is linked to the provider, **Issuer** and **Identity Claim** are shown as text that can't change, and say
so: a link is the provider's id and the person's identity, so a new issuer or identity claim would hand the links to
whoever its identities are. Only a slash at the end of the issuer may change. Unlink everyone first.

If Healdan's secret key file is missing, **Save** asks before it makes a new key, which leaves every other provider's
secret, and each S3 storage backend's, to enter again: see the Install manual's
[Backup and Restore](../../install/backup-and-restore/#if-the-key-file-goes-missing).

### The Presets

| | Microsoft Entra ID | Authentik | Other |
|---|---|---|---|
| Button's Words | Sign In with Microsoft | Sign In with Authentik | Sign In |
| Identity Claim | `oid` | `sub` | `sub` |
| Username Claim | `preferred_username` | `preferred_username` | `preferred_username` |
| Email Claim | `email` | `email` | `email` |
| Groups Claim | `groups` (`roles` for app roles) | `groups` | `groups` |
| Link to an Existing Account by Email | on | off | off |

Entra ID's `oid` stays the same for a person even if the app registration is made again, where its `sub` would
change.

## Checking a Provider

**Check**, on a provider's page, tests the provider's saved settings, so save your changes first. It fetches what the
provider publishes about itself, and its keys, and confirms that:

- the issuer it gives is the one set, exactly;
- every address it gives starts `https://`;
- it signs with RSA or EC, and publishes a key to sign with;
- it takes a client secret at its token endpoint, as `client_secret_post` or `client_secret_basic`;
- it offers `offline_access`, without which Healdan can't [check back](#checking-back-with-the-provider) on a
  Healdan Helper's sign-in;
- a client ID is set, and a client secret Healdan can read;
- the provider takes the client ID and secret.

To test the client secret, Check sends the client ID and secret to the provider's token endpoint as a sign-in does,
with a code it makes up. A provider that takes them refuses only the code, with `invalid_grant`, and Check passes.
If it refuses the client instead, with `invalid_client`, or HTTP 401 with `unauthorized_client` or no error code,
Check says the provider refused the client secret: copy the secret from the provider again, check the client ID, and
save. Authentik answers the same when the redirect address isn't registered with it exactly. Any other answer, or
none, is a problem too, which says the secret wasn't tested, as is an answer from a provider that's down or busy
(HTTP 5xx or 429), whatever it says. Check sends the secret only where a sign-in would, so not when the issuer
doesn't match or an address isn't `https://`, nor while Healdan doesn't know its own address, as the redirect
address is then only a guess: put those right first.

Its answer shows at the top of the page: that the provider answered and Check found no problem, or each problem in a
sentence. The time and the outcome are kept, so the list's **Status** and **Last Checked**, and the page, show them
until the provider's issuer, client ID or secret next changes. Check doesn't sign anyone in: try a sign-in through the
button with a test person, which also tests the group map.

When Healdan can't fetch what a provider publishes, as when it's down, it doesn't ask again for 30 seconds:
sign-ins through it fail at once meanwhile, and Check shows the same failure. Saving the provider asks again at
once.

If Healdan doesn't know its own address, the first problem says so, and the redirect address is only a guess from
the address you're using. Until `LOGICALDOC_PUBLIC_URL` is set to the server's `https://` address, a sign-in
through a provider works only on a page reached over `https://`, at the address it was reached at: see
[Configuration](../../install/configuration/).

## The Group Map and Its Gate

The **Group Map** tab maps the provider's groups to Healdan's, in rows of **Provider Group** and **Healdan Group**.
It says its two rules in words above them. **Add a Row** adds one: type the provider group, and find the Healdan group
by its name. **Remove** takes a row out. Save to keep them.

- **A provider group** is a value the groups claim carries: an Entra ID group's object id, or an app role with the
  Groups Claim set to `roles`, or an Authentik group's name.
- **The map is the gate.** A sign-in whose provider groups map to no Healdan group is refused, and nothing is made or
  linked. The person is told their account doesn't give them access to Healdan. So the map is also the list of who
  may sign in. A linked account refused like this is also taken out of every mapped group.
- **Each sign-in syncs the groups.** For each Healdan group in the map, the person is put in it when one of their
  provider groups maps to it, and taken out when none does. Groups outside the map, Everyone and the person's
  personal group are left alone, so groups you give someone by hand stay. A group in the map is the provider's to
  decide: given by hand to a linked account, it goes at their next sign-in unless one of their provider groups maps
  to it. So map groups you don't also give by hand, rather than one such as `author` that you do.
- **One provider group can map to several Healdan groups,** and several provider groups to one.
- **Any group can be mapped, `admin` included.** An admin skips every permission check, so see
  [Day-to-Day Accounts Shouldn't Be Admins](../users-and-groups/#day-to-day-accounts-shouldnt-be-admins) first. A
  personal group can't be mapped, and the search doesn't offer one.
- **Renaming a Healdan group keeps its rows.** A deleted group's rows are ignored, say so, and go at the next save.
- **A mapped group's page says so.** Its page under **Groups** names the providers whose map names it, and it can't
  be deleted while one does: see
  [A Group a Sign-In Provider Maps](../users-and-groups/#a-group-a-sign-in-provider-maps).

## Which Account a Sign-In Is

When someone signs in through a provider, Healdan finds their account in this order:

1. **The account already linked** to that person at that provider.
2. **The gate.** Their provider groups must map to a Healdan group, or the sign-in is refused.
3. **Link by email,** when **Link to an Existing Account by Email** is on. The provider's email for the person must
   match exactly one account's email, ignoring case. That account must not be `admin`, a system account or already
   linked, and must be enabled and not expired. It's then linked. An email that matches an account that can't be
   linked, or more than one account, is refused, rather than make a second account with the same email.
4. **Otherwise, a new account,** with the provider's username, first name, last name and email, the server's default
   language, and the groups the map gives. A username that's taken, is `admin`, or has a `>` in it is refused.

Linking by email is on in the Entra ID preset, where the tenant's admins set people's emails, and off in
Authentik's, where by default people can't change their own, though an older instance, or one an administrator has
changed, may allow it. Turn it on only where people can't: a person who can change their email at the provider could
be linked to whichever account has the email they type.

At every sign-in, the account's names and email follow the provider's. Its username never changes.

**Users** shows the provider a linked account signs in with, and its page adjusts it as any other person's: see [Users
and Groups](../users-and-groups/). To have an account ready before someone's first sign-in, make it with **New User**:
see [Adding Someone Before Their First Provider
Sign-In](../users-and-groups/#adding-someone-before-their-first-provider-sign-in).

## What Linking Changes

Linking an account, or making one, turns it into a provider account:

- **It has no password.** Healdan removes it, and refuses to store one by any route: Change Password, **Lost your
  password?**, the user editor, the Admin app's **Reset Password** and LogicalDOC's web services. So no password
  signs it in: not the sign-in page's form, WebDAV, CMIS or the web services. See
  [Known Limitations](../../install/known-limitations/).
- **Its LogicalDOC API keys are deleted,** as a key would let it in without the provider. A key made afterwards,
  under the person icon's **Security → API Keys**, never signs in.
- **Its open sessions are closed,** in the web page, WebDAV, CMIS and the web services, however they were opened:
  with its password, with its keys, or by another account's key impersonating it. So are those its person opened in
  another account's name, as an allowed impersonator. Only the sign-in through the provider that linked it stays
  signed in.
- **Its Healdan Helpers signed in with the old password are signed out,** and ask the person to sign in again,
  through the provider.
- **Everything else stays:** its user id, and with it its documents, check-outs, history, My Matters, favourites
  and grants.

## Linked People

The **Linked People** tab lists the people linked to the provider, 100 at a time: each one's **Name**, which opens
their page, **Username**, **Linked By** (**Email**, or **New Account** for one the provider's sign-in made),
**Linked**, when, and **Last Sign-In** through the provider. **Filter by Name or Username** narrows the list.

- **Unlink…**, on a row, unlinks that person: see [Unlinking](#unlinking).
- **Unlink Everyone…**, above the list, unlinks everyone linked to the provider, after a question that says how many
  people will sign in with a password from now on.

## Unlinking

A person is unlinked from **Unlink…** on the provider's **Linked People** tab, or from their own page under **Users**,
whose **Unlink from Authentik…** (with the provider's name) stands where **Reset Password** is for a password account
(see [A Person's Page](../users-and-groups/#a-persons-page)). It asks first, "Unlink Ann Lee from Authentik?", and
says what happens: they sign in with a password from now on; Healdan emails a temporary password to their address,
signs out the devices they use and removes their API keys; and their documents and groups stay as they are.

Unlinking an account:

- **keeps the account** and its user id, so it keeps its documents, check-outs, history, My Matters, favourites,
  grants and groups. Its groups are managed in Healdan from then on;
- **gives it a random temporary password,** which the person changes when they next sign in. Healdan emails it to
  them when [outgoing email is set up](../system/outgoing-email/#when-email-counts-as-set-up) and the account has an
  email address, and says so. Otherwise, or if the email can't be sent or the mail server doesn't take it within 15
  seconds, the dialog shows it once, for you to pass on, and only **Done** closes it: nothing shows it again.
  **Unlink Everyone…** lists each password it couldn't email, with its person, and says how many were emailed. You can
  give an unlinked account a new temporary password later with **Reset Password** on its page;
- **signs out its Healdan Helpers,** and deletes its LogicalDOC API keys;
- **keeps the link as a record,** marked unlinked, with when and by whom.

If the person signs in through the provider again while it's on, the account is linked again by the usual rules,
and its password is removed again.

## Turning a Provider Off

**Turn Off**, on the provider's page, turns it off. With people linked to it, it asks first, saying how many can't
sign in through it while it's off, and that nobody is unlinked. It always works, even for a provider whose saved
settings Healdan would no longer take, such as a plain `http://` issuer once Healdan no longer allows one; **Turn On**
checks them again, as **Save** does. While it's off:

- its button leaves the sign-in page, and the Healdan Helper stops offering it, so its linked people can't sign in;
- Healdan stops contacting the provider;
- nothing is unlinked, so **Turn On** lets everyone back in as before;
- Healdan Helpers already signed in through it keep working, within the
  [device sign-in](../healdan-settings/#device-sign-ins) limits, and web page sessions already open last until
  they've been idle for 30 minutes.

## Taking a Provider Away

1. **Turn it off,** so nobody new signs in through it.
2. **Unlink Everyone…**, on its **Linked People** tab, so each account gets a password.
3. **Remove** it, on its page, which asks first. While anyone is linked, **Remove** isn't offered, and the page says
   to unlink them first. Its settings, its last Check and its group map go, and its button leaves the sign-in page.
   The record of the accounts it linked stays in the Audit Trail.

## `admin`, the Emergency Account

`admin` is the break-glass account. It's never linked to a provider, and a provider username of `admin` is refused.
It keeps its password on every route, and the password link stays on the sign-in page whatever state a provider is
in, so `admin` can always sign in and put a provider right. Other accounts that aren't linked work the same way.

During a provider outage:

| Who | What happens |
|---|---|
| `admin`, and other accounts that aren't linked | they sign in with their passwords, as always |
| Healdan Helpers already signed in through the provider | they keep working: an outage never signs them out |
| Web page sessions already open | they last until they've been idle for 30 minutes |
| New sign-ins through the provider | they wait for it: until then, the button says the provider couldn't sign them in |

`admin` skips every permission check, and its password is a single factor. Give it a long random password that
isn't used anywhere else, keep it offline, and use `admin` only to put things right. The
[sign-in throttle](../healdan-settings/#the-sign-in-throttle), and keeping Healdan on your network or VPN, limit who
can try it.

## The `admin` Alert

With **Email When admin Signs In with Its Password** ticked, below the list, Healdan emails the people under **Who Gets
It** each time `admin` signs in with its password while a provider is on. **Add a Recipient** finds a person by name or
username, and **Remove** beside one takes them off. Each needs an email address in Healdan. `admin` gets it to begin
with, and its address is LogicalDOC's placeholder, `admin@admin.net`, until you change it, so give it a real one or
name your own account instead. The alert is off to begin with, and **Save** refuses it on with nobody to get it.

- **It needs [outgoing email](../system/outgoing-email/#when-email-counts-as-set-up).** Until that's set up, the form
  says "Outgoing email isn't set up, so this email can't be sent until it is.", nothing is sent, and no message in
  Healdan takes its place.
- **With no provider on,** `admin`'s password is an ordinary sign-in, and nothing is sent.

## Checking Back with the Provider

A Healdan Helper that signed in through a provider is checked with it again, so that someone the provider stops
also loses their helper. Web page sessions aren't checked again: see
[Known Limitations](../../install/known-limitations/).

- **When:** each time the helper's session opens again, after 30 idle minutes or a restart, and once the last check
  is more than eight hours old. A last check more than two hours in the future, as after the server's clock was set
  back, makes one due at once.
- **The provider accepts:** when its answer carries the person's details, their names, email and groups follow it,
  as at a sign-in, gate included. So a provider must send the groups claim then too, or the helper is signed out.
  An ID token that isn't signed (`alg` of `none`), as Microsoft's documentation describes Entra ID's, is ignored as
  if none came: the check counts as passed, nothing is updated, and the person's details follow at their next
  sign-in. The log says so once for the provider.
- **The provider refuses,** as when the person was disabled there or their sessions were ended: the helper is signed
  out, and asks the person to sign in again.
- **The provider can't be reached:** nothing changes, and Healdan tries again no sooner than 15 minutes later. An
  outage never signs anyone out.
- **The provider is off:** it isn't contacted, and the checks start again when it's on.
- **A provider that doesn't offer `offline_access`** gives Healdan nothing to check with, so its helpers' sign-ins
  aren't checked again, and last as a password sign-in's do. Check warns about it.
- **A provider that issues a new refresh token at each check** and refuses the old one can sign a helper out if its
  answer to a check is lost on the way. The helper then asks the person to sign in again.

## Activity and What Healdan Records

The **Activity** tab is the provider's own rows of the [Audit Trail](../monitoring/audit-trail/), newest first, with
**From Date** and **To Date**, and **Refresh**: the provider added; changed, turning it on or off included, with each
field before and after (a client secret only as changed, never its value); checked; removed; and each person unlinked
from it. The Audit Trail also records changes to the order of the buttons and to the password options.

## The Sign-In Tab in the Classic Interface

Healdan Settings' **Sign-In** tab, in the Classic Interface, still sets providers up for administrators, with the same
rules: what it saves, the Admin app shows, and the other way round.
