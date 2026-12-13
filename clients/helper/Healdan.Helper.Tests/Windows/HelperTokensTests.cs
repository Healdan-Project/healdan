// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

using System.Xml.Linq;
using Avalonia;
using Avalonia.Controls;
using Avalonia.Controls.Presenters;
using Avalonia.Media;
using Avalonia.Styling;
using Avalonia.VisualTree;
using Healdan.Helper.Core.Browse;
using Healdan.Helper.Windows;

namespace Healdan.Helper.Tests.Windows;

/// <summary>
/// The helper's styles take their colours from the web apps' tokens (issue #383): <c>HelperStyles.axaml</c> merges
/// <c>HelperTokens.axaml</c>, and names a token for each of Fluent's own colours it sets, so those follow a token in both
/// themes. <c>TokensTests</c> checks the tokens' values against the web apps' file; this checks the styles find them.
/// </summary>
public sealed class HelperTokensTests
{
    private static readonly XNamespace Xaml = "https://github.com/avaloniaui";
    private static readonly XNamespace X = "http://schemas.microsoft.com/winfx/2006/xaml";

    /// <summary>Every colour of Fluent's that <c>HelperStyles.axaml</c> sets to a token, read from the file, with its token.</summary>
    public static TheoryData<string, string> FluentKeys
    {
        get
        {
            var dir = new DirectoryInfo(AppContext.BaseDirectory);
            while (dir is not null && !File.Exists(Path.Combine(dir.FullName, "Healdan.Helper.sln")))
                dir = dir.Parent;
            Assert.NotNull(dir);
            var themes = XDocument.Load(Path.Combine(dir.FullName, "Healdan.Helper", "Windows", "HelperStyles.axaml"))
                .Descendants(Xaml + "ResourceDictionary.ThemeDictionaries").Single().Elements(Xaml + "ResourceDictionary").ToList();
            var pairs = themes.Select(theme => theme.Elements(Xaml + "StaticResource")
                .Select(e => ((string)e.Attribute(X + "Key")!, (string)e.Attribute("ResourceKey")!)).ToList()).ToList();
            // Both themes name the same token for each, and there are many.
            Assert.Equal(2, pairs.Count);
            Assert.Equal(pairs[0], pairs[1]);
            Assert.True(pairs[0].Count >= 30);
            var data = new TheoryData<string, string>();
            foreach (var (fluent, token) in pairs[0])
                data.Add(fluent, token);
            return data;
        }
    }

    [Theory]
    [MemberData(nameof(FluentKeys))]
    public void FluentsColourIsItsTokenInBothThemes(string fluent, string token) => Headless.Run(() =>
    {
        var light = Colour(fluent, ThemeVariant.Light);
        var dark = Colour(fluent, ThemeVariant.Dark);
        Assert.Equal(Colour(token, ThemeVariant.Light), light);
        Assert.Equal(Colour(token, ThemeVariant.Dark), dark);
        return true;
    });

    [Fact]
    public void TheThemesDiffer() => Headless.Run(() =>
    {
        Assert.NotEqual(Colour("HdSidebarBrush", ThemeVariant.Light), Colour("HdSidebarBrush", ThemeVariant.Dark));
        return true;
    });

    /// <summary>The focus ring is a shadow too, in the web apps' ring colour.</summary>
    [Fact]
    public void TheFocusRingIsTheWebAppsRing() => Headless.Run(() =>
    {
        foreach (var theme in new[] { ThemeVariant.Light, ThemeVariant.Dark })
        {
            Assert.True(Application.Current!.TryFindResource("HdFocusRing", theme, out var ring));
            var shadows = Assert.IsType<BoxShadows>(ring);
            Assert.Equal(1, shadows.Count);
            Assert.False(shadows[0].IsInset);
            Assert.Equal(Colour("HdFocusRingBrush", theme), shadows[0].Color);
        }
        return true;
    });

    /// <summary>The place shown in a left pane is drawn as the web apps' open entry; another place is not.</summary>
    [Fact]
    public void ThePlaceShownIsTheOpenEntry() => Headless.Run(() =>
    {
        var pane = new PlacesPane(BrowseMode.Open);
        var window = new Window { Content = pane.View, Width = 200, Height = 400 };
        window.Show();
        try
        {
            pane.Show(Place.ForOpen[0]);
            window.UpdateLayout();
            var theme = window.ActualThemeVariant;
            var items = ((ListBox)pane.View).GetVisualDescendants().OfType<ListBoxItem>().Where(i => i.Tag is Place).ToList();
            var (shown, other) = (items.Single(i => i.IsSelected), items.First(i => !i.IsSelected));
            Assert.Equal(Place.ForOpen[0], shown.Tag);

            var face = shown.GetVisualDescendants().OfType<ContentPresenter>().First(p => p.Name == "PART_ContentPresenter");
            Assert.Equal(Colour("HdCurrentBrush", theme), Assert.IsAssignableFrom<ISolidColorBrush>(face.Background).Color);
            Assert.True(Application.Current!.TryFindResource("HdCurrentBar", theme, out var bar));
            Assert.Equal(bar, face.BoxShadow);
            var words = shown.GetVisualDescendants().OfType<TextBlock>().Single();
            Assert.Equal(Colour("HdCurrentTextBrush", theme), Assert.IsAssignableFrom<ISolidColorBrush>(words.Foreground).Color);
            Assert.True(Application.Current!.TryFindResource("HdWeightBold", theme, out var bold));
            Assert.Equal(bold, words.FontWeight);
            Assert.Equal(Colour("HdCurrentTextBrush", theme), Assert.IsAssignableFrom<ISolidColorBrush>(shown.GetVisualDescendants().OfType<IconView>().Single().Foreground).Color);

            var plain = other.GetVisualDescendants().OfType<TextBlock>().Single();
            Assert.NotEqual(bold, plain.FontWeight);
            Assert.NotEqual(Colour("HdCurrentTextBrush", theme), Assert.IsAssignableFrom<ISolidColorBrush>(plain.Foreground).Color);
            Assert.Equal(default, other.GetVisualDescendants().OfType<ContentPresenter>().First(p => p.Name == "PART_ContentPresenter").BoxShadow);
        }
        finally
        {
            window.Close();
        }
        return true;
    });

    /// <summary>The bar at the start of the place shown is a shadow, which can't name a brush, so its colour is written out.</summary>
    [Fact]
    public void ThePlaceShownsBarIsTheSelectionEdge() => Headless.Run(() =>
    {
        foreach (var theme in new[] { ThemeVariant.Light, ThemeVariant.Dark })
        {
            Assert.True(Application.Current!.TryFindResource("HdCurrentBar", theme, out var bar));
            var shadows = Assert.IsType<BoxShadows>(bar);
            Assert.Equal(1, shadows.Count);
            var shadow = shadows[0];
            Assert.True(shadow.IsInset);
            Assert.Equal(3, shadow.OffsetX);
            Assert.Equal(Colour("HdSelectionEdgeBrush", theme), shadow.Color);
        }
        return true;
    });

    [Fact]
    public void TheSizesAreThere() => Headless.Run(() =>
    {
        var app = Application.Current!;
        Assert.True(app.TryFindResource("HdSpace3", ThemeVariant.Light, out var space));
        Assert.IsType<double>(space);
        Assert.True(app.TryFindResource("HdWeightBold", ThemeVariant.Light, out var weight));
        Assert.IsType<FontWeight>(weight);
        Assert.True(app.TryFindResource("ControlCornerRadius", ThemeVariant.Light, out var radius));
        Assert.True(app.TryFindResource("HdRadius", ThemeVariant.Light, out var token));
        Assert.IsType<CornerRadius>(radius);
        Assert.Equal(token, radius);
        return true;
    });

    private static Color Colour(string key, ThemeVariant theme)
    {
        Assert.True(Application.Current!.TryFindResource(key, theme, out var value), key);
        return Assert.IsAssignableFrom<ISolidColorBrush>(value).Color;
    }
}
