// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import type { adminComponents } from '@healdan/api'
import type { Grant } from '@healdan/shell'

type A = adminComponents['schemas']

/**
 * What the admin route's save sends for a row (`AccessGrant`, exact flags; the User app's routes take a level instead):
 * a row the server listed by its group's id, as it came, so a person whose account has gone since doesn't stop the
 * save; a person added here by their id
 */
export function bodyOf(grant: Grant): A['AccessGrant'] {
  if (grant.groupId !== null) return { groupId: grant.groupId, permissions: grant.permissions }
  if (grant.userId !== null) return { userId: grant.userId, permissions: grant.permissions }
  throw new Error(`The row ${grant.key} names neither a group nor a person`)
}
