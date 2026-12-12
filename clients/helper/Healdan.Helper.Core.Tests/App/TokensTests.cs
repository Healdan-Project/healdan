// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

using System.Globalization;
using System.Text.RegularExpressions;
using System.Xml.Linq;

namespace Healdan.Helper.Core.Tests.App;

/// <summary>
/// The helper's colours, sizes and weights are the web apps' tokens (issue #383): <c>HelperTokens.axaml</c> holds each
/// <c>--hd-</c> token of <c>tokens.css</c> that has one value, under its own name, which
/// <c>clients/helper/tools/write-helper-tokens.py</c> writes. A token added or changed fails here until the script has run.
/// </summary>
public sealed partial class TokensTests
{
    private static readonly XNamespace Xaml = "https://github.com/avaloniaui";
    private static readonly XNamespace X = "http://schemas.microsoft.com/winfx/2006/xaml";
    private const string Dark = "@media (prefers-color-scheme: dark)";

    private static readonly Dictionary<string, string> Weights = new() { ["400"] = "Normal", ["500"] = "Medium", ["600"] = "SemiBold", ["700"] = "Bold" };

    [Fact]
    public void EachThemesBrushesAreTheWebAppsColours()
    {
        var (light, dark) = Tokens();
        var file = XDocument.Load(AppFiles.Helper("Windows", "HelperTokens.axaml")).Root!;
        var themes = file.Element(Xaml + "ResourceDictionary.ThemeDictionaries")!.Elements(Xaml + "ResourceDictionary")
            .ToDictionary(e => (string)e.Attribute(X + "Key")!, e => e.Elements().Select(b =>
            {
                Assert.Equal(Xaml + "SolidColorBrush", b.Name);
                return ((string)b.Attribute(X + "Key")!, (string)b.Attribute("Color")!);
            }).ToList());

        Assert.Equal(["Dark", "Light"], themes.Keys.Order(StringComparer.Ordinal));
        Assert.Equal(Brushes(light), themes["Light"]);
        Assert.Equal(Brushes(dark), themes["Dark"]);
        Assert.Contains(("HdTextSecondaryBrush", "#6E6E73"), themes["Light"]);
        Assert.Contains(("HdKindFolderBrush", "#5CB3F0"), themes["Dark"]);
        Assert.Contains(("HdFocusRingBrush", "#6622A2E0"), themes["Dark"]);
    }

    [Fact]
    public void TheSizesAndWeightsAreTheWebApps()
    {
        var (light, dark) = Tokens();
        var file = XDocument.Load(AppFiles.Helper("Windows", "HelperTokens.axaml")).Root!;
        var plain = file.Elements().Where(e => e.Name != Xaml + "ResourceDictionary.ThemeDictionaries")
            .Select(e => (e.Name.LocalName, (string)e.Attribute(X + "Key")!, e.Value)).ToList();

        var expected = light.Where(t => Colour(t.Value, light) is null).Select(t => Plain(t.Key, t.Value)).OfType<(string, string, string)>().ToList();
        Assert.Equal(expected, plain);
        Assert.Contains(("Double", "HdSpace3", "8"), plain);
        Assert.Contains(("CornerRadius", "HdRadius", "6"), plain);
        Assert.Contains(("FontWeight", "HdWeightBold", "SemiBold"), plain);
        // The helper has one value for a size or a number, so dark must not set one.
        Assert.DoesNotContain(dark, t => !Equals(light[t.Key], t.Value) && Colour(light[t.Key], light) is null && Plain(t.Key, light[t.Key]) is not null);
    }

    /// <summary>Each token that is one colour, in the file's order, as its brush's key and colour.</summary>
    private static List<(string, string)> Brushes(Dictionary<string, string> tokens) =>
        tokens.Select(t => (Key(t.Key) + "Brush", Colour(t.Value, tokens))).Where(b => b.Item2 is not null).Select(b => (b.Item1, b.Item2!)).ToList();

    /// <summary>The light tokens, and the dark ones over them, each in the light file's order.</summary>
    private static (Dictionary<string, string> Light, Dictionary<string, string> Dark) Tokens()
    {
        var css = Comment().Replace(File.ReadAllText(AppFiles.Repository("healdan-web", "web", "packages", "ui", "src", "tokens.css")), "");
        var parts = css.Split(Dark);
        Assert.Equal(2, parts.Length);
        var light = Declarations(parts[0]);
        var dark = new Dictionary<string, string>(light);
        foreach (var (name, value) in Declarations(parts[1]))
        {
            Assert.Contains(name, light);
            dark[name] = value;
        }
        Assert.NotEmpty(light);
        return (light, dark);
    }

    private static Dictionary<string, string> Declarations(string css)
    {
        var block = Root().Match(css);
        Assert.True(block.Success);
        return Declaration().Matches(block.Groups[1].Value).ToDictionary(m => m.Groups[1].Value, m => m.Groups[2].Value.Trim());
    }

    private static string Key(string name) => "Hd" + string.Concat(name.Split('-').Select(part => char.ToUpperInvariant(part[0]) + part[1..]));

    private static string? Colour(string value, Dictionary<string, string> tokens, int depth = 0)
    {
        if (Hex().IsMatch(value))
            return value.ToUpperInvariant();
        if (value == "transparent")
            return "#00000000";
        if (Rgb().Match(value) is { Success: true } rgb)
        {
            var alpha = rgb.Groups[4].Success ? ((int)Math.Round(int.Parse(rgb.Groups[4].Value, CultureInfo.InvariantCulture) * 255 / 100.0, MidpointRounding.ToEven)).ToString("X2", CultureInfo.InvariantCulture) : "";
            return "#" + alpha + string.Concat(new[] { 1, 2, 3 }.Select(i => int.Parse(rgb.Groups[i].Value, CultureInfo.InvariantCulture).ToString("X2", CultureInfo.InvariantCulture)));
        }
        if (Var().Match(value) is { Success: true } var && tokens.TryGetValue(var.Groups[1].Value, out var other) && depth < 8)
            return Colour(other, tokens, depth + 1);
        return null;
    }

    private static (string, string, string)? Plain(string name, string value)
    {
        var pixels = Pixels().Match(value);
        if (name.StartsWith("radius", StringComparison.Ordinal) && pixels.Success)
            return ("CornerRadius", Key(name), pixels.Groups[1].Value);
        if (name.StartsWith("weight-", StringComparison.Ordinal))
            return ("FontWeight", Key(name), Weights[value]);
        var number = pixels.Success ? pixels : Number().Match(value);
        return number.Success ? ("Double", Key(name), number.Groups[1].Value) : null;
    }

    [GeneratedRegex(@"/\*.*?\*/", RegexOptions.Singleline)]
    private static partial Regex Comment();

    [GeneratedRegex(@":root\s*\{([^}]*)\}")]
    private static partial Regex Root();

    [GeneratedRegex(@"--hd-([a-z0-9-]+)\s*:\s*([^;]+);")]
    private static partial Regex Declaration();

    [GeneratedRegex(@"^#[0-9a-fA-F]{6}$")]
    private static partial Regex Hex();

    [GeneratedRegex(@"^rgb\((\d+) (\d+) (\d+)(?: / (\d+)%)?\)$")]
    private static partial Regex Rgb();

    [GeneratedRegex(@"^var\(--hd-([a-z0-9-]+)\)$")]
    private static partial Regex Var();

    [GeneratedRegex(@"^(\d+(?:\.\d+)?)px$")]
    private static partial Regex Pixels();

    [GeneratedRegex(@"^(\d+(?:\.\d+)?)$")]
    private static partial Regex Number();
}
