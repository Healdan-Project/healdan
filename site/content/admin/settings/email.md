---
title: Email
weight: 3
---

**Email**, under **Settings** in the Admin app's left pane, at `/admin/settings/email`, holds the mail server Healdan
sends email through. Until it's set up, nothing Healdan tries to send goes out: [Outgoing Email](../../system/outgoing-email/)
says what Healdan sends, and when email counts as set up. Save, Discard, the Audit Trail's row and what happens when two
administrators save are as every Settings page has them: see [How a Settings Page Works](../#how-a-settings-page-works).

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

The Classic Interface's **Settings → Outgoing Email** has three more options that Healdan doesn't use: keeping a copy of
every email sent as a document (**Target folder**, **Foldering**), sending as the person who sends rather than the From
address (**Use user's email as sender**), and **Use secure authentication**. They keep the values they have. Its **Message
Templates** tab, the wording of each email, is still there: see
[Message Templates](../../system/outgoing-email/#message-templates).
