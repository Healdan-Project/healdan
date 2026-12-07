// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

/**
 * LogicalDOC's 25 permissions, in its order (`Permission.values()`), which Show Every Permission lists. Both contracts
 * name them (`Permission` in openapi.yaml and openapi-admin.yaml, one repeating the other, as one file can't refer to
 * the other); each app checks at compile time that its contract's are these.
 */
export const PERMISSIONS = [
  'read',
  'download',
  'write',
  'add',
  'security',
  'immutable',
  'delete',
  'rename',
  'import',
  'export',
  'sign',
  'archive',
  'workflow',
  'calendar',
  'subscription',
  'print',
  'password',
  'move',
  'email',
  'automation',
  'store',
  'readingreq',
  'preview',
  'customid',
  'revision',
] as const

/** One of LogicalDOC's 25 permissions, as the contracts name it */
export type Permission = (typeof PERMISSIONS)[number]

/** What the rows are on: a folder's list, or a document's exceptions to its folder's */
export type AccessKind = 'folder' | 'document'

/** The levels a row is shown at (Admin app spec 8.4, User app gaps spec 9.2): the three named ones, and Custom for any other set */
export type Level = 'read-only' | 'read-write' | 'full-access' | 'custom'
export type NamedLevel = Exclude<Level, 'custom'>

/** The levels a row can be set to, in the order the Access menu offers them */
export const NAMED_LEVELS: readonly NamedLevel[] = ['read-only', 'read-write', 'full-access']

/** What only a folder's row holds, which mean nothing on a document (spec 9.2; the server's `AccessLevel.FOLDER_ONLY`) */
const FOLDER_ONLY: ReadonlySet<Permission> = new Set(['add', 'import', 'export', 'store'])

const READ_ONLY: readonly Permission[] = ['read', 'preview', 'download', 'print', 'email']
const LEVELS: Record<NamedLevel, readonly Permission[]> = {
  'read-only': READ_ONLY,
  'read-write': [...READ_ONLY, 'write', 'add', 'rename', 'move', 'delete'],
  'full-access': PERMISSIONS,
}

/** The permissions, each once, in LogicalDOC's order, as the server lists them */
export function inOrder(permissions: Iterable<Permission>): Permission[] {
  const set = new Set(permissions)
  return PERMISSIONS.filter((permission) => set.has(permission))
}

/**
 * Exactly what a named level grants (`AccessLevel` in the contracts), in LogicalDOC's order: on a folder, Admin app spec
 * 8.4's; on a document, the same without Add, Import, Export and Store, so its Full Access is 21 permissions.
 */
export function permissionsOf(level: NamedLevel, kind: AccessKind): Permission[] {
  const permissions = inOrder(LEVELS[level])
  return kind === 'folder' ? permissions : permissions.filter((permission) => !FOLDER_ONLY.has(permission))
}

/**
 * The level a set of permissions is on a folder or a document, by an exact match, as the server's `AccessLevel.of` and
 * `ofDocument` decide; anything else is Custom, a Store's Can See among them.
 */
export function levelOf(permissions: readonly Permission[], kind: AccessKind): Level {
  const set = new Set(permissions)
  return (
    NAMED_LEVELS.find((level) => {
      const wanted = permissionsOf(level, kind)
      return wanted.length === set.size && wanted.every((one) => set.has(one))
    }) ?? 'custom'
  )
}
