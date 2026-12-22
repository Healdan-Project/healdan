// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

using System.Text.Json;
using Healdan.Helper.Core.Forms;
using static Healdan.Helper.Core.Tests.Forms.Forms;

namespace Healdan.Helper.Core.Tests.Forms;

/// <summary>
/// The properties form's rules (spec §5.8), free of windows. Its date test changes the process's time zone, so the
/// class runs on its own (<see cref="TimeZoneCollection"/>).
/// </summary>
[Collection(TimeZoneCollection.Name)]
public class FormModelTests
{
    [Fact]
    public void RequiredBlocksSave()
    {
        var form = new FormModel(Form(f => f["docclass"]["value"] = null));

        Assert.False(form.CanSave(folderCanFile: true));

        form.SetText("docclass", "Letters");
        Assert.True(form.CanSave(folderCanFile: true));
        Assert.False(form.CanSave(folderCanFile: false)); // a matter's top level, a search folder
    }

    [Fact]
    public void ReadOnlyFieldsNotSent()
    {
        var form = new FormModel(Form());

        form.Set("client", Json("\"999 – Someone Else\""));
        form.Set("matter", Json("\"999.9 – Elsewhere\""));
        form.SetText("comments", "Draft for the client");

        var values = form.Values();
        Assert.False(values.ContainsKey("client"));
        Assert.False(values.ContainsKey("matter"));
        Assert.Equal("""{"comments":"Draft for the client"}""", values.ToJsonString());
        Assert.Equal("998.1 – Healdan Demo", form.Field("matter")!.Text); // never changed on screen either
    }

    [Fact]
    public void ValuesHoldOnlyWhatChanged()
    {
        var form = new FormModel(Form());
        Assert.Equal("{}", form.Values().ToJsonString()); // inherited and default values are the server's own

        form.SetText("docclass", "Docs"); // set to what it is: not a change
        form.SetUser("author", 7, "Pat Example");
        form.SetUser("typist", 1, "Robert Example");

        Assert.Equal("""{"author":{"id":7}}""", form.Values().ToJsonString());
    }

    [Fact]
    public void SubclassNarrowedByClass()
    {
        var form = new FormModel(Form());
        Assert.Equal(["Draft", "Final"], form.OptionsFor("docsubclass").Select(o => o.Value));
        Assert.Equal(["Docs", "Letters"], form.OptionsFor("docclass").Select(o => o.Value)); // Class itself isn't narrowed

        form.SetText("docclass", "Letters");

        Assert.Equal(["Outgoing"], form.OptionsFor("docsubclass").Select(o => o.Value));
        // Draft belongs to Docs, so it can't stay once the Class is Letters.
        Assert.False(form.Field("docsubclass")!.HasValue);
    }

    [Fact]
    public void ASubclassOfTheNewClassStays()
    {
        var form = new FormModel(Form(f => f["docsubclass"]["value"] = null));
        form.SetText("docclass", "Letters");
        form.SetText("docsubclass", "Outgoing");

        Assert.Equal("""{"docclass":"Letters","docsubclass":"Outgoing"}""", form.Values().ToJsonString());
    }

    [Fact]
    public void DateIsCalendarDate()
    {
        var form = new FormModel(Form());
        form.SetText("deadline", "2026-10-24");
        Assert.Equal("""{"deadline":"2026-10-24T00:00:00Z"}""", form.Values().ToJsonString());

        foreach (var zone in new[] { "Pacific/Kiritimati", "Pacific/Pago_Pago", "Europe/London", "America/Los_Angeles" })
        {
            TimeZoneCollection.InZone(zone, () =>
            {
                var read = new FormModel(Form(f => f["deadline"]["value"] = "2026-10-24T00:00:00Z"));
                Assert.Equal("2026-10-24", read.Field("deadline")!.Text);
                Assert.Equal(new DateOnly(2026, 10, 24), read.Field("deadline")!.Date);
                // Saved later in the day in UTC, it's still that day.
                var late = new FormModel(Form(f => f["deadline"]["value"] = "2026-10-24T23:30:00.000Z"));
                Assert.Equal("2026-10-24", late.Field("deadline")!.Text);
            });
        }
    }

    [Fact]
    public void ADateSetToTheDayItHasIsNoChange()
    {
        var form = new FormModel(Form(f => f["deadline"]["value"] = "2026-10-24T09:15:00Z"));

        form.SetText("deadline", "2026-10-24");

        Assert.Equal("{}", form.Values().ToJsonString());
    }

    [Fact]
    public void CommentsUpTo4000()
    {
        var form = new FormModel(Form());

        form.SetText("comments", new string('a', 4000));
        Assert.True(form.CanSave(true));
        Assert.Null(form.Field("comments")!.Problem);
        Assert.Equal(4000, ((string?)form.Values()["comments"])!.Length);

        form.SetText("comments", new string('a', 4001));
        Assert.False(form.CanSave(true));
        Assert.Equal("Comments takes at most 4000 characters.", form.Field("comments")!.Problem);
    }

    [Fact]
    public void ClearingTextClearsTheValue()
    {
        var form = new FormModel(Form(f => f["comments"]["value"] = "Old note"));

        form.SetText("comments", "  ");

        Assert.Equal("""{"comments":null}""", form.Values().ToJsonString());
    }

    [Fact]
    public void NumbersAreCheckedAsTyped()
    {
        var form = new FormModel(Form());

        form.SetText("pages", "12a");
        Assert.Equal("Pages takes a whole number.", form.Field("pages")!.Problem);
        Assert.False(form.CanSave(true));

        form.SetText("pages", "12");
        Assert.Null(form.Field("pages")!.Problem);
        Assert.Equal("""{"pages":12}""", form.Values().ToJsonString());
    }

    [Fact]
    public void ADateMustBeADate()
    {
        var form = new FormModel(Form());

        form.SetText("deadline", "24/10/2026");

        Assert.Equal("Deadline takes a date such as 2026-10-24.", form.Field("deadline")!.Problem);
        Assert.False(form.CanSave(true));
    }

    [Fact]
    public void FieldsSayWhereTheirValuesComeFrom()
    {
        var form = new FormModel(Form());

        Assert.Equal("Drafts", form.Field("docclass")!.InheritedFrom);
        Assert.True(form.Field("client")!.FromMatter);
        Assert.False(form.Field("docclass")!.FromMatter);
        Assert.Equal("Robert Example", form.Field("author")!.Text);
        Assert.Equal(1, form.Field("author")!.UserId);
    }

    [Fact]
    public void OnlyFieldsWithSomethingToShowAreShown()
    {
        var form = new FormModel(Form());

        // The email fields come from a message: a new document's are empty and can't be typed in.
        Assert.DoesNotContain("emailfrom", form.Shown.Select(f => f.Name));
        Assert.Equal(["client", "matter", "author", "typist", "docclass", "docsubclass", "comments", "deadline", "pages"],
            form.Shown.Select(f => f.Name));
    }

    [Fact]
    public void CarriesWhatTheUserChangedToAnotherFolder()
    {
        var first = new FormModel(Form());
        first.SetText("comments", "Carry me");
        first.SetUser("author", 7, "Pat Example");

        var next = new FormModel(Form(f => f["docclass"]["value"] = "Letters"));
        next.Carry(first);

        Assert.Equal("Letters", next.Field("docclass")!.Text); // the new folder's own Class
        Assert.Equal("Pat Example", next.Field("author")!.Text);
        Assert.Equal("""{"author":{"id":7},"comments":"Carry me"}""", next.Values().ToJsonString());
    }

    [Fact]
    public void PropertiesSaveOnlyWhenSomethingChanged()
    {
        var form = new FormModel(Form(f => f["docclass"]["value"] = null));
        // A document whose required Class is empty can still have its Comments changed: only values sent are checked.
        Assert.False(form.CanPatch());

        form.SetText("comments", "Signed");
        Assert.True(form.CanPatch());

        form.SetUser("author", null, null);
        Assert.False(form.CanPatch()); // a required field sent empty
    }

    [Fact]
    public void ShowsTheServersRefusalOnItsField()
    {
        var form = new FormModel(Form());

        form.Refused("docsubclass", "Subclass doesn't belong to Class.");

        Assert.Equal("Subclass doesn't belong to Class.", form.Field("docsubclass")!.Problem);
        form.SetText("docsubclass", "Final");
        Assert.Null(form.Field("docsubclass")!.Problem);
    }

    private static bool Shows(FormModel form) => form.Shown.Any(f => f.Name == "invoiceno");

    [Fact]
    public void APropertyShowsOnlyForItsClass()
    {
        Assert.True(Shows(new FormModel(ByClass("Invoice"))));
        Assert.False(Shows(new FormModel(ByClass("Letters"))));
        // A blank Class field: the object has the page's classWhenBlank.
        Assert.True(Shows(new FormModel(ByClass(null, classWhenBlank: "Invoice"))));
        Assert.False(Shows(new FormModel(ByClass(null, classWhenBlank: "Letters"))));
        // No Class: it applies to none.
        Assert.False(Shows(new FormModel(ByClass("Invoice", classes: []))));
        Assert.Contains("comments", new FormModel(ByClass("Letters")).Shown.Select(f => f.Name));
    }

    [Fact]
    public void ShownFollowsTheClassAsItIsChanged()
    {
        var form = new FormModel(ByClass("Letters", classWhenBlank: "Invoice"));

        form.SetText("docclass", "Invoice");
        Assert.True(Shows(form));
        form.SetText("docclass", "Letters");
        Assert.False(Shows(form));
        form.SetText("docclass", null);
        Assert.True(Shows(form));
    }

    [Fact]
    public void AFieldNotShownIsNotSent()
    {
        var form = new FormModel(ByClass("Invoice", required: true));
        Assert.False(form.CanSave(true)); // required, while it applies
        form.SetText("invoiceno", "INV-1");
        Assert.True(form.CanSave(true));
        Assert.True(form.CanPatch());

        form.SetText("docclass", "Letters");

        Assert.Equal("""{"docclass":"Letters"}""", form.Values().ToJsonString());
        form.SetText("docclass", "Invoice");
        Assert.False(form.Field("invoiceno")!.HasValue); // a field that enters the form is empty
        Assert.Equal("{}", form.Values().ToJsonString());

        // Neither a required field left empty nor a problem blocks saving once the field has left the form.
        form.SetText("invoiceno", new string('a', FormModel.MaxText + 1));
        Assert.False(form.CanSave(true));
        form.SetText("docclass", "Letters");
        Assert.True(form.CanSave(true));
        Assert.True(form.CanPatch());
        Assert.Null(form.Field("invoiceno")!.Problem); // its problem left with it
        Assert.True(new FormModel(ByClass("Letters", required: true)).CanSave(true));
        var hidden = new FormModel(ByClass("Letters"));
        hidden.SetText("invoiceno", "INV-1");
        Assert.False(hidden.CanPatch()); // nothing that would be sent changed
    }

    [Fact]
    public void AFieldThatLeavesGoesBackToWhatTheServerSent()
    {
        var form = new FormModel(ByClass("Invoice", invoiceNo: "INV-0"));
        form.SetText("invoiceno", "INV-1");

        form.SetText("docclass", "Letters");
        form.SetText("docclass", "Invoice");

        Assert.Equal("INV-0", form.Field("invoiceno")!.Text);
        Assert.Equal("{}", form.Values().ToJsonString());
    }

    [Fact]
    public void APropertySetBeforeItsClassIsKept()
    {
        var form = new FormModel(ByClass("Letters"));

        form.SetText("invoiceno", "INV-1"); // not in the form yet, so it hasn't left it
        form.SetText("docclass", "Docs");
        form.SetText("docclass", "Invoice");

        Assert.Equal("""{"invoiceno":"INV-1","docclass":"Invoice"}""", form.Values().ToJsonString());
    }

    [Fact]
    public void PrefillSkipsWhatTheNewFormLacks()
    {
        // The original has no Class of its own and was an Invoice by its folder; the new folder's are Letters.
        var original = new FormModel(ByClass(null, classWhenBlank: "Invoice", invoiceNo: "INV-1"));
        var form = new FormModel(ByClass("Letters", classWhenBlank: "Letters"));

        form.Prefill(original);
        form.SetText("docclass", "Invoice");

        Assert.False(form.Field("invoiceno")!.HasValue); // a field that enters the form is empty
        Assert.False(form.Values().ContainsKey("invoiceno"));

        // The original's Class comes first, whatever the profile's order: its Invoice No is copied with it.
        var invoice = new FormModel(ByClass("Letters"));
        invoice.Prefill(new FormModel(ByClass("Invoice", invoiceNo: "INV-2")));
        Assert.Equal("""{"invoiceno":"INV-2","docclass":"Invoice"}""", invoice.Values().ToJsonString());
    }

    [Fact]
    public void CarriesOnlyWhatBothFormsShow()
    {
        var first = new FormModel(ByClass("Invoice"));
        first.SetText("invoiceno", "INV-1");

        var letters = new FormModel(ByClass("Letters"));
        letters.Carry(first);
        letters.SetText("docclass", "Invoice");
        Assert.False(letters.Field("invoiceno")!.HasValue);

        var next = new FormModel(ByClass("Invoice"));
        next.Carry(first);
        Assert.Equal("""{"invoiceno":"INV-1"}""", next.Values().ToJsonString());

        // Typed, then the Class changed away: the field isn't carried, even to an Invoice's folder.
        first.SetText("docclass", "Letters");
        first.SetText("docclass", null);
        var invoices = new FormModel(ByClass("Invoice"));
        invoices.Carry(first);
        Assert.False(invoices.Field("invoiceno")!.HasValue);
    }

    [Fact]
    public void WhatAFoldersClassHidesWaitsForTheNextFolder()
    {
        var original = new FormModel(ByClass("Invoice", invoiceNo: "INV-0042"));
        var invoices = new FormModel(ByClass("Invoice"));
        invoices.Prefill(original);
        var letters = new FormModel(ByClass("Letters"));
        letters.Carry(invoices);
        Assert.Equal("{}", letters.Values().ToJsonString()); // neither shown nor sent
        var more = new FormModel(ByClass("Letters"));
        more.Carry(letters);

        var next = new FormModel(ByClass("Invoice"));
        next.Carry(more);
        Assert.Equal("""{"invoiceno":"INV-0042"}""", next.Values().ToJsonString());

        // What is put in the field meanwhile takes its place, though it's cleared again.
        more.SetText("docclass", "Invoice");
        more.SetText("invoiceno", "INV-7");
        more.SetText("invoiceno", null);
        var last = new FormModel(ByClass("Invoice"));
        last.Carry(more);
        Assert.False(last.Field("invoiceno")!.HasValue);
    }

    [Fact]
    public void ARequiredFieldTheClassBringsInIsntWaitedFor()
    {
        var form = new FormModel(ByClass("Letters", required: true));

        form.SetText("docclass", "Invoice");

        Assert.True(Shows(form));
        Assert.True(form.CanSave(true)); // the folder may pass down a value the form isn't told of
    }

    [Fact]
    public void AnOlderServersPageShowsEveryField()
    {
        var form = new FormModel(Form(f => f["docclass"]["value"] = null));
        Assert.Contains("comments", form.Shown.Select(f => f.Name));
        form.SetText("comments", "Kept");
        Assert.Equal("""{"comments":"Kept"}""", form.Values().ToJsonString());

        // The items alone carry no classWhenBlank, so no field is left out.
        Assert.True(Shows(new FormModel(ByClass("Letters").GetProperty("items"))));
    }

    /// <summary>A form with a yes-or-no, limited to <paramref name="classes"/> (JSON) or, without them, as an older server sends it.</summary>
    private static FormModel YesNo(string value = "null", string? classes = """["Invoice"]""", bool required = false)
    {
        var limit = classes is null ? "" : $"\"classes\":{classes},";
        return new FormModel(Json($$"""
            {"items":[{"name":"paid","label":"Paid","type":"boolean",{{limit}}"required":{{(required ? "true" : "false")}},"editable":true,
              "value":{{value}},"source":null,"inheritedFrom":null,"options":null}],"classWhenBlank":"Invoice"}
            """));
    }

    [Fact]
    public void AYesOrNoForSomeClassesIsAList()
    {
        var form = YesNo();
        Assert.True(form.Field("paid")!.IsYesNoList);
        Assert.Equal([("true", "Yes"), ("false", "No")], form.OptionsFor("paid").Select(o => (o.Value, o.Label)));
        // For every Class, or from a server that names none: a tick box.
        Assert.False(YesNo(classes: "null").Field("paid")!.IsYesNoList);
        Assert.False(YesNo(classes: null).Field("paid")!.IsYesNoList);
        Assert.Empty(YesNo(classes: "null").OptionsFor("paid"));
        Assert.False(new FormModel(ByClass("Invoice")).Field("invoiceno")!.IsYesNoList);
    }

    [Theory]
    [InlineData("true", """{"paid":true}""")]
    [InlineData("false", """{"paid":false}""")]
    public void AYesOrNoListSendsWhatIsChosen(string chosen, string sent)
    {
        var form = YesNo();
        Assert.False(form.Field("paid")!.HasValue); // None
        Assert.Equal("{}", form.Values().ToJsonString());

        form.SetText("paid", chosen);

        Assert.Equal(sent, form.Values().ToJsonString());
        Assert.True(form.CanPatch());
    }

    [Fact]
    public void NoneClearsAYesOrNo()
    {
        var form = YesNo("false");
        Assert.Equal("No", form.Field("paid")!.Text);

        form.SetText("paid", null);

        Assert.Equal("""{"paid":null}""", form.Values().ToJsonString());
    }

    [Fact]
    public void ARequiredYesOrNoAtNoneIsMissing()
    {
        var form = YesNo(required: true);
        Assert.False(form.CanSave(folderCanFile: true));
        form.SetText("paid", "false");
        Assert.True(form.CanSave(folderCanFile: true));

        var kept = YesNo("true", required: true);
        kept.SetText("paid", null);
        Assert.False(kept.CanSave(folderCanFile: true));
        Assert.False(kept.CanPatch());
    }

    [Fact]
    public void ReadsThePageOrItsItems()
    {
        var page = Form();
        var items = new FormModel(page.GetProperty("items"));

        Assert.Equal(new FormModel(page).Fields.Select(f => f.Name), items.Fields.Select(f => f.Name));
    }

    [Fact]
    public void ADocumentsOwnValuesAreItsPrefill()
    {
        var form = new FormModel(Form());
        var properties = Form(f =>
        {
            f["comments"]["value"] = "From the original";
            f["docclass"]["value"] = "Letters";
            f["docsubclass"]["value"] = "Outgoing";
        });

        form.Prefill(new FormModel(properties));

        Assert.Equal("""{"docclass":"Letters","docsubclass":"Outgoing","comments":"From the original"}""", form.Values().ToJsonString());
    }
}
