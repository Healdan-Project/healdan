// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

using System.Text.Json;
using System.Text.Json.Nodes;
using Healdan.Helper.Core.Api;
using Healdan.Helper.Core.Forms;
using Healdan.Helper.Core.Settings;

namespace Healdan.Helper.Core.Ui;

/// <summary>
/// The rules of the Save page's window (helper Save page spec §8): which addresses its web view may load, what the helper
/// sends the page, and which of the page's messages it acts on. The page is the server's, but the helper still treats
/// what it says as untrusted: it acts only on a well-formed message from a page under <c>&lt;server&gt;/helper/</c>,
/// and chooses the file's temporary path and final name itself. The window holds none of these rules.
/// </summary>
public static class SavePageBridge
{
    /// <summary>The longest message read, in characters; anything longer is ignored unread.</summary>
    public const int MaxMessageLength = 1024 * 1024;

    /// <summary>The page window's answer when the native Save window should open in its place.</summary>
    public static readonly JsonObject Fallback = new() { ["action"] = "fallback" };

    /// <summary>The address the handover's code is redeemed at, and the page it lands on.</summary>
    private const string HandoverPath = "/api/v1/auth/handover/";

    private const string PagesPath = "/helper/";

    private static readonly JsonDocumentOptions Parsing = new() { AllowDuplicateProperties = false };

    /// <summary>Whether Save to Healdan opens the Save page: only with the hidden setting on, and only on macOS.</summary>
    public static bool Wanted(HelperSettings settings, bool macOS) => settings.SavePage && macOS;

    /// <summary>
    /// The address the web view loads first: the handover's, with <paramref name="code"/> as its path's last segment,
    /// which the server redirects to the Save page with a web session of this device's. The device token is never in it.
    /// </summary>
    public static Uri HandoverAddress(Uri server, string code) =>
        new(ServerAddress.Of(server) + HandoverPath + Uri.EscapeDataString(code) + "?to=%2Fhelper%2Fsave");

    /// <summary>
    /// Whether the web view may load <paramref name="address"/>: the server's own scheme, host and port, and a path under
    /// its <c>/helper/</c> pages or the handover's address. Anything else is cancelled.
    /// </summary>
    public static bool MayNavigate(Uri address, Uri server) =>
        SameOrigin(address, server) && (Under(address, server, PagesPath) || Under(address, server, HandoverPath));

    /// <summary>Whether <paramref name="address"/>, the web view's, is one of the server's <c>/helper/</c> pages.</summary>
    public static bool OnPage(Uri? address, Uri server) =>
        address is not null && SameOrigin(address, server) && Under(address, server, PagesPath);

    /// <summary>
    /// The <c>request</c> message the helper sends the page once it's ready: the app, the name the window starts with, the
    /// formats, the one chosen at first and the original's doc #. The last two are <c>null</c> when there's none, never
    /// left out, as the page takes the message only when every field has its kind.
    /// </summary>
    public static string RequestMessage(SaveNewRequest request) => new JsonObject
    {
        ["type"] = "request",
        ["app"] = request.App,
        ["name"] = request.Name,
        ["formats"] = new JsonArray([.. request.Formats.Select(f => (JsonNode?)f)]),
        ["defaultFormat"] = request.DefaultFormat(),
        ["docNumber"] = request.DocNumber
    }.ToJsonString();

    /// <summary>A message from the page that the helper acts on.</summary>
    public abstract record Message;

    /// <summary>The page has loaded and can take the request.</summary>
    public sealed record Ready : Message;

    /// <summary>The page is done: the window closes and the route answers <see cref="Value"/>.</summary>
    public sealed record Answer(JsonObject Value) : Message;

    /// <summary>
    /// The page's message <paramref name="text"/>, read while the web view is at <paramref name="address"/>; null, to be
    /// ignored, unless the address is one of the server's <c>/helper/</c> pages and the text is a JSON object with a known
    /// <c>type</c> whose fields are well formed. A <c>save</c>'s answer is made here, with the name the helper files
    /// under and a temporary path of its own: nothing else the page sends is copied into it. Never throws on any text.
    /// </summary>
    public static Message? Read(string text, Uri? address, Uri server, SaveNewRequest request, HelperPaths paths)
    {
        if (!OnPage(address, server) || text is null || text.Length > MaxMessageLength)
            return null;
        JsonObject message;
        try
        {
            if (JsonNode.Parse(text, documentOptions: Parsing) is not JsonObject parsed)
                return null;
            message = parsed;
        }
        catch (Exception e) when (e is JsonException or ArgumentException) // not JSON, a duplicate name, or a lone surrogate
        {
            return null;
        }
        return Text(message, "type") switch
        {
            "ready" => new Ready(),
            "local" => new Answer(WindowAnswers.Local()),
            "cancel" => new Answer(WindowAnswers.Cancel()),
            "save" => Save(message, request, paths),
            _ => null
        };
    }

    private static Answer? Save(JsonObject message, SaveNewRequest request, HelperPaths paths)
    {
        if (JsonNumbers.Whole(message["folderId"]) is not long folderId)
            return null;
        if (Text(message, "format") is not { } format || !request.Formats.Contains(format, StringComparer.Ordinal))
            return null;
        if (Text(message, "name") is not { } typed)
            return null;
        var name = request.FinalName(typed); // as the native window's: trimmed, an offered format's extension dropped
        if (string.IsNullOrWhiteSpace(name) || OnlyAnExtension(name, request.Formats))
            return null;
        if (message["properties"] is not JsonObject properties)
            return null;
        // WindowAnswers.Save copies the properties, so the answer holds none of the page's message.
        return new Answer(WindowAnswers.Save(folderId, name, format, properties, WindowAnswers.TempPath(paths, format)));
    }

    /// <summary>
    /// An offered format's extension alone, such as <c>.docx</c>, which the page's own rule makes no name, though
    /// <see cref="SaveNewRequest.FinalName"/> keeps it.
    /// </summary>
    private static bool OnlyAnExtension(string name, IReadOnlyList<string> formats) =>
        name.StartsWith('.') && formats.Contains(name[1..], StringComparer.OrdinalIgnoreCase);

    private static string? Text(JsonObject message, string key) =>
        message[key] is JsonValue v && v.GetValueKind() == JsonValueKind.String ? v.GetValue<string>() : null;

    /// <summary>The same scheme, host and port as the server's, which is <c>https</c> or <c>http</c>.</summary>
    private static bool SameOrigin(Uri address, Uri server) =>
        address.IsAbsoluteUri && server.IsAbsoluteUri
        && (server.Scheme == Uri.UriSchemeHttps || server.Scheme == Uri.UriSchemeHttp)
        && address.Scheme == server.Scheme
        && string.Equals(address.Host, server.Host, StringComparison.OrdinalIgnoreCase)
        && address.Port == server.Port;

    /// <summary>
    /// Whether the address's path, after .NET has resolved its <c>.</c> and <c>..</c> segments, starts with the server's
    /// own path and then <paramref name="path"/>, compared exactly.
    /// </summary>
    private static bool Under(Uri address, Uri server, string path) =>
        address.AbsolutePath.StartsWith(server.AbsolutePath.TrimEnd('/') + path, StringComparison.Ordinal);
}
