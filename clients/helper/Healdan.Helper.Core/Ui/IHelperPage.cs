// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

using System.Text.Json.Nodes;

namespace Healdan.Helper.Core.Ui;

/// <summary>
/// One of the server's pages the helper opens in a web view (helper pages spec §6.1): where it lives, how its window
/// looks, what the helper sends it, and which of its answers the helper takes. <see cref="HelperPageBridge"/> holds
/// the rules every page shares; a page holds only its own.
/// </summary>
public interface IHelperPage
{
    /// <summary>The page's path on the server, such as <c>/helper/save</c>: the only one its window loads or takes messages from.</summary>
    string Path { get; }

    /// <summary>The page's name in the log: <c>&lt;Name&gt; page not used: …</c> and <c>&lt;Name&gt; page ready in &lt;n&gt; ms</c>.</summary>
    string Name { get; }

    /// <summary>The window's title.</summary>
    string Title { get; }

    /// <summary>The window's size when it opens, in device-independent pixels.</summary>
    double Width { get; }

    /// <summary>The window's height when it opens.</summary>
    double Height { get; }

    /// <summary>The smallest width the window can be made.</summary>
    double MinWidth { get; }

    /// <summary>The smallest height the window can be made.</summary>
    double MinHeight { get; }

    /// <summary>The <c>request</c> message the helper sends the page once it's ready.</summary>
    string RequestMessage();

    /// <summary>
    /// Whether <paramref name="type"/> is a message that ends the page's session with an answer (<c>save</c>,
    /// <c>local</c>, …), <c>cancel</c> excepted, which every page may send. When the helper refuses such a message, the
    /// page has still ended its session, so its window gives way (<see cref="HelperPageBridge.GivesWay"/>).
    /// </summary>
    bool IsAnswerType(string type);

    /// <summary>
    /// The answer a message of <paramref name="type"/> (not <c>ready</c> or <c>cancel</c>) makes, from the checked
    /// <paramref name="message"/>; null when the message is refused or its type unknown. Nothing the page sent is copied
    /// into the answer unchecked. Anything it throws is taken as a refusal (<see cref="HelperPageBridge.Read"/> never
    /// throws).
    /// </summary>
    HelperPageBridge.Answer? ReadAnswer(string type, JsonObject message);
}
