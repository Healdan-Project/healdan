// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

using System.Text.Json.Nodes;
using Avalonia.Controls;
using Avalonia.Threading;
using Healdan.Helper.Core;
using Healdan.Helper.Core.Api;
using Healdan.Helper.Core.Forms;
using Healdan.Helper.Core.Logging;
using Healdan.Helper.Core.Ui;
using Healdan.Helper.Platform;
using Healdan.Helper.Windows;

namespace Healdan.Helper.Tests.Windows;

/// <summary>
/// How the helper's windows are shown and answered (spec §5.8), with plain windows and without macOS's Dock and focus
/// calls. A window that closes while it's being shown, as one that closes from its <c>Opened</c> does, must
/// still be answered and must not hold links back. A helper page's window and its native one, by kind (helper pages spec
/// §6.5), with fake windows that answer as they open and a fake handover, as no test makes a web view.
/// </summary>
public sealed class AppWindowsTests : IDisposable
{
    private readonly string _dir = Directory.CreateTempSubdirectory("healdan-windows-").FullName;

    private static readonly HealdanApi Api = new(new Uri("https://healdan.test"));

    private static readonly Handover AHandover = new("one-time-code", 60);

    public void Dispose() => Directory.Delete(_dir, true);

    private HelperPaths Paths => HelperPaths.For(_dir);

    /// <summary>The windows, with no Dock or focus calls, and the pages on unless <paramref name="pagesHere"/> says otherwise.</summary>
    private AppWindows Windows(Func<IHelperPage, HealdanApi, Task<Handover?>>? handOver = null,
        Func<IHelperPage, HealdanApi, Handover, IPageWindow>? makePageWindow = null, bool pagesHere = true, WindowPlatform? platform = null,
        Func<OpenChoice, Task>? startOpen = null, Func<bool, HealdanApi, Window>? makeOpen = null)
    {
        var log = new HelperLog(Path.Combine(_dir, "helper.log"));
        return new AppWindows(new Notifier(log), log, Paths)
        {
            Platform = platform ?? WindowPlatform.None,
            PagesHere = pagesHere,
            StartOpenSeam = startOpen,
            MakeOpenWindow = makeOpen,
            HandOver = handOver ?? ((_, _) => throw new InvalidOperationException("No handover was expected")),
            MakePageWindow = makePageWindow ?? ((_, _, _) => throw new InvalidOperationException("No page window was expected"))
        };
    }

    private SavePage ASavePage() => new(new SaveNewRequest("LibreOffice", "Lease", ["odt", "docx"], null, null), Paths);

    private static Task<Handover?> Handing(Handover? handover) => Task.FromResult(handover);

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

    // --- A page's window or its native one, by kind ----------------------------------------------------------------

    [MacFact]
    public Task APagesAnswerIsTheRoutesAnswer() => Headless.RunAsync(async () =>
    {
        var local = WindowAnswers.Local();
        var nativeMade = 0;
        var windows = Windows((_, _) => Handing(AHandover), (_, _, _) => new FakePageWindow(local));

        var answer = await windows.PageOrNativeAsync("save", ASavePage(), Api, () =>
        {
            nativeMade++;
            return new AnsweringWindow(WindowAnswers.Cancel());
        }, w => w.Answer);

        Assert.Same(local, answer);
        Assert.Equal(0, nativeMade);
        Assert.False(windows.Waiting);
        return 0;
    });

    [MacFact]
    public Task AFallbackOpensTheNativeWindowOfTheSameKind() => Headless.RunAsync(async () =>
    {
        var cancel = WindowAnswers.Cancel();
        var (gaveBack, leftDock) = (0, 0);
        var platform = new WindowPlatform(() => { }, inDock => leftDock += inDock ? 0 : 1, () => gaveBack++);
        var handedOver = new List<string>();
        var windows = Windows((page, _) =>
        {
            handedOver.Add(page.Name);
            return Handing(AHandover);
        }, (_, _, _) => new FakePageWindow(HelperPageBridge.Fallback()), platform: platform);

        var answer = await windows.PageOrNativeAsync("save", ASavePage(), Api, () => new AnsweringWindow(cancel), w => w.Answer);

        Assert.Same(cancel, answer);
        Assert.Equal(["Save"], handedOver); // the native window opened with no second handover
        // Held across the switch: the focus and the Dock went once, as the native window closed, not as the page's did
        Assert.Equal(1, gaveBack);
        Assert.Equal(1, leftDock);
        Assert.False(windows.Waiting);
        return 0;
    });

    [MacFact]
    public Task NoHandoverOpensTheNativeWindowAtOnce() => Headless.RunAsync(async () =>
    {
        var cancel = WindowAnswers.Cancel();
        var pageMade = 0;
        var windows = Windows((_, _) => Handing(null), (_, _, _) =>
        {
            pageMade++;
            return new FakePageWindow(WindowAnswers.Local());
        });

        var answer = await windows.PageOrNativeAsync("save", ASavePage(), Api, () => new AnsweringWindow(cancel), w => w.Answer);

        Assert.Same(cancel, answer);
        Assert.Equal(0, pageMade);
        Assert.False(windows.Waiting);
        return 0;
    });

    [MacFact]
    public Task APageWindowThatFailsGivesWayToTheNativeWindow() => Headless.RunAsync(async () =>
    {
        var cancel = WindowAnswers.Cancel();
        var windows = Windows((_, _) => Handing(AHandover), (_, _, _) => throw new InvalidOperationException("no web view"));

        var answer = await windows.PageOrNativeAsync("save", ASavePage(), Api, () => new AnsweringWindow(cancel), w => w.Answer);

        Assert.Same(cancel, answer);
        Assert.Contains(File.ReadLines(Path.Combine(_dir, "helper.log")),
            line => line.Contains("Save page not used: its window failed (InvalidOperationException: no web view)", StringComparison.Ordinal));
        Assert.False(windows.Waiting);
        return 0;
    });

    [MacFact]
    public Task ARequestOfAKindWhosePageIsOnItsWayIsCancelled() => Headless.RunAsync(async () =>
    {
        var saveHandover = new TaskCompletionSource<Handover?>();
        var handedOver = new List<string>();
        var windows = Windows((page, _) =>
        {
            handedOver.Add(page.Name);
            return page.Name == "Save" ? saveHandover.Task : Handing(null);
        });
        var (saved, properties) = (WindowAnswers.Save(1, "Lease", "odt", new JsonObject(), "/tmp/lease.odt"), WindowAnswers.Saved());

        var first = windows.PageOrNativeAsync("save", ASavePage(), Api, () => new AnsweringWindow(saved), w => w.Answer);
        Assert.False(first.IsCompleted);
        Assert.True(windows.Waiting); // links wait for the Save on its way

        var secondMade = 0;
        var second = windows.PageOrNativeAsync("save", ASavePage(), Api, () =>
        {
            secondMade++;
            return new AnsweringWindow(saved);
        }, w => w.Answer);
        Assert.True(second.IsCompletedSuccessfully); // at once
        Assert.Equal("cancel", (string?)(await second)["action"]);
        Assert.Equal(0, secondMade);

        // Another kind's request isn't held back by the Save on its way
        Assert.Same(properties, await windows.PageOrNativeAsync("properties", new FakePage("Properties", "/helper/properties"), Api,
            () => new AnsweringWindow(properties), w => w.Answer));

        saveHandover.SetResult(null);
        Assert.Same(saved, await first);
        Assert.Equal(["Save", "Properties"], handedOver);
        Assert.False(windows.Waiting);
        return 0;
    });

    [MacFact]
    public Task WithTheSettingOffOrOffMacTheNativeWindowOpensWithNoHandover() => Headless.RunAsync(async () =>
    {
        var handOvers = 0;
        Task<Handover?> HandOver(IHelperPage page, HealdanApi api)
        {
            handOvers++;
            return Handing(AHandover);
        }
        var (offAnswer, offMacAnswer) = (WindowAnswers.Cancel(), WindowAnswers.Cancel());

        File.WriteAllText(Paths.Settings, """{ "serverPages": false }""");
        Assert.Same(offAnswer, await Windows(HandOver).PageOrNativeAsync("save", ASavePage(), Api, () => new AnsweringWindow(offAnswer), w => w.Answer));

        File.Delete(Paths.Settings);
        Assert.Same(offMacAnswer, await Windows(HandOver, pagesHere: false)
            .PageOrNativeAsync("save", ASavePage(), Api, () => new AnsweringWindow(offMacAnswer), w => w.Answer));

        Assert.Equal(0, handOvers);
        return 0;
    });

    [MacFact]
    public Task PageAnsweredHearsThePagesAnswerButNotAFallback() => Headless.RunAsync(async () =>
    {
        var local = WindowAnswers.Local();
        var heard = new List<JsonObject>();
        var answer = await Windows((_, _) => Handing(AHandover), (_, _, _) => new FakePageWindow(local))
            .PageOrNativeAsync("save", ASavePage(), Api, () => new AnsweringWindow(WindowAnswers.Cancel()), w => w.Answer, heard.Add);
        Assert.Same(local, answer);
        Assert.Same(local, Assert.Single(heard));

        heard.Clear();
        var cancel = WindowAnswers.Cancel();
        answer = await Windows((_, _) => Handing(AHandover), (_, _, _) => new FakePageWindow(HelperPageBridge.Fallback()))
            .PageOrNativeAsync("save", ASavePage(), Api, () => new AnsweringWindow(cancel), w => w.Answer, heard.Add);
        Assert.Same(cancel, answer);
        Assert.Empty(heard); // nor the native window's answer: that's the native answer's to handle
        return 0;
    });

    [MacFact]
    public Task ARequestOfTheKindDuringTheSwitchToTheNativeWindowIsCancelled() => Headless.RunAsync(async () =>
    {
        var saved = WindowAnswers.Save(1, "Lease", "odt", new JsonObject(), "/tmp/lease.odt");
        var (handOvers, firstAnswered) = (0, false);
        var stillAsking = new TaskCompletionSource<Handover?>();
        Task<JsonObject>? second = null;
        var secondMade = 0;
        AppWindows? windows = null;
        windows = Windows((_, _) =>
        {
            handOvers++;
            return handOvers == 1 ? Handing(AHandover) : firstAnswered ? Handing(null) : stillAsking.Task;
        }, (_, _, _) => new GivingWayWindow(() =>
            // Another Save, run once the page's window has given way and before the native window shows
            second = windows!.PageOrNativeAsync("save", ASavePage(), Api, () =>
            {
                secondMade++;
                return new AnsweringWindow(saved);
            }, w => w.Answer)));

        var first = await windows.PageOrNativeAsync("save", ASavePage(), Api, () => new AnsweringWindow(saved), w => w.Answer);
        firstAnswered = true;
        stillAsking.TrySetResult(null);

        Assert.Same(saved, first); // the first request's native window showed and answered
        Assert.NotNull(second);
        Assert.True(second.IsCompletedSuccessfully); // at once, with no handover of its own
        Assert.Equal("cancel", (string?)(await second)["action"]);
        Assert.Equal(0, secondMade);
        Assert.Equal(1, handOvers);
        Assert.False(windows.Waiting);

        // Once the native window was up the kind was no longer on its way: a Save after it gets its own window
        var later = WindowAnswers.Cancel();
        Assert.Same(later, await windows.PageOrNativeAsync("save", ASavePage(), Api, () => new AnsweringWindow(later), w => w.Answer));
        Assert.Equal(2, handOvers);
        return 0;
    });

    [MacFact]
    public Task ANativeWindowThatThrowsAfterAFallbackLeavesTheKindFree() => Headless.RunAsync(async () =>
    {
        var handOvers = 0;
        var windows = Windows((_, _) => Handing(++handOvers == 1 ? AHandover : null),
            (_, _, _) => new FakePageWindow(HelperPageBridge.Fallback()));

        await Assert.ThrowsAsync<InvalidOperationException>(() => windows.PageOrNativeAsync<AnsweringWindow>("save", ASavePage(), Api,
            () => throw new InvalidOperationException("no native window"), w => w.Answer));
        Assert.False(windows.Waiting);

        // The kind isn't left on its way: the next Save gets its own window
        var later = WindowAnswers.Cancel();
        Assert.Same(later, await windows.PageOrNativeAsync("save", ASavePage(), Api, () => new AnsweringWindow(later), w => w.Answer));
        Assert.Equal(2, handOvers);
        return 0;
    });

    [MacFact]
    public Task ANativeWindowThatFailsToShowAfterAFallbackLeavesTheKindFree() => Headless.RunAsync(async () =>
    {
        var (handOvers, shows) = (0, 0);
        // The second window to join the Dock, the native one after the page's, fails to show
        var platform = new WindowPlatform(() => { }, inDock =>
        {
            if (inDock && ++shows == 2)
                throw new InvalidOperationException("no Dock");
        }, () => { });
        var windows = Windows((_, _) => Handing(++handOvers == 1 ? AHandover : null),
            (_, _, _) => new FakePageWindow(HelperPageBridge.Fallback()), platform: platform);

        var answer = await windows.PageOrNativeAsync("save", ASavePage(), Api, () => new AnsweringWindow(WindowAnswers.Saved()), w => w.Answer);

        Assert.Equal("cancel", (string?)answer["action"]);
        Assert.False(windows.Waiting);
        var later = WindowAnswers.Cancel();
        Assert.Same(later, await windows.PageOrNativeAsync("save", ASavePage(), Api, () => new AnsweringWindow(later), w => w.Answer));
        Assert.Equal(2, handOvers);
        return 0;
    });

    // --- Open and Properties through the same path ----------------------------------------------------------------

    [MacFact]
    public Task AnOpenPagesChoiceIsOpenedAfterItsWindowCloses() => Headless.RunAsync(async () =>
    {
        var started = new List<OpenChoice>();
        var windows = Windows((_, _) => Handing(AHandover), (page, _, _) =>
            {
                // The page took the answer the web page sent, as the bridge does
                var answer = ((OpenPage)page).ReadAnswer("open", JsonNode.Parse("""{"docNumber":54,"version":null,"readOnly":false}""")!.AsObject());
                return new FakePageWindow(answer!.Value);
            }, startOpen: c =>
            {
                started.Add(c);
                return Task.CompletedTask;
            });

        var answer = await windows.OpenAsync(true, Api);

        Assert.Equal("opened", (string?)answer["action"]);
        Assert.Equal(new OpenChoice(54, false, null), Assert.Single(started));
        return 0;
    });

    [MacFact]
    public Task ARefusedOpenGivesWayToTheNativeOpenWindow() => Headless.RunAsync(async () =>
    {
        var started = new List<OpenChoice>();
        var windows = Windows((_, _) => Handing(AHandover), (_, _, _) => new FakePageWindow(HelperPageBridge.Fallback()),
            startOpen: c =>
            {
                started.Add(c);
                return Task.CompletedTask;
            }, makeOpen: (_, _) => new FakeOpenWindow(new OpenChoice(32, true, "1.0")));

        var answer = await windows.OpenAsync(false, Api);

        Assert.Equal("opened", (string?)answer["action"]);
        Assert.Equal(new OpenChoice(32, true, "1.0"), Assert.Single(started)); // once: the page's fallback chose nothing
        return 0;
    });

    [MacFact]
    public Task APagesCancelOrANativeWindowThatChoseNothingStartsNoOpen() => Headless.RunAsync(async () =>
    {
        var started = new List<OpenChoice>();
        Task Start(OpenChoice choice)
        {
            started.Add(choice);
            return Task.CompletedTask;
        }

        var cancel = WindowAnswers.Cancel();
        Assert.Same(cancel, await Windows((_, _) => Handing(AHandover), (_, _, _) => new FakePageWindow(cancel), startOpen: Start)
            .OpenAsync(true, Api));

        var nativeCancel = WindowAnswers.Cancel();
        Assert.Same(nativeCancel, await Windows((_, _) => Handing(AHandover), (_, _, _) => new FakePageWindow(HelperPageBridge.Fallback()),
            startOpen: Start, makeOpen: (_, _) => new FakeOpenWindow(null, nativeCancel)).OpenAsync(true, Api));

        Assert.Empty(started);
        return 0;
    });

    // Only the page's own Open opens: an answer that isn't it opens nothing, whatever the page's Chosen holds
    [MacFact]
    public Task AnOpenPageThatAnsweredAnythingButOpenedStartsNoOpen() => Headless.RunAsync(async () =>
    {
        var started = new List<OpenChoice>();
        var cancel = WindowAnswers.Cancel();
        var windows = Windows((_, _) => Handing(AHandover), (page, _, _) =>
            {
                ((OpenPage)page).ReadAnswer("open", JsonNode.Parse("""{"docNumber":54,"version":null,"readOnly":false}""")!.AsObject());
                return new FakePageWindow(cancel);
            }, startOpen: c =>
            {
                started.Add(c);
                return Task.CompletedTask;
            });

        Assert.Same(cancel, await windows.OpenAsync(true, Api));
        Assert.Empty(started);
        return 0;
    });

    [MacFact]
    public Task APropertiesPagesSavedIsTheRoutesAnswer() => Headless.RunAsync(async () =>
    {
        var saved = WindowAnswers.Saved();
        var pages = new List<string>();
        var windows = Windows((page, _) =>
        {
            pages.Add(page.Path);
            return Handing(AHandover);
        }, (_, _, _) => new FakePageWindow(saved));

        Assert.Same(saved, await windows.PropertiesAsync(32, "Lease", Api));
        Assert.Equal(["/helper/properties"], pages);
        return 0;
    });

    /// <summary>A window the user answers as soon as it's up, after <c>Show</c> has returned, with <see cref="Answer"/>.</summary>
    private class AnsweringWindow : Window
    {
        public AnsweringWindow(JsonObject answer)
        {
            Title = "Answers at Once";
            Answer = answer;
            Opened += (_, _) => Dispatcher.UIThread.Post(Close);
        }

        public JsonObject Answer { get; }
    }

    /// <summary>A page's window, which answers as it opens, as a page that's ready and answered would.</summary>
    private sealed class FakePageWindow(JsonObject answer) : AnsweringWindow(answer), IPageWindow
    {
        public Window Window => this;

        public void Abandon() => Close();
    }

    /// <summary>The native Open window, which has chosen as soon as it's up, or answered <paramref name="answer"/> with no choice.</summary>
    private sealed class FakeOpenWindow(OpenChoice? chosen, JsonObject? answer = null)
        : AnsweringWindow(answer ?? WindowAnswers.Opened()), IOpenWindow
    {
        public OpenChoice? Chosen { get; } = chosen;
    }

    /// <summary>
    /// A page's window that gives way as it opens, and runs <c>afterClosed</c> once the helper has heard it close: its
    /// <c>Opened</c> comes inside <c>Show</c>, after the helper began listening for <c>Closed</c>, so this listener is
    /// called after the helper's, as a request posted meanwhile would run before the helper goes on to the native window.
    /// </summary>
    private sealed class GivingWayWindow : AnsweringWindow, IPageWindow
    {
        public GivingWayWindow(Action afterClosed) : base(HelperPageBridge.Fallback()) =>
            Opened += (_, _) => Closed += (_, _) => afterClosed();

        public Window Window => this;

        public void Abandon() => Close();
    }

    /// <summary>A page of another kind than Save's, which nothing here loads.</summary>
    private sealed record FakePage(string Name, string Path) : IHelperPage
    {
        public string Title => Name;
        public double Width => 400;
        public double Height => 400;
        public double MinWidth => 300;
        public double MinHeight => 300;
        public string RequestMessage() => """{"type":"request"}""";
        public bool IsAnswerType(string type) => false;
        public HelperPageBridge.Answer? ReadAnswer(string type, JsonObject message) => null;
    }
}
