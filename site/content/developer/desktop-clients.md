---
title: Desktop Clients
weight: 9
---

Healdan's desktop clients live under `clients/` in the repository: the **Healdan Helper**, a .NET app on each
person's computer, and **Healdan's LibreOffice extension**. They build apart from Maven. The commands are in
[Building from Source](../building-from-source/#the-desktop-clients), and the workflow that tests and releases them in
[Continuous Integration](../continuous-integration/#the-clients-check). The design is the M3 spec,
`docs/superpowers/specs/2026-10-24-m3-office-integration-design.md`.

## How the Pieces Talk

| From | To | How |
|---|---|---|
| The web page's Open in App | The helper | A `healdan://open/<doc #>?server=<host>` link, which macOS hands the app bundle as an Apple event, started or not, and Ubuntu's desktop entry hands a new process as its argument |
| The LibreOffice extension | The helper | The channel: HTTP on `127.0.0.1`, with a secret (below) |
| The Office add-in in Word, Excel and PowerPoint | The helper | [The add-in's port](#the-add-ins-port): HTTPS on `127.0.0.1`, from the server's own pages, with a paired key |
| A second helper | The running helper | The channel's `/v1/link`, for a link macOS gave another copy of the app, or Ubuntu gave a new process (below) |
| The helper | Healdan | The [API](../api/) under `/api/v1`, with a device token |
| The helper | The system browser, and back | A provider's sign-in at Healdan's `/api/signin/<id>`, which ends at a port the helper listens on, on `127.0.0.1` (below) |

The extension and the add-in hold no token and call no server. The helper does the work, and draws every window, once
for every app.

## The Helper

`clients/helper/Healdan.Helper.sln` is .NET 10 (`global.json` pins the SDK), with four projects:

- **`Healdan.Helper.Core`** has no windows and no Avalonia, so the tests drive all of it:
  - `Api/`: the API client, written by hand against `openapi.yaml`;
  - `Copies/`: the local copies and the record beside each;
  - `Cycle/`: the open-save-close cycle, and the apps it opens copies in;
  - `Office/`: Word, Excel and PowerPoint: which program opens a file, `MicrosoftOfficeApp`, `IOfficeScripting`
    with its macOS implementation, and what the cycle asks of the programs after a save or a crash
    (`OfficeAfterSave`, `CopiesNotice`);
  - `Session/` and `Security/`: sign-in, the keychain and the device id;
  - `Channel/` and `Links/`: the channel's server and routes, and the links;
  - `Addin/`: the Office add-in's port and its routes, pairing, and the certificate the port serves;
  - `Mail/`: what Outlook's routes do, which isn't the copy cycle's: a message's status, the folders to suggest, and
    filing a message (`MailFiling`, `Suggestions`);
  - `Browse/`, `Forms/` and `Ui/`: what the windows show and decide, and their words;
  - `Platform/` and `Settings/`: the extension's install check, which app opens each kind of file, and the settings.
- **`Healdan.Helper`** is the Avalonia 12 app: the menu-bar icon (`Tray/`), the windows (`Windows/`), and macOS's
  notifications, login item, extension install and text layout (`Platform/`), and on Ubuntu its notices through
  `notify-send` (`Notifier`). It starts out of the Dock
  (`LSUIElement`), and is in the Dock and ⌘Tab only while one of its windows is open (`MacPlatform.ShowInDock`), with
  its own app menu (`AppMenu`; Avalonia's default items are off). It hands the focus back once the last window
  closes. Each window waiting for an answer has a line in the menu bar icon's menu (`OpenWindows.WaitingWindows`).
  - **The look** (polish spec, `docs/superpowers/specs/2026-10-27-helper-ui-polish-design.md`): the control
    styles are in `Windows/HelperStyles.axaml`, over Fluent. The colours are the web apps' tokens, in
    `Windows/HelperTokens.axaml`, which `python3 clients/helper/tools/write-helper-tokens.py` writes from
    `healdan-web/web/packages/ui/src/tokens.css`: each token under its own name, `--hd-text-secondary` as
    `HdTextSecondaryBrush` (`TokensTests` fails until it's run). The script stops at a token it can't read, such as a
    colour written as `#fff` or `rgba()`, unless its `LEFT_OUT` names it. The few colours the web apps have no token for stay
    in `HelperStyles.axaml`. The web apps' spacing, type sizes, weights and radii are in the file too, though the
    windows keep the Mac's control sizes. The place shown in a window's left pane is drawn as the web apps'
    open entry: its face, its words' colour and weight, and a bar at its start. The icons are Tabler's, in
    `Windows/HelperIcons.axaml`, which `python3 clients/icons/write-helper-icons.py` writes from
    `clients/icons/tabler/` (`IconsTests` fails until it's run, and until a new icon is in its `SpecNames`). The menu
    bar icon is drawn at run time from `HealdanMark`'s shapes (`Tray/TrayIcons.cs`).
- **`Healdan.Helper.Core.Tests`** is xUnit.
- **`Healdan.Helper.Tests`** is xUnit too, for the app's own code that needs Avalonia to test. It runs Avalonia
  headless, with Skia's real drawing and the helper's own styles (`Headless.cs`), so a test can make a window, click
  its buttons and read what it shows, as `SetUpOfficeWindowTests` does.

### San Francisco's Layout

On macOS the windows' text is San Francisco, asked for as `.AppleSystemUIFont`. Avalonia 12 shapes text with
HarfBuzz at the font file's default instance, which for San Francisco is its Display optical size, while Skia draws
the face CoreText matched at its Text optical size. Left alone, the text is measured about 15% narrower than it's drawn,
and SemiBold about 25%.

`Platform/SystemFont.cs` closes the gap. `Program` adds its shaper with `UseSystemFontShaper()`, on macOS only. The
shaper hands each call on to Avalonia's HarfBuzz shaper. For each San Francisco typeface, it first sets HarfBuzz's font
to the instance Skia draws: the named instance with the face's PostScript name, at optical size 17. Before each run, it
sets the point size, from which HarfBuzz applies the font's tracking as CoreText does. Up to 17 pt, which covers every
size the helper uses, the widths then match CoreText's.

- Avalonia marks `ITextShaperImpl` as not for apps to implement, so the shaper is a `DispatchProxy`, made at run time.
  It goes in as an `AppBuilder` option, since the service locator isn't in Avalonia's reference assemblies.
- It reaches two public properties of internal Avalonia classes, `HarfBuzzTypeface.HBFont` and
  `SkiaTypeface.SKTypeface`, and calls HarfBuzz's C API in HarfBuzzSharp's native library. `SystemFontTests` fails
  when an Avalonia upgrade moves either property, since the widths go back to the narrow ones.
- Other fonts, and every font off macOS, go to HarfBuzz unchanged.

### The Cycle

- **Opening:** `GET /documents/{n}`; a check-out with the app's name (`{"app": "LibreOffice"}`, or `CoffeePDF`, `Word`,
  `Excel` or `PowerPoint`) when the user can edit it, else a read-only copy; the download into `Copies/`, through a
  temporary file; then the file's app. If the open fails after the check-out, the check-out is released, unless this
  computer already had a copy. One open of a document runs at a time: a second while one is under way, such as a
  double-clicked Open in App, is dropped.
- **The app is chosen for each file** when its copy is made, and kept in the copy's record (`App`: `LibreOffice`,
  `Microsoft Office`, `CoffeePDF` or `Default`). `AppChooser` makes the choice: the user's for the file's kind
  (`kinds` in `settings.json`), else the system's default app for the kind's main format when that is Word, Excel or
  PowerPoint, else LibreOffice; an OpenDocument file is LibreOffice's whatever the choice; and only an installed app
  (`InstalledApps`) is chosen. On macOS the system's default is what LaunchServices would open a file of that extension
  with (`DefaultApps.For`: `UTType typeWithFilenameExtension:`, then `NSWorkspace URLForApplicationToOpenContentType:`),
  named by its bundle identifier (`AppBundles`: `com.microsoft.Word`, `Excel` and `Powerpoint`, `org.libreoffice.script`).
  An app is installed when it is in `/Applications` (LibreOffice also in `~/Applications`) or when `NSWorkspace
  URLForApplicationWithBundleIdentifier:` finds it, as `open -a` does. `Platform/LaunchServices.cs` makes both calls,
  and its lookups stop at a nil answer, since Foundation raises an Objective-C exception for a nil argument. Settings
  (`SettingsWindow`) offer `AppChooser.Offered` for each kind and write the user's pick to `kinds`; its Microsoft Office
  group lists `Pairing.Paired()` with Forget and starts Set Up. `InstalledApps` finds Outlook too
  (`/Applications/Microsoft Outlook.app`, `com.microsoft.Outlook`), which opens no copies but runs Healdan's add-in, so
  Set Up Microsoft Office applies on a Mac with any of Word, Excel, PowerPoint or Outlook (`OfficeSetUp.Applies`,
  `InstalledApps.AnyAddinApp`). `OfficeApps` holds the set the cycle works with, and everything after the open (the
  reopen of a kept copy, the lock check, the crash check, the resume, Bring to the Front) goes by the record's app,
  whatever Settings say by then.
  - **Microsoft Office** (`MicrosoftOfficeApp`) is one app for the three programs, on macOS only. Each program opens
    the files it opens (`OfficePrograms`), and it opens them through `IOfficeScripting`, the one seam for everything
    the helper does to a document in Word, Excel and PowerPoint. Nothing above the seam knows how the programs are
    driven: `MacOfficeScripting` runs AppleScript with `osascript`, and a Windows one may follow. It hands a program a
    file with `open -a`, as a double click does, so the file's access comes with it: Word's own open by path met Grant
    File Access for any copy whose name Word hadn't written itself, and its panel takes no folder. Before a program's
    first script since the helper started, its `Ask` script waits up to 300 s, as macOS may first ask whether the
    helper may control it, and every other script but those that meet Grant File Access gives up after 20 s. `Ask`
    counts the program's documents: AppleScript answers an application's name, version, id and running without
    sending it anything, so asking for one of those never brings the question up (`ScriptsTests` checks). Its scripts
    find a document by its exact path, then by its file name only in `Copies`, then by the add-in's mark or its window's
    name. Word's scripting names a document by its name, so of two open documents with one name (a copy in `Copies`
    and one set aside beside it) it reaches only one: the scripts refuse a name two open documents share, and
    `IsOpen` answers yes for it, so neither is checked in from under its window.
  - **CoffeePDF** (`CoffeePdfApp`; [coffeemuse/CoffeePDF](https://github.com/coffeemuse/CoffeePDF)) is the app for a PDF
    on macOS while it's available: installed (`CoffeePDF.app` in `/Applications` or `~/Applications`, or found by
    `com.healdan.coffeepdf`) and with Healdan support on. The chooser reads that from CoffeePDF's own `settings.json`
    (`CoffeePdfSettings`: in `COFFEEPDF_SETTINGS_DIR` when it's set, else `~/Library/Application Support/CoffeePDF/`),
    at each choice, so turning support on takes effect with the next PDF opened. `healdan.enabled` must be the JSON
    value `true`: a missing, unreadable or malformed file, or any other value, is off. The helper only reads the file.
    A PDF isn't a `FileKind` (`PdfFiles.Is` tells it by its extension), and while CoffeePDF isn't available it's the
    `Default` app's, read-only. A copy stays CoffeePDF's whatever the setting says by the time it closes. The helper
    opens a copy with `open -b com.healdan.coffeepdf`, and CoffeePDF's process is `CoffeePDF`.
    - **Its lock file** is `.~coffeepdf.<copy file name>#`, beside an editable copy, which CoffeePDF writes once the PDF
      has loaded and removes when its window closes. A lock file that hasn't come yet is neither a close nor a crash:
      a close counts only once the lock file has been seen, and a crash needs the lock file there when the process has
      gone.
    - **Its saves** are a temporary file in the copy's folder, `.coffeepdf-`, 32 lowercase hex digits and `.tmp`,
      renamed over the copy. The folder watch counts that as one save of the copy, and never looks at the temporary
      file.
    - **A read-only copy** gets no lock file, but it has a session as LibreOffice's does: its window's close report, or
      CoffeePDF's process going, deletes it, and so does a start that finds CoffeePDF not running (one with changes
      is kept, as any read-only copy is).
    - **A crash** gets the crash window a LibreOffice copy gets. CoffeePDF restores nothing, so there's no save-back:
      Reopen opens the copy in CoffeePDF again, and Send and Check In checks in what was last saved, deleting the stale
      lock file with the copy (`CopyNames.AppFiles`).
  - A file no office app edits is the `Default` app's, read-only, as below.
- **Other kinds of file** (not spec §5.11's, by the file's own extension) open read-only in the system's default app
  (`DefaultApp`), with no check-out, and only from the Open window: a link to one is refused (`OpenLinkAsync`), unless
  it's a PDF, which a link opens as the Open window does, in CoffeePDF while it's available and else read-only in the
  default app. On macOS the copy gets `com.apple.quarantine` (`Platform/Quarantine.cs`), so Gatekeeper checks it, and
  `DefaultApp.RefusedExtensions` (apps, installers, scripts and the like) are never downloaded or handed over. On
  Ubuntu the default app is `xdg-open`, there's no quarantine, and the list also holds what runs on Linux or under
  Wine: `.desktop`, `.appimage`, `.deb`, `.rpm`, `.snap`, `.flatpak`, `.flatpakref`, `.flatpakrepo`, `.run`, `.bin`,
  `.exe`, `.msi`, `.bat`, `.cmd`, `.com`, `.ps1`, `.vbs`, `.lnk`, `.jnlp`, `.url`, `.msp`, `.scr`, `.pif`, `.cpl`, `.reg`,
  `.js`, `.jse`, `.vbe`, `.wsf`, `.wsh` and `.hta`.
- **Saving:** the helper watches the folder, so it works whether or not the extension took the save over. A save
  counts once the file's size has stopped changing for 1.2 seconds, checked every 300 ms, and its content differs
  from the last sent. It goes up as a snapshot with `keepCheckedOut: true`, the document's own `name`, `ifVersion`,
  `ifHeld: true` and a fresh `saveId`, which a retry repeats. Saves queue in order, and a newer one replaces a queued
  older one. If that one was a Save as New Version, the newer one goes up as `kind: version` in its place
  (`SaveQueue.Enqueue`), so the version the user asked for is still made, with the newer content. CoffeePDF's save, a
  temporary file renamed over the copy, is one save.
- **A new document's copy:** the extension's `/v1/adopted`, called right after `storeAsURL` while the window takes no
  input, makes the file as it is then the copy's starting point, so the next write is a save, however soon. Without
  it (an older extension), the first write that settles is. Until then the record's confirmed hash is the filed
  file's. A restart in between sends the copy unless it's those bytes. Nothing tells the adoption from a save made
  while the helper was down, and the adoption differs from the filed file by the doc ID the extension sets first. So
  a restart there sends an identical version, and never loses a save.
- **Closing:** the extension's `/v1/closed`, or the copy's app's lock file gone at two polls a second apart:
  LibreOffice's `.~lock.<copy>#`, CoffeePDF's `.~coffeepdf.<copy>#`, or Microsoft Office's owner file, `~$` and the
  copy's name with its first two characters left out for Word and with none left out for Excel and PowerPoint
  (`OfficePrograms.OwnerNames`, which for Word also gives `~$` and the whole name, as a short name may have; copies'
  names are always long). Tidying up, the helper deletes every form any of them may use, including Word's with only
  one character left out (`CopyNames.AppFiles` lists them all; `CopyNames.OfficeOwnerNames` has Office's). Unsent
  changes go up with `keepCheckedOut: false`, otherwise `DELETE …/checkout`; then the copy is deleted.
  A check-in or release that's refused or fails keeps the copy, and the next start closes it again.
- **Renaming after a save (Word and Excel):** they take the window's title from the file name, so once a save is
  confirmed, `CopyCycle.RenameAfterSaveAsync` has the program save the copy under the confirmed version's name
  (`IOfficeScripting.RenameIfUnchangedAsync`), and the record (`CopyStore.Moved`), the session (`Rekey`) and both
  watchers follow it. It runs in the confirmed save's job, only when no newer save or Save as New Version waits, and
  not while the copy has changed since its confirmation, nor while the program's owner file is at the new name without
  its file. The watchers let go of the old name first, so the program's writes aren't saves and its owner file moving
  isn't a close; the close watcher takes on the new name knowing its owner file is there, so a close at its first look
  counts. The old file goes only once the new file is there (`CopyStore.Moved`). The renamed file's hash becomes the
  confirmed one, so it isn't sent, unless an edit landed in it: the program saw one between its check and its save
  (`RenamedChanged`), or the old file changed as the rename began, and then it goes up as the next save. With unsaved
  changes in the window, or when the program can't be asked (logged), nothing moves, and the next confirmation tries
  again; but if the new name's file or owner file is there all the same, as when the script gave up while the program
  went on, the copy follows it and the file goes up. Then Word's doc ID footer moves on (`SetDocIdAsync`), where the
  document has one. PowerPoint's copies keep their name. Before a program's first save into `Copies`, `CopiesNotice`
  says how to grant it access, once per program (`copiesAnnounced` in `settings.json`). A start that finds a renamed
  file the record didn't follow takes it as the copy, and sends it, and so does a close: an old name's owner file that
  went because the program saved under the next name, once the user granted access, say, isn't a close
  (`FollowedRename`).
- **A crash:** while a copy is open, the helper checks every 5 seconds that its app's process is running: `soffice`,
  `CoffeePDF`, or the program that has the copy (`Microsoft Word`, `Microsoft Excel` or `Microsoft PowerPoint`; one
  running says nothing of a copy another has). A crashed copy of Word's, Excel's or PowerPoint's stays watched
  (`CloseWatcher.WatchCrashed`): once its program's process runs again, or its owner file is written again, the close
  watcher lets go of it, and the helper looks for the copy by its path (`IsOpenAsync`, which never takes the front
  window) for up to 30 seconds, as Word restores its "Recovered" window at the copy's path. Word 16.114 does so without
  writing the owner file the crash left again, which the trial's Word did. Only once it's found is the window saved
  over the copy (`SaveAsAsync`), and the folder watcher, which lets go of the copy while it's saved, sends it once that
  returns. The copy stays crashed until the save over it works. A failure is tried again at the next look, and
  anything the program wrote meanwhile waits for the save that works; a miss when the program restarts or writes its
  owner file (one the look counted already, only once it's written again), and while it runs only after another 30
  seconds. Then the crash window closes itself
  (`IWindows.DismissCrashed`), and its Send and Check In and Reopen, and the menu, go by the copy as it is now
  (`CopyCycle.Current`), found by its document once it's renamed: a copy that's open again is brought up, never
  checked in. Send and Check In is refused once the owner file comes back, or the window is found, and while the
  save-back looks after the owner file came back or saves the window, as Word takes its owner file away during the
  save (`CopyCycle.IsOpenAgain`); the program merely running doesn't refuse it. Word runs before it writes its owner
  file, so the close watcher may see it running first and the owner file come back only while the save-back looks:
  Send and Check In and each of the save-back's looks check for the owner file themselves, so it counts the same.
  Once the save-back has given up, it's refused only while the owner file is there, and a later look refuses it only
  once the owner file is there, so a window closed before it was found doesn't strand the copy. Reopen, Open from Healdan and a link on a crashed Office copy start its program
  without a file (`IOfficeScripting.StartAsync`), which restores what it recovered: handed the file, Word opened it
  again beside its recovered window. The save-back looks at once, for the whole 30 seconds if the program had to
  start, or for two process checks if it was running, and if it doesn't find the copy, the copy is opened as last
  saved, unless the program wrote its owner file again: it has the copy under another name then, and handed the file,
  it would open it beside that window, so the copy stays crashed. A save confirmed while the copy counted as crashed couldn't rename it, so before it opens, a Word or Excel
  copy takes its confirmed version's name (`CopyCycle.CatchUpName`).
- **Reopening a crashed copy** (`CopyCycle.CheckCrashedHoldAsync`): Reopen, the menu, Open from Healdan and a link
  reopen a crashed copy from its kept file, whatever its app, and its check-out may have ended while the app was
  away, as the web page's Unlock ends it. So the document is read first, and so it is when Word, Excel or PowerPoint
  brings the copy back by itself, once the save-back has saved its window over the copy and before that goes up
  (`CheckRestoredHoldAsync`). A check-out that ended with nothing newer stored (`NewerStored`: the record's
  `fileVersion`, unless a save's answer is still to come, as `CarryOnWithKeptCopy` decides, by the record both before
  and after the read) is taken again where `canEdit` allows it: the document is free, or checked out to the user on no
  device. Anything else (someone else's hold, the user's other device's, a `fileVersion` that moved, or a document that
  can't be read any more, `403` or `404`) ends the copy's check-out at once, as a refused save would: `CheckoutEnded`
  gives the Save as New Document notice as the copy reopens, and nothing of it is sent. The other device's check-out
  isn't moved back, as that computer may have the document open. A check-out still held here stays recorded, so the
  close releases it. When Healdan doesn't answer within `CycleTimings.HoldCheck` (5 seconds), can't be reached, answers
  `401`, `408`, `429` or `5xx` (`MayPass`), or a save of the copy's is still on its way, whose answer says, the copy
  reopens as before, and its first save finds out. A check-out taken again for a copy checked in or ended meanwhile is
  released, unless the copy's record says this computer holds it. A copy opened before the resume, or whose check-out
  ended already, goes through the whole open instead: checked out, then `CarryOnWithKeptCopy`.
- **PowerPoint's close and reopen** (`CopyCycle.ReopenOfficeAsync`, after a save under a name through the seam): the
  close watcher lets go of the copy until its owner file is back, or for 10 seconds, so it isn't taken for a close,
  and then takes it on again knowing whether the owner file is there.
- **Starting:** `ResumeAsync` reads every record, resends what wasn't confirmed, checks in what closed meanwhile, and
  offers a crashed copy, before the helper takes any link. A save whose answer never came is repeated with its
  `saveId` and the kind it went up as (the record's `sentKind`), and then, when newer content or a version was
  still to go (`pendingKind`), that goes up as a new save; the repeat keeps the check-out for it. A window that
  closed meanwhile is checked in as `pendingKind`, so a Save as New Version that was waiting is still made. It
  also deletes CoffeePDF's leftover temporary files (`.coffeepdf-` and 32 lowercase hex digits, then `.tmp`, in
  `Copies/`) while no `CoffeePDF` process runs: one may be a save going on now, and a name that isn't exactly
  CoffeePDF's is left alone.
- **Refusals:** `409 held-elsewhere` or `not-held` ends the copy's check-out: it's kept, never deleted, and the user
  is told to use Save as New Document. `409 version-moved` is resent once with the new `ifVersion` and the current
  name, but only while the document is still checked out here and its `fileVersion` hasn't moved. A repeated
  `saveId` gets `version-moved` too once newer content has been stored over the save, so it's never resent.
- **This computer's hold** is one whose `hold.device.id` is this computer's device id. Device names aren't compared,
  as two computers can share one. The server records a hold under the device id of the token that made it, which is
  why the helper never uses a token issued to another device id (below).

### Local Copies

Every copy is directly in one folder, `Copies/`, mode 700.

- **The name** is `<name> #<doc #> v<fileVersion><ext>`, with ` (read-only)` before the extension for a read-only
  copy. `/`, `:`, `\` and control characters in the name become `-`.
- **At most 241 bytes** in UTF-8, so the record beside it, `.<copy's name>.healdan.json`, fits in 255 bytes, and so
  do LibreOffice's lock file and CoffeePDF's, which add 8 and 13 bytes.
- **A copy keeps the name it was opened with** while it's open, except in Word and Excel, which save it under each
  confirmed version's name (above). The record holds its file name and the version it holds, and the title comes
  from the record.
- **A copy with unconfirmed changes is never deleted** by the helper, and `CopyStore.Create` never deletes anything.
  Once nothing looks after one (its check-out ended, or Healdan refused it, and its window closed), the menu lists it
  under Not Yet in Healdan (`CopyCycle.KeptCopies`), and choosing it opens it as it is, with no check-out
  (`OpenKept`). The menu asks at each rebuild, so each copy is hashed again only once its size or time changes.
- **The copies belong to one server.** While the helper runs, `Copies/` holds only the signed-in server's copies.
  Each record names its server (`CopyRecord.Server`, as `settings.json` holds it; a record without one belongs to the
  server in `settings.json`). A sign-in to another server, and every start before the resume, set aside each copy
  naming another server into `Copies from <host[-port]>/` beside `Copies/` (`CopyStore.SetAside`), numbered when a
  name is taken there; a start then brings back the signed-in server's (`CopyStore.BringBack`), except one open in an
  app there or whose name is taken in `Copies/`. A copy moves first, then its record, and moves back if the record
  can't follow. Lock and owner files, and CoffeePDF's temporary files, stay, as the app deletes them by the path it
  opened, and so does Finder's `.DS_Store`. A setting aside that fails refuses the sign-in, or the start. The menu has a
  line per server with copies waiting (`CopyStore.Aside`).
- **No open copy is moved from under its window.** A sign-in to another server is refused, before the helper signs
  in and again just before the move, while anything it would set aside has its lock or owner file beside it in
  `Copies/` and an app is running (`CopyStore.OpenToSetAside`, `IOfficeApp.IsRunning`); the window would otherwise
  save a file with no record to the old path. A lock file with the app not running is a crash's, and doesn't count.
  A start leaves such a copy in `Copies/` (`SetAside`'s `leave`) until a later start. A read-only copy has no lock
  file, so it moves.
- **A store made for a server** (`CopyStore.All`, and `Find`, through which the cycle and the channel's path routes
  reach a record) sees only that server's copies and those without one, so the cycle never takes another server's,
  such as one dragged back into `Copies/` or one left open at a start, and `Create` sets one at its target path aside.

### The Helper's Files

| | macOS | Linux |
|---|---|---|
| Support folder | `~/Library/Application Support/Healdan Helper/` | `$XDG_DATA_HOME/healdan-helper/`, or `~/.local/share/healdan-helper/` |
| Local copies | `<support>/Copies/` | the same |
| Copies from another server | `<support>/Copies from <host[-port]>/` | the same |
| Files for filing | `<support>/Temp/`: the helper deletes each file once it's filed | the same |
| Settings | `<support>/settings.json` | the same |
| Device id | `<support>/device.json`: a random UUID made once, not a secret | the same |
| The channel | `<support>/channel.json`, mode 600: `{"port", "secret", "pid"}` | the same |
| The one-helper lock | `<support>/helper.lock`, held while the helper runs (`SingleInstance`) | the same |
| The add-in's certificate | `<support>/addin-cert.pem` and `addin-key.pem` (mode 600): the helper's own self-signed certificate for `localhost` and `127.0.0.1`, RSA 2048, valid 800 days (`AddinCertificate`). Set Up Microsoft Office makes it, makes it again once fewer than 30 days are left, and has the user trust it, in their login keychain (`OfficeSetUp`; `MacCertificateTrust` runs `security add-trusted-cert -r trustRoot -p ssl`). The add-in's port only serves it, and never makes one | none: Microsoft Office is a Mac app here, so nothing makes one |
| The add-in's keys | `<support>/addin-keys.json` (mode 600): `{"keys": [{"hash", "app", "paired"}]}`, each paired key's SHA-256 in hex, never the key (`AddinKeys`) | none, as above |
| Logs | `~/Library/Logs/Healdan Helper/helper.log` and `extension.log` | `<support>/helper.log` and `extension.log` |

The token is in the keychain, never in a file: service `Healdan Helper`, account the server's base URL
(`https://host[:port]`). Nothing logs a token, a password, the channel's secret, a pairing code, an add-in's key or a
file's contents.

- **The item holds `{"device", "token"}`** (`KeptToken`): the token and the device id it was issued for, as the API
  doesn't say which device a token is. At start, `SignIn.TryResumeAsync` uses the token only when `device` is this
  computer's id in `device.json`. Otherwise it revokes the token (`DELETE /auth/tokens/current`, which may fail when
  Healdan can't be reached), removes it, and the helper asks for the sign-in. That covers a bare token kept by a helper
  before this check, so everyone signs in once after the update, and a `device.json` that was lost or remade.
- **A token Healdan refuses** gets `401 unauthenticated`, whether it expired, was revoked or the provider's check
  refused the person, and the API doesn't say which. `RefusedTokenHandler` notices one on any call that carried the
  token while the helper runs, and `TryResumeAsync` answers `Resume.Refused` for one at the start. Either way the Sign
  In window says "Your sign-in ended. Sign in again." (`SignInPrompt.Notice`), each time it's shown, until a sign-in
  works or the helper quits. The helper keeps that in memory only: a token refused while it runs stays in the
  keychain, so the next start finds it refused and says it again, but `TryResumeAsync` removes one it finds refused,
  so the start after that says nothing. A first sign-in, the person's own Sign Out and a token the helper discards
  itself (`Resume.None`) say nothing.
- **A helper with its files elsewhere** (`HEALDAN_HELPER_DEV_ROOT`) uses the service `Healdan Helper (<root>)`
  (`HelperPaths.KeychainService`), so it never takes the installed helper's token, nor the installed helper its.

### Signing In Through a Provider

When an administrator has turned on a sign-in provider, such as Microsoft Entra ID, the helper can sign in through the
system browser instead of asking for a password. It ends where a password sign-in does: a device token, kept in the
keychain as above. The flow is RFC 8252's loopback redirect with PKCE (RFC 7636). The server's side is in the API
page's [Signing In Through a Provider](../api/#signing-in-through-a-provider), and the design is §6 of the M4 spec,
`docs/superpowers/specs/2026-11-01-m4-oidc-sign-in-design.md`.

`GET /server` says which providers there are: `providers` (each with an `id` and the `label` of its button) and
`passwordLabel`. A server older than the providers sends neither, so `ServerInfo.Providers` is null and the password
is all there is. `SignIn.SignInWithProviderAsync` then takes these steps, all in `Healdan.Helper.Core/Session/`:

1. **It checks the server,** as a password sign-in does: it must be Healdan, speaking API `v1`.
2. **It gets ready.** `Pkce.Make` makes a verifier (32 random bytes in base64url) and its `S256` challenge, and
   `Pkce.NewState` a state the same way. `LoopbackReceiver.Start` listens on `http://127.0.0.1:<port>/`, and on
   nothing else. It finds the port by binding port 0 and letting it go, and tries again, up to three times, if
   another program takes it first.
3. **It opens the system browser** (`IBrowser`; `SystemBrowser` goes through `SystemOpener`, which hands the address
   over as one argument) at `<server>/api/signin/<id>?client=helper&redirect_uri=…&state=…&code_challenge=…&code_challenge_method=S256`,
   each value URL-encoded.
4. **It waits for the browser, for at most five minutes.** The receiver takes the first `GET` of `/` at the port and
   answers it with a `302` to Healdan's done page, which tells the person to close the tab. Then it stops
   listening, so a second request finds nothing there. Any other method or path, such as a browser's
   `/favicon.ico`, gets a `404` and uses nothing up. The page is `<server>/api/signin/done`; after
   a refusal it is `…/done?error=<code>`, and after a state that isn't the helper's, `error=expired`.
5. **It checks the state** with a constant-time comparison. Another state, or none, fails the sign-in with "The
   sign-in came back for another request. Try again." and nothing is exchanged, so the code goes nowhere. An
   `error` is a `ProviderRefusedException` that carries the server's code (`no-group`, `email-taken`,
   `username-taken`, `account`, `provider` or `expired`); a code of any other form is taken for `provider`. No
   answer in five minutes is an `OperationCanceledException`: "The sign-in in your browser didn't finish within 5
   minutes." A wait the caller cancels is an ordinary cancellation.
6. **It exchanges the code** within its 60 seconds (`HealdanApi.ExchangeCodeAsync`): `POST /auth/tokens` with
   `{code, codeVerifier, redirectUri, name, device}`, where `redirectUri` is the receiver's address exactly as the
   browser was given it. The answer is the same as a password's, and the token is kept as `SignInAsync` keeps it.
   A `401 sign-in-failed` means the code was used, came too late or didn't match, and the sign-in starts again.

The Sign In window offers it (`Windows/SignInWindow.axaml`, through `SignInPrompt`), in two steps (the address-first
spec, `docs/superpowers/specs/2026-11-16-helper-sign-in-address-first-design.md`). The first is the address, and
**Continue**, the default button, so Return connects rather than trying a password. `HelperSession.ProvidersAsync`
makes a sign-in's checks of the address (`BeforeSignIn`) once per window and address, reads `GET /server` with a
client of its own that sends no device token, and gives a `ServerAnswer`: the server's name (its host and port), and
its choices or why there are none, with the messages a password sign-in gives. It never throws: anything else is
logged with its type and shown as an answer it couldn't read. Only a server that couldn't be reached, didn't answer
in 30 seconds, dropped the connection, or answered with a server error (5xx, such as a reverse proxy's page while
Healdan restarts) is marked `Retry`; a secure connection that failed, as with an expired certificate, isn't. Each
problem is logged once per window until it changes. A problem stays on the first step, under the address. The
address stays open while **Continue** connects, and changing it drops that answer. Choices take the window to the
second step, which names the server, with
**Change** back to the address (none for a fixed address, as after a refused token, since the helper is running
against it). A server with providers gets a button for each, in its order, with the first focused, and the password
form folds behind a link labelled with its `passwordLabel`; a server with none, or an older one, gets the password
form at once. Return never presses a provider's button (on the Mac it's the default button's), and Space presses one
only when it went down there, and not in the first half second (`KeysSettle`) after the button took the focus by
itself, so a second Return, or typing meant for another app, doesn't open the browser. A kept address opens on the
second step, saying it's connecting, and asks when the window opens. A `Retry` answer is asked again every 5 seconds
(the window's `RetryEvery`) while the window is shown. Any other answer without choices gets **Try Again**, the only
way to ask again for a fixed address, since the helper makes a new window for each Sign In and the menu's **Sign In…**
only brings an open one forward. An ask under way is never repeated, none runs on the UI thread, and an answer that
comes after **Change** is dropped. A password goes
only to a server whose choices the window shows, so **Sign In** sends it with no ask first. Showing the window
again clears the error line, which is a stale one by then. A button runs
`HelperSession.TrySignInWithProviderAsync`, which makes the password sign-in's checks before and after (the address,
another server's copies, the settings) and turns what went wrong into the window's error line:

- **A refusal** says what the web page's done page says for its code (`HelperSession.ProviderRefusal`), and a code
  it doesn't know as `provider`. No refusal names the provider: the window already shows which button was clicked. A
  `401 sign-in-failed` at the exchange says `expired`'s message. The button went off while the window waited and took
  the focus with it, so the window gives it back to that button (the first, if it is gone) after any problem it shows.
- **The browser's five minutes** running out are an `OperationCanceledException` too, but not the person's: its
  message reaches the error line. The window's Cancel, and closing the window, cancel the token the call was given,
  and that answer shows nothing. The whole call is bounded at the five minutes plus 30 seconds for each of Healdan's
  two calls.
- **Off the UI thread:** the window runs the call with `Task.Run`, as `SystemOpener` waits up to ten seconds for the
  opener to say whether a browser could be started.

The loopback port is why this needs no hand-over between processes, as a `healdan://` link does on Linux. Another
program can claim a URL scheme, but not a port the helper is listening on, and PKCE makes a code taken off the
wire useless without the verifier. The code, the verifier and the state live in memory for that one call. Nothing
logs them or the token: the log says which provider and how the sign-in ended, and no more.

### The Helper's Own Forms

The native Save and Properties windows, which Linux uses and macOS falls back to, draw a form from `FormModel`
(`Healdan.Helper.Core/Forms/`), made from what `GET /v1/folders/{id}/form` or a document's properties answer. A property
limited to some Classes is in the form only while its Class is one of them: `FormModel.Applies` holds the rule, over
each field's `classes` and the answer's `classWhenBlank`, as [The API](../api/) gives it to every client. `Shown` lists
the fields to draw, and only those are checked and sent. One that leaves as the Class changes goes back to what the
server sent, and shows that if it comes back: nothing where the property didn't apply to the Class the form came with.
An older server gives no `classWhenBlank`, and every field is then in the form. A helper from before this shows every
property, and a value typed into one that doesn't apply is refused by the server. `FormModelTests` cover it.

A yes-or-no for every Class is a tick box. One limited to some Classes (`FormField.IsYesNoList`) is a list of Yes and
No, as options are: a tick box can neither show that there's no value nor set No over a hidden Yes. No value
is the list's empty choice, which sends null; a required one has no empty choice, and nothing is chosen until Yes or No.

### The Helper's Pages

Save to Healdan, Open from Healdan and Properties open the server's own pages, `/helper/save`, `/helper/open` and
`/helper/properties`, in a helper window in place of the native window. They're the default on macOS, and only there
(designs: `docs/superpowers/specs/2026-12-12-helper-save-page-design.md` for Save and the way a page is held,
`docs/superpowers/specs/2026-12-13-helper-pages-design.md` for the three). The Save window's email mode, for Outlook's
Save, stays native.

- **The three pages.** Each is an `IHelperPage` in `Healdan.Helper.Core`, which names its path, title and size and
  checks its own answers:

  | Page | Path | Window | Helper's `request` | Page's answers |
  |---|---|---|---|---|
  | Save | `/helper/save` | 1000 × 660, minimum 820 × 460 | `app`, `name`, `formats`, `defaultFormat`, `docNumber` | `save`, `local`, `cancel` |
  | Open | `/helper/open` | 1000 × 600, minimum 820 × 440, "Open from Healdan" | `fromApp`, `editable` | `open`, `local` (only with `fromApp`), `cancel` |
  | Properties | `/helper/properties` | 440 × 600, minimum 380 × 360, "Properties" | `docNumber` | `saved`, `cancel` |

  Every page sends `{ "type": "ready", "version": 1 }` once loaded, and may send `{ "type": "cancel" }`. Open's `open`
  carries `docNumber` (a whole number above 0), `version` (null, or a file version as the API writes it) and
  `readOnly` (a boolean); a `version` means read-only whatever `readOnly` says. `OpenPage` keeps what an `open` it took
  chose in `Chosen` (an `OpenChoice`), and the route answers `Opened`: `AppWindows.StartOpen` opens it through the
  cycle once the window has closed, from the page or the native `OpenWindow` alike. `editable` is the extensions
  (with their dot, lower case) whose copy opens for editing, from `AppChooser.Editable`, as the page can't know the
  chooser's settings or CoffeePDF's switch. Properties' `saved` has no fields: the page has already saved through the
  API, and the route answers `Saved`. A message a page's checks refuse gives way to the native window.

- **The setting** is `"serverPages": false` in `settings.json` (the old `savePage` is no longer read), which gives every
  native window back; it's true unless set so, and has no place in the Settings window. The helper reads it at each window, so a change needs no restart.
  With it off, or on Linux, nothing differs from the native window. Only `false` is written: with the pages on the
  key is left out, so a later release can still change the default. A `settings.json` the helper can't read, as after
  a typo, is read as empty settings and never written over, so no setting is saved until it's mended. The helper says
  so in its log as it starts: `settings.json can't be read, so it counts as empty and no setting is saved until it's
  mended or removed`, with the reason.
- **The handover.** Unless the setting is off, `AppWindows.PageOrNativeAsync`, the path each of the helper's pages
  takes, asks the server for a one-time code with the helper's token (`HelperPageBridge.HandOverAsync`, see
  [Handing a Device's Sign-In to a Web View](../api/#handing-a-devices-sign-in-to-a-web-view)), waiting 5 seconds at
  most. Any failure (an older server's `404`, a server that isn't there or doesn't answer, a refused token, a code an
  address can't carry) writes `<Name> page not used: <reason>` in the log (`Save`, `Open` or `Properties`), and the native window opens as before.
  So does a server that doesn't serve the page: the answer's `pages` lists the pages the server has, none from one
  built without them (`-Dhealdan.web.skip=true`), and one from before the Open and Properties pages leaves the list
  out, which means the Save page alone. Its line is
  `<Name> page not used: the server has no <Name> page`, and the native window opens at once, with no wait on a page
  that isn't there. The helper keeps the pages a handover named for that server for 10 minutes (`ServedPages` on its
  API client, `HelperPageBridge.ServedPagesKept`), and asks for no code for a page they leave out meanwhile, as each
  code counts towards the server's 30 a minute for the token, which the three pages share. That line ends
  `, as its last handover said`, as no code was asked for.
- **The window** is `HelperPageWindow`, which holds any of the helper's pages, at the page's title and size, with one `NativeWebView` from the `Avalonia.Controls.WebView` package, which is macOS's
  own WebKit. It loads
  `<server>/api/v1/auth/handover/<code>?to=<the page's path>`, which signs the web view in as this device and lands on
  the page. The token never reaches the page, in an address, a message, a header or a script.
- **The bridge** is text messages, each a JSON object with a `type`. The package injects `invokeCSharpAction` into
  every page before its scripts run (read from the package's code: a WebKit user script at document start), and the
  page sends with it: `ready` once loaded, then one of its answers (the
  table). On `ready` the helper logs `<Name> page ready in <n> ms` (from the window being made), and sends the
  request with `window.healdanHelper.receive(…)`, the message written as one JavaScript string literal by the
  serialiser (`HelperPageBridge.RequestScript`). The page's answer is the window's, once.
- **The rules are `HelperPageBridge`'s,** which every page shares, and each page's own (`SavePage`, `OpenPage`,
  `PropertiesPage`), in
  `Healdan.Helper.Core`, so their tests cover them, and the window holds none:
  - the web view loads only its own page, its path on the server, and the handover's address
    (`MayNavigate`). A web link to another host is refused and opens in the usual browser (`OpensInBrowser`).
    Nothing on the server's own host opens there, whatever its scheme or port, so a redirect can't hand the browser
    the handover's one-time address, and anything else, such as `file:`, is refused too. A new window is refused,
    but for a web link to another host, which opens in the browser too. A window opens the browser once at most
    (`BrowserOpensPerWindow`), as WebKit can't tell a click from a script's load, a redirect or a frame's.
  - once the page has said `ready`, the web view stays on its page (`MayNavigateOnceReady`), but for its own
    anchors: a reload, or another page, would end the page's session as it left (`pagehide`) and bring it back
    signed out.
  - a message counts only while the web view's main frame is on its own page (`OnPage`), checked against the main
    frame's address as WebKit has it at that moment (`MacPlatform.WebViewAddress`), so an Open window ignores one from
    `/helper/save`. `NativeWebView.Source` follows only finished loads, and the page says `ready` while it's still
    loading: that was read from the package's code (it reports a load only once it's finished), and the trial
    confirms it.
  - `SavePage` checks a `save` as the native window does, and makes its answer with the helper's own temporary path. A
    `save` or `local` it refuses, or an `open` or `local` `OpenPage` refuses, gives way to the native window (`GivesWay`), with
    `<Name> page not used: the page's answer didn't pass the helper's checks` in the log and never the message itself: by
    then the page has given its one answer and ended its session, so its window would have nothing left working. Any
    other message it doesn't read is ignored. A refused load and a refused new window are logged once a window.
- **The native window takes over,** with `<Name> page not used: <reason>` in the log, when the page hasn't said
  `ready` within 5 seconds of the window being made, a load ends off the page (the handover's `410` for a refused
  code), the web view can't be made (Avalonia makes it only once the window shows, and throws nothing when it
  can't, so the log says so at the 5 seconds), or its WebKit process ends. The window then closes, answering `fallback`, and
  `AppWindows` opens the native window with the same request. It also opens when the page's window fails or never
  opens (`HelperPageBridge.NativeWindowNext`); one that never opened is abandoned, its timer stopped. The native window
  starts from the app's original request, not from what was chosen on the page: a name typed there, and the folder,
  are lost. From the handover's call to the page's window showing, and across a switch to the native window, the
  request is held among the open windows: links wait, another request of its kind (Save, Open or Properties) is
  cancelled, and the focus and the Dock stay with
  the helper. Avalonia's macOS adapter reports no failed load, so a load that fails
  ends at the 5 seconds. At worst the native window appears about 10 seconds after the request: up to 5 seconds for the
  handover, then up to 5 for the page. Closing the window by its red button is Cancel.
- **The session's cookie stays in memory.** The web view uses WebKit's non-persistent store
  (`AppleWKWebViewEnvironmentRequestedEventArgs.NonPersistentDataStore`), which Apple documents as writing nothing to
  disk: the cookie goes with the window, and each window signs in afresh. The page ends its session itself after
  answering (`DELETE /v1/session`). A window that closes without the page's answer (its red button, a fallback)
  ends it first, with the same call run in the page and waited for, 2 seconds at most
  (`HelperPageBridge.EndSessionScript`), as WebKit needn't fire the page's `pagehide` as the web view goes. WebKit leaves nothing on disk for the helper under `~/Library/WebKit/` or
  `~/Library/Caches/`, as the trial found (the Save page's design §12.1); [the checklist](#trying-the-helpers-pages) still looks.
- **On Linux** the package is referenced but no `NativeWebView` is ever made. Its publish adds one managed assembly
  and no native library, so the `.deb`'s `Depends` don't change.

## The Channel

The extension, and a second helper handing over a link, call the helper over HTTP on `127.0.0.1`, at the port in
`channel.json`. Every request but
`GET /v1/ping` sends the secret as `X-Healdan-Secret`; a missing or wrong one is `403`. Bodies are JSON.

| Route | Body | Answer |
|---|---|---|
| `GET /v1/ping` | none | `{"ok": true}` |
| `POST /v1/link` | `{"url"}` | `{}` at once; the open runs in the background, as for an Apple event's link |
| `POST /v1/open-dialog` | `{"app"}` | `{"action": "opened" \| "local" \| "cancel"}`, once the window closes |
| `POST /v1/save-new` | `{"app", "name", "formats", "path"}` | `{"action": "save" \| "local" \| "cancel", "folderId", "name", "format", "properties", "tempPath"}`; `path` is the copy for Save as New Document |
| `POST /v1/file` | `{"tempPath", "folderId", "name", "format", "properties", "app", "replaces"}` | the new copy's state |
| `POST /v1/adopted` | `{"path"}` | the copy's state; the file as it is now is the new copy's starting point |
| `POST /v1/saved` | `{"path"}` | the copy's state once Healdan has every save written so far, at once when nothing is on its way, else after 120 s as it is |
| `POST /v1/new-version` | `{"path"}` | `{}`; the copy's next save goes up as a version |
| `POST /v1/properties` | `{"path"}` | `{"action": "saved" \| "cancel" \| "file"}`; `file` means it isn't in Healdan, so the caller runs Save to Healdan |
| `POST /v1/closed` | `{"path"}` | `{}` |
| `POST /v1/state` | `{"path"}` | the copy's state, or `{"known": false}` |

A copy's state is `{"known": true, "docNumber", "title", "docRef", "readOnly", "path", "holdBy", "pending"}`.
`pending` is true while the copy has changes on their way to Healdan: a save queued, going up or waiting for the
server, a Save as New Version still to go, or a write that hasn't settled.

- **For CoffeePDF** ([coffeemuse/CoffeePDF](https://github.com/coffeemuse/CoffeePDF)): the routes and their shapes are
  the extension's, and CoffeePDF's `ChannelRoutes` follows two meanings in them (M3.6 spec §6.5).
  - **`/v1/file`'s `app`** names the app whose window is filed. `CoffeePDF` files the document as CoffeePDF's copy, so
    the close watch and a restart look for its lock file; LibreOffice, anything else and no `app` file it as
    LibreOffice's, and a name the channel doesn't file for is logged.
  - **`readOnly` in a copy's state** is also true once the copy's saves have stopped going up: its check-out ended
    here, or newer content was stored (`CopyState.SavesStopped`, which `ChannelHandler.Json` adds to `ReadOnly`). Its
    `title` doesn't change. The helper's own windows still read the record's `ReadOnly`.
- **`/v1/closed`** for a read-only copy in the default app deletes the copy, as that app has no session to say when its
  window closes (a copy with unsent changes is kept). A path the helper has nothing to do with is logged and ignored,
  and the answer is `{}` all the same.

- **Following a save:** the extension calls `/v1/saved` after each save, and sets the title and footer from the
  answer. A confirmation answers only once nothing newer is on its way, so the title never stops a version behind.
  A save Healdan refuses for good, or one that fails, answers the same way.
  While the answer says `pending`, the extension asks again after 2, 5, 15, 30, then every 60 seconds, so the title
  moves on once Healdan is back, however long it was away. It asks the same way while the helper can't be reached,
  which keeps the save on the computer until it's back to send it. Following ends when the window closes, a newer save
  of the copy takes over, or the copy is saved elsewhere.

- **A second helper's link:** only one helper runs for each user, and the lock `<support>/helper.lock`
  (`SingleInstance`) decides it on both systems; macOS also asks the channel, for a helper from before the lock. macOS
  starts another copy of the app when the copy it hands `healdan:` links to isn't the one running, such as an old one in
  `/Applications` beside a newer one, or one still signing in, and sends the link as an Apple event once the app runs,
  not in its arguments. So a start that finds the lock held, or a helper answering its channel, runs `HandOverApp`
  instead of the helper: Avalonia with no window or icon, which takes each link's event
  and posts it to `/v1/link` (`LinkHandOver`), then quits a second after the last, or after 5 seconds when none came.
  A link it can't hand over is logged as dropped, with why. An old copy can't do any of this, so its links are lost.
- **One helper per user on Ubuntu, and its links:** `Program.Main` takes the lock `<support>/helper.lock` first
  (`SingleInstance`: an exclusive file lock the system frees when the helper ends, however it ends, so a stale file
  never blocks a start; `channel.json`'s pid can't say this, as the channel starts only after sign-in). A process that
  can't take it is a second one, and so is one whose `channel.json` names a live process of the user's own whose channel answers (a helper from before the lock, or one that couldn't open the lock file; a stale `channel.json`'s port, whatever answers on it, doesn't count): it hands each `healdan://` link in its
  arguments to the running helper with `POST /v1/link` and the channel's secret (`LinkHandOver`), then quits with no
  window. It waits up to 30 seconds for a helper that's still starting, and a link still waiting by then, as a helper
  signed out or with its Sign In window up has no channel, is logged as dropped and posted as a notice with the doc # only
  (`LinkHandOver.NotTakenNotice`). It tries again only while the link can't have reached the helper: one sent that got no answer within 3 seconds isn't sent again, as the helper may have it. A `healdan:` link that isn't an open link gets the notice that it was ignored (`LinkHandler.IgnoredNotice`), as the first start's does. A second start with no link says the helper is already running, in a notice
  (`LinkHandOver.AlreadyRunningNotice`). `ChannelInfo.IsAlive` counts only the user's own process on Linux
  (`OwnProcesses.IsOwn`), so another user's process reusing a stale pid isn't the helper. The desktop entry is `Exec=/opt/healdan-helper/HealdanHelper %u`, so the first start takes its link from
  its arguments and holds it until the helper has signed in. The session accepts links before its channel and `channel.json` are up, so a link handed over as the channel starts isn't dropped, and the held link opens once the channel listens. A helper that can't open the lock file starts anyway, and
  logs that a second one can't be ruled out.

- **The window routes** answer when the user closes the window, which can take minutes, so their callers mustn't time
  out. A second request while one of a window is open is answered `cancel`, and brings the open one up.
- **Save to Healdan:** `save-new` answers a `tempPath` in `<support>/Temp/`. The extension writes the document there
  in the chosen format, then calls `file` with the answer's values unchanged. `name` has no extension. The helper
  deletes the temporary file afterwards, and only ever deletes one in `<support>/Temp/` or the system's temporary
  folder. Then the extension saves the window as the answer's `path` (`storeAsURL`) and calls `adopted`, both before
  the window takes input again.

## The Add-in

`clients/office/` is Healdan's add-in for Word, Excel and PowerPoint: a web add-in with an XML manifest, in plain
JavaScript with no npm dependencies. `healdan-api`'s POM copies it into the jar, and `AddinResource` serves it at
`/api/addin/`: see [The Add-in's Port](#the-add-ins-port) for the helper's end. Its design is the M3.5 spec, §6 and §7.

- **`manifest.template.xml`** has the add-in's fixed ID, the Healdan tab and its six buttons (five in Excel and
  PowerPoint, which have no Insert Doc ID), and two placeholders `AddinResource` fills in with the server's address. Raise
  its `Version` in any change to it, or the admin centre keeps the old one.
- **`web/healdan.js`** is the logic, with no Office and no page: the helper client, the six flows, the pane's texts, and
  what the ribbon's code tells the pane. Everything else calls it as `Healdan`.
- **`web/office-glue.js`** is the `office` object the flows take, made of the Office.js calls the M3.5 trial proved:
  `getFileAsync` in 4 MiB slices for the document's bytes, custom properties for the mark (`HealdanMark`; Word and Excel,
  none in PowerPoint), and in Word a `DocProperty` field in the primary footer for Insert Doc ID. It's named so that it
  isn't taken for Microsoft's `office.js`.
- **`web/commands.html` and `commands.js`** are the ribbon's buttons. Office loads the page without showing it, and
  runs the function a button names (`saveToHealdan` and the rest, the manifest's names). Each is defined on `window` and
  with `Office.actions.associate` once Office is ready, runs its flow, and calls `event.completed()` once, whatever
  happens: after the flow has finished and, if it opened a window, after the window has closed (Office reports that as
  a `DialogEventReceived`), so that the button's page is still there to hear the window. It never waits past four and
  a half minutes (`PRESS_LIMIT`), as Office ends a button's function after about five with an error of its own, nor
  more than 15 seconds for Office to answer for the window (`WINDOW_WAIT`): in the owner's walkthrough none came.
- **`web/taskpane.html`, `taskpane.js` and `healdan.css`** are the pane and the message window, in the helper's look.
  The manifest declares no shared runtime, so a button can't open the pane. A button with something to tell opens
  `taskpane.html?message=<code>&app=<app>` through `Office.context.ui.displayDialogAsync` instead, and the page shows
  the text `messageFor` has for the code, plus the field for the pairing code when the app isn't paired. Nothing in the
  address is trusted: the code must look like a code, and the text goes in as text. On the web
  (`message=no-office-on-the-web`) the window says so and asks the helper nothing: a web page doesn't probe loopback
  ports.
- **The window and the button talk by messages** (`windowMessage` in `healdan.js`; strings, so JSON, between
  `messageParent` and `messageChild`, accepted only from the page's own origin). The window says `ready` once it can hear
  the button. What Office said about a failure, which can hold a file name, goes to the window as a `detail` message
  then and never in its address, as the server logs addresses. And once the window has paired, it hands the button the
  `paired` key, which the button keeps in its own storage too, as the two pages may not share it.
- **The pane and the buttons share the app's `localStorage`,** as the trial found for the pane and the ribbon: the key
  (`healdan.key.<app>`), the helper's port (`healdan.port`), the last message (`healdan.last`), and a note for each
  flow still running (`healdan.busy.<flow>`), which the running flow refreshes every five seconds and the pane stops
  believing after fifteen. A flow waits as long as a window of the helper's stays open, and the pane says so. The
  message window isn't counted on to share it, hence the key handed over in a message.
- **The pane checks the helper** with `hello` and `ping` only, one check at a time and the next five seconds after the
  last has answered. It never asks `state`, which would have the helper drive Word by AppleScript at every check. The
  status and the busy line are live regions, so they are written only when what they say changes.
- **Following a `202` and losing the answer:** once `call` has followed a `202`, whatever stops it learning the outcome
  (the `result` route refused, the helper signing out, the helper not answering twice) is `lost-result`, which says to
  check the document in Healdan before trying again, because a pending `file` may already have filed it. A route's own
  errors are still its own. A `file` request that fails on the way, before any answer, is `lost-result` too, and isn't
  sent again: the helper may have filed the document before the answer was lost.
- **The server serves** only files named `[A-Za-z0-9-]+\.(html|js|css)` and `assets/*.png` from it, with a
  Content-Security-Policy on the pages that allows scripts from the server, `appsforoffice.microsoft.com` and only
  `MicrosoftAjax.js` from `ajax.aspnetcdn.com` (Outlook for Mac's Office.js loads it from there, and never becomes ready
  without it; the CDN's other libraries stay out), and connections to the server, Microsoft's services and the helper's
  four ports. No script, handler or style goes inline.

## The Add-in's Port

The Healdan add-in in Word, Excel and PowerPoint, and Outlook's (M5), call the helper on a second listener beside the
channel. Office's web view blocks a secure page's requests to `http://127.0.0.1`, so it's HTTPS, with the helper's own
certificate. The code is in `Healdan.Helper.Core/Addin/`: `AddinServer` (the transport and the checks), `AddinHandler`
(the routes), `Pairing` and `AddinKeys`. The design is the M3.5 spec,
`docs/superpowers/specs/2026-10-30-m3-5-microsoft-office-design.md`, §5.8, §5.9 and §9, and, for Outlook, the M5 spec,
`docs/superpowers/specs/2026-11-03-m5-email-design.md`, §7.1 and §7.2.

- **The ports:** `127.0.0.1`, the first free of `47615`, `47616`, `47617` and `47618` (`AddinPorts`). The add-in
  tries them in the same order, so another user of the Mac with a helper on the first doesn't stop this one. The
  add-in's pages allow connections to these ports alone.
- **When it's open:** from the helper's start to its quit, signed in or not, while the certificate exists, hasn't
  expired and the Mac trusts it. That includes its last 30 days, when Set Up Microsoft Office offers to renew it: a
  working certificate never takes the add-in down. Signed out, it stays open, so the pane can say so: the document
  routes answer `409 signed-out`, and pairing still works. Set Up opens it without a restart, the moment the Mac
  trusts the certificate, with its window still open (`HelperSession.EnsureAddin`); when Set Up renews the certificate, the open port serves the new one from the next
  connection on, on the same port (`AddinServer.UseCertificate`), rather than closing and opening again. The port serves
  the certificate there is (`AddinCertificate.ForServer`), and never makes or renews one: that's Set Up's, which has
  the Mac trust it.
- **Nothing from outside closes it.** A connection that fails before it's taken, or the helper running out of file
  descriptors for a moment, is logged once for each kind, and the port goes on listening, as Kestrel's does.
- **HTTP/1.1, one request per connection** (`Connection: close`): a request line, headers to an empty line, and a
  `Content-Length` body of at most 150 MiB for `file` and `mail/file` (a document, or a message, in
  base64) and 1 MiB for any other route. Anything else, such as a chunked
  body, a second request, a folded or doubled `Host`, a body that isn't UTF-8, or a value no text can hold (an escaped
  lone surrogate), is `400 bad-request`. Bodies are JSON, and errors are `{"error": "<code>"}`, as the channel's are.

### The Checks

Each request passes these in order before any route runs. Review Focus 5 of the M3.5 plan: another user of the Mac,
a web page in a browser, or a page from another Healdan is refused here.

| Check | Refused with |
|---|---|
| `Host` is `127.0.0.1:<port>` or `localhost:<port>`, so a page whose name was pointed at `127.0.0.1` (DNS rebinding) is refused | `403 bad-host` |
| `Origin` is the helper's server's: `https://host[:port]`, its address in `settings.json` without the path. No other page, and no other Healdan's, gets further | `403 bad-origin` |
| `OPTIONS`, for any path, is a preflight: `204` with the CORS headers. It carries neither the protocol nor the key | |
| `X-Healdan-Protocol: 1`, on every request but `GET /v1/hello` | `400 bad-request` without it; `426 update-healdan-helper` for a protocol the helper doesn't speak |
| `X-Healdan-Key` is a key the helper gave, on every route but `hello` and the two pairing routes. A route that doesn't exist asks for one too, so a caller without a key learns nothing | `403 not-paired` |
| The helper is signed in and started, on every keyed route but `ping` | `409 signed-out` |
| On a `mail/` route, the key is Outlook's, so another app's key can't have the helper read 150 MiB for nothing | `400 bad-request`, before the body is read |
| On any other route but `result`, the key isn't Outlook's, as its add-in files no document | `400 bad-request`, before the body is read |

Every answer once `Origin` has passed, errors included, carries `Access-Control-Allow-Origin: <origin>`,
`Vary: Origin`, `Access-Control-Allow-Headers: Content-Type, X-Healdan-Key, X-Healdan-Protocol`,
`Access-Control-Allow-Methods: GET, POST`, `Access-Control-Allow-Private-Network: true` and
`Access-Control-Max-Age: 600`. The private-network header answers Chromium's preflight, for Windows' WebView2 later:
Office for Mac's WebKit doesn't ask. A request refused at `Host` or `Origin` gets no CORS headers.

### The Routes

| Route | Body | Answer |
|---|---|---|
| `GET /v1/hello` | none | `{"name": "Healdan Helper", "protocols": [1], "server": "<origin>"}`, the server in `settings.json`, signed in or not; no key |
| `POST /v1/pair/start` | `{"app"}` | `{"pairingId"}`, and the helper's window shows the code; `403 too-many-tries` while pairing rests |
| `POST /v1/pair/finish` | `{"pairingId", "code"}` | `{"key"}`; `403 wrong-code` with `"triesLeft"`, or `403 pairing-expired` |
| `POST /v1/ping` | `{}` | `{"ok": true, "signedIn": bool}` |
| `POST /v1/open-dialog` | `{"app"}` | as the channel's |
| `POST /v1/save-new` | `{"app", "url", "asNew": bool}` | `{"action": "save" \| "local" \| "cancel", "folderId", "name", "format", "properties", "ticket"}`; `asNew` true is Save as New Document |
| `POST /v1/file` | `{"ticket", "mark", "bytes"}` | the new copy's state; `bytes` is the document, in base64 |
| `POST /v1/new-version` | `{"app", "url"}` | `{}` |
| `POST /v1/properties` | `{"app", "url"}` | as the channel's |
| `POST /v1/state` | `{"app", "url"}` | the copy's state, or `{"known": false}` |
| `POST /v1/mail/status` | `{"messageIds": [...]}` | `{"filed": bool, "copies": [{"docNumber", "name", "matter", "folder", "address"}], "elsewhere": bool, "suggestions": [{"folderId", "path"}]}`; Outlook's key only |
| `POST /v1/mail/file` | `{"eml", "folderId", "openAt"}`: the `.eml` in base64; optionally `folderId`, a suggestion to File Here into, or else `openAt`, where File…'s window opens (the pane's first suggestion) | `{"outcome": "filed" \| "already-filed" \| "cancelled", "email": {"docNumber", "name", "matter", "folder"}, "attachments": n, "skipped": n}`, the counts for `filed` only; `500 internal-error` before any window is up, when File Here can't reach Healdan or `inspect` fails (no answer, not an email, `401`); `409 over-upload-limit` with `detail` when `inspect` refuses a message over the upload limit; Outlook's key only |
| `POST /v1/result` | `{"id"}` | the outcome of the route that answered `202` with that `id`, as that route would have answered it; `202` again while it's still running; `404 no-result` for an id that's unknown, expired, already answered or another key's |

- **The app** is the one the request's key was paired for. A body naming another is `400 bad-request`: a key drives
  only its own app.
- **Which document:** `url` is the add-in's `Office.context.document.url`, possibly empty, as a path or a `file://`
  URL. The helper uses it only when it names one of its copies, and otherwise takes the app's front window
  (`OfficeFiling.CopyForAsync`).
- **`save-new` and `file`** are Save to Healdan from Office (`OfficeFiling`): `save-new` takes the front window as it
  arrives and answers a `ticket` for it, which `file` uses once, within 10 minutes. On a window that's already one of
  the helper's copies, Save to Healdan is what the extension's is: the helper saves a copy that can be saved, as ⌘S
  does, and answers `{"action": "saved"}`, and a read-only copy goes to Save as New Document. The document routes are made anew
  at each start (`AddinDocuments`), so a ticket from before a sign-out is `409 no-ticket` after it, whichever server the
  helper signs in to next.
- **Nothing typed while filing is lost:** once the user clicks Save in the Save window, `save-new` fingerprints the
  window it took, before the add-in reads the bytes, and the ticket keeps the fingerprint. `file` saves that window as
  the copy, and `SaveAs` fingerprints it just before and just after its save. If either differs from the ticket's, or
  there's no fingerprint to compare, the copy goes up as a save rather than being taken as its starting point.
- **`new-version`** saves the document first when it has unsaved changes, and that save goes up as the version;
  otherwise the file as it is goes up as one.
- **The routes' own refusals** are `409`: `not-a-copy` for `new-version` on a window that isn't one of the helper's
  copies, `wrong-window` when the front window isn't the one Save to Healdan was pressed in, or when the add-in's mark
  doesn't show and the app gave no window name to tell, and `no-ticket` for a ticket used or expired. Any other
  failure is `500 internal-error`, and the helper has told the user why where it's theirs to know.
- **Short requests:** the add-in calls the port with `fetch` from Office's web view, which is WebKit, and WebKit is
  likely to give up on a request that has had no answer for about a minute. `open-dialog`, `save-new` and `properties`
  wait while the helper's windows are up, and `file` can wait up to 300 s behind Word's Grant File Access, so a lost
  answer would lose a ticket, or the state of a copy just filed. So any keyed route but `ping`, `state` and
  `mail/status` that hasn't finished after 20 s answers `202 {"pending": "<id>"}` and goes on (`PendingResults`). The add-in then asks
  `result`, which waits up to 20 s again, until the outcome comes: the status and body the route would have answered,
  an error included. An outcome belongs to the key that started it, is answered once, and is kept for 10 minutes
  after its route finishes. A key can have 64 outcomes waiting at most; the next route answers
  `429 too-many-pending` and doesn't run. `result` passes the same checks as any keyed route, so while the helper is
  signed out it's `409 signed-out`, and the outcome waits; a route that went pending keeps the session it started in,
  so a ticket it answers after a sign-out is still that session's, and `no-ticket` in the next.
- **The add-in follows a `202` itself,** in `call`, so a button's flow sees only the route's own answer. When `result`
  answers `no-result` after that, the pane says the answer was lost (`lost-result`) and asks the user to check the
  document in Healdan before trying again. The log names a route that went pending, never its id.
- **Outlook's routes** (`mail/…`, M5 spec §7.2) are for a key paired as Outlook alone: another app's key is
  `400 bad-request` on both, refused by the port before it reads the body, and Outlook's key is refused the same way on
  every other route but `result`.
  Outlook isn't in the copy cycle, so they work on `MailFiling` (in `AddinDocuments`, made anew at each start), straight
  on the server's API. A failure the server answered is logged by its status and code alone, as Healdan's words can name
  an attachment, and the log never names a subject, an address, an attachment or a Message-ID.
  - **`mail/status`** takes `messageIds`, 1 to 100 non-empty strings: the message's own Message-ID first, then its
    `In-Reply-To`, then its `References`, oldest first. It asks the server (`GET /api/v1/emails`) about the first,
    the second and the newest 19 `References` at most, 21 in all, and never more than about 6,000 characters of them,
    so the request line stays under the 8 KB that Tomcat and most proxies allow whatever the add-in sends. Ids are
    sent and matched as the server normalises them (`MessageIds`, which follows healdan-core's to the character):
    without angle brackets (every pair of them, so normalising again changes nothing) or the surrounding space Java's
    `strip()` trims, NUL as a space, and U+FFFD for a character beyond the Basic Multilingual Plane, such as an emoji.
    PostgreSQL would keep the emoji, but the helper and the server have to agree to the character, and `hd_email` is
    indexed by the result, so the rule stays. Ones the server counts as none (empty, over 998 characters) aren't sent. `copies` are the readable copies of the message's own id. `elsewhere` is true when the
    message is filed but its thread's newest copy is in a matter none of the message's copies is in, so the pane can
    say Filed in Another Matter. `suggestions` are the folders of the thread's copies, newest first, then the person's
    recent folders (`Suggestions`): only where they may file, none in a matter that holds the message already (where File
    Here could only answer `already-filed`), no repeats, five at most, each with its path written out from its matter
    down. A message filed where its thread is gets none, and no folder is read for it, as the pane offers File Here
    only for a message not filed or filed in another matter. The thread's folders are read five at a time, together,
    until there are five to offer. It never goes pending. An unreachable or refusing server is `500 internal-error`, but when only a folder can't
    be read for now (anything but `404` or `403`, which leave that folder out), the status answers without suggestions.
  - **The pane** (`clients/office/web/mail.html`, `mail.js`, `mail-glue.js`) is Outlook's page for these routes. `mail-glue.js`
    holds the Outlook calls (`diagnostics.platform`, `internetMessageId`, `getAllInternetHeadersAsync`, `getAsFileAsync`,
    `masterCategories`, `categories.addAsync`, the `ItemChanged` event) and `mail.js` the logic, which Node's tests run. It sends `mail/status` the ids from `threadIds`
    on each change, one check at a time (past 100 ids, the oldest `References` are left out, as the helper asks about
    the newest), and for a message with no Message-ID it sends `ping` instead, so pairing and signing in still show.
    It sends `mail/file` with the message as base64, which `call` treats as `file`: one that fails on the way is
    `lost-result`, never sent twice. Then it adds the category `Healdan`
    after `filed` or `already-filed` only: Outlook refuses a category its mailbox's list lacks, so the list gets `Healdan` first
    (preset colour `Preset7`, blue) when it's missing. A failure at either step is logged in the console, with Outlook's code, and
    the filing still counts. A filing that ends once another message is open adds no category, and the pane, showing the
    other message, says which message the outcome is about. One that ends on the same message adds it to the item open
    then, not the one the click took: Office.js gives `mailbox.item` a new object each time the message changes, so
    after A, B and A again the first may be stale. The manifest requires Mailbox 1.14, for `getAsFileAsync`,
    so an Outlook without it doesn't show the add-in. Outlook on the web and new Outlook for Windows have it too, and
    report their platform as `OfficeOnline`: where `Office.context.diagnostics.platform` is anything but `Mac`, the pane
    says it works in the new Outlook for Mac only and asks the helper nothing. An Outlook that names no platform is
    taken for the Mac, as every one with Mailbox 1.5 names it. It pairs as `Outlook`, with its key at `healdan.key.Outlook`. Everything the
    helper says goes on the page as text, and an address is a link only when it's http or https. Several messages at once
    are not handled yet: new Outlook for Mac 16.114 reports Mailbox 1.14 and has no `loadItemByIdAsync`, so the manifest
    doesn't declare `SupportsMultiSelect`, and the add-in asks for read/write mailbox for the category list. With several
    selected, Outlook turns the button off and closes a pinned pane, which comes back when one is selected.
  - **`mail/file`** files one message (`MailFiling.FileAsync`).
    - **With `folderId` (File Here),** it reads the folder's form (`GET /api/v1/folders/{id}/form`). When every required
      field has a value, its own or an inherited one, it files the message there at once with no properties and no
      attachments (`POST /api/v1/emails`), so a one-click filing never fails for a missing property. When the form needs
      something typed, or Healdan refuses the filing or the folder (anything but `already-filed` that isn't an outage),
      the Save window opens at that folder, with the refusal already shown (M5 spec §10).
    - **Without one (File…),** the window opens at `openAt` when it's given, and at Recent Folders otherwise. `openAt`
      and `folderId` are each a whole number above 0, or `400 bad-request`.
    - **The window** is the Save window's email mode, File to Healdan (M5 spec §7.3), shown after the helper asks the
      server what's in the message (`POST /api/v1/emails/inspect`): the folder and its form as for a document; the
      subject, From, To, CC, Sent and Received read-only (a line the message lacks isn't shown), with no name to type, as
      M1 names every email after its subject; and "Also file attachments as separate documents", unticked, with a tick
      for each attachment by name and size and none for inline parts. The box ticks and unticks them all, and each can
      be unticked while it's ticked.
    - **Its Save files through the window** (`IWindows.SaveEmailAsync`'s `submit`, which `MailFiling` builds around
      `POST /api/v1/emails`). While it waits, the folder browser, the places, the properties and the attachments are off,
      so the folder a refusal is about is still the one shown, and so are Save, Cancel and closing; the line by Save
      says "Filing the email in Healdan…". Filed, or `409 already-filed`, which counts as filed, closes the window with
      that outcome and the copy.
      A refusal (`409 filing-rule`, `403`, `413`, a `422`) shows in the window, which stays open to choose another folder
      or untick an attachment (`SubmitOutcome.Refused.Place`). A property's error shows under its field and keeps Save off
      until the field changes; an attachment's, whose field the server names by its index (`attachments[3]`), shows
      under its tick until the tick changes; anything else, a field name that doesn't parse included, shows on the line
      by Save, until the next Save or another folder is chosen. An outage (no answer, or a `5xx`) stays open too, saying
      "Can't reach Healdan. Try again." Cancel is `outcome: cancelled`.
    - **Before any window is up,** an outage on File Here, or any failure of `inspect` (no answer, one that isn't an
      email, a `401`), is told in the helper's notification and answered `500 internal-error`. A message over the upload
      limit (`413 too-large`) is answered `409 over-upload-limit` instead, with the server's words as `detail`, and the pane says so.
      It's a code apart from the port's own `413 too-large`, the helper's body limit, which raising the upload limit doesn't
      move. The log
      has Healdan's status and code, a `4xx` as a warning and a `5xx` as an error. The window's refusals are never
      notified: the window says them.
    - **Like `save-new`,** it answers `202` when it's still running after 20 s, while the window is up.
  - **`mail/file-many` and `mail/file-one`**, for filing several messages, come with it (M5 plan, Task 13). Until
    then the port doesn't have them, and answers `404 not-found`, as for any route it doesn't have, before it reads a
    body.
- **The add-in's routes and the channel's are separate lists:** the extension can't call these, nor the add-in the
  channel's.

### Pairing

- **`pair/start`** takes `Word`, `Excel`, `PowerPoint` or `Outlook`, nothing else, as the window shows it. The helper's
  pairing window shows a six-digit code from `RandomNumberGenerator`, and the answer's `pairingId` isn't the code.
  Outlook pairs by name, as one more app with its own key and the same certificate and codes; it isn't an
  `OfficeProgram`, because it isn't in the copy cycle (M5 spec §7.1). `Pairing.Apps` lists it last, so Settings shows
  it after PowerPoint.
- **`pair/finish`** with the code the user typed: the right one answers a key, 32 random bytes in base64url, which the
  add-in keeps and sends as `X-Healdan-Key`. A wrong one is `403 wrong-code` with the tries left; after three, or two
  minutes, or once a newer pairing has started, it's `403 pairing-expired`.
- **One pairing at a time:** a new one replaces the window and ends the one before. The window's Cancel ends its own
  pairing, and the window closes once the app has paired or the code has expired. Pairing needs no sign-in: a pairing
  under way goes on through a sign-out, and only quitting ends it.
- **Nine wrong codes in a row,** across pairings, and pairing rests for 10 minutes: `pair/start` answers
  `403 too-many-tries` and shows nothing. Otherwise another user of the Mac could start pairing over and over, three
  guesses at a time, faster than anyone types. A pairing that works starts the count again. Expiry and the rest go by
  the system's monotonic timer, not the time of day.
- **The keys:** `addin-keys.json` keeps each key's SHA-256 only, with its app and when it was paired. A request's key
  is compared with each hash in fixed time, read from the file each time, so one Settings forgets stops working at
  once. An app that pairs again gets a new key beside the old.
- **The log** names the routes, apps and refusals, never a header's value, a code, a key or a body.

## The LibreOffice Extension

`clients/libreoffice/` is Python, with UNO and the standard library only, for LibreOffice 26.2 and later.

- **`healdan_logic.py`** decides everything that doesn't need UNO: the commands, where the helper keeps its files,
  the channel, and the flows of Open, Save, Save As and the six buttons. The tests run it without LibreOffice.
- **`healdan/healdan.py`** is the thin UNO layer:
  - a dispatch interceptor on every window, the Start Center's included, attached once, which takes over every Open
    variant (`.uno:Open`, `.uno:OpenFromWriter`, `.uno:OpenFromCalc` and the rest), `.uno:Save` and `.uno:SaveAs`;
  - a protocol handler for the Healdan menu and toolbar (`org.healdan.libreoffice:`);
  - a job on LibreOffice's events, which attaches to new windows, sets a copy's title from the helper, tells the
    helper when a copy closes, and takes the copies out of Recent Documents.
- **The `.xcu` files** declare the menu, the toolbar and its name, the protocol handler and the job. `Addons.xcu`
  divides the toolbar into three groups with separators, and its `Images` node gives each of the six commands its
  images (see [The Images](#the-images)).
- **`description.xml`** holds the version the helper compares with the installed one: it installs the bundled
  extension only when that is newer, so a change to the extension's content comes with a new version. It also names
  the extension's icon for LibreOffice's Extension Manager.
- **The notices** show in the document's window as an infobar, with the notice's first sentence in bold and the rest
  in regular type. The flows and their tests still deal in whole sentences: `notice_parts` in `healdan_logic.py`
  splits one at its first full stop (not one inside brackets, as in an error's own words, nor one inside a version
  number), and `tell` in `healdan.py` passes the two parts to the infobar. Where there's no infobar (the Start
  Center), a message box shows the headline, a blank line and the detail. A notice of one sentence is a headline
  alone.
- **Long calls** run on a thread of their own while LibreOffice's thread keeps its events going, and what they change
  in the document goes back to LibreOffice's thread.
- **When the helper can't be reached,** Open and Save fall back to LibreOffice's own boxes, with one notice until the
  helper answers again. An unexpected error before any helper window was shown falls back the same way.
  - A copy's save is still stored, and followed like any other until the helper is back and sends it.
  - Once the helper answers anything, an error included, the infobars saying it isn't running go from the windows
    still showing one (`withdraw` in `healdan.py`). Every notice goes through `Flows.tell`, so `Flows` knows which
    windows those are, and leaves a window whose infobar a later notice has replaced.

`clients/libreoffice/build.sh` packages it as `healdan.oxt`, the same bytes from the same sources.

### The Images

The toolbar's and menu's images are in `clients/libreoffice/healdan/icons/`, and are committed, so building the
extension needs no .NET.

- **For each of the six commands,** a 16 px and a 26 px PNG in mid-grey, and a white pair for high contrast
  (`save-to-healdan-16.png`, `save-to-healdan-26.png`, `save-to-healdan-16-hc.png`, and so on). Save to Healdan and
  Open from Healdan carry Healdan's shield, so they aren't taken for LibreOffice's own Save and Open. The extension's
  icon is the mark at 42 px, with a white one (`healdan-42.png`, `healdan-42-hc.png`).
- **They're rendered, not drawn by hand,** from the helper's icons and mark, so the two look alike:

  ```bash
  dotnet run --project clients/helper/tools/IconRender
  ```

  Run it on a Mac whenever an icon changes (after `python3 clients/icons/write-helper-icons.py`, if a Tabler icon
  did), and commit what it writes. `IconRender` uses Avalonia's headless Skia drawing on
  `Windows/HelperIcons.axaml`'s geometry and `HealdanMark`'s shapes. It isn't in the solution, so `dotnet test` and
  CI don't build it, and nothing checks the images against their source. A second run writes the same bytes.
- **`Addons.xcu`'s `Images` node** maps each command's URL to its four files, through `%origin%`. The same images
  show beside the Healdan menu's items wherever LibreOffice shows pictures in menus.
- **The package carries `THIRD-PARTY-NOTICES.txt`,** with Tabler Icons' name, version and MIT licence, which the
  icons are drawn from. Update it with the icons.
- **The tests** (`test_package.py`) check that every command has its four images in the package at the right sizes,
  that the toolbar has its three groups, and that the extension's icon and the notice are there.

### Installing It by Hand

1. Run `clients/libreoffice/build.sh`.
2. Open `clients/libreoffice/healdan.oxt` in LibreOffice (double-click it, or **Tools › Extensions › Add**), accept,
   then quit LibreOffice with **⌘Q** and start it again.

Don't use `unopkg` on macOS. With LibreOffice 26.8 on macOS 27 it fails to reach the LibreOffice it starts
(`NoConnectException`), even with LibreOffice closed and `TMPDIR=/tmp`, and `unopkg list` hangs beside a running
LibreOffice. So the packaged helper never runs it on macOS: it opens its own `.oxt` in LibreOffice, once for each
helper version that brings a newer extension, and reads LibreOffice's registry under
`~/Library/Application Support/LibreOffice/4/user/` to see what's installed: at each start, as the menu opens, and
every 5 seconds while the extension is missing or older, so the menu, the menu bar icon's dot and Settings follow
what the user accepts. On Ubuntu the helper reads the registry the same way, under `~/.config/libreoffice/4/user`
(`ExtensionCheck`), as the menu opens and every 5 seconds while the extension is missing, so it also sees an extension
that LibreOffice asked the user to install. A start reads it only while LibreOffice is open; with LibreOffice closed it
runs `unopkg list`, and installs or updates the extension with `unopkg add` (`ExtensionInstaller`), which works there,
from `healdan.oxt` beside the executable; a helper version already checked, with the extension current, reads nothing.
With LibreOffice open, LibreOffice asks the user to install it, as on macOS.

## Running the Helper from Source

On a Mac, against a [development stack](../development-stack/) with the smoke overlay:

```bash
HEALDAN_HELPER_DEV_ROOT=$PWD/scratch/helper dotnet run --project clients/helper/Healdan.Helper
```

Sign in with the stack's address, such as `http://localhost:8080`: the helper allows plain HTTP for `localhost`
only. A Debug build run this way:

- keeps its files under `HEALDAN_HELPER_DEV_ROOT` when it's set, away from an installed helper's, and its sign-in
  under a keychain service of its own;
- takes its token from `HEALDAN_HELPER_DEV_TOKEN` instead of the keychain, when that's set, as one issued to its own
  device id: check-outs read as this computer's only when the token was;
- answers the windows from the JSON file `HEALDAN_HELPER_DEV_ANSWERS` names, for a check with nobody at the screen;
- isn't an app bundle, so macOS doesn't hand it links, it doesn't start at sign-in, and it carries no `.oxt`. On a Mac
  it posts no notifications (its notices become the menu's status line); on Linux it does post them, through
  `notify-send`.

Release builds have none of the variables. For links, notifications and the extension's install, build the app with
`clients/helper/packaging/mac/package.sh` (unsigned, without `SIGN_IDENTITY`, it runs on your own Mac) and open
`clients/helper/packaging/mac/out/Healdan Helper.app`. Only one helper runs per user: a second start finds the first
(through `channel.json` and, on Ubuntu, the lock), hands it any link it was started for, and quits (see
[The Channel](#the-channel)).

### Trying the Helper's Pages

[The helper's pages](#the-helpers-pages) are checked by hand on a Mac: a window with a web view can't be driven by the
tests, which never open one. You need a stack built from `master`, with the handover routes and the three pages, and a
Debug helper run as above and signed in to it, with LibreOffice and the extension. Keep `$HEALDAN_HELPER_DEV_ROOT/helper.log` open: the pages are the default, and `"serverPages": false` in
`$HEALDAN_HELPER_DEV_ROOT/settings.json` gives the native windows.

A Debug helper with its files elsewhere reaches only part of this (found in the first trial, 2026-12-13):

- **LibreOffice doesn't find it.** The extension reads `channel.json` from the installed helper's folder
  (`~/Library/Application Support/Healdan Helper/`), not from `HEALDAN_HELPER_DEV_ROOT`. Quit the installed helper,
  then link the Debug helper's file there, and remove the link before starting the installed helper again:

  ```bash
  ln -s "$HEALDAN_HELPER_DEV_ROOT/channel.json" "$HOME/Library/Application Support/Healdan Helper/channel.json"
  ```

- **Nothing after a first save can be tried.** The extension takes a document for a Healdan copy only in the
  installed helper's `Copies` folder, and the Debug helper's is under `HEALDAN_HELPER_DEV_ROOT`. So after a save
  from the page, Save, Save as New Version, Properties and Save as New Document all offer to file the document as a
  new one, its name taken from the copy's file. That's the rig, not the page. Never point a Debug helper at the
  installed helper's `Copies`: it would tidy the copies of documents checked out from the real server.
- **Word, Excel and PowerPoint need a server with HTTPS.** Their add-in is installed from a server, and the helper
  refuses one from another server than its own (`bad-origin` in the log), so the add-in from a real server doesn't
  pair with a helper signed in to `http://localhost`.

The items and parts below marked *(packaged app)* need the packaged app (the item that builds it is the last of the
Save page's items), against a test server with HTTPS that has the pages. The Save page's items come first, in order:

- [ ] **The Save page opens.** In LibreOffice, **Save to Healdan**. A window titled Save to Healdan shows the page, signed
  in, with no sign-in page. The log says `Save to Healdan window shown`, then `Save page ready in <n> ms`.
- [ ] **A save files the document.** Choose a folder, fill in the properties and **Save**. The window closes, the log
  says `Save to Healdan: save`, and the document is filed as one saved through the native window is.
- [ ] **Save to Local Computer…** closes the window, the log says `Save to Healdan: local`, and LibreOffice's own
  Save box opens.
- [ ] **Cancel,** then again with Esc, and again with the window's red button: each closes it, the log says
  `Save to Healdan: cancel`, and the document stays as it was.
- [ ] **Save as New Document** *(packaged app)* on a document opened from Healdan: the window is titled Save as New Document, and the
  page starts from the original.
- [ ] **With the stack stopped,** Save to Healdan: the log says `Save page not used:` with why (the connection was
  refused, or the server didn't answer within 5 seconds), then `Save to Healdan window shown`, with no
  `Save page ready` line, and the native window opens.
- [ ] **Against a server without the handover routes,** one from before the Save page, the native window opens at
  once, and the log says `Save page not used: the server answered 404 not-found`.
- [ ] **Against a server built from `master` without the helper app** (`-Dhealdan.web.skip=true`), whose handover
  names no pages: the native window opens at once, and the log says `Save page not used: the server has no Save page`.
  Only a server from before the Open and Properties pages, built without the helper app, still lands the window on a
  page that isn't there, and within 5 seconds the log says
  `Save page not used: the page didn't say it was ready within 5 seconds`, and the native window opens.
- [ ] **With `"serverPages": false`,** Save to Healdan opens the native window, and the log has no handover and no
  `Save page` line. Then remove the key again: the items after this one need the page.
- [ ] **Name is focused and selected** as the window opens, so typing replaces it.
- [ ] **From Word, Excel and PowerPoint** *(packaged app)* too, not only LibreOffice: Save to Healdan from each opens the page, and a
  save files the document.
- [ ] **No session is left behind.** After each close (Save, Cancel, the red button, a fallback once the page has
  loaded), the Admin app's Signed In shows
  no session left open for the device.
- [ ] **No device piles up.** After several saves, no "new device" email has come, and Signed-in Devices lists the
  helper's device once, not a row for each save.
- [ ] **A token revoked before Save:** revoke the device in Signed-in Devices, then Save to Healdan. The log says
  `Save page not used: the server answered 401 unauthenticated`, the helper asks for the sign-in again, and no page
  window opens: the rest is the native window's path, as without the page.
- [ ] **A token revoked while the window is open:** revoke it, then open another folder on the page (or search), as
  the page finds out only when its next call is refused with `401`. It then shows its line saying it's no longer
  signed in, and Cancel still closes the window (`Save to Healdan: cancel`).
- [ ] **Esc inside the page** with File Format's list open, and in the search box, doesn't close the window: the
  list closes, and the search box keeps the focus.
- [ ] **A name with `/`** keeps Save off on the page. Should a Save the helper refuses still get through, the log
  says `Save page not used: the page's answer didn't pass the helper's checks` and the native window opens, from the
  app's own name.
- [ ] **After any fallback** the native window comes to the front with the keyboard: typing goes into its Name.
- [ ] **The page stays put.** Drag a file from Finder onto the page, and use the context menu's Reload: the page
  stays, signed in, and the log says `Save page: a reload or another page's load was refused, as the page was ready`,
  once. A dragged file may leave no line: in the first trial WebKit attempted no load of it; had it tried, the log
  would say `Save page: a load of a file address was refused`. Nothing opens outside the window but one link
  to another host, in the browser; a second says it was refused.
- [ ] **The packaged app.** Build it unsigned with `clients/helper/packaging/mac/package.sh 0.0.0-savepage`, quit
  any other helper, and open `clients/helper/packaging/mac/out/Healdan Helper.app`. It starts and signs in as the
  installed helper does. A Release build has no `HEALDAN_HELPER_DEV_ROOT`, so read
  `~/Library/Logs/Healdan Helper/helper.log`. Save to Healdan opens the page, with the same log lines as above.

**Open** (from LibreOffice, then from Word, Excel and PowerPoint *(packaged app)*, and from the menu's Open from Healdan…):

- [ ] **The page opens** on Recent, Documents, with the search on Documents. The log says `Open page ready in <n> ms`.
- [ ] **The jump.** `#n` and Enter shows that document alone, selected; `#n v2` selects that version in Versions.
- [ ] **Enter and double-click** on a document open it; on a folder, a matter or a client they go into it. Choosing
  Recent › Clients switches the search to Clients.
- [ ] **A client's matters.** A client opened under Recent › Clients lists its own matters alone, by number, under a
  heading with its name and "Client" with its number, even when its number is in another client's name. Back returns to
  Recent Clients. The Save page does the same.
- [ ] **Each read-only case.** An older version ("Older version: opens read-only"), a document you may not edit, a PDF
  with CoffeePDF's Healdan switch off (it opens read-only in the default app, with the note) and on (it edits), and a
  file for the default app ("Only office documents can be edited from here: this one opens read-only."). The box is
  ticked and greyed, and Open opens it read-only. Close the Open window and open it again after turning CoffeePDF's
  switch on or off: the page has the list of what opens for editing (`editable`) from when it loaded.
- [ ] **A document held on another computer** opens the Checked Out on Another Computer window, as the native window's
  choice does.
- [ ] **Open from Local Computer…** shows from an app, and closes the page for the app's own Open box; from the menu it
  isn't there.

**Properties** *(packaged app)* (from LibreOffice, then from Word). On a Debug helper Properties offers to file the
document as new, so every check below needs the packaged app:

- [ ] **The page opens** at 440 × 600 for the document, with `Properties page ready in <n> ms` in the log.
- [ ] **A change is saved** and shows in the app's title or footer as before; the log says what the route answered.
- [ ] **A refused value** is marked on its field, with "Healdan didn't take some of the values: see the fields marked."
  in the foot, and the window stays.
- [ ] **A document checked out to someone else** shows read-only, with the note and Close.

**All three pages:**

- [ ] **A server without the handover routes:** the native window opens at once, and the log says
  `<Page> page not used: the server answered 404 not-found`.
- [ ] **A server with the Save page but not the new pages** (one from between the Save page and these) answers the
  handover without `pages`: Open and Properties open their native windows at once, the log says
  `Open page not used: the server has no Open page` (or Properties'), and Save to Healdan still opens its page.
- [ ] **A server from `master` with the routes but no helper app at all** (`-Dhealdan.web.skip=true`): each page's
  native window opens at once, and the log says `<Page> page not used: the server has no <Page> page`.
- [ ] **A server's pages are remembered for 10 minutes:** against a server with the Save page but not the new pages,
  a Save to Healdan, then Open from Healdan: the Open window opens at once, and the helper's log says
  `Open page not used: the server has no Open page, as its last handover said`, so no code was asked for.
- [ ] **`"serverPages": false`** gives every native window, with no handover in the log.
- [ ] **Dates follow the Mac's region,** not only its language: with the region set to the United Kingdom and the
  language to English (US) in System Settings › General › Language & Region, the Open page's Edited column and Date
  Filed, and a filed email's Sent on the Properties page, read in the UK's order ("12 Oct 2026"), as the user manual says.
- [ ] **The keyboard, dark mode, memory, a revoked token and the session's end,** as the Save page's trial judged
  them, for Open and Properties too.

The spec's trial (§12) then judges what a user would notice: how fast the window opens beside the native one (from
the `Save page ready` lines), the keyboard focus from Word and from LibreOffice, dark mode, and WebKit's memory in
Activity Monitor with the window open and after it closes. Every window loads afresh, as the non-persistent store
keeps no cache between windows, so there's no "warm" open to time apart from WebKit's processes already running. Look too for anything WebKit left on
disk for the helper under `~/Library/WebKit/` and `~/Library/Caches/` after the window closes.

## Tests

- **The helper's core** has tests for each part, the cycle's failure cases included, against a fake server
  (`FakeApi`) and a fake LibreOffice that writes files and lock files (`FakeApp`). A fake `IOfficeScripting`
  (`FakeScripting`) stands in for Word, Excel and PowerPoint, with their owner files, and renames, saves and reopens
  copies as they do. Its `Recover` is Word's in the owner's walkthrough, which left the owner file the crash left as it
  was, and `RecoverWritingTheOwnerFile` the trial's, which runs before it writes the owner file, as Word does.
  `WriteOwnerFileAgain` writes the owner file alone, so a test can have the program run first, and `IsOpenHold` holds
  a look's answer. `OfficeRenameTests` and `OfficeCrashTests` run the cycle over it.
- **The cycle's tests wait for what they need,** not for a fixed time, so a slow runner can't change what they see.
  `Wait.Until` polls for it (a confirmation, a save reaching `FakeApi`, or one queued, through the internal
  `CopyCycle.QueuedHash`). Where two writes must make one save, the test stops the settle's clock (a `PausableClock`
  in `CycleTimings.Clock`) between them. It stops it too while a write in place that must go up whole is made,
  since the write empties the file first. The save-back's look is timed on the same clock, so a test that checks the
  look is still going stops it first. A copy checked in and deleted is waited for with `Wait.Gone`, as the store
  deletes the copy, then its record, then its apps' lock and owner files.
- **Each test class that runs a cycle, a session or a server deletes its folder with `TempFolder.Delete`,** not
  `Directory.Delete`. Disposing a cycle or session stops its work without waiting for it, so a record or a log line
  can land while the folder is deleted; the delete is tried again for up to two seconds.
- **`AddinServerTests`** run a real add-in's port on ports the system says are free, with a client that trusts only
  the test's certificate, and send what a web page, another program or another Healdan's page would.
  `PairingTests` and `AddinHandlerTests` cover pairing and the routes, and `PendingResultsTests` a route that answers
  `202` and is collected through `result`. Those run with a hold time of milliseconds, and a slow route waits on a gate
  the test opens rather than for a fixed time. `PairingTests` stop a `PausableClock`, whose time of day stops with it
  (read once, as it stops), so the time a key was paired equals the test's own reading to the tick. `MailStatusTests` and `SuggestionsTests` cover Outlook's `mail/status`,
  and `MailFileTests` its `mail/file`, against `FakeApi`, which also answers `GET /emails`, `GET /folders`, a folder's
  form, `POST /emails/inspect` and `POST /emails`; `SaveEmailWindowTests` drive the Save window's email mode headless.
- **`HelperPageBridgeTests`, `HelperPageHandoverTests`, `SavePageTests`, `OpenPageTests` and `PropertiesPageTests`** cover [the helper's pages'](#the-helpers-pages)
  rules, the shared ones and each page's own: the addresses the web view may load, which of the page's messages count and
  the answers they make, text that isn't a message, the request's script, and each way the handover fails over to
  the native window. No test makes a `HelperPageWindow`, as a web view needs a display and WebKit, so the window is
  checked by hand ([Trying the Helper's Pages](#trying-the-helpers-pages)). `AppWindowsTests` show plain windows headless,
  without the Dock and focus calls (`WindowPlatform.None`): Avalonia raises `Opened` inside `Window.Show`, so a window
  that closes as it opens must still be answered and hold no links back. They drive `PageOrNativeAsync` with a fake
  handover and a fake page window: a page's answer is the route's, a fallback or no handover opens the native window
  of the same kind, holding the focus across the switch, a request of a kind on its way is cancelled while another
  kind's isn't, and with the setting off, or off macOS, no handover is asked for. Open's and Properties' routes are
  driven the same way: a page's `open` reaches the cycle's seam once, a fallback opens the native Open window, and
  a page's `saved` is Properties' answer.
- **`ContractTests`** fail when the client calls a route `openapi.yaml` doesn't have, or a record (`[Schema]`) reads
  a field its schema lacks. A server change that would break the helper changes it in the same pull request.
- **`LoopbackReceiverTests` and `ProviderSignInTests`** run the receiver on real sockets, at ports the system gives, so
  parallel tests and the Ubuntu runner never meet. Where a request must be answered before the wait's time runs out,
  the test gives `LoopbackReceiver.Start` a clock that moves only by hand. `SessionServer` plays Healdan's two ends:
  `/api/signin/<id>` sends the browser back with a one-time code (or with `error`), and the exchange checks the verifier against the
  challenge and the address, and works once. A fake `IBrowser` plays the person: it asks `SessionServer` to sign in,
  then follows its redirect to the helper's real listener, and records where the listener sent it on. `PkceTests`
  hold the challenge to RFC 7636's appendix B.
- **`SignInWindowTests`** drive the Sign In window headless, with a fake prompt: the two steps, Return on the
  address connecting with no password sent, a second Return or an early Space pressing no provider's button,
  Continue's problems and its busy state, an address changed while it connects, Change and its absence for a fixed
  address, a kept address opening on the choices and its retry (stopping at Close and at Change, and dropping a late
  answer), Try Again, the buttons and the folded form, the wait and its Cancel, a refusal and the browser's time running
  out on the error line and the focus it leaves, and the notice of a sign-in that ended. `HelperSessionTests` run `TrySignInWithProviderAsync` with the
  fake browsers above.
- **`Category=Stack`** tests run against a real stack, and skip without `HEALDAN_STACK_URL`: `StackCycleTests` the
  cycle, and `StackProviderSignInTests`, which also needs `HEALDAN_STACK_SIGNIN_PROVIDER`, a sign-in through the
  smoke stack's stand-in Keycloak. Its fake browser follows the redirects with a cookie jar, fills in Keycloak's login
  form as `HEALDAN_STACK_SIGNIN_USER` with `HEALDAN_STACK_SIGNIN_PASSWORD`, and sends Keycloak's own name,
  `keycloak:8080`, to `HEALDAN_STACK_KEYCLOAK` (its `host:port` on this computer) through a `SocketsHttpHandler`'s
  `ConnectCallback`. The smoke test's step 5d runs both in CI.
- **`Category=MacKeychain`** tests use your real keychain, so they run only when you ask.
- **`Category=MacOffice`** tests drive the real Word, Excel and PowerPoint through `MacOfficeScripting`: they open,
  change and close throwaway documents, each test in its own folder inside `healdan-office-tests` in the temporary
  folder, and the apps ask for Automation and Grant File Access the first time. Grant File Access opens in a test's own
  folder: go up one level and grant `healdan-office-tests`, and the app asks no more, in that run or later ones. They
  skip unless `HEALDAN_MAC_OFFICE=1` is set. `EveryScriptCompiles` compiles every AppleScript against the apps'
  dictionaries with `osacompile`, starts nothing, and runs on any Mac that has the three apps.
- **`NoticesTests`** fail when the packages `Healdan.Helper/THIRD-PARTY-NOTICES.txt` names differ from those the app
  restores (its `obj/project.assets.json`), ids and versions both. The file is About's Open-Source Notices, built
  into the app. A package added or moved needs its notice: its copyright and licence text, from the package or its
  repository at that version, in a section whose `Packages:` line names it. The .NET section holds the runtime
  pack's own `LICENSE.TXT` and `THIRD-PARTY-NOTICES.TXT`, and names the pack it took them from; refresh it when the
  helper moves to a new .NET release.
- **`MarkTests`** fail when About's mark, `Windows/HealdanMark.axaml`, and the docs site's `site/static/favicon.svg`
  draw different shapes.
- **`IconsTests`** fail when `Windows/HelperIcons.axaml` and the SVGs in `clients/icons/tabler/` draw different
  shapes, or when the SVGs aren't the spec's list, `SpecNames`. After adding or changing an icon, run
  `python3 clients/icons/write-helper-icons.py`, and add a new one to `SpecNames`.
- **`TokensTests`** fail when `Windows/HelperTokens.axaml` and the web apps' `tokens.css` differ, in either theme.
  After a token changes, run `python3 clients/helper/tools/write-helper-tokens.py`. They also fail when the helper's
  windows or code name an `Hd` resource that neither `HelperStyles.axaml` nor `HelperTokens.axaml` has, as a token
  renamed or removed would otherwise take a colour away without a word. `HelperTokensTests` checks that
  the styles find the tokens, that each of Fluent's colours `HelperStyles.axaml` names a token for follows it, that
  the focus ring and the open entry's bar are their tokens' colours, and that the place shown is drawn as the open
  entry.
- **`AttentionTests`** pin when the menu bar icon shows its dot, and the reason its tooltip gives.
- **Dates and times** follow the computer's region (`CultureInfo.CurrentCulture`, which .NET reads from macOS), so a
  test of `When`, `DocumentDetails`, `Browser` or `Warnings` names its culture as it names its time zone, en-GB or
  en-US. ICU puts a narrow no-break space (U+202F) before AM and PM.
- **`SystemFontTests`** lay San Francisco out at each size the helper uses, Regular and SemiBold, and fail when a
  width is more than 0.2% from CoreText's own layout of the same text. They run on macOS and skip elsewhere.
- **The extension's tests** cover `healdan_logic.py` (the notices' headlines and details included) with fakes for
  LibreOffice, and build the `.oxt` and check that its files agree: the toolbar, the images and the notice. A real
  LibreOffice isn't part of them.
- **The add-in's tests** (`clients/office/test/*.test.js`, Node's built-in runner) run without Office:
  - `healdan.test.js` covers `web/healdan.js`: finding the helper's port, the calls with the protocol and the key,
    following a `202` through `result`, pairing, each button's flow in Word, Excel and PowerPoint, the pane's texts, and
    what the buttons tell the pane. A fake `fetch` plays the helper's port and a fake `office` object the glue. They
    also fail when the ports differ from the helper's `AddinPorts` or the server's Content-Security-Policy.
  - `office-glue.test.js` covers `web/office-glue.js` against a fake Office.js that logs what it's asked: the slices
    and their base64, the mark in Word and Excel and none in PowerPoint, and Insert Doc ID's property and field.
  - `commands.test.js` covers `web/commands.js`: the function names against the manifest's, `event.completed()` once
    however a press ends and not before the message window closes, unless Office never answers for the window or the
    press reaches its limit, the window's address, the detail sent to it and the key taken from it, and the busy note.
  - `taskpane.test.js` covers `web/taskpane.js` on a fake page made from the real `taskpane.html`: pairing, the status,
    a slow helper, and the messages. They also fail on an inline script or an id the script asks for and the page
    lacks.
  - What Office.js and Office's web view really do is checked by hand, with the owner, in Word, Excel and PowerPoint:
    the Content-Security-Policy against Office.js, the message window and its two-way messages with the button, and the
    ribbon. In Outlook it's the policy against Outlook's own Office.js, which loads `MicrosoftAjax.js` as Word's doesn't.
    `AddinResourceTest` checks that the server serves every file the pages load.

The windows' look, focus, notifications and LibreOffice's own screens are checked by hand: each pull request that
changes them lists its checks for the owner.

## Releases

A `helper-v1.2.3` tag builds `Healdan-Helper-1.2.3.dmg`, signed with the Developer ID and notarised, and attaches it
to the tag's GitHub release. [Releasing the macOS Helper](../continuous-integration/#releasing-the-macos-helper) has
the steps and the secrets.

- **The bundle** is `com.healdan.helper`: one self-contained file for Apple silicon, with `healdan.oxt` in
  `Contents/Resources`. It registers `healdan:` and starts out of the Dock (`LSUIElement`).
- **The hardened runtime** has two exceptions (`clients/helper/packaging/mac/entitlements.plist`): `allow-jit`, for
  .NET's JIT, and `automation.apple-events`, which lets the helper drive Word, Excel and PowerPoint with AppleScript.
  `Info.plist`'s `NSAppleEventsUsageDescription` is what macOS's Automation prompt says. The bundle's native libraries
  are signed with the helper's own Developer ID, so library validation accepts them.
- **The icon,** `AppIcon.icns`, is Healdan's mark from the docs site's `site/static/favicon.svg` on macOS's rounded
  square. `clients/helper/packaging/mac/make-icon.swift` draws it each time `package.sh` runs, so changing the
  favicon changes the helper's icon too. About's mark is the same shapes in XAML, as Avalonia doesn't read SVG, and
  `MarkTests` fails until it's redrawn. The menu bar icon follows the mark too: it's drawn at run time from
  `HealdanMark`'s shapes, in one colour.
- **The version** is the helper's own, from its tag. The helper checks `GET /server`'s `apiVersion`, and refuses a
  server whose API it doesn't speak.
- **The login item:** after its first sign-in, the installed helper registers itself to start at sign-in, with
  `SMAppService`. It doesn't when it runs from the disk image, or from where macOS runs a downloaded app until it's
  moved (App Translocation).

## Linux

The helper works on Ubuntu 26.04 with LibreOffice. Microsoft Office, CoffeePDF and Outlook
aren't on Linux, so those parts of the helper stay macOS's. The core, and its tests, run on Ubuntu in CI too.

- **One helper per user, and links in arguments:** see [The Channel](#the-channel).
- **Notices** go through `notify-send` (`NotifySend`, from `libnotify-bin`), run off the caller's thread, one after another so they keep their order, as the
  cycle and the channel post them from their own threads and `notify-send` can wait on the desktop. When one can't be
  shown, it's the menu's status line, as on macOS.
- **The keychain** is the Secret Service through `secret-tool` (`SecretToolKeychain`, from `libsecret-tools`; GNOME
  Keyring), with a 2-minute limit, as a locked keyring asks for its password. A missing `secret-tool` says to install
  `libsecret-tools`.
- **The registry read** is on both systems, at different times: see [Installing It by Hand](#installing-it-by-hand).
- **Crash detection** counts only the user's own LibreOffice (`OwnProcesses`: `soffice.bin` processes of the user's
  uid, read from `/proc`, not zombies, and in the helper's pid namespace, as a rootless container's root is the user's uid), so another user's, or a container's, LibreOffice can't hide a crash.
- **The tray icon** is drawn at run time as on macOS (`Tray/TrayIcons.cs`), white for GNOME's dark top bar. It needs the AppIndicator extension, which
  Ubuntu has on by default. GNOME's Wayland raised the windows and gave the focus back, so no notification fallback
  was needed.
- **The start-up crash** the trial saw with .NET's own HarfBuzz library didn't recur, so there's no
  `UseSystemHarfBuzz()`.

### The Package

`clients/helper/packaging/linux/package.sh <version> <amd64|arm64>` builds
`clients/helper/packaging/linux/out/Healdan-Helper-<version>-<arch>.deb`. It publishes the helper self-contained, not as
a single file (only macOS's signing needs that), and drops .NET's `libcoreclrtraceptprovider.so`, which needs
`liblttng-ust.so.0`, a library Ubuntu 26.04 lacks, and loads only with LTTng tracing on. The Debian version is
`X.Y.Z~pre` for `X.Y.Z-pre`, so a release candidate sorts before its release; the maintainer is `The Healdan Project`,
with no address.

| Path | What it is |
|---|---|
| `/opt/healdan-helper/` | The helper (`HealdanHelper`) and its libraries, with `healdan.oxt` beside it |
| `/usr/share/applications/healdan-helper.desktop` | The desktop entry: `x-scheme-handler/healdan`, `Exec=/opt/healdan-helper/HealdanHelper %u` |
| `/etc/xdg/autostart/healdan-helper.desktop` | Starts the helper at sign-in |
| `/usr/share/icons/hicolor/scalable/apps/healdan-helper.svg` | The docs site's `site/static/favicon.svg` |
| `/usr/share/doc/healdan-helper/copyright` | The licence notice |

- **`Depends`:** `libsecret-tools`, `libnotify-bin`, `xdg-utils` (the default app's `xdg-open`), `libreoffice-core` (named so that apt never satisfies
  `libreoffice-script-provider-python` with `libreoffice-core-nogui`, which has no windows),
  `libreoffice-script-provider-python`, `libharfbuzz0b`, `libice6`, `libsm6`, `libfontconfig1`, `libx11-6`, `libxi6`,
  `libxrandr2`, `libxcursor1`, `libxext6`, `libxfixes3` (the X libraries Avalonia loads at run time), `libicu78`,
  `libssl3t64`, `zlib1g` and `libstdc++6`. `libicu78` ties the package to Ubuntu 26.04. **`Recommends`:**
  `libreoffice-writer`, `-calc`, `-impress` and `-draw`, which apt installs by default.
- **Installing:** `sudo apt install ./Healdan-Helper-<version>-<arch>.deb`. Installing a newer one over an older works,
  and `postinst` then says "Quit Healdan Helper and open it again to use the new version.", as the old helper runs until
  it's quit. The autostart entry is a conffile (`DEBIAN/conffiles`), so an administrator's edit survives an upgrade.
- **CI** builds both `.deb`s and attaches them to a release: see
  [Releasing the Ubuntu Helper](../continuous-integration/#releasing-the-ubuntu-helper).
- **The autostart entry** is all the helper does about starting at sign-in on Ubuntu: it logs that the entry starts it,
  where on macOS it registers a login item. A person turns it off with an entry of their own in
  `~/.config/autostart` (or `$XDG_CONFIG_HOME/autostart`) that says `Hidden=true` or `X-GNOME-Autostart-enabled=false`,
  which GNOME Tweaks' Startup Applications writes; Settings' Start at Sign-In row reads both files
  (`AutostartEntry`). The user's entry stands in for the system's whole, as the desktop reads them; without one, the
  system entry's own `Hidden=true` or `X-GNOME-Autostart-enabled=false` (an administrator's edit) is Off. The entry has
  `TryExec`, so after a removal that keeps it (it's a conffile) nothing tries to start a helper that's gone.
