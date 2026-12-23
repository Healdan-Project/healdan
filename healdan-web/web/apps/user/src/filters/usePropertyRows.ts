// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import type { useRightRegion } from '../frame/RightRegion'
import { filterKind, type PropertyColumn } from './propertyFilters'
import type { Filters } from './useFilters'
import { useOpenRows } from './useOpenRows'

export interface PropertyRowsOptions {
  /** The properties drawn */
  columns: PropertyColumn[]
  /** The columns have been answered, so the rows that have a filter can open */
  known: boolean
  filters: Filters
  region: Pick<ReturnType<typeof useRightRegion>, 'show' | 'narrow' | 'narrowOpen'>
}

/**
 * The Filters panel's rows for the custom properties, which a folder's and a search's view hold, as the open tick lists
 * (`openProperties`, by column id) are what is counted.
 */
export function usePropertyRows({ columns, known, filters, region }: PropertyRowsOptions) {
  const { open, change } = useOpenRows(filters.properties, region.show === 'filters' && known && (!region.narrow || region.narrowOpen))
  const openProperties = columns.filter((column) => filterKind(column) === 'ticks' && open.has(column.id)).map(({ id }) => id)
  return { rows: { columns, open, onOpenChange: change }, openProperties }
}
