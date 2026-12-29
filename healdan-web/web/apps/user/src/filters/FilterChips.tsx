// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import type { PropertyColumn } from '@healdan/shell'
import { daysText, FilterChips as Chips, formatList, t, type FilterChip } from '@healdan/ui'
import { typeLabel } from './FiltersPanel'
import { summaryOf } from './PropertyFilterRows'
import { activeCount, type Filters } from './useFilters'

export interface FilterChipsProps {
  filters: Filters
  /** Authors' names by username, as far as known; a username shows as itself otherwise */
  authors?: ReadonlyMap<string, string>
  /** Clients' names by number, as far as known; a number shows as itself otherwise */
  clients?: ReadonlyMap<string, string>
  /** Matters' names by number, such as 1001.1, as far as known; a number shows as itself otherwise */
  matters?: ReadonlyMap<string, string>
  /** The custom properties the folder or the search offers */
  columns?: PropertyColumn[]
  /** People's names by username, as far as known, for a property that holds a person */
  people?: ReadonlyMap<string, string>
  /** Drops a built-in filter by its kind, or a property's by its column id */
  onRemove: (kind: string) => void
  onClear: () => void
  /** Where focus goes when no chip is left to take it: the funnel, which the chips are the filters of */
  onEmpty: () => void
}

function dateText(filters: Filters): string {
  return daysText(filters) ?? (filters.edited ? t(`filters.date.${filters.edited}`) : '')
}

/** The chips of a list's filters (@healdan/ui's), each worded from what the address holds and the names known so far */
export function FilterChips({ filters, authors, clients, matters, columns = [], people, onRemove, onClear, onEmpty }: FilterChipsProps) {
  if (activeCount(filters, columns) === 0) return null
  const chips: FilterChip[] = []
  if (filters.edited || filters.from || filters.to) chips.push({ id: 'edited', name: t('filters.editDate'), text: dateText(filters) })
  if (filters.type.length) chips.push({ id: 'type', name: t('filters.type'), text: formatList(filters.type.map(typeLabel)) })
  if (filters.author.length) chips.push({ id: 'author', name: t('filters.author'), text: formatList(filters.author.map((u) => authors?.get(u) ?? u)) })
  if (filters.class.length) chips.push({ id: 'class', name: t('filters.class'), text: formatList(filters.class) })
  if (filters.client.length) chips.push({ id: 'client', name: t('filters.client'), text: formatList(filters.client.map((n) => clients?.get(n) ?? n)) })
  if (filters.matter.length) chips.push({ id: 'matter', name: t('filters.matter'), text: formatList(filters.matter.map((n) => matters?.get(n) ?? n)) })
  for (const column of columns) {
    const text = summaryOf(column, filters.properties[column.id], people)
    if (text !== undefined) chips.push({ id: column.id, name: column.label, text })
  }

  return <Chips chips={chips} onRemove={onRemove} onClear={onClear} onEmpty={onEmpty} />
}
