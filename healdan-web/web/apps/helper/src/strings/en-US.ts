// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import type { PluralForms } from '@healdan/ui'

// The helper's pages' own strings, over @healdan/ui's shared catalogue, so the other apps never download them. US
// English; labels in Title Case. Every key starts helper. A string the helper's native Save window already has keeps
// its wording (the helper's Save page spec, section 6.2).
export const helperEnUS = {
  // Why Save is off, or where it saves, at the window's foot
  'helper.save.signedOut': 'Healdan Helper is no longer signed in. Close this window and save again.',
  // The native window's line, which names LibreOffice; here the app the helper names, LibreOffice included
  'helper.save.noFormats': "{app} didn't say which formats it can save in.",
  'helper.save.noFormatsAnyApp': "The app didn't say which formats it can save in.",
  'helper.save.chooseFolder': 'Choose a folder to file the document in.',
  'helper.save.noName': 'Give the document a name.',
  // The native window's words for a name the helper won't file (its DocumentNames.Problem)
  'helper.save.nameCharacters': "A name can't contain / or \\.",
  'helper.save.nameTooLong': 'The name is too long: at most {n} characters with its extension.',
  'helper.save.missing': 'Fill in {label}.',
  // The native window's words while the target's form loads, and when it can't be read
  'helper.save.formLoading': 'Loading the properties…',
  'helper.save.formFailed': "The properties couldn't be read from Healdan. Try again in a moment.",
  'helper.save.into': 'Saves into {name}',
  'helper.save.save': 'Save',
  'helper.save.cancel': 'Cancel',
  'helper.save.local': 'Save to Local Computer…',
  // The top bar
  'helper.nav.back': 'Back',
  'helper.nav.forward': 'Forward',
  'helper.nav.up': 'Up',
  'helper.search.scope': 'Search In',
  'helper.search.label': 'Search',
  'helper.search.placeholder': 'Search {scope}',
  // The Open page's, whose search also goes to a doc #
  'helper.search.placeholderJump': 'Search {scope}, or # and a doc number',
  'helper.search.within': 'Search {scope} within {name}',
  'helper.search.withinJump': 'Search {scope} within {name}, or # and a doc number',
  'helper.scope.folders': 'Folders',
  'helper.scope.documents': 'Documents',
  'helper.scope.matters': '{matters}',
  'helper.scope.clients': 'Clients',
  // The middle: the place shown and what it holds
  'helper.search.heading': '{scope} matching “{words}”',
  'helper.search.none': 'Nothing found.',
  // The native window's words when the search stopped at its first page
  'helper.search.more': 'Showing the first {n}: add words to narrow the search.',
  'helper.recent.folders': 'Recent Folders',
  'helper.recent.clients': 'Recent Clients',
  'helper.recent.documents': 'Recent Documents',
  'helper.recent.emails': 'Recent Emails',
  'helper.checkedOut.heading': 'Checked Out to Me',
  // The native Open window's words for an empty Checked Out to Me
  'helper.checkedOut.empty': 'You have nothing checked out.',
  'helper.contents.label': 'Contents of {name}',
  'helper.contents.empty': 'Nothing here yet.',
  'helper.contents.title': 'Title',
  'helper.contents.docNumber': 'Doc #',
  'helper.contents.version': 'Version',
  'helper.contents.matter': '{matter}',
  'helper.contents.edited': 'Edited',
  // Who holds a document, under its title: the native window's words (the helper's Holds.Text), capitalised
  'helper.hold.yoursOn': 'Checked out to you on {device}',
  'helper.hold.yours': 'Checked out to you',
  'helper.hold.theirs': 'Checked out to {who}',
  'helper.hold.lockedByYou': 'Locked by you',
  'helper.hold.lockedBy': 'Locked by {who}',
  'helper.hold.someone': 'someone',
  'helper.hold.anotherComputer': 'another computer',
  'helper.star.add': 'Add to Favorites',
  'helper.star.remove': 'Remove from Favorites',
  'helper.newFolder.button': 'New Folder',
  'helper.newFolder.name': 'Name of the New Folder',
  'helper.newFolder.create': 'Create',
  'helper.newFolder.cancel': 'Cancel',
  // The right: the new document's properties
  'helper.form.heading': 'New Document Properties',
  'helper.form.name': 'Name',
  'helper.form.format': 'File Format',
  // A format's name, as the native window's File Format names it: "OpenDocument Text (.odt)"
  'helper.format.label': '{name} ({ext})',
  'helper.format.odt': 'OpenDocument Text',
  'helper.format.docx': 'Word Document',
  'helper.format.ods': 'OpenDocument Spreadsheet',
  'helper.format.xlsx': 'Excel Workbook',
  'helper.format.odp': 'OpenDocument Presentation',
  'helper.format.pptx': 'PowerPoint Presentation',
  'helper.format.odg': 'OpenDocument Drawing',
  // The Open page's foot
  'helper.open.local': 'Open from Local Computer…',
  'helper.open.readOnly': 'Open Read-Only',
  'helper.open.cancel': 'Cancel',
  'helper.open.open': 'Open',
  // A document's number, version and size under its name, as the native windows write them: on the Open page's details
  // and the Properties page
  'helper.document.meta': '#{n} · v{version} · {size}',
  // The Open page's details: what they say with no document chosen, and why a document opens read-only, or not at all,
  // in the native Open window's words
  'helper.details.label': 'Details',
  'helper.details.tabs': 'Properties and Versions',
  'helper.details.none': 'Choose a document to see its properties and versions.',
  'helper.details.folder': 'Double-click to open it.',
  'helper.open.older': 'Older version: opens read-only',
  'helper.open.mayNotEdit': "Opens read-only: you can't edit this document",
  'helper.open.cantOpen': "You can't open this document here",
  // A version a doc # named that the document's whole timeline hasn't, which keeps Open off
  'helper.open.noVersion': 'This document has no version {version}.',
  'helper.open.pdfNote': "PDFs open read-only in the computer's default app. Turn on Healdan support in CoffeePDF to edit them there.",
  'helper.open.officeNote': 'Only office documents can be edited from here: this one opens read-only.',
  // The Properties page (the helper pages' spec, section 5): the foot's line, the native window's note, Close, and what
  // shows once saved is sent, while the helper closes the window
  'helper.properties.saved': 'Saved.',
  'helper.properties.refused': "Healdan didn't take some of the values: see the fields marked.",
  'helper.properties.cantChange': "These properties can't be changed now: you may not edit this document, or it's checked out to someone else.",
  'helper.properties.close': 'Close',
} as const satisfies Record<`helper.${string}`, string>

export const helperPlurals = {} as const satisfies Record<`helper.${string}`, PluralForms>

export type HelperStringKey = keyof typeof helperEnUS
export type HelperPluralKey = keyof typeof helperPlurals
