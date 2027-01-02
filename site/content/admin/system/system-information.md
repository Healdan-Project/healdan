---
title: System Information
weight: 7
---

**About**, under **Settings** in [the Admin app](../../the-admin-app/)'s left pane, at `/admin/settings/about`, shows
what Healdan is and what it runs on. Give its report when you ask for help, as in
[Healdan's issues](https://github.com/Healdan-Project/healdan/issues).

## About

About only reads: nothing on it changes anything. Its two cards:

| Card | What it shows |
|---|---|
| **Healdan** | **Version**, the one the Dashboard's Server tile shows; **Build**, the commit the server's image was built from, which an image built by Healdan's CI records in its `HEALDAN_REVISION` variable; an image you build yourself records none, and the row isn't shown, unless you pass `--build-arg REVISION=<commit>`; **License**, the GNU Lesser General Public License v3.0, linked to its text; **Based On**, LogicalDOC Community Edition, which Healdan is a modified version of; **Trademark**, that LogicalDOC's name belongs to LOGICALDOC Srl, which doesn't endorse Healdan; and **Docs**, linked to this site |
| **This Server** | **Public Address**, as set (see the Install manual's [Configuration](../../../install/configuration/)), or "Not set"; **Database**, its product and version, such as PostgreSQL 18.1; **Java**, its version and who made it; **Memory**, what Java has in use, what it holds and the most it will take; **System**, the operating system, its version and architecture, and the processors Java can use; and **Time Zone**, the server's |

Under them, three tabs, the one that's open in the page's address, as `/admin/settings/about?tab=environment`:

- **Parts**, with how many in its name: each part (plugin) the server runs, by its name, with its version.
- **Environment**: the settings the server runs with, each with its kind: **Environment Variable**, the container's
  environment; **Java Property**, Java's own settings; and **Database**, what the database's driver says of it. A value
  that looks secret shows as `********` (see [Secrets](#secrets)), and an empty one as empty, so you can see whether
  it's set.
- **Open-Source Notices**: the licences of the open-source packages in Healdan's apps, as the apps serve them, with
  **Open in a New Tab**. The **?** menu's **Open-Source Notices** opens the same file.

**About** asks the server again each time you come back to its window, so its memory figures are as they were then.

### Download as a Report

**Download as a Report**, beside the title, saves the page as a text file, for whoever helps you with a problem: the two
cards, every part and the environment, masked as the page masks it, and when it was made. The file is named after the
time it was made, in UTC, such as `healdan-about-20261209-104107.txt`. The open-source notices aren't in it. Like the
Server Log's **Download**, it asks Healdan for the page first, and says a refusal beside the title; Firefox doesn't tell
the page when Healdan answers in the file's place, so there nothing is saved and the page says nothing of it. It isn't
recorded.

### Secrets

About and its report show `********` in place of anything that looks secret:

- the whole value of a variable or setting whose name has *pass* (so *password* and *passphrase*), *pw*, *secret*,
  *token*, *credential*, *key*, *auth*, *private*, *cookie*, *salt*, *jwt*, *signature*, *webhook*, *seed* or *phrase*
  in it, or *sig*, *sas*, *pat* or *otp* as a whole part of its name, in any case, such as `DB_PASSWORD`, `SMTP_PASS`,
  `AWS_SECRET_ACCESS_KEY`, `SLACK_WEBHOOK_URL` or `GH_PAT`, but not `PWD` and `OLDPWD`, the working folders, `PATH`, or
  the search index's `tokenfilter` settings, which are settings, not tokens;
- inside a value, an option or a parameter named that way, with `=` or a space before its value, such as
  `-Dapp.password=…` in `CATALINA_OPTS`, `--password …` or the `sig=…` of a storage address, a JSON member named that
  way, a private key's PEM block, an HTTP `Bearer` or `Basic` credential, and a JSON Web Token;
- the user name and password in an address, such as a proxy's;
- and every secret the server holds, wherever it stands, under any name: the database's password, the mail server's
  password and client secret, the proxy's password, each sign-in provider's client secret, each storage backend's S3
  secret, and the other secrets in `context.properties` and `context-override.properties`, each also without
  any spaces around it.

It can mask a harmless value that looks like a secret too, such as a path to a key store, whose name has *key* in it.
A short secret the server holds, of 6 to 11 characters, is masked wherever it stands as a word of its own: a database
password that's a common word, such as the database's own name, masks that word everywhere on the page, so give the
database a longer password.

{{< callout type="warning" >}}
A secret the server doesn't hold, under a name without those words, still shows in plain text. Read the report before
you send it.
{{< /callout >}}

## Signing Someone Out

To sign someone out of everything, use **Sign Out Everywhere** on their page in the Admin app, under **Users**. It
closes every session they have open, and signs out every device signed in
through Healdan's API, such as their Healdan Helper. They can sign in again straight away: to keep them out, disable
them there. See [Sign Out Everywhere](../../users-and-groups/#sign-out-everywhere).

To end one session alone, use **Sign Out** on its row of the Admin app's [Signed In](../../monitoring/signed-in/),
under **Monitoring**. For a device signed in through Healdan's API, such as a Healdan Helper, it revokes the device's
sign-in too, so it doesn't open a new session at its next call.
