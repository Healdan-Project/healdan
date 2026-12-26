---
title: Office Integration
weight: 5
---

People can save to and open from Healdan inside LibreOffice, Word, Excel and PowerPoint, through the **Healdan
Helper**: a small app on each person's Mac or Ubuntu computer, with an extension it adds to LibreOffice and, for the Microsoft apps, an
add-in you deploy once from Microsoft 365 (see [Microsoft Office](#microsoft-office)). This page is for whoever runs the
server. The User Guide's [Working in Office Apps](../../user/office/) is for the people using it.

## What the Server Needs

- **HTTPS.** The helper refuses a server at a plain `http://` address, apart from `localhost`, and checks the
  certificate as the Mac does. So Healdan needs a [reverse proxy](../reverse-proxy/) with a certificate the Macs
  trust, such as Let's Encrypt's. A certificate from your own authority works once each Mac trusts that authority.
- **One address.** Open in App, in the web page, hands the helper a link naming the server the page was opened at,
  and the helper opens it only if that's the server it's signed in to, port included. Give people one address, the
  one in `LOGICALDOC_PUBLIC_URL`, and have them use it for both.
- **Nothing to switch on.** The API the helper talks to, under `/api`, and Open in App are on in every install. The
  helper isn't a web page, so it needs no entry in **API origins allowed (CORS)**.
- **Room for saves.** Each save sends the whole file through the proxy, so keep the proxy's upload size and time
  limits generous, as the [Reverse Proxy](../reverse-proxy/) page's examples do.

## What People Need

- A Mac with Apple silicon and macOS 26 or later, with LibreOffice 26.2 or later, Word, Excel or PowerPoint, or
  several of them, installed first.
- The helper's disk image, `Healdan-Helper-<version>.dmg`, for a Mac. Healdan's releases are on
  [GitHub](https://github.com/Healdan-Project/healdan/releases), each under a `helper-v<version>` tag, signed and
  notarised. Tell people where to get it, and which version.
- For Ubuntu, a computer running Ubuntu 26.04 with Ubuntu's own LibreOffice installed first (tested with 26.2):
  `sudo apt install libreoffice`. The App Center's LibreOffice (a snap) and Flathub's can't work with the helper, as
  their sandboxes can't reach the helper's copies. The helper's package, from the same release as the Mac's:
  `Healdan-Helper-<version>-amd64.deb` for most computers, or `-arm64.deb` for an Arm one. `sudo apt install
  ./Healdan-Helper-<version>-amd64.deb` installs it with the libraries it needs, and brings LibreOffice and its windows
  (Writer, Calc, Impress and Draw) if they're missing. It also starts the helper at sign-in for everyone who uses the
  computer; a person turns that off for their own account in GNOME Tweaks' **Startup Applications**, or with a
  `~/.config/autostart/healdan-helper.desktop` that says `Hidden=true`. Microsoft Office isn't on Ubuntu, so only
  LibreOffice works there.
- For PDFs, Healdan Helper 0.5.0 or later. It opens them in [CoffeePDF](https://github.com/coffeemuse/CoffeePDF) on a
  Mac where CoffeePDF is installed with its Healdan support on, and read-only in the Mac's default app elsewhere. An
  earlier helper refuses Open in App on a PDF.
- The same permissions as in the web page: Download to open a document, Write to edit it, and Add on a folder to
  file into it. The helper enforces nothing of its own, and can't do anything the web page wouldn't allow.

[Installing the Healdan Helper](../../user/office/installing-the-helper/) takes them through the rest. The helper
doesn't update itself: to move people to a new version, have them quit Healdan Helper, install the new disk image over
the old one, or, on Ubuntu, the new `.deb` with `sudo apt install` over the old, and open the helper again. The old
one keeps running until it's quit. The next macOS release also opens its newer LibreOffice extension in LibreOffice once
for each Mac user, who accepts it.

What the helper can't do yet, such as on other versions of Ubuntu, is in [Known Limitations](../known-limitations/).

## Device Sign-Ins

Each helper signs in once with the person's username and password, and keeps a device sign-in, named
`Healdan Helper on <computer>`, in the Mac's keychain, or on Ubuntu in the desktop's keyring (GNOME Keyring). It never stores the password.

- **The usual limits apply.** A sign-in unused for 30 days stops working, and none lasts more than 365 days. Change
  both on [Passwords and Sessions](../../admin/settings/passwords-and-sessions/#sessions-and-devices).
- **Changing someone's password,** or disabling them, signs out every helper of theirs, and so does
  **Sign Out Everywhere** on their page in the Admin app. The helper then asks for the password again, and keeps any
  saves waiting on the Mac meanwhile.
- **The sign-in throttle** counts the helper's wrong passwords like any others.

## The Comments Property

The helper's Save to Healdan window asks for **Comments**, a free-text property that comes after Subclass in the
profile. Healdan adds it to the profile once, when it starts, so documents filed before then have it too, empty. A
profile that already has an attribute named `comments` is left as it is. The search box's Documents,
Emails and Docs & Emails scopes find documents by the words in it.

## Security Notes

- **The links carry no credentials.** Open in App's link is `healdan://open/<doc #>?server=<host>`, with no session
  id or password, unlike LogicalDOC's "Edit with Office" links. The helper uses its own sign-in.
- **A link can only open a document,** and only from the helper's own server. It never saves, files, releases or
  checks in anything, and it's ignored while one of the helper's windows is waiting for an answer.
- **Links open only a few kinds of file:** documents, spreadsheets, presentations, drawings and PDFs. A link to any
  other kind of file is refused with a notice, before anything is downloaded, so a page can't hand a file someone
  put in a matter to whatever app the Mac has for it.
- **Other files** open only from the helper's Open from Healdan window, where the person chose them, read-only in the
  Mac's default app. A PDF is the exception to both: it opens in [CoffeePDF](https://github.com/coffeemuse/CoffeePDF),
  checked out like any document the person can edit, on a Mac where CoffeePDF is installed with Healdan support on;
  where it isn't, a PDF opens read-only in the default app, from Open from Healdan or from a link. Each copy the
  default app opens is marked as downloaded from the internet (macOS's quarantine), so Gatekeeper checks
  it as it does a browser's downloads. The helper never downloads or opens a kind of file on its fixed list of 55
  extensions, the same on a Mac and on Ubuntu, which run a program or change the computer when opened: apps, `.pkg` and
  `.mpkg` installers, `.dmg` disk images, common scripts, Automator and Shortcuts files, internet location files,
  kernel extensions and configuration profiles, and what runs on Linux or under Wine: `.desktop`, `.appimage`, `.deb`,
  `.rpm`, `.snap`, `.flatpak`, `.flatpakref`, `.flatpakrepo`, `.run`, `.bin`, `.exe`, `.msi`, `.bat`, `.cmd`, `.com`,
  `.ps1`, `.vbs`, `.lnk`, `.jnlp`, `.url`, `.msp`, `.scr`, `.pif`, `.cpl`, `.reg`, `.js`, `.jse`, `.vbe`, `.wsf`, `.wsh`, and `.hta`. People download those from the
  web page; a Mac user can't open a `.exe`, a `.jnlp` or a `.js` in the default app either. A kind it doesn't list still opens, and on a Mac the quarantine is then the
  check: disk images other than `.dmg`, such as `.iso` or `.sparseimage`, and kinds such as `.zsh` or `.pyc`. On Ubuntu
  there's no quarantine, so the list is the only check, and the default app is `xdg-open`'s.
- **The risk that's left.** Opening a document someone can edit checks it out to them, with no extra question.
  Browsers ask before a site hands a link to an app, and remember the answer per site. So a page the person has
  allowed could open, and check out, documents they can edit, though it can't change them. Their next close checks
  each one back in.
- **The token** is in the macOS keychain (on Ubuntu, GNOME Keyring through the Secret Service) and in the helper's memory, never in a file or a log, and works only
  under `/api`.
- **Local copies** are in `~/Library/Application Support/Healdan Helper/Copies/` (on Ubuntu, `~/.local/share/healdan-helper/Copies/`),
  readable only by the person signed in to the computer. Read-only copies, and copies once checked in, are deleted. A copy with changes that haven't
  reached Healdan stays until they have, or until the person files it as a new document; the helper's menu lists
  those it can't send. Turn on FileVault on laptops.
- **LibreOffice talks to the helper** over `127.0.0.1` only, with a secret in a file only the person can read, so
  nobody else on the Mac can drive it.
- **Stamping.** When it stores a Word or LibreOffice file that carries the `Healdan Doc ID` property, through the
  API, Healdan updates that property and the fields showing it to the stored version's doc ID. The rest of the
  content stays as it was, though the parts Healdan rewrites may change form, and a signed file loses its signature:
  see [Known Limitations](../known-limitations/). Files without the property are stored as they arrive.

## Microsoft Office

Word, Excel and PowerPoint get their Healdan tab from a web add-in that Microsoft 365 loads from your server. Healdan
serves the add-in's pages, icons and manifest itself, at `/api/addin/` under your install's address, so there's
nothing to install on the server and nothing to switch on. They're the same for everyone and need no sign-in, as
Office loads them before anyone has signed in to anything.

- **HTTPS at the address people use.** Office loads the add-in over HTTPS only, so Healdan needs a
  [reverse proxy](../reverse-proxy/) with a certificate the computers running Office trust. Set
  `LOGICALDOC_PUBLIC_URL` to that address, as for the helper. Without it (or with LogicalDOC's placeholder,
  `http://server:port/`, still in `server.url`), Healdan builds the manifest's address from the request: the host from
  its `Host` header, so the proxy must pass on the `Host` the browser sent, and `https` from `X-Forwarded-Proto`,
  which Healdan believes only from the addresses in `LOGICALDOC_TRUSTED_PROXIES` (left unset, the Docker networks the
  app is on; see [Reverse Proxy](../reverse-proxy/)). From any other address, the request reads as plain `http://`, and
  the manifest answers `no-public-address`. Plain `http://` works only for `localhost`, `127.0.0.1` and `[::1]`, for
  trying it on your own machine.
- **The manifest** is at `https://healdan.example/api/addin/manifest.xml`, with your own address in place of
  `healdan.example`. Healdan makes it for each request, with your address in every link and as the add-in's one app
  domain, so the file you download points at your server. Open it in a browser to check the address, and upload
  that file to Microsoft 365.
- **When Healdan doesn't know an HTTPS address,** the manifest's address answers `409` with the code
  `no-public-address`, and a message that says to set `LOGICALDOC_PUBLIC_URL` to the server's `https://` address.
  Put it in `.env`, then restart Healdan: [Configuration](../configuration/) has the setting.
- **Uploads and upgrades.** The manifest's add-in ID never changes, and its version changes only when the manifest
  itself does, which is what makes Microsoft 365 take a new one. The pages change with Healdan: an upgrade updates
  them for everyone, and needs no new upload unless the manifest changed too.
- **No sign-in in front of the pages.** Office on each Mac loads `/api/addin/` before anyone has signed in to
  anything. If a reverse proxy or a firewall asks for a login before Healdan, let that path through. The pages carry a
  Content-Security-Policy that lets them run scripts from your server, Microsoft's Office.js from
  `appsforoffice.microsoft.com` and the `MicrosoftAjax.js` that Outlook's Office.js fetches from `ajax.aspnetcdn.com`,
  and connect only to your server, Microsoft's services and the helper on the same Mac: a policy of the proxy's own
  must not narrow it, and a firewall on the Macs must let them reach those two Microsoft addresses.
- **Nothing private is in the pages' addresses.** A message window the add-in opens is `taskpane.html` with only the
  message's code and the app in its address, so your access log shows that, and not what Office said about a failure or
  the name of a file.
- **The steps for deploying the manifest** from the Microsoft 365 admin centre are under
  [Deploying the Add-in](#deploying-the-add-in).

### Deploying the Add-in

You deploy the add-in once, from the Microsoft 365 admin centre, and Microsoft puts a **Healdan** tab in Word, Excel
and PowerPoint for the people you choose. You need to be a Microsoft 365 administrator who can deploy apps.

1. **Download the manifest.** Open `https://<server>/api/addin/manifest.xml` in a browser, with your server's address
   for `<server>`, and save the file it shows. Open it in a text editor to check that your server's address is in its
   links. If the address is wrong, or the page answers `no-public-address`, see the bullets above.
2. **Sign in to the admin centre** at [admin.microsoft.com](https://admin.microsoft.com), and go to **Settings**,
   then **Integrated apps**.
3. **Choose Upload custom apps.** For the app type, choose **Office Add-in**, and upload the manifest file you
   downloaded.
4. **Choose who gets it:** everyone, specific users or groups, or just you. To try it first, give it to yourself or to
   one group, and widen it later.
5. **Accept the permissions it lists,** if the admin centre shows them (the add-in reads and changes the document it's
   in, which is what saving and the doc ID footer need), and **finish** the deployment.

- **It can take hours to appear.** Microsoft delivers the add-in to each person's apps in its own time; in Healdan's
  own trial, the tab appeared in Word, Excel and PowerPoint about 35 minutes after the upload, and stayed through
  restarts. People need to be signed in to Office with the Microsoft 365 account of your organisation.
- **A stand-in icon** may show for the add-in in the admin centre's list, as Microsoft's servers can't fetch icons
  from your server. Nothing is wrong.
- **Each Mac still needs its own setup,** which the User Guide's
  [Installing the Healdan Helper](../../user/office/installing-the-helper/) takes people through: the helper, with
  Set Up Microsoft Office done once (it makes a certificate for the add-in's connection and has the Mac trust it), then
  the first press of a Healdan button in each app, which pairs it with the helper by a code.
- **A new manifest needs Update add-in.** When an upgrade brings a new manifest, its `<Version>` is higher. Download
  it again from the same address, go to **Settings › Integrated apps**, select Healdan, and choose **Update add-in**
  to upload the new file. The pages themselves come from your server and change when it does.

### Deploying the Outlook Add-in

Outlook has a manifest of its own, so it deploys on its own: it can go to different people, and updating it leaves
Word's alone. Healdan serves it at `https://<server>/api/addin/outlook-manifest.xml`, made the same way as Word's, with
your server's address in every link and as its one app domain. The bullets under [Microsoft Office](#microsoft-office)
about the address, HTTPS and the pages needing no sign-in apply to it too.

1. **Download the manifest.** Open `https://<server>/api/addin/outlook-manifest.xml` in a browser, with your server's
   address for `<server>`, and save the file it shows. Check that your server's address is in its links.
2. **Upload it as for Word's:** in the admin centre, go to **Settings**, then **Integrated apps**, choose **Upload
   custom apps**, choose **Office Add-in**, and upload the file.
3. **Choose who gets it:** the people who'll file email from the new Outlook for Mac. Outlook on the web and the new
   Outlook for Windows show them its **Healdan** button too, but there the pane only says that it works in the new
   Outlook for Mac for now. Then finish the deployment.

- **What it asks for.** The add-in reads the message it is open on and has read and write access to the mailbox (the
  permission Microsoft calls `ReadWriteMailbox`). Marking a filed message with the Healdan category needs it: Outlook
  refuses a category that isn't in the mailbox's category list, so the add-in adds **Healdan** to that list once, and
  then to the message. It reads and changes nothing else. It shows a **Healdan** button when a message is open, which
  opens a pane that can be pinned. It works in the primary mailbox only, not in shared or delegated ones, and on one
  message at a time.
- **A new manifest needs Update add-in.** As for Word's, when an upgrade raises the manifest's `<Version>`, download it
  again, select Healdan under **Settings › Integrated apps**, and choose **Update add-in**. The pane's page comes from
  your server and changes when it does.
- **Each Mac still needs the helper,** set up as for the other apps. The pane pairs with it once, by a code, under the
  name Outlook.

### What Each Mac Needs for the Add-in

- **Healdan Helper 0.4.0 or later,** signed in to this server, with Set Up Microsoft Office done. The add-in calls the helper at `https://127.0.0.1:47615` on the same Mac, or on `47616`, `47617` or
  `47618` if another person's helper on that Mac already has the first. Nothing leaves the Mac, so there's no firewall
  rule to make, and the helper answers only pages from your own server, once paired.
- **Word, Excel or PowerPoint for Mac** from Microsoft 365, a current version: the add-in was tried with 16.114.
  Word for the web isn't supported: the buttons there say so. See [Known Limitations](../known-limitations/).
