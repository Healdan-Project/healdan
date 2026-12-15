// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

using System.Security.Cryptography.X509Certificates;
using System.Text.Json;
using Healdan.Helper.Core.Addin;
using Healdan.Helper.Core.Api;
using Healdan.Helper.Core.Channel;
using Healdan.Helper.Core.Copies;
using Healdan.Helper.Core.Cycle;
using Healdan.Helper.Core.Links;
using Healdan.Helper.Core.Logging;
using Healdan.Helper.Core.Mail;
using Healdan.Helper.Core.Office;
using Healdan.Helper.Core.Security;
using Healdan.Helper.Core.Settings;
using Healdan.Helper.Core.Ui;

namespace Healdan.Helper.Core.Session;

/// <summary>
/// The helper while it runs, signed in to one server (spec §5.1). Starting goes in a fixed order: the sign-in (the kept
/// token, or the Sign In window), then the copies' resume, after another server's copies are set aside and this one's
/// brought back (spec §5.4), which sweeps the downloads a stop left half done, and only then the channel, the Office
/// add-in's document routes and links, so no open runs before the sweep. The add-in's port itself opens first, and stays
/// open to the quit, signed in or not. It also turns the cycle's events into what the user is
/// told (spec §5.1, §5.10): quiet when things work, a notice when something needs them, a window when it needs an
/// answer. Every API client it makes reports a refused token, whichever call met it, so a <c>401</c> anywhere asks for
/// the password again (spec §5.2). Nothing here logs a token, a password, a pairing code, an add-in's key or a file's
/// contents.
/// </summary>
public sealed class HelperSession : ICycleEvents, IDisposable
{
    private const string Helper = "Healdan Helper";
    private const string SignInToOpen = "Sign in to Healdan Helper to open documents.";

    /// <summary>The Sign In window waits this long for the server, not the API client's ten minutes.</summary>
    private static readonly TimeSpan SignInTimeout = TimeSpan.FromSeconds(30);

    /// <summary>When saves can't go up during Sign Out, the check that Healdan answers at all waits this long.</summary>
    private static readonly TimeSpan ReachTimeout = TimeSpan.FromSeconds(10);

    /// <summary>About waits this long for the server's version.</summary>
    private static readonly TimeSpan AboutTimeout = TimeSpan.FromSeconds(10);

    /// <summary>Once the user chooses Sign Out on This Computer, the revoke is tried once more for this long, in case Healdan is back.</summary>
    private static readonly TimeSpan RetryRevokeTimeout = TimeSpan.FromSeconds(5);

    private readonly HelperPaths _paths;
    private readonly IKeychain _keychain;
    private readonly DeviceIdentity _device;
    private readonly OfficeApps _apps;
    private readonly IWindows _windows;
    private readonly INotifier _notifier;
    private readonly HelperLog _log;
    private readonly CycleTimings? _timings;
    private readonly TimeSpan _signOutFlush;
    private readonly ICertificateTrust? _trust;
    private readonly AddinCertificate? _certificate;
    private readonly IReadOnlyList<int>? _addinPorts;

    /// <summary>Under every API client: tells <see cref="TokenRefused"/> of a 401 to a call that carried the token.</summary>
    private readonly RefusedTokenHandler _http;

    /// <summary>Where a provider's sign-in happens (M4 spec §6.2): the system browser, or the tests' person.</summary>
    private readonly IBrowser _browser;

    /// <summary>How long a provider's sign-in waits for the browser: 5 minutes, unless a test shortens it.</summary>
    private readonly TimeSpan _browserTimeout;

    /// <summary>Guards the fields below. Nothing waits or raises an event while holding it.</summary>
    private readonly object _gate = new();

    /// <summary>One start, sign-in-then-start or sign-out at a time.</summary>
    private readonly SemaphoreSlim _lifecycle = new(1, 1);

    private readonly HashSet<string> _crashed = new(StringComparer.Ordinal);
    private HealdanApi? _api;

    /// <summary>The cycle while its copies are resumed: its events need it, but the menu and windows don't see it yet.</summary>
    private CopyCycle? _resuming;

    /// <summary>The cycle once its copies are resumed.</summary>
    private CopyCycle? _cycle;

    private ChannelServer? _channel;

    /// <summary>The Office add-in's port, while it's open (M3.5 spec §5.8): from the start to the quit, signed in or not.</summary>
    private AddinServer? _addin;

    /// <summary>What the add-in's document routes work on, for this start only; null while not signed in and started.</summary>
    private AddinDocuments? _addinDocuments;

    /// <summary>One opening of the add-in's port at a time. Apart from <see cref="_lifecycle"/>, which a Sign In window holds.</summary>
    private readonly object _addinLock = new();

    private bool _signedIn;
    private bool _started;
    private bool _startFailed;
    private bool _signingOut;

    /// <summary>
    /// Healdan refused the token the helper held, at the start or while it ran, and no sign-in has worked since: the
    /// Sign In window says the sign-in ended. Never set by a first sign-in, and cleared by the person's own Sign Out
    /// (<see cref="Stop"/>). In memory only: after a Quit, the next start says it again only if the keychain still
    /// holds the refused token, which a refusal at the start removes.
    /// </summary>
    private bool _ended;

    private string? _userName;
    private int _waiting;
    private int _asking;

    /// <summary>1 while a Sign Out runs, its Sign Out on This Computer Only? window included.</summary>
    private int _signOut;

    private bool _disposed;

    /// <param name="http">The HTTP handler under every API client; the system's by default (tests pass a fake server).</param>
    /// <param name="timings">The cycle's timings; the trial's by default.</param>
    /// <param name="signOutFlush">How long Sign Out waits for unsent saves before it gives up and keeps the sign-in; 30 s by default.</param>
    /// <param name="apps">The apps copies open in: LibreOffice, Microsoft Office where it can be installed, and the default app for files no office app edits.</param>
    /// <param name="trust">
    /// Whether the computer trusts the helper's certificate (macOS's, on a Mac); null where Microsoft Office isn't a Mac
    /// app's, and then the Office add-in's port never opens.
    /// </param>
    /// <param name="certificate">
    /// The helper's certificate for the add-in's port, which Set Up Microsoft Office makes; null as for <paramref name="trust"/>.
    /// </param>
    /// <param name="addinPorts">The ports the add-in's port tries: <see cref="AddinPorts.All"/> by default (tests pass free ones).</param>
    /// <param name="browser">Where a provider's sign-in happens: the system browser by default (tests pass a fake person).</param>
    /// <param name="browserTimeout">How long a provider's sign-in waits for the browser; 5 minutes by default.</param>
    public HelperSession(HelperPaths paths, IKeychain keychain, DeviceIdentity device, OfficeApps apps, IWindows windows,
        INotifier notifier, HelperLog log, HttpMessageHandler? http = null, CycleTimings? timings = null, TimeSpan? signOutFlush = null,
        ICertificateTrust? trust = null, AddinCertificate? certificate = null, IReadOnlyList<int>? addinPorts = null,
        IBrowser? browser = null, TimeSpan? browserTimeout = null)
    {
        _browser = browser ?? new SystemBrowser();
        _browserTimeout = browserTimeout ?? TimeSpan.FromMinutes(5);
        _paths = paths;
        _keychain = keychain;
        _device = device;
        _apps = apps;
        _windows = windows;
        _notifier = notifier;
        _log = log;
        _timings = timings;
        _signOutFlush = signOutFlush ?? TimeSpan.FromSeconds(30);
        (_trust, _certificate, _addinPorts) = (trust, certificate, addinPorts);
        _http = new RefusedTokenHandler(TokenRefused) { InnerHandler = http ?? new SocketsHttpHandler() };
        Links = new LinkHandler(windows, notifier, log);
        Pairing = new Pairing(paths, windows, TimeProvider.System);
    }

    /// <summary>The links from Apple events and the channel. Links wait until the helper has started.</summary>
    public LinkHandler Links { get; }

    /// <summary>
    /// The Office add-in's pairings (M3.5 spec §5.9): the keys the add-in's port takes, kept across sign-ins, and the
    /// pairing window's Cancel. Settings lists and forgets them here.
    /// </summary>
    public Pairing Pairing { get; }

    /// <summary>
    /// The port the Office add-in reaches the helper on, while it's open, signed in or not; null before the start, without a
    /// usable certificate, with every port taken, and once the helper quits.
    /// </summary>
    public int? AddinPort
    {
        get
        {
            lock (_gate)
                return _addin?.Port;
        }
    }

    /// <summary>Something the menu shows changed: the sign-in, the documents open, the saves waiting. Raised on any thread.</summary>
    public event Action? Changed;

    /// <summary>The server the helper signs in to; set once it has been chosen.</summary>
    public Uri? Server
    {
        get
        {
            lock (_gate)
                return _api?.Server;
        }
    }

    /// <summary>
    /// The server's web page, for the menu's Open Healdan in Browser: there once <see cref="Server"/> is, and kept after
    /// Sign Out, as the browser has its own sign-in. A server under a path keeps it.
    /// </summary>
    public Uri? WebPage => Server is { } server ? new Uri(Address(server) + "/") : null;

    /// <summary>
    /// About's server line (#89): the server's host and port, whether the helper is signed in, and the Healdan version
    /// its <c>GET /server</c> reports, which needs no sign-in. The version is null when Healdan couldn't be reached within
    /// <see cref="AboutTimeout"/>, or the caller gave up first. Null before there's a server.
    /// </summary>
    public async Task<AboutServer?> AboutServerAsync(CancellationToken ct = default)
    {
        HealdanApi? api;
        bool signedIn;
        lock (_gate)
            (api, signedIn) = (_api, _signedIn);
        if (api is null)
            return null;
        string? version = null;
        try
        {
            using var timeout = CancellationTokenSource.CreateLinkedTokenSource(ct);
            timeout.CancelAfter(AboutTimeout);
            version = (await api.ServerAsync(timeout.Token)).Version;
        }
        catch (Exception e) when (e is ApiException or HttpRequestException or OperationCanceledException or IOException or JsonException)
        {
            _log.Info($"About couldn't read {LinkName(api)}'s version ({e.GetType().Name})");
        }
        return new AboutServer(LinkName(api), signedIn, version);
    }


    /// <summary>
    /// The API client once the helper has started, for the windows (Task 17's Open and Save). A <c>401</c> it meets
    /// asks for the password again, as the cycle's do.
    /// </summary>
    public HealdanApi? Api
    {
        get
        {
            lock (_gate)
                return _started ? _api : null;
        }
    }

    /// <summary>The signed-in user's name, once Healdan has said it.</summary>
    public string? UserName
    {
        get
        {
            lock (_gate)
                return _signedIn ? _userName : null;
        }
    }

    /// <summary>A token is held that Healdan hasn't refused.</summary>
    public bool SignedIn
    {
        get
        {
            lock (_gate)
                return _signedIn;
        }
    }

    /// <summary>The copies are looked after, the channel listens (unless it couldn't start) and links open.</summary>
    public bool Started
    {
        get
        {
            lock (_gate)
                return _started;
        }
    }

    /// <summary>The copies couldn't be resumed, so the helper hasn't started; the user has been told.</summary>
    public bool StartFailed
    {
        get
        {
            lock (_gate)
                return _startFailed;
        }
    }

    /// <summary>How many copies have a save waiting for the server.</summary>
    public int SavesWaiting
    {
        get
        {
            lock (_gate)
                return _waiting;
        }
    }

    /// <summary>The cycle once its copies are resumed, for the menu and the windows (Task 17's Open, Save and crash windows).</summary>
    public CopyCycle? Cycle
    {
        get
        {
            lock (_gate)
                return _cycle;
        }
    }

    /// <summary>The documents open, for the menu.</summary>
    public IReadOnlyList<CopyState> OpenCopies() => Cycle?.OpenCopies() ?? [];

    /// <summary>
    /// Spec §5.4: the copies whose changes can't go to Healdan, kept once their window closed, for the menu's Not Yet in
    /// Healdan (<see cref="CopyCycle.KeptCopies"/>).
    /// </summary>
    public IReadOnlyList<CopyState> KeptCopies() => Cycle?.KeptCopies() ?? [];

    /// <summary>
    /// Spec §5.4: the copies set aside for each server, for the menu's line per server, whether signed in or not. Read at
    /// each rebuild, from the records alone.
    /// </summary>
    public IReadOnlyList<AsideCopies> CopiesAside() => new CopyStore(_paths).Aside();

    /// <summary>
    /// The menu's click on a copy Not Yet in Healdan: opens it as it is, with no check-out or download, and says how
    /// to file its changes.
    /// </summary>
    public void OpenKept(CopyState copy)
    {
        var cycle = Cycle;
        if (cycle is null)
            return;
        _ = Task.Run(() =>
        {
            try
            {
                cycle.OpenKept(copy.Path);
                _log.Info($"Opened the kept copy of {copy.DocRef}, which isn't in Healdan yet");
                _notifier.Notify(copy.Title, "Your changes to it aren't in Healdan yet: use Save as New Document to file them.");
            }
            catch (Exception e) when (e is IOException or UnauthorizedAccessException or InvalidOperationException
                                           or System.ComponentModel.Win32Exception or OfficeScriptException)
            {
                _log.Warn($"Couldn't open the kept copy of {copy.DocRef}: {e.Message}");
                _notifier.Notify(copy.Title, $"It couldn't be opened: {e.Message}");
            }
            RaiseChanged();
        });
    }

    /// <summary>Whether the app went away with this copy open, and it hasn't been reopened since.</summary>
    public bool HasCrashed(CopyState copy)
    {
        lock (_gate)
            return _crashed.Contains(copy.Path);
    }

    /// <summary>The cycle running, resumed or not: what the events and the sign-in go by.</summary>
    private CopyCycle? Live
    {
        get
        {
            lock (_gate)
                return _cycle ?? _resuming;
        }
    }

    private bool Disposed
    {
        get
        {
            lock (_gate)
                return _disposed;
        }
    }

    /// <summary>
    /// Starts: signs in with the kept token, or asks with the Sign In window; then resumes the copies; then starts the
    /// channel and opens links. If the user closes the Sign In window, nothing starts until they sign in from the menu.
    /// </summary>
    public async Task StartAsync()
    {
        _log.Info($"Starting, as device {_device.Id}");
        OpenAddin(); // before the sign-in, which may wait on its window: the add-in's pane can say the helper is signed out
        await _lifecycle.WaitAsync();
        try
        {
            var settings = HelperSettings.Load(_paths);
            if (HelperSettings.Unreadable(_paths) is { } why)
                _log.Warn($"settings.json can't be read, so it counts as empty and no setting is saved until it's mended or removed: {why}");
            if (!await ResumeSignInAsync(settings.Server) && !await AskSignInAsync(settings.Server, serverFixed: false))
            {
                _log.Info("Not signed in: waiting for Sign In from the menu");
                Links.NotReady(SignInToOpen);
                RaiseChanged();
                return;
            }
            await BeginAsync();
        }
        finally
        {
            _lifecycle.Release();
        }
    }

    /// <summary>Sign In from the menu, and after Healdan refused the token (a <c>401</c>): the Sign In window, then start if the helper hadn't.</summary>
    public async Task SignInAgainAsync()
    {
        if (Interlocked.Exchange(ref _asking, 1) == 1)
            return; // the window is up already
        try
        {
            Uri? server;
            bool running;
            lock (_gate)
                (server, running) = (_api?.Server, (_cycle ?? _resuming) is not null);
            if (await AskSignInAsync(running ? Address(server!) : HelperSettings.Load(_paths).Server, serverFixed: running) && !running)
                await EnsureStartedAsync();
        }
        finally
        {
            Volatile.Write(ref _asking, 0);
        }
    }

    /// <summary>
    /// Sign Out (spec §5.2): sends every unsent save first, settling ones and those going up included, then revokes the
    /// token and stops. Copies stay on this computer for the next sign-in. If saves are still unsent after a while, or
    /// Healdan refuses the revoke, the user is told and stays signed in; a Quit meanwhile keeps the sign-in too. When
    /// Healdan can't be reached at all, a server gone for good would keep the helper signed in to it for ever, so the
    /// user is asked whether to forget the sign-in on this computer only. A second Sign Out meanwhile, while that
    /// window is up included, does nothing.
    /// </summary>
    public async Task SignOutAsync()
    {
        if (Interlocked.Exchange(ref _signOut, 1) == 1)
            return; // one is under way already
        try
        {
            if (await RevokeAsync() is { } unreached)
                await SignOutHereAsync(unreached.Api, unreached.Unsent);
        }
        finally
        {
            Volatile.Write(ref _signOut, 0);
        }
    }

    /// <summary>
    /// Under <see cref="_lifecycle"/>: Sign Out's flush and revoke, and the stop once they've worked. Returns the client
    /// and the saves left unsent when Healdan couldn't be reached at all, else null.
    /// </summary>
    private async Task<(HealdanApi Api, int Unsent)?> RevokeAsync()
    {
        await _lifecycle.WaitAsync();
        try
        {
            HealdanApi? api;
            CopyCycle? cycle;
            lock (_gate)
            {
                (api, cycle) = (_api, _cycle);
                if (api?.Token is null || _disposed)
                    return null;
                _signingOut = true; // its own 401s (a token already refused) are expected
            }
            try
            {
                try
                {
                    await new SignIn(api, _keychain, _device).SignOutAsync(() => FlushAsync(cycle));
                }
                catch (OperationCanceledException) when (Disposed)
                {
                    _log.Info("Quit during Sign Out: the sign-in is kept, and the next start sends what's unsent");
                    return null;
                }
                catch (UnsentSavesException e)
                {
                    if (await ReachableAsync(api))
                    {
                        _log.Warn("Sign Out didn't finish: " + e.Message);
                        _notifier.Notify(Helper, e.Message);
                        return null;
                    }
                    _log.Warn($"Sign Out couldn't send {e.Count} save(s): Healdan can't be reached");
                    return (api, e.Count);
                }
                catch (Exception e) when (Unreachable(e))
                {
                    _log.Warn($"Sign Out couldn't revoke the token: Healdan can't be reached ({e.GetType().Name}: {e.Message})");
                    return (api, 0);
                }
                catch (Exception e) when (e is InvalidOperationException or ApiException)
                {
                    _log.Warn("Sign Out didn't finish: " + e.Message);
                    _notifier.Notify(Helper, e is ApiException a
                        ? $"Healdan Helper couldn't sign out, as Healdan answered {a.Status}. You're still signed in."
                        : e.Message);
                    return null;
                }
                _log.Info("Signed out");
                Stop(SignInToOpen);
                return null;
            }
            finally
            {
                lock (_gate)
                    _signingOut = false;
            }
        }
        finally
        {
            _lifecycle.Release();
        }
    }

    /// <summary>
    /// The menu's click on a document, or the crash window's Reopen: brings its window up. A copy whose app went away is
    /// opened again, from the kept copy, and watched again. One whose app has it open again by now, as Word does after a
    /// crash (M3.5 spec §5.14), is only brought up, under the name it has now, as Word and Excel rename their copies.
    /// </summary>
    public void Bring(CopyState copy)
    {
        var cycle = Cycle;
        if (cycle is null)
            return;
        var current = cycle.Current(copy) ?? copy;
        bool crashed;
        lock (_gate)
            crashed = _crashed.Remove(copy.Path) | _crashed.Remove(current.Path);
        crashed &= cycle.IsCrashed(current.Path);
        _ = Task.Run(async () =>
        {
            if (crashed && !current.ReadOnly)
            {
                await cycle.OpenAsync(current.DocNumber, false);
                RaiseChanged();
                return;
            }
            var app = cycle.AppOf(current.Path); // the one that has it open
            try
            {
                app.Open(current.Path);
            }
            catch (Exception e) when (e is IOException or InvalidOperationException or System.ComponentModel.Win32Exception or OfficeScriptException)
            {
                _log.Warn($"Couldn't bring up {current.DocRef}: {e.Message}");
                _notifier.Notify(current.Title, $"{app.Name} couldn't open it: {e.Message}");
            }
        });
    }

    /// <summary>
    /// After a Crash's Send and Check In (spec §5.10): the kept copy's changes go up with the check-in, as when its
    /// window closes, and the copy goes once Healdan has them. A read-only copy is just let go. A copy whose app has it
    /// open again by now (M3.5 spec §5.14), found by its document if it has been renamed since, isn't checked in under
    /// its open window: closing the window does that. That's so from the moment the app has its owner file back, while
    /// the recovered window is still to be saved back.
    /// </summary>
    public void SendAndCheckIn(CopyState copy)
    {
        var cycle = Cycle;
        if (cycle is null)
            return;
        lock (_gate)
            _crashed.Remove(copy.Path);
        if (cycle.Current(copy) is { } current && (!cycle.IsCrashed(current.Path) || cycle.IsOpenAgain(current.Path)))
        {
            _log.Info($"Not checking in {current.DocRef}: {cycle.AppOf(current.Path).Name} has it open again");
            _notifier.Notify(current.Title, "It's open again, so it wasn't checked in. Close its window to check it in.");
            RaiseChanged();
            return;
        }
        _log.Info($"Checking in {copy.DocRef} after it closed unexpectedly");
        _ = cycle.ClosedAsync(copy.Path);
        RaiseChanged();
    }

    /// <summary>
    /// Quit: stops the channel (removing <c>channel.json</c>), the Office add-in's port and the cycle. Copies and their
    /// records stay for the next start, and the add-in's keys for the next run.
    /// </summary>
    public void Dispose()
    {
        lock (_gate)
        {
            if (_disposed)
                return;
            _disposed = true;
        }
        _log.Info("Quitting");
        Stop(null);
        AddinServer? addin;
        lock (_gate)
            (addin, _addin) = (_addin, null);
        addin?.Dispose();
        Pairing.Cancel(); // nothing is left to finish it
    }

    // --- Signing in ------------------------------------------------------------------------------------------------

    /// <summary>The kept token, checked with <c>/me</c>. Healdan being unreachable keeps it: the helper starts and saves wait.</summary>
    private async Task<bool> ResumeSignInAsync(string? address)
    {
        if (address is null)
            return false;
        HealdanApi api;
        try
        {
            api = NewApi(ParseAddress(address));
        }
        catch (Exception e) when (e is ArgumentException or UriFormatException)
        {
            _log.Warn("The settings' server address isn't usable: " + e.Message);
            return false;
        }
        try
        {
            var resume = await new SignIn(api, _keychain, _device, log: _log).TryResumeAsync();
            if (resume == Resume.Refused)
            {
                lock (_gate)
                    _ended = true;
                _log.Warn($"Healdan refused the sign-in kept for {LinkName(api)}: asking for the sign-in again");
                return false;
            }
            if (resume != Resume.Resumed)
            {
                _log.Info($"No usable sign-in for {LinkName(api)} is kept: asking for one");
                return false;
            }
            SetSignedIn(api, await UserNameAsync(api));
            _log.Info($"Signed in to {LinkName(api)} with the kept token");
        }
        catch (InvalidOperationException e)
        {
            _log.Warn("The keychain couldn't be read: " + e.Message);
            return false;
        }
        catch (Exception e) when (e is ApiException or HttpRequestException or TaskCanceledException or IOException or JsonException)
        {
            // TryResumeAsync keeps the token unless Healdan refused it, so the helper carries on, and saves wait for Healdan.
            SetSignedIn(api, null);
            _log.Warn($"Signed in to {LinkName(api)} with the kept token, but Healdan can't be reached yet ({e.GetType().Name})");
        }
        return true;
    }

    private async Task<bool> AskSignInAsync(string? server, bool serverFixed)
    {
        _log.Info("Asking for the sign-in");
        bool ended;
        lock (_gate)
            ended = _ended;
        // Each window checks its addresses afresh, and logs its own problems.
        Volatile.Write(ref _choicesClient, null);
        Interlocked.Exchange(ref _choicesProblem, null);
        try
        {
            var prompt = new SignInPrompt(server, serverFixed, TrySignInAsync, ProvidersAsync, TrySignInWithProviderAsync,
                ended ? SignInPrompt.Ended : null);
            return await _windows.SignInAsync(prompt) && SignedIn;
        }
        catch (Exception e)
        {
            _log.Error("The Sign In window failed", e);
            return false;
        }
    }

    /// <summary>
    /// The Sign In window's button (spec §5.2): null once signed in, else the reason, as the window shows it. The
    /// password is passed on for the one call and never kept. A sign-in that works always carries on to a full start,
    /// even when the user closed the window while it ran, so the helper is never signed in but not started.
    /// </summary>
    private async Task<string?> TrySignInAsync(string address, string user, string password)
    {
        if (string.IsNullOrWhiteSpace(address))
            return NoAddress;
        if (string.IsNullOrWhiteSpace(user) || string.IsNullOrEmpty(password))
            return "Enter your username and password.";
        if (BeforeSignIn(address, out var server, out var api) is { } refused)
            return refused;

        using var timeout = new CancellationTokenSource(SignInTimeout);
        try
        {
            await new SignIn(api, _keychain, _device).SignInAsync(user.Trim(), password, timeout.Token);
        }
        catch (InvalidOperationException e)
        {
            return e.Message; // not Healdan, an API this helper doesn't speak, or the keychain refused
        }
        catch (ApiException e)
        {
            return Refused(e, "Healdan refused the sign-in.");
        }
        catch (JsonException)
        {
            return NotHealdan;
        }
        catch (OperationCanceledException)
        {
            return Unanswered(server);
        }
        catch (HttpRequestException e)
        {
            return Unreachable(server, e);
        }
        return await AfterSignInAsync(server, api, $"as {user.Trim()}");
    }

    /// <summary>The problem <see cref="ProvidersAsync"/> logged last in this Sign In window, with its server; null after an answer with choices.</summary>
    private string? _choicesProblem;

    /// <summary>
    /// The address this Sign In window's asks last passed a sign-in's checks for, with the client, without the device
    /// token, that reads its <c>GET /server</c>; null before any, and when a window opens.
    /// </summary>
    private ChoicesClient? _choicesClient;

    private sealed record ChoicesClient(string Address, Uri Server, HealdanApi Api);

    /// <summary>
    /// The Sign In window's second step (M4 spec §6.1; address-first spec §3): the sign-in choices of the server at
    /// <paramref name="address"/>, or why there are none, as the window shows it, with the reasons a password sign-in
    /// gives. The address gets a sign-in's checks first (<see cref="BeforeSignIn"/>), once per window and address, so a
    /// refusal shows before any choice; the sign-in checks again. Only a server that couldn't be reached, didn't answer
    /// in time, or answered with a server error is worth asking again. Never throws.
    /// </summary>
    private async Task<ServerAnswer> ProvidersAsync(string address)
    {
        if (string.IsNullOrWhiteSpace(address))
            return new ServerAnswer(null, null, NoAddress);
        // The window asks again every few seconds while the server can't be reached: the same address isn't checked again.
        if (Volatile.Read(ref _choicesClient) is not { } client || client.Address != address)
        {
            if (BeforeSignIn(address, out var checkedServer, out _) is { } refused)
            {
                string? name = null;
                try
                {
                    name = ParseAddress(address).Authority;
                }
                catch (UriFormatException)
                {
                }
                return new ServerAnswer(name, null, refused);
            }
            // A client of its own, without the device token: GET /server is public, and after a 401 the running client's is refused.
            client = new ChoicesClient(address, checkedServer, NewApi(checkedServer));
            Volatile.Write(ref _choicesClient, client);
        }
        var server = client.Server;
        ServerAnswer answer;
        try
        {
            answer = await AskProvidersAsync(server, client.Api);
        }
        catch (Exception e)
        {
            // None of the reasons a sign-in gives: logged with its type, and not asked again by itself.
            _log.Error($"The Sign In window couldn't read {server.Authority}'s sign-in choices", e);
            return new ServerAnswer(server.Authority, null, $"Healdan Helper couldn't read {server.Authority}'s answer.");
        }
        // The window asks again every few seconds while the server can't be reached: each problem is logged once.
        var problem = answer.Problem is null ? null : $"{server.Authority}'s sign-in choices: {answer.Problem}";
        if (Interlocked.Exchange(ref _choicesProblem, problem) != problem && problem is not null)
            _log.Info($"The Sign In window couldn't read {problem}");
        return answer;
    }

    private static async Task<ServerAnswer> AskProvidersAsync(Uri server, HealdanApi api)
    {
        var name = server.Authority;
        using var timeout = new CancellationTokenSource(SignInTimeout);
        try
        {
            var info = await api.ServerAsync(timeout.Token);
            try
            {
                SignIn.RequireHealdan(info);
            }
            catch (InvalidOperationException e)
            {
                return new ServerAnswer(name, null, e.Message); // not Healdan, or an API this helper doesn't speak
            }
            var providers = (info.Providers ?? [])
                .Where(p => !string.IsNullOrWhiteSpace(p.Id))
                .Select(p => string.IsNullOrWhiteSpace(p.Label) ? p with { Label = DefaultProviderLabel } : p)
                .ToList();
            var label = string.IsNullOrWhiteSpace(info.PasswordLabel) ? DefaultPasswordLabel : info.PasswordLabel;
            return new ServerAnswer(name, new ProviderChoice(providers, label), null);
        }
        catch (ApiException e) when (e.Status >= 500)
        {
            // A server error: Healdan starting, or a reverse proxy's page (502 to 504, Cloudflare's 52x) while it restarts.
            return new ServerAnswer(name, null, Refused(e, NotHealdan), Retry: true);
        }
        catch (ApiException e)
        {
            return new ServerAnswer(name, null, Refused(e, NotHealdan));
        }
        catch (JsonException)
        {
            return new ServerAnswer(name, null, NotHealdan);
        }
        catch (OperationCanceledException)
        {
            return new ServerAnswer(name, null, Unanswered(server), Retry: true);
        }
        catch (HttpRequestException e) when (e.HttpRequestError == HttpRequestError.SecureConnectionError)
        {
            // The server's certificate, or the secure connection, was refused: asking again won't change that.
            return new ServerAnswer(name, null, Unreachable(server, e));
        }
        catch (Exception e) when (e is HttpRequestException or IOException)
        {
            // IOException: the connection dropped while the answer was read.
            return new ServerAnswer(name, null, Unreachable(server, e), Retry: true);
        }
    }

    private static string Unanswered(Uri server) => $"{server.Authority} didn't answer within {SignInTimeout.TotalSeconds:0} seconds.";

    private static string Unreachable(Uri server, Exception e) => Sentence($"{server.Authority} couldn't be reached: {e.Message}");

    /// <summary>The text with a full stop at its end, as the window's lines have: .NET's messages and HTTP's reason phrases have none.</summary>
    private static string Sentence(string text) => text.Length == 0 || text[^1] is '.' or '!' or '?' or '…' ? text : text + ".";

    /// <summary>
    /// A provider's button in the Sign In window (M4 spec §6.2): signs in through the provider in the system browser,
    /// with the same checks before and after as a password sign-in. Null once signed in, else the reason, as the window
    /// shows it: a refusal says what the web page does, with the provider's label, and the browser's 5 minutes running
    /// out says so. <paramref name="ct"/> is the person's Cancel, which stops the helper listening for the browser;
    /// its answer then isn't null, and the window shows none. A sign-in that works carries on to a full start, as a
    /// password sign-in does.
    /// </summary>
    private async Task<string?> TrySignInWithProviderAsync(string address, string providerId, CancellationToken ct)
    {
        if (string.IsNullOrWhiteSpace(address))
            return NoAddress;
        if (string.IsNullOrWhiteSpace(providerId))
            return "Choose how to sign in.";
        if (BeforeSignIn(address, out var server, out var api) is { } refused)
            return refused;

        // The browser has its 5 minutes; Healdan's two calls, before and after, the Sign In window's time each.
        using var bound = CancellationTokenSource.CreateLinkedTokenSource(ct);
        bound.CancelAfter(_browserTimeout + 2 * SignInTimeout);
        try
        {
            await new SignIn(api, _keychain, _device, log: _log, browserTimeout: _browserTimeout)
                .SignInWithProviderAsync(providerId, _browser, bound.Token);
        }
        catch (OperationCanceledException) when (ct.IsCancellationRequested)
        {
            _log.Info("The sign-in in the browser was cancelled");
            return "The sign-in was cancelled.";
        }
        catch (OperationCanceledException e)
        {
            // Not the person's cancel: the browser's 5 minutes ran out (SignIn says so), or Healdan didn't answer.
            return bound.IsCancellationRequested ? $"{server.Authority} didn't answer in time." : e.Message;
        }
        catch (ProviderRefusedException e)
        {
            return ProviderRefusal(e.Code);
        }
        catch (InvalidOperationException e)
        {
            return e.Message; // not Healdan, an API this helper doesn't speak, another request's state, or the keychain refused
        }
        catch (ApiException e) when (e.Code == "sign-in-failed")
        {
            return ProviderRefusal("expired"); // the code came too late, or was used
        }
        catch (ApiException e)
        {
            return Refused(e, "Healdan refused the sign-in.");
        }
        catch (JsonException)
        {
            return NotHealdan;
        }
        catch (HttpRequestException e)
        {
            return Unreachable(server, e);
        }
        catch (IOException e)
        {
            return "The sign-in couldn't start: " + e.Message; // no browser, or nowhere to listen for it
        }
        return await AfterSignInAsync(server, api, $"through {providerId}");
    }

    /// <summary>What the web page says for a provider's refusal (M4 spec §5.3). None names the provider: the window already shows which button was clicked.</summary>
    internal static string ProviderRefusal(string code) => code switch
    {
        "no-group" => "Your account doesn't give you access to Healdan. Contact an administrator.",
        "email-taken" => "Healdan can't tell which account is yours. Contact an administrator.",
        "username-taken" => "Healdan already has an account with your username. Contact an administrator.",
        "account" => "This account can't sign in now. Contact an administrator.",
        "expired" => "That sign-in took too long or was already used. Start again.",
        _ => "The sign-in provider couldn't sign you in. Try again, or contact an administrator."
    };

    private const string NotHealdan = "That address isn't a Healdan server.";

    private const string NoAddress = "Enter your Healdan server's address.";

    /// <summary>The web page's word for a provider with no label of its own, as its sign-in page shows it.</summary>
    private const string DefaultProviderLabel = "Sign In";

    /// <summary>The password link's label when the server gives none, as <c>signin.password.label</c>'s default.</summary>
    private const string DefaultPasswordLabel = "Sign In with a Password";

    /// <summary>What Healdan's refusal says, as the Sign In window shows it.</summary>
    private static string Refused(ApiException e, string otherwise) => e.Code switch
    {
        "http-404" => NotHealdan,
        _ when e.Code.StartsWith("http-", StringComparison.Ordinal) => Sentence($"The server answered {e.Status}: {e.Detail}"),
        _ => e.Detail.Length > 0 ? e.Detail : otherwise
    };

    /// <summary>
    /// The checks before either sign-in, and the client it signs in with: null when it can go on, else why not. The
    /// address must be one the helper can use, and the running cycle's server if there is one, whose client takes the
    /// new token; and no copy the sign-in would set aside may be open. Before the sign-in, so no token is made for a
    /// server the helper then doesn't sign in to.
    /// </summary>
    private string? BeforeSignIn(string address, out Uri server, out HealdanApi api)
    {
        (server, api) = (null!, null!);
        try
        {
            server = ParseAddress(address);
            HealdanApi? current;
            lock (_gate)
            {
                if ((_cycle ?? _resuming) is not null && _api is not null && !SameServer(_api.Server, server))
                    return $"Healdan Helper is signed in to {LinkName(_api)}. Sign out first to use another server.";
                current = _api is not null && SameServer(_api.Server, server) ? _api : null;
            }
            // The running cycle's client takes the new token; another server gets a client of its own.
            api = current ?? NewApi(server);
        }
        catch (Exception e) when (e is ArgumentException or UriFormatException)
        {
            return e is ArgumentException { ParamName: { } name } ? e.Message.Replace($" (Parameter '{name}')", "") : e.Message;
        }
        return OpenToSetAside(server);
    }

    /// <summary>
    /// After either sign-in has kept its token: the copies of another server set aside, the server kept in the
    /// settings, and the helper started, or the saves that waited for a <c>401</c> sent. Null once that's done, else
    /// why the sign-in can't go on (<see cref="SetCopiesAside"/>).
    /// </summary>
    private async Task<string?> AfterSignInAsync(Uri server, HealdanApi api, string how)
    {
        if (SetCopiesAside(server) is { } refusal)
            return refusal;
        HelperSettings.Update(_paths, s => s.Server = Address(server));
        SetSignedIn(api, await UserNameAsync(api));
        _log.Info($"Signed in to {LinkName(api)} {how}");
        if (Live is { } running)
            running.RetryNow(); // after a 401: the saves that waited go now
        else
            _ = Task.Run(EnsureStartedAsync); // a no-op when the window's caller starts the helper itself
        RaiseChanged();
        return null;
    }

    /// <summary>
    /// A sign-in to another server than the settings name (spec §5.4): every copy that doesn't name the new server is
    /// set aside first (<see cref="CopyStore.SetAside"/>), and a record without a server, from before records named one,
    /// counts as the old server's. None goes to the new server, where the same doc # can be another document. The user
    /// is told where they are. Returns why the sign-in can't go on, or null: a move that failed, or a copy opened in the
    /// app while the server answered (<see cref="OpenToSetAside(Uri)"/>).
    /// </summary>
    private string? SetCopiesAside(Uri server)
    {
        if (Leaving(server) is not { } old)
            return null;
        if (OpenToSetAside(server) is { } open)
            return open;
        var to = HealdanLink.HostAndPort(server);
        try
        {
            TellSetAside(new CopyStore(_paths, Address(server)).SetAside(Address(server), old), to);
            return null;
        }
        catch (Exception e) when (e is IOException or UnauthorizedAccessException)
        {
            var from = ServerAddress.Name(old);
            _log.Warn($"The copies from {from} couldn't be set aside: {e.Message}");
            return $"Healdan Helper couldn't move the copies from {from} out of the way, so it hasn't signed in to {to}: {e.Message}";
        }
    }

    /// <summary>
    /// The address of the server whose copies a sign-in to <paramref name="server"/> sets aside: the one the settings
    /// name, when it's another. Null when it's the same, or there's none.
    /// </summary>
    private string? Leaving(Uri server)
    {
        if (HelperSettings.Load(_paths).Server is not { } previous)
            return null;
        try
        {
            var parsed = ParseAddress(previous);
            return SameServer(parsed, server) ? null : Address(parsed);
        }
        catch (UriFormatException)
        {
            return previous; // the copies came from somewhere, but not from this one
        }
    }

    /// <summary>
    /// Spec §5.4: why a sign-in to <paramref name="server"/> can't go on while a copy it would set aside is open in the
    /// app (<see cref="CopyStore.OpenToSetAside"/>), or null. Setting it aside would move it from under its window,
    /// whose next save would leave a file with no record in its place. A lock or owner file left while the app isn't
    /// running is a crash's, so it doesn't count, and quitting the app gets past one it left while running. A folder
    /// that can't be read isn't a refusal here: setting aside meets it, and says so.
    /// </summary>
    private string? OpenToSetAside(Uri server)
    {
        if (Leaving(server) is not { } old)
            return null;
        IReadOnlyList<OpenCopy> open;
        try
        {
            open = new CopyStore(_paths, Address(server)).OpenToSetAside(Address(server), old);
        }
        catch (Exception e) when (e is IOException or UnauthorizedAccessException)
        {
            return null;
        }
        if (open.Count == 0 || RunningApp() is not { } running)
            return null;
        var to = HealdanLink.HostAndPort(server);
        _log.Info($"Not signing in to {to}: copies it would set aside are open in {running.Name} ({open.Count})");
        var others = open.Count switch { 1 => "", 2 => " and 1 other document", _ => $" and {open.Count - 1} other documents" };
        return $"Close {open[0].Title}{others} in {running.Name} first. Healdan Helper moves the copies from {open[0].Server} out of "
            + $"the way before it signs in to {to}, and {(open.Count == 1 ? "that one is" : "those are")} open.";
    }

    /// <summary>
    /// An app that is running, or null when none is. When an app's process list can't be read, it counts as running, so no
    /// open copy is moved from under it.
    /// </summary>
    private IOfficeApp? RunningApp()
    {
        foreach (var app in _apps.All)
        {
            try
            {
                if (app.IsRunning())
                    return app;
            }
            catch (Exception e) when (e is InvalidOperationException or System.ComponentModel.Win32Exception or IOException or UnauthorizedAccessException or PlatformNotSupportedException)
            {
                return app;
            }
        }
        return null;
    }

    /// <summary>Tells the user where each server's copies went, and that they come back (spec §5.4).</summary>
    private void TellSetAside(IReadOnlyList<AsideCopies> moved, string to)
    {
        foreach (var group in moved)
        {
            var folder = Path.GetFileName(group.Folder);
            _log.Info($"Set aside for {to}: the copies from {group.Server} are in {folder}");
            _notifier.Notify(Helper, $"The copies from {group.Server} are now in the {folder} folder, beside Healdan Helper's "
                + $"Copies folder. Healdan Helper won't send them to {to}, and brings them back when you sign in to {group.Server} again.");
        }
    }

    /// <summary>Starts the helper once signed in, unless it has started, its start failed, or it's quitting.</summary>
    private async Task EnsureStartedAsync()
    {
        await _lifecycle.WaitAsync();
        try
        {
            bool start;
            lock (_gate)
                start = !_disposed && !_startFailed && _signedIn && (_cycle ?? _resuming) is null;
            if (start)
                await BeginAsync();
        }
        catch (Exception e)
        {
            _log.Error("Starting after the sign-in failed", e);
        }
        finally
        {
            _lifecycle.Release();
        }
    }

    /// <summary>
    /// Healdan refused the token, on any call that carried it (spec §5.2): the menu offers Sign In, the user hears it
    /// once, and the Sign In window asks for the password with the server fixed, saying the sign-in ended. Saves wait
    /// meanwhile. Before the helper has started, during Sign Out and while quitting, the caller deals with it.
    /// </summary>
    private void TokenRefused()
    {
        bool wasSignedIn;
        lock (_gate)
        {
            if ((_cycle ?? _resuming) is null || _signingOut || _disposed)
                return;
            (wasSignedIn, _signedIn) = (_signedIn, false);
            _ended |= wasSignedIn;
        }
        if (wasSignedIn)
        {
            _log.Warn("Healdan refused the token: asking for the sign-in again");
            _notifier.Notify(Helper, "Sign in to Healdan again. Your saves wait on this computer until you do.");
            RaiseChanged();
        }
        if (Volatile.Read(ref _asking) == 0)
            _ = Task.Run(SignInAgainAsync);
    }

    private void SetSignedIn(HealdanApi api, string? userName)
    {
        lock (_gate)
            (_api, _signedIn, _userName, _ended) = (api, true, userName, false);
    }

    private async Task<string?> UserNameAsync(HealdanApi api)
    {
        try
        {
            var me = await api.GetJsonAsync("v1/me");
            return me.TryGetProperty("name", out var name) && name.ValueKind == JsonValueKind.String && name.GetString() is { Length: > 0 } n
                ? n
                : me.TryGetProperty("username", out var u) && u.ValueKind == JsonValueKind.String ? u.GetString() : null;
        }
        catch (Exception e) when (e is ApiException or HttpRequestException or TaskCanceledException or IOException or JsonException)
        {
            return null; // the menu says who once Healdan answers
        }
    }

    private HealdanApi NewApi(Uri server) => new(server, _http);

    /// <summary>What the user typed as the address: https unless it says otherwise (http only for this computer).</summary>
    private static Uri ParseAddress(string address)
    {
        var text = address.Trim();
        if (!text.Contains("://", StringComparison.Ordinal))
            text = "https://" + text;
        if (!Uri.TryCreate(text, UriKind.Absolute, out var uri) || uri.Scheme is not ("https" or "http") || uri.UserInfo.Length > 0
            || uri.Query.Length > 0 || uri.Fragment.Length > 0 || uri.Host.Length == 0)
            throw new UriFormatException("That isn't a server address. It looks like https://healdan.example.");
        return uri;
    }

    private static string Address(Uri server) => ServerAddress.Of(server);

    private static bool SameServer(Uri a, Uri b) => ServerAddress.Same(a, b);

    private static string LinkName(HealdanApi api) => HealdanLink.HostAndPort(api.Server);

    // --- Starting and stopping -------------------------------------------------------------------------------------

    /// <summary>
    /// Under <see cref="_lifecycle"/>: the copies settled (<see cref="SettleCopies"/>), their resume, then the channel,
    /// then links. The menu and windows see the cycle only once its resume has finished; a settling or a resume that
    /// fails is told to the user, and nothing starts.
    /// </summary>
    private async Task BeginAsync()
    {
        HealdanApi api;
        lock (_gate)
        {
            if (_disposed || (_cycle ?? _resuming) is not null)
                return; // quit while the Sign In window was up, or started already
            api = _api!;
            _startFailed = false;
        }

        CopyCycle? cycle = null;
        try
        {
            var store = new CopyStore(_paths, Address(api.Server));
            SettleCopies(store, api.Server);
            cycle = new CopyCycle(api, store, _apps, _device.Id, this, _timings,
                new OfficeAfterSave(new CopiesNotice(_paths, _notifier), _log));
            lock (_gate)
                _resuming = cycle; // its events name copies by their title
            await cycle.ResumeAsync();
        }
        catch (Exception e)
        {
            lock (_gate)
                (_resuming, _startFailed) = (null, true);
            cycle?.Dispose();
            _log.Error("The local copies couldn't be resumed, so the helper hasn't started", e);
            _notifier.Notify(Helper, $"Healdan Helper couldn't look after its local copies, so it hasn't started: {e.Message} Quit and start it again.");
            RaiseChanged();
            return;
        }
        bool quit;
        lock (_gate)
        {
            quit = _disposed;
            _resuming = null;
            if (!quit)
                _cycle = cycle;
        }
        if (quit)
        {
            cycle.Dispose();
            return;
        }
        _log.Info($"Copies resumed: {cycle.OpenCopies().Count} looked after");

        try
        {
            // The extension writes a window's content here for Save to Healdan; the helper deletes it once filed.
            if (OperatingSystem.IsWindows())
                Directory.CreateDirectory(_paths.Temp);
            else
                Directory.CreateDirectory(_paths.Temp, UnixFileMode.UserRead | UnixFileMode.UserWrite | UnixFileMode.UserExecute);
        }
        catch (Exception e) when (e is IOException or UnauthorizedAccessException)
        {
            _log.Warn("The temporary folder couldn't be made: " + e.Message);
        }

        // Links are accepted before the channel (and channel.json) is up, so a second helper's link can't arrive while
        // they aren't; the link held from the start opens once the channel listens.
        var held = Links.Accept(api.Server, cycle);
        var channel = new ChannelServer(_paths, new ChannelHandler(cycle, Links, _windows, _notifier, _log, _paths));
        try
        {
            channel.Start();
            _log.Info($"Channel listening on 127.0.0.1:{ChannelInfo.Read(_paths)?.Port}");
            lock (_gate)
            {
                quit = _disposed;
                if (!quit)
                    _channel = channel;
            }
            if (quit)
            {
                Links.NotReady();
                channel.Stop(); // quit while starting: Dispose has run, so this start is undone here
                cycle.Dispose();
                return;
            }
        }
        catch (Exception e) when (e is System.Net.HttpListenerException or IOException or UnauthorizedAccessException)
        {
            _log.Error("The channel couldn't start", e);
            _notifier.Notify(Helper, "LibreOffice can't reach Healdan Helper, so its Save and Open buttons won't work. Quit and start the helper again.");
        }
        // The add-in's document routes, for this start only: a Save to Healdan ticket from before a sign-out goes with them.
        var documents = new AddinDocuments(cycle, new OfficeFiling(cycle, _apps, _windows, _notifier, _paths, _log),
            new ChannelHandler(cycle, Links, _windows, _notifier, _log, _paths),
            new MailFiling(api, _windows, _notifier, _log));
        lock (_gate)
        {
            _started = _cycle == cycle;
            if (_started)
                _addinDocuments = documents;
        }
        if (held is not null)
            _ = Links.Handle(held);
        RaiseChanged();
    }

    /// <summary>
    /// Before each resume (spec §5.4): sets aside any copy that names another server, which only a lost settings.json or
    /// a move that failed leaves in Copies, then brings back the signed-in server's. One open in the app stays in Copies
    /// rather than move from under its window, unseen by the store and the channel, until a later start once it's
    /// closed. A setting aside that fails throws, so the helper doesn't start; a copy that can't come back stays aside,
    /// and the user is told why.
    /// </summary>
    private void SettleCopies(CopyStore store, Uri server)
    {
        var address = Address(server);
        var name = HealdanLink.HostAndPort(server);
        var running = RunningApp();
        var open = running is not null ? store.OpenToSetAside(address, address) : [];
        foreach (var copy in open)
        {
            _log.Warn($"The copy from {copy.Server} named {copy.FileName} stays in Copies: it's open in {running!.Name}");
            _notifier.Notify(copy.Title, $"It's a copy from {copy.Server}, open in {running.Name}, so it stays in Healdan Helper's "
                + $"Copies folder until you close it. Healdan Helper won't send it to {name}, and sets it aside the next time it starts.");
        }
        TellSetAside(store.SetAside(address, address, [.. open.Select(c => c.FileName)]), name);
        BroughtBack back;
        try
        {
            back = store.BringBack(address);
        }
        catch (Exception e) when (e is IOException or UnauthorizedAccessException)
        {
            _log.Warn($"The copies set aside from {name} couldn't be brought back: {e.Message}");
            _notifier.Notify(Helper, $"Healdan Helper couldn't bring back the copies set aside from {name}: {e.Message}");
            return;
        }
        if (back.Count > 0)
        {
            _log.Info($"Brought back {back.Count} copies set aside from {name}");
            _notifier.Notify(Helper, back.Count == 1
                ? $"The copy set aside from {name} is back, and Healdan Helper looks after it again."
                : $"The {back.Count} copies set aside from {name} are back, and Healdan Helper looks after them again.");
        }
        foreach (var stayed in back.Stayed)
        {
            var folder = Path.GetFileName(stayed.Folder);
            _log.Warn($"The copy of {stayed.DocRef} stayed in {folder}: {stayed.Why}");
            _notifier.Notify(stayed.Title, $"It stayed in the {folder} folder: {stayed.Why}.");
        }
    }

    /// <summary>
    /// After Set Up Microsoft Office has the Mac trust the helper's certificate (M3.5 spec §5.13): opens the Office add-in's
    /// port, or has the open port serve the certificate Set Up renewed, so Word, Excel, PowerPoint and Outlook reach the helper
    /// without a restart.
    /// </summary>
    public void EnsureAddin() => OpenAddin();

    /// <summary>
    /// Opens the Office add-in's port (M3.5 spec §5.8), from the helper's start, signed in or not, to its quit, while the
    /// helper's certificate exists, hasn't expired and the Mac trusts it, its last 30 days included, when Set Up Microsoft
    /// Office offers to renew it: a working certificate never takes the add-in down. An open port serving another
    /// certificate serves this one from the next connection on, on the same port. Without one the port stays closed, and
    /// the add-in's pane says the helper can't be reached. The port never makes a certificate
    /// (<see cref="AddinCertificate.ForServer"/>), and a failure here never stops the helper starting.
    /// </summary>
    private void OpenAddin()
    {
        if (_trust is null || _certificate is null)
            return; // not a Mac: Microsoft Office is a Mac app here
        lock (_addinLock)
        {
            if (Disposed)
                return;
            X509Certificate2? served;
            try
            {
                served = _certificate.ForServer();
                if (served is not null && !_trust.IsTrusted(served))
                {
                    served.Dispose();
                    served = null;
                }
            }
            catch (Exception e)
            {
                _log.Error("The Office add-in's port stays closed: the helper's certificate couldn't be read", e);
                return;
            }
            if (served is null)
            {
                _log.Info("The Office add-in's port stays closed until Set Up Microsoft Office has the Mac trust the helper's certificate");
                return;
            }

            AddinServer? open;
            lock (_gate)
                open = _addin;
            if (open is not null)
            {
                if (open.Thumbprint == served.Thumbprint)
                    served.Dispose();
                else
                    open.UseCertificate(served); // Set Up renewed it
                return;
            }

            var server = new AddinServer(new AddinHandler(Pairing, () => AddinDocuments, _apps, _log), SettingsServer,
                () => SignedIn, served, _log, _addinPorts);
            if (!server.Start())
            {
                server.Dispose();
                _notifier.Notify(Helper, "Word, Excel and PowerPoint can't reach Healdan Helper, as the ports it uses on this Mac are taken, "
                    + "perhaps by another user's Healdan Helper. Quit and start the helper again.");
                return;
            }
            bool quit;
            lock (_gate)
            {
                quit = _disposed;
                if (!quit)
                    _addin = server;
            }
            if (quit)
                server.Dispose(); // quit meanwhile
        }
    }

    /// <summary>The add-in's document routes now: this start's, until a sign-out; null while the helper isn't signed in and started.</summary>
    private AddinDocuments? AddinDocuments
    {
        get
        {
            lock (_gate)
                return _addinDocuments;
        }
    }

    /// <summary>
    /// The server <c>settings.json</c> names, signed in or not: the add-in's port answers its pages alone. Null before the
    /// first sign-in.
    /// </summary>
    private Uri? SettingsServer() =>
        HelperSettings.Load(_paths).Server is { } address && Uri.TryCreate(address, UriKind.Absolute, out var server) ? server : null;

    /// <summary>
    /// Stops the channel, links and the cycle; copies and records stay as they are. The add-in's port stays open, its
    /// document routes answering <c>409 signed-out</c>, and a pairing under way goes on: only quitting ends them.
    /// </summary>
    private void Stop(string? linkNotice)
    {
        Links.NotReady(linkNotice);
        ChannelServer? channel;
        CopyCycle? cycle;
        lock (_gate)
        {
            (channel, cycle) = (_channel, _cycle ?? _resuming);
            (_channel, _cycle, _resuming, _signedIn, _started, _userName, _waiting, _ended) = (null, null, null, false, false, null, 0, false);
            _addinDocuments = null;
            _crashed.Clear();
        }
        channel?.Stop();
        cycle?.Dispose();
        RaiseChanged();
    }

    /// <summary>
    /// Sign Out's flush: every unsent save is tried now (<see cref="CopyCycle.Unsent"/>: queued, going up, waiting to
    /// retry, or still settling) and given a while to go up. Throws to keep the sign-in when some are still unsent, or
    /// when the helper is quitting meanwhile.
    /// </summary>
    private async Task FlushAsync(CopyCycle? cycle)
    {
        if (cycle is null)
            return;
        cycle.RetryNow();
        var deadline = DateTime.UtcNow + _signOutFlush;
        int left;
        while (true)
        {
            if (Disposed)
                throw new OperationCanceledException("Quitting during Sign Out.");
            left = cycle.Unsent();
            if (left == 0 || DateTime.UtcNow >= deadline)
                break;
            await Task.Delay(100);
        }
        if (Disposed)
            throw new OperationCanceledException("Quitting during Sign Out."); // a disposed cycle has nothing open, not nothing unsent
        if (left > 0)
            throw new UnsentSavesException(left);
    }

    /// <summary>
    /// Sign Out couldn't reach Healdan (spec §5.2): asks whether to forget the sign-in on this computer only. The
    /// window waits outside <see cref="_lifecycle"/>, as the user may take their time, and the cycle runs on meanwhile.
    /// On a yes the revoke is tried once more, briefly, in case Healdan is back; failing that, the token is forgotten
    /// here. Either way the helper stops. Unsent saves stay with their copies, for the next sign-in to this server. A
    /// Quit before or meanwhile, a sign-out some other way meanwhile, or a keychain that refuses keeps the sign-in.
    /// </summary>
    private async Task SignOutHereAsync(HealdanApi api, int unsent)
    {
        var server = LinkName(api);
        if (Disposed)
        {
            _log.Info("Quit during Sign Out: the sign-in is kept, and the next start sends what's unsent");
            return;
        }
        _log.Info($"Asking whether to sign out on this computer only, as {server} can't be reached ({unsent} save(s) unsent)");
        bool here;
        try
        {
            here = await _windows.SignOutHereAsync(server, unsent);
        }
        catch (Exception e)
        {
            _log.Error("The Sign Out on This Computer Only window failed", e);
            here = false;
        }
        if (!here)
        {
            _log.Info("Stayed signed in to " + server);
            return;
        }

        await _lifecycle.WaitAsync();
        try
        {
            bool still;
            lock (_gate)
            {
                still = !_disposed && _api == api && api.Token is not null;
                if (still)
                    _signingOut = true;
            }
            if (!still)
            {
                _log.Info($"The sign-in to {server} is kept: the helper quit, or signed out, while the window was up");
                return;
            }
            try
            {
                var signIn = new SignIn(api, _keychain, _device, RetryRevokeTimeout);
                try
                {
                    try
                    {
                        await signIn.SignOutAsync(() => Task.CompletedTask);
                        _log.Info($"Signed out: {server} answered after all");
                    }
                    catch (Exception e) when (Unreachable(e) || e is ApiException)
                    {
                        signIn.ForgetHere();
                        _log.Info($"Signed out on this computer only: {server} still accepts the token until it expires");
                    }
                }
                catch (InvalidOperationException e)
                {
                    _log.Warn("The keychain couldn't forget the sign-in: " + e.Message);
                    _notifier.Notify(Helper, e.Message);
                    return;
                }
                Stop(SignInToOpen);
            }
            finally
            {
                lock (_gate)
                    _signingOut = false;
            }
        }
        finally
        {
            _lifecycle.Release();
        }
    }

    /// <summary>Whether Healdan answers at all, asked when saves couldn't go up during Sign Out.</summary>
    private static async Task<bool> ReachableAsync(HealdanApi api)
    {
        using var timeout = new CancellationTokenSource(ReachTimeout);
        try
        {
            await api.ServerAsync(timeout.Token);
            return true;
        }
        catch (Exception e)
        {
            return !Unreachable(e); // a refusal, or an answer that isn't Healdan's, is still an answer
        }
    }

    /// <summary>
    /// No answer from Healdan: no connection, no answer in time, or a proxy whose server has gone (502, 503, 504). A
    /// refusal Healdan sends itself is an answer.
    /// </summary>
    private static bool Unreachable(Exception e) =>
        e is HttpRequestException or OperationCanceledException or IOException || e is ApiException { Status: 502 or 503 or 504 };

    /// <summary>Sign Out's flush ended with saves still to go up.</summary>
    private sealed class UnsentSavesException(int count) : InvalidOperationException(count == 1
        ? "A save is still waiting to go to Healdan, so you're still signed in. Sign out once it has gone."
        : $"{count} saves are still waiting to go to Healdan, so you're still signed in. Sign out once they have gone.")
    {
        public int Count { get; } = count;
    }

    // --- What the cycle tells the user -----------------------------------------------------------------------------

    void ICycleEvents.Confirmed(string path, CopyState state) => RaiseChanged();

    void ICycleEvents.HeldElsewhere(string? path, long docNumber, string deviceName, string? app, DateTimeOffset? lastSaved)
    {
        _log.Info($"#{docNumber} is checked out to this user on {deviceName}");
        _windows.HeldElsewhere(docNumber, deviceName, app, lastSaved);
    }

    void ICycleEvents.CheckoutEnded(string path)
    {
        var title = TitleOf(path);
        _log.Warn($"{title} can't be saved to Healdan any more; its copy is kept");
        _notifier.Notify(title, "It can't be saved to Healdan any more. Your copy is kept: use Save as New Document to file your changes.");
        RaiseChanged();
    }

    void ICycleEvents.Crashed(string path)
    {
        var copy = Live?.StateOf(path);
        if (copy is not { Known: true })
            return;
        lock (_gate)
            _crashed.Add(copy.Path);
        _log.Warn($"{copy.Title} closed unexpectedly; its copy and check-out are kept");
        _windows.Crashed(copy);
        RaiseChanged();
    }

    void ICycleEvents.Reopened(string path)
    {
        lock (_gate)
            _crashed.Remove(path); // no longer "(closed unexpectedly)": the app has it open again
        _log.Info($"{TitleOf(path)} is open again after it closed unexpectedly, and what was recovered is saved back");
        _windows.DismissCrashed(path); // its Reopen and Send and Check In no longer apply
        RaiseChanged();
    }

    void ICycleEvents.Waiting(int pending)
    {
        int before;
        lock (_gate)
            (before, _waiting) = (_waiting, pending);
        if (before == 0 && pending > 0)
        {
            _log.Warn($"{pending} save(s) waiting for Healdan");
            _notifier.Notify(Helper, "A save is waiting for Healdan. It's kept on this computer and goes up once Healdan can be reached.");
        }
        else if (before > 0 && pending == 0)
        {
            _log.Info("Every waiting save has reached Healdan");
            _notifier.Notify(Helper, "Your saves have reached Healdan.");
        }
        RaiseChanged();
    }

    void ICycleEvents.SignInNeeded() => TokenRefused();

    void ICycleEvents.Error(string message)
    {
        _log.Warn(message);
        _notifier.Notify(Helper, message);
    }

    private string TitleOf(string path) =>
        Live?.StateOf(path) is { Known: true } state ? state.Title : Path.GetFileNameWithoutExtension(path);

    private void RaiseChanged()
    {
        try
        {
            Changed?.Invoke();
        }
        catch (Exception e)
        {
            _log.Error("The menu couldn't be updated", e);
        }
    }
}
