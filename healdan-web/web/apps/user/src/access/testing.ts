// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import type { components } from '@healdan/api'
import { levelOf, permissionsOf, type AccessKind, type NamedLevel, type Permission } from '@healdan/shell'

type S = components['schemas']

/**
 * A row as the access routes list it: a group, or with `userId` a person's own group, at a named level (on a folder or a
 * document) or with exactly the permissions given, its `level` as the server would name it
 */
export function accessRow(
  groupId: number,
  name: string,
  level: NamedLevel | Permission[],
  { kind = 'folder', userId = null, owner = false }: { kind?: AccessKind; userId?: number | null; owner?: boolean } = {},
): S['AccessRow'] {
  const permissions = typeof level === 'string' ? permissionsOf(level, kind) : level
  return { groupId, name, person: userId !== null, userId, level: levelOf(permissions, kind), permissions, owner }
}

/** The matter's owners, who have everything */
export const owners = accessRow(1, 'Lease Team – Owners', 'full-access', { owner: true })
export const property = accessRow(2, 'Property Group', 'read-write')
/** A row at no named level: read, download, print, email, subscription, preview and store */
export const records = accessRow(3, 'Records', ['read', 'download', 'subscription', 'print', 'email', 'store', 'preview'])
export const chris = accessRow(70, 'Chris Doyle', 'read-only', { kind: 'document', userId: 7 })

/** What GET /v1/documents/{n}/access answers for a document of Correspondence (7) */
export function documentAccess(over: Partial<S['DocumentAccessView']> = {}): S['DocumentAccessView'] {
  return {
    folder: { id: 7, name: 'Correspondence' },
    rows: [owners, property],
    exceptions: [accessRow(2, 'Property Group', 'read-only', { kind: 'document' }), chris],
    canChange: true,
    ...over,
  }
}

/** What GET /v1/folders/{id}/access answers: a folder with rows of its own unless `follows` says whose it takes */
export function folderAccess(over: Partial<S['FolderAccessView']> = {}): S['FolderAccessView'] {
  return { folderId: 8, follows: null, rows: [owners, property], parentRows: [owners, property], canChange: true, ...over }
}

/** Add Person or Group's answers: two groups, and one person */
export const foundGroups: S['GroupHit'][] = [
  { id: 20, name: 'Partners' },
  { id: 21, name: 'Paralegals' },
]
export const foundPeople: S['UserHit'][] = [{ id: 8, username: 'pat', name: 'Pat Doyle' }]
