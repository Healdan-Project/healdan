---
title: Properties
weight: 3
aliases: [/user/documents/tags/]
---

Every document and folder has the properties below, the **Healdan profile**, and any your firm added for its Class.
Select a document and its details show them, with the doc #, which can't be edited, and the Date Filed.

## The Properties

| Property | What it holds |
|---|---|
| Client | the client's number. Always the matter's; can't be changed |
| Matter | the matter's number. Always the matter's; can't be changed |
| Author | who the document is by. You, unless you change it |
| Typist | who filed it, for filing on someone else's behalf. You, unless you change it |
| Class | the kind of document, from a list your administrator keeps. Required; "Docs" unless something sets another |
| Subclass | a finer kind, from the chosen Class's list. Optional |
| Comments | anything worth noting about the document, up to 4000 characters. Optional |
| Legacy doc # | the document's number in the system it came from, if it was moved in from one |
| From, To, CC, Subject, Sent, Received, Message-ID | an email's details, which only emails have. See [Emails](../emails/) |

Your administrator can add more properties, and keeps the Class and Subclass lists: see the Admin Guide's
[Properties](../../../admin/settings/properties/). A document's details show each property your firm added that has a
value, after the ones above, in your administrator's order.

### Properties for Some Classes

Your administrator can keep a property to some Classes, such as an Invoice No that only invoices have. A document of
any other Class doesn't show it, in its details, in a form or in a list, where your firm's properties can be columns and
its cell is blank (see [The List's Columns](../../getting-started/getting-around/#the-lists-columns)).

- **A form follows the Class.** Choose another Class while you edit or file, and the fields change to that Class's. A
  field that goes takes what you typed in it. One that comes in shows what it held when the form opened, which is
  nothing if the Class then didn't have it.
- **Changing the Class loses no saved value of these properties.** If a document has an Invoice No and you change its
  Class to one without it, Healdan keeps the number, out of sight. Change the Class back, and once you've saved, it
  shows again. The same goes for a move that changes the Class a document takes from its folder.
- **A field that comes in empty may still have a value kept.** Leave it empty and save, and the kept value shows. Type a
  new one, and it takes the kept one's place.

## Editing in the App

Choose **Edit Properties**, the icon at the top right of the **Properties** tab in a document's details (point at it to
see its name). The properties become a
form, made from the profile, so your firm's own properties for the document's Class are in it.

![The details of Service Charge Budget 2026–27.xlsx, # 30, on the Properties tab after Edit Properties, whose icon at the top right is greyed out while its properties are a form: Client and Matter as text; Author with "Pri" typed and its list open, offering Jamie Clarke, the person it has now, first, then Priya Nair; then Class (required) Finance and Subclass Statement](edit-properties.png)

- **A required property has a \* after its name.** Class is required.
- **A property picked from a list offers only its options.** A Subclass offers only the ones that belong to the Class
  you've chosen, and choosing another Class clears a Subclass that doesn't belong to it.
- **Dates** are picked from a calendar or typed. A property that's a number takes a number, and a yes-or-no is a tick
  box, or a list of Yes and No when it's for some Classes only.
- **Author and Typist are people.** Type part of a name, and Healdan lists the people whose names hold it, up to 20;
  pick one with the arrow keys and Enter, or a click. The person the property has now comes first in the list. Text
  you leave half typed goes back to that person, and an empty field leaves the property empty (a required one is then
  marked when you save).
- **Client and Matter are text.** They come from the matter and can't be changed. The same goes for an email's From,
  To, Sent and Received.
- **Save sends only what you changed,** and it's saved as a new snapshot (see [Versions](../../documents/versions/)).
  **Cancel**, or Esc, puts everything back. By keyboard, the form opens with the first field ready to type in, and Enter in
  a field saves.
- **A property Healdan refuses is marked** under its field, such as "That is too long." or "That isn't one of the
  choices.", and nothing is saved until all of them are right.

**Edit Properties** is greyed out while the form is open, and when you can't change the document's properties: you
don't have the Write permission, someone
else has it checked out or locked, or it's checked out to you on another computer.

## Comments

Comments is free text for anything worth noting about a document: what it is, who it's for, what's still to do.

- **It's searchable.** The search box's **Documents**, **Emails** and **Docs & Emails** scopes find a document whose
  Comments contain every word you type, in any case, as well as the documents containing them. `lease renewal` finds one
  whose Comments say "Draft renewal of the lease". Your firm's Text, List and Number properties are found too: see
  [Values](../../finding-documents/searching/#values).
- **From LibreOffice,** the [Healdan Helper](../../office/)'s Save to Healdan window asks for Comments as you file a
  document.

## Properties Pass Down

Client, matter, Class, Subclass and any properties your administrator adds pass down from a folder to the folders
and documents inside it. A document filed in a folder whose Class is Invoices is an Invoice, without anyone setting
it. Author, Typist, Comments, Legacy doc # and the email details belong to one document and don't pass down.

A property kept to some Classes passes down through every folder, and shows only on the folders and documents whose
Class has it.

## Overriding a Property

To give a document or folder a value of its own, set it on that document or folder. It then stops following its
folder for that property, and passes its own value down if it's a folder.

- **To follow the folder again,** set the property back to the value it would inherit, or clear it. In the app,
  a property whose own value takes the place of a folder's is marked **Overridden** while you edit, and **Follow
  Folder** beside it makes it follow the folder when you save. A value of the document's own that no folder would
  supply is just a value: clear it to remove it.
- **Client and Matter can't be overridden.** They always come from the matter.
- **Changing the Class** clears a Subclass that doesn't belong to the new Class, and hides the properties the new Class
  doesn't have: see [Properties for Some Classes](#properties-for-some-classes).
