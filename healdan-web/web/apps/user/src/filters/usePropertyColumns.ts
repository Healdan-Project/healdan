// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { keepPreviousData, useQuery } from '@tanstack/react-query'
import type { components } from '@healdan/api'
import { keys } from '../queries'
import { useApi } from '../services'
import type { PropertyColumn } from './propertyFilters'

type S = components['schemas']

// One array for every render, so what is made from it is made once
const NONE: PropertyColumn[] = []

export interface OfferedProperties {
  /** What a search offers for exactly these Classes: undefined while it is asked for, and none when it couldn't be had */
  offered: PropertyColumn[] | undefined
  /** The same, or the last answer while a new one is asked for: what is drawn */
  shown: PropertyColumn[]
  /** Some property is limited to Classes, so ticking one could offer more */
  limited: boolean
  /** It couldn't be had. It is asked for again as any failed request is: on the next visit, or a return to the window */
  failed: boolean
}

/**
 * The custom properties a search offers with these Classes ticked (search property filters spec §5.1): those of every Class,
 * and the ticked ones' own. An answer stays fresh for the client's usual 30 seconds and no longer, as the server ignores a
 * filter by a property an administrator has since taken away. Not `enabled`, as in a scope that takes no filters, it asks
 * nothing and offers none.
 */
export function usePropertyColumns(classes: string[], enabled = true): OfferedProperties {
  const api = useApi()
  // In one order, as the order they were ticked in changes nothing
  const asked = [...new Set(classes)].sort()
  const { data, isPlaceholderData, errorUpdateCount } = useQuery({
    queryKey: keys.propertyColumns(asked),
    queryFn: () => api.get<S['OfferedPropertyColumns']>('/v1/properties/columns', asked.length > 0 ? { class: asked } : {}),
    enabled,
    placeholderData: keepPreviousData,
  })
  if (!enabled) return { offered: NONE, shown: NONE, limited: false, failed: false }
  // Asked for again after a failure, the query is pending once more, with the last Classes' answer in its place: it has still
  // failed until an answer of its own comes
  const failed = (data === undefined || isPlaceholderData) && errorUpdateCount > 0
  if (failed) return { offered: NONE, shown: NONE, limited: false, failed }
  return {
    offered: isPlaceholderData ? undefined : data?.columns,
    shown: data?.columns ?? NONE,
    limited: data?.limited ?? false,
    failed,
  }
}
