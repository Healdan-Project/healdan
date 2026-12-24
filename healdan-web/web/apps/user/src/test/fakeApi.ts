// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import type { components } from '@healdan/api'
// The machinery is packages/api's, which every app's fake API shares; the fixtures and default routes are this app's.
import { fakeApiOf, problem, type Call, type FakeApi, type Routes } from '../../../../packages/api/src/test/fakeApi'
import type { PageOf } from '../pages'

type S = components['schemas']

// Fixtures: each is a whole schema object, so a field the API adds shows up here as a type error.
export function client(over: Partial<S['ClientRef']> = {}): S['ClientRef'] {
  return { id: 1, number: 1001, name: 'Saltmarsh Shipping Ltd', ...over }
}

export function matter(over: Partial<S['MatterView']> = {}): S['MatterView'] {
  return {
    type: 'matter',
    id: 11,
    number: 1,
    display: '1001.1 – Charter Dispute',
    name: 'Charter Dispute',
    description: null,
    client: client(),
    store: { id: 2, name: 'Smoke' },
    folderId: 110,
    lastChange: null,
    ...over,
  }
}

export function folder(over: Partial<S['FolderView']> = {}): S['FolderView'] {
  return {
    type: 'folder',
    id: 111,
    name: 'Correspondence',
    kind: 'folder',
    matter: { id: 11, display: '1001.1 – Charter Dispute', client: client() },
    store: { id: 2, name: 'Smoke' },
    path: [],
    canFile: true,
    canRename: true,
    canMove: true,
    canDelete: true,
    canExport: true,
    ...over,
  }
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

/** A document's Trash item, as a delete answers it */
export function trashItem(over: Partial<S['TrashItem']> = {}): S['TrashItem'] {
  const name = over.name ?? 'Letter from Dunmere Pryce.pdf'
  return {
    id: 700,
    type: 'document',
    name,
    docNumber: 10388,
    kind: kindOf(name),
    size: 214_000,
    contents: null,
    deletedFrom: { folder: { id: 111, name: 'Correspondence', kind: 'folder' }, path: ['Smoke', '1001.1 – Charter Dispute', 'Correspondence'] },
    matter: { id: 11, display: '1001.1 – Charter Dispute', client: client() },
    deletedBy: { id: 5, name: 'Jamie Clarke' },
    deletedAt: '2026-11-16T09:40:00Z',
    removedBy: null,
    removedAt: null,
    destroyAfter: null,
    ...over,
  }
}

/** A filed email as GET /documents/{n}/message answers: a subject, a sender, two recipients, a PDF and a picture. */
export function messageView(over: Partial<S['MessageView']> = {}): S['MessageView'] {
  return {
    subject: 'Re: Charter Dispute',
    from: 'Dunmere Pryce <dunmere@pryce.example>',
    to: 'Priya Nair <priya@example.test>',
    cc: 'Jamie Clarke <jclarke@example.test>',
    sent: '2026-11-03T10:00:00Z',
    received: '2026-11-03T10:07:05Z',
    attachments: [
      { index: 1, name: 'Contract.pdf', type: 'application/pdf', size: 120_000, message: false, docNumber: null },
      { index: 2, name: 'Site Photo.png', type: 'image/png', size: 40_000, message: false, docNumber: null },
      { index: 3, name: 'Schedule.xlsx', type: 'application/vnd.ms-excel', size: 9_000, message: false, docNumber: null },
    ],
    body: '/api/v1/documents/10388/message/body',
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

/** A favorite, with its item's own name unless it's given one of its own */
export function favorite(item: S['FolderView'] | S['DocumentView'], id = 900, name = item.name): S['FavoriteView'] {
  return { id, type: item.type, name, item }
}

export function page<T>(items: T[]): { items: T[]; offset: number; limit: number; total: number } {
  return { items, offset: 0, limit: items.length, total: items.length }
}

type Child = S['FolderView'] | S['DocumentView']

/** A folder's children as GET /folders/{id}/children answers: `documents` counts the documents among them. */
export function children(items: Child[], over: { offset?: number; limit?: number; total?: number; documents?: number; more?: true } = {}) {
  const documents = items.filter((item) => item.type === 'document').length
  return { items, offset: 0, limit: 100, total: items.length, documents, ...over } satisfies PageOf<Child> & { documents: number }
}

export const me: S['UserView'] = {
  id: 5,
  username: 'priya',
  name: 'Priya Nair',
  email: 'priya@example.test',
  language: 'en',
  admin: false,
  hasPassword: true,
}

/** The browser's time zone, which every list, search and count sends for the Edit Date filters (R90) */
export const zone = Intl.DateTimeFormat().resolvedOptions().timeZone

export { problem }
export type { Call, FakeApi, Routes }

/** What a signed-in person with one matter sees. Routes read `METHOD /path`, where `*` matches one segment. */
export function defaultRoutes(): Routes {
  return {
    'GET /v1/me': me,
    'GET /v1/documents/recent': page([
      document({ docNumber: 10431, name: 'Letter to Dunmere Pryce.docx', lastModified: '2026-11-09T09:42:00Z' }),
      document({ docNumber: 10388, name: 'Letter from Dunmere Pryce.pdf', lastModified: '2026-09-29T09:40:00Z' }),
    ]),
    'GET /v1/me/checkouts': page([]),
    'GET /v1/matters/recent': page([
      matter({ id: 12, folderId: 120, display: '1002.1 – Commercial Lease', client: client({ id: 2, number: 1002, name: 'Brightwell' }) }),
    ]),
    'GET /v1/matters/mine': page([matter()]),
    'GET /v1/me/favorites': page([
      favorite(document({ docNumber: 10500, name: 'Cap Table.xlsx' }), 901),
      favorite(folder({ id: 130, name: 'Due Diligence' }), 902),
    ]),
    'GET /v1/suggest': { matters: [], documents: [] },
    // A firm with no custom properties, so a search's Filters have no Properties, and a list no property columns (`all`)
    'GET /v1/properties/columns': { columns: [], limited: false },
    'GET /v1/folders/recent': page([folder({ id: 111, name: 'Correspondence' })]),
    'GET /v1/clients/recent': [{ number: 1001, name: 'Saltmarsh Shipping Ltd' }],
    'GET /v1/clients/1001': client(),
    'GET /v1/clients/1001/matters': page([matter()]),
    'GET /v1/folders/*/children': children([
      folder({ id: 111, name: 'Correspondence' }),
      folder({ id: 112, name: 'My Recent Docs Here', kind: 'searchFolder' }),
    ]),
    'DELETE /v1/session': undefined,
    // An empty Trash, removed items staying the days a new install keeps them
    'GET /v1/trash': { items: [], offset: 0, limit: 100, total: 0, removedDays: 30 },
  }
}

/**
 * An Api that answers from `routes` (over the defaults); a value that is an Error is thrown. A 401 calls onSignedOut
 * first, as createApi's does.
 */
export function fakeApi(over: Routes = {}, onSignedOut?: () => void): FakeApi {
  return fakeApiOf({ ...defaultRoutes(), ...over }, onSignedOut)
}
