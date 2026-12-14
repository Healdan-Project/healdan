// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

using Healdan.Helper.Core.Cycle;
using Healdan.Helper.Core.Office;

namespace Healdan.Helper.Core.Settings;

/// <summary>
/// Which app a new copy of a file opens in (M3.5 spec §5.10): <see cref="LibreOfficeApp.AppName"/>,
/// <see cref="MicrosoftOfficeApp.AppName"/>, or <see cref="DefaultApp.AppName"/> (the system's default app, read-only) for a
/// file no office app edits. For a Microsoft format or an older one it is the user's choice for the file's kind
/// (<see cref="HelperSettings.Kinds"/>), else the system's default app for the kind's main format when that is Microsoft
/// Office, else LibreOffice; an OpenDocument file is LibreOffice's whatever the choice. Only an installed app is chosen:
/// the other one stands in for one that isn't, and the default app for both missing. The settings are read at each call, so a
/// change takes effect with the next copy opened.
/// A PDF is <see cref="CoffeePdfApp.AppName"/>'s while CoffeePDF is installed with Healdan support on, else the default
/// app's (M3.6 spec §4.3).
/// </summary>
/// <param name="settings">The helper's settings, kept by reference.</param>
/// <param name="installed">Which apps are installed.</param>
/// <param name="systemDefaultApp">
/// The app the system opens an extension with (given without its dot, such as <c>docx</c>): <c>Microsoft Office</c>,
/// <c>LibreOffice</c> or null for anything else, Pages for instance.
/// </param>
/// <param name="coffeePdfOn">
/// Whether CoffeePDF's Healdan support is on (<see cref="CoffeePdfSettings"/>), read when the chooser is made.
/// </param>
public sealed class AppChooser(HelperSettings settings, InstalledApps installed, Func<string, string?> systemDefaultApp,
    bool coffeePdfOn = false)
{
    private static readonly string[] OpenDocumentExtensions = [".odt", ".ott", ".ods", ".odp", ".odg"];

    public string For(string fileName)
    {
        if (PdfFiles.Is(fileName))
            return CoffeePdfAvailable ? CoffeePdfApp.AppName : DefaultApp.AppName;
        if (FileKinds.OfFile(fileName) is not { } kind)
            return DefaultApp.AppName;

        var microsoftOffice = MicrosoftOfficeApp.ProgramFor(fileName) is { } program && installed.Has(program);
        var preferred = IsOpenDocument(fileName)
            ? LibreOfficeApp.AppName
            : settings.ChosenApp(kind.Label) ?? SystemsChoice(kind) ?? LibreOfficeApp.AppName;
        var (first, second) = preferred == MicrosoftOfficeApp.AppName
            ? (microsoftOffice ? MicrosoftOfficeApp.AppName : null, installed.LibreOffice ? LibreOfficeApp.AppName : null)
            : (installed.LibreOffice ? LibreOfficeApp.AppName : null, microsoftOffice ? MicrosoftOfficeApp.AppName : null);
        return first ?? second ?? DefaultApp.AppName;
    }

    /// <summary>CoffeePDF is installed and its Healdan support is on (M3.6 spec §4.2): new copies of PDFs open in it.</summary>
    public bool CoffeePdfAvailable => installed.CoffeePdf && coffeePdfOn;

    /// <summary>CoffeePDF is installed with its Healdan support off, so Settings say how to turn it on (M3.6 spec §4.4).</summary>
    public bool CoffeePdfSupportOff => installed.CoffeePdf && !coffeePdfOn;

    /// <summary>
    /// Whether a new copy of the file opens read-only, as it goes to the system's default app: what the Open window forces
    /// and says (M3.6 spec §5.2).
    /// </summary>
    public bool OpensReadOnly(string fileName) => For(fileName) == DefaultApp.AppName;

    /// <summary>
    /// The extensions, lower case with their dot, that open for editing: each of <see cref="FileKinds.All"/>'s and
    /// <c>.pdf</c> that <see cref="OpensReadOnly"/> says no to. The Open page judges read-only by them, so it agrees with
    /// the window it replaces, CoffeePDF's setting for PDFs included.
    /// </summary>
    public IReadOnlyList<string> Editable() =>
        [.. FileKinds.All.SelectMany(k => k.Extensions).Append(".pdf")
            .Select(e => e.ToLowerInvariant()).Distinct().Where(e => !OpensReadOnly("a" + e))];

    /// <summary>
    /// The app a new copy of a file of this kind opens in, as <see cref="For"/> says for the kind's first extension: what
    /// Settings show for the kind.
    /// </summary>
    public string ForKind(FileKind kind) => For("a" + kind.Extensions[0]);

    /// <summary>
    /// The apps Settings offer for a kind, in the order LibreOffice, Microsoft Office: only those installed, and Microsoft
    /// Office only for a kind its programs open (not Drawings). Empty when neither is. <see cref="ForKind"/> is one of
    /// them whenever there are any.
    /// </summary>
    public IReadOnlyList<string> Offered(FileKind kind)
    {
        var apps = new List<string>(2);
        if (installed.LibreOffice)
            apps.Add(LibreOfficeApp.AppName);
        if (kind.MainFormat is { } format && MicrosoftOfficeApp.ProgramFor("a." + format) is { } program && installed.Has(program))
            apps.Add(MicrosoftOfficeApp.AppName);
        return apps;
    }

    /// <summary>Microsoft Office when it is what the system opens the kind's main format with; null otherwise, and for a kind Office doesn't open.</summary>
    private string? SystemsChoice(FileKind kind) =>
        kind.MainFormat is { } format && systemDefaultApp(format) == MicrosoftOfficeApp.AppName ? MicrosoftOfficeApp.AppName : null;

    private static bool IsOpenDocument(string fileName) =>
        OpenDocumentExtensions.Contains(Path.GetExtension(fileName), StringComparer.OrdinalIgnoreCase);
}
