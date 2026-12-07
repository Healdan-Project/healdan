// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { describe, expect, it } from 'vitest'
import { inOrder, levelOf, PERMISSIONS, permissionsOf } from './levels'

describe('Access levels', () => {
  it("lists LogicalDOC's 25 permissions in its order, as Show Every Permission lists them", () => {
    expect(PERMISSIONS).toHaveLength(25)
    expect(PERMISSIONS.slice(0, 4)).toEqual(['read', 'download', 'write', 'add'])
    expect(PERMISSIONS.at(-1)).toBe('revision')
  })

  it("gives each named level exactly spec 8.4's permissions on a folder, in LogicalDOC's order", () => {
    expect(permissionsOf('read-only', 'folder')).toEqual(['read', 'download', 'print', 'email', 'preview'])
    expect(permissionsOf('read-write', 'folder')).toEqual(['read', 'download', 'write', 'add', 'delete', 'rename', 'print', 'move', 'email', 'preview'])
    expect(permissionsOf('full-access', 'folder')).toEqual([...PERMISSIONS])
  })

  it('gives a document the same levels without Add, Import, Export and Store (User app gaps spec 9.2)', () => {
    expect(permissionsOf('read-only', 'document')).toEqual(permissionsOf('read-only', 'folder'))
    expect(permissionsOf('read-write', 'document')).toEqual(['read', 'download', 'write', 'delete', 'rename', 'print', 'move', 'email', 'preview'])
    const full = permissionsOf('full-access', 'document')
    expect(full).toHaveLength(21)
    expect(full).toEqual(PERMISSIONS.filter((one) => !['add', 'import', 'export', 'store'].includes(one)))
  })

  it('names a level only by an exact match, and anything else, Can See included, Custom', () => {
    expect(levelOf(['email', 'preview', 'print', 'download', 'read'], 'folder')).toBe('read-only')
    expect(levelOf(permissionsOf('read-write', 'folder'), 'folder')).toBe('read-write')
    expect(levelOf([...PERMISSIONS], 'folder')).toBe('full-access')
    // A Store's level, which a folder shows as Custom (P2-R8)
    expect(levelOf(['read'], 'folder')).toBe('custom')
    expect(levelOf([...permissionsOf('read-only', 'folder'), 'write'], 'folder')).toBe('custom')
    expect(levelOf([], 'folder')).toBe('custom')
  })

  it("names a document's level by the document's permissions, as the server does", () => {
    expect(levelOf(permissionsOf('read-only', 'document'), 'document')).toBe('read-only')
    expect(levelOf(permissionsOf('read-write', 'document'), 'document')).toBe('read-write')
    expect(levelOf(permissionsOf('full-access', 'document'), 'document')).toBe('full-access')
    // A folder's Read/Write and Full Access hold what a document has no use for, so on a document they're Custom
    expect(levelOf(permissionsOf('read-write', 'folder'), 'document')).toBe('custom')
    expect(levelOf([...PERMISSIONS], 'document')).toBe('custom')
    expect(levelOf(permissionsOf('read-write', 'document'), 'folder')).toBe('custom')
  })

  it("puts permissions in LogicalDOC's order, each once", () => {
    expect(inOrder(['preview', 'read', 'read', 'write'])).toEqual(['read', 'write', 'preview'])
  })
})
