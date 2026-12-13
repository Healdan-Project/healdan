// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

using System.Text.Json;
using System.Text.Json.Nodes;
using Healdan.Helper.Core.Api;
using Healdan.Helper.Core.Forms;
using Healdan.Helper.Core.Logging;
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

    /// <summary>The page window's answer when the native Save window should open in its place: a new one each time.</summary>
    public static JsonObject Fallback() => new() { ["action"] = "fallback" };

    /// <summary>Whether <paramref name="answer"/> is <see cref="Fallback"/>'s, on which the native Save window opens.</summary>
    public static bool IsFallback(JsonObject answer) =>
        answer["action"] is JsonValue v && v.GetValueKind() == JsonValueKind.String && v.GetValue<string>() == "fallback";

    /// <summary>
    /// Whether the native Save window opens after the page's window: when the page gave way (<see cref="Fallback"/>), or
    /// when its window was never shown, whose answer is then only the Cancel a window that failed to show gets.
    /// </summary>
    public static bool NativeWindowNext(JsonObject answer, bool pageShown) => !pageShown || IsFallback(answer);

    /// <summary>
    /// How long the page has to say it's ready, from the moment its window is made, before the window gives way to the
    /// native one (spec §8.1). A failed load, a code that was refused and a page that never loads all end here.
    /// </summary>
    public static readonly TimeSpan PageTimeout = TimeSpan.FromSeconds(5);

    /// <summary>How long the handover's call may take before the native window opens instead, so a server that is off doesn't keep the app waiting.</summary>
    public static readonly TimeSpan HandoverTimeout = TimeSpan.FromSeconds(5);

    /// <summary>The address the handover's code is redeemed at, and the page it lands on.</summary>
    private const string HandoverPath = "/api/v1/auth/handover/";

    private const string PagesPath = "/helper/";

    private static readonly JsonDocumentOptions Parsing = new() { AllowDuplicateProperties = false };

    /// <summary>Whether Save to Healdan opens the Save page: only with the hidden setting on, and only on macOS.</summary>
    public static bool Wanted(HelperSettings settings, bool macOS) => settings.SavePage && macOS;

    /// <summary>
    /// The address the web view loads first: the handover's, with <paramref name="code"/> as its path's last segment,
    /// which the server redirects to the Save page with a web session of this device's. The device token is never in it.
    /// A code that is empty, <c>.</c> or <c>..</c> is refused: as a segment it would vanish or climb out of the
    /// handover's address, and escaping its dots doesn't help, as .NET unescapes <c>%2E</c> and resolves the segment.
    /// </summary>
    public static Uri HandoverAddress(Uri server, string code)
    {
        if (code is "" or "." or "..")
            throw new ArgumentException("A handover code can't be empty, . or ..", nameof(code));
        return new Uri(ServerAddress.Of(server) + HandoverPath + Uri.EscapeDataString(code) + "?to=%2Fhelper%2Fsave");
    }

    /// <summary>
    /// The handover for the Save page's window (spec §8.1, step 1), or null when the native window should open instead:
    /// the server refused it (one from before the page answers <c>404</c>), wasn't there or didn't answer within
    /// <paramref name="timeout"/> (<see cref="HandoverTimeout"/> unless given), or sent a code <see cref="HandoverAddress"/>
    /// can't carry. Each of those is one line in the log, <c>Save page not used: …</c>, which never holds the token.
    /// </summary>
    public static async Task<Handover?> HandOverAsync(HealdanApi api, HelperLog log, TimeSpan? timeout = null)
    {
        var limit = timeout ?? HandoverTimeout;
        using var cancel = new CancellationTokenSource(limit);
        try
        {
            var handover = await api.HandOverAsync(cancel.Token);
            HandoverAddress(api.Server, handover.Code);
            return handover;
        }
        catch (Exception e)
        {
            log.Warn("Save page not used: " + WhyNot(e, cancel.IsCancellationRequested, limit));
            return null;
        }
    }

    private static string WhyNot(Exception e, bool timedOut, TimeSpan limit) => e switch
    {
        ApiException refused => $"the server answered {refused.Status}" + (refused.Code is { Length: > 0 } code ? $" {code}" : ""),
        OperationCanceledException when timedOut => $"the server didn't answer within {limit.TotalSeconds:0.#} seconds",
        ArgumentException => "the server's handover code can't be used in an address",
        JsonException => "the server's answer wasn't a handover",
        _ => $"{e.GetType().Name}: {e.Message}"
    };

    /// <summary>
    /// Whether the web view may load <paramref name="address"/>: the server's own scheme, host and port, and a path under
    /// its <c>/helper/</c> pages or the handover's address. Anything else is cancelled.
    /// </summary>
    public static bool MayNavigate(Uri address, Uri server) =>
        SameOrigin(address, server) && (Under(address, server, PagesPath) || Under(address, server, HandoverPath));

    /// <summary>
    /// How many links one window opens in the browser (<see cref="OpensInBrowser"/>). The web view can't tell a click from
    /// a script's load, a redirect or a frame's, so a page can't open more than this many tabs, clicked or not.
    /// </summary>
    public const int BrowserOpensPerWindow = 1;

    /// <summary>
    /// Whether a load the web view refused (<see cref="MayNavigate"/>) opens in the usual browser instead: a web address
    /// on another host only, so a link off the server still works. Nothing on the server's own host opens, whatever its
    /// scheme or port, so a redirect can never hand the browser the handover's one-time address or a page of this
    /// session's (the host written with its root's dot, <c>healdan.test.</c>, is the same host); nor does anything that isn't a web address (<c>file:</c>, <c>mailto:</c>, an app's own scheme).
    /// </summary>
    public static bool OpensInBrowser(Uri address, Uri server) =>
        address.IsAbsoluteUri && server.IsAbsoluteUri
        && (address.Scheme == Uri.UriSchemeHttps || address.Scheme == Uri.UriSchemeHttp)
        && !string.Equals(address.IdnHost.TrimEnd('.'), server.IdnHost.TrimEnd('.'), StringComparison.OrdinalIgnoreCase);

    /// <summary>
    /// Whether a load the web view finished reached the pages: one that failed, or that ended anywhere else (the
    /// handover's own address answers a refused code with a page of its own, not a redirect), means the page won't come,
    /// and the native window opens without waiting out <see cref="PageTimeout"/>.
    /// </summary>
    public static bool Landed(bool success, Uri? address, Uri server) => success && OnPage(address, server);

    /// <summary>Whether <paramref name="address"/>, the web view's, is one of the server's <c>/helper/</c> pages.</summary>
    public static bool OnPage(Uri? address, Uri server) =>
        address is not null && SameOrigin(address, server) && Under(address, server, PagesPath);

    /// <summary>
    /// Whether the web view may still go to <paramref name="address"/> once the page has said it's ready: only within the
    /// page it's on (<paramref name="current"/>), to another of its anchors. A reload, or a load of any page, would end
    /// the page's session as it leaves (<c>pagehide</c>), and bring it back signed out.
    /// </summary>
    public static bool MayNavigateOnceReady(Uri address, Uri? current) =>
        current is not null && address.IsAbsoluteUri && current.IsAbsoluteUri && address.Fragment.Length > 1
        && address.Fragment != current.Fragment
        && string.Equals(address.GetLeftPart(UriPartial.Query), current.GetLeftPart(UriPartial.Query), StringComparison.Ordinal);

    /// <summary>
    /// The script that ends the page's web session as its window closes without the page's own answer (the red button,
    /// a fallback), when the page may not end it itself (helper Save page spec §7.2): <c>DELETE /api/v1/session</c>,
    /// sent and waited for within the script, so it's done before the web view and its store go. A session already ended
    /// answers <c>401</c>, which changes nothing.
    /// </summary>
    public static string EndSessionScript(Uri server) =>
        "(function(){var x=new XMLHttpRequest();x.open('DELETE'," + JsonSerializer.Serialize(ServerAddress.Of(server) + "/api/v1/session")
        + ",false);x.setRequestHeader('X-Healdan-Client','web');try{x.send();return x.status;}catch(e){return 0;}})()";

    /// <summary>How long the window waits for <see cref="EndSessionScript"/> before it closes anyway.</summary>
    public static readonly TimeSpan SessionEndTimeout = TimeSpan.FromSeconds(2);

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

    /// <summary>
    /// The script that hands the page the request once it's ready: <see cref="RequestMessage"/> as one JavaScript string
    /// literal, written by the serialiser, so no name can end the literal or the script.
    /// </summary>
    public static string RequestScript(SaveNewRequest request) =>
        "window.healdanHelper.receive(" + JsonSerializer.Serialize(RequestMessage(request)) + ")";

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
        try
        {
            return Parse(text, request, paths);
        }
        // Not JSON, a duplicate name, or a lone surrogate, raw (ArgumentException) or escaped (InvalidOperationException)
        catch (Exception e) when (e is JsonException or ArgumentException or InvalidOperationException)
        {
            return null;
        }
    }

    /// <summary>
    /// Whether <paramref name="text"/> is a <c>save</c> message, taken or not, so a Save <see cref="Read"/> refused can be
    /// logged as one (without its content) and the trial's log explains a Save that did nothing. Never throws.
    /// </summary>
    public static bool IsSave(string? text)
    {
        if (text is null || text.Length > MaxMessageLength)
            return false;
        try
        {
            return JsonNode.Parse(text, documentOptions: Parsing) is JsonObject message && Text(message, "type") == "save";
        }
        catch (Exception e) when (e is JsonException or ArgumentException or InvalidOperationException)
        {
            return false;
        }
    }

    /// <summary>
    /// Whether the page's window gives way to the native one after a message: a <c>save</c> that <see cref="Read"/>
    /// refused (<paramref name="read"/> null). The page has then given its one answer and ended its session, so its
    /// window would be left with nothing working; any drift between the page's name rule and the helper's ends at the
    /// native window instead. Any other message that isn't read is ignored, and the window stays.
    /// </summary>
    public static bool GivesWay(Message? read, string? text) => read is null && IsSave(text);

    private static Message? Parse(string text, SaveNewRequest request, HelperPaths paths)
    {
        if (JsonNode.Parse(text, documentOptions: Parsing) is not JsonObject message)
            return null;
        Unescape(message);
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
        if (JsonNumbers.Whole(message["folderId"]) is not (long folderId and > 0))
            return null;
        if (Text(message, "format") is not { } format || !request.Formats.Contains(format, StringComparer.Ordinal))
            return null;
        if (Text(message, "name") is not { } typed)
            return null;
        // As the native window's: trimmed, an offered format's extension dropped, and refused as it refuses a name
        var name = request.FinalName(typed);
        if (DocumentNames.Problem(name, format) is not null || OnlyAnExtension(name, request.Formats))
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

    /// <summary>
    /// Reads every name and string in <paramref name="node"/> once, so text the reader took but that can't be a .NET
    /// string (an escaped lone surrogate, <c>\ud800</c>) throws here, inside <see cref="Read"/>'s <c>try</c>, and not
    /// later, when an answer holding it is written out.
    /// </summary>
    private static void Unescape(JsonNode? node)
    {
        switch (node)
        {
            case JsonObject o:
                foreach (var (_, value) in o)
                    Unescape(value);
                break;
            case JsonArray a:
                foreach (var item in a)
                    Unescape(item);
                break;
            case JsonValue v when v.GetValueKind() == JsonValueKind.String:
                v.GetValue<string>();
                break;
        }
    }

    private static string? Text(JsonObject message, string key) =>
        message[key] is JsonValue v && v.GetValueKind() == JsonValueKind.String ? v.GetValue<string>() : null;

    /// <summary>The same scheme, host and port as the server's, which is <c>https</c> or <c>http</c>.</summary>
    private static bool SameOrigin(Uri address, Uri server) =>
        address.IsAbsoluteUri && server.IsAbsoluteUri
        && (server.Scheme == Uri.UriSchemeHttps || server.Scheme == Uri.UriSchemeHttp)
        && address.Scheme == server.Scheme
        && string.Equals(address.IdnHost, server.IdnHost, StringComparison.OrdinalIgnoreCase)
        && address.Port == server.Port;

    /// <summary>
    /// Whether the address's path, after .NET has resolved its <c>.</c> and <c>..</c> segments, starts with the server's
    /// own path and then <paramref name="path"/>, compared exactly.
    /// </summary>
    private static bool Under(Uri address, Uri server, string path) =>
        address.AbsolutePath.StartsWith(server.AbsolutePath.TrimEnd('/') + path, StringComparison.Ordinal);
}
