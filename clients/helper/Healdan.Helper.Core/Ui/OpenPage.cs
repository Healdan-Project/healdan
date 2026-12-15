// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

using System.Text.Json.Nodes;
using System.Text.RegularExpressions;
using Healdan.Helper.Core.Api;

namespace Healdan.Helper.Core.Ui;

/// <summary>What the Open page chose: the document, whether to open it read-only, and the version, null for the current one.</summary>
public sealed record OpenChoice(long DocNumber, bool ReadOnly, string? Version);

/// <summary>
/// The Open page (helper pages spec §4): its window, the request the helper sends it, and the checks an <c>open</c> or
/// <c>local</c> answer goes through. The page says which document, version and mode; the helper does the opening, so the
/// answer is the route's usual <c>opened</c> and the choice is kept here for the route to read.
/// </summary>
/// <param name="fromApp">Whether an app asked for the window, so "Open from Local Computer…" is offered (<c>local</c>).</param>
/// <param name="editable">
/// The extensions that open for editing (<see cref="Settings.AppChooser.Editable"/>); the page judges read-only by them.
/// Read once, when the page first asks for its request, so a window that never shows the page never reads them.
/// </param>
public sealed partial class OpenPage(bool fromApp, Func<IReadOnlyList<string>> editable) : IHelperPage
{
    private readonly Lazy<IReadOnlyList<string>> _editable = new(editable);

    /// <summary>An Open page with the extensions already read.</summary>
    public OpenPage(bool fromApp, IReadOnlyList<string> editable) : this(fromApp, () => editable)
    {
    }

    /// <inheritdoc />
    public string Path => "/helper/open";

    /// <inheritdoc />
    public string Name => "Open";

    /// <inheritdoc />
    public string Title => "Open from Healdan";

    /// <inheritdoc />
    public double Width => 1000;

    /// <inheritdoc />
    public double Height => 600;

    /// <inheritdoc />
    public double MinWidth => 820;

    /// <inheritdoc />
    public double MinHeight => 440;

    /// <summary>What an <c>open</c> answer the helper took chose; null until then.</summary>
    public OpenChoice? Chosen { get; private set; }

    /// <inheritdoc />
    public string RequestMessage() => new JsonObject
    {
        ["type"] = "request",
        ["fromApp"] = fromApp,
        ["editable"] = new JsonArray([.. _editable.Value.Select(e => (JsonNode?)e)])
    }.ToJsonString();

    /// <inheritdoc />
    public bool IsAnswerType(string type) => type is "open" or "local";

    /// <inheritdoc />
    public HelperPageBridge.Answer? ReadAnswer(string type, JsonObject message) => type switch
    {
        // Without an app there is no box of its own to go back to, so a page that says so is refused
        "local" when fromApp => new HelperPageBridge.Answer(WindowAnswers.Local()),
        "open" => Open(message),
        _ => null
    };

    private HelperPageBridge.Answer? Open(JsonObject message)
    {
        if (JsonNumbers.Whole(message["docNumber"]) is not (long docNumber and > 0))
            return null;
        // null or a version's number, as the server writes it: major.minor or major.minor.patch
        string? version = null;
        if (message["version"] is not null)
        {
            version = HelperPageBridge.Text(message, "version");
            if (version is null || !VersionNumber().IsMatch(version))
                return null;
        }
        if (message["readOnly"] is not JsonValue flag || !flag.TryGetValue<bool>(out var readOnly))
            return null;
        // An older version never opens for editing, whatever the page says
        Chosen = new OpenChoice(docNumber, readOnly || version is not null, version);
        return new HelperPageBridge.Answer(WindowAnswers.Opened());
    }

    // \z and [0-9], as $ also matches before a final newline and \d any Unicode digit, neither of which is a version
    [GeneratedRegex(@"^[0-9]+(\.[0-9]+){1,2}\z")]
    private static partial Regex VersionNumber();
}
