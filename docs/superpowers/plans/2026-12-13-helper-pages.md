# The Helper's Pages (Properties, Open, and the Pages by Default) Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Make the helper's server pages the default on macOS, and add Open from Healdan and Properties as pages beside Save, through one shared window and bridge (Healdan-Project/healdan#421).

**Architecture:** The helper's `SavePageWindow` and `SavePageBridge` become `HelperPageWindow` and `HelperPageBridge`, which hold any page under `/helper/`; each page (`SavePage`, `OpenPage`, `PropertiesPage`) adds only its request and the checks on its answers, in `Healdan.Helper.Core`. On the web side, `apps/helper` gains `/helper/open` and `/helper/properties` on one bridge, built from parts moved into `@healdan/shell` from the User app. One server change: the handover's answer lists the helper pages the server serves (`pages`, spec §6.5, §8), so a helper opens only a page the server has.

**Tech Stack:** .NET 10 and Avalonia 12 with `Avalonia.Controls.WebView` (xUnit tests); React 19, TanStack Query, `@healdan/ui` and `@healdan/shell` (Vitest, Playwright); Hugo docs.

**Spec:** `docs/superpowers/specs/2026-12-13-helper-pages-design.md` (cited as "spec §n"). It builds on `docs/superpowers/specs/2026-12-12-helper-save-page-design.md` ("the Save page's design"). Read both.

**Pull requests (spec §9).** Five, each to `master`, merge commits only. Tasks 1 → 2–3 → 13–14 are the helper's chain; Tasks 4–7 → 8–12 the web's. The chains touch no common file, so they can run in two worktrees at once (each with its own Maven and npm state); stacked pull requests still target `master`.

| PR | Tasks | What it ships |
|---|---|---|
| 1 | 1 | The Save page by default (`serverPages`) |
| 2 | 2, 3 | One window and one bridge, helper only, Save unchanged |
| 3 | 4, 5, 6, 7 | The moves into `@healdan/shell`, no behaviour change |
| 4 | 8, 9, 10, 11, 12 | The Open and Properties pages, the shared web bridge, the browser specs |
| 5 | 13, 14 | The helper's Open and Properties through the shared window, and their docs |

Then Task 15, the owner's trial.

## Global Constraints

- The pages open only on macOS; off macOS the setting isn't read and every window is native (spec §6.4).
- The setting is `HelperSettings.ServerPages`, JSON `serverPages`, **true unless set to `false`**; `savePage` is no longer read; it has no place in the Settings window (spec §6.4).
- Page paths: `/helper/save`, `/helper/open`, `/helper/properties` (spec §6.1).
- Windows: Save as today (1000 × 660, minimum 820 × 460); Open **1000 × 600, minimum 820 × 440, "Open from Healdan"**; Properties **440 × 600, minimum 380 × 360, "Properties"** (spec §4.1, §5).
- Log lines: `Save page not used: <reason>`, `Open page not used: <reason>`, `Properties page not used: <reason>`, and `<Name> page ready in <n> ms` (spec §6.1). The log never holds the device token.
- Messages, exactly (spec §6.3): every page sends `{ "type": "ready", "version": 1 }` and may send `{ "type": "cancel" }`. Open's request `{ "type": "request", "fromApp": bool, "editable": [".docx", …] }`, its answers `{ "type": "open", "docNumber", "version", "readOnly" }` and `{ "type": "local" }`. Properties' request `{ "type": "request", "docNumber" }`, its answer `{ "type": "saved" }`. Save's are unchanged.
- The routes' answers stay `WindowAnswers.Opened()`, `Saved()`, `Local()`, `Cancel()`, `Save(…)` (spec §2).
- Words the native windows have are kept verbatim (spec §4.2, §5): "Choose a document to see its properties and versions.", "Double-click to open it.", "Older version: opens read-only", "Opens read-only: you can't edit this document", "You can't open this document here", "PDFs open read-only in the computer's default app. Turn on Healdan support in CoffeePDF to edit them there.", "Only office documents can be edited from here: this one opens read-only.", "These properties can't be changed now: you may not edit this document, or it's checked out to someone else.", "Healdan didn't take some of the values: see the fields marked.", and the holder lines from `Holds.Text`, every case: "checked out to you on <device>", "checked out to you", "checked out to <name>", "locked by you" and "locked by <name>", capitalised at the start of a line.
- Every helper rule lives in `Healdan.Helper.Core`; the windows hold none (`clients/CLAUDE.md`).
- Screens use React Aria only through `@healdan/ui`; a shared part's CSS classes carry its name; strings go in `apps/helper/src/strings/en-US.ts` under `helper.` (`healdan-web/CLAUDE.md`, `apps/helper/CLAUDE.md`).
- Every new source file opens with `SPDX-FileCopyrightText: 2026 The Healdan Project` and `SPDX-License-Identifier: LGPL-3.0-only` in its comment syntax.
- One server change, in PR 4: `POST /v1/auth/handover`'s answer gains `pages`, the `/helper/` paths the server serves, in `openapi.yaml` and the API's docs (spec §6.5, §8). The helper opens a page's window only when `pages` names it, and a handover without `pages` means the Save page alone. No upstream file changes.
- Docs change in the pull request whose code they describe; pictures use the demo firm, never real names (spec §12; Writing Docs).
- Commit messages end with `Co-Authored-By: Claude Opus 5.5 <noreply@anthropic.com>`; pull request bodies end with `🤖 Generated with [Claude Code](https://claude.com/claude-code)`.

## Review Focus

1. **A window hearing another page.** An Open window whose web view somehow reaches `/helper/save` must neither load it nor act on its messages. Pinned in Task 2 (`AWindowTakesMessagesFromItsOwnPageOnly`, `TheWebViewLoadsOnlyItsOwnPage`).
2. **A version row that kept the file.** After a Properties save the newest version row holds the current file under a newer version number; picking it must open the current file, not force read-only. Pinned in Task 10 (`a row holding the current file opens it for editing`).
3. **Local from the menu.** A `local` answer from an Open window the menu opened (no app's box to go back to) must not reach the route. Pinned in Task 13 (`LocalIsRefusedWithoutAnApp`).
4. **Open before the details arrive.** Open pressed (or Enter) on a row whose details are still loading must open the current file with only what the row says, never a version from the last document. Pinned in Task 10 (`Open before the details load sends the row's doc # and no version`).
5. **A double Save in Properties.** A second press while the `PATCH` is on its way must send nothing. Pinned in Task 5 (`Save is off while its PATCH is on its way`).

---

## PR 1: The Save page by default

### Task 1: `serverPages`, on unless off, and the Save page's docs

**Files:**
- Modify: `clients/helper/Healdan.Helper.Core/Settings/HelperSettings.cs:50-54`
- Modify: `clients/helper/Healdan.Helper.Core/Ui/SavePageBridge.cs:54` (`Wanted`)
- Test: `clients/helper/Healdan.Helper.Core.Tests/Settings/HelperSettingsTests.cs:42-58`, `clients/helper/Healdan.Helper.Core.Tests/Ui/SavePageBridgeTests.cs:469-470`
- Docs: `site/content/developer/desktop-clients.md` ("The Save Page, a Trial" at line 408, "Trying the Save Page" at line 912), `site/content/developer/writing-docs.md` (Screenshots), `site/content/user/office/saving-to-healdan/index.md` and `save-to-healdan.png`, `clients/helper/CLAUDE.md` (the Save page paragraph), `healdan-web/web/apps/helper/CLAUDE.md` (its opening paragraph), `docs/superpowers/specs/2026-12-12-helper-save-page-design.md` (a `Changed` line)

**Interfaces:**
- Produces: `public bool ServerPages { get; set; } = true;` on `HelperSettings` (JSON `serverPages`). `SavePageBridge.Wanted(HelperSettings settings, bool macOS) => settings.ServerPages && macOS`.

- [ ] **Step 1: Replace `TheSavePageIsOffUnlessSetByHand` with the failing test**

```csharp
[Fact]
public void TheServerPagesAreOnUnlessSetOff()
{
    Assert.True(HelperSettings.Load(Paths).ServerPages); // nothing saved yet
    new HelperSettings { Server = "https://healdan.example" }.Save(Paths);
    Assert.Contains("\"serverPages\": true", File.ReadAllText(Paths.Settings), StringComparison.Ordinal);

    File.WriteAllText(Paths.Settings, """{ "server": "https://healdan.example", "serverPages": false }"""); // set by hand
    Assert.False(HelperSettings.Load(Paths).ServerPages);
    HelperSettings.Update(Paths, s => s.LoginItemRegistered = true);
    Assert.False(HelperSettings.Load(Paths).ServerPages); // kept by an update

    File.WriteAllText(Paths.Settings, """{ "server": "https://healdan.example", "savePage": false }"""); // the trial's key
    Assert.True(HelperSettings.Load(Paths).ServerPages);
}
```

In `SavePageBridgeTests.ThePageIsWantedOnlyWithTheSettingOnAMac`, build `new HelperSettings { ServerPages = setting }`.

- [ ] **Step 2: Run them and see them fail**

Run: `dotnet test clients/helper/Healdan.Helper.sln --filter "FullyQualifiedName~HelperSettingsTests|FullyQualifiedName~SavePageBridgeTests"`
Expected: build error, `HelperSettings` has no `ServerPages`.

- [ ] **Step 3: Replace `SavePage` with `ServerPages = true` and point `Wanted` at it**

Its doc comment: Save to Healdan, Open from Healdan and Properties open the server's pages in a web view of the helper's on macOS (helper pages spec §6.4); true unless set to `false` by hand, for testing; the Settings window doesn't show it.

- [ ] **Step 4: Run the helper's whole suite**

Run: `dotnet test clients/helper/Healdan.Helper.sln`
Expected: PASS.

- [ ] **Step 5: The docs**

- Desktop Clients: "The Save Page, a Trial" becomes "The Save Page": it's the default on macOS; the setting is `"serverPages": false` to get the native window back, read at each Save. "Trying the Save Page" gains, before its rows: `"serverPages": false` gives the native window with no handover in the log; a server without the handover routes gives the native window at once with `Save page not used: the server answered 404`; a server with the routes but without the helper app lands on a `404` and gives the native window within 5 seconds.
- Writing Docs' Screenshots: a helper page's picture is the page in headless Chrome at the window's size (1000 × 660 for Save, 1000 × 600 for Open, 440 × 600 for Properties), handed over as `pnair` on the demo stack (a device token from `POST /api/v1/auth/tokens`, then the handover, as `e2e/helpers.ts`' `handOver` does), with the request in the address (the test path, `apps/helper/CLAUDE.md`), `TZ=Europe/London`, light mode. Avalonia's Developer Tools can't capture a web view's content.
- Saving to Healdan: the text describes the page (its layout is the Save page's design §6.2); retake `save-to-healdan.png` as Writing Docs now says, in 1002.1's Drafts as the current picture is, and rewrite its alt text to what it shows.
- `clients/helper/CLAUDE.md`: the Save page paragraph says the page is the default with `"serverPages": false` to turn it off, in place of "a macOS-only trial … with `"savePage": true`". `apps/helper/CLAUDE.md`: its first paragraph drops "a trial behind the helper's hidden `savePage` setting".
- The Save page's design: add `- **Changed:** 2026-12-14: the page is the default, behind \`serverPages\` (helper pages spec §6.4).`

- [ ] **Step 6: Build the docs**

Run: `hugo --source site --panicOnWarning && python3 .github/scripts/check-site-sources.py && python3 .github/scripts/check-site-links.py`
Expected: no errors.

- [ ] **Step 7: Commit and open PR 1**

```bash
git add clients/helper site docs healdan-web/web/apps/helper/CLAUDE.md
git commit -m "The Save page is the default on macOS, behind serverPages (#421)"
```

Open the pull request to `master`.

---

## PR 2: One window and one bridge (helper only)

### Task 2: `HelperPageBridge`, `IHelperPage` and `SavePage`

**Files:**
- Create: `clients/helper/Healdan.Helper.Core/Ui/HelperPageBridge.cs` (by `git mv` of `SavePageBridge.cs`, then edits), `clients/helper/Healdan.Helper.Core/Ui/IHelperPage.cs`, `clients/helper/Healdan.Helper.Core/Ui/SavePage.cs`
- Test: `clients/helper/Healdan.Helper.Core.Tests/Ui/HelperPageBridgeTests.cs` (by `git mv` of `SavePageBridgeTests.cs`), `clients/helper/Healdan.Helper.Core.Tests/Ui/SavePageTests.cs`, `clients/helper/Healdan.Helper.Core.Tests/Ui/HelperPageHandoverTests.cs` (by `git mv` of `SavePageHandoverTests.cs`)

**Interfaces:**
- Produces:

```csharp
public interface IHelperPage
{
    string Path { get; }   // "/helper/save"
    string Name { get; }   // "Save": log lines "<Name> page not used: …", "<Name> page ready in <n> ms"
    string Title { get; }
    double Width { get; } double Height { get; } double MinWidth { get; } double MinHeight { get; }
    string RequestMessage();                                       // the "request" JSON
    bool IsAnswerType(string type);                                // a type that ends the page's session ("save", "local", …), "cancel" excepted
    HelperPageBridge.Answer? ReadAnswer(string type, JsonObject message); // null: refused or unknown
}

public sealed class SavePage(SaveNewRequest request, HelperPaths paths) : IHelperPage // Path "/helper/save", Name "Save",
    // Title "Save to Healdan" or, with a DocNumber, "Save as New Document"; 1000 × 660, minimum 820 × 460

public static class HelperPageBridge
{
    // Unchanged from SavePageBridge: MaxMessageLength, Fallback(), IsFallback, NativeWindowNext, PageTimeout,
    // HandoverTimeout, BrowserOpensPerWindow, OpensInBrowser, MayNavigateOnceReady, EndSessionScript, SessionEndTimeout,
    // Wanted, and the records Message, Ready, Answer(JsonObject Value).
    public static Uri HandoverAddress(Uri server, string code, IHelperPage page);       // ?to= the page's path, escaped
    public static Task<Handover?> HandOverAsync(HealdanApi api, IHelperPage page, HelperLog log, TimeSpan? timeout = null);
    public static bool MayNavigate(Uri address, Uri server, IHelperPage page);          // the handover's address or the page's own
    public static bool OnPage(Uri? address, Uri server, IHelperPage page);              // the page's path, or it with a trailing "/"
    public static bool Landed(bool success, Uri? address, Uri server, IHelperPage page);
    public static string RequestScript(IHelperPage page);
    public static Message? Read(string text, Uri? address, Uri server, IHelperPage page); // "ready" and "cancel" here, the rest page.ReadAnswer
    public static bool IsAnswer(string? text, IHelperPage page);                       // was IsSave: its type is page.IsAnswerType
    public static bool GivesWay(Message? read, string? text, IHelperPage page);
}
```

- [ ] **Step 1: Move the files with `git mv`, rename the classes, and add the failing tests**

In `HelperPageBridgeTests`, every call takes a `SavePage` built from the file's existing request and paths. Save's own cases (`AGoodSaveIsAnsweredWithTheHelpersOwnTemporaryPath` to `ABigFolderIdIsTaken`, `ABadSaveIsIgnored`, `TheRequestMessage…`, `ASaveIsKnownAsOne…`, `AnythingElseIsNotASave`) move to `SavePageTests` unchanged in what they assert. The cases that said any `/helper/` path is the page (`OnlyTheHelperPagesAreThePage`, `TheWebViewStaysOnTheServersHelperPages`, `AMessageFromAnotherPageIsIgnored`) now expect `/helper/open` and `/helper/x` to be refused for a `SavePage`. Add:

```csharp
[Fact]
public void AWindowTakesMessagesFromItsOwnPageOnly()
{
    var page = new SavePage(Request, Paths);
    Assert.IsType<HelperPageBridge.Ready>(HelperPageBridge.Read("""{"type":"ready","version":1}""", new Uri("https://healdan.test/helper/save"), Server, page));
    Assert.IsType<HelperPageBridge.Ready>(HelperPageBridge.Read("""{"type":"ready","version":1}""", new Uri("https://healdan.test/helper/save/"), Server, page));
    Assert.Null(HelperPageBridge.Read("""{"type":"ready","version":1}""", new Uri("https://healdan.test/helper/open"), Server, page));
}

[Theory]
[InlineData("https://healdan.test/api/v1/auth/handover/abc?to=%2Fhelper%2Fsave", true)]
[InlineData("https://healdan.test/helper/save", true)]
[InlineData("https://healdan.test/helper/open", false)]
[InlineData("https://healdan.test/helper/properties", false)]
public void TheWebViewLoadsOnlyItsOwnPage(string address, bool allowed) =>
    Assert.Equal(allowed, HelperPageBridge.MayNavigate(new Uri(address), Server, new SavePage(Request, Paths)));

[Fact]
public void TheHandoverAddressNamesThePage() =>
    Assert.Equal("https://healdan.test/api/v1/auth/handover/hd_handover_abc?to=%2Fhelper%2Fsave",
        HelperPageBridge.HandoverAddress(Server, "hd_handover_abc", new SavePage(Request, Paths)).ToString());
```

In `HelperPageHandoverTests`, `TheReason` still expects ` WARN Save page not used: ` (the log name is the page's), and each call passes a `SavePage`.

- [ ] **Step 2: Run them and see them fail**

Run: `dotnet test clients/helper/Healdan.Helper.sln --filter "FullyQualifiedName~HelperPageBridgeTests|FullyQualifiedName~SavePageTests|FullyQualifiedName~HelperPageHandoverTests"`
Expected: build errors for `HelperPageBridge`, `SavePage` and `IHelperPage`.

- [ ] **Step 3: Implement `IHelperPage`, `SavePage` and `HelperPageBridge` as above**

`SavePage.ReadAnswer` is today's `Parse` minus `ready` and `cancel` (`save` through today's `Save` checks, `local`), and `RequestMessage` today's. `HandOverAsync` logs `$"{page.Name} page not used: …"`. `SameOrigin`, `Under`, `Unescape` and `Text` stay private to the bridge.

- [ ] **Step 4: Run the helper's whole suite**

Run: `dotnet test clients/helper/Healdan.Helper.sln`
Expected: PASS (the app project fails to build until Task 3; run the Core tests alone if so: `dotnet test clients/helper/Healdan.Helper.Core.Tests`).

- [ ] **Step 5: Commit**

```bash
git add clients/helper/Healdan.Helper.Core clients/helper/Healdan.Helper.Core.Tests
git commit -m "The Save page's rules split into the pages' shared bridge and the Save page's own (#421)"
```

### Task 3: `HelperPageWindow` and `AppWindows`' page path by kind

**Files:**
- Create: `clients/helper/Healdan.Helper/Windows/HelperPageWindow.cs` (by `git mv` of `SavePageWindow.cs`), `clients/helper/Healdan.Helper/Windows/IPageWindow.cs`
- Modify: `clients/helper/Healdan.Helper/Windows/AppWindows.cs` (`SaveNewAsync` at lines 155–197, `Answering`)
- Test: `clients/helper/Healdan.Helper.Tests/Windows/AppWindowsTests.cs`
- Docs: `site/content/developer/desktop-clients.md` ("The Save Page" names `HelperPageWindow` and `HelperPageBridge`), `clients/helper/CLAUDE.md` (the same names)

**Interfaces:**
- Consumes: Task 2's `IHelperPage`, `HelperPageBridge`, `SavePage`.
- Produces:

```csharp
internal interface IPageWindow { JsonObject Answer { get; } void Abandon(); }
internal sealed class HelperPageWindow : Window, IPageWindow
{
    internal HelperPageWindow(IHelperPage page, HealdanApi api, Handover handover, HelperLog log, Action<Uri> openWebPage);
}
// AppWindows' seams, for its tests:
internal bool PagesHere { get; init; } = OperatingSystem.IsMacOS();
internal Func<IHelperPage, HealdanApi, Task<Handover?>>? HandOver { get; init; }        // default: HelperPageBridge.HandOverAsync(api, page, log)
internal Func<IHelperPage, HealdanApi, Handover, Window>? MakePageWindow { get; init; } // default: new HelperPageWindow(…); the Window is an IPageWindow
// The one path every page takes, UI thread:
internal Task<JsonObject> PageOrNativeAsync<T>(string kind, IHelperPage page, HealdanApi api,
    Func<T> native, Func<T, JsonObject> nativeAnswer, Action<JsonObject>? pageAnswered = null) where T : Window;
```

`PageOrNativeAsync` is today's `SaveNewAsync(SaveNewRequest, HealdanApi)` with `"save"` as `kind`, `SavePageBridge.Wanted(HelperSettings.Load(paths), macOS: true)` behind `PagesHere`, the handover through `HandOver`, the window through `MakePageWindow`, and `pageAnswered` called with the page window's answer when it is not a fallback. `SaveNewAsync` becomes `PageOrNativeAsync("save", new SavePage(request, paths), api, () => new SaveWindow(request, api, paths), w => w.Answer)`. `HelperPageWindow` takes its title, sizes, log name and paths from the page, and every `SavePageBridge` call becomes the `HelperPageBridge` one with the page.

- [ ] **Step 1: Write the failing tests**

In `AppWindowsTests`' style (`[MacFact]`, each body inside `Headless.Run(…)`, `Platform = WindowPlatform.None`, `PagesHere = true`, the settings file absent so the pages are on), with a `FakePageWindow : Window, IPageWindow` that closes with a given answer once opened, and a native `Window` that does the same:

```csharp
[MacFact] public void APagesAnswerIsTheRoutesAnswer()
// MakePageWindow → FakePageWindow(WindowAnswers.Local()); HandOver → a Handover; the result is Local, and the native factory is never called.
[MacFact] public void AFallbackOpensTheNativeWindowOfTheSameKind()
// the page answers HelperPageBridge.Fallback(); the native window answers Cancel(); the result is the native one's.
[MacFact] public void NoHandoverOpensTheNativeWindowAtOnce()
// HandOver → null; MakePageWindow is never called; the result is the native one's.
[MacFact] public void ARequestOfAKindWhosePageIsOnItsWayIsCancelled()
// HandOver awaits a TaskCompletionSource; a second "save" meanwhile answers Cancel at once; a "properties" meanwhile isn't held back.
[MacFact] public void WithTheSettingOffOrOffMacTheNativeWindowOpensWithNoHandover()
// "serverPages": false in settings.json, then PagesHere = false: HandOver is never called either time.
[MacFact] public void PageAnsweredHearsThePagesAnswerButNotAFallback()
```

- [ ] **Step 2: Run them and see them fail**

Run: `dotnet test clients/helper/Healdan.Helper.sln --filter "FullyQualifiedName~AppWindowsTests"`
Expected: build errors for `PageOrNativeAsync`, `IPageWindow` and the seams.

- [ ] **Step 3: Implement `HelperPageWindow`, `IPageWindow` and `PageOrNativeAsync` as above**

- [ ] **Step 4: Run the helper's whole suite**

Run: `dotnet test clients/helper/Healdan.Helper.sln`
Expected: PASS.

- [ ] **Step 5: Run the Save part of "Trying the Save Page" by hand on a Mac**

A Debug helper against a local stack (Desktop Clients' checklist): Save from LibreOffice and Word, Esc, the red button, Save to Local Computer…, a refused name, and the fallback with the server stopped. Expected: as the trial found (the Save page's design §12.1). Record any difference in the pull request. If no Mac is to hand, say so in the pull request, and the owner runs it before a preview carries PR 2.

- [ ] **Step 6: Commit and open PR 2**

```bash
git add clients/helper site/content/developer/desktop-clients.md
git commit -m "One window holds any of the helper's pages; Save goes through it unchanged (#421)"
```

---

## PR 3: The moves into `@healdan/shell`

All commands in `healdan-web/web`. After each task: `npm run typecheck && npm run lint && npm test` passes, and the User app's tests pass unchanged.

### Task 4: The document queries and the doc # parser

**Files:**
- Modify: `packages/shell/src/queries.ts`, `packages/shell/src/search.ts`, `packages/shell/src/index.ts`, `apps/user/src/queries.ts` (re-exports), `apps/user/src/search/SearchBox.tsx:16-25`
- Test: `packages/shell/src/search.test.ts`, `packages/shell/src/queries.places.test.tsx` (or a new `queries.documents.test.tsx`)

**Interfaces:**
- Produces, from `@healdan/shell`: `useRecentDocuments(kind?: 'email')`, `useCheckouts({ live }?)`, `useVersions(docNumber: number, wanted?: string)`, `useLookup(ref: string)`, moved as they are with their keys into `shellKeys` (`recentDocuments`, `checkouts`, `versions(n)`, `lookup(ref)`), the User app's `keys` naming the same arrays; and `docReferenceOf(text: string): string | undefined`, today's `referenceOf` (`'#10388 v2.1'` → `'10388v2.1'`).

- [ ] **Step 1: Write the failing tests**

```ts
test.each([
  ['#10388', '10388'], ['#10388.2', '10388.2'], ['#10388v2', '10388v2'], ['#10388 V2.1', '10388v2.1'], ['# 10388.2.1', '10388.2.1'],
])('docReferenceOf(%s) is %s', (typed, ref) => expect(docReferenceOf(typed)).toBe(ref))
test.each(['10388', '#', '#abc', '#10388 v', 'matter 1.1'])('docReferenceOf(%s) is no reference', (typed) => expect(docReferenceOf(typed)).toBeUndefined())
```

And one test per moved query asking its route through `fakeApi` (`/v1/documents/recent`, `/v1/me/checkouts`, `/v1/documents/10377/versions`, `/v1/lookup?q=%2310377`).

- [ ] **Step 2: Run them and see them fail**

Run: `npx vitest run packages/shell/src/search.test.ts packages/shell/src/queries`
Expected: FAIL, `docReferenceOf` and the queries aren't exported.

- [ ] **Step 3: Move the four queries and the parser, the User app importing them back**

- [ ] **Step 4: Run the workspace's checks**

Run: `npm run typecheck && npm run lint && npm test`
Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add packages/shell apps/user
git commit -m "The document queries and the doc # parser move into the shell (#421)"
```

### Task 5: The Edit Properties form in the shell

**Files:**
- Create: `packages/shell/src/properties/PropertiesForm.tsx` (by `git mv` of `apps/user/src/details/PropertiesForm.tsx`)
- Modify: `packages/shell/src/properties/FieldsForm.tsx`, `packages/shell/src/index.ts`, `apps/user/src/details/DetailsPanel.tsx:24`
- Test: `packages/shell/src/properties/PropertiesForm.test.tsx`, `packages/shell/src/properties/FieldsForm.test.tsx`

**Interfaces:**
- Produces: `PropertiesForm({ document, fields, onClose, onSaved, inDialog, submitWhenChanged }: PropertiesFormProps)`, where `onSaved?: () => void | Promise<void>` runs after a `PATCH` that worked (the User app passes `() => invalidateDocumentLists(queryClient)`, which it did inside the form before), and `inDialog` and `submitWhenChanged` pass to `FieldsForm`. `FieldsFormProps.submitWhenChanged?: boolean`: Submit is off until a value differs from what the form opened with (spec §5); unset, the form behaves as today.

- [ ] **Step 1: Write the failing tests**

```ts
test('Save is off until a value changes, with submitWhenChanged')            // FieldsForm: button disabled, then enabled after typing in Author
test('sends only what changed, then calls onSaved')                           // PATCH /v1/documents/10377/properties with { values: { author: … } }; onSaved called once
test('a 422 marks each refused field and calls no onSaved')
test('Save is off while its PATCH is on its way')                             // a fakeApi PATCH held open; a second click sends nothing (Review Focus 5)
```

- [ ] **Step 2: Run them and see them fail**

Run: `npx vitest run packages/shell/src/properties`
Expected: FAIL, `PropertiesForm` isn't in the shell, and `submitWhenChanged` doesn't exist.

- [ ] **Step 3: Move `PropertiesForm`, add `onSaved` and `submitWhenChanged`; the User app imports it back and passes its `onSaved`**

- [ ] **Step 4: Run the workspace's checks**

Run: `npm run typecheck && npm run lint && npm test`
Expected: PASS, `EditProperties.test.tsx` unchanged.

- [ ] **Step 5: Commit**

```bash
git add packages/shell apps/user
git commit -m "The Edit Properties form moves into the shell (#421)"
```

### Task 6: The details' parts Open needs

**Files:**
- Create: `packages/shell/src/details/Thumbnail.tsx` (from `apps/user/src/details/DetailsPanel.tsx:220-250`), `packages/shell/src/details/DocumentProperties.tsx` (by `git mv` of `apps/user/src/details/Properties.tsx`), `packages/shell/src/details/Versions.tsx` and `versionGroups.ts` (by `git mv`), with their CSS
- Modify: `packages/shell/src/index.ts`, `apps/user/src/details/DetailsPanel.tsx`
- Test: `packages/shell/src/details/Versions.test.tsx` (moved `apps/user/src/details/Versions.test.tsx`, `versionGroups.test.ts`), `packages/shell/src/details/DocumentProperties.test.tsx` (moved `Properties.test.tsx`)

**Interfaces:**
- Produces, from `@healdan/shell`: `Thumbnail({ document })`, `THUMBNAIL_RETRY_MS`; `DocumentProperties({ document, fields, context, locationLink })`, where `locationLink?: (folder: S['FolderView'] | …) => ReactNode` draws Location's link (the User app passes its router `Link`; without it Location is text); `Versions(props: VersionsProps)` with one new prop, `onPick?: (row: S['VersionView']) => void`: with it, a row is chosen by a click or Enter and marked as `selected`, and no menu is drawn when `onPreview`, `onDownload` and `onRestore` are absent; `groupVersions`, `isSave`, `isComplete`.

- [ ] **Step 1: Move the files and tests, and add the failing test**

```ts
test('with onPick a row is chosen by a click or Enter, and there is no menu')
```

- [ ] **Step 2: Run it and see it fail**

Run: `npx vitest run packages/shell/src/details`
Expected: FAIL on `onPick`.

- [ ] **Step 3: Add `onPick` and `locationLink`; the User app passes its `Link` and imports the parts back**

- [ ] **Step 4: Run the workspace's checks**

Run: `npm run typecheck && npm run lint && npm test`
Expected: PASS, `DetailsPanel.test.tsx` unchanged.

- [ ] **Step 5: Commit**

```bash
git add packages/shell apps/user
git commit -m "The details' thumbnail, properties and versions move into the shell (#421)"
```

### Task 7: `PlacesNav`'s pick mode with documents

**Files:**
- Modify: `packages/shell/src/places/PlacesNav.tsx`, `packages/shell/src/places/PlacesNav.module.css`, `apps/user/src/frame/LeftPane.tsx` (its `link` maps the new kind)
- Test: `packages/shell/src/places/PlacesNav.test.tsx`

**Interfaces:**
- Produces: `NavPlace` gains `{ kind: 'checkedOut' }`. `PlacesNavProps.documents?: boolean`, read in pick mode only: with it the pane draws **Checked Out to Me** with its count (`useCheckouts`, the badge's `count` tone) above the sections, Recent's **Documents** first in Recent (Emails stays out), and documents among **My Favorites**. The User app's own Checked Out to Me stays in its `browse.before`; its `link` maps `checkedOut` to `/checked-out`.

- [ ] **Step 1: Write the failing tests**

```ts
test('pick mode with documents shows Checked Out to Me with its count, Recent Documents and favourite documents')
test('pick mode without documents is as before')       // no Checked Out to Me, Recent is Folders and Clients
test('choosing Checked Out to Me opens { kind: "checkedOut" }')
```

- [ ] **Step 2: Run them and see them fail**

Run: `npx vitest run packages/shell/src/places/PlacesNav.test.tsx`
Expected: FAIL on `documents`.

- [ ] **Step 3: Implement `documents`**

- [ ] **Step 4: Run the workspace's checks**

Run: `npm run typecheck && npm run lint && npm test`
Expected: PASS.

- [ ] **Step 5: Docs, commit, and open PR 3**

The Web App page and `healdan-web/CLAUDE.md`'s `packages/shell` paragraph list what moved (Tasks 4–7).

```bash
git add packages/shell apps/user ../../site/content/developer/the-web-app.md ../CLAUDE.md
git commit -m "PlacesNav's pick mode can show documents; the docs list what moved into the shell (#421)"
```

---

## PR 4: The pages

All commands in `healdan-web/web`. Tasks 8–11's verification is `npm run typecheck && npm run lint && npx vitest run apps/helper`.

### Task 8: One bridge for every page

**Files:**
- Modify: `apps/helper/src/bridge.ts`, `apps/helper/src/main.tsx:18`, `apps/helper/src/App.tsx`
- Test: `apps/helper/src/bridge.test.ts`, `apps/helper/src/main.test.tsx`, `apps/helper/src/App.test.tsx`

**Interfaces:**
- Produces:

```ts
export type PageName = 'save' | 'open' | 'properties'
export function pageOf(path: string): PageName | null              // '/helper/open' and '/helper/open/' → 'open'
export interface OpenRequest { fromApp: boolean; editable: string[] }  // extensions with their dot, lower case
export interface PropertiesRequest { docNumber: number }
export type PageMessage =
  | { type: 'ready'; version: 1 }
  | { type: 'save'; folderId: number; name: string; format: string; properties: Record<string, PropertyValue> }
  | { type: 'open'; docNumber: number; version: string | null; readOnly: boolean }
  | { type: 'saved' } | { type: 'local' } | { type: 'cancel' }
export interface Bridge<R> { request: Promise<R>; send(message: PageMessage): void }
export interface RequestReader<R> {
  read(value: Record<string, unknown>): R | null   // the helper's "request", its fields checked; null for anything else
  fromAddress(query: URLSearchParams): R           // the plain-browser test path
}
export function connectBridge<R>(reader: RequestReader<R>, win?: Window): Bridge<R>
export const saveRequest: RequestReader<SaveRequest>             // today's asRequest and requestFromAddress
export const openRequest: RequestReader<OpenRequest>             // ?fromApp=1&editable=.docx%2C.xlsx
export const propertiesRequest: RequestReader<PropertiesRequest> // ?docNumber=10377
```

`isSavePage` gives way to `pageOf`; `main.tsx` connects the bridge on any page's address; `App.tsx` draws `SavePage`, `OpenPage` or `PropertiesPage` (Tasks 10 and 11) by `pageOf`, else the not-found page. `save/session.ts` moves to `src/session.ts`, as every page ends its session with it.

- [ ] **Step 1: Write the failing tests**

```ts
test('pageOf knows the three pages, with or without a trailing slash, and nothing else')
test('an open request needs a boolean fromApp and an array of strings for editable')
test('a properties request needs a whole docNumber above 0')
test('in a plain browser the open request comes from ?fromApp=1&editable=.docx%2C.xlsx')
test('main connects the bridge before the first draw on /helper/open and /helper/properties')
```

- [ ] **Step 2: Run them and see them fail**

Run: `npx vitest run apps/helper/src/bridge.test.ts apps/helper/src/main.test.tsx apps/helper/src/App.test.tsx`
Expected: FAIL.

- [ ] **Step 3: Implement as above; the Save page's tests pass unchanged with `saveRequest`**

- [ ] **Step 4: Run the checks** — Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add apps/helper
git commit -m "The helper's pages share one bridge (#421)"
```

### Task 9: Browsing shared by Save and Open, and Save's two native habits

**Files:**
- Create: `apps/helper/src/browse/` (by `git mv` of `save/useBrowse.ts`, `save/Rows.tsx`, `save/Contents.tsx`, `save/Toolbar.tsx` and their CSS and tests)
- Modify: `apps/helper/src/save/SavePage.tsx`
- Test: `apps/helper/src/browse/useBrowse.test.ts`, `apps/helper/src/save/SavePage.test.tsx`

**Interfaces:**
- Produces: `useBrowse(start: Shown)` with `selected: Selected | null`, where `type Selected = { kind: 'folder'; folder: S['FolderView'] } | { kind: 'document'; document: S['DocumentView'] }`; `Shown` adds `{ kind: 'jump'; ref: string }` (Task 7's `checkedOut` comes with `NavPlace`). `Toolbar({ browse, startScope })` and `Contents({ browse, documents, columns, newFolder })`, where `newFolder` draws New Folder (Save `true`, Open `false`), `documents: 'greyed' | 'selectable'` and `columns` is `['title', 'docNumber', 'version', 'edited']` (Save) or `['title', 'docNumber', 'version', 'matter', 'edited']` (Open); a held document's row carries the holder line (Global Constraints). Toolbar: choosing Recent ▸ Clients sets the scope to `clients`; with `jump` allowed (Open only) Enter on a `docReferenceOf` text opens `{ kind: 'jump', ref }`.

- [ ] **Step 1: Write the failing tests**

```ts
test('on the Save page, choosing Recent ▸ Clients switches the search to Clients')
test('on the Save page, Enter in Name presses Save when it is on, and does nothing when it is off')
test('Enter on a folder row goes into it')
```

- [ ] **Step 2: Run them and see them fail**

Run: `npx vitest run apps/helper/src/save apps/helper/src/browse`
Expected: FAIL on the three.

- [ ] **Step 3: Move the parts, add `documents`, `columns`, `startScope`, the Clients switch and Enter; Save keeps `greyed`, its four columns and `matters`**

- [ ] **Step 4: Run the checks** — Expected: PASS, the Save page's other tests unchanged.

- [ ] **Step 5: Commit**

```bash
git add apps/helper
git commit -m "Save and Open share the browsing parts; Recent Clients and Enter work on the Save page (#421)"
```

### Task 10: The Open page

**Files:**
- Create: `apps/helper/src/open/OpenPage.tsx`, `apps/helper/src/open/Details.tsx`, `apps/helper/src/open/readOnly.ts`, `apps/helper/src/open/open.module.css`
- Modify: `apps/helper/src/strings/en-US.ts`, `apps/helper/src/test/fakeApi.ts` (documents, versions with a properties-only row, a held document, a lookup)
- Test: `apps/helper/src/open/OpenPage.test.tsx`, `apps/helper/src/open/readOnly.test.ts`

**Interfaces:**
- Consumes: Task 4's queries and `docReferenceOf`, Task 6's `Thumbnail`, `DocumentProperties`, `Versions` with `onPick`, Task 7's `PlacesNav` `documents`, Task 8's `Bridge<OpenRequest>`, Task 9's browsing.
- Produces: `OpenPage({ bridge }: { bridge?: Bridge<OpenRequest> })`, and in `readOnly.ts`:

```ts
export function opensReadOnly(name: string, editable: readonly string[]): boolean   // extension, lower case, not in editable
export type ReadOnlyWhy = 'older' | 'mayNotEdit' | 'defaultApp' | null
export function readOnlyWhy(document: S['DocumentView'], pickedFileVersion: string | null, editable: readonly string[]): ReadOnlyWhy
export function versionToSend(document: S['DocumentView'], row: S['VersionView'] | null): string | null // the row's fileVersion, null when it's the document's
```

The layout, behaviour and words are spec §4.1–§4.2: starts on Recent ▸ Documents with the search on Documents; the details' tab stays as chosen; Open is on for a selected document with `canOpen`; Open from Local Computer… only with `fromApp`; Open Read-Only ticked and greyed for any `readOnlyWhy`, else the person's, kept across documents; Esc is Cancel unless taken inside. The page ends its session after answering (`sessionEnder`).

- [ ] **Step 1: Write the failing tests**

```ts
// readOnly.test.ts
test('a row holding the current file opens it for editing')   // version 1.3 with fileVersion 1.2 on a document at fileVersion 1.2: versionToSend → null, readOnlyWhy → null (Review Focus 2)
test('an older file version is read-only and is sent')        // fileVersion 1.1 → '1.1', 'older'
test('a PDF opens read-only unless .pdf is editable')
// OpenPage.test.tsx
test('opens on Recent Documents with the search on Documents')
test('Open sends { type: "open", docNumber, version: null, readOnly: false } for the selected document')
test('Open before the details load sends the row\'s doc # and no version')                // Review Focus 4
test('#10377 v2 and Enter shows that document selected, with its version picked')
test('a # the server doesn\'t know says so in the middle')
test('with nothing selected the details say "Choose a document to see its properties and versions."; with a folder, "Double-click to open it."')
test('the Versions tab stays chosen while another document is chosen')
test('the details\' star adds the document to My Favorites')
test('Open has no New Folder')
test('Open Read-Only is ticked and greyed for a document the person may not edit, and says why')
test('Open is off for a document that can\'t be opened, which says so')
test('Open from Local Computer… shows only with fromApp, and sends local')
test('Esc sends cancel')
test('the held document\'s line says "Checked out to <name>" for someone else\'s')
```

- [ ] **Step 2: Run them and see them fail**

Run: `npx vitest run apps/helper/src/open`
Expected: FAIL, nothing exists.

- [ ] **Step 3: Implement the page, its details and `readOnly.ts`**

- [ ] **Step 4: Run the checks** — Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add apps/helper
git commit -m "The Open page (#421)"
```

### Task 11: The Properties page

**Files:**
- Create: `apps/helper/src/properties/PropertiesPage.tsx`, `apps/helper/src/properties/properties.module.css`
- Modify: `apps/helper/src/strings/en-US.ts`
- Test: `apps/helper/src/properties/PropertiesPage.test.tsx`

**Interfaces:**
- Consumes: Task 5's `PropertiesForm` (`inDialog`, `submitWhenChanged`, `onSaved`), shell's `useDocument` and `useProperties`, Task 8's `Bridge<PropertiesRequest>`.
- Produces: `PropertiesPage({ bridge }: { bridge?: Bridge<PropertiesRequest> })`. Layout and words are spec §5. `onSaved` sends `{ type: 'saved' }` and ends the session; Cancel, Close and Esc send `cancel`.

- [ ] **Step 1: Write the failing tests**

```ts
test('shows the kind icon, the name and #10377 · v1.0 · 48 KB, and focuses the first editable field')
test('Save is off until a value changes; Save sends the PATCH, then saved')
test('Enter in a single-line field presses Save when it is on')
test('a refused value is marked, the foot says "Healdan didn\'t take some of the values: see the fields marked.", and nothing is sent')
test('a document nobody may change shows the note and only Close, which sends cancel')
test('a document that can\'t be read says so in the page\'s own words, never the server\'s text, with Close')
```

- [ ] **Step 2: Run them and see them fail**

Run: `npx vitest run apps/helper/src/properties`
Expected: FAIL.

- [ ] **Step 3: Implement the page**

- [ ] **Step 4: Run the checks** — Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add apps/helper
git commit -m "The Properties page (#421)"
```

### Task 12: The browser specs, the app's docs, and PR 4

**Files:**
- Create: `e2e/helper-open.spec.ts`, `e2e/helper-properties.spec.ts`
- Modify: `e2e/CLAUDE.md`, `apps/helper/CLAUDE.md`, `healdan-web/src/test/java/com/logicaldoc/healdan/app/HelperPagesServletTest.java`, `site/content/developer/the-web-app.md`

**Interfaces:**
- Consumes: `e2e/helpers.ts`' `handOver(page, api, token, to)`; the smoke stack's matter 1.1 and `webuser`.

- [ ] **Step 1: Write the specs on `helper-save.spec.ts`'s pattern**

`helper-open.spec.ts`: hand over to `/helper/open?fromApp=1&editable=.docx%2C.odt`; a document in the smoke matter opens (`window.healdanHelper.sent` ends with one `open` for its doc #, `version: null`, `readOnly: false`); `#<n>` and Enter selects it; the accessibility check in both themes. `helper-properties.spec.ts`: hand over to `/helper/properties?docNumber=<n>`; change Author, Save; `sent` is `[ready, saved]`, and `GET /api/v1/documents/<n>/properties` with the token shows the new Author; then put it back; the accessibility check. Each revokes its token in `afterAll`.

`HelperPagesServletTest`: a case that `/helper/open` is served to a handed-over session as `/helper/save` is. The handover's answer gains `pages` (spec §8): `HandoverResource` lists the three paths, `openapi.yaml`'s `Handover` and the API page's handover section name it, and `HandoverResourceTest` checks it.

- [ ] **Step 2: Run them on a smoke stack built from the branch**

Run: `docker/tests/test-web.sh` against it (`docker/tests/CLAUDE.md`), with `SMOKE_SKIP_A11Y` unset; and `mvn -pl healdan-web test -Dtest=HelperPagesServletTest -Dhealdan.web.skip=true` (with `docker/tests/test-db.sh start` and `healdan-core` installed with its test-jar).
Expected: the new specs pass in Chromium and WebKit; `helper-save.spec.ts` still passes. The image workflow's smoke step runs them again on the pull request.

- [ ] **Step 3: Docs**

`apps/helper/CLAUDE.md`: three pages, `pageOf`, the bridge's three requests and answers and their test-path queries, the browsing shared by Save and Open, and "What it doesn't do yet" emptied of the doc # jump, Recent Clients and Enter. `e2e/CLAUDE.md`: the two specs. The Web App page: the helper app's three pages.

- [ ] **Step 4: Commit and open PR 4**

```bash
git add e2e apps/helper ../src/test ../../site/content/developer/the-web-app.md
git commit -m "The helper's Open and Properties pages' browser specs and docs (#421)"
```

---

## PR 5: The helper's Open and Properties through the shared window

### Task 13: `OpenPage` and `PropertiesPage` in Core, and what opens for editing

**Files:**
- Create: `clients/helper/Healdan.Helper.Core/Ui/OpenPage.cs`, `clients/helper/Healdan.Helper.Core/Ui/PropertiesPage.cs`
- Modify: `clients/helper/Healdan.Helper.Core/Settings/AppChooser.cs`
- Test: `clients/helper/Healdan.Helper.Core.Tests/Ui/OpenPageTests.cs`, `clients/helper/Healdan.Helper.Core.Tests/Ui/PropertiesPageTests.cs`, `clients/helper/Healdan.Helper.Core.Tests/Settings/AppChooserTests.cs`

**Interfaces:**
- Consumes: Task 2's `IHelperPage`, `HelperPageBridge.Answer`.
- Produces:

```csharp
public sealed record OpenChoice(long DocNumber, bool ReadOnly, string? Version);
public sealed class OpenPage(bool fromApp, IReadOnlyList<string> editable) : IHelperPage
{   // Path "/helper/open", Name "Open", Title "Open from Healdan", 1000 × 600, minimum 820 × 440
    public OpenChoice? Chosen { get; }   // set by an "open" that ReadAnswer takes
}
public sealed class PropertiesPage(long docNumber) : IHelperPage // Path "/helper/properties", Name "Properties", Title "Properties", 440 × 600, minimum 380 × 360
// AppChooser:
public IReadOnlyList<string> Editable(); // FileKinds.All's extensions and ".pdf", lower case, each whose OpensReadOnly("a" + ext) is false
```

`OpenPage.ReadAnswer`: `open` with `docNumber` a whole number above 0 (`JsonNumbers.Whole`), `version` null or a string matching `^\d+(\.\d+){1,2}$`, `readOnly` a JSON boolean → `Answer(WindowAnswers.Opened())`, `Chosen = new(docNumber, readOnly || version is not null, version)`; `local` only with `fromApp`. `PropertiesPage.ReadAnswer`: `saved` → `Answer(WindowAnswers.Saved())`. Both page types' answer types (`open`, `local` / `saved`) give way when refused.

- [ ] **Step 1: Write the failing tests**

```csharp
// OpenPageTests
[Fact] public void TheRequestCarriesFromAppAndEditable()           // {"type":"request","fromApp":true,"editable":[".docx",".pdf"]}
[Fact] public void AGoodOpenIsOpenedAndChosen()                    // docNumber 10377, version null, readOnly false → Opened(), Chosen (10377, false, null)
[Fact] public void AVersionMeansReadOnlyWhateverThePageSays()      // version "1.1", readOnly false → Chosen.ReadOnly true
[Theory] /* docNumber 0, -1, "10377", 1.5; version "x", "1"; readOnly "false", missing */ public void ABadOpenIsRefusedAndGivesWay(string text)
[Fact] public void LocalIsRefusedWithoutAnApp()                    // new OpenPage(false, …): local → null, GivesWay true (Review Focus 3)
[Fact] public void LocalIsTakenFromAnApp()
// PropertiesPageTests
[Fact] public void TheRequestCarriesTheDocNumber()                 // {"type":"request","docNumber":10377}
[Fact] public void SavedIsSaved()
[Fact] public void SaveFromAnotherPageIsIgnored()                  // "save" → null, and GivesWay false
// AppChooserTests
[Fact] public void EditableIsWhatOpensReadOnlyDenies()             // for each FileKinds.All extension and .pdf: Editable().Contains(ext) == !OpensReadOnly("a" + ext), with and without CoffeePDF
```

- [ ] **Step 2: Run them and see them fail**

Run: `dotnet test clients/helper/Healdan.Helper.sln --filter "FullyQualifiedName~OpenPageTests|FullyQualifiedName~PropertiesPageTests|FullyQualifiedName~AppChooserTests"`
Expected: build errors for `OpenPage`, `PropertiesPage` and `Editable`.

- [ ] **Step 3: Implement as above**

- [ ] **Step 4: Run the helper's whole suite** — `dotnet test clients/helper/Healdan.Helper.sln`, Expected: PASS.

- [ ] **Step 5: Commit**

```bash
git add clients/helper/Healdan.Helper.Core clients/helper/Healdan.Helper.Core.Tests
git commit -m "The Open and Properties pages' rules in the helper's core (#421)"
```

### Task 14: Open and Properties through the shared window, their docs, and PR 5

**Files:**
- Modify: `clients/helper/Healdan.Helper/Windows/AppWindows.cs` (`OpenAsync` at lines 241–267, `PropertiesAsync` at lines 224–239)
- Test: `clients/helper/Healdan.Helper.Tests/Windows/AppWindowsTests.cs`
- Docs: `site/content/user/office/opening-documents/index.md` and `open-from-healdan.png`, `site/content/user/office/editing-and-versions/index.md` and `properties.png`, `site/content/developer/desktop-clients.md` ("The Save Page" becomes "The Helper's Pages"; "Trying the Save Page" becomes "Trying the Helper's Pages" with spec §10's checklist), `clients/helper/CLAUDE.md`, `docs/superpowers/specs/2026-12-13-helper-pages-design.md` (Status: built, with the pull requests)

**Interfaces:**
- Consumes: Task 3's `PageOrNativeAsync`, Task 13's `OpenPage`, `PropertiesPage`, `AppChooser.Editable`.

`OpenAsync(fromApp)` calls `PageOrNativeAsync("open", new OpenPage(fromApp, OfficeAppSet.Chooser(paths).Editable()), api, () => new OpenWindow(…as today…), window => { StartOpen(window.Chosen); return window.Answer; }, pageAnswered: _ => StartOpen(page.Chosen))`, where `StartOpen(OpenChoice?)` is today's block after the native window (the log line, `cycle.OpenAsync`, `LinkHandler.SayIfReadOnly`), and the native `Chosen` tuple maps to `OpenChoice`. `PropertiesAsync` calls `PageOrNativeAsync("properties", new PropertiesPage(docNumber), api, () => new PropertiesWindow(api, docNumber, title), w => w.Answer)`. `PageOrNativeAsync` opens the native window at once when the handover's `pages` doesn't name the page's path (a handover without `pages` names `/helper/save` alone), logging `<Name> page not used: the server has no <name> page`, with an `AppWindowsTests` case for each (spec §6.5). The `DEBUG` `DevAnswers` paths stay first.

- [ ] **Step 1: Write the failing tests**

```csharp
[MacFact] public void AnOpenPagesChoiceIsOpenedAfterItsWindowCloses()   // pageAnswered hears Opened; the choice reaches a fake cycle seam once
[MacFact] public void ARefusedOpenGivesWayToTheNativeOpenWindow()
[MacFact] public void APropertiesPagesSavedIsTheRoutesAnswer()
```

If `cycle.OpenAsync` can't be reached without a session, add `internal Func<OpenChoice, Task>? StartOpenSeam { get; init; }` for the test, defaulting to the cycle.

- [ ] **Step 2: Run them and see them fail**

Run: `dotnet test clients/helper/Healdan.Helper.sln --filter "FullyQualifiedName~AppWindowsTests"`
Expected: FAIL.

- [ ] **Step 3: Implement `OpenAsync` and `PropertiesAsync` as above**

- [ ] **Step 4: Run the helper's whole suite** — Expected: PASS.

- [ ] **Step 5: The docs**

- Opening Documents' "From LibreOffice: Open from Healdan" and Editing and Versions' "Properties": the text describes the pages (spec §4, §5); retake `open-from-healdan.png` and `properties.png` as Writing Docs says (Task 1), on the same documents the current pictures show (#54, #32), and rewrite their alt text.
- Desktop Clients: "The Helper's Pages" (the three pages, `HelperPageWindow`, `HelperPageBridge` and each page's rules, the messages table of spec §6.3, `serverPages`), and "Trying the Helper's Pages" (spec §10, whole).
- `clients/helper/CLAUDE.md`: the pages' paragraph names the three pages, `OpenPage.Chosen`, `AppChooser.Editable`, and that a page window takes messages from its own path only.
- The design's Status line: built in PRs 1–5, with their numbers.

- [ ] **Step 6: Build the docs** — `hugo --source site --panicOnWarning && python3 .github/scripts/check-site-sources.py && python3 .github/scripts/check-site-links.py`, Expected: no errors.

- [ ] **Step 7: Commit and open PR 5**

```bash
git add clients/helper site docs/superpowers/specs/2026-12-13-helper-pages-design.md
git commit -m "Open from Healdan and Properties open as the server's pages (#421)"
```

---

## Task 15: The owner's trial

Not code: the owner runs Desktop Clients' "Trying the Helper's Pages" (spec §10) on a Mac, with a helper built from `master` after PR 5, against a stack built from it, then the two server cases against an older server.

- [ ] **Step 1:** Hand the owner the checklist's link and the build's commit.
- [ ] **Step 2:** Record the result in the design (a §14 "The trial's result", as the Save page's design §12.1 did), each failure as an issue or a fix in its own pull request.
- [ ] **Step 3:** Comment on Healdan-Project/healdan#421 with the result, and close it only when the owner says so.
