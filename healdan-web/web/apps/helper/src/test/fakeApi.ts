// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import type { components } from '@healdan/api'
// The machinery is packages/api's, which every app's fake API shares; the fixtures and default routes are this app's.
import { fakeApiOf, type FakeApi, type Routes } from '../../../../packages/api/src/test/fakeApi'

export { problem, type Call, type FakeApi, type Routes } from '../../../../packages/api/src/test/fakeApi'

type S = components['schemas']

// Fixtures: each is a whole schema object, so a field the API adds shows up here as a type error. The names are
// invented: Smoke Client's matter 1.1 – Smoke Matter, whose Documents holds a folder, Drafts, and a letter.

/** The person the helper handed its session over for, as GET /v1/me answers */
export const me: S['UserView'] = {
  id: 7,
  username: 'clerk',
  name: 'Robin Clerk',
  email: 'clerk@example.test',
  language: 'en',
  admin: false,
  hasPassword: true,
}

/** What GET /v1/server answers: a firm that says Matter */
export const serverInfo: S['ServerInfo'] = {
  product: 'Healdan',
  version: '9.3.2',
  apiVersion: 'v1',
  labels: { matter: 'Matter', matters: 'Matters' },
  signIn: ['password'],
  providers: [],
  passwordLabel: 'Sign In with a Password',
  secureAddress: 'https://healdan.example',
  forgotPassword: true,
  restartNeeded: false,
}

/** A page of items, as the API's lists answer */
export const page = <T,>(items: T[]) => ({ items, offset: 0, limit: Math.max(items.length, 1), total: items.length })

export const client: S['ClientRef'] = { id: 1, number: 1, name: 'Smoke Client' }
const store: S['StoreRef'] = { id: 2, name: 'Smoke' }
const matterRef: S['MatterRef'] = { id: 11, display: '1.1 – Smoke Matter', client }

/** 1.1 – Smoke Matter, whose own folder (its workspace) is 110 */
export const smokeMatter: S['MatterView'] = {
  type: 'matter',
  id: 11,
  number: 1,
  display: '1.1 – Smoke Matter',
  name: 'Smoke Matter',
  description: null,
  client,
  store,
  folderId: 110,
  lastChange: null,
}

const steps = {
  store: { id: 2, name: 'Smoke', kind: 'store' },
  workspace: { id: 110, name: '1.1 – Smoke Matter', kind: 'matter' },
  documents: { id: 111, name: 'Documents', kind: 'folder' },
  drafts: { id: 112, name: 'Drafts', kind: 'folder' },
} as const satisfies Record<string, S['FolderRef']>

/** A folder of the matter's, at the end of `path` (from the Store down) */
export function folder(path: S['FolderRef'][], over: Partial<S['FolderView']> = {}): S['FolderView'] {
  const own = path[path.length - 1]!
  return {
    type: 'folder',
    id: own.id,
    name: own.name,
    kind: own.kind,
    matter: matterRef,
    store,
    path,
    canFile: own.kind === 'folder',
    canRename: true,
    canMove: true,
    canDelete: true,
    canExport: true,
    ...over,
  }
}

/** The matter's own folder, which takes no documents */
export const workspace = folder([steps.store, steps.workspace])
/** Documents, which holds Drafts and the letter */
export const documents = folder([steps.store, steps.workspace, steps.documents])
export const drafts = folder([steps.store, steps.workspace, steps.documents, steps.drafts])

/** A letter in Documents, doc # 12 */
export const letter: S['DocumentView'] = {
  type: 'document',
  docNumber: 12,
  name: 'Letter to Jane Smith.odt',
  kind: 'opendocument',
  size: 21_000,
  version: '1.0',
  fileVersion: '1.0',
  reference: '12',
  folder: steps.documents,
  matter: matterRef,
  author: { username: 'jsmith', displayName: 'Jane Smith' },
  docClass: null,
  docSubclass: null,
  typist: null,
  email: null,
  dateFiled: '2026-12-09T10:00:00Z',
  lastModified: '2026-12-09T10:00:00Z',
  hold: null,
  canEdit: true,
  canOpen: true,
}

function field(over: Partial<S['ProfileField']> & Pick<S['ProfileField'], 'name' | 'label'>): S['ProfileField'] {
  return { type: 'string', required: false, editable: true, value: null, source: null, inheritedFrom: null, overrides: null, options: null, ...over }
}

const documentTypes: S['Option'][] = ['Correspondence', 'Memo', 'Pleading'].map((value) => ({ value, label: value, class: null }))

/** A folder's form: Client and Matter, read-only, and a required Document Type with no value */
export const form: S['ProfileField'][] = [
  field({ name: 'client', label: 'Client', editable: false, value: '1 – Smoke Client', source: 'inherited' }),
  field({ name: 'matter', label: 'Matter', editable: false, value: '1.1 – Smoke Matter', source: 'inherited' }),
  field({ name: 'documentType', label: 'Document Type', required: true, options: documentTypes }),
]

/** The letter's properties: its Document Type is Memo */
export const letterProperties: S['ProfileField'][] = form.map((one) => (one.name === 'documentType' ? { ...one, value: 'Memo', source: 'local' as const } : one))

function defaultRoutes(): Routes {
  return {
    'GET /v1/server': serverInfo,
    'GET /v1/me': me,
    'GET /v1/folders/recent': page([documents]),
    'GET /v1/clients/recent': [{ number: client.number, name: client.name }],
    'GET /v1/matters/recent': page([smokeMatter]),
    'GET /v1/matters/mine': page([smokeMatter]),
    'GET /v1/me/favorites': page([]),
    'GET /v1/folders/110': workspace,
    'GET /v1/folders/111': documents,
    'GET /v1/folders/112': drafts,
    'GET /v1/folders/110/children': page([documents]),
    'GET /v1/folders/111/children': page([drafts, letter]),
    'GET /v1/folders/112/children': page([]),
    'GET /v1/folders/*/form': page(form),
    'GET /v1/documents/12': letter,
    'GET /v1/documents/12/properties': page(letterProperties),
    'GET /v1/search': ({ query }: { query?: Record<string, unknown> }) =>
      page<S['FolderView'] | S['DocumentView'] | S['MatterView']>(
        query?.scope === 'matters' || query?.scope === 'clients' ? [smokeMatter] : query?.scope === 'documents' ? [letter] : [documents, drafts],
      ),
  }
}

/** An Api answering the app's default routes, with a test's own over them */
export function fakeApi(over: Routes = {}, onSignedOut?: () => void): FakeApi {
  return fakeApiOf({ ...defaultRoutes(), ...over }, onSignedOut)
}
