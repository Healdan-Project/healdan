// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

using System.Text.Json.Nodes;
using Healdan.Helper.Core.Ui;

namespace Healdan.Helper.Core.Tests.Ui;

/// <summary>
/// The Open page's own rules (helper pages spec §4, §6.3): the window, the request the helper sends and which
/// <c>open</c> and <c>local</c> answers it takes. The page is untrusted input.
/// </summary>
public sealed class OpenPageTests
{
    private static readonly Uri Server = new("https://healdan.test");
    private static readonly Uri PageAddress = new("https://healdan.test/helper/open");

    private static HelperPageBridge.Message? Read(OpenPage page, string text) =>
        HelperPageBridge.Read(text, PageAddress, Server, page);

    private static OpenPage Page(bool fromApp = true) => new(fromApp, [".docx", ".pdf"]);

    [Fact]
    public void TheWindowIsTheOpenFromHealdanOne()
    {
        var page = Page();

        Assert.Equal("/helper/open", page.Path);
        Assert.Equal("Open", page.Name);
        Assert.Equal("Open from Healdan", page.Title);
        Assert.Equal((1000d, 600d, 820d, 440d), (page.Width, page.Height, page.MinWidth, page.MinHeight));
    }

    [Fact]
    public void TheRequestCarriesFromAppAndEditable()
    {
        var message = JsonNode.Parse(Page().RequestMessage())!.AsObject();

        Assert.Equal("""{"type":"request","fromApp":true,"editable":[".docx",".pdf"]}""", message.ToJsonString());
    }

    // Making the list asks the Mac about every kind, so a window that never shows the page never makes it
    [Fact]
    public void EditableIsReadOnceAndOnlyForTheRequest()
    {
        var reads = 0;
        var page = new OpenPage(false, () =>
        {
            reads++;
            return [".odt"];
        });

        Assert.Equal(0, reads);
        Assert.Contains("\"editable\":[\".odt\"]", page.RequestMessage(), StringComparison.Ordinal);
        page.RequestMessage();
        Assert.Equal(1, reads);
    }

    [Fact]
    public void AGoodOpenIsOpenedAndChosen()
    {
        var page = Page();

        var answer = Assert.IsType<HelperPageBridge.Answer>(Read(page,
            """{"type":"open","docNumber":10377,"version":null,"readOnly":false}"""));

        Assert.True(JsonNode.DeepEquals(WindowAnswers.Opened(), answer.Value));
        Assert.Equal(new OpenChoice(10377, false, null), page.Chosen);
    }

    [Fact]
    public void AVersionMeansReadOnlyWhateverThePageSays()
    {
        var page = Page();

        Assert.IsType<HelperPageBridge.Answer>(Read(page, """{"type":"open","docNumber":10377,"version":"1.1","readOnly":false}"""));

        Assert.Equal(new OpenChoice(10377, true, "1.1"), page.Chosen);
    }

    [Fact]
    public void AReadOnlyOpenIsChosenReadOnly()
    {
        var page = Page();

        Read(page, """{"type":"open","docNumber":5,"version":"2.0.1","readOnly":true}""");

        Assert.Equal(new OpenChoice(5, true, "2.0.1"), page.Chosen);
    }

    [Theory]
    [InlineData("""{"type":"open","docNumber":0,"version":null,"readOnly":false}""")]
    [InlineData("""{"type":"open","docNumber":-1,"version":null,"readOnly":false}""")]
    [InlineData("""{"type":"open","docNumber":"10377","version":null,"readOnly":false}""")]
    [InlineData("""{"type":"open","docNumber":1.5,"version":null,"readOnly":false}""")]
    [InlineData("""{"type":"open","version":null,"readOnly":false}""")]
    [InlineData("""{"type":"open","docNumber":1,"version":"x","readOnly":false}""")]
    [InlineData("""{"type":"open","docNumber":1,"version":"1","readOnly":false}""")]
    [InlineData("""{"type":"open","docNumber":1,"version":"1.2.3.4","readOnly":false}""")]
    [InlineData("""{"type":"open","docNumber":1,"version":1.1,"readOnly":false}""")]
    [InlineData("""{"type":"open","docNumber":1,"version":"1.1\n","readOnly":false}""")]
    [InlineData("""{"type":"open","docNumber":1,"version":"\u0661.\u0661","readOnly":false}""")]
    [InlineData("""{"type":"open","docNumber":1,"version":null,"readOnly":"false"}""")]
    [InlineData("""{"type":"open","docNumber":1,"version":null}""")]
    public void ABadOpenIsRefusedAndGivesWay(string text)
    {
        var page = Page();

        var read = Read(page, text);

        Assert.Null(read);
        Assert.Null(page.Chosen);
        Assert.True(HelperPageBridge.GivesWay(read, text, page));
    }

    [Fact]
    public void LocalIsRefusedWithoutAnApp()
    {
        const string text = """{"type":"local"}""";
        var page = Page(fromApp: false);

        var read = Read(page, text);

        Assert.Null(read);
        Assert.True(HelperPageBridge.GivesWay(read, text, page));
    }

    [Fact]
    public void LocalIsTakenFromAnApp()
    {
        var answer = Assert.IsType<HelperPageBridge.Answer>(Read(Page(), """{"type":"local"}"""));

        Assert.True(JsonNode.DeepEquals(WindowAnswers.Local(), answer.Value));
    }

    [Fact]
    public void ASavedAnswerIsNotOnThisPage()
    {
        const string text = """{"type":"saved"}""";

        Assert.Null(Read(Page(), text));
        Assert.False(HelperPageBridge.IsAnswer(text, Page()));
    }
}
