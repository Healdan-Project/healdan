// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

using System.Text.Json.Nodes;
using Avalonia.Controls;
using Avalonia.Threading;
using Healdan.Helper.Core;
using Healdan.Helper.Core.Addin;
using Healdan.Helper.Core.Api;
using Healdan.Helper.Core.Cycle;
using Healdan.Helper.Core.Forms;
using Healdan.Helper.Core.Links;
using Healdan.Helper.Core.Logging;
using Healdan.Helper.Core.Platform;
using Healdan.Helper.Core.Session;
using Healdan.Helper.Core.Settings;
using Healdan.Helper.Core.Ui;
using Healdan.Helper.Platform;

namespace Healdan.Helper.Windows;

/// <summary>
/// The helper's windows (spec §5.8). Each comes to the front over the app (<see cref="MacPlatform.Activate"/>), and
/// once the last one closes the focus goes back to the app (<see cref="MacPlatform.GiveBackFocus"/>). While any is open
/// the helper is in the Dock and ⌘Tab (<see cref="MacPlatform.ShowInDock"/>), and each that waits has a line in the
/// menu (<see cref="WaitingWindows"/>), so one that went behind another app's can be found again (#143).
/// <para>A window that asks what the user started (Sign In, Sign Out on This Computer Only?, Save, Open, Properties,
/// Checked Out on Another Computer) waits for an answer: links are dropped meanwhile (spec §5.3), and a dropped link
/// brings it to the front. One the user didn't ask for, After a Crash, and Settings, which asks nothing, hold no links
/// back, and nor do About, its Open-Source Notices, Set Up Microsoft Office and the pairing code (<see cref="OpenWindows"/>).</para>
/// <para>One of each window at a time: a second request for one that's open brings it to the front and is answered
/// Cancel. The windows read Healdan through the session's API client, whose refused token asks for the sign-in again,
/// and open documents through its cycle once they've closed, so the app never waits on a window for a download.
/// Before the helper is signed in and started, Save and Open answer with the app's own box and Sign In opens.</para>
/// </summary>
internal sealed class AppWindows(Notifier notifier, HelperLog log, HelperPaths paths) : IWindows
{
    private readonly OpenWindows _open = new();
    private readonly Dictionary<string, Window> _single = [];

    /// <summary>
    /// The kinds whose window is on its way (a page's handover, or the switch from a page that gave way to its native
    /// window): a request for one meanwhile is cancelled.
    /// </summary>
    private readonly HashSet<string> _starting = new(StringComparer.Ordinal);
    private readonly Dictionary<string, CrashWindow> _crashShown = new(StringComparer.Ordinal);
    private Task<bool>? _signIn;
    private Task<bool>? _setUpOffice;
    private PairingWindow? _pairing;

    /// <summary>What showing a window asks of the system: macOS's Dock and focus, or, for the tests, nothing.</summary>
    internal WindowPlatform Platform { get; init; } = WindowPlatform.Mac;

    /// <summary>Whether the helper's pages may open here: on macOS only (helper pages spec §6.4). Elsewhere the setting isn't read.</summary>
    internal bool PagesHere { get; init; } = OperatingSystem.IsMacOS();

    /// <summary>
    /// Asks the server for a page's handover, or null for the native window: <see cref="HelperPageBridge.HandOverAsync"/>
    /// unless a test sets it.
    /// </summary>
    internal Func<IHelperPage, HealdanApi, Task<Handover?>>? HandOver { get; init; }

    /// <summary>
    /// Makes a page's window: <see cref="HelperPageWindow"/> unless a test sets it, as a web view needs WebKit and a display.
    /// </summary>
    internal Func<IHelperPage, HealdanApi, Handover, IPageWindow>? MakePageWindow { get; init; }

    /// <summary>Makes the native Open window, which is an <see cref="IOpenWindow"/>, unless a test sets it.</summary>
    internal Func<bool, HealdanApi, Window>? MakeOpenWindow { get; init; }

    /// <summary>What a test hears of an Open choice instead of the cycle opening it.</summary>
    internal Func<OpenChoice, Task>? StartOpenSeam { get; init; }

    /// <summary>The running helper, set once it's made (it needs these windows to be made first).</summary>
    public HelperSession? Session { get; set; }

    /// <summary>The LibreOffice extension's check, for Settings; set with <see cref="Session"/>.</summary>
    public ExtensionCheck? Extension { get; set; }

    /// <summary>What Set Up Microsoft Office does (M3.5 spec §5.13), for its window and the menu; set with <see cref="Session"/>.</summary>
    public OfficeSetUp? SetUp { get; set; }

    public bool Waiting => _open.Waiting;

    /// <summary>The windows waiting for an answer, for the menu's lines that bring them up (#143).</summary>
    public IReadOnlyList<WaitingWindow> WaitingWindows => _open.WaitingWindows;

    /// <summary>A window opened or closed, on the UI thread: the menu and its dot follow.</summary>
    public event Action? WindowsChanged
    {
        add => _open.Changed += value;
        remove => _open.Changed -= value;
    }

    /// <summary>The menu's Sign In… while the Sign In window is open (#143): UI thread; brings it up, or returns false.</summary>
    public bool BringSignIn() => Bring("sign-in");

    public void BringWaiting() => Dispatcher.UIThread.Post(_open.BringWaiting);

    // --- Sign In ---------------------------------------------------------------------------------------------------

    public Task<bool> SignInAsync(SignInPrompt prompt) => OnUi(() =>
    {
        if (_signIn is { IsCompleted: false } open)
            return open;
        var done = new TaskCompletionSource<bool>(TaskCreationOptions.RunContinuationsAsynchronously);
        var window = new SignInWindow(prompt);
        _single["sign-in"] = window;
        if (!Show(window, waits: true, () =>
            {
                _single.Remove("sign-in");
                done.TrySetResult(window.SignedIn);
            }))
        {
            _single.Remove("sign-in");
            return Task.FromResult(false);
        }
        log.Info("Sign In window shown");
        return _signIn = done.Task;
    });

    /// <summary>The session runs one Sign Out at a time, its window included, so there's only ever one of these.</summary>
    public Task<bool> SignOutHereAsync(string server, int unsent) => OnUi(() =>
    {
        var done = new TaskCompletionSource<bool>(TaskCreationOptions.RunContinuationsAsynchronously);
        var window = new SignOutHereWindow(Warnings.SignOutHere(server, unsent));
        return Show(window, waits: true, () => done.TrySetResult(window.SignOutHere)) ? done.Task : Task.FromResult(false);
    });

    // --- The channel's window routes -------------------------------------------------------------------------------

    public Task<JsonObject> OpenDialogAsync(JsonObject request) => OpenAsync(fromApp: true);

    /// <summary>The menu's Open from Healdan…: the same window, with no app's own box to go back to.</summary>
    public void OpenFromMenu() => _ = OpenAsync(fromApp: false);

    public Task<JsonObject> SaveNewAsync(JsonObject request)
    {
#if DEBUG
        if (DevAnswers.Load(log) is { } dev && Session is { SignedIn: true, Api: { } devApi })
            return dev.SaveNewAsync(request, devApi, paths);
#endif
        return OnUi(() => Ready("save-new") is { } api
            ? SaveNewAsync(SaveNewRequest.From(request), api)
            : Task.FromResult(WindowAnswers.NotReady("save-new")));
    }

    /// <summary>UI thread: the Save page's window, or the native Save window with the same request (<see cref="PageOrNativeAsync"/>).</summary>
    private Task<JsonObject> SaveNewAsync(SaveNewRequest request, HealdanApi api) =>
        PageOrNativeAsync("save", new SavePage(request, paths), api, () => new SaveWindow(request, api, paths), w => w.Answer);

    /// <summary>
    /// UI thread: the path every helper page takes (helper pages spec §6.5; first the Save page's, helper Save page spec
    /// §8.1). <paramref name="page"/>'s window opens when the hidden <c>serverPages</c> setting isn't off, on macOS
    /// (<see cref="PagesHere"/>), and the server hands over a session; otherwise, or when the page gives way, its window
    /// fails or never opens, the native window of the same kind (<paramref name="native"/>) with the same request. Off
    /// macOS the setting isn't even read. A window of <paramref name="kind"/> already open, or on its way, is brought up or
    /// cancelled as before, with no handover asked for.
    /// <para>From the handover's call to the page's window showing, and from a page window that gives way to the native
    /// one showing, the request is held in the open windows (<see cref="Hold"/>): links wait, as they do for a window, and
    /// the focus and the Dock stay with the helper across the switch. While the handover is asked for, and from the page's
    /// window giving way until the native window is counted, the kind is on its way (<see cref="_starting"/>), so another
    /// request of that kind meanwhile is cancelled, as it is once a window is up; another kind's isn't held back. The
    /// switch spans a post (the page window's answer reaches this method after its close), and a request posted before it
    /// would otherwise find neither window, start its own, and leave this one's native window cancelled.</para>
    /// </summary>
    /// <param name="nativeAnswer">The route's answer from the native window, once it has closed.</param>
    /// <param name="pageAnswered">Hears the page window's answer as the window closes, unless it's the fallback, as
    /// <paramref name="nativeAnswer"/> hears the native window's: for what the helper does after the window (Open's
    /// document).</param>
    internal async Task<JsonObject> PageOrNativeAsync<T>(string kind, IHelperPage page, HealdanApi api,
        Func<T> native, Func<T, JsonObject> nativeAnswer, Action<JsonObject>? pageAnswered = null) where T : Window
    {
        Func<bool>? waiting = null, switching = null;
        var switchOnItsWay = false; // this request put kind in _starting as its page gave way, and holds it there
        try
        {
            if (PagesHere && HelperPageBridge.Wanted(HelperSettings.Load(paths), macOS: true)
                && !_single.ContainsKey(kind) && !_starting.Contains(kind))
            {
                _starting.Add(kind);
                waiting = Hold();
                Handover? handover;
                try
                {
                    handover = await (HandOver ?? ((p, a) => HelperPageBridge.HandOverAsync(a, p, log)))(page, api);
                }
                finally
                {
                    _starting.Remove(kind);
                }
                if (handover is not null)
                {
                    var makePageWindow = MakePageWindow ?? ((p, a, h) => new HelperPageWindow(p, a, h, log, OpenWebPage));
                    IPageWindow? pageWindow = null;
                    var pageShown = false;
                    try
                    {
                        var answer = await Answering(kind, () =>
                            {
                                pageWindow = makePageWindow(page, api, handover);
                                return pageWindow.Window;
                            }, _ =>
                            {
                                var given = pageWindow!.Answer;
                                // Held as the page's window closes, before the last window's steps would give the focus away,
                                // and on its way until the native window is counted
                                if (HelperPageBridge.IsFallback(given))
                                {
                                    switching = Hold();
                                    switchOnItsWay = _starting.Add(kind);
                                }
                                else
                                    pageAnswered?.Invoke(given);
                                return given;
                            },
                            shown: () =>
                            {
                                pageShown = true;
                                Release(ref waiting);
                            });
                        if (!HelperPageBridge.NativeWindowNext(answer, pageShown))
                            return answer;
                        if (!pageShown)
                        {
                            log.Warn($"{page.Name} page not used: its window didn't open");
                            pageWindow?.Abandon();
                        }
                    }
                    catch (Exception e)
                    {
                        log.Warn($"{page.Name} page not used: its window failed ({e.GetType().Name}: {e.Message})");
                        pageWindow?.Abandon();
                    }
                }
            }
            var nativeAnswering = Answering(kind, native, nativeAnswer, shown: () =>
            {
                Release(ref waiting);
                Release(ref switching);
            }, onItsWay: switchOnItsWay);
            switchOnItsWay = false; // Answering took the kind off its way as it counted the native window, or failed to
            return await nativeAnswering;
        }
        finally
        {
            // The native window that didn't show, or a return before it: what's still held goes, as the last window would
            if (switchOnItsWay)
                _starting.Remove(kind);
            Release(ref waiting);
            Release(ref switching);
        }
    }

    /// <summary>
    /// UI thread: counts a window on its way among the open ones, waiting, with no line in the menu, so links wait and a
    /// window closing meanwhile isn't the last. <see cref="Release"/> lets it go.
    /// </summary>
    private Func<bool> Hold() => _open.Show(() => { }, waits: true);

    /// <summary>UI thread: lets a <see cref="Hold"/> go, once; when nothing else is open, the focus goes back as after the last window.</summary>
    private void Release(ref Func<bool>? held)
    {
        if (held is not { } release)
            return;
        held = null;
        if (release())
        {
            Platform.GiveBackFocus();
            Platform.ShowInDock(false);
        }
    }

    /// <summary>
    /// The Save window's email mode, for Outlook's <c>mail/file</c> (M5 spec §7.3), whose Save files through
    /// <paramref name="submit"/>. It is the Save window, one at a time with Word's and LibreOffice's. Before the helper is
    /// signed in and started it answers Cancel, so nothing is filed.
    /// </summary>
    public Task<JsonObject> SaveEmailAsync(JsonObject request, Func<JsonObject, Task<SubmitOutcome>> submit) => OnUi(() => Ready("mail/file") is { } api
        ? Answering("save", () => new SaveWindow(SaveEmailRequest.FromJson(request), api, submit), w => w.Answer)
        : Task.FromResult(WindowAnswers.Cancel()));

    public Task<JsonObject> PropertiesAsync(JsonObject request)
    {
        // The channel added the doc # once it found the path is a local copy's (ChannelHandler).
        var docNumber = request["docNumber"] is JsonValue n && long.TryParse(n.ToJsonString(), out var d) ? d : 0;
        var path = request["path"] is JsonValue p && p.TryGetValue<string>(out var text) ? text : "";
#if DEBUG
        if (DevAnswers.Load(log) is { } dev && Session is { SignedIn: true, Api: { } devApi })
            return dev.PropertiesAsync(docNumber, devApi);
#endif
        return OnUi(() =>
        {
            if (Ready("properties") is not { } api)
                return Task.FromResult(WindowAnswers.NotReady("properties"));
            var title = Session?.Cycle?.StateOf(path) is { Known: true } copy ? copy.Title : $"#{docNumber}";
            return PropertiesAsync(docNumber, title, api);
        });
    }

    /// <summary>UI thread: the Properties page's window, or the native Properties window (<see cref="PageOrNativeAsync"/>).</summary>
    internal Task<JsonObject> PropertiesAsync(long docNumber, string title, HealdanApi api) =>
        PageOrNativeAsync("properties", new PropertiesPage(docNumber), api, () => new PropertiesWindow(api, docNumber, title), w => w.Answer);

    private Task<JsonObject> OpenAsync(bool fromApp)
    {
#if DEBUG
        if (fromApp && DevAnswers.Load(log) is { } dev)
            return Task.FromResult(dev.OpenDialog());
#endif
        return OnUi(() => Ready("open-dialog") is { } api
            ? OpenAsync(fromApp, api)
            : Task.FromResult(WindowAnswers.NotReady("open-dialog")));
    }

    /// <summary>
    /// UI thread: the Open page's window, or the native Open window (<see cref="PageOrNativeAsync"/>). Whichever the
    /// person answers, what they chose is opened once the window has closed (<see cref="StartOpen"/>).
    /// </summary>
    internal Task<JsonObject> OpenAsync(bool fromApp, HealdanApi api)
    {
        // Read only if the page asks, so a native window, a cancelled request or Ubuntu never makes the chooser for it
        var page = new OpenPage(fromApp, () => OfficeAppSet.Chooser(paths).Editable());
        return PageOrNativeAsync("open", page, api,
            () => MakeOpenWindow?.Invoke(fromApp, api) ?? new OpenWindow(api, fromApp, name => OfficeAppSet.Chooser(paths).OpensReadOnly(name)),
            window =>
            {
                var open = (IOpenWindow)window;
                StartOpen(open.Chosen);
                return open.Answer;
            },
            pageAnswered: answer =>
            {
                // Only the page's own Open opens: a Cancel or Local never does, whatever Chosen holds
                if (answer["action"] is JsonValue action && action.TryGetValue<string>(out var a) && a == "opened")
                    StartOpen(page.Chosen);
            });
    }

    /// <summary>Opens what the Open window or page chose, through the cycle, which checks the document out or opens it read-only.</summary>
    private void StartOpen(OpenChoice? chosen)
    {
        if (chosen is null)
            return;
        if (StartOpenSeam is { } seam)
        {
            _ = seam(chosen);
            return;
        }
        if (Session?.Cycle is not { } cycle)
            return;
        log.Info($"Opening #{chosen.DocNumber}{(chosen.ReadOnly ? " read-only" : "")}{(chosen.Version is { } v ? $" at v{v}" : "")} from Open from Healdan");
        _ = Task.Run(async () =>
        {
            await cycle.OpenAsync(chosen.DocNumber, chosen.ReadOnly, chosen.Version);
            if (!chosen.ReadOnly)
                LinkHandler.SayIfReadOnly(cycle, chosen.DocNumber, notifier);
        });
    }

    // --- The cycle's warnings --------------------------------------------------------------------------------------

    /// <summary>The user's own open asks first, so it waits like the window they opened it from.</summary>
    public void HeldElsewhere(long docNumber, string deviceName, string? app, DateTimeOffset? lastSaved) => Dispatcher.UIThread.Post(() =>
    {
        var key = $"held-{docNumber}";
        if (Bring(key))
            return;
        var window = new HeldElsewhereWindow(Warnings.HeldElsewhere(docNumber, deviceName, app, lastSaved, DateTimeOffset.Now));
        _single[key] = window;
        var shown = Show(window, waits: true, () =>
        {
            _single.Remove(key);
            if (Session?.Cycle is not { } cycle)
                return;
            switch (window.Choice)
            {
                case HeldElsewhereChoice.OpenReadOnly:
                    log.Info($"#{docNumber}: Open Read-Only, while it's checked out on {deviceName}");
                    _ = Task.Run(() => cycle.OpenAsync(docNumber, true));
                    break;
                case HeldElsewhereChoice.EditHere:
                    log.Info($"#{docNumber}: Edit Here Instead, moving its check-out from {deviceName}");
                    _ = Task.Run(() => cycle.MoveHereAsync(docNumber));
                    break;
            }
        });
        if (!shown)
            _single.Remove(key);
    });

    /// <summary>Nobody asked for it, and it may sit behind the browser: it holds no links back.</summary>
    public void Crashed(CopyState copy) => Dispatcher.UIThread.Post(() =>
    {
        if (_crashShown.ContainsKey(copy.Path))
            return; // its window is up already
        var window = new CrashWindow(copy);
        _crashShown[copy.Path] = window;
        var shown = Show(window, waits: false, () =>
        {
            _crashShown.Remove(copy.Path);
            switch (window.Choice)
            {
                case CrashChoice.Reopen:
                    Session?.Bring(copy);
                    break;
                case CrashChoice.CheckIn:
                    Session?.SendAndCheckIn(copy);
                    break;
            }
        });
        if (!shown)
        {
            _crashShown.Remove(copy.Path);
            notifier.Notify(copy.Title, Warnings.Crashed(copy.Title, copy.ReadOnly).ToString() + " Choose it in the Healdan Helper menu to reopen it.");
        }
    });

    /// <summary>The app has the copy open again (M3.5 spec §5.14): its After a Crash window closes as if closed by hand, choosing nothing.</summary>
    public void DismissCrashed(string path) => Dispatcher.UIThread.Post(() =>
    {
        if (_crashShown.TryGetValue(path, out var window))
            window.Close();
    });

    // --- Set Up Microsoft Office -----------------------------------------------------------------------------------

    /// <summary>
    /// The moment the Mac trusts the certificate, the add-in's port opens, or serves the one Set Up renewed: not when the Set
    /// Up window closes, as the user may leave it open on Done and go to Word (the owner's walkthrough, 2026-10-31).
    /// </summary>
    private void OpenAddin()
    {
        if (Session is { } session)
            _ = Task.Run(session.EnsureAddin).ContinueWith(t => log.Error("The Office add-in's port couldn't open after Set Up", t.Exception),
                TaskContinuationOptions.OnlyOnFaulted);
    }

    /// <summary>
    /// Set Up Microsoft Office (M3.5 spec §5.13), from the first start or the menu. The user started it or it was offered,
    /// and nothing waits on its answer, so it holds no links back, as Settings doesn't. One at a time: asked again, the open
    /// window comes to the front and the answer is the same.
    /// </summary>
    public Task<bool> SetUpOfficeAsync() => OnUi(() =>
    {
        const string key = "set-up-office";
        if (_setUpOffice is { IsCompleted: false } open)
        {
            Bring(key);
            return open;
        }
        if (SetUp is not { } setUp)
            return Task.FromResult(false);
        var done = new TaskCompletionSource<bool>(TaskCreationOptions.RunContinuationsAsynchronously);
        var window = new SetUpOfficeWindow(setUp, log, trusted: OpenAddin);
        _single[key] = window;
        var shown = Show(window, waits: false, () =>
        {
            _single.Remove(key);
            done.TrySetResult(window.Trusted);
        });
        if (!shown)
        {
            _single.Remove(key);
            return Task.FromResult(false);
        }
        log.Info("Set Up Microsoft Office window shown");
        return _setUpOffice = done.Task;
    });

    // --- Pairing ---------------------------------------------------------------------------------------------------

    /// <summary>
    /// The pairing code (M3.5 spec §5.9), the only place it shows. Nobody waits on it for a link, so it holds none back. A new
    /// code replaces the window; the user's Cancel, Escape or close ends the pairing it shows.
    /// </summary>
    public void ShowPairingCode(string app, string code, DateTimeOffset expires) => Dispatcher.UIThread.Post(() =>
    {
        _pairing?.EndQuietly();
        var window = new PairingWindow(app, code, expires);
        _pairing = window;
        var shown = Show(window, waits: false, () =>
        {
            if (_pairing == window)
                _pairing = null;
            if (window.Cancelled)
            {
                log.Info($"Pairing {app} was cancelled in its window");
                Session?.Pairing.Cancel(window.Code);
            }
        });
        if (!shown)
        {
            _pairing = null;
            Session?.Pairing.Cancel(window.Code); // a code nobody can see is no use
        }
    });

    /// <summary>The pairing is over: its window goes, if it's up, cancelling nothing.</summary>
    public void ClosePairingCode() => Dispatcher.UIThread.Post(() =>
    {
        var window = _pairing;
        _pairing = null;
        window?.EndQuietly();
    });

    // --- Settings --------------------------------------------------------------------------------------------------

    /// <summary>
    /// The menu's Settings…; one window at a time. Its Microsoft Office group opens Set Up Microsoft Office and lists and
    /// forgets the paired apps (M3.5 spec §5.10).
    /// </summary>
    public void ShowSettings() => Dispatcher.UIThread.Post(() =>
    {
        if (Bring("settings"))
            return;
        var server = Session?.Server is { } s ? s.GetLeftPart(UriPartial.Path).TrimEnd('/') : HelperSettings.Load(paths).Server;
        var office = new OfficeSettings(SetUp, SetUpOfficeAsync, () => Session?.Pairing.Paired() ?? [], app => Session?.Pairing.Forget(app));
        var window = new SettingsWindow(server, Session?.SignedIn == true, paths, OfficeAppSet.Chooser(paths), LoginItem.Summary(), Extension, office, log);
        _single["settings"] = window;
        if (!Show(window, waits: false, () => _single.Remove("settings")))
            _single.Remove("settings");
    });

    // --- About -----------------------------------------------------------------------------------------------------

    /// <summary>About Healdan Helper (#89), which asks nothing, like Settings.</summary>
    public void ShowAbout() => Dispatcher.UIThread.Post(() => ShowOnly("about", () => new AboutWindow(Session, this)));

    /// <summary>About's Open-Source Notices (#89).</summary>
    public void ShowNotices() => Dispatcher.UIThread.Post(() => ShowOnly("notices", () => new NoticesWindow()));

    /// <summary>
    /// Opens a web page in the usual browser, off the UI thread, for the menu's Open Healdan in Browser (#87) and
    /// About's links (#89). When no browser can be started, the user is told.
    /// </summary>
    public void OpenWebPage(Uri page) => _ = Task.Run(() =>
    {
        try
        {
            SystemOpener.OpenWebPage(page);
        }
        catch (Exception e)
        {
            log.Error($"{page} couldn't be opened in the browser", e);
            notifier.Notify("Healdan Helper", "Healdan Helper couldn't open your browser.");
        }
    });

    /// <summary>
    /// Shows a folder in Finder (or the file manager), off the UI thread, for the menu's line per server with copies
    /// set aside (spec §5.4). Nothing in it is opened. When it can't be shown, the user is told.
    /// </summary>
    public void ShowFolder(string folder) => _ = Task.Run(() =>
    {
        try
        {
            SystemOpener.Open(folder);
        }
        catch (Exception e)
        {
            log.Error($"{folder} couldn't be shown", e);
            notifier.Notify("Healdan Helper", "Healdan Helper couldn't show the folder.");
        }
    });

    /// <summary>UI thread: shows a window that asks nothing, or brings the one of that kind up if it's open.</summary>
    private void ShowOnly(string key, Func<Window> make)
    {
        if (Bring(key))
            return;
        Window window;
        try
        {
            window = make();
        }
        catch (Exception e)
        {
            log.Error($"The {key} window couldn't be made", e);
            return;
        }
        _single[key] = window;
        if (!Show(window, waits: false, () => _single.Remove(key)))
            _single.Remove(key);
    }

    // --- Showing windows -------------------------------------------------------------------------------------------

    /// <summary>UI thread: shows a window that answers a channel request when it closes, one of each kind at a time.</summary>
    /// <param name="shown">Called once the window is shown and counted, so a caller can tell its answer from the Cancel a
    /// window that failed to show gets.</param>
    /// <param name="onItsWay">The caller put <paramref name="key"/> in <see cref="_starting"/> for this window (a page
    /// giving way to its native window): it isn't cancelled for that, and the kind leaves <see cref="_starting"/> once the
    /// window is counted, or fails to be.</param>
    private Task<JsonObject> Answering<T>(string key, Func<T> make, Func<T, JsonObject> answer, Action? shown = null,
        bool onItsWay = false) where T : Window
    {
        try
        {
            if (!onItsWay && _starting.Contains(key))
            {
                log.Info($"A {key} window is on its way already: the new request is cancelled");
                return Task.FromResult(WindowAnswers.Cancel());
            }
            if (Bring(key))
            {
                log.Info($"The {_single[key].Title} window is open already: the new request is cancelled");
                return Task.FromResult(WindowAnswers.Cancel());
            }
            var window = make();
            var done = new TaskCompletionSource<JsonObject>(TaskCreationOptions.RunContinuationsAsynchronously);
            _single[key] = window;
            var isShown = Show(window, waits: true, () =>
            {
                _single.Remove(key);
                JsonObject result;
                try
                {
                    result = answer(window);
                }
                catch (Exception e)
                {
                    log.Error($"The {window.Title} window's answer failed", e);
                    result = WindowAnswers.Cancel();
                }
                log.Info($"{window.Title}: {result["action"]}");
                done.TrySetResult(result);
            });
            if (!isShown)
            {
                _single.Remove(key);
                return Task.FromResult(WindowAnswers.Cancel());
            }
            shown?.Invoke();
            log.Info($"{window.Title} window shown");
            return done.Task;
        }
        finally
        {
            if (onItsWay)
                _starting.Remove(key);
        }
    }

    /// <summary>UI thread: brings the window of that kind up if one is open.</summary>
    private bool Bring(string key)
    {
        if (!_single.TryGetValue(key, out var open))
            return false;
        Platform.Activate();
        open.Activate();
        return true;
    }

    /// <summary>
    /// The API client for a window, once the helper is signed in and started. Before, or after Healdan refused the
    /// token, the user is told and the Sign In window opens; the caller answers <see cref="WindowAnswers.NotReady"/>.
    /// </summary>
    private HealdanApi? Ready(string route)
    {
        if (Session is { SignedIn: true, Api: { } api })
            return api;
        log.Warn($"/v1/{route} was asked for before the helper was signed in and started");
        notifier.Notify("Healdan Helper", WindowAnswers.NotReadyNotice(route));
        if (Session is { } session)
            _ = Task.Run(session.SignInAgainAsync);
        return null;
    }

    /// <summary>
    /// UI thread: shows a window over the app, with the helper in the Dock, and hands the focus back and leaves the Dock
    /// once the last one closes. A window is counted only once it's shown; one that fails to show is logged, counts for
    /// nothing, and returns false.
    /// <para>Avalonia raises <c>Opened</c> inside <c>Window.Show</c>, so a window can close before <c>Show</c> returns,
    /// as one that closes from its <c>Opened</c> does. Its close is heard from the start and handled once the window is
    /// counted, so it is answered, and leaves no entry behind holding links back.</para>
    /// </summary>
    internal bool Show(Window window, bool waits, Action closed)
    {
        Func<bool>? close = null;
        var closedWhileShowing = false;
        void Closed(object? sender, EventArgs e)
        {
            if (close is null)
                closedWhileShowing = true; // handled below, once the window is counted
            else
                AfterClose(window, close, closed);
        }
        window.Closed += Closed;
        try
        {
            close = _open.Show(() =>
            {
                Platform.ShowInDock(true); // before the window takes the focus, so the app menu comes with it
                Platform.Activate();
                window.Show();
                window.Activate();
            }, waits, bring: () =>
            {
                Platform.Activate();
                window.Activate();
            }, title: window.Title);
        }
        catch (Exception e)
        {
            window.Closed -= Closed;
            log.Error($"The {window.Title} window couldn't be shown", e);
            if (_open.Count == 0)
                Platform.ShowInDock(false); // it joined the Dock for a window that never showed
            return false;
        }
        if (closedWhileShowing)
            AfterClose(window, close, closed);
        return true;
    }

    private void AfterClose(Window window, Func<bool> close, Action closed)
    {
        // No longer waiting before the answer goes out, so a link the answer lets through isn't dropped.
        var last = close();
        try
        {
            closed();
        }
        catch (Exception e)
        {
            log.Error($"After the {window.Title} window closed", e);
        }
        // Unless closing it held another on its way (a page giving way to its native window)
        if (last && _open.Count == 0)
        {
            Platform.GiveBackFocus();
            Platform.ShowInDock(false);
        }
    }

    /// <summary>Runs <paramref name="show"/> on the UI thread, from any thread, and returns what it returns.</summary>
    private static Task<T> OnUi<T>(Func<Task<T>> show)
    {
        var shown = new TaskCompletionSource<Task<T>>(TaskCreationOptions.RunContinuationsAsynchronously);
        Dispatcher.UIThread.Post(() =>
        {
            try
            {
                shown.SetResult(show());
            }
            catch (Exception e)
            {
                shown.SetException(e);
            }
        });
        return shown.Task.Unwrap();
    }
}

/// <summary>The calls <see cref="AppWindows"/> makes as windows open and close (#143), apart so a test can show windows without them.</summary>
internal sealed record WindowPlatform(Action Activate, Action<bool> ShowInDock, Action GiveBackFocus)
{
    public static readonly WindowPlatform Mac = new(MacPlatform.Activate, MacPlatform.ShowInDock, MacPlatform.GiveBackFocus);

    public static readonly WindowPlatform None = new(() => { }, _ => { }, () => { });
}
