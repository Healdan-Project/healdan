---
title: Firm
weight: 1
---

**Firm**, under **Settings** in the Admin app's left pane, at `/admin/settings/firm`, holds what a matter is called and
the settings for documents that apply across the firm. Save, Discard, the Audit Trail's row and what happens when two
administrators save are as every Settings page has them: see [How a Settings Page Works](../#how-a-settings-page-works).

## What a Matter Is Called

| Setting | What it does |
|---|---|
| **One of Them**, **Several** | your firm's word for a matter, such as Matter and Matters, or Project and Projects, each at most 50 characters. It shows in the User app (its left pane's **Recent** and **My** lists, the scope picker, New Matter and the right-click menus), in the Admin app's screens and its left pane, and as the Matter property's label. The apps take it the next time a page of theirs loads, and the Classic Interface at the next sign-in. "Client" can't be changed |
| **Matter Numbers** | **Start Again for Each Client**, or **Firm-Wide**: see [Matter Numbers](../../clients-and-matters/#matter-numbers). **Firm-Wide** is refused while two clients share a matter number, and the page says so before you save, naming the numbers shared, such as "Firm-wide numbering is refused while two clients share a number. Shared now: 1: 998.1, 999.1." |

## Documents

| Setting | What it does |
|---|---|
| **Default Class** | the Class a new document gets where its folder sets none, chosen from the Classes there are, which [Properties](../properties/) keeps. Renaming the Default Class there renames it here too. "Docs" to begin with. If the Class it names is no longer one, the page says so, as "Research is no longer a Class. Choose another.", and Save waits until you choose another |
| **Next Document Number** | the doc # the next document filed gets. It's shown, not typed: **Raise…** beside it changes it (below). It can only go up |
| **Recent Lists Look Back** | how many days of a person's work their Recent Matters, Recent Documents and Recent Folders lists cover, from 1 to 3,650. 30 to begin with |

### Raising the Next Document Number

**Raise…** opens **Raise the Next Document Number**, which says the number the next document gets now. Type a higher
one in **New Next Document Number**, at most 999,999,999,999, and press **Raise to** and the number, such as **Raise to
10,000**, to start numbering from it, for example after a trial. Documents filed from then on are numbered from the new
number, which can't go down again: there's no undo. Healdan says "The next document number is now 10,000.", and the
Audit Trail records it as "Raised the next document number". It's saved at once, apart from the page's **Save**.
