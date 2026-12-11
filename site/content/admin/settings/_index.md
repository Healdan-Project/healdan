---
title: Settings
weight: 9
---

Healdan's settings for the whole firm are in [the Admin app](../the-admin-app/), under **Settings** in its left pane,
one page for each part:

- **[Firm](firm/),** at `/admin/settings/firm`: what a matter is called, how matters are numbered, the Default Class,
  the next document number and how far back the Recent lists look.
- **[Passwords and Sessions](passwords-and-sessions/),** at `/admin/settings/access`: the rules for a password, when
  it expires, when an idle browser is signed out, how long a device stays signed in, how often a provider sign-in is
  checked again, and the other sites allowed to call the API.
- **[Email](email/),** at `/admin/settings/email`: the mail server Healdan sends through, and its From address, with
  **Send Test Email**. Its **[Messages](email-messages/)**, at `/admin/settings/email/messages`, hold the wording of
  each email Healdan sends.
- **[Documents](documents/),** at `/admin/settings/documents`: the largest file, the file types refused, the largest
  Office file to preview, how much one Copy To… and one Download as ZIP take, and how long removed items are kept.
- **[Properties](properties/),** at `/admin/settings/properties`: the Class and Subclass lists, the properties your
  firm adds to every document and folder, and the built-in ones. Unlike the others, it has no **Save**: each change is
  made at once.
- **[Indexing](../system/search-and-indexing/#indexing-settings),** at `/admin/settings/indexing`: which files' text
  is indexed, what happens when a file's text can't be read, and how hard the Indexer works.
- **[About](../system/system-information/#about),** at `/admin/settings/about`: what Healdan is and what it runs on,
  its parts, its environment and the open-source notices, with **Download as a Report**. It only reads, so it has no
  **Save**.

Only administrators see them, as the rest of the Admin app.

## How a Settings Page Works

Every Settings page but [Properties](properties/), which makes each change at once, and
[About](../system/system-information/#about), which only reads, works the same way.

- **One Save for the page.** Change what you need, then **Save**, under the page. Healdan checks every field first,
  and saves them all or none. **Save** stays greyed out until something has changed, and while a field holds a value
  Healdan would refuse, which the page says beside it, such as "Enter 1 or more.". A number is digits, with a decimal
  point where its unit allows a part of one. A refusal from the server is said beside its field the same way, above
  **Save** for a setting with no place of its own beside it, and "Nothing was saved. Put right what's said beside the
  fields." says nothing on the page was saved. "Saved the Firm settings." and so on say a save worked.
- **Discard** shows while something has changed, and puts the page back as it's stored.
- **Leaving asks first.** Opening another page with a change unsaved asks first: **Discard Changes** leaves without
  them, and **Cancel** stays on the page with them. Reloading the page or closing its tab makes the browser ask.
- **A number says its unit,** such as **MB**, **days** or **minutes**, and what 0 means where 0 is special, as "0 means
  never." or "0 means no limit.".
- **A password or secret is never shown,** not even to you: the page says "Set. Leave empty to keep it." or "Not set."
  beside it. Type one to replace it.
- **A save that can't be written keeps nothing.** Some settings are kept in Healdan's configuration file,
  `context.properties`, in the configuration volume. If Healdan can't write that file, the page says "Nothing was
  saved: Healdan couldn't write its settings file. Your changes are still here, so you can try again.", and none of
  the page's settings change, those kept in the database included. What you typed stays on the page.
- **A setting fixed in `context-override.properties` isn't saved here.** That file, if you've made one beside
  `context.properties` in the configuration volume, takes the place of what the page saves for each setting it names.
  A save that changes one of those is refused, and nothing on the page is saved: the page names the file and the
  settings, as "context-override.properties sets default.smtp.host, which takes the place of what this page saves, so
  nothing was saved. Change it there.". Change them in that file, or take them out of it. A setting it names that you
  leave as it is doesn't stop a save.
- **Each save is one row in the Audit Trail,** among its **Administration** rows: "Changed settings", aimed at the
  page by its name, with each field that changed, its old value and its new one, such as
  `largestFileMb: 100 → 50`, and a password or secret only as changed, as `password: changed`. A save that changes nothing isn't recorded.
  See [Audit Trail](../monitoring/audit-trail/).
- **Two administrators, or two windows:** the later save wins, as on the Admin app's other pages. A page reads its
  settings again each time you come back to its window, so it shows what's stored now, another administrator's save
  included, in every field you haven't changed.

{{< callout type="info" >}}
The Classic Interface's **Administration → Healdan → Settings**, **Settings → Outgoing Email**, **Settings → GUI
Settings**, **Settings → Search and Indexing** and **Access Control → Security** change some of the same settings, through the same rules, as these
pages, and stay while administrators can still open the Classic Interface. Whichever saves later wins. A page here
shows the other's change once it reads its settings again, as when you come back to its window.
{{< /callout >}}

## Which Classic Screens They Replace

| In the Classic Interface | Now |
|---|---|
| **Healdan → Settings**: the matter labels, Numbering, Default Class, the Recent Matters window and the next doc # | [Firm](firm/) |
| **Healdan → Settings**: the two device sign-in limits and the API origins | [Passwords and Sessions](passwords-and-sessions/) |
| **Healdan → Settings**: Removed Items Kept | [Documents](documents/) |
| **Healdan → Settings**: Start In | still there: it chooses only whether administrators land in the Classic Interface, and goes when it does |
| **Settings → Outgoing Email** | [Email](email/), with its copies of sent email, but not sending as the person, which only the Classic Interface's own emails could do |
| **Settings → Outgoing Email → Message Templates** | [Email Messages](email-messages/), for the six emails Healdan sends. Templates only the Classic Interface sends from, new templates and other languages aren't there |
| **Access Control → Security**: the password rules, expiry and history, and the session timeout | [Passwords and Sessions](passwords-and-sessions/). Its other fields aren't shown anywhere and keep their values: a wrong value there locks people out |
| **Settings → GUI Settings**: Upload max. size, Disallowed extensions and Max. preview file size | [Documents](documents/) |
| **Settings → GUI Settings**: Session timeout and Show lost password link | [Passwords and Sessions](passwords-and-sessions/) |
| **Document metadata → Templates**: the **Healdan profile** template and attribute set, with the Class and Subclass lists | [Properties](properties/). Don't use LogicalDOC's screens for the Healdan profile: see [Properties](properties/) |
| **Settings → Search and Indexing**: the include and exclude patterns, On error, mark unindexable, Ignore content error, Parsing Timeout, Max Text and Threads | [Indexing](../system/search-and-indexing/#indexing-settings). The patterns for properties only, Sorting, Batch, the filters, languages and parsers' aliases aren't anywhere in the Admin app, and keep their values: see [What Isn't on the Indexing Page](../system/search-and-indexing/#what-isnt-on-the-indexing-page) |
| **System → General**: Plugins and Environment | [About](../system/system-information/#about), whose Environment masks more |
| **System → General**: the **Log** tab's level for each part of the server | [Detail Levels](../monitoring/server-log/#detail-levels), on the Server Log, which keeps a level across restarts |

The limits that had no screen, how much one **Copy To…** and one **Download as ZIP** take, are on
[Documents](documents/) now. See also [Healdan Settings](../healdan-settings/) and
[Interface Settings](../system/interface-settings/) for what stays in the Classic Interface.
