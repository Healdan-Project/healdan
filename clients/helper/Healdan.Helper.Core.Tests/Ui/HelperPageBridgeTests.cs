// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

using System.Text.Json.Nodes;
using Healdan.Helper.Core.Forms;
using Healdan.Helper.Core.Settings;
using Healdan.Helper.Core.Ui;

namespace Healdan.Helper.Core.Tests.Ui;

/// <summary>
/// The rules every helper page's window shares (helper pages spec §6.1; first the Save page's, helper Save page spec
/// §8.2 and §8.3): which addresses the web view may load, what the helper sends the page, and which of the page's
/// messages it acts on. They're tried through the Save page, whose own rules <see cref="SavePageTests"/> covers. The
/// page is untrusted input.
/// </summary>
public sealed class HelperPageBridgeTests
{
    private static readonly Uri Server = new("https://healdan.test");
    private static readonly Uri SavePageAddress = new("https://healdan.test/helper/save");

    private static readonly SaveNewRequest Request = new("LibreOffice", "Lease", ["odt", "docx"], null, null);

    private static readonly HelperPaths Paths = HelperPaths.For(Path.Combine(Path.GetTempPath(), "healdan-save-page"));

    private static readonly SavePage Page = new(Request, Paths);

    private const string GoodSave = """
        {"type":"save","folderId":12,"name":"Lease agreement","format":"odt","properties":{"Client":"Acme","Year":2026}}
        """;

    private static HelperPageBridge.Message? Read(string text, Uri? address = null) =>
        HelperPageBridge.Read(text, address ?? SavePageAddress, Server, Page);

    /// <summary>The answer to <paramref name="text"/>, checked to serialise, as the window and the route write it out.</summary>
    private static JsonObject Answer(string text, Uri? address = null)
    {
        var answer = Assert.IsType<HelperPageBridge.Answer>(Read(text, address)).Value;
        JsonNode.Parse(answer.ToJsonString());
        return answer;
    }

    // --- where the message came from ---------------------------------------------------------------------------------

    [Theory]
    [InlineData("https://healdan.test/app/")]
    [InlineData("https://healdan.test/signin/")]
    [InlineData("https://healdan.test/api/v1/auth/handover/hd_handover_x")]
    [InlineData("https://evil.test/helper/save")]
    [InlineData("http://healdan.test/helper/save")]
    [InlineData("https://healdan.test:8443/helper/save")]
    [InlineData("https://healdan.test.evil.test/helper/save")]
    [InlineData("https://healdan.test/app/helper/save")]
    [InlineData("https://healdan.test/helper/../app/")]
    [InlineData("https://healdan.test/helper/%2E%2E/app/")]
    [InlineData("https://healdan.test/Helper/save")]
    [InlineData("https://healdan.test/helper")]
    [InlineData("https://healdan.test/helper/open")]
    [InlineData("https://healdan.test/helper/properties")]
    [InlineData("https://healdan.test/helper/x")]
    [InlineData("https://healdan.test/helper/save/x")]
    public void AMessageFromAnotherPageIsIgnored(string address)
    {
        Assert.Null(Read(GoodSave, new Uri(address)));
        Assert.Null(Read("""{"type":"cancel"}""", new Uri(address)));
        Assert.Null(Read("""{"type":"ready","version":1}""", new Uri(address)));
    }

    [Fact]
    public void AMessageWithNoAddressIsIgnored() =>
        Assert.Null(HelperPageBridge.Read(GoodSave, null, Server, Page));

    // --- text that isn't a message -----------------------------------------------------------------------------------

    public static TheoryData<string> NotMessages() => new()
    {
        "not json",
        "",
        "[]",
        "null",
        "12",
        "\"save\"",
        """{"type":"nonsense"}""",
        """{"type":"SAVE","folderId":12,"name":"Lease","format":"odt","properties":{}}""",
        """{"type":5}""",
        """{"version":1}""",
        "{\"type\":\"ready",
        """{"type":"save","folderId":12,"name":"Lease","format":"odt","properties":{},"properties":[]}""",
        """{"type":"cancel","type":"save"}""",
        new string('[', 10_000) + new string(']', 10_000),
        "\ud800",
        new string('a', 2 * 1024 * 1024),
    };

    [Theory]
    [MemberData(nameof(NotMessages))]
    public void TextThatIsntAMessageIsIgnored(string text) => Assert.Null(Read(text));

    [Fact]
    public void LongTextIsRefusedEvenWhenItIsAGoodMessage()
    {
        var padded = "{\"type\":\"cancel\",\"pad\":\"" + new string('a', 1024 * 1024) + "\"}";
        Assert.Null(Read(padded));
    }

    /// <summary>
    /// A lone surrogate written as a JSON escape (the six characters <c>\ud800</c>), which the JSON reader takes and
    /// only unescaping refuses: in the type, the name, a property's value or a property's name.
    /// </summary>
    public static TheoryData<string> EscapedLoneSurrogates() => new()
    {
        """{"type":"\ud800"}""",
        """{"type":"\udc00"}""",
        """{"type":"save","folderId":12,"name":"Lease\ud800","format":"odt","properties":{}}""",
        """{"type":"save","folderId":12,"name":"\udc00","format":"odt","properties":{}}""",
        """{"type":"save","folderId":12,"name":"Lease","format":"odt\ud800","properties":{}}""",
        """{"type":"save","folderId":12,"name":"Lease","format":"odt","properties":{"Client":"Acme\ud800"}}""",
        """{"type":"save","folderId":12,"name":"Lease","format":"odt","properties":{"Client\udc00":"Acme"}}""",
        """{"type":"save","folderId":12,"name":"Lease","format":"odt","properties":{"Parties":[{"name":"\ud800"}]}}""",
        """{"type\ud800":"cancel","type":"cancel"}""",
        """{"type":"cancel","\udc00":1}""",
    };

    [Theory]
    [MemberData(nameof(EscapedLoneSurrogates))]
    public void AnEscapedLoneSurrogateIsIgnored(string text) => Assert.Null(Read(text));

    // --- ready, local and cancel -------------------------------------------------------------------------------------

    [Fact]
    public void ReadyLocalAndCancelGiveTheirMessages()
    {
        Assert.IsType<HelperPageBridge.Ready>(Read("""{"type":"ready","version":1}"""));
        Assert.True(JsonNode.DeepEquals(WindowAnswers.Local(), Answer("""{"type":"local"}""")));
        Assert.True(JsonNode.DeepEquals(WindowAnswers.Cancel(), Answer("""{"type":"cancel"}""")));
    }

    [Fact]
    public void AnExtraFieldInLocalOrCancelIsNotCopied()
    {
        Assert.True(JsonNode.DeepEquals(WindowAnswers.Local(), Answer("""{"type":"local","tempPath":"/x","action":"save"}""")));
        Assert.True(JsonNode.DeepEquals(WindowAnswers.Cancel(), Answer("""{"type":"cancel","folderId":1}""")));
    }

    [Fact]
    public void TheFallbackAnswerSaysSo()
    {
        Assert.Equal("""{"action":"fallback"}""", HelperPageBridge.Fallback().ToJsonString());
        Assert.NotSame(HelperPageBridge.Fallback(), HelperPageBridge.Fallback()); // each can go into a node of its own
    }

    [Theory]
    [InlineData("""{"type":"ready"}""")]
    [InlineData("""{"type":"ready","version":2}""")]
    [InlineData("""{"type":"ready","version":"one"}""")]
    public void ReadyIsTakenWhateverItsVersion(string text) => // the brief reads no version; the page sends 1
        Assert.IsType<HelperPageBridge.Ready>(Read(text));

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

    // --- navigation --------------------------------------------------------------------------------------------------

    [Theory]
    [InlineData("https://healdan.test/helper/save", true)]
    [InlineData("https://healdan.test/helper/save?x=1#y", true)]
    [InlineData("https://HEALDAN.test:443/helper/save", true)]
    [InlineData("https://healdan.test/api/v1/auth/handover/x", true)]
    [InlineData("https://healdan.test/api/v1/auth/handover/hd_handover_abc?to=%2Fhelper%2Fsave", true)]
    [InlineData("https://healdan.test/app/", false)]
    [InlineData("https://healdan.test/signin/", false)]
    [InlineData("https://healdan.test/admin/", false)]
    [InlineData("https://healdan.test/", false)]
    [InlineData("https://healdan.test/api/v1/me", false)]
    [InlineData("https://healdan.test/api/v1/auth/handover", false)]
    [InlineData("https://healdan.test/helper/../app/", false)]
    [InlineData("https://healdan.test/helper/%2e%2e/app/", false)]
    [InlineData("https://healdan.test/helper%2f..%2fapp", false)]
    [InlineData("https://healdan.test/app/helper/save", false)]
    [InlineData("https://evil.test/helper/save", false)]
    [InlineData("https://healdan.test.evil.test/helper/", false)]
    [InlineData("https://healdan.test@evil.test/helper/", false)] // user info: the host is evil.test
    [InlineData("https://healdan.test./helper/save", false)] // a trailing dot is another host name to .NET
    // .NET leaves %2F encoded, so "..%2fapp" is one segment under /helper/, not a climb out of it; it isn't the page's path
    [InlineData("https://healdan.test/helper/..%2fapp", false)]
    [InlineData("https://healdan.test/helper/open", false)]
    [InlineData("https://healdan.test/helper/properties", false)]
    [InlineData("https://healdan.test/helper/save/", true)]
    [InlineData("https://healdan.test/helper/save/x", false)]
    [InlineData("https://healdan.test:8443/helper/save", false)]
    [InlineData("http://healdan.test/helper/save", false)]
    [InlineData("about:blank", false)]
    [InlineData("file:///helper/save", false)]
    [InlineData("javascript:alert(1)", false)]
    public void TheWebViewLoadsOnlyItsOwnPageAndTheHandover(string address, bool allowed) =>
        Assert.Equal(allowed, HelperPageBridge.MayNavigate(new Uri(address), Server, Page));

    [Fact]
    public void HostsAreComparedInTheirAsciiForm()
    {
        var server = new Uri("https://b\u00fccher.test");

        Assert.True(HelperPageBridge.MayNavigate(new Uri("https://xn--bcher-kva.test/helper/save"), server, Page));
        Assert.True(HelperPageBridge.OnPage(new Uri("https://B\u00dcCHER.test/helper/save"), server, Page));
        Assert.False(HelperPageBridge.OnPage(new Uri("https://bucher.test/helper/save"), server, Page));
    }

    [Fact]
    public void ALocalServerOverHttpKeepsItsOwnSchemeAndPort()
    {
        var local = new Uri("http://localhost:8080");

        Assert.True(HelperPageBridge.MayNavigate(new Uri("http://localhost:8080/helper/save"), local, Page));
        Assert.True(HelperPageBridge.OnPage(new Uri("http://localhost:8080/helper/save"), local, Page));
        Assert.False(HelperPageBridge.MayNavigate(new Uri("https://localhost:8080/helper/save"), local, Page));
        Assert.False(HelperPageBridge.MayNavigate(new Uri("http://localhost/helper/save"), local, Page));
        Assert.False(HelperPageBridge.OnPage(new Uri("http://localhost:9090/helper/save"), local, Page));
    }

    [Fact]
    public void AServerUnderABasePathHasItsPageUnderIt()
    {
        var server = new Uri("https://healdan.test/base/");
        var underBase = new Uri("https://healdan.test/base/helper/save");
        var atRoot = new Uri("https://healdan.test/helper/save");

        Assert.True(HelperPageBridge.OnPage(underBase, server, Page));
        Assert.True(HelperPageBridge.MayNavigate(underBase, server, Page));
        Assert.True(HelperPageBridge.Landed(true, underBase, server, Page));
        Assert.IsType<HelperPageBridge.Ready>(HelperPageBridge.Read("""{"type":"ready","version":1}""", underBase, server, Page));

        Assert.False(HelperPageBridge.OnPage(atRoot, server, Page));
        Assert.False(HelperPageBridge.MayNavigate(atRoot, server, Page));
        Assert.False(HelperPageBridge.Landed(true, atRoot, server, Page));
        Assert.Null(HelperPageBridge.Read("""{"type":"ready","version":1}""", atRoot, server, Page));

        var handover = HelperPageBridge.HandoverAddress(server, "c", Page);
        Assert.Equal("https://healdan.test/base/api/v1/auth/handover/c?to=%2Fhelper%2Fsave", handover.AbsoluteUri);
        Assert.True(HelperPageBridge.MayNavigate(handover, server, Page));
        Assert.False(HelperPageBridge.MayNavigate(new Uri("https://healdan.test/api/v1/auth/handover/c?to=%2Fhelper%2Fsave"), server, Page));
    }

    [Theory]
    [InlineData("https://healdan.test/helper/save", true)]
    [InlineData("https://healdan.test:443/helper/save/", true)]
    [InlineData("https://healdan.test/helper/save?x=1#y", true)]
    [InlineData("https://healdan.test/helper/open", false)]
    [InlineData("https://healdan.test/helper/x", false)]
    [InlineData("https://healdan.test/helper/", false)]
    [InlineData("https://healdan.test/api/v1/auth/handover/x", false)]
    [InlineData("https://healdan.test/app/", false)]
    public void OnlyThePagesOwnPathIsThePage(string address, bool on) =>
        Assert.Equal(on, HelperPageBridge.OnPage(new Uri(address), Server, Page));

    [Fact]
    public void NoAddressIsNotThePage() => Assert.False(HelperPageBridge.OnPage(null, Server, Page));

    // --- once the page is ready ---------------------------------------------------------------------------------------

    [Theory]
    [InlineData("https://healdan.test/helper/save#folders", true)] // an anchor of the same page
    [InlineData("https://healdan.test/helper/save", false)] // a reload, which would end the page's session
    [InlineData("https://healdan.test/helper/save?x=1#folders", false)]
    [InlineData("https://healdan.test/helper/other#folders", false)]
    [InlineData("https://healdan.test/api/v1/auth/handover/x", false)]
    [InlineData("https://evil.test/helper/save#folders", false)]
    public void OnceReadyTheWebViewStaysOnItsPage(string address, bool allowed) =>
        Assert.Equal(allowed, HelperPageBridge.MayNavigateOnceReady(new Uri(address), SavePageAddress));

    [Fact]
    public void OnceReadyAReloadAtAnAnchorOrWithNoPageIsRefused()
    {
        var atAnchor = new Uri("https://healdan.test/helper/save#folders");
        Assert.False(HelperPageBridge.MayNavigateOnceReady(atAnchor, atAnchor));
        Assert.False(HelperPageBridge.MayNavigateOnceReady(atAnchor, null));
    }

    [Fact]
    public void TheSessionsEndIsADeleteOfTheServersSessionWaitedFor()
    {
        var script = HelperPageBridge.EndSessionScript(new Uri("https://healdan.test/base/"));

        Assert.Contains("x.open('DELETE',\"https://healdan.test/base/api/v1/session\",false)", script, StringComparison.Ordinal);
        Assert.Contains("'X-Healdan-Client','web'", script, StringComparison.Ordinal);
        Assert.DoesNotContain("hd_", script, StringComparison.Ordinal);
        Assert.Equal(TimeSpan.FromSeconds(2), HelperPageBridge.SessionEndTimeout);
    }

    [Fact]
    public void AWindowOpensOneLinkInTheBrowser() => Assert.Equal(1, HelperPageBridge.BrowserOpensPerWindow);

    // --- the handover's address --------------------------------------------------------------------------------------

    [Fact]
    public void TheHandoverAddressCarriesTheCodeAndThePage()
    {
        var address = HelperPageBridge.HandoverAddress(Server, "hd_handover_abc-_123", Page);

        Assert.Equal("https://healdan.test/api/v1/auth/handover/hd_handover_abc-_123?to=%2Fhelper%2Fsave", address.AbsoluteUri);
        Assert.True(HelperPageBridge.MayNavigate(address, Server, Page));
        Assert.False(HelperPageBridge.OnPage(address, Server, Page));
    }

    [Fact]
    public void TheHandoverAddressEscapesTheCode()
    {
        var address = HelperPageBridge.HandoverAddress(Server, "a/../../app?x#y", Page);

        Assert.Equal("https://healdan.test/api/v1/auth/handover/a%2F..%2F..%2Fapp%3Fx%23y?to=%2Fhelper%2Fsave", address.AbsoluteUri);
    }

    [Theory]
    [InlineData(".")]
    [InlineData("..")]
    [InlineData("")]
    public void ACodeThatWouldVanishAsASegmentIsRefused(string code) =>
        Assert.Throws<ArgumentException>(() => HelperPageBridge.HandoverAddress(Server, code, Page));

    [Fact]
    public void ACodeWithDotsInsideStaysOneSegment() =>
        Assert.Equal("https://healdan.test/api/v1/auth/handover/...?to=%2Fhelper%2Fsave",
            HelperPageBridge.HandoverAddress(Server, "...", Page).AbsoluteUri);

    [Fact]
    public void TheHandoverAddressIgnoresASlashAfterTheServer() =>
        Assert.Equal("https://healdan.test/api/v1/auth/handover/c?to=%2Fhelper%2Fsave",
            HelperPageBridge.HandoverAddress(new Uri("https://healdan.test/"), "c", Page).AbsoluteUri);

    // --- the setting -------------------------------------------------------------------------------------------------

    [Theory]
    [InlineData(true, true, true)]
    [InlineData(true, false, false)]
    [InlineData(false, true, false)]
    [InlineData(false, false, false)]
    public void ThePageIsWantedOnlyWithTheSettingOnAMac(bool setting, bool macOS, bool wanted) =>
        Assert.Equal(wanted, HelperPageBridge.Wanted(new HelperSettings { ServerPages = setting }, macOS));

    // --- the window's choices ----------------------------------------------------------------------------------------

    [Fact]
    public void OnlyTheFallbackAnswerIsAFallback()
    {
        Assert.True(HelperPageBridge.IsFallback(HelperPageBridge.Fallback()));
        Assert.False(HelperPageBridge.IsFallback(WindowAnswers.Cancel()));
        Assert.False(HelperPageBridge.IsFallback(WindowAnswers.Local()));
        Assert.False(HelperPageBridge.IsFallback(Answer(GoodSave)));
        Assert.False(HelperPageBridge.IsFallback(new JsonObject()));
        Assert.False(HelperPageBridge.IsFallback(new JsonObject { ["action"] = 1 }));
        Assert.False(HelperPageBridge.IsFallback(new JsonObject { ["action"] = "FALLBACK" }));
    }

    [Theory]
    [InlineData("https://example.test/help", true)]
    [InlineData("http://example.test/", true)]
    [InlineData("https://docs.healdan.test/", true)] // another host
    [InlineData("https://healdan.test./api/v1/auth/handover/abc", false)] // the same host, written with its root's dot
    [InlineData("https://HEALDAN.TEST./app/", false)]
    // Nothing on the server's own host, whatever its scheme or port: a redirect there could hand the browser a code.
    [InlineData("https://healdan.test/app/", false)]
    [InlineData("https://healdan.test:8443/helper/save", false)]
    [InlineData("http://healdan.test/api/v1/auth/handover/abc?to=%2Fhelper%2Fsave", false)]
    [InlineData("https://healdan.test:8443/api/v1/auth/handover/abc", false)]
    [InlineData("https://HEALDAN.test/signin/", false)]
    [InlineData("https://healdan.test/helper/save", false)] // it stays in the web view
    [InlineData("https://healdan.test/api/v1/auth/handover/abc?to=%2Fhelper%2Fsave", false)]
    [InlineData("mailto:someone@example.test", false)]
    [InlineData("file:///etc/passwd", false)]
    [InlineData("javascript:alert(1)", false)]
    [InlineData("about:blank", false)]
    [InlineData("data:text/html,hello", false)]
    [InlineData("healdan:open?doc=1", false)]
    public void OnlyAWebAddressOffThePagesOpensInTheBrowser(string address, bool opens) =>
        Assert.Equal(opens, HelperPageBridge.OpensInBrowser(new Uri(address), Server));

    [Theory]
    [InlineData(true, "https://healdan.test/helper/save", true)]
    [InlineData(false, "https://healdan.test/helper/save", false)]
    [InlineData(true, "https://healdan.test/api/v1/auth/handover/abc?to=%2Fhelper%2Fsave", false)] // the redeem's 410: no redirect
    [InlineData(true, "https://example.test/helper/save", false)]
    [InlineData(true, "about:blank", false)]
    public void ALoadHasLandedOnlyWhenItEndsOnThePages(bool success, string address, bool landed) =>
        Assert.Equal(landed, HelperPageBridge.Landed(success, new Uri(address), Server, Page));

    [Theory]
    [InlineData("fallback", true, true)]
    [InlineData("save", true, false)]
    [InlineData("local", true, false)]
    [InlineData("cancel", true, false)]
    [InlineData("cancel", false, true)] // a page window that never opened answers Cancel: the native window opens instead
    [InlineData("fallback", false, true)]
    public void TheNativeWindowFollowsAFallbackOrAPageThatNeverOpened(string action, bool opened, bool native) =>
        Assert.Equal(native, HelperPageBridge.NativeWindowNext(new JsonObject { ["action"] = action }, opened));

    [Fact]
    public void TheServersHostWithItsRootsDotNeverOpensEither() =>
        Assert.False(HelperPageBridge.OpensInBrowser(new Uri("https://healdan.test/app/"), new Uri("https://healdan.test.")));

    [Theory]
    [InlineData("""{"type":"save","folderId":12,"name":"Leases/2026","format":"odt","properties":{}}""")] // the name rule
    [InlineData("""{"type":"save","folderId":12,"name":"Lease","format":"pdf","properties":{}}""")] // a format not offered
    [InlineData("""{"type":"save"}""")]
    public void ASaveTheHelperRefusesGivesWayToTheNativeWindow(string text) =>
        Assert.True(HelperPageBridge.GivesWay(Read(text), text, Page));

    [Theory]
    [InlineData(GoodSave)] // taken: it's the answer
    [InlineData("""{"type":"cancel"}""")]
    [InlineData("""{"type":"ready","version":1}""")]
    [InlineData("""{"type":"bogus"}""")]
    [InlineData("""{"type":1}""")]
    [InlineData("not json")]
    [InlineData("")]
    public void AnyOtherMessageDoesntGiveWay(string text) =>
        Assert.False(HelperPageBridge.GivesWay(Read(text), text, Page));

    [Fact]
    public void AMessageFromAnotherPageDoesntGiveWayUnlessItIsASave()
    {
        var elsewhere = new Uri("https://healdan.test/app/");
        Assert.False(HelperPageBridge.GivesWay(Read("""{"type":"cancel"}""", elsewhere), """{"type":"cancel"}""", Page));
        Assert.True(HelperPageBridge.GivesWay(Read(GoodSave, elsewhere), GoodSave, Page));
    }

    [Theory]
    [InlineData("""{"type":"local","x":"\ud800"}""")] // refused by the reading, as the page has answered
    public void ALocalTheHelperRefusesGivesWayToo(string text)
    {
        Assert.Null(Read(text));
        Assert.True(HelperPageBridge.GivesWay(Read(text), text, Page));
        var elsewhere = new Uri("https://healdan.test/app/");
        Assert.True(HelperPageBridge.GivesWay(Read("""{"type":"local"}""", elsewhere), """{"type":"local"}""", Page));
    }

    [Fact]
    public void APageWhoseReaderThrowsHasItsAnswerRefusedAndGivesWay()
    {
        var page = new ThrowingPage();
        const string text = """{"type":"open","version":"99999999999999999999"}""";

        Assert.Null(HelperPageBridge.Read(text, new Uri("https://healdan.test/helper/open"), Server, page));
        Assert.True(HelperPageBridge.GivesWay(null, text, page));
    }

    /// <summary>A page whose reader throws what the bridge doesn't expect, as a parse of a number too big might.</summary>
    private sealed class ThrowingPage : IHelperPage
    {
        public string Path => "/helper/open";
        public string Name => "Open";
        public string Title => "Open from Healdan";
        public double Width => 400;
        public double Height => 400;
        public double MinWidth => 300;
        public double MinHeight => 300;
        public string RequestMessage() => """{"type":"request"}""";
        public bool IsAnswerType(string type) => type == "open";
        public HelperPageBridge.Answer? ReadAnswer(string type, JsonObject message) => throw new OverflowException("too big");
    }

    [Fact]
    public void ALoadWithNoAddressHasntLanded() => Assert.False(HelperPageBridge.Landed(true, null, Server, Page));

    [Fact]
    public void TheRequestScriptHandsThePageTheMessageAsOneStringLiteral()
    {
        var script = HelperPageBridge.RequestScript(Page);

        Assert.StartsWith("window.healdanHelper.receive(\"", script, StringComparison.Ordinal);
        Assert.EndsWith("\")", script, StringComparison.Ordinal);
        var literal = script["window.healdanHelper.receive(".Length..^1];
        Assert.Equal(Page.RequestMessage(), JsonNode.Parse(literal)!.GetValue<string>());
    }

    [Theory]
    [InlineData("\"); alert(1); (\"")]
    [InlineData("</script><script>alert(1)</script>")]
    [InlineData("Lease\u2028agreement\u2029")]
    [InlineData("back\\slash' and \"quotes\"")]
    [InlineData("R\u00e9sum\u00e9 \ud83d\ude00")]
    public void ANameCantBreakOutOfTheRequestScript(string name)
    {
        var request = new SaveNewRequest("LibreOffice", name, ["odt"], null, null);

        var page = new SavePage(request, Paths);

        var script = HelperPageBridge.RequestScript(page);

        var literal = script["window.healdanHelper.receive(".Length..^1];
        Assert.Equal(page.RequestMessage(), JsonNode.Parse(literal)!.GetValue<string>());
        Assert.Equal(name, (string?)JsonNode.Parse(JsonNode.Parse(literal)!.GetValue<string>())!["name"]);
        // Nothing in it ends the literal or the script, and nothing JavaScript once read as a line's end.
        Assert.DoesNotContain("\");", literal[1..^1], StringComparison.Ordinal);
        Assert.DoesNotContain("<", script, StringComparison.Ordinal);
        Assert.DoesNotContain('\u2028', script);
        Assert.DoesNotContain('\u2029', script);
        Assert.Equal(1, script.Count(c => c == ')') - literal.Count(c => c == ')'));
    }

    [Fact]
    public void ThePagesTimeAndTheHandoversAreFiveSeconds()
    {
        Assert.Equal(TimeSpan.FromSeconds(5), HelperPageBridge.PageTimeout);
        Assert.Equal(TimeSpan.FromSeconds(5), HelperPageBridge.HandoverTimeout);
    }
}
