---
title: Documents
weight: 5
---

**Documents**, under **Settings** in the Admin app's left pane, at `/admin/settings/documents`, holds the limits on what
people file, copy and download, and how long removed items are kept. Save, Discard, the Audit Trail's row and what
happens when two administrators save are as every Settings page has them: see
[How a Settings Page Works](../#how-a-settings-page-works). Each change applies to the next request, with no restart.

## Filing

| Setting | What it does |
|---|---|
| **Largest File** | the largest file anyone can file or save as a version, in MB, 1 or more. 100 to begin with. A bigger one is refused, in the User app's filing tray as "That file is too large.", and so it is for the Healdan Helper's saves and an email filed from Outlook |
| **File Types Refused** | the kinds of file nobody can file, by their extensions, separated by commas, such as `exe, bat`, each without a dot or a space, and in the letters of Western European languages, as LogicalDOC's settings file keeps no others. Healdan keeps them in lower case. Empty refuses none. `exe, iso` to begin with |
| **Largest Office File to Preview** | the largest file that gets a preview, in MB, [Office previews](../../office-previews/) included. 0 means no limit, as to begin with |

## Copying, Downloading and Removing

| Setting | What it does |
|---|---|
| **Copy To… Takes at Most** | the most documents a folder's **Copy To…** copies, counting only those the person can copy. A folder that holds more is refused before anything is made. 50 to begin with. A copy takes about 1.2 seconds a document, in one request, so a higher limit can outlast a reverse proxy's timeout: see [Known Limitations](../../../install/known-limitations/#the-user-app) |
| **Download as ZIP Takes at Most** | the most documents one **Download as ZIP** takes, 1,000 to begin with |
| **A ZIP Holds at Most** | the most a ZIP's files may add up to before they're zipped, in MB, for one **Download as ZIP**. 2,048 (2 GB) to begin with |
| **Removed Items Kept** | how many days an administrator can still restore an item removed from the Trash, before the nightly job destroys it for good, from 1 to 365. 30 to begin with. A change applies to everything already removed, not only to what is removed after it. See [The Trash and Removed Items](../../the-trash-and-removed-items/) |

A folder's copy and a ZIP also stop at 1,000 folders, which isn't a setting. See the User Guide's
[Copying, Moving and Deleting](../../../user/documents/copying-moving-and-deleting/) and
[Downloading Documents](../../../user/documents/downloading-documents/).
