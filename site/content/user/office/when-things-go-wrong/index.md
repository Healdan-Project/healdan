---
title: When Things Go Wrong
weight: 8
---

The helper's first rule is that nothing you save is lost. When something goes wrong, it keeps your work on your Mac
and tells you, through a notification or, when it needs an answer, a window of its own.

## Healdan Can't Be Reached

You're offline, or the server is down, when you save.

- **Your save is safe.** LibreOffice saves to your Mac as usual, and the document stays checked out to you.
- **The helper keeps trying.** A notice says "A save is waiting for Healdan", and the helper's menu shows how many
  saves are waiting.
- **When Healdan is back,** the helper sends them, in order, and says "Your saves have reached Healdan." The title
  bar moves on to your last save, however long Healdan was away.
- **Restarting is safe.** If your Mac restarts first, the helper finds the waiting saves when it starts again and
  sends them.

Opening a document needs Healdan, so that has to wait. So do the Healdan tab's buttons in Word, Excel and PowerPoint,
which Office loads from Healdan: until it's back, they show Office's own "Sorry, we can't load the add-in". **⌘S**
still saves a Healdan document, as above.

## The Helper Isn't Running

You quit it, or haven't signed in since your Mac started.

- **LibreOffice's Open and Save** show LibreOffice's own boxes, with a notice that the helper isn't running.
- **In Word, Excel and PowerPoint,** a Healdan button opens a Healdan window that says so (see
  [What the Healdan Window Says](#what-the-healdan-window-says)). Office's own Open and Save work as ever, and a save
  on a Healdan document goes to the copy on your Mac, as below.
- **A save on a Healdan document** is still kept on your Mac, and goes to Healdan once the helper is running again.
  The title bar then moves on to your last save, however long the helper was away.
- **The notice goes by itself** once LibreOffice hears from the helper again, such as when your kept save reaches
  Healdan, or when you next use a Healdan command.

Start **Healdan Helper** from your Applications folder.

## What the Healdan Window Says

When a button on the Healdan tab can't do what you asked, or has something to tell you, a small Healdan window opens
over the document with the reason. Close it when you've read it. It's the same for Word, Excel and PowerPoint.

| It says | What to do |
|---|---|
| This app isn't paired with Healdan Helper yet | Type the code the helper shows, and choose **Pair**: see [Pairing Again](#pairing-again) |
| Healdan Helper isn't running, or Microsoft Office isn't set up in it | Start **Healdan Helper** from your Applications folder, and sign in. If its menu offers **Set Up Microsoft Office…**, choose it: see [Setting Up Microsoft Office](../installing-the-helper/#setting-up-microsoft-office) |
| Healdan Helper is signed out, or still starting up | Choose **Sign In…** in the helper's menu, or wait a moment, then press the button again |
| Healdan Helper works with a different Healdan server than this one | The helper is signed in to another server than the one that deployed the add-in. Sign it in to this server: see [Settings](../installing-the-helper/#settings) |
| This add-in needs a newer Healdan Helper | Install the newer disk image over the old one, as your administrator tells you |
| Healdan Helper finished, but its answer was lost | Check the document in Healdan, by its doc # or its matter, before pressing the button again: it may already have been filed |
| Healdan Helper couldn't find the document you pressed that in | Click in the document, then press the button again |
| Healdan Helper no longer has that save | It was used, or took too long. Press **Save to Healdan** again |
| The document is filed, but the add-in couldn't take its hidden mark out of the document | Nothing: it does no harm |
| This document is too large for the add-in to send to Healdan Helper | Save it on your Mac with the app's own Save As, and upload it in the Healdan web page instead |
| Healdan Helper is still busy with this app's earlier requests | Finish or cancel any Healdan window that's open, wait a moment, then press the button again |
| This document isn't open from Healdan, so there's no version to add to | Use **Save to Healdan** to file it first |
| This is a read-only copy, so it can't be saved as a new version | Use **Save as New Document** instead |
| Microsoft Office didn't do what the add-in asked | Try again. If it keeps happening, tell your administrator what the brackets say |
| Microsoft Office wouldn't let the add-in keep its pairing | Quit the app, open it again, and pair again. If it keeps happening, tell your administrator |
| This document gets its doc ID once it's saved to Healdan | Nothing: the footer shows the doc ID from the time you use **Save to Healdan** |
| Healdan Helper didn't understand the add-in, or answered with something the add-in didn't expect | Update Healdan Helper, as your administrator tells you, if it keeps happening |
| Healdan Helper hit a problem | Its log has the details: see [Asking for Help](#asking-for-help) |
| Healdan Helper turned the request away, because it didn't come from this computer | Tell your administrator: something between Office and the helper changed the request |
| Use Word's own Save As to save it on this computer, or Use Word's own Open to open a file on this computer | You chose **Save to Local Computer** or **Open from Local Computer** in the helper's window: use the app's own Save As or Open for that. It names Excel or PowerPoint when you're in them |
| Healdan's buttons work in the desktop apps only | You're in Word, Excel or PowerPoint on the web. Use the desktop apps on your Mac |

## The Healdan Tab Is Missing

- **It hasn't arrived yet.** Microsoft delivers an add-in to each person's apps in its own time, which can be hours
  after your administrator deployed it. Check again later.
- **You aren't signed in to Office** with your organisation's Microsoft 365 account. The add-in comes with that account.
- **Your administrator didn't give it to you.** They can add you in Microsoft 365's admin centre: see
  [Deploying the Add-in](../../../install/office-integration/#deploying-the-add-in).
- **The tab is greyed out** in a window holding an OpenDocument file, such as `.odt`. Office turns Healdan's add-in off
  for those. Open the document in LibreOffice, where the Healdan menu works for it.

## A Button Seems to Do Nothing

The helper may have a window open that you can't see, such as Save to Healdan, Open from Healdan or Properties, behind
your other windows. The button waits for as long as that window is open. When one is waiting, the helper's icon in the
menu bar shows its dot, and the helper is in the Dock. Bring the window back and finish or cancel it, in any of these
ways:

- Choose the window's line at the top of the helper's menu, such as **Save as New Document…**.
- Click the helper's icon in the Dock.
- Choose the helper with ⌘Tab.

Word, Excel and PowerPoint may also be showing a prompt for access to the helper's `Copies` folder: see
[The First Save in Each App](../saving-to-healdan/#the-first-save-in-each-app).

## Pairing Again

An app asks for a new code when it has lost its pairing: Office's cache was cleared, or you chose **Forget** for the
app in the helper's Settings. Press a Healdan button, and type the code as the first time: see
[Pairing Word, Excel, PowerPoint and Outlook](../installing-the-helper/#pairing-word-excel-powerpoint-and-outlook).

- **Wrong codes are counted.** Three wrong tries cancel a code, and nine wrong codes in a row make the helper stop
  showing codes for ten minutes.
- **Another person's helper on the same Mac** may answer instead of yours: see
  [Known Limitations](../../../install/known-limitations/).

## LibreOffice or Your Mac Crashes

The document stays checked out to you, and your local copy is kept as you last saved it. Within about ten seconds of
LibreOffice going, or as soon as the helper starts after your Mac restarts, this window opens:

![The crash window: Healdan's mark with a warning triangle, and the headline Subscription Agreement – Draft #32 v2.0 closed unexpectedly. It's still checked out to you, and your local copy is kept. With the Send and Check In and Reopen buttons](after-a-crash.png)

- **Reopen** opens your kept copy, with what you last saved, and carries on as before. The helper checks with
  Healdan first that the document is still checked out to you: see [Reopening After a Crash](#reopening-after-a-crash).
- **Send and Check In** sends what Healdan hasn't had yet, and checks the document in.
- **Closing the window** decides nothing: the document stays in the helper's menu, marked "(closed unexpectedly)",
  until you choose it, which reopens it. The helper's icon in the menu bar shows a dot until you choose the
  document.

A read-only copy has nothing to lose: the window says so, and offers **Remove Copy**.

## Word, Excel or PowerPoint Crashes

The same window opens when Word, Excel or PowerPoint goes away with a Healdan document open: the document stays
checked out to you, and your local copy is kept as you last saved it.

Word keeps more than that. When it starts again, it reopens the document by itself, with what you'd typed since your
last save, as "… - Recovered". Its own Save would ask where to save it, as Word treats a recovered document as one
that was never saved. You don't need to:

- **The helper saves it back by itself,** over your local copy, once Word has it open again, and sends it to Healdan
  as your next save. The crash window then goes by itself, the title moves on, and you carry on as before.
- **Until then, Reopen,** in the crash window, starts Word, which brings the recovered document back, and the helper
  saves it in the same way. Opening the document from Healdan does the same. If Word brings nothing back, as when it
  hadn't kept what you'd typed yet, your local copy opens as you last saved it.
- **Before Word has it open again, Send and Check In** sends what you last saved, and checks the document in. From
  the moment Word has it open again, even before the helper has saved it back, Send and Check In doesn't check it in
  under its open window, and says so: close the window, and that checks it in.

If Excel or PowerPoint brings a document back by itself in the same way, the helper saves it back too.

## CoffeePDF Quits Unexpectedly

[CoffeePDF](https://github.com/coffeemuse/CoffeePDF) quitting or crashing with a PDF open gives the same window as
[LibreOffice's](#libreoffice-or-your-mac-crashes): the PDF stays checked out to you, and your local copy is kept as you
last saved it. CoffeePDF doesn't bring back what you'd done since your last save, so there's nothing for the helper to
save back.

- **Reopen** opens your kept copy in CoffeePDF again, with what you last saved, and carries on as before.
- **Send and Check In** sends what Healdan hasn't had yet, and checks the PDF in.

A PDF opened read-only in CoffeePDF has nothing to lose: it goes from your Mac when its window closes, or at the latest
once CoffeePDF has quit.

## Reopening After a Crash

A document's check-out can end while its app is away, such as when someone unlocks it in the web page. So before your
kept copy reopens, from the crash window's **Reopen**, the helper's menu, **Open from Healdan** or the web page's **Open**, the
helper asks Healdan whether the document is still checked out to you. It asks too when Word, Excel or PowerPoint brings
your work back by itself, before that goes to Healdan:

- **It is:** the copy reopens, and carries on as before.
- **Nobody has it now, and nothing newer was stored:** the helper checks it out to you again, and the copy reopens and
  carries on as before.
- **Someone else has it, you have it on another computer, someone stored newer content, or the document has been
  deleted or you can't open it any more:** the copy still reopens, with your work in it, and at once a notice says "It
  can't be saved to Healdan any more. Your copy is kept: use Save as New Document to file your changes." You know
  before you work on it: see [Your Check-Out Ended](#your-check-out-ended). The helper doesn't move the check-out back
  from your other computer, as you may have the document open there.
- **Healdan can't be reached, or doesn't answer within a few seconds:** the copy reopens all the same. If its check-out
  had ended, your first save tells you.

## Your Check-Out Ended

While you had the document open, its check-out ended:

- it was checked in or unlocked in the web page, by you or an administrator, or an administrator released it from
  your page in the Admin app;
- you released it from **Checked Out to Me** in the app, as for a lost computer (see
  [Your Check-Out on Another Computer](../../documents/checking-out-and-checking-in/#your-check-out-on-another-computer));
- you chose **Edit Here Instead** for it on another of your computers.

Your next save, or closing the window, is then refused, so it can't land on a document that's moved on. A notice says
"It can't be saved to Healdan any more. Your copy is kept: use Save as New Document to file your changes." If the app
crashed first, the helper checks as you reopen the copy, so the notice can come then: see
[Reopening After a Crash](#reopening-after-a-crash).

- **While it's open:** choose **Healdan › Save as New Document…** to file your changes as a new document.
- **If you've closed it:** the helper's menu lists it under **Not Yet in Healdan**. Choose it there to open your kept
  copy as it is, with no check-out, then choose Save as New Document. Opening the document again from Healdan opens
  the kept copy too, rather than downloading over it.

The copy stays on your Mac, and in that list, until you've filed it or its changes have reached Healdan.

## Someone Changed It in the Web Page

Anyone who may edit a document can change its properties or rename it in the web page while you have it open. Your
next save then starts from a version Healdan has moved past.

- **If only the properties or the name changed,** the helper sends your save again on top of them, by itself.
- **If someone stored newer content,** your save isn't sent over it. Your copy is kept, and you're told to use Save as
  New Document.

## Signed Out or Signed In Again

When your sign-in stops working (you changed your password, you revoked it in
[Signed-in Devices](../../getting-started/signed-in-devices/), the helper wasn't used for a long time, or your account
at your firm's sign-in provider was turned off), the helper says "Sign in to Healdan again. Your saves wait on this
computer until you do", and shows the Sign In window, which says "Your sign-in ended. Sign in again." If the helper
wasn't running when the sign-in ended, the Sign In window says so the next time it starts. If you then quit the
helper without signing in, it doesn't say so again. The documents you have open stay checked out to this Mac.

Healdan doesn't tell the helper why the sign-in ended, so the window doesn't say either. If you can't sign in again,
ask your administrator.

The helper also shows the Sign In window, once, when the sign-in in your keychain wasn't made for it: the first time
an updated helper starts, if the sign-in is from a version that didn't record which copy of the helper it belongs to,
or after the helper's files were deleted from your Mac. It never uses such a sign-in, as Healdan would then take this
Mac's check-outs for another computer's, and it signs it out. That window doesn't say your sign-in ended, as Healdan
didn't end it.

## A Link Didn't Open

When **Open** in the web page doesn't open anything:

- **Nothing at all happened:** the helper isn't installed, or your browser didn't hand the link over. See
  [Installing the Healdan Helper](../installing-the-helper/).
- **Nothing happened, and there's more than one copy of Healdan Helper on your Mac,** such as an old one left in
  Downloads: macOS may hand the link to a copy that isn't the one running. A current copy passes the link on to the
  running helper, but an old one can't. Keep only the copy in Applications.
- **"That link is from …, but Healdan Helper is signed in to …":** open the web page at the address the helper is
  signed in to: **Open Healdan in Browser** in the helper's menu opens it. See
  [Opening Documents](../opening-documents/#from-the-app-open).
- **"Sign in to Healdan Helper to open documents":** you're signed out. Choose **Sign In…** in the helper's menu,
  then choose **Open** again.
- **One of the helper's windows is waiting for you,** such as Save to Healdan. The helper ignores links meanwhile,
  and brings that window to the front: finish with it, then choose **Open** again.
- **"#1234 is still being checked in":** you closed it moments ago. Open it again once the check-in is done.
- **"… wasn't opened: a link opens only documents, spreadsheets, presentations, drawings and PDFs":** the link was to
  some other kind of file. Open it from **Open from Healdan…**, or download it from the web page. See
  [Other Kinds of File](../opening-documents/#other-kinds-of-file).

## Asking for Help

The helper's log is `~/Library/Logs/Healdan Helper/helper.log`, and the LibreOffice extension's is `extension.log`
beside it. They hold no passwords and no document contents, so you can send them to your administrator.
