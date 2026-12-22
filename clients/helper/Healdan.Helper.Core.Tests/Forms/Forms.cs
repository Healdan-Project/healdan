// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

using System.Text.Json;
using System.Text.Json.Nodes;

namespace Healdan.Helper.Core.Tests.Forms;

/// <summary>
/// The properties form as <c>GET /v1/folders/{id}/form</c> answers it for a folder inside matter 998.1, in the profile's
/// order: Client and Matter from the matter, Author and Typist the caller, Class inherited from Drafts, Subclass picked
/// by Class, Comments, an administrator's own date property, and an email field that comes from the message.
/// </summary>
public static class Forms
{
    private const string Matter = """{"id":10,"name":"998.1 – Healdan Demo","kind":"matter"}""";
    private const string Drafts = """{"id":12,"name":"Drafts","kind":"folder"}""";

    public static readonly string Page = $$"""
        {"items":[
          {"name":"client","label":"Client","type":"string","required":true,"editable":false,"value":"998 – Healdan","source":"inherited","inheritedFrom":{{Matter}},"options":null},
          {"name":"matter","label":"Matter","type":"string","required":true,"editable":false,"value":"998.1 – Healdan Demo","source":"inherited","inheritedFrom":{{Matter}},"options":null},
          {"name":"author","label":"Author","type":"user","required":true,"editable":true,"value":{"id":1,"name":"Robert Example"},"source":"default","inheritedFrom":null,"options":null},
          {"name":"typist","label":"Typist","type":"user","required":false,"editable":true,"value":{"id":1,"name":"Robert Example"},"source":"default","inheritedFrom":null,"options":null},
          {"name":"docclass","label":"Class","type":"string","required":true,"editable":true,"value":"Docs","source":"inherited","inheritedFrom":{{Drafts}},
           "options":[{"value":"Docs","label":"Docs","class":null},{"value":"Letters","label":"Letters","class":null}]},
          {"name":"docsubclass","label":"Subclass","type":"string","required":false,"editable":true,"value":"Draft","source":"inherited","inheritedFrom":{{Drafts}},
           "options":[{"value":"Draft","label":"Draft","class":"Docs"},{"value":"Final","label":"Final","class":"Docs"},{"value":"Outgoing","label":"Outgoing","class":"Letters"}]},
          {"name":"comments","label":"Comments","type":"string","required":false,"editable":true,"value":null,"source":null,"inheritedFrom":null,"options":null},
          {"name":"deadline","label":"Deadline","type":"date","required":false,"editable":true,"value":null,"source":null,"inheritedFrom":null,"options":null},
          {"name":"pages","label":"Pages","type":"integer","required":false,"editable":true,"value":null,"source":null,"inheritedFrom":null,"options":null},
          {"name":"emailfrom","label":"From","type":"string","required":false,"editable":false,"value":null,"source":null,"inheritedFrom":null,"options":null}
        ],"offset":0,"limit":10,"total":10}
        """;

    /// <summary>The form, with <paramref name="change"/> made to its fields first (by name).</summary>
    public static JsonElement Form(Action<Dictionary<string, JsonObject>>? change = null)
    {
        var page = JsonNode.Parse(Page)!.AsObject();
        var fields = page["items"]!.AsArray().Select(f => f!.AsObject()).ToDictionary(f => (string)f["name"]!);
        change?.Invoke(fields);
        return JsonDocument.Parse(page.ToJsonString()).RootElement.Clone();
    }

    /// <summary>
    /// The form as a server with Properties by Class answers it: <see cref="Form"/> with an Invoice Class to pick,
    /// <c>classWhenBlank</c>, every field's <c>classes</c> and an Invoice No property for <paramref name="classes"/>,
    /// ahead of Class in the profile's order.
    /// </summary>
    public static JsonElement ByClass(string? docClass, string classWhenBlank = "Docs", string? invoiceNo = null,
        string[]? classes = null, bool required = false)
    {
        var page = JsonNode.Parse(Form().GetRawText())!.AsObject();
        var items = page["items"]!.AsArray();
        foreach (var item in items)
            item!["classes"] = null;
        var docclass = items.Single(f => (string)f!["name"]! == "docclass")!;
        docclass["value"] = docClass;
        items.Single(f => (string)f!["name"]! == "docsubclass")!["value"] = null; // Draft is a Docs Subclass
        docclass["options"]!.AsArray().Add(JsonNode.Parse("""{"value":"Invoice","label":"Invoice","class":null}"""));
        var field = JsonNode.Parse("""{"name":"invoiceno","label":"Invoice No","type":"string","editable":true,"source":null,"inheritedFrom":null,"options":null}""")!;
        field["required"] = required;
        field["value"] = invoiceNo;
        field["classes"] = new JsonArray([.. (classes ?? ["Invoice"]).Select(c => (JsonNode)c)]);
        items.Insert(2, field);
        page["classWhenBlank"] = classWhenBlank;
        return Json(page.ToJsonString());
    }

    public static JsonElement Json(string json) => JsonDocument.Parse(json).RootElement.Clone();
}
