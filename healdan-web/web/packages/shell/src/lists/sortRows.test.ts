// SPDX-FileCopyrightText: 2026 The Healdan Project
// SPDX-License-Identifier: LGPL-3.0-only

import { describe, expect, it } from 'vitest'
import { numberKey, sortByKeys, textKey, timeKey, type SortKeys } from './sortRows'

interface Row {
  name: string | null
  size: number | null
  at: string | null
}

const keys: SortKeys<Row> = { name: (row) => textKey(row.name), size: (row) => numberKey(row.size), at: (row) => timeKey(row.at) }
const row = (over: Partial<Row>): Row => ({ name: null, size: null, at: null, ...over })

describe('sortByKeys', () => {
  it('sorts text ignoring case and numbers as numbers, and leaves the array given as it was', () => {
    const rows = [row({ name: 'beta', size: 10 }), row({ name: 'Alpha', size: 9 })]
    expect(sortByKeys(rows, { column: 'name', direction: 'ascending' }, keys).map((one) => one.name)).toEqual(['Alpha', 'beta'])
    expect(sortByKeys(rows, { column: 'size', direction: 'ascending' }, keys).map((one) => one.size)).toEqual([9, 10])
    expect(rows.map((one) => one.name)).toEqual(['beta', 'Alpha'])
  })

  it('puts a row with no value, or a date that cannot be read, last either way, ties in their own order', () => {
    const rows = [row({ at: 'nope', name: 'x' }), row({ at: '2026-01-02T00:00:00Z', name: 'b' }), row({ at: '2026-01-01T00:00:00Z', name: 'a' }), row({ at: '2026-01-02T00:00:00Z', name: 'c' })]
    const names = (direction: 'ascending' | 'descending') => sortByKeys(rows, { column: 'at', direction }, keys).map((one) => one.name)
    expect(names('ascending')).toEqual(['a', 'b', 'c', 'x'])
    expect(names('descending')).toEqual(['b', 'c', 'a', 'x'])
  })

  it('counts nought as a value', () => {
    expect(sortByKeys([row({ size: null }), row({ size: 0 })], { column: 'size', direction: 'ascending' }, keys).map((one) => one.size)).toEqual([0, null])
  })

  it('leaves the order alone with no sort, or one by a column it does not know, an object’s own names included', () => {
    const rows = [row({ name: 'b' }), row({ name: 'a' })]
    expect(sortByKeys(rows, undefined, keys)).toEqual(rows)
    expect(sortByKeys(rows, { column: 'toString', direction: 'ascending' }, keys)).toEqual(rows)
  })
})
