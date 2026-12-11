---
title: Email Messages
weight: 4
---

**Messages**, on [Email](../email/) under **Settings** in the Admin app's left pane, at
`/admin/settings/email/messages`, holds the subject and the text of each email Healdan writes for itself. Change one
to say what your firm wants said, such as who to call about a password.

## The Messages

| Message | Sent |
|---|---|
| **Temporary password** | to a person with their temporary password, when an administrator adds them or resets their password and asks for it to be emailed, or unlinks their account from a sign-in provider; the Classic Interface's **Notify credentials** sends it too |
| **Reset link** | to a person who uses **Forgot Your Password?** on the sign-in page |
| **Emergency account sign-in** | to the people [Sign-In](../../sign-in/#the-admin-alert) names, when `admin` signs in with its password |
| **Sign-ins blocked** | to the sign-in throttle's alert recipients, when repeated failed sign-ins start a block |
| **Sign-in from a new device** | to a person who signs in from a browser or device they haven't used with Healdan before |
| **Background job report** | to a background job's report recipients each time it ends, for a job that has any |

**Edited** beside a message means its text differs from what Healdan shipped with. This page holds each message's
English text, which goes to everyone, with two exceptions. LogicalDOC's phrases (`$I18N.get(…)`) and dates are
written in each person's own language, so words you type in their place reach everyone as you typed them. And a
message that also has text in another language, written in the Classic Interface, says so under its title: people
whose language that is are sent that text, not this one.

## Changing a Message

Choose a message, change its **Subject** or its **Body**, and click **Save**. The next email is written from the new
text: nothing restarts. The Audit Trail records it as "Changed an email message", aimed at the message, with the
subject and the body before and after.

- **The body is HTML.** Write `<br/>` for a new line, `<b>…</b>` for bold and `<a href="…">…</a>` for a link.
- **Values.** Under the body, **Values This Message Can Use** lists what Healdan fills in for that message, such as
  `$user.fullName` or `$url`. Click one to put it where the cursor is. Each message has its own: the temporary password
  is a value of **Temporary password** alone.
- **Translated phrases.** `$I18N.get('clickhere')` writes one of LogicalDOC's phrases, as the shipped messages do. It
  comes out in each person's language. You can write your own words in its place, which go to everyone as typed.
- **A part that's sometimes there.** `#if($error) … #end` writes what's between only when the value has something in
  it; `#else` and `#elseif(…)` work too.
- **Dates.** A date value goes in as `$DateTool.formatDate($date)`, which writes it out.
- **Nothing else.** A message's text is a template LogicalDOC runs on the server, and LogicalDOC gives its templates
  tools that read documents, call other servers and more. Healdan keeps only text made of the things above, and
  refuses anything else when you save, naming what it found. A subject is one line of 1,000 characters at most, and a
  body 4,000.

## The Preview

**Preview** shows the message as it would arrive, with sample values in place: a person called Alex Morgan, an
address at `dms.example.com`, with LogicalDOC's phrases and dates in English. It follows what you type, before you save. A value that's often missing, such as a
job's error, has no sample, so the preview shows the message without it. Nothing in the preview runs or loads: a
picture the body links to, and colours or fonts the body sets with a `style`, show only in the real email, so use
**Send Me a Test** to see those.

## Send Me a Test

**Send Me a Test** sends the message as the preview shows it, sample values and all, to your own address, with the
text on the screen, saved or not. It answers as [Send Test Email](../email/#send-test-email) does, and needs outgoing
email set up. No copy of it is kept, and it isn't recorded in the Audit Trail.

## Restore Default

**Restore Default** puts back the subject and the body the message shipped with, after asking. It's there for a
message marked **Edited**. The Audit Trail records it as "Restored an email message's default".

## A Message Changed in the Classic Interface

The Classic Interface's **Message Templates** tab changes the same text, without Healdan's check. If a message holds
something Healdan wouldn't keep, the page shows the text with what's wrong under it and no preview. Healdan goes on
sending that text as it is until you correct it and save, or restore the default.

## What Isn't Here

The Classic Interface's **Message Templates** tab also lists `newdoc`, `checkin` and `empty`, which only the Classic
Interface sends from, and lets you add templates and write them in other languages. Healdan sends from none of the first two. Text in another language for one of the six messages is sent to people
whose language it is, in place of the text here, and Healdan doesn't check it: the message says so under its title.
