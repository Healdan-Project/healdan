// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

using System.Text.Json.Nodes;
using Healdan.Helper.Core.Forms;
using Healdan.Helper.Core.Settings;
using Healdan.Helper.Core.Ui;

namespace Healdan.Helper.Core.Tests.Ui;

/// <summary>
/// The Save page's bridge (helper Save page spec §8.2 and §8.3): which addresses the web view may load, what the helper
/// sends the page, and which of the page's messages it acts on. The page is untrusted input.
/// </summary>
public sealed class SavePageBridgeTests
{
    private static readonly Uri Server = new("https://healdan.test");
    private static readonly Uri SavePage = new("https://healdan.test/helper/save");

    private static readonly SaveNewRequest Request = new("LibreOffice", "Lease", ["odt", "docx"], null, null);

    private static readonly HelperPaths Paths = HelperPaths.For(Path.Combine(Path.GetTempPath(), "healdan-save-page"));

    private const string GoodSave = """
        {"type":"save","folderId":12,"name":"Lease agreement","format":"odt","properties":{"Client":"Acme","Year":2026}}
        """;

    private static SavePageBridge.Message? Read(string text, Uri? address = null) =>
        SavePageBridge.Read(text, address ?? SavePage, Server, Request, Paths);

    /// <summary>The answer to <paramref name="text"/>, checked to serialise, as the window and the route write it out.</summary>
    private static JsonObject Answer(string text, Uri? address = null)
    {
        var answer = Assert.IsType<SavePageBridge.Answer>(Read(text, address)).Value;
        JsonNode.Parse(answer.ToJsonString());
        return answer;
    }

    // --- save --------------------------------------------------------------------------------------------------------

    [Fact]
    public void AGoodSaveIsAnsweredWithTheHelpersOwnTemporaryPath()
    {
        var answer = Answer(GoodSave);

        Assert.Equal("save", (string?)answer["action"]);
        Assert.Equal(12, (long?)answer["folderId"]);
        Assert.Equal("Lease agreement", (string?)answer["name"]);
        Assert.Equal("odt", (string?)answer["format"]);
        Assert.Equal("Acme", (string?)answer["properties"]!["Client"]);
        Assert.Equal(2026, (int?)answer["properties"]!["Year"]);
        var temp = (string?)answer["tempPath"];
        Assert.NotNull(temp);
        Assert.Equal(Paths.Temp, Path.GetDirectoryName(temp));
        Assert.EndsWith(".odt", temp);
    }

    [Fact]
    public void TheAnswerIsWhatWindowAnswersSaveMakes()
    {
        var answer = Answer(GoodSave);

        var expected = WindowAnswers.Save(12, "Lease agreement", "odt",
            new JsonObject { ["Client"] = "Acme", ["Year"] = 2026 }, (string)answer["tempPath"]!);
        Assert.True(JsonNode.DeepEquals(expected, answer), answer.ToJsonString());
    }

    [Fact]
    public void ANameWithAnOfferedFormatsExtensionIsFiledWithoutIt()
    {
        var answer = Answer(GoodSave.Replace("\"Lease agreement\"", "\"Lease.docx\"", StringComparison.Ordinal));

        Assert.Equal("Lease", (string?)answer["name"]);
        Assert.Equal("odt", (string?)answer["format"]);
    }

    [Fact]
    public void AnExtensionThatIsntOfferedIsPartOfTheName() =>
        Assert.Equal(".pdf", (string?)Answer(GoodSave.Replace("\"Lease agreement\"", "\".pdf\"", StringComparison.Ordinal))["name"]);

    [Fact]
    public void ANameIsTrimmed() =>
        Assert.Equal("Lease", (string?)Answer(GoodSave.Replace("\"Lease agreement\"", "\"  Lease  \"", StringComparison.Ordinal))["name"]);

    [Fact]
    public void ATemporaryPathOrActionThePageSendsIsNotUsed()
    {
        var answer = Answer("""
            {"type":"save","folderId":12,"name":"Lease","format":"docx","properties":{},
             "tempPath":"/Users/someone/.ssh/id_ed25519","action":"local","ticket":"x"}
            """);

        Assert.Equal("save", (string?)answer["action"]);
        Assert.NotEqual("/Users/someone/.ssh/id_ed25519", (string?)answer["tempPath"]);
        Assert.Equal(Paths.Temp, Path.GetDirectoryName((string?)answer["tempPath"]));
        Assert.EndsWith(".docx", (string?)answer["tempPath"]);
        Assert.False(answer.ContainsKey("ticket"));
        Assert.Equal(["action", "folderId", "name", "format", "properties", "tempPath"], answer.Select(p => p.Key));
    }

    [Fact]
    public void ThePropertiesAreTheAnswersOwnCopy()
    {
        var properties = Answer(GoodSave)["properties"]!;

        Assert.IsType<JsonObject>(properties);
        Assert.Null(properties.Parent!.Parent); // the answer's, not the page's message's
    }

    public static TheoryData<string> BadSaves() => new()
    {
        // format
        """{"type":"save","folderId":12,"name":"Lease","format":"pdf","properties":{}}""",
        """{"type":"save","folderId":12,"name":"Lease","format":"ODT","properties":{}}""",
        """{"type":"save","folderId":12,"name":"Lease","properties":{}}""",
        """{"type":"save","folderId":12,"name":"Lease","format":7,"properties":{}}""",
        // folderId
        """{"type":"save","folderId":"12","name":"Lease","format":"odt","properties":{}}""",
        """{"type":"save","folderId":1.5,"name":"Lease","format":"odt","properties":{}}""",
        """{"type":"save","name":"Lease","format":"odt","properties":{}}""",
        """{"type":"save","folderId":null,"name":"Lease","format":"odt","properties":{}}""",
        """{"type":"save","folderId":0,"name":"Lease","format":"odt","properties":{}}""",
        """{"type":"save","folderId":-1,"name":"Lease","format":"odt","properties":{}}""",
        // 1e2 is whole in value, but JsonNumbers.Whole reads only a number written as an integer, as the page's are
        """{"type":"save","folderId":1e2,"name":"Lease","format":"odt","properties":{}}""",
        """{"type":"save","folderId":99999999999999999999,"name":"Lease","format":"odt","properties":{}}""",
        // name
        """{"type":"save","folderId":12,"name":"","format":"odt","properties":{}}""",
        """{"type":"save","folderId":12,"name":"   ","format":"odt","properties":{}}""",
        """{"type":"save","folderId":12,"name":".docx","format":"odt","properties":{}}""",
        """{"type":"save","folderId":12,"name":" .ODT ","format":"odt","properties":{}}""",
        // what the native window's DocumentNames.Problem refuses
        """{"type":"save","folderId":12,"name":"Leases/2026","format":"odt","properties":{}}""",
        """{"type":"save","folderId":12,"name":"Leases\\2026","format":"odt","properties":{}}""",
        """{"type":"save","folderId":12,"name":"Lease\u0007","format":"odt","properties":{}}""",
        """{"type":"save","folderId":12,"name":"Lease\nagreement","format":"odt","properties":{}}""",
        GoodSave.Replace("\"Lease agreement\"", $"\"{new string('a', 252)}\"", StringComparison.Ordinal), // 256 with ".odt"
        """{"type":"save","folderId":12,"format":"odt","properties":{}}""",
        """{"type":"save","folderId":12,"name":5,"format":"odt","properties":{}}""",
        // properties
        """{"type":"save","folderId":12,"name":"Lease","format":"odt","properties":[]}""",
        """{"type":"save","folderId":12,"name":"Lease","format":"odt","properties":null}""",
        """{"type":"save","folderId":12,"name":"Lease","format":"odt"}""",
    };

    [Theory]
    [MemberData(nameof(BadSaves))]
    public void ABadSaveIsIgnored(string text) => Assert.Null(Read(text));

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
    public void AMessageFromAnotherPageIsIgnored(string address)
    {
        Assert.Null(Read(GoodSave, new Uri(address)));
        Assert.Null(Read("""{"type":"cancel"}""", new Uri(address)));
        Assert.Null(Read("""{"type":"ready","version":1}""", new Uri(address)));
    }

    [Fact]
    public void AMessageWithNoAddressIsIgnored() =>
        Assert.Null(SavePageBridge.Read(GoodSave, null, Server, Request, Paths));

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

    [Fact]
    public void EscapedTextThatIsWholeIsRead()
    {
        var answer = Answer("""
            {"type":"save","folderId":12,"name":"L\u00e9ase \ud83d\ude00","format":"odt","properties":{"Cli\u00e9nt":"Acme \ud83d\ude00"}}
            """);

        Assert.Equal("L\u00e9ase \U0001F600", (string?)answer["name"]);
        Assert.Equal("Acme \U0001F600", (string?)answer["properties"]!["Cli\u00e9nt"]);
        Assert.Contains("Acme", answer.ToJsonString(), StringComparison.Ordinal);
    }

    // --- ready, local and cancel -------------------------------------------------------------------------------------

    [Fact]
    public void ReadyLocalAndCancelGiveTheirMessages()
    {
        Assert.IsType<SavePageBridge.Ready>(Read("""{"type":"ready","version":1}"""));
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
        Assert.Equal("""{"action":"fallback"}""", SavePageBridge.Fallback().ToJsonString());
        Assert.NotSame(SavePageBridge.Fallback(), SavePageBridge.Fallback()); // each can go into a node of its own
    }

    [Fact]
    public void TheLongestNameTheNativeWindowTakesIsTaken()
    {
        var longest = new string('a', 251); // with ".odt", the API's 255
        Assert.Equal(longest, (string?)Answer(GoodSave.Replace("\"Lease agreement\"", $"\"{longest}\"", StringComparison.Ordinal))["name"]);
    }

    [Fact]
    public void ABigFolderIdIsTaken() =>
        Assert.Equal(long.MaxValue, (long?)Answer(GoodSave.Replace("12", long.MaxValue.ToString(), StringComparison.Ordinal))["folderId"]);

    [Theory]
    [InlineData("""{"type":"ready"}""")]
    [InlineData("""{"type":"ready","version":2}""")]
    [InlineData("""{"type":"ready","version":"one"}""")]
    public void ReadyIsTakenWhateverItsVersion(string text) => // the brief reads no version; the page sends 1
        Assert.IsType<SavePageBridge.Ready>(Read(text));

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
    // .NET leaves %2F encoded, so "..%2fapp" is one segment under /helper/, not a climb out of it; the server decides
    // what that path is, and HelperPagesServlet serves only its own pages there
    [InlineData("https://healdan.test/helper/..%2fapp", true)]
    [InlineData("https://healdan.test:8443/helper/save", false)]
    [InlineData("http://healdan.test/helper/save", false)]
    [InlineData("about:blank", false)]
    [InlineData("file:///helper/save", false)]
    [InlineData("javascript:alert(1)", false)]
    public void TheWebViewStaysOnTheServersHelperPages(string address, bool allowed) =>
        Assert.Equal(allowed, SavePageBridge.MayNavigate(new Uri(address), Server));

    [Fact]
    public void HostsAreComparedInTheirAsciiForm()
    {
        var server = new Uri("https://b\u00fccher.test");

        Assert.True(SavePageBridge.MayNavigate(new Uri("https://xn--bcher-kva.test/helper/save"), server));
        Assert.True(SavePageBridge.OnPage(new Uri("https://B\u00dcCHER.test/helper/save"), server));
        Assert.False(SavePageBridge.OnPage(new Uri("https://bucher.test/helper/save"), server));
    }

    [Fact]
    public void ALocalServerOverHttpKeepsItsOwnSchemeAndPort()
    {
        var local = new Uri("http://localhost:8080");

        Assert.True(SavePageBridge.MayNavigate(new Uri("http://localhost:8080/helper/save"), local));
        Assert.True(SavePageBridge.OnPage(new Uri("http://localhost:8080/helper/save"), local));
        Assert.False(SavePageBridge.MayNavigate(new Uri("https://localhost:8080/helper/save"), local));
        Assert.False(SavePageBridge.MayNavigate(new Uri("http://localhost/helper/save"), local));
        Assert.False(SavePageBridge.OnPage(new Uri("http://localhost:9090/helper/save"), local));
    }

    [Theory]
    [InlineData("https://healdan.test/helper/save", true)]
    [InlineData("https://healdan.test:443/helper/other", true)]
    [InlineData("https://healdan.test/api/v1/auth/handover/x", false)]
    [InlineData("https://healdan.test/app/", false)]
    public void OnlyTheHelperPagesAreThePage(string address, bool on) =>
        Assert.Equal(on, SavePageBridge.OnPage(new Uri(address), Server));

    [Fact]
    public void NoAddressIsNotThePage() => Assert.False(SavePageBridge.OnPage(null, Server));

    // --- once the page is ready ---------------------------------------------------------------------------------------

    [Theory]
    [InlineData("https://healdan.test/helper/save#folders", true)] // an anchor of the same page
    [InlineData("https://healdan.test/helper/save", false)] // a reload, which would end the page's session
    [InlineData("https://healdan.test/helper/save?x=1#folders", false)]
    [InlineData("https://healdan.test/helper/other#folders", false)]
    [InlineData("https://healdan.test/api/v1/auth/handover/x", false)]
    [InlineData("https://evil.test/helper/save#folders", false)]
    public void OnceReadyTheWebViewStaysOnItsPage(string address, bool allowed) =>
        Assert.Equal(allowed, SavePageBridge.MayNavigateOnceReady(new Uri(address), SavePage));

    [Fact]
    public void OnceReadyAReloadAtAnAnchorOrWithNoPageIsRefused()
    {
        var atAnchor = new Uri("https://healdan.test/helper/save#folders");
        Assert.False(SavePageBridge.MayNavigateOnceReady(atAnchor, atAnchor));
        Assert.False(SavePageBridge.MayNavigateOnceReady(atAnchor, null));
    }

    [Fact]
    public void TheSessionsEndIsADeleteOfTheServersSessionWaitedFor()
    {
        var script = SavePageBridge.EndSessionScript(new Uri("https://healdan.test/base/"));

        Assert.Contains("x.open('DELETE',\"https://healdan.test/base/api/v1/session\",false)", script, StringComparison.Ordinal);
        Assert.Contains("'X-Healdan-Client','web'", script, StringComparison.Ordinal);
        Assert.DoesNotContain("hd_", script, StringComparison.Ordinal);
        Assert.Equal(TimeSpan.FromSeconds(2), SavePageBridge.SessionEndTimeout);
    }

    [Fact]
    public void AWindowOpensOneLinkInTheBrowser() => Assert.Equal(1, SavePageBridge.BrowserOpensPerWindow);

    // --- the handover's address --------------------------------------------------------------------------------------

    [Fact]
    public void TheHandoverAddressCarriesTheCodeAndTheSavePage()
    {
        var address = SavePageBridge.HandoverAddress(Server, "hd_handover_abc-_123");

        Assert.Equal("https://healdan.test/api/v1/auth/handover/hd_handover_abc-_123?to=%2Fhelper%2Fsave", address.AbsoluteUri);
        Assert.True(SavePageBridge.MayNavigate(address, Server));
        Assert.False(SavePageBridge.OnPage(address, Server));
    }

    [Fact]
    public void TheHandoverAddressEscapesTheCode()
    {
        var address = SavePageBridge.HandoverAddress(Server, "a/../../app?x#y");

        Assert.Equal("https://healdan.test/api/v1/auth/handover/a%2F..%2F..%2Fapp%3Fx%23y?to=%2Fhelper%2Fsave", address.AbsoluteUri);
    }

    [Theory]
    [InlineData(".")]
    [InlineData("..")]
    [InlineData("")]
    public void ACodeThatWouldVanishAsASegmentIsRefused(string code) =>
        Assert.Throws<ArgumentException>(() => SavePageBridge.HandoverAddress(Server, code));

    [Fact]
    public void ACodeWithDotsInsideStaysOneSegment() =>
        Assert.Equal("https://healdan.test/api/v1/auth/handover/...?to=%2Fhelper%2Fsave",
            SavePageBridge.HandoverAddress(Server, "...").AbsoluteUri);

    [Fact]
    public void TheHandoverAddressIgnoresASlashAfterTheServer() =>
        Assert.Equal("https://healdan.test/api/v1/auth/handover/c?to=%2Fhelper%2Fsave",
            SavePageBridge.HandoverAddress(new Uri("https://healdan.test/"), "c").AbsoluteUri);

    // --- the request message -----------------------------------------------------------------------------------------

    [Fact]
    public void TheRequestMessageCarriesTheRequest()
    {
        var request = new SaveNewRequest("Word", "Lease #1234 v2", ["docx"], "/copies/Lease #1234 v2.docx", 1234);

        var message = JsonNode.Parse(SavePageBridge.RequestMessage(request))!.AsObject();

        Assert.Equal("request", (string?)message["type"]);
        Assert.Equal("Word", (string?)message["app"]);
        Assert.Equal("Lease #1234 v2", (string?)message["name"]);
        Assert.Equal(["docx"], message["formats"]!.AsArray().Select(f => (string?)f));
        Assert.Equal("docx", (string?)message["defaultFormat"]);
        Assert.Equal(1234, (long?)message["docNumber"]);
        Assert.Equal(["type", "app", "name", "formats", "defaultFormat", "docNumber"], message.Select(p => p.Key));
    }

    [Fact]
    public void ARequestWithNoDocNumberOrFormatSaysNullForThem()
    {
        var message = JsonNode.Parse(SavePageBridge.RequestMessage(new SaveNewRequest("LibreOffice", "Memo", [], null, null)))!.AsObject();

        Assert.True(message.ContainsKey("defaultFormat"));
        Assert.Null(message["defaultFormat"]);
        Assert.True(message.ContainsKey("docNumber"));
        Assert.Null(message["docNumber"]);
        Assert.Empty(message["formats"]!.AsArray());
        Assert.Equal("Memo", (string?)message["name"]);
    }

    [Fact]
    public void TheRequestMessageNeverHoldsTheToken()
    {
        var text = SavePageBridge.RequestMessage(Request);

        Assert.DoesNotContain("hd_", text, StringComparison.Ordinal);
        Assert.DoesNotContain("token", text, StringComparison.OrdinalIgnoreCase);
    }

    // --- the setting -------------------------------------------------------------------------------------------------

    [Theory]
    [InlineData(true, true, true)]
    [InlineData(true, false, false)]
    [InlineData(false, true, false)]
    [InlineData(false, false, false)]
    public void ThePageIsWantedOnlyWithTheSettingOnAMac(bool setting, bool macOS, bool wanted) =>
        Assert.Equal(wanted, SavePageBridge.Wanted(new HelperSettings { ServerPages = setting }, macOS));

    // --- the window's choices ----------------------------------------------------------------------------------------

    [Theory]
    [InlineData(GoodSave)]
    [InlineData("""{"type":"save"}""")]
    [InlineData("""{"type":"save","folderId":12,"name":"Leases/2026","format":"odt","properties":{}}""")]
    [InlineData("""{"type":"save","folderId":"twelve"}""")]
    public void ASaveIsKnownAsOneWhetherOrNotItIsTaken(string text) => Assert.True(SavePageBridge.IsSave(text));

    [Theory]
    [InlineData("""{"type":"ready","version":1}""")]
    [InlineData("""{"type":"local"}""")]
    [InlineData("""{"type":"cancel"}""")]
    [InlineData("""{"type":"SAVE"}""")]
    [InlineData("""{"type":1}""")]
    [InlineData("""{"kind":"save"}""")]
    [InlineData("""["save"]""")]
    [InlineData("\"save\"")]
    [InlineData("save")]
    [InlineData("")]
    [InlineData("""{"type":"save",""")]
    [InlineData("""{"type":"save","type":"save"}""")]
    [InlineData("""{"type":"sav\ud800"}""")]
    public void AnythingElseIsNotASave(string text) => Assert.False(SavePageBridge.IsSave(text));

    [Fact]
    public void NoTextAndLongTextAreNotASave()
    {
        Assert.False(SavePageBridge.IsSave(null));
        Assert.False(SavePageBridge.IsSave("{\"type\":\"save\",\"pad\":\"" + new string('a', SavePageBridge.MaxMessageLength) + "\"}"));
    }

    [Fact]
    public void OnlyTheFallbackAnswerIsAFallback()
    {
        Assert.True(SavePageBridge.IsFallback(SavePageBridge.Fallback()));
        Assert.False(SavePageBridge.IsFallback(WindowAnswers.Cancel()));
        Assert.False(SavePageBridge.IsFallback(WindowAnswers.Local()));
        Assert.False(SavePageBridge.IsFallback(Answer(GoodSave)));
        Assert.False(SavePageBridge.IsFallback(new JsonObject()));
        Assert.False(SavePageBridge.IsFallback(new JsonObject { ["action"] = 1 }));
        Assert.False(SavePageBridge.IsFallback(new JsonObject { ["action"] = "FALLBACK" }));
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
        Assert.Equal(opens, SavePageBridge.OpensInBrowser(new Uri(address), Server));

    [Theory]
    [InlineData(true, "https://healdan.test/helper/save", true)]
    [InlineData(false, "https://healdan.test/helper/save", false)]
    [InlineData(true, "https://healdan.test/api/v1/auth/handover/abc?to=%2Fhelper%2Fsave", false)] // the redeem's 410: no redirect
    [InlineData(true, "https://example.test/helper/save", false)]
    [InlineData(true, "about:blank", false)]
    public void ALoadHasLandedOnlyWhenItEndsOnThePages(bool success, string address, bool landed) =>
        Assert.Equal(landed, SavePageBridge.Landed(success, new Uri(address), Server));

    [Theory]
    [InlineData("fallback", true, true)]
    [InlineData("save", true, false)]
    [InlineData("local", true, false)]
    [InlineData("cancel", true, false)]
    [InlineData("cancel", false, true)] // a page window that never opened answers Cancel: the native window opens instead
    [InlineData("fallback", false, true)]
    public void TheNativeWindowFollowsAFallbackOrAPageThatNeverOpened(string action, bool opened, bool native) =>
        Assert.Equal(native, SavePageBridge.NativeWindowNext(new JsonObject { ["action"] = action }, opened));

    [Fact]
    public void TheServersHostWithItsRootsDotNeverOpensEither() =>
        Assert.False(SavePageBridge.OpensInBrowser(new Uri("https://healdan.test/app/"), new Uri("https://healdan.test.")));

    [Theory]
    [InlineData("""{"type":"save","folderId":12,"name":"Leases/2026","format":"odt","properties":{}}""")] // the name rule
    [InlineData("""{"type":"save","folderId":12,"name":"Lease","format":"pdf","properties":{}}""")] // a format not offered
    [InlineData("""{"type":"save"}""")]
    public void ASaveTheHelperRefusesGivesWayToTheNativeWindow(string text) =>
        Assert.True(SavePageBridge.GivesWay(Read(text), text));

    [Theory]
    [InlineData(GoodSave)] // taken: it's the answer
    [InlineData("""{"type":"cancel"}""")]
    [InlineData("""{"type":"ready","version":1}""")]
    [InlineData("""{"type":"bogus"}""")]
    [InlineData("""{"type":1}""")]
    [InlineData("not json")]
    [InlineData("")]
    public void AnyOtherMessageDoesntGiveWay(string text) =>
        Assert.False(SavePageBridge.GivesWay(Read(text), text));

    [Fact]
    public void AMessageFromAnotherPageDoesntGiveWayUnlessItIsASave()
    {
        var elsewhere = new Uri("https://healdan.test/app/");
        Assert.False(SavePageBridge.GivesWay(Read("""{"type":"cancel"}""", elsewhere), """{"type":"cancel"}"""));
        Assert.True(SavePageBridge.GivesWay(Read(GoodSave, elsewhere), GoodSave));
    }

    [Fact]
    public void ALoadWithNoAddressHasntLanded() => Assert.False(SavePageBridge.Landed(true, null, Server));

    [Fact]
    public void TheRequestScriptHandsThePageTheMessageAsOneStringLiteral()
    {
        var script = SavePageBridge.RequestScript(Request);

        Assert.StartsWith("window.healdanHelper.receive(\"", script, StringComparison.Ordinal);
        Assert.EndsWith("\")", script, StringComparison.Ordinal);
        var literal = script["window.healdanHelper.receive(".Length..^1];
        Assert.Equal(SavePageBridge.RequestMessage(Request), JsonNode.Parse(literal)!.GetValue<string>());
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

        var script = SavePageBridge.RequestScript(request);

        var literal = script["window.healdanHelper.receive(".Length..^1];
        Assert.Equal(SavePageBridge.RequestMessage(request), JsonNode.Parse(literal)!.GetValue<string>());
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
        Assert.Equal(TimeSpan.FromSeconds(5), SavePageBridge.PageTimeout);
        Assert.Equal(TimeSpan.FromSeconds(5), SavePageBridge.HandoverTimeout);
    }
}
