// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import type { components } from '@healdan/api'
import { formatDay, t, type TableColumn } from '@healdan/ui'
import { TextCell, type ListRow } from './listColumns'
import { isPropertySort } from './useListing'

// Custom properties as columns of a list. A folder's are those that apply to its Class, which `GET /v1/folders/{id}` answers
// (Properties by Class spec §6); a list whose documents come from anywhere offers every one (property columns in mixed lists
// spec §4, `useAllPropertyColumns`). A column's id, `p.` and the property's internal name, is its sort's name too.

/** A custom property, as the server answers it for a list */
export type PropertyColumn = components['schemas']['PropertyColumn']

const PREFIX = 'p.'

/**
 * Whether a sort is by a property the list doesn't offer, as in an old link, or doesn't offer yet. The server answers its
 * usual order for one, so no heading's arrow shows.
 */
export const isUnofferedSort = (sort: unknown, properties: readonly PropertyColumn[] | undefined): boolean =>
  isPropertySort(sort) && !properties?.some(({ id }) => id === sort)

/** The document's own value of a property, by the column's id; none on a folder's row (C9), or where the document has none */
export function valueOf({ item }: ListRow, id: string) {
  const name = id.slice(PREFIX.length)
  const values = item.type === 'document' ? item.properties : undefined
  return values && Object.hasOwn(values, name) ? values[name] : undefined
}

/** A property as a column: named by its label, its cell drawn by its type. Every list that draws one sorts by it. */
export function propertyColumn({ id, label, type }: PropertyColumn): TableColumn<ListRow> {
  const column = { id, name: label, allowsSorting: true }
  switch (type) {
    case 'date':
      return {
        ...column,
        newestFirst: true,
        width: 116,
        cell: (row) => {
          const value = valueOf(row, id)
          // A day, kept as its UTC midnight, so it's that day wherever the person is, as in the details
          return typeof value === 'string' && formatDay(value.slice(0, 10))
        },
      }
    case 'integer':
    case 'decimal':
      return { ...column, align: 'end', width: 116, cell: (row) => <TextCell text={valueOf(row, id)?.toString()} /> }
    case 'boolean':
      return {
        ...column,
        width: 96,
        cell: (row) => {
          const value = valueOf(row, id)
          return typeof value === 'boolean' && t(value ? 'details.yes' : 'details.no')
        },
      }
    case 'user':
      return {
        ...column,
        width: '1fr',
        cell: (row) => {
          const value = valueOf(row, id)
          // A null is an object too
          return <TextCell text={typeof value === 'object' ? value?.displayName : undefined} />
        },
      }
    default:
      return { ...column, width: '1fr', cell: (row) => <TextCell text={valueOf(row, id)?.toString()} /> }
  }
}
