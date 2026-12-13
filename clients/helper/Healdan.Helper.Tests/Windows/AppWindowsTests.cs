// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

using Avalonia.Controls;
using Healdan.Helper.Core;
using Healdan.Helper.Core.Logging;
using Healdan.Helper.Platform;
using Healdan.Helper.Windows;

namespace Healdan.Helper.Tests.Windows;

/// <summary>
/// How the helper's windows are shown and answered (spec §5.8), with plain windows and without macOS's Dock and focus
/// calls. A window that closes while it's being shown, as the Save page's does when its web view can't be made, must
/// still be answered and must not hold links back.
/// </summary>
public sealed class AppWindowsTests : IDisposable
{
    private readonly string _dir = Directory.CreateTempSubdirectory("healdan-windows-").FullName;

    public void Dispose() => Directory.Delete(_dir, true);

    private AppWindows Windows()
    {
        var log = new HelperLog(Path.Combine(_dir, "helper.log"));
        return new AppWindows(new Notifier(log), log, HelperPaths.For(_dir)) { Platform = WindowPlatform.None };
    }

    [MacFact]
    public void AvaloniaRaisesOpenedInsideShow() => Headless.Run(() =>
    {
        var window = new Window();
        var opened = false;
        window.Opened += (_, _) => opened = true;

        window.Show();

        Assert.True(opened); // so a window that closes as it opens closes before Show returns
        window.Close();
        return 0;
    });

    [MacFact]
    public void AWindowThatClosesWhileItShowsIsAnsweredAndHoldsNothingBack() => Headless.Run(() =>
    {
        var windows = Windows();
        var window = new Window { Title = "Closes at Once" };
        window.Opened += (_, _) => window.Close();
        var answered = 0;

        Assert.True(windows.Show(window, waits: true, () => answered++));

        Assert.Equal(1, answered);
        Assert.False(windows.Waiting); // links would otherwise be dropped until the helper restarts
        Assert.Empty(windows.WaitingWindows);
        return 0;
    });

    [MacFact]
    public void AWindowClosedLaterIsAnsweredOnceAsBefore() => Headless.Run(() =>
    {
        var windows = Windows();
        var window = new Window { Title = "Save to Healdan" };
        var answered = 0;

        Assert.True(windows.Show(window, waits: true, () => answered++));
        Assert.Equal(0, answered);
        Assert.True(windows.Waiting);
        Assert.Equal(["Save to Healdan…"], windows.WaitingWindows.Select(w => w.MenuLine));

        window.Close();

        Assert.Equal(1, answered);
        Assert.False(windows.Waiting);
        return 0;
    });
}
