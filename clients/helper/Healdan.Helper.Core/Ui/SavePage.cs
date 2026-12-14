// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

using System.Text.Json.Nodes;
using Healdan.Helper.Core.Api;
using Healdan.Helper.Core.Forms;

namespace Healdan.Helper.Core.Ui;

/// <summary>
/// The Save page (helper Save page spec §8): its window, the request the helper sends it, and the checks a <c>save</c>
/// answer goes through. The helper chooses the file's temporary path and final name itself, so nothing the page sends is
/// copied into the answer but what these checks take.
/// </summary>
public sealed class SavePage(SaveNewRequest request, HelperPaths paths) : IHelperPage
{
    /// <inheritdoc />
    public string Path => "/helper/save";

    /// <inheritdoc />
    public string Name => "Save";

    /// <inheritdoc />
    public string Title => request.DocNumber is null ? "Save to Healdan" : "Save as New Document";

    /// <inheritdoc />
    public double Width => 1000;

    /// <inheritdoc />
    public double Height => 660;

    /// <inheritdoc />
    public double MinWidth => 820;

    /// <inheritdoc />
    public double MinHeight => 460;

    /// <summary>
    /// The <c>request</c> message the helper sends the page once it's ready: the app, the name the window starts with, the
    /// formats, the one chosen at first and the original's doc #. The last two are <c>null</c> when there's none, never
    /// left out, as the page takes the message only when every field has its kind.
    /// </summary>
    public string RequestMessage() => new JsonObject
    {
        ["type"] = "request",
        ["app"] = request.App,
        ["name"] = request.Name,
        ["formats"] = new JsonArray([.. request.Formats.Select(f => (JsonNode?)f)]),
        ["defaultFormat"] = request.DefaultFormat(),
        ["docNumber"] = request.DocNumber
    }.ToJsonString();

    /// <inheritdoc />
    public bool IsAnswerType(string type) => type is "save" or "local";

    /// <inheritdoc />
    public HelperPageBridge.Answer? ReadAnswer(string type, JsonObject message) => type switch
    {
        "local" => new HelperPageBridge.Answer(WindowAnswers.Local()),
        "save" => Save(message),
        _ => null
    };

    private HelperPageBridge.Answer? Save(JsonObject message)
    {
        if (JsonNumbers.Whole(message["folderId"]) is not (long folderId and > 0))
            return null;
        if (HelperPageBridge.Text(message, "format") is not { } format || !request.Formats.Contains(format, StringComparer.Ordinal))
            return null;
        if (HelperPageBridge.Text(message, "name") is not { } typed)
            return null;
        // As the native window's: trimmed, an offered format's extension dropped, and refused as it refuses a name
        var name = request.FinalName(typed);
        if (DocumentNames.Problem(name, format) is not null || OnlyAnExtension(name, request.Formats))
            return null;
        if (message["properties"] is not JsonObject properties)
            return null;
        // WindowAnswers.Save copies the properties, so the answer holds none of the page's message.
        return new HelperPageBridge.Answer(WindowAnswers.Save(folderId, name, format, properties, WindowAnswers.TempPath(paths, format)));
    }

    /// <summary>
    /// An offered format's extension alone, such as <c>.docx</c>, which the page's own rule makes no name, though
    /// <see cref="SaveNewRequest.FinalName"/> keeps it.
    /// </summary>
    private static bool OnlyAnExtension(string name, IReadOnlyList<string> formats) =>
        name.StartsWith('.') && formats.Contains(name[1..], StringComparer.OrdinalIgnoreCase);
}
