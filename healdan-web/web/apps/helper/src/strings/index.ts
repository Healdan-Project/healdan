// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { createCatalogue } from '@healdan/ui'
import { helperEnUS, helperPlurals } from './en-US'

const catalogue = createCatalogue(helperEnUS, helperPlurals)

/** The helper pages' string for the key, or else the shared catalogue's, filled as @healdan/ui's t() fills it */
export const t = catalogue.t

/**
 * The messages for the problems the pages' own catalogue holds (only those, so the shared catalogue answers the rest),
 * in the form @healdan/shell's MessagesProvider takes
 */
export function problemLookup(key: string): string | undefined {
  return key.startsWith('problems.') && Object.hasOwn(helperEnUS, key) ? catalogue.t(key as never) : undefined
}
