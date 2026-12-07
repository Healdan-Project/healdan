---
title: The Classic Interface
weight: 6
---

The Classic Interface is Healdan's first web page, which is LogicalDOC's screens with Healdan's changes: its name and
logo, the doc #, matters and the search box. Healdan's newer web app, at `/app/`, is where signing in takes you.
The app doesn't have everything yet, so the Classic Interface is still there for what it lacks.

## What's Still There

Everything the app doesn't do yet is in the Classic Interface, such as the screens for notes, tags, sharing a
document, locking, your profile and your messages. Changing your password, unlocking a document, downloading
several documents or a folder as one ZIP, and changing who can use a matter's folders and documents are in the app.

## Its Links Open in the App

A link to a document from the Classic Interface, such as a **Permalink** someone sent you, opens the document in the
app, at its doc #. So does the Outlook pane's link to a filed email (see
[Filing Email from Outlook](../office/filing-email/)). If the document is gone, or you can't see it, the app says "Not found, or you
can't see it.", and never which. A link to a folder opens the folder. If you're signed out, you sign in first, then
the link opens.

## For Administrators

Administrators now start their work in the Admin app, at `/admin/`, which **Admin** in the app's menu opens. Its
Dashboard shows what needs their attention, the server's health and how Healdan is used, and they make and manage
clients, matters, their workspaces and workspace templates there. Administration's other screens are still in the
Classic Interface, and the Admin app's **Classic Interface**, at the foot of its left pane, opens them. See the Admin
Guide's [The Admin App](../../admin/the-admin-app/).

## Getting There and Back

- **To the Classic Interface:** in the app, open your menu, under your initials in the top bar, and choose
  **Classic Interface**.
- **Back to the app:** in the Classic Interface, choose **Open in Healdan** in the top bar, beside the support
  button.

You don't sign in again either way. Both pages use the one sign-in, and signing out of either signs you out of
both.

## Signing In to the Classic Interface

The Classic Interface has no sign-in screen of its own any more. An address of it, such as a bookmark, or its own
Sign Out, brings you to Healdan's sign-in page, and signing in there takes you where you were going, or to where
**Start In** says. Its Sign Out shows the page without "You've signed out.". See
[Signing In](../getting-started/signing-in/). An address that isn't secure (starting `http://`) shows no form, so you
can't sign in to the Classic Interface there either: use the secure address.

## If Signing In Takes You Here

Your administrator can set Healdan to open the Classic Interface after signing in, with **Start In** in
[Healdan Settings](../../admin/healdan-settings/). **Open in Healdan** then takes you to the app whenever you want it.
