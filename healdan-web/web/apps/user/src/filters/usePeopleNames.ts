// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useMemo, useState } from 'react'
import type { components } from '@healdan/api'
import type { Hit } from '../views/useListing'

type S = components['schemas']

/**
 * The names, by username, of the people a folder's properties hold, from the list's rows and the open tick lists' options.
 * A name once seen is kept: a closed row's options are no longer asked for, and the rows shown may not hold the person.
 */
export function usePeopleNames(rows: Hit[], facets: S['Facets'] | null | undefined): ReadonlyMap<string, string> {
  const found = useMemo(() => {
    const names = new Map<string, string>()
    for (const item of rows) {
      if (item.type !== 'document') continue
      // A null is an object too
      for (const value of Object.values(item.properties ?? {})) if (typeof value === 'object' && value !== null) names.set(value.username, value.displayName)
    }
    for (const { options } of Object.values(facets?.properties ?? {})) for (const { value, displayName } of options) if (displayName !== undefined) names.set(value, displayName)
    return names
  }, [rows, facets])
  const [known, setKnown] = useState<ReadonlyMap<string, string>>(found)
  if ([...found].some(([username, name]) => known.get(username) !== name)) setKnown(new Map([...known, ...found]))
  return known
}
