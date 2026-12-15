// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

using System.Text.Json.Nodes;

namespace Healdan.Helper.Core.Ui;

/// <summary>
/// The Properties page (helper pages spec §5): its window, the request that names the document, and its one answer,
/// <c>saved</c>, which the route turns into the usual <c>saved</c>. The page makes the change itself, so nothing it sends
/// is copied into the answer.
/// </summary>
/// <param name="docNumber">The document whose properties the page shows.</param>
public sealed class PropertiesPage(long docNumber) : IHelperPage
{
    /// <inheritdoc />
    public string Path => "/helper/properties";

    /// <inheritdoc />
    public string Name => "Properties";

    /// <inheritdoc />
    public string Title => "Properties";

    /// <inheritdoc />
    public double Width => 440;

    /// <inheritdoc />
    public double Height => 600;

    /// <inheritdoc />
    public double MinWidth => 380;

    /// <inheritdoc />
    public double MinHeight => 360;

    /// <inheritdoc />
    public string RequestMessage() => new JsonObject { ["type"] = "request", ["docNumber"] = docNumber }.ToJsonString();

    /// <inheritdoc />
    public bool IsAnswerType(string type) => type is "saved";

    /// <inheritdoc />
    public HelperPageBridge.Answer? ReadAnswer(string type, JsonObject message) =>
        type == "saved" ? new HelperPageBridge.Answer(WindowAnswers.Saved()) : null;
}
