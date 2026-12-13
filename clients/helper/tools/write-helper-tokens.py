#!/usr/bin/env python3
# SPDX-FileCopyrightText: 2026 The Healdan Project
# SPDX-License-Identifier: LGPL-3.0-only

"""
Writes clients/helper/Healdan.Helper/Windows/HelperTokens.axaml from the web apps' tokens
(healdan-web/web/packages/ui/src/tokens.css), so the helper's windows take the web apps' colours (issue #383).

    python3 clients/helper/tools/write-helper-tokens.py

Each --hd- token with one value becomes a resource named after it: --hd-text-secondary is HdTextSecondaryBrush.
  - a colour (hex, rgb(), transparent, or var() of one) is a SolidColorBrush, "Brush" after its name, in the Light
    and the Dark theme dictionaries;
  - --hd-radius* in pixels is a CornerRadius, and --hd-weight-* a FontWeight;
  - any other length in pixels or plain number is an x:Double.
A token with several values (a shadow, an outline, a font stack, a calc()) has no Avalonia counterpart and is left out,
as is a multiplier (the line height: Avalonia's is a length). LEFT_OUT names each of them; any other token this script
can't read stops it, so a colour written in a form it doesn't know (#fff, #rrggbbaa, rgba(), hsl()) isn't dropped
without a word. TokensTests reads tokens.css by the same rules, with the same list, and fails until this has run after a
token changes.
"""
import pathlib
import re
import sys

HERE = pathlib.Path(__file__).resolve().parent
ROOT = HERE.parents[2]
SOURCE = ROOT / "healdan-web" / "web" / "packages" / "ui" / "src" / "tokens.css"
OUT = HERE.parent / "Healdan.Helper" / "Windows" / "HelperTokens.axaml"

DARK = "@media (prefers-color-scheme: dark)"
WEIGHTS = {"400": "Normal", "500": "Medium", "600": "SemiBold", "700": "Bold"}
# The tokens left out on purpose. TokensTests has the same list.
LEFT_OUT = {"focus-outline", "focus-inset", "font", "field-box-top", "shadow-popup", "line-height"}


def declarations(css):
    """The --hd- tokens of the first :root block in the text, in order."""
    block = re.search(r":root\s*\{([^}]*)\}", css)
    if not block:
        sys.exit("tokens.css: no :root block")
    found = re.findall(r"--hd-([a-z0-9-]+)\s*:\s*([^;]+?)\s*;", block.group(1))
    tokens = dict(found)
    if len(tokens) != len(found):
        twice = sorted(name for name, _ in found if [n for n, _ in found].count(name) > 1)
        sys.exit("tokens.css: --hd-%s is set twice in one block" % twice[0])
    return tokens


def colour(value, tokens, depth=0):
    """A token's value as #RRGGBB or #AARRGGBB, or None when it isn't one colour."""
    if re.fullmatch(r"#[0-9a-fA-F]{6}", value):
        return value.upper()
    if value == "transparent":
        return "#00000000"
    rgb = re.fullmatch(r"rgb\((\d+) (\d+) (\d+)(?: / (\d+)%)?\)", value)
    if rgb:
        red, green, blue = (int(rgb.group(i)) for i in (1, 2, 3))
        alpha = "" if rgb.group(4) is None else "%02X" % round(int(rgb.group(4)) * 255 / 100)
        return "#%s%02X%02X%02X" % (alpha, red, green, blue)
    var = re.fullmatch(r"var\(--hd-([a-z0-9-]+)\)", value)
    if var and var.group(1) in tokens and depth < 8:
        return colour(tokens[var.group(1)], tokens, depth + 1)
    return None


def key(name):
    return "Hd" + "".join(part.capitalize() for part in name.split("-"))


def plain(name, value):
    """A token that isn't a colour as one line of XAML, or None when it has several values."""
    pixels = re.fullmatch(r"(\d+(?:\.\d+)?)px", value)
    if name.startswith("radius") and pixels:
        return '<CornerRadius x:Key="%s">%s</CornerRadius>' % (key(name), pixels.group(1))
    if name.startswith("weight-"):
        if value not in WEIGHTS:
            sys.exit("tokens.css: --hd-%s is %s, a weight this script has no name for" % (name, value))
        return '<FontWeight x:Key="%s">%s</FontWeight>' % (key(name), WEIGHTS[value])
    number = pixels or re.fullmatch(r"(\d+(?:\.\d+)?)", value)
    if number:
        return '<x:Double x:Key="%s">%s</x:Double>' % (key(name), number.group(1))
    return None


def main():
    css = re.sub(r"/\*.*?\*/", "", SOURCE.read_text(encoding="utf-8"), flags=re.S)
    if css.count(DARK) != 1:
        sys.exit("tokens.css: expected one %s block" % DARK)
    before, after = css.split(DARK)
    light = declarations(before)
    dark_only = declarations(after)
    unknown = sorted(set(dark_only) - set(light))
    if unknown:
        sys.exit("tokens.css: dark sets --hd-%s, which light doesn't have" % unknown[0])
    dark = {**light, **dark_only}

    names = [name for name in light if colour(light[name], light)]
    for name in names:
        if not colour(dark[name], dark):
            sys.exit("tokens.css: --hd-%s is a colour in light and not in dark" % name)
    for name in light:
        if name not in names and name not in LEFT_OUT and not plain(name, light[name]):
            sys.exit("tokens.css: --hd-%s is %s, which this script can't read; write it as #rrggbb or rgb(r g b / a%%), "
                     "or add it to LEFT_OUT here and in TokensTests" % (name, light[name]))
    for name in dark_only:
        if name in names:
            continue
        if colour(dark[name], dark):
            sys.exit("tokens.css: --hd-%s is a colour in dark and not in light" % name)
        if name not in LEFT_OUT:
            sys.exit("tokens.css: dark sets --hd-%s, a size or a number; the helper has one value for those" % name)

    lines = [
        "<!-- SPDX-FileCopyrightText: 2026 The Healdan Project -->",
        "<!-- SPDX-License-Identifier: LGPL-3.0-only -->",
        "",
        '<ResourceDictionary xmlns="https://github.com/avaloniaui"',
        '                    xmlns:x="http://schemas.microsoft.com/winfx/2006/xaml">',
        "  <!-- Written by clients/helper/tools/write-helper-tokens.py from the web apps' tokens",
        "       (healdan-web/web/packages/ui/src/tokens.css): each token under its own name, the secondary text colour as",
        "       HdTextSecondaryBrush. Don't edit it by hand: TokensTests checks it. -->",
        "  <ResourceDictionary.ThemeDictionaries>",
    ]
    for theme, tokens in (("Light", light), ("Dark", dark)):
        lines.append('    <ResourceDictionary x:Key="%s">' % theme)
        for name in names:
            lines.append('      <SolidColorBrush x:Key="%sBrush" Color="%s" />' % (key(name), colour(tokens[name], tokens)))
        lines.append("    </ResourceDictionary>")
    lines.append("  </ResourceDictionary.ThemeDictionaries>")
    for name in light:
        if name not in names and name not in LEFT_OUT:
            lines.append("  " + plain(name, light[name]))
    lines.append("</ResourceDictionary>")
    OUT.write_text("\n".join(lines) + "\n", encoding="utf-8")


if __name__ == "__main__":
    main()
