// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { useCallback, useMemo } from 'react'
import type { TableSort } from '@healdan/ui'

/** A sort as the address holds it: a column's id, and `asc` or `desc` */
export interface AddressSort {
  sort?: string
  order?: 'asc' | 'desc'
}

/** A route's `validateSearch` for a list the browser sorts: a sort only by a column one of its lists has (`ids`) */
export function sortSearch(search: Record<string, unknown>, ids: readonly string[]): AddressSort {
  return {
    sort: typeof search.sort === 'string' && ids.includes(search.sort) ? search.sort : undefined,
    order: search.order === 'asc' || search.order === 'desc' ? search.order : undefined,
  }
}

/** The direction of a sort the address names: its order, or with none the column's first sort, as a click's is (a date's newest first) */
export function directionOf(order: AddressSort['order'], newestFirst: boolean): TableSort['direction'] {
  if (order !== undefined) return order === 'desc' ? 'descending' : 'ascending'
  return newestFirst ? 'descending' : 'ascending'
}

/**
 * The sort of a list whose columns are chosen: the address's, unless it's by a column that isn't shown, whose arrow nothing
 * would draw; none then, so the list is in its own order
 */
export function shownSort<S extends string>(columns: readonly { id: string }[], { sort, order }: { sort?: S; order?: AddressSort['order'] }): { sort?: S; order?: AddressSort['order'] } {
  return sort === undefined || columns.some((column) => column.id === sort) ? { sort, order } : {}
}

export interface BrowserSortOptions {
  /** The columns the list sorts by */
  ids: readonly string[]
  /** The list's own order, when that's a column, its arrow showing; without one the list starts as the server sent it, no arrow showing */
  own: TableSort | undefined
  address: AddressSort
  /** Whether a column's first sort is newest first; the same function at every render */
  newestFirst: (column: string) => boolean
  /**
   * Puts a sort in the address in place of the one there, so Back leaves the list: both undefined for the list's own order,
   * so a link with neither opens the list in its own order. The same function at every render.
   */
  keep: (address: AddressSort) => void
}

/**
 * The sort of a list the server sends whole, which the browser sorts: the address's, when it names one of the list's
 * columns, else the list's own order. The app's router keeps the address.
 */
export function useBrowserSort(options: BrowserSortOptions & { own: TableSort }): { sort: TableSort; onSort: (sort: TableSort) => void }
export function useBrowserSort(options: BrowserSortOptions): { sort: TableSort | undefined; onSort: (sort: TableSort) => void }
export function useBrowserSort({ ids, own, address, newestFirst, keep }: BrowserSortOptions): { sort: TableSort | undefined; onSort: (sort: TableSort) => void } {
  const asked = address.sort !== undefined && ids.includes(address.sort) ? address.sort : undefined
  const column = asked ?? own?.column
  const direction = asked === undefined ? own?.direction : directionOf(address.order, newestFirst(asked))
  const sort = useMemo(() => (column === undefined || direction === undefined ? undefined : { column, direction }), [column, direction])
  const ownColumn = own?.column
  const ownDirection = own?.direction
  const onSort = useCallback(
    (next: TableSort) => {
      const isOwn = next.column === ownColumn && next.direction === ownDirection
      keep(isOwn ? { sort: undefined, order: undefined } : { sort: next.column, order: next.direction === 'descending' ? 'desc' : 'asc' })
    },
    [keep, ownColumn, ownDirection],
  )
  return { sort, onSort }
}
