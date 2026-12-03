// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import type { TableSort } from '@healdan/ui'

/** One part of a column's sort key: text (compared lower-cased, by UTF-16 code unit), a number, or nothing. */
export type SortPart = string | number | null
/** A row's key for a column, or null when the row has no value in it. */
export type SortKey = SortPart[] | null
/** A list's columns that sort in the browser: each one's key for a row */
export type SortKeys<T> = Record<string, (row: T) => SortKey>

export const textPart = (value: string | null | undefined): SortPart => (value == null ? null : value.toLowerCase())
/** A text's key, ignoring case: no value at all when there's none, so the row sorts last both ways */
export const textKey = (value: string | null | undefined): SortKey => (value == null ? null : [textPart(value)])
/** A number's key: no value at all when there's none */
export const numberKey = (value: number | null | undefined): SortKey => (value == null ? null : [value])
/** A date's key: no value at all when it can't be read, so the row sorts last both ways */
export const timeKey = (value: string | null | undefined): SortKey => {
  const at = value == null ? NaN : Date.parse(value)
  return Number.isNaN(at) ? null : [at]
}

// A part with no value goes after one with a value whichever the direction, as the server orders each part of a key nulls
// last both ways; only the parts with values take the direction's sign
function comparePart(a: SortPart, b: SortPart, sign: number): number {
  if (a === b) return 0
  if (a === null) return 1
  if (b === null) return -1
  return sign * (a < b ? -1 : a > b ? 1 : 0)
}

export function compareKeys(a: SortPart[], b: SortPart[], sign = 1): number {
  for (let i = 0; i < Math.max(a.length, b.length); i++) {
    const order = comparePart(a[i] ?? null, b[i] ?? null, sign)
    if (order !== 0) return order
  }
  return 0
}

/**
 * A new array: rows with a value sorted in the sort's direction, ties in the list's own order either way, then the rows
 * with none, in the list's order. No sort, or one by a column `keys` doesn't have, leaves every row where it was.
 */
export function sortByKeys<T>(rows: readonly T[], sort: TableSort | undefined, keys: SortKeys<T>): T[] {
  const keyOf = sort !== undefined && Object.hasOwn(keys, sort.column) ? keys[sort.column] : undefined
  if (sort === undefined || keyOf === undefined) return [...rows]
  const keyed = rows.map((row) => ({ row, key: keyOf(row) }))
  const sign = sort.direction === 'descending' ? -1 : 1
  const have = keyed.filter((one) => one.key !== null).sort((a, b) => compareKeys(a.key!, b.key!, sign))
  const lack = keyed.filter((one) => one.key === null)
  return [...have, ...lack].map((one) => one.row)
}
