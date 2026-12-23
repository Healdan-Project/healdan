// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import type { components } from '@healdan/api'
import { formatDay, t, type TableColumn } from '@healdan/ui'
import { TextCell, type ListRow } from './listColumns'
import type { PropertySort } from './useListing'

// A folder's custom properties as columns of its list (Properties by Class spec §6): those that apply to its Class, which
// `GET /v1/folders/{id}` answers. A column's id, `p.` and the property's internal name, is its sort's name too.

/** A custom property of a folder's Class, as the server answers it for its list */
export type PropertyColumn = components['schemas']['PropertyColumn']

const PREFIX = 'p.'

/** Whether a sort is by a property. It says nothing of whether the folder offers that property. */
export const isPropertySort = (value: unknown): value is PropertySort => typeof value === 'string' && /^p\.[a-z0-9]+$/.test(value)

/** The document's own value; none on a folder's row (C9), or where the document has none */
function valueOf({ item }: ListRow, name: string) {
  const values = item.type === 'document' ? item.properties : undefined
  return values && Object.hasOwn(values, name) ? values[name] : undefined
}

/** A property as a column: named by its label, its cell drawn by its type, and sorted by the server */
export function propertyColumn({ id, label, type }: PropertyColumn): TableColumn<ListRow> {
  const name = id.slice(PREFIX.length)
  const column = { id, name: label, allowsSorting: true }
  switch (type) {
    case 'date':
      return {
        ...column,
        newestFirst: true,
        width: 116,
        cell: (row) => {
          const value = valueOf(row, name)
          // A day, kept as its UTC midnight, so it's that day wherever the person is, as in the details
          return typeof value === 'string' && formatDay(value.slice(0, 10))
        },
      }
    case 'integer':
    case 'decimal':
      return { ...column, align: 'end', width: 116, cell: (row) => <TextCell text={valueOf(row, name)?.toString()} /> }
    case 'boolean':
      return {
        ...column,
        width: 96,
        cell: (row) => {
          const value = valueOf(row, name)
          return typeof value === 'boolean' && t(value ? 'details.yes' : 'details.no')
        },
      }
    case 'user':
      return {
        ...column,
        width: '1fr',
        cell: (row) => {
          const value = valueOf(row, name)
          // A null is an object too
          return <TextCell text={typeof value === 'object' ? value?.displayName : undefined} />
        },
      }
    default:
      return { ...column, width: '1fr', cell: (row) => <TextCell text={valueOf(row, name)?.toString()} /> }
  }
}
