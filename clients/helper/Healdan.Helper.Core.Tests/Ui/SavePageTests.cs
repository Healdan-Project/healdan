// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

using System.Text.Json.Nodes;
using Healdan.Helper.Core.Forms;
using Healdan.Helper.Core.Ui;

namespace Healdan.Helper.Core.Tests.Ui;

/// <summary>
/// The Save page's own rules (helper Save page spec §8.2 and §8.3, helper pages spec §6.1): the window, the request the
/// helper sends and which <c>save</c> answers it takes. The page is untrusted input.
/// </summary>
public sealed class SavePageTests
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

    // --- the window --------------------------------------------------------------------------------------------------

    [Fact]
    public void TheWindowIsTheSaveToHealdanOne()
    {
        Assert.Equal("/helper/save", Page.Path);
        Assert.Equal("Save", Page.Name);
        Assert.Equal("Save to Healdan", Page.Title);
        Assert.Equal((1000d, 660d, 820d, 460d), (Page.Width, Page.Height, Page.MinWidth, Page.MinHeight));
    }

    [Fact]
    public void ASaveAsNewDocumentWindowSaysSo() =>
        Assert.Equal("Save as New Document", new SavePage(new SaveNewRequest("Word", "Lease", ["docx"], null, 1234), Paths).Title);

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

    [Fact]
    public void TheLongestNameTheNativeWindowTakesIsTaken()
    {
        var longest = new string('a', 251); // with ".odt", the API's 255
        Assert.Equal(longest, (string?)Answer(GoodSave.Replace("\"Lease agreement\"", $"\"{longest}\"", StringComparison.Ordinal))["name"]);
    }

    [Fact]
    public void ABigFolderIdIsTaken() =>
        Assert.Equal(long.MaxValue, (long?)Answer(GoodSave.Replace("12", long.MaxValue.ToString(), StringComparison.Ordinal))["folderId"]);

    // --- the request message -----------------------------------------------------------------------------------------

    [Fact]
    public void TheRequestMessageCarriesTheRequest()
    {
        var request = new SaveNewRequest("Word", "Lease #1234 v2", ["docx"], "/copies/Lease #1234 v2.docx", 1234);

        var message = JsonNode.Parse(new SavePage(request, Paths).RequestMessage())!.AsObject();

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
        var message = JsonNode.Parse(new SavePage(new SaveNewRequest("LibreOffice", "Memo", [], null, null), Paths).RequestMessage())!.AsObject();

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
        var text = Page.RequestMessage();

        Assert.DoesNotContain("hd_", text, StringComparison.Ordinal);
        Assert.DoesNotContain("token", text, StringComparison.OrdinalIgnoreCase);
    }

    [Theory]
    [InlineData(GoodSave)]
    [InlineData("""{"type":"save"}""")]
    [InlineData("""{"type":"save","folderId":12,"name":"Leases/2026","format":"odt","properties":{}}""")]
    [InlineData("""{"type":"save","folderId":"twelve"}""")]
    [InlineData("""{"type":"local"}""")]
    public void AnAnswerIsKnownAsOneWhetherOrNotItIsTaken(string text) => Assert.True(HelperPageBridge.IsAnswer(text, Page));

    [Theory]
    [InlineData("""{"type":"ready","version":1}""")]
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
    public void AnythingElseIsNotAnAnswer(string text) => Assert.False(HelperPageBridge.IsAnswer(text, Page));

    [Fact]
    public void NoTextAndLongTextAreNotAnAnswer()
    {
        Assert.False(HelperPageBridge.IsAnswer(null, Page));
        Assert.False(HelperPageBridge.IsAnswer("{\"type\":\"save\",\"pad\":\"" + new string('a', HelperPageBridge.MaxMessageLength) + "\"}", Page));
    }
}
