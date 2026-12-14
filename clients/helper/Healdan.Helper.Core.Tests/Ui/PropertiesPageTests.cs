// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

using System.Text.Json.Nodes;
using Healdan.Helper.Core.Ui;

namespace Healdan.Helper.Core.Tests.Ui;

/// <summary>The Properties page's own rules (helper pages spec §5, §6.3): the window, the request and the one answer it takes.</summary>
public sealed class PropertiesPageTests
{
    private static readonly Uri Server = new("https://healdan.test");
    private static readonly Uri PageAddress = new("https://healdan.test/helper/properties");

    private static readonly PropertiesPage Page = new(10377);

    private static HelperPageBridge.Message? Read(string text) => HelperPageBridge.Read(text, PageAddress, Server, Page);

    [Fact]
    public void TheWindowIsTheProperties()
    {
        Assert.Equal("/helper/properties", Page.Path);
        Assert.Equal("Properties", Page.Name);
        Assert.Equal("Properties", Page.Title);
        Assert.Equal((440d, 600d, 380d, 360d), (Page.Width, Page.Height, Page.MinWidth, Page.MinHeight));
    }

    [Fact]
    public void TheRequestCarriesTheDocNumber() =>
        Assert.Equal("""{"type":"request","docNumber":10377}""", Page.RequestMessage());

    [Fact]
    public void SavedIsSaved()
    {
        var answer = Assert.IsType<HelperPageBridge.Answer>(Read("""{"type":"saved"}"""));

        Assert.True(JsonNode.DeepEquals(WindowAnswers.Saved(), answer.Value));
    }

    [Fact]
    public void SaveFromAnotherPageIsIgnored()
    {
        const string text = """{"type":"save","folderId":1}""";

        var read = Read(text);

        Assert.Null(read);
        Assert.False(HelperPageBridge.GivesWay(read, text, Page));
    }
}
