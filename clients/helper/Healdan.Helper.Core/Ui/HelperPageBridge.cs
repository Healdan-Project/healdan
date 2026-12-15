// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

using System.Text.Json;
using System.Text.Json.Nodes;
using Healdan.Helper.Core.Api;
using Healdan.Helper.Core.Logging;
using Healdan.Helper.Core.Settings;

namespace Healdan.Helper.Core.Ui;

/// <summary>The paths of the helper pages a server's handover named, and when (<see cref="HealdanApi.ServedPages"/>).</summary>
public sealed record ServedPages(IReadOnlyList<string> Paths, DateTimeOffset Seen);

/// <summary>
/// The rules every helper page's window shares (helper pages spec §6.1; first the Save page's, helper Save page spec §8):
/// which addresses its web view may load, what the helper sends the page, and which of the page's messages it acts on.
/// The page is the server's, but the helper still treats what it says as untrusted: it acts only on a well-formed
/// message from the window's own page (<see cref="IHelperPage.Path"/> on the server), and the page decides only what its
/// own <see cref="IHelperPage.ReadAnswer"/> takes. The window holds none of these rules.
/// </summary>
public static class HelperPageBridge
{
    /// <summary>The longest message read, in characters; anything longer is ignored unread.</summary>
    public const int MaxMessageLength = 1024 * 1024;

    /// <summary>The page window's answer when the native window should open in its place: a new one each time.</summary>
    public static JsonObject Fallback() => new() { ["action"] = "fallback" };

    /// <summary>Whether <paramref name="answer"/> is <see cref="Fallback"/>'s, on which the native window opens.</summary>
    public static bool IsFallback(JsonObject answer) =>
        answer["action"] is JsonValue v && v.GetValueKind() == JsonValueKind.String && v.GetValue<string>() == "fallback";

    /// <summary>
    /// Whether the native window opens after the page's window: when the page gave way (<see cref="Fallback"/>), or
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

    private static readonly JsonDocumentOptions Parsing = new() { AllowDuplicateProperties = false };

    /// <summary>Whether a helper page opens in place of the native window: unless the setting is off, and only on macOS.</summary>
    public static bool Wanted(HelperSettings settings, bool macOS) => settings.ServerPages && macOS;

    /// <summary>
    /// The address the web view loads first: the handover's, with <paramref name="code"/> as its path's last segment,
    /// which the server redirects to <paramref name="page"/> (<c>?to=</c> its path, escaped) with a web session of this
    /// device's. The device token is never in it.
    /// A code that is empty, <c>.</c> or <c>..</c> is refused: as a segment it would vanish or climb out of the
    /// handover's address, and escaping its dots doesn't help, as .NET unescapes <c>%2E</c> and resolves the segment.
    /// </summary>
    public static Uri HandoverAddress(Uri server, string code, IHelperPage page)
    {
        if (code is "" or "." or "..")
            throw new ArgumentException("A handover code can't be empty, . or ..", nameof(code));
        return new Uri(ServerAddress.Of(server) + HandoverPath + Uri.EscapeDataString(code) + "?to=" + Uri.EscapeDataString(page.Path));
    }

    /// <summary>
    /// The pages a server serves when its handover names none (<see cref="Handover.Pages"/>): one built before the Open and
    /// Properties pages has the Save page alone.
    /// </summary>
    public static readonly IReadOnlyList<string> PagesOfAnOlderServer = ["/helper/save"];

    /// <summary>
    /// How long the pages a handover named (<see cref="HealdanApi.ServedPages"/>) are trusted to say a page isn't there, so
    /// no code is asked for it: a server updated meanwhile has its new pages after this.
    /// </summary>
    public static readonly TimeSpan ServedPagesKept = TimeSpan.FromMinutes(10);

    /// <summary>
    /// The handover for <paramref name="page"/>'s window (Save page spec §8.1, step 1), or null when the native window should
    /// open instead:
    /// the server refused it (one from before the page answers <c>404</c>), wasn't there or didn't answer within
    /// <paramref name="timeout"/> (<see cref="HandoverTimeout"/> unless given), sent a code <see cref="HandoverAddress"/>
    /// can't carry, or doesn't serve the page (helper pages spec §6.5: <see cref="Handover.Pages"/> doesn't name its path,
    /// so the person never waits on a page that isn't there). Each of those is one line in the log,
    /// <c>&lt;Name&gt; page not used: …</c>, which never holds the token. The pages a handover named are kept on
    /// <paramref name="api"/> for <see cref="ServedPagesKept"/>, and a page they leave out asks for no code meanwhile, as
    /// every code counts towards the server's limit a minute, which the three pages share.
    /// </summary>
    public static async Task<Handover?> HandOverAsync(HealdanApi api, IHelperPage page, HelperLog log, TimeSpan? timeout = null)
    {
        if (api.ServedPages is { } known && DateTimeOffset.UtcNow - known.Seen < ServedPagesKept
            && !known.Paths.Contains(page.Path, StringComparer.Ordinal))
            return NotServed(page, log, ", as its last handover said");
        var limit = timeout ?? HandoverTimeout;
        using var cancel = new CancellationTokenSource(limit);
        try
        {
            var handover = await api.HandOverAsync(cancel.Token);
            HandoverAddress(api.Server, handover.Code, page);
            var paths = handover.Pages ?? PagesOfAnOlderServer;
            api.ServedPages = new ServedPages(paths, DateTimeOffset.UtcNow);
            return paths.Contains(page.Path, StringComparer.Ordinal) ? handover : NotServed(page, log);
        }
        catch (Exception e)
        {
            log.Warn($"{page.Name} page not used: " + WhyNot(e, cancel.IsCancellationRequested, limit));
            return null;
        }
    }

    // A page left out by the list kept from an earlier handover says so, as no code was asked for it
    private static Handover? NotServed(IHelperPage page, HelperLog log, string how = "")
    {
        log.Warn($"{page.Name} page not used: the server has no {page.Name} page{how}");
        return null;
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
    /// Whether the web view may load <paramref name="address"/>: the server's own scheme, host and port, and the handover's
    /// address or <paramref name="page"/>'s own path (helper pages spec §6.1; not another of the <c>/helper/</c> pages).
    /// Anything else is cancelled.
    /// </summary>
    public static bool MayNavigate(Uri address, Uri server, IHelperPage page) =>
        SameOrigin(address, server) && (Under(address, server, HandoverPath) || OnPage(address, server, page));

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
    /// Whether a load the web view finished reached the page: one that failed, or that ended anywhere else (the
    /// handover's own address answers a refused code with a page of its own, not a redirect), means the page won't come,
    /// and the native window opens without waiting out <see cref="PageTimeout"/>.
    /// </summary>
    public static bool Landed(bool success, Uri? address, Uri server, IHelperPage page) => success && OnPage(address, server, page);

    /// <summary>
    /// Whether <paramref name="address"/>, the web view's, is <paramref name="page"/>'s own: its path on the server, or
    /// it with a trailing <c>/</c>, and no other page's.
    /// </summary>
    public static bool OnPage(Uri? address, Uri server, IHelperPage page) =>
        address is not null && SameOrigin(address, server) && IsPath(address, server, page.Path);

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
    /// The script that hands the page the request once it's ready: <see cref="IHelperPage.RequestMessage"/> as one
    /// JavaScript string literal, written by the serialiser, so no name can end the literal or the script.
    /// </summary>
    public static string RequestScript(IHelperPage page) =>
        "window.healdanHelper.receive(" + JsonSerializer.Serialize(page.RequestMessage()) + ")";

    /// <summary>A message from the page that the helper acts on.</summary>
    public abstract record Message;

    /// <summary>The page has loaded and can take the request.</summary>
    public sealed record Ready : Message;

    /// <summary>The page is done: the window closes and the route answers <see cref="Value"/>.</summary>
    public sealed record Answer(JsonObject Value) : Message;

    /// <summary>
    /// The page's message <paramref name="text"/>, read while the web view is at <paramref name="address"/>; null, to be
    /// ignored, unless the address is <paramref name="page"/>'s own and the text is a JSON object with a known
    /// <c>type</c> whose fields are well formed. <c>ready</c> and <c>cancel</c> are read here; any other type goes to
    /// <see cref="IHelperPage.ReadAnswer"/>, which makes the answer itself: nothing else the page sends is copied into
    /// it. Never throws on any text.
    /// </summary>
    public static Message? Read(string text, Uri? address, Uri server, IHelperPage page)
    {
        if (!OnPage(address, server, page) || text is null || text.Length > MaxMessageLength)
            return null;
        try
        {
            return Parse(text, page);
        }
        // Not JSON, a duplicate name, or a lone surrogate, raw (ArgumentException) or escaped (InvalidOperationException)
        catch (Exception e) when (e is JsonException or ArgumentException or InvalidOperationException)
        {
            return null;
        }
    }

    /// <summary>
    /// Whether <paramref name="text"/> is one of <paramref name="page"/>'s answers (<see cref="IHelperPage.IsAnswerType"/>),
    /// taken or not, so one <see cref="Read"/> refused can be logged as such (without its content) and the trial's log
    /// explains a Save that did nothing. Never throws.
    /// </summary>
    public static bool IsAnswer(string? text, IHelperPage page)
    {
        if (text is null || text.Length > MaxMessageLength)
            return false;
        try
        {
            return JsonNode.Parse(text, documentOptions: Parsing) is JsonObject message
                && Text(message, "type") is { } type && page.IsAnswerType(type);
        }
        catch (Exception e) when (e is JsonException or ArgumentException or InvalidOperationException)
        {
            return false;
        }
    }

    /// <summary>
    /// Whether the page's window gives way to the native one after a message: an answer that <see cref="Read"/>
    /// refused (<paramref name="read"/> null). The page has then given its one answer and ended its session, so its
    /// window would be left with nothing working; any drift between the page's rules and the helper's ends at the
    /// native window instead. Any other message that isn't read is ignored, and the window stays.
    /// </summary>
    public static bool GivesWay(Message? read, string? text, IHelperPage page) => read is null && IsAnswer(text, page);

    private static Message? Parse(string text, IHelperPage page)
    {
        if (JsonNode.Parse(text, documentOptions: Parsing) is not JsonObject message)
            return null;
        Unescape(message);
        return Text(message, "type") switch
        {
            "ready" => new Ready(),
            "cancel" => new Answer(WindowAnswers.Cancel()),
            { } type => ReadAnswer(page, type, message),
            _ => null
        };
    }

    /// <summary>
    /// <paramref name="page"/>'s answer to a message, or null when its reader throws, whatever it throws: the page's
    /// window hears messages in an <c>async void</c> handler, where an exception would end the helper.
    /// </summary>
    private static Answer? ReadAnswer(IHelperPage page, string type, JsonObject message)
    {
        try
        {
            return page.ReadAnswer(type, message);
        }
        catch (Exception)
        {
            return null;
        }
    }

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

    /// <summary>The string at <paramref name="key"/> in <paramref name="message"/>; null when there's none or it isn't a string.</summary>
    internal static string? Text(JsonObject message, string key) =>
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

    /// <summary>
    /// Whether the address's path, resolved as <see cref="Under"/>'s is, is the server's own path and then
    /// <paramref name="path"/> exactly, or it and a trailing <c>/</c>.
    /// </summary>
    private static bool IsPath(Uri address, Uri server, string path)
    {
        var page = server.AbsolutePath.TrimEnd('/') + path;
        return address.AbsolutePath == page || address.AbsolutePath == page + "/";
    }
}
