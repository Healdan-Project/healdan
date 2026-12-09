---
title: Interface Settings
weight: 2
---

How the Classic Interface looks and behaves for everyone is set under **Administration → Settings → GUI Settings**.
Each tab has its own **Save**. Others see a change after they next sign in.

The settings there that the User app and the Healdan Helper follow are in the Admin app now, which changes them
through the same rules, and whichever saves later wins:

| In the GUI Settings tab | In the Admin app |
|---|---|
| Upload max. size | **Largest File** on [Documents](../../settings/documents/) |
| Disallowed extensions | **File Types Refused** on [Documents](../../settings/documents/) |
| Max. preview file size | **Largest Office File to Preview** on [Documents](../../settings/documents/) |
| Session timeout | **Sign Out a Browser Left Idle After** on [Passwords and Sessions](../../settings/passwords-and-sessions/) |
| Show lost password link | **Offer Forgot Your Password?** on [Passwords and Sessions](../../settings/passwords-and-sessions/) |

## The GUI Settings Tab

The tab holds about sixty settings. Apart from the five above, Healdan's own apps don't use them, so the Admin app
doesn't show them: they change the Classic Interface, which is for administrators only. These are the ones a firm is
most likely to have changed:

| Setting | What it changes |
|---|---|
| Welcome message | a message everyone sees when they sign in to the Classic Interface. Empty to begin with |
| Preview timeout | how long a preview may take to open, in seconds |
| On double click | whether double-clicking a document downloads it or opens its preview |
| Document Tab | which of a document's tabs opens first: **properties** or **preview** |
| Note max size | the longest note anyone can add to a document, in characters |
| Lock on editing | locks a document while someone changes its properties, so two people can't change them at once |
| Ask comment on save | asks for a comment each time someone saves a document's properties. Off to begin with |
| Save Login | LogicalDOC's **Remember me**. Healdan's sign-in page has none, so it does nothing there |
| Show language in login | LogicalDOC's language picker. Healdan's sign-in page has none, so it does nothing there |

## The Grids Tab

**Columns in the Documents screen** and **Columns in the Search screen** are the columns everyone sees until they
choose their own. **Page size** and **Search hits** set how many documents a list shows at once.

Healdan's first start adds **Doc #**, **Author** and **Class** to the Documents screen, and **Doc #** and the
client's name (`clientname`) to the Search screen.

{{< callout type="warning" >}}
Keep each property someone might want as a column in one of the two lists. Saving the tab also sets which
properties the lists of documents carry: only those in either list. A property in neither shows empty in the
Documents and Search screens, even for someone who adds its column themselves.
{{< /callout >}}

## The Dashlets Tab

Dashlets are the small windows people can put on their **Dashboard**, such as **Documents checked out**. Each one
is a query. Change them with care: a dashlet's query isn't checked against permissions, so one that lists more than
a person's own documents shows them documents they can't open.

## The Languages Tab

The languages the web page can be shown in. Right-click a language and choose **Disable** to stop people choosing
it.
