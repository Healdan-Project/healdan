// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

using System.Text.Json.Nodes;
using Avalonia.Controls;
using Healdan.Helper.Core.Ui;

namespace Healdan.Helper.Windows;

/// <summary>
/// What <see cref="AppWindows"/> asks of a helper page's window (<see cref="HelperPageWindow"/>, or a test's): its answer
/// once it has closed, and a way to give up on one that never showed. An interface so the switch to the native window
/// can be tested without a web view.
/// </summary>
internal interface IPageWindow
{
    /// <summary>The window itself, which <see cref="AppWindows"/> shows: the page window is one, so nothing is cast.</summary>
    Window Window { get; }

    /// <summary>What the window answers the route: Cancel until the page answers, or <see cref="HelperPageBridge.Fallback"/>.</summary>
    JsonObject Answer { get; }

    /// <summary>The switch gave up on the window, as showing it failed: nothing more of it is heard, and it closes if it's up.</summary>
    void Abandon();
}
