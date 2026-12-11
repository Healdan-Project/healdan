---
title: Email
weight: 3
---

**Email**, under **Settings** in the Admin app's left pane, at `/admin/settings/email`, holds the mail server Healdan
sends email through. Until it's set up, nothing Healdan tries to send goes out: [Outgoing Email](../../system/outgoing-email/)
says what Healdan sends, and when email counts as set up. Save, Discard, the Audit Trail's row and what happens when two
administrators save are as every Settings page has them: see [How a Settings Page Works](../#how-a-settings-page-works).

**Messages**, beside it, holds the wording of each email Healdan sends: see [Email Messages](../email-messages/).

Beside the title, **Set Up** or **Not Set Up** says whether outgoing email counts as set up, as it's stored, and the
line under it says what Healdan uses it for, or what's missing.

## Mail Server

| Setting | What it holds |
|---|---|
| **Kind** | **SMTP** for most mail servers, or **Microsoft 365**, which signs in to Microsoft's with an app registered for Healdan, in place of a password |
| **Server**, **Port** | the mail server's address and port, such as `smtp.firm.example` and 587, or Microsoft's, `smtp.office365.com` and 587. The port is from 1 to 65535 |
| **Security** | **None**, **STARTTLS**, **TLS** or **SSL**. Ask whoever runs your mail server: it's usually **STARTTLS** on port 587 |
| **Username** | the account Healdan signs in to the mail server with, if it needs one. For Microsoft 365, the mailbox Healdan sends from, which it needs |
| **Password** | that account's password, for **SMTP** |
| **Client ID**, **Client Secret**, **Tenant** | for **Microsoft 365**, in place of the password: the app registered for your firm in Microsoft Entra ID that may send mail by SMTP, which whoever runs your Microsoft 365 sets up. Each is needed, the client secret unless one is stored already. The tenant is its ID or its domain, such as `contoso.onmicrosoft.com`, with only letters, digits, dots and hyphens |

These settings are kept in LogicalDOC's settings file, which keeps only the letters and symbols of Western European
languages, so a password, a secret or any other field holding another, such as `€`, is refused when you save, and so
is one that starts with a space, contains `${` or starts with `_b64_`, which LogicalDOC would read as something else.

## What People See

**From Address** is the address Healdan's emails come from, and it's needed. It's `logicaldoc@acme.com` on an install
nobody has set up, which doesn't count as set up: change it to an address of your firm's.

## Copies of Sent Email

**Copies of Sent Email** keeps a copy of each email Healdan sends as a document, an `.eml` file named by its subject,
in a folder you choose. It's off to begin with.

| Setting | What it holds |
|---|---|
| **Keep a Copy In** | the folder. **Choose…** finds a matter, by its number, its name or its client's name, then one of its folders. **Stop Keeping** keeps no more copies from the next save |
| **File Copies By** | **None** puts every copy in the folder itself; **Year**, **Month** and **Day** in folders Healdan makes inside it as they're needed, such as `2026`, `2026 › 12` or `2026 › 12 › 11` |
| **Who Can Open Them** | the groups and people who can read the folder, as it's saved. **Change Who Can Open It…** opens the matter's Workspace, where its folders' permissions are |

- **What's kept.** Every email Healdan sends: the sign-in throttle's alert, a new device's, the `admin` alert,
  storage alerts, test emails, and the notices and **Send by email** of the Classic Interface. Temporary passwords and
  the link **Forgot Your Password?** sends are never kept. The Classic Interface's **Notify credentials** email, which
  holds a new person's password, is: don't use it while copies are kept.
- **Who can read them.** Anyone who can open the folder can read every copy, so choose one that only the people who
  should read them can open. The page lists them, with a link to change them.
- **Where the folder can be.** Inside a matter, below the matter's own folder, as any document must be: not a matter's
  own folder, a Store, a search folder or a workspace template's folder. A firm usually keeps them in a matter of its
  own, such as one for its administration. Each copy is filed by `_system` and gets its doc # as any document does.
- **When the folder goes.** While it's in the Trash, no longer exists or can no longer hold documents, no copy is kept,
  and the page says so above its settings, as do the Dashboard's Needs Attention and a count beside **Email** in the
  left pane. Restore it from the Trash, or choose another folder and save. Saving the page while its folder is in the
  Trash keeps it chosen, so restoring it is all it takes.
- **The Audit Trail** records the folder by its matter and its place, and **File Copies By** by its word.

## The Password and the Client Secret

Neither is ever shown again once saved, not even to you: the page says "Set. Leave empty to keep it." or "Not set."
beside it.

- **To change one,** type the new one and save. Left empty, the stored one stays.
- **One can't be cleared** from the page, only replaced: an empty field keeps the stored one.
- **Switching Kind keeps the other kind's secret stored.** A stored password stays when you switch to **Microsoft
  365**, and a stored client secret when you switch back to **SMTP**, though only the kind chosen is used.
- **The Audit Trail** records a changed one only as changed, never its value.

## Send Test Email

**Send Test Email** sends a short email to your own address, the one your account in Healdan has (an account with
none is refused, and says so), through the saved settings, not what's on the screen: while the page has a change
unsaved it's greyed out, and says to save or discard the change first. Healdan then says "Sent a test email to" your address, "Check that it arrived.", or that it wasn't
sent, followed by what the mail server answered, with any stored password or secret in it shown as `[hidden]`. A mail
server that doesn't answer within 30 seconds, as when **Security** doesn't match the port or a firewall drops the
connection, gets "The mail server didn't answer within 30 seconds. Check the server, port and security." Healdan then
stops waiting for that server, so the next press tries again; in the rare case where the sending can't be stopped, while
it still waits another press sends nothing and says the last test email is still waiting. Until
outgoing email counts as set up, it says "Outgoing email isn't set up yet. Save a mail server and a From address
first." and sends nothing. A test isn't recorded in the Audit Trail.

## What Isn't Here

The Classic Interface's **Settings → Outgoing Email** has two more options that Healdan doesn't offer: sending as the
person who sends rather than the From address (**Use user's email as sender**), which only the Classic Interface's own
emails could do, and **Use secure authentication**. They keep the values they have. The wording of
each email, its **Message Templates** tab, is on [Email Messages](../email-messages/).
