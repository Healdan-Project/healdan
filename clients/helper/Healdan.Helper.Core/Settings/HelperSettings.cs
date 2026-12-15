// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

using System.Text.Json;
using System.Text.Json.Serialization;

namespace Healdan.Helper.Core.Settings;

/// <summary>
/// The helper's settings (<c>settings.json</c>). Never the password or the token: those live in memory for one call and
/// in the keychain.
/// </summary>
public sealed class HelperSettings
{
    private static readonly JsonSerializerOptions Json = new(JsonSerializerDefaults.Web) { WriteIndented = true };

    /// <summary>One <see cref="Update"/> at a time in this process, so two changes can't lose each other.</summary>
    private static readonly object Writing = new();

    /// <summary>The server's address, such as <c>https://healdan.example</c>.</summary>
    public string? Server { get; set; }

    /// <summary>What the helper last did about its LibreOffice extension, and which way worked (spec §5.12).</summary>
    public ExtensionRecord? Extension { get; set; }

    /// <summary>
    /// The helper has registered itself to start at sign-in (macOS's login item), which it does once, after the first
    /// sign-in. Turning it off in System Settings is the user's choice, so it isn't registered again.
    /// </summary>
    public bool LoginItemRegistered { get; set; }

    /// <summary>
    /// The helper has offered Set Up Microsoft Office (M3.5 spec §5.13), which it does once, at the first start that finds
    /// Word, Excel, PowerPoint or Outlook installed and the certificate not yet trusted. After that it is in the menu and Settings,
    /// not shown again unasked.
    /// </summary>
    public bool OfficeSetUpOffered { get; set; }

    /// <summary>
    /// The app the user chose for each kind of file (<see cref="FileKinds"/>, by its label): <c>LibreOffice</c> or
    /// <c>Microsoft Office</c>. Null, or a kind left out, is the default (<see cref="AppChooser"/>).
    /// </summary>
    public Dictionary<string, string>? Kinds { get; set; }

    /// <summary>
    /// The programs (<c>Word</c>, <c>Excel</c>, <c>PowerPoint</c>) the helper has told, before their first save into
    /// Copies, how to give them access to it (<see cref="Office.CopiesNotice"/>). Null in a file from before it was kept.
    /// </summary>
    public List<string>? CopiesAnnounced { get; set; }

    /// <summary>
    /// Save to Healdan, Open from Healdan and Properties open the server's Save, Open and Properties pages in a web view of
    /// the helper's on macOS, in place of their native windows (helper pages spec §6.4). True
    /// unless set to <c>false</c> by hand, for testing: the Settings window doesn't show it. Only <c>false</c> is
    /// written (<see cref="ServerPagesInFile"/>), so a later release can still change the default.
    /// </summary>
    [JsonIgnore]
    public bool ServerPages { get; set; } = true;

    /// <summary>
    /// <see cref="ServerPages"/> as <c>settings.json</c> holds it: <c>false</c>, or left out while the pages are on, so
    /// the default isn't written into every file. A <c>true</c> set by hand is read, and left out at the next save.
    /// </summary>
    [JsonPropertyName("serverPages")]
    [JsonIgnore(Condition = JsonIgnoreCondition.WhenWritingNull)]
    public bool? ServerPagesInFile
    {
        get => ServerPages ? null : false;
        set => ServerPages = value ?? true;
    }

    /// <summary>
    /// The app chosen for the kind with this label, or null when none was, or when the settings name one that isn't an
    /// app the helper opens copies in (an older or edited file): that is no choice.
    /// </summary>
    public string? ChosenApp(string kindLabel)
    {
        if (Kinds is null || !Kinds.TryGetValue(kindLabel, out var app))
            return null;
        return app is Cycle.LibreOfficeApp.AppName or Office.MicrosoftOfficeApp.AppName ? app : null;
    }

    /// <summary>
    /// Loads the settings, changes them and saves them, with no other <see cref="Update"/> in between. A file that is there
    /// but can't be read (a hand edit with a typo, say) is left as it is, unchanged, so the settings it holds aren't lost
    /// to empty ones: the change isn't saved until the file is mended or removed.
    /// </summary>
    public static void Update(HelperPaths paths, Action<HelperSettings> change)
    {
        lock (Writing)
        {
            if (Read(paths) is not { } settings)
                return;
            change(settings);
            settings.Save(paths);
        }
    }

    /// <summary>The saved settings, or empty ones when there are none or the file can't be read.</summary>
    public static HelperSettings Load(HelperPaths paths) => Read(paths) ?? new HelperSettings();

    /// <summary>
    /// Why <c>settings.json</c> can't be read, or null when it can, or isn't there. Such a file reads as empty settings
    /// (<see cref="Load"/>) and is never written over (<see cref="Update"/>), so the helper says why in its log as it starts.
    /// </summary>
    public static string? Unreadable(HelperPaths paths) =>
        Read(paths, out var problem) is null ? $"{problem!.GetType().Name}: {problem.Message}" : null;

    private static HelperSettings? Read(HelperPaths paths) => Read(paths, out _);

    /// <summary>The saved settings, empty ones when there's no file, or null when the file is there but can't be read.</summary>
    private static HelperSettings? Read(HelperPaths paths, out Exception? problem)
    {
        problem = null;
        try
        {
            return JsonSerializer.Deserialize<HelperSettings>(File.ReadAllText(paths.Settings), Json) ?? new HelperSettings();
        }
        catch (Exception e) when (e is FileNotFoundException or DirectoryNotFoundException)
        {
            return new HelperSettings();
        }
        catch (Exception e) when (e is IOException or JsonException or UnauthorizedAccessException)
        {
            problem = e;
            return null;
        }
    }

    /// <summary>Written whole through a temporary file renamed over the old one, so a crash leaves either.</summary>
    public void Save(HelperPaths paths)
    {
        Directory.CreateDirectory(paths.Support);
        var temp = paths.Settings + $".{Guid.NewGuid():N}.tmp";
        try
        {
            File.WriteAllText(temp, JsonSerializer.Serialize(this, Json));
            File.Move(temp, paths.Settings, overwrite: true);
        }
        finally
        {
            File.Delete(temp);
        }
    }
}
