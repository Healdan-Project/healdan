---
title: Monitoring
weight: 12
aliases: [/admin/system/reports/]
---

The Monitoring screens show what the server is doing and what has been done in Healdan: the errors the server has
logged, its log files, the Audit Trail of who did what, the background jobs, the documents checked out and the
sessions open now. They're in
[the Admin app](../the-admin-app/), under **Monitoring** in its left pane, and only administrators see them:

- **[Errors](errors/),** at `/admin/errors`: the errors the server has logged, one row for each kind of fault, kept
  until you resolve it.
- **[Server Log](server-log/),** at `/admin/server-log`: the server's log files, followed live as they're written,
  and on its **Detail Levels** tab the parts of the server set to log more, or less, than they shipped.
- **[Audit Trail](audit-trail/),** at `/admin/audit`: sign-ins, what was done to documents, folders and accounts, and
  every change made through the Admin app, newest first. It says
  [what counts as looking at a document](audit-trail/#what-counts-as-looking-at-a-document).
- **[Background Jobs](background-jobs/),** at `/admin/jobs`: Healdan's background jobs and LogicalDOC's scheduled
  tasks, with when each last ran and how it went, and what each allows you to do.
- **[Checked Out](checked-out/),** at `/admin/checked-out`: everyone's check-outs, with who has each and what holds
  it, and **Release…**.
- **[Signed In](signed-in/),** at `/admin/signed-in`: the sessions open now, in a browser or on a device, and
  **Sign Out** for one of them.

## Counts in the Left Pane

**Errors** shows how many unresolved errors the server logged in the last 24 hours, each kind of fault counting once,
and **Background Jobs** how many jobs failed when they last ran or are overdue, as the Dashboard's Needs Attention
counts them. As with **Backends**, the counts are asked for when the Admin app opens and each time you come back to its
window, and every 30 seconds while the Dashboard is showing. Marking a fault resolved or reopening it, and each action
on a job, asks for them again at once, and the count follows; so does one of Healdan's jobs whose run ends failed, or
succeeds after failing, and a LogicalDOC task's run that **Run Now** started, the next time they're asked for. A new
fault, and a LogicalDOC task's scheduled run that fails, can take a minute or two to show, as the server works them
out afresh once a minute.

**Search Index**, beside them, shows how many documents couldn't be indexed, and follows **Try Again**, **Skip**, a
reindex's end and a waiting reindex cancelled the same way (see
[Search and Indexing](../system/search-and-indexing/#the-search-index)).

## From the Dashboard

The Dashboard's links open these screens:

- in Needs Attention, the unresolved errors open **Errors** with **Unresolved Only** ticked, and the previews given up
  on, a job that failed and a job that hasn't run when it should have open **Background Jobs**;
- in Server Health, the **Server**, **Database** and **Memory** tiles open **Server Log**, and the **Previews** and
  **Background Jobs** tiles open **Background Jobs**.

See [The Dashboard](../the-admin-app/#the-dashboard).

## When Something Goes Wrong

Start with **Errors**. It has each fault with its latest message, its stack and the documents it names, however often
it happened, and **Show in Server Log** opens the log it was written to, searching it for the first line of the fault's
latest message, for what happened around it. A job that failed says so on **Background Jobs**, with its error under its
row. The Install manual's [Troubleshooting](../../install/troubleshooting/) has what to do when the app doesn't start,
which these screens can't show.

## What Healdan Records

Healdan records, in the [Audit Trail](audit-trail/), with who did it, when and from where:

- **a fault** marked resolved, or marked unresolved again, named by its message;
- **a job** asked to run now or to stop, enabled, disabled, or given a new schedule, with the schedule before and
  after;
- **a session** signed out from Signed In, aimed at its person, with what they were signed in through. A check-out
  released from Checked Out is in the document's history, as one released from a person's page is.

A change that changes nothing, such as enabling a task that's enabled already, isn't recorded, and nothing that only
reads is: opening these screens, downloading a log and exporting the Audit Trail are recorded nowhere.

## LogicalDOC's Reports

LogicalDOC's reports are these screens, and the Trash, in Healdan:

| LogicalDOC's report | In Healdan |
|---|---|
| Last Changes | the [Audit Trail](audit-trail/), which lists what was done to documents and folders with the rest |
| Locked documents | [Checked Out](checked-out/), for check-outs. A document only locked shows a padlock in the User app, where an administrator unlocks it: see the User Guide's [Locking a Document](../../user/documents/locking-a-document/#unlocking) |
| Deleted documents, Deleted folders | the [Trash](../the-trash-and-removed-items/) |
| Tickets, API Calls | none: Healdan makes no download tickets, and has no LogicalDOC web services to record |

## In This Section

- [Errors](errors/): faults grouped by kind, resolving them, and how long they're kept.
- [Server Log](server-log/): the main log and the tasks' logs, live, **Download**, and **Detail Levels**, the level
  each part of the server logs at.
- [Audit Trail](audit-trail/): who did what, what counts as looking at a document, and **Export CSV**.
- [Background Jobs](background-jobs/): every job, and what each allows.
- [Checked Out](checked-out/): everyone's check-outs, the filters, and releasing one or several.
- [Signed In](signed-in/): the sessions open now, and signing one out.
