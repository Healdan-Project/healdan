// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

using System.Text.Json.Nodes;
using Healdan.Helper.Core.Ui;

namespace Healdan.Helper.Windows;

/// <summary>The native Open window as the route reads it once it has closed: an interface so the tests can stand a fake in.</summary>
internal interface IOpenWindow
{
    /// <summary>What the window answers the route.</summary>
    JsonObject Answer { get; }

    /// <summary>What it chose to open; null when nothing was chosen.</summary>
    OpenChoice? Chosen { get; }
}
