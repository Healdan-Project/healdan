// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

using System.Globalization;
using System.Text.Json;
using System.Text.Json.Nodes;
using Healdan.Helper.Core.Api;

namespace Healdan.Helper.Core.Forms;

/// <summary>
/// The properties form's rules (spec §5.8), free of windows: the Save window's right pane for a new document
/// (<c>GET /v1/folders/{id}/form</c>), and the Properties window for an open one (<c>GET …/properties</c>).
/// <list type="bullet">
/// <item>Client and Matter come from the matter, as do the other fields the server marks not editable: they're shown,
/// never sent.</item>
/// <item>A Subclass is picked from its Class's: choosing a Class narrows the list, and drops a Subclass of another.</item>
/// <item>A property that applies to some Classes is in the form only while the form's Class is one of them: the Class
/// field's value, or the page's <c>classWhenBlank</c> while that is blank. One left out isn't shown, required, sent,
/// or prefilled; what was typed in it for another folder waits for a form that has it. One a Class change brings in may
/// have a value the server keeps hidden, so it isn't required either. One that leaves as the Class changes goes back to what the server sent, its problem with it, so
/// what was typed isn't there if it enters again. An older server names no Classes, so every field is in.</item>
/// <item>A date is a calendar date (spec §9.10): it shows the UTC date of what the server holds, and a date set here is
/// sent as midnight UTC, so it reads the same in any time zone.</item>
/// <item>Text is at most <see cref="MaxText"/> characters, as the API takes it.</item>
/// <item><see cref="Values"/> holds only what the user changed: the server ignores a value sent as it is, but sending
/// only changes keeps a filing's inherited values inherited.</item>
/// </list>
/// </summary>
public sealed class FormModel
{
    public const int MaxText = 4000;
    public const string ClientField = "client";
    public const string MatterField = "matter";
    public const string ClassField = "docclass";

    /// <summary>A new document is a new document: the original's legacy doc # isn't its own.</summary>
    private const string LegacyDocNumberField = "legacydocnum";

    internal static readonly JsonElement Null = JsonDocument.Parse("null").RootElement.Clone();

    /// <summary>A yes-or-no list's choices, with the values <see cref="SetText"/> reads.</summary>
    private static readonly IReadOnlyList<Option> YesNo = [new("true", "Yes", null), new("false", "No", null)];

    private readonly List<FormField> _fields;

    /// <summary>The Class the object has while its Class field is blank; null when the form wasn't told, and no field is left out.</summary>
    private readonly string? _classWhenBlank;

    /// <summary>The fields in the form for the Class it opened with, whose values the server sent.</summary>
    private readonly HashSet<FormField> _opened;

    /// <summary>Values taken from another form that this one's Class leaves out, by name, for the next folder's form.</summary>
    private readonly Dictionary<string, JsonElement> _aside = [];

    /// <param name="form">
    /// A <c>ProfileFieldPage</c> as the API answers it, or its <c>items</c>, which say nothing of the Class, so every
    /// field is in the form.
    /// </param>
    public FormModel(JsonElement form)
    {
        var items = form.ValueKind == JsonValueKind.Object && form.TryGetProperty("items", out var page) ? page : form;
        if (items.ValueKind != JsonValueKind.Array)
            throw new ArgumentException("The form has no fields.", nameof(form));
        _fields = [.. items.EnumerateArray().Select(item => new FormField(item.Deserialize<ProfileField>(HealdanApi.Json)!))];
        if (form.ValueKind == JsonValueKind.Object && form.TryGetProperty("classWhenBlank", out var blank) && blank.ValueKind == JsonValueKind.String)
            _classWhenBlank = blank.GetString();
        _opened = [.. _fields.Where(Applies)];
    }

    /// <summary>Raised when a value or a problem changes, on the thread that changed it.</summary>
    public event Action? Changed;

    /// <summary>Every field, in the profile's order.</summary>
    public IReadOnlyList<FormField> Fields => _fields;

    /// <summary>
    /// The fields a form shows: of those its Class has, every one that can be changed or has a value. A new document's
    /// email fields come from a message and can't be typed in, so they stay out of the way. It follows the Class as
    /// it's changed.
    /// </summary>
    public IReadOnlyList<FormField> Shown => [.. _fields.Where(f => (f.Editable || f.HasValue) && Applies(f))];

    private bool Applies(FormField field) =>
        _classWhenBlank is null || field.Classes is null || field.Classes.Contains(FormClass ?? _classWhenBlank);

    /// <summary>What the Class field has now; null while it's blank.</summary>
    private string? FormClass =>
        Field(ClassField) is { HasValue: true } c && c.Value.ValueKind == JsonValueKind.String ? c.Value.GetString() : null;

    public FormField? Field(string name) => _fields.FirstOrDefault(f => f.Name == name);

    /// <summary>Sets a field's value as JSON, in the form the API sends it. A field that can't be changed is left alone.</summary>
    public void Set(string name, JsonElement value)
    {
        if (Field(name) is not { Editable: true } field)
            return;
        var normal = FormField.Normal(value);
        if (field.Type == "date" && normal.ValueKind == JsonValueKind.String)
        {
            if (CalendarDate(normal) is not { } date)
            {
                Problem(field, $"{field.Label} takes a date such as 2026-10-24.");
                return;
            }
            normal = Json(Midnight(date));
        }
        else if (normal.ValueKind == JsonValueKind.String && normal.GetString()!.Trim().Length == 0)
            normal = Null;
        Put(field, normal, normal.ValueKind == JsonValueKind.String && normal.GetString()!.Length > MaxText
            ? $"{field.Label} takes at most {MaxText} characters."
            : null);
    }

    /// <summary>
    /// Sets a field from what was typed or picked, read as its type: a date as <c>2026-10-24</c>, numbers in the
    /// invariant form. What can't be read is kept as the field's <see cref="FormField.Problem"/>, and blocks saving.
    /// Blank text clears the field.
    /// </summary>
    public void SetText(string name, string? text)
    {
        if (Field(name) is not { Editable: true } field)
            return;
        if (string.IsNullOrWhiteSpace(text))
        {
            Put(field, Null, null);
            return;
        }
        var t = text.Trim();
        switch (field.Type)
        {
            case "integer" or "folder" or "document":
                if (long.TryParse(t, NumberStyles.Integer, CultureInfo.InvariantCulture, out var whole))
                    Put(field, Json(whole), null);
                else
                    Problem(field, $"{field.Label} takes a whole number.");
                break;
            case "decimal":
                if (decimal.TryParse(t, NumberStyles.Number, CultureInfo.InvariantCulture, out var number))
                    Put(field, Json(number), null);
                else
                    Problem(field, $"{field.Label} takes a number such as 12.5.");
                break;
            case "boolean":
                if (t.ToLowerInvariant() is "true" or "yes" or "false" or "no")
                    Put(field, Json(t.ToLowerInvariant() is "true" or "yes"), null);
                else
                    Problem(field, $"{field.Label} takes yes or no.");
                break;
            case "date":
                if (DateOnly.TryParseExact(t, "yyyy-MM-dd", CultureInfo.InvariantCulture, DateTimeStyles.None, out var date))
                    Put(field, Json(Midnight(date)), null);
                else
                    Problem(field, $"{field.Label} takes a date such as 2026-10-24.");
                break;
            case "user":
                Problem(field, $"Pick someone for {field.Label}.");
                break;
            default:
                Set(name, Json(text));
                break;
        }
    }

    /// <summary>Sets a user field to the user with <paramref name="id"/>, or clears it when that's null.</summary>
    public void SetUser(string name, long? id, string? displayName)
    {
        if (Field(name) is not { Editable: true, Type: "user" } field)
            return;
        Put(field, id is { } n ? Json(new JsonObject { ["id"] = n, ["name"] = displayName }) : Null, null);
    }

    /// <summary>
    /// The values to pick for the field: a Subclass's only its Class's, none until a Class is chosen. A yes-or-no list's
    /// (<see cref="FormField.IsYesNoList"/>) are Yes and No.
    /// </summary>
    public IReadOnlyList<Option> OptionsFor(string name)
    {
        if (Field(name) is { IsYesNoList: true })
            return YesNo;
        var options = Field(name)?.Options;
        if (options is null)
            return [];
        if (options.All(o => o.Class is null))
            return options;
        var chosen = FormClass;
        return [.. options.Where(o => o.Class is not null && o.Class == chosen)];
    }

    /// <summary>
    /// Save to Healdan: a folder that takes documents is chosen, every required field has a value, and nothing is wrong. A
    /// field a Class change brought in may have a value the server keeps hidden, so the server says if it's missing.
    /// </summary>
    public bool CanSave(bool folderCanFile) =>
        folderCanFile && _fields.Where(Applies).All(f => (!f.Required || f.HasValue || !_opened.Contains(f)) && f.Problem is null);

    /// <summary>The Properties window's Save: something changed, nothing is wrong, and no required field changed to empty.</summary>
    public bool CanPatch()
    {
        var changed = Changes().ToList();
        return changed.Count > 0 && _fields.Where(Applies).All(f => f.Problem is null) && changed.All(f => !f.Required || f.HasValue);
    }

    /// <summary>
    /// What the user changed, by name, as filing's <c>properties</c> and <c>PATCH</c>'s <c>values</c> take it: a user
    /// by its id, a cleared field as null. Fields that can't be changed are never in it, nor any the form's Class leaves out.
    /// </summary>
    public JsonObject Values()
    {
        var values = new JsonObject();
        foreach (var field in Changes())
        {
            values[field.Name] = field.Value.ValueKind == JsonValueKind.Null ? null
                : field.Type == "user" && field.UserId is { } id ? new JsonObject { ["id"] = id }
                : JsonNode.Parse(field.Value.GetRawText());
        }
        return values;
    }

    /// <summary>
    /// The user moved to another folder: what they changed in <paramref name="previous"/> carries over to this form, with
    /// what that one's Class left out of an earlier folder's.
    /// </summary>
    public void Carry(FormModel previous) =>
        Take(previous._aside.Select(a => (a.Key, a.Value)).Concat(previous.Changes().Select(f => (f.Name, f.Value))));

    /// <summary>
    /// Save as New Document (spec §5.5): the new document starts with the original's values, from its
    /// <paramref name="properties"/>. Only those that differ from what this folder gives are sent. Not its legacy doc #.
    /// </summary>
    public void Prefill(FormModel properties) =>
        Take(properties._fields.Where(f => f.Name != LegacyDocNumberField && properties.Applies(f)).Select(f => (f.Name, f.Value)));

    /// <summary>
    /// Another form's values, for the fields this one has. The Class goes first, as it says which those are: a field
    /// the Class brings in later starts as the server sent it, and the value for it waits for the next folder's form.
    /// </summary>
    private void Take(IEnumerable<(string Name, JsonElement Value)> others)
    {
        foreach (var (name, value) in others.OrderBy(o => o.Name != ClassField).ToList())
            if (Field(name) is { Editable: true } here)
            {
                if (Applies(here))
                    Put(here, value, null);
                else
                    _aside[name] = value;
            }
    }

    /// <summary>The fields to send: those the form's Class has that the user changed.</summary>
    private IEnumerable<FormField> Changes() => _fields.Where(f => IsChanged(f) && Applies(f));

    /// <summary>The server refused the field's value (a <c>422</c>): its words stay on the field until it's changed.</summary>
    public void Refused(string name, string detail)
    {
        if (Field(name) is { } field)
            Problem(field, detail);
    }

    /// <summary>The UTC date of a timestamp the API sent, or of a date typed as <c>2026-10-24</c>; null for anything else.</summary>
    public static DateOnly? CalendarDate(JsonElement value)
    {
        if (value.ValueKind != JsonValueKind.String)
            return null;
        var text = value.GetString()!.Trim();
        if (DateOnly.TryParseExact(text, "yyyy-MM-dd", CultureInfo.InvariantCulture, DateTimeStyles.None, out var plain))
            return plain;
        return DateTimeOffset.TryParse(text, CultureInfo.InvariantCulture, DateTimeStyles.AssumeUniversal, out var at)
            ? DateOnly.FromDateTime(at.UtcDateTime)
            : null;
    }

    private static string Midnight(DateOnly date) => date.ToString("yyyy-MM-dd", CultureInfo.InvariantCulture) + "T00:00:00Z";

    private bool IsChanged(FormField field) => field.Editable && !Same(field, field.Original, field.Value);

    private static bool Same(FormField field, JsonElement a, JsonElement b)
    {
        var (aNull, bNull) = (a.ValueKind == JsonValueKind.Null, b.ValueKind == JsonValueKind.Null);
        if (aNull || bNull)
            return aNull && bNull;
        return field.Type switch
        {
            "user" => UserIdOf(a) == UserIdOf(b),
            "date" => CalendarDate(a) is { } x && x == CalendarDate(b),
            _ when a.ValueKind == JsonValueKind.Number && b.ValueKind == JsonValueKind.Number => a.GetDecimal() == b.GetDecimal(),
            _ => a.ValueKind == b.ValueKind && a.GetRawText() == b.GetRawText()
        };
    }

    private static long? UserIdOf(JsonElement value) =>
        value.ValueKind == JsonValueKind.Object && value.TryGetProperty("id", out var id) && id.TryGetInt64(out var n) ? n
        : value.ValueKind == JsonValueKind.Number && value.TryGetInt64(out var bare) ? bare
        : null;

    private void Put(FormField field, JsonElement value, string? problem)
    {
        var classChanges = field.Name == ClassField;
        var had = classChanges ? _fields.Where(Applies).ToList() : [];
        field.Value = value;
        field.Problem = problem;
        _aside.Remove(field.Name); // what's put in it now takes the place of what waited
        if (classChanges)
        {
            NarrowSubclasses();
            Drop(had.Where(f => !Applies(f)));
        }
        Changed?.Invoke();
    }

    /// <summary>The fields that left the form as its Class changed: what the user had in them goes.</summary>
    private static void Drop(IEnumerable<FormField> left)
    {
        foreach (var field in left)
            (field.Value, field.Problem) = (field.Original, null);
    }

    private void Problem(FormField field, string problem)
    {
        field.Problem = problem;
        Changed?.Invoke();
    }

    /// <summary>A Class was chosen: a Subclass that belongs to another Class goes.</summary>
    private void NarrowSubclasses()
    {
        foreach (var field in _fields.Where(f => f.Options?.Any(o => o.Class is not null) == true && f.HasValue))
        {
            var value = field.Value.ValueKind == JsonValueKind.String ? field.Value.GetString() : null;
            if (!OptionsFor(field.Name).Any(o => o.Value == value))
            {
                field.Value = Null;
                field.Problem = null;
            }
        }
    }

    private static JsonElement Json<T>(T value) => JsonSerializer.SerializeToElement(value, HealdanApi.Json);
}
