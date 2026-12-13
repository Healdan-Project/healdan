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

    /// <summary>The tokens left out on purpose: several values, or a multiplier. The script's <c>LEFT_OUT</c> is the same list.</summary>
    private static readonly HashSet<string> LeftOut = ["focus-outline", "focus-inset", "font", "field-box-top", "shadow-popup", "line-height"];

    private static readonly Dictionary<string, string> Weights = new() { ["400"] = "Normal", ["500"] = "Medium", ["600"] = "SemiBold", ["700"] = "Bold" };

    [Fact]
    public void EachThemesBrushesAreTheWebAppsColours()
    {
        var (order, light, dark) = Tokens();
        var file = XDocument.Load(AppFiles.Helper("Windows", "HelperTokens.axaml")).Root!;
        var themes = file.Element(Xaml + "ResourceDictionary.ThemeDictionaries")!.Elements(Xaml + "ResourceDictionary")
            .ToDictionary(e => (string)e.Attribute(X + "Key")!, e => e.Elements().Select(b =>
            {
                Assert.Equal(Xaml + "SolidColorBrush", b.Name);
                return ((string)b.Attribute(X + "Key")!, (string)b.Attribute("Color")!);
            }).ToList());

        Assert.Equal(["Dark", "Light"], themes.Keys.Order(StringComparer.Ordinal));
        Assert.Equal(Brushes(order, light), themes["Light"]);
        Assert.Equal(Brushes(order, dark), themes["Dark"]);
        Assert.NotEmpty(themes["Light"]);
        // The same names in both, and a token that is another's follows it in each theme.
        Assert.Equal(themes["Light"].Select(b => b.Item1), themes["Dark"].Select(b => b.Item1));
        foreach (var theme in themes.Values)
            Assert.Equal(theme.Single(b => b.Item1 == "HdAccentTextBrush").Item2, theme.Single(b => b.Item1 == "HdKindFolderBrush").Item2);
        Assert.NotEqual(themes["Light"], themes["Dark"]);
    }

    [Fact]
    public void TheSizesAndWeightsAreTheWebApps()
    {
        var (order, light, dark) = Tokens();
        var file = XDocument.Load(AppFiles.Helper("Windows", "HelperTokens.axaml")).Root!;
        var plain = file.Elements().Where(e => e.Name != Xaml + "ResourceDictionary.ThemeDictionaries")
            .Select(e => (e.Name.LocalName, (string)e.Attribute(X + "Key")!, e.Value)).ToList();

        var others = order.Where(name => Colour(light[name], light) is null && !LeftOut.Contains(name)).ToList();
        // A token that is neither a colour nor a size is one the script can't read: it stops there too, so a colour in a
        // form it doesn't know isn't left out without a word.
        Assert.DoesNotContain(others, name => Plain(name, light[name]) is null);
        Assert.Equal(others.Select(name => Plain(name, light[name])!.Value), plain);
        foreach (var kind in new[] { "Double", "CornerRadius", "FontWeight" })
            Assert.Contains(plain, p => p.LocalName == kind);
    }

    /// <summary>What the script refuses, the test refuses: dark sets only colours light has as colours, and what is left out.</summary>
    [Fact]
    public void DarkSetsOnlyColours()
    {
        var css = Comment().Replace(File.ReadAllText(AppFiles.Repository("healdan-web", "web", "packages", "ui", "src", "tokens.css")), "");
        var (_, light, dark) = Tokens();
        foreach (var (name, _) in Declarations(css.Split(Dark)[1]))
        {
            if (Colour(light[name], light) is not null)
                Assert.NotNull(Colour(dark[name], dark));
            else
            {
                Assert.Null(Colour(dark[name], dark));
                Assert.Contains(name, LeftOut);
            }
        }
    }

    /// <summary>
    /// Every <c>Hd</c> resource the helper's windows and code name is one <c>HelperStyles.axaml</c> or
    /// <c>HelperTokens.axaml</c> has: a <c>DynamicResource</c> draws nothing when its key is gone, so a token renamed or
    /// removed in <c>tokens.css</c> would otherwise take a colour from the helper without a test failing.
    /// </summary>
    [Fact]
    public void EveryResourceTheHelperNamesIsThere()
    {
        var defined = new[] { "HelperStyles.axaml", "HelperTokens.axaml" }
            .SelectMany(name => Defined().Matches(File.ReadAllText(AppFiles.Helper("Windows", name)))).Select(m => m.Groups[1].Value).ToHashSet();
        var files = Directory.GetFiles(AppFiles.Helper(), "*.*", SearchOption.AllDirectories)
            .Where(f => f.EndsWith(".axaml", StringComparison.Ordinal) || f.EndsWith(".cs", StringComparison.Ordinal))
            .Where(f => !Path.GetRelativePath(AppFiles.Helper(), f).Split(Path.DirectorySeparatorChar).Any(part => part is "bin" or "obj")).ToList();
        var named = files.SelectMany(f => (f.EndsWith(".cs", StringComparison.Ordinal) ? NamedInCode() : NamedInXaml()).Matches(File.ReadAllText(f))
            .Select(m => (Key: m.Groups[1].Value, File: Path.GetFileName(f)))).ToList();

        Assert.Contains(named, n => n.Key == "HdLineBrush");
        Assert.Contains(named, n => n.File.EndsWith(".cs", StringComparison.Ordinal));
        Assert.Empty(named.Where(n => !defined.Contains(n.Key)).Distinct());
    }

    /// <summary>Each token that is one colour, in the file's order, as its brush's key and colour.</summary>
    private static List<(string, string)> Brushes(List<string> order, Dictionary<string, string> tokens) =>
        order.Select(name => (Key(name) + "Brush", Colour(tokens[name], tokens))).Where(b => b.Item2 is not null).Select(b => (b.Item1, b.Item2!)).ToList();

    /// <summary>The light tokens' names in the file's order, the light tokens, and the dark ones over them.</summary>
    private static (List<string> Order, Dictionary<string, string> Light, Dictionary<string, string> Dark) Tokens()
    {
        var css = Comment().Replace(File.ReadAllText(AppFiles.Repository("healdan-web", "web", "packages", "ui", "src", "tokens.css")), "");
        var parts = css.Split(Dark);
        Assert.Equal(2, parts.Length);
        var declared = Declarations(parts[0]);
        var light = declared.ToDictionary(t => t.Name, t => t.Value);
        var dark = new Dictionary<string, string>(light);
        foreach (var (name, value) in Declarations(parts[1]))
        {
            Assert.Contains(name, light);
            dark[name] = value;
        }
        Assert.NotEmpty(light);
        return (declared.Select(t => t.Name).ToList(), light, dark);
    }

    /// <summary>A block's tokens, in its order. A list, as a dictionary's order is undefined.</summary>
    private static List<(string Name, string Value)> Declarations(string css)
    {
        var block = Root().Match(css);
        Assert.True(block.Success);
        var found = Declaration().Matches(block.Groups[1].Value).Select(m => (m.Groups[1].Value, m.Groups[2].Value.Trim())).ToList();
        Assert.Equal(found.Count, found.Select(t => t.Item1).Distinct().Count()); // none set twice, as the script refuses
        return found;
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

    [GeneratedRegex(@"x:Key=""(Hd[A-Za-z0-9]+)""")]
    private static partial Regex Defined();

    [GeneratedRegex(@"(?:\{(?:Dynamic|Static)Resource\s+|ResourceKey="")(Hd[A-Za-z0-9]+)")]
    private static partial Regex NamedInXaml();

    [GeneratedRegex(@"""(Hd[A-Z][A-Za-z0-9]+)""")]
    private static partial Regex NamedInCode();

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
