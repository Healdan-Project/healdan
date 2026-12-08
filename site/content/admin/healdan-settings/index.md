---
title: Healdan Settings
weight: 9
---

Healdan's own settings are under **Administration → Healdan → Settings**. Click **Save** after changing them.
The client list there saves each client from its own window, without Save, though clients are made and renamed in
the Admin app now (see [Clients and Matters](../clients-and-matters/#clients)). Two tabs sit beside the settings:
**Sign-In**, which sets up signing in through a provider, such as Microsoft Entra ID, as the Admin app's **Sign-In**
does (see [Sign-In Providers](#sign-in-providers)), and **Storage**, which sets up where each Store keeps its files,
as the Admin app's storage screens do (see [The Storage Tab](#the-storage-tab)).

![The Healdan settings panel, with the Sign-In and Storage tabs beside it: matter labels, numbering, default Class, the Recent Matters window, the next doc #, Start In set to User App, the two device sign-in limits, Removed Items Kept, API origins allowed (CORS), and the client list with Add client and Edit, holding seven clients from 998 Ashcombe Reeve LLP to 1006 Oliver and Grace Pemberton](healdan-settings.png)

| Setting | What it does |
|---|---|
| Matter label, Plural label | the word Healdan uses for a matter, such as Matter and Matters, or Project and Projects. It shows in the scope picker, the left pane's lists, the New Matter dialog, the Admin app's screens and this panel, and renames the Matter property and the right-click menu items. Others see it after they next sign in. "Client" can't be changed |
| Numbering | per client or system-wide. See [Matter Numbers](../clients-and-matters/#matter-numbers) |
| Default Class | the Class a document gets when nothing above it sets one. "Docs" to begin with |
| Recent Matters window | how many days of a person's work their Recent Matters list covers. 30 to begin with |
| Next doc # | the number the next document gets. It can only be raised, for example to start at 1000 after a trial. The panel shows the lowest number allowed |
| Start In | where signing in takes administrators: **User App**, Healdan's browser app at `/app/`, or **Classic Interface**, LogicalDOC's own screens. **User App** to begin with. Anyone who isn't in the `admin` group lands in the User app whatever it says, as the Classic Interface is for administrators only (see the User Guide's [The Classic Interface](../../user/the-classic-interface/)). It applies to a plain sign-in, by password or through a provider. A link into the User app followed while signed out still comes back to that page after signing in. |
| Device sign-in expires after (unused days) | how long a device signed in through Healdan's [API](../../developer/api/) stays signed in without being used. 30 to begin with, and from 1 to 3650. A change applies to every device at once |
| Device sign-in lasts at most (days) | how long a device's sign-in lasts however often it's used. 365 to begin with, from 1 to 3650, and no less than the unused days. A change applies to sign-ins made after it |
| Removed Items Kept | how many days an administrator can still restore an item removed from the Trash, before the nightly job destroys it for good. 30 to begin with, and from 1 to 365. A change applies to everything already removed, not only to what is removed after it. See [The Trash and Removed Items](../the-trash-and-removed-items/) |
| API origins allowed (CORS) | the addresses, other than Healdan's own, whose pages may call the API, such as `https://localhost:3000`, separated by commas: scheme, host and an optional port, with no path and no `*`. Empty to begin with, which is right unless an add-in is served from another address |
| Clients | the client list. **Add client** adds one, and **Edit** changes the selected client's name. It still works, though the Admin app's **Clients** is where clients are made and renamed now: see [Clients and Matters](../clients-and-matters/#clients). Healdan records each client made and each rename, from either, with who made it and when |

## Limits Without a Screen

Three limits on what one request in the User app takes have no screen yet. Each is a row in Healdan's own settings
table, `hd_setting`, in the database:

| Setting | Healdan's value | What it does |
|---|---|---|
| `copy.maxDocuments` | `50` | the most documents a folder's **Copy To…** copies, counting only those the person can copy. A folder that holds more is refused before anything is made. A copy takes about 1.2 seconds a document, in one request, so a higher limit can outlast a reverse proxy's timeout: see [Known Limitations](../../install/known-limitations/#the-user-app) |
| `zip.maxDocuments` | `1000` | the most documents one **Download as ZIP** takes |
| `zip.maxBytes` | `2147483648` | the most bytes of files one **Download as ZIP** takes, 2 GB |

With no row, Healdan uses its value, and so it does for a value that isn't a whole number of 1 or more. A folder's copy
and a ZIP also stop at 1,000 folders, which isn't a setting. See the User Guide's
[Copying, Moving and Deleting](../../user/documents/copying-moving-and-deleting/) and
[Downloading Documents](../../user/documents/downloading-documents/).

To change one, run this from the folder with Healdan's `compose.yaml`, with the setting's name and the value you want:

```bash
echo "insert into hd_setting (name, value) values ('copy.maxDocuments', '100') on conflict (name) do update set value = excluded.value" | docker compose exec -T db sh -c 'psql -U "$HEALDAN_DB_USER" -d "$HEALDAN_DB_NAME"'
```

The change applies to the next request, with no restart. To go back to Healdan's value, delete the row:

```bash
echo "delete from hd_setting where name = 'copy.maxDocuments'" | docker compose exec -T db sh -c 'psql -U "$HEALDAN_DB_USER" -d "$HEALDAN_DB_NAME"'
```

## The Class and Subclass Lists

The choices for Class and Subclass belong to the Healdan profile's attribute set:

1. Go to **Administration → Document metadata → Templates**, and open the **Attribute sets** tab.
2. Select **Healdan profile**, then the **Class** or **Subclass** attribute, and open its **Options**.
3. For each Subclass option, put the Class it belongs to in its **Category**. Healdan refuses a Subclass whose
   Category isn't the document's Class.

## Device Sign-Ins

A device that signs in through the API, such as Healdan Helper on a Mac, keeps a token instead of the password. (The
Office add-ins and the LibreOffice extension hold no token: they work through the helper.) The token works only in the
API: LogicalDOC's web services refuse it. A person's own **Signed-in Devices**, in their menu in the User app, lists
their sign-ins and revokes each one. An administrator sees the same list on the person's page in the Admin app, under
**Users**, and revokes any of them with **Revoke**: see [Devices](../users-and-groups/#devices).

To sign out every device a person has signed in on, use **Sign Out Everywhere** on their page, which also closes
every session they opened: see [Sign Out Everywhere](../users-and-groups/#sign-out-everywhere). **Reset Password**
and **Disable** there sign them out everywhere too. A new password set any other way, or disabling them in the Classic
Interface, signs out every device. Deleting a person stops their devices at once too.

**A lost device.**

1. **Sign it out.** If the person can still sign in, they can revoke its row in their **Signed-in Devices**, or you
   can revoke it on their page, which signs out that device alone. Otherwise, or to be sure, use
   **Sign Out Everywhere** on their page, which signs out every device and closes every session they opened, and
   leaves their password as it is. If whoever has the device may also know the password, use **Reset Password**
   instead, which does the same and gives them a temporary one.
2. **Their API keys.** Have them delete any LogicalDOC API keys they don't recognise: under the person icon in the
   top bar, **Security → API Keys**, right-click a key and choose **Delete**. Only a key's owner can delete it, an
   administrator included. A device token can't make a key, but whoever had the device may have had the web page too,
   and a key outlasts a new password. That's in the Classic Interface, which only administrators can open, so someone
   else can't delete a key they made before. Linking their account to a sign-in provider, or unlinking it, deletes
   its keys (see [What Linking Changes](../sign-in/#what-linking-changes)); otherwise keep the account disabled while
   a key may be in the wrong hands.
3. **Then Sign Out Everywhere again,** once the keys have gone, which closes any session a key opened meanwhile.

An account that [signs in through a provider](../sign-in/) has no password in Healdan, so **Reset Password** is
refused for it: use **Sign Out Everywhere**. Its API keys never sign in, so there are none to delete.

## The Sign-In Throttle

Healdan limits wrong passwords on every way into it: the web page, the API, WebDAV, CMIS and LogicalDOC's web
services.

- **Five wrong passwords in a row for one username** block that username for 15 minutes, wherever the attempts
  come from.
- **Twenty failed sign-ins in a row from one network address** block that address for 15 minutes, for every
  username.
- **A block lifts by itself** 15 minutes after the last failed attempt. Attempts during a block aren't counted, so
  they don't make it longer. A successful sign-in with the password clears the count for its username and its
  address.
- **A password that has to change counts as right when it is.** After you set someone's password, or once a password has
  expired, signing in with it asks for a new one. Typed right, that clears the count as a successful sign-in does. Typed
  wrong, it counts like any other wrong password. The same goes for a sign-in that asks the person to confirm legal
  documents first.
- **A new password lifts its username's block.** When an account gets a new password, by the Admin app's
  **Reset Password**, the person's own **Change Password…** in the apps or the Classic Interface, or
  **Forgot Your Password?**, its username's count is cleared, and a block it's in lifts at once. The wrong passwords
  were for a password the account no longer has. The address's count stays, as the address may be shared.
- **An administrator can lift a username's block.** In the Admin app, a person whose username is blocked shows
  **Blocked** under **Users**, and their page says when the block ends. **Clear Sign-In Block**, on their page,
  clears their username's count, so they can sign in again at once, and leaves the address's. See
  [Clear Sign-In Block](../users-and-groups/#clear-sign-in-block).
- **The account is never disabled,** so nobody has to unlock it.
- **People see** "Too many failed sign-ins. Try again in 15 minutes." on the sign-in page, for a blocked username or
  a blocked address alike. The API answers `429 too-many-attempts`.
- **Alerts.** When a username, an address or an API key gets blocked, the users in `throttle.alert.recipients`
  (`admin` to begin with) get one message in Healdan about it, and an email too if
  [outgoing email](../system/outgoing-email/) is set up. Attempts during the block don't send more.
- **`admin` and the server's own address.** The throttle never blocks the `admin` account signing in from
  `127.0.0.1` or `::1`. Only a request from inside the app's container comes from that address, and Healdan believes
  a forwarded `127.0.0.1` only from a proxy it trusts. Give `admin` a long password that isn't used anywhere else
  all the same.

Behind a reverse proxy, Healdan has to see each person's own address. See
[Reverse Proxy](../../install/reverse-proxy/#the-sign-in-throttle-behind-a-proxy), which says which proxies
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
writes each setting as `name=value`. [Configuration](../../install/configuration/#settings-without-a-screen) says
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

## Sign-In Providers

Signing in through a provider, such as Microsoft Entra ID or Authentik, is set up in the Admin app: **Sign-In**, under
**People** in its left pane, adds providers, checks them, maps their groups, orders their buttons, unlinks people and
holds the password link's words and the `admin` alert. [Sign-In](../sign-in/) describes it, with the rules a provider
follows. The **Sign-In** tab here does the same, with the same rules, and stays for now.

## The Storage Tab

The **Storage** tab sets up the storage backends, the places where Healdan keeps documents' files: a folder on the
server, or a bucket at an S3 service such as Wasabi. The Admin app does the same, and is where
[Storage Backends](../storage-backends/) describes it: **Backends**, under **Storage** in its left pane, adds, tests,
changes and removes backends, shows and confirms their recovery keys, and holds the storage settings, and each Store's
page in **Storage → Stores** gives the Store its backend and shows its files waiting and stuck, with **Retry**. The tab
stays for now, with the same rules: see
[The Storage Tab in the Classic Interface](../storage-backends/#the-storage-tab-in-the-classic-interface).
