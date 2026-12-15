// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

using System.Net;
using System.Net.Sockets;
using Healdan.Helper.Core.Api;
using Healdan.Helper.Core.Forms;
using Healdan.Helper.Core.Logging;
using Healdan.Helper.Core.Tests.Api;
using Healdan.Helper.Core.Ui;

namespace Healdan.Helper.Core.Tests.Ui;

/// <summary>
/// The handover a helper page opens with (helper Save page spec §8.1): any failure, an older server's <c>404</c>, a
/// server that isn't there or doesn't answer in time, or a code the page's address can't carry, is a line in the log and
/// no handover, so the native Save window opens as before.
/// </summary>
public sealed class HelperPageHandoverTests : IDisposable
{
    private readonly string _dir = Directory.CreateTempSubdirectory("healdan-handover-").FullName;
    private readonly FakeHandler _handler = new();
    private readonly HelperLog _log;
    private static readonly SavePage Page = new(new SaveNewRequest("LibreOffice", "Lease", ["odt"], null, null),
        HelperPaths.For(Path.Combine(Path.GetTempPath(), "healdan-save-page")));

    public HelperPageHandoverTests() => _log = new HelperLog(Path.Combine(_dir, "helper.log"));

    public void Dispose() => TempFolder.Delete(_dir);

    private HealdanApi Api(HttpMessageHandler? handler = null) =>
        new(new Uri("https://healdan.test"), handler ?? _handler) { Token = "hd_device_token" };

    private string[] LogLines() => File.Exists(_log.Path) ? File.ReadAllLines(_log.Path) : [];

    /// <summary>The one line the failure wrote, which never holds the device's token.</summary>
    private string TheReason()
    {
        var line = Assert.Single(LogLines());
        Assert.Contains(" WARN Save page not used: ", line, StringComparison.Ordinal);
        Assert.DoesNotContain("hd_device_token", line, StringComparison.Ordinal);
        return line;
    }

    [Fact]
    public async Task AGoodHandoverIsUsedAndNothingIsLogged()
    {
        _handler.Enqueue(HttpStatusCode.Created, """{"code":"hd_handover_abc","expiresIn":60}""");

        var handover = await HelperPageBridge.HandOverAsync(Api(), Page, _log);

        Assert.Equal(new Handover("hd_handover_abc", 60), handover);
        Assert.Empty(LogLines());
    }

    [Fact]
    public async Task AnOlderServersRefusalIsLoggedAndTheNativeWindowOpens()
    {
        _handler.Enqueue(HttpStatusCode.NotFound, "<html>not found</html>", "text/html");

        Assert.Null(await HelperPageBridge.HandOverAsync(Api(), Page, _log));

        Assert.Contains("the server answered 404", TheReason(), StringComparison.Ordinal);
    }

    [Fact]
    public async Task AServerNothingListensOnIsLoggedAndTheNativeWindowOpens()
    {
        var api = new HealdanApi(new Uri($"http://127.0.0.1:{UnusedPort()}")) { Token = "hd_device_token" };

        Assert.Null(await HelperPageBridge.HandOverAsync(api, Page, _log));

        TheReason();
    }

    [Fact]
    public async Task AServerThatDoesntAnswerInTimeIsLoggedAndTheNativeWindowOpens()
    {
        var started = DateTime.UtcNow;

        Assert.Null(await HelperPageBridge.HandOverAsync(Api(new SilentHandler()), Page, _log, TimeSpan.FromMilliseconds(100)));

        Assert.True(DateTime.UtcNow - started < TimeSpan.FromSeconds(5));
        Assert.Contains("didn't answer within", TheReason(), StringComparison.Ordinal);
    }

    [Theory]
    [InlineData("")]
    [InlineData(".")]
    [InlineData("..")]
    public async Task ACodeThePagesAddressCantCarryIsLoggedAndTheNativeWindowOpens(string code)
    {
        _handler.Enqueue(HttpStatusCode.Created, $$"""{"code":"{{code}}","expiresIn":60}""");

        Assert.Null(await HelperPageBridge.HandOverAsync(Api(), Page, _log));

        Assert.Contains("handover code", TheReason(), StringComparison.Ordinal);
    }

    [Fact]
    public async Task AnAnswerThatIsntAHandoverIsLoggedAndTheNativeWindowOpens()
    {
        _handler.Enqueue(HttpStatusCode.Created, "not json", "text/plain");

        Assert.Null(await HelperPageBridge.HandOverAsync(Api(), Page, _log));

        TheReason();
    }

    private static readonly OpenPage Open = new(fromApp: true, [".docx", ".odt"]);
    private static readonly PropertiesPage Properties = new(1234);

    [Fact]
    public async Task APageTheServerListsIsHandedOver()
    {
        _handler.Enqueue(HttpStatusCode.Created,
            """{"code":"hd_handover_abc","expiresIn":60,"pages":["/helper/save","/helper/open","/helper/properties"]}""");

        var handover = await HelperPageBridge.HandOverAsync(Api(), Open, _log);

        Assert.Equal("hd_handover_abc", handover?.Code);
        Assert.Equal(["/helper/save", "/helper/open", "/helper/properties"], handover!.Pages!);
        Assert.Empty(LogLines());
    }

    // Helper pages spec §6.5: a server without the page opens the native window at once, never its not-found page
    [Fact]
    public async Task APageTheServerDoesntListOpensTheNativeWindowAtOnce()
    {
        _handler.Enqueue(HttpStatusCode.Created, """{"code":"hd_handover_abc","expiresIn":60,"pages":["/helper/save","/helper/open"]}""");

        Assert.Null(await HelperPageBridge.HandOverAsync(Api(), Properties, _log));

        var line = Assert.Single(LogLines());
        Assert.Contains(" WARN Properties page not used: the server has no Properties page", line, StringComparison.Ordinal);
    }

    // A server from before the Open and Properties pages names none: it has the Save page alone
    [Fact]
    public async Task AHandoverThatNamesNoPagesServesTheSavePageAlone()
    {
        _handler.Enqueue(HttpStatusCode.Created, """{"code":"hd_handover_abc","expiresIn":60}""");
        _handler.Enqueue(HttpStatusCode.Created, """{"code":"hd_handover_def","expiresIn":60}""");

        Assert.Equal("hd_handover_abc", (await HelperPageBridge.HandOverAsync(Api(), Page, _log))?.Code);
        Assert.Null(await HelperPageBridge.HandOverAsync(Api(), Open, _log));

        var line = Assert.Single(LogLines());
        Assert.Contains(" WARN Open page not used: the server has no Open page", line, StringComparison.Ordinal);
    }

    // A server built without the helper pages lists none: even Save opens its native window at once
    [Fact]
    public async Task AnEmptyListOfPagesServesNoPageNotEvenSave()
    {
        _handler.Enqueue(HttpStatusCode.Created, """{"code":"hd_handover_abc","expiresIn":60,"pages":[]}""");

        Assert.Null(await HelperPageBridge.HandOverAsync(Api(), Page, _log));

        var line = Assert.Single(LogLines());
        Assert.Contains(" WARN Save page not used: the server has no Save page", line, StringComparison.Ordinal);
    }

    // Every code counts towards the server's limit a minute, so a page the last handover left out asks for none
    [Fact]
    public async Task APageTheLastHandoverLeftOutAsksForNoCode()
    {
        _handler.Enqueue(HttpStatusCode.Created, """{"code":"hd_handover_abc","expiresIn":60}""");
        var api = Api();

        Assert.NotNull(await HelperPageBridge.HandOverAsync(api, Page, _log));
        Assert.Null(await HelperPageBridge.HandOverAsync(api, Open, _log));
        Assert.Null(await HelperPageBridge.HandOverAsync(api, Properties, _log));

        Assert.Single(_handler.Requests);
        Assert.Equal(2, LogLines().Length);
        Assert.EndsWith(" WARN Open page not used: the server has no Open page, as its last handover said", LogLines()[0], StringComparison.Ordinal);
        Assert.EndsWith(" WARN Properties page not used: the server has no Properties page, as its last handover said", LogLines()[1], StringComparison.Ordinal);
    }

    [Fact]
    public async Task AServersPagesAreAskedAgainOnceTheyreOld()
    {
        _handler.Enqueue(HttpStatusCode.Created, """{"code":"hd_handover_abc","expiresIn":60,"pages":["/helper/save","/helper/open"]}""");
        var api = Api();
        api.ServedPages = new ServedPages(["/helper/save"], DateTimeOffset.UtcNow - HelperPageBridge.ServedPagesKept - TimeSpan.FromSeconds(1));

        Assert.Equal("hd_handover_abc", (await HelperPageBridge.HandOverAsync(api, Open, _log))?.Code);
        Assert.Equal(["/helper/save", "/helper/open"], api.ServedPages!.Paths);
    }

    // A listed page still asks each time: the code is good once
    [Fact]
    public async Task APageTheServerListsAsksForACodeEachTime()
    {
        _handler.Enqueue(HttpStatusCode.Created, """{"code":"hd_handover_abc","expiresIn":60,"pages":["/helper/open"]}""");
        _handler.Enqueue(HttpStatusCode.Created, """{"code":"hd_handover_def","expiresIn":60,"pages":["/helper/open"]}""");
        var api = Api();

        Assert.Equal("hd_handover_abc", (await HelperPageBridge.HandOverAsync(api, Open, _log))?.Code);
        Assert.Equal("hd_handover_def", (await HelperPageBridge.HandOverAsync(api, Open, _log))?.Code);
    }

    /// <summary>A loopback port that was free a moment ago, so a connection to it is refused.</summary>
    private static int UnusedPort()
    {
        var listener = new TcpListener(IPAddress.Loopback, 0);
        listener.Start();
        var port = ((IPEndPoint)listener.LocalEndpoint).Port;
        listener.Stop();
        return port;
    }

    private sealed class SilentHandler : HttpMessageHandler
    {
        protected override async Task<HttpResponseMessage> SendAsync(HttpRequestMessage request, CancellationToken ct)
        {
            await Task.Delay(Timeout.Infinite, ct);
            throw new InvalidOperationException("Never reached.");
        }
    }
}
