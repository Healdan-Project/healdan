// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

using System.Diagnostics;
using System.Text.Json.Nodes;
using Avalonia.Controls;
using Avalonia.Platform;
using Avalonia.Threading;
using Healdan.Helper.Core;
using Healdan.Helper.Core.Api;
using Healdan.Helper.Core.Forms;
using Healdan.Helper.Core.Logging;
using Healdan.Helper.Core.Ui;
using Healdan.Helper.Platform;

namespace Healdan.Helper.Windows;

/// <summary>
/// Save to Healdan as the server's page (helper Save page spec §8), the default unless the hidden <c>serverPages</c>
/// setting is off, on macOS only: a window at the native Save window's size and title holding one web view, macOS's own WebKit.
/// It loads the handover's address, which signs the web view in as this device and lands on <c>/helper/save</c>; once
/// the page says it's ready it is sent the request, and its answer is the window's. Every decision is
/// <see cref="SavePageBridge"/>'s: where the web view may go, which messages count, and what is answered.
/// <para>When the page doesn't come (not ready within <see cref="SavePageBridge.PageTimeout"/> of the window being made,
/// a load that failed or ended off the pages, a web view that couldn't be made or whose process ended) it answers
/// <see cref="SavePageBridge.Fallback"/>, with a line in the log, and the native window opens. Closed by its red button
/// it answers Cancel. The web view keeps its cookies in memory only (WebKit's non-persistent store), so the page's
/// session never reaches the disk.</para>
/// </summary>
internal sealed class SavePageWindow : Window
{
    private readonly SaveNewRequest _request;
    private readonly Uri _server;
    private readonly HelperPaths _paths;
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

    /// <param name="openWebPage">Opens a link off the pages in the usual browser (<see cref="AppWindows.OpenWebPage"/>).</param>
    internal SavePageWindow(SaveNewRequest request, HealdanApi api, HelperPaths paths, Handover handover, HelperLog log, Action<Uri> openWebPage)
    {
        (_request, _server, _paths, _log, _openWebPage) = (request, api.Server, paths, log, openWebPage);
        Title = request.DocNumber is null ? "Save to Healdan" : "Save as New Document";
        (Width, Height, MinWidth, MinHeight) = (1000, 660, 820, 460);
        CanMinimize = false;
        WindowStartupLocation = WindowStartupLocation.CenterScreen;

        _timer = new DispatcherTimer { Interval = SavePageBridge.PageTimeout };
        // Avalonia makes the WebKit view only once the control is attached, and shows an empty control, throwing nothing,
        // when it can't: such a web view is known here by its adapter never having been made.
        _timer.Tick += (_, _) => FallBack(_adapterMade
            ? $"the page didn't say it was ready within {SavePageBridge.PageTimeout.TotalSeconds:0} seconds"
            : $"the web view couldn't be made (no WebKit view within {SavePageBridge.PageTimeout.TotalSeconds:0} seconds{(_web?.AdapterInfo is { } info ? $", {info.Type} {info.Engine}" : "")})");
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
            web.Source = SavePageBridge.HandoverAddress(_server, handover.Code);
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
                _web?.Focus(); // so the page's own focus, its Name field, takes the keyboard
        };
    }

    /// <summary>What the window answers <c>/v1/save-new</c>: Cancel until the page answers, or the fallback.</summary>
    internal JsonObject Answer { get; private set; } = WindowAnswers.Cancel();

    /// <summary>
    /// The switch gave up on this window, as showing it failed: its timer stops, so no later line in the log speaks for
    /// it, and it closes if it's up at all.
    /// </summary>
    internal void Abandon()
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
    /// The web view stays on the pages, and once the page is ready on that page (a reload would end its session); a web
    /// link elsewhere opens in the usual browser.
    /// </summary>
    private void OnNavigationStarted(object? sender, WebViewNavigationStartingEventArgs e)
    {
        if (e.Request is { } address && (_ready
                ? SavePageBridge.MayNavigateOnceReady(address, Address())
                : SavePageBridge.MayNavigate(address, _server)))
            return;
        e.Cancel = true;
        if (e.Request is { } away && SavePageBridge.OpensInBrowser(away, _server))
            OpenInBrowser(away);
        else if (_ready && e.Request is { } again && SavePageBridge.MayNavigate(again, _server))
        {
            if (_saidLoadAfterReadyRefused)
                return;
            _saidLoadAfterReadyRefused = true;
            _log.Info("Save page: a reload or another page's load was refused, as the page was ready");
        }
        else if (!_saidLoadRefused)
        {
            _saidLoadRefused = true; // once a window, however often the page tries
            _log.Info($"Save page: a load of a {e.Request?.Scheme ?? "blank"} address was refused");
        }
    }

    /// <summary>A new window is refused; a web link to another host it was for opens in the usual browser.</summary>
    private void OnNewWindowRequested(object? sender, WebViewNewWindowRequestedEventArgs e)
    {
        e.Handled = true;
        if (e.Request is { } away && SavePageBridge.OpensInBrowser(away, _server))
        {
            OpenInBrowser(away);
            return;
        }
        if (_saidWindowRefused)
            return;
        _saidWindowRefused = true;
        _log.Info("Save page: a new window was refused");
    }

    /// <summary>
    /// A link off the server, in the usual browser: <see cref="SavePageBridge.BrowserOpensPerWindow"/> at most, as a
    /// script's load or a frame's can't be told from a click.
    /// </summary>
    private void OpenInBrowser(Uri away)
    {
        if (_browserOpens >= SavePageBridge.BrowserOpensPerWindow)
        {
            if (_saidBrowserRefused)
                return;
            _saidBrowserRefused = true;
            _log.Info($"Save page: a link to {away.Host} was refused, as this window has opened the browser already");
            return;
        }
        _browserOpens++;
        _log.Info($"Save page: a link to {away.Host} opened in the browser");
        _openWebPage(away);
    }

    private void OnNavigationCompleted(object? sender, WebViewNavigationCompletedEventArgs e)
    {
        if (!SavePageBridge.Landed(e.IsSuccess, e.Request, _server))
            // macOS's adapter raises this only for a finished load (always IsSuccess): it never reports a failed one, so
            // the timer covers that, and "didn't load" is for an adapter that does.
            FallBack(e.IsSuccess ? "the handover didn't lead to the Save page" : "the Save page didn't load");
    }

    private async void OnWebMessageReceived(object? sender, WebMessageReceivedEventArgs e)
    {
        if (_done)
            return;
        var text = e.Body ?? "";
        var read = SavePageBridge.Read(text, Address(), _server, _request, _paths);
        switch (read)
        {
            case SavePageBridge.Ready:
                await SendRequestAsync();
                break;
            case SavePageBridge.Answer answer:
                _sessionEnded = true; // the page ends its own as it answers
                Finish(answer.Value);
                break;
            default:
                // The page has answered and ended its session: a refused Save gives way rather than strand the window.
                if (SavePageBridge.GivesWay(read, text))
                {
                    _sessionEnded = true;
                    FallBack("the page's Save didn't pass the helper's checks");
                }
                break;
        }
    }

    /// <summary>The page is ready: it's sent the request, as a string literal the serialiser wrote.</summary>
    private async Task SendRequestAsync()
    {
        if (!_ready)
        {
            _ready = true;
            _timer.Stop();
            _log.Info($"Save page ready in {_made.ElapsedMilliseconds} ms");
        }
        try
        {
            await _web!.InvokeScript(SavePageBridge.RequestScript(_request));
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
        _log.Warn($"Save page not used: {why}");
        Finish(SavePageBridge.Fallback());
    }

    /// <summary>
    /// The window closes without the page having answered (its red button, a fallback, <see cref="Abandon"/>): the page's
    /// session is ended first (<see cref="SavePageBridge.EndSessionScript"/>), as WebKit needn't fire the page's own
    /// <c>pagehide</c> when the web view goes, and its store, with any request still on its way, goes with it. The close
    /// waits for that, <see cref="SavePageBridge.SessionEndTimeout"/> at most; the answer is settled by then.
    /// </summary>
    private async void OnClosing(object? sender, WindowClosingEventArgs e)
    {
        if (_sessionEnded || e.CloseReason is WindowCloseReason.ApplicationShutdown or WindowCloseReason.OSShutdown)
            return;
        _sessionEnded = true;
        if (_web is not { } web || !SavePageBridge.OnPage(Address(), _server))
            return; // no page, so no session on it to end
        e.Cancel = true;
        _done = true; // nothing the page says from here counts
        _timer.Stop();
        try
        {
            var end = web.InvokeScript(SavePageBridge.EndSessionScript(_server));
            if (await Task.WhenAny(end, Task.Delay(SavePageBridge.SessionEndTimeout)) != end)
            {
                _ = end.ContinueWith(t => _ = t.Exception, TaskContinuationOptions.OnlyOnFaulted); // observed, when it fails later
                _log.Warn("Save page: its session's end didn't finish in time, so CE's timeout ends it");
            }
            else if (end.IsFaulted)
                _log.Warn($"Save page: its session couldn't be ended ({end.Exception!.InnerException?.GetType().Name})");
        }
        catch (Exception x)
        {
            _log.Warn($"Save page: its session couldn't be ended ({x.GetType().Name})");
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
