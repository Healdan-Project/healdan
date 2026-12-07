// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import type { adminComponents } from '@healdan/api'
import { levelOf as levelOn, permissionsOf as permissionsOn, type Level, type NamedLevel, type Permission } from '@healdan/shell'

// The levels and the 25 permissions are @healdan/shell's, which both apps share. The Admin app's rows are a folder's
// (a matter's, a template's, a Store's), so its helpers here take a folder's levels; the fake API and the tests take
// those, and the rest they use, from here.
export { inOrder, PERMISSIONS, type NamedLevel } from '@healdan/shell'

// The admin contract's Permission is the shell's, name for name: a permission added to or taken from either fails to
// compile here
type Same<A, B> = [A] extends [B] ? ([B] extends [A] ? true : false) : false
const contractNamesThem: Same<adminComponents['schemas']['Permission'], Permission> = true
void contractNamesThem

/** Exactly what a named level grants on a folder (`AccessLevel` in the contract), in LogicalDOC's order */
export function permissionsOf(level: NamedLevel): Permission[] {
  return permissionsOn(level, 'folder')
}

/** The level a folder's row is, by an exact match; anything else is Custom, a Store's Can See among them */
export function levelOf(permissions: readonly Permission[]): Level {
  return levelOn(permissions, 'folder')
}
