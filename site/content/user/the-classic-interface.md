---
title: The Classic Interface
weight: 6
---

The Classic Interface is Healdan's first web page, which is LogicalDOC's screens with Healdan's changes: its name and
logo, the doc #, matters and the search box. It's for administrators only. Everyone else works in Healdan's web app,
at `/app/`, which is where signing in takes you.

## For Administrators Only

Only members of the `admin` group can open the Classic Interface. If you aren't one:

- **Its addresses open the app.** A bookmark of it, or its address typed in, brings you to the app instead.
- **Your menu in the app** has no **Classic Interface**.
- **Nothing else changes.** Healdan Helper, the Office add-ins and the Outlook pane, shared links, and the links in
  Healdan's notification emails work as before.

Healdan checks at every request, so someone taken out of the `admin` group loses the Classic Interface at once,
without signing out. A Classic Interface page they still had open stops working, and reloading it opens the app.

## What Isn't in the App

The app does what people did in the Classic Interface day to day, such as copying documents and folders, links
between documents, restoring an earlier version, downloading several documents or a folder as one ZIP, changing who
can use a matter's folders and documents, unlocking a document and changing your password. A few things aren't in the
app, and so are open only to administrators now:

- a document's history;
- notes;
- sharing: shared links, and emailing a document from the server;
- your profile, and your messages;
- making and editing search folders;
- locking documents;
- tags, and a bookmark's own name and description (the app's My Favorites adds and removes bookmarks).

If you need one of these, ask an administrator.

## Its Links Open in the App

A link to a document from the Classic Interface, such as a **Permalink** someone sent you, opens the document in the
app, at its doc #, for everyone, administrators too. So does the Outlook pane's link to a filed email (see
[Filing Email from Outlook](../office/filing-email/)). If the document is gone, or you can't see it, the app says "Not
found, or you can't see it.", and never which. A link to a folder opens the folder. If you're signed out, you sign in
first, then the link opens.

## Where Administrators Work

Administrators start their work in the Admin app, at `/admin/`, which **Admin** in the app's menu opens. Its
Dashboard shows what needs their attention, the server's health and how Healdan is used, and they make and manage
clients, matters, their workspaces and workspace templates there. Administration's other screens are still in the
Classic Interface, and the Admin app's **Classic Interface**, at the foot of its left pane, opens them. See the Admin
Guide's [The Admin App](../../admin/the-admin-app/).

## Getting There and Back

- **To the Classic Interface:** in the app, open your menu, under your initials in the top bar, and choose
  **Classic Interface**. Only an administrator's menu has it.
- **Back to the app:** in the Classic Interface, choose **Open in Healdan** in the top bar, beside the support
  button.

You don't sign in again either way. Both pages use the one sign-in, and signing out of either signs you out of
both.

## Signing In to the Classic Interface

The Classic Interface has no sign-in screen of its own any more. An address of it, such as a bookmark, or its own
Sign Out, brings you to Healdan's sign-in page, and signing in there takes an administrator where they were going, or
to where **Start In** says, and anyone else to the app. Its Sign Out shows the page without "You've signed out.". See
[Signing In](../getting-started/signing-in/). An address that isn't secure (starting `http://`) shows no form, so you
can't sign in to the Classic Interface there either: use the secure address.

## If Signing In Takes an Administrator Here

An administrator can set Healdan to open the Classic Interface after signing in, with **Start In** in
[Healdan Settings](../../admin/healdan-settings/). It applies to administrators only: everyone else lands in the app
whatever it says. **Open in Healdan** takes an administrator to the app whenever they want it.
