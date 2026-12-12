// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

using Avalonia;
using Avalonia.Controls;
using Avalonia.Media;
using Avalonia.Styling;

namespace Healdan.Helper.Tests.Windows;

/// <summary>
/// The helper's styles take their colours from the web apps' tokens (issue #383): <c>HelperStyles.axaml</c> merges
/// <c>HelperTokens.axaml</c>, and names a token for each of Fluent's own colours it sets, so those follow a token in both
/// themes. <c>TokensTests</c> checks the tokens' values against the web apps' file; this checks the styles find them.
/// </summary>
public sealed class HelperTokensTests
{
    public static TheoryData<string, string> FluentKeys => new()
    {
        { "ButtonBackground", "HdButtonSecondaryBrush" }, { "ButtonBorderBrush", "HdButtonSecondaryLineBrush" },
        { "ButtonForeground", "HdTextBrush" }, { "AccentButtonBackground", "HdAccentFillBrush" },
        { "AccentButtonForeground", "HdAccentOnFillBrush" }, { "TextControlBackground", "HdFieldBrush" },
        { "TextControlBorderBrush", "HdFieldLineBrush" }, { "TextControlPlaceholderForeground", "HdTextMutedBrush" },
        { "ComboBoxDropDownGlyphForeground", "HdTextSecondaryBrush" }, { "HyperlinkButtonForeground", "HdAccentTextBrush" }
    };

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
        Assert.Equal(Color.Parse("#EDF2F8"), Colour("HdSidebarBrush", ThemeVariant.Light));
        Assert.Equal(Color.Parse("#1D2530"), Colour("HdSidebarBrush", ThemeVariant.Dark));
        return true;
    });

    [Fact]
    public void TheSizesAreThere() => Headless.Run(() =>
    {
        var app = Application.Current!;
        Assert.True(app.TryFindResource("HdSpace3", ThemeVariant.Light, out var space));
        Assert.Equal(8.0, space);
        Assert.True(app.TryFindResource("HdWeightBold", ThemeVariant.Light, out var weight));
        Assert.Equal(FontWeight.SemiBold, weight);
        Assert.True(app.TryFindResource("ControlCornerRadius", ThemeVariant.Light, out var radius));
        Assert.True(app.TryFindResource("HdRadius", ThemeVariant.Light, out var token));
        Assert.Equal(new CornerRadius(6), radius);
        Assert.Equal(token, radius);
        return true;
    });

    private static Color Colour(string key, ThemeVariant theme)
    {
        Assert.True(Application.Current!.TryFindResource(key, theme, out var value), key);
        return Assert.IsAssignableFrom<ISolidColorBrush>(value).Color;
    }
}
