// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import type { components } from '@healdan/api'
import { compareKeys, sortByKeys, textKey, textPart, timeKey, type SortKey, type SortKeys } from '@healdan/shell'
import type { TableSort } from '@healdan/ui'
import { computerLabel } from '../actions/checkout'
import { typeLabel } from '../filters/FiltersPanel'
import { propertyKey } from './comparePropertyValues'
import type { ListRow } from './listColumns'
import { valueOf, type PropertyColumn } from './propertyColumns'

type S = components['schemas']

// "998.10 – Name": the client's number and the matter's own, as the server formats the display; MatterRef has no number
// field of its own. A display that doesn't begin so has no value.
function matterKey(matter: S['MatterRef'] | null | undefined): SortKey {
  const found = matter && /^(\d+)\.(\d+)/.exec(matter.display)
  return found ? [Number(found[1]), Number(found[2])] : null
}

function extension(name: string): string {
  const dot = name.lastIndexOf('.')
  return dot < 0 ? '' : name.slice(dot + 1).toLowerCase()
}

function versionKey(version: string): SortKey {
  const found = /^(\d+)\.(\d+)/.exec(version)
  return found ? [Number(found[1]), Number(found[2])] : null
}

const documentOf = ({ item }: ListRow) => (item.type === 'document' ? item : null)

// The one source of the known columns: a column's key for a row. A row a column doesn't apply to has none.
const KEYS: SortKeys<ListRow> = {
  title: ({ item }) => [textPart(item.type === 'matter' ? item.display : item.name)],
  docNumber: (row) => { const d = documentOf(row); return d && [d.docNumber] },
  version: (row) => { const d = documentOf(row); return d && versionKey(d.fileVersion) },
  author: (row) => { const d = documentOf(row); return d?.author ? [textPart(d.author.displayName)] : null },
  edited: (row) => { const d = documentOf(row); return d && timeKey(d.lastModified) },
  matter: ({ item }) => (item.type === 'matter' ? null : matterKey(item.matter)),
  client: ({ item }) => textKey(item.type === 'matter' ? item.client.name : item.matter?.client.name),
  location: (row) => { const d = documentOf(row); return d && [textPart(d.folder.name), ...(matterKey(d.matter) ?? [null, null])] },
  filed: (row) => { const d = documentOf(row); return d && timeKey(d.dateFiled) },
  size: (row) => { const d = documentOf(row); return d && [d.size] },
  type: (row) => { const d = documentOf(row); return d && [textPart(typeLabel(d.kind)), extension(d.name)] },
  class: (row) => textKey(documentOf(row)?.docClass),
  subclass: (row) => textKey(documentOf(row)?.docSubclass),
  // By the name shown, as Author is
  typist: (row) => textKey(documentOf(row)?.typist?.displayName),
  // An email's own: a document that isn't an email has none
  from: (row) => textKey(documentOf(row)?.email?.from),
  to: (row) => textKey(documentOf(row)?.email?.to),
  sent: (row) => timeKey(documentOf(row)?.email?.sent),
  lastUsed: ({ item }) => (item.type === 'matter' ? null : timeKey(item.lastUsed)),
  computer: (row) => { const d = documentOf(row); return d?.hold ? [textPart(computerLabel(d.hold).computer)] : null },
  checkedOut: (row) => { const d = documentOf(row); return d?.hold ? timeKey(d.hold.since) : null },
}

function keyOf(column: string, row: ListRow): SortKey {
  return Object.hasOwn(KEYS, column) ? KEYS[column]!(row) : null
}

/** Ascending, by the server's rules: text lower-cased by UTF-16 code unit (JavaScript's `<`, which agrees with PostgreSQL's `C` collation except for characters beyond the Basic Multilingual Plane against U+E000 to U+FFFF), numbers as numbers, dates by their time. A row with no value in the column compares equal here; `sortRows` puts it last. An unknown column compares every row equal. */
export function compareRows(column: string, a: ListRow, b: ListRow): number {
  if (!Object.hasOwn(KEYS, column)) return 0
  const x = keyOf(column, a)
  const y = keyOf(column, b)
  return x && y ? compareKeys(x, y) : 0
}

/** A new array: rows with a value sorted in the sort's direction, ties in the list's own order either way, then the rows with none, in the list's order. `properties` are the custom properties the list offers, which it sorts by too. */
export function sortRows(rows: ListRow[], sort: TableSort, properties: readonly PropertyColumn[] = []): ListRow[] {
  const property = properties.find(({ id }) => id === sort.column)
  return sortByKeys(rows, sort, property ? { [property.id]: (row) => propertyKey(property, valueOf(row, property.id)) } : KEYS)
}
