// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

using System.Globalization;
using System.Text.Json;
using Avalonia.Controls;
using Avalonia.Threading;
using Avalonia.VisualTree;
using Healdan.Helper.Core.Api;
using Healdan.Helper.Core.Forms;
using Healdan.Helper.Windows;

namespace Healdan.Helper.Tests.Windows;

/// <summary>The properties form's controls (spec §5.5), for a Mac, as the app's other window tests are.</summary>
public sealed class PropertiesFormTests
{
    private const string DateForm = """
        {"items":[
          {"name":"emailsent","label":"Sent","type":"date","required":false,"editable":true,"value":"2026-03-03T00:00:00Z","source":null,"inheritedFrom":null,"options":null}
        ],"offset":0,"limit":10,"total":1}
        """;

    /// <summary>Builds the form under <paramref name="culture"/>, as the computer's region, and returns its date picker's format.</summary>
    private static string PickerFormat(string culture) => Headless.Run(() =>
    {
        var was = CultureInfo.CurrentCulture;
        CultureInfo.CurrentCulture = new CultureInfo(culture);
        try
        {
            var form = new PropertiesForm(new FormModel(JsonDocument.Parse(DateForm).RootElement.Clone()), new HealdanApi(new Uri("https://healdan.test")));
            var window = new Window { Content = form.View };
            window.Show();
            var picker = window.GetVisualDescendants().OfType<CalendarDatePicker>().Single();
            window.Close();
            return picker.CustomDateFormatString;
        }
        finally
        {
            CultureInfo.CurrentCulture = was;
        }
    });

    private const string ClassForm = """
        {"items":[
          {"name":"docclass","label":"Class","type":"string","required":false,"editable":true,"value":"Letters","source":null,"inheritedFrom":null,"classes":null,
           "options":[{"value":"Invoice","label":"Invoice","class":null},{"value":"Letters","label":"Letters","class":null}]},
          {"name":"invoiceno","label":"Invoice No","type":"string","required":false,"editable":true,"value":null,"source":null,"inheritedFrom":null,"classes":["Invoice"],"options":null}
        ],"offset":0,"limit":10,"total":2,"classWhenBlank":"Invoice"}
        """;

    [MacFact]
    public void TheRowsFollowTheClass() => Headless.Run(() =>
    {
        var model = new FormModel(JsonDocument.Parse(ClassForm).RootElement.Clone());
        var form = new PropertiesForm(model, new HealdanApi(new Uri("https://healdan.test")));
        var window = new Window { Content = form.View };
        window.Show();
        bool Shows() => window.GetVisualDescendants().OfType<TextBlock>().Any(t => t.Text == "Invoice No" && t.IsEffectivelyVisible);
        Assert.False(Shows());

        var list = window.GetVisualDescendants().OfType<ComboBox>().Single();
        list.SelectedItem = list.Items.Cast<object>().Single(i => i.ToString()!.Contains("Invoice"));
        window.UpdateLayout();
        Assert.True(Shows());

        model.SetText("docclass", "Letters");
        window.UpdateLayout();
        Assert.False(Shows());

        model.SetText("docclass", null); // blank: the page's classWhenBlank
        window.UpdateLayout();
        Assert.True(Shows());

        // What's typed goes when the field leaves: its box is empty when it's back.
        TextBox Box() => window.GetVisualDescendants().OfType<TextBox>().Single(b => b.IsEffectivelyVisible);
        Box().Text = "INV-1";
        Dispatcher.UIThread.RunJobs(); // TextChanged is posted
        Assert.Equal("INV-1", model.Field("invoiceno")!.Text);
        model.SetText("docclass", "Letters");
        Dispatcher.UIThread.RunJobs();
        model.SetText("docclass", "Invoice");
        window.UpdateLayout();
        Dispatcher.UIThread.RunJobs();
        Assert.Equal("", Box().Text ?? "");
        Assert.False(model.Values().ContainsKey("invoiceno"));
        window.Close();
        return true;
    });

    private const string YesNoForm = """
        {"items":[
          {"name":"paid","label":"Paid","type":"boolean","required":false,"editable":true,"value":false,"source":null,"inheritedFrom":null,"classes":["Invoice"],"options":null},
          {"name":"urgent","label":"Urgent","type":"boolean","required":false,"editable":true,"value":null,"source":null,"inheritedFrom":null,"classes":null,"options":null}
        ],"offset":0,"limit":10,"total":2,"classWhenBlank":"Invoice"}
        """;

    [MacFact]
    public void AYesOrNoForSomeClassesIsAListAndOneForEveryClassATickBox() => Headless.Run(() =>
    {
        var model = new FormModel(JsonDocument.Parse(YesNoForm).RootElement.Clone());
        var form = new PropertiesForm(model, new HealdanApi(new Uri("https://healdan.test")));
        var window = new Window { Content = form.View };
        window.Show();

        Assert.Single(window.GetVisualDescendants().OfType<CheckBox>());
        var list = window.GetVisualDescendants().OfType<ComboBox>().Single();
        var choices = list.Items.Cast<object>().ToList();
        Assert.Equal(3, choices.Count); // the empty choice, Yes, No
        Assert.Same(choices[2], list.SelectedItem);
        Assert.Contains("No", choices[2].ToString());

        list.SelectedItem = choices[0];
        Assert.False(model.Field("paid")!.HasValue);
        list.SelectedItem = choices[1];
        Assert.Equal("""{"paid":true}""", model.Values().ToJsonString());
        window.Close();
        return true;
    });

    [MacFact]
    public void ARequiredYesOrNoListOffersNoEmptyChoice() => Headless.Run(() =>
    {
        const string required = """
            {"items":[
              {"name":"paid","label":"Paid","type":"boolean","required":true,"editable":true,"value":null,"source":null,"inheritedFrom":null,"classes":["Invoice"],"options":null}
            ],"offset":0,"limit":10,"total":1,"classWhenBlank":"Invoice"}
            """;
        var model = new FormModel(JsonDocument.Parse(required).RootElement.Clone());
        var form = new PropertiesForm(model, new HealdanApi(new Uri("https://healdan.test")));
        var window = new Window { Content = form.View };
        window.Show();

        var list = window.GetVisualDescendants().OfType<ComboBox>().Single();
        Assert.Equal(2, list.Items.Count);
        Assert.Null(list.SelectedItem);

        list.SelectedItem = list.Items[1];
        Assert.Equal("""{"paid":false}""", model.Values().ToJsonString());
        window.Close();
        return true;
    });

    [MacFact]
    public void ADatePropertyIsWrittenInTheRegionsOrder()
    {
        Assert.Equal("MMM d, yyyy", PickerFormat("en-US"));
        Assert.Equal("d MMM yyyy", PickerFormat("en-GB"));
    }
}
