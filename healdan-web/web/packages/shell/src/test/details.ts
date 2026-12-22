// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import type { components } from '@healdan/api'

// What the details' tests draw: whole schema objects, so a field the API adds shows up here as a type error. The User app's
// tests have the same in its own `test/fakeApi.ts` and `test/details.ts`, with its routes.
type S = components['schemas']

export function client(over: Partial<S['ClientRef']> = {}): S['ClientRef'] {
  return { id: 1, number: 1001, name: 'Saltmarsh Shipping Ltd', ...over }
}

/** The kind the server makes of a file name, for the extensions the tests use */
export function kindOf(name: string): S['DocumentView']['kind'] {
  const kinds: Record<string, S['DocumentView']['kind']> = {
    pdf: 'pdf',
    doc: 'word',
    docx: 'word',
    xls: 'excel',
    xlsx: 'excel',
    ppt: 'powerpoint',
    pptx: 'powerpoint',
    eml: 'email',
    msg: 'email',
    odt: 'opendocument',
    png: 'picture',
    jpg: 'picture',
    tif: 'picture',
    heic: 'picture',
  }
  return kinds[name.slice(name.lastIndexOf('.') + 1).toLowerCase()] ?? 'other'
}

export function document(over: Partial<S['DocumentView']> = {}): S['DocumentView'] {
  const name = over.name ?? 'Letter from Dunmere Pryce.pdf'
  return {
    type: 'document',
    docNumber: 10388,
    name,
    kind: kindOf(name),
    size: 214_000,
    version: '1.0',
    fileVersion: '1.0',
    reference: '10388',
    folder: { id: 111, name: 'Correspondence', kind: 'folder' },
    matter: { id: 11, display: '1001.1 – Charter Dispute', client: client() },
    author: { username: 'jclarke', displayName: 'Jamie Clarke' },
    docClass: null,
    docSubclass: null,
    typist: null,
    email: null,
    dateFiled: '2026-09-29T09:40:00Z',
    lastModified: '2026-09-29T09:40:00Z',
    hold: null,
    canEdit: true,
    canOpen: true,
    ...over,
  }
}

/** One property of a document, as GET /documents/{n}/properties lists it. */
export function field(over: Partial<S['ProfileField']> = {}): S['ProfileField'] {
  return { name: 'docclass', label: 'Class', type: 'string', required: false, editable: false, value: null, source: null, inheritedFrom: null, overrides: null, options: null, classes: null, ...over }
}

/** One row of GET /documents/{n}/versions. */
export function versionRow(over: Partial<S['VersionView']> = {}): S['VersionView'] {
  return { version: '1.0', fileVersion: '1.0', kind: 'version', date: '2026-09-29T09:40:00Z', by: { id: 3, name: 'Jamie Clarke' }, comment: null, event: 'event.stored', ...over }
}


export const letter = document({ docNumber: 10388, name: 'Letter from Dunmere Pryce.pdf', size: 214_000, version: '2.1', fileVersion: '2.1' })

/** A document's properties as the API lists them: every field of the profile, the email ones empty unless it's an email. */
export function propertiesOf(over: Record<string, S['ProfileField']['value']> = {}): S['ProfileField'][] {
  const values: Record<string, S['ProfileField']['value']> = {
    client: '1001',
    matter: '1',
    docclass: 'Letters',
    docsubclass: 'Incoming',
    author: { id: 3, name: 'Jamie Clarke' },
    typist: { id: 5, name: 'Priya Nair' },
    comments: 'Chase on Monday',
    legacydocnum: 'LEG-1',
    emailfrom: null,
    emailto: null,
    emailcc: null,
    emailsubject: null,
    emailsent: null,
    emailreceived: null,
    ...over,
  }
  const labels: Record<string, string> = {
    client: 'Client',
    matter: 'Matter',
    docclass: 'Class',
    docsubclass: 'Subclass',
    author: 'Author',
    typist: 'Typist',
    comments: 'Comments',
    legacydocnum: 'Legacy Doc #',
    emailfrom: 'From',
    emailto: 'To',
    emailcc: 'Cc',
    emailsubject: 'Subject',
    emailsent: 'Sent',
    emailreceived: 'Received',
  }
  const types: Record<string, S['ProfileField']['type']> = { author: 'user', typist: 'user', emailsent: 'date', emailreceived: 'date' }
  return Object.entries(values).map(([name, value]) => field({ name, label: labels[name] ?? name, type: types[name] ?? 'string', value, source: value === null ? null : 'local' }))
}
