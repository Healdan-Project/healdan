---
title: Checked Out
weight: 5
---

**Checked Out**, under **Monitoring** in [the Admin app](../../the-admin-app/)'s left pane, at `/admin/checked-out`,
lists every document checked out now, everyone's, the oldest check-out first. It's where you find a check-out left
behind, by someone who's away or on a computer they no longer use, and release it. Documents that are only locked,
without a check-out, aren't listed: such a document shows a padlock in the User app, where an administrator unlocks
it (see the User Guide's [Locking a Document](../../../user/documents/locking-a-document/#unlocking)).

## The List

| Column | What it shows |
|---|---|
| Doc # | the document's number, as "# 10412" |
| Title | its name |
| Matter | its matter, which opens the matter's page; empty for a document in no matter. The heading takes your install's word for matters |
| Checked Out To | who has it checked out, which opens their page |
| Held By | the computer that holds it, named as its sign-in is, such as "Healdan Helper on MacBook", with the app after it, as in "Healdan Helper on MacBook, in Word"; or **The browser**, for a check-out from the web page, which no computer holds |
| Since | when it was checked out. A check-out more than 30 days old is marked, and says after its date how many days ago, as in "41 days ago" |

Click **Doc #**, **Title**, **Checked Out To** or **Since** to sort by it, and again to reverse the order; **Since**
sorts the newest first at its first click. The list comes 100 rows at a time, the next as you scroll to its end, and
the count beside the title, such as "5 Documents", is how many there are in all.

**Since** moves on when its holder saves to Healdan and keeps it checked out, as the Healdan Helper does at each save
from Word, so an old date means nothing has been saved for that long.

## Filters

The funnel at the right of the title's line opens the filters (see [Filters](../../the-admin-app/#filters)):

- **Person:** type part of a name or username, and choose the person. Anyone the Users list lists is offered, those
  who have left too.
- **Matter:** type part of a matter's number, its name or its client's name, and choose the matter. The field takes
  your install's word for matters, as the column does.
- **Older Than:** **7 Days**, **30 Days** or **90 Days** keeps the check-outs older than that; **Any Age** keeps them
  all.

The page's address keeps the filters and the order, so a link to it, or Back from
a person's page, opens the same list. With nothing checked out the list says "Nothing is checked out.", and with
nothing matching the filters, "No check-out matches these filters."

## Releasing a Check-Out

**Release…**, at the end of a row, asks first, in the words a person's page uses: for a check-out a computer holds,
"Priya Nair's check-out ends. What they haven't saved to Healdan from Healdan Helper on ThinkPad is lost, and Healdan
Helper on ThinkPad can't save to it again."; for one from the web page, that what they haven't saved to Healdan is
lost. **Release** ends the check-out, as the person's own **Release** in the User app does, and Healdan says "Released"
with the document's title.

To release several at once, choose their rows (click one, then Shift-click or Ctrl-click, ⌘-click on a Mac, to add
others, or use the arrow keys with Shift), and click **Release Chosen…** above the list. The question names each
document, who has it and the computer that holds it, and says that what each holder hasn't saved to Healdan is lost.
They're released one after the other, every one of them. Those released are said in a toast, and so is one whose
document has gone since the list was read, as "Letter to Counterparty.docx is no longer checked out". One Healdan
refuses stays in the question with the reason under it, as when your own check-out has moved to another of your
computers since the list was read, and **Release** tries those again, only those. A document checked in meanwhile
counts as released, as there's nothing left to release. Sorting the list or changing a filter lets the chosen rows go.

The release is recorded in the document's history, as a release from a person's page is. Your own check-out, held on
one of your computers, is released the same way, as the User app releases one held elsewhere.

Telling the person first is kind: whatever they haven't saved is lost. If they have the file open in LibreOffice, their
copy is kept, and they can file it as a new document: see
[Your Check-Out Ended](../../../user/office/when-things-go-wrong/#your-check-out-ended) in the User Guide.

## When It Can't Be Read

If Healdan can't be read when the list asks again, as when you come back to its window, the list keeps what it showed,
with "Couldn't refresh this, so it shows what was read last." and **Try Again**.
