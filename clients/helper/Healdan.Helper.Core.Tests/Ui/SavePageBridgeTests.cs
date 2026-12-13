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

    private static JsonObject Answer(string text, Uri? address = null) =>
        Assert.IsType<SavePageBridge.Answer>(Read(text, address)).Value;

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
        """{"type":"save","folderId":99999999999999999999,"name":"Lease","format":"odt","properties":{}}""",
        // name
        """{"type":"save","folderId":12,"name":"","format":"odt","properties":{}}""",
        """{"type":"save","folderId":12,"name":"   ","format":"odt","properties":{}}""",
        """{"type":"save","folderId":12,"name":".docx","format":"odt","properties":{}}""",
        """{"type":"save","folderId":12,"name":" .ODT ","format":"odt","properties":{}}""",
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
    public void TheFallbackAnswerSaysSo() =>
        Assert.Equal("""{"action":"fallback"}""", SavePageBridge.Fallback.ToJsonString());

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
    [InlineData("https://healdan.test:8443/helper/save", false)]
    [InlineData("http://healdan.test/helper/save", false)]
    [InlineData("about:blank", false)]
    [InlineData("file:///helper/save", false)]
    [InlineData("javascript:alert(1)", false)]
    public void TheWebViewStaysOnTheServersHelperPages(string address, bool allowed) =>
        Assert.Equal(allowed, SavePageBridge.MayNavigate(new Uri(address), Server));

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
        Assert.Equal(wanted, SavePageBridge.Wanted(new HelperSettings { SavePage = setting }, macOS));
}
