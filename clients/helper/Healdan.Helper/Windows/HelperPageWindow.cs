// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

using System.Diagnostics;
using System.Text.Json.Nodes;
using Avalonia.Controls;
using Avalonia.Platform;
using Avalonia.Threading;
using Healdan.Helper.Core.Api;
using Healdan.Helper.Core.Logging;
using Healdan.Helper.Core.Ui;
using Healdan.Helper.Platform;

namespace Healdan.Helper.Windows;

/// <summary>
/// One of the server's helper pages in a window of the helper's (helper pages spec §6.1; first the Save page, helper Save
/// page spec §8), on macOS only, unless the hidden <c>serverPages</c> setting is off: a window at the page's title and
/// size (<see cref="IHelperPage"/>) holding one web view, macOS's own WebKit. It loads the handover's address, which
/// signs the web view in as this device and lands on the page's path; once the page says it's ready it is sent the
/// page's request, and its answer is the window's. Every decision is <see cref="HelperPageBridge"/>'s and the page's:
/// where the web view may go, which messages count, and what is answered.
/// <para>When the page doesn't come (not ready within <see cref="HelperPageBridge.PageTimeout"/> of the window being
/// made, a load that failed or ended off the page, a web view that couldn't be made or whose process ended) it answers
/// <see cref="HelperPageBridge.Fallback"/>, with a line in the log naming the page, and the native window of its kind
/// opens. Closed by its red button it answers Cancel. The web view keeps its cookies in memory only (WebKit's
/// non-persistent store), so the page's session never reaches the disk.</para>
/// </summary>
internal sealed class HelperPageWindow : Window, IPageWindow
{
    private readonly IHelperPage _page;
    private readonly Uri _server;
    private readonly HelperLog _log;
    private readonly Action<Uri> _openWebPage;
    private readonly Stopwatch _made = Stopwatch.StartNew();
    private readonly DispatcherTimer _timer;
    private readonly NativeWebView? _web;
    private bool _ready;
    private bool _done;
    private bool _adapterMade;
    private bool _sessionEnded;
    private int _browserOpens;
    private bool _saidLoadRefused;
    private bool _saidLoadAfterReadyRefused;
    private bool _saidWindowRefused;
    private bool _saidBrowserRefused;

    /// <param name="openWebPage">Opens a link off the server in the usual browser (<see cref="AppWindows.OpenWebPage"/>).</param>
    internal HelperPageWindow(IHelperPage page, HealdanApi api, Handover handover, HelperLog log, Action<Uri> openWebPage)
    {
        (_page, _server, _log, _openWebPage) = (page, api.Server, log, openWebPage);
        Title = page.Title;
        (Width, Height, MinWidth, MinHeight) = (page.Width, page.Height, page.MinWidth, page.MinHeight);
        CanMinimize = false;
        WindowStartupLocation = WindowStartupLocation.CenterScreen;

        _timer = new DispatcherTimer { Interval = HelperPageBridge.PageTimeout };
        // Avalonia makes the WebKit view only once the control is attached, and shows an empty control, throwing nothing,
        // when it can't: such a web view is known here by its adapter never having been made.
        _timer.Tick += (_, _) => FallBack(_adapterMade
            ? $"the page didn't say it was ready within {HelperPageBridge.PageTimeout.TotalSeconds:0} seconds"
            : $"the web view couldn't be made (no WebKit view within {HelperPageBridge.PageTimeout.TotalSeconds:0} seconds{(_web?.AdapterInfo is { } info ? $", {info.Type} {info.Engine}" : "")})");
        _timer.Start();
        Closing += OnClosing;
        Closed += (_, _) =>
        {
            _done = true;
            _timer.Stop();
        };

        string? broken = null;
        try
        {
            var web = new NativeWebView();
            web.AdapterCreated += (_, _) => _adapterMade = true;
            web.EnvironmentRequested += OnEnvironmentRequested;
            web.NavigationStarted += OnNavigationStarted;
            web.NewWindowRequested += OnNewWindowRequested;
            web.NavigationCompleted += OnNavigationCompleted;
            web.WebMessageReceived += OnWebMessageReceived;
            web.ProcessTerminated += (_, _) => FallBack("the web view's process ended");
            web.Source = HelperPageBridge.HandoverAddress(_server, handover.Code, _page);
            Content = _web = web;
        }
        catch (Exception e)
        {
            broken = $"the web view couldn't be made ({e.GetType().Name}: {e.Message})";
        }
        Opened += (_, _) =>
        {
            if (broken is not null)
                // Opened is raised inside Window.Show: closing after it returns lets AppWindows count the window first
                // (it would answer one that closes inside Show too). Only a NativeWebView that throws gets here.
                Dispatcher.UIThread.Post(() => FallBack(broken));
            else
                _web?.Focus(); // so whatever the page focuses (Save's Name field, say) takes the keyboard
        };
    }

    /// <summary>What the window answers its route (<c>/v1/save-new</c> for Save): Cancel until the page answers, or the fallback.</summary>
    public JsonObject Answer { get; private set; } = WindowAnswers.Cancel();

    /// <inheritdoc />
    public Window Window => this;

    /// <summary>
    /// The switch gave up on this window, as showing it failed: its timer stops, so no later line in the log speaks for
    /// it, and it closes if it's up at all.
    /// </summary>
    public void Abandon()
    {
        _done = true;
        _timer.Stop();
        if (IsVisible)
            Close();
    }

    /// <summary>WebKit's non-persistent store: the session's cookie lives in memory and goes with the web view.</summary>
    private static void OnEnvironmentRequested(object? sender, WebViewEnvironmentRequestedEventArgs e)
    {
        if (e is AppleWKWebViewEnvironmentRequestedEventArgs apple)
            apple.NonPersistentDataStore = true;
    }

    /// <summary>
    /// The web view stays on the handover's address and its own page, and once the page is ready on that page (a reload
    /// would end its session); a web link elsewhere opens in the usual browser.
    /// </summary>
    private void OnNavigationStarted(object? sender, WebViewNavigationStartingEventArgs e)
    {
        if (e.Request is { } address && (_ready
                ? HelperPageBridge.MayNavigateOnceReady(address, Address())
                : HelperPageBridge.MayNavigate(address, _server, _page)))
            return;
        e.Cancel = true;
        if (e.Request is { } away && HelperPageBridge.OpensInBrowser(away, _server))
            OpenInBrowser(away);
        else if (_ready && e.Request is { } again && HelperPageBridge.MayNavigate(again, _server, _page))
        {
            if (_saidLoadAfterReadyRefused)
                return;
            _saidLoadAfterReadyRefused = true;
            _log.Info($"{_page.Name} page: a reload or another page's load was refused, as the page was ready");
        }
        else if (!_saidLoadRefused)
        {
            _saidLoadRefused = true; // once a window, however often the page tries
            _log.Info($"{_page.Name} page: a load of a {e.Request?.Scheme ?? "blank"} address was refused");
        }
    }

    /// <summary>A new window is refused; a web link to another host it was for opens in the usual browser.</summary>
    private void OnNewWindowRequested(object? sender, WebViewNewWindowRequestedEventArgs e)
    {
        e.Handled = true;
        if (e.Request is { } away && HelperPageBridge.OpensInBrowser(away, _server))
        {
            OpenInBrowser(away);
            return;
        }
        if (_saidWindowRefused)
            return;
        _saidWindowRefused = true;
        _log.Info($"{_page.Name} page: a new window was refused");
    }

    /// <summary>
    /// A link off the server, in the usual browser: <see cref="HelperPageBridge.BrowserOpensPerWindow"/> at most, as a
    /// script's load or a frame's can't be told from a click.
    /// </summary>
    private void OpenInBrowser(Uri away)
    {
        if (_browserOpens >= HelperPageBridge.BrowserOpensPerWindow)
        {
            if (_saidBrowserRefused)
                return;
            _saidBrowserRefused = true;
            _log.Info($"{_page.Name} page: a link to {away.Host} was refused, as this window has opened the browser already");
            return;
        }
        _browserOpens++;
        _log.Info($"{_page.Name} page: a link to {away.Host} opened in the browser");
        _openWebPage(away);
    }

    private void OnNavigationCompleted(object? sender, WebViewNavigationCompletedEventArgs e)
    {
        if (!HelperPageBridge.Landed(e.IsSuccess, e.Request, _server, _page))
            // macOS's adapter raises this only for a finished load (always IsSuccess): it never reports a failed one, so
            // the timer covers that, and "didn't load" is for an adapter that does.
            FallBack(e.IsSuccess ? $"the handover didn't lead to the {_page.Name} page" : $"the {_page.Name} page didn't load");
    }

    private async void OnWebMessageReceived(object? sender, WebMessageReceivedEventArgs e)
    {
        if (_done)
            return;
        var text = e.Body ?? "";
        var read = HelperPageBridge.Read(text, Address(), _server, _page);
        switch (read)
        {
            case HelperPageBridge.Ready:
                await SendRequestAsync();
                break;
            case HelperPageBridge.Answer answer:
                _sessionEnded = true; // the page ends its own as it answers
                Finish(answer.Value);
                break;
            default:
                // The page has answered and ended its session: a refused answer gives way rather than strand the window.
                if (HelperPageBridge.GivesWay(read, text, _page))
                {
                    _sessionEnded = true;
                    FallBack("the page's answer didn't pass the helper's checks");
                }
                break;
        }
    }

    /// <summary>The page is ready: it's sent the page's request, as a string literal the serialiser wrote.</summary>
    private async Task SendRequestAsync()
    {
        if (!_ready)
        {
            _ready = true;
            _timer.Stop();
            _log.Info($"{_page.Name} page ready in {_made.ElapsedMilliseconds} ms");
        }
        try
        {
            await _web!.InvokeScript(HelperPageBridge.RequestScript(_page));
        }
        catch (Exception e)
        {
            FallBack($"the request couldn't be sent to the page ({e.GetType().Name}: {e.Message})");
        }
    }

    /// <summary>The web view's address as it is now, which the page's messages are checked against.</summary>
    private Uri? Address() =>
        _web?.TryGetPlatformHandle() is IAppleWKWebViewPlatformHandle handle ? MacPlatform.WebViewAddress(handle.WKWebView) : null;

    private void FallBack(string why)
    {
        if (_done)
            return;
        _log.Warn($"{_page.Name} page not used: {why}");
        Finish(HelperPageBridge.Fallback());
    }

    /// <summary>
    /// The window closes without the page having answered (its red button, a fallback, <see cref="Abandon"/>): the page's
    /// session is ended first (<see cref="HelperPageBridge.EndSessionScript"/>), as WebKit needn't fire the page's own
    /// <c>pagehide</c> when the web view goes, and its store, with any request still on its way, goes with it. The close
    /// waits for that, <see cref="HelperPageBridge.SessionEndTimeout"/> at most; the answer is settled by then.
    /// </summary>
    private async void OnClosing(object? sender, WindowClosingEventArgs e)
    {
        if (_sessionEnded || e.CloseReason is WindowCloseReason.ApplicationShutdown or WindowCloseReason.OSShutdown)
            return;
        _sessionEnded = true;
        if (_web is not { } web || !HelperPageBridge.OnPage(Address(), _server, _page))
            return; // no page, so no session on it to end
        e.Cancel = true;
        _done = true; // nothing the page says from here counts
        _timer.Stop();
        try
        {
            var end = web.InvokeScript(HelperPageBridge.EndSessionScript(_server));
            if (await Task.WhenAny(end, Task.Delay(HelperPageBridge.SessionEndTimeout)) != end)
            {
                _ = end.ContinueWith(t => _ = t.Exception, TaskContinuationOptions.OnlyOnFaulted); // observed, when it fails later
                _log.Warn($"{_page.Name} page: its session's end didn't finish in time, so CE's timeout ends it");
            }
            else if (end.IsFaulted)
                _log.Warn($"{_page.Name} page: its session couldn't be ended ({end.Exception!.InnerException?.GetType().Name})");
        }
        catch (Exception x)
        {
            _log.Warn($"{_page.Name} page: its session couldn't be ended ({x.GetType().Name})");
        }
        Close();
    }

    /// <summary>The window's one answer: later ones, and a fallback after it, are ignored.</summary>
    private void Finish(JsonObject answer)
    {
        if (_done)
            return;
        _done = true;
        _timer.Stop();
        Answer = answer;
        Close();
    }
}
