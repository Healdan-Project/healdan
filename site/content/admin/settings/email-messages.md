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
| **Temporary password** | to a person with their temporary password, when an administrator adds them or resets their password and asks for it to be emailed, or unlinks their account from a sign-in provider |
| **Reset link** | to a person who uses **Forgot Your Password?** on the sign-in page |
| **Emergency account sign-in** | to the people [Sign-In](../../sign-in/#the-admin-alert) names, when `admin` signs in with its password |
| **Sign-ins blocked** | to the sign-in throttle's alert recipients, when repeated failed sign-ins start a block |
| **Sign-in from a new device** | to a person who signs in from a browser or device they haven't used with Healdan before |
| **Background job report** | to a background job's report recipients each time it ends, for a job that has any |

**Edited** beside a message means its text differs from what Healdan shipped with, or that it has text in another
language. A message's English text goes to everyone whose language has no text of its own. LogicalDOC's phrases
(`$I18N.get(…)`) and dates are written in each person's own language either way, so a message as shipped already
reads in it; words you type in their place don't change, unless you give the message text in
[another language](#another-language).

## Changing a Message

Choose a message, change its **Subject** or its **Body**, and click **Save**. The next email is written from the new
text: nothing restarts. The Audit Trail records it as "Changed an email message", aimed at the message, with the
subject and the body before and after.

- **The body is HTML.** Write `<br/>` for a new line, `<b>…</b>` for bold and `<a href="…">…</a>` for a link.
- **Values.** Under the body, **Values This Message Can Use** lists what Healdan fills in for that message, such as
  `$user.fullName` or `$url`. Click one to put it where the cursor is. Each message has its own: the temporary password
  is a value of **Temporary password** alone.
- **Translated phrases.** `$I18N.get('clickhere')` writes one of LogicalDOC's phrases, as the shipped messages do. It
  comes out in each person's language. You can write your own words in its place, which go as typed.
- **A part that's sometimes there.** `#if($error) … #end` writes what's between only when the value has something in
  it; `#else` and `#elseif(…)` work too.
- **Dates.** A date value goes in as `$DateTool.formatDate($date)`, which writes it out.
- **Nothing else.** A message's text is a template LogicalDOC runs on the server, and LogicalDOC gives its templates
  tools that read documents, call other servers and more. Healdan keeps only text made of the things above, and
  refuses anything else when you save, naming what it found. A subject is one line of 1,000 characters at most, and a
  body 4,000.

## Another Language

**Language**, above the subject, chooses whose text you're changing. **English (everyone else)** is the text everyone
gets whose language has none of its own. The others are the languages a person can have on
[their page](../../users-and-groups/#a-persons-page), and any the message already has text in, such as one written
before Healdan had this page. One marked **(sent the English text)** has none yet.

- **To give a language its own text,** choose it, change the English text shown to start from, and **Save**. People
  with that language are sent it from the next email on. The preview and **Send Me a Test** write LogicalDOC's phrases
  and dates in that language.
- **To take it away,** click **Remove Italian**, say, at the bottom, which asks first. Those people are sent the English
  text again. The Audit Trail records it as "Removed an email message's text in a language".

Changing the English text changes no other language's. While a change isn't saved, **Language** is greyed out: save or
discard it first.

## The Preview

**Preview** shows the message as it would arrive, with sample values in place: a person called Alex Morgan, an
address at `dms.example.com`, with LogicalDOC's phrases and dates in the language you're changing. It follows what you type, before you save. A value that's often missing, such as a
job's error, has no sample, so the preview shows the message without it. Nothing in the preview runs or loads: a
picture the body links to, and colours or fonts the body sets with a `style`, show only in the real email, so use
**Send Me a Test** to see those.

## Send Me a Test

**Send Me a Test** sends the message as the preview shows it, sample values and all, to your own address, with the
text on the screen, saved or not. It answers as [Send Test Email](../email/#send-test-email) does, and needs outgoing
email set up. No copy of it is kept, and it isn't recorded in the Audit Trail.

## Restore Default

**Restore Default** puts back the English subject and body the message shipped with, after asking. It's there when the
English text differs from them. The Audit Trail records it as "Restored an email message's default".

## A Message Healdan Wouldn't Keep

A message whose text was changed before Healdan had this page can hold something Healdan wouldn't keep. The page then
shows the text with what's wrong under it and no preview. Healdan goes on sending that text as it is until you correct
it and save, or restore the default. Text in another language is removed instead.

## What Isn't Here

- **LogicalDOC's other templates,** such as `newdoc`, `checkin` and `empty`, and templates of your own. Healdan sends
  from none of them, so they aren't listed.
